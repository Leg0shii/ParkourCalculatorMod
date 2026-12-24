package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

final class RouteAheadRepair {

    private static final double FAR = 3.0;
    private static final double SPEED_WEIGHT = 4.0;
    private static final int MOST_TRIES = 24;
    static final double BESIDE = 0.1;
    private static final double SMALL = 1.0e-4;
    private static final int MOST_SHIFTED = 2;
    private static final int PER_ROUTE = 4;
    private static final int MOST_ENDS = 4;
    private static final long BEND_NANOS = 150_000_000L;
    private static final long MOST_NANOS = 250_000_000L;
    private static final double SPARE = 1.0e6;

    private static final class Rest {
        final RouteMemory.Route route;
        final int from;
        final double apart;
        final FastPlayer[] states;
        final boolean trusted;

        Rest(RouteMemory.Route route, FastPlayer[] states, int from, double apart, boolean trusted) {
            this.trusted = trusted;
            this.route = route;
            this.states = states;
            this.from = from;
            this.apart = apart;
        }

        RouteAheadTrail trail() {
            return new RouteAheadTrail(states, route.keys, route.yaws).from(from);
        }

        int ticks() {
            return route.keys.length - from;
        }
    }

    private final RouteMemory.Request request;
    private final List<Rest> rests = new ArrayList<Rest>();
    private RouteMemory.Route best;

    RouteAheadRepair(RouteMemory.Request request) {
        this.request = request;
    }

    void add(RouteMemory.Request old, RouteMemory.Route route) {
        add(old, route, true);
    }

    void add(RouteMemory.Request old, RouteMemory.Route route, boolean trusted) {
        List<Rest> near = new ArrayList<Rest>();
        FastPlayer p = old.start.copy();
        FastPlayer[] states = new FastPlayer[route.keys.length + 1];
        FastPlayer start = request.start;
        Movement189 movement = Movement189.on(old.world);
        for (int i = 0; i < route.keys.length; i++) {
            states[i] = p.copy();
            double apart = Math.abs(p.posX - start.posX) + Math.abs(p.posY - start.posY) + Math.abs(p.posZ - start.posZ)
                    + SPEED_WEIGHT * (Math.abs(p.motionX - start.motionX) + Math.abs(p.motionY - start.motionY) + Math.abs(p.motionZ - start.motionZ));
            if (p.onGround == start.onGround && apart < FAR) {
                near.add(new Rest(route, states, i, apart, trusted));
            }
            p.yaw = route.yaws[i];
            movement.world(old.at(i));
            movement.tick(p, route.keys[i]);
        }
        states[route.keys.length] = p;
        near.sort(Comparator.comparingDouble(r -> r.apart));
        rests.addAll(near.subList(0, Math.min(PER_ROUTE, near.size())));
    }

    private Rest nearest() {
        Rest near = null;
        for (Rest r : rests) {
            near = r.trusted && (near == null || r.apart < near.apart) ? r : near;
        }
        return near;
    }

    int expected() {
        Rest near = nearest();
        return near == null ? 0 : near.ticks();
    }

    double apart() {
        Rest near = nearest();
        return near == null ? Double.MAX_VALUE : near.apart;
    }

    RouteMemory.Route shorter(int ticks, long nanos) {
        long until = System.nanoTime() + nanos;
        int least = ticks;
        while (true) {
            for (Rest rest : rests) {
                RouteAheadTrail trail = rest.trail();
                for (int less = trail.ticks() - 1; trail.ticks() == least && less > 0; less--) {
                    if (System.nanoTime() < until && best.keys.length == least && trail.runs(less)) {
                        bend(trail.shorter(less));
                    }
                }
            }
            if (best.keys.length == least) {
                return least < ticks ? best : null;
            }
            least = best.keys.length;
        }
    }

    RouteMemory.Route best() {
        long now = System.nanoTime();
        rests.sort(Comparator.comparingDouble(t -> t.apart < BESIDE ? t.ticks() * SMALL : t.apart));
        bend(now + BEND_NANOS);
        for (int i = 0; best == null && i < Math.min(MOST_SHIFTED, rests.size()); i++) {
            shift(rests.get(i).trail(), now + BEND_NANOS);
        }
        follow(now + MOST_NANOS);
        return best;
    }

    private boolean hopes(Rest rest, long until) {
        return System.nanoTime() < until && (best == null || rest.apart <= BESIDE && rest.ticks() < best.keys.length);
    }

    private void bend(long until) {
        for (Rest rest : rests) {
            if (hopes(rest, until)) {
                bend(rest.trail());
            }
        }
    }

    private void bend(RouteAheadTrail trail) {
        float[] yaws = new RouteAheadBend(request, trail).bend();
        if (yaws != null) {
            keep(trail.keys, yaws);
        }
    }

    private void shift(RouteAheadTrail trail, long until) {
        for (int more = trail.ticks() - 1; more >= 0; more--) {
            for (int less = trail.ticks() - 1; trail.waits(more) && less > 0; less--) {
                if (best == null && System.nanoTime() < until && trail.runs(less) && less != more && less != more - 1) {
                    bend(less > more ? trail.shorter(less).longer(more) : trail.longer(more).shorter(less));
                }
            }
        }
        for (int more = trail.ticks() - 1; more >= 0; more--) {
            if (best == null && System.nanoTime() < until && trail.waits(more)) {
                bend(trail.longer(more));
            }
        }
    }

    private void follow(long until) {
        AABB r = request.goal.region();
        ModelLander lander = new ModelLander(request.world, request.timeline, finite(r.min.x, -SPARE), finite(r.max.x, SPARE),
                finite(r.min.z, -SPARE), finite(r.max.z, SPARE), r.min.y);
        int tries = 0;
        for (Rest rest : rests) {
            if (tries == MOST_TRIES || !hopes(rest, until)) {
                continue;
            }
            tries++;
            int[] keys = rest.trail().keys;
            List<RouteAheadFollow.Step> ends = new RouteAheadFollow(request).follow(rest.states, rest.route.keys, rest.route.yaws, rest.from);
            RouteMemory.Route before = best;
            for (RouteAheadFollow.Step end : ends) {
                keep(keys, yaws(end, keys.length));
            }
            for (int i = 0; best == before && i < Math.min(MOST_ENDS, ends.size()) && System.nanoTime() < until; i++) {
                if (lander.land(request.start.copy(), keys, yaws(ends.get(i), keys.length))) {
                    keep(lander.landedKeys(), lander.landedYaws());
                }
            }
        }
    }

    private static float[] yaws(RouteAheadFollow.Step end, int ticks) {
        float[] out = new float[ticks];
        for (RouteAheadFollow.Step step = end; step.before != null; step = step.before) {
            out[--ticks] = step.yaw;
        }
        return out;
    }

    private void keep(int[] keys, float[] yaws) {
        int ticks = request.landing(keys, yaws, 0);
        if (ticks > 0 && (best == null || ticks < best.keys.length)) {
            best = new RouteMemory.Route(Arrays.copyOf(keys, ticks), Arrays.copyOf(yaws, ticks));
        }
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }
}

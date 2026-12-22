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
    private static final int PER_ROUTE = 4;
    private static final int MOST_ENDS = 4;
    private static final long MOST_NANOS = 150_000_000L;
    private static final double SPARE = 1.0e6;

    private static final class Rest {
        final RouteMemory.Route route;
        final int from;
        final double apart;
        final FastPlayer[] states;

        Rest(RouteMemory.Route route, FastPlayer[] states, int from, double apart) {
            this.route = route;
            this.states = states;
            this.from = from;
            this.apart = apart;
        }

        int ticks() {
            return route.keys.length - from;
        }
    }

    private final RouteMemory.Request request;
    private final List<Rest> rests = new ArrayList<Rest>();
    private int tries;

    RouteAheadRepair(RouteMemory.Request request) {
        this.request = request;
    }

    void add(RouteMemory.Request old, RouteMemory.Route route) {
        List<Rest> near = new ArrayList<Rest>();
        FastPlayer p = old.start.copy();
        FastPlayer[] states = new FastPlayer[route.keys.length + 1];
        FastPlayer start = request.start;
        Movement189 movement = new Movement189(old.world);
        for (int i = 0; i < route.keys.length; i++) {
            states[i] = p.copy();
            double apart = Math.abs(p.posX - start.posX) + Math.abs(p.posY - start.posY) + Math.abs(p.posZ - start.posZ)
                    + SPEED_WEIGHT * (Math.abs(p.motionX - start.motionX) + Math.abs(p.motionY - start.motionY) + Math.abs(p.motionZ - start.motionZ));
            if (p.onGround == start.onGround && apart < FAR) {
                near.add(new Rest(route, states, i, apart));
            }
            p.yaw = route.yaws[i];
            movement.world(old.at(i));
            movement.tick(p, route.keys[i]);
        }
        states[route.keys.length] = p;
        near.sort(Comparator.comparingDouble(r -> r.apart));
        rests.addAll(near.subList(0, Math.min(PER_ROUTE, near.size())));
    }

    RouteMemory.Route best() {
        AABB r = request.goal.region();
        ModelLander lander = new ModelLander(request.world, request.timeline, finite(r.min.x, -SPARE), finite(r.max.x, SPARE),
                finite(r.min.z, -SPARE), finite(r.max.z, SPARE), r.min.y);
        RouteMemory.Route best = null;
        long until = System.nanoTime() + MOST_NANOS;
        rests.sort(Comparator.comparingDouble(t -> t.apart));
        for (Rest rest : rests) {
            if (tries >= MOST_TRIES || System.nanoTime() > until || best != null && rest.ticks() >= best.keys.length) {
                continue;
            }
            tries++;
            RouteAheadFollow follow = new RouteAheadFollow(request);
            List<RouteAheadFollow.Step> ends = follow.follow(rest.states, rest.route.keys, rest.route.yaws, rest.from);
            int[] keys = Arrays.copyOfRange(rest.route.keys, rest.from, rest.route.keys.length);
            RouteMemory.Route before = best;
            for (RouteAheadFollow.Step end : ends) {
                best = better(best, keys, yaws(end, keys.length));
            }
            for (int i = 0; best == before && i < Math.min(MOST_ENDS, ends.size()); i++) {
                if (lander.land(request.start.copy(), keys, yaws(ends.get(i), keys.length))) {
                    best = better(best, lander.landedKeys(), lander.landedYaws());
                }
            }
        }
        return best;
    }

    private static float[] yaws(RouteAheadFollow.Step end, int ticks) {
        float[] out = new float[ticks];
        for (RouteAheadFollow.Step step = end; step.before != null; step = step.before) {
            out[--ticks] = step.yaw;
        }
        return out;
    }

    private RouteMemory.Route better(RouteMemory.Route best, int[] keys, float[] yaws) {
        int ticks = request.landing(keys, yaws, 0);
        return ticks <= 0 || best != null && ticks >= best.keys.length ? best : new RouteMemory.Route(Arrays.copyOf(keys, ticks), Arrays.copyOf(yaws, ticks));
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }
}

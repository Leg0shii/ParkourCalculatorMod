package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteOrderWalk {

    private static final double SECOND = 1.0e9;
    private static final double SAME = 1.0e-3;
    private static final double AROUND = 1.0;
    private static final int LOOK = Integer.getInteger("pkc.order.look", 2);
    private static final int SPARE = 6;
    private static final int LONGEST = 90;
    private static final double QUIET = 0.4;
    private static final double QUIET_SHARE = 0.35;

    private final IntFunction<FastWorld> worlds;
    private final IntFunction<FastWorld[]> later;
    private final RouteGoal goal;
    private final int threads;
    private final double seconds;
    private final BooleanSupplier stopped;
    private final List<Place> places = new ArrayList<Place>();
    private final List<RouteOrderLabel> stops = new ArrayList<RouteOrderLabel>();
    private int[] keys = new int[0];
    private float[] yaws = new float[0];
    private final RouteOrderExact exact;
    private final List<RouteOrderLabel> chain;
    private final StringBuilder note = new StringBuilder();

    private static final class Place implements RouteGoal {
        final AABB region;
        final int tick;

        Place(AABB region, int tick) {
            this.region = region;
            this.tick = tick;
        }

        boolean holds(double x, double y, double z) {
            return Math.abs(y - region.min.y) < SAME && x >= region.min.x && x <= region.max.x && z >= region.min.z && z <= region.max.z;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && holds(probe.position.x, probe.position.y, probe.position.z);
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }

    RouteOrderWalk(IntFunction<FastWorld> worlds, IntFunction<FastWorld[]> later, RouteGoal goal, RouteOrderFlight.Scene scene, RouteOrderLabel order, int threads, double seconds, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.later = later;
        this.goal = goal;
        this.threads = threads;
        this.seconds = seconds;
        this.stopped = stopped;
        PlanMap map = scene.map;
        AABB region = PlanArea.closed(goal.region(), map.origin);
        this.exact = new RouteOrderExact(new RouteOrderFlight(scene, order.tick + SPARE), worlds, goal, Collections.singletonList(new double[]{region.min.x, region.max.x, region.min.z, region.max.z}));
        this.chain = order.chain();
        for (RouteOrderLabel at : chain) {
            if (at.bounce == 0.0 && !at.ends) {
                stops.add(at);
                places.add(place(map.surfaces[at.surface], order.x[at.tick], order.z[at.tick], at.tick));
            }
        }
        places.add(new Place(goal.region(), order.tick));
    }

    private static Place place(PlanSurface surface, double x, double z, int tick) {
        double[] best = null;
        double least = Double.MAX_VALUE;
        for (double[] r : surface.rects) {
            double off = Far.of(Math.max(0.0, Math.max(r[0] - x, x - r[1])), Math.max(0.0, Math.max(r[2] - z, z - r[3])));
            if (off < least) {
                least = off;
                best = r;
            }
        }
        return new Place(new AABB(new Vec3dCore(Math.max(best[0], x - AROUND), surface.height, Math.max(best[2], z - AROUND)),
                new Vec3dCore(Math.min(best[1], x + AROUND), surface.height, Math.min(best[3], z + AROUND))), tick);
    }

    PlanSearch.Given run(FastPlayer origin) {
        FastPlayer at = origin.copy();
        for (int i = 0; i < places.size(); ) {
            RouteOrderLabel stop = i == 0 ? chain.get(0).before : stops.get(i - 1);
            PlanSearch.Given rest = exact.land(at, keys.length, stop, chain.subList(chain.indexOf(stop) + 1, chain.size()));
            note.append(String.format(Locale.ROOT, "%n        exact from %d: %s%n       ", keys.length, exact.note()));
            if (rest != null) {
                add(rest.keys, rest.yaws, rest.keys.length);
                return new PlanSearch.Given(keys, yaws);
            }
            int j = Math.min(i + LOOK, places.size()) - 1;
            while (j > i && due(j) > LONGEST) {
                j--;
            }
            PlanSearch.Given way = search(at, i, j);
            while (way == null && j > i) {
                j--;
                way = search(at, i, j);
            }
            if (way == null) {
                note.append(" stuck");
                return null;
            }
            int begins = keys.length;
            FastPlayer p = at.copy();
            Movement189 movement = Movement189.on(worlds.apply(begins));
            int used = 0;
            boolean there = false;
            while (used < way.keys.length && !there) {
                boolean grounded = p.onGround;
                movement.world(worlds.apply(begins + used));
                p.yaw = way.yaws[used];
                movement.tick(p, way.keys[used]);
                used++;
                there = j > i && p.onGround && !grounded && places.get(i).holds(p.posX, p.posY, p.posZ);
            }
            add(way.keys, way.yaws, used);
            at = p;
            i = there ? i + 1 : j + 1;
            note.append(' ').append(keys.length).append('/').append(places.get(i - 1).tick);
        }
        return new PlanSearch.Given(keys, yaws);
    }

    private void add(int[] moreKeys, float[] moreYaws, int used) {
        int begins = keys.length;
        keys = Arrays.copyOf(keys, begins + used);
        yaws = Arrays.copyOf(yaws, begins + used);
        System.arraycopy(moreKeys, 0, keys, begins, used);
        System.arraycopy(moreYaws, 0, yaws, begins, used);
    }

    private int due(int j) {
        return places.get(j).tick - keys.length;
    }

    private PlanSearch.Given search(FastPlayer at, int i, int j) {
        int begins = keys.length;
        int gap = places.get(j).tick - (i == 0 ? 0 : places.get(i - 1).tick);
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = threads;
        c.maxWork = Long.MAX_VALUE;
        c.maxTicks = gap + SPARE;
        if (stopped.getAsBoolean()) {
            return null;
        }
        long began = System.nanoTime();
        double[] last = {Double.NaN};
        c.cancelled = () -> {
            double since = (System.nanoTime() - began) / SECOND;
            return stopped.getAsBoolean() || (Double.isNaN(last[0]) ? since > seconds : since > last[0] + QUIET_SHARE * last[0] + QUIET);
        };
        c.onRoute = (k, y) -> last[0] = (System.nanoTime() - began) / SECOND;
        PlanSearch.Result hit = new PlanSearch(worlds.apply(begins), later.apply(begins), at.copy(), j == places.size() - 1 ? goal : places.get(j), c).run();
        note.append(String.format(Locale.ROOT, " (%d of %d in %.1f s)", hit.keys == null ? 0 : hit.keys.length, gap, (System.nanoTime() - began) / SECOND));
        return hit.keys == null ? null : new PlanSearch.Given(hit.keys, hit.yaws);
    }

    String note() {
        return note.toString();
    }
}

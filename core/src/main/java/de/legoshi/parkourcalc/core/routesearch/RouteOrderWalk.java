package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteOrderWalk {

    private static final double SAME = 1.0e-3;
    private static final double AROUND = 1.0;
    private static final int SPARE = 6;

    private final List<Place> places = new ArrayList<Place>();
    private final List<RouteOrderLabel> stops = new ArrayList<RouteOrderLabel>();
    private final List<RouteOrderLabel> chain;

    private static final class Place implements RouteGoal {
        final AABB region;

        Place(AABB region, int tick) {
            this.region = region;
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
        PlanMap map = scene.map;
        AABB region = PlanArea.closed(goal.region(), map.origin);
        new RouteOrderExact(new RouteOrderFlight(scene, order.tick + SPARE), worlds, goal, Collections.singletonList(new double[]{region.min.x, region.max.x, region.min.z, region.max.z}));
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

}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;


final class RouteTailCatch {

    private static final double EDGE = 0.02;
    private static final double LEVEL = 1.0e-3;

    private final int x;
    private final int y;
    private final int z;
    private final double high;

    RouteTailCatch(FastWorld[] worlds, int x, int y, int z, double high) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.high = high;
    }

    private final class Rung implements RouteGoal {
        private final AABB region = new AABB(new Vec3dCore(x + EDGE, y + high, z + EDGE), new Vec3dCore(x + 1.0 - EDGE, y + high, z + 1.0 - EDGE));

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && Math.abs(probe.position.y - y - high) < LEVEL && probe.position.x >= region.min.x && probe.position.x <= region.max.x
                    && probe.position.z >= region.min.z && probe.position.z <= region.max.z;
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
}

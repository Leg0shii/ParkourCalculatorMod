package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

public final class TopGoal implements RouteGoal {

    private static final double SIDE = RouteProbe.HALF_WIDTH - 1.0e-4;
    private static final double EPS = 1.0e-3;
    private static final double STEP = 0.5;

    private final AABB region;

    public TopGoal(AABB block) {
        this.region = new AABB(new Vec3dCore(block.min.x - SIDE, block.max.y, block.min.z - SIDE),
                new Vec3dCore(block.max.x + SIDE, block.max.y + STEP, block.max.z + SIDE));
    }

    @Override
    public boolean reached(RouteProbe probe) {
        Vec3dCore p = probe.position;
        return probe.onGround && p.y >= region.min.y - EPS && p.y <= region.max.y && p.x >= region.min.x && p.x <= region.max.x
                && p.z >= region.min.z && p.z <= region.max.z;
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

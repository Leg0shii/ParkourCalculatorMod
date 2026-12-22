package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

public final class TopGoal implements RouteGoal {

    private static final double EPS = 1.0e-3;
    private static final double STEP = 0.5;

    private final AABB region;

    public TopGoal(AABB area) {
        this.region = new AABB(area.min, new Vec3dCore(area.max.x, area.max.y + STEP, area.max.z));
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

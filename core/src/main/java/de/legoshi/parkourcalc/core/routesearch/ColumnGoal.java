package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

public final class ColumnGoal implements RouteGoal {

    private static final double TOP_INSET = 1.0e-3;
    private static final double SIDE_INSET = 0.2;

    private final int x;
    private final int z;
    private final int bottom;
    private final int top;
    private final AABB region;

    public ColumnGoal(int x, int z, int bottom, int top) {
        this.x = x;
        this.z = z;
        this.bottom = bottom;
        this.top = top;
        this.region = new AABB(new Vec3dCore(x + SIDE_INSET, bottom, z + SIDE_INSET),
                new Vec3dCore(x + 1.0 - SIDE_INSET, top - TOP_INSET, z + 1.0 - SIDE_INSET));
    }

    @Override
    public boolean reached(RouteProbe probe) {
        Vec3dCore p = probe.position;
        return probe.medium == Medium.LADDER && probe.wallCollision && p.y >= bottom && p.y < top && Math.floor(p.x) == x && Math.floor(p.z) == z;
    }

    @Override
    public AABB region() {
        return region;
    }

    public int x() {
        return x;
    }

    public int z() {
        return z;
    }

    public int bottom() {
        return bottom;
    }

    public int top() {
        return top;
    }
}

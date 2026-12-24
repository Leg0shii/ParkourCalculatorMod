package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

public final class WaterGoal implements RouteGoal {

    private static final double SIDE = RouteProbe.HALF_WIDTH - 1.0e-3;
    private static final double BELOW = 1.4 - 1.0e-3;
    private static final double ABOVE = 0.4 + 1.0e-3;
    private static final double SWIM_UP = 0.03999999910593033;
    private static final double DRAG = 0.800000011920929;
    private static final double SINK = 0.02;
    private static final int FLOAT_TICKS = 40;

    private final int x;
    private final int z;
    private final int bottom;
    private final int top;
    private final AABB region;

    public WaterGoal(int x, int z, int bottom, int top) {
        this.x = x;
        this.z = z;
        this.bottom = bottom;
        this.top = top;
        this.region = new AABB(new Vec3dCore(x - SIDE, top - 1.0, z - SIDE),
                new Vec3dCore(x + 1.0 + SIDE, top - ABOVE, z + 1.0 + SIDE));
    }

    @Override
    public boolean reached(RouteProbe probe) {
        Vec3dCore p = probe.position;
        Vec3dCore v = probe.velocity;
        return floats(p.x, p.y, p.z, v.x, v.y, v.z);
    }

    @Override
    public boolean mayReach(double px, double py, double pz, boolean wall, Medium medium) {
        return inside(px, py, pz);
    }

    public boolean floats(double px, double py, double pz, double vx, double vy, double vz) {
        for (int t = 0; t < FLOAT_TICKS; t++) {
            if (!inside(px, py, pz)) return false;
            double rise = vy + SWIM_UP;
            if (rise >= 0.0) return true;
            px += vx;
            py += rise;
            pz += vz;
            vx *= DRAG;
            vz *= DRAG;
            vy = rise * DRAG - SINK;
        }
        return false;
    }

    public double floatLead(double py, double vy) {
        double lead = 0.0;
        double share = 1.0;
        for (int t = 0; t < FLOAT_TICKS; t++) {
            if (py < bottom - BELOW || py >= top - ABOVE) return Double.NaN;
            double rise = vy + SWIM_UP;
            if (rise >= 0.0) return lead;
            lead += share;
            share *= DRAG;
            py += rise;
            vy = rise * DRAG - SINK;
        }
        return Double.NaN;
    }

    public AABB entry() {
        return new AABB(new Vec3dCore(x - SIDE, bottom - BELOW, z - SIDE), new Vec3dCore(x + 1.0 + SIDE, top - ABOVE, z + 1.0 + SIDE));
    }

    public boolean inside(double px, double py, double pz) {
        return px >= x - SIDE && px < x + 1.0 + SIDE && pz >= z - SIDE && pz < z + 1.0 + SIDE
                && py >= bottom - BELOW && py < top - ABOVE;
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

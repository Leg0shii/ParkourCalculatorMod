package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

public final class ColumnGoal implements RouteGoal {

    private static final double TOP_INSET = 1.0e-3;
    private static final double SIDE_INSET = 0.2;
    private static final double EDGE = 0.02;
    private static final double DRAG = 0.91;
    private static final double BRAKE = 0.005;
    private static final double LADDER_SPEED = 0.15;
    private static final int BRAKE_TICKS = 40;

    private final int x;
    private final int z;
    private final int bottom;
    private final int top;
    private final AABB region;
    private final boolean loose;

    public ColumnGoal(int x, int z, int bottom, int top) {
        this(x, z, bottom, top, false);
    }

    public ColumnGoal(int x, int z, int bottom, int top, boolean loose) {
        this.loose = loose;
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
        if (probe.medium != Medium.LADDER || p.y < bottom || p.y >= top || Math.floor(p.x) != x || Math.floor(p.z) != z) {
            return false;
        }
        if (probe.wallCollision) {
            return true;
        }
        return loose && below(p.y, probe.velocity.y) && stays(p.x - x, probe.velocity.x) && stays(p.z - z, probe.velocity.z);
    }

    @Override
    public boolean mayReach(double px, double py, double pz, boolean wall, Medium medium) {
        return medium == Medium.LADDER && (wall || loose) && py >= bottom && py < top && Math.floor(px) == x && Math.floor(pz) == z;
    }

    private boolean below(double y, double speed) {
        double w = speed;
        for (int t = 0; t < BRAKE_TICKS && w > 0.0; t++) {
            y += w;
            w = (w - 0.08) * 0.98;
        }
        return y < top - TOP_INSET;
    }

    private static boolean stays(double at, double speed) {
        double v = Math.max(-LADDER_SPEED, Math.min(LADDER_SPEED, speed));
        for (int t = 0; t < BRAKE_TICKS && v != 0.0; t++) {
            at += v;
            if (at < EDGE || at > 1.0 - EDGE) {
                return false;
            }
            double next = v * DRAG;
            if (next > 0.0) {
                next = Math.max(0.0, next - BRAKE);
            } else {
                next = Math.min(0.0, next + BRAKE);
            }
            v = next;
        }
        return true;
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

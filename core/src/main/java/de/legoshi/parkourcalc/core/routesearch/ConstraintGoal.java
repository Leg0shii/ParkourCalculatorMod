package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ConstraintGoal implements RouteGoal {

    private final List<RouteConstraint> constraints;
    private final AABB region;

    public ConstraintGoal(List<RouteConstraint> constraints) {
        List<RouteConstraint> own = new ArrayList<RouteConstraint>(constraints.size());
        for (RouteConstraint c : constraints) own.add(c.copy());
        this.constraints = Collections.unmodifiableList(own);
        this.region = regionOf(own);
    }

    public static List<RouteConstraint> standOn(List<AABB> boxes) {
        double minX = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        double top = -Double.MAX_VALUE;
        for (AABB b : boxes) {
            top = Math.max(top, b.max.y);
        }
        for (AABB b : boxes) {
            if (b.max.y < top - RouteConstraint.EQUAL_TOLERANCE) continue;
            minX = Math.min(minX, b.min.x);
            minZ = Math.min(minZ, b.min.z);
            maxX = Math.max(maxX, b.max.x);
            maxZ = Math.max(maxZ, b.max.z);
        }
        List<RouteConstraint> out = new ArrayList<RouteConstraint>(4);
        out.add(RouteConstraint.between(RouteConstraint.Field.X, minX - RouteProbe.HALF_WIDTH, maxX + RouteProbe.HALF_WIDTH));
        out.add(RouteConstraint.between(RouteConstraint.Field.Z, minZ - RouteProbe.HALF_WIDTH, maxZ + RouteProbe.HALF_WIDTH));
        out.add(RouteConstraint.scalar(RouteConstraint.Field.Y, RouteConstraint.Op.EQ, top));
        out.add(RouteConstraint.onGround());
        return out;
    }

    public static List<RouteConstraint> enter(int x, int y, int z) {
        List<RouteConstraint> out = new ArrayList<RouteConstraint>(3);
        out.add(RouteConstraint.between(RouteConstraint.Field.X, x - RouteProbe.HALF_WIDTH, x + 1 + RouteProbe.HALF_WIDTH));
        out.add(RouteConstraint.between(RouteConstraint.Field.Z, z - RouteProbe.HALF_WIDTH, z + 1 + RouteProbe.HALF_WIDTH));
        out.add(RouteConstraint.between(RouteConstraint.Field.Y, y - RouteProbe.HEIGHT, y + 1));
        return out;
    }

    public static List<RouteConstraint> forBlock(int x, int y, int z, List<AABB> boxes, boolean passable) {
        if (passable || boxes == null || boxes.isEmpty()) return enter(x, y, z);
        return standOn(boxes);
    }

    public List<RouteConstraint> constraints() {
        return constraints;
    }

    public boolean hasBounds() {
        for (RouteConstraint c : constraints) {
            if (c.field() != RouteConstraint.Field.GROUND) return true;
        }
        return false;
    }

    @Override
    public boolean reached(RouteProbe probe) {
        for (RouteConstraint c : constraints) {
            if (!c.holds(probe)) return false;
        }
        return true;
    }

    @Override
    public AABB region() {
        return region;
    }

    private static AABB regionOf(List<RouteConstraint> constraints) {
        double[] lo = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        double[] hi = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        for (RouteConstraint c : constraints) {
            if (c.field() == RouteConstraint.Field.GROUND) continue;
            int axis = c.field().ordinal();
            lo[axis] = Math.max(lo[axis], c.lowerBound());
            hi[axis] = Math.min(hi[axis], c.upperBound());
        }
        return new AABB(new Vec3dCore(lo[0], lo[1], lo[2]), new Vec3dCore(hi[0], hi[1], hi[2]));
    }
}

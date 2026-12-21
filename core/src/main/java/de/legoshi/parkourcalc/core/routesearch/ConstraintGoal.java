package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.render.ConstraintShapes;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ConstraintGoal implements RouteGoal {

    private final List<Constraint> constraints;
    private final AABB region;

    public ConstraintGoal(List<Constraint> tickConstraints) {
        this(tickConstraints, Double.NaN);
    }

    public ConstraintGoal(List<Constraint> tickConstraints, double surfaceHint) {
        List<Constraint> own = new ArrayList<Constraint>();
        if (tickConstraints != null) {
            for (Constraint c : tickConstraints) {
                if (counts(c)) own.add(c.copy());
            }
        }
        this.constraints = Collections.unmodifiableList(own);
        AABB r = regionOf(own);
        this.region = Double.isNaN(surfaceHint) || hasHeight(own) ? r
                : new AABB(new Vec3dCore(r.min.x, surfaceHint, r.min.z), new Vec3dCore(r.max.x, surfaceHint, r.max.z));
    }

    public static boolean counts(Constraint c) {
        return c.isEnabled() && !c.isRelative() && (c.getField() == Constraint.Field.X
                || c.getField() == Constraint.Field.Z || c.getField() == Constraint.Field.Y);
    }

    public static boolean hasHeight(List<Constraint> constraints) {
        for (Constraint c : constraints) {
            if (c.getField() == Constraint.Field.Y && c.isEnabled() && !c.isRelative()) return true;
        }
        return false;
    }

    public boolean hasPlace() {
        for (Constraint c : constraints) {
            if (c.getField() != Constraint.Field.Y) return true;
        }
        return false;
    }

    public boolean isEmpty() {
        return constraints.isEmpty();
    }

    public List<Constraint> constraints() {
        return constraints;
    }

    @Override
    public boolean reached(RouteProbe probe) {
        if (!probe.onGround) return false;
        for (Constraint c : constraints) {
            if (!ConstraintShapes.satisfied(c, probe.position)) return false;
        }
        return true;
    }

    @Override
    public boolean needsGround() {
        return true;
    }

    @Override
    public AABB region() {
        return region;
    }

    private static AABB regionOf(List<Constraint> constraints) {
        double minX = Double.NEGATIVE_INFINITY;
        double maxX = Double.POSITIVE_INFINITY;
        double minZ = Double.NEGATIVE_INFINITY;
        double maxZ = Double.POSITIVE_INFINITY;
        double minY = Double.NEGATIVE_INFINITY;
        double maxY = Double.POSITIVE_INFINITY;
        for (Constraint c : constraints) {
            double lo = lowerBound(c);
            double hi = upperBound(c);
            if (c.getField() == Constraint.Field.X) {
                minX = Math.max(minX, lo);
                maxX = Math.min(maxX, hi);
            } else if (c.getField() == Constraint.Field.Z) {
                minZ = Math.max(minZ, lo);
                maxZ = Math.min(maxZ, hi);
            } else {
                minY = Math.max(minY, lo);
                maxY = Math.min(maxY, hi);
            }
        }
        return new AABB(new Vec3dCore(minX, minY, minZ), new Vec3dCore(maxX, maxY, maxZ));
    }

    private static double lowerBound(Constraint c) {
        if (c.isRange()) return Math.min(c.getLo(), c.getHi());
        switch (c.getOp()) {
            case GT:
            case GE:
            case EQ:
                return c.getValue();
            default:
                return Double.NEGATIVE_INFINITY;
        }
    }

    private static double upperBound(Constraint c) {
        if (c.isRange()) return Math.max(c.getLo(), c.getHi());
        switch (c.getOp()) {
            case LT:
            case LE:
            case EQ:
                return c.getValue();
            default:
                return Double.POSITIVE_INFINITY;
        }
    }
}

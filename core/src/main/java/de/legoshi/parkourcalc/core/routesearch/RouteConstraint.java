package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.Vec3dCore;

public final class RouteConstraint {

    public enum Field {
        X("X"), Y("Y"), Z("Z"), GROUND("Ground");

        public final String label;

        Field(String label) {
            this.label = label;
        }
    }

    public enum Op {
        GT(">"), LT("<"), GE(">="), LE("<="), EQ("="), BETWEEN("( )");

        public final String label;

        Op(String label) {
            this.label = label;
        }
    }

    public static final double EQUAL_TOLERANCE = 1.0e-6;

    private Field field;
    private Op op;
    private double value;
    private double hi;

    private RouteConstraint(Field field, Op op, double value, double hi) {
        this.field = field;
        this.op = op;
        this.value = value;
        this.hi = hi;
    }

    public static RouteConstraint scalar(Field field, Op op, double value) {
        return new RouteConstraint(field, op == Op.BETWEEN ? Op.EQ : op, value, value);
    }

    public static RouteConstraint between(Field field, double lo, double hi) {
        return new RouteConstraint(field, Op.BETWEEN, Math.min(lo, hi), Math.max(lo, hi));
    }

    public static RouteConstraint onGround() {
        return new RouteConstraint(Field.GROUND, Op.EQ, 1.0, 1.0);
    }

    public RouteConstraint copy() {
        return new RouteConstraint(field, op, value, hi);
    }

    public Field field() {
        return field;
    }

    public Op op() {
        return op;
    }

    public double value() {
        return value;
    }

    public double lo() {
        return value;
    }

    public double hi() {
        return hi;
    }

    public void setField(Field next) {
        field = next;
    }

    public void setOp(Op next) {
        if (next == Op.BETWEEN && op != Op.BETWEEN) hi = value;
        op = next;
    }

    public void setValue(double v) {
        value = v;
    }

    public void setHi(double v) {
        hi = v;
    }

    public boolean holds(RouteProbe probe) {
        if (field == Field.GROUND) return probe.onGround;
        double v = coordinate(probe.position);
        switch (op) {
            case GT:
                return v > value;
            case LT:
                return v < value;
            case GE:
                return v >= value;
            case LE:
                return v <= value;
            case EQ:
                return Math.abs(v - value) <= EQUAL_TOLERANCE;
            default:
                return v > Math.min(value, hi) && v < Math.max(value, hi);
        }
    }

    double lowerBound() {
        switch (op) {
            case GT:
            case GE:
            case EQ:
                return value;
            case BETWEEN:
                return Math.min(value, hi);
            default:
                return Double.NEGATIVE_INFINITY;
        }
    }

    double upperBound() {
        switch (op) {
            case LT:
            case LE:
            case EQ:
                return value;
            case BETWEEN:
                return Math.max(value, hi);
            default:
                return Double.POSITIVE_INFINITY;
        }
    }

    private double coordinate(Vec3dCore p) {
        if (field == Field.X) return p.x;
        if (field == Field.Y) return p.y;
        return p.z;
    }
}

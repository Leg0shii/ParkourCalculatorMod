package de.legoshi.parkourcalc.core.anglesolver;

/**
 * One per-tick constraint. Every field (X/Z/F/dX/dZ/dF) accepts either a scalar comparison or a
 * range; the op carries the form (IN = range). Changing the op across that boundary converts
 * the values: entering a range seeds [value, value], leaving one keeps the lower bound.
 *
 * <p>RT is the exception: it constrains how many run ticks the run-ticks search may insert before the
 * jump on this tick, so the angle solver ignores it entirely (see RunTicksFilter).
 */
public final class Constraint {

    public enum Field {
        X("X"),
        Z("Z"),
        Y("Y"),
        F("F"),
        DX("dX"),
        DZ("dZ"),
        DF("dF"),
        RT("RT");

        public final String label;

        Field(String label) {
            this.label = label;
        }
    }

    public enum Op {
        GT(">"),
        LT("<"),
        GE(">="),
        LE("<="),
        EQ("="),
        IN("∈");

        public final String glyph;

        Op(String glyph) {
            this.glyph = glyph;
        }
    }

    private Field field;
    private Op op;
    private double value;
    private double lo;
    private double hi;
    private boolean loInclusive;
    private boolean hiInclusive;
    private Integer refTick;
    private boolean vsOther;
    /** A disabled constraint keeps its definition but is invisible to the solver. */
    private boolean enabled = true;

    private Constraint(Field field, Op op, double value) {
        this.field = field;
        this.op = op;
        this.value = whole(field, value);
    }

    public static Constraint scalar(Field field, Op op, double value) {
        return new Constraint(field, field == Field.DF ? dfOp(op) : op, value);
    }

    private static Op dfOp(Op op) {
        if (op == Op.GT) return Op.GE;
        if (op == Op.LT) return Op.LE;
        return op;
    }

    public static Constraint range(Field field, double lo, double hi, boolean loInclusive, boolean hiInclusive) {
        Constraint c = new Constraint(field, Op.IN, 0);
        c.lo = whole(field, lo);
        c.hi = whole(field, hi);
        c.loInclusive = loInclusive;
        c.hiInclusive = hiInclusive;
        return c;
    }

    public Field getField() {
        return field;
    }

    public void setField(Field next) {
        this.field = next;
        if (next != Field.X && next != Field.Z) refTick = null;
        if (next != Field.DX && next != Field.DZ) vsOther = false;
        if (next == Field.DF) {
            op = Op.EQ;
            value = 0.0;
        }
        value = whole(next, value);
        lo = whole(next, lo);
        hi = whole(next, hi);
    }

    public boolean isWholeNumber() {
        return field == Field.RT;
    }

    private static double whole(Field field, double v) {
        if (field != Field.RT || Double.isNaN(v) || Double.isInfinite(v)) return v;
        return Math.floor(v + 0.5);
    }

    public Integer getRefTick() {
        return refTick;
    }

    public void setRefTick(Integer refTick) {
        this.refTick = (field == Field.X || field == Field.Z) ? refTick : null;
    }

    public boolean isRelative() {
        return refTick != null;
    }

    public boolean isVsOther() {
        return vsOther;
    }

    public void setVsOther(boolean vsOther) {
        this.vsOther = vsOther && (field == Field.DX || field == Field.DZ);
    }

    public boolean isVsDz() {
        return isVsOther();
    }

    public void setVsDz(boolean vsDz) {
        setVsOther(vsDz);
    }

    public Op getOp() {
        return op;
    }

    public void setOp(Op op) {
        if (field == Field.DF) {
            op = dfOp(op);
            if (op == Op.EQ) value = 0.0;
        }
        if (op == Op.IN && this.op != Op.IN) {
            lo = value;
            hi = value;
            loInclusive = true;
            hiInclusive = true;
        } else if (op != Op.IN && this.op == Op.IN) {
            value = field == Field.DF && op == Op.EQ ? 0.0 : Math.min(lo, hi);
        }
        this.op = op;
    }

    public double getValue() {
        return value;
    }

    public void setValue(double value) {
        this.value = whole(field, value);
    }

    public double getLo() {
        return Math.min(lo, hi);
    }

    public void setLo(double lo) {
        this.lo = whole(field, lo);
    }

    public double getHi() {
        return Math.max(lo, hi);
    }

    public double getTypedLo() {
        return lo;
    }

    public double getTypedHi() {
        return hi;
    }

    public void orderRange() {
        if (lo <= hi) return;
        double t = lo;
        lo = hi;
        hi = t;
    }

    public void setHi(double hi) {
        this.hi = whole(field, hi);
    }

    public boolean isLoInclusive() {
        return loInclusive;
    }

    public boolean isHiInclusive() {
        return hiInclusive;
    }

    public void setInclusive(boolean lo, boolean hi) {
        this.loInclusive = lo;
        this.hiInclusive = hi;
    }

    public boolean isRange() {
        return op == Op.IN;
    }

    public boolean isDirectionalDf() {
        return field == Field.DF && !isRange() && (op == Op.GE || op == Op.LE);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Constraint resolvedAgainst(double base) {
        if (refTick == null) return this;
        Constraint r = copy();
        r.setRefTick(null);
        r.setValue(r.getValue() + base);
        double lo = r.getLo() + base;
        double hi = r.getHi() + base;
        r.setLo(lo);
        r.setHi(hi);
        return r;
    }

    public Constraint copy() {
        Constraint c = new Constraint(field, op, value);
        c.lo = lo;
        c.hi = hi;
        c.loInclusive = loInclusive;
        c.hiInclusive = hiInclusive;
        c.enabled = enabled;
        c.refTick = refTick;
        c.vsOther = vsOther;
        return c;
    }
}

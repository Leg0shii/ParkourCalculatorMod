package de.legoshi.parkourcalc.core.fastsim;

final class ExactLandSet extends ProofSet {

    final ProofSet own;
    final ExactLandStep step;
    final boolean moved;
    private final Sneak sneak;

    private static final class Sneak {
        double push = Double.POSITIVE_INFINITY;
        double keep = Double.NaN;
        ProofSet pushed;
        ExactLandStep step;
        boolean clamped;

        void restart() {
            clamped = false;
            push = Double.POSITIVE_INFINITY;
            keep = Double.NaN;
            pushed = null;
            step = null;
        }
    }

    private ExactLandSet(ProofSet own, ExactLandStep step, boolean moved, Sneak sneak) {
        super(own.shape, null);
        this.own = own;
        this.step = step;
        this.moved = moved;
        this.sneak = sneak;
    }

    static ExactLandSet of(ProofSet own) {
        return new ExactLandSet(own, new ExactLandStep(), false, new Sneak());
    }

    static ProofSet inner(ProofSet set) {
        return set instanceof ExactLandSet ? ((ExactLandSet) set).own : set;
    }

    static final double KNIFE = Double.parseDouble(System.getProperty("pkc.land.knife", "0"));

    static ExactLandStep step(ProofSet set) {
        if (!(set instanceof ExactLandSet)) return null;
        ExactLandStep step = ((ExactLandSet) set).step;
        return KNIFE == 0.0 ? step : inside(step.copy());
    }

    private static ExactLandStep inside(ExactLandStep step) {
        for (int axis = 0; axis < 2; axis++) {
            if (!step.free(axis)) continue;
            for (int side = 0; side < 2; side++) {
                double by = side == 0 ? KNIFE : -KNIFE;
                step.next[2 * axis + side] += by;
                step.after[2 * axis + side] += by;
            }
        }
        return step;
    }

    static void pace(ProofSet set, int pace) {
        if (set instanceof ExactLandSet) ((ExactLandSet) set).step.pace = pace;
    }

    ExactLandStep sneaked(ProofSet after) {
        if (sneak.clamped || sneak.pushed == null || Double.isNaN(sneak.keep) || sneak.step.unknown) return null;
        ExactLandStep out = new ExactLandStep();
        out.crept = true;
        out.push = sneak.push;
        out.slow = sneak.step.slow;
        System.arraycopy(sneak.step.place, 0, out.place, 0, 4);
        for (int axis = 0; axis < 2; axis++) {
            double x = 1 - axis;
            double low = -after.support(-x, -axis, 0.0);
            double high = after.support(x, axis, 0.0);
            double slowest = -after.supportSpeed(-x, -axis);
            double fastest = after.supportSpeed(x, axis);
            out.keep[axis] = sneak.keep;
            if (high - low < TIGHT && Math.max(Math.abs(slowest), Math.abs(fastest)) < TIGHT) {
                out.stop[axis] = 0.5 * (low + high);
                continue;
            }
            if (fastest > sneak.keep * sneak.pushed.supportSpeed(x, axis) + SAME || slowest < -sneak.keep * sneak.pushed.supportSpeed(-x, -axis) - SAME) return null;
            ExactLandStep.cut(out.after, axis, low, high);
        }
        return out;
    }

    private static final double TIGHT = 1.0e-6;
    private static final double SAME = 1.0e-5;

    private ExactLandSet with(ProofSet set, ExactLandStep next) {
        return set == null ? null : new ExactLandSet(set, next, moved, sneak);
    }

    @Override
    ProofSet copy() {
        return with(own.copy(), step.copy());
    }

    @Override
    boolean isPaired() {
        return own.isPaired();
    }

    @Override
    ProofSet paired() {
        return with(own.paired(), step.copy());
    }

    @Override
    boolean empty() {
        return own.empty();
    }

    @Override
    boolean contains(double x, double z, double vx, double vz, double tolerance) {
        return own.contains(x, z, vx, vz, tolerance);
    }

    @Override
    double support(double dx, double dz, double lead) {
        return own.support(dx, dz, lead);
    }

    @Override
    double supportSpeed(double dx, double dz) {
        return own.supportSpeed(dx, dz);
    }

    @Override
    double at(int p, double lead) {
        return own.at(p, lead);
    }

    @Override
    boolean join(ProofSet other) {
        throw new IllegalStateException("one way only");
    }

    @Override
    ProofSet stopSlow(double limit) {
        ExactLandStep next = step.copy();
        if (moved || step.web) {
            next.lose();
        } else {
            sneak.restart();
        }
        next.slow = limit;
        return with(own.stopSlow(limit), next);
    }

    @Override
    ProofSet clampSpeed(double limit) {
        ExactLandStep next = step.copy();
        if (moved || step.web) next.lose();
        else sneak.clamped = true;
        next.clamp = limit;
        return with(own.clampSpeed(limit), next);
    }

    @Override
    ProofSet push(double radius) {
        ExactLandStep next = step.copy();
        if (moved || step.web || step.push > 0.0) next.lose();
        next.push = Math.max(step.push, radius);
        ProofSet after = own.push(radius);
        if (radius < sneak.push && after != null) {
            sneak.push = radius;
            sneak.pushed = after;
            sneak.step = next;
        }
        return with(after, next);
    }

    ExactLandSet slowed(ProofSet after) {
        ExactLandStep next = step.copy();
        next.web = !step.unknown && !moved;
        next.unknown = true;
        return with(after, next);
    }

    @Override
    ProofSet cutPlace(int axis, double low, double high) {
        ExactLandStep next = step.copy();
        ExactLandStep.cut(moved ? next.after : next.place, axis, low, high);
        return with(own.cutPlace(axis, low, high), next);
    }

    @Override
    ProofSet cutAlong(int up, double top, double bottom) {
        return with(own.cutAlong(up, top, bottom), step);
    }

    @Override
    ProofSet cutNext(int axis, double low, double high) {
        ExactLandStep next = step.copy();
        ExactLandStep.cut(moved ? next.ahead : next.next, axis, low, high);
        return with(own.cutNext(axis, low, high), next);
    }

    @Override
    ProofSet cutSpeed(int axis, double low, double high) {
        throw new IllegalStateException("no speed rows");
    }

    @Override
    ProofSet advance(double stopX, double stopZ, double keepX, double keepZ) {
        ExactLandStep next = step.copy();
        if (moved) next.lose();
        next.stop[0] = stopX;
        next.stop[1] = stopZ;
        next.keep[0] = keepX;
        next.keep[1] = keepZ;
        ProofSet after = own.advance(stopX, stopZ, keepX, keepZ);
        if (Double.isNaN(sneak.keep)) sneak.keep = Double.isNaN(stopX) ? keepX : Double.isNaN(stopZ) ? keepZ : Double.NaN;
        return after == null ? null : new ExactLandSet(after, next, true, sneak);
    }
}

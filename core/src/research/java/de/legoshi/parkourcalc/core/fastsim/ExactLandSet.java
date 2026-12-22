package de.legoshi.parkourcalc.core.fastsim;

final class ExactLandSet extends ProofSet {

    final ProofSet own;
    final ExactLandStep step;
    final boolean moved;

    private ExactLandSet(ProofSet own, ExactLandStep step, boolean moved) {
        super(null);
        this.own = own;
        this.step = step;
        this.moved = moved;
    }

    static ExactLandSet of(ProofSet own) {
        return new ExactLandSet(own, new ExactLandStep(), false);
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

    private ExactLandSet with(ProofSet set, ExactLandStep next) {
        return set == null ? null : new ExactLandSet(set, next, moved);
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
        if (moved) next.unknown = true;
        next.slow = limit;
        return with(own.stopSlow(limit), next);
    }

    @Override
    ProofSet clampSpeed(double limit) {
        ExactLandStep next = step.copy();
        if (moved) next.unknown = true;
        next.clamp = limit;
        return with(own.clampSpeed(limit), next);
    }

    @Override
    ProofSet push(double radius) {
        ExactLandStep next = step.copy();
        if (moved || step.push > 0.0) next.unknown = true;
        next.push = Math.max(step.push, radius);
        return with(own.push(radius), next);
    }

    @Override
    ProofSet cutPlace(int axis, double low, double high) {
        ExactLandStep next = step.copy();
        ExactLandStep.cut(moved ? next.after : next.place, axis, low, high);
        return with(own.cutPlace(axis, low, high), next);
    }

    @Override
    ProofSet cutNext(int axis, double low, double high) {
        ExactLandStep next = step.copy();
        ExactLandStep.cut(next.next, axis, low, high);
        return with(own.cutNext(axis, low, high), next);
    }

    @Override
    ProofSet cutSpeed(int axis, double low, double high) {
        throw new IllegalStateException("no speed rows");
    }

    @Override
    ProofSet advance(double stopX, double stopZ, double keepX, double keepZ) {
        ExactLandStep next = step.copy();
        if (moved) next.unknown = true;
        next.stop[0] = stopX;
        next.stop[1] = stopZ;
        next.keep[0] = keepX;
        next.keep[1] = keepZ;
        ProofSet after = own.advance(stopX, stopZ, keepX, keepZ);
        return after == null ? null : new ExactLandSet(after, next, true);
    }
}

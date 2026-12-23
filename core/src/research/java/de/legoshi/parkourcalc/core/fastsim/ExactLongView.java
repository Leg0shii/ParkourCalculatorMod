package de.legoshi.parkourcalc.core.fastsim;

final class ExactLongView extends ProofSet {

    private final double[] value;

    ExactLongView(double[] value) {
        super(null);
        this.value = value;
    }

    @Override
    double support(double dx, double dz, double lead) {
        return ExactLongBox.support(value, dx, dz, lead, false);
    }

    @Override
    double supportSpeed(double dx, double dz) {
        return ExactLongBox.support(value, dx, dz, 0.0, true);
    }
}

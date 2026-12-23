package de.legoshi.parkourcalc.core.fastsim;

final class ExactDeepest implements ExactLookAhead {

    private static final double ROOM = 1.0e-6;

    private final double deepest;

    ExactDeepest(double deepest) {
        this.deepest = deepest - ROOM;
    }

    @Override
    public boolean dead(ProofNode node, int ticksLeft) {
        return node.high < deepest;
    }

    @Override
    public boolean rough(ProofNode node, int ticksLeft) {
        return node.high < deepest;
    }

    @Override
    public boolean always() {
        return true;
    }

    @Override
    public boolean swims() {
        return true;
    }
}

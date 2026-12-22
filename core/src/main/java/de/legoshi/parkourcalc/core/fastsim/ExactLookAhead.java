package de.legoshi.parkourcalc.core.fastsim;

interface ExactLookAhead {

    boolean dead(ProofNode node, int ticksLeft);

    default boolean always() {
        return false;
    }

    default boolean swims() {
        return false;
    }

    default boolean always() {
        return false;
    }
}

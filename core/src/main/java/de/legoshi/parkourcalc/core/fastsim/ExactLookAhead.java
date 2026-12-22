package de.legoshi.parkourcalc.core.fastsim;

interface ExactLookAhead {

    boolean dead(ProofNode node, int ticksLeft);

    default boolean swims() {
        return false;
    }
}

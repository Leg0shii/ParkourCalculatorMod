package de.legoshi.parkourcalc.core.fastsim;

final class ExactGaitMatch {

    private static final int FLAGS = ProofNode.CONTACT | ProofNode.SLOW;

    private ExactGaitMatch() {
    }

    static boolean matches(int nodeGait, FastPlayer p) {
        return (nodeGait & FLAGS & ~ProofNode.gait(p)) == 0;
    }
}

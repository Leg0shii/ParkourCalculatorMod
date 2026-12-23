package de.legoshi.parkourcalc.core.fastsim;

final class ExactReport {

    int refused = -1;
    ExactChain open;
    boolean unsupported;
    boolean leftRegion;
    boolean stopped;
    boolean found;
    ExactCase problem;
    long nodes;
    long made;
    int passes;
    double seconds;

    boolean certain() {
        return ProofSet.INWARD == 0.0 && !unsupported && !leftRegion && problem.unseen().isEmpty();
    }
}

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
    double seconds;

    boolean certain() {
        return !unsupported && !leftRegion && problem.unseen().isEmpty();
    }
}

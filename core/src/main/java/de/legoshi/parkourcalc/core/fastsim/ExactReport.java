package de.legoshi.parkourcalc.core.fastsim;

final class ExactReport {

    int refused = -1;
    ExactChain open;
    boolean unsupported;
    boolean leftRegion;
    boolean stopped;
    boolean found;
    String unseen = "";
    long nodes;
    long made;
    int passes;
    double seconds;

    boolean certain() {
        return !unsupported && !leftRegion && unseen.isEmpty();
    }
}

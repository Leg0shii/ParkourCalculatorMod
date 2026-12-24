package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;

final class ExactRivalParts {


    static final class Part {
        final List<List<ProofSearch.Entry>> kept;
        final long used;
        final int depth;
        final String name;
        final double share;
        int asked = Integer.MAX_VALUE;
        int silent;
        int same;
        double coarse = Double.POSITIVE_INFINITY;
        int level;
        int at = -1;
        ExactLearn learned;

        Part(List<List<ProofSearch.Entry>> kept, long used, int depth, String name, double share) {
            this.kept = kept;
            this.used = used;
            this.depth = depth;
            this.name = name;
            this.share = share;
        }
    }


    private ExactRivalParts() {
    }

}

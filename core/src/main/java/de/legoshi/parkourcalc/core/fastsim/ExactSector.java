package de.legoshi.parkourcalc.core.fastsim;

final class ExactSector {

    private final double least;
    private final double most;
    private final double midX;
    private final double midZ;
    private final double edge;
    private final double[] side = new double[4];

    ExactSector(double least, double most, int which, int count) {
        this.least = least;
        this.most = most;
        double half = StrictMath.PI / count;
        double turn = 2 * which * half;
        midX = StrictMath.cos(turn);
        midZ = StrictMath.sin(turn);
        edge = StrictMath.cos(half);
        for (int i = 0; i < 2; i++) {
            double at = turn + (i == 0 ? -half : half);
            side[2 * i] = StrictMath.cos(at);
            side[2 * i + 1] = StrictMath.sin(at);
        }
    }

    double support(double x, double z) {
        double size = Math.sqrt(x * x + z * z);
        double pad = 1.0e-14 * size;
        if (x * midX + z * midZ >= edge * size - pad) return most * size + pad;
        double best = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 4; i += 2) {
            double along = x * side[i] + z * side[i + 1];
            best = Math.max(best, along * (along > 0.0 ? most : least));
        }
        return best + pad;
    }
}

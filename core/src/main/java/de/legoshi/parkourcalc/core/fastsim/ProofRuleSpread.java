package de.legoshi.parkourcalc.core.fastsim;

final class ProofRuleSpread {

    private static final int SIDES = 16;
    private static final double GROWTH = 1.0e-8;
    private static final double[] DX = new double[SIDES];
    private static final double[] DZ = new double[SIDES];

    static {
        for (int i = 0; i < SIDES; i++) {
            DX[i] = i == SIDES / 4 || i == 3 * SIDES / 4 ? 0 : StrictMath.cos(2 * StrictMath.PI * i / SIDES);
            DZ[i] = i == 0 || i == SIDES / 2 ? 0 : StrictMath.sin(2 * StrictMath.PI * i / SIDES);
        }
    }

    private final double[] place = new double[SIDES];
    private final double[] speed = new double[SIDES];
    private final double[] slowest = new double[2];
    private final double[] fastest = new double[2];
    private double[] speeds;
    private final boolean whole;

    ProofRuleSpread(ProofSet moved, int fullAxis) {
        whole = fullAxis >= 0;
        fastest[0] = moved.supportSpeed(1, 0);
        slowest[0] = -moved.supportSpeed(-1, 0);
        fastest[1] = moved.supportSpeed(0, 1);
        slowest[1] = -moved.supportSpeed(0, -1);
        for (int i = 0; i < SIDES; i++) {
            speed[i] = moved.supportSpeed(DX[i], DZ[i]);
            double stay = moved.support(DX[i], DZ[i], 0);
            double go = moved.support(DX[i], DZ[i], 1);
            double onlyX = Math.min(stay + most(0, DX[i]), go + most(1, -DZ[i]));
            double onlyZ = Math.min(stay + most(1, DZ[i]), go + most(0, -DX[i]));
            double kept = fullAxis == 0 ? onlyX : fullAxis == 1 ? onlyZ : Math.max(stay, Math.max(onlyX, onlyZ));
            place[i] = Math.max(go, kept) + GROWTH;
        }
    }

    boolean whole() {
        return whole;
    }

    private double most(int axis, double share) {
        return Math.max(share * slowest[axis], share * fastest[axis]);
    }

    double[][] polygons(double ax, double bx, double az, double bz, boolean stopX, boolean stopZ) {
        double[] places;
        double[] moves;
        if (stopX) {
            az = Math.max(az, -place[3 * SIDES / 4]);
            bz = Math.min(bz, place[SIDES / 4]);
            if (az > bz) return null;
            places = new double[] {ax, az, ax, bz};
            moves = new double[] {0, slowest[1], 0, fastest[1]};
        } else if (stopZ) {
            ax = Math.max(ax, -place[SIDES / 2]);
            bx = Math.min(bx, place[0]);
            if (ax > bx) return null;
            places = new double[] {ax, az, bx, az};
            moves = new double[] {slowest[0], 0, fastest[0], 0};
        } else {
            places = clip(new double[] {ax, az, bx, az, bx, bz, ax, bz}, place);
            if (places == null) return null;
            if (speeds == null) {
                speeds = clip(new double[] {slowest[0], slowest[1], fastest[0], slowest[1], fastest[0], fastest[1], slowest[0], fastest[1]}, speed);
            }
            moves = speeds;
            if (moves == null) return null;
        }
        return new double[][] {places, moves};
    }

    private static boolean within(double[] shape, double dx, double dz, double limit) {
        for (int k = 0; k < shape.length; k += 2) {
            if (!(dx * shape[k] + dz * shape[k + 1] - limit <= 0)) return false;
        }
        return true;
    }

    private static double[] clip(double[] shape, double[] bound) {
        for (int i = 0; i < SIDES; i++) {
            double limit = bound[i] + GROWTH;
            if (within(shape, DX[i], DZ[i], limit)) continue;
            int n = shape.length / 2;
            double[] next = new double[shape.length + 4];
            int m = 0;
            for (int k = 0; k < n; k++) {
                double x0 = shape[2 * k];
                double z0 = shape[2 * k + 1];
                double x1 = shape[2 * ((k + 1) % n)];
                double z1 = shape[2 * ((k + 1) % n) + 1];
                double d0 = DX[i] * x0 + DZ[i] * z0 - limit;
                double d1 = DX[i] * x1 + DZ[i] * z1 - limit;
                if (d0 <= 0) {
                    next[m++] = x0;
                    next[m++] = z0;
                }
                if (d0 < 0 && d1 > 0 || d0 > 0 && d1 < 0) {
                    double t = d0 / (d0 - d1);
                    if (m + 2 > next.length) next = java.util.Arrays.copyOf(next, next.length * 2);
                    next[m++] = x0 + t * (x1 - x0);
                    next[m++] = z0 + t * (z1 - z0);
                }
            }
            if (m == 0) return null;
            shape = java.util.Arrays.copyOf(next, m);
        }
        return shape;
    }

    static ProofSet product(double[] places, double[] moves, double keep, ProofSet like) {
        if (like instanceof ProofBox) return ProofBox.hull(places, moves, keep);
        if (!ProofPair.ON) return ProofSet.hull(like.shape, places, moves, keep);
        double[] outerPlaces = outer(places, like.shape.angles);
        ProofSet all = null;
        for (int i = 0; i < outerPlaces.length; i += 2) {
            for (int k = 0; k < moves.length; k += 2) {
                ProofSet one = ProofSet.point(like.shape, outerPlaces[i], outerPlaces[i + 1], keep * moves[k], keep * moves[k + 1], true);
                if (all == null) all = one;
                else all.join(one);
            }
        }
        return all;
    }

    private static double[] outer(double[] shape, int angles) {
        int n = shape.length / 2;
        boolean[] kept = new boolean[n];
        int count = 0;
        for (int a = 0; a < angles; a++) {
            double dx = StrictMath.cos(2 * StrictMath.PI * a / angles);
            double dz = StrictMath.sin(2 * StrictMath.PI * a / angles);
            int best = 0;
            double most = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < n; i++) {
                double value = dx * (shape[2 * i] - shape[0]) + dz * (shape[2 * i + 1] - shape[1]);
                if (value > most + 1.0e-12) {
                    most = value;
                    best = i;
                }
            }
            if (!kept[best]) {
                kept[best] = true;
                count++;
            }
        }
        double[] out = new double[2 * count];
        int m = 0;
        for (int i = 0; i < n; i++) {
            if (!kept[i]) continue;
            out[m++] = shape[2 * i];
            out[m++] = shape[2 * i + 1];
        }
        return out;
    }
}

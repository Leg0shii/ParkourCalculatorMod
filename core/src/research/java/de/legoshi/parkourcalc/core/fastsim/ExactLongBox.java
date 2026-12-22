package de.legoshi.parkourcalc.core.fastsim;

final class ExactLongBox {

    static final int SIDES = 8;
    static final int SIZE = 24;
    static final int NEXT = 8;
    static final int SPEED = 16;
    static final double HALF_ROOT = StrictMath.sqrt(0.5);
    static final double[] DX = {1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT, 0, HALF_ROOT};
    static final double[] DZ = {0, HALF_ROOT, 1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT};
    static final double PAD = 1.0e-10;
    private static final double GAP = 1.0e-8;

    private ExactLongBox() {
    }

    static double[] around(double x0, double x1, double z0, double z1, double vx0, double vx1, double vz0, double vz1) {
        double[] o = new double[SIZE];
        for (int d = 0; d < SIDES; d++) {
            o[d] = Math.max(DX[d] * x0, DX[d] * x1) + Math.max(DZ[d] * z0, DZ[d] * z1) + PAD;
            o[SPEED + d] = Math.max(DX[d] * vx0, DX[d] * vx1) + Math.max(DZ[d] * vz0, DZ[d] * vz1) + PAD;
            o[NEXT + d] = o[d] + o[SPEED + d];
        }
        return o;
    }

    static double[] of(ProofSet set) {
        double[] o = new double[SIZE];
        for (int d = 0; d < SIDES; d++) {
            o[d] = set.support(DX[d], DZ[d], 0.0) + PAD;
            o[NEXT + d] = set.support(DX[d], DZ[d], 1.0) + PAD;
            o[SPEED + d] = set.supportSpeed(DX[d], DZ[d]) + PAD;
        }
        return o;
    }

    static void inflate(double[] a, double slop, double slip) {
        for (int d = 0; d < SIDES; d++) {
            a[d] += slop;
            a[NEXT + d] += slop + slip;
            a[SPEED + d] += slip;
        }
    }

    static boolean within(double[] a, double[] b) {
        for (int i = 0; i < SIZE; i++) if (a[i] > b[i] + 1.0e-12) return false;
        return true;
    }

    static void join(double[] a, double[] b) {
        for (int i = 0; i < SIZE; i++) if (b[i] > a[i]) a[i] = b[i];
    }

    static boolean empty(double[] a) {
        for (int c = 0; c < SIZE; c += SIDES) for (int d = c; d < c + SIDES / 2; d++) if (a[d] + a[d + SIDES / 2] < -GAP) return true;
        return false;
    }

    static boolean contains(double[] a, double x, double z, double vx, double vz, double tolerance) {
        for (int d = 0; d < SIDES; d++) {
            double p = DX[d] * x + DZ[d] * z;
            double v = DX[d] * vx + DZ[d] * vz;
            if (p > a[d] + tolerance || v > a[SPEED + d] + tolerance || p + v > a[NEXT + d] + 2 * tolerance) return false;
        }
        return true;
    }

    private static int side(int axis, double sign) {
        return axis == 0 ? sign >= 0 ? 0 : 4 : sign >= 0 ? 2 : 6;
    }

    static double value(double[] a, int d, double lead) {
        if (lead == 0.0) return a[d];
        if (lead == 1.0) return a[NEXT + d];
        if (lead < 0.0) return a[d] - lead * a[SPEED + (d + 4 & 7)];
        double own = a[d] + lead * a[SPEED + d];
        if (lead > 1.0) return Math.min(own, a[NEXT + d] + (lead - 1.0) * a[SPEED + d]);
        return Math.min(own, Math.min((1.0 - lead) * a[d] + lead * a[NEXT + d], a[NEXT + d] + (1.0 - lead) * a[SPEED + (d + 4 & 7)]));
    }

    static double support(double[] a, double dx, double dz, double lead, boolean onlySpeed) {
        double ax = Math.abs(dx);
        double az = Math.abs(dz);
        double both = Math.min(ax, az);
        double sum = 0.0;
        if (ax > both) sum += (ax - both) * one(a, dx > 0 ? 0 : 4, lead, onlySpeed);
        if (az > both) sum += (az - both) * one(a, dz > 0 ? 2 : 6, lead, onlySpeed);
        if (both > 0) sum += both / HALF_ROOT * one(a, dx > 0 ? dz > 0 ? 1 : 7 : dz > 0 ? 3 : 5, lead, onlySpeed);
        return sum + PAD;
    }

    private static double one(double[] a, int d, double lead, boolean onlySpeed) {
        return onlySpeed ? a[SPEED + d] : value(a, d, lead);
    }

    static void slow(double[] a, double[] o, double limit) {
        System.arraycopy(a, 0, o, 0, SIZE);
        slowed(o, 0, limit);
        slowed(o, 1, limit);
    }

    private static void slowed(double[] a, int axis, double limit) {
        double high = a[SPEED + side(axis, 1)];
        double low = -a[SPEED + side(axis, -1)];
        if (low >= limit || high <= -limit) return;
        boolean both = low < -limit || high > limit;
        double up = a[SPEED + side(1 - axis, 1)];
        double down = a[SPEED + side(1 - axis, -1)];
        for (int d = 0; d < SIDES; d++) {
            double own = Math.abs(axis == 0 ? DX[d] : DZ[d]);
            double other = axis == 0 ? DZ[d] : DX[d];
            double speed = Math.abs(other) * (other >= 0 ? up : down) + PAD;
            double next = Math.min(a[NEXT + d] + own * limit, a[d] + speed) + PAD;
            a[SPEED + d] = both ? Math.max(a[SPEED + d], speed) : speed;
            a[NEXT + d] = both ? Math.max(a[NEXT + d], next) : next;
        }
    }

    static void push(double[] a, double[] o, double radius) {
        for (int d = 0; d < SIDES; d++) {
            o[d] = a[d];
            o[NEXT + d] = a[NEXT + d] + radius + PAD;
            o[SPEED + d] = a[SPEED + d] + radius + PAD;
        }
    }

    static void clamp(double[] a, double[] o, double limit) {
        System.arraycopy(a, 0, o, 0, SIDES);
        for (int d = 0; d < SIDES; d += 2) o[SPEED + d] = Math.max(-limit, Math.min(limit, a[SPEED + d]));
        for (int d = 0; d < SIDES; d++) {
            if ((d & 1) == 1) o[SPEED + d] = HALF_ROOT * (o[SPEED + side(0, DX[d])] + o[SPEED + side(1, DZ[d])]) + PAD;
            o[NEXT + d] = o[d] + o[SPEED + d] + PAD;
        }
    }

    static boolean untouched(double[] a, int column, int axis, double low, double high) {
        return a[column + side(axis, 1)] <= high && a[column + side(axis, -1)] <= -low;
    }

    static boolean cut(double[] a, double[] o, int column, int axis, double low, double high) {
        int up = column + side(axis, 1);
        int down = column + side(axis, -1);
        double most = Math.min(a[up], high);
        double least = Math.min(a[down], -low);
        if (most + least < -GAP) return false;
        System.arraycopy(a, 0, o, 0, SIZE);
        o[up] = most;
        o[down] = least;
        return tighten(o);
    }

    static boolean tighten(double[] o) {
        for (int round = 0; round < 2; round++) {
            round(o, 0);
            round(o, NEXT);
            round(o, SPEED);
            for (int d = 0; d < SIDES; d++) {
                int b = d + 4 & 7;
                o[d] = Math.min(o[d], o[NEXT + d] + o[SPEED + b] + PAD);
                o[NEXT + d] = Math.min(o[NEXT + d], o[d] + o[SPEED + d] + PAD);
                o[SPEED + d] = Math.min(o[SPEED + d], o[NEXT + d] + o[b] + PAD);
            }
        }
        return !empty(o);
    }

    private static void round(double[] a, int c) {
        for (int d = 1; d < SIDES; d += 2) a[c + d] = Math.min(a[c + d], HALF_ROOT * (a[c + d - 1] + a[c + (d + 1 & 7)]) + PAD);
        for (int d = 0; d < SIDES; d += 2) {
            double first = a[c + d + 1] / HALF_ROOT + a[c + (d + 6 & 7)];
            double second = a[c + (d + 7 & 7)] / HALF_ROOT + a[c + (d + 2 & 7)];
            a[c + d] = Math.min(a[c + d], Math.min(first, second) + PAD);
        }
    }

    static void advance(double[] a, double[] o, double stopX, double stopZ, double keepX, double keepZ) {
        boolean freeX = Double.isNaN(stopX);
        boolean freeZ = Double.isNaN(stopZ);
        if (freeX && freeZ && keepX == keepZ) {
            for (int d = 0; d < SIDES; d++) {
                o[d] = a[NEXT + d] + PAD;
                o[NEXT + d] = value(a, d, 1.0 + keepX) + PAD;
                o[SPEED + d] = keepX * a[SPEED + d] + PAD;
            }
            return;
        }
        for (int d = 0; d < SIDES; d++) {
            int alongX = side(0, DX[d]);
            int alongZ = side(1, DZ[d]);
            double shareX = Math.abs(DX[d]);
            double shareZ = Math.abs(DZ[d]);
            double p = 0.0;
            double n = 0.0;
            double s = 0.0;
            if (shareX > 0.0) {
                p += freeX ? shareX * a[NEXT + alongX] : DX[d] * stopX;
                n += freeX ? shareX * value(a, alongX, 1.0 + keepX) : DX[d] * stopX;
                s += freeX ? shareX * keepX * a[SPEED + alongX] : 0.0;
            }
            if (shareZ > 0.0) {
                p += freeZ ? shareZ * a[NEXT + alongZ] : DZ[d] * stopZ;
                n += freeZ ? shareZ * value(a, alongZ, 1.0 + keepZ) : DZ[d] * stopZ;
                s += freeZ ? shareZ * keepZ * a[SPEED + alongZ] : 0.0;
            }
            o[d] = p + PAD;
            o[NEXT + d] = n + PAD;
            o[SPEED + d] = s + PAD;
        }
    }

    static boolean creep(double[] a, double[] o, double keep, double[] most, int at) {
        for (int d = 0; d < SIDES; d++) {
            double stay = a[d];
            double go = a[NEXT + d];
            double wayX = reach(a, 0, DX[d]);
            double wayZ = reach(a, 1, DZ[d]);
            double backX = reach(a, 0, -DX[d]);
            double backZ = reach(a, 1, -DZ[d]);
            double onlyX = Math.min(stay + wayX, go + backZ);
            double onlyZ = Math.min(stay + wayZ, go + backX);
            double place = Math.max(Math.max(stay, go), Math.max(onlyX, onlyZ)) + 3.0e-8;
            double speed = keep * (Math.max(0.0, wayX) + Math.max(0.0, wayZ));
            speed = Math.max(0.0, Math.min(speed, (d & 1) == 0 ? speed : keep * Math.max(a[SPEED + d], Math.max(wayX, wayZ)))) + 1.0e-9;
            o[d] = Math.min(place, most[at + d]);
            o[SPEED + d] = Math.min(speed, most[at + SPEED + d]);
            o[NEXT + d] = Math.min(place + speed, most[at + NEXT + d]);
        }
        return tighten(o);
    }

    private static double reach(double[] a, int axis, double share) {
        return Math.abs(share) * a[SPEED + side(axis, share)];
    }
}

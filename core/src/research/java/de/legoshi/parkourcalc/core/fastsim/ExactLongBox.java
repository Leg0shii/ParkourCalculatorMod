package de.legoshi.parkourcalc.core.fastsim;

final class ExactLongBox {

    static final int SIDES = Integer.getInteger("pkc.long.sides", 8);
    static final int QUARTER = SIDES / 4;
    private static final int LOOP = SIDES - 1;
    private static final int BACK = SIDES / 2;
    static final int NEXT = SIDES;
    static final int SPEED = 2 * SIDES;
    static final double[] LEAD = leads();
    static final int[] COLUMN = columns();
    static final int SIZE = SIDES * (LEAD.length + 1);
    static final double[] DX = turns(0);
    static final double[] DZ = turns(-QUARTER);
    private static final double[][] MIX = mixes();
    static final double PAD = 1.0e-10;
    private static final double GAP = 1.0e-8;

    private ExactLongBox() {
    }

    private static double[] turns(int from) {
        double[] o = new double[SIDES];
        for (int d = 0; d < SIDES; d++) {
            int k = d + from & LOOP;
            o[d] = k % QUARTER != 0 ? StrictMath.cos(2.0 * StrictMath.PI * k / SIDES) : k == 0 ? 1.0 : k == BACK ? -1.0 : 0.0;
        }
        return o;
    }

    private static double[][] mixes() {
        java.util.List<double[]> o = new java.util.ArrayList<double[]>();
        double step = 2.0 * StrictMath.PI / SIDES;
        for (int a = 1; a <= 3; a++) {
            for (int b = 1; b <= 3; b++) {
                if (a + b >= BACK || a > 1 && b > 1) continue;
                double whole = StrictMath.sin((a + b) * step);
                o.add(new double[] {a, b, StrictMath.sin(b * step) / whole, StrictMath.sin(a * step) / whole});
            }
        }
        return o.toArray(new double[0][]);
    }

    private static double[] leads() {
        String[] more = System.getProperty("pkc.long.leads", "2.7381,5.36,11.1112").split(",");
        int n = more[0].isEmpty() ? 0 : more.length;
        double[] o = new double[2 + n];
        o[1] = 1.0;
        for (int i = 0; i < n; i++) o[2 + i] = Double.parseDouble(more[i]);
        return o;
    }

    private static int[] columns() {
        int[] o = new int[LEAD.length];
        for (int i = 0; i < o.length; i++) o[i] = i == 0 ? 0 : i == 1 ? NEXT : SPEED + SIDES * (i - 1);
        return o;
    }

    static double[] around(double x0, double x1, double z0, double z1, double vx0, double vx1, double vz0, double vz1) {
        double[] o = new double[SIZE];
        for (int d = 0; d < SIDES; d++) {
            o[d] = Math.max(DX[d] * x0, DX[d] * x1) + Math.max(DZ[d] * z0, DZ[d] * z1) + PAD;
            o[SPEED + d] = Math.max(DX[d] * vx0, DX[d] * vx1) + Math.max(DZ[d] * vz0, DZ[d] * vz1) + PAD;
            for (int i = 1; i < LEAD.length; i++) o[COLUMN[i] + d] = o[d] + LEAD[i] * o[SPEED + d];
        }
        return o;
    }

    static double[] of(ProofSet set) {
        double[] o = new double[SIZE];
        for (int d = 0; d < SIDES; d++) {
            for (int i = 0; i < LEAD.length; i++) o[COLUMN[i] + d] = set.support(DX[d], DZ[d], LEAD[i]) + PAD;
            o[SPEED + d] = set.supportSpeed(DX[d], DZ[d]) + PAD;
        }
        return o;
    }

    static void inflate(double[] a, double slop, double slip) {
        for (int d = 0; d < SIDES; d++) {
            for (int i = 0; i < LEAD.length; i++) a[COLUMN[i] + d] += slop + LEAD[i] * slip;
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
        for (int c = 0; c < SIZE; c += SIDES) for (int d = c; d < c + BACK; d++) if (a[d] + a[d + BACK] < -GAP) return true;
        return false;
    }

    static boolean contains(double[] a, double x, double z, double vx, double vz, double tolerance) {
        for (int d = 0; d < SIDES; d++) {
            double p = DX[d] * x + DZ[d] * z;
            double v = DX[d] * vx + DZ[d] * vz;
            if (v > a[SPEED + d] + tolerance) return false;
            for (int i = 0; i < LEAD.length; i++) if (p + LEAD[i] * v > a[COLUMN[i] + d] + (1.0 + LEAD[i]) * tolerance) return false;
        }
        return true;
    }

    private static int side(int axis, double sign) {
        return axis == 0 ? sign >= 0 ? 0 : BACK : sign >= 0 ? QUARTER : BACK + QUARTER;
    }

    static double value(double[] a, int d, double lead) {
        if (lead == 0.0) return a[d];
        if (lead == 1.0) return a[NEXT + d];
        if (lead < 0.0) return a[d] - lead * a[SPEED + (d + BACK & LOOP)];
        int n = LEAD.length;
        int hi = 1;
        while (hi < n && LEAD[hi] < lead) hi++;
        double under = a[COLUMN[hi - 1] + d];
        double more = lead - LEAD[hi - 1];
        double best = under + more * a[SPEED + d];
        if (hi == n) return best;
        double over = a[COLUMN[hi] + d];
        double less = LEAD[hi] - lead;
        double between = (less * under + more * over) / (more + less);
        return Math.min(best, Math.min(between, over + less * a[SPEED + (d + BACK & LOOP)]));
    }

    static double support(double[] a, double dx, double dz, double lead, boolean onlySpeed) {
        double sum = 0.0;
        if (dz == 0.0) sum = Math.abs(dx) * one(a, dx > 0 ? 0 : BACK, lead, onlySpeed);
        else if (dx == 0.0) sum = Math.abs(dz) * one(a, dz > 0 ? QUARTER : BACK + QUARTER, lead, onlySpeed);
        else {
            int d = dx > 0 ? dz > 0 ? 0 : BACK + QUARTER : dz > 0 ? QUARTER : BACK;
            while (DX[d + 1 & LOOP] * dz - DZ[d + 1 & LOOP] * dx > 0.0) d++;
            int e = d + 1 & LOOP;
            double whole = DX[d] * DZ[e] - DZ[d] * DX[e];
            double first = (dx * DZ[e] - dz * DX[e]) / whole;
            double second = (DX[d] * dz - DZ[d] * dx) / whole;
            if (first > 0.0) sum += first * one(a, d, lead, onlySpeed);
            if (second > 0.0) sum += second * one(a, e, lead, onlySpeed);
        }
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
            a[SPEED + d] = both ? Math.max(a[SPEED + d], speed) : speed;
            for (int i = 1; i < LEAD.length; i++) {
                int c = COLUMN[i] + d;
                double next = Math.min(a[c] + LEAD[i] * own * limit, a[d] + LEAD[i] * speed) + PAD;
                a[c] = both ? Math.max(a[c], next) : next;
            }
        }
    }

    static void push(double[] a, double[] o, double radius) {
        for (int d = 0; d < SIDES; d++) {
            o[d] = a[d];
            for (int i = 1; i < LEAD.length; i++) o[COLUMN[i] + d] = a[COLUMN[i] + d] + LEAD[i] * radius + PAD;
            o[SPEED + d] = a[SPEED + d] + radius + PAD;
        }
    }

    static void clamp(double[] a, double[] o, double limit) {
        System.arraycopy(a, 0, o, 0, SIDES);
        for (int d = 0; d < SIDES; d += QUARTER) o[SPEED + d] = Math.max(-limit, Math.min(limit, a[SPEED + d]));
        for (int d = 0; d < SIDES; d++) {
            if (d % QUARTER != 0) o[SPEED + d] = Math.abs(DX[d]) * o[SPEED + side(0, DX[d])] + Math.abs(DZ[d]) * o[SPEED + side(1, DZ[d])] + PAD;
            for (int i = 1; i < LEAD.length; i++) o[COLUMN[i] + d] = o[d] + LEAD[i] * o[SPEED + d] + PAD;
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
        int n = LEAD.length;
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < n; i++) round(o, COLUMN[i]);
            round(o, SPEED);
            for (int d = 0; d < SIDES; d++) {
                int b = d + BACK & LOOP;
                for (int i = 1; i < n; i++) {
                    int c = COLUMN[i - 1];
                    int e = COLUMN[i];
                    double gap = LEAD[i] - LEAD[i - 1];
                    o[e + d] = Math.min(o[e + d], o[c + d] + gap * o[SPEED + d] + PAD);
                    o[SPEED + d] = Math.min(o[SPEED + d], (o[e + d] + o[c + b]) / gap + PAD);
                }
                for (int i = n - 1; i > 0; i--) {
                    int c = COLUMN[i - 1];
                    double gap = LEAD[i] - LEAD[i - 1];
                    o[c + d] = Math.min(o[c + d], o[COLUMN[i] + d] + gap * o[SPEED + b] + PAD);
                    if (i > 1) {
                        double before = LEAD[i - 1] - LEAD[i - 2];
                        o[c + d] = Math.min(o[c + d], (gap * o[COLUMN[i - 2] + d] + before * o[COLUMN[i] + d]) / (gap + before) + PAD);
                    }
                }
            }
        }
        return !empty(o);
    }

    private static void round(double[] a, int c) {
        for (int d = 0; d < SIDES; d++) {
            double best = a[c + d];
            for (double[] m : MIX) best = Math.min(best, m[2] * a[c + (d + (int) m[0] & LOOP)] + m[3] * a[c + (d - (int) m[1] & LOOP)] + PAD);
            a[c + d] = best;
        }
    }

    static void advance(double[] a, double[] o, double stopX, double stopZ, double keepX, double keepZ) {
        boolean freeX = Double.isNaN(stopX);
        boolean freeZ = Double.isNaN(stopZ);
        int n = LEAD.length;
        if (freeX && freeZ && keepX == keepZ) {
            for (int d = 0; d < SIDES; d++) {
                o[d] = a[NEXT + d] + PAD;
                for (int i = 1; i < n; i++) o[COLUMN[i] + d] = value(a, d, 1.0 + LEAD[i] * keepX) + PAD;
                o[SPEED + d] = keepX * a[SPEED + d] + PAD;
            }
            return;
        }
        for (int d = 0; d < SIDES; d++) {
            int alongX = side(0, DX[d]);
            int alongZ = side(1, DZ[d]);
            double shareX = Math.abs(DX[d]);
            double shareZ = Math.abs(DZ[d]);
            double s = 0.0;
            if (shareX > 0.0 && freeX) s += shareX * keepX * a[SPEED + alongX];
            if (shareZ > 0.0 && freeZ) s += shareZ * keepZ * a[SPEED + alongZ];
            o[SPEED + d] = s + PAD;
            for (int i = 0; i < n; i++) {
                double p = 0.0;
                if (shareX > 0.0) p += freeX ? shareX * value(a, alongX, 1.0 + LEAD[i] * keepX) : DX[d] * stopX;
                if (shareZ > 0.0) p += freeZ ? shareZ * value(a, alongZ, 1.0 + LEAD[i] * keepZ) : DZ[d] * stopZ;
                o[COLUMN[i] + d] = p + PAD;
            }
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
            speed = Math.max(0.0, Math.min(speed, d % QUARTER == 0 ? speed : keep * Math.max(a[SPEED + d], Math.max(wayX, wayZ)))) + 1.0e-9;
            o[d] = Math.min(place, most[at + d]);
            o[SPEED + d] = Math.min(speed, most[at + SPEED + d]);
            for (int i = 1; i < LEAD.length; i++) o[COLUMN[i] + d] = Math.min(place + LEAD[i] * speed, most[at + COLUMN[i] + d]);
        }
        return tighten(o);
    }

    private static double reach(double[] a, int axis, double share) {
        return Math.abs(share) * a[SPEED + side(axis, share)];
    }
}

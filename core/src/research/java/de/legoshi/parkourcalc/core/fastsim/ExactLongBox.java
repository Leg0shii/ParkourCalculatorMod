package de.legoshi.parkourcalc.core.fastsim;

final class ExactLongBox {

    static final double PAD = 1.0e-10;
    private static final int TURNS = 3;
    private static final double GAP = 1.0e-8;
    static int SIDES;
    static int QUARTER;
    private static int LOOP;
    private static int BACK;
    static int NEXT;
    static int SPEED;
    static double[] LEAD;
    static int[] COLUMN;
    static int SIZE;
    static double[] DX;
    static double[] DZ;
    private static double[][] MIX;
    private static boolean USUAL;

    static {
        shape();
    }

    static void shape() {
        shape(Integer.getInteger("pkc.long.sides", 8), System.getProperty("pkc.long.leads", "2.7381,5.36,11.1112"));
    }

    static void shape(int sides, String leads) {
        SIDES = sides;
        QUARTER = sides / 4;
        LOOP = sides - 1;
        BACK = sides / 2;
        NEXT = sides;
        SPEED = 2 * sides;
        LEAD = leads(leads);
        COLUMN = columns();
        SIZE = SIDES * (LEAD.length + 1);
        DX = turns(0);
        DZ = turns(-QUARTER);
        MIX = mixes();
        USUAL = SIDES == 8 && leads.equals("2.7381,5.36,11.1112") && !Boolean.getBoolean("pkc.long.plain");
    }

    static void fine(int sides) {
        StringBuilder leads = new StringBuilder();
        double lead = 1.0;
        for (int i = 0; i < 13; i++) leads.append(lead = 1.0 + AIR * lead).append(",");
        shape(sides, leads + "11.1112");
    }

    private static final double AIR = 0.91F;
    private static final double R = StrictMath.sqrt(0.5);
    private static final double RR = StrictMath.sqrt(2.0);
    private static final double G2 = 2.7381 - 1.0;
    private static final double G3 = 5.36 - 2.7381;
    private static final double G4 = 11.1112 - 5.36;
    private static final double I2 = 1.0 / G2;
    private static final double I3 = 1.0 / G3;
    private static final double I4 = 1.0 / G4;
    private static final double A1 = G2 / (1.0 + G2);
    private static final double B1 = 1.0 / (1.0 + G2);
    private static final double A2 = G3 / (G2 + G3);
    private static final double B2 = G2 / (G2 + G3);
    private static final double A3 = G4 / (G3 + G4);
    private static final double B3 = G3 / (G3 + G4);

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

    private static double[] leads(String text) {
        String[] more = text.split(",");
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

    static void slower(double[] a, double[] ways) {
        for (int d = 1; d < SIDES; d += 2) {
            double most = ways[2 * d] + PAD;
            a[SPEED + d] = Math.min(a[SPEED + d], most);
            a[NEXT + d] = Math.min(a[NEXT + d], a[d] + most);
            for (int i = 0; i < LEAD.length; i++) a[COLUMN[i] + d] = Math.min(a[COLUMN[i] + d], a[d] + LEAD[i] * most);
        }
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

    private static double less(double a, double b) {
        return a < b ? a : b;
    }

    private static double corner(double own, double before2, double before, double after, double after2) {
        double best = own;
        double x = R * (after + before) + PAD;
        if (x < best) best = x;
        x = RR * after + before2 + PAD;
        if (x < best) best = x;
        x = after2 + RR * before + PAD;
        return x < best ? x : best;
    }

    private static void corners(double[] o, int c) {
        double a0 = o[c];
        double a1 = o[c + 1];
        double a2 = o[c + 2];
        double a3 = o[c + 3];
        double a4 = o[c + 4];
        double a5 = o[c + 5];
        double a6 = o[c + 6];
        double a7 = o[c + 7];
        o[c] = a0 = corner(a0, a6, a7, a1, a2);
        o[c + 1] = a1 = corner(a1, a7, a0, a2, a3);
        o[c + 2] = a2 = corner(a2, a0, a1, a3, a4);
        o[c + 3] = a3 = corner(a3, a1, a2, a4, a5);
        o[c + 4] = a4 = corner(a4, a2, a3, a5, a6);
        o[c + 5] = a5 = corner(a5, a3, a4, a6, a7);
        o[c + 6] = a6 = corner(a6, a4, a5, a7, a0);
        o[c + 7] = corner(a7, a5, a6, a0, a1);
    }

    private static boolean usual(double[] o) {
        for (int round = 0; round < 2; round++) {
            for (int c = 0; c < 48; c += 8) corners(o, c);
            for (int d = 0; d < 8; d++) {
                int b = d + 4 & 7;
                double p0 = o[d];
                double p1 = o[8 + d];
                double p2 = o[24 + d];
                double p3 = o[32 + d];
                double p4 = o[40 + d];
                double v = o[16 + d];
                p1 = less(p1, p0 + v + PAD);
                v = less(v, p1 + o[b] + PAD);
                p2 = less(p2, p1 + G2 * v + PAD);
                v = less(v, (p2 + o[8 + b]) * I2 + PAD);
                p3 = less(p3, p2 + G3 * v + PAD);
                v = less(v, (p3 + o[24 + b]) * I3 + PAD);
                p4 = less(p4, p3 + G4 * v + PAD);
                v = less(v, (p4 + o[32 + b]) * I4 + PAD);
                double back = o[16 + b];
                p3 = less(less(p3, p4 + G4 * back + PAD), A3 * p2 + B3 * p4 + PAD);
                p2 = less(less(p2, p3 + G3 * back + PAD), A2 * p1 + B2 * p3 + PAD);
                p1 = less(less(p1, p2 + G2 * back + PAD), A1 * p0 + B1 * p2 + PAD);
                p0 = less(p0, p1 + back + PAD);
                o[d] = p0;
                o[8 + d] = p1;
                o[24 + d] = p2;
                o[32 + d] = p3;
                o[40 + d] = p4;
                o[16 + d] = v;
            }
        }
        return !empty(o);
    }

    static boolean tighten(double[] o) {
        if (USUAL) return usual(o);
        int n = LEAD.length;
        double[] wide = new double[SIDES + 2 * TURNS];
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i <= n; i++) smooth(o, i * SIDES, wide);
            for (int i = 1; i < n; i++) {
                double gap = LEAD[i] - LEAD[i - 1];
                further(o, COLUMN[i - 1], COLUMN[i], gap);
                slower(o, COLUMN[i], COLUMN[i - 1], 1.0 / gap, 0, BACK);
                slower(o, COLUMN[i], COLUMN[i - 1], 1.0 / gap, BACK, -BACK);
            }
            for (int i = n - 1; i > 0; i--) {
                double gap = LEAD[i] - LEAD[i - 1];
                nearer(o, COLUMN[i - 1], COLUMN[i], gap, 0, BACK);
                nearer(o, COLUMN[i - 1], COLUMN[i], gap, BACK, -BACK);
                if (i == 1) continue;
                double before = LEAD[i - 1] - LEAD[i - 2];
                between(o, COLUMN[i - 1], COLUMN[i - 2], COLUMN[i], gap / (gap + before), before / (gap + before));
            }
        }
        return !empty(o);
    }

    private static void further(double[] o, int from, int to, double gap) {
        int v = SPEED;
        for (int d = 0; d < SIDES; d++) o[to + d] = Math.min(o[to + d], o[from + d] + gap * o[v + d] + PAD);
    }

    private static void slower(double[] o, int far, int near, double share, int first, int turn) {
        int v = SPEED;
        for (int d = first; d < first + BACK; d++) o[v + d] = Math.min(o[v + d], (o[far + d] + o[near + d + turn]) * share + PAD);
    }

    private static void nearer(double[] o, int to, int from, double gap, int first, int turn) {
        int v = SPEED;
        for (int d = first; d < first + BACK; d++) o[to + d] = Math.min(o[to + d], o[from + d] + gap * o[v + d + turn] + PAD);
    }

    private static void between(double[] o, int to, int low, int high, double first, double second) {
        for (int d = 0; d < SIDES; d++) o[to + d] = Math.min(o[to + d], first * o[low + d] + second * o[high + d] + PAD);
    }

    private static void smooth(double[] o, int c, double[] wide) {
        System.arraycopy(o, c, wide, TURNS, SIDES);
        System.arraycopy(o, c + SIDES - TURNS, wide, 0, TURNS);
        System.arraycopy(o, c, wide, TURNS + SIDES, TURNS);
        for (double[] m : MIX) mixed(o, c, wide, TURNS + (int) m[0], TURNS - (int) m[1], m[2], m[3]);
    }

    private static void mixed(double[] o, int c, double[] wide, int up, int down, double first, double second) {
        for (int d = 0; d < SIDES; d++) o[c + d] = Math.min(o[c + d], first * wide[up + d] + second * wide[down + d] + PAD);
    }

    static void advance(double[] a, double[] o, double stopX, double stopZ, double keepX, double keepZ) {
        boolean freeX = Double.isNaN(stopX);
        boolean freeZ = Double.isNaN(stopZ);
        int n = LEAD.length;
        if (freeX && freeZ && keepX == keepZ) {
            for (int d = 0; d < SIDES; d++) {
                o[d] = a[NEXT + d] + PAD;
                o[SPEED + d] = keepX * a[SPEED + d] + PAD;
            }
            for (int i = 1; i < n; i++) ahead(a, o, COLUMN[i], 1.0 + LEAD[i] * keepX);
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

    private static void ahead(double[] a, double[] o, int to, double lead) {
        int n = LEAD.length;
        int hi = 1;
        while (hi < n && LEAD[hi] < lead) hi++;
        int c = COLUMN[hi - 1];
        double more = lead - LEAD[hi - 1];
        if (hi == n) {
            for (int d = 0; d < SIDES; d++) o[to + d] = a[c + d] + more * a[SPEED + d] + PAD;
            return;
        }
        int e = COLUMN[hi];
        double less = LEAD[hi] - lead;
        double whole = 1.0 / (more + less);
        double first = less * whole;
        double second = more * whole;
        for (int d = 0; d < SIDES; d++) {
            double best = a[c + d] + more * a[SPEED + d];
            double x = first * a[c + d] + second * a[e + d];
            if (x < best) best = x;
            x = a[e + d] + less * a[SPEED + (d + BACK & LOOP)];
            o[to + d] = (x < best ? x : best) + PAD;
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

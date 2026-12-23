package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;

final class ExactRivalCone {

    static final int BAL = 5;
    static final double PLACE_PRICE = 1.0;
    static final double SPEED_PRICE = 12.0;
    private static final double THIN = 1.0e-6;
    private static final double NEAR = 1.0e-5;
    private static final double SLOW = 0.005;
    private static final double START = Double.parseDouble(System.getProperty("pkc.rival.start", "300"));
    private static final double STEP = Double.parseDouble(System.getProperty("pkc.rival.step", "0.98"));
    private static final double LEAST = Double.parseDouble(System.getProperty("pkc.rival.sigma", "1e-4"));
    private static final int MODE = Integer.getInteger("pkc.rival.mode", 0);
    private static final double KEPT = 0.1;
    private static final double FIRM = 1.0e-13;
    private static final int WIDE = Integer.getInteger("pkc.rival.vector", 12);

    private static final class Part {
        int edge;
        int size;
        int count;
        final int[] first = new int[64];
        final int[] at = new int[320];
        final double[] of = new double[320];
        final int[][] place = new int[2][];
        final int[] above = {-1, -1};
        final int[] below = {-1, -1};
        final int[] fast = {-1, -1};
        final int[] slow = {-1, -1};
        final int[] limited = {0, 0};
        final int[] kept = {0, 0};
        final int[] upper = {-1, -1};
        final int[] lower = {-1, -1};
        int shares = 7;
        double push;
        double[] move;
        final int[] stepFirst = new int[BAL + 1];
        int[] stepAt;
        double[] stepOf;
        final double[] mid = new double[5];
        double[] x;
        double[] dx;
        double[] r;
        double[] s;
        double[] z;
        double[] ds;
        double[] dz;
        double[] q;
        double[] rz;
        double[] low;
        double[] b;
        final double[] w = new double[4];
        int to = -1;
        int from = -1;

        void steps() {
            int many = 0;
            for (double v : move) if (v != 0) many++;
            stepAt = new int[many];
            stepOf = new double[many];
            int n = 0;
            for (int i = 0; i < BAL; i++) {
                for (int k = 0; k < size; k++) {
                    double v = move[i * size + k];
                    if (v == 0) continue;
                    stepAt[n] = k;
                    stepOf[n++] = v;
                }
                stepFirst[i + 1] = n;
            }
        }

        void row(double[] own) {
            double[] c = own.clone();
            for (int i = 1; i < 5; i++) c[0] += mid[i] * c[i];
            int n = first[count];
            for (int i = 0; i < c.length; i++) {
                if (c[i] == 0) continue;
                at[n] = i;
                of[n++] = c[i];
            }
            first[++count] = n;
        }

        double form(int i, double[] v) {
            double sum = 0.0;
            for (int k = first[i]; k < first[i + 1]; k++) sum += of[k] * v[at[k]];
            return sum;
        }

        void spread(int i, double by, double[] out) {
            for (int k = first[i]; k < first[i + 1]; k++) out[at[k]] += of[k] * by;
        }
    }

    static final class Memo {
        final double[][] x;
        final double[][] s;
        final double[][] z;
        final double[] nu;
        final double[] plus;
        final double[] minus;
        final double[] zPlus;
        final double[] zMinus;

        Memo(int edges, int nodes) {
            x = new double[4 * edges][];
            s = new double[4 * edges][];
            z = new double[4 * edges][];
            nu = new double[BAL * nodes];
            plus = new double[BAL * nodes];
            minus = new double[BAL * nodes];
            zPlus = new double[BAL * nodes];
            zMinus = new double[BAL * nodes];
        }
    }

    private final ExactRivalField field;
    private final double rest;
    private final Part[] parts;
    private final int[] row;
    private final int[] layer;
    private final int[] width;
    private final double[][] main;
    private final double[][] side;
    private final int[] start;
    private final double[][] spare;
    private final double[] turned;
    private final double[] line;
    private final int rows;
    private final double[] nu;
    private final double[] dnu;
    private final double[] rhs;
    private final double[] rb;
    private final double[] plus;
    private final double[] minus;
    private final double[] zPlus;
    private final double[] zMinus;
    private final double[] dPlus;
    private final double[] dMinus;
    private final double[] dzPlus;
    private final double[] dzMinus;
    private final double[] qPlus;
    private final double[] qMinus;
    private final double[] price;
    private double degree;
    double cost;
    double bound;
    double miss;
    double slack;
    double value = Double.POSITIVE_INFINITY;
    int rounds;
    double first;
    double second;
    double centre;

    ExactRivalCone(ExactRivalField field, Memo memo) {
        this(field, memo, 0.0);
    }

    ExactRivalCone(ExactRivalField field, Memo memo, double rest) {
        this.field = field;
        this.rest = rest;
        int last = 0;
        for (int n = 0; n < field.nodes; n++) last = Math.max(last, field.tick[n]);
        int first = field.tick[0];
        int layers = last - first + 1;
        width = new int[layers];
        row = new int[field.nodes];
        layer = new int[field.nodes];
        Arrays.fill(row, -1);
        for (int n = 0; n < field.nodes; n++) {
            if (!field.nodeOpen[n] || field.end[n]) continue;
            layer[n] = field.tick[n] - first;
            row[n] = width[layer[n]];
            width[layer[n]] += n == 0 ? 1 : BAL;
        }
        start = new int[layers + 1];
        for (int t = 0; t < layers; t++) start[t + 1] = start[t] + width[t];
        rows = start[layers];
        main = new double[layers][];
        side = new double[layers][];
        for (int t = 0; t < layers; t++) {
            main[t] = new double[width[t] * width[t]];
            side[t] = new double[t + 1 < layers ? width[t + 1] * width[t] : 0];
        }
        int widest = 0;
        for (int t = 0; t < layers; t++) widest = Math.max(widest, width[t]);
        turned = new double[widest * widest];
        line = new double[widest];
        java.util.List<Part> list = new java.util.ArrayList<Part>();
        for (int e = 0; e < field.edges; e++) {
            if (!field.edgeOpen[e]) continue;
            list.add(part(e));
        }
        parts = list.toArray(new Part[0]);
        int longest = 0;
        for (Part p : parts) longest = Math.max(longest, p.count + 3);
        spare = new double[6][longest];
        nu = new double[rows];
        dnu = new double[rows];
        rhs = new double[rows];
        rb = new double[rows];
        plus = new double[rows];
        minus = new double[rows];
        zPlus = new double[rows];
        zMinus = new double[rows];
        dPlus = new double[rows];
        dMinus = new double[rows];
        dzPlus = new double[rows];
        dzMinus = new double[rows];
        qPlus = new double[rows];
        qMinus = new double[rows];
        price = new double[rows];
        for (int n = 1; n < field.nodes; n++) {
            if (row[n] < 0) continue;
            for (int d = 0; d < 4; d++) price[start[layer[n]] + row[n] + 1 + d] = d < 2 ? PLACE_PRICE : SPEED_PRICE;
        }
        begin();
        if (memo != null) recall(memo);
    }

    private static void bounds(Part p, int size, int[] at, double[] of, double low, double high, int per) {
        double[] c = new double[size];
        for (int i = 0; i < at.length; i++) c[at[i]] += of[i];
        c[per] -= low;
        p.row(c);
        for (int i = 0; i < size; i++) c[i] = 0;
        for (int i = 0; i < at.length; i++) c[at[i]] -= of[i];
        c[per] += high;
        p.row(c);
    }

    private Part part(int e) {
        Part p = new Part();
        p.edge = e;
        int n = field.from[e];
        int t = field.to[e];
        int size = 7;
        boolean[] creep = new boolean[2];
        for (int a = 0; a < 2; a++) {
            creep[a] = !field.clamped(e, a) && field.slow(e, a) == ExactRivalField.BOTH;
            if (creep[a]) size += 2;
        }
        p.shares = size;
        for (int a = 0; a < 2; a++) if (field.clamped(e, a)) p.limited[a] = size++;
        for (int a = 0; a < 2; a++) if (field.loose(e, a)) p.kept[a] = size++;
        p.size = size;
        p.push = field.push[e];
        p.move = new double[BAL * size];
        p.move[0] = 1.0;
        for (int a = 0; a < 2; a++) {
            int r = (2 * e + a) * ExactRivalField.ROW;
            p.mid[1 + a] = 0.5 * (field.rows[r + ExactRivalField.PLACE_LOW] + field.rows[r + ExactRivalField.PLACE_HIGH]);
            p.mid[3 + a] = 0.5 * (field.box[2 * (n * 4 + 2 + a)] + field.box[2 * (n * 4 + 2 + a) + 1]);
        }
        int extra = 7;
        for (int a = 0; a < 2; a++) {
            int r = (2 * e + a) * ExactRivalField.ROW;
            int b = 2 * (n * 4 + 2 + a);
            double pLow = field.rows[r + ExactRivalField.PLACE_LOW];
            double pHigh = field.rows[r + ExactRivalField.PLACE_HIGH];
            double vLow = field.slowest(e, a);
            double vHigh = field.fastest(e, a);
            int place = 1 + a;
            int speed = 3 + a;
            int push = 5 + a;
            bounds(p, size, new int[] {place}, new double[] {1}, pLow - THIN, pHigh + THIN, 0);
            double[] w = new double[size];
            w[push] = 1;
            if (p.limited[a] > 0) {
                bounds(p, size, new int[] {speed}, new double[] {1}, vLow - THIN, vHigh + THIN, 0);
                int bent = p.limited[a];
                double limit = field.clamp[e];
                w[push] = 0;
                w[bent] = 1;
                if (field.mode[2 * e + a] != ExactRivalCut.LOOSE) {
                    w[bent] = 0;
                    w[0] = field.held(e, a, 0);
                    bounds(p, size, new int[] {bent}, new double[] {1}, -limit, limit, 0);
                } else bounds(p, size, new int[] {bent}, new double[] {1}, -limit - THIN, limit + THIN, 0);
                double[] bend = new double[4];
                field.bend(e, a, bend);
                for (int side = 0; side < 2; side++) {
                    if (bend[2 * side + 1] == 0) continue;
                    double sign = side == 0 ? 1 : -1;
                    double[] c = new double[size];
                    c[speed] = c[push] = sign * bend[2 * side + 1];
                    c[0] = bend[2 * side] + THIN;
                    for (int i = 0; i < size; i++) c[i] -= sign * w[i];
                    (side == 0 ? p.upper : p.lower)[a] = p.count;
                    p.row(c);
                }
            } else if (!creep[a]) {
                bounds(p, size, new int[] {speed}, new double[] {1}, vLow - THIN, vHigh + THIN, 0);
                w[speed] = field.slow(e, a) == ExactRivalField.STOPS ? 0 : 1;
            } else {
                double stop = field.rows[r + ExactRivalField.CREEP];
                w[speed] = 1;
                w[extra] = -1;
                double runLow = ExactRivalField.runLow(vLow, stop);
                double runHigh = ExactRivalField.runHigh(vHigh, stop);
                double[] c = new double[size];
                c[speed] = 1;
                c[extra] = -1;
                c[0] = -(runLow - THIN);
                c[extra + 1] = runLow - THIN;
                p.row(c);
                c = new double[size];
                c[speed] = -1;
                c[extra] = 1;
                c[0] = runHigh + THIN;
                c[extra + 1] = -(runHigh + THIN);
                p.row(c);
                bounds(p, size, new int[] {extra}, new double[] {1}, Math.max(vLow, -stop) - THIN, Math.min(vHigh, stop) + THIN, extra + 1);
                c = new double[size];
                c[0] = 1;
                c[extra + 1] = -1;
                p.row(c);
                extra += 2;
            }
            boolean loose = p.kept[a] > 0;
            double gain = loose ? 0 : field.rows[r + ExactRivalField.GAIN];
            double[] raw = w.clone();
            if (field.soft[e] || gain > 0.0 && gain < 1.0) for (int i = 0; i < size; i++) raw[i] *= gain;
            if (loose) {
                double[] lines = field.kept(e, a);
                for (int side = 0; side < 4; side += 2) {
                    int sign = 1 - side;
                    double[] c = new double[size];
                    for (int i = 0; i < size; i++) c[i] = sign * lines[side] * w[i];
                    c[p.kept[a]] -= sign;
                    c[0] += sign * lines[side + 1] + THIN;
                    p.row(c);
                }
                raw[p.kept[a]] = 1;
            }
            raw[place] += 1;
            double low = field.rows[r + ExactRivalField.NEXT_LOW];
            double high = field.rows[r + ExactRivalField.NEXT_HIGH];
            if (low > Double.NEGATIVE_INFINITY) {
                p.below[a] = p.count;
                double[] c = raw.clone();
                c[0] -= low - THIN;
                p.row(c);
            }
            if (high < Double.POSITIVE_INFINITY) {
                p.above[a] = p.count;
                double[] c = new double[size];
                for (int i = 0; i < size; i++) c[i] = -raw[i];
                c[0] += high + THIN;
                p.row(c);
            }
            double keep = field.rows[r + ExactRivalField.KEEP];
            if (keep > 0 && !field.end[t]) {
                p.slow[a] = p.count;
                double[] c = w.clone();
                c[0] -= field.wantLow(e, a) - THIN;
                p.row(c);
                p.fast[a] = p.count;
                c = new double[size];
                for (int i = 0; i < size; i++) c[i] = -w[i];
                c[0] += field.wantHigh(e, a) + THIN;
                p.row(c);
            }
            for (int i = 0; i < size; i++) {
                p.move[(1 + a) * size + i] = gain * w[i];
                p.move[(3 + a) * size + i] = keep * w[i];
            }
            if (loose) p.move[(1 + a) * size + p.kept[a]] = 1;
            p.move[(1 + a) * size + place] += field.rows[r + ExactRivalField.HOLD];
            p.move[(1 + a) * size] += field.rows[r + ExactRivalField.SHIFT];
        }
        if (field.ringed(e)) {
            double middle = field.arc[3 * e];
            double half = field.arc[3 * e + 1];
            double[] c = new double[size];
            c[5] = StrictMath.cos(middle);
            c[6] = StrictMath.sin(middle);
            c[0] = -field.arc[3 * e + 2] * StrictMath.cos(half) + THIN;
            p.row(c);
            for (int side = -1; side < 2; side += 2) {
                c = new double[size];
                c[5] = side * StrictMath.sin(middle + side * half);
                c[6] = -side * StrictMath.cos(middle + side * half);
                c[0] = THIN;
                p.row(c);
            }
        }
        for (int i = 1; i < BAL; i++) for (int k = 1; k < 5; k++) p.move[i * size] += p.mid[k] * p.move[i * size + k];
        p.steps();
        p.from = start[layer[n]] + row[n];
        p.to = field.end[t] ? -1 : start[layer[t]] + row[t];
        p.x = new double[size];
        p.dx = new double[size];
        p.r = new double[size];
        int m = p.count + 3;
        p.s = new double[m];
        p.z = new double[m];
        p.ds = new double[m];
        p.dz = new double[m];
        p.q = new double[m];
        p.rz = new double[m];
        p.low = new double[size * size];
        p.b = new double[2 * BAL * size];
        return p;
    }

    private void begin() {
        int[] many = new int[field.nodes];
        for (Part p : parts) many[field.from[p.edge]]++;
        double[] share = new double[field.nodes];
        share[0] = 1.0;
        degree = 0;
        for (Part p : parts) {
            int n = field.from[p.edge];
            double y = share[n] / many[n];
            share[field.to[p.edge]] += y;
            p.x[0] = y;
            int extra = 7;
            for (int a = 0; a < 2; a++) {
                int r = (2 * p.edge + a) * ExactRivalField.ROW;
                if (p.limited[a] == 0 && field.slow(p.edge, a) == ExactRivalField.BOTH) {
                    p.x[extra + 1] = 0.3 * y;
                    extra += 2;
                }
            }
            degree += p.count + 1;
            for (int i = 0; i < p.count; i++) p.s[i] = Math.max(p.form(i, p.x), 0.02 * y);
            p.s[p.count] = p.push * y;
        }
        for (int i = 0; i < rows; i++) if (price[i] > 0) degree += 2;
        double mu = START / degree;
        for (Part p : parts) {
            for (int i = 0; i < p.count; i++) p.z[i] = mu / p.s[i];
            p.z[p.count] = mu / p.s[p.count];
        }
        double[] off = new double[rows];
        for (Part p : parts) ahead(p, p.x, off, 1.0);
        for (int i = 0; i < rows; i++) {
            if (price[i] == 0) continue;
            zPlus[i] = zMinus[i] = price[i];
            plus[i] = mu / price[i] + Math.max(0.0, -off[i]);
            minus[i] = mu / price[i] + Math.max(0.0, off[i]);
            zPlus[i] = mu / plus[i];
            zMinus[i] = mu / minus[i];
        }
    }

    Memo memo() {
        Memo m = new Memo(field.edges, field.nodes);
        for (Part p : parts) {
            m.x[p.edge] = p.x.clone();
            for (int i = 1; i < BAL; i++) m.x[p.edge][i] += p.mid[i] * p.x[0];
            m.s[p.edge] = p.s.clone();
            m.z[p.edge] = p.z.clone();
        }
        for (int n = 0; n < field.nodes; n++) {
            if (row[n] < 0) continue;
            int at = start[layer[n]] + row[n];
            for (int d = 0; d < (n == 0 ? 1 : BAL); d++) {
                m.nu[BAL * n + d] = nu[at + d];
                m.plus[BAL * n + d] = plus[at + d];
                m.minus[BAL * n + d] = minus[at + d];
                m.zPlus[BAL * n + d] = zPlus[at + d];
                m.zMinus[BAL * n + d] = zMinus[at + d];
            }
        }
        return m;
    }

    private void recall(Memo m) {
        for (Part p : parts) {
            double[] x = m.x[p.edge];
            if (x == null || x.length != p.size || m.s[p.edge].length != p.s.length) continue;
            System.arraycopy(x, 0, p.x, 0, p.size);
            for (int i = 1; i < BAL; i++) p.x[i] -= p.mid[i] * x[0];
            double[] s = m.s[p.edge];
            System.arraycopy(m.z[p.edge], 0, p.z, 0, p.z.length);
            for (int i = 0; i < p.count; i++) p.s[i] = Math.max(p.form(i, p.x), KEPT * s[i]);
            for (int i = p.count; i < p.count + 3; i++) p.s[i] = s[i];
        }
        for (int n = 0; n < field.nodes; n++) {
            if (row[n] < 0) continue;
            int at = start[layer[n]] + row[n];
            for (int d = 0; d < (n == 0 ? 1 : BAL); d++) {
                nu[at + d] = m.nu[BAL * n + d];
                if (price[at + d] == 0) continue;
                plus[at + d] = m.plus[BAL * n + d];
                minus[at + d] = m.minus[BAL * n + d];
                zPlus[at + d] = m.zPlus[BAL * n + d];
                zMinus[at + d] = m.zMinus[BAL * n + d];
            }
        }
    }

    private static double dot(double[] a, int i, double[] b, int j, int n) {
        double s0 = 0;
        double s1 = 0;
        double s2 = 0;
        double s3 = 0;
        int k = 0;
        for (; k + 3 < n; k += 4) {
            s0 += a[i + k] * b[j + k];
            s1 += a[i + k + 1] * b[j + k + 1];
            s2 += a[i + k + 2] * b[j + k + 2];
            s3 += a[i + k + 3] * b[j + k + 3];
        }
        for (; k < n; k++) s0 += a[i + k] * b[j + k];
        return s0 + s1 + s2 + s3;
    }

    private static void factor(double[] m, int n) {
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < i; j++) m[i * n + j] = (m[i * n + j] - dot(m, i * n, m, j * n, j)) / m[j * n + j];
            double own = m[i * n + i];
            double d = own - dot(m, i * n, m, i * n, i);
            m[i * n + i] = d > FIRM * own ? Math.sqrt(d) : 1.0e30;
        }
    }

    private void scale(Part p) {
        int n = p.size;
        double[] h = p.low;
        Arrays.fill(h, 0.0);
        for (int i = 0; i < p.count; i++) {
            double d = p.z[i] / p.s[i];
            for (int k = p.first[i]; k < p.first[i + 1]; k++) {
                double c = d * p.of[k];
                int at = p.at[k] * n;
                for (int l = p.first[i]; l <= k; l++) h[at + p.at[l]] += c * p.of[l];
            }
        }
        int c = p.count;
        double ss = norm(p.s, c);
        double zz = norm(p.z, c);
        double g = Math.sqrt(0.5 * (1 + (p.s[c] * p.z[c] + p.s[c + 1] * p.z[c + 1] + p.s[c + 2] * p.z[c + 2]) / Math.sqrt(ss * zz)));
        double rs = 1 / Math.sqrt(ss);
        double rz = 1 / Math.sqrt(zz);
        p.w[0] = (p.s[c] * rs + p.z[c] * rz) / (2 * g);
        p.w[1] = (p.s[c + 1] * rs - p.z[c + 1] * rz) / (2 * g);
        p.w[2] = (p.s[c + 2] * rs - p.z[c + 2] * rz) / (2 * g);
        p.w[3] = Math.sqrt(Math.sqrt(ss / zz));
        double e = 1 / (p.w[3] * p.w[3]);
        double w0 = p.w[0];
        double u0 = -p.w[1];
        double u1 = -p.w[2];
        double y = p.push;
        h[0] += e * y * y * (2 * w0 * w0 - 1);
        h[5 * n] += e * y * 2 * w0 * u0;
        h[5 * n + 5] += e * (2 * u0 * u0 + 1);
        h[6 * n] += e * y * 2 * w0 * u1;
        h[6 * n + 6] += e * (2 * u1 * u1 + 1);
        h[6 * n + 5] += e * 2 * u1 * u0;
        factor(h, n);
        double[] out = p.b;
        int move = p.to >= 0 ? BAL : 0;
        for (int i = 0; i < n; i++) {
            int at = i * 2 * BAL;
            for (int k = 0; k < BAL; k++) {
                out[at + k] = move > 0 ? p.move[k * n + i] : 0;
                out[at + BAL + k] = 0;
            }
        }
        out[BAL] = p.from == 0 ? 1 : -1;
        for (int i = 1; i < BAL && p.from != 0; i++) {
            out[2 * BAL * i + BAL + i] = -1;
            out[BAL + i] = -p.mid[i];
        }
        if (move > 0) down(h, n, out, 0);
        down(h, n, out, BAL);
    }

    private static void down(double[] l, int n, double[] b, int col) {
        for (int i = 0; i < n; i++) {
            int own = i * 2 * BAL + col;
            double s0 = b[own];
            double s1 = b[own + 1];
            double s2 = b[own + 2];
            double s3 = b[own + 3];
            double s4 = b[own + 4];
            for (int k = 0, at = col; k < i; k++, at += 2 * BAL) {
                double x = l[i * n + k];
                s0 -= x * b[at];
                s1 -= x * b[at + 1];
                s2 -= x * b[at + 2];
                s3 -= x * b[at + 3];
                s4 -= x * b[at + 4];
            }
            double by = 1 / l[i * n + i];
            b[own] = s0 * by;
            b[own + 1] = s1 * by;
            b[own + 2] = s2 * by;
            b[own + 3] = s3 * by;
            b[own + 4] = s4 * by;
        }
    }

    private static void join(double[] b, int n, int left, int right, double[] out, int at, int step, int many, boolean half) {
        for (int i = 0; i < (left == 0 || !half ? BAL : many); i++) {
            double s0 = 0;
            double s1 = 0;
            double s2 = 0;
            double s3 = 0;
            double s4 = 0;
            for (int k = 0, r = 0; k < n; k++, r += 2 * BAL) {
                double x = b[r + left + i];
                s0 += x * b[r + right];
                s1 += x * b[r + right + 1];
                s2 += x * b[r + right + 2];
                s3 += x * b[r + right + 3];
                s4 += x * b[r + right + 4];
            }
            int to = at + i * step;
            int last = half ? i : many - 1;
            out[to] += s0;
            if (last > 0) out[to + 1] += s1;
            if (last > 1) out[to + 2] += s2;
            if (last > 2) out[to + 3] += s3;
            if (last > 3) out[to + 4] += s4;
        }
    }

    private static void lower(double[] l, int n, double[] v, int at) {
        for (int i = 0; i < n; i++) v[at + i] = (v[at + i] - dot(l, i * n, v, at, i)) / l[i * n + i];
    }

    private static void upper(double[] l, int n, double[] v, int at) {
        for (int i = n - 1; i >= 0; i--) {
            double x = v[at + i] / l[i * n + i];
            v[at + i] = x;
            for (int k = 0; k < i; k++) v[at + k] -= x * l[i * n + k];
        }
    }

    private static double norm(double[] s, int c) {
        double r = Math.sqrt(s[c + 1] * s[c + 1] + s[c + 2] * s[c + 2]);
        return Math.max((s[c] - r) * (s[c] + r), 1.0e-300);
    }

    private void assemble() {
        for (double[] m : main) Arrays.fill(m, 0.0);
        for (double[] m : side) Arrays.fill(m, 0.0);
        for (Part p : parts) {
            scale(p);
            int t = layer[field.from[p.edge]];
            int f = p.from - start[t];
            int nf = p.from == 0 ? 1 : BAL;
            int n = p.size;
            join(p.b, n, BAL, BAL, main[t], f * width[t] + f, width[t], nf, true);
            if (p.to < 0) continue;
            int g = p.to - start[t + 1];
            join(p.b, n, 0, 0, main[t + 1], g * width[t + 1] + g, width[t + 1], BAL, true);
            join(p.b, n, 0, BAL, side[t], g * width[t] + f, width[t], nf, false);
        }
        for (int t = 0; t < main.length; t++) {
            int d = width[t];
            for (int i = 0; i < d; i++) {
                int at = start[t] + i;
                if (price[at] > 0) main[t][i * d + i] += plus[at] / zPlus[at] + minus[at] / zMinus[at];
            }
        }
        for (int t = 0; t < main.length; t++) {
            int d = width[t];
            tall(main[t], d);
            if (t + 1 == main.length) break;
            across(main[t], d, side[t], main[t + 1], width[t + 1]);
        }
    }

    private void tall(double[] m, int n) {
        if (n < WIDE) {
            factor(m, n);
            return;
        }
        double[] u = turned;
        double[] r = line;
        for (int i = 0; i < n; i++) {
            for (int j = i; j < n; j++) r[j] = m[j * n + i];
            double own = r[i];
            int k = 0;
            for (; k + 3 < i; k += 4) less(r, 0, u, k * n, n, u[k * n + i], u[(k + 1) * n + i], u[(k + 2) * n + i], u[(k + 3) * n + i], i, n);
            for (; k < i; k++) less(r, 0, u, k * n, u[k * n + i], i, n);
            double root = r[i] > FIRM * own ? Math.sqrt(r[i]) : 1.0e30;
            r[i] = root;
            m[i * n + i] = root;
            u[i * n + i] = root;
            for (int j = i + 1; j < n; j++) {
                double x = r[j] / root;
                m[j * n + i] = x;
                u[i * n + j] = x;
            }
        }
    }

    private void across(double[] m, int d, double[] c, double[] next, int g) {
        if (g < WIDE) {
            for (int i = 0; i < g; i++) {
                lower(m, d, c, i * d);
                for (int j = 0; j <= i; j++) next[i * g + j] -= dot(c, i * d, c, j * d, d);
            }
            return;
        }
        double[] u = turned;
        double[] r = line;
        for (int i = 0; i < d; i++) {
            for (int j = 0; j < g; j++) r[j] = c[j * d + i];
            int k = 0;
            for (; k + 3 < i; k += 4) less(r, 0, u, k * g, g, m[i * d + k], m[i * d + k + 1], m[i * d + k + 2], m[i * d + k + 3], 0, g);
            for (; k < i; k++) less(r, 0, u, k * g, m[i * d + k], 0, g);
            double by = 1 / m[i * d + i];
            for (int j = 0; j < g; j++) u[i * g + j] = r[j] * by;
            for (int j = 0; j < g; j++) c[j * d + i] = u[i * g + j];
        }
        for (int i = 0; i < g; i++) {
            int k = 0;
            for (; k + 3 < d; k += 4) less(next, i * g, u, k * g, g, u[k * g + i], u[(k + 1) * g + i], u[(k + 2) * g + i], u[(k + 3) * g + i], 0, i + 1);
            for (; k < d; k++) less(next, i * g, u, k * g, u[k * g + i], 0, i + 1);
        }
    }

    private static void less(double[] out, int o, double[] a, int at, int step, double x0, double x1, double x2, double x3, int from, int to) {
        int b = at + step;
        int c = b + step;
        int d = c + step;
        for (int j = from; j < to; j++) out[o + j] -= x0 * a[at + j] + x1 * a[b + j] + x2 * a[c + j] + x3 * a[d + j];
    }

    private static void less(double[] out, int o, double[] a, int at, double x, int from, int to) {
        for (int j = from; j < to; j++) out[o + j] -= x * a[at + j];
    }

    private void solve(double[] v) {
        for (int t = 0; t < main.length; t++) {
            int d = width[t];
            if (t > 0) for (int i = 0; i < d; i++) v[start[t] + i] -= dot(side[t - 1], i * width[t - 1], v, start[t - 1], width[t - 1]);
            lower(main[t], d, v, start[t]);
        }
        for (int t = main.length - 1; t >= 0; t--) {
            int d = width[t];
            if (t + 1 < main.length) {
                for (int i = 0; i < width[t + 1]; i++) {
                    double x = v[start[t + 1] + i];
                    for (int k = 0; k < d; k++) v[start[t] + k] -= x * side[t][i * d + k];
                }
            }
            upper(main[t], d, v, start[t]);
        }
    }

    private void back(Part p, double[] v, double[] out, double by) {
        if (p.from == 0) out[0] += by * v[0];
        else {
            out[0] -= by * v[p.from];
            for (int i = 1; i < BAL; i++) {
                out[i] -= by * v[p.from + i];
                out[0] -= by * v[p.from + i] * p.mid[i];
            }
        }
        if (p.to < 0) return;
        for (int i = 0; i < BAL; i++) {
            double x = by * v[p.to + i];
            for (int k = p.stepFirst[i]; k < p.stepFirst[i + 1]; k++) out[p.stepAt[k]] += x * p.stepOf[k];
        }
    }

    private void ahead(Part p, double[] x, double[] out, double by) {
        if (p.from == 0) out[0] += by * x[0];
        else {
            out[p.from] -= by * x[0];
            for (int i = 1; i < BAL; i++) out[p.from + i] -= by * (x[i] + p.mid[i] * x[0]);
        }
        if (p.to < 0) return;
        for (int i = 0; i < BAL; i++) {
            double sum = 0;
            for (int k = p.stepFirst[i]; k < p.stepFirst[i + 1]; k++) sum += p.stepOf[k] * x[p.stepAt[k]];
            out[p.to + i] += by * sum;
        }
    }

    private static void sum(double[] b, int n, int col, double[] y, double[] out, int at, int many) {
        double s0 = 0;
        double s1 = 0;
        double s2 = 0;
        double s3 = 0;
        double s4 = 0;
        for (int i = 0, r = col; i < n; i++, r += 2 * BAL) {
            double v = y[i];
            s0 += b[r] * v;
            s1 += b[r + 1] * v;
            s2 += b[r + 2] * v;
            s3 += b[r + 3] * v;
            s4 += b[r + 4] * v;
        }
        out[at] += s0;
        if (many == 1) return;
        out[at + 1] += s1;
        out[at + 2] += s2;
        out[at + 3] += s3;
        out[at + 4] += s4;
    }

    private static void drop(double[] b, int n, int col, double[] v, int at, int many, double[] y) {
        double v0 = v[at];
        double v1 = many == 1 ? 0 : v[at + 1];
        double v2 = many == 1 ? 0 : v[at + 2];
        double v3 = many == 1 ? 0 : v[at + 3];
        double v4 = many == 1 ? 0 : v[at + 4];
        for (int i = 0, r = col; i < n; i++, r += 2 * BAL) y[i] -= b[r] * v0 + b[r + 1] * v1 + b[r + 2] * v2 + b[r + 3] * v3 + b[r + 4] * v4;
    }

    private static void wide(Part p, double[] in, double[] out, boolean inverse) {
        int c = p.count;
        double s = inverse ? -1 : 1;
        double e = inverse ? 1 / p.w[3] : p.w[3];
        double w1 = s * p.w[1];
        double w2 = s * p.w[2];
        double dot = w1 * in[c + 1] + w2 * in[c + 2];
        double a = in[c];
        double k = a + dot / (1 + p.w[0]);
        double x1 = in[c + 1] + k * w1;
        double x2 = in[c + 2] + k * w2;
        out[c] = e * (p.w[0] * a + dot);
        out[c + 1] = e * x1;
        out[c + 2] = e * x2;
    }

    private void direction(double centre, boolean corrected, double held) {
        System.arraycopy(rb, 0, rhs, 0, rows);
        for (Part p : parts) {
            int c = p.count;
            for (int i = 0; i < c; i++) {
                double d = -p.s[i] * p.z[i] + centre - (corrected ? p.ds[i] * p.dz[i] : 0);
                p.q[i] = d / p.z[i];
            }
            double[] l = spare[0];
            wide(p, p.z, l, false);
            double d0 = -(l[c] * l[c] + l[c + 1] * l[c + 1] + l[c + 2] * l[c + 2]) + centre;
            double d1 = -2 * l[c] * l[c + 1];
            double d2 = -2 * l[c] * l[c + 2];
            if (corrected) {
                double[] a = spare[1];
                double[] b = spare[2];
                wide(p, p.ds, a, true);
                wide(p, p.dz, b, false);
                d0 -= a[c] * b[c] + a[c + 1] * b[c + 1] + a[c + 2] * b[c + 2];
                d1 -= a[c] * b[c + 1] + b[c] * a[c + 1];
                d2 -= a[c] * b[c + 2] + b[c] * a[c + 2];
            }
            double det = norm(l, c);
            double x0 = (l[c] * d0 - l[c + 1] * d1 - l[c + 2] * d2) / det;
            double[] v = spare[3];
            v[c] = x0;
            v[c + 1] = (d1 - x0 * l[c + 1]) / l[c];
            v[c + 2] = (d2 - x0 * l[c + 2]) / l[c];
            wide(p, v, p.q, false);
            Arrays.fill(p.r, 0.0);
            back(p, nu, p.r, -held);
            if (rest > 0) for (int i = 8; i < p.shares; i += 2) p.r[i] -= held * rest;
            double[] k = spare[4];
            for (int i = 0; i < c + 3; i++) k[i] = held * p.rz[i] + p.q[i];
            for (int i = 0; i < c; i++) p.spread(i, held * p.z[i] + p.z[i] / p.s[i] * k[i], p.r);
            double[] j = spare[5];
            wide(p, k, v, true);
            wide(p, v, j, true);
            p.r[0] += p.push * (held * p.z[c] + j[c]);
            p.r[5] += held * p.z[c + 1] + j[c + 1];
            p.r[6] += held * p.z[c + 2] + j[c + 2];
            lower(p.low, p.size, p.r, 0);
            sum(p.b, p.size, BAL, p.r, rhs, p.from, p.from == 0 ? 1 : BAL);
            if (p.to >= 0) sum(p.b, p.size, 0, p.r, rhs, p.to, BAL);
        }
        for (int i = 0; i < rows; i++) {
            if (price[i] == 0) continue;
            qPlus[i] = (-plus[i] * zPlus[i] + centre - (corrected ? dPlus[i] * dzPlus[i] : 0)) / zPlus[i];
            qMinus[i] = (-minus[i] * zMinus[i] + centre - (corrected ? dMinus[i] * dzMinus[i] : 0)) / zMinus[i];
            double r1 = -held * (price[i] + nu[i] - zPlus[i]) + zPlus[i] / plus[i] * qPlus[i];
            double r2 = -held * (price[i] - nu[i] - zMinus[i]) + zMinus[i] / minus[i] * qMinus[i];
            dPlus[i] = r1 * plus[i] / zPlus[i];
            dMinus[i] = r2 * minus[i] / zMinus[i];
            rhs[i] += dPlus[i] - dMinus[i];
        }
        if (held != 1.0) for (int i = 0; i < rows; i++) rhs[i] += (held - 1.0) * rb[i];
        System.arraycopy(rhs, 0, dnu, 0, rows);
        solve(dnu);
        for (Part p : parts) {
            int c = p.count;
            drop(p.b, p.size, BAL, dnu, p.from, p.from == 0 ? 1 : BAL, p.r);
            if (p.to >= 0) drop(p.b, p.size, 0, dnu, p.to, BAL, p.r);
            System.arraycopy(p.r, 0, p.dx, 0, p.size);
            upper(p.low, p.size, p.dx, 0);
            for (int i = 0; i < c; i++) {
                p.ds[i] = p.form(i, p.dx) - held * p.rz[i];
                p.dz[i] = (p.q[i] - p.ds[i]) * p.z[i] / p.s[i];
            }
            p.ds[c] = p.push * p.dx[0] - held * p.rz[c];
            p.ds[c + 1] = p.dx[5] - held * p.rz[c + 1];
            p.ds[c + 2] = p.dx[6] - held * p.rz[c + 2];
            double[] k = spare[4];
            double[] v = spare[3];
            for (int i = c; i < c + 3; i++) k[i] = p.q[i] - p.ds[i];
            wide(p, k, v, true);
            wide(p, v, p.dz, true);
        }
        for (int i = 0; i < rows; i++) {
            if (price[i] == 0) continue;
            dPlus[i] -= dnu[i] * plus[i] / zPlus[i];
            dMinus[i] += dnu[i] * minus[i] / zMinus[i];
            dzPlus[i] = (qPlus[i] - dPlus[i]) * zPlus[i] / plus[i];
            dzMinus[i] = (qMinus[i] - dMinus[i]) * zMinus[i] / minus[i];
        }
    }

    private static double reach(double at, double by, double best) {
        return by < 0 ? Math.min(best, -at / by) : best;
    }

    private static double reach(double[] s, double[] d, int c, double best) {
        double a = d[c] * d[c] - d[c + 1] * d[c + 1] - d[c + 2] * d[c + 2];
        double b = s[c] * d[c] - s[c + 1] * d[c + 1] - s[c + 2] * d[c + 2];
        double k = norm(s, c);
        double disc = b * b - a * k;
        best = reach(s[c], d[c], best);
        if (disc < 0) return best;
        double root = b >= 0 ? -(b + Math.sqrt(disc)) : -b + Math.sqrt(disc);
        if (root == 0) return best;
        double t1 = k / root;
        double t2 = a == 0 ? -1 : root / a;
        if (t1 > 0) best = Math.min(best, t1);
        if (t2 > 0) best = Math.min(best, t2);
        return best;
    }

    private double[] steps() {
        double first = 1.0e9;
        double second = 1.0e9;
        for (Part p : parts) {
            for (int i = 0; i < p.count; i++) {
                first = reach(p.s[i], p.ds[i], first);
                second = reach(p.z[i], p.dz[i], second);
            }
            first = reach(p.s, p.ds, p.count, first);
            second = reach(p.z, p.dz, p.count, second);
        }
        for (int i = 0; i < rows; i++) {
            if (price[i] == 0) continue;
            first = reach(minus[i], dMinus[i], reach(plus[i], dPlus[i], first));
            second = reach(zMinus[i], dzMinus[i], reach(zPlus[i], dzPlus[i], second));
        }
        return new double[] {first, second};
    }

    private double gap(double first, double second) {
        double sum = 0;
        for (Part p : parts) for (int i = 0; i < p.count + 3; i++) sum += (p.s[i] + first * p.ds[i]) * (p.z[i] + second * p.dz[i]);
        for (int i = 0; i < rows; i++) {
            if (price[i] == 0) continue;
            sum += (plus[i] + first * dPlus[i]) * (zPlus[i] + second * dzPlus[i]) + (minus[i] + first * dMinus[i]) * (zMinus[i] + second * dzMinus[i]);
        }
        return sum;
    }

    private void residuals() {
        Arrays.fill(rb, 0.0);
        rb[0] = -1.0;
        cost = 0;
        double loose = 0;
        for (Part p : parts) {
            ahead(p, p.x, rb, 1.0);
            if (rest > 0) for (int i = 8; i < p.shares; i += 2) cost += rest * p.x[i];
            int c = p.count;
            for (int i = 0; i < c; i++) p.rz[i] = p.s[i] - p.form(i, p.x);
            p.rz[c] = p.s[c] - p.push * p.x[0];
            p.rz[c + 1] = p.s[c + 1] - p.x[5];
            p.rz[c + 2] = p.s[c + 2] - p.x[6];
            for (int i = 0; i < c + 3; i++) loose = Math.max(loose, Math.abs(p.rz[i]));
        }
        miss = loose;
        slack = 0;
        for (int i = 0; i < rows; i++) {
            if (price[i] > 0) {
                rb[i] += plus[i] - minus[i];
                cost += price[i] * (plus[i] + minus[i]);
                slack += price[i] * (plus[i] + minus[i]);
            }
            miss = Math.max(miss, Math.abs(rb[i]));
        }
        bound = -nu[0];
    }

    private boolean broken() {
        double sum = 0;
        for (double d : dnu) sum += d;
        for (Part p : parts) for (int i = 0; i < p.size; i++) sum += p.dx[i];
        return Double.isNaN(sum) || Double.isInfinite(sum);
    }

    boolean round() {
        for (Part p : parts) {
            Arrays.fill(p.ds, 0.0);
            Arrays.fill(p.dz, 0.0);
        }
        residuals();
        double now = gap(0, 0);
        assemble();
        direction(0.0, false, 1.0);
        double[] far = steps();
        double a = Math.min(1.0, far[0]);
        double b = Math.min(1.0, far[1]);
        double then = gap(a, b);
        double part = Math.max(0.0, Math.min(1.0, then / now));
        double sigma = Math.max(LEAST, MODE == 1 ? part * part : MODE == 2 ? Math.max(part * part * part, Math.pow(1 - Math.min(a, b), 2)) : part * part * part);
        direction(sigma * now / degree, true, 1.0 - sigma);
        if (MODE == 3) {
            double[] own = steps();
            if (Math.min(own[0], own[1]) < 0.1) {
                sigma = 0.8;
                direction(sigma * now / degree, false, 1.0 - sigma);
            }
        }
        if (broken()) {
            rounds++;
            return false;
        }
        far = steps();
        a = Math.min(1.0, STEP * far[0]);
        b = Math.min(1.0, STEP * far[1]);
        first = a;
        second = b;
        centre = sigma;
        for (Part p : parts) {
            for (int i = 0; i < p.size; i++) p.x[i] += a * p.dx[i];
            for (int i = 0; i < p.count + 3; i++) {
                p.s[i] += a * p.ds[i];
                p.z[i] += b * p.dz[i];
            }
        }
        for (int i = 0; i < rows; i++) {
            nu[i] += b * dnu[i];
            if (price[i] == 0) continue;
            plus[i] += a * dPlus[i];
            minus[i] += a * dMinus[i];
            zPlus[i] += b * dzPlus[i];
            zMinus[i] += b * dzMinus[i];
        }
        rounds++;
        residuals();
        return Math.max(a, b) > 1.0e-6 && !Double.isNaN(nu[0]);
    }

    double check() {
        Arrays.fill(field.weight, 0.0);
        for (int n = 1; n < field.nodes; n++) {
            if (row[n] < 0) continue;
            int at = start[layer[n]] + row[n] + 1;
            for (int d = 0; d < 4; d++) field.weight[n * 4 + d] = -nu[at + d];
        }
        for (Part p : parts) {
            for (int a = 0; a < 2; a++) {
                double m = (p.above[a] >= 0 ? p.z[p.above[a]] : 0) - (p.below[a] >= 0 ? p.z[p.below[a]] : 0);
                double k = (p.fast[a] >= 0 ? p.z[p.fast[a]] : 0) - (p.slow[a] >= 0 ? p.z[p.slow[a]] : 0);
                int at = ExactRivalField.hint(p.edge, a);
                field.hint[at] = m;
                field.hint[at + 1] = k;
                field.hint[at + 2] = p.upper[a] >= 0 ? p.z[p.upper[a]] : 0;
                field.hint[at + 3] = p.lower[a] >= 0 ? p.z[p.lower[a]] : 0;
            }
        }
        value = Math.min(value, field.value());
        return field.last;
    }

    double gap() {
        return gap(0, 0);
    }

    double[] flow() {
        double[] out = new double[field.edges * 5];
        for (Part p : parts) for (int d = 0; d < 5; d++) out[p.edge * 5 + d] += p.x[d] + p.mid[d] * p.x[0];
        return out;
    }

    double[] pushes() {
        double[] out = new double[field.edges * 4];
        for (Part p : parts) {
            int extra = 7;
            for (int a = 0; a < 2; a++) {
                if (p.limited[a] == 0) out[p.edge * 4 + a] += p.x[5 + a];
                if (p.limited[a] > 0 || field.slow(p.edge, a) != ExactRivalField.BOTH) continue;
                double still = p.x[extra];
                double run = p.x[3 + a] + p.mid[3 + a] * p.x[0] - still;
                out[p.edge * 4 + 2 + a] += Math.abs(still + run) < SLOW * p.x[0] ? Math.abs(run) : Math.abs(still);
                extra += 2;
            }
        }
        return out;
    }

    double[] limits() {
        double[] out = new double[field.edges * 2];
        for (Part p : parts) {
            double y = p.x[0];
            if (y < 1.0e-9 || field.soft[p.edge]) continue;
            for (int a = 0; a < 2; a++) {
                if (p.limited[a] == 0 || field.mode[2 * p.edge + a] != ExactRivalCut.LOOSE) continue;
                double v = p.x[3 + a] / y + p.mid[3 + a] + p.x[5 + a] / y;
                double limit = field.clamp[p.edge];
                double over = Math.abs(p.x[p.limited[a]] / y - Math.max(-limit, Math.min(limit, v))) - NEAR;
                if (over > 0) out[2 * p.edge + a] += y * over;
            }
        }
        return out;
    }

    double[] arrivals() {
        double[] out = new double[field.edges * 5];
        for (Part p : parts) for (int d = 0; d < 5; d++) out[p.edge * 5 + d] += dot(p.move, d * p.size, p.x, 0, p.size);
        return out;
    }
}

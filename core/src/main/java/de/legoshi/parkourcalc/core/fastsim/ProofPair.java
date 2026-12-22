package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;

final class ProofPair {

    static final boolean ON = Boolean.parseBoolean(System.getProperty("pkc.proofset.pair", "false"));

    private static final int[] PICKS = picks(System.getProperty("pkc.proofset.picks", "-2 -1 0 1 2 3 4 5 6 7 8 9 10 11 15"));
    private static final int N = PICKS.length;
    private static final int STILL = still();
    private static final int A = ProofSet.ANGLES;
    private static final int LINE = A * N;
    private static final int SIZE = N * LINE;
    private static final int[] PROBES = {0, STILL, STILL + (N - STILL) / 2, N - 1};
    private static final double[] C = leads();
    private static final double[] COS = ProofSet.PX;
    private static final double[] SIN = ProofSet.PZ;
    private static final double[] REACH = reach();
    private static final Stencils[] TABLES = new Stencils[2 * (ProofSet.COUNT + 1)];

    private static int[] picks(String text) {
        int[] picks = Arrays.stream(text.trim().split(" +"))
            .mapToInt(part -> ProofSet.ZERO + Integer.parseInt(part))
            .filter(pick -> pick >= 0)
            .map(pick -> Math.min(ProofSet.COUNT - 1, pick))
            .sorted().distinct().toArray();
        if (picks[picks.length - 1] != ProofSet.COUNT - 1) throw new IllegalArgumentException("the last lead is the limit of the air drag");
        return picks;
    }

    private static int still() {
        for (int k = 0; k < N; k++) if (PICKS[k] == ProofSet.ZERO) return k;
        throw new IllegalStateException();
    }

    private static double[] leads() {
        double[] leads = new double[N];
        for (int k = 0; k < N; k++) leads[k] = ProofSet.LEADS[PICKS[k]];
        return leads;
    }

    private static double[] reach() {
        double[] table = new double[SIZE];
        for (int i = 0, at = 0; i < N; i++) {
            for (int a = 0; a < A; a++) {
                for (int j = 0; j < N; j++, at++) {
                    table[at] = Math.sqrt(COS[a] * COS[a] * C[i] * C[i] + SIN[a] * SIN[a] * C[j] * C[j]) * (1 + 1e-14);
                }
            }
        }
        return table;
    }

    static double[] product(double[] bound) {
        double[] g = new double[SIZE];
        for (int i = 0, at = 0; i < N; i++) {
            for (int a = 0; a < A; a++) {
                double x = Math.abs(COS[a]) * bound[(COS[a] >= 0 ? 0 : ProofSet.HALF) * ProofSet.WIDTH + PICKS[i]];
                int row = (SIN[a] >= 0 ? A / 4 : 3 * A / 4) * ProofSet.WIDTH;
                double share = Math.abs(SIN[a]);
                for (int j = 0; j < N; j++, at++) {
                    double z = share * bound[row + PICKS[j]];
                    g[at] = x + z + 1e-15 * (Math.abs(x) + Math.abs(z));
                }
            }
        }
        return g;
    }

    static boolean contains(double[] g, double x, double z, double vx, double vz, double tolerance) {
        for (int i = 0, at = 0; i < N; i++) {
            double ownX = x + C[i] * vx;
            for (int a = 0; a < A; a++) {
                for (int j = 0; j < N; j++, at++) {
                    double value = COS[a] * ownX + SIN[a] * (z + C[j] * vz);
                    if (value > g[at] + tolerance * (1 + Math.max(Math.abs(C[i]), Math.abs(C[j])))) return false;
                }
            }
        }
        return true;
    }

    static double support(double[] g, double placeX, double placeZ, double speedX, double speedZ) {
        if (placeX == 0 || placeZ == 0) return Double.POSITIVE_INFINITY;
        double leadX = speedX / placeX;
        double leadZ = speedZ / placeZ;
        if (leadX < C[0] || leadX > C[N - 1] || leadZ < C[0] || leadZ > C[N - 1]) return Double.POSITIVE_INFINITY;
        int p = ProofSet.sector(placeX, placeZ);
        int q = (p + 1) % A;
        double whole = COS[p] * SIN[q] - SIN[p] * COS[q];
        double first = Math.max(0, (placeX * SIN[q] - placeZ * COS[q]) / whole);
        double second = Math.max(0, (COS[p] * placeZ - SIN[p] * placeX) / whole);
        int i = segment(leadX);
        int j = segment(leadZ);
        double s = (leadX - C[i]) / (C[i + 1] - C[i]);
        double t = (leadZ - C[j]) / (C[j + 1] - C[j]);
        double sum = 0;
        double size = 0;
        for (int end = 0; end < 2; end++) {
            double weight = end == 0 ? first : second;
            if (weight == 0) continue;
            int low = index(i, end == 0 ? p : q, j);
            double near = (1 - t) * g[low] + t * g[low + 1];
            double far = (1 - t) * g[low + LINE] + t * g[low + LINE + 1];
            sum += weight * ((1 - s) * near + s * far);
            size += weight * (Math.abs(g[low]) + Math.abs(g[low + 1]) + Math.abs(g[low + LINE]) + Math.abs(g[low + LINE + 1]));
        }
        return sum + 1e-14 * size;
    }

    private static int segment(double lead) {
        int i = N - 2;
        while (i > 0 && C[i] > lead) i--;
        return i;
    }

    static boolean join(double[] mine, double[] theirs) {
        boolean grew = false;
        for (int i = 0; i < SIZE; i++) {
            if (theirs[i] > mine[i]) {
                mine[i] = theirs[i];
                grew = true;
            }
        }
        return grew;
    }

    static double[] push(double[] g, double radius) {
        double[] out = new double[SIZE];
        for (int i = 0; i < SIZE; i++) out[i] = g[i] + radius * REACH[i];
        return out;
    }

    static double[] fixSpeed(double[] g, int axis, double low, double high, double value, double pad) {
        double[] out = new double[SIZE];
        double[] best = new double[Math.max(LINE, N)];
        if (axis == ProofSet.X) {
            Arrays.fill(best, Double.POSITIVE_INFINITY);
            for (int i = 0; i < N; i++) {
                for (int a = 0; a < A; a++) {
                    double turn = -COS[a] * C[i];
                    double shift = Math.max(turn * low, turn * high);
                    int from = index(i, a, 0);
                    int to = a * N;
                    for (int j = 0; j < N; j++) best[to + j] = Math.min(best[to + j], g[from + j] + shift);
                }
            }
            for (int i = 0; i < N; i++) {
                for (int a = 0; a < A; a++) {
                    double shift = COS[a] * C[i] * value + pad;
                    int to = index(i, a, 0);
                    int from = a * N;
                    for (int j = 0; j < N; j++) out[to + j] = best[from + j] + shift;
                }
            }
            return out;
        }
        for (int row = 0, a = 0; row < SIZE; row += N, a = a + 1 == A ? 0 : a + 1) {
            double least = Double.POSITIVE_INFINITY;
            for (int j = 0; j < N; j++) {
                double turn = -SIN[a] * C[j];
                least = Math.min(least, g[row + j] + Math.max(turn * low, turn * high));
            }
            for (int j = 0; j < N; j++) out[row + j] = least + SIN[a] * C[j] * value + pad;
        }
        return out;
    }

    private static int index(int i, int a, int j) {
        return i * LINE + a * N + j;
    }

    static boolean meetDiagonal(double[] g, double[] bound) {
        boolean better = false;
        for (int a = 0; a < A; a++) {
            for (int k = 0; k < N; k++) {
                double value = g[index(k, a, k)];
                int at = a * ProofSet.WIDTH + PICKS[k];
                if (value < bound[at]) {
                    if (value < bound[at] - ProofSet.WORTH) better = true;
                    bound[at] = value;
                }
            }
        }
        return better;
    }

    static void takeDiagonal(double[] g, double[] bound) {
        for (int a = 0; a < A; a++) {
            for (int k = 0; k < N; k++) {
                int at = index(k, a, k);
                g[at] = Math.min(g[at], bound[a * ProofSet.WIDTH + PICKS[k]]);
            }
        }
    }

    static double[] advance(double[] g, double keepX, double keepZ, double pad) {
        double[] half = new double[SIZE];
        int[] from = new int[N];
        double[] share = new double[N];
        places(keepX, from, share);
        for (int i = 0; i < N; i++) {
            int first = from[i] * LINE;
            int to = i * LINE;
            double t = share[i];
            if (t == 0) {
                System.arraycopy(g, first, half, to, LINE);
            } else {
                double rest = 1 - t;
                for (int k = 0; k < LINE; k++) half[to + k] = rest * g[first + k] + t * g[first + LINE + k];
            }
        }
        places(keepZ, from, share);
        double[] out = new double[SIZE];
        for (int row = 0; row < SIZE; row += N) {
            for (int j = 0; j < N; j++) {
                int at = row + from[j];
                double t = share[j];
                out[row + j] = (t == 0 ? half[at] : (1 - t) * half[at] + t * half[at + 1]) + pad;
            }
        }
        return out;
    }

    private static void places(double keep, int[] from, double[] share) {
        for (int k = 0; k < N; k++) {
            double lead = Math.min(C[N - 1], 1 + keep * C[k]);
            int i = N - 1;
            while (C[i] > lead) i--;
            from[k] = i;
            share[k] = C[i] == lead ? 0 : (lead - C[i]) / (C[i + 1] - C[i]);
        }
    }

    static double[] cut(double[] g, int axis, int column, boolean over, double limit, double pad) {
        double[] in = axis == ProofSet.X ? g : swap(g);
        double[] out = in.clone();
        table(column, over).apply(in, out, limit, pad);
        return axis == ProofSet.X ? out : swap(out);
    }

    private static double[] swap(double[] g) {
        double[] out = new double[SIZE];
        for (int i = 0, at = 0; i < N; i++) {
            for (int a = 0; a < A; a++) {
                int turned = (A / 4 - a + A) % A;
                for (int j = 0, to = turned * N + i; j < N; j++, at++, to += LINE) out[to] = g[at];
            }
        }
        return out;
    }

    private static Stencils table(int column, boolean over) {
        int at = 2 * column + (over ? 0 : 1);
        Stencils table = TABLES[at];
        if (table == null) {
            synchronized (TABLES) {
                table = TABLES[at];
                if (table == null) {
                    table = new Stencils(column, over);
                    TABLES[at] = table;
                    if (Boolean.getBoolean("pkc.proofset.show")) System.out.println("stencils " + column + " " + table.count + " of " + N * A);
                }
            }
        }
        return table;
    }

    private static final class Stencils {

        private int count;
        private final int[] first = new int[N * A + 1];
        private int[] rows = new int[5 * 1024];
        private double[] weights = new double[5 * 1024];

        Stencils(int column, boolean over) {
            double sign = over ? 1 : -1;
            double wallPlace = column == ProofSet.SPEED ? 0 : sign;
            double wallSpeed = column == ProofSet.SPEED ? sign : sign * ProofSet.LEADS[column];
            double[] stops = new double[4 * N + 2 * A];
            for (int i = 0; i < N; i++) {
                for (int a = 0; a < A; a++) {
                    double place = COS[a];
                    double speed = COS[a] * C[i];
                    int n = 0;
                    for (int v = 0; v < N; v++) {
                        double whole = wallPlace * C[v] - wallSpeed;
                        if (Math.abs(whole) < 1e-9) continue;
                        double weight = (place * C[v] - speed) / whole;
                        if (weight > 1e-9) stops[n++] = weight;
                    }
                    Arrays.sort(stops, 0, n);
                    int lines = n;
                    double far = (lines == 0 ? 0 : stops[lines - 1]) + 40;
                    double[] cell = new double[4];
                    for (int piece = 0; piece <= lines; piece++) {
                        double low = piece == 0 ? 0 : stops[piece - 1];
                        double high = piece == lines ? far : stops[piece];
                        if (high - low < 1e-9 || SIN[a] == 0) continue;
                        double inside = 1e-7 * (high - low);
                        double first = size(place - (low + inside) * wallPlace, speed - (low + inside) * wallSpeed, cell);
                        double last = size(place - (high - inside) * wallPlace, speed - (high - inside) * wallSpeed, cell);
                        for (int q = 1; q < A / 4; q++) {
                            double wanted = Math.abs(SIN[a]) * COS[q] / SIN[q];
                            double t = (wanted - first) / (last - first);
                            if (t > 1e-6 && t < 1 - 1e-6) stops[n++] = low + t * (high - low);
                        }
                    }
                    Arrays.sort(stops, 0, n);
                    first[i * A + a] = count;
                    for (int s = 0; s < n; s++) if (s == 0 || stops[s] > stops[s - 1] + 1e-9) add(i, a, stops[s], place - stops[s] * wallPlace, speed - stops[s] * wallSpeed, cell);
                }
            }
            first[N * A] = count;
        }

        private static double size(double place, double speed, double[] cell) {
            double best = Double.NEGATIVE_INFINITY;
            for (int v = 0; v < N; v++) {
                int w = v + 1 == N ? 0 : v + 1;
                double flip = v + 1 == N ? -1 : 1;
                double whole = flip * (C[w] - C[v]);
                if (whole <= 0) throw new IllegalStateException();
                double first = flip * (place * C[w] - speed) / whole;
                double second = (speed - place * C[v]) / whole;
                double side = first + second >= 0 ? 1 : -1;
                first *= side;
                second *= side;
                if (Math.min(first, second) <= best) continue;
                best = Math.min(first, second);
                cell[0] = v;
                cell[1] = side * Math.max(0, first);
                cell[2] = w;
                cell[3] = side * flip * Math.max(0, second);
            }
            if (best < -1e-12) throw new IllegalStateException(place + " " + speed);
            return Math.abs(cell[1]) + Math.abs(cell[3]);
        }

        private void add(int i, int a, double weight, double place, double speed, double[] cell) {
            if (5 * (count + 1) > rows.length) {
                rows = Arrays.copyOf(rows, 2 * rows.length);
                weights = Arrays.copyOf(weights, 2 * weights.length);
            }
            int at = 5 * count++;
            rows[at] = i * LINE + a * N;
            weights[at] = weight;
            double size = size(place, speed, cell);
            for (int end = 0; end < 2; end++) {
                double amount = cell[2 * end + 1];
                double share = size < 1e-14 ? 1 - end : Math.abs(amount) / size;
                double x = amount < 0 ? -size : size;
                double z = SIN[a];
                int q = ProofSet.sector(x, z);
                int next = (q + 1) % A;
                double whole = COS[q] * SIN[next] - SIN[q] * COS[next];
                rows[at + 1 + 2 * end] = (int) cell[2 * end] * LINE + q * N;
                rows[at + 2 + 2 * end] = (int) cell[2 * end] * LINE + next * N;
                weights[at + 1 + 2 * end] = share * Math.max(0, (x * SIN[next] - z * COS[next]) / whole);
                weights[at + 2 + 2 * end] = share * Math.max(0, (COS[q] * z - SIN[q] * x) / whole);
            }
        }

        void apply(double[] in, double[] out, double limit, double pad) {
            for (int d = 0; d < N * A; d++) {
                int from = first[d];
                int end = first[d + 1];
                if (from == end) continue;
                int to = d * N;
                int low = end;
                int high = from - 1;
                for (int probe = 0; probe < PROBES.length; probe++) {
                    int j = PROBES[probe];
                    double least = in[to + j];
                    int best = from - 1;
                    for (int s = from; s < end; s++) {
                        int at = 5 * s;
                        double value = weights[at] * limit + weights[at + 1] * in[rows[at + 1] + j] + weights[at + 2] * in[rows[at + 2] + j]
                            + weights[at + 3] * in[rows[at + 3] + j] + weights[at + 4] * in[rows[at + 4] + j];
                        if (value < least) {
                            least = value;
                            best = s;
                        }
                    }
                    low = Math.min(low, best);
                    high = Math.max(high, best);
                }
                if (high < from) continue;
                low = Math.max(from, low - 1);
                high = Math.min(end - 1, high + 1);
                for (int s = low; s <= high; s++) apply(s, in, out, limit, pad);
            }
        }

        private void apply(int s, double[] in, double[] out, double limit, double pad) {
            int at = 5 * s;
            double w1 = weights[at + 1];
            double w2 = weights[at + 2];
            double w3 = weights[at + 3];
            double w4 = weights[at + 4];
            double base = weights[at] * limit + pad * (1 + weights[at] + w1 + w2 + w3 + w4);
            int to = rows[at];
            int r1 = rows[at + 1];
            int r2 = rows[at + 2];
            int r3 = rows[at + 3];
            int r4 = rows[at + 4];
            for (int j = 0; j < N; j++) {
                double value = base + w1 * in[r1 + j] + w2 * in[r2 + j] + w3 * in[r3 + j] + w4 * in[r4 + j];
                if (value < out[to + j]) out[to + j] = value;
            }
        }
    }
}

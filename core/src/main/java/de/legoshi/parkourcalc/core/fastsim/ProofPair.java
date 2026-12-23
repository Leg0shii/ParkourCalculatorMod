package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;

final class ProofPair {

    static final boolean ON = Boolean.parseBoolean(System.getProperty("pkc.proofset.pair", "false"));

    private static final String PICKS = System.getProperty("pkc.proofset.picks", "-2 -1 0 1 2 3 4 5 6 7 8 9 10 11 15");

    private final ExactSetShape shape;
    private final int[] picks;
    private final int picked;
    private final int angles;
    private final int line;
    private final int size;
    private final int[] probes;
    private final double[] leads;
    private final double[] cos;
    private final double[] sin;
    private final double[] reach;
    private final Stencils[] tables;

    ProofPair(ExactSetShape shape) {
        this.shape = shape;
        picks = picks(PICKS);
        picked = picks.length;
        angles = shape.angles;
        line = angles * picked;
        size = picked * line;
        int still = still();
        probes = new int[] {0, still, still + (picked - still) / 2, picked - 1};
        leads = leads();
        cos = shape.px;
        sin = shape.pz;
        reach = reach();
        tables = new Stencils[2 * (shape.count + 1)];
    }

    private int[] picks(String text) {
        int[] picks = Arrays.stream(text.trim().split(" +"))
            .mapToInt(part -> shape.zero + Integer.parseInt(part))
            .filter(pick -> pick >= 0)
            .map(pick -> Math.min(shape.count - 1, pick))
            .sorted().distinct().toArray();
        if (picks[picks.length - 1] != shape.count - 1) throw new IllegalArgumentException("the last lead is the limit of the air drag");
        return picks;
    }

    private int still() {
        for (int k = 0; k < picked; k++) if (picks[k] == shape.zero) return k;
        throw new IllegalStateException();
    }

    private double[] leads() {
        double[] leads = new double[picked];
        for (int k = 0; k < picked; k++) leads[k] = shape.leads[picks[k]];
        return leads;
    }

    private double[] reach() {
        double[] table = new double[size];
        for (int i = 0, at = 0; i < picked; i++) {
            for (int a = 0; a < angles; a++) {
                for (int j = 0; j < picked; j++, at++) {
                    table[at] = Math.sqrt(cos[a] * cos[a] * leads[i] * leads[i] + sin[a] * sin[a] * leads[j] * leads[j]) * (1 + 1e-14);
                }
            }
        }
        return table;
    }

    double[] product(double[] bound) {
        double[] g = new double[size];
        for (int i = 0, at = 0; i < picked; i++) {
            for (int a = 0; a < angles; a++) {
                double x = Math.abs(cos[a]) * bound[(cos[a] >= 0 ? 0 : shape.half) * shape.width + picks[i]];
                int row = (sin[a] >= 0 ? angles / 4 : 3 * angles / 4) * shape.width;
                double share = Math.abs(sin[a]);
                for (int j = 0; j < picked; j++, at++) {
                    double z = share * bound[row + picks[j]];
                    g[at] = x + z + 1e-15 * (Math.abs(x) + Math.abs(z));
                }
            }
        }
        return g;
    }

    boolean contains(double[] g, double x, double z, double vx, double vz, double tolerance) {
        for (int i = 0, at = 0; i < picked; i++) {
            double ownX = x + leads[i] * vx;
            for (int a = 0; a < angles; a++) {
                for (int j = 0; j < picked; j++, at++) {
                    double value = cos[a] * ownX + sin[a] * (z + leads[j] * vz);
                    if (value > g[at] + tolerance * (1 + Math.max(Math.abs(leads[i]), Math.abs(leads[j])))) return false;
                }
            }
        }
        return true;
    }

    double support(double[] g, double placeX, double placeZ, double speedX, double speedZ) {
        if (placeX == 0 || placeZ == 0) return Double.POSITIVE_INFINITY;
        double leadX = speedX / placeX;
        double leadZ = speedZ / placeZ;
        if (leadX < leads[0] || leadX > leads[picked - 1] || leadZ < leads[0] || leadZ > leads[picked - 1]) return Double.POSITIVE_INFINITY;
        int p = shape.sector(placeX, placeZ);
        int q = (p + 1) % angles;
        double whole = cos[p] * sin[q] - sin[p] * cos[q];
        double first = Math.max(0, (placeX * sin[q] - placeZ * cos[q]) / whole);
        double second = Math.max(0, (cos[p] * placeZ - sin[p] * placeX) / whole);
        int i = segment(leadX);
        int j = segment(leadZ);
        double s = (leadX - leads[i]) / (leads[i + 1] - leads[i]);
        double t = (leadZ - leads[j]) / (leads[j + 1] - leads[j]);
        double sum = 0;
        double size = 0;
        for (int end = 0; end < 2; end++) {
            double weight = end == 0 ? first : second;
            if (weight == 0) continue;
            int low = index(i, end == 0 ? p : q, j);
            double near = (1 - t) * g[low] + t * g[low + 1];
            double far = (1 - t) * g[low + line] + t * g[low + line + 1];
            sum += weight * ((1 - s) * near + s * far);
            size += weight * (Math.abs(g[low]) + Math.abs(g[low + 1]) + Math.abs(g[low + line]) + Math.abs(g[low + line + 1]));
        }
        return sum + 1e-14 * size;
    }

    private int segment(double lead) {
        int i = picked - 2;
        while (i > 0 && leads[i] > lead) i--;
        return i;
    }

    boolean join(double[] mine, double[] theirs) {
        boolean grew = false;
        for (int i = 0; i < size; i++) {
            if (theirs[i] > mine[i]) {
                mine[i] = theirs[i];
                grew = true;
            }
        }
        return grew;
    }

    double[] push(double[] g, double radius) {
        double[] out = new double[size];
        for (int i = 0; i < size; i++) out[i] = g[i] + radius * reach[i];
        return out;
    }

    double[] push(double[] g, ExactSector sector) {
        double[] out = new double[size];
        for (int i = 0, at = 0; i < picked; i++) {
            for (int a = 0; a < angles; a++) {
                for (int j = 0; j < picked; j++, at++) out[at] = g[at] + sector.support(cos[a] * leads[i], sin[a] * leads[j]) + 1.0e-14;
            }
        }
        return out;
    }

    double[] fixSpeed(double[] g, int axis, double low, double high, double value, double pad) {
        double[] out = new double[size];
        double[] best = new double[Math.max(line, picked)];
        if (axis == ProofSet.X) {
            Arrays.fill(best, Double.POSITIVE_INFINITY);
            for (int i = 0; i < picked; i++) {
                for (int a = 0; a < angles; a++) {
                    double turn = -cos[a] * leads[i];
                    double shift = Math.max(turn * low, turn * high);
                    int from = index(i, a, 0);
                    int to = a * picked;
                    for (int j = 0; j < picked; j++) best[to + j] = Math.min(best[to + j], g[from + j] + shift);
                }
            }
            for (int i = 0; i < picked; i++) {
                for (int a = 0; a < angles; a++) {
                    double shift = cos[a] * leads[i] * value + pad;
                    int to = index(i, a, 0);
                    int from = a * picked;
                    for (int j = 0; j < picked; j++) out[to + j] = best[from + j] + shift;
                }
            }
            return out;
        }
        for (int row = 0, a = 0; row < size; row += picked, a = a + 1 == angles ? 0 : a + 1) {
            double least = Double.POSITIVE_INFINITY;
            for (int j = 0; j < picked; j++) {
                double turn = -sin[a] * leads[j];
                least = Math.min(least, g[row + j] + Math.max(turn * low, turn * high));
            }
            for (int j = 0; j < picked; j++) out[row + j] = least + sin[a] * leads[j] * value + pad;
        }
        return out;
    }

    private int index(int i, int a, int j) {
        return i * line + a * picked + j;
    }

    boolean meetDiagonal(double[] g, double[] bound) {
        boolean better = false;
        for (int a = 0; a < angles; a++) {
            for (int k = 0; k < picked; k++) {
                double value = g[index(k, a, k)];
                int at = a * shape.width + picks[k];
                if (value < bound[at]) {
                    if (value < bound[at] - ExactSetShape.WORTH) better = true;
                    bound[at] = value;
                }
            }
        }
        return better;
    }

    void takeDiagonal(double[] g, double[] bound) {
        for (int a = 0; a < angles; a++) {
            for (int k = 0; k < picked; k++) {
                int at = index(k, a, k);
                g[at] = Math.min(g[at], bound[a * shape.width + picks[k]]);
            }
        }
    }

    double[] advance(double[] g, double keepX, double keepZ, double pad) {
        double[] half = new double[size];
        int[] from = new int[picked];
        double[] share = new double[picked];
        places(keepX, from, share);
        for (int i = 0; i < picked; i++) {
            int first = from[i] * line;
            int to = i * line;
            double t = share[i];
            if (t == 0) {
                System.arraycopy(g, first, half, to, line);
            } else {
                double rest = 1 - t;
                for (int k = 0; k < line; k++) half[to + k] = rest * g[first + k] + t * g[first + line + k];
            }
        }
        places(keepZ, from, share);
        double[] out = new double[size];
        for (int row = 0; row < size; row += picked) {
            for (int j = 0; j < picked; j++) {
                int at = row + from[j];
                double t = share[j];
                out[row + j] = (t == 0 ? half[at] : (1 - t) * half[at] + t * half[at + 1]) + pad;
            }
        }
        return out;
    }

    private void places(double keep, int[] from, double[] share) {
        for (int k = 0; k < picked; k++) {
            double lead = Math.min(leads[picked - 1], 1 + keep * leads[k]);
            int i = picked - 1;
            while (leads[i] > lead) i--;
            from[k] = i;
            share[k] = leads[i] == lead ? 0 : (lead - leads[i]) / (leads[i + 1] - leads[i]);
        }
    }

    double[] cut(double[] g, int axis, int column, boolean over, double limit, double pad) {
        double[] in = axis == ProofSet.X ? g : swap(g);
        double[] out = in.clone();
        table(column, over).apply(in, out, limit, pad);
        return axis == ProofSet.X ? out : swap(out);
    }

    private double[] swap(double[] g) {
        double[] out = new double[size];
        for (int i = 0, at = 0; i < picked; i++) {
            for (int a = 0; a < angles; a++) {
                int turned = (angles / 4 - a + angles) % angles;
                for (int j = 0, to = turned * picked + i; j < picked; j++, at++, to += line) out[to] = g[at];
            }
        }
        return out;
    }

    private Stencils table(int column, boolean over) {
        int at = 2 * column + (over ? 0 : 1);
        Stencils table = tables[at];
        if (table == null) {
            synchronized (tables) {
                table = tables[at];
                if (table == null) {
                    table = new Stencils(column, over);
                    tables[at] = table;
                    if (Boolean.getBoolean("pkc.proofset.show")) System.out.println("stencils " + column + " " + table.count + " of " + picked * angles);
                }
            }
        }
        return table;
    }

    private final class Stencils {

        private int count;
        private final int[] first = new int[picked * angles + 1];
        private int[] rows = new int[5 * 1024];
        private double[] weights = new double[5 * 1024];

        Stencils(int column, boolean over) {
            double sign = over ? 1 : -1;
            double wallPlace = column == shape.speed ? 0 : sign;
            double wallSpeed = column == shape.speed ? sign : sign * shape.leads[column];
            double[] stops = new double[4 * picked + 2 * angles];
            for (int i = 0; i < picked; i++) {
                for (int a = 0; a < angles; a++) {
                    double place = cos[a];
                    double speed = cos[a] * leads[i];
                    int n = 0;
                    for (int v = 0; v < picked; v++) {
                        double whole = wallPlace * leads[v] - wallSpeed;
                        if (Math.abs(whole) < 1e-9) continue;
                        double weight = (place * leads[v] - speed) / whole;
                        if (weight > 1e-9) stops[n++] = weight;
                    }
                    Arrays.sort(stops, 0, n);
                    int lines = n;
                    double far = (lines == 0 ? 0 : stops[lines - 1]) + 40;
                    double[] cell = new double[4];
                    for (int piece = 0; piece <= lines; piece++) {
                        double low = piece == 0 ? 0 : stops[piece - 1];
                        double high = piece == lines ? far : stops[piece];
                        if (high - low < 1e-9 || sin[a] == 0) continue;
                        double inside = 1e-7 * (high - low);
                        double first = size(place - (low + inside) * wallPlace, speed - (low + inside) * wallSpeed, cell);
                        double last = size(place - (high - inside) * wallPlace, speed - (high - inside) * wallSpeed, cell);
                        for (int q = 1; q < angles / 4; q++) {
                            double wanted = Math.abs(sin[a]) * cos[q] / sin[q];
                            double t = (wanted - first) / (last - first);
                            if (t > 1e-6 && t < 1 - 1e-6) stops[n++] = low + t * (high - low);
                        }
                    }
                    Arrays.sort(stops, 0, n);
                    first[i * angles + a] = count;
                    for (int s = 0; s < n; s++) if (s == 0 || stops[s] > stops[s - 1] + 1e-9) add(i, a, stops[s], place - stops[s] * wallPlace, speed - stops[s] * wallSpeed, cell);
                }
            }
            first[picked * angles] = count;
        }

        private double size(double place, double speed, double[] cell) {
            double best = Double.NEGATIVE_INFINITY;
            for (int v = 0; v < picked; v++) {
                int w = v + 1 == picked ? 0 : v + 1;
                double flip = v + 1 == picked ? -1 : 1;
                double whole = flip * (leads[w] - leads[v]);
                if (whole <= 0) throw new IllegalStateException();
                double first = flip * (place * leads[w] - speed) / whole;
                double second = (speed - place * leads[v]) / whole;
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
            rows[at] = i * line + a * picked;
            weights[at] = weight;
            double size = size(place, speed, cell);
            for (int end = 0; end < 2; end++) {
                double amount = cell[2 * end + 1];
                double share = size < 1e-14 ? 1 - end : Math.abs(amount) / size;
                double x = amount < 0 ? -size : size;
                double z = sin[a];
                int q = shape.sector(x, z);
                int next = (q + 1) % angles;
                double whole = cos[q] * sin[next] - sin[q] * cos[next];
                rows[at + 1 + 2 * end] = (int) cell[2 * end] * line + q * picked;
                rows[at + 2 + 2 * end] = (int) cell[2 * end] * line + next * picked;
                weights[at + 1 + 2 * end] = share * Math.max(0, (x * sin[next] - z * cos[next]) / whole);
                weights[at + 2 + 2 * end] = share * Math.max(0, (cos[q] * z - sin[q] * x) / whole);
            }
        }

        void apply(double[] in, double[] out, double limit, double pad) {
            for (int d = 0; d < picked * angles; d++) {
                int from = first[d];
                int end = first[d + 1];
                if (from == end || !gains(from, in, d * picked, limit)) continue;
                int low = end;
                int high = from - 1;
                for (int j : probes) {
                    int best = lowest(from, end, in, j, limit);
                    if (value(best, in, j, limit) >= in[d * picked + j]) best = from - 1;
                    low = Math.min(low, best);
                    high = Math.max(high, best);
                }
                low = Math.max(from, low - 1);
                high = Math.min(end - 1, high + 1);
                for (int s = low; s <= high; s++) apply(s, in, out, limit, pad);
            }
        }

        private boolean gains(int s, double[] in, int to, double limit) {
            int at = 5 * s;
            double base = weights[at] * limit;
            double w1 = weights[at + 1];
            double w2 = weights[at + 2];
            double w3 = weights[at + 3];
            double w4 = weights[at + 4];
            int r1 = rows[at + 1];
            int r2 = rows[at + 2];
            int r3 = rows[at + 3];
            int r4 = rows[at + 4];
            double most = 0;
            for (int j = 0; j < picked; j++) {
                double gain = in[to + j] - (base + w1 * in[r1 + j] + w2 * in[r2 + j] + w3 * in[r3 + j] + w4 * in[r4 + j]);
                if (gain > most) most = gain;
            }
            return most > 0;
        }

        private double value(int s, double[] in, int j, double limit) {
            int at = 5 * s;
            return weights[at] * limit + weights[at + 1] * in[rows[at + 1] + j] + weights[at + 2] * in[rows[at + 2] + j]
                + weights[at + 3] * in[rows[at + 3] + j] + weights[at + 4] * in[rows[at + 4] + j];
        }

        private int lowest(int from, int end, double[] in, int j, double limit) {
            int low = from;
            int high = end - 1;
            while (low < high) {
                int middle = low + high >>> 1;
                if (value(middle, in, j, limit) <= value(middle + 1, in, j, limit)) high = middle;
                else low = middle + 1;
            }
            return low;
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
            for (int j = 0; j < picked; j++) {
                double value = base + w1 * in[r1 + j] + w2 * in[r2 + j] + w3 * in[r3 + j] + w4 * in[r4 + j];
                if (value < out[to + j]) out[to + j] = value;
            }
        }
    }
}

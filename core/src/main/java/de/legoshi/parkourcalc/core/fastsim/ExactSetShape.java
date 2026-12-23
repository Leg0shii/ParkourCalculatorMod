package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class ExactSetShape {

    static final double AIR_KEEP = 0.91F;
    static final double ROUNDING = 1e-15;
    static final double HOLLOW = 1e-12;
    private static final double LOOSE = 8 * ROUNDING;
    private static final double EASY = 1e-4;
    static final double WORTH = Double.parseDouble(System.getProperty("pkc.proofset.worth", "1e-7"));
    private static final Map<String, ExactSetShape> SHAPES = new ConcurrentHashMap<String, ExactSetShape>();
    static final ExactSetShape USUAL = of(Integer.getInteger("pkc.proofset.angles", 32), Integer.getInteger("pkc.proofset.back", 12), Integer.getInteger("pkc.proofset.air", 3));

    final int angles;
    final int half;
    final int count;
    final int width;
    final int speed;
    final int zero;
    final int one;
    final double[] leads;
    final double[] px;
    final double[] pz;
    final int plane;
    final double[] planeX;
    final double[] planeY;
    final double airShare;
    final Clip[] clips;
    final Loop planes;
    final Loop turns;
    private final double[] turnCos;
    private final double[] turnSin;
    private final double[] turnOver;
    private final double[] turnPad;
    private final double[] slopes;
    private final Map<Double, Lean> known = new ConcurrentHashMap<Double, Lean>();
    private volatile Lean latest;
    private volatile ProofPair pairs;

    static ExactSetShape of(int angles, int back, int air) {
        if (angles < 8 || Integer.bitCount(angles) != 1 || back < 1 || air < 1) throw new IllegalArgumentException(angles + " " + back + " " + air);
        return SHAPES.computeIfAbsent(angles + " " + back + " " + air, key -> new ExactSetShape(angles, back, air));
    }

    private ExactSetShape(int angles, int back, int air) {
        this.angles = angles;
        half = angles / 2;
        leads = leads(back, air);
        count = leads.length;
        width = count + 1;
        speed = count;
        zero = indexOf(0.0);
        one = indexOf(1.0);
        px = new double[angles];
        pz = new double[angles];
        plane = 2 * count + 2;
        planeX = new double[plane];
        planeY = new double[plane];
        airShare = (1 + AIR_KEEP * leads[count - 2] - leads[count - 2]) / (leads[count - 1] - leads[count - 2]);
        clips = new Clip[plane];
        turnCos = new double[half];
        turnSin = new double[half];
        turnOver = new double[half];
        turnPad = new double[half];
        slopes = new double[angles / 8 + 1];
        double[] quarter = new double[angles / 4 + 1];
        for (int i = 0; i < quarter.length; i++) quarter[i] = StrictMath.cos(2 * StrictMath.PI * i / angles);
        quarter[0] = 1.0;
        quarter[angles / 4] = 0.0;
        for (int i = 0; i < angles; i++) {
            px[i] = cosine(quarter, i);
            pz[i] = cosine(quarter, i + 3 * angles / 4);
        }
        planeY[0] = -1;
        planeY[count + 1] = 1;
        for (int k = 0; k < count; k++) {
            planeX[1 + k] = 1;
            planeY[1 + k] = leads[k];
            planeX[count + 2 + k] = -1;
            planeY[count + 2 + k] = -leads[k];
        }
        for (int j = 0; j < plane; j++) clips[j] = new Clip(j);
        planes = new Loop(planeX, planeY);
        turns = new Loop(px, pz);
        double worst = 0;
        for (int m = half - 1; m > 0; m--) {
            turnCos[m] = px[m];
            turnSin[m] = pz[m];
            turnOver[m] = 1 / pz[m];
            worst = Math.max(worst, 2 / pz[m]);
            turnPad[m] = 4 * ROUNDING * (2 + pz[m] * worst);
        }
        for (int i = 0; i < slopes.length; i++) slopes[i] = StrictMath.tan(2 * StrictMath.PI * i / angles);
    }

    ProofPair pairs() {
        ProofPair found = pairs;
        if (found == null) {
            synchronized (this) {
                found = pairs;
                if (found == null) pairs = found = new ProofPair(this);
            }
        }
        return found;
    }

    private double cosine(double[] quarter, int index) {
        int i = index % angles;
        int fourth = angles / 4;
        if (i <= fourth) return quarter[i];
        if (i <= 2 * fourth) return -quarter[2 * fourth - i];
        if (i <= 3 * fourth) return -quarter[i - 2 * fourth];
        return quarter[angles - i];
    }

    private static double[] leads(int back, int air) {
        double[] list = new double[back + air + 2];
        double lead = 0;
        for (int i = back - 1; i >= 0; i--) {
            lead = (lead - 1) / AIR_KEEP;
            list[i] = lead;
        }
        lead = 0;
        for (int i = 0; i <= air; i++) {
            list[back + i] = lead;
            lead = 1 + AIR_KEEP * lead;
        }
        list[back + air + 1] = 1 / (1 - AIR_KEEP);
        return list;
    }

    private int indexOf(double lead) {
        for (int k = 0; k < count; k++) if (leads[k] == lead) return k;
        throw new IllegalStateException();
    }

    int sector(double dx, double dz) {
        double ax = Math.abs(dx);
        double az = Math.abs(dz);
        double small = Math.min(ax, az);
        double large = Math.max(ax, az);
        int step = 0;
        while (step + 2 < slopes.length && small >= slopes[step + 1] * large) step++;
        int p = az <= ax ? step : angles / 4 - 1 - step;
        if (dx < 0) p = half - 1 - p;
        if (dz < 0) p = angles - 1 - p;
        int q = p + 1 & angles - 1;
        double most = 4e-16 * large;
        if (dx * pz[q] - dz * px[q] >= -most && px[p] * dz - pz[p] * dx >= -most) return p;
        return searched(dx, dz);
    }

    private int searched(double dx, double dz) {
        int guess = (int) Math.floor(Math.atan2(dz, dx) / (2 * Math.PI) * angles);
        int best = 0;
        double most = Double.NEGATIVE_INFINITY;
        for (int step = -1; step <= 1; step++) {
            int p = ((guess + step) % angles + angles) % angles;
            int q = (p + 1) % angles;
            double inside = Math.min(dx * pz[q] - dz * px[q], px[p] * dz - pz[p] * dx);
            if (inside > most) {
                most = inside;
                best = p;
            }
        }
        return best;
    }

    int below(double lead) {
        int low = 0;
        int high = count - 1;
        while (low < high) {
            int middle = low + high + 1 >>> 1;
            if (leads[middle] <= lead) low = middle;
            else high = middle - 1;
        }
        return low;
    }

    void around(double[] h, int own, double[] old, int from, double scale) {
        int most = angles * width - 1;
        for (int k = 0; k < width; k++) {
            double b = h[own * width + k];
            if (!(b < old[from + k])) continue;
            for (int turn = -width; turn <= width; turn += 2 * width) {
                double reach = 1e300;
                int best = 0;
                int i = own * width + k;
                for (int m = 1; m < half; m++) {
                    i += turn;
                    if (i > most) i -= most + 1;
                    else if (i < 0) i += most + 1;
                    double room = h[i] - b * turnCos[m];
                    double spare = room - reach * turnSin[m];
                    if (spare > EASY) break;
                    if (spare < 0.0) {
                        reach = room * turnOver[m];
                        best = m;
                    }
                }
                i = own * width + k;
                for (int m = 1; m < best; m++) {
                    i += turn;
                    if (i > most) i -= most + 1;
                    else if (i < 0) i += most + 1;
                    double value = b * turnCos[m] + reach * turnSin[m] + turnPad[m] * scale;
                    if (value < h[i]) h[i] = value;
                }
            }
        }
    }

    void around(double[] h, int own, double scale) {
        double[] b = new double[width];
        double[] t = new double[width];
        System.arraycopy(h, own * width, b, 0, width);
        for (int turn = 1; turn >= -1; turn -= 2) {
            Arrays.fill(t, Double.POSITIVE_INFINITY);
            for (int m = half - 1; m > 0; m--) around(h, (own + turn * m & angles - 1) * width, b, t, turnCos[m], turnSin[m], turnOver[m], turnPad[m] * scale);
        }
    }

    private static void around(double[] h, int row, double[] b, double[] t, double cos, double sin, double over, double pad) {
        for (int k = 0; k < b.length; k++) {
            double old = h[row + k];
            double line = b[k] * cos;
            double own = (old - line) * over;
            double least = t[k];
            if (own < least) {
                t[k] = own;
                continue;
            }
            double value = line + least * sin + pad;
            if (value < old) h[row + k] = value;
        }
    }

    static final class Loop {
        private final int n;
        private final double[] nx;
        private final double[] ny;
        private final double[] left;
        private final double[] right;
        private final double[] room;

        Loop(double[] nx, double[] ny) {
            n = nx.length;
            this.nx = nx;
            this.ny = ny;
            left = new double[n];
            right = new double[n];
            room = new double[n];
            for (int j = 0; j < n; j++) {
                int i = j == 0 ? n - 1 : j - 1;
                int k = j == n - 1 ? 0 : j + 1;
                double wj = nx[i] * ny[k] - ny[i] * nx[k];
                left[j] = (nx[j] * ny[k] - ny[j] * nx[k]) / wj;
                right[j] = (nx[i] * ny[j] - ny[i] * nx[j]) / wj;
                room[j] = LOOSE * (1 + left[j] + right[j]);
            }
        }

        int close(double[] b, int[] before, int[] after, double scale) {
            int bad = 0;
            double last = b[n - 1];
            double here = b[0];
            for (int j = 0; j < n; j++) {
                double next = j == n - 1 ? b[0] : b[j + 1];
                if (here > left[j] * last + right[j] * next + room[j] * scale) before[bad++] = j;
                last = here;
                here = next;
            }
            if (bad == 0) return 0;
            int[] todo = new int[bad + 2 * n];
            System.arraycopy(before, 0, todo, 0, bad);
            for (int j = 0; j < n; j++) {
                before[j] = j - 1;
                after[j] = j + 1;
            }
            before[0] = n - 1;
            after[n - 1] = 0;
            int from = -1;
            while (bad > 0) {
                int j = todo[--bad];
                int i = before[j];
                if (i < 0) continue;
                int k = after[j];
                double wi = nx[j] * ny[k] - ny[j] * nx[k];
                double wk = nx[i] * ny[j] - ny[i] * nx[j];
                double wj = nx[i] * ny[k] - ny[i] * nx[k];
                double gap = wi * b[i] + wk * b[k] - wj * b[j];
                if (wj > 1e-9) {
                    if (gap >= -LOOSE * scale * (wi + wk + wj)) continue;
                    after[i] = k;
                    before[k] = i;
                    before[j] = -1;
                    todo[bad++] = i;
                    todo[bad++] = k;
                    from = i;
                } else if (gap < -HOLLOW * scale * (wi + wk - wj)) {
                    return -1;
                }
            }
            if (from < 0) return 0;
            while (before[from] < 0) from = from == 0 ? n - 1 : from - 1;
            int changed = 0;
            int i = from;
            do {
                int k = after[i];
                int m = i + 1 == n ? 0 : i + 1;
                if (m != k) {
                    double over = 1.0 / (nx[i] * ny[k] - ny[i] * nx[k]);
                    while (m != k) {
                        double wi = (nx[m] * ny[k] - ny[m] * nx[k]) * over;
                        double wk = (nx[i] * ny[m] - ny[i] * nx[m]) * over;
                        double value = wi * b[i] + wk * b[k] + ROUNDING * scale * (1 + wi + wk);
                        if (value < b[m]) {
                            b[m] = value;
                            changed++;
                        }
                        m = m + 1 == n ? 0 : m + 1;
                    }
                }
                i = k;
            } while (i != from);
            return changed;
        }
    }

    final class Clip {
        private final int own;
        private final int[][] order = new int[2][];
        private final double[][] along = new double[2][];
        private final double[][] apart = new double[2][];
        private final double[][] over = new double[2][];
        private final double[][] pad = new double[2][];

        Clip(int own) {
            this.own = own;
            double x = planeX[own];
            double y = planeY[own];
            double size = x * x + y * y;
            for (int side = 0; side < 2; side++) {
                int[] list = new int[plane];
                int n = 0;
                for (int step = plane - 1; step > 0; step--) {
                    int j = side == 0 ? (own + step) % plane : (own - step + plane) % plane;
                    double cross = (x * planeY[j] - y * planeX[j]) * (side == 0 ? 1 : -1);
                    if (cross > 1e-9) list[n++] = j;
                }
                order[side] = Arrays.copyOf(list, n);
                along[side] = new double[n];
                apart[side] = new double[n];
                over[side] = new double[n];
                pad[side] = new double[n];
                double worst = 0;
                for (int i = 0; i < n; i++) {
                    int j = list[i];
                    double a = (x * planeX[j] + y * planeY[j]) / size;
                    double b = (x * planeY[j] - y * planeX[j]) * (side == 0 ? 1 : -1) / size;
                    along[side][i] = a;
                    apart[side][i] = b;
                    over[side][i] = 1 / b;
                    worst = Math.max(worst, (1 + Math.abs(a)) / b);
                    pad[side][i] = 4 * ROUNDING * (1 + Math.abs(a) + b * worst);
                }
            }
        }

        void near(double[] h, double scale) {
            double limit = h[own];
            for (int side = 0; side < 2; side++) {
                int[] list = order[side];
                double[] a = along[side];
                double[] b = apart[side];
                double[] c = over[side];
                double[] d = pad[side];
                double reach = 1e300;
                int best = list.length;
                for (int i = list.length - 1; i >= 0; i--) {
                    double room = h[list[i]] - a[i] * limit;
                    double spare = room - b[i] * reach;
                    if (spare > EASY) break;
                    if (spare < 0.0) {
                        reach = room * c[i];
                        best = i;
                    }
                }
                for (int i = list.length - 1; i > best; i--) {
                    double value = a[i] * limit + b[i] * reach + d[i] * scale;
                    if (value < h[list[i]]) h[list[i]] = value;
                }
            }
        }

        void apply(double[] h, double scale) {
            double limit = h[own];
            for (int side = 0; side < 2; side++) {
                int[] list = order[side];
                double[] a = along[side];
                double[] b = apart[side];
                double[] c = over[side];
                double[] d = pad[side];
                double least = Double.POSITIVE_INFINITY;
                for (int i = 0; i < list.length; i++) {
                    int j = list[i];
                    double line = a[i] * limit;
                    double own = (h[j] - line) * c[i];
                    if (own < least) {
                        least = own;
                        continue;
                    }
                    double value = line + b[i] * least + d[i] * scale;
                    if (value < h[j]) h[j] = value;
                }
            }
        }
    }

    static int relax(double[] nx, double[] ny, double[] b, int n, int[] before, int[] after, double scale) {
        for (int j = 0; j < n; j++) {
            before[j] = j - 1;
            after[j] = j + 1;
        }
        before[0] = n - 1;
        after[n - 1] = 0;
        int alive = n;
        int clean = 0;
        int j = 0;
        while (clean < alive) {
            int i = before[j];
            int k = after[j];
            double wi = nx[j] * ny[k] - ny[j] * nx[k];
            double wk = nx[i] * ny[j] - ny[i] * nx[j];
            double wj = nx[i] * ny[k] - ny[i] * nx[k];
            double gap = wi * b[i] + wk * b[k] - wj * b[j];
            if (wj > 1e-9) {
                if (gap <= 0) {
                    after[i] = k;
                    before[k] = i;
                    clean = clean >= alive - 1 ? 0 : Math.max(0, clean - 1);
                    alive--;
                    j = i;
                    continue;
                }
            } else if (gap < -HOLLOW * scale * (wi + wk - wj)) {
                return -1;
            }
            clean++;
            j = k;
        }
        int changed = 0;
        int i = j;
        do {
            int k = after[i];
            int m = i + 1 == n ? 0 : i + 1;
            if (m != k) {
                double wj = nx[i] * ny[k] - ny[i] * nx[k];
                while (m != k) {
                    double wi = (nx[m] * ny[k] - ny[m] * nx[k]) / wj;
                    double wk = (nx[i] * ny[m] - ny[i] * nx[m]) / wj;
                    double value = wi * b[i] + wk * b[k] + ROUNDING * scale * (1 + wi + wk);
                    if (value < b[m]) {
                        b[m] = value;
                        changed++;
                    }
                    m = m + 1 == n ? 0 : m + 1;
                }
            }
            i = k;
        } while (i != j);
        return changed;
    }

    int relaxAround(double[] b, int seed, int[] before, int[] after, double scale) {
        for (int j = 0; j < angles; j++) {
            before[j] = (j + angles - 1) % angles;
            after[j] = (j + 1) % angles;
        }
        int opposite = seed + half;
        for (int turn = 0; turn < 3; turn++) if (!clear(b, turn == 1 ? opposite : seed, before, after, scale)) return -1;
        int changed = fill(b, before[seed], seed, scale) + fill(b, seed, after[seed], scale);
        return changed + fill(b, before[opposite], opposite, scale) + fill(b, opposite, after[opposite], scale);
    }

    private boolean clear(double[] b, int seed, int[] before, int[] after, double scale) {
        for (int side = 0; side < 2; side++) {
            while (true) {
                int j = side == 0 ? before[seed] : after[seed];
                int i = side == 0 ? before[j] : seed;
                int k = side == 0 ? seed : after[j];
                if (i == k) break;
                double wi = px[j] * pz[k] - pz[j] * px[k];
                double wk = px[i] * pz[j] - pz[i] * px[j];
                double wj = px[i] * pz[k] - pz[i] * px[k];
                double gap = wi * b[i] + wk * b[k] - wj * b[j];
                if (wj > 1e-9) {
                    if (gap > 0) break;
                    after[i] = k;
                    before[k] = i;
                } else {
                    if (gap < -HOLLOW * scale * (wi + wk - wj)) return false;
                    break;
                }
            }
        }
        return true;
    }

    private int fill(double[] b, int i, int k, double scale) {
        int m = (i + 1) % angles;
        if (m == k) return 0;
        double wj = px[i] * pz[k] - pz[i] * px[k];
        if (wj <= 1e-9) return 0;
        int changed = 0;
        for (; m != k; m = (m + 1) % angles) {
            double wi = (px[m] * pz[k] - pz[m] * px[k]) / wj;
            double wk = (px[i] * pz[m] - pz[i] * px[m]) / wj;
            double value = wi * b[i] + wk * b[k] + ROUNDING * scale * (1 + wi + wk);
            if (value < b[m]) {
                b[m] = value;
                changed++;
            }
        }
        return changed;
    }

    Lean lean(double keep) {
        Lean last = latest;
        if (last != null && last.keep == keep) return last;
        Lean found = known.get(keep);
        if (found == null) {
            found = new Lean(keep);
            if (known.size() < 4096) known.put(keep, found);
        }
        latest = found;
        return found;
    }

    final class Lean {
        final double keep;
        final int[] from = new int[count];
        final double[] share = new double[count];
        final double[] rest = new double[count];
        final double[] extra = new double[count];
        final double[] fall = new double[count];
        boolean outside;

        private Lean(double keep) {
            this.keep = keep;
            for (int k = 0; k < count; k++) {
                double lead = 1 + keep * leads[k];
                rest[k] = 1;
                if (lead > leads[count - 1]) {
                    from[k] = count - 1;
                    extra[k] = lead - leads[count - 1];
                    outside = true;
                } else if (lead < leads[0]) {
                    fall[k] = leads[0] - lead;
                    outside = true;
                } else {
                    int i = below(lead);
                    from[k] = i;
                    if (leads[i] == lead) continue;
                    share[k] = (lead - leads[i]) / (leads[i + 1] - leads[i]);
                    rest[k] = 1 - share[k];
                }
            }
        }
    }
}

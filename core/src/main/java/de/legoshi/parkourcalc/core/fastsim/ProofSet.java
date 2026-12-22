package de.legoshi.parkourcalc.core.fastsim;

class ProofSet {

    static final int X = 0;
    static final int Z = 1;

    static final int ANGLES = Integer.getInteger("pkc.proofset.angles", 32);
    static final double AIR_KEEP = 0.91F;
    static final double[] LEADS = leads(Integer.getInteger("pkc.proofset.back", 12), Integer.getInteger("pkc.proofset.air", 12));
    static final int COUNT = LEADS.length;

    static final int HALF = ANGLES / 2;
    static final int WIDTH = COUNT + 1;
    static final int SPEED = COUNT;
    static final int ZERO = indexOf(0.0);
    private static final int ONE = indexOf(1.0);
    static final double[] PX = new double[ANGLES];
    static final double[] PZ = new double[ANGLES];
    private static final int PLANE = 2 * COUNT + 2;
    private static final double[] PLANE_X = new double[PLANE];
    private static final double[] PLANE_Y = new double[PLANE];
    private static final int HALF_ROUNDS = Integer.getInteger("pkc.proofset.halves", 3);
    static final double WORTH = Double.parseDouble(System.getProperty("pkc.proofset.worth", "1e-7"));
    private static final double ROUNDING = 1e-15;
    private static final double HOLLOW = 1e-12;
    private static final double MEETING = 1e-10;

    static {
        double[] quarter = new double[ANGLES / 4 + 1];
        for (int i = 0; i < quarter.length; i++) quarter[i] = StrictMath.cos(2 * StrictMath.PI * i / ANGLES);
        quarter[0] = 1.0;
        quarter[ANGLES / 4] = 0.0;
        for (int i = 0; i < ANGLES; i++) {
            PX[i] = cosine(quarter, i);
            PZ[i] = cosine(quarter, i + 3 * ANGLES / 4);
        }
        PLANE_Y[0] = -1;
        PLANE_Y[COUNT + 1] = 1;
        for (int k = 0; k < COUNT; k++) {
            PLANE_X[1 + k] = 1;
            PLANE_Y[1 + k] = LEADS[k];
            PLANE_X[COUNT + 2 + k] = -1;
            PLANE_Y[COUNT + 2 + k] = -LEADS[k];
        }
    }

    private final double[] bound;
    private double[] pair;

    ProofSet(double[] bound) {
        this.bound = bound;
    }

    private static double cosine(double[] quarter, int index) {
        int i = index % ANGLES;
        int fourth = ANGLES / 4;
        if (i <= fourth) return quarter[i];
        if (i <= 2 * fourth) return -quarter[2 * fourth - i];
        if (i <= 3 * fourth) return -quarter[i - 2 * fourth];
        return quarter[ANGLES - i];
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

    private static int indexOf(double lead) {
        for (int k = 0; k < COUNT; k++) if (LEADS[k] == lead) return k;
        throw new IllegalStateException();
    }

    static ProofSet point(double x, double z, double vx, double vz) {
        return point(x, z, vx, vz, ProofPair.ON);
    }

    boolean isPaired() {
        return pair != null;
    }

    ProofSet paired() {
        ProofSet set = copy();
        if (set.pair == null) set.pair = ProofPair.product(set.bound);
        return set;
    }

    private static ProofSet point(double x, double z, double vx, double vz, boolean paired) {
        double[] h = new double[ANGLES * WIDTH];
        double pad = ROUNDING * (1 + Math.abs(x) + Math.abs(z) + 12 * (Math.abs(vx) + Math.abs(vz)));
        for (int p = 0; p < ANGLES; p++) {
            double place = PX[p] * x + PZ[p] * z;
            double speed = PX[p] * vx + PZ[p] * vz;
            int row = p * WIDTH;
            for (int k = 0; k < COUNT; k++) h[row + k] = place + LEADS[k] * speed + pad;
            h[row + SPEED] = speed + ROUNDING * Math.abs(speed);
        }
        ProofSet set = new ProofSet(h);
        if (paired) set.pair = ProofPair.product(h);
        return set;
    }

    static ProofSet hull(double[] places, double[] moves, double keep) {
        double[] h = new double[ANGLES * WIDTH];
        double size = 0;
        double quick = 0;
        for (int i = 0; i < places.length; i += 2) size = Math.max(size, Math.abs(places[i]) + Math.abs(places[i + 1]));
        for (int i = 0; i < moves.length; i += 2) quick = Math.max(quick, keep * (Math.abs(moves[i]) + Math.abs(moves[i + 1])));
        double pad = 4 * ROUNDING * (1 + size + 12 * quick);
        double[] speeds = new double[ANGLES];
        for (int p = 0; p < ANGLES; p++) speeds[p] = keep * furthest(moves, p) + 4 * ROUNDING * quick;
        for (int p = 0; p < ANGLES; p++) {
            double place = furthest(places, p) + pad;
            double back = speeds[(p + HALF) % ANGLES];
            int row = p * WIDTH;
            for (int k = 0; k < COUNT; k++) h[row + k] = place + (LEADS[k] >= 0 ? LEADS[k] * speeds[p] : -LEADS[k] * back);
            h[row + SPEED] = speeds[p];
        }
        return new ProofSet(h);
    }

    private static double furthest(double[] points, int p) {
        double most = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < points.length; i += 2) most = Math.max(most, PX[p] * points[i] + PZ[p] * points[i + 1]);
        return most;
    }

    ProofSet copy() {
        ProofSet set = new ProofSet(bound.clone());
        if (pair != null) set.pair = pair.clone();
        return set;
    }

    boolean empty() {
        double tolerance = HOLLOW * scale();
        for (int p = 0; p < HALF; p++) {
            int row = p * WIDTH;
            int back = (p + HALF) * WIDTH;
            for (int k = 0; k < WIDTH; k++) if (bound[row + k] + bound[back + k] < -tolerance) return true;
        }
        return false;
    }

    boolean contains(double x, double z, double vx, double vz, double tolerance) {
        for (int p = 0; p < ANGLES; p++) {
            double place = PX[p] * x + PZ[p] * z;
            double speed = PX[p] * vx + PZ[p] * vz;
            int row = p * WIDTH;
            for (int k = 0; k < COUNT; k++) {
                if (place + LEADS[k] * speed > bound[row + k] + tolerance * (1 + Math.abs(LEADS[k]))) return false;
            }
            if (speed > bound[row + SPEED] + tolerance) return false;
        }
        return pair == null || ProofPair.contains(pair, x, z, vx, vz, tolerance);
    }

    double support(double dx, double dz, double lead) {
        if (dx == 0 && dz == 0) return 0;
        if (dx == 0 || dz == 0) {
            double size = Math.abs(dx + dz);
            double value = size * at(dz == 0 ? dx > 0 ? 0 : HALF : dz > 0 ? ANGLES / 4 : 3 * ANGLES / 4, lead);
            return value + ROUNDING * size * scale();
        }
        int p = sector(dx, dz);
        int q = (p + 1) % ANGLES;
        double whole = PX[p] * PZ[q] - PZ[p] * PX[q];
        double first = Math.max(0, (dx * PZ[q] - dz * PX[q]) / whole);
        double second = Math.max(0, (PX[p] * dz - PZ[p] * dx) / whole);
        double sum = 0;
        if (first > 0) sum += first * at(p, lead);
        if (second > 0) sum += second * at(q, lead);
        return sum + ROUNDING * scale() * (first + second);
    }

    double supportSpeed(double dx, double dz) {
        if (dx == 0 && dz == 0) return 0;
        int p = sector(dx, dz);
        int q = (p + 1) % ANGLES;
        double whole = PX[p] * PZ[q] - PZ[p] * PX[q];
        double first = Math.max(0, (dx * PZ[q] - dz * PX[q]) / whole);
        double second = Math.max(0, (PX[p] * dz - PZ[p] * dx) / whole);
        double sum = first * bound[p * WIDTH + SPEED] + second * bound[q * WIDTH + SPEED];
        return sum + 4 * ROUNDING * Math.abs(sum);
    }

    static int sector(double dx, double dz) {
        int guess = (int) Math.floor(Math.atan2(dz, dx) / (2 * Math.PI) * ANGLES);
        int best = 0;
        double most = Double.NEGATIVE_INFINITY;
        for (int step = -1; step <= 1; step++) {
            int p = ((guess + step) % ANGLES + ANGLES) % ANGLES;
            int q = (p + 1) % ANGLES;
            double inside = Math.min(dx * PZ[q] - dz * PX[q], PX[p] * dz - PZ[p] * dx);
            if (inside > most) {
                most = inside;
                best = p;
            }
        }
        return best;
    }

    double at(int p, double lead) {
        int row = p * WIDTH;
        if (lead > LEADS[COUNT - 1]) return bound[row + COUNT - 1] + (lead - LEADS[COUNT - 1]) * bound[row + SPEED];
        if (lead < LEADS[0]) return bound[row] + (LEADS[0] - lead) * bound[((p + HALF) % ANGLES) * WIDTH + SPEED];
        int k = below(lead);
        if (LEADS[k] == lead) return bound[row + k];
        double t = (lead - LEADS[k]) / (LEADS[k + 1] - LEADS[k]);
        return (1 - t) * bound[row + k] + t * bound[row + k + 1];
    }

    static int below(double lead) {
        int k = COUNT - 1;
        while (LEADS[k] > lead) k--;
        return k;
    }

    boolean join(ProofSet other) {
        double[] mine = bound;
        double[] theirs = other.bound;
        boolean grew = false;
        for (int i = 0; i < mine.length; i++) {
            if (theirs[i] > mine[i]) {
                mine[i] = theirs[i];
                grew = true;
            }
        }
        if (pair != null && ProofPair.join(pair, other.pair == null ? ProofPair.product(theirs) : other.pair)) grew = true;
        return grew;
    }

    boolean meets(ProofSet other) {
        double tolerance = MEETING * scale();
        double[] theirs = other.bound;
        for (int p = 0; p < ANGLES; p++) {
            int row = p * WIDTH;
            int back = (p + HALF) % ANGLES * WIDTH;
            for (int k = 0; k < WIDTH; k++) if (bound[row + k] + theirs[back + k] < -tolerance) return false;
        }
        return true;
    }

    ProofSet meet(ProofSet other) {
        ProofSet set = copy();
        double tolerance = MEETING * scale();
        boolean less = false;
        for (int i = 0; i < bound.length; i++) {
            double value = other.bound[i] + tolerance;
            if (value >= set.bound[i]) continue;
            set.bound[i] = value;
            less = true;
        }
        if (!less) return set;
        if (set.empty() || !set.tighten((1 << HALF) - 1, (1L << WIDTH) - 1, 0)) return null;
        if (pair == null) return set;
        if (ProofPair.meetDiagonal(set.pair, set.bound) && !set.tighten((1 << HALF) - 1, 0, 0)) return null;
        ProofPair.takeDiagonal(set.pair, set.bound);
        return set;
    }

    ProofSet stopSlow(double limit) {
        return copy().stopSlowAxis(X, limit).stopSlowAxis(Z, limit);
    }

    private ProofSet stopSlowAxis(int axis, double limit) {
        int up = axis == X ? 0 : ANGLES / 4;
        double high = bound[up * WIDTH + SPEED];
        double low = -bound[(up + HALF) * WIDTH + SPEED];
        if (low >= limit || high <= -limit || low == 0 && high == 0) return this;
        ProofSet flat = fixSpeed(axis, Math.max(low, -limit), Math.min(high, limit), 0);
        if (low < -limit || high > limit) flat.join(this);
        return flat;
    }

    ProofSet clampSpeed(double limit) {
        return copy().clampAxis(X, limit).clampAxis(Z, limit);
    }

    private ProofSet clampAxis(int axis, double limit) {
        int up = axis == X ? 0 : ANGLES / 4;
        double high = bound[up * WIDTH + SPEED];
        double low = -bound[(up + HALF) * WIDTH + SPEED];
        if (low >= -limit && high <= limit) return this;
        ProofSet all = high >= -limit && low <= limit ? cut(axis, SPEED, -limit, limit) : null;
        if (high > limit) {
            ProofSet part = fixSpeed(axis, Math.max(low, limit), high, limit);
            if (all == null) all = part;
            else all.join(part);
        }
        if (low < -limit) {
            ProofSet part = fixSpeed(axis, low, Math.min(high, -limit), -limit);
            if (all == null) all = part;
            else all.join(part);
        }
        return all;
    }

    private ProofSet fixSpeed(int axis, double low, double high, double value) {
        double[] h = bound;
        double[] fixed = new double[h.length];
        double[] own = axis == X ? PX : PZ;
        double[] other = axis == X ? PZ : PX;
        int up = axis == X ? 0 : ANGLES / 4;
        int side = axis == X ? ANGLES / 4 : 0;
        double pad = 4 * ROUNDING * scale();
        double ahead = Double.POSITIVE_INFINITY;
        double behind = Double.POSITIVE_INFINITY;
        for (int k = 0; k < COUNT; k++) {
            double lead = LEADS[k];
            ahead = Math.min(ahead, h[up * WIDTH + k] + Math.max(-lead * low, -lead * high));
            behind = Math.min(behind, h[(up + HALF) * WIDTH + k] + Math.max(lead * low, lead * high));
        }
        for (int p = 0; p < ANGLES; p++) {
            int row = p * WIDTH;
            int sideRow = (other[p] >= 0 ? side : side + HALF) * WIDTH;
            int sideBack = (other[p] >= 0 ? side + HALF : side) * WIDTH;
            double ownPlace = Math.abs(own[p]) * (own[p] >= 0 ? ahead : behind);
            double sideShare = Math.abs(other[p]);
            for (int k = 0; k < COUNT; k++) {
                double turn = own[p] * LEADS[k];
                double moved = h[row + k] + Math.max(turn * (value - low), turn * (value - high));
                double apart = ownPlace + turn * value + sideShare * h[sideRow + k];
                double rest = h[row + ZERO] + turn * value + Math.abs(LEADS[k]) * sideShare * h[(LEADS[k] >= 0 ? sideRow : sideBack) + SPEED];
                fixed[row + k] = Math.min(moved, Math.min(apart, rest)) + pad;
            }
            double speed = own[p] * value + sideShare * h[sideRow + SPEED];
            fixed[row + SPEED] = speed + ROUNDING * (Math.abs(value) + Math.abs(speed));
        }
        ProofSet set = new ProofSet(fixed);
        if (pair != null) {
            set.pair = ProofPair.fixSpeed(pair, axis, low, high, value, pad);
            ProofPair.meetDiagonal(set.pair, fixed);
            ProofPair.takeDiagonal(set.pair, fixed);
        }
        return set;
    }

    ProofSet push(double radius) {
        double[] h = bound.clone();
        double pad = ROUNDING * radius;
        for (int p = 0, i = 0; p < ANGLES; p++) {
            for (int k = 0; k < COUNT; k++, i++) h[i] += radius * Math.abs(LEADS[k]) + 12 * pad;
            h[i++] += radius + pad;
        }
        ProofSet set = new ProofSet(h);
        if (pair != null) set.pair = ProofPair.push(pair, radius);
        return set;
    }

    ProofSet cutPlace(int axis, double low, double high) {
        return cut(axis, ZERO, low, high);
    }

    ProofSet cutNext(int axis, double low, double high) {
        return cut(axis, ONE, low, high);
    }

    ProofSet cutSpeed(int axis, double low, double high) {
        return cut(axis, SPEED, low, high);
    }

    private ProofSet cut(int axis, int column, double low, double high) {
        int up = axis == X ? 0 : ANGLES / 4;
        int over = up * WIDTH + column;
        int under = (up + HALF) * WIDTH + column;
        if (bound[over] <= high && bound[under] <= -low) return copy();
        double top = Math.min(high, bound[over]);
        double bottom = Math.min(-low, bound[under]);
        if (top + bottom < -HOLLOW * scale()) return null;
        ProofSet set = copy();
        set.bound[over] = top;
        set.bound[under] = bottom;
        if (!set.tighten(1 << up, 1L << column, up, true)) return null;
        if (pair == null) return set;
        double pad = 8 * ROUNDING * scale();
        if (high < bound[over]) set.pair = ProofPair.cut(set.pair, axis, column, true, high, pad);
        if (-low < bound[under]) set.pair = ProofPair.cut(set.pair, axis, column, false, -low, pad);
        if (ProofPair.meetDiagonal(set.pair, set.bound) && !set.tighten((1 << HALF) - 1, 0, up)) return null;
        ProofPair.takeDiagonal(set.pair, set.bound);
        return set;
    }

    private boolean tighten(int axes, long columns, int firstAxis) {
        return tighten(axes, columns, firstAxis, false);
    }

    private boolean tighten(int axes, long columns, int firstAxis, boolean single) {
        double[] h = bound;
        double scale = scale();
        int room = Math.max(PLANE, ANGLES);
        double[] b = new double[room];
        int[] before = new int[room];
        int[] after = new int[room];
        for (int round = 0; round < HALF_ROUNDS && (axes != 0 || columns != 0); round += 2) {
            for (int step = 0; step < HALF && axes != 0; step++) {
                int p = (firstAxis + step) % HALF;
                if ((axes & 1 << p) == 0) continue;
                axes &= ~(1 << p);
                int row = p * WIDTH;
                int back = (p + HALF) * WIDTH;
                b[0] = h[back + SPEED];
                System.arraycopy(h, row, b, 1, WIDTH);
                System.arraycopy(h, back, b, COUNT + 2, COUNT);
                int changed = relax(PLANE_X, PLANE_Y, b, PLANE, before, after, scale);
                if (changed < 0) return false;
                if (changed == 0) continue;
                for (int k = 0; k < WIDTH; k++) {
                    double gain = h[row + k] - b[1 + k];
                    h[row + k] = b[1 + k];
                    double backValue = k == SPEED ? b[0] : b[COUNT + 2 + k];
                    double backGain = h[back + k] - backValue;
                    h[back + k] = backValue;
                    if (gain > WORTH || backGain > WORTH) columns |= 1L << k;
                }
            }
            for (int k = 0; k < WIDTH && columns != 0 && round + 1 < HALF_ROUNDS; k++) {
                if ((columns & 1L << k) == 0) continue;
                columns &= ~(1L << k);
                for (int p = 0, i = k; p < ANGLES; p++, i += WIDTH) b[p] = h[i];
                int changed = single && round == 0
                    ? relaxAround(b, firstAxis, before, after, scale)
                    : relax(PX, PZ, b, ANGLES, before, after, scale);
                if (changed < 0) return false;
                if (changed == 0) continue;
                for (int p = 0, i = k; p < ANGLES; p++, i += WIDTH) {
                    if (h[i] - b[p] > WORTH) axes |= 1 << (p % HALF);
                    h[i] = b[p];
                }
            }
        }
        return true;
    }

    private static int relax(double[] nx, double[] ny, double[] b, int n, int[] before, int[] after, double scale) {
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

    private static int relaxAround(double[] b, int seed, int[] before, int[] after, double scale) {
        for (int j = 0; j < ANGLES; j++) {
            before[j] = (j + ANGLES - 1) % ANGLES;
            after[j] = (j + 1) % ANGLES;
        }
        int opposite = seed + HALF;
        for (int turn = 0; turn < 3; turn++) if (!clear(b, turn == 1 ? opposite : seed, before, after, scale)) return -1;
        int changed = fill(b, before[seed], seed, scale) + fill(b, seed, after[seed], scale);
        return changed + fill(b, before[opposite], opposite, scale) + fill(b, opposite, after[opposite], scale);
    }

    private static boolean clear(double[] b, int seed, int[] before, int[] after, double scale) {
        for (int side = 0; side < 2; side++) {
            while (true) {
                int j = side == 0 ? before[seed] : after[seed];
                int i = side == 0 ? before[j] : seed;
                int k = side == 0 ? seed : after[j];
                if (i == k) break;
                double wi = PX[j] * PZ[k] - PZ[j] * PX[k];
                double wk = PX[i] * PZ[j] - PZ[i] * PX[j];
                double wj = PX[i] * PZ[k] - PZ[i] * PX[k];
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

    private static int fill(double[] b, int i, int k, double scale) {
        int m = (i + 1) % ANGLES;
        if (m == k) return 0;
        double wj = PX[i] * PZ[k] - PZ[i] * PX[k];
        if (wj <= 1e-9) return 0;
        int changed = 0;
        for (; m != k; m = (m + 1) % ANGLES) {
            double wi = (PX[m] * PZ[k] - PZ[m] * PX[k]) / wj;
            double wk = (PX[i] * PZ[m] - PZ[i] * PX[m]) / wj;
            double value = wi * b[i] + wk * b[k] + ROUNDING * scale * (1 + wi + wk);
            if (value < b[m]) {
                b[m] = value;
                changed++;
            }
        }
        return changed;
    }

    private double scale() {
        int up = ANGLES / 4;
        int column = ZERO;
        double x = Math.max(Math.abs(bound[column]), Math.abs(bound[HALF * WIDTH + column]));
        double z = Math.max(Math.abs(bound[up * WIDTH + column]), Math.abs(bound[(up + HALF) * WIDTH + column]));
        double vx = Math.max(Math.abs(bound[SPEED]), Math.abs(bound[HALF * WIDTH + SPEED]));
        double vz = Math.max(Math.abs(bound[up * WIDTH + SPEED]), Math.abs(bound[(up + HALF) * WIDTH + SPEED]));
        return 1 + x + z + 12 * (vx + vz);
    }

    ProofSet advance(double stopX, double stopZ, double keepX, double keepZ) {
        boolean freeX = Double.isNaN(stopX);
        boolean freeZ = Double.isNaN(stopZ);
        if (!freeX && !freeZ) return point(stopX, stopZ, 0, 0, pair != null);
        if (freeX && freeZ) {
            ProofSet set = advanceBoth(keepX);
            if (keepX != keepZ) set.meetUneven(this, keepX, keepZ);
            if (pair != null) {
                set.pair = ProofPair.advance(pair, keepX, keepZ, 2 * ROUNDING * scale());
                ProofPair.meetDiagonal(set.pair, set.bound);
                ProofPair.takeDiagonal(set.pair, set.bound);
            }
            return set;
        }
        ProofSet set = freeX ? slide(X, stopZ, keepX) : slide(Z, stopX, keepZ);
        if (pair != null) set.pair = ProofPair.product(set.bound);
        return set;
    }

    private ProofSet advanceBoth(double keep) {
        double[] h = bound;
        double[] next = new double[h.length];
        double pad = 2 * ROUNDING * scale();
        for (int k = 0; k < COUNT; k++) {
            double lead = 1 + keep * LEADS[k];
            if (lead > LEADS[COUNT - 1]) {
                double extra = lead - LEADS[COUNT - 1];
                for (int row = 0; row < h.length; row += WIDTH) next[row + k] = h[row + COUNT - 1] + extra * h[row + SPEED] + pad;
                continue;
            }
            if (lead < LEADS[0]) {
                double extra = LEADS[0] - lead;
                for (int p = 0; p < ANGLES; p++) {
                    next[p * WIDTH + k] = h[p * WIDTH] + extra * h[(p + HALF) % ANGLES * WIDTH + SPEED] + pad;
                }
                continue;
            }
            int from = below(lead);
            double t = LEADS[from] == lead ? 0 : (lead - LEADS[from]) / (LEADS[from + 1] - LEADS[from]);
            if (t == 0) {
                for (int row = 0; row < h.length; row += WIDTH) next[row + k] = h[row + from] + pad;
            } else {
                for (int row = 0; row < h.length; row += WIDTH) {
                    next[row + k] = (1 - t) * h[row + from] + t * h[row + from + 1] + pad;
                }
            }
        }
        for (int row = 0; row < h.length; row += WIDTH) {
            double speed = keep * h[row + SPEED];
            next[row + SPEED] = speed + ROUNDING * Math.abs(speed);
        }
        return new ProofSet(next);
    }

    private void meetUneven(ProofSet from, double keepX, double keepZ) {
        ProofSet other = from.advanceBoth(keepZ);
        int up = ANGLES / 4;
        double[] h = from.bound;
        double difference = keepX - keepZ;
        double pad = 4 * ROUNDING * from.scale();
        for (int p = 0; p < ANGLES; p++) {
            int row = p * WIDTH;
            int rowX = PX[p] >= 0 ? 0 : HALF;
            int rowZ = PZ[p] >= 0 ? up : up + HALF;
            double shareX = Math.abs(PX[p]);
            double shareZ = Math.abs(PZ[p]);
            for (int k = 0; k < COUNT; k++) {
                double apart = shareX * from.at(rowX, 1 + keepX * LEADS[k]) + shareZ * from.at(rowZ, 1 + keepZ * LEADS[k]);
                double moveZ = -difference * LEADS[k] * PZ[p];
                double moveX = difference * LEADS[k] * PX[p];
                double viaX = bound[row + k] + Math.abs(moveZ) * h[(moveZ >= 0 ? up : up + HALF) * WIDTH + SPEED];
                double viaZ = other.bound[row + k] + Math.abs(moveX) * h[(moveX >= 0 ? 0 : HALF) * WIDTH + SPEED];
                bound[row + k] = Math.min(apart, Math.min(viaX, viaZ)) + pad;
            }
            double speedZ = -difference * PZ[p];
            double speedX = difference * PX[p];
            double apart = shareX * keepX * h[rowX * WIDTH + SPEED] + shareZ * keepZ * h[rowZ * WIDTH + SPEED];
            double viaX = bound[row + SPEED] + Math.abs(speedZ) * h[(speedZ >= 0 ? up : up + HALF) * WIDTH + SPEED];
            double viaZ = other.bound[row + SPEED] + Math.abs(speedX) * h[(speedX >= 0 ? 0 : HALF) * WIDTH + SPEED];
            bound[row + SPEED] = Math.min(apart, Math.min(viaX, viaZ)) + pad;
        }
    }

    private ProofSet slide(int axis, double stop, double keep) {
        int up = axis == X ? 0 : ANGLES / 4;
        double[] own = axis == X ? PX : PZ;
        double[] other = axis == X ? PZ : PX;
        double[] forward = new double[COUNT];
        double[] backward = new double[COUNT];
        for (int k = 0; k < COUNT; k++) {
            forward[k] = at(up, 1 + keep * LEADS[k]);
            backward[k] = at(up + HALF, 1 + keep * LEADS[k]);
        }
        double fast = keep * bound[up * WIDTH + SPEED];
        double slow = keep * bound[(up + HALF) * WIDTH + SPEED];
        double[] next = new double[bound.length];
        double pad = ROUNDING * (4 * scale() + 2 * Math.abs(stop));
        for (int p = 0; p < ANGLES; p++) {
            int row = p * WIDTH;
            double share = Math.abs(own[p]);
            double wall = other[p] * stop;
            double[] reach = own[p] >= 0 ? forward : backward;
            for (int k = 0; k < COUNT; k++) next[row + k] = share == 0 ? wall : wall + share * reach[k] + pad;
            double speed = share * (own[p] >= 0 ? fast : slow);
            next[row + SPEED] = speed + ROUNDING * Math.abs(speed);
        }
        return new ProofSet(next);
    }
}

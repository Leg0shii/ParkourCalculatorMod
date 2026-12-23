package de.legoshi.parkourcalc.core.fastsim;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

final class ExactHeights {

    static final double PAD = 1.0e-10;
    private static final double STILL = 0.005D;
    private static final double SOFT = -0.1D;
    private static final double[] NONE = {};
    private static final double[] ONCE = {0.0};
    private static final double[] SLICES = slices();
    private static final double[] LIFTS = {0.0D, ExactWater.SWIM};
    private static final double[] GAINS = {0.800000011920929D, 0.5D};
    private static final double RISE = 0.6000000238418579D - 0.02D;
    private static final double THIN = 1.0e-8;
    private static final double SLIVER = 1.0e-11;
    private static final double TOUCH = 1.0e-12;
    private static final double NEAR = 5.0e-9;
    private static final double FAR = 8.0;
    private static final double STRETCH = 100.0;
    private static final int LISTED = 24;
    private static final double SLICE = 0.02D;
    private static final int CORNERS = Integer.getInteger("pkc.heights.corners", 8);

    private final double[] y;
    private final double[] v;
    private final double[] speeds;

    private ExactHeights(double[] y, double[] v, double[] speeds) {
        this.y = y;
        this.v = v;
        this.speeds = speeds;
    }

    static final class Piece {
        final ExactHeights shape;
        final double y;
        final double v;
        final boolean soft;

        Piece(ExactHeights shape, double y, double v) {
            this(shape, y, v, false);
        }

        private Piece(ExactHeights shape, double y, double v, boolean soft) {
            this.shape = shape;
            this.y = y;
            this.v = v;
            this.soft = soft;
        }

        double[] turns() {
            return soft ? new double[] {v - shape.slowest(), v - shape.fastest()} : ONCE;
        }

        private Piece softened() {
            return new Piece(shape, y, v, true);
        }

        private Piece(ExactHeights shape) {
            this(shape, middle(shape.y), middle(shape.v));
        }

        private Piece within(ExactHeights part) {
            return new Piece(part, middle(part.y) + y - middle(shape.y), middle(part.v) + v - middle(shape.v), soft);
        }

        private static double middle(double[] a) {
            double low = a[0];
            double high = a[0];
            double sum = 0.0;
            for (double value : a) {
                low = Math.min(low, value);
                high = Math.max(high, value);
                sum += value;
            }
            return low == high ? low : sum / a.length;
        }
    }

    static ExactHeights point(double y, double v) {
        return new ExactHeights(new double[] {y}, new double[] {v}, new double[] {v});
    }

    static ExactHeights span(double low, double high, double v) {
        return low == high ? point(low, v) : new ExactHeights(new double[] {low, high}, new double[] {v, v}, new double[] {v});
    }

    static ExactHeights box(double low, double high, double slow, double fast) {
        return hull(new double[] {low, high, high, low}, new double[] {slow, slow, fast, fast}, 4, null);
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(y.length);
        for (double value : y) out.writeDouble(value);
        for (double value : v) out.writeDouble(value);
        out.writeInt(speeds == null ? -1 : speeds.length);
        if (speeds != null) for (double value : speeds) out.writeDouble(value);
    }

    static ExactHeights read(DataInputStream in) throws IOException {
        int corners = in.readInt();
        double[] ys = numbers(in, corners);
        double[] vs = numbers(in, corners);
        int count = in.readInt();
        return new ExactHeights(ys, vs, count < 0 ? null : numbers(in, count));
    }

    private static double[] numbers(DataInputStream in, int count) throws IOException {
        double[] out = new double[count];
        for (int i = 0; i < count; i++) out[i] = in.readDouble();
        return out;
    }

    boolean exact() {
        return y.length == 1;
    }

    double most(double byY, double byV) {
        double most = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < y.length; i++) most = Math.max(most, byY * y[i] + byV * v[i]);
        return y.length == 1 ? most : most + PAD;
    }

    double low() {
        return -most(-1.0, 0.0);
    }

    double high() {
        return most(1.0, 0.0);
    }

    boolean near(ExactHeights other, double wide, double speeds) {
        return close(high() - low(), other.high() - other.low(), Math.max(high(), other.high()) - Math.min(low(), other.low()), wide)
                && close(fastest() - slowest(), other.fastest() - other.slowest(), Math.max(fastest(), other.fastest()) - Math.min(slowest(), other.slowest()), speeds);
    }

    private static boolean close(double own, double other, double all, double limit) {
        return all <= Math.max(2.0 * limit, 1.2 * Math.max(own, other));
    }

    static boolean wet(double keepV) {
        return keepV == GAINS[0] || keepV == GAINS[1];
    }

    int order(ExactHeights other) {
        int by = Integer.compare(y.length, other.y.length);
        for (int i = 0; by == 0 && i < y.length; i++) {
            by = Double.compare(y[i], other.y[i]);
            if (by == 0) by = Double.compare(v[i], other.v[i]);
        }
        return by;
    }

    double slowest() {
        return -most(0.0, -1.0);
    }

    double fastest() {
        return most(0.0, 1.0);
    }

    boolean holds(double atY, double atV, double tolerance) {
        int n = y.length;
        if (atY < low() - tolerance || atY > high() + tolerance || atV < slowest() - tolerance || atV > fastest() + tolerance) return false;
        for (int i = 0; i < n && n > 1; i++) {
            int j = (i + 1) % n;
            double ey = y[j] - y[i];
            double ev = v[j] - v[i];
            double size = Math.hypot(ey, ev);
            if (size > 0.0 && ey * (atV - v[i]) - ev * (atY - y[i]) < -tolerance * size) return false;
        }
        return true;
    }

    boolean holds(ExactHeights other) {
        if (speeds != null) {
            if (other.speeds == null) return false;
            for (double speed : other.speeds) if (Arrays.binarySearch(speeds, speed) < 0) return false;
        }
        for (int i = 0; i < other.y.length; i++) if (!holds(other.y[i], other.v[i], 0.0)) return false;
        return true;
    }

    ExactHeights join(ExactHeights other) {
        int n = y.length;
        double[] ys = Arrays.copyOf(y, n + other.y.length);
        double[] vs = Arrays.copyOf(v, n + other.v.length);
        System.arraycopy(other.y, 0, ys, n, other.y.length);
        System.arraycopy(other.v, 0, vs, n, other.v.length);
        return hull(ys, vs, n + other.y.length, union(speeds, other.speeds)).simple();
    }

    ExactHeights cut(double byY, double byV, double limit) {
        int n = y.length;
        double[] ys = new double[2 * n + 2];
        double[] vs = new double[2 * n + 2];
        int m = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double a = byY * y[i] + byV * v[i] - limit;
            double b = byY * y[j] + byV * v[j] - limit;
            if (a <= TOUCH) {
                ys[m] = y[i];
                vs[m++] = v[i];
            }
            if (a < 0.0 && b > TOUCH || a > TOUCH && b < 0.0) {
                double part = a / (a - b);
                ys[m] = y[i] + part * (y[j] - y[i]);
                vs[m++] = v[i] == v[j] ? v[i] : v[i] + part * (v[j] - v[i]);
            }
        }
        return m == 0 ? null : hull(ys, vs, m, speeds).kept();
    }

    ExactHeights step(boolean fixed, double byY, double byV, double plusY, double keepV, double plusV, double[] next) {
        int n = y.length;
        double[] ys = new double[n];
        double[] vs = new double[n];
        for (int i = 0; i < n; i++) {
            ys[i] = fixed ? plusY : byY * y[i] + byV * v[i] + plusY;
            vs[i] = keepV == 0.0 ? plusV : keepV * v[i] + plusV;
        }
        return hull(ys, vs, n, next);
    }

    private static ExactHeights hull(double[] ys, double[] vs, int n, double[] speeds) {
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            int k = i;
            for (; k > 0 && (ys[order[k - 1]] > ys[i] || ys[order[k - 1]] == ys[i] && vs[order[k - 1]] > vs[i]); k--) order[k] = order[k - 1];
            order[k] = i;
        }
        int[] kept = new int[2 * n + 1];
        int m = 0;
        for (int pass = 0; pass < 2; pass++) {
            int base = m;
            for (int k = 0; k < n; k++) {
                int p = order[pass == 0 ? k : n - 1 - k];
                if (m > 0 && ys[kept[m - 1]] == ys[p] && vs[kept[m - 1]] == vs[p]) continue;
                int least = pass == 0 ? base + 2 : base + 1;
                while (m >= least && cross(ys, vs, kept[m - 2], kept[m - 1], p) <= 0.0) m--;
                kept[m++] = p;
            }
        }
        if (m > 1 && ys[kept[m - 1]] == ys[kept[0]] && vs[kept[m - 1]] == vs[kept[0]]) m--;
        double[] outY = new double[m];
        double[] outV = new double[m];
        for (int i = 0; i < m; i++) {
            outY[i] = ys[kept[i]];
            outV[i] = vs[kept[i]];
        }
        return new ExactHeights(outY, outV, speeds);
    }

    private static double cross(double[] ys, double[] vs, int a, int b, int c) {
        return (ys[b] - ys[a]) * (vs[c] - vs[a]) - (vs[b] - vs[a]) * (ys[c] - ys[a]);
    }

    private ExactHeights simple() {
        double[] ys = y;
        double[] vs = v;
        while (ys.length > CORNERS) {
            int n = ys.length;
            int best = -1;
            double least = Double.POSITIVE_INFINITY;
            double atY = 0.0;
            double atV = 0.0;
            for (int b = 0; b < n; b++) {
                int a = (b + n - 1) % n;
                int c = (b + 1) % n;
                int d = (b + 2) % n;
                double ay = ys[b] - ys[a];
                double av = vs[b] - vs[a];
                double cy = ys[d] - ys[c];
                double cv = vs[d] - vs[c];
                double by = ys[c] - ys[b];
                double bv = vs[c] - vs[b];
                double turn = ay * cv - av * cy;
                if (turn <= 0.0) continue;
                double far = (by * cv - bv * cy) / turn;
                double qy = far * ay;
                double qv = far * av;
                if (!(Math.abs(qy) + Math.abs(qv) < FAR) || far > STRETCH) continue;
                if (Math.abs(qy - by) + Math.abs(qv - bv) > STRETCH * (Math.abs(cy) + Math.abs(cv))) continue;
                double more = Math.abs(by * qv - bv * qy);
                if (more >= least) continue;
                least = more;
                best = b;
                atY = ys[b] + qy;
                atV = vs[b] + qv;
            }
            if (best < 0) break;
            double[] nextY = new double[n - 1];
            double[] nextV = new double[n - 1];
            int m = 0;
            for (int i = 0; i < n; i++) {
                if (i == (best + 1) % n) continue;
                nextY[m] = i == best ? atY : ys[i];
                nextV[m++] = i == best ? atV : vs[i];
            }
            ys = nextY;
            vs = nextV;
        }
        return ys == y ? this : new ExactHeights(ys, vs, speeds);
    }

    private static List<Piece> split(Piece from, double byY, double byV, double[] sorted) {
        List<Piece> out = new ArrayList<Piece>(2);
        ExactHeights rest = from.shape;
        double low = -rest.bare(-byY, -byV);
        double high = rest.bare(byY, byV);
        boolean above = false;
        if (low < high) {
            for (double at : sorted) {
                if (at < low - ProofHeights.SAME) continue;
                if (at > high + ProofHeights.SAME) break;
                double line = Math.max(low, Math.min(high, at));
                ExactHeights part = rest.cut(byY, byV, line);
                if (part != null) out.add(side(from.within(part), byY, byV, above, true));
                rest = rest.cut(-byY, -byV, -line);
                above = true;
                if (rest == null) break;
            }
        }
        if (!above) out.add(from);
        else if (rest != null) out.add(side(from.within(rest), byY, byV, true, false));
        return out;
    }

    private static Piece side(Piece own, double byY, double byV, boolean above, boolean under) {
        ExactHeights shape = own.shape;
        double low = -shape.bare(-byY, -byV);
        double high = shape.bare(byY, byV);
        if (above && under && high - low < THIN) return own;
        double at = byY * own.y + byV * own.v;
        double inside = at;
        if (above) inside = Math.max(inside, low + NEAR);
        if (under) inside = Math.min(inside, high - NEAR);
        if (inside == at) return own;
        double room = inside - at;
        return byY != 0.0 ? new Piece(shape, own.y + room / byY, own.v) : new Piece(shape, own.y, own.v + room / byV);
    }

    private static double[] union(double[] a, double[] b) {
        if (a == null || b == null) return null;
        if (a == b || b.length == 0) return a;
        double[] out = new double[a.length + b.length];
        int n = 0;
        int i = 0;
        int k = 0;
        while (i < a.length && k < b.length) {
            int order = Double.compare(a[i], b[k]);
            out[n++] = order <= 0 ? a[i] : b[k];
            if (order <= 0) i++;
            if (order >= 0) k++;
        }
        while (i < a.length) out[n++] = a[i++];
        while (k < b.length) out[n++] = b[k++];
        return n == a.length ? a : n == b.length ? b : Arrays.copyOf(out, n);
    }

    private ExactHeights kept() {
        if (speeds == null || speeds.length == 1) return this;
        double slow = slowest();
        double fast = fastest();
        double[] out = new double[speeds.length];
        int n = 0;
        for (double speed : speeds) if (speed >= slow - PAD && speed <= fast + PAD) out[n++] = speed;
        if (n == 0) return null;
        return n == speeds.length ? this : new ExactHeights(y, v, Arrays.copyOf(out, n));
    }

    double[] speeds() {
        return speeds;
    }

    double[] at(double speed) {
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        int n = y.length;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double a = v[i] - speed;
            double b = v[j] - speed;
            if (Math.abs(a) <= PAD) {
                low = Math.min(low, y[i]);
                high = Math.max(high, y[i]);
            }
            if (a < 0.0 && b > 0.0 || a > 0.0 && b < 0.0) {
                double cut = y[i] + a / (a - b) * (y[j] - y[i]);
                low = Math.min(low, cut);
                high = Math.max(high, cut);
            }
        }
        if (low > high) return null;
        return y.length == 1 ? new double[] {low, high} : new double[] {low - PAD, high + PAD};
    }

    private double bare(double byY, double byV) {
        double most = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < y.length; i++) most = Math.max(most, byY * y[i] + byV * v[i]);
        return most;
    }

    double width(double byY, double byV) {
        return bare(byY, byV) + bare(-byY, -byV);
    }

    static final int DRY = 1;
    static final int LIFTED = 2;

    interface Pulls {
        double[] at(double feet);

        boolean dry(double feet);
    }

    private ExactHeights lifted() {
        boolean still = slowest() < STILL && fastest() > -STILL;
        double down = still ? STILL : 0.0;
        double up = ExactWater.SWIM + down;
        int n = y.length;
        double[] ys = Arrays.copyOf(y, 2 * n);
        double[] vs = new double[2 * n];
        System.arraycopy(y, 0, ys, n, n);
        for (int i = 0; i < n; i++) {
            vs[i] = v[i] - down;
            vs[n + i] = v[i] + up;
        }
        return hull(ys, vs, 2 * n, null);
    }

    static final class Turn {
        final int mode;
        final ProofHeights heights;
        final List<Piece> pieces;

        Turn(int mode, ProofHeights heights, List<Piece> pieces) {
            this.mode = mode;
            this.heights = heights;
            this.pieces = pieces;
        }
    }

    List<Turn> turns(ProofRules rules, FastWorld world, ProofNode n, ProofTiles.Tile tile, boolean lift) {
        ProofHeights heights = new ProofHeights(world, n.set, low(), high(), slowest(), fastest(), n.ground, rules.effects);
        Pulls pulls = pulls(n.crouched() ? ExactBlocksGame.LOW : ExactWater.TALL, rules.water, world, n.set, tile);
        List<Turn> out = new ArrayList<Turn>(2);
        if (!lift || pulls == null || !heights.liquid() || heights.web() || !straight(heights, pulls)) {
            out.add(new Turn(0, heights, pieces(heights, pulls)));
            return out;
        }
        ExactHeights lifted = lifted();
        ProofHeights more = new ProofHeights(world, n.set, low(), high(), lifted.slowest(), lifted.fastest(), n.ground, rules.effects);
        out.add(new Turn(DRY, heights, pieces(heights, pulls, DRY)));
        out.add(new Turn(LIFTED, more, lifted.pieces(more, pulls, LIFTED)));
        return out;
    }

    private boolean straight(ProofHeights heights, Pulls pulls) {
        for (Piece band : bands(heights)) {
            for (Piece part : split(band, 1.0, 0.0, heights.cuts(band.shape.low(), band.shape.high(), band.v))) {
                for (double pull : pulls.at(part.y)) if (pull != 0.0) return false;
            }
        }
        return true;
    }

    static Pulls pulls(final double body, final ExactWater water, final FastWorld world, final ProofSet set, final ProofTiles.Tile tile) {
        if (water == null) return null;
        final double[] low = {Math.max(tile.x0, -set.support(-1, 0, 0)), Math.max(tile.z0, -set.support(0, -1, 0))};
        final double[] high = {Math.min(tile.x1, set.support(1, 0, 0)), Math.min(tile.z1, set.support(0, 1, 0))};
        for (int axis = 0; axis < 2; axis++) if (low[axis] > high[axis]) low[axis] = high[axis] = (low[axis] + high[axis]) / 2.0;
        final double[] linesX = lines(low[0], high[0]);
        final double[] linesZ = lines(low[1], high[1]);
        return new Pulls() {
            private double last = Double.NaN;
            private double[] found = NONE;
            private boolean dry;

            @Override
            public double[] at(double feet) {
                if (feet != last) {
                    found = look(feet);
                    last = feet;
                }
                return found;
            }

            @Override
            public boolean dry(double feet) {
                at(feet);
                return dry;
            }

            private double[] look(double feet) {
                double[] out = NONE;
                dry = false;
                for (int i = 0; i + 1 < linesX.length; i++) {
                    for (int j = 0; j + 1 < linesZ.length; j++) {
                        for (ExactWater.Medium medium : water.media(world, new double[] {linesX[i], linesX[i + 1]}, new double[] {linesZ[j], linesZ[j + 1]}, low, high, feet, body)) {
                            dry |= !medium.wet();
                            if (medium.wet()) out = union(out, new double[] {medium.flow[1]});
                        }
                    }
                }
                return out;
            }
        };
    }

    private static double[] lines(double low, double high) {
        TreeSet<Double> found = new TreeSet<Double>();
        for (double n = Math.floor(low) - 1.0; n <= high + 2.0; n++) {
            found.add(n - ProofRuleLines.HALF);
            found.add(n + ProofRuleLines.HALF);
            found.add(n - ProofRuleLines.HALF + ExactWater.LAVA_INSET);
            found.add(n + ProofRuleLines.HALF - ExactWater.LAVA_INSET);
        }
        double from = found.floor(low - 1.0e-6);
        double to = found.ceiling(high + 1.0e-6);
        double[] out = new double[found.subSet(from, true, to, true).size()];
        int n = 0;
        for (double v : found.subSet(from, true, to, true)) out[n++] = v;
        return out;
    }

    private List<Piece> pieces(ProofHeights heights, Pulls pulls, int mode) {
        List<Piece> out = new ArrayList<Piece>();
        for (Piece band : bands(heights)) {
            for (Piece part : split(band, 1.0, 0.0, heights.cuts(band.shape.low(), band.shape.high(), band.v))) {
                if (mode == DRY && !pulls.dry(part.y) || mode == LIFTED && pulls.at(part.y).length == 0) continue;
                List<Piece> open = new ArrayList<Piece>(2);
                open.add(part);
                if (mode == DRY) {
                    out.addAll(split(open, heights, 0.0));
                    continue;
                }
                open = moved(open, heights, 1.0, 0.0, ProofHeights.SWIM);
                if (heights.walled()) open = moved(open, heights, 0.0, RISE, ProofHeights.HOP);
                if (heights.walled() && heights.slime()) for (double gain : GAINS) open = moved(open, heights, -gain, RISE, ProofHeights.HOP);
                if (heights.walled() && heights.water()) open = moved(open, heights, GAINS[0], RISE, ProofHeights.HOP);
                if (heights.walled() && heights.lava()) open = moved(open, heights, GAINS[1], RISE, ProofHeights.HOP);
                out.addAll(open);
            }
        }
        return out;
    }

    private static List<Piece> moved(List<Piece> open, ProofHeights heights, double gain, double shift, int reads) {
        List<Piece> out = new ArrayList<Piece>(open.size() + 1);
        for (Piece part : open) out.addAll(split(part, heights, gain, shift, reads));
        return out;
    }

    List<Piece> pieces(ProofHeights heights, Pulls pulls) {
        List<Piece> out = new ArrayList<Piece>();
        for (Piece band : bands(heights)) {
            for (Piece part : split(band, 1.0, 0.0, heights.cuts(band.shape.low(), band.shape.high(), band.v))) {
                List<Piece> open = new ArrayList<Piece>(2);
                open.add(part);
                if (heights.walled() && (heights.web() || heights.liquid())) open = split(open, heights, 0.0, RISE, 0.0, 0.0, ProofHeights.HOP);
                if (heights.liquid() && pulls != null) for (double pull : pulls.at(part.y)) open = swims(open, heights, pull);
                if (heights.web()) open = split(open, heights, ExactBlocks.WEB_FALL, 0.0, 0.0, 0.0, ProofHeights.STAY);
                out.addAll(split(open, heights, 0.0));
            }
        }
        return out;
    }

    private static List<Piece> swims(List<Piece> open, ProofHeights heights, double pull) {
        if (pull != 0.0) {
            List<Piece> bent = new ArrayList<Piece>(open.size());
            for (Piece part : open) bent.addAll(split(part, 0.0, 1.0, new double[] {-heights.still() - pull, heights.still() - pull}));
            open = bent;
        }
        for (double lift : LIFTS) {
            open = split(open, heights, 1.0, 0.0, pull, lift, ProofHeights.SWIM);
            if (heights.web()) open = split(open, heights, ExactBlocks.WEB_FALL, 0.0, pull, lift, ProofHeights.STAY);
            if (!heights.walled()) continue;
            if (heights.slime()) for (double gain : GAINS) open = split(open, heights, -gain, RISE, pull, lift, ProofHeights.HOP);
            if (heights.water()) open = split(open, heights, GAINS[0], RISE, pull, lift, ProofHeights.HOP);
            if (heights.lava()) open = split(open, heights, GAINS[1], RISE, pull, lift, ProofHeights.HOP);
        }
        return open;
    }

    private static List<Piece> split(List<Piece> open, ProofHeights heights, double gain, double rise, double pull, double lift, int reads) {
        List<Piece> out = new ArrayList<Piece>(open.size() + 1);
        for (Piece part : open) {
            boolean still = Math.abs(part.v + pull) < heights.still();
            out.addAll(split(part, heights, still ? 0.0 : gain, gain * (still ? lift : pull + lift) + rise, reads));
        }
        return out;
    }

    private static List<Piece> split(List<Piece> open, ProofHeights heights, double shift) {
        List<Piece> out = new ArrayList<Piece>(open.size() + 1);
        for (Piece part : open) {
            if (Math.abs(part.v) < heights.still()) out.add(part);
            else out.addAll(split(part, heights, 1.0, shift, ProofHeights.STAY));
        }
        return out;
    }

    private static List<Piece> split(Piece part, ProofHeights heights, double byV, double shift, int reads) {
        double[] cuts = heights.cuts(shift - part.shape.most(-1.0, -byV), shift + part.shape.most(1.0, byV), reads);
        for (int i = 0; i < cuts.length; i++) cuts[i] -= shift;
        return split(part, 1.0, byV, cuts);
    }

    private static double[] slices() {
        double[] out = new double[(int) Math.round(-SOFT / SLICE) - 1];
        for (int i = 0; i < out.length; i++) out[i] = SOFT + (i + 1) * SLICE;
        return out;
    }

    private List<Piece> bands(ProofHeights heights) {
        double[] bends = heights.bends();
        List<Piece> bands = split(new Piece(this), 0.0, 1.0, bends);
        if (!heights.slime()) return bands;
        List<Piece> out = new ArrayList<Piece>();
        for (Piece band : bands) {
            double[] all = band.shape.speeds;
            if (band.v < SOFT || band.v > -heights.still() || band.shape.width(0.0, 1.0) == 0.0) {
                out.add(band);
                continue;
            }
            if (all == null || all.length > LISTED) {
                for (Piece slice : split(band, 0.0, 1.0, SLICES)) out.add(slice.softened());
                continue;
            }
            for (double speed : all) {
                double[] range = band.shape.at(speed);
                if (range != null) out.add(new Piece(span(range[0], range[1], speed)));
            }
        }
        return out;
    }

    static boolean thin(Piece piece) {
        return piece.y != piece.shape.y[0] && piece.shape.width(1.0, 0.0) < SLIVER;
    }

    static ExactHeights after(Piece from, double outY, double outV, boolean level, boolean ground, double byV, double keepV) {
        if (from.shape.exact() && from.y == from.shape.y[0] && from.v == from.shape.v[0]) return point(outY, outV);
        double plus = level ? outY : outY - from.y - byV * from.v;
        double drop = outV - keepV * from.v;
        double[] next = {outV};
        if (keepV != 0.0) {
            next = nexts(from.shape.speeds, keepV, drop);
        }
        if (from.shape.width(0.0, 1.0) == 0.0 && from.v == from.shape.v[0]) {
            keepV = 0.0;
            drop = outV;
            next = new double[] {outV};
        }
        ExactHeights own = from.shape.step(level, 1.0, byV, plus, keepV, drop, next);
        if (!level || ground || from.shape.width(1.0, 0.0) >= THIN) return own;
        return own.join(from.shape.step(false, 1.0, byV, outY - from.y - byV * from.v, keepV, drop, next));
    }

    private static double[] nexts(double[] speeds, double keepV, double drop) {
        if (speeds == null || speeds.length > LISTED) return null;
        double[] out = new double[speeds.length];
        for (int i = 0; i < out.length; i++) out[i] = keepV * speeds[i] + drop;
        Arrays.sort(out);
        return out;
    }

    @Override
    public String toString() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < y.length; i++) out.append(String.format(Locale.ROOT, "(%.13f %+.13f)", y[i], v[i]));
        return out.toString();
    }
}

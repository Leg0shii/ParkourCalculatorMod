package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.List;

class ProofSet {

    static final int X = 0;
    static final int Z = 1;

    private static final boolean LOCAL = !"false".equals(System.getProperty("pkc.proofset.local"));
    private static final int HALF_ROUNDS = Integer.getInteger("pkc.proofset.halves", 3);
    private static final double WORTH = ExactSetShape.WORTH;
    private static final double ROUNDING = ExactSetShape.ROUNDING;
    private static final double HOLLOW = ExactSetShape.HOLLOW;
    private static final double ASLANT = 1.0e-9;
    static final double INWARD = Double.parseDouble(System.getProperty("pkc.press.inward", "0"));
    private static final double TINY = 1e-15;
    private static final boolean EXACT = Boolean.getBoolean("pkc.proofset.exact");
    private static final double MEETING = 1e-10;
    private static final boolean EACH_MEET = Boolean.getBoolean("pkc.proofset.eachMeet");

    static final int ANGLES = ExactSetShape.USUAL.angles;
    static final int HALF = ExactSetShape.USUAL.half;
    static final int COUNT = ExactSetShape.USUAL.count;
    static final int WIDTH = ExactSetShape.USUAL.width;
    static final int SPEED = ExactSetShape.USUAL.speed;
    static final int ZERO = ExactSetShape.USUAL.zero;
    static final double[] LEADS = ExactSetShape.USUAL.leads;
    static final double[] PX = ExactSetShape.USUAL.px;
    static final double[] PZ = ExactSetShape.USUAL.pz;

    final ExactSetShape shape;
    private double[] bound;
    private boolean shared;
    private double[] pair;

    ProofSet(ExactSetShape shape, double[] bound) {
        this.shape = shape;
        this.bound = bound;
    }

    ProofSet(double[] bound) {
        this(ExactSetShape.USUAL, bound);
    }

    static ProofSet point(double x, double z, double vx, double vz) {
        return point(ExactSetShape.USUAL, x, z, vx, vz, ProofPair.ON);
    }

    static int below(double lead) {
        return ExactSetShape.USUAL.below(lead);
    }

    ProofSet in(ExactSetShape other) {
        if (shape == other && bound != null) return this;
        double[] h = new double[other.angles * other.width];
        boolean alike = bound != null && Arrays.equals(shape.leads, other.leads);
        for (int p = 0; p < other.angles; p++) {
            int row = p * other.width;
            if (alike && turned(other, p, h, row)) continue;
            for (int k = 0; k < other.count; k++) h[row + k] = support(other.px[p], other.pz[p], other.leads[k]);
            h[row + other.speed] = supportSpeed(other.px[p], other.pz[p]);
        }
        ProofSet set = new ProofSet(other, h);
        if (pair != null) set.pair = other.pairs().product(h);
        return set;
    }

    private boolean turned(ExactSetShape other, int p, double[] h, int row) {
        int width = shape.width;
        if (shape.angles >= other.angles) {
            System.arraycopy(bound, p * (shape.angles / other.angles) * width, h, row, width);
            return true;
        }
        int step = other.angles / shape.angles;
        int from = p / step * width;
        if (p % step == 0) {
            System.arraycopy(bound, from, h, row, width);
            return true;
        }
        if (step != 2) return false;
        int to = (p / step + 1) % shape.angles * width;
        double share = 0.5 / other.pz[other.angles / 4 - 1];
        for (int k = 0; k < width; k++) {
            double a = bound[from + k];
            double b = bound[to + k];
            h[row + k] = share * (a + b) + 4 * ROUNDING * (Math.abs(a) + Math.abs(b));
        }
        return true;
    }

    boolean isPaired() {
        return pair != null;
    }

    ProofSet paired() {
        ProofSet set = copy();
        if (set.pair == null) set.pair = shape.pairs().product(set.bound);
        return set;
    }

    static ProofSet point(ExactSetShape shape, double x, double z, double vx, double vz, boolean paired) {
        double[] h = new double[shape.angles * shape.width];
        double pad = ROUNDING * (1 + Math.abs(x) + Math.abs(z) + 12 * (Math.abs(vx) + Math.abs(vz)));
        for (int p = 0; p < shape.angles; p++) {
            double place = shape.px[p] * x + shape.pz[p] * z;
            double speed = shape.px[p] * vx + shape.pz[p] * vz;
            int row = p * shape.width;
            for (int k = 0; k < shape.count; k++) h[row + k] = place + shape.leads[k] * speed + pad;
            h[row + shape.speed] = speed + ROUNDING * Math.abs(speed);
        }
        ProofSet set = new ProofSet(shape, h);
        if (paired) set.pair = shape.pairs().product(h);
        return set;
    }

    static ProofSet hull(double[] places, double[] moves, double keep) {
        return hull(ExactSetShape.USUAL, places, moves, keep);
    }

    static ProofSet hull(ExactSetShape shape, double[] places, double[] moves, double keep) {
        double[] h = new double[shape.angles * shape.width];
        double size = 0;
        double quick = 0;
        for (int i = 0; i < places.length; i += 2) size = Math.max(size, Math.abs(places[i]) + Math.abs(places[i + 1]));
        for (int i = 0; i < moves.length; i += 2) quick = Math.max(quick, keep * (Math.abs(moves[i]) + Math.abs(moves[i + 1])));
        double pad = 4 * ROUNDING * (1 + size + 12 * quick);
        double[] speeds = new double[shape.angles];
        for (int p = 0; p < shape.angles; p++) speeds[p] = keep * furthest(shape, moves, p) + 4 * ROUNDING * quick;
        for (int p = 0; p < shape.angles; p++) {
            double place = furthest(shape, places, p) + pad;
            double back = speeds[(p + shape.half) % shape.angles];
            int row = p * shape.width;
            for (int k = 0; k < shape.count; k++) h[row + k] = place + (shape.leads[k] >= 0 ? shape.leads[k] * speeds[p] : -shape.leads[k] * back);
            h[row + shape.speed] = speeds[p];
        }
        return new ProofSet(shape, h);
    }

    private static double furthest(ExactSetShape shape, double[] points, int p) {
        double most = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < points.length; i += 2) most = Math.max(most, shape.px[p] * points[i] + shape.pz[p] * points[i + 1]);
        return most;
    }

    ProofSet copy() {
        ProofSet set = new ProofSet(shape, bound);
        shared = true;
        set.shared = true;
        if (pair != null) set.pair = pair.clone();
        return set;
    }

    boolean holds(ProofSet other) {
        if (pair != null || other.pair != null || other.shape != shape || other.bound == null) return false;
        for (int i = 0; i < bound.length; i++) if (other.bound[i] > bound[i]) return false;
        return true;
    }

    ProofSet loosened(double grid) {
        if (pair != null) return this;
        double[] out = new double[bound.length];
        for (int i = 0; i < out.length; i++) out[i] = Math.ceil(bound[i] / grid) * grid;
        return new ProofSet(shape, out);
    }

    boolean empty() {
        double tolerance = HOLLOW * scale();
        for (int p = 0; p < shape.half; p++) {
            int row = p * shape.width;
            int back = (p + shape.half) * shape.width;
            for (int k = 0; k < shape.width; k++) if (bound[row + k] + bound[back + k] < -tolerance) return true;
        }
        return false;
    }

    boolean contains(double x, double z, double vx, double vz, double tolerance) {
        for (int p = 0; p < shape.angles; p++) {
            double place = shape.px[p] * x + shape.pz[p] * z;
            double speed = shape.px[p] * vx + shape.pz[p] * vz;
            int row = p * shape.width;
            for (int k = 0; k < shape.count; k++) {
                if (place + shape.leads[k] * speed > bound[row + k] + tolerance * (1 + Math.abs(shape.leads[k]))) return false;
            }
            if (speed > bound[row + shape.speed] + tolerance) return false;
        }
        return pair == null || shape.pairs().contains(pair, x, z, vx, vz, tolerance);
    }

    double support(double dx, double dz, double lead) {
        if (dx == 0 && dz == 0) return 0;
        if (dx == 0 || dz == 0) {
            double size = Math.abs(dx + dz);
            double value = size * at(dz == 0 ? dx > 0 ? 0 : shape.half : dz > 0 ? shape.angles / 4 : 3 * shape.angles / 4, lead);
            return value + ROUNDING * size * scale();
        }
        int p = shape.sector(dx, dz);
        int q = (p + 1) % shape.angles;
        double whole = shape.px[p] * shape.pz[q] - shape.pz[p] * shape.px[q];
        double first = Math.max(0, (dx * shape.pz[q] - dz * shape.px[q]) / whole);
        double second = Math.max(0, (shape.px[p] * dz - shape.pz[p] * dx) / whole);
        double sum = 0;
        double pad = ROUNDING * scale() * (first + second);
        if (first * TINY < second) sum += second * at(q, lead);
        else pad *= 4;
        if (second * TINY < first) sum += first * at(p, lead);
        else pad *= 4;
        return sum + pad;
    }

    double support(double placeX, double placeZ, double speedX, double speedZ) {
        double best = supportAxis(X, placeX, speedX) + supportAxis(Z, placeZ, speedZ);
        double quickest = quickest();
        double scale = scale();
        double speeds = Math.abs(speedX) + Math.abs(speedZ);
        double places = Math.abs(placeX) + Math.abs(placeZ);
        boolean none = placeX == 0 && placeZ == 0;
        boolean straight = !none && (placeX == 0 || placeZ == 0);
        int one = 0;
        int two = 0;
        double first = 0;
        double second = 0;
        double pads = 0;
        if (straight) {
            first = Math.abs(placeX + placeZ);
            one = (placeZ == 0 ? placeX > 0 ? 0 : shape.half : placeZ > 0 ? shape.angles / 4 : 3 * shape.angles / 4) * shape.width;
            pads = ROUNDING * first * scale;
        } else if (!none) {
            int p = shape.sector(placeX, placeZ);
            int q = (p + 1) % shape.angles;
            double whole = shape.px[p] * shape.pz[q] - shape.pz[p] * shape.px[q];
            first = Math.max(0, (placeX * shape.pz[q] - placeZ * shape.px[q]) / whole);
            second = Math.max(0, (shape.px[p] * placeZ - shape.pz[p] * placeX) / whole);
            pads = ROUNDING * scale * (first + second);
            if (!(first * TINY < second)) pads *= 4;
            if (!(second * TINY < first)) pads *= 4;
            one = p * shape.width;
            two = q * shape.width;
        }
        for (int k = 0; k < shape.count; k++) {
            double lead = shape.leads[k];
            double restX = speedX - lead * placeX;
            double restZ = speedZ - lead * placeZ;
            double pad = 4 * ROUNDING * (speeds + Math.abs(lead) * places) * quickest;
            double at = 0;
            if (straight) {
                at = first * bound[one + k] + pads;
            } else if (!none) {
                if (first * TINY < second) at += second * bound[two + k];
                if (second * TINY < first) at += first * bound[one + k];
                at += pads;
            }
            best = Math.min(best, at + supportSpeed(restX, restZ) + pad);
        }
        return pair == null ? best : Math.min(best, shape.pairs().support(pair, placeX, placeZ, speedX, speedZ));
    }

    private double supportAxis(int axis, double place, double speed) {
        int up = axis == X ? 0 : shape.angles / 4;
        if (place == 0) return Math.abs(speed) * bound[(speed >= 0 ? up : up + shape.half) * shape.width + shape.speed];
        double size = Math.abs(place);
        return size * at(place > 0 ? up : up + shape.half, speed / place) + 4 * ROUNDING * (size * scale() + Math.abs(speed) * quickest());
    }

    private double quickest() {
        double most = 0;
        for (int p = 0; p < shape.angles; p += shape.angles / 4) most = Math.max(most, Math.abs(bound[p * shape.width + shape.speed]));
        return most;
    }

    double supportSpeed(double dx, double dz) {
        if (dx == 0 && dz == 0) return 0;
        int p = shape.sector(dx, dz);
        int q = (p + 1) % shape.angles;
        double whole = shape.px[p] * shape.pz[q] - shape.pz[p] * shape.px[q];
        double first = Math.max(0, (dx * shape.pz[q] - dz * shape.px[q]) / whole);
        double second = Math.max(0, (shape.px[p] * dz - shape.pz[p] * dx) / whole);
        double sum = first * bound[p * shape.width + shape.speed] + second * bound[q * shape.width + shape.speed];
        return sum + 4 * ROUNDING * Math.abs(sum);
    }

    double at(int p, double lead) {
        int row = p * shape.width;
        if (lead > shape.leads[shape.count - 1]) return bound[row + shape.count - 1] + (lead - shape.leads[shape.count - 1]) * bound[row + shape.speed];
        if (lead < shape.leads[0]) return bound[row] + (shape.leads[0] - lead) * bound[((p + shape.half) % shape.angles) * shape.width + shape.speed];
        int k = shape.below(lead);
        if (shape.leads[k] == lead) return bound[row + k];
        double t = (lead - shape.leads[k]) / (shape.leads[k + 1] - shape.leads[k]);
        return (1 - t) * bound[row + k] + t * bound[row + k + 1];
    }

    private void own() {
        if (!shared) return;
        bound = bound.clone();
        shared = false;
    }

    boolean join(ProofSet from) {
        ProofSet other = from.in(shape);
        own();
        double[] mine = bound;
        double[] theirs = other.bound;
        boolean grew = false;
        for (int i = 0; i < mine.length; i++) {
            if (theirs[i] > mine[i]) {
                mine[i] = theirs[i];
                grew = true;
            }
        }
        if (pair != null && shape.pairs().join(pair, other.pair == null ? shape.pairs().product(theirs) : other.pair)) grew = true;
        return grew;
    }

    boolean meets(ProofSet from) {
        ProofSet other = from.in(shape);
        double tolerance = MEETING * scale();
        double[] theirs = other.bound;
        for (int p = 0; p < shape.angles; p++) {
            int row = p * shape.width;
            int back = (p + shape.half) % shape.angles * shape.width;
            for (int k = 0; k < shape.width; k++) if (bound[row + k] + theirs[back + k] < -tolerance) return false;
        }
        return true;
    }

    ProofSet meet(ProofSet from) {
        ProofSet other = from.in(shape);
        ProofSet set = copy();
        set.own();
        double tolerance = MEETING * scale();
        boolean less = false;
        for (int i = 0; i < bound.length; i++) {
            double value = other.bound[i] + tolerance;
            if (value >= set.bound[i]) continue;
            set.bound[i] = value;
            less = true;
        }
        if (!less) return set;
        if (set.empty() || !set.tighten((1 << shape.half) - 1, (1L << shape.width) - 1, 0)) return null;
        if (pair == null) return set;
        if (shape.pairs().meetDiagonal(set.pair, set.bound) && !set.tighten((1 << shape.half) - 1, 0, 0)) return null;
        shape.pairs().takeDiagonal(set.pair, set.bound);
        return set;
    }

    ProofSet meetAny(List<ProofSet> others) {
        double tolerance = MEETING * scale();
        double[] all = null;
        double[] part = null;
        for (ProofSet from : others) {
            double[] theirs = from.in(shape).bound;
            if (apart(theirs, tolerance)) continue;
            if (!gains(bound, theirs, tolerance)) return this;
            if (part == null) part = new double[bound.length];
            least(bound, theirs, tolerance, part);
            if (EACH_MEET) {
                ProofSet own = new ProofSet(shape, part);
                if (own.empty() || !own.tighten((1 << shape.half) - 1, (1L << shape.width) - 1, 0)) continue;
            }
            if (all == null) {
                all = part;
                part = null;
            } else {
                most(all, part);
            }
        }
        if (all == null) return null;
        ProofSet set = new ProofSet(shape, all);
        if (!EACH_MEET && !set.tighten((1 << shape.half) - 1, (1L << shape.width) - 1, 0)) return null;
        if (pair == null) return set;
        set.pair = pair.clone();
        if (shape.pairs().meetDiagonal(set.pair, set.bound) && !set.tighten((1 << shape.half) - 1, 0, 0)) return null;
        shape.pairs().takeDiagonal(set.pair, set.bound);
        return set;
    }

    private boolean settle(double[] old) {
        int axes = 0;
        long columns = 0;
        for (int p = 0, i = 0; p < shape.angles; p++) {
            for (int k = 0; k < shape.width; k++, i++) {
                if (old[i] - bound[i] <= WORTH) continue;
                axes |= 1 << (p % shape.half);
                columns |= 1L << k;
            }
        }
        return tighten(axes, columns, 0);
    }

    private boolean apart(double[] theirs, double tolerance) {
        int half = shape.half * shape.width;
        double least = Double.POSITIVE_INFINITY;
        for (int i = 0; i < half; i++) {
            double there = bound[i] + theirs[i + half];
            double back = bound[i + half] + theirs[i];
            if (there < least) least = there;
            if (back < least) least = back;
        }
        return least < -tolerance;
    }

    private static boolean gains(double[] mine, double[] theirs, double tolerance) {
        for (int i = 0; i < mine.length; i++) if (mine[i] - (theirs[i] + tolerance) > WORTH) return true;
        return false;
    }

    private static void least(double[] mine, double[] theirs, double tolerance, double[] out) {
        for (int i = 0; i < mine.length; i++) {
            double value = theirs[i] + tolerance;
            double own = mine[i];
            out[i] = value < own ? value : own;
        }
    }

    private static void most(double[] all, double[] part) {
        for (int i = 0; i < all.length; i++) if (part[i] > all[i]) all[i] = part[i];
    }

    ProofSet stopSlow(double limit) {
        return copy().stopSlowAxis(X, limit).stopSlowAxis(Z, limit);
    }

    private ProofSet stopSlowAxis(int axis, double limit) {
        int up = axis == X ? 0 : shape.angles / 4;
        double high = bound[up * shape.width + shape.speed];
        double low = -bound[(up + shape.half) * shape.width + shape.speed];
        if (low >= limit || high <= -limit || low == 0 && high == 0) return this;
        ProofSet flat = fixSpeed(axis, Math.max(low, -limit), Math.min(high, limit), 0);
        if (low < -limit || high > limit) flat.join(this);
        return flat;
    }

    ProofSet clampSpeed(double limit) {
        return copy().clampAxis(X, limit).clampAxis(Z, limit);
    }

    private ProofSet clampAxis(int axis, double limit) {
        int up = axis == X ? 0 : shape.angles / 4;
        double high = bound[up * shape.width + shape.speed];
        double low = -bound[(up + shape.half) * shape.width + shape.speed];
        if (low >= -limit && high <= limit) return this;
        ProofSet all = high >= -limit && low <= limit ? cut(axis, shape.speed, -limit, limit) : null;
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
        double[] own = axis == X ? shape.px : shape.pz;
        double[] other = axis == X ? shape.pz : shape.px;
        int up = axis == X ? 0 : shape.angles / 4;
        int side = axis == X ? shape.angles / 4 : 0;
        double pad = 4 * ROUNDING * scale();
        double ahead = Double.POSITIVE_INFINITY;
        double behind = Double.POSITIVE_INFINITY;
        for (int k = 0; k < shape.count; k++) {
            double lead = shape.leads[k];
            ahead = Math.min(ahead, h[up * shape.width + k] + Math.max(-lead * low, -lead * high));
            behind = Math.min(behind, h[(up + shape.half) * shape.width + k] + Math.max(lead * low, lead * high));
        }
        double[] best = new double[shape.count];
        double[] turned = new double[shape.count];
        double[] slack = new double[shape.count];
        for (int p = 0; p < shape.angles; p++) {
            int row = p * shape.width;
            int sideRow = (other[p] >= 0 ? side : side + shape.half) * shape.width;
            int sideBack = (other[p] >= 0 ? side + shape.half : side) * shape.width;
            double ownPlace = Math.abs(own[p]) * (own[p] >= 0 ? ahead : behind) + pad;
            double sideShare = Math.abs(other[p]);
            double sideSpeed = h[sideRow + shape.speed];
            double speed = own[p] * value + sideShare * sideSpeed;
            fixed[row + shape.speed] = speed + ROUNDING * (Math.abs(value) + Math.abs(speed));
            if (sideShare == 0) {
                for (int k = 0; k < shape.count; k++) fixed[row + k] = ownPlace + own[p] * shape.leads[k] * value;
                continue;
            }
            double up1 = own[p] * (value - low);
            double up2 = own[p] * (value - high);
            double most = Math.max(up1, up2);
            double least = Math.min(up1, up2);
            for (int k = 0; k < shape.count; k++) best[k] = h[row + k] + pad;
            for (int k = 0; k < shape.zero; k++) best[k] += least * shape.leads[k];
            for (int k = shape.zero; k < shape.count; k++) best[k] += most * shape.leads[k];
            for (int k = 0; k < shape.count; k++) turned[k] = own[p] * shape.leads[k] * value;
            for (int k = 0; k < shape.count; k++) slack[k] = ownPlace + turned[k] + sideShare * h[sideRow + k];
            for (int k = 0; k < shape.count; k++) if (slack[k] < best[k]) best[k] = slack[k];
            double still = h[row + shape.zero] + pad;
            double forth = sideShare * sideSpeed;
            double back = -sideShare * h[sideBack + shape.speed];
            for (int k = 0; k < shape.zero; k++) slack[k] = still + turned[k] + shape.leads[k] * back;
            for (int k = shape.zero; k < shape.count; k++) slack[k] = still + turned[k] + shape.leads[k] * forth;
            for (int k = 0; k < shape.count; k++) if (slack[k] < best[k]) best[k] = slack[k];
            System.arraycopy(best, 0, fixed, row, shape.count);
        }
        ProofSet set = new ProofSet(shape, fixed);
        if (pair != null) {
            set.pair = shape.pairs().fixSpeed(pair, axis, low, high, value, pad);
            shape.pairs().meetDiagonal(set.pair, fixed);
            shape.pairs().takeDiagonal(set.pair, fixed);
        }
        return set;
    }

    ProofSet push(double radius) {
        double[] add = new double[shape.width];
        double pad = ROUNDING * radius;
        for (int k = 0; k < shape.count; k++) add[k] = radius * Math.abs(shape.leads[k]) + 12 * pad;
        add[shape.speed] = radius + pad;
        double[] h = bound.clone();
        for (int row = 0; row < h.length; row += shape.width) raise(h, row, add);
        ProofSet set = new ProofSet(shape, h);
        if (pair != null) set.pair = shape.pairs().push(pair, radius);
        return set;
    }

    ProofSet push(ExactSector sector) {
        double[] h = bound.clone();
        for (int p = 0, row = 0; p < shape.angles; p++, row += shape.width) {
            double ahead = sector.support(shape.px[p], shape.pz[p]);
            double behind = sector.support(-shape.px[p], -shape.pz[p]);
            for (int k = 0; k < shape.count; k++) h[row + k] += (shape.leads[k] < 0.0 ? -shape.leads[k] * behind : shape.leads[k] * ahead) + 12 * ROUNDING;
            h[row + shape.speed] += ahead + ROUNDING;
        }
        ProofSet set = new ProofSet(shape, h);
        if (pair != null) set.pair = shape.pairs().push(pair, sector);
        return set;
    }

    private static void raise(double[] h, int row, double[] add) {
        for (int k = 0; k < add.length; k++) h[row + k] += add[k];
    }

    ProofSet cutPlace(int axis, double low, double high) {
        return cut(axis, shape.zero, low, high);
    }

    ProofSet cutPlaces(double lowX, double highX, double lowZ, double highZ) {
        ProofSet part = cutPlace(X, lowX, highX);
        if (part == null) return null;
        if (part == this || part.shared || part.getClass() != ProofSet.class) return part.cutPlace(Z, lowZ, highZ);
        return part.cut(Z, shape.zero, lowZ, highZ, true);
    }

    ProofSet cutPlaces(double[] place) {
        ProofSet part = cutPlaces(place[0], place[1], place[2], place[3]);
        if (part == null || place.length <= 4 || shape == null) return part;
        for (int p = 0; p < shape.half && part != null; p++) {
            double top = Double.NEGATIVE_INFINITY;
            double bottom = Double.NEGATIVE_INFINITY;
            for (int i = 4; i < place.length; i += 2) {
                double at = shape.px[p] * place[i] + shape.pz[p] * place[i + 1];
                top = Math.max(top, at);
                bottom = Math.max(bottom, -at);
            }
            part = part.cutAlong(p, top + ASLANT - INWARD, bottom + ASLANT - INWARD);
        }
        return part;
    }

    ProofSet cutAlong(int up, double top, double bottom) {
        return slice(up, shape.zero, top, bottom);
    }

    private ProofSet slice(int up, int column, double most, double least) {
        int over = up * shape.width + column;
        int under = (up + shape.half) * shape.width + column;
        if (bound[over] <= most && bound[under] <= least) return this;
        double top = Math.min(most, bound[over]);
        double bottom = Math.min(least, bound[under]);
        if (top + bottom < -HOLLOW * scale()) return null;
        if (!EXACT) {
            ProofSet part = clipped(up, column, top, bottom, false);
            if (part != null && pair != null) part.pair = pair.clone();
            return part;
        }
        ProofSet set = new ProofSet(shape, bound.clone());
        if (pair != null) set.pair = pair.clone();
        set.bound[over] = top;
        set.bound[under] = bottom;
        return set.tighten(1 << up, 1L << column, up, true) ? set : null;
    }

    ProofSet cutNext(int axis, double low, double high) {
        return cut(axis, shape.one, low, high);
    }

    ProofSet cutSpeed(int axis, double low, double high) {
        return cut(axis, shape.speed, low, high);
    }

    private ProofSet cut(int axis, int column, double low, double high) {
        return cut(axis, column, low, high, false);
    }

    private ProofSet cut(int axis, int column, double low, double high, boolean mine) {
        int up = axis == X ? 0 : shape.angles / 4;
        int over = up * shape.width + column;
        int under = (up + shape.half) * shape.width + column;
        if (bound[over] <= high && bound[under] <= -low) return mine ? this : copy();
        double top = Math.min(high, bound[over]);
        double bottom = Math.min(-low, bound[under]);
        if (top + bottom < -HOLLOW * scale()) return null;
        boolean above = high < bound[over];
        boolean beneath = -low < bound[under];
        double pad = pair == null ? 0.0 : 32 * ROUNDING * scale();
        ProofSet set;
        if (EXACT) {
            set = new ProofSet(shape, bound.clone());
            set.bound[over] = top;
            set.bound[under] = bottom;
            if (!set.tighten(1 << up, 1L << column, up, true)) return null;
        } else {
            set = clipped(up, column, top, bottom, mine);
            if (set == null) return null;
        }
        if (pair == null) return set;
        set.pair = pair.clone();
        if (above) set.pair = shape.pairs().cut(set.pair, axis, column, true, high, pad);
        if (beneath) set.pair = shape.pairs().cut(set.pair, axis, column, false, -low, pad);
        if (shape.pairs().meetDiagonal(set.pair, set.bound) && !set.tighten((1 << shape.half) - 1, 0, up)) return null;
        shape.pairs().takeDiagonal(set.pair, set.bound);
        return set;
    }

    private ProofSet clipped(int up, int column, double top, double bottom, boolean mine) {
        double[] h = bound;
        double scale = scale();
        double[] plane = new double[shape.plane];
        double[] old = LOCAL ? new double[2 * shape.width] : null;
        int row = up * shape.width;
        int back = (up + shape.half) * shape.width;
        plane[0] = h[back + shape.speed];
        System.arraycopy(h, row, plane, 1, shape.width);
        System.arraycopy(h, back, plane, shape.count + 2, shape.count);
        int over = 1 + column;
        int under = column == shape.speed ? 0 : shape.count + 2 + column;
        if (top < plane[over]) {
            plane[over] = top;
            if (LOCAL) shape.clips[over].near(plane, scale);
            else shape.clips[over].apply(plane, scale);
        }
        if (bottom < plane[under]) {
            plane[under] = bottom;
            if (LOCAL) shape.clips[under].near(plane, scale);
            else shape.clips[under].apply(plane, scale);
        }
        double tolerance = HOLLOW * scale;
        double gainUp = 0;
        double gainBack = 0;
        for (int k = 0; k < shape.width; k++) {
            double a = plane[1 + k];
            double b = k == shape.speed ? plane[0] : plane[shape.count + 2 + k];
            if (a + b < -tolerance) return null;
        }
        ProofSet set = mine ? this : new ProofSet(shape, bound.clone());
        h = set.bound;
        for (int k = 0; k < shape.width; k++) {
            double a = plane[1 + k];
            double b = k == shape.speed ? plane[0] : plane[shape.count + 2 + k];
            gainUp = Math.max(gainUp, h[row + k] - a);
            gainBack = Math.max(gainBack, h[back + k] - b);
            if (LOCAL) {
                old[k] = h[row + k];
                old[shape.width + k] = h[back + k];
            }
            h[row + k] = a;
            h[back + k] = b;
        }
        if (LOCAL) {
            if (gainUp > WORTH) shape.around(h, up, old, 0, scale);
            if (gainBack > WORTH) shape.around(h, up + shape.half, old, shape.width, scale);
            return set;
        }
        if (gainUp > WORTH) shape.around(h, up, scale);
        if (gainBack > WORTH) shape.around(h, up + shape.half, scale);
        return set;
    }

    private boolean tighten(int axes, long columns, int firstAxis) {
        return tighten(axes, columns, firstAxis, false);
    }

    private boolean tighten(int axes, long columns, int firstAxis, boolean single) {
        double[] h = bound;
        double scale = scale();
        int room = Math.max(shape.plane, shape.angles);
        double[] b = new double[room];
        int[] before = new int[room];
        int[] after = new int[room];
        int[] todo = new int[3 * room];
        for (int round = 0; round < HALF_ROUNDS && (axes != 0 || columns != 0); round += 2) {
            for (int step = 0; step < shape.half && axes != 0; step++) {
                int p = (firstAxis + step) % shape.half;
                if ((axes & 1 << p) == 0) continue;
                axes &= ~(1 << p);
                int row = p * shape.width;
                int back = (p + shape.half) * shape.width;
                b[0] = h[back + shape.speed];
                System.arraycopy(h, row, b, 1, shape.width);
                System.arraycopy(h, back, b, shape.count + 2, shape.count);
                int changed = LOCAL ? shape.planes.close(b, before, after, todo, scale) : ExactSetShape.relax(shape.planeX, shape.planeY, b, shape.plane, before, after, scale);
                if (changed < 0) return false;
                if (changed == 0) continue;
                for (int k = 0; k < shape.width; k++) {
                    double gain = h[row + k] - b[1 + k];
                    h[row + k] = b[1 + k];
                    double backValue = k == shape.speed ? b[0] : b[shape.count + 2 + k];
                    double backGain = h[back + k] - backValue;
                    h[back + k] = backValue;
                    if (gain > WORTH || backGain > WORTH) columns |= 1L << k;
                }
            }
            for (int k = 0; k < shape.width && columns != 0 && round + 1 < HALF_ROUNDS; k++) {
                if ((columns & 1L << k) == 0) continue;
                columns &= ~(1L << k);
                for (int p = 0, i = k; p < shape.angles; p++, i += shape.width) b[p] = h[i];
                int changed = single && round == 0
                    ? shape.relaxAround(b, firstAxis, before, after, scale)
                    : LOCAL ? shape.turns.close(b, before, after, todo, scale) : ExactSetShape.relax(shape.px, shape.pz, b, shape.angles, before, after, scale);
                if (changed < 0) return false;
                if (changed == 0) continue;
                for (int p = 0, i = k; p < shape.angles; p++, i += shape.width) {
                    if (h[i] - b[p] > WORTH) axes |= 1 << (p % shape.half);
                    h[i] = b[p];
                }
            }
        }
        return true;
    }

    private double scale() {
        int up = shape.angles / 4;
        int column = shape.zero;
        double x = Math.max(Math.abs(bound[column]), Math.abs(bound[shape.half * shape.width + column]));
        double z = Math.max(Math.abs(bound[up * shape.width + column]), Math.abs(bound[(up + shape.half) * shape.width + column]));
        double vx = Math.max(Math.abs(bound[shape.speed]), Math.abs(bound[shape.half * shape.width + shape.speed]));
        double vz = Math.max(Math.abs(bound[up * shape.width + shape.speed]), Math.abs(bound[(up + shape.half) * shape.width + shape.speed]));
        return 1 + x + z + 12 * (vx + vz);
    }

    ProofSet advance(double stopX, double stopZ, double keepX, double keepZ) {
        boolean freeX = Double.isNaN(stopX);
        boolean freeZ = Double.isNaN(stopZ);
        if (!freeX && !freeZ) return point(shape, stopX, stopZ, 0, 0, pair != null);
        if (freeX && freeZ) {
            ProofSet set = advanceBoth(keepX);
            if (keepX != keepZ) set.meetUneven(this, keepX, keepZ);
            if (pair != null) {
                set.pair = shape.pairs().advance(pair, keepX, keepZ, 2 * ROUNDING * scale());
                shape.pairs().meetDiagonal(set.pair, set.bound);
                shape.pairs().takeDiagonal(set.pair, set.bound);
            }
            return set;
        }
        ProofSet set = freeX ? slide(X, stopZ, keepX) : slide(Z, stopX, keepZ);
        if (pair != null) set.pair = shape.pairs().product(set.bound);
        return set;
    }

    private ProofSet advanceBoth(double keep) {
        double[] h = bound;
        double[] next = new double[h.length];
        double pad = 2 * ROUNDING * scale();
        if (keep == ExactSetShape.AIR_KEEP) {
            double first = shape.airShare;
            for (int row = 0; row < h.length; row += shape.width) {
                shift(h, next, row, shape.count - 2, pad);
                next[row + shape.count - 2] = (1 - first) * h[row + shape.count - 2] + first * h[row + shape.count - 1] + pad;
                next[row + shape.count - 1] = h[row + shape.count - 1] + pad;
                double speed = keep * h[row + shape.speed];
                next[row + shape.speed] = speed + ROUNDING * Math.abs(speed);
            }
            return new ProofSet(shape, next);
        }
        ExactSetShape.Lean lean = shape.lean(keep);
        int[] from = lean.from;
        double[] share = lean.share;
        double[] rest = lean.rest;
        double[] extra = lean.extra;
        double[] fall = lean.fall;
        boolean outside = lean.outside;
        for (int row = 0; row < h.length; row += shape.width) {
            for (int k = 0; k < shape.count; k++) {
                int i = row + from[k];
                next[row + k] = rest[k] * h[i] + share[k] * h[i + 1] + pad;
            }
            double own = h[row + shape.speed];
            if (outside) {
                double back = h[(row + shape.half * shape.width) % h.length + shape.speed];
                for (int k = 0; k < shape.count; k++) next[row + k] += extra[k] * own + fall[k] * back;
            }
            double speed = keep * own;
            next[row + shape.speed] = speed + ROUNDING * Math.abs(speed);
        }
        return new ProofSet(shape, next);
    }

    private static void shift(double[] h, double[] next, int row, int count, double pad) {
        for (int k = row; k < row + count; k++) next[k] = h[k + 1] + pad;
    }

    private void meetUneven(ProofSet from, double keepX, double keepZ) {
        ProofSet other = from.advanceBoth(keepZ);
        int up = shape.angles / 4;
        double[] h = from.bound;
        double difference = keepX - keepZ;
        double pad = 4 * ROUNDING * from.scale();
        for (int p = 0; p < shape.angles; p++) {
            int row = p * shape.width;
            int rowX = shape.px[p] >= 0 ? 0 : shape.half;
            int rowZ = shape.pz[p] >= 0 ? up : up + shape.half;
            double shareX = Math.abs(shape.px[p]);
            double shareZ = Math.abs(shape.pz[p]);
            for (int k = 0; k < shape.count; k++) {
                double apart = shareX * from.at(rowX, 1 + keepX * shape.leads[k]) + shareZ * from.at(rowZ, 1 + keepZ * shape.leads[k]);
                double moveZ = -difference * shape.leads[k] * shape.pz[p];
                double moveX = difference * shape.leads[k] * shape.px[p];
                double viaX = bound[row + k] + Math.abs(moveZ) * h[(moveZ >= 0 ? up : up + shape.half) * shape.width + shape.speed];
                double viaZ = other.bound[row + k] + Math.abs(moveX) * h[(moveX >= 0 ? 0 : shape.half) * shape.width + shape.speed];
                bound[row + k] = Math.min(apart, Math.min(viaX, viaZ)) + pad;
            }
            double speedZ = -difference * shape.pz[p];
            double speedX = difference * shape.px[p];
            double apart = shareX * keepX * h[rowX * shape.width + shape.speed] + shareZ * keepZ * h[rowZ * shape.width + shape.speed];
            double viaX = bound[row + shape.speed] + Math.abs(speedZ) * h[(speedZ >= 0 ? up : up + shape.half) * shape.width + shape.speed];
            double viaZ = other.bound[row + shape.speed] + Math.abs(speedX) * h[(speedX >= 0 ? 0 : shape.half) * shape.width + shape.speed];
            bound[row + shape.speed] = Math.min(apart, Math.min(viaX, viaZ)) + pad;
        }
    }

    private ProofSet slide(int axis, double stop, double keep) {
        int up = axis == X ? 0 : shape.angles / 4;
        double[] own = axis == X ? shape.px : shape.pz;
        double[] other = axis == X ? shape.pz : shape.px;
        double[] forward = new double[shape.count];
        double[] backward = new double[shape.count];
        for (int k = 0; k < shape.count; k++) {
            forward[k] = at(up, 1 + keep * shape.leads[k]);
            backward[k] = at(up + shape.half, 1 + keep * shape.leads[k]);
        }
        double fast = keep * bound[up * shape.width + shape.speed];
        double slow = keep * bound[(up + shape.half) * shape.width + shape.speed];
        double[] next = new double[bound.length];
        double pad = ROUNDING * (4 * scale() + 2 * Math.abs(stop));
        for (int p = 0; p < shape.angles; p++) {
            int row = p * shape.width;
            double share = Math.abs(own[p]);
            double wall = other[p] * stop;
            double[] reach = own[p] >= 0 ? forward : backward;
            for (int k = 0; k < shape.count; k++) next[row + k] = share == 0 ? wall : wall + share * reach[k] + pad;
            double speed = share * (own[p] >= 0 ? fast : slow);
            next[row + shape.speed] = speed + ROUNDING * Math.abs(speed);
        }
        return new ProofSet(shape, next);
    }
}

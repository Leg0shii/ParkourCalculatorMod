package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;

final class ExactChainSolver {

    static final int PLACE = 0;
    static final int SPEED = 1;
    static final int MOVE = 2;
    static final int WISH = 3;
    static final int LAND = 4;
    static final int HELD = 5;
    static final int DRIFT = 6;
    static final int CREEP = 7;
    static final int END = 8;
    private static final int RING = 9;
    private static final int MIX = 10;
    private static final int TILT = 11;
    static final int TILTS = 3;
    private static final int KINDS = 8;
    private static final int ROUNDS = 60;
    private static final double SURE = 1.0e-9;
    private static final double CLOSE = 1.0e-8;
    private static final double GOOD = 0.7;
    private static final double BACK = 0.995;

    int ticks;
    double margin;
    boolean set;
    double startX;
    double startZ;
    double startVx;
    double startVz;

    double[] push;
    double[] carry;
    double[] stop;
    double[] keep;
    boolean[] crept;

    private int rows;
    private int[] at;
    private byte[] kind;
    private double[] sign;
    private double[] limit;
    private double[] give;
    private double[] slack;
    private double[] share;
    private double[] slackStep;
    private double[] shareStep;
    private double[] aim;

    private double[] endRow;
    private int[] endTick;
    private int ends;

    final double[][] value = new double[KINDS][];
    private final double[][] first = new double[KINDS][];
    private final double[][] second = new double[KINDS][];
    private final double[][] bend = new double[KINDS][];
    private final double[][] pull = new double[KINDS][];
    double[] thrust;
    double[] force;
    double deep;
    private static final double NEARLY = 0.5;
    private double[] thrustFirst;
    private double[] thrustSecond;
    private static final int CONE = 16;
    private double[] cone;
    private double[] diskPull;
    private double[] ringX;
    private double[] ringZ;
    private double[] ring;
    private double[] ringBend;
    private double[] mix;
    private double[] mixGo;
    private double[] mixCross;
    private double[] mixMove;
    private double[] tilt;
    private double[] tiltCross;
    private double[] tiltMove;
    private double[] bent;
    private boolean tilted;
    private double[] boxLow;
    private double[] boxHigh;
    private int[] tightRow;
    private double[] rangeLow;
    private double[] rangeHigh;
    private int[] kept;
    private int[] order;
    private boolean packed;
    private final int[] from = new int[TILT + TILTS + 1];
    private double[] gap;
    private double[] inverse;
    private double[] stiff;
    private double[] shareInverse;
    private double[] leans;
    private double[] firstStep;
    private double[] secondStep;
    private int[] otherAt;
    private byte[] otherKind;
    private double[] otherSign;
    private double[] otherLimit;
    private double[] otherGive;
    long rowsSeen;
    long rowsKept;
    private static final boolean SPARE = !"false".equals(System.getProperty("pkc.learn.spare"));
    private double[] f;
    private double[] vec;
    private boolean[] drifts;
    private boolean[] creeps;

    double lower;
    double upper;
    int rounds;
    double[] weights;
    double[] rest;
    private double[] trialWeights;
    private double[] trialRest;
    double[] best;
    private double[] cutBend;
    private double[] cutPull;
    private double[] proof = new double[0];
    private int oldRows;
    private byte[] oldKind = new byte[0];
    private int[] oldAt;
    private double[] oldSign;
    private double[] oldShare;
    private double[] oldEnd;
    private int[] oldTick;
    private int[] oldEnds = new int[16];
    private int oldEndCount;
    private int[] next;
    private int[] head = new int[0];

    ExactChainSolver(int most) {
        room(most);
        rows(12 * most + 16);
        endRow = new double[4 * 16];
        endTick = new int[16];
    }

    private void room(int most) {
        push = new double[most];
        carry = new double[2 * most];
        stop = new double[2 * most];
        keep = new double[2 * most];
        crept = new boolean[2 * most];
        for (int k = 0; k < KINDS; k++) {
            value[k] = new double[2 * most + 2];
            first[k] = new double[2 * most + 2];
            second[k] = new double[2 * most + 2];
            bend[k] = new double[2 * most + 2];
            pull[k] = new double[2 * most + 2];
        }
        thrust = new double[2 * most];
        force = new double[2 * most];
        thrustFirst = new double[2 * most];
        thrustSecond = new double[2 * most];
        cone = new double[CONE * most];
        diskPull = new double[2 * most];
        ringX = new double[most];
        ringZ = new double[most];
        ring = new double[most];
        ringBend = new double[most];
        mix = new double[4 * most];
        mixGo = new double[2 * most];
        mixCross = new double[2 * most];
        mixMove = new double[2 * most];
        tilt = new double[4 * TILTS * most];
        tiltCross = new double[2 * most];
        tiltMove = new double[2 * most];
        bent = new double[2 * most];
        boxLow = new double[4 * most];
        boxHigh = new double[4 * most];
        rangeLow = new double[KINDS * (2 * most + 2)];
        rangeHigh = new double[KINDS * (2 * most + 2)];
        tightRow = new int[2 * KINDS * (2 * most + 2)];
        f = new double[FACTOR * most];
        vec = new double[VECTOR * most];
        drifts = new boolean[2 * most];
        creeps = new boolean[2 * most];
        weights = new double[4 * most + 4];
        rest = new double[most + 1];
        trialWeights = new double[4 * most + 4];
        trialRest = new double[most + 1];
        best = new double[2 * most];
        cutBend = new double[10 * most + 10];
        cutPull = new double[4 * most + 4];
    }

    private void rows(int most) {
        at = at == null ? new int[most] : Arrays.copyOf(at, most);
        kind = kind == null ? new byte[most] : Arrays.copyOf(kind, most);
        sign = sign == null ? new double[most] : Arrays.copyOf(sign, most);
        limit = limit == null ? new double[most] : Arrays.copyOf(limit, most);
        give = give == null ? new double[most] : Arrays.copyOf(give, most);
        slack = new double[most];
        share = new double[most];
        slackStep = new double[most];
        shareStep = new double[most];
        aim = new double[most];
        kept = new int[most];
        order = new int[most];
        gap = new double[most];
        inverse = new double[most];
        stiff = new double[most];
        shareInverse = new double[most];
        leans = new double[most];
        firstStep = new double[most];
        secondStep = new double[most];
        otherAt = new int[most];
        otherKind = new byte[most];
        otherSign = new double[most];
        otherLimit = new double[most];
        otherGive = new double[most];
    }

    void begin(int length, double x, double z, double vx, double vz) {
        if (length > push.length) room(length + 16);
        ticks = length;
        set = false;
        startX = x;
        startZ = z;
        startVx = vx;
        startVz = vz;
        rows = 0;
        ends = 0;
        tilted = false;
        Arrays.fill(bent, 0, 2 * length, 0.0);
        Arrays.fill(boxLow, 0, 4 * length, 0.0);
        Arrays.fill(boxHigh, 0, 4 * length, 0.0);
        Arrays.fill(drifts, 0, 2 * length, false);
        Arrays.fill(creeps, 0, 2 * length, false);
        Arrays.fill(crept, 0, 2 * length, false);
        Arrays.fill(ring, 0, length, Double.NaN);
        for (int i = 0; i < 2 * length; i++) {
            carry[i] = 1.0;
            keep[i] = 1.0;
            stop[i] = Double.NaN;
            value[DRIFT][i] = 0.0;
            value[CREEP][i] = 0.0;
        }
    }

    private void row(int what, int index, double side, double most, double loose) {
        if (Double.isInfinite(most)) return;
        if (rows == at.length) rows(2 * rows);
        kind[rows] = (byte) what;
        at[rows] = index;
        sign[rows] = side;
        limit[rows] = most;
        give[rows] = loose;
        rows++;
    }

    void between(int what, int tick, int axis, double low, double high) {
        between(what, tick, axis, low, high, 1.0, 1.0);
    }

    void between(int what, int tick, int axis, double low, double high, double looseLow, double looseHigh) {
        if (set && tick == 0 && (what == PLACE || what == SPEED)) return;
        int index = 2 * tick + axis;
        boolean held = tick == 0 ? what == PLACE || what == SPEED : what == PLACE && !Double.isNaN(stop[index - 2]);
        double spare = held ? 0.0 : Math.min(margin, 0.25 * (high - low));
        row(what, index, 1.0, high - spare * looseHigh, looseHigh);
        row(what, index, -1.0, -low - spare * looseLow, looseLow);
    }

    void drift(int tick, int axis, double low, double high) {
        int index = 2 * tick + axis;
        value[DRIFT][index] = 0.5 * (low + high);
        drifts[index] = high - low > 1.0e-12;
        boxLow[2 * index] = low;
        boxHigh[2 * index] = high;
        if (!drifts[index]) return;
        row(DRIFT, index, 1.0, high, 0.0);
        row(DRIFT, index, -1.0, -low, 0.0);
    }

    void creep(int tick, int axis, double low, double high) {
        int index = 2 * tick + axis;
        value[CREEP][index] = 0.5 * (low + high);
        creeps[index] = high - low > 1.0e-12;
        boxLow[2 * index + 1] = low;
        boxHigh[2 * index + 1] = high;
        if (!creeps[index]) return;
        row(CREEP, index, 1.0, high, 0.0);
        row(CREEP, index, -1.0, -low, 0.0);
    }

    void mix(int tick, int axis, double low, double high) {
        int index = 2 * tick + axis;
        mix[2 * index] = high / (high - low);
        mix[2 * index + 1] = -low / (high - low);
        row(MIX, index, 1.0, -mix[2 * index] * low, 1.0);
        row(MIX, index, -1.0, mix[2 * index + 1] * high, 1.0);
    }

    void tilt(int tick, int axis, int edge, boolean top, double slope, double rest) {
        int index = 2 * tick + axis;
        if (!drifts[index]) return;
        double side = top ? 1.0 : -1.0;
        tilt[2 * (TILTS * index + edge) + (top ? 0 : 1)] = slope - carry[index];
        row(TILT + edge, index, side, side * rest, 1.0);
        tilted = true;
    }

    private double lean(int r) {
        if (packed) return leans[r];
        return tilt[2 * (TILTS * at[r] + kind[r] - TILT) + (sign[r] > 0.0 ? 0 : 1)];
    }

    private double leant(int r, double[][] by) {
        return by[DRIFT][at[r]] - lean(r) * by[SPEED][at[r]];
    }

    private void press(int r, double by) {
        pull[DRIFT][at[r]] += by;
        pull[SPEED][at[r]] -= lean(r) * by;
    }

    private double slope(int r) {
        if (packed) return leans[r];
        return mix[2 * at[r] + (sign[r] > 0.0 ? 0 : 1)];
    }

    private double mixed(int r, double[][] by) {
        return by[CREEP][at[r]] - slope(r) * by[MOVE][at[r]];
    }

    void ring(int tick, double angle, double least) {
        ringX[tick] = StrictMath.cos(angle);
        ringZ[tick] = StrictMath.sin(angle);
        ring[tick] = least;
        row(RING, tick, -1.0, -least, 0.0);
    }

    void end(double[] weight, int from, double most) {
        cut(ticks, weight, from, most);
    }

    void cut(int tick, double[] weight, int from, double most) {
        cut(tick, weight, from, most, 1.0);
    }

    void cut(int tick, double[] weight, int from, double most, double loose) {
        if (set && tick == 0) return;
        if (ends == endTick.length) {
            endRow = Arrays.copyOf(endRow, 2 * endRow.length);
            endTick = Arrays.copyOf(endTick, 2 * ends);
        }
        endTick[ends] = tick;
        System.arraycopy(weight, from, endRow, 4 * ends, 4);
        row(END, ends++, 1.0, most, loose);
    }

    private double endValue(int e, double[] place, double[] speed) {
        int i = 4 * e;
        int t = 2 * endTick[e];
        return endRow[i] * place[t] + endRow[i + 1] * place[t + 1] + endRow[i + 2] * speed[t] + endRow[i + 3] * speed[t + 1];
    }

    private void follow() {
        double x = startX;
        double z = startZ;
        double vx = startVx;
        double vz = startVz;
        for (int t = 0; t < ticks; t++) {
            int i = 2 * t;
            value[PLACE][i] = x;
            value[PLACE][i + 1] = z;
            value[SPEED][i] = vx;
            value[SPEED][i + 1] = vz;
            double wx = carry[i] * vx + value[DRIFT][i] + thrust[i];
            double wz = carry[i + 1] * vz + value[DRIFT][i + 1] + thrust[i + 1];
            value[MOVE][i] = wx;
            value[MOVE][i + 1] = wz;
            value[WISH][i] = x + wx;
            value[WISH][i + 1] = z + wz;
            double goX = crept[i] ? value[CREEP][i] : wx;
            double goZ = crept[i + 1] ? value[CREEP][i + 1] : wz;
            value[LAND][i] = x + goX;
            value[LAND][i + 1] = z + goZ;
            value[HELD][i] = wx - goX;
            value[HELD][i + 1] = wz - goZ;
            boolean freeX = Double.isNaN(stop[i]);
            boolean freeZ = Double.isNaN(stop[i + 1]);
            x = freeX ? x + goX : stop[i];
            z = freeZ ? z + goZ : stop[i + 1];
            vx = freeX ? keep[i] * wx : 0.0;
            vz = freeZ ? keep[i + 1] * wz : 0.0;
        }
        value[PLACE][2 * ticks] = x;
        value[PLACE][2 * ticks + 1] = z;
        value[SPEED][2 * ticks] = vx;
        value[SPEED][2 * ticks + 1] = vz;
    }

    private void read(double[][] by, double[] go, double[] out) {
        for (int k = 0; k < KINDS; k++) {
            double[] v = by[k];
            for (int r = from[k]; r < from[k + 1]; r++) out[r] = v[at[r]];
        }
        for (int r = from[END]; r < from[END + 1]; r++) out[r] = endValue(at[r], by[PLACE], by[SPEED]);
        for (int r = from[RING]; r < from[RING + 1]; r++) out[r] = along(at[r], go);
        for (int r = from[MIX]; r < from[MIX + 1]; r++) out[r] = mixed(r, by);
        for (int r = from[TILT]; r < rows; r++) out[r] = leant(r, by);
    }

    private void tug(double[] by) {
        for (int k = 0; k < KINDS; k++) {
            double[] p = pull[k];
            for (int r = from[k]; r < from[k + 1]; r++) p[at[r]] += sign[r] * by[r];
        }
        for (int r = from[MIX]; r < from[MIX + 1]; r++) drag(r, sign[r] * by[r]);
        for (int r = from[TILT]; r < rows; r++) press(r, sign[r] * by[r]);
    }

    private double along(int t, double[] by) {
        return ringX[t] * by[2 * t] + ringZ[t] * by[2 * t + 1];
    }

    private double worst() {
        read(value, thrust, gap);
        double most = Double.NEGATIVE_INFINITY;
        for (int r = 0; r < rows; r++) {
            gap[r] = sign[r] * gap[r] - limit[r];
            if (give[r] > 0.0) most = Math.max(most, give[r] == 1.0 ? gap[r] : gap[r] / give[r]);
        }
        return most;
    }

    double solve() {
        int all = rows;
        int left = spare();
        rowsSeen += all;
        rowsKept += left;
        Arrays.fill(from, 0);
        for (int k = 0; k < left; k++) from[kind[kept[k]] + 1]++;
        for (int k = 1; k < from.length; k++) from[k] += from[k - 1];
        for (int k = 0; k < left; k++) order[from[kind[kept[k]]]++] = kept[k];
        for (int k = from.length - 1; k > 0; k--) from[k] = from[k - 1];
        from[0] = 0;
        for (int k = 0; k < left; k++) {
            int r = order[k];
            otherAt[k] = at[r];
            otherKind[k] = kind[r];
            otherSign[k] = sign[r];
            otherLimit[k] = limit[r];
            otherGive[k] = give[r];
            if (kind[r] == MIX) leans[k] = slope(r);
            if (kind[r] >= TILT) leans[k] = lean(r);
        }
        swap(left);
        packed = true;
        double miss = search();
        packed = false;
        swap(all);
        if (proof.length < all) proof = new double[share.length];
        System.arraycopy(proof, 0, gap, 0, left);
        Arrays.fill(proof, 0, all, 0.0);
        for (int k = 0; k < left; k++) proof[order[k]] = gap[k];
        return miss;
    }

    private void swap(int count) {
        int[] a = at;
        at = otherAt;
        otherAt = a;
        byte[] b = kind;
        kind = otherKind;
        otherKind = b;
        double[] d = sign;
        sign = otherSign;
        otherSign = d;
        d = limit;
        limit = otherLimit;
        otherLimit = d;
        d = give;
        give = otherGive;
        otherGive = d;
        rows = count;
    }

    private void range(int what, int index, double low, double high) {
        rangeLow[what * (2 * ticks + 2) + index] = low;
        rangeHigh[what * (2 * ticks + 2) + index] = high;
    }

    private void ranges() {
        for (int axis = 0; axis < 2; axis++) {
            double low = axis == 0 ? startX : startZ;
            double high = low;
            double slow = axis == 0 ? startVx : startVz;
            double fast = slow;
            for (int t = 0; t < ticks; t++) {
                int i = 2 * t + axis;
                range(PLACE, i, low, high);
                range(SPEED, i, slow, fast);
                double least = Math.min(carry[i] * slow, carry[i] * fast) + boxLow[2 * i] - push[t];
                double most = Math.max(carry[i] * slow, carry[i] * fast) + boxHigh[2 * i] + push[t];
                double back = crept[i] ? boxLow[2 * i + 1] : least;
                double forth = crept[i] ? boxHigh[2 * i + 1] : most;
                range(MOVE, i, least, most);
                range(CREEP, i, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
                range(DRIFT, i, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
                range(WISH, i, low + least, high + most);
                range(LAND, i, low + back, high + forth);
                range(HELD, i, least - forth, most - back);
                boolean free = Double.isNaN(stop[i]);
                low = free ? low + back : stop[i];
                high = free ? high + forth : stop[i];
                slow = free ? keep[i] * least : 0.0;
                fast = free ? keep[i] * most : 0.0;
            }
            range(PLACE, 2 * ticks + axis, low, high);
            range(SPEED, 2 * ticks + axis, slow, fast);
        }
    }

    private int same(int what, int index) {
        if (index >= 2 * ticks || !Double.isNaN(stop[index])) return what * (2 * ticks + 2) + index;
        if (what == LAND || what == WISH && !crept[index]) return PLACE * (2 * ticks + 2) + index + 2;
        return what * (2 * ticks + 2) + index;
    }

    private int spare() {
        if (!SPARE) {
            for (int r = 0; r < rows; r++) kept[r] = r;
            return rows;
        }
        ranges();
        Arrays.fill(tightRow, 0, 2 * KINDS * (2 * ticks + 2), -1);
        for (int r = 0; r < rows; r++) {
            if (kind[r] >= KINDS || give[r] != 1.0) continue;
            int key = 2 * same(kind[r], at[r]) + (sign[r] > 0.0 ? 0 : 1);
            int had = tightRow[key];
            if (had < 0 || limit[r] < limit[had]) tightRow[key] = r;
        }
        int left = 0;
        for (int r = 0; r < rows; r++) {
            if (kind[r] < KINDS && kind[r] != DRIFT && kind[r] != CREEP && give[r] >= 0.0) {
                int i = kind[r] * (2 * ticks + 2) + at[r];
                if ((sign[r] > 0.0 ? rangeHigh[i] : -rangeLow[i]) < limit[r]) continue;
                int had = tightRow[2 * same(kind[r], at[r]) + (sign[r] > 0.0 ? 0 : 1)];
                if (give[r] >= 1.0 && had >= 0 && had != r && limit[had] <= limit[r]) continue;
            }
            kept[left++] = r;
        }
        return left;
    }

    private double search() {
        for (int t = 0; t < ticks; t++) {
            double out = Double.isNaN(ring[t]) ? 0.0 : 0.5 * (ring[t] + push[t]);
            thrust[2 * t] = out * ringX[t];
            thrust[2 * t + 1] = out * ringZ[t];
        }
        lower = Double.NEGATIVE_INFINITY;
        upper = Double.POSITIVE_INFINITY;
        follow();
        double most = worst();
        if (most == Double.NEGATIVE_INFINITY) {
            upper = lower = 0.0;
            return 0.0;
        }
        double loose = most + 0.1;
        double sum = 0.0;
        for (int r = 0; r < rows; r++) {
            slack[r] = give[r] * loose - gap[r];
            if (give[r] > 0.0) sum += give[r] / slack[r];
        }
        double centre = 1.0 / sum;
        for (int r = 0; r < rows; r++) share[r] = centre / slack[r];
        for (int t = 0; t < ticks; t++) {
            cone[CONE * t] = centre / push[t];
            cone[CONE * t + 1] = 0.0;
            cone[CONE * t + 2] = 0.0;
        }
        int pairs = rows + ticks;
        double now = most;
        double next = most;
        for (rounds = 0; rounds < ROUNDS; rounds++) {
            if (rounds > 0) now = next;
            if (now < upper) {
                upper = now;
                System.arraycopy(thrust, 0, best, 0, 2 * ticks);
            }
            double sure = bound(share);
            if (sure > lower) {
                lower = sure;
                double[] w = weights;
                weights = trialWeights;
                trialWeights = w;
                w = rest;
                rest = trialRest;
                trialRest = w;
                proof = hold(proof, share);
            }
            if (now <= 0.0 && (now <= -deep || now - lower <= -NEARLY * now) || lower > SURE && lower >= GOOD * upper || (deep == 0.0 || now <= 0.0 || upper > 0.0) && upper - lower <= CLOSE) break;
            for (int r = 0; r < rows; r++) {
                inverse[r] = 1.0 / slack[r];
                stiff[r] = share[r] * inverse[r];
                shareInverse[r] = 1.0 / Math.max(1.0e-290, share[r]);
            }
            weigh();
            scaling();
            factor();
            for (int k = 0; k < KINDS; k++) Arrays.fill(pull[k], 0, 2 * ticks + 2, 0.0);
            pullLoose();
            Arrays.fill(diskPull, 0, 2 * ticks, 0.0);
            run(second, thrustSecond, 1);
            read(second, thrustSecond, secondStep);
            double least = 0.0;
            for (int r = 0; r < rows; r++) least += give[r] * stiff[r] * (sign[r] * secondStep[r] - give[r]);
            double middle = 0.0;
            for (int r = 0; r < rows; r++) {
                middle += slack[r] * share[r];
                aim[r] = 0.0;
            }
            for (int t = 0; t < ticks; t++) {
                int c = CONE * t;
                middle += push[t] * cone[c] + thrust[2 * t] * cone[c + 1] + thrust[2 * t + 1] * cone[c + 2];
            }
            middle /= pairs;
            coneAim(0.0, false);
            double looseStep = direction(least);
            double forward = furthest();
            double steep = steepest();
            double after = 0.0;
            for (int r = 0; r < rows; r++) after += (slack[r] + forward * slackStep[r]) * (share[r] + steep * shareStep[r]);
            for (int t = 0; t < ticks; t++) {
                int c = CONE * t;
                after += push[t] * (cone[c] + steep * cone[c + 10])
                        + (thrust[2 * t] + forward * thrustFirst[2 * t]) * (cone[c + 1] + steep * cone[c + 11])
                        + (thrust[2 * t + 1] + forward * thrustFirst[2 * t + 1]) * (cone[c + 2] + steep * cone[c + 12]);
            }
            after /= pairs;
            double part = after / middle;
            double target = part * part * part * middle;
            for (int r = 0; r < rows; r++) aim[r] = target - slackStep[r] * shareStep[r];
            coneAim(target, true);
            looseStep = direction(least);
            forward = Math.min(1.0, BACK * furthest());
            steep = Math.min(1.0, BACK * steepest());
            loose += forward * looseStep;
            for (int i = 0; i < 2 * ticks; i++) {
                thrust[i] += forward * thrustFirst[i];
                value[DRIFT][i] += forward * first[DRIFT][i];
                value[CREEP][i] += forward * first[CREEP][i];
            }
            follow();
            next = worst();
            for (int r = 0; r < rows; r++) {
                slack[r] = Math.max(1.0e-300, give[r] * loose - gap[r]);
                share[r] += steep * shareStep[r];
            }
            for (int t = 0; t < ticks; t++) {
                int c = CONE * t;
                for (int k = 0; k < 3; k++) cone[c + k] += steep * cone[c + 10 + k];
            }
        }
        return Math.max(0.0, lower);
    }

    private void scaling() {
        for (int t = 0; t < ticks; t++) {
            int c = CONE * t;
            double a = push[t];
            double ux = thrust[2 * t];
            double uz = thrust[2 * t + 1];
            double z0 = cone[c];
            double z1 = cone[c + 1];
            double z2 = cone[c + 2];
            double u = Math.sqrt(ux * ux + uz * uz);
            double z = Math.sqrt(z1 * z1 + z2 * z2);
            double s = Math.sqrt((a - u) * (a + u));
            double q = Math.sqrt((z0 - z) * (z0 + z));
            double s0 = a / s;
            double s1 = ux / s;
            double s2 = uz / s;
            double q0 = z0 / q;
            double q1 = z1 / q;
            double q2 = z2 / q;
            double g = 0.5 / Math.sqrt(0.5 * (1.0 + s0 * q0 + s1 * q1 + s2 * q2));
            double w1 = g * (s1 - q1);
            double w2 = g * (s2 - q2);
            double w0 = Math.sqrt(1.0 + w1 * w1 + w2 * w2);
            double size = Math.sqrt(s / q);
            cone[c + 3] = w0;
            cone[c + 4] = w1;
            cone[c + 5] = w2;
            cone[c + 6] = size;
            double in = (w1 * z1 + w2 * z2) / (1.0 + w0) + z0;
            cone[c + 7] = size * (w0 * z0 + w1 * z1 + w2 * z2);
            cone[c + 8] = size * (z1 + w1 * in);
            cone[c + 9] = size * (z2 + w2 * in);
        }
    }

    private void coneAim(double target, boolean second) {
        for (int t = 0; t < ticks; t++) {
            int c = CONE * t;
            double l0 = cone[c + 7];
            double l1 = cone[c + 8];
            double l2 = cone[c + 9];
            double r0 = target - l0 * l0 - l1 * l1 - l2 * l2;
            double r1 = -2.0 * l0 * l1;
            double r2 = -2.0 * l0 * l2;
            double w0 = cone[c + 3];
            double w1 = cone[c + 4];
            double w2 = cone[c + 5];
            double size = cone[c + 6];
            if (second) {
                double dx = thrustFirst[2 * t];
                double dz = thrustFirst[2 * t + 1];
                double wd = w1 * dx + w2 * dz;
                double a0 = -wd / size;
                double a1 = (dx + w1 * wd / (1.0 + w0)) / size;
                double a2 = (dz + w2 * wd / (1.0 + w0)) / size;
                double z0 = cone[c + 10];
                double z1 = cone[c + 11];
                double z2 = cone[c + 12];
                double in = (w1 * z1 + w2 * z2) / (1.0 + w0) + z0;
                double b0 = size * (w0 * z0 + w1 * z1 + w2 * z2);
                double b1 = size * (z1 + w1 * in);
                double b2 = size * (z2 + w2 * in);
                r0 -= a0 * b0 + a1 * b1 + a2 * b2;
                r1 -= a0 * b1 + b0 * a1;
                r2 -= a0 * b2 + b0 * a2;
            }
            double l = Math.sqrt(l1 * l1 + l2 * l2);
            double det = (l0 - l) * (l0 + l);
            double y0 = (l0 * r0 - l1 * r1 - l2 * r2) / det;
            double y1 = (r1 - l1 * y0) / l0;
            double y2 = (r2 - l2 * y0) / l0;
            double wy = w1 * y1 + w2 * y2;
            double in = wy / (1.0 + w0) - y0;
            cone[c + 13] = (w0 * y0 - wy) / size;
            cone[c + 14] = (y1 + w1 * in) / size;
            cone[c + 15] = (y2 + w2 * in) / size;
            diskPull[2 * t] = -(cone[c + 1] + cone[c + 14]);
            diskPull[2 * t + 1] = -(cone[c + 2] + cone[c + 15]);
        }
    }

    private void coneStep() {
        for (int t = 0; t < ticks; t++) {
            int c = CONE * t;
            double base = 1.0 / (cone[c + 6] * cone[c + 6]);
            double w0 = cone[c + 3];
            double w1 = cone[c + 4];
            double w2 = cone[c + 5];
            double dx = thrustFirst[2 * t];
            double dz = thrustFirst[2 * t + 1];
            double wd = 2.0 * (w1 * dx + w2 * dz);
            cone[c + 10] = cone[c + 13] + base * w0 * wd;
            cone[c + 11] = cone[c + 14] - base * (dx + w1 * wd);
            cone[c + 12] = cone[c + 15] - base * (dz + w2 * wd);
        }
    }

    private static double exit(double a, double b, double c) {
        if (c <= 0.0) return 0.0;
        if (b >= 0.0 && a >= 0.0) return Double.POSITIVE_INFINITY;
        double under = b * b - a * c;
        if (under < 0.0) return Double.POSITIVE_INFINITY;
        double root = Math.sqrt(under);
        if (b < 0.0) return c / (root - b);
        return (b + root) / -a;
    }

    private double[] hold(double[] into, double[] from) {
        double[] out = into.length < rows ? new double[from.length] : into;
        System.arraycopy(from, 0, out, 0, rows);
        return out;
    }

    void recall() {
        if (oldKind.length < rows) {
            oldKind = new byte[kind.length];
            oldAt = new int[kind.length];
            oldSign = new double[kind.length];
            oldShare = new double[kind.length];
            next = new int[kind.length];
        }
        System.arraycopy(kind, 0, oldKind, 0, rows);
        System.arraycopy(at, 0, oldAt, 0, rows);
        System.arraycopy(sign, 0, oldSign, 0, rows);
        System.arraycopy(proof, 0, oldShare, 0, rows);
        oldRows = rows;
        oldEnd = Arrays.copyOf(endRow, 4 * ends);
        oldTick = Arrays.copyOf(endTick, ends);
        oldEndCount = 0;
        for (int r = 0; r < rows; r++) {
            if (kind[r] != END) continue;
            if (oldEndCount == oldEnds.length) oldEnds = Arrays.copyOf(oldEnds, 2 * oldEndCount);
            oldEnds[oldEndCount++] = r;
        }
    }

    private int key(int what, int index, double side) {
        return 2 * (what * (2 * ticks + 2) + index) + (side > 0.0 ? 1 : 0);
    }

    void lend(int tick, double[] from, double[] to) {
        next:
        for (int n = 0; n < oldEndCount; n++) {
            int o = oldEnds[n];
            if (oldTick[oldAt[o]] != tick) continue;
            int j = 4 * oldAt[o];
            for (int i = 0; i < 4; i++) if (oldEnd[j + i] != from[i]) continue next;
            System.arraycopy(to, 0, oldEnd, j, 4);
            return;
        }
    }

    boolean again(double least) {
        int keys = 2 * (TILT + TILTS) * (2 * ticks + 2);
        if (head.length < keys) head = new int[2 * keys];
        Arrays.fill(head, 0, keys, -1);
        for (int r = oldRows - 1; r >= 0; r--) {
            if (oldKind[r] == END) continue;
            int k = key(oldKind[r], oldAt[r], oldSign[r]);
            next[r] = head[k];
            head[k] = r;
        }
        double sum = 0.0;
        for (int r = 0; r < rows; r++) {
            share[r] = 0.0;
            if (kind[r] == END) {
                int i = 4 * at[r];
                for (int n = 0; n < oldEndCount; n++) {
                    int o = oldEnds[n];
                    if (oldTick[oldAt[o]] != endTick[at[r]]) continue;
                    int j = 4 * oldAt[o];
                    if (endRow[i] != oldEnd[j] || endRow[i + 1] != oldEnd[j + 1] || endRow[i + 2] != oldEnd[j + 2] || endRow[i + 3] != oldEnd[j + 3]) continue;
                    share[r] = oldShare[o];
                    break;
                }
            } else {
                int k = key(kind[r], at[r], sign[r]);
                if (head[k] >= 0) {
                    share[r] = oldShare[head[k]];
                    head[k] = next[head[k]];
                }
            }
            sum += give[r] * share[r];
        }
        if (!(sum > 0.0)) return false;
        double sure = bound(share);
        if (!(sure > least)) return false;
        lower = sure;
        double[] w = weights;
        weights = trialWeights;
        trialWeights = w;
        w = rest;
        rest = trialRest;
        trialRest = w;
        proof = hold(proof, share);
        return true;
    }

    private void weigh() {
        for (int k = 0; k < KINDS; k++) Arrays.fill(bend[k], 0, 2 * ticks + 2, 0.0);
        Arrays.fill(ringBend, 0, ticks, 0.0);
        Arrays.fill(mixGo, 0, 2 * ticks, 0.0);
        Arrays.fill(mixCross, 0, 2 * ticks, 0.0);
        Arrays.fill(mixMove, 0, 2 * ticks, 0.0);
        if (tilted) Arrays.fill(tiltCross, 0, 2 * ticks, 0.0);
        if (tilted) Arrays.fill(tiltMove, 0, 2 * ticks, 0.0);
        for (int k = 0; k < KINDS; k++) {
            double[] b = bend[k];
            for (int r = from[k]; r < from[k + 1]; r++) b[at[r]] += stiff[r];
        }
        for (int r = from[RING]; r < from[RING + 1]; r++) ringBend[at[r]] += stiff[r];
        for (int r = from[MIX]; r < from[MIX + 1]; r++) {
            double w = stiff[r];
            double a = slope(r);
            mixGo[at[r]] += w;
            mixCross[at[r]] += w * a;
            mixMove[at[r]] += w * a * a;
        }
        for (int r = from[TILT]; r < rows; r++) {
            double w = stiff[r];
            double a = lean(r);
            bend[DRIFT][at[r]] += w;
            tiltCross[at[r]] += w * a;
            tiltMove[at[r]] += w * a * a;
        }
        if (!tilted) return;
        for (int i = 0; i < 2 * ticks; i++) {
            bent[i] = 0.0;
            if (tiltMove[i] == 0.0) continue;
            bent[i] = tiltCross[i] / bend[DRIFT][i];
            bend[SPEED][i] += tiltMove[i] - tiltCross[i] * bent[i];
        }
    }

    private void pullLoose() {
        for (int r = 0; r < rows; r++) aim[r] = -give[r] * stiff[r];
        tug(aim);
    }

    private void drag(int r, double by) {
        pull[CREEP][at[r]] += by;
        pull[MOVE][at[r]] -= slope(r) * by;
    }

    private double direction(double least) {
        for (int k = 0; k < KINDS; k++) Arrays.fill(pull[k], 0, 2 * ticks + 2, 0.0);
        double have = 0.0;
        for (int r = 0; r < rows; r++) {
            slackStep[r] = aim[r] * inverse[r];
            have += give[r] * slackStep[r];
        }
        tug(slackStep);
        for (int r = from[RING]; r < from[RING + 1]; r++) {
            double p = sign[r] * slackStep[r];
            diskPull[2 * at[r]] += p * ringX[at[r]];
            diskPull[2 * at[r] + 1] += p * ringZ[at[r]];
        }
        run(first, thrustFirst, 0);
        read(first, thrustFirst, firstStep);
        for (int r = 0; r < rows; r++) have += give[r] * stiff[r] * sign[r] * firstStep[r];
        double looseStep = (1.0 - have) / least;
        for (int i = 0; i < 2 * ticks; i++) {
            first[DRIFT][i] += looseStep * second[DRIFT][i];
            first[CREEP][i] += looseStep * second[CREEP][i];
            thrustFirst[i] += looseStep * thrustSecond[i];
        }
        for (int r = 0; r < rows; r++) {
            slackStep[r] = give[r] * looseStep - sign[r] * (firstStep[r] + looseStep * secondStep[r]);
            shareStep[r] = (aim[r] - share[r] * slackStep[r]) * inverse[r] - share[r];
        }
        coneStep();
        return looseStep;
    }

    private double furthest() {
        double most = 1.0 / BACK;
        double fast = 0.0;
        for (int r = 0; r < rows; r++) fast = Math.max(fast, -slackStep[r] * inverse[r]);
        if (fast > 0.0) most = Math.min(most, 1.0 / fast);
        for (int t = 0; t < ticks; t++) {
            double ux = thrust[2 * t];
            double uz = thrust[2 * t + 1];
            double dx = thrustFirst[2 * t];
            double dz = thrustFirst[2 * t + 1];
            double u = Math.sqrt(ux * ux + uz * uz);
            most = Math.min(most, exit(-dx * dx - dz * dz, -ux * dx - uz * dz, (push[t] - u) * (push[t] + u)));
        }
        return most;
    }

    private double steepest() {
        double most = 1.0 / BACK;
        double fast = 0.0;
        for (int r = 0; r < rows; r++) fast = Math.max(fast, -shareStep[r] * shareInverse[r]);
        if (fast > 0.0) most = Math.min(most, 1.0 / fast);
        for (int t = 0; t < ticks; t++) {
            int c = CONE * t;
            double z1 = cone[c + 1];
            double z2 = cone[c + 2];
            double d0 = cone[c + 10];
            double d1 = cone[c + 11];
            double d2 = cone[c + 12];
            double z = Math.sqrt(z1 * z1 + z2 * z2);
            most = Math.min(most, exit(d0 * d0 - d1 * d1 - d2 * d2, cone[c] * d0 - z1 * d1 - z2 * d2, (cone[c] - z) * (cone[c] + z)));
            if (d0 < 0.0) most = Math.min(most, -cone[c] / d0);
        }
        return most;
    }

    private static final int FACTOR = 44;
    private static final int VECTOR = 8;

    private void factor() {
        int last = 2 * ticks;
        double xx = bend[PLACE][last];
        double xz = 0.0;
        double zz = bend[PLACE][last + 1];
        double xa = 0.0;
        double xb = 0.0;
        double za = 0.0;
        double zb = 0.0;
        double aa = bend[SPEED][last];
        double ab = 0.0;
        double bb = bend[SPEED][last + 1];
        Arrays.fill(cutBend, 0, 10 * ticks + 10, 0.0);
        for (int r = from[END]; r < from[END + 1]; r++) {
            double w = stiff[r];
            int i = 4 * at[r];
            int c = 10 * endTick[at[r]];
            double e0 = endRow[i];
            double e1 = endRow[i + 1];
            double e2 = endRow[i + 2];
            double e3 = endRow[i + 3];
            cutBend[c] += w * e0 * e0;
            cutBend[c + 1] += w * e0 * e1;
            cutBend[c + 2] += w * e1 * e1;
            cutBend[c + 3] += w * e0 * e2;
            cutBend[c + 4] += w * e0 * e3;
            cutBend[c + 5] += w * e1 * e2;
            cutBend[c + 6] += w * e1 * e3;
            cutBend[c + 7] += w * e2 * e2;
            cutBend[c + 8] += w * e2 * e3;
            cutBend[c + 9] += w * e3 * e3;
        }
        int end = 10 * ticks;
        xx += cutBend[end];
        xz += cutBend[end + 1];
        zz += cutBend[end + 2];
        xa += cutBend[end + 3];
        xb += cutBend[end + 4];
        za += cutBend[end + 5];
        zb += cutBend[end + 6];
        aa += cutBend[end + 7];
        ab += cutBend[end + 8];
        bb += cutBend[end + 9];
        for (int t = ticks - 1; t >= 0; t--) {
            int i = 2 * t;
            int k = FACTOR * t;
            boolean freeX = Double.isNaN(stop[i]);
            boolean freeZ = Double.isNaN(stop[i + 1]);
            double kx = freeX ? keep[i] : 0.0;
            double kz = freeZ ? keep[i + 1] : 0.0;
            double axx = freeX ? xx + bend[LAND][i] : 0.0;
            double axz = freeX && freeZ ? xz : 0.0;
            double azz = freeZ ? zz + bend[LAND][i + 1] : 0.0;
            double bxx = freeX ? xa * kx : 0.0;
            double bxz = freeX ? xb * kz : 0.0;
            double bzx = freeZ ? za * kx : 0.0;
            double bzz = freeZ ? zb * kz : 0.0;
            double cxx = kx * aa * kx;
            double cxz = kx * ab * kz;
            double czz = kz * bb * kz;
            double qx = bend[WISH][i];
            double qz = bend[WISH][i + 1];
            double pxx;
            double pxz;
            double pzz;
            double mxx;
            double mxz;
            double mzx;
            double mzz;
            double wxx;
            double wxz;
            double wzz;
            if (crept[i] || crept[i + 1]) {
                double gxx = 0.0;
                double gxz = 0.0;
                double gzz = 0.0;
                boolean gx = freeX && crept[i] && creeps[i];
                boolean gz = freeZ && crept[i + 1] && creeps[i + 1];
                double rx = crept[i] ? bend[HELD][i] : 0.0;
                double rz = crept[i + 1] ? bend[HELD][i + 1] : 0.0;
                double hx = axx + bend[CREEP][i] + rx + mixGo[i];
                double hz = azz + bend[CREEP][i + 1] + rz + mixGo[i + 1];
                if (gx && gz) {
                    double det = hx * hz - axz * axz;
                    gxx = hz / det;
                    gxz = -axz / det;
                    gzz = hx / det;
                } else if (gx) {
                    gxx = 1.0 / hx;
                } else if (gz) {
                    gzz = 1.0 / hz;
                }
                double goX = crept[i] ? 0.0 : 1.0;
                double goZ = crept[i + 1] ? 0.0 : 1.0;
                double exx = bxx + axx * goX;
                double exz = bxz + axz * goZ;
                double ezx = bzx + axz * goX;
                double ezz = bzz + azz * goZ;
                double vxx = exx - rx - mixCross[i];
                double vzz = ezz - rz - mixCross[i + 1];
                double lxx = gxx * axx + gxz * axz;
                double lxz = gxx * axz + gxz * azz;
                double lzz = gxz * axz + gzz * azz;
                double lzx = gxz * axx + gzz * axz;
                double nxx = gxx * vxx + gxz * ezx;
                double nxz = gxx * exz + gxz * vzz;
                double nzx = gxz * vxx + gzz * ezx;
                double nzz = gxz * exz + gzz * vzz;
                pxx = axx - axx * lxx - axz * lzx + qx;
                pxz = axz - axx * lxz - axz * lzz;
                pzz = azz - axz * lxz - azz * lzz + qz;
                mxx = exx - axx * nxx - axz * nzx + qx;
                mxz = exz - axx * nxz - axz * nzz;
                mzx = ezx - axz * nxx - azz * nzx;
                mzz = ezz - axz * nxz - azz * nzz + qz;
                wxx = cxx + goX * (axx + 2.0 * bxx) + rx + mixMove[i] - vxx * nxx - ezx * nzx + qx;
                wxz = cxz + goX * axz * goZ + goX * bxz + bzx * goZ - vxx * nxz - ezx * nzz;
                wzz = czz + goZ * (azz + 2.0 * bzz) + rz + mixMove[i + 1] - exz * nxz - vzz * nzz + qz;
                f[k + 26] = gxx;
                f[k + 27] = gxz;
                f[k + 28] = gzz;
                f[k + 29] = axx;
                f[k + 30] = axz;
                f[k + 31] = azz;
                f[k + 32] = vxx;
                f[k + 33] = exz;
                f[k + 34] = ezx;
                f[k + 35] = vzz;
            } else {
                pxx = axx + qx;
                pxz = axz;
                pzz = azz + qz;
                mxx = pxx + bxx;
                mxz = pxz + bxz;
                mzx = pxz + bzx;
                mzz = pzz + bzz;
                wxx = pxx + 2.0 * bxx + cxx;
                wxz = pxz + bxz + bzx + cxz;
                wzz = pzz + 2.0 * bzz + czz;
            }
            wxx += bend[MOVE][i];
            wzz += bend[MOVE][i + 1];
            double base = 1.0 / (cone[CONE * t + 6] * cone[CONE * t + 6]);
            double c1 = cone[CONE * t + 4];
            double c2 = cone[CONE * t + 5];
            double hxx = base * (1.0 + 2.0 * c1 * c1);
            double hxz = 2.0 * base * c1 * c2;
            double hzz = base * (1.0 + 2.0 * c2 * c2);
            double det = base * base * (1.0 + 2.0 * (c1 * c1 + c2 * c2));
            if (ringBend[t] > 0.0) {
                double w = ringBend[t];
                det += w * (ringX[t] * ringX[t] * hzz - 2.0 * ringX[t] * ringZ[t] * hxz + ringZ[t] * ringZ[t] * hxx);
                hxx += w * ringX[t] * ringX[t];
                hxz += w * ringX[t] * ringZ[t];
                hzz += w * ringZ[t] * ringZ[t];
            }
            double ixx = hzz / det;
            double ixz = -hxz / det;
            double izz = hxx / det;
            f[k] = ixx;
            f[k + 1] = ixz;
            f[k + 2] = izz;
            if (drifts[i] || drifts[i + 1]) {
                double jx = ixx + (drifts[i] ? 1.0 / bend[DRIFT][i] : 0.0);
                double jz = izz + (drifts[i + 1] ? 1.0 / bend[DRIFT][i + 1] : 0.0);
                double d = jx * jz - ixz * ixz;
                hxx = jz / d;
                hxz = -ixz / d;
                hzz = jx / d;
            }
            f[k + 3] = hxx;
            f[k + 4] = hxz;
            f[k + 5] = hzz;
            double sxx = wxx + hxx;
            double sxz = wxz + hxz;
            double szz = wzz + hzz;
            double sd = sxx * szz - sxz * sxz;
            double txx = szz / sd;
            double txz = -sxz / sd;
            double tzz = sxx / sd;
            f[k + 6] = txx;
            f[k + 7] = txz;
            f[k + 8] = tzz;
            double gxx = txx * mxx + txz * mxz;
            double gxz = txx * mzx + txz * mzz;
            double gzx = txz * mxx + tzz * mxz;
            double gzz = txz * mzx + tzz * mzz;
            double dx = carry[i] + bent[i];
            double dz = carry[i + 1] + bent[i + 1];
            double oxx = txx * hxx + txz * hxz;
            double oxz = txx * hxz + txz * hzz;
            double ozx = txz * hxx + tzz * hxz;
            double ozz = txz * hxz + tzz * hzz;
            f[k + 9] = gxx;
            f[k + 10] = gxz;
            f[k + 11] = gzx;
            f[k + 12] = gzz;
            f[k + 13] = (1.0 - oxx) * dx;
            f[k + 14] = -oxz * dz;
            f[k + 15] = -ozx * dx;
            f[k + 16] = (1.0 - ozz) * dz;
            f[k + 17] = oxx;
            f[k + 18] = oxz;
            f[k + 19] = ozx;
            f[k + 20] = ozz;
            f[k + 21] = mxx;
            f[k + 22] = mxz;
            f[k + 23] = mzx;
            f[k + 24] = mzz;
            xx = pxx - mxx * gxx - mxz * gzx + bend[PLACE][i];
            xz = pxz - mxx * gxz - mxz * gzz;
            zz = pzz - mzx * gxz - mzz * gzz + bend[PLACE][i + 1];
            xa = (mxx * oxx + mxz * ozx) * dx;
            xb = (mxx * oxz + mxz * ozz) * dz;
            za = (mzx * oxx + mzz * ozx) * dx;
            zb = (mzx * oxz + mzz * ozz) * dz;
            aa = dx * (wxx * oxx + wxz * ozx) * dx + bend[SPEED][i];
            ab = dx * (wxx * oxz + wxz * ozz) * dz;
            bb = dz * (wxz * oxz + wzz * ozz) * dz + bend[SPEED][i + 1];
            if (ends > 0) {
                int c = 10 * t;
                xx += cutBend[c];
                xz += cutBend[c + 1];
                zz += cutBend[c + 2];
                xa += cutBend[c + 3];
                xb += cutBend[c + 4];
                za += cutBend[c + 5];
                zb += cutBend[c + 6];
                aa += cutBend[c + 7];
                ab += cutBend[c + 8];
                bb += cutBend[c + 9];
            }
        }
    }

    private void run(double[][] out, double[] outThrust, int loose) {
        int last = 2 * ticks;
        double px = pull[PLACE][last];
        double pz = pull[PLACE][last + 1];
        double vx = pull[SPEED][last];
        double vz = pull[SPEED][last + 1];
        Arrays.fill(cutPull, 0, 4 * ticks + 4, 0.0);
        for (int r = from[END]; r < from[END + 1]; r++) {
            double p = loose == 1 ? -give[r] * stiff[r] : aim[r] * inverse[r];
            int i = 4 * at[r];
            int c = 4 * endTick[at[r]];
            for (int a = 0; a < 4; a++) cutPull[c + a] += p * endRow[i + a];
        }
        px += cutPull[4 * ticks];
        pz += cutPull[4 * ticks + 1];
        vx += cutPull[4 * ticks + 2];
        vz += cutPull[4 * ticks + 3];
        for (int t = ticks - 1; t >= 0; t--) {
            int i = 2 * t;
            int k = FACTOR * t;
            int v = VECTOR * t;
            boolean freeX = Double.isNaN(stop[i]);
            boolean freeZ = Double.isNaN(stop[i + 1]);
            double ax = freeX ? px + pull[LAND][i] : 0.0;
            double az = freeZ ? pz + pull[LAND][i + 1] : 0.0;
            double bx = freeX ? keep[i] * vx : 0.0;
            double bz = freeZ ? keep[i + 1] * vz : 0.0;
            double qx = pull[WISH][i];
            double qz = pull[WISH][i + 1];
            double mx;
            double mz;
            double wx;
            double wz;
            if (crept[i] || crept[i + 1]) {
                double hx = ax + pull[CREEP][i] - pull[HELD][i];
                double hz = az + pull[CREEP][i + 1] - pull[HELD][i + 1];
                double gx = f[k + 26] * hx + f[k + 27] * hz;
                double gz = f[k + 27] * hx + f[k + 28] * hz;
                vec[v + 6] = gx;
                vec[v + 7] = gz;
                mx = ax - f[k + 29] * gx - f[k + 30] * gz + qx;
                mz = az - f[k + 30] * gx - f[k + 31] * gz + qz;
                wx = bx + (crept[i] ? pull[HELD][i] : ax) - f[k + 32] * gx - f[k + 34] * gz + qx;
                wz = bz + (crept[i + 1] ? pull[HELD][i + 1] : az) - f[k + 33] * gx - f[k + 35] * gz + qz;
            } else {
                mx = ax + qx;
                mz = az + qz;
                wx = mx + bx;
                wz = mz + bz;
            }
            wx += pull[MOVE][i];
            wz += pull[MOVE][i + 1];
            double ux = f[k] * diskPull[i] + f[k + 1] * diskPull[i + 1];
            double uz = f[k + 1] * diskPull[i] + f[k + 2] * diskPull[i + 1];
            vec[v] = ux;
            vec[v + 1] = uz;
            if (drifts[i]) ux += pull[DRIFT][i] / bend[DRIFT][i];
            if (drifts[i + 1]) uz += pull[DRIFT][i + 1] / bend[DRIFT][i + 1];
            double rx = f[k + 3] * ux + f[k + 4] * uz;
            double rz = f[k + 4] * ux + f[k + 5] * uz;
            vec[v + 2] = rx;
            vec[v + 3] = rz;
            double sx = wx + rx;
            double sz = wz + rz;
            double tx = f[k + 6] * sx + f[k + 7] * sz;
            double tz = f[k + 7] * sx + f[k + 8] * sz;
            vec[v + 4] = tx;
            vec[v + 5] = tz;
            px = mx - f[k + 21] * tx - f[k + 22] * tz + pull[PLACE][i] + cutPull[4 * t];
            pz = mz - f[k + 23] * tx - f[k + 24] * tz + pull[PLACE][i + 1] + cutPull[4 * t + 1];
            vx = (carry[i] + bent[i]) * (f[k + 3] * tx + f[k + 4] * tz - rx) + pull[SPEED][i] + bent[i] * pull[DRIFT][i] + cutPull[4 * t + 2];
            vz = (carry[i + 1] + bent[i + 1]) * (f[k + 4] * tx + f[k + 5] * tz - rz) + pull[SPEED][i + 1] + bent[i + 1] * pull[DRIFT][i + 1] + cutPull[4 * t + 3];
        }
        double x = 0.0;
        double z = 0.0;
        vx = 0.0;
        vz = 0.0;
        for (int t = 0; t < ticks; t++) {
            int i = 2 * t;
            int k = FACTOR * t;
            int v = VECTOR * t;
            out[PLACE][i] = x;
            out[PLACE][i + 1] = z;
            out[SPEED][i] = vx;
            out[SPEED][i + 1] = vz;
            double rx = -(f[k + 9] * x + f[k + 10] * z + f[k + 13] * vx + f[k + 14] * vz + vec[v + 4]);
            double rz = -(f[k + 11] * x + f[k + 12] * z + f[k + 15] * vx + f[k + 16] * vz + vec[v + 5]);
            double fx = f[k + 3] * rx + f[k + 4] * rz + vec[v + 2];
            double fz = f[k + 4] * rx + f[k + 5] * rz + vec[v + 3];
            outThrust[i] = f[k] * fx + f[k + 1] * fz - vec[v];
            outThrust[i + 1] = f[k + 1] * fx + f[k + 2] * fz - vec[v + 1];
            out[DRIFT][i] = drifts[i] ? (fx - pull[DRIFT][i]) / bend[DRIFT][i] + bent[i] * vx : 0.0;
            out[DRIFT][i + 1] = drifts[i + 1] ? (fz - pull[DRIFT][i + 1]) / bend[DRIFT][i + 1] + bent[i + 1] * vz : 0.0;
            double wx = (carry[i] + bent[i]) * vx + rx;
            double wz = (carry[i + 1] + bent[i + 1]) * vz + rz;
            out[MOVE][i] = wx;
            out[MOVE][i + 1] = wz;
            out[WISH][i] = x + wx;
            out[WISH][i + 1] = z + wz;
            double goX = wx;
            double goZ = wz;
            if (crept[i] || crept[i + 1]) {
                double hx = f[k + 29] * x + f[k + 30] * z + f[k + 32] * wx + f[k + 33] * wz;
                double hz = f[k + 30] * x + f[k + 31] * z + f[k + 34] * wx + f[k + 35] * wz;
                if (crept[i]) goX = -(f[k + 26] * hx + f[k + 27] * hz) - vec[v + 6];
                if (crept[i + 1]) goZ = -(f[k + 27] * hx + f[k + 28] * hz) - vec[v + 7];
                out[CREEP][i] = goX;
                out[CREEP][i + 1] = goZ;
            }
            out[LAND][i] = x + goX;
            out[LAND][i + 1] = z + goZ;
            out[HELD][i] = wx - goX;
            out[HELD][i + 1] = wz - goZ;
            boolean freeX = Double.isNaN(stop[i]);
            boolean freeZ = Double.isNaN(stop[i + 1]);
            x = freeX ? x + goX : 0.0;
            z = freeZ ? z + goZ : 0.0;
            vx = freeX ? keep[i] * wx : 0.0;
            vz = freeZ ? keep[i + 1] * wz : 0.0;
        }
        out[PLACE][last] = x;
        out[PLACE][last + 1] = z;
        out[SPEED][last] = vx;
        out[SPEED][last + 1] = vz;
    }

    double part(int r) {
        double sum = 0.0;
        for (int k = 0; k < rows; k++) sum += give[k] * proof[k];
        return proof[r] / sum;
    }

    int rows() {
        return rows;
    }

    private void load(int r, double w, double[] cost) {
        if (kind[r] == END) {
            int i = 4 * at[r];
            int c = 4 * endTick[at[r]];
            for (int a = 0; a < 4; a++) cutPull[c + a] += w * endRow[i + a];
            cost[endTick[at[r]]] -= w * limit[r];
            return;
        }
        if (kind[r] == MIX) drag(r, sign[r] * w);
        else if (kind[r] >= TILT) press(r, sign[r] * w);
        else pull[kind[r]][at[r]] += sign[r] * w;
        cost[at[r] >> 1] -= w * limit[r];
    }

    private double bound(double[] by) {
        double sum = 0.0;
        for (int r = 0; r < rows; r++) sum += give[r] * by[r];
        for (int k = 0; k <= DRIFT; k++) Arrays.fill(pull[k], 0, 2 * ticks + 2, 0.0);
        Arrays.fill(pull[CREEP], 0, 2 * ticks + 2, 0.0);
        double flat = 0.0;
        int last = 2 * ticks;
        double px = 0.0;
        double pz = 0.0;
        double vx = 0.0;
        double vz = 0.0;
        double[] cost = vec;
        Arrays.fill(cost, 0, ticks + 1, 0.0);
        Arrays.fill(cutPull, 0, 4 * ticks + 4, 0.0);
        if (packed) {
            double scale = 1.0 / sum;
            for (int k = 0; k <= HELD; k++) {
                double[] p = pull[k];
                for (int r = from[k]; r < from[k + 1]; r++) {
                    if (give[r] == 0.0) continue;
                    double w = by[r] * scale;
                    p[at[r]] += sign[r] * w;
                    cost[at[r] >> 1] -= w * limit[r];
                }
            }
            for (int r = from[END]; r < rows; r++) if (give[r] != 0.0) load(r, by[r] * scale, cost);
        } else {
            for (int r = 0; r < rows; r++) if (give[r] != 0.0) load(r, by[r] / sum, cost);
        }
        px += pull[PLACE][last] + cutPull[4 * ticks];
        pz += pull[PLACE][last + 1] + cutPull[4 * ticks + 1];
        vx += pull[SPEED][last] + cutPull[4 * ticks + 2];
        vz += pull[SPEED][last + 1] + cutPull[4 * ticks + 3];
        flat = cost[ticks];
        store(ticks, px, pz, vx, vz, flat);
        for (int t = ticks - 1; t >= 0; t--) {
            int i = 2 * t;
            double nx = pull[WISH][i];
            double nz = pull[WISH][i + 1];
            double fx = nx + pull[MOVE][i];
            double fz = nz + pull[MOVE][i + 1];
            boolean freeX = Double.isNaN(stop[i]);
            boolean freeZ = Double.isNaN(stop[i + 1]);
            if (!freeX) {
                flat += px * stop[i];
            } else {
                px += pull[LAND][i];
                nx += px;
                fx += keep[i] * vx;
                if (crept[i]) {
                    fx += pull[HELD][i];
                    flat += least(px - pull[HELD][i] + pull[CREEP][i], i, CREEP, creeps);
                } else {
                    fx += px;
                }
            }
            if (!freeZ) {
                flat += pz * stop[i + 1];
            } else {
                pz += pull[LAND][i + 1];
                nz += pz;
                fz += keep[i + 1] * vz;
                if (crept[i + 1]) {
                    fz += pull[HELD][i + 1];
                    flat += least(pz - pull[HELD][i + 1] + pull[CREEP][i + 1], i + 1, CREEP, creeps);
                } else {
                    fz += pz;
                }
            }
            flat -= reach(t, fx, fz);
            force[i] = Math.abs(fx);
            force[i + 1] = Math.abs(fz);
            flat += least(fx + pull[DRIFT][i], i, DRIFT, drifts) + least(fz + pull[DRIFT][i + 1], i + 1, DRIFT, drifts);
            flat += cost[t];
            px = nx + pull[PLACE][i] + cutPull[4 * t];
            pz = nz + pull[PLACE][i + 1] + cutPull[4 * t + 1];
            vx = carry[i] * fx + pull[SPEED][i] + cutPull[4 * t + 2];
            vz = carry[i + 1] * fz + pull[SPEED][i + 1] + cutPull[4 * t + 3];
            store(t, px, pz, vx, vz, flat);
        }
        return flat + px * startX + pz * startZ + vx * startVx + vz * startVz;
    }

    private double reach(int t, double fx, double fz) {
        double size = Math.sqrt(fx * fx + fz * fz);
        if (Double.isNaN(ring[t])) return push[t] * size;
        double along = -(ringX[t] * fx + ringZ[t] * fz);
        if (push[t] * along >= ring[t] * size) return push[t] * size;
        double across = Math.abs(ringZ[t] * fx - ringX[t] * fz);
        return ring[t] * along + across * Math.sqrt(Math.max(0.0, (push[t] - ring[t]) * (push[t] + ring[t])));
    }

    private double least(double by, int index, int what, boolean[] open) {
        if (!open[index]) return by * value[what][index];
        return by > 0.0 ? by * boxLow[2 * index + (what == DRIFT ? 0 : 1)] : by * boxHigh[2 * index + (what == DRIFT ? 0 : 1)];
    }

    private void store(int t, double px, double pz, double vx, double vz, double flat) {
        trialWeights[4 * t] = px;
        trialWeights[4 * t + 1] = pz;
        trialWeights[4 * t + 2] = vx;
        trialWeights[4 * t + 3] = vz;
        trialRest[t] = flat;
    }
}

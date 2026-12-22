package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

final class ExactBackPull {

    static final int ANGLES = ProofSet.ANGLES;
    static final int HALF = ExactSetShape.USUAL.half;
    static final int QUARTER = ANGLES / 4;
    static final int COUNT = ProofSet.COUNT;
    static final int WIDTH = ProofSet.WIDTH;
    static final int SPEED = ProofSet.SPEED;
    static final int ZERO = ExactSetShape.USUAL.zero;
    static final int SIZE = ANGLES * WIDTH;
    static final double STOPPED = 0.005D;
    static final double CLAMP = 0.1499;
    static final double TOUCH = 1.0e-6;
    static final double PAD = 1.0e-9;
    private static final double[] LEADS = ProofSet.LEADS;
    private static final int ONE = one();

    private final double[] full = new double[SIZE];
    private final double[] still = new double[SIZE];
    private final double[][] part = new double[4][WIDTH];
    private final double[][] other = new double[4][WIDTH];

    private final Map<Double, Shift> moves = new HashMap<Double, Shift>();
    private final Map<Double, Shift> stays = new HashMap<Double, Shift>();
    private final double[] moved = new double[SIZE];
    private final double[] stayed = new double[SIZE];

    private static final class Shift {
        final int[] from = new int[COUNT];
        final double[] share = new double[COUNT];

        Shift(double back, double keep) {
            for (int k = 0; k < COUNT; k++) {
                double lead = (LEADS[k] - back) / keep;
                if (lead >= LEADS[COUNT - 1]) {
                    from[k] = COUNT;
                    share[k] = lead - LEADS[COUNT - 1];
                } else if (lead <= LEADS[0]) {
                    from[k] = -1;
                    share[k] = LEADS[0] - lead;
                } else {
                    from[k] = ExactSetShape.USUAL.below(lead);
                    share[k] = (lead - LEADS[from[k]]) / (LEADS[from[k] + 1] - LEADS[from[k]]);
                    if (share[k] < 1.0e-12) share[k] = 0.0;
                }
            }
        }

        void read(double[] h, double[] into) {
            for (int k = 0; k < COUNT; k++) {
                double t = share[k];
                if (from[k] < 0) {
                    for (int p = 0; p < ANGLES; p++) into[p * WIDTH + k] = h[p * WIDTH] + t * h[(p + HALF) % ANGLES * WIDTH + SPEED];
                } else if (from[k] == COUNT) {
                    for (int row = 0; row < SIZE; row += WIDTH) into[row + k] = h[row + COUNT - 1] + t * h[row + SPEED];
                } else if (t == 0.0) {
                    for (int row = 0; row < SIZE; row += WIDTH) into[row + k] = h[row + from[k]];
                } else {
                    for (int row = 0; row < SIZE; row += WIDTH) into[row + k] = (1 - t) * h[row + from[k]] + t * h[row + from[k] + 1];
                }
            }
        }
    }

    private void move(double[] child, double keep) {
        Shift shift = moves.get(keep);
        if (shift == null) moves.put(keep, shift = new Shift(1.0, keep));
        shift.read(child, moved);
    }

    private void stay(double[] child, double keep) {
        Shift shift = stays.get(keep);
        if (shift == null) stays.put(keep, shift = new Shift(0.0, keep));
        shift.read(child, stayed);
    }

    private static int one() {
        for (int k = 0; k < COUNT; k++) if (LEADS[k] == 1.0) return k;
        throw new IllegalStateException();
    }

    static int side(int axis, double sign) {
        return (axis == 0 ? 0 : QUARTER) + (sign >= 0 ? 0 : HALF);
    }

    static double[] read(ProofSet from) {
        ProofSet set = from.in(ExactSetShape.USUAL);
        double[] out = new double[SIZE];
        for (int p = 0; p < ANGLES; p++) {
            int row = p * WIDTH;
            for (int k = 0; k < COUNT; k++) out[row + k] = set.at(p, LEADS[k]) + PAD;
            out[row + SPEED] = set.supportSpeed(ProofSet.PX[p], ProofSet.PZ[p]) + PAD;
        }
        return out;
    }

    static double at(double[] h, int p, double lead) {
        int row = p * WIDTH;
        if (lead >= LEADS[COUNT - 1]) return h[row + COUNT - 1] + (lead - LEADS[COUNT - 1]) * h[row + SPEED];
        if (lead <= LEADS[0]) return h[row] + (LEADS[0] - lead) * h[(p + HALF) % ANGLES * WIDTH + SPEED];
        int k = ExactSetShape.USUAL.below(lead);
        double t = (lead - LEADS[k]) / (LEADS[k + 1] - LEADS[k]);
        return t < 1.0e-12 ? h[row + k] : (1 - t) * h[row + k] + t * h[row + k + 1];
    }

    static boolean hollow(double[] h) {
        for (int p = 0; p < HALF; p++) {
            int row = p * WIDTH;
            int back = (p + HALF) * WIDTH;
            for (int k = 0; k < WIDTH; k++) if (h[row + k] + h[back + k] < -PAD) return true;
        }
        return false;
    }

    static double low(double[] h, int axis, int column) {
        return -h[side(axis, -1) * WIDTH + column];
    }

    static double high(double[] h, int axis, int column) {
        return h[side(axis, 1) * WIDTH + column];
    }

    private static void most(double[] into, double[] from) {
        for (int i = 0; i < SIZE; i++) if (from[i] > into[i]) into[i] = from[i];
    }

    static double[] nothing() {
        double[] out = new double[SIZE];
        Arrays.fill(out, Double.NEGATIVE_INFINITY);
        return out;
    }

    void free(double[] into, double[] from, double[] child, double keep, double push, boolean ladder) {
        if (ladder && fastest(from) + push >= CLAMP) {
            for (int p = 0; p < ANGLES; p++) {
                int row = p * WIDTH;
                double place = at(child, p, -1.0 / keep) + PAD;
                for (int k = 0; k < COUNT; k++) {
                    double lead = LEADS[k];
                    full[row + k] = place + Math.abs(lead) * from[(lead >= 0 ? p : (p + HALF) % ANGLES) * WIDTH + SPEED];
                }
                full[row + SPEED] = from[row + SPEED];
            }
            most(into, full);
            return;
        }
        move(child, keep);
        for (int p = 0; p < ANGLES; p++) {
            int row = p * WIDTH;
            for (int k = 0; k < COUNT; k++) full[row + k] = moved[row + k] + push * Math.abs(LEADS[k]) + PAD;
            full[row + SPEED] = child[row + SPEED] / keep + push + PAD;
        }
        slow(full, from);
        most(into, full);
    }

    void crept(double[] into, double[] from, double[] child, double keep, double push, boolean ladder) {
        move(child, keep);
        stay(child, keep);
        for (int p = 0; p < ANGLES; p++) {
            int row = p * WIDTH;
            int sideX = side(0, ProofSet.PX[p]);
            int sideZ = side(1, ProofSet.PZ[p]);
            double shareX = Math.abs(ProofSet.PX[p]);
            double shareZ = Math.abs(ProofSet.PZ[p]);
            double againstX = shareX * child[(sideX + HALF) % ANGLES * WIDTH + SPEED] / keep;
            double againstZ = shareZ * child[(sideZ + HALF) % ANGLES * WIDTH + SPEED] / keep;
            double alongX = shareX * child[sideX * WIDTH + SPEED] / keep;
            double alongZ = shareZ * child[sideZ * WIDTH + SPEED] / keep;
            for (int k = 0; k < COUNT; k++) {
                double go = moved[row + k];
                double stay = stayed[row + k];
                double onlyX = Math.min(go + alongZ, stay + againstX);
                double onlyZ = Math.min(go + alongX, stay + againstZ);
                onlyX = Math.min(onlyX, shareX * moved[sideX * WIDTH + k] + shareZ * stayed[sideZ * WIDTH + k]);
                onlyZ = Math.min(onlyZ, shareX * stayed[sideX * WIDTH + k] + shareZ * moved[sideZ * WIDTH + k]);
                full[row + k] = Math.max(Math.max(go, stay), Math.max(onlyX, onlyZ)) + push * Math.abs(LEADS[k]) + PAD;
            }
            full[row + SPEED] = child[row + SPEED] / keep + push + PAD;
        }
        if (ladder && fastest(from) + push >= CLAMP) {
            for (int p = 0; p < ANGLES; p++) {
                int row = p * WIDTH;
                double place = full[row + ZERO];
                for (int k = 0; k < COUNT; k++) {
                    double lead = LEADS[k];
                    full[row + k] = place + Math.abs(lead) * from[(lead >= 0 ? p : (p + HALF) % ANGLES) * WIDTH + SPEED];
                }
                full[row + SPEED] = from[row + SPEED];
            }
            most(into, full);
            return;
        }
        slow(full, from);
        most(into, full);
    }

    void blocked(double[] into, double[] from, double[] child, double keep, double push, double sneak, boolean ladder, double[] stopX, double[] stopZ) {
        move(child, keep);
        stay(child, keep);
        along(part, 0, from, child, keep, push, sneak, ladder, stopX);
        along(other, 1, from, child, keep, push, sneak, ladder, stopZ);
        for (int p = 0; p < ANGLES; p++) {
            int row = p * WIDTH;
            double shareX = Math.abs(ProofSet.PX[p]);
            double shareZ = Math.abs(ProofSet.PZ[p]);
            double[] x = part[ProofSet.PX[p] >= 0 ? 0 : 1];
            double[] z = other[ProofSet.PZ[p] >= 0 ? 0 : 1];
            for (int k = 0; k < WIDTH; k++) full[row + k] = shareX * x[k] + shareZ * z[k] + PAD;
        }
        most(into, full);
    }

    private void along(double[][] out, int axis, double[] from, double[] child, double keep, double push, double sneak, boolean ladder, double[] stop) {
        for (int s = 0; s < 2; s++) {
            int p = side(axis, s == 0 ? 1 : -1);
            int row = p * WIDTH;
            System.arraycopy(from, row, out[s], 0, WIDTH);
            if (stop == null) {
                boolean clamped = ladder && Math.max(high(from, axis, SPEED), -low(from, axis, SPEED)) + push >= CLAMP;
                if (clamped) {
                    double place = at(child, p, -1.0 / keep);
                    if (sneak > 0.0) place = Math.max(place, child[row + ZERO]);
                    out[s][ZERO] = Math.min(out[s][ZERO], place + PAD);
                    continue;
                }
                boolean still = resting(from, axis) && low(child, axis, SPEED) / keep - push <= PAD && high(child, axis, SPEED) / keep + push >= -PAD;
                for (int k = 0; k < COUNT; k++) {
                    double lead = LEADS[k];
                    double value = moved[row + k] + push * Math.abs(lead);
                    if (sneak > 0.0) value = Math.max(value, stayed[row + k] + sneak * Math.abs(lead));
                    if (still) value += STOPPED * Math.abs(lead);
                    out[s][k] = Math.min(out[s][k], value + PAD);
                }
                out[s][SPEED] = Math.min(out[s][SPEED], child[row + SPEED] / keep + push + (still ? STOPPED : 0.0) + PAD);
            }
        }
        if (stop == null) return;
        int over = stop[1] > 0.0 ? 0 : 1;
        out[over][ZERO] = Math.min(out[over][ZERO], stop[1] * stop[0] + TOUCH);
        out[1 - over][ONE] = Math.min(out[1 - over][ONE], push - stop[1] * stop[0] + STOPPED + TOUCH);
        out[1 - over][SPEED] = Math.min(out[1 - over][SPEED], push + STOPPED + 2.0 * TOUCH);
        for (int s = 0; s < 2; s++) {
            for (int k = 0; k < COUNT; k++) {
                double lead = LEADS[k];
                if (lead == 0.0 || lead == 1.0) continue;
                double value = lead < 0.0 ? out[s][ZERO] - lead * out[1 - s][SPEED]
                        : lead < 1.0 ? (1.0 - lead) * out[s][ZERO] + lead * out[s][ONE] : out[s][ONE] + (lead - 1.0) * out[s][SPEED];
                out[s][k] = Math.min(out[s][k], value + PAD);
            }
        }
    }

    private static double fastest(double[] from) {
        double fastest = 0.0;
        for (int axis = 0; axis < 2; axis++) fastest = Math.max(fastest, Math.max(high(from, axis, SPEED), -low(from, axis, SPEED)));
        return fastest;
    }

    private static boolean resting(double[] from, int axis) {
        return low(from, axis, SPEED) < STOPPED && high(from, axis, SPEED) > -STOPPED;
    }

    private void slow(double[] h, double[] from) {
        for (int axis = 0; axis < 2; axis++) {
            if (!resting(from, axis) || low(h, axis, SPEED) > PAD || high(h, axis, SPEED) < -PAD) continue;
            double[] own = axis == 0 ? ProofSet.PX : ProofSet.PZ;
            double[] cross = axis == 0 ? ProofSet.PZ : ProofSet.PX;
            for (int p = 0; p < ANGLES; p++) {
                int row = p * WIDTH;
                int along = side(axis, own[p]) * WIDTH;
                int beside = side(1 - axis, cross[p]) * WIDTH;
                double share = Math.abs(own[p]);
                double rest = Math.abs(cross[p]);
                for (int k = 0; k < COUNT; k++) {
                    double apart = share * h[along + ZERO] + rest * h[beside + k];
                    still[row + k] = Math.min(h[row + k], apart) + STOPPED * share * Math.abs(LEADS[k]);
                }
                still[row + SPEED] = Math.min(h[row + SPEED], rest * h[beside + SPEED]) + STOPPED * share;
            }
            most(h, still);
        }
    }
}

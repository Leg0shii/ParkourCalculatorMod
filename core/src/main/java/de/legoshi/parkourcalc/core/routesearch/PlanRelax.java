package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class PlanRelax {

    static final int SIDES = 4;
    static final double DISK_WEIGHT = 36.0;
    private static final double OPEN = 1.0e9;
    private static final double RIDGE = 1.0e-10;
    private static final double ARMIJO = 1.0e-4;
    private static final int STAGE_ROUNDS = 12;
    private static final int SET_ROUNDS = 12;
    private static final int LINE_ROUNDS = 25;

    int n;
    double hold = 1.0e-3;
    final double[] carryX;
    final double[] carryZ;
    final double[] pushX;
    final double[] pushZ;
    final double[] freeX;
    final double[] freeZ;
    final double[] radius;
    final double[] nearX;
    final double[] nearZ;
    final double[] bound;
    final double[] share;
    final double[] weight;

    final double[] thrustX;
    final double[] thrustZ;
    final double[] placeX;
    final double[] placeZ;
    double lower;
    double upper;
    long rounds;
    long values;

    private final double[] pullX;
    private final double[] pullZ;
    private final double[] along;
    private final double[] across;
    private final double[] unitX;
    private final double[] unitZ;
    private final double[] slope;
    private final double[] trial;
    private final double[] step;
    private final int[] active;
    private double[] gains = new double[0];
    private double[] matrix = new double[0];
    private double[] factor = new double[0];
    private final double[] aim;
    private final double[] solved;
    private final boolean[] inside;
    private final int[] kept;
    long sets;

    PlanRelax(int mostTicks) {
        int rows = SIDES * (mostTicks + 1);
        carryX = new double[mostTicks + 1];
        carryZ = new double[mostTicks + 1];
        pushX = new double[mostTicks];
        pushZ = new double[mostTicks];
        freeX = new double[mostTicks + 1];
        freeZ = new double[mostTicks + 1];
        radius = new double[mostTicks];
        nearX = new double[mostTicks];
        nearZ = new double[mostTicks];
        bound = new double[rows];
        share = new double[rows];
        weight = new double[rows];
        thrustX = new double[mostTicks];
        thrustZ = new double[mostTicks];
        placeX = new double[mostTicks + 1];
        placeZ = new double[mostTicks + 1];
        pullX = new double[mostTicks];
        pullZ = new double[mostTicks];
        along = new double[mostTicks];
        across = new double[mostTicks];
        unitX = new double[mostTicks];
        unitZ = new double[mostTicks];
        slope = new double[rows];
        trial = new double[rows];
        step = new double[rows];
        active = new int[rows];
        aim = new double[rows];
        solved = new double[rows];
        inside = new boolean[rows];
        kept = new int[rows];
    }

    void begin(int ticks) {
        n = ticks;
        Arrays.fill(bound, 0, SIDES * (n + 1), OPEN);
        Arrays.fill(share, 0, SIDES * (n + 1), 0.0);
    }

    static int side(int tick, boolean alongX, boolean upper) {
        return SIDES * tick + (alongX ? 0 : 2) + (upper ? 1 : 0);
    }

    void row(int side, double limit, double same) {
        if (limit < bound[side] - same) {
            bound[side] = limit;
            share[side] = 1.0;
        } else if (limit <= bound[side] + same) {
            bound[side] = Math.min(bound[side], limit);
            share[side] += 1.0;
        }
    }

    double solve(double refuseAbove, double gap, int until) {
        int rows = SIDES * (until + 1);
        Arrays.fill(weight, rows, SIDES * (n + 1), 0.0);
        for (int k = 0; k < rows; k++) {
            weight[k] = share[k] > 0.0 ? weight[k] : 0.0;
        }
        lower = 0.0;
        upper = Double.MAX_VALUE;
        for (hold = holdFirst; ; hold *= holdFactor) {
            double now = value(weight, until);
            for (int round = 0; round < STAGE_ROUNDS; round++) {
                rounds++;
                double primal = follow(until);
                double cost = primal - pulled;
                upper = Math.min(upper, cost);
                if (lower > refuseAbove || upper - lower <= gap) {
                    return lower;
                }
                if (primal - now <= Math.max(gap, stageGap * primal)) {
                    break;
                }
                double next = advance(now, until, rows);
                if (next <= now) {
                    break;
                }
                now = next;
            }
            if (hold <= holdLast) {
                return lower;
            }
            for (int k = 0; k < rows; k++) {
                weight[k] *= shrink;
            }
        }
    }

    double holdFirst = 1.0;
    double holdFactor = 0.1;
    double holdLast = 1.0e-5;
    double stageGap = 0.1;
    double shrink = 1.0;

    private double advance(double now, int until, int rows) {
        int m = 0;
        for (int k = SIDES; k < rows; k++) {
            if (share[k] > 0.0 && (weight[k] > 0.0 || slope[k] > 0.0)) {
                active[m++] = k;
            }
        }
        if (m == 0 || !direction(m, until)) {
            return now;
        }
        double size = 1.0;
        for (int line = 0; line < LINE_ROUNDS; line++) {
            System.arraycopy(weight, 0, trial, 0, rows);
            double rise = 0.0;
            for (int a = 0; a < m; a++) {
                int k = active[a];
                trial[k] = Math.max(0.0, weight[k] + size * step[a]);
                rise += slope[k] * (trial[k] - weight[k]);
            }
            double next = value(trial, until);
            if (next > now + ARMIJO * rise && next > now) {
                System.arraycopy(trial, 0, weight, 0, rows);
                return next;
            }
            size *= 0.4;
        }
        value(weight, until);
        return now;
    }

    private double value(double[] w, int until) {
        values++;
        double sum = 0.0;
        double lean = 0.0;
        double flat = 0.0;
        double round = 0.0;
        double bend = 0.0;
        double forceX = 0.0;
        double forceZ = 0.0;
        double momentX = 0.0;
        double momentZ = 0.0;
        for (int t = until; t >= 1; t--) {
            int k = SIDES * t;
            double west = w[k];
            double east = w[k + 1];
            double north = w[k + 2];
            double south = w[k + 3];
            if (west != 0.0) {
                lean += west * (-freeX[t] - bound[k]);
                bend += west * west / (4.0 * share[k]);
            }
            if (east != 0.0) {
                lean += east * (freeX[t] - bound[k + 1]);
                bend += east * east / (4.0 * share[k + 1]);
            }
            if (north != 0.0) {
                lean += north * (-freeZ[t] - bound[k + 2]);
                bend += north * north / (4.0 * share[k + 2]);
            }
            if (south != 0.0) {
                lean += south * (freeZ[t] - bound[k + 3]);
                bend += south * south / (4.0 * share[k + 3]);
            }
            forceX += east - west;
            forceZ += south - north;
            int j = t - 1;
            momentX = forceX + (t < until ? carryX[t] * momentX : 0.0);
            momentZ = forceZ + (t < until ? carryZ[t] * momentZ : 0.0);
            double px = pushX[j] * momentX;
            double pz = pushZ[j] * momentZ;
            pullX[j] = px;
            pullZ[j] = pz;
            double pull = px * px + pz * pz;
            flat += radius[j] * Math.sqrt(pull);
            round += pull;
            double qx = nearX[j] - px / (2.0 * hold);
            double qz = nearZ[j] - pz / (2.0 * hold);
            double far = Math.sqrt(qx * qx + qz * qz);
            double r = radius[j];
            if (far <= r) {
                thrustX[j] = qx;
                thrustZ[j] = qz;
                along[j] = 1.0;
                across[j] = 1.0;
                unitX[j] = 1.0;
                unitZ[j] = 0.0;
            } else {
                double length = (DISK_WEIGHT * r + hold * far) / (DISK_WEIGHT + hold);
                double ux = qx / far;
                double uz = qz / far;
                thrustX[j] = ux * length;
                thrustZ[j] = uz * length;
                along[j] = hold / (DISK_WEIGHT + hold);
                across[j] = length / far;
                unitX[j] = ux;
                unitZ[j] = uz;
                sum += DISK_WEIGHT * (length - r) * (length - r);
            }
            double dx = thrustX[j] - nearX[j];
            double dz = thrustZ[j] - nearZ[j];
            sum += px * thrustX[j] + pz * thrustZ[j] + hold * (dx * dx + dz * dz);
        }
        double most = lean - flat;
        if (most > 0.0) {
            lower = Math.max(lower, most * most / (4.0 * (bend + round / (4.0 * DISK_WEIGHT))));
        }
        return sum + lean - bend;
    }

    private double pulled;

    private double follow(int until) {
        pulled = 0.0;
        double sum = 0.0;
        double moveX = 0.0;
        double moveZ = 0.0;
        double sumX = 0.0;
        double sumZ = 0.0;
        placeX[0] = freeX[0];
        placeZ[0] = freeZ[0];
        for (int t = 1; t <= until; t++) {
            int j = t - 1;
            double ux = thrustX[j];
            double uz = thrustZ[j];
            moveX = carryX[j] * moveX + pushX[j] * ux;
            moveZ = carryZ[j] * moveZ + pushZ[j] * uz;
            sumX += moveX;
            sumZ += moveZ;
            double x = freeX[t] + sumX;
            double z = freeZ[t] + sumZ;
            placeX[t] = x;
            placeZ[t] = z;
            int k = SIDES * t;
            sum += side(k, -x) + side(k + 1, x) + side(k + 2, -z) + side(k + 3, z);
            double over = Math.sqrt(ux * ux + uz * uz) - radius[j];
            if (over > 0.0) {
                sum += DISK_WEIGHT * over * over;
            }
            double dx = ux - nearX[j];
            double dz = uz - nearZ[j];
            pulled += hold * (dx * dx + dz * dz);
        }
        return sum + pulled;
    }

    private double side(int k, double at) {
        if (share[k] == 0.0) {
            slope[k] = 0.0;
            return 0.0;
        }
        double over = at - bound[k];
        slope[k] = over - weight[k] / (2.0 * share[k]);
        return over > 0.0 ? share[k] * over * over : 0.0;
    }

    private boolean direction(int m, int until) {
        if (gains.length < m * until * 2) {
            gains = new double[2 * m * until * 2];
        }
        if (matrix.length < m * m) {
            matrix = new double[2 * m * m];
            factor = new double[2 * m * m];
        }
        double scale = 1.0 / (2.0 * hold);
        for (int a = 0; a < m; a++) {
            int k = active[a];
            int t = k / SIDES;
            int kind = k % SIDES;
            double[] carry = kind < 2 ? carryX : carryZ;
            double[] push = kind < 2 ? pushX : pushZ;
            double[] unit = kind < 2 ? unitX : unitZ;
            double[] other = kind < 2 ? unitZ : unitX;
            double turned = kind < 2 ? -1.0 : 1.0;
            double sign = (kind & 1) == 0 ? -1.0 : 1.0;
            double reach = 0.0;
            int base = 2 * a * until;
            for (int j = t - 1; j >= 0; j--) {
                reach = 1.0 + (j + 1 < t ? carry[j + 1] * reach : 0.0);
                double g = sign * push[j] * reach;
                gains[base + 2 * j] = g * unit[j];
                gains[base + 2 * j + 1] = turned * g * other[j];
            }
        }
        for (int a = 0; a < m; a++) {
            int ka = active[a];
            int ta = ka / SIDES;
            int rowA = 2 * a * until;
            for (int b = 0; b <= a; b++) {
                int ticks = Math.min(ta, active[b] / SIDES);
                int rowB = 2 * b * until;
                double sum = 0.0;
                for (int j = 0; j < ticks; j++) {
                    sum += along[j] * gains[rowA + 2 * j] * gains[rowB + 2 * j] + across[j] * gains[rowA + 2 * j + 1] * gains[rowB + 2 * j + 1];
                }
                matrix[a * m + b] = scale * sum;
            }
            matrix[a * m + a] += 1.0 / (2.0 * share[ka]) + RIDGE;
        }
        for (int a = 0; a < m; a++) {
            double sum = slope[active[a]];
            for (int b = 0; b < m; b++) {
                sum += (b <= a ? matrix[a * m + b] : matrix[b * m + a]) * weight[active[b]];
            }
            aim[a] = sum;
            inside[a] = true;
        }
        for (int round = 0; round < SET_ROUNDS; round++) {
            sets++;
            int size = 0;
            for (int a = 0; a < m; a++) {
                step[a] = 0.0;
                if (inside[a]) {
                    kept[size++] = a;
                }
            }
            if (!settle(m, size)) {
                return false;
            }
            boolean changed = false;
            for (int a = 0; a < m; a++) {
                if (inside[a]) {
                    if (step[a] < 0.0) {
                        inside[a] = false;
                        changed = true;
                    }
                    continue;
                }
                double sum = aim[a];
                for (int c = 0; c < size; c++) {
                    int b = kept[c];
                    sum -= (b <= a ? matrix[a * m + b] : matrix[b * m + a]) * step[b];
                }
                if (sum > 0.0) {
                    inside[a] = true;
                    changed = true;
                }
            }
            if (!changed) {
                break;
            }
        }
        for (int a = 0; a < m; a++) {
            step[a] = Math.max(0.0, step[a]) - weight[active[a]];
        }
        return true;
    }

    private boolean settle(int m, int size) {
        for (int i = 0; i < size; i++) {
            int a = kept[i];
            double right = aim[a];
            for (int j = 0; j <= i; j++) {
                double sum = matrix[a * m + kept[j]];
                for (int c = 0; c < j; c++) {
                    sum -= factor[i * size + c] * factor[j * size + c];
                }
                if (i == j) {
                    if (!(sum > 0.0)) {
                        return false;
                    }
                    factor[i * size + i] = Math.sqrt(sum);
                } else {
                    factor[i * size + j] = sum / factor[j * size + j];
                    right -= factor[i * size + j] * solved[j];
                }
            }
            solved[i] = right / factor[i * size + i];
        }
        for (int i = size - 1; i >= 0; i--) {
            double sum = solved[i];
            for (int c = i + 1; c < size; c++) {
                sum -= factor[c * size + i] * solved[c];
            }
            solved[i] = sum / factor[i * size + i];
            step[kept[i]] = solved[i];
        }
        return true;
    }
}

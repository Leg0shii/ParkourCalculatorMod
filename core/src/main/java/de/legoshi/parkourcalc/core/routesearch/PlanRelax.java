package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;

final class PlanRelax {

    static final int SIDES = 4;
    static final double DISK_WEIGHT = 36.0;
    private static final double OPEN = 1.0e9;
    private static final double SAME = 1.0e-4;
    private static final double RIDGE = 1.0e-10;
    private static final double ARMIJO = 1.0e-4;
    private static final int STAGE_ROUNDS = 12;
    private static final int SPREAD = 7;
    private static final int SET_ROUNDS = 12;
    private static final double EFFORT = 3.0;
    private static final double AHEAD = WindowRows.AHEAD * 0.91;
    private static final double[] LEANS = {0.3, 0.1, 0.03, 0.01, 0.003, 0.001, 1.0e-4, 1.0e-4};
    private static final double PART = 0.01;
    private static final int PASSES = 16;
    private static final int SURE_PASS = 2;
    private static final double REFUSED = 0.09;
    private static final double[] FINE = {3.0, 1.0, 0.3, 0.1, 0.03, 0.01, 0.001};
    private static final double[] SHORT = {0.1, 0.01};
    private static final double END_FIRST = 1.0e-3;
    private static final double END_LAST = 1.0e-5;
    private static final double HOLD_FACTOR = 0.1;
    private static final double STAGE_GAP = 0.3;
    private static final double SHRINK = 0.1;
    private static final double GAP = 1.0e-6;
    private static final double PRESSED = 0.98;
    private static final int LINE_ROUNDS = 25;

    int n;
    private final double[] link = new double[6];
    private double hold;
    private double holdFirst;
    private double holdLast;
    private double pulled;
    private double[] stages = FINE;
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
    private final double[] knownX;
    private final double[] knownZ;
    private final double[] feedX;
    private final double[] feedZ;
    final double[] startX;
    final double[] startZ;
    private final double[] bestX;
    private final double[] bestZ;
    long passes;
    double lower;
    double upper;
    private double wishX;
    private double wishZ;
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
    private final double[] spread;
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
        knownX = new double[mostTicks];
        knownZ = new double[mostTicks];
        feedX = new double[3 * mostTicks];
        feedZ = new double[3 * mostTicks];
        startX = new double[mostTicks + 1];
        startZ = new double[mostTicks + 1];
        bestX = new double[mostTicks];
        bestZ = new double[mostTicks];
        spread = new double[SPREAD * (mostTicks + 1)];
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

    void take(WindowRollout rollout) {
        begin(rollout.length);
        for (int i = 0; i < n; i++) {
            rollout.link(i, link);
            carryX[i] = link[0];
            carryZ[i] = link[1];
            pushX[i] = link[2];
            pushZ[i] = link[3];
            nearX[i] = link[4];
            nearZ[i] = link[5];
            radius[i] = Math.sqrt(link[4] * link[4] + link[5] * link[5]);
        }
        double moveX = 0.0;
        double moveZ = 0.0;
        double sumX = 0.0;
        double sumZ = 0.0;
        for (int t = 0; t <= n; t++) {
            FastPlayer p = rollout.states[t];
            startX[t] = p.posX;
            startZ[t] = p.posZ;
            freeX[t] = p.posX - sumX;
            freeZ[t] = p.posZ - sumZ;
            if (t < n) {
                moveX = carryX[t] * moveX + pushX[t] * nearX[t];
                moveZ = carryZ[t] * moveZ + pushZ[t] * nearZ[t];
                sumX += moveX;
                sumZ += moveZ;
            }
        }
    }

    double[] pull() {
        double x = 0.0;
        double z = 0.0;
        for (int t = 1; t <= n; t++) {
            int k = SIDES * t;
            x += weight[k + 1] - weight[k];
            z += weight[k + 3] - weight[k + 2];
        }
        return new double[]{x, z};
    }

    void hurry(boolean on) {
        stages = on ? SHORT : FINE;
    }

    boolean sameChain() {
        boolean same = true;
        for (int i = 0; i < n; i++) {
            same &= Math.abs(carryX[i] - knownX[i]) < SAME && Math.abs(carryZ[i] - knownZ[i]) < SAME;
            knownX[i] = carryX[i];
            knownZ[i] = carryZ[i];
        }
        return same;
    }

    void along(double[][] trail, WindowRollout rollout) {
        double driftX = freeX[1] - freeX[0];
        double driftZ = freeZ[1] - freeZ[0];
        for (int t = 1; t < n; t++) {
            driftX *= carryX[t];
            driftZ *= carryZ[t];
            freeX[t + 1] = freeX[t] + driftX;
            freeZ[t + 1] = freeZ[t] + driftZ;
        }
        aim(trail, 0, carryX, pushX, feedX);
        aim(trail, 1, carryZ, pushZ, feedZ);
        double x = freeX[0];
        double z = freeZ[0];
        double moveX = freeX[1] - freeX[0];
        double moveZ = freeZ[1] - freeZ[0];
        for (int t = 0; t < n; t++) {
            moveX *= t == 0 ? 1.0 : carryX[t];
            moveZ *= t == 0 ? 1.0 : carryZ[t];
            int k = 3 * t;
            double ux = -(feedX[k] * x + feedX[k + 1] * moveX + feedX[k + 2]);
            double uz = -(feedZ[k] * z + feedZ[k + 1] * moveZ + feedZ[k + 2]);
            double length = Math.sqrt(ux * ux + uz * uz);
            double part = length > radius[t] ? radius[t] / length : 1.0;
            nearX[t] = part * ux;
            nearZ[t] = part * uz;
            moveX += pushX[t] * nearX[t];
            moveZ += pushZ[t] * nearZ[t];
            x += moveX;
            z += moveZ;
            rollout.states[t + 1].posX = x;
            rollout.states[t + 1].posZ = z;
            if (length > 1.0e-9) {
                nearX[t] = radius[t] / length * ux;
                nearZ[t] = radius[t] / length * uz;
            }
        }
    }

    private void aim(double[][] trail, int axis, double[] carry, double[] push, double[] feed) {
        double pp = 0.0;
        double pm = 0.0;
        double mm = 0.0;
        double qp = 0.0;
        double qm = 0.0;
        for (int t = n - 1; t >= 0; t--) {
            pp += 1.0;
            qp -= trail[t + 1][axis];
            double leanP = pp + pm;
            double leanM = pm + mm;
            double s = push[t];
            double hold = EFFORT + s * s * (leanP + leanM);
            double fromP = s * leanP / hold;
            double fromM = s * (leanP + leanM) / hold;
            double fixed = s * (qp + qm) / hold;
            feed[3 * t] = fromP;
            feed[3 * t + 1] = fromM;
            feed[3 * t + 2] = fixed;
            double nextPp = pp - hold * fromP * fromP;
            double nextPm = leanP - hold * fromP * fromM;
            double nextMm = leanP + leanM - hold * fromM * fromM;
            double nextQp = qp - hold * fromP * fixed;
            double nextQm = qp + qm - hold * fromM * fixed;
            double c = t == 0 ? 1.0 : carry[t];
            pp = nextPp;
            pm = c * nextPm;
            mm = c * c * nextMm;
            qp = nextQp;
            qm = c * nextQm;
        }
    }

    void take(WindowRows rows, WindowRollout rollout) {
        Arrays.fill(bound, 0, SIDES * (n + 1), OPEN);
        Arrays.fill(share, 0, SIDES * (n + 1), 0.0);
        for (int k = 0; k < rows.count; k++) {
            FastPlayer p = rollout.states[rows.tick[k]];
            boolean alongX = rows.normalX[k] != 0.0;
            double normal = alongX ? rows.normalX[k] : rows.normalZ[k];
            row(side(rows.tick[k], alongX, normal > 0.0), normal * (alongX ? p.posX : p.posZ) - rows.value[k], SAME);
        }
    }

    double settle(WindowPlan plan, WindowRows rows, WindowRollout rollout, int until, double refuseAbove) {
        rows.until = until;
        rows.collect(plan);
        double best = Double.MAX_VALUE;
        for (int pass = 0; pass < PASSES; pass++) {
            passes++;
            take(rows, rollout);
            if (pass < stages.length) {
                holdFirst = stages[pass];
                holdLast = stages[pass];
            } else {
                holdFirst = END_FIRST;
                holdLast = END_LAST;
            }
            solve(refuseAbove, GAP, until);
            for (int t = 1; t <= until; t++) {
                rollout.states[t].posX = placeX[t];
                rollout.states[t].posZ = placeZ[t];
            }
            rows.collect(plan);
            double cost = rows.cost() + overDisk(until);
            if (lower > refuseAbove) {
                cost = Math.max(cost, lower);
            }
            if (cost < best) {
                System.arraycopy(thrustX, 0, bestX, 0, until);
                System.arraycopy(thrustZ, 0, bestZ, 0, until);
            }
            double loose = Math.max(GAP, PART * upper);
            boolean settled = upper - lower <= 10.0 * loose && Math.abs(cost - upper) <= loose || pass >= stages.length && cost >= 0.99 * best;
            best = Math.min(best, cost);
            if (settled || best <= refuseAbove && refuseAbove < Double.MAX_VALUE
                    || pass >= SURE_PASS && lower > REFUSED) {
                break;
            }
        }
        return best;
    }

    double[] headings(double[] base) {
        double[] out = base.clone();
        int side = 1;
        for (int j = 0; j < n; j++) {
            if (pushX[j] == 0.0 != (pushZ[j] == 0.0) && radius[j] > 0.0) {
                out[j] = pressing(j);
                continue;
            }
            double length = Math.sqrt(bestX[j] * bestX[j] + bestZ[j] * bestZ[j]);
            double heading = Math.toDegrees(Math.atan2(-bestX[j], bestZ[j]));
            if (length < 0.995 * radius[j]) {
                heading += side * Math.toDegrees(Math.acos(length / radius[j]));
                side = -side;
            }
            out[j] = heading;
        }
        return out;
    }

    private double pressing(int j) {
        boolean stopsX = pushX[j] == 0.0;
        double free = Math.max(-PRESSED * radius[j], Math.min(PRESSED * radius[j], stopsX ? bestZ[j] : bestX[j]));
        double press = Math.copySign(Math.sqrt(radius[j] * radius[j] - free * free), stopsX ? nearX[j] : nearZ[j]);
        return Math.toDegrees(stopsX ? Math.atan2(-press, free) : Math.atan2(-free, press));
    }

    double overDisk(int until) {
        double sum = 0.0;
        for (int j = 0; j < until; j++) {
            double over = Math.sqrt(thrustX[j] * thrustX[j] + thrustZ[j] * thrustZ[j]) - radius[j];
            sum += over > 0.0 ? DISK_WEIGHT * over * over : 0.0;
        }
        return sum;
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
        for (hold = holdFirst; ; hold *= HOLD_FACTOR) {
            double now = value(weight, until);
            for (int round = 0; round < STAGE_ROUNDS; round++) {
                rounds++;
                double primal = follow(until);
                double cost = primal - pulled;
                upper = Math.min(upper, cost);
                if (!wishes() && (lower > refuseAbove || upper - lower <= Math.max(gap, PART * lower))) {
                    return lower;
                }
                if (primal - now <= Math.max(Math.max(gap, PART * lower), STAGE_GAP * (cost + pulled))) {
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
                weight[k] *= SHRINK;
            }
        }
    }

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
        double forceX = -wishX;
        double forceZ = -wishZ;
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
            momentX = forceX + (t < until ? carryX[t] * momentX : -AHEAD * wishX);
            momentZ = forceZ + (t < until ? carryZ[t] * momentZ : -AHEAD * wishZ);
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
        if (most > 0.0 && !wishes()) {
            lower = Math.max(lower, most * most / (4.0 * (bend + round / (4.0 * DISK_WEIGHT))));
        }
        return sum + lean - bend - wished(freeX, freeZ, until);
    }

    private double wished(double[] x, double[] z, int until) {
        return wishX * (x[until] + AHEAD * (x[until] - x[until - 1])) + wishZ * (z[until] + AHEAD * (z[until] - z[until - 1]));
    }

    private boolean wishes() {
        return wishX != 0.0 || wishZ != 0.0;
    }

    void lean(WindowPlan plan, WindowRows rows, WindowRollout rollout, double x, double z) {
        wishX = x;
        wishZ = z;
        rows.collect(plan);
        for (double stage : LEANS) {
            take(rows, rollout);
            holdFirst = stage;
            holdLast = stage;
            solve(Double.MAX_VALUE, GAP, n);
            for (int t = 1; t <= n; t++) {
                rollout.states[t].posX = placeX[t];
                rollout.states[t].posZ = placeZ[t];
            }
            rows.collect(plan);
        }
        System.arraycopy(thrustX, 0, bestX, 0, n);
        System.arraycopy(thrustZ, 0, bestZ, 0, n);
        wishX = 0.0;
        wishZ = 0.0;
    }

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
        return sum + pulled - wished(placeX, placeZ, until);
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
        if (matrix.length < m * m) {
            matrix = new double[2 * m * m];
            factor = new double[2 * m * m];
        }
        spread(active[m - 1] / SIDES);
        for (int b = 0; b < m; b++) {
            int kb = active[b];
            int from = kb / SIDES;
            boolean alongX = kb % SIDES < 2;
            boolean minus = (kb & 1) == 0;
            int at = SPREAD * from;
            double placeX = spread[at + (alongX ? 0 : 1)];
            double placeZ = spread[at + (alongX ? 1 : 2)];
            double moveX = spread[at + (alongX ? 3 : 5)];
            double moveZ = spread[at + (alongX ? 4 : 6)];
            double keptX = 1.0;
            double keptZ = 1.0;
            double reachX = 0.0;
            double reachZ = 0.0;
            int t = from;
            for (int a = b; a < m; a++) {
                int ka = active[a];
                for (int to = ka / SIDES; t < to; t++) {
                    keptX *= carryX[t];
                    keptZ *= carryZ[t];
                    reachX += keptX;
                    reachZ += keptZ;
                }
                double both = ka % SIDES < 2 ? placeX + moveX * reachX : placeZ + moveZ * reachZ;
                matrix[a * m + b] = (ka & 1) == 0 == minus ? both : -both;
            }
            matrix[b * m + b] += 1.0 / (2.0 * share[kb]) + RIDGE;
        }
        for (int a = 0; a < m; a++) {
            double sum = slope[active[a]];
            for (int b = 0; b < m; b++) {
                sum += (b <= a ? matrix[a * m + b] : matrix[b * m + a]) * weight[active[b]];
            }
            aim[a] = sum;
            inside[a] = weight[active[a]] > 0.0 || a == 0;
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

    private void spread(int last) {
        double scale = 1.0 / (2.0 * hold);
        double pxx = 0.0;
        double pxz = 0.0;
        double pzz = 0.0;
        double cxx = 0.0;
        double cxz = 0.0;
        double czx = 0.0;
        double czz = 0.0;
        double mxx = 0.0;
        double mxz = 0.0;
        double mzz = 0.0;
        for (int j = 0; j < last; j++) {
            double keepX = carryX[j];
            double keepZ = carryZ[j];
            double ex = unitX[j];
            double ez = unitZ[j];
            double wide = across[j];
            double more = along[j] - wide;
            double sx = scale * pushX[j];
            double sz = scale * pushZ[j];
            mxx = keepX * keepX * mxx + sx * pushX[j] * (wide + more * ex * ex);
            mxz = keepX * keepZ * mxz + sx * pushZ[j] * more * ex * ez;
            mzz = keepZ * keepZ * mzz + sz * pushZ[j] * (wide + more * ez * ez);
            cxx *= keepX;
            cxz *= keepZ;
            czx *= keepX;
            czz *= keepZ;
            pxx += 2.0 * cxx + mxx;
            pxz += cxz + czx + mxz;
            pzz += 2.0 * czz + mzz;
            cxx += mxx;
            cxz += mxz;
            czx += mxz;
            czz += mzz;
            int at = SPREAD * (j + 1);
            spread[at] = pxx;
            spread[at + 1] = pxz;
            spread[at + 2] = pzz;
            spread[at + 3] = cxx;
            spread[at + 4] = cxz;
            spread[at + 5] = czx;
            spread[at + 6] = czz;
        }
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

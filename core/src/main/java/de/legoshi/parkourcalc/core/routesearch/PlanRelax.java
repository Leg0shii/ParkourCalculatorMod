package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;

final class PlanRelax {

    static final int SIDES = 4;
    static final double DISK_WEIGHT = 36.0;
    private static final double OPEN = 1.0e9;
    private static final double SAME = 1.0e-4;
    private static final double ARMIJO = 1.0e-4;
    private static final int STAGE_ROUNDS = 12;
    private static final double EFFORT = 3.0;
    private static final double AHEAD = WindowRows.AHEAD * 0.91;
    private static final double[] LEANS = {0.3, 0.1, 0.03, 0.01, 0.003, 0.001, 1.0e-4, 1.0e-4};
    private static final double PART = 0.01;
    private static final int PASSES = 16;
    private static final int SURE_PASS = 2;
    private static final double REFUSED = 0.09;
    private static final double[] FINE = {3.0, 1.0, 0.3, 0.1, 0.03, 0.01, 0.001};
    private static final double[] MIDDLE = {0.3, 0.03, 0.003};
    private static final double[] SHORT = {0.1, 0.01};
    private static final double[] FIRM = {0.01, 0.001};
    private static final double[] ALONG_LIMITS = {OPEN, 0.44, 0.34, 0.29, 0.28, 0.27, 0.27, 0.255};
    private static final double[] LIMITS = {OPEN, 0.51, 0.45, 0.40, 0.305, 0.265, 0.265, 0.25};
    private static final double END_FIRST = 1.0e-3;
    private static final double END_LAST = 1.0e-5;
    private static final double HOLD_FACTOR = 0.1;
    private static final double STAGE_GAP = 0.3;
    private static final double GAP = 1.0e-6;
    private static final double PRESSED = 0.98;
    private static final int LINE_ROUNDS = 25;
    private static final int GAINS = 10;
    private static final boolean LEAPS_STRAIGHT = Boolean.getBoolean("pkc.plan.leapsStraight");
    private static final double WEAK = 0.995;
    private static final int EVENED = 4;

    int n;
    private final double[] link = new double[6];
    double[] leaning;
    private double hold;
    private double holdFirst;
    private double holdLast;
    private double pulled;
    private double[] stages = FINE;
    private double[] limits = LIMITS;
    private boolean givesUp;
    boolean toGoal;
    boolean straight;
    boolean uneven;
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
    long turned;

    private final double[] gains;
    private final double[] turnX;
    private final double[] turnZ;
    private final double[] lastX;
    private final double[] lastZ;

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
        gains = new double[GAINS * mostTicks];
        turnX = new double[mostTicks];
        turnZ = new double[mostTicks];
        lastX = new double[mostTicks];
        lastZ = new double[mostTicks];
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

    private double[] pull() {
        double x = 0.0;
        double z = 0.0;
        double momentX = 0.0;
        double momentZ = 0.0;
        for (int t = n; t >= 1; t--) {
            int k = SIDES * t;
            x += force(k + 1, placeX[t]) - force(k, -placeX[t]);
            z += force(k + 3, placeZ[t]) - force(k + 2, -placeZ[t]);
            momentX = x + (t < n ? carryX[t] * momentX : 0.0);
            momentZ = z + (t < n ? carryZ[t] * momentZ : 0.0);
        }
        return new double[]{x, z, momentX, momentZ};
    }

    private double force(int side, double at) {
        return share[side] > 0.0 ? 2.0 * share[side] * Math.max(0.0, at - bound[side]) : 0.0;
    }

    void afresh() {
        System.arraycopy(nearX, 0, thrustX, 0, n);
        System.arraycopy(nearZ, 0, thrustZ, 0, n);
    }

    void hurry(boolean on) {
        stages = on ? SHORT : FINE;
    }

    double[] stages() {
        return stages;
    }

    void stages(double[] some) {
        stages = some;
    }

    boolean firm() {
        return stages == FIRM;
    }

    void stayFirm() {
        stages = FIRM;
    }

    void mayGiveUp(boolean on, boolean alongTrail) {
        if (stages != SHORT && stages != FIRM) {
            stages = toGoal && alongTrail ? MIDDLE : FINE;
        }
        givesUp = on;
        limits = alongTrail ? ALONG_LIMITS : LIMITS;
    }

    private boolean farOff(int pass, double cost) {
        return givesUp && stages == FINE && pass < limits.length && cost > limits[pass] * limits[pass];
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
                    || pass >= SURE_PASS && lower > REFUSED || refuseAbove == Double.MAX_VALUE && farOff(pass, best)) {
                break;
            }
        }
        leaning = pull();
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
            double heading = Angles.deg(Math.atan2(-bestX[j], bestZ[j]));
            if (length < WEAK * radius[j] && turnsAside(j, side)) {
                heading += side * Angles.deg(Math.acos(length / radius[j]));
                side = -side;
            }
            out[j] = heading;
        }
        return out;
    }

    private boolean turnsAside(int j, int side) {
        if (!LEAPS_STRAIGHT || evens(j, side)) {
            return true;
        }
        uneven = true;
        return !straight;
    }

    private boolean evens(int j, int side) {
        double off = across(j);
        int to = side > 0 ? Math.min(n - 1, j + EVENED) : j - 1;
        for (int k = side > 0 ? j + 1 : Math.max(0, j - EVENED); k <= to; k++) {
            if (across(k) >= 0.5 * off) {
                return true;
            }
        }
        return false;
    }

    private double across(int j) {
        double length = Math.sqrt(bestX[j] * bestX[j] + bestZ[j] * bestZ[j]);
        return length < WEAK * radius[j] ? Math.max(Math.abs(pushX[j]), Math.abs(pushZ[j])) * Math.sqrt(radius[j] * radius[j] - length * length) : 0.0;
    }

    private double pressing(int j) {
        boolean stopsX = pushX[j] == 0.0;
        double free = Math.max(-PRESSED * radius[j], Math.min(PRESSED * radius[j], stopsX ? bestZ[j] : bestX[j]));
        double press = Math.copySign(Math.sqrt(radius[j] * radius[j] - free * free), stopsX ? nearX[j] : nearZ[j]);
        return Angles.deg(stopsX ? Math.atan2(-press, free) : Math.atan2(-free, press));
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
        lower = 0.0;
        upper = Double.MAX_VALUE;
        for (hold = holdFirst; ; hold *= HOLD_FACTOR) {
            double now = follow(until);
            upper = Math.min(upper, now - pulled);
            for (int round = 0; round < STAGE_ROUNDS; round++) {
                rounds++;
                double fall = turn(until);
                double next = fall > 0.0 ? walk(now, fall, until) : now;
                upper = Math.min(upper, next - pulled);
                boolean enough = hold > END_LAST && fall <= Math.max(Math.max(gap, PART * lower), STAGE_GAP * now);
                boolean stuck = next >= now;
                now = next;
                if (enough || stuck) {
                    break;
                }
            }
            prove(until);
            if (hold <= holdLast || !wishes() && (lower > refuseAbove || upper - lower <= Math.max(gap, PART * lower))) {
                return lower;
            }
        }
    }

    private double walk(double now, double fall, int until) {
        System.arraycopy(thrustX, 0, lastX, 0, until);
        System.arraycopy(thrustZ, 0, lastZ, 0, until);
        double size = 1.0;
        for (int line = 0; line < LINE_ROUNDS; line++) {
            for (int j = 0; j < until; j++) {
                thrustX[j] = lastX[j] + size * turnX[j];
                thrustZ[j] = lastZ[j] + size * turnZ[j];
            }
            double next = follow(until);
            if (next < now - ARMIJO * size * fall) {
                return next;
            }
            size *= 0.4;
        }
        System.arraycopy(lastX, 0, thrustX, 0, until);
        System.arraycopy(lastZ, 0, thrustZ, 0, until);
        return follow(until);
    }

    private void prove(int until) {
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
            for (int side = k; side < k + SIDES; side++) {
                boolean alongX = side - k < 2;
                double at = alongX ? placeX[t] : placeZ[t];
                double free = alongX ? freeX[t] : freeZ[t];
                double sign = (side & 1) == 0 ? -1.0 : 1.0;
                double over = share[side] > 0.0 ? sign * at - bound[side] : 0.0;
                double w = over > 0.0 ? 2.0 * share[side] * over : 0.0;
                if (w > 0.0) {
                    lean += w * (sign * free - bound[side]);
                    bend += w * w / (4.0 * share[side]);
                    if (alongX) {
                        forceX += sign * w;
                    } else {
                        forceZ += sign * w;
                    }
                }
            }
            momentX = forceX + (t < until ? carryX[t] * momentX : 0.0);
            momentZ = forceZ + (t < until ? carryZ[t] * momentZ : 0.0);
            double px = pushX[t - 1] * momentX;
            double pz = pushZ[t - 1] * momentZ;
            double pull = px * px + pz * pz;
            flat += radius[t - 1] * Math.sqrt(pull);
            round += pull;
        }
        double most = lean - flat;
        if (most > 0.0 && !wishes()) {
            lower = Math.max(lower, most * most / (4.0 * (bend + round / (4.0 * DISK_WEIGHT))));
        }
    }

    private double turn(int until) {
        turned += until;
        double fall = 0.0;
        double p00 = 0.0;
        double p01 = 0.0;
        double p02 = 0.0;
        double p03 = 0.0;
        double p11 = 0.0;
        double p12 = 0.0;
        double p13 = 0.0;
        double p22 = 0.0;
        double p23 = 0.0;
        double p33 = 0.0;
        double q0 = -wishX;
        double q1 = -AHEAD * wishX;
        double q2 = -wishZ;
        double q3 = -AHEAD * wishZ;
        for (int t = until; t >= 1; t--) {
            int k = SIDES * t;
            double west = -placeX[t] - bound[k];
            double east = placeX[t] - bound[k + 1];
            double north = -placeZ[t] - bound[k + 2];
            double south = placeZ[t] - bound[k + 3];
            if (west > 0.0) {
                p00 += 2.0 * share[k];
                q0 -= 2.0 * share[k] * west;
            }
            if (east > 0.0) {
                p00 += 2.0 * share[k + 1];
                q0 += 2.0 * share[k + 1] * east;
            }
            if (north > 0.0) {
                p22 += 2.0 * share[k + 2];
                q2 -= 2.0 * share[k + 2] * north;
            }
            if (south > 0.0) {
                p22 += 2.0 * share[k + 3];
                q2 += 2.0 * share[k + 3] * south;
            }
            int j = t - 1;
            double bx = pushX[j];
            double bz = pushZ[j];
            double cx = carryX[j];
            double cz = carryZ[j];
            double ux = thrustX[j];
            double uz = thrustZ[j];
            double gx = 2.0 * hold * (ux - nearX[j]) + bx * (q0 + q1);
            double gz = 2.0 * hold * (uz - nearZ[j]) + bz * (q2 + q3);
            double hxx = 2.0 * hold;
            double hxz = 0.0;
            double hzz = 2.0 * hold;
            double length = Math.sqrt(ux * ux + uz * uz);
            if (length > radius[j]) {
                double ex = ux / length;
                double ez = uz / length;
                double wide = 2.0 * DISK_WEIGHT * (1.0 - radius[j] / length);
                double more = 2.0 * DISK_WEIGHT - wide;
                gx += 2.0 * DISK_WEIGHT * (length - radius[j]) * ex;
                gz += 2.0 * DISK_WEIGHT * (length - radius[j]) * ez;
                hxx += wide + more * ex * ex;
                hxz += more * ex * ez;
                hzz += wide + more * ez * ez;
            }
            double r0 = p00 + p01;
            double r1 = p01 + p11;
            double r2 = p02 + p12;
            double r3 = p03 + p13;
            double s2 = p22 + p23;
            double s3 = p23 + p33;
            hxx += bx * bx * (r0 + r1);
            hxz += bx * bz * (r2 + r3);
            hzz += bz * bz * (s2 + s3);
            double x0 = bx * r0;
            double x1 = bx * cx * (r0 + r1);
            double x2 = bx * r2;
            double x3 = bx * cz * (r2 + r3);
            double z0 = bz * (p02 + p03);
            double z1 = bz * cx * (r2 + r3);
            double z2 = bz * s2;
            double z3 = bz * cz * (s2 + s3);
            double det = 1.0 / (hxx * hzz - hxz * hxz);
            double ixx = hzz * det;
            double ixz = -hxz * det;
            double izz = hxx * det;
            double fx = ixx * gx + ixz * gz;
            double fz = ixz * gx + izz * gz;
            double kx0 = ixx * x0 + ixz * z0;
            double kx1 = ixx * x1 + ixz * z1;
            double kx2 = ixx * x2 + ixz * z2;
            double kx3 = ixx * x3 + ixz * z3;
            double kz0 = ixz * x0 + izz * z0;
            double kz1 = ixz * x1 + izz * z1;
            double kz2 = ixz * x2 + izz * z2;
            double kz3 = ixz * x3 + izz * z3;
            int g = GAINS * j;
            gains[g] = fx;
            gains[g + 1] = fz;
            gains[g + 2] = kx0;
            gains[g + 3] = kx1;
            gains[g + 4] = kx2;
            gains[g + 5] = kx3;
            gains[g + 6] = kz0;
            gains[g + 7] = kz1;
            gains[g + 8] = kz2;
            gains[g + 9] = kz3;
            fall += gx * fx + gz * fz;
            double a01 = cx * r0;
            double a03 = cz * (p02 + p03);
            double a11 = cx * cx * (r0 + r1);
            double a12 = cx * r2;
            double a13 = cx * cz * (r2 + r3);
            double a23 = cz * s2;
            double a33 = cz * cz * (s2 + s3);
            q1 = cx * (q0 + q1) - x1 * fx - z1 * fz;
            q3 = cz * (q2 + q3) - x3 * fx - z3 * fz;
            q0 -= x0 * fx + z0 * fz;
            q2 -= x2 * fx + z2 * fz;
            p00 -= x0 * kx0 + z0 * kz0;
            p01 = a01 - x0 * kx1 - z0 * kz1;
            p02 -= x0 * kx2 + z0 * kz2;
            p03 = a03 - x0 * kx3 - z0 * kz3;
            p11 = a11 - x1 * kx1 - z1 * kz1;
            p12 = a12 - x1 * kx2 - z1 * kz2;
            p13 = a13 - x1 * kx3 - z1 * kz3;
            p22 -= x2 * kx2 + z2 * kz2;
            p23 = a23 - x2 * kx3 - z2 * kz3;
            p33 = a33 - x3 * kx3 - z3 * kz3;
        }
        double x = 0.0;
        double moveX = 0.0;
        double z = 0.0;
        double moveZ = 0.0;
        for (int j = 0; j < until; j++) {
            int g = GAINS * j;
            double ux = -gains[g] - gains[g + 2] * x - gains[g + 3] * moveX - gains[g + 4] * z - gains[g + 5] * moveZ;
            double uz = -gains[g + 1] - gains[g + 6] * x - gains[g + 7] * moveX - gains[g + 8] * z - gains[g + 9] * moveZ;
            turnX[j] = ux;
            turnZ[j] = uz;
            moveX = carryX[j] * moveX + pushX[j] * ux;
            moveZ = carryZ[j] * moveZ + pushZ[j] * uz;
            x += moveX;
            z += moveZ;
        }
        return 0.5 * fall;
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
            return 0.0;
        }
        double over = at - bound[k];
        return over > 0.0 ? share[k] * over * over : 0.0;
    }
}

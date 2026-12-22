package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class PlanWholeChain {

    static final int SIDES = 4;
    static final double SLIDE = 0.15F;
    private static final int GAINS = 10;
    private static final double OPEN = 1.0e9;
    private static final double SAME = 1.0e-4;
    private static final double DISK = PlanRelax.DISK_WEIGHT;
    private static final double ARMIJO = 1.0e-4;
    private static final int LINES = 25;
    private static final int ROUNDS = 12;
    private static final int ACTIVE_ROUNDS = 14;
    private static final double ACTIVE_EDGE = 1.0e-13;
    private static final double ENOUGH = 1.0e-7;
    private static final double LOOSE = Double.parseDouble(System.getProperty("pkc.whole.loose", "1e-6"));
    private static final int CLOSE_ROUNDS = 40;
    private static final double SURE = 0.9;
    private static final double STALLED = 0.98;
    private static final int MOST_STALLS = 2;

    int n;
    final double[] carryX;
    final double[] carryZ;
    final double[] keepX;
    final double[] keepZ;
    final double[] pushX;
    final double[] pushZ;
    final double[] nearX;
    final double[] nearZ;
    final double[] radius;
    final double[] aimX;
    final double[] aimZ;
    final double[] aimLeast;
    final double[] freeX;
    final double[] freeZ;
    final boolean[] slides;
    final boolean[] caps;
    final double[] capX;
    final double[] capZ;
    final double[] placeX;
    final double[] placeZ;
    final double[] thrustX;
    final double[] thrustZ;
    double hold;
    double floor;
    double enough = Double.MAX_VALUE;
    long rounds;

    int rows;
    int[] tick = new int[256];
    double[] atX = new double[256];
    double[] moveX = new double[256];
    double[] atZ = new double[256];
    double[] moveZ = new double[256];
    double[] value = new double[256];
    private boolean[] active = new boolean[256];
    private int[] next = new int[256];
    private final int[] first;

    private final double[] bound;
    private final double[] before;
    private final double[] share;
    private final double[] gains;
    private final double[] turnX;
    private final double[] turnZ;
    private final double[] lastX;
    private final double[] lastZ;
    final double[] stepX;
    final double[] stepZ;
    private double pulled;
    private double[] towardX;
    private double[] towardZ;
    private final double[] ownX;
    private final double[] ownZ;

    PlanWholeChain(int most) {
        carryX = new double[most];
        carryZ = new double[most];
        keepX = new double[most];
        keepZ = new double[most];
        pushX = new double[most];
        pushZ = new double[most];
        nearX = new double[most];
        nearZ = new double[most];
        radius = new double[most];
        aimX = new double[most];
        aimZ = new double[most];
        aimLeast = new double[most];
        freeX = new double[most + 1];
        freeZ = new double[most + 1];
        slides = new boolean[most];
        caps = new boolean[most];
        capX = new double[most];
        capZ = new double[most];
        placeX = new double[most + 1];
        placeZ = new double[most + 1];
        thrustX = new double[most];
        thrustZ = new double[most];
        bound = new double[SIDES * (most + 1)];
        before = new double[SIDES * (most + 1)];
        share = new double[SIDES * (most + 1)];
        gains = new double[GAINS * most];
        first = new int[most + 1];
        turnX = new double[most];
        turnZ = new double[most];
        lastX = new double[most];
        lastZ = new double[most];
        stepX = new double[most + 1];
        stepZ = new double[most + 1];
        ownX = new double[most];
        ownZ = new double[most];
        towardX = nearX;
        towardZ = nearZ;
    }

    void afresh() {
        System.arraycopy(nearX, 0, thrustX, 0, n);
        System.arraycopy(nearZ, 0, thrustZ, 0, n);
    }

    void open() {
        Arrays.fill(bound, 0, SIDES * (n + 1), OPEN);
        Arrays.fill(share, 0, SIDES * (n + 1), 0.0);
    }

    void limit(int t, boolean alongX, boolean upper, double limit) {
        int side = SIDES * t + (alongX ? 0 : 2) + (upper ? 1 : 0);
        if (limit < bound[side] - SAME) {
            bound[side] = limit;
            share[side] = 1.0;
        } else if (limit <= bound[side] + SAME) {
            bound[side] = Math.min(bound[side], limit);
            share[side] += 1.0;
        }
    }

    double miss() {
        double sum = 0.0;
        for (int t = 1; t <= n; t++) {
            sum += limits(t) + (caps[t - 1] ? fast(stepX[t], capX[t - 1]) + fast(stepZ[t], capZ[t - 1]) : 0.0) + over(t - 1);
        }
        return sum;
    }

    private double limits(int t) {
        int k = SIDES * t;
        return past(k, -placeX[t]) + past(k + 1, placeX[t]) + past(k + 2, -placeZ[t]) + past(k + 3, placeZ[t]);
    }

    private double past(int side, double at) {
        double over = at - bound[side];
        return share[side] > 0.0 && over > 0.0 ? share[side] * over * over : 0.0;
    }

    void uncut() {
        for (int j = 0; j < n; j++) {
            caps[j] = slides[j];
            capX[j] = slides[j] ? SLIDE : OPEN;
            capZ[j] = capX[j];
        }
    }

    void cut(int axis, int j, double most) {
        double[] cap = axis == 0 ? capX : capZ;
        caps[j] = true;
        cap[j] = Math.min(cap[j], most);
    }

    private static double fast(double move, double most) {
        double over = Math.abs(move) - most;
        return over > 0.0 ? DISK * over * over : 0.0;
    }

    double hurried(int j) {
        return !caps[j] ? 0.0 : (capX[j] < SLIDE ? fast(stepX[j + 1], capX[j]) : 0.0) + (capZ[j] < SLIDE ? fast(stepZ[j + 1], capZ[j]) : 0.0);
    }

    double over(int j) {
        double over = Math.sqrt(thrustX[j] * thrustX[j] + thrustZ[j] * thrustZ[j]) - radius[j];
        double sum = over > 0.0 ? DISK * over * over : 0.0;
        double under = under(j);
        return under > 0.0 ? sum + DISK * under * under : sum;
    }

    private double under(int j) {
        return aimLeast[j] == 0.0 ? 0.0 : aimLeast[j] - aimX[j] * thrustX[j] - aimZ[j] * thrustZ[j];
    }

    void aimless() {
        Arrays.fill(aimLeast, 0, n, 0.0);
    }

    void aim(int j, double x, double z, double least) {
        aimX[j] = x;
        aimZ[j] = z;
        aimLeast[j] = least;
    }

    double bound(int t, int side) {
        double b = bound[SIDES * t + side];
        return b == OPEN ? Double.MAX_VALUE : b;
    }

    void remember() {
        System.arraycopy(bound, 0, before, 0, SIDES * (n + 1));
    }

    boolean unchanged() {
        for (int i = SIDES * (n + 1) - 1; i >= 0; i--) {
            if (Math.abs(bound[i] - before[i]) > 1.0e-12) {
                return false;
            }
        }
        return true;
    }

    double relax() {
        double now = follow();
        floor = 0.0;
        for (int round = 0; round < ROUNDS; round++) {
            rounds++;
            double fall = turn();
            if (floor > enough) {
                break;
            }
            double next = fall > 0.0 ? walk(now, fall) : now;
            boolean done = next >= now || fall <= Math.max(ENOUGH, 0.03 * now);
            now = next;
            if (done) {
                break;
            }
        }
        return now - pulled;
    }

    double close(double target) {
        towardX = ownX;
        towardZ = ownZ;
        hold = LOOSE;
        floor = 0.0;
        double now = 0.0;
        int stalls = 0;
        for (int round = 0; round < CLOSE_ROUNDS; round++) {
            System.arraycopy(thrustX, 0, ownX, 0, n);
            System.arraycopy(thrustZ, 0, ownZ, 0, n);
            now = follow();
            if (now <= target) {
                break;
            }
            rounds++;
            double fall = turn();
            if (floor >= SURE * now || floor > enough || fall <= 0.0) {
                break;
            }
            double next = walk(now, fall) - pulled;
            stalls = next > STALLED * now ? stalls + 1 : 0;
            now = next;
            if (stalls > MOST_STALLS) {
                break;
            }
        }
        towardX = nearX;
        towardZ = nearZ;
        return now;
    }

    private double walk(double now, double fall) {
        System.arraycopy(thrustX, 0, lastX, 0, n);
        System.arraycopy(thrustZ, 0, lastZ, 0, n);
        double size = 1.0;
        for (int line = 0; line < LINES; line++) {
            for (int j = 0; j < n; j++) {
                thrustX[j] = lastX[j] + size * turnX[j];
                thrustZ[j] = lastZ[j] + size * turnZ[j];
            }
            double next = follow();
            if (next < now - ARMIJO * size * fall) {
                return next;
            }
            size *= 0.4;
        }
        System.arraycopy(lastX, 0, thrustX, 0, n);
        System.arraycopy(lastZ, 0, thrustZ, 0, n);
        return follow();
    }

    double follow() {
        pulled = 0.0;
        double sum = 0.0;
        double mx = 0.0;
        double mz = 0.0;
        double x = 0.0;
        double z = 0.0;
        placeX[0] = freeX[0];
        placeZ[0] = freeZ[0];
        for (int t = 1; t <= n; t++) {
            int j = t - 1;
            mx = carryX[j] * mx + pushX[j] * thrustX[j];
            mz = carryZ[j] * mz + pushZ[j] * thrustZ[j];
            x = keepX[j] * x + mx;
            z = keepZ[j] * z + mz;
            placeX[t] = freeX[t] + x;
            placeZ[t] = freeZ[t] + z;
            stepX[t] = keepX[j] == 0.0 ? 0.0 : placeX[t] - placeX[j];
            stepZ[t] = keepZ[j] == 0.0 ? 0.0 : placeZ[t] - placeZ[j];
            sum += limits(t) + over(j);
            if (caps[j]) {
                sum += fast(stepX[t], capX[j]) + fast(stepZ[t], capZ[j]);
            }
            double dx = thrustX[j] - towardX[j];
            double dz = thrustZ[j] - towardZ[j];
            pulled += hold * (dx * dx + dz * dz);
        }
        return sum + pulled;
    }

    void stopGains(double[] alongX, double[] alongZ) {
        double c0 = 0.0;
        double c1 = 0.0;
        double c2 = 0.0;
        double c3 = 0.0;
        for (int t = n; t >= 1; t--) {
            int k = SIDES * t;
            int j = t - 1;
            c0 += pull(k + 1, placeX[t]) - pull(k, -placeX[t]);
            c2 += pull(k + 3, placeZ[t]) - pull(k + 2, -placeZ[t]);
            if (caps[j]) {
                c1 += Math.copySign(2.0 * DISK * Math.max(0.0, Math.abs(stepX[t]) - capX[j]), stepX[t]);
                c3 += Math.copySign(2.0 * DISK * Math.max(0.0, Math.abs(stepZ[t]) - capZ[j]), stepZ[t]);
            }
            c1 = carryX[j] * (c0 + c1);
            c3 = carryZ[j] * (c2 + c3);
            alongX[j] = j > 0 ? c1 * stepX[j] : 0.0;
            alongZ[j] = j > 0 ? c3 * stepZ[j] : 0.0;
            c0 *= keepX[j];
            c2 *= keepZ[j];
        }
    }

    private double pull(int side, double at) {
        double over = at - bound[side];
        return over > 0.0 ? 2.0 * share[side] * over : 0.0;
    }

    private double turn() {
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
        double q0 = 0.0;
        double q1 = 0.0;
        double q2 = 0.0;
        double q3 = 0.0;
        double c0 = 0.0;
        double c1 = 0.0;
        double c2 = 0.0;
        double c3 = 0.0;
        double gain = 0.0;
        double cost = 0.0;
        for (int t = n; t >= 1; t--) {
            int k = SIDES * t;
            int j = t - 1;
            for (int side = 0; side < 2; side++) {
                double sign = side == 0 ? -1.0 : 1.0;
                double x = sign * placeX[t] - bound[k + side];
                double z = sign * placeZ[t] - bound[k + 2 + side];
                if (x > 0.0) {
                    p00 += 2.0 * share[k + side];
                    double weight = 2.0 * share[k + side] * x;
                    q0 += sign * weight;
                    c0 += sign * weight;
                    gain += weight * (sign * freeX[t] - bound[k + side]);
                    cost += 0.5 * weight * x;
                }
                if (z > 0.0) {
                    p22 += 2.0 * share[k + 2 + side];
                    double weight = 2.0 * share[k + 2 + side] * z;
                    q2 += sign * weight;
                    c2 += sign * weight;
                    gain += weight * (sign * freeZ[t] - bound[k + 2 + side]);
                    cost += 0.5 * weight * z;
                }
            }
            if (caps[j]) {
                double x = Math.abs(stepX[t]) - capX[j];
                double z = Math.abs(stepZ[t]) - capZ[j];
                if (x > 0.0) {
                    p11 += 2.0 * DISK;
                    double weight = 2.0 * DISK * x;
                    q1 += Math.copySign(weight, stepX[t]);
                    c1 += Math.copySign(weight, stepX[t]);
                    gain += weight * (Math.copySign(1.0, stepX[t]) * (freeX[t] - freeX[j]) - capX[j]);
                    cost += 0.5 * weight * x;
                }
                if (z > 0.0) {
                    p33 += 2.0 * DISK;
                    double weight = 2.0 * DISK * z;
                    q3 += Math.copySign(weight, stepZ[t]);
                    c3 += Math.copySign(weight, stepZ[t]);
                    gain += weight * (Math.copySign(1.0, stepZ[t]) * (freeZ[t] - freeZ[j]) - capZ[j]);
                    cost += 0.5 * weight * z;
                }
            }
            double bx = pushX[j];
            double bz = pushZ[j];
            double cx = carryX[j];
            double cz = carryZ[j];
            double ex = keepX[j];
            double ez = keepZ[j];
            double pullX = bx * (c0 + c1);
            double pullZ = bz * (c2 + c3);
            double under = under(j);
            if (under > 0.0) {
                double weight = 2.0 * DISK * under;
                pullX -= weight * aimX[j];
                pullZ -= weight * aimZ[j];
                gain += weight * aimLeast[j];
                cost += 0.5 * weight * under;
            }
            double pull = pullX * pullX + pullZ * pullZ;
            gain -= radius[j] * Math.sqrt(pull);
            cost += pull / (4.0 * DISK);
            c1 = cx * (c0 + c1);
            c0 = ex * c0;
            c3 = cz * (c2 + c3);
            c2 = ez * c2;
            double ux = thrustX[j];
            double uz = thrustZ[j];
            double gx = 2.0 * hold * (ux - towardX[j]) + bx * (q0 + q1);
            double gz = 2.0 * hold * (uz - towardZ[j]) + bz * (q2 + q3);
            double hxx = 2.0 * hold;
            double hxz = 0.0;
            double hzz = 2.0 * hold;
            double length = Math.sqrt(ux * ux + uz * uz);
            if (length > radius[j]) {
                double nx = ux / length;
                double nz = uz / length;
                double wide = 2.0 * DISK * (1.0 - radius[j] / length);
                double more = 2.0 * DISK - wide;
                gx += 2.0 * DISK * (length - radius[j]) * nx;
                gz += 2.0 * DISK * (length - radius[j]) * nz;
                hxx += wide + more * nx * nx;
                hxz += more * nx * nz;
                hzz += wide + more * nz * nz;
            }
            if (under > 0.0) {
                gx -= 2.0 * DISK * under * aimX[j];
                gz -= 2.0 * DISK * under * aimZ[j];
                hxx += 2.0 * DISK * aimX[j] * aimX[j];
                hxz += 2.0 * DISK * aimX[j] * aimZ[j];
                hzz += 2.0 * DISK * aimZ[j] * aimZ[j];
            }
            double r0 = p00 + p01;
            double r1 = p01 + p11;
            double r2 = p02 + p12;
            double r3 = p03 + p13;
            double s0 = p02 + p03;
            double s1 = p12 + p13;
            double s2 = p22 + p23;
            double s3 = p23 + p33;
            hxx += bx * bx * (r0 + r1);
            hxz += bx * bz * (r2 + r3);
            hzz += bz * bz * (s2 + s3);
            double x0 = bx * ex * r0;
            double x1 = bx * cx * (r0 + r1);
            double x2 = bx * ez * r2;
            double x3 = bx * cz * (r2 + r3);
            double z0 = bz * ex * s0;
            double z1 = bz * cx * (s0 + s1);
            double z2 = bz * ez * s2;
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
            double a00 = ex * ex * p00;
            double a01 = ex * cx * r0;
            double a02 = ex * ez * p02;
            double a03 = ex * cz * s0;
            double a11 = cx * cx * (r0 + r1);
            double a12 = cx * ez * r2;
            double a13 = cx * cz * (r2 + r3);
            double a22 = ez * ez * p22;
            double a23 = ez * cz * s2;
            double a33 = cz * cz * (s2 + s3);
            q1 = cx * (q0 + q1) - x1 * fx - z1 * fz;
            q3 = cz * (q2 + q3) - x3 * fx - z3 * fz;
            q0 = ex * q0 - x0 * fx - z0 * fz;
            q2 = ez * q2 - x2 * fx - z2 * fz;
            p00 = a00 - x0 * kx0 - z0 * kz0;
            p01 = a01 - x0 * kx1 - z0 * kz1;
            p02 = a02 - x0 * kx2 - z0 * kz2;
            p03 = a03 - x0 * kx3 - z0 * kz3;
            p11 = a11 - x1 * kx1 - z1 * kz1;
            p12 = a12 - x1 * kx2 - z1 * kz2;
            p13 = a13 - x1 * kx3 - z1 * kz3;
            p22 = a22 - x2 * kx2 - z2 * kz2;
            p23 = a23 - x2 * kx3 - z2 * kz3;
            p33 = a33 - x3 * kx3 - z3 * kz3;
        }
        double x = 0.0;
        double mx = 0.0;
        double z = 0.0;
        double mz = 0.0;
        for (int j = 0; j < n; j++) {
            int g = GAINS * j;
            double ux = -gains[g] - gains[g + 2] * x - gains[g + 3] * mx - gains[g + 4] * z - gains[g + 5] * mz;
            double uz = -gains[g + 1] - gains[g + 6] * x - gains[g + 7] * mx - gains[g + 8] * z - gains[g + 9] * mz;
            turnX[j] = ux;
            turnZ[j] = uz;
            mx = carryX[j] * mx + pushX[j] * ux;
            mz = carryZ[j] * mz + pushZ[j] * uz;
            x = keepX[j] * x + mx;
            z = keepZ[j] * z + mz;
        }
        floor = Math.max(floor, gain > 0.0 && cost > 0.0 ? gain * gain / (4.0 * cost) : 0.0);
        return 0.5 * fall;
    }

    void row(int t, double x, double moveOfX, double z, double moveOfZ, double v) {
        if (rows == tick.length) {
            int room = 2 * rows;
            tick = Arrays.copyOf(tick, room);
            atX = Arrays.copyOf(atX, room);
            moveX = Arrays.copyOf(moveX, room);
            atZ = Arrays.copyOf(atZ, room);
            moveZ = Arrays.copyOf(moveZ, room);
            value = Arrays.copyOf(value, room);
            active = Arrays.copyOf(active, room);
            next = Arrays.copyOf(next, room);
        }
        tick[rows] = t;
        atX[rows] = x;
        moveX[rows] = moveOfX;
        atZ[rows] = z;
        moveZ[rows] = moveOfZ;
        value[rows++] = v;
    }

    double[] headings(double damping) {
        double[] out = new double[n];
        Arrays.fill(first, 0, n + 1, -1);
        for (int k = 0; k < rows; k++) {
            active[k] = value[k] > 0.0;
            next[k] = first[tick[k]];
            first[tick[k]] = k;
        }
        for (int round = 0; round < ACTIVE_ROUNDS; round++) {
            rounds++;
            swing(out, damping);
            boolean changed = false;
            double x = 0.0;
            double mx = 0.0;
            double z = 0.0;
            double mz = 0.0;
            for (int j = 0; j <= n; j++) {
                for (int k = first[j]; k >= 0; k = next[k]) {
                    boolean now = value[k] + atX[k] * x + moveX[k] * mx + atZ[k] * z + moveZ[k] * mz > ACTIVE_EDGE;
                    changed |= now != active[k];
                    active[k] = now;
                }
                if (j < n) {
                    mx = carryX[j] * mx - pushX[j] * nearZ[j] * out[j];
                    mz = carryZ[j] * mz + pushZ[j] * nearX[j] * out[j];
                    x = keepX[j] * x + mx;
                    z = keepZ[j] * z + mz;
                }
            }
            if (!changed) {
                break;
            }
        }
        return out;
    }

    private void swing(double[] out, double damping) {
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
        double q0 = 0.0;
        double q1 = 0.0;
        double q2 = 0.0;
        double q3 = 0.0;
        for (int t = n; t >= 1; t--) {
            for (int k = first[t]; k >= 0; k = next[k]) {
                if (active[k]) {
                    double a = atX[k];
                    double b = moveX[k];
                    double c = atZ[k];
                    double d = moveZ[k];
                    double v = value[k];
                    p00 += a * a;
                    p01 += a * b;
                    p02 += a * c;
                    p03 += a * d;
                    p11 += b * b;
                    p12 += b * c;
                    p13 += b * d;
                    p22 += c * c;
                    p23 += c * d;
                    p33 += d * d;
                    q0 += a * v;
                    q1 += b * v;
                    q2 += c * v;
                    q3 += d * v;
                }
            }
            int j = t - 1;
            double bx = -pushX[j] * nearZ[j];
            double bz = pushZ[j] * nearX[j];
            double cx = carryX[j];
            double cz = carryZ[j];
            double ex = keepX[j];
            double ez = keepZ[j];
            double w0 = bx * (p00 + p01) + bz * (p02 + p03);
            double w1 = bx * (p01 + p11) + bz * (p12 + p13);
            double w2 = bx * (p02 + p12) + bz * (p22 + p23);
            double w3 = bx * (p03 + p13) + bz * (p23 + p33);
            double inverse = 1.0 / (damping + bx * (w0 + w1) + bz * (w2 + w3));
            double f = inverse * (bx * (q0 + q1) + bz * (q2 + q3));
            double y0 = ex * w0;
            double y1 = cx * (w0 + w1);
            double y2 = ez * w2;
            double y3 = cz * (w2 + w3);
            int g = GAINS * j;
            gains[g] = f;
            gains[g + 1] = inverse * y0;
            gains[g + 2] = inverse * y1;
            gains[g + 3] = inverse * y2;
            gains[g + 4] = inverse * y3;
            double a00 = ex * ex * p00;
            double a01 = ex * cx * (p00 + p01);
            double a02 = ex * ez * p02;
            double a03 = ex * cz * (p02 + p03);
            double a11 = cx * cx * (p00 + 2.0 * p01 + p11);
            double a12 = cx * ez * (p02 + p12);
            double a13 = cx * cz * (p02 + p03 + p12 + p13);
            double a22 = ez * ez * p22;
            double a23 = ez * cz * (p22 + p23);
            double a33 = cz * cz * (p22 + 2.0 * p23 + p33);
            q1 = cx * (q0 + q1) - y1 * f;
            q3 = cz * (q2 + q3) - y3 * f;
            q0 = ex * q0 - y0 * f;
            q2 = ez * q2 - y2 * f;
            p00 = a00 - y0 * y0 * inverse;
            p01 = a01 - y0 * y1 * inverse;
            p02 = a02 - y0 * y2 * inverse;
            p03 = a03 - y0 * y3 * inverse;
            p11 = a11 - y1 * y1 * inverse;
            p12 = a12 - y1 * y2 * inverse;
            p13 = a13 - y1 * y3 * inverse;
            p22 = a22 - y2 * y2 * inverse;
            p23 = a23 - y2 * y3 * inverse;
            p33 = a33 - y3 * y3 * inverse;
        }
        double x = 0.0;
        double mx = 0.0;
        double z = 0.0;
        double mz = 0.0;
        for (int j = 0; j < n; j++) {
            int g = GAINS * j;
            double u = -gains[g] - gains[g + 1] * x - gains[g + 2] * mx - gains[g + 3] * z - gains[g + 4] * mz;
            out[j] = u;
            mx = carryX[j] * mx - pushX[j] * nearZ[j] * u;
            mz = carryZ[j] * mz + pushZ[j] * nearX[j] * u;
            x = keepX[j] * x + mx;
            z = keepZ[j] * z + mz;
        }
    }
}

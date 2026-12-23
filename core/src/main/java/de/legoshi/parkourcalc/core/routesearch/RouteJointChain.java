package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class RouteJointChain {

    static final double OPEN = 1.0e9;
    static final double DISK_WEIGHT = 36.0;
    private static final double ARMIJO = 1.0e-4;
    private static final int LINE_ROUNDS = 18;
    private static final double ROUGH = Double.parseDouble(System.getProperty("pkc.route.jointRough", "0.03"));
    static final double CLAMP = 0.15F;
    private static final int GAINS = 10;

    int n;
    int from;
    double startX;
    double startZ;
    double moveX;
    double moveZ;
    final double[] carryX;
    final double[] carryZ;
    final double[] driftX;
    final double[] driftZ;
    final double[] radius;
    final boolean[] stopX;
    final boolean[] stopZ;
    final double[] wallX;
    final double[] wallZ;
    final double[] low;
    final double[] high;
    final double[] lowMove;
    final double[] highMove;
    final double[] lowLead;
    final double[] highLead;
    final double[] lead;
    final boolean[] full;
    final boolean[] clamps;
    final boolean[] heldX;
    final boolean[] heldZ;
    final double[] nearX;
    final double[] nearZ;
    final double[] thrustX;
    final double[] thrustZ;
    final double[] placeX;
    final double[] placeZ;
    final double[] goneX;
    final double[] goneZ;
    final double[] meantX;
    final double[] meantZ;
    double hold;
    double pulled;
    long rounds;
    double[] tiltFrom;
    double[] tiltTo;
    int tiltAt;
    double left;

    private final double[] gains;
    private final double[] turnX;
    private final double[] turnZ;
    private final double[] lastX;
    private final double[] lastZ;

    RouteJointChain(int most) {
        carryX = new double[most + 1];
        carryZ = new double[most + 1];
        driftX = new double[most + 1];
        driftZ = new double[most + 1];
        radius = new double[most];
        stopX = new boolean[most];
        stopZ = new boolean[most];
        wallX = new double[most];
        wallZ = new double[most];
        low = new double[2 * most + 2];
        high = new double[2 * most + 2];
        lowMove = new double[2 * most + 2];
        highMove = new double[2 * most + 2];
        lowLead = new double[2 * most + 2];
        highLead = new double[2 * most + 2];
        lead = new double[most + 1];
        full = new boolean[most];
        clamps = new boolean[most];
        heldX = new boolean[most];
        heldZ = new boolean[most];
        nearX = new double[most];
        nearZ = new double[most];
        thrustX = new double[most];
        thrustZ = new double[most];
        placeX = new double[most + 1];
        placeZ = new double[most + 1];
        goneX = new double[most + 1];
        goneZ = new double[most + 1];
        meantX = new double[most + 1];
        meantZ = new double[most + 1];
        gains = new double[GAINS * most];
        turnX = new double[most];
        turnZ = new double[most];
        lastX = new double[most];
        lastZ = new double[most];
    }

    void open() {
        Arrays.fill(low, -OPEN);
        Arrays.fill(high, OPEN);
        Arrays.fill(lowMove, -OPEN);
        Arrays.fill(highMove, OPEN);
        Arrays.fill(lead, 0.0);
    }

    private static double miss(double at, double low, double high) {
        return at < low ? at - low : at > high ? at - high : 0.0;
    }

    double leadMiss(int j, boolean alongX) {
        int k = 2 * (j + 1) + (alongX ? 0 : 1);
        if (alongX ? stopX[j] : stopZ[j]) {
            return 0.0;
        }
        double at = alongX ? meantX[j + 1] + lead[j + 1] * goneX[j + 1] : meantZ[j + 1] + lead[j + 1] * goneZ[j + 1];
        return miss(at, lowLead[k], highLead[k]);
    }

    double follow() {
        double sum = 0.0;
        pulled = 0.0;
        double x = startX;
        double z = startZ;
        double mx = moveX;
        double mz = moveZ;
        placeX[from] = x;
        placeZ[from] = z;
        for (int t = from; t < n; t++) {
            double ux = thrustX[t];
            double uz = thrustZ[t];
            mx = carryX[t] * mx + driftX[t] + ux;
            mz = carryZ[t] * mz + driftZ[t] + uz;
            if (clamps[t]) {
                heldX[t] = Math.abs(mx) > CLAMP;
                heldZ[t] = Math.abs(mz) > CLAMP;
                mx = Math.max(-CLAMP, Math.min(CLAMP, mx));
                mz = Math.max(-CLAMP, Math.min(CLAMP, mz));
            }
            x += mx;
            z += mz;
            goneX[t + 1] = mx;
            goneZ[t + 1] = mz;
            meantX[t + 1] = x;
            meantZ[t + 1] = z;
            int k = 2 * (t + 1);
            double a = miss(x, low[k], high[k]);
            double b = miss(z, low[k + 1], high[k + 1]);
            double c = miss(mx, lowMove[k], highMove[k]);
            double d = miss(mz, lowMove[k + 1], highMove[k + 1]);
            sum += a * a + b * b + c * c + d * d;
            if (lead[t + 1] != 0.0) {
                double e = stopX[t] ? 0.0 : miss(x + lead[t + 1] * mx, lowLead[k], highLead[k]);
                double f = stopZ[t] ? 0.0 : miss(z + lead[t + 1] * mz, lowLead[k + 1], highLead[k + 1]);
                sum += e * e + f * f;
            }
            double over = Math.sqrt(ux * ux + uz * uz) - radius[t];
            if (over > 0.0) {
                sum += DISK_WEIGHT * over * over;
            }
            if (full[t]) {
                double lack = radius[t] - (ux * nearX[t] + uz * nearZ[t]) / radius[t];
                if (lack > 0.0) {
                    sum += DISK_WEIGHT * lack * lack;
                }
            }
            double dx = ux - nearX[t];
            double dz = uz - nearZ[t];
            pulled += hold * (dx * dx + dz * dz);
            if (stopX[t]) {
                x = wallX[t];
                mx = 0.0;
            }
            if (stopZ[t]) {
                z = wallZ[t];
                mz = 0.0;
            }
            placeX[t + 1] = x;
            placeZ[t + 1] = z;
            if (tiltFrom != null && t + 1 == tiltAt) {
                sum -= lean(tiltFrom, x, mx, z, mz);
            }
            if (tiltTo != null && t + 1 == n) {
                sum += lean(tiltTo, x, mx, z, mz);
            }
        }
        return sum + pulled;
    }

    private static double lean(double[] tilt, double x, double mx, double z, double mz) {
        return tilt[0] * (x - tilt[4]) + tilt[1] * (mx - tilt[5]) + tilt[2] * (z - tilt[6]) + tilt[3] * (mz - tilt[7]);
    }

    boolean tilted() {
        return tiltFrom != null || tiltTo != null;
    }

    void slopes(double[] onX, double[] onZ) {
        double q0 = 0.0;
        double q1 = 0.0;
        double q2 = 0.0;
        double q3 = 0.0;
        for (int j = n - 1; j >= from; j--) {
            if (stopX[j]) {
                q0 = q1 = 0.0;
            }
            if (stopZ[j]) {
                q2 = q3 = 0.0;
            }
            int k = 2 * (j + 1);
            q0 += 2.0 * miss(meantX[j + 1], low[k], high[k]);
            q2 += 2.0 * miss(meantZ[j + 1], low[k + 1], high[k + 1]);
            q1 += 2.0 * miss(goneX[j + 1], lowMove[k], highMove[k]);
            q3 += 2.0 * miss(goneZ[j + 1], lowMove[k + 1], highMove[k + 1]);
            if (lead[j + 1] != 0.0) {
                double e = 2.0 * leadMiss(j, true);
                double f = 2.0 * leadMiss(j, false);
                q0 += e;
                q1 += lead[j + 1] * e;
                q2 += f;
                q3 += lead[j + 1] * f;
            }
            onX[j] = clamps[j] && heldX[j] ? 0.0 : q0 + q1;
            onZ[j] = clamps[j] && heldZ[j] ? 0.0 : q2 + q3;
            q1 = carryX[j] * onX[j];
            q3 = carryZ[j] * onZ[j];
        }
    }

    double[] prices(int at) {
        double q0 = 0.0;
        double q1 = 0.0;
        double q2 = 0.0;
        double q3 = 0.0;
        for (int j = n - 1; j >= at; j--) {
            if (stopX[j]) {
                q0 = q1 = 0.0;
            }
            if (stopZ[j]) {
                q2 = q3 = 0.0;
            }
            int k = 2 * (j + 1);
            q0 += 2.0 * miss(meantX[j + 1], low[k], high[k]);
            q2 += 2.0 * miss(meantZ[j + 1], low[k + 1], high[k + 1]);
            q1 += 2.0 * miss(goneX[j + 1], lowMove[k], highMove[k]);
            q3 += 2.0 * miss(goneZ[j + 1], lowMove[k + 1], highMove[k + 1]);
            if (lead[j + 1] != 0.0) {
                double e = 2.0 * leadMiss(j, true);
                double f = 2.0 * leadMiss(j, false);
                q0 += e;
                q1 += lead[j + 1] * e;
                q2 += f;
                q3 += lead[j + 1] * f;
            }
            q1 = clamps[j] && heldX[j] ? 0.0 : carryX[j] * (q0 + q1);
            q3 = clamps[j] && heldZ[j] ? 0.0 : carryZ[j] * (q2 + q3);
        }
        return new double[]{q0, q1, q2, q3, placeX[at], goneX[at], placeZ[at], goneZ[at]};
    }

    double newton(double first, double last, int most) {
        double now = 0.0;
        for (hold = first; ; hold = Math.max(last, hold * 0.1)) {
            now = follow();
            for (int round = 0; round < most; round++) {
                rounds++;
                double fall = turn();
                left = fall;
                double next = fall > 0.0 ? walk(now, fall) : now;
                boolean stuck = next >= now - 1.0e-9 * Math.abs(now);
                now = next;
                if (stuck || fall < (tilted() ? 1.0e-9 * Math.abs(now) : 1.0e-12 + (hold > last ? ROUGH : 1.0e-3) * now)) {
                    break;
                }
            }
            if (hold <= last) {
                return now - pulled;
            }
        }
    }

    private double walk(double now, double fall) {
        System.arraycopy(thrustX, 0, lastX, 0, n);
        System.arraycopy(thrustZ, 0, lastZ, 0, n);
        double size = 1.0;
        for (int line = 0; line < LINE_ROUNDS; line++) {
            for (int j = from; j < n; j++) {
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
        for (int j = n - 1; j >= from; j--) {
            if (tiltTo != null && j == n - 1) {
                q0 += tiltTo[0];
                q1 += tiltTo[1];
                q2 += tiltTo[2];
                q3 += tiltTo[3];
            }
            if (tiltFrom != null && j == tiltAt - 1) {
                q0 -= tiltFrom[0];
                q1 -= tiltFrom[1];
                q2 -= tiltFrom[2];
                q3 -= tiltFrom[3];
            }
            if (stopX[j]) {
                p00 = p01 = p02 = p03 = p11 = p12 = p13 = 0.0;
                q0 = q1 = 0.0;
            }
            if (stopZ[j]) {
                p02 = p03 = p12 = p13 = p22 = p23 = p33 = 0.0;
                q2 = q3 = 0.0;
            }
            int k = 2 * (j + 1);
            double a = miss(meantX[j + 1], low[k], high[k]);
            double b = miss(meantZ[j + 1], low[k + 1], high[k + 1]);
            double c = miss(goneX[j + 1], lowMove[k], highMove[k]);
            double d = miss(goneZ[j + 1], lowMove[k + 1], highMove[k + 1]);
            if (c != 0.0) {
                p11 += 2.0;
                q1 += 2.0 * c;
            }
            if (d != 0.0) {
                p33 += 2.0;
                q3 += 2.0 * d;
            }
            if (a != 0.0) {
                p00 += 2.0;
                q0 += 2.0 * a;
            }
            if (b != 0.0) {
                p22 += 2.0;
                q2 += 2.0 * b;
            }
            if (lead[j + 1] != 0.0) {
                double by = lead[j + 1];
                double e = leadMiss(j, true);
                double f = leadMiss(j, false);
                if (e != 0.0) {
                    p00 += 2.0;
                    p01 += 2.0 * by;
                    p11 += 2.0 * by * by;
                    q0 += 2.0 * e;
                    q1 += 2.0 * by * e;
                }
                if (f != 0.0) {
                    p22 += 2.0;
                    p23 += 2.0 * by;
                    p33 += 2.0 * by * by;
                    q2 += 2.0 * f;
                    q3 += 2.0 * by * f;
                }
            }
            boolean heldNowX = clamps[j] && heldX[j];
            boolean heldNowZ = clamps[j] && heldZ[j];
            double bx = heldNowX ? 0.0 : 1.0;
            double bz = heldNowZ ? 0.0 : 1.0;
            double cx = bx * carryX[j];
            double cz = bz * carryZ[j];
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
            if (full[j]) {
                double ex = nearX[j] / radius[j];
                double ez = nearZ[j] / radius[j];
                double lack = radius[j] - (ux * ex + uz * ez);
                if (lack > 0.0) {
                    gx -= 2.0 * DISK_WEIGHT * lack * ex;
                    gz -= 2.0 * DISK_WEIGHT * lack * ez;
                    hxx += 2.0 * DISK_WEIGHT * ex * ex;
                    hxz += 2.0 * DISK_WEIGHT * ex * ez;
                    hzz += 2.0 * DISK_WEIGHT * ez * ez;
                }
            }
            double r0 = p00 + p01;
            double r1 = p01 + p11;
            double r2 = p02 + p12;
            double r3 = p03 + p13;
            double l2 = p02 + p03;
            double s2 = p22 + p23;
            double s3 = p23 + p33;
            hxx += bx * (r0 + r1);
            hxz += bx * bz * (r2 + r3);
            hzz += bz * (s2 + s3);
            double x0 = bx * r0;
            double x1 = cx * (r0 + r1);
            double x2 = bx * r2;
            double x3 = bx * cz * (r2 + r3);
            double z0 = bz * l2;
            double z1 = bz * cx * (r2 + r3);
            double z2 = bz * s2;
            double z3 = cz * (s2 + s3);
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
            double n01 = cx * r0;
            double n03 = cz * l2;
            double n11 = cx * cx * (r0 + r1);
            double n12 = cx * r2;
            double n13 = cx * cz * (r2 + r3);
            double n23 = cz * s2;
            double n33 = cz * cz * (s2 + s3);
            q1 = cx * (q0 + q1) - x1 * fx - z1 * fz;
            q3 = cz * (q2 + q3) - x3 * fx - z3 * fz;
            q0 -= x0 * fx + z0 * fz;
            q2 -= x2 * fx + z2 * fz;
            p00 -= x0 * kx0 + z0 * kz0;
            p01 = n01 - x0 * kx1 - z0 * kz1;
            p02 -= x0 * kx2 + z0 * kz2;
            p03 = n03 - x0 * kx3 - z0 * kz3;
            p11 = n11 - x1 * kx1 - z1 * kz1;
            p12 = n12 - x1 * kx2 - z1 * kz2;
            p13 = n13 - x1 * kx3 - z1 * kz3;
            p22 -= x2 * kx2 + z2 * kz2;
            p23 = n23 - x2 * kx3 - z2 * kz3;
            p33 = n33 - x3 * kx3 - z3 * kz3;
        }
        double x = 0.0;
        double mx = 0.0;
        double z = 0.0;
        double mz = 0.0;
        for (int j = from; j < n; j++) {
            int g = GAINS * j;
            double ux = -gains[g] - gains[g + 2] * x - gains[g + 3] * mx - gains[g + 4] * z - gains[g + 5] * mz;
            double uz = -gains[g + 1] - gains[g + 6] * x - gains[g + 7] * mx - gains[g + 8] * z - gains[g + 9] * mz;
            turnX[j] = ux;
            turnZ[j] = uz;
            mx = clamps[j] && heldX[j] ? 0.0 : carryX[j] * mx + ux;
            mz = clamps[j] && heldZ[j] ? 0.0 : carryZ[j] * mz + uz;
            x += mx;
            z += mz;
            if (stopX[j]) {
                x = 0.0;
                mx = 0.0;
            }
            if (stopZ[j]) {
                z = 0.0;
                mz = 0.0;
            }
        }
        return 0.5 * fall;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class WindowArc {

    private static final int MOST = WindowRollout.MAX_TICKS;
    private static final int ACTIVE_ROUNDS = 6;
    private static final double ACTIVE_EDGE = 1.0e-13;
    private static final int PARTS = 3;
    private static final double SMALLER = 0.3;
    private static final double LEAST_GAIN = 1.0e-9;
    private static final double SMALL = 0.02;

    private final WindowRollout rollout;
    private final WindowMath math;
    private final WindowChain chain;
    private final double[] angle = new double[MOST];
    private final double[] step = new double[MOST];
    private final double[] bend = new double[MOST];
    private final double[] feedX = new double[MOST];
    private final double[] feedZ = new double[MOST];
    private final double[] feedMoveX = new double[MOST];
    private final double[] feedMoveZ = new double[MOST];
    private final double[] feed = new double[MOST];
    private final double[] movedX = new double[MOST + 1];
    private final double[] movedZ = new double[MOST + 1];
    private final double[] pullX = new double[MOST + 1];
    private final double[] pullZ = new double[MOST + 1];
    private final double[] backX = new double[MOST + 1];
    private final double[] backZ = new double[MOST + 1];
    private final double[][] sums = new double[MOST + 1][14];
    private final boolean[] any = new boolean[MOST + 1];
    private boolean[] active = new boolean[0];
    private int count;
    private int size;

    WindowArc(WindowRollout rollout, WindowMath math, WindowChain chain) {
        this.rollout = rollout;
        this.math = math;
        this.chain = chain;
    }

    double[] step(double damping) {
        size = chain.size;
        count = chain.count;
        if (active.length < count) {
            active = new boolean[2 * count];
        }
        double cost = cost();
        bend(damping);
        solve();
        double part = 1.0;
        for (int tries = 0; tries < PARTS; tries++) {
            if (turned(part) < cost * (1.0 - LEAST_GAIN)) {
                accept(part);
                return angle;
            }
            part *= SMALLER;
        }
        Arrays.fill(angle, 0, size, 0.0);
        return angle;
    }

    private double cost() {
        double sum = 0.0;
        for (int k = 0; k < count; k++) {
            double v = chain.value[k];
            sum += v > 0.0 ? v * v : 0.0;
        }
        return sum;
    }

    private void bend(double damping) {
        gather();
        for (int j = 0; j < size; j++) {
            bend[j] = damping + Math.abs(pullX[j] * rollout.thrustX[j] + pullZ[j] * rollout.thrustZ[j]);
        }
    }

    private void gather() {
        Arrays.fill(backX, 0, size + 1, 0.0);
        Arrays.fill(backZ, 0, size + 1, 0.0);
        for (int k = 0; k < count; k++) {
            double v = chain.value[k];
            if (v <= 0.0) {
                continue;
            }
            int t = chain.tick[k];
            double back = chain.lead[k];
            backX[t] += v * chain.normalX[k];
            backZ[t] += v * chain.normalZ[k];
            if (back != 0.0) {
                backX[t - 1] -= v * back * chain.normalX[k];
                backZ[t - 1] -= v * back * chain.normalZ[k];
            }
        }
        double laterX = 0.0;
        double laterZ = 0.0;
        double gainX = 0.0;
        double gainZ = 0.0;
        for (int j = size - 1; j >= 0; j--) {
            laterX += backX[j + 1];
            laterZ += backZ[j + 1];
            gainX = laterX + (j + 1 < size ? chain.carryX[j + 1] * gainX : 0.0);
            gainZ = laterZ + (j + 1 < size ? chain.carryZ[j + 1] * gainZ : 0.0);
            pullX[j] = chain.freeX[j] * gainX;
            pullZ[j] = chain.freeZ[j] * gainZ;
            if (WindowChain.STOPS_HOLD && chain.freeX[j] == 0.0) {
                laterX = 0.0;
                gainX = 0.0;
            }
            if (WindowChain.STOPS_HOLD && chain.freeZ[j] == 0.0) {
                laterZ = 0.0;
                gainZ = 0.0;
            }
        }
    }

    private void solve() {
        for (int k = 0; k < count; k++) {
            active[k] = chain.value[k] > 0.0;
        }
        for (int round = 0; round < ACTIVE_ROUNDS; round++) {
            backward();
            forward();
            boolean changed = false;
            for (int k = 0; k < count; k++) {
                int t = chain.tick[k];
                double after = chain.value[k] + chain.normalX[k] * movedX[t] + chain.normalZ[k] * movedZ[t];
                double back = chain.lead[k];
                if (back != 0.0) {
                    after -= back * (chain.normalX[k] * movedX[t - 1] + chain.normalZ[k] * movedZ[t - 1]);
                }
                boolean on = after > ACTIVE_EDGE;
                changed |= on != active[k];
                active[k] = on;
            }
            math.count(2.0 * count + 90.0 * size);
            if (!changed) {
                break;
            }
        }
    }

    private void backward() {
        Arrays.fill(any, 0, size + 1, false);
        for (int k = 0; k < count; k++) {
            if (!active[k]) {
                continue;
            }
            int t = chain.tick[k];
            double[] s = sums[t];
            if (!any[t]) {
                Arrays.fill(s, 0.0);
                any[t] = true;
            }
            double part = chain.lead[k];
            double v = chain.value[k];
            double ax = (1.0 - part) * chain.normalX[k];
            double az = (1.0 - part) * chain.normalZ[k];
            s[0] += ax * ax;
            s[1] += ax * az;
            s[2] += az * az;
            s[3] += ax * v;
            s[4] += az * v;
            if (part != 0.0) {
                double cx = part * chain.normalX[k];
                double cz = part * chain.normalZ[k];
                s[5] += ax * cx;
                s[6] += ax * cz;
                s[7] += az * cx;
                s[8] += az * cz;
                s[9] += cx * cx;
                s[10] += cx * cz;
                s[11] += cz * cz;
                s[12] += cx * v;
                s[13] += cz * v;
            }
        }
        double pxx = 0.0, pxz = 0.0, pzz = 0.0;
        double cxx = 0.0, cxz = 0.0, czx = 0.0, czz = 0.0;
        double mxx = 0.0, mxz = 0.0, mzz = 0.0;
        double qx = 0.0, qz = 0.0, rx = 0.0, rz = 0.0;
        for (int j = size - 1; j >= 0; j--) {
            if (any[j + 1]) {
                double[] s = sums[j + 1];
                pxx += s[0];
                pxz += s[1];
                pzz += s[2];
                qx += s[3];
                qz += s[4];
                cxx += s[5];
                cxz += s[6];
                czx += s[7];
                czz += s[8];
                mxx += s[9];
                mxz += s[10];
                mzz += s[11];
                rx += s[12];
                rz += s[13];
            }
            mxx += pxx + 2.0 * cxx;
            mxz += pxz + cxz + czx;
            mzz += pzz + 2.0 * czz;
            cxx += pxx;
            cxz += pxz;
            czx += pxz;
            czz += pzz;
            rx += qx;
            rz += qz;
            if (WindowChain.STOPS_HOLD && chain.freeX[j] == 0.0) {
                pxx = 0.0;
                pxz = 0.0;
                cxx = 0.0;
                cxz = 0.0;
                qx = 0.0;
            }
            if (WindowChain.STOPS_HOLD && chain.freeZ[j] == 0.0) {
                pzz = 0.0;
                pxz = 0.0;
                czx = 0.0;
                czz = 0.0;
                qz = 0.0;
            }
            double bx = -chain.freeX[j] * rollout.thrustZ[j];
            double bz = chain.freeZ[j] * rollout.thrustX[j];
            double kx = cxx * bx + cxz * bz;
            double kz = czx * bx + czz * bz;
            double lx = mxx * bx + mxz * bz;
            double lz = mxz * bx + mzz * bz;
            double h = bend[j] + bx * lx + bz * lz;
            double r = rx * bx + rz * bz;
            double over = h > 1.0e-300 ? 1.0 / h : 0.0;
            double hx = kx * over;
            double hz = kz * over;
            double gx = lx * over;
            double gz = lz * over;
            double f = r * over;
            feed[j] = f;
            feedX[j] = hx;
            feedZ[j] = hz;
            double ox = chain.carryX[j];
            double oz = chain.carryZ[j];
            feedMoveX[j] = gx * ox;
            feedMoveZ[j] = gz * oz;
            pxx -= kx * hx;
            pxz -= kx * hz;
            pzz -= kz * hz;
            qx -= kx * f;
            qz -= kz * f;
            cxx = (cxx - kx * gx) * ox;
            cxz = (cxz - kx * gz) * oz;
            czx = (czx - kz * gx) * ox;
            czz = (czz - kz * gz) * oz;
            mxx = (mxx - lx * gx) * ox * ox;
            mxz = (mxz - lx * gz) * ox * oz;
            mzz = (mzz - lz * gz) * oz * oz;
            rx = (rx - lx * f) * ox;
            rz = (rz - lz * f) * oz;
        }
    }

    private void forward() {
        double x = 0.0;
        double z = 0.0;
        double moveX = 0.0;
        double moveZ = 0.0;
        for (int j = 0; j < size; j++) {
            double s = -(feed[j] + feedX[j] * x + feedZ[j] * z + feedMoveX[j] * moveX + feedMoveZ[j] * moveZ);
            step[j] = s;
            moveX = chain.carryX[j] * moveX - chain.freeX[j] * rollout.thrustZ[j] * s;
            moveZ = chain.carryZ[j] * moveZ + chain.freeZ[j] * rollout.thrustX[j] * s;
            x = WindowChain.STOPS_HOLD && chain.freeX[j] == 0.0 ? 0.0 : x + moveX;
            z = WindowChain.STOPS_HOLD && chain.freeZ[j] == 0.0 ? 0.0 : z + moveZ;
            movedX[j + 1] = x;
            movedZ[j + 1] = z;
        }
    }

    private double turned(double part) {
        double x = 0.0;
        double z = 0.0;
        double moveX = 0.0;
        double moveZ = 0.0;
        for (int j = 0; j < size; j++) {
            double h = 0.5 * part * step[j];
            double over = 1.0 / (1.0 + h * h);
            double cos = (1.0 - h * h) * over;
            double sin = 2.0 * h * over;
            double tx = rollout.thrustX[j] * cos - rollout.thrustZ[j] * sin;
            double tz = rollout.thrustZ[j] * cos + rollout.thrustX[j] * sin;
            moveX = chain.carryX[j] * moveX + chain.freeX[j] * (tx - rollout.thrustX[j]);
            moveZ = chain.carryZ[j] * moveZ + chain.freeZ[j] * (tz - rollout.thrustZ[j]);
            x = WindowChain.STOPS_HOLD && chain.freeX[j] == 0.0 ? 0.0 : x + moveX;
            z = WindowChain.STOPS_HOLD && chain.freeZ[j] == 0.0 ? 0.0 : z + moveZ;
            movedX[j + 1] = x;
            movedZ[j + 1] = z;
        }
        double sum = 0.0;
        for (int k = 0; k < count; k++) {
            int t = chain.tick[k];
            double after = chain.value[k] + chain.normalX[k] * movedX[t] + chain.normalZ[k] * movedZ[t];
            double back = chain.lead[k];
            if (back != 0.0) {
                after -= back * (chain.normalX[k] * movedX[t - 1] + chain.normalZ[k] * movedZ[t - 1]);
            }
            sum += after > 0.0 ? after * after : 0.0;
        }
        math.count(2.0 * count + 20.0 * size);
        return sum;
    }

    private void accept(double part) {
        for (int j = 0; j < size; j++) {
            double h = 0.5 * part * step[j];
            angle[j] = 2.0 * (Math.abs(h) < SMALL ? h * (1.0 - h * h * (1.0 / 3.0 - 0.2 * h * h)) : Math.atan(h));
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

final class WindowTrail {

    private static final int MOST = WindowRollout.MAX_TICKS;
    private static final double COST = 60.0;

    final double[] missX = new double[MOST + 1];
    final double[] missZ = new double[MOST + 1];
    private final WindowRollout rollout;
    private final WindowMath math;
    private final WindowChain chain;
    private final double[] step = new double[MOST];
    private final double[] feed = new double[MOST];
    private final double[] feedX = new double[MOST];
    private final double[] feedZ = new double[MOST];
    private final double[] feedMoveX = new double[MOST];
    private final double[] feedMoveZ = new double[MOST];

    WindowTrail(WindowRollout rollout, WindowMath math, WindowChain chain) {
        this.rollout = rollout;
        this.math = math;
        this.chain = chain;
    }

    double[] step(int size, double damping) {
        backward(size, damping);
        forward(size);
        math.count(COST * size);
        return step;
    }

    private void backward(int size, double damping) {
        double pxx = 0.0, pxz = 0.0, pzz = 0.0;
        double cxx = 0.0, cxz = 0.0, czx = 0.0, czz = 0.0;
        double mxx = 0.0, mxz = 0.0, mzz = 0.0;
        double qx = 0.0, qz = 0.0, rx = 0.0, rz = 0.0;
        for (int j = size - 1; j >= 0; j--) {
            pxx += 1.0;
            pzz += 1.0;
            qx += missX[j + 1];
            qz += missZ[j + 1];
            mxx += pxx + 2.0 * cxx;
            mxz += pxz + cxz + czx;
            mzz += pzz + 2.0 * czz;
            cxx += pxx;
            cxz += pxz;
            czx += pxz;
            czz += pzz;
            rx += qx;
            rz += qz;
            double bx = -chain.freeX[j] * rollout.thrustZ[j];
            double bz = chain.freeZ[j] * rollout.thrustX[j];
            double kx = cxx * bx + cxz * bz;
            double kz = czx * bx + czz * bz;
            double lx = mxx * bx + mxz * bz;
            double lz = mxz * bx + mzz * bz;
            double over = 1.0 / (damping + bx * lx + bz * lz);
            double hx = kx * over;
            double hz = kz * over;
            double gx = lx * over;
            double gz = lz * over;
            double f = (rx * bx + rz * bz) * over;
            double ox = chain.carryX[j];
            double oz = chain.carryZ[j];
            feed[j] = f;
            feedX[j] = hx;
            feedZ[j] = hz;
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

    private void forward(int size) {
        double x = 0.0;
        double z = 0.0;
        double moveX = 0.0;
        double moveZ = 0.0;
        for (int j = 0; j < size; j++) {
            double s = -(feed[j] + feedX[j] * x + feedZ[j] * z + feedMoveX[j] * moveX + feedMoveZ[j] * moveZ);
            step[j] = s;
            moveX = chain.carryX[j] * moveX - chain.freeX[j] * rollout.thrustZ[j] * s;
            moveZ = chain.carryZ[j] * moveZ + chain.freeZ[j] * rollout.thrustX[j] * s;
            x += moveX;
            z += moveZ;
        }
    }
}

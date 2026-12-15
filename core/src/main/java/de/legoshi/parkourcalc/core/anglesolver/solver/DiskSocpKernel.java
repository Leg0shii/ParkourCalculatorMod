package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.Arrays;
import java.util.List;

public final class DiskSocpKernel {

    public static boolean DEBUG = false;

    private static final int MAX_ITERS = 80;
    private static final double GAP_TOL = 1.0e-10;
    private static final double RESIDUAL_TOL = 1.0e-9;
    private static final double STALL_TOL = 1.0e-8;
    private static final int STALL_ITERS = 3;
    private static final double STEP_FRACTION = 0.99;
    private static final double MIN_STEP = 1.0e-12;
    private static final double UNBOUNDED_MARGIN = 1.0e-6;
    private static final double INF = 1.0e18;
    private static final double LAMBDA_CAP = 1.0e12;

    private static final int JOINT = 0;
    private static final int PRIMAL = 1;
    private static final int DUAL = 2;

    public static final int FAIL_NONE = 0;
    public static final int FAIL_CHOLESKY = 2;
    public static final int FAIL_NAN = 3;
    public static final int FAIL_UNBOUNDED = 4;
    public static final int FAIL_DET = 5;
    public static final int FAIL_CUTOFF = 6;
    public static final int FAIL_STALLED = 7;

    private final int n;
    private final int m;
    private final double[] cx;
    private final double[] cz;
    private final double[] mMag;
    private final int[] axis;
    private final double[][] coefX;
    private final double[][] coefZ;
    private final int[] firstCoupled;
    private final int[] lastCoupled;
    private final double[] bPrime;
    private final boolean[] eq;
    private final double[] scale;
    private final double[] p0coef;
    private final int[] xRows;
    private final int[] zRows;
    private final int[] xzRows;
    private final byte[] rowKind;
    private final boolean hasEmptyRows;
    private final int[][] boxRows;
    private final CostateDualSolver.FreeP0 freeP0;
    private final boolean[] cone;
    private final boolean[] boxOn = new boolean[2];
    private final double[] boxLo = new double[2];
    private final double[] boxHi = new double[2];
    private final double complementarityCount;

    private int failCode = FAIL_NONE;
    private int failIter;
    private double failMu = Double.NaN;
    private double cutoff = Double.NEGATIVE_INFINITY;

    private double[] lambda;
    private double[] slack;
    private double[] tau;
    private double[] gx;
    private double[] gz;
    private double[] gNorm;
    private double[] x1;
    private double[] x2;
    private final double[] boxV = new double[2];
    private final double[] boxOmega = new double[2];

    private double[] residual;
    private double residualMax;
    private double multiplierResidual;
    private double gap;

    private double[] h00;
    private double[] ratio1;
    private double[] ratio2;
    private double[] k11;
    private double[] k12;
    private double[] k22;
    private double[] ck11;
    private double[] ck12;
    private double[] ck22;
    private double[] schurW1;
    private double[] schurW2;
    private double[] schurW1b;
    private double[] schurW2b;
    private double[] beta;
    private double[] vb0;
    private double[] vb1;
    private double[] vb2;
    private double[] nu0;
    private double[] nu1;
    private double[] nu2;
    private final double[] wPlus = new double[2];
    private final double[] wMinus = new double[2];
    private final double[] piPlus = new double[2];
    private final double[] piMinus = new double[2];
    private final double[] kappa = new double[2];
    private double[] schur;
    private double[] chol;

    private double[] q0;
    private double[] q1;
    private double[] q2;
    private double[] qh1Buf;
    private double[] qh2Buf;
    private double[] rowTarget;
    private final double[] targetPlus = new double[2];
    private final double[] targetMinus = new double[2];

    private DiskSocpKernel(int n, double[] cx, double[] cz, double[] mMag, List<JumpLinearModel.Wall> walls,
                           CostateDualSolver.FreeP0 freeP0, List<ChordRow> chords) {
        this.n = n;
        int mw = walls.size();
        int mc = chords == null ? 0 : chords.size();
        this.m = mw + mc;
        this.cx = cx;
        this.cz = cz;
        this.mMag = mMag;
        this.freeP0 = freeP0;
        this.axis = new int[m];
        this.coefX = new double[m][];
        this.coefZ = new double[m][];
        this.firstCoupled = new int[m];
        this.lastCoupled = new int[m];
        this.bPrime = new double[m];
        this.eq = new boolean[m];
        this.scale = new double[m];
        this.p0coef = new double[m];
        int inequalities = 0;
        for (int j = 0; j < mw; j++) {
            JumpLinearModel.Wall w = walls.get(j);
            axis[j] = w.boxAxis;
            eq[j] = w.eq;
            if (!w.eq) inequalities++;
            double[] wx = w.axis == 2 ? w.coefX : (w.axis == 0 ? w.coef : null);
            double[] wz = w.axis == 2 ? w.coefZ : (w.axis == 0 ? null : w.coef);
            double s = Math.abs(w.bPrime);
            if (wx != null) for (int t = 0; t < Math.min(wx.length, n); t++) s = Math.max(s, Math.abs(wx[t]));
            if (wz != null) for (int t = 0; t < Math.min(wz.length, n); t++) s = Math.max(s, Math.abs(wz[t]));
            if (s <= 0.0) s = 1.0;
            scale[j] = s;
            int first = n;
            int last = -1;
            coefX[j] = wx == null ? null : new double[n];
            coefZ[j] = wz == null ? null : new double[n];
            if (wx != null) {
                int lim = Math.min(wx.length, n);
                double[] cxj = coefX[j];
                for (int t = 0; t < lim; t++) {
                    double v = wx[t] / s;
                    cxj[t] = v;
                    if (v != 0.0) {
                        if (t < first) first = t;
                        if (t > last) last = t;
                    }
                }
            }
            if (wz != null) {
                int lim = Math.min(wz.length, n);
                double[] czj = coefZ[j];
                for (int t = 0; t < lim; t++) {
                    double v = wz[t] / s;
                    czj[t] = v;
                    if (v != 0.0) {
                        if (t < first) first = t;
                        if (t > last) last = t;
                    }
                }
            }
            bPrime[j] = w.bPrime / s;
            firstCoupled[j] = first;
            lastCoupled[j] = last;
            p0coef[j] = w.p0coef / s;
        }
        for (int q = 0; q < mc; q++) {
            int j = mw + q;
            ChordRow ch = chords.get(q);
            axis[j] = -1;
            eq[j] = false;
            inequalities++;
            double s = Math.max(Math.abs(ch.rhs), Math.max(Math.abs(ch.ax), Math.abs(ch.az)));
            if (s <= 0.0) s = 1.0;
            scale[j] = s;
            double[] cxr = new double[n];
            double[] czr = new double[n];
            cxr[ch.tick] = -ch.ax / s;
            czr[ch.tick] = -ch.az / s;
            coefX[j] = cxr;
            coefZ[j] = czr;
            bPrime[j] = -ch.rhs / s;
            firstCoupled[j] = ch.tick;
            lastCoupled[j] = ch.tick;
            p0coef[j] = 0.0;
        }
        this.rowKind = new byte[m];
        int xCnt = 0;
        int zCnt = 0;
        int xzCnt = 0;
        boolean emptyAny = false;
        for (int j = 0; j < m; j++) {
            if (lastCoupled[j] < firstCoupled[j]) {
                rowKind[j] = 3;
                emptyAny = true;
                continue;
            }
            boolean hasX = coefX[j] != null;
            boolean hasZ = coefZ[j] != null;
            if (hasX && !hasZ) {
                rowKind[j] = 0;
                xCnt++;
            } else if (!hasX && hasZ) {
                rowKind[j] = 1;
                zCnt++;
            } else if (hasX) {
                rowKind[j] = 2;
                xzCnt++;
            } else {
                rowKind[j] = 3;
                emptyAny = true;
            }
        }
        this.hasEmptyRows = emptyAny;
        this.xRows = new int[xCnt];
        this.zRows = new int[zCnt];
        this.xzRows = new int[xzCnt];
        int xi = 0;
        int zi = 0;
        int xzi = 0;
        for (int j = 0; j < m; j++) {
            byte k = rowKind[j];
            if (k == 0) xRows[xi++] = j;
            else if (k == 1) zRows[zi++] = j;
            else if (k == 2) xzRows[xzi++] = j;
        }
        this.boxRows = new int[2][];
        if (freeP0 != null) {
            for (int a = 0; a < 2; a++) {
                int cnt = 0;
                for (int j = 0; j < m; j++) if (axis[j] == a && p0coef[j] != 0.0) cnt++;
                int[] br = new int[cnt];
                int bi = 0;
                for (int j = 0; j < m; j++) if (axis[j] == a && p0coef[j] != 0.0) br[bi++] = j;
                boxRows[a] = br;
            }
        }
        this.cone = new boolean[n];
        int cones = 0;
        for (int t = 0; t < n; t++) {
            cone[t] = mMag[t] > 0.0;
            if (cone[t]) cones++;
        }
        int boxPairs = 0;
        if (freeP0 != null) {
            boxLo[0] = freeP0.dvLoX;
            boxHi[0] = freeP0.dvHiX;
            boxLo[1] = freeP0.dvLoZ;
            boxHi[1] = freeP0.dvHiZ;
            for (int a = 0; a < 2; a++) {
                boxOn[a] = boxHi[a] > boxLo[a];
                if (boxOn[a]) boxPairs += 2;
            }
        }
        this.complementarityCount = cones + inequalities + boxPairs;
    }

    public static final class ChordRow {
        public final int tick;
        public final double ax;
        public final double az;
        public final double rhs;
        public final String name;

        public ChordRow(int tick, double ax, double az, double rhs, String name) {
            this.tick = tick;
            this.ax = ax;
            this.az = az;
            this.rhs = rhs;
            this.name = name;
        }
    }

    public static final class Result {
        public final double[] gx;
        public final double[] gz;
        public final double[] ux;
        public final double[] uz;
        public final double[] lambda;
        public final double value;
        public final boolean converged;
        public final int iters;
        public final double gap;
        public final double dvx;
        public final double dvz;

        Result(double[] gx, double[] gz, double[] ux, double[] uz, double[] lambda, double value,
               boolean converged, int iters, double gap, double dvx, double dvz) {
            this.gx = gx;
            this.gz = gz;
            this.ux = ux;
            this.uz = uz;
            this.lambda = lambda;
            this.value = value;
            this.converged = converged;
            this.iters = iters;
            this.gap = gap;
            this.dvx = dvx;
            this.dvz = dvz;
        }
    }

    public static final class Outcome {
        public final Result result;
        public final int failCode;
        public final int failIter;
        public final double failMu;

        Outcome(Result result, int failCode, int failIter, double failMu) {
            this.result = result;
            this.failCode = failCode;
            this.failIter = failIter;
            this.failMu = failMu;
        }
    }

    public static Result solve(int n, double[] cx, double[] cz, double[] mMag,
                               List<JumpLinearModel.Wall> walls) {
        return solve(n, cx, cz, mMag, walls, null);
    }

    public static Result solve(int n, double[] cx, double[] cz, double[] mMag,
                               List<JumpLinearModel.Wall> walls, CostateDualSolver.FreeP0 freeP0) {
        DiskSocpKernel k = new DiskSocpKernel(n, cx, cz, mMag, walls, freeP0, null);
        Result r = k.run();
        return k.failCode != FAIL_NONE ? null : r;
    }

    public static Outcome solveChords(int n, double[] cx, double[] cz, double[] mMag,
                                      List<JumpLinearModel.Wall> walls, CostateDualSolver.FreeP0 freeP0,
                                      List<ChordRow> chords) {
        return solveChords(n, cx, cz, mMag, walls, freeP0, chords, Double.NEGATIVE_INFINITY);
    }

    public static Outcome solveChords(int n, double[] cx, double[] cz, double[] mMag,
                                      List<JumpLinearModel.Wall> walls, CostateDualSolver.FreeP0 freeP0,
                                      List<ChordRow> chords, double cutoff) {
        DiskSocpKernel k = new DiskSocpKernel(n, cx, cz, mMag, walls, freeP0, chords);
        k.cutoff = cutoff;
        Result r = k.run();
        return new Outcome(r, k.failCode, k.failIter, k.failMu);
    }

    private static final class Step {
        final double[] lambda;
        final double[] slack;
        final double[] tau;
        final double[] gx;
        final double[] gz;
        final double[] x1;
        final double[] x2;
        final double[] omega = new double[2];
        final double[] v = new double[2];
        final double[] h = new double[2];

        Step(int n, int m) {
            lambda = new double[m];
            slack = new double[m];
            tau = new double[n];
            gx = new double[n];
            gz = new double[n];
            x1 = new double[n];
            x2 = new double[n];
        }
    }

    private Result run() {
        if (m == 0) return trivial();
        start();
        Step affine = new Step(n, m);
        Step step = new Step(n, m);
        double[] rhs = new double[m];
        double[] bestLambda = new double[m];
        double[] bestX1 = new double[n];
        double[] bestX2 = new double[n];
        double[] bestV = new double[2];
        boolean hasBest = false;
        double bestValue = Double.POSITIVE_INFINITY;
        double lowBound = primalLowBound();
        int nearOptimumCount = 0;
        int iters = 0;
        final long stepUnits = (long) m * m * (n + m) / 2L + 4L * m * n + 64L;
        for (int it = 0; it < MAX_ITERS; it++) {
            SolveClock.charge(SolveClock.KERNEL, stepUnits);
            measure();
            double mu = gap / complementarityCount;
            double value = boundValueCached();
            if (value < bestValue) {
                bestValue = value;
                System.arraycopy(lambda, 0, bestLambda, 0, m);
                System.arraycopy(x1, 0, bestX1, 0, n);
                System.arraycopy(x2, 0, bestX2, 0, n);
                bestV[0] = boxV[0];
                bestV[1] = boxV[1];
                hasBest = true;
            }
            if (cutoff > Double.NEGATIVE_INFINITY && value <= cutoff) {
                fail(FAIL_CUTOFF, iters, mu);
                return emit(lambda, gx, gz, x1, x2, boxV, value, false, iters);
            }
            if (value < lowBound - UNBOUNDED_MARGIN * (1.0 + Math.abs(lowBound))) {
                fail(FAIL_UNBOUNDED, iters, mu);
                return emit(lambda, gx, gz, x1, x2, boxV, value, false, iters);
            }
            double valueScale = 1.0 + Math.abs(value);
            if (gap <= GAP_TOL * valueScale && residualMax <= RESIDUAL_TOL
                    && Math.abs(multiplierResidual) <= GAP_TOL * valueScale) {
                return emit(lambda, gx, gz, x1, x2, boxV, value, true, iters);
            }
            boolean nearOptimum = gap <= STALL_TOL * valueScale && residualMax <= STALL_TOL
                    && Math.abs(multiplierResidual) <= STALL_TOL * valueScale;
            if (nearOptimum && ++nearOptimumCount >= STALL_ITERS) {
                return emit(lambda, gx, gz, x1, x2, boxV, value, true, iters);
            }
            iters++;
            int broken = FAIL_NONE;
            if (!scaleCones()) {
                broken = FAIL_DET;
            } else {
                assembleSchur();
                if (!factor(schur, chol)) broken = FAIL_CHOLESKY;
            }
            double alphaPrimal = 0.0;
            double alphaDual = 0.0;
            if (broken == FAIL_NONE) {
                affineTargets();
                direction(affine, rhs);
                double alphaAffine = Math.min(1.0, maxStep(JOINT, affine));
                double ratio = Math.max(0.0, gapAfter(alphaAffine, affine)) / gap;
                double sigma = Math.min(1.0, ratio * ratio * ratio);
                centredTargets(sigma * mu, affine);
                direction(step, rhs);
                alphaPrimal = Math.min(1.0, STEP_FRACTION * maxStep(PRIMAL, step));
                alphaDual = Math.min(1.0, STEP_FRACTION * maxStep(DUAL, step));
                if (!(Math.max(alphaPrimal, alphaDual) > MIN_STEP)) broken = FAIL_STALLED;
            }
            if (broken != FAIL_NONE) {
                if (nearOptimum) return emit(lambda, gx, gz, x1, x2, boxV, value, true, iters);
                fail(broken, iters, mu);
                return hasBest ? emitBest(bestLambda, bestX1, bestX2, bestV, iters) : null;
            }
            int moved = advance(alphaPrimal, alphaDual, step);
            if (moved == FAIL_NAN) {
                fail(FAIL_NAN, iters, mu);
                return hasBest ? emitBest(bestLambda, bestX1, bestX2, bestV, iters) : null;
            }
            if (moved == FAIL_UNBOUNDED) {
                fail(FAIL_UNBOUNDED, iters, mu);
                return emit(lambda, gx, gz, x1, x2, boxV, boundValueCached(), false, iters);
            }
        }
        fail(FAIL_STALLED, iters, Double.NaN);
        return hasBest ? emitBest(bestLambda, bestX1, bestX2, bestV, iters) : null;
    }

    private void start() {
        lambda = new double[m];
        slack = new double[m];
        tau = new double[n];
        gx = new double[n];
        gz = new double[n];
        gNorm = new double[n];
        x1 = new double[n];
        x2 = new double[n];
        for (int j = 0; j < m; j++) lambda[j] = eq[j] ? 0.0 : 1.0;
        costates(lambda, gx, gz);
        for (int t = 0; t < n; t++) {
            double norm = StrictMath.hypot(gx[t], gz[t]);
            gNorm[t] = norm;
            tau[t] = cone[t] ? norm + 1.0 : norm;
        }
        if (freeP0 != null) {
            for (int a = 0; a < 2; a++) {
                boxV[a] = boxOn[a] ? 0.5 * (boxLo[a] + boxHi[a]) : boxLo[a];
                if (boxOn[a]) boxOmega[a] = Math.abs(hAxis(lambda, a)) + 1.0;
            }
        }
        for (int j = 0; j < m; j++) {
            if (eq[j]) continue;
            double s0 = bPrime[j];
            if (touchesBox(j)) s0 += p0coef[j] * boxV[axis[j]];
            slack[j] = Math.max(s0, 0.5);
        }
        residual = new double[m];
        h00 = new double[n];
        ratio1 = new double[n];
        ratio2 = new double[n];
        k11 = new double[n];
        k12 = new double[n];
        k22 = new double[n];
        ck11 = new double[n];
        ck12 = new double[n];
        ck22 = new double[n];
        schurW1 = new double[n];
        schurW2 = new double[n];
        schurW1b = new double[n];
        schurW2b = new double[n];
        beta = new double[n];
        vb0 = new double[n];
        vb1 = new double[n];
        vb2 = new double[n];
        nu0 = new double[n];
        nu1 = new double[n];
        nu2 = new double[n];
        schur = new double[m * m];
        chol = new double[m * m];
        q0 = new double[n];
        q1 = new double[n];
        q2 = new double[n];
        qh1Buf = new double[n];
        qh2Buf = new double[n];
        rowTarget = new double[m];
    }

    private boolean touchesBox(int j) {
        return freeP0 != null && (axis[j] == 0 || axis[j] == 1);
    }

    private void measure() {
        double[] res = this.residual;
        if (hasEmptyRows) Arrays.fill(res, 0.0);
        double[] tx1 = this.x1;
        double[] tx2 = this.x2;
        for (int p = 0; p < xRows.length; p++) {
            int j = xRows[p];
            double[] cxj = coefX[j];
            int last = lastCoupled[j];
            double s = 0.0;
            for (int t = firstCoupled[j]; t <= last; t++) s += cxj[t] * tx1[t];
            res[j] = s;
        }
        for (int p = 0; p < zRows.length; p++) {
            int j = zRows[p];
            double[] czj = coefZ[j];
            int last = lastCoupled[j];
            double s = 0.0;
            for (int t = firstCoupled[j]; t <= last; t++) s += czj[t] * tx2[t];
            res[j] = s;
        }
        for (int p = 0; p < xzRows.length; p++) {
            int j = xzRows[p];
            double[] cxj = coefX[j];
            double[] czj = coefZ[j];
            int last = lastCoupled[j];
            double s = 0.0;
            for (int t = firstCoupled[j]; t <= last; t++) s += cxj[t] * tx1[t] + czj[t] * tx2[t];
            res[j] = s;
        }
        residualMax = 0.0;
        multiplierResidual = 0.0;
        for (int j = 0; j < m; j++) {
            double r = bPrime[j] + res[j];
            if (touchesBox(j)) r += p0coef[j] * boxV[axis[j]];
            if (!eq[j]) r -= slack[j];
            res[j] = r;
            residualMax = Math.max(residualMax, Math.abs(r));
            multiplierResidual += lambda[j] * r;
        }
        gap = 0.0;
        for (int t = 0; t < n; t++) if (cone[t]) gap += mMag[t] * tau[t] + x1[t] * gx[t] + x2[t] * gz[t];
        for (int j = 0; j < m; j++) if (!eq[j]) gap += slack[j] * lambda[j];
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) continue;
            double h = hAxis(lambda, a);
            wPlus[a] = 0.5 * (boxOmega[a] + h);
            wMinus[a] = 0.5 * (boxOmega[a] - h);
            piPlus[a] = boxHi[a] - boxV[a];
            piMinus[a] = boxV[a] - boxLo[a];
            gap += piPlus[a] * wPlus[a] + piMinus[a] * wMinus[a];
        }
    }

    private boolean scaleCones() {
        for (int t = 0; t < n; t++) {
            if (!cone[t]) continue;
            double dx = coneDet(mMag[t], x1[t], x2[t]);
            double gn = gNorm[t];
            double dz = (tau[t] - gn) * (tau[t] + gn);
            if (!(dx > 0.0) || !(dz > 0.0)) return false;
            double sx = StrictMath.sqrt(dx);
            double sz = StrictMath.sqrt(dz);
            double xh0 = mMag[t] / sx;
            double xh1 = x1[t] / sx;
            double xh2 = x2[t] / sx;
            double zh0 = tau[t] / sz;
            double zh1 = gx[t] / sz;
            double zh2 = gz[t] / sz;
            double gamma = StrictMath.sqrt(0.5 * (1.0 + xh0 * zh0 + xh1 * zh1 + xh2 * zh2));
            double w0 = (xh0 + zh0) / (2.0 * gamma);
            double w1 = (xh1 - zh1) / (2.0 * gamma);
            double w2 = (xh2 - zh2) / (2.0 * gamma);
            double b2 = sx / sz;
            double dd = 1.0 + 2.0 * (w1 * w1 + w2 * w2);
            h00[t] = b2 * dd;
            ratio1[t] = 2.0 * w0 * w1 / dd;
            ratio2[t] = 2.0 * w0 * w2 / dd;
            k11[t] = b2 * (1.0 + 2.0 * w2 * w2) / dd;
            k12[t] = -b2 * 2.0 * w1 * w2 / dd;
            k22[t] = b2 * (1.0 + 2.0 * w1 * w1) / dd;
            double den = StrictMath.sqrt(2.0 * (w0 + 1.0));
            beta[t] = StrictMath.sqrt(b2);
            vb0[t] = (w0 + 1.0) / den;
            vb1[t] = w1 / den;
            vb2[t] = w2 / den;
            double dot = vb0[t] * tau[t] + vb1[t] * gx[t] + vb2[t] * gz[t];
            nu0[t] = beta[t] * (2.0 * vb0[t] * dot - tau[t]);
            nu1[t] = beta[t] * (2.0 * vb1[t] * dot + gx[t]);
            nu2[t] = beta[t] * (2.0 * vb2[t] * dot + gz[t]);
        }
        return true;
    }

    private static double coneDet(double a0, double a1, double a2) {
        double norm = StrictMath.hypot(a1, a2);
        return (a0 - norm) * (a0 + norm);
    }

    private void assembleSchur() {
        double[] sFlat = this.schur;
        int stride = this.m;
        double[] c11 = this.ck11;
        double[] c12 = this.ck12;
        double[] c22 = this.ck22;
        for (int t = 0; t < n; t++) {
            if (cone[t]) {
                c11[t] = k11[t];
                c12[t] = k12[t];
                c22[t] = k22[t];
            } else {
                c11[t] = 0.0;
                c12[t] = 0.0;
                c22[t] = 0.0;
            }
        }
        double[] w1 = this.schurW1;
        double[] w2 = this.schurW2;
        double[] w1b = this.schurW1b;
        double[] w2b = this.schurW2b;
        int[] xr = this.xRows;
        int[] zr = this.zRows;
        int[] xzr = this.xzRows;
        int i = 0;
        while (i < stride) {
            if (i + 1 < stride && rowKind[i] != 3 && rowKind[i + 1] != 3
                    && firstCoupled[i] == firstCoupled[i + 1]
                    && Math.abs(lastCoupled[i] - lastCoupled[i + 1]) <= 64) {
                int i0 = i;
                int i1 = i + 1;
                int fi = firstCoupled[i0];
                int li0 = lastCoupled[i0];
                int li1 = lastCoupled[i1];
                int maxL = li0 > li1 ? li0 : li1;
                fillRowW(i0, fi, li0, maxL, c11, c12, c22, w1, w2);
                fillRowW(i1, fi, li1, maxL, c11, c12, c22, w1b, w2b);
                int i0Off = i0 * stride;
                int i1Off = i1 * stride;
                assemblePairCols(sFlat, i0Off, i1Off, i0, i1, fi, maxL, w1, w1b, coefX, xr);
                assemblePairCols(sFlat, i0Off, i1Off, i0, i1, fi, maxL, w2, w2b, coefZ, zr);
                if (xzr.length > 0) {
                    assembleRowXz(sFlat, i0Off, i0, fi, li0, w1, w2, xzr);
                    assembleRowXz(sFlat, i1Off, i1, fi, li1, w1b, w2b, xzr);
                }
                if (hasEmptyRows) {
                    for (int j = 0; j < i0; j++) {
                        if (rowKind[j] == 3) {
                            sFlat[i0Off + j] = 0.0;
                            sFlat[i1Off + j] = 0.0;
                        }
                    }
                }
                i += 2;
                continue;
            }
            int iOff = i * stride;
            byte rk = rowKind[i];
            if (rk == 3) {
                for (int j = 0; j <= i; j++) sFlat[iOff + j] = 0.0;
                i++;
                continue;
            }
            int fi = firstCoupled[i];
            int li = lastCoupled[i];
            fillRowW(i, fi, li, li, c11, c12, c22, w1, w2);
            assembleRowCols(sFlat, iOff, i, fi, li, w1, coefX, xr);
            assembleRowCols(sFlat, iOff, i, fi, li, w2, coefZ, zr);
            if (xzr.length > 0) assembleRowXz(sFlat, iOff, i, fi, li, w1, w2, xzr);
            if (hasEmptyRows) {
                for (int j = 0; j < i; j++) if (rowKind[j] == 3) sFlat[iOff + j] = 0.0;
            }
            i++;
        }
        for (int j = 0; j < stride; j++) if (!eq[j]) sFlat[j * stride + j] += slack[j] / lambda[j];
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) continue;
            double d = wMinus[a] * piPlus[a] + wPlus[a] * piMinus[a];
            double kap = piPlus[a] * piMinus[a] / d;
            kappa[a] = kap;
            int[] br = boxRows[a];
            for (int bi = 0; bi < br.length; bi++) {
                int j = br[bi];
                double kj = kap * p0coef[j];
                int rowOff = j * stride;
                for (int bk = 0; bk <= bi; bk++) {
                    int k = br[bk];
                    sFlat[rowOff + k] += kj * p0coef[k];
                }
            }
        }
    }

    private void fillRowW(int row, int fi, int li, int padEnd, double[] c11, double[] c12, double[] c22,
                          double[] w1, double[] w2) {
        byte rk = rowKind[row];
        if (rk == 0) {
            double[] cx = coefX[row];
            for (int t = fi; t <= li; t++) {
                double v = cx[t];
                w1[t] = c11[t] * v;
                w2[t] = c12[t] * v;
            }
        } else if (rk == 1) {
            double[] cz = coefZ[row];
            for (int t = fi; t <= li; t++) {
                double v = cz[t];
                w1[t] = c12[t] * v;
                w2[t] = c22[t] * v;
            }
        } else {
            double[] cx = coefX[row];
            double[] cz = coefZ[row];
            for (int t = fi; t <= li; t++) {
                double vx = cx[t];
                double vz = cz[t];
                w1[t] = c11[t] * vx + c12[t] * vz;
                w2[t] = c12[t] * vx + c22[t] * vz;
            }
        }
        for (int t = li + 1; t <= padEnd; t++) {
            w1[t] = 0.0;
            w2[t] = 0.0;
        }
    }

    private void assembleRowXz(double[] sFlat, int iOff, int i, int fi, int li,
                               double[] w1, double[] w2, int[] xzr) {
        for (int p = 0; p < xzr.length; p++) {
            int j = xzr[p];
            if (j > i) break;
            int t0 = fi > firstCoupled[j] ? fi : firstCoupled[j];
            int t1 = li < lastCoupled[j] ? li : lastCoupled[j];
            double s = 0.0;
            if (t0 <= t1) {
                double[] cxj = coefX[j];
                double[] czj = coefZ[j];
                for (int t = t0; t <= t1; t++) s += w1[t] * cxj[t] + w2[t] * czj[t];
            }
            sFlat[iOff + j] = s;
        }
    }

    private void assemblePairCols(double[] sFlat, int i0Off, int i1Off, int i0, int i1, int fi, int maxLi,
                                  double[] wa, double[] wb, double[][] cAll, int[] cols) {
        int colLen = cols.length;
        int p = 0;
        for (; p + 3 < colLen; p += 4) {
            int j3 = cols[p + 3];
            if (j3 > i0) break;
            int j0 = cols[p];
            int j1 = cols[p + 1];
            int j2 = cols[p + 2];
            int f0 = firstCoupled[j0], l0 = lastCoupled[j0];
            int f1 = firstCoupled[j1], l1 = lastCoupled[j1];
            int f2 = firstCoupled[j2], l2 = lastCoupled[j2];
            int f3 = firstCoupled[j3], l3 = lastCoupled[j3];
            int minF = f0 < f1 ? f0 : f1;
            if (f2 < minF) minF = f2;
            if (f3 < minF) minF = f3;
            int maxL = l0 > l1 ? l0 : l1;
            if (l2 > maxL) maxL = l2;
            if (l3 > maxL) maxL = l3;
            int t0 = fi > minF ? fi : minF;
            int t1 = maxLi < maxL ? maxLi : maxL;
            if (t0 > t1) {
                sFlat[i0Off + j0] = 0.0;
                sFlat[i0Off + j1] = 0.0;
                sFlat[i0Off + j2] = 0.0;
                sFlat[i0Off + j3] = 0.0;
                sFlat[i1Off + j0] = 0.0;
                sFlat[i1Off + j1] = 0.0;
                sFlat[i1Off + j2] = 0.0;
                sFlat[i1Off + j3] = 0.0;
                continue;
            }
            int minL = l0 < l1 ? l0 : l1;
            if (l2 < minL) minL = l2;
            if (l3 < minL) minL = l3;
            if (maxL - minL <= 64) {
                double[] c0 = cAll[j0];
                double[] c1 = cAll[j1];
                double[] c2 = cAll[j2];
                double[] c3 = cAll[j3];
                double s00 = 0.0, s01 = 0.0, s02 = 0.0, s03 = 0.0;
                double s10 = 0.0, s11 = 0.0, s12 = 0.0, s13 = 0.0;
                for (int t = t0; t <= t1; t++) {
                    double a0 = wa[t];
                    double a1 = wb[t];
                    double b0 = c0[t];
                    double b1 = c1[t];
                    double b2 = c2[t];
                    double b3 = c3[t];
                    s00 += a0 * b0;
                    s01 += a0 * b1;
                    s02 += a0 * b2;
                    s03 += a0 * b3;
                    s10 += a1 * b0;
                    s11 += a1 * b1;
                    s12 += a1 * b2;
                    s13 += a1 * b3;
                }
                sFlat[i0Off + j0] = s00;
                sFlat[i0Off + j1] = s01;
                sFlat[i0Off + j2] = s02;
                sFlat[i0Off + j3] = s03;
                sFlat[i1Off + j0] = s10;
                sFlat[i1Off + j1] = s11;
                sFlat[i1Off + j2] = s12;
                sFlat[i1Off + j3] = s13;
            } else {
                for (int q = 0; q < 4; q++) {
                    int j = cols[p + q];
                    int sStart = fi > firstCoupled[j] ? fi : firstCoupled[j];
                    int sEnd = maxLi < lastCoupled[j] ? maxLi : lastCoupled[j];
                    double s0 = 0.0;
                    double s1 = 0.0;
                    if (sStart <= sEnd) {
                        double[] cj = cAll[j];
                        for (int t = sStart; t <= sEnd; t++) {
                            double bt = cj[t];
                            s0 += wa[t] * bt;
                            s1 += wb[t] * bt;
                        }
                    }
                    sFlat[i0Off + j] = s0;
                    sFlat[i1Off + j] = s1;
                }
            }
        }
        for (; p < colLen; p++) {
            int j = cols[p];
            if (j > i1) break;
            int t0 = fi > firstCoupled[j] ? fi : firstCoupled[j];
            int t1 = maxLi < lastCoupled[j] ? maxLi : lastCoupled[j];
            if (j <= i0) {
                double s0 = 0.0;
                double s1 = 0.0;
                if (t0 <= t1) {
                    double[] cj = cAll[j];
                    for (int t = t0; t <= t1; t++) {
                        double bt = cj[t];
                        s0 += wa[t] * bt;
                        s1 += wb[t] * bt;
                    }
                }
                sFlat[i0Off + j] = s0;
                sFlat[i1Off + j] = s1;
            } else {
                double s1 = 0.0;
                if (t0 <= t1) {
                    double[] cj = cAll[j];
                    for (int t = t0; t <= t1; t++) s1 += wb[t] * cj[t];
                }
                sFlat[i1Off + j] = s1;
            }
        }
    }

    private void assembleRowCols(double[] sFlat, int iOff, int i, int fi, int li,
                                 double[] wi, double[][] cAll, int[] cols) {
        int colLen = cols.length;
        int p = 0;
        for (; p + 3 < colLen; p += 4) {
            int j3 = cols[p + 3];
            if (j3 > i) break;
            int j0 = cols[p];
            int j1 = cols[p + 1];
            int j2 = cols[p + 2];
            int f0 = firstCoupled[j0], l0 = lastCoupled[j0];
            int f1 = firstCoupled[j1], l1 = lastCoupled[j1];
            int f2 = firstCoupled[j2], l2 = lastCoupled[j2];
            int f3 = firstCoupled[j3], l3 = lastCoupled[j3];
            int minF = f0 < f1 ? f0 : f1;
            if (f2 < minF) minF = f2;
            if (f3 < minF) minF = f3;
            int maxL = l0 > l1 ? l0 : l1;
            if (l2 > maxL) maxL = l2;
            if (l3 > maxL) maxL = l3;
            int t0 = fi > minF ? fi : minF;
            int t1 = li < maxL ? li : maxL;
            if (t0 > t1) {
                sFlat[iOff + j0] = 0.0;
                sFlat[iOff + j1] = 0.0;
                sFlat[iOff + j2] = 0.0;
                sFlat[iOff + j3] = 0.0;
                continue;
            }
            int minL = l0 < l1 ? l0 : l1;
            if (l2 < minL) minL = l2;
            if (l3 < minL) minL = l3;
            if (maxL - minL <= 64) {
                double[] c0 = cAll[j0];
                double[] c1 = cAll[j1];
                double[] c2 = cAll[j2];
                double[] c3 = cAll[j3];
                double s0 = 0.0;
                double s1 = 0.0;
                double s2 = 0.0;
                double s3 = 0.0;
                for (int t = t0; t <= t1; t++) {
                    double wt = wi[t];
                    s0 += wt * c0[t];
                    s1 += wt * c1[t];
                    s2 += wt * c2[t];
                    s3 += wt * c3[t];
                }
                sFlat[iOff + j0] = s0;
                sFlat[iOff + j1] = s1;
                sFlat[iOff + j2] = s2;
                sFlat[iOff + j3] = s3;
            } else {
                for (int q = 0; q < 4; q++) {
                    int j = cols[p + q];
                    int sStart = fi > firstCoupled[j] ? fi : firstCoupled[j];
                    int sEnd = li < lastCoupled[j] ? li : lastCoupled[j];
                    double s = 0.0;
                    if (sStart <= sEnd) {
                        double[] cj = cAll[j];
                        for (int t = sStart; t <= sEnd; t++) s += wi[t] * cj[t];
                    }
                    sFlat[iOff + j] = s;
                }
            }
        }
        for (; p < colLen; p++) {
            int j = cols[p];
            if (j > i) break;
            int t0 = fi > firstCoupled[j] ? fi : firstCoupled[j];
            int t1 = li < lastCoupled[j] ? li : lastCoupled[j];
            double s = 0.0;
            if (t0 <= t1) {
                double[] cj = cAll[j];
                for (int t = t0; t <= t1; t++) s += wi[t] * cj[t];
            }
            sFlat[iOff + j] = s;
        }
    }

    private void affineTargets() {
        for (int t = 0; t < n; t++) {
            if (!cone[t]) continue;
            q0[t] = -mMag[t];
            q1[t] = -x1[t];
            q2[t] = -x2[t];
        }
        for (int j = 0; j < m; j++) rowTarget[j] = eq[j] ? 0.0 : -slack[j];
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) continue;
            targetPlus[a] = -piPlus[a] * wPlus[a];
            targetMinus[a] = -piMinus[a] * wMinus[a];
        }
    }

    private void centredTargets(double sigmaMu, Step affine) {
        for (int t = 0; t < n; t++) {
            if (!cone[t]) continue;
            double b = beta[t];
            double dotX = -vb1[t] * affine.x1[t] - vb2[t] * affine.x2[t];
            double a0 = (2.0 * vb0[t] * dotX) / b;
            double a1 = (2.0 * -vb1[t] * dotX + affine.x1[t]) / b;
            double a2 = (2.0 * -vb2[t] * dotX + affine.x2[t]) / b;
            double dotZ = vb0[t] * affine.tau[t] + vb1[t] * affine.gx[t] + vb2[t] * affine.gz[t];
            double c0 = b * (2.0 * vb0[t] * dotZ - affine.tau[t]);
            double c1 = b * (2.0 * vb1[t] * dotZ + affine.gx[t]);
            double c2 = b * (2.0 * vb2[t] * dotZ + affine.gz[t]);
            double r0 = sigmaMu - (nu0[t] * nu0[t] + nu1[t] * nu1[t] + nu2[t] * nu2[t]);
            double r1 = -2.0 * nu0[t] * nu1[t];
            double r2 = -2.0 * nu0[t] * nu2[t];
            r0 -= a0 * c0 + a1 * c1 + a2 * c2;
            r1 -= a0 * c1 + c0 * a1;
            r2 -= a0 * c2 + c0 * a2;
            double dn = coneDet(nu0[t], nu1[t], nu2[t]);
            double d0 = (nu0[t] * r0 - nu1[t] * r1 - nu2[t] * r2) / dn;
            double d1 = (r1 - d0 * nu1[t]) / nu0[t];
            double d2 = (r2 - d0 * nu2[t]) / nu0[t];
            double dot = vb0[t] * d0 + vb1[t] * d1 + vb2[t] * d2;
            q0[t] = b * (2.0 * vb0[t] * dot - d0);
            q1[t] = b * (2.0 * vb1[t] * dot + d1);
            q2[t] = b * (2.0 * vb2[t] * dot + d2);
        }
        for (int j = 0; j < m; j++) {
            if (eq[j]) {
                rowTarget[j] = 0.0;
                continue;
            }
            double corrector = affine.slack[j] * affine.lambda[j];
            rowTarget[j] = (sigmaMu - slack[j] * lambda[j] - corrector) / lambda[j];
        }
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) continue;
            double correctorPlus = (-affine.v[a]) * 0.5 * (affine.omega[a] + affine.h[a]);
            double correctorMinus = (affine.v[a]) * 0.5 * (affine.omega[a] - affine.h[a]);
            targetPlus[a] = sigmaMu - piPlus[a] * wPlus[a] - correctorPlus;
            targetMinus[a] = sigmaMu - piMinus[a] * wMinus[a] - correctorMinus;
        }
    }

    private void direction(Step d, double[] rhs) {
        double vHatX = 0.0;
        double vHatZ = 0.0;
        double[] qh1 = this.qh1Buf;
        double[] qh2 = this.qh2Buf;
        for (int t = 0; t < n; t++) {
            if (cone[t]) {
                qh1[t] = q1[t] - ratio1[t] * q0[t];
                qh2[t] = q2[t] - ratio2[t] * q0[t];
            } else {
                qh1[t] = 0.0;
                qh2[t] = 0.0;
            }
        }
        for (int j = 0; j < m; j++) rhs[j] = -residual[j] + rowTarget[j];
        for (int p = 0; p < xRows.length; p++) {
            int j = xRows[p];
            double r = rhs[j];
            double[] cxj = coefX[j];
            int last = lastCoupled[j];
            for (int t = firstCoupled[j]; t <= last; t++) r -= cxj[t] * qh1[t];
            rhs[j] = r;
        }
        for (int p = 0; p < zRows.length; p++) {
            int j = zRows[p];
            double r = rhs[j];
            double[] czj = coefZ[j];
            int last = lastCoupled[j];
            for (int t = firstCoupled[j]; t <= last; t++) r -= czj[t] * qh2[t];
            rhs[j] = r;
        }
        for (int p = 0; p < xzRows.length; p++) {
            int j = xzRows[p];
            double r = rhs[j];
            double[] cxj = coefX[j];
            double[] czj = coefZ[j];
            int last = lastCoupled[j];
            for (int t = firstCoupled[j]; t <= last; t++) r -= cxj[t] * qh1[t] + czj[t] * qh2[t];
            rhs[j] = r;
        }
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) continue;
            double den = wMinus[a] * piPlus[a] + wPlus[a] * piMinus[a];
            double vHat = (piPlus[a] * targetMinus[a] - piMinus[a] * targetPlus[a]) / den;
            if (a == 0) vHatX = vHat;
            else vHatZ = vHat;
            int[] br = boxRows[a];
            for (int bi = 0; bi < br.length; bi++) {
                int j = br[bi];
                rhs[j] -= p0coef[j] * vHat;
            }
        }
        System.arraycopy(rhs, 0, d.lambda, 0, m);
        solveFactored(chol, d.lambda);
        for (int j = 0; j < m; j++) {
            d.slack[j] = eq[j] ? 0.0 : rowTarget[j] - slack[j] / lambda[j] * d.lambda[j];
        }
        double[] dgx = d.gx;
        double[] dgz = d.gz;
        Arrays.fill(dgx, 0.0);
        Arrays.fill(dgz, 0.0);
        if (xzRows.length == 0) {
            for (int p = 0; p < xRows.length; p++) {
                int j = xRows[p];
                double dlj = d.lambda[j];
                if (dlj == 0.0) continue;
                double[] cxj = coefX[j];
                int last = lastCoupled[j];
                for (int t = firstCoupled[j]; t <= last; t++) dgx[t] -= cxj[t] * dlj;
            }
            for (int p = 0; p < zRows.length; p++) {
                int j = zRows[p];
                double dlj = d.lambda[j];
                if (dlj == 0.0) continue;
                double[] czj = coefZ[j];
                int last = lastCoupled[j];
                for (int t = firstCoupled[j]; t <= last; t++) dgz[t] -= czj[t] * dlj;
            }
        } else {
            for (int j = 0; j < m; j++) {
                double dlj = d.lambda[j];
                if (dlj == 0.0) continue;
                byte rk = rowKind[j];
                if (rk == 0) {
                    double[] cxj = coefX[j];
                    int last = lastCoupled[j];
                    for (int t = firstCoupled[j]; t <= last; t++) dgx[t] -= cxj[t] * dlj;
                } else if (rk == 1) {
                    double[] czj = coefZ[j];
                    int last = lastCoupled[j];
                    for (int t = firstCoupled[j]; t <= last; t++) dgz[t] -= czj[t] * dlj;
                } else if (rk == 2) {
                    double[] cxj = coefX[j];
                    double[] czj = coefZ[j];
                    int last = lastCoupled[j];
                    for (int t = firstCoupled[j]; t <= last; t++) {
                        dgx[t] -= cxj[t] * dlj;
                        dgz[t] -= czj[t] * dlj;
                    }
                }
            }
        }
        for (int t = 0; t < n; t++) {
            if (!cone[t]) {
                d.tau[t] = 0.0;
                d.x1[t] = 0.0;
                d.x2[t] = 0.0;
                continue;
            }
            double g0 = dgx[t];
            double g1 = dgz[t];
            d.tau[t] = q0[t] / h00[t] - ratio1[t] * g0 - ratio2[t] * g1;
            d.x1[t] = qh1[t] - k11[t] * g0 - k12[t] * g1;
            d.x2[t] = qh2[t] - k12[t] * g0 - k22[t] * g1;
        }
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) {
                d.omega[a] = 0.0;
                d.v[a] = 0.0;
                d.h[a] = 0.0;
                continue;
            }
            double h = 0.0;
            int[] br = boxRows[a];
            for (int bi = 0; bi < br.length; bi++) {
                int j = br[bi];
                h += p0coef[j] * d.lambda[j];
            }
            d.h[a] = h;
            double den = wMinus[a] * piPlus[a] + wPlus[a] * piMinus[a];
            d.v[a] = (a == 0 ? vHatX : vHatZ) + kappa[a] * h;
            d.omega[a] = (2.0 * (wMinus[a] * targetPlus[a] + wPlus[a] * targetMinus[a])
                    - (wMinus[a] * piPlus[a] - wPlus[a] * piMinus[a]) * h) / den;
        }
    }

    private double maxStep(int side, Step d) {
        double amax = INF;
        for (int j = 0; j < m; j++) {
            if (eq[j]) continue;
            if (side != PRIMAL && d.lambda[j] < 0.0) amax = Math.min(amax, -lambda[j] / d.lambda[j]);
            if (side != DUAL && d.slack[j] < 0.0) amax = Math.min(amax, -slack[j] / d.slack[j]);
        }
        for (int t = 0; t < n; t++) {
            if (!cone[t]) continue;
            if (side != PRIMAL) {
                amax = Math.min(amax, maxStepSoc(tau[t], gx[t], gz[t], d.tau[t], d.gx[t], d.gz[t]));
            }
            if (side != DUAL) {
                amax = Math.min(amax, maxStepSoc(mMag[t], x1[t], x2[t], 0.0, d.x1[t], d.x2[t]));
            }
        }
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) continue;
            double dwp = 0.5 * (d.omega[a] + d.h[a]);
            double dwm = 0.5 * (d.omega[a] - d.h[a]);
            if (side != PRIMAL && dwp < 0.0) amax = Math.min(amax, -wPlus[a] / dwp);
            if (side != PRIMAL && dwm < 0.0) amax = Math.min(amax, -wMinus[a] / dwm);
            if (side != DUAL && d.v[a] > 0.0) amax = Math.min(amax, piPlus[a] / d.v[a]);
            if (side != DUAL && d.v[a] < 0.0) amax = Math.min(amax, -piMinus[a] / d.v[a]);
        }
        return amax;
    }

    private double gapAfter(double alpha, Step d) {
        double after = 0.0;
        for (int t = 0; t < n; t++) {
            if (!cone[t]) continue;
            after += mMag[t] * (tau[t] + alpha * d.tau[t])
                    + (x1[t] + alpha * d.x1[t]) * (gx[t] + alpha * d.gx[t])
                    + (x2[t] + alpha * d.x2[t]) * (gz[t] + alpha * d.gz[t]);
        }
        for (int j = 0; j < m; j++) {
            if (!eq[j]) after += (slack[j] + alpha * d.slack[j]) * (lambda[j] + alpha * d.lambda[j]);
        }
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) continue;
            after += (piPlus[a] - alpha * d.v[a]) * (wPlus[a] + alpha * 0.5 * (d.omega[a] + d.h[a]))
                    + (piMinus[a] + alpha * d.v[a]) * (wMinus[a] + alpha * 0.5 * (d.omega[a] - d.h[a]));
        }
        return after;
    }

    private int advance(double alphaPrimal, double alphaDual, Step d) {
        boolean capped = false;
        for (int j = 0; j < m; j++) {
            lambda[j] += alphaDual * d.lambda[j];
            if (!eq[j]) slack[j] += alphaPrimal * d.slack[j];
            if (Double.isNaN(lambda[j])) return FAIL_NAN;
            if (Math.abs(lambda[j]) > LAMBDA_CAP) capped = true;
        }
        costates(lambda, gx, gz);
        for (int t = 0; t < n; t++) {
            double norm = StrictMath.hypot(gx[t], gz[t]);
            gNorm[t] = norm;
            if (!cone[t]) {
                tau[t] = norm;
                continue;
            }
            tau[t] += alphaDual * d.tau[t];
            x1[t] += alphaPrimal * d.x1[t];
            x2[t] += alphaPrimal * d.x2[t];
            if (!(tau[t] > norm)) tau[t] = norm * (1.0 + 1.0e-12) + 1.0e-300;
        }
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) continue;
            boxV[a] += alphaPrimal * d.v[a];
            boxOmega[a] += alphaDual * d.omega[a];
            double h = Math.abs(hAxis(lambda, a));
            if (!(boxOmega[a] > h)) boxOmega[a] = h * (1.0 + 1.0e-12) + 1.0e-300;
        }
        return capped ? FAIL_UNBOUNDED : FAIL_NONE;
    }

    private Result emitBest(double[] bestLambda, double[] bestX1, double[] bestX2, double[] bestV, int iters) {
        if (bestLambda == null) return null;
        double[] bestGx = new double[n];
        double[] bestGz = new double[n];
        costates(bestLambda, bestGx, bestGz);
        return emit(bestLambda, bestGx, bestGz, bestX1, bestX2, bestV, boundValue(bestLambda, bestGx, bestGz), false, iters);
    }

    private Result emit(double[] lambda, double[] gx, double[] gz, double[] x1, double[] x2, double[] v,
                        double value, boolean converged, int iters) {
        double[] ux = new double[n];
        double[] uz = new double[n];
        for (int t = 0; t < n; t++) {
            ux[t] = -x1[t];
            uz[t] = -x2[t];
        }
        double[] lambdaOut = new double[m];
        for (int j = 0; j < m; j++) lambdaOut[j] = lambda[j] / scale[j];
        return new Result(gx.clone(), gz.clone(), ux, uz, lambdaOut, value, converged, iters,
                gap, freeP0 != null ? v[0] : 0.0, freeP0 != null ? v[1] : 0.0);
    }

    private double boundValueCached() {
        double value = 0.0;
        for (int t = 0; t < n; t++) value += mMag[t] * gNorm[t];
        for (int j = 0; j < m; j++) value += lambda[j] * bPrime[j];
        if (freeP0 != null) {
            double hx = hAxis(lambda, 0);
            double hz = hAxis(lambda, 1);
            value += hx >= 0.0 ? hx * freeP0.dvHiX : hx * freeP0.dvLoX;
            value += hz >= 0.0 ? hz * freeP0.dvHiZ : hz * freeP0.dvLoZ;
        }
        return value;
    }

    private double boundValue(double[] lambda, double[] gx, double[] gz) {
        double value = 0.0;
        for (int t = 0; t < n; t++) value += mMag[t] * StrictMath.hypot(gx[t], gz[t]);
        for (int j = 0; j < m; j++) value += lambda[j] * bPrime[j];
        if (freeP0 != null) {
            double hx = hAxis(lambda, 0);
            double hz = hAxis(lambda, 1);
            value += hx >= 0.0 ? hx * freeP0.dvHiX : hx * freeP0.dvLoX;
            value += hz >= 0.0 ? hz * freeP0.dvHiZ : hz * freeP0.dvLoZ;
        }
        return value;
    }

    private double primalLowBound() {
        double lb = 0.0;
        for (int t = 0; t < n; t++) lb -= mMag[t] * StrictMath.hypot(cx[t], cz[t]);
        if (freeP0 != null) {
            lb -= Math.abs(freeP0.objDevX) * Math.max(Math.abs(freeP0.dvLoX), Math.abs(freeP0.dvHiX));
            lb -= Math.abs(freeP0.objDevZ) * Math.max(Math.abs(freeP0.dvLoZ), Math.abs(freeP0.dvHiZ));
        }
        return lb;
    }

    private void fail(int code, int iter, double mu) {
        this.failCode = code;
        this.failIter = iter;
        this.failMu = mu;
    }

    private Result trivial() {
        double[] gx = cx.clone();
        double[] gz = cz.clone();
        double[] ux = new double[n];
        double[] uz = new double[n];
        double value = 0.0;
        for (int t = 0; t < n; t++) {
            double nrm = StrictMath.hypot(gx[t], gz[t]);
            value += mMag[t] * nrm;
            if (nrm > 0.0) {
                ux[t] = mMag[t] * gx[t] / nrm;
                uz[t] = mMag[t] * gz[t] / nrm;
            }
        }
        double dvx = 0.0;
        double dvz = 0.0;
        if (freeP0 != null) {
            double hx = hAxis(EMPTY, 0);
            double hz = hAxis(EMPTY, 1);
            value += freeP0.support(hx, 0) + freeP0.support(hz, 1);
            dvx = freeP0.delta(hx, 0);
            dvz = freeP0.delta(hz, 1);
        }
        return new Result(gx, gz, ux, uz, new double[0], value, true, 0, 0.0, dvx, dvz);
    }

    private static final double[] EMPTY = new double[0];

    private double hAxis(double[] lambda, int a) {
        double h = a == 0 ? freeP0.objDevX : freeP0.objDevZ;
        if (lambda.length == 0) return h;
        int[] br = boxRows[a];
        for (int bi = 0; bi < br.length; bi++) {
            int j = br[bi];
            if (j < lambda.length) h += lambda[j] * p0coef[j];
        }
        return h;
    }

    private void costates(double[] lambda, double[] gx, double[] gz) {
        System.arraycopy(cx, 0, gx, 0, n);
        System.arraycopy(cz, 0, gz, 0, n);
        for (int j = 0; j < m; j++) {
            double lj = lambda[j];
            if (lj == 0.0) continue;
            int first = firstCoupled[j];
            int last = lastCoupled[j];
            if (last < first) continue;
            double[] cxj = coefX[j];
            double[] czj = coefZ[j];
            if (cxj != null) for (int t = first; t <= last; t++) gx[t] -= lj * cxj[t];
            if (czj != null) for (int t = first; t <= last; t++) gz[t] -= lj * czj[t];
        }
    }

    private static double maxStepSoc(double v0, double v1, double v2, double d0, double d1, double d2) {
        double a = d0 * d0 - d1 * d1 - d2 * d2;
        double b = v0 * d0 - v1 * d1 - v2 * d2;
        double c = v0 * v0 - v1 * v1 - v2 * v2;
        double step = INF;
        if (a < 0.0) {
            double disc = b * b - a * c;
            double sq = StrictMath.sqrt(disc);
            step = Math.min(step, minPos((-b - sq) / a, (-b + sq) / a));
        } else if (a > 0.0) {
            double disc = b * b - a * c;
            if (disc > 0.0) {
                double sq = StrictMath.sqrt(disc);
                step = Math.min(step, minPos((-b - sq) / a, (-b + sq) / a));
            }
        } else if (b < 0.0) {
            step = Math.min(step, -c / (2.0 * b));
        }
        if (d0 < 0.0) step = Math.min(step, -v0 / d0);
        return step;
    }

    private static double minPos(double r1, double r2) {
        double best = INF;
        if (r1 > 0.0 && r1 < best) best = r1;
        if (r2 > 0.0 && r2 < best) best = r2;
        return best;
    }

    private boolean factor(double[] S, double[] L) {
        double maxDiag = 0.0;
        double minDiag = Double.POSITIVE_INFINITY;
        for (int j = 0; j < m; j++) {
            double diag = S[j * m + j];
            if (diag > maxDiag) maxDiag = diag;
            if (diag < minDiag) minDiag = diag;
        }
        double jitter = 0.0;
        for (int attempt = 0; attempt < 12; attempt++) {
            if (factorFlat(S, L, m, jitter)) return true;
            jitter = jitter == 0.0 ? 1.0e-12 * (maxDiag + 1.0) : jitter * 10.0;
        }
        if (DEBUG) {
            double probe = jitter;
            int extra = 0;
            while (extra < 20 && !factorFlat(S, L, m, probe)) {
                probe *= 10.0;
                extra++;
            }
            System.out.printf("  factor FAIL m=%d minDiag=%.3e maxDiag=%.3e lastJitter=%.3e passJitter=%.3e%n",
                    m, minDiag, maxDiag, jitter, extra < 20 ? probe : Double.NaN);
        }
        return false;
    }

    private void solveFactored(double[] L, double[] x) {
        solveFlat(L, x, m);
    }

    private static boolean factorFlat(double[] a, double[] l, int n, double diagAdd) {
        int i = 0;
        for (; i + 1 < n; i += 2) {
            int i0 = i;
            int i1 = i + 1;
            int i0Off = i0 * n;
            int i1Off = i0Off + n;
            int j = 0;
            for (; j + 3 < i0; j += 4) {
                int j0Off = j * n;
                int j1Off = j0Off + n;
                int j2Off = j1Off + n;
                int j3Off = j2Off + n;
                double s00 = a[i0Off + j];
                double s01 = a[i0Off + j + 1];
                double s02 = a[i0Off + j + 2];
                double s03 = a[i0Off + j + 3];
                double s10 = a[i1Off + j];
                double s11 = a[i1Off + j + 1];
                double s12 = a[i1Off + j + 2];
                double s13 = a[i1Off + j + 3];
                for (int k = 0; k < j; k++) {
                    double li0 = l[i0Off + k];
                    double li1 = l[i1Off + k];
                    double lj0 = l[j0Off + k];
                    double lj1 = l[j1Off + k];
                    double lj2 = l[j2Off + k];
                    double lj3 = l[j3Off + k];
                    s00 -= li0 * lj0;
                    s01 -= li0 * lj1;
                    s02 -= li0 * lj2;
                    s03 -= li0 * lj3;
                    s10 -= li1 * lj0;
                    s11 -= li1 * lj1;
                    s12 -= li1 * lj2;
                    s13 -= li1 * lj3;
                }
                double d0 = l[j0Off + j];
                double l00 = s00 / d0;
                double l10 = s10 / d0;
                l[i0Off + j] = l00;
                l[i1Off + j] = l10;

                double b10 = l[j1Off + j];
                double b20 = l[j2Off + j];
                double b30 = l[j3Off + j];
                s01 -= l00 * b10;
                s02 -= l00 * b20;
                s03 -= l00 * b30;
                s11 -= l10 * b10;
                s12 -= l10 * b20;
                s13 -= l10 * b30;

                double d1 = l[j1Off + j + 1];
                double l01 = s01 / d1;
                double l11 = s11 / d1;
                l[i0Off + j + 1] = l01;
                l[i1Off + j + 1] = l11;

                double b21 = l[j2Off + j + 1];
                double b31 = l[j3Off + j + 1];
                s02 -= l01 * b21;
                s03 -= l01 * b31;
                s12 -= l11 * b21;
                s13 -= l11 * b31;

                double d2 = l[j2Off + j + 2];
                double l02 = s02 / d2;
                double l12 = s12 / d2;
                l[i0Off + j + 2] = l02;
                l[i1Off + j + 2] = l12;

                double b32 = l[j3Off + j + 2];
                s03 -= l02 * b32;
                s13 -= l12 * b32;

                double d3 = l[j3Off + j + 3];
                l[i0Off + j + 3] = s03 / d3;
                l[i1Off + j + 3] = s13 / d3;
            }
            for (; j < i0; j++) {
                int jOff = j * n;
                double s0 = a[i0Off + j];
                double s1 = a[i1Off + j];
                for (int k = 0; k < j; k++) {
                    double ljk = l[jOff + k];
                    s0 -= l[i0Off + k] * ljk;
                    s1 -= l[i1Off + k] * ljk;
                }
                double dj = l[jOff + j];
                l[i0Off + j] = s0 / dj;
                l[i1Off + j] = s1 / dj;
            }
            double d0 = a[i0Off + i0] + diagAdd;
            double s10 = a[i1Off + i0];
            double d1 = a[i1Off + i1] + diagAdd;
            for (int k = 0; k < i0; k++) {
                double li0 = l[i0Off + k];
                double li1 = l[i1Off + k];
                d0 -= li0 * li0;
                s10 -= li1 * li0;
                d1 -= li1 * li1;
            }
            if (d0 <= 0.0) return false;
            double r0 = StrictMath.sqrt(d0);
            l[i0Off + i0] = r0;
            double l10 = s10 / r0;
            l[i1Off + i0] = l10;
            d1 -= l10 * l10;
            if (d1 <= 0.0) return false;
            l[i1Off + i1] = StrictMath.sqrt(d1);
        }
        if (i < n) {
            int iOff = i * n;
            int j = 0;
            for (; j + 1 < i; j += 2) {
                int j0Off = j * n;
                int j1Off = j0Off + n;
                double s0 = a[iOff + j];
                double s1 = a[iOff + j + 1];
                for (int k = 0; k < j; k++) {
                    double lik = l[iOff + k];
                    s0 -= lik * l[j0Off + k];
                    s1 -= lik * l[j1Off + k];
                }
                double lij = s0 / l[j0Off + j];
                l[iOff + j] = lij;
                s1 -= lij * l[j1Off + j];
                l[iOff + j + 1] = s1 / l[j1Off + j + 1];
            }
            if (j < i) {
                int jOff = j * n;
                double s = a[iOff + j];
                for (int k = 0; k < j; k++) s -= l[iOff + k] * l[jOff + k];
                l[iOff + j] = s / l[jOff + j];
            }
            double s = a[iOff + i] + diagAdd;
            for (int k = 0; k < i; k++) {
                double lik = l[iOff + k];
                s -= lik * lik;
            }
            if (s <= 0.0) return false;
            l[iOff + i] = StrictMath.sqrt(s);
        }
        return true;
    }

    private static void solveFlat(double[] l, double[] x, int n) {
        for (int i = 0; i < n; i++) {
            int iOff = i * n;
            double s = x[i];
            for (int k = 0; k < i; k++) s -= l[iOff + k] * x[k];
            x[i] = s / l[iOff + i];
        }
        for (int i = n - 1; i >= 0; i--) {
            double s = x[i];
            for (int k = i + 1; k < n; k++) s -= l[k * n + i] * x[k];
            x[i] = s / l[i * n + i];
        }
    }
}

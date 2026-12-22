package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.List;

public final class BandQp {

    public static final int BAND = 3;

    private static final int MAX_SWEEPS = 600;
    private static final double SWEEP_TOL = 1.0e-10;
    private static final int MAX_ROUNDS = 12;
    private static final double ROW_TOL = 1.0e-9;
    private static final int WARM_SWEEPS = 4;

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private BandQp() {
    }

    private static final class Scratch {
        int mCap;
        int nCap;
        double[][] rowArr;
        double[] rhsArr;
        int[] rowFirst;
        int[] rowLen;
        double[][] ha;
        double[][] haPool;
        boolean[] active;
        int[] work;
        double[] qFlat;
        double[] lin;
        double[] cur;
        double[] res;
        double[] invQ;
        double[] sqrtQ;
        double[] hg;
        int[] freeIdx;
        boolean[] inFree;
        double[] subQ;
        double[] subL;
        double[] subR;

        void ensure(int m, int n) {
            if (n > nCap) {
                nCap = n;
                hg = new double[n];
                if (haPool != null) {
                    for (int i = 0; i < haPool.length; i++) {
                        haPool[i] = null;
                    }
                }
            }
            if (m > mCap) {
                int cap = Math.max(m, mCap * 2);
                mCap = cap;
                rowArr = new double[cap][];
                rhsArr = new double[cap];
                rowFirst = new int[cap];
                rowLen = new int[cap];
                ha = new double[cap][];
                haPool = new double[cap][];
                active = new boolean[cap];
                work = new int[cap];
                qFlat = new double[cap * cap];
                lin = new double[cap];
                cur = new double[cap];
                res = new double[cap];
                invQ = new double[cap];
                sqrtQ = new double[cap];
                freeIdx = new int[cap];
                inFree = new boolean[cap];
                subQ = new double[cap * cap];
                subL = new double[cap * cap];
                subR = new double[cap];
            }
        }

        double[] haSlot(int idx, int n) {
            double[] buf = haPool[idx];
            if (buf == null || buf.length < n) {
                buf = new double[nCap];
                haPool[idx] = buf;
            }
            return buf;
        }
    }

    public static final class Factor {
        private final double[][] l;
        private final double[] invDiag;
        private final int n;

        private Factor(double[][] l, double[] invDiag, int n) {
            this.l = l;
            this.invDiag = invDiag;
            this.n = n;
        }

        double[] solve(double[] b) {
            double[] y = new double[n];
            solveInto(b, 0, y);
            return y;
        }

        void solveInto(double[] b, int firstNz, double[] y) {
            double[][] l = this.l;
            double[] invD = this.invDiag;
            int n = this.n;
            for (int i = 0; i < firstNz; i++) {
                y[i] = 0.0;
            }
            for (int i = firstNz; i < n; i++) {
                double s = b[i];
                double[] li = l[i];
                if (i >= 1) s -= li[1] * y[i - 1];
                if (i >= 2) s -= li[2] * y[i - 2];
                if (i >= 3) s -= li[3] * y[i - 3];
                y[i] = s * invD[i];
            }
            for (int i = n - 1; i >= 0; i--) {
                double s = y[i];
                if (i + 1 < n) s -= l[i + 1][1] * y[i + 1];
                if (i + 2 < n) s -= l[i + 2][2] * y[i + 2];
                if (i + 3 < n) s -= l[i + 3][3] * y[i + 3];
                y[i] = s * invD[i];
            }
        }
    }

    public static Factor factor(double[][] band, double damping) {
        int n = band.length;
        double scale = 0.0;
        for (int i = 0; i < n; i++) {
            scale = Math.max(scale, band[i][0]);
        }
        double reg = damping * Math.max(scale, 1.0e-6) + 1.0e-9;
        double[][] l = new double[n][BAND + 1];
        double[] invDiag = new double[n];
        for (int i = 0; i < n; i++) {
            for (int k = Math.min(BAND, i); k >= 0; k--) {
                int j = i - k;
                double s = band[i][k] + (k == 0 ? reg : 0.0);
                for (int p = 1; p <= BAND - k && p <= j; p++) {
                    s -= l[i][k + p] * l[j][p];
                }
                if (k == 0) {
                    double d = StrictMath.sqrt(Math.max(s, 1.0e-300));
                    l[i][0] = d;
                    invDiag[i] = 1.0 / d;
                } else {
                    l[i][k] = s * invDiag[j];
                }
            }
        }
        return new Factor(l, invDiag, n);
    }

    public static double[] solve(Factor factor, double[] gradient, List<double[]> rows, List<Double> rhs, double multiplierCap) {
        int n = gradient.length;
        int m = rows.size();
        Scratch ws = SCRATCH.get();
        ws.ensure(Math.max(1, m), n);
        double[] hg = ws.hg;
        factor.solveInto(gradient, 0, hg);
        double[] step = new double[n];
        for (int i = 0; i < n; i++) {
            step[i] = -hg[i];
        }
        if (m == 0) {
            return step;
        }
        double[][] rowArr = ws.rowArr;
        double[] rhsArr = ws.rhsArr;
        int[] rowFirst = ws.rowFirst;
        int[] rowLen = ws.rowLen;
        boolean[] active = ws.active;
        for (int i = 0; i < m; i++) {
            double[] r = rows.get(i);
            rowArr[i] = r;
            rhsArr[i] = rhs.get(i).doubleValue();
            int len = n;
            while (len > 0 && r[len - 1] == 0.0) {
                len--;
            }
            int first = 0;
            while (first < len && r[first] == 0.0) {
                first++;
            }
            rowFirst[i] = first;
            rowLen[i] = len;
            active[i] = false;
        }
        double[][] ha = ws.ha;
        int[] work = ws.work;
        double[] qFlat = ws.qFlat;
        int qStride = m;
        double[] lin = ws.lin;
        double[] cur = ws.cur;
        double[] res = ws.res;
        double[] invQ = ws.invQ;
        double[] sqrtQ = ws.sqrtQ;
        int count = 0;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            int prevCount = count;
            for (int i = 0; i < m; i++) {
                if (active[i]) {
                    continue;
                }
                if (dot(rowArr[i], step, rowFirst[i], rowLen[i]) < rhsArr[i] - ROW_TOL) {
                    active[i] = true;
                    double[] dst = ws.haSlot(count, n);
                    factor.solveInto(rowArr[i], rowFirst[i], dst);
                    ha[i] = dst;
                    work[count++] = i;
                }
            }
            if (count == prevCount) {
                break;
            }
            for (int i = prevCount; i < count; i++) {
                int wi = work[i];
                double[] ai = rowArr[wi];
                int first = rowFirst[wi];
                int len = rowLen[wi];
                lin[i] = dot(ai, hg, first, len) + rhsArr[wi];
                cur[i] = 0.0;
                int iOff = i * qStride;
                for (int k = 0; k <= i; k++) {
                    double v = dot(ai, ha[work[k]], first, len);
                    qFlat[iOff + k] = v;
                    qFlat[k * qStride + i] = v;
                }
                double diag = qFlat[iOff + i];
                if (diag > 1.0e-18) {
                    invQ[i] = 1.0 / diag;
                    sqrtQ[i] = StrictMath.sqrt(diag);
                } else {
                    invQ[i] = 0.0;
                    sqrtQ[i] = 0.0;
                }
            }
            for (int i = 0; i < count; i++) {
                double r = lin[i];
                int iOff = i * qStride;
                for (int k = 0; k < prevCount; k++) {
                    double ck = cur[k];
                    if (ck != 0.0) {
                        r -= qFlat[iOff + k] * ck;
                    }
                }
                res[i] = r;
            }
            dualSolve(qFlat, qStride, lin, cur, res, invQ, sqrtQ, count, multiplierCap, ws);
            for (int x = 0; x < n; x++) {
                step[x] = -hg[x];
            }
            for (int w = 0; w < count; w++) {
                double l = cur[w];
                if (l == 0.0) {
                    continue;
                }
                double[] hi = ha[work[w]];
                for (int x = 0; x < n; x++) {
                    step[x] += l * hi[x];
                }
            }
        }
        return step;
    }

    private static void dualSolve(double[] qFlat, int qStride, double[] lin, double[] cur, double[] res,
                                  double[] invQ, double[] sqrtQ, int count, double cap, Scratch ws) {
        if (gsSweeps(qFlat, qStride, lin, cur, res, invQ, sqrtQ, count, cap, WARM_SWEEPS, false)) {
            return;
        }
        if (activeSetSolve(qFlat, qStride, lin, cur, res, invQ, sqrtQ, count, cap, ws)) {
            return;
        }
        gsSweeps(qFlat, qStride, lin, cur, res, invQ, sqrtQ, count, cap, MAX_SWEEPS, true);
    }

    private static boolean activeSetSolve(double[] qFlat, int qStride, double[] lin, double[] cur, double[] res,
                                          double[] invQ, double[] sqrtQ, int count, double cap, Scratch ws) {
        boolean[] inFree = ws.inFree;
        int[] freeIdx = ws.freeIdx;
        double[] subQ = ws.subQ;
        double[] subL = ws.subL;
        double[] subR = ws.subR;
        int k = 0;
        for (int i = 0; i < count; i++) {
            boolean f = invQ[i] > 0.0 && cur[i] > 0.0 && cur[i] < cap;
            inFree[i] = f;
            if (f) {
                freeIdx[k++] = i;
            }
        }
        int maxSteps = Math.max(24, 3 * count);
        for (int step = 0; step < maxSteps; step++) {
            if (k == 0) {
                int enter = pickEntering(cur, res, invQ, sqrtQ, inFree, count, cap);
                if (enter < 0) {
                    return true;
                }
                inFree[enter] = true;
                freeIdx[k++] = enter;
            }
            double maxDiag = 0.0;
            for (int a = 0; a < k; a++) {
                int fa = freeIdx[a];
                int faOff = fa * qStride;
                int aOff = a * k;
                subR[a] = res[fa];
                for (int b = 0; b <= a; b++) {
                    double v = qFlat[faOff + freeIdx[b]];
                    subQ[aOff + b] = v;
                    subQ[b * k + a] = v;
                }
                double diag = subQ[aOff + a];
                if (diag > maxDiag) {
                    maxDiag = diag;
                }
            }
            boolean regUsed = false;
            if (!SpdCholesky.factor(subQ, subL, k, k, 0.0)) {
                double reg = maxDiag * 1.0e-10 + 1.0e-18;
                if (!SpdCholesky.factor(subQ, subL, k, k, reg)) {
                    return false;
                }
                regUsed = true;
            }
            SpdCholesky.solveInPlace(subL, k, subR, k);
            double alpha = 1.0;
            if (regUsed) {
                double gDotD = 0.0;
                double dQd = 0.0;
                for (int a = 0; a < k; a++) {
                    double da = subR[a];
                    gDotD += res[freeIdx[a]] * da;
                    int aOff = a * k;
                    double qd = 0.0;
                    for (int b = 0; b < k; b++) {
                        qd += subQ[aOff + b] * subR[b];
                    }
                    dQd += da * qd;
                }
                if (gDotD <= 0.0) {
                    return false;
                }
                if (dQd > 1.0e-30) {
                    double opt = gDotD / dQd;
                    if (opt < alpha) {
                        alpha = opt;
                    }
                }
            }
            int blocker = -1;
            double blockVal = 0.0;
            for (int a = 0; a < k; a++) {
                double da = subR[a];
                int fa = freeIdx[a];
                double ca = cur[fa];
                if (da < 0.0 && ca + alpha * da <= 0.0) {
                    double t = -ca / da;
                    if (t < alpha) {
                        alpha = t;
                        blocker = a;
                        blockVal = 0.0;
                    }
                } else if (da > 0.0 && ca + alpha * da >= cap) {
                    double t = (cap - ca) / da;
                    if (t < alpha) {
                        alpha = t;
                        blocker = a;
                        blockVal = cap;
                    }
                }
            }
            if (alpha > 0.0) {
                for (int a = 0; a < k; a++) {
                    int fa = freeIdx[a];
                    if (a == blocker) {
                        cur[fa] = blockVal;
                    } else {
                        double nv = cur[fa] + alpha * subR[a];
                        if (nv <= 0.0) {
                            nv = 0.0;
                        } else if (nv >= cap) {
                            nv = cap;
                        }
                        cur[fa] = nv;
                    }
                }
                recomputeRes(qFlat, qStride, lin, cur, res, count);
            }
            if (blocker >= 0) {
                int fb = freeIdx[blocker];
                cur[fb] = blockVal;
                inFree[fb] = false;
                freeIdx[blocker] = freeIdx[--k];
                if (alpha == 0.0) {
                    recomputeRes(qFlat, qStride, lin, cur, res, count);
                }
                continue;
            }
            if (regUsed) {
                double errFree = 0.0;
                for (int a = 0; a < k; a++) {
                    int fa = freeIdx[a];
                    double e = Math.abs(res[fa]) * invQ[fa] * sqrtQ[fa];
                    if (e > errFree) {
                        errFree = e;
                    }
                }
                if (errFree > SWEEP_TOL) {
                    continue;
                }
            }
            int enter = pickEntering(cur, res, invQ, sqrtQ, inFree, count, cap);
            if (enter < 0) {
                return true;
            }
            inFree[enter] = true;
            freeIdx[k++] = enter;
        }
        return false;
    }

    private static int pickEntering(double[] cur, double[] res, double[] invQ, double[] sqrtQ,
                                    boolean[] inFree, int count, double cap) {
        int best = -1;
        double bestErr = SWEEP_TOL;
        for (int i = 0; i < count; i++) {
            double inv = invQ[i];
            if (inv == 0.0 || inFree[i]) {
                continue;
            }
            double old = cur[i];
            double next = old + res[i] * inv;
            if (next <= 0.0) {
                next = 0.0;
            } else if (next >= cap) {
                next = cap;
            }
            double err = Math.abs(next - old) * sqrtQ[i];
            if (err > bestErr) {
                bestErr = err;
                best = i;
            }
        }
        return best;
    }

    private static void recomputeRes(double[] qFlat, int qStride, double[] lin, double[] cur, double[] res, int count) {
        for (int i = 0; i < count; i++) {
            double r = lin[i];
            int iOff = i * qStride;
            for (int k = 0; k < count; k++) {
                double ck = cur[k];
                if (ck != 0.0) {
                    r -= qFlat[iOff + k] * ck;
                }
            }
            res[i] = r;
        }
    }

    private static boolean gsSweeps(double[] qFlat, int qStride, double[] lin, double[] cur, double[] res,
                                    double[] invQ, double[] sqrtQ, int count, double cap, int maxSweeps,
                                    boolean checkDrift) {
        for (int sweep = 0; sweep < maxSweeps; sweep++) {
            double change = 0.0;
            for (int i = 0; i < count; i++) {
                double inv = invQ[i];
                if (inv == 0.0) {
                    continue;
                }
                double old = cur[i];
                double next = old + res[i] * inv;
                if (next <= 0.0) {
                    next = 0.0;
                } else if (next >= cap) {
                    next = cap;
                }
                double delta = next - old;
                if (delta == 0.0) {
                    continue;
                }
                cur[i] = next;
                double c = Math.abs(delta) * sqrtQ[i];
                if (c > change) {
                    change = c;
                }
                int iOff = i * qStride;
                for (int j = 0; j < count; j++) {
                    res[j] -= delta * qFlat[iOff + j];
                }
            }
            if (change < SWEEP_TOL) {
                if (checkDrift && sweep >= 64) {
                    double maxDrift = 0.0;
                    for (int i = 0; i < count; i++) {
                        double r = lin[i];
                        int iOff = i * qStride;
                        for (int k = 0; k < count; k++) {
                            double ck = cur[k];
                            if (ck != 0.0) {
                                r -= qFlat[iOff + k] * ck;
                            }
                        }
                        maxDrift = Math.max(maxDrift, Math.abs(r - res[i]));
                        res[i] = r;
                    }
                    if (maxDrift * 1.0e2 <= SWEEP_TOL) {
                        return true;
                    }
                } else {
                    return true;
                }
            }
        }
        return false;
    }

    private static double dot(double[] a, double[] b, int first, int len) {
        double v0 = 0.0;
        double v1 = 0.0;
        int x = first;
        int lim = len - 1;
        for (; x < lim; x += 2) {
            v0 += a[x] * b[x];
            v1 += a[x + 1] * b[x + 1];
        }
        if (x < len) {
            v0 += a[x] * b[x];
        }
        return v0 + v1;
    }
}

package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.List;

final class BandQp {

    static final int BAND = 3;

    private static final int MAX_SWEEPS = 600;
    private static final double SWEEP_TOL = 1.0e-10;
    private static final int MAX_ROUNDS = 12;
    private static final double ROW_TOL = 1.0e-9;

    private BandQp() {
    }

    static final class Factor {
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
            double[][] l = this.l;
            double[] invD = this.invDiag;
            for (int i = 0; i < n; i++) {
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
            return y;
        }
    }

    static Factor factor(double[][] band, double damping) {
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

    static double[] solve(Factor factor, double[] gradient, List<double[]> rows, List<Double> rhs, double multiplierCap) {
        int n = gradient.length;
        double[] hg = factor.solve(gradient);
        double[] step = new double[n];
        for (int i = 0; i < n; i++) {
            step[i] = -hg[i];
        }
        int m = rows.size();
        if (m == 0) {
            return step;
        }
        double[][] rowArr = new double[m][];
        double[] rhsArr = new double[m];
        int[] rowLen = new int[m];
        for (int i = 0; i < m; i++) {
            double[] r = rows.get(i);
            rowArr[i] = r;
            rhsArr[i] = rhs.get(i).doubleValue();
            int len = n;
            while (len > 0 && r[len - 1] == 0.0) {
                len--;
            }
            rowLen[i] = len;
        }
        double[][] ha = new double[m][];
        boolean[] active = new boolean[m];
        int[] work = new int[m];
        double[][] q = new double[m][];
        double[] lin = new double[m];
        double[] cur = new double[m];
        double[] res = new double[m];
        double[] invQ = new double[m];
        double[] sqrtQ = new double[m];
        int count = 0;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            int prevCount = count;
            for (int i = 0; i < m; i++) {
                if (active[i]) {
                    continue;
                }
                if (dot(rowArr[i], step, rowLen[i]) < rhsArr[i] - ROW_TOL) {
                    active[i] = true;
                    ha[i] = factor.solve(rowArr[i]);
                    work[count++] = i;
                }
            }
            if (count == prevCount) {
                break;
            }
            for (int i = prevCount; i < count; i++) {
                int wi = work[i];
                double[] ai = rowArr[wi];
                int len = rowLen[wi];
                lin[i] = dot(ai, hg, len) + rhsArr[wi];
                cur[i] = 0.0;
                double[] qi = new double[m];
                q[i] = qi;
                for (int k = 0; k <= i; k++) {
                    double v = dot(ai, ha[work[k]], len);
                    qi[k] = v;
                    q[k][i] = v;
                }
                double diag = qi[i];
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
                double[] qi = q[i];
                for (int k = 0; k < prevCount; k++) {
                    double ck = cur[k];
                    if (ck != 0.0) {
                        r -= qi[k] * ck;
                    }
                }
                res[i] = r;
            }
            dualAscent(q, lin, cur, res, invQ, sqrtQ, count, multiplierCap);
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

    private static void dualAscent(double[][] q, double[] lin, double[] cur, double[] res,
                                   double[] invQ, double[] sqrtQ, int count, double cap) {
        for (int sweep = 0; sweep < MAX_SWEEPS; sweep++) {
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
                double[] qr = q[i];
                for (int j = 0; j < count; j++) {
                    res[j] -= delta * qr[j];
                }
            }
            if (change < SWEEP_TOL) {
                if (sweep >= 64) {
                    double maxDrift = 0.0;
                    for (int i = 0; i < count; i++) {
                        double r = lin[i];
                        double[] qr = q[i];
                        for (int k = 0; k < count; k++) {
                            double ck = cur[k];
                            if (ck != 0.0) {
                                r -= qr[k] * ck;
                            }
                        }
                        maxDrift = Math.max(maxDrift, Math.abs(r - res[i]));
                        res[i] = r;
                    }
                    if (maxDrift * 1.0e2 <= SWEEP_TOL) {
                        break;
                    }
                } else {
                    break;
                }
            }
        }
    }

    private static double dot(double[] a, double[] b, int n) {
        double v = 0.0;
        for (int x = 0; x < n; x++) {
            v += a[x] * b[x];
        }
        return v;
    }
}

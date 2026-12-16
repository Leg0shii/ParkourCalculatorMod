package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.List;

public final class ThrustPlan {

    public static final double TOLERANCE = 1.0e-9;
    public static final int MAX_ITERATIONS = 400;

    private static final int LINE_STEPS = 6;
    private static final double ARMIJO = 1.0e-4;
    private static final double MIN_DAMPING = 1.0e-10;
    private static final double START_DAMPING = 1.0e-6;
    private static final double DAMPING_UP = 10.0;
    private static final double DAMPING_DOWN = 3.0;
    private static final int DAMPING_TRIES = 16;

    public static final class Row {
        final double[] ax;
        final double[] az;
        final double rhs;
        final boolean eq;

        public Row(double[] ax, double[] az, double rhs, boolean eq) {
            this.ax = ax;
            this.az = az;
            this.rhs = rhs;
            this.eq = eq;
        }
    }

    public static final class Result {
        public final double[] vx;
        public final double[] vz;
        public final double[] qx;
        public final double[] qz;
        public final double[] multipliers;
        public final double[] residual;
        public final double violation;
        public final boolean converged;
        public final int iterations;

        Result(double[] vx, double[] vz, double[] qx, double[] qz, double[] multipliers, double[] residual,
               double violation, boolean converged, int iterations) {
            this.vx = vx;
            this.vz = vz;
            this.qx = qx;
            this.qz = qz;
            this.multipliers = multipliers;
            this.residual = residual;
            this.violation = violation;
            this.converged = converged;
            this.iterations = iterations;
        }

        public double share(int t) {
            return StrictMath.hypot(vx[t], vz[t]);
        }
    }

    private final int n;
    private final int m;
    private final double[] cost;
    private final double[][] rowAx;
    private final double[][] rowAz;
    private final double[] rowRhs;
    private final boolean[] rowEq;
    private final int[] rowAxis;
    private final int[][] nzIdx;
    private final double[][] nzVal;
    private final int[] nzLen;
    private final double[] reach;
    private final double[] qx;
    private final double[] qz;
    private final double[] vx;
    private final double[] vz;
    private final double cap;

    private ThrustPlan(int n, double[] cost, List<Row> rows, double cap) {
        this.n = n;
        this.m = rows.size();
        this.cost = cost;
        this.cap = cap;
        this.qx = new double[n];
        this.qz = new double[n];
        this.vx = new double[n];
        this.vz = new double[n];
        this.rowAx = new double[m][];
        this.rowAz = new double[m][];
        this.rowRhs = new double[m];
        this.rowEq = new boolean[m];
        this.rowAxis = new int[m];
        this.nzIdx = new int[m][];
        this.nzVal = new double[m][];
        this.nzLen = new int[m];
        this.reach = new double[m];
        for (int i = 0; i < m; i++) {
            Row r = rows.get(i);
            double[] ax = r.ax;
            double[] az = r.az;
            rowAx[i] = ax;
            rowAz[i] = az;
            rowRhs[i] = r.rhs;
            rowEq[i] = r.eq;
            int cntX = 0;
            int cntZ = 0;
            double rr = 0.0;
            for (int t = 0; t < n; t++) {
                double x = ax[t];
                double z = az[t];
                if (x != 0.0) {
                    cntX++;
                    rr += x * x;
                }
                if (z != 0.0) {
                    cntZ++;
                    rr += z * z;
                }
            }
            reach[i] = rr;
            if (cntZ == 0) {
                rowAxis[i] = 0;
                int[] idx = new int[cntX];
                double[] val = new double[cntX];
                int p = 0;
                for (int t = 0; t < n; t++) {
                    if (ax[t] != 0.0) {
                        idx[p] = t;
                        val[p] = ax[t];
                        p++;
                    }
                }
                nzIdx[i] = idx;
                nzVal[i] = val;
                nzLen[i] = cntX;
            } else if (cntX == 0) {
                rowAxis[i] = 1;
                int[] idx = new int[cntZ];
                double[] val = new double[cntZ];
                int p = 0;
                for (int t = 0; t < n; t++) {
                    if (az[t] != 0.0) {
                        idx[p] = t;
                        val[p] = az[t];
                        p++;
                    }
                }
                nzIdx[i] = idx;
                nzVal[i] = val;
                nzLen[i] = cntZ;
            } else {
                rowAxis[i] = 2;
                int cnt = 0;
                for (int t = 0; t < n; t++) {
                    if (ax[t] != 0.0 || az[t] != 0.0) cnt++;
                }
                int[] idx = new int[cnt];
                int p = 0;
                for (int t = 0; t < n; t++) {
                    if (ax[t] != 0.0 || az[t] != 0.0) idx[p++] = t;
                }
                nzIdx[i] = idx;
                nzLen[i] = cnt;
            }
        }
    }

    public static Result solve(int n, double[] cost, List<Row> rows, double softness, double[] warm, long deadlineNanos) {
        return solve(n, cost, rows, softness, warm, MAX_ITERATIONS, Double.POSITIVE_INFINITY, deadlineNanos);
    }

    public static Result solve(int n, double[] cost, List<Row> rows, double softness, double[] warm, int maxIterations,
                               double multiplierCap, long deadlineNanos) {
        ThrustPlan plan = new ThrustPlan(n, cost, rows, multiplierCap);
        double[] lam = new double[rows.size()];
        if (warm != null && warm.length == lam.length) {
            for (int i = 0; i < lam.length; i++) {
                lam[i] = plan.clamp(i, warm[i]);
            }
        }
        return plan.run(lam, softness, maxIterations, deadlineNanos);
    }

    private double clamp(int i, double value) {
        double low = rowEq[i] ? -cap : 0.0;
        return Math.max(low, Math.min(cap, value));
    }

    private boolean blocked(int i, double lam, double g) {
        if (lam >= cap && g > 0.0) {
            return true;
        }
        return rowEq[i] && lam <= -cap && g < 0.0;
    }

    private boolean stuck(double[] g) {
        if (cap < Double.POSITIVE_INFINITY) {
            return false;
        }
        for (int i = 0; i < m; i++) {
            if ((rowEq[i] ? Math.abs(g[i]) : g[i]) <= TOLERANCE) {
                continue;
            }
            if (nzLen[i] == 0) {
                return true;
            }
        }
        return false;
    }

    private Result run(double[] lam, double eps, int maxIterations, long deadlineNanos) {
        double[] g = new double[m];
        double value = evaluate(lam, eps, g);
        boolean converged = false;
        int it = 0;
        boolean stuck = stuck(g);
        double damping = START_DAMPING;
        int[] active = new int[m];
        double[] next = new double[m];
        double[] gNext = new double[m];
        double[] step = new double[m];
        double[] wxx = new double[n];
        double[] wxz = new double[n];
        double[] wzz = new double[n];
        double[] wx = new double[n];
        double[] wz = new double[n];
        double[] hFlat = new double[m * m];
        double[] lFlat = new double[m * m];
        double[] rhs = new double[m];
        double[] cholY = new double[m];
        double[] solved = new double[m];
        for (; it < maxIterations && !stuck; it++) {
            if (deadlineNanos != 0L && System.nanoTime() >= deadlineNanos) {
                break;
            }
            int k = 0;
            double worst = 0.0;
            double scale = 1.0e-12;
            double invEps = 1.0 / eps;
            for (int i = 0; i < m; i++) {
                if (blocked(i, lam[i], g[i])) {
                    continue;
                }
                boolean held = rowEq[i] || lam[i] > 0.0;
                if (held || g[i] > TOLERANCE) {
                    active[k++] = i;
                    double w = held ? Math.abs(g[i]) : g[i];
                    if (w > worst) worst = w;
                    double sc = reach[i] * invEps;
                    if (sc > scale) scale = sc;
                }
            }
            if (worst <= TOLERANCE) {
                converged = true;
                break;
            }
            hessian(active, k, eps, wxx, wxz, wzz, wx, wz, hFlat);
            boolean moved = false;
            for (int attempt = 0; attempt < DAMPING_TRIES && !moved; attempt++) {
                if (attempt + 1 < DAMPING_TRIES) {
                    newton(active, k, hFlat, lFlat, g, rhs, cholY, solved, step, damping * scale);
                } else {
                    ascent(lam, g, scale, step);
                }
                double t = 1.0;
                for (int ls = 0; ls < LINE_STEPS; ls++) {
                    double predicted = 0.0;
                    for (int i = 0; i < m; i++) {
                        double nv = clamp(i, lam[i] + t * step[i]);
                        next[i] = nv;
                        predicted += g[i] * (nv - lam[i]);
                    }
                    if (predicted > 0.0) {
                        double trial = evaluate(next, eps, gNext);
                        if (trial >= value + ARMIJO * predicted) {
                            System.arraycopy(next, 0, lam, 0, m);
                            System.arraycopy(gNext, 0, g, 0, m);
                            value = trial;
                            moved = true;
                            if (ls == 0 && attempt == 0) {
                                damping = Math.max(MIN_DAMPING, damping / DAMPING_DOWN);
                            }
                            break;
                        }
                    }
                    t *= 0.5;
                }
                if (!moved) {
                    damping *= DAMPING_UP;
                }
            }
            if (!moved) {
                break;
            }
        }
        evaluate(lam, eps, g);
        double violation = 0.0;
        for (int i = 0; i < m; i++) {
            violation = Math.max(violation, rowEq[i] ? Math.abs(g[i]) : g[i]);
        }
        return new Result(vx.clone(), vz.clone(), qx.clone(), qz.clone(), lam, g, violation, converged, it);
    }

    private double evaluate(double[] lam, double eps, double[] g) {
        java.util.Arrays.fill(qx, 0.0);
        java.util.Arrays.fill(qz, 0.0);
        double value = 0.0;
        for (int i = 0; i < m; i++) {
            double l = lam[i];
            if (l == 0.0) {
                continue;
            }
            int axis = rowAxis[i];
            int len = nzLen[i];
            int[] idx = nzIdx[i];
            if (axis == 0) {
                double[] val = nzVal[i];
                for (int p = 0; p < len; p++) qx[idx[p]] -= l * val[p];
            } else if (axis == 1) {
                double[] val = nzVal[i];
                for (int p = 0; p < len; p++) qz[idx[p]] -= l * val[p];
            } else {
                double[] ax = rowAx[i];
                double[] az = rowAz[i];
                for (int p = 0; p < len; p++) {
                    int t = idx[p];
                    qx[t] -= l * ax[t];
                    qz[t] -= l * az[t];
                }
            }
            value -= l * rowRhs[i];
        }
        double invEps = 1.0 / eps;
        double halfEps = 0.5 * eps;
        for (int t = 0; t < n; t++) {
            double xt = qx[t];
            double zt = qz[t];
            double q2 = xt * xt + zt * zt;
            if (q2 <= 0.0) {
                vx[t] = 0.0;
                vz[t] = 0.0;
                continue;
            }
            double q = StrictMath.sqrt(q2);
            double ct = cost[t];
            double s = (q - ct) * invEps;
            if (s <= 0.0) {
                vx[t] = 0.0;
                vz[t] = 0.0;
                continue;
            }
            if (s > 1.0) s = 1.0;
            double ratio = s / q;
            vx[t] = ratio * xt;
            vz[t] = ratio * zt;
            value += (ct - q) * s + halfEps * s * s;
        }
        for (int i = 0; i < m; i++) {
            double sum = -rowRhs[i];
            int axis = rowAxis[i];
            int len = nzLen[i];
            int[] idx = nzIdx[i];
            if (axis == 0) {
                double[] val = nzVal[i];
                for (int p = 0; p < len; p++) sum += val[p] * vx[idx[p]];
            } else if (axis == 1) {
                double[] val = nzVal[i];
                for (int p = 0; p < len; p++) sum += val[p] * vz[idx[p]];
            } else {
                double[] ax = rowAx[i];
                double[] az = rowAz[i];
                for (int p = 0; p < len; p++) {
                    int t = idx[p];
                    sum += ax[t] * vx[t] + az[t] * vz[t];
                }
            }
            g[i] = sum;
        }
        return value;
    }

    private void ascent(double[] lam, double[] g, double scale, double[] step) {
        double invScale = 1.0 / scale;
        for (int i = 0; i < m; i++) {
            boolean free = rowEq[i] || lam[i] > 0.0 || g[i] > 0.0;
            step[i] = free && !blocked(i, lam[i], g[i]) ? g[i] * invScale : 0.0;
        }
    }

    private void hessian(int[] active, int k, double eps, double[] wxx, double[] wxz, double[] wzz,
                         double[] wx, double[] wz, double[] hFlat) {
        double invEps = 1.0 / eps;
        for (int t = 0; t < n; t++) {
            double xt = qx[t];
            double zt = qz[t];
            double q2 = xt * xt + zt * zt;
            if (q2 <= 0.0) {
                wxx[t] = 0.0;
                wxz[t] = 0.0;
                wzz[t] = 0.0;
                continue;
            }
            double q = StrictMath.sqrt(q2);
            double s = (q - cost[t]) * invEps;
            if (s <= 0.0) {
                wxx[t] = 0.0;
                wxz[t] = 0.0;
                wzz[t] = 0.0;
                continue;
            }
            if (s > 1.0) s = 1.0;
            double invQ = 1.0 / q;
            double cx = xt * invQ;
            double cz = zt * invQ;
            double along = s < 1.0 ? invEps : 0.0;
            double across = s * invQ;
            wxx[t] = along * cx * cx + across * cz * cz;
            wxz[t] = (along - across) * cx * cz;
            wzz[t] = along * cz * cz + across * cx * cx;
        }
        for (int a = 0; a < k; a++) {
            int ra = active[a];
            int axisA = rowAxis[ra];
            int lenA = nzLen[ra];
            int[] idxA = nzIdx[ra];
            if (axisA == 0) {
                double[] valA = nzVal[ra];
                for (int b = a; b < k; b++) {
                    int rb = active[b];
                    int axisB = rowAxis[rb];
                    double sum = 0.0;
                    if (axisB == 0) {
                        double[] bAx = rowAx[rb];
                        for (int p = 0; p < lenA; p++) {
                            int t = idxA[p];
                            sum += wxx[t] * valA[p] * bAx[t];
                        }
                    } else if (axisB == 1) {
                        double[] bAz = rowAz[rb];
                        for (int p = 0; p < lenA; p++) {
                            int t = idxA[p];
                            sum += wxz[t] * valA[p] * bAz[t];
                        }
                    } else {
                        double[] bAx = rowAx[rb];
                        double[] bAz = rowAz[rb];
                        for (int p = 0; p < lenA; p++) {
                            int t = idxA[p];
                            sum += valA[p] * (wxx[t] * bAx[t] + wxz[t] * bAz[t]);
                        }
                    }
                    hFlat[a * k + b] = sum;
                    hFlat[b * k + a] = sum;
                }
            } else if (axisA == 1) {
                double[] valA = nzVal[ra];
                for (int b = a; b < k; b++) {
                    int rb = active[b];
                    int axisB = rowAxis[rb];
                    double sum = 0.0;
                    if (axisB == 1) {
                        double[] bAz = rowAz[rb];
                        for (int p = 0; p < lenA; p++) {
                            int t = idxA[p];
                            sum += wzz[t] * valA[p] * bAz[t];
                        }
                    } else if (axisB == 0) {
                        double[] bAx = rowAx[rb];
                        for (int p = 0; p < lenA; p++) {
                            int t = idxA[p];
                            sum += wxz[t] * valA[p] * bAx[t];
                        }
                    } else {
                        double[] bAx = rowAx[rb];
                        double[] bAz = rowAz[rb];
                        for (int p = 0; p < lenA; p++) {
                            int t = idxA[p];
                            sum += valA[p] * (wxz[t] * bAx[t] + wzz[t] * bAz[t]);
                        }
                    }
                    hFlat[a * k + b] = sum;
                    hFlat[b * k + a] = sum;
                }
            } else {
                double[] aAx = rowAx[ra];
                double[] aAz = rowAz[ra];
                for (int p = 0; p < lenA; p++) {
                    int t = idxA[p];
                    wx[p] = wxx[t] * aAx[t] + wxz[t] * aAz[t];
                    wz[p] = wxz[t] * aAx[t] + wzz[t] * aAz[t];
                }
                for (int b = a; b < k; b++) {
                    int rb = active[b];
                    double[] bAx = rowAx[rb];
                    double[] bAz = rowAz[rb];
                    double sum = 0.0;
                    for (int p = 0; p < lenA; p++) {
                        int t = idxA[p];
                        sum += wx[p] * bAx[t] + wz[p] * bAz[t];
                    }
                    hFlat[a * k + b] = sum;
                    hFlat[b * k + a] = sum;
                }
            }
        }
    }

    private void newton(int[] active, int k, double[] hFlat, double[] lFlat, double[] g,
                        double[] rhs, double[] cholY, double[] solved, double[] step, double ridge) {
        for (int a = 0; a < k; a++) {
            rhs[a] = g[active[a]];
        }
        boolean ok = false;
        for (int tries = 0; tries < 12 && !ok; tries++) {
            ok = choleskyFlat(hFlat, lFlat, rhs, cholY, solved, k, ridge);
            ridge *= 10.0;
        }
        java.util.Arrays.fill(step, 0.0);
        for (int a = 0; a < k; a++) {
            step[active[a]] = ok ? solved[a] : rhs[a];
        }
    }

    private static boolean choleskyFlat(double[] h, double[] l, double[] rhs, double[] y, double[] out,
                                        int k, double ridge) {
        for (int i = 0; i < k; i++) {
            int iOff = i * k;
            for (int j = 0; j < i; j++) {
                int jOff = j * k;
                double sum = h[iOff + j];
                for (int x = 0; x < j; x++) {
                    sum -= l[iOff + x] * l[jOff + x];
                }
                l[iOff + j] = sum / l[jOff + j];
            }
            double sum = h[iOff + i] + ridge;
            for (int x = 0; x < i; x++) {
                double lix = l[iOff + x];
                sum -= lix * lix;
            }
            if (!(sum > 0.0)) {
                return false;
            }
            l[iOff + i] = StrictMath.sqrt(sum);
        }
        for (int i = 0; i < k; i++) {
            int iOff = i * k;
            double sum = rhs[i];
            for (int x = 0; x < i; x++) {
                sum -= l[iOff + x] * y[x];
            }
            y[i] = sum / l[iOff + i];
        }
        for (int i = k - 1; i >= 0; i--) {
            double sum = y[i];
            for (int x = i + 1; x < k; x++) {
                sum -= l[x * k + i] * out[x];
            }
            out[i] = sum / l[i * k + i];
        }
        return true;
    }
}

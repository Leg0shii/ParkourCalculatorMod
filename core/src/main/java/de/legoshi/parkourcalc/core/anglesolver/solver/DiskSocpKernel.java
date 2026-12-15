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

    private static final int QR_BLOCK = 48;
    private static final double QR_REL_SQ = 1.0e-26;

    private static final class SchurBlock {
        final int b0;
        final int b1;
        final double[] qX0;
        final double[] qX1;
        final int[] compX;
        final double[] cX0;
        final double[] cX1;
        final int[] rawX;
        final double[] qZ0;
        final double[] qZ1;
        final int[] compZ;
        final double[] cZ0;
        final double[] cZ1;
        final int[] rawZ;
        final int[] xz;

        SchurBlock(int b0, int b1, double[] qX0, double[] qX1, int[] compX, double[] cX0, double[] cX1, int[] rawX,
                   double[] qZ0, double[] qZ1, int[] compZ, double[] cZ0, double[] cZ1, int[] rawZ, int[] xz) {
            this.b0 = b0;
            this.b1 = b1;
            this.qX0 = qX0;
            this.qX1 = qX1;
            this.compX = compX;
            this.cX0 = cX0;
            this.cX1 = cX1;
            this.rawX = rawX;
            this.qZ0 = qZ0;
            this.qZ1 = qZ1;
            this.compZ = compZ;
            this.cZ0 = cZ0;
            this.cZ1 = cZ1;
            this.rawZ = rawZ;
            this.xz = xz;
        }
    }

    private final int n;
    private final int m;
    private final int mG;
    private final int mL;
    private final double[] cx;
    private final double[] cz;
    private final double[] mMag;
    private final int[] axis;
    private final double[] bPrime;
    private final boolean[] eq;
    private final double[] scale;
    private final double[] p0coef;
    private final int[] globRow;
    private final double[][] gCoefX;
    private final double[][] gCoefZ;
    private final int[] gFirst;
    private final int[] gLast;
    private final byte[] gKind;
    private final int[] gXRows;
    private final int[] gZRows;
    private final int[] gXzRows;
    private final boolean hasEmptyGlob;
    private final SchurBlock[] blocks;
    private final int blkDim;
    private final double[][] blkC;
    private final int[] blkFirst;
    private final int[] blkLast;
    private final int[] blkAllRows;
    private final int[] blkXRows;
    private final int[] blkZRows;
    private final int[] locStart;
    private final int[] locRow;
    private final int[] locTick;
    private final double[] locAx;
    private final double[] locAz;
    private final int[] locTicks;
    private final int[] locCholOff;
    private final int locCholSize;
    private final int maxLoc;
    private final int[][] boxRows;
    private final int[][] boxRowsG;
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
    private double[] detK;
    private double[] ck11;
    private double[] ck12;
    private double[] ck22;
    private double[] schurW1;
    private double[] schurW2;
    private double[] schurW1b;
    private double[] schurW2b;
    private double[] blkGxx;
    private double[] blkGzz;
    private double[] blkGxz;
    private double[] blkWx0;
    private double[] blkWz0;
    private double[] blkWx1;
    private double[] blkWz1;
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
    private double[] rhsG;
    private double[] locChol;
    private double[] locS;
    private double[] locTmp;
    private double[] uLoc1;
    private double[] uLoc2;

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
        this.cone = new boolean[n];
        int cones = 0;
        for (int t = 0; t < n; t++) {
            cone[t] = mMag[t] > 0.0;
            if (cone[t]) cones++;
        }
        this.axis = new int[m];
        this.bPrime = new double[m];
        this.eq = new boolean[m];
        this.scale = new double[m];
        this.p0coef = new double[m];
        double[][] tmpCx = new double[m][];
        double[][] tmpCz = new double[m][];
        int[] tmpFirst = new int[m];
        int[] tmpLast = new int[m];
        boolean[] isLocal = new boolean[m];
        int[] tmpLocTick = new int[m];
        double[] tmpLocAx = new double[m];
        double[] tmpLocAz = new double[m];
        int[] locCount = new int[n];
        int inequalities = 0;
        int localTotal = 0;
        for (int j = 0; j < mw; j++) {
            JumpLinearModel.Wall w = walls.get(j);
            axis[j] = w.boxAxis;
            eq[j] = w.eq;
            if (!w.eq) inequalities++;
            double[] wx = w.axis == 2 ? w.coefX : (w.axis == 0 ? w.coef : null);
            double[] wz = w.axis == 2 ? w.coefZ : (w.axis == 0 ? null : w.coef);
            double s = Math.abs(w.bPrime);
            int first = n;
            int last = -1;
            if (wx != null) {
                int lim = Math.min(wx.length, n);
                for (int t = 0; t < lim; t++) {
                    double v = wx[t];
                    if (v != 0.0) {
                        double av = Math.abs(v);
                        if (av > s) s = av;
                        if (t < first) first = t;
                        if (t > last) last = t;
                    }
                }
            }
            if (wz != null) {
                int lim = Math.min(wz.length, n);
                for (int t = 0; t < lim; t++) {
                    double v = wz[t];
                    if (v != 0.0) {
                        double av = Math.abs(v);
                        if (av > s) s = av;
                        if (t < first) first = t;
                        if (t > last) last = t;
                    }
                }
            }
            if (s <= 0.0) s = 1.0;
            scale[j] = s;
            bPrime[j] = w.bPrime / s;
            p0coef[j] = w.p0coef / s;
            if (!w.eq && (freeP0 == null || w.p0coef == 0.0) && first == last && first >= 0 && first < n && cone[first]) {
                isLocal[j] = true;
                tmpLocTick[j] = first;
                tmpLocAx[j] = wx != null && first < wx.length ? wx[first] / s : 0.0;
                tmpLocAz[j] = wz != null && first < wz.length ? wz[first] / s : 0.0;
                locCount[first]++;
                localTotal++;
            } else {
                tmpCx[j] = wx == null ? null : new double[n];
                tmpCz[j] = wz == null ? null : new double[n];
                if (wx != null) {
                    int lim = Math.min(wx.length, n);
                    double[] cxj = tmpCx[j];
                    for (int t = 0; t < lim; t++) cxj[t] = wx[t] / s;
                }
                if (wz != null) {
                    int lim = Math.min(wz.length, n);
                    double[] czj = tmpCz[j];
                    for (int t = 0; t < lim; t++) czj[t] = wz[t] / s;
                }
                tmpFirst[j] = first;
                tmpLast[j] = last;
            }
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
            bPrime[j] = -ch.rhs / s;
            p0coef[j] = 0.0;
            if (ch.tick >= 0 && ch.tick < n && cone[ch.tick]) {
                isLocal[j] = true;
                tmpLocTick[j] = ch.tick;
                tmpLocAx[j] = -ch.ax / s;
                tmpLocAz[j] = -ch.az / s;
                locCount[ch.tick]++;
                localTotal++;
            } else {
                double[] cxr = new double[n];
                double[] czr = new double[n];
                cxr[ch.tick] = -ch.ax / s;
                czr[ch.tick] = -ch.az / s;
                tmpCx[j] = cxr;
                tmpCz[j] = czr;
                tmpFirst[j] = ch.tick;
                tmpLast[j] = ch.tick;
            }
        }
        this.mL = localTotal;
        this.mG = m - localTotal;
        this.globRow = new int[mG];
        this.gCoefX = new double[mG][];
        this.gCoefZ = new double[mG][];
        this.gFirst = new int[mG];
        this.gLast = new int[mG];
        this.gKind = new byte[mG];
        int[] rowToGlob = new int[m];
        int gi = 0;
        int xCnt = 0;
        int zCnt = 0;
        int xzCnt = 0;
        boolean emptyAny = false;
        for (int j = 0; j < m; j++) {
            if (isLocal[j]) {
                rowToGlob[j] = -1;
                continue;
            }
            rowToGlob[j] = gi;
            globRow[gi] = j;
            gCoefX[gi] = tmpCx[j];
            gCoefZ[gi] = tmpCz[j];
            gFirst[gi] = tmpFirst[j];
            gLast[gi] = tmpLast[j];
            if (tmpLast[j] < tmpFirst[j]) {
                gKind[gi] = 3;
                emptyAny = true;
            } else {
                boolean hasX = tmpCx[j] != null;
                boolean hasZ = tmpCz[j] != null;
                if (hasX && !hasZ) {
                    gKind[gi] = 0;
                    xCnt++;
                } else if (!hasX && hasZ) {
                    gKind[gi] = 1;
                    zCnt++;
                } else if (hasX) {
                    gKind[gi] = 2;
                    xzCnt++;
                } else {
                    gKind[gi] = 3;
                    emptyAny = true;
                }
            }
            gi++;
        }
        this.hasEmptyGlob = emptyAny;
        this.gXRows = new int[xCnt];
        this.gZRows = new int[zCnt];
        this.gXzRows = new int[xzCnt];
        int xi = 0;
        int zi = 0;
        int xzi = 0;
        for (int g = 0; g < mG; g++) {
            byte k = gKind[g];
            if (k == 0) gXRows[xi++] = g;
            else if (k == 1) gZRows[zi++] = g;
            else if (k == 2) gXzRows[xzi++] = g;
        }
        int nBlocks = (n >= 64 && mG >= 12) ? ((n + QR_BLOCK - 1) / QR_BLOCK) : 0;
        SchurBlock[] builtBlocks = null;
        if (nBlocks > 0) {
            java.util.ArrayList<SchurBlock> cand = new java.util.ArrayList<>(nBlocks + 4);
            int[] stats = new int[2];
            boolean bail = false;
            for (int b = 0; b < nBlocks; b++) {
                int b0 = (b * n) / nBlocks;
                int b1 = ((b + 1) * n) / nBlocks;
                buildBlocksRecursive(b0, b1, 0, cand, stats);
                if (b == 1 && stats[0] == 0) {
                    bail = true;
                    break;
                }
            }
            if (!bail && stats[1] > 0 && stats[0] * 4 >= stats[1]) {
                builtBlocks = cand.toArray(new SchurBlock[cand.size()]);
            }
        }
        this.blocks = builtBlocks;
        if (builtBlocks != null) {
            int nb = builtBlocks.length;
            int bd = nb * 2;
            this.blkDim = bd;
            double[][] bc = new double[mG][];
            int[] bf = new int[mG];
            int[] bl = new int[mG];
            Arrays.fill(bf, bd);
            Arrays.fill(bl, -1);
            for (int b = 0; b < nb; b++) {
                SchurBlock sb = builtBlocks[b];
                int k0 = b << 1;
                int k1 = k0 + 1;
                int[] cxr = sb.compX;
                double[] cx0 = sb.cX0;
                double[] cx1 = sb.cX1;
                for (int p = 0; p < cxr.length; p++) {
                    int g = cxr[p];
                    double[] row = bc[g];
                    if (row == null) {
                        row = new double[bd];
                        bc[g] = row;
                    }
                    row[k0] = cx0[p];
                    row[k1] = cx1[p];
                    if (k0 < bf[g]) bf[g] = k0;
                    if (k1 > bl[g]) bl[g] = k1;
                }
                int[] czr = sb.compZ;
                double[] cz0 = sb.cZ0;
                double[] cz1 = sb.cZ1;
                for (int p = 0; p < czr.length; p++) {
                    int g = czr[p];
                    double[] row = bc[g];
                    if (row == null) {
                        row = new double[bd];
                        bc[g] = row;
                    }
                    row[k0] = cz0[p];
                    row[k1] = cz1[p];
                    if (k0 < bf[g]) bf[g] = k0;
                    if (k1 > bl[g]) bl[g] = k1;
                }
            }
            int allC = 0;
            int xcC = 0;
            int zcC = 0;
            for (int g = 0; g < mG; g++) {
                if (bc[g] != null) {
                    allC++;
                    if (gKind[g] == 0) xcC++;
                    else if (gKind[g] == 1) zcC++;
                }
            }
            int[] allArr = new int[allC];
            int[] xArr = new int[xcC];
            int[] zArr = new int[zcC];
            int ai = 0, bxi = 0, bzi = 0;
            for (int g = 0; g < mG; g++) {
                if (bc[g] != null) {
                    allArr[ai++] = g;
                    if (gKind[g] == 0) xArr[bxi++] = g;
                    else if (gKind[g] == 1) zArr[bzi++] = g;
                }
            }
            this.blkC = bc;
            this.blkFirst = bf;
            this.blkLast = bl;
            this.blkAllRows = allArr;
            this.blkXRows = xArr;
            this.blkZRows = zArr;
        } else {
            this.blkDim = 0;
            this.blkC = null;
            this.blkFirst = null;
            this.blkLast = null;
            this.blkAllRows = null;
            this.blkXRows = null;
            this.blkZRows = null;
        }
        this.locStart = new int[n + 1];
        int nLocTicks = 0;
        int cholTotal = 0;
        int maxL = 0;
        this.locCholOff = new int[n];
        for (int t = 0; t < n; t++) {
            locStart[t + 1] = locStart[t] + locCount[t];
            int k = locCount[t];
            if (k > 0) {
                nLocTicks++;
                locCholOff[t] = cholTotal;
                cholTotal += k * k;
                if (k > maxL) maxL = k;
            }
        }
        this.locCholSize = cholTotal;
        this.maxLoc = maxL;
        this.locTicks = new int[nLocTicks];
        int lt = 0;
        for (int t = 0; t < n; t++) if (locCount[t] > 0) locTicks[lt++] = t;
        this.locRow = new int[mL];
        this.locTick = new int[mL];
        this.locAx = new double[mL];
        this.locAz = new double[mL];
        int[] cursor = Arrays.copyOf(locStart, n);
        for (int j = 0; j < m; j++) {
            if (!isLocal[j]) continue;
            int t = tmpLocTick[j];
            int pos = cursor[t]++;
            locRow[pos] = j;
            locTick[pos] = t;
            locAx[pos] = tmpLocAx[j];
            locAz[pos] = tmpLocAz[j];
        }
        this.boxRows = new int[2][];
        this.boxRowsG = new int[2][];
        if (freeP0 != null) {
            for (int a = 0; a < 2; a++) {
                int cnt = 0;
                for (int j = 0; j < m; j++) if (axis[j] == a && p0coef[j] != 0.0) cnt++;
                int[] br = new int[cnt];
                int[] brg = new int[cnt];
                int bi = 0;
                for (int j = 0; j < m; j++) {
                    if (axis[j] == a && p0coef[j] != 0.0) {
                        br[bi] = j;
                        brg[bi] = rowToGlob[j];
                        bi++;
                    }
                }
                boxRows[a] = br;
                boxRowsG[a] = brg;
            }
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

    private void buildBlocksRecursive(int b0, int b1, int depth, java.util.ArrayList<SchurBlock> out, int[] stats) {
        SchurBlock sb = buildSchurBlock(b0, b1);
        int comp = sb.compX.length + sb.compZ.length;
        int raw = sb.rawX.length + sb.rawZ.length;
        if (depth < 2 && b1 - b0 >= 16 && raw >= 12 && comp * 2 < raw) {
            int mid = (b0 + b1) >>> 1;
            buildBlocksRecursive(b0, mid, depth + 1, out, stats);
            buildBlocksRecursive(mid, b1, depth + 1, out, stats);
            return;
        }
        out.add(sb);
        stats[0] += comp;
        stats[1] += comp + raw;
    }

    private SchurBlock buildSchurBlock(int b0, int b1) {
        int len = b1 - b0;
        Object[] xPart = compressAxisBlock(gXRows, gCoefX, b0, b1, len);
        Object[] zPart = compressAxisBlock(gZRows, gCoefZ, b0, b1, len);
        int xzCnt = 0;
        for (int p = 0; p < gXzRows.length; p++) {
            int g = gXzRows[p];
            if (gLast[g] >= b0 && gFirst[g] < b1) xzCnt++;
        }
        int[] xz = new int[xzCnt];
        int xzi = 0;
        for (int p = 0; p < gXzRows.length; p++) {
            int g = gXzRows[p];
            if (gLast[g] >= b0 && gFirst[g] < b1) xz[xzi++] = g;
        }
        return new SchurBlock(b0, b1,
                (double[]) xPart[0], (double[]) xPart[1], (int[]) xPart[2], (double[]) xPart[3], (double[]) xPart[4],
                (int[]) xPart[5],
                (double[]) zPart[0], (double[]) zPart[1], (int[]) zPart[2], (double[]) zPart[3], (double[]) zPart[4],
                (int[]) zPart[5],
                xz);
    }

    private Object[] compressAxisBlock(int[] rows, double[][] coefs, int b0, int b1, int len) {
        int activeCnt = 0;
        int fullCnt = 0;
        for (int p = 0; p < rows.length; p++) {
            int g = rows[p];
            if (gLast[g] < b0 || gFirst[g] >= b1) continue;
            activeCnt++;
            if (gFirst[g] <= b0 && gLast[g] >= b1 - 1) fullCnt++;
        }
        if (activeCnt == 0) {
            return new Object[]{null, null, new int[0], new double[0], new double[0], new int[0]};
        }
        int[] act = new int[activeCnt];
        double[] normSq = new double[activeCnt];
        int ai = 0;
        double bestN = 0.0;
        int bestIdx = -1;
        for (int p = 0; p < rows.length; p++) {
            int g = rows[p];
            if (gLast[g] < b0 || gFirst[g] >= b1) continue;
            double[] r = coefs[g];
            double ns = 0.0;
            for (int t = b0; t < b1; t++) ns += r[t] * r[t];
            if (ns == 0.0) continue;
            act[ai] = g;
            normSq[ai] = ns;
            if (gFirst[g] <= b0 && gLast[g] >= b1 - 1 && ns > bestN) {
                bestN = ns;
                bestIdx = ai;
            }
            ai++;
        }
        activeCnt = ai;
        if (fullCnt < 3 || bestIdx < 0) {
            return new Object[]{null, null, new int[0], new double[0], new double[0], Arrays.copyOf(act, activeCnt)};
        }
        double[] q0 = new double[len];
        double[] r0 = coefs[act[bestIdx]];
        double inv0 = 1.0 / StrictMath.sqrt(bestN);
        for (int k = 0; k < len; k++) q0[k] = r0[b0 + k] * inv0;
        double[] c0All = new double[activeCnt];
        double bestR = 0.0;
        int bestJ = -1;
        for (int i = 0; i < activeCnt; i++) {
            int g = act[i];
            double[] r = coefs[g];
            double d = 0.0;
            for (int k = 0; k < len; k++) d += r[b0 + k] * q0[k];
            c0All[i] = d;
            if (gFirst[g] <= b0 && gLast[g] >= b1 - 1) {
                double rn = 0.0;
                for (int k = 0; k < len; k++) {
                    double e = r[b0 + k] - d * q0[k];
                    rn += e * e;
                }
                if (rn > bestR) {
                    bestR = rn;
                    bestJ = i;
                }
            }
        }
        double[] q1 = null;
        if (bestJ >= 0 && bestR > 1.0e-24 * bestN) {
            q1 = new double[len];
            double[] rj = coefs[act[bestJ]];
            double dj = c0All[bestJ];
            for (int k = 0; k < len; k++) q1[k] = rj[b0 + k] - dj * q0[k];
            double corr = 0.0;
            for (int k = 0; k < len; k++) corr += q1[k] * q0[k];
            double n1 = 0.0;
            for (int k = 0; k < len; k++) {
                q1[k] -= corr * q0[k];
                n1 += q1[k] * q1[k];
            }
            if (n1 > 1.0e-24 * bestN) {
                double inv1 = 1.0 / StrictMath.sqrt(n1);
                for (int k = 0; k < len; k++) q1[k] *= inv1;
            } else {
                q1 = null;
            }
        }
        int[] compTmp = new int[activeCnt];
        double[] c0Tmp = new double[activeCnt];
        double[] c1Tmp = new double[activeCnt];
        int[] rawTmp = new int[activeCnt];
        int cc = 0;
        int rc = 0;
        for (int i = 0; i < activeCnt; i++) {
            int g = act[i];
            double[] r = coefs[g];
            double a0 = c0All[i];
            double a1 = 0.0;
            if (q1 != null) {
                for (int k = 0; k < len; k++) a1 += r[b0 + k] * q1[k];
            }
            double en = 0.0;
            if (q1 != null) {
                for (int k = 0; k < len; k++) {
                    double e = r[b0 + k] - a0 * q0[k] - a1 * q1[k];
                    en += e * e;
                }
            } else {
                for (int k = 0; k < len; k++) {
                    double e = r[b0 + k] - a0 * q0[k];
                    en += e * e;
                }
            }
            if (en <= QR_REL_SQ * normSq[i]) {
                compTmp[cc] = g;
                c0Tmp[cc] = a0;
                c1Tmp[cc] = a1;
                cc++;
            } else {
                rawTmp[rc++] = g;
            }
        }
        if (cc < 3) {
            return new Object[]{null, null, new int[0], new double[0], new double[0], Arrays.copyOf(act, activeCnt)};
        }
        return new Object[]{q0, q1, Arrays.copyOf(compTmp, cc), Arrays.copyOf(c0Tmp, cc),
                Arrays.copyOf(c1Tmp, cc), Arrays.copyOf(rawTmp, rc)};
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
                if (!assembleSchur() || !factor(schur, chol)) broken = FAIL_CHOLESKY;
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
        detK = new double[n];
        ck11 = new double[n];
        ck12 = new double[n];
        ck22 = new double[n];
        schurW1 = new double[n];
        schurW2 = new double[n];
        schurW1b = new double[n];
        schurW2b = new double[n];
        if (blocks != null) {
            int nb = blocks.length;
            blkGxx = new double[3 * nb];
            blkGzz = new double[3 * nb];
            blkGxz = new double[4 * nb];
            blkWx0 = new double[blkDim];
            blkWz0 = new double[blkDim];
            blkWx1 = new double[blkDim];
            blkWz1 = new double[blkDim];
        }
        beta = new double[n];
        vb0 = new double[n];
        vb1 = new double[n];
        vb2 = new double[n];
        nu0 = new double[n];
        nu1 = new double[n];
        nu2 = new double[n];
        schur = new double[mG * mG];
        chol = new double[mG * mG];
        rhsG = new double[mG];
        if (mL > 0) {
            locChol = new double[locCholSize];
            locS = new double[maxLoc * maxLoc];
            locTmp = new double[maxLoc];
            uLoc1 = new double[n];
            uLoc2 = new double[n];
        }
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
        if (hasEmptyGlob) Arrays.fill(res, 0.0);
        double[] tx1 = this.x1;
        double[] tx2 = this.x2;
        for (int p = 0; p < gXRows.length; p++) {
            int g = gXRows[p];
            double[] cxj = gCoefX[g];
            int last = gLast[g];
            double s = 0.0;
            for (int t = gFirst[g]; t <= last; t++) s += cxj[t] * tx1[t];
            res[globRow[g]] = s;
        }
        for (int p = 0; p < gZRows.length; p++) {
            int g = gZRows[p];
            double[] czj = gCoefZ[g];
            int last = gLast[g];
            double s = 0.0;
            for (int t = gFirst[g]; t <= last; t++) s += czj[t] * tx2[t];
            res[globRow[g]] = s;
        }
        for (int p = 0; p < gXzRows.length; p++) {
            int g = gXzRows[p];
            double[] cxj = gCoefX[g];
            double[] czj = gCoefZ[g];
            int last = gLast[g];
            double s = 0.0;
            for (int t = gFirst[g]; t <= last; t++) s += cxj[t] * tx1[t] + czj[t] * tx2[t];
            res[globRow[g]] = s;
        }
        for (int p = 0; p < mL; p++) {
            int t = locTick[p];
            res[locRow[p]] = locAx[p] * tx1[t] + locAz[p] * tx2[t];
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
            detK[t] = (b2 * b2) / dd;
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

    private boolean assembleSchur() {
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
        if (mL > 0) {
            double[] lChol = this.locChol;
            double[] lS = this.locS;
            double[] lTmp = this.locTmp;
            for (int lt = 0; lt < locTicks.length; lt++) {
                int t = locTicks[lt];
                int p0 = locStart[t];
                int p1 = locStart[t + 1];
                int k = p1 - p0;
                int off = locCholOff[t];
                double kt11 = k11[t];
                double kt12 = k12[t];
                double kt22 = k22[t];
                double dk = detK[t];
                if (k == 1) {
                    int j = locRow[p0];
                    double ax = locAx[p0];
                    double az = locAz[p0];
                    double d = slack[j] / lambda[j];
                    double ka1 = kt11 * ax + kt12 * az;
                    double ka2 = kt12 * ax + kt22 * az;
                    double s00 = ax * ka1 + az * ka2 + d;
                    if (!(s00 > 0.0)) return false;
                    lChol[off] = s00;
                    c11[t] = (d * kt11 + dk * az * az) / s00;
                    c12[t] = (d * kt12 - dk * ax * az) / s00;
                    c22[t] = (d * kt22 + dk * ax * ax) / s00;
                } else {
                    double wMax = 0.0;
                    for (int r = 0; r < k; r++) {
                        int pr = p0 + r;
                        int jr = locRow[pr];
                        double axr = locAx[pr];
                        double azr = locAz[pr];
                        double kr1 = kt11 * axr + kt12 * azr;
                        double kr2 = kt12 * axr + kt22 * azr;
                        int rOff = r * k;
                        for (int c = 0; c < r; c++) {
                            int pc = p0 + c;
                            lS[rOff + c] = kr1 * locAx[pc] + kr2 * locAz[pc];
                        }
                        double dr = slack[jr] / lambda[jr];
                        lS[rOff + r] = kr1 * axr + kr2 * azr + dr;
                        double wr = lambda[jr] / slack[jr];
                        if (wr > wMax) wMax = wr;
                    }
                    if (!factorSmall(lS, lChol, off, k)) return false;
                    if (mG > 0) {
                        double scaleW = wMax > 1.0e100 ? (1.0 / wMax) : 1.0;
                        double m11 = 0.0;
                        double m12 = 0.0;
                        double m22 = 0.0;
                        for (int r = 0; r < k; r++) {
                            int pr = p0 + r;
                            int jr = locRow[pr];
                            double wr = (lambda[jr] / slack[jr]) * scaleW;
                            lTmp[r] = wr;
                            double axr = locAx[pr];
                            double azr = locAz[pr];
                            m11 += wr * axr * axr;
                            m12 += wr * axr * azr;
                            m22 += wr * azr * azr;
                        }
                        double detM = 0.0;
                        if (k <= 8) {
                            for (int r = 0; r < k; r++) {
                                int pr = p0 + r;
                                double wr = lTmp[r];
                                double axr = locAx[pr];
                                double azr = locAz[pr];
                                for (int c = r + 1; c < k; c++) {
                                    int pc = p0 + c;
                                    double cross = axr * locAz[pc] - azr * locAx[pc];
                                    detM += wr * lTmp[c] * cross * cross;
                                }
                            }
                        } else {
                            detM = Math.max(0.0, m11 * m22 - m12 * m12);
                        }
                        double tr = kt11 * m11 + 2.0 * kt12 * m12 + kt22 * m22;
                        if (detM == 0.0) {
                            double delta = scaleW + tr;
                            c11[t] = (scaleW * kt11 + dk * m22) / delta;
                            c12[t] = (scaleW * kt12 - dk * m12) / delta;
                            c22[t] = (scaleW * kt22 + dk * m11) / delta;
                        } else {
                            double sw2 = scaleW * scaleW;
                            double delta = sw2 + scaleW * tr + dk * detM;
                            c11[t] = (sw2 * kt11 + scaleW * dk * m22) / delta;
                            c12[t] = (sw2 * kt12 - scaleW * dk * m12) / delta;
                            c22[t] = (sw2 * kt22 + scaleW * dk * m11) / delta;
                        }
                        if (!Double.isFinite(c11[t]) || !Double.isFinite(c12[t]) || !Double.isFinite(c22[t])) {
                            return false;
                        }
                    }
                }
            }
        }
        int stride = this.mG;
        if (stride == 0) return true;
        double[] sFlat = this.schur;
        if (blocks != null) {
            assembleSchurBlocked(sFlat, stride, c11, c12, c22);
        } else {
            assembleSchurDirect(sFlat, stride, c11, c12, c22);
        }
        for (int g = 0; g < stride; g++) {
            int j = globRow[g];
            if (!eq[j]) sFlat[g * stride + g] += slack[j] / lambda[j];
        }
        for (int a = 0; a < 2; a++) {
            if (!boxOn[a]) continue;
            double d = wMinus[a] * piPlus[a] + wPlus[a] * piMinus[a];
            double kap = piPlus[a] * piMinus[a] / d;
            kappa[a] = kap;
            int[] br = boxRows[a];
            int[] brg = boxRowsG[a];
            for (int bi = 0; bi < br.length; bi++) {
                int g = brg[bi];
                double kj = kap * p0coef[br[bi]];
                int rowOff = g * stride;
                for (int bk = 0; bk <= bi; bk++) {
                    sFlat[rowOff + brg[bk]] += kj * p0coef[br[bk]];
                }
            }
        }
        return true;
    }

    private void assembleSchurBlocked(double[] sFlat, int stride, double[] c11, double[] c12, double[] c22) {
        for (int i = 0; i < stride; i++) {
            int iOff = i * stride;
            for (int j = 0; j <= i; j++) sFlat[iOff + j] = 0.0;
        }
        SchurBlock[] blks = this.blocks;
        int nb = blks.length;
        double[] gxx = this.blkGxx;
        double[] gzz = this.blkGzz;
        double[] gxz = this.blkGxz;
        for (int bi = 0; bi < nb; bi++) {
            SchurBlock sb = blks[bi];
            int b0 = sb.b0;
            int len = sb.b1 - b0;
            int o3 = bi * 3;
            int o4 = bi << 2;
            double[] qx0 = sb.qX0;
            double[] qx1 = sb.qX1;
            double[] qz0 = sb.qZ0;
            double[] qz1 = sb.qZ1;
            if (qx0 != null) {
                double g00 = 0.0, g01 = 0.0, g11 = 0.0;
                if (qx1 == null) {
                    for (int k = 0; k < len; k++) g00 += c11[b0 + k] * qx0[k] * qx0[k];
                } else {
                    for (int k = 0; k < len; k++) {
                        double kt = c11[b0 + k];
                        double u0 = qx0[k];
                        double u1 = qx1[k];
                        double ku0 = kt * u0;
                        g00 += ku0 * u0;
                        g01 += ku0 * u1;
                        g11 += kt * u1 * u1;
                    }
                }
                gxx[o3] = g00;
                gxx[o3 + 1] = g01;
                gxx[o3 + 2] = g11;
            } else {
                gxx[o3] = 0.0;
                gxx[o3 + 1] = 0.0;
                gxx[o3 + 2] = 0.0;
            }
            if (qz0 != null) {
                double g00 = 0.0, g01 = 0.0, g11 = 0.0;
                if (qz1 == null) {
                    for (int k = 0; k < len; k++) g00 += c22[b0 + k] * qz0[k] * qz0[k];
                } else {
                    for (int k = 0; k < len; k++) {
                        double kt = c22[b0 + k];
                        double u0 = qz0[k];
                        double u1 = qz1[k];
                        double ku0 = kt * u0;
                        g00 += ku0 * u0;
                        g01 += ku0 * u1;
                        g11 += kt * u1 * u1;
                    }
                }
                gzz[o3] = g00;
                gzz[o3 + 1] = g01;
                gzz[o3 + 2] = g11;
            } else {
                gzz[o3] = 0.0;
                gzz[o3 + 1] = 0.0;
                gzz[o3 + 2] = 0.0;
            }
            if (qx0 != null && qz0 != null) {
                double x00 = 0.0, x01 = 0.0, x10 = 0.0, x11 = 0.0;
                if (qx1 != null && qz1 != null) {
                    for (int k = 0; k < len; k++) {
                        double kt = c12[b0 + k];
                        double ux0 = kt * qx0[k];
                        double ux1 = kt * qx1[k];
                        double uz0 = qz0[k];
                        double uz1 = qz1[k];
                        x00 += ux0 * uz0;
                        x01 += ux0 * uz1;
                        x10 += ux1 * uz0;
                        x11 += ux1 * uz1;
                    }
                } else {
                    for (int k = 0; k < len; k++) {
                        double kt = c12[b0 + k];
                        double ux0 = qx0[k];
                        double uz0 = qz0[k];
                        x00 += kt * ux0 * uz0;
                        if (qz1 != null) x01 += kt * ux0 * qz1[k];
                        if (qx1 != null) {
                            double ux1 = qx1[k];
                            x10 += kt * ux1 * uz0;
                            if (qz1 != null) x11 += kt * ux1 * qz1[k];
                        }
                    }
                }
                gxz[o4] = x00;
                gxz[o4 + 1] = x01;
                gxz[o4 + 2] = x10;
                gxz[o4 + 3] = x11;
            } else {
                gxz[o4] = 0.0;
                gxz[o4 + 1] = 0.0;
                gxz[o4 + 2] = 0.0;
                gxz[o4 + 3] = 0.0;
            }
        }
        int[] all = this.blkAllRows;
        int[] bxr = this.blkXRows;
        int[] bzr = this.blkZRows;
        int[] bf = this.blkFirst;
        int[] bl = this.blkLast;
        double[] wx0 = this.blkWx0;
        double[] wz0 = this.blkWz0;
        double[] wx1 = this.blkWx1;
        double[] wz1 = this.blkWz1;
        int r = 0;
        int allLen = all.length;
        for (; r + 1 < allLen; r += 2) {
            int i0 = all[r];
            int i1 = all[r + 1];
            int lo = bf[i0] < bf[i1] ? bf[i0] : bf[i1];
            int hi = bl[i0] > bl[i1] ? bl[i0] : bl[i1];
            fillBlkW(i0, lo, hi, gxx, gzz, gxz, wx0, wz0);
            fillBlkW(i1, lo, hi, gxx, gzz, gxz, wx1, wz1);
            int i0Off = i0 * stride;
            int i1Off = i1 * stride;
            assembleBlkPairCols(sFlat, i0Off, i1Off, i0, i1, lo, hi, wx0, wx1, bxr);
            assembleBlkPairCols(sFlat, i0Off, i1Off, i0, i1, lo, hi, wz0, wz1, bzr);
        }
        if (r < allLen) {
            int i0 = all[r];
            int lo = bf[i0];
            int hi = bl[i0];
            fillBlkW(i0, lo, hi, gxx, gzz, gxz, wx0, wz0);
            int i0Off = i0 * stride;
            assembleBlkRowCols(sFlat, i0Off, i0, lo, hi, wx0, bxr);
            assembleBlkRowCols(sFlat, i0Off, i0, lo, hi, wz0, bzr);
        }
        double[] w1 = this.schurW1;
        double[] w2 = this.schurW2;
        for (int bi = 0; bi < nb; bi++) {
            SchurBlock sb = blks[bi];
            int b0 = sb.b0;
            int[] compX = sb.compX;
            int[] rawX = sb.rawX;
            int[] compZ = sb.compZ;
            int[] rawZ = sb.rawZ;
            int[] xz = sb.xz;
            int lenCX = compX.length;
            int lenCZ = compZ.length;
            int lenRX = rawX.length;
            int lenRZ = rawZ.length;
            for (int p = 0; p < lenRX; p++) {
                int ig = rawX[p];
                double[] ri = gCoefX[ig];
                int t0 = b0 > gFirst[ig] ? b0 : gFirst[ig];
                int t1 = sb.b1 - 1 < gLast[ig] ? sb.b1 - 1 : gLast[ig];
                if (t0 > t1) continue;
                boolean needZ = lenCZ > 0 || lenRZ > 0;
                if (needZ) {
                    for (int t = t0; t <= t1; t++) {
                        double rv = ri[t];
                        w1[t] = c11[t] * rv;
                        w2[t] = c12[t] * rv;
                    }
                } else {
                    for (int t = t0; t <= t1; t++) w1[t] = c11[t] * ri[t];
                }
                int iOff = ig * stride;
                if (lenCX > 0) {
                    double[] q0 = sb.qX0;
                    double[] q1 = sb.qX1;
                    double v0 = 0.0, v1 = 0.0;
                    if (q1 == null) {
                        for (int t = t0; t <= t1; t++) v0 += w1[t] * q0[t - b0];
                        double[] cx0 = sb.cX0;
                        int q = 0;
                        for (; q < lenCX && compX[q] <= ig; q++) sFlat[iOff + compX[q]] += v0 * cx0[q];
                        for (; q < lenCX; q++) sFlat[compX[q] * stride + ig] += v0 * cx0[q];
                    } else {
                        for (int t = t0; t <= t1; t++) {
                            double wr = w1[t];
                            int k = t - b0;
                            v0 += wr * q0[k];
                            v1 += wr * q1[k];
                        }
                        double[] cx0 = sb.cX0;
                        double[] cx1 = sb.cX1;
                        int q = 0;
                        for (; q < lenCX && compX[q] <= ig; q++) sFlat[iOff + compX[q]] += v0 * cx0[q] + v1 * cx1[q];
                        for (; q < lenCX; q++) sFlat[compX[q] * stride + ig] += v0 * cx0[q] + v1 * cx1[q];
                    }
                }
                if (lenCZ > 0) {
                    double[] q0 = sb.qZ0;
                    double[] q1 = sb.qZ1;
                    double v0 = 0.0, v1 = 0.0;
                    if (q1 == null) {
                        for (int t = t0; t <= t1; t++) v0 += w2[t] * q0[t - b0];
                        double[] cz0 = sb.cZ0;
                        int q = 0;
                        for (; q < lenCZ && compZ[q] <= ig; q++) sFlat[iOff + compZ[q]] += v0 * cz0[q];
                        for (; q < lenCZ; q++) sFlat[compZ[q] * stride + ig] += v0 * cz0[q];
                    } else {
                        for (int t = t0; t <= t1; t++) {
                            double wr = w2[t];
                            int k = t - b0;
                            v0 += wr * q0[k];
                            v1 += wr * q1[k];
                        }
                        double[] cz0 = sb.cZ0;
                        double[] cz1 = sb.cZ1;
                        int q = 0;
                        for (; q < lenCZ && compZ[q] <= ig; q++) sFlat[iOff + compZ[q]] += v0 * cz0[q] + v1 * cz1[q];
                        for (; q < lenCZ; q++) sFlat[compZ[q] * stride + ig] += v0 * cz0[q] + v1 * cz1[q];
                    }
                }
                for (int q = 0; q <= p; q++) {
                    int jg = rawX[q];
                    int s0 = t0 > gFirst[jg] ? t0 : gFirst[jg];
                    int s1 = t1 < gLast[jg] ? t1 : gLast[jg];
                    if (s0 > s1) continue;
                    double[] rj = gCoefX[jg];
                    double sum = 0.0;
                    for (int t = s0; t <= s1; t++) sum += w1[t] * rj[t];
                    sFlat[iOff + jg] += sum;
                }
                for (int q = 0; q < lenRZ; q++) {
                    int jg = rawZ[q];
                    int s0 = t0 > gFirst[jg] ? t0 : gFirst[jg];
                    int s1 = t1 < gLast[jg] ? t1 : gLast[jg];
                    if (s0 > s1) continue;
                    double[] rj = gCoefZ[jg];
                    double sum = 0.0;
                    for (int t = s0; t <= s1; t++) sum += w2[t] * rj[t];
                    if (ig >= jg) sFlat[iOff + jg] += sum;
                    else sFlat[jg * stride + ig] += sum;
                }
            }
            for (int p = 0; p < lenRZ; p++) {
                int ig = rawZ[p];
                double[] ri = gCoefZ[ig];
                int t0 = b0 > gFirst[ig] ? b0 : gFirst[ig];
                int t1 = sb.b1 - 1 < gLast[ig] ? sb.b1 - 1 : gLast[ig];
                if (t0 > t1) continue;
                if (lenCX > 0) {
                    for (int t = t0; t <= t1; t++) {
                        double rv = ri[t];
                        w1[t] = c12[t] * rv;
                        w2[t] = c22[t] * rv;
                    }
                } else {
                    for (int t = t0; t <= t1; t++) w2[t] = c22[t] * ri[t];
                }
                int iOff = ig * stride;
                if (lenCX > 0) {
                    double[] q0 = sb.qX0;
                    double[] q1 = sb.qX1;
                    double v0 = 0.0, v1 = 0.0;
                    if (q1 == null) {
                        for (int t = t0; t <= t1; t++) v0 += w1[t] * q0[t - b0];
                        double[] cx0 = sb.cX0;
                        int q = 0;
                        for (; q < lenCX && compX[q] <= ig; q++) sFlat[iOff + compX[q]] += v0 * cx0[q];
                        for (; q < lenCX; q++) sFlat[compX[q] * stride + ig] += v0 * cx0[q];
                    } else {
                        for (int t = t0; t <= t1; t++) {
                            double wr = w1[t];
                            int k = t - b0;
                            v0 += wr * q0[k];
                            v1 += wr * q1[k];
                        }
                        double[] cx0 = sb.cX0;
                        double[] cx1 = sb.cX1;
                        int q = 0;
                        for (; q < lenCX && compX[q] <= ig; q++) sFlat[iOff + compX[q]] += v0 * cx0[q] + v1 * cx1[q];
                        for (; q < lenCX; q++) sFlat[compX[q] * stride + ig] += v0 * cx0[q] + v1 * cx1[q];
                    }
                }
                if (lenCZ > 0) {
                    double[] q0 = sb.qZ0;
                    double[] q1 = sb.qZ1;
                    double v0 = 0.0, v1 = 0.0;
                    if (q1 == null) {
                        for (int t = t0; t <= t1; t++) v0 += w2[t] * q0[t - b0];
                        double[] cz0 = sb.cZ0;
                        int q = 0;
                        for (; q < lenCZ && compZ[q] <= ig; q++) sFlat[iOff + compZ[q]] += v0 * cz0[q];
                        for (; q < lenCZ; q++) sFlat[compZ[q] * stride + ig] += v0 * cz0[q];
                    } else {
                        for (int t = t0; t <= t1; t++) {
                            double wr = w2[t];
                            int k = t - b0;
                            v0 += wr * q0[k];
                            v1 += wr * q1[k];
                        }
                        double[] cz0 = sb.cZ0;
                        double[] cz1 = sb.cZ1;
                        int q = 0;
                        for (; q < lenCZ && compZ[q] <= ig; q++) sFlat[iOff + compZ[q]] += v0 * cz0[q] + v1 * cz1[q];
                        for (; q < lenCZ; q++) sFlat[compZ[q] * stride + ig] += v0 * cz0[q] + v1 * cz1[q];
                    }
                }
                for (int q = 0; q <= p; q++) {
                    int jg = rawZ[q];
                    int s0 = t0 > gFirst[jg] ? t0 : gFirst[jg];
                    int s1 = t1 < gLast[jg] ? t1 : gLast[jg];
                    if (s0 > s1) continue;
                    double[] rj = gCoefZ[jg];
                    double sum = 0.0;
                    for (int t = s0; t <= s1; t++) sum += w2[t] * rj[t];
                    sFlat[iOff + jg] += sum;
                }
            }
            if (xz.length > 0) {
                for (int p = 0; p < xz.length; p++) {
                    int ig = xz[p];
                    int t0 = b0 > gFirst[ig] ? b0 : gFirst[ig];
                    int t1 = sb.b1 - 1 < gLast[ig] ? sb.b1 - 1 : gLast[ig];
                    if (t0 > t1) continue;
                    double[] cxi = gCoefX[ig];
                    double[] czi = gCoefZ[ig];
                    for (int t = t0; t <= t1; t++) {
                        double vx = cxi[t];
                        double vz = czi[t];
                        w1[t] = c11[t] * vx + c12[t] * vz;
                        w2[t] = c12[t] * vx + c22[t] * vz;
                    }
                    for (int q = 0; q < lenCX; q++) {
                        int jg = compX[q];
                        double[] cxj = gCoefX[jg];
                        double sum = 0.0;
                        for (int t = t0; t <= t1; t++) sum += w1[t] * cxj[t];
                        if (ig >= jg) sFlat[ig * stride + jg] += sum;
                        else sFlat[jg * stride + ig] += sum;
                    }
                    for (int q = 0; q < lenRX; q++) {
                        int jg = rawX[q];
                        int s0 = t0 > gFirst[jg] ? t0 : gFirst[jg];
                        int s1 = t1 < gLast[jg] ? t1 : gLast[jg];
                        if (s0 > s1) continue;
                        double[] cxj = gCoefX[jg];
                        double sum = 0.0;
                        for (int t = s0; t <= s1; t++) sum += w1[t] * cxj[t];
                        if (ig >= jg) sFlat[ig * stride + jg] += sum;
                        else sFlat[jg * stride + ig] += sum;
                    }
                    for (int q = 0; q < lenCZ; q++) {
                        int jg = compZ[q];
                        double[] czj = gCoefZ[jg];
                        double sum = 0.0;
                        for (int t = t0; t <= t1; t++) sum += w2[t] * czj[t];
                        if (ig >= jg) sFlat[ig * stride + jg] += sum;
                        else sFlat[jg * stride + ig] += sum;
                    }
                    for (int q = 0; q < lenRZ; q++) {
                        int jg = rawZ[q];
                        int s0 = t0 > gFirst[jg] ? t0 : gFirst[jg];
                        int s1 = t1 < gLast[jg] ? t1 : gLast[jg];
                        if (s0 > s1) continue;
                        double[] czj = gCoefZ[jg];
                        double sum = 0.0;
                        for (int t = s0; t <= s1; t++) sum += w2[t] * czj[t];
                        if (ig >= jg) sFlat[ig * stride + jg] += sum;
                        else sFlat[jg * stride + ig] += sum;
                    }
                    for (int q = 0; q <= p; q++) {
                        int jg = xz[q];
                        int s0 = t0 > gFirst[jg] ? t0 : gFirst[jg];
                        int s1 = t1 < gLast[jg] ? t1 : gLast[jg];
                        if (s0 > s1) continue;
                        double[] cxj = gCoefX[jg];
                        double[] czj = gCoefZ[jg];
                        double sum = 0.0;
                        for (int t = s0; t <= s1; t++) sum += w1[t] * cxj[t] + w2[t] * czj[t];
                        sFlat[ig * stride + jg] += sum;
                    }
                }
            }
        }
    }

    private void fillBlkW(int g, int lo, int hi, double[] gxx, double[] gzz, double[] gxz,
                          double[] wx, double[] wz) {
        int f = blkFirst[g];
        int l = blkLast[g];
        for (int k = lo; k < f; k++) {
            wx[k] = 0.0;
            wz[k] = 0.0;
        }
        double[] c = blkC[g];
        if (gKind[g] == 0) {
            for (int k = f; k <= l; k += 2) {
                int b = k >>> 1;
                int o3 = b * 3;
                int o4 = b << 2;
                double a0 = c[k];
                double a1 = c[k + 1];
                wx[k] = gxx[o3] * a0 + gxx[o3 + 1] * a1;
                wx[k + 1] = gxx[o3 + 1] * a0 + gxx[o3 + 2] * a1;
                wz[k] = gxz[o4] * a0 + gxz[o4 + 2] * a1;
                wz[k + 1] = gxz[o4 + 1] * a0 + gxz[o4 + 3] * a1;
            }
        } else {
            for (int k = f; k <= l; k += 2) {
                int b = k >>> 1;
                int o3 = b * 3;
                int o4 = b << 2;
                double a0 = c[k];
                double a1 = c[k + 1];
                wx[k] = gxz[o4] * a0 + gxz[o4 + 1] * a1;
                wx[k + 1] = gxz[o4 + 2] * a0 + gxz[o4 + 3] * a1;
                wz[k] = gzz[o3] * a0 + gzz[o3 + 1] * a1;
                wz[k + 1] = gzz[o3 + 1] * a0 + gzz[o3 + 2] * a1;
            }
        }
        for (int k = l + 1; k <= hi; k++) {
            wx[k] = 0.0;
            wz[k] = 0.0;
        }
    }

    private void assembleBlkPairCols(double[] sFlat, int i0Off, int i1Off, int i0, int i1, int lo, int hi,
                                     double[] wa, double[] wb, int[] cols) {
        double[][] bc = this.blkC;
        int[] bf = this.blkFirst;
        int[] bl = this.blkLast;
        int colLen = cols.length;
        int p = 0;
        for (; p + 3 < colLen; p += 4) {
            int j3 = cols[p + 3];
            if (j3 > i0) break;
            int j0 = cols[p];
            int j1 = cols[p + 1];
            int j2 = cols[p + 2];
            int f0 = bf[j0], l0 = bl[j0];
            int f1 = bf[j1], l1 = bl[j1];
            int f2 = bf[j2], l2 = bl[j2];
            int f3 = bf[j3], l3 = bl[j3];
            int minF = f0 < f1 ? f0 : f1;
            if (f2 < minF) minF = f2;
            if (f3 < minF) minF = f3;
            int maxL = l0 > l1 ? l0 : l1;
            if (l2 > maxL) maxL = l2;
            if (l3 > maxL) maxL = l3;
            int t0 = lo > minF ? lo : minF;
            int t1 = hi < maxL ? hi : maxL;
            if (t0 > t1) continue;
            double[] c0 = bc[j0];
            double[] c1 = bc[j1];
            double[] c2 = bc[j2];
            double[] c3 = bc[j3];
            double s00 = 0.0, s01 = 0.0, s02 = 0.0, s03 = 0.0;
            double s10 = 0.0, s11 = 0.0, s12 = 0.0, s13 = 0.0;
            for (int k = t0; k <= t1; k++) {
                double a0 = wa[k];
                double a1 = wb[k];
                double b0 = c0[k];
                double b1 = c1[k];
                double b2 = c2[k];
                double b3 = c3[k];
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
        }
        for (; p < colLen; p++) {
            int j = cols[p];
            if (j > i0) {
                if (j == i1) {
                    int t0 = bf[i1];
                    int t1 = bl[i1];
                    double[] cj = bc[i1];
                    double s1 = 0.0;
                    for (int k = t0; k <= t1; k++) s1 += wb[k] * cj[k];
                    sFlat[i1Off + i1] = s1;
                }
                break;
            }
            int t0 = lo > bf[j] ? lo : bf[j];
            int t1 = hi < bl[j] ? hi : bl[j];
            if (t0 > t1) continue;
            double[] cj = bc[j];
            double s0 = 0.0, s1 = 0.0;
            for (int k = t0; k <= t1; k++) {
                double bt = cj[k];
                s0 += wa[k] * bt;
                s1 += wb[k] * bt;
            }
            sFlat[i0Off + j] = s0;
            sFlat[i1Off + j] = s1;
        }
    }

    private void assembleBlkRowCols(double[] sFlat, int iOff, int i, int lo, int hi, double[] wa, int[] cols) {
        double[][] bc = this.blkC;
        int[] bf = this.blkFirst;
        int[] bl = this.blkLast;
        int colLen = cols.length;
        for (int p = 0; p < colLen; p++) {
            int j = cols[p];
            if (j > i) break;
            int t0 = lo > bf[j] ? lo : bf[j];
            int t1 = hi < bl[j] ? hi : bl[j];
            if (t0 > t1) continue;
            double[] cj = bc[j];
            double s = 0.0;
            for (int k = t0; k <= t1; k++) s += wa[k] * cj[k];
            sFlat[iOff + j] = s;
        }
    }

    private void assembleSchurDirect(double[] sFlat, int stride, double[] c11, double[] c12, double[] c22) {
        double[] w1 = this.schurW1;
        double[] w2 = this.schurW2;
        double[] w1b = this.schurW1b;
        double[] w2b = this.schurW2b;
        int[] xr = this.gXRows;
        int[] zr = this.gZRows;
        int[] xzr = this.gXzRows;
        int i = 0;
        while (i < stride) {
            if (i + 1 < stride && gKind[i] != 3 && gKind[i + 1] != 3
                    && gFirst[i] == gFirst[i + 1]
                    && Math.abs(gLast[i] - gLast[i + 1]) <= 64) {
                int i0 = i;
                int i1 = i + 1;
                int fi = gFirst[i0];
                int li0 = gLast[i0];
                int li1 = gLast[i1];
                int maxL = li0 > li1 ? li0 : li1;
                fillRowW(i0, fi, li0, maxL, c11, c12, c22, w1, w2);
                fillRowW(i1, fi, li1, maxL, c11, c12, c22, w1b, w2b);
                int i0Off = i0 * stride;
                int i1Off = i1 * stride;
                assemblePairCols(sFlat, i0Off, i1Off, i0, i1, fi, maxL, w1, w1b, gCoefX, xr);
                assemblePairCols(sFlat, i0Off, i1Off, i0, i1, fi, maxL, w2, w2b, gCoefZ, zr);
                if (xzr.length > 0) {
                    assembleRowXz(sFlat, i0Off, i0, fi, li0, w1, w2, xzr);
                    assembleRowXz(sFlat, i1Off, i1, fi, li1, w1b, w2b, xzr);
                }
                if (hasEmptyGlob) {
                    for (int j = 0; j < i0; j++) {
                        if (gKind[j] == 3) {
                            sFlat[i0Off + j] = 0.0;
                            sFlat[i1Off + j] = 0.0;
                        }
                    }
                }
                i += 2;
                continue;
            }
            int iOff = i * stride;
            byte rk = gKind[i];
            if (rk == 3) {
                for (int j = 0; j <= i; j++) sFlat[iOff + j] = 0.0;
                i++;
                continue;
            }
            int fi = gFirst[i];
            int li = gLast[i];
            fillRowW(i, fi, li, li, c11, c12, c22, w1, w2);
            assembleRowCols(sFlat, iOff, i, fi, li, w1, gCoefX, xr);
            assembleRowCols(sFlat, iOff, i, fi, li, w2, gCoefZ, zr);
            if (xzr.length > 0) assembleRowXz(sFlat, iOff, i, fi, li, w1, w2, xzr);
            if (hasEmptyGlob) {
                for (int j = 0; j < i; j++) if (gKind[j] == 3) sFlat[iOff + j] = 0.0;
            }
            i++;
        }
    }

    private void fillRowW(int row, int fi, int li, int padEnd, double[] c11, double[] c12, double[] c22,
                          double[] w1, double[] w2) {
        byte rk = gKind[row];
        if (rk == 0) {
            double[] cx = gCoefX[row];
            for (int t = fi; t <= li; t++) {
                double v = cx[t];
                w1[t] = c11[t] * v;
                w2[t] = c12[t] * v;
            }
        } else if (rk == 1) {
            double[] cz = gCoefZ[row];
            for (int t = fi; t <= li; t++) {
                double v = cz[t];
                w1[t] = c12[t] * v;
                w2[t] = c22[t] * v;
            }
        } else {
            double[] cx = gCoefX[row];
            double[] cz = gCoefZ[row];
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
            int t0 = fi > gFirst[j] ? fi : gFirst[j];
            int t1 = li < gLast[j] ? li : gLast[j];
            double s = 0.0;
            if (t0 <= t1) {
                double[] cxj = gCoefX[j];
                double[] czj = gCoefZ[j];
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
            int f0 = gFirst[j0], l0 = gLast[j0];
            int f1 = gFirst[j1], l1 = gLast[j1];
            int f2 = gFirst[j2], l2 = gLast[j2];
            int f3 = gFirst[j3], l3 = gLast[j3];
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
                    int sStart = fi > gFirst[j] ? fi : gFirst[j];
                    int sEnd = maxLi < gLast[j] ? maxLi : gLast[j];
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
            int t0 = fi > gFirst[j] ? fi : gFirst[j];
            int t1 = maxLi < gLast[j] ? maxLi : gLast[j];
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
            int f0 = gFirst[j0], l0 = gLast[j0];
            int f1 = gFirst[j1], l1 = gLast[j1];
            int f2 = gFirst[j2], l2 = gLast[j2];
            int f3 = gFirst[j3], l3 = gLast[j3];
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
                    int sStart = fi > gFirst[j] ? fi : gFirst[j];
                    int sEnd = li < gLast[j] ? li : gLast[j];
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
            int t0 = fi > gFirst[j] ? fi : gFirst[j];
            int t1 = li < gLast[j] ? li : gLast[j];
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
        for (int p = 0; p < gXRows.length; p++) {
            int g = gXRows[p];
            int j = globRow[g];
            double r = rhs[j];
            double[] cxj = gCoefX[g];
            int last = gLast[g];
            for (int t = gFirst[g]; t <= last; t++) r -= cxj[t] * qh1[t];
            rhs[j] = r;
        }
        for (int p = 0; p < gZRows.length; p++) {
            int g = gZRows[p];
            int j = globRow[g];
            double r = rhs[j];
            double[] czj = gCoefZ[g];
            int last = gLast[g];
            for (int t = gFirst[g]; t <= last; t++) r -= czj[t] * qh2[t];
            rhs[j] = r;
        }
        for (int p = 0; p < gXzRows.length; p++) {
            int g = gXzRows[p];
            int j = globRow[g];
            double r = rhs[j];
            double[] cxj = gCoefX[g];
            double[] czj = gCoefZ[g];
            int last = gLast[g];
            for (int t = gFirst[g]; t <= last; t++) r -= cxj[t] * qh1[t] + czj[t] * qh2[t];
            rhs[j] = r;
        }
        for (int p = 0; p < mL; p++) {
            int t = locTick[p];
            rhs[locRow[p]] -= locAx[p] * qh1[t] + locAz[p] * qh2[t];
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
        if (mL == 0) {
            System.arraycopy(rhs, 0, d.lambda, 0, m);
            solveFlat(chol, d.lambda, mG);
        } else if (mG > 0) {
            double[] u1 = this.uLoc1;
            double[] u2 = this.uLoc2;
            double[] lChol = this.locChol;
            double[] lTmp = this.locTmp;
            Arrays.fill(u1, 0.0);
            Arrays.fill(u2, 0.0);
            for (int lt = 0; lt < locTicks.length; lt++) {
                int t = locTicks[lt];
                int p0 = locStart[t];
                int p1 = locStart[t + 1];
                int k = p1 - p0;
                int off = locCholOff[t];
                if (k == 1) {
                    double z = rhs[locRow[p0]] / lChol[off];
                    double f1 = locAx[p0] * z;
                    double f2 = locAz[p0] * z;
                    u1[t] = k11[t] * f1 + k12[t] * f2;
                    u2[t] = k12[t] * f1 + k22[t] * f2;
                } else {
                    for (int q = 0; q < k; q++) lTmp[q] = rhs[locRow[p0 + q]];
                    solveSmall(lChol, off, lTmp, k);
                    double f1 = 0.0;
                    double f2 = 0.0;
                    for (int q = 0; q < k; q++) {
                        int p = p0 + q;
                        double zq = lTmp[q];
                        f1 += locAx[p] * zq;
                        f2 += locAz[p] * zq;
                    }
                    u1[t] = k11[t] * f1 + k12[t] * f2;
                    u2[t] = k12[t] * f1 + k22[t] * f2;
                }
            }
            double[] rg = this.rhsG;
            for (int g = 0; g < mG; g++) rg[g] = rhs[globRow[g]];
            for (int p = 0; p < gXRows.length; p++) {
                int g = gXRows[p];
                double r = rg[g];
                double[] cxj = gCoefX[g];
                int last = gLast[g];
                for (int t = gFirst[g]; t <= last; t++) r -= cxj[t] * u1[t];
                rg[g] = r;
            }
            for (int p = 0; p < gZRows.length; p++) {
                int g = gZRows[p];
                double r = rg[g];
                double[] czj = gCoefZ[g];
                int last = gLast[g];
                for (int t = gFirst[g]; t <= last; t++) r -= czj[t] * u2[t];
                rg[g] = r;
            }
            for (int p = 0; p < gXzRows.length; p++) {
                int g = gXzRows[p];
                double r = rg[g];
                double[] cxj = gCoefX[g];
                double[] czj = gCoefZ[g];
                int last = gLast[g];
                for (int t = gFirst[g]; t <= last; t++) r -= cxj[t] * u1[t] + czj[t] * u2[t];
                rg[g] = r;
            }
            solveFlat(chol, rg, mG);
            for (int g = 0; g < mG; g++) d.lambda[globRow[g]] = rg[g];
        }
        double[] dgx = d.gx;
        double[] dgz = d.gz;
        Arrays.fill(dgx, 0.0);
        Arrays.fill(dgz, 0.0);
        if (gXzRows.length == 0) {
            for (int p = 0; p < gXRows.length; p++) {
                int g = gXRows[p];
                double dlj = d.lambda[globRow[g]];
                if (dlj == 0.0) continue;
                double[] cxj = gCoefX[g];
                int last = gLast[g];
                for (int t = gFirst[g]; t <= last; t++) dgx[t] -= cxj[t] * dlj;
            }
            for (int p = 0; p < gZRows.length; p++) {
                int g = gZRows[p];
                double dlj = d.lambda[globRow[g]];
                if (dlj == 0.0) continue;
                double[] czj = gCoefZ[g];
                int last = gLast[g];
                for (int t = gFirst[g]; t <= last; t++) dgz[t] -= czj[t] * dlj;
            }
        } else {
            for (int g = 0; g < mG; g++) {
                double dlj = d.lambda[globRow[g]];
                if (dlj == 0.0) continue;
                byte rk = gKind[g];
                if (rk == 0) {
                    double[] cxj = gCoefX[g];
                    int last = gLast[g];
                    for (int t = gFirst[g]; t <= last; t++) dgx[t] -= cxj[t] * dlj;
                } else if (rk == 1) {
                    double[] czj = gCoefZ[g];
                    int last = gLast[g];
                    for (int t = gFirst[g]; t <= last; t++) dgz[t] -= czj[t] * dlj;
                } else if (rk == 2) {
                    double[] cxj = gCoefX[g];
                    double[] czj = gCoefZ[g];
                    int last = gLast[g];
                    for (int t = gFirst[g]; t <= last; t++) {
                        dgx[t] -= cxj[t] * dlj;
                        dgz[t] -= czj[t] * dlj;
                    }
                }
            }
        }
        if (mL > 0) {
            double[] lChol = this.locChol;
            double[] lTmp = this.locTmp;
            for (int lt = 0; lt < locTicks.length; lt++) {
                int t = locTicks[lt];
                int p0 = locStart[t];
                int p1 = locStart[t + 1];
                int k = p1 - p0;
                int off = locCholOff[t];
                double kg1 = -(k11[t] * dgx[t] + k12[t] * dgz[t]);
                double kg2 = -(k12[t] * dgx[t] + k22[t] * dgz[t]);
                if (k == 1) {
                    int j = locRow[p0];
                    double dl = (rhs[j] - (locAx[p0] * kg1 + locAz[p0] * kg2)) / lChol[off];
                    d.lambda[j] = dl;
                    dgx[t] -= locAx[p0] * dl;
                    dgz[t] -= locAz[p0] * dl;
                } else {
                    for (int q = 0; q < k; q++) {
                        int p = p0 + q;
                        lTmp[q] = rhs[locRow[p]] - (locAx[p] * kg1 + locAz[p] * kg2);
                    }
                    solveSmall(lChol, off, lTmp, k);
                    for (int q = 0; q < k; q++) {
                        int p = p0 + q;
                        double dl = lTmp[q];
                        d.lambda[locRow[p]] = dl;
                        dgx[t] -= locAx[p] * dl;
                        dgz[t] -= locAz[p] * dl;
                    }
                }
            }
        }
        for (int j = 0; j < m; j++) {
            d.slack[j] = eq[j] ? 0.0 : rowTarget[j] - slack[j] / lambda[j] * d.lambda[j];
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
        for (int g = 0; g < mG; g++) {
            double lj = lambda[globRow[g]];
            if (lj == 0.0) continue;
            int first = gFirst[g];
            int last = gLast[g];
            if (last < first) continue;
            double[] cxj = gCoefX[g];
            double[] czj = gCoefZ[g];
            if (cxj != null) for (int t = first; t <= last; t++) gx[t] -= lj * cxj[t];
            if (czj != null) for (int t = first; t <= last; t++) gz[t] -= lj * czj[t];
        }
        for (int p = 0; p < mL; p++) {
            double lj = lambda[locRow[p]];
            if (lj == 0.0) continue;
            int t = locTick[p];
            gx[t] -= lj * locAx[p];
            gz[t] -= lj * locAz[p];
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
        int dim = this.mG;
        if (dim == 0) return true;
        double maxDiag = 0.0;
        double minDiag = Double.POSITIVE_INFINITY;
        for (int j = 0; j < dim; j++) {
            double diag = S[j * dim + j];
            if (diag > maxDiag) maxDiag = diag;
            if (diag < minDiag) minDiag = diag;
        }
        double jitter = 0.0;
        for (int attempt = 0; attempt < 12; attempt++) {
            if (factorFlat(S, L, dim, jitter)) return true;
            jitter = jitter == 0.0 ? 1.0e-12 * (maxDiag + 1.0) : jitter * 10.0;
        }
        if (DEBUG) {
            double probe = jitter;
            int extra = 0;
            while (extra < 20 && !factorFlat(S, L, dim, probe)) {
                probe *= 10.0;
                extra++;
            }
            System.out.printf("  factor FAIL m=%d mG=%d minDiag=%.3e maxDiag=%.3e lastJitter=%.3e passJitter=%.3e%n",
                    m, dim, minDiag, maxDiag, jitter, extra < 20 ? probe : Double.NaN);
        }
        return false;
    }

    private static boolean factorSmall(double[] s, double[] l, int off, int k) {
        double maxDiag = 0.0;
        for (int i = 0; i < k; i++) {
            double d = s[i * k + i];
            if (d > maxDiag) maxDiag = d;
        }
        double jitter = 0.0;
        for (int attempt = 0; attempt < 12; attempt++) {
            if (factorSmallOnce(s, l, off, k, jitter)) return true;
            jitter = jitter == 0.0 ? 1.0e-12 * (maxDiag + 1.0) : jitter * 10.0;
        }
        return false;
    }

    private static boolean factorSmallOnce(double[] s, double[] l, int off, int k, double diagAdd) {
        for (int i = 0; i < k; i++) {
            int sOff = i * k;
            int lOff = off + sOff;
            for (int j = 0; j < i; j++) {
                int jOff = off + j * k;
                double sum = s[sOff + j];
                for (int p = 0; p < j; p++) sum -= l[lOff + p] * l[jOff + p];
                l[lOff + j] = sum / l[jOff + j];
            }
            double d = s[sOff + i] + diagAdd;
            for (int p = 0; p < i; p++) {
                double v = l[lOff + p];
                d -= v * v;
            }
            if (!(d > 0.0)) return false;
            l[lOff + i] = StrictMath.sqrt(d);
        }
        return true;
    }

    private static void solveSmall(double[] l, int off, double[] x, int k) {
        for (int i = 0; i < k; i++) {
            int iOff = off + i * k;
            double s = x[i];
            for (int p = 0; p < i; p++) s -= l[iOff + p] * x[p];
            x[i] = s / l[iOff + i];
        }
        for (int i = k - 1; i >= 0; i--) {
            double s = x[i];
            for (int p = i + 1; p < k; p++) s -= l[off + p * k + i] * x[p];
            x[i] = s / l[off + i * k + i];
        }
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

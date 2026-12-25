package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

final class LatticeClosure {

    private static final double TIGHT_SLACK = 2.0e-5;
    private static final double MU_FLOOR = 1.0e-3;
    private static final double MU_ACTIVE = 1.0e-9;
    private static final double PRUNE_SLOP = 1.0e-7;
    private static final double VERIFY_SLOP = 2.0e-9;
    private static final int GATE_ROUNDS = 12;
    private static final int GATE_REACH = 3;
    private static final int LEVEL_SLACK = 8;
    private static final int SCAN_DEPTH = 32;
    private static final double ROUND_FLOOR = 2.0e-7;

    static final class Config {
        int rounds = 16;
        int maxAdjusters = 8;
        int halfCap = 2200;
        int maxOffset = 13;
        int window = 24;
        int verify = 12;
    }

    static final class Result {
        final double[] yaws;
        final double startX;
        final double startZ;
        final double objective;

        Result(double[] yaws, double startX, double startZ, double objective) {
            this.yaws = yaws;
            this.startX = startX;
            this.startZ = startZ;
            this.objective = objective;
        }
    }

    private static final class TopBuf {
        final double[] score;
        final int[] a;
        final int[] b;
        int count;
        double worst;
        long units;

        TopBuf(int cap, double seedWorst) {
            this.score = new double[cap];
            this.a = new int[cap];
            this.b = new int[cap];
            this.worst = seedWorst;
        }

        void insert(double s, int ia, int ib) {
            int slot = count < score.length ? count++ : count - 1;
            while (slot > 0 && score[slot - 1] > s) {
                score[slot] = score[slot - 1];
                a[slot] = a[slot - 1];
                b[slot] = b[slot - 1];
                slot--;
            }
            score[slot] = s;
            a[slot] = ia;
            b[slot] = ib;
            if (count == score.length && score[count - 1] < worst) worst = score[count - 1];
        }
    }

    private static final class Key {
        final double[] coef;
        final int[] nzIdx;
        final double[] nzCoef;
        final double constant;
        final double lossBelow;
        final double lossAbove;
        final boolean separable;

        Key(double[] coef, double constant, double lossBelow, double lossAbove) {
            this(coef, constant, lossBelow, lossAbove, false);
        }

        Key(double[] coef, double constant, double lossBelow, double lossAbove, boolean separable) {
            this.coef = coef;
            int cnt = 0;
            for (int k = 0; k < coef.length; k++) {
                if (coef[k] != 0.0) cnt++;
            }
            this.nzIdx = new int[cnt];
            this.nzCoef = new double[cnt];
            int p = 0;
            for (int k = 0; k < coef.length; k++) {
                if (coef[k] != 0.0) {
                    this.nzIdx[p] = k;
                    this.nzCoef[p] = coef[k];
                    p++;
                }
            }
            this.constant = constant;
            this.lossBelow = lossBelow;
            this.lossAbove = lossAbove;
            this.separable = separable;
        }
    }

    private final TrigRowModel m;
    private final Config cfg;
    private final long deadline;
    private final int vars;
    private final int n;
    private final double startX;
    private final double startZ;
    private final JumpPhysicsInputs at;
    private final double sign;
    private final JumpConstraintCompiler.Compiled compiled;

    private int[] rel;
    private double[] qx;
    private double[] qz;
    private int[] colPerm;
    private double[] qPacked;
    private int plainEnd;
    private int xPosEnd;
    private int xNegEnd;
    private int zPosEnd;
    private double txLo;
    private double txHi;
    private double tzLo;
    private double tzHi;

    private LatticeClosure(TrigRowModel m, double[] z, Config cfg, long deadline) {
        this.m = m;
        this.cfg = cfg;
        this.deadline = deadline;
        this.vars = m.vars;
        this.n = m.n;
        this.startX = m.refX + z[vars];
        this.startZ = m.refZ + z[vars + 1];
        this.at = m.scenario.pinnedAt(startX, startZ);
        this.sign = m.objective.sign;
        this.compiled = JumpConstraintCompiler.compile(m.spec);
    }

    static Result run(TrigRowModel m, double[] z, double[] mu, double[] yaws, Config cfg, long deadline) {
        return new LatticeClosure(m, z, cfg, deadline).search(z, mu, yaws, null);
    }

    static Result refine(TrigRowModel m, double[] z, double[] mu, Result from, Config cfg, long deadline) {
        Result r = new LatticeClosure(m, z, cfg, deadline).search(z, mu, from.yaws, from);
        return r == null ? from : r;
    }

    private Result search(double[] z, double[] mu, double[] yaws, Result from) {
        double[] base = yaws.clone();
        List<Integer> lights = new ArrayList<>();
        for (int t = 0; t < n; t++) {
            int v = m.varOfTick[t];
            if (v < 0 || m.fixed[v]) continue;
            if (m.ticksInVar[v] != 1) return null;
            lights.add(t);
            if (from == null) base[t] = Angles.wrap(TrigRowModel.centre(base[t]));
        }
        if (from == null && !settleFacingRows(base, lights)) return null;
        int rows = m.rows.length;
        double[] g = m.rowValues(z);
        boolean[] tight = new boolean[m.rowCount];
        for (int r = 0; r < m.rowCount; r++) tight[r] = g[r] > -TIGHT_SLACK || mu[r] > MU_ACTIVE;

        final double[] lever = new double[n];
        List<Integer> coupled = new ArrayList<>();
        List<Integer> loose = new ArrayList<>();
        for (int t : lights) {
            int v = m.varOfTick[t];
            double l = 0.0;
            for (int r = 0; r < rows; r++) {
                if (!tight[r]) continue;
                l += Math.max(mu[r], MU_FLOOR) * Math.abs(m.rowSlope(r, v, z)) * TrigRowModel.STEP_RAD;
            }
            lever[t] = l;
            if (l > 0.0) coupled.add(t);
            else loose.add(t);
        }
        coupled.sort(new Comparator<Integer>() {
            @Override
            public int compare(Integer u, Integer w) {
                return Double.compare(lever[w], lever[u]);
            }
        });
        if (from != null) return again(from, z, mu, g, tight, coupled, loose);
        if (!settleGates(base, lights, mu)) return null;
        Result first = round(base, z, mu, g, tight, coupled, loose, 0);
        return first == null ? null : again(first, z, mu, g, tight, coupled, loose);
    }

    private Result again(Result from, double[] z, double[] mu, double[] g, boolean[] tight, List<Integer> coupled,
                         List<Integer> loose) {
        int subsets = coupled.size() <= cfg.maxAdjusters ? 1
                : (coupled.size() + cfg.maxAdjusters / 2 - 1) / (cfg.maxAdjusters / 2);
        Result best = from;
        double reach = m.objectiveAt(z) + ROUND_FLOOR;
        int idle = 0;
        for (int round = 1; round < cfg.rounds && idle < subsets; round++) {
            if (sign * best.objective <= reach) break;
            if (deadline > 0 && SolveClock.nanoTime() > deadline) break;
            Result next = round(best.yaws.clone(), z, mu, g, tight, coupled, loose, round);
            if (next != null && sign * next.objective < sign * best.objective) {
                best = next;
                idle = 0;
            } else {
                idle++;
            }
        }
        return best;
    }

    private Result round(double[] base, double[] z, double[] mu, double[] g, boolean[] tight, List<Integer> coupled,
                         List<Integer> free, int round) {
        int rows = m.rows.length;
        List<Integer> loose = new ArrayList<>(free);
        List<Integer> adjusters = new ArrayList<>();
        if (coupled.size() <= cfg.maxAdjusters) {
            adjusters.addAll(coupled);
        } else {
            int high = cfg.maxAdjusters / 2;
            int low = cfg.maxAdjusters - high;
            int size = coupled.size();
            int shift = (round * high) % size;
            boolean[] picked = new boolean[size];
            for (int i = 0; i < high; i++) picked[(shift + i) % size] = true;
            for (int i = size - low; i < size; i++) picked[(shift + i) % size] = true;
            for (int i = 0; i < size; i++) {
                if (picked[i]) adjusters.add(coupled.get(i));
                else loose.add(coupled.get(i));
            }
        }
        if (round > 0) loose.clear();

        double[] gf0 = at.toGameFacings(base);
        ForwardPath p0 = m.exact.forward(at, gf0);
        double[] e0 = new double[rows];
        for (int r = 0; r < rows; r++) e0[r] = m.rows[r].excess(p0, base);
        double o0 = sign * m.objective.value(p0);
        if (!loose.isEmpty()) {
            double[] yWork = base.clone();
            double[] gfWork = new double[n];
            ForwardPath pWork = newPath(n);
            for (int t : loose) {
                double bestCost = 0.0;
                int bestStep = 0;
                double keep = base[t];
                System.arraycopy(gf0, 0, gfWork, 0, n);
                copyPrefix(p0, pWork, t);
                double seedPrev = t > 0 ? base[t - 1] : (double) at.startYaw;
                float seedEnt = t > 0 ? (float) gf0[t - 1] : at.startYaw;
                for (int j = -1; j <= 1; j += 2) {
                    yWork[t] = Angles.wrap(keep + j * TrigRowModel.STEP_DEG);
                    at.toGameFacingsInto(yWork, t, n, gfWork, seedEnt, seedPrev);
                    m.exact.stepRange(at, gfWork, t, pWork);
                    double cost = sign * m.objective.value(pWork) - o0;
                    boolean leaves = false;
                    for (int r = 0; r < rows; r++) {
                        double e = m.rows[r].excess(pWork, yWork);
                        if ((m.rows[r].facing || m.rows[r].gate) && e > 0.0 && e > e0[r]) leaves = true;
                        if (mu[r] > 0.0) cost += mu[r] * (e - e0[r]);
                    }
                    if (!leaves && cost < bestCost) {
                        bestCost = cost;
                        bestStep = j;
                    }
                }
                if (bestStep != 0) {
                    double chosen = Angles.wrap(keep + bestStep * TrigRowModel.STEP_DEG);
                    base[t] = chosen;
                    yWork[t] = chosen;
                    at.toGameFacingsInto(base, t, n, gf0, seedEnt, seedPrev);
                    m.exact.stepRange(at, gf0, t, p0);
                    for (int r = 0; r < rows; r++) e0[r] = m.rows[r].excess(p0, base);
                    o0 = sign * m.objective.value(p0);
                } else {
                    yWork[t] = keep;
                }
            }
        }

        Collections.sort(adjusters);
        int count = adjusters.size();
        int sizeA = (count + 1) / 2;
        int sizeB = count - sizeA;
        int[] ticksA = new int[sizeA];
        int[] ticksB = new int[sizeB];
        for (int i = 0; i < count; i++) {
            if (i < sizeA) ticksA[i] = adjusters.get(i);
            else ticksB[i - sizeA] = adjusters.get(i);
        }
        int reach = count > 0 ? cfg.maxOffset : 0;

        double[][][] tableA = table(base, gf0, p0, e0, o0, ticksA, reach);
        double[][][] tableB = table(base, gf0, p0, e0, o0, ticksB, reach);
        double[] span = new double[rows];
        addSpan(span, tableA, rows);
        addSpan(span, tableB, rows);
        List<Integer> relevant = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            if (g[r] > -(2.0 * span[r] + 1.0e-6)) relevant.add(r);
        }
        int width = relevant.size();
        rel = new int[width];
        qx = new double[width];
        qz = new double[width];
        int plainCnt = 0, xPosCnt = 0, xNegCnt = 0, zPosCnt = 0, zNegCnt = 0;
        boolean freeStart = m.freeStart;
        for (int i = 0; i < width; i++) {
            rel[i] = relevant.get(i);
            double qxi = m.px[rel[i]];
            double qzi = m.pz[rel[i]];
            qx[i] = qxi;
            qz[i] = qzi;
            if (!freeStart) {
                plainCnt++;
            } else if (qxi > 0.0) {
                xPosCnt++;
            } else if (qxi < 0.0) {
                xNegCnt++;
            } else if (qzi > 0.0) {
                zPosCnt++;
            } else if (qzi < 0.0) {
                zNegCnt++;
            } else {
                plainCnt++;
            }
        }
        colPerm = new int[width];
        qPacked = new double[width];
        plainEnd = plainCnt;
        xPosEnd = plainEnd + xPosCnt;
        xNegEnd = xPosEnd + xNegCnt;
        zPosEnd = xNegEnd + zPosCnt;
        int pi = 0, xpi = plainEnd, xni = xPosEnd, zpi = xNegEnd, zni = zPosEnd;
        for (int i = 0; i < width; i++) {
            double qxi = qx[i];
            double qzi = qz[i];
            if (!freeStart) {
                colPerm[pi++] = i;
            } else if (qxi > 0.0) {
                qPacked[xpi] = -1.0 / qxi;
                colPerm[xpi++] = i;
            } else if (qxi < 0.0) {
                qPacked[xni] = -1.0 / qxi;
                colPerm[xni++] = i;
            } else if (qzi > 0.0) {
                qPacked[zpi] = -1.0 / qzi;
                colPerm[zpi++] = i;
            } else if (qzi < 0.0) {
                qPacked[zni] = -1.0 / qzi;
                colPerm[zni++] = i;
            } else {
                colPerm[pi++] = i;
            }
        }
        for (int i = 1; i < plainEnd; i++) {
            int col = colPerm[i];
            double keyG = g[rel[col]];
            int j = i - 1;
            while (j >= 0 && g[rel[colPerm[j]]] < keyG) {
                colPerm[j + 1] = colPerm[j];
                j--;
            }
            colPerm[j + 1] = col;
        }
        if (freeStart) {
            txLo = m.box.pxLo - startX;
            txHi = m.box.pxHi - startX;
            tzLo = m.box.pzLo - startZ;
            tzHi = m.box.pzHi - startZ;
        }

        int stride = width + 1;
        double[] seedA = new double[stride];
        double[] carriedB = new double[width];
        for (int i = 0; i < width; i++) {
            seedA[i] = e0[rel[i]];
            carriedB[i] = e0[rel[i]];
        }
        seedA[width] = o0;
        Half halfA = widest(tableA, tableB, seedA, new double[width], reach);
        Half halfB = widest(tableB, tableA, new double[stride], carriedB, reach);
        if (halfA == null || halfB == null || halfA.count == 0 || halfB.count == 0) return null;
        double[] sumsA = halfA.sums;
        double[] sumsB = halfB.sums;
        int countA = halfA.count;
        int countB = halfB.count;

        SolveClock.charge(SolveClock.POLISH, (long) countA * (64 - Long.numberOfLeadingZeros(countA)));
        Key key = chooseKey(mu, tight, sumsA, countA, stride);
        SolveClock.charge(SolveClock.POLISH, (long) countA * stride);
        double[] keyA = new double[countA];
        for (int i = 0; i < countA; i++) keyA[i] = keyOf(key, sumsA, i * stride) + key.constant;
        int[] order = new int[countA];
        for (int i = 0; i < countA; i++) order[i] = i;
        sortByKey(order, new int[countA], keyA, 0, countA);
        double[] sorted = new double[countA];
        double[][] colA = freeStart ? null : new double[stride][countA];
        double[] sortedSumsA = freeStart ? new double[countA * stride] : null;
        double[] minA = new double[stride];
        double[] maxA = new double[stride];
        double[] midA = freeStart ? null : new double[width];
        int[] perm = this.colPerm;
        double[] qp = this.qPacked;
        int pEnd = this.plainEnd;
        for (int i = 0; i < countA; i++) {
            sorted[i] = keyA[order[i]];
        }
        if (!freeStart) {
            for (int k = 0; k < width; k++) {
                int pk = perm[k];
                double[] ck = colA[k];
                double lo = Double.POSITIVE_INFINITY;
                double hi = Double.NEGATIVE_INFINITY;
                for (int i = 0; i < countA; i++) {
                    double v = sumsA[order[i] * stride + pk];
                    ck[i] = v;
                    if (v < lo) lo = v;
                    if (v > hi) hi = v;
                }
                minA[k] = lo;
                maxA[k] = hi;
                midA[k] = 0.5 * (lo + hi);
            }
            double[] objCol = colA[width];
            double lo = Double.POSITIVE_INFINITY;
            double hi = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < countA; i++) {
                double v = sumsA[order[i] * stride + width];
                objCol[i] = v;
                if (v < lo) lo = v;
                if (v > hi) hi = v;
            }
            minA[width] = lo;
            maxA[width] = hi;
        } else {
            Arrays.fill(minA, Double.POSITIVE_INFINITY);
            Arrays.fill(maxA, Double.NEGATIVE_INFINITY);
            for (int i = 0; i < countA; i++) {
                int srcOff = order[i] * stride;
                int dstOff = i * stride;
                for (int k = 0; k < pEnd; k++) {
                    double v = sumsA[srcOff + perm[k]];
                    sortedSumsA[dstOff + k] = v;
                    if (v < minA[k]) minA[k] = v;
                    if (v > maxA[k]) maxA[k] = v;
                }
                for (int k = pEnd; k < width; k++) {
                    double v = sumsA[srcOff + perm[k]] * qp[k];
                    sortedSumsA[dstOff + k] = v;
                    if (v < minA[k]) minA[k] = v;
                    if (v > maxA[k]) maxA[k] = v;
                }
                double vo = sumsA[srcOff + width];
                sortedSumsA[dstOff + width] = vo;
                if (vo < minA[width]) minA[width] = vo;
                if (vo > maxA[width]) maxA[width] = vo;
            }
        }

        final TopBuf mainTop = new TopBuf(cfg.verify, Double.POSITIVE_INFINITY);
        final double floor = m.objectiveAt(z) - PRUNE_SLOP;
        final int scanned = cfg.window * SCAN_DEPTH;
        final int win = cfg.window;
        final Key fKey = key;
        final double[] fSorted = sorted;
        final double[][] fColA = colA;
        final double[] fSortedSumsA = sortedSumsA;
        final double[] fMinA = minA;
        final double[] fMaxA = maxA;
        final double[] fMidA = midA;
        final double[] fSumsB = sumsB;
        final int[] fOrder = order;
        final int fCountA = countA;
        final int fWidth = width;
        final int fStride = stride;
        final boolean fFreeStart = freeStart;
        SolveClock parentClock = SolveClock.current();
        int workers = parentClock != null ? parentClock.workers() : Runtime.getRuntime().availableProcessors();
        int chunks = Math.min(4, Math.min(SolveClock.WORKERS, workers));
        int mid = countB >>> 1;
        int preLo = Math.max(0, mid - 128);
        int preHi = Math.min(countB, mid + 128);
        scanChunk(preLo, preHi, mainTop, null, fKey, fSorted, fColA, fSortedSumsA, fMinA, fMaxA, fMidA, fSumsB,
                fOrder, fCountA, fWidth, fStride, fFreeStart, floor, scanned, win);
        int remLeft = preLo;
        int remRight = countB - preHi;
        int remTotal = remLeft + remRight;
        if (remTotal > 0 && (deadline <= 0 || SolveClock.nanoTime() <= deadline)) {
            if (chunks <= 1 || remTotal < 4096 || countA < 64) {
                if (remLeft > 0) {
                    scanChunk(0, preLo, mainTop, null, fKey, fSorted, fColA, fSortedSumsA, fMinA, fMaxA, fMidA, fSumsB,
                            fOrder, fCountA, fWidth, fStride, fFreeStart, floor, scanned, win);
                }
                if (remRight > 0 && (deadline <= 0 || SolveClock.nanoTime() <= deadline)) {
                    scanChunk(preHi, countB, mainTop, null, fKey, fSorted, fColA, fSortedSumsA, fMinA, fMaxA, fMidA, fSumsB,
                            fOrder, fCountA, fWidth, fStride, fFreeStart, floor, scanned, win);
                }
            } else {
                int waves = 4;
                int cap = cfg.verify;
                final int fPreLo = preLo;
                final int fPreHi = preHi;
                for (int w = 0; w < waves; w++) {
                    if (deadline > 0 && SolveClock.nanoTime() > deadline) break;
                    int wLo = (int) ((long) remTotal * w / waves);
                    int wHi = (int) ((long) remTotal * (w + 1) / waves);
                    int wLen = wHi - wLo;
                    if (wLen <= 0) continue;
                    final double seedWorst = mainTop.worst;
                    int activeChunks = Math.min(chunks, wLen);
                    SolveClock[] childClocks = parentClock != null ? new SolveClock[activeChunks] : null;
                    List<Callable<TopBuf>> tasks = new ArrayList<>(activeChunks);
                    for (int c = 0; c < activeChunks; c++) {
                        final int sLo = wLo + (int) ((long) wLen * c / activeChunks);
                        final int sHi = wLo + (int) ((long) wLen * (c + 1) / activeChunks);
                        final AtomicBoolean childToken = new AtomicBoolean(false);
                        final SolveClock childClock = parentClock != null ? parentClock.fork(childToken, deadline) : null;
                        if (childClocks != null) childClocks[c] = childClock;
                        tasks.add(new Callable<TopBuf>() {
                            @Override
                            public TopBuf call() {
                                SolveClock prev = childClock != null ? childClock.enter() : null;
                                try {
                                    TopBuf local = new TopBuf(cfg.verify, seedWorst);
                                    if (sLo < fPreLo) {
                                        int hi1 = Math.min(sHi, fPreLo);
                                        scanChunk(sLo, hi1, local, childToken, fKey, fSorted, fColA, fSortedSumsA, fMinA,
                                                fMaxA, fMidA, fSumsB, fOrder, fCountA, fWidth, fStride, fFreeStart, floor,
                                                scanned, win);
                                    }
                                    if (sHi > fPreLo && !childToken.get()) {
                                        int lo2 = fPreHi + Math.max(0, sLo - fPreLo);
                                        int hi2 = fPreHi + (sHi - fPreLo);
                                        scanChunk(lo2, hi2, local, childToken, fKey, fSorted, fColA, fSortedSumsA, fMinA,
                                                fMaxA, fMidA, fSumsB, fOrder, fCountA, fWidth, fStride, fFreeStart, floor,
                                                scanned, win);
                                    }
                                    return local;
                                } finally {
                                    if (childClock != null) SolveClock.restore(prev);
                                }
                            }
                        });
                    }
                    List<Future<TopBuf>> futures;
                    try {
                        futures = LatticePolish.subPool().invokeAll(tasks);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    if (parentClock != null) parentClock.join(childClocks);
                    for (int c = 0; c < activeChunks; c++) {
                        TopBuf local;
                        try {
                            local = futures.get(c).get();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            break;
                        } catch (ExecutionException e) {
                            continue;
                        }
                        for (int j = 0; j < local.count; j++) {
                            double sc = local.score[j];
                            if (mainTop.count < cap || sc < mainTop.worst) {
                                mainTop.insert(sc, local.a[j], local.b[j]);
                            }
                        }
                    }
                }
            }
        }

        Result best = null;
        for (int i = 0; i < mainTop.count; i++) {
            if (best != null && mainTop.score[i] > sign * best.objective + VERIFY_SLOP) break;
            double[] y = base.clone();
            place(y, base, ticksA, halfA, mainTop.a[i], reach);
            place(y, base, ticksB, halfB, mainTop.b[i], reach);
            double[] gf = at.toGameFacings(y);
            ForwardPath p = m.exact.forward(at, gf);
            PathTranslation.Trans tr = PathTranslation.bestTranslationObj(compiled, gf, p,
                    txLo, txHi, tzLo, tzHi, m.spec.objective);
            double x = startX + tr.tx;
            double zz = startZ + tr.tz;
            if (m.freeStart && (x < m.box.pxLo || x > m.box.pxHi || zz < m.box.pzLo || zz > m.box.pzHi)) continue;
            JumpPhysicsInputs moved = m.scenario.pinnedAt(x, zz);
            double[] movedGf = moved.toGameFacings(y);
            ForwardPath movedPath = m.exact.forward(moved, movedGf);
            if (compiled.maxViolation(movedGf, movedPath) > 0.0) continue;
            double obj = m.spec.objective.evaluate(movedPath);
            if (best == null || sign * obj < sign * best.objective) best = new Result(y, x, zz, obj);
        }
        return best;
    }

    private boolean settleFacingRows(double[] base, List<Integer> lights) {
        boolean any = false;
        for (TrigRowModel.Row row : m.rows) any |= row.facing;
        if (!any) return true;
        boolean[] movable = new boolean[n];
        for (int t : lights) movable[t] = true;
        for (int pass = 0; pass <= n; pass++) {
            boolean moved = false;
            for (TrigRowModel.Row row : m.rows) {
                if (!row.facing) continue;
                double e = row.excess(null, base);
                if (e <= 0.0) continue;
                int pick = -1;
                for (int i = 0; i < row.ticks.length; i++) {
                    if (movable[row.ticks[i]] && (pick < 0 || row.ticks[i] > row.ticks[pick])) pick = i;
                }
                if (pick < 0 || row.wrapSide) return false;
                double steps = StrictMath.ceil(e / TrigRowModel.STEP_RAD - 1.0e-6);
                int t = row.ticks[pick];
                base[t] = Angles.wrap(base[t] - row.sign * row.weights[pick] * steps * TrigRowModel.STEP_DEG);
                moved = true;
            }
            if (!moved) return true;
        }
        return false;
    }

    private boolean settleGates(double[] base, List<Integer> lights, double[] mu) {
        int rows = m.rows.length;
        double[] e0 = new double[rows];
        double[] e = new double[rows];
        double[] yWork = base.clone();
        double[] gfWork = new double[n];
        ForwardPath pWork = newPath(n);
        for (int round = 0; round < GATE_ROUNDS; round++) {
            double[] gf0 = at.toGameFacings(base);
            ForwardPath p0 = m.exact.forward(at, gf0);
            int open = -1;
            for (int r = 0; r < rows; r++) {
                e0[r] = m.rows[r].excess(p0, base);
                if (open < 0 && m.rows[r].gate && e0[r] > 0.0) open = r;
            }
            if (open < 0) return true;
            double o0 = sign * m.objective.value(p0);
            int gateTick = m.rows[open].ticks[0];
            int bestTick = -1;
            int bestStep = 0;
            boolean bestCloses = false;
            double bestCost = Double.POSITIVE_INFINITY;
            System.arraycopy(base, 0, yWork, 0, n);
            for (int t : lights) {
                if (t >= gateTick) continue;
                double keep = base[t];
                System.arraycopy(gf0, 0, gfWork, 0, n);
                copyPrefix(p0, pWork, t);
                double seedPrev = t > 0 ? base[t - 1] : (double) at.startYaw;
                float seedEnt = t > 0 ? (float) gf0[t - 1] : at.startYaw;
                for (int j = -GATE_REACH; j <= GATE_REACH; j++) {
                    if (j == 0) continue;
                    yWork[t] = Angles.wrap(keep + j * TrigRowModel.STEP_DEG);
                    at.toGameFacingsInto(yWork, t, n, gfWork, seedEnt, seedPrev);
                    m.exact.stepRange(at, gfWork, t, pWork);
                    boolean leaves = false;
                    double cost = sign * m.objective.value(pWork) - o0;
                    for (int r = 0; r < rows; r++) {
                        e[r] = m.rows[r].excess(pWork, yWork);
                        boolean held = m.rows[r].facing || (m.rows[r].gate && r < open);
                        if (held && e[r] > 0.0) leaves = true;
                        if (r != open) cost += Math.max(mu[r], MU_FLOOR) * Math.max(0.0, e[r] - Math.max(e0[r], 0.0));
                    }
                    if (leaves || e[open] >= e0[open]) continue;
                    boolean closes = e[open] <= 0.0;
                    double rated = closes ? cost : e[open];
                    if ((closes && !bestCloses) || (closes == bestCloses && rated < bestCost)) {
                        bestCloses = closes;
                        bestCost = rated;
                        bestTick = t;
                        bestStep = j;
                    }
                }
                yWork[t] = keep;
            }
            if (bestTick < 0) return false;
            base[bestTick] = Angles.wrap(base[bestTick] + bestStep * TrigRowModel.STEP_DEG);
        }
        return false;
    }

    private double[][][] table(double[] base, double[] gf0, ForwardPath p0, double[] e0, double o0,
                               int[] ticks, int reach) {
        int rows = m.rows.length;
        int options = 2 * reach + 1;
        double[][][] out = new double[ticks.length][options][rows + 1];
        if (ticks.length == 0) return out;
        double[] yWork = base.clone();
        double[] gfWork = new double[n];
        ForwardPath pWork = newPath(n);
        for (int i = 0; i < ticks.length; i++) {
            int t = ticks[i];
            double keep = base[t];
            System.arraycopy(gf0, 0, gfWork, 0, n);
            copyPrefix(p0, pWork, t);
            double seedPrev = t > 0 ? base[t - 1] : (double) at.startYaw;
            float seedEnt = t > 0 ? (float) gf0[t - 1] : at.startYaw;
            for (int c = 0; c < options; c++) {
                if (c == reach) continue;
                yWork[t] = Angles.wrap(keep + (c - reach) * TrigRowModel.STEP_DEG);
                at.toGameFacingsInto(yWork, t, n, gfWork, seedEnt, seedPrev);
                m.exact.stepRange(at, gfWork, t, pWork);
                double[] d = out[i][c];
                for (int r = 0; r < rows; r++) d[r] = m.rows[r].excess(pWork, yWork) - e0[r];
                d[rows] = sign * m.objective.value(pWork) - o0;
            }
            yWork[t] = keep;
        }
        return out;
    }

    private static void addSpan(double[] span, double[][][] table, int rows) {
        for (double[][] tick : table) {
            for (int r = 0; r < rows; r++) {
                double max = 0.0;
                for (double[] d : tick) max = Math.max(max, Math.abs(d[r]));
                span[r] += max;
            }
        }
    }

    private static final class Half {
        double[] sums;
        int[] picks;
        int count;
        int reach;
    }

    private Half widest(double[][][] own, double[][][] other, double[] seed, double[] carried, int reach) {
        int width = rel.length;
        int size = own.length;
        boolean pinned = !m.freeStart;
        int[] closesAt = new int[width];
        for (int k = 0; k < width; k++) {
            boolean fixable = touches(other, rel[k]) || (!pinned && (qx[k] != 0.0 || qz[k] != 0.0));
            int last = -1;
            for (int d = 0; d < size; d++) {
                if (touches(own[d], rel[k])) last = d;
            }
            closesAt[k] = fixable ? size : last;
        }
        int[][] closeCols = new int[size][];
        for (int d = 0; d < size; d++) {
            int cnt = 0;
            for (int k = 0; k < width; k++) {
                if (closesAt[k] == d) cnt++;
            }
            int[] cc = new int[cnt];
            int p = 0;
            for (int k = 0; k < width; k++) {
                if (closesAt[k] == d) cc[p++] = k;
            }
            closeCols[d] = cc;
        }
        boolean deadSeed = false;
        for (int k = 0; k < width; k++) {
            if (closesAt[k] < 0 && carried[k] + seed[k] > 0.0) {
                deadSeed = true;
                break;
            }
        }
        Half best = null;
        for (int r = Math.min(1, reach); r <= reach; r++) {
            Half h = enumerate(own, seed, carried, reach, r, closeCols, deadSeed);
            if (h == null) break;
            best = h;
            if (own.length == 0) break;
        }
        return best;
    }

    private Half enumerate(double[][][] own, double[] seed, double[] carried, int reach, int used,
                           int[][] closeCols, boolean deadSeed) {
        int rows = m.rows.length;
        int width = rel.length;
        int stride = width + 1;
        int size = own.length;
        Half cur = new Half();
        cur.sums = seed.clone();
        cur.picks = new int[0];
        cur.count = deadSeed ? 0 : 1;
        cur.reach = used;
        int span = 2 * used + 1;
        double[][] tickRel = new double[span][stride];
        for (int d = 0; d < size; d++) {
            double[][] tick = own[d];
            if ((long) cur.count * span > (long) cfg.halfCap * LEVEL_SLACK) return null;
            for (int s = 0; s < span; s++) {
                double[] delta = tick[reach - used + s];
                double[] dst = tickRel[s];
                for (int k = 0; k < width; k++) dst[k] = delta[rel[k]];
                dst[width] = delta[rows];
            }
            int[] cc = closeCols[d];
            Half next = new Half();
            next.reach = used;
            SolveClock.charge(SolveClock.POLISH, (long) cur.count * span * stride);
            boolean lastLevel = d == size - 1;
            int cap = lastLevel ? Math.min(cur.count * span, cfg.halfCap) : cur.count * span;
            double[] curSums = cur.sums;
            int[] curPicks = cur.picks;
            double[] nextSums = new double[cap * stride];
            int[] nextPicks = new int[cap * (d + 1)];
            int nextCount = 0;
            int cBase = reach - used;
            for (int i = 0; i < cur.count; i++) {
                int from = i * stride;
                for (int s = 0; s < span; s++) {
                    double[] dRel = tickRel[s];
                    boolean open = true;
                    for (int p = 0; p < cc.length; p++) {
                        int k = cc[p];
                        if (carried[k] + (curSums[from + k] + dRel[k]) > 0.0) {
                            open = false;
                            break;
                        }
                    }
                    if (!open) continue;
                    if (lastLevel && nextCount >= cfg.halfCap) return null;
                    int to = nextCount * stride;
                    for (int k = 0; k < stride; k++) {
                        nextSums[to + k] = curSums[from + k] + dRel[k];
                    }
                    int pDst = nextCount * (d + 1);
                    if (d > 0) System.arraycopy(curPicks, i * d, nextPicks, pDst, d);
                    nextPicks[pDst + d] = cBase + s;
                    nextCount++;
                }
            }
            next.sums = nextSums;
            next.picks = nextPicks;
            next.count = nextCount;
            cur = next;
        }
        if (cur.sums.length != cur.count * stride) cur.sums = Arrays.copyOf(cur.sums, cur.count * stride);
        return cur;
    }

    private static boolean touches(double[][][] table, int row) {
        for (double[][] tick : table) {
            if (touches(tick, row)) return true;
        }
        return false;
    }

    private static boolean touches(double[][] tick, int row) {
        for (double[] delta : tick) {
            if (delta[row] != 0.0) return true;
        }
        return false;
    }

    private void place(double[] y, double[] base, int[] ticks, Half half, int index, int reach) {
        for (int i = 0; i < ticks.length; i++) {
            int c = half.picks[index * ticks.length + i];
            y[ticks[i]] = Angles.wrap(base[ticks[i]] + (c - reach) * TrigRowModel.STEP_DEG);
        }
    }

    private Key chooseKey(double[] mu, boolean[] tight, double[] sumsA, int countA, int stride) {
        int width = rel.length;
        int rows = m.rows.length;
        List<Key> keys = new ArrayList<>();
        for (int i = 0; i < width; i++) {
            if (!tight[rel[i]] || qx[i] != 0.0 || qz[i] != 0.0 || m.rows[rel[i]].facing) continue;
            double[] coef = new double[width];
            coef[i] = 1.0;
            keys.add(new Key(coef, 0.0, Math.max(mu[rel[i]], MU_FLOOR), Double.POSITIVE_INFINITY));
        }
        if (m.freeStart) {
            axisKeys(keys, mu, tight, qx, txLo, txHi, mu[rows], mu[rows + 1]);
            axisKeys(keys, mu, tight, qz, tzLo, tzHi, mu[rows + 2], mu[rows + 3]);
        } else {
            for (int i = 0; i < width; i++) {
                if (!tight[rel[i]] || (qx[i] == 0.0 && qz[i] == 0.0)) continue;
                double[] coef = new double[width];
                coef[i] = 1.0;
                keys.add(new Key(coef, 0.0, Math.max(mu[rel[i]], MU_FLOOR), Double.POSITIVE_INFINITY));
            }
        }
        Key best = null;
        double bestScore = 0.0;
        SolveClock.charge(SolveClock.POLISH, (long) keys.size() * countA * stride);
        for (Key k : keys) {
            double lo = Double.POSITIVE_INFINITY;
            double hi = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < countA; i++) {
                double v = keyOf(k, sumsA, i * stride);
                if (v < lo) lo = v;
                if (v > hi) hi = v;
            }
            double score = Math.min(k.lossBelow, k.lossAbove) * (hi - lo);
            if (best == null || score > bestScore) {
                best = k;
                bestScore = score;
            }
        }
        if (best != null) return best;
        double[] coef = new double[width + 1];
        coef[width] = 1.0;
        if (m.freeStart) {
            bindingShare(coef, mu, tight, qx, m.opx);
            bindingShare(coef, mu, tight, qz, m.opz);
        }
        return new Key(coef, 0.0, 0.0, Double.POSITIVE_INFINITY, true);
    }

    private void bindingShare(double[] coef, double[] mu, boolean[] tight, double[] q, double objectiveShift) {
        if (objectiveShift == 0.0) return;
        int binding = -1;
        double weight = 0.0;
        for (int i = 0; i < rel.length; i++) {
            if (q[i] == 0.0 || !tight[rel[i]]) continue;
            if ((q[i] > 0.0) != (objectiveShift < 0.0)) continue;
            double w = Math.max(mu[rel[i]], MU_FLOOR) * Math.abs(q[i]);
            if (w > weight) {
                weight = w;
                binding = i;
            }
        }
        if (binding >= 0) coef[binding] += -objectiveShift / q[binding];
    }

    private void axisKeys(List<Key> keys, double[] mu, boolean[] tight, double[] q,
                          double boxLo, double boxHi, double muHi, double muLo) {
        int width = rel.length;
        int anchor = -3;
        double anchorWeight = 0.0;
        for (int i = 0; i < width; i++) {
            if (q[i] == 0.0 || !tight[rel[i]]) continue;
            double w = Math.max(mu[rel[i]], MU_FLOOR) * Math.abs(q[i]);
            if (w > anchorWeight) {
                anchorWeight = w;
                anchor = i;
            }
        }
        if (muHi > anchorWeight) {
            anchorWeight = muHi;
            anchor = -1;
        }
        if (muLo > anchorWeight) {
            anchorWeight = muLo;
            anchor = -2;
        }
        if (anchor == -3) return;
        boolean anchorUpper = anchor == -1 || (anchor >= 0 && q[anchor] > 0.0);
        for (int i = -2; i < width; i++) {
            if (i == anchor) continue;
            double weight;
            boolean upper;
            if (i == -1) {
                if (muHi <= MU_ACTIVE) continue;
                weight = muHi;
                upper = true;
            } else if (i == -2) {
                if (muLo <= MU_ACTIVE) continue;
                weight = muLo;
                upper = false;
            } else {
                if (q[i] == 0.0 || !tight[rel[i]]) continue;
                weight = Math.max(mu[rel[i]], MU_FLOOR) * Math.abs(q[i]);
                upper = q[i] > 0.0;
            }
            double[] coef = new double[width];
            double constant = 0.0;
            if (i >= 0) coef[i] += -1.0 / q[i];
            else constant += i == -1 ? boxHi : boxLo;
            if (anchor >= 0) coef[anchor] -= -1.0 / q[anchor];
            else constant -= anchor == -1 ? boxHi : boxLo;
            if (upper == anchorUpper) {
                double lossAbove = upper ? weight : anchorWeight;
                double lossBelow = upper ? anchorWeight : weight;
                keys.add(new Key(coef, constant, lossBelow, lossAbove));
            } else if (upper) {
                negate(coef);
                keys.add(new Key(coef, -constant, Math.min(weight, anchorWeight), Double.POSITIVE_INFINITY));
            } else {
                keys.add(new Key(coef, constant, Math.min(weight, anchorWeight), Double.POSITIVE_INFINITY));
            }
        }
    }

    private static void negate(double[] v) {
        for (int i = 0; i < v.length; i++) v[i] = -v[i];
    }

    private static double keyOf(Key key, double[] sums, int off) {
        double v = 0.0;
        int[] idx = key.nzIdx;
        double[] coef = key.nzCoef;
        for (int p = 0; p < idx.length; p++) {
            v += coef[p] * sums[off + idx[p]];
        }
        return v;
    }

    private static int upperBound(double[] sorted, double target) {
        int lo = 0;
        int hi = sorted.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted[mid] <= target) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private void scanChunk(int ibLo, int ibHi, TopBuf top, AtomicBoolean stopToken, Key key,
                           double[] sorted, double[][] colA, double[] sortedSumsA, double[] minA, double[] maxA,
                           double[] midA, double[] sumsB, int[] order, int countA, int width, int stride,
                           boolean freeStart, double floor, int scanned, int win) {
        int[] perm = this.colPerm;
        double[] qp = this.qPacked;
        int pEnd = this.plainEnd;
        int xpEnd = this.xPosEnd;
        int xnEnd = this.xNegEnd;
        int zpEnd = this.zPosEnd;
        double lossBelow = key.lossBelow;
        double lossAbove = key.lossAbove;
        double[][] actCol = freeStart ? null : new double[width][];
        double[] actVal = freeStart ? null : new double[width];
        double[] actPri = freeStart ? null : new double[width];
        double[] rowB = freeStart ? new double[stride] : null;
        double[] objCol = freeStart ? null : colA[width];
        double minObjA = minA[width];
        double opx = m.opx;
        double opz = m.opz;
        for (int ib = ibLo; ib < ibHi; ib++) {
            if (((ib - ibLo) & 255) == 0) {
                SolveClock.charge(SolveClock.POLISH, top.units);
                top.units = 0L;
                if (stopToken != null && stopToken.get()) break;
                if (deadline > 0 && SolveClock.nanoTime() > deadline) break;
            }
            int offB = ib * stride;
            top.units += 8;
            double worst = top.worst;
            double rObj = sumsB[offB + width];
            if (!freeStart && minObjA + rObj >= worst) continue;
            double target = 0.0;
            int pos = 0;
            boolean doDown = false;
            boolean doUp = false;
            if (!key.separable) {
                target = -keyOf(key, sumsB, offB);
                if (lossAbove == Double.POSITIVE_INFINITY && target < sorted[0]) continue;
                pos = upperBound(sorted, target);
                doDown = pos > 0 && floor + lossBelow * (target - sorted[pos - 1]) <= worst;
                doUp = lossAbove < Double.POSITIVE_INFINITY && pos < countA
                        && floor + lossAbove * (sorted[pos] - target) <= worst;
                if (!doDown && !doUp) continue;
            }
            if (!freeStart) {
                boolean infeasible = false;
                int actCnt = 0;
                for (int k = 0; k < pEnd; k++) {
                    double rk = sumsB[offB + perm[k]];
                    if (minA[k] + rk > 0.0) {
                        infeasible = true;
                        break;
                    }
                    if (maxA[k] + rk > 0.0) {
                        double pri = midA[k] + rk;
                        int ins = actCnt++;
                        while (ins > 0 && actPri[ins - 1] < pri) {
                            actPri[ins] = actPri[ins - 1];
                            actCol[ins] = actCol[ins - 1];
                            actVal[ins] = actVal[ins - 1];
                            ins--;
                        }
                        actPri[ins] = pri;
                        actCol[ins] = colA[k];
                        actVal[ins] = -rk;
                    }
                }
                if (infeasible) continue;
                if (key.separable) {
                    int lim = countA < scanned ? countA : scanned;
                    scanPinnedRange(0, lim, 1, scanned, win, false, 0.0, 0.0, 0.0, sorted,
                            actCol, actVal, actCnt, objCol, rObj, order, ib, width, top);
                } else {
                    if (doDown) {
                        scanPinnedRange(pos - 1, -1, -1, scanned, win, true, floor, lossBelow, target, sorted,
                                actCol, actVal, actCnt, objCol, rObj, order, ib, width, top);
                    }
                    if (doUp) {
                        scanPinnedRange(pos, countA, 1, scanned, win, true, floor, lossAbove, target, sorted,
                                actCol, actVal, actCnt, objCol, rObj, order, ib, width, top);
                    }
                }
                continue;
            }
            boolean infeasible = false;
            for (int k = 0; k < pEnd; k++) {
                double rk = sumsB[offB + perm[k]];
                if (minA[k] + rk > 0.0) {
                    infeasible = true;
                    break;
                }
                rowB[k] = rk;
            }
            if (infeasible) continue;
            double minLoX = txLo;
            double maxHiX = txHi;
            for (int k = pEnd; k < xpEnd; k++) {
                double rk = sumsB[offB + perm[k]] * qp[k];
                double hi = maxA[k] + rk;
                if (hi < minLoX) {
                    infeasible = true;
                    break;
                }
                if (hi < maxHiX) maxHiX = hi;
                rowB[k] = rk;
            }
            if (infeasible) continue;
            for (int k = xpEnd; k < xnEnd; k++) {
                double rk = sumsB[offB + perm[k]] * qp[k];
                double lo = minA[k] + rk;
                if (lo > maxHiX) {
                    infeasible = true;
                    break;
                }
                if (lo > minLoX) minLoX = lo;
                rowB[k] = rk;
            }
            if (infeasible || minLoX > maxHiX) continue;
            double minLoZ = tzLo;
            double maxHiZ = tzHi;
            for (int k = xnEnd; k < zpEnd; k++) {
                double rk = sumsB[offB + perm[k]] * qp[k];
                double hi = maxA[k] + rk;
                if (hi < minLoZ) {
                    infeasible = true;
                    break;
                }
                if (hi < maxHiZ) maxHiZ = hi;
                rowB[k] = rk;
            }
            if (infeasible) continue;
            for (int k = zpEnd; k < width; k++) {
                double rk = sumsB[offB + perm[k]] * qp[k];
                double lo = minA[k] + rk;
                if (lo > maxHiZ) {
                    infeasible = true;
                    break;
                }
                if (lo > minLoZ) minLoZ = lo;
                rowB[k] = rk;
            }
            if (infeasible || minLoZ > maxHiZ) continue;
            double objBound = minObjA + rObj
                    + (opx > 0.0 ? opx * minLoX : opx < 0.0 ? opx * maxHiX : 0.0)
                    + (opz > 0.0 ? opz * minLoZ : opz < 0.0 ? opz * maxHiZ : 0.0);
            if (objBound >= worst) continue;
            rowB[width] = rObj;
            if (key.separable) {
                int lim = countA < scanned ? countA : scanned;
                scanFreeRange(0, lim, 1, scanned, win, false, 0.0, 0.0, 0.0, sorted,
                        sortedSumsA, rowB, order, ib, width, stride, top);
            } else {
                if (doDown) {
                    scanFreeRange(pos - 1, -1, -1, scanned, win, true, floor, lossBelow, target, sorted,
                            sortedSumsA, rowB, order, ib, width, stride, top);
                }
                if (doUp) {
                    scanFreeRange(pos, countA, 1, scanned, win, true, floor, lossAbove, target, sorted,
                            sortedSumsA, rowB, order, ib, width, stride, top);
                }
            }
        }
        SolveClock.charge(SolveClock.POLISH, top.units);
        top.units = 0L;
    }

    private void scanPinnedRange(int start, int end, int step, int maxSteps, int win, boolean useKey,
                                 double floor, double loss, double target, double[] sorted,
                                 double[][] actCol, double[] actVal, int actCnt,
                                 double[] objCol, double rObj, int[] order, int ib, int width, TopBuf top) {
        double worst = top.worst;
        boolean down = step < 0;
        double invLoss = useKey && loss > 0.0 ? 1.0 / loss : 0.0;
        double keyLim = invLoss > 0.0 && worst < Double.POSITIVE_INFINITY
                ? (down ? target - (worst - floor) * invLoss : target + (worst - floor) * invLoss)
                : (down ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY);
        int steps = 0;
        int fits = 0;
        if (actCnt == 0) {
            for (int i = start; i != end && steps < maxSteps && fits < win; i += step) {
                if (down ? sorted[i] < keyLim : sorted[i] > keyLim) break;
                steps++;
                double score = objCol[i] + rObj;
                if (score < worst) {
                    top.insert(score, order[i], ib);
                    worst = top.worst;
                    if (invLoss > 0.0 && worst < Double.POSITIVE_INFINITY) {
                        keyLim = down ? target - (worst - floor) * invLoss : target + (worst - floor) * invLoss;
                    }
                }
                fits++;
            }
        } else if (actCnt == 1) {
            double[] c0 = actCol[0];
            double l0 = actVal[0];
            for (int i = start; i != end && steps < maxSteps && fits < win; i += step) {
                if (down ? sorted[i] < keyLim : sorted[i] > keyLim) break;
                steps++;
                if (c0[i] > l0) continue;
                double score = objCol[i] + rObj;
                if (score < worst) {
                    top.insert(score, order[i], ib);
                    worst = top.worst;
                    if (invLoss > 0.0 && worst < Double.POSITIVE_INFINITY) {
                        keyLim = down ? target - (worst - floor) * invLoss : target + (worst - floor) * invLoss;
                    }
                }
                fits++;
            }
        } else if (actCnt == 2) {
            double[] c0 = actCol[0];
            double l0 = actVal[0];
            double[] c1 = actCol[1];
            double l1 = actVal[1];
            for (int i = start; i != end && steps < maxSteps && fits < win; i += step) {
                if (down ? sorted[i] < keyLim : sorted[i] > keyLim) break;
                steps++;
                if (c0[i] > l0 || c1[i] > l1) continue;
                double score = objCol[i] + rObj;
                if (score < worst) {
                    top.insert(score, order[i], ib);
                    worst = top.worst;
                    if (invLoss > 0.0 && worst < Double.POSITIVE_INFINITY) {
                        keyLim = down ? target - (worst - floor) * invLoss : target + (worst - floor) * invLoss;
                    }
                }
                fits++;
            }
        } else {
            double[] c0 = actCol[0];
            double l0 = actVal[0];
            double[] c1 = actCol[1];
            double l1 = actVal[1];
            outer:
            for (int i = start; i != end && steps < maxSteps && fits < win; i += step) {
                if (down ? sorted[i] < keyLim : sorted[i] > keyLim) break;
                steps++;
                if (c0[i] > l0 || c1[i] > l1) continue;
                for (int k = 2; k < actCnt; k++) {
                    if (actCol[k][i] > actVal[k]) continue outer;
                }
                double score = objCol[i] + rObj;
                if (score < worst) {
                    top.insert(score, order[i], ib);
                    worst = top.worst;
                    if (invLoss > 0.0 && worst < Double.POSITIVE_INFINITY) {
                        keyLim = down ? target - (worst - floor) * invLoss : target + (worst - floor) * invLoss;
                    }
                }
                fits++;
            }
        }
        top.units += (long) steps * (width + 1);
    }

    private void scanFreeRange(int start, int end, int step, int maxSteps, int win, boolean useKey,
                               double floor, double loss, double target, double[] sorted,
                               double[] sumsA, double[] rowB, int[] order, int ib, int width, int stride, TopBuf top) {
        double worst = top.worst;
        boolean down = step < 0;
        double invLoss = useKey && loss > 0.0 ? 1.0 / loss : 0.0;
        double keyLim = invLoss > 0.0 && worst < Double.POSITIVE_INFINITY
                ? (down ? target - (worst - floor) * invLoss : target + (worst - floor) * invLoss)
                : (down ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY);
        int pEnd = this.plainEnd;
        int xpEnd = this.xPosEnd;
        int xnEnd = this.xNegEnd;
        int zpEnd = this.zPosEnd;
        double xLo = txLo;
        double xHi = txHi;
        double zLo = tzLo;
        double zHi = tzHi;
        double opx = m.opx;
        double opz = m.opz;
        double rObj = rowB[width];
        int steps = 0;
        int fits = 0;
        outer:
        for (int i = start; i != end && steps < maxSteps && fits < win; i += step) {
            if (down ? sorted[i] < keyLim : sorted[i] > keyLim) break;
            steps++;
            int offA = i * stride;
            for (int k = 0; k < pEnd; k++) {
                if (sumsA[offA + k] + rowB[k] > 0.0) continue outer;
            }
            double loX = xLo;
            double hiX = xHi;
            for (int k = pEnd; k < xpEnd; k++) {
                double lim = sumsA[offA + k] + rowB[k];
                if (lim < hiX) {
                    if (lim < loX) continue outer;
                    hiX = lim;
                }
            }
            for (int k = xpEnd; k < xnEnd; k++) {
                double lim = sumsA[offA + k] + rowB[k];
                if (lim > loX) {
                    if (lim > hiX) continue outer;
                    loX = lim;
                }
            }
            double loZ = zLo;
            double hiZ = zHi;
            for (int k = xnEnd; k < zpEnd; k++) {
                double lim = sumsA[offA + k] + rowB[k];
                if (lim < hiZ) {
                    if (lim < loZ) continue outer;
                    hiZ = lim;
                }
            }
            for (int k = zpEnd; k < width; k++) {
                double lim = sumsA[offA + k] + rowB[k];
                if (lim > loZ) {
                    if (lim > hiZ) continue outer;
                    loZ = lim;
                }
            }
            double tx = opx > 0.0 ? loX : opx < 0.0 ? hiX : 0.5 * (loX + hiX);
            double tz = opz > 0.0 ? loZ : opz < 0.0 ? hiZ : 0.5 * (loZ + hiZ);
            double score = sumsA[offA + width] + rObj + opx * tx + opz * tz;
            if (score < worst) {
                top.insert(score, order[i], ib);
                worst = top.worst;
                if (invLoss > 0.0 && worst < Double.POSITIVE_INFINITY) {
                    keyLim = down ? target - (worst - floor) * invLoss : target + (worst - floor) * invLoss;
                }
            }
            fits++;
        }
        top.units += (long) steps * (width + 1);
    }

    private static ForwardPath newPath(int n) {
        int len = n + 1;
        return new ForwardPath(new double[len], new double[len], new double[len],
                new double[len], new double[len], new double[len]);
    }

    private static void copyPrefix(ForwardPath src, ForwardPath dst, int upTo) {
        int len = upTo + 1;
        System.arraycopy(src.posX, 0, dst.posX, 0, len);
        System.arraycopy(src.posY, 0, dst.posY, 0, len);
        System.arraycopy(src.posZ, 0, dst.posZ, 0, len);
        System.arraycopy(src.velX, 0, dst.velX, 0, len);
        System.arraycopy(src.velY, 0, dst.velY, 0, len);
        System.arraycopy(src.velZ, 0, dst.velZ, 0, len);
    }

    private static void sortByKey(int[] order, int[] tmp, double[] key, int lo, int hi) {
        int len = hi - lo;
        if (len <= 16) {
            for (int i = lo + 1; i < hi; i++) {
                int idx = order[i];
                double kv = key[idx];
                int j = i - 1;
                while (j >= lo && Double.compare(key[order[j]], kv) > 0) {
                    order[j + 1] = order[j];
                    j--;
                }
                order[j + 1] = idx;
            }
            return;
        }
        int mid = (lo + hi) >>> 1;
        sortByKey(order, tmp, key, lo, mid);
        sortByKey(order, tmp, key, mid, hi);
        if (Double.compare(key[order[mid - 1]], key[order[mid]]) <= 0) return;
        int i = lo;
        int j = mid;
        int k = lo;
        while (i < mid && j < hi) {
            if (Double.compare(key[order[i]], key[order[j]]) <= 0) tmp[k++] = order[i++];
            else tmp[k++] = order[j++];
        }
        while (i < mid) tmp[k++] = order[i++];
        while (j < hi) tmp[k++] = order[j++];
        System.arraycopy(tmp, lo, order, lo, len);
    }
}

package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ShapeSmooth {

    public enum Norm {
        L1(1.0),
        L2(2.0),
        LOG(0.0);

        final double power;

        Norm(double power) {
            this.power = power;
        }
    }

    public static final class Weights {
        public final Norm norm;
        public final double travel;
        public final double accel;
        public final double jerk;
        public final double heading;

        public Weights(Norm norm, double travel, double accel, double jerk, double heading) {
            this.norm = norm;
            this.travel = travel;
            this.accel = accel;
            this.jerk = jerk;
            this.heading = heading;
        }
    }

    public static final int MAX_ITERATIONS = 60;
    public static final double WALL_MARGIN = 1.0e-4;

    private static final double EPS_DEG = 0.5;
    private static final double HEADING_SCALE = 100.0;
    private static final double MULTIPLIER_CAP = 1.0e7;
    private static final double REPAIR_DAMPING = 1.0e-3;
    private static final double REPAIR_MIN_SCALE = 1.0 / 16.0;
    private static final int REPAIR_ROUNDS = 6;
    private static final double REPAIR_SHRINK = 0.5;
    private static final int RESTORE_ROUNDS = 60;
    private static final double RESTORE_SHRINK = 0.9;
    private static final double RIGID_OWN_WEIGHT = 0.05;
    private static final double RIGID_MAX_STEP_DEG = 8.0;
    private static final int STEP_TRIES = 5;
    private static final int LINE_STEPS = 5;
    private static final double LINE_SHRINK = 0.4;
    private static final double MIN_GAIN = 1.0e-4;
    private static final double[] D1 = {1.0, -1.0};
    private static final double[] D2 = {1.0, -2.0, 1.0};
    private static final double[] D3 = {1.0, -3.0, 3.0, -1.0};

    private final ExactJumpModel exact;
    private final JumpPhysicsInputs sc;
    private final ExactJumpModel.Plan plan;
    private final JumpConstraintCompiler.Compiled compiled;
    private final JumpLinearModel lin;
    private final List<JumpConstraint> rows = new ArrayList<>();
    private final List<JumpLinearModel.Wall> walls = new ArrayList<>();
    private final double[][] wallCoefs;
    private final int[] wallAxis;
    private final double[] wallSign;
    private final boolean[] wallEq;
    private final int[] wallFreeLim;
    private final int[] wallMaxTick;
    private final int n;
    private final double anchor;
    private final int[] free;
    private final int[] slot;

    public ShapeSmooth(ExactJumpModel exact, JumpSpec spec) {
        this.exact = exact;
        this.sc = spec.asScenario();
        this.plan = exact.compilePlan(sc);
        this.compiled = JumpConstraintCompiler.compile(spec);
        this.lin = new JumpLinearModel(sc);
        this.n = sc.numTicks;
        this.anchor = sc.startYaw;
        for (JumpConstraint c : spec.constraints) {
            if (c.mode != JumpConstraint.Mode.X && c.mode != JumpConstraint.Mode.Z) {
                continue;
            }
            JumpLinearModel.Wall wall = lin.compileWall(c, 0.0, null);
            if (wall == null) {
                continue;
            }
            rows.add(c);
            walls.add(wall);
        }
        boolean[] held = DeWiggle.heldByFacing(n, spec);
        FacingPrefold pre = FacingPrefold.analyze(spec.constraints, lin);
        if (pre != null && !pre.isIdentity()) {
            for (int t = 0; t < n; t++) {
                held[t] |= pre.varIndex(t) < 0;
            }
        }
        int count = 0;
        int[] idx = new int[n];
        slot = new int[n];
        Arrays.fill(slot, -1);
        for (int t = 0; t < n; t++) {
            if (!held[t]) {
                slot[t] = count;
                idx[count++] = t;
            }
        }
        free = Arrays.copyOf(idx, count);
        int m = rows.size();
        wallCoefs = new double[m][];
        wallAxis = new int[m];
        wallSign = new double[m];
        wallEq = new boolean[m];
        wallFreeLim = new int[m];
        wallMaxTick = new int[m];
        for (int i = 0; i < m; i++) {
            JumpConstraint c = rows.get(i);
            JumpLinearModel.Wall w = walls.get(i);
            wallCoefs[i] = w.coef;
            wallAxis[i] = w.axis;
            wallEq[i] = c.cmp == JumpConstraint.Cmp.EQ;
            wallSign[i] = wallEq[i] ? -1.0 : 1.0;
            int maxT = c.t1;
            if (c.t2 != null && c.t2 > maxT) {
                maxT = c.t2;
            }
            wallMaxTick[i] = maxT;
            int lim = free.length;
            while (lim > 0 && free[lim - 1] >= maxT) {
                lim--;
            }
            wallFreeLim[i] = lim;
        }
    }

    public double[] unwrap(double[] absWrapped) {
        double[] u = new double[n];
        double prev = anchor;
        for (int t = 0; t < n; t++) {
            prev += Angles.wrapDelta(absWrapped[t] - prev);
            u[t] = prev;
        }
        return u;
    }

    private ForwardPath allocPath() {
        int n1 = n + 1;
        double[] px = new double[n1];
        double[] py = new double[n1];
        double[] pz = new double[n1];
        double[] vx = new double[n1];
        double[] vy = new double[n1];
        double[] vz = new double[n1];
        px[0] = sc.startPos.x;
        py[0] = sc.startPos.y;
        pz[0] = sc.startPos.z;
        vx[0] = sc.initialVelocity.x;
        vy[0] = sc.initialVelocity.y;
        vz[0] = sc.initialVelocity.z;
        return new ForwardPath(px, py, pz, vx, vy, vz);
    }

    private ForwardPath evalUnwrapped(double[] unwrapped, double[] wrappedBuf, double[] gfBuf) {
        for (int t = 0; t < n; t++) {
            wrappedBuf[t] = Angles.wrap(unwrapped[t]);
        }
        sc.toGameFacingsInto(wrappedBuf, 0, n, gfBuf, sc.startYaw, (double) sc.startYaw);
        ForwardPath p = allocPath();
        exact.stepRange(plan, gfBuf, 0, p);
        return p;
    }

    private double evalInto(double[] unwrapped, double[] wrappedBuf, double[] gfBuf, ForwardPath path) {
        for (int t = 0; t < n; t++) {
            wrappedBuf[t] = Angles.wrap(unwrapped[t]);
        }
        sc.toGameFacingsInto(wrappedBuf, 0, n, gfBuf, sc.startYaw, (double) sc.startYaw);
        exact.stepRange(plan, gfBuf, 0, path);
        return compiled.maxViolation(gfBuf, path);
    }

    public ForwardPath path(double[] unwrapped) {
        return evalUnwrapped(unwrapped, new double[n], new double[n]);
    }

    public boolean feasible(double[] absWrapped) {
        double[] wrapped = new double[n];
        for (int t = 0; t < n; t++) {
            wrapped[t] = Angles.wrap(absWrapped[t]);
        }
        double[] gf = new double[n];
        sc.toGameFacingsInto(wrapped, 0, n, gf, sc.startYaw, (double) sc.startYaw);
        ForwardPath p = allocPath();
        exact.stepRange(plan, gf, 0, p);
        return compiled.maxViolation(gf, p) <= 0.0;
    }

    WatchScore evalFeasibleScore(double[] absWrapped) {
        double[] wrapped = new double[n];
        for (int t = 0; t < n; t++) {
            wrapped[t] = Angles.wrap(absWrapped[t]);
        }
        double[] gf = new double[n];
        sc.toGameFacingsInto(wrapped, 0, n, gf, sc.startYaw, (double) sc.startYaw);
        ForwardPath p = allocPath();
        exact.stepRange(plan, gf, 0, p);
        if (compiled.maxViolation(gf, p) > 0.0) {
            return null;
        }
        return WatchScore.of(anchor, wrapped, p);
    }

    private static final double CLIFF_EPS = 2.0e-5;
    private static final double CLIFF_HOLD_BAND = 1.0e-3;
    private static final int MAX_GUARD_RETRIES = 4;
    private static final int WALL_CACHE_SIZE = 8;

    private final class WallCache {
        final double thr = exact.inertiaThreshold();
        final boolean perAxis = exact.perAxisInertia();
        final boolean[] zx = new boolean[n];
        final boolean[] zz = new boolean[n];
        final boolean[][] keysX = new boolean[WALL_CACHE_SIZE][];
        final boolean[][] keysZ = new boolean[WALL_CACHE_SIZE][];
        final JumpLinearModel[] lins = new JumpLinearModel[WALL_CACHE_SIZE];
        final double[][][] coefs = new double[WALL_CACHE_SIZE][][];
        int count;
        int next;
        JumpLinearModel curLin = lin;
        double[][] curCoefs = wallCoefs;

        boolean resolve(ForwardPath p) {
            if (thr <= 0.0) {
                curLin = lin;
                curCoefs = wallCoefs;
                return false;
            }
            boolean any = extractZeroing(p, n, thr, perAxis, zx, zz);
            if (!any) {
                curLin = lin;
                curCoefs = wallCoefs;
                return false;
            }
            for (int c = 0; c < count; c++) {
                if (Arrays.equals(zx, keysX[c]) && Arrays.equals(zz, keysZ[c])) {
                    curLin = lins[c];
                    curCoefs = coefs[c];
                    return true;
                }
            }
            int idx = count < WALL_CACHE_SIZE ? count++ : next;
            next = (idx + 1) % WALL_CACHE_SIZE;
            boolean[] zxc = zx.clone();
            boolean[] zzc = zz.clone();
            JumpLinearModel patLin = lin.withPattern(zxc, zzc);
            int fzX = firstTrue(zxc);
            int fzZ = firstTrue(zzc);
            int m = rows.size();
            double[][] patCoefs = new double[m][];
            for (int i = 0; i < m; i++) {
                int fz = wallAxis[i] == 0 ? fzX : fzZ;
                if (wallMaxTick[i] <= fz) {
                    patCoefs[i] = wallCoefs[i];
                } else {
                    JumpLinearModel.Wall w = patLin.compileWall(rows.get(i), 0.0, null);
                    patCoefs[i] = w != null ? w.coef : null;
                }
            }
            keysX[idx] = zxc;
            keysZ[idx] = zzc;
            lins[idx] = patLin;
            coefs[idx] = patCoefs;
            curLin = patLin;
            curCoefs = patCoefs;
            return true;
        }
    }

    private static int firstTrue(boolean[] a) {
        for (int i = 0; i < a.length; i++) {
            if (a[i]) {
                return i;
            }
        }
        return a.length;
    }

    static boolean extractZeroing(ForwardPath fp, int n, double thr, boolean perAxis,
                                  boolean[] zx, boolean[] zz) {
        boolean any = false;
        if (perAxis) {
            for (int t = 0; t < n; t++) {
                boolean x = Math.abs(fp.velX[t]) < thr;
                boolean z = Math.abs(fp.velZ[t]) < thr;
                zx[t] = x;
                zz[t] = z;
                any |= x | z;
            }
        } else {
            double thrSq = thr * thr;
            for (int t = 0; t < n; t++) {
                double vx = fp.velX[t];
                double vz = fp.velZ[t];
                boolean z = vx * vx + vz * vz < thrSq;
                zx[t] = z;
                zz[t] = z;
                any |= z;
            }
        }
        return any;
    }

    public double[] run(double[] seedAbsWrapped, Weights w, long deadlineNanos, AtomicBoolean cancel) {
        return run(seedAbsWrapped, w, MAX_ITERATIONS, deadlineNanos, cancel);
    }

    double[] run(double[] seedAbsWrapped, Weights w, int maxIterations, long deadlineNanos, AtomicBoolean cancel) {
        double[] seed = Angles.wrapAll(seedAbsWrapped.clone());
        if (free.length == 0 || seed.length != n) {
            return seed;
        }
        double[] u = unwrap(seed);
        double[] wrappedBuf = new double[n];
        double[] gfBuf = new double[n];
        double[] curGf = new double[n];
        double[] accGf = new double[n];
        double[] nextBuf = new double[n];
        ForwardPath p = evalUnwrapped(u, wrappedBuf, curGf);
        if (compiled.maxViolation(curGf, p) > 0.0) {
            return seed;
        }
        HeadingBand band = w.heading > 0.0 ? HeadingBand.of(p, u) : null;
        double cur = cost(u, w, band);
        double damping = 1.0e-3;
        double[][] h = new double[free.length][BandQp.BAND + 1];
        double[] g = new double[free.length];
        double[] zero = new double[free.length];
        double[] ux = new double[n];
        double[] uz = new double[n];
        double[] iterUx = new double[n];
        double[] iterUz = new double[n];
        double[][] iterRowPool = new double[rows.size() * 2][free.length];
        double[][] repairRowPool = new double[rows.size() * 2][free.length];
        double[] iterResBuf = new double[rows.size()];
        double[] repairResBuf = new double[rows.size()];
        List<double[]> baseA = new ArrayList<>(rows.size() * 2);
        List<Double> baseB = new ArrayList<>(rows.size() * 2);
        List<double[]> repairA = new ArrayList<>(rows.size() * 2);
        List<Double> repairB = new ArrayList<>(rows.size() * 2);
        ForwardPath repairPath = allocPath();
        ForwardPath repairTryPath = allocPath();
        WallCache cache = new WallCache();
        boolean[] curZx = new boolean[n];
        boolean[] curZz = new boolean[n];
        boolean[] rawZx = new boolean[n];
        boolean[] rawZz = new boolean[n];
        boolean[] guardX = new boolean[n];
        boolean[] guardZ = new boolean[n];
        ForwardPath rawCandPath = cache.thr > 0.0 ? allocPath() : null;
        boolean hasGuards = false;
        for (int it = 0; it < maxIterations; it++) {
            if (stopped(deadlineNanos, cancel)) {
                break;
            }
            if (hasGuards && cache.thr > 0.0) {
                hasGuards = pruneGuards(p, cache.thr, cache.perAxis, guardX, guardZ);
            }
            residualsInto(p, iterResBuf);
            cache.resolve(p);
            System.arraycopy(cache.zx, 0, curZx, 0, n);
            System.arraycopy(cache.zz, 0, curZz, 0, n);
            JumpLinearModel iterLin = cache.curLin;
            double[][] iterCoefs = cache.curCoefs;
            baseA.clear();
            baseB.clear();
            buildWallRows(curGf, iterResBuf, iterLin, iterCoefs, iterRowPool, baseA, baseB, false, iterUx, iterUz);
            for (int i = 0; i < free.length; i++) {
                Arrays.fill(h[i], 0.0);
                g[i] = 0.0;
            }
            assemble(u, w, band, h, g);
            BandQp.Factor factor = null;
            double factorDamping = Double.NaN;
            BandQp.Factor repairFactor = null;
            double[] accepted = null;
            ForwardPath acceptedPath = null;
            HeadingBand acceptedBand = null;
            double acceptedCost = Double.NaN;
            int guardRetries = 0;
            List<double[]> a = baseA;
            List<Double> b = baseB;
            boolean rowsDirty = hasGuards;
            for (int tries = 0; tries < STEP_TRIES && accepted == null; ) {
                if (stopped(deadlineNanos, cancel)) {
                    break;
                }
                if (rowsDirty) {
                    if (hasGuards) {
                        a = new ArrayList<>(baseA);
                        b = new ArrayList<>(baseB);
                        addCliffGuardRows(iterLin, p, curZx, curZz, guardX, guardZ, iterUx, iterUz, a, b);
                    } else {
                        a = baseA;
                        b = baseB;
                    }
                    rowsDirty = false;
                }
                if (factor == null || damping != factorDamping) {
                    factor = BandQp.factor(h, damping);
                    factorDamping = damping;
                    if (damping >= REPAIR_DAMPING) {
                        repairFactor = factor;
                    } else if (repairFactor == null) {
                        repairFactor = BandQp.factor(h, REPAIR_DAMPING);
                    }
                }
                double[] step = BandQp.solve(factor, g, a, b, MULTIPLIER_CAP);
                double alpha = 1.0;
                int firstFlipX = -1;
                int firstFlipZ = -1;
                for (int ls = 0; ls < LINE_STEPS && accepted == null; ls++) {
                    if (stopped(deadlineNanos, cancel)) {
                        break;
                    }
                    double[] cand = u.clone();
                    for (int i = 0; i < free.length; i++) {
                        cand[free[i]] += alpha * step[i];
                    }
                    alpha *= LINE_SHRINK;
                    ForwardPath[] outPath = new ForwardPath[1];
                    cand = repair(cand, repairFactor, REPAIR_ROUNDS, REPAIR_SHRINK, zero, wrappedBuf, gfBuf, ux, uz,
                            nextBuf, repairRowPool, repairResBuf, repairA, repairB, repairPath, repairTryPath, outPath,
                            cache, hasGuards ? guardX : null, hasGuards ? guardZ : null, rawCandPath);
                    if (cand == null) {
                        if (rawCandPath != null) {
                            extractZeroing(rawCandPath, n, cache.thr, cache.perAxis, rawZx, rawZz);
                            int fx = -1;
                            int fz = -1;
                            if (cache.perAxis) {
                                for (int t = 1; t < n; t++) {
                                    if (fx < 0 && rawZx[t] != curZx[t] && !guardX[t]) fx = t;
                                    if (fz < 0 && rawZz[t] != curZz[t] && !guardZ[t]) fz = t;
                                }
                            } else {
                                for (int t = 1; t < n; t++) {
                                    if (fx < 0 && rawZx[t] != curZx[t] && !guardX[t]) fx = t;
                                }
                            }
                            if (fx >= 0) firstFlipX = fx;
                            if (fz >= 0) firstFlipZ = fz;
                        }
                        continue;
                    }
                    ForwardPath cp = outPath[0];
                    HeadingBand cb = w.heading > 0.0 ? HeadingBand.of(cp, cand) : null;
                    double cc = cost(cand, w, cb);
                    if (cc < cur - 1.0e-9) {
                        accepted = cand;
                        acceptedPath = cp;
                        acceptedBand = cb;
                        acceptedCost = cc;
                        System.arraycopy(gfBuf, 0, accGf, 0, n);
                        if (cp == repairPath) {
                            repairPath = allocPath();
                        } else {
                            repairTryPath = allocPath();
                        }
                    }
                }
                if (accepted == null) {
                    boolean added = false;
                    if (firstFlipX >= 0) {
                        guardX[firstFlipX] = true;
                        added = true;
                    }
                    if (firstFlipZ >= 0) {
                        guardZ[firstFlipZ] = true;
                        added = true;
                    }
                    if (added && guardRetries < MAX_GUARD_RETRIES) {
                        hasGuards = true;
                        rowsDirty = true;
                        guardRetries++;
                    } else {
                        damping *= 6.0;
                        tries++;
                    }
                }
            }
            if (accepted == null) {
                break;
            }
            double gain = cur - acceptedCost;
            u = accepted;
            p = acceptedPath;
            band = acceptedBand;
            cur = acceptedCost;
            double[] tmpGf = curGf;
            curGf = accGf;
            accGf = tmpGf;
            damping = Math.max(1.0e-6, damping / 3.0);
            if (gain < MIN_GAIN * Math.max(1.0, cur)) {
                break;
            }
        }
        return Angles.wrapAll(u.clone());
    }

    private boolean pruneGuards(ForwardPath p, double thr, boolean perAxis, boolean[] guardX, boolean[] guardZ) {
        boolean any = false;
        if (perAxis) {
            for (int t = 1; t < n; t++) {
                if (guardX[t]) {
                    if (Math.abs(Math.abs(p.velX[t]) - thr) > CLIFF_HOLD_BAND) {
                        guardX[t] = false;
                    } else {
                        any = true;
                    }
                }
                if (guardZ[t]) {
                    if (Math.abs(Math.abs(p.velZ[t]) - thr) > CLIFF_HOLD_BAND) {
                        guardZ[t] = false;
                    } else {
                        any = true;
                    }
                }
            }
        } else {
            for (int t = 1; t < n; t++) {
                if (guardX[t]) {
                    double r = StrictMath.hypot(p.velX[t], p.velZ[t]);
                    if (Math.abs(r - thr) > CLIFF_HOLD_BAND) {
                        guardX[t] = false;
                    } else {
                        any = true;
                    }
                }
            }
        }
        return any;
    }

    public double[] restore(double[] seedAbsWrapped, Weights w) {
        double[] seed = Angles.wrapAll(seedAbsWrapped.clone());
        if (seed.length != n) {
            return null;
        }
        double[] u = unwrap(seed);
        double[] wrappedBuf = new double[n];
        double[] gfBuf = new double[n];
        ForwardPath p = allocPath();
        if (free.length == 0) {
            return evalInto(u, wrappedBuf, gfBuf, p) <= 0.0 ? seed : null;
        }
        HeadingBand band = w.heading > 0.0 ? HeadingBand.of(evalUnwrapped(u, wrappedBuf, gfBuf), u) : null;
        double[][] h = new double[free.length][BandQp.BAND + 1];
        double[] g = new double[free.length];
        assemble(u, w, band, h, g);
        double[] out = repair(u, BandQp.factor(h, REPAIR_DAMPING), RESTORE_ROUNDS, RESTORE_SHRINK,
                new double[free.length], wrappedBuf, gfBuf, new double[n], new double[n], new double[n],
                new double[rows.size() * 2][free.length], new double[rows.size()], new ArrayList<>(rows.size() * 2),
                new ArrayList<>(rows.size() * 2), p, allocPath(), null, new WallCache(), null, null, null);
        return out == null ? null : Angles.wrapAll(out);
    }

    private static boolean stopped(long deadlineNanos, AtomicBoolean cancel) {
        if (cancel != null && cancel.get()) {
            return true;
        }
        return deadlineNanos != 0L && System.nanoTime() >= deadlineNanos;
    }

    public double[] restoreRigid(double[] seedAbsWrapped, int[] group, int groups) {
        double[] seed = Angles.wrapAll(seedAbsWrapped.clone());
        if (seed.length != n || group.length != n) {
            return null;
        }
        double[] cand = unwrap(seed);
        double[] wrappedBuf = new double[n];
        double[] gfBuf = new double[n];
        double[] ux = new double[n];
        double[] uz = new double[n];
        double[] nextBuf = new double[n];
        ForwardPath curPath = allocPath();
        ForwardPath tryPath = allocPath();
        double viol = evalInto(cand, wrappedBuf, gfBuf, curPath);
        if (viol <= 0.0) {
            return seed;
        }
        if (groups == 0) {
            return null;
        }
        double[][] h = new double[groups][BandQp.BAND + 1];
        for (int g = 0; g < groups; g++) {
            h[g][0] = (g + 1 < groups ? 2.0 : 1.0) + RIGID_OWN_WEIGHT;
            if (g >= 1) {
                h[g][1] = -1.0;
            }
        }
        BandQp.Factor factor = BandQp.factor(h, 0.0);
        double[] zero = new double[groups];
        double[][] rowPool = new double[rows.size() * 2][free.length];
        double[] resBuf = new double[rows.size()];
        List<double[]> a = new ArrayList<>(rows.size() * 2);
        List<Double> b = new ArrayList<>(rows.size() * 2);
        WallCache cache = new WallCache();
        for (int round = 0; round < RESTORE_ROUNDS && viol > 0.0; round++) {
            residualsInto(curPath, resBuf);
            cache.resolve(curPath);
            a.clear();
            b.clear();
            buildWallRows(gfBuf, resBuf, cache.curLin, cache.curCoefs, rowPool, a, b, true, ux, uz);
            List<double[]> reduced = new ArrayList<>();
            List<Double> bounds = new ArrayList<>();
            for (int i = 0; i < a.size(); i++) {
                double[] row = new double[groups];
                boolean any = false;
                double[] ai = a.get(i);
                for (int k = 0; k < free.length; k++) {
                    int g = group[free[k]];
                    if (g >= 0 && ai[k] != 0.0) {
                        row[g] += ai[k];
                        any = true;
                    }
                }
                if (any) {
                    reduced.add(row);
                    bounds.add(b.get(i));
                }
            }
            double[] step = BandQp.solve(factor, zero, reduced, bounds, MULTIPLIER_CAP);
            double longest = 0.0;
            for (double v : step) {
                longest = Math.max(longest, Math.abs(v));
            }
            double trust = longest > RIGID_MAX_STEP_DEG ? RIGID_MAX_STEP_DEG / longest : 1.0;
            boolean stepped = false;
            for (double scale = trust; scale >= trust * REPAIR_MIN_SCALE; scale *= 0.5) {
                System.arraycopy(cand, 0, nextBuf, 0, n);
                for (int t = 0; t < n; t++) {
                    if (group[t] >= 0 && slot[t] >= 0) {
                        nextBuf[t] += scale * step[group[t]];
                    }
                }
                double nv = evalInto(nextBuf, wrappedBuf, gfBuf, tryPath);
                if (nv <= 0.0 || nv < RESTORE_SHRINK * viol) {
                    double[] tmpU = cand;
                    cand = nextBuf;
                    nextBuf = tmpU;
                    viol = nv;
                    ForwardPath tmp = curPath;
                    curPath = tryPath;
                    tryPath = tmp;
                    stepped = true;
                    break;
                }
            }
            if (!stepped) {
                break;
            }
        }
        return viol <= 0.0 ? Angles.wrapAll(cand) : null;
    }

    private double[] repair(double[] candidate, BandQp.Factor factor, int rounds, double shrink, double[] zero,
                            double[] wrappedBuf, double[] gfBuf, double[] ux, double[] uz, double[] nextBuf,
                            double[][] rowPool, double[] resBuf, List<double[]> a, List<Double> b,
                            ForwardPath curPath, ForwardPath tryPath, ForwardPath[] pathOut, WallCache cache,
                            boolean[] guardX, boolean[] guardZ, ForwardPath rawOut) {
        double[] cand = candidate;
        double viol = evalInto(cand, wrappedBuf, gfBuf, curPath);
        if (rawOut != null && viol > 0.0) {
            System.arraycopy(curPath.velX, 0, rawOut.velX, 0, n);
            System.arraycopy(curPath.velZ, 0, rawOut.velZ, 0, n);
        }
        for (int round = 0; round < rounds && viol > 0.0; round++) {
            residualsInto(curPath, resBuf);
            cache.resolve(curPath);
            a.clear();
            b.clear();
            buildWallRows(gfBuf, resBuf, cache.curLin, cache.curCoefs, rowPool, a, b, true, ux, uz);
            if (guardX != null) {
                addCliffGuardRows(cache.curLin, curPath, cache.zx, cache.zz, guardX, guardZ, ux, uz, a, b);
            }
            double[] step = BandQp.solve(factor, zero, a, b, MULTIPLIER_CAP);
            boolean stepped = false;
            for (double scale = 1.0; scale >= REPAIR_MIN_SCALE; scale *= 0.5) {
                System.arraycopy(cand, 0, nextBuf, 0, n);
                for (int i = 0; i < free.length; i++) {
                    nextBuf[free[i]] += scale * step[i];
                }
                double nv = evalInto(nextBuf, wrappedBuf, gfBuf, tryPath);
                if (nv <= 0.0 || nv < shrink * viol) {
                    System.arraycopy(nextBuf, 0, cand, 0, n);
                    viol = nv;
                    ForwardPath tmp = curPath;
                    curPath = tryPath;
                    tryPath = tmp;
                    stepped = true;
                    break;
                }
            }
            if (!stepped) {
                break;
            }
        }
        if (viol <= 0.0) {
            if (pathOut != null) {
                pathOut[0] = curPath;
            }
            return cand;
        }
        return null;
    }

    private void buildWallRows(double[] gfBuf, double[] r, JumpLinearModel activeLin,
                               double[][] activeCoefs, double[][] rowPool, List<double[]> a, List<Double> b,
                               boolean push, double[] ux, double[] uz) {
        int nf = free.length;
        activeLin.inputVectorsFast(gfBuf, free, nf, ux, uz);
        double radPerDeg = Angles.rad(1.0);
        int m = rows.size();
        for (int i = 0; i < m; i++) {
            int lim = wallFreeLim[i];
            if (lim == 0) {
                continue;
            }
            double[] wc = activeCoefs[i];
            if (wc == null) {
                continue;
            }
            double[] row = rowPool[i << 1];
            double mul = -wallSign[i] * radPerDeg;
            boolean any = false;
            if (wallAxis[i] == 0) {
                for (int k = 0; k < lim; k++) {
                    int t = free[k];
                    double v = mul * wc[t] * (-uz[t]);
                    row[k] = v;
                    any |= v != 0.0;
                }
            } else {
                for (int k = 0; k < lim; k++) {
                    int t = free[k];
                    double v = mul * wc[t] * ux[t];
                    row[k] = v;
                    any |= v != 0.0;
                }
            }
            if (!any) {
                continue;
            }
            if (wallEq[i]) {
                a.add(row);
                b.add(-r[i]);
                double[] neg = rowPool[(i << 1) + 1];
                for (int k = 0; k < lim; k++) {
                    neg[k] = -row[k];
                }
                a.add(neg);
                b.add(r[i]);
            } else {
                a.add(row);
                double rhs = push
                        ? (r[i] < 0.0 ? WALL_MARGIN - r[i] : Math.min(0.0, WALL_MARGIN - r[i]))
                        : Math.min(0.0, WALL_MARGIN - r[i]);
                b.add(rhs);
            }
        }
    }

    private void addCliffGuardRows(JumpLinearModel activeLin, ForwardPath p, boolean[] zx, boolean[] zz,
                                   boolean[] guardX, boolean[] guardZ, double[] ux, double[] uz,
                                   List<double[]> a, List<Double> b) {
        double thr = exact.inertiaThreshold();
        if (thr <= 0.0) {
            return;
        }
        double radPerDeg = Angles.rad(1.0);
        if (exact.perAxisInertia()) {
            for (int axis = 0; axis < 2; axis++) {
                double[] vel = axis == 0 ? p.velX : p.velZ;
                boolean[] zArr = axis == 0 ? zx : zz;
                boolean[] gArr = axis == 0 ? guardX : guardZ;
                for (int tick = 1; tick < n; tick++) {
                    if (!gArr[tick]) {
                        continue;
                    }
                    double v = vel[tick];
                    double sign;
                    double slack;
                    if (zArr[tick]) {
                        if (v >= 0.0) {
                            sign = -1.0;
                            slack = (thr - CLIFF_EPS) - v;
                        } else {
                            sign = 1.0;
                            slack = (thr - CLIFF_EPS) + v;
                        }
                    } else {
                        if (v > 0.0) {
                            sign = 1.0;
                            slack = v - (thr + CLIFF_EPS);
                        } else {
                            sign = -1.0;
                            slack = (-v) - (thr + CLIFF_EPS);
                        }
                    }
                    addPerAxisCliffRow(activeLin, axis, tick, sign, slack, ux, uz, radPerDeg, a, b);
                }
            }
        } else {
            double thrLo = Math.max(0.0, thr - CLIFF_EPS);
            double thrHi = thr + CLIFF_EPS;
            double loSq = thrLo * thrLo;
            double hiSq = thrHi * thrHi;
            int nf = free.length;
            for (int tick = 1; tick < n; tick++) {
                if (!guardX[tick]) {
                    continue;
                }
                double vx = p.velX[tick];
                double vz = p.velZ[tick];
                double r2 = vx * vx + vz * vz;
                double norm = Math.max(StrictMath.sqrt(r2), thr);
                double sign = zx[tick] ? -1.0 : 1.0;
                double slack = zx[tick] ? 0.5 * (loSq - r2) / norm : 0.5 * (r2 - hiSq) / norm;
                double[] row = new double[nf];
                boolean any = false;
                for (int k = 0; k < nf; k++) {
                    int s = free[k];
                    if (s >= tick) {
                        break;
                    }
                    double cx = activeLin.velocityCoef(0, s, tick);
                    double cz = activeLin.velocityCoef(1, s, tick);
                    double dv = (vx * cx * (-uz[s]) + vz * cz * ux[s]) * radPerDeg / norm;
                    double val = sign * dv;
                    row[k] = val;
                    any |= val != 0.0;
                }
                if (any) {
                    a.add(row);
                    b.add(Math.min(0.0, -slack));
                }
            }
        }
    }

    private void addPerAxisCliffRow(JumpLinearModel activeLin, int axis, int tick, double sign, double slack,
                                    double[] ux, double[] uz, double radPerDeg, List<double[]> a, List<Double> b) {
        int nf = free.length;
        double[] row = new double[nf];
        boolean any = false;
        for (int k = 0; k < nf; k++) {
            int s = free[k];
            if (s >= tick) {
                break;
            }
            double c = activeLin.velocityCoef(axis, s, tick);
            if (c == 0.0) {
                continue;
            }
            double du = axis == 0 ? -uz[s] : ux[s];
            double v = sign * c * du * radPerDeg;
            row[k] = v;
            any |= v != 0.0;
        }
        if (any) {
            a.add(row);
            b.add(Math.min(0.0, -slack));
        }
    }

    private double value(ForwardPath p, JumpConstraint c) {
        JumpPhysicsInputs.Axis axis = c.mode == JumpConstraint.Mode.X ? JumpPhysicsInputs.Axis.X : JumpPhysicsInputs.Axis.Z;
        double v = p.getPos(c.t1, axis);
        if (c.t2 != null) {
            double other = p.getPos(c.t2, axis);
            v += c.op == JumpConstraint.Op.PLUS ? other : -other;
        }
        return v;
    }

    private void residualsInto(ForwardPath p, double[] out) {
        for (int i = 0; i < out.length; i++) {
            JumpConstraint c = rows.get(i);
            double got = value(p, c);
            out[i] = c.cmp == JumpConstraint.Cmp.LE ? c.rhs - got : got - c.rhs;
        }
    }

    private static double psi(double v, Norm norm) {
        double a = Math.abs(v);
        return norm == Norm.LOG ? EPS_DEG * StrictMath.log1p(a / EPS_DEG) : a;
    }

    private double cost(double[] u, Weights w, HeadingBand band) {
        double sum = 0.0;
        double d1 = 0.0;
        double d2 = 0.0;
        for (int t = 0; t < n; t++) {
            double d = u[t] - (t == 0 ? anchor : u[t - 1]);
            if (w.travel > 0.0) {
                sum += w.travel * psi(d, w.norm);
            }
            if (t >= 1) {
                sum += w.accel * psi(d - d1, w.norm);
            }
            if (t >= 2) {
                sum += w.jerk * psi(d - 2.0 * d1 + d2, w.norm);
            }
            if (band != null) {
                double m = band.excess(t, u[t]);
                sum += w.heading * band.weight(t) * m * m / HEADING_SCALE;
            }
            d2 = d1;
            d1 = d;
        }
        return sum;
    }

    private void assemble(double[] u, Weights w, HeadingBand band, double[][] h, double[] g) {
        double d1 = 0.0;
        double d2 = 0.0;
        for (int t = 0; t < n; t++) {
            double d = u[t] - (t == 0 ? anchor : u[t - 1]);
            if (w.travel > 0.0) {
                term(h, g, t, D1, d, w.travel, w.norm);
            }
            if (t >= 1) {
                term(h, g, t, D2, d - d1, w.accel, w.norm);
            }
            if (t >= 2) {
                term(h, g, t, D3, d - 2.0 * d1 + d2, w.jerk, w.norm);
            }
            if (band != null && slot[t] >= 0) {
                double m = band.excess(t, u[t]);
                if (m != 0.0) {
                    double q = 2.0 * w.heading * band.weight(t) / HEADING_SCALE;
                    h[slot[t]][0] += q;
                    g[slot[t]] += q * m;
                }
            }
            d2 = d1;
            d1 = d;
        }
    }

    private void term(double[][] h, double[] g, int t, double[] stencil, double v, double weight, Norm norm) {
        if (weight <= 0.0) {
            return;
        }
        double q = weight / StrictMath.pow(Math.abs(v) + EPS_DEG, 2.0 - norm.power);
        for (int x = 0; x < stencil.length; x++) {
            int tx = t - x;
            if (tx < 0 || slot[tx] < 0) {
                continue;
            }
            int px = slot[tx];
            g[px] += q * v * stencil[x];
            for (int y = 0; y < stencil.length; y++) {
                int ty = t - y;
                if (ty < 0 || slot[ty] < 0) {
                    continue;
                }
                int py = slot[ty];
                if (py <= px) {
                    h[px][px - py] += q * stencil[x] * stencil[y];
                }
            }
        }
    }
}

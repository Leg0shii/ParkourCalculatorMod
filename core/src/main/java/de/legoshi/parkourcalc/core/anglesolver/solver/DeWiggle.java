package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Removes the short turn segments a feasibility repair leaves behind. The solved facing path splits into
 *  maximal same-sign turn runs; a human's runs all carry tens of degrees, while a repaired path carries
 *  runs of a fraction of a degree, which read as flicks. This pass takes each run below {@link #MIN_ARC_DEG},
 *  replaces its span with a constant turn rate, and restores byte-exact feasibility with a Gauss-Newton step
 *  that holds the flattened span fixed and measures correction size in second differences, so the restore
 *  cannot re-introduce a flick. A candidate is kept only when it is strictly feasible and carries fewer
 *  runs than before, so the pass can never make a path worse. */
public final class DeWiggle {

    public static final double MIN_ARC_DEG = 45.0;
    private static final double FLOOR_DEG = 0.01;
    private static final int MAX_GROW = 12;
    private static final double METRIC_EPS = 5.0e-3;
    private static final double MARGIN = 2.0e-4;
    private static final int NEWTON_ITERS = 40;
    private static final int STUCK_ITERS = 8;
    private static final double FEAS_TOL = 0.0;

    private DeWiggle() {
    }

    public static double MAX_GIVE_BACK = 8.0e-3;

    public static double[] run(ForwardModel model, JumpSpec spec, double[] yawsAbsWrapped, AtomicBoolean cancel) {
        return run(model, spec, yawsAbsWrapped, cancel, MAX_GIVE_BACK);
    }

    public static double[] run(ForwardModel model, JumpSpec spec, double[] yawsAbsWrapped, AtomicBoolean cancel,
                               double giveBack) {
        return run(model, spec, yawsAbsWrapped, cancel, giveBack, 0L);
    }

    static double[] run(ForwardModel model, JumpSpec spec, double[] yawsAbsWrapped, AtomicBoolean cancel,
                        double giveBack, long deadlineNanos) {
        long t0 = System.nanoTime();
        double[] r = run0(model, spec, yawsAbsWrapped, cancel, giveBack, deadlineNanos);
        SmoothProfile.add("dewiggle", t0);
        return r;
    }

    private static double[] run0(ForwardModel model, JumpSpec spec, double[] yawsAbsWrapped, AtomicBoolean cancel,
                                 double giveBack, long deadlineNanos) {
        if (yawsAbsWrapped == null || yawsAbsWrapped.length < 3) return yawsAbsWrapped;
        JumpPhysicsInputs sc = spec.asScenario();
        JumpConstraintCompiler.Compiled compiled = JumpConstraintCompiler.compile(spec);
        List<JumpConstraint> cs = usable(sc, spec);
        if (cs.isEmpty()) return yawsAbsWrapped;
        boolean[] held = heldByFacing(sc.numTicks, spec);
        double anchor = sc.startYaw;
        RepairPrep prep = prepare(model, sc, cs, held);
        int n = sc.numTicks;
        double[] y = Angles.wrapAll(yawsAbsWrapped.clone());
        double[] gf = new double[n];
        ForwardPath fp = allocPath(sc);
        evalPath(model, prep.plan, sc, y, gf, fp);
        if (compiled.maxViolation(gf, fp) > FEAS_TOL) return yawsAbsWrapped;
        boolean maxObj = spec.objective.sense == Objective.Sense.MAX;
        double objFloor = spec.objective.evaluate(fp) + (maxObj ? -giveBack : giveBack);

        Set<String> stuck = new HashSet<>();
        while (true) {
            if ((cancel != null && cancel.get()) || (deadlineNanos != 0L && System.nanoTime() >= deadlineNanos)) return y;
            List<int[]> rs = runs(anchor, y);
            int arcs = rs.size();
            int[] pick = null;
            double pickMass = 0.0;
            for (int[] r : rs) {
                double mass = Math.abs(mass(anchor, y, r[0], r[1]));
                if (mass >= MIN_ARC_DEG) continue;
                if (stuck.contains(r[0] + ":" + r[1])) continue;
                if (pick == null || mass < pickMass) {
                    pick = r;
                    pickMass = mass;
                }
            }
            if (pick == null) return y;
            double[] taken = null;
            for (int g = 0; g <= MAX_GROW && taken == null; g++) {
                if ((cancel != null && cancel.get()) || (deadlineNanos != 0L && System.nanoTime() >= deadlineNanos)) return y;
                for (int side = 0; side < 3 && taken == null; side++) {
                    int lo = pick[0];
                    int hi = pick[1];
                    if (side == 0 || side == 1) lo = Math.max(0, pick[0] - g);
                    if (side == 0 || side == 2) hi = Math.min(y.length - 1, pick[1] + g);
                    if (g > 0 && side > 0 && lo == pick[0] && hi == pick[1]) continue;
                    double[] c = flatten(anchor, y, lo, hi);
                    if (runs(anchor, c).size() >= arcs) continue;
                    evalPath(model, prep.plan, sc, c, gf, fp);
                    double viol = compiled.maxViolation(gf, fp);
                    double cObj;
                    if (viol > FEAS_TOL) {
                        c = repair(model, sc, compiled, spec, cs, prep, c, lo, hi, held, cancel);
                        if (c == null) continue;
                        if (runs(anchor, c).size() >= arcs) continue;
                        evalPath(model, prep.plan, sc, c, gf, fp);
                        cObj = spec.objective.evaluate(fp);
                    } else {
                        cObj = spec.objective.evaluate(fp);
                    }
                    if (maxObj ? cObj < objFloor : cObj > objFloor) continue;
                    taken = c;
                }
            }
            if (taken == null) stuck.add(pick[0] + ":" + pick[1]);
            else y = taken;
        }
    }

    private static double[] flatten(double anchor, double[] y, int lo, int hi) {
        int n = y.length;
        double left = lo == 0 ? anchor : y[lo - 1];
        double right = hi + 1 < n ? y[hi + 1] : y[hi];
        int steps = hi + 1 < n ? hi - lo + 2 : hi - lo + 1;
        double span = Angles.wrapDelta(right - left);
        double[] c = y.clone();
        for (int k = lo; k <= hi; k++) c[k] = Angles.wrap(left + span * (k - lo + 1.0) / steps);
        return c;
    }

    static final class BandFactor {
        final int[] free;
        final double[] inv0;
        final double[] l1;
        final double[] l2;

        BandFactor(int[] free, double[] inv0, double[] l1, double[] l2) {
            this.free = free;
            this.inv0 = inv0;
            this.l1 = l1;
            this.l2 = l2;
        }

        static BandFactor build(int[] free, int n) {
            int f = free.length;
            int[] pos = new int[n];
            java.util.Arrays.fill(pos, -1);
            for (int i = 0; i < f; i++) pos[free[i]] = i;
            double[] a0 = new double[f];
            double[] a1 = new double[f > 1 ? f - 1 : 0];
            double[] a2 = new double[f > 2 ? f - 2 : 0];
            for (int t = 1; t < n - 1; t++) {
                int p0 = pos[t - 1];
                int p1 = pos[t];
                int p2 = pos[t + 1];
                if (p0 >= 0) a0[p0] += 1.0;
                if (p1 >= 0) a0[p1] += 4.0;
                if (p2 >= 0) a0[p2] += 1.0;
                if (p0 >= 0 && p1 >= 0) a1[p0] -= 2.0;
                if (p1 >= 0 && p2 >= 0) a1[p1] -= 2.0;
                if (p0 >= 0 && p2 >= 0) {
                    if (p2 - p0 == 1) a1[p0] += 1.0;
                    else a2[p0] += 1.0;
                }
            }
            for (int i = 0; i < f; i++) a0[i] += METRIC_EPS;
            double[] inv0 = new double[f];
            double[] l1 = new double[f > 1 ? f - 1 : 0];
            double[] l2 = new double[f > 2 ? f - 2 : 0];
            for (int i = 0; i < f; i++) {
                double s0 = a0[i];
                if (i >= 1) s0 -= l1[i - 1] * l1[i - 1];
                if (i >= 2) s0 -= l2[i - 2] * l2[i - 2];
                double inv = 1.0 / StrictMath.sqrt(s0);
                inv0[i] = inv;
                if (i + 1 < f) {
                    double s1 = a1[i];
                    if (i >= 1) s1 -= l2[i - 1] * l1[i - 1];
                    l1[i] = s1 * inv;
                }
                if (i + 2 < f) {
                    l2[i] = a2[i] * inv;
                }
            }
            return new BandFactor(free, inv0, l1, l2);
        }

        void solveForward(double[] rhs, int rhsLen, double[] out) {
            int f = inv0.length;
            if (f == 0) return;
            double y0 = (0 < rhsLen ? rhs[0] : 0.0) * inv0[0];
            out[0] = y0;
            if (f == 1) return;
            double y1 = ((1 < rhsLen ? rhs[1] : 0.0) - l1[0] * y0) * inv0[1];
            out[1] = y1;
            double[] l1a = l1;
            double[] l2a = l2;
            double[] inv = inv0;
            int lim = rhsLen < f ? rhsLen : f;
            int i = 2;
            for (; i < lim; i++) {
                double yi = (rhs[i] - l1a[i - 1] * y1 - l2a[i - 2] * y0) * inv[i];
                out[i] = yi;
                y0 = y1;
                y1 = yi;
            }
            for (; i < f; i++) {
                double yi = (-l1a[i - 1] * y1 - l2a[i - 2] * y0) * inv[i];
                out[i] = yi;
                y0 = y1;
                y1 = yi;
            }
        }

        void solveBackward(double[] rhs, double[] out) {
            int f = inv0.length;
            if (f == 0) return;
            double y0 = rhs[f - 1] * inv0[f - 1];
            out[f - 1] = y0;
            if (f == 1) return;
            double y1 = (rhs[f - 2] - l1[f - 2] * y0) * inv0[f - 2];
            out[f - 2] = y1;
            double[] l1a = l1;
            double[] l2a = l2;
            double[] inv = inv0;
            for (int i = f - 3; i >= 0; i--) {
                double yi = (rhs[i] - l1a[i] * y1 - l2a[i] * y0) * inv[i];
                out[i] = yi;
                y0 = y1;
                y1 = yi;
            }
        }
    }

    static final class RepairPrep {
        final JumpLinearModel lin;
        final ExactJumpModel.Plan plan;
        final JumpLinearModel.Wall[] walls;
        final double[][] wallCoefs;
        final int[] wallAxis;
        final byte[] wallMode;
        final byte[] wallCmp;
        final double[] wallRhs;
        final int[] wallTicks;
        final int[] fullWallLim;
        final BandFactor fullFactor;

        RepairPrep(JumpLinearModel lin, ExactJumpModel.Plan plan, JumpLinearModel.Wall[] walls,
                   double[][] wallCoefs, int[] wallAxis, byte[] wallMode, byte[] wallCmp, double[] wallRhs,
                   int[] wallTicks, int[] fullWallLim, BandFactor fullFactor) {
            this.lin = lin;
            this.plan = plan;
            this.walls = walls;
            this.wallCoefs = wallCoefs;
            this.wallAxis = wallAxis;
            this.wallMode = wallMode;
            this.wallCmp = wallCmp;
            this.wallRhs = wallRhs;
            this.wallTicks = wallTicks;
            this.fullWallLim = fullWallLim;
            this.fullFactor = fullFactor;
        }
    }

    private static final class RepairScratch {
        int nCap;
        int ncCap;
        double[] curY;
        double[] curGf;
        double[] candY;
        double[] candGf;
        ForwardPath curPath;
        ForwardPath candPath;
        double[] ux;
        double[] uz;
        double[] jRow;
        double[] rhs;
        double[] dyFree;
        double[] r;
        int[] activeIdx;
        double[] want;
        double[][] z;
        double[] jjt;
        double[] chol;
        boolean[] zx;
        boolean[] zz;
        static final int PAT_CACHE = 4;
        RepairPrep patPrep;
        final boolean[][] patZx = new boolean[PAT_CACHE][];
        final boolean[][] patZz = new boolean[PAT_CACHE][];
        final JumpLinearModel[] patLin = new JumpLinearModel[PAT_CACHE];
        final double[][][] patCoefs = new double[PAT_CACHE][][];
        final int[] patFirstX = new int[PAT_CACHE];
        final int[] patFirstZ = new int[PAT_CACHE];
        int patCount;
        int patNext;

        void ensure(int n, int nc, JumpPhysicsInputs sc) {
            if (n > nCap) {
                nCap = n;
                curY = new double[n];
                curGf = new double[n];
                candY = new double[n];
                candGf = new double[n];
                ux = new double[n];
                uz = new double[n];
                jRow = new double[n];
                rhs = new double[n];
                dyFree = new double[n];
                zx = new boolean[n];
                zz = new boolean[n];
                int n1 = n + 1;
                curPath = new ForwardPath(new double[n1], new double[n1], new double[n1],
                        new double[n1], new double[n1], new double[n1]);
                candPath = new ForwardPath(new double[n1], new double[n1], new double[n1],
                        new double[n1], new double[n1], new double[n1]);
                if (z != null) {
                    for (int i = 0; i < z.length; i++) z[i] = null;
                }
            }
            if (nc > ncCap) {
                ncCap = nc;
                r = new double[nc];
                activeIdx = new int[nc];
                want = new double[nc];
                z = new double[nc][];
                jjt = new double[nc * nc];
                chol = new double[nc * nc];
            }
            initPathStart(curPath, sc);
            initPathStart(candPath, sc);
        }

        int resolvePattern(RepairPrep prep, JumpLinearModel baseLin, int n, int nc, boolean[] zxCur, boolean[] zzCur) {
            if (patPrep != prep) {
                patPrep = prep;
                patCount = 0;
                patNext = 0;
            }
            for (int i = 0; i < patCount; i++) {
                if (samePrefix(zxCur, patZx[i], n) && samePrefix(zzCur, patZz[i], n)) {
                    return i;
                }
            }
            int slot = patCount < PAT_CACHE ? patCount++ : patNext;
            patNext = (slot + 1) % PAT_CACHE;
            boolean[] zxc = new boolean[n];
            boolean[] zzc = new boolean[n];
            System.arraycopy(zxCur, 0, zxc, 0, n);
            System.arraycopy(zzCur, 0, zzc, 0, n);
            patZx[slot] = zxc;
            patZz[slot] = zzc;
            patLin[slot] = baseLin.withPattern(zxc, zzc);
            patCoefs[slot] = new double[nc][];
            patFirstX[slot] = firstTrue(zxc, n);
            patFirstZ[slot] = firstTrue(zzc, n);
            return slot;
        }

        private static void initPathStart(ForwardPath p, JumpPhysicsInputs sc) {
            p.posX[0] = sc.startPos.x;
            p.posY[0] = sc.startPos.y;
            p.posZ[0] = sc.startPos.z;
            p.velX[0] = sc.initialVelocity.x;
            p.velY[0] = sc.initialVelocity.y;
            p.velZ[0] = sc.initialVelocity.z;
        }
    }

    private static int firstTrue(boolean[] a, int len) {
        for (int i = 0; i < len; i++) {
            if (a[i]) return i;
        }
        return len;
    }

    private static final ThreadLocal<RepairScratch> SCRATCH = ThreadLocal.withInitial(RepairScratch::new);

    static RepairPrep prepare(JumpPhysicsInputs sc, List<JumpConstraint> cs, boolean[] held) {
        return prepare(null, sc, cs, held);
    }

    static RepairPrep prepare(ForwardModel model, JumpPhysicsInputs sc, List<JumpConstraint> cs, boolean[] held) {
        JumpLinearModel lin = new JumpLinearModel(sc);
        ExactJumpModel.Plan plan = model instanceof ExactJumpModel ? ((ExactJumpModel) model).compilePlan(sc) : null;
        int nc = cs.size();
        JumpLinearModel.Wall[] walls = new JumpLinearModel.Wall[nc];
        double[][] wallCoefs = new double[nc][];
        int[] wallAxis = new int[nc];
        byte[] wallMode = new byte[nc];
        byte[] wallCmp = new byte[nc];
        double[] wallRhs = new double[nc];
        int[] wallTicks = new int[nc];
        for (int i = 0; i < nc; i++) {
            JumpConstraint c = cs.get(i);
            JumpLinearModel.Wall w = lin.compileWall(c, 0.0, null);
            walls[i] = w;
            wallCoefs[i] = w.coef;
            wallAxis[i] = w.axis;
            wallMode[i] = c.mode == JumpConstraint.Mode.X ? (byte) 0 : (byte) 1;
            wallCmp[i] = c.cmp == JumpConstraint.Cmp.GE ? (byte) 0 : c.cmp == JumpConstraint.Cmp.LE ? (byte) 1 : (byte) 2;
            wallRhs[i] = c.rhs;
            wallTicks[i] = c.t1;
        }
        int n = sc.numTicks;
        int nf = 0;
        for (int t = 0; t < n; t++) if (!held[t]) nf++;
        BandFactor fullFactor = null;
        int[] fullWallLim = null;
        if (nf > 0) {
            int[] free = new int[nf];
            int fi = 0;
            for (int t = 0; t < n; t++) if (!held[t]) free[fi++] = t;
            fullFactor = BandFactor.build(free, n);
            fullWallLim = new int[nc];
            for (int i = 0; i < nc; i++) {
                int lim = nf;
                int wt = wallTicks[i];
                while (lim > 0 && free[lim - 1] >= wt) lim--;
                fullWallLim[i] = lim;
            }
        }
        return new RepairPrep(lin, plan, walls, wallCoefs, wallAxis, wallMode, wallCmp, wallRhs, wallTicks,
                fullWallLim, fullFactor);
    }

    static double[] repair(ForwardModel model, JumpPhysicsInputs sc, JumpConstraintCompiler.Compiled compiled,
                           JumpSpec spec, List<JumpConstraint> cs, double[] start, int lo, int hi,
                           boolean[] held, AtomicBoolean cancel) {
        return repair(model, sc, compiled, spec, cs, null, start, lo, hi, held, cancel);
    }

    static double[] repair(ForwardModel model, JumpPhysicsInputs sc, JumpConstraintCompiler.Compiled compiled,
                           JumpSpec spec, List<JumpConstraint> cs, RepairPrep prep, double[] start, int lo, int hi,
                           boolean[] held, AtomicBoolean cancel) {
        long t0 = System.nanoTime();
        double[] r = repair0(model, sc, compiled, spec, cs, prep, start, lo, hi, held, cancel);
        SmoothProfile.add("dw.repair", t0);
        if (r != null) SmoothProfile.count("dw.repair.ok");
        return r;
    }

    private static ForwardPath allocPath(JumpPhysicsInputs sc) {
        int n1 = sc.numTicks + 1;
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

    private static void copyPrefix(ForwardPath src, ForwardPath dst, int upToInclusive) {
        int len = upToInclusive + 1;
        System.arraycopy(src.posX, 0, dst.posX, 0, len);
        System.arraycopy(src.posY, 0, dst.posY, 0, len);
        System.arraycopy(src.posZ, 0, dst.posZ, 0, len);
        System.arraycopy(src.velX, 0, dst.velX, 0, len);
        System.arraycopy(src.velY, 0, dst.velY, 0, len);
        System.arraycopy(src.velZ, 0, dst.velZ, 0, len);
    }

    private static void step(ForwardModel model, ExactJumpModel.Plan plan, JumpPhysicsInputs sc, double[] gf,
                             int from, ForwardPath path) {
        if (plan != null) {
            ((ExactJumpModel) model).stepRange(plan, gf, from, path);
        } else {
            model.stepRange(sc, gf, from, path);
        }
    }

    private static void evalPath(ForwardModel model, ExactJumpModel.Plan plan, JumpPhysicsInputs sc,
                                 double[] yWrapped, double[] gf, ForwardPath path) {
        sc.toGameFacingsInto(yWrapped, 0, sc.numTicks, gf, sc.startYaw, (double) sc.startYaw);
        step(model, plan, sc, gf, 0, path);
    }

    private static boolean samePrefix(boolean[] a, boolean[] b, int len) {
        if (b == null) return false;
        for (int i = 0; i < len; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    private static double[] repair0(ForwardModel model, JumpPhysicsInputs sc, JumpConstraintCompiler.Compiled compiled,
                                    JumpSpec spec, List<JumpConstraint> cs, RepairPrep prep, double[] start, int lo,
                                    int hi, boolean[] held, AtomicBoolean cancel) {
        int n = start.length;
        BandFactor factor;
        int[] free;
        int nf;
        boolean useFull = lo < 0 && hi < 0 && prep != null;
        if (useFull) {
            factor = prep.fullFactor;
            if (factor == null) return null;
            free = factor.free;
            nf = free.length;
        } else {
            nf = 0;
            for (int t = 0; t < n; t++) if ((t < lo || t > hi) && !held[t]) nf++;
            if (nf == 0) return null;
            free = new int[nf];
            int fi = 0;
            for (int t = 0; t < n; t++) if ((t < lo || t > hi) && !held[t]) free[fi++] = t;
            factor = BandFactor.build(free, n);
        }

        int nc = cs.size();
        RepairScratch ws = SCRATCH.get();
        ws.ensure(n, nc, sc);
        ExactJumpModel.Plan plan = prep != null ? prep.plan
                : (model instanceof ExactJumpModel ? ((ExactJumpModel) model).compilePlan(sc) : null);

        double[] curY = ws.curY;
        for (int t = 0; t < n; t++) curY[t] = Angles.wrap(start[t]);
        double[] curGf = ws.curGf;
        ForwardPath curPath = ws.curPath;
        evalPath(model, plan, sc, curY, curGf, curPath);
        double best = compiled.maxViolation(curGf, curPath);
        if (best <= FEAS_TOL) {
            double[] out = new double[n];
            System.arraycopy(curY, 0, out, 0, n);
            return out;
        }

        double[] candY = ws.candY;
        double[] candGf = ws.candGf;
        ForwardPath candPath = ws.candPath;
        int firstFree = free[0];
        if (firstFree > 0) {
            System.arraycopy(curGf, 0, candGf, 0, firstFree);
            copyPrefix(curPath, candPath, firstFree);
        }
        float seedEnt = firstFree == 0 ? sc.startYaw : (float) curGf[firstFree - 1];
        double seedPrev = firstFree == 0 ? (double) sc.startYaw : curY[firstFree - 1];

        JumpLinearModel baseLin;
        double[][] baseWallCoefs;
        int[] wallAxis;
        byte[] wallMode;
        byte[] wallCmp;
        double[] wallRhs;
        int[] wallTicks;
        int[] fullWallLim = useFull ? prep.fullWallLim : null;
        if (prep != null) {
            baseLin = prep.lin;
            baseWallCoefs = prep.wallCoefs;
            wallAxis = prep.wallAxis;
            wallMode = prep.wallMode;
            wallCmp = prep.wallCmp;
            wallRhs = prep.wallRhs;
            wallTicks = prep.wallTicks;
        } else {
            baseLin = new JumpLinearModel(sc);
            baseWallCoefs = new double[nc][];
            wallAxis = new int[nc];
            wallMode = new byte[nc];
            wallCmp = new byte[nc];
            wallRhs = new double[nc];
            wallTicks = new int[nc];
            for (int i = 0; i < nc; i++) {
                JumpConstraint c = cs.get(i);
                JumpLinearModel.Wall w = baseLin.compileWall(c, 0.0, null);
                baseWallCoefs[i] = w.coef;
                wallAxis[i] = w.axis;
                wallMode[i] = c.mode == JumpConstraint.Mode.X ? (byte) 0 : (byte) 1;
                wallCmp[i] = c.cmp == JumpConstraint.Cmp.GE ? (byte) 0 : c.cmp == JumpConstraint.Cmp.LE ? (byte) 1 : (byte) 2;
                wallRhs[i] = c.rhs;
                wallTicks[i] = c.t1;
            }
        }
        ExactJumpModel exactModel = model instanceof ExactJumpModel ? (ExactJumpModel) model : null;
        double inertiaThr = exactModel != null ? exactModel.inertiaThreshold() : 0.0;
        boolean perAxisInertia = exactModel != null && exactModel.perAxisInertia();
        boolean[] zx = ws.zx;
        boolean[] zz = ws.zz;
        boolean[] localZx = null;
        boolean[] localZz = null;
        JumpLinearModel localPatLin = null;
        double[][] localCoefs = null;
        int localFirstX = n;
        int localFirstZ = n;

        double[] r = ws.r;
        int[] activeIdx = ws.activeIdx;
        double[] ux = ws.ux;
        double[] uz = ws.uz;
        double[] jRow = ws.jRow;
        double[][] z = ws.z;
        double[] rhs = ws.rhs;
        double[] dyFree = ws.dyFree;
        double[] want = ws.want;
        double[] jjt = ws.jjt;
        double[] chol = ws.chol;
        double rad = Math.PI / 180.0;

        double v0 = best;
        for (int it = 0; it < NEWTON_ITERS && best > FEAS_TOL; it++) {
            if (cancel != null && cancel.get()) return null;
            if (it >= STUCK_ITERS && best > v0 * 0.5) break;
            int m = 0;
            int maxTick = 0;
            double[] px = curPath.posX;
            double[] pz = curPath.posZ;
            for (int i = 0; i < nc; i++) {
                double got = wallMode[i] == 0 ? px[wallTicks[i]] : pz[wallTicks[i]];
                double ri;
                byte cm = wallCmp[i];
                if (cm == 0) ri = got - wallRhs[i];
                else if (cm == 1) ri = wallRhs[i] - got;
                else ri = -Math.abs(got - wallRhs[i]);
                r[i] = ri;
                if (ri < MARGIN * 4.0) {
                    activeIdx[m++] = i;
                    if (wallTicks[i] > maxTick) maxTick = wallTicks[i];
                }
            }
            if (m == 0) break;

            JumpLinearModel curPatLin = null;
            double[][] curPatCoefs = null;
            int curFirstX = n;
            int curFirstZ = n;
            if (inertiaThr > 0.0 && ShapeSmooth.extractZeroing(curPath, n, inertiaThr, perAxisInertia, zx, zz)) {
                if (prep != null) {
                    int slot = ws.resolvePattern(prep, baseLin, n, nc, zx, zz);
                    curPatLin = ws.patLin[slot];
                    curPatCoefs = ws.patCoefs[slot];
                    curFirstX = ws.patFirstX[slot];
                    curFirstZ = ws.patFirstZ[slot];
                } else {
                    if (localCoefs == null || !samePrefix(zx, localZx, n) || !samePrefix(zz, localZz, n)) {
                        localZx = new boolean[n];
                        localZz = new boolean[n];
                        System.arraycopy(zx, 0, localZx, 0, n);
                        System.arraycopy(zz, 0, localZz, 0, n);
                        localPatLin = baseLin.withPattern(localZx, localZz);
                        localCoefs = new double[nc][];
                        localFirstX = firstTrue(localZx, n);
                        localFirstZ = firstTrue(localZz, n);
                    }
                    curPatLin = localPatLin;
                    curPatCoefs = localCoefs;
                    curFirstX = localFirstX;
                    curFirstZ = localFirstZ;
                }
            }

            int activeNf = nf;
            while (activeNf > 0 && free[activeNf - 1] >= maxTick) activeNf--;
            baseLin.inputVectorsFast(curGf, free, activeNf, ux, uz);

            for (int a = 0; a < m; a++) {
                int idx = activeIdx[a];
                want[a] = Math.max(0.0, MARGIN - r[idx]);
                double[] wc;
                if (curPatCoefs == null) {
                    wc = baseWallCoefs[idx];
                } else {
                    wc = curPatCoefs[idx];
                    if (wc == null) {
                        int fz = wallAxis[idx] == 0 ? curFirstX : curFirstZ;
                        if (wallTicks[idx] <= fz) {
                            wc = baseWallCoefs[idx];
                        } else {
                            JumpLinearModel.Wall w = curPatLin.compileWall(cs.get(idx), 0.0, null);
                            wc = w != null ? w.coef : baseWallCoefs[idx];
                        }
                        curPatCoefs[idx] = wc;
                    }
                }
                int wLim;
                if (fullWallLim != null) {
                    wLim = fullWallLim[idx];
                } else {
                    wLim = activeNf;
                    int wt = wallTicks[idx];
                    while (wLim > 0 && free[wLim - 1] >= wt) wLim--;
                }
                if (wallAxis[idx] == 0) {
                    for (int x = 0; x < wLim; x++) {
                        int t = free[x];
                        jRow[x] = wc[t] * uz[t] * rad;
                    }
                } else {
                    for (int x = 0; x < wLim; x++) {
                        int t = free[x];
                        jRow[x] = -wc[t] * ux[t] * rad;
                    }
                }
                double[] za = z[a];
                if (za == null || za.length < nf) {
                    za = new double[ws.nCap];
                    z[a] = za;
                }
                factor.solveForward(jRow, wLim, za);
            }

            double scale = 0.0;
            for (int a = 0; a < m; a++) {
                double[] za = z[a];
                int aOff = a * m;
                int b = 0;
                for (; b + 3 <= a; b += 4) {
                    double[] zb0 = z[b];
                    double[] zb1 = z[b + 1];
                    double[] zb2 = z[b + 2];
                    double[] zb3 = z[b + 3];
                    double s0 = 0.0;
                    double s1 = 0.0;
                    double s2 = 0.0;
                    double s3 = 0.0;
                    for (int x = 0; x < nf; x++) {
                        double v = za[x];
                        s0 += v * zb0[x];
                        s1 += v * zb1[x];
                        s2 += v * zb2[x];
                        s3 += v * zb3[x];
                    }
                    jjt[aOff + b] = s0;
                    jjt[b * m + a] = s0;
                    jjt[aOff + b + 1] = s1;
                    jjt[(b + 1) * m + a] = s1;
                    jjt[aOff + b + 2] = s2;
                    jjt[(b + 2) * m + a] = s2;
                    jjt[aOff + b + 3] = s3;
                    jjt[(b + 3) * m + a] = s3;
                }
                for (; b <= a; b++) {
                    double[] zb = z[b];
                    double s = 0.0;
                    for (int x = 0; x < nf; x++) s += za[x] * zb[x];
                    jjt[aOff + b] = s;
                    jjt[b * m + a] = s;
                }
                double diag = Math.abs(jjt[aOff + a]);
                if (diag > scale) scale = diag;
            }
            double reg = scale * 1.0e-8 + 1.0e-18;
            double[] lam;
            if (SpdCholesky.factor(jjt, chol, m, m, reg)) {
                SpdCholesky.solveInPlace(chol, m, want, m);
                lam = want;
            } else {
                lam = solveSymFlat(jjt, want, m, reg);
            }

            for (int x = 0; x < nf; x++) rhs[x] = 0.0;
            for (int a = 0; a < m; a++) {
                double la = lam[a];
                if (la == 0.0) continue;
                double[] za = z[a];
                for (int x = 0; x < nf; x++) rhs[x] += la * za[x];
            }
            factor.solveBackward(rhs, dyFree);

            boolean stepped = false;
            System.arraycopy(curY, 0, candY, 0, n);
            for (double damp = 1.0; damp >= 1.0 / 64.0; damp *= 0.5) {
                for (int x = 0; x < nf; x++) {
                    int t = free[x];
                    candY[t] = Angles.wrap(curY[t] + damp * dyFree[x]);
                }
                sc.toGameFacingsInto(candY, firstFree, n, candGf, seedEnt, seedPrev);
                step(model, plan, sc, candGf, firstFree, candPath);
                double v = compiled.maxViolation(candGf, candPath);
                if (v < best - 1.0e-15 || v <= FEAS_TOL) {
                    double[] ty = curY; curY = candY; candY = ty;
                    double[] tg = curGf; curGf = candGf; candGf = tg;
                    ForwardPath tp = curPath; curPath = candPath; candPath = tp;
                    best = v;
                    stepped = true;
                    break;
                }
            }
            if (!stepped) break;
        }
        if (best <= FEAS_TOL) {
            double[] out = new double[n];
            System.arraycopy(curY, 0, out, 0, n);
            return out;
        }
        return null;
    }

    static boolean[] heldByFacing(int n, JumpSpec spec) {
        boolean[] held = new boolean[n];
        for (JumpConstraint c : spec.constraints) {
            if (c.mode != JumpConstraint.Mode.F) continue;
            if (c.t1 >= 0 && c.t1 < n) held[c.t1] = true;
            if (c.t2 != null && c.t2 >= 0 && c.t2 < n) held[c.t2] = true;
        }
        return held;
    }

    static List<JumpConstraint> usable(JumpPhysicsInputs sc, JumpSpec spec) {
        JumpLinearModel lin = new JumpLinearModel(sc);
        List<JumpConstraint> out = new ArrayList<>();
        for (JumpConstraint c : spec.constraints) {
            if (c.t2 != null) continue;
            if (c.mode != JumpConstraint.Mode.X && c.mode != JumpConstraint.Mode.Z) continue;
            if (lin.compileWall(c, 0.0, null) == null) continue;
            out.add(c);
        }
        return out;
    }

    private static double[] solveSymFlat(double[] a, double[] b, int m, double reg) {
        double[][] w = new double[m][m + 1];
        for (int i = 0; i < m; i++) {
            System.arraycopy(a, i * m, w[i], 0, m);
            w[i][i] += reg;
            w[i][m] = b[i];
        }
        for (int c = 0; c < m; c++) {
            int piv = c;
            for (int r = c + 1; r < m; r++) if (Math.abs(w[r][c]) > Math.abs(w[piv][c])) piv = r;
            double[] tmp = w[c];
            w[c] = w[piv];
            w[piv] = tmp;
            if (Math.abs(w[c][c]) < 1.0e-14) continue;
            for (int r = 0; r < m; r++) {
                if (r == c) continue;
                double f = w[r][c] / w[c][c];
                if (f == 0.0) continue;
                for (int k = c; k <= m; k++) w[r][k] -= f * w[c][k];
            }
        }
        double[] x = new double[m];
        for (int i = 0; i < m; i++) x[i] = Math.abs(w[i][i]) < 1.0e-14 ? 0.0 : w[i][m] / w[i][i];
        return x;
    }

    static double violation(ForwardModel model, JumpPhysicsInputs sc,
                                    JumpConstraintCompiler.Compiled compiled, double[] y) {
        double[] gf = sc.toGameFacings(Angles.wrapAll(y));
        return compiled.maxViolation(gf, model.forward(sc, gf));
    }

    static double objAt(ForwardModel model, JumpPhysicsInputs sc, Objective obj, double[] y) {
        return obj.evaluate(model.forward(sc, sc.toGameFacings(Angles.wrapAll(y))));
    }

    private static double delta(double anchor, double[] y, int t) {
        return Angles.wrapDelta(y[t] - (t == 0 ? anchor : y[t - 1]));
    }

    private static double mass(double anchor, double[] y, int lo, int hi) {
        double s = 0.0;
        for (int t = lo; t <= hi; t++) s += delta(anchor, y, t);
        return s;
    }

    public static List<int[]> runs(double anchor, double[] y) {
        List<int[]> out = new ArrayList<>();
        int last = 0;
        int start = 0;
        for (int t = 0; t < y.length; t++) {
            double d = delta(anchor, y, t);
            if (Math.abs(d) <= FLOOR_DEG) continue;
            int s = d > 0.0 ? 1 : -1;
            if (last == 0) {
                last = s;
                start = t;
                continue;
            }
            if (s != last) {
                out.add(new int[] {start, t - 1});
                last = s;
                start = t;
            }
        }
        if (last != 0) out.add(new int[] {start, y.length - 1});
        return out;
    }
}

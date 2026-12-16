package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

final class SmoothFaceRecovery {

    private static final double RAD = Math.PI / 180.0;
    private static final double FLOOR_DEG = 0.01;

    static final class Config {
        double restoreMargin = 5.0e-3;
        long deadlineNanos = 0L;
        boolean[] frozen = null;
        List<JumpConstraint> repairRows = null;
        boolean[] repairHeld = null;
        JumpSpec repairSpec = null;
        DeWiggle.RepairPrep repairPrep = null;
        Rows baseRows = null;
        ExecutorService pool = null;
        int parallelism = 1;

        Config copy() {
            Config c = new Config();
            c.restoreMargin = restoreMargin;
            c.deadlineNanos = deadlineNanos;
            c.frozen = frozen;
            c.repairRows = repairRows;
            c.repairHeld = repairHeld;
            c.repairSpec = repairSpec;
            c.repairPrep = repairPrep;
            c.baseRows = baseRows;
            c.pool = pool;
            c.parallelism = parallelism;
            return c;
        }
    }

    private static final class Step {
        final double[] pdir;
        final double frac;

        Step(double[] pdir, double frac) {
            this.pdir = pdir;
            this.frac = frac;
        }
    }

    private static double[] tryStep(ExactJumpModel exact, JumpPhysicsInputs sc, JumpConstraintCompiler.Compiled compiled,
                                    Rows R, double[] y, double anchor, Step st, TurnShape cur, Config cfg,
                                    AtomicBoolean cancel) {
        if (cancel != null && cancel.get()) return null;
        int n = y.length;
        double[] c = y.clone();
        for (int t = 0; t < n; t++) c[t] += st.frac * st.pdir[t];
        holdFrozen(c, y, cfg.frozen);
        if (!restoreExact(R, exact, sc, compiled, c, cfg.restoreMargin, cfg.frozen, cfg, cancel)) return null;
        return TurnShape.of(anchor, c).betterThan(cur) ? c : null;
    }

    private static double[] firstBetter(ExactJumpModel exact, JumpPhysicsInputs sc, JumpConstraintCompiler.Compiled compiled,
                                        Rows R, double[] y, double anchor, List<Step> steps, TurnShape cur, Config cfg,
                                        AtomicBoolean cancel) {
        int par = cfg.pool == null ? 1 : Math.max(1, cfg.parallelism);
        for (int from = 0; from < steps.size(); from += par) {
            if (cancel.get() || expired(cfg)) return null;
            int to = Math.min(steps.size(), from + par);
            int batch = to - from;
            if (par == 1 || batch == 1) {
                for (int i = from; i < to; i++) {
                    double[] c = tryStep(exact, sc, compiled, R, y, anchor, steps.get(i), cur, cfg, cancel);
                    if (c != null) return c;
                }
                continue;
            }
            AtomicBoolean[] taskCancel = new AtomicBoolean[batch];
            for (int k = 0; k < batch; k++) taskCancel[k] = new AtomicBoolean(false);
            List<Future<double[]>> futures = new ArrayList<Future<double[]>>(batch);
            for (int k = 0; k < batch; k++) {
                final int idx = k;
                final Step st = steps.get(from + k);
                final AtomicBoolean tc = taskCancel[k];
                futures.add(cfg.pool.submit(() -> {
                    if (cancel.get() || tc.get()) return null;
                    double[] c = tryStep(exact, sc, compiled, R, y, anchor, st, cur, cfg, tc);
                    if (c != null) {
                        for (int j = idx + 1; j < batch; j++) taskCancel[j].set(true);
                    }
                    return c;
                }));
            }
            double[] found = null;
            for (Future<double[]> f : futures) {
                try {
                    double[] c = f.get();
                    if (found == null && c != null) found = c;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
            if (found != null) return found;
        }
        return null;
    }

    private static void holdFrozen(double[] cand, double[] base, boolean[] frozen) {
        if (frozen == null) return;
        for (int t = 0; t < frozen.length; t++) if (frozen[t]) cand[t] = base[t];
    }

    private static boolean expired(Config cfg) {
        return cfg.deadlineNanos != 0L && System.nanoTime() >= cfg.deadlineNanos;
    }

    private SmoothFaceRecovery() {
    }

    private static final class Row {
        final JumpLinearModel.Wall wall;
        final double nb;
        final boolean eq;
        final int fT1;
        final int fT2;
        final double fSign;
        final double fOp;
        final double fRhs;

        Row(JumpLinearModel.Wall wall) {
            this.wall = wall;
            this.nb = wall.bPrime;
            this.eq = wall.eq;
            this.fT1 = -1;
            this.fT2 = -1;
            this.fSign = 0.0;
            this.fOp = 0.0;
            this.fRhs = 0.0;
        }

        Row(int t1, int t2, double sign, double op, double rhs, boolean eq) {
            this.wall = null;
            this.nb = 0.0;
            this.eq = eq;
            this.fT1 = t1;
            this.fT2 = t2;
            this.fSign = sign;
            this.fOp = op;
            this.fRhs = rhs;
        }
    }

    static final class Rows {
        JumpLinearModel lin;
        List<Row> rows;
        int n;
        JumpConstraint[] rowCons;
        int[] rowAxis;
        int[] rowMaxTick;
    }

    static Rows buildBase(JumpPhysicsInputs sc, JumpSpec spec, JumpLinearModel lin) {
        Rows R = new Rows();
        R.n = sc.numTicks;
        R.lin = lin != null ? lin : new JumpLinearModel(sc);
        R.rows = new ArrayList<Row>();
        List<JumpConstraint> cons = new ArrayList<JumpConstraint>();
        for (JumpConstraint c : spec.constraints) {
            if (c.mode == JumpConstraint.Mode.X || c.mode == JumpConstraint.Mode.Z) {
                JumpLinearModel.Wall w = R.lin.compileWall(c, 0.0, null);
                if (w != null) {
                    R.rows.add(new Row(w));
                    cons.add(c);
                }
            } else if (c.mode == JumpConstraint.Mode.F) {
                double op = c.op == JumpConstraint.Op.PLUS ? 1.0 : -1.0;
                int t2 = c.t2 == null ? -1 : c.t2;
                double sign = c.cmp == JumpConstraint.Cmp.GE ? -1.0 : 1.0;
                R.rows.add(new Row(c.t1, t2, sign, op, c.rhs, c.cmp == JumpConstraint.Cmp.EQ));
                cons.add(c);
            }
        }
        int sz = cons.size();
        R.rowCons = new JumpConstraint[sz];
        R.rowAxis = new int[sz];
        R.rowMaxTick = new int[sz];
        for (int i = 0; i < sz; i++) {
            JumpConstraint c = cons.get(i);
            R.rowCons[i] = c;
            Row r = R.rows.get(i);
            if (r.wall != null) {
                R.rowAxis[i] = r.wall.axis;
                int maxT = c.t1;
                if (c.t2 != null && c.t2 > maxT) maxT = c.t2;
                R.rowMaxTick[i] = maxT;
            } else {
                R.rowAxis[i] = -1;
                R.rowMaxTick[i] = 0;
            }
        }
        return R;
    }

    private static Rows buildWithPattern(Rows base, JumpLinearModel patLin, boolean[] zx, boolean[] zz) {
        int n = base.n;
        int fzX = firstTrue(zx, n);
        int fzZ = firstTrue(zz, n);
        Rows R = new Rows();
        R.n = n;
        R.lin = patLin;
        int sz = base.rows.size();
        R.rows = new ArrayList<Row>(sz);
        for (int i = 0; i < sz; i++) {
            int ax = base.rowAxis[i];
            if (ax < 0 || base.rowMaxTick[i] <= (ax == 0 ? fzX : fzZ)) {
                R.rows.add(base.rows.get(i));
            } else {
                JumpLinearModel.Wall w = patLin.compileWall(base.rowCons[i], 0.0, null);
                if (w != null) R.rows.add(new Row(w));
            }
        }
        return R;
    }

    private static int firstTrue(boolean[] a, int len) {
        for (int i = 0; i < len; i++) {
            if (a[i]) return i;
        }
        return len;
    }

    private static final class RowsCache {
        private static final int CACHE_SIZE = 4;
        final Rows baseRows;
        final ExactJumpModel.Plan plan;
        final boolean[] zx;
        final boolean[] zz;
        final boolean[][] keysX = new boolean[CACHE_SIZE][];
        final boolean[][] keysZ = new boolean[CACHE_SIZE][];
        final Rows[] cached = new Rows[CACHE_SIZE];
        int count;
        int next;
        ForwardPath fpBuf;

        RowsCache(JumpPhysicsInputs sc, JumpSpec spec, JumpLinearModel baseLin, Config cfg) {
            int n = sc.numTicks;
            this.baseRows = cfg.baseRows != null ? cfg.baseRows : buildBase(sc, spec, baseLin);
            this.plan = cfg.repairPrep != null ? cfg.repairPrep.plan : null;
            this.zx = new boolean[n];
            this.zz = new boolean[n];
        }

        private ForwardPath eval(JumpPhysicsInputs sc, ExactJumpModel exact, double[] gfNow) {
            if (fpBuf == null) {
                int n1 = sc.numTicks + 1;
                fpBuf = new ForwardPath(new double[n1], new double[n1], new double[n1],
                        new double[n1], new double[n1], new double[n1]);
            }
            fpBuf.posX[0] = sc.startPos.x;
            fpBuf.posY[0] = sc.startPos.y;
            fpBuf.posZ[0] = sc.startPos.z;
            fpBuf.velX[0] = sc.initialVelocity.x;
            fpBuf.velY[0] = sc.initialVelocity.y;
            fpBuf.velZ[0] = sc.initialVelocity.z;
            if (plan != null) {
                exact.stepRange(plan, gfNow, 0, fpBuf);
            } else {
                exact.stepRange(sc, gfNow, 0, fpBuf);
            }
            return fpBuf;
        }

        Rows forYaws(JumpPhysicsInputs sc, JumpSpec spec, JumpLinearModel baseLin, ExactJumpModel exact, double[] gfNow) {
            double thr = exact.inertiaThreshold();
            if (thr <= 0.0) {
                return baseRows;
            }
            ForwardPath fp = eval(sc, exact, gfNow);
            if (!ShapeSmooth.extractZeroing(fp, sc.numTicks, thr, exact.perAxisInertia(), zx, zz)) {
                return baseRows;
            }
            for (int i = 0; i < count; i++) {
                if (Arrays.equals(zx, keysX[i]) && Arrays.equals(zz, keysZ[i])) {
                    return cached[i];
                }
            }
            int slot = count < CACHE_SIZE ? count++ : next;
            next = (slot + 1) % CACHE_SIZE;
            boolean[] zxc = zx.clone();
            boolean[] zzc = zz.clone();
            Rows built = buildWithPattern(baseRows, baseLin.withPattern(zxc, zzc), zxc, zzc);
            keysX[slot] = zxc;
            keysZ[slot] = zzc;
            cached[slot] = built;
            return built;
        }
    }

    private static double rowValue(Row r, double[] gf, double[] ux, double[] uz) {
        if (r.wall != null) {
            JumpLinearModel.Wall w = r.wall;
            double[] wc = w.coef;
            double[] u = w.axis == 0 ? ux : uz;
            double s = 0.0;
            for (int t = 0; t < wc.length; t++) {
                double c = wc[t];
                if (c != 0.0) s += c * u[t];
            }
            return s;
        }
        double raw = gf[r.fT1] + (r.fT2 >= 0 ? r.fOp * gf[r.fT2] : 0.0) - r.fRhs;
        return r.fSign * Angles.wrap(raw);
    }

    private static void rowGrad(Row r, double[] ux, double[] uz, double[] out) {
        if (r.wall != null) {
            JumpLinearModel.Wall w = r.wall;
            double[] wc = w.coef;
            if (w.axis == 0) {
                for (int t = 0; t < wc.length; t++) {
                    double c = wc[t];
                    out[t] = c == 0.0 ? 0.0 : -c * uz[t] * RAD;
                }
            } else {
                for (int t = 0; t < wc.length; t++) {
                    double c = wc[t];
                    out[t] = c == 0.0 ? 0.0 : c * ux[t] * RAD;
                }
            }
            return;
        }
        Arrays.fill(out, 0.0);
        out[r.fT1] += r.fSign;
        if (r.fT2 >= 0) out[r.fT2] += r.fSign * r.fOp;
    }

    static double[] smoothToward(ExactJumpModel exact, JumpSpec spec, JumpConstraintCompiler.Compiled compiled,
                                 double[] seedYaws, double[] target, double feasTol, AtomicBoolean cancel, Config cfg) {
        if (seedYaws == null) return null;
        JumpPhysicsInputs sc = spec.asScenario();
        double anchor = sc.startYaw;
        double[] y = seedYaws.clone();
        if (exactViol(exact, sc, compiled, y) > feasTol) return null;
        JumpLinearModel baseLin = cfg.repairPrep != null ? cfg.repairPrep.lin : new JumpLinearModel(sc);
        RowsCache cache = new RowsCache(sc, spec, baseLin, cfg);
        if (target != null) {
            long tG = System.nanoTime();
            globalToward(exact, sc, spec, compiled, baseLin, cache, y, anchor, target, cfg, cancel);
            SmoothProfile.add("sfr.globalToward", tG);
        } else {
            long tF = System.nanoTime();
            faceWalk(exact, sc, spec, compiled, baseLin, cache, y, anchor, cfg, cancel);
            SmoothProfile.add("sfr.faceWalk", tF);
        }
        return exactViol(exact, sc, compiled, y) <= feasTol ? Angles.wrapAll(y) : null;
    }

    private static final int GLOBAL_ITERS = 32;

    private static void globalToward(ExactJumpModel exact, JumpPhysicsInputs sc, JumpSpec spec,
                                     JumpConstraintCompiler.Compiled compiled, JumpLinearModel baseLin,
                                     RowsCache cache, double[] y, double anchor, double[] target, Config cfg,
                                     AtomicBoolean cancel) {
        int n = sc.numTicks;
        double[] dir = new double[n];
        for (int iter = 0; iter < GLOBAL_ITERS; iter++) {
            if (cancel.get() || expired(cfg)) break;
            TurnShape cur = TurnShape.of(anchor, y);
            double[] gfNow = sc.toGameFacings(y);
            Rows R = cache.forYaws(sc, spec, baseLin, exact, gfNow);
            for (int t = 0; t < n; t++) dir[t] = Angles.wrapDelta(target[t] - y[t]);
            InwardProjector proj = new InwardProjector(R, gfNow, cfg.restoreMargin);
            double[] pdir = proj.project(dir);
            double pn = 0.0;
            for (double v : pdir) pn = Math.max(pn, Math.abs(v));
            if (pn < 1.0e-12) break;
            List<Step> steps = new ArrayList<Step>();
            for (double frac = 1.0; frac >= 1.0 / 64.0; frac *= 0.5) steps.add(new Step(pdir, frac));
            double[] c = firstBetter(exact, sc, compiled, R, y, anchor, steps, cur, cfg, cancel);
            if (c == null) break;
            System.arraycopy(c, 0, y, 0, n);
        }
    }

    private static final int[] FACE_GROWS = {0, 1, 2, 3, 5, 8, 12, 16};
    private static final double MIN_STEP_DEG = 5.0e-3;

    private static void faceWalk(ExactJumpModel exact, JumpPhysicsInputs sc, JumpSpec spec,
                                 JumpConstraintCompiler.Compiled compiled, JumpLinearModel baseLin, RowsCache cache,
                                 double[] y, double anchor, Config cfg, AtomicBoolean cancel) {
        int n = sc.numTicks;
        Set<String> stuck = new HashSet<String>();
        Map<String, Integer> touched = new HashMap<String, Integer>();
        double[] dir = new double[n];
        int guard = 0;
        while (guard++ < 4 * n + 40) {
            if (cancel.get() || expired(cfg)) break;
            TurnShape cur = TurnShape.of(anchor, y);
            double[] dd = deltas(anchor, y);
            List<int[]> rs = runSpans(dd);
            int[] pick = null;
            double pickMass = 0.0;
            for (int[] r : rs) {
                if (stuck.contains(r[0] + ":" + r[1])) continue;
                double mass = 0.0;
                for (int t = r[0]; t <= r[1]; t++) mass += dd[t];
                if (pick == null || Math.abs(mass) < Math.abs(pickMass)) {
                    pick = r;
                    pickMass = mass;
                }
            }
            if (pick == null) break;
            String key = pick[0] + ":" + pick[1];
            int nSeen = touched.getOrDefault(key, 0);
            if (nSeen >= 3) {
                stuck.add(key);
                continue;
            }
            touched.put(key, nSeen + 1);

            double[] gfNow = sc.toGameFacings(y);
            Rows R = cache.forYaws(sc, spec, baseLin, exact, gfNow);
            InwardProjector proj = new InwardProjector(R, gfNow, cfg.restoreMargin);
            List<Step> steps = new ArrayList<Step>();
            int prevLo = -1;
            int prevHi = -1;
            for (int grow : FACE_GROWS) {
                int lo = Math.max(0, pick[0] - grow);
                int hi = Math.min(n - 1, pick[1] + grow);
                if (lo == prevLo && hi == prevHi) break;
                prevLo = lo;
                prevHi = hi;
                double[] target = flattenYaw(anchor, y, lo, hi);
                for (int t = 0; t < n; t++) dir[t] = Angles.wrapDelta(target[t] - y[t]);
                double[] pdir = proj.project(dir);
                double pn = 0.0;
                for (double v : pdir) pn = Math.max(pn, Math.abs(v));
                if (pn < 1.0e-12) continue;
                for (double frac = 1.0; frac >= 1.0 / 64.0; frac *= 0.5) {
                    if (frac < 1.0 && frac * pn < MIN_STEP_DEG) break;
                    steps.add(new Step(pdir, frac));
                }
            }
            double[] c = firstBetter(exact, sc, compiled, R, y, anchor, steps, cur, cfg, cancel);
            if (c == null) {
                stuck.add(key);
                continue;
            }
            TurnShape next = TurnShape.of(anchor, c);
            System.arraycopy(c, 0, y, 0, n);
            if (next.reversals < cur.reversals) touched.clear();
        }
    }

    private static boolean restoreExact(Rows R, ExactJumpModel exact, JumpPhysicsInputs sc,
                                        JumpConstraintCompiler.Compiled comp, double[] y, double margin,
                                        boolean[] frozen, Config cfg, AtomicBoolean cancel) {
        if (cfg != null && cfg.repairRows != null && (cfg.repairPrep == null || cfg.repairPrep.fullFactor != null)) {
            double[] r = DeWiggle.repair(exact, sc, comp, cfg.repairSpec, cfg.repairRows, cfg.repairPrep, y, -1, -1,
                    cfg.repairHeld, cancel);
            if (r != null) {
                System.arraycopy(r, 0, y, 0, y.length);
                return true;
            }
            return false;
        }
        return exactViol(exact, sc, comp, y) <= 0.0;
    }

    private static double exactViol(ExactJumpModel exact, JumpPhysicsInputs sc,
                                    JumpConstraintCompiler.Compiled comp, double[] y) {
        double[] gf = sc.toGameFacings(y);
        return comp.maxViolation(gf, exact.forward(sc, gf));
    }

    private static double[] deltas(double anchor, double[] y) {
        double[] d = new double[y.length];
        double prev = anchor;
        for (int i = 0; i < y.length; i++) {
            d[i] = Angles.wrapDelta(y[i] - prev);
            prev = y[i];
        }
        return d;
    }

    private static List<int[]> runSpans(double[] d) {
        List<int[]> out = new ArrayList<int[]>();
        int last = 0;
        int start = 0;
        for (int t = 0; t < d.length; t++) {
            if (Math.abs(d[t]) <= FLOOR_DEG) continue;
            int sg = d[t] > 0 ? 1 : -1;
            if (last == 0) {
                last = sg;
                start = t;
                continue;
            }
            if (sg != last) {
                out.add(new int[]{start, t - 1});
                last = sg;
                start = t;
            }
        }
        if (last != 0) out.add(new int[]{start, d.length - 1});
        return out;
    }

    private static double[] flattenYaw(double anchor, double[] y, int lo, int hi) {
        int n = y.length;
        double left = lo == 0 ? anchor : y[lo - 1];
        double right = hi + 1 < n ? y[hi + 1] : y[hi];
        int steps = hi + 1 < n ? hi - lo + 2 : hi - lo + 1;
        double span = Angles.wrapDelta(right - left);
        double[] c = y.clone();
        for (int k = lo; k <= hi; k++) c[k] = left + span * (k - lo + 1.0) / steps;
        return c;
    }

    private static final int INWARD_SWEEPS = 6;

    private static final class InwardProjector {
        private final int m;
        private final double[][] J;
        private final int[] rowLen;
        private final double[] gg;
        private final boolean[] eq;

        InwardProjector(Rows R, double[] gf, double margin) {
            int n = R.n;
            double[] ux = new double[n];
            double[] uz = new double[n];
            JumpLinearModel lin = R.lin;
            lin.inputVectorsFast(gf, ux, uz);
            List<Row> act = new ArrayList<Row>();
            for (Row r : R.rows) {
                double v = rowValue(r, gf, ux, uz) - r.nb;
                if (r.eq || v > -margin * 6.0) act.add(r);
            }
            this.m = act.size();
            if (m == 0) {
                this.J = null;
                this.rowLen = null;
                this.gg = null;
                this.eq = null;
                return;
            }
            this.J = new double[m][n];
            this.rowLen = new int[m];
            this.gg = new double[m];
            this.eq = new boolean[m];
            for (int i = 0; i < m; i++) {
                Row r = act.get(i);
                double[] row = J[i];
                rowGrad(r, ux, uz, row);
                int len = n;
                while (len > 0 && row[len - 1] == 0.0) len--;
                rowLen[i] = len;
                double s = 0.0;
                for (int t = 0; t < len; t++) s += row[t] * row[t];
                gg[i] = s;
                eq[i] = r.eq;
            }
        }

        double[] project(double[] dir) {
            double[] d = dir.clone();
            if (m == 0) return d;
            for (int sweep = 0; sweep < INWARD_SWEEPS; sweep++) {
                boolean changed = false;
                for (int i = 0; i < m; i++) {
                    if (gg[i] < 1.0e-20) continue;
                    double[] row = J[i];
                    int len = rowLen[i];
                    double s = 0.0;
                    for (int t = 0; t < len; t++) s += row[t] * d[t];
                    if (!eq[i] && s <= 0.0) continue;
                    if (Math.abs(s) < 1.0e-15) continue;
                    double f = s / gg[i];
                    for (int t = 0; t < len; t++) d[t] -= f * row[t];
                    changed = true;
                }
                if (!changed) break;
            }
            return d;
        }
    }

}

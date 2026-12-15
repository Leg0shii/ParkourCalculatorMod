package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverEngine;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.anglesolver.solver.CertifiedBnb;
import de.legoshi.parkourcalc.core.anglesolver.solver.ClosedFormSolve;
import de.legoshi.parkourcalc.core.anglesolver.profile.AttemptSampler;
import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraintCompiler;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraint;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpSpec;
import de.legoshi.parkourcalc.core.anglesolver.solver.Objective;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public final class DeepCheck {

    public static final long BUDGET_NANOS = 4_000_000_000L;
    private static final long MIN_SOLVE_NANOS = 60_000_000L;
    private static final int NODE_CAP = 1 << 20;

    private DeepCheck() {
    }

    public static double[] solve(ExactJumpModel exact, TurnProfileController.Current cur, TurnAttempt a,
                                 long budgetNanos, AtomicBoolean cancel) {
        TurnAttempt.Forecast f = a == null ? null : a.forecast;
        if (exact == null || cur == null || cur.snapshot == null || cur.landing == null || f == null || !f.hasState()) return null;
        JumpSpec full = cur.snapshot.spec;
        if (full.objective.isCustomAngle()) return null;
        int landingTick = cur.landing.tick - cur.startTick;
        JumpPhysicsInputs sc = full.asScenario();
        int n = Math.min(cur.n, Math.min(a.recorded, f.x.length));
        List<Integer> ticks = new ArrayList<Integer>();
        for (int t = 0; t < n; t++) {
            if (Double.isNaN(f.x[t]) || Double.isNaN(f.vx[t]) || Double.isNaN(a.yaws[t])) continue;
            boolean contact = !Double.isNaN(sc.slipAt(t));
            if (contact != f.ground[t]) continue;
            ticks.add(t);
        }
        if (ticks.isEmpty()) return null;
        double[] offsets = new double[cur.n];
        java.util.Arrays.fill(offsets, Double.NaN);
        AtomicBoolean cancelFlag = cancel != null ? cancel : new AtomicBoolean(false);
        double[] prevYaws = null;
        int prevTick = -1;
        long deadline = System.nanoTime() + budgetNanos;
        for (int i = ticks.size() - 1; i >= 0; i--) {
            if (cancelFlag.get()) return null;
            long left = deadline - System.nanoTime();
            long per = Math.max(MIN_SOLVE_NANOS, left / (i + 1));
            int t = ticks.get(i);
            if (t >= landingTick) continue;
            double[][] outBest = new double[1][];
            offsets[t] = offsetAt(exact, full, sc, cur.facing, landingTick, cur.pixelDeg, a, t, per, cancelFlag,
                    prevTick, prevYaws, outBest);
            if (outBest[0] != null) {
                prevYaws = outBest[0];
                prevTick = t;
            }
        }
        double floor = Double.NaN;
        for (int t = offsets.length - 1; t >= 0; t--) {
            if (Double.isNaN(offsets[t])) continue;
            if (!Double.isNaN(floor) && floor > offsets[t]) offsets[t] = floor;
            floor = offsets[t];
        }
        return offsets;
    }

    private static double offsetAt(ExactJumpModel exact, JumpSpec full, JumpPhysicsInputs sc, double[] facing,
                                   int landingTick, double pixelDeg, TurnAttempt a, int t, long nanos,
                                   AtomicBoolean cancel, int prevTick, double[] prevYaws, double[][] outBest) {
        TurnAttempt.Forecast f = a.forecast;
        JumpPhysicsInputs slice = sc.slice(t, f.x[t], sc.startPos.y, f.z[t], f.vx[t], 0.0, f.vz[t], (float) a.yaws[t]);
        List<JumpConstraint> shifted = new ArrayList<JumpConstraint>();
        for (JumpConstraint c : full.constraints) {
            if (c.mode == JumpConstraint.Mode.F) continue;
            if (c.t1 < t || (c.t2 != null && c.t2 < t)) continue;
            shifted.add(new JumpConstraint(c.mode, c.t1 - t, c.t2 == null ? null : Integer.valueOf(c.t2 - t), c.op, c.cmp,
                    c.rhs, c.name, c.pin));
        }
        Objective o = full.objective;
        int objTick = Math.max(0, Math.min(slice.numTicks, landingTick - t));
        Objective objective = new Objective(o.axis, o.sense, objTick, 0.0, null, o.type);
        JumpConstraint goal = AngleSolverEngine.selectLegalGoalWall(shifted, objective, new String[1]);
        if (goal == null) return Double.NaN;
        JumpSpec withWall = new JumpSpec(slice, shifted, objective);
        List<JumpConstraint> others = new ArrayList<JumpConstraint>(shifted);
        others.remove(goal);
        long end = System.nanoTime() + nanos;
        int m = slice.numTicks;
        double[] seed = new double[m];
        double shift = f.bestOffset == null || t >= f.bestOffset.length || Double.isNaN(f.bestOffset[t]) ? 0.0 : f.bestOffset[t];
        seed[0] = Angles.wrap(facing[t]);
        for (int k = 1; k < m; k++) seed[k] = Angles.wrap(facing[t + k] + shift);
        boolean max = o.sense == Objective.Sense.MAX;
        Grid grid = new Grid(exact, slice, others, objective, goal, max, pixelDeg);
        double best = grid.search(seed, end);
        if (a.yaws.length >= t + m) {
            double[] real = new double[m];
            for (int k = 0; k < m; k++) real[k] = a.yaws[t + k];
            best = Math.max(best, grid.search(real, end));
        }
        if (prevYaws != null && prevTick > t) {
            int gap = prevTick - t;
            if (gap + prevYaws.length == m) {
                double[] warm = new double[m];
                for (int k = 0; k < gap; k++) warm[k] = a.yaws[t + k];
                System.arraycopy(prevYaws, 0, warm, gap, prevYaws.length);
                best = Math.max(best, grid.search(warm, end));
            }
        }
        if (best >= 0.0) {
            outBest[0] = grid.bestYaws();
            return best;
        }
        double[] cfWall = ClosedFormSolve.optimize(exact, withWall, 0.0, cancel);
        if (cfWall != null) {
            best = Math.max(best, grid.search(cfWall, end));
            if (best >= 0.0) {
                outBest[0] = grid.bestYaws();
                return best;
            }
        }
        JumpSpec legal = new JumpSpec(slice, others, objective);
        double[] cfLegal = ClosedFormSolve.optimize(exact, legal, 0.0, cancel);
        if (cfLegal != null) {
            best = Math.max(best, grid.search(cfLegal, end));
            if (best >= 0.0) {
                outBest[0] = grid.bestYaws();
                return best;
            }
        }
        double[] bnbSeed = cfLegal != null ? cfLegal : (cfWall != null ? cfWall : seed);
        CertifiedBnb.Result r = run(exact, withWall, CertifiedBnb.Mode.FIRST_FEASIBLE, null, slice,
                Math.min(end, System.nanoTime() + nanos / 3), cancel);
        if (r.declined) {
            outBest[0] = grid.bestYaws();
            return Double.NaN;
        }
        if (r.feasible && r.yawsDeg != null) best = Math.max(best, grid.search(r.yawsDeg, end));
        if (best >= 0.0) {
            outBest[0] = grid.bestYaws();
            return best;
        }
        r = run(exact, legal, CertifiedBnb.Mode.OPTIMIZE, bnbSeed, slice, end, cancel);
        if (r.declined) {
            outBest[0] = grid.bestYaws();
            return best;
        }
        if (r.feasible && r.yawsDeg != null) best = Math.max(best, grid.search(r.yawsDeg, end));
        outBest[0] = grid.bestYaws();
        return best;
    }

    private static final class Grid {
        private static final int[] STEPS = {1, -1, 2, -2, 4, -4, 8, -8, 16, -16};
        private final ExactJumpModel exact;
        private final JumpPhysicsInputs slice;
        private final JumpConstraintCompiler.Compiled comp;
        private final int objTick;
        private final boolean axisX;
        private final double rhs;
        private final boolean max;
        private final double pixelDeg;
        private double[] cur;
        private double[] curGf;
        private ForwardPath curPath;
        private double[] work;
        private double[] workGf;
        private ForwardPath workPath;
        private double bestOverall = Double.NEGATIVE_INFINITY;
        private double[] bestOverallYaws;

        Grid(ExactJumpModel exact, JumpPhysicsInputs slice, List<JumpConstraint> others, Objective objective,
             JumpConstraint goal, boolean max, double pixelDeg) {
            this.exact = exact;
            this.slice = slice;
            this.comp = AttemptSampler.positionConstraints(new JumpSpec(slice, others, objective));
            this.objTick = objective.tick;
            this.axisX = objective.axis == JumpPhysicsInputs.Axis.X;
            this.rhs = goal.rhs;
            this.max = max;
            this.pixelDeg = pixelDeg;
            int m = slice.numTicks;
            this.cur = new double[m];
            this.curGf = new double[m];
            this.work = new double[m];
            this.workGf = new double[m];
            this.curPath = new ForwardPath(new double[m + 1], new double[m + 1], new double[m + 1],
                    new double[m + 1], new double[m + 1], new double[m + 1]);
            this.workPath = new ForwardPath(new double[m + 1], new double[m + 1], new double[m + 1],
                    new double[m + 1], new double[m + 1], new double[m + 1]);
            initPathOrigin(curPath, slice);
            initPathOrigin(workPath, slice);
        }

        private static void initPathOrigin(ForwardPath p, JumpPhysicsInputs sc) {
            p.posX[0] = sc.startPos.x;
            p.posY[0] = sc.startPos.y;
            p.posZ[0] = sc.startPos.z;
            p.velX[0] = sc.initialVelocity.x;
            p.velY[0] = sc.initialVelocity.y;
            p.velZ[0] = sc.initialVelocity.z;
        }

        double[] bestYaws() {
            return bestOverallYaws;
        }

        double search(double[] yawsAbs, long deadline) {
            int m = slice.numTicks;
            if (yawsAbs == null || yawsAbs.length != m) return Double.NaN;
            double start = slice.startYaw;
            for (int k = 0; k < m; k++) cur[k] = snap(yawsAbs[k], start);
            slice.toGameFacingsInto(cur, 0, m, curGf, slice.startYaw, (double) slice.startYaw);
            exact.stepRange(slice, curGf, 0, curPath);
            double best = evalPath(curGf, curPath);
            if (m == 0) {
                recordBest(best);
                return best;
            }

            System.arraycopy(cur, 0, work, 0, m);
            System.arraycopy(curGf, 0, workGf, 0, m);
            copyPath(curPath, workPath, m + 1);

            boolean improved = true;
            while (improved && System.nanoTime() < deadline) {
                improved = false;
                for (int k = 0; k < m && System.nanoTime() < deadline; k++) {
                    float seedEnt = k == 0 ? slice.startYaw : (float) curGf[k - 1];
                    double seedPrev = k == 0 ? (double) slice.startYaw : cur[k - 1];
                    boolean hasSuffix = k + 1 < m;
                    for (int step : STEPS) {
                        double d = step * pixelDeg;
                        work[k] = Angles.wrap(cur[k] + d);
                        if (hasSuffix) System.arraycopy(cur, k + 1, work, k + 1, m - k - 1);
                        slice.toGameFacingsInto(work, k, m, workGf, seedEnt, seedPrev);
                        exact.stepRange(slice, workGf, k, workPath);
                        double v = evalPath(workGf, workPath);
                        if (v > best) {
                            best = v;
                            double[] tc = cur; cur = work; work = tc;
                            double[] tg = curGf; curGf = workGf; workGf = tg;
                            ForwardPath tp = curPath; curPath = workPath; workPath = tp;
                            improved = true;
                        }
                        if (hasSuffix) {
                            for (int j = k; j < m; j++) work[j] = Angles.wrap(cur[j] + d);
                            slice.toGameFacingsInto(work, k, m, workGf, seedEnt, seedPrev);
                            exact.stepRange(slice, workGf, k, workPath);
                            v = evalPath(workGf, workPath);
                            if (v > best) {
                                best = v;
                                double[] tc = cur; cur = work; work = tc;
                                double[] tg = curGf; curGf = workGf; workGf = tg;
                                ForwardPath tp = curPath; curPath = workPath; workPath = tp;
                                improved = true;
                            }
                        }
                    }
                    work[k] = cur[k];
                    workGf[k] = curGf[k];
                    int k1 = k + 1;
                    workPath.posX[k1] = curPath.posX[k1];
                    workPath.posY[k1] = curPath.posY[k1];
                    workPath.posZ[k1] = curPath.posZ[k1];
                    workPath.velX[k1] = curPath.velX[k1];
                    workPath.velY[k1] = curPath.velY[k1];
                    workPath.velZ[k1] = curPath.velZ[k1];
                }
            }
            recordBest(best);
            return best;
        }

        private void recordBest(double v) {
            if (v > bestOverall) {
                bestOverall = v;
                bestOverallYaws = cur.clone();
            }
        }

        private static void copyPath(ForwardPath src, ForwardPath dst, int len) {
            System.arraycopy(src.posX, 0, dst.posX, 0, len);
            System.arraycopy(src.posY, 0, dst.posY, 0, len);
            System.arraycopy(src.posZ, 0, dst.posZ, 0, len);
            System.arraycopy(src.velX, 0, dst.velX, 0, len);
            System.arraycopy(src.velY, 0, dst.velY, 0, len);
            System.arraycopy(src.velZ, 0, dst.velZ, 0, len);
        }

        private double snap(double yaw, double start) {
            return Angles.wrap(start + Math.round(Angles.wrapDelta(yaw - start) / pixelDeg) * pixelDeg);
        }

        private double evalPath(double[] gf, ForwardPath p) {
            double viol = comp.maxViolation(gf, p);
            double achieved = axisX ? p.posX[objTick] : p.posZ[objTick];
            double off = max ? achieved - rhs : rhs - achieved;
            return viol > 0.0 ? Math.min(off, -viol) : off;
        }
    }

    private static CertifiedBnb.Result run(ExactJumpModel exact, JumpSpec spec, CertifiedBnb.Mode mode, double[] seed,
                                           JumpPhysicsInputs slice, long deadline, AtomicBoolean cancel) {
        CertifiedBnb.Config cfg = new CertifiedBnb.Config();
        cfg.mode = mode;
        cfg.nodeCap = NODE_CAP;
        cfg.polishCap = mode == CertifiedBnb.Mode.OPTIMIZE ? 12 : 2;
        cfg.cancel = cancel;
        cfg.deadlineNanos = deadline;
        if (seed != null) {
            cfg.seedYaws = seed;
            cfg.seedPx = slice.startPos.x;
            cfg.seedPz = slice.startPos.z;
        }
        return CertifiedBnb.solve(exact, spec, cfg);
    }
}

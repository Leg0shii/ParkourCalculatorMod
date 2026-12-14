package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Closed-form jump solve: the microsecond fast path tried ahead of the slower recovery stages.
 *
 *  <p>It exploits the proven structure (horizontal motion is linear in the per-tick input vectors; the
 *  only nonconvexity is each input's fixed modulus) by solving the convex Lagrangian dual
 *  ({@link CostateDualSolver}) to global optimality and recovering each tick's optimal yaw as the direction
 *  of its friction-propagated costate ({@link JumpLinearModel}). That is the entire continuous solve: a few
 *  microseconds, no search, no tuning.
 *
 *  <p>The continuous optimum hugs the active walls exactly; MC's 65536-bucket sine table then perturbs the
 *  realized path by ~1e-4 blocks, which could nudge a tight wall to the wrong side. So the walls are solved
 *  with a small inward margin and the result is re-checked on the byte-exact {@link ExactJumpModel}; the
 *  margin is grown geometrically until the quantized trajectory is strictly feasible. Each attempt is
 *  microseconds, so even several attempts stay far under a millisecond.
 *
 *  <p>Returns absolute wrapped facings strictly feasible on the exact model, or {@code null} when the
 *  closed form does not apply (facing walls beyond {@link FacingPrefold} pins and dF=0 chains) or cannot
 *  certify feasibility; the caller then falls back
 *  ({@link SlpSolve}, then the recovery stages), so this only ever makes solving faster, never less
 *  reliable. Optimizing into a same-axis wall degenerates the dual's recovery, which is why one
 *  direction can fail here while the opposite certifies (docs/research/angle-solver.md 2.1.1). */
public final class ClosedFormSolve {

    private ClosedFormSolve() {
    }

    public static final class Config {
        /** Inward wall margins (blocks) tried in order; the first that yields exact feasibility wins. The
         *  smallest feasible margin gives the best objective. 0 is tried first in case quantization happens to
         *  land safe; the rest cover the ~1e-4 sine-table perturbation with headroom. */
        public double[] margins = {0.0, 1.0e-4, 3.0e-4, 6.0e-4, 1.2e-3, 2.5e-3, 5.0e-3, 1.0e-2};

        /** Robust (centered) margins, largest first: the first margin that certifies is the realized clearance
         *  on every active wall. For surrogate-objective solves (lead-in windows), where hugging walls commits
         *  fragile seam states. */
        public double[] marginsRobust = {5.0e-2, 2.0e-2, 1.0e-2, 5.0e-3, 1.2e-3, 3.0e-4, 0.0};

        public int maxInertiaPasses = 4;

        public int rungStallLimit = 2;
    }

    static final int CROSS_SIGN_CAP = 4;

    public static final class Result {
        public final double[] yaws;
        public final double violation;
        public final boolean feasible;
        final double[] amp;
        final double[] phase;

        Result(double[] yaws, double violation, boolean feasible) {
            this(yaws, violation, feasible, null, null);
        }

        Result(double[] yaws, double violation, boolean feasible, double[] amp, double[] phase) {
            this.yaws = yaws;
            this.violation = violation;
            this.feasible = feasible;
            this.amp = amp;
            this.phase = phase;
        }
    }

    public static double[] optimize(ExactJumpModel exact, JumpSpec spec, double feasTol, AtomicBoolean cancel) {
        return optimize(exact, spec, feasTol, cancel, new Config());
    }

    public static double[] optimize(ExactJumpModel exact, JumpSpec spec, double feasTol, AtomicBoolean cancel,
                                    Config cfg) {
        Result r = optimizeReturning(exact, spec, feasTol, cancel, cfg.margins, true, cfg);
        return r != null && r.feasible ? r.yaws : null;
    }

    public static double[] optimizeWithPattern(ExactJumpModel exact, JumpSpec spec, double feasTol,
                                               AtomicBoolean cancel, boolean[] zeroX, boolean[] zeroZ) {
        Config cfg = new Config();
        JumpPhysicsInputs sc = spec.asScenario();
        YawOrder order = carriedOrder(spec, sc);
        Result r = order != null
                ? solveOrdered(exact, spec, sc, feasTol, cancel, cfg.margins, true, cfg, order, zeroX, zeroZ)
                : solvePatterned(exact, spec, sc, feasTol, cancel, cfg, zeroX, zeroZ);
        return r != null && r.feasible ? r.yaws : null;
    }

    private static Result solvePatterned(ExactJumpModel exact, JumpSpec spec, JumpPhysicsInputs sc, double feasTol,
                                         AtomicBoolean cancel, Config cfg, boolean[] zeroX, boolean[] zeroZ) {
        JumpLinearModel baseLin = new JumpLinearModel(sc);
        FacingPrefold pre = FacingPrefold.analyze(spec.constraints, baseLin);
        if (pre == null) return null;
        JumpConstraintCompiler.Compiled compiled = JumpConstraintCompiler.compile(spec);
        for (int[] signs : crossSignCombos(spec.constraints)) {
            Result rs = runLadder(exact, spec, sc, baseLin, compiled, feasTol, cancel, cfg.margins, true, zeroX, zeroZ,
                    cfg, pre, signs);
            if (rs != null && rs.feasible) return rs;
            if (cancel.get()) break;
        }
        return null;
    }

    /** Like {@link #optimize}, but prefers clearance over objective: the result keeps the largest
     *  certifiable uniform distance from every wall. */
    public static double[] optimizeRobust(ExactJumpModel exact, JumpSpec spec, double feasTol, AtomicBoolean cancel) {
        Config cfg = new Config();
        Result r = optimizeReturning(exact, spec, feasTol, cancel, cfg.marginsRobust, false, cfg);
        return r != null && r.feasible ? r.yaws : null;
    }

    public static Result optimizeRobustGraded(ExactJumpModel exact, JumpSpec spec, double feasTol, AtomicBoolean cancel) {
        Config cfg = new Config();
        return optimizeReturning(exact, spec, feasTol, cancel, cfg.marginsRobust, false, cfg);
    }

    private static final double SCAN_COARSE_STEP = 1.0;
    private static final double[] SCAN_REFINE_STEPS = {0.1, 0.01, 0.001};
    private static final double SCAN_ARC_STEP = 0.01;
    private static final double SCAN_ARC_TOL = 2.0e-3;
    private static final int SCAN_MAX_CANDIDATES = 240;

    private static Result optimizeReturning(ExactJumpModel exact, JumpSpec spec, double feasTol, AtomicBoolean cancel,
                                            double[] margins, boolean ascending, Config cfg) {
        JumpPhysicsInputs sc = spec.asScenario();
        YawOrder order = carriedOrder(spec, sc);
        if (order != null) return solveOrdered(exact, spec, sc, feasTol, cancel, margins, ascending, cfg, order, null, null);
        return solveStripped(exact, spec, sc, feasTol, cancel, margins, ascending, cfg, true);
    }

    private static YawOrder carriedOrder(JumpSpec spec, JumpPhysicsInputs sc) {
        if (!JumpLinearModel.hasFacingWall(spec.constraints)) return null;
        YawOrder order = YawOrder.carry(spec.constraints, YawTies.of(spec.constraints, sc.numTicks), sc.numTicks);
        return order == null || order.isEmpty() ? null : order;
    }

    private static Result solveOrdered(ExactJumpModel exact, JumpSpec spec, JumpPhysicsInputs sc, double feasTol,
                                       AtomicBoolean cancel, double[] margins, boolean ascending, Config cfg,
                                       YawOrder order, boolean[] zeroX, boolean[] zeroZ) {
        long t0 = SolveClock.nanoTime();
        JumpConstraintCompiler.Compiled full = JumpConstraintCompiler.compile(spec);
        List<JumpConstraint> base = order.stripped(spec.constraints);
        int n = sc.numTicks;
        JumpLinearModel lin = new JumpLinearModel(sc);
        int links = order.links().size();
        int bounds = order.bounds().size();
        boolean[] tie = new boolean[links];
        boolean[] pinLo = new boolean[bounds];
        boolean[] pinHi = new boolean[bounds];
        Result best = null;
        double bestObj = 0.0;
        Result least = null;
        int rounds = 0;
        for (int round = 0; round < YawOrder.ORDER_ROUNDS; round++) {
            if (cancel.get()) break;
            rounds++;
            List<JumpConstraint> active = order.withTies(base, tie, pinLo, pinHi);
            JumpSpec work = new JumpSpec(sc, active, spec.objective);
            Result r = zeroX == null
                    ? solveStripped(exact, work, sc, feasTol, cancel, margins, ascending, cfg, false)
                    : solvePatterned(exact, work, sc, feasTol, cancel, cfg, zeroX, zeroZ);
            if (r == null) break;
            r = new Result(YawOrder.carryFreeTicks(lin, sc.startYaw, r.yaws), r.violation, r.feasible, r.amp, r.phase);
            double viol = violOnExact(exact, sc, full, r.yaws);
            if (least == null || viol < least.violation) least = new Result(r.yaws, viol, false);
            boolean feasible = viol <= feasTol;
            boolean[] nextTie = tie.clone();
            boolean[] nextLo = pinLo.clone();
            boolean[] nextHi = pinHi.clone();
            boolean fixedPoint = false;
            double[] ordered = null;
            if (feasible) {
                double o = objectiveOf(exact, spec, sc, r.yaws);
                if (best == null || (spec.objective.sense == Objective.Sense.MAX ? o > bestObj : o < bestObj)) {
                    best = new Result(r.yaws, viol, true);
                    bestObj = o;
                }
            }
            if (r.amp != null) {
                YawTies ties = JumpLinearModel.hasFacingWall(active) ? YawTies.of(active, n) : null;
                ordered = YawOrderDp.orderedYaws(order, ties, n, r.amp, r.phase);
                if (ordered == null) {
                    if (SolverTrace.on()) SolverTrace.log("CF", "ordered round=%d dp declined", round);
                    break;
                }
                order.structureOf(ordered, nextTie, nextLo, nextHi);
                fixedPoint = Arrays.equals(nextTie, tie) && Arrays.equals(nextLo, pinLo) && Arrays.equals(nextHi, pinHi);
            } else {
                fixedPoint = true;
            }
            if (SolverTrace.on()) {
                SolverTrace.log("CF", "ordered round=%d ties=%s viol=%.3e feasible=%s next=%s fixed=%s dp=%s fold=%s",
                        round, YawOrder.flags(tie), viol, feasible, YawOrder.flags(nextTie), fixedPoint,
                        r.amp == null ? "-" : turns(order, ordered), turns(order, r.yaws));
            }
            if (fixedPoint && feasible) break;
            if (fixedPoint) {
                order.structureOf(r.yaws, nextTie, nextLo, nextHi);
                for (int l = 0; l < links; l++) nextTie[l] |= tie[l];
                for (int b = 0; b < bounds; b++) {
                    nextLo[b] |= pinLo[b];
                    nextHi[b] |= pinHi[b];
                }
                if (Arrays.equals(nextTie, tie) && Arrays.equals(nextLo, pinLo) && Arrays.equals(nextHi, pinHi)) break;
            }
            tie = nextTie;
            pinLo = nextLo;
            pinHi = nextHi;
        }
        if (SolverTrace.on()) {
            SolverTrace.log("CF", "ordered %s rounds=%d viol=%s us=%.1f",
                    best != null ? "solved" : "miss", rounds,
                    least == null ? "none" : SolverTrace.fmt("%.3e", least.violation), (SolveClock.nanoTime() - t0) / 1e3);
        }
        return best != null ? best : least;
    }

    private static String turns(YawOrder order, double[] yaws) {
        if (yaws == null) return "null";
        StringBuilder sb = new StringBuilder();
        for (YawOrder.Link l : order.links()) {
            if (l.laterTick() >= yaws.length) continue;
            sb.append(SolverTrace.fmt("%.3f", Angles.wrapDelta(yaws[l.hiTick] - yaws[l.loTick]))).append(' ');
        }
        return sb.toString().trim();
    }

    private static double objectiveOf(ExactJumpModel exact, JumpSpec spec, JumpPhysicsInputs sc, double[] yaws) {
        return spec.objective.evaluate(exact.forward(sc, sc.toGameFacings(yaws)));
    }

    private static void costates(JumpLinearModel lin, double[] cx, double[] cz, List<JumpLinearModel.Wall> walls,
                                 double[] lambda, double[] amp, double[] phase) {
        int n = lin.n;
        double[] gx = cx.clone();
        double[] gz = cz.clone();
        for (int j = 0; j < walls.size(); j++) {
            double lj = lambda[j];
            if (lj == 0.0) continue;
            JumpLinearModel.Wall w = walls.get(j);
            if (w.axis == 0) {
                for (int t = 0; t < n; t++) gx[t] -= lj * w.coef[t];
            } else if (w.axis == 1) {
                for (int t = 0; t < n; t++) gz[t] -= lj * w.coef[t];
            } else {
                if (w.coefX != null) for (int t = 0; t < n; t++) gx[t] -= lj * w.coefX[t];
                if (w.coefZ != null) for (int t = 0; t < n; t++) gz[t] -= lj * w.coefZ[t];
            }
        }
        for (int t = 0; t < n; t++) {
            amp[t] = lin.mMag(t) * StrictMath.sqrt(gx[t] * gx[t] + gz[t] * gz[t]);
            phase[t] = lin.recoverYawDeg(t, gx[t], gz[t]);
        }
    }

    private static Result solveStripped(ExactJumpModel exact, JumpSpec spec, JumpPhysicsInputs sc, double feasTol,
                                        AtomicBoolean cancel, double[] margins, boolean ascending, Config cfg,
                                        boolean scanOnMiss) {
        // The linear model represents only position (X/Z) walls. Facing pins and dF chains prefold into
        // it (eliminated constants / merged direction variables); when the folded ladder lands infeasible
        // on a chain the merge cannot take (key-combo changes or turn offsets), the chain's anchor yaw is
        // scanned instead; any other facing wall bails.
        JumpLinearModel linA = new JumpLinearModel(sc);
        FacingPrefold pre = FacingPrefold.analyze(spec.constraints, linA);
        if (pre == null) return null;
        Result folded = solveWithPrefold(exact, spec, sc, linA, feasTol, cancel, margins, ascending, cfg, pre);
        if (!scanOnMiss || (folded != null && folded.feasible) || cancel.get()) return folded;
        FacingPrefold.ChainScan scan = FacingPrefold.scannable(spec.constraints, linA);
        if (scan == null) return folded;
        Result scanned = scanChain(exact, spec, sc, linA, feasTol, cancel, margins, ascending, cfg, scan);
        if (scanned == null) return folded;
        if (folded == null || scanned.feasible || scanned.violation < folded.violation) return scanned;
        return folded;
    }

    private static Result scanChain(ExactJumpModel exact, JumpSpec spec, JumpPhysicsInputs sc, JumpLinearModel baseLin,
                                    double feasTol, AtomicBoolean cancel, double[] margins, boolean ascending,
                                    Config cfg, FacingPrefold.ChainScan scan) {
        long t0 = SolveClock.nanoTime();
        double[] thetas = candidateThetas(spec, baseLin, scan, null);
        if (thetas == null) {
            if (SolverTrace.on()) SolverTrace.log("CF", "chain scan trivially infeasible");
            return null;
        }
        boolean max = spec.objective.sense == Objective.Sense.MAX;
        Result bestFeas = null;
        double bestScore = 0.0;
        double bestTheta = Double.NaN;
        Result bestInfeas = null;
        for (double th : thetas) {
            if (cancel.get()) break;
            Result r = solveWithPrefold(exact, spec, sc, baseLin, feasTol, cancel, margins, ascending, cfg, scan.at(th));
            if (r == null) continue;
            if (!r.feasible) {
                if (bestInfeas == null || r.violation < bestInfeas.violation) bestInfeas = r;
                continue;
            }
            double score = scanScore(exact, spec, sc, r.yaws);
            if (bestFeas == null || (max ? score > bestScore : score < bestScore)) {
                bestFeas = r;
                bestScore = score;
                bestTheta = th;
            }
        }
        if (bestFeas != null) {
            for (double step : SCAN_REFINE_STEPS) {
                double center = bestTheta;
                for (int i = -9; i <= 9 && !cancel.get(); i++) {
                    if (i == 0) continue;
                    double th = center + i * step;
                    Result r = solveWithPrefold(exact, spec, sc, baseLin, feasTol, cancel, margins, ascending, cfg, scan.at(th));
                    if (r == null || !r.feasible) continue;
                    double score = scanScore(exact, spec, sc, r.yaws);
                    if (max ? score > bestScore : score < bestScore) {
                        bestFeas = r;
                        bestScore = score;
                        bestTheta = th;
                    }
                }
            }
        }
        if (SolverTrace.on()) {
            SolverTrace.log("CF", "chain scan %s theta=%s cands=%d ms=%.1f",
                    bestFeas != null ? "solved" : "miss",
                    bestFeas != null ? SolverTrace.fmt("%.4f", bestTheta) : "-",
                    thetas.length, (SolveClock.nanoTime() - t0) / 1e6);
        }
        return bestFeas != null ? bestFeas : bestInfeas;
    }

    private static double scanScore(ExactJumpModel exact, JumpSpec spec, JumpPhysicsInputs sc, double[] yaws) {
        double o = spec.objective.evaluate(exact.forward(sc, sc.toGameFacings(yaws)));
        return spec.objective.scored(o, sc.startYaw, yaws);
    }

    /** Candidate anchor yaws for the open chain. Walls whose every contributing tick is pinned or in the
     *  chain have a value that is an exact sinusoid {@code A cos t + B sin t + C} of the anchor, so the
     *  feasible anchor set is localized analytically first; the ladder then runs only inside those arcs
     *  (plus the near-miss minimum). Without any chain-determined wall the whole circle is sampled
     *  coarsely. Returns null when a constant wall is violated (no anchor can fix it). */
    static double[] candidateThetas(JumpSpec spec, JumpLinearModel lin, FacingPrefold.ChainScan scan,
                                    StartBox translationBox) {
        boolean[] trivialInfeasible = {false};
        List<JumpLinearModel.Wall> walls = lin.compileAxisWalls(spec.constraints, 0.0, trivialInfeasible);
        if (trivialInfeasible[0]) return null;
        SolveClock.charge(SolveClock.SUPPORT, (long) walls.size() * lin.n);
        double halfX = translationBox == null ? 0.0 : 0.5 * (translationBox.pxHi - translationBox.pxLo);
        double halfZ = translationBox == null ? 0.0 : 0.5 * (translationBox.pzHi - translationBox.pzLo);

        List<double[]> hard = new ArrayList<double[]>();
        for (JumpLinearModel.Wall w : walls) {
            double a = 0.0;
            double b = 0.0;
            double c = -w.bPrime;
            boolean chainOnly = true;
            for (int t = 0; t < lin.n; t++) {
                double k = w.coef[t];
                if (k == 0.0) continue;
                if (scan.openMember(t)) {
                    double m = scan.magnitude(t);
                    double phi = scan.phaseRad(t);
                    if (w.axis == 0) {
                        a += k * m * StrictMath.cos(phi);
                        b -= k * m * StrictMath.sin(phi);
                    } else {
                        a += k * m * StrictMath.sin(phi);
                        b += k * m * StrictMath.cos(phi);
                    }
                } else if (scan.pinnedMember(t)) {
                    c += k * scan.pinnedInput(t, w.axis);
                } else {
                    chainOnly = false;
                    break;
                }
            }
            if (!chainOnly) continue;
            double slack = Math.abs(w.p0coef) * (w.axis == 0 ? halfX : halfZ);
            if (a == 0.0 && b == 0.0) {
                boolean ok = w.eq ? Math.abs(c) <= slack : c <= slack;
                if (!ok) return null;
                continue;
            }
            hard.add(new double[]{a, b, c, w.eq ? 1.0 : 0.0, slack});
        }

        List<Double> cands = new ArrayList<Double>();
        if (hard.isEmpty()) {
            for (double th = -180.0; th < 180.0; th += SCAN_COARSE_STEP) cands.add(th);
        } else {
            List<double[]> arcs = new ArrayList<double[]>(4);
            arcs.add(new double[]{-180.0, 180.0});
            double maxR = 0.0;
            for (double[] h : hard) {
                double r = StrictMath.hypot(h[0], h[1]);
                if (r > maxR) maxR = r;
                if (arcs.isEmpty()) continue;
                double phiDeg = StrictMath.atan2(h[1], h[0]) * (180.0 / Math.PI);
                double tol = h[4] + SCAN_ARC_TOL;
                arcs = intersectCosLe(arcs, phiDeg, (tol - h[2]) / r);
                if (h[3] > 0.0 && !arcs.isEmpty()) {
                    arcs = intersectCosLe(arcs, phiDeg + 180.0, (tol + h[2]) / r);
                }
            }
            if (!arcs.isEmpty()) {
                for (double[] arc : arcs) addArc(cands, arc[0], arc[1]);
                double bestViol = Double.POSITIVE_INFINITY;
                double bestTh = cands.get(0);
                for (int i = 0; i < cands.size(); i++) {
                    double th = cands.get(i);
                    double v = hardViol(hard, th);
                    if (v < bestViol) {
                        bestViol = v;
                        bestTh = th;
                    }
                }
                cands.add(bestTh);
            } else {
                cands.add(minHardViolTheta(hard, maxR));
            }
        }
        if (cands.size() > SCAN_MAX_CANDIDATES) {
            List<Double> thinned = new ArrayList<Double>(SCAN_MAX_CANDIDATES);
            for (int i = 0; i < SCAN_MAX_CANDIDATES; i++) {
                thinned.add(cands.get((int) ((long) i * cands.size() / SCAN_MAX_CANDIDATES)));
            }
            cands = thinned;
        }
        double[] out = new double[cands.size()];
        for (int i = 0; i < out.length; i++) out[i] = cands.get(i);
        return out;
    }

    private static List<double[]> intersectCosLe(List<double[]> arcs, double phiDeg, double rhs) {
        if (rhs >= 1.0) return arcs;
        if (rhs < -1.0 - 1.0e-12) return new ArrayList<double[]>(0);
        double clamped = rhs < -1.0 ? -1.0 : rhs;
        double alphaDeg = StrictMath.acos(clamped) * (180.0 / Math.PI);
        double pad = 1.0e-7;
        double lo = phiDeg + alphaDeg - pad;
        double hi = phiDeg + 360.0 - alphaDeg + pad;
        if (hi - lo >= 360.0) return arcs;
        while (lo < -180.0) { lo += 360.0; hi += 360.0; }
        while (lo >= 180.0) { lo -= 360.0; hi -= 360.0; }
        List<double[]> out = new ArrayList<double[]>(arcs.size() + 1);
        if (hi <= 180.0) {
            for (double[] a : arcs) {
                double l = a[0] > lo ? a[0] : lo;
                double r = a[1] < hi ? a[1] : hi;
                if (l <= r) out.add(new double[]{l, r});
            }
        } else {
            double hiWrap = hi - 360.0;
            for (double[] a : arcs) {
                double l1 = a[0] > -180.0 ? a[0] : -180.0;
                double r1 = a[1] < hiWrap ? a[1] : hiWrap;
                if (l1 <= r1) out.add(new double[]{l1, r1});
                double l2 = a[0] > lo ? a[0] : lo;
                double r2 = a[1] < 180.0 ? a[1] : 180.0;
                if (l2 <= r2) out.add(new double[]{l2, r2});
            }
        }
        return out;
    }

    private static double hardViol(List<double[]> hard, double thDeg) {
        double rad = thDeg * (Math.PI / 180.0);
        double cos = StrictMath.cos(rad);
        double sin = StrictMath.sin(rad);
        double viol = 0.0;
        for (int i = 0; i < hard.size(); i++) {
            double[] h = hard.get(i);
            double s = h[0] * cos + h[1] * sin + h[2];
            double v = (h[3] > 0.0 ? Math.abs(s) : Math.max(0.0, s)) - h[4];
            if (v > viol) viol = v;
        }
        return viol;
    }

    private static double minHardViolTheta(List<double[]> hard, double maxR) {
        double[] coarse = new double[361];
        double bestViol = Double.POSITIVE_INFINITY;
        double bestTh = 0.0;
        for (int i = 0; i <= 360; i++) {
            double th = -180.0 + i;
            double v = hardViol(hard, th);
            coarse[i] = v;
            if (v < bestViol) {
                bestViol = v;
                bestTh = th;
            }
        }
        double lip1 = maxR * (Math.PI / 180.0);
        double lip01 = lip1 * 0.1;
        double cutoff = bestViol + lip1;
        for (int i = 0; i <= 360; i++) {
            if (coarse[i] > cutoff) continue;
            double center = -180.0 + i;
            double lo1 = Math.max(-180.0, center - 0.5);
            double hi1 = Math.min(180.0, center + 0.5);
            double localBestV = Double.POSITIVE_INFINITY;
            double localBestTh = center;
            for (double th = lo1; th <= hi1 + 1.0e-9; th += 0.1) {
                double v = hardViol(hard, th);
                if (v < localBestV) {
                    localBestV = v;
                    localBestTh = th;
                }
                if (v < bestViol) {
                    bestViol = v;
                    bestTh = th;
                }
            }
            if (localBestV <= bestViol + lip01) {
                double lo2 = Math.max(-180.0, localBestTh - 0.1);
                double hi2 = Math.min(180.0, localBestTh + 0.1);
                for (double th = lo2; th <= hi2 + 1.0e-9; th += SCAN_ARC_STEP) {
                    double v = hardViol(hard, th);
                    if (v < bestViol) {
                        bestViol = v;
                        bestTh = th;
                    }
                }
            }
        }
        return bestTh;
    }

    private static void addArc(List<Double> cands, double from, double to) {
        double span = to - from;
        if (span <= SCAN_ARC_STEP) {
            cands.add(0.5 * (from + to));
            return;
        }
        int samples = Math.max(3, 1 + (int) Math.ceil(span / SCAN_COARSE_STEP));
        for (int i = 0; i < samples; i++) {
            cands.add(from + span * i / (samples - 1));
        }
    }

    private static Result solveWithPrefold(ExactJumpModel exact, JumpSpec spec, JumpPhysicsInputs sc,
                                           JumpLinearModel baseLin, double feasTol, AtomicBoolean cancel,
                                           double[] margins, boolean ascending, Config cfg, FacingPrefold pre) {
        long t0 = SolveClock.nanoTime();
        JumpConstraintCompiler.Compiled compiled = JumpConstraintCompiler.compile(spec);

        int n = sc.numTicks;
        boolean[] zeroX = null;
        boolean[] zeroZ = null;
        Result best = null;
        for (int pass = 0; pass < cfg.maxInertiaPasses; pass++) {
            if (SolverTrace.on()) {
                SolverTrace.log("CF", "pass=%d pattern=%s n=%d m=%d %s",
                        pass, SolverTrace.patternLabel(zeroX, zeroZ), n, spec.constraints.size(),
                        ascending ? "ascending" : "robust");
            }
            Result r = null;
            for (int[] signs : crossSignCombos(spec.constraints)) {
                Result rs = runLadder(exact, spec, sc, baseLin, compiled, feasTol, cancel, margins, ascending, zeroX, zeroZ, cfg, pre, signs);
                if (rs != null && (r == null || rs.feasible || rs.violation < r.violation)) r = rs;
                if ((r != null && r.feasible) || cancel.get()) break;
            }
            if (r == null) {
                if (SolverTrace.on()) SolverTrace.log("CF", "pass=%d ladder empty (trivial/unbounded/cancel)", pass);
                break;
            }
            if (r.feasible) return r;
            boolean improved = best == null || r.violation < best.violation;
            if (best == null || r.violation < best.violation) best = r;
            if (pass > 0 && !improved) {
                if (SolverTrace.on()) SolverTrace.log("CF", "pass=%d no improvement (viol=%.3e), stop", pass, r.violation);
                break;
            }

            boolean[] nzx = new boolean[n];
            boolean[] nzz = new boolean[n];
            baseLin.zeroingPattern(r.yaws, exact.inertiaThreshold(), exact.perAxisInertia(), nzx, nzz);
            if (!patternEffective(sc, nzx, nzz)) {
                if (SolverTrace.on()) SolverTrace.log("CF", "pass=%d pattern %s ineffective, stop", pass, SolverTrace.patternLabel(nzx, nzz));
                break;
            }
            if (patternEquals(zeroX, nzx) && patternEquals(zeroZ, nzz)) {
                if (SolverTrace.on()) SolverTrace.log("CF", "pass=%d pattern fixed point, stop", pass);
                break;
            }
            zeroX = nzx;
            zeroZ = nzz;
        }
        if (SolverTrace.on()) {
            SolverTrace.log("CF", "fallback bestViol=%s us=%.1f",
                    best == null ? "none" : SolverTrace.fmt("%.3e", best.violation), (SolveClock.nanoTime() - t0) / 1e3);
        }
        return best;
    }

    public static List<int[]> crossSignCombos(List<JumpConstraint> constraints) {
        int k = JumpLinearModel.crossAxisCount(constraints);
        List<int[]> out = new ArrayList<>();
        if (k == 0) {
            out.add(new int[0]);
            return out;
        }
        int enumerated = Math.min(k, CROSS_SIGN_CAP);
        int combos = 1 << enumerated;
        List<Integer> order = new ArrayList<>();
        order.add(0);
        order.add(combos - 1);
        for (int i = 1; i < combos - 1; i++) order.add(i);
        for (int i : order) {
            int[] signs = JumpLinearModel.crossSignsAll(constraints, 1);
            for (int j = 0; j < enumerated; j++) if (((i >> j) & 1) != 0) signs[j] = -1;
            out.add(signs);
        }
        return out;
    }

    private static boolean patternEffective(JumpPhysicsInputs sc, boolean[] zeroX, boolean[] zeroZ) {
        for (int t = 0; t < zeroX.length; t++) {
            if (zeroX[t] && (t > 0 || sc.initialVelocity.x != 0.0)) return true;
            if (zeroZ[t] && (t > 0 || sc.initialVelocity.z != 0.0)) return true;
        }
        return false;
    }

    private static Result runLadder(ExactJumpModel exact, JumpSpec spec, JumpPhysicsInputs sc,
                                    JumpLinearModel baseLin, JumpConstraintCompiler.Compiled compiled,
                                    double feasTol, AtomicBoolean cancel, double[] margins, boolean ascending,
                                    boolean[] zeroX, boolean[] zeroZ, Config cfg, FacingPrefold pre, int[] crossSigns) {
        JumpLinearModel lin = (zeroX == null && zeroZ == null) ? baseLin : baseLin.withPattern(zeroX, zeroZ);
        double[] cx = new double[lin.n];
        double[] cz = new double[lin.n];
        lin.objectiveVectors(spec.objective, cx, cz);

        boolean[] trivialInfeasible = {false};
        List<JumpLinearModel.Wall> walls = lin.compileWalls(spec.constraints, 0.0, trivialInfeasible, crossSigns);
        if (trivialInfeasible[0]) return null;
        double vBound = exact.perAxisInertia() ? exact.inertiaThreshold()
                : exact.inertiaThreshold() / StrictMath.sqrt(2.0);
        walls.addAll(lin.velocityWalls(vBound));

        FacingPrefold.Reduced red = pre.reduce(cx, cz, lin.mMagAll(), walls);
        if (!pre.isIdentity() && SolverTrace.on()) {
            SolverTrace.log("CF", "prefold pinned=%d vars=%d of n=%d", pre.pinnedTicks(), red.n, lin.n);
        }
        CostateDualSolver solver = new CostateDualSolver(red.n, red.cx, red.cz, red.mMag, red.walls);

        // Each rung warm-starts from the previous margin's multipliers, so the ladder costs barely more
        // than a single solve.
        double bestViol = Double.POSITIVE_INFINITY;
        double[] bestYaws = null;
        double[] bestLambda = null;
        double[] warm = null;
        int rungStall = 0;
        for (double margin : margins) {
            if (cancel.get()) return null;
            CostateDualSolver.Result r = solver.solve(margin, warm);
            // Dual unbounded -> primal infeasible; infeasibility is monotone in the margin, so ascending
            // stops while the descending (robust) ladder keeps trying smaller rungs.
            if (r == null) {
                if (SolverTrace.on()) SolverTrace.log("CF", "rung margin=%.2e dual unbounded%s", margin, ascending ? ", ladder stop" : "");
                if (ascending) break;
                continue;
            }
            warm = r.lambda;

            double[] yaws = pre.expand(lin, spec.objective, r);
            double viol = violOnExact(exact, sc, compiled, yaws);
            if (SolverTrace.on()) {
                SolverTrace.log("CF", "rung margin=%.2e iters=%d pg=%.3e dual=%.9f viol=%.3e%s",
                        margin, solver.lastIters, solver.lastPgres, r.value, viol,
                        viol <= feasTol ? " certified" : "");
            }
            if (viol < bestViol) {
                bestViol = viol;
                bestYaws = yaws;
                bestLambda = r.lambda;
                rungStall = 0;
            } else {
                rungStall++;
            }
            if (viol <= feasTol) {
                return withCostates(new Result(yaws, viol, true), lin, cx, cz, walls, r.lambda);
            }
            if (ascending && rungStall >= cfg.rungStallLimit) {
                if (SolverTrace.on()) SolverTrace.log("CF", "ladder stalled after margin=%.2e (bestViol=%.3e)", margin, bestViol);
                break;
            }
        }
        if (bestYaws == null) return null;
        return withCostates(new Result(bestYaws, bestViol, false), lin, cx, cz, walls, bestLambda);
    }

    private static Result withCostates(Result r, JumpLinearModel lin, double[] cx, double[] cz,
                                       List<JumpLinearModel.Wall> walls, double[] lambda) {
        double[] amp = new double[lin.n];
        double[] phase = new double[lin.n];
        costates(lin, cx, cz, walls, lambda, amp, phase);
        return new Result(r.yaws, r.violation, r.feasible, amp, phase);
    }

    private static boolean patternEquals(boolean[] a, boolean[] b) {
        int n = b.length;
        for (int t = 0; t < n; t++) {
            boolean av = a != null && a[t];
            if (av != b[t]) return false;
        }
        return true;
    }

    /** Weak-duality bound on the spec's objective in world coordinates: no feasible path can land beyond
     *  it. Valid even where the dual's recovery degenerates, so it certifies a primally-found solution
     *  without a search. {@code NaN} when no bound applies (facing walls, violated constant, unbounded). */
    public static double dualBound(JumpSpec spec) {
        if (!CertifiedBnb.relaxationCoversScenario(spec.asScenario())) return Double.NaN;
        return linearReach(spec);
    }

    static double linearReach(JumpSpec spec) {
        boolean facing = JumpLinearModel.hasFacingWall(spec.constraints);
        JumpPhysicsInputs sc = spec.asScenario();
        JumpLinearModel lin = new JumpLinearModel(sc);
        FacingPrefold pre = null;
        if (facing) {
            if (!FacingPrefold.exactPins(spec.constraints)) return Double.NaN;
            pre = FacingPrefold.analyze(spec.constraints, lin);
            if (pre == null || !pre.exactLinks()) return Double.NaN;
        }
        double[] cx = new double[lin.n];
        double[] cz = new double[lin.n];
        lin.objectiveVectors(spec.objective, cx, cz);
        boolean[] trivialInfeasible = {false};
        List<JumpLinearModel.Wall> axisWalls = lin.compileAxisWalls(spec.constraints, 0.0, trivialInfeasible);
        if (trivialInfeasible[0]) return Double.NaN;
        double value = crossUnionBoundValue(lin, pre, cx, cz, spec.constraints);
        if (Double.isNaN(value)) value = boundValue(lin, pre, cx, cz, axisWalls);
        if (Double.isNaN(value)) return Double.NaN;
        // r.value bounds max c·u with c MAX-normalized; fold the constant part back in (MIN is negated).
        double constPos = lin.objectiveConst(spec.objective);
        return spec.objective.sense == Objective.Sense.MAX ? constPos + value : constPos - value;
    }

    private static double crossUnionBoundValue(JumpLinearModel lin, FacingPrefold pre, double[] cx, double[] cz,
                                               List<JumpConstraint> constraints) {
        int k = JumpLinearModel.crossAxisCount(constraints);
        if (k == 0 || k > CROSS_SIGN_CAP) return Double.NaN;
        double union = Double.NEGATIVE_INFINITY;
        for (int[] signs : crossSignCombos(constraints)) {
            double v = boundValue(lin, pre, cx, cz, lin.compileWalls(constraints, 0.0, new boolean[1], signs));
            if (Double.isNaN(v)) return Double.NaN;
            union = Math.max(union, v);
        }
        return union;
    }

    private static double boundValue(JumpLinearModel lin, FacingPrefold pre, double[] cx, double[] cz,
                                     List<JumpLinearModel.Wall> walls) {
        if (pre != null && !pre.isIdentity()) {
            FacingPrefold.Reduced red = pre.reduce(cx, cz, lin.mMagAll(), walls);
            double pinnedTerm = pre.pinnedObjectiveTerm(cx, cz);
            if (red.n == 0) return pinnedTerm;
            CostateDualSolver.Result r = new CostateDualSolver(red.n, red.cx, red.cz, red.mMag, red.walls).solve(0.0, null);
            return r == null ? Double.NaN : r.value + pinnedTerm;
        }
        CostateDualSolver.Result r = new CostateDualSolver(lin.n, cx, cz, lin.mMagAll(), walls).solve(0.0, null);
        return r == null ? Double.NaN : r.value;
    }

    public static double dualBoundIgnoringFacing(JumpSpec spec) {
        if (!JumpLinearModel.hasFacingWall(spec.constraints)) return dualBound(spec);
        List<JumpConstraint> kept = new ArrayList<>(spec.constraints.size());
        for (JumpConstraint c : spec.constraints) {
            if (c.mode != JumpConstraint.Mode.F) kept.add(c);
        }
        return dualBound(new JumpSpec(spec.asScenario(), kept, spec.objective));
    }

    private static double violOnExact(ExactJumpModel exact, JumpPhysicsInputs sc,
                                      JumpConstraintCompiler.Compiled compiled, double[] yawsAbsWrapped) {
        double[] gf = sc.toGameFacings(yawsAbsWrapped);
        ForwardPath path = exact.forward(sc, gf);
        return compiled.maxViolation(gf, path);
    }
}

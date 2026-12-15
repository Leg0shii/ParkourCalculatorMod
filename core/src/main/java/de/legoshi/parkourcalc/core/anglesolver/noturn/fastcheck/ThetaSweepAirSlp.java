package de.legoshi.parkourcalc.core.anglesolver.noturn.fastcheck;

import de.legoshi.parkourcalc.core.anglesolver.graph.Scoring;
import de.legoshi.parkourcalc.core.anglesolver.noturn.FastCheck;
import de.legoshi.parkourcalc.core.anglesolver.noturn.FastCheckVerdict;
import de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnProblem;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraintCompiler;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpSpec;
import de.legoshi.parkourcalc.core.anglesolver.solver.SlpSolve;
import de.legoshi.parkourcalc.core.anglesolver.solver.StartBox;
import de.legoshi.parkourcalc.core.anglesolver.solver.WorkDeadline;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ThetaSweepAirSlp implements FastCheck {

    private static final int SWEEP_STEPS = 360;
    private static final int COARSE_STRIDE = 5;
    private static final int COARSE_BASINS = 10;
    private static final int MAX_THETAS = 20;
    private static final double DEDUP_DEG = 3.0;
    private static final long PER_THETA_NANOS = 100_000_000L;

    private final boolean playable;

    public ThetaSweepAirSlp() {
        this(false);
    }

    public ThetaSweepAirSlp(boolean playable) {
        this.playable = playable;
    }

    @Override
    public FastCheckVerdict check(NoTurnProblem problem, JumpSpec spec, ExactJumpModel model, long budgetNanos,
                                  AtomicBoolean cancel) {
        WorkDeadline deadline = WorkDeadline.in(WorkDeadline.Clock.THREAD_CPU, budgetNanos);
        JumpPhysicsInputs scFree = spec.asScenario();
        int n = scFree.numTicks;

        Vec3dCore ref = NoTurnProblem.refStart(scFree);
        double refX = ref.x;
        double refZ = ref.z;
        JumpSpec runSpec = NoTurnProblem.pinnedAtRef(spec);

        JumpConstraintCompiler.Compiled compiled = JumpConstraintCompiler.compile(spec);
        JumpPhysicsInputs verifyBase = scFree.pinnedAt(refX, refZ);
        JumpPhysicsInputs runScenario = runSpec.asScenario();

        double[] singleAim = new double[n];
        double[] viols = new double[SWEEP_STEPS];
        java.util.Arrays.fill(viols, Double.POSITIVE_INFINITY);
        int coarseCount = SWEEP_STEPS / COARSE_STRIDE;
        int[] coarseIdx = new int[coarseCount];
        double[] coarseViol = new double[coarseCount];
        for (int ci = 0; ci < coarseCount; ci++) {
            if ((ci & 15) == 0 && ((cancel != null && cancel.get()) || deadline.over())) {
                return FastCheckVerdict.unknown("thetaSweepAirSlp budget during coarse sweep");
            }
            int i = ci * COARSE_STRIDE;
            double theta = -180.0 + i * (360.0 / SWEEP_STEPS);
            double wt = Angles.wrap(theta);
            java.util.Arrays.fill(singleAim, wt);
            double[] gf = runScenario.toGameFacings(singleAim);
            ForwardPath fp = model.forward(runScenario, gf);
            double v = compiled.maxViolation(gf, fp);
            viols[i] = v;
            coarseIdx[ci] = i;
            coarseViol[ci] = v;
            if (v <= 0.0) {
                double[] direct = singleAim.clone();
                double[] vgf = verifyBase.toGameFacings(direct);
                if (compiled.maxViolation(vgf, model.forward(verifyBase, vgf)) <= 0.0) {
                    return FastCheckVerdict.feasible(direct, refX, refZ,
                            "thetaSweepAirSlp direct theta=" + String.format(Locale.ROOT, "%.2f", theta));
                }
            }
        }
        boolean[] coarsePicked = new boolean[coarseCount];
        int basins = Math.min(COARSE_BASINS, coarseCount);
        for (int b = 0; b < basins; b++) {
            if ((cancel != null && cancel.get()) || deadline.over()) break;
            int bestCi = -1;
            double bestV = Double.POSITIVE_INFINITY;
            for (int ci = 0; ci < coarseCount; ci++) {
                if (!coarsePicked[ci] && coarseViol[ci] < bestV) {
                    bestV = coarseViol[ci];
                    bestCi = ci;
                }
            }
            if (bestCi < 0) break;
            coarsePicked[bestCi] = true;
            int center = coarseIdx[bestCi];
            for (int d = -(COARSE_STRIDE - 1); d <= COARSE_STRIDE - 1; d++) {
                if (d == 0) continue;
                int i = ((center + d) % SWEEP_STEPS + SWEEP_STEPS) % SWEEP_STEPS;
                if (viols[i] < Double.POSITIVE_INFINITY) continue;
                double theta = -180.0 + i * (360.0 / SWEEP_STEPS);
                double wt = Angles.wrap(theta);
                java.util.Arrays.fill(singleAim, wt);
                double[] gf = runScenario.toGameFacings(singleAim);
                ForwardPath fp = model.forward(runScenario, gf);
                double v = compiled.maxViolation(gf, fp);
                viols[i] = v;
                if (v <= 0.0) {
                    double[] direct = singleAim.clone();
                    double[] vgf = verifyBase.toGameFacings(direct);
                    if (compiled.maxViolation(vgf, model.forward(verifyBase, vgf)) <= 0.0) {
                        return FastCheckVerdict.feasible(direct, refX, refZ,
                                "thetaSweepAirSlp direct theta=" + String.format(Locale.ROOT, "%.2f", theta));
                    }
                }
            }
        }

        List<double[]> cand = new ArrayList<double[]>();
        boolean[] used = new boolean[SWEEP_STEPS];
        for (int k = 0; k < MAX_THETAS; k++) {
            int bi = -1;
            double bv = Double.POSITIVE_INFINITY;
            for (int i = 0; i < SWEEP_STEPS; i++) {
                if (used[i]) continue;
                if (viols[i] < bv) {
                    bv = viols[i];
                    bi = i;
                }
            }
            if (bi < 0) break;
            double theta = -180.0 + bi * (360.0 / SWEEP_STEPS);
            cand.add(new double[]{theta, bv});
            int span = (int) Math.ceil(DEDUP_DEG / (360.0 / SWEEP_STEPS));
            for (int d = -span; d <= span; d++) {
                int j = ((bi + d) % SWEEP_STEPS + SWEEP_STEPS) % SWEEP_STEPS;
                used[j] = true;
            }
        }

        SlpSolve.Config cfg = new SlpSolve.Config();
        cfg.phase1Calls = 24;
        cfg.totalCalls = 36;

        int tried = 0;
        for (double[] c : cand) {
            if (cancel != null && cancel.get()) break;
            if (tried > 0 && deadline.remainingNanos() < PER_THETA_NANOS) break;
            if (deadline.over()) break;
            double theta = c[0];
            double wt = Angles.wrap(theta);
            java.util.Arrays.fill(singleAim, wt);
            double[] yaws = playable ? SlpSolve.optimizeCentered(model, runSpec, 0.0, cancel, singleAim, cfg) : null;
            if (yaws == null) yaws = SlpSolve.optimize(model, runSpec, 0.0, cancel, singleAim, cfg);
            tried++;
            if (yaws == null) continue;
            double[] wrapped = Angles.wrapAll(yaws);
            double[] gf = verifyBase.toGameFacings(wrapped);
            ForwardPath fp = model.forward(verifyBase, gf);
            double viol = compiled.maxViolation(gf, fp);
            if (viol <= 0.0) {
                return FastCheckVerdict.feasible(wrapped, refX, refZ,
                        "thetaSweepAirSlp theta=" + String.format(Locale.ROOT, "%.2f", theta) + " tried=" + tried);
            }
        }
        return FastCheckVerdict.unknown("thetaSweepAirSlp no feasible in " + tried + " thetas");
    }

    public static double[] sweepViolations(JumpSpec spec, ExactJumpModel model) {
        return sweepViolations(JumpConstraintCompiler.compile(spec), NoTurnProblem.pinnedAtRef(spec).asScenario(), model);
    }

    static double[] sweepViolations(JumpConstraintCompiler.Compiled compiled, JumpPhysicsInputs runScenario,
                                    ExactJumpModel model) {
        int n = runScenario.numTicks;
        double[] singleAim = new double[n];
        double[] viols = new double[SWEEP_STEPS];
        for (int i = 0; i < SWEEP_STEPS; i++) {
            double theta = -180.0 + i * (360.0 / SWEEP_STEPS);
            java.util.Arrays.fill(singleAim, Angles.wrap(theta));
            double[] gf = runScenario.toGameFacings(singleAim);
            ForwardPath fp = model.forward(runScenario, gf);
            viols[i] = compiled.maxViolation(gf, fp);
        }
        return viols;
    }

    public static double thetaOf(int index) {
        return -180.0 + index * (360.0 / SWEEP_STEPS);
    }

    @Override
    public String describe() {
        return "ThetaSweepAirSlp";
    }
}

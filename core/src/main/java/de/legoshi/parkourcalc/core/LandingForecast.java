package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.profile.AttemptSampler;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraint;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraintCompiler;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class LandingForecast {

    public static final int SWEEP_PX = 60;

    public static final class Result {
        public final double held;
        public final double best;
        public final double bestOffsetDeg;
        public final boolean offStructure;

        Result(double held, double best, double bestOffsetDeg, boolean offStructure) {
            this.held = held;
            this.best = best;
            this.bestOffsetDeg = bestOffsetDeg;
            this.offStructure = offStructure;
        }

        public boolean landable() {
            return best <= 0.0;
        }
    }

    private final ForwardModel model;
    private final JumpPhysicsInputs scenario;
    private final double[] facing;
    private final TurnReference.Landing landing;
    private final double pixelDeg;
    private final int mainTurn;
    private final JumpConstraintCompiler.Compiled compiled;
    private final double[] refGame;
    private final ForwardPath refPath;
    private final double[] scratchGf;
    private final ForwardPath scratchFullPath;
    private final double[] scratchAbs;
    private final double[] scratchAltAbs;
    private final double[][] scratchBaseGames;
    private final double[][] scratchGames;
    private final ForwardPath[] scratchWorkPaths;

    LandingForecast(ForwardModel model, JumpPhysicsInputs scenario, double[] facing, TurnReference.Landing landing,
                    double pixelDeg, int mainTurn, JumpConstraintCompiler.Compiled compiled) {
        this.model = model;
        this.scenario = scenario;
        this.facing = facing;
        this.landing = landing;
        this.pixelDeg = pixelDeg;
        this.mainTurn = mainTurn;
        this.compiled = compiled;
        this.refGame = scenario.toGameFacings(facing.clone());
        this.refPath = model.forward(scenario, refGame);
        int n = scenario.numTicks;
        this.scratchGf = new double[n];
        this.scratchFullPath = new ForwardPath(new double[n + 1], new double[n + 1], new double[n + 1]);
        this.scratchAbs = new double[n];
        this.scratchAltAbs = new double[n];
        this.scratchBaseGames = new double[n + 1][];
        this.scratchGames = new double[n + 1][];
        this.scratchWorkPaths = new ForwardPath[n + 1];
    }

    public static LandingForecast of(ForwardModel model, TurnProfileController.Current cur) {
        if (model == null || cur == null || cur.snapshot == null || cur.landing == null || cur.landing.isEmpty()) return null;
        JumpPhysicsInputs sc = cur.snapshot.spec.asScenario();
        if (sc == null || sc.numTicks != cur.n || cur.landing.tick - cur.startTick > cur.n) return null;
        return new LandingForecast(model, sc, cur.facing, cur.landing, cur.pixelDeg, TurnTiming.mainTurnTick(cur),
                AttemptSampler.positionConstraints(cur.snapshot.spec));
    }

    public boolean covers(int t) {
        return t >= 0 && t < landing.tick;
    }

    public Result at(int t, double x, double z, double vx, double vz, float yaw, boolean ground) {
        if (!covers(t)) return null;
        boolean contact = !Double.isNaN(scenario.slipAt(t));
        boolean offStructure = contact != ground;
        if (offStructure) return new Result(Double.NaN, Double.NaN, Double.NaN, true);
        int m = landing.tick - t;
        JumpPhysicsInputs slice = scenario.slice(t, x, scenario.startPos.y, z, vx, 0.0, vz, yaw);
        double[] abs = scratchAbs;
        abs[0] = Angles.wrap(yaw);
        for (int k = 1; k < m; k++) abs[k] = facing[t + k];
        double[] baseGame = scratchBaseGames[m];
        if (baseGame == null) {
            baseGame = new double[m];
            scratchBaseGames[m] = baseGame;
        }
        baseGame[0] = yaw;
        slice.toGameFacingsInto(abs, 1, m, baseGame, slice.startYaw, facing[t]);
        ForwardPath basePath = model.forward(slice, baseGame);

        double[] gfFull = scratchGf;
        System.arraycopy(refGame, 0, gfFull, 0, refGame.length);
        System.arraycopy(baseGame, 0, gfFull, t, m);
        double[] pxFull = scratchFullPath.posX;
        double[] pyFull = scratchFullPath.posY;
        double[] pzFull = scratchFullPath.posZ;
        System.arraycopy(refPath.posX, 0, pxFull, 0, refPath.posX.length);
        System.arraycopy(refPath.posY, 0, pyFull, 0, refPath.posY.length);
        System.arraycopy(refPath.posZ, 0, pzFull, 0, refPath.posZ.length);
        System.arraycopy(basePath.posX, 0, pxFull, t, m + 1);
        System.arraycopy(basePath.posY, 0, pyFull, t, m + 1);
        System.arraycopy(basePath.posZ, 0, pzFull, t, m + 1);
        ForwardPath fullPath = scratchFullPath;

        double heldLanding = landing.margin(basePath.posX[m], basePath.posZ[m]);
        double heldViol = compiled.maxViolation(gfFull, fullPath);
        double held = heldViol > 0.0 ? Math.max(heldLanding, heldViol) : heldLanding;
        double best = held;
        double bestOffset = 0.0;

        if (m <= 1) return new Result(held, best, bestOffset, false);

        double[] aWork = scratchAltAbs;
        aWork[0] = abs[0];
        double[] game = scratchGames[m];
        if (game == null) {
            game = new double[m];
            scratchGames[m] = game;
        }
        System.arraycopy(baseGame, 0, game, 0, m);
        ForwardPath workPath = scratchWorkPaths[m];
        if (workPath == null) {
            workPath = new ForwardPath(
                    new double[m + 1], new double[m + 1], new double[m + 1],
                    new double[m + 1], new double[m + 1], new double[m + 1]);
            scratchWorkPaths[m] = workPath;
        }
        System.arraycopy(basePath.posX, 0, workPath.posX, 0, m + 1);
        System.arraycopy(basePath.posY, 0, workPath.posY, 0, m + 1);
        System.arraycopy(basePath.posZ, 0, workPath.posZ, 0, m + 1);
        System.arraycopy(basePath.velX, 0, workPath.velX, 0, m + 1);
        System.arraycopy(basePath.velY, 0, workPath.velY, 0, m + 1);
        System.arraycopy(basePath.velZ, 0, workPath.velZ, 0, m + 1);

        List<JumpConstraint> preIneq = new ArrayList<>();
        List<JumpConstraint> preEq = new ArrayList<>();
        List<JumpConstraint> tailIneq = new ArrayList<>();
        List<JumpConstraint> tailEq = new ArrayList<>();
        splitConstraints(compiled.ineq, t + 1, preIneq, tailIneq);
        splitConstraints(compiled.eq, t + 1, preEq, tailEq);
        double preViol1 = new JumpConstraintCompiler.Compiled(preIneq, preEq).maxViolation(gfFull, fullPath);
        JumpConstraintCompiler.Compiled tailComp1 = new JumpConstraintCompiler.Compiled(tailIneq, tailEq);

        for (int i = -SWEEP_PX; i <= SWEEP_PX; i++) {
            if (i == 0) continue;
            double off = i * pixelDeg;
            for (int k = 1; k < m; k++) aWork[k] = Angles.wrap(abs[k] + off);
            slice.toGameFacingsInto(aWork, 1, m, game, slice.startYaw, facing[t]);
            model.stepRange(slice, game, 1, workPath);
            System.arraycopy(game, 1, gfFull, t + 1, m - 1);
            System.arraycopy(workPath.posX, 2, pxFull, t + 2, m - 1);
            System.arraycopy(workPath.posY, 2, pyFull, t + 2, m - 1);
            System.arraycopy(workPath.posZ, 2, pzFull, t + 2, m - 1);
            double lm = landing.margin(workPath.posX[m], workPath.posZ[m]);
            double tv = tailComp1.maxViolation(gfFull, fullPath);
            double viol = preViol1 > tv ? preViol1 : tv;
            double v = viol > 0.0 ? Math.max(lm, viol) : lm;
            if (v < best) {
                best = v;
                bestOffset = off;
            }
        }
        int turnFrom = mainTurn + 1 - t;
        if (turnFrom > 1 && turnFrom < m) {
            System.arraycopy(baseGame, 1, game, 1, turnFrom - 1);
            System.arraycopy(basePath.posX, 2, workPath.posX, 2, turnFrom - 1);
            System.arraycopy(basePath.posY, 2, workPath.posY, 2, turnFrom - 1);
            System.arraycopy(basePath.posZ, 2, workPath.posZ, 2, turnFrom - 1);
            System.arraycopy(basePath.velX, 2, workPath.velX, 2, turnFrom - 1);
            System.arraycopy(basePath.velY, 2, workPath.velY, 2, turnFrom - 1);
            System.arraycopy(basePath.velZ, 2, workPath.velZ, 2, turnFrom - 1);
            System.arraycopy(baseGame, 1, gfFull, t + 1, turnFrom - 1);
            System.arraycopy(basePath.posX, 2, pxFull, t + 2, turnFrom - 1);
            System.arraycopy(basePath.posY, 2, pyFull, t + 2, turnFrom - 1);
            System.arraycopy(basePath.posZ, 2, pzFull, t + 2, turnFrom - 1);
            List<JumpConstraint> preIneq2 = new ArrayList<>();
            List<JumpConstraint> preEq2 = new ArrayList<>();
            List<JumpConstraint> tailIneq2 = new ArrayList<>();
            List<JumpConstraint> tailEq2 = new ArrayList<>();
            splitConstraints(tailIneq, t + turnFrom, preIneq2, tailIneq2);
            splitConstraints(tailEq, t + turnFrom, preEq2, tailEq2);
            double preViol2 = Math.max(preViol1, new JumpConstraintCompiler.Compiled(preIneq2, preEq2).maxViolation(gfFull, fullPath));
            JumpConstraintCompiler.Compiled tailComp2 = new JumpConstraintCompiler.Compiled(tailIneq2, tailEq2);
            float seedEnt = (float) baseGame[turnFrom - 1];
            double seedPrev = abs[turnFrom - 1];
            int tailLen = m - turnFrom;
            for (int i = -SWEEP_PX; i <= SWEEP_PX; i++) {
                if (i == 0) continue;
                double off = i * pixelDeg;
                for (int k = turnFrom; k < m; k++) aWork[k] = Angles.wrap(abs[k] + off);
                slice.toGameFacingsInto(aWork, turnFrom, m, game, seedEnt, seedPrev);
                model.stepRange(slice, game, turnFrom, workPath);
                System.arraycopy(game, turnFrom, gfFull, t + turnFrom, tailLen);
                System.arraycopy(workPath.posX, turnFrom + 1, pxFull, t + turnFrom + 1, tailLen);
                System.arraycopy(workPath.posY, turnFrom + 1, pyFull, t + turnFrom + 1, tailLen);
                System.arraycopy(workPath.posZ, turnFrom + 1, pzFull, t + turnFrom + 1, tailLen);
                double lm = landing.margin(workPath.posX[m], workPath.posZ[m]);
                double tv = tailComp2.maxViolation(gfFull, fullPath);
                double viol = preViol2 > tv ? preViol2 : tv;
                double v = viol > 0.0 ? Math.max(lm, viol) : lm;
                if (v < best) {
                    best = v;
                    bestOffset = off;
                }
            }
        }
        return new Result(held, best, bestOffset, false);
    }

    private static void splitConstraints(List<JumpConstraint> src, int maxConstPosTick,
                                         List<JumpConstraint> pre, List<JumpConstraint> tail) {
        for (JumpConstraint c : src) {
            boolean isConst = c.mode != JumpConstraint.Mode.F
                    && c.t1 <= maxConstPosTick && (c.t2 == null || c.t2 <= maxConstPosTick);
            if (isConst) pre.add(c);
            else tail.add(c);
        }
    }

    public static String failedSummary(List<TurnAttempt> attempts, int limit) {
        int[] count = new int[0];
        int failed = 0;
        int taken = 0;
        for (int i = attempts.size() - 1; i >= 0 && taken < limit; i--) {
            TurnAttempt a = attempts.get(i);
            if (!a.judged() || a.landed) continue;
            taken++;
            int lt = a.failedTick();
            if (lt < 0) continue;
            if (lt >= count.length) count = java.util.Arrays.copyOf(count, lt + 1);
            count[lt]++;
            failed++;
        }
        return failedSummary(count, failed);
    }

    public static String failedSummary(int[] count, int failed) {
        return failedSummary(count, failed, 0);
    }

    public static String failedSummary(int[] count, int failed, int firstTasTick) {
        if (failed == 0) return null;
        List<Integer> order = new ArrayList<Integer>();
        for (int t = 0; t < count.length; t++) if (count[t] > 0) order.add(t);
        final int[] c = count;
        java.util.Collections.sort(order, (a, b) -> c[b] - c[a]);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < order.size() && i < 3; i++) {
            int t = order.get(i);
            if (i > 0) sb.append(", ");
            sb.append(String.format(Locale.ROOT, "tick %d (%.0f%%)", firstTasTick + t + 1, 100.0 * count[t] / failed));
        }
        sb.append(String.format(Locale.ROOT, "  of %d failed", failed));
        return sb.toString();
    }
}

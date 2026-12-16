package de.legoshi.parkourcalc.core.anglesolver.noturn.fastcheck;

import de.legoshi.parkourcalc.core.anglesolver.noturn.FastCheck;
import de.legoshi.parkourcalc.core.anglesolver.noturn.FastCheckVerdict;
import de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnCertifier;
import de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnProblem;
import de.legoshi.parkourcalc.core.anglesolver.noturn.StructurePoolDriver;
import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraint;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpSpec;
import de.legoshi.parkourcalc.core.anglesolver.solver.Objective;
import de.legoshi.parkourcalc.core.anglesolver.solver.StartBox;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ScreenWitnessWarmStart implements FastCheck {

    public static final long WARM_CAP_NANOS = 500_000_000L;

    private NoTurnProblem preparedProblem;
    private StructurePoolDriver driver;
    private ExactJumpModel certModel;
    private NoTurnCertifier cert;
    private double[] seedBuf;

    @Override
    public void prepare(NoTurnProblem problem) {
        StructurePoolDriver d = new StructurePoolDriver(problem.model, new StructurePoolDriver.Config(),
                new AtomicBoolean(false), null);
        d.prepareLight(problem);
        this.driver = d;
        this.preparedProblem = problem;
    }

    @Override
    public FastCheckVerdict check(NoTurnProblem problem, JumpSpec spec, ExactJumpModel model, long budgetNanos,
                                  AtomicBoolean cancel) {
        if (driver == null || !sameStructure(preparedProblem, problem)) prepare(problem);
        JumpPhysicsInputs sc = spec.asScenario();
        int n = sc.numTicks;
        int[] combos = NoTurnProblem.combosOf(sc, n - 1);
        boolean[] sprint = NoTurnProblem.sprintOf(sc, n - 1);

        double center = driver.diskFeasibleTheta(combos, sprint);
        double[] witness = driver.screenExact(combos, sprint, center);
        if (seedBuf == null || seedBuf.length != n) seedBuf = new double[n];
        driver.fillSeed(seedBuf);

        if (cert == null || certModel != model) {
            cert = new NoTurnCertifier(model);
            certModel = model;
        }
        NoTurnCertifier.Result r = cert.certifyWarm(spec, seedBuf, Math.min(budgetNanos, WARM_CAP_NANOS), cancel);
        if (r.feasible) {
            return FastCheckVerdict.feasible(r.yaws, r.startX, r.startZ, String.format(Locale.ROOT,
                    "screenWarm seed=%s theta=%.4f", Double.isNaN(center) ? "circle" : "disk", witness[1]));
        }
        return FastCheckVerdict.unknown(String.format(Locale.ROOT, "screenWarm miss screenViol=%.3g", witness[5]),
                r.reached);
    }

    private static boolean sameStructure(NoTurnProblem a, NoTurnProblem b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a.model != b.model || a.n != b.n || a.mainUnit != b.mainUnit) return false;
        if (!Arrays.equals(a.unit, b.unit)) return false;
        if (!sameObjective(a.objective, b.objective)) return false;
        if (!sameBox(a.freeBox, b.freeBox)) return false;
        if (!sameVec(a.refStart(), b.refStart())) return false;
        if (!sameWalls(a.flatWalls, b.flatWalls)) return false;
        return samePhysics(a.base, b.base);
    }

    private static boolean sameObjective(Objective a, Objective b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.axis == b.axis && a.sense == b.sense && a.tick == b.tick && a.type == b.type
                && Objects.equals(a.customYaw, b.customYaw);
    }

    private static boolean sameBox(StartBox a, StartBox b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return Double.doubleToLongBits(a.pxLo) == Double.doubleToLongBits(b.pxLo)
                && Double.doubleToLongBits(a.pxHi) == Double.doubleToLongBits(b.pxHi)
                && Double.doubleToLongBits(a.pzLo) == Double.doubleToLongBits(b.pzLo)
                && Double.doubleToLongBits(a.pzHi) == Double.doubleToLongBits(b.pzHi);
    }

    private static boolean sameVec(Vec3dCore a, Vec3dCore b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return Double.doubleToLongBits(a.x) == Double.doubleToLongBits(b.x)
                && Double.doubleToLongBits(a.y) == Double.doubleToLongBits(b.y)
                && Double.doubleToLongBits(a.z) == Double.doubleToLongBits(b.z);
    }

    private static boolean sameWalls(List<JumpConstraint> a, List<JumpConstraint> b) {
        if (a == b) return true;
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            JumpConstraint wa = a.get(i);
            JumpConstraint wb = b.get(i);
            if (wa == wb) continue;
            if (wa.mode != wb.mode || wa.cmp != wb.cmp || wa.t1 != wb.t1
                    || !Objects.equals(wa.t2, wb.t2)
                    || Double.doubleToLongBits(wa.rhs) != Double.doubleToLongBits(wb.rhs)) {
                return false;
            }
        }
        return true;
    }

    private static boolean samePhysics(JumpPhysicsInputs a, JumpPhysicsInputs b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.numTicks == b.numTicks
                && a.jumpTick == b.jumpTick
                && a.ultrawarm == b.ultrawarm
                && a.freeStartYaw == b.freeStartYaw
                && a.startTurnFree == b.startTurnFree
                && a.liveMovementFactor == b.liveMovementFactor
                && a.variant == b.variant
                && Float.floatToIntBits(a.startYaw) == Float.floatToIntBits(b.startYaw)
                && a.incomingSprintTap == b.incomingSprintTap
                && Objects.equals(a.incomingSprint, b.incomingSprint)
                && Objects.equals(a.incomingForward, b.incomingForward)
                && Objects.equals(a.incomingAmp, b.incomingAmp)
                && Objects.equals(a.incomingSlowness, b.incomingSlowness)
                && sameVec(a.startPos, b.startPos)
                && sameVec(a.initialVelocity, b.initialVelocity)
                && sameVec(a.incomingServerVelocity, b.incomingServerVelocity)
                && sameBox(a.startBox, b.startBox)
                && Arrays.equals(a.jumpPerTick, b.jumpPerTick)
                && Arrays.equals(a.speedAmplifier, b.speedAmplifier)
                && Arrays.equals(a.slownessAmplifier, b.slownessAmplifier)
                && Arrays.equals(a.slipPerTick, b.slipPerTick)
                && Arrays.equals(a.surfacePerTick, b.surfacePerTick)
                && Arrays.equals(a.soulsandCellsPerTick, b.soulsandCellsPerTick)
                && Arrays.equals(a.flowPerTick, b.flowPerTick)
                && Arrays.equals(a.endFlowPerTick, b.endFlowPerTick)
                && Arrays.equals(a.sneakPerTick, b.sneakPerTick)
                && Arrays.equals(a.dolphinsGracePerTick, b.dolphinsGracePerTick)
                && Arrays.equals(a.weavingPerTick, b.weavingPerTick)
                && Arrays.equals(a.yawLockedPerTick, b.yawLockedPerTick)
                && Arrays.equals(a.damagePerTick, b.damagePerTick)
                && Arrays.equals(a.serverJumpPerTick, b.serverJumpPerTick)
                && Arrays.equals(a.packetYPerTick, b.packetYPerTick);
    }

    @Override
    public String describe() {
        return "ScreenWitnessWarmStart";
    }
}

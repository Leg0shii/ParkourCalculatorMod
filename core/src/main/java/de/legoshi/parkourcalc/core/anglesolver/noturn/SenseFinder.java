package de.legoshi.parkourcalc.core.anglesolver.noturn;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverEngine;
import de.legoshi.parkourcalc.core.anglesolver.graph.Scoring;
import de.legoshi.parkourcalc.core.anglesolver.profile.TurnProfile;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.anglesolver.solver.CertifiedBnb;
import de.legoshi.parkourcalc.core.anglesolver.solver.ClosedFormSolve;
import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.GoalWall;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraint;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraintCompiler;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpSpec;
import de.legoshi.parkourcalc.core.anglesolver.solver.Objective;
import de.legoshi.parkourcalc.core.anglesolver.solver.SlpSolve;
import de.legoshi.parkourcalc.core.concurrent.SolverThreads;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class SenseFinder {

    public enum Mode {
        MARGIN("Margin", "Sum of the row's turn ranges over the tick range in degrees (the pixel counts that still"
                + " make the jump times the pixel size), widest first"),
        SENSE("Sense", "Highest sense first"),
        FURTHEST("Offset", "Largest landing offset first");

        public final String label;
        public final String hint;

        Mode(String label, String hint) {
            this.label = label;
            this.hint = hint;
        }
    }

    public interface Progress {
        void update(String stage, double fraction);
    }

    public static final class Config {
        public float minSens = 0f;
        public float maxSens = 1f;
        public int coarseSteps = 8000;
        public int refineSteps = 64;
        public int ascentSweeps = 2;
        public double anchorStepDeg = SIGNIFICANT_ANGLE_DEG;
        public double bandPercent = 10.0;
        public int threads = 1;
        public int rowsPerBand = 16;
        public double angleBucketDeg = 0.05;
        public int scopeFirst = -1;
        public int scopeLast = -1;

        boolean[] scope(Turn turn) {
            boolean[] out = new boolean[turn.angles()];
            int first = scopeFirst >= 0 ? scopeFirst : turn.angles() == 0 ? 0 : turn.jumpTick();
            int last = scopeLast >= 0 ? scopeLast : turn.lastMainTurnTick();
            for (int k = 0; k < out.length; k++) {
                int t = turn.turnTicks[k];
                out[k] = t >= first && t <= last;
            }
            return out;
        }
    }

    public static final class Turn {
        public final ExactJumpModel model;
        public final JumpPhysicsInputs scenario;
        public final List<JumpConstraint> constraints;
        public final JumpConstraintCompiler.Compiled compiled;
        public final Objective objective;
        public final JumpConstraint goalWall;
        public final double[] yaws;
        public final double startYaw;
        public final int[] turnTicks;
        public final double[] deltas;

        Turn(ExactJumpModel model, JumpPhysicsInputs scenario, List<JumpConstraint> constraints,
             JumpConstraintCompiler.Compiled compiled, Objective objective, JumpConstraint goalWall, double[] yaws,
             double startYaw, int[] turnTicks, double[] deltas) {
            this.model = model;
            this.scenario = scenario;
            this.constraints = constraints;
            this.compiled = compiled;
            this.objective = objective;
            this.goalWall = goalWall;
            this.yaws = yaws;
            this.startYaw = startYaw;
            this.turnTicks = turnTicks;
            this.deltas = deltas;
        }

        public int angles() {
            return turnTicks.length;
        }

        public int jumpTick() {
            return turnTicks[0];
        }

        public double jumpFacing() {
            return yaws[turnTicks[0]];
        }

        public double before(int tick) {
            return facingBefore(yaws, startYaw, tick);
        }

        public int lastMainTurnTick() {
            int last = angles() == 0 ? 0 : jumpTick();
            for (int k = 0; k < angles(); k++) if (Math.abs(deltas[k]) >= MAIN_TURN_DEG) last = turnTicks[k];
            return last;
        }

        public double referenceOffset() {
            return offsetOf(this, yaws);
        }
    }

    public static final class Window {
        public final double lo;
        public final double hi;
        public final boolean solved;

        Window(double lo, double hi, boolean solved) {
            this.lo = lo;
            this.hi = hi;
            this.solved = solved;
        }

        public double width() {
            return hi - lo;
        }

        public double center() {
            return 0.5 * (lo + hi);
        }

        public boolean contains(double facing) {
            double f = unwrapNear(facing, center());
            return f >= lo && f <= hi;
        }
    }

    public static final class Anchor {
        public final double jumpFacing;
        public final double[] yaws;
        public final double offset;

        Anchor(double jumpFacing, double[] yaws, double offset) {
            this.jumpFacing = jumpFacing;
            this.yaws = yaws;
            this.offset = offset;
        }
    }

    public static final class Candidate {
        public final float sens;
        public final float sensLo;
        public final float sensHi;
        public final double pixelDeg;
        public final int[] pixels;
        public final double offset;
        public final double[] yaws;
        public final double startYaw;
        public final int[] ticks;
        public final boolean[] scoped;
        public final double[] below;
        public final double[] above;
        private volatile double cachedTotalTarget;
        private volatile int cachedWeakestTick = -1;
        private volatile boolean cachedMarginsComplete;

        Candidate(float sens, float sensLo, float sensHi, double pixelDeg, int[] pixels, double offset, double[] yaws,
                  double startYaw, int[] ticks, boolean[] scoped, double jumpBelow, double jumpAbove) {
            this.sens = sens;
            this.sensLo = sensLo;
            this.sensHi = sensHi;
            this.pixelDeg = pixelDeg;
            this.pixels = pixels;
            this.offset = offset;
            this.yaws = yaws;
            this.startYaw = startYaw;
            this.ticks = ticks;
            this.scoped = scoped;
            this.below = new double[pixels.length];
            this.above = new double[pixels.length];
            Arrays.fill(below, Double.NaN);
            Arrays.fill(above, Double.NaN);
            if (scoped[0]) {
                below[0] = jumpBelow;
                above[0] = jumpAbove;
            }
            recomputeMarginCache();
        }

        void recomputeMarginCache() {
            double sum = 0.0;
            int weakest = -1;
            double weakestTarget = Double.POSITIVE_INFINITY;
            boolean complete = true;
            for (int k = 0; k < pixels.length; k++) {
                if (hasMargin(k)) {
                    double t = target(k);
                    sum += t;
                    if (weakest < 0 || t < weakestTarget) {
                        weakest = k;
                        weakestTarget = t;
                    }
                } else if (scoped[k]) {
                    complete = false;
                }
            }
            cachedTotalTarget = sum;
            cachedWeakestTick = weakest;
            cachedMarginsComplete = complete;
        }

        public double percent() {
            return SenseFinder.percent(sens);
        }

        public double jumpFacing(Turn turn) {
            return yaws[turn.jumpTick()];
        }

        public double turnDeg(int k) {
            return pixels[k] * pixelDeg;
        }

        public double margin(int k) {
            return Math.min(below[k], above[k]);
        }

        public int landingPixels(int k) {
            long[] range = landingRange(k);
            return (int) (range[1] - range[0] + 1L);
        }

        public long[] landingRange(int k) {
            int tick = ticks[k];
            double before = facingBefore(yaws, startYaw, tick);
            double facing = before + Angles.wrapDelta(yaws[tick] - before);
            double lo = facing - below[k] - before;
            double hi = facing + above[k] - before;
            long first = (long) Math.ceil(lo / pixelDeg - 1.0e-9);
            long last = (long) Math.floor(hi / pixelDeg + 1.0e-9);
            if (last < first) return new long[] {pixels[k], pixels[k]};
            return new long[] {first, last};
        }

        public double target(int k) {
            return landingPixels(k) * pixelDeg;
        }

        public boolean hasMargin(int k) {
            return scoped[k] && !Double.isNaN(below[k]) && !Double.isNaN(above[k]);
        }

        public boolean marginsComplete() {
            return cachedMarginsComplete;
        }

        public int weakestTick() {
            return cachedWeakestTick;
        }

        public double totalTarget() {
            return cachedTotalTarget;
        }
    }

    public static final double TURN_EPS_DEG = Angles.REVERSAL_FLOOR_DEG;
    public static final double WINDOW_CAP_DEG = 10.0;
    public static final double MARGIN_CAP_DEG = 2.0;
    public static final double SIGNIFICANT_ANGLE_DEG = 360.0 / 65536.0;
    public static final double SOLVED_RESOLUTION_DEG = SIGNIFICANT_ANGLE_DEG;
    public static final double MAIN_TURN_DEG = 0.5;
    private static final double WINDOW_FIRST_STEP_DEG = 1.0e-3;
    private static final double WINDOW_RESOLUTION_DEG = 1.0e-5;
    private static final double SOLVED_FIRST_STEP_DEG = 2.0e-2;
    private static final double OFFSET_TIE = 1.0e-6;
    private static final double MARGIN_TIE = 2.0e-5;
    private static final double MISS_PENALTY = 1.0e6;
    private static final int SOLVE_NODE_CAP = 1 << 20;
    private static final int SWEEP_CHUNKS = 64;

    private SenseFinder() {
    }

    public static double percent(float sens) {
        return sens * 200.0;
    }

    public static float sensForPixel(double pixelDeg) {
        double f = StrictMath.cbrt(pixelDeg / 1.2);
        return (float) ((f - 0.2) / 0.6);
    }

    public static Turn turnOf(ExactJumpModel model, AngleSolverEngine.PathSnapshot snapshot) {
        JumpPhysicsInputs sc = snapshot.spec.asScenario();
        return turnOf(model, snapshot.spec, snapshot.yaws, sc.startPos.x, sc.startPos.z, !snapshot.freeStartYaw);
    }

    public static Turn turnOf(ExactJumpModel model, JumpSpec spec, double[] yawsAbs, double px, double pz) {
        return turnOf(model, spec, yawsAbs, px, pz, true);
    }

    public static Turn turnOf(ExactJumpModel model, JumpSpec spec, double[] yawsAbs, double px, double pz,
                              boolean turnsOnFirstTick) {
        JumpPhysicsInputs sc = spec.asScenario().pinnedAt(px, pz);
        List<JumpConstraint> kept = new ArrayList<>();
        for (JumpConstraint c : spec.constraints) if (c.mode != JumpConstraint.Mode.F) kept.add(c);
        JumpConstraintCompiler.Compiled compiled = JumpConstraintCompiler.compile(new JumpSpec(sc, kept, spec.objective));
        JumpConstraint wall = NoTurnRanking.goalWall(spec.constraints, spec.objective);
        double[] yaws = Angles.wrapAll(yawsAbs);
        double startYaw = turnsOnFirstTick ? Angles.wrap(sc.startYaw) : Double.NaN;
        List<Integer> ticks = new ArrayList<>();
        List<Double> deltas = new ArrayList<>();
        for (int t = turnsOnFirstTick ? 0 : 1; t < yaws.length; t++) {
            double d = Angles.wrapDelta(yaws[t] - facingBefore(yaws, startYaw, t));
            if (Math.abs(d) < TURN_EPS_DEG) continue;
            ticks.add(t);
            deltas.add(d);
        }
        int[] tt = new int[ticks.size()];
        double[] dd = new double[ticks.size()];
        for (int i = 0; i < tt.length; i++) {
            tt[i] = ticks.get(i);
            dd[i] = deltas.get(i);
        }
        return new Turn(model, sc, kept, compiled, spec.objective, wall, yaws, startYaw, tt, dd);
    }

    static double facingBefore(double[] yaws, double startYaw, int tick) {
        if (tick > 0) return yaws[tick - 1];
        return Double.isNaN(startYaw) ? yaws[0] : startYaw;
    }

    public static double[] quantizedYaws(Turn turn, int[] pixels, double pixelDeg) {
        int n = turn.yaws.length;
        double[] out = new double[n];
        double cur = turn.yaws[0];
        int k = 0;
        for (int t = 0; t < n; t++) {
            if (k < turn.turnTicks.length && turn.turnTicks[k] == t) {
                cur = Angles.wrap((t == 0 ? turn.before(0) : cur) + pixels[k] * pixelDeg);
                k++;
            }
            out[t] = cur;
        }
        return out;
    }

    public static double offsetOf(Turn turn, double[] yawsAbs) {
        double[] gf = turn.scenario.toGameFacings(Angles.wrapAll(yawsAbs));
        ForwardPath fp = turn.model.forward(turn.scenario, gf);
        double viol = turn.compiled.maxViolation(gf, fp);
        if (viol > 0.0) return Double.NaN;
        return NoTurnRanking.offset(turn.goalWall, turn.objective, fp.getPos(turn.objective.tick, turn.objective.axis));
    }

    private static final class PrefixSeed {
        final int j0;
        final double[] yaws;
        final double[] gf;
        final ForwardPath path;
        final float seedEnt;
        final double seedPrev;

        PrefixSeed(Turn turn) {
            JumpPhysicsInputs sc = turn.scenario;
            int n = turn.yaws.length;
            this.j0 = turn.angles() > 0 ? turn.turnTicks[0] : 0;
            this.yaws = new double[n];
            Arrays.fill(yaws, turn.yaws[0]);
            this.gf = sc.toGameFacings(yaws);
            this.path = turn.model.forward(sc, gf);
            this.seedEnt = j0 == 0 ? sc.startYaw : (float) gf[j0 - 1];
            this.seedPrev = j0 == 0 ? (double) sc.startYaw : yaws[j0 - 1];
        }
    }

    private static final class EvalBuf {
        final Turn turn;
        final double[] yaws;
        final double[] gf;
        final ForwardPath path;

        EvalBuf(Turn turn, PrefixSeed seed) {
            this.turn = turn;
            int n = turn.yaws.length;
            this.yaws = new double[n];
            this.gf = new double[n];
            int n1 = n + 1;
            double[] px = new double[n1];
            double[] py = new double[n1];
            double[] pz = new double[n1];
            double[] vx = new double[n1];
            double[] vy = new double[n1];
            double[] vz = new double[n1];
            int j0 = seed.j0;
            if (j0 > 0) {
                System.arraycopy(seed.yaws, 0, yaws, 0, j0);
                System.arraycopy(seed.gf, 0, gf, 0, j0);
            }
            int len = j0 + 1;
            System.arraycopy(seed.path.posX, 0, px, 0, len);
            System.arraycopy(seed.path.posY, 0, py, 0, len);
            System.arraycopy(seed.path.posZ, 0, pz, 0, len);
            System.arraycopy(seed.path.velX, 0, vx, 0, len);
            System.arraycopy(seed.path.velY, 0, vy, 0, len);
            System.arraycopy(seed.path.velZ, 0, vz, 0, len);
            this.path = new ForwardPath(px, py, pz, vx, vy, vz);
        }

        EvalBuf(Turn turn, double[] baseWrapped) {
            this.turn = turn;
            this.yaws = baseWrapped.clone();
            this.gf = turn.scenario.toGameFacings(yaws);
            this.path = turn.model.forward(turn.scenario, gf);
        }

        double scoreFrom(int[] pixels, double pixelDeg, int fromIdx) {
            int[] tt = turn.turnTicks;
            int nt = tt.length;
            int n = yaws.length;
            int fromTick = tt[fromIdx];
            double cur = fromTick == 0 ? turn.before(0) : yaws[fromTick - 1];
            int k = fromIdx;
            for (int t = fromTick; t < n; t++) {
                if (k < nt && tt[k] == t) {
                    cur = Angles.wrap(cur + pixels[k] * pixelDeg);
                    k++;
                }
                yaws[t] = cur;
            }
            JumpPhysicsInputs sc = turn.scenario;
            float sEnt = fromTick == 0 ? sc.startYaw : (float) gf[fromTick - 1];
            double sPrev = fromTick == 0 ? (double) sc.startYaw : yaws[fromTick - 1];
            sc.toGameFacingsInto(yaws, fromTick, n, gf, sEnt, sPrev);
            turn.model.stepRange(sc, gf, fromTick, path);
            double viol = turn.compiled.maxViolation(gf, path);
            if (viol > 0.0) return -MISS_PENALTY - viol;
            return NoTurnRanking.offset(turn.goalWall, turn.objective,
                    path.getPos(turn.objective.tick, turn.objective.axis));
        }

        void copySliceFrom(EvalBuf src, int tickFrom, int tickTo) {
            int count = tickTo - tickFrom;
            if (count <= 0) return;
            System.arraycopy(src.yaws, tickFrom, yaws, tickFrom, count);
            System.arraycopy(src.gf, tickFrom, gf, tickFrom, count);
            int pFrom = tickFrom + 1;
            System.arraycopy(src.path.posX, pFrom, path.posX, pFrom, count);
            System.arraycopy(src.path.posY, pFrom, path.posY, pFrom, count);
            System.arraycopy(src.path.posZ, pFrom, path.posZ, pFrom, count);
            System.arraycopy(src.path.velX, pFrom, path.velX, pFrom, count);
            System.arraycopy(src.path.velY, pFrom, path.velY, pFrom, count);
            System.arraycopy(src.path.velZ, pFrom, path.velZ, pFrom, count);
        }

        double currentOffset() {
            double viol = turn.compiled.maxViolation(gf, path);
            if (viol > 0.0) return Double.NaN;
            return NoTurnRanking.offset(turn.goalWall, turn.objective,
                    path.getPos(turn.objective.tick, turn.objective.axis));
        }

        double shiftOffset(double[] baseWrapped, int fromTick, double delta) {
            int n = yaws.length;
            for (int t = fromTick; t < n; t++) yaws[t] = Angles.wrap(baseWrapped[t] + delta);
            JumpPhysicsInputs sc = turn.scenario;
            float sEnt = fromTick == 0 ? sc.startYaw : (float) gf[fromTick - 1];
            double sPrev = fromTick == 0 ? (double) sc.startYaw : yaws[fromTick - 1];
            sc.toGameFacingsInto(yaws, fromTick, n, gf, sEnt, sPrev);
            turn.model.stepRange(sc, gf, fromTick, path);
            double viol = turn.compiled.maxViolation(gf, path);
            if (viol > 0.0) return Double.NaN;
            return NoTurnRanking.offset(turn.goalWall, turn.objective,
                    path.getPos(turn.objective.tick, turn.objective.axis));
        }
    }

    private static final class IntArrayKey {
        final int[] a;
        final int hash;

        IntArrayKey(int[] a) {
            this.a = a;
            this.hash = Arrays.hashCode(a);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof IntArrayKey && Arrays.equals(a, ((IntArrayKey) o).a);
        }
    }

    private static double score(Turn turn, int[] pixels, double pixelDeg) {
        double[] gf = turn.scenario.toGameFacings(quantizedYaws(turn, pixels, pixelDeg));
        ForwardPath fp = turn.model.forward(turn.scenario, gf);
        double viol = turn.compiled.maxViolation(gf, fp);
        if (viol > 0.0) return -MISS_PENALTY - viol;
        return NoTurnRanking.offset(turn.goalWall, turn.objective, fp.getPos(turn.objective.tick, turn.objective.axis));
    }

    private static boolean lands(double score) {
        return score > -MISS_PENALTY;
    }

    private static int[] pixelsToward(Turn turn, Anchor anchor, int jumpPixels, double pixelDeg) {
        int[] px = new int[turn.angles()];
        px[0] = jumpPixels;
        double cur = turn.before(turn.jumpTick()) + jumpPixels * pixelDeg;
        double shift = Angles.wrapDelta(cur - anchor.jumpFacing);
        for (int k = 1; k < px.length; k++) {
            double target = anchor.yaws[turn.turnTicks[k]] + shift;
            px[k] = (int) Math.round(Angles.wrapDelta(target - cur) / pixelDeg);
            cur += px[k] * pixelDeg;
        }
        return px;
    }

    private static double ascend(Turn turn, int[] pixels, double pixelDeg, double score, int sweeps,
                                 EvalBuf baseBuf, EvalBuf workBuf) {
        int[] tt = turn.turnTicks;
        int j0 = tt[0];
        for (int sweep = 0; sweep < sweeps; sweep++) {
            boolean moved = false;
            int prevTick = j0;
            for (int k = 0; k < pixels.length; k++) {
                int ft = tt[k];
                if (ft > prevTick) {
                    workBuf.copySliceFrom(baseBuf, prevTick, ft);
                    prevTick = ft;
                }
                for (int dir = -1; dir <= 1; dir += 2) {
                    pixels[k] += dir;
                    double s = workBuf.scoreFrom(pixels, pixelDeg, k);
                    if (s > score) {
                        score = s;
                        moved = true;
                        EvalBuf tmp = baseBuf;
                        baseBuf = workBuf;
                        workBuf = tmp;
                    } else {
                        pixels[k] -= dir;
                    }
                }
            }
            if (!moved) break;
        }
        return score;
    }

    private static double[] shifted(double[] yawsAbs, int fromTick, double delta) {
        double[] out = yawsAbs.clone();
        for (int t = fromTick; t < out.length; t++) out[t] = Angles.wrap(out[t] + delta);
        return out;
    }

    private static double unwrapNear(double facing, double anchor) {
        return anchor + Angles.wrapDelta(facing - anchor);
    }

    public static double carriedEdge(Turn turn, double[] yawsAbs, int fromTick, int sign) {
        return carriedEdge(turn, yawsAbs, fromTick, sign, WINDOW_CAP_DEG);
    }

    private static double carriedEdge(Turn turn, double[] yawsAbs, int fromTick, int sign, double cap) {
        double[] baseWrapped = Angles.wrapAll(yawsAbs);
        EvalBuf buf = new EvalBuf(turn, baseWrapped);
        return carriedEdge(buf, baseWrapped, fromTick, sign, cap);
    }

    private static double carriedEdge(EvalBuf buf, double[] baseWrapped, int fromTick, int sign, double cap) {
        if (Double.isNaN(buf.currentOffset())) return Double.NaN;
        double in = 0.0;
        double out = WINDOW_FIRST_STEP_DEG;
        while (out <= cap && !Double.isNaN(buf.shiftOffset(baseWrapped, fromTick, sign * out))) {
            in = out;
            out *= 2.0;
        }
        if (out > cap) {
            if (Double.isNaN(buf.shiftOffset(baseWrapped, fromTick, sign * cap))) out = cap;
            else return cap;
        }
        while (out - in > WINDOW_RESOLUTION_DEG) {
            double mid = 0.5 * (in + out);
            if (Double.isNaN(buf.shiftOffset(baseWrapped, fromTick, sign * mid))) out = mid;
            else in = mid;
        }
        return in;
    }

    public static Window carriedWindow(Turn turn) {
        if (turn.angles() == 0) return null;
        int tick = turn.jumpTick();
        double[] baseWrapped = Angles.wrapAll(turn.yaws);
        EvalBuf baseBuf = new EvalBuf(turn, baseWrapped);
        if (Double.isNaN(baseBuf.currentOffset())) return null;
        double below = carriedEdge(baseBuf, baseWrapped, tick, -1, WINDOW_CAP_DEG);
        baseBuf = new EvalBuf(turn, baseWrapped);
        double above = carriedEdge(baseBuf, baseWrapped, tick, 1, WINDOW_CAP_DEG);
        if (Double.isNaN(below) || Double.isNaN(above)) return null;
        double f = turn.jumpFacing();
        return new Window(f - below, f + above, false);
    }

    public static Window solvedWindow(Turn turn, long probeNanos, AtomicBoolean cancel, Progress progress) {
        if (turn.angles() == 0) return null;
        return tickWindow(turn, turn.yaws, turn.jumpTick(), WINDOW_CAP_DEG, probeNanos, cancel, progress);
    }

    private static final class RestTemplate {
        final int from;
        final List<JumpConstraint> rest;
        final List<JumpConstraint> optRest;
        final Objective objective;

        private RestTemplate(int from, List<JumpConstraint> rest, List<JumpConstraint> optRest, Objective objective) {
            this.from = from;
            this.rest = rest;
            this.optRest = optRest;
            this.objective = objective;
        }

        static RestTemplate of(Turn turn, int from) {
            List<JumpConstraint> rest = new ArrayList<>();
            for (JumpConstraint c : turn.constraints) {
                if (c.t1 < from || (c.t2 != null && c.t2 < from)) continue;
                rest.add(new JumpConstraint(c.mode, c.t1 - from, c.t2 == null ? null : Integer.valueOf(c.t2 - from),
                        c.op, c.cmp, c.rhs, c.name, c.pin));
            }
            Objective o = turn.objective;
            Objective objective = new Objective(o.axis, o.sense, o.tick - from, 0.0, null, o.type);
            JumpConstraint goal = GoalWall.selectLegal(rest, objective, new String[1]);
            if (goal == null) return null;
            List<JumpConstraint> optRest = new ArrayList<>(rest);
            optRest.remove(goal);
            return new RestTemplate(from, rest, optRest, objective);
        }
    }

    private static Window tickWindow(Turn turn, double[] yaws, int tick, double cap, long probeNanos, AtomicBoolean cancel,
                                    Progress progress) {
        double carriedBelow = carriedEdge(turn, yaws, tick, -1, cap);
        double carriedAbove = carriedEdge(turn, yaws, tick, 1, cap);
        if (Double.isNaN(carriedBelow) || Double.isNaN(carriedAbove)) return null;
        double f = yaws[tick];
        Window carried = new Window(f - carriedBelow, f + carriedAbove, false);
        int from = tick + 1;
        if (from >= turn.scenario.numTicks || turn.objective.tick <= from || turn.objective.isCustomAngle()) return carried;
        RestTemplate tpl = RestTemplate.of(turn, from);
        if (tpl == null) return carried;
        double[] edges = new double[2];
        parallel(2, 2, side -> {
            if (side == 0) {
                edges[0] = carriedBelow >= cap ? -cap
                        : solvedEdge(turn, tpl, yaws, from, -carriedBelow, -1, cap, probeNanos, cancel, progress, "below");
            } else {
                edges[1] = carriedAbove >= cap ? cap
                        : solvedEdge(turn, tpl, yaws, from, carriedAbove, 1, cap, probeNanos, cancel, progress, "above");
            }
        });
        if (cancel != null && cancel.get()) return carried;
        return new Window(f + edges[0], f + edges[1], true);
    }

    private static double solvedEdge(Turn turn, RestTemplate tpl, double[] yaws, int from, double carried, int sign,
                                     double cap, long probeNanos, AtomicBoolean cancel, Progress progress, String side) {
        double in = Math.abs(carried);
        double step = SOLVED_FIRST_STEP_DEG;
        double out = Math.min(cap, in + step);
        int probes = 0;
        double[] warmTail = yaws;
        while (true) {
            if (cancel != null && cancel.get()) return sign * in;
            if (progress != null) progress.update(stage(side, in, ++probes), 0.0);
            double[] hit = remainderLands(turn, tpl, yaws, warmTail, from, sign * out, probeNanos, cancel);
            if (hit == null) break;
            warmTail = hit;
            in = out;
            if (in >= cap) return sign * cap;
            step *= 2.0;
            out = Math.min(cap, in + step);
        }
        while (out - in > SOLVED_RESOLUTION_DEG) {
            if (cancel != null && cancel.get()) break;
            if (progress != null) progress.update(stage(side, in, ++probes), 0.0);
            double mid = 0.5 * (in + out);
            double[] hit = remainderLands(turn, tpl, yaws, warmTail, from, sign * mid, probeNanos, cancel);
            if (hit != null) {
                warmTail = hit;
                in = mid;
            } else {
                out = mid;
            }
        }
        return sign * in;
    }

    private static String stage(String side, double reach, int probes) {
        return String.format(Locale.ROOT, "measuring the jump window %s: %.3f° so far, probe %d", side, reach, probes);
    }

    private static double[] remainderLands(Turn turn, RestTemplate tpl, double[] base, double[] warmTail, int from,
                                           double delta, long probeNanos, AtomicBoolean cancel) {
        int tick = from - 1;
        double[] yaws = shifted(base, tick, delta);
        if (!Double.isNaN(offsetOf(turn, yaws))) return yaws;
        if (warmTail != base) {
            double[] cand = yaws.clone();
            System.arraycopy(warmTail, from, cand, from, cand.length - from);
            if (!Double.isNaN(offsetOf(turn, cand))) return cand;
            if (probeNanos <= 0L) return null;
            return solveRest(turn, tpl, cand, CertifiedBnb.Mode.FIRST_FEASIBLE, probeNanos, cancel);
        }
        if (probeNanos <= 0L) return null;
        return solveRest(turn, tpl, yaws, CertifiedBnb.Mode.FIRST_FEASIBLE, probeNanos, cancel);
    }

    private static double[] solveRest(Turn turn, RestTemplate tpl, double[] yaws, CertifiedBnb.Mode mode,
                                      long probeNanos, AtomicBoolean cancel) {
        if (tpl == null) return null;
        int from = tpl.from;
        int tick = from - 1;
        JumpPhysicsInputs sc = turn.scenario;
        double[] gf = sc.toGameFacings(yaws);
        ForwardPath fp = turn.model.forward(sc, gf);
        JumpPhysicsInputs slice = sc.slice(from, fp.posX[from], sc.startPos.y, fp.posZ[from], fp.velX[from], 0.0,
                fp.velZ[from], (float) gf[tick]);
        List<JumpConstraint> solved = mode == CertifiedBnb.Mode.OPTIMIZE ? tpl.optRest : tpl.rest;
        JumpSpec spec = new JumpSpec(slice, solved, tpl.objective);
        int m = slice.numTicks;
        double[] seed = new double[m];
        for (int k = 0; k < m; k++) seed[k] = yaws[from + k];
        AtomicBoolean cancelFlag = cancel != null ? cancel : new AtomicBoolean(false);
        double[] bestFull = null;
        double bestOff = offsetOf(turn, yaws);
        if (!Double.isNaN(bestOff)) bestFull = yaws;
        double[] bestSeed = seed;

        double[] cf = ClosedFormSolve.optimize(turn.model, spec, 0.0, cancelFlag);
        boolean cfCertified = false;
        if (cf != null) {
            double[] cand = spliceWrapped(yaws, from, cf);
            double off = offsetOf(turn, cand);
            if (!Double.isNaN(off)) {
                if (mode == CertifiedBnb.Mode.FIRST_FEASIBLE) return cand;
                cfCertified = true;
                if (Double.isNaN(bestOff) || off > bestOff) {
                    bestOff = off;
                    bestFull = cand;
                    bestSeed = sliceTail(cand, from, m);
                }
            }
        }
        double[] slp = SlpSolve.optimize(turn.model, spec, 0.0, cancelFlag, bestSeed, 16,
                mode == CertifiedBnb.Mode.OPTIMIZE ? 28 : 24);
        if (slp != null) {
            double[] cand = spliceWrapped(yaws, from, slp);
            double off = offsetOf(turn, cand);
            if (!Double.isNaN(off)) {
                if (mode == CertifiedBnb.Mode.FIRST_FEASIBLE) return cand;
                if (Double.isNaN(bestOff) || off > bestOff) {
                    bestOff = off;
                    bestFull = cand;
                    bestSeed = sliceTail(cand, from, m);
                }
            }
        }
        if (cfCertified && bestFull != null) return bestFull;

        CertifiedBnb.Config cfg = new CertifiedBnb.Config();
        cfg.mode = mode;
        cfg.nodeCap = SOLVE_NODE_CAP;
        cfg.polishCap = mode == CertifiedBnb.Mode.OPTIMIZE ? 12 : 2;
        cfg.cancel = cancel;
        cfg.deadlineNanos = System.nanoTime() + probeNanos;
        cfg.seedYaws = bestSeed;
        cfg.seedPx = slice.startPos.x;
        cfg.seedPz = slice.startPos.z;
        CertifiedBnb.Result r = CertifiedBnb.solve(turn.model, spec, cfg);
        if (r.feasible && r.yawsDeg != null) {
            double[] cand = spliceWrapped(yaws, from, r.yawsDeg);
            double off = offsetOf(turn, cand);
            if (!Double.isNaN(off) && (Double.isNaN(bestOff) || off > bestOff)) {
                bestFull = cand;
            }
        }
        return bestFull;
    }

    private static double[] spliceWrapped(double[] base, int from, double[] tail) {
        double[] full = base.clone();
        for (int k = 0; k < tail.length; k++) full[from + k] = Angles.wrap(tail[k]);
        return full;
    }

    private static double[] sliceTail(double[] full, int from, int m) {
        double[] tail = new double[m];
        System.arraycopy(full, from, tail, 0, m);
        return tail;
    }

    public static List<Anchor> anchors(Turn turn, Window window, double stepDeg, long probeNanos, int threads,
                                       AtomicBoolean cancel, Progress progress) {
        List<Anchor> out = new ArrayList<>();
        if (turn.angles() == 0 || window == null) return out;
        int tick = turn.jumpTick();
        double f0 = turn.jumpFacing();
        out.add(new Anchor(f0, turn.yaws, turn.referenceOffset()));
        if (!window.solved || tick + 1 >= turn.objective.tick || turn.objective.isCustomAngle()) return out;
        RestTemplate tpl = RestTemplate.of(turn, tick + 1);
        if (tpl == null) return out;
        List<Double> facings = new ArrayList<>();
        double lo = unwrapNear(window.lo, f0);
        double hi = lo + window.width();
        for (double f = Math.ceil(lo / stepDeg) * stepDeg; f <= hi; f += stepDeg) {
            if (Math.abs(f - f0) >= 0.5 * stepDeg) facings.add(f);
        }
        int total = facings.size();
        if (total == 0) return out;
        AtomicInteger done = new AtomicInteger();
        Anchor[] solved = new Anchor[total];
        int workers = Math.max(1, Math.min(threads, total));
        parallel(workers, workers, band -> {
            int start = (int) ((long) total * band / workers);
            int end = (int) ((long) total * (band + 1) / workers);
            boolean forward = Math.abs(facings.get(start) - f0) <= Math.abs(facings.get(end - 1) - f0);
            double[] warm = null;
            int step = forward ? 1 : -1;
            int first = forward ? start : end - 1;
            int stop = forward ? end : start - 1;
            for (int i = first; i != stop; i += step) {
                if (cancel != null && cancel.get()) return;
                double f = facings.get(i);
                Anchor a = anchorAt(turn, tpl, f, warm, probeNanos, cancel);
                if (a != null) warm = a.yaws;
                int n = done.incrementAndGet();
                if (progress != null) {
                    progress.update(String.format(Locale.ROOT, "re-solving the rest at jump angle %.3f°, %d of %d",
                            f, n, total), (double) n / Math.max(1, total));
                }
                solved[i] = a;
            }
        });
        for (Anchor a : solved) {
            if (a != null) out.add(a);
        }
        out.sort(Comparator.comparingDouble(a -> unwrapNear(a.jumpFacing, f0)));
        return out;
    }

    private static Anchor anchorAt(Turn turn, RestTemplate tpl, double facing, double[] warm, long probeNanos,
                                   AtomicBoolean cancel) {
        int tick = turn.jumpTick();
        double[] carried = shifted(turn.yaws, tick, facing - turn.jumpFacing());
        double carriedOffset = offsetOf(turn, carried);
        double[] seedBase = carried;
        if (warm != null) {
            double[] warmCand = carried.clone();
            System.arraycopy(warm, tick + 1, warmCand, tick + 1, warmCand.length - (tick + 1));
            double warmOffset = offsetOf(turn, warmCand);
            if (!Double.isNaN(warmOffset) && (Double.isNaN(carriedOffset) || warmOffset > carriedOffset)) {
                seedBase = warmCand;
                carried = warmCand;
                carriedOffset = warmOffset;
            } else if (Double.isNaN(carriedOffset)) {
                seedBase = warmCand;
            }
        }
        double[] solved = solveRest(turn, tpl, seedBase, CertifiedBnb.Mode.OPTIMIZE, probeNanos, cancel);
        double solvedOffset = solved == null ? Double.NaN : offsetOf(turn, solved);
        if (!Double.isNaN(solvedOffset) && (Double.isNaN(carriedOffset) || solvedOffset >= carriedOffset)) {
            return new Anchor(Angles.wrap(facing), solved, solvedOffset);
        }
        if (!Double.isNaN(carriedOffset)) return new Anchor(Angles.wrap(facing), carried, carriedOffset);
        return null;
    }

    private static final class Bracket {
        final int[] pixels;
        float lo;
        float hi;

        Bracket(int[] pixels, float s) {
            this.pixels = pixels;
            this.lo = s;
            this.hi = s;
        }
    }

    public static List<Candidate> run(Turn turn, Config cfg, Window window, List<Anchor> anchors, AtomicBoolean cancel,
                                      Progress progress) {
        List<Candidate> out = new ArrayList<>();
        if (turn.angles() == 0 || window == null || anchors.isEmpty()) return out;
        int steps = Math.max(1, cfg.coarseSteps);
        float lo = Math.max(0f, Math.min(cfg.minSens, cfg.maxSens));
        float hi = Math.min(1f, Math.max(cfg.minSens, cfg.maxSens));
        double step = (hi - lo) / (double) steps;
        double before = turn.before(turn.jumpTick());
        double center = unwrapNear(window.center(), before);
        double wlo = center - 0.5 * window.width();
        double whi = center + 0.5 * window.width();
        int chunks = Math.min(SWEEP_CHUNKS, steps + 1);
        PrefixSeed seed = new PrefixSeed(turn);
        List<Map<IntArrayKey, Bracket>> parts = new ArrayList<>();
        for (int c = 0; c < chunks; c++) parts.add(new LinkedHashMap<>());
        AtomicInteger swept = new AtomicInteger();
        parallel(cfg.threads, chunks, chunk -> {
            int from = (int) ((long) (steps + 1) * chunk / chunks);
            int to = (int) ((long) (steps + 1) * (chunk + 1) / chunks);
            Map<IntArrayKey, Bracket> brackets = parts.get(chunk);
            Map<Integer, int[]> warm = new java.util.HashMap<>();
            EvalBuf baseBuf = new EvalBuf(turn, seed);
            EvalBuf workBuf = new EvalBuf(turn, seed);
            for (int i = from; i < to; i++) {
                if (cancel != null && cancel.get()) return;
                int n0 = swept.incrementAndGet();
                if (progress != null && (n0 & 63) == 0) {
                    progress.update(String.format(Locale.ROOT, "sweeping sense, %d of %d steps", n0, steps + 1),
                            0.8 * n0 / (steps + 1));
                }
                float s = (float) (lo + i * step);
                double p = TurnProfile.pixelDeg(s);
                long nFirst = (long) Math.ceil((wlo - before) / p - 1.0e-9);
                long nLast = (long) Math.floor((whi - before) / p + 1.0e-9);
                for (long nn = nFirst; nn <= nLast; nn++) {
                    int n = (int) nn;
                    int a = nearestAnchor(anchors, before + n * p);
                    int[] pixels = best(turn, anchors.get(a), n, p, warm.get(n), cfg.ascentSweeps, baseBuf, workBuf);
                    if (pixels == null) continue;
                    warm.put(n, pixels);
                    IntArrayKey key = new IntArrayKey(pixels);
                    Bracket b = brackets.get(key);
                    if (b == null) {
                        int[] cloned = pixels.clone();
                        brackets.put(new IntArrayKey(cloned), new Bracket(cloned, s));
                    } else {
                        b.lo = Math.min(b.lo, s);
                        b.hi = Math.max(b.hi, s);
                    }
                }
            }
        });
        if (cancel != null && cancel.get()) return out;
        Map<IntArrayKey, Bracket> merged = new LinkedHashMap<>();
        for (Map<IntArrayKey, Bracket> part : parts) {
            for (Map.Entry<IntArrayKey, Bracket> e : part.entrySet()) {
                Bracket b = merged.get(e.getKey());
                if (b == null) merged.put(e.getKey(), e.getValue());
                else {
                    b.lo = Math.min(b.lo, e.getValue().lo);
                    b.hi = Math.max(b.hi, e.getValue().hi);
                }
            }
        }
        List<Bracket> brackets = new ArrayList<>(merged.values());
        boolean[] scope = cfg.scope(turn);
        int total = brackets.size();
        Candidate[] refined = new Candidate[total];
        AtomicInteger refinedCount = new AtomicInteger();
        int refineChunks = total == 0 ? 0 : Math.min(SWEEP_CHUNKS, total);
        parallel(cfg.threads, refineChunks, chunk -> {
            int from = (int) ((long) total * chunk / refineChunks);
            int to = (int) ((long) total * (chunk + 1) / refineChunks);
            EvalBuf buf = new EvalBuf(turn, seed);
            for (int i = from; i < to; i++) {
                if (cancel != null && cancel.get()) return;
                int n0 = refinedCount.incrementAndGet();
                if (progress != null && (n0 & 15) == 0) {
                    progress.update("refining " + n0 + " of " + total, 0.8 + 0.2 * n0 / Math.max(1, total));
                }
                refined[i] = refine(turn, brackets.get(i), (float) step, lo, hi, cfg, window, scope, buf);
            }
        });
        Map<String, Candidate> bands = new LinkedHashMap<>();
        for (Candidate c : refined) {
            if (c == null) continue;
            String key = (int) Math.floor(c.percent() / cfg.bandPercent) + ":" + c.pixels[0];
            Candidate prev = bands.get(key);
            if (prev == null || c.offset > prev.offset) bands.put(key, c);
        }
        List<Candidate> all = new ArrayList<>(bands.values());
        double[] carried = new double[all.size()];
        parallel(cfg.threads, all.size(), i -> {
            if (cancel != null && cancel.get()) return;
            carried[i] = carriedTarget(turn, all.get(i));
        });
        Map<Integer, List<Integer>> byBand = new LinkedHashMap<>();
        for (int i = 0; i < all.size(); i++) {
            byBand.computeIfAbsent((int) Math.floor(all.get(i).percent() / cfg.bandPercent), k -> new ArrayList<>()).add(i);
        }
        for (List<Integer> band : byBand.values()) {
            band.sort((x, y) -> {
                int c = compareMargin(carried[x], carried[y]);
                return c != 0 ? c : compareOffset(all.get(x), all.get(y));
            });
            for (int j = 0; j < Math.min(cfg.rowsPerBand, band.size()); j++) out.add(all.get(band.get(j)));
        }
        Map<Long, Candidate> furthestPerAngle = new LinkedHashMap<>();
        for (Candidate c : all) {
            long bucket = (long) Math.floor(unwrapNear(c.jumpFacing(turn), center) / cfg.angleBucketDeg);
            Candidate prev = furthestPerAngle.get(bucket);
            if (prev == null || c.offset > prev.offset) furthestPerAngle.put(bucket, c);
        }
        for (Candidate c : furthestPerAngle.values()) if (!out.contains(c)) out.add(c);
        return out;
    }

    public static void parallel(int threads, int tasks, java.util.function.IntConsumer task) {
        if (tasks <= 0) return;
        int n = Math.max(1, Math.min(threads, tasks));
        if (n == 1) {
            for (int i = 0; i < tasks; i++) task.accept(i);
            return;
        }
        ExecutorService pool = SolverThreads.newPool("sense-finder-worker", n);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < tasks; i++) {
                int index = i;
                futures.add(pool.submit(() -> task.accept(index)));
            }
            for (Future<?> f : futures) f.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        } catch (java.util.concurrent.ExecutionException ex) {
            throw new IllegalStateException(ex.getCause());
        } finally {
            pool.shutdownNow();
        }
    }

    private static int nearestAnchor(List<Anchor> anchors, double facing) {
        double origin = anchors.get(0).jumpFacing;
        double target = origin + Angles.wrapDelta(facing - origin);
        int lo = 0;
        int hi = anchors.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (origin + Angles.wrapDelta(anchors.get(mid).jumpFacing - origin) < target) lo = mid + 1;
            else hi = mid;
        }
        int best = lo;
        if (lo > 0) {
            double gapLo = Math.abs(Angles.wrapDelta(anchors.get(lo - 1).jumpFacing - facing));
            double gapHi = Math.abs(Angles.wrapDelta(anchors.get(lo).jumpFacing - facing));
            if (gapLo <= gapHi) best = lo - 1;
        }
        return best;
    }

    private static int[] best(Turn turn, Anchor anchor, int n, double p, int[] warm, int sweeps,
                              EvalBuf baseBuf, EvalBuf workBuf) {
        int[] pixels = pixelsToward(turn, anchor, n, p);
        double score = baseBuf.scoreFrom(pixels, p, 0);
        if (warm != null && warm[0] == n && !Arrays.equals(warm, pixels)) {
            double ws = workBuf.scoreFrom(warm, p, 0);
            if (ws > score) {
                score = ws;
                pixels = warm.clone();
                EvalBuf tmp = baseBuf;
                baseBuf = workBuf;
                workBuf = tmp;
            }
        }
        score = ascend(turn, pixels, p, score, sweeps, baseBuf, workBuf);
        return lands(score) ? pixels : null;
    }

    public static Candidate at(Turn turn, float sens, Window window, List<Anchor> anchors, Config cfg) {
        if (turn.angles() == 0 || window == null || anchors.isEmpty()) return null;
        double p = TurnProfile.pixelDeg(sens);
        Candidate best = null;
        double before = turn.before(turn.jumpTick());
        double center = unwrapNear(window.center(), before);
        long nFirst = (long) Math.ceil((center - 0.5 * window.width() - before) / p - 1.0e-9);
        long nLast = (long) Math.floor((center + 0.5 * window.width() - before) / p + 1.0e-9);
        PrefixSeed seed = new PrefixSeed(turn);
        EvalBuf baseBuf = new EvalBuf(turn, seed);
        EvalBuf workBuf = new EvalBuf(turn, seed);
        boolean[] scope = cfg.scope(turn);
        for (long nn = nFirst; nn <= nLast; nn++) {
            int n = (int) nn;
            int a = nearestAnchor(anchors, before + n * p);
            int[] pixels = best(turn, anchors.get(a), n, p, null, cfg.ascentSweeps, baseBuf, workBuf);
            if (pixels == null) continue;
            Candidate c = candidate(turn, sens, sens, sens, pixels, window, scope, baseBuf);
            if (c != null && (best == null || c.offset > best.offset)) best = c;
        }
        return best;
    }

    private static Candidate refine(Turn turn, Bracket b, float coarseStep, float lo, float hi, Config cfg, Window window,
                                    boolean[] scope, EvalBuf buf) {
        float from = Math.max(lo, b.lo - coarseStep);
        float to = Math.min(hi, b.hi + coarseStep);
        int steps = Math.max(1, cfg.refineSteps);
        double fine = (to - from) / (double) steps;
        float landLo = Float.NaN;
        float landHi = Float.NaN;
        float sens = Float.NaN;
        double best = Double.NEGATIVE_INFINITY;
        for (int i = 0; i <= steps; i++) {
            float s = (float) (from + i * fine);
            double sc = buf.scoreFrom(b.pixels, TurnProfile.pixelDeg(s), 0);
            if (!lands(sc)) continue;
            if (Float.isNaN(landLo)) {
                landLo = s;
                sens = s;
                best = sc;
            } else if (sc > best) {
                best = sc;
                sens = s;
            }
            landHi = s;
        }
        if (Float.isNaN(landLo)) return null;
        double p = TurnProfile.pixelDeg(sens);
        double[] yaws = quantizedYaws(turn, b.pixels, p);
        double facing = unwrapNear(yaws[turn.jumpTick()], window.center());
        double below = Math.max(0.0, facing - window.lo);
        double above = Math.max(0.0, window.hi - facing);
        return new Candidate(sens, landLo, landHi, p, b.pixels.clone(), best, yaws, turn.startYaw,
                turn.turnTicks, scope, below, above);
    }

    private static Candidate candidate(Turn turn, float sens, float landLo, float landHi, int[] pixels,
                                       Window window, boolean[] scope, EvalBuf buf) {
        double p = TurnProfile.pixelDeg(sens);
        double offset = buf.scoreFrom(pixels, p, 0);
        if (!lands(offset)) return null;
        double[] yaws = quantizedYaws(turn, pixels, p);
        double facing = unwrapNear(yaws[turn.jumpTick()], window.center());
        double below = Math.max(0.0, facing - window.lo);
        double above = Math.max(0.0, window.hi - facing);
        return new Candidate(sens, landLo, landHi, p, pixels.clone(), offset, yaws, turn.startYaw,
                turn.turnTicks, scope, below, above);
    }

    static double carriedTarget(Turn turn, Candidate c) {
        double sum = 0.0;
        double[] baseWrapped = null;
        EvalBuf baseBuf = null;
        EvalBuf workBuf = null;
        for (int k = 0; k < c.pixels.length; k++) {
            if (!c.scoped[k]) continue;
            if (c.hasMargin(k)) {
                sum += c.target(k);
                continue;
            }
            if (baseBuf == null) {
                baseWrapped = Angles.wrapAll(c.yaws);
                baseBuf = new EvalBuf(turn, baseWrapped);
                workBuf = new EvalBuf(turn, baseWrapped);
            }
            int tick = turn.turnTicks[k];
            workBuf.copySliceFrom(baseBuf, 0, tick);
            int below = pixelReach(turn, null, baseWrapped, workBuf, tick, -c.pixelDeg, 0L, null);
            workBuf.copySliceFrom(baseBuf, 0, tick);
            int above = pixelReach(turn, null, baseWrapped, workBuf, tick, c.pixelDeg, 0L, null);
            sum += (1 + below + above) * c.pixelDeg;
        }
        return sum;
    }

    public static void fillMargins(Turn turn, Candidate c, long probeNanos, AtomicBoolean cancel) {
        double[] baseWrapped = null;
        EvalBuf baseBuf = null;
        EvalBuf workBuf = null;
        for (int k = 0; k < c.pixels.length; k++) {
            if (!c.scoped[k] || c.hasMargin(k)) continue;
            if (cancel != null && cancel.get()) return;
            if (baseBuf == null) {
                baseWrapped = Angles.wrapAll(c.yaws);
                baseBuf = new EvalBuf(turn, baseWrapped);
                workBuf = new EvalBuf(turn, baseWrapped);
            }
            int tick = turn.turnTicks[k];
            int from = tick + 1;
            RestTemplate tpl = (probeNanos > 0L && from < turn.scenario.numTicks && turn.objective.tick > from
                    && !turn.objective.isCustomAngle()) ? RestTemplate.of(turn, from) : null;
            workBuf.copySliceFrom(baseBuf, 0, tick);
            int below = pixelReach(turn, tpl, baseWrapped, workBuf, tick, -c.pixelDeg, probeNanos, cancel);
            workBuf.copySliceFrom(baseBuf, 0, tick);
            int above = pixelReach(turn, tpl, baseWrapped, workBuf, tick, c.pixelDeg, probeNanos, cancel);
            if (cancel != null && cancel.get()) return;
            c.below[k] = below * c.pixelDeg;
            c.above[k] = above * c.pixelDeg;
            c.recomputeMarginCache();
        }
    }

    private static int pixelReach(Turn turn, RestTemplate tpl, double[] baseWrapped, EvalBuf buf, int tick,
                                  double pixel, long probeNanos, AtomicBoolean cancel) {
        int cap = Math.max(1, (int) Math.floor(MARGIN_CAP_DEG / Math.abs(pixel)));
        int in = 0;
        int out = 1;
        double[][] warm = {baseWrapped};
        while (out <= cap && shiftLands(turn, tpl, baseWrapped, warm, buf, tick, out * pixel, probeNanos, cancel)) {
            in = out;
            out *= 2;
            if (cancel != null && cancel.get()) return in;
        }
        if (out > cap) {
            if (in == cap || shiftLands(turn, tpl, baseWrapped, warm, buf, tick, cap * pixel, probeNanos, cancel)) {
                return cap;
            }
            out = cap;
        }
        while (out - in > 1) {
            if (cancel != null && cancel.get()) return in;
            int mid = (in + out) >>> 1;
            if (shiftLands(turn, tpl, baseWrapped, warm, buf, tick, mid * pixel, probeNanos, cancel)) in = mid;
            else out = mid;
        }
        return in;
    }

    private static boolean shiftLands(Turn turn, RestTemplate tpl, double[] baseWrapped, double[][] warm, EvalBuf buf,
                                      int tick, double delta, long probeNanos, AtomicBoolean cancel) {
        if (!Double.isNaN(buf.shiftOffset(baseWrapped, tick, delta))) return true;
        if (probeNanos <= 0L || tpl == null) return false;
        int from = tpl.from;
        double[] shifted = shifted(baseWrapped, tick, delta);
        double[] cand = shifted;
        if (warm[0] != baseWrapped) {
            cand = shifted.clone();
            System.arraycopy(warm[0], from, cand, from, cand.length - from);
            if (!Double.isNaN(offsetOf(turn, cand))) {
                warm[0] = cand;
                return true;
            }
        }
        double[] solved = solveRest(turn, tpl, cand, CertifiedBnb.Mode.FIRST_FEASIBLE, probeNanos, cancel);
        if (solved != null) {
            warm[0] = solved;
            return true;
        }
        return false;
    }

    public static Comparator<Candidate> by(Mode mode) {
        if (mode == Mode.FURTHEST) return furthest();
        if (mode == Mode.SENSE) return sense();
        return margin();
    }

    public static Comparator<Candidate> sense() {
        return (a, b) -> {
            int c = Float.compare(b.sens, a.sens);
            if (c != 0) return c;
            c = compareMargin(a.totalTarget(), b.totalTarget());
            if (c != 0) return c;
            return compareOffset(a, b);
        };
    }

    public static Comparator<Candidate> margin() {
        return (a, b) -> {
            int c = compareMargin(a.totalTarget(), b.totalTarget());
            if (c != 0) return c;
            c = compareOffset(a, b);
            if (c != 0) return c;
            return Float.compare(b.sens, a.sens);
        };
    }

    public static Comparator<Candidate> furthest() {
        return (a, b) -> {
            int c = compareOffset(a, b);
            if (c != 0) return c;
            c = compareMargin(a.totalTarget(), b.totalTarget());
            if (c != 0) return c;
            return Float.compare(b.sens, a.sens);
        };
    }

    private static int compareMargin(double ma, double mb) {
        long qa = Math.round(ma / MARGIN_TIE);
        long qb = Math.round(mb / MARGIN_TIE);
        return Long.compare(qb, qa);
    }

    private static int compareOffset(Candidate a, Candidate b) {
        long qa = Math.round(a.offset / OFFSET_TIE);
        long qb = Math.round(b.offset / OFFSET_TIE);
        return Long.compare(qb, qa);
    }

    public static List<Candidate> ranked(List<Candidate> list, Mode mode) {
        int n = list.size();
        if (n <= 1) return Collections.unmodifiableList(new ArrayList<>(list));
        final Candidate[] arr = list.toArray(new Candidate[n]);
        final double[] snapTargets = new double[n];
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            snapTargets[i] = arr[i].totalTarget();
            order[i] = i;
        }
        Arrays.sort(order, (ia, ib) -> {
            Candidate a = arr[ia];
            Candidate b = arr[ib];
            double ma = snapTargets[ia];
            double mb = snapTargets[ib];
            if (mode == Mode.FURTHEST) {
                int c = compareOffset(a, b);
                if (c != 0) return c;
                c = compareMargin(ma, mb);
                if (c != 0) return c;
                return Float.compare(b.sens, a.sens);
            }
            if (mode == Mode.SENSE) {
                int c = Float.compare(b.sens, a.sens);
                if (c != 0) return c;
                c = compareMargin(ma, mb);
                if (c != 0) return c;
                return compareOffset(a, b);
            }
            int c = compareMargin(ma, mb);
            if (c != 0) return c;
            c = compareOffset(a, b);
            if (c != 0) return c;
            return Float.compare(b.sens, a.sens);
        });
        List<Candidate> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(arr[order[i]]);
        return Collections.unmodifiableList(out);
    }
}

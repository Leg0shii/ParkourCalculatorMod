package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public final class InputSmooth {

    public static final double PLAIN_SHARE = 1.0 / 3.0;
    public static final double POLISH_SHARE = 0.15;
    public static final double PLAN_SHARE = 0.5;
    public static final double SWAP_SHARE = 0.3;
    public static final double SWAP_STEP_SHARE = 0.4;
    public static final int SWAP_ROUNDS = 3;
    public static final long MIN_SLICE_NANOS = 150_000_000L;
    public static final long MAX_SLICE_NANOS = 1_000_000_000L;
    public static final int SLICES_PER_SCREEN = 16;
    public static final double DRIVE_CHANGE_COST = 0.5;

    private static final double FEAS_TOL = 0.0;
    private static final double COST_TIE = 1.0e-9;
    private static final int SCREEN_SHAPE_ITERS = 10;
    private static final long SCREEN_SHAPE_CAP_NANOS = 60_000_000L;
    private static final long SCREEN_TFS_CAP_NANOS = 150_000_000L;
    private static final double PROMISING_COST_PAD = 0.85;
    private static final int FAIL_INVALIDATE_RADIUS = 20;

    private static final ShapeSmooth.Weights REPAIR_METRIC =
            new ShapeSmooth.Weights(ShapeSmooth.Norm.L2, 1.0, 1.0, 0.0, 0.0);
    private static final ShapeSmooth.Weights SCREEN_EASE =
            new ShapeSmooth.Weights(ShapeSmooth.Norm.L1, 0.0, 1.0, 1.0, 0.0);

    private static final class PoolHolder {
        static final ExecutorService POOL = Executors.newFixedThreadPool(
                Math.max(1, TrendFilterSmooth.defaultThreads()),
                r -> {
                    Thread th = new Thread(r, "smoother-inputs");
                    th.setDaemon(true);
                    return th;
                });
    }

    public interface Resolver {
        double[] resolve(JumpSpec guardedSpec, double[] seed, long deadlineNanos, AtomicBoolean cancel);
    }

    public static final class Options {
        public boolean allowA = true;
        public boolean allowD = true;
        public boolean keepSprint;
        public Resolver resolver;
    }

    public static final class Report {
        public final double[] yaws;
        public final JumpPhysicsInputs scenario;
        public final TickInputs[] inputs;
        public final int changed;
        public final int tried;
        public final TrendFilterSmooth.Stop stop;
        public final long nanos;
        public final double[] plainYaws;
        public final double watchCost;
        public final double plainWatchCost;
        public final int driveChanges;
        public final int plainDriveChanges;

        Report(double[] yaws, JumpPhysicsInputs scenario, TickInputs[] inputs, int changed, int tried,
               TrendFilterSmooth.Stop stop, long nanos, double[] plainYaws, double watchCost, double plainWatchCost,
               int driveChanges, int plainDriveChanges) {
            this.yaws = yaws;
            this.scenario = scenario;
            this.inputs = inputs;
            this.changed = changed;
            this.tried = tried;
            this.stop = stop;
            this.nanos = nanos;
            this.plainYaws = plainYaws;
            this.watchCost = watchCost;
            this.plainWatchCost = plainWatchCost;
            this.driveChanges = driveChanges;
            this.plainDriveChanges = plainDriveChanges;
        }
    }

    private static final class State {
        final JumpPhysicsInputs scenario;
        final double[] yaws;
        final TurnShape shape;
        final WatchScore watch;
        final TickInputs[] inputs;
        final double objective;
        final int driveChanges;
        final double cost;

        State(JumpPhysicsInputs scenario, double[] yaws, TurnShape shape, WatchScore watch, TickInputs[] inputs,
              double objective) {
            this.driveChanges = driveChanges(scenario);
            this.cost = watch.cost + DRIVE_CHANGE_COST * driveChanges;
            this.scenario = scenario;
            this.yaws = yaws;
            this.shape = shape;
            this.watch = watch;
            this.inputs = inputs;
            this.objective = objective;
        }

        boolean betterThan(State other) {
            if (cost < other.cost - COST_TIE) {
                return true;
            }
            if (cost > other.cost + COST_TIE) {
                return false;
            }
            if (watch.betterThan(other.watch)) {
                return true;
            }
            if (other.watch.betterThan(watch)) {
                return false;
            }
            return shape.edges < other.shape.edges;
        }

        int changed() {
            int n = 0;
            for (TickInputs c : inputs) if (c != null) n++;
            return n;
        }
    }

    private static final class Move {
        final int tick;
        final TickInputs inputs;
        final TickInputs original;
        final double[] seed;

        Move(int tick, TickInputs inputs, TickInputs original, double[] seed) {
            this.tick = tick;
            this.inputs = inputs;
            this.original = original;
            this.seed = seed;
        }
    }

    private InputSmooth() {
    }

    public static Report smooth(ExactJumpModel exact, JumpSpec spec, double[] seedAbsWrapped, double giveBack,
                                Options opt, long deadlineNanos, AtomicBoolean cancel) {
        long t0 = System.nanoTime();
        long total = Math.max(1L, deadlineNanos - t0);
        JumpPhysicsInputs base = spec.asScenario();
        int n = base.numTicks;
        double anchor = base.startYaw;
        boolean max = spec.objective.sense == Objective.Sense.MAX;
        JumpConstraintCompiler.Compiled comp = JumpConstraintCompiler.compile(spec);
        double[] seed = Angles.wrapAll(seedAbsWrapped.clone());
        double[] seedGf = base.toGameFacings(seed);
        ForwardPath seedPath = exact.forward(base, seedGf);
        if (seedAbsWrapped.length != n || comp.maxViolation(seedGf, seedPath) > FEAS_TOL) {
            return new Report(seedAbsWrapped, base, new TickInputs[n], 0, 0, TrendFilterSmooth.Stop.CONVERGED,
                    System.nanoTime() - t0, seedAbsWrapped, Double.NaN, Double.NaN, 0, 0);
        }
        double reference = spec.objective.evaluate(seedPath);

        long plainDeadline = t0 + (long) (total * PLAIN_SHARE);
        TrendFilterSmooth.Report plain = SmoothPortfolio.smoothReport(exact, spec, seed, giveBack, plainDeadline, cancel);
        double[] plainYaws = plain.yaws;
        JumpPhysicsInputs editable = TickInputs.editable(base);
        State plainState = state(exact, spec, editable, plainYaws, new TickInputs[n], anchor);
        State inc = plainState;
        TickInputs[] original = new TickInputs[n];
        for (int t = 0; t < n; t++) original[t] = TickInputs.of(editable, t);
        if (!opt.keepSprint) {
            long planDeadline = System.nanoTime() + (long) (Math.max(0L, deadlineNanos - System.nanoTime()) * PLAN_SHARE);
            State planned = planned(exact, spec, comp, seed, max, reference, giveBack, anchor, opt, planDeadline, cancel);
            if (planned != null && planned.betterThan(inc)) {
                if (SolverTrace.on()) {
                    SolverTrace.log("ENGINE", "input smooth release plan: %s -> %s (%d ticks, %d forward key changes)", inc.watch,
                            planned.watch, planned.changed(), planned.driveChanges);
                }
                inc = planned;
            }
        }
        boolean planWon = inc != plainState;
        State[] sources = planWon ? new State[]{plainState, inc} : new State[]{plainState};
        State lastSwap = null;
        for (State source : sources) {
            State swapped = swapRound(exact, spec, comp, source, inc, editable, original, max, reference, giveBack, anchor,
                    opt, deadlineNanos, cancel);
            if (swapped != null) {
                inc = swapped;
                lastSwap = swapped;
            }
        }
        for (int round = 1; round < SWAP_ROUNDS && lastSwap != null && lastSwap == inc; round++) {
            lastSwap = swapRound(exact, spec, comp, inc, inc, editable, original, max, reference, giveBack, anchor, opt,
                    deadlineNanos, cancel);
            if (lastSwap != null) {
                inc = lastSwap;
            }
        }

        long screenDeadline = deadlineNanos - (long) (total * POLISH_SHARE);
        int tried = 0;
        TrendFilterSmooth.Stop stop = TrendFilterSmooth.Stop.CONVERGED;
        Set<Long> failed = new HashSet<>();
        int par = Math.max(1, TrendFilterSmooth.threads());
        AtomicBoolean token = cancel != null ? cancel : new AtomicBoolean(false);
        outer:
        while (!planWon) {
            if (cancel != null && cancel.get()) {
                stop = TrendFilterSmooth.Stop.CANCELLED;
                break;
            }
            if (System.nanoTime() >= screenDeadline) {
                stop = TrendFilterSmooth.Stop.BUDGET;
                break;
            }
            List<Move> allMoves = moves(inc, original, anchor, opt, exact.airTapSprint() ? editable : null);
            List<Move> moves = new ArrayList<>(allMoves.size());
            for (Move m : allMoves) {
                if (!failed.contains(moveKey(m.tick, m.inputs))) {
                    moves.add(m);
                }
            }
            if (moves.isEmpty()) {
                break;
            }
            boolean improved = false;
            int idx = 0;
            while (idx < moves.size()) {
                if (cancel != null && cancel.get()) {
                    stop = TrendFilterSmooth.Stop.CANCELLED;
                    break outer;
                }
                long now = System.nanoTime();
                if (now >= screenDeadline) {
                    stop = TrendFilterSmooth.Stop.BUDGET;
                    break outer;
                }
                int batchEnd = Math.min(moves.size(), idx + par);
                long slice = Math.max(MIN_SLICE_NANOS, Math.min(MAX_SLICE_NANOS, (screenDeadline - now) / SLICES_PER_SCREEN));
                final State baseInc = inc;
                int batchLen = batchEnd - idx;
                State[] results = new State[batchLen];
                if (batchLen == 1 || par == 1) {
                    Move m = moves.get(idx);
                    tried++;
                    results[0] = evaluate(exact, spec, comp, baseInc, m, max, reference, giveBack, anchor, slice, opt, token);
                } else {
                    List<Future<State>> futures = new ArrayList<>(batchLen);
                    for (int bi = 0; bi < batchLen; bi++) {
                        final Move m = moves.get(idx + bi);
                        tried++;
                        futures.add(PoolHolder.POOL.submit(() ->
                                evaluate(exact, spec, comp, baseInc, m, max, reference, giveBack, anchor, slice, opt, token)));
                    }
                    for (int bi = 0; bi < batchLen; bi++) {
                        try {
                            results[bi] = futures.get(bi).get();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    }
                }
                State bestCand = null;
                Move bestMove = null;
                for (int bi = 0; bi < batchLen; bi++) {
                    Move m = moves.get(idx + bi);
                    State cand = results[bi];
                    if (cand != null && cand.betterThan(inc)) {
                        if (bestCand == null || cand.betterThan(bestCand)) {
                            bestCand = cand;
                            bestMove = m;
                        }
                    } else {
                        failed.add(moveKey(m.tick, m.inputs));
                    }
                }
                if (bestCand != null) {
                    if (SolverTrace.on()) {
                        SolverTrace.log("ENGINE", "input smooth T%d %s -> %s: %s -> %s", bestMove.tick + 1,
                                String.valueOf(inputsAt(inc, bestMove.tick)), bestMove.inputs.label(), inc.shape, bestCand.shape);
                    }
                    inc = bestCand;
                    invalidateAround(failed, bestMove.tick);
                    improved = true;
                    break;
                }
                idx = batchEnd;
            }
            if (!improved) {
                break;
            }
        }

        int changed = inc.changed();
        if (changed == 0) {
            return new Report(plainYaws, base, new TickInputs[n], 0, tried, plain.stop, System.nanoTime() - t0, plainYaws,
                    plainState.watch.cost, plainState.watch.cost, plainState.driveChanges, plainState.driveChanges);
        }
        JumpSpec finalSpec = new JumpSpec(inc.scenario, new ArrayList<>(spec.constraints), spec.objective);
        State best = inc;
        if (!(cancel != null && cancel.get()) && System.nanoTime() < deadlineNanos) {
            double remaining = remainingGiveBack(max, reference, inc.objective, giveBack);
            TrendFilterSmooth.Report polish = SmoothPortfolio.smoothReport(exact, finalSpec, inc.yaws, remaining,
                    deadlineNanos, cancel);
            if (polish.yaws != null && accepts(exact, finalSpec, comp, polish.yaws, max, reference, giveBack)) {
                State polished = state(exact, spec, inc.scenario, polish.yaws, inc.inputs, anchor);
                if (polished.betterThan(best)) {
                    best = polished;
                }
            }
        }
        boolean tapped = exact.airTapSprint() && SprintTap.firstNew(editable, best.scenario) >= 0;
        if (tapped || !best.betterThan(plainState)) {
            return new Report(plainYaws, base, new TickInputs[n], 0, tried, plain.stop, System.nanoTime() - t0, plainYaws,
                    plainState.watch.cost, plainState.watch.cost, plainState.driveChanges, plainState.driveChanges);
        }
        return new Report(best.yaws, best.scenario, best.inputs, changed, tried, stop, System.nanoTime() - t0, plainYaws,
                best.watch.cost, plainState.watch.cost, best.driveChanges, plainState.driveChanges);
    }

    private static long moveKey(int tick, TickInputs inputs) {
        return (((long) tick) << 8) | (inputs.hashCode() & 0xFFL);
    }

    private static void invalidateAround(Set<Long> failed, int center) {
        if (failed.isEmpty()) return;
        Iterator<Long> it = failed.iterator();
        while (it.hasNext()) {
            int t = (int) (it.next().longValue() >> 8);
            if (Math.abs(t - center) <= FAIL_INVALIDATE_RADIUS) {
                it.remove();
            }
        }
    }

    private static TickInputs inputsAt(State s, int t) {
        return TickInputs.of(s.scenario, t);
    }

    static List<Move> moves(State inc, TickInputs[] original, double anchor, Options opt, JumpPhysicsInputs tapBase) {
        JumpPhysicsInputs sc = inc.scenario;
        int n = sc.numTicks;
        double[] d = TurnShape.deltas(anchor, inc.yaws);
        int[] drives = new int[n];
        for (int t = 0; t < n; t++) drives[t] = drive(sc, t);
        List<Integer> order = new ArrayList<>();
        double[] rough = new double[n];
        for (int t = 0; t < n; t++) {
            if (!eligible(sc, original, t)) continue;
            double r = 0.0;
            if (t >= 1) r += Math.abs(d[t] - d[t - 1]);
            if (t + 1 < n) r += Math.abs(d[t + 1] - d[t]);
            rough[t] = r;
            order.add(t);
        }
        order.sort((x, y) -> Double.compare(rough[y], rough[x]));
        List<TickInputs> alpha = alphabet(opt);
        double maxCost = inc.cost + COST_TIE;
        List<Move> out = new ArrayList<>();
        for (int t : order) {
            TickInputs cur = TickInputs.of(sc, t);
            if (cur == null) continue;
            int curD = drives[t];
            int beforeEdges = (t > 0 && drives[t - 1] != curD ? 1 : 0)
                    + (t + 1 < n && curD != drives[t + 1] ? 1 : 0);
            for (TickInputs c : alpha) {
                if (c.equals(cur)) continue;
                int newD = driveOf(c);
                int afterEdges = (t > 0 && drives[t - 1] != newD ? 1 : 0)
                        + (t + 1 < n && newD != drives[t + 1] ? 1 : 0);
                int candDrives = inc.driveChanges + (afterEdges - beforeEdges);
                if (DRIVE_CHANGE_COST * candDrives > maxCost) continue;
                if (!realizable(sc, t, c)) continue;
                if (tapBase != null && tapsIntoSprint(tapBase, sc, t, c)) {
                    continue;
                }
                out.add(new Move(t, c, original[t], seedFor(inc.yaws, cur, c, t)));
            }
        }
        return out;
    }

    private static int driveOf(TickInputs c) {
        if (c.forward()) return c.sprint ? 2 : 1;
        return c.s && !c.w ? -1 : 0;
    }

    public static boolean eligible(JumpPhysicsInputs sc, TickInputs[] original, int t) {
        if (original[t] == null) return false;
        if (sc.jumpAt(t) && sc.contactAt(t)) return false;
        if (sc.sneakAt(t)) return false;
        return true;
    }

    public static List<TickInputs> alphabet(Options opt) {
        List<TickInputs> out = new ArrayList<>();
        if (!opt.keepSprint) out.add(TickInputs.NONE);
        out.add(new TickInputs(true, false, false, false, true));
        if (opt.allowA) out.add(new TickInputs(true, true, false, false, true));
        if (opt.allowD) out.add(new TickInputs(true, false, false, true, true));
        if (opt.keepSprint) return out;
        if (opt.allowA) out.add(new TickInputs(false, true, false, false, false));
        if (opt.allowD) out.add(new TickInputs(false, false, false, true, false));
        out.add(new TickInputs(false, false, true, false, false));
        out.add(new TickInputs(true, false, false, false, false));
        if (opt.allowA) out.add(new TickInputs(true, true, false, false, false));
        if (opt.allowD) out.add(new TickInputs(true, false, false, true, false));
        return out;
    }

    public static boolean realizable(JumpPhysicsInputs sc, int t, TickInputs c) {
        int n = sc.numTicks;
        boolean prevSprint = t == 0
                ? (sc.incomingSprint == null || sc.incomingSprint)
                : sc.sprintAt(t - 1);
        if (c.forward() && !c.sprint) {
            if (prevSprint) return false;
            boolean prevForward = t > 0 && sc.forwardAt(t - 1) >= 0.8F * TickInputs.SCALE;
            if (sc.contactAt(t) && !prevForward) return false;
        }
        if (c.sprint && t + 1 < n) {
            boolean nextForward = sc.forwardAt(t + 1) >= 0.8F * TickInputs.SCALE;
            if (nextForward && !sc.sprintAt(t + 1)) return false;
        }
        return true;
    }

    private static boolean tapsIntoSprint(JumpPhysicsInputs base, JumpPhysicsInputs current, int t, TickInputs c) {
        JumpPhysicsInputs moved = TickInputs.cloneInputs(current);
        c.applyTo(moved, t);
        return SprintTap.firstNew(base, moved) >= 0;
    }

    private static double thrustAngleDeg(TickInputs c) {
        int fwd = (c.w ? 1 : 0) - (c.s ? 1 : 0);
        int str = (c.a ? 1 : 0) - (c.d ? 1 : 0);
        if (fwd == 0 && str == 0) return Double.NaN;
        return Angles.deg(StrictMath.atan2(-str, fwd));
    }

    private static double[] seedFor(double[] yaws, TickInputs cur, TickInputs next, int t) {
        double a0 = thrustAngleDeg(cur);
        double a1 = thrustAngleDeg(next);
        if (!Double.isNaN(a0) && !Double.isNaN(a1)) {
            double shift = Angles.wrapDelta(a0 - a1);
            if (Math.abs(shift) > 1.0e-6) {
                double[] s = yaws.clone();
                s[t] = Angles.wrap(s[t] + shift);
                return s;
            }
        }
        return yaws;
    }

    private static State evaluate(ExactJumpModel exact, JumpSpec spec, JumpConstraintCompiler.Compiled comp, State inc,
                                  Move m, boolean max, double reference, double giveBack, double anchor, long slice,
                                  Options opt, AtomicBoolean cancel) {
        JumpPhysicsInputs sc = TickInputs.cloneInputs(inc.scenario);
        m.inputs.applyTo(sc, m.tick);
        JumpSpec plainSpec = new JumpSpec(sc, new ArrayList<>(spec.constraints), spec.objective);
        double[] yaws = m.seed;
        double[] gf = sc.toGameFacings(yaws);
        ForwardPath path = exact.forward(sc, gf);
        double vSeed = comp.maxViolation(gf, path);
        double obj = spec.objective.evaluate(path);
        boolean feasible = vSeed <= FEAS_TOL && withinGiveBack(max, reference, obj, giveBack);
        double[] repairStart = yaws;
        if (!feasible && m.seed != inc.yaws) {
            double[] gfAlt = sc.toGameFacings(inc.yaws);
            ForwardPath pathAlt = exact.forward(sc, gfAlt);
            double vAlt = comp.maxViolation(gfAlt, pathAlt);
            double objAlt = spec.objective.evaluate(pathAlt);
            if (vAlt <= FEAS_TOL && withinGiveBack(max, reference, objAlt, giveBack)) {
                yaws = inc.yaws;
                path = pathAlt;
                obj = objAlt;
                feasible = true;
            } else if (vAlt < vSeed) {
                repairStart = inc.yaws;
            }
        }
        JumpSpec guarded = TrendFilterSmooth.guard(sc, plainSpec, max, reference, giveBack);
        ShapeSmooth shape = null;
        if (!feasible) {
            long tRep = System.nanoTime();
            List<JumpConstraint> repairRows = DeWiggle.usable(sc, guarded);
            if (!repairRows.isEmpty()) {
                JumpConstraintCompiler.Compiled gComp = JumpConstraintCompiler.compile(guarded);
                boolean[] held = DeWiggle.heldByFacing(sc.numTicks, guarded);
                double[] repaired = DeWiggle.repair(exact, sc, gComp, guarded, repairRows, null, repairStart,
                        -1, -1, held, cancel);
                if (repaired != null) {
                    ForwardPath rp = acceptPath(exact, sc, spec, comp, repaired, max, reference, giveBack);
                    if (rp != null) {
                        yaws = repaired;
                        path = rp;
                        obj = spec.objective.evaluate(rp);
                        feasible = true;
                    }
                }
            }
            if (!feasible) {
                shape = new ShapeSmooth(exact, guarded);
                double[] restored = shape.restore(repairStart, REPAIR_METRIC);
                if (restored != null) {
                    ForwardPath rp = acceptPath(exact, sc, spec, comp, restored, max, reference, giveBack);
                    if (rp != null) {
                        yaws = restored;
                        path = rp;
                        obj = spec.objective.evaluate(rp);
                        feasible = true;
                    }
                }
            }
            SmoothProfile.add("inputs.localRepair", tRep);
        }
        if (!feasible) {
            if (opt.resolver == null || driveOf(m.inputs) == drive(inc.scenario, m.tick)) return null;
            long t0 = System.nanoTime();
            yaws = opt.resolver.resolve(guarded, repairStart, System.nanoTime() + slice, cancel);
            SmoothProfile.add("inputs.resolve", t0);
            if (yaws == null) return null;
            yaws = Angles.wrapAll(yaws.clone());
            path = acceptPath(exact, sc, spec, comp, yaws, max, reference, giveBack);
            if (path == null) return null;
            obj = spec.objective.evaluate(path);
        }

        double[] smoothed = yaws;
        ForwardPath finalPath = path;
        long tShape = System.nanoTime();
        if (shape == null) {
            shape = new ShapeSmooth(exact, guarded);
        }
        long shapeCap = System.nanoTime() + Math.min(slice / 3, SCREEN_SHAPE_CAP_NANOS);
        double[] fastSmoothed = shape.run(yaws, SCREEN_EASE, SCREEN_SHAPE_ITERS, shapeCap, cancel);
        SmoothProfile.add("inputs.shapeScreen", tShape);
        if (fastSmoothed != null) {
            ForwardPath fp = acceptPath(exact, sc, spec, comp, fastSmoothed, max, reference, giveBack);
            if (fp != null) {
                smoothed = fastSmoothed;
                finalPath = fp;
                obj = spec.objective.evaluate(fp);
            }
        }
        TickInputs[] inputs = inc.inputs.clone();
        inputs[m.tick] = m.inputs.equals(m.original) ? null : m.inputs;
        State fastState = stateFromPath(spec, sc, smoothed, finalPath, inputs, anchor);
        if (fastState.betterThan(inc)) {
            return fastState;
        }
        if (fastState.cost <= inc.cost + PROMISING_COST_PAD) {
            double remaining = remainingGiveBack(max, reference, obj, giveBack);
            long t1 = System.nanoTime();
            TrendFilterSmooth.Report r = TrendFilterSmooth.smoothReport(exact, plainSpec, smoothed, remaining,
                    System.nanoTime() + Math.min(slice, SCREEN_TFS_CAP_NANOS), cancel);
            SmoothProfile.add("inputs.smooth", t1);
            if (r.yaws != null) {
                ForwardPath sp = acceptPath(exact, sc, spec, comp, r.yaws, max, reference, giveBack);
                if (sp != null) {
                    State tfsState = stateFromPath(spec, sc, r.yaws, sp, inputs, anchor);
                    if (tfsState.betterThan(fastState)) {
                        return tfsState;
                    }
                }
            }
        }
        return fastState;
    }

    private static State state(ExactJumpModel exact, JumpSpec spec, JumpPhysicsInputs sc, double[] yaws,
                               TickInputs[] inputs, double anchor) {
        ForwardPath path = exact.forward(sc, sc.toGameFacings(yaws));
        return stateFromPath(spec, sc, yaws, path, inputs, anchor);
    }

    private static State stateFromPath(JumpSpec spec, JumpPhysicsInputs sc, double[] yaws, ForwardPath path,
                                       TickInputs[] inputs, double anchor) {
        return new State(sc, yaws, TurnShape.of(anchor, yaws).withEdges(edges(sc)), WatchScore.of(anchor, yaws, path),
                inputs, spec.objective.evaluate(path));
    }

    private static ForwardPath acceptPath(ExactJumpModel exact, JumpPhysicsInputs sc, JumpSpec spec,
                                          JumpConstraintCompiler.Compiled comp, double[] yaws, boolean max,
                                          double reference, double giveBack) {
        double[] gf = sc.toGameFacings(yaws);
        ForwardPath path = exact.forward(sc, gf);
        if (comp.maxViolation(gf, path) > FEAS_TOL) return null;
        return withinGiveBack(max, reference, spec.objective.evaluate(path), giveBack) ? path : null;
    }

    private static State planned(ExactJumpModel exact, JumpSpec spec, JumpConstraintCompiler.Compiled comp, double[] seed,
                                 boolean max, double reference, double giveBack, double anchor, Options opt,
                                 long deadlineNanos, AtomicBoolean cancel) {
        long t0 = System.nanoTime();
        ReleasePlan.Result plan = ReleasePlan.plan(exact, spec, seed, giveBack, opt.allowA, opt.allowD, opt.resolver,
                deadlineNanos, cancel);
        SmoothProfile.add("inputs.plan", t0);
        if (plan == null) {
            return null;
        }
        JumpSpec plannedSpec = new JumpSpec(plan.scenario, new ArrayList<>(spec.constraints), spec.objective);
        ForwardPath rawPath = acceptPath(exact, plan.scenario, spec, comp, plan.yaws, max, reference, giveBack);
        if (rawPath == null) {
            return null;
        }
        State raw = stateFromPath(spec, plan.scenario, plan.yaws, rawPath, plan.inputs, anchor);
        double remaining = remainingGiveBack(max, reference, raw.objective, giveBack);
        long t1 = System.nanoTime();
        TrendFilterSmooth.Report polish = SmoothPortfolio.smoothReport(exact, plannedSpec, plan.yaws, remaining,
                deadlineNanos, cancel);
        SmoothProfile.add("inputs.planSmooth", t1);
        if (polish.yaws == null) {
            return raw;
        }
        ForwardPath polPath = acceptPath(exact, plan.scenario, spec, comp, polish.yaws, max, reference, giveBack);
        if (polPath == null) {
            return raw;
        }
        State polished = stateFromPath(spec, plan.scenario, polish.yaws, polPath, plan.inputs, anchor);
        return polished.betterThan(raw) ? polished : raw;
    }

    private static State swapRound(ExactJumpModel exact, JumpSpec spec, JumpConstraintCompiler.Compiled comp, State source,
                                   State inc, JumpPhysicsInputs editable, TickInputs[] original, boolean max,
                                   double reference, double giveBack, double anchor, Options opt, long deadlineNanos,
                                   AtomicBoolean cancel) {
        long swapDeadline = System.nanoTime() + (long) (Math.max(0L, deadlineNanos - System.nanoTime()) * SWAP_SHARE);
        State swapped = swapped(exact, spec, comp, source, editable, original, max, reference, giveBack, anchor, opt,
                swapDeadline, cancel);
        if (swapped == null || !swapped.betterThan(inc)) {
            return null;
        }
        if (SolverTrace.on()) {
            SolverTrace.log("ENGINE", "input smooth key swap: %s -> %s (%d ticks, %d forward key changes)", inc.watch,
                    swapped.watch, swapped.changed(), swapped.driveChanges);
        }
        return swapped;
    }

    private static State swapped(ExactJumpModel exact, JumpSpec spec, JumpConstraintCompiler.Compiled comp, State source,
                                 JumpPhysicsInputs editable, TickInputs[] original, boolean max, double reference,
                                 double giveBack, double anchor, Options opt, long deadlineNanos, AtomicBoolean cancel) {
        long t0 = System.nanoTime();
        JumpSpec sourceSpec = new JumpSpec(source.scenario, new ArrayList<>(spec.constraints), spec.objective);
        KeySwap.Result swap = KeySwap.plan(exact, sourceSpec, source.yaws, opt.allowA, opt.allowD, opt.keepSprint);
        if (swap == null || (exact.airTapSprint() && SprintTap.firstNew(editable, swap.scenario) >= 0)) {
            return null;
        }
        JumpSpec guarded = TrendFilterSmooth.guard(swap.scenario, sourceSpec, max, reference, giveBack);
        int picked = swap.changed;
        long stepDeadline = System.nanoTime() + (long) (Math.max(0L, deadlineNanos - System.nanoTime()) * SWAP_STEP_SHARE);
        KeySwap.Result stepwise = KeySwap.realise(exact, sourceSpec, source.yaws, swap, guarded.constraints, stepDeadline,
                cancel);
        SmoothProfile.add("inputs.swap", t0);
        if (SolverTrace.on()) {
            SolverTrace.log("ENGINE", "input smooth key swap: %d of %d ticks land", stepwise == null ? 0 : stepwise.changed,
                    picked);
        }
        State best = null;
        if (stepwise != null) {
            long polishDeadline = stepwise.changed < picked
                    ? System.nanoTime() + (long) (Math.max(0L, deadlineNanos - System.nanoTime()) * SWAP_STEP_SHARE)
                    : deadlineNanos;
            best = swapState(exact, spec, comp, stepwise, editable, original, max, reference, giveBack, anchor,
                    polishDeadline, cancel);
        }
        if (stepwise == null || stepwise.changed < picked) {
            long t1 = System.nanoTime();
            KeySwap.Result whole = KeySwap.compensate(exact, sourceSpec, swap, guarded.constraints, deadlineNanos, cancel);
            SmoothProfile.add("inputs.swapWhole", t1);
            if (whole != null) {
                State helped = swapState(exact, spec, comp, whole, editable, original, max, reference, giveBack, anchor,
                        deadlineNanos, cancel);
                if (helped != null && (best == null || helped.betterThan(best))) {
                    best = helped;
                }
            }
        }
        return best;
    }

    private static State swapState(ExactJumpModel exact, JumpSpec spec, JumpConstraintCompiler.Compiled comp,
                                   KeySwap.Result swap, JumpPhysicsInputs editable, TickInputs[] original, boolean max,
                                   double reference, double giveBack, double anchor, long deadlineNanos,
                                   AtomicBoolean cancel) {
        if (exact.airTapSprint() && SprintTap.firstNew(editable, swap.scenario) >= 0) {
            return null;
        }
        JumpSpec swapSpec = new JumpSpec(swap.scenario, new ArrayList<>(spec.constraints), spec.objective);
        double[] yaws = swap.yaws;
        ForwardPath rawPath = acceptPath(exact, swap.scenario, spec, comp, yaws, max, reference, giveBack);
        if (rawPath == null) {
            return null;
        }
        int n = swap.scenario.numTicks;
        TickInputs[] inputs = new TickInputs[n];
        for (int t = 0; t < n; t++) {
            TickInputs now = TickInputs.of(swap.scenario, t);
            inputs[t] = now == null || now.equals(original[t]) ? null : now;
        }
        State raw = stateFromPath(spec, swap.scenario, yaws, rawPath, inputs, anchor);
        double remaining = remainingGiveBack(max, reference, raw.objective, giveBack);
        long t1 = System.nanoTime();
        TrendFilterSmooth.Report polish = SmoothPortfolio.smoothReport(exact, swapSpec, yaws, remaining, deadlineNanos, cancel);
        SmoothProfile.add("inputs.swapSmooth", t1);
        if (polish.yaws == null) {
            return raw;
        }
        ForwardPath polPath = acceptPath(exact, swap.scenario, spec, comp, polish.yaws, max, reference, giveBack);
        if (polPath == null) {
            return raw;
        }
        State polished = stateFromPath(spec, swap.scenario, polish.yaws, polPath, inputs, anchor);
        return polished.betterThan(raw) ? polished : raw;
    }

    public static int driveChanges(JumpPhysicsInputs sc) {
        int changes = 0;
        int prev = drive(sc, 0);
        for (int t = 1; t < sc.numTicks; t++) {
            int cur = drive(sc, t);
            if (cur != prev) changes++;
            prev = cur;
        }
        return changes;
    }

    static int drive(JumpPhysicsInputs sc, int t) {
        if (SprintTap.forward(sc, t)) return sc.sprintAt(t) ? 2 : 1;
        return SprintTap.backward(sc, t) ? -1 : 0;
    }

    public static int edges(JumpPhysicsInputs sc) {
        int edges = 0;
        TickInputs prev = TickInputs.of(sc, 0);
        for (int t = 1; t < sc.numTicks; t++) {
            TickInputs cur = TickInputs.of(sc, t);
            if (cur == null ? prev != null : !cur.equals(prev)) edges++;
            prev = cur;
        }
        return edges;
    }

    private static boolean accepts(ExactJumpModel exact, JumpSpec spec, JumpConstraintCompiler.Compiled comp,
                                   double[] yaws, boolean max, double reference, double giveBack) {
        return acceptPath(exact, spec.asScenario(), spec, comp, yaws, max, reference, giveBack) != null;
    }

    private static boolean withinGiveBack(boolean max, double reference, double obj, double giveBack) {
        if (Double.isInfinite(giveBack)) return true;
        return max ? obj >= reference - giveBack : obj <= reference + giveBack;
    }

    private static double remainingGiveBack(boolean max, double reference, double obj, double giveBack) {
        if (Double.isInfinite(giveBack)) return giveBack;
        double used = max ? reference - obj : obj - reference;
        return Math.max(0.0, giveBack - Math.max(0.0, used));
    }

    public static int[] sprintKeyTicks(JumpPhysicsInputs sc) {
        List<Integer> out = new ArrayList<>();
        for (int t = 0; t < sc.numTicks; t++) {
            boolean prev = t == 0 ? (sc.incomingSprint == null || sc.incomingSprint) : sc.sprintAt(t - 1);
            if (sc.sprintAt(t) && !prev && !sc.sprintKeyAt(t)) out.add(t);
        }
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }
}

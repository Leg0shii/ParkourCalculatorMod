package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public final class SmoothPortfolio {

    public static final double SEED_SHARE = 0.35;
    public static final double CLASSIC_SHARE = 0.6;

    private static final ShapeSmooth.Weights EASE = new ShapeSmooth.Weights(ShapeSmooth.Norm.L1, 0.0, 1.0, 1.0, 0.0);
    private static final ShapeSmooth.Weights EASE_LOOK = new ShapeSmooth.Weights(ShapeSmooth.Norm.L1, 0.2, 1.0, 1.0, 1.0);
    private static final ShapeSmooth.Weights ENERGY = new ShapeSmooth.Weights(ShapeSmooth.Norm.L2, 0.0, 1.0, 1.0, 0.0);
    private static final ShapeSmooth.Weights SPARSE_LOOK = new ShapeSmooth.Weights(ShapeSmooth.Norm.LOG, 0.2, 1.0, 1.0, 1.0);
    private static final ShapeSmooth.Weights SHORT = new ShapeSmooth.Weights(ShapeSmooth.Norm.L1, 1.0, 0.0, 0.0, 0.0);

    private static final ShapeSmooth.Weights[][] FROM_SEED = {
            {SPARSE_LOOK, EASE_LOOK},
            {EASE},
            {SHORT, EASE},
            {ENERGY, EASE},
    };

    private static final ShapeSmooth.Weights[][] FROM_CLASSIC = {
            {EASE_LOOK},
            {EASE},
    };

    private static final class PoolHolder {
        static final ExecutorService POOL = Executors.newFixedThreadPool(
                Math.max(1, Math.min(FROM_SEED.length + 1, TrendFilterSmooth.defaultThreads())),
                r -> {
                    Thread th = new Thread(r, "smoother-portfolio");
                    th.setDaemon(true);
                    return th;
                });
    }

    private SmoothPortfolio() {
    }

    public static TrendFilterSmooth.Report smoothReport(ExactJumpModel exact, JumpSpec spec, double[] seedAbsWrapped,
                                                        double giveBack, long deadlineNanos, AtomicBoolean cancel) {
        long started = System.nanoTime();
        if (seedAbsWrapped == null || seedAbsWrapped.length < 2) {
            return new TrendFilterSmooth.Report(seedAbsWrapped, TrendFilterSmooth.Stop.CONVERGED, 0L);
        }
        JumpPhysicsInputs sc = spec.asScenario();
        double[] seed = Angles.wrapAll(seedAbsWrapped.clone());
        double[] seedGf = sc.toGameFacings(seed);
        ForwardPath seedPath = exact.forward(sc, seedGf);
        if (JumpConstraintCompiler.compile(spec).maxViolation(seedGf, seedPath) > 0.0) {
            return new TrendFilterSmooth.Report(seedAbsWrapped, TrendFilterSmooth.Stop.CONVERGED, System.nanoTime() - started);
        }
        JumpSpec guarded = guard(sc, spec, spec.objective.evaluate(seedPath), giveBack);
        ShapeSmooth shape = new ShapeSmooth(exact, guarded);
        double anchor = sc.startYaw;

        double[] best = seed;
        WatchScore bestScore = WatchScore.of(anchor, seed, seedPath);
        List<double[]> starts = new ArrayList<>();
        TrendFilterSmooth.Stop stop = TrendFilterSmooth.Stop.CONVERGED;

        AtomicBoolean token = cancel != null ? cancel : new AtomicBoolean(false);
        if (!expired(deadlineNanos, token)) {
            long seedDeadline = share(deadlineNanos, SEED_SHARE);
            long classicDeadline = share(deadlineNanos, CLASSIC_SHARE);
            int par = TrendFilterSmooth.threads();
            double[][] seedOuts = new double[FROM_SEED.length][];
            TrendFilterSmooth.Report classic;
            if (par > 1) {
                List<Future<double[]>> seedFutures = new ArrayList<>(FROM_SEED.length);
                for (int i = 0; i < FROM_SEED.length; i++) {
                    final ShapeSmooth.Weights[] chain = FROM_SEED[i];
                    seedFutures.add(PoolHolder.POOL.submit(
                            () -> runChain(shape, exact, sc, anchor, seed, chain, seedDeadline, token)));
                }
                Future<TrendFilterSmooth.Report> classicFuture = PoolHolder.POOL.submit(
                        () -> TrendFilterSmooth.smoothReport(exact, spec, seed, giveBack, classicDeadline, token));
                for (int i = 0; i < FROM_SEED.length; i++) {
                    seedOuts[i] = await(seedFutures.get(i));
                }
                classic = await(classicFuture);
            } else {
                for (int i = 0; i < FROM_SEED.length; i++) {
                    if (expired(seedDeadline, token)) {
                        break;
                    }
                    long chainDeadline = share(seedDeadline, 1.0 / (FROM_SEED.length - i));
                    seedOuts[i] = runChain(shape, exact, sc, anchor, seed, FROM_SEED[i], chainDeadline, token);
                }
                classic = expired(deadlineNanos, token) ? null
                        : TrendFilterSmooth.smoothReport(exact, spec, seed, giveBack, share(deadlineNanos, CLASSIC_SHARE), token);
            }
            for (double[] out : seedOuts) {
                if (out == null) {
                    continue;
                }
                WatchScore score = score(exact, sc, anchor, out);
                if (shape.feasible(out) && score.betterThan(bestScore)) {
                    best = out;
                    bestScore = score;
                }
            }
            if (classic != null) {
                if (classic.yaws != null && shape.feasible(classic.yaws)) {
                    double[] classicYaws = Angles.wrapAll(classic.yaws.clone());
                    starts.add(classicYaws);
                    WatchScore score = score(exact, sc, anchor, classicYaws);
                    if (score.betterThan(bestScore)) {
                        best = classicYaws;
                        bestScore = score;
                    }
                }
                if (classic.stop != TrendFilterSmooth.Stop.CONVERGED) {
                    stop = classic.stop == TrendFilterSmooth.Stop.PASS_LIMIT ? classic.stop : TrendFilterSmooth.Stop.BUDGET;
                }
            }
        }
        if (!starts.isEmpty() && !expired(deadlineNanos, token)) {
            int par = TrendFilterSmooth.threads();
            for (double[] start : starts) {
                if (expired(deadlineNanos, token)) {
                    break;
                }
                double[][] outs = new double[FROM_CLASSIC.length][];
                if (par > 1 && FROM_CLASSIC.length > 1) {
                    List<Future<double[]>> futures = new ArrayList<>(FROM_CLASSIC.length);
                    for (int i = 0; i < FROM_CLASSIC.length; i++) {
                        final ShapeSmooth.Weights[] chain = FROM_CLASSIC[i];
                        futures.add(PoolHolder.POOL.submit(
                                () -> runChain(shape, exact, sc, anchor, start, chain, deadlineNanos, token)));
                    }
                    for (int i = 0; i < FROM_CLASSIC.length; i++) {
                        outs[i] = await(futures.get(i));
                    }
                } else {
                    for (int i = 0; i < FROM_CLASSIC.length; i++) {
                        if (expired(deadlineNanos, token)) {
                            break;
                        }
                        outs[i] = runChain(shape, exact, sc, anchor, start, FROM_CLASSIC[i], deadlineNanos, token);
                    }
                }
                for (double[] out : outs) {
                    if (out == null) {
                        continue;
                    }
                    WatchScore score = score(exact, sc, anchor, out);
                    if (shape.feasible(out) && score.betterThan(bestScore)) {
                        best = out;
                        bestScore = score;
                    }
                }
            }
        }
        if (cancel != null && cancel.get()) {
            stop = TrendFilterSmooth.Stop.CANCELLED;
        } else if (deadlineNanos != 0L && System.nanoTime() >= deadlineNanos) {
            stop = TrendFilterSmooth.Stop.BUDGET;
        }
        double[] result = best == seed ? seedAbsWrapped : best;
        return new TrendFilterSmooth.Report(result, stop, System.nanoTime() - started);
    }

    private static <T> T await(Future<T> future) {
        try {
            return future.get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static double[] runChain(ShapeSmooth shape, ExactJumpModel exact, JumpPhysicsInputs sc, double anchor,
                                     double[] start, ShapeSmooth.Weights[] chain, long deadlineNanos,
                                     AtomicBoolean cancel) {
        double[] cur = start;
        if (chain.length == 1) {
            return shape.run(cur, chain[0], deadlineNanos, cancel);
        }
        double[] best = null;
        WatchScore bestScore = null;
        for (ShapeSmooth.Weights w : chain) {
            cur = shape.run(cur, w, deadlineNanos, cancel);
            if (cur != null && shape.feasible(cur)) {
                WatchScore s = score(exact, sc, anchor, cur);
                if (bestScore == null || s.betterThan(bestScore)) {
                    best = cur;
                    bestScore = s;
                }
            }
        }
        return best != null ? best : cur;
    }

    private static WatchScore score(ExactJumpModel exact, JumpPhysicsInputs sc, double anchor, double[] absWrapped) {
        return WatchScore.of(anchor, absWrapped, exact.forward(sc, sc.toGameFacings(absWrapped)));
    }

    private static long share(long deadlineNanos, double fraction) {
        if (deadlineNanos == 0L) {
            return 0L;
        }
        long now = System.nanoTime();
        return now + (long) (fraction * Math.max(0L, deadlineNanos - now));
    }

    private static boolean expired(long deadlineNanos, AtomicBoolean cancel) {
        if (cancel != null && cancel.get()) {
            return true;
        }
        return deadlineNanos != 0L && System.nanoTime() >= deadlineNanos;
    }

    static JumpSpec guard(JumpPhysicsInputs sc, JumpSpec spec, double reference, double giveBack) {
        if (spec.objective.isCustomAngle() || Double.isInfinite(giveBack)) {
            return spec;
        }
        JumpConstraint.Mode mode = spec.objective.axis == JumpPhysicsInputs.Axis.X ? JumpConstraint.Mode.X
                : spec.objective.axis == JumpPhysicsInputs.Axis.Z ? JumpConstraint.Mode.Z : null;
        if (mode == null) {
            return spec;
        }
        boolean max = spec.objective.sense == Objective.Sense.MAX;
        double rhs = max ? reference - giveBack : reference + giveBack;
        JumpConstraint floor = new JumpConstraint(mode, spec.objective.tick, null, JumpConstraint.Op.PLUS,
                max ? JumpConstraint.Cmp.GE : JumpConstraint.Cmp.LE, rhs, "objGuard");
        List<JumpConstraint> cons = new ArrayList<>(spec.constraints);
        cons.add(floor);
        return new JumpSpec(sc, cons, spec.objective);
    }
}

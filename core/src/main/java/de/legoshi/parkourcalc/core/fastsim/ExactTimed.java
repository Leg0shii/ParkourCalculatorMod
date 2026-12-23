package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

final class ExactTimed {

    private static final double WIDE = Double.parseDouble(System.getProperty("pkc.timed.wide", "0.4"));
    private static final double TALL = 0.02;
    private static final double ALIKE = 1.0e-3;
    private static final double AROUND = 4.0;
    private static final int PASSES = Integer.getInteger("pkc.timed.passes", 3);
    private static final int TAIL = 20;
    private static final double SPEED = 5.0;

    final List<FastPlayer> path;
    String decides = ExactDuel.WALK;
    ProofSearch.Watch watch;
    Consumer<String> say;
    List<ExactLand.Move> moves = Collections.emptyList();

    ExactTimed(List<FastPlayer> path) {
        this.path = path;
    }

    private static boolean alike(FastPlayer a, FastPlayer b) {
        return a.onGround && b.onGround && Math.abs(a.posY - b.posY) < ALIKE && Math.abs(a.motionY - b.motionY) < ALIKE;
    }

    static List<Integer> runs(List<FastPlayer> path) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 0; t + 1 < path.size(); t++) {
            if (alike(path.get(t), path.get(t + 1)) && (t == 0 || !alike(path.get(t - 1), path.get(t)))) out.add(t + 1);
        }
        return out;
    }

    static List<FastPlayer> without(List<FastPlayer> path, int... ticks) {
        List<FastPlayer> out = new ArrayList<FastPlayer>(path);
        for (int i = ticks.length - 1; i >= 0; i--) out.remove(ticks[i]);
        return out;
    }

    static String place(List<FastPlayer> path, int t) {
        FastPlayer q = path.get(t);
        return Math.floor(q.posX) + " " + Math.round(q.posY * 100.0) + " " + Math.floor(q.posZ);
    }

    static List<FastPlayer> mix(List<FastPlayer> route, List<FastPlayer> other) {
        double least = WIDE;
        List<FastPlayer> best = null;
        for (int turn = 0; turn < 2; turn++) {
            List<FastPlayer> first = turn == 0 ? route : other;
            List<FastPlayer> then = turn == 0 ? other : route;
            for (int i = 1; i < first.size(); i++) {
                for (int j = Math.max(1, i + then.size() - route.size() + 1); j < then.size(); j++) {
                    double gap = apart(first.get(i), then.get(j));
                    if (gap >= least) continue;
                    least = gap;
                    best = new ArrayList<FastPlayer>(first.subList(0, i));
                    best.addAll(then.subList(j, then.size()));
                }
            }
        }
        return best;
    }

    private static double apart(FastPlayer a, FastPlayer b) {
        if (a.onGround != b.onGround || Math.abs(a.posY - b.posY) >= ALIKE || Math.abs(a.motionY - b.motionY) >= ALIKE) return Double.POSITIVE_INFINITY;
        return Math.hypot(a.posX - b.posX, a.posZ - b.posZ) + SPEED * Math.hypot(a.motionX - b.motionX, a.motionZ - b.motionZ);
    }

    private double[][] places() {
        double[][] out = new double[path.size()][];
        for (int t = 0; t < out.length; t++) {
            FastPlayer q = path.get(t);
            out[t] = new double[] {q.posX - WIDE, q.posX + WIDE, q.posZ - WIDE, q.posZ + WIDE};
        }
        return out;
    }

    static List<int[]> sets(List<FastPlayer> path, ToIntFunction<String> misses, int most) {
        List<Integer> runs = new ArrayList<Integer>();
        for (int at : runs(path)) if (misses.applyAsInt(place(path, at)) < most) runs.add(at);
        runs.sort(Comparator.<Integer>comparingInt(at -> misses.applyAsInt(place(path, at))).thenComparingInt(at -> -at));
        List<int[]> out = new ArrayList<int[]>();
        for (int at : runs) out.add(new int[] {at});
        for (int gap = 1; gap < runs.size(); gap++) {
            for (int i = 0; i + gap < runs.size(); i++) out.add(new int[] {Math.min(runs.get(i), runs.get(i + gap)), Math.max(runs.get(i), runs.get(i + gap))});
        }
        return out;
    }

    String ask(FastWorld[] timeline, FastWorld world, ProofSearch.Goal goal, BooleanSupplier stop, long nanos) throws Exception {
        long until = System.nanoTime() + nanos;
        BooleanSupplier over = new ExactLane.Halt(() -> stop.getAsBoolean() || System.nanoTime() > until);
        int horizon = path.size() - 1;
        ExactCase problem = new ExactCase(timeline, world, path.get(0), goal, horizon, ExactRail.frame(path, goal, AROUND));
        ExactDuel end = new ExactDuel(problem, over, nanos, decides);
        if (end.walk != null) {
            ExactLearn.Order along = ExactLandNear.along(Collections.singletonList(path), horizon);
            end.walk.orders = lap -> along;
            end.walk.say = say;
            end.walk.hard = stop;
            end.walk.before = walk -> {
                walk.tail = TAIL;
                walk.loose = TAIL;
            };
        }
        ExactRun run = new ExactRun(problem);
        run.threads = 1;
        run.stopped = over;
        run.watch = watch;
        run.say = say;
        run.decide = end;
        run.cuts = places();
        run.ahead.add(new ExactLandNear(Collections.singletonList(path), horizon, 0, WIDE, TALL));
        List<ExactRun.Pass> passes = new ArrayList<ExactRun.Pass>();
        for (ExactRun.Pass pass : run.passes) if (!pass.paired && pass.sets == 1 && passes.size() < PASSES) passes.add(pass);
        run.passes = passes;
        ExactReport report = run.run(Math.max(1L, until - System.nanoTime()));
        moves = end.found();
        if (!moves.isEmpty()) return "found";
        return report.refused >= horizon ? "no" : System.nanoTime() > until || stop.getAsBoolean() ? "cut" : "open";
    }
}

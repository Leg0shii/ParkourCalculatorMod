package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class ExactLandDecide implements ExactRun.Decide {

    private static final double HOPELESS = -1.0e-3;
    private static final double HELD = 1.0e-5;
    private static final double LEAST = -1.0e-4;

    final List<ExactLand.Move> found = new ArrayList<ExactLand.Move>();
    Consumer<String> say;
    Consumer<ExactLearn> before;
    long failed;
    private static final boolean ALIKE = Boolean.getBoolean("pkc.learn.alike");
    long anew;
    BooleanSupplier hard;
    int front;
    AtomicBoolean tight = new AtomicBoolean();
    private static final int FRONT_SOLVES = Integer.getInteger("pkc.land.front", 1000);
    static final long GRACE = Long.getLong("pkc.land.graceMs", 1500L) * 1000000L;
    int threads = Integer.getInteger("pkc.learn.threads", 1);
    IntFunction<ExactLearn.Order> orders = worker -> worker == 0 || ALIKE ? null : shuffled(worker);

    private static final int LAPS = 3;
    private static final int STEADY = Integer.getInteger("pkc.rail.steadyFrom", 2);
    private static final boolean HANDED = !"false".equals(System.getProperty("pkc.learn.handed"));
    private final ExactCase problem;
    ExactLearn last;
    ExactLearn below;
    private final BooleanSupplier stop;
    private final long most;

    ExactLandDecide(ExactCase problem, BooleanSupplier stop, long nanos) {
        this.problem = problem;
        this.stop = stop;
        most = nanos;
    }

    @Override
    public int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        final long end = System.nanoTime() + Math.min(nanos, most);
        final AtomicInteger verdict = new AtomicInteger(ExactLearn.OVER);
        final BooleanSupplier over = () -> stop.getAsBoolean() || System.nanoTime() > end || verdict.get() != ExactLearn.OVER || tight.get();
        final BooleanSupplier late = hard == null ? over : () -> hard.getAsBoolean() || System.nanoTime() > end + GRACE || verdict.get() != ExactLearn.OVER;
        final ExactLearn learn = new ExactLearn(problem, trail, open);
        if (HANDED) learn.older = last;
        learn.below = below;
        if (before != null) before.accept(learn);
        List<ExactLearn> walks = new ArrayList<ExactLearn>();
        walks.add(learn);
        for (int i = 1; i < threads; i++) walks.add(new ExactLearn(learn));
        for (int i = learn.order == null ? 0 : 1; i < walks.size(); i++) walks.get(i).order = orders.apply(i);
        List<Thread> others = new ArrayList<Thread>();
        final Tally tally = new Tally(problem.horizon);
        for (int i = 0; i < threads; i++) {
            final int worker = i;
            final long again = worker == 0 && threads >= STEADY ? 0L : anew;
            final ExactLearn first = walks.set(i, null);
            Runnable job = () -> {
                ExactLearn walk = first;
                for (int lap = 0; ; lap++) {
                    final ExactLearn now = walk;
                    now.stop = over;
                    now.lander = way -> ExactStart.top == null && lands(now, way, late);
                    long left = end - System.nanoTime();
                    int answer = now.run(again > 0L ? Math.min(left, again << Math.min(20, lap / LAPS)) : left);
                    if (answer == ExactLearn.FREE || answer == ExactLearn.DEAD) verdict.compareAndSet(ExactLearn.OVER, answer);
                    tally.add(now);
                    if (again <= 0L || over.getAsBoolean() || System.nanoTime() < now.deadline) return;
                    walk = new ExactLearn(learn);
                    walk.order = orders.apply(worker + (lap + 1) * threads);
                }
            };
            if (threads == 1) job.run();
            else others.add(new Thread(job, "route learn " + others.size()));
        }
        final Throwable[] broken = {null};
        for (Thread t : others) {
            t.setDaemon(true);
            t.setUncaughtExceptionHandler((thread, error) -> broken[0] = error);
            t.start();
        }
        for (Thread t : others) t.join();
        if (broken[0] != null) throw new IllegalStateException(broken[0]);
        int answer = verdict.get();
        boolean sure = tally.sure && !learn.unsure;
        boolean sound = tally.sound && learn.sound();
        failed += tally.failed;
        if (sound) last = learn;
        StringBuilder line = new StringBuilder("HUNT visits and least miss per tick");
        long[] visits = new long[problem.horizon + 1];
        for (ExactLearn.Spot spot : learn.spots.values()) if (spot != null) visits[spot.tick] += spot.visits;
        for (int t = 0; t <= problem.horizon; t++) {
            double miss = tally.misses[t];
            long shots = tally.shots[t];
            if (visits[t] > 0 || shots > 0) line.append(String.format(Locale.ROOT, " %d:%d%s", t, visits[t], shots > 0 ? "/" + shots + "/" + String.format(Locale.ROOT, "%.4f", miss) : ""));
        }
        tell(line.toString());
        line = new StringBuilder("HUNT choices blamed, tick kind times");
        final long[] blames = tally.blames;
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < blames.length; i++) if (blames[i] > 0) order.add(i);
        order.sort((a, b) -> Long.compare(blames[b], blames[a]));
        for (int i : order.subList(0, Math.min(30, order.size()))) line.append(' ').append(i / 7).append(ExactLearn.KINDS[i % 7]).append(blames[i]);
        tell(line.toString());
        for (String busy : learn.busiest(Integer.getInteger("pkc.learn.busiest", 0))) tell(busy);
        long back = tally.back;
        tell("HUNT learn " + (answer == ExactLearn.FREE ? "way" : answer == ExactLearn.DEAD ? "refused" : "time out") + " ways not landed " + failed + (back > 0 ? " turned back " + back : "") + (sure ? "" : " unsure"));
        if (!found.isEmpty()) return FOUND;
        return sure && sound && failed == 0 && learn.refused(answer) && ExactLandSet.KNIFE == 0.0 && !stop.getAsBoolean() ? REFUSED : UNKNOWN;
    }

    private final class Tally {

        private final double[] misses;
        private final long[] shots;
        private final long[] blames;
        private long failed;
        private long back;
        private boolean sure = true;
        private boolean sound = true;

        private Tally(int horizon) {
            misses = new double[horizon + 1];
            Arrays.fill(misses, Double.POSITIVE_INFINITY);
            shots = new long[horizon + 1];
            blames = new long[7 * horizon + 7];
        }

        private synchronized void add(ExactLearn walk) {
            failed += walk.failed;
            back += walk.turnedBack;
            sure &= !walk.unsure;
            sound &= walk.sound();
            for (int t = 0; t < misses.length; t++) {
                misses[t] = Math.min(misses[t], walk.misses[t]);
                shots[t] += walk.shots[t];
            }
            for (int i = 0; i < blames.length; i++) blames[i] += walk.blames[i];
            tell(walk.state());
        }
    }

    private boolean lands(ExactLearn learn, ExactLandWay way, BooleanSupplier over) {
        hold(learn, way);
        List<ExactLand.Move> moves = land(way, over);
        if (moves == null) {
            if (say != null && SHOW) show(learn, way);
            return false;
        }
        synchronized (found) {
            if (found.isEmpty()) found.addAll(moves);
        }
        return true;
    }

    static ExactLearn.Order shuffled(final long seed) {
        return (from, edge) -> {
            long mix = (System.identityHashCode(edge) + seed) * 0x9E3779B97F4A7C15L;
            return (mix >>> 11) / (double) (1L << 53);
        };
    }

    private static void hold(ExactLearn learn, ExactLandWay way) {
        for (int t = 0; t < way.ticks(); t++) {
            ExactLandStep step = way.steps.get(t);
            if (!step.crept || step.unknown) continue;
            for (int axis = 0; axis < 2; axis++) {
                if (!step.free(axis) || !learn.solver.crept[2 * t + axis]) continue;
                double wanted = learn.solver.value[ExactChainSolver.MOVE][2 * t + axis];
                double move = learn.solver.value[ExactChainSolver.CREEP][2 * t + axis];
                if (Math.abs(wanted - move) > HELD) way.hold(t, axis, move, wanted);
            }
        }
    }

    private List<ExactLand.Move> land(ExactLandWay way, BooleanSupplier over) {
        ProofRules rules = problem.rules();
        rules.horizon = problem.horizon;
        rules.liquids = problem.liquids;
        ExactLand land = new ExactLand(rules, problem.start, problem.goal, way);
        land.stop = front <= 0 ? over : () -> over.getAsBoolean() || land.reached < front && land.solves > FRONT_SOLVES;
        long since = System.nanoTime();
        double room = land.settled(problem.start, 0);
        long settled = System.nanoTime();
        int solves = land.solves;
        boolean hopeless = room < HOPELESS || over.getAsBoolean();
        List<ExactLand.Move> out = hopeless || !QUICK ? null : land.quick(LEAST);
        int quick = land.reached;
        if (say != null) tell(String.format(Locale.ROOT, "LANDING room %.6f settled %d solves %.3f s, quick %s back %d times reached %d, %d solves %.3f s%s", room, solves, (settled - since) / 1.0e9, out != null, land.backs, quick, land.solves - solves, (System.nanoTime() - settled) / 1.0e9, land.stuck));
        solves = land.solves;
        settled = System.nanoTime();
        if (out == null && !hopeless) {
            ExactLand.Choice held = land.held();
            out = land.land(LEAST);
            if (out == null && REAL && room > LEAST) {
                String stuck = land.stuck;
                land.again(held);
                out = land.real(LEAST);
                if (say != null) tell(String.format(Locale.ROOT, "LANDING real strengths %s at %d ticks, room %.6f reached %d", out != null, land.rims, land.held().room, land.reached));
                if (out == null && land.stuck.isEmpty()) land.stuck = stuck;
            }
            if (say != null) tell(String.format(Locale.ROOT, "LANDING wide %s reached %d, %d solves %.3f s", out != null, land.reached, land.solves - solves, (System.nanoTime() - settled) / 1.0e9));
        }
        way.reached = Math.max(quick, land.reached);
        if (out == null && !hopeless && way.reached < front && !over.getAsBoolean()) tight.set(true);
        if (say != null) tell(String.format(Locale.ROOT, "HUNT way of %d ticks room %.7f choices %d landed %s reached %d last room %.7f", way.ticks(), room, land.choices, out != null, land.reached, land.bestRoom) + (out == null ? loose(way) + land.stuck + land.why() : ""));
        return out;
    }

    private static final boolean QUICK = !"false".equals(System.getProperty("pkc.land.quick"));
    private static final boolean REAL = !"false".equals(System.getProperty("pkc.land.real"));
    private static final boolean SHOW = Boolean.getBoolean("pkc.land.show");

    private void show(ExactLearn learn, ExactLandWay way) {
        for (int t = 0; t < way.ticks(); t++) {
            ExactLandStep s = way.steps.get(t);
            ProofNode n = way.nodes.get(t);
            tell(String.format(Locale.ROOT, "WALK %d y %.4f vy %.4f %s x %.5f z %.5f v %.5f %.5f push %.5f %.5f of %.5f keep %.4f %.4f stop %.3f %.3f clamp %.3f slides %d %d rests %d %d crept %s place %s", t, n.y, n.vy, n.ground ? "g" : "a", learn.place(t, 0), learn.place(t, 1),
                    learn.solver.value[ExactChainSolver.SPEED][2 * t], learn.solver.value[ExactChainSolver.SPEED][2 * t + 1], learn.solver.thrust[2 * t], learn.solver.thrust[2 * t + 1], s.push, s.keep[0], s.keep[1], s.stop[0], s.stop[1], s.clamp, way.slides[0][t], way.slides[1][t], way.rests[0][t], way.rests[1][t], s.crept, java.util.Arrays.toString(s.place)));
        }
    }

    private static String loose(ExactLandWay way) {
        StringBuilder out = new StringBuilder(" loose");
        for (int t = 0; t < way.ticks(); t++) if (way.steps.get(t).unknown) out.append(' ').append(t);
        return out.toString();
    }

    private void tell(String line) {
        if (say != null) say.accept(line);
    }
}

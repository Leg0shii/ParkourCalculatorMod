package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class ExactLane implements Runnable {

    public static final boolean ON = Boolean.getBoolean("pkc.route.exact");

    public static final class Config {
        public int threads = 1;
        public long nanos = Long.getLong("pkc.route.exactMs", 60_000L) * 1_000_000L;
        public long firstNanos = Long.getLong("pkc.route.exactFirstMs", 1_500L) * 1_000_000L;
        public long bytes = Math.min(600_000_000L, Runtime.getRuntime().maxMemory() / 5);
        public int stride = Integer.getInteger("pkc.route.exactStride", 3);
        public BooleanSupplier stopped = () -> false;
        public BooleanSupplier searching = () -> false;
        public BooleanSupplier memoryFull = () -> false;
        public Runnable changed = () -> { };
    }

    private static final long POLL_MILLIS = 20L;
    private static final long BOX_BYTES = 400L;
    private static final long SET_BYTES = 8L * ProofSet.ANGLES * ProofSet.WIDTH + BOX_BYTES;
    private static final double BESIDE = 0.3 + 1.0e-6;
    private static final double SAME_HEIGHT = ExactCase.GOAL_TOLERANCE;
    private static final int NONE = Integer.MAX_VALUE;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer start;
    private final AABB goal;
    private final Supplier<List<InputRow>> route;
    private final Config config;
    private final long began = System.nanoTime();
    private final StringBuffer log = new StringBuffer();
    private volatile ExactVerdict verdict = new ExactVerdict(ExactVerdict.State.ASKING, 0, 0, "", 0.0);
    private volatile boolean cancelled;
    private volatile boolean full;
    private int refused;
    private int ceiling = NONE;
    private int glanced = NONE;
    private int hopeless;
    private double height;

    public ExactLane(FastWorld world, FastWorld[] timeline, FastPlayer start, AABB goal, Supplier<List<InputRow>> route, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.start = start.copy();
        this.goal = goal;
        this.route = route;
        this.config = config;
    }

    public ExactVerdict verdict() {
        return verdict;
    }

    public void cancel() {
        cancelled = true;
    }

    public String note() {
        return verdict + (log.length() == 0 ? "" : " [" + log.toString().trim() + "]");
    }

    @Override
    public void run() {
        ExactVerdict.State end = ExactVerdict.State.SPENT;
        String why = "";
        try {
            why = notCovered();
            end = why.isEmpty() ? ask() : ExactVerdict.State.NOT_COVERED;
        } catch (CancellationException e) {
            why = "stopped";
        } catch (InterruptedException e) {
            why = "stopped";
            Thread.currentThread().interrupt();
        } catch (OutOfMemoryError e) {
            why = "out of memory";
        } catch (Throwable e) {
            end = ExactVerdict.State.NOT_COVERED;
            why = e instanceof IllegalStateException ? e.getMessage() : String.valueOf(e.getCause() == null ? e : e.getCause());
        }
        say(end, end == ExactVerdict.State.SPENT && why.isEmpty() ? "time is over" : why);
    }

    private ExactVerdict.State ask() throws Exception {
        while (true) {
            check();
            int best = ticks();
            if (best > 0 && refused >= best - 1) {
                boolean there = arrives(route.get());
                if (there && refused >= best) throw new IllegalStateException("a route of " + best + " ticks where " + refused + " were refused");
                if (there) return ExactVerdict.State.SETTLED;
                if (!config.searching.getAsBoolean()) throw new IllegalStateException("the route ends at another height");
            }
            int horizon = best <= 0 ? 0 : next(best);
            if (horizon <= 0) {
                if (best > 0 && verdict.state != ExactVerdict.State.OPEN) say(ExactVerdict.State.OPEN, "");
                if (best > 0 && !config.searching.getAsBoolean()) return ExactVerdict.State.OPEN;
                Thread.sleep(POLL_MILLIS);
                continue;
            }
            long left = config.nanos - (System.nanoTime() - began);
            if (left <= 0L) return ExactVerdict.State.SPENT;
            boolean glance = horizon == best - 1 && glanced > horizon;
            if (glance) glanced = horizon;
            put(horizon, glance ? Math.min(left, config.firstNanos) : left, glance);
        }
    }

    int next(int best) {
        int top = Math.min(best, ceiling) - 1;
        if (top <= refused) return 0;
        if (top == best - 1 && glanced > top) return top;
        int from = Math.min(top, Math.max(refused + 1, hopeless));
        return top - config.stride * ((top - from) / config.stride);
    }

    private void put(int horizon, long nanos, boolean glance) throws Exception {
        long since = System.nanoTime();
        ExactCase problem = new ExactCase(timeline, world, start, new ProofSearch.Goal(goal.min.x, goal.max.x, goal.min.z, goal.max.z, height, ExactCase.GOAL_TOLERANCE), horizon, true);
        if (!covers(problem.region)) {
            ceiling = horizon;
            note("%d: leaves the known blocks", horizon);
            return;
        }
        hopeless = Math.max(hopeless, Math.min(horizon, problem.least()) - 1);
        full = false;
        ExactRun run = new ExactRun(problem);
        run.threads = config.threads;
        run.stopped = new Halt(() -> over() || full || overtaken(horizon));
        run.watch = new Load();
        long left = nanos - (System.nanoTime() - since);
        ExactReport report = run.run(Math.max(1L, left));
        double seconds = (System.nanoTime() - since) / 1.0e9;
        if (report.refused >= horizon) {
            refused = Math.max(refused, horizon);
            note("%d no %.2fs %d", horizon, seconds, report.nodes);
            say(ExactVerdict.State.ASKING, "");
            return;
        }
        if (report.open != null && report.certain()) refused = Math.max(refused, report.open.ticks() - 1);
        String state = full ? "too big" : report.stopped ? "cut" : report.open == null ? "not covered" : "open";
        note("%d %s%s %.2fs %d", horizon, state, report.open == null ? "" : " at " + report.open.ticks(), seconds, report.nodes);
        say(ExactVerdict.State.ASKING, "");
        if (full || !report.stopped) ceiling = Math.min(ceiling, horizon);
    }

    private boolean overtaken(int horizon) {
        int best = ticks();
        return best > 0 && best <= horizon;
    }

    private int ticks() {
        List<InputRow> rows = route.get();
        return rows == null ? 0 : rows.size();
    }

    boolean arrives(List<InputRow> rows) {
        Movement189 model = new Movement189(world);
        FastSimulator sim = new FastSimulator(model);
        sim.restoreCheckpoint(new FastSimulator.State(start));
        for (int i = 0; i < rows.size(); i++) {
            if (timeline != null) model.world(timeline[Math.min(i, timeline.length - 1)]);
            sim.applyInput(rows.get(i));
            sim.tick();
        }
        FastPlayer p = sim.player();
        return p.onGround && Math.abs(p.posY - height) <= SAME_HEIGHT && p.posX >= goal.min.x && p.posX <= goal.max.x && p.posZ >= goal.min.z && p.posZ <= goal.max.z;
    }

    private boolean over() {
        return cancelled || config.stopped.getAsBoolean();
    }

    private void check() {
        if (over()) throw new CancellationException();
    }

    static final class Halt implements BooleanSupplier {

        private final BooleanSupplier reason;
        private volatile boolean halted;

        Halt(BooleanSupplier reason) {
            this.reason = reason;
        }

        @Override
        public boolean getAsBoolean() {
            if (!halted && reason.getAsBoolean()) halted = true;
            return halted;
        }
    }

    private final class Load implements ProofSearch.Watch {

        private long bytes;

        @Override
        public void layer(int tick, Collection<ProofSearch.Entry> entries) {
            if (tick == 0) bytes = 0L;
            for (ProofSearch.Entry e : entries) bytes += e.node.set instanceof ProofBox ? BOX_BYTES : SET_BYTES;
            if (bytes > config.bytes || config.memoryFull.getAsBoolean()) full = true;
        }
    }

    private String notCovered() {
        if (world.rules() != MovementRules.V1_8_9) return "only the 1.8.9 rules";
        if (start.speed != 0 || start.slowness != 0 || start.jumpBoost != 0) return "movement effects";
        for (double side : new double[] {goal.min.x, goal.max.x, goal.min.z, goal.max.z}) {
            if (Double.isInfinite(side) || Double.isNaN(side)) return "the goal has no end on one side";
        }
        TreeSet<Double> tops = new TreeSet<Double>();
        for (FastWorld w : worlds()) tops(w, tops);
        if (tops.isEmpty()) return "nothing to stand on in the goal";
        if (tops.last() - tops.first() > SAME_HEIGHT) return "the goal holds several heights";
        height = tops.first();
        return "";
    }

    private List<FastWorld> worlds() {
        List<FastWorld> all = new ArrayList<FastWorld>();
        for (FastWorld w : timeline == null ? new FastWorld[] {world} : timeline) if (!all.contains(w)) all.add(w);
        return all;
    }

    private void tops(FastWorld w, TreeSet<Double> tops) {
        double low = Math.max(goal.min.y - SAME_HEIGHT, w.minY());
        double high = Math.min(goal.max.y + SAME_HEIGHT, w.maxY() + 1.0);
        for (int x = floor(goal.min.x - BESIDE); x <= floor(goal.max.x + BESIDE); x++) {
            for (int z = floor(goal.min.z - BESIDE); z <= floor(goal.max.z + BESIDE); z++) {
                for (int y = floor(low) - 1; y <= floor(high); y++) {
                    BlockKind kind = w.at(x, y, z);
                    for (int i = 0; i < kind.boxCount; i++) {
                        double top = y + kind.boxes[i * 6 + 4];
                        if (top >= low && top <= high) tops.add(top);
                    }
                }
            }
        }
    }

    private boolean covers(double[] region) {
        for (FastWorld w : worlds()) {
            if (!(region[0] - 1.0 >= w.minX() && region[1] - 1.0 >= w.minY() && region[2] - 1.0 >= w.minZ()
                    && region[3] + 1.0 <= w.maxX() && region[4] + 1.0 <= w.maxY() && region[5] + 1.0 <= w.maxZ())) return false;
        }
        return true;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private void note(String format, Object... values) {
        log.append(' ').append(String.format(Locale.ROOT, format, values)).append(',');
    }

    private void say(ExactVerdict.State state, String why) {
        verdict = new ExactVerdict(state, ticks(), refused, why, (System.nanoTime() - began) / 1.0e9);
        config.changed.run();
    }
}

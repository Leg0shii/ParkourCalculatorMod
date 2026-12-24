package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

public final class RowsPlan {

    public static final class Config {
        public int threads = 1;
        public long maxWork = 60_000_000L;
        public BooleanSupplier cancelled = () -> false;
        public IntSupplier shortest = () -> 0;
        public Consumer<List<InputRow>> onRoute = rows -> { };
        public BiFunction<String, Runnable, Thread> thread = (name, work) -> new Thread(work, name);
        boolean ownOrders = true;
    }

    private static final int MOST_TICKS = 110;
    private static final int OUT_OF_REACH = Integer.getInteger("pkc.route.improvePlanReach", 8);
    private static final boolean CHAINS = !"false".equals(System.getProperty("pkc.route.improveChain"));
    private static final int CHAIN_TICKS = Integer.getInteger("pkc.route.improveChainTicks", 45);

    private static final boolean BESIDE = !"false".equals(System.getProperty("pkc.route.improveBeside"));
    private static final double DRY_EACH = 0.05;
    private static final double MOST_DRY = 6.0;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer start;
    private final RouteGoal goal;
    private final WaveRoute build;
    private final Config config;
    private volatile PlanSearch search;
    private String note = "";
    private volatile boolean shortest;
    private volatile boolean covered;
    private volatile int own = Integer.MAX_VALUE;
    private volatile int byPlan = Integer.MAX_VALUE;
    private boolean planned;
    private volatile boolean chained;

    public RowsPlan(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, WaveRoute build, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.start = start;
        this.goal = goal;
        this.build = build;
        this.config = config;
    }

    public void run(List<InputRow> old) {
        int[] keys = new int[old.size()];
        float[] yaws = new float[old.size()];
        build.played(old, keys, yaws);
        RouteChain.Result shorter = null;
        String chain = "";
        if (CHAINS && old.size() >= CHAIN_TICKS) {
            shorter = BESIDE && old.size() <= MOST_TICKS && config.threads > 1 ? beside(keys, yaws) : chained(keys, yaws, config.threads, config.cancelled);
            chained = shorter.found() && tooLong(shorter.keys.length);
            chain = shorter.found() ? "chain " + old.size() + " to " + shorter.keys.length + ", " : "chain can not read the rows, ";
            if (shortest || planned || config.cancelled.getAsBoolean()) {
                note = chain + (shortest || planned ? note : "stopped");
                return;
            }
            if (chained) {
                note = chain + "too long for the plan search";
                return;
            }
        }
        if (shorter != null && shorter.found() && shorter.keys.length < keys.length) {
            planned(shorter.keys, shorter.yaws, config.threads, config.cancelled);
        } else {
            planned(keys, yaws, config.threads, config.cancelled);
        }
        note = chain + note;
    }

    private RouteChain.Result beside(int[] keys, float[] yaws) {
        final int part = Math.max(1, Math.min(RouteChainLean.FEW, config.threads / 2));
        final AtomicReference<RouteChain.Result> shorter = new AtomicReference<RouteChain.Result>();
        final AtomicReference<RuntimeException> failed = new AtomicReference<RuntimeException>();
        final AtomicBoolean over = new AtomicBoolean();
        Thread lane = config.thread.apply("pkc-route-improve-chain", () -> {
            try {
                shorter.set(chained(keys, yaws, part, () -> over.get() || shortest || config.cancelled.getAsBoolean()));
            } catch (RuntimeException e) {
                failed.set(e);
            }
        });
        lane.start();
        boolean ended = false;
        boolean interrupted = false;
        try {
            planned(keys, yaws, config.threads - part, () -> config.cancelled.getAsBoolean() || ahead(shorter.get(), keys.length));
            ended = true;
        } finally {
            over.set(!ended);
            while (lane.isAlive()) {
                try {
                    lane.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (failed.get() != null) {
            throw failed.get();
        }
        planned = !ahead(shorter.get(), keys.length);
        return shorter.get();
    }

    private boolean ahead(RouteChain.Result chain, int size) {
        return chain != null && chain.found() && chain.keys.length < Math.min(size, byPlan);
    }

    private int least(int size) {
        int now = config.shortest.getAsInt();
        return Math.min(now > 0 ? now : size, Math.min(own, size));
    }

    private void planned(int[] keys, float[] yaws, int threads, BooleanSupplier stopped) {
        final int size = keys.length;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = threads;
        c.maxWork = config.maxWork;
        c.maxTicks = Math.min(size - 1, MOST_TICKS);
        c.extraTicks = Math.max(c.extraTicks, c.maxTicks);
        c.proves = true;
        c.ownOrders = config.ownOrders;
        c.siftsGuided = false;
        c.given.add(new PlanSearch.Given(keys, yaws));
        final int[] least = {size};
        c.cancelled = () -> {
            int now = least(size);
            if (now < least[0]) {
                least[0] = now;
                search.shorterThan(now);
            }
            return stopped.getAsBoolean();
        };
        final StringBuffer gains = new StringBuffer();
        final long began = System.nanoTime();
        c.onRoute = (k, y) -> {
            List<InputRow> rows = build.rows(k, y);
            gains.append(String.format(Locale.ROOT, " %d%s at %.2fs", k.length, rows == null ? " replay failed" : "", (System.nanoTime() - began) / 1e9));
            if (rows != null) {
                offer(rows, true);
            }
        };
        search = new PlanSearch(world, timeline, start, goal, c);
        PlanSearch.Result result = search.run();
        covered = result.covered;
        shortest = result.covered && result.bound.shortest(least(size));
        note = String.format(Locale.ROOT, "%s, first possible %d,%s %.1fM work, %.1fs%s", result.note, result.firstPossibleTick, gains,
                result.work / 1e6, (System.nanoTime() - began) / 1e9, shortest ? ", proven" : "");
    }

    private void offer(List<InputRow> rows, boolean plan) {
        synchronized (this) {
            byPlan = plan ? Math.min(byPlan, rows.size()) : byPlan;
            if (rows.size() >= own) {
                return;
            }
            own = rows.size();
        }
        config.onRoute.accept(rows);
    }

    private RouteChain.Result chained(int[] keys, float[] yaws, int threads, BooleanSupplier stopped) {
        RouteChain.Config c = new RouteChain.Config();
        c.threads = threads;
        c.onlyGiven = true;
        c.dry = Math.min(MOST_DRY, DRY_EACH * keys.length);
        final RouteChain[] chain = new RouteChain[1];
        c.cancelled = () -> {
            int now = least(Integer.MAX_VALUE);
            if (now < Integer.MAX_VALUE) {
                chain[0].shorterThan(now);
            }
            return stopped.getAsBoolean();
        };
        c.onRoute = (k, y) -> {
            List<InputRow> rows = k.length < keys.length ? build.rows(k, y) : null;
            if (rows != null) {
                offer(rows, false);
            }
        };
        chain[0] = new RouteChain(world, timeline, start, goal, c);
        chain[0].shorten(keys, yaws);
        return chain[0].run();
    }

    public boolean shortest() {
        return shortest;
    }

    public boolean covered() {
        return covered;
    }

    public static boolean tooLong(int ticks) {
        return CHAINS && OUT_OF_REACH > 0 && ticks > MOST_TICKS + OUT_OF_REACH;
    }

    public boolean chained() {
        return chained;
    }

    public String note() {
        return note;
    }
}

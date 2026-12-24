package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;
import java.util.Locale;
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
        boolean ownOrders = true;
    }

    private static final int MOST_TICKS = 110;
    private static final boolean CHAINS = !"false".equals(System.getProperty("pkc.route.improveChain"));
    private static final int CHAIN_TICKS = Integer.getInteger("pkc.route.improveChainTicks", 45);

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
    private boolean shortest;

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
        String chain = "";
        if (CHAINS && old.size() >= CHAIN_TICKS) {
            RouteChain.Result shorter = chained(keys, yaws);
            chain = shorter.found() ? "chain " + old.size() + " to " + shorter.keys.length + ", " : "chain can not read the rows, ";
            if (config.cancelled.getAsBoolean()) {
                note = chain + "stopped";
                return;
            }
            if (shorter.found() && shorter.keys.length < keys.length) {
                keys = shorter.keys;
                yaws = shorter.yaws;
            }
        }
        final int size = keys.length;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = config.threads;
        c.maxWork = config.maxWork;
        c.maxTicks = Math.min(size - 1, MOST_TICKS);
        c.extraTicks = Math.max(c.extraTicks, c.maxTicks);
        c.proves = true;
        c.ownOrders = config.ownOrders;
        c.siftsGuided = false;
        c.given.add(new PlanSearch.Given(keys, yaws));
        final int[] least = {size};
        c.cancelled = () -> {
            int now = config.shortest.getAsInt();
            if (now > 0 && now < least[0]) {
                least[0] = now;
                search.shorterThan(now);
            }
            return config.cancelled.getAsBoolean();
        };
        final StringBuffer gains = new StringBuffer();
        final long began = System.nanoTime();
        c.onRoute = (k, y) -> {
            List<InputRow> rows = build.rows(k, y);
            gains.append(String.format(Locale.ROOT, " %d%s at %.2fs", k.length, rows == null ? " replay failed" : "", (System.nanoTime() - began) / 1e9));
            if (rows != null) {
                config.onRoute.accept(rows);
            }
        };
        search = new PlanSearch(world, timeline, start, goal, c);
        PlanSearch.Result result = search.run();
        int now = config.shortest.getAsInt();
        shortest = result.covered && result.bound.shortest(now > 0 ? now : size);
        note = String.format(Locale.ROOT, "%s%s, first possible %d,%s %.1fM work, %.1fs%s", chain, result.note, result.firstPossibleTick, gains,
                result.work / 1e6, (System.nanoTime() - began) / 1e9, shortest ? ", proven" : "");
    }

    private RouteChain.Result chained(int[] keys, float[] yaws) {
        RouteChain.Config c = new RouteChain.Config();
        c.threads = config.threads;
        c.onlyGiven = true;
        c.dry = Math.min(MOST_DRY, DRY_EACH * keys.length);
        final RouteChain[] chain = new RouteChain[1];
        c.cancelled = () -> {
            int now = config.shortest.getAsInt();
            if (now > 0) {
                chain[0].shorterThan(now);
            }
            return config.cancelled.getAsBoolean();
        };
        c.onRoute = (k, y) -> {
            List<InputRow> rows = k.length < keys.length ? build.rows(k, y) : null;
            if (rows != null) {
                config.onRoute.accept(rows);
            }
        };
        chain[0] = new RouteChain(world, timeline, start, goal, c);
        chain[0].shorten(keys, yaws);
        return chain[0].run();
    }

    public boolean shortest() {
        return shortest;
    }

    public String note() {
        return note;
    }
}

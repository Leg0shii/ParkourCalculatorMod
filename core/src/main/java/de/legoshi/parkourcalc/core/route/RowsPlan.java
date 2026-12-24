package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import de.legoshi.parkourcalc.core.route.smooth.WaveRoute;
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
    }

    private static final int MOST_TICKS = 110;
    private static final int OUT_OF_REACH = 8;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer start;
    private final RouteGoal goal;
    private final WaveRoute build;
    private final Config config;
    private volatile PlanSearch search;
    private String note = "";
    private volatile int own = Integer.MAX_VALUE;

    public RowsPlan(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, WaveRoute build, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.start = start;
        this.goal = goal;
        this.build = build;
        this.config = config;
    }

    public void run(List<InputRow> old) {
        if (tooLong(old.size())) {
            note = "too long for the plan search";
            return;
        }
        int[] keys = new int[old.size()];
        float[] yaws = new float[old.size()];
        build.played(old, keys, yaws);
        planned(keys, yaws);
    }

    private int least(int size) {
        int now = config.shortest.getAsInt();
        return Math.min(now > 0 ? now : size, Math.min(own, size));
    }

    private void planned(int[] keys, float[] yaws) {
        final int size = keys.length;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = config.threads;
        c.maxWork = config.maxWork;
        c.maxTicks = Math.min(size - 1, MOST_TICKS);
        c.extraTicks = Math.max(c.extraTicks, c.maxTicks);
        c.rareMoves = true;
        c.ownOrders = true;
        c.siftsGuided = false;
        c.given.add(new PlanSearch.Given(keys, yaws));
        final int[] least = {size};
        c.cancelled = () -> {
            int now = least(size);
            if (now < least[0]) {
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
                offer(rows);
            }
        };
        search = new PlanSearch(world, timeline, start, goal, c);
        PlanSearch.Result result = search.run();
        note = String.format(Locale.ROOT, "%s, first possible %d,%s %.1fM work, %.1fs", result.note, result.firstPossibleTick, gains,
                result.work / 1e6, (System.nanoTime() - began) / 1e9);
    }

    private void offer(List<InputRow> rows) {
        synchronized (this) {
            if (rows.size() >= own) {
                return;
            }
            own = rows.size();
        }
        config.onRoute.accept(rows);
    }

    public static boolean tooLong(int ticks) {
        return ticks > MOST_TICKS + OUT_OF_REACH;
    }

    public String note() {
        return note;
    }
}

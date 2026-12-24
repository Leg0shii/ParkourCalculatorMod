package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Locale;
import java.util.function.BooleanSupplier;

public final class RouteSolo {

    public static final boolean ON = Boolean.parseBoolean(System.getProperty("pkc.route.solo", "false"));
    private static final long ALONE_NANOS = Long.getLong("pkc.route.soloAloneMs", 3000L) * 1_000_000L;
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.soloQuiet", "1.2"));
    private static final long QUIET_NANOS = Long.getLong("pkc.route.soloQuietMs", 300L) * 1_000_000L;
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    public interface Landing {
        boolean lands(int[] keys, float[] yaws);
    }

    public static final class Outcome {
        public final boolean found;
        public final int ticks;
        public final long nanos;
        public final String note;

        Outcome(boolean found, int ticks, long nanos, String note) {
            this.found = found;
            this.ticks = ticks;
            this.nanos = nanos;
            this.note = note;
        }
    }

    private final PlanSearch search;
    private final BooleanSupplier stopped;
    private final Landing landing;
    private final StringBuilder gains = new StringBuilder();
    private long began;
    private long gainedAt = -1L;
    private int ticks;
    private boolean over;

    public RouteSolo(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, Landing landing, BooleanSupplier stopped) {
        this.landing = landing;
        this.stopped = stopped;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.cancelled = this::over;
        c.onRoute = this::gain;
        search = new PlanSearch(world, timeline, start, goal, c);
    }

    public PlanSearch search() {
        return search;
    }

    public Outcome run() {
        began = THREADS.getCurrentThreadCpuTime();
        PlanSearch.Result r = search.run();
        long spent = spent();
        String how = r == null ? "stopped" : r.firstPossibleTick + " first possible, " + r.note;
        return new Outcome(ticks > 0, ticks, spent, String.format(Locale.ROOT, "%.2f s:%s, %s", spent / 1.0e9, gains, how));
    }

    private long spent() {
        return THREADS.getCurrentThreadCpuTime() - began;
    }

    private void gain(int[] keys, float[] yaws) {
        boolean lands = landing.lands(keys, yaws);
        long at = spent();
        gains.append(String.format(Locale.ROOT, " %d%s at %.2f", keys.length, lands ? "" : " replay failed", at / 1.0e9));
        if (!lands || ticks > 0 && keys.length >= ticks) return;
        ticks = keys.length;
        gainedAt = at;
    }

    private boolean over() {
        if (over || stopped.getAsBoolean()) return over = true;
        long now = spent();
        over = ticks == 0 ? now > ALONE_NANOS : now - gainedAt > QUIET_NANOS + (long) (QUIET_SHARE * gainedAt);
        return over;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.RouteFinish;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Locale;
import java.util.function.BooleanSupplier;

public final class RouteSolo {

    public static final boolean ON = Boolean.parseBoolean(System.getProperty("pkc.route.solo", "false"));
    private static final long ALONE_NANOS = Long.getLong("pkc.route.soloAloneMs", 3000L) * 1_000_000L;
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.soloQuiet", "1.2"));
    private static final long QUIET_NANOS = Long.getLong("pkc.route.soloQuietMs", 300L) * 1_000_000L;
    private static final long PROOF_NANOS = Long.getLong("pkc.route.soloProofMs", 0L) * 1_000_000L;
    private static final long PROOF_AFTER = Long.getLong("pkc.route.soloProofAfterMs", 50L) * 1_000_000L;
    private static final long POLL_MILLIS = 5L;
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    public interface Beside {
        Thread start(Runnable work);
    }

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
    private final RouteFinish finish;
    private final Beside beside;
    private long began;
    private long gainedAt = -1L;
    private volatile int[] keys;
    private volatile float[] yaws;
    private volatile long quiet;
    private volatile boolean ended;
    private volatile boolean settled;
    private boolean over;

    public RouteSolo(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, Landing landing, BooleanSupplier stopped, Beside beside) {
        this.landing = landing;
        this.stopped = stopped;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.cancelled = this::over;
        c.onRoute = this::gain;
        search = new PlanSearch(world, timeline, start, goal, c);
        this.beside = beside;
        finish = PROOF_NANOS <= 0L ? null : new RouteFinish(world, timeline, start, goal.region(), (k, y) -> take(k, y, "exact"), () -> stopped.getAsBoolean() || settled || ended && ticks() == 0);
    }

    public PlanSearch search() {
        return search;
    }

    public Outcome run() {
        began = THREADS.getCurrentThreadCpuTime();
        Thread proof = finish == null ? null : beside.start(this::prove);
        PlanSearch.Result r = search.run();
        ended = true;
        long spent = spent();
        if (proof != null) join(proof);
        String how = r == null ? "stopped" : r.firstPossibleTick + " first possible, " + r.note;
        String proven = finish == null ? "" : ", " + (settled ? "nothing shorter" : "not decided") + " " + finish.note();
        return new Outcome(ticks() > 0, ticks(), spent, String.format(Locale.ROOT, "%.2f s:%s%s, %s", spent / 1.0e9, gains, proven, how));
    }

    private void join(Thread proof) {
        try {
            proof.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void prove() {
        int asked = Integer.MAX_VALUE;
        while (!stopped.getAsBoolean() && !settled) {
            int[] k = keys;
            float[] y = yaws;
            if (k != null && k.length < asked && (ended || quiet > PROOF_AFTER)) {
                asked = k.length;
                if (y == null || y.length != k.length) continue;
                settled = finish.shorter(k, y, PROOF_NANOS) == RouteFinish.Answer.NONE && finish.none() >= ticks() - 1;
                continue;
            }
            if (ended) return;
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private int ticks() {
        int[] k = keys;
        return k == null ? 0 : k.length;
    }

    private long spent() {
        return THREADS.getCurrentThreadCpuTime() - began;
    }

    private void gain(int[] k, float[] y) {
        long at = spent();
        if (take(k, y, "")) gainedAt = at;
        gains.append(String.format(Locale.ROOT, " at %.2f", at / 1.0e9));
    }

    private synchronized boolean take(int[] k, float[] y, String by) {
        boolean lands = landing.lands(k, y);
        gains.append(String.format(Locale.ROOT, " %d%s%s", k.length, by.isEmpty() ? "" : " " + by, lands ? "" : " replay failed"));
        if (!lands || ticks() > 0 && k.length >= ticks()) return false;
        yaws = y.clone();
        keys = k.clone();
        quiet = 0L;
        return true;
    }

    private boolean over() {
        if (over || settled || stopped.getAsBoolean()) return over = true;
        long now = spent();
        if (gainedAt >= 0L) quiet = now - gainedAt;
        over = ticks() == 0 ? now > ALONE_NANOS : gainedAt >= 0L && quiet > QUIET_NANOS + (long) (QUIET_SHARE * gainedAt);
        return over;
    }
}

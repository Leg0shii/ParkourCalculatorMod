package de.legoshi.parkourcalc.core.routesearch;

import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class RouteSmoothing {

    private static final String CHOSEN = System.getProperty("pkc.route.smoother", "");
    private static final long CORE_NANOS = Long.getLong("pkc.route.smootherMs", 1600L) * 1_000_000L;
    private static final long LONGER_NANOS = Long.getLong("pkc.route.smootherLongerMs", 1200L) * 1_000_000L;
    private static final double LONGER_SHARE = 0.3;
    private static final double TICKS = 50.0;
    private static final long APART_NANOS = Long.getLong("pkc.route.smootherShowMs", 150L) * 1_000_000L;
    private static final double GAIN = 1.0e-9;
    public static final int THREADS = Integer.getInteger("pkc.route.smootherThreads", 1);
    private static final Supplier<RouteSmoother> SMOOTHER = chosen(CHOSEN);
    public static final boolean ON = SMOOTHER != null;
    private static final Supplier<RouteSmoother> LAST = chosen(System.getProperty("pkc.route.smootherLast", "SmootherChain"));
    static final boolean LAST_ON = !ON && LAST != null;
    private static final long LAST_SHORT_NANOS = Long.getLong("pkc.route.smootherLastMs", 2000L) * 1_000_000L;
    private static final long LAST_LONG_NANOS = Long.getLong("pkc.route.smootherLastLongMs", 4000L) * 1_000_000L;
    private static final long LAST_MOST_NANOS = Long.getLong("pkc.route.smootherLastMostMs", 8000L) * 1_000_000L;
    private static final double LAST_FLOOR = Double.parseDouble(System.getProperty("pkc.route.smootherLastFloor", "0.8"));
    static final double SECOND_START = Double.parseDouble(System.getProperty("pkc.route.smootherSecondStart", "0.5"));
    static final double LAST_GAIN = Double.parseDouble(System.getProperty("pkc.route.smootherLastGain", "0.04"));

    static final class Way {
        final int[] keys;
        final float[] yaws;
        final double worth;

        private Way(int[] keys, float[] yaws, double worth) {
            this.keys = keys;
            this.yaws = yaws;
            this.worth = worth;
        }
    }

    private final RouteSmoother smoother;
    private final RouteSmoother.Task task;
    private final BooleanSupplier dropped;
    private final Consumer<Way> shown;
    private double least;
    private Way waiting;
    private long shownAt;
    private long gainedNanos;
    private int offers;
    private int wrong;
    private String failed = "";

    RouteSmoothing(RouteSmoother smoother, RouteSmoother.Task task, BooleanSupplier dropped, Consumer<Way> shown) {
        this.smoother = smoother;
        this.task = task;
        this.dropped = dropped;
        this.shown = shown;
        least = rank(task.keys(), task.yaws());
        shownAt = System.nanoTime() - APART_NANOS;
    }

    private static Supplier<RouteSmoother> chosen(String name) {
        return name.isEmpty() || name.equals("old") ? null : RouteParts.named(name, RouteSmoother.class);
    }

    static PlanCalm.Result calm(RouteSmoother.Task task) {
        PlanCalm.Result out = new PlanCalm.Result();
        RouteSmoothing smoothing = new RouteSmoothing(fresh(), task, () -> false, way -> {
            out.keys = way.keys;
            out.yaws = way.yaws;
        });
        out.keys = task.keys();
        out.yaws = task.yaws();
        out.found = task.lands(out.keys, out.yaws);
        out.note = smoothing.run();
        out.cost = smoothing.least;
        return out;
    }

    static RouteSmoother fresh() {
        return ON ? SMOOTHER.get() : LAST.get();
    }

    static long lastNanos(int ticks) {
        return (long) ((RouteChainCalm.covers(ticks) ? LAST_LONG_NANOS : LAST_SHORT_NANOS) * Math.max(LAST_FLOOR, ticks / TICKS));
    }

    static long lastMostNanos(int ticks) {
        return (long) (LAST_MOST_NANOS * Math.max(1.0, ticks / TICKS));
    }

    boolean gained() {
        return gainedNanos > 0L;
    }

    double least() {
        return least;
    }

    void below(double known) {
        least = Math.min(least, known);
    }

    static long coreNanos(int ticks) {
        return (long) (CORE_NANOS * Math.max(1.0, ticks / TICKS));
    }

    static long longerNanos(int ticks) {
        return (long) (LONGER_NANOS * Math.max(1.0, ticks / TICKS));
    }

    static long longerCoreNanos(int ticks) {
        return (long) (LONGER_SHARE * coreNanos(ticks));
    }

    String run() {
        double before = least;
        try {
            smoother.smooth(task, this::take);
        } catch (java.util.concurrent.CancellationException e) {
            throw e;
        } catch (RuntimeException e) {
            failed = " threw " + e;
        }
        show(true);
        return String.format(Locale.ROOT, "smoother %.2f to %.2f in %.2f core s, last gain at %.2f, %d offers, %d wrong%s", before, least, task.spentNanos() / 1.0e9, gainedNanos / 1.0e9, offers, wrong, failed);
    }

    private double rank(int[] keys, float[] yaws) {
        return task.worth(keys, yaws) + RouteStill.extra(task.origin().yaw, yaws);
    }

    private static boolean finite(float[] yaws) {
        for (float yaw : yaws) if (Float.isNaN(yaw) || Float.isInfinite(yaw)) return false;
        return true;
    }

    private void take(int[] keys, float[] yaws) {
        synchronized (this) {
            offers++;
        }
        if (keys == null || yaws == null || keys.length != task.ticks() || yaws.length != task.ticks() || !finite(yaws) || !task.lands(keys, yaws)) {
            synchronized (this) {
                wrong++;
            }
            return;
        }
        Way way = new Way(keys.clone(), yaws.clone(), rank(keys, yaws));
        synchronized (this) {
            if (!(way.worth < least - GAIN)) return;
            least = way.worth;
            gainedNanos = task.spentNanos();
            waiting = way;
        }
        show(false);
    }

    private synchronized void show(boolean last) {
        if (waiting == null || dropped.getAsBoolean() || !last && System.nanoTime() - shownAt < APART_NANOS) return;
        Way way = waiting;
        waiting = null;
        shown.accept(way);
        shownAt = System.nanoTime();
    }
}

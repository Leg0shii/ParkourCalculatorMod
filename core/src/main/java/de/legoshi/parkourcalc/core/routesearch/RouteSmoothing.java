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
        if (name.isEmpty() || name.equals("old")) return null;
        try {
            Class<? extends RouteSmoother> type = Class.forName(name.indexOf('.') < 0 ? RouteSmoothing.class.getName().substring(0, RouteSmoothing.class.getName().lastIndexOf('.') + 1) + name : name).asSubclass(RouteSmoother.class);
            java.lang.reflect.Constructor<? extends RouteSmoother> made = type.getDeclaredConstructor();
            made.setAccessible(true);
            return () -> {
                try {
                    return made.newInstance();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            };
        } catch (ReflectiveOperationException e) {
            return () -> (task, better) -> {
                throw new IllegalArgumentException("no smoother " + name + ": " + e);
            };
        }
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
        return SMOOTHER.get();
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
        return String.format(Locale.ROOT, "smoother %.2f to %.2f in %.2f core s, %d offers, %d wrong%s", before, least, task.spentNanos() / 1.0e9, offers, wrong, failed);
    }

    private double rank(int[] keys, float[] yaws) {
        return task.worth(keys, yaws) + RouteStill.extra(task.origin().yaw, yaws);
    }

    private void take(int[] keys, float[] yaws) {
        synchronized (this) {
            offers++;
        }
        if (keys == null || yaws == null || keys.length != task.ticks() || yaws.length != task.ticks() || !task.lands(keys, yaws)) {
            synchronized (this) {
                wrong++;
            }
            return;
        }
        Way way = new Way(keys.clone(), yaws.clone(), rank(keys, yaws));
        synchronized (this) {
            if (way.worth >= least - GAIN) return;
            least = way.worth;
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

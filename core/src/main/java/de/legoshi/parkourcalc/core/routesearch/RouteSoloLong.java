package de.legoshi.parkourcalc.core.routesearch;

import java.util.Locale;

public final class RouteSoloLong implements RouteEngine {

    private static final double LONG = Double.parseDouble(System.getProperty("pkc.route.soloLongFrom", "60"));
    private static final int THREADS = Integer.getInteger("pkc.route.soloLongThreads", 2);
    private static final long MOST_NANOS = Long.getLong("pkc.route.soloLongMostMs", 40_000L) * 1_000_000L;
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.soloLongQuiet", "0.35"));
    private static final long QUIET_NANOS = Long.getLong("pkc.route.soloLongQuietMs", 1_500L) * 1_000_000L;
    private static final long QUIET_MOST_NANOS = Long.getLong("pkc.route.soloLongQuietMostMs", 12_000L) * 1_000_000L;

    private final long began = System.nanoTime();
    private final StringBuilder note = new StringBuilder();
    private volatile boolean stopped;
    private volatile long gainedAt;
    private volatile int ticks;

    @Override
    public boolean search(Task task, Found found) {
        RouteChain.Config c = new RouteChain.Config();
        c.threads = THREADS;
        c.aloneAfter = !"false".equals(System.getProperty("pkc.route.soloLongAlone"));
        c.cancelled = () -> over(task);
        c.onRoute = (keys, yaws) -> gain(found, keys, yaws);
        RouteChain chain = new RouteChain(task.world, task.worlds, task.origin(), task.goal, c);
        double left = chain.look();
        if (left < LONG) {
            return new RouteSolo().search(task, found);
        }
        RouteChain.Result out = chain.run();
        note.append(String.format(Locale.ROOT, ", map %.0f, %.1f s", left, seconds()));
        if (Boolean.getBoolean("pkc.chain.note")) {
            System.out.println("SOLO LONG" + note + "\n" + out.note);
        }
        return ticks > 0 && !stopped;
    }

    public String note() {
        return note.toString();
    }

    private double seconds() {
        return (System.nanoTime() - began) / 1.0e9;
    }

    private synchronized void gain(Found found, int[] keys, float[] yaws) {
        if (ticks > 0 && keys.length >= ticks || !found.take(keys, yaws)) {
            return;
        }
        ticks = keys.length;
        gainedAt = System.nanoTime();
        note.append(String.format(Locale.ROOT, " %d at %.1f", ticks, seconds()));
    }

    private boolean over(Task task) {
        if (task.over()) {
            stopped = true;
            return true;
        }
        long now = System.nanoTime();
        if (ticks == 0) {
            stopped |= now - began > MOST_NANOS;
            return stopped;
        }
        return now - gainedAt > Math.min(QUIET_MOST_NANOS, QUIET_NANOS + (long) (QUIET_SHARE * (gainedAt - began)));
    }
}

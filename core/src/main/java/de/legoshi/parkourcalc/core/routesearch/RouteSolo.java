package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.RouteFinish;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;

public final class RouteSolo implements RouteEngine {

    private static final long MOST_NANOS = Long.getLong("pkc.route.soloMostMs", 12000L) * 1_000_000L;
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.soloQuiet", "1.2"));
    private static final long QUIET_NANOS = Long.getLong("pkc.route.soloQuietMs", 300L) * 1_000_000L;
    private static final long QUIET_MOST_NANOS = Long.getLong("pkc.route.soloQuietMostMs", 3300L) * 1_000_000L;
    private static final long HELP_AFTER_NANOS = Long.getLong("pkc.route.soloHelpMs", 1000L) * 1_000_000L;
    private static final int HELPERS = Integer.getInteger("pkc.route.soloHelpers", Math.max(0, Math.min(3, Runtime.getRuntime().availableProcessors() / 2 - 1)));
    private static final long PROOF_NANOS = Long.getLong("pkc.route.soloProofMs", 0L) * 1_000_000L;
    private static final long PROOF_AFTER_NANOS = Long.getLong("pkc.route.soloProofAfterMs", 300L) * 1_000_000L;
    private static final long POLL_MILLIS = 5L;
    private static final double LOOK_SHARE = Double.parseDouble(System.getProperty("pkc.route.soloLookShare", "0"));
    private static final long LOOK_LEAST_NANOS = Long.getLong("pkc.route.soloLookMs", 500L) * 1_000_000L;
    private static final long LOOK_NANOS = 1_000_000L;
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private final StringBuffer note = new StringBuffer();
    private final Map<Long, Long> began = new ConcurrentHashMap<Long, Long>();
    private volatile long lookedAt;
    private volatile boolean stopped;
    private volatile boolean over;
    private long gainedAt;
    private volatile int ticks;
    private PlanSearch search;
    private boolean looking;
    private volatile boolean settled;

    @Override
    public boolean search(Task task, Found found) {
        PlanSearch.Config c = new PlanSearch.Config();
        c.cancelled = () -> over(task);
        c.onRoute = (keys, yaws) -> gain(found, keys, yaws);
        c.solo = true;
        spent();
        search = new PlanSearch(task.world, task.worlds, task.origin(), task.goal, c);
        RouteFinish finish = PROOF_NANOS <= 0L || task.goal.region() == null ? null
                : new RouteFinish(task.world, task.worlds, task.origin(), task.goal.region(), (keys, yaws) -> shorter(found, keys, yaws), () -> over || task.over());
        if (finish != null) {
            c.refused = finish::none;
            task.beside(() -> prove(finish));
        }
        search.run();
        if (LOOK_SHARE > 0.0) again(task, found);
        over = true;
        note.append(finish == null ? "" : ", " + finish.note());
        return ticks > 0 && !stopped;
    }

    private void again(Task task, Found found) {
        int asked = 0;
        while (ticks > 0 && !stopped && !settled && ticks != asked && ticks > search.firstPossibleTick()) {
            asked = ticks;
            looking = true;
            over = false;
            gainedAt = spent();
            PlanSearch.Config c = new PlanSearch.Config();
            c.solo = true;
            c.leastTicks = asked - 1;
            c.cancelled = () -> over(task);
            c.onRoute = (keys, yaws) -> gain(found, keys, yaws);
            PlanSearch look = new PlanSearch(task.world, task.worlds, task.origin(), task.goal, c);
            look.shorterThan(asked);
            look.run();
            note.append(String.format(Locale.ROOT, ", %d looked at again to %.2f", asked - 1, spent() / 1.0e9));
        }
    }

    private void prove(RouteFinish finish) {
        try {
            long since = System.nanoTime();
            while (!over && System.nanoTime() - since < PROOF_AFTER_NANOS) Thread.sleep(POLL_MILLIS);
            if (!over) finish.climb(search.firstPossibleTick(), () -> ticks, PROOF_NANOS);
            settled = ticks > 0 && finish.none() >= ticks - 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (CancellationException e) {
            over |= stopped;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean shorter(Found found, int[] keys, float[] yaws) {
        if (ticks > 0 && keys.length >= ticks) return false;
        gain(found, keys, yaws);
        if (ticks != keys.length) return false;
        search.shorterThan(ticks);
        return true;
    }

    public String note() {
        return note.toString();
    }

    private long spent() {
        long own = Thread.currentThread().getId();
        if (!began.containsKey(own)) began.put(own, THREADS.getCurrentThreadCpuTime());
        long all = 0L;
        for (Map.Entry<Long, Long> e : began.entrySet()) {
            long now = THREADS.getThreadCpuTime(e.getKey());
            all += now < 0L ? 0L : now - e.getValue();
        }
        return all;
    }

    private synchronized void gain(Found found, int[] keys, float[] yaws) {
        if (ticks > 0 && keys.length >= ticks || !found.take(keys, yaws)) return;
        ticks = keys.length;
        gainedAt = spent();
        note.append(String.format(Locale.ROOT, " %d at %.2f", ticks, gainedAt / 1.0e9));
    }

    private boolean over(Task task) {
        if (over) return true;
        long now = System.nanoTime();
        if (now - lookedAt < LOOK_NANOS) return false;
        return look(task, now);
    }

    private synchronized boolean look(Task task, long now) {
        if (over || now - lookedAt < LOOK_NANOS) return over;
        lookedAt = now;
        if (task.over()) return over = stopped = true;
        long spent = spent();
        if (ticks == 0 && spent > HELP_AFTER_NANOS && HELPERS > 0) search.helpers(HELPERS);
        if (looking) return over = spent - gainedAt > LOOK_LEAST_NANOS + (long) (LOOK_SHARE * gainedAt);
        return over = ticks == 0 ? stopped = spent > MOST_NANOS : spent - gainedAt > Math.min(QUIET_MOST_NANOS, QUIET_NANOS + (long) (QUIET_SHARE * gainedAt));
    }
}

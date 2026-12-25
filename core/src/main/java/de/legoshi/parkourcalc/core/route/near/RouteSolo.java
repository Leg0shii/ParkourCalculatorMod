package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.HeapFloor;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class RouteSolo implements RouteEngine {

    private static final long MOST_NANOS = 40000L * 1_000_000L;
    private static final double QUIET_SHARE = 1.2;
    private static final long QUIET_NANOS = 300L * 1_000_000L;
    private static final long QUIET_MOST_NANOS = 9000L * 1_000_000L;
    private static final long HELP_AFTER_NANOS = 1000L * 1_000_000L;
    private static final int HELPERS = Math.max(0, Math.min(3, Runtime.getRuntime().availableProcessors() / 2 - 1));
    private static final long CREW_WORK = 3_000_000L;
    private static final long LOOK_NANOS = 1_000_000L;
    private static final double MOST_HEAP = 0.6;
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private final StringBuffer note = new StringBuffer();
    private final Map<Long, Long> began = new ConcurrentHashMap<Long, Long>();
    private final Map<Long, Long> worked = new ConcurrentHashMap<Long, Long>();
    private volatile long lookedAt;
    private volatile boolean stopped;
    private volatile boolean over;
    private long gainedAt;
    private volatile int ticks;
    private int shown = Integer.MAX_VALUE;
    private final HeapFloor heap = new HeapFloor();
    private volatile int soonest;
    private volatile PlanSearch search;

    @Override
    public boolean search(Task task, Found found) {
        PlanSearch.Config c = new PlanSearch.Config();
        c.solo = true;
        c.cancelled = () -> over(task);
        c.accepts = (keys, yaws) -> gain(found, keys, yaws);
        c.crewWork = CREW_WORK;
        c.crewStays = () -> ticks == 0;
        spent();
        PlanSearch plans = new PlanSearch(task.world, task.worlds, task.origin(), task.goal, c);
        search = plans;
        plans.run();
        soonest = plans.firstPossibleTick();
        search = null;
        return ticks > 0 && !stopped;
    }

    @Override
    public int firstPossibleTick() {
        PlanSearch running = search;
        return running == null ? soonest : running.firstPossibleTick();
    }

    private long spent() {
        long own = Thread.currentThread().getId();
        if (!began.containsKey(own)) began.put(own, THREADS.getCurrentThreadCpuTime());
        long all = 0L;
        for (Map.Entry<Long, Long> e : began.entrySet()) {
            long now = THREADS.getThreadCpuTime(e.getKey());
            all += worked.merge(e.getKey(), now < 0L ? 0L : now - e.getValue(), Math::max);
        }
        return all;
    }

    private synchronized boolean gain(Found found, int[] keys, float[] yaws) {
        if (ticks > 0 && keys.length >= ticks || !found.take(keys, yaws)) return false;
        ticks = keys.length;
        shown = Math.min(shown, ticks);
        PlanSearch running = search;
        if (running != null) running.keepCrew();
        gainedAt = spent();
        note.append(String.format(Locale.ROOT, " %d at %.2f", ticks, gainedAt / 1.0e9));
        return true;
    }

    private boolean over(Task task) {
        if (over) return true;
        long now = System.nanoTime();
        if (now - lookedAt < LOOK_NANOS) return false;
        int known = look(task, now);
        PlanSearch running = search;
        if (known > 0 && running != null) running.shorterThan(known);
        return over;
    }

    private synchronized int look(Task task, long now) {
        if (over || now - lookedAt < LOOK_NANOS) return 0;
        lookedAt = now;
        if (task.over()) {
            over = stopped = true;
            return 0;
        }
        long spent = spent();
        int known = task.bestTicks();
        boolean others = known > 0 && known < shown;
        if (others) shown = known;
        if (ticks > 0) {
            over = spent - gainedAt > Math.min(QUIET_MOST_NANOS, QUIET_NANOS + (long) (QUIET_SHARE * gainedAt));
        } else if (spent > MOST_NANOS || heap.share() > MOST_HEAP) {
            over = stopped = true;
        } else if (spent > HELP_AFTER_NANOS && HELPERS > 0 && search != null) {
            search.helpers(HELPERS, task::beside);
        }
        return others ? known : 0;
    }
}

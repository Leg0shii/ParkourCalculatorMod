package de.legoshi.parkourcalc.core.routesearch;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

public final class RouteSolo implements RouteEngine {

    private static final long MOST_NANOS = Long.getLong("pkc.route.soloMostMs", 40000L) * 1_000_000L;
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.soloQuiet", "1.2"));
    private static final long QUIET_NANOS = Long.getLong("pkc.route.soloQuietMs", 300L) * 1_000_000L;
    private static final long QUIET_MOST_NANOS = Long.getLong("pkc.route.soloQuietMostMs", 4500L) * 1_000_000L;
    private static final long HELP_AFTER_NANOS = Long.getLong("pkc.route.soloHelpMs", 1000L) * 1_000_000L;
    private static final int HELPERS = Integer.getInteger("pkc.route.soloHelpers", Math.max(0, Math.min(3, Runtime.getRuntime().availableProcessors() / 2 - 1)));
    private static final long CREW_WORK = Long.getLong("pkc.route.planCrewWork", 3_000_000L);
    private static final long LOOK_NANOS = 1_000_000L;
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
    private volatile PlanSearch search;
    private volatile BooleanSupplier wanted;
    private volatile Task task;

    @Override
    public boolean search(Task task, Found found) {
        PlanSearch.Config c = new PlanSearch.Config();
        c.solo = true;
        this.task = task;
        c.cancelled = () -> over(task);
        c.onRoute = (keys, yaws) -> gain(found, keys, yaws);
        c.crewWork = CREW_WORK;
        c.crewStays = () -> ticks == 0;
        spent();
        search = new PlanSearch(task.world, task.worlds, task.origin(), task.goal, c);
        search.run();
        return ticks > 0 && !stopped && wanted == null;
    }

    @Override
    public int firstPossibleTick() {
        PlanSearch running = search;
        return running == null ? 0 : running.firstPossibleTick();
    }

    @Override
    public boolean onLadders() {
        PlanSearch running = search;
        return running != null && running.onLadders();
    }

    @Override
    public synchronized PlanSearch goOn(int threads, BooleanSupplier wanted) {
        PlanSearch running = search;
        if (running == null || over) return null;
        this.wanted = wanted;
        running.helpers(threads - 1, task::beside);
        return running;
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
            all += worked.merge(e.getKey(), now < 0L ? 0L : now - e.getValue(), Math::max);
        }
        return all;
    }

    private synchronized void gain(Found found, int[] keys, float[] yaws) {
        if (ticks > 0 && keys.length >= ticks || !found.take(keys, yaws)) return;
        ticks = keys.length;
        shown = Math.min(shown, ticks);
        search.keepCrew();
        gainedAt = spent();
        note.append(String.format(Locale.ROOT, " %d at %.2f", ticks, gainedAt / 1.0e9));
    }

    private boolean over(Task task) {
        if (over) return true;
        BooleanSupplier joined = wanted;
        if (joined != null) {
            if (!task.over() && joined.getAsBoolean()) return false;
            return over = stopped = true;
        }
        long now = System.nanoTime();
        if (now - lookedAt < LOOK_NANOS) return false;
        int known = look(task, now);
        if (known > 0) search.shorterThan(known);
        return over;
    }

    private synchronized int look(Task task, long now) {
        if (over || wanted != null || now - lookedAt < LOOK_NANOS) return 0;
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
        } else if (spent > MOST_NANOS) {
            over = stopped = true;
        } else if (spent > HELP_AFTER_NANOS && HELPERS > 0) {
            search.helpers(HELPERS, task::beside);
        }
        return others ? known : 0;
    }
}

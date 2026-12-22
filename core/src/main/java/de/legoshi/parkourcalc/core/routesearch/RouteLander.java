package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.LandRepair;
import de.legoshi.parkourcalc.core.fastsim.SimTrace;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public final class RouteLander {

    private static final long TRY_NANOS = 3_000_000_000L;
    private static final int SOURCE_SPAN = 1 << 20;
    private static final boolean RETIME = Boolean.getBoolean("pkc.route.landRetime");

    private final WaveRoute route;
    private final ThreadPoolExecutor pool;
    private final Set<Long> tried = new HashSet<Long>();
    private final AtomicInteger tries = new AtomicInteger();
    private final long began = System.nanoTime();
    private final String stage = SimTrace.stage() == null ? "lander" : SimTrace.stage() + "/lander";
    private final Object lock = new Object();
    private volatile List<InputRow> best;
    private volatile boolean closed;
    private volatile String note = "";
    private final List<String> trail = Collections.synchronizedList(new ArrayList<String>());
    private int sequence;

    public RouteLander(WaveRoute route, int threads) {
        this.route = route;
        int n = Math.max(1, threads);
        this.pool = new ThreadPoolExecutor(n, n, 0L, TimeUnit.MILLISECONDS, new PriorityBlockingQueue<Runnable>());
    }

    public void offer(List<RouteSearch.NearMiss> misses) {
        offer(misses, 0);
    }

    public void offer(List<RouteSearch.NearMiss> misses, int source) {
        if (closed || misses == null) {
            return;
        }
        for (RouteSearch.NearMiss miss : misses) {
            if (miss.rows == null || miss.rows.isEmpty() || !shorter(miss.ticks)) {
                continue;
            }
            synchronized (tried) {
                long key = ((long) (source * SOURCE_SPAN + miss.ticks) << 32) ^ Double.doubleToLongBits(miss.distance);
                if (!tried.add(key)) {
                    continue;
                }
                pool.execute(new Attempt(miss, sequence++, false));
            }
        }
    }

    public List<InputRow> best() {
        return best;
    }

    public String note() {
        return note;
    }

    public List<String> trail() {
        synchronized (trail) {
            return new ArrayList<String>(trail);
        }
    }

    public long sinceNanos(long origin) {
        return began - origin;
    }

    public int tries() {
        return tries.get();
    }

    public int waiting() {
        return pool.getQueue().size() + pool.getActiveCount();
    }

    public void close() {
        closed = true;
        pool.getQueue().clear();
        pool.shutdown();
    }

    private boolean shorter(int ticks) {
        List<InputRow> have = best;
        return have == null || ticks < have.size();
    }

    private final class Attempt implements Runnable, Comparable<Attempt> {

        private final RouteSearch.NearMiss miss;
        private final int order;
        private final long offered = System.nanoTime();
        private final boolean retime;

        Attempt(RouteSearch.NearMiss miss, int order, boolean retime) {
            this.miss = miss;
            this.order = order;
            this.retime = retime;
        }

        @Override
        public void run() {
            SimTrace.enter(stage);
            try {
                attempt();
            } finally {
                SimTrace.enter(null);
            }
        }

        private void attempt() {
            if (closed || !shorter(miss.ticks)) {
                return;
            }
            tries.incrementAndGet();
            long from = System.nanoTime();
            List<InputRow> landed;
            LandRepair.retime(retime);
            try {
                landed = route.repair(miss.rows, TRY_NANOS, new BooleanSupplier() {
                    @Override
                    public boolean getAsBoolean() {
                        return closed || !shorter(miss.ticks);
                    }
                });
            } finally {
                LandRepair.retime(false);
            }
            trail.add(String.format(Locale.ROOT, "%dt %.3f%s %s offered %.2f run %.2f-%.2fs%s", miss.ticks, miss.distance,
                    retime ? " retimed" : "", landed == null ? "no" : "landed " + landed.size(), (offered - began) / 1e9, (from - began) / 1e9,
                    (System.nanoTime() - began) / 1e9, SimTrace.ON ? " [" + route.repairNote + "]" : ""));
            if (landed == null) {
                if (RETIME && !retime && !closed && shorter(miss.ticks + 1)) {
                    synchronized (tried) {
                        if (!closed) {
                            pool.execute(new Attempt(miss, sequence++, true));
                        }
                    }
                }
                return;
            }
            synchronized (lock) {
                if (best != null && best.size() <= landed.size()) {
                    return;
                }
                best = landed;
                note = String.format(Locale.ROOT, "landed a near miss of %d ticks (%.3f off)%s as %d ticks at %.1fs, try %d",
                        miss.ticks, miss.distance, retime ? " retimed" : "", landed.size(), (System.nanoTime() - began) / 1e9,
                        tries.get());
            }
        }

        @Override
        public int compareTo(Attempt other) {
            if (retime != other.retime) {
                return retime ? 1 : -1;
            }
            int c = Double.compare(miss.distance, other.miss.distance);
            return c != 0 ? c : Integer.compare(order, other.order);
        }
    }
}

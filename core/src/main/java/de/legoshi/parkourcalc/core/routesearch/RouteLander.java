package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public final class RouteLander {

    private static final long TRY_NANOS = 3_000_000_000L;
    private static final double GAIN = 0.8;
    private static final int SOURCE_SPAN = 1 << 20;

    private final WaveRoute route;
    private final ThreadPoolExecutor pool;
    private final Map<Integer, Double> tried = new HashMap<Integer, Double>();
    private final AtomicInteger tries = new AtomicInteger();
    private final long began = System.nanoTime();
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
                int key = source * SOURCE_SPAN + miss.ticks;
                Double old = tried.get(key);
                if (old != null && miss.distance > old * GAIN) {
                    continue;
                }
                tried.put(key, miss.distance);
                pool.execute(new Attempt(miss, sequence++));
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

        Attempt(RouteSearch.NearMiss miss, int order) {
            this.miss = miss;
            this.order = order;
        }

        @Override
        public void run() {
            if (closed || !shorter(miss.ticks)) {
                return;
            }
            tries.incrementAndGet();
            long from = System.nanoTime();
            List<InputRow> landed = route.repair(miss.rows, TRY_NANOS, new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                    return closed || !shorter(miss.ticks);
                }
            });
            trail.add(String.format(Locale.ROOT, "%dt %.3f %s %.1f-%.1fs", miss.ticks, miss.distance,
                    landed == null ? "no" : "landed " + landed.size(), (from - began) / 1e9, (System.nanoTime() - began) / 1e9));
            if (landed == null) {
                return;
            }
            synchronized (lock) {
                if (best != null && best.size() <= landed.size()) {
                    return;
                }
                best = landed;
                note = String.format(Locale.ROOT, "landed a near miss of %d ticks (%.3f off) as %d ticks at %.1fs, try %d",
                        miss.ticks, miss.distance, landed.size(), (System.nanoTime() - began) / 1e9, tries.get());
            }
        }

        @Override
        public int compareTo(Attempt other) {
            int c = Double.compare(miss.distance, other.miss.distance);
            return c != 0 ? c : Integer.compare(order, other.order);
        }
    }
}

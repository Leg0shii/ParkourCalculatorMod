package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

final class RouteChainGrowth {

    private static final long FIRST_NANOS = Long.getLong("pkc.route.chainGrowsAfterMs", 6000L) * 1_000_000L;
    private static final long NEXT_NANOS = Long.getLong("pkc.route.chainGrowsEveryMs", 1500L) * 1_000_000L;
    private static final long LEAVES_NANOS = Long.getLong("pkc.route.chainGrownLeaveMs", 5000L) * 1_000_000L;

    private static final int WADERS = Integer.getInteger("pkc.route.chainWaders", 4);

    private final RouteChain.Config config;
    private final Runnable worker;
    private final List<Thread> helpers = new ArrayList<Thread>();
    private final ThreadLocal<Boolean> grown = new ThreadLocal<Boolean>();
    private final long began = System.nanoTime();
    private final StringBuilder note = new StringBuilder();
    private volatile long next;
    private volatile long gainedAt;
    private volatile int shortest;
    private int working;
    private Throwable problem;

    RouteChainGrowth(RouteChain.Config config, Runnable worker) {
        this.config = config;
        this.worker = worker;
        this.next = config.growsSoon ? began : began + FIRST_NANOS;
    }

    void looks(int ticks, BooleanSupplier wades) {
        if (ticks > 0) {
            if (ticks != shortest) {
                shortest = ticks;
                gainedAt = System.nanoTime();
            }
            return;
        }
        if (System.nanoTime() - next > 0L) {
            if (config.growsTo > 0 && config.growsTo < WADERS && wades.getAsBoolean()) {
                config.growsTo = WADERS;
            }
            if (config.growsTo > config.threads) {
                grows();
            }
        }
    }

    boolean leaves() {
        return grown.get() != null && gainedAt != 0L && System.nanoTime() - gainedAt > LEAVES_NANOS;
    }

    private synchronized void grows() {
        long now = System.nanoTime();
        if (now - next <= 0L || config.threads >= config.growsTo) {
            return;
        }
        next = Math.max(now + NEXT_NANOS, began + FIRST_NANOS);
        config.threads++;
        working++;
        note.append(String.format(Locale.ROOT, " %d at %.1f s", config.threads, (now - began) / 1.0e9));
        Thread t = new Thread(this::helps, "pkc-route-chain-more-" + helpers.size());
        t.setDaemon(true);
        helpers.add(t);
        t.start();
    }

    private void helps() {
        grown.set(Boolean.TRUE);
        try {
            worker.run();
        } catch (Throwable e) {
            synchronized (this) {
                problem = problem == null ? e : problem;
            }
        } finally {
            synchronized (this) {
                config.threads--;
                working--;
            }
        }
    }

    void joins() {
        boolean interrupted = false;
        for (int i = 0; i < size(); i++) {
            Thread t = helper(i);
            while (t.isAlive()) {
                try {
                    t.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (problem instanceof CancellationException) {
            throw (CancellationException) problem;
        }
        if (problem != null) {
            throw new IllegalStateException("a further thread of the long search failed: " + problem, problem);
        }
    }

    private synchronized int size() {
        return helpers.size();
    }

    private synchronized Thread helper(int i) {
        return helpers.get(i);
    }

    synchronized String note() {
        return note.length() == 0 ? "" : "threads" + note;
    }
}

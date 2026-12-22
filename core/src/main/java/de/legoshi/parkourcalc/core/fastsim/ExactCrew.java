package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

final class ExactCrew implements AutoCloseable {

    interface Expand<P> {
        void take(int worker, int index, P into);
    }

    interface Join<P> {
        void shard(P into, P from, int shard);

        void rest(P into, P from);
    }

    private final int threads;
    private final ExecutorService pool;

    ExactCrew(int threads) {
        this.threads = Math.max(1, threads);
        pool = this.threads == 1 ? null : Executors.newFixedThreadPool(this.threads - 1, task -> {
            Thread thread = new Thread(task, "exact-crew");
            thread.setDaemon(true);
            return thread;
        });
    }

    int threads() {
        return threads;
    }

    <P> P run(int items, int chunk, int shards, Supplier<P> fresh, Expand<P> expand, Join<P> join, BooleanSupplier stop) {
        Round<P> round = new Round<P>(items, chunk, shards, fresh, expand, join, stop);
        int helpers = Math.min(threads, round.chunks) - 1;
        List<Future<?>> others = new ArrayList<Future<?>>();
        for (int w = 1; w <= helpers; w++) {
            final int worker = w;
            others.add(pool.submit(() -> round.work(worker)));
        }
        round.work(0);
        for (Future<?> other : others) finished(other);
        return round.result();
    }

    private static void finished(Future<?> other) {
        boolean interrupted = false;
        while (true) {
            try {
                other.get();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            } catch (ExecutionException e) {
                throw new IllegalStateException(e.getCause());
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    @Override
    public void close() {
        if (pool != null) pool.shutdownNow();
    }

    private static final class Round<P> {
        final int items;
        final int chunk;
        final int chunks;
        final int shards;
        final Supplier<P> fresh;
        final Expand<P> expand;
        final Join<P> join;
        final BooleanSupplier stop;
        final P whole;
        final AtomicInteger next = new AtomicInteger();
        final AtomicReferenceArray<P> parts;
        final AtomicIntegerArray joined;
        final AtomicIntegerArray busy;
        volatile boolean stopped;
        volatile Throwable fault;

        Round(int items, int chunk, int shards, Supplier<P> fresh, Expand<P> expand, Join<P> join, BooleanSupplier stop) {
            this.items = items;
            this.chunk = chunk;
            this.shards = shards;
            this.fresh = fresh;
            this.expand = expand;
            this.join = join;
            this.stop = stop;
            chunks = (items + chunk - 1) / chunk;
            whole = fresh.get();
            parts = new AtomicReferenceArray<P>(chunks);
            joined = new AtomicIntegerArray(shards);
            busy = new AtomicIntegerArray(shards);
        }

        void work(int worker) {
            try {
                for (int c = next.getAndIncrement(); c < chunks; c = next.getAndIncrement()) {
                    P part = fresh.get();
                    for (int i = c * chunk, end = Math.min(items, i + chunk); i < end; i++) {
                        if (stopped || fault != null) return;
                        if (stop.getAsBoolean()) {
                            stopped = true;
                            return;
                        }
                        expand.take(worker, i, part);
                    }
                    parts.set(c, part);
                    join(worker);
                }
            } catch (Throwable t) {
                fault = t;
            }
        }

        private boolean ready(int shard) {
            int c = joined.get(shard);
            return c < chunks && parts.get(c) != null;
        }

        private void join(int worker) {
            for (int i = 0; i < shards; i++) {
                int s = (i + worker) % shards;
                while (ready(s) && busy.compareAndSet(s, 0, 1)) {
                    int c = joined.get(s);
                    for (P part; c < chunks && (part = parts.get(c)) != null; c++) join.shard(whole, part, s);
                    joined.set(s, c);
                    busy.set(s, 0);
                }
            }
        }

        P result() {
            if (fault != null) throw new IllegalStateException(fault);
            if (stopped) return null;
            for (int s = 0; s < shards; s++) {
                if (joined.get(s) != chunks) throw new IllegalStateException("shard " + s + " has " + joined.get(s) + " of " + chunks);
            }
            for (int c = 0; c < chunks; c++) join.rest(whole, parts.get(c));
            return whole;
        }
    }
}

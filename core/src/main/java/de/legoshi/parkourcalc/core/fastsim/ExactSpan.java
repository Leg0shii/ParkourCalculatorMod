package de.legoshi.parkourcalc.core.fastsim;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

final class ExactSpan {

    static final int MOST = Integer.getInteger("pkc.rail.crowd", 4);
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final long SOON = 5_000_000L;

    private final long nanos;
    private final long since = System.nanoTime();
    private final long thread;
    private final long worked;
    private final long last;
    private volatile long next;
    private volatile long ended;

    ExactSpan(long nanos, boolean alone) {
        this.nanos = Math.max(0L, nanos);
        thread = alone && MOST > 1 && THREADS.isThreadCpuTimeSupported() && THREADS.isThreadCpuTimeEnabled() ? Thread.currentThread().getId() : -1L;
        worked = worked();
        last = worked < 0L ? this.nanos : MOST * this.nanos;
        next = this.nanos;
    }

    private long worked() {
        return thread < 0L ? -1L : thread == Thread.currentThread().getId() ? THREADS.getCurrentThreadCpuTime() : THREADS.getThreadCpuTime(thread);
    }

    boolean over() {
        if (ended != 0L) return true;
        long gone = System.nanoTime() - since;
        if (gone <= next) return false;
        long open = open(gone);
        if (open > 0L) {
            next = gone + Math.max(SOON, open);
            return false;
        }
        ended = Math.max(1L, gone);
        return true;
    }

    private long open(long gone) {
        if (gone >= last) return 0L;
        long now = worked();
        return now < 0L ? nanos - gone : nanos - (now - worked);
    }

    long left() {
        return ended != 0L ? 0L : Math.max(0L, open(System.nanoTime() - since));
    }

    long most() {
        return Math.max(1L, last - (System.nanoTime() - since));
    }

    boolean over(long grace) {
        return over() && System.nanoTime() - since - ended > grace;
    }
}

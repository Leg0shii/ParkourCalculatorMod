package de.legoshi.parkourcalc.core.concurrent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.locks.LockSupport;

final class RunGate {

    static final long STEP_NANOS = 4_000_000L;
    private static final long SLICE_NANOS = Long.getLong("pkc.run.sliceMs", 20L) * 1_000_000L;
    private static final long OVERRUN_NANOS = 200_000_000L;

    static volatile long clock = System.nanoTime();

    static final class Share {
        volatile double weight = 1.0;
        volatile boolean held;
        private double pass;
    }

    static final class Pace {
        final Thread thread = Thread.currentThread();
        final RunGroup run;
        final Share share;
        volatile long until = clock;
        private long since;
        private volatile boolean granted;
        volatile boolean first;

        Pace(RunGroup run, Share share) {
            this.run = run;
            this.share = share;
        }
    }

    private final List<Pace> working = new ArrayList<Pace>();
    private final List<Pace> waiting = new ArrayList<Pace>();
    private double now;
    private int others;
    private volatile int most;

    void most(int threads) {
        most = threads;
    }

    int most() {
        return most;
    }

    void await(Pace own, RunGroup run) {
        synchronized (this) {
            if (working.remove(own)) settle(own, System.nanoTime());
            if (own.thread.isInterrupted()) {
                own.until = System.nanoTime() + SLICE_NANOS;
                return;
            }
            own.granted = false;
            own.share.pass = Math.max(own.share.pass, now - 1.0 / own.share.weight);
            waiting.add(own);
            grant(System.nanoTime());
        }
        while (!own.granted) {
            LockSupport.parkNanos(this, SLICE_NANOS);
            if (run.halted()) {
                leave(own);
                throw new CancellationException("stopped");
            }
            if (own.granted) return;
            if (own.thread.isInterrupted() || most == 0) {
                leave(own);
                own.until = System.nanoTime() + SLICE_NANOS;
                return;
            }
            synchronized (this) {
                grant(System.nanoTime());
            }
        }
    }

    private synchronized void leave(Pace own) {
        waiting.remove(own);
        working.remove(own);
    }

    synchronized void step(List<Thread> living) {
        long time = System.nanoTime();
        clock = time;
        for (int i = working.size() - 1; i >= 0; i--) {
            Pace p = working.get(i);
            if (time - p.since < STEP_NANOS / 2) continue;
            if (p.thread.getState() == Thread.State.RUNNABLE && time - p.until < OVERRUN_NANOS) continue;
            p.until = time;
            working.remove(i);
            settle(p, time);
        }
        int running = 0;
        for (Thread t : living) if (t.getState() == Thread.State.RUNNABLE && !known(t)) running++;
        others = running;
        grant(time);
    }

    private static void settle(Pace p, long time) {
        double used = Math.min(OVERRUN_NANOS, time - p.since) / (double) SLICE_NANOS;
        p.share.pass += (used - 1.0) / p.share.weight;
    }

    private boolean known(Thread t) {
        for (int i = 0; i < working.size(); i++) if (working.get(i).thread == t) return true;
        for (int i = 0; i < waiting.size(); i++) if (waiting.get(i).thread == t) return true;
        return false;
    }

    private void grant(long time) {
        int free = Math.max(1, most - others) - working.size();
        while (free-- > 0 && !waiting.isEmpty()) {
            boolean lets = marked() < Math.max(1, most / 2);
            int pick = -1;
            for (int i = 0; i < waiting.size(); i++) if (!waiting.get(i).share.held && (pick < 0 || before(waiting.get(i), waiting.get(pick), lets))) pick = i;
            if (pick < 0) return;
            Pace p = waiting.remove(pick);
            now = Math.max(now, p.share.pass);
            p.share.pass += 1.0 / p.share.weight;
            p.since = time;
            p.until = time + SLICE_NANOS;
            p.granted = true;
            working.add(p);
            if (p.thread != Thread.currentThread()) LockSupport.unpark(p.thread);
        }
    }

    private int marked() {
        int marked = 0;
        for (int i = 0; i < working.size(); i++) if (working.get(i).first) marked++;
        return marked;
    }

    private static boolean before(Pace a, Pace b, boolean lets) {
        return lets && a.first != b.first ? a.first : a.share.pass < b.share.pass;
    }

    synchronized int waitingThreads() {
        return waiting.size();
    }
}

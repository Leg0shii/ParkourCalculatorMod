package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

final class RouteChainCrew {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.chainCrew"));

    private static final int MOST_HELPERS = 7;
    private static final long NAP_MILLIS = 2L;

    private final ArrayDeque<Job> jobs = new ArrayDeque<Job>();
    private final AtomicInteger resting = new AtomicInteger();
    private final AtomicInteger kicking = new AtomicInteger();
    private final AtomicInteger helped = new AtomicInteger();

    interface Hand {
        void take(int part);

        void rest();
    }

    private static final class Job {
        final int parts;
        final Supplier<Hand> hands;
        final AtomicInteger next = new AtomicInteger();
        int helpers;
        int running;
        Throwable problem;

        Job(int parts, Supplier<Hand> hands) {
            this.parts = parts;
            this.hands = hands;
        }
    }

    void resting(int more) {
        resting.addAndGet(more);
    }

    synchronized boolean waits() {
        for (Job open : jobs) {
            if (open.helpers < MOST_HELPERS && open.next.get() < open.parts) {
                return true;
            }
        }
        return false;
    }

    boolean rests() {
        return ON && resting.get() > 0;
    }

    void kicking(int more) {
        kicking.addAndGet(more);
    }

    boolean needs(int threads) {
        return ON && kicking.get() * (MOST_HELPERS + 1) >= threads;
    }

    int helped() {
        return helped.get();
    }

    void all(int parts, Hand own, Supplier<Hand> hands) {
        Job job = new Job(parts, hands);
        synchronized (this) {
            jobs.add(job);
            notifyAll();
        }
        try {
            work(job, own);
        } finally {
            boolean cut = false;
            synchronized (this) {
                job.next.set(parts);
                jobs.remove(job);
                while (job.running > 0) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        cut = true;
                    }
                }
            }
            if (cut) {
                Thread.currentThread().interrupt();
            }
        }
        if (job.problem != null) {
            throw new IllegalStateException(job.problem);
        }
    }

    private static void work(Job job, Hand hand) {
        for (int part = job.next.getAndIncrement(); part < job.parts; part = job.next.getAndIncrement()) {
            hand.take(part);
        }
        hand.rest();
    }

    boolean help(long millis) {
        Job job = null;
        long until = System.nanoTime() + millis * 1_000_000L;
        resting.incrementAndGet();
        try {
            synchronized (this) {
                while (job == null) {
                    for (Job open : jobs) {
                        if (open.helpers < MOST_HELPERS && open.next.get() < open.parts) {
                            job = open;
                            break;
                        }
                    }
                    if (job != null) {
                        job.helpers++;
                        job.running++;
                    } else if (System.nanoTime() >= until) {
                        return false;
                    } else {
                        wait(NAP_MILLIS);
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            resting.decrementAndGet();
        }
        try {
            work(job, job.hands.get());
            helped.incrementAndGet();
        } catch (RuntimeException e) {
            fail(job, e);
        } catch (Error e) {
            fail(job, e);
        } finally {
            synchronized (this) {
                job.running--;
                notifyAll();
            }
        }
        return true;
    }

    private synchronized void fail(Job job, Throwable problem) {
        job.problem = problem;
        job.next.set(job.parts);
    }
}

package de.legoshi.parkourcalc.core.route.near;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

public final class PlanCrew {

    private static final class Job {
        final Supplier<IntConsumer> hands;
        final int pieces;
        final AtomicInteger next = new AtomicInteger();
        int inside;
        Throwable failure;

        Job(Supplier<IntConsumer> hands, int pieces) {
            this.hands = hands;
            this.pieces = pieces;
        }

        boolean open() {
            return next.get() < pieces;
        }

        void work() {
            int piece = next.getAndIncrement();
            if (piece >= pieces) {
                return;
            }
            IntConsumer hand = hands.get();
            for (; piece < pieces; piece = next.getAndIncrement()) {
                hand.accept(piece);
            }
        }
    }

    private final List<Job> jobs = new ArrayList<Job>();
    private final Runnable call;
    private volatile int open;

    public PlanCrew(Runnable call) {
        this.call = call;
    }

    void each(int pieces, Supplier<IntConsumer> hands) {
        Job job = new Job(hands, pieces);
        if (call == null || pieces < 2) {
            job.work();
            return;
        }
        synchronized (jobs) {
            jobs.add(job);
            open = jobs.size();
        }
        call.run();
        try {
            job.work();
        } finally {
            leave(job);
        }
        if (job.failure != null) {
            throw new IllegalStateException("plan crew failed", job.failure);
        }
    }

    private void leave(Job job) {
        boolean interrupted = false;
        synchronized (jobs) {
            job.next.set(job.pieces);
            jobs.remove(job);
            open = jobs.size();
            while (job.inside > 0) {
                try {
                    jobs.wait();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    boolean waiting() {
        if (open == 0) {
            return false;
        }
        synchronized (jobs) {
            for (Job job : jobs) {
                if (job.open()) {
                    return true;
                }
            }
        }
        return false;
    }

    void help() {
        Job job = null;
        synchronized (jobs) {
            for (Job j : jobs) {
                if (job == null && j.open()) {
                    job = j;
                    j.inside++;
                }
            }
        }
        if (job == null) {
            return;
        }
        Throwable failure = null;
        try {
            job.work();
        } catch (RuntimeException | Error e) {
            failure = e;
        }
        synchronized (jobs) {
            job.failure = job.failure == null ? failure : job.failure;
            job.inside--;
            jobs.notifyAll();
        }
    }
}

package de.legoshi.parkourcalc.core.route.far;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

final class StepClock {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private final long ends;
    private long looks;

    private StepClock(long budget) {
        this.ends = nanos() + budget;
        this.looks = System.nanoTime() + budget;
    }

    static StepClock after(long budget) {
        return new StepClock(budget);
    }

    static long nanos() {
        return THREADS.getCurrentThreadCpuTime();
    }

    boolean over() {
        long now = System.nanoTime();
        if (now - looks < 0L) {
            return false;
        }
        long left = ends - nanos();
        looks = now + left;
        return left <= 0L;
    }
}

package de.legoshi.parkourcalc.core.route.far;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

final class StepClock {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private StepClock() {
    }

    static long nanos() {
        return THREADS.getCurrentThreadCpuTime();
    }
}

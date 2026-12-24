package de.legoshi.parkourcalc.core.concurrent;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

public final class WorkClock {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private long looked = System.nanoTime();
    private long worked = THREADS.getCurrentThreadCpuTime();

    private WorkClock() {
    }

    public static long nanos() {
        return System.nanoTime();
    }

}

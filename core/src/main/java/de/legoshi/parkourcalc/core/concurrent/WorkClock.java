package de.legoshi.parkourcalc.core.concurrent;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

public final class WorkClock {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final boolean ON = !"false".equals(System.getProperty("pkc.run.workClock")) && THREADS.isCurrentThreadCpuTimeSupported();
    private static final long FRESH_NANOS = 1_000_000L;
    private static final ThreadLocal<WorkClock> OWN = ThreadLocal.withInitial(WorkClock::new);

    private long looked = System.nanoTime();
    private long worked = THREADS.getCurrentThreadCpuTime();
    private long told = worked;

    private WorkClock() {
    }

    public static long nanos() {
        return ON ? OWN.get().now() : System.nanoTime();
    }

    private long now() {
        long time = System.nanoTime();
        if (time - looked >= FRESH_NANOS) {
            worked = THREADS.getCurrentThreadCpuTime();
            looked = time;
        }
        told = Math.max(told, worked + time - looked);
        return told;
    }
}

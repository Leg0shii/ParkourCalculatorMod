package de.legoshi.parkourcalc.core;

import org.graalvm.nativeimage.RuntimeOptions;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;

final class RouteLibraryMemory implements Runnable {

    private static final long FIRST_YOUNG = Long.getLong("pkc.route.helperYoungMb", 96L);
    private static final int YOUNG_SHARE = 3;
    private static final long LOOK_MILLIS = 300L;
    private static final double MOST_CLEANING = 0.06;
    private static final int QUIET_LOOKS = 150;

    private final long all;
    private final long first;

    private RouteLibraryMemory(long all) {
        this.all = all;
        this.first = Math.min(all, FIRST_YOUNG * YOUNG_SHARE);
    }

    static void follow(long all) {
        RouteLibraryMemory memory = new RouteLibraryMemory(all);
        RuntimeOptions.set("MaxHeapSize", all << 20);
        RuntimeOptions.set("MaxNewSize", all / YOUNG_SHARE << 20);
        RuntimeOptions.set("MinHeapSize", memory.first << 20);
        RuntimeOptions.set("PrintGC", Boolean.getBoolean("pkc.route.helperCleanings"));
        Thread t = new Thread(memory, "pkc-route-memory");
        t.setDaemon(true);
        t.start();
    }

    private static long cleaned() {
        long millis = 0L;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) millis += Math.max(0L, gc.getCollectionTime());
        return millis;
    }

    @Override
    public void run() {
        long before = cleaned();
        long at = System.nanoTime();
        int quiet = 0;
        boolean wide = false;
        try {
            while (true) {
                Thread.sleep(LOOK_MILLIS);
                long now = cleaned();
                long time = System.nanoTime();
                double share = (now - before) * 1.0e6 / (time - at);
                quiet = now == before ? quiet + 1 : 0;
                before = now;
                at = time;
                if (wide ? quiet < QUIET_LOOKS : share <= MOST_CLEANING) continue;
                wide = !wide;
                RuntimeOptions.set("MinHeapSize", (wide ? all : first) << 20);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

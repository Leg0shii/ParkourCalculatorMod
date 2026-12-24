package de.legoshi.parkourcalc.core;

import org.graalvm.nativeimage.RuntimeOptions;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;

final class RouteLibraryMemory implements Runnable {

    private static final long FIRST_YOUNG = Long.getLong("pkc.route.helperYoungMb", 96L);
    private static final int MOST_YOUNG_SHARE = 3;
    private static final int FIRST_HEAP = 5;
    private static final long LOOK_MILLIS = 1000L;
    private static final double MOST_CLEANING = 0.04;
    private static final int QUIET_LOOKS = 50;

    private final long all;
    private long young;

    private RouteLibraryMemory(long all) {
        this.all = all;
    }

    static void follow(long all) {
        RouteLibraryMemory memory = new RouteLibraryMemory(all);
        RuntimeOptions.set("MaxHeapSize", all << 20);
        memory.young(FIRST_YOUNG);
        Thread t = new Thread(memory, "pkc-route-memory");
        t.setDaemon(true);
        t.start();
    }

    private void young(long megabytes) {
        young = Math.min(megabytes, all / MOST_YOUNG_SHARE);
        RuntimeOptions.set("MaxNewSize", young << 20);
        RuntimeOptions.set("MinHeapSize", young * FIRST_HEAP << 20);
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
        try {
            while (true) {
                Thread.sleep(LOOK_MILLIS);
                long now = cleaned();
                long time = System.nanoTime();
                double share = (now - before) * 1.0e6 / (time - at);
                quiet = now == before ? quiet + 1 : 0;
                before = now;
                at = time;
                if (share > MOST_CLEANING && young < all / MOST_YOUNG_SHARE) young(young * 2);
                else if (quiet == QUIET_LOOKS && young > FIRST_YOUNG) young(FIRST_YOUNG);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

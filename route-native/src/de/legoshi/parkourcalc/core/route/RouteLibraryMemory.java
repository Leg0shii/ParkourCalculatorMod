package de.legoshi.parkourcalc.core.route;

import org.graalvm.nativeimage.RuntimeOptions;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;

final class RouteLibraryMemory implements Runnable {

    private static final long FIRST_YOUNG = Long.getLong("pkc.route.helperYoungMb", 96L);
    private static final int YOUNG_SHARE = 3;
    private static final int SPARE_SHARE = 4;
    private static final long MOST = Long.getLong("pkc.route.helperLibraryMb", 640L);
    private static final long LOOK_MILLIS = 20L;
    private static final long JUDGE_NANOS = 600_000_000L;
    private static final double MOST_CLEANING = 0.08;
    private static final int QUIET_LOOKS = 80;

    private final long all;
    private final long first;
    private final GarbageCollectorMXBean whole = cleaner("complete");
    private final GarbageCollectorMXBean young = cleaner("young");
    private final MemoryPoolMXBean old = old();

    private RouteLibraryMemory(long all) {
        this.all = all;
        this.first = Math.min(all, FIRST_YOUNG * YOUNG_SHARE);
    }

    static void follow(long given) {
        long all = Math.min(given, MOST);
        RouteLibraryMemory memory = new RouteLibraryMemory(all);
        RuntimeOptions.set("MaxHeapSize", all + all / SPARE_SHARE << 20);
        RuntimeOptions.set("MaxNewSize", all / YOUNG_SHARE << 20);
        RuntimeOptions.set("MinHeapSize", memory.first << 20);
        RuntimeOptions.set("PrintGC", Boolean.getBoolean("pkc.route.helperCleanings"));
        RouteHeap.kept(0.0);
        Thread t = new Thread(memory, "pkc-route-memory");
        t.setDaemon(true);
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    private static GarbageCollectorMXBean cleaner(String name) {
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) if (gc.getName().contains(name)) return gc;
        throw new IllegalStateException("no " + name + " cleaner");
    }

    private static MemoryPoolMXBean old() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) if (pool.getName().startsWith("old")) return pool;
        throw new IllegalStateException("no old memory");
    }

    private long cleaned() {
        return whole.getCollectionTime() + young.getCollectionTime();
    }

    @Override
    public void run() {
        long seen = whole.getCollectionCount();
        long before = cleaned();
        long at = System.nanoTime();
        int quiet = 0;
        boolean wide = false;
        try {
            while (true) {
                Thread.sleep(LOOK_MILLIS);
                long times = whole.getCollectionCount();
                if (times != seen) {
                    seen = times;
                    RouteHeap.kept(old.getUsage().getUsed() / (double) (all << 20));
                }
                long time = System.nanoTime();
                if (time - at < JUDGE_NANOS) continue;
                long now = cleaned();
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

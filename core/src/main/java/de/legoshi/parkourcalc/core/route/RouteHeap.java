package de.legoshi.parkourcalc.core.route;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.DoubleSupplier;

final class RouteHeap {

    private static final List<MemoryPoolMXBean> OLD = oldPools();

    private static final List<GarbageCollectorMXBean> COLLECTORS = ManagementFactory.getGarbageCollectorMXBeans();
    private static final Map<String, Long> MARKED = new ConcurrentHashMap<String, Long>();

    private static final double CLEANS_FROM = 0.7;
    private static final double NEARLY_FULL = 0.9;
    private static final double GROWN = 0.04;
    private static final long REST_NANOS = 5_000_000_000L;
    private static final long SHORT_REST_NANOS = 1_500_000_000L;

    private static volatile double keptShare = -1.0;
    private static volatile boolean isStale;
    private static volatile boolean ownProcess;
    private static double cleanedTo;
    private static long restsUntil;

    private RouteHeap() {}

    static void kept(double share) {
        isStale = false;
        keptShare = share;
    }

    private static List<MemoryPoolMXBean> oldPools() {
        List<MemoryPoolMXBean> pools = new ArrayList<MemoryPoolMXBean>();
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            String name = pool.getName();
            if (pool.getType() == MemoryType.HEAP && (name.contains("Old") || name.contains("Tenured"))) pools.add(pool);
        }
        return pools;
    }

    static void inOwnProcess() {
        ownProcess = true;
    }

    static boolean isOwnProcess() {
        return ownProcess;
    }

    static double shareInUse() {
        double share = shareAfterCollection();
        return ownProcess && keptShare < 0.0 ? cleaned(share, System.nanoTime(), System::gc, RouteHeap::shareAfterCollection) : share;
    }

    static synchronized double cleaned(double share, long now, Runnable cleaner, DoubleSupplier again) {
        if (share <= CLEANS_FROM) {
            cleanedTo = 0.0;
            return share;
        }
        long left = restsUntil - now;
        if (cleanedTo > 0.0 && (share <= cleanedTo + GROWN || left > (share > NEARLY_FULL ? REST_NANOS - SHORT_REST_NANOS : 0L))) {
            return Math.min(share, Math.max(cleanedTo, CLEANS_FROM));
        }
        cleaner.run();
        cleanedTo = again.getAsDouble();
        restsUntil = now + REST_NANOS;
        return cleanedTo;
    }

    static synchronized void forgetCleaning() {
        cleanedTo = 0.0;
    }

    static void mark() {
        forgetCleaning();
        isStale = true;
        for (MemoryPoolMXBean pool : OLD) MARKED.put(pool.getName(), collections(pool));
    }

    private static long collections(MemoryPoolMXBean pool) {
        List<String> names = Arrays.asList(pool.getMemoryManagerNames());
        long count = 0L;
        for (GarbageCollectorMXBean collector : COLLECTORS) if (names.contains(collector.getName())) count += collector.getCollectionCount();
        return count;
    }

    static double shareAfterCollection() {
        double share = keptShare;
        if (share >= 0.0) return isStale ? 0.0 : share;
        double most = 0.0;
        for (MemoryPoolMXBean pool : OLD) {
            Long marked = MARKED.get(pool.getName());
            if (marked != null && collections(pool) <= marked) continue;
            MemoryUsage kept = pool.getCollectionUsage();
            if (kept != null && kept.getMax() > 0L) most = Math.max(most, kept.getUsed() / (double) kept.getMax());
        }
        return most;
    }
}

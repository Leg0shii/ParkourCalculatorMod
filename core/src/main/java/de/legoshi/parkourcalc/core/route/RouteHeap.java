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

final class RouteHeap {

    private static final List<MemoryPoolMXBean> OLD = oldPools();

    private static final List<GarbageCollectorMXBean> COLLECTORS = ManagementFactory.getGarbageCollectorMXBeans();
    private static final Map<String, Long> MARKED = new ConcurrentHashMap<String, Long>();

    private static volatile double keptShare = -1.0;
    private static volatile boolean isStale;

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

    static void mark() {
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

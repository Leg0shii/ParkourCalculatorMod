package de.legoshi.parkourcalc.core;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.ArrayList;
import java.util.List;

final class RouteHeap {

    private static final List<MemoryPoolMXBean> OLD = oldPools();

    private RouteHeap() {}

    private static List<MemoryPoolMXBean> oldPools() {
        List<MemoryPoolMXBean> pools = new ArrayList<MemoryPoolMXBean>();
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            String name = pool.getName();
            if (pool.getType() == MemoryType.HEAP && (name.contains("Old") || name.contains("Tenured"))) pools.add(pool);
        }
        return pools;
    }

    static double shareAfterCollection() {
        double most = 0.0;
        for (MemoryPoolMXBean pool : OLD) {
            MemoryUsage kept = pool.getCollectionUsage();
            if (kept != null && kept.getMax() > 0L) most = Math.max(most, kept.getUsed() / (double) kept.getMax());
        }
        return most;
    }
}

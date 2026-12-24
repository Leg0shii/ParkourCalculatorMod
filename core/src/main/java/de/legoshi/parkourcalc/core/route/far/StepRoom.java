package de.legoshi.parkourcalc.core.route.far;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;

final class StepRoom {

    private static final double TIGHT = 0.6;

    private final MemoryPoolMXBean old = old();
    private long seen;

    synchronized boolean tightens() {
        MemoryUsage kept = old == null ? null : old.getCollectionUsage();
        if (kept == null || kept.getMax() <= 0L || kept.getUsed() == seen) {
            return false;
        }
        seen = kept.getUsed();
        return seen > TIGHT * kept.getMax();
    }

    private static MemoryPoolMXBean old() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP && (pool.getName().contains("Old") || pool.getName().contains("Tenured"))) {
                return pool;
            }
        }
        return null;
    }
}

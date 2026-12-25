package de.legoshi.parkourcalc.core.route.far;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;

final class StepRoom {

    private static final double TIGHT = 0.6;
    private static final double LOOSE = 0.45;

    private final MemoryPoolMXBean old = old();
    private long seen;
    private long told;
    private int crew = Integer.MAX_VALUE;

    synchronized boolean tightens() {
        MemoryUsage kept = old == null ? null : old.getCollectionUsage();
        if (kept == null || kept.getMax() <= 0L || kept.getUsed() == seen) {
            return false;
        }
        seen = kept.getUsed();
        return seen > TIGHT * kept.getMax();
    }

    synchronized int crew(int workers) {
        MemoryUsage kept = old == null ? null : old.getCollectionUsage();
        crew = Math.min(crew, workers);
        if (kept != null && kept.getMax() > 0L && kept.getUsed() != told) {
            told = kept.getUsed();
            crew = told > TIGHT * kept.getMax() ? Math.max(1, crew * 3 / 4) : told < LOOSE * kept.getMax() ? Math.min(workers, crew + 1) : crew;
        }
        return crew;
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

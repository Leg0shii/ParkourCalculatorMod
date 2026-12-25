package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.HeapFloor;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;

final class StepRoom {

    private static final int MOST_RESTS = 8;
    private static final long LOOK_NANOS = 1_000_000_000L;
    private static final double TIGHT = 0.25;
    private static final double LOOSE = 0.08;
    private static final double FULL = 0.8;
    private static final double ROOMY = 0.65;

    private final HeapFloor heap = new HeapFloor();
    private final int workers;
    private int crew;
    private int rests = MOST_RESTS;
    private long lookedAt = System.nanoTime();
    private long cleaned = cleaning();

    StepRoom(int workers) {
        this.workers = workers;
        this.crew = workers;
    }

    synchronized int crew() {
        looks();
        return crew;
    }

    synchronized int rests() {
        looks();
        return rests;
    }

    private void looks() {
        double full = heap.share();
        long now = System.nanoTime();
        if (now - lookedAt < LOOK_NANOS) {
            return;
        }
        long total = cleaning();
        double share = (total - cleaned) * 1.0e6 / (now - lookedAt);
        if (share > TIGHT && rests > 0) {
            rests /= 2;
        } else if (share > TIGHT) {
            crew = Math.max(1, crew * 3 / 4);
        } else if (full > FULL) {
            rests = Math.max(Math.min(1, rests), rests / 2);
        } else if (share < LOOSE && crew < workers) {
            crew++;
        } else if (share < LOOSE && full < ROOMY) {
            rests = Math.min(MOST_RESTS, Math.max(1, rests * 2));
        }
        cleaned = total;
        lookedAt = now;
    }

    private static long cleaning() {
        long out = 0L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            out += Math.max(0L, bean.getCollectionTime());
        }
        return out;
    }
}

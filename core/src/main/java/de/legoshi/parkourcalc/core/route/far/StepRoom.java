package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.HeapFloor;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class StepRoom {

    private static final int MOST_RESTS = 8;
    private static final long LOOK_NANOS = 1_000_000_000L;
    private static final long PEEK_NANOS = 20_000_000L;
    private static final double CHOKED = 0.5;
    private static final double TIGHT = 0.25;
    private static final double LOOSE = 0.08;
    private static final double FULL = 0.8;
    private static final double ROOMY = 0.65;

    private final HeapFloor heap = new HeapFloor();
    private final Map<Thread, StepTrial> running = new HashMap<Thread, StepTrial>();
    private final int workers;
    private int crew;
    private int rests = MOST_RESTS;
    private long lookedAt = System.nanoTime();
    private volatile long peeks = lookedAt;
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

    synchronized void enters(StepTrial trial) {
        running.put(Thread.currentThread(), trial);
    }

    synchronized void leaves() {
        running.remove(Thread.currentThread());
    }

    void looks() {
        long now = System.nanoTime();
        if (now - peeks >= 0L) {
            peeks = now + PEEK_NANOS;
            looks(now);
        }
    }

    private synchronized void looks(long now) {
        double full = heap.share();
        if (now - lookedAt < LOOK_NANOS) {
            return;
        }
        long total = cleaning();
        double share = (total - cleaned) * 1.0e6 / (now - lookedAt);
        if (share > CHOKED) {
            rests = 0;
            crew = Math.max(1, Math.min(crew, running.size()) / 2);
            drops(running.size() - crew);
        } else if (share > TIGHT && full > ROOMY && rests > 0) {
            rests /= 2;
        } else if (share > TIGHT && full > ROOMY) {
            crew = Math.max(1, crew * 3 / 4);
        } else if (full > FULL) {
            rests = Math.max(Math.min(1, rests), rests / 2);
        } else if (full < ROOMY && crew < workers) {
            crew++;
        } else if (share < LOOSE && full < ROOMY) {
            rests = Math.min(MOST_RESTS, Math.max(1, rests * 2));
        }
        cleaned = total;
        lookedAt = now;
    }

    private void drops(int count) {
        List<StepTrial> longest = new ArrayList<StepTrial>(running.values());
        longest.sort(Comparator.comparingLong(StepTrial::spent).reversed());
        for (int i = 0; i < count; i++) {
            longest.get(i).drops();
        }
    }

    private static long cleaning() {
        long out = 0L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            out += Math.max(0L, bean.getCollectionTime());
        }
        return out;
    }
}

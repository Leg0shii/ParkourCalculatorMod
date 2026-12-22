package de.legoshi.parkourcalc.core.routesearch;

import java.util.concurrent.atomic.AtomicIntegerArray;

final class PlanStarts {
    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.startShares"));
    private static final int CLASSES = 4;
    private static final int KINDS = 4;
    private static final double[] MISSES = {0.01, 0.03};
    private static final int BANDS = 3;
    private static final int FREE = Integer.getInteger("pkc.plan.startFree", 60);
    private static final double SHARE = 0.1;
    private static final int SELDOM = 32;

    private final AtomicIntegerArray tried = new AtomicIntegerArray(KINDS * BANDS * CLASSES);
    private final AtomicIntegerArray landed = new AtomicIntegerArray(KINDS * BANDS * CLASSES);
    private final AtomicIntegerArray asked = new AtomicIntegerArray(KINDS * BANDS * CLASSES);

    boolean pays(PlanCandidate c, int start) {
        int at = at(c, start);
        int tries = tried.get(at);
        if (!ON || start == 0 || tries < FREE) {
            return true;
        }
        double here = (landed.get(at) + 1.0) / tries;
        return here >= SHARE * fresh(c) || asked.incrementAndGet(at) % SELDOM == 0;
    }

    private double fresh(PlanCandidate c) {
        double most = 0.0;
        for (int band = 0; band < BANDS; band++) {
            int first = (kind(c) * BANDS + band) * CLASSES;
            most = Math.max(most, (landed.get(first) + 1.0) / Math.max(FREE, tried.get(first)));
        }
        return most;
    }

    void tell(PlanCandidate c, int start, boolean ok) {
        int at = at(c, start);
        tried.incrementAndGet(at);
        if (ok) {
            landed.incrementAndGet(at);
        }
    }

    private static int at(PlanCandidate c, int start) {
        return (kind(c) * BANDS + band(c.miss)) * CLASSES + Math.min(start, CLASSES - 1);
    }

    private static int kind(PlanCandidate c) {
        return (c.held != null ? 2 : 0) + (c.grab != null ? 1 : 0);
    }

    private static int band(double miss) {
        int band = 0;
        while (band < MISSES.length && miss >= MISSES[band]) {
            band++;
        }
        return band;
    }
}

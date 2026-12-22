package de.legoshi.parkourcalc.core.routesearch;

import java.util.concurrent.atomic.AtomicIntegerArray;

final class PlanStarts {
    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.startShares"));
    private static final int CLASSES = 4;
    private static final int KINDS = 4;
    private static final int FREE = Integer.getInteger("pkc.plan.startFree", 60);
    private static final double SHARE = 0.1;
    private static final int SELDOM = 32;

    private final AtomicIntegerArray tried = new AtomicIntegerArray(KINDS * CLASSES);
    private final AtomicIntegerArray landed = new AtomicIntegerArray(KINDS * CLASSES);
    private final AtomicIntegerArray asked = new AtomicIntegerArray(KINDS * CLASSES);

    boolean pays(PlanCandidate c, int start) {
        int at = at(c, start);
        int first = at(c, 0);
        int tries = tried.get(at);
        if (!ON || start == 0 || tries < FREE) {
            return true;
        }
        double here = (landed.get(at) + 1.0) / tries;
        double fresh = (landed.get(first) + 1.0) / Math.max(1, tried.get(first));
        return here >= SHARE * fresh || asked.incrementAndGet(at) % SELDOM == 0;
    }

    void tell(PlanCandidate c, int start, boolean ok) {
        int at = at(c, start);
        tried.incrementAndGet(at);
        if (ok) {
            landed.incrementAndGet(at);
        }
    }

    private static int at(PlanCandidate c, int start) {
        int kind = (c.held != null ? 2 : 0) + (c.grab != null ? 1 : 0);
        return kind * CLASSES + Math.min(start, CLASSES - 1);
    }
}

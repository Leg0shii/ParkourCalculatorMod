package de.legoshi.parkourcalc.core.routesearch;

import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLongArray;

final class PlanStarts {
    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.startShares"));
    private static final double[] MISSES = {0.001, 0.003, 0.01, 0.04};
    private static final int[] STARTS = {1, 2, 3, 8};
    private static final double[][] USUAL = {
            {0.86, 0.86, 0.84, 0.84, 0.25},
            {0.28, 0.24, 0.3, 0.12, 0.002},
            {0.02, 0.045, 0.006, 0.003, 0.0005},
            {0.005, 0.013, 0.005, 0.004, 0.004},
            {0.0005, 0.001, 0.0005, 0.0002, 0.0002}};
    private static final int KINDS = 8;
    private static final boolean CAUGHT = !"false".equals(System.getProperty("pkc.plan.caughtShares"));
    private static final double SURE = 100.0;
    private static final double WORTH = Double.parseDouble(System.getProperty("pkc.plan.startWorth", "0.01"));
    private static final int SELDOM = Integer.getInteger("pkc.plan.startSeldom", 32);
    private static final int FAR = 3;
    private static final double CLOSE = 0.03;
    private static final int FAR_FIRST = Integer.getInteger("pkc.plan.startFarFirst", 2);
    private static final int FAR_TRIES = Integer.getInteger("pkc.plan.startFarTries", 100);
    private static final int FAR_AGAIN = Integer.getInteger("pkc.plan.startFarAgain", 4096);
    private static final double USUAL_EFFORT = Double.parseDouble(System.getProperty("pkc.plan.usualEffort", "600"));
    private static final double MOST_PRICE = 1000.0;
    private static final int AGAIN = Integer.getInteger("pkc.plan.startAgain", 8);

    private final int size = KINDS * USUAL.length * USUAL[0].length;
    private final AtomicIntegerArray tried = new AtomicIntegerArray(size);
    private final AtomicIntegerArray landed = new AtomicIntegerArray(size);
    private final AtomicIntegerArray asked = new AtomicIntegerArray(size);
    private final AtomicLongArray spent = new AtomicLongArray(size);

    boolean pays(PlanCandidate c, int start) {
        if (!ON) {
            return true;
        }
        int missed = missClass(c);
        int at = at(c, start);
        if (missed == MISSES.length && c.starts() == 0) {
            return start == 0 && asked.getAndIncrement(at) % FAR_FIRST == 0;
        }
        if (start == 0) {
            return true;
        }
        double usual = USUAL[missed][startClass(start)];
        double share = (landed.get(at) + SURE * usual) / (tried.get(at) + SURE);
        double price = price(at);
        int every = missed >= FAR && c.nearest() > CLOSE && tried.get(at) >= FAR_TRIES ? FAR_AGAIN : start == 1 ? AGAIN : SELDOM;
        return share >= WORTH * price || asked.getAndIncrement(at) % (int) (every * price) == 0;
    }

    private double price(int at) {
        return PlanOdds.PRICED ? Math.max(1.0, Math.min(MOST_PRICE, (SURE * USUAL_EFFORT + spent.get(at)) / ((SURE + tried.get(at)) * USUAL_EFFORT))) : 1.0;
    }

    void tell(PlanCandidate c, int start, boolean ok, long effort) {
        int at = at(c, start);
        spent.addAndGet(at, effort);
        tried.incrementAndGet(at);
        if (ok) {
            landed.incrementAndGet(at);
        }
    }

    private static int missClass(PlanCandidate c) {
        int out = 0;
        while (out < MISSES.length && c.miss > MISSES[out]) {
            out++;
        }
        return out;
    }

    private static int startClass(int start) {
        int out = 0;
        while (out < STARTS.length && start >= STARTS[out]) {
            out++;
        }
        return out;
    }

    private static int at(PlanCandidate c, int start) {
        boolean caught = CAUGHT && start > 0 && c.touches.get() > 0;
        int kind = (c.held != null ? 2 : 0) + (c.grab != null ? 1 : 0) + (caught ? 4 : 0);
        return (kind * USUAL.length + missClass(c)) * USUAL[0].length + startClass(start);
    }
}

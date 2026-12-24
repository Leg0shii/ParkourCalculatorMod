package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

final class PlanSpares {

    private static final boolean CHECKS = Boolean.getBoolean("pkc.plan.checkSpares");
    private static final boolean SHARED = !"false".equals(System.getProperty("pkc.plan.sharedSpares"));
    private static final int LONGEST = 2048;
    private static final int MOST = 32;
    private static final int MOST_WORDS = 1 << 17;
    private static final int MOST_RESTING = 16;
    private static final Map<ThreadGroup, ArrayDeque<PlanSpares>> RESTING = new WeakHashMap<ThreadGroup, ArrayDeque<PlanSpares>>();

    private final PlanCells[][] spares = new PlanCells[LONGEST][];
    private final int[] counts = new int[LONGEST];
    private int words;
    private long[] scratch = new long[0];

    private PlanSpares() {
    }

    static PlanSpares take() {
        if (SHARED) {
            synchronized (RESTING) {
                ArrayDeque<PlanSpares> known = RESTING.get(Thread.currentThread().getThreadGroup());
                PlanSpares out = known == null ? null : known.pollFirst();
                if (out != null) {
                    return out;
                }
            }
        }
        return new PlanSpares();
    }

    static void drop() {
        synchronized (RESTING) {
            RESTING.clear();
        }
    }

    void rest() {
        if (SHARED) {
            synchronized (RESTING) {
                ArrayDeque<PlanSpares> known = RESTING.computeIfAbsent(Thread.currentThread().getThreadGroup(), k -> new ArrayDeque<PlanSpares>());
                if (known.size() < MOST_RESTING) {
                    known.addFirst(this);
                }
            }
        }
    }

    long[] scratch(int size) {
        if (scratch.length < size) {
            scratch = new long[size];
        }
        return scratch;
    }

    PlanCells cells(int low, int high, int west, int east) {
        int size = (high - low + 1) * (east - west + 1);
        if (size >= LONGEST || counts[size] == 0) {
            return new PlanCells(low, high, west, east);
        }
        int at = --counts[size];
        PlanCells out = spares[size][at];
        spares[size][at] = null;
        words -= size;
        out.low = low;
        out.high = high;
        out.west = west;
        out.east = east;
        out.speed = 0.0;
        out.spill = 0.0;
        out.lag = 0.0;
        out.height = 0.0;
        out.before = null;
        out.drift = null;
        return out;
    }

    PlanCells empty(int low, int high, int west, int east) {
        PlanCells out = cells(low, high, west, east);
        Arrays.fill(out.bits, 0L);
        return out;
    }

    PlanCells copy(PlanCells of) {
        PlanCells out = cells(of.low, of.high, of.west, of.east);
        System.arraycopy(of.bits, 0, out.bits, 0, of.bits.length);
        out.describe(of);
        return out;
    }

    void back(PlanCells cells) {
        int size = cells.bits.length;
        if (CHECKS) {
            cells.bits = null;
            return;
        }
        if (size >= LONGEST || words + size > MOST_WORDS) {
            return;
        }
        if (spares[size] == null) {
            spares[size] = new PlanCells[MOST];
        }
        if (counts[size] < MOST) {
            cells.before = null;
            cells.drift = null;
            spares[size][counts[size]++] = cells;
            words += size;
        }
    }
}

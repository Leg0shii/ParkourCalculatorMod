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
    private static final int LARGER = Integer.getInteger("pkc.plan.largerSpares", 8);
    private static final int MOST_WORDS = 1 << 17;
    private static final int MOST_RESTING = 16;
    private static final Map<ThreadGroup, ArrayDeque<PlanSpares>> RESTING = new WeakHashMap<ThreadGroup, ArrayDeque<PlanSpares>>();

    private final PlanCells[][] spares = new PlanCells[LONGEST][];
    private final int[] counts = new int[LONGEST];
    private int words;
    private long[] scratch = new long[0];

    private PlanSpares() {
    }

    private static int step(int size) {
        return Math.max(1, Integer.highestOneBit(size) >>> 3);
    }

    static int roomy(int size) {
        int step = step(size);
        return (size + step - 1) / step * step;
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
        int size = nearest(roomy((high - low + 1) * (east - west + 1)));
        if (size >= LONGEST || counts[size] == 0) {
            PlanCells out = new PlanCells(low, high, west, east, size);
            if (CHECKS) {
                Arrays.fill(out.bits, out.size(), size, -1L);
            }
            return out;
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

    private int nearest(int size) {
        if (size >= LONGEST || counts[size] != 0) {
            return size;
        }
        int larger = size;
        for (int i = 0; i < LARGER; i++) {
            larger += step(larger);
            if (larger >= LONGEST) {
                return size;
            }
            if (counts[larger] != 0) {
                return larger;
            }
        }
        return size;
    }

    PlanCells empty(int low, int high, int west, int east) {
        PlanCells out = cells(low, high, west, east);
        Arrays.fill(out.bits, 0, out.size(), 0L);
        return out;
    }

    PlanCells copy(PlanCells of) {
        PlanCells out = cells(of.low, of.high, of.west, of.east);
        System.arraycopy(of.bits, 0, out.bits, 0, of.size());
        out.describe(of);
        return out;
    }

    void back(PlanCells cells) {
        int size = cells.bits.length;
        size -= size % step(size);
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

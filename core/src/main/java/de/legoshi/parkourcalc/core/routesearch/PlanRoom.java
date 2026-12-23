package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedDeque;

final class PlanRoom {

    static final int SLOT_BITS = 9;

    static final class Stock {
        final PlanMap map;
        private final ConcurrentLinkedDeque<PlanRoom> free = new ConcurrentLinkedDeque<PlanRoom>();

        Stock(PlanMap map) {
            this.map = map;
        }

        PlanRoom take() {
            PlanRoom known = free.pollFirst();
            return known == null ? new PlanRoom(map) : known;
        }

        void back(PlanRoom room) {
            free.addFirst(room);
        }
    }

    final long[] scratch;
    final PlanQuickGrow grow;
    final long[][] frees = new long[1 << SLOT_BITS][];
    final double[] freeFrom = new double[1 << SLOT_BITS];
    final double[] freeTo = new double[1 << SLOT_BITS];
    final int[][] lands = new int[1 << SLOT_BITS][];
    final double[] landFrom = new double[1 << SLOT_BITS];
    final double[] landTo = new double[1 << SLOT_BITS];
    final double[] liftFrom = new double[1 << SLOT_BITS];
    final double[] liftTo = new double[1 << SLOT_BITS];
    final PlanLift[][] lifts = new PlanLift[1 << SLOT_BITS][];

    private static final boolean CHECKS = Boolean.getBoolean("pkc.plan.checkSpares");
    private static final int LONGEST = 2048;
    private static final int MOST = 32;

    private final PlanCells[][] spares = new PlanCells[LONGEST][];
    private final int[] counts = new int[LONGEST];

    private PlanRoom(PlanMap map) {
        scratch = new long[map.size()];
        grow = new PlanQuickGrow(map.rows, map.words, this);
    }

    PlanCells cells(int low, int high, int west, int east) {
        int size = (high - low + 1) * (east - west + 1);
        if (size >= LONGEST || counts[size] == 0) {
            return new PlanCells(low, high, west, east);
        }
        PlanCells out = spares[size][--counts[size]];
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
        if (size >= LONGEST) {
            return;
        }
        if (spares[size] == null) {
            spares[size] = new PlanCells[MOST];
        }
        if (counts[size] < MOST) {
            spares[size][counts[size]++] = cells;
        }
    }
}

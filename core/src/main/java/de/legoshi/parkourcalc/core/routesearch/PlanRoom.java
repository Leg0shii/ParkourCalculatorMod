package de.legoshi.parkourcalc.core.routesearch;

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
            PlanRoom out = known == null ? new PlanRoom(map) : known;
            out.open(map.size());
            return out;
        }

        void back(PlanRoom room) {
            room.close();
            free.addFirst(room);
        }
    }

    long[] scratch;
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

    private PlanSpares spares;

    private PlanRoom(PlanMap map) {
        grow = new PlanQuickGrow(map.rows, map.words, this);
    }

    private void open(int size) {
        spares = PlanSpares.take();
        scratch = spares.scratch(size);
    }

    private void close() {
        spares.rest();
        spares = null;
        scratch = null;
    }

    PlanCells cells(int low, int high, int west, int east) {
        return spares.cells(low, high, west, east);
    }

    PlanCells empty(int low, int high, int west, int east) {
        return spares.empty(low, high, west, east);
    }

    PlanCells copy(PlanCells of) {
        return spares.copy(of);
    }

    void back(PlanCells cells) {
        spares.back(cells);
    }
}

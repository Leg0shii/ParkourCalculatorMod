package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PlanAcross implements PlanReach.Landings {

    static final int TICKS_HELD = 7;

    static final class Catch {
        final long key;
        final PlanReach.Climb climb;
        final double height;
        long ticks;

        private Catch(long key, PlanReach.Climb climb, double height) {
            this.key = key;
            this.climb = climb;
            this.height = height;
        }
    }

    static final class Entry {
        private final int ladder;
        private final int most;
        private final PlanHangs hangs;
        private final PlanCells cells;
        private final int hash;

        private Entry(int ladder, int most, PlanHangs hangs, PlanCells cells) {
            this.ladder = ladder;
            this.most = most;
            this.hangs = hangs;
            this.cells = cells;
            this.hash = 31 * (31 * (31 * ladder + most) + System.identityHashCode(hangs)) + cells.hash();
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            Entry o = other instanceof Entry ? (Entry) other : null;
            return o != null && hash == o.hash && ladder == o.ladder && most == o.most && hangs == o.hangs && cells.same(o.cells);
        }
    }

    private static final int MOST = 4;
    private static final int MOST_TICKS = 60;
    private static final double SPARE = 0.25;
    private static final int[][] TICKS = new int[MOST + 1][MOST + 1];
    private static final double[] FALLEN = new double[MOST_TICKS + 1];

    static {
        for (int x = 0; x <= MOST; x++) {
            for (int z = 0; z <= MOST; z++) {
                TICKS[x][z] = over(Math.hypot(Math.max(0, x - 1), Math.max(0, z - 1)) - SPARE);
            }
        }
        double motion = PlanReach.CLIMB;
        for (int n = 1; n <= MOST_TICKS; n++) {
            FALLEN[n] = FALLEN[n - 1] + motion;
            motion = PlanReach.falling(motion);
        }
        for (int n = MOST_TICKS - 1; n >= 0; n--) {
            FALLEN[n] = Math.max(FALLEN[n], FALLEN[n + 1]);
        }
    }

    private final PlanMap map;
    private final PlanReach reach;
    private final Map<Long, Catch> caught = new LinkedHashMap<Long, Catch>();

    PlanAcross(PlanMap map) {
        this.map = map;
        this.reach = new PlanReach(map, this, false);
    }

    long work() {
        return reach.work();
    }

    List<Catch> catches(PlanReach.Leg leg, int ladder, PlanCells inside, double height, double motion, int left) {
        Entry entry = new Entry(ladder, Math.min(left, TICKS_HELD), map.hangs(height, motion), inside);
        List<Catch> known = map.acrossFrom().get(entry);
        if (known == null) {
            caught.clear();
            reach.catches(leg, ladder, inside, height, motion, entry.most);
            known = new ArrayList<Catch>(caught.values());
            map.acrossFrom().put(entry, known);
        }
        return known;
    }

    @Override
    public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
        caught.computeIfAbsent(PlanClimbs.key(climb), k -> new Catch(k, climb, map.ladders[climb.ladder].inside(PlanReach.height(climb.height, map.lowest)))).ticks |= 1L << climb.touch;
        return false;
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
    }

    private static int over(double gap) {
        double speed = PlanReach.SLIDE * Math.sqrt(2.0);
        double gone = 0.0;
        for (int n = 1; n <= MOST_TICKS; n++) {
            gone += speed + PlanReach.AIR_PUSH;
            speed = (speed + PlanReach.AIR_PUSH) * PlanReach.DRAG;
            if (gone >= gap) {
                return n;
            }
        }
        return PlanMap.NONE;
    }

    static int ticks(PlanLadder from, PlanLadder to) {
        int x = Math.abs(from.x - to.x);
        int z = Math.abs(from.z - to.z);
        return x > MOST || z > MOST ? PlanMap.NONE : TICKS[x][z];
    }

    static double fallen(int ticks) {
        return FALLEN[ticks];
    }
}

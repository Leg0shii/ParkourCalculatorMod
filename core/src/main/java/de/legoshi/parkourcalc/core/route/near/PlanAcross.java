package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.Far;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;

final class PlanAcross {

    static final int TICKS_HELD = 7;

    static final class Catches {
        final int ladder;
        private final int[] places;
        private final long[] ticks;

        private Catches(int ladder, int[] places, long[] ticks) {
            this.ladder = ladder;
            this.places = places;
            this.ticks = ticks;
        }

        void addLater(long[] to, int later, int limit) {
            long allowed = PlanTicks.upTo(limit - later);
            for (int i = 0; i < places.length; i++) {
                PlanTicks.addLater(to, places[i] * PlanTicks.WORDS, ticks[i] & allowed, later);
            }
        }
    }

    static final class Held {
        private final PlanMap map;
        private final int ladder;
        private final PlanHangs hangs;
        private final long[][] free = new long[TICKS_HELD + 1][];
        private final Catches[] known = new Catches[2 << TICKS_HELD];
        private int spanned = 1;

        Held(PlanMap map, int ladder, PlanHangs hangs) {
            this.map = map;
            this.ladder = ladder;
            this.hangs = hangs;
            for (int n = 1; n <= TICKS_HELD; n++) {
                double high = hangs.lowest(n) + WindowScene.BODY;
                free[n] = high - hangs.height > PlanReach.SAME ? map.free(hangs.height, high) : null;
                for (PlanHangs.Way way : hangs.apart(n, map.zero)) {
                    spanned |= map.ladders[ladder].spans(way.height) ? 1 << n : 0;
                }
            }
        }

        private synchronized Catches at(int ticks) {
            if (known[ticks] == null) {
                TreeMap<Integer, Long> found = new TreeMap<Integer, Long>();
                for (int n = 0; n <= TICKS_HELD; n++) {
                    for (PlanHangs.Way way : (ticks >> n & 1) != 0 ? hangs.apart(n, map.zero) : Collections.<PlanHangs.Way>emptyList()) {
                        if (map.ladders[ladder].spans(way.height)) {
                            found.merge(place(map, ladder, way.height), 1L << n, (a, b) -> a | b);
                        }
                    }
                }
                known[ticks] = new Catches(ladder, found.keySet().stream().mapToInt(i -> i).toArray(), found.values().stream().mapToLong(i -> i).toArray());
            }
            return known[ticks];
        }
    }

    static final class Hover {
        private static final long[][] NO_OPEN = new long[0][];
        private static final Hover[] NO_NEXT = new Hover[0];
        private final int ladder;
        private final PlanCells cells;
        private final boolean touches;
        private long[][] open = NO_OPEN;
        private Hover[] next = NO_NEXT;
        private final int hash;

        private Hover(int ladder, PlanCells cells, boolean touches) {
            this.ladder = ladder;
            this.cells = cells;
            this.touches = touches;
            this.hash = cells == null ? 0 : 31 * ladder + cells.hash();
        }

        private synchronized Hover after(PlanReach reach, long[] free, double height) {
            int size = open.length;
            for (int i = 0; i < size; i++) {
                if (open[i] == free) {
                    return next[i];
                }
            }
            PlanCells moved = reach.hovered(cells, free, height);
            open = Arrays.copyOf(open, size + 1);
            next = Arrays.copyOf(next, size + 1);
            open[size] = free;
            next[size] = new Hover(ladder, reach.on(moved, reach.map.columns[ladder]), touches(reach, moved, ladder));
            reach.back(moved);
            return next[size];
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            Hover o = other instanceof Hover ? (Hover) other : null;
            return o != null && hash == o.hash && ladder == o.ladder && cells.same(o.cells);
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
                TICKS[x][z] = over(Far.of(Math.max(0, x - 1), Math.max(0, z - 1)) - SPARE);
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

    PlanAcross(PlanMap map) {
        this.map = map;
        this.reach = new PlanReach(map, null, false);
    }

    long work() {
        return reach.work();
    }

    void idle() {
        reach.idle();
    }

    private static boolean touches(PlanReach reach, PlanCells cells, int ladder) {
        PlanCells touching = reach.on(cells, reach.map.strips[ladder]);
        reach.back(touching);
        return touching != null;
    }

    Hover hover(int ladder, PlanCells inside) {
        Hover fresh = new Hover(ladder, inside, touches(reach, inside, ladder));
        Hover known = map.hovers().putIfAbsent(fresh, fresh);
        inside.leads |= known == null;
        return known == null ? fresh : known;
    }

    Catches catches(Hover from, double height, double motion, int left) {
        Held held = map.hangs(height, motion).held(map, from.ladder);
        int wanted = held.spanned & (2 << Math.min(left, TICKS_HELD)) - 1;
        int ticks = from.touches ? 1 : 0;
        Hover at = from;
        for (int n = 1; wanted >> n != 0 && at.cells != null; n++) {
            at = at.after(reach, held.free[n], height);
            ticks |= at.touches ? 1 << n & wanted : 0;
        }
        return held.at(ticks);
    }

    static int places(PlanMap map, int ladder) {
        return place(map, ladder, map.ladders[ladder].high + 1) + 2;
    }

    static int height(PlanMap map, int ladder, int place) {
        return PlanReach.roughly(map.ladders[ladder].low, map) + (place - 1) * PlanReach.grain(map);
    }

    private static int place(PlanMap map, int ladder, double height) {
        return (PlanReach.roughly(height, map) - PlanReach.roughly(map.ladders[ladder].low, map)) / PlanReach.grain(map) + 1;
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

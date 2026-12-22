package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PlanFalls {

    static final class Fall {
        private final PlanReach.Leg leg;
        private final PlanCells cells;
        private final int tick;
        private final double height;
        private final double motion;
        private final PlanReach.Landings to;
        private final PlanReach by;
        private final int pool;
        private final List<Dive> dives = new ArrayList<Dive>();
        private final int hash;

        Fall(PlanReach by, PlanReach.Leg leg, PlanCells cells, int tick, double height, double motion, PlanReach.Landings to) {
            this.by = by;
            this.motion = motion;
            this.pool = by.map.ladders[leg.climb.ladder].pool;
            this.leg = leg;
            this.cells = cells;
            this.tick = tick;
            this.height = height;
            this.to = to;
            this.hash = Arrays.asList(cells.low, cells.high, cells.west, cells.east, cells.speed, cells.spill, cells.lag, cells.drift, motion, pool, Arrays.hashCode(cells.bits)).hashCode();
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Fall) || ((Fall) other).hash != hash) {
                return false;
            }
            Fall o = (Fall) other;
            PlanCells a = cells;
            PlanCells b = o.cells;
            return motion == o.motion && pool == o.pool && (a == b || a.low == b.low && a.high == b.high && a.west == b.west && a.east == b.east && a.speed == b.speed && a.spill == b.spill && a.lag == b.lag
                    && a.drift == b.drift && Arrays.equals(a.bits, b.bits));
        }

        void dive(int limit) {
            for (Dive d : dives) {
                by.swim(leg, d.pool, d.cells, d.reached, d.tick, d.height, d.motion, limit);
            }
        }
    }

    private static final class Dive {
        final int pool;
        final PlanCells cells;
        final boolean[] reached;
        final int tick;
        final double height;
        final double motion;

        Dive(int pool, PlanCells cells, boolean[] reached, int tick, double height, double motion) {
            this.pool = pool;
            this.cells = cells;
            this.reached = reached;
            this.tick = tick;
            this.height = height;
            this.motion = motion;
        }
    }

    private final PlanMap map;
    private final PlanReach reach;
    private final PlanReach catcher;
    private final List<PlanReach.Climb> caught = new ArrayList<PlanReach.Climb>();
    private final int limit;
    private List<Fall> falls;

    PlanFalls(PlanMap map, int limit) {
        this.map = map;
        this.limit = limit;
        this.reach = new PlanReach(map, null, false);
        this.catcher = new PlanReach(map, new PlanReach.Landings() {
            @Override
            public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
                caught.add(climb);
                return false;
            }

            @Override
            public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            }
        }, false);
    }

    long work() {
        return reach.work() + catcher.work();
    }

    static List<List<Fall>> alike(List<Fall> falls) {
        Map<Fall, List<Fall>> out = new LinkedHashMap<Fall, List<Fall>>();
        for (Fall fall : falls) {
            out.computeIfAbsent(fall, k -> new ArrayList<Fall>()).add(fall);
        }
        return new ArrayList<List<Fall>>(out.values());
    }

    void fall(List<Fall> alike) {
        falls = alike;
        falls.sort(Comparator.comparingDouble(f -> f.height));
        double[] y = new double[falls.size()];
        for (int i = 0; i < y.length; i++) {
            y[i] = falls.get(i).height;
        }
        fall(0, y.length, y, falls.get(0).cells, 0, falls.get(0).motion, false);
    }

    private void fall(int from, int to, double[] y, PlanCells start, int ticks, double motion, boolean bumped) {
        PlanCells cells = start;
        double vy = motion;
        int first = from;
        for (int n = ticks; cells != null; n++) {
            while (first < to && (!lasts(falls.get(first), y[first], vy) || falls.get(first).tick + n >= limit && to - first == 1)) {
                first++;
            }
            if (first == to) {
                return;
            }
            vy = PlanReach.settled(vy);
            int alike = alike(y, first, to, vy);
            if (alike < to) {
                for (int at = first; at < to; at = alike) {
                    alike = alike(y, at, to, vy);
                    fall(at, alike, y, cells, n, vy, bumped);
                }
                return;
            }
            if (reach.meetsLadder(falls.get(first).leg, cells, y[first], y[to - 1])) {
                hold(first, to, y, cells, n, vy);
            }
            cells = dive(first, to, y, cells, n, vy);
            if (cells == null) {
                return;
            }
            cells = step(first, to, y, cells, n, vy, bumped);
            for (int i = first; i < to; i++) {
                y[i] += vy;
            }
            vy = PlanReach.falling(vy);
        }
    }

    private void hold(int from, int to, double[] y, PlanCells cells, int ticks, double vy) {
        for (int at = from; at < to; ) {
            int same = PlanReach.roughly(y[at], map);
            int end = at + 1;
            while (end < to && PlanReach.roughly(y[end], map) == same) {
                end++;
            }
            caught.clear();
            catcher.caught(falls.get(at).leg, cells, ticks, PlanReach.rough(y[at], map), vy, limit);
            for (PlanReach.Climb climb : caught) {
                for (int i = at; i < end; i++) {
                    if (falls.get(i).tick + climb.touch <= limit) {
                        falls.get(i).to.catches(climb, falls.get(i).tick + climb.touch);
                    }
                }
            }
            at = end;
        }
    }

    private boolean lasts(Fall fall, double y, double vy) {
        return vy > 0.0 || y >= reach.deepest(fall.leg);
    }

    private boolean same(double y, double other, double vy) {
        for (PlanPool pool : map.pools) {
            if (pool.side(y) != pool.side(other)) {
                return false;
            }
        }
        return map.sameStep(y, other, vy);
    }

    private PlanCells dive(int from, int to, double[] y, PlanCells cells, int ticks, double vy) {
        PlanCells left = cells;
        for (int i = 0; i < map.pools.length; i++) {
            PlanPool pool = map.pools[i];
            PlanCells inside = i == falls.get(from).pool || !pool.spans(y[from]) ? null : reach.within(cells, pool.outer);
            if (inside == null) {
                continue;
            }
            boolean[] reached = reach.reached(i, inside, y[from]);
            for (int k = from; k < to; k++) {
                Fall fall = falls.get(k);
                if (fall.tick + ticks < limit) {
                    fall.dives.add(new Dive(i, inside, reached, fall.tick + ticks, y[k], vy));
                }
            }
            left = reach.without(left, pool.inner);
        }
        return left;
    }

    private int alike(double[] y, int from, int to, double vy) {
        if (same(y[from], y[to - 1], vy)) {
            return to;
        }
        int same = from;
        int other = to - 1;
        while (other - same > 1) {
            int middle = (same + other) >>> 1;
            if (same(y[from], y[middle], vy)) {
                same = middle;
            } else {
                other = middle;
            }
        }
        return other;
    }

    private PlanCells step(int from, int to, double[] y, PlanCells cells, int ticks, double vy, boolean bumped) {
        double here = y[from];
        double next = here + vy;
        double distance = cells.speed + PlanReach.AIR_PUSH;
        double speed = distance * PlanReach.DRAG;
        PlanCells open;
        if (vy > 0.0) {
            for (double feet : bumped ? new double[0] : map.ceilingsBetween(here, next)) {
                PlanCells below = reach.under(cells, here, feet);
                if (below != null) {
                    double[] under = new double[y.length];
                    Arrays.fill(under, from, to, feet);
                    fall(from, to, under, reach.travelled(below, distance, speed, feet, feet, feet + WindowScene.BODY), ticks + 1, PlanReach.RESTING, true);
                }
            }
            open = reach.within(cells, map.free(here, next + WindowScene.BODY));
        } else {
            for (int s : map.landings(here, next, false)) {
                PlanCells out = reach.landing(cells, s, here, distance, speed);
                if (out != null) {
                    land(from, to, s, ticks + 1, out, map.surfaces[s].bouncy ? PlanReach.bounce(vy) : 0.0);
                }
            }
            for (PlanLift lift : bumped ? new PlanLift[0] : map.liftsBetween(here, next)) {
                PlanCells out = PlanLift.forward(reach, lift, cells, here, distance, speed);
                if (out != null) {
                    land(from, to, lift.onto, ticks + 1, out, 0.0);
                }
            }
            open = reach.within(cells, map.free(next, here + WindowScene.BODY));
        }
        return open == null ? null : reach.travelled(open, distance, speed, next, next, next + WindowScene.BODY);
    }

    private void land(int from, int to, int surface, int ticks, PlanCells cells, double bounce) {
        for (int i = from; i < to; i++) {
            Fall fall = falls.get(i);
            if (fall.tick + ticks <= limit && !fall.leg.climb.across) {
                fall.to.land(fall.leg, surface, fall.tick + ticks, cells.copy(), bounce);
            }
        }
    }
}

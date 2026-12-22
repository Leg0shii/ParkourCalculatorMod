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
        private final PlanReach.Landings to;
        private final int hash;

        Fall(PlanReach.Leg leg, PlanCells cells, int tick, double height, PlanReach.Landings to) {
            this.leg = leg;
            this.cells = cells;
            this.tick = tick;
            this.height = height;
            this.to = to;
            this.hash = Arrays.asList(cells.low, cells.high, cells.west, cells.east, cells.speed, cells.spill, cells.drift, Arrays.hashCode(cells.bits)).hashCode();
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
            PlanCells a = cells;
            PlanCells b = ((Fall) other).cells;
            return a == b || a.low == b.low && a.high == b.high && a.west == b.west && a.east == b.east && a.speed == b.speed && a.spill == b.spill
                    && a.drift == b.drift && Arrays.equals(a.bits, b.bits);
        }
    }

    private final PlanMap map;
    private final PlanReach reach;
    private final int limit;
    private List<Fall> falls;

    PlanFalls(PlanMap map, int limit) {
        this.map = map;
        this.limit = limit;
        this.reach = new PlanReach(map, null, false);
    }

    long work() {
        return reach.work();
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
        fall(0, y.length, y, falls.get(0).cells, 0, PlanReach.CLIMB, false);
    }

    private void fall(int from, int to, double[] y, PlanCells start, int ticks, double motion, boolean bumped) {
        PlanCells cells = start;
        double vy = motion;
        int first = from;
        for (int n = ticks; cells != null; n++) {
            while (first < to && (!lasts(y[first], vy) || falls.get(first).tick + n >= limit && to - first == 1)) {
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
            cells = step(first, to, y, cells, n, vy, bumped);
            for (int i = first; i < to; i++) {
                y[i] += vy;
            }
            vy = PlanReach.falling(vy);
        }
    }

    private boolean lasts(double y, double vy) {
        return vy > 0.0 || y >= map.lowest - PlanReach.DEPTH;
    }

    private int alike(double[] y, int from, int to, double vy) {
        if (map.sameStep(y[from], y[to - 1], vy)) {
            return to;
        }
        int same = from;
        int other = to - 1;
        while (other - same > 1) {
            int middle = (same + other) >>> 1;
            if (map.sameStep(y[from], y[middle], vy)) {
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
            if (fall.tick + ticks <= limit) {
                fall.to.land(fall.leg, surface, fall.tick + ticks, cells.copy(), bounce);
            }
        }
    }
}

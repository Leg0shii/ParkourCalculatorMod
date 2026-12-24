package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class RouteOrderCorners {

    private static final int[] SHIFTS = {1, -1, 2, -2};
    private static final int[] NEXT = {1, -1};
    private static final int CROSSING = RouteOrderDual.SIDES;

    private final List<RouteOrderLabel> chain;
    private final List<List<RouteOrderLabel.Turn>> spread = new ArrayList<List<RouteOrderLabel.Turn>>();
    private final Map<Integer, Map<Spot, Integer>> sides = new HashMap<Integer, Map<Spot, Integer>>();

    private RouteOrderCorners(RouteOrderFlight.Scene scene, RouteOrderLabel end) {
        chain = end.chain();
        for (RouteOrderLabel to : chain) {
            List<RouteOrderLabel.Turn> turns = scene.spread(to.turns);
            spread.add(turns);
            for (RouteOrderLabel.Turn turn : turns) {
                if (turn.side < CROSSING) {
                    sides.computeIfAbsent(to.leaves() + turn.tick, t -> new HashMap<Spot, Integer>()).put(new Spot(turn.block, 0, false), turn.side);
                }
            }
        }
    }

    private static final class Spot {
        private final double[] block;
        private final int tick;
        private final boolean crosses;
        private final int hash;

        private Spot(double[] block, int tick, boolean crosses) {
            this.block = block;
            this.tick = tick;
            this.crosses = crosses;
            this.hash = 31 * (31 * Arrays.hashCode(block) + tick) + (crosses ? 1 : 0);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            Spot other = o instanceof Spot ? (Spot) o : null;
            return other != null && other.tick == tick && other.crosses == crosses && (other.block == block || Arrays.equals(other.block, block));
        }
    }

    static List<RouteOrderLabel> moved(RouteOrderFlight.Scene scene, RouteOrderLabel label, int most) {
        RouteOrderLabel end = label.settled();
        RouteOrderCorners corners = new RouteOrderCorners(scene, end);
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        Set<Map<Spot, Integer>> made = new HashSet<Map<Spot, Integer>>();
        for (int[] load : label.loads.length > most ? Arrays.copyOf(label.loads, most) : label.loads) {
            if (load[2] > 0) {
                corners.adds(load[0], load[2] == 1 ? RouteOrderFlight.LATE : RouteOrderFlight.SLOWS + load[2] - 2, out);
                continue;
            }
            if (BRAKES) {
                corners.brakes(label.rows, load[0], load[1], out);
            }
            for (int shift : most < label.loads.length ? NEXT : SHIFTS) {
                for (int way = 0; way < 2; way++) {
                    corners.move(load[0], load[1], shift, way == 0, made, out);
                }
            }
        }
        return out;
    }

    private static final boolean BRAKES = !"false".equals(System.getProperty("pkc.order.brakes"));

    private void brakes(List<List<RouteOrderLabel.Turn>> rows, int tick, int side, List<RouteOrderLabel> out) {
        double[] block = null;
        for (int i = 0; rows != null && i < rows.size() && block == null; i++) {
            for (RouteOrderLabel.Turn turn : rows.get(i)) {
                block = turn.side == side && chain.get(i).leaves() + turn.tick == tick ? turn.block : block;
            }
        }
        RouteOrderLabel at = chain.get(0).before;
        boolean brakes = false;
        for (RouteOrderLabel to : chain) {
            RouteOrderLabel next = copy(at, to);
            next.turns = to.turns;
            int t = tick - to.leaves();
            if (block != null && t > 0 && tick <= to.tick && to.bumps.stream().noneMatch(bump -> bump.tick == t && bump.side < 2 == side < 2)) {
                next.bumps = new ArrayList<RouteOrderLabel.Bump>(to.bumps);
                next.bumps.add(new RouteOrderLabel.Bump(t, side, RouteOrderFlight.face(block, side)));
                brakes = true;
            }
            at = next;
        }
        if (brakes) {
            out.add(at);
        }
    }

    private void adds(int tick, int side, List<RouteOrderLabel> out) {
        RouteOrderLabel at = chain.get(0).before;
        for (RouteOrderLabel to : chain) {
            RouteOrderLabel next = copy(at, to);
            if (tick >= to.before.tick && tick < (side == RouteOrderFlight.LATE ? to.leaves() : to.tick)) {
                next.turns = new ArrayList<RouteOrderLabel.Turn>(to.turns);
                next.turns.add(new RouteOrderLabel.Turn(tick - to.leaves(), new double[6], side));
            }
            at = next;
        }
        out.add(at);
    }

    private static RouteOrderLabel copy(RouteOrderLabel at, RouteOrderLabel to) {
        RouteOrderLabel next = new RouteOrderLabel(at, to.surface, to.tick, to.run, to.leg, to.cells, to.bounce, to.ends).like(to);
        next.node = to.node;
        next.left = to.left;
        return next;
    }

    private void move(int tick, int side, int shift, boolean early, Set<Map<Spot, Integer>> made, List<RouteOrderLabel> out) {
        Map<Spot, Integer> here = sides.get(tick);
        Map<Spot, Integer> there = sides.get(tick + shift);
        if (here == null || there == null) {
            return;
        }
        Map<Spot, Integer> changes = changes(here, there, tick, side, shift, early);
        if (changes.isEmpty() || !made.add(changes)) {
            return;
        }
        int first = Math.min(tick, tick + shift);
        int last = Math.max(tick, tick + shift) + 1;
        RouteOrderLabel at = chain.get(0).before;
        for (int i = 0; i < chain.size(); i++) {
            RouteOrderLabel to = chain.get(i);
            RouteOrderLabel next = copy(at, to);
            next.turns = changed(spread.get(i), first - to.leaves(), last - to.leaves(), to.leaves(), changes);
            at = next;
        }
        out.add(at);
    }

    private static Map<Spot, Integer> changes(Map<Spot, Integer> here, Map<Spot, Integer> there, int tick, int side, int shift, boolean early) {
        int step = Integer.signum(shift);
        Map<Spot, Integer> changes = new HashMap<Spot, Integer>();
        for (Map.Entry<Spot, Integer> e : here.entrySet()) {
            Integer other = e.getValue() == side ? there.get(e.getKey()) : null;
            if (other == null || other == side) {
                continue;
            }
            double[] block = e.getKey().block;
            for (int t = tick; t != tick + shift; t += step) {
                changes.put(new Spot(block, t, false), other);
                changes.put(new Spot(block, step > 0 ? t + 1 : t, true), CROSSING + other);
            }
            changes.put(new Spot(block, step > 0 ? tick : tick + 1, true), CROSSING + (early ? other : side));
        }
        return changes;
    }

    private static List<RouteOrderLabel.Turn> changed(List<RouteOrderLabel.Turn> turns, int first, int last, int leaves, Map<Spot, Integer> changes) {
        List<RouteOrderLabel.Turn> out = turns;
        for (int i = 0; i < turns.size(); i++) {
            RouteOrderLabel.Turn turn = turns.get(i);
            if (turn.tick < first || turn.tick > last || turn.side >= 2 * CROSSING) {
                continue;
            }
            Integer now = changes.get(new Spot(turn.block, leaves + turn.tick, turn.side >= CROSSING));
            if (now != null) {
                out = out == turns ? new ArrayList<RouteOrderLabel.Turn>(turns) : out;
                out.set(i, new RouteOrderLabel.Turn(turn.tick, turn.block, now));
            }
        }
        return out;
    }
}

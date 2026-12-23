package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class RouteOrderCorners {

    private static final int[] SHIFTS = {1, -1, 2, -2};
    private static final int[] NEXT = {1, -1};
    private static final int CROSSING = RouteOrderDual.SIDES;

    private final RouteOrderFlight.Scene scene;
    private final List<RouteOrderLabel> chain;
    private final Map<Integer, Map<List<Double>, Integer>> sides = new HashMap<Integer, Map<List<Double>, Integer>>();
    private final Map<Integer, Map<List<Double>, Integer>> crossings = new HashMap<Integer, Map<List<Double>, Integer>>();

    private RouteOrderCorners(RouteOrderFlight.Scene scene, RouteOrderLabel end) {
        this.scene = scene;
        chain = end.chain();
        for (RouteOrderLabel to : chain) {
            for (RouteOrderLabel.Turn turn : scene.spread(to.turns)) {
                if (turn.side < 2 * CROSSING) {
                    (turn.side < CROSSING ? sides : crossings).computeIfAbsent(to.leaves() + turn.tick, t -> new HashMap<List<Double>, Integer>()).put(key(turn.block), turn.side);
                }
            }
        }
    }

    private static List<Double> key(double[] block) {
        return Arrays.stream(block).boxed().collect(Collectors.toList());
    }

    static List<RouteOrderLabel> moved(RouteOrderFlight.Scene scene, RouteOrderLabel label, int most) {
        RouteOrderLabel end = label.settled();
        RouteOrderCorners corners = new RouteOrderCorners(scene, end);
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        Set<List<Object>> made = new HashSet<List<Object>>();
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

    private void move(int tick, int side, int shift, boolean early, Set<List<Object>> made, List<RouteOrderLabel> out) {
        Map<List<Double>, Integer> here = sides.get(tick);
        Map<List<Double>, Integer> there = sides.get(tick + shift);
        if (here == null || there == null) {
            return;
        }
        int step = Integer.signum(shift);
        Map<List<Object>, Integer> changes = new HashMap<List<Object>, Integer>();
        for (Map.Entry<List<Double>, Integer> e : here.entrySet()) {
            Integer other = there.get(e.getKey());
            if (e.getValue() != side || other == null || other == side) {
                continue;
            }
            for (int t = tick; t != tick + shift; t += step) {
                changes.put(Arrays.<Object>asList(t, e.getKey(), false), other);
                changes.put(Arrays.<Object>asList(step > 0 ? t + 1 : t, e.getKey(), true), CROSSING + other);
            }
            changes.put(Arrays.<Object>asList(step > 0 ? tick : tick + 1, e.getKey(), true), CROSSING + (early ? other : side));
        }
        List<Object> key = new ArrayList<Object>();
        changes.entrySet().stream().map(Object::toString).sorted().forEach(key::add);
        if (changes.isEmpty() || !made.add(key)) {
            return;
        }
        RouteOrderLabel at = chain.get(0).before;
        for (RouteOrderLabel to : chain) {
            RouteOrderLabel next = copy(at, to);
            next.turns = scene.spread(to.turns).stream().map(turn -> changed(turn, to.leaves(), changes)).collect(Collectors.toList());
            at = next;
        }
        out.add(at);
    }

    private static RouteOrderLabel.Turn changed(RouteOrderLabel.Turn turn, int leaves, Map<List<Object>, Integer> changes) {
        Integer now = turn.side >= 2 * CROSSING ? null : changes.get(Arrays.<Object>asList(leaves + turn.tick, key(turn.block), turn.side >= CROSSING));
        return now == null ? turn : new RouteOrderLabel.Turn(turn.tick, turn.block, now);
    }
}

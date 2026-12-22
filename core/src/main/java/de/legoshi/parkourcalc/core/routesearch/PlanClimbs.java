package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

final class PlanClimbs {

    interface Arrival {
        void at(Node node, long[] ticks);
    }

    static final class Node {
        final int id;
        final int ladder;
        final int height;
        private final Map<Node, long[]> next = new LinkedHashMap<Node, long[]>();
        private final Map<Integer, long[]> drops = new LinkedHashMap<Integer, long[]>();
        private final List<Node> before = new ArrayList<Node>();

        private Node(int id, PlanReach.Climb climb) {
            this.id = id;
            this.ladder = climb.ladder;
            this.height = climb.height;
        }
    }

    private static final class Reach {
        final int size;
        final long[][] ticks;

        Reach(int size, long[][] ticks) {
            this.size = size;
            this.ticks = ticks;
        }
    }

    private final int surfaces;
    private final Map<List<Integer>, Node> nodes = new HashMap<List<Integer>, Node>();
    private final List<Node> all = new ArrayList<Node>();
    private final Map<Integer, Map<Node, long[]>> grabs = new HashMap<Integer, Map<Node, long[]>>();
    private final Map<PlanCells[][], Reach> reaches = new WeakHashMap<PlanCells[][], Reach>();
    private volatile int size;

    PlanClimbs(int surfaces) {
        this.surfaces = surfaces;
    }

    int size() {
        return size;
    }

    synchronized Node node(PlanReach.Climb climb) {
        return nodes.computeIfAbsent(Arrays.asList(climb.ladder, climb.height), k -> {
            Node made = new Node(all.size(), climb);
            all.add(made);
            return made;
        });
    }

    synchronized void grabbed(PlanReach.Leg leg, PlanReach.Climb climb) {
        if (leg.from >= 0) {
            add(grabs.computeIfAbsent(leg.from, k -> new LinkedHashMap<Node, long[]>()), node(climb), climb.touch - leg.leave);
        }
    }

    synchronized void landed(PlanReach.Climb climb, int surface, int tick) {
        add(node(climb).drops, surface, tick - climb.touch);
    }

    synchronized void chained(PlanReach.Climb climb, PlanReach.Climb next) {
        Node from = node(climb);
        Node to = node(next);
        if (!from.next.containsKey(to)) {
            to.before.add(from);
        }
        add(from.next, to, next.touch - climb.touch);
    }

    private <K> void add(Map<K, long[]> to, K key, int ticks) {
        long[] bits = to.computeIfAbsent(key, k -> PlanTicks.none());
        if (!PlanTicks.has(bits, ticks)) {
            PlanTicks.set(bits, ticks);
            size++;
        }
    }

    private static void addAll(long[] to, long[] delays, long[] ticks) {
        for (int d = PlanTicks.next(delays, 0); d >= 0; d = PlanTicks.next(delays, d + 1)) {
            PlanTicks.addLater(to, ticks, d);
        }
    }

    static void spread(Map<Node, long[]> known, Node start, long[] ticks, Arrival arrival) {
        Map<Node, long[]> open = new LinkedHashMap<Node, long[]>();
        open.put(start, ticks);
        while (!open.isEmpty()) {
            Node node = open.keySet().iterator().next();
            long[] fresh = PlanTicks.news(open.remove(node), known.computeIfAbsent(node, k -> PlanTicks.none()));
            if (fresh == null) {
                continue;
            }
            arrival.at(node, fresh);
            for (Map.Entry<Node, long[]> e : node.next.entrySet()) {
                addAll(open.computeIfAbsent(e.getKey(), k -> PlanTicks.none()), e.getValue(), fresh);
            }
        }
    }

    synchronized boolean arrives(PlanReach.Climb climb, PlanCells[][] remaining, int target) {
        Node node = nodes.get(Arrays.asList(climb.ladder, climb.height));
        return node != null && PlanTicks.has(reach(remaining).ticks[node.id], target - climb.touch);
    }

    private Reach reach(PlanCells[][] remaining) {
        Reach reach = reaches.get(remaining);
        if (reach == null || reach.size != size) {
            reach = new Reach(size, backward(remaining));
            reaches.put(remaining, reach);
        }
        return reach;
    }

    synchronized int[] latest(PlanCells[][] remaining, int target, int ladders) {
        int[] out = new int[ladders];
        Arrays.fill(out, -1);
        Reach reach = reach(remaining);
        for (Node node : all) {
            int left = PlanTicks.next(reach.ticks[node.id], 0);
            out[node.ladder] = left < 0 ? out[node.ladder] : Math.max(out[node.ladder], target - left);
        }
        return out;
    }

    private long[][] backward(PlanCells[][] remaining) {
        long[][] out = new long[all.size()][];
        Deque<Node> open = new ArrayDeque<Node>();
        boolean[] waiting = new boolean[out.length];
        long[][] standing = new long[surfaces][];
        for (int s = 0; s < surfaces; s++) {
            standing[s] = PlanTicks.none();
            for (int left = 0; left < remaining.length; left++) {
                if (remaining[left][s] != null) {
                    PlanTicks.set(standing[s], left);
                }
            }
        }
        for (Node node : all) {
            out[node.id] = PlanTicks.none();
            for (Map.Entry<Integer, long[]> e : node.drops.entrySet()) {
                addAll(out[node.id], e.getValue(), standing[e.getKey()]);
            }
            if (PlanTicks.next(out[node.id], 0) >= 0) {
                open.add(node);
                waiting[node.id] = true;
            }
        }
        while (!open.isEmpty()) {
            Node node = open.poll();
            waiting[node.id] = false;
            for (Node from : node.before) {
                long[] ticks = out[from.id].clone();
                addAll(ticks, from.next.get(node), out[node.id]);
                if (PlanTicks.news(ticks, out[from.id]) != null && !waiting[from.id]) {
                    open.add(from);
                    waiting[from.id] = true;
                }
            }
        }
        return out;
    }

    synchronized BitSet[][] durations() {
        BitSet[][] out = new BitSet[surfaces][surfaces];
        for (Map.Entry<Integer, Map<Node, long[]>> at : grabs.entrySet()) {
            Map<Node, long[]> known = new HashMap<Node, long[]>();
            long[][] lands = new long[surfaces][];
            for (Map.Entry<Node, long[]> grab : at.getValue().entrySet()) {
                spread(known, grab.getKey(), grab.getValue().clone(), (node, ticks) -> {
                    for (Map.Entry<Integer, long[]> drop : node.drops.entrySet()) {
                        int to = drop.getKey();
                        lands[to] = lands[to] == null ? PlanTicks.none() : lands[to];
                        addAll(lands[to], drop.getValue(), ticks);
                    }
                });
            }
            for (int s = 0; s < surfaces; s++) {
                out[at.getKey()][s] = lands[s] == null ? null : BitSet.valueOf(lands[s]);
            }
        }
        return out;
    }
}

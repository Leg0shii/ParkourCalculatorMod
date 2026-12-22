package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

final class PlanClimbs {

    static final class Node {
        final int id;
        final int ladder;
        final int height;
        final boolean wet;
        double exact = Double.NaN;
        private final Map<Node, long[]> next = new HashMap<Node, long[]>();
        private Node[] links = new Node[4];
        private long[][] delays = new long[4][];
        private int count;
        private int[] fallsOn = new int[2];
        private long[][] fallTicks = new long[2][];
        private int falls;

        private Node(int id, PlanReach.Climb climb, boolean wet) {
            this.wet = wet;
            this.id = id;
            this.ladder = climb.ladder;
            this.height = climb.height;
        }

        private long[] to(Node node) {
            long[] ticks = next.get(node);
            if (ticks == null) {
                if (count == links.length) {
                    links = Arrays.copyOf(links, 2 * count);
                    delays = Arrays.copyOf(delays, 2 * count);
                }
                ticks = PlanTicks.none();
                links[count] = node;
                delays[count++] = ticks;
                next.put(node, ticks);
            }
            return ticks;
        }

        private long[] onto(int surface) {
            for (int i = 0; i < falls; i++) {
                if (fallsOn[i] == surface) {
                    return fallTicks[i];
                }
            }
            if (falls == fallsOn.length) {
                fallsOn = Arrays.copyOf(fallsOn, 2 * falls);
                fallTicks = Arrays.copyOf(fallTicks, 2 * falls);
            }
            fallsOn[falls] = surface;
            fallTicks[falls] = PlanTicks.none();
            return fallTicks[falls++];
        }
    }

    static final class Arrivals {
        private long[][] ticks = new long[64][];

        private long[] at(Node node) {
            if (node.id >= ticks.length) {
                ticks = Arrays.copyOf(ticks, Math.max(2 * ticks.length, node.id + 1));
            }
            if (ticks[node.id] == null) {
                ticks[node.id] = PlanTicks.none();
            }
            return ticks[node.id];
        }

        int first(Node node) {
            return node.id < ticks.length && ticks[node.id] != null ? PlanTicks.first(ticks[node.id]) : -1;
        }

        void add(Node node, int tick) {
            PlanTicks.set(at(node), tick);
        }

        boolean has(Node node, int tick) {
            return node.id < ticks.length && ticks[node.id] != null && PlanTicks.has(ticks[node.id], tick);
        }

        void pass(Node node, int tick) {
            for (int i = 0; i < node.count; i++) {
                PlanTicks.addLater(at(node.links[i]), node.delays[i], tick);
            }
        }
    }

    final class Ends {
        private final int size = PlanClimbs.this.size;
        private final Ends whole;
        private final Node[] nodes = all.toArray(new Node[0]);
        private final long[][] before = new long[nodes.length][PlanTicks.WORDS];
        private final long[][] ticks = new long[nodes.length][PlanTicks.WORDS];
        private final long[][] standing = new long[surfaces][PlanTicks.WORDS];
        private int left;

        private Ends(Ends whole) {
            this.whole = whole;
        }

        private void add(PlanCells[] layer) {
            for (Node node : nodes) {
                if (ends(node)) {
                    PlanTicks.set(ticks[node.id], left);
                }
            }
            for (int s = 0; s < surfaces; s++) {
                PlanTicks.age(standing[s], layer[s] != null);
            }
            for (int i = 0; i < before.length; i++) {
                PlanTicks.age(before[i], PlanTicks.has(ticks[i], left));
            }
            left++;
        }

        private boolean ends(Node node) {
            if (whole != null && node.wet) {
                return node.id < whole.ticks.length && PlanTicks.has(whole.ticks[node.id], left);
            }
            for (int i = 0; i < node.falls; i++) {
                if (PlanTicks.meet(node.fallTicks[i], standing[node.fallsOn[i]])) {
                    return true;
                }
            }
            for (int i = 0; i < node.count; i++) {
                if (node.links[i].id < before.length && PlanTicks.meet(node.delays[i], before[node.links[i].id])) {
                    return true;
                }
            }
            return false;
        }

        private boolean from(int surface) {
            Map<Node, long[]> at = grabs.get(surface);
            if (at != null) {
                for (Map.Entry<Node, long[]> e : at.entrySet()) {
                    if (e.getKey().id < before.length && PlanTicks.meet(e.getValue(), before[e.getKey().id])) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    synchronized Ends ends(Ends whole) {
        return new Ends(whole);
    }

    synchronized boolean[] from(Ends ends, PlanCells[] last) {
        ends.add(last);
        boolean[] out = new boolean[surfaces];
        for (int s = 0; s < surfaces; s++) {
            out[s] = ends.from(s);
        }
        return out;
    }

    private final int surfaces;
    private final PlanLadder[] ladders;
    private final Map<PlanCells[][], PlanCells[][]> wholes = new WeakHashMap<PlanCells[][], PlanCells[][]>();
    private final Map<Long, Node> nodes = new HashMap<Long, Node>();
    private final List<Node> all = new ArrayList<Node>();
    private final Map<Integer, Map<Node, long[]>> grabs = new HashMap<Integer, Map<Node, long[]>>();
    private final Map<PlanCells[][], Ends> reaches = new WeakHashMap<PlanCells[][], Ends>();
    private volatile int size;

    PlanClimbs(PlanMap map) {
        this.surfaces = map.surfaces.length;
        this.ladders = map.ladders;
    }

    int size() {
        return size;
    }

    synchronized Node node(PlanReach.Climb climb) {
        Node known = nodes.get(key(climb));
        if (known == null) {
            known = new Node(all.size(), climb, ladders[climb.ladder].wet());
            all.add(known);
            nodes.put(key(climb), known);
        }
        return known;
    }

    synchronized double exact(PlanReach.Climb climb) {
        Node node = nodes.get(key(climb));
        return node == null ? Double.NaN : node.exact;
    }

    static long key(PlanReach.Climb climb) {
        return key(climb.ladder, climb.height);
    }

    static long key(int ladder, int height) {
        return (long) ladder << 32 | height & 0xFFFFFFFFL;
    }

    synchronized void grabbed(PlanReach.Leg leg, PlanReach.Climb climb) {
        if (leg.from >= 0) {
            add(grabs.computeIfAbsent(leg.from, k -> new LinkedHashMap<Node, long[]>()), node(climb), climb.touch - leg.leave);
        }
    }

    synchronized void landed(Node node, int surface, int ticks) {
        count(node.onto(surface), ticks);
    }

    synchronized void chained(Node node, Node next, long[] ticks) {
        size += PlanTicks.join(node.to(next), ticks);
    }

    private <K> void add(Map<K, long[]> to, K key, int ticks) {
        count(to.computeIfAbsent(key, k -> PlanTicks.none()), ticks);
    }

    private void count(long[] bits, int ticks) {
        if (!PlanTicks.has(bits, ticks)) {
            PlanTicks.set(bits, ticks);
            size++;
        }
    }

    boolean arrives(PlanReach.Climb climb, PlanCells[][] remaining, int target) {
        long[] ticks = arrivals(climb.ladder, climb.height, remaining);
        return ticks != null && PlanTicks.has(ticks, target - climb.touch);
    }

    synchronized long[] arrivals(int ladder, int height, PlanCells[][] remaining) {
        Node node = nodes.get(key(ladder, height));
        if (node == null) {
            return null;
        }
        return ends(remaining).ticks[node.id];
    }

    private Ends ends(PlanCells[][] remaining) {
        Ends ends = reaches.get(remaining);
        if (ends == null || ends.size != size) {
            ends = over(remaining, wholes.containsKey(remaining) ? over(wholes.get(remaining), null) : null);
            reaches.put(remaining, ends);
        }
        return ends;
    }

    synchronized int[] latest(PlanCells[][] remaining, int target, int ladders) {
        int[] out = new int[ladders];
        Arrays.fill(out, -1);
        Ends ends = ends(remaining);
        for (Node node : ends.nodes) {
            int left = PlanTicks.first(ends.ticks[node.id]);
            out[node.ladder] = left < 0 ? out[node.ladder] : Math.max(out[node.ladder], target - left);
        }
        return out;
    }

    private Ends over(PlanCells[][] remaining, Ends whole) {
        Ends out = new Ends(whole);
        for (PlanCells[] layer : remaining) {
            out.add(layer);
        }
        return out;
    }

    synchronized void partOf(PlanCells[][] whole, PlanCells[][] part) {
        wholes.put(part, whole);
    }
}

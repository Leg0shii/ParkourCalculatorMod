package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;

final class PlanEdgeSearch {

    private static final double NEAR_REST = 0.03;
    private static final double LEVEL = 1.0e-6;
    private static final double GIFT = 1.0e-7;
    private static final double LOOSE = 0.03;
    private static final double SAME = 1.0e-8;
    private static final double HOPE = 0.02;
    private static final double AWAY = 0.05;
    private static final double LEAST = 1.0e-7;
    private static final double ZERO = -1.0e-6;

    final PlanEdge edge;
    PlanEdge.Found plain;
    PlanEdge.Found best;
    int nodes;
    boolean far;
    private final PlanEdgeSides sides;
    private final PriorityQueue<Node> open = new PriorityQueue<Node>(Node::order);
    private final Set<String> seen = new HashSet<String>();
    private final Set<String> known = new HashSet<String>();
    private double[] startX;
    private double[] startZ;
    private byte[] startCuts;
    private double floor;
    private double real = -Double.MAX_VALUE;

    PlanEdgeSearch(PlanEdge edge) {
        this.edge = edge;
        sides = new PlanEdgeSides(edge);
    }

    void startAt(double[] x, double[] z, byte[] cuts) {
        startCuts = cuts;
        startX = x;
        startZ = z;
    }

    private static final class Node {
        final PlanEdge.Found from;
        final byte[] cuts;
        final Map<Integer, PlanEdgeSides.Flip> flips;
        final PlanEdgeSides.Flip flip;
        final double most;
        final double rank;
        final int depth;

        Node(Node before, PlanEdge.Found from, byte[] cuts, Map<Integer, PlanEdgeSides.Flip> flips, PlanEdgeSides.Flip flip, double most, double rank) {
            this.from = from;
            this.cuts = cuts;
            this.flips = flips;
            this.flip = flip;
            this.most = most;
            this.rank = rank;
            depth = before == null ? 0 : before.depth + 1;
        }

        private static int order(Node a, Node b) {
            long x = Math.round(a.rank / LEVEL);
            long y = Math.round(b.rank / LEVEL);
            return x != y ? Long.compare(y, x) : Integer.compare(b.depth, a.depth);
        }

        String name() {
            StringBuilder b = new StringBuilder(Arrays.toString(cuts));
            for (PlanEdgeSides.Flip f : flips.values()) {
                b.append(f.tick).append(':').append(PlanEdgeSides.said(f.cell));
            }
            return b.toString();
        }
    }

    PlanEdge.Found run(int mostNodes, double enough, double giveUpUnder) {
        floor = Math.max(ZERO, giveUpUnder);
        Node first = new Node(null, null, startCuts == null ? new byte[2 * edge.n] : startCuts.clone(), Collections.<Integer, PlanEdgeSides.Flip>emptyMap(), null, PlanEdgeCone.MOST_ROOM, 0.0);
        seen.add(first.name());
        solve(first);
        far = plain.room < giveUpUnder;
        if (far) {
            return null;
        }
        more(mostNodes, enough);
        return best;
    }

    private void more(int mostNodes, double enough) {
        while (!open.isEmpty() && nodes < mostNodes && real < enough) {
            Node node = open.poll();
            if (node.most > Math.max(floor, real) + LEAST) {
                solve(node);
            }
        }
    }

    private void solve(Node node) {
        double[] x = startX;
        double[] z = startZ;
        if (node.from != null) {
            x = node.from.x.clone();
            z = node.from.z.clone();
            for (PlanEdgeSides.Flip f : node.flips.values()) {
                f.place(x, z);
            }
        }
        nodes++;
        PlanEdge.Found f = edge.settle(node.cuts, x, z, Math.max(floor, real) - LOOSE);
        if (node.from == null) {
            plain = f;
        }
        if (f.thrustX != null) {
            boolean stays = node.flip != null && sides.stays(node.flip, node.flips);
            if (!stays) {
                spread(node, f);
            }
        }
    }

    private void spread(Node node, PlanEdge.Found f) {
        if (!known.add(Arrays.toString(node.cuts) + Math.round(f.room / SAME))) {
            return;
        }
        double now = Math.min(node.most, edge.cone.gaveUp ? Math.max(f.room, sides.bound()) : f.room + SAME);
        List<int[]> slow = edge.slow(f, NEAR_REST);
        double lifts = 0.0;
        for (int[] at : slow) {
            lifts += edge.moves(f, at[0], at[1]) && gift(f, at[0], at[1]) <= GIFT ? 0.0 : PlanEdgeSides.lift(f, at[0], at[1]);
        }
        boolean fits = f.room > Math.max(floor, real) + LEAST;
        int[] unclear = null;
        byte[] rested = node.cuts.clone();
        int rests = 0;
        for (int[] at : slow) {
            if (!edge.moves(f, at[0], at[1])) {
                unclear = unclear == null ? at : unclear;
                rested[2 * at[0] + at[1]] = PlanEdge.REST;
                rests++;
            } else if (gift(f, at[0], at[1]) > GIFT) {
                cut(node, f, at, PlanEdge.REST, now + lifts, f.room + PlanEdgeSides.lift(f, at[0], at[1]));
            }
        }
        if (fits && rests > 1) {
            add(new Node(node, f, rested, node.flips, null, now + lifts, PlanEdgeCone.MOST_ROOM + node.depth));
        }
        if (unclear != null) {
            for (byte cut = PlanEdge.REST; cut <= PlanEdge.DOWN; cut++) {
                cut(node, f, unclear, cut, now + lifts, f.room + (cut == PlanEdge.REST ? PlanEdgeSides.lift(f, unclear[0], unclear[1]) : 0.0));
            }
        } else if (f.room > real) {
            real = f.room;
            best = f;
        }
        for (PlanEdgeSides.Flip flip : sides.flips(f, node.flips)) {
            Map<Integer, PlanEdgeSides.Flip> flips = new TreeMap<Integer, PlanEdgeSides.Flip>(node.flips);
            flips.put(flip.tick, flip);
            add(new Node(node, f, node.cuts, flips, flip, flip.bound + lifts, fits && f.room > 0.0 ? -flip.away : Math.min(flip.bound, f.room + HOPE) - AWAY * flip.away));
        }
    }

    private static double gift(PlanEdge.Found f, int g, int axis) {
        return -(axis == 0 ? f.motionX[g] * f.pullX[g] : f.motionZ[g] * f.pullZ[g]);
    }

    private void cut(Node node, PlanEdge.Found f, int[] at, byte cut, double most, double rank) {
        byte[] cuts = node.cuts.clone();
        cuts[2 * at[0] + at[1]] = cut;
        add(new Node(node, f, cuts, node.flips, null, most, rank));
    }

    private void add(Node node) {
        if (node.most > Math.max(floor, real) + LEAST && seen.add(node.name())) {
            open.add(node);
        }
    }
}

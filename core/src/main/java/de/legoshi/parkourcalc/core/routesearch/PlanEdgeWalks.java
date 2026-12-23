package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.PriorityQueue;
import java.util.Set;

final class PlanEdgeWalks {

    static final class Start {
        final double[] headings;
        final byte[] eased;

        private Start(double[] headings, byte[] eased) {
            this.headings = headings;
            this.eased = eased;
        }
    }

    private static final class Node {
        final PlanEdge edge;
        final PlanEdge.Found found;
        final byte[] eased;
        final boolean[] runs;
        final double left;

        private Node(PlanEdge edge, PlanEdge.Found found, byte[] eased, boolean[] runs) {
            this.edge = edge;
            this.found = found;
            this.eased = eased;
            this.runs = runs;
            double sum = 0.0;
            for (int t = 0; t < edge.n; t++) {
                sum += runs[t] ? unused(t) : 0.0;
            }
            left = sum;
        }

        private double unused(int t) {
            return Math.max(0.0, edge.radius[t] * (1.0 - edge.share(found, t)));
        }

        private int partly() {
            for (int t = 0; t < edge.n; t++) {
                if (runs[t] && unused(t) > USED) {
                    return t;
                }
            }
            return -1;
        }

        private double[] headings() {
            return new PlanEdgeStart(edge, found).headings(0, new byte[eased.length]);
        }
    }

    private static final byte[] WAYS = {WindowRollout.STRAIGHT, WindowRollout.SIDEWAYS, WindowRollout.RELEASED};
    private static final double USED = 1.0e-4;
    private static final double LITTLE = 5.0e-3;
    private static final int MOST_NODES = 24;
    private static final int MOST_STARTS = 3;
    private static final double KEPT = 0.5;
    private static final int SIDES = 40;
    private static final int FEWER = 6;
    private static final double ENOUGH = 3.0e-5;
    private static final double FAR = -0.03;

    boolean closed;
    long work;
    private final WindowScene scene;
    private final WindowRollout rollout;
    private final WindowRows rows;
    private final WindowPlan plan;
    private final int ticks;
    private final Set<String> seen = new HashSet<String>();
    private final PriorityQueue<Node> open = new PriorityQueue<Node>(Comparator.comparingDouble((Node a) -> a.left));
    private int nodes;
    private int given;
    private Node first;

    PlanEdgeWalks(WindowScene scene, WindowRollout rollout, WindowRows rows, WindowPlan plan, int ticks) {
        this.scene = scene;
        this.rollout = rollout;
        this.rows = rows;
        this.plan = plan;
        this.ticks = ticks;
    }

    void run(double[] headings, double[] x, double[] z) {
        look(null, headings, x, z, new byte[rollout.eased.length]);
        first = open.peek();
    }

    Start next() {
        while (nodes < MOST_NODES && !open.isEmpty() && given < MOST_STARTS) {
            Node node = open.poll();
            int t = node.partly();
            if (t < 0) {
                given++;
                first = node == first ? null : first;
                return new Start(node.headings(), node.eased);
            }
            weaken(node, t);
        }
        Node last = first;
        first = null;
        return last == null ? null : new Start(last.headings(), last.eased);
    }

    private void weaken(Node node, int t) {
        double[] along = node.headings();
        for (byte way : WAYS) {
            weaken(node, along, t, way);
        }
        for (int other = 0; node.left < LITTLE && other < ticks; other++) {
            if (other != t && node.runs[other] && node.eased[other] == 0) {
                weaken(node, along, other, WindowRollout.STRAIGHT);
            }
        }
    }

    private void weaken(Node node, double[] along, int t, byte way) {
        byte[] eased = node.eased.clone();
        eased[t] = way;
        if (nodes < MOST_NODES && way != node.eased[t] && seen.add(Arrays.toString(eased))) {
            look(node, along, node.found.x, node.found.z, eased);
        }
    }

    private void look(Node before, double[] headings, double[] x, double[] z, byte[] eased) {
        nodes++;
        System.arraycopy(eased, 0, rollout.eased, 0, eased.length);
        if (!rollout.play(plan, headings) || rollout.length != ticks) {
            return;
        }
        PlanEdge edge = new PlanEdge(Collections.singletonList(new PlanEdge.Part(scene, rollout, rows, plan)));
        PlanEdgeSearch search = new PlanEdgeSearch(edge);
        search.startAt(x, z, before == null ? null : before.found.cuts);
        search.run(before == null ? SIDES : FEWER, before == null ? ENOUGH : before.found.room, FAR);
        work += edge.work();
        if (search.best == null || search.best.room <= 0.0) {
            closed |= nodes == 1 && !search.far && search.best == null && search.nodes < SIDES && !edge.onLadder();
            return;
        }
        boolean[] runs = new boolean[ticks];
        for (int t = 0; t < ticks; t++) {
            runs[t] = rollout.states[t].onGround && edge.straight[t] == 0.0;
        }
        open.add(new Node(edge, edge.pressed(search.best, KEPT), eased, runs));
    }
}

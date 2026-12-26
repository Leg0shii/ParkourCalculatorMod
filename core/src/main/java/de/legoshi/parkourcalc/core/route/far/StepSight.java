package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.hop.HopRects;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteSight;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

final class StepSight implements Consumer<RouteSight> {

    private static final int MOST_PADS = 150;
    private static final int KEEPS_FAILING = 3;
    private static final double HALF = 0.3;

    private static final class Reached {
        private final StepArrival first;
        private final double left;
        private final boolean quirk;

        private Reached(StepArrival first, double left, boolean quirk) {
            this.first = first;
            this.left = left;
            this.quirk = quirk;
        }
    }

    private final StepBoard board;
    private final Map<StepArrival, double[]> ways = new IdentityHashMap<StepArrival, double[]>();
    private final List<Reached> reached = new ArrayList<Reached>();
    private final List<double[]> tried = new ArrayList<double[]>();
    private StepArrival stuckAt;
    private StepLand.Node stuckTo;
    private double least;

    StepSight(StepBoard board) {
        this.board = board;
    }

    @Override
    public void accept(RouteSight sight) {
        reached.clear();
        tried.clear();
        stuckAt = null;
        least = Double.POSITIVE_INFINITY;
        board.shows(this);
        reached.sort(Comparator.comparingDouble((Reached one) -> one.left).thenComparingInt(one -> one.first.tick));
        Set<StepLand.Node> bright = new HashSet<StepLand.Node>();
        Deque<double[]> chain = new ArrayDeque<double[]>();
        for (StepArrival at = reached.get(0).first; at.before != null; at = at.before) {
            bright.add(at.node);
            chain.addFirst(way(at));
        }
        sight.stage = RouteSight.Stage.BLOCKS;
        sight.reached = reached.size();
        sight.way = joined(chain);
        for (Reached one : reached.subList(0, Math.min(MOST_PADS, reached.size()))) {
            StepLand.Node node = one.first.node;
            if (one.quirk) {
                sight.quirks.add(way(one.first));
                sight.quirkPads.add(pad(node));
                continue;
            }
            if (node != board.map.start) {
                sight.pads.add(pad(node));
            }
            if (one.first.before != null && !bright.contains(node)) {
                sight.hops.add(way(one.first));
            }
        }
        sight.tried.addAll(tried);
        if (stuckAt != null) {
            sight.stuck = between(stuckAt, stuckTo);
            sight.stuckPad = stuckAt.node == board.map.start ? null : pad(stuckAt.node);
        }
    }

    void reaches(StepArrival first, double left, boolean quirk) {
        reached.add(new Reached(first, left, quirk));
    }

    void tries(StepArrival from, StepMap.Step step) {
        tried.add(between(from, step.to));
    }

    void misses(StepArrival from, StepMap.Step step, double left) {
        if (step.failures() >= KEEPS_FAILING && left < least) {
            least = left;
            stuckAt = from;
            stuckTo = step.to;
        }
    }

    private static double[] between(StepArrival from, StepLand.Node to) {
        FastPlayer p = from.player;
        return new double[]{p.posX, p.posY, p.posZ, to.x, to.height, to.z};
    }

    private static double[] pad(StepLand.Node node) {
        if (!node.stands()) return new double[]{node.region[0], node.region[1], node.region[2], node.region[3], node.height};
        double[] r = HopRects.hull(node.rects);
        double wide = Math.min(HALF, (r[1] - r[0]) / 4.0);
        double deep = Math.min(HALF, (r[3] - r[2]) / 4.0);
        return new double[]{r[0] + wide, r[1] - wide, r[2] + deep, r[3] - deep, node.height};
    }

    private static double[] joined(Deque<double[]> chain) {
        double[] out = new double[0];
        for (double[] way : chain) {
            int from = Math.max(0, out.length - 3);
            out = Arrays.copyOf(out, from + way.length);
            System.arraycopy(way, 0, out, from, way.length);
        }
        return out;
    }

    private double[] way(StepArrival to) {
        double[] known = ways.get(to);
        if (known == null) {
            known = plays(to);
            ways.put(to, known);
        }
        return known;
    }

    private double[] plays(StepArrival to) {
        StepArrival from = to.before;
        FastPlayer p = from.player.copy();
        Movement189 movement = Movement189.on(board.worlds.at(from.tick));
        List<double[]> places = new ArrayList<double[]>();
        places.add(new double[]{p.posX, p.posY, p.posZ});
        for (int i = 0; i < to.keys.length; i++) {
            board.worlds.tick(movement, p, from.tick + i, to.keys[i], to.yaws[i]);
            places.add(new double[]{p.posX, p.posY, p.posZ});
        }
        return RouteSight.flat(places);
    }
}

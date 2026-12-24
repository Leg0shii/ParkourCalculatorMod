package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class RouteOrderLabel {

    static final class Bump {
        final int tick;
        final int side;
        final double wall;

        Bump(int tick, int side, double wall) {
            this.tick = tick;
            this.side = side;
            this.wall = wall;
        }
    }

    private static final int[][] NO_LOADS = new int[0][];

    static final class Turn {
        final int tick;
        final double[] block;
        final int side;

        Turn(int tick, double[] block, int side) {
            this.tick = tick;
            this.block = block;
            this.side = side;
        }
    }

    final RouteOrderLabel before;
    final int surface;
    final int tick;
    final int run;
    final PlanReach.Leg leg;
    final PlanCells cells;
    final double bounce;
    final boolean ends;
    volatile double[] x;
    boolean[] fanned;
    boolean vain;
    boolean gained;
    volatile double[][] hull;
    double[] via;
    double[][] path;
    double[] lanes;
    double[][] flown;
    int late;
    double[] z;
    double moveX;
    double moveZ;
    double drag;
    boolean sprints = true;
    boolean follows;
    boolean shy;
    boolean sure;
    boolean hangs;
    List<Object> drop;
    List<Bump> bumps = Collections.emptyList();
    List<Turn> turns = Collections.emptyList();
    List<int[]> stops = Collections.emptyList();
    boolean free;
    double[] top;
    List<List<Turn>> sides;
    double[] jumps;
    String why = "";
    int[][] loads = NO_LOADS;
    List<Turn> warm = Collections.emptyList();
    List<List<Turn>> rows;
    double[] worths;
    List<double[]> paid = Collections.emptyList();
    List<List<double[]>> prices;
    double[][] leaps;
    double miss = Double.POSITIVE_INFINITY;
    double cut = Double.POSITIVE_INFINITY;
    double[] ahead;
    double left;
    RouteChainMap.Node node;

    RouteOrderLabel(RouteOrderLabel before, int surface, int tick, int run, PlanReach.Leg leg, PlanCells cells, double bounce, boolean ends) {
        this.before = before;
        this.surface = surface;
        this.tick = tick;
        this.run = run;
        this.leg = leg;
        this.cells = cells;
        this.bounce = bounce;
        this.ends = ends;
    }

    RouteOrderLabel like(RouteOrderLabel o) {
        bumps = o.bumps;
        stops = o.stops;
        turns = o.turns;
        via = o.via;
        path = o.path;
        lanes = o.lanes;
        flown = o.flown;
        free = o.free;
        top = o.top;
        jumps = o.jumps;
        warm = o.warm;
        paid = o.paid;
        return this;
    }

    boolean steps() {
        return leg != null && leg.exit == WindowContact.Exit.STEP && bounce <= 0.0;
    }

    boolean arrives() {
        return ends && steps() && before != null && before.surface == surface && leg.floor < 0;
    }

    boolean follows() {
        return before != null && before.follows;
    }

    RouteOrderLabel caught() {
        RouteOrderLabel out = new RouteOrderLabel(before, surface, leaves() + leg.climb.touch, run, leg, cells, 0.0, false);
        out.hangs = true;
        out.turns = turns;
        return out;
    }

    RouteOrderLabel freed(int from, int to) {
        List<RouteOrderLabel> chain = chain();
        RouteOrderLabel at = chain.get(0).before;
        for (int i = 0; i < chain.size(); i++) {
            RouteOrderLabel hop = chain.get(i);
            RouteOrderLabel next = new RouteOrderLabel(at, hop.surface, hop.tick, hop.run, hop.leg, hop.cells, hop.bounce, hop.ends).like(hop);
            next.turns = i >= from && i < to ? Collections.<Turn>emptyList() : hop.turns;
            next.node = hop.node;
            next.left = hop.left;
            at = next;
        }
        return at;
    }

    RouteOrderLabel settled() {
        if (sides == null) {
            return this;
        }
        List<RouteOrderLabel> chain = chain();
        RouteOrderLabel at = chain.get(0).before;
        for (int i = 0; i < chain.size(); i++) {
            RouteOrderLabel to = chain.get(i);
            RouteOrderLabel next = new RouteOrderLabel(at, to.surface, to.tick, to.run, to.leg, to.cells, to.bounce, to.ends).like(to);
            next.turns = sides.get(i);
            next.jumps = leaps[i];
            next.warm = rows.get(i);
            next.paid = prices.get(i);
            next.node = to.node;
            next.left = to.left;
            next.miss = to.miss;
            at = next;
        }
        return at;
    }

    int leaves() {
        return before.tick + run;
    }

    List<RouteOrderLabel> chain() {
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel at = this; at.before != null; at = at.before) {
            out.add(at);
        }
        Collections.reverse(out);
        return out;
    }

    double moves(RouteOrderLabel along, int axis) {
        double[] at = axis == 0 ? along.x : along.z;
        return drag * (at[tick] - at[tick - 1]);
    }

    double differs(RouteOrderLabel o) {
        return Far.of(x[tick] - o.x[o.tick], z[tick] - o.z[o.tick]) + RouteOrderFlight.AHEAD * Far.of(moveX - o.moveX, moveZ - o.moveZ);
    }

    synchronized boolean teach(double[] state, double apart, int most) {
        double[][] known = hull == null ? new double[0][] : hull;
        for (double[] one : known) {
            if (Math.abs(one[0] - state[0]) + Math.abs(one[1] - state[1]) + RouteOrderFlight.AHEAD * (Math.abs(one[2] - state[2]) + Math.abs(one[3] - state[3])) < apart) {
                return false;
            }
        }
        double[][] next = java.util.Arrays.copyOf(known, Math.min(most, known.length + 1));
        next[known.length < most ? known.length : 1 + (int) (Math.abs(Double.doubleToLongBits(state[0]) >>> 7) % (most - 1))] = state;
        hull = next;
        return true;
    }

    double speed() {
        return Far.of(moveX, moveZ);
    }
}

package de.legoshi.parkourcalc.core.routesearch;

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
    double[] x;
    double[] z;
    double moveX;
    double moveZ;
    double drag;
    boolean sprints = true;
    boolean follows;
    List<Bump> bumps = Collections.emptyList();
    List<Turn> turns = Collections.emptyList();
    double miss;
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
        turns = o.turns;
        return this;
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
        return Math.hypot(x[tick] - o.x[o.tick], z[tick] - o.z[o.tick]) + RouteOrderFlight.AHEAD * Math.hypot(moveX - o.moveX, moveZ - o.moveZ);
    }

    double speed() {
        return Math.hypot(moveX, moveZ);
    }
}

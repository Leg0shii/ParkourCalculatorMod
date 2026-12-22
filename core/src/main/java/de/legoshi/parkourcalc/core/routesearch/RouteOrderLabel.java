package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class RouteOrderLabel {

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

    double speed() {
        return Math.hypot(moveX, moveZ);
    }
}

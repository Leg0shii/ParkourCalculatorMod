package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PlanWholeTrunks {

    private final PlanWholeSolver solver;
    private final double possible;
    private final Map<List<Object>, Boolean> refused = new HashMap<List<Object>, Boolean>();

    PlanWholeTrunks(PlanWholeSolver solver, double possible) {
        this.solver = solver;
        this.possible = possible;
    }

    boolean refuses(PlanCandidate way) {
        PlanReach.Leg leg = way.path.get(way.path.size() - 1).leg;
        if (way.grab == null || way.held != null || way.ticks - leg.grab.enter < 2) {
            return false;
        }
        List<Object> trunk = new ArrayList<Object>(PlanDeadEnds.whole(way.path.subList(0, way.path.size() - 1)));
        trunk.addAll(Arrays.<Object>asList(leg.leave, leg.exit, leg.roof, leg.grab.ladder, leg.grab.enter));
        Boolean known = refused.get(trunk);
        if (known == null) {
            known = !solver.begin(Collections.singletonList(way)) || solver.relaxTo(leg.grab.enter, possible) > possible;
            refused.put(trunk, known);
        }
        return known;
    }

    int size() {
        return refused.size();
    }
}

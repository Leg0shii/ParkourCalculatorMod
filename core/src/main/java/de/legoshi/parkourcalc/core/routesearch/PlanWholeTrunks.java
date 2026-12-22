package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

final class PlanWholeTrunks {

    private final PlanWholeSolver solver;
    private final double possible;
    private final Map<List<Object>, Boolean> refused = new HashMap<List<Object>, Boolean>();

    PlanWholeTrunks(PlanWholeSolver solver, double possible) {
        this.solver = solver;
        this.possible = possible;
    }

    boolean refuses(PlanCandidate way) {
        return way.held == null && way.grab != null && refuses(way.path, () -> way);
    }

    boolean refuses(List<PlanTree.Landing> path, Supplier<PlanCandidate> way) {
        PlanReach.Leg leg = path.get(path.size() - 1).leg;
        if (leg.grab.touch - leg.grab.enter < 2) {
            return false;
        }
        List<Object> trunk = new ArrayList<Object>(PlanDeadEnds.whole(path.subList(0, path.size() - 1)));
        trunk.addAll(Arrays.<Object>asList(leg.leave, leg.exit, leg.roof, leg.grab.ladder, leg.grab.enter));
        Boolean known = refused.get(trunk);
        if (known == null) {
            PlanCandidate first = way.get();
            known = first == null || !solver.begin(Collections.singletonList(first)) || solver.relaxTo(leg.grab.enter, possible) > possible;
            refused.put(trunk, known);
        }
        return known;
    }

    int size() {
        return refused.size();
    }
}

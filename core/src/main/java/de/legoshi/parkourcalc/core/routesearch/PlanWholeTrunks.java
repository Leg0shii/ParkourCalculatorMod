package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

final class PlanWholeTrunks {

    private final PlanWholeSolver solver;
    private final double possible;
    private final BooleanSupplier stopped;
    private final Map<List<Object>, Boolean> refused = new HashMap<List<Object>, Boolean>();
    private final Map<List<Object>, Integer> stays = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, PlanWholeSolver.Hint> hints = new HashMap<List<Object>, PlanWholeSolver.Hint>();
    private int shut;

    PlanWholeTrunks(PlanWholeSolver solver, double possible, BooleanSupplier stopped) {
        this.stopped = stopped;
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
        for (int i = 1; i < path.size(); i++) {
            int leave = path.get(i).leg.leave;
            List<Object> stay = new ArrayList<Object>(PlanDeadEnds.whole(path.subList(0, i)));
            if (leave >= stays.getOrDefault(stay, Integer.MAX_VALUE)) {
                return true;
            }
            List<Object> key = new ArrayList<Object>(stay);
            key.add(leave);
            if (refuses(key, path.subList(0, i), leave, way)) {
                stays.merge(stay, leave, Math::min);
                return true;
            }
        }
        List<Object> trunk = new ArrayList<Object>(PlanDeadEnds.whole(path.subList(0, path.size() - 1)));
        trunk.addAll(Arrays.<Object>asList(leg.leave, leg.exit, leg.roof, leg.grab.ladder, leg.grab.enter));
        return refuses(trunk, path, leg.grab.enter, way);
    }

    boolean misses(List<PlanTree.Landing> path, int landed, Supplier<PlanCandidate> way) {
        List<Object> key = new ArrayList<Object>(PlanDeadEnds.whole(path));
        key.add(-landed);
        return refuses(key, path, landed, way);
    }

    private boolean refuses(List<Object> key, List<PlanTree.Landing> path, int until, Supplier<PlanCandidate> way) {
        Boolean known = refused.get(key);
        if (known == null && stopped.getAsBoolean()) {
            return false;
        }
        if (known == null) {
            PlanCandidate first = way.get();
            known = first == null || !fits(first, path, until);
            refused.put(key, known);
            if (known) {
                shut++;
            }
        }
        return known;
    }

    boolean fits(PlanCandidate way) {
        return fits(way, way.path, way.ticks);
    }

    private boolean fits(PlanCandidate way, List<PlanTree.Landing> path, int until) {
        List<Object> all = PlanDeadEnds.whole(path);
        PlanWholeSolver.Hint own = hints.get(all);
        PlanWholeSolver.Hint near = own != null ? own : hints.get(PlanDeadEnds.whole(path.subList(0, path.size() - 1)));
        List<PlanCandidate> alone = Collections.singletonList(way);
        if (!solver.begin(alone)) {
            return false;
        }
        boolean out = near != null && solver.fits(until, possible, near);
        if (!out) {
            out = (near == null || solver.begin(alone)) && solver.relaxTo(until, possible) <= possible;
        }
        if (out) {
            hints.put(all, solver.hint());
        }
        return out;
    }

    int shut() {
        return shut;
    }

    int size() {
        return refused.size();
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

class PlanDeadEnds {

    static final int FIELDS = 11;
    static final int LADDER = 3;
    static final int SURFACE = 7;
    static final int CLIMB_FIELDS = 11;
    private static final int SPARE = 4;
    private static final int MOST_ADDED = 12;
    private static final int WITNESSES = Integer.getInteger("pkc.route.witnesses", 8);

    private final Map<Integer, Map<List<Object>, Set<List<Object>>>> openings = new ConcurrentHashMap<Integer, Map<List<Object>, Set<List<Object>>>>();

    void add(Collection<PlanTree.Landing> path, int tick) {
        openings.computeIfAbsent(tick, k -> new ConcurrentHashMap<List<Object>, Set<List<Object>>>())
                .computeIfAbsent(opening(path, tick, 0), k -> ConcurrentHashMap.newKeySet()).add(whole(path));
    }

    boolean covers(Collection<PlanTree.Landing> path, int from, int to) {
        for (Map.Entry<Integer, Map<List<Object>, Set<List<Object>>>> e : openings.entrySet()) {
            int tick = e.getKey();
            Set<List<Object>> witnesses = tick >= from && tick < to ? e.getValue().get(opening(path, tick, 0)) : null;
            if (witnesses != null && witnesses.size() >= WITNESSES) {
                return true;
            }
        }
        return false;
    }

    static List<Object> way(PlanDraft draft) {
        int last = draft.path.size() - 1;
        PlanReach.Leg leg = draft.path.get(last).leg;
        List<Object> out = opening(draft.path.subList(0, last), Integer.MAX_VALUE - 1, MOST_ADDED);
        out.add(leg.leave);
        out.add(leg.exit);
        out.add(leg.roof);
        out.add(leg.grab.enter);
        out.add(leg.climb == null ? PlanMap.NONE : leg.climb.release);
        out.add(leg.climb == null ? PlanMap.NONE : leg.climb.turn);
        return out;
    }

    static List<Object> whole(Collection<PlanTree.Landing> path) {
        int climbs = 0;
        for (PlanTree.Landing landing : path) {
            climbs += (landing.leg.climb == null ? 0 : 1) + (landing.leg.grab == null ? 0 : 1);
        }
        List<Object> out = opening(path, Integer.MAX_VALUE - 1, CLIMB_FIELDS * climbs + SPARE);
        for (PlanTree.Landing landing : path) {
            add(out, landing.leg.climb);
            add(out, landing.leg.grab);
        }
        return out;
    }

    private static void add(List<Object> out, PlanReach.Climb climb) {
        if (climb != null) {
            out.add(climb.ladder);
            out.add(climb.enter);
            out.add(climb.presses);
            out.add(climb.kicks);
            out.add(climb.touch);
            out.add(climb.release);
            out.add(climb.beside);
            out.add(climb.turn);
            out.add(climb.slack);
            out.add(climb.then);
            out.add(climb.thenTurn);
        }
    }

    int size() {
        int n = 0;
        for (Map<List<Object>, Set<List<Object>>> known : openings.values()) {
            n += known.size();
        }
        return n;
    }

    private static List<Object> opening(Collection<PlanTree.Landing> path, int tick, int more) {
        List<Object> out = new ArrayList<Object>(FIELDS * path.size() + more);
        for (PlanTree.Landing landing : path) {
            if (landing.leg.leave > tick) {
                break;
            }
            out.add(landing.leg.leave);
            out.add(landing.leg.exit);
            out.add(landing.leg.roof);
            out.add(landing.leg.grab == null ? PlanMap.NONE : landing.leg.grab.ladder);
            out.add(landing.leg.climb == null ? PlanMap.NONE : landing.leg.climb.release);
            out.add(landing.leg.climb == null ? (Object) PlanMap.NONE : landing.leg.climb.then < 0 ? (Object) landing.leg.climb.turn : Arrays.asList(landing.leg.climb.turn, landing.leg.climb.then, landing.leg.climb.thenTurn));
            out.add(landing.leg.sneaked == 0L && !PlanMovesPlunges.plunges(landing.leg) ? (Object) landing.leg.brushed : Arrays.asList(landing.leg.brushed, landing.leg.sneaked, landing.leg.rung));
            if (landing.tick > tick + 1) {
                break;
            }
            out.add(landing.surface);
            out.add(landing.leg.floor);
            out.add(landing.tick);
            out.add(landing.bounce < 0.0);
        }
        return out;
    }
}

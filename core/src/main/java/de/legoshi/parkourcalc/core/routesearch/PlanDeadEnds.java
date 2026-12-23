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
    static final int CLIMB_FIELDS = 9;
    private static final int WITNESSES = Integer.getInteger("pkc.route.witnesses", 8);

    private final Map<Integer, Map<List<Object>, Set<List<Object>>>> openings = new ConcurrentHashMap<Integer, Map<List<Object>, Set<List<Object>>>>();

    void add(Collection<PlanTree.Landing> path, int tick) {
        openings.computeIfAbsent(tick, k -> new ConcurrentHashMap<List<Object>, Set<List<Object>>>())
                .computeIfAbsent(opening(path, tick), k -> ConcurrentHashMap.newKeySet()).add(whole(path));
    }

    boolean covers(Collection<PlanTree.Landing> path, int from, int to) {
        for (Map.Entry<Integer, Map<List<Object>, Set<List<Object>>>> e : openings.entrySet()) {
            int tick = e.getKey();
            Set<List<Object>> witnesses = tick >= from && tick < to ? e.getValue().get(opening(path, tick)) : null;
            if (witnesses != null && witnesses.size() >= WITNESSES) {
                return true;
            }
        }
        return false;
    }

    static List<Object> way(PlanDraft draft) {
        int last = draft.path.size() - 1;
        PlanReach.Leg leg = draft.path.get(last).leg;
        List<Object> out = new ArrayList<Object>(opening(draft.path.subList(0, last), Integer.MAX_VALUE - 1));
        out.addAll(Arrays.<Object>asList(leg.leave, leg.exit, leg.roof, leg.grab.enter, leg.climb == null ? PlanMap.NONE : leg.climb.release, leg.climb == null ? PlanMap.NONE : leg.climb.turn));
        return out;
    }

    static List<Object> whole(Collection<PlanTree.Landing> path) {
        List<Object> out = new ArrayList<Object>(opening(path, Integer.MAX_VALUE - 1));
        for (PlanTree.Landing landing : path) {
            for (PlanReach.Climb climb : new PlanReach.Climb[]{landing.leg.climb, landing.leg.grab}) {
                if (climb != null) {
                    out.addAll(Arrays.<Object>asList(climb.ladder, climb.enter, climb.presses, climb.kicks, climb.touch, climb.release, climb.beside, climb.turn, climb.slack, climb.then, climb.thenTurn));
                }
            }
        }
        return out;
    }

    int size() {
        int n = 0;
        for (Map<List<Object>, Set<List<Object>>> known : openings.values()) {
            n += known.size();
        }
        return n;
    }

    private static List<Object> opening(Collection<PlanTree.Landing> path, int tick) {
        Object[] out = new Object[FIELDS * path.size()];
        int n = 0;
        for (PlanTree.Landing landing : path) {
            if (landing.leg.leave > tick) {
                break;
            }
            out[n++] = landing.leg.leave;
            out[n++] = landing.leg.exit;
            out[n++] = landing.leg.roof;
            out[n++] = landing.leg.grab == null ? PlanMap.NONE : landing.leg.grab.ladder;
            out[n++] = landing.leg.climb == null ? PlanMap.NONE : landing.leg.climb.release;
            out[n++] = landing.leg.climb == null ? (Object) PlanMap.NONE : landing.leg.climb.then < 0 ? (Object) landing.leg.climb.turn : Arrays.asList(landing.leg.climb.turn, landing.leg.climb.then, landing.leg.climb.thenTurn);
            out[n++] = landing.leg.sneaked == 0L && !PlanMovesPlunges.plunges(landing.leg) ? (Object) landing.leg.brushed : Arrays.asList(landing.leg.brushed, landing.leg.sneaked, landing.leg.rung);
            if (landing.tick > tick + 1) {
                break;
            }
            out[n++] = landing.surface;
            out[n++] = landing.leg.floor;
            out[n++] = landing.tick;
            out[n++] = landing.bounce < 0.0;
        }
        return Arrays.asList(Arrays.copyOf(out, n));
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

class PlanDeadEnds {

    private static final boolean SLACKS = !"false".equals(System.getProperty("pkc.route.slackKeys"));
    private static final int WITNESSES = Integer.getInteger("pkc.route.witnesses", 8);

    private final Map<Integer, Map<List<Object>, Integer>> openings = new ConcurrentHashMap<Integer, Map<List<Object>, Integer>>();

    void add(Collection<PlanTree.Landing> path, int tick) {
        openings.computeIfAbsent(tick, k -> new ConcurrentHashMap<List<Object>, Integer>()).merge(opening(path, tick), 1, Integer::sum);
    }

    boolean covers(Collection<PlanTree.Landing> path, int from, int to) {
        for (Map.Entry<Integer, Map<List<Object>, Integer>> e : openings.entrySet()) {
            int tick = e.getKey();
            if (tick >= from && tick < to && e.getValue().getOrDefault(opening(path, tick), 0) >= WITNESSES) {
                return true;
            }
        }
        return false;
    }

    static List<Object> way(PlanDraft draft) {
        int last = draft.path.size() - 1;
        PlanReach.Leg leg = draft.path.get(last).leg;
        List<Object> out = new ArrayList<Object>(opening(draft.path.subList(0, last), Integer.MAX_VALUE - 1));
        out.addAll(Arrays.<Object>asList(leg.leave, leg.exit, leg.roof, leg.grab.enter, leg.climb == null ? PlanMap.NONE : leg.climb.release, leg.climb == null ? PlanMap.NONE : leg.climb.turn, SLACKS && leg.climb != null ? leg.climb.slack : PlanMap.NONE));
        return out;
    }

    static List<Object> whole(Collection<PlanTree.Landing> path) {
        List<Object> out = new ArrayList<Object>(opening(path, Integer.MAX_VALUE - 1));
        for (PlanTree.Landing landing : path) {
            for (PlanReach.Climb climb : new PlanReach.Climb[]{landing.leg.climb, landing.leg.grab}) {
                if (climb != null) {
                    out.addAll(Arrays.<Object>asList(climb.ladder, climb.enter, climb.presses, climb.kicks, climb.touch, climb.release, climb.beside, climb.turn, climb.slack));
                }
            }
        }
        return out;
    }

    int size() {
        int n = 0;
        for (Map<List<Object>, Integer> known : openings.values()) {
            n += known.size();
        }
        return n;
    }

    private static List<Object> opening(Collection<PlanTree.Landing> path, int tick) {
        Object[] out = new Object[10 * path.size()];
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
            out[n++] = landing.leg.climb == null ? PlanMap.NONE : landing.leg.climb.turn;
            out[n++] = SLACKS && landing.leg.climb != null ? landing.leg.climb.slack : PlanMap.NONE;
            if (landing.tick > tick + 1) {
                break;
            }
            out[n++] = landing.surface;
            out[n++] = landing.leg.floor;
            out[n++] = landing.tick;
        }
        return Arrays.asList(Arrays.copyOf(out, n));
    }
}

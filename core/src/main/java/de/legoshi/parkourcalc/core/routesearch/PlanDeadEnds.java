package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class PlanDeadEnds {

    private final Map<Integer, Set<List<Object>>> openings = new ConcurrentHashMap<Integer, Set<List<Object>>>();

    void add(Collection<PlanTree.Landing> path, int tick) {
        openings.computeIfAbsent(tick, k -> ConcurrentHashMap.<List<Object>>newKeySet()).add(opening(path, tick));
    }

    boolean covers(Collection<PlanTree.Landing> path, int from, int to) {
        for (Map.Entry<Integer, Set<List<Object>>> e : openings.entrySet()) {
            int tick = e.getKey();
            if (tick >= from && tick < to && e.getValue().contains(opening(path, tick))) {
                return true;
            }
        }
        return false;
    }

    static List<Object> whole(Collection<PlanTree.Landing> path) {
        List<Object> out = new ArrayList<Object>(opening(path, Integer.MAX_VALUE - 1));
        for (PlanTree.Landing landing : path) {
            PlanReach.Climb climb = landing.leg.climb;
            if (climb != null) {
                out.addAll(Arrays.<Object>asList(climb.enter, climb.sneaks, climb.touch));
            }
        }
        return out;
    }

    int size() {
        int n = 0;
        for (Set<List<Object>> known : openings.values()) {
            n += known.size();
        }
        return n;
    }

    private static List<Object> opening(Collection<PlanTree.Landing> path, int tick) {
        Object[] out = new Object[6 * path.size()];
        int n = 0;
        for (PlanTree.Landing landing : path) {
            if (landing.leg.leave > tick) {
                break;
            }
            out[n++] = landing.leg.leave;
            out[n++] = landing.leg.exit;
            out[n++] = landing.leg.roof;
            out[n++] = landing.leg.climb == null ? PlanMap.NONE : landing.leg.climb.ladder;
            if (landing.tick > tick + 1) {
                break;
            }
            out[n++] = landing.surface;
            out[n++] = landing.tick;
        }
        return Arrays.asList(Arrays.copyOf(out, n));
    }
}

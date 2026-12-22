package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class PlanDull {

    private static final int FAIR = 128;
    private static final int MANY = 32;
    private static final int MOST = 3;

    private final Map<List<Object>, int[]> seen = new HashMap<List<Object>, int[]>();

    private static List<Object> kind(PlanMap map, PlanDraft draft) {
        PlanLadder held = map.held == null ? null : map.ladders[map.held.ladder];
        PlanLadder ladder = map.ladders[draft.grab.ladder];
        return Arrays.<Object>asList(held == null ? null : held.x, held == null ? null : held.z, ladder.x, ladder.z);
    }

    synchronized void screened(PlanMap map, PlanDraft draft, boolean passes) {
        int[] counts = seen.computeIfAbsent(kind(map, draft), k -> new int[2]);
        counts[0]++;
        counts[1] += passes ? 1 : 0;
    }

    synchronized int later(PlanMap map, PlanDraft draft) {
        int[] counts = seen.get(kind(map, draft));
        return counts == null ? 0 : lag(counts[0] / (FAIR * (1 + counts[1])));
    }

    synchronized int listing(PlanMap map) {
        Integer x = map.held == null ? null : map.ladders[map.held.ladder].x;
        Integer z = map.held == null ? null : map.ladders[map.held.ladder].z;
        int least = MOST + 1;
        for (Map.Entry<List<Object>, int[]> e : seen.entrySet()) {
            if (Objects.equals(e.getKey().get(0), x) && Objects.equals(e.getKey().get(1), z)) {
                least = Math.min(least, lag(e.getValue()[0] / (FAIR * (1 + e.getValue()[1]))));
            }
        }
        return least > MOST ? 0 : least;
    }

    static int again(int touches) {
        return lag(touches / MANY);
    }

    private static int lag(int times) {
        return Math.min(MOST, (33 - Integer.numberOfLeadingZeros(times)) / 2);
    }
}

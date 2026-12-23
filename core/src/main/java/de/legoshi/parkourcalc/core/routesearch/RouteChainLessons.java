package de.legoshi.parkourcalc.core.routesearch;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

final class RouteChainLessons {

    private final Map<Integer, Map<Integer, Integer>> landed = new HashMap<Integer, Map<Integer, Integer>>();

    synchronized void learn(RouteChainMap.Node from, RouteChainMap.Node to, int ticks) {
        if (from.id != to.id && ticks > 0) {
            landed.computeIfAbsent(from.id, id -> new HashMap<Integer, Integer>()).merge(to.id, ticks, Math::min);
        }
    }

    synchronized Map<Integer, Integer> of(RouteChainMap.Node from) {
        Map<Integer, Integer> known = landed.get(from.id);
        return known == null ? Collections.<Integer, Integer>emptyMap() : new HashMap<Integer, Integer>(known);
    }
}

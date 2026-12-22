package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class PlanClimbs {

    private final int surfaces;
    private final Map<List<Integer>, Set<List<Integer>>> drops = new ConcurrentHashMap<List<Integer>, Set<List<Integer>>>();
    private final Map<List<Integer>, Set<List<Integer>>> grabs = new HashMap<List<Integer>, Set<List<Integer>>>();
    private int size;

    PlanClimbs(int surfaces) {
        this.surfaces = surfaces;
    }

    int size() {
        return size;
    }

    void grabbed(PlanReach.Leg leg, PlanReach.Climb climb) {
        add(grabs, climb, Arrays.asList(leg.from, climb.touch - leg.leave));
    }

    void landed(PlanReach.Climb climb, int surface, int tick) {
        add(drops, climb, Arrays.asList(surface, tick - climb.touch));
    }

    private void add(Map<List<Integer>, Set<List<Integer>>> to, PlanReach.Climb climb, List<Integer> what) {
        if (to.computeIfAbsent(Arrays.asList(climb.ladder, climb.height), k -> ConcurrentHashMap.<List<Integer>>newKeySet()).add(what)) {
            size++;
        }
    }

    boolean arrives(PlanReach.Climb climb, PlanCells[][] remaining, int target) {
        for (List<Integer> drop : drops.getOrDefault(Arrays.asList(climb.ladder, climb.height), Collections.<List<Integer>>emptySet())) {
            int left = target - climb.touch - drop.get(1);
            if (left >= 0 && remaining[left][drop.get(0)] != null) {
                return true;
            }
        }
        return false;
    }

    BitSet[][] durations() {
        BitSet[][] out = new BitSet[surfaces][surfaces];
        for (Map.Entry<List<Integer>, Set<List<Integer>>> at : grabs.entrySet()) {
            for (List<Integer> drop : drops.getOrDefault(at.getKey(), Collections.<List<Integer>>emptySet())) {
                for (List<Integer> grab : at.getValue()) {
                    if (grab.get(0) >= 0) {
                        BitSet[] from = out[grab.get(0)];
                        int to = drop.get(0);
                        from[to] = from[to] == null ? new BitSet() : from[to];
                        from[to].set(grab.get(1) + drop.get(1));
                    }
                }
            }
        }
        return out;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class PlanGrabs {

    interface Listed {
        boolean has(List<Object> way);

        boolean add(List<Object> way);
    }

    private final Map<List<Object>, Integer> shortest = new ConcurrentHashMap<List<Object>, Integer>();

    static Listed in(Set<List<Object>> ways) {
        return new Listed() {
            @Override
            public boolean has(List<Object> way) {
                return ways.contains(way);
            }

            @Override
            public boolean add(List<Object> way) {
                return ways.add(way);
            }
        };
    }

    void forget(List<PlanDraft> dropped, int target) {
        for (PlanDraft draft : dropped) {
            shortest.remove(PlanDeadEnds.whole(draft.path), target);
        }
    }

    Listed upTo(int target) {
        return new Listed() {
            @Override
            public boolean has(List<Object> way) {
                return shortest.getOrDefault(way, Integer.MAX_VALUE) <= target;
            }

            @Override
            public boolean add(List<Object> way) {
                Integer known = shortest.get(way);
                while (known == null || known > target) {
                    if (known == null ? shortest.putIfAbsent(way, target) == null : shortest.replace(way, known, target)) {
                        return true;
                    }
                    known = shortest.get(way);
                }
                return false;
            }
        };
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PlanLeaves {

    private static final BitSet NONE = new BitSet();

    private final int depth;
    private final List<Map<Integer, BitSet>> leaves = new ArrayList<Map<Integer, BitSet>>();
    private final BitSet[] lands;
    private final BitSet[] always;

    PlanLeaves(BitSet[] always) {
        this.depth = always.length;
        this.lands = null;
        this.always = always;
    }

    PlanLeaves(int depth) {
        this.always = null;
        this.depth = depth;
        this.lands = new BitSet[depth + 1];
        for (int d = 0; d <= depth; d++) {
            leaves.add(new HashMap<Integer, BitSet>());
            lands[d] = new BitSet();
        }
    }

    void add(int at, int landed, int leave) {
        leaves.get(at).computeIfAbsent(landed, k -> new BitSet()).set(leave);
    }

    void land(int at, int tick) {
        lands[at].set(tick);
    }

    boolean ends(int at) {
        return at >= depth;
    }

    BitSet from(int at, int landed) {
        return at >= depth ? NONE : always != null ? always[at] : leaves.get(at).getOrDefault(landed, NONE);
    }

    boolean lands(int at, int tick) {
        return always != null || at <= depth && lands[at].get(tick);
    }

    boolean landsFrom(int at, int tick) {
        return always != null || at <= depth && lands[at].nextSetBit(tick) >= 0;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class PlanSpread {

    private static final double AGAIN = 2.0;

    private static final int FREE = 64;

    private final Map<List<Integer>, Integer> starts = new HashMap<List<Integer>, Integer>();
    private final Map<List<Integer>, Integer> chains = new HashMap<List<Integer>, Integer>();

    synchronized double[] turns(final List<PlanDraft> drafts, List<Integer> before) {
        List<Integer> roomy = new ArrayList<Integer>();
        for (int i = 0; i < drafts.size(); i++) {
            roomy.add(i);
        }
        roomy.sort(Comparator.comparingInt(i -> -drafts.get(i).room));
        final Map<List<Object>, Integer> sameTick = new HashMap<List<Object>, Integer>();
        final int[] seen = new int[drafts.size()];
        for (int i : roomy) {
            PlanDraft draft = drafts.get(i);
            seen[i] = sameTick.merge(Arrays.<Object>asList(order(draft), draft.ticks, landed(draft)), 1, Integer::sum);
        }
        roomy.sort(Comparator.comparingInt(i -> seen[i]));
        Map<List<Integer>, Integer> sameOrder = new HashMap<List<Integer>, Integer>();
        double[] out = new double[drafts.size()];
        for (int i : roomy) {
            List<Integer> whole = PlanOrders.after(before, drafts.get(i).path);
            int crowd = Math.max(sameOrder.merge(whole, 1, Integer::sum), chains.merge(whole, 1, Integer::sum) / FREE);
            out[i] = Math.log(crowd) / Math.log(2.0) + AGAIN * (whole.size() - new HashSet<Integer>(whole).size());
        }
        return out;
    }

    synchronized double turn(List<Integer> reached) {
        return Math.log(starts.merge(reached, 1, Integer::sum)) / Math.log(2.0);
    }

    static List<Integer> alike(List<PlanTree.Landing> path) {
        List<Integer> out = PlanOrders.after(Collections.<Integer>emptyList(), path);
        out.add(path.get(path.size() - 1).tick);
        return out;
    }

    static int repeats(Collection<Integer> stood, List<PlanTree.Landing> path) {
        int out = 0;
        Set<Integer> known = new HashSet<Integer>(stood);
        for (PlanTree.Landing landing : path) {
            out += landing.surface >= 0 && !known.add(landing.surface) ? 1 : 0;
        }
        return out;
    }

    private static int landed(PlanDraft draft) {
        int n = draft.path.size();
        return n < 2 ? 0 : draft.path.get(n - 2).tick;
    }

    static List<Integer> order(PlanDraft draft) {
        List<Integer> out = new ArrayList<Integer>();
        for (PlanTree.Landing landing : draft.path) {
            out.add(landing.surface);
        }
        out.add(draft.grab == null ? PlanMap.NONE : draft.grab.ladder);
        return out;
    }
}

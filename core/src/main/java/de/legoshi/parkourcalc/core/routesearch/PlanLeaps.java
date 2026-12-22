package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class PlanLeaps {

    static final class Leap {
        final List<Integer> order;
        final int target;
        final int lands;
        final PlanLeaves leaves;

        Leap(List<Integer> order, int target, int lands, PlanLeaves leaves) {
            this.order = order;
            this.target = target;
            this.lands = lands;
            this.leaves = leaves;
        }
    }

    private static final class Seen {
        final PlanDraft draft;
        final double miss;

        Seen(PlanDraft draft, double miss) {
            this.draft = draft;
            this.miss = miss;
        }
    }

    private static final class Way {
        final TreeMap<Integer, List<Seen>> best = new TreeMap<Integer, List<Seen>>();
        final Map<Integer, Double> stepped = new HashMap<Integer, Double>();

        double miss(int target) {
            return best.get(target).get(0).miss;
        }

        boolean stuck(int target) {
            return best.containsKey(target - 2) && best.containsKey(target) && miss(target) > 0.01 && miss(target - 2) - miss(target) < STUCK;
        }

        int needs(int target) {
            double miss = miss(target);
            Integer before = best.lowerKey(target);
            double drop = before == null || miss(before) > FAR ? USUAL_DROP : (miss(before) - miss) / (target - before);
            drop = Math.max(LEAST_DROP, Math.min(MOST_DROP, drop));
            return Math.max(1, (int) Math.ceil((miss - LANDS) / drop));
        }
    }

    static final int SHARE = Integer.getInteger("pkc.route.leapShare", 1);
    static final long WORK = Long.getLong("pkc.route.leapWork", 60_000L);
    static final int PLANS = Integer.getInteger("pkc.route.leapPlans", 200);
    static final double TRIES = Double.parseDouble(System.getProperty("pkc.route.leapTries", "0.02"));
    private static final int AT_ONCE = Integer.getInteger("pkc.route.leaps", 4);
    private static final int WIDTH = Integer.getInteger("pkc.route.leapWidth", 3);
    private static final int KEPT = 4 * WIDTH;
    private static final double STUCK = 0.004;
    private static final double USUAL_DROP = 0.06;
    private static final double LEAST_DROP = 0.03;
    private static final double MOST_DROP = 0.12;
    private static final double LANDS = 0.003;
    private static final double FAR = 0.6;
    private static final double BETTER = 0.005;

    private final Map<List<Integer>, Way> ways = new HashMap<List<Integer>, Way>();

    synchronized void tell(List<Integer> order, int target, double miss, PlanDraft draft) {
        List<Seen> best = ways.computeIfAbsent(order, k -> new Way()).best.computeIfAbsent(target, k -> new ArrayList<Seen>());
        if (best.size() < KEPT || miss < best.get(best.size() - 1).miss) {
            best.add(new Seen(draft, miss));
            best.sort(Comparator.comparingDouble(s -> s.miss));
            if (best.size() > KEPT) {
                best.remove(best.size() - 1);
            }
        }
    }

    synchronized boolean refuse(List<Integer> order, int target, PlanDraft draft) {
        Way way = ways.get(order);
        List<Seen> best = way == null ? null : way.best.get(target);
        for (int i = 0; best != null && i < best.size(); i++) {
            if (best.get(i).draft == draft) {
                best.remove(i);
                if (best.isEmpty()) {
                    way.best.remove(target);
                    return false;
                }
                way.stepped.remove(target);
                return i < WIDTH && best.size() >= WIDTH;
            }
        }
        return false;
    }

    synchronized List<Leap> after(int target, List<Integer> only) {
        List<List<Integer>> orders = new ArrayList<List<Integer>>();
        for (Map.Entry<List<Integer>, Way> e : ways.entrySet()) {
            Way way = e.getValue();
            boolean asked = (only == null || only.equals(e.getKey())) && !way.stuck(target);
            if (asked && way.best.containsKey(target) && way.miss(target) < FAR && way.miss(target) < way.stepped.getOrDefault(target, Double.MAX_VALUE) - BETTER) {
                orders.add(e.getKey());
            }
        }
        orders.sort(Comparator.<List<Integer>>comparingInt(o -> ways.get(o).needs(target)).thenComparingDouble(o -> ways.get(o).miss(target)));
        List<Leap> out = new ArrayList<Leap>();
        for (List<Integer> order : orders.subList(0, Math.min(AT_ONCE, orders.size()))) {
            Way way = ways.get(order);
            way.stepped.put(target, way.miss(target));
            PlanLeaves leaves = new PlanLeaves(way.best.get(target).get(0).draft.path.size());
            List<Seen> best = way.best.get(target);
            for (Seen seen : best.subList(0, Math.min(WIDTH, best.size()))) {
                stretched(leaves, seen.draft);
            }
            out.add(new Leap(order, target + 1, target + way.needs(target), leaves));
        }
        return out;
    }

    private static void stretched(PlanLeaves leaves, PlanDraft draft) {
        int legs = draft.path.size();
        for (int longer = 0; longer <= legs; longer++) {
            int landed = 0;
            for (int d = 0; d < legs; d++) {
                PlanTree.Landing in = draft.path.get(d);
                int more = d >= longer ? 1 : 0;
                leaves.add(d, landed, in.leg.leave + more);
                landed = in.tick + more;
                leaves.land(d + 1, landed);
            }
        }
    }
}

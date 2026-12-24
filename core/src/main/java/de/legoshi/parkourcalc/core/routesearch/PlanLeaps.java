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

    static final class Screened {
        final double miss;
        final PlanCandidate passed;
        final PlanCandidate pulled;

        Screened(double miss, PlanCandidate passed, PlanCandidate pulled) {
            this.miss = miss;
            this.passed = passed;
            this.pulled = pulled;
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
    static final int LADDER_SHARE = Integer.getInteger("pkc.route.leapLadderShare", 4) * SHARE;
    static final boolean CATCHES = SHARE > 0 && Boolean.getBoolean("pkc.route.leapCatches");
    static final boolean HELD = CATCHES && !"false".equals(System.getProperty("pkc.route.leapHeld"));
    private static final long AFTER_NANOS = Long.getLong("pkc.route.leapAfterMillis", 1000L) * 1_000_000L;
    private static final long AFTER_ALONE = Long.getLong("pkc.route.leapAloneMillis", 0L) * 1_000_000L;
    private static final long AFTER_WORK = Long.getLong("pkc.route.leapAfterWork", 200_000L);
    static final int HELD_ROUNDS = 1;
    static final int CLIMB_SHARE = Integer.getInteger("pkc.route.leapClimbShare", 3);
    static final int MOST_CATCHES = 60;
    private static final int MOST_SCREENED = 20_000;
    static final long WORK = 60_000L;
    static final int PLANS = 200;
    static final double TRIES = 0.02;
    private static final int AT_ONCE = 4;
    private static final int WIDTH = 3;
    private static final int KEPT = 4 * WIDTH;
    private static final double STUCK = 0.004;
    private static final double USUAL_DROP = 0.06;
    private static final double LEAST_DROP = 0.03;
    private static final double MOST_DROP = 0.12;
    private static final double LANDS = 0.003;
    private static final double FAR = 0.6;
    private static final double BETTER = 0.005;

    private final Map<PlanKey, Screened> screened = new HashMap<PlanKey, Screened>();
    private final Map<List<Integer>, Way> ways = new HashMap<List<Integer>, Way>();

    static long after(boolean crewed, boolean timely) {
        return crewed ? AFTER_NANOS : timely ? AFTER_ALONE : AFTER_WORK;
    }

    private static PlanKey name(int target, PlanDraft draft) {
        return PlanDeadEnds.whole(draft.path).with(target);
    }

    synchronized Screened screened(int target, PlanDraft draft) {
        return CATCHES ? screened.get(name(target, draft)) : null;
    }

    synchronized void screened(int target, PlanDraft draft, Screened known) {
        if (CATCHES && screened.size() < MOST_SCREENED) {
            screened.put(name(target, draft), known);
        }
    }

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
        int[] taken = new int[2];
        for (List<Integer> order : orders) {
            if (taken[catches(order) ? 1 : 0]++ >= AT_ONCE) {
                continue;
            }
            Way way = ways.get(order);
            way.stepped.put(target, way.miss(target));
            PlanLeaves leaves = new PlanLeaves(way.best.get(target).get(0).draft.path.size());
            List<Seen> best = way.best.get(target);
            for (Seen seen : catches(order) ? sooner(best) : best.subList(0, Math.min(WIDTH, best.size()))) {
                stretched(leaves, seen.draft);
            }
            out.add(new Leap(order, target + 1, target + way.needs(target), leaves));
        }
        return out;
    }

    private static List<Seen> sooner(List<Seen> best) {
        Map<Integer, Integer> times = new HashMap<Integer, Integer>();
        List<Seen> out = new ArrayList<Seen>();
        for (int most = 1; most <= WIDTH; most++) {
            for (Seen seen : best) {
                int before = times.getOrDefault(seen.draft.ticks, 0);
                if (out.size() < WIDTH + 1 && before < most && !out.contains(seen)) {
                    times.put(seen.draft.ticks, before + 1);
                    out.add(seen);
                }
            }
        }
        return out;
    }

    private static boolean catches(List<Integer> order) {
        return !order.isEmpty() && order.get(order.size() - 1) < 0;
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

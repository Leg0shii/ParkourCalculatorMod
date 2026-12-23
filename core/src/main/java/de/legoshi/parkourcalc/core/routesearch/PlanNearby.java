package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class PlanNearby {

    static final int RANK = Integer.getInteger("pkc.plan.nearbyRank", 8);
    static final boolean ALWAYS = Boolean.getBoolean("pkc.plan.nearbyAlways");
    static final double LOST = 1.0;
    private static final double LONGER = 0.15;
    private static final double SHORTER = 0.03;
    private static final double MOST = 0.1;
    private static final int KEPT = 128;

    private static final class Order {
        private final int[][] stays = new int[KEPT][];
        private final double[] misses = new double[KEPT];
        private int size;
        private int next;

        synchronized boolean far(int[] stay) {
            for (int i = 0; i < size; i++) {
                if (misses[i] - gain(stays[i], stay) > MOST) {
                    return true;
                }
            }
            return false;
        }

        synchronized void tell(int[] stay, double miss) {
            stays[next] = stay;
            misses[next] = miss;
            next = (next + 1) % KEPT;
            size = Math.min(KEPT, size + 1);
        }

        private static double gain(int[] from, int[] to) {
            double out = 0.0;
            for (int i = 0; i < from.length; i++) {
                int more = to[i] - from[i];
                out += more > 0 ? LONGER * more : -SHORTER * more;
            }
            return out;
        }
    }

    private final Map<List<Object>, Order> orders = new ConcurrentHashMap<List<Object>, Order>();

    private Order of(PlanDraft draft) {
        return orders.computeIfAbsent(PlanTimings.contacts(draft), k -> new Order());
    }

    private static int[] stay(PlanDraft draft) {
        int legs = draft.path.size();
        int[] out = new int[legs + 2];
        int landed = 0;
        for (int i = 0; i < legs; i++) {
            PlanTree.Landing landing = draft.path.get(i);
            out[i] = landing.leg.leave - landed;
            landed = landing.tick;
        }
        out[legs] = draft.grab.enter - draft.path.get(legs - 1).leg.leave;
        out[legs + 1] = draft.grab.touch - draft.grab.enter;
        return out;
    }

    boolean far(PlanDraft draft) {
        return RANK > 0 && draft.grab != null && of(draft).far(stay(draft));
    }

    void screened(PlanDraft draft, double miss) {
        if (RANK > 0 && draft.grab != null && miss > MOST && miss < LOST) {
            of(draft).tell(stay(draft), miss);
        }
    }
}

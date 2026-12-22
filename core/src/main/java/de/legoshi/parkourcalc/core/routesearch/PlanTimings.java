package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class PlanTimings {

    static final int RANK = Integer.getInteger("pkc.plan.farRank", 12);
    private static final int PATIENCE = Integer.getInteger("pkc.plan.farPatience", 8);
    private static final double FAR = Double.parseDouble(System.getProperty("pkc.plan.far", "0.06"));
    private static final double CLOSER = 1.0e-3;

    static final class Order {
        private double nearest = Double.MAX_VALUE;
        private int idle;

        synchronized boolean far() {
            return idle >= PATIENCE && nearest > FAR;
        }

        synchronized void screened(double miss) {
            if (miss < nearest - CLOSER) {
                nearest = miss;
                idle = 0;
            } else {
                idle++;
            }
        }
    }

    private final Map<List<Object>, Order> orders = new ConcurrentHashMap<List<Object>, Order>();

    Order of(PlanDraft draft, int target) {
        List<Object> key = contacts(draft);
        key.add(target);
        return orders.computeIfAbsent(key, k -> new Order());
    }

    static List<Object> contacts(PlanDraft draft) {
        List<Object> key = new ArrayList<Object>();
        for (PlanTree.Landing landing : draft.path) {
            key.add(PlanOrders.contact(landing));
            key.add(landing.leg.floor);
            key.add(landing.leg.exit);
            key.add(landing.leg.bumped());
        }
        return key;
    }
}

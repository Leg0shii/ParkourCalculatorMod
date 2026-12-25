package de.legoshi.parkourcalc.core.route.hop;

import java.util.HashMap;
import java.util.Map;

final class HopTrail {

    private static final int TRIES = 30;
    private static final int OFTEN = 200;
    private static final int SMALL = 500;

    private static final class Place {
        private int tried;
        private int late;
        private final Map<Integer, Integer> next = new HashMap<Integer, Integer>();
    }

    private final Map<Integer, Place> places = new HashMap<Integer, Place>();
    private int turn;
    private boolean over;

    private Place place(HopNode home) {
        return places.computeIfAbsent(home.place(), key -> new Place());
    }

    int late(HopNode node) {
        Place place = places.get(node.home.place());
        return place == null || over ? 0 : Math.max(0, node.home.score + place.late - node.score);
    }

    boolean ends() {
        boolean was = over;
        over = true;
        return !was;
    }

    void tried(HopNode node) {
        if (++turn < SMALL) {
            return;
        }
        place(node.home).tried++;
        if (turn % OFTEN == 0) {
            weigh();
        }
    }

    void reached(HopNode node) {
        if (node.home == node && node.before != null) {
            place(node.before.home).next.merge(node.place(), node.score - node.before.home.score, Math::min);
        }
    }

    private void weigh() {
        for (boolean moved = true; moved; ) {
            moved = false;
            for (Place place : places.values()) {
                int late = place.tried / TRIES;
                for (Map.Entry<Integer, Integer> way : place.next.entrySet()) {
                    Place to = places.get(way.getKey());
                    late = Math.min(late, way.getValue() + (to == null ? 0 : to.late));
                }
                moved |= late > place.late;
                place.late = Math.max(late, place.late);
            }
        }
    }
}

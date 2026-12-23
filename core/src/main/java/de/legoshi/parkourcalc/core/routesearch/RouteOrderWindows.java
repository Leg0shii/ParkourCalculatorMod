package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class RouteOrderWindows {

    private static final int MOST = 400;
    private static final int SETTLES = 2;

    private static final class Window {
        final double[][] places;
        final List<Integer> way;
        List<RouteOrderLabel> chain;

        private Window(double[][] places, List<Integer> way) {
            this.places = places;
            this.way = way;
        }

        private int ticks() {
            return places.length - 1;
        }

        private int same(double[][] other) {
            int t = 0;
            while (t < places.length && t < other.length && places[t][0] == other[t][0] && places[t][1] == other[t][1] && places[t][2] == other[t][2]) {
                t++;
            }
            return t - 1;
        }
    }

    private final Map<List<Integer>, Window> windows = new HashMap<List<Integer>, Window>();
    private final List<Window> read = new ArrayList<Window>();

    synchronized void add(double[][] places, List<Integer> way) {
        Window known = windows.get(way);
        if (way.isEmpty() || known == null && windows.size() >= MOST || known != null && known.ticks() <= places.length - 1) {
            return;
        }
        windows.put(way, new Window(places, way));
    }

    synchronized int size() {
        return windows.size();
    }

    private synchronized List<Window> near(List<RouteOrderLabel> route, int most) {
        Map<Integer, Integer> last = new HashMap<Integer, Integer>();
        List<Integer> order = new ArrayList<Integer>();
        for (RouteOrderLabel to : route) {
            if (to.surface >= 0 && !to.ends) {
                last.put(to.surface, to.tick);
                order.add(to.surface);
            }
        }
        List<Window> out = new ArrayList<Window>();
        Map<Window, Integer> gains = new HashMap<Window, Integer>();
        for (Window window : windows.values()) {
            int gain = last.getOrDefault(window.way.get(window.way.size() - 1), 0) - window.ticks();
            boolean known = window.way.size() <= order.size() && window.way.equals(order.subList(0, window.way.size()));
            if (gain > 0 && !known) {
                gains.put(window, gain);
                out.add(window);
            }
        }
        out.sort(Comparator.comparingInt((Window w) -> -gains.get(w)).thenComparingInt(Window::ticks));
        return new ArrayList<Window>(out.subList(0, Math.min(most, out.size())));
    }

    List<List<RouteOrderLabel>> chains(RouteOrder search, double[][] places, List<RouteOrderLabel> traced, List<RouteOrderLabel> route, int most, BooleanSupplier stopped) {
        Window base = new Window(places, Collections.<Integer>emptyList());
        base.chain = traced;
        List<List<RouteOrderLabel>> out = new ArrayList<List<RouteOrderLabel>>();
        for (Window window : near(route, most)) {
            if (stopped.getAsBoolean()) {
                return out;
            }
            List<RouteOrderLabel> chain = window.chain;
            if (chain == null) {
                RouteOrderLabel at = begins(window, base);
                RouteOrderLabel end = search.traced(window.places, at);
                chain = end == null ? Collections.<RouteOrderLabel>emptyList() : end.chain();
                synchronized (this) {
                    window.chain = chain;
                    read.add(window);
                }
            }
            out.add(chain);
        }
        return out;
    }

    private synchronized RouteOrderLabel begins(Window window, Window base) {
        RouteOrderLabel best = null;
        List<Window> all = new ArrayList<Window>(read);
        all.add(base);
        for (Window other : all) {
            int same = window.same(other.places);
            for (RouteOrderLabel to : other.chain) {
                if (to.x != null && !to.ends && to.tick + SETTLES <= same && (best == null || to.tick > best.tick)) {
                    best = to;
                }
            }
        }
        return best;
    }

    static Set<RouteOrderLabel> landings(List<List<RouteOrderLabel>> chains, List<RouteOrderLabel> route) {
        Set<List<Integer>> known = new HashSet<List<Integer>>();
        List<Integer> order = new ArrayList<Integer>();
        for (RouteOrderLabel to : route) {
            order.add(to.surface);
            known.add(new ArrayList<Integer>(order));
        }
        Set<RouteOrderLabel> out = new LinkedHashSet<RouteOrderLabel>();
        for (List<RouteOrderLabel> chain : chains) {
            order.clear();
            for (RouteOrderLabel to : chain) {
                order.add(to.surface);
                if (to.surface >= 0 && !to.ends && !known.contains(order)) {
                    out.add(to);
                }
            }
        }
        return out;
    }
}

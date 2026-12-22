package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class RouteShelf {

    static final class Route {
        final int[] keys;
        final float[] yaws;
        final double score;

        private Route(int[] keys, float[] yaws, double score) {
            this.keys = keys;
            this.yaws = yaws;
            this.score = score;
        }
    }

    private final int room;
    private final List<Route> routes = new ArrayList<Route>();
    private volatile double bar = Double.MAX_VALUE;

    RouteShelf(int room) {
        this.room = room;
    }

    void put(int[] keys, float[] yaws, double score) {
        if (score >= bar) {
            return;
        }
        synchronized (this) {
            for (Route known : routes) {
                if (Arrays.equals(known.keys, keys)) {
                    if (known.score <= score) {
                        return;
                    }
                    routes.remove(known);
                    break;
                }
            }
            int at = 0;
            while (at < routes.size() && routes.get(at).score <= score) {
                at++;
            }
            routes.add(at, new Route(keys.clone(), yaws.clone(), score));
            if (routes.size() > room) {
                routes.remove(room);
            }
            bar = routes.size() < room ? Double.MAX_VALUE : routes.get(room - 1).score;
        }
    }

    synchronized double least() {
        return routes.isEmpty() ? Double.MAX_VALUE : routes.get(0).score;
    }

    synchronized List<Route> best() {
        return new ArrayList<Route>(routes);
    }
}

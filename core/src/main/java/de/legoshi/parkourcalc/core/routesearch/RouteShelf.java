package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class RouteShelf {

    static final class Route {
        final int[] keys;
        final float[] yaws;
        final double score;
        final double[] way;

        private Route(int[] keys, float[] yaws, double score, double[] way) {
            this.keys = keys;
            this.yaws = yaws;
            this.score = score;
            this.way = way;
        }
    }

    private static final double APART = Double.parseDouble(System.getProperty("pkc.route.shelfApart", "0.1"));
    private static final double HEIGHT_COUNTS = 20.0;

    private final int room;
    private final List<Route> routes = new ArrayList<Route>();
    private volatile double bar = Double.MAX_VALUE;

    RouteShelf(int room) {
        this.room = room;
    }

    void put(int[] keys, float[] yaws, double score) {
        put(keys, yaws, score, null);
    }

    void put(int[] keys, float[] yaws, double score, double[] way) {
        if (score >= bar) {
            return;
        }
        synchronized (this) {
            for (Route known : routes) {
                if (known.score <= score && (Arrays.equals(known.keys, keys) || near(known.way, way))) {
                    return;
                }
            }
            routes.removeIf(known -> Arrays.equals(known.keys, keys) || near(known.way, way));
            int at = 0;
            while (at < routes.size() && routes.get(at).score <= score) {
                at++;
            }
            routes.add(at, new Route(keys.clone(), yaws.clone(), score, way));
            if (routes.size() > room) {
                routes.remove(room);
            }
            bar = routes.size() < room ? Double.MAX_VALUE : routes.get(room - 1).score;
        }
    }

    private static boolean near(double[] a, double[] b) {
        if (APART <= 0.0 || a == null || b == null || a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (Math.abs(a[i] - b[i]) > APART) {
                return false;
            }
        }
        return true;
    }

    static double[] way(FastPlayer[] played) {
        double[] way = new double[4 * played.length];
        for (int t = 0; t < played.length; t++) {
            if (played[t] != null) {
                way[4 * t] = played[t].posX;
                way[4 * t + 1] = played[t].posZ;
                way[4 * t + 2] = HEIGHT_COUNTS * played[t].posY;
                way[4 * t + 3] = played[t].onGround ? 1.0 : 0.0;
            }
        }
        return way;
    }

    synchronized double least() {
        return routes.isEmpty() ? Double.MAX_VALUE : routes.get(0).score;
    }

    synchronized List<Route> best() {
        return new ArrayList<Route>(routes);
    }
}

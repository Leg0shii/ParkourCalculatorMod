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
        final double other;
        final double[] way;

        private Route(int[] keys, float[] yaws, double score, double other, double[] way) {
            this.keys = keys;
            this.yaws = yaws;
            this.score = score;
            this.other = other;
            this.way = way;
        }

        private double rank(boolean second) {
            return second ? other : score;
        }

        private boolean same(int[] otherKeys, double[] otherWay) {
            return Arrays.equals(keys, otherKeys) || near(way, otherWay);
        }
    }

    private static final double APART = Double.parseDouble(System.getProperty("pkc.route.shelfApart", "0.1"));
    private static final double HEIGHT_COUNTS = 20.0;
    private static final double LEVEL = 0.01;
    private static final double GAIN = 0.98;
    private static final int KIND_ROOM = Integer.getInteger("pkc.route.shelfKind", 2);

    private final int room;
    private final List<Route> routes = new ArrayList<Route>();
    private final List<Route> seconds = new ArrayList<Route>();
    private volatile double bar = Double.MAX_VALUE;
    private volatile double secondBar = Double.MAX_VALUE;
    private volatile long gainedAt = System.nanoTime();

    RouteShelf(int room) {
        this.room = room;
    }

    boolean quiet(long since, long nanos) {
        return System.nanoTime() - Math.max(since, gainedAt) > nanos;
    }

    void put(int[] keys, float[] yaws, double score) {
        put(keys, yaws, score, Double.MAX_VALUE, null);
    }

    void put(int[] keys, float[] yaws, double score, double other, double[] way) {
        if (score >= bar && other >= secondBar) {
            return;
        }
        Route route = new Route(keys.clone(), yaws.clone(), score, other, way);
        synchronized (this) {
            if (routes.isEmpty() || score < GAIN * routes.get(0).score) {
                gainedAt = System.nanoTime();
            }
            bar = add(routes, route, false);
            secondBar = other == Double.MAX_VALUE ? secondBar : add(seconds, route, true);
        }
    }

    private double add(List<Route> ranked, Route route, boolean second) {
        double rank = route.rank(second);
        boolean better = true;
        for (Route known : ranked) {
            better &= known.rank(second) > rank || !known.same(route.keys, route.way);
        }
        if (better) {
            ranked.removeIf(known -> known.same(route.keys, route.way));
            int at = 0;
            while (at < ranked.size() && ranked.get(at).rank(second) <= rank) {
                at++;
            }
            ranked.add(at, route);
            thin(ranked, route);
            if (ranked.size() > room) {
                ranked.remove(room);
            }
        }
        return ranked.size() < room ? Double.MAX_VALUE : ranked.get(room - 1).rank(second);
    }

    private static void thin(List<Route> ranked, Route route) {
        int alike = 0;
        for (int i = 0; i < ranked.size(); i++) {
            if (KIND_ROOM > 0 && level(ranked.get(i).way, route.way) && ++alike > KIND_ROOM) {
                ranked.remove(i);
                return;
            }
        }
    }

    private static boolean level(double[] a, double[] b) {
        if (a == null || b == null || a.length != b.length) {
            return false;
        }
        for (int i = 2; i < a.length; i += 4) {
            if (Math.abs(a[i] - b[i]) > HEIGHT_COUNTS * LEVEL) {
                return false;
            }
        }
        return true;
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

    synchronized List<Route> all() {
        List<Route> out = new ArrayList<Route>(routes);
        for (Route route : seconds) {
            boolean known = false;
            for (Route r : routes) {
                known |= r.same(route.keys, route.way);
            }
            if (!known) {
                out.add(route);
            }
        }
        return out;
    }
}

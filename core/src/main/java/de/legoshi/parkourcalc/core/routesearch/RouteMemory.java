package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class RouteMemory {

    private static final int MOST_ROUTES = 6;
    private static final String ONLY_LOOKS = "turnRate";
    private static final Field[] STATE = state();

    public static final class Request {
        final FastWorld world;
        final FastWorld[] timeline;
        final FastPlayer start;
        final ConstraintGoal goal;

        public Request(FastWorld world, FastWorld[] timeline, FastPlayer start, ConstraintGoal goal) {
            this.world = world;
            this.timeline = timeline == null || timeline.length == 0 ? null : timeline;
            this.start = start.copy();
            this.goal = goal;
        }

        FastWorld at(int tick) {
            return timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)];
        }

        int landing(int[] keys, float[] yaws, int from) {
            FastPlayer p = start.copy();
            Movement189 movement = Movement189.on(world);
            WaveSearch.Goal reach = WaveRoute.reach(goal);
            for (int i = from; i < keys.length; i++) {
                p.yaw = yaws[i];
                movement.world(at(i - from));
                movement.tick(p, keys[i]);
                if (reach.reached(p)) {
                    return i - from + 1;
                }
            }
            return -1;
        }
    }

    public static final class Route {
        public final int[] keys;
        public final float[] yaws;

        Route(int[] keys, float[] yaws) {
            this.keys = keys;
            this.yaws = yaws;
        }

        boolean better(Route other, float facing) {
            return other == null || keys.length < other.keys.length
                    || keys.length == other.keys.length && PlanCalm.rate(facing, yaws) < PlanCalm.rate(facing, other.yaws);
        }
    }

    static final class Place {
        final Request request;
        final List<Route> routes = new ArrayList<Route>();
        RouteAheadSearch search;

        Place(Request request) {
            this.request = request;
        }

        void keep(Route route) {
            for (Route r : routes) {
                if (Arrays.equals(r.keys, route.keys) && Arrays.equals(r.yaws, route.yaws)) {
                    return;
                }
            }
            routes.add(route);
            routes.sort((a, b) -> a.better(b, request.start.yaw) ? -1 : b.better(a, request.start.yaw) ? 1 : 0);
            if (routes.size() > MOST_ROUTES) {
                routes.remove(routes.size() - 1);
            }
        }
    }

    private final List<Place> places = new ArrayList<Place>();

    public synchronized void clear() {
        for (Place place : places) {
            drop(place);
        }
        places.clear();
    }

    synchronized void keep(Place place, Route route) {
        if (places.contains(place) && place.request.landing(route.keys, route.yaws, 0) == route.keys.length) {
            place.keep(new Route(route.keys.clone(), route.yaws.clone()));
        }
    }

    static void drop(Place place) {
        RouteAheadSearch search = place.search;
        place.search = null;
        if (search != null) {
            search.close();
        }
    }

    private static Field[] state() {
        List<Field> out = new ArrayList<Field>();
        for (Field field : FastPlayer.class.getFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && !field.getName().equals(ONLY_LOOKS)) {
                out.add(field);
            }
        }
        return out.toArray(new Field[0]);
    }

    static boolean sameState(FastPlayer a, FastPlayer b) {
        try {
            for (Field field : STATE) {
                if (!field.get(a).equals(field.get(b))) {
                    return false;
                }
            }
            return true;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

}

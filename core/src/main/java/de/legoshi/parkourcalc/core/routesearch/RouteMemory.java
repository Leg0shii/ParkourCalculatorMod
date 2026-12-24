package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public class RouteMemory {

    private static final int MOST_ROUTES = 6;
    private static final int MOST_PLACES = Integer.getInteger("pkc.route.memoryPlaces", 12);
    private static final int SIDE = 12;
    private static final double SAME_PLACE = 0.3;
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

        Request copy() {
            Map<FastWorld, FastWorld> known = new IdentityHashMap<FastWorld, FastWorld>();
            FastWorld[] own = timeline == null ? null : new FastWorld[Math.min(timeline.length, WindowRollout.MAX_TICKS + 1)];
            for (int i = 0; own != null && i < own.length; i++) {
                own[i] = known.computeIfAbsent(timeline[i], FastWorld::copy);
            }
            return new Request(known.computeIfAbsent(world, FastWorld::copy), own, start, goal);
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
        volatile boolean chained;
        private int calmTicks;
        private int calmSteps;

        Place(Request request) {
            this.request = request;
        }

        synchronized int calmStep(int ticks) {
            return ticks == calmTicks ? calmSteps : 0;
        }

        synchronized void calmed(int ticks) {
            calmSteps = calmStep(ticks) + 1;
            calmTicks = ticks;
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

    public synchronized void remember(Request request, int[] keys, float[] yaws) {
        int ticks = request.landing(keys, yaws, 0);
        if (ticks > 0) {
            place(request).keep(new Route(Arrays.copyOf(keys, ticks), Arrays.copyOf(yaws, ticks)));
        }
    }

    synchronized void keep(Place place, Route route) {
        if (places.contains(place) && place.request.landing(route.keys, route.yaws, 0) == route.keys.length) {
            place.keep(new Route(route.keys.clone(), route.yaws.clone()));
        }
    }

    synchronized List<Route> routes(Place place) {
        return new ArrayList<Route>(place.routes);
    }

    public synchronized boolean startsAt(double x, double y, double z) {
        for (Place place : places) {
            FastPlayer p = place.request.start;
            if (!place.routes.isEmpty() && p.posX == x && p.posY == y && p.posZ == z) {
                return true;
            }
        }
        return false;
    }

    synchronized Route best(Place place) {
        return place.routes.isEmpty() ? null : place.routes.get(0);
    }

    public synchronized Route recall(Request request) {
        Route best = null;
        for (Place place : places) {
            for (Route route : place.routes) {
                for (int from : near(place.request, route, request.start, SAME_PLACE)) {
                    int left = route.keys.length - from;
                    int ticks = best != null && left > best.keys.length ? -1 : request.landing(route.keys, route.yaws, from);
                    if (ticks > 0) {
                        Route found = new Route(Arrays.copyOfRange(route.keys, from, from + ticks), Arrays.copyOfRange(route.yaws, from, from + ticks));
                        best = found.better(best, request.start.yaw) ? found : best;
                    }
                }
            }
        }
        return best;
    }

    Route repair(Request request) {
        RouteAheadRepair repair = new RouteAheadRepair(request);
        synchronized (this) {
            for (int i = places.size() - 1; i >= 0; i--) {
                for (Route route : places.get(i).routes) {
                    repair.add(places.get(i).request, route);
                }
            }
        }
        return repair.best();
    }

    private static List<Integer> near(Request old, Route route, FastPlayer start, double reach) {
        List<Integer> out = new ArrayList<Integer>();
        FastPlayer p = old.start.copy();
        Movement189 movement = Movement189.on(old.world);
        for (int i = 0; i < route.keys.length; i++) {
            if (Math.abs(p.posX - start.posX) <= reach && Math.abs(p.posY - start.posY) <= reach && Math.abs(p.posZ - start.posZ) <= reach) {
                out.add(i);
            }
            p.yaw = route.yaws[i];
            movement.world(old.at(i));
            movement.tick(p, route.keys[i]);
        }
        return out;
    }

    synchronized Place place(Request request) {
        Place found = find(request);
        if (found == null) {
            found = new Place(request.copy());
        } else {
            places.remove(found);
        }
        places.add(found);
        while (places.size() > MOST_PLACES) {
            drop(places.remove(0));
        }
        return found;
    }

    synchronized List<Place> places() {
        return new ArrayList<Place>(places);
    }

    private Place find(Request request) {
        for (int i = places.size() - 1; i >= 0; i--) {
            if (same(places.get(i).request, request)) {
                return places.get(i);
            }
        }
        return null;
    }

    static void drop(Place place) {
        RouteAheadSearch search = place.search;
        place.search = null;
        if (search != null) {
            search.close();
        }
    }

    static boolean same(Request a, Request b) {
        return sameState(a.start, b.start) && sameGoal(a.goal, b.goal) && sameBlocks(a, b);
    }

    static boolean sameGoal(ConstraintGoal a, ConstraintGoal b) {
        boolean same = a.constraints().size() == b.constraints().size() && sameCorners(a.region(), b.region());
        for (int i = 0; same && i < a.constraints().size(); i++) {
            same = same(a.constraints().get(i), b.constraints().get(i));
        }
        return same;
    }

    private static boolean same(Constraint a, Constraint b) {
        if (a.getField() != b.getField() || a.isRange() != b.isRange()) {
            return false;
        }
        return a.isRange() ? a.getLo() == b.getLo() && a.getHi() == b.getHi() && a.isLoInclusive() == b.isLoInclusive() && a.isHiInclusive() == b.isHiInclusive()
                : a.getOp() == b.getOp() && a.getValue() == b.getValue();
    }

    private static boolean sameCorners(AABB a, AABB b) {
        return Double.compare(a.min.x, b.min.x) == 0 && Double.compare(a.min.y, b.min.y) == 0 && Double.compare(a.min.z, b.min.z) == 0
                && Double.compare(a.max.x, b.max.x) == 0 && Double.compare(a.max.y, b.max.y) == 0 && Double.compare(a.max.z, b.max.z) == 0;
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

    static boolean sameBlocks(Request a, Request b) {
        AABB goal = PlanArea.closed(a.goal.region(), a.start);
        int[] low = {edge(a.start.posX, goal.min.x, -1), edge(a.start.posY, goal.min.y, -1), edge(a.start.posZ, goal.min.z, -1)};
        int[] high = {edge(a.start.posX, goal.max.x, 1), edge(a.start.posY, goal.max.y, 1), edge(a.start.posZ, goal.max.z, 1)};
        Map<BlockKind, BlockKind> equal = new IdentityHashMap<BlockKind, BlockKind>();
        if (!sameBlocks(a.world, b.world, low, high, equal)) {
            return false;
        }
        FastWorld seenA = a.world;
        FastWorld seenB = b.world;
        for (int t = 0; t <= WindowRollout.MAX_TICKS; t++) {
            if (a.at(t) != seenA || b.at(t) != seenB) {
                seenA = a.at(t);
                seenB = b.at(t);
                if (!sameBlocks(seenA, seenB, low, high, equal)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int edge(double at, double goal, int way) {
        double far = Double.isNaN(goal) || Double.isInfinite(goal) || (goal - at) * way < 0.0 ? at : goal;
        return WindowScene.floor(far) + way * SIDE;
    }

    private static boolean sameBlocks(FastWorld a, FastWorld b, int[] low, int[] high, Map<BlockKind, BlockKind> equal) {
        if (a == b) {
            return true;
        }
        for (int y = low[1]; y <= high[1]; y++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int x = low[0]; x <= high[0]; x++) {
                    BlockKind one = a.at(x, y, z);
                    BlockKind two = b.at(x, y, z);
                    if (one != two && equal.get(one) != two) {
                        if (!one.equals(two)) {
                            return false;
                        }
                        equal.put(one, two);
                    }
                }
            }
        }
        return true;
    }
}

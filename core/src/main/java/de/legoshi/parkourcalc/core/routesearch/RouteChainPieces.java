package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainPieces {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.pieces"));
    private static final int MOST_HOPS = Integer.getInteger("pkc.route.piecesHops", 3);
    private static final int MOST_ONWARDS = Integer.getInteger("pkc.route.piecesOnwards", 8);
    private static final int LONGEST = Integer.getInteger("pkc.route.piecesLongest", 60);
    private static final double SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesSeconds", "0.6"));
    private static final double ONWARDS_SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesOnwardsSeconds", "1.5"));
    private static final double FOLLOWS_SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesFollowsSeconds", "0.4"));
    private static final double FAST = 0.36;
    private static final boolean TRACE = Boolean.getBoolean("pkc.route.piecesTrace");
    private static final int LEAST = 5;
    private static final double SIDE = 0.15;
    private static final double SPOT = 1.0;

    private static final class Piece {
        final int from;
        final int first;
        final int last;
        final boolean onSpot;
        final List<Object> key;
        Route on;
        FastPlayer[] begun;
        int left = MOST_ONWARDS;

        final double waste;

        private Piece(int from, int first, int last, boolean onSpot, double waste, List<Object> key) {
            this.waste = waste;
            this.from = from;
            this.first = first;
            this.last = last;
            this.onSpot = onSpot;
            this.key = key;
        }
    }

    private static final class Route {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] states;
        final List<Integer> stands = new ArrayList<Integer>();

        private Route(int[] keys, float[] yaws, FastPlayer[] states) {
            this.keys = keys;
            this.yaws = yaws;
            this.states = states;
            stands.add(0);
            for (int t = 1; t < states.length; t++) {
                if (states[t].onGround && !states[t - 1].onGround) {
                    stands.add(t);
                }
            }
        }

        int ticks() {
            return states.length - 1;
        }
    }

    private static final class Sooner {
        FastPlayer[] states;
        int ticks;
        boolean joins;

        volatile long until;

        private Sooner(int ticks, double seconds) {
            this.ticks = ticks;
            until = System.nanoTime() + (long) (seconds * 1.0e9);
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private final BooleanSupplier over;
    private final BiConsumer<int[], float[]> found;
    private final Set<List<Object>> asked = new HashSet<List<Object>>();
    private final List<Piece> pieces = new ArrayList<Piece>();
    private final List<Piece> onwards = new ArrayList<Piece>();
    private Route route;
    private int tries;
    private int sooner;
    private int joined;
    private int won;
    private long spent;
    private final StringBuilder trace = new StringBuilder();

    RouteChainPieces(IntFunction<FastWorld> worlds, RouteGoal goal, BooleanSupplier over, BiConsumer<int[], float[]> found) {
        this.worlds = worlds;
        this.goal = goal;
        this.over = over;
        this.found = found;
    }

    synchronized void meet(int[] keys, float[] yaws, FastPlayer[] states) {
        if (route != null && route.ticks() <= states.length - 1) {
            return;
        }
        route = new Route(keys, yaws, states);
        pieces.clear();
        for (int first = 0; first < route.stands.size(); first++) {
            for (int last = first + 1; last < Math.min(route.stands.size(), first + 1 + MOST_HOPS); last++) {
                int from = route.stands.get(first);
                int to = route.stands.get(last);
                if (to - from < LEAST || to - from > LONGEST || wet(from, to)) {
                    continue;
                }
                Piece piece = new Piece(from, first, last, onSpot(first, last), waste(from, to), key(from, to));
                if (!asked.contains(piece.key)) {
                    pieces.add(piece);
                }
            }
        }
        pieces.sort(Comparator.comparing((Piece piece) -> !piece.onSpot).thenComparingDouble(piece -> -piece.waste));
    }

    private boolean onSpot(int first, int last) {
        for (int k = first; k < last; k++) {
            FastPlayer a = route.states[route.stands.get(k)];
            FastPlayer b = route.states[route.stands.get(k + 1)];
            if (last > first + 1 && Math.abs(a.posY - b.posY) < SIDE && Far.of(a.posX - b.posX, a.posZ - b.posZ) < SPOT) {
                return true;
            }
        }
        return false;
    }

    private double waste(int from, int to) {
        FastPlayer a = route.states[from];
        FastPlayer b = route.states[to];
        return to - from - Far.of(a.posX - b.posX, a.posZ - b.posZ) / FAST;
    }

    private boolean wet(int from, int to) {
        for (int t = from; t <= to; t++) {
            if (route.states[t].inWater || route.states[t].inWeb) {
                return true;
            }
        }
        return false;
    }

    private List<Object> key(int from, int to) {
        FastPlayer a = route.states[from];
        FastPlayer b = route.states[to];
        return Arrays.<Object>asList(from == 0, a.posX, a.posZ, a.motionX, a.motionZ, a.yaw, to == route.ticks(), Math.round(b.posX / SIDE), Math.round(b.posY / SIDE), Math.round(b.posZ / SIDE), to - from);
    }

    synchronized boolean due() {
        return !pieces.isEmpty() || !onwards.isEmpty();
    }

    void step(RouteChainMap map) {
        Piece piece = next();
        if (piece == null) {
            return;
        }
        long t0 = System.nanoTime();
        Route on = piece.on;
        boolean more = piece.begun != null;
        int last = more ? piece.last + 1 + MOST_ONWARDS - piece.left : piece.last;
        Sooner now = ask(on, piece.from, last, piece.begun, map, more ? ONWARDS_SECONDS : SECONDS);
        synchronized (this) {
            sooner += !more && now.states != null ? 1 : 0;
            joined += now.joins ? 1 : 0;
            if (TRACE) {
                trace.append(String.format(Locale.ROOT, "%n    PIECE %d hops %d from %d ticks %d waste %.1f%s: %s%s %.2f s", on.ticks(), last - piece.first, piece.from, on.stands.get(last) - piece.from, piece.waste, piece.onSpot ? " spot" : "",
                        now.states == null ? "none" : "less " + (on.stands.get(last) - piece.from - now.ticks), now.joins ? " JOINED" : "", (System.nanoTime() - t0) / 1.0e9));
            }
            spent += System.nanoTime() - t0;
            if (now.states != null && !now.joins) {
                piece.left -= more ? 1 : 0;
                piece.begun = now.states;
                onwards.add(piece);
            }
        }
    }

    private synchronized Piece next() {
        if (!pieces.isEmpty()) {
            Piece piece = pieces.remove(0);
            asked.add(piece.key);
            piece.on = route;
            tries++;
            return piece;
        }
        while (!onwards.isEmpty()) {
            Piece piece = onwards.remove(0);
            int last = piece.last + 1 + MOST_ONWARDS - piece.left;
            if (piece.left > 0 && last < piece.on.stands.size() && !wets(piece.on, piece.from, piece.on.stands.get(last)) && !passed(piece.on)) {
                return piece;
            }
        }
        return null;
    }

    private static boolean wets(Route on, int from, int to) {
        for (int t = from; t <= to; t++) {
            if (on.states[t].inWater || on.states[t].inWeb) {
                return true;
            }
        }
        return false;
    }

    private boolean passed(Route on) {
        return route.ticks() < on.ticks() - LEAST;
    }

    private Sooner ask(Route on, int from, int last, FastPlayer[] begun, RouteChainMap map, double seconds) {
        int to = on.stands.get(last);
        boolean ends = to == on.ticks();
        Sooner out = new Sooner(to - from, seconds);
        RouteOrderLane lane = new RouteOrderLane(from == 0 ? worlds : t -> worlds.apply(from + t), ends ? goal : place(on.states[to]), map, 1, () -> out.joins || System.nanoTime() > out.until || over.getAsBoolean());
        lane.states = Arrays.copyOfRange(on.states, from, to + 1);
        if (begun != null) {
            lane.windows = new RouteOrderWindows();
            lane.windows.add(places(begun), landings(map, begun));
        }
        lane.found = way -> land(on, from, to, ends, way, out);
        lane.better(on.states[from].copy(), places(lane.states));
        return out;
    }

    private Route newest(Route on, int from, int to) {
        Route now;
        synchronized (this) {
            now = route;
        }
        return now != on && to <= now.ticks() && same(now.states[from], on.states[from]) && same(now.states[to], on.states[to]) ? now : on;
    }

    private static boolean same(FastPlayer a, FastPlayer b) {
        return a.posX == b.posX && a.posY == b.posY && a.posZ == b.posZ && a.motionX == b.motionX && a.motionY == b.motionY && a.motionZ == b.motionZ && a.yaw == b.yaw && a.onGround == b.onGround;
    }

    private void land(Route asked, int from, int to, boolean ends, PlanSearch.Given way, Sooner out) {
        if (way.keys.length >= out.ticks) {
            return;
        }
        out.ticks = way.keys.length;
        out.until = Math.max(out.until, System.nanoTime() + (long) (FOLLOWS_SECONDS * 1.0e9));
        Route on = newest(asked, from, to);
        int[] keys = Arrays.copyOf(on.keys, from + way.keys.length);
        float[] yaws = Arrays.copyOf(on.yaws, keys.length);
        System.arraycopy(way.keys, 0, keys, from, way.keys.length);
        System.arraycopy(way.yaws, 0, yaws, from, way.yaws.length);
        out.states = walked(on.states[from], keys, yaws, from);
        if (!ends) {
            RowsJoin.Result back = RowsJoin.join(worlds, on.states, on.keys, on.yaws, out.states[out.states.length - 1], keys.length, to, on.ticks());
            if (back.keys == null) {
                return;
            }
            int walked = keys.length;
            keys = Arrays.copyOf(keys, walked + back.keys.length);
            yaws = Arrays.copyOf(yaws, keys.length);
            System.arraycopy(back.keys, 0, keys, walked, back.keys.length);
            System.arraycopy(back.yaws, 0, yaws, walked, back.yaws.length);
        }
        if (keys.length < on.ticks()) {
            out.joins = true;
            synchronized (this) {
                won += on.ticks() - keys.length;
            }
            found.accept(keys, yaws);
        }
    }

    private FastPlayer[] walked(FastPlayer start, int[] keys, float[] yaws, int from) {
        FastPlayer[] out = new FastPlayer[keys.length - from + 1];
        FastPlayer at = start.copy();
        out[0] = at.copy();
        Movement189 movement = Movement189.on(worlds.apply(from));
        for (int t = from; t < keys.length; t++) {
            movement.world(worlds.apply(t));
            at.yaw = yaws[t];
            movement.tick(at, keys[t]);
            out[t + 1 - from] = at.copy();
        }
        return out;
    }

    private static RouteGoal place(FastPlayer p) {
        return new RouteChainSeams.Landing(new AABB(new Vec3dCore(p.posX - SIDE, p.posY, p.posZ - SIDE), new Vec3dCore(p.posX + SIDE, p.posY, p.posZ + SIDE)));
    }

    private static double[][] places(FastPlayer[] states) {
        double[][] out = new double[states.length][];
        for (int t = 0; t < out.length; t++) {
            FastPlayer p = states[t];
            out[t] = new double[]{p.posX, p.posY, p.posZ, p.onGround ? 1.0 : 0.0};
        }
        return out;
    }

    private static List<Integer> landings(RouteChainMap map, FastPlayer[] states) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 1; t < states.length; t++) {
            if (states[t].onGround && !states[t - 1].onGround) {
                RouteChainMap.Node node = map.under(states[t]);
                out.add(node == null ? PlanMap.NONE : node.surface);
            }
        }
        return out;
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "pieces %d asked, %d sooner, %d joined, %d ticks won, %d left, %.1f s", tries, sooner, joined, won, pieces.size(), spent / 1.0e9) + trace;
    }
}

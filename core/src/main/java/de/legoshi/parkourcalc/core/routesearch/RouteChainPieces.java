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
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class RouteChainPieces {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.pieces"));
    private static final int MOST_HOPS = Integer.getInteger("pkc.route.piecesHops", 3);
    private static final int MOST_ONWARDS = Integer.getInteger("pkc.route.piecesOnwards", 8);
    private static final int LONGEST = Integer.getInteger("pkc.route.piecesLongest", 60);
    private static final double SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesSeconds", "0.6"));
    private static final double ONWARDS_SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesOnwardsSeconds", "1.5"));
    private static final double FOLLOWS_SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesFollowsSeconds", "0.4"));
    private static final int BLOCK = Integer.getInteger("pkc.route.piecesBlock", 0);
    private static final double BLOCK_SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesBlockSeconds", "3"));
    private static final double BLOCK_FOLLOWS = Double.parseDouble(System.getProperty("pkc.route.piecesBlockFollows", "1.2"));
    private static final boolean BLOCKS_FIRST = !"false".equals(System.getProperty("pkc.route.piecesBlocksFirst"));
    private static final double GRID = Double.parseDouble(System.getProperty("pkc.route.piecesGrid", "0"));
    private static final double FAST = 0.36;
    private static final int PLANNED = Integer.getInteger("pkc.route.piecesPlan", 0);
    private static final int PLAN_HOPS = Integer.getInteger("pkc.route.piecesPlanHops", 4);
    private static final int PLAN_LEAST = Integer.getInteger("pkc.route.piecesPlanLeast", 20);
    private static final double PLAN_SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesPlanSeconds", "3"));
    private static final double PLAN_ON_SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesPlanOnSeconds", "5"));
    private static final int PLAN_ON = Integer.getInteger("pkc.route.piecesPlanOn", 3);
    private static final int PLAN_LONGEST = Integer.getInteger("pkc.route.piecesPlanLongest", 70);
    private static final double PLAN_SIDE = Double.parseDouble(System.getProperty("pkc.route.piecesPlanSide", "0.5"));
    private static final boolean CARRIES = !"false".equals(System.getProperty("pkc.route.piecesCarry"));
    private static final int CARRIED_HOPS = Integer.getInteger("pkc.route.piecesCarryHops", 6);
    private static final double CARRY_SECONDS = Double.parseDouble(System.getProperty("pkc.route.piecesCarrySeconds", "0.8"));
    private static final boolean TRACE = Boolean.getBoolean("pkc.route.piecesTrace");
    private static final int LEAST = 5;
    private static final double SIDE = 0.15;
    private static final double CLOSE = 0.02;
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
        boolean block;
        int until;
        int plan;
        boolean window;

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
            if (stands.get(stands.size() - 1) < states.length - 1) {
                stands.add(states.length - 1);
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
        boolean late;
        Route on;
        int until;
        int[] keys;
        float[] yaws;
        final double follows;

        volatile long ends;

        private Sooner(int ticks, double seconds, double follows) {
            this.ticks = ticks;
            this.follows = follows;
            ends = System.nanoTime() + (long) (seconds * 1.0e9);
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private final BooleanSupplier over;
    private final BiConsumer<int[], float[]> found;
    private final Set<List<Object>> asked = new HashSet<List<Object>>();
    private final List<Piece> pieces = new ArrayList<Piece>();
    private final List<Piece> running = new ArrayList<Piece>();
    private final List<Piece> onwards = new ArrayList<Piece>();
    private Route route;
    private int tries;
    private int turns;
    private int sooner;
    private int joined;
    private int moved;
    private int carries;
    private int late;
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
        cut();
    }

    private void cut() {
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
        if (PLANNED > 0) {
            windows();
        }
        if (BLOCK > 0 && route.ticks() > BLOCK + BLOCK / 2) {
            blocks();
        }
        pieces.sort(Comparator.comparingInt(RouteChainPieces::rank).thenComparingDouble(piece -> -piece.waste));
    }

    private void windows() {
        for (int first = 0; first < route.stands.size(); first++) {
            for (int last = first + 1; last < Math.min(route.stands.size(), first + 1 + PLAN_HOPS); last++) {
                int from = route.stands.get(first);
                int to = route.stands.get(last);
                if (to - from < PLAN_LEAST || to - from > PLANNED || wet(from, to)) {
                    continue;
                }
                List<Object> key = new ArrayList<Object>(key(from, to));
                key.add("window");
                if (!asked.contains(key)) {
                    Piece piece = new Piece(from, first, last, false, waste(from, to), key);
                    piece.window = true;
                    pieces.add(piece);
                }
            }
        }
    }

    private int turn() {
        boolean windows = turns++ % 2 == 1;
        for (int i = 0; i < pieces.size(); i++) {
            if (pieces.get(i).window == windows) {
                return i;
            }
        }
        return 0;
    }

    private static int rank(Piece piece) {
        return piece.block ? BLOCKS_FIRST ? 0 : 1 : piece.onSpot ? BLOCKS_FIRST ? 1 : 0 : 2;
    }

    private void blocks() {
        int first = 0;
        while (first < route.stands.size() - 1) {
            int from = route.stands.get(first);
            int last = first;
            while (last + 1 < route.stands.size() && route.stands.get(last + 1) - from <= BLOCK && !wet(from, route.stands.get(last + 1))) {
                last++;
            }
            int to = route.stands.get(last);
            if (to - from > LONGEST || last - first > MOST_HOPS) {
                Piece piece = new Piece(from, first, last, false, waste(from, to), key(from, to));
                piece.block = true;
                if (!asked.contains(piece.key)) {
                    pieces.add(piece);
                }
            }
            int next = first + 1;
            while (next < last && route.stands.get(next) - from < BLOCK / 2) {
                next++;
            }
            first = next;
        }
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
        if (GRID > 0.0) {
            return Arrays.<Object>asList(from == 0, Math.round(a.posX / GRID), Math.round(a.posY / GRID), Math.round(a.posZ / GRID), Math.round(3.0 * a.motionX / GRID), Math.round(3.0 * a.motionZ / GRID), to == route.ticks(), Math.round(b.posX / SIDE), Math.round(b.posY / SIDE), Math.round(b.posZ / SIDE), to - from);
        }
        return Arrays.<Object>asList(from == 0, a.posX, a.posZ, a.motionX, a.motionZ, a.yaw, to == route.ticks(), Math.round(b.posX / SIDE), Math.round(b.posY / SIDE), Math.round(b.posZ / SIDE), to - from);
    }

    synchronized boolean due() {
        return !pieces.isEmpty() || !onwards.isEmpty();
    }

    synchronized int blocksDue() {
        int out = 0;
        for (Piece piece : pieces) {
            out += piece.block ? 1 : 0;
        }
        for (Piece piece : onwards) {
            out += piece.block ? 1 : 0;
        }
        return out;
    }

    void step(RouteChainMap map) {
        Piece piece = next();
        if (piece == null) {
            return;
        }
        try {
            step(piece, map);
        } finally {
            synchronized (this) {
                running.remove(piece);
            }
        }
    }

    private void step(Piece piece, RouteChainMap map) {
        long t0 = System.nanoTime();
        Route on = piece.on;
        boolean more = piece.begun != null;
        int last = more ? piece.last + 1 + MOST_ONWARDS - piece.left : piece.last;
        int span = on.stands.get(last) - piece.from;
        boolean plans = piece.window;
        Sooner now = plans ? planned(on, piece.from, last, more ? PLAN_ON_SECONDS : PLAN_SECONDS) : ask(on, piece.from, last, piece.begun, map, piece.block ? BLOCK_SECONDS : more ? ONWARDS_SECONDS : SECONDS, piece.block ? BLOCK_FOLLOWS : FOLLOWS_SECONDS);
        boolean carried = CARRIES && (!plans || span - now.ticks >= PLAN_ON) && now.states != null && !now.joins && now.on != null && carried(now, map, plans);
        synchronized (this) {
            carries += carried ? 1 : 0;
            sooner += !more && now.states != null ? 1 : 0;
            joined += now.joins ? 1 : 0;
            if (TRACE) {
                trace.append(String.format(Locale.ROOT, "%n    PIECE %d hops %d from %d ticks %d waste %.1f%s: %s%s %.2f s", on.ticks(), last - piece.first, piece.from, on.stands.get(last) - piece.from, piece.waste, plans ? " plan" : piece.block ? " block" : piece.onSpot ? " spot" : "",
                        now.states == null ? "none" : "less " + (on.stands.get(last) - piece.from - now.ticks), carried ? " CARRIED" : now.joins ? " JOINED" : "", (System.nanoTime() - t0) / 1.0e9));
            }
            spent += System.nanoTime() - t0;
            if (now.late) {
                asked.remove(piece.key);
                cut();
            }
            if (now.states != null && !now.joins) {
                piece.left -= more ? 1 : 0;
                piece.begun = now.states;
                piece.plan = plans ? span - now.ticks : 0;
                onwards.add(piece);
            }
        }
    }

    private int apart() {
        for (int i = 0; i < pieces.size() && pieces.get(i).block == pieces.get(0).block; i++) {
            Piece piece = pieces.get(i);
            int until = route.stands.get(piece.last);
            if (running.stream().noneMatch(other -> piece.from < other.until && other.from < until)) {
                return i;
            }
        }
        return 0;
    }

    private synchronized Piece next() {
        onwards.sort(Comparator.comparing((Piece piece) -> !piece.block).thenComparingInt(piece -> -piece.plan));
        if (!pieces.isEmpty() && (onwards.isEmpty() || onwards.get(0).plan < PLAN_ON) && (pieces.get(0).block || onwards.isEmpty() || !onwards.get(0).block)) {
            Piece piece = pieces.remove(PLANNED > 0 && !pieces.get(0).block ? turn() : apart());
            piece.until = route.stands.get(piece.last);
            running.add(piece);
            asked.add(piece.key);
            piece.on = route;
            tries++;
            return piece;
        }
        while (!onwards.isEmpty()) {
            Piece piece = onwards.remove(0);
            int last = piece.last + 1 + MOST_ONWARDS - piece.left;
            if (piece.left > 0 && last < piece.on.stands.size() && (!piece.window || piece.plan >= PLAN_ON && piece.on.stands.get(last) - piece.from <= PLAN_LONGEST) && !wets(piece.on, piece.from, piece.on.stands.get(last)) && !passed(piece.on)) {
                piece.until = piece.on.stands.get(last);
                running.add(piece);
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

    private Sooner planned(Route on, int from, int last, double seconds) {
        int to = on.stands.get(last);
        boolean ends = to == on.ticks();
        Sooner out = new Sooner(to - from, seconds, FOLLOWS_SECONDS);
        plan(on.states[from], from, to - from, ends ? goal : place(on.states[to], PLAN_SIDE), () -> out.joins || System.nanoTime() > out.ends || over.getAsBoolean(), way -> land(on, from, to, ends, way, out));
        return out;
    }

    private void plan(FastPlayer at, int from, int most, RouteGoal to, BooleanSupplier done, Consumer<PlanSearch.Given> lands) {
        if (most < 2) {
            return;
        }
        FastWorld[] later = new FastWorld[most + 1];
        for (int t = 0; t < later.length; t++) {
            later[t] = worlds.apply(from + t);
        }
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.eager = true;
        c.maxWork = Long.MAX_VALUE;
        c.maxTicks = most - 1;
        c.cancelled = done;
        c.onRoute = (keys, yaws) -> lands.accept(new PlanSearch.Given(keys, yaws));
        new PlanSearch(later[0], later, at.copy(), to, c).run();
    }

    private Sooner ask(Route on, int from, int last, FastPlayer[] begun, RouteChainMap map, double seconds, double follows) {
        int to = on.stands.get(last);
        boolean ends = to == on.ticks();
        Sooner out = new Sooner(to - from, seconds, follows);
        RouteOrderLane lane = new RouteOrderLane(from == 0 ? worlds : t -> worlds.apply(from + t), ends ? goal : place(on.states[to]), map, 1, () -> out.joins || System.nanoTime() > out.ends || over.getAsBoolean());
        lane.states = Arrays.copyOfRange(on.states, from, to + 1);
        if (begun != null) {
            lane.windows = new RouteOrderWindows();
            lane.windows.add(places(begun), landings(map, begun));
        }
        lane.found = way -> land(on, from, to, ends, way, out);
        lane.better(on.states[from].copy(), places(lane.states));
        return out;
    }

    private boolean carried(Sooner out, RouteChainMap map, boolean plans) {
        Route on = out.on;
        int stand = on.stands.indexOf(out.until);
        FastPlayer at = out.states[out.states.length - 1];
        int[] keys = out.keys;
        float[] yaws = out.yaws;
        for (int hop = 0; hop < CARRIED_HOPS && stand >= 0 && stand + 1 < on.stands.size() && !over.getAsBoolean(); hop++) {
            int from = on.stands.get(stand);
            int to = on.stands.get(++stand);
            if (to - from > LONGEST || wets(on, from, to)) {
                return false;
            }
            Sooner next = new Sooner(to - keys.length, plans ? PLAN_SECONDS : CARRY_SECONDS, plans ? FOLLOWS_SECONDS : CARRY_SECONDS);
            FastPlayer begins = at;
            int[] before = keys;
            float[] turns = yaws;
            boolean ends = to == on.ticks();
            FastPlayer[] rows = Arrays.copyOfRange(on.states, from, to + 1);
            rows[0] = begins;
            Consumer<PlanSearch.Given> lands = way -> {
                if (way.keys.length < next.ticks) {
                    next.ticks = way.keys.length;
                    next.ends = Math.max(next.ends, System.nanoTime() + (long) (next.follows * 1.0e9));
                    int[] all = Arrays.copyOf(before, before.length + way.keys.length);
                    float[] facings = Arrays.copyOf(turns, all.length);
                    System.arraycopy(way.keys, 0, all, before.length, way.keys.length);
                    System.arraycopy(way.yaws, 0, facings, before.length, way.yaws.length);
                    joins(on, begins, all, facings, before.length, to, ends, next);
                }
            };
            BooleanSupplier done = () -> next.joins || System.nanoTime() > next.ends || over.getAsBoolean();
            if (plans) {
                plan(begins, before.length, next.ticks, ends ? goal : place(on.states[to], PLAN_SIDE), done, lands);
            } else {
                RouteOrderLane lane = new RouteOrderLane(t -> worlds.apply(before.length + t), ends ? goal : place(on.states[to]), map, 1, done);
                lane.fresh = true;
                lane.found = lands;
                lane.better(begins.copy(), places(rows));
            }
            if (TRACE) {
                synchronized (this) {
                    trace.append(String.format(Locale.ROOT, "%n      CARRY from %d (%.2f %.2f %.2f v %.2f %.2f) to %d (%.2f %.2f %.2f) at most %d: %d%s", from, begins.posX, begins.posY, begins.posZ, begins.motionX, begins.motionZ, to, on.states[to].posX, on.states[to].posY, on.states[to].posZ, to - before.length, next.states == null ? -1 : next.ticks, next.joins ? " JOINED" : ""));
                }
            }
            if (next.joins) {
                out.joins = true;
                out.late = next.late;
                return true;
            }
            if (next.states == null || ends) {
                return false;
            }
            at = next.states[next.states.length - 1];
            keys = next.keys;
            yaws = next.yaws;
        }
        return false;
    }

    private synchronized Route newest() {
        return route;
    }

    private static int nearest(Route in, FastPlayer p, int guess) {
        int out = -1;
        for (int stand : in.stands) {
            FastPlayer q = in.states[stand];
            boolean close = Math.abs(p.posY - q.posY) < CLOSE && Far.of(p.posX - q.posX, p.posZ - q.posZ) < CLOSE && Far.of(p.motionX - q.motionX, p.motionZ - q.motionZ) < CLOSE;
            out = close && (out < 0 || Math.abs(stand - guess) < Math.abs(out - guess)) ? stand : out;
        }
        return out;
    }

    private void land(Route asked, int from, int to, boolean ends, PlanSearch.Given way, Sooner out) {
        if (way.keys.length >= out.ticks) {
            return;
        }
        out.ticks = way.keys.length;
        out.ends = Math.max(out.ends, System.nanoTime() + (long) (out.follows * 1.0e9));
        Route now = newest();
        if (now != asked) {
            int begins = nearest(now, asked.states[from], from);
            int until = ends ? now.ticks() : nearest(now, asked.states[to], to - asked.ticks() + now.ticks());
            if (begins >= 0 && until - begins > way.keys.length && laid(now, begins, until, ends, way, out)) {
                synchronized (this) {
                    moved++;
                }
                return;
            }
        }
        laid(asked, from, to, ends, way, out);
    }

    private boolean laid(Route on, int from, int to, boolean ends, PlanSearch.Given way, Sooner out) {
        int[] keys = Arrays.copyOf(on.keys, from + way.keys.length);
        float[] yaws = Arrays.copyOf(on.yaws, keys.length);
        System.arraycopy(way.keys, 0, keys, from, way.keys.length);
        System.arraycopy(way.yaws, 0, yaws, from, way.yaws.length);
        return joins(on, on.states[from], keys, yaws, from, to, ends, out);
    }

    private boolean joins(Route on, FastPlayer begins, int[] keys, float[] yaws, int from, int to, boolean ends, Sooner out) {
        FastPlayer[] states = walked(begins, keys, yaws, from);
        FastPlayer last = states[states.length - 1];
        if (ends ? !WaveRoute.reach(goal).reached(last) : !last.onGround) {
            return false;
        }
        out.states = states;
        if (!ends) {
            out.on = on;
            out.until = to;
            out.keys = keys;
            out.yaws = yaws;
            RowsJoin.Result back = RowsJoin.join(worlds, on.states, on.keys, on.yaws, last, keys.length, to, on.ticks());
            if (back.keys == null) {
                return false;
            }
            int walked = keys.length;
            keys = Arrays.copyOf(keys, walked + back.keys.length);
            yaws = Arrays.copyOf(yaws, keys.length);
            System.arraycopy(back.keys, 0, keys, walked, back.keys.length);
            System.arraycopy(back.yaws, 0, yaws, walked, back.yaws.length);
        }
        if (keys.length >= on.ticks()) {
            return false;
        }
        out.joins = true;
        synchronized (this) {
            out.late = keys.length >= route.ticks();
            late += out.late ? 1 : 0;
            won += on.ticks() - keys.length;
        }
        found.accept(keys, yaws);
        return true;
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
        return place(p, SIDE);
    }

    private static RouteGoal place(FastPlayer p, double side) {
        return new RouteChainSeams.Landing(new AABB(new Vec3dCore(p.posX - side, p.posY, p.posZ - side), new Vec3dCore(p.posX + side, p.posY, p.posZ + side)));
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
        return String.format(Locale.ROOT, "pieces %d asked, %d sooner, %d joined, %d carried on, %d moved, %d late, %d ticks won, %d left, %.1f s", tries, sooner, joined, carries, moved, late, won, pieces.size(), spent / 1.0e9) + trace;
    }
}

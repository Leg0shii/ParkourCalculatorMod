package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Ledge;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

final class RouteChainOrders {

    private static final int REACH = Integer.getInteger("pkc.route.ordersReach", 8);
    private static final int OVERTAKEN = Integer.getInteger("pkc.route.ordersOvertaken", 3);
    private static final double REACH_SHARE = 0.05;
    private static final double OVERTAKEN_SHARE = 0.03;
    private static final double FRESH_SHARE = Double.parseDouble(System.getProperty("pkc.route.ordersFresh", "0.10"));
    private static final double TUNES = 0.05;
    private static final double YIELDS = Double.parseDouble(System.getProperty("pkc.route.ordersYields", "3"));
    private static final double LOOKS = 0.5;
    private static final int SPLITS = 2;
    private static final int SPLITS_FROM = Integer.getInteger("pkc.route.ordersSplitsFrom", 6);
    private static final int SEARCHES = Integer.getInteger("pkc.route.ordersThreads", 0);
    private static final int WIDE = Integer.getInteger("pkc.route.ordersWide", 2);
    private static final double PATIENCE = Double.parseDouble(System.getProperty("pkc.route.ordersPatience", "12"));
    private static final boolean PLANS_COUNT = !"false".equals(System.getProperty("pkc.route.ordersPlans"));
    private static final boolean REREADS = !"false".equals(System.getProperty("pkc.route.ordersRereads"));
    private static final int FRUITLESS = Integer.getInteger("pkc.route.ordersFruitless", 3);
    private static final boolean TRACE = Boolean.getBoolean("pkc.route.ordersTrace");
    private static final boolean PARTS_FREE = !"false".equals(System.getProperty("pkc.route.ordersPartsFree"));
    private static final boolean WINDOWS = !"false".equals(System.getProperty("pkc.route.ordersWindows"));
    private static final double SHARE = Double.parseDouble(System.getProperty("pkc.route.ordersShare", "0.5"));
    private static final double EARLY_SHARE = Double.parseDouble(System.getProperty("pkc.route.ordersEarly", "0.75"));
    private static final double GAINING = Double.parseDouble(System.getProperty("pkc.route.ordersGaining", "4"));
    private static final long RESTS_MILLIS = 100L;
    private static final int FEW_THREADS = 3;
    private static final double SECOND = 1.0e9;
    private static final double AGAIN = 0.4;
    private static final double SPENT = 1.6;
    private static final double STUCK = Double.parseDouble(System.getProperty("pkc.lean.stuck", "15"));
    static final double PATIENT = Double.parseDouble(System.getProperty("pkc.lean.dry", "15"));
    private static final double DRY_SHARE = Double.parseDouble(System.getProperty("pkc.lean.dryShare", "0.5"));
    private static final int MOST_ORDERS = 200;
    private static final boolean RICH_LATE = !"false".equals(System.getProperty("pkc.route.ordersRichLate"));
    private static final double GAP = Double.parseDouble(System.getProperty("pkc.route.ordersGap", "0.02"));
    private static final int LEAST = 20;
    private static final boolean ALONE = !"false".equals(System.getProperty("pkc.route.ordersAlone"));
    private static final double AROUND = 0.3;
    private static final int BEFORE_WATER = -1000;
    private static final int BEHIND = -1001;
    private static final boolean BETWEEN = !"false".equals(System.getProperty("pkc.route.ordersBetween"));

    private static final class Way {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] states;
        final int begins;
        final int until;

        private Way(int[] keys, float[] yaws, FastPlayer[] states, int begins, int until) {
            this.keys = keys;
            this.yaws = yaws;
            this.states = states;
            this.begins = begins;
            this.until = until;
        }

        int ticks() {
            return states.length - 1;
        }

        int length() {
            return until - begins;
        }

        boolean ends() {
            return until == ticks();
        }

        double[][] places() {
            double[][] out = new double[until + 1 - begins][];
            for (int t = 0; t < out.length; t++) {
                FastPlayer p = states[begins + t];
                out[t] = new double[]{p.posX, p.posY, p.posZ, p.onGround ? 1.0 : 0.0};
            }
            return out;
        }
    }

    private static final class Dive {
        final RouteOrderDives.Fall fall;
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] states;
        boolean rich = !RICH_LATE;

        private Dive(RouteOrderDives.Fall fall, int[] keys, float[] yaws, FastPlayer[] states) {
            this.fall = fall;
            this.keys = keys;
            this.yaws = yaws;
            this.states = states;
        }
    }

    private static final class Order {
        Way way;
        int asked = Integer.MAX_VALUE;
        boolean parted;
        volatile boolean again;
        volatile int reread = Integer.MAX_VALUE;
        int widely = Integer.MAX_VALUE;
        int richly = Integer.MAX_VALUE;
        boolean runs;
        int silent;
        boolean doubled;
        boolean told;
        int[] latest;

        int ticks() {
            return way.ticks();
        }

        int length() {
            return way.length();
        }

        boolean fresh() {
            return asked == Integer.MAX_VALUE;
        }

        double hope() {
            return fresh() ? (1.0 - TUNES) * ticks() : ticks();
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final BooleanSupplier over;
    private final int searches;
    private final int early;
    private volatile long gained = System.nanoTime();
    double patience = PATIENT;
    private volatile long advanced = System.nanoTime();
    private volatile long granted;
    private int lent;
    private int resting;
    private final BiConsumer<int[], float[]> found;
    private final long began = System.nanoTime();
    private final StringBuilder note = new StringBuilder();
    private final Map<List<Integer>, Order> orders = new HashMap<List<Integer>, Order>();
    private final List<Way> waiting = new ArrayList<Way>();
    private final List<Dive> dives = new ArrayList<Dive>();
    private final Map<List<Object>, List<RouteOrderDives.Catch>> catches = new ConcurrentHashMap<List<Object>, List<RouteOrderDives.Catch>>();
    private final List<Dive> richer = new ArrayList<Dive>();
    private static final int MOST_FALLS = 6;
    private final Map<List<Integer>, Integer> falls = new HashMap<List<Integer>, Integer>();
    private final Set<List<Integer>> empty = new HashSet<List<Integer>>();
    private final Set<List<Integer>> dived = new HashSet<List<Integer>>();
    private final RouteOrderWindows windows = WINDOWS ? new RouteOrderWindows() : null;
    private RouteChainMap map;
    private RouteHopTicks taught = new RouteHopTicks();
    private static final int FAULTS = Integer.getInteger("pkc.route.ordersFaults", 8);
    private static final boolean TEACHES = !"false".equals(System.getProperty("pkc.route.ordersTaught"));
    private static final boolean READS_ALONE = "true".equals(System.getProperty("pkc.route.ordersReadAlone"));
    private int running;
    private int diving;
    private int piecing;
    private static final int PIECES_UP_TO = Integer.getInteger("pkc.route.piecesUpTo", 200);
    private static final int PIECE_SHARE = Math.max(1, Integer.getInteger("pkc.route.pieceShare", 4));
    private final RouteChainPieces pieces;
    private volatile boolean plain;
    private int silent;
    private int reading;
    private int faults;
    private volatile int shortest = Integer.MAX_VALUE;
    private int calls;
    private long spent;
    private int fruitless;
    private int fruitlessAt;

    RouteChainOrders(IntFunction<FastWorld> worlds, FastPlayer origin, RouteGoal goal, int threads, BooleanSupplier over, BiConsumer<int[], float[]> found) {
        this.worlds = worlds;
        this.origin = origin.copy();
        this.goal = goal;
        this.over = over;
        this.searches = SEARCHES > 0 ? SEARCHES : RouteChainLean.ON ? RouteChainLean.few(threads) : threads < FEW_THREADS ? 0 : Math.max(1, (int) (SHARE * threads));
        this.early = searches == 0 ? 0 : RouteChainLean.ON ? searches : Math.max(searches, (int) (EARLY_SHARE * threads));
        this.found = found;
        this.pieces = new RouteChainPieces(worlds, goal, over, found);
    }

    RouteChainOrders plain(boolean plain) {
        this.plain = plain;
        pieces.plain = plain;
        return this;
    }

    private int most() {
        return System.nanoTime() - gained < GAINING * 1.0e9 ? early : searches;
    }

    private synchronized boolean rests() {
        if (resting >= lent - (READS_ALONE ? 0 : reading) || RouteChainLean.ON && stuck()) {
            return false;
        }
        resting++;
        try {
            wait(RESTS_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            resting--;
        }
        return true;
    }

    synchronized void on(RouteChainMap known) {
        map = known;
        taught = new RouteHopTicks();
        for (Way way : waiting) {
            add(way);
        }
        waiting.clear();
    }

    synchronized void meet(int[] keys, float[] yaws, FastPlayer[] states) {
        int ticks = states.length - 1;
        gained = ticks < shortest ? System.nanoTime() : gained;
        advanced = ticks < shortest ? gained : advanced;
        shortest = Math.min(shortest, ticks);
        if (RouteChainPieces.ON && searches > 0) {
            pieces.meet(keys, yaws, states);
        }
        if (searches == 0 || ticks >= shortest + reach(true)) {
            return;
        }
        for (RouteOrderDives.Fall fall : RouteOrderDives.ON ? RouteOrderDives.falls(states) : Collections.<RouteOrderDives.Fall>emptyList()) {
            if (dived.add(fall.key) && falls.merge(fall.place, 1, Integer::sum) <= MOST_FALLS) {
                dives.removeIf(old -> old.fall.place.equals(fall.place));
                richer.removeIf(old -> old.fall.place.equals(fall.place));
                (RICH_LATE && empty.contains(fall.place) ? richer : dives).add(new Dive(fall, keys, yaws, states));
            }
        }
        if (RouteOrderWater.ON) {
            waters.clear();
            for (RouteOrderWater.Way way : RouteOrderWater.ways(states)) {
                if (swims.contains(10000 * way.from + way.until)) {
                    continue;
                }
                waters.add(() -> swum(way, keys, yaws, states));
            }
        }
        for (int[] dry : BETWEEN ? dry(states) : Collections.singletonList(new int[]{ashore(states), ticks})) {
            Way way = new Way(keys, yaws, states, dry[0], dry[1]);
            if (way.length() < LEAST) {
                continue;
            }
            if (map == null) {
                waiting.add(way);
            } else {
                add(way);
            }
        }
    }

    synchronized void window(FastPlayer[] states) {
        if (map != null && searches > 0 && windows != null) {
            windows.add(new Way(null, null, states, 0, states.length - 1).places(), landings(states));
        }
    }

    private void add(Way way) {
        List<Integer> landings = landings(way.begins == 0 && way.ends() ? way.states : Arrays.copyOfRange(way.states, way.begins, way.until + 1));
        if (way.begins > 0) {
            RouteChainMap.Node node = map.under(way.states[way.begins]);
            landings.add(0, node == null ? PlanMap.NONE : node.surface);
            landings.add(BEHIND);
        }
        if (!way.ends()) {
            landings.add(BEFORE_WATER);
        }
        Order order = orders.get(landings);
        for (Order finder : new ArrayList<Order>(orders.values())) {
            if (finder.runs && finder != order && finder.way.begins == way.begins && Arrays.equals(finder.latest, way.keys)) {
                if (order == null || !order.runs) {
                    finder.way = way;
                    orders.put(landings, finder);
                    return;
                }
                finder.doubled = true;
            }
        }
        if (order == null) {
            if (orders.size() >= MOST_ORDERS) {
                return;
            }
            order = new Order();
            orders.put(landings, order);
        } else if (order.ticks() <= way.ticks()) {
            return;
        }
        order.way = way;
    }

    private List<Integer> landings(FastPlayer[] states) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 1; t < states.length; t++) {
            if (states[t].onGround && !states[t - 1].onGround) {
                RouteChainMap.Node node = map.under(states[t]);
                out.add(node == null ? PlanMap.NONE : node.surface);
            }
        }
        return out;
    }

    private static boolean wet(FastPlayer p) {
        return p.inWater || p.inWeb || (p.medium & ~Movement189.MEDIUM_LADDER) != 0;
    }

    static List<int[]> dry(FastPlayer[] states) {
        List<int[]> out = new ArrayList<int[]>();
        int begins = 0;
        int lands = 0;
        for (int t = 0; t < states.length; t++) {
            boolean landing = t > 0 && states[t].onGround && !states[t - 1].onGround;
            if (wet(states[t])) {
                if (begins >= 0 && lands > begins) {
                    out.add(new int[]{begins, lands});
                }
                begins = -1;
                lands = -1;
            } else if (landing) {
                begins = begins < 0 ? t : begins;
                lands = t;
            }
        }
        if (begins >= 0) {
            out.add(new int[]{begins, states.length - 1});
        }
        return out;
    }

    static int ashore(FastPlayer[] states) {
        int wet = -1;
        for (int t = 0; t < states.length; t++) {
            wet = wet(states[t]) ? t : wet;
        }
        for (int t = wet + 1; wet >= 0 && t < states.length; t++) {
            if (states[t].onGround && !states[t - 1].onGround) {
                return t;
            }
        }
        return wet < 0 ? 0 : states.length - 1;
    }

    private String sizes() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<List<Integer>, Order> e : orders.entrySet()) {
            out.append(' ').append(e.getKey().size()).append(':').append(e.getValue().ticks());
        }
        return out.toString();
    }

    private List<Order> plain() {
        List<Order> out = new ArrayList<Order>();
        for (Order order : new LinkedHashSet<Order>(orders.values())) {
            if (!order.runs && order.ticks() == shortest && order.length() < order.richly) {
                out.add(order);
            }
        }
        return out;
    }

    private int gap(boolean widely) {
        return widely ? 0 : (int) (GAP * shortest);
    }

    private List<Order> due(boolean wide, int gap) {
        List<Order> out = new ArrayList<Order>();
        for (Order order : new LinkedHashSet<Order>(orders.values())) {
            if (!order.runs && order.ticks() < shortest + (wide ? 1 : reach(order.fresh())) && order.length() < (wide ? order.widely : order.fresh() ? order.asked : order.asked - gap)) {
                out.add(order);
            }
        }
        out.sort(Comparator.comparingDouble(Order::hope).thenComparingInt(order -> -order.length()));
        return out;
    }

    private synchronized void speaks(Order order) {
        silent -= order.silent;
        reading -= Math.max(0, order.silent - 1);
        order.silent = 0;
    }

    synchronized boolean leads() {
        return running > (READS_ALONE ? 0 : diving + silent + piecing);
    }

    synchronized boolean busy() {
        return running > 0;
    }

    synchronized boolean reads() {
        return running > 0 || map != null && searches > 0 && !due(false, gap(false)).isEmpty() && fruitless < FRUITLESS;
    }

    synchronized boolean stuck() {
        return System.nanoTime() - advanced > Math.min(STUCK, patience) * SECOND;
    }

    private double allowed(long now) {
        return Math.max(patience * SECOND, DRY_SHARE * (now - began));
    }

    private boolean dry() {
        long now = System.nanoTime();
        return RouteChainLean.ON && now - advanced > allowed(now) && now - granted > AGAIN * patience * SECOND;
    }

    private boolean spent() {
        long now = System.nanoTime();
        return RouteChainLean.ON && now - advanced > SPENT * allowed(now);
    }

    synchronized boolean owes() {
        return RICH_LATE && map != null && searches > 0 && faults <= FAULTS && !spent() && (!richer.isEmpty() || !plain().isEmpty());
    }

    private synchronized boolean idle() {
        return RICH_LATE && map != null && !richer.isEmpty() && dives.isEmpty() && due(false, 0).isEmpty();
    }

    private boolean dived(boolean rich) {
        Dive dive;
        List<Dive> from = rich ? richer : dives;
        synchronized (this) {
            if (from.isEmpty() || rich && spent() || running >= most() || over.getAsBoolean()) {
                return false;
            }
            dive = from.remove(from.size() - 1);
            granted = rich ? System.nanoTime() : granted;
            running++;
            diving++;
            calls++;
        }
        long t0 = System.nanoTime();
        try {
            RouteOrderDives search = new RouteOrderDives(worlds, goal, dive.keys, dive.yaws, dive.states, over);
            int[] now = {dive.keys.length};
            search.rich = dive.rich;
            search.known = catches;
            search.search(dive.fall, (keys, yaws) -> {
                now[0] = keys.length;
                found.accept(keys, yaws);
            });
            synchronized (this) {
                note.append(String.format(Locale.ROOT, " fall %d to %d%s", dive.keys.length, now[0], dive.rich ? " rich" : ""));
                if (now[0] < dive.keys.length) {
                    empty.remove(dive.fall.place);
                } else {
                    empty.add(dive.fall.place);
                }
                if (!dive.rich && now[0] == dive.keys.length) {
                    dive.rich = true;
                    richer.add(dive);
                }
                if (TRACE) {
                    trace(String.format(Locale.ROOT, "FALL from %d caught %d until %d, %d catches%s, %d to %d in %.2f s", dive.fall.from, dive.fall.caught, dive.fall.until, search.catches, search.held(), dive.keys.length, now[0], (System.nanoTime() - t0) / 1.0e9));
                }
            }
        } catch (RuntimeException e) {
            synchronized (this) {
                note.append(" fall stopped by ").append(told(e));
                if (TRACE) {
                    trace("STOPPED by " + told(e));
                }
                faults++;
            }
        } finally {
            synchronized (this) {
                running--;
                diving--;
                spent += System.nanoTime() - t0;
            }
        }
        return true;
    }

    private int pieceThreads() {
        return Math.max(1, most() / PIECE_SHARE);
    }

    private int heldForPieces() {
        if (!RouteChainPieces.ON || piecesWait()) {
            return 0;
        }
        return pieces.due() ? Math.max(0, pieceThreads() - piecing) : piecing == 0 ? 1 : 0;
    }

    private boolean pieced() {
        RouteChainMap on;
        synchronized (this) {
            if (map == null || piecing >= pieceThreads() || running >= most() || faults > FAULTS || over.getAsBoolean() || !pieces.due()) {
                return false;
            }
            on = map;
            piecing++;
            running++;
        }
        try {
            pieces.step(on);
        } catch (RuntimeException e) {
            synchronized (this) {
                note.append(" piece stopped by ").append(told(e));
                faults++;
            }
        } finally {
            synchronized (this) {
                piecing--;
                running--;
            }
        }
        return true;
    }

    private final List<Runnable> waters = new ArrayList<Runnable>();

    private void swum(RouteOrderWater.Way way, int[] keys, float[] yaws, FastPlayer[] states) {
        synchronized (this) {
            swims.add(10000 * way.from + way.until);
        }
        RouteOrderWater search = new RouteOrderWater(worlds, keys, yaws, states, Math.max(1, searches), over);
        boolean[] sooner = {false};
        int[] least = {way.until};
        search.search(way, (now, turns) -> {
            least[0] = Math.min(least[0], way.until + now.length - keys.length);
            found.accept(now, turns);
        });
        synchronized (this) {
            trace("WATER" + search.note);
        }
        search.earlier.removeIf(early -> early.apart > 0.03);
        search.earlier.sort(Comparator.comparingInt((RouteOrderWater.Early early) -> early.tick).thenComparingDouble(early -> early.apart));
        trace("EARLIER " + search.earlier.stream().map(early -> early.tick + String.format(Locale.ROOT, " %.3f", early.apart)).collect(java.util.stream.Collectors.joining(", ")));
        for (int i = 0; i < search.earlier.size() && !sooner[0] && !over.getAsBoolean(); i++) {
            RouteOrderWater.Early early = search.earlier.get(i);
            for (int waits = 0; waits <= WAITS && early.tick + waits < Math.min(way.until, least[0]) && !sooner[0]; waits++) {
                sooner[0] = onwards(early, waits, way.until, keys, yaws, states, least);
            }
        }
    }

    private static final double STILL = 1.0e-6;
    private static final int WAITS = Integer.getInteger("pkc.water.waits", 2);

    private static int held(FastPlayer[] states, int from) {
        int holds = -1;
        for (int t = from + 1; t + 1 < states.length && !states[t].onGround && (holds < 0 || states[t + 1].posY - states[t].posY < STILL); t++) {
            holds = Math.abs(states[t + 1].posY - states[t].posY) < STILL ? t : holds;
        }
        return holds;
    }

    private static void lifted(FastPlayer[] at, int from, double was) {
        double motion = at[from].motionY;
        double known = was;
        double lift = 0.0;
        boolean free = true;
        double before = at[from].posY;
        for (int t = from + 1; t < at.length && !at[t].onGround; t++) {
            free &= Math.abs(at[t].posY - before - known) < CLIMBS;
            before = at[t].posY;
            lift += free ? motion - known : 0.0;
            known = (known - 0.08) * 0.98;
            motion = (motion - 0.08) * 0.98;
            at[t] = at[t].copy();
            at[t].posY += lift;
        }
    }

    private boolean onwards(RouteOrderWater.Early early, int waits, int until, int[] keys, float[] yaws, FastPlayer[] states, int[] least) {
        PlanSearch.Given quick = waits > 0 ? null : joined(new Way(keys, yaws, states, 0, until), Arrays.copyOf(early.keys, early.tick), Arrays.copyOf(early.yaws, early.tick));
        if (quick != null && quick.keys.length < keys.length) {
            trace("LANDING AT " + early.tick + " JOINED to " + quick.keys.length);
            found.accept(quick.keys, quick.yaws);
            return true;
        }
        int less = until - early.tick - waits;
        int holds = waits == 0 ? until : held(states, until);
        if (holds < 0) {
            return false;
        }
        int[] k = Arrays.copyOf(early.keys, keys.length - less);
        float[] y = Arrays.copyOf(early.yaws, k.length);
        FastPlayer[] at = new FastPlayer[k.length + 1];
        System.arraycopy(states, 0, at, 0, early.tick);
        for (int t = early.tick; t < at.length; t++) {
            int row = Math.max(Math.min(t - early.tick + until, holds), t + less);
            at[t] = states[row];
            if (t < k.length) {
                k[t] = keys[row];
                y[t] = yaws[row];
            }
        }
        at[early.tick] = early.end;
        lifted(at, early.tick, states[until].motionY);
        int ends = at.length - 1;
        for (int[] dry : dry(at)) {
            ends = dry[0] == early.tick ? dry[1] : ends;
        }
        Way way = new Way(k, y, at, early.tick, ends);
        boolean[] lands = {false};
        PlanSearch.Given[] loose = {null};
        long t0 = System.nanoTime();
        RouteOrderLane lane = new RouteOrderLane(t -> worlds.apply(way.begins + t), way.ends() ? goal : top(way), map, Math.max(1, searches), () -> lands[0] || over.getAsBoolean() || System.nanoTime() - t0 > ONWARDS_SECONDS * SECOND);
        lane.config.rich = !RICH_LATE;
        lane.config.taught = TEACHES ? taught : null;
        lane.fresh = true;
        if (TRACE) {
            lane.note = this::trace;
        }
        lane.found = given -> {
            int[] now = Arrays.copyOf(k, way.begins + given.keys.length);
            float[] turns = Arrays.copyOf(y, now.length);
            System.arraycopy(given.keys, 0, now, way.begins, given.keys.length);
            System.arraycopy(given.yaws, 0, turns, way.begins, given.yaws.length);
            PlanSearch.Given whole = way.ends() ? new PlanSearch.Given(now, turns) : joined(way, now, turns);
            trace("BEHIND THE WATER " + way.length() + " to " + given.keys.length + (whole == null ? " not joined" : " whole " + whole.keys.length));
            if (whole != null && whole.keys.length < keys.length) {
                lands[0] = true;
                found.accept(whole.keys, whole.yaws);
            } else if (whole == null) {
                loose[0] = new PlanSearch.Given(now, turns);
            }
        };
        lane.better(early.end.copy(), way.places());
        trace(String.format(Locale.ROOT, "BEHIND THE LANDING AT %d and %d ticks held %s in %.2f s", early.tick, waits, lands[0] ? "joined" : loose[0] == null ? "nothing" : "not joined", (System.nanoTime() - t0) / 1.0e9));
        if (!lands[0] && loose[0] != null) {
            least[0] = Math.min(least[0], early.tick + waits);
            onwards(new Way(keys, yaws, states, 0, way.until + less), loose[0].keys, loose[0].yaws, over);
        }
        return lands[0];
    }

    private static final double ONWARDS_SECONDS = Double.parseDouble(System.getProperty("pkc.water.behindSeconds", "8"));

    private final Set<Integer> swims = new HashSet<Integer>();

    private boolean swimming;

    private boolean swam() {
        Runnable water;
        synchronized (this) {
            if (waters.isEmpty() || swimming || running >= most() || over.getAsBoolean()) {
                return false;
            }
            water = waters.remove(0);
            swimming = true;
            running++;
        }
        try {
            water.run();
        } finally {
            synchronized (this) {
                swimming = false;
                running--;
            }
        }
        return true;
    }

    boolean step() {
        return step(!RouteChainLean.ON);
    }

    boolean step(boolean widely) {
        if (went() || rests()) {
            return true;
        }
        if (RouteOrderWater.ON && swam()) {
            return true;
        }
        boolean alone = ALONE && most() == 1;
        if (!alone && dives(widely)) {
            return true;
        }
        if (RouteChainPieces.ON && !alone && !piecesWait() && pieced()) {
            return true;
        }
        return ordered(widely) || alone && dives(widely) || RouteChainPieces.ON && (alone || piecesWait()) && pieced();
    }

    private boolean dives(boolean widely) {
        return dived(false) || widely && idle() && dived(true);
    }

    private synchronized boolean piecesWait() {
        return shortest > PIECES_UP_TO;
    }

    private boolean ordered(boolean widely) {
        Order order;
        boolean wide = false;
        boolean rich = !RICH_LATE;
        int threads;
        Way way;
        synchronized (this) {
            boolean tired = fruitless >= FRUITLESS && shortest > fruitlessAt - OVERTAKEN;
            if (map == null || faults > FAULTS || tired && !(widely && RICH_LATE) || running >= most() || over.getAsBoolean()) {
                return false;
            }
            List<Order> due = tired ? new ArrayList<Order>() : due(false, gap(widely));
            if (widely && due.isEmpty() && RICH_LATE) {
                due = plain();
                rich = !due.isEmpty();
            }
            if (widely && !tired && due.isEmpty() && searches >= WIDE && WIDE > 0 && running == 0) {
                due = due(true, 0);
                wide = true;
            }
            if (due.isEmpty() || spent()) {
                return false;
            }
            order = due.get(0);
            int split = most() < SPLITS_FROM ? 1 : Math.min(SPLITS, due.size());
            threads = wide ? searches : Math.max(1, (most() - running - heldForPieces() + split - 1) / split);
            running += threads;
            lent += threads - 1;
            order.silent = threads;
            silent += threads;
            reading += threads - 1;
            order.runs = true;
            order.doubled = false;
            order.told = false;
            order.latest = null;
            order.parted = false;
            granted = System.nanoTime();
            way = order.way;
            calls++;
        }
        long t0 = System.nanoTime();
        int[] now = {way.ticks()};
        boolean[] yielded = {false};
        try {
            search(order, way, threads, wide, rich || wide, now, yielded);
        } catch (RuntimeException e) {
            synchronized (this) {
                note.append(" stopped by ").append(told(e));
                if (TRACE) {
                    trace("STOPPED by " + told(e));
                }
                faults++;
            }
        } finally {
            synchronized (this) {
                running -= threads;
                speaks(order);
                lent -= threads - 1;
                notifyAll();
                boolean gained = now[0] < way.ticks();
                fruitless = gained || yielded[0] ? 0 : rich && RICH_LATE || order.parted ? fruitless : fruitless + 1;
                fruitlessAt = shortest;
                order.runs = false;
                int length = way.length() - way.ticks() + now[0];
                order.asked = order.again ? Integer.MAX_VALUE : Math.min(order.asked, length + (yielded[0] ? 1 : 0));
                order.again = false;
                order.richly = rich ? Math.min(order.richly, length + (yielded[0] ? 1 : 0)) : order.richly;
                order.widely = wide ? Math.min(order.widely, length) : order.widely;
                spent += System.nanoTime() - t0;
            }
        }
        return true;
    }

    private static String told(Throwable problem) {
        Throwable first = problem;
        while (first.getCause() != null) {
            first = first.getCause();
        }
        return first + Arrays.stream(first.getStackTrace()).filter(at -> at.getClassName().contains(".Route") || at.getClassName().contains(".Plan")).limit(4).map(at -> " in " + at).collect(Collectors.joining());
    }

    private boolean ends(Order order, AtomicInteger planned, Way from, int[] now, AtomicLong last, AtomicLong gains, boolean[] yielded, long since, boolean wide, double patient) {
        String why = over.getAsBoolean() ? "the end" : doubled(order) ? "a double" : overtaken(order, planned.get()) ? "a shorter one" : yields(order, now[0] < from.ticks(), last, yielded) ? "a fresh one"
                : dry() ? "nothing more" : !wide && now[0] == from.ticks() && System.nanoTime() - (PLANS_COUNT ? Math.max(since, gains.get()) : since) > patient * SECOND ? "no gain" : null;
        if (TRACE && why != null && !order.told) {
            order.told = true;
            trace("STOPS for " + why + ", holds " + order.ticks() + " planned " + planned.get() + " shortest " + shortest);
        }
        return why != null;
    }

    private void search(Order order, Way from, int threads, boolean wide, boolean rich, int[] now, boolean[] yielded) {
        long since = System.nanoTime();
        double patient = rich && RICH_LATE ? PATIENCE : PATIENCE * Math.pow(0.5, fruitless);
        AtomicLong last = new AtomicLong(since);
        AtomicLong gains = new AtomicLong(since);
        AtomicInteger planned = new AtomicInteger(now[0]);
        int rest = from.ticks() - from.until;
        RouteGoal aim = from.ends() ? goal : top(from);
        RouteOrderLane lane = new RouteOrderLane(from.begins == 0 ? worlds : t -> worlds.apply(from.begins + t), aim, map, threads, () -> ends(order, planned, from, now, last, gains, yielded, since, wide, patient));
        lane.wide = wide;
        lane.config.rich = rich;
        lane.rereads = () -> REREADS && !plain && now[0] < from.ticks() && from.length() - from.ticks() + now[0] < order.reread;
        lane.config.taught = TEACHES ? taught : null;
        lane.windows = from.begins == 0 && from.ends() ? windows : null;
        if (TRACE) {
            lane.note = this::trace;
        }
        lane.planned = ticks -> {
            if (from.begins + ticks + rest < planned.get()) {
                speaks(order);
                gains.set(System.nanoTime());
                advanced = from.begins + ticks + rest < shortest ? System.nanoTime() : advanced;
            }
            planned.set(Math.min(planned.get(), from.begins + ticks + rest));
            last.set(System.nanoTime());
        };
        lane.read = () -> {
            gains.set(System.nanoTime());
            advanced = Math.max(advanced, System.nanoTime());
        };
        lane.found = way -> {
            last.set(System.nanoTime());
            int[] keys = Arrays.copyOf(from.keys, from.begins + way.keys.length);
            float[] yaws = Arrays.copyOf(from.yaws, keys.length);
            System.arraycopy(way.keys, 0, keys, from.begins, way.keys.length);
            System.arraycopy(way.yaws, 0, yaws, from.begins, way.yaws.length);
            if (!from.ends()) {
                PlanSearch.Given whole = joined(from, keys, yaws);
                if (TRACE) {
                    trace("BEFORE THE WATER " + from.length() + " to " + way.keys.length + (whole == null ? " not joined" : " joined in " + whole.keys.length));
                }
                if (whole == null) {
                    later(from, keys, yaws);
                    return;
                }
                keys = whole.keys;
                yaws = whole.yaws;
            }
            synchronized (this) {
                now[0] = Math.min(now[0], keys.length);
                order.latest = keys;
                planned.set(Math.min(planned.get(), keys.length));
                note.append(String.format(Locale.ROOT, " %d to %d at %.1f%s", from.ticks(), keys.length, (System.nanoTime() - began) / 1.0e9, wide ? " wide" : rich && RICH_LATE ? " rich" : ""));
            }
            found.accept(keys, yaws);
        };
        lane.states = Arrays.copyOfRange(from.states, from.begins, from.until + 1);
        lane.better(from.begins == 0 ? origin.copy() : from.states[from.begins].copy(), from.places());
        if (lane.again) {
            yielded[0] = true;
            order.again = true;
            order.reread = from.length() - from.ticks() + now[0];
        }
        if (BETWEEN && lane.search != null && lane.search.lost >= 0) {
            order.parted = parted(from, from.begins + lane.search.lost) && PARTS_FREE;
        }
    }

    private synchronized boolean parted(Way way, int lost) {
        int before = orders.size();
        int next = lost + 1;
        while (next < way.until && !(way.states[next].onGround && !way.states[next - 1].onGround)) {
            next++;
        }
        if (way.until - next >= LEAST) {
            add(new Way(way.keys, way.yaws, way.states, aloft(way, next, lost), way.until));
        }
        if (lost - way.begins >= LEAST) {
            add(new Way(way.keys, way.yaws, way.states, way.begins, lost));
        }
        return orders.size() > before;
    }

    private static final int ALOFT = Integer.getInteger("pkc.route.ordersAloft", 30);

    private static int aloft(Way way, int lands, int lost) {
        int leaves = lands;
        while (leaves - 1 > lost && free(way.states[leaves - 1])) {
            leaves--;
        }
        int climbs = leaves;
        while (climbs - 1 > lost && climbs(way.states[climbs - 1], way.states[climbs])) {
            climbs--;
        }
        int flies = climbs;
        while (climbs < leaves && flies - 1 > lost && falls(way.states[flies - 1])) {
            flies--;
        }
        int[] starts = {flies, climbs, leaves};
        for (int start : starts) {
            if (start < lands && lands - start <= ALOFT) {
                return start;
            }
        }
        return lands;
    }

    private static boolean falls(FastPlayer p) {
        return !p.onGround && !p.inWater && !WindowScene.holds(p);
    }

    private static boolean free(FastPlayer p) {
        return !p.onGround && !p.inWater && !WindowScene.holds(p) && (p.medium == 0 || p.motionY > 0.0);
    }

    private static boolean climbs(FastPlayer p, FastPlayer next) {
        return !p.onGround && !p.inWater && WindowScene.holds(p) && Math.abs(next.posY - p.posY - PlanReach.CLIMB) < CLIMBS;
    }

    private static final double CLIMBS = 1.0e-3;

    private RouteGoal top(Way way) {
        FastPlayer p = way.states[way.until];
        double[] top = Ledge.under(worlds.apply(way.until - 1), p, way.states[way.until - 1]);
        double reach = top == null ? AROUND : 0.0;
        double[] area = top == null ? new double[]{p.posX, p.posX, p.posZ, p.posZ} : top;
        return new RouteChainSeams.Landing(new AABB(new Vec3dCore(Math.min(area[0], p.posX) - reach, p.posY, Math.min(area[2], p.posZ) - reach), new Vec3dCore(Math.max(area[1], p.posX) + reach, p.posY, Math.max(area[3], p.posZ) + reach)));
    }

    private static final int MOST_ARRIVALS = 3;
    private final List<Runnable> arrivals = new ArrayList<Runnable>();
    private boolean arriving;
    private static final boolean OUTDOES = !"false".equals(System.getProperty("pkc.route.orderOutdoes"));
    private int arrivalUntil = -1;
    private int arrivalAt;
    private boolean[] arrivalOutdone;
    private volatile boolean arrivalFound;

    private void later(Way from, int[] keys, float[] yaws) {
        if (!RouteOrderDives.ONWARDS) {
            return;
        }
        synchronized (this) {
            boolean[] outdone = new boolean[1];
            if (OUTDOES && !plain && arrivalUntil >= 0 && (arrivalFound || arrivalUntil == from.until && keys.length < arrivalAt)) {
                arrivalOutdone[0] = true;
            }
            arrivals.add(() -> {
                synchronized (this) {
                    arrivalUntil = from.until;
                    arrivalAt = keys.length;
                    arrivalOutdone = outdone;
                    arrivalFound = false;
                }
                onwards(from, keys, yaws, () -> over.getAsBoolean() || outdone[0]);
            });
            if (arrivals.size() > MOST_ARRIVALS) {
                arrivals.remove(0);
            }
        }
    }

    private boolean went() {
        Runnable arrival;
        synchronized (this) {
            if (arrivals.isEmpty() || arriving || over.getAsBoolean()) {
                return false;
            }
            arrival = arrivals.remove(arrivals.size() - 1);
            arriving = true;
        }
        long t0 = System.nanoTime();
        try {
            arrival.run();
        } finally {
            synchronized (this) {
                arriving = false;
                arrivalUntil = -1;
                spent += System.nanoTime() - t0;
            }
        }
        return true;
    }

    private void onwards(Way from, int[] keys, float[] yaws, BooleanSupplier ends) {
        long t0 = System.nanoTime();
        FastPlayer at = from.states[from.begins].copy();
        Movement189 movement = Movement189.on(worlds.apply(from.begins));
        for (int t = from.begins; t < keys.length; t++) {
            movement.world(worlds.apply(t));
            at.yaw = yaws[t];
            movement.tick(at, keys[t]);
        }
        StringBuilder told = new StringBuilder();
        int[] best = RouteOrderDives.onwards(worlds, goal, from.keys, from.yaws, from.states, keys, yaws, at, ends, told, (pressed, faced) -> {
            arrivalFound = true;
            found.accept(pressed, faced);
        });
        if (TRACE) {
            trace(String.format(Locale.ROOT, "ONWARDS from %d instead of %d: %d to %d in %.2f s%s", keys.length, from.until, from.length(), best[0], (System.nanoTime() - t0) / 1.0e9, told));
        }
    }

    private PlanSearch.Given joined(Way from, int[] keys, float[] yaws) {
        FastPlayer at = from.states[from.begins].copy();
        Movement189 movement = Movement189.on(worlds.apply(from.begins));
        for (int t = from.begins; t < keys.length; t++) {
            movement.world(worlds.apply(t));
            at.yaw = yaws[t];
            movement.tick(at, keys[t]);
        }
        RowsJoin.Result back = RowsJoin.join(worlds, from.states, from.keys, from.yaws, at, keys.length, from.until, from.ticks());
        if (back.keys == null) {
            if (TRACE) {
                FastPlayer was = from.states[from.until];
                trace(String.format(Locale.ROOT, "JOIN of %d onto %d %s: at %.3f %.3f %.3f going %.3f %.3f ground %s, was %.3f %.3f %.3f going %.3f %.3f ground %s", keys.length, from.until, back.note, at.posX, at.posY, at.posZ, at.motionX, at.motionZ, at.onGround, was.posX, was.posY, was.posZ, was.motionX, was.motionZ, was.onGround));
            }
            return RouteOrderEnd.ON ? new RouteOrderEnd(worlds, goal).from(at, keys.length, keys, yaws, from.ticks()) : null;
        }
        int[] all = Arrays.copyOf(keys, keys.length + back.keys.length);
        float[] turns = Arrays.copyOf(yaws, all.length);
        System.arraycopy(back.keys, 0, all, keys.length, back.keys.length);
        System.arraycopy(back.yaws, 0, turns, keys.length, back.yaws.length);
        return new PlanSearch.Given(all, turns);
    }

    private synchronized void trace(String text) {
        note.append(String.format(Locale.ROOT, "%n%.2f ORDER %s", (System.nanoTime() - began) / 1.0e9, text));
    }

    private int reach(boolean fresh) {
        return Math.max(REACH, shortest == Integer.MAX_VALUE ? 0 : (int) ((fresh ? FRESH_SHARE : REACH_SHARE) * shortest));
    }

    private boolean yields(Order order, boolean gained, AtomicLong last, boolean[] yielded) {
        long time = System.nanoTime();
        if (yielded[0] || time - last.get() < YIELDS * 1.0e9) {
            return yielded[0];
        }
        last.set(time - (long) ((YIELDS - LOOKS) * 1.0e9));
        synchronized (this) {
            List<Order> due = due(false, 0);
            yielded[0] = !due.isEmpty() && due.get(0).fresh() && due.get(0).hope() < shortest && order.ticks() > shortest + OVERTAKEN && (gained || !order.fresh());
            return yielded[0];
        }
    }

    private synchronized boolean doubled(Order order) {
        return order.doubled;
    }

    private synchronized boolean overtaken(Order order, int now) {
        return shortest <= now - reach(order.fresh()) || order.ticks() <= now - Math.max(OVERTAKEN, (int) (OVERTAKEN_SHARE * now));
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "orders asked %d times of %d (landings and ticks%s), %.1f s,%s", calls, orders.size(), sizes(), spent / 1.0e9, (RouteChainPieces.ON ? " " + pieces.note() + "," : "") + (note.length() == 0 ? " found nothing" : note));
    }
}

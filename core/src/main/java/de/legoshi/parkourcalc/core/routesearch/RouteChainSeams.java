package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.LandRepair;
import de.legoshi.parkourcalc.core.fastsim.Ledge;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;
import de.legoshi.parkourcalc.core.fastsim.RowsReturn;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class RouteChainSeams {

    public static final class Config {
        public int threads = 1;
        public long maxWork = Long.MAX_VALUE;
        public long firstWork = 50_000L;
        public long firstNanos = 60_000_000L;
        public int shortest = 6;
        public int longest = 60;
        public int apart = 5;
        public int quickTicks = 14;
        public double floor = 0.05;
        public double sized = 1.0;
        public double trust = 0.5;
        public double alike = 3.0;
        public double shared = 0.1;
        public int others = 4;
        public double walkShare = 0.75;
        public int walkGain = 2;
        public int leastWalk = 30;
        public double patience = RouteChainOrders.PATIENT;
        public double strides = 0.75;
        public double tiredStrides = 0.3;
        public long tiredNanos = 6_000_000_000L;
        public int skips = 8;
        public int strideTicks = 70;
        public long strideWork = 40_000L;
        public long strideFirst = 80_000L;
        public BooleanSupplier full = () -> false;
        public int open = 6;
        public int openWhenFull = 2;
        public double crowded = 2.0;
        public int crowd = 6;
        public int rated = 64;
        public long rateNanos = 600_000_000L;
        public boolean returns = !"false".equals(System.getProperty("pkc.route.chainReturns"));
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onRoute;
    }

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public long work;
        public String note = "";
    }

    private static final String ORDERS = System.getProperty("pkc.route.orders");
    private static final int ORDERS_THREADS = 4;
    private static final int FIRST_JOINT = 2;
    private static final boolean WALKS = !"false".equals(System.getProperty("pkc.route.chainWalks"));
    private static final boolean JOINS_MORE = !"false".equals(System.getProperty("pkc.route.chainJoins"));
    private static final boolean BEAM = !"false".equals(System.getProperty("pkc.route.chainBeam"));
    private static final double SHARE = Double.parseDouble(System.getProperty("pkc.beam.share", "0.95"));
    private static final int[] WALK_REACH = {0, 45, 60, 0};
    private static final double[] WALK_PATIENCE = {1.0, 1.0, 1.5, 2.5};
    private static final boolean WHOLE = !"false".equals(System.getProperty("pkc.route.chainWhole"));
    private static final boolean BY_BLOCK = !"false".equals(System.getProperty("pkc.beam.byBlock"));
    private static final double RESPINE = Double.parseDouble(System.getProperty("pkc.beam.respine", "0.98"));
    private static final double RUN = 0.36;
    private static final double RISE = 0.2;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    private static final double WIDE = 1.0e6;
    private static final long REPAIR_REPLAYS = 400L;
    private static final long REPAIR_NANOS = 500_000_000L;
    private static final double SAME_HEIGHT = 1.0e-3;
    private static final double SAME_PLACE = 0.8;
    private static final double GUIDED = 0.2;
    private static final int GUIDED_SPARE = 2;
    private static final double PRIOR = 0.3;
    private static final double MILLION = 1.0e6;
    private static final double AROUND = 2.5;
    private static final double BESIDE = 6.0;
    private static final double UNDER = 4.0;
    private static final double ABOVE = 3.0;
    private static final double MARGIN = 16.0;
    private static final double GAINS = 0.25;
    private static final double FINE = 0.1;
    private static final double NEARLY = -2.0;
    private static final int UNKNOWN = -1;
    private static final double NEAR_PLACE = 0.03;
    private static final double NEAR_SPEED = 0.003;
    private static final double LEAST_PULL = 1.0e-9;
    private static final double CARRIED = 0.2;
    private static final double SLOWEST = 6.0e-5;
    private static final int STEEP_SKIPS = 2;
    private static final double BLIND = 4.0;
    private static final double ALIKE_PLACE = 0.25;
    private static final double ALIKE_GAIN = 0.3;
    private static final double ALIKE_SPEED = 0.04;
    private static final double[] SHARES = {0.7, 0.4, 0.9};
    private static final double[] SOONER = {0.6, 0.3};
    private static final int RETURN_TICKS = 70;
    private static final int LEAST_RETURN = 6;
    private static final int RETURN_TESTS = 40;
    private static final double RETURN_PLACE = 0.2;
    private static final double RETURN_MOTION = 0.08;
    private static final boolean CROSS = "true".equals(System.getProperty("pkc.route.cross"));
    private static final double CROSS_SHARE = 0.15;
    private static final double WHOLE_SHARE = Double.parseDouble(System.getProperty("pkc.route.poolShare", "0"));
    private static final double RETURN_FAR = 1.2;
    private static final double MOTION_WEIGHT = 5.0;
    private static final double SAME_STATE = 0.004;
    private static final double EXACT_HEIGHT = 1.0e-6;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private final Config config;
    private final AtomicLong work = new AtomicLong();
    private final AtomicLong opens = new AtomicLong();
    private final AtomicLong searches = new AtomicLong();
    private final AtomicLong tests = new AtomicLong();
    private final AtomicLong returned = new AtomicLong();
    private final StringBuilder note = new StringBuilder();
    private final long began = System.nanoTime();
    private final List<Route> others = new ArrayList<Route>();
    private List<Hunt> hunts = new ArrayList<Hunt>();
    private final Set<List<Integer>> tried = new HashSet<List<Integer>>();
    private final List<Stand> stands = new ArrayList<Stand>();
    private final List<Stride> strides = new ArrayList<Stride>();
    private final AtomicLong strode = new AtomicLong();
    private final AtomicLong hunted = new AtomicLong();
    private volatile long strodeAtGain;
    private final Map<FastPlayer, Bound> bounds = new IdentityHashMap<FastPlayer, Bound>();
    private final List<FastPlayer> steep = new ArrayList<FastPlayer>();
    private Mark[] marks = new Mark[0];
    private PlanMap map;
    private PlanForward.Fallen falls;
    private Route best;
    private int busy;
    private Throwable failure;
    private Route walkedFrom;
    private int walkedTicks = Integer.MAX_VALUE;
    private int walking;
    private boolean walkEnds;
    private int walkKind;
    private RouteChainBeam beam;
    private RouteChainMap chart;
    private Route spine;
    private Route offered;
    private final RouteChainBeam.Asked searchedBefore = new RouteChainBeam.Asked();
    private final AtomicLong beamed = new AtomicLong();
    private final AtomicLong sliced = new AtomicLong();
    private final RouteCross cross;
    private final AtomicLong crossed = new AtomicLong();
    private final AtomicInteger solving = new AtomicInteger();
    private final AtomicLong wholed = new AtomicLong();
    private volatile int wholeFrom = Integer.MAX_VALUE;
    private int barren;
    private final RouteChainPool whole;
    private final double wholeShare;
    private final RouteChainOrders orders;
    private final boolean ordered;
    private final RouteChainLedger ledger = new RouteChainLedger();
    private final RouteChainCut cut;
    private final RouteChainLean lean;
    private final AtomicLong cutting = new AtomicLong();
    private static final double CUT_SHARE = Double.parseDouble(System.getProperty("pkc.cut.share", "0.6"));
    private static final double CUT_BESIDE = Double.parseDouble(System.getProperty("pkc.cut.beside", "0"));

    public RouteChainSeams(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin.copy();
        this.goal = goal;
        this.reach = WaveRoute.reach(goal);
        this.config = config;
        cut = RouteChainCut.ON ? cutter() : null;
        cross = new RouteCross(this::worldAt, origin, way -> reach.reached(way.end()), config.cancelled);
        this.wholeShare = WHOLE_SHARE > 0.0 ? WHOLE_SHARE : RouteChainPool.share(config.threads);
        this.lean = RouteChainLean.ON ? new RouteChainLean(config.threads, config.patience, ledger) : null;
        this.ordered = ORDERS == null ? config.threads >= ORDERS_THREADS || lean != null : !"false".equals(ORDERS);
        this.orders = new RouteChainOrders(this::worldAt, this.origin, goal, config.threads, () -> config.cancelled.getAsBoolean(), (keys, yaws) -> ledger.as(RouteChainLedger.Part.ORDERS, () -> tell(keys, yaws)));
        this.orders.patience = config.patience;
        this.whole = new RouteChainPool(config.threads, () -> new RouteJointRows(world, worlds, origin, goal, () -> config.cancelled.getAsBoolean()));
    }

    private RouteChainCut cutter() {
        double[] rect = goalRect();
        return new RouteChainCut(world, this::later, rect, config.cancelled, new RouteChainCut.Door() {
            @Override
            public boolean joins(int[] keys, float[] yaws, FastPlayer at, int onto, int[] overKeys, float[] overYaws, FastPlayer[] over) {
                return joinsMore(new Route(overKeys, overYaws, over), at, keys, yaws, onto);
            }

            @Override
            public boolean found(int[] keys, float[] yaws) {
                return tell(keys, yaws);
            }

            @Override
            public void arrives(int[] keys, float[] yaws) {
                offers.hop(keys, yaws);
            }

            @Override
            public double left(FastPlayer at) {
                RouteChainMap known = chart;
                RouteChainMap.Node node = known == null ? null : known.under(at);
                return node == null ? Double.NaN : node.bare;
            }
        });
    }

    private boolean cuts() {
        if (cut == null || cutting.get() > (orders.reads() ? CUT_BESIDE : CUT_SHARE) * sliced.get()) {
            return false;
        }
        long began = System.nanoTime();
        boolean ran = ledger.run(RouteChainLedger.Part.CUT, cut::slice);
        if (ran) {
            cutting.addAndGet(System.nanoTime() - began);
            sliced.addAndGet(System.nanoTime() - began);
        }
        return ran;
    }

    private static final class Route {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] states;
        final int flown;

        Route(int[] keys, float[] yaws, FastPlayer[] states) {
            this.keys = keys;
            this.yaws = yaws;
            this.states = states;
            this.flown = flown(states);
        }

        int ticks() {
            return keys.length;
        }

        private static int flown(FastPlayer[] states) {
            int air = 0;
            for (int t = 1; t < states.length; t++) {
                air += states[t].onGround && states[t - 1].onGround ? 0 : 1;
            }
            return air;
        }
    }

    public Result improve(int[] keys, float[] yaws) {
        boolean lands = add(keys, yaws);
        PlanLoose.together(config.threads, () -> {
            while (slice()) {
                Thread.yield();
            }
        });
        if (failure != null) {
            throw new IllegalStateException("seam search failed", failure);
        }
        Result result = new Result();
        synchronized (this) {
            result.keys = best == null ? keys : best.keys.clone();
            result.yaws = best == null ? yaws : best.yaws.clone();
            result.work = work.get();
            for (Hunt h : hunts) {
                note("left " + h);
            }
            for (Stride h : strides) {
                note("stride " + h);
            }
            note(String.format(Locale.ROOT, "opens %.1f s, searches %.1f s, %d of %d back on the old rows", opens.get() / 1.0e9, searches.get() / 1.0e9, returned.get(), tests.get()));
            result.note = lands || best != null ? note.toString() : "does not land";
        }
        return result;
    }

    synchronized String note() {
        if (beam != null) {
            note(beam.note());
        }
        for (Stride s : strides) {
            note("stride " + s);
        }
        note("cross " + cross.note());
        note(whole.note());
        note(orders.note());
        note(ledger.note());
        if (cut != null) {
            note(cut.note());
        }
        note(String.format(Locale.ROOT, "strides %.1f s, windows %.1f s", strode.get() / 1.0e9, hunted.get() / 1.0e9));
        return note.toString();
    }

    public boolean add(int[] keys, float[] yaws) {
        Route route = play(keys, yaws);
        return route != null && add(route);
    }

    int shorter(int[] keys, float[] yaws) {
        Route route = play(keys, yaws);
        return route != null && add(route) ? route.ticks() : Integer.MAX_VALUE;
    }

    private synchronized boolean add(Route route) {
        if (CROSS) {
            cross.add(route.keys, route.yaws, route.states);
        }
        if (WHOLE && route.ticks() >= config.leastWalk) {
            whole.add(route.keys, route.yaws, true);
        }
        if (ordered && route.ticks() >= config.leastWalk) {
            orders.meet(route.keys, route.yaws, route.states);
        }
        Route other = best;
        boolean shorter = best == null || route.ticks() < best.ticks();
        if (shorter) {
            ledger.won(ticks(), route.ticks());
            best = route;
            if (cut != null && route.ticks() >= config.leastWalk) {
                cut.route(route.keys, route.yaws, route.states);
            }
            for (Hunt h : hunts) {
                h.lost = true;
            }
        } else {
            other = route;
        }
        if (other != null && !knows(other)) {
            others.add(0, other);
            if (others.size() > config.others) {
                others.remove(others.size() - 1);
            }
        }
        hunts = plan(hunts);
        if (shorter) {
            strodeAtGain = strode.get();
            remark();
        }
        seed(route);
        notifyAll();
        return shorter;
    }

    private boolean knows(Route route) {
        for (Route other : others) {
            if (Arrays.equals(other.keys, route.keys) && Arrays.equals(other.yaws, route.yaws)) {
                return true;
            }
        }
        return best != route && Arrays.equals(best.keys, route.keys) && Arrays.equals(best.yaws, route.yaws);
    }

    public synchronized int ticks() {
        return best == null ? Integer.MAX_VALUE : best.ticks();
    }

    private boolean walkDue() {
        return best.ticks() >= config.leastWalk && (walkedFrom == null || barren < WALK_REACH.length || best.ticks() < walkedTicks);
    }

    private boolean walks() {
        Route route;
        int number;
        synchronized (this) {
            if (!WALKS || best == null || walking == 0 && !walkDue() || config.cancelled.getAsBoolean()) {
                return false;
            }
            number = walking;
            if (number >= Math.max(1, (int) (config.walkShare * config.threads))) {
                return false;
            }
            walking++;
            if (number == 0) {
                walkKind = walkedFrom == null || best.ticks() <= walkedTicks - config.walkGain ? 0 : (walkKind + 1) % WALK_REACH.length;
                walkedFrom = best;
                walkedTicks = best.ticks();
                walkEnds = false;
            }
            route = walkedFrom;
        }
        try {
            if (number == 0) {
                walkAgain(route);
            } else {
                rest();
            }
        } finally {
            synchronized (this) {
                walking--;
                walkEnds |= number == 0;
                notifyAll();
            }
        }
        return true;
    }

    private synchronized void rest() {
        while (!walkEnds) {
            try {
                wait(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private RouteGoal top(Route route, int tick) {
        FastPlayer p = route.states[tick];
        double[] top = Ledge.under(worldAt(tick - 1), p, route.states[tick - 1]);
        return top == null ? landing(p) : new Landing(new AABB(new Vec3dCore(Math.min(top[0], p.posX), p.posY, Math.min(top[2], p.posZ)), new Vec3dCore(Math.max(top[1], p.posX), p.posY, Math.max(top[3], p.posZ))));
    }

    private void walkAgain(Route first) {
        PlanMap known = map();
        Route route = first;
        int from = 0;
        while (from < route.ticks() && !config.cancelled.getAsBoolean()) {
            Route over = route;
            RouteChainWalk walk = new RouteChainWalk(this::worldAt, this::later, goal, t -> top(over, t), (a, b) -> Math.abs(a.posY - b.posY) < SAME_HEIGHT && known.surfaceUnder(a) == known.surfaceUnder(b),
                    Math.max(1, (int) (config.walkShare * config.threads)), config.cancelled, (at, keys, yaws, onto) -> joins(over, at, keys, yaws, onto), WALK_REACH[walkKind], WALK_PATIENCE[walkKind],
                    route.states, route.keys, route.yaws);
            PlanSearch.Given found = null;
            try {
                found = walk.run(from);
            } catch (IllegalStateException e) {
                note("walk again stopped by " + e.getMessage());
            }
            work.addAndGet(walk.work());
            note("walk again (" + walkKind + ") over " + route.ticks() + ":" + walk.note());
            if (found != null) {
                tell(found.keys, found.yaws);
            }
            synchronized (this) {
                from = walk.stuck() == 0 ? Integer.MAX_VALUE : walk.stuck() - route.ticks() + best.ticks();
                route = best;
            }
        }
        synchronized (this) {
            barren = best.ticks() < first.ticks() ? 0 : barren + 1;
            walkedTicks = best.ticks();
        }
    }

    private boolean tell(int[] keys, float[] yaws) {
        boolean shorter = add(keys, yaws);
        if (shorter && config.onRoute != null) {
            config.onRoute.accept(keys.clone(), yaws.clone());
        }
        return shorter;
    }

    private boolean joins(Route route, FastPlayer at, int[] keys, float[] yaws, int onto) {
        return JOINS_MORE ? joinsMore(route, at, keys, yaws, onto) : joinsPlain(route, at, keys, yaws, onto);
    }

    private boolean joinsMore(Route route, FastPlayer at, int[] keys, float[] yaws, int onto) {
        PlanSearch.Given whole = joining(route, at, keys, yaws, onto, ticks());
        return whole != null && tell(whole.keys, whole.yaws);
    }

    private boolean joinsPlain(Route route, FastPlayer at, int[] keys, float[] yaws, int onto) {
        if (!same(at, route.states[onto]) || apart(at, route.states[onto]) > RETURN_FAR) {
            return false;
        }
        RowsReturn.Result back = back(route, at, keys.length, onto);
        if (back.keys == null) {
            return false;
        }
        int[] whole = Arrays.copyOf(keys, keys.length + route.ticks() - onto);
        float[] turns = Arrays.copyOf(yaws, whole.length);
        System.arraycopy(route.keys, onto, whole, keys.length, route.ticks() - onto);
        System.arraycopy(route.yaws, onto, turns, keys.length, route.ticks() - onto);
        System.arraycopy(back.keys, 0, whole, keys.length, back.ticks);
        System.arraycopy(back.yaws, 0, turns, keys.length, back.ticks);
        return tell(whole, turns);
    }

    private RowsReturn.Result back(Route rest, FastPlayer player, int tick, int to) {
        int most = Math.min(RETURN_TICKS, rest.ticks() - to - 1);
        FastWorld[] later = new FastWorld[most];
        for (int i = 0; i < most; i++) {
            later[i] = worldAt(tick + i);
        }
        return RowsReturn.back(later, player.copy(), Arrays.copyOfRange(rest.keys, to, to + most), Arrays.copyOfRange(rest.yaws, to, to + most),
                Arrays.copyOfRange(rest.states, to, to + most + 1), 1, most);
    }

    public boolean slice() {
        if (lean == null) {
            return anyPart();
        }
        if (!lean.enters()) {
            return lean.gains();
        }
        boolean ran = false;
        try {
            ran = leanPart();
            return ran;
        } finally {
            lean.leaves(ran);
        }
    }

    private boolean leanPart() {
        if (ledger.run(RouteChainLedger.Part.ORDERS, orders::step)) {
            return true;
        }
        if (orders.leads() && !orders.stuck()) {
            return lean.waits();
        }
        if (WHOLE && lean.may(RouteChainLedger.Part.WHOLE) && solveWhole(false)) {
            return true;
        }
        if (BEAM && lean.may(RouteChainLedger.Part.BEAM)) {
            RouteChainBeam wide = beam();
            if (wide != null && ledger.run(RouteChainLedger.Part.BEAM, wide::slice)) {
                return true;
            }
        }
        if (cut != null && lean.may(RouteChainLedger.Part.CUT) && ledger.run(RouteChainLedger.Part.CUT, cut::slice)) {
            return true;
        }
        return RouteChainLean.NARROW && lean.may(RouteChainLedger.Part.NARROW) && ledger.run(RouteChainLedger.Part.NARROW, this::narrow)
                || WHOLE && lean.may(RouteChainLedger.Part.WHOLE) && solveWhole(true)
                || orders.busy() && lean.waits()
                || (lean.may(RouteChainLedger.Part.ORDERS) || orders.owes()) && ledger.run(RouteChainLedger.Part.ORDERS, () -> orders.step(true));
    }

    private boolean anyPart() {
        if (ordered && ledger.run(RouteChainLedger.Part.ORDERS, orders::step)) {
            return true;
        }
        if (cuts() || WHOLE && solveWhole(false)) {
            return true;
        }
        long began = System.nanoTime();
        if (CROSS && crossed.get() <= CROSS_SHARE * sliced.get() && cross.step()) {
            RouteCross.Way way = cross.best();
            if (way.ticks() < ticks()) {
                tell(way.keys, way.yaws);
            }
            long spent = System.nanoTime() - began;
            crossed.addAndGet(spent);
            sliced.addAndGet(spent);
            return true;
        }
        if (BEAM && beamed.get() <= SHARE * sliced.get()) {
            RouteChainBeam wide = beam();
            boolean ran = wide != null && ledger.run(RouteChainLedger.Part.BEAM, wide::slice);
            if (ran) {
                long spent = System.nanoTime() - began;
                beamed.addAndGet(spent);
                sliced.addAndGet(spent);
                return true;
            }
        }
        boolean more = !BEAM && walks() || ledger.run(RouteChainLedger.Part.NARROW, this::narrow);
        sliced.addAndGet(System.nanoTime() - began);
        return more || WHOLE && solveWhole(true);
    }

    private boolean solveWhole(boolean idle) {
        int now = ticks();
        if (!idle && now >= wholeFrom && wholed.get() > wholeShare * sliced.get()) {
            return false;
        }
        long began = System.nanoTime();
        solving.incrementAndGet();
        try {
            boolean ran = ledger.run(RouteChainLedger.Part.WHOLE, () -> whole.slice((keys, yaws) -> ledger.as(RouteChainLedger.Part.WHOLE, () -> tell(keys, yaws))));
            wholeFrom = ran ? now : wholeFrom;
            return ran;
        } catch (RuntimeException e) {
            note("whole route stopped by " + e);
            return false;
        } finally {
            solving.decrementAndGet();
            wholed.addAndGet(System.nanoTime() - began);
        }
    }

    private RouteChainBeam beam() {
        RouteChainBeam now;
        Route other = null;
        synchronized (this) {
            if (!WALKS || best == null || best.ticks() < config.leastWalk || config.cancelled.getAsBoolean()) {
                return null;
            }
            boolean over = beam != null && best.ticks() < spine.ticks() && (best.ticks() <= RESPINE * spine.ticks() || beam.tired());
            if (beam == null || over) {
                if (beam != null) {
                    note(beam.note());
                }
                RouteChainBeam before = beam;
                spine = best;
                offered = best;
                beam = beamOver(best);
                if (before != null) {
                    before.handOver(beam);
                }
                for (Stand stand : stands) {
                    beam.meet(stand.player, stand.keys, stand.yaws);
                }
            } else if (offered != best) {
                offered = best;
                other = best;
            }
            now = beam;
        }
        if (other != null) {
            now.given(new PlanSearch.Given(other.keys, other.yaws));
        }
        if (WHOLE) {
            now.wish(whole.wishes(now.ticks()));
        }
        return now;
    }

    static final class Blocks implements RouteChainWalk.Places {
        private final PlanMap known;
        private final RouteChainMap chart;

        Blocks(PlanMap known, RouteChainMap chart) {
            this.known = known;
            this.chart = chart;
        }

        @Override
        public boolean same(FastPlayer a, FastPlayer b) {
            if (Math.abs(a.posY - b.posY) >= SAME_HEIGHT || known.surfaceUnder(a) != known.surfaceUnder(b)) {
                return false;
            }
            RouteChainMap.Node one = BY_BLOCK && chart != null ? chart.under(a) : null;
            RouteChainMap.Node other = one == null ? null : chart.under(b);
            return other == null || one.part == other.part;
        }

        @Override
        public double left(FastPlayer p) {
            RouteChainMap.Node node = BY_BLOCK && chart != null && p.onGround ? chart.under(p) : null;
            return node == null || node.bare == Double.POSITIVE_INFINITY ? Double.NaN : node.bare;
        }
    }

    private RouteChainBeam beamOver(Route route) {
        PlanMap known = map();
        return new RouteChainBeam(this::worldAt, this::later, goal, t -> top(route, t), new Blocks(known, chart), config.cancelled, (at, keys, yaws, onto, spare) -> joining(route, at, keys, yaws, onto, route.ticks() + spare), offers, searchedBefore, route.states, route.keys, route.yaws);
    }

    private final RouteChainBeam.Offers offers = new RouteChainBeam.Offers() {
        @Override
        public boolean offer(int[] keys, float[] yaws) {
            return tell(keys, yaws);
        }

        @Override
        public void hop(int[] keys, float[] yaws) {
            if (WHOLE) {
                whole.add(keys, yaws, false);
            }
            if (ordered) {
                orders.window(walked(keys, yaws));
            }
        }

        @Override
        public boolean beside(int[] keys, float[] yaws) {
            Route route = play(keys, yaws);
            if (WHOLE && route != null) {
                whole.add(keys, yaws, true);
            }
            if (ordered && route != null && route.ticks() >= config.leastWalk) {
                orders.meet(route.keys, route.yaws, route.states);
            }
            return route != null;
        }

        @Override
        public int ticks() {
            return RouteChainSeams.this.ticks();
        }

        @Override
        public boolean full() {
            return config.full.getAsBoolean();
        }
    };

    synchronized boolean working() {
        return cut != null && cut.busy() || orders.busy() || WHOLE && (lean == null || solving.get() > 0 || lean.may(RouteChainLedger.Part.WHOLE)) && whole.busy() || beam != null && !beam.idle();
    }

    private PlanSearch.Given joining(Route route, FastPlayer at, int[] keys, float[] yaws, int onto, int under) {
        RowsJoin.Result back = RowsJoin.join(this::worldAt, route.states, route.keys, route.yaws, at, keys.length, onto, under);
        tests.incrementAndGet();
        if (back.keys != null) {
            returned.incrementAndGet();
            return new PlanSearch.Given(joined(keys, keys.length, back.keys, new int[0]), joined(yaws, keys.length, back.yaws, new float[0]));
        }
        PlanSearch.Given air = RouteChainAir.ON ? RouteChainAir.join(this::worldAt, route.states, route.keys, route.yaws, keys, yaws, onto, under) : null;
        if (air != null) {
            returned.incrementAndGet();
            return air;
        }
        if (CROSS) {
            cross.arrive(at, keys, yaws);
        }
        int rest = route.ticks() - onto;
        if (rest > RETURN_TICKS || keys.length + rest >= under) {
            return null;
        }
        Route ends = repaired(at, keys.length, joined(keys, keys.length, Arrays.copyOfRange(route.keys, onto, route.ticks()), new int[0]),
                joined(yaws, keys.length, Arrays.copyOfRange(route.yaws, onto, route.ticks()), new float[0]));
        return ends == null ? null : new PlanSearch.Given(ends.keys, ends.yaws);
    }

    private boolean narrow() {
        if (strode.get() <= (strode.get() - strodeAtGain > config.tiredNanos ? config.tiredStrides : config.strides) * (strode.get() + hunted.get())) {
            long t0 = System.nanoTime();
            if (rate()) {
                strode.addAndGet(System.nanoTime() - t0);
                return true;
            }
            if (walk(false)) {
                return true;
            }
        }
        if (hunt(false) || walk(false) || walk(true)) {
            return true;
        }
        return hunt(true);
    }

    private boolean walk(boolean any) {
        Stride s = stride(any);
        if (s != null) {
            run(s);
        }
        return s != null;
    }

    private boolean hunt(boolean waits) {
        Hunt h = take(waits);
        if (h == null) {
            return false;
        }
        long t0 = System.nanoTime();
        run(h);
        hunted.addAndGet(System.nanoTime() - t0);
        return true;
    }

    private void run(Hunt h) {
        PlanSearch.Result hit = null;
        Throwable problem = null;
        try {
            hit = h.slice();
        } catch (RuntimeException | Error e) {
            problem = e;
        }
        finished(h, hit, problem);
    }

    private synchronized Hunt take(boolean waits) {
        while (failure == null && !config.cancelled.getAsBoolean() && work.get() < config.maxWork) {
            Hunt next = null;
            for (Hunt h : hunts) {
                if (!h.busy && !h.done && (next == null || h.rank() < next.rank())) {
                    next = h;
                }
            }
            if (next != null) {
                next.busy = true;
                busy++;
                return next;
            }
            if (busy == 0 || !waits) {
                return null;
            }
            try {
                wait(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private void failed(Throwable problem) {
        if (problem != null) {
            note("stopped by " + problem);
            failure = problem instanceof RuntimeException ? failure : problem;
        }
    }

    private void finished(Hunt h, PlanSearch.Result hit, Throwable problem) {
        Route from;
        Route told = null;
        Route shorter;
        int at;
        boolean again;
        do {
            synchronized (this) {
                from = best;
                at = h.from;
            }
            shorter = problem == null && hit != null && hit.found && !h.lost ? joined(h, hit, from, at) : null;
            synchronized (this) {
                again = shorter != null && best != from && !h.lost && shorter.ticks() >= best.ticks() && !config.cancelled.getAsBoolean();
            }
        } while (again);
        synchronized (this) {
            busy--;
            h.busy = false;
            h.done |= problem != null;
            failed(problem);
            if (shorter != null && shorter.ticks() < best.ticks()) {
                int saved = best.ticks() - shorter.ticks();
                note(String.format(Locale.ROOT, "-> %d by %s at %d", shorter.ticks(), h, hit.keys.length));
                adopt(h, shorter, saved);
                told = shorter;
            } else if (hit != null && hit.found) {
                note(String.format(Locale.ROOT, "no join of %s at %d, %d ends %s", h, hit.keys.length, h.into == null ? 0 : h.into.ends.size(), shorter == null ? "none" : "" + shorter.ticks()));
                if (h.moved) {
                    h.lost = true;
                    hunts = plan(hunts);
                }
            }
            tidy();
            notifyAll();
        }
        if (told != null && config.onRoute != null) {
            config.onRoute.accept(told.keys.clone(), told.yaws.clone());
        }
    }

    private void tidy() {
        int most = config.full.getAsBoolean() ? config.openWhenFull : config.open;
        List<Hunt> searched = new ArrayList<Hunt>();
        for (Hunt h : hunts) {
            if (h.done && !h.busy) {
                h.close();
            } else if (h.opened && !h.busy) {
                searched.add(h);
            }
        }
        while (searched.size() > most) {
            Hunt worst = searched.get(0);
            for (Hunt h : searched) {
                worst = h.rank() > worst.rank() ? h : worst;
            }
            worst.close();
            searched.remove(worst);
        }
        List<Stride> walked = new ArrayList<Stride>();
        for (Stride s : strides) {
            if (s.ready && s.workers == 0) {
                walked.add(s);
            }
        }
        while (walked.size() > most) {
            Stride worst = walked.get(0);
            for (Stride s : walked) {
                worst = rank(s) > rank(worst) ? s : worst;
            }
            worst.close();
            walked.remove(worst);
        }
    }

    private void adopt(Hunt by, Route shorter, int saved) {
        int end = by.to;
        int start = by.from;
        ledger.won(best.ticks(), shorter.ticks());
        best = shorter;
        if (cut != null) {
            cut.route(shorter.keys, shorter.yaws, shorter.states);
        }
        for (Hunt h : hunts) {
            if (h.from <= start && h.to >= end) {
                h.to -= saved;
                h.shorterThan(h.to - h.from);
                h.moved = true;
            } else if (h.from >= end) {
                h.from -= saved;
                h.to -= saved;
                h.moved = true;
            } else if (h.to <= start) {
                h.moved = true;
            } else {
                h.lost = true;
            }
        }
        hunts = plan(hunts);
        strodeAtGain = strode.get();
        remark();
        seed(best);
    }

    private List<Hunt> plan(List<Hunt> known) {
        List<Hunt> next = new ArrayList<Hunt>();
        Set<List<Integer>> have = new HashSet<List<Integer>>();
        for (Hunt h : known) {
            if (!h.lost && h.guide == null && h.to > h.from && h.to <= best.ticks() && (h.done || h.opened || h.sunk > 0L) && have.add(Arrays.asList(h.from, h.to))) {
                next.add(h);
            }
        }
        for (Hunt h : known) {
            if (!h.lost && h.guide != null && h.opened && !h.done && h.to - h.from > h.guide.keys.length) {
                next.add(h);
            }
        }
        for (Route other : others) {
            guided(other, next);
        }
        List<Integer> joints = joints();
        for (int i = 0; i < joints.size(); i++) {
            for (int j = i + 1; j < joints.size(); j++) {
                int from = joints.get(i);
                int to = joints.get(j);
                boolean whole = to == best.ticks();
                if (to - from >= config.shortest && to - from <= config.longest && (whole || best.states[to].onGround) && have.add(Arrays.asList(from, to))) {
                    next.add(new Hunt(from, to));
                }
            }
        }
        return next;
    }

    private void guided(Route other, List<Hunt> next) {
        List<Integer> mine = contacts(best);
        List<Integer> theirs = contacts(other);
        List<int[]> same = new ArrayList<int[]>();
        same.add(new int[]{0, 0});
        int at = 0;
        for (int a : mine) {
            for (int i = at; i < theirs.size(); i++) {
                FastPlayer p = best.states[a];
                FastPlayer q = other.states[theirs.get(i)];
                if (Math.abs(p.posY - q.posY) < SAME_HEIGHT && Math.hypot(p.posX - q.posX, p.posZ - q.posZ) < SAME_PLACE) {
                    same.add(new int[]{a, theirs.get(i)});
                    at = i + 1;
                    break;
                }
            }
        }
        same.add(new int[]{best.ticks(), other.ticks()});
        for (int i = 0; i + 1 < same.size(); i++) {
            for (int wide = 0; wide <= 1; wide++) {
                int[] a = same.get(Math.max(0, i - wide));
                int[] b = same.get(Math.min(same.size() - 1, i + 1 + wide));
                int[] c = same.get(i);
                int[] d = same.get(i + 1);
                if (d[0] - c[0] > d[1] - c[1] && b[0] - a[0] > b[1] - a[1] && b[0] - a[0] <= WindowRollout.MAX_TICKS && tried.add(Arrays.asList(a[0], b[0], b[1] - a[1], best.ticks(), other.ticks()))) {
                    Hunt h = new Hunt(a[0], b[0]);
                    h.guide = new PlanSearch.Given(Arrays.copyOfRange(other.keys, a[1], b[1]), Arrays.copyOfRange(other.yaws, a[1], b[1]));
                    next.add(h);
                }
            }
        }
    }

    private static List<Integer> contacts(Route route) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = FIRST_JOINT + 1; t < route.ticks(); t++) {
            FastPlayer b = route.states[t];
            if (b.onGround && !route.states[t - 1].onGround && !b.inWater && (b.medium & ~Movement189.MEDIUM_LADDER) == 0) {
                out.add(t);
            }
        }
        return out;
    }

    private List<Integer> joints() {
        List<Integer> joints = new ArrayList<Integer>();
        joints.add(0);
        int last = 0;
        for (int t = FIRST_JOINT + 1; t < best.ticks(); t++) {
            FastPlayer a = best.states[t - 1];
            FastPlayer b = best.states[t];
            boolean lands = b.onGround && !a.onGround && !b.inWater && (b.medium & ~Movement189.MEDIUM_LADDER) == 0;
            boolean grabs = !b.onGround && WindowScene.holds(b) && !WindowScene.holds(a);
            if ((lands || grabs) && t - last >= config.apart) {
                joints.add(t);
                last = t;
            }
        }
        joints.add(best.ticks());
        return joints;
    }

    private Route joined(Hunt h, PlanSearch.Result hit, Route route, int from) {
        int ticks = hit.keys.length;
        for (End end : h.into == null || h.moved ? new ArrayList<End>() : h.into.ends) {
            Route whole = end.tick != ticks ? null : play(joined(route.keys, from, hit.keys, end.keys), joined(route.yaws, from, hit.yaws, end.yaws));
            if (whole != null) {
                return whole;
            }
        }
        int to = h.to;
        if (to > route.ticks() || ticks >= to - from) {
            return null;
        }
        int[] rest = Arrays.copyOfRange(route.keys, to, route.ticks());
        float[] turns = Arrays.copyOfRange(route.yaws, to, route.ticks());
        int[] keys = joined(route.keys, from, hit.keys, rest);
        float[] yaws = joined(route.yaws, from, hit.yaws, turns);
        Route plain = play(keys, yaws);
        if (plain != null) {
            return plain;
        }
        return repaired(route.states[from], from, keys, yaws);
    }

    private Route repaired(FastPlayer at, int from, int[] keys, float[] yaws) {
        LandRepair.Config c = new LandRepair.Config();
        double[] rect = goalRect();
        c.x0 = rect[0];
        c.x1 = rect[1];
        c.z0 = rect[2];
        c.z1 = rect[3];
        c.height = goal.region().min.y;
        c.maxReplays = REPAIR_REPLAYS;
        c.budgetNanos = REPAIR_NANOS;
        c.cancelled = config.cancelled;
        FastWorld[] later = later(from);
        LandRepair.Result r = LandRepair.repair(later == null ? world : later[0], later, at, Arrays.copyOfRange(keys, from, keys.length),
                Arrays.copyOfRange(yaws, from, yaws.length), reach, c);
        work.addAndGet(r.ticksRun);
        return r.landed ? play(joined(keys, from, r.keys, new int[0]), joined(yaws, from, r.yaws, new float[0])) : null;
    }

    private static int[] joined(int[] head, int from, int[] middle, int[] tail) {
        int[] out = Arrays.copyOf(head, from + middle.length + tail.length);
        System.arraycopy(middle, 0, out, from, middle.length);
        System.arraycopy(tail, 0, out, from + middle.length, tail.length);
        return out;
    }

    private static float[] joined(float[] head, int from, float[] middle, float[] tail) {
        float[] out = Arrays.copyOf(head, from + middle.length + tail.length);
        System.arraycopy(middle, 0, out, from, middle.length);
        System.arraycopy(tail, 0, out, from + middle.length, tail.length);
        return out;
    }

    private FastWorld[] later(int tick) {
        return worlds == null ? null : Arrays.copyOfRange(worlds, Math.min(tick, worlds.length - 1), worlds.length);
    }

    private double[] goalRect() {
        AABB r = goal.region();
        return new double[]{finite(r.min.x, -WIDE), finite(r.max.x, WIDE), finite(r.min.z, -WIDE), finite(r.max.z, WIDE)};
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }

    static double quickest(FastPlayer a, FastPlayer b) {
        double run = Math.hypot(b.posX - a.posX, b.posZ - a.posZ) / RUN;
        double up = b.posY - a.posY;
        if (up >= 0.0) {
            return Math.max(run, up / RISE);
        }
        int fall = 0;
        double speed = 0.0;
        for (double y = up; y < 0.0; fall++) {
            speed = (speed + GRAVITY) * DRAG;
            y += speed;
        }
        return Math.max(run, fall);
    }

    private final class Hunt {
        int from;
        int to;
        double possible;
        boolean opened;
        boolean busy;
        boolean done;
        boolean moved;
        boolean lost;
        long used;
        long nanos;
        long sunk;
        PlanForward mapped;
        Into into;
        PlanSearch.Given guide;
        boolean grafted;
        PlanSearch search;
        WindowTail tail;
        String why = "";

        Hunt(int from, int to) {
            this.from = from;
            this.to = to;
            this.possible = quickest(best.states[from], best.states[to]);
        }

        double rank() {
            double least = possible;
            double beside = 0.0;
            double opens = config.firstNanos * Math.max(1.0, (double) (to - from) / config.quickTicks) * PRIOR;
            double weight = PRIOR;
            for (Hunt h : hunts) {
                double both = h == this ? 0.0 : Math.min(to, h.to) - Math.max(from, h.from);
                if (sunk == 0L && h.sunk > 0L && h.from >= from && h.to <= to) {
                    least = Math.max(least, quickest(best.states[from], best.states[h.from]) + h.possible + quickest(best.states[h.to], best.states[to]));
                }
                if (both > 0.0 && h.sunk > 0L) {
                    double alike = Math.pow(both / (Math.max(to, h.to) - Math.min(from, h.from)), config.alike);
                    beside += alike * (h.nanos - h.sunk);
                    opens += alike * h.sunk;
                    weight += alike;
                }
            }
            double lost = Math.pow(Math.max(config.floor, (to - from - least) / (to - from)), config.trust);
            return (Math.max(nanos - sunk, sunk > 0L ? config.firstNanos : opens / weight) + config.shared * beside) * (guide == null ? 1.0 : GUIDED) / lost;
        }

        void close() {
            search = null;
            mapped = null;
            tail = null;
            into = null;
            if (!done) {
                opened = false;
                moved = false;
            }
        }

        void shorterThan(int ticks) {
            if (search != null) {
                search.shorterThan(ticks);
            }
        }

        PlanSearch.Result slice() {
            long t0 = System.nanoTime();
            if (guide != null && !grafted) {
                grafted = true;
                PlanSearch.Result hit = new PlanSearch.Result();
                hit.found = true;
                hit.keys = guide.keys;
                hit.yaws = guide.yaws;
                return hit;
            }
            if (!opened) {
                Route route;
                int first;
                int last;
                synchronized (RouteChainSeams.this) {
                    opened = true;
                    route = best;
                    first = from;
                    last = to;
                    if (lost) {
                        done = true;
                        return null;
                    }
                }
                open(route, first, last);
            }
            PlanSearch.Result hit = null;
            if (search != null) {
                long before = counted();
                hit = search.slice(Math.max(config.firstWork, used));
                spend(counted() - before);
                done = !hit.found && search.idle();
            } else {
                done = true;
            }
            long took = System.nanoTime() - t0;
            nanos += took;
            (sunk == 0L ? opens : searches).addAndGet(took);
            sunk = sunk == 0L ? nanos : sunk;
            if (done) {
                note("done " + this);
            }
            return hit;
        }

        private long counted() {
            return search.work() + mapped.work() + (tail == null ? 0L : tail.ticks);
        }

        private void spend(long cost) {
            used += Math.max(1L, cost);
            work.addAndGet(cost);
        }

        private void open(Route route, int from, int to) {
            int ticks = to - from;
            boolean whole = to == route.ticks();
            WindowTail first = whole ? null : tail(route, to);
            WindowRows.Target target = whole ? null : first.target(to - 1);
            boolean returns = config.returns && !whole && route.states[to].onGround && route.ticks() - to >= LEAST_RETURN;
            if (returns) {
                target = widened(target, route.states[to], route.states[to - 1], to);
            }
            if (!whole && target == null) {
                why += "no target";
                return;
            }
            RouteGoal aim = goal;
            if (!whole) {
                double[] rect = target.rects.get(0);
                double height = route.states[to].posY;
                FastPlayer last = route.states[to - 1];
                aim = new Joint(new AABB(new Vec3dCore(Math.min(rect[0], last.posX), height, Math.min(rect[2], last.posZ)),
                        new Vec3dCore(Math.max(rect[1], last.posX), height, Math.max(rect[3], last.posZ))));
            }
            PlanSearch.Config plain = config(ticks);
            FastPlayer start = route.states[from];
            why = "[" + (route.states[from].onGround ? "g" : "l") + String.format(Locale.ROOT, "%.2f %.2f %.2f to %.2f %.2f %.2f", start.posX, start.posY, start.posZ, route.states[to].posX, route.states[to].posY, route.states[to].posZ) + "]";
            mapped = dry(route, from, to) ? forward(start, aim, new Mark[]{new Mark(route.states[to], to)}, plain.maxTicks, config.cancelled)
                    : PlanSearch.mapped(worldAt(from), later(from), start, aim, plain);
            if (mapped == null || mapped.seekGoal() < 0) {
                why += "no way";
                return;
            }
            possible = mapped.firstGoalTick;
            spend(mapped.work());
            if (possible >= ticks) {
                why += "no shorter";
                return;
            }
            if (guide != null) {
                plain.given.add(guide);
                plain.ownOrders = false;
                plain.maxTicks = Math.min(ticks - 1, guide.keys.length + GUIDED_SPARE);
                if (possible > plain.maxTicks) {
                    return;
                }
            }
            into = whole ? null : new Into(first, target, from, to, route.ticks(), returns ? route : null);
            tail = first;
            plain.mapped = mapped;
            plain.end = into;
            search = new PlanSearch(worldAt(from), later(from), start, aim, plain);
        }

        private boolean dry(Route route, int from, int to) {
            for (int t = from; t <= to; t++) {
                if (route.states[t].inWater || (route.states[t].medium & ~Movement189.MEDIUM_LADDER) != 0 || route.states[t].inWeb) {
                    return false;
                }
            }
            return true;
        }

        private WindowRows.Target widened(WindowRows.Target target, FastPlayer into, FastPlayer before, int to) {
            double[] box = {into.posX - RETURN_PLACE, into.posX + RETURN_PLACE, into.posZ - RETURN_PLACE, into.posZ + RETURN_PLACE};
            double[] speed = {into.motionX - RETURN_MOTION, into.motionX + RETURN_MOTION, into.motionZ - RETURN_MOTION, into.motionZ + RETURN_MOTION};
            double[] top = Ledge.under(worldAt(to - 1), into, before);
            for (int i = 0; i < box.length; i++) {
                boolean low = i % 2 == 0;
                if (top != null) {
                    box[i] = low ? Math.max(box[i], top[i]) : Math.min(box[i], top[i]);
                }
                if (target != null) {
                    double place = target.rects.get(0)[i];
                    double motion = target.motion[i];
                    box[i] = low ? Math.min(box[i], place) : Math.max(box[i], place);
                    speed[i] = low ? Math.min(speed[i], motion) : Math.max(speed[i], motion);
                }
            }
            WindowRows.Target wide = new WindowRows.Target(box);
            wide.motion = speed;
            return wide;
        }

        private WindowTail tail(Route route, int to) {
            return new WindowTail(world, worlds, route.states[to], Arrays.copyOfRange(route.keys, to, route.ticks()),
                    Arrays.copyOfRange(route.yaws, to, route.ticks()), reach, goalRect(), goal.region().min.y, config.cancelled);
        }

        private PlanSearch.Config config(int ticks) {
            PlanSearch.Config c = new PlanSearch.Config();
            c.threads = 1;
            c.eager = true;
            c.slices = true;
            c.maxTicks = ticks - 1;
            c.cancelled = config.cancelled;
            return c;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d-%d%s (%.0f of %d) %.1fM %.1f s%s", from, to, guide == null ? "" : search == null ? " graft" : " guided", possible, to - from, used / MILLION, nanos / 1.0e9, moved ? " moved" : "") + " " + why;
        }
    }

    private FastWorld worldAt(int tick) {
        return worlds == null ? world : worlds[Math.min(tick, worlds.length - 1)];
    }

    private synchronized void note(String text) {
        note.append(String.format(Locale.ROOT, "%n %6.1f s %s", (System.nanoTime() - began) / 1.0e9, text));
    }

    synchronized void map(PlanMap known, PlanForward.Fallen fallen, RouteChainMap way) {
        chart = way;
        orders.on(way);
        map = known;
        falls = fallen;
    }

    private synchronized PlanMap map() {
        if (map == null) {
            double[] low = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
            double[] high = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
            for (FastPlayer p : best.states) {
                low = new double[]{Math.min(low[0], p.posX), Math.min(low[1], p.posY), Math.min(low[2], p.posZ)};
                high = new double[]{Math.max(high[0], p.posX), Math.max(high[1], p.posY), Math.max(high[2], p.posZ)};
            }
            AABB area = new AABB(new Vec3dCore(low[0] - MARGIN, low[1] - MARGIN, low[2] - MARGIN),
                    new Vec3dCore(high[0] + MARGIN, high[1] + UNDER, high[2] + MARGIN));
            PlanTimed timed = worlds == null ? null : PlanTimed.of(world, worlds, worlds.length, origin, area);
            map = new PlanMap(world, timed, origin, area, false, PlanStop.NEVER).atAnyTick();
        }
        return map;
    }

    private void remark() {
        List<Mark> next = new ArrayList<Mark>();
        next.add(new Mark(best.states[0], 0));
        for (int t : contacts(best)) {
            next.add(new Mark(best.states[t], t));
        }
        next.add(new Mark(best.states[best.ticks()], best.ticks()));
        marks = next.toArray(new Mark[0]);
        for (Iterator<Stand> it = stands.iterator(); it.hasNext(); ) {
            Stand stand = it.next();
            if (stand.tick > 0 && (!place(stand) || stand.gain < NEARLY)) {
                it.remove();
            }
        }
        for (Iterator<Stride> it = strides.iterator(); it.hasNext(); ) {
            Stride stride = it.next();
            int to = stands.contains(stride.from) ? mark(stride.aimed.player, stride.from.mark + 1) : PlanMap.NONE;
            if (to < 0 || marks[to].tick - stride.from.tick < stride.possible) {
                stride.lost = true;
                it.remove();
            } else {
                stride.to = to;
                stride.shorterThan(marks[to].tick - stride.from.tick + 1);
            }
        }
    }

    private int mark(FastPlayer p, int from) {
        int out = PlanMap.NONE;
        for (int i = from; i < marks.length; i++) {
            FastPlayer q = marks[i].player;
            double away = Math.max(Math.abs(p.posX - q.posX), Math.abs(p.posZ - q.posZ));
            if (Math.abs(p.posY - q.posY) < SAME_HEIGHT && away <= AROUND) {
                out = i;
            }
        }
        return out;
    }

    private static boolean beside(FastPlayer p, FastPlayer q) {
        return Math.abs(p.posY - q.posY) < SAME_HEIGHT && Math.max(Math.abs(p.posX - q.posX), Math.abs(p.posZ - q.posZ)) <= AROUND;
    }

    private PlanForward forward(FastPlayer from, RouteGoal aim, Mark[] way, int ticks, BooleanSupplier stopped) {
        PlanMap all = map();
        boolean[] stands = new boolean[all.surfaces.length];
        boolean[] holds = new boolean[all.ladders.length];
        double[] low = {from.posX, from.posY, from.posZ};
        double[] high = low.clone();
        for (Mark mark : way) {
            low = new double[]{Math.min(low[0], mark.player.posX), Math.min(low[1], mark.player.posY), Math.min(low[2], mark.player.posZ)};
            high = new double[]{Math.max(high[0], mark.player.posX), Math.max(high[1], mark.player.posY), Math.max(high[2], mark.player.posZ)};
        }
        PlanCells near = new PlanCells(0, all.rows - 1, 0, all.words - 1);
        near.bits = all.area(new double[]{low[0] - BESIDE, high[0] + BESIDE, low[2] - BESIDE, high[2] + BESIDE});
        for (int i = 0; i < stands.length; i++) {
            stands[i] = all.surfaces[i].height >= low[1] - UNDER && all.surfaces[i].height <= high[1] + ABOVE && meets(all.support[i], near.bits);
        }
        for (int i = 0; i < holds.length; i++) {
            holds[i] = all.ladders[i].low <= high[1] + ABOVE && all.ladders[i].high >= low[1] - UNDER && meets(all.columns[i], near.bits);
        }
        int under = from.onGround ? all.surfaceUnder(from) : PlanMap.NONE;
        if (under >= 0) {
            stands[under] = true;
        }
        PlanMap window = all.window(from, aim.region(), stands, holds);
        window.lowest = all.lowest;
        return new PlanForward(window, PlanForward.spared(ticks), stopped, new PlanCrew(null), window.pools.length > 0 == all.pools.length > 0 ? falls : null, stands, holds);
    }

    private static final class Bound {
        final FastPlayer from;
        final FastPlayer[] places;
        final int[] first;
        final boolean ends;

        Bound(FastPlayer from, FastPlayer[] places, boolean ends) {
            this.from = from;
            this.places = places;
            this.ends = ends;
            this.first = new int[places.length];
            Arrays.fill(first, UNKNOWN);
        }
    }

    private Bound bound(FastPlayer p) {
        Bound known = bounds.get(p);
        if (known == null) {
            for (Bound b : bounds.values()) {
                if (b.from.onGround == p.onGround && Math.abs(b.from.posY - p.posY) < SAME_HEIGHT && Math.hypot(b.from.posX - p.posX, b.from.posZ - p.posZ) < NEAR_PLACE
                        && Math.hypot(b.from.motionX - p.motionX, b.from.motionZ - p.motionZ) < NEAR_SPEED) {
                    known = b;
                }
            }
            if (known != null) {
                bounds.put(p, known);
            }
        }
        return known;
    }

    private int first(FastPlayer from, int mark) {
        Bound b = bound(from);
        boolean last = mark == marks.length - 1;
        for (int i = b == null ? -1 : b.places.length - 1; i >= 0; i--) {
            boolean ends = b.ends && i == b.places.length - 1;
            if (last ? ends : !ends && beside(b.places[i], marks[mark].player)) {
                return b.first[i];
            }
        }
        return UNKNOWN;
    }

    private boolean steep(Stand stand) {
        for (FastPlayer p : steep) {
            if (Math.abs(p.posY - stand.player.posY) < BESIDE && Math.hypot(p.posX - stand.player.posX, p.posZ - stand.player.posZ) < BESIDE) {
                return true;
            }
        }
        return false;
    }

    private int far(Stand stand) {
        if (!steep(stand)) {
            return marks.length;
        }
        int far = stand.mark;
        while (far < marks.length - 1 && far < stand.mark + STEEP_SKIPS && first(stand.player, far + 1) >= 0) {
            far++;
        }
        return far;
    }

    private boolean rate() {
        FastPlayer from = null;
        int mark = 0;
        Mark[] way;
        boolean ends;
        Bound bound;
        synchronized (this) {
            for (int i = 0; i < marks.length - 1 && from == null; i++) {
                if (bound(marks[i].player) == null) {
                    from = marks[i].player;
                    mark = i;
                }
            }
            double most = from == null ? NEARLY : Double.MAX_VALUE;
            for (Stand s : stands) {
                if (s.gain > most && bound(s.player) == null && !steep(s) && better(s) < config.crowd / 2) {
                    from = s.player;
                    mark = s.mark;
                    most = s.gain;
                }
            }
            if (from == null) {
                return false;
            }
            int to = mark + 1;
            while (to < marks.length - 1 && (beside(marks[to].player, from) || marks[to + 1].tick - marks[mark].tick <= config.rated)) {
                to++;
            }
            way = Arrays.copyOfRange(marks, mark + 1, to + 1);
            ends = to == marks.length - 1;
            FastPlayer[] places = new FastPlayer[way.length];
            for (int i = 0; i < places.length; i++) {
                places[i] = way[i].player;
            }
            bound = new Bound(from, places, ends);
            bounds.put(from, bound);
        }
        long t0 = System.nanoTime();
        BooleanSupplier late = () -> System.nanoTime() - t0 > config.rateNanos || config.cancelled.getAsBoolean();
        PlanForward mapped = forward(from, goal, way, config.rated, late);
        PlanMap window = mapped.map;
        PlanCells[] areas = new PlanCells[way.length];
        for (int i = 0; i < areas.length; i++) {
            AABB at = ends && i == areas.length - 1 ? goal.region() : landing(way[i].player).region();
            areas[i] = new PlanCells(0, window.rows - 1, 0, window.words - 1);
            areas[i].bits = window.area(new double[]{at.min.x, at.max.x, at.min.z, at.max.z});
        }
        int left = areas.length;
        int[] first = bound.first.clone();
        for (int tick = 0; tick <= config.rated && left > 0 && !late.getAsBoolean(); tick++) {
            PlanCells[] cells = mapped.reached(tick);
            if (late.getAsBoolean()) {
                break;
            }
            for (int i = 0; i < areas.length; i++) {
                for (int s = 0; s < cells.length && first[i] < 0; s++) {
                    if (cells[s] != null && Math.abs(window.surfaces[s].height - way[i].player.posY) < SAME_HEIGHT && cells[s].meets(areas[i])) {
                        first[i] = tick;
                        left--;
                    }
                }
            }
        }
        work.addAndGet(mapped.work());
        synchronized (this) {
            System.arraycopy(first, 0, bound.first, 0, first.length);
            if (left > 0) {
                steep.add(from);
            }
            for (Stand s : stands) {
                s.gain = s.tick == 0 ? 0.0 : gain(s, s.mark);
            }
            note(String.format(Locale.ROOT, "bound from %.2f %.2f %.2f v %.3f at mark %d (%d): %s in %.2f s", from.posX, from.posY, from.posZ, Math.hypot(from.motionX, from.motionZ), mark, marks[Math.min(mark, marks.length - 1)].tick, Arrays.toString(first), (System.nanoTime() - t0) / 1.0e9));
        }
        return true;
    }

    private static RouteGoal landing(FastPlayer p) {
        return new Landing(new AABB(new Vec3dCore(p.posX - AROUND, p.posY, p.posZ - AROUND), new Vec3dCore(p.posX + AROUND, p.posY, p.posZ + AROUND)));
    }

    private double gain(Stand stand, int mark) {
        double plain = stand.beside ? gain(stand.player, stand.tick, mark) : Double.isNaN(stand.left) ? 0.0 : best.ticks() - stand.tick - stand.left;
        double lost = lost(stand, mark);
        return Double.isNaN(lost) ? plain : lost + FINE * plain;
    }

    private double lost(Stand stand, int mark) {
        for (int i = marks.length - 1; i > mark; i--) {
            int mine = first(stand.player, i);
            int other = first(marks[mark].player, i);
            if (mine >= 0 && other >= 0) {
                return marks[mark].tick + other - stand.tick - mine;
            }
        }
        return Double.NaN;
    }

    private double left(Stand from, int to) {
        for (int i = marks.length - 1; i > to; i--) {
            int mine = first(from.player, i);
            int other = first(marks[to].player, i);
            if (mine >= 0 && other >= 0) {
                int least = marks[to].tick + other;
                for (Stand stand : stands) {
                    int there = stand.beside && stand.mark == to ? first(stand.player, i) : UNKNOWN;
                    least = there < 0 ? least : Math.min(least, stand.tick + there);
                }
                return least - from.tick - mine;
            }
        }
        return Double.NaN;
    }

    private double possible(Stand from, int to) {
        double lost = left(from, to);
        int ticks = marks[to].tick - from.tick;
        int first = first(from.player, to);
        return Double.isNaN(lost) ? ticks - (first < 0 ? quickest(from.player, marks[to].player) : first) : lost;
    }

    synchronized void reached(FastPlayer player, int[] keys, float[] yaws, double left) {
        if (WHOLE && keys.length > 0) {
            whole.add(keys, yaws, false);
        }
        if (best != null && keys.length > 0 && keys.length + left < best.ticks()) {
            Stand stand = new Stand(player, keys, yaws);
            stand.left = left;
            stand(stand);
            if (beam != null) {
                beam.meet(player, keys, yaws);
            }
        }
    }

    private boolean place(Stand stand) {
        stand.mark = mark(stand.player, 1);
        stand.beside = stand.mark >= 0;
        for (int i = 0; i < marks.length && !stand.beside; i++) {
            stand.mark = marks[i].tick <= stand.tick ? i : stand.mark;
        }
        if (stand.mark == marks.length - 1) {
            return false;
        }
        stand.gain = gain(stand, stand.mark);
        return true;
    }

    private double gain(FastPlayer p, int tick, int mark) {
        double[] way = way(mark);
        double ahead = PlanKicks.reach(way, p) - PlanKicks.reach(way, marks[mark].player);
        return marks[mark].tick - tick + ahead / RUN;
    }

    private double[] way(int mark) {
        FastPlayer from = marks[mark].player;
        for (int i = mark + 1; i < marks.length; i++) {
            FastPlayer to = marks[i].player;
            double away = Math.hypot(to.posX - from.posX, to.posZ - from.posZ);
            if (away > 1.0) {
                return new double[]{(to.posX - from.posX) / away, (to.posZ - from.posZ) / away};
            }
        }
        return new double[]{0.0, 0.0};
    }

    private void seed(Route route) {
        if (stands.isEmpty()) {
            stands.add(new Stand(origin.copy(), new int[0], new float[0]));
        }
        for (int t : contacts(route)) {
            stand(new Stand(route.states[t], Arrays.copyOf(route.keys, t), Arrays.copyOf(route.yaws, t)));
        }
    }

    private boolean stand(Stand stand) {
        if (!place(stand)) {
            return false;
        }
        int better = 0;
        for (Stand other : stands) {
            if (other.tick <= stand.tick && stand.gain - other.gain < ALIKE_GAIN && alike(other.player, stand.player)) {
                return false;
            }
            if (other.mark == stand.mark && other.beside == stand.beside && other.gain >= stand.gain) {
                better++;
                if (better >= config.crowd) {
                    return false;
                }
            }
        }
        stands.add(stand);
        return true;
    }

    private static boolean meets(long[] a, long[] b) {
        for (int i = 0; i < a.length; i++) {
            if ((a[i] & b[i]) != 0L) {
                return true;
            }
        }
        return false;
    }

    private static boolean alike(FastPlayer p, FastPlayer q) {
        return Math.abs(p.posY - q.posY) < SAME_HEIGHT && Math.hypot(p.posX - q.posX, p.posZ - q.posZ) < ALIKE_PLACE && Math.hypot(p.motionX - q.motionX, p.motionZ - q.motionZ) < ALIKE_SPEED;
    }

    private int better(Stand stand) {
        int out = 0;
        for (Stand other : stands) {
            out += other != stand && other.mark == stand.mark && other.gain > stand.gain ? 1 : 0;
        }
        return out;
    }

    private synchronized Stride stride(boolean any) {
        if (failure != null || config.cancelled.getAsBoolean() || work.get() >= config.maxWork || best == null) {
            return null;
        }
        Stride next = null;
        double least = Double.MAX_VALUE;
        for (Stride s : strides) {
            double rank = !s.free() || !any && s.to > far(s.from) ? Double.MAX_VALUE : rank(s) * (1.0 + s.workers);
            if (rank < least) {
                least = rank;
                next = s;
            }
        }
        Stand from = null;
        int to = 0;
        for (Stand stand : stands) {
            int far = any ? marks.length : far(stand);
            int better = better(stand);
            for (int k = stand.mark + 1; k < marks.length && k <= Math.min(far, stand.mark + config.skips) && better < config.crowd; k++) {
                int ticks = marks[k].tick - stand.tick;
                if (ticks <= 0 || ticks > config.strideTicks || stand.aimed(marks[k].player) || k < marks.length - 2 && beside(marks[k].player, marks[k + 1].player) || stand.tick > 0 && k < marks.length - 1 && beside(stand.player, marks[k].player)) {
                    continue;
                }
                double rank = rank(stand, k, possible(stand, k), 0L, better);
                if (rank < least) {
                    least = rank;
                    from = stand;
                    to = k;
                }
            }
        }
        if (from != null) {
            next = new Stride(from, to);
            from.aims.add(marks[to].player);
            strides.add(next);
        }
        if (next != null) {
            next.workers++;
            busy++;
        }
        return next;
    }

    private double rank(Stride s) {
        return rank(s.from, s.to, possible(s.from, s.to), Math.max(s.used, (long) (s.nanos * SLOWEST)), better(s.from));
    }

    private double rank(Stand from, int to, double spare, long used, int better) {
        int ticks = marks[to].tick - from.tick;
        if (spare <= 0.0) {
            return Double.MAX_VALUE / 2.0;
        }
        double prior = config.strideFirst * Math.sqrt(Math.max(1.0, (double) ticks / config.quickTicks));
        double sure = bound(from.player) == null ? BLIND : 1.0;
        return (prior + used) * (1.0 + config.crowded * better) * sure / (config.floor * ticks + spare + CARRIED * Math.max(0.0, from.gain));
    }

    private void run(Stride s) {
        long t0 = System.nanoTime();
        Throwable problem = null;
        try {
            s.slice();
        } catch (RuntimeException | Error e) {
            problem = e;
        }
        long took = System.nanoTime() - t0;
        strode.addAndGet(took);
        synchronized (this) {
            s.nanos += took;
            s.workers--;
            busy--;
            s.done |= problem != null;
            failed(problem);
            if (s.done && strides.remove(s)) {
                note("walked " + s);
            }
            tidy();
            notifyAll();
        }
    }

    private double[] arrived(Stride s, FastPlayer player, int[] keys, float[] yaws) {
        int[] whole = joined(s.from.keys, s.from.tick, keys, new int[0]);
        float[] turns = joined(s.from.yaws, s.from.tick, yaws, new float[0]);
        Route route;
        int mark;
        double[] way;
        synchronized (this) {
            if (s.lost) {
                return null;
            }
            s.landed = Math.min(s.landed, keys.length);
            s.fresh = true;
            route = best;
            mark = s.to;
            if (mark < marks.length - 1) {
                Stand stand = new Stand(player.copy(), whole, turns);
                way = way(mark);
                if (gain(player, whole.length, mark) < NEARLY) {
                    return whole.length <= marks[mark].tick + 1 ? way : null;
                }
                if (stand(stand)) {
                    note(String.format(Locale.ROOT, "stand %s lands at %d for %d gains %.1f", s, stand.tick, marks[stand.mark].tick, stand.gain));
                    notifyAll();
                }
            } else {
                way = null;
            }
        }
        if (way == null) {
            offer(play(whole, turns), s, "ends");
            return null;
        }
        int later = marks[mark].tick;
        if (whole.length < later) {
            int[] keysOn = joined(whole, whole.length, Arrays.copyOfRange(route.keys, later, route.ticks()), new int[0]);
            float[] yawsOn = joined(turns, whole.length, Arrays.copyOfRange(route.yaws, later, route.ticks()), new float[0]);
            Route plain = play(keysOn, yawsOn);
            offer(plain != null ? plain : repaired(player, whole.length, keysOn, yawsOn), s, "joins");
        }
        return way;
    }

    private void offer(Route route, Object by, String how) {
        synchronized (this) {
            if (route == null || route.ticks() >= best.ticks()) {
                return;
            }
            note(String.format(Locale.ROOT, "-> %d %s %s", route.ticks(), how, by));
        }
        if (add(route) && config.onRoute != null) {
            config.onRoute.accept(route.keys.clone(), route.yaws.clone());
        }
    }

    private static final class Mark {
        final FastPlayer player;
        final int tick;

        Mark(FastPlayer player, int tick) {
            this.player = player;
            this.tick = tick;
        }
    }

    private static final class Stand {
        final FastPlayer player;
        final int[] keys;
        final float[] yaws;
        final int tick;
        final List<FastPlayer> aims = new ArrayList<FastPlayer>();
        int mark;
        double gain;
        double left = Double.NaN;
        boolean beside;

        Stand(FastPlayer player, int[] keys, float[] yaws) {
            this.player = player;
            this.keys = keys;
            this.yaws = yaws;
            this.tick = keys.length;
        }

        boolean aimed(FastPlayer p) {
            for (FastPlayer q : aims) {
                if (Math.abs(p.posY - q.posY) < SAME_HEIGHT && Math.hypot(p.posX - q.posX, p.posZ - q.posZ) < SAME_PLACE) {
                    return true;
                }
            }
            return false;
        }
    }

    private final class Stride {
        final Stand from;
        final Mark aimed;
        final boolean last;
        final List<PlanSearch> turns = new ArrayList<PlanSearch>();
        int to;
        int next;
        int landed = Integer.MAX_VALUE;
        double possible;
        long nanos;
        long used;
        long opening;
        volatile boolean ready;
        int workers;
        volatile boolean done;
        volatile boolean lost;
        volatile boolean fresh;
        RouteGoal aim;
        PlanForward mapped;

        Stride(Stand from, int to) {
            this.from = from;
            this.to = to;
            this.aimed = marks[to];
            this.last = to == marks.length - 1;
            this.possible = quickest(from.player, aimed.player);
        }

        void close() {
            synchronized (turns) {
                turns.clear();
                targets.clear();
                mapped = null;
                next = 0;
                fresh = false;
                ready = false;
            }
        }

        void shorterThan(int ticks) {
            synchronized (turns) {
                for (PlanSearch search : turns) {
                    search.shorterThan(ticks);
                }
            }
        }

        boolean free() {
            synchronized (turns) {
                return !done && (workers == 0 || ready && turns.size() > running.size());
            }
        }

        void slice() {
            if (!ready) {
                open();
                ready = true;
            }
            PlanSearch search = null;
            synchronized (turns) {
                for (int i = 0; i < turns.size() && search == null && !lost; i++) {
                    PlanSearch turn = turns.get(next++ % turns.size());
                    search = running.contains(turn) ? null : turn;
                }
                if (search == null) {
                    done = lost || turns.isEmpty();
                    return;
                }
                running.add(search);
            }
            long before = search.work();
            search.slice(config.strideWork);
            long cost = Math.max(1L, search.work() - before);
            work.addAndGet(cost);
            synchronized (turns) {
                running.remove(search);
                used += cost;
                if (fresh) {
                    fresh = false;
                    for (double share : SOONER) {
                        int target = (int) (possible + Math.round(share * (landed - possible)));
                        if (target < landed && targets.add(target)) {
                            turns.add(search(target));
                        }
                    }
                }
                if (search.idle()) {
                    turns.remove(search);
                }
                done = turns.isEmpty();
            }
        }

        private final List<PlanSearch> running = new ArrayList<PlanSearch>();
        private final Set<Integer> targets = new HashSet<Integer>();

        private void open() {
            long t0 = System.nanoTime();
            int most;
            Mark[] way;
            synchronized (RouteChainSeams.this) {
                most = marks[to].tick - from.tick;
                way = Arrays.copyOfRange(marks, from.mark, to + 1);
            }
            aim = last ? goal : landing(aimed.player);
            mapped = forward(from.player, aim, way, most, config.cancelled);
            int first = mapped.seekGoal();
            used += mapped.work();
            work.addAndGet(mapped.work());
            if (first < 0 || first > most) {
                return;
            }
            possible = first;
            opening = System.nanoTime() - t0;
            for (double share : SHARES) {
                int target = Math.min(most, (int) (first + Math.ceil(share * (most - first))));
                if (targets.add(target)) {
                    turns.add(search(target));
                }
            }
        }

        private PlanSearch search(int target) {
            PlanSearch.Config c = new PlanSearch.Config();
            c.threads = 1;
            c.maxTicks = target;
            c.leastTicks = target;
            c.listWork = 30_000L;
            c.shares = true;
            c.eager = true;
            c.slices = true;
            c.eagerMiss = 0.05;
            c.byOrder = false;
            c.dive = 0.1;
            c.ways = true;
            c.spread = 1.0;
            c.mostRepeats = 0;
            c.coarse = true;
            c.mostAlike = 2;
            c.byEntry = true;
            c.whole = false;
            c.waterBeside = false;
            c.mapped = mapped;
            c.harvest = (player, keys, yaws) -> arrived(this, player, keys, yaws);
            c.cancelled = () -> lost || config.cancelled.getAsBoolean();
            return new PlanSearch(worldAt(from.tick), later(from.tick), from.player, aim, c);
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d(%d) gain %.1f to %d (%.0f of %d)%s %.2fM %.1f+%.1f s", from.tick, from.mark, from.gain, to, possible, marks[Math.min(to, marks.length - 1)].tick - from.tick,
                    landed == Integer.MAX_VALUE ? "" : " landed " + landed, used / MILLION, opening / 1.0e9, (nanos - opening) / 1.0e9);
        }
    }

    static final class Landing implements RouteGoal {
        private final AABB region;

        Landing(AABB region) {
            this.region = region;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && Math.abs(probe.position.y - region.min.y) < SAME_HEIGHT && probe.position.x >= region.min.x && probe.position.x <= region.max.x
                    && probe.position.z >= region.min.z && probe.position.z <= region.max.z;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }

    private static final class Joint implements RouteGoal {
        private final AABB region;

        Joint(AABB region) {
            this.region = region;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return false;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }

    private final class Into implements PlanSearch.End {
        private final WindowTail tail;
        private final WindowRows.Target target;
        private final int offset;
        private final int to;
        private final int ticks;
        private final Route rest;
        private final List<End> ends = new ArrayList<End>();
        private final List<FastPlayer> tested = new ArrayList<FastPlayer>();

        Into(WindowTail tail, WindowRows.Target target, int offset, int to, int ticks, Route rest) {
            this.ticks = ticks;
            this.tail = tail;
            this.target = target;
            this.offset = offset;
            this.to = to;
            this.rest = rest;
        }

        @Override
        public WindowRows.Target target() {
            return target;
        }

        @Override
        public synchronized boolean finish(FastPlayer player, int tick) {
            boolean lands = tail.finish(player, offset + tick) && offset + tick + tail.landedKeys.length < ticks;
            if (lands) {
                ends.add(new End(tick, tail.landedKeys, tail.landedYaws));
            }
            return lands || rest != null && returns(player, tick);
        }

        private boolean returns(FastPlayer player, int tick) {
            FastPlayer into = rest.states[to];
            if (!same(player, into) || apart(player, into) > RETURN_FAR || tested.size() >= RETURN_TESTS || offset + tick >= to) {
                return false;
            }
            for (FastPlayer other : tested) {
                if (apart(other, player) < SAME_STATE) {
                    return false;
                }
            }
            tested.add(player.copy());
            RowsReturn.Result back = back(rest, player, offset + tick, to);
            tests.incrementAndGet();
            if (back.keys == null) {
                return false;
            }
            returned.incrementAndGet();
            int[] keys = Arrays.copyOf(back.keys, rest.ticks() - to);
            float[] yaws = Arrays.copyOf(back.yaws, rest.ticks() - to);
            System.arraycopy(rest.keys, to + back.ticks, keys, back.ticks, keys.length - back.ticks);
            System.arraycopy(rest.yaws, to + back.ticks, yaws, back.ticks, keys.length - back.ticks);
            ends.add(new End(tick, keys, yaws));
            return true;
        }
    }

    private static double apart(FastPlayer a, FastPlayer b) {
        return Math.hypot(a.posX - b.posX, a.posZ - b.posZ) + MOTION_WEIGHT * Math.hypot(a.motionX - b.motionX, a.motionZ - b.motionZ);
    }

    private static boolean same(FastPlayer a, FastPlayer b) {
        return a.onGround == b.onGround && Math.abs(a.posY - b.posY) < EXACT_HEIGHT && Math.abs(a.motionY - b.motionY) < EXACT_HEIGHT;
    }

    private static final class End {
        private final int tick;
        private final int[] keys;
        private final float[] yaws;

        End(int tick, int[] keys, float[] yaws) {
            this.tick = tick;
            this.keys = keys;
            this.yaws = yaws;
        }
    }

    private FastPlayer[] walked(int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        FastPlayer[] states = new FastPlayer[keys.length + 1];
        states[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            work.incrementAndGet();
            states[i + 1] = p.copy();
        }
        return states;
    }

    private Route play(int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        List<FastPlayer> states = new ArrayList<FastPlayer>();
        states.add(p.copy());
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            work.incrementAndGet();
            states.add(p.copy());
            if (reach.reached(p)) {
                return new Route(Arrays.copyOf(keys, i + 1), Arrays.copyOf(yaws, i + 1), states.toArray(new FastPlayer[0]));
            }
        }
        return null;
    }
}

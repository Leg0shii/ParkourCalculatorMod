package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.ToIntBiFunction;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;
import java.util.stream.Collectors;

final class RouteOrder {

    static final class Config {
        int target = 150;
        int runs = 8;
        int width = 3;
        int fill = 40;
        int late = 6;
        int most = 600;
        int hops = 5;
        int wishes = 3;
        double detour = 8.0;
        int ends = 200;
        int spare = 0;
        int enough = 6;
        int tuned = 24;
        boolean once;
        boolean rich = true;
        int quickly = QUICKLY;
        double quickSeconds = QUICK_SECONDS;
        double briefSeconds = Double.POSITIVE_INFINITY;
        boolean cheap;
        int sooner = Integer.MAX_VALUE;
        boolean brief;
        boolean hangs;
        int patience = Integer.MAX_VALUE;
        int hard = 8;
        double miss = 1.0e-5;
        int threads = 1;
        BooleanSupplier stopped = () -> false;
        Consumer<String> note;
        RouteHopTicks taught;
        boolean sets = SETS;
        int beam = BEAM;
        IntSupplier shortest = () -> 0;
    }

    private static final int BEAM = Integer.getInteger("pkc.order.beam", 0);
    private static final int BEAM_TICKS = Integer.getInteger("pkc.order.beamTicks", 15);
    private final Map<Integer, Double> fronts = new HashMap<Integer, Double>();
    private double front = Double.POSITIVE_INFINITY;

    private int limit(int tick) {
        if (config.beam <= 0) {
            return config.target;
        }
        double least = Double.POSITIVE_INFINITY;
        for (int t = Math.max(0, tick - BEAM_TICKS); t <= tick; t++) {
            least = Math.min(least, fronts.getOrDefault(t, Double.POSITIVE_INFINITY));
        }
        front = least < Double.POSITIVE_INFINITY ? least : front;
        return (int) Math.min(config.target, front + config.beam);
    }

    private static final int SHOWN = Integer.getInteger("pkc.order.shown", -1);
    private static final String TOWARDS = System.getProperty("pkc.order.towards");
    private static final int LONGEST = 120;
    private static final int RUNS_ON = 2;
    static final boolean LEDGES = !"false".equals(System.getProperty("pkc.route.orderLedges"));
    private static final boolean GAPS = Boolean.parseBoolean(System.getProperty("pkc.order.climbGaps", String.valueOf(LEDGES)));
    private static final int SIBLINGS_LATER = Integer.getInteger("pkc.order.siblings", 3);
    private static final int FALLS = 40;
    private static final int MOST_RUN = 64;
    private static final int MOST_WALKED = 3;
    private static final boolean WALKS_IN = !"false".equals(System.getProperty("pkc.order.walksIn"));
    private static final boolean LEAVES_START = !"false".equals(System.getProperty("pkc.route.leavesStart"));
    private static final double HARD_FROM = 1.0;
    static final double SOLVED = 6.25e-6;
    private static final double RUNG = 2.0;
    private static final int RUNGS_BELOW = 6;
    private static final double UNSOLVED = Double.parseDouble(System.getProperty("pkc.order.unsolved", "30"));
    private static final int TOUCHES = 4;
    private static final int TURN = 6;
    private static final double SHIFT = 0.75;
    private static final double STRIP_ROOM = Double.parseDouble(System.getProperty("pkc.order.stripRoom", "6.0"));
    private static final double SAME_GRIP = 8.0;
    private static final double SAME_FALL = 32.0;
    private static final double SAME_BOUNCE = 20.0;
    private static final boolean SPRUNG = !"false".equals(System.getProperty("pkc.order.sprung"));
    private static final double SAME_WAY = 0.85;
    private static final double SAME_STATE = 0.05;
    private static final double SAME_REAL = 2.0e-3;
    private static final boolean FACES = !"false".equals(System.getProperty("pkc.order.faces"));
    private static final double FACE_OFF = 0.02;
    private static final int FACES_ASKED = 8;
    private static final double REAL_ROOM = 2.0e-5;
    private static final double LOOSELY = 0.3;
    private static final int EARLIER = 4;
    private static final int LATER = 2;
    private static final int CLIMBS_ASKED = 3;
    private static final int CLIMBS_CLOSE = Integer.getInteger("pkc.order.climbsClose", 3);
    private static final int DROPS_SOONER = 8;
    private static final int DROPS_ALIKE = 4;
    private static final double DROPS_BENT = 0.02;
    private static final double DROPS_NEAR = 0.2;
    private static final int CLIMBS_EARLIER = Integer.getInteger("pkc.order.climbsEarlier", 30);
    private static final int AWAY = 6;
    private static final int SPARE = 3;
    private static final int SWAPS = 7;
    private static final int DEEP = 4;
    private static final boolean MENDS = !"false".equals(System.getProperty("pkc.order.mends"));
    private static final int AGAIN = Integer.getInteger("pkc.order.again", 6);
    private static final boolean JUMPS = !"false".equals(System.getProperty("pkc.order.jumps"));
    private static final boolean ROOFS = !"false".equals(System.getProperty("pkc.order.roofs"));
    private static final double ROOF_BESIDE = 1.5;
    private static final boolean STRIPS = !"false".equals(System.getProperty("pkc.order.strips"));
    private static final int LETS = Integer.getInteger("pkc.order.lets", 4);
    private static final boolean SPRINGS = !"false".equals(System.getProperty("pkc.order.springs"));
    private static final int SPRINGS_LATER = Integer.getInteger("pkc.order.springsLater", 1);
    private static final int JUMPS_OVER = 5;
    private static final int JUMPS_MOST = 3;
    private static final boolean DUCKS = !"false".equals(System.getProperty("pkc.order.ducks"));
    private static final int DUCKS_ON = Integer.getInteger("pkc.order.ducksOn", 2);
    private static final int DUCKS_MOST = Integer.getInteger("pkc.order.ducksMost", 10);
    private static final int DUCKS_BESIDE = 6;
    private static final double LOW_SPEED = Double.parseDouble(System.getProperty("pkc.order.lowSpeed", "0.5"));
    private static final int LOW_OVER = Integer.getInteger("pkc.order.lowOver", 14);
    private static final boolean TURNS = !"false".equals(System.getProperty("pkc.order.turns"));
    private static final boolean INSISTENT = !"false".equals(System.getProperty("pkc.order.careful"));
    private static final int MOST_TOPS = 3;
    private static final int LATER_RUNS = Integer.getInteger("pkc.order.laterRuns", 2);
    private static final int EACH_TURN = Integer.getInteger("pkc.order.turn", 4);
    private static final boolean INSISTS = !"false".equals(System.getProperty("pkc.order.insists"));
    private static final int WALKED = 5;
    private static final int WALKED_LOW = Integer.getInteger("pkc.order.walkedLow", 1);
    private static final int LAST_JUMP = 8;
    private static final double JUMPS_SPARE = 2.0;
    private static final double JUMPS_SPEED = 0.36;
    private static final double ALIKE = Double.parseDouble(System.getProperty("pkc.order.alike", "3"));
    private static final double FALSE = Double.parseDouble(System.getProperty("pkc.order.false", "8"));
    private static final int NEVER = 10000;
    private static final boolean CLIMBS = !"false".equals(System.getProperty("pkc.order.swapsClimb"));
    private static final int LOOSE = 4;
    private static final int LOOSER = Integer.getInteger("pkc.order.looser", 30);
    private static final double LARGE = 4.0;
    private static final int LARGER = 2;
    private static final int FEW = Integer.getInteger("pkc.order.few", 3);
    private static final int BARREN = Integer.getInteger("pkc.order.barren", 8);
    private static final boolean SELF = !"false".equals(System.getProperty("pkc.order.self"));
    private static final boolean AIRS = !"false".equals(System.getProperty("pkc.order.airs"));
    private static final double LEAVES_SPEED = 0.65;
    private static final int AIR_SPARE = 2;
    private static final int JUMPS_LESS = 4;
    private static final int[] ANY_AIR = {0, Integer.MAX_VALUE};
    private static final int[] NO_AIR = {0, -1};
    private final Map<List<Double>, int[]> airs = new ConcurrentHashMap<List<Double>, int[]>();
    private static final double LOW_NEAR = Double.parseDouble(System.getProperty("pkc.order.lowNear", "4.5"));
    private static final double LOW_ROOF = 0.5;
    private static final double PROVED_MISS = Double.parseDouble(System.getProperty("pkc.order.proved", "0.003"));
    private static final int CHAIN_HANGS = Integer.getInteger("pkc.order.chainHangs", 3);
    private static final boolean CHAINS = !"false".equals(System.getProperty("pkc.order.chains"));
    private static final boolean LIKE_FREE = !"false".equals(System.getProperty("pkc.order.likeFree"));
    private static final int DUCKED = 3;
    private static final boolean FLATS = !"false".equals(System.getProperty("pkc.order.flats"));
    private static final int FLAT = 2;
    private static final int FLAT_STARTS = Integer.getInteger("pkc.order.flatStarts", 4);
    private static final int ENTERS_WITHIN = 2;
    private static final int FILLS = Integer.getInteger("pkc.order.fills", 5);
    private static final int FILLED_LESS = 3;
    private static final double FILLS_BENT = Math.pow(Double.parseDouble(System.getProperty("pkc.order.fillsBent", "0.012")), 2.0);
    private static final int FILLS_BENDS = Integer.getInteger("pkc.order.fillsBends", 4);
    private static final boolean ENTERS = !"false".equals(System.getProperty("pkc.order.enters"));
    private static final int ENTER = PlanMap.NONE - 2;
    private static final int ENTERED = 2;
    private static final int ENTERS_APART = 10;
    private static final int LOW = -2;
    private static final int JUMPED = 12;
    private static final int BEHIND = 2;
    private static final double QUICK_SECONDS = Double.parseDouble(System.getProperty("pkc.order.quickSeconds", "3"));
    private static final int QUICKLY = Integer.getInteger("pkc.order.quickly", 50);
    private static final int[] STANDS = {0};
    private static final int[] RUN_UPS = {0, 1, 2, 3, 5, 7, 10};
    private static final RouteOrderLabel NOWHERE = new RouteOrderLabel(null, PlanMap.NONE, 0, 0, null, null, 0.0, false);
    private static final double TELLS_NEAR = 0.003;
    private static final boolean TELLS = Boolean.getBoolean("pkc.order.swapsTrace");
    private static final int EXTRA = 4;
    private static final boolean HOVERS = !"false".equals(System.getProperty("pkc.order.hovers"));
    private static final double HOVER_FALL = 0.05;
    private static final int CLIMBS_ON = 16;
    private static final boolean READS_NEAR = !"false".equals(System.getProperty("pkc.order.readsNear"));
    private static final boolean ENTERS_LATER = !"false".equals(System.getProperty("pkc.order.entersLater"));
    private static final boolean CATCHES_ALL = Boolean.getBoolean("pkc.order.catchesAll");
    private static final boolean CATCHES_UP = !"false".equals(System.getProperty("pkc.order.catchesUp"));
    private static final boolean SNEAKS_OVER = "true".equals(System.getProperty("pkc.order.sneaksOver"));
    private static final int ABOVE = 3;
    private static final int RECENT = 6;
    private static final int FLOWN_TICKS = Integer.getInteger("pkc.order.flown", 36);
    private static final int RECENT_TICKS = Integer.getInteger("pkc.order.recent", 60);
    private static final int FITS_TICKS = Integer.getInteger("pkc.order.fits", 90);
    private static final double CLOSE_REAL = 1.0e-7;
    private static final boolean EXCESS = Boolean.getBoolean("pkc.atlas.excess");
    private static final double READS = Double.parseDouble(System.getProperty("pkc.order.reads", "0.6"));
    private static final boolean TOUCHES_LIGHTLY = !"false".equals(System.getProperty("pkc.order.touchesLightly"));
    private static final double TOUCHES_FOR = 0.3;
    private static final int MOST_BACK = Integer.getInteger("pkc.order.goesBack", 60);
    private static final double JOINS = 0.25;
    private static final int SPREAD_BEFORE = Integer.getInteger("pkc.order.spreadBefore", 3);
    private static final int SPREAD_AFTER = Integer.getInteger("pkc.order.spreadAfter", 3);
    private static final int SPREAD_BEAM = Integer.getInteger("pkc.order.spreadBeam", 5);
    private static final double SPREAD_SECONDS = 1.5;
    private static final double SPREAD_DEEP = Double.parseDouble(System.getProperty("pkc.order.spreadDeep", "3"));
    private static final int SPREAD_CHECKS = Integer.getInteger("pkc.order.spreadChecks", 2);
    private static final int SPREAD_LEAD = Integer.getInteger("pkc.order.spreadLead", 6);
    private static final long SPREAD_TURN = Long.getLong("pkc.order.spreadTurn", 200L) * 1000000L;
    private static final double SPREAD_AGAIN = 0.25;
    private static final double SPREAD_LAST = 1.0;
    private static final double SPREAD_ON = 3.0;
    private static final double SPREAD_ON_MISS = 0.02 * 0.02;
    private static final double SPREAD_CORNERED = 0.06 * 0.06;
    static final int BEYOND = Integer.getInteger("pkc.order.beyond", 4);
    private static final int SPREAD_LONGER = 2;
    private static final int SPREAD_ALIKE = Integer.getInteger("pkc.order.spreadAlike", 6);
    private static final int SPREAD_BENDS = Integer.getInteger("pkc.order.spreadBends", 2);
    private static final int SPREAD_BENT = 10;
    private static final int SPREAD_WAYS = Integer.getInteger("pkc.order.spreadWays", 2);
    private static final int SPREAD_IDLE = 4;
    private static final int SPREAD_LATER = Integer.getInteger("pkc.order.spreadLater", 5);
    private static final boolean HINTS = !"false".equals(System.getProperty("pkc.order.hints"));
    private static final boolean ROWS = !"false".equals(System.getProperty("pkc.order.rows"));
    private static final boolean SPREAD_ENTERS = !"false".equals(System.getProperty("pkc.order.spreadEnters"));
    private static final boolean RUNS_BEHIND = !"false".equals(System.getProperty("pkc.order.runsBehind"));
    private static final int SPREAD_SETTLING = Integer.getInteger("pkc.order.spreadSettling", 5);
    private static final int SPREAD_SETTLES = Integer.getInteger("pkc.order.spreadSettles", 4);
    private static final boolean SPREAD_WIDE = !"false".equals(System.getProperty("pkc.order.spreadWide"));
    private static final double SPREAD_WORSE = 9.0;
    private static final double SPREAD_LONGER_TIME = 2.0;
    private static final int SPREAD_WANDERS = Integer.getInteger("pkc.order.spreadWanders", 6);
    private static final double SPREAD_CLOSE = 0.04;
    private static final int SPREAD_LESS = 5;
    private static final int SPREAD_MORE = 4;
    private static final double SPREAD_SETTLED = 0.98;
    private static final double SPREAD_SETTLE_MISS = Double.parseDouble(System.getProperty("pkc.order.spreadSettleMiss", "0.75"));
    private static final int SPREAD_TRADES = Integer.getInteger("pkc.order.spreadTrades", 3);
    private static final int SPREAD_WHOLES = 12;
    private static final int SPREAD_GROWN = Integer.getInteger("pkc.order.spreadGrown", 3);
    private static final int SPREAD_GROWS = 4;
    private static final double SPREAD_GAINS = 0.95;
    private static final double SPREAD_STALE = Double.parseDouble(System.getProperty("pkc.order.spreadStale", "1"));
    private static final double SPREAD_FAR = 4.0;
    private static final double SPREAD_NEAR = 1.0e-4;
    private static final boolean BENDS_LAST = !"false".equals(System.getProperty("pkc.order.bendsLast"));
    private static final boolean COMBINES = !"false".equals(System.getProperty("pkc.order.combines"));
    private static final int COMBINED_MOST = 8;
    private static final boolean STARTS = !"false".equals(System.getProperty("pkc.order.starts"));
    private static final int REGRABS = Integer.getInteger("pkc.order.regrabs", 0);
    private static final int REGRABS_EACH = 4;
    private static final int REGRABS_RUN = 3;
    private static final int REGRABS_WHOLE = 8;
    private static final boolean PAIRS = !"false".equals(System.getProperty("pkc.order.pairs"));
    private static final double BENDS = Math.pow(Double.parseDouble(System.getProperty("pkc.order.bends", "0.06")), 2);
    private static final double GRAINS = 1.0e5;
    private final Set<Long> stiff = ConcurrentHashMap.newKeySet();
    private static final double FAR = 1.0;
    private static final int BEFORE = 5;
    private static final int AFTER = 3;
    private static final int LAST = Integer.getInteger("pkc.order.last", 2);
    private static final int MOST_BESIDE = Integer.getInteger("pkc.order.mostBeside", 600);
    private static final boolean SIDES_KEPT = !"false".equals(System.getProperty("pkc.order.sidesKept"));
    private static final int FIRST_BESIDE = 60;
    private static final double BESIDES = 3.0;
    private static final int SCREEN = Integer.getInteger("pkc.order.screen", 2);
    private static final double SCREENED = 1.0e-2;
    private static final double BESIDE = 1.0e-3;
    private static final double SAME_AHEAD = 0.02;

    private final RouteChainMap chain;
    private final PlanMap map;
    private final AABB goal;
    private final Config config;
    private final List<List<RouteChainMap.Node>> tiles = new ArrayList<List<RouteChainMap.Node>>();
    private final double[] least;
    private double[] lefts;
    private List<RouteOrderLabel> route;
    private static final double LISTED_SPEED = Double.parseDouble(System.getProperty("pkc.order.listedSpeed", "0.6"));
    private static final double LISTED_SPARE = 1.0;
    private final Map<Integer, double[]> onwards = new ConcurrentHashMap<Integer, double[]>();
    private final Map<RouteChainMap.Node, Map<Integer, List<Step>>> towards = new ConcurrentHashMap<RouteChainMap.Node, Map<Integer, List<Step>>>();
    private final Map<RouteChainMap.Node, List<Step>> besides = new ConcurrentHashMap<RouteChainMap.Node, List<Step>>();
    private static final int APART = Integer.getInteger("pkc.order.apart", 4);
    private final Map<RouteChainMap.Node, List<Step>> steps = new ConcurrentHashMap<RouteChainMap.Node, List<Step>>();
    private final Map<List<Object>, Integer> broken = new ConcurrentHashMap<List<Object>, Integer>();
    private final RouteHopTicks refuted = new RouteHopTicks();
    private final RouteHopTicks learned = new RouteHopTicks();
    List<RouteOrderLabel> asked = Collections.emptyList();
    private double slack;
    private int even;
    private RouteOrderLabel flew;
    private boolean deep;

    void deep(boolean on) {
        if (on != deep) {
            deep = on;
            flew = null;
            started.clear();
            spreads.clear();
            broken.clear();
            refuted.clear();
            learned.clear();
            anew();
        }
    }

    private Map<List<Object>, RouteOrderLabel> reaches;
    private static final boolean FUTILE = !"false".equals(System.getProperty("pkc.order.futile"));
    private final Map<Integer, Integer> futile = new ConcurrentHashMap<Integer, Integer>();
    private final Map<RouteOrderLabel, Integer> arrivals = new ConcurrentHashMap<RouteOrderLabel, Integer>();
    private Map<Integer, Integer> soonest = new ConcurrentHashMap<Integer, Integer>();
    private static final double EVEN = 0.5;
    private static final double GROWN = Double.parseDouble(System.getProperty("pkc.order.grown", "0.012"));
    private static final int FREES = Integer.getInteger("pkc.order.frees", 7);
    private static final int FREES_BESIDE = 2;
    private static final int FREES_SOONER = Integer.getInteger("pkc.order.freesSooner", 1);
    private static final double FREES_SECONDS = Double.parseDouble(System.getProperty("pkc.order.freesSeconds", "4"));
    private static final int FREES_ROUNDS = 3;
    private static final double FREES_LESS = 0.5;
    private static final boolean AGAIN_SIDES = !"false".equals(System.getProperty("pkc.order.againSides"));
    private static final double AGAIN_FROM = 0.6 * 0.6;
    private static final double AGAIN_LESS = 0.8;
    private static final boolean HOPPED = !"false".equals(System.getProperty("pkc.order.hopped"));
    private final Set<List<Object>> hoppedBefore = Collections.synchronizedSet(new HashSet<List<Object>>());
    private final Set<String> refused = Collections.synchronizedSet(new HashSet<String>());
    int joins;
    int wholes;
    private final long[] goalCells;
    private final List<List<Object>> open = new ArrayList<List<Object>>();
    private final Map<List<Object>, double[]> ahead = new HashMap<List<Object>, double[]>();
    private final Map<RouteChainMap.Node, double[][]> wishes = new ConcurrentHashMap<RouteChainMap.Node, double[][]>();
    private final Map<List<Object>, Integer> grips = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> held = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> dropped = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> drops = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, List<Fall>> falls = new ConcurrentHashMap<List<Object>, List<Fall>>();
    private double[][] rungs;
    private final ConcurrentLinkedQueue<RouteOrderFlight> flights = new ConcurrentLinkedQueue<RouteOrderFlight>();
    final RouteOrderFlight.Scene scene;
    final int longest;
    final List<RouteOrderLabel> ends = new ArrayList<RouteOrderLabel>();
    double nearest = Double.POSITIVE_INFINITY;
    final Map<String, RouteOrderLabel> nearly = new LinkedHashMap<String, RouteOrderLabel>();
    final Map<String, RouteOrderLabel> fitted = new ConcurrentHashMap<String, RouteOrderLabel>();
    int tuned;
    private final Map<Integer, Integer> stood = new HashMap<Integer, Integer>();
    private final Map<List<Object>, Integer> seen = new HashMap<List<Object>, Integer>();
    final Map<String, Integer> skipped = new LinkedHashMap<String, Integer>();
    BooleanSupplier reached = () -> false;
    Consumer<RouteOrderLabel> solved = label -> { };
    ToIntBiFunction<RouteOrderLabel, Boolean> steers = (label, must) -> RouteOrderTune.LANDS;
    double[][] known;
    int made;
    int cut;
    int tried;
    int gripped;
    private final Map<List<Object>, RouteOrderLabel> catches = new ConcurrentHashMap<List<Object>, RouteOrderLabel>();
    int landed;
    int kept;

    RouteOrder(RouteChainMap chain, AABB goal, Config config) {
        this(chain, chain.map, goal, config);
    }

    static PlanMap begun(PlanMap map, FastPlayer start) {
        if (start.onGround) {
            return map;
        }
        int ladder = WindowScene.holds(start) ? map.ladderUnder(start) : PlanMap.NONE;
        return ladder < 0 ? map.standing(start, PlanMap.NONE) : map.holding(start, ladder);
    }

    RouteOrder(RouteChainMap chain, PlanMap map, AABB goal, Config config) {
        this.chain = chain;
        this.map = map;
        this.goal = goal;
        this.config = config;
        this.goalCells = map.area(new double[]{goal.min.x, goal.max.x, goal.min.z, goal.max.z});
        this.scene = new RouteOrderFlight.Scene(map, chain.map);
        scene.tells = config.note != null;
        this.longest = config.target + 1;
        this.least = new double[map.surfaces.length];
        Arrays.fill(least, Double.POSITIVE_INFINITY);
        for (int i = 0; i < map.surfaces.length; i++) {
            tiles.add(new ArrayList<RouteChainMap.Node>());
        }
        for (RouteChainMap.Node node : chain.nodes) {
            if (node.stands()) {
                tiles.get(node.surface).add(node);
            }
        }
        rests();
        for (int t = 0; t <= config.target; t++) {
            open.add(new ArrayList<Object>());
        }
    }

    private void rests() {
        Arrays.fill(least, Double.POSITIVE_INFINITY);
        rungs = new double[map.ladders.length][];
        for (RouteChainMap.Node node : chain.nodes) {
            if (node.stands()) {
                least[node.surface] = Math.min(least[node.surface], left(node));
            } else if (node.ladder >= 0) {
                rung(node.ladder, Math.round(node.height * RUNG), left(node));
            }
        }
    }

    private double left(RouteChainMap.Node node) {
        return lefts == null ? node.left : lefts[node.id];
    }

    void detours(RouteOrderLabel end) {
        route = placed(end);
        config.target = end.tick - 1;
        lefts = new double[chain.nodes.size()];
        Arrays.fill(lefts, Double.POSITIVE_INFINITY);
        List<RouteOrderLabel> from = new ArrayList<RouteOrderLabel>();
        from.add(route.get(0).before);
        for (int i = 0; i < route.size(); i++) {
            RouteOrderLabel to = route.get(i);
            lefts[to.node.id] = Math.min(lefts[to.node.id], end.tick - to.tick);
            if (!to.ends) {
                from.add(to);
            }
        }
        for (int hop = 0; hop < AWAY; hop++) {
            double[] next = lefts.clone();
            for (RouteChainMap.Node node : chain.nodes) {
                for (RouteChainMap.Hop to : node.hops.values()) {
                    next[node.id] = Math.min(next[node.id], to.ticks + lefts[to.to.id]);
                }
            }
            lefts = next;
        }
        rests();
        open.clear();
        for (int t = 0; t <= config.target; t++) {
            open.add(new ArrayList<Object>());
        }
        ahead.clear();
        wishes.clear();
        grips.clear();
        shelves.clear();
        held.clear();
        dropped.clear();
        drops.clear();
        catches.clear();
        seen.clear();
        stood.clear();
        ends.clear();
        nearly.clear();
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            grow(crew, from);
            for (int t = 1; t <= config.target && !config.stopped.getAsBoolean(); t++) {
                step(crew, t);
            }
        } finally {
            crew.shutdown();
        }
    }

    private static List<RouteOrderLabel> placed(RouteOrderLabel end) {
        List<RouteOrderLabel> real = end.chain();
        List<RouteOrderLabel> out = end.settled().chain();
        for (int i = 0; i < out.size(); i++) {
            RouteOrderLabel to = out.get(i);
            RouteOrderLabel was = real.get(i);
            boolean stands = was.x != null;
            to.x = stands ? was.x : end.x;
            to.z = stands ? was.z : end.z;
            to.drag = stands ? was.drag : PlanReach.DRAG;
            to.moveX = stands ? was.moveX : to.moves(end, 0);
            to.moveZ = stands ? was.moveZ : to.moves(end, 1);
            to.sprints = was.sprints;
        }
        return out;
    }

    static final class Step {
        final RouteChainMap.Node to;
        final int ticks;
        final int ladder;

        Step(RouteChainMap.Node to, int ticks, int ladder) {
            this.to = to;
            this.ticks = ticks;
            this.ladder = ladder;
        }
    }

    List<Step> steps(RouteChainMap.Node at) {
        List<Step> known = steps.get(at);
        if (known != null) {
            return known;
        }
        Map<List<Integer>, Step> out = new LinkedHashMap<List<Integer>, Step>();
        for (RouteChainMap.Hop hop : at.hops.values()) {
            if (hop.swims) {
                continue;
            }
            if (hop.to.surface >= 0) {
                sooner(out, hop.to, lifted(at, hop), PlanMap.NONE, APART);
            } else if (CLIMBS && hop.to.ladder >= 0) {
                for (RouteChainMap.Hop off : hop.to.hops.values()) {
                    if (!off.swims && off.to.surface >= 0 && off.to != at) {
                        sooner(out, off.to, hop.ticks + off.ticks, hop.to.ladder, APART);
                    }
                }
            }
        }
        known = new ArrayList<Step>(out.values());
        if (SELF && at.surface >= 0 && !map.surfaces[at.surface].bouncy) {
            known.add(again(at));
        }
        steps.put(at, known);
        return known;
    }

    private int lifted(RouteChainMap.Node at, RouteChainMap.Hop hop) {
        if (!LIFTS || at.surface < 0 || at.bounce > 0.0 || map.surfaces[at.surface].bouncy) {
            return hop.ticks;
        }
        double rise = map.surfaces[hop.to.surface].height - map.surfaces[at.surface].height;
        return rise > STEPPED ? Math.max(hop.ticks, airborne(map.effects.jump, rise)) : hop.ticks;
    }

    int arcs(RouteOrderLabel at, Step step) {
        return !LIFTS || at.surface < 0 || at.bounce > 0.0 ? step.ticks : Math.max(step.ticks, airborne(map.effects.jump, map.surfaces[step.to.surface].height - map.surfaces[at.surface].height));
    }

    private static final boolean LIFTS = !"false".equals(System.getProperty("pkc.order.lifts"));
    private static final double STEPPED = 0.6;

    private final Map<RouteChainMap.Node, Boolean> low = new ConcurrentHashMap<RouteChainMap.Node, Boolean>();

    private final Map<RouteChainMap.Node, Step> agains = new ConcurrentHashMap<RouteChainMap.Node, Step>();

    private Step again(RouteChainMap.Node at) {
        Step known = agains.get(at);
        if (known == null) {
            known = hopped(at);
            agains.put(at, known);
        }
        return known;
    }

    private Step hopped(RouteChainMap.Node at) {
        double height = map.surfaces[at.surface].height;
        return new Step(at, low(height) && (!ROOFS || roofed(at.x, at.z, height)) ? DUCKED : JUMPED, PlanMap.NONE);
    }

    private boolean ducks(RouteChainMap.Node at) {
        return DUCKS && at != null && at.surface >= 0 && low.computeIfAbsent(at, node -> again(node).ticks <= DUCKED);
    }

    private boolean low(double height) {
        return map.ceilingsBetween(height, height + LOW_ROOF).length > 0;
    }

    private boolean covered(double x, double z, double height) {
        for (double[] b : map.blocks) {
            double under = b[4] - WindowScene.BODY - height;
            if (under > -PlanReach.SAME && under < LOW_ROOF && x > b[0] && x < b[1] && z > b[2] && z < b[3]) {
                return true;
            }
        }
        return false;
    }

    private boolean enters(double[] xs, double[] zs, int tick, int until, double height) {
        if (covered(xs[tick], zs[tick], height)) {
            return false;
        }
        for (int t = tick + 1; t <= Math.min(until, tick + ENTERS_WITHIN); t++) {
            if (covered(xs[t], zs[t], height)) {
                return true;
            }
        }
        return false;
    }

    private boolean roofed(double x, double z, double height) {
        for (double[] b : map.blocks) {
            double under = b[4] - WindowScene.BODY - height;
            if (under > -PlanReach.SAME && under < LOW_ROOF && Math.max(b[0] - x, x - b[1]) < ROOF_BESIDE && Math.max(b[2] - z, z - b[3]) < ROOF_BESIDE) {
                return true;
            }
        }
        return false;
    }

    private static void sooner(Map<List<Integer>, Step> out, RouteChainMap.Node to, int ticks, int ladder, int apart) {
        List<Integer> key = apart <= 0 ? Arrays.asList(to.surface, ladder) : Arrays.asList(to.surface, ladder, (int) Math.floor(to.x / apart), (int) Math.floor(to.z / apart));
        Step known = out.get(key);
        if (known == null || known.ticks > ticks) {
            out.put(key, new Step(to, ticks, ladder));
        }
    }

    private final class Swap {
        final RouteOrderLabel from;
        final RouteOrderLabel to;
        final List<Step> way;
        final List<Object> key = new ArrayList<Object>();
        final List<Object> blocks = new ArrayList<Object>();
        final Map<List<Object>, List<RouteOrderLabel>> lists = new HashMap<List<Object>, List<RouteOrderLabel>>();
        RouteOrderLabel at;
        int flown;
        double slack;
        double gain;
        double rank;
        boolean first;
        int turn;
        AtomicInteger spent;

        private Swap(RouteOrderLabel from, RouteOrderLabel to, List<Step> way, double gain) {
            this.from = from;
            this.to = to;
            this.way = way;
            this.gain = gain;
            this.rank = gain;
            this.slack = RouteOrder.this.slack;
            this.at = from;
            key.add(from.tick);
            blocks.add(from.surface);
            way.forEach(step -> blocks.add(step.to.surface));
        }

        private double alike() {
            double out = broken.getOrDefault(blocks, 0);
            RouteChainMap.Node before = at.node;
            int again = again(at);
            for (Step step : way.subList(flown, way.size())) {
                out += broken.getOrDefault(Arrays.<Object>asList(before, again), 0);
                again = again(before, again, step);
                before = step.to;
            }
            return ALIKE * out;
        }

        private boolean low(int k) {
            Step step = way.get(k);
            return step.ladder < 0 && step.ticks <= DUCKED && step.to.surface == (k == 0 ? from.surface : way.get(k - 1).to.surface);
        }

        private double hoped() {
            return hoped(even > 0 ? Integer.MAX_VALUE : soonest.getOrDefault(to.tick, to.tick) + BEHIND);
        }

        private double hoped(int latest) {
            double out = Math.min(to.tick - slack * way.size(), latest) - at.tick + extra();
            RouteChainMap.Node before = at.node;
            int again = again(at);
            for (Step step : way.subList(flown, way.size())) {
                out -= cost(before, again, step);
                again = again(before, again, step);
                before = step.to;
            }
            return out;
        }
    }

    private static int again(RouteOrderLabel label) {
        int out = 0;
        boolean entered = false;
        for (RouteOrderLabel at = label; at.before != null && at.surface >= 0 && at.before.surface == at.surface && (out < AGAIN || !entered); at = at.before) {
            out = Math.min(AGAIN, out + 1);
            entered |= at.tick - at.before.tick <= ENTERED;
        }
        return entered ? out + ENTERS_APART : out;
    }

    private static int again(RouteChainMap.Node from, int again, Step step) {
        return from != null && step.ladder < 0 && from.surface == step.to.surface ? Math.min(AGAIN, again % ENTERS_APART + 1) + (again >= ENTERS_APART || step.ticks <= ENTERED ? ENTERS_APART : 0) : 0;
    }

    private static long hop(RouteChainMap.Node from, int again, int ladder, RouteChainMap.Node to) {
        return (long) from.id << 42 | (long) to.id << 21 | (long) (ladder + 8 & 0x7FFF) << 6 | again & 0x3F;
    }

    private int taught(long hop) {
        return config.taught == null || deep ? 0 : config.taught.get(hop, 0);
    }

    private void teaches(long hop, int ticks) {
        learned.least(hop, ticks);
        if (config.taught != null && ticks < NEVER) {
            config.taught.least(hop, ticks);
        }
    }

    private double cost(RouteChainMap.Node from, int again, Step step) {
        if (from == null) {
            return step.ticks;
        }
        long hop = hop(from, again, step.ladder, step.to);
        boolean self = from.surface == step.to.surface && step.ladder < 0;
        return (self || again > ENTERS_APART ? step.ticks : Math.max(step.ticks, learned.get(hop, taught(hop)))) + FALSE * refuted.get(hop, 0);
    }

    int level(RouteOrderLabel end, int most, int longer) {
        int target = config.target;
        even = 1 + longer;
        config.target = Math.min(longest - 1, Math.max(target, end.tick + longer));
        try {
            refused.add(order(end) + 0);
            int count = swaps(end, most, 0.0);
            ends.removeIf(label -> label.tick < end.tick);
            return count;
        } finally {
            even = 0;
            config.target = target;
        }
    }

    private double extra() {
        return even == 0 ? 0.0 : even - EVEN;
    }

    Predicate<List<RouteOrderLabel>> closes;
    private static final double CLOSE_NOW = Double.parseDouble(System.getProperty("pkc.order.closeNow", "0"));

    int swaps(RouteOrderLabel end, int most, double least) {
        slack = least;
        List<RouteOrderLabel> known = placed(end);
        for (RouteOrderLabel label : known) {
            if (!deep && label.before != null && label.node != null && label.before.node != null && (label.leg == null || label.leg.climb == null)) {
                learned.least(hop(label.before.node, again(label.before), PlanMap.NONE, label.node), label.tick - label.before.tick);
            }
        }
        RouteOrderLabel start = known.get(0).before;
        if (start.surface >= 0) {
            start.node = start.node == null ? chain.on(start.surface, start.x[0], start.z[0]) : start.node;
            known.add(0, start);
        } else if (STARTS && from == chain.map.origin) {
            start.node = chain.start;
            known.add(0, start);
        }
        if (end != flew) {
            futile.clear();
            apart.clear();
        }
        reaches = end == flew ? reaches : new ConcurrentHashMap<List<Object>, RouteOrderLabel>();
        flew = end;
        soonest = new ConcurrentHashMap<Integer, Integer>();
        aside.clear();
        modest = false;
        hoppedBefore.clear();
        Map<List<Object>, RouteOrderLabel> flown = reaches;
        Map<List<Object>, Swap> all = new LinkedHashMap<List<Object>, Swap>();
        long listing = System.nanoTime();
        List<Map<List<Object>, Swap>> parts = known.stream().map(label -> new LinkedHashMap<List<Object>, Swap>()).collect(Collectors.toList());
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            run(crew, known.size() - 1, i -> listed(known, i, parts.get(i)));
        } finally {
            crew.shutdown();
        }
        parts.forEach(all::putAll);
        if (TELLS) {
            config.note.accept(String.format(Locale.ROOT, "LISTED %d ways in %.2f s", all.size(), (System.nanoTime() - listing) / 1.0e9));
        }
        PriorityQueue<Swap> queue = new PriorityQueue<Swap>(Comparator.comparingInt((Swap swap) -> swap.turn).thenComparingDouble(swap -> -swap.rank));
        Map<List<Integer>, AtomicInteger> spent = new HashMap<List<Integer>, AtomicInteger>();
        for (Swap swap : all.values()) {
            swap.spent = spent.computeIfAbsent(Arrays.asList(swap.from.tick, swap.to.tick), key -> new AtomicInteger());
        }
        queue.addAll(all.values());
        AtomicInteger asked = new AtomicInteger();
        Map<String, RouteOrderLabel> close = new HashMap<String, RouteOrderLabel>();
        Set<String> closed = new HashSet<String>();
        int count = 0;
        boolean goes = true;
        while (goes) {
            int begins = asked.get();
            Set<RouteOrderLabel> landings = flown(queue, flown, asked, all.size(), count == 0 ? most : begins + most, count == 0 ? BARREN * most : begins + most);
            count += landings.size();
            joined(end, landings, LOOSER);
            nearly.forEach((name, label) -> close.merge(name, label, (a, b) -> b.miss < a.miss ? b : a));
            if (TELLS) {
                config.note.accept("ROUND asked " + asked.get() + " of " + BARREN * most + ", " + queue.size() + " wait, " + landings.size() + " landed, " + ends.size() + " join");
            }
            queue.addAll(aside);
            aside.clear();
            if (MODEST > 0.0 && even == 0 && ends.isEmpty() && !modest) {
                modest = true;
                List<Swap> waits = new ArrayList<Swap>(queue);
                queue.clear();
                waits.forEach(swap -> swap.rank = likely(swap.gain));
                queue.addAll(waits);
            }
            goes = INSISTS && ends.isEmpty() && asked.get() < BARREN * most && !queue.isEmpty() && !config.stopped.getAsBoolean();
            if (ends.isEmpty()) {
                landings.forEach(label -> futile.merge(arrivals.getOrDefault(label, label.tick), label.tick, Math::max));
            }
            arrivals.clear();
            soonest.clear();
            List<RouteOrderLabel> fresh = closes == null || !goes ? Collections.<RouteOrderLabel>emptyList() : close.values().stream().filter(label -> label.tick < end.tick && label.miss < CLOSE_NOW * CLOSE_NOW && closed.add(order(label) + label.tick)).collect(Collectors.toList());
            if (!fresh.isEmpty()) {
                if (closes.test(fresh)) {
                    return count;
                }
                ends.clear();
                nearly.clear();
            }
        }
        nearly.putAll(close);
        return count;
    }

    private static int turn(AtomicInteger spent) {
        return TURNS ? Integer.SIZE - Integer.numberOfLeadingZeros(spent.get() / EACH_TURN) : 0;
    }

    private Set<RouteOrderLabel> flown(PriorityQueue<Swap> queue, Map<List<Object>, RouteOrderLabel> flown, AtomicInteger asked, int listed, int most, int barren) {
        int begins = asked.get();
        Set<RouteOrderLabel> landings = Collections.synchronizedSet(new LinkedHashSet<RouteOrderLabel>());
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            run(crew, config.threads, i -> {
                for (Swap swap = next(queue); swap != null; swap = next(queue)) {
                    int now = asked.get();
                    if (config.stopped.getAsBoolean() || !swap.first && now >= most && (swap.gain < LARGE || now >= begins + LARGER * (most - begins)) && (now >= barren || landings.size() >= (deep ? FEW : 1))) {
                        synchronized (queue) {
                            queue.add(swap);
                        }
                        break;
                    }
                    onwards(swap, flown, asked);
                    while (ROWS && swap.at != null && swap.flown < swap.way.size() && swap.low(swap.flown - 1) && swap.at.tick < swap.to.tick + even && !config.stopped.getAsBoolean()) {
                        onwards(swap, flown, asked);
                    }
                    if (swap.at == null) {
                        continue;
                    }
                    if (swap.flown < swap.way.size()) {
                        synchronized (queue) {
                            queue.add(swap);
                        }
                    } else if (swap.at.tick < swap.to.tick + even) {
                        swap.at = mended(swap, flown);
                        swap.lists.clear();
                        if (swap.at == null) {
                            broken.merge(swap.blocks, 1, Integer::sum);
                            continue;
                        }
                        arrivals.put(swap.at, swap.to.tick);
                        if (!FUTILE || swap.at.tick > futile.getOrDefault(swap.to.tick, 0)) {
                            soonest.merge(swap.to.tick, swap.at.tick, Math::min);
                        }
                        landings.add(swap.at);
                        List<Swap> hopped = hopped(swap);
                        synchronized (queue) {
                            queue.addAll(hopped);
                        }
                        landings.addAll(later(swap));
                        if (TELLS) {
                            StringBuilder way = new StringBuilder();
                            swap.way.forEach(step -> way.append(' ').append(step.ladder >= 0 ? "l" : "").append(chain.name(step.to)));
                            config.note.accept(String.format(Locale.ROOT, "SWAP after %d of %d, tick %d to %d%s, lands %d", asked.get(), listed, swap.from.tick, swap.to.tick, way, swap.at.tick));
                        }
                    }
                }
            });
        } finally {
            crew.shutdown();
        }
        return landings;
    }

    private List<Swap> hopped(Swap swap) {
        List<Swap> out = new ArrayList<Swap>();
        List<RouteOrderLabel> hops = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel at = swap.at; HOPPED && at != null && at != swap.from; at = at.before) {
            hops.add(0, at);
        }
        for (int k = 0; k < hops.size() && hops.size() == swap.way.size(); k++) {
            RouteOrderLabel hop = hops.get(k);
            RouteChainMap.Node on = hop.before.node;
            if (hop.run < DUCKED - 1 || on == null || on.surface < 0 || hop.before.bounce > 0.0 || hop.before.x == null) {
                continue;
            }
            RouteOrderLabel at = hop.before;
            if (!roofed(at.x[at.tick], at.z[at.tick], map.surfaces[on.surface].height)) {
                continue;
            }
            List<Step> way = new ArrayList<Step>(swap.way);
            way.add(k, new Step(on, DUCKED, PlanMap.NONE));
            List<Object> key = new ArrayList<Object>(Arrays.<Object>asList(swap.from.tick, swap.to.tick));
            way.forEach(other -> key.addAll(Arrays.<Object>asList(other.to.surface, other.ladder)));
            if (hoppedBefore.add(key)) {
                Swap more = new Swap(swap.from, swap.to, way, swap.gain);
                more.first = true;
                more.spent = swap.spent;
                more.rank = Double.MAX_VALUE;
                out.add(more);
            }
        }
        return out;
    }

    private static final boolean FAR_SWAPS = !"false".equals(System.getProperty("pkc.order.farSwaps"));

    private void listed(List<RouteOrderLabel> known, int i, Map<List<Object>, Swap> all) {
        RouteOrderLabel from = known.get(i);
        if (from.surface < 0 && from.before != null || from.bounce > 0.0 && !SPRINGS || from.node == null || config.stopped.getAsBoolean()) {
            return;
        }
        List<Integer> now = new ArrayList<Integer>();
        List<RouteOrderLabel> laters = new ArrayList<RouteOrderLabel>();
        for (int more = 1; more <= SPRINGS_LATER && from.bounce > 0.0 && from.before != null && from.before.surface >= 0 && from.before.bounce <= 0.0; more++) {
            RouteOrderLabel later = new RouteOrderLabel(from.before, from.surface, from.tick + more, from.run + more, from.leg, from.cells, from.bounce, false).like(from);
            later.node = from.node;
            later.left = from.left;
            later.sure = proved(later);
            if (later.sure) {
                laters.add(later);
            }
        }
        int apart = 0;
        for (int j = i + 1; j < Math.min(known.size(), i + 1 + (FAR_SWAPS ? LOW_OVER : SWAPS)) && apart < SWAPS; j++) {
            RouteOrderLabel to = known.get(j);
            apart += to.surface == to.before.surface && to.tick - to.leaves() <= DUCKED ? 0 : 1;
            now.add(to.surface);
            if (to.surface >= 0 && (to.bounce <= 0.0 || to.ends) && known.subList(i + 1, j).stream().noneMatch(other -> other.surface == to.surface)) {
                swaps(from, to, new ArrayList<Integer>(now), new ArrayList<Step>(), from.node, again(from), 0, Math.min(DEEP, j - i + 1), new ArrayList<Object>(), all);
                for (RouteOrderLabel later : laters) {
                    if (later.tick < to.tick) {
                        swaps(later, to, new ArrayList<Integer>(now), new ArrayList<Step>(), later.node, again(later), 0, Math.min(DEEP, j - i + 1), new ArrayList<Object>(), all);
                    }
                }
            }
        }
        if (JUMPS && from.surface >= 0) {
            jumps(known, i, all);
        }
    }

    private void jumps(List<RouteOrderLabel> known, int i, Map<List<Object>, Swap> all) {
        RouteOrderLabel from = known.get(i);
        List<Integer> now = new ArrayList<Integer>();
        int walked = 0;
        int over = 0;
        for (int j = i + 1; j < Math.min(known.size(), i + 1 + LOW_OVER) && over < JUMPS_OVER && known.get(j).surface >= 0; j++) {
            RouteOrderLabel to = known.get(j);
            over += to.tick - to.leaves() > DUCKED || LOW_OVER <= JUMPS_OVER ? 1 : 0;
            now.add(to.surface);
            walked += to.leg != null && to.leg.climb != null ? 0 : to.run;
            if (walked < (deep ? 0 : Math.min(WALKED, WALKED_LOW)) || to.node == null || to.bounce > 0.0 && !to.ends) {
                continue;
            }
            Set<Integer> tops = new HashSet<Integer>();
            for (int k = i; k < j; k++) {
                if (tops.add(known.get(k).surface) && (walked >= WALKED || ducks(known.get(k).node))) {
                    jumps(from, to, known.get(k), now, all);
                }
            }
        }
    }

    private int[] air(double from, double to) {
        return airs.computeIfAbsent(Arrays.asList(from, to), key -> {
            int least = from > to + PlanReach.SAME ? airborne(0.0, to - from) : DUCKED;
            int most = airborne(map.effects.jump, to - from);
            return most == 0 ? NO_AIR : new int[]{Math.max(DUCKED, least), most + AIR_SPARE};
        });
    }

    private static int flight(double far) {
        double speed = LEAVES_SPEED;
        double gone = 0.0;
        int t = 0;
        while (gone < far && t < LONGEST) {
            gone += speed;
            speed = PlanReach.DRAG * speed + PlanReach.AIR_PUSH;
            t++;
        }
        return t;
    }

    private static int airborne(double motion, double drop) {
        double vy = motion;
        double y = 0.0;
        for (int t = 1; t < LONGEST; t++) {
            y += vy;
            if (vy <= 0.0 && y <= drop) {
                return t;
            }
            if (vy > 0.0 && y + vy <= y) {
                return 0;
            }
            vy = PlanReach.falling(vy);
            if (vy <= 0.0 && y < drop) {
                return 0;
            }
        }
        return 0;
    }

    private static double far(RouteOrderLabel from, RouteOrderLabel to) {
        return Far.of(to.x[to.tick] - from.x[from.tick], to.z[to.tick] - from.z[from.tick]);
    }

    private void jumps(RouteOrderLabel from, RouteOrderLabel to, RouteOrderLabel over, List<Integer> now, Map<List<Object>, Swap> all) {
        if (over.node == null || over.bounce > 0.0 || over.surface == to.surface && (!STRIPS || over != from)) {
            return;
        }
        List<Step> way = new ArrayList<Step>();
        int before = 0;
        if (over.surface != from.surface) {
            int least = Math.max(LAST_JUMP, (int) Math.ceil((far(from, over) - JUMPS_SPARE) / JUMPS_SPEED));
            Step first = steps(from.node).stream().filter(step -> step.ladder < 0 && step.to.surface == over.surface).min(Comparator.comparingInt(step -> step.ticks)).orElse(new Step(over.node, least, PlanMap.NONE));
            way.add(first);
            before = first.ticks;
        }
        RouteChainMap.Node node = way.isEmpty() ? from.node : way.get(0).to;
        Step along = again(node);
        jumps(from, to, way, before, along, DUCKS && along.ticks <= DUCKED ? DUCKS_MOST : JUMPS_MOST, now, all);
        RouteChainMap.Node low = LOW_NEAR > 0.0 && DUCKS && along.ticks > DUCKED ? low(node, to.node) : null;
        if (low != null) {
            jumps(from, to, way, before, again(low), DUCKS_MOST, now, all);
        }
        if (ENTERS && along.ticks <= DUCKED) {
            way.add(new Step(node, ENTERED, ENTER));
            jumps(from, to, way, before + ENTERED, along, DUCKS ? DUCKS_MOST : JUMPS_MOST, now, all);
        }
    }

    private RouteChainMap.Node low(RouteChainMap.Node at, RouteChainMap.Node to) {
        double whole = Far.of(to.x - at.x, to.z - at.z);
        return tiles.get(at.surface).stream().filter(node -> Far.of(node.x - at.x, node.z - at.z) <= LOW_NEAR && Far.of(to.x - node.x, to.z - node.z) <= whole && ducks(node)).min(Comparator.comparingDouble(node -> Far.of(node.x - at.x, node.z - at.z))).orElse(null);
    }

    private void jumps(RouteOrderLabel from, RouteOrderLabel to, List<Step> first, int ticks, Step along, int most, List<Integer> now, Map<List<Object>, Swap> all) {
        List<Step> way = new ArrayList<Step>(first);
        int before = ticks;
        double far = far(from, to);
        boolean strip = from.surface == to.surface;
        int least = strip ? along.ticks : LAST_JUMP;
        for (int count = 1; count <= most; count++) {
            way.add(along);
            before += along.ticks;
            double spare = to.tick - from.tick - before + extra();
            if (spare <= onwards(along.to, to.surface)) {
                break;
            }
            boolean low = LOW_SPEED > 0.0 && along.ticks <= DUCKED;
            int lasts = Math.max(low ? DUCKED : least, (int) Math.ceil((far - JUMPS_SPARE) / (low ? LOW_SPEED : JUMPS_SPEED)) - before);
            int[] air = AIRS ? air(map.surfaces[along.to.surface].height, map.surfaces[to.surface].height) : ANY_AIR;
            lasts = low && AIRS ? Math.max(DUCKED, flight(far - JUMPS_SPARE - LOW_SPEED * before)) : lasts;
            if (lasts <= air[1]) {
                jumped(from, to, way, new Step(to.node, Math.max(low ? air[0] : air[1] - JUMPS_LESS, lasts), PlanMap.NONE), before, now, all);
            }
            for (Step over : strip || along.ticks > DUCKED || count > DUCKS_BESIDE ? Collections.<Step>emptyList() : beside(along.to)) {
                if (over.to.surface == to.surface || spare <= over.ticks + onwards(over.to, to.surface)) {
                    continue;
                }
                List<Step> beside = new ArrayList<Step>(way);
                beside.add(over);
                int then = before + over.ticks;
                Step more = again(over.to);
                for (int on = 0; on <= (deep && more.ticks <= DUCKED ? DUCKS_ON : 0); on++) {
                    if (on > 0) {
                        beside.add(more);
                        then += more.ticks;
                    }
                    for (Step last : towards(over.to, to.surface)) {
                        jumped(from, to, beside, last, then, now, all);
                    }
                }
            }
        }
    }

    private List<Step> towards(RouteChainMap.Node at, int surface) {
        return towards.computeIfAbsent(at, node -> new ConcurrentHashMap<Integer, List<Step>>()).computeIfAbsent(surface, key -> {
            Map<List<Integer>, Step> out = new LinkedHashMap<List<Integer>, Step>();
            for (Step step : steps(at)) {
                if (step.to.surface == surface) {
                    sooner(out, step.to, step.ticks, step.ladder, 0);
                }
            }
            return new ArrayList<Step>(out.values());
        });
    }

    private List<Step> beside(RouteChainMap.Node at) {
        return besides.computeIfAbsent(at, this::besides);
    }

    private List<Step> besides(RouteChainMap.Node at) {
        Map<List<Integer>, Step> out = new LinkedHashMap<List<Integer>, Step>();
        for (Step step : steps(at)) {
            boolean along = step.to.surface == at.surface;
            for (Step on : along && step.ladder < 0 ? steps(step.to) : Collections.singletonList(step)) {
                if (on.to.surface != at.surface) {
                    sooner(out, on.to, on.ticks, on.ladder, 0);
                }
            }
        }
        return new ArrayList<Step>(out.values());
    }

    private void jumped(RouteOrderLabel from, RouteOrderLabel to, List<Step> way, Step last, int before, List<Integer> now, Map<List<Object>, Swap> all) {
        double gain = to.tick - from.tick - before - last.ticks + extra();
        if (gain <= 0.0) {
            return;
        }
        List<Step> whole = new ArrayList<Step>(way);
        whole.add(last);
        List<Object> key = new ArrayList<Object>(Arrays.<Object>asList(from.tick, to.ends));
        List<Integer> blocks = new ArrayList<Integer>();
        for (Step step : whole) {
            blocks.add(step.to.surface);
            key.add(step.to.surface);
            key.add(LOW_NEAR > 0.0 && step.ladder < 0 && step.ticks == DUCKED ? LOW : step.ladder);
        }
        Swap other = all.get(key);
        if (!blocks.equals(now) && (other == null || other.gain < gain)) {
            Swap swap = new Swap(from, to, whole, gain);
            swap.slack = 0.0;
            all.put(key, swap);
        }
    }

    private double onwards(RouteChainMap.Node from, int surface) {
        if (LISTED_SPEED <= 0.0) {
            return 0.0;
        }
        double[] all = onwards.get(surface);
        if (all == null) {
            all = onwards.computeIfAbsent(surface, key -> {
                double[] out = new double[chain.nodes.size()];
                for (RouteChainMap.Node node : chain.nodes) {
                    double least = Double.POSITIVE_INFINITY;
                    for (double[] top : map.surfaces[key].rects) {
                        least = Math.min(least, WindowScene.distance(top, node.x, node.z));
                    }
                    out[node.id] = Math.max(0.0, least - LISTED_SPARE) / LISTED_SPEED;
                }
                return out;
            });
        }
        return all[from.id];
    }

    private static boolean passes(List<Step> way, RouteChainMap.Node node) {
        for (int i = 0; i < way.size(); i++) {
            if (way.get(i).to == node) {
                return true;
            }
        }
        return false;
    }

    private static boolean stands(List<Step> way, List<Integer> now) {
        boolean out = way.size() == now.size();
        for (int i = 0; out && i < now.size(); i++) {
            out = way.get(i).to.surface == now.get(i);
        }
        return out;
    }

    private void swaps(RouteOrderLabel from, RouteOrderLabel to, List<Integer> now, List<Step> way, RouteChainMap.Node at, int again, double ticks, int left, List<Object> key, Map<List<Object>, Swap> all) {
        double spare = to.tick - from.tick - ticks - slack * (way.size() + 1) + extra();
        for (Step step : steps(at)) {
            if (spare <= step.ticks + (step.to.surface == to.surface ? 0.0 : onwards(step.to, to.surface))) {
                continue;
            }
            double then = ticks + (step.ladder >= 0 ? step.ticks + FALSE * refuted.get(hop(at, again, step.ladder, step.to), 0) : cost(at, again, step));
            double gain = spare + ticks - then;
            if (gain <= 0.0 || step.to.surface != to.surface && (left <= 1 || gain <= onwards(step.to, to.surface)) || step.to != at && passes(way, step.to)) {
                continue;
            }
            way.add(step);
            if (step.to.surface == to.surface) {
                if (!stands(way, now)) {
                    key.clear();
                    key.add(from.tick);
                    key.add(to.ends);
                    for (int i = 0; i < way.size(); i++) {
                        key.add(way.get(i).to.surface);
                        key.add(way.get(i).ladder);
                    }
                    Swap other = all.get(key);
                    if (other == null || other.gain < gain) {
                        all.put(new ArrayList<Object>(key), new Swap(from, to, new ArrayList<Step>(way), gain));
                    }
                }
            } else if (left > 1) {
                swaps(from, to, now, way, step.to, again(at, again, step), then, left - 1, key, all);
            }
            way.remove(way.size() - 1);
        }
    }

    private static final boolean ASIDE = !"false".equals(System.getProperty("pkc.order.aside"));
    private final List<Swap> aside = new ArrayList<Swap>();

    private static final double MODEST = Double.parseDouble(System.getProperty("pkc.order.modest", "3"));
    private boolean modest;

    private double likely(double gain) {
        return modest && gain > MODEST ? 2.0 * MODEST - gain : gain;
    }

    private Swap next(PriorityQueue<Swap> queue) {
        synchronized (queue) {
            while (!queue.isEmpty()) {
                Swap swap = queue.poll();
                if (swap.first) {
                    return swap;
                }
                double now = swap.hoped();
                double rank = likely(now) - swap.alike();
                int turn = turn(swap.spent);
                if (now > 0.0 && (rank >= swap.rank && turn == swap.turn || queue.isEmpty())) {
                    return swap;
                }
                swap.turn = turn;
                swap.gain = now;
                swap.rank = rank;
                if (now > 0.0) {
                    queue.add(swap);
                } else if (ASIDE && even == 0 && swap.hoped(Integer.MAX_VALUE) > 0.0) {
                    aside.add(swap);
                }
            }
            return null;
        }
    }

    private static final int MISSED_EACH = Integer.getInteger("pkc.order.missedEach", 6);
    private final AtomicInteger missed = new AtomicInteger();

    private void onwards(Swap swap, Map<List<Object>, RouteOrderLabel> flown, AtomicInteger asked) {
        Step step = swap.way.get(swap.flown++);
        swap.key.add(step.to.surface);
        swap.key.add(step.ladder < 0 && step.ticks == DUCKED && swap.at.surface == step.to.surface ? LOW : step.ladder);
        boolean ends = swap.to.ends && swap.flown == swap.way.size();
        swap.key.add(ends);
        RouteOrderLabel best = flown.get(swap.key);
        if (best == null) {
            if (!ROWS || !swap.low(swap.flown - 1)) {
                asked.incrementAndGet();
                swap.spent.incrementAndGet();
            }
            best = soonest(null, swap.at, step, ends);
            if (ROWS && best == null && swap.flown > 1 && swap.low(swap.flown - 2) && missed.incrementAndGet() % MISSED_EACH != 0) {
                asked.decrementAndGet();
                swap.spent.decrementAndGet();
            }
            if (TELLS) {
                config.note.accept(String.format(Locale.ROOT, "FLIES %d %s to %s%s hoped %d takes %d%s", swap.at.tick, swap.at.node == null ? "?" : chain.name(swap.at.node), step.ladder >= 0 ? "l" + step.ladder + " " : "", chain.name(step.to), step.ticks, best == null ? -1 : best.tick - swap.at.tick, ends ? " end" : ""));
            }
            if (swap.at.node != null && (!springs(swap.at.node) || swap.at.bounce > 0.0)) {
                teaches(hop(swap.at.node, again(swap.at), step.ladder, step.to), best == null ? NEVER : best.tick - swap.at.tick);
            }
            flown.put(new ArrayList<Object>(swap.key), best == null ? NOWHERE : best);
        }
        swap.at = best == NOWHERE ? null : best;
    }

    private RouteOrderLabel soonest(Swap swap, RouteOrderLabel at, Step step, boolean ends) {
        RouteOrderLabel best = null;
        boolean self = at.surface == step.to.surface && step.ladder < 0;
        for (int run : at.surface < 0 || at.bounce > 0.0 ? STANDS : RUN_UPS) {
            if (best != null && (step.ladder < 0 && !self || run + step.ticks > best.tick - at.tick)) {
                break;
            }
            RouteOrderLabel to = flies(swap, at, step, run, ends);
            best = best == null || to != null && to.tick < best.tick ? to : best;
        }
        return best;
    }

    private RouteOrderLabel flies(Swap swap, RouteOrderLabel at, Step step, int run, boolean ends) {
        RouteOrderLabel best = null;
        boolean self = at.surface == step.to.surface && step.ladder < 0;
        for (RouteOrderLabel to : flown(swap, at, step, run, self ? JUMPED + EXTRA : step.ladder >= 0 ? step.ticks + CLIMBS_ON : arcs(at, step) + EXTRA, ends)) {
            if (step.ladder == ENTER ? to.tick - to.leaves() == ENTERED : !self || step.to != at.node && !(ROWS && step.ticks <= DUCKED) || to.tick - to.leaves() >= step.ticks) {
                best = best == null || to.tick < best.tick ? to : best;
            }
        }
        if (best != null) {
            RouteChainMap.Node on = ROWS && self && step.ticks <= DUCKED && best.x != null ? chain.on(best.surface, best.x[best.tick], best.z[best.tick]) : null;
            best.node = on == null ? step.to : on;
            best.left = best.node.left;
        }
        return best;
    }

    void anew() {
        if (!BENDS_LAST) {
            stiff.clear();
        }
        refused.clear();
    }

    void meets(RouteOrderLabel end, List<List<RouteOrderLabel>> chains) {
        joined(end, RouteOrderWindows.landings(chains, end.chain()), SPARE);
    }

    private static final double HASTE = Double.parseDouble(System.getProperty("pkc.order.haste", "1.0"));
    private long hastens = Long.MAX_VALUE;

    private boolean enough(int least, int now) {
        return least < now && System.nanoTime() > hastens;
    }

    void loops(RouteOrderLabel end) {
        hastens = HASTE > 0.0 ? System.nanoTime() + (long) (HASTE * 1.0e9) : Long.MAX_VALUE;
        joined(end, null, LOOSER);
        boolean goes = !enough(ends.stream().mapToInt(label -> label.tick).min().orElse(end.tick), end.tick);
        hastens = Long.MAX_VALUE;
        if (FILLS > 0 && goes && !config.stopped.getAsBoolean()) {
            filled(end, true);
            if (ends.isEmpty()) {
                List<RouteOrderLabel> close = nearly.values().stream().filter(label -> label.x != null && label.miss < FILLS_MISS && longest(label) > longest(end) && !config.stopped.getAsBoolean()).sorted(Comparator.comparingDouble(label -> label.miss)).limit(FILLS_NEAR).collect(Collectors.toList());
                close.forEach(label -> filled(label, false));
            }
        }
        combined(end);
    }

    private static final int FILLS_NEAR = Integer.getInteger("pkc.order.fillsNear", 3);
    private static final double FILLS_MISS = 0.1 * 0.1;

    private static int longest(RouteOrderLabel end) {
        return end.chain().stream().mapToInt(to -> to.run).max().orElse(0);
    }

    private void filled(RouteOrderLabel end, boolean own) {
        long t0 = System.nanoTime();
        List<RouteOrderLabel> known = placed(end);
        List<RouteOrderLabel> all = Collections.synchronizedList(new ArrayList<RouteOrderLabel>());
        Map<RouteOrderLabel, double[][]> follows = new ConcurrentHashMap<RouteOrderLabel, double[][]>();
        Map<RouteOrderLabel, Change> fills = new ConcurrentHashMap<RouteOrderLabel, Change>();
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            run(crew, known.size() - 1, i -> filled(known, i, all, follows, fills));
            List<RouteOrderLabel> asked = new ArrayList<RouteOrderLabel>(all);
            run(crew, asked.size(), i -> {
                RouteOrderFlight used = flights.poll();
                RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
                RouteOrderLabel made = asked.get(i);
                flight.follows = follows.get(made);
                asked.set(i, config.stopped.getAsBoolean() ? null : flight.whole(made, goalRects()));
                flight.follows = null;
                if (own && asked.get(i) != null && asked.get(i).miss <= SOLVED) {
                    changes.add(fills.get(made));
                }
                if (TELLS && asked.get(i) != null) {
                    config.note.accept("FILLED " + asked.get(i).tick + ticks(asked.get(i)) + " miss " + Math.sqrt(asked.get(i).miss) + flight.prices());
                }
                flights.add(flight);
            });
            asked.stream().filter(label -> label != null && label.miss <= SOLVED).forEach(ends::add);
            bent(crew, asked);
            if (config.note != null && !asked.isEmpty()) {
                config.note.accept(String.format(Locale.ROOT, "FILLS of %d in %.2f s:%s", end.tick, (System.nanoTime() - t0) / 1.0e9, asked.stream().filter(label -> label != null).map(label -> String.format(Locale.ROOT, "%n   %d %.4f%s%s", label.tick, Math.sqrt(label.miss), ticks(label), label.why)).collect(Collectors.joining(","))));
            }
        } finally {
            crew.shutdown();
        }
    }

    private void bent(ForkJoinPool crew, List<RouteOrderLabel> asked) {
        int least = ends.stream().mapToInt(label -> label.tick).min().orElse(Integer.MAX_VALUE);
        List<RouteOrderLabel> close = asked.stream().filter(label -> label != null && label.x != null && label.miss > SOLVED && label.miss < FILLS_BENT && label.tick < least).sorted(Comparator.comparingDouble(label -> label.miss)).limit(FILLS_BENDS).collect(Collectors.toList());
        AtomicInteger found = new AtomicInteger(least);
        run(crew, close.size(), i -> {
            RouteOrderLabel made = close.get(i);
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
            RouteOrderLabel now = flight.cornered(made, goalRects(), true, () -> config.stopped.getAsBoolean() || found.get() <= made.tick);
            flights.add(flight);
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "FILL BENT %d %.4f to %.4f", made.tick, Math.sqrt(made.miss), Math.sqrt(now.miss)));
            }
            if (now.miss <= SOLVED) {
                found.accumulateAndGet(now.tick, Math::min);
                synchronized (close) {
                    ends.add(now);
                }
            }
        });
    }

    private static double[][] squeezed(RouteOrderLabel end, int from, int run, int less) {
        double[][] out = new double[end.tick - less + 1][];
        for (int t = 0; t < out.length; t++) {
            double at = t <= from ? t : t >= from + run - less ? t + less : from + (t - from) * (double) run / (run - less);
            int k = Math.min(end.tick - 1, (int) at);
            double part = at - k;
            out[t] = new double[]{end.x[k] + part * (end.x[k + 1] - end.x[k]), end.z[k] + part * (end.z[k + 1] - end.z[k])};
        }
        return out;
    }

    private void filled(List<RouteOrderLabel> known, int i, List<RouteOrderLabel> all, Map<RouteOrderLabel, double[][]> follows, Map<RouteOrderLabel, Change> fills) {
        RouteOrderLabel from = known.get(i);
        int free = known.get(i + 1).run;
        if (from.surface < 0 || from.node == null || from.bounce > 0.0 || free < DUCKED) {
            return;
        }
        if (roofed(from.x[from.tick], from.z[from.tick], map.surfaces[from.surface].height)) {
            filled(known, i, 0, DUCKED, all, follows, fills);
        }
        if (!FLATS) {
            return;
        }
        double[] xs = known.get(known.size() - 1).x;
        double[] zs = known.get(known.size() - 1).z;
        double height = map.surfaces[from.surface].height;
        int starts = 0;
        for (int run = 0; run + FLAT < free && starts < FLAT_STARTS && xs != null; run++) {
            if (enters(xs, zs, from.tick + run, from.tick + free, height)) {
                filled(known, i, run, FLAT, all, follows, fills);
                starts++;
            }
        }
    }

    private void filled(List<RouteOrderLabel> known, int i, int run, int first, List<RouteOrderLabel> all, Map<RouteOrderLabel, double[][]> follows, Map<RouteOrderLabel, Change> fills) {
        RouteOrderLabel from = known.get(i);
        int free = known.get(i + 1).run;
        RouteOrderLabel at = from;
        List<RouteOrderLabel> hops = new ArrayList<RouteOrderLabel>();
        while (at != null && at.tick - from.tick + (hops.isEmpty() ? run + first : DUCKED) <= free && !config.stopped.getAsBoolean()) {
            at = flies(null, at, new Step(at.node, hops.isEmpty() ? first : DUCKED, PlanMap.NONE), hops.isEmpty() ? run : 0, false);
            if (at != null) {
                hops.add(at);
            }
        }
        for (int k = Math.max(0, hops.size() - FILLED_LESS); k < hops.size(); k++) {
            int rest = free - hops.get(k).tick + from.tick;
            for (int less = 1; less <= Math.min(FILLS, rest); less++) {
                RouteOrderLabel made = onto(hops.get(k), known, i + 1, rest - less).freed(i + 1, i + k + 3);
                follows.put(made, squeezed(known.get(known.size() - 1), from.tick, free, less));
                fills.put(made, new Change(i, new ArrayList<RouteOrderLabel>(hops.subList(0, k + 1)), i + 1, rest - less, less, false));
                all.add(made);
            }
        }
    }

    private static RouteOrderLabel onto(RouteOrderLabel from, List<RouteOrderLabel> known, int next, int run) {
        RouteOrderLabel at = from;
        for (int k = next; k < known.size(); k++) {
            RouteOrderLabel to = known.get(k);
            int runs = k == next ? run : to.run;
            RouteOrderLabel made = new RouteOrderLabel(at, to.surface, at.tick + runs + to.tick - to.leaves(), runs, to.leg, to.cells, to.bounce, to.ends).like(to);
            made.node = to.node;
            made.left = to.left;
            at = made;
        }
        return at;
    }

    static boolean springs(RouteChainMap.Node node) {
        return SPRINGS && node != null && node.bounce > 0.0;
    }

    private List<RouteOrderLabel> flown(Swap swap, RouteOrderLabel at, Step step, int run, int limit, boolean ends) {
        return swap == null ? flown(at, step, run, limit, ends) : swap.lists.computeIfAbsent(Arrays.<Object>asList(at, step, run, limit), key -> flown(at, step, run, limit, ends));
    }

    List<RouteOrderLabel> flown(RouteOrderLabel at, Step step, int run, int limit, boolean ends) {
        return flown(at, step, run, limit, ends, false);
    }

    List<RouteOrderLabel> flown(RouteOrderLabel at, Step step, int run, int limit, boolean ends, boolean plain) {
        Leaving leaving = new Leaving(at);
        leaving.plain = plain;
        leaving.all = true;
        leaving.aim = step.to.surface;
        boolean held = at.surface < 0 && map.held != null;
        leaving.over = held ? map.held.ladder : Math.max(PlanMap.NONE, step.ladder);
        leaving.within = limit;
        leaving.run = run;
        leaving.fly(leaving.after(run));
        leaving.out.removeIf(to -> to.surface != step.to.surface || !held && to.leg.climb != null != step.ladder >= 0 || to.ends != ends || !ends && to.bounce > 0.0 && !springs(step.to));
        if (springs(step.to) && !ends && leaving.out.stream().anyMatch(to -> to.bounce > 0.0)) {
            leaving.out.removeIf(to -> to.bounce <= 0.0);
        }
        return leaving.out;
    }

    private void joined(RouteOrderLabel end, Set<RouteOrderLabel> landings, int spare) {
        int target = config.target;
        route = placed(end);
        config.target = end.tick - 1 + even;
        ends.clear();
        nearly.clear();
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            changes.clear();
            join(crew, landings != null ? landings : route.subList(0, route.size() - 1).stream().filter(label -> label.surface >= 0).collect(Collectors.toCollection(LinkedHashSet::new)), spare, true);
        } finally {
            crew.shutdown();
            route = null;
            config.target = target;
        }
        if (landings != null) {
            combined(end);
        }
    }

    private boolean carefully(RouteOrderLabel to, RouteChainMap.Node at) {
        List<double[]> tops = new ArrayList<double[]>(map.surfaces[to.surface].rects);
        if (tops.size() == 1 || to.surface == to.before.surface) {
            return proved(to, true);
        }
        tops.sort(Comparator.comparingDouble(top -> WindowScene.distance(top, at.x, at.z)));
        for (double[] top : tops.subList(0, Math.min(MOST_TOPS, tops.size()))) {
            to.top = top;
            if (proved(to, false) || proved(to, true)) {
                return true;
            }
        }
        to.top = null;
        return false;
    }

    private List<RouteOrderLabel> later(Swap swap) {
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        Step step = swap.way.get(swap.way.size() - 1);
        RouteOrderLabel at = swap.at.before;
        if (at.surface < 0 || at.bounce > 0.0 || at.surface == step.to.surface && step.ladder < 0) {
            return out;
        }
        for (int run = swap.at.run + 1; run <= swap.at.run + LATER_RUNS && !config.stopped.getAsBoolean(); run++) {
            RouteOrderLabel to = flies(null, at, step, run, swap.to.ends);
            if (to != null && to.tick > swap.at.tick && to.tick < swap.to.tick + even && proved(to)) {
                out.add(to);
            }
        }
        return out;
    }

    private RouteOrderLabel mended(Swap swap, Map<List<Object>, RouteOrderLabel> flown) {
        double[][] follows = follow(swap, swap.at.tick, swap.at.tick - swap.at.leaves());
        boolean row = follows != null && IntStream.range(0, swap.way.size()).anyMatch(swap::low);
        double[][] climb = CLIMB_FOLLOWS && swap.at.leg.climb != null ? climbs(swap, swap.at) : null;
        if (PROVED_MISS <= 0.0 || proved(swap.at, climb == null ? follows : climb, swap.from.tick, row)) {
            return swap.at;
        }
        List<RouteOrderLabel> hops = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel at = swap.at; at != null && at != swap.from; at = at.before) {
            hops.add(0, at);
        }
        if (hops.size() != swap.way.size()) {
            return null;
        }
        RouteOrderLabel at = swap.from;
        boolean changed = false;
        for (int k = 0; k < hops.size(); k++) {
            Step step = swap.way.get(k);
            boolean ends = swap.to.ends && k == hops.size() - 1;
            RouteOrderLabel to = changed ? soonest(swap, at, step, ends) : hops.get(k);
            List<Object> key = new ArrayList<Object>(swap.key.subList(0, 1 + 3 * (k + 1)));
            boolean proved = to != null && to.tick < swap.to.tick + even && (to.sure || proved(to, onto(swap, hops, k, to, follows), swap.from.tick, row));
            boolean late = to != null && to.tick >= swap.to.tick + even;
            for (int run : at.surface < 0 || at.bounce > 0.0 || proved || to == null || !MENDS ? new int[0] : RUN_UPS) {
                if (run <= to.run || proved) {
                    continue;
                }
                if (at.tick + run + step.ticks >= swap.to.tick + even || config.stopped.getAsBoolean()) {
                    late = true;
                    continue;
                }
                RouteOrderLabel later = flies(swap, at, step, run, ends);
                late |= later != null && later.tick >= swap.to.tick + even;
                if (later != null && later.tick < swap.to.tick + even && proved(later, onto(swap, hops, k, later, follows), swap.from.tick, row)) {
                    to = later;
                    proved = true;
                    changed = true;
                }
            }
            if (!proved && to != null && (step.ladder >= 0 ? CLIMB_SOLVES : LANDS_SOLVES) > 0 && !(at.surface == step.to.surface && step.ladder < 0)) {
                RouteOrderLabel climbed = step.ladder >= 0 ? climbed(swap, at, step, to, ends) : landed(swap, at, step, to, ends);
                if (climbed != null) {
                    to = climbed;
                    proved = true;
                    changed = true;
                }
            }
            if (!proved && INSISTENT && to != null && to.tick < swap.to.tick + even) {
                double miss = to.miss;
                proved = carefully(to, step.to);
                if (TELLS) {
                    config.note.accept(String.format(Locale.ROOT, "CAREFUL %d %s to %s at %d run %d miss %.4f was %.4f%s", at.tick, at.node == null ? "?" : chain.name(at.node), chain.name(step.to), to.tick, to.run, Math.sqrt(to.miss), Math.sqrt(miss), proved ? " PROVED" : ""));
                }
            }
            if (!proved) {
                if (!late) {
                    flown.put(key, NOWHERE);
                }
                if (at.node != null) {
                    broken.merge(Arrays.<Object>asList(at.node, again(at)), 1, Integer::sum);
                    refuted.more(hop(at.node, again(at), step.ladder, step.to));
                }
                if (TELLS) {
                    config.note.accept(String.format(Locale.ROOT, "FALSE %d %s to %s%s%s", at.tick, at.node == null ? "?" : chain.name(at.node), step.ladder >= 0 ? "l" + step.ladder + " " : "", chain.name(step.to), to == null ? " nowhere" : String.format(Locale.ROOT, " at %d run %d miss %.4f from run %d", to.tick, to.run, Math.sqrt(to.miss), at.run)));
                }
                return null;
            }
            to.sure = true;
            flown.put(key, to);
            at = to;
        }
        return at;
    }

    private static final int CLIMB_SOLVES = Integer.getInteger("pkc.order.climbSolves", 24);
    private static final int CLIMBS_WORSE = 2;
    private static final int CLIMB_TURNS = Integer.getInteger("pkc.order.climbTurns", 0);
    private static final double TURNED_FROM = 1.0;

    private static final int LANDS_SOLVES = Integer.getInteger("pkc.order.landsSolves", 6);

    private RouteOrderLabel landed(Swap swap, RouteOrderLabel at, Step step, RouteOrderLabel soonest, boolean ends) {
        List<RouteOrderLabel> all = new ArrayList<RouteOrderLabel>();
        Set<List<Object>> known = new HashSet<List<Object>>();
        for (int run : at.surface < 0 || at.bounce > 0.0 ? STANDS : LANDS_RUNS) {
            RouteOrderLabel first = null;
            for (RouteOrderLabel to : flown(swap, at, step, run, arcs(at, step) + EXTRA, ends)) {
                first = first == null || to.tick < first.tick ? to : first;
                if (to.tick < swap.to.tick + even && to.tick >= soonest.tick && known.add(Arrays.<Object>asList(to.tick, run, to.leg.floor, to.leg.exit))) {
                    all.add(to);
                }
            }
            all.remove(first);
        }
        all.sort(Comparator.comparingInt(to -> to.tick));
        for (RouteOrderLabel to : all.subList(0, Math.min(LANDS_SOLVES, all.size()))) {
            to.node = step.to;
            to.left = step.to.left;
            if (config.stopped.getAsBoolean()) {
                return null;
            }
            if (proved(to)) {
                if (TELLS) {
                    config.note.accept(String.format(Locale.ROOT, "LATER %d %s to %s at %d run %d floor %d, first at %d", at.tick, at.node == null ? "?" : chain.name(at.node), chain.name(step.to), to.tick, to.run, to.leg.floor, soonest.tick));
                }
                return to;
            }
        }
        return null;
    }

    private static final int[] LANDS_RUNS = {0, 1, 2, 3};

    private RouteOrderLabel climbed(Swap swap, RouteOrderLabel at, Step step, RouteOrderLabel soonest, boolean ends) {
        RouteOrderLabel best = null;
        int solves = 0;
        List<RouteOrderLabel> missed = new ArrayList<RouteOrderLabel>();
        for (int run : at.surface < 0 || at.bounce > 0.0 ? STANDS : RUN_UPS) {
            Map<Integer, RouteOrderLabel> touches = new TreeMap<Integer, RouteOrderLabel>();
            for (RouteOrderLabel to : flown(swap, at, step, run, step.ticks + CLIMBS_ON, ends)) {
                if (to.tick < swap.to.tick + even && to.tick >= soonest.tick) {
                    touches.merge(to.leg.climb.touch, to, (known, other) -> other.tick < known.tick ? other : known);
                }
            }
            double least = Double.POSITIVE_INFINITY;
            int worse = 0;
            for (RouteOrderLabel to : touches.values()) {
                if (worse >= CLIMBS_WORSE || solves >= CLIMB_SOLVES || config.stopped.getAsBoolean()) {
                    break;
                }
                if (best != null && to.tick >= best.tick) {
                    continue;
                }
                to.node = step.to;
                to.left = step.to.left;
                solves++;
                double[][] follows = onto(swap, null, 0, to, null);
                boolean proved = proved(to, follows, swap.from.tick, true);
                for (int k = 0; k < SHIFTS.length && !proved && follows != null && to.miss < SHIFT_MISS * SHIFT_MISS && solves < CLIMB_SOLVES; k++) {
                    double miss = to.miss;
                    solves++;
                    proved = proved(to, shifted(follows, to, SHIFTS[k]), swap.from.tick);
                    to.miss = Math.min(miss, to.miss);
                }
                if (proved) {
                    best = to;
                    if (TELLS) {
                        config.note.accept(String.format(Locale.ROOT, "CLIMBED %d %s l%d to %s at %d run %d touch %d, first at %d, %d solves", at.tick, at.node == null ? "?" : chain.name(at.node), step.ladder, chain.name(step.to), to.tick, to.run, to.leg.climb.touch, soonest.tick, solves));
                    }
                    break;
                }
                if (TELLS) {
                    config.note.accept(String.format(Locale.ROOT, "GRAB %d %s l%d run %d touch %d lands %d miss %.4f %s", at.tick, at.node == null ? "?" : chain.name(at.node), step.ladder, run, to.leg.climb.touch, to.tick, Math.sqrt(to.miss), follows == null ? "cold" : "follows"));
                }
                missed.add(to);
                worse = to.miss < least ? 0 : worse + 1;
                least = Math.min(least, to.miss);
            }
        }
        missed.sort(Comparator.comparingDouble(to -> to.miss));
        for (RouteOrderLabel to : best != null ? Collections.<RouteOrderLabel>emptyList() : missed.subList(0, Math.min(CLIMB_TURNS, missed.size()))) {
            if (config.stopped.getAsBoolean() || to.miss >= TURNED_FROM * TURNED_FROM) {
                break;
            }
            double miss = to.miss;
            double[][] follows = onto(swap, null, 0, to, null);
            boolean proved = turned(to, follows, swap.from.tick);
            if (TELLS) {
                config.note.accept(String.format(Locale.ROOT, "TURNED %d %s l%d run %d touch %d lands %d miss %.4f was %.4f%s", at.tick, at.node == null ? "?" : chain.name(at.node), step.ladder, to.run, to.leg.climb.touch, to.tick, Math.sqrt(to.miss), Math.sqrt(miss), proved ? " PROVED" : walls));
            }
            if (proved) {
                return to;
            }
        }
        return best;
    }

    private int recent(RouteOrderLabel to) {
        return recent(to, RECENT, deep ? 0 : RECENT_TICKS);
    }

    private static int recent(RouteOrderLabel to, int least, int ticks) {
        int hops = 1;
        for (RouteOrderLabel from = to.before; from.before != null && (hops < least || from.x == null || to.tick - from.tick < ticks); from = from.before) {
            hops++;
        }
        return hops;
    }

    private boolean proved(RouteOrderLabel to) {
        return proved(to, false);
    }

    private static final int FOLLOWS_BEFORE = 4;
    private static final boolean FOLLOWS = !"false".equals(System.getProperty("pkc.order.follows"));

    private double[][] onto(Swap swap, List<RouteOrderLabel> hops, int hop, RouteOrderLabel to, double[][] follows) {
        if (CLIMB_FOLLOWS && to.leg.climb != null) {
            double[][] climb = climbs(swap, to);
            return climb == null ? follows : climb;
        }
        int later = to.tick - hops.get(hop).tick;
        int flies = hop == hops.size() - 1 ? to.tick - to.leaves() : swap.at.tick - swap.at.leaves();
        return follows == null || later == 0 ? follows : follow(swap, swap.at.tick + later, flies);
    }

    private static final boolean CLIMB_FOLLOWS = !"false".equals(System.getProperty("pkc.order.climbFollows"));

    private static final boolean ROWS_REACH = !"false".equals(System.getProperty("pkc.order.rowsReach"));
    private static final int[] SHIFTS = {1, -1, 2};
    private static final double SHIFT_MISS = Double.parseDouble(System.getProperty("pkc.order.shiftMiss", "0.6"));

    private static double[][] shifted(double[][] follows, RouteOrderLabel to, int later) {
        double[][] out = follows.clone();
        int touches = to.leaves() + to.leg.climb.touch;
        for (int t = to.before.tick + 1; t < touches; t++) {
            out[t] = follows[Math.max(to.before.tick, Math.min(touches, t - later))];
        }
        return out;
    }

    private double[][] climbs(Swap swap, RouteOrderLabel to) {
        if (swap.from.x == null || swap.to.x == null) {
            return null;
        }
        RouteOrderLabel match = null;
        for (RouteOrderLabel at = swap.to; at != null && at.tick > swap.from.tick; at = at.before) {
            boolean alike = at.surface == to.surface && at.leg.climb != null;
            match = alike && (match == null || at.leg.climb.ladder == to.leg.climb.ladder && match.leg.climb.ladder != to.leg.climb.ladder) ? at : match;
        }
        if (match == null) {
            return null;
        }
        int[] known = {0, swap.from.tick, match.leaves(), match.leaves() + match.leg.climb.touch, match.tick};
        int[] ours = {0, swap.from.tick, to.leaves(), to.leaves() + to.leg.climb.touch, to.tick};
        double[][] out = new double[to.tick + 1][];
        int part = 1;
        for (int t = 0; t <= to.tick; t++) {
            while (part < ours.length - 1 && t > ours[part]) {
                part++;
            }
            double share = ours[part] <= ours[part - 1] ? 1.0 : Math.min(1.0, (double) (t - ours[part - 1]) / (ours[part] - ours[part - 1]));
            double at = known[part - 1] + share * (known[part] - known[part - 1]);
            int k = Math.min((int) at, match.tick - 1);
            out[t] = new double[]{swap.to.x[k] + (at - k) * (swap.to.x[k + 1] - swap.to.x[k]), swap.to.z[k] + (at - k) * (swap.to.z[k + 1] - swap.to.z[k])};
        }
        return out;
    }

    private double[][] follow(Swap swap, int lands, int flies) {
        if (!ROWS || swap.from.x == null || swap.to.x == null || lands <= swap.from.tick) {
            return null;
        }
        boolean row = IntStream.range(0, swap.way.size()).anyMatch(swap::low);
        if (!row && !FOLLOWS) {
            return null;
        }
        double[] x = swap.to.x;
        double[] z = swap.to.z;
        int from = swap.from.tick;
        RouteOrderLabel match = swap.to;
        for (RouteOrderLabel at = swap.to; at != null && at.tick > from; at = at.before) {
            boolean closer = Math.abs(at.tick - at.leaves() - flies) < Math.abs(match.tick - match.leaves() - flies);
            match = at.surface == swap.at.surface && closer ? at : match;
        }
        int last = Math.min(match.tick - match.leaves(), flies) + FOLLOWS_BEFORE;
        last = Math.min(last, Math.min(match.tick, lands) - from);
        double much = lands - last == from ? 0.0 : (double) (match.tick - last - from) / (lands - last - from);
        double[][] out = new double[lands + 1][];
        for (int t = 0; t <= (row ? lands : from); t++) {
            double at = t < from ? t : t > lands - last ? match.tick - lands + t : from + much * (t - from);
            int k = Math.min((int) at, match.tick - 1);
            out[t] = new double[]{x[k] + (at - k) * (x[k + 1] - x[k]), z[k] + (at - k) * (z[k + 1] - z[k])};
        }
        return out;
    }

    private String walls = "";

    private boolean turned(RouteOrderLabel to, double[][] follows, int after) {
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
        flight.hard = true;
        flight.presses = true;
        flight.pairs = true;
        flight.follows = follows;
        boolean solves = flight.proves(to, recent(to), to.ends ? goalRects() : null, PROVED_MISS);
        flight.follows = null;
        flight.hard = false;
        flight.pairs = false;
        walls = TELLS && !solves ? flight.prices() : "";
        if (solves && follows != null) {
            flight.sided(after);
        }
        flights.add(flight);
        return solves;
    }

    private boolean proved(RouteOrderLabel to, double[][] follows, int after, boolean row) {
        return row ? proved(to, follows, after) || proved(to) : proved(to) || proved(to, follows, after);
    }

    private boolean proved(RouteOrderLabel to, double[][] follows, int after) {
        if (follows == null || to.tick >= follows.length) {
            return false;
        }
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
        flight.hard = false;
        flight.follows = follows;
        boolean solves = flight.proves(to, recent(to), to.ends ? goalRects() : null, PROVED_MISS);
        flight.follows = null;
        if (TELLS && solves) {
            config.note.accept("FOLLOWED" + ticks(to));
        }
        if (solves) {
            flight.sided(after);
        }
        flights.add(flight);
        return solves;
    }

    private boolean proved(RouteOrderLabel to, boolean hard) {
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
        flight.hard = hard;
        boolean solves = flight.proves(to, recent(to), to.ends ? goalRects() : null, PROVED_MISS);
        if (!solves && deep && GROWN > 0.0) {
            solves = flight.grown(to, recent(to), to.ends ? goalRects() : null) <= GROWN * GROWN;
            flight.hard = false;
        }
        flights.add(flight);
        return solves;
    }

    private RouteOrderLabel freed(RouteOrderFlight flight, RouteOrderLabel end, RouteOrderLabel made, int joint) {
        RouteOrderLabel best = made;
        int hops = end.chain().size();
        boolean goes = true;
        for (int round = 0; round < FREES_ROUNDS && goes; round++) {
            RouteOrderLabel base = round == 0 ? end : best.settled();
            double was = best.miss;
            for (int from = Math.max(0, joint - FREES); from < Math.min(hops, joint + AFTER) && best.miss > SOLVED && !config.stopped.getAsBoolean(); from++) {
                for (int many = 1; many <= FREES_BESIDE; many++) {
                    RouteOrderLabel other = flight.whole(base.freed(from, from + many), goalRects());
                    best = other.miss < best.miss ? other : best;
                }
            }
            goes = best.miss > BENDS && best.miss < FREES_LESS * was;
            if (TELLS) {
                config.note.accept(String.format(Locale.ROOT, "FREED %d at hop %d of %d: %.4f to %.4f", best.tick, joint, hops, Math.sqrt(was), Math.sqrt(best.miss)));
            }
        }
        return best;
    }

    private boolean fits(RouteOrderFlight flight, RouteOrderLabel first) {
        if (first == null || first.ends) {
            return true;
        }
        flight.hard = false;
        int hops = recent(first, BEFORE + AFTER, deep ? 0 : FITS_TICKS);
        RouteOrderLabel from = first;
        for (int i = 0; from.before != null && (i < hops || from.x == null); i++) {
            from = from.before;
            hops = Math.max(hops, i + 1);
        }
        return flight.solve(first, hops, 0.0, 0.0, null, FAR) || first.miss <= FAR || deep && flight.grown(first, recent(first, BEFORE + AFTER, 0), null) <= FAR;
    }

    final Map<String, RouteOrderLabel> apart = new ConcurrentHashMap<String, RouteOrderLabel>();

    int spread(RouteOrderLabel was, Collection<RouteOrderLabel> near, int beyond) {
        List<RouteOrderLabel> known = placed(was);
        Map<String, RouteOrderLabel> orders = new HashMap<String, RouteOrderLabel>();
        for (RouteOrderLabel label : near) {
            if (label.tick < was.tick - 1 + beyond) {
                orders.merge(order(label), label, (a, b) -> b.tick < a.tick ? b : a);
            }
        }
        List<Spread> all = orders.values().stream().map(label -> new Spread(known, label.settled().chain())).map(one -> started.getOrDefault(one.whole(), one)).filter(one -> one.last > one.first && one.end().tick + spreads.getOrDefault(one.key(), 0) < was.tick + beyond).sorted(Comparator.comparingDouble(one -> hoped(one.end()))).collect(Collectors.toList());
        ends.clear();
        nearly.clear();
        fitted.clear();
        AtomicInteger least = new AtomicInteger(was.tick + beyond);
        AtomicInteger next = new AtomicInteger();
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            long until = System.nanoTime() + (long) ((deep ? SPREAD_DEEP : SPREAD_SECONDS) * 1.0e9);
            for (List<Spread> open = all; !open.isEmpty() && System.nanoTime() < until && !config.stopped.getAsBoolean(); ) {
                List<Spread> now = open;
                next.set(0);
                run(crew, now.size(), piece -> {
                    Spread one = now.get(next.getAndIncrement());
                    if (System.nanoTime() < until) {
                        one.goes(least, now.size() > config.threads ? Math.min(until, System.nanoTime() + SPREAD_TURN) : until);
                    }
                });
                open = now.stream().filter(one -> !one.over).collect(Collectors.toList());
            }
        } finally {
            crew.shutdown();
        }
        for (Spread one : all) {
            if (one.lands == null && one.idle >= SPREAD_IDLE) {
                spreads.put(one.key(), Integer.MAX_VALUE / 2);
            } else if (one.lands == null) {
                spreads.merge(one.key(), one.more, Math::max);
            }
            if (one.lands != null) {
                ends.add(one.lands);
                solved.accept(one.lands);
                started.remove(one.whole());
            } else if (one.idle < SPREAD_IDLE && one.beam != null) {
                started.put(one.whole(), one);
            }
        }
        started.values().removeIf(one -> one.end().tick + one.more >= was.tick + BEYOND);
        return all.size();
    }

    private final Map<List<Object>, Spread> started = new HashMap<List<Object>, Spread>();
    private final Map<List<Object>, Integer> spreads = new HashMap<List<Object>, Integer>();

    static final double FITTED = Double.parseDouble(System.getProperty("pkc.order.fitted", "0.25"));

    private final class Spread {
        private boolean over;
        private final List<RouteOrderLabel> known;
        private final List<RouteOrderLabel> hops;
        private final int first;
        private int last;
        private final int rest;
        private final Set<List<Integer>> plain = ConcurrentHashMap.newKeySet();
        private final int from;
        private int to;
        private final int ident;
        private int grown;
        private final int[] runs;
        private final List<List<RouteOrderLabel>> ways = new ArrayList<List<RouteOrderLabel>>();
        private RouteOrderLabel lands;
        private int idle;
        private int stuck;
        private int traded;
        private boolean wider;
        private double cornered = Double.POSITIVE_INFINITY;
        private int more;
        private List<int[]> beam;
        private double before = Double.POSITIVE_INFINITY;
        private int solves;
        private int wholes;
        private final Set<List<Integer>> asked = new HashSet<List<Integer>>();
        private final Map<int[], List<RouteOrderLabel.Turn>> bent = new HashMap<int[], List<RouteOrderLabel.Turn>>();
        private final Map<int[], Double> reached = new HashMap<int[], Double>();
        private final Map<int[], Integer> stale = new HashMap<int[], Integer>();

        private Spread(List<RouteOrderLabel> known, List<RouteOrderLabel> hops) {
            this.known = known;
            this.hops = hops;
            int same = 0;
            while (same < Math.min(known.size(), hops.size()) && known.get(same).surface == hops.get(same).surface && known.get(same).tick == hops.get(same).tick) {
                same++;
            }
            int rest = 0;
            while (rest < Math.min(known.size(), hops.size()) - same && known.get(known.size() - 1 - rest).surface == hops.get(hops.size() - 1 - rest).surface && known.get(known.size() - 1 - rest).leg == hops.get(hops.size() - 1 - rest).leg) {
                rest++;
            }
            this.rest = rest;
            int joint = hops.size() - rest;
            first = Math.max(0, same - SPREAD_BEFORE);
            last = Math.min(hops.size(), joint + SPREAD_AFTER);
            int begins = Math.max(0, first - 1);
            while (begins > 0 && known.get(begins - 1).x == null) {
                begins--;
            }
            from = Math.max(0, begins - (deep ? SPREAD_LEAD : 0));
            to = Math.min(hops.size() - 1, joint + AFTER);
            ident = to;
            runs = IntStream.concat(hops.stream().mapToInt(label -> label.run), IntStream.generate(() -> 0).limit(hops.size() + 1)).toArray();
            for (RouteOrderLabel hop : hops) {
                ways.add(new ArrayList<RouteOrderLabel>(Collections.singletonList(hop)));
            }
        }

        private int longer(RouteOrderLabel way, int hop) {
            return way.tick - way.leaves() - hops.get(hop).tick + hops.get(hop).leaves();
        }

        private boolean grows() {
            if (grown >= SPREAD_GROWN || to >= hops.size() - 1) {
                return false;
            }
            grown++;
            int was = last;
            to = Math.min(hops.size() - 1, to + SPREAD_GROWS);
            last = Math.min(hops.size(), last + SPREAD_GROWS);
            if (wider) {
                widened(was);
            }
            asked.clear();
            bent.clear();
            reached.clear();
            stale.clear();
            before = Double.POSITIVE_INFINITY;
            idle = 0;
            stuck = 0;
            return true;
        }

        private void widened(int begins) {
            for (int hop = begins; hop < last; hop++) {
                Map<List<Integer>, Integer> kept = new HashMap<List<Integer>, Integer>();
                for (RouteOrderLabel way : config.stopped.getAsBoolean() ? Collections.<RouteOrderLabel>emptyList() : others(hops.get(hop))) {
                    int longer = longer(way, hop);
                    if (longer >= -SPREAD_LATER && longer <= SPREAD_LONGER && way.leg != hops.get(hop).leg && kept.merge(longer < 0 && way.leg != null && way.leg.climb != null ? Arrays.asList(longer, way.leg.climb.touch, SPREAD_ENTERS ? way.leg.climb.enter : -1) : Collections.singletonList(longer), 1, Integer::sum) <= (longer == 0 ? SPREAD_ALIKE : longer < 0 ? 1 : SPREAD_WAYS)) {
                        ways.get(hop).add(way);
                    }
                }
            }
        }

        private List<int[]> both(int[] now) {
            int[] anew = now.clone();
            anew[2 * hops.size()] = 1;
            return Arrays.asList(now, anew);
        }

        private List<int[]> moves(int[] now) {
            List<int[]> out = new ArrayList<int[]>();
            for (int hop = first; hop < (RUNS_BEHIND ? to + 1 : last); hop++) {
                if (waits(hop)) {
                    int[] then = now.clone();
                    then[hop]++;
                    out.add(then);
                }
                if (hop >= last) {
                    continue;
                }
                int leg = hops.size() + hop;
                int longer = longer(ways.get(hop).get(now[leg]), hop);
                for (int way = 1; way < ways.get(hop).size(); way++) {
                    int other = longer(ways.get(hop).get(way), hop);
                    if (other == longer + 1 || stuck > 0 && other == longer && way != now[leg]) {
                        int[] then = now.clone();
                        then[leg] = way;
                        out.add(then);
                    }
                }
            }
            return out;
        }

        private List<int[]> begins(int[] now) {
            List<int[]> out = new ArrayList<int[]>(both(now));
            for (int hop = first; hop < last; hop++) {
                for (int way = 1; way < ways.get(hop).size() && waits(hop); way++) {
                    int longer = longer(ways.get(hop).get(way), hop);
                    if (longer < 0) {
                        int[] then = now.clone();
                        then[hop] -= longer;
                        then[hops.size() + hop] = way;
                        out.add(then);
                    }
                }
            }
            return out;
        }

        private List<int[]> trades(int[] now) {
            List<int[]> more = changes(now, 1, last);
            List<int[]> less = changes(now, -1, to + 1);
            List<int[]> out = new ArrayList<int[]>();
            for (int[] a : more) {
                for (int[] b : less) {
                    if (a[0] != b[0]) {
                        int[] then = now.clone();
                        then[a[0]] = a[1];
                        then[b[0]] = b[1];
                        out.add(then);
                    }
                }
            }
            return out;
        }

        private List<int[]> changes(int[] now, int by, int until) {
            List<int[]> out = new ArrayList<int[]>();
            for (int hop = first; hop < until; hop++) {
                if (waits(hop) && now[hop] + by >= 0) {
                    out.add(new int[]{hop, now[hop] + by});
                }
                int leg = hops.size() + hop;
                int longer = longer(ways.get(hop).get(now[leg]), hop);
                for (int way = 0; way < ways.get(hop).size(); way++) {
                    if (longer(ways.get(hop).get(way), hop) == longer + by) {
                        out.add(new int[]{leg, way});
                    }
                }
            }
            return out;
        }

        private double[] solved(List<int[]> all, List<List<RouteOrderLabel.Turn>> bends, double cut, BooleanSupplier stops) {
            double[] out = new double[all.size()];
            IntStream list = IntStream.range(0, out.length);
            (SPREAD_WIDE ? list.parallel() : list).forEach(i -> {
                if (stops.getAsBoolean()) {
                    out[i] = Double.NaN;
                    return;
                }
                RouteOrderFlight used = flights.poll();
                RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
                out[i] = least(flight, all.get(i), made(all.get(i), to, bends.get(i)), cut);
                flights.add(flight);
            });
            solves += out.length;
            return out;
        }

        private double[] solved(List<int[]> all, List<RouteOrderLabel.Turn> bends, double cut) {
            return solved(all, Collections.nCopies(all.size(), bends), cut, config.stopped);
        }

        private List<int[]> best(int[] now, double miss, int by, int until, int most) {
            List<int[]> all = changes(now, by, until);
            double[] single = solved(all.stream().map(change -> changed(now, change)).collect(Collectors.toList()), bent.get(now), Math.min(SPREAD_FAR, SPREAD_WORSE * miss));
            return IntStream.range(0, single.length).filter(k -> !Double.isNaN(single[k])).boxed().sorted(Comparator.comparingDouble(k -> single[k])).limit(most).map(all::get).collect(Collectors.toList());
        }

        private int[] changed(int[] now, int[] change) {
            int[] then = now.clone();
            then[change[0]] = change[1];
            return then;
        }

        private int[] settled(int[] start, Map<int[], Double> misses, long until) {
            int[] now = start;
            int[] least = start;
            int rounds = Math.sqrt(misses.get(start)) < SPREAD_CLOSE ? SPREAD_WANDERS : SPREAD_SETTLES;
            for (int round = 0; round < rounds && misses.get(least) > SPREAD_NEAR && System.nanoTime() < until; round++) {
                int[] best = null;
                double miss = misses.get(now);
                List<int[]> less = best(now, miss, -1, to + 1, SPREAD_LESS);
                List<int[]> pairs = new ArrayList<int[]>();
                for (int[] a : best(now, miss, 1, to + 1, SPREAD_MORE)) {
                    for (int[] b : less) {
                        int[] then = changed(changed(now, a), b);
                        if (a[0] != b[0] && asked.add(key(then))) {
                            pairs.add(then);
                        }
                    }
                }
                double[] found = solved(pairs, bent.get(now), Math.min(SPREAD_FAR, SPREAD_WORSE * miss));
                for (int k = 0; k < found.length; k++) {
                    int[] then = pairs.get(k);
                    if (Double.isNaN(found[k])) {
                        asked.remove(key(then));
                        continue;
                    }
                    misses.put(then, found[k]);
                    reached.put(then, found[k]);
                    stale.put(then, 0);
                    bent.put(then, bent.get(now));
                    best = best == null || found[k] < misses.get(best) ? then : best;
                }
                if (best == null) {
                    return least;
                }
                boolean gains = misses.get(best) < SPREAD_SETTLED * misses.get(now);
                least = misses.get(best) < misses.get(least) ? best : least;
                if (!gains && rounds == SPREAD_SETTLES) {
                    return least;
                }
                now = best;
            }
            return least;
        }

        private List<Object> key() {
            List<Object> out = new ArrayList<Object>();
            for (int k = from; k <= ident; k++) {
                RouteOrderLabel hop = hops.get(k);
                out.add(hop.surface);
                out.add(hop.run);
                out.add(hop.tick - hop.leaves());
                out.add(hop.leg.climb == null ? -1 : hop.leg.climb.ladder);
            }
            return out;
        }

        private List<Object> whole() {
            List<Object> out = key();
            out.add(end().tick);
            out.add(order(end()));
            return out;
        }

        private RouteOrderLabel end() {
            return hops.get(hops.size() - 1);
        }

        private RouteOrderLabel made(int[] now, int until, List<RouteOrderLabel.Turn> bends) {
            RouteOrderLabel at = from == 0 ? hops.get(0).before : known.get(from - 1);
            for (int k = from; k <= until; k++) {
                RouteOrderLabel next = ways.get(k).get(now[hops.size() + k]);
                RouteOrderLabel made = new RouteOrderLabel(at, next.surface, at.tick + now[k] + next.tick - next.leaves(), now[k], next.leg, next.cells, next.bounce, next.ends);
                made = next == hops.get(k) && (now[2 * hops.size()] == 0 || k < first || k > to) ? made.like(next) : made;
                made.turns = k == to && bends != null ? bends : made.turns;
                if (HINTS && next != hops.get(k) && !plain.contains(key(now))) {
                    made.turns = hints(k, made.turns);
                }
                made.node = hops.get(k).node;
                made.left = next.left;
                at = made;
            }
            return at;
        }

        private List<Integer> key(int[] now) {
            return IntStream.of(now).boxed().collect(Collectors.toList());
        }

        private List<RouteOrderLabel.Turn> hints(int hop, List<RouteOrderLabel.Turn> own) {
            if (!own.isEmpty()) {
                return own;
            }
            int behind = hops.size() - hop;
            RouteOrderLabel old = behind <= rest ? known.get(known.size() - behind) : hops.get(hop);
            List<RouteOrderLabel.Turn> turns = old.turns.isEmpty() ? hops.get(hop).turns : old.turns;
            return turns.stream().filter(turn -> turn.tick <= 0 && (turn.side < 2 * RouteOrderDual.SIDES || turn.side == RouteOrderFlight.PATH)).collect(Collectors.toList());
        }

        private double least(RouteOrderFlight flight, int[] now, RouteOrderLabel label, double cut) {
            double miss = flight.misses(label, to - from + 1, label.ends ? goalRects() : null, cut);
            boolean other = IntStream.range(hops.size(), 2 * hops.size()).anyMatch(k -> now[k] != 0);
            if (!HINTS || !other || miss <= SPREAD_NEAR) {
                return miss;
            }
            plain.add(key(now));
            RouteOrderLabel made = made(now, to, null);
            double without = flight.misses(made, to - from + 1, made.ends ? goalRects() : null, cut);
            if (without <= miss) {
                return without;
            }
            plain.remove(key(now));
            return miss;
        }

        private boolean waits(int hop) {
            RouteOrderLabel at = hops.get(hop).before;
            return at.surface >= 0 && at.bounce <= 0.0;
        }

        private void goes(AtomicInteger least, long until) {
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
            over = true;
            beam = beam == null ? new ArrayList<int[]>(Collections.singletonList(runs)) : beam;
            wholes = 0;
            boolean trades = false;
            long on = System.nanoTime() + (long) (SPREAD_ON * 1.0e9);
            long close = until + (long) (SPREAD_LONGER_TIME * 1.0e9);
            for (; lands == null && System.nanoTime() < (Math.sqrt(before) < SPREAD_CLOSE ? Math.max(on, close) : idle == 0 && before < SPREAD_ON_MISS ? on : until) && idle < SPREAD_IDLE && wholes < SPREAD_WHOLES; more += trades ? 0 : 1) {
                trades = more > 0 && traded < SPREAD_TRADES && end().tick + more == least.get();
                traded += trades ? 1 : 0;
                int tick = end().tick + more - (trades ? 1 : 0);
                Map<int[], Double> misses = new HashMap<int[], Double>();
                double cut = SPREAD_FAR;
                if ((more > 0 || SPREAD_LATER > 0) && !wider) {
                    wider = true;
                    widened(first);
                }
                List<int[]> asks = new ArrayList<int[]>();
                List<int[]> olds = new ArrayList<int[]>();
                for (int[] now : trades ? beam.subList(0, 1) : beam) {
                    for (int[] then : more == 0 ? begins(now) : trades ? trades(now) : moves(now)) {
                        if (asked.add(key(then))) {
                            asks.add(then);
                            olds.add(now);
                        }
                    }
                }
                double[] found = solved(asks, olds.stream().map(bent::get).collect(Collectors.toList()), cut, () -> config.stopped.getAsBoolean() || tick >= least.get());
                if (IntStream.range(0, found.length).anyMatch(k -> Double.isNaN(found[k]))) {
                    asks.forEach(then -> asked.remove(key(then)));
                    if (TELLS) {
                        config.note.accept(String.format(Locale.ROOT, "SPREAD %d given up at +%d of %d with %d solves %.4f", end().tick, more, least.get(), solves, Math.sqrt(before)));
                    }
                    flights.add(flight);
                    return;
                }
                for (int k = 0; k < found.length; k++) {
                    int[] now = olds.get(k);
                    int[] then = asks.get(k);
                    misses.put(then, found[k]);
                    reached.put(then, found[k]);
                    stale.put(then, found[k] > SPREAD_GAINS * reached.getOrDefault(now, Double.POSITIVE_INFINITY) ? stale.getOrDefault(now, 0) + 1 : 0);
                    bent.put(then, bent.get(now));
                }
                beam = new ArrayList<int[]>();
                Set<List<Integer>> legs = new HashSet<List<Integer>>();
                List<int[]> sorted = new ArrayList<int[]>(misses.keySet());
                sorted.sort(Comparator.comparingDouble(now -> misses.get(now) * (1.0 + SPREAD_STALE * stale.get(now))));
                for (int[] now : sorted) {
                    if (beam.size() < SPREAD_BEAM && legs.add(IntStream.of(now).skip(hops.size()).boxed().collect(Collectors.toList()))) {
                        beam.add(now);
                    }
                }
                if (beam.isEmpty()) {
                    break;
                }
                for (int[] now : beam.subList(0, Math.min(SPREAD_BENDS, beam.size()))) {
                    if ((stuck > 0 || more == 0) && misses.get(now) > SPREAD_NEAR && !config.stopped.getAsBoolean()) {
                        RouteOrderLabel label = made(now, to, bent.get(now));
                        double miss = flight.bends(label, to - from + 1, label.ends ? goalRects() : null, SPREAD_FAR);
                        solves += SPREAD_BENT;
                        if (miss < misses.get(now)) {
                            misses.put(now, miss);
                            reached.put(now, miss);
                            bent.put(now, label.turns);
                        }
                    }
                }
                for (int i = 0; more > 0 && !trades && i < Math.min(SPREAD_SETTLING, beam.size()); i++) {
                    if (!config.stopped.getAsBoolean() && Math.sqrt(misses.get(beam.get(i))) < SPREAD_SETTLE_MISS) {
                        int[] now = settled(beam.get(i), misses, Math.sqrt(misses.get(beam.get(i))) < SPREAD_CLOSE ? close : until);
                        if (now != beam.get(i) && TELLS) {
                            config.note.accept(String.format(Locale.ROOT, "SPREAD %d +%d settled %.4f to %.4f", end().tick, more, Math.sqrt(misses.get(beam.get(i))), Math.sqrt(misses.get(now))));
                        }
                        beam.set(i, now);
                    }
                }
                beam.sort(Comparator.comparingDouble(misses::get));
                for (int[] now : beam.subList(0, Math.min(deep ? SPREAD_CHECKS : 0, beam.size()))) {
                    if (lands == null && misses.get(now) > SPREAD_NEAR && !config.stopped.getAsBoolean()) {
                        RouteOrderLabel whole = flight.whole(made(now, hops.size() - 1, bent.get(now)), goalRects());
                        solves += SPREAD_BENT;
                        if (whole.miss < misses.get(now)) {
                            misses.put(now, whole.miss);
                            reached.put(now, whole.miss);
                        }
                        if (whole.miss <= SOLVED) {
                            lands = whole;
                            least.accumulateAndGet(whole.tick, Math::min);
                        }
                    }
                }
                beam.sort(Comparator.comparingDouble(misses::get));
                double miss = misses.get(beam.get(0));
                if (TELLS) {
                    config.note.accept(String.format(Locale.ROOT, "SPREAD %d +%d%s miss %.4f", end().tick, more, trades ? " trades" : "", Math.sqrt(miss)));
                }
                stuck = miss < SPREAD_GAINS * before ? 0 : stuck + 1;
                idle = beam.stream().anyMatch(now -> stale.get(now) == 0) ? 0 : idle + 1;
                before = Math.min(before, miss);
                double behind = Double.POSITIVE_INFINITY;
                for (int[] now : beam) {
                    if (lands == null && misses.get(now) <= SPREAD_NEAR) {
                        wholes++;
                        RouteOrderLabel whole = flight.whole(made(now, hops.size() - 1, bent.get(now)), goalRects());
                        behind = Math.min(behind, whole.miss);
                        if (whole.miss > SOLVED && whole.miss < FITTED * FITTED) {
                            fitted.merge(order(whole) + whole.tick, whole, (a, b) -> b.miss < a.miss ? b : a);
                        }
                        if (whole.miss <= SOLVED) {
                            lands = whole;
                            least.accumulateAndGet(whole.tick, Math::min);
                        }
                    }
                }
                if (lands == null && behind < Double.POSITIVE_INFINITY && grows() && TELLS) {
                    config.note.accept(String.format(Locale.ROOT, "SPREAD %d +%d fits until here, whole %.4f, goes on to %d", end().tick, more, Math.sqrt(behind), to));
                }
            }
            over = lands != null || beam.isEmpty() || idle >= SPREAD_IDLE || wholes >= SPREAD_WHOLES;
            boolean corners = (over || !deep) && before <= Math.min(SPREAD_CORNERED, cornered);
            cornered = corners ? SPREAD_AGAIN * before : cornered;
            long ends = System.nanoTime() + (long) (SPREAD_LAST * 1.0e9);
            for (int i = 0; lands == null && i < Math.min(SPREAD_BENDS, beam.size()) && corners && !config.stopped.getAsBoolean(); i++) {
                RouteOrderLabel whole = flight.whole(made(beam.get(i), hops.size() - 1, bent.get(beam.get(i))), goalRects());
                if (whole.tick < least.get()) {
                    whole = flight.cornered(whole, goalRects(), false, () -> config.stopped.getAsBoolean() || least.get() <= end().tick || System.nanoTime() > ends);
                    before = Math.min(before, whole.miss);
                    lands = whole.miss <= SOLVED ? whole : null;
                    if (lands != null) {
                        least.accumulateAndGet(whole.tick, Math::min);
                    }
                }
            }
            if (TELLS) {
                config.note.accept("SPREAD ways " + ways.stream().map(all -> String.valueOf(all.size())).collect(Collectors.joining(" ")));
            }
            if (TELLS && lands == null && !beam.isEmpty()) {
                RouteOrderLabel whole = flight.whole(made(beam.get(0), hops.size() - 1, bent.get(beam.get(0))), goalRects());
                config.note.accept(String.format(Locale.ROOT, "SPREAD window %d to %d, whole %.4f %s%s", from, to, Math.sqrt(whole.miss), ticks(whole), whole.why));
            }
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "SPREAD %d of %d with %d solves %d wholes %.4f %s %s", end().tick, least.get(), solves, wholes, Math.sqrt(before), lands == null ? "no" : "lands " + lands.tick, order(end())));
            }
            flights.add(flight);
        }
    }

    private static int after(int spare) {
        return spare < LOOSE ? spare + 1 : spare + spare / 3 + 1;
    }

    private static int after(int spare, int most) {
        int next = after(spare);
        for (int last = most - LAST + 1; last <= most; last++) {
            next = last > spare ? Math.min(next, last) : next;
        }
        return next;
    }

    private static final boolean JOIN_FOLLOWS = !"false".equals(System.getProperty("pkc.order.joinFollows"));

    private double[][] path(RouteOrderLabel label, RouteOrderLabel to, int more) {
        RouteOrderLabel end = route.get(route.size() - 1);
        if (!JOIN_FOLLOWS || label.x == null || end.x == null || label.x.length <= label.tick || end.x.length <= end.tick) {
            return null;
        }
        int leaves = label.tick + more;
        double[][] out = new double[leaves + end.tick - to.tick + 1][];
        for (int t = 0; t < out.length; t++) {
            int k = t - leaves + to.tick;
            double part = t <= Math.min(label.tick, leaves) ? 0.0 : t >= leaves ? 1.0 : (double) (t - label.tick) / more;
            double[] before = part < 1.0 ? new double[]{label.x[Math.min(t, label.tick)], label.z[Math.min(t, label.tick)]} : null;
            double[] after = part > 0.0 ? new double[]{end.x[Math.max(k, to.tick)], end.z[Math.max(k, to.tick)]} : null;
            out[t] = before == null ? after : after == null ? before : new double[]{before[0] + part * (after[0] - before[0]), before[1] + part * (after[1] - before[1])};
        }
        return out;
    }

    private boolean bends(RouteOrderLabel made) {
        return made != null && made.miss > SOLVED && made.miss < BENDS && !stiff.contains(Math.round(Math.sqrt(made.miss) * GRAINS));
    }

    private RouteOrderLabel bent(RouteOrderFlight flight, RouteOrderLabel made, AtomicInteger least) {
        RouteOrderLabel bent = flight.cornered(made, goalRects(), true, () -> config.stopped.getAsBoolean() || least.get() <= made.tick);
        if (config.note != null) {
            config.note.accept(String.format(Locale.ROOT, "BENT %d %.4f to %.4f", made.tick, Math.sqrt(made.miss), Math.sqrt(bent.miss)));
        }
        boolean whole = !config.stopped.getAsBoolean() && least.get() > made.tick;
        if (BENDS_LAST ? whole && bent.miss > SOLVED : bent.miss >= made.miss) {
            stiff.add(Math.round(Math.sqrt(made.miss) * GRAINS));
        }
        return bent;
    }

    private static final class Change {
        final int first;
        final List<RouteOrderLabel> middle;
        final int next;
        final int run;
        final int saves;
        final boolean straight;

        private Change(int first, List<RouteOrderLabel> middle, int next, int run, int saves, boolean straight) {
            this.first = first;
            this.middle = middle;
            this.next = next;
            this.run = run;
            this.saves = saves;
            this.straight = straight;
        }
    }

    private final List<Change> changes = Collections.synchronizedList(new ArrayList<Change>());

    private Change change(RouteOrderLabel label, int next, int run, int saves) {
        List<RouteOrderLabel> middle = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel at = label; at != null; at = at.before) {
            if (at.before == null) {
                return new Change(-1, middle, next, run, saves, true);
            }
            for (int k = 0; k < next - 1; k++) {
                if (route.get(k).tick == at.tick && route.get(k).surface == at.surface) {
                    return new Change(k, middle, next, run, saves, true);
                }
            }
            middle.add(0, at);
        }
        return null;
    }

    private static RouteOrderLabel hooked(RouteOrderLabel at, RouteOrderLabel to, int run, boolean free) {
        RouteOrderLabel made = new RouteOrderLabel(at, to.surface, at.tick + run + to.tick - to.leaves(), run, to.leg, to.cells, to.bounce, to.ends).like(to);
        made.turns = free ? Collections.<RouteOrderLabel.Turn>emptyList() : to.turns;
        made.node = to.node;
        made.left = to.left;
        return made;
    }

    private static double[] stood(RouteOrderLabel end, double at) {
        int k = Math.max(0, Math.min(end.tick - 1, (int) at));
        double part = at - k;
        return new double[]{end.x[k] + part * (end.x[k + 1] - end.x[k]), end.z[k] + part * (end.z[k + 1] - end.z[k])};
    }

    private RouteOrderLabel changed(RouteOrderFlight flight, List<RouteOrderLabel> known, List<Change> all) {
        List<Change> sorted = new ArrayList<Change>(all);
        sorted.sort(Comparator.comparingInt(change -> change.first));
        RouteOrderLabel end = known.get(known.size() - 1);
        List<double[]> path = new ArrayList<double[]>();
        RouteOrderLabel at = known.get(0).before;
        int hop = 0;
        int old = 0;
        for (Change change : sorted) {
            for (; hop <= change.first; hop++) {
                at = hooked(at, known.get(hop), known.get(hop).run, false);
            }
            for (RouteOrderLabel to : change.middle) {
                at = hooked(at, to, to.run, !change.straight);
            }
            hop = change.next + 1;
            at = hooked(at, known.get(change.next), change.run, !change.straight);
            int from = change.first < 0 ? 0 : known.get(change.first).tick;
            int to = known.get(change.next).leaves();
            for (; old <= from; old++) {
                path.add(stood(end, old));
            }
            int begins = path.size() - 1;
            int lasts = at.leaves() - begins;
            double[] a = stood(end, from);
            double[] b = stood(end, to);
            for (int t = 1; t <= lasts; t++) {
                double part = (double) t / lasts;
                path.add(change.straight ? new double[]{a[0] + part * (b[0] - a[0]), a[1] + part * (b[1] - a[1])} : stood(end, from + part * (to - from)));
            }
            old = to + 1;
        }
        for (; hop < known.size(); hop++) {
            at = hooked(at, known.get(hop), known.get(hop).run, false);
        }
        for (; old <= end.tick; old++) {
            path.add(stood(end, old));
        }
        flight.follows = JOIN_FOLLOWS ? path.toArray(new double[0][]) : null;
        RouteOrderLabel out = flight.whole(at, goalRects());
        flight.follows = null;
        return out;
    }

    private void combined(RouteOrderLabel end) {
        List<Change> all = new ArrayList<Change>(changes);
        changes.clear();
        if (!COMBINES || all.size() < 2 || config.stopped.getAsBoolean()) {
            return;
        }
        long t0 = System.nanoTime();
        List<RouteOrderLabel> known = placed(end);
        all.sort(Comparator.comparingInt(change -> -change.saves));
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
        List<Change> taken = new ArrayList<Change>();
        RouteOrderLabel best = null;
        int asked = 0;
        for (Change change : all) {
            if (config.stopped.getAsBoolean() || asked > COMBINED_MOST || taken.stream().anyMatch(other -> change.first < other.next && other.first < change.next)) {
                continue;
            }
            taken.add(change);
            if (taken.size() == 1) {
                continue;
            }
            RouteOrderLabel made = changed(flight, known, taken);
            asked++;
            if (made.miss <= SOLVED) {
                best = made;
            } else {
                taken.remove(change);
            }
        }
        flights.add(flight);
        if (best != null) {
            int target = config.target;
            ended(best);
            config.target = target;
        }
        if (config.note != null) {
            config.note.accept(String.format(Locale.ROOT, "COMBINED %d of %d changes of %d now %d with %d solves in %.2f s", taken.size(), all.size(), end.tick, best == null ? 0 : best.tick, asked, (System.nanoTime() - t0) / 1.0e9));
        }
    }

    private static final class Pair {
        final RouteOrderLabel label;
        final int next;
        final int spare;
        final int saves;

        private Pair(RouteOrderLabel label, int next, int spare, int saves) {
            this.label = label;
            this.next = next;
            this.spare = spare;
            this.saves = saves;
        }
    }

    private void pairs(ForkJoinPool crew, Set<RouteOrderLabel> now, int most) {
        List<Pair> pairs = new ArrayList<Pair>();
        for (RouteOrderLabel label : now) {
            for (int j = 0; j + 1 < route.size(); j++) {
                RouteOrderLabel to = route.get(j);
                if (to.surface == label.surface && label.tick < to.tick && to.bounce > 0.0 == label.bounce > 0.0) {
                    pairs.add(new Pair(label, j + 1, to.bounce > 0.0 ? 0 : Math.min(most, to.tick - label.tick - 1), to.tick - label.tick));
                }
            }
        }
        pairs.sort(Comparator.comparingInt(pair -> pair.spare - pair.saves));
        int end = route.get(route.size() - 1).tick;
        AtomicInteger next = new AtomicInteger();
        AtomicInteger least = new AtomicInteger(end);
        List<Pair> missed = Collections.synchronizedList(new ArrayList<Pair>());
        List<RouteOrderLabel> all = Collections.synchronizedList(new ArrayList<RouteOrderLabel>());
        run(crew, pairs.size(), piece -> {
            Pair pair = pairs.get(next.getAndIncrement());
            if (enough(least.get(), end)) {
                return;
            }
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
            int lands = pair.spare;
            int misses = -1;
            int more = pair.spare;
            Change lasts = null;
            while (lands - misses > (lands == pair.spare && more == pair.spare ? 0 : 1) && end - pair.saves + misses + 1 <= least.get() + ABOVE && !config.stopped.getAsBoolean()) {
                RouteOrderLabel made = cut(flight, pair, more);
                if (made != null) {
                    all.add(made);
                }
                boolean fits = made != null && made.miss <= SOLVED;
                if (!fits && more == pair.spare) {
                    int shorter = shortened(flight, pair, all, least);
                    if (shorter > 0) {
                        lasts = change(pair.label, pair.next, route.get(pair.next).run - shorter, pair.saves + shorter);
                    } else {
                        missed.add(pair);
                    }
                    break;
                }
                if (fits) {
                    least.accumulateAndGet(made.tick, Math::min);
                    lands = more;
                    lasts = change(pair.label, pair.next, route.get(pair.next).run + more, pair.saves - more);
                } else {
                    misses = more;
                }
                more = lands - misses > 1 ? (lands + misses) / 2 : misses;
                if (more < 0 || more == misses) {
                    break;
                }
            }
            if (lasts != null) {
                changes.add(lasts);
            }
            flights.add(flight);
        });
        joins += pairs.size();
        if (REGRABS > 0 && !enough(least.get(), end)) {
            regrabbed(crew, missed, all, least);
        }
        List<RouteOrderLabel> near = all.stream().filter(this::bends).sorted(Comparator.comparingInt(label -> label.tick)).collect(Collectors.toList());
        AtomicInteger bend = new AtomicInteger();
        run(crew, near.size(), piece -> {
            RouteOrderLabel was = near.get(bend.getAndIncrement());
            if (config.stopped.getAsBoolean() || was.tick >= least.get() || !bends(was) || enough(least.get(), end)) {
                return;
            }
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
            RouteOrderLabel made = bent(flight, was, least);
            if (made.miss <= SOLVED) {
                least.accumulateAndGet(made.tick, Math::min);
            }
            all.add(made);
            flights.add(flight);
        });
        wholes += all.size();
        all.forEach(this::ended);
    }

    private static final int SHORTENS = Integer.getInteger("pkc.order.shortens", LEDGES ? 2 : 0);

    private int shortened(RouteOrderFlight flight, Pair pair, List<RouteOrderLabel> all, AtomicInteger least) {
        for (int less = 1; less <= Math.min(SHORTENS, route.get(pair.next).run) && !config.stopped.getAsBoolean(); less++) {
            RouteOrderLabel made = cut(flight, pair, -less);
            if (made != null) {
                all.add(made);
            }
            if (made != null && made.miss <= SOLVED) {
                least.accumulateAndGet(made.tick, Math::min);
                return less;
            }
        }
        return 0;
    }

    private static int hangs(RouteOrderLabel hop, int least) {
        return hop.leg == null || hop.leg.climb == null ? 0 : hop.leg.climb.touch - hop.leg.climb.enter - least;
    }

    private void regrabbed(ForkJoinPool crew, List<Pair> misses, List<RouteOrderLabel> all, AtomicInteger least) {
        Map<Integer, List<Pair>> byNext = new HashMap<Integer, List<Pair>>();
        misses.stream().filter(pair -> route.get(pair.next).leg.climb != null && hangs(route.get(pair.next), REGRABS) >= 0).sorted(Comparator.comparingInt(pair -> pair.label.tick)).forEach(pair -> byNext.computeIfAbsent(pair.next, k -> new ArrayList<Pair>()).add(pair));
        List<Pair> tried = new ArrayList<Pair>();
        for (List<Pair> list : byNext.values()) {
            tried.addAll(list.subList(0, Math.min(REGRABS_EACH, list.size())));
        }
        if (tried.isEmpty() || config.stopped.getAsBoolean()) {
            return;
        }
        long t0 = System.nanoTime();
        List<RouteOrderLabel> ways = Collections.synchronizedList(new ArrayList<RouteOrderLabel>());
        Map<RouteOrderLabel, Pair> of = new ConcurrentHashMap<RouteOrderLabel, Pair>();
        List<int[]> pieces = new ArrayList<int[]>();
        for (int i = 0; i < tried.size(); i++) {
            for (int run = 0; run <= Math.min(REGRABS_RUN, tried.get(i).saves); run++) {
                pieces.add(new int[]{i, run});
            }
        }
        run(crew, pieces.size(), i -> {
            Pair pair = tried.get(pieces.get(i)[0]);
            for (RouteOrderLabel way : regrabs(pair.label, route.get(pair.next), pieces.get(i)[1])) {
                of.put(way, pair);
                ways.add(way);
            }
        });
        List<RouteOrderLabel> sorted = new ArrayList<RouteOrderLabel>(ways);
        sorted.sort(Comparator.comparingInt(way -> way.tick - route.get(of.get(way).next).tick));
        List<RouteOrderLabel> soon = sorted.subList(0, Math.min(REGRABS_WHOLE, sorted.size()));
        AtomicInteger next = new AtomicInteger();
        run(crew, soon.size(), piece -> {
            RouteOrderLabel way = soon.get(next.getAndIncrement());
            Pair pair = of.get(way);
            int saves = route.get(pair.next).tick - way.tick;
            if (config.stopped.getAsBoolean() || saves <= 0 || route.get(route.size() - 1).tick - saves >= least.get()) {
                return;
            }
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
            RouteOrderLabel made = flight.whole(pair.next + 1 < route.size() ? onto(way, route, pair.next + 1, route.get(pair.next + 1).run) : way, goalRects());
            if (made.miss <= SOLVED) {
                least.accumulateAndGet(made.tick, Math::min);
                Change change = pair.next + 1 < route.size() ? change(way, pair.next + 1, route.get(pair.next + 1).run, saves) : null;
                if (change != null) {
                    changes.add(change);
                }
            }
            all.add(made);
            flights.add(flight);
        });
        if (config.note != null) {
            config.note.accept(String.format(Locale.ROOT, "REGRABBED %d pairs, %d ways catch, whole %s in %.2f s", tried.size(), sorted.size(), all.stream().filter(label -> label.tick <= least.get()).map(label -> String.format(Locale.ROOT, "%d %.4f", label.tick, Math.sqrt(label.miss))).collect(Collectors.toList()), (System.nanoTime() - t0) / 1.0e9));
        }
    }

    private List<RouteOrderLabel> regrabs(RouteOrderLabel from, RouteOrderLabel hop, int run) {
        Map<List<Object>, List<RouteOrderLabel>> kinds = new LinkedHashMap<List<Object>, List<RouteOrderLabel>>();
        for (RouteOrderLabel way : others(hooked(from, hop, run, true))) {
            if (way.run == run && way.leg.climb != null && way.leg.climb.ladder == hop.leg.climb.ladder && way.tick < hop.tick) {
                way.node = hop.node;
                way.left = hop.left;
                kinds.computeIfAbsent(Arrays.<Object>asList(way.leg.climb.enter, way.leg.climb.presses, way.leg.climb.height, way.leg.exit), k -> new ArrayList<RouteOrderLabel>()).add(way);
            }
        }
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
        flight.hard = false;
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        for (List<RouteOrderLabel> kind : kinds.values()) {
            kind.sort(Comparator.comparingInt(way -> way.tick));
            int low = 0;
            int high = kind.size();
            RouteOrderLabel lands = null;
            while (low < high && !config.stopped.getAsBoolean()) {
                int middle = (low + high) / 2;
                RouteOrderLabel way = kind.get(middle);
                if (flight.solve(way, recent(way, BEFORE + AFTER, FITS_TICKS), 0.0, 0.0, null, config.miss)) {
                    lands = way;
                    high = middle;
                } else {
                    low = middle + 1;
                }
            }
            if (lands != null) {
                out.add(lands);
            }
        }
        flights.add(flight);
        return out;
    }

    private RouteOrderLabel cut(RouteOrderFlight flight, Pair pair, int more) {
        RouteOrderLabel made = onto(pair.label, route, pair.next, route.get(pair.next).run + more);
        if (!refused.add(order(made) + more)) {
            return null;
        }
        RouteOrderLabel first = null;
        List<RouteOrderLabel> chain = made.chain();
        int joint = chain.size() - route.size() + pair.next - 1 + AFTER;
        first = joint < chain.size() ? chain.get(joint) : null;
        flight.follows = path(pair.label, route.get(pair.next - 1), more);
        RouteOrderLabel out = fits(flight, first) ? flight.whole(made, goalRects()) : null;
        flight.follows = null;
        if (out == null) {
            made.miss = first.miss;
            synchronized (apart) {
                apart.merge(order(made), made, (a, b) -> b.tick < a.tick ? b : a);
            }
        } else if (out.miss <= SOLVED) {
            refused.remove(order(made) + more);
        }
        return out;
    }

    private void ended(RouteOrderLabel end) {
        if (config.note != null) {
            config.note.accept(String.format(Locale.ROOT, "JOIN %d miss %.4f%s %s%s", end.tick, Math.sqrt(end.miss), ticks(end), order(end), end.why));
        }
        if (end.miss <= SOLVED) {
            ends.add(end);
            solved.accept(end);
            config.target = Math.min(config.target, end.tick - 1);
        } else if (end.miss < JOINS) {
            nearly.merge(order(end) + end.tick, end, (a, b) -> b.miss < a.miss ? b : a);
        }
    }

    private void join(ForkJoinPool crew, Set<RouteOrderLabel> now, int most, boolean quick) {
        if (PAIRS && quick && !deep && even == 0) {
            pairs(crew, now.stream().filter(label -> !label.ends).collect(Collectors.toCollection(LinkedHashSet::new)), most);
            now = now.stream().filter(label -> label.ends).collect(Collectors.toCollection(LinkedHashSet::new));
        }
        List<RouteOrderLabel> all = new ArrayList<RouteOrderLabel>();
        List<RouteOrderLabel> firsts = new ArrayList<RouteOrderLabel>();
        List<Integer> spares = new ArrayList<Integer>();
        List<double[][]> paths = new ArrayList<double[][]>();
        for (RouteOrderLabel label : now) {
            if (label.ends && (!quick || refused.add(order(label) + label.tick))) {
                all.add(label);
                firsts.add(null);
                spares.add(label.tick);
                paths.add(null);
            }
            for (int j = 0; j + 1 < route.size() && !label.ends; j++) {
                RouteOrderLabel to = route.get(j);
                if (to.surface != label.surface || label.tick >= to.tick + even || to.bounce > 0.0 != label.bounce > 0.0) {
                    continue;
                }
                int spare = to.bounce > 0.0 ? 0 : Math.min(most, to.tick - label.tick - 1 + even);
                for (int more = even == 0 ? 0 : Math.max(0, spare + 1 - even); more <= spare; more = after(more, spare)) {
                    RouteOrderLabel at = label;
                    RouteOrderLabel first = null;
                    for (int k = j + 1; k < route.size(); k++) {
                        RouteOrderLabel next = route.get(k);
                        int run = next.run + (k == j + 1 ? more : 0);
                        RouteOrderLabel made = new RouteOrderLabel(at, next.surface, at.tick + run + next.tick - next.leaves(), run, next.leg, next.cells, next.bounce, next.ends).like(next);
                        made.node = next.node;
                        made.left = next.left;
                        at = made;
                        first = k == j + AFTER ? made : first;
                    }
                    if (!quick || refused.add(order(at) + more)) {
                        all.add(at);
                        firsts.add(first);
                        spares.add(more);
                        paths.add(path(label, to, more));
                    }
                }
            }
        }
        List<Integer> turns = IntStream.range(0, all.size()).boxed().sorted(Comparator.comparingInt(i -> all.get(i).tick)).collect(Collectors.toList());
        AtomicInteger next = new AtomicInteger();
        AtomicInteger least = new AtomicInteger(Integer.MAX_VALUE - ABOVE);
        long frees = System.nanoTime() + (long) (FREES_SECONDS * 1.0e9);
        run(crew, all.size(), piece -> {
            int i = turns.get(next.getAndIncrement());
            if (config.stopped.getAsBoolean() || quick && all.get(i).tick > least.get() + ABOVE) {
                refused.remove(order(all.get(i)) + spares.get(i));
                all.set(i, null);
                return;
            }
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
            flight.follows = paths.get(i);
            boolean fits = fits(flight, firsts.get(i));
            RouteOrderLabel made = fits ? flight.whole(all.get(i), goalRects()) : null;
            if (quick && deep && FREES > 0 && made != null && made.miss >= AGAIN_FROM && firsts.get(i) != null && all.get(i).tick >= config.target - FREES_SOONER && System.nanoTime() < frees) {
                made = freed(flight, all.get(i), made, firsts.get(i).chain().size());
            }
            for (int more = 0; quick && deep && AGAIN_SIDES && more < AGAIN && made != null && made.miss > BENDS && made.miss < AGAIN_FROM; more++) {
                RouteOrderLabel other = flight.whole(made.settled(), goalRects());
                if (TELLS) {
                    config.note.accept(String.format(Locale.ROOT, "AGAIN %d %.4f to %.4f", other.tick, Math.sqrt(made.miss), Math.sqrt(other.miss)));
                }
                if (other.miss >= AGAIN_LESS * made.miss) {
                    break;
                }
                made = other;
            }
            if (made == null && quick) {
                all.get(i).miss = firsts.get(i).miss;
                apart.merge(order(all.get(i)), all.get(i), (a, b) -> b.tick < a.tick ? b : a);
            }
            if (!BENDS_LAST && bends(made)) {
                made = bent(flight, made, least);
            }
            if (TELLS && made != null && made.miss > SOLVED && made.miss < TELLS_NEAR) {
                config.note.accept(String.format(Locale.ROOT, "SHORT %d miss %.4f%s%s", made.tick, Math.sqrt(made.miss), ticks(made), flight.prices()));
            }
            flight.follows = null;
            all.set(i, made);
            if (TELLS) {
                config.note.accept(String.format(Locale.ROOT, "JOIN %d ticks +%d: %s", turns.isEmpty() ? 0 : i, spares.get(i), made == null ? "refused" : String.format(Locale.ROOT, "%d miss %.4f", made.tick, Math.sqrt(made.miss))));
            }
            if (made != null && made.miss <= SOLVED) {
                refused.remove(order(made) + spares.get(i));
                least.accumulateAndGet(made.tick, Math::min);
            }
            flights.add(flight);
        });
        if (BENDS_LAST) {
            List<Integer> near = turns.stream().filter(i -> all.get(i) != null && bends(all.get(i))).collect(Collectors.toList());
            AtomicInteger bend = new AtomicInteger();
            run(crew, near.size(), piece -> {
                int i = near.get(bend.getAndIncrement());
                RouteOrderLabel was = all.get(i);
                if (config.stopped.getAsBoolean() || was.tick >= least.get()) {
                    refused.remove(order(was) + spares.get(i));
                    return;
                }
                RouteOrderFlight used = flights.poll();
                RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
                RouteOrderLabel made = bends(was) ? bent(flight, was, least) : was;
                all.set(i, made);
                if (made.miss <= SOLVED) {
                    refused.remove(order(made) + spares.get(i));
                    least.accumulateAndGet(made.tick, Math::min);
                }
                flights.add(flight);
            });
        }
        joins += all.size();
        all.removeIf(Objects::isNull);
        wholes += all.size();
        all.forEach(this::ended);
    }

    void search() {
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            RouteOrderLabel begins = start();
            fronts.put(0, chain.start.left);
            int whole = config.target;
            config.target = limit(0);
            grow(crew, Collections.singletonList(begins));
            config.target = whole;
            boolean lands = false;
            for (int t = 1; t <= config.target - config.spare && !lands && ends.size() < config.ends && !config.stopped.getAsBoolean(); t++) {
                int before = ends.size();
                step(crew, t);
                lands = ends.size() > before && reached.getAsBoolean();
            }
        } finally {
            crew.shutdown();
        }
    }

    List<double[]> goalRects() {
        return Collections.singletonList(new double[]{goal.min.x, goal.max.x, goal.min.z, goal.max.z});
    }

    int shortest() {
        int out = Integer.MAX_VALUE;
        for (RouteOrderLabel end : ends) {
            out = Math.min(out, end.tick);
        }
        for (RouteOrderLabel end : nearly.values()) {
            out = Math.min(out, end.tick);
        }
        return out;
    }

    double hoped(RouteOrderLabel end) {
        return end.tick + UNSOLVED * Math.sqrt(end.miss);
    }

    void tune() {
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            tune(crew);
        } finally {
            crew.shutdown();
        }
    }

    private void tune(ForkJoinPool crew) {
        Map<String, RouteOrderLabel> orders = new LinkedHashMap<String, RouteOrderLabel>(nearly);
        for (RouteOrderLabel end : ends) {
            orders.put(order(end), end);
        }
        List<RouteOrderLabel> sorted = new ArrayList<RouteOrderLabel>(orders.values());
        sorted.sort(Comparator.comparingDouble(this::hoped));
        List<RouteOrderLabel> all = sorted.subList(0, Math.min(config.tuned, sorted.size()));
        asked = all;
        long until = System.nanoTime() + (long) (config.quickSeconds * 1.0e9);
        double brief = config.brief ? config.briefSeconds : Double.POSITIVE_INFINITY;
        long begun = System.nanoTime();
        RouteOrderLabel[] best = new RouteOrderLabel[all.size()];
        int[] tried = new int[all.size()];
        double[] misses = new double[all.size()];
        Arrays.fill(misses, Double.POSITIVE_INFINITY);
        ConcurrentLinkedQueue<RouteOrderLabel> more = new ConcurrentLinkedQueue<RouteOrderLabel>();
        run(crew, all.size(), i -> {
            best[i] = all.get(i);
            if (config.stopped.getAsBoolean() || all.get(i).tick > config.target) {
                return;
            }
            RouteOrderTune tune = new RouteOrderTune(() -> new RouteOrderFlight(scene, longest), goalRects(), SOLVED);
            tune.stopped = () -> config.stopped.getAsBoolean() || System.nanoTime() - begun > brief * 1.0e9 || config.once && (!more.isEmpty() || System.nanoTime() > until);
            tune.note = config.note;
            tune.cheap = config.cheap;
            tune.brief = config.brief;
            tune.hangs = config.hangs;
            tune.patience = config.patience;
            tune.limit = config.once ? config.quickly : tune.limit;
            tune.others = this::others;
            tune.siblings = this::siblings;
            tune.breaks = breaks;
            tune.steers = (label, must) -> {
                int tick = steers.applyAsInt(label, must);
                if (tick == RouteOrderTune.LANDS && label.tick <= config.sooner) {
                    more.add(label);
                }
                return tick;
            };
            best[i] = tune.shortest(all.get(i), Math.max(0, config.target - config.spare - all.get(i).tick));
            tried[i] = tune.tried;
            misses[i] = tune.closest;
        });
        nearest = Arrays.stream(misses).min().orElse(Double.POSITIVE_INFINITY);
        ends.clear();
        for (int i = 0; i < best.length; i++) {
            tuned += tried[i];
            if (best[i].miss <= SOLVED && !more.contains(best[i])) {
                ends.add(best[i]);
            }
        }
        ends.addAll(more);
        ends.sort(Comparator.comparingInt(l -> l.tick));
    }

    ToIntFunction<RouteOrderLabel> breaks = label -> 0;

    List<RouteOrderLabel> siblings(RouteOrderLabel to) {
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        if (to.leg == null || to.leg.climb == null) {
            return out;
        }
        Leaving leaving = new Leaving(to.before);
        leaving.all = true;
        leaving.run = to.run;
        leaving.like = to;
        leaving.more = SIBLINGS_LATER;
        leaving.freely = true;
        leaving.fly(leaving.after(to.run + RUNS_ON));
        for (RouteOrderLabel way : leaving.out) {
            if (way.surface == to.surface && way.ends == to.ends && way.bounce == to.bounce && way.run == to.run && sibling(way.leg, to.leg)) {
                out.add(way);
            }
        }
        return out;
    }

    private static boolean sibling(PlanReach.Leg a, PlanReach.Leg b) {
        if (a == null || a.climb == null || a.exit != b.exit || a.leave != b.leave || (a.next == null) != (b.next == null)) {
            return false;
        }
        if (a.next == null) {
            return caughtAs(a.climb, b.climb) && !a.climb.same(b.climb);
        }
        return a.climb.same(b.climb) && a.turns == b.turns && caughtAs(a.next.climb, b.next.climb) && !a.next.climb.same(b.next.climb);
    }

    private static boolean caughtAs(PlanReach.Climb a, PlanReach.Climb b) {
        return a.ladder == b.ladder && Math.abs(a.enter - b.enter) <= 1 && Math.abs(a.touch - b.touch) <= 1 && a.height == b.height;
    }

    List<RouteOrderLabel> others(RouteOrderLabel to) {
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        Leaving leaving = new Leaving(to.before);
        leaving.all = true;
        leaving.run = to.run;
        leaving.like = to;
        leaving.later = SPREAD_ENTERS ? SPREAD_LATER : 0;
        leaving.fly(leaving.after(to.run + Math.max(RUNS_ON, leaving.later)));
        for (RouteOrderLabel way : leaving.out) {
            if (way.surface == to.surface && way.ends == to.ends && way.bounce == to.bounce) {
                out.add(way);
            }
        }
        return out;
    }

    FastPlayer from;
    int lost = PlanMap.NONE;

    RouteOrderLabel start() {
        int under = from == map.origin ? map.start : map.surfaceUnder(from);
        double bounce = SPRUNG && under >= 0 && map.surfaces[under].bouncy && from.motionY > 0.0 ? from.motionY : 0.0;
        RouteOrderLabel start = new RouteOrderLabel(null, under, 0, 0, null, from == map.origin ? map.origin() : map.at(from), bounce, false);
        start.x = new double[]{from.posX};
        start.z = new double[]{from.posZ};
        start.moveX = from.motionX;
        start.moveZ = from.motionZ;
        start.sprints = from.jumpMovementFactor > 0.021F;
        return start;
    }

    RouteOrderLabel stands(FastPlayer player, double[][] places) {
        int tick = places.length - 1;
        int under = map.surfaceUnder(player);
        if (under < 0 || !player.onGround || player.motionY > 0.0) {
            return null;
        }
        RouteOrderLabel out = new RouteOrderLabel(null, under, tick, 0, null, map.at(player), 0.0, false);
        out.x = new double[tick + 1];
        out.z = new double[tick + 1];
        for (int t = 0; t <= tick; t++) {
            out.x[t] = places[t][0];
            out.z[t] = places[t][2];
        }
        out.moveX = player.motionX;
        out.moveZ = player.motionZ;
        out.sprints = player.jumpMovementFactor > 0.021F;
        return out;
    }

    private static long touches() {
        return TOUCHES_LIGHTLY ? System.nanoTime() + (long) (TOUCHES_FOR * 1.0e9) : Long.MAX_VALUE;
    }

    RouteOrderLabel trace(double[][] found) {
        return trace(found, start(), false);
    }

    RouteOrderLabel traced(double[][] found, RouteOrderLabel from) {
        return trace(found, from == null ? start() : from, true);
    }

    private RouteOrderLabel trace(double[][] found, RouteOrderLabel from, boolean part) {
        double[][] real = found;
        boolean loose = false;
        RouteOrderFlight flight = new RouteOrderFlight(scene, longest);
        flight.real = real;
        flight.exactly(REAL_ROOM);
        RouteOrderLabel at = from;
        RouteOrderLabel furthest = null;
        Deque<RouteOrderLabel> others = new ArrayDeque<RouteOrderLabel>();
        int back = 0;
        long lostFor = 0L;
        while (true) {
            if (part && at.tick + LATER >= real.length) {
                return at.before == null ? null : at;
            }
            long t0 = System.nanoTime();
            Leaving leaving = new Leaving(at);
            leaving.all = true;
            leaving.real = loose ? null : real;
            double[][] known = real;
            if (loose) {
                leaving.beside(real);
            }
            leaving.go();
            if (loose) {
                Map<RouteOrderLabel, Double> apart = new HashMap<RouteOrderLabel, Double>();
                for (RouteOrderLabel to : leaving.out) {
                    apart.put(to, flight.apart(to, known));
                }
                leaving.out.sort(Comparator.comparingDouble(apart::get));
                Map<List<Object>, Integer> places = new HashMap<List<Object>, Integer>();
                Map<RouteOrderLabel, Integer> turn = new HashMap<RouteOrderLabel, Integer>();
                for (RouteOrderLabel to : leaving.out) {
                    PlanReach.Climb climb = to.leg.climb;
                    turn.put(to, places.merge(climb == null ? Collections.<Object>singletonList(to.surface) : Arrays.<Object>asList(to.surface, climb.ladder, to.leaves() + climb.touch, to.leg.exit, Math.max(0, to.tick - leaving.due)), 1, Integer::sum));
                }
                leaving.out.sort(Comparator.comparingInt(turn::get));
                if (CLIMBS_EARLIER > 0) {
                    RouteOrderLabel both = shortest(leaving.out);
                    leaving.out.removeIf(to -> to.leg.next != null && to != both);
                    leaving.out.sort(Comparator.comparingInt((RouteOrderLabel to) -> to.leg.next == null ? 1 : 0));
                }
            }
            long listed = System.nanoTime() - t0;
            RouteOrderLabel next = null;
            RouteOrderLabel near = null;
            String why = "";
            String lacking = "";
            int asked = 0;
            int most = 0;
            String other = "";
            List<RouteOrderLabel> rest = new ArrayList<RouteOrderLabel>();
            for (int pass = 0; pass < (loose ? 2 : 1) && next == null; pass++) {
                asked = 0;
                for (RouteOrderLabel to : loose || MOST_BACK == 0 ? leaving.out : turned(leaving.out)) {
                    if (config.stopped.getAsBoolean()) {
                        return at.before == null ? null : at;
                    }
                    int due = loose ? landing(real, to.leaves()) : to.tick;
                    boolean stands = due < real.length && due + (loose ? LATER : 0) >= to.tick && due <= to.tick + (loose && to.leg.climb != null ? Math.max(EARLIER, CLIMBS_EARLIER) : EARLIER) && (to.ends || Math.abs(real[due][1] - map.surfaces[to.surface].height) < PlanReach.SAME || loose && hovers(real, due, to.surface));
                    for (int t = at.tick; stands && at.surface >= 0 && at.bounce <= 0.0 && t <= to.leaves(); t++) {
                        stands = Math.abs(real[t][1] - map.surfaces[at.surface].height) < PlanReach.SAME;
                    }
                    for (int t = to.leaves() + 1; stands && !loose && t < to.tick; t++) {
                        stands = real[t][3] == 0.0;
                    }
                    if (stands && !to.ends && due + 1 < real.length) {
                        double rise = real[due + 1][1] - real[due][1];
                        boolean goesOn = due + 2 < real.length && Math.abs(real[due + 2][1] - real[due + 1][1] - PlanReach.falling(rise)) < SAME_REAL;
                        stands = to.bounce > 0.0 == (goesOn && rise > SAME_REAL && Math.abs(rise - map.effects.jump) > SAME_REAL);
                    }
                    if (stands && !to.ends) {
                        boolean over = false;
                        int under = !to.arrives() && (to.steps() || to.leg.floor >= 0) ? due : due - 1;
                        for (double[] r : map.surfaces[to.surface].rects) {
                            over |= real[under][0] > r[0] - SAME_REAL && real[under][0] < r[1] + SAME_REAL && real[under][2] > r[2] - SAME_REAL && real[under][2] < r[3] + SAME_REAL;
                        }
                        stands = over;
                    }
                    if (stands && !loose && next != null && next.ends == to.ends) {
                        rest.add(to);
                    }
                    if (!stands || !loose && asked > 0 && READS > 0.0 && System.nanoTime() - t0 - listed > READS * 1.0e9 || loose && (asked > MOST_BESIDE || asked > FIRST_BESIDE && System.nanoTime() - t0 - listed > BESIDES * 1.0e9 || next != null) || next != null && !loose && (next.ends || !to.ends)) {
                        continue;
                    }
                    flight.laid(to, recent(to));
                    int same = loose ? Integer.MAX_VALUE : flight.alike(real);
                    if (same != Integer.MAX_VALUE) {
                        if (same > most) {
                            most = same;
                            other = ticks(to) + flight.heights(at.tick);
                        }
                        continue;
                    }
                    asked++;
                    List<double[]> rects = to.ends ? goalRects() : null;
                    flight.real = loose && to.leg.next != null ? null : real;
                    if (loose) {
                        flight.screen(to, SCREEN, rects, SCREENED);
                        flight.hard = true;
                    }
                    if (loose && pass == 0 && to.miss <= SCREENED) {
                        flight.screen(to, recent(to), rects, SOLVED);
                        flight.hard = true;
                        if (to.miss > SOLVED) {
                            continue;
                        }
                    }
                    if (loose && to.miss > SCREENED) {
                        near = near == null || to.miss < near.miss ? to : near;
                        continue;
                    }
                    boolean solves = (loose || !to.ends) && flight.solve(to, recent(to), 0.0, 0.0, rects, loose ? SOLVED : config.miss);
                    if (solves && !to.ends || (!loose || solves || to.miss < BESIDE) && flight.solve(to, Integer.MAX_VALUE, 0.0, 0.0, rects, loose ? SOLVED : config.miss)) {
                        next = to;
                    } else if (near == null || to.miss < near.miss) {
                        if (to.ends && config.note != null) {
                            config.note.accept(String.format(Locale.ROOT, "TRACE end misses by %.5f, %s real %s", Math.sqrt(to.miss), flight.broken(), flight.against(real)));
                        }
                        near = to;
                        lacking = flight.lacking;
                        why = config.note == null ? "" : flight.broken() + " real " + flight.against(real) + (EXCESS ? flight.costs(to, real) : "");
                    }
                }
            }
            next = next != null ? faced(flight, next, real) : next;
            if (next != null && !loose && MOST_BACK > 0 && next.miss > CLOSE_REAL) {
                double miss = next.miss;
                boolean hard = flight.hard;
                flight.hard = hard && !TOUCHES_LIGHTLY;
                RouteOrderLabel touching = flight.touching(next, real, next.ends ? goalRects() : null, CLOSE_REAL, touches());
                flight.hard = hard;
                next.miss = miss;
                if (touching == null && next.ends && SIDES_KEPT) {
                    flight.solve(next, Integer.MAX_VALUE, 0.0, 0.0, goalRects(), config.miss);
                    next.miss = miss;
                }
                next = touching == null ? next : touching;
            }
            if (next == null && !loose && MOST_BACK > 0 && near != null) {
                next = flight.touching(near, real, near.ends ? goalRects() : null, config.miss, touches());
            }
            if (next == null && !loose) {
                furthest = furthest == null || at.tick > furthest.tick ? at : furthest;
                lostFor += System.nanoTime() - t0;
                RouteOrderLabel instead = null;
                while (instead == null && !others.isEmpty() && back < MOST_BACK && !config.stopped.getAsBoolean() && (READS <= 0.0 || lostFor < READS * 1.0e9)) {
                    RouteOrderLabel to = others.pop();
                    flight.laid(to, RECENT);
                    if (flight.alike(real) == Integer.MAX_VALUE) {
                        back++;
                        instead = flight.solve(to, Integer.MAX_VALUE, 0.0, 0.0, to.ends ? goalRects() : null, config.miss) ? to : null;
                    }
                }
                if (instead != null) {
                    if (config.note != null) {
                        config.note.accept("TRACE goes back to" + ticks(instead) + ", " + back + " asked");
                    }
                    if (instead.ends) {
                        return instead;
                    }
                    instead.node = tile(instead.surface, instead.x[instead.tick], instead.z[instead.tick]);
                    instead.left = instead.node.left;
                    at = instead;
                    continue;
                }
                if (furthest != at) {
                    at = furthest;
                    others.clear();
                    back = MOST_BACK;
                    furthest = null;
                    continue;
                }
                back = 0;
            }
            if (next == null && part && config.note != null) {
                config.note.accept("TRACE part " + at.tick + " listed " + leaving.out.size() + " asked " + asked + " longest " + most + " by" + other + " near " + (near == null ? "none" : ticks(near) + " " + near.miss + " " + why) + " start " + real[0][1] + " " + real[1][1] + " " + real[2][1] + " " + real[3][1] + " run " + from.surface + " held " + (map.held != null) + " motion " + map.origin.motionY + (leaving.out.isEmpty() ? "" : " first" + ticks(leaving.out.get(0)) + " last" + ticks(leaving.out.get(leaving.out.size() - 1))));
            }
            if (next == null && part) {
                return at.before == null ? null : at;
            }
            if (next == null && !loose) {
                if (config.note != null) {
                    config.note.accept(String.format(Locale.ROOT, "TRACE exact heights: %d alike, longest same until %d by %s, nearest %s", asked, most, other, near == null ? "none" : String.format(Locale.ROOT, "%.4f %s %s", Math.sqrt(near.miss), ticks(near), why)) + flight.prices() + lacking);
                }
                loose = true;
                continue;
            }
            if (next == null && near != null && near.miss <= config.miss) {
                next = near;
            }
            if (next == null) {
                if (config.note != null) {
                    lost(at, real, leaving, most, other, asked, near, why);
                }
                lost = at.tick;
                return at.before == null ? null : at;
            }
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "TRACE" + ticks(next) + order(next) + " %d%s%s miss %.4f to %s left %.1f real %d, %d asked, %d listed in %.2f s, solved in %.2f s", next.tick, next.ends ? " end" : "", loose ? " beside" + ticks(next).substring(ticks(at).length()) : "", Math.sqrt(next.miss), chain.name(next.node), next.node.left, real.length - 1 - next.tick, asked, leaving.out.size(), listed / 1.0e9, (System.nanoTime() - t0 - listed) / 1.0e9));
            }
            if (loose) {
                real = sooner(real, landing(real, next.leaves()), next.tick);
                if (!next.ends && Math.abs(real[next.tick][1] - map.surfaces[next.surface].height) > PlanReach.SAME) {
                    real[next.tick] = real[next.tick].clone();
                    real[next.tick][1] = map.surfaces[next.surface].height;
                }
                flight.real = real;
                loose = false;
                others.clear();
                furthest = null;
                back = 0;
            }
            for (int i = rest.size() - 1; i >= 0; i--) {
                others.push(rest.get(i));
            }
            if (next.ends) {
                return next;
            }
            next.node = tile(next.surface, next.x[next.tick], next.z[next.tick]);
            next.left = next.node.left;
            at = next;
        }
    }

    private RouteOrderLabel shortest(List<RouteOrderLabel> listed) {
        Map<Object, List<RouteOrderLabel>> ways = new LinkedHashMap<Object, List<RouteOrderLabel>>();
        for (RouteOrderLabel to : listed) {
            PlanReach.Climb climb = to.leg.climb;
            if (to.leg.next != null && climb.slack == 0 && to.leg.next.climb.slack == 0 && to.leg.next.brushed == 0L) {
                ways.computeIfAbsent(Arrays.asList(climb.ladder, climb.enter, climb.presses, climb.touch, climb.release, climb.height), k -> new ArrayList<RouteOrderLabel>()).add(to);
            }
        }
        if (ways.isEmpty()) {
            return null;
        }
        List<List<RouteOrderLabel>> rows = new ArrayList<List<RouteOrderLabel>>(ways.values());
        rows.forEach(row -> row.sort(Comparator.comparingInt(to -> to.tick)));
        List<RouteOrderLabel> asked = new ArrayList<RouteOrderLabel>();
        for (List<RouteOrderLabel> row : rows) {
            for (int i = 1; i <= CLIMBS_ASKED; i++) {
                asked.add(row.get(row.size() * i / (CLIMBS_ASKED + 1)));
            }
        }
        double[] misses = new double[asked.size()];
        AtomicReference<RouteOrderLabel> best = new AtomicReference<RouteOrderLabel>();
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            run(crew, asked.size(), i -> misses[i] = fits(asked.get(i), best));
            Map<List<RouteOrderLabel>, Double> least = new IdentityHashMap<List<RouteOrderLabel>, Double>();
            for (int i = 0; i < asked.size(); i++) {
                least.merge(rows.get(i / CLIMBS_ASKED), misses[i], Math::min);
            }
            rows.sort(Comparator.comparingDouble(least::get));
            List<RouteOrderLabel> close = rows.stream().limit(CLIMBS_CLOSE).flatMap(List::stream).sorted(Comparator.comparingInt(to -> to.tick)).collect(Collectors.toList());
            run(crew, close.size(), i -> fits(close.get(i), best));
        } finally {
            crew.shutdown();
        }
        return best.get();
    }

    private double fits(RouteOrderLabel to, AtomicReference<RouteOrderLabel> best) {
        RouteOrderLabel known = best.get();
        if (known != null && known.tick <= to.tick || config.stopped.getAsBoolean()) {
            return Double.MAX_VALUE;
        }
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
        List<double[]> rects = to.ends ? goalRects() : null;
        flight.screen(to, SCREEN, rects, SCREENED);
        flight.hard = true;
        if (to.miss <= SCREENED && flight.solve(to, Integer.MAX_VALUE, 0.0, 0.0, rects, SOLVED)) {
            best.accumulateAndGet(to, (a, b) -> a == null || b.tick < a.tick ? b : a);
        }
        flights.add(flight);
        return to.miss;
    }

    private List<RouteOrderLabel> turned(List<RouteOrderLabel> listed) {
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>(listed);
        Set<List<Object>> known = new HashSet<List<Object>>();
        for (RouteOrderLabel to : listed) {
            PlanReach.Climb later = ENTERS_LATER && to.leg.climb != null && to.leg.climb.enter < to.leg.climb.touch && !map.ladders[to.leg.climb.ladder].wet() ? RouteOrderFlight.entersLater(to, map) : null;
            if (later != null) {
                PlanReach.Leg leg = to.leg.on(later);
                out.add(flying(to, to.leg.next == null ? leg : leg.then(to.leg.next, to.leg.turns)));
            }
        }
        for (RouteOrderLabel to : new ArrayList<RouteOrderLabel>(out)) {
            PlanReach.Climb climb = to.leg.climb;
            if (climb == null || to.leg.next != null || climb.slips() || climb.release == PlanReach.NEVER || map.ladders[climb.ladder].wet()) {
                continue;
            }
            if (!known.add(turn(to, climb.beside, climb.turn))) {
                continue;
            }
            for (int i = 0; i < map.ladders.length; i++) {
                for (int turn = climb.touch + 1; i != climb.ladder && map.ladders[i].besides(map.ladders[climb.ladder]) && turn <= climb.release; turn++) {
                    if (known.add(turn(to, i, turn))) {
                        out.add(flying(to, to.leg.on(climb.turning(i, turn))));
                    }
                }
            }
        }
        return out;
    }

    private RouteOrderLabel faced(RouteOrderFlight flight, RouteOrderLabel read, double[][] real) {
        int least = strays(map.ladders, read.leg.climb, read.leaves(), real);
        if (!FACES || least == 0) {
            return read;
        }
        List<RouteOrderLabel> all = turned(Collections.singletonList(read));
        Map<RouteOrderLabel, Integer> strays = new IdentityHashMap<RouteOrderLabel, Integer>();
        for (RouteOrderLabel to : all) {
            strays.put(to, strays(map.ladders, to.leg.climb, to.leaves(), real));
        }
        all.removeIf(to -> strays.get(to) >= least);
        all.sort(Comparator.comparingInt(strays::get));
        for (RouteOrderLabel to : all.subList(0, Math.min(FACES_ASKED, all.size()))) {
            flight.laid(to, Integer.MAX_VALUE);
            flight.screen(to, SCREEN, to.ends ? goalRects() : null, SCREENED);
            flight.hard = true;
            if (to.miss <= SCREENED && flight.solve(to, Integer.MAX_VALUE, 0.0, 0.0, to.ends ? goalRects() : null, SOLVED)) {
                if (config.note != null) {
                    config.note.accept("TRACE faces " + strays.get(to) + " of " + least + ticks(to));
                }
                return to;
            }
        }
        return read;
    }

    static int strays(PlanLadder[] ladders, PlanReach.Climb climb, int leaves, double[][] real) {
        if (climb == null || ladders[climb.ladder].wet() || climb.release == PlanReach.NEVER) {
            return 0;
        }
        int out = 0;
        for (int t = climb.touch; t <= climb.release && leaves + t < real.length; t++) {
            double[] at = real[leaves + t];
            double[] r = ladders[RouteOrderFlight.on(climb, t)].strip();
            double off = Math.max(Math.max(r[0] - at[0], at[0] - r[1]), Math.max(r[2] - at[2], at[2] - r[3]));
            out += off > FACE_OFF ? 1 : 0;
        }
        return out;
    }

    private static RouteOrderLabel flying(RouteOrderLabel to, PlanReach.Leg leg) {
        RouteOrderLabel out = new RouteOrderLabel(to.before, to.surface, to.tick, to.run, leg, to.cells, to.bounce, to.ends).like(to);
        out.node = to.node;
        out.left = to.left;
        return out;
    }

    private static List<Object> turn(RouteOrderLabel to, int beside, int turn) {
        PlanReach.Climb climb = to.leg.climb;
        return Arrays.<Object>asList(to.surface, to.tick, to.run, to.leg.exit, to.leg.roof, climb.ladder, beside, climb.enter, climb.presses, climb.touch, climb.height, climb.release, turn);
    }

    private void lost(RouteOrderLabel at, double[][] real, Leaving leaving, int most, String other, int asked, RouteOrderLabel near, String why) {
        StringBuilder heights = new StringBuilder();
        for (int t = at.tick; t < real.length && t < at.tick + 30; t++) {
            heights.append(String.format(Locale.ROOT, " %.4f%s", real[t][1], real[t][3] > 0.0 ? "g" : ""));
        }
        config.note.accept(String.format(Locale.ROOT, "TRACE lost after %d%s of %d at %s left %.1f, %d listed, longest same until %d by %s, real%s, %d alike, nearest %s", at.tick, ticks(at), real.length - 1, at.node == null ? "start" : chain.name(at.node), at.left, leaving.out.size(), most, other, heights, asked, near == null ? "none" : String.format(Locale.ROOT, "%.4f %s %s", Math.sqrt(near.miss), ticks(near), why)));
        StringBuilder list = new StringBuilder();
        for (RouteOrderLabel to : leaving.out) {
            list.append(ticks(to).substring(ticks(at).length())).append(String.format(Locale.ROOT, " %s bounce %.2f;", chain.name(to.node), to.bounce));
        }
        config.note.accept("TRACE listed " + list + " odd " + leaving.odd);
        StringBuilder rows = new StringBuilder("TRACE real");
        for (int t = Math.max(0, at.tick - 60); t < real.length && t < at.tick + 80; t++) {
            rows.append(String.format(Locale.ROOT, "%n    R %d %.6f %.9f %.6f %s", t, real[t][0], real[t][1], real[t][2], real[t][3] > 0.0 ? "g" : ""));
        }
        for (RouteOrderLabel to : leaving.out) {
            if (to.tick < real.length && !to.ends && real[to.tick][3] > 0.0 && Math.abs(real[to.tick][1] - map.surfaces[to.surface].height) < PlanReach.SAME) {
                rows.append("\n    AT ").append(ticks(to).substring(ticks(at).length())).append(" bounce ").append(to.bounce);
                for (double[] r : map.surfaces[to.surface].rects) {
                    rows.append(' ').append(Arrays.toString(r));
                }
            }
        }
        config.note.accept(rows.toString());
    }

    private static int landing(double[][] real, int leaves) {
        int t = leaves + 1;
        while (t < real.length - 1 && real[t][3] == 0.0) {
            t++;
        }
        return t;
    }

    private boolean hovers(double[][] real, int due, int surface) {
        double y = real[due][1];
        double height = map.surfaces[surface].height;
        return HOVERS && due > 1 && real[due][3] > 0.0 && real[due - 1][3] == 0.0 && Math.abs(real[due - 1][1] - y) < PlanReach.SAME && real[due - 2][1] - y > HOVER_FALL && height < y && height > y - PlanReach.STEP;
    }

    private static double[][] sooner(double[][] real, int due, int tick) {
        double[][] out = new double[real.length - due + tick][];
        for (int t = 0; t < tick; t++) {
            out[t] = real[Math.min(t, due - 1)];
        }
        System.arraycopy(real, due, out, tick, real.length - due);
        return out;
    }

    private static List<Object> place(RouteOrderLabel label) {
        return Arrays.<Object>asList(label.node.id, Math.round(label.bounce * SAME_BOUNCE));
    }

    private List<RouteOrderLabel> caught(ForkJoinPool crew, List<RouteOrderLabel> all) {
        Map<List<Object>, RouteOrderLabel> fresh = new LinkedHashMap<List<Object>, RouteOrderLabel>();
        for (RouteOrderLabel label : all) {
            if (caught(label)) {
                List<Object> key = grip(label);
                if (!catches.containsKey(key)) {
                    fresh.computeIfAbsent(key, k -> label.caught());
                }
            }
        }
        List<List<Object>> keys = new ArrayList<List<Object>>(fresh.keySet());
        run(crew, keys.size(), i -> {
            RouteOrderLabel to = fresh.get(keys.get(i));
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? new RouteOrderFlight(scene, longest) : used;
            flight.hard = false;
            to.turns = flight.solve(to, recent(to, config.hops, FLOWN_TICKS), 0.0, 0.0, null, config.miss) ? flight.lastSides() : to.turns;
            if (known(to)) {
                if (config.note != null) {
                    config.note.accept(String.format(Locale.ROOT, "CATCH %d enter %d ladder %d height %.3f miss %.4f %s real %s", to.tick, to.leaves() + to.leg.climb.enter, to.leg.climb.ladder, PlanReach.height(to.leg.climb.height, map), Math.sqrt(to.miss), flight.broken(), flight.against(known)));
                }
            }
            flights.add(flight);
            catches.put(keys.get(i), to);
        });
        gripped += keys.size();
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        Map<Integer, List<RouteOrderLabel>> shy = new LinkedHashMap<Integer, List<RouteOrderLabel>>();
        for (RouteOrderLabel label : all) {
            RouteOrderLabel grip = caught(label) ? catches.get(grip(label)) : null;
            double miss = grip == null ? 0.0 : grip.miss;
            if (miss <= config.miss) {
                out.add(label);
            } else {
                label.shy = true;
                label.miss = miss;
                shy.computeIfAbsent(label.ends ? -1 : label.surface, k -> new ArrayList<RouteOrderLabel>()).add(label);
            }
        }
        for (List<RouteOrderLabel> place : shy.values()) {
            place.sort(Comparator.comparingDouble(l -> l.miss));
            out.addAll(place.subList(0, Math.min(config.hard, place.size())));
        }
        return out;
    }

    private boolean known(RouteOrderLabel label) {
        return known != null && label.before.follows;
    }

    private static boolean caught(RouteOrderLabel label) {
        return label.leg.climb != null && label.leaves() + label.leg.climb.touch > label.before.tick;
    }

    private static List<Object> grip(RouteOrderLabel label) {
        PlanReach.Climb climb = label.leg.climb;
        return Arrays.<Object>asList(System.identityHashCode(label.before), label.run, climb.ladder, climb.enter, climb.touch, climb.presses, climb.height, label.leg.exit, label.leg.roof);
    }

    private void landInTurns(ForkJoinPool crew, List<RouteOrderLabel> now, List<List<RouteOrderLabel>> lands) {
        Map<List<Object>, List<Integer>> alike = new LinkedHashMap<List<Object>, List<Integer>>();
        for (int i = 0; i < now.size(); i++) {
            RouteOrderLabel label = now.get(i);
            if (label.shy) {
                continue;
            }
            alike.computeIfAbsent(config.sets ? towards(label) : Arrays.<Object>asList(System.identityHashCode(label.before), label.surface, label.ends, Math.round(label.bounce * SAME_BOUNCE), label.leg.climb != null), k -> new ArrayList<Integer>()).add(i);
        }
        for (List<Integer> group : alike.values()) {
            group.sort(Comparator.comparingInt((Integer i) -> config.sets ? 2 * now.get(i).run + plain(now.get(i)) + (now.get(i).leg.climb == null ? 0 : now.get(i).leg.climb.touch - now.get(i).leg.climb.enter) : hangs(now.get(i))).thenComparingInt(i -> i));
        }
        sooner.clear();
        int step = config.sets ? SETS_TURN : TURN;
        List<List<Integer>> open = new ArrayList<List<Integer>>(alike.values());
        for (int from = 0; !open.isEmpty(); from += step) {
            List<Integer> turn = new ArrayList<Integer>();
            for (List<Integer> group : open) {
                turn.addAll(group.subList(Math.min(from, group.size()), Math.min(from + step, group.size())));
            }
            run(crew, turn.size(), i -> land(now.get(turn.get(i)), lands.get(turn.get(i)), false));
            tried += turn.size();
            int next = from + step;
            for (int i = 0; config.sets && i < turn.size(); i++) {
                for (RouteOrderLabel label : lands.get(turn.get(i))) {
                    double[] far = label.ends ? null : sooner.computeIfAbsent(place(label), k -> filled(COMPASS.length));
                    for (int way = 0; far != null && way < far.length; way++) {
                        far[way] = Math.max(far[way], label.ahead[way]);
                    }
                }
            }
            open.removeIf(group -> group.size() <= next || config.sets && vain(group.subList(0, next), now) >= SETS_VAIN || !config.sets && landed(group.subList(0, next), lands) >= config.enough);
        }
    }

    private static final int SETS_TURN = Integer.getInteger("pkc.order.setsTurn", 2);
    private final Map<List<Object>, double[]> sooner = new HashMap<List<Object>, double[]>();

    private static final int SETS_VAIN = Integer.getInteger("pkc.order.setsVain", 8);

    private static int vain(List<Integer> group, List<RouteOrderLabel> now) {
        int out = 0;
        for (int i : group) {
            RouteOrderLabel label = now.get(i);
            out = label.vain ? out + 1 : label.gained ? 0 : out;
        }
        return out;
    }

    private static int landed(List<Integer> group, List<List<RouteOrderLabel>> lands) {
        int out = 0;
        for (int i : group) {
            out += lands.get(i).isEmpty() ? 0 : 1;
        }
        return out;
    }

    private static int hangs(RouteOrderLabel label) {
        PlanReach.Climb climb = label.leg.climb;
        return climb == null ? 0 : climb.release - climb.touch;
    }

    private List<Integer> hard(List<RouteOrderLabel> now, List<List<RouteOrderLabel>> lands, int tick) {
        Map<Integer, List<Integer>> missing = new LinkedHashMap<Integer, List<Integer>>();
        Set<Integer> reached = new HashSet<Integer>();
        for (int i = 0; i < now.size(); i++) {
            RouteOrderLabel label = now.get(i);
            int place = label.ends ? -1 : label.surface;
            if (!lands.get(i).isEmpty()) {
                reached.add(place);
            } else if (label.miss < HARD_FROM && tick <= stood.getOrDefault(place, tick) + config.late) {
                missing.computeIfAbsent(place, k -> new ArrayList<Integer>()).add(i);
            }
        }
        List<Integer> out = new ArrayList<Integer>();
        for (Map.Entry<Integer, List<Integer>> e : missing.entrySet()) {
            List<Integer> all = e.getValue();
            all.sort(Comparator.comparingDouble(i -> now.get(i).miss));
            out.addAll(reached.contains(e.getKey()) ? Collections.<Integer>emptyList() : all.subList(0, Math.min(config.hard, all.size())));
        }
        for (int place : reached) {
            stood.putIfAbsent(place, tick);
        }
        return out;
    }

    private static final double SETS_FAIR = Double.parseDouble(System.getProperty("pkc.order.setsFair", "0"));

    private static void fairly(List<RouteOrderLabel> all) {
        Map<List<Object>, Integer> before = new HashMap<List<Object>, Integer>();
        Map<RouteOrderLabel, Double> rank = new IdentityHashMap<RouteOrderLabel, Double>();
        all.sort(Comparator.comparingInt((RouteOrderLabel l) -> 2 * l.run + plain(l)));
        for (RouteOrderLabel label : all) {
            int taken = before.merge(Arrays.<Object>asList(label.before.node == null ? -1 : label.before.node.id, label.node == null ? -1 : label.node.id, Math.round(label.bounce * SAME_BOUNCE)), 1, Integer::sum) - 1;
            rank.put(label, label.ends ? 0.0 : label.left + SETS_FAIR * taken);
        }
        all.sort(Comparator.comparingDouble(rank::get));
    }

    private static final int SETS_SHARE = Integer.getInteger("pkc.order.setsShare", 0);

    private List<RouteOrderLabel> shared(List<RouteOrderLabel> all) {
        if (SETS_SHARE < 2) {
            return all.subList(0, config.most);
        }
        Map<Long, Integer> taken = new HashMap<Long, Integer>();
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        List<RouteOrderLabel> later = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel label : all) {
            boolean first = taken.merge((long) label.before.surface << 32 | label.surface & 0xffffffffL, 1, Integer::sum) <= config.most / SETS_SHARE;
            (first && out.size() < config.most ? out : later).add(label);
        }
        for (int i = 0; out.size() < config.most; i++) {
            out.add(later.get(i));
        }
        return out;
    }

    private void step(ForkJoinPool crew, int tick) {
        int known = config.shortest.getAsInt();
        config.target = known > 0 ? Math.min(config.target, known - 1 + config.spare) : config.target;
        long t0 = System.nanoTime();
        int before = landed;
        List<RouteOrderLabel> all = waited(open.set(tick, null));
        made += all.size();
        all.removeIf(this::late);
        int limit = limit(tick);
        all.removeIf(label -> !label.ends && label.tick + label.left > limit);
        all = config.sets ? fresh(all) : caught(crew, all);
        if (all.size() > config.most) {
            if (config.sets && SETS_FAIR > 0.0) {
                fairly(all);
            } else {
                all.sort(Comparator.comparingDouble(l -> l.ends ? 0.0 : l.left));
            }
            int listed = all.size();
            all = config.sets ? shared(all) : all.subList(0, config.most);
            cut += listed - all.size();
        }
        List<RouteOrderLabel> now = all;
        List<List<RouteOrderLabel>> lands = new ArrayList<List<RouteOrderLabel>>();
        for (int i = 0; i < now.size(); i++) {
            lands.add(new ArrayList<RouteOrderLabel>());
        }
        landInTurns(crew, now, lands);
        for (RouteOrderLabel label = waiting.poll(); label != null; label = waiting.poll()) {
            if (label.tick < open.size()) {
                open.get(label.tick).add(label);
            }
        }
        List<Integer> hard = config.sets ? Collections.<Integer>emptyList() : hard(now, lands, tick);
        run(crew, hard.size(), i -> land(now.get(hard.get(i)), lands.get(hard.get(i)), true));
        Map<List<Object>, List<RouteOrderLabel>> places = new LinkedHashMap<List<Object>, List<RouteOrderLabel>>();
        for (int i = 0; i < now.size(); i++) {
            if (now.get(i).ends && lands.get(i).isEmpty()) {
                nearly.merge(order(now.get(i)), now.get(i), (a, b) -> b.miss < a.miss ? b : a);
                if (config.note != null) {
                    config.note.accept(String.format(Locale.ROOT, "ENDS %d miss %.4f%s %s", now.get(i).tick, Math.sqrt(now.get(i).miss), ticks(now.get(i)), order(now.get(i))));
                }
            }
        }
        for (List<RouteOrderLabel> found : lands) {
            landed += found.isEmpty() ? 0 : 1;
            for (RouteOrderLabel label : found) {
                held(label);
                if (label.ends) {
                    ends.add(label);
                    config.target = route == null ? config.target : Math.min(config.target, label.tick - 1);
                } else {
                    places.computeIfAbsent(place(label), k -> new ArrayList<RouteOrderLabel>()).add(label);
                }
            }
        }
        Set<RouteOrderLabel> next = new LinkedHashSet<RouteOrderLabel>();
        for (Map.Entry<List<Object>, List<RouteOrderLabel>> e : places.entrySet()) {
            int ways = config.sets ? COMPASS.length : wishes(e.getValue().get(0).node).length;
            double[] reached = ahead.computeIfAbsent(e.getKey(), k -> filled(ways));
            for (RouteOrderLabel label : e.getValue()) {
                if (label.follows) {
                    next.add(label);
                }
            }
            for (int way = 0; way < ways; way++) {
                keep(e.getValue(), way, reached, next);
            }
        }
        if (config.sets) {
            next.forEach(label -> firsts.merge(label.surface, tick, Math::min));
            all.forEach(label -> asks.merge(label.surface, tick, Math::min));
            places.values().forEach(some -> firstLands.merge(some.get(0).surface, tick, Math::min));
            tires(now, lands, next);
        }
        List<RouteOrderLabel> rest = new ArrayList<RouteOrderLabel>();
        for (Map.Entry<List<Object>, List<RouteOrderLabel>> e : places.entrySet()) {
            int first = seen.computeIfAbsent(e.getKey(), k -> tick);
            int taken = 0;
            for (RouteOrderLabel label : e.getValue()) {
                boolean fresh = tick <= first + config.late && taken < config.width && !next.contains(label);
                for (RouteOrderLabel other : next) {
                    fresh &= other.node != label.node || other.differs(label) > SAME_STATE;
                }
                for (RouteOrderLabel other : rest) {
                    fresh &= other.node != label.node || other.differs(label) > SAME_STATE;
                }
                if (fresh) {
                    rest.add(label);
                    taken++;
                }
            }
        }
        rest.sort(Comparator.comparingDouble(l -> tick - seen.get(place(l)) + l.left));
        for (int i = 0; i < rest.size() && next.size() < config.fill; i++) {
            next.add(rest.get(i));
        }
        kept += next.size();
        if (route != null) {
            join(crew, next, SPARE, false);
        }
        if (config.sets) {
            List<RouteOrderLabel> taken = new ArrayList<RouteOrderLabel>(next);
            run(crew, taken.size(), i -> fills(taken.get(i)));
        }
        long t1 = System.nanoTime();
        next.forEach(label -> fronts.merge(tick, tick + label.left, Math::min));
        int whole = config.target;
        config.target = limit(tick);
        grow(crew, new ArrayList<RouteOrderLabel>(next));
        config.target = whole;
        for (RouteOrderLabel label : next) {
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "    %s at %.2f %.2f v %.3f %.3f bounce %.2f ahead %.2f left %.0f from %s", chain.name(label.node), label.x[tick], label.z[tick], label.moveX, label.moveZ, label.bounce, label.ahead[0], label.left, ticks(label)));
            }
        }
        RouteOrderLabel near = null;
        for (int i = 0; i < now.size(); i++) {
            near = lands.get(i).isEmpty() && (near == null || now.get(i).miss < near.miss) ? now.get(i) : near;
        }
        if (near != null) {
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "    misses by %.3f: %s from%s", Math.sqrt(near.miss), chain.name(near.node), ticks(near)));
            }
            if (tick == SHOWN) {
                RouteOrderFlight flight = flights.peek();
                flight.solve(near, config.hops, wishes(near.node)[0][0], wishes(near.node)[0][1], null, 1.0e9);
                if (config.note != null) {
                    config.note.accept(flight.text());
                }
            }
        }
        if (!all.isEmpty()) {
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "%d: %d tried in %.2f s, %d land, %d kept, %d ends, leaving %.2f s", tick, all.size(), (t1 - t0) / 1.0e9, landed - before, next.size(), ends.size(), (System.nanoTime() - t1) / 1.0e9));
            }
        }
    }

    private static List<Object> key(int ladder, double height) {
        return Arrays.<Object>asList(ladder, Math.round(height * SAME_GRIP));
    }

    private static boolean late(Map<List<Object>, Integer> since, List<Object> key, int tick) {
        Integer first = since.get(key);
        return first != null && first + TOUCHES <= tick;
    }

    private boolean late(RouteOrderLabel label) {
        PlanReach.Climb climb = label.leg.climb;
        return climb != null && !label.follows() && label.drop != null && (late(held, key(climb.ladder, PlanReach.height(climb.height, map)), label.leaves() + climb.touch) || late(dropped, label.drop, label.leaves() + climb.release));
    }

    private void held(RouteOrderLabel label) {
        PlanReach.Climb climb = label.leg.climb;
        if (climb != null && label.drop != null) {
            held.merge(key(climb.ladder, PlanReach.height(climb.height, map)), label.leaves() + climb.touch, Math::min);
            dropped.merge(label.drop, label.leaves() + climb.release, Math::min);
        }
    }

    private static double outside(double at, int block) {
        return at < block ? block - at : Math.min(0.0, block + 1.0 - at);
    }

    private double rest(int ladder, double height) {
        long rung = (long) Math.floor(height * RUNG);
        double best = Double.POSITIVE_INFINITY;
        double[] known = rungs[ladder];
        for (long at = rung - 1; at <= rung + 1; at++) {
            int i = rung(ladder, at);
            best = known != null && i >= 0 && i < known.length ? Math.min(best, known[i]) : best;
        }
        return best;
    }

    private int rung(int ladder, long at) {
        return (int) (at - Math.round(map.ladders[ladder].low * RUNG)) + RUNGS_BELOW;
    }

    private void rung(int ladder, long at, double left) {
        if (rungs[ladder] == null) {
            rungs[ladder] = new double[(int) Math.round((map.ladders[ladder].high - map.ladders[ladder].low) * RUNG) + 2 * RUNGS_BELOW];
            Arrays.fill(rungs[ladder], Double.POSITIVE_INFINITY);
        }
        int i = rung(ladder, at);
        if (i >= 0 && i < rungs[ladder].length) {
            rungs[ladder][i] = left;
        }
    }

    private static final class Onward {
        final PlanReach.Leg leg;
        final int surface;
        final int ticks;
        final PlanCells cells;
        final double bounce;

        Onward(PlanReach.Leg leg, int surface, int ticks, PlanCells cells, double bounce) {
            this.leg = leg;
            this.surface = surface;
            this.ticks = ticks;
            this.cells = cells;
            this.bounce = bounce;
        }
    }

    private static final class Fall {
        final PlanReach.Leg leg;
        final int surface;
        final int ticks;
        final PlanCells cells;
        final double bounce;
        final int first;
        final int brushes;

        private Fall(PlanReach.Leg leg, int surface, int ticks, PlanCells cells, double bounce, int first, int brushes) {
            this.first = first;
            this.brushes = brushes;
            this.leg = leg;
            this.surface = surface;
            this.ticks = ticks;
            this.cells = cells;
            this.bounce = bounce;
        }
    }

    private List<Fall> fallAround(PlanReach.Leg leg, int ladder, double height, double motion) {
        Map<List<Object>, Fall> out = new LinkedHashMap<List<Object>, Fall>();
        double middle = Math.round(height * SAME_FALL) / SAME_FALL;
        for (int part = -1; part <= 1; part++) {
            for (Fall fall : fall(leg, ladder, middle + 0.5 * part / SAME_FALL, motion)) {
                out.putIfAbsent(Arrays.<Object>asList(fall.surface, fall.ticks, fall.first, fall.brushes, fall.leg.bumped(), fall.leg.floor), fall);
            }
        }
        return new ArrayList<Fall>(out.values());
    }

    private boolean meets(Fall fall, double height, double motion) {
        if (fall.leg.bumped() || fall.leg.floor != PlanMap.NONE) {
            return true;
        }
        double y = height;
        double vy = motion;
        double before = y;
        for (int t = 0; t < fall.ticks; t++) {
            double move = PlanReach.settled(vy);
            move = t >= fall.first && t < fall.first + fall.brushes ? -PlanReach.SLIDE : move;
            before = y;
            y += move;
            vy = PlanReach.falling(move);
        }
        double top = map.surfaces[fall.surface].height;
        return before >= top - PlanReach.SAME && y <= top + PlanReach.SAME && y < before;
    }

    private List<Fall> fall(PlanReach.Leg leg, int ladder, double height, double motion) {
        List<Fall> out = new ArrayList<Fall>();
        PlanCells strip = map.strip(ladder, height);
        fall(leg, strip, height, motion, 0, 0, 0, out);
        PlanReach reach = new PlanReach(map, null, false);
        PlanCells inside = strip == null ? null : reach.within(reach.moved(strip, 1.0, PlanReach.SLIDE, height), map.columns[ladder]);
        double y = height;
        double vy = motion;
        int first = 0;
        int brushes = 0;
        for (int t = 0; t < FALLS && inside != null && map.ladders[ladder].spans(y); t++) {
            double move = PlanReach.settled(vy);
            if (move < -PlanReach.SLIDE) {
                first = brushes == 0 ? t : first;
                brushes++;
                move = -PlanReach.SLIDE;
            }
            y += move;
            vy = PlanReach.falling(move);
            if (brushes > 0) {
                fall(leg, inside, y, vy, t + 1, first, brushes, out);
            }
        }
        reach.idle();
        return out;
    }

    private void fall(PlanReach.Leg leg, PlanCells cells, double height, double motion, int after, int first, int brushes, List<Fall> out) {
        PlanReach reach = new PlanReach(map, new PlanReach.Landings() {
            @Override
            public boolean wants(int contact, int tick) {
                return contact >= 0 && least[contact] < Double.POSITIVE_INFINITY;
            }

            @Override
            public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
                return false;
            }

            @Override
            public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
                out.add(new Fall(leg, surface, after + tick, cells, bounce, first, brushes));
            }
        }, false);
        reach.fly(leg, cells, 0, height, motion, 0.0, FALLS);
        reach.idle();
    }

    interface Piece {
        void at(int i);
    }

    static void run(ForkJoinPool crew, int pieces, Piece piece) {
        crew.submit(() -> IntStream.range(0, pieces).parallel().forEach(i -> {
            RunGroup.check();
            piece.at(i);
        })).join();
    }

    private static List<RouteOrderLabel> waited(List<Object> all) {
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>(all.size());
        for (Object one : all) {
            out.add(one instanceof Offer ? ((Offer) one).label() : (RouteOrderLabel) one);
        }
        return out;
    }

    private void grow(ForkJoinPool crew, List<RouteOrderLabel> from) {
        List<Leaving> found = new ArrayList<Leaving>();
        for (RouteOrderLabel label : from) {
            Leaving leaving = new Leaving(label);
            leaving.waits = new ArrayList<Object>();
            found.add(leaving);
        }
        run(crew, found.size(), i -> found.get(i).go());
        for (Leaving leaving : found) {
            for (Object one : leaving.waits) {
                int tick = one instanceof Offer ? ((Offer) one).tick() : ((RouteOrderLabel) one).tick;
                if (tick < open.size()) {
                    open.get(tick).add(one);
                }
            }
            leaving.odd.forEach((k, v) -> skipped.merge(k, v, Integer::sum));
        }
    }

    private static double[] filled(int n) {
        double[] out = new double[n];
        Arrays.fill(out, Double.NEGATIVE_INFINITY);
        return out;
    }

    private void keep(List<RouteOrderLabel> found, int way, double[] reached, Set<RouteOrderLabel> next) {
        found.sort(Comparator.comparingDouble(l -> -l.ahead[way]));
        double before = reached[way];
        double last = Double.POSITIVE_INFINITY;
        int taken = 0;
        for (RouteOrderLabel label : found) {
            if (label.ahead[way] <= before + (config.sets ? SETS_AHEAD : SAME_AHEAD) || taken == (config.sets ? SETS_WIDTH : config.width)) {
                break;
            }
            if (last - label.ahead[way] >= (config.sets ? SETS_AHEAD : SAME_AHEAD)) {
                last = label.ahead[way];
                taken++;
                next.add(label);
            }
        }
        reached[way] = Math.max(before, found.get(0).ahead[way]);
    }

    private double[][] wishes(RouteChainMap.Node node) {
        return wishes.computeIfAbsent(node, this::directions);
    }

    private double[][] directions(RouteChainMap.Node node) {
        List<RouteChainMap.Hop> hops = new ArrayList<RouteChainMap.Hop>(node.hops.values());
        hops.removeIf(hop -> hop.to == node || hop.ticks + left(hop.to) > left(node) + config.detour);
        hops.sort(Comparator.comparingDouble((RouteChainMap.Hop hop) -> hop.ticks + left(hop.to)).thenComparingInt(hop -> hop.to.id));
        List<double[]> out = new ArrayList<double[]>();
        for (RouteChainMap.Hop hop : hops) {
            double dx = hop.to.x - node.x;
            double dz = hop.to.z - node.z;
            double away = Far.of(dx, dz);
            boolean fresh = away > 1.0e-9 && out.size() < config.wishes;
            for (double[] known : out) {
                fresh &= (known[0] * dx + known[1] * dz) / away < SAME_WAY;
            }
            if (fresh) {
                out.add(new double[]{dx / away, dz / away});
            }
        }
        return out.isEmpty() ? new double[][]{{0.0, 0.0}} : out.toArray(new double[0][]);
    }

    static final boolean SETS = Boolean.getBoolean("pkc.order.sets");
    private static final int SETS_CHECK = Integer.getInteger("pkc.order.setsCheck", 0);
    private static final double SETS_NEAR = Double.parseDouble(System.getProperty("pkc.order.setsNear", "0.3"));
    private static final int SETS_MOST = Integer.getInteger("pkc.order.setsMost", 16);
    private static final double SETS_APART = Double.parseDouble(System.getProperty("pkc.order.setsApart", "0.01"));
    private static final int[] SETS_DEEPER = {3, 6, 12};
    private static final double[][] COMPASS = {{1.0, 0.0}, {0.0, 1.0}, {-1.0, 0.0}, {0.0, -1.0}, {0.7071, 0.7071}, {-0.7071, 0.7071}, {-0.7071, -0.7071}, {0.7071, -0.7071}};
    final java.util.concurrent.atomic.AtomicLongArray setsTold = new java.util.concurrent.atomic.AtomicLongArray(64);

    private void count(int at, long much) {
        setsTold.addAndGet(at, much);
    }

    String setsTold() {
        long[] s = RouteOrderDual.SPENT;
        System.out.println(String.format(Locale.ROOT, "SPENT loosely %.2f further %.2f gains %.2f known %.2f compass %.2f fans %.2f", setsTold.get(50) / 1.0e9, setsTold.get(51) / 1.0e9, setsTold.get(52) / 1.0e9, setsTold.get(53) / 1.0e9, setsTold.get(54) / 1.0e9, setsTold.get(55) / 1.0e9));
        System.out.println(String.format(Locale.ROOT, "SPENT newton %.2f s in %d of %.1f rows, value %.2f s in %d, lay %.2f s, choose %.2f s, slowly %.2f s in %d of %.1f ticks, opens %.2f s in %d", s[0] / 1.0e9, s[2], (double) s[1] / s[2], s[3] / 1.0e9, s[4], s[6] / 1.0e9, s[7] / 1.0e9, s[8] / 1.0e9, s[9], (double) s[10] / s[9], s[11] / 1.0e9, s[12]));
        long lays = 0L;
        for (RouteOrderFlight flight : flights) {
            lays += flight.lays;
        }
        return String.format(Locale.ROOT, "SETS land %.2f s asked %d unreachable %d loose %d no way %d lands %d (%d for nothing) no gain %d refused before %d | pulled %d further %d lands %d | compass %d bends %d lays %d | whole refused " + setsTold.get(24) + " waits " + setsTold.get(25) + " ends asked %d, stage refused %d, whole %d of %d | check: both %d, stage only %d, whole only %d, none %d | shelves %d with %d in %.2f s",
                setsTold.get(8) / 1.0e9, setsTold.get(0), setsTold.get(1), setsTold.get(2), setsTold.get(3), setsTold.get(4), setsTold.get(14), setsTold.get(9), setsTold.get(10), setsTold.get(11), setsTold.get(12), setsTold.get(13), setsTold.get(6), setsTold.get(7), lays,
                setsTold.get(20), setsTold.get(21), setsTold.get(23), setsTold.get(22), setsTold.get(30), setsTold.get(31), setsTold.get(32), setsTold.get(33), setsTold.get(40), setsTold.get(41), setsTold.get(42) / 1.0e9);
    }

    private void check(RouteOrderLabel label, boolean stage, double wishX, double wishZ) {
        long number = setsTold.incrementAndGet(34);
        if (SETS_CHECK <= 0 || number % SETS_CHECK != 0 || label.chain().size() < 3) {
            return;
        }
        RouteOrderFlight flight = new RouteOrderFlight(scene, longest);
        flight.hard = false;
        flight.firms = false;
        RouteOrderLabel to = bare(label);
        boolean whole = flight.solve(to, Integer.MAX_VALUE, wishX, wishZ, null, config.miss);
        count(whole ? stage ? 30 : 32 : stage ? 31 : 33, 1L);
        String gap = "";
        if (whole && !stage && SETS_WHY) {
            double[] state = flight.before();
            double[][] had = label.before.hull;
            double most = 0.0;
            for (double[] way : COMPASS) {
                double best = Double.NEGATIVE_INFINITY;
                for (double[] at : had) {
                    best = Math.max(best, reaches(at, way));
                }
                most = Math.max(most, reaches(state, way) - best);
            }
            RouteOrderLabel one = bare(label);
            String sides = flight.told();
            label.before.hull = new double[][]{state};
            boolean point = flight.solve(one, 1, wishX, wishZ, null, config.miss);
            label.before.hull = had;
            gap = String.format(Locale.ROOT, " outside %.3f from there %s %.4f hull %d turns %d at %s%n   WHOLE %s%n   POINT %s", most, point, Math.sqrt(one.miss), had.length, label.before.turns.size(), Arrays.toString(state), sides, flight.told());
        }
        if (whole != stage && config.note != null) {
            config.note.accept(String.format(Locale.ROOT, "CHECK hops %d stage %s %.4f whole %.4f%s%s", label.chain().size(), stage, Math.sqrt(label.miss), Math.sqrt(to.miss), ticks(label), gap));
        }
    }

    private void lands(RouteOrderLabel label, List<RouteOrderLabel> out, RouteOrderFlight flight) {
        flight.hard = false;
        flight.firms = false;
        long t0 = System.nanoTime();
        double[] wish = label.ends ? new double[2] : wishes(label.node)[0];
        List<double[]> rects = label.ends ? goalRects() : null;
        if (label.ends) {
            count(20, 1L);
            if (!flight.opens(label, 1, rects) || flight.loosely(0.0, 0.0, config.miss) > config.miss || flight.through(null, 0.0, 0.0, config.miss) > config.miss) {
                count(21, 1L);
                return;
            }
            label.path = flight.path(0);
            label.lanes = flight.laid();
            count(22, 1L);
            flight.firms = true;
            if (flight.along(label, Integer.MAX_VALUE, rects, config.miss)) {
                label.flown = flight.path(0);
                count(23, 1L);
                out.add(label);
            }
            if (config.note != null && label.miss > config.miss && setsTold.get(22) < 6) {
                StringBuilder each = new StringBuilder("PARTS");
                for (RouteOrderLabel at : label.chain()) {
                    if (at != label) {
                        RouteOrderLabel copy = bare(at);
                        copy.path = at.path;
                        copy.lanes = at.lanes;
                        flight.along(copy, Integer.MAX_VALUE, null, config.miss);
                        each.append(String.format(Locale.ROOT, " %d %.5f", at.tick, Math.sqrt(copy.miss)));
                        if (copy.miss > config.miss) {
                            for (int t = 0; t < at.path.length; t++) {
                                each.append(String.format(Locale.ROOT, "%n   stage %d at %.3f %.3f lanes", at.before.tick + t, at.path[t][0], at.path[t][1]));
                                for (int side = 0; side < 4; side++) {
                                    each.append(String.format(Locale.ROOT, " %.3f", at.lanes[4 * t + side]));
                                }
                            }
                            each.append(Arrays.deepToString(at.before.hull)).append(flight.joined);
                            break;
                        }
                    }
                }
                config.note.accept(each.toString());
            }
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "GOAL %d miss %.5f %s%s", label.tick, Math.sqrt(label.miss), flight.broken(), ticks(label)));
            }
            return;
        }
        Ways book = ways.computeIfAbsent(way(label), key -> new Ways());
        List<RouteOrderLabel> found = new ArrayList<RouteOrderLabel>();
        stages(label, flight, wish, book, found);
        shows(label, flight, found);
        count(8, System.nanoTime() - t0);
        check(label, !found.isEmpty(), wish[0], wish[1]);
        for (RouteOrderLabel way : found) {
            if (SETS_WHOLE && !flight.along(bare(way, way.path, way.lanes), SETS_CHECKED, null, config.miss)) {
                count(24, 1L);
                waits(label, flight, wish);
                continue;
            }
            told(way);
            out.add(way);
        }
    }

    private final Map<Integer, Integer> firsts = new HashMap<Integer, Integer>();
    private final Map<Integer, Integer> firstLands = new HashMap<Integer, Integer>();
    private final Map<Integer, Integer> asks = new HashMap<Integer, Integer>();

    private final Map<Integer, String> closest = new ConcurrentHashMap<Integer, String>();
    private final Map<Integer, Double> closeness = new ConcurrentHashMap<Integer, Double>();

    private static final String SETS_SHOW = System.getProperty("pkc.order.setsShow", "");

    private void shows(RouteOrderLabel label, RouteOrderFlight flight, List<RouteOrderLabel> found) {
        PlanReach.Climb climb = label.leg.climb;
        String own = label.before.surface + "," + label.before.tick + "," + label.surface + "," + (climb == null ? label.tick : label.leaves() + climb.touch);
        if (!SETS_SHOW.isEmpty() && own.matches(SETS_SHOW)) {
            System.out.println(String.format(Locale.ROOT, "SHOW %s%s miss %.4f found %d vain %s refused %d asked %d %s", own, ticks(label), Math.sqrt(label.miss), found.size(), label.vain, ways.get(way(label)).refused.get(), ways.get(way(label)).asked.get(), flight.text()));
            found.forEach(way -> System.out.println("  HULL " + Arrays.deepToString(way.hull)));
        }
    }

    private void misses(RouteOrderLabel label, String how, double miss, RouteOrderFlight flight) {
        if (known != null && !label.ends && miss < closeness.getOrDefault(label.surface, Double.POSITIVE_INFINITY)) {
            closeness.put(label.surface, miss);
            closest.put(label.surface, String.format(Locale.ROOT, "%s %.4f tick %d%s from %s %s", how, Math.sqrt(miss), label.tick, ticks(label), Arrays.toString(label.before.hull == null ? null : label.before.hull[0]), flight.text()));
        }
    }

    String compared(double[][] real) {
        StringBuilder out = new StringBuilder("REAL tick surface place, soonest asked, lands, kept");
        int last = -2;
        for (int t = 0; t < real.length; t++) {
            if (real[t][3] == 0.0) {
                last = t < 2 || real[t - 1][3] == 0.0 ? -2 : last;
                continue;
            }
            for (int i = 0; i < map.surfaces.length; i++) {
                boolean on = false;
                for (double[] r : map.surfaces[i].rects) {
                    on |= Math.abs(map.surfaces[i].height - real[t][1]) < 1.0e-6 && real[t][0] > r[0] - 1.0e-6 && real[t][0] < r[1] + 1.0e-6 && real[t][2] > r[2] - 1.0e-6 && real[t][2] < r[3] + 1.0e-6;
                }
                if (on && i != last) {
                    last = i;
                    String near = closest.get(i);
                    out.append(String.format(Locale.ROOT, "%n  REAL %d s%d %.2f %.2f %.2f bouncy %s least %.0f | %s %s %s", t, i, real[t][0], real[t][1], real[t][2], map.surfaces[i].bouncy, least[i], asks.get(i), firstLands.get(i), firsts.get(i)));
                    out.append(firstLands.get(i) == null || firstLands.get(i) > t ? "\n      " + near : "");
                    break;
                }
            }
        }
        return out.toString();
    }

    private static final int SETS_CHECKED = Integer.getInteger("pkc.order.setsChecked", Integer.MAX_VALUE);
    private static final double SETS_AHEAD = Double.parseDouble(System.getProperty("pkc.order.setsAhead", "0.05"));
    private static final int SETS_WIDTH = Integer.getInteger("pkc.order.setsWidth", 1);
    private static final int SETS_TIRED = Integer.getInteger("pkc.order.setsTired", 3);
    private static final int SETS_RESTS = Integer.getInteger("pkc.order.setsRests", 8);
    private final Map<List<Object>, Integer> rests = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> tired = new HashMap<List<Object>, Integer>();

    private static List<Object> onto(RouteOrderLabel label) {
        return Arrays.<Object>asList(label.surface, Math.round(label.bounce * SAME_BOUNCE));
    }

    private static final boolean SETS_TILES = !"false".equals(System.getProperty("pkc.order.setsTiles"));

    private static List<Object> towards(RouteOrderLabel label) {
        return SETS_TILES && label.before.surface == label.surface ? Arrays.<Object>asList(label.surface, Math.round(label.bounce * SAME_BOUNCE), label.before.node == null ? -1 : label.before.node.id, label.node == null ? -1 : label.node.id) : onto(label);
    }

    private List<RouteOrderLabel> fresh(List<RouteOrderLabel> all) {
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel label : all) {
            List<Object> onto = towards(label);
            if (!label.ends && tired.getOrDefault(onto, 0) >= SETS_TIRED) {
                if (label.tick < rests.computeIfAbsent(onto, k -> label.tick + SETS_RESTS)) {
                    continue;
                }
                rests.remove(onto);
                tired.put(onto, SETS_TIRED - 1);
            }
            out.add(label);
        }
        return out;
    }

    private void tires(List<RouteOrderLabel> asked, List<List<RouteOrderLabel>> lands, Set<RouteOrderLabel> next) {
        Map<List<Object>, Boolean> gains = new HashMap<List<Object>, Boolean>();
        for (int i = 0; i < asked.size(); i++) {
            if (asked.get(i).vain) {
                gains.merge(towards(asked.get(i)), false, Boolean::logicalOr);
            }
            for (RouteOrderLabel label : lands.get(i)) {
                gains.merge(towards(asked.get(i)), next.contains(label), Boolean::logicalOr);
            }
        }
        for (Map.Entry<List<Object>, Boolean> e : gains.entrySet()) {
            if (e.getValue()) {
                tired.remove(e.getKey());
            } else {
                tired.merge(e.getKey(), 1, Integer::sum);
            }
        }
    }

    private void stages(RouteOrderLabel label, RouteOrderFlight flight, double[] wish, Ways book, List<RouteOrderLabel> found) {
        count(0, 1L);
        if (!flight.opens(label, 1, null)) {
            count(1, 1L);
            misses(label, "unreachable", 1.0e6, flight);
            return;
        }
        long[] t = {System.nanoTime()};
        double loose = flight.loosely(wish[0], wish[1], SETS_MISS);
        spent(50, t);
        for (int i = 0; i < SETS_ASKED && loose > SETS_MISS && loose < SETS_CLOSE * SETS_CLOSE && label.before.lanes != null; i++) {
            count(11, 1L);
            if (!further(label.before, flight.startPull().clone(), SETS_DEEP)) {
                break;
            }
            count(12, 1L);
            loose = flight.restarted(wish[0], wish[1], SETS_MISS);
            count(13, loose > SETS_MISS ? 0L : 1L);
        }
        label.miss = loose;
        spent(51, t);
        if (loose > SETS_MISS) {
            count(2, 1L);
            misses(label, "loose", loose, flight);
            return;
        }
        double[][] first = flight.path(0);
        if (book.shut(label.tick)) {
            count(10, 1L);
            return;
        }
        boolean[] gains = new boolean[COMPASS.length];
        double[] could = new double[COMPASS.length];
        boolean gaining = gains(label, flight, gains, could, book.gaps());
        double[] got = filled(COMPASS.length);
        spent(52, t);
        if (!gaining) {
            label.vain = true;
            count(9, 1L);
            return;
        }
        Set<Long> seen = new HashSet<Long>();
        List<double[][]> known = book.known();
        double least = Double.POSITIVE_INFINITY;
        for (double[][] path : known) {
            double miss = flight.through(flight.guess(label, path), wish[0], wish[1], SETS_KNOWN, SETS_MISS);
            least = Math.min(least, miss);
            if (miss <= SETS_MISS && seen.add(flight.way())) {
                fanned(bare(label), flight, gains, got, found);
            }
        }
        boolean asks = book.asked.get() < SETS_ASKS;
        int blind = 0;
        boolean news = false;
        if (found.isEmpty() && (known.isEmpty() || asks)) {
            double miss = flight.through(first, wish[0], wish[1], SETS_MISS);
            least = Math.min(least, miss);
            if (miss <= SETS_MISS && seen.add(flight.way())) {
                fanned(bare(label), flight, gains, got, found);
                book.add(flight.path(0), label.run);
            }
        }
        label.miss = Math.max(label.miss, least);
        spent(53, t);
        for (int i = 0; i < COMPASS.length && asks && found.size() < SETS_BENDS && (!found.isEmpty() || blind < SETS_BLIND); i++) {
            double[] way = COMPASS[i];
            double most = Double.NEGATIVE_INFINITY;
            for (RouteOrderLabel other : found) {
                for (double[] at : other.hull) {
                    most = Math.max(most, reaches(at, way));
                }
            }
            if (!gains[i] || could[i] <= most + SETS_BETTER || flight.loosely(way[0], way[1], SETS_MISS) > SETS_MISS) {
                continue;
            }
            count(6, 1L);
            blind++;
            if (flight.through(null, way[0], way[1], SETS_MISS) > SETS_MISS) {
                continue;
            }
            flight.eases(way[0], way[1], could[i] - SETS_BETTER, SETS_MISS);
            if (reaches(flight.last(), way) > most + SETS_BETTER && seen.add(flight.way())) {
                count(7, 1L);
                news = true;
                fanned(bare(label), flight, gains, got, found);
                book.add(flight.path(0), label.run);
            }
        }
        spent(54, t);
        book.learns(could, got);
        label.vain = found.isEmpty() && label.miss <= SETS_MISS;
        label.gained = !found.isEmpty();
        if (asks) {
            book.asked.addAndGet(news && SETS_RESETS ? -book.asked.get() : 1);
        }
        count(found.isEmpty() ? 3 : 4, 1L);
        if (found.isEmpty()) {
            if (!label.vain) {
                book.fails(label.tick, least);
            }
            misses(label, label.vain ? "vain" : "no way", least, flight);
        }
    }

    private static final int SETS_LATER = Integer.getInteger("pkc.order.setsLater", 3);
    private static final int SETS_BACK = 3;
    private final java.util.Queue<RouteOrderLabel> waiting = new java.util.concurrent.ConcurrentLinkedQueue<RouteOrderLabel>();

    private void waits(RouteOrderLabel label, RouteOrderFlight flight, double[] wish) {
        List<RouteOrderLabel> chain = label.chain();
        int last = chain.size() - 1;
        int first = last - 1;
        while (first >= 0 && !stands(chain.get(first).before)) {
            first--;
        }
        if (label.late >= SETS_LATER || first < 0 || last - first > SETS_BACK || label.tick + 1 + label.left > config.target) {
            return;
        }
        RouteOrderLabel from = chain.get(first).before;
        for (int i = first; i <= last; i++) {
            RouteOrderLabel was = chain.get(i);
            RouteOrderLabel to = new RouteOrderLabel(from, was.surface, was.tick + 1, was.run + (i == first ? 1 : 0), was.leg, was.cells, was.bounce, false);
            to.node = was.node;
            to.left = was.left;
            to.drop = was.drop;
            to.late = label.late + 1;
            if (i == last) {
                count(25, 1L);
                waiting.add(to);
                return;
            }
            if (!flight.opens(to, 1, null) || flight.through(flight.guess(to, was.path), wish[0], wish[1], SETS_MISS) > SETS_MISS) {
                return;
            }
            all(to, flight);
            told(to);
            from = to;
        }
    }

    private boolean stands(RouteOrderLabel at) {
        return at.before != null && at.hull != null && at.surface >= 0 && at.bounce <= 0.0 && !at.hangs && !map.surfaces[at.surface].bouncy;
    }

    private void all(RouteOrderLabel label, RouteOrderFlight flight) {
        label.path = flight.path(0);
        label.lanes = flight.laid();
        label.miss = 0.0;
        label.hull = new double[][]{flight.last()};
        flight.keeps(label);
        for (double[] way : COMPASS) {
            if (flight.onward(way[0], way[1], SETS_MISS) <= SETS_MISS) {
                label.teach(flight.last(), SETS_APART, SETS_MOST);
            }
        }
    }

    private void spent(int at, long[] since) {
        long now = System.nanoTime();
        count(at, now - since[0]);
        since[0] = now;
    }

    private static final int SETS_ASKED = Integer.getInteger("pkc.order.setsAsked", 5);
    private static final int SETS_DEEP = Integer.getInteger("pkc.order.setsDeep", 3);
    private static final int SETS_FULL = 48;
    private static final double SETS_CLOSE = Double.parseDouble(System.getProperty("pkc.order.setsClose", "0.3"));
    private static final double SETS_MORE = 0.002;

    private boolean further(RouteOrderLabel to, double[] pull, int deep) {
        RouteOrderFlight known = flights.poll();
        RouteOrderFlight flight = known == null ? new RouteOrderFlight(scene, longest) : known;
        try {
            double much = Far.of(Far.of(pull[0], pull[1]), Far.of(pull[2], pull[3]) / RouteOrderFlight.AHEAD);
            for (int i = 0; i < 2; i++) {
                double[] state = flight.furthest(bare(to, to.path, to.lanes), pull, SETS_MISS);
                if (state == null) {
                    return false;
                }
                double most = Double.NEGATIVE_INFINITY;
                for (double[] at : to.hull) {
                    most = Math.max(most, worth(pull, at));
                }
                if (worth(pull, state) > most + SETS_MORE * much) {
                    return to.teach(state, 0.0, SETS_FULL);
                }
                if (i > 0 || deep == 0 || to.before.lanes == null || !further(to.before, flight.startPull().clone(), deep - 1)) {
                    return false;
                }
            }
            return false;
        } finally {
            flights.add(flight);
        }
    }

    private static double worth(double[] pull, double[] at) {
        return pull[0] * at[0] + pull[1] * at[1] + pull[2] * at[2] + pull[3] * at[3];
    }

    private static RouteOrderLabel bare(RouteOrderLabel label, double[][] path, double[] lanes) {
        RouteOrderLabel out = bare(label);
        out.path = path;
        out.lanes = lanes;
        return out;
    }

    private static final int SETS_FAILS = Integer.getInteger("pkc.order.setsFails", 4);

    private static final double SETS_TRUST = Double.parseDouble(System.getProperty("pkc.order.setsTrust", "0.7"));

    private boolean gains(RouteOrderLabel label, RouteOrderFlight flight, boolean[] gains, double[] could, double[] gaps) {
        boolean any = false;
        for (int i = 0; i < COMPASS.length; i++) {
            double[] way = COMPASS[i];
            could[i] = Double.NEGATIVE_INFINITY;
            if (flight.loosely(way[0], way[1], SETS_MISS) > SETS_MISS) {
                continue;
            }
            double[] at = flight.last();
            could[i] = reaches(at, way);
            gains[i] = could[i] - SETS_TRUST * gaps[i] > sofar(label, at, i) + SETS_AHEAD;
            any |= gains[i];
        }
        return any;
    }

    private static final int SETS_KNOWN = Integer.getInteger("pkc.order.setsKnown", 3);

    private void fanned(RouteOrderLabel label, RouteOrderFlight flight, boolean[] gains, double[] got, List<RouteOrderLabel> found) {
        long t0 = System.nanoTime();
        label.path = flight.path(0);
        label.lanes = flight.laid();
        label.miss = 0.0;
        label.hull = new double[][]{flight.last()};
        flight.keeps(label);
        boolean any = false;
        for (int i = 0; i < COMPASS.length; i++) {
            if (gains[i] && flight.onward(COMPASS[i][0], COMPASS[i][1], SETS_MISS) <= SETS_MISS) {
                double[] at = flight.last();
                got[i] = Math.max(got[i], reaches(at, COMPASS[i]));
                any |= reaches(at, COMPASS[i]) > sofar(label, at, i) + SETS_AHEAD;
                label.teach(at, SETS_APART, SETS_MOST);
            }
        }
        if (any) {
            label.fanned = gains;
            found.add(label);
        } else {
            count(14, 1L);
        }
        count(55, System.nanoTime() - t0);
    }

    private double sofar(RouteOrderLabel label, double[] at, int way) {
        RouteChainMap.Node node = tile(label.surface, at[0], at[1]);
        List<Object> key = Arrays.<Object>asList(node.id, Math.round(label.bounce * SAME_BOUNCE));
        double[] known = ahead.get(key);
        double[] now = sooner.get(key);
        double most = Math.max(known == null ? Double.NEGATIVE_INFINITY : known[way], now == null ? Double.NEGATIVE_INFINITY : now[way]);
        return most + COMPASS[way][0] * node.x + COMPASS[way][1] * node.z;
    }

    private void fills(RouteOrderLabel label) {
        RouteOrderFlight known = flights.poll();
        RouteOrderFlight flight = known == null ? new RouteOrderFlight(scene, longest) : known;
        for (int i = 0; label.fanned != null && i < COMPASS.length; i++) {
            double[] way = COMPASS[i];
            double[] at = label.fanned[i] ? null : flight.furthest(label, new double[]{way[0], way[1], RouteOrderFlight.AHEAD * way[0], RouteOrderFlight.AHEAD * way[1]}, SETS_MISS);
            if (at != null) {
                label.teach(at, SETS_APART, SETS_MOST);
            }
        }
        label.fanned = null;
        flights.add(flight);
    }

    private static final int SETS_BLIND = Integer.getInteger("pkc.order.setsBlind", 2);
    private static final double SETS_NEARER = Double.parseDouble(System.getProperty("pkc.order.setsNearer", "0.9"));
    private static final boolean SETS_ONCE = !"false".equals(System.getProperty("pkc.order.setsOnce"));
    private static final double SETS_MISS = Double.parseDouble(System.getProperty("pkc.order.setsMiss", "3.0e-5"));
    private static final boolean SETS_WHOLE = !"false".equals(System.getProperty("pkc.order.setsWhole"));
    private static final int SETS_ASKS = Integer.getInteger("pkc.order.setsAsks", 3);
    private final Map<List<Object>, Ways> ways = new ConcurrentHashMap<List<Object>, Ways>();

    private static final class Ways {
        private final java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.concurrent.atomic.AtomicInteger refused = new java.util.concurrent.atomic.AtomicInteger();
        private final List<double[][]> good = new ArrayList<double[][]>();

        private final double[] gaps = new double[COMPASS.length];
        private final boolean[] told = new boolean[COMPASS.length];

        private int failed = -1;
        private double nearest = Double.POSITIVE_INFINITY;

        synchronized boolean shut(int tick) {
            return good.isEmpty() && refused.get() >= SETS_FAILS && tick < failed + SETS_RESTS;
        }

        synchronized void fails(int tick, double miss) {
            if (miss < SETS_NEARER * nearest) {
                refused.set(0);
            }
            nearest = Math.min(nearest, miss);
            if (!SETS_ONCE || tick > failed) {
                failed = tick;
                refused.incrementAndGet();
            }
        }

        synchronized double[] gaps() {
            return gaps.clone();
        }

        synchronized void learns(double[] could, double[] got) {
            for (int i = 0; i < gaps.length; i++) {
                if (got[i] > Double.NEGATIVE_INFINITY) {
                    gaps[i] = told[i] ? Math.min(gaps[i], could[i] - got[i]) : could[i] - got[i];
                    told[i] = true;
                }
            }
        }

        synchronized List<double[][]> known() {
            return new ArrayList<double[][]>(good);
        }

        synchronized void add(double[][] path, int run) {
            good.add(Arrays.copyOfRange(path, run, path.length));
        }
    }

    private static List<Object> way(RouteOrderLabel label) {
        PlanReach.Climb climb = label.leg.climb;
        return Arrays.<Object>asList(label.before.surface, label.surface, label.leg.exit, label.tick - label.leaves(), Math.round(label.before.bounce * SAME_BOUNCE), climb == null ? -1 : climb.ladder, climb == null ? 0 : climb.touch, label.leg.floor, Math.min(SETS_RUNS, label.run), started(label));
    }

    private static final double SETS_LONG = Double.parseDouble(System.getProperty("pkc.order.setsLong", "5"));

    private long block(RouteOrderLabel from) {
        if (from.hull == null || from.surface < 0) {
            return 0L;
        }
        double lowX = Double.POSITIVE_INFINITY;
        double highX = Double.NEGATIVE_INFINITY;
        double lowZ = Double.POSITIVE_INFINITY;
        double highZ = Double.NEGATIVE_INFINITY;
        for (double[] r : map.surfaces[from.surface].rects) {
            lowX = Math.min(lowX, r[0]);
            highX = Math.max(highX, r[1]);
            lowZ = Math.min(lowZ, r[2]);
            highZ = Math.max(highZ, r[3]);
        }
        return Math.max(highX - lowX, highZ - lowZ) < SETS_LONG ? 0L : (long) Math.floor(from.hull[0][0]) << 32 ^ (long) Math.floor(from.hull[0][1]) & 0xffffffffL;
    }

    private static long started(RouteOrderLabel label) {
        RouteOrderLabel from = label.before;
        if (from.node == null || SETS_PLACES == 0 || from.surface != label.surface) {
            return -1L;
        }
        return SETS_PLACES == 1 || from.hull == null ? from.node.id : (long) Math.floor(from.hull[0][0]) << 32 ^ (long) Math.floor(from.hull[0][1]) & 0xffffffffL;
    }

    private static final boolean SPANS = !"false".equals(System.getProperty("pkc.order.spans"));
    private static final double SPAN_ROOM = 0.01;
    private static final double BODY_SIDE = Double.parseDouble(System.getProperty("pkc.order.setsBody", "0.0"));
    private static final int SETS_PLACES = Integer.getInteger("pkc.order.setsPlaces", 3);
    private static final boolean SETS_WHY = Boolean.getBoolean("pkc.order.setsWhy");
    private static final boolean SETS_RESETS = Boolean.getBoolean("pkc.order.setsResets");
    private static final int SETS_RUNS = Integer.getInteger("pkc.order.setsRuns", 2);
    private static final boolean SETS_HARD = Boolean.getBoolean("pkc.order.setsHard");
    private static final int SETS_BENDS = Integer.getInteger("pkc.order.setsBends", 6);
    private static final double SETS_BETTER = Double.parseDouble(System.getProperty("pkc.order.setsBetter", "0.02"));

    private static double reaches(double[] at, double[] way) {
        return way[0] * (at[0] + RouteOrderFlight.AHEAD * at[2]) + way[1] * (at[1] + RouteOrderFlight.AHEAD * at[3]);
    }

    private static RouteOrderLabel bare(RouteOrderLabel label) {
        RouteOrderLabel out = new RouteOrderLabel(label.before, label.surface, label.tick, label.run, label.leg, label.cells, label.bounce, label.ends);
        out.node = label.node;
        out.left = label.left;
        out.drop = label.drop;
        return out;
    }

    private void told(RouteOrderLabel to) {
        double[] first = to.hull[0];
        to.node = tile(to.surface, first[0], first[1]);
        to.left = left(to.node);
        double[][] ways = COMPASS;
        to.ahead = filled(ways.length);
        for (double[] at : to.hull) {
            for (int i = 0; i < ways.length; i++) {
                to.ahead[i] = Math.max(to.ahead[i], ways[i][0] * (at[0] - to.node.x + RouteOrderFlight.AHEAD * at[2]) + ways[i][1] * (at[1] - to.node.z + RouteOrderFlight.AHEAD * at[3]));
            }
        }
    }

    private void land(RouteOrderLabel label, List<RouteOrderLabel> out, boolean hard) {
        if (config.sets) {
            RouteOrderFlight ready = flights.poll();
            RouteOrderFlight flight = ready == null ? new RouteOrderFlight(scene, longest) : ready;
            try {
                if (!hard) {
                    lands(label, out, flight);
                }
            } finally {
                flights.add(flight);
            }
            return;
        }
        RouteOrderFlight known = flights.poll();
        RouteOrderFlight flight = known == null ? new RouteOrderFlight(scene, longest) : known;
        flight.hard = hard;
        try {
            if (label.ends) {
                if (flight.solve(label, Integer.MAX_VALUE, 0.0, 0.0, goalRects(), config.miss)) {
                    out.add(label);
                }
                follow(label, flight);
                return;
            }
            RouteChainMap.Node first = label.node;
            RouteOrderLabel to = label;
            for (double[] wish : wishes(first)) {
                boolean lands = flight.solve(to, recent(to, config.hops, FLOWN_TICKS), wish[0], wish[1], null, config.miss);
                follow(to, flight);
                if (!lands) {
                    return;
                }
                double x = to.x[to.tick];
                double z = to.z[to.tick];
                to.node = tile(to.surface, x, z);
                to.left = left(to.node);
                double[][] ways = wishes(to.node);
                to.ahead = new double[ways.length];
                for (int i = 0; i < ways.length; i++) {
                    to.ahead[i] = ways[i][0] * (x - to.node.x + RouteOrderFlight.AHEAD * to.moveX) + ways[i][1] * (z - to.node.z + RouteOrderFlight.AHEAD * to.moveZ);
                }
                out.add(to);
                to = new RouteOrderLabel(label.before, label.surface, label.tick, label.run, label.leg, label.cells, label.bounce, false).like(label);
                to.drop = label.drop;
            }
        } finally {
            flights.add(flight);
        }
    }

    private void follow(RouteOrderLabel label, RouteOrderFlight flight) {
        if (TOWARDS != null && label.node != null && chain.name(label.node).contains(TOWARDS)) {
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "TOWARDS%s %d%s miss %.4f %s | %s%s", flight.hard ? "H" : "", label.tick, ticks(label), Math.sqrt(label.miss), flight.broken(), order(label), flight.hard ? flight.text() : ""));
            }
        }
        if (known != null && label.node != null && label.before.follows) {
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "AFTER%s %d%s miss %.4f %s to %s real %s", flight.hard ? "H" : "", label.tick, ticks(label), Math.sqrt(label.miss), flight.broken(), chain.name(label.node), flight.against(known)));
            }
        }
        String rows = known == null || label.before.before != null && !label.before.follows ? null : flight.against(known);
        if (rows != null) {
            label.follows = !rows.startsWith("!");
            if (config.note != null) {
                config.note.accept(String.format(Locale.ROOT, "FOLLOWS %d%s%s miss %.4f%s", label.tick, label.ends ? " end" : "", ticks(label), Math.sqrt(label.miss), rows));
            }
        }
    }

    RouteChainMap.Node tile(int surface, double x, double z) {
        RouteChainMap.Node out = chain.on(surface, x, z);
        return out;
    }

    private static final boolean SHELVES = !"false".equals(System.getProperty("pkc.order.setsShelves"));
    private static final int SHELF_TOUCHES = Integer.getInteger("pkc.order.setsShelfTouches", 12);
    private static final double SHELF_ROOM = 0.1;
    private static final int SHELF_HANGS = Integer.getInteger("pkc.order.setsShelfHangs", 3);
    private static final double SHELF_SPEED = 0.45;
    private final Map<List<Object>, List<Listed>> shelves = new ConcurrentHashMap<List<Object>, List<Listed>>();

    private static final class Offer {
        private final RouteOrderLabel from;
        private final Listed to;
        private final int run;

        private Offer(RouteOrderLabel from, Listed to, int run) {
            this.from = from;
            this.to = to;
            this.run = run;
        }

        private int tick() {
            return from.tick + run + to.tick;
        }

        private RouteOrderLabel label() {
            RouteOrderLabel made = new RouteOrderLabel(from, to.surface, tick(), run, to.leg, to.cells, to.bounce, to.ends);
            made.node = to.node;
            made.left = to.left;
            made.drop = to.drop;
            return made;
        }
    }

    private static final class Listed {
        private final int surface;
        private final int tick;
        private final PlanReach.Leg leg;
        private final PlanCells cells;
        private final double bounce;
        private final boolean ends;
        private final RouteChainMap.Node node;
        private final double left;
        private final List<Object> drop;
        private final double[] box;
        private final List<Object> grip;

        private Listed(RouteOrderLabel label, double[] box, List<Object> grip) {
            surface = label.surface;
            tick = label.tick;
            leg = label.leg;
            cells = label.cells;
            bounce = label.bounce;
            ends = label.ends;
            node = label.node;
            left = label.left;
            drop = label.drop;
            this.box = box;
            this.grip = grip;
        }
    }

    private final Map<List<Listed>, Collection<List<Listed>>> grouped = Collections.synchronizedMap(new IdentityHashMap<List<Listed>, Collection<List<Listed>>>());

    private Collection<List<Listed>> groups(List<Listed> all) {
        return grouped.computeIfAbsent(all, k -> {
            Map<List<Object>, List<Listed>> out = new LinkedHashMap<List<Object>, List<Listed>>();
            for (Listed one : all) {
                PlanReach.Climb climb = one.leg.climb;
                boolean jumps = one.leg.exit == WindowContact.Exit.JUMP;
                out.computeIfAbsent(climb == null ? Arrays.<Object>asList(jumps) : Arrays.<Object>asList(jumps, one.grip, climb.touch, one.leg.brushed == 0L), n -> new ArrayList<Listed>()).add(one);
            }
            return new ArrayList<List<Listed>>(out.values());
        });
    }

    private List<Listed> shelf(RouteOrderLabel from) {
        return shelves.computeIfAbsent(onto(from), key -> {
            long t0 = System.nanoTime();
            PlanCells cells = map.support[from.surface].copy();
            cells.speed = Math.max(SHELF_SPEED, from.cells.speed);
            cells.height = from.cells.height;
            cells.spill = from.cells.spill;
            cells.lag = from.cells.lag;
            cells.drift = null;
            Leaving leaving = new Leaving(new RouteOrderLabel(null, from.surface, 0, 0, null, cells, from.bounce, false));
            leaving.shelf = true;
            leaving.fly(cells);
            List<Listed> out = new ArrayList<Listed>();
            Map<PlanCells, double[]> boxes = new IdentityHashMap<PlanCells, double[]>();
            Map<List<Object>, List<Object>> keys = new HashMap<List<Object>, List<Object>>();
            leaving.out.sort(Comparator.comparingInt(RouteOrder::plain));
            Set<List<Object>> had = new HashSet<List<Object>>();
            for (RouteOrderLabel label : leaving.out) {
                PlanReach.Climb climb = label.leg.climb;
                if (climb != null && !had.add(Arrays.<Object>asList(label.surface, label.tick, label.ends, Math.round(label.bounce * SAME_BOUNCE), climb.ladder, climb.touch, climb.enter, climb.release, label.leg.exit, climb.slack > 0))) {
                    continue;
                }
                out.add(new Listed(label, boxes.computeIfAbsent(label.cells, this::box), climb == null ? null : keys.computeIfAbsent(key(climb.ladder, PlanReach.height(climb.height, map)), k -> k)));
            }
            count(40, 1L);
            if (Boolean.getBoolean("pkc.order.shelfTold")) {
                Map<String, Set<Object>> told = new java.util.TreeMap<String, Set<Object>>();
                for (Listed one : out) {
                    PlanReach.Climb c = one.leg.climb;
                    String kind = c == null ? "free" : "ladder";
                    told.computeIfAbsent("0 " + kind + " all", k -> new HashSet<Object>()).add(one);
                    told.computeIfAbsent("1 " + kind + " to,ticks", k -> new HashSet<Object>()).add(Arrays.asList(one.surface, one.tick));
                    if (c != null) {
                        told.computeIfAbsent("2 +ladder,touch,release", k -> new HashSet<Object>()).add(Arrays.asList(one.surface, one.tick, c.ladder, c.touch, c.release, one.leg.exit));
                        told.computeIfAbsent("3 +enter", k -> new HashSet<Object>()).add(Arrays.asList(one.surface, one.tick, c.ladder, c.touch, c.release, c.enter, one.leg.exit));
                        told.computeIfAbsent("4 +presses", k -> new HashSet<Object>()).add(Arrays.asList(one.surface, one.tick, c.ladder, c.touch, c.release, c.enter, c.presses, one.leg.exit));
                        told.computeIfAbsent("5 +slack,beside,turn,floor,brushed,sneaked", k -> new HashSet<Object>()).add(Arrays.asList(one.surface, one.tick, c.ladder, c.touch, c.release, c.enter, c.presses, one.leg.exit, c.slack, c.beside, c.turn, one.leg.floor, one.leg.brushed, one.leg.sneaked));
                        told.computeIfAbsent("6 ladder,touch,exit", k -> new HashSet<Object>()).add(Arrays.asList(c.ladder, c.touch, one.leg.exit));
                        told.computeIfAbsent("7 ladders", k -> new HashSet<Object>()).add(c.ladder);
                        told.computeIfAbsent("8 hang " + (c.touch - c.enter), k -> new HashSet<Object>()).add(one);
                    }
                }
                StringBuilder text = new StringBuilder("SHELF " + key + " in " + (System.nanoTime() - t0) / 1000000L + " ms");
                told.forEach((k, v) -> text.append(" | ").append(k).append(" ").append(v.size()));
                System.out.println(text);
            }
            count(41, out.size());
            count(42, System.nanoTime() - t0);
            return out;
        });
    }

    private static int plain(RouteOrderLabel label) {
        PlanReach.Climb climb = label.leg.climb;
        return climb == null ? 0 : (climb.beside == PlanReach.NEVER ? 0 : 1000) + 100 * Long.bitCount(label.leg.brushed) + 10 * Long.bitCount(label.leg.sneaked) + Integer.bitCount(climb.presses) + (climb.slips() ? 500 : 0) + (label.leg.floor >= 0 ? 50 : 0);
    }

    private double[] box(PlanCells cells) {
        int first = Integer.MAX_VALUE;
        int last = Integer.MIN_VALUE;
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int z = cells.low; z <= cells.high; z++) {
            for (int w = cells.west; w <= cells.east; w++) {
                long bits = cells.at(z, w);
                if (bits != 0L) {
                    first = Math.min(first, 64 * w + Long.numberOfTrailingZeros(bits));
                    last = Math.max(last, 64 * w + 63 - Long.numberOfLeadingZeros(bits));
                    low = Math.min(low, z);
                    high = Math.max(high, z);
                }
            }
        }
        return new double[]{map.x(first), map.x(last + 1), map.z(low), map.z(high + 1)};
    }

    private final class Leaving implements PlanReach.Landings {
        private boolean shelf;
        private final Map<List<Object>, Integer> ownGrips = new HashMap<List<Object>, Integer>();
        private final Map<List<Object>, Integer> ownDrops = new HashMap<List<Object>, Integer>();
        final RouteOrderLabel from;
        final List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        private List<Object> waits;
        final Map<String, Integer> odd = new HashMap<String, Integer>();
        private final Map<List<Object>, List<Onward>> onwards = new HashMap<List<Object>, List<Onward>>();
        private int run;
        private int walked;
        private boolean all;
        private double[][] real;
        private double[][] beside;
        private int off;
        private int due;
        private List<Object> drop;
        private RouteOrderLabel like;
        private int aim = PlanMap.NONE;
        private int over = PlanMap.NONE;
        private int within;
        private boolean freely;
        private int later;
        private boolean plain;
        private int more;

        private Leaving(RouteOrderLabel from) {
            this.from = from;
        }

        private void beside(double[][] found) {
            beside = found;
            off = from.tick;
            while (off + 1 < found.length && found[off + 1][3] > 0.0 && Math.abs(found[off + 1][1] - found[off][1]) < PlanReach.SAME) {
                off++;
            }
            due = Math.min(found.length - 1, landing(found, off));
        }

        private boolean lands(int surface) {
            return Math.abs(map.surfaces[surface].height - beside[due][1]) < PlanReach.SAME || hovers(beside, due, surface);
        }

        private int limit() {
            int leaves = from.tick + run;
            if (beside != null) {
                return due + LATER - leaves + 1;
            }
            if (like != null) {
                return like.tick - like.leaves() + 1 + more;
            }
            if (aim >= 0) {
                return within;
            }
            int most = Math.min(LONGEST, config.target - leaves);
            return real == null || leaves + 1 >= real.length ? most : Math.min(most, landing(real, leaves) - leaves + LATER);
        }

        void go() {
            if (config.sets && SHELVES && from.surface >= 0 && from.before != null && from.hull != null) {
                shelved();
                return;
            }
            if (from.surface >= 0 && from.bounce <= 0.0) {
                PlanCells cells = from.cells;
                for (run = 0; run <= (real != null ? MOST_RUN : beside != null ? off - from.tick + EARLIER : config.runs) && cells != null && (real != null || from.tick + run + from.left <= config.target); run++) {
                    if (READS_NEAR && real != null && !really(from.tick + run, map.surfaces[from.surface].height)) {
                        break;
                    }
                    if (really(from.tick + run, map.surfaces[from.surface].height) && (beside == null || from.tick + run >= off - EARLIER)) {
                        fly(cells);
                    }
                    cells = map.surfaces[from.surface].bouncy ? null : stay(cells);
                    arrives(cells);
                }
                return;
            }
            fly(from.cells);
        }

        private void arrives(PlanCells cells) {
            int at = from.tick + run + 1;
            if (!WALKS_IN || cells == null || walked >= MOST_WALKED || at > config.target && real == null || !ends(from.surface, cells)) {
                return;
            }
            if (real != null ? at != real.length - 1 : beside != null ? at < beside.length - 1 - EARLIER || at > beside.length - 1 + LATER : like != null && (!like.ends || !like.arrives() || at > like.tick + more)) {
                return;
            }
            for (RouteChainMap.Node node : tiles.get(from.surface)) {
                if (cells.meets(node.cells)) {
                    walked += real == null && beside == null && like == null ? 1 : 0;
                    add(new RouteOrderLabel(from, from.surface, at, run, new PlanReach.Leg(from.surface, 0, WindowContact.Exit.STEP), cells, 0.0, true), node);
                    return;
                }
            }
        }

        private void shelved() {
            Collection<List<Listed>> all = groups(shelf(from));
            double[] box = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
            double fastest = 0.0;
            for (double[] at : from.hull) {
                box[0] = Math.min(box[0], at[0]);
                box[1] = Math.max(box[1], at[0]);
                box[2] = Math.min(box[2], at[1]);
                box[3] = Math.max(box[3], at[1]);
                fastest = Math.max(fastest, Far.of(at[2], at[3]));
            }
            boolean once = from.bounce > 0.0 || map.surfaces[from.surface].bouncy;
            for (run = 0; run <= (once ? 0 : config.runs) && from.tick + run + from.left <= config.target; run++) {
                double[] far = travels(fastest, false);
                double[] jumped = travels(fastest, true);
                double[][] span = spans(false);
                double[][] jumpedSpan = spans(true);
                for (List<Listed> some : all) {
                    boolean jumps = some.get(0).leg.exit == WindowContact.Exit.JUMP;
                    if (!touches(some.get(0), box, jumps ? jumped : far, jumps ? jumpedSpan : span)) {
                        continue;
                    }
                    for (Listed one : some) {
                        offers(one, box, jumps ? jumped : far, jumps ? jumpedSpan : span);
                    }
                }
            }
        }

        private double[] travels(double speed, boolean jumps) {
            double slip = map.surfaces[from.surface].slipperiness;
            double[] out = new double[LONGEST + 2];
            double moved = SHELF_ROOM;
            for (int t = 0; t < run; t++) {
                speed += map.effects.push(slip);
                moved += speed;
                speed *= PlanReach.DRAG * slip;
            }
            for (int t = 0; t < LONGEST + 2; t++) {
                out[t] = moved;
                boolean stands = t == 0 && from.bounce <= 0.0;
                speed += t > 0 ? PlanReach.AIR_PUSH : map.effects.push(slip) + (jumps ? PlanReach.SPRINT_JUMP : 0.0);
                moved += speed;
                speed *= stands ? PlanReach.DRAG * slip : PlanReach.DRAG;
            }
            return out;
        }

        private double[][] spans(boolean jumps) {
            double slip = map.surfaces[from.surface].slipperiness;
            double[][] all = new double[LONGEST + 2][4];
            for (int side = 0; side < 4; side++) {
                int axis = side >> 1;
                double sign = (side & 1) == 0 ? -1.0 : 1.0;
                double most = Double.NEGATIVE_INFINITY;
                double speed = Double.NEGATIVE_INFINITY;
                for (double[] at : from.hull) {
                    most = Math.max(most, sign * at[axis]);
                    speed = Math.max(speed, sign * at[2 + axis]);
                }
                for (int t = 0; t < run; t++) {
                    speed += map.effects.push(slip);
                    most += speed;
                    speed *= PlanReach.DRAG * slip;
                }
                for (int t = 0; t < LONGEST + 2; t++) {
                    all[t][side] = sign * (most + SPAN_ROOM);
                    boolean stands = t == 0 && from.bounce <= 0.0;
                    speed += t > 0 ? PlanReach.AIR_PUSH : map.effects.push(slip) + (jumps ? PlanReach.SPRINT_JUMP : 0.0);
                    most += speed;
                    speed *= stands ? PlanReach.DRAG * slip : PlanReach.DRAG;
                }
            }
            return all;
        }

        private double off(double[] box, double[] to) {
            return Far.of(Math.max(0.0, Math.max(to[0] - box[1], box[0] - to[1])), Math.max(0.0, Math.max(to[2] - box[3], box[2] - to[3])));
        }

        private boolean touches(Listed one, double[] box, double[] far, double[][] span) {
            PlanReach.Climb climb = one.leg.climb;
            if (climb == null || map.ladders[climb.ladder].wet()) {
                return true;
            }
            PlanLadder ladder = map.ladders[climb.ladder];
            int touched = from.tick + run + climb.touch;
            if (SPANS && one.leg.brushed == 0L && climb.touch < span.length && off(span[climb.touch], new double[]{ladder.x - BODY_SIDE, ladder.x + 1.0 + BODY_SIDE, ladder.z - BODY_SIDE, ladder.z + 1.0 + BODY_SIDE}) > 0.0) {
                return false;
            }
            return off(box, new double[]{ladder.x - SHIFT, ladder.x + 1.0 + SHIFT, ladder.z - SHIFT, ladder.z + 1.0 + SHIFT}) <= far[Math.min(climb.touch, far.length - 1)]
                    && !late(held, one.grip, touched) && grips.merge(Arrays.<Object>asList(from.surface, block(from), one.grip), touched, Math::min) + TOUCHES > touched;
        }

        private void offers(Listed one, double[] box, double[] far, double[][] span) {
            Listed to = one;
            int leaves = from.tick + run;
            int at = leaves + to.tick;
            if (at > config.target || !to.ends && at + to.left > config.target || to.tick < far.length && off(box, one.box) > far[to.tick]) {
                return;
            }
            PlanReach.Climb climb = to.leg.climb;
            if (SPANS && to.leg.brushed == 0L && climb == null && to.tick < span.length && off(span[to.tick], one.box) > 0.0) {
                return;
            }
            if (climb != null && !map.ladders[climb.ladder].wet() && (late(dropped, to.drop, leaves + climb.release)
                    || drops.merge(Arrays.<Object>asList(from.surface, leaves + climb.touch, climb.height, to.drop), leaves + climb.release, Math::min) + TOUCHES <= leaves + climb.release)) {
                return;
            }
            Offer offer = new Offer(from, to, run);
            if (waits != null) {
                waits.add(offer);
            } else {
                out.add(offer.label());
            }
        }

        private PlanCells after(int ticks) {
            PlanCells cells = from.cells;
            boolean stays = from.surface >= 0 && from.bounce <= 0.0 && !map.surfaces[from.surface].bouncy;
            for (int t = 0; t < ticks && stays; t++) {
                PlanCells next = stay(cells);
                if (next == null) {
                    return cells;
                }
                cells = next;
            }
            return cells;
        }

        private PlanCells stay(PlanCells cells) {
            PlanReach reach = new PlanReach(map, this, false);
            PlanCells out = reach.stay(from.surface, cells);
            reach.idle();
            return out;
        }

        private void fly(PlanCells cells) {
            PlanReach reach = new PlanReach(map, this, false);
            reach.catchesUp = CATCHES_UP && (CATCHES_ALL || real != null || beside != null);
            reach.onward = LEAVES_START && (from.before != null || run > 0);
            reach.sneaksOver = SNEAKS_OVER && (real != null || beside != null || like != null && like.leg.sneaked != 0L);
            if (from.surface < 0) {
                reach.start(limit());
                reach.idle();
                lets(limit());
                return;
            }
            if (from.bounce > 0.0) {
                reach.bounce(from.surface, 0, from.cells, from.bounce, limit());
            } else {
                reach.leave(from.surface, 0, cells, limit());
            }
            reach.idle();
        }

        private void lets(int most) {
            double height = map.origin.posY;
            PlanHangs hangs = map.hangs(height, map.origin.motionY);
            PlanReach reach = new PlanReach(map, null, false);
            for (int ladder = 0; ladder < map.ladders.length && LETS > 0 && map.held == null; ladder++) {
                PlanCells cells = map.ladders[ladder].wet() || !map.ladders[ladder].spans(height) ? null : reach.within(map.origin(), map.columns[ladder]);
                for (int n = 1; n <= Math.min(LETS, most - 1) && cells != null; n++) {
                    cells = reach.crept(cells, height, hangs.lowest(n), PlanReach.AIR_PUSH, PlanReach.SLIDE);
                    for (PlanHangs.Way way : cells == null ? Collections.<PlanHangs.Way>emptyList() : hangs.ways(n)) {
                        if ((way.presses >> n - 1 & 1) != 0 && map.ladders[ladder].spans(way.height)) {
                            lets(ladder, way, n, cells);
                        }
                    }
                    cells = cells == null ? null : reach.within(cells, map.columns[ladder]);
                }
            }
            reach.idle();
        }

        private void lets(int ladder, PlanHangs.Way way, int ticks, PlanCells cells) {
            PlanReach.Leg leg = new PlanReach.Leg(PlanMap.NONE, 0, WindowContact.Exit.JUMP);
            double motion = map.origin.motionY;
            for (int t = 0; t < ticks; t++) {
                boolean sneaks = (way.presses >> t & 1) != 0;
                leg = sneaks ? leg.sneaking(ladder, t) : PlanReach.settled(motion) < -PlanReach.SLIDE ? leg.brushing(ladder, t) : leg;
                motion = PlanReach.falling(PlanHangs.move(motion, sneaks));
            }
            List<Fall> falls = new ArrayList<Fall>();
            fall(leg, cells.copy(), way.height, way.motion, ticks, 0, 0, falls);
            for (Fall fall : falls) {
                PlanReach.Leg to = fall.leg.bumped() ? leg.under(fall.leg.roof) : leg;
                if (wants(fall.surface, fall.ticks)) {
                    land(fall.leg.floor >= 0 ? to.over(fall.leg.floor) : to, fall.surface, fall.ticks, fall.cells, fall.bounce);
                }
            }
        }

        private boolean really(int tick, double height) {
            return real == null || tick < real.length && Math.abs(real[tick][1] - height) < SAME_REAL;
        }

        private boolean odd(String name, boolean yes) {
            if (yes) {
                odd.merge(name, 1, Integer::sum);
            }
            return yes;
        }

        @Override
        public boolean wants(int contact, int tick) {
            if (aim >= 0) {
                return contact == aim || contact < 0 && over >= 0;
            }
            return contact < 0 || real != null || beside != null && lands(contact) || beside == null && like != null && contact == like.surface || beside == null && like == null && from.tick + run + tick + least[contact] <= config.target;
        }

        @Override
        public boolean falls(PlanReach reach, PlanReach.Leg leg, PlanCells cells, int tick, double height, double motion) {
            PlanReach.Climb climb = leg.climb;
            if (climb == null) {
                return false;
            }
            if (odd("across", climb.across) || odd("kick", climb.kicks != 0)) {
                return true;
            }
            int ladder = RouteOrderFlight.on(climb, climb.release);
            int at = from.tick + run + tick;
            if ((like != null || beside != null) && tick >= limit() || real == null && !free() && at + rest(ladder, height) > config.target || !all && (!shelf && late(dropped, key(ladder, height), at) || (shelf ? ownDrops : drops).merge(Arrays.<Object>asList(from.surface, from.tick + run + climb.touch, climb.height, key(ladder, height)), at, Math::min) + TOUCHES <= at)) {
                return true;
            }
            if (!really(at, height)) {
                return true;
            }
            drop = key(ladder, height);
            if (CHAINS && (config.rich || freely || real != null || beside != null) && (beside == null || CLIMBS_EARLIER > 0) && !climb.slips() && leg.brushed == 0L && (real != null || beside != null && hangsPlainly(climb) && drops(from.tick + run + climb.enter, at, height, motion, DROPS_SOONER) || like != null && like.leg.next != null && !hangs(climb, like.leg.climb)) && goesOn(ladder, at)) {
                chains(leg, ladder, tick, height, motion);
            }
            if (like != null && like.leg.next != null) {
                drop = null;
                return true;
            }
            for (Fall fall : falls.computeIfAbsent(Arrays.<Object>asList(ladder, Math.round(height * SAME_FALL), Math.round(motion * SAME_FALL)), k -> fallAround(leg, ladder, height, motion))) {
                if (aim >= 0 && fall.surface != aim || !meets(fall, height, motion)) {
                    continue;
                }
                int floor = fall.leg.floor >= 0 ? fall.leg.floor : leg.floor;
                RouteChainMap.Node best = place(floor, fall.surface, tick + fall.ticks, fall.cells);
                if (best != null) {
                    land(leg.fallen(fall.leg.bumped() ? fall.leg.roof : leg.roof, ladder, tick + fall.first, fall.brushes, floor), fall.surface, tick + fall.ticks, fall.cells, fall.bounce, best);
                }
            }
            drop = null;
            return true;
        }

        private int last() {
            return like == null ? limit() : limit() - 1;
        }

        private boolean hangs(PlanReach.Climb climb, PlanReach.Climb known) {
            return climb.touch - climb.enter > CHAIN_HANGS && climb.presses != known.presses;
        }

        private boolean goesOn(int ladder, int at) {
            double[][] path = real != null ? real : beside;
            if (path == null) {
                return true;
            }
            double room = real != null ? SHIFT : 2.0 * SHIFT;
            double high = real != null ? 0.0 : 1.0;
            int until = Math.min(path.length, real != null ? at + FALLS : due + 1);
            for (int t = Math.max(from.tick, real != null ? at : at - DROPS_SOONER); t < until; t++) {
                if (real != null && t > at && real[t - 1][3] > 0.0) {
                    return false;
                }
                for (PlanLadder next : map.ladders) {
                    if (!next.wet() && !next.sameColumn(map.ladders[ladder]) && (next.spans(path[t][1]) || high > 0.0 && (next.spans(path[t][1] - high) || next.spans(path[t][1] + high)))
                            && Far.of(outside(path[t][0], next.x), outside(path[t][2], next.z)) < room) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean hangsPlainly(PlanReach.Climb climb) {
            int hangs = climb.touch - climb.enter;
            return hangs <= CHAIN_HANGS || Integer.bitCount(climb.presses) >= hangs - 1;
        }

        private void chains(PlanReach.Leg leg, int ladder, int tick, double height, double motion) {
            for (Onward to : onwards.computeIfAbsent(Arrays.<Object>asList(ladder, run + tick, run + last(), height, motion, like), k -> onwards(ladder, tick, height, motion))) {
                land(leg.then(to.leg, tick - leg.leave), to.surface, tick + to.ticks, to.cells, to.bounce);
            }
        }

        private List<Onward> onwards(int ladder, int tick, double height, double motion) {
            List<Onward> out = new ArrayList<Onward>();
            PlanReach within = new PlanReach(map, new PlanReach.Landings() {
                @Override
                public boolean wants(int contact, int later) {
                    return contact < 0;
                }

                @Override
                public boolean touch(PlanReach.Leg none, PlanReach.Climb climb, PlanCells cells) {
                    PlanLadder next = map.ladders[climb.ladder];
                    if (none.climb != null || next.wet() || next.sameColumn(map.ladders[ladder]) || like != null && (climb.ladder != like.leg.next.climb.ladder || hangs(climb, like.leg.next.climb))) {
                        return false;
                    }
                    return tick + climb.touch < last() && really(from.tick + run + tick + climb.touch, cells.height) && (beside == null || hangsPlainly(climb) && passes(from.tick + run + tick + climb.touch, next, cells.height));
                }

                @Override
                public boolean falls(PlanReach reach, PlanReach.Leg next, PlanCells cells, int later, double top, double speed) {
                    PlanReach.Climb climb = next.climb;
                    int at = tick + later;
                    if (climb.across || climb.kicks != 0 || climb.slips() || climb.beside != PlanReach.NEVER || at >= last() || !really(from.tick + run + at, top) || beside != null && !drops(from.tick + run + tick + climb.enter, from.tick + run + at, top, speed, CLIMBS_EARLIER)) {
                        return true;
                    }
                    for (Fall fall : falls.computeIfAbsent(Arrays.<Object>asList(climb.ladder, Math.round(top * SAME_FALL), Math.round(speed * SAME_FALL)), k -> fallAround(next, climb.ladder, top, speed))) {
                        if (fall.leg.floor != PlanMap.NONE || !meets(fall, top, speed)) {
                            continue;
                        }
                        PlanReach.Leg to = fall.leg.bumped() ? next.under(fall.leg.roof) : next;
                        for (int i = 0; i < fall.brushes; i++) {
                            to = to.brushing(climb.ladder, later + fall.first + i);
                        }
                        if (at + fall.ticks > last()) {
                            continue;
                        }
                        out.add(new Onward(to, fall.surface, later + fall.ticks, fall.cells, fall.bounce));
                    }
                    return true;
                }

                @Override
                public void land(PlanReach.Leg next, int surface, int later, PlanCells cells, double bounce) {
                }
            }, false);
            within.fly(new PlanReach.Leg(PlanMap.NONE, 0, WindowContact.Exit.JUMP), map.strip(ladder, height), 0, height, motion, 0.0, Math.min(FALLS, last() - tick));
            within.idle();
            return out;
        }

        private boolean drops(int touched, int at, double height, double motion, int sooner) {
            for (int t = touched; t + 2 < due && t <= at + CLIMBS_EARLIER; t++) {
                if (drops(t, motion)) {
                    return t >= at && t <= at + sooner && Math.abs(beside[t][1] - height) < DROPS_NEAR;
                }
            }
            return false;
        }

        private boolean drops(int at, double motion) {
            double down = 0.0;
            double speed = motion;
            for (int t = at + 1; t < due && t <= at + DROPS_ALIKE; t++) {
                down += speed;
                speed = PlanReach.falling(speed);
                if (Math.abs(beside[t][1] - beside[at][1] - down) > DROPS_BENT) {
                    return false;
                }
            }
            return true;
        }

        private boolean passes(int at, PlanLadder ladder, double height) {
            for (int t = at; t < due && t <= at + CLIMBS_EARLIER; t++) {
                if (beside(t, ladder, height)) {
                    return true;
                }
            }
            return false;
        }

        private boolean beside(int at, PlanLadder ladder, double height) {
            return Math.abs(beside[at][1] - height) < LOOSELY && Far.of(outside(beside[at][0], ladder.x), outside(beside[at][2], ladder.z)) < SHIFT;
        }

        private boolean passes(double[] path, PlanLadder ladder) {
            return Far.of(outside(path[0], ladder.x), outside(path[2], ladder.z)) < SHIFT;
        }

        private boolean near(PlanReach.Climb climb, PlanReach.Leg leg) {
            double[] x = from.x;
            double[] z = from.z;
            if (x == null || z == null || from.surface < 0 || ROWS_REACH && aim >= 0 && from.before != null && from.before.surface == from.surface) {
                return true;
            }
            PlanLadder ladder = map.ladders[climb.ladder];
            double dx = outside(x[from.tick], ladder.x);
            double dz = outside(z[from.tick], ladder.z);
            double away = Far.of(dx, dz);
            double speed = away <= SHIFT ? 0.0 : (from.moveX * dx + from.moveZ * dz) / away;
            double moved = SHIFT + (from.before != null && from.before.surface == from.surface ? STRIP_ROOM : 0.0);
            double slip = map.surfaces[from.surface].slipperiness;
            int leaves = run + later;
            for (int t = 0; t < leaves + climb.touch && moved < away; t++) {
                boolean stands = t <= leaves && from.bounce <= 0.0;
                speed += stands ? map.effects.push(slip) + (t == leaves && leg.exit == WindowContact.Exit.JUMP ? PlanReach.SPRINT_JUMP : 0.0) : PlanReach.AIR_PUSH;
                moved += speed;
                speed *= stands ? PlanReach.DRAG * slip : PlanReach.DRAG;
            }
            return moved >= away;
        }

        @Override
        public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
            if (plain && !hangsPlainly(climb)) {
                return false;
            }
            if (aim >= 0 && climb.ladder != over || leg.climb != null || map.ladders[climb.ladder].wet() || like != null && (like.leg.climb == null || climb.touch >= limit())) {
                return false;
            }
            if (from.surface >= 0 && leg.exit != WindowContact.Exit.JUMP && climb.touch == leg.leave + 1 && climbsOut(map.ladders[climb.ladder], map.surfaces[from.surface].height)) {
                return false;
            }
            if (shelf && climb.touch - climb.enter > SHELF_HANGS) {
                return false;
            }
            int at = from.tick + run + climb.touch;
            if (real != null) {
                return really(at, cells.height) && (!READS_NEAR || passes(real[at], map.ladders[climb.ladder]));
            }
            if (beside != null) {
                return at < due && beside(at, map.ladders[climb.ladder], cells.height);
            }
            return (free() || at + rest(climb.ladder, cells.height) <= config.target) && near(climb, leg) && (all || (shelf || !late(held, key(climb.ladder, cells.height), at)) && (shelf ? ownGrips : grips).merge(Arrays.<Object>asList(from.surface, block(from), key(climb.ladder, cells.height)), at, Math::min) + (shelf ? SHELF_TOUCHES : TOUCHES) > at);
        }

        @Override
        public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            RouteChainMap.Node best = place(leg.last().floor, surface, tick, cells);
            if (best != null) {
                land(leg, surface, tick, cells, bounce, best);
            }
        }

        private RouteChainMap.Node place(int floor, int surface, int tick, PlanCells cells) {
            if (aim >= 0 && surface != aim || like != null && (surface != like.surface || tick > limit())) {
                return null;
            }
            if (odd("corner", floor <= PlanHop.LEG && floor != PlanVault.LEG)) {
                return null;
            }
            int at = from.tick + run + tick;
            if (beside != null && (at > due + LATER || !lands(surface))) {
                return null;
            }
            if (!really(at, map.surfaces[surface].height) && !within(cells)) {
                return null;
            }
            RouteChainMap.Node best = null;
            for (RouteChainMap.Node node : tiles.get(surface)) {
                if ((best == null || left(node) < left(best)) && cells.meets(node.cells)) {
                    best = node;
                }
            }
            return best != null && (ends(surface, cells) || goes(at, best)) ? best : null;
        }

        private boolean ends(int surface, PlanCells cells) {
            return map.surfaces[surface].height >= goal.min.y - PlanReach.SAME && map.surfaces[surface].height <= goal.max.y + PlanReach.SAME && within(cells);
        }

        private boolean goes(int at, RouteChainMap.Node best) {
            return real != null || (free() || at + left(best) <= config.target) && left(best) > 0.0;
        }

        private void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce, RouteChainMap.Node best) {
            int at = from.tick + run + tick;
            if (ends(surface, cells)) {
                add(new RouteOrderLabel(from, surface, at, run, leg, cells, bounce, true), best);
            }
            if (goes(at, best)) {
                add(new RouteOrderLabel(from, surface, at, run, leg, cells, bounce, false), best);
            }
        }

        private boolean free() {
            return LIKE_FREE && (config.rich || freely) && like != null;
        }

        private boolean climbsOut(PlanLadder ladder, double height) {
            int top = ladder.high;
            for (PlanLadder other : map.ladders) {
                top = other.x == ladder.x && other.z == ladder.z && other.low <= top + 1 ? Math.max(top, other.high) : top;
            }
            return top + 1 - height <= PlanReach.STEP;
        }

        private double letsGo(PlanReach.Climb climb) {
            double gap = GAPS && climb.slack > 0 && !climb.slips() ? PlanReach.CLIMB - PlanReach.falling(PlanReach.CLIMB) : 0.0;
            return PlanReach.height(climb.height, map) + PlanReach.CLIMB * (climb.release - climb.touch) - gap;
        }

        private void add(RouteOrderLabel label, RouteChainMap.Node node) {
            PlanReach.Climb climb = label.leg.climb;
            if (real == null && climb != null && !map.ladders[climb.ladder].wet() && climb.release != PlanReach.NEVER && !scene.backs(map.ladders[RouteOrderFlight.on(climb, climb.release)], letsGo(climb))) {
                odd("wall ends", true);
                return;
            }
            PlanReach.Climb next = label.leg.next == null ? null : label.leg.next.climb;
            if (real == null && next != null && !scene.backs(map.ladders[RouteOrderFlight.on(next, next.release)], letsGo(next))) {
                odd("wall ends", true);
                return;
            }
            label.node = node;
            label.left = left(node);
            label.drop = drop;
            if (waits != null) {
                waits.add(label);
            } else {
                out.add(label);
            }
        }

        private boolean within(PlanCells cells) {
            for (int z = cells.low; z <= cells.high; z++) {
                for (int w = cells.west; w <= cells.east; w++) {
                    if ((cells.bits[cells.row(z) + w] & goalCells[z * map.words + w]) != 0L) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    String order(RouteOrderLabel label) {
        StringBuilder out = new StringBuilder();
        for (RouteOrderLabel at : label.chain()) {
            PlanReach.Climb climb = at.leg.climb;
            if (climb != null) {
                PlanLadder l = map.ladders[climb.ladder];
                out.append(String.format(Locale.ROOT, " L(%d %.1f %d)", l.x, PlanReach.height(climb.height, map), l.z));
            }
            if (at.leg.next != null) {
                PlanLadder l = map.ladders[at.leg.next.climb.ladder];
                out.append(String.format(Locale.ROOT, " L(%d %.1f %d)", l.x, PlanReach.height(at.leg.next.climb.height, map), l.z));
            }
            out.append(' ').append(chain.name(at.node));
        }
        return out.toString();
    }

    String ticks(RouteOrderLabel label) {
        StringBuilder out = new StringBuilder();
        for (RouteOrderLabel at : label.chain()) {
            out.append(at.run > 0 ? " r" + at.run : "").append(' ').append(at.leg.exit.name().charAt(0));
            if (at.leg.climb != null) {
                out.append("l").append(at.leaves() + at.leg.climb.touch).append(at.leg.climb.enter == at.leg.climb.touch ? "" : "e" + (at.leg.climb.touch - at.leg.climb.enter) + "p" + Integer.toHexString(at.leg.climb.presses)).append('-').append(at.leaves() + at.leg.climb.release).append(at.leg.climb.slack > 0 && !at.leg.climb.slips() ? "s" : "").append(at.leg.brushed == 0L ? "" : "b" + Long.bitCount(at.leg.brushed)).append(' ');
            }
            if (at.leg.next != null) {
                PlanReach.Climb climb = at.leg.next.climb;
                int turns = at.leaves() + at.leg.turns;
                out.append("l").append(turns + climb.touch).append(climb.enter == climb.touch ? "" : "e" + (climb.touch - climb.enter) + "p" + Integer.toHexString(climb.presses)).append('-').append(turns + climb.release).append(climb.slack > 0 ? "s" : "").append(at.leg.next.brushed == 0L ? "" : "b" + Long.bitCount(at.leg.next.brushed)).append(' ');
            }
            for (RouteOrderLabel.Bump bump : at.bumps) {
                out.append("w").append(at.leaves() + bump.tick).append(' ');
            }
            out.append(at.tick);
        }
        return out.toString();
    }

    long rounds() {
        long out = 0L;
        for (RouteOrderFlight flight : flights) {
            out += flight.rounds();
        }
        return out;
    }

    long solves() {
        long out = 0L;
        for (RouteOrderFlight flight : flights) {
            out += flight.solved;
        }
        return out;
    }
}

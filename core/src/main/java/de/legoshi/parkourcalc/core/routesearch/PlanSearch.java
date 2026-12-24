package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.TreeMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

public final class PlanSearch {

    private static final boolean SLICES_CLOSE = Boolean.getBoolean("pkc.plan.slicesClose");
    private static final boolean LEADERS = !"false".equals(System.getProperty("pkc.plan.leaders"));
    private static final double OWN_SHARE = Double.parseDouble(System.getProperty("pkc.plan.ownShare", "0.3"));
    private static final long OWN_AT_ONCE = Long.getLong("pkc.plan.ownAtOnceMs", 150L) * 1_000_000L;
    private static final int SURE_STARTS = Integer.getInteger("pkc.plan.sureStarts", 3);
    private static final boolean LAST_TICKS = !"false".equals(System.getProperty("pkc.plan.lastTicks"));
    private static final double SURE_MISS = Double.parseDouble(System.getProperty("pkc.plan.sureMiss", "0.001"));
    private static final int SURE_ROUNDS = Integer.getInteger("pkc.plan.sureRounds", 2);
    private static final boolean SURE_FIRST = Boolean.getBoolean("pkc.plan.sureFirst");
    private static final boolean LIST_CUTS = !"false".equals(System.getProperty("pkc.plan.listCuts"));
    private static final int NEAREST_SURE = Integer.getInteger("pkc.plan.nearestSure", 2);
    private static final int LATER_LENGTHS = Integer.getInteger("pkc.plan.laterLengths", 2);
    private static final long LATER_WORK = Long.getLong("pkc.plan.laterWork", 2_000_000L);
    private static final int LATER_RANK = Integer.getInteger("pkc.plan.laterRank", 12);
    private static final boolean TO_LIMIT = !"false".equals(System.getProperty("pkc.plan.toLimit"));
    private static final double EXTRA_SHARE = Double.parseDouble(System.getProperty("pkc.plan.extraShare", "1.0"));
    private static final int MOST_PULLS = Integer.getInteger("pkc.route.pulls", 6);
    private static final double NO_PULL = 1.0e-7;
    private static final int PULLS_AT_ONCE = Integer.getInteger("pkc.route.pullsAtOnce", 3);
    private static final int PULL_GROWTH = Integer.getInteger("pkc.route.pullGrowth", 1);
    private static final double FAR_PULL = 1.0;
    private static final double LEAST_PULL = 1.0e-9;
    private static final double MOST_RATE = 30.0;
    private static final boolean PULL_RATE = !"false".equals(System.getProperty("pkc.plan.pullRate"));
    private static final int FIRST_WAYS = 40;
    private static final int NEAR_TICKS = Integer.getInteger("pkc.route.nearTicks", 0);
    private static final String NO_WAY = "no way in the map";
    private static final int[] DEEPER = {0, 0, 8};
    private static final boolean OTHER_MAPS = !"false".equals(System.getProperty("pkc.plan.otherMaps"));
    private static final long ODD_ONLY_WORK = Long.getLong("pkc.plan.oddOnlyWork", 400_000L);

    public static final class Config {
        public long maxWork = 60_000_000L;
        public long waterWork = 0L;
        public int threads = 1;
        public boolean solo;
        public long crewWork = Long.MAX_VALUE;
        public BooleanSupplier crewStays = () -> false;
        static final int UNKNOWN = 110;
        public int maxTicks = UNKNOWN;
        boolean eager = !"false".equals(System.getProperty("pkc.route.eager"));
        boolean slices;
        boolean pauses;
        double knownShare = KNOWN_SHARE;
        boolean knownGiven;
        BiPredicate<int[], float[]> accepts;
        public int leastTicks = 1;
        int mapTicks;
        int spare = -1;
        double dive;
        boolean ways = WAYS;
        double spread = Double.parseDouble(System.getProperty("pkc.route.spread", "0"));
        int mostRepeats = Integer.MAX_VALUE;
        boolean coarse;
        int mostAlike = Integer.MAX_VALUE;
        boolean byEntry;
        boolean shares;
        boolean catches = true;
        double eagerMiss = Double.parseDouble(System.getProperty("pkc.route.eagerMiss", "0.01"));
        End end;
        Harvest harvest;
        PlanForward mapped;
        PlanMap view;
        boolean anyTick;
        List<PlanKept.Contact> kept;
        PlanKept.Contact keptCatch;
        List<PlanKept.Contact> shifted;
        int shiftedWide;
        boolean shiftedOpen;
        PlanGuide guide;
        public int extraTicks = 24;
        public int mostPlans = 3000;
        public long listWork = 400_000L;
        public int firstAttempts = 16;
        public int attemptGrowth = 4;
        public int mostStarts = 200;
        public int rounds = 12;
        public int mostTouches = Integer.getInteger("pkc.plan.touches", 12);
        public boolean spreadTouches = !"false".equals(System.getProperty("pkc.route.spreadTouches"));
        public boolean proves;
        public boolean whole = !"false".equals(System.getProperty("pkc.route.whole"));
        public boolean ownOrders = true;
        public boolean waterBeside = !"false".equals(System.getProperty("pkc.route.waterBeside"));
        public boolean byOrder = !"false".equals(System.getProperty("pkc.route.byOrder"));
        public int mostOrders = Integer.getInteger("pkc.route.mostOrders", 16);
        public long orderWork = Long.getLong("pkc.route.orderWork", 400_000L);
        public int quickList = Integer.getInteger("pkc.route.quickList", 2);
        public long orderFrom = Long.getLong("pkc.route.orderFrom", 150_000L);
        public boolean splits = !"false".equals(System.getProperty("pkc.route.splits"));
        boolean siftsGuided = true;
        public PlanTally tally;
        public final List<Given> given = new ArrayList<Given>();
        public BooleanSupplier cancelled = () -> false;
        public boolean siblings;
        public int sameWays = Integer.getInteger("pkc.route.sameWays", 5);
        Given near;
        int nearCatch;
        int expected;
        int nearFrom;
        int nearTo = NEAR_TICKS;
        public BiConsumer<int[], float[]> onRoute;
    }

    public static final class Given {
        final int[] keys;
        final float[] yaws;
        final FastPlayer from;
        final Given then;

        public Given(int[] keys, float[] yaws) {
            this(keys, yaws, null);
        }

        public Given(int[] keys, float[] yaws, FastPlayer from) {
            this(keys, yaws, from, null);
        }

        private Given(int[] keys, float[] yaws, FastPlayer from, Given then) {
            this.keys = keys;
            this.yaws = yaws;
            this.from = from;
            this.then = then;
        }

        Given then(Given next) {
            return new Given(keys, yaws, from, next);
        }
    }

    public static final class Result {
        public boolean covered;
        public boolean found;
        public int ticks = -1;
        public int[] keys;
        public float[] yaws;
        public int firstPossibleTick = -1;
        public long work;
        public long sims;
        public String note = "";
        public final RouteBound bound = new RouteBound();
    }

    interface Harvest {
        double[] kept(FastPlayer player, int[] keys, float[] yaws);
    }

    interface End {
        WindowRows.Target target();

        boolean finish(FastPlayer player, int tick);
    }

    private static final double LANE_LEAD = Double.parseDouble(System.getProperty("pkc.route.laneLead", "4"));
    private static final double POOL_DIVE = 20.0;
    private static final int MOST_ORDER_RANK = 8;
    private static final double MOST_SPARE = 0.95;
    private static final int LEAST_SPARE = 20;
    private static final boolean FEWER_HOPS = !"false".equals(System.getProperty("pkc.route.fewerHops"));
    private static final boolean SKIPS = !"false".equals(System.getProperty("pkc.route.skips"));
    private static final int MOST_SKIPPED = 7;
    private static final int GRABS_AT_ONCE = 16;
    private static final int CLIMB_RANK = 4;
    private static final boolean WAYS = !"false".equals(System.getProperty("pkc.route.ways"));
    private static final int MOST_FURTHER = 60;
    private static final long SCREEN_SHARE = 600L;
    private static final long LIST_SHARE = 6L;
    private static final double UNLIKELY = Double.parseDouble(System.getProperty("pkc.plan.unlikely", "8"));
    private static final double LAG_RANK = Double.parseDouble(System.getProperty("pkc.plan.lagRank", "8"));
    private static final int SAME_AGAIN = 1;
    private static final int MOST_AGAIN = 24;
    private static final int WAIT_FROM = Integer.getInteger("pkc.route.waitFrom", 60000);
    private static final int WAIT_GROWTH = 4;
    private static final int DEAR_SIFT = Integer.getInteger("pkc.plan.dearSift", 4);
    private static final long PLAIN_WORK = Long.getLong("pkc.plan.plainWork", 20_000L);
    private static final long SIFT_FROM = Long.getLong("pkc.route.siftFrom", 1_000L);
    private static final int VARIANT_RANK = 1;
    private static final int MOST_VARIANT_RANK = 8;
    private static final int SPARE_CLIMB_RANK = 3;
    private static final double NEAR_CATCH = 0.03;
    private static final boolean OFF_LADDER = !"false".equals(System.getProperty("pkc.route.offLadder"));
    private static final int FITS_FIRST = Integer.getInteger("pkc.route.fitsFirst", 1);
    private static final boolean SETTLED = !"false".equals(System.getProperty("pkc.route.offLadderTimed"));
    private static final boolean HOPS = !"false".equals(System.getProperty("pkc.route.ladderHops"));
    private static final double HOP_MISS = Double.parseDouble(System.getProperty("pkc.route.ladderHopMiss", "0.7"));
    private static final double HOP_SURE = Double.parseDouble(System.getProperty("pkc.route.ladderHopSure", "0.02"));
    private static final double HOP_UNSEEN = Double.parseDouble(System.getProperty("pkc.route.ladderHopUnseen", "1.0"));
    private static final int HOP_UNSEEN_FROM = Integer.getInteger("pkc.route.ladderHopUnseenFrom", 1);
    private static final double HOP_DIVE = Double.parseDouble(System.getProperty("pkc.route.ladderHopDive", "12"));
    private static final int HOP_DIVES = Integer.getInteger("pkc.route.ladderHopDives", 2);
    private static final boolean HOP_FIRST = !"false".equals(System.getProperty("pkc.route.ladderHopFirst"));
    private static final double HOP_FIRST_MISS = Double.parseDouble(System.getProperty("pkc.route.ladderHopFirstMiss", "0.1"));
    private static final double OFF_LADDER_MISS = Double.parseDouble(System.getProperty("pkc.route.offLadderMiss", "0.5"));
    private static final double NEAR_MISS = Double.parseDouble(System.getProperty("pkc.plan.nearMiss", "0.01"));
    private static final boolean FORGETS = !"false".equals(System.getProperty("pkc.route.forgetsDropped"));
    private static final int NEAR_STARTS = Integer.getInteger("pkc.plan.nearStarts", 2);
    private static final long NEAR_WORK = Long.getLong("pkc.plan.nearWork", 20_000L);
    private static final int SPREAD_RANK = 4;
    private static final double LEAST_SPREAD = Double.parseDouble(System.getProperty("pkc.plan.leastSpread", "0.02"));
    private static final int ROUND_RANK = 1000;
    private static final double FAR_TRY = Double.parseDouble(System.getProperty("pkc.plan.farTry", "0.06"));
    private static final double FAR_TRY_RANK = Double.parseDouble(System.getProperty("pkc.plan.farTryRank", "6"));
    private static final int BESIDE_NEAR = Integer.getInteger("pkc.plan.besideNear", 2);
    private static final double BESIDE_DIVE = Double.parseDouble(System.getProperty("pkc.plan.besideDive", "1"));
    private static final boolean SOONER = !"false".equals(System.getProperty("pkc.plan.sooner"));
    private static final double SOON_MISS = 0.01;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final int TO_GOAL = 0;
    private static final boolean AIMS_WET = !"false".equals(System.getProperty("pkc.route.aimsWet"));
    private static final int BY_LADDER = 1;
    private static final int BESIDE = 2;
    private static final int WHOLE = 3;
    private static final int LEADING = 4;
    private static final int LATE = 5;
    private static final int KIN = 6;
    private static final long KIN_START = 500000000L;
    private static final double KIN_SHARE = Double.parseDouble(System.getProperty("pkc.route.kinShare", "5"));
    static final int LEAP = 7;
    static final int CLIMB_LEAP = 8;
    private static final double LEADING_SHARE = Double.parseDouble(System.getProperty("pkc.route.leadShare", "4"));
    private static final int OFFERED = 9;
    private static final int ODD = 10;
    private static final boolean ODD_OFF_LADDER = !"false".equals(System.getProperty("pkc.route.rareOffLadder"));
    private static final boolean ODD_CORNERS = !"false".equals(System.getProperty("pkc.route.rareCorners"));
    private static final boolean RARE_WET = !"false".equals(System.getProperty("pkc.plan.rareWet"));
    private static final double ODD_SHARE = Double.parseDouble(System.getProperty("pkc.plan.rareShare", "10"));
    private static final double ODD_SOONER = Double.parseDouble(System.getProperty("pkc.plan.rareSooner", "3"));
    private static final double OPENING_FIRST = Double.parseDouble(System.getProperty("pkc.plan.openingFirst", "1"));
    private static final int CATCH_PART = Integer.getInteger("pkc.plan.catchPart", 4);
    private static final double ODD_LATER = Double.parseDouble(System.getProperty("pkc.plan.rareLater", "2"));
    private static final long ODD_FROM = 1_000_000L * Long.getLong("pkc.plan.rareFromMs", 100_000L);
    private static final long NANOS_PER_WORK = 7_000L;
    private static final int DEEP = 11;
    private static final int KNOWN = 12;
    private static final int BEYOND = 13;
    private static final double BEYOND_SHARE = Double.parseDouble(System.getProperty("pkc.plan.laterShare", "3"));
    private static final double KNOWN_SHARE = Double.parseDouble(System.getProperty("pkc.route.knownShare", "3"));
    private static final double DEEP_SHARE = Double.parseDouble(System.getProperty("pkc.route.ladderHopDeep", "2.5"));
    private static final double LATE_SHARE = Double.parseDouble(System.getProperty("pkc.route.lateShare", "8"));
    private static final int MOST_WHOLE = Integer.getInteger("pkc.route.wholes", 2);
    private static final int THREADS_PER_WHOLE = 4;
    private static final boolean WHOLE_SWIMS = !"false".equals(System.getProperty("pkc.route.wholeSwims"));
    private static final double AHEAD = Double.parseDouble(System.getProperty("pkc.route.ahead", "1.5"));
    private static final int WHOLE_TOUCHES = Integer.getInteger("pkc.route.wholeTouches", 2);
    private static final boolean KNOWN_ORDER = !"false".equals(System.getProperty("pkc.route.knownOrder"));
    private static final int LENGTHS_PER_RANK = 4;
    private static final int RANK_PER_NEWER = 2;
    private static final int MOST_ORDERS = 4;
    private static final boolean WHOLE_SOON = !"false".equals(System.getProperty("pkc.route.wholeSoon"));
    private static final double WHOLE_SHARE = Double.parseDouble(System.getProperty("pkc.route.wholeShare", "4"));
    private static final double SECOND_LOOK = 0.01;
    private static final boolean SLOW_LOOKS = !"false".equals(System.getProperty("pkc.route.slowLooks"));
    private static final double BESIDE_SHARE = 10.0;
    private static final double BARREN_SHARE = Double.parseDouble(System.getProperty("pkc.route.barren", "1.0"));
    private static final boolean WET_SOONER = !"false".equals(System.getProperty("pkc.route.wetSooner"));
    private static final double OPENING_SHARE = Double.parseDouble(System.getProperty("pkc.route.opening", "5.0"));
    private static final int MOST_LOST = Integer.getInteger("pkc.plan.mostLost", 100);
    static volatile boolean strict = Boolean.getBoolean("pkc.plan.strict");
    private static final boolean AT_ENTRY = !"false".equals(System.getProperty("pkc.plan.catchAtEntry"));
    private static final double KICK_MISS = Double.parseDouble(System.getProperty("pkc.route.kickMiss", "0.03"));
    private static final double DRY_NEAR = Double.parseDouble(System.getProperty("pkc.route.dryNear", "0.05"));
    private static final int PLANS_PER_TRY = Integer.getInteger("pkc.plan.plansPerTry", 4);
    private static final boolean IN_TURN = !"false".equals(System.getProperty("pkc.route.inTurn"));
    private static final boolean LISTS_ONCE = !"false".equals(System.getProperty("pkc.route.listsOnce"));
    private static final boolean SHARED = !"false".equals(System.getProperty("pkc.plan.lanes"));

    private enum Stage { MAP, LIST, SCREEN, SOLVE }

    private final PlanDull dull = new PlanDull();
    private final PlanStartOdds odds = new PlanStartOdds();
    private final PlanEarlier earlier = new PlanEarlier();
    private final PlanLeads leading = new PlanLeads();
    private static final int AROUND_EXPECTED = 6;
    private static final int EXPECTED_RANK = 8;
    private static final boolean SWEEPS = !"false".equals(System.getProperty("pkc.plan.sweeps"));
    private static final int LATE_KICKS = Integer.getInteger("pkc.plan.lateKicks", 4);
    private static final int EARLIER = Integer.getInteger("pkc.route.earlier", 4);
    private final AtomicInteger put = new AtomicInteger();
    private static final boolean LEADS = !"false".equals(System.getProperty("pkc.route.leads"));
    private final PlanCrew crew;
    private final boolean clocked;
    private final boolean timely;
    private final boolean lastTicks;
    private final List<Thread> joined = new ArrayList<Thread>();
    private boolean closed;
    private final long[] leapNanos = new long[2];
    private long leaptNanos;
    private long climbNanos;
    private final int[] heavyFrom = new int[PlanAlive.Aim.values().length];
    private int splitFrom = Integer.MAX_VALUE;
    private int idlers;
    private boolean ready;
    private Task helping;
    private final PlanStarts starts = new PlanStarts();
    private final Set<List<Integer>> followed = new LinkedHashSet<List<Integer>>();

    private abstract static class Task {
        final Stage stage;
        final PlanLevel level;
        final int round;
        long order;
        long listed;
        double dive;
        int lag;
        boolean waited;
        boolean whole;
        boolean known;
        PlanCorners corner;
        boolean caught;
        PlanLeads.Near near;
        boolean leads;
        boolean kin;
        boolean outlying;

        Task(Stage stage, PlanLevel level, int round) {
            this.stage = stage;
            this.level = level;
            this.round = round;
            this.near = level.root.lead.best;
        }

        Task along(PlanDraft draft) {
            near = level.root.lead.of(draft);
            return this;
        }

        abstract void run(PlanSolver solver, Replay replay);
    }

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final Config config;
    private long ownFrom = -1L;
    private final List<PriorityQueue<Task>> lanes = Arrays.asList(lane(), lane(), lane(), lane(), lane(), lane(), lane(), lane(), lane(), lane(), lane(), lane(), lane(), lane());
    private final long[] spent = new long[2];
    private long mainNanos;
    private long besideNanos;
    private long oddNanos;
    private long beyondNanos;
    private long laterFrom;
    private long leadingNanos;
    private long deepNanos;
    private long offeredNanos;
    private long knownNanos;
    private long lateNanos;
    private long kinNanos;
    private long landedNanos;
    private long wholeNanos;
    private final PlanCrewShare checks = new PlanCrewShare();
    private volatile boolean dryPasses;
    private final List<PlanLevel> levels = new ArrayList<PlanLevel>();
    private final AtomicLong work = new AtomicLong();
    private final AtomicLong sims = new AtomicLong();
    private final AtomicLongArray nanos = new AtomicLongArray(Stage.values().length);
    private final AtomicInteger roots = new AtomicInteger();
    private final Result result = new Result();
    private final Object limits = new Object();
    private volatile int limit;
    private int slowTarget;
    private volatile int goalFrom = Integer.MAX_VALUE;
    private int least;
    private volatile int reached;
    private volatile long[] reachedAt = new long[0];
    private int longer;
    private volatile long crewUntil;
    private volatile long mostWork;
    private volatile int firstPossibleTick = -1;
    private PlanForward usual;
    private volatile int longestTried;
    private volatile PlanMap map;
    private volatile PlanMapped rareWays;
    private List<PlanRoot> twins;
    private PlanTimed timed;
    private int deeper;
    private boolean springs;
    private PlanKept kept;
    private PlanRoot first;
    private boolean doubts;
    private volatile PlanRoot wading;
    private volatile String inOrder = "";
    private final Set<List<Integer>> knownOrders = ConcurrentHashMap.newKeySet();
    private volatile Given offered;
    private volatile boolean later;
    private final List<Task> laterOpens = new ArrayList<Task>();
    private PlanMapped ways;
    private final PlanKicks firstKicks = new PlanKicks();
    private final PlanSpread chains = new PlanSpread();
    private final AtomicInteger grabs = new AtomicInteger();
    private final Map<List<Object>, PlanRoot> opened = new ConcurrentHashMap<List<Object>, PlanRoot>();
    private final Map<List<Object>, Integer> touches = new ConcurrentHashMap<List<Object>, Integer>();
    private PlanForward forward;
    private WindowScene scene;
    private static final int REFUSED_RANK = Integer.getInteger("pkc.route.cornerRank", 12);
    private static final boolean LISTS_STEMS = !"false".equals(System.getProperty("pkc.route.stemList"));
    private static final int SHORT_STAY = Integer.getInteger("pkc.plan.shortStay", 2);
    private static final int SLOW_RANK = Integer.getInteger("pkc.plan.shortStayRank", 3);
    private static final int STEMMED_RANK = Integer.getInteger("pkc.route.stemRank", 30);
    private static final boolean STEMS_BY_LADDERS = "true".equals(System.getProperty("pkc.route.stemLadders"));
    private PlanCorners corners;
    private PlanCorners oddCorners;
    private PlanCatchCorners catches;
    private PlanCorners offLadder;
    private PlanCorners hops;
    private int settledFrom;
    private long orders;
    private int running;
    private int swept;
    private boolean searching;
    private Throwable failure;
    private Throwable firstLost;
    private boolean oddOnly;
    private int lost;
    private int catchLadder = PlanMap.NONE;
    private int catchTick;

    public PlanSearch(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.origin = start.copy();
        origin.onGround &= !origin.inWater && (origin.medium & Movement189.MEDIUM_WATER) == 0;
        this.goal = goal;
        this.config = config;
        this.limit = Math.min(config.maxTicks, WindowRollout.MAX_TICKS) + 1;
        this.crewUntil = config.crewWork;
        this.mostWork = config.maxWork;
        Arrays.fill(heavyFrom, Integer.MAX_VALUE);
        this.clocked = config.threads > 1;
        this.timely = clocked || config.solo;
        this.lastTicks = config.solo && LAST_TICKS;
        this.crew = new PlanCrew(config.threads > 1 ? this::call : null);
    }

    Result slice(long budget) {
        result.found = false;
        if (!searching) {
            mostWork = budget;
            return run();
        }
        mostWork = work.get() + budget;
        crewAndLead();
        result.work = work();
        result.sims = sims.get();
        return result;
    }

    boolean swims() {
        PlanMap known = map;
        return known != null && known.pools.length > 0;
    }

    boolean settle(long budget) {
        mostWork = work.get() + budget;
        if (stopped()) {
            return false;
        }
        if (config.proves && searching && result.bound.triedUnder(limit)) {
            prove();
        }
        return true;
    }

    void rest() {
        mostWork = 0L;
    }

    void rest(long after) {
        mostWork = Math.min(mostWork, work.get() + after);
    }

    private synchronized void call() {
        notifyAll();
    }

    long work() {
        PlanRoot wet = wading;
        return work.get() + (forward == null || forward == config.mapped ? 0L : forward.work()) + (wet == null ? 0L : wet.ways.forward.work());
    }

    int grabs() {
        return grabs.get();
    }

    long sims() {
        return sims.get();
    }

    String note() {
        return result.covered ? describe() : result.note;
    }

    synchronized boolean idle() {
        boolean empty = true;
        for (PriorityQueue<Task> lane : lanes) {
            while (!lane.isEmpty() && lane.peek().level.target >= limit) {
                lane.poll();
            }
            empty &= lane.isEmpty();
        }
        return !searching || empty;
    }

    public void keepCrew() {
        crewUntil = config.crewWork == Long.MAX_VALUE ? Long.MAX_VALUE : Math.max(crewUntil, work.get() + config.crewWork);
    }

    public void shorterThan(int ticks) {
        synchronized (limits) {
            limit = Math.min(limit, ticks);
        }
        goesOn();
    }

    private void goesOn() {
        Task next = null;
        synchronized (this) {
            if (longer > 0 && longer < limit && longer <= least + extra()) {
                next = ahead(longer);
                longer = 0;
            }
        }
        if (next != null) {
            add(next);
        }
    }

    public int longestTried() {
        return longestTried;
    }

    public int firstPossibleTick() {
        return firstPossibleTick;
    }

    public Result run() {
        if (PlanMedium.holds(origin) && goal.needsGround() && config.mapped == null && config.end == null) {
            new PlanMedium(this::worldAt, timeline, origin, goal, config, result, () -> limit).run();
            return result;
        }
        long began = System.nanoTime();
        List<Thread> helpers = crew();
        String gap;
        try {
            gap = prepare();
            gap = gap.equals(NO_WAY) && oddOnly() ? "" : gap;
            nanos.addAndGet(Stage.MAP.ordinal(), System.nanoTime() - began);
            if (gap.isEmpty()) {
                open();
                result.covered = true;
            }
        } finally {
            ready(helpers);
        }
        if (result.covered) {
            search(helpers);
        }
        result.firstPossibleTick = firstPossibleTick;
        result.work = work();
        result.sims = sims.get();
        result.note = result.covered ? describe() + (inOrder.isEmpty() ? "" : ", known order: " + inOrder) : "not covered: " + gap;
        return result;
    }

    private String prepare() {
        timed = config.view != null ? config.view.timed : PlanTimed.of(worldAt(0), timeline, limit, origin, goal.region());
        if (!goal.needsGround()) {
            return "goal in the air";
        }
        boolean swims = origin.inWater || (origin.medium & Movement189.MEDIUM_WATER) != 0;
        if ((origin.medium & ~(Movement189.MEDIUM_LADDER | Movement189.MEDIUM_WATER)) != 0 || origin.inWeb) {
            return "start in a medium";
        }
        String gap = NO_WAY;
        for (int i = 0; i < DEEPER.length && gap.equals(NO_WAY); i++) {
            deeper = DEEPER[i];
            springs = i > 0;
            if (springs && deeper == 0 && map.spring == map.low[1]) {
                continue;
            }
            gap = swims ? NO_WAY : plan(false);
            if (gap.equals(NO_WAY)) {
                usual = i == 0 && !swims ? forward : usual;
                gap = plan(true);
                mostWork = Math.max(mostWork, config.waterWork);
                crewUntil = Math.max(crewUntil, config.waterWork);
            }
        }
        if (!swims && gap.isEmpty() && config.mapped == null && firstPossibleTick >= limit) {
            soonerByWater();
        }
        return gap;
    }

    private void soonerByWater() {
        if (RouteBound.leastByWater(worldAt(0), origin, goal.region()) >= limit) {
            return;
        }
        PlanMap dry = map;
        PlanForward walks = forward;
        int least = firstPossibleTick;
        if (plan(true).isEmpty() && firstPossibleTick < limit) {
            mostWork = Math.max(mostWork, config.waterWork);
            crewUntil = Math.max(crewUntil, config.waterWork);
            return;
        }
        map = dry;
        forward = walks;
        firstPossibleTick = least;
    }

    static PlanForward mapped(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, Config config) {
        PlanSearch search = new PlanSearch(world, timeline, start, goal, config);
        return search.prepare().isEmpty() ? search.ways() : null;
    }

    PlanForward ways() {
        return firstPossibleTick >= 0 ? forward : null;
    }

    PlanForward waysFor(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, int ticks) {
        FastPlayer from = start.copy();
        from.onGround &= !from.inWater && (from.medium & Movement189.MEDIUM_WATER) == 0;
        PlanForward known = this.world == world && this.timeline == null && timeline == null && this.goal == goal && RouteMemory.sameState(origin, from) ? ways() : null;
        return known != null && known.last() > ticks && known.whole() ? known : null;
    }

    private PlanMap drawn(boolean swims) {
        return drawn(swims, springs, false);
    }

    private PlanMap drawn(boolean swims, boolean springs, boolean rare) {
        try {
            PlanMap drawn = new PlanMap(worldAt(0), timed, origin, goal.region(), swims, 0, deeper, springs, rare, new PlanStop(config.cancelled));
            return config.anyTick ? drawn.atAnyTick() : drawn;
        } catch (CancellationException e) {
            return null;
        }
    }

    private String plan(boolean swims) {
        if (config.mapped != null) {
            forward = config.mapped;
            forward.serves(config.cancelled);
            map = config.view != null ? config.view : forward.map;
            limit = Math.min(limit, forward.asked + 1);
            firstPossibleTick = forward.firstGoalTick;
            return "";
        }
        if (RouteBound.outOfReach(origin, goal.region(), limit)) {
            return "goal out of reach";
        }
        map = drawn(swims);
        if (map == null) {
            return "stopped";
        }
        if (swims && !PlanMovesPlunges.may(map)) {
            return NO_WAY;
        }
        if (origin.onGround && map.start < 0) {
            return "no ground under the start";
        }
        if (!map.hasGoal()) {
            return "no ground in the goal";
        }
        int most = Math.max(config.mapTicks, limit - 1);
        forward = new PlanForward(map, Math.max(most, PlanForward.spared(limit - 1)), config.cancelled, crew);
        forward.asked = most;
        firstPossibleTick = forward.seekGoal();
        firstPossibleTick = firstPossibleTick > most ? PlanMap.NONE : firstPossibleTick;
        return firstPossibleTick >= 0 ? "" : config.cancelled.getAsBoolean() ? "stopped" : NO_WAY;
    }

    private void open() {
        FastPlayer low = origin.copy();
        FastPlayer high = origin.copy();
        AABB r = PlanArea.closed(goal.region(), origin);
        low.posX = Math.min(low.posX, r.min.x);
        low.posY = Math.min(low.posY, r.min.y);
        low.posZ = Math.min(low.posZ, r.min.z);
        high.posX = Math.max(high.posX, r.max.x);
        high.posY = Math.max(high.posY, r.max.y);
        high.posZ = Math.max(high.posZ, r.max.z);
        kept = config.shifted != null ? new PlanShifted(config.shifted, config.shiftedWide, config.shiftedOpen, map) : config.kept == null ? null : new PlanKept(config.kept, config.keptCatch, map);
        ways = new PlanMapped(map, forward, false, this::abandoned);
        first = new PlanRoot(origin, new int[0], new float[0], ways, map, null, new ArrayList<Integer>());
        scene = new WindowScene(this::worldAt, new FastPlayer[]{low, high}, timed);
        corners = PlanCorners.ON && config.ownOrders && !config.siblings && !config.slices && config.end == null ? new PlanCorners(scene, new WindowRows.Target(target()), origin, timely) : null;
        oddCorners = corners == null || !ODD_CORNERS ? null : new PlanCorners(scene, new WindowRows.Target(target()), origin, timely);
        catches = PlanCatchCorners.ON && corners != null && map.ladders.length > 0 ? new PlanCatchCorners(scene, new WindowRows.Target(target()), origin, new PlanWholeMap(map, forward, this::abandoned), timed != null, config.threads, () -> limit, this::abandoned) : null;
        settledFrom = timed == null ? 0 : timed.settled();
        WindowScene settled = timed == null || corners == null ? scene : new WindowScene(t -> worldAt(settledFrom), new FastPlayer[]{low, high});
        offLadder = corners == null || !OFF_LADDER || !SETTLED && timeline != null ? null : new PlanCorners(settled, new WindowRows.Target(target()), origin, timely);
        hops = offLadder == null || !HOPS || map.ladders.length == 0 ? null : new PlanCorners(settled, new WindowRows.Target(target()), origin, timely);
        if (hops != null) {
            hops.hops = true;
        }
        least = Math.max(config.leastTicks, Math.max(1, firstPossibleTick));
        if (config.spare >= 0) {
            shorterThan(firstPossibleTick + Math.min(config.spare, Math.max(LEAST_SPARE, (int) (MOST_SPARE * firstPossibleTick))) + 1);
            least = Math.max(firstPossibleTick, limit - 1);
        }
        result.bound.opens(firstPossibleTick);
        for (int skipped = Math.max(1, firstPossibleTick); skipped < least; skipped++) {
            result.bound.cut(skipped);
        }
        helping = helping();
        if (config.ownOrders) {
            add(ahead(least));
        }
        if (config.near != null) {
            caught(config.near);
            if (config.nearCatch > 0 && catchLadder < 0) {
                return;
            }
        }
        for (Given g : config.given) {
            if (config.siblings) {
                resume(g);
            }
            if (!config.siblings || g.keys.length < config.leastTicks) {
                follow(g);
            }
        }
        if (config.whole && !config.siblings && config.near == null && clocked && !config.slices && config.end == null && config.spare < 0 && map.ladders.length > 0 && (WHOLE_SWIMS || map.pools.length == 0)) {
            wholeNanos = nanos.get(Stage.MAP.ordinal()) / (WHOLE_SOON ? config.threads : 1);
            final AtomicInteger lengths = new AtomicInteger(least);
            if (map.pools.length > 0) {
                add(swims(swum()));
            }
            for (int i = 0; map.pools.length == 0 && i < Math.min(MOST_WHOLE, Math.max(1, config.threads / THREADS_PER_WHOLE)); i++) {
                PlanWhole.Config c = new PlanWhole.Config();
                c.onRoute = (keys, yaws) -> found(first, keys, yaws);
                c.mapped = timed == null ? forward : null;
                c.leastTouches = catches == null || map.held != null ? 1 : WHOLE_TOUCHES;
                add(whole(new PlanWhole(world, timeline, origin, goal, c), lengths));
            }
        }
        if (!oddOnly && config.waterBeside && !config.siblings && !config.slices && config.end == null && config.spare < 0 && map.pools.length == 0) {
            besideNanos = timely ? nanos.get(Stage.MAP.ordinal()) : LIST_SHARE * forward.work();
            add(wading());
        }
        if (!oddOnly && config.ownOrders && !config.siblings && !config.slices && config.end == null && config.spare < 0 && map.spring < map.low[1]) {
            besideNanos = Math.max(besideNanos, timely ? nanos.get(Stage.MAP.ordinal()) : LIST_SHARE * forward.work());
            add(springing());
        }
        if (odd()) {
            oddNanos = timely ? nanos.get(Stage.MAP.ordinal()) : LIST_SHARE * forward.work();
            twins = new ArrayList<PlanRoot>();
            add(strange());
        }
    }

    private synchronized void ready(List<Thread> helpers) {
        ready = true;
        searching = result.covered;
        if (searching && offered != null) {
            add(offering(offered));
        }
        notifyAll();
    }

    private void search(List<Thread> helpers) {
        lead(helpers);
        if (!result.found && !stopped() && PlanCarried.intoAWall(worldAt(0), origin)) {
            doubts = true;
            around(forward);
        }
        if (config.proves && result.bound.wasTried(limit) && !stopped()) {
            result.bound.again(second(), limit, this::stopped);
            if (result.bound.triedUnder(limit)) {
                prove();
            } else if (!stopped()) {
                onRims();
            }
        }
    }

    private PlanWhole second() {
        PlanWhole.Config c = new PlanWhole.Config();
        c.possible = SECOND_LOOK;
        c.onlyWithLadder = false;
        c.onRoute = (keys, yaws) -> found(first, keys, yaws);
        c.mapped = timed == null ? forward : null;
        return new PlanWhole(world, timeline, origin, goal, c);
    }

    private void prove() {
        result.bound.doubt(new PlanTrial(worldAt(0), origin, goal.region(), RouteBound.CLOSE, this::stopped).refused(limit));
        String unseen = RouteBound.unseen(worldAt(0), timeline, origin, goal.region(), limit, config.cancelled);
        result.bound.unseen(unseen.isEmpty() ? RouteBound.DETOURS : unseen);
        if (unseen.isEmpty()) {
            PlanForward wide = RouteBound.detours(worldAt(0), origin, goal.region(), limit - 1, map, config.cancelled);
            if (wide != null) {
                around(wide);
                if (stopped() || !result.bound.wasTried(limit)) {
                    return;
                }
                result.bound.again(second(), limit, this::stopped);
            }
            if (stopped() || !onRims()) {
                return;
            }
            result.bound.unseen("");
        }
        int ticks = limit;
        if (ticks <= forward.limit() && unseen.isEmpty() && (!result.found || result.ticks > ticks)) {
            synchronized (limits) {
                limit = ticks + 1;
            }
            add(listing(new PlanLevel(first, ticks, 0, TO_GOAL), 0));
            crewAndLead();
        }
    }

    private PlanWhole swum() {
        final PlanWhole.Config c = new PlanWhole.Config();
        c.onRoute = (keys, yaws) -> found(first, keys, yaws);
        c.mapped = timed == null ? forward : null;
        c.leastTicks = least;
        final PlanWhole search = new PlanWhole(world, timeline, origin, goal, c);
        c.cancelled = () -> {
            search.shorterThan(limit);
            return abandoned();
        };
        return search;
    }

    private Task swims(final PlanWhole search) {
        Task task = new Task(Stage.SOLVE, new PlanLevel(first, least, 0, BY_LADDER), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                if (search.step()) {
                    add(swims(search));
                }
            }
        };
        task.whole = true;
        return task;
    }

    private Task whole(final PlanWhole search, final AtomicInteger lengths) {
        final int target = lengths.getAndIncrement();
        Task task = new Task(Stage.SOLVE, new PlanLevel(first, target, 0, BY_LADDER), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                search.landing(target, () -> target >= limit || abandoned());
                if (lengths.get() < limit && target < least + sureExtra()) {
                    add(whole(search, lengths));
                } else if (SLOW_LOOKS) {
                    slowed();
                }
            }
        };
        task.whole = true;
        return task;
    }

    private synchronized void slowed() {
        final int target = limit - 1;
        if (!result.found || target < firstPossibleTick || target == slowTarget || stopped()) {
            return;
        }
        slowTarget = target;
        PlanWhole.Config c = new PlanWhole.Config();
        c.slows = true;
        c.onRoute = (keys, yaws) -> found(first, keys, yaws);
        c.mapped = timed == null ? forward : null;
        final PlanWhole search = new PlanWhole(world, timeline, origin, goal, c);
        Task task = new Task(Stage.SOLVE, new PlanLevel(first, target, 0, BY_LADDER), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                search.landing(target, () -> target >= limit || abandoned());
                slowed();
            }
        };
        task.whole = true;
        add(task);
    }

    private boolean onRims() {
        PlanForward rims = PlanRim.ON ? PlanRim.ways(map, limit - 1, this::stopped) : null;
        if (rims != null) {
            result.bound.unseen(PlanRim.UNSEEN);
            around(rims);
            if (stopped() || !result.bound.wasTried(limit)) {
                return false;
            }
            result.bound.again(second(), limit, this::stopped);
            result.bound.unseen("");
        }
        return !stopped();
    }

    private void around(PlanForward wide) {
        synchronized (this) {
            map = wide.map;
            forward = wide;
            ways = new PlanMapped(map, forward, false, this::abandoned);
            first = new PlanRoot(origin, new int[0], new float[0], ways, map, null, new ArrayList<Integer>());
            firstPossibleTick = wide.seekGoal();
            goalFrom = Integer.MAX_VALUE;
            opened.clear();
            touches.clear();
        }
        result.bound.again();
        add(ahead(Math.max(1, firstPossibleTick)));
        crewAndLead();
    }

    private PlanLevel opening(PlanRoot root) {
        return OTHER_MAPS ? new PlanLevel(root, 1, least - 1, BY_LADDER) : new PlanLevel(root, least, 0, BY_LADDER);
    }

    private Task springing() {
        PlanRoot shore = new PlanRoot(origin, new int[0], new float[0], new PlanMapped(map, forward, true, this::abandoned), map, null, new ArrayList<Integer>());
        return new Task(Stage.MAP, opening(shore), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                PlanMap deep = drawn(false, true, false);
                if (deep == null || deep.springsFrom == deep.surfaces.length) {
                    return;
                }
                PlanForward bounces = new PlanForward(deep, PlanForward.spared(limit - 1), PlanSearch.this::abandoned, crew);
                PlanRoot root = new PlanRoot(origin, new int[0], new float[0], new PlanMapped(deep, bounces, true, PlanSearch.this::abandoned), deep, null, new ArrayList<Integer>());
                root.springs = true;
                int possible = bounces.seekGoal();
                if (possible >= 0) {
                    open(root, from(possible), 0);
                }
                listed = bounces.work();
            }
        };
    }

    private int from(int possible) {
        if (possible < firstPossibleTick) {
            result.bound.opens(possible);
        }
        return config.spare >= 0 ? Math.max(possible, least) : Math.max(config.leastTicks, Math.max(1, possible));
    }

    private boolean oddOnly() {
        if (!OTHER_MAPS || usual == null) {
            return false;
        }
        PlanMap last = map;
        map = usual.map;
        if (!odd()) {
            map = last;
            return false;
        }
        deeper = DEEPER[0];
        springs = false;
        forward = usual;
        firstPossibleTick = limit;
        oddOnly = true;
        return true;
    }

    private boolean odd() {
        return PlanMovesRare.asked(config.proves) && config.ownOrders && !config.siblings && !config.slices && config.end == null && config.near == null && config.kept == null && config.shifted == null && config.spare < 0 && (RARE_WET || map.pools.length == 0) && (map.ladders.length > 0 || PlanMovesDucks.may(map));
    }

    private Task strange() {
        PlanRoot shore = rare(new PlanRoot(origin, new int[0], new float[0], new PlanMapped(map, forward, true, this::abandoned), map, null, new ArrayList<Integer>()));
        return new Task(Stage.MAP, opening(shore), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                PlanMap odd = drawn(shore.map.pools.length > 0, false, true);
                if (odd == null) {
                    return;
                }
                PlanForward past = new PlanForward(odd, PlanForward.spared(limit - 1), PlanSearch.this::abandoned, crew);
                PlanMapped mapped = new PlanMapped(odd, past, true, PlanSearch.this::abandoned);
                add(growing(rare(new PlanRoot(origin, new int[0], new float[0], mapped, odd, null, new ArrayList<Integer>()))));
            }
        };
    }

    private Task growing(final PlanRoot root) {
        return new Task(Stage.MAP, opening(root), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                PlanForward past = root.ways.forward;
                long before = past.work();
                boolean seeks = past.seeks();
                listed = past.work() - before;
                if (seeks && oddOnly && past.work() > ODD_ONLY_WORK) {
                    result.bound.cut(1);
                    return;
                }
                if (seeks) {
                    add(growing(root));
                    return;
                }
                if (past.firstGoalTick >= 0) {
                    open(root, from(past.firstGoalTick), 0);
                }
                List<PlanRoot> waiting;
                synchronized (opened) {
                    rareWays = root.ways;
                    waiting = twins;
                    twins = null;
                }
                for (PlanRoot caught : waiting) {
                    twin(caught);
                }
            }
        };
    }

    private static PlanRoot rare(PlanRoot root) {
        root.rare = true;
        root.leaps = null;
        return root;
    }

    private void twin(PlanRoot root) {
        final PlanRoot twin = rare(new PlanRoot(root.start, root.keys, root.yaws, rareWays, rareWays.map.holding(root.start, root.touch.ladder).since(root.offset), null, root.order));
        twin.lag = root.lag;
        twin.turn = root.turn;
        add(new Task(Stage.LIST, new PlanLevel(twin, Math.max(from(rareWays.forward.firstGoalTick), root.offset + 1), 0, BY_LADDER), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                open(twin, level.target, 0);
            }
        });
    }

    private void twinned(PlanRoot root) {
        if (root.rare || root.offer != null || root.guide != null || map.ladders[root.touch.ladder].wet() || root.touch.ladder >= first.map.ladders.length) {
            return;
        }
        synchronized (opened) {
            if (twins != null) {
                twins.add(root);
                return;
            }
        }
        if (rareWays != null) {
            twin(root);
        }
    }

    private PlanMap seen(PlanRoot root) {
        return root.rare ? root.map : map;
    }

    private Task wading() {
        PlanRoot shore = new PlanRoot(origin, new int[0], new float[0], new PlanMapped(map, forward, true, this::abandoned), map, null, new ArrayList<Integer>());
        return new Task(Stage.MAP, opening(shore), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                if (RouteBound.leastByWater(worldAt(0), origin, goal.region()) >= limit) {
                    return;
                }
                PlanMap wet = drawn(true);
                if (!PlanMovesPlunges.may(wet)) {
                    return;
                }
                PlanForward swims = new PlanForward(wet, PlanForward.spared(limit - 1), PlanSearch.this::abandoned, crew);
                PlanRoot root = new PlanRoot(origin, new int[0], new float[0], new PlanMapped(wet, swims, true, PlanSearch.this::abandoned), wet, null, new ArrayList<Integer>());
                root.wades = true;
                if (clocked) {
                    soaked(root, wet, swims);
                } else {
                    add(soaking(root, wet, swims));
                }
                listed = swims.work();
            }
        };
    }

    private Task soaking(final PlanRoot root, final PlanMap wet, final PlanForward swims) {
        return new Task(Stage.MAP, opening(root), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                long before = swims.work();
                if (swims.seeks()) {
                    add(soaking(root, wet, swims));
                } else {
                    soaked(root, wet, swims);
                }
                listed = swims.work() - before;
            }
        };
    }

    private void soaked(PlanRoot root, PlanMap wet, PlanForward swims) {
        wading = root;
        map = wet;
        PlanOpening opening = origin.onGround ? null : new PlanOpening(wet, limit - 1);
        for (int target = swims.seekGoal(); target >= 0 && target < limit && !abandoned(); target++) {
            PlanCells[][] remaining = root.remaining(target);
            PlanCells start = origin.onGround ? remaining[target][wet.start] : null;
            if (origin.onGround ? start != null && swims.meets(wet.origin(), start) : opening.possible(remaining, swims.climbs, target, target)) {
                wade(target);
                break;
            }
        }
        Given known = offered;
        if (known != null && over(known) != ways) {
            add(offering(known));
        }
    }

    private void wade(int target) {
        if (target < limit && target <= least + sureExtra()) {
            add(listing(new PlanLevel(wading, target, 0, BY_LADDER, AIMS_WET ? PlanAlive.Aim.TO_LADDER : PlanAlive.Aim.ALL), 0));
        }
    }

    private void crewAndLead() {
        lead(crew());
    }

    private List<Thread> crew() {
        List<Thread> out = new ArrayList<Thread>();
        for (int i = 1; i < config.threads; i++) {
            Thread t = new Thread(() -> work(false), "pkc-route-plan-" + i);
            t.setDaemon(true);
            t.start();
            out.add(t);
        }
        return out;
    }

    void helpers(int count, Function<Runnable, Thread> crew) {
        synchronized (joined) {
            while (!closed && joined.size() < count) joined.add(crew.apply(() -> work(false)));
        }
    }

    private void lead(List<Thread> crew) {
        work(true);
        List<Thread> all = new ArrayList<Thread>(crew);
        synchronized (joined) {
            closed = true;
            all.addAll(joined);
        }
        boolean interrupted = false;
        for (Thread t : all) {
            while (t.isAlive()) {
                try {
                    t.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (failure instanceof CancellationException) {
            throw (CancellationException) failure;
        }
        if (failure != null) {
            throw new IllegalStateException("plan search failed: " + told(failure), failure);
        }
    }

    private static String told(Throwable problem) {
        return problem + (problem.getStackTrace().length == 0 ? "" : " in " + problem.getStackTrace()[0]);
    }

    private List<int[]> contacts(Given given) {
        return PlanOrders.contacts(map, world, this::worldAt, given.from, given.from.onGround ? map.surfaceUnder(given.from) : PlanMap.NONE, given.keys, given.yaws);
    }

    private void follow(Given given) {
        List<int[]> contacts = given.from == null || config.expected == 0 ? PlanOrders.contacts(map, world, this::worldAt, given.from == null ? origin : given.from, given.keys, given.yaws) : contacts(given);
        List<Integer> order = PlanOrders.order(contacts);
        for (Given next = given.then; next != null; next = next.then) {
            order.addAll(PlanOrders.order(contacts(next)));
        }
        if (config.tally != null) {
            config.tally.given(contacts, map);
        }
        follow(order);
        if (KNOWN_ORDER && timed == null && config.knownGiven && lane(order) == BY_LADDER && knownOrders.add(order)) {
            int soonest = Math.max(1, firstPossibleTick);
            PlanRoot root = new PlanRoot(origin, new int[0], new float[0], ways, ways.map, new PlanOrders.Guide(order, 0), new ArrayList<Integer>());
            add(inOrder(root, order, knownOrders.size(), soonest, soonest, new PlanWhole(world, timeline, origin, goal, wholeInOrder(ways))));
        }
        if (config.expected > 0 && FEWER_HOPS) {
            Set<List<Integer>> fewer = new LinkedHashSet<List<Integer>>();
            for (int i = 0; i < order.size(); i++) {
                boolean again = order.get(i) >= 0 && order.get(i) == (i == 0 ? map.start : order.get(i - 1).intValue());
                if (again || SKIPS && i + 1 < order.size() && order.size() <= MOST_SKIPPED) {
                    List<Integer> without = new ArrayList<Integer>(order);
                    without.remove(i);
                    fewer.add(without);
                }
            }
            fewer.forEach(this::follow);
        }
    }

    private void follow(List<Integer> order) {
        if (!followed.add(new ArrayList<Integer>(order))) {
            return;
        }
        PlanRoot root = new PlanRoot(origin, new int[0], new float[0], ways, ways.map, new PlanOrders.Guide(order, 0), new ArrayList<Integer>());
        root.alive = first.alive;
        int from = Math.max(config.leastTicks, Math.max(1, firstPossibleTick));
        int to = Math.max(firstPossibleTick + extra(), config.expected + AROUND_EXPECTED);
        for (int target = from; target < limit && (config.siblings || target <= to); target++) {
            int sooner = target == config.expected ? Math.min(0, from + EXPECTED_RANK - target) : 0;
            add(listing(new PlanLevel(root, target, sooner, lane(order)), 0));
        }
    }

    public synchronized void offer(int[] keys, float[] yaws) {
        shorterThan(keys.length);
        if (offered == null || keys.length < offered.keys.length) {
            offered = new Given(keys, yaws);
            if (searching) {
                add(offering(offered));
            }
        }
    }

    private Task offering(final Given given) {
        return new Task(Stage.LIST, new PlanLevel(first, given.keys.length - 1, -given.keys.length, TO_GOAL), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                PlanMapped over = over(given);
                int soonest = over == ways ? firstPossibleTick : over.forward.seekGoal();
                for (PlanOffer offer : PlanOffer.shorter(over.map, world, PlanSearch.this::worldAt, origin, given, Math.max(1, soonest))) {
                    PlanRoot root = new PlanRoot(origin, new int[0], new float[0], over, over.map, new PlanOrders.Guide(offer.order, 0), new ArrayList<Integer>());
                    root.offer = offer;
                    PlanLevel level = new PlanLevel(root, offer.ticks, offer.rank(), lane(offer.order));
                    if (KNOWN_ORDER && ownFrom < 0L && timed == null && level.lane == BY_LADDER && knownOrders.add(offer.order)) {
                        add(inOrder(root, offer.order, knownOrders.size(), soonest, soonest, new PlanWhole(world, timeline, origin, goal, wholeInOrder(over))));
                    }
                    add(listing(level, 0));
                }
            }
        };
    }

    private PlanMapped over(Given given) {
        PlanRoot wet = wading;
        if (wet == null) {
            return ways;
        }
        for (int[] contact : PlanOrders.contacts(wet.map, world, this::worldAt, origin, given.keys, given.yaws)) {
            if (contact[0] <= PlanOrders.ladder(0) && wet.map.ladders[PlanOrders.ladderOf(contact[0])].wet()) {
                return wet.ways;
            }
        }
        return ways;
    }

    private PlanWhole.Config wholeInOrder(PlanMapped over) {
        PlanWhole.Config c = new PlanWhole.Config();
        c.onRoute = (keys, yaws) -> found(first, keys, yaws);
        c.onlyWithLadder = false;
        c.mapped = timed == null ? over.forward : null;
        return c;
    }

    private Task inOrder(final PlanRoot root, final List<Integer> blocks, final int turn, final int soonest, final int ticks, final PlanWhole search) {
        int newer = knownOrders.size() - turn;
        Task task = new Task(Stage.SOLVE, new PlanLevel(root, ticks, (ticks - soonest) / LENGTHS_PER_RANK + RANK_PER_NEWER * newer, BY_LADDER), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                boolean lands = search.inOrder(blocks, ticks, () -> ticks >= limit || abandoned());
                inOrder = search.note();
                if (!lands && search.covers() && knownOrders.size() - turn < MOST_ORDERS) {
                    add(inOrder(root, blocks, turn, soonest, abandoned() ? ticks : ticks + 1, search));
                }
            }
        };
        task.known = true;
        return task;
    }

    private void caught(Given given) {
        int skips = config.nearCatch;
        for (int[] contact : PlanOrders.contacts(map, world, this::worldAt, origin, given.keys, given.yaws)) {
            if (contact[0] < 0 && skips-- == 0) {
                catchLadder = PlanOrders.ladderOf(contact[0]);
                catchTick = contact[1];
                return;
            }
        }
    }

    private void resume(Given given) {
        int target = Math.max(given.keys.length, config.leastTicks);
        forward.remaining(target);
        forward.remainingWithoutLadders(target);
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        List<Integer> order = new ArrayList<Integer>();
        boolean hung = (origin.medium & Movement189.MEDIUM_LADDER) != 0;
        int last = hung ? map.ladderUnder(origin) : PlanMap.NONE;
        List<Runnable> opened = new ArrayList<Runnable>();
        for (int t = 0; t + 1 < given.keys.length; t++) {
            boolean grounded = p.onGround;
            p.yaw = given.yaws[t];
            movement.world(worldAt(t));
            movement.tick(p, given.keys[t]);
            int ladder = !p.onGround && (WindowScene.holds(p) || WindowScene.kicked(p)) ? map.ladderUnder(p) : PlanMap.NONE;
            boolean wet = ladder >= 0 && map.ladders[ladder].wet();
            boolean grabs = wet || ladder >= 0 && (last < 0 || ladder != last && !map.ladders[last].sameColumn(map.ladders[ladder]));
            int ground = p.onGround && !grounded ? map.surfaceUnder(p) : PlanMap.NONE;
            if (grabs || ground >= 0) {
                order = new ArrayList<Integer>(order);
                order.add(grabs ? PlanOrders.ladder(ladder) : ground);
                FastPlayer at = p.copy();
                PlanRoot root = new PlanRoot(at, Arrays.copyOf(given.keys, t + 1), Arrays.copyOf(given.yaws, t + 1), ways,
                        (grabs ? map.holding(at, ladder) : map.standing(at, ground)).since(t + 1), null, order);
                roots.incrementAndGet();
                opened.add(grabs ? () -> open(root, target, 0) : () -> add(listing(new PlanLevel(root, target, 0, TO_GOAL), 0)));
            }
            last = ladder >= 0 ? ladder : p.onGround ? PlanMap.NONE : last;
        }
        for (int i = opened.size() - 1; i >= 0; i--) {
            opened.get(i).run();
        }
    }

    private static int lane(List<Integer> order) {
        for (int contact : order) {
            if (contact < 0) {
                return BY_LADDER;
            }
        }
        return TO_GOAL;
    }

    private synchronized void reaches(int target) {
        if (target <= reached) {
            return;
        }
        long[] at = Arrays.copyOf(reachedAt, Math.max(reachedAt.length, target + 1));
        Arrays.fill(at, reached + 1, target + 1, System.nanoTime());
        reachedAt = at;
        reached = target;
    }

    public long nanosOn(int target) {
        long[] at = reachedAt;
        return target < 0 || target >= at.length ? 0L : System.nanoTime() - at[target];
    }

    private Task ahead(final int target) {
        return new Task(Stage.MAP, new PlanLevel(first, target, behind(target), goalFrom < target ? TO_GOAL : BY_LADDER), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                forward.remaining(target);
                forward.remainingWithoutLadders(target);
                reaches(target);
                if (splitAt(target)) {
                    plan(target, TO_GOAL, PlanAlive.Aim.TO_GOAL, 0L);
                    plan(target, BY_LADDER, PlanAlive.Aim.TO_LADDER, 0L);
                } else {
                    plan(target, IN_TURN && goalFrom < target ? TO_GOAL : level.lane, PlanAlive.Aim.ALL, 0L);
                }
                if (target + 1 < limit && target < least + extra()) {
                    Task next = ahead(target + 1);
                    next.lag = waits(first);
                    add(next);
                } else if (target + 1 < limit) {
                    synchronized (PlanSearch.this) {
                        longer = target + 1;
                    }
                }
            }
        };
    }

    private Task helping() {
        return new Task(Stage.MAP, new PlanLevel(first, 0, 0, TO_GOAL), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                crew.help();
            }
        };
    }

    private synchronized boolean splitAt(int target) {
        return target >= splitFrom;
    }

    private synchronized boolean heavy(PlanLevel level) {
        return level.before > config.orderFrom || level.target > heavyFrom[level.aim.ordinal()];
    }

    private synchronized void heard(int target, PlanAlive.Aim aim, long listed) {
        if (listed > config.orderFrom) {
            heavyFrom[aim.ordinal()] = Math.min(heavyFrom[aim.ordinal()], target);
        }
    }

    private void plan(int target, int lane, PlanAlive.Aim aim, long listed) {
        if (target < limit && target <= least + extra()) {
            PlanLevel level = new PlanLevel(first, target, behind(target), lane, aim);
            level.before = listed;
            synchronized (levels) {
                levels.add(level);
            }
            Task task = expanding(level, 0);
            task.lag = waits(first);
            add(task);
        }
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }

    private FastWorld worldAt(int tick) {
        return timeline == null || timeline.length == 0 ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

    private boolean stopped() {
        return work.get() >= mostWork || config.cancelled.getAsBoolean();
    }

    private boolean abandoned() {
        return config.slices || config.pauses ? config.cancelled.getAsBoolean() : stopped();
    }

    private static PriorityQueue<Task> lane() {
        return new PriorityQueue<Task>(64, Comparator.<Task>comparingDouble(PlanSearch::place)
                .thenComparingLong(t -> t.order));
    }

    private synchronized void raise(PlanLeads.Lead lead, PlanDraft draft) {
        sorted(() -> lead.raise(draft));
    }

    private void kin(PlanRoot root) {
        if (root.lead != PlanLeads.NONE && !root.lead.lands(root.offset)) {
            sorted(() -> root.lead.landed(root.offset));
        }
    }

    private void sorted(Runnable change) {
        List<Task> waiting = new ArrayList<Task>();
        lanes.forEach(waiting::addAll);
        lanes.forEach(PriorityQueue::clear);
        change.run();
        waiting.forEach(this::queue);
    }

    private static double place(Task t) {
        return t.level.rank - (t.leads ? t.near.ahead() : 0.0) - t.dive + ROUND_RANK * t.round + LAG_RANK * (t.lag + t.level.lag + t.level.root.lag);
    }

    private Task next() {
        PriorityQueue<Task> beside = lanes.get(BESIDE);
        PriorityQueue<Task> toGoal = lanes.get(TO_GOAL);
        PriorityQueue<Task> byLadder = lanes.get(BY_LADDER);
        PriorityQueue<Task> leading = lanes.get(LEADING);
        PriorityQueue<Task> late = lanes.get(LATE);
        PriorityQueue<Task> kin = lanes.get(KIN);
        PriorityQueue<Task> deep = lanes.get(DEEP);
        PriorityQueue<Task> beyond = lanes.get(BEYOND);
        boolean shallow = kin.isEmpty() && deep.isEmpty() && beyond.isEmpty();
        boolean alone = beside.isEmpty() && toGoal.isEmpty() && byLadder.isEmpty() && leading.isEmpty() && late.isEmpty() && shallow && (running == 0 || wholeNanos < mainNanos);
        PriorityQueue<Task> odd = lanes.get(ODD);
        boolean quiet = beside.isEmpty() && toGoal.isEmpty() && byLadder.isEmpty() && leading.isEmpty() && late.isEmpty() && shallow;
        if (!odd.isEmpty() && (quiet ? lanes.get(WHOLE).isEmpty() || oddNanos <= wholeNanos : oddMay())) {
            return odd.poll();
        }
        if (!lanes.get(WHOLE).isEmpty() && (alone || wholeNanos * WHOLE_SHARE < mainNanos)) {
            return lanes.get(WHOLE).poll();
        }
        PriorityQueue<Task> known = lanes.get(KNOWN);
        if (!known.isEmpty() && (knownNanos * config.knownShare <= mainNanos + offeredNanos || toGoal.isEmpty() && byLadder.isEmpty() && lanes.get(OFFERED).isEmpty())) {
            return known.poll();
        }
        if (!lanes.get(OFFERED).isEmpty() && ((ownFrom >= 0L ? offeredNanos <= OWN_AT_ONCE + OWN_SHARE * (mainNanos - ownFrom) : offeredNanos <= PlanOffer.SHARE * mainNanos) || toGoal.isEmpty() && byLadder.isEmpty())) {
            return lanes.get(OFFERED).poll();
        }
        PriorityQueue<Task> leap = leaping();
        boolean noLadder = byLadder.isEmpty() && leading.isEmpty() && late.isEmpty() && shallow;
        boolean leaps = !leap.isEmpty() && PlanLeaps.after(clocked, timely) + leaptNanos * (noLadder ? PlanLeaps.SHARE : PlanLeaps.LADDER_SHARE) <= mainNanos && (leap != lanes.get(CLIMB_LEAP) || climbsMay());
        if (leaps && corners != null && leaptNanos <= corners.spent()) {
            return leap.poll();
        }
        boolean waits = running == 0 && toGoal.isEmpty() && byLadder.isEmpty() && leading.isEmpty() && late.isEmpty() && shallow && leap.isEmpty();
        PlanCorners.Ask ask = offLadder == null ? null : offLadder.next(mainNanos, waits, limit, result.found);
        ask = ask == null && hops != null ? hops.next(mainNanos, waits, limit, result.found) : ask;
        ask = ask == null && corners != null ? corners.next(mainNanos, waits, limit, result.found) : ask;
        ask = ask == null && oddCorners != null ? oddCorners.next(oddNanos, waits, limit, result.found) : ask;
        if (ask != null) {
            return corner(ask);
        }
        PlanCatchCorners.Ask caught = catches == null ? null : catches.next(mainNanos / Math.max(lastTicks && nothingKnown() ? CATCH_PART : 1, config.threads) - checks.running(System.nanoTime()), waits, reached, limit, result.found);
        if (caught != null) {
            return corner(caught);
        }
        if (!beside.isEmpty()) {
            boolean opens = beside.peek().stage == Stage.MAP;
            boolean idle = toGoal.isEmpty() && byLadder.isEmpty() && leading.isEmpty() && late.isEmpty() && shallow && (running == 0 || !opens);
            if (idle || besideNanos * besideShare(beside.peek().level.target, opens) < mainNanos) {
                return beside.poll();
            }
        }
        if (leaps || !leap.isEmpty() && toGoal.isEmpty() && byLadder.isEmpty() && leading.isEmpty()) {
            return leap.poll();
        }
        if (!kin.isEmpty() && (toGoal.isEmpty() && byLadder.isEmpty() || kinNanos * KIN_SHARE <= mainNanos - landedNanos)) {
            return kin.poll();
        }
        if (!deep.isEmpty() && (toGoal.isEmpty() && byLadder.isEmpty() || deepNanos * DEEP_SHARE <= mainNanos)) {
            return deep.poll();
        }
        if (!leading.isEmpty() && (toGoal.isEmpty() && byLadder.isEmpty() || leadingNanos * LEADING_SHARE <= mainNanos)) {
            return leading.poll();
        }
        if (!late.isEmpty() && (toGoal.isEmpty() && byLadder.isEmpty() || lateNanos * LATE_SHARE <= mainNanos)) {
            return late.poll();
        }
        if (!beyond.isEmpty() && (toGoal.isEmpty() && byLadder.isEmpty() || beyondNanos * BEYOND_SHARE <= mainNanos - laterFrom)) {
            return beyond.poll();
        }
        if (toGoal.isEmpty() || byLadder.isEmpty()) {
            Arrays.fill(spent, 0L);
            return toGoal.isEmpty() ? byLadder.poll() : toGoal.poll();
        }
        boolean behind = place(byLadder.peek()) >= place(toGoal.peek()) + LANE_LEAD;
        return behind || spent[TO_GOAL] <= spent[BY_LADDER] ? toGoal.poll() : byLadder.poll();
    }

    private double besideShare(int target, boolean opens) {
        if (WET_SOONER && !opens && wading != null && target < firstPossibleTick) {
            double sooner = target / (double) firstPossibleTick;
            return sooner * sooner;
        }
        double share = dryPasses ? BESIDE_SHARE : opens ? OPENING_SHARE : BARREN_SHARE;
        return opens && lastTicks && nothingKnown() ? Math.min(share, OPENING_FIRST) : share;
    }

    private PriorityQueue<Task> leaping() {
        PriorityQueue<Task> direct = lanes.get(LEAP);
        PriorityQueue<Task> climbs = lanes.get(CLIMB_LEAP);
        if (direct.isEmpty() || climbs.isEmpty()) {
            Arrays.fill(leapNanos, 0L);
            return climbs.isEmpty() ? direct : climbs;
        }
        return leapNanos[0] <= leapNanos[1] || !climbsMay() ? direct : climbs;
    }

    private boolean oddMay() {
        Task task = lanes.get(ODD).peek();
        if (lastTicks && ODD_SOONER > 0.0 && task.stage != Stage.MAP && task.level.target < firstPossibleTick) {
            return oddNanos < ODD_SOONER * mainNanos;
        }
        long late = Math.max(0L, mainNanos - (timely ? ODD_FROM : ODD_FROM / NANOS_PER_WORK));
        return oddNanos < (mainNanos - late) / ODD_SHARE + late / ODD_LATER;
    }

    private boolean climbsMay() {
        return climbNanos * PlanLeaps.CLIMB_SHARE <= mainNanos;
    }

    private Task corner(PlanCorners.Ask ask) {
        Task out = new Task(Stage.SOLVE, new PlanLevel(ask.root, ask.target, 0, TO_GOAL), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                if (ask.plan.grab == null) {
                    replay.corners(ask.by).answer(ask);
                    return;
                }
                replay.toward(ask.plan);
                replay.corners().answer(ask);
                if (replay.touch != null) {
                    touched(level, ask.plan, replay.touch, 0);
                }
            }
        };
        out.corner = ask.by;
        return out;
    }

    private Task corner(PlanCatchCorners.Ask ask) {
        Task out = new Task(Stage.SOLVE, new PlanLevel(first, ask.target, 0, BY_LADDER), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                replay.catches().answer(ask);
            }
        };
        out.caught = true;
        return out;
    }

    private synchronized void add(Task task) {
        task.order = orders++;
        task.dive += HOP_DIVE * Math.min(HOP_DIVES, task.level.root.hopped) + config.dive * task.level.root.offset + POOL_DIVE * task.level.root.pools + (task.level.root.offer == null ? 0 : task.level.root.offset);
        if (config.threads > 2 && task.level.root == first && task.round == 0 && (task.stage == Stage.MAP || task.stage == Stage.LIST)) {
            task.dive += AHEAD;
        }
        queue(task);
        if (idlers > 0) {
            notify();
        }
    }

    private void queue(Task task) {
        task.leads = !task.whole && task.level.root.offer == null && !task.level.root.ways.beside && !task.level.leaps() && task.near.ahead() > 0.0;
        task.kin = !task.whole && task.level.root.offer == null && !task.level.root.ways.beside && !task.level.leaps() && task.level.root.lead.lands(task.level.root.offset);
        task.outlying = BEYOND_SHARE > 0.0 && !task.level.leaps() && later && nothingKnown() && task.level.target > firstPossibleTick + usualExtra();
        lanes.get(task.whole ? WHOLE : task.known ? KNOWN : task.level.root.offer != null ? OFFERED : task.level.root.rare ? ODD : task.level.root.ways.beside ? BESIDE : task.outlying ? BEYOND : task.kin ? KIN : task.level.root.hopped > 0 && !task.level.leaps() ? DEEP : task.leads ? task.level.root.lead.late ? LATE : LEADING : task.level.leaps() ? task.level.leapLane() : SHARED ? task.level.lane : TO_GOAL).add(task);
    }

    private synchronized Task take(boolean lead) {
        while (true) {
            if (!lead && work.get() >= crewUntil && !config.crewStays.getAsBoolean()) {
                return null;
            }
            if (failure != null || stopped() || config.slices && result.found) {
                if (!config.slices && !config.pauses) {
                    lanes.forEach(PriorityQueue::clear);
                }
                notifyAll();
                return null;
            }
            if (crew.waiting()) {
                running++;
                return helping;
            }
            if (!later && work.get() >= LATER_WORK) {
                goesLater();
            }
            sweep();
            Task task = next();
            if (task != null) {
                if (task.level.target < limit) {
                    running++;
                    if (!task.whole) {
                        longestTried = Math.max(longestTried, task.level.target);
                    }
                    if (task.caught) {
                        checks.begins(System.nanoTime());
                    }
                    return task;
                }
                continue;
            }
            if (running == 0 && goesLater()) {
                continue;
            }
            if (running == 0) {
                result.bound.tried(Math.min(limit, Math.max(firstPossibleTick + usualExtra(), Math.min(reached, firstPossibleTick + extra())) + 1));
                notifyAll();
                return null;
            }
            try {
                idlers++;
                wait(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } finally {
                idlers--;
            }
        }
    }

    private void sweep() {
        int now = limit;
        if (SWEEPS && now != swept) {
            swept = now;
            for (PriorityQueue<Task> lane : lanes) {
                lane.removeIf(task -> task.level.target >= now);
            }
        }
    }

    private boolean starts() {
        while (true) {
            boolean helps = crew.waiting();
            if (helps) {
                crew.help();
            }
            synchronized (this) {
                if (ready) {
                    return result.covered;
                }
                if (!helps && !crew.waiting()) {
                    try {
                        wait(100L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
            }
        }
    }

    private synchronized void finished(Task task, long took, Throwable problem) {
        running--;
        if (task.caught) {
            catches.took(took);
            checks.ends(System.nanoTime(), took);
        } else if (task.known) {
            knownNanos += took;
        } else if (task.corner == null && task.level.root.offer != null) {
            offeredNanos += took;
        } else if (task.corner == null && task.level.root.rare) {
            oddNanos += took;
        } else if (task.corner == null && task.level.root.ways.beside) {
            besideNanos += took;
        } else if (task.whole) {
            wholeNanos += took;
        } else if (task.level.leaps()) {
            leaptNanos += took;
            climbNanos += task.level.leapLane() == CLIMB_LEAP ? took : 0L;
            leapNanos[task.level.leapLane() - LEAP] += took;
        } else if (task.corner == null && task.outlying && !(lanes.get(TO_GOAL).isEmpty() && lanes.get(BY_LADDER).isEmpty())) {
            beyondNanos += took;
        } else if (task.corner == null) {
            mainNanos += took;
            if (task.kin) {
                kinNanos += took;
            } else if (task.level.root.hopped > 0) {
                deepNanos += took;
            } else if (task.leads) {
                if (task.level.root.lead.late) {
                    lateNanos += took;
                } else {
                    leadingNanos += took;
                }
            } else {
                spent[task.level.lane] += took;
            }
        }
        if (problem instanceof RuntimeException && (task.stage != Stage.MAP || task.level.root != first) && !strict && lost < MOST_LOST) {
            lost++;
            firstLost = firstLost == null ? problem : firstLost;
            result.bound.cut(1);
        } else if (problem != null && failure == null) {
            failure = problem;
        }
        if (running == 0 || failure != null) {
            notifyAll();
        }
    }

    private void work(boolean lead) {
        if (!starts()) {
            return;
        }
        final int[] current = {Integer.MAX_VALUE};
        Replay replay = new Replay();
        PlanSolver solver = solver(replay, current);
        for (Task task = take(lead); task != null; task = take(lead)) {
            current[0] = task.level.target;
            replay.start(task.level);
            solver.startAt(task.level.root.start, task.level.root.offset);
            long workBefore = solver.work() + replay.work();
            long simsBefore = solver.sims() + replay.ticks;
            long began = System.nanoTime();
            Throwable problem = null;
            try {
                task.run(solver, replay);
            } catch (RuntimeException | Error e) {
                problem = e;
            }
            long cost = solver.work() + replay.work() - workBefore;
            work.addAndGet(cost);
            long took = System.nanoTime() - began;
            nanos.addAndGet(task.stage.ordinal(), took);
            sims.addAndGet(solver.sims() + replay.ticks - simsBefore);
            if (task.corner != null) {
                task.corner.took(cost, took);
            }
            solver = problem == null ? solver : solver(replay, current);
            finished(task, timely ? took : task.stage == Stage.SCREEN ? cost + SCREEN_SHARE : cost + LIST_SHARE * task.listed, problem);
        }
    }

    private PlanSolver solver(Replay replay, int[] current) {
        PlanSolver solver = new PlanSolver(scene, origin, config.end == null ? new WindowRows.Target(target()) : config.end.target(), replay, odds,
                () -> current[0] >= limit || abandoned());
        solver.keepsTurns &= !config.slices;
        return solver;
    }

    private double[] target() {
        AABB r = goal.region();
        double wide = 1.0e6;
        return new double[]{finite(r.min.x, origin.posX - wide), finite(r.max.x, origin.posX + wide),
                finite(r.min.z, origin.posZ - wide), finite(r.max.z, origin.posZ + wide)};
    }

    private Task expanding(PlanLevel level, int round) {
        return listing(level, round);
    }

    private Task ordering(final PlanLevel level, final int round) {
        return new Task(Stage.LIST, level, round) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                PlanRoot root = level.root;
                int ticks = level.target - root.offset;
                PlanOrderTree tree = new PlanOrderTree(root.map, alive(level, round), ticks, root.ways.catches, config.mostOrders << round, config.orderWork << 2 * round,
                        () -> level.target >= limit || stopped());
                tree.grow();
                listed = tree.work();
                work.addAndGet(tree.work());
                tree.orders.sort(Comparator.<PlanOrderTree.Order>comparingInt(o -> o.repeats).thenComparingInt(o -> -o.room));
                int place = 0;
                for (PlanOrderTree.Order order : tree.orders) {
                    int later = later(place++);
                    if (level.orders.add(order.contacts)) {
                        PlanRoot guided = root.along(order.contacts);
                        guided.alive = root.alive;
                        PlanLevel along = new PlanLevel(guided, level.target, level.extra + later, lane(order.contacts), level.aim);
                        along.leaves = order.leaves;
                        along.all = level.all;
                        along.lag = level.lag;
                        add(listing(along, round));
                    }
                }
                if (tree.cut && round + 1 < config.rounds) {
                    add(ordering(level, round + 1));
                } else if (tree.cut) {
                    result.bound.cut(level.target);
                }
                if (round == 0 && !level.all) {
                    everything(level, tree.late());
                }
                if (round == 0 && !level.all && root != first && root != wading) {
                    open(root, level.target + 1, level.extra);
                }
            }
        };
    }

    private static final int BARREN_FROM = Integer.getInteger("pkc.route.barrenFrom", 4000);
    private static final long LEADS_ON = Long.MIN_VALUE / 2;
    private final Map<List<Integer>, AtomicLong> barren = new ConcurrentHashMap<List<Integer>, AtomicLong>();

    private AtomicLong barren(PlanRoot root) {
        if (BARREN_FROM <= 0 || root.rare || root.touch == null || map.ladders[root.touch.ladder].wet()) {
            return null;
        }
        PlanLadder ladder = map.ladders[root.touch.ladder];
        return barren.computeIfAbsent(Arrays.asList(ladder.x, ladder.z), k -> new AtomicLong());
    }

    public static void letIdleGo() {
        RouteBeamRoom.sweep();
    }

    public static void letGo() {
        PlanSpares.drop();
        RouteBeamRoom.drop();
    }

    public boolean pairsOpen() {
        PlanCatchCorners own = catches;
        return own != null && own.pairsOpen();
    }

    private boolean waitsForBetter(PlanRoot root) {
        AtomicLong spent = barren(root);
        int lag = 0;
        for (long most = BARREN_FROM; spent != null && spent.get() > most; most *= WAIT_GROWTH) {
            lag++;
        }
        if (lag <= root.barrenLag) {
            return false;
        }
        root.lag += lag - root.barrenLag;
        root.barrenLag = lag;
        return true;
    }

    private void passed(PlanRoot root) {
        AtomicLong spent = barren(root);
        if (spent != null) {
            spent.set(LEADS_ON);
            root.lag -= root.barrenLag;
            root.barrenLag = 0;
        }
    }

    private boolean overtaken(PlanRoot root) {
        if (!LEADS || EARLIER == 0 || root.rare || root.offer != null || root.touch == null || root.waited || map.ladders[root.touch.ladder].wet() || !earlier.holds(map.ladders[root.touch.ladder], root.offset, root.start.posY)) {
            return false;
        }
        root.waited = true;
        root.lag += EARLIER;
        return true;
    }

    private Task listing(final PlanLevel level, final int round) {
        return new Task(Stage.LIST, level, round) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                PlanRoot root = level.root;
                if (overtaken(root) || waitsForBetter(root)) {
                    add(listing(level, round));
                    return;
                }
                if (config.byOrder && round == 0 && root == first && heavy(level)) {
                    if (splits(level)) {
                        split(level, config.orderFrom + 1L, 0L);
                    } else {
                        add(ordering(level, round));
                    }
                    return;
                }
                PlanTree tree = grown(level, round);
                if (round == 0 && root == first && !level.all) {
                    heard(level.target, level.aim, tree.work());
                }
                if (round == 0 && tree.cut && splits(level)) {
                    listed = tree.work();
                    dropped(level, tree);
                    split(level, tree.work(), LISTS_ONCE && tree.grabs.isEmpty() ? Math.max(tree.work(), config.orderFrom + 1L) : 0L);
                    return;
                }
                if (round == 0 && root == wading) {
                    wade(level.target + 1);
                } else if (round == 0 && root == first && !level.all && (tree.stemmed > 0 || !tree.plans.isEmpty())) {
                    goalFrom(level.target);
                }
                listed = tree.work();
                boolean sorts = config.byOrder && root.guide == null && !root.rare;
                if (sorts && tree.cut) {
                    dropped(level, tree);
                    add(ordering(level, round));
                    return;
                }
                share(level, round, tree);
                stemmed(level, tree);
                if (round == 0 && !level.all && root.guide == null) {
                    everything(level, tree.late);
                }
                if (round == 0 && !level.all && root != first && root != wading && (root.guide == null || root.guide.depth > 0)) {
                    open(root, level.target + 1, level.extra + (tree.plans.isEmpty() && !tree.grabs.isEmpty() && !(LEADERS && root.lead != PlanLeads.NONE && !root.lead.late) ? 1 : 0));
                }
            }
        };
    }

    private void leap(PlanLevel level) {
        PlanRoot root = level.root.plain;
        if (root.leaps == null || level.target + 1 >= limit || level.target >= least + config.extraTicks) {
            return;
        }
        for (PlanLeaps.Leap leap : root.leaps.after(level.target, level.lane == LEAP ? level.root.guide.order : null)) {
            PlanLevel next = new PlanLevel(root.along(leap.order), leap.target, leap.lands - leap.target, LEAP, lane(leap.order) == TO_GOAL ? PlanAlive.Aim.TO_GOAL : PlanAlive.Aim.TO_LADDER);
            next.root.alive = root.alive;
            next.leaves = leap.leaves;
            add(listing(next, 0));
        }
    }

    private boolean stretches(PlanLevel level, PlanDraft draft) {
        PlanRoot root = level.root;
        if (root.leaps == null || draft.grab != null && (!PlanLeaps.CATCHES || root.map.ladders[draft.grab.ladder].wet())) {
            return false;
        }
        if (root.offset > 0) {
            return PlanLeaps.HELD && root.leapt && !root.ways.beside && root.pools == 0 && root.kick == null;
        }
        return root == first || level.lane == LEAP || root.guide != null;
    }

    private static List<PlanDraft> catches(PlanTree tree) {
        List<PlanDraft> out = new ArrayList<PlanDraft>(tree.grabs);
        out.sort(Comparator.comparingInt(d -> -d.room));
        return out.subList(0, Math.min(PlanLeaps.MOST_CATCHES, out.size()));
    }

    private static void dropped(PlanLevel level, PlanTree tree) {
        if (FORGETS) {
            level.root.grabs.forget(tree.grabs, level.target - level.root.offset);
        }
    }

    private boolean splits(PlanLevel level) {
        return config.byOrder && config.splits && level.root == first && level.aim == PlanAlive.Aim.ALL;
    }

    private synchronized void goalFrom(int target) {
        goalFrom = Math.min(goalFrom, target);
    }

    private synchronized void splitFrom(int target) {
        splitFrom = Math.min(splitFrom, target);
    }

    private void split(PlanLevel level, long listed, long goals) {
        splitFrom(level.target);
        heard(level.target, PlanAlive.Aim.TO_LADDER, listed);
        heard(level.target, PlanAlive.Aim.TO_GOAL, goals);
        plan(level.target, TO_GOAL, PlanAlive.Aim.TO_GOAL, goals);
        plan(level.target, BY_LADDER, PlanAlive.Aim.TO_LADDER, listed);
    }

    private void share(PlanLevel level, int round, PlanTree tree) {
        PlanRoot root = level.root;
        synchronized (level) {
            level.work += tree.work();
            level.cut = tree.cut;
            List<PlanDraft> fresh = level.all ? Collections.<PlanDraft>emptyList() : level.fresh(tree);
            if (level.lane == LEAP && !tree.grabs.isEmpty()) {
                fresh = new ArrayList<PlanDraft>(fresh);
                fresh.addAll(catches(tree));
                grabs.addAndGet(tree.grabs.size());
            }
            level.listed = tree.plans.size();
            level.left = fresh.size();
            double[] turn = config.spread > 0.0 ? chains.turns(fresh, root.order) : null;
            for (int i = 0; i < fresh.size(); i++) {
                tally(level, fresh.get(i), PlanTally.LISTED, 0.0);
                add(later(screening(level, round, fresh.get(i)), turn, i));
            }
            if (fresh.isEmpty()) {
                attempts(level, round);
            }
        }
        if (level.lane != LEAP) {
            climbing(level, round, tree);
        }
    }

    private static int waits(PlanRoot root) {
        int lag = 0;
        for (long most = WAIT_FROM; WAIT_FROM > 0 && root.listed.get() > most; most *= WAIT_GROWTH) {
            lag++;
        }
        return lag;
    }

    private static int later(int place) {
        return Math.min(MOST_ORDER_RANK, 32 - Integer.numberOfLeadingZeros(place));
    }

    private static double climbed(PlanCandidate candidate, int ticks) {
        double least = candidate.roots.isEmpty() ? candidate.nearest() : Double.MAX_VALUE;
        for (PlanRoot root : candidate.roots) {
            Double miss = root.misses.get(ticks);
            least = miss == null ? least : Math.min(least, miss);
        }
        return least;
    }

    private void open(final PlanRoot root, int from, int extra) {
        int usual = root.offer == null ? firstPossibleTick + sureExtra() : root.offer.ticks;
        if (openUntil(root, from, extra, usual) || root.offer != null || !mayGoLater()) {
            return;
        }
        final int beyond = Math.max(from, usual + 1);
        final int rank = extra < LATER_RANK ? extra + LATER_RANK : extra;
        openLater(new Task(Stage.LIST, new PlanLevel(root, beyond, rank, BY_LADDER), 0) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                openUntil(root, beyond, rank, firstPossibleTick + extra());
            }
        });
    }

    private synchronized void openLater(Task task) {
        if (later) {
            add(task);
        } else {
            laterOpens.add(task);
        }
    }

    private boolean mayGoLater() {
        return TO_LIMIT && LATER_LENGTHS > 1 && nothingKnown();
    }

    private synchronized boolean goesLater() {
        if (later) {
            return false;
        }
        List<Task> waiting = new ArrayList<Task>(laterOpens);
        laterOpens.clear();
        if (!mayGoLater()) {
            return false;
        }
        later = true;
        laterFrom = mainNanos;
        goesOn();
        waiting.forEach(this::add);
        return true;
    }

    private boolean openUntil(PlanRoot root, int from, int extra, int last) {
        for (int target = from; target < limit && target <= last && !abandoned(); target++) {
            int ticks = target - root.offset;
            if (root.possible(last, ticks, root.remaining(ticks), work)) {
                if (root.asks(target)) {
                    Task task = expanding(new PlanLevel(root, target, extra, BY_LADDER), 0);
                    task.lag = waits(root);
                    add(task);
                }
                return true;
            }
        }
        return false;
    }

    private PlanEarlier.Late late(PlanLevel level) {
        return EARLIER == 0 || level.all || level.root.rare || level.root.offer != null ? null : earlier.new Late(level.root.map, level.root.offset);
    }

    private void everything(PlanLevel level, PlanEarlier.Late late) {
        if (late != null && late.hid) {
            PlanLevel all = new PlanLevel(level.root, level.target, level.extra, BY_LADDER, level.aim.goals() && level.root == first && config.byOrder ? PlanAlive.Aim.TO_LADDER : level.aim);
            all.all = true;
            all.lag = EARLIER;
            all.before = level.before;
            put.incrementAndGet();
            add(listing(all, 0));
        }
    }

    private static List<Object> place(PlanLevel level) {
        return Arrays.<Object>asList(level.aim, level.target - level.root.offset, level.all);
    }

    private PlanAlive living(PlanLevel level) {
        PlanRoot root = level.root;
        int ticks = level.target - root.offset;
        PlanAlive out = new PlanAlive(level.aim, root.map, level.aim.ladders() ? root.remaining(ticks) : root.ways.forward.remainingWithoutLadders(ticks), ticks, root.ways.forward.climbs, late(level), root.offset == 0, this::abandoned);
        out.until = level.target;
        out.beyond = root.wades ? root.ways.forward.remaining(ticks) : null;
        return out;
    }

    private PlanAlive alive(PlanLevel level, int round) {
        PlanRoot root = level.root;
        List<Object> key = place(level);
        Map<Object, PlanAlive> known = root.alive;
        PlanAlive out;
        boolean fresh;
        synchronized (known) {
            out = known.get(key);
            fresh = out == null;
            if (fresh) {
                out = living(level);
                known.put(key, out);
            }
        }
        out.mask();
        long before = fresh ? 0L : out.work();
        if (round > 0) {
            out.refine();
        }
        if (fresh || round > 0) {
            work.addAndGet(out.work() - before);
        }
        return out;
    }

    private boolean sifts(PlanLevel level) {
        PlanRoot root = level.root;
        return level.lane != LEAP && root.offer == null && config.byOrder && (root.guide != null ? config.siftsGuided : root.offset == 0 || root.listed.get() > SIFT_FROM);
    }

    private PlanTree grown(PlanLevel level, int round) {
        PlanRoot root = level.root;
        long most = level.lane == LEAP ? PlanLeaps.WORK : root.guide == null && config.byOrder ? config.listWork / config.quickList : config.listWork << 2 * round;
        boolean sifts = sifts(level);
        PlanTree tree = null;
        boolean fresh = sifts && round == 0 && !sifted(level);
        if (fresh && root.growsPlain) {
            PlanAlive all = living(level);
            all.sifts = false;
            tree = grown(level, round, all, Math.min(most, PLAIN_WORK));
            if (tree.cut) {
                root.growsPlain = false;
                work.addAndGet(tree.work());
                dropped(level, tree);
                tree = null;
            }
        }
        if (tree == null) {
            PlanAlive alive = sifts ? alive(level, round) : null;
            tree = grown(level, round, alive, most);
            if (fresh && DEAR_SIFT > 0 && !tree.cut) {
                root.growsPlain = alive.work() > DEAR_SIFT * tree.work();
            }
        }
        if (root.springs) {
            tree.plans.removeIf(d -> PlanSprings.misses(root.map, d.path));
            tree.grabs.removeIf(d -> PlanSprings.misses(root.map, d.path));
        }
        if (root.offset > 0 && root.guide == null && !tree.cut) {
            synchronized (root.alive) {
                root.alive.remove(place(level));
            }
        }
        root.listed.addAndGet(tree.work());
        AtomicLong spent = barren(root);
        if (spent != null && tree.plans.isEmpty() && tree.grabs.isEmpty()) {
            spent.addAndGet(tree.work());
        }
        work.addAndGet(tree.work());
        return tree;
    }

    private boolean sifted(PlanLevel level) {
        synchronized (level.root.alive) {
            return level.root.alive.containsKey(place(level));
        }
    }

    private PlanTree grown(PlanLevel level, int round, PlanAlive alive, long most) {
        PlanRoot root = level.root;
        int ticks = level.target - root.offset;
        boolean leaps = level.lane == LEAP;
        PlanTree tree = new PlanTree(root.map, alive == null ? root.remaining(ticks) : alive.mask(), root.ways.forward.remainingWithoutLadders(ticks), ticks, root.ways.forward.climbs, root.deadEnds, root.grabs.upTo(ticks), root::refuses, leaps ? PlanLeaps.PLANS : config.mostPlans << round,
                most, () -> level.target >= limit || abandoned());
        tree.until = level.target;
        tree.beyond = root.wades ? root.ways.forward.remaining(ticks) : null;
        tree.alive = alive;
        tree.late = alive == null ? late(level) : alive.late;
        tree.guide = root.guide;
        tree.kept = kept == null ? null : kept.from(root.offset);
        tree.catches = config.catches ? root.ways.catches : null;
        tree.leaves = root.offer == null ? level.leaves : root.offer.leaves(root.guide.depth, root.offset);
        tree.shares = config.shares;
        tree.stood = config.shares ? stood(root) : tree.stood;
        tree.stems = stems(level);
        tree.cuts = lastTicks && LIST_CUTS;
        tree.coarse = config.coarse && round == 0;
        tree.mostAlike = config.mostAlike == Integer.MAX_VALUE ? config.mostAlike : config.mostAlike << 2 * round;
        tree.byEntry = config.byEntry;
        tree.mostRepeats = config.mostRepeats == Integer.MAX_VALUE ? config.mostRepeats : config.mostRepeats + round;
        if (config.near != null && root.offset == 0) {
            tree.only = this::nearCatch;
            tree.lastCatch = catchLadder < 0 ? 0 : catchTick + config.nearTo;
        }
        tree.rare = root.rare && !root.strange;
        if (root.springs) {
            tree.lastSpring = PlanSprings.last(root.map, root.remaining(ticks), ticks);
        }
        tree.grow();
        return tree;
    }

    private List<Integer> stood(PlanRoot root) {
        List<Integer> out = new ArrayList<Integer>(root.order);
        if (root.offset > 0 && first.map.start >= 0) {
            out.add(first.map.start);
        }
        return out;
    }

    private int usualExtra() {
        return Math.max(config.extraTicks, (int) (EXTRA_SHARE * firstPossibleTick));
    }

    private int behind(int target) {
        return target > least + usualExtra() && nothingKnown() ? LATER_RANK : 0;
    }

    private int extra() {
        return later && nothingKnown() ? LATER_LENGTHS * usualExtra() : sureExtra();
    }

    private int sureExtra() {
        return TO_LIMIT && !nothingKnown() ? Math.max(usualExtra(), limit - firstPossibleTick) : usualExtra();
    }

    private boolean nothingKnown() {
        return limit == Config.UNKNOWN + 1;
    }

    private void climbing(PlanLevel level, int round, PlanTree tree) {
        if (level.root.offer != null) {
            tree.grabs.removeIf(d -> !level.root.offer.touches(level.root.guide.depth, level.root.offset, d));
        }
        if (tree.grabs.isEmpty()) {
            return;
        }
        grabs.addAndGet(tree.grabs.size());
        int extra = level.extra + (tree.plans.isEmpty() && goalFrom > level.target ? 0 : SPARE_CLIMB_RANK);
        Map<Integer, PlanLevel> ranks = new TreeMap<Integer, PlanLevel>();
        Map<List<Integer>, PlanLevel> columns = new LinkedHashMap<List<Integer>, PlanLevel>();
        Map<PlanKey, Integer> variants = new HashMap<PlanKey, Integer>();
        List<PlanLevel> order = new ArrayList<PlanLevel>();
        tree.grabs.sort(Comparator.comparingInt(d -> -d.room));
        int place = 0;
        for (PlanDraft draft : tree.grabs) {
            boolean wet = level.root.map.ladders[draft.grab.ladder].wet();
            int variant = wet ? variants.merge(PlanDeadEnds.way(draft), 1, Integer::sum) - 1 : 0;
            int behind = Math.min(variant * VARIANT_RANK, MOST_VARIANT_RANK) + (draft.climbsAgain ? CLIMB_RANK : 0);
            if (config.ways && !wet) {
                PlanLadder ladder = level.root.map.ladders[draft.grab.ladder];
                columns.computeIfAbsent(Arrays.asList(behind, ladder.x, ladder.z), k -> new PlanLevel(level.root, level.target, extra + behind, BY_LADDER)).ways.add(draft, ladder);
                order.add(null);
                continue;
            }
            int later = behind + (config.spread > 0.0 ? 0 : later(place++ / GRABS_AT_ONCE));
            PlanLevel at = ranks.computeIfAbsent(later, k -> new PlanLevel(level.root, level.target, extra + k, BY_LADDER));
            at.left++;
            order.add(at);
        }
        double[] turn = config.spread > 0.0 ? chains.turns(tree.grabs, level.root.order) : null;
        for (int i = 0; i < order.size(); i++) {
            if (order.get(i) != null) {
                tally(order.get(i), tree.grabs.get(i), PlanTally.LISTED, 0.0);
                add(later(screening(order.get(i), round, tree.grabs.get(i)), turn, i));
            }
        }
        for (PlanLevel at : columns.values()) {
            further(at, round);
        }
    }

    private Predicate<List<PlanTree.Landing>> stems(PlanLevel level) {
        PlanRoot root = level.root;
        boolean ground = root.offset == 0 && root.map.held == null && !root.ways.beside && root.kick == null && (STEMS_BY_LADDERS || root.map.ladders.length == 0);
        return LISTS_STEMS && REFUSED_RANK > 0 && corners != null && ground && !level.late && !level.all ? corners::refusesLastStem : null;
    }

    private void stemmed(PlanLevel level, PlanTree tree) {
        if (tree.stemmed == 0) {
            return;
        }
        PlanLevel late = new PlanLevel(level.root, level.target, level.extra + STEMMED_RANK, level.lane, level.aim);
        late.late = true;
        late.leaves = level.leaves;
        for (PlanDraft draft : tree.plans) {
            late.shared.add(PlanDeadEnds.whole(draft.path));
        }
        add(listing(late, 0));
    }

    private boolean nearCatch(PlanReach.Climb grab) {
        int away = Math.abs(grab.touch - catchTick);
        return away >= config.nearFrom && away <= config.nearTo && catchLadder >= 0 && map.ladders[catchLadder].sameColumn(map.ladders[grab.ladder]);
    }

    private boolean further(PlanLevel level, int round) {
        List<PlanDraft> drafts = level.ways.take(MOST_FURTHER << round);
        level.left = drafts.size();
        for (PlanDraft draft : drafts) {
            tally(level, draft, PlanTally.LISTED, 0.0);
            Task task = screening(level, round, draft);
            task.lag = dull.later(level.root.map, draft);
            add(task);
        }
        return !drafts.isEmpty();
    }

    private void latest(PlanLevel level, int round, PlanDraft last) {
        if (last != null) {
            synchronized (level) {
                level.left++;
            }
            tally(level, last, PlanTally.LISTED, 0.0);
            Task task = screening(level, round, last);
            task.lag = dull.later(level.root.map, last);
            add(task);
        }
    }

    private void beside(PlanLevel level, int round, PlanDraft draft) {
        List<PlanDraft> drafts = level.ways.beside(draft, BESIDE_NEAR);
        synchronized (level) {
            level.left += drafts.size();
        }
        for (PlanDraft other : drafts) {
            tally(level, other, PlanTally.LISTED, 0.0);
            Task task = screening(level, round, other);
            task.dive = BESIDE_DIVE;
            add(task);
        }
    }

    private void screened(PlanLevel level, int round) {
        level.nearest.sort(Comparator.comparingDouble(c -> c.miss));
        for (int i = 0; i < Math.min(PULLS_AT_ONCE, level.nearest.size()); i++) {
            pull(level, level.nearest.get(i));
        }
        level.nearest.clear();
        leap(level);
        level.passed.sort(Comparator.comparingDouble(c -> c.miss));
        level.kicks = spread(level);
        attempts(level, round);
        afterwards(level, round);
    }

    private void afterwards(PlanLevel level, int round) {
        again(level, round);
        if (level.refused.isEmpty()) {
            return;
        }
        PlanLevel late = new PlanLevel(level.root, level.target, level.extra + REFUSED_RANK, level.lane, level.aim);
        late.late = true;
        late.again = level.again;
        late.left = level.refused.size();
        late.listed = late.left;
        List<PlanDraft> drafts = new ArrayList<PlanDraft>(level.refused);
        level.refused.clear();
        for (PlanDraft draft : drafts) {
            add(screening(late, round, draft));
        }
    }

    private void again(PlanLevel level, int round) {
        again(level, round, level.far, PlanTimings.RANK);
        again(level, round, level.slow, SLOW_RANK);
        again(level, round, level.beyond, PlanNearby.RANK);
        again(level, round, level.behind, LATE_KICKS);
    }

    private void again(PlanLevel level, int round, List<PlanDraft> waiting, int rank) {
        if (waiting.isEmpty()) {
            return;
        }
        PlanLevel later = new PlanLevel(level.root, level.target, level.extra + rank, level.lane, level.aim);
        later.again = true;
        later.late = level.late;
        later.left = waiting.size();
        later.listed = later.left;
        List<PlanDraft> drafts = new ArrayList<PlanDraft>(waiting);
        waiting.clear();
        for (PlanDraft draft : drafts) {
            add(screening(later, round, draft));
        }
    }

    private Task later(Task task, double[] turns, int at) {
        task.dive = turns == null ? 0.0 : -config.spread * turns[at];
        return task;
    }

    private void tally(PlanLevel level, PlanDraft draft, int what, double miss) {
        if (config.tally != null) {
            config.tally.count(level.target, PlanOrders.after(level.root.order, draft.path), what, miss, level.root.offset, draft, level.root.guide != null);
        }
    }

    private Task screening(final PlanLevel level, int round, final PlanDraft draft) {
        return new Task(Stage.SCREEN, level, round) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                if (LATE_KICKS > 0 && !level.again && !level.leaps() && kicksLate(level.root, draft.grab)) {
                    latest(level, round, level.ways.passedOver(draft));
                    synchronized (level) {
                        level.behind.add(draft);
                        if (--level.left == 0) {
                            screened(level, round);
                        }
                    }
                    return;
                }
                if (EARLIER > 0 && !waited && !level.all && comesLate(level.root, draft.grab)) {
                    put.incrementAndGet();
                    Task again = screening(level, round, draft);
                    again.waited = true;
                    again.lag = lag + EARLIER;
                    again.dive = dive - HOP_DIVE * Math.min(HOP_DIVES, level.root.hopped) - config.dive * level.root.offset - POOL_DIVE * level.root.pools;
                    add(again);
                    return;
                }
                PlanTimings.Order timings = level.root.timings.of(draft, level.target);
                boolean far = timings.far() && !draft.latest;
                if (PlanTimings.RANK > 0 && !level.again && !level.leaps() && (far || lingers(level.root, draft))) {
                    hopsUnseen(level, draft);
                    latest(level, round, level.ways.passedOver(draft));
                    synchronized (level) {
                        (far ? level.far : level.slow).add(draft);
                        if (--level.left == 0) {
                            screened(level, round);
                        }
                    }
                    return;
                }
                boolean aside = false;
                if (!config.siblings && !level.again && !level.leaps()) {
                    synchronized (level) {
                        aside = level.root.nearby.far(draft);
                        if (aside) {
                            level.beyond.add(draft);
                        }
                    }
                }
                if (aside) {
                    hopsUnseen(level, draft);
                    latest(level, round, level.ways.passedOver(draft));
                    synchronized (level) {
                        if (--level.left == 0) {
                            screened(level, round);
                        }
                    }
                    return;
                }
                boolean stretches = stretches(level, draft);
                PlanLeaps.Screened known = stretches ? level.root.leaps.screened(level.target, draft) : null;
                boolean dead = known != null || level.root.deadEnds.covers(draft.path, 0, draft.ticks) || late(level.root, draft.grab);
                boolean turns = turns(level.root, draft);
                boolean catching = catches != null && catches(level.root, draft.grab) && !PlanMovesRungs.brushed(draft);
                WindowPlan plan = known != null || dead && !turns ? null : PlanCandidate.plan(draft, level.root.map, scene);
                boolean refused = REFUSED_RANK > 0 && turns && !dead && !level.late && plan != null && corners(level.root).first(replay.corners(corners(level.root)), plan, draft, level.root, level.root.rare ? oddNanos : mainNanos) && !PlanMovesRungs.brushed(draft);
                PlanCandidate candidate = known != null ? known.passed : plan == null || dead || refused ? null : new PlanCandidate(plan, draft, level.root.map);
                if (candidate != null && known == null) {
                    candidate.draft = draft;
                    candidate.waited = level.again;
                    if (config.guide != null && kept.from(level.root.offset) instanceof PlanShifted) {
                        config.guide.lead(candidate, level.root.offset, ((PlanShifted) kept.from(level.root.offset)).first());
                    }
                }
                boolean passes = candidate != null && (known != null || solver.screen(candidate));
                if (candidate != null && known == null) {
                    timings.screened(candidate.miss);
                    level.root.nearby.screened(draft, candidate.miss);
                    if (level.root.nearby.closes(draft, candidate.miss)) {
                        List<PlanDraft> back;
                        synchronized (level) {
                            back = level.root.nearby.back(draft, level.beyond);
                            level.left += back.size();
                        }
                        for (PlanDraft other : back) {
                            add(screening(level, round, other));
                        }
                    }
                }
                boolean pulls = known != null ? known.pulled != null : candidate != null && candidate.pull != null && candidate.miss < FAR_PULL;
                double miss = known != null ? known.miss : candidate == null ? Double.MAX_VALUE : candidate.miss;
                dryPasses |= passes && candidate.miss < DRY_NEAR && candidate.grab == null && !level.root.ways.beside;
                tally(level, draft, passes ? PlanTally.PASSED : PlanTally.REFUSED, candidate == null ? Double.NaN : candidate.miss);
                if (candidate != null && known == null && stretches) {
                    level.root.leaps.screened(level.target, draft, new PlanLeaps.Screened(miss, passes ? candidate : null, pulls ? candidate : null));
                    level.root.leaps.tell(PlanOrders.after(Collections.<Integer>emptyList(), draft.path), level.target, candidate.miss, draft);
                }
                if (level.root.by != null && candidate != null && draft.grab == null) {
                    level.root.misses.merge(level.target, candidate.miss, Math::min);
                    if (level.root.lead.nearer(draft, candidate.miss)) {
                        raise(level.root.lead, draft);
                    }
                }
                if (passes) {
                    passed(level.root);
                }
                int tick = passes || candidate == null || config.slices && !SLICES_CLOSE || doubts && level.root.offset == 0 ? -1 : solver.deadEnd(candidate);
                if (tick > 0) {
                    level.root.deadEnds.add(draft.path, tick);
                }
                if (config.eager && passes && candidate.miss < eagerMiss(level.root, candidate)) {
                    tackle(solver, replay, level, candidate, round);
                    if (BESIDE_NEAR > 0 && config.ways && draft.grab != null && candidate.touches.get() == 0) {
                        beside(level, round, draft);
                    }
                }
                if (turns && !refused && plan != null && level.target < limit) {
                    corners(level.root).ask(plan, draft, level.root);
                }
                if (offLadder != null && level.root.offset >= settledFrom && (ODD_OFF_LADDER || !level.root.rare) && plan != null && candidate != null && draft.grab == null && candidate.held != null && level.root.climbs() && (ODD_OFF_LADDER || !candidate.brushes()) && !level.root.map.ladders[candidate.held.ladder].wet()
                        && candidate.miss < OFF_LADDER_MISS && level.target < limit) {
                    offLadder.askOffLadder(plan, draft, level.root, candidate.miss);
                }
                if (hops != null && level.root.offset >= settledFrom && plan != null && candidate != null && level.target < limit && hopsOver(level.root, candidate)) {
                    hops.askHop(plan, draft, level.root, level.target, candidate.miss);
                }
                if (catching && plan != null && level.target < limit) {
                    catches.ask(plan, draft, level.root.map, level.target, candidate == null ? PlanNearby.LOST : candidate.miss);
                }
                if (config.ways && draft.grab != null) {
                    latest(level, round, level.ways.screened(draft, miss));
                    if (!level.root.rare) {
                        dull.screened(level.root.map, draft, passes);
                    }
                }
                synchronized (level) {
                    if (passes) {
                        if (candidate.grab != null && level.root.offer == null) {
                            result.bound.climbs(level.target, slips(level, candidate), () -> climbed(candidate, level.target));
                        }
                        level.passed.add(candidate);
                    }
                    if (refused) {
                        level.refused.add(draft);
                    }
                    if (pulls) {
                        level.nearest.add(known != null ? known.pulled : candidate);
                    }
                    if (--level.left == 0) {
                        screened(level, round);
                    }
                }
            }
        }.along(draft);
    }

    private static boolean hopsOver(PlanRoot root, PlanCandidate c) {
        if (c.grab == null || root.rare || c.brushes() || root.map.ladders[c.grab.ladder].wet()) {
            return false;
        }
        return c.held == null ? HOP_FIRST && root.offset == 0 && c.miss < HOP_FIRST_MISS : root.climbs() && c.miss > HOP_SURE && c.miss < HOP_MISS && !root.map.ladders[c.held.ladder].wet();
    }

    private void hopsUnseen(PlanLevel level, PlanDraft draft) {
        PlanRoot root = level.root;
        if (hops == null || root.offset < settledFrom || HOP_UNSEEN <= 0.0 || draft.grab == null || root.rare || !root.climbs() || level.target >= limit || root.offset > 0 && root.hopped < HOP_UNSEEN_FROM
                || root.map.ladders[draft.grab.ladder].wet() || root.map.ladders[root.map.held.ladder].wet() || root.deadEnds.covers(draft.path, 0, draft.ticks) || PlanMovesRungs.brushed(draft)) {
            return;
        }
        WindowPlan plan = PlanCandidate.plan(draft, root.map, scene);
        if (plan != null) {
            hops.askHop(plan, draft, root, level.target, HOP_UNSEEN);
        }
    }

    private static boolean lingers(PlanRoot root, PlanDraft draft) {
        return SHORT_STAY > 0 && draft.grab == null && root.offset == 0 && !root.map.slows && draft.lingers(SHORT_STAY, root.map.start);
    }

    private boolean comesLate(PlanRoot root, PlanReach.Climb grab) {
        return grab != null && root.offer == null && !root.rare && !map.ladders[grab.ladder].wet() && (root.map.held == null || root.map.held.ladder != grab.ladder)
                && earlier.holds(map.ladders[grab.ladder], root.offset + grab.touch, PlanReach.height(grab.height, map));
    }

    private boolean late(PlanRoot root, PlanReach.Climb grab) {
        return grab != null && !root.rare && map.ladders[grab.ladder].wet() && (root.kickedBefore(grab) || LATE_KICKS == 0 && kicksLate(root, grab));
    }

    private boolean kicksLate(PlanRoot root, PlanReach.Climb grab) {
        return grab != null && !root.rare && map.ladders[grab.ladder].wet() && firstKicks.late(map.ladders[grab.ladder], root.offset + grab.touch, grab.height);
    }

    private int spread(PlanLevel level) {
        Map<List<Integer>, Integer> seen = new HashMap<List<Integer>, Integer>();
        Map<PlanCandidate, Integer> turn = new IdentityHashMap<PlanCandidate, Integer>();
        for (PlanCandidate c : level.passed) {
            boolean wet = c.grab != null && seen(level.root).ladders[c.grab.ladder].wet();
            turn.put(c, wet ? seen.merge(Arrays.asList(c.grab.ladder, c.grab.height, c.grab.touch), 1, Integer::sum) : 1);
        }
        level.passed.sort(Comparator.comparingInt(turn::get));
        return seen.size();
    }

    private boolean shortens() {
        return lastTicks && (SURE_FIRST || !nothingKnown());
    }

    private int rounds(PlanCandidate c, int round) {
        return shortens() && c.miss < SURE_MISS ? round + SURE_ROUNDS : round;
    }

    private void attempts(PlanLevel level, int round) {
        long wanted = config.firstAttempts;
        for (int i = 0; i < round; i++) {
            wanted *= config.attemptGrowth;
        }
        wanted = Math.max(Math.max(wanted, level.kicks), level.listed / PLANS_PER_TRY) - level.attempts;
        List<PlanCandidate> next = new ArrayList<PlanCandidate>();
        for (PlanCandidate c : level.passed) {
            if (open(level, c, round) && !c.hopeless(rounds(c, round))) {
                next.add(c);
            }
        }
        next.sort(Comparator.comparingInt(PlanCandidate::starts));
        List<PlanCandidate> sure = shortens() && level.lane != LEAP ? level.passed.subList(0, Math.min(NEAREST_SURE, level.passed.size())) : Collections.<PlanCandidate>emptyList();
        level.left = 0;
        for (int turn = 0; turn < config.mostStarts && level.left < wanted; turn++) {
            for (PlanCandidate c : next) {
                boolean nearest = turn + c.starts() < SURE_STARTS && sure.contains(c);
                if (c.starts() + turn < config.mostStarts && level.left < wanted && (nearest || starts.pays(c, c.starts() + turn))) {
                    Task task = attempt(level, round, c);
                    task.dive -= c.miss < eagerMiss(level.root, c) ? 0.0 : UNLIKELY;
                    task.dive -= c.miss < FAR_TRY ? 0.0 : FAR_TRY_RANK;
                    task.dive += shortens() && c.miss < SURE_MISS ? ROUND_RANK * round : SOONER && c.held != null && c.grab == null && c.miss < SOON_MISS ? ROUND_RANK * round : 0.0;
                    add(task);
                    level.left++;
                }
            }
        }
        level.attempts += level.left;
        if (level.left == 0) {
            next(level, round);
        }
    }

    private boolean turns(PlanRoot root, PlanDraft draft) {
        return corners != null && draft != null && draft.grab == null && (oddCorners != null && root.rare || !PlanMovesRungs.brushed(draft)) && root.offset == 0 && root.map.held == null && (!root.ways.beside || root.rare && (oddCorners != null || sameFloors(root))) && root.kick == null;
    }

    private boolean sameFloors(PlanRoot root) {
        return root.map.surfaces.length == first.map.surfaces.length;
    }

    private PlanCorners corners(PlanRoot root) {
        return oddCorners == null || !root.rare ? corners : oddCorners;
    }

    private boolean catches(PlanRoot root, PlanReach.Climb grab) {
        return grab != null && !root.ways.beside && !map.ladders[grab.ladder].wet() && root.offset == 0 && root.map.held == null && root.kick == null;
    }

    private boolean open(PlanLevel level, PlanCandidate c, int round) {
        return !(LATE_KICKS > 0 && round == 0 && !c.waited && kicksLate(level.root, c.grab)) && (level.lane != LEAP || c.miss < PlanLeaps.TRIES) && (c.grab == null || c.touches.get() < config.mostTouches && !late(level.root, c.grab));
    }

    private boolean attempt(PlanSolver solver, PlanCandidate candidate, PlanRoot root) {
        int start = candidate.nextStart();
        long until = solver.work() + NEAR_WORK;
        long from = solver.effort();
        boolean ok = solver.attempt(candidate, start, root.twins, root.map);
        starts.tell(candidate, start, ok, solver.effort() - from);
        boolean close = candidate.miss < NEAR_MISS && candidate.touches.get() == 0;
        if (start == 0 && candidate.grab != null && (candidate.nearest() < NEAR_CATCH || close)) {
            for (int more = 0; more < NEAR_STARTS && !ok && solver.work() < until && (close || starts.pays(candidate, candidate.starts())); more++) {
                int further = candidate.nextStart();
                from = solver.effort();
                ok = solver.attempt(candidate, further, root.twins, root.map);
                starts.tell(candidate, further, ok, solver.effort() - from);
            }
        }
        return ok;
    }

    private double eagerMiss(PlanRoot root, PlanCandidate c) {
        return root.ways.beside && c.grab != null && root.map.ladders[c.grab.ladder].wet() ? Math.max(config.eagerMiss, KICK_MISS) : config.eagerMiss;
    }

    private boolean landedOften(PlanLevel level, PlanCandidate candidate) {
        int most = level.root.by == null ? FIRST_WAYS * config.sameWays : config.sameWays;
        return config.siblings && candidate.grab == null && level.root.landed.get() >= most;
    }

    private static boolean slips(PlanLevel level, PlanCandidate candidate) {
        PlanLevel at = level;
        for (PlanCandidate c = candidate; c != null; c = at.root.by, at = at.root.under) {
            if (c.brushes()) {
                return true;
            }
            for (PlanReach.Climb climb : c.draft.climbs) {
                if (climb != null && (climb.slips() || climb.beside >= 0 && at.root.map.ladders[climb.beside].narrow())) {
                    return true;
                }
            }
            if (at.root.under == null) {
                return false;
            }
        }
        return false;
    }

    private boolean fits(Replay replay, PlanLevel level, PlanCandidate way) {
        if (way.fits == null) {
            way.fits = catches == null || !catches(level.root, way.grab) || replay.catches().fits(way);
        }
        return way.fits;
    }

    private boolean tackle(PlanSolver solver, Replay replay, PlanLevel level, PlanCandidate candidate, int round) {
        boolean tries = open(level, candidate, round) && !candidate.harvested && !candidate.hopeless(rounds(candidate, round)) && !landedOften(level, candidate)
                && (round >= FITS_FIRST || fits(replay, level, candidate));
        if (tries) {
            replay.toward(candidate);
            boolean ok = attempt(solver, candidate, level.root);
            if (ok && candidate.grab == null) {
                level.root.landed.incrementAndGet();
            }
            if (replay.landing != null) {
                candidate.harvested = true;
                harvest(solver, replay, candidate);
            }
            tally(level, candidate.draft, ok ? PlanTally.LANDED : PlanTally.TRIED, candidate.nearest());
            if (!ok && candidate.draft != null && candidate.touches.get() == 0 && candidate.roomless() && level.root.offset == 0 && stretches(level, candidate.draft)
                    && level.root.leaps.refuse(PlanOrders.after(Collections.<Integer>emptyList(), candidate.draft.path), level.target, candidate.draft)) {
                leap(level);
            }
            if (candidate.grab == null && level.root.offer == null) {
                result.bound.missed(level.target, slips(level, candidate), candidate.nearest());
            }
            if (replay.touch != null) {
                PlanTouch plain = replay.touch;
                boolean leads = touched(level, candidate, plain, 0);
                if (seen(level.root).ladders[plain.ladder].wet()) {
                    level.root.kicked(new PlanReach.Climb(plain.ladder, 0, 0, plain.keys.length, PlanPool.height(plain.player.posY), PlanReach.NEVER));
                }
                if (leads) {
                    push(solver, replay, candidate, 1.0, PlanSolver.LEAST_PUSH);
                    if (replay.touch != null && replay.touch != plain) {
                        touched(level, candidate, replay.touch, 0);
                    }
                } else if (config.spreadTouches && !level.root.rare && !map.ladders[plain.ladder].wet() && candidate.touches.get() == 1) {
                    for (double way = -1.0; way <= 1.0; way += 2.0) {
                        replay.touch = plain;
                        for (PlanTouch further : push(solver, replay, candidate, way, LEAST_SPREAD)) {
                            touched(level, candidate, further, SPREAD_RANK);
                        }
                    }
                }
            }
        }
        return tries;
    }

    private Task attempt(final PlanLevel level, final int round, final PlanCandidate candidate) {
        return new Task(Stage.SOLVE, level, round) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                boolean tries = tackle(solver, replay, level, candidate, round);
                synchronized (level) {
                    level.attempts -= tries ? 0 : 1;
                    if (--level.left == 0) {
                        next(level, round);
                    }
                }
            }
        }.along(candidate.draft);
    }

    private void next(PlanLevel level, int round) {
        if (further(level, Math.min(round + 1, config.rounds - 1))) {
            return;
        }
        boolean cut = level.cut && level.lane != LEAP;
        if (round + 1 < (level.lane == LEAP && level.root.offset > 0 ? PlanLeaps.HELD_ROUNDS : level.root.offer == null ? config.rounds : PlanOffer.ROUNDS) && (cut || !level.passed.isEmpty())) {
            if (cut) {
                add(listing(level, round + 1));
            } else {
                attempts(level, round + 1);
            }
        } else if (cut && level.root.offer == null) {
            result.bound.cut(level.target);
        }
    }

    private static boolean isNew(PlanMap map, PlanCandidate candidate, int ladder, int tick) {
        PlanReach.Climb held = candidate.held;
        if (held == null || !map.ladders[held.ladder].wet()) {
            return held == null || held.ladder != ladder && !map.ladders[held.ladder].sameColumn(map.ladders[ladder]);
        }
        int into = map.ladders[candidate.grab.ladder].pool;
        boolean atEntry = AT_ENTRY && tick == candidate.grab.touch && into != map.ladders[held.ladder].pool;
        return (tick > candidate.grab.enter || atEntry) && map.ladders[ladder].pool == into;
    }

    private static PlanOrders.Guide next(PlanRoot root, PlanCandidate candidate) {
        return root.guide == null || root.guide.ends(candidate.path.size()) ? null : root.guide.deeper(candidate.path.size());
    }

    private boolean touched(PlanLevel level, PlanCandidate candidate, PlanTouch touch, int later) {
        return touched(level, candidate, touch, later, 0);
    }

    private boolean touched(PlanLevel level, PlanCandidate candidate, PlanTouch touch, int later, int pulls) {
        PlanRoot root = level.root;
        FastPlayer player = touch.player;
        List<Object> place = Arrays.<Object>asList(root.rare, root.offer, next(root, candidate) == null ? Collections.emptyList() : root.guide.order, touch.ladder, root.offset + touch.keys.length, Math.round(player.posY * PlanRoot.PLACES),
                Math.round(player.posX * PlanRoot.PLACES), Math.round(player.posZ * PlanRoot.PLACES), Math.round(player.motionX * PlanRoot.PLACES), Math.round(player.motionZ * PlanRoot.PLACES));
        candidate.touches.incrementAndGet();
        PlanLadder column = seen(root).ladders[touch.ladder];
        boolean leads = LEADS && !root.rare && !column.wet() && earlier.leads(column, root.offset + touch.keys.length, player.posY);
        PlanRoot known;
        PlanRoot next = null;
        synchronized (opened) {
            known = opened.get(place);
            if (known == null) {
                next = caught(level, candidate, touch, pulls, leads);
                opened.put(place, next);
            }
            candidate.roots.add(known == null ? next : known);
        }
        if (known != null) {
            if (known.shorter(level.target)) {
                open(known, level.target, level.extra + later);
            }
            return false;
        }
        if (config.ways && !root.rare && !column.wet()) {
            later += Math.min(MOST_AGAIN, touches.merge(Arrays.<Object>asList(column.x, column.z, root.offset + touch.keys.length), 1, Integer::sum) / SAME_AGAIN);
        }
        open(next, level.target, level.extra + (leads ? 0 : later));
        twinned(next);
        return next.kick != null && !next.kick.behind;
    }

    private PlanRoot caught(PlanLevel level, PlanCandidate candidate, PlanTouch touch, int pulls, boolean leads) {
        PlanRoot root = level.root;
        FastPlayer player = touch.player;
        PlanLadder wall = seen(root).ladders[touch.ladder];
        PlanMapped after = !root.rare && touch.ladder >= root.ways.map.ladders.length ? wading.ways : root.ways;
        PlanRoot next = new PlanRoot(player, joined(root.keys, touch.keys), joined(root.yaws, touch.yaws), after, after.map.holding(player, touch.ladder).since(root.offset + touch.keys.length),
                next(root, candidate), PlanOrders.after(root.order, candidate.path));
        int again = config.ways && !root.rare && !wall.wet() ? PlanDull.again(touches.merge(Arrays.<Object>asList(wall.x, wall.z), 1, Integer::sum)) : 0;
        next.lag = leads ? 0 : again;
        next.leapt = level.leaps();
        next.hopped = HOPS && root.climbs() ? root.hopped + 1 : 0;
        next.lead = root.rare ? PlanLeads.NONE : leading.of(wall, !leads);
        next.strange = root.rare;
        next.offer = next.guide == null ? null : root.offer;
        next.wades = root.wades && !wall.wet() && !PlanMovesPlunges.plunged(candidate.path);
        if (root.rare) {
            rare(next);
        } else if (!wall.wet()) {
            earlier.add(wall, next.offset, player.posY);
        }
        roots.incrementAndGet();
        next.turn = config.spread > 0.0 ? chains.turn(next.order) : 0.0;
        next.kick = wall.wet() ? firstKicks.add(map, wall, player, next.offset) : null;
        next.under = level;
        next.by = candidate;
        next.touch = touch;
        next.pulls = pulls;
        next.pools = root.pools + (wall.wet() && (root.map.held == null || root.map.ladders[root.map.held.ladder].pool != wall.pool) ? 1 : 0);
        next.shorter(level.target);
        return next;
    }

    private void pull(PlanLevel level, final PlanCandidate nearest) {
        final PlanRoot root = level.root;
        if (root.by == null || root.pulls >= MOST_PULLS || nearest.miss < NO_PULL) {
            return;
        }
        final double[] ahead = root.by.grab == null ? null : tangent(seen(root).ladders[root.touch.ladder], nearest.pull);
        if (ahead == null) {
            return;
        }
        double least = 2.0 * nearest.miss * nearest.miss / Math.abs(ahead[0] * nearest.pull[0] + ahead[1] * nearest.pull[1]);
        if (least > FAR_PULL) {
            return;
        }
        final double step = Math.min(FAR_PULL, least * (1 << PULL_GROWTH * root.pulls));
        final double rate = rate(ahead, nearest.pull);
        PlanLevel from = new PlanLevel(root.under.root, level.target, level.extra, BY_LADDER);
        add(new Task(Stage.SOLVE, from, 0) {
            @Override
            void run(PlanSolver solver, final Replay replay) {
                replay.toward(root.by);
                solver.pull(root.by, root.touch.keys, root.touch.yaws, new PlanSolver.Pushed() {
                    @Override
                    public double[] beyond(double step) {
                        replay.touch = null;
                        return new double[]{ahead[0], ahead[1], PlanKicks.reach(ahead, root.touch.player, rate) + step, rate};
                    }

                    @Override
                    public boolean gained() {
                        return replay.touch != null;
                    }
                }, step);
                if (replay.touch != null) {
                    touched(from, root.by, replay.touch, 0, root.pulls + 1);
                }
            }
        });
    }

    private static double rate(double[] ahead, double[] pull) {
        if (!PULL_RATE || pull.length < 4) {
            return WindowRows.AHEAD;
        }
        double place = ahead[0] * pull[0] + ahead[1] * pull[1];
        double speed = ahead[0] * pull[2] + ahead[1] * pull[3];
        return Math.max(0.0, Math.min(MOST_RATE, speed / place));
    }

    private static double[] tangent(PlanLadder wall, double[] pull) {
        double along = wall.normalX != 0 ? pull[1] : pull[0];
        if (wall.wet() || Math.abs(along) < LEAST_PULL) {
            return null;
        }
        double way = along > 0.0 ? -1.0 : 1.0;
        return wall.normalX != 0 ? new double[]{0.0, way} : new double[]{way, 0.0};
    }

    private void harvest(PlanSolver solver, final Replay replay, PlanCandidate candidate) {
        final PlanTouch[] best = {replay.landing};
        final double[] ahead = config.harvest.kept(best[0].player, best[0].keys, best[0].yaws);
        if (ahead == null) {
            return;
        }
        PlanTouch plain = best[0];
        solver.push(candidate, new PlanSolver.Pushed() {
            @Override
            public double[] beyond(double step) {
                replay.landing = null;
                return new double[]{ahead[0], ahead[1], PlanKicks.reach(ahead, best[0].player) + step};
            }

            @Override
            public boolean gained() {
                boolean better = replay.landing != null && PlanKicks.reach(ahead, replay.landing.player) > PlanKicks.reach(ahead, best[0].player);
                best[0] = better ? replay.landing : best[0];
                return better;
            }
        }, PlanSolver.LEAST_PUSH);
        if (best[0] != plain) {
            config.harvest.kept(best[0].player, best[0].keys, best[0].yaws);
        }
    }

    private List<PlanTouch> push(PlanSolver solver, final Replay replay, PlanCandidate candidate, double way, double least) {
        final PlanMap map = seen(replay.root);
        final PlanLadder ladder = map.ladders[replay.touch.ladder];
        final double[] ahead = PlanKicks.ahead(map, ladder, replay.touch.player);
        ahead[0] *= way;
        ahead[1] *= way;
        final PlanTouch[] best = {replay.touch};
        final List<PlanTouch> all = new ArrayList<PlanTouch>();
        solver.push(candidate, new PlanSolver.Pushed() {
            private double got(PlanTouch t) {
                return PlanKicks.reach(ahead, t.player);
            }

            @Override
            public double[] beyond(double step) {
                replay.touch = null;
                return new double[]{ahead[0], ahead[1], got(best[0]) + step};
            }

            @Override
            public boolean gained() {
                boolean better = replay.touch != null && got(replay.touch) > got(best[0]);
                best[0] = better ? replay.touch : best[0];
                if (better) {
                    all.add(replay.touch);
                }
                return better;
            }
        }, least);
        replay.touch = best[0];
        return all;
    }

    private static int[] joined(int[] a, int[] b) {
        int[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static float[] joined(float[] a, float[] b) {
        float[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private synchronized void found(PlanRoot root, int[] keys, float[] yaws) {
        synchronized (limits) {
            if (keys.length >= limit || config.siblings && keys.length < config.leastTicks) {
                return;
            }
            if (config.accepts != null && !config.accepts.test(keys.clone(), yaws.clone())) {
                return;
            }
            limit = config.siblings ? keys.length + 1 : keys.length;
        }
        if (offered != null) {
            offer(keys, yaws);
        }
        result.found = true;
        result.ticks = keys.length;
        result.keys = keys;
        result.yaws = yaws;
        result.bound.landed(keys.length);
        if (KIN_SHARE > 0) {
            landedNanos = Math.max(landedNanos, mainNanos - (long) (kinNanos * KIN_SHARE) - KIN_START);
            kin(root);
        }
        if (config.onRoute != null) {
            config.onRoute.accept(keys.clone(), yaws.clone());
        }
        if (lastTicks && offered == null && root.offer == null) {
            ownFrom = mainNanos;
            offer(keys, yaws);
        }
    }

    private final class Replay implements WindowDescent.Replay {
        final Movement189 movement = Movement189.on(world);
        final WaveSearch.Goal reach = WaveRoute.reach(goal);
        PlanRoot root;
        PlanLevel level;
        PlanCandidate grabbing;
        boolean gained;
        PlanTouch landing;
        PlanTouch touch;
        long ticks;
        private PlanCorners.Desk corners;
        private PlanCorners.Desk oddCorners;
        private PlanCatchCorners.Desk catches;

        PlanCorners.Desk corners() {
            corners = corners == null ? PlanSearch.this.corners.new Desk(this::plays, () -> level.target >= limit || abandoned()) : corners;
            return corners;
        }

        PlanCorners.Desk corners(PlanCorners by) {
            if (by != PlanSearch.this.oddCorners || by == null) {
                return corners();
            }
            oddCorners = oddCorners == null ? by.new Desk(this::plays, () -> level.target >= limit || abandoned()) : oddCorners;
            return oddCorners;
        }

        PlanCatchCorners.Desk catches() {
            catches = catches == null ? PlanSearch.this.catches.new Desk(this::plays, () -> level.target >= limit || abandoned()) : catches;
            return catches;
        }

        long work() {
            return ticks + (corners == null ? 0L : corners.work()) + (oddCorners == null ? 0L : oddCorners.work()) + (catches == null ? 0L : catches.work());
        }

        void start(PlanLevel level) {
            root = level.root;
            this.level = level;
            grabbing = null;
            gained = false;
        }

        void toward(PlanCandidate candidate) {
            grabbing = candidate.grab == null ? null : candidate;
            touch = null;
            landing = null;
        }

        private boolean caught(FastPlayer p, int tick) {
            int ladder = WindowScene.holds(p) || WindowScene.kicked(p) ? seen(root).ladderUnder(p) : PlanMap.NONE;
            return ladder >= 0 && isNew(seen(root), grabbing, ladder, tick);
        }

        private boolean plays(int[] keys, float[] yaws) {
            FastPlayer p = root.start.copy();
            for (int i = 0; i < keys.length; i++) {
                p.yaw = yaws[i];
                movement.world(worldAt(root.offset + i));
                movement.tick(p, keys[i]);
                ticks++;
                if (reach.reached(p)) {
                    found(root, joined(root.keys, Arrays.copyOf(keys, i + 1)), joined(root.yaws, Arrays.copyOf(yaws, i + 1)));
                    return true;
                }
                if (grabbing != null && caught(p, i + 1)) {
                    touch = new PlanTouch(p, seen(root).ladderUnder(p), Arrays.copyOf(keys, i + 1), Arrays.copyOf(yaws, i + 1));
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean lands(WindowRollout rollout) {
            FastPlayer p = root.start.copy();
            for (int i = 0; i < rollout.length; i++) {
                p.yaw = rollout.yaws[i];
                movement.world(worldAt(root.offset + i));
                movement.tick(p, rollout.keys[i]);
                ticks++;
                if (config.end == null ? reach.reached(p) : i == rollout.length - 1 && config.end.finish(p, root.offset + i + 1)) {
                    int[] keys = joined(root.keys, Arrays.copyOf(rollout.keys, i + 1));
                    float[] yaws = joined(root.yaws, Arrays.copyOf(rollout.yaws, i + 1));
                    if (config.harvest != null) {
                        gained = true;
                        landing = new PlanTouch(p, PlanMap.NONE, keys, yaws);
                        return true;
                    }
                    gained = config.siblings || root.offset + i + 1 < limit;
                    found(root, keys, yaws);
                    return true;
                }
                int ladder = grabbing != null && (WindowScene.holds(p) || WindowScene.kicked(p)) ? seen(root).ladderUnder(p) : PlanMap.NONE;
                if (ladder >= 0 && isNew(seen(root), grabbing, ladder, i + 1)) {
                    touch = new PlanTouch(p, ladder, Arrays.copyOf(rollout.keys, i + 1), Arrays.copyOf(rollout.yaws, i + 1));
                    gained = true;
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean gained() {
            return gained;
        }
    }

    private String describe() {
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "first possible %d, reached %d, %d surfaces, %d ladders, %d dead ends, %d grabs, %d touched, %d put back, %.1fM work", firstPossibleTick, reached,
                map.surfaces.length, map.ladders.length, first == null ? 0 : first.deadEnds.size(), grabs.get(), roots.get(), put.get(), result.work / 1.0e6));
        out.append(corners == null ? "" : ", " + corners);
        out.append(oddCorners == null || oddCorners.idle() ? "" : ", rare " + oddCorners);
        out.append(offLadder == null ? "" : ", off ladder " + offLadder);
        out.append(hops == null ? "" : String.format(Locale.ROOT, ", hops %.2f s deep, ", 1.0e-9 * deepNanos) + hops);
        out.append(catches == null ? "" : ", " + catches);
        out.append(lost == 0 ? "" : ", " + lost + " steps lost, first " + told(firstLost));
        for (Stage stage : Stage.values()) {
            out.append(String.format(Locale.ROOT, ", %s %.2f s", stage.name().toLowerCase(Locale.ROOT), nanos.get(stage.ordinal()) / 1.0e9));
        }
        for (PlanLevel level : levels) {
            synchronized (level) {
                if (level.listed > 0 || level.cut) {
                    out.append(String.format(Locale.ROOT, " | %d: %d%s plans, %d pass, %d tries", level.target, level.listed,
                            level.cut ? "+" : "", level.passed.size(), level.attempts - level.left));
                    double nearest = level.nearest();
                    if (nearest < 1.0) {
                        out.append(String.format(Locale.ROOT, ", miss %.4f", nearest));
                    }
                }
            }
        }
        return out.toString();
    }
}

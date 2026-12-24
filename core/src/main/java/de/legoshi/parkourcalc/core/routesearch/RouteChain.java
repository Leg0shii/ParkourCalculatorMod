package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.concurrent.WorkClock;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayDeque;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

public final class RouteChain {

    public static final class Config {
        public double leastLeft;
        public volatile int threads = 1;
        public volatile int growsTo = Integer.getInteger("pkc.route.chainGrowsTo", 0);
        public long windowWork = 200_000L;
        public long sliceWork = 30_000L;
        public int[] corridors = {15, 25, 40};
        public int[] spares = {5, 12, 24};
        public int hopsSpare = 12;
        public double[] descents = {0.6, 0.3};
        public double greed = 3.0;
        public double again = 12.0;
        public double crowd = 3.0;
        public double step = 30.0;
        public double lengthy = 2.0;
        public int handy = 45;
        public double slice = 0.5;
        public double done = 4.0;
        public double beside = 40.0;
        public long patience = 5_000_000L;
        public int fronts = 2;
        public long stretch = 1_000_000L;
        public double deeper = Double.parseDouble(System.getProperty("pkc.route.chainDeeper", "95"));
        public double stalled = 1.5;
        public double shared = 0.5;
        public double frontier = 20.0;
        public int behind = 5;
        public int longer = 8;
        public double alike = 0.7;
        public double seams = RouteChainLean.ON ? RouteChainLean.SEAMS : 0.8;
        public double lends = 1.0;
        public int sight = 40;
        public double waste = Double.parseDouble(System.getProperty("pkc.route.chainWaste", "80"));
        public long further = 60_000L;
        public double room = 0.1;
        public double closer = 0.3;
        public boolean firstOnly;
        public boolean exactEnough = Boolean.getBoolean("pkc.route.exactEnough");
        public boolean exactRefuses = Boolean.getBoolean("pkc.route.exactRefuses");
        public boolean drySwims = "true".equals(System.getProperty("pkc.route.chainDrySwims"));
        public boolean climbs = RouteAtlasFeed.ON;
        public boolean rushes = Boolean.getBoolean("pkc.route.chainRush");
        public boolean growsSoon;
        public boolean plain;
        public double dry = RouteChainOrders.PATIENT;
        public boolean onlyGiven = Boolean.getBoolean("pkc.chain.onlyGiven");
        public boolean guessed;
        public int heads = -1;
        public int open = Integer.getInteger("pkc.route.chainOpen", 1);
        public int openWhenFound = 2;
        public int newest = Integer.getInteger("pkc.route.chainNewest", 2);
        public BooleanSupplier crowded = () -> false;
        RouteChainCrew crew = new RouteChainCrew();
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onRoute;
    }

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public long work;
        public int windows;
        public double left = Double.NaN;
        public boolean dry;
        public String note = "";

        public boolean found() {
            return keys != null;
        }
    }

    static final int STEPPED = 0;
    static final int BUSY = 1;
    static final int DRY = 2;
    private static final boolean CORNERS = !"false".equals(System.getProperty("pkc.route.chainCorners"));
    private static final boolean SURVIVES = !"false".equals(System.getProperty("pkc.route.chainSurvives"));
    private static final int MOST_CRASHES = 20;
    private static final long CORNER_WAIT = 1_500_000_000L;
    private static final int MOST_CLIMBS = 3;
    private static final long IDLE_NANOS = 3_000_000_000L;
    private static final long GIVEN_IDLE_NANOS = 200_000_000L;
    private static final long REST_MILLIS = 20L;
    private static final double WORK_PER_NANO = 4.0e-4;
    private static final int MOST_TICKS = 100;
    private static final boolean GRABS = !"false".equals(System.getProperty("pkc.route.chainGrabs"));
    private static final double DEPTH = 2.0;
    private static final double GRAB_LOOSE = 20.0;
    private static final double HIGH_GRAB = 2.0;
    private static final long GRAB_AFTER = 200_000L;
    private static final long GRAB_FIRST = 40_000L;
    private static final long SWIM_MOST = 12_000_000L;
    private static final int SWIM_TURN = 2;
    static final boolean OWN_WALK = "true".equals(System.getProperty("pkc.route.chainOwnWalk", String.valueOf(!RouteChainLean.ON)));
    private static final double OWN_LONGER = 1.1;
    private static final double OWN_SECONDS = 6.0;
    private static final double OWN_SEAMS = 0.3;
    private static final long GRAB_WORK = 250_000L;
    private static final long ALOFT_NANOS = 6_000_000_000L;
    private static final boolean AGAIN_SWIMS = "true".equals(System.getProperty("pkc.route.chainSwimsAgain"));
    private static final boolean TAKES_CLOSE = !"false".equals(System.getProperty("pkc.route.chainTakesClose"));
    private static final double CLOSE_END = 0.02;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final boolean VIAS = !"false".equals(System.getProperty("pkc.route.chainVias"));
    private static final long GRAB_NANOS = Long.getLong("pkc.route.grabMillis", 2000L) * 1_000_000L;
    private static final boolean WAITERS_APART = !"false".equals(System.getProperty("pkc.route.chainWaitersApart"));
    private static final boolean PAUSES = !"false".equals(System.getProperty("pkc.route.chainPauses"));
    private static final boolean RUNGS_ALONE = !"false".equals(System.getProperty("pkc.route.grabAlone"));
    private static final int GRAB_FADES = Integer.getInteger("pkc.route.grabFades", 1);
    private static final double GRIP = 0.3;
    private static final double SWIFT = Double.parseDouble(System.getProperty("pkc.route.chainSwift", "0.05"));
    private static final double SIDE = 0.3001;
    private static final double SPRING = 1.0;
    private static final long GRAB_RUN_NANOS = Long.getLong("pkc.route.grabRunMillis", 1500L) * 1_000_000L;
    private static final boolean HOLDS_FIRST = !"false".equals(System.getProperty("pkc.route.grabHoldsFirst"));
    private static final int LEAST_HOLD = 3;
    private static final boolean GRAB_HOLDS = !"false".equals(System.getProperty("pkc.route.grabHolds"));
    private static final long LOOSE_NANOS = Long.getLong("pkc.route.grabLooseMillis", 1500L) * 1_000_000L;
    private static final long HOLD_NANOS = Long.getLong("pkc.route.grabHoldMillis", 8000L) * 1_000_000L;
    private static final double HOLD_WALL = 0.2;
    private static final boolean GRAB_SIBLINGS = !"false".equals(System.getProperty("pkc.route.grabSiblings"));
    private static final long GRAB_LOOK_NANOS = Long.getLong("pkc.route.grabLookMillis", 300L) * 1_000_000L;
    private static final int MOST_GRABS = 4;
    private static final int MOST_TRIES = 24;
    private static final int MOST_ARRIVALS = 40;
    private static final int[] LOOKS = {60, 90};
    private static final int[] FAR_LOOKS = {90};
    private static final boolean ASIDE = RouteChainCrew.ALONE && !"false".equals(System.getProperty("pkc.route.chainAside"));
    static final long SERVE_MILLIS = 20L;
    private static final boolean LEADS_CLIMB = !"false".equals(System.getProperty("pkc.route.chainLeadsClimb"));
    private static final int PIONEERS = Integer.getInteger("pkc.route.chainPioneers", 3);
    private static final boolean PIONEERS_PER_PLACE = !"false".equals(System.getProperty("pkc.route.chainPioneersPerPlace"));
    private static final boolean GUESSES_ALWAYS = !"false".equals(System.getProperty("pkc.route.chainGuessesAlways"));
    private static final int REFUSALS = 2;
    private static final double SOLVE_CLOSE = 0.01;
    private static final double BOUNCED_NEAR = 0.8;
    private static final int RUSH_GRABS = Integer.getInteger("pkc.route.rushGrabs", 4);
    private static final int RUSH_REACHES = Integer.getInteger("pkc.route.rushReaches", 2);
    private static final boolean FRESH_AIMS = Boolean.getBoolean("pkc.route.rushAims");
    private static final double AIMED_AGAIN = Double.parseDouble(System.getProperty("pkc.route.rushAimedAgain", "10"));
    private static final boolean RIMS = !"false".equals(System.getProperty("pkc.route.rimsRest"));
    private static final double RIM_HIGH = 0.5;
    private static final double RIM_NEAR = 0.1;
    private static final boolean RUSH_WEAK = !"false".equals(System.getProperty("pkc.route.rushWeak"));
    private static final boolean RUSH_FEWEST = !"false".equals(System.getProperty("pkc.route.rushFewest"));
    private static final double ASKED_LEVEL = 5.0;
    private static final double ASKED_COSTS = Double.parseDouble(System.getProperty("pkc.route.rushAskedCosts", "1"));
    private static final boolean RUSH_LIFTS = !"false".equals(System.getProperty("pkc.route.rushLifts"));
    private static final long HELD_CPU = Long.getLong("pkc.route.rushHeldMs", 1000L) * 1_000_000L;
    private static final boolean RUSH_FRESH = !"false".equals(System.getProperty("pkc.route.rushFresh"));
    private static final int FRESH_TRIES = Integer.getInteger("pkc.route.rushFreshTries", 3);
    private static final double FRESH_WIDER = Double.parseDouble(System.getProperty("pkc.route.rushFreshWider", "15"));
    private static final double FRESH_AFTER = Double.parseDouble(System.getProperty("pkc.route.rushFreshAfter", "15")) * 1.0e9;
    private static final double FRESH_LONGER = Double.parseDouble(System.getProperty("pkc.route.rushFreshLonger", "1.5"));
    private static final double FRESH_ROOM = Double.parseDouble(System.getProperty("pkc.route.rushFreshRoom", "40"));
    private static final double RUSH_KNOWN = Double.parseDouble(System.getProperty("pkc.route.rushKnown", "40"));
    private static final boolean MEND_ORDERS = !"false".equals(System.getProperty("pkc.route.chainMendOrders"));
    private static final long SOLVE_LONGER = Long.getLong("pkc.route.solveLongerMs", 500L) * 1_000_000L;
    private static final long RUSH_CPU = Long.getLong("pkc.route.rushMs", 120L) * 1_000_000L;
    private static final double RUSH_GREED = Double.parseDouble(System.getProperty("pkc.route.rushGreed", "1.5"));
    private static final double RUSH_AGAIN = Double.parseDouble(System.getProperty("pkc.route.rushAgain", "8"));
    private static final double RUSH_SPEED = 0.28;
    private static final long RUSH_AFTER = Long.getLong("pkc.route.rushAfterMs", 2500L) * 1_000_000L;
    private static final long RUSH_AGAIN_AFTER = 300_000_000L;
    private static final double RUSH_HOPELESS = 100_000.0;
    private static final long RUSH_FREE = Long.getLong("pkc.route.rushFreeMs", 3000L) * 1_000_000L;
    private static final double RUSH_SHARE = Double.parseDouble(System.getProperty("pkc.route.rushShare", "0.85"));
    private static final double RUSH_WADES = Double.parseDouble(System.getProperty("pkc.route.rushWades", "0.5"));
    private static final boolean WALKS = !"false".equals(System.getProperty("pkc.route.exactWalks"));
    private static final double BESIDE = 0.35;
    private static final double CLOSER_BY = 0.2;
    private static final long CATCH_NANOS = Long.getLong("pkc.route.catchMs", 150L) * 1_000_000L;
    private static final long TRUTH_NANOS = Long.getLong("pkc.route.truthMs", 1500L) * 1_000_000L;
    private static final boolean EXACT_CATCHES = !"false".equals(System.getProperty("pkc.route.exactCatches"));
    private static final int CATCH_LEAPS = 3;
    private static final int CATCH_BACK = Integer.getInteger("pkc.route.catchBack", 4);
    private static final long CATCH_WORK = Long.getLong("pkc.route.catchWork", 400_000L);
    private static final double EXACT_RISE = 1.2523;
    private static final double REFUSED_FAR = 0.5;
    private static final int GUESS_THREADS = Integer.getInteger("pkc.route.chainGuessThreads", 3);
    private static final int[] NEAR_LOOKS = {60};
    private static final int MOST_NAMES = 3;
    private static final int MOST_LOOKS = 3;
    private static final boolean WIDE_LATER = !"false".equals(System.getProperty("pkc.route.chainWideLater"));
    private static final double WIDE_BEHIND = 1000.0;
    private static final int CLOSED = 6;
    private static final int MOST_FURTHER = 3;
    private static final int SAME_WORLD = 20;
    private static final int MOST_CLOSED = Integer.getInteger("pkc.route.chainClosed", 2);
    private static final boolean JOINT = !"false".equals(System.getProperty("pkc.route.chainJoint"));
    private static final boolean LENGTHY = !"false".equals(System.getProperty("pkc.route.chainLengthyEnds"));
    private static final boolean LENGTHY_SKIPS = LENGTHY && !"false".equals(System.getProperty("pkc.route.chainLengthySkips"));
    private static final boolean FURTHERS_ALONE = !"false".equals(System.getProperty("pkc.route.chainFurthersAlone"));
    private static final boolean CLIMBS_FIRST = !"false".equals(System.getProperty("pkc.route.chainClimbsFirst"));
    private static final int LENGTHY_ONCE = Integer.getInteger("pkc.route.chainLengthyOnce", 30);
    private static final int[] LENGTHY_FROM = {46, 31, 21};
    private static final long[] LENGTHY_NANOS = {500_000_000L, 1_500_000_000L, 2_500_000_000L};
    private static final long TRIM_NANOS = Long.getLong("pkc.route.chainTrimMs", 800L) * 1_000_000L;
    private static final int TRIM_FROM = 2;
    private static final boolean STAYS_OPEN = !"false".equals(System.getProperty("pkc.route.chainStaysOpen"));
    private static final boolean SOONER_ALONE = !"false".equals(System.getProperty("pkc.route.chainSoonerAlone"));
    private static final boolean SOONER_FREE = !"false".equals(System.getProperty("pkc.route.chainSoonerFree"));
    private static final long BARELY = 500_000_000L;
    private static final double APART = 1.0;
    private static final double FAR_APART = Double.parseDouble(System.getProperty("pkc.route.chainFarApart", "2"));
    private static final long APART_NANOS = Long.getLong("pkc.route.chainApartMs", 8_000L) * 1_000_000L;
    private static final boolean JOINT_ENDS = !"false".equals(System.getProperty("pkc.route.chainJointEnds"));
    private static final long JOINT_NANOS = Long.getLong("pkc.route.chainJointMs", 1_500L) * 1_000_000L;
    private static final long PLAIN_JOINT_NANOS = Long.getLong("pkc.route.chainPlainJointMs", 2_000L) * 1_000_000L;
    private static final boolean EXACT = !"false".equals(System.getProperty("pkc.route.chainExact"));
    private static final long EXACT_WORK = 400_000L;
    private static final double EXACT_SURE = 0.1;
    private static final double EXACT_LEVEL = 0.01;
    private static final boolean HEIGHTS = !"false".equals(System.getProperty("pkc.route.chainHeights"));
    private static final double HEIGHT_SPARE = 0.15;
    private static final boolean STANDS_AT_START = !"false".equals(System.getProperty("pkc.route.chainStandsAtStart"));
    private static final int JOINT_AFTER = Integer.getInteger("pkc.route.chainJointAfter", 5);
    private static final boolean JOINT_SOON = !"false".equals(System.getProperty("pkc.route.chainJointSoon"));
    private static final int MOST_JOINT = 3;
    private static final double SPEEDS_NEAR = Double.parseDouble(System.getProperty("pkc.route.chainSpeedsNear", "1.5"));
    private static final boolean SOLVES = !"false".equals(System.getProperty("pkc.route.chainSolves"));
    private static final int MOST_UNSOLVED = Integer.getInteger("pkc.route.chainUnsolved", 3);
    private static final int MOST_LEAPS = Integer.getInteger("pkc.route.chainLeaps", 4);
    private static final double SOLVE_FITS = 0.01;
    private static final double LEAP_ROOM = 2.0;
    private static final double RUNG_NEAR = 1.5;
    private static final long SOLVE_WORK = 4_000_000L;
    private static final long SOLVE_CPU = 700_000_000L;
    private static final int MOST_SPEEDS = Integer.getInteger("pkc.route.chainSpeeds", 3);
    private static final int MOST_REPEATS = 2;
    private static final int JOINT_TICKS = 60;
    private static final double SPEED = 0.2;
    private static final double HIGHER = 0.01;
    private static final double RUN = 0.28;
    private static final double NEARER = 0.05;
    private static final int AHEAD = 45;
    private static final double FAR = 1000.0;
    private static final double BLAME = 25.0;
    private static final boolean LEAVES = !"false".equals(System.getProperty("pkc.route.chainLeaves"));
    private static final boolean WAITS = !"false".equals(System.getProperty("pkc.route.chainWaits"));
    private static final boolean STAYS = !"false".equals(System.getProperty("pkc.route.chainStays"));
    private static final boolean RUNS = !"false".equals(System.getProperty("pkc.route.chainRuns"));
    private static final double BOUNCED = 60.0;
    private static final double AHEAD_STALLED = 6.0;
    private static final int RERUNS_IDLE = 5;
    private static final boolean MENDS_NEAR = !"false".equals(System.getProperty("pkc.route.chainMendsNear"));
    private static final boolean MENDS = !"false".equals(System.getProperty("pkc.route.chainMends"));
    private static final int MOST_RUNS = Integer.getInteger("pkc.route.chainMostRuns", 6);
    private static final int CHASE_TURN = Integer.getInteger("pkc.route.chainChase", 3);
    private static final double CHASE_TICKS = 3.0;
    private static final double CHASE_LEAST = -6.0;
    private static final int RUNS_LANDED = Integer.getInteger("pkc.route.chainRunsLanded", 2);
    private static final int RERUN_TRIES = 2;
    private static final int RERUN_SCATTER = 4;
    private static final int RERUN_APART = 4;
    private static final int MOST_RERUNS = 12;
    private static final boolean RERUN_SOONEST = !"false".equals(System.getProperty("pkc.route.chainRerunSoonest"));
    private static final boolean AFRESH = !"false".equals(System.getProperty("pkc.route.chainAfresh"));
    private static final boolean ECHOES = !"false".equals(System.getProperty("pkc.route.chainEchoes"));
    private static final int MOST_ECHOES = 6;
    private static final long QUICKER_NANOS = Long.getLong("pkc.route.chainQuickerMillis", 3000L) * 1_000_000L;
    private static final boolean QUICK_AFTER = !"false".equals(System.getProperty("pkc.route.chainQuickAfter"));
    private static final boolean PLANS_FIRST = !"false".equals(System.getProperty("pkc.route.chainPlansFirst"));
    private static final boolean FOREMOST_FIRST = !"false".equals(System.getProperty("pkc.route.chainForemostFirst"));
    private static final int RERUN_SHARE = Integer.getInteger("pkc.route.chainRerunShare", 4);
    private static final long FOLLOW_NANOS = Long.getLong("pkc.route.chainFollowMillis", 3000L) * 1_000_000L;
    private static final int RERUN_GAIN = Integer.getInteger("pkc.route.chainReruns", 3);
    private static final boolean RISES = !"false".equals(System.getProperty("pkc.route.chainRises"));
    private static final boolean DEAD = !"false".equals(System.getProperty("pkc.route.chainDead"));
    private static final boolean SHUTS = !"false".equals(System.getProperty("pkc.route.chainShuts"));
    private static final int SHUT_NEAR = 4;
    private static final boolean NEEDS = !"false".equals(System.getProperty("pkc.route.chainNeeds"));
    private static final int NEEDS_WITHIN = 45;
    private static final int MOST_ENDS = 3;
    private static final int ENDS_BEFORE = 20;
    private static final int ENDS_WITHIN = 25;
    private static final boolean EXACT_NEEDS = !"false".equals(System.getProperty("pkc.route.exactNeeds"));
    private static final boolean REGRABS = !"false".equals(System.getProperty("pkc.route.chainRegrabs"));
    private static final boolean UNTRIED = !"false".equals(System.getProperty("pkc.route.chainUntried"));
    private static final int UNTRIED_SHARE = 4;
    private static final double STRAYS = Double.parseDouble(System.getProperty("pkc.route.chainStrays", "0.05"));
    private static final int MOST_REGRABS = 3;
    private static final boolean POOR_ONCE = !"false".equals(System.getProperty("pkc.route.chainPoorOnce"));
    private static final int STRAYED_REGRABS = Integer.getInteger("pkc.route.chainStrayedRegrabs", 1);
    private static final boolean VANGUARD = !"false".equals(System.getProperty("pkc.route.chainVanguard"));
    private static final int VANGUARD_SHARE = Integer.getInteger("pkc.route.chainVanguardShare", 4);
    private static final double VANGUARD_NEAR = 6.0;
    private static final double VANGUARD_BACK = 60.0;
    private static final long VANGUARD_RUNS = Long.getLong("pkc.route.chainVanguardRunMillis", 300L) * 1_000_000L;
    private static final int MOST_LED_RUNS = 3;
    private static final boolean QUICKS = !"false".equals(System.getProperty("pkc.route.chainQuicks"));
    private static final boolean QUICK_BOUNCES = !"false".equals(System.getProperty("pkc.route.chainQuickBounces"));
    private static final boolean QUICK_ALWAYS = "true".equals(System.getProperty("pkc.route.chainQuickAlways"));
    private static final int MOST_QUICKS = 3;
    private static final double CLOSE_CALL = Double.parseDouble(System.getProperty("pkc.route.chainCloseCall", "0.15"));
    private static final int MOST_CLOSE_CALLS = 12;
    private static final int MOST_CLOSE_TRIES = 4;
    private static final double MISS_COST = Double.parseDouble(System.getProperty("pkc.route.chainMissCost", "60"));
    private static final double MOST_MISS = 1.0;
    private static final boolean DIES = !"false".equals(System.getProperty("pkc.route.chainDies"));
    private static final double DEAD_MISS = 1.0;
    private static final double DEAD_OFTEN = 0.4;
    private static final boolean STAYS_END = !"false".equals(System.getProperty("pkc.route.chainStaysEnd"));
    private static final long DEAD_CATCH = Long.getLong("pkc.route.chainDeadCatchMs", 5000L) * 1_000_000L;
    private static final long DEAD_NANOS = 2_500_000_000L;
    private static final long DEAD_CLOSE_NANOS = 6_000_000_000L;
    private static final boolean HURRIES = !"false".equals(System.getProperty("pkc.route.chainHurries"));
    private static final int HURRY_SPARE = 4;
    private static final double MOST_HURRY = 0.3;
    private static final double MOST_NEEDS = 0.15;
    private static final long HURRY_NANOS = 500_000_000L;
    private static final boolean START_HOPS = !"false".equals(System.getProperty("pkc.route.chainStartHops"));
    private static final boolean HOPS = !"false".equals(System.getProperty("pkc.route.chainHops"));
    private static final double HOPS_NEAR = 0.5;
    private static final long HOPS_WORK = 2_000_000L;
    private static final int HOPS_AT_ONCE = 3;
    private static final long HOPS_CPU = Long.getLong("pkc.route.chainHopsCpuMs", 1000L) * 1_000_000L;
    private static final boolean REACHES = !"false".equals(System.getProperty("pkc.route.chainReaches"));
    private static final int MOST_REACHES = 7;
    private static final boolean MISSED_BY_PLACE = !"false".equals(System.getProperty("pkc.route.chainMissedByPlace"));
    private static final boolean COLUMN_REACHES = !"false".equals(System.getProperty("pkc.route.chainColumnReaches"));
    private static final double MOST_RUNGS = 2.0;
    private static final boolean CATCHES = !"false".equals(System.getProperty("pkc.route.chainCatches"));
    private static final boolean EXACT_LEAVES = !"false".equals(System.getProperty("pkc.route.chainExactLeaves"));
    private static final long LEAVE_WORK = 400_000L;
    private static final int LEAVE_WITHIN = 45;
    private static final boolean EXACT_CROSSES = !"false".equals(System.getProperty("pkc.route.chainExactCrosses"));
    private static final long CROSS_WORK = 400_000L;
    private static final boolean REACHES_TWICE = !"false".equals(System.getProperty("pkc.route.chainReachesTwice"));
    private static final double STRONG = 0.4;
    private static final int MOST_WEAK = Integer.getInteger("pkc.route.chainWeakLooks", 8);
    private static final double WEAK_APART = 0.2;
    private static final double SPEED_SHARE = 0.25;
    private static final int MOST_LED_FURTHER = Integer.getInteger("pkc.route.chainLedFurthers", 4);
    private static final boolean GRABS_GO_ON = !"false".equals(System.getProperty("pkc.route.chainGrabsGoOn"));
    private static final int MOST_PAUSED = 8;
    private static final int MOST_FAR_REACHES = Integer.getInteger("pkc.route.chainFarReaches", 2);
    private static final boolean REACH_FREE = !"false".equals(System.getProperty("pkc.route.chainReachFree"));
    private static final double REACH_FAR = Double.parseDouble(System.getProperty("pkc.route.chainReachFar", "2.5"));
    private static final int MOST_HOPPED = 12;
    private static final int MOST_HOP_TURNS = 8;
    private static final boolean AT_ONCE = !"false".equals(System.getProperty("pkc.route.chainAtOnce"));
    private static final boolean OUTBOUNCES = !"false".equals(System.getProperty("pkc.route.chainOutbounces"));
    private static final boolean HOPS_OVER_SLIME = !"false".equals(System.getProperty("pkc.route.chainHopsOverSlime"));
    private static final int QUICK_SEEDS = Integer.getInteger("pkc.route.chainQuickSeeds", 5);
    private static final long QUICK_TINY = 200_000L;
    private static final double QUICK_NEAR = 0.4;
    private static final boolean STEPPING = "true".equals(System.getProperty("pkc.route.chainStepping", "true"));
    private static final double STEPS_NEAR = 1.2;
    private static final int STEP_SEEDS = 2;
    private static final int QUICK_ALL_FROM = Integer.getInteger("pkc.route.chainQuickAllFrom", 8);
    private static final boolean QUICK_IN_TURN = !"false".equals(System.getProperty("pkc.route.chainQuickInTurn"));
    private static final int QUICK_SMALLER = Integer.getInteger("pkc.route.chainQuickSmaller", 4);
    private static final long QUICK_CPU = Long.getLong("pkc.route.chainQuickCpuMs", 3000L) * 1_000_000L;
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final long QUICK_WORK = Long.getLong("pkc.route.chainQuickWork", 1_000_000L);
    private static final double VANGUARD_AGAIN = 40.0;
    private static final long VANGUARD_NANOS = 6_000_000_000L;
    private static final double FAR_MISS = Double.parseDouble(System.getProperty("pkc.route.chainFarMiss", "3"));
    private static final boolean VANGUARD_CLIMBS = !"false".equals(System.getProperty("pkc.route.chainVanguardClimbs"));
    private static final int VANGUARD_SOONER = 2;
    private static final long LED_FURTHER = Long.getLong("pkc.route.chainLedFurtherMs", 2000L) * 1_000_000L;
    private static final boolean HOPS_SOONER = !"false".equals(System.getProperty("pkc.route.chainHopsSooner"));
    private static final boolean BEYOND = !"false".equals(System.getProperty("pkc.route.chainBeyond"));
    private static final int BEYOND_FROM = 20;
    private static final double BEYOND_LOWER = 0.5;
    private static final double BEYOND_ALONG = 0.9;
    private static final int MEND_STEP = Integer.getInteger("pkc.route.chainMendStep", 30);
    private static final boolean VANGUARD_SPRINGS = !"false".equals(System.getProperty("pkc.route.chainVanguardSprings"));
    private static final boolean MEND_BACK = !"false".equals(System.getProperty("pkc.route.chainMendBack"));
    private static final int VANGUARD_SHORT = 20;
    private static final int UNMEASURED_LONG = 40;
    private static final int QUICK_LONGEST = Integer.getInteger("pkc.route.chainQuickLongest", 40);
    private static final double VANGUARD_ASIDE = Double.parseDouble(System.getProperty("pkc.route.chainVanguardAside", "20"));
    private static final int VANGUARD_LONG = Integer.getInteger("pkc.route.chainVanguardLong", 25);
    private static final boolean MISS_KNOWN = !"false".equals(System.getProperty("pkc.route.chainMissKnown"));
    private static final boolean VANGUARD_GRABS = !"false".equals(System.getProperty("pkc.route.chainVanguardGrabs"));
    private static final int VANGUARD_CLOSE = Integer.getInteger("pkc.route.chainVanguardClose", 4);
    private static final int REGRAB_SHARE = 4;
    private static final double REGRAB_AGAIN = 100.0;
    private static final double REGRAB_STALLED = 2.0;
    private static final boolean WEAK_STAYS = !"false".equals(System.getProperty("pkc.route.chainWeakStays"));
    private static final double LEEWAY_AFTER = Double.parseDouble(System.getProperty("pkc.route.chainLeewayAfter", "4"));
    private static final boolean WARMS = !"false".equals(System.getProperty("pkc.route.chainWarms"));
    private static final int MOST_WARM = 3;
    private static final boolean ROOMS = !"false".equals(System.getProperty("pkc.route.climbRooms"));
    private static final double WARM_NEAR = Double.parseDouble(System.getProperty("pkc.route.chainWarmNear", "12"));
    private static final int PIONEERS_SOONER = Integer.getInteger("pkc.route.chainPioneersSooner", 2);
    private static final int RUNS_FIRST_FROM = Integer.getInteger("pkc.route.chainRunsFirstFrom", 8);
    private static final int RUNS_FROM = Integer.getInteger("pkc.route.chainRunsFrom", 2);
    private static final int RUNS_SHARE = 4;
    private static final int RUN_FLIGHT = 30;
    private static final double RUN_DROP = 1.0;
    private static final int RUN_KEPT = 4;
    private static final double NEAR_RUN = 0.7;
    private static final boolean FURTHERS = !"false".equals(System.getProperty("pkc.route.chainFurthers"));
    private static final double RARE = Double.parseDouble(System.getProperty("pkc.route.chainRare", "1"));
    private static final int[] RARE_TICKS = {8, 15, 20, 30, 40};
    private static final double[] RARE_COSTS = {0.0, 6.0, 15.0, 50.0, 60.0};
    private static final double AROUND = Double.parseDouble(System.getProperty("pkc.route.chainAround", "40"));
    private static final double AROUND_WORK = Double.parseDouble(System.getProperty("pkc.route.chainAroundWork", "2e6"));
    private static final double AROUND_UNSEEN = 0.4;
    private static final int AROUND_FROM = 12;
    private static final int AROUND_SLACK = 8;
    private static final boolean TOPS = !"false".equals(System.getProperty("pkc.route.chainTops"));
    private static final double JUMP_UP = 0.42;
    private static final double CLIMB_UP = 1.3;
    private static final double STEP_UP = 0.6;
    private static final double JUMP_BOOST = 0.1;
    private static final int MOST_CATCHES = 3;
    private static final boolean SPREADS = !"false".equals(System.getProperty("pkc.route.chainSpreads"));
    private static final int SPREAD_TURNS = 2;
    private static final int MOST_SPREAD = Integer.getInteger("pkc.route.chainMostSpread", 8);
    private static final double SPREAD_STEP = 0.2;
    private static final double SPREAD_FAR = 1.5;
    private static final double SPREAD_NEAR = 0.3;
    private static final double SPREAD_HALF = 0.15;
    private static final boolean WIDENS = !"false".equals(System.getProperty("pkc.route.chainWidens"));
    private static final int STAY_TURN = Integer.getInteger("pkc.route.chainStayTurn", 2);
    private static final int MOST_STAYS = Integer.getInteger("pkc.route.chainMostStays", 3);
    private static final long STAY_SPENT = Long.getLong("pkc.route.chainStaySpent", 6_000_000L);
    private static final int LEAST_WAIT = 4;
    private static final int MOST_WAIT = 200;
    private static final int RUN_UP = 10;
    private static final double WAIT_NEAR = 2.0;
    private static final boolean CLIMBS_ON = !"false".equals(System.getProperty("pkc.route.chainClimbsOn"));
    private static final int CLIMB_GAIN = 25;
    private static final boolean CLIMBS_QUICKER = !"false".equals(System.getProperty("pkc.route.chainClimbsQuicker"));
    private static final double CLIMB_BESIDE = 1.5;
    private static final boolean ASKS_KNOWN = !"false".equals(System.getProperty("pkc.route.chainAsksKnown"));
    private static final int KNOWN = -1;
    private static final boolean GLANCES = !"false".equals(System.getProperty("pkc.route.chainGlances"));
    private static final int GLANCE_TURN = 4;
    private static final int GLANCE_TICKS = 25;
    private static final int MOST_GLANCES = 3;
    private static final double GLANCE_LEFT = 0.25;
    private static final double GLANCE_AGAIN = 10.0;
    private static final boolean PLACED = !"false".equals(System.getProperty("pkc.route.chainPlaced"));
    private static final boolean LENDS_SPRINGS = !"false".equals(System.getProperty("pkc.route.chainLendsSprings"));
    private static final double ENOUGH = Double.parseDouble(System.getProperty("pkc.route.chainEnough", "1"));
    private static final double ENOUGH_SHARE = 0.125;
    private static final long TURN_NANOS = Long.getLong("pkc.route.chainTurnMillis", 0L) * 1_000_000L;
    private static final double FIRST_TURN = Double.parseDouble(System.getProperty("pkc.route.chainFirstTurn", "1"));
    private static final double TURN_COST = Double.parseDouble(System.getProperty("pkc.route.chainTurnCost", "20"));
    private static final int TURNS_COUNTED = 3;
    private static final boolean LESSONS = !"false".equals(System.getProperty("pkc.route.chainLessons"));
    private static final int LESSON_TRIES = 3;
    private static final int LESSON_LONGEST = 40;
    private static final int LESSON_GAIN = 8;
    private static final boolean LESSON_CLIMBS = !"false".equals(System.getProperty("pkc.route.chainClimbLessons"));
    private static final int LONGEST_CLIMB = 90;
    private static final boolean FOLLOWS_FIRST = !"false".equals(System.getProperty("pkc.route.chainFollowsFirst"));
    private static final boolean DOOR_BLAME = !"false".equals(System.getProperty("pkc.route.chainDoorBlame"));
    private static final double DOOR_NEAR = 1.0;
    private static final double DRY_SWIM = 50.0;
    private static final int MOST_DRY = 3;
    private static final double ELSEWHERE_DRY = 0.5;
    private static final int EARLY_TRIES = 4;
    private static final int NAPS = 25;
    private static final long NAP_MILLIS = 4L;
    private static final long TOLD_NANOS = 3_000_000L;

    static final class Stop {
        final Stop before;
        final FastPlayer player;
        final int tick;
        final int[] keys;
        final float[] yaws;
        final RouteChainMap.Node node;
        double crowd;
        double rest;
        int paused;
        int tries;
        final Set<RouteChainMap.Node> tried = new HashSet<RouteChainMap.Node>();
        final Set<RouteChainMap.Node> warmed = new HashSet<RouteChainMap.Node>();
        final Set<RouteChainMap.Node> bathed = new HashSet<RouteChainMap.Node>();
        final Set<List<Object>> grabbed = new HashSet<List<Object>>();
        final Set<List<Integer>> dived = Collections.synchronizedSet(new HashSet<List<Integer>>());
        boolean looking;
        boolean climbed;
        boolean beaten;
        int looks;
        boolean lent;
        boolean afresh;
        boolean swam;
        boolean early;
        boolean aloft;
        boolean poor;
        volatile List<RouteChainMap.Reached> ahead;

        Stop(Stop before, FastPlayer player, int[] keys, float[] yaws, RouteChainMap.Node node) {
            this.before = before;
            this.player = player;
            this.keys = keys;
            this.yaws = yaws;
            this.node = node;
            this.tick = before == null ? 0 : before.tick + keys.length;
            this.paused = before == null || !PAUSES ? 0 : before.paused;
        }
    }

    private final class Leg {
        final Stop from;
        final RouteChainMap.Node to;
        final RouteGoal aim;
        final List<PlanSearch> turns = new ArrayList<PlanSearch>();
        PlanForward mapped;
        int next;
        int least;
        int landed = Integer.MAX_VALUE;
        boolean fronts;
        int tardy = Integer.MAX_VALUE;
        int lasts = Integer.MAX_VALUE;
        int needBy = Integer.MAX_VALUE;
        long paid;
        long work;
        long booked;
        long nanos;
        long charged;
        long sliced;
        boolean opened;
        boolean before;
        boolean busy;
        boolean front;
        boolean leads;
        long led;
        long ledAt;
        boolean quicked;
        boolean exacted;
        boolean hopeless;
        double apart;
        boolean echoed;
        int quickly;
        int hopped;
        RouteChainMap.Node between;
        boolean solved;
        boolean measured;
        int quickSeed;
        double nearest = Double.POSITIVE_INFINITY;
        boolean stays;
        long stayed;
        boolean runs;
        boolean rush;
        boolean brief;
        private long rushEnds;
        boolean warm;
        boolean risen;
        boolean mends;
        boolean mended;
        int tries;
        double missed = Double.POSITIVE_INFINITY;
        boolean done;
        boolean blamed;
        boolean asked;
        int spread = 1;
        int corridor;
        volatile boolean fresh;
        final boolean looks;
        final double hops;

        final boolean further;
        final int hoped;
        boolean joint;
        boolean joined;
        boolean grabs;
        long grabNanos = GRAB_NANOS;
        int regrabbed = 0;
        private boolean held;
        private Runnable slipped;
        private boolean walled;
        private boolean lasting;
        private long slippedAt;
        RouteChainMap.Node via;
        boolean looked;
        double[] spot;
        boolean swims;
        final Map<PlanSearch, String> names = new HashMap<PlanSearch, String>();
        final StringBuilder told = new StringBuilder();
        final Map<PlanSearch, RouteChainGrab> plates = new HashMap<PlanSearch, RouteChainGrab>();
        boolean second;
        boolean lone;
        boolean bathes;
        boolean late;
        boolean waited;
        int tier;
        boolean dry;
        RouteChainKick kick;
        long kickNanos;
        long kickWork;
        int kickEnded = -1;
        double floor;
        boolean climbed;
        boolean cornered;
        boolean eager;
        boolean placed;
        boolean follows;
        boolean reached;
        boolean strays;
        List<Object> pair;
        long gripped;
        PlanSearch now;
        int kepts;
        long landedAt;
        long keptAt;
        long turnBegan;
        volatile long turnEnds;

        Leg(Stop from, RouteChainMap.Node to, int least, double hops) {
            this(from, to, least, hops, null);
        }

        Leg(Stop from, RouteChainMap.Node to, int least, double hops, AABB region) {
            this.further = region != null;
            this.hops = hops;
            this.from = from;
            this.to = to;
            this.least = least;
            this.hoped = least;
            this.looks = to == null;
            this.aim = looks || to.left == 0.0 ? goal : new Landing(further ? region : to.stands() ? map.place(to) : null);
        }

        double rank() {
            double ticks = landed < Integer.MAX_VALUE ? landed + config.again : SPREADS && (further || spot != null) && !settled() ? least + config.again : config.greed * least + (bathes ? 0.0 : BLAME * failures(from, to)) + hard(least, hops) + (swims ? behind(from, to) + (joint && second || lone ? RouteChainSwim.SECOND : 0.0) : rare(least) + around(from, to, least));
            return from.tick + ticks + turned() + config.greed * to.left + from.crowd + (landed < Integer.MAX_VALUE ? config.done : 1.0) * config.again * Math.max((double) work / config.windowWork, nanos / 1.0e9 / config.slice) / patience();
        }

        double effort() {
            return RouteChain.this.effort(from, to, landed < Integer.MAX_VALUE ? landed : least, spent()) + turned() + DEPTH * (depth(this) - left(from)) + (swims ? behind(from, to) + (joint && second || lone ? RouteChainSwim.SECOND : 0.0) : landed < Integer.MAX_VALUE || SPREADS && (further || spot != null) ? 0.0 : rare(least) + around(from, to, least));
        }

        private double turned() {
            return landed < Integer.MAX_VALUE || swims || grabs || settled() ? 0.0 : TURN_COST * Math.min(next, TURNS_COUNTED);
        }

        int patience() {
            return !swims ? 1 : joint ? RouteChainSwim.PATIENCE : RouteChainSwim.ALONE;
        }

        void gained(int ticks) {
            if (swims && ticks < landed) {
                dried.remove(key(from, to));
                parched.remove(to.surface);
                paid = Math.max(1L, work);
            }
            if (STAYS_OPEN && landed == Integer.MAX_VALUE && runs(from, to) && !settled() && begins + from.tick + ticks > to.latest - RouteTailMend.TURN / 2) {
                tardy = Math.min(tardy, ticks);
                return;
            }
            landed = Math.min(landed, ticks);
        }

        private boolean runs(Stop from, RouteChainMap.Node to) {
            return to != null && to.latest < Double.POSITIVE_INFINITY && !swims && !grabs && from.node.stands() && begins + from.tick + least <= to.latest - RouteTailMend.TURN / 2;
        }

        int quickest() {
            return Math.min(landed, tardy);
        }

        long spent() {
            return Math.max(work, (long) (WORK_PER_NANO * nanos)) / patience();
        }

        int kept() {
            return ledAt > 0L && ledTurns - ledAt < Math.max(2, config.threads / 2) && landed == Integer.MAX_VALUE && !settled() ? 2 : swims && work > RouteChainSwim.JOINS || grabs && nanos > 0L && landed == Integer.MAX_VALUE && !settled() ? 1 : 0;
        }

        void close() {
            turns.clear();
            names.clear();
            plates.clear();
            held = false;
            walled = false;
            mapped = null;
            opened = false;
            fresh = false;
        }

        boolean waits() {
            if (grabs && RUNGS_ALONE) {
                return regrabbed == 0 && nanos > GRAB_LOOK_NANOS && !settled() && climbing(this);
            }
            if (FURTHERS_ALONE && further && to.bounce > 0.0 && !settled()) {
                return furthering.getOrDefault(key(from, to), 0) > 0;
            }
            if (!swims || settled()) {
                return false;
            }
            if (kickWork == 0L && kick == null && arrivedLately(to)) {
                return true;
            }
            int level = !joint || config.drySwims && kickEnded >= 0 ? 2 : config.guessed && from.before == null ? 1 : 0;
            if (kickWork > 0L && kick == null) {
                return !opened && (config.crew.needs(config.threads) || config.crew.behind(to.surface, level));
            }
            return config.crew.full(to.surface, level, config.threads);
        }

        private long given() {
            return lasting ? grabNanos : RUNGS_ALONE && regrabbed == 0 && !settled() && RouteChain.this.missed.getOrDefault(RouteChain.this.missed(from, to), 0) > 1 ? Math.min(grabNanos, GRAB_LOOK_NANOS) : grabNanos;
        }

        boolean hopeless() {
            return beyond() || dry() || !stays && late(from) || !swims && map.slow(from.node, to) || via != null && landed == Integer.MAX_VALUE && !settled() && !via.stops.isEmpty();
        }

        private boolean dry() {
            boolean open = !swims && !settled() && landed == Integer.MAX_VALUE && to != null && to.bounce == 0.0;
            boolean once = LENGTHY_ONCE > 0 && least >= LENGTHY_ONCE && next > 0 && quicked && !grabs && !joint && !climbs();
            return open && (once || nanos > Math.min(grabs ? Long.MAX_VALUE : lengthy(least), joint || apart > FAR_APART ? jointNanos(config.plain) : apart > APART ? APART_NANOS : Long.MAX_VALUE));
        }

        boolean beyond() {
            return from.tick + least + to.bare >= under() || begins + from.tick + least > to.latest;
        }

        void open() {
            if (grabs) {
                PlanLadder ladder = map.map.ladders[to.ladder];
                RouteChainGrab grab = new RouteChainGrab(timeline == null ? new FastWorld[]{world} : later(from.tick), ladder.x, (int) Math.floor(to.height), ladder.z, floor, spot);
                for (RouteChainGrab one : new RouteChainGrab[]{grab, from.node.stands() ? grab.lower() : null}) {
                    grab(one);
                }
                if (from.aloft || spot != null) {
                    return;
                }
                if (HOLDS_FIRST && GRAB_HOLDS && landed == Integer.MAX_VALUE) {
                    hold(true);
                }
                RouteChainDive dive = new RouteChainDive(timeline == null ? new FastWorld[]{world} : later(from.tick), from.player, ladder.x, (int) Math.floor(to.height), ladder.z);
                if (dive.possible() && from.dived.add(Arrays.asList(ladder.x, dive.lowest(), ladder.z))) {
                    dive.search(RouteChain.this::over, (player, keys, yaws) -> {
                        firmly(player, keys.length, () -> grabbed(caught(this, player), player, keys, yaws));
                    });
                    work += dive.work();
                }
                return;
            }
            if (swims) {
                RouteGoal there = to.left == 0.0 ? goal : springy(from.node, to);
                mapped = map.swimmable(from.player, from.node, to, there.region(), RouteChain.this::over);
                int first = mapped.seekGoal();
                dry = first < 0;
                least = dry ? least : first;
                if (!dry) {
                    turns.add(RouteChainSwim.search(worldAt(from.tick), later(from.tick), from.player, there, mapped, RouteChain.this::over, (player, keys, yaws) -> harvested(this, player, keys, yaws)));
                }
                return;
            }
            int wanted = least;
            least = PlanMap.NONE;
            for (int i = corridor; i < config.corridors.length && least < 0; i++) {
                if (WIDENS && i > corridor) {
                    corridor = i;
                    least = wanted;
                    opened = false;
                    return;
                }
                PlanMap window = map.window(from.player, from.node, to, aim.region(), config.corridors[i]).begins(begins + from.tick);
                mapped = new PlanForward(window, Math.min(MOST_TICKS, i == 0 ? wanted + AHEAD : MOST_TICKS), RouteChain.this::over);
                least = mapped.seekGoal();
                work += mapped.work();
            }
            if (least < 0) {
                done = true;
                blamed = from.lent;
                return;
            }
            late = least > wanted + LEAST_WAIT;
            for (int last : LEAVES ? mapped.map.goalLeaves(least, least + config.spares[config.spares.length - 1]) : Collections.<Integer>emptyList()) {
                turns.add(named(search(last, -1), "l" + (last - least)));
            }
            for (int spare : config.spares) {
                turns.add(named(search(MOST_TICKS, spare), "s" + spare));
            }
        }

        private RouteGoal beside(RouteGoal wide) {
            AABB region = wide.region();
            double x = Math.rint(2.0 * from.player.posX) / 2.0;
            double z = Math.rint(2.0 * from.player.posZ) / 2.0;
            AABB near = new AABB(new Vec3dCore(Math.max(region.min.x, x - CLIMB_BESIDE), region.min.y, Math.max(region.min.z, z - CLIMB_BESIDE)),
                    new Vec3dCore(Math.min(region.max.x, x + CLIMB_BESIDE), region.max.y, Math.min(region.max.z, z + CLIMB_BESIDE)));
            return near.min.x < near.max.x && near.min.z < near.max.z ? new Landing(near) : wide;
        }

        private void corner() {
            boolean quicker = landed < Integer.MAX_VALUE;
            RouteChainClimb climb = new RouteChainClimb(timeline == null ? new FastWorld[]{world} : later(from.tick), from.player, quicker ? beside(aim) : aim);
            long t0 = WorkClock.nanos();
            climb.rooms = ROOMS ? config.crew.rooms : null;
            boolean possible = climbs.merge(way(from, to), 1, Integer::sum) <= MOST_CLIMBS && climb.possible();
            boolean had = past(to);
            int ticks = -1;
            long starts = WorkClock.nanos();
            climb.crew = config.crew;
            config.crew.climbing(1);
            RouteChainCrew.Seek seek = config.crew.starts(RouteChain.this, seeks(to));
            try {
                ticks = possible ? climb.search(Math.min(RouteChainClimb.MOST, quicker ? landed - 1 : under() - from.tick), () -> over() || quicker && WorkClock.nanos() - starts > QUICKER_NANOS || !quicker && !had && past(to) && !gains(this), (player, keys, yaws) -> harvested(this, player, keys, yaws)) : -1;
            } finally {
                config.crew.ends(seek);
                config.crew.climbing(-1);
                aside.addAndGet(WorkClock.nanos() - t0);
            }
            work += climb.work();
            note(String.format(Locale.ROOT, "corner %s at %d to %s x %.2f to %.2f, z %.2f to %.2f%s: %s, %.1fM in %.1f s", map.name(from.node), from.tick, map.name(to), aim.region().min.x, aim.region().max.x, aim.region().min.z, aim.region().max.z, climb.known ? " known" : "", !possible ? "closed" : ticks < 0 ? "none" : ticks + " ticks", climb.work() / 1.0e6, (WorkClock.nanos() - t0) / 1.0e9));
        }

        private void grab(RouteChainGrab grab) {
            if (grab != null) {
                PlanSearch[] own = new PlanSearch[1];
                PlanSearch search = grab.search(from.player, least, from.player.onGround || from.aloft, () -> over() || spent(own[0]), (player, keys, yaws) -> {
                    firmly(player, keys.length, () -> grabbed(this, player, keys, yaws));
                });
                own[0] = search;
                plates.put(search, grab);
                turns.add(search);
            }
        }

        private void hold(boolean early) {
            held = !early;
            if (from.node.stands() || from.node.ladder < 0 || from.aloft || spot != null || settled()) {
                return;
            }
            PlanLadder there = map.map.ladders[to.ladder];
            int[] keys = new int[RouteChainHold.MOST];
            float[] yaws = new float[RouteChainHold.MOST];
            FastPlayer[] states = RouteChainHold.states(timeline == null ? new FastWorld[]{world} : later(from.tick), map.map.ladders[from.node.ladder], from.player, keys, yaws);
            int wall = 0;
            while (wall < RouteChainHold.MOST && states[wall] != null && !states[wall].collidedHorizontally) {
                wall++;
            }
            if (wall == RouteChainHold.MOST || states[wall] == null || early && wall < LEAST_HOLD) {
                return;
            }
            held = true;
            grabNanos = early ? grabNanos + GRAB_NANOS / 2 : Math.max(grabNanos, HOLD_NANOS);
            lasting |= !early;
            int climbed = wall + 1;
            PlanSearch[] own = new PlanSearch[1];
            own[0] = new RouteChainGrab(timeline == null ? new FastWorld[]{world} : later(from.tick + climbed), there.x, (int) Math.floor(to.height), there.z, floor, null).search(states[wall], least, false, () -> over() || spent(own[0]), (player, k, y) -> {
                int[] all = Arrays.copyOf(keys, climbed + k.length);
                float[] turned = Arrays.copyOf(yaws, all.length);
                System.arraycopy(k, 0, all, climbed, k.length);
                System.arraycopy(y, 0, turned, climbed, y.length);
                grabbed(this, player, all, turned);
            });
            turns.add(early ? 0 : turns.size(), named(own[0], "held" + climbed));
        }

        private void walled() {
            PlanLadder ladder = map.map.ladders[to.ladder];
            double[] beside = {0.5 + HOLD_WALL * ladder.normalX, 0.5 + HOLD_WALL * ladder.normalZ};
            grab(new RouteChainGrab(timeline == null ? new FastWorld[]{world} : later(from.tick), ladder.x, (int) Math.floor(to.height), ladder.z, Double.NaN, beside));
        }

        private void firmly(FastPlayer player, int ticks, Runnable take) {
            if (!loose(player, ticks)) {
                take.run();
            } else if (slipped == null) {
                slipped = take;
                slippedAt = nanos + WorkClock.nanos() - sliced;
            }
        }

        private boolean loose(FastPlayer player, int ticks) {
            if (!GRAB_HOLDS || settled() || spot != null || from.aloft || slipped != null && nanos + WorkClock.nanos() - sliced > slippedAt + LOOSE_NANOS) {
                return false;
            }
            FastPlayer[] states = RouteChainHold.states(timeline == null ? new FastWorld[]{world} : later(from.tick + ticks), map.map.ladders[to.ladder], player, new int[RouteChainHold.MOST], new float[RouteChainHold.MOST]);
            for (FastPlayer state : states) {
                if (state != null && state.collidedHorizontally) {
                    return false;
                }
            }
            return true;
        }

        private boolean spent(PlanSearch search) {
            boolean spent = nanos + WorkClock.nanos() - sliced > (from.aloft ? ALOFT_NANOS : grabNanos);
            if (!spent || !GRABS_GO_ON || search == null || from.aloft || search.sims() == 0L) {
                return spent;
            }
            search.rest();
            return false;
        }

        private PlanSearch named(PlanSearch search, String name) {
            names.put(search, name);
            return search;
        }

        private PlanSearch search(int target, int spare) {
            PlanSearch.Config c = new PlanSearch.Config();
            c.threads = 1;
            c.maxTicks = target;
            c.leastTicks = target;
            c.spare = spare;
            c.extraTicks = MOST_TICKS;
            c.listWork = 30_000L;
            c.shares = true;
            c.catches = false;
            c.eager = true;
            c.slices = true;
            c.eagerMiss = 0.05;
            c.byOrder = false;
            c.dive = 0.1;
            c.ways = true;
            c.spread = 1.0;
            c.mostRepeats = spare == config.hopsSpare ? MOST_REPEATS : 0;
            c.coarse = true;
            c.mostAlike = 2;
            c.byEntry = true;
            c.mapped = mapped;
            c.harvest = (player, keys, yaws) -> harvested(this, player, keys, yaws);
            c.cancelled = () -> {
                PlanSearch search = now;
                if (search != null && WorkClock.nanos() - turnEnds > 0L) {
                    search.rest(0L);
                }
                return over();
            };
            return new PlanSearch(worldAt(from.tick), later(from.tick), from.player, aim, c);
        }

        private boolean kicks() {
            boolean waited = tier == 0 || kickWork > 0L && landed == Integer.MAX_VALUE && (work - kickWork > RouteChainSwim.AFTER[Math.min(tier, RouteChainSwim.WIDE)] || tier == RouteChainSwim.FULL && opened && turns.isEmpty());
            if (kick == null && tier <= (config.guessed ? 0 : RouteChainSwim.WIDE) && waited) {
                kick = RouteChainSwim.kick(worldAt(from.tick), later(from.tick), from.player, to.left == 0.0 ? goal : springy(from.node, to), tier, kicksKnown);
                if (kick != null) {
                    kick.twice = !config.guessed || from.before != null;
                    kick.crew = config.crew;
                }
                tier++;
            }
            return kick != null && (dry || kickNanos <= RouteChainSwim.KICK_SHARE * (nanos - kickNanos));
        }

        private boolean kicksOn() {
            return kick != null || kickWork > 0L && landed == Integer.MAX_VALUE && tier <= RouteChainSwim.FULL && !config.guessed;
        }

        private void kicks(long t0) {
            long before = kick.work();
            boolean had = past(to);
            config.crew.kicking(to.surface, placed, 1);
            RouteChainCrew.Seek seek = config.crew.starts(RouteChain.this, seeks(to));
            boolean on;
            try {
                on = RouteChainSwim.slice(kick, tier - 1, () -> over() || !had && past(to), (player, keys, yaws) -> harvested(this, player, keys, yaws));
            } finally {
                config.crew.ends(seek);
                config.crew.kicking(to.surface, placed, -1);
            }
            work += Math.max(1L, kick.work() - before);
            kickWork += Math.max(1L, kick.work() - before);
            kickNanos += WorkClock.nanos() - t0;
            aside.addAndGet(WorkClock.nanos() - t0);
            nanos += WorkClock.nanos() - t0;
            note(String.format(Locale.ROOT, "kicked %s%s at %d to %s tier %d%s, %.2fM in %.1f s of %.2fM, %.2fM by others, tick %d%s", joint ? "joint " : "", map.name(from.node), from.tick, map.name(to), tier - 1, second ? " second" : "", (kick.work() - before) / 1.0e6, (WorkClock.nanos() - t0) / 1.0e9, kick.work() / 1.0e6, kick.helped() / 1.0e6, kick.tick(), on ? "" : " ends"));
            if (!on) {
                ended(kick.tick());
                kick = null;
            }
            done = (opened || config.guessed) && turns.isEmpty() && !kicksOn();
        }

        private void ended(int tick) {
            if (!config.drySwims || landed < Integer.MAX_VALUE || settled() || over()) {
                return;
            }
            if (kickEnded < 0) {
                dried.merge(key(from, to), 1, Integer::sum);
                parched.merge(to.surface, 1, Integer::sum);
            } else if (tick <= kickEnded) {
                tier = RouteChainSwim.WIDE + 1;
            }
            kickEnded = tick;
        }

        void slice() {
            long t0 = WorkClock.nanos();
            sliced = t0;
            if (looks) {
                from.ahead = map.reached(from.player, from.node, from.looks == 0 ? LOOKS : FAR_LOOKS, config.sight << from.looks, RouteChain.this::over);
                from.looks++;
                from.lent = false;
                done = true;
                nanos += WorkClock.nanos() - t0;
                return;
            }
            if (mends) {
                mend.slice();
                return;
            }
            if (rush) {
                long ends = cpu() + RUSH_CPU;
                rushEnds = ends;
                if (grabs) {
                    catches(RUSH_CPU);
                    if (RUSH_GRABS > 0 && landed == Integer.MAX_VALUE && needBy == Integer.MAX_VALUE && !over() && solid(from)) {
                        if (rushGrabs.merge(rushGrab(from, to), 1, Integer::sum) <= RUSH_REACHES) {
                            reaches();
                        }
                    }
                } else if (from.node.ladder >= 0) {
                    leaves();
                } else {
                    exact();
                    boolean near = !brief && landed == Integer.MAX_VALUE && Math.min(exactBound, misses.getOrDefault(key(from, to), Double.POSITIVE_INFINITY)) < (from.node.bounce > 0.0 ? BOUNCED_NEAR : SPEEDS_NEAR);
                    boolean springs = from.node.bounce > 0.0 && solid(from.before);
                    boolean stands = near && solid(from) && !strides(ends);
                    if (near && (springs || stands && solid(from.before)) && cpu() < ends) {
                        Leg leg = new Leg(from.before, to, least, 1.0);
                        leg.joint = true;
                        leg.solves(from.before, Collections.singletonList(from.node), ends);
                        nearly |= leg.nearly;
                        told.append(leg.told);
                    }
                    if (stands && landed == Integer.MAX_VALUE && !solid(from.before) && cpu() < ends) {
                        solves(from, Collections.<RouteChainMap.Node>emptyList(), ends);
                    }
                }
                done = true;
                nanos += WorkClock.nanos() - t0;
                return;
            }
            if (runs) {
                RouteTailRun run = new RouteTailRun(tick -> worldAt(from.tick + tick), from.player, STEPPING && tries % 2 == 0 ? map.stepping(from.node) : map.together(from.node), map.place(to), tries, RouteChain.this::over).springs(least(from.node, to)).until(to.latest - begins - from.tick);
                if (WARMS) {
                    run.knows(flown(), warm || tries > MOST_RUNS);
                }
                run.landings(RUN_KEPT, arrival -> harvested(this, arrival.player, arrival.keys, arrival.yaws));
                if (AFRESH && run.landed().isEmpty() && (warm || tries > MOST_RUNS) && !over() && !flown().get().isEmpty() && afresh(from)) {
                    run.knows(flown(), false);
                    run.landings(RUN_KEPT, arrival -> harvested(this, arrival.player, arrival.keys, arrival.yaws));
                }
                config.crew.flies(flight(), run.landed());
                work += run.work;
                missed = run.miss;
                lasts();
                done = true;
                nanos += WorkClock.nanos() - t0;
                return;
            }
            placed = RouteChainCrew.ALONE && swims && config.crew.shares(config.threads) && !(kickWork > 0L && kick == null);
            if (placed && !config.crew.seeks(to.surface, config.threads, settled())) {
                return;
            }
            boolean before = RunGroup.first(RouteChainCrew.FIRST && swims && !settled());
            try {
                searches(t0);
            } finally {
                RunGroup.first(before);
                if (placed) {
                    config.crew.leaves(to.surface);
                }
            }
        }

        private Supplier<List<RouteTailRun.Flight>> flown() {
            Object way = flight();
            return () -> config.crew.flown(way);
        }

        private Object flight() {
            return Arrays.<Object>asList(map.root(from.node), map.corner(to));
        }

        private void lasts() {
            if (!timely(this)) {
                return;
            }
            int open = (int) (to.latest - begins);
            RouteTailRun still = new RouteTailRun(tick -> worldAt(open), from.player, map.together(from.node), map.place(to), tries, RouteChain.this::over);
            if (WARMS) {
                still.knows(flown(), warm);
            }
            still.landings(1, arrival -> lasts = Math.min(lasts, arrival.keys.length));
            work += still.work;
        }

        private void lasts(Function<FastWorld, RouteTailSpeed> still) {
            boolean asks = EXACT_NEEDS && timeline != null && mend != null && !settled() && (to.left < from.node.left || !to.stands()) && foremost(from.node) && ends.merge(key(from, to), 1, Integer::sum) <= MOST_ENDS;
            if (!asks) {
                return;
            }
            int first = Math.max(0, from.tick - ENDS_BEFORE);
            int last = from.tick + least + ENDS_WITHIN;
            for (int end = first + 1; end <= last && !over(); end++) {
                FastWorld world = worldAt(end - 1);
                if (worldAt(end) == world) {
                    continue;
                }
                int[] ticks = {Integer.MAX_VALUE};
                RouteTailSpeed run = still.apply(world);
                run.landings(1, arrival -> ticks[0] = Math.min(ticks[0], arrival.keys.length));
                work += run.work;
                told.append(String.format(Locale.ROOT, " until%d:%s(%.2f)", end, ticks[0] == Integer.MAX_VALUE ? "none" : "" + ticks[0], run.bound));
                if (ticks[0] < Integer.MAX_VALUE && end - ticks[0] < from.tick && end - ticks[0] > 0) {
                    needBy = end - ticks[0];
                    return;
                }
            }
        }

        private void rise() {
            risen = true;
            AABB region = aim.region();
            if (region == null || from.node.stands() || !to.stands() || from.player.onGround || region.min.y <= from.player.posY || region.min.y > from.player.posY + RouteChainRise.HIGHEST) {
                return;
            }
            RouteChainRise rise = new RouteChainRise(tick -> worldAt(from.tick + tick), from.player, region, RouteChain.this::over);
            for (RouteChainRise.Arrival arrival : rise.search()) {
                harvested(this, arrival.player, arrival.keys, arrival.yaws);
            }
        }

        private boolean tooHigh() {
            return RouteChain.this.tooHigh(from.node, to);
        }

        private boolean quick() {
            boolean pending = quickSeed > 0 && !quicked;
            if (!QUICK_ALWAYS && !pending && !stuck()) {
                return false;
            }
            boolean asks = QUICKS && !quicked && !swims && !grabs && !further && !joint && landed == Integer.MAX_VALUE && (pending || !settled()) && from.node.stands() && to.stands() && (from.node.bounce == 0.0 ? from.player.onGround : QUICK_BOUNCES && from.player.motionY > PlanReach.BOUNCE);
            boolean few = config.threads < QUICK_ALL_FROM;
            quicked = true;
            if (asks && (QUICK_LONGEST > 0 && least >= QUICK_LONGEST || tooHigh())) {
                misses.merge(key(from, to), Double.POSITIVE_INFINITY, Math::min);
                return false;
            }
            if (!asks || strayed(misses.getOrDefault(key(from, to), Double.POSITIVE_INFINITY)) || quicks.getOrDefault(key(from, to), 0) >= (misses.getOrDefault(key(from, to), Double.POSITIVE_INFINITY) < CLOSE_CALL ? MOST_CLOSE_CALLS : MOST_QUICKS)) {
                double missed = asks ? misses.getOrDefault(key(from, to), 0.0) : 0.0;
                apart = missed < Double.POSITIVE_INFINITY ? missed : 0.0;
                return false;
            }
            int again = quickly;
            nearest = quickSeed == 0 ? Double.POSITIVE_INFINITY : nearest;
            List<RouteTailRun.Arrival> all = new ArrayList<RouteTailRun.Arrival>();
            boolean enough = false;
            int seed = quickSeed;
            long ends = QUICK_CPU > 0L ? cpu() + QUICK_CPU : Long.MAX_VALUE;
            boolean hopped = false;
            boolean asked = false;
            Set<RouteTailRun.Arrival> given = new HashSet<RouteTailRun.Arrival>();
            for (; seed <= QUICK_SEEDS && !enough && !over() && cpu() < ends && !outbounced(); seed++) {
                boolean tiny = seed < QUICK_SEEDS;
                if (HOPS_SOONER && !tiny && all.isEmpty() && nearest < HOPS_NEAR && (stuck() || HOPS_OVER_SLIME && from.node.bounce > 0.0)) {
                    asked = true;
                    misses.merge(key(from, to), nearest, Math::min);
                    hopped = before(nearest);
                    if (hopped) {
                        break;
                    }
                }
                if (tiny || nearest < QUICK_NEAR) {
                    RouteTailRun run = new RouteTailRun(tick -> worldAt(from.tick + tick), from.player, map.together(from.node), map.place(to), again * (QUICK_SEEDS + 1) + seed, RouteChain.this::over).springs(least(from.node, to)).until(to.latest - begins - from.tick).quick(tiny ? QUICK_TINY : few ? QUICK_WORK / QUICK_SMALLER : QUICK_WORK, tiny);
                    if (WARMS && seed == 0) {
                        run.knows(flown(), false);
                    }
                    run.landings(RUN_KEPT, all::add);
                    config.crew.flies(flight(), run.landed());
                    work += run.work;
                    nearest = Math.min(nearest, run.miss);
                    atOnce(all, given);
                    enough = strayed(nearest) || few && (QUICK_IN_TURN || all.stream().anyMatch(arrival -> !map.poor(to, from.node, arrival.player.motionY)));
                }
            }
            boolean whole = !few || seed > QUICK_SEEDS || strayed(nearest);
            if (hopped) {
                quicked = true;
                quickSeed = seed;
                quicks.merge(key(from, to), 1, Integer::sum);
                misses.merge(key(from, to), nearest, Math::min);
                told.append(String.format(Locale.ROOT, " quick+:%d(%.2f)", (WorkClock.nanos() - sliced) / 1_000_000L, nearest));
                return true;
            }
            nearest = whole && all.isEmpty() ? Math.min(nearest, stepping(nearest, again, all, ends)) : nearest;
            all.sort((a, b) -> Integer.compare(a.keys.length, b.keys.length));
            for (RouteTailRun.Arrival arrival : all.subList(0, Math.min(RUN_KEPT, all.size()))) {
                if (given.add(arrival)) {
                    harvested(this, arrival.player, arrival.keys, arrival.yaws);
                }
            }
            boolean lands = false;
            for (RouteTailRun.Arrival arrival : all) {
                lands |= landed < Integer.MAX_VALUE && !map.poor(to, from.node, arrival.player.motionY);
            }
            quickSeed = seed;
            quicked = lands || whole;
            apart = quicked && nearest < Double.POSITIVE_INFINITY ? nearest : 0.0;
            quickly += quicked ? 1 : 0;
            if (!lands && quicked) {
                quicks.merge(key(from, to), 1, Integer::sum);
                if (!MISS_KNOWN || nearest < Double.POSITIVE_INFINITY || least >= UNMEASURED_LONG) {
                    misses.merge(key(from, to), nearest, Math::min);
                    beyond(nearest);
                }
                quicked = nearest >= CLOSE_CALL || quickly >= MOST_CLOSE_TRIES;
                quickSeed = 0;
                lands = !asked && before(nearest);
            }
            told.append(String.format(Locale.ROOT, " quick%s:%d(%.2f)", lands ? "+" : "", (WorkClock.nanos() - sliced) / 1_000_000L, nearest));
            return lands;
        }

        private void atOnce(List<RouteTailRun.Arrival> all, Set<RouteTailRun.Arrival> given) {
            int soonest = Integer.MAX_VALUE;
            for (RouteTailRun.Arrival arrival : given) {
                soonest = Math.min(soonest, arrival.keys.length);
            }
            RouteTailRun.Arrival best = null;
            for (RouteTailRun.Arrival arrival : all) {
                best = arrival.keys.length < (best == null ? soonest : best.keys.length) ? arrival : best;
            }
            if (AT_ONCE && !config.plain && best != null) {
                given.add(best);
                harvested(this, best.player, best.keys, best.yaws);
            }
        }

        private boolean outbounced() {
            if (!OUTBOUNCES || config.plain || swims || to.bounce <= 0.0 || !map.slow(from.node, to)) {
                return false;
            }
            double mine = from.node.hops.get(to).bounce;
            for (RouteChainMap.Hop hop : to.back) {
                if (!hop.swims && hop.bounce > mine + HIGHER && !hop.from.stops.isEmpty() && !map.slow(hop.from, to)) {
                    return true;
                }
            }
            return false;
        }

        private void beyond(double miss) {
            if (!BEYOND || !strayed(miss)) {
                return;
            }
            double x = to.x - from.node.x;
            double z = to.z - from.node.z;
            double far = Math.sqrt(x * x + z * z);
            for (RouteChainMap.Node other : map.nodes) {
                double alongX = other.x - from.node.x;
                double alongZ = other.z - from.node.z;
                double further = Math.sqrt(alongX * alongX + alongZ * alongZ);
                boolean behind = other != to && other.stands() && further >= far && other.height >= to.height - BEYOND_LOWER && alongX * x + alongZ * z >= BEYOND_ALONG * further * far;
                if (behind) {
                    misses.putIfAbsent(key(from, other), miss);
                }
            }
        }

        private long cpu() {
            return THREADS.isCurrentThreadCpuTimeSupported() ? THREADS.getCurrentThreadCpuTime() : 0L;
        }

        private boolean strayed(double miss) {
            return miss > FAR_MISS && miss < Double.POSITIVE_INFINITY;
        }

        private double stepping(double nearest, int again, List<RouteTailRun.Arrival> all, long ends) {
            List<AABB> tops = STEPPING && nearest < STEPS_NEAR ? map.stepping(from.node) : Collections.<AABB>emptyList();
            double out = Double.POSITIVE_INFINITY;
            for (int seed = 0; tops.size() > map.together(from.node).size() && seed < STEP_SEEDS && all.isEmpty() && !over() && cpu() < ends; seed++) {
                RouteTailRun run = new RouteTailRun(tick -> worldAt(from.tick + tick), from.player, tops, map.place(to), again * STEP_SEEDS + seed, RouteChain.this::over).springs(least(from.node, to)).until(to.latest - begins - from.tick).quick(QUICK_WORK, false);
                run.landings(RUN_KEPT, all::add);
                work += run.work;
                out = Math.min(out, run.miss);
            }
            told.append(String.format(Locale.ROOT, out < Double.POSITIVE_INFINITY ? " steps(%.2f)" : "", out));
            return out;
        }

        private boolean solves() {
            boolean asks = SOLVES && !config.plain && !solved && !swims && !grabs && !further && !joint && landed == Integer.MAX_VALUE && !settled() && to.stands() && !map.map.surfaces[to.surface].perch && solid(from);
            if (!asks) {
                return false;
            }
            long starts = cpu();
            boolean near = misses.getOrDefault(key(from, to), Double.POSITIVE_INFINITY) < SPEEDS_NEAR;
            if (!near && !measured) {
                measured = true;
                double apart = new RouteTailSpeed(tick -> worldAt(from.tick + tick), from.player, Arrays.asList(own(from.node), map.place(to)), 0, SOLVE_WORK, RouteChain.this::over).apart(SPEEDS_NEAR);
                near = apart > SOLVE_FITS && apart < SPEEDS_NEAR;
                told.append(String.format(Locale.ROOT, " apart:%d(%.3f)", (cpu() - starts) / 1_000_000L, apart));
            }
            solving.addAndGet(cpu() - starts);
            if (!near) {
                return false;
            }
            solved = true;
            starts = cpu();
            boolean lands = strides(starts + SOLVE_CPU) || solves(from, Collections.<RouteChainMap.Node>emptyList(), starts + SOLVE_CPU);
            List<RouteChainMap.Node> over = new ArrayList<RouteChainMap.Node>();
            Stop at = from;
            for (int back = 1; back < MOST_LEAPS && !lands && solid(at.before) && cpu() < starts + SOLVE_CPU && !over(); back++) {
                over.add(0, at.node);
                at = at.before;
                Leg leg = new Leg(at, to, over.size() * least, 1.0);
                leg.joint = true;
                lands = leg.solves(at, over, starts + SOLVE_CPU);
                nearly |= leg.nearly;
                work += leg.work;
                told.append(leg.told);
            }
            solving.addAndGet(cpu() - starts);
            return lands;
        }

        private boolean strides(long ends) {
            AABB own = own(from.node);
            AABB there = map.place(to);
            double far = away(own, there);
            for (RouteChainMap.Hop hop : from.node.hops.values()) {
                RouteChainMap.Node beside = hop.to;
                double up = beside.height - from.node.height;
                if (!WALKS || hop.swims || beside == to || !beside.stands() || beside.bounce > 0.0 || Math.abs(up) < 0.01 || Math.abs(up) > MovementRules.STEP_HEIGHT) {
                    continue;
                }
                AABB plate = own(beside);
                if (away(own, plate) < BESIDE && away(plate, there) < far - CLOSER_BY && cpu() < ends && !over() && solves(from, Collections.singletonList(beside), ends)) {
                    return true;
                }
            }
            return false;
        }

        private double away(AABB a, AABB b) {
            double x = Math.max(0.0, Math.max(b.min.x - a.max.x, a.min.x - b.max.x));
            double z = Math.max(0.0, Math.max(b.min.z - a.max.z, a.min.z - b.max.z));
            return Math.sqrt(x * x + z * z);
        }

        private AABB own(RouteChainMap.Node node) {
            return RouteTailSpeed.grown(map.place(node), map.together(node));
        }

        private boolean solves(Stop at, List<RouteChainMap.Node> over, long ends) {
            AABB own = own(at.node);
            double room = Math.max(own.max.x - own.min.x, own.max.z - own.min.z);
            RouteChainMap.Node last = over.isEmpty() ? at.node : over.get(over.size() - 1);
            for (int extra = over.isEmpty() ? 1 : 0; extra + over.size() < MOST_LEAPS && room >= extra * LEAP_ROOM && landed == Integer.MAX_VALUE && !over() && cpu() < ends; extra++) {
                List<Object> way = Arrays.<Object>asList(at.node, new ArrayList<RouteChainMap.Node>(over), extra, to);
                if (unsolved.getOrDefault(way, 0) >= MOST_UNSOLVED) {
                    continue;
                }
                List<AABB> pads = new ArrayList<AABB>(Collections.nCopies(extra + 1, own));
                for (RouteChainMap.Node node : over) {
                    pads.add(own(node));
                }
                int first = extra + 1;
                pads.add(map.place(to));
                long t0 = cpu();
                RouteTailSpeed[] runs = new RouteTailSpeed[1];
                RouteTailSpeed run = new RouteTailSpeed(tick -> worldAt(at.tick + tick), at.player, pads, unsolved.getOrDefault(way, 0), SOLVE_WORK, () -> over() || cpu() > (runs[0].bound < SOLVE_CLOSE ? ends + SOLVE_LONGER : ends)).slimy(to.bounce > 0.0).springs(map.least(last, to)).until(to.latest - begins - at.tick);
                for (int k = 0; k < over.size(); k++) {
                    if (over.get(k).bounce > 0.0) {
                        run.bounces(first + k);
                    }
                }
                runs[0] = run;
                run.landings(1, arrival -> harvested(this, arrival.player, arrival.keys, arrival.yaws));
                work += run.work;
                nearly |= Math.min(run.miss, run.bound) < SOLVE_CLOSE;
                if (landed < Integer.MAX_VALUE) {
                    unsolved.remove(way);
                } else {
                    unsolved.merge(way, 1, Integer::sum);
                }
                told.append(String.format(Locale.ROOT, " solve%s%d+%d:%d(%.3f)", landed < Integer.MAX_VALUE ? "+" : "", over.size(), extra, (cpu() - t0) / 1_000_000L, run.miss));
            }
            return landed < Integer.MAX_VALUE;
        }

        private boolean before(double nearest) {
            if (!HOPS || nearest >= HOPS_NEAR || outbounced() || from.before == null || from.before.node == from.node || !from.before.player.onGround || !stood(from.before.node) || !stuck() && !(HOPS_OVER_SLIME && from.node.bounce > 0.0)) {
                return false;
            }
            int turn = hopTurns.merge(Arrays.<Object>asList(from.before.node, from.node, to), 1, Integer::sum) - 1;
            if (turn >= MOST_HOP_TURNS) {
                return false;
            }
            Leg leg = new Leg(from.before, to, from.keys.length + least, 1.0);
            leg.joint = true;
            leg.between = from.node;
            leg.hopped = turn * HOPS_AT_ONCE;
            leg.sliced = WorkClock.nanos();
            boolean lands = leg.hops();
            work += leg.work;
            told.append(leg.told);
            return lands;
        }

        private boolean stood(RouteChainMap.Node node) {
            return node.stands() || START_HOPS && node == map.start && map.map.start >= 0;
        }

        private boolean caught;
        private boolean left;
        private boolean crossed;

        private boolean crosses() {
            boolean asks = EXACT_CROSSES && !config.plain && !crossed && grabs && !swims && spot == null && !from.aloft && landed == Integer.MAX_VALUE && !settled() && from.node.ladder >= 0 && to.ladder >= 0 && to.ladder != from.node.ladder
                    && !map.map.ladders[from.node.ladder].wet() && !map.map.ladders[to.ladder].wet();
            crossed = true;
            if (!asks) {
                return false;
            }
            long starts = cpu();
            boolean[] caught = new boolean[1];
            RouteTailCross run = new RouteTailCross(tick -> worldAt(from.tick + tick), from.player, map.map.ladders[from.node.ladder], map.map.ladders[to.ladder], rungs(to), CROSS_WORK, RouteChain.this::over).until(to.latest - begins - from.tick);
            run.landings(RUN_KEPT, arrival -> {
                caught[0] = true;
                grabbed(caught(this, arrival.player), arrival.player, arrival.keys, arrival.yaws);
            });
            work += run.work;
            solving.addAndGet(cpu() - starts);
            told.append(String.format(Locale.ROOT, " cross%s:%d(%.2f)", caught[0] ? "+" : "", (cpu() - starts) / 1_000_000L, run.bound));
            return caught[0];
        }

        private boolean leaves() {
            boolean asks = EXACT_LEAVES && !config.plain && !left && !swims && !grabs && !further && !joint && landed == Integer.MAX_VALUE && !from.node.stands() && from.node.ladder >= 0 && to != null && to.stands() && !map.map.ladders[from.node.ladder].wet();
            left = true;
            if (!asks) {
                return false;
            }
            RouteTailLeave run = new RouteTailLeave(tick -> worldAt(from.tick + tick), from.player, map.map.ladders[from.node.ladder], map.place(to), LEAVE_WORK, RouteChain.this::over).springs(least(from.node, to)).until(to.latest - begins - from.tick);
            run.landings(RUN_KEPT, arrival -> harvested(this, arrival.player, arrival.keys, arrival.yaws));
            work += run.work;
            if (landed == Integer.MAX_VALUE && !over()) {
                stays(run.bound);
            }
            told.append(String.format(Locale.ROOT, " leave%s:%d(%.2f)", landed < Integer.MAX_VALUE ? "+" : "", (WorkClock.nanos() - sliced) / 1_000_000L, run.bound));
            return landed < Integer.MAX_VALUE;
        }

        private void stays(double nearest) {
            boolean asks = EXACT_NEEDS && timeline != null && mend != null && !settled() && nearest > EXACT_SURE && to.left < from.node.left && from.before != null && from.before.node.stands() && ends.merge(key(from, to), 1, Integer::sum) <= MOST_ENDS;
            int last = from.tick + LEAVE_WITHIN;
            for (int end = Math.max(1, from.tick - ENDS_BEFORE); asks && end <= last && !over(); end++) {
                FastWorld world = worldAt(end - 1);
                if (worldAt(end) == world) {
                    continue;
                }
                int[] ticks = {Integer.MAX_VALUE};
                RouteTailLeave run = new RouteTailLeave(tick -> world, from.player, map.map.ladders[from.node.ladder], map.place(to), LEAVE_WORK, RouteChain.this::over).springs(least(from.node, to));
                run.landings(1, arrival -> ticks[0] = Math.min(ticks[0], arrival.keys.length));
                work += run.work;
                told.append(String.format(Locale.ROOT, " leaves%d:%s(%.2f)", end, ticks[0] == Integer.MAX_VALUE ? "none" : "" + ticks[0], run.bound));
                if (ticks[0] < Integer.MAX_VALUE && end - ticks[0] < from.tick && end - ticks[0] > 0) {
                    needBy = end - ticks[0];
                    return;
                }
            }
        }

        private long catchEnds;

        private boolean catches() {
            return catches(CATCH_NANOS);
        }

        private boolean catches(long most) {
            boolean asks = EXACT_CATCHES && !config.plain && !caught && grabs && !swims && spot == null && landed == Integer.MAX_VALUE && !settled() && to.ladder >= 0 && !map.map.ladders[to.ladder].wet() && (from.node.stands() || from.aloft || !from.player.onGround);
            caught = true;
            if (!asks) {
                return false;
            }
            long starts = cpu();
            catchEnds = starts + most;
            boolean stands = from.node.stands() && from.player.onGround;
            AABB own = from.node.stands() ? own(from.node) : from.node.ladder >= 0 ? cube(from.node) : new AABB(new Vec3dCore(from.player.posX - 0.3, from.player.posY, from.player.posZ - 0.3), new Vec3dCore(from.player.posX + 0.3, from.player.posY + 1.8, from.player.posZ + 0.3));
            double room = Math.max(own.max.x - own.min.x, own.max.z - own.min.z);
            for (int extra = 0; extra < CATCH_LEAPS && landed == Integer.MAX_VALUE && !over() && (extra == 0 || stands && room >= extra * LEAP_ROOM); extra++) {
                catches(this, from, Collections.nCopies(extra + 1, own));
            }
            Stop before = from.before;
            boolean lands = landed < Integer.MAX_VALUE;
            if (!lands && stands && before != null && before.node != from.node && before.node.stands() && before.player.onGround && before.node.bounce == 0.0 && !over()) {
                Leg leg = new Leg(before, to, from.keys.length + least, 1.0);
                leg.grabs = true;
                leg.joint = true;
                leg.between = from.node;
                leg.sliced = WorkClock.nanos();
                catchEnds = cpu() + most * (stuck() ? CATCH_BACK : 1);
                for (int extra = 0; extra < 2 && leg.landed == Integer.MAX_VALUE && !over(); extra++) {
                    List<AABB> pads = new ArrayList<AABB>();
                    pads.add(own(before.node));
                    pads.addAll(Collections.nCopies(extra + 1, own));
                    catches(leg, before, pads);
                }
                lands = leg.landed < Integer.MAX_VALUE;
            }
            if (!lands && !from.aloft && !over()) {
                lasts(world -> new RouteTailSpeed(tick -> world, from.player, Arrays.asList(own, cube(to)), tries, CATCH_WORK, RouteChain.this::over).against(map.map.ladders[to.ladder]));
            }
            told.append(String.format(Locale.ROOT, " catch%s:%d", landed < Integer.MAX_VALUE ? "+" : lands ? "++" : "", (cpu() - starts) / 1_000_000L));
            solving.addAndGet(cpu() - starts);
            return lands;
        }

        private void catches(Leg leg, Stop at, List<AABB> over) {
            List<AABB> pads = new ArrayList<AABB>(over);
            pads.add(cube(to));
            RouteTailSpeed run = new RouteTailSpeed(tick -> worldAt(at.tick + tick), at.player, pads, tries, CATCH_WORK, () -> over() || cpu() > catchEnds).against(map.map.ladders[to.ladder]).until(to.latest - begins - at.tick);
            run.landings(RUN_KEPT, arrival -> leg.firmly(arrival.player, arrival.keys.length, () -> grabbed(leg, arrival.player, arrival.keys, arrival.yaws)));
            work += run.work;
        }

        private boolean reaches() {
            boolean asks = REACHES && !reached && grabs && !swims && spot == null && landed == Integer.MAX_VALUE && !settled() && from.node.stands() && from.node.bounce == 0.0 && from.player.onGround && (rush || stuck()) && !map.map.ladders[to.ladder].wet();
            int turn = asks ? reaches.merge(Arrays.<Object>asList(from.node, reached(to)), 1, Integer::sum) : MOST_REACHES;
            reached |= asks;
            if (turn >= MOST_REACHES || farReaches.getOrDefault(Arrays.<Object>asList(from.node, reached(to)), 0) >= MOST_FAR_REACHES) {
                return false;
            }
            double nearest = Double.POSITIVE_INFINITY;
            boolean[] caught = new boolean[1];
            for (int seed = 0; seed < HOPS_AT_ONCE && !caught[0] && (seed == 0 || nearest < REACH_FAR) && !over(); seed++) {
                RouteTailHops run = new RouteTailHops(tick -> worldAt(from.tick + tick), from.player, map.together(from.node), rungs(to), rungs(to), 1, turn * HOPS_AT_ONCE + seed, HOPS_WORK, RouteChain.this::over).against(map.map.ladders[to.ladder]).until(to.latest - begins - from.tick);
                run.landings(RUN_KEPT, arrival -> {
                    caught[0] = true;
                    grabbed(COLUMN_REACHES ? caught(this, arrival.player) : this, arrival.player, arrival.keys, arrival.yaws);
                });
                work += run.work;
                nearest = Math.min(nearest, run.miss);
            }
            strays = !caught[0] && nearest >= STRAYS;
            if (!caught[0] && nearest >= REACH_FAR) {
                farReaches.merge(Arrays.<Object>asList(from.node, reached(to)), 1, Integer::sum);
            }
            told.append(String.format(Locale.ROOT, " reach%s:%d(%.2f)", caught[0] ? "+" : "", (WorkClock.nanos() - sliced) / 1_000_000L, nearest));
            long reached = WorkClock.nanos() - sliced;
            boolean lands = caught[0] || reachesFromBefore(nearest);
            grabNanos += REACH_FREE ? config.plain ? reached : WorkClock.nanos() - sliced : 0L;
            return lands;
        }

        private boolean reachesFromBefore(double nearest) {
            if (!REACHES_TWICE || nearest >= HOPS_NEAR || from.before == null || from.before.node == from.node || !from.before.player.onGround || !from.before.node.stands() || over()) {
                return false;
            }
            int turn = hopTurns.merge(Arrays.<Object>asList(from.before.node, from.node, reached(to)), 1, Integer::sum) - 1;
            if (turn >= MOST_HOP_TURNS) {
                return false;
            }
            Leg leg = new Leg(from.before, to, from.keys.length + least, 1.0);
            leg.grabs = true;
            leg.joint = true;
            leg.between = from.node;
            leg.sliced = WorkClock.nanos();
            double closest = Double.POSITIVE_INFINITY;
            for (int seed = 0; seed < HOPS_AT_ONCE && leg.landed == Integer.MAX_VALUE && !over(); seed++) {
                RouteTailHops run = new RouteTailHops(tick -> worldAt(leg.from.tick + tick), leg.from.player, map.together(from.node), rungs(to), rungs(to), 2, turn * HOPS_AT_ONCE + seed, HOPS_WORK, RouteChain.this::over).against(map.map.ladders[to.ladder]).until(to.latest - begins - leg.from.tick);
                run.landings(RUN_KEPT, arrival -> grabbed(leg, arrival.player, arrival.keys, arrival.yaws));
                work += run.work;
                closest = Math.min(closest, run.miss);
            }
            told.append(String.format(Locale.ROOT, " twice%s:%d(%.2f)", leg.landed < Integer.MAX_VALUE ? "+" : "", (WorkClock.nanos() - leg.sliced) / 1_000_000L, closest));
            return leg.landed < Integer.MAX_VALUE;
        }

        private List<Object> reached(RouteChainMap.Node rung) {
            return COLUMN_REACHES ? column(rung) : cell(rung);
        }

        private AABB rungs(RouteChainMap.Node rung) {
            PlanLadder ladder = map.map.ladders[rung.ladder];
            AABB one = cube(rung);
            return COLUMN_REACHES ? new AABB(new Vec3dCore(one.min.x, Math.max(ladder.low, one.min.y - MOST_RUNGS), one.min.z), new Vec3dCore(one.max.x, Math.min(ladder.high + 1.0, one.max.y + MOST_RUNGS), one.max.z)) : one;
        }

        private AABB cube(RouteChainMap.Node rung) {
            PlanLadder ladder = map.map.ladders[rung.ladder];
            double floor = Math.floor(rung.height);
            return new AABB(new Vec3dCore(ladder.x, floor, ladder.z), new Vec3dCore(ladder.x + 1.0, floor + 1.0, ladder.z + 1.0));
        }

        private boolean hops() {
            boolean asks = HOPS && joint && between != null && !swims && !further && hopped < MOST_HOPPED && landed == Integer.MAX_VALUE && !settled() && from.player.onGround && stood(from.node) && between.stands() && to.stands() && (stuck() || HOPS_OVER_SLIME && between.bounce > 0.0)
                    && misses.getOrDefault(key(between, to, false), Double.POSITIVE_INFINITY) < HOPS_NEAR;
            if (!asks) {
                return false;
            }
            double nearest = Double.POSITIVE_INFINITY;
            long ends = HOPS_CPU > 0L ? cpu() + HOPS_CPU : Long.MAX_VALUE;
            for (int seed = 0; seed < HOPS_AT_ONCE && landed == Integer.MAX_VALUE && !over() && (HOPS_CPU <= 0L || cpu() < ends); seed++) {
                RouteTailHops run = new RouteTailHops(tick -> worldAt(from.tick + tick), from.player, map.together(between), map.place(to), hopped++, HOPS_WORK, () -> over() || HOPS_CPU > 0L && cpu() > ends).springs(least(between, to)).until(to.latest - begins - from.tick);
                run.landings(RUN_KEPT, arrival -> harvested(this, arrival.player, arrival.keys, arrival.yaws));
                work += run.work;
                nearest = Math.min(nearest, run.miss);
            }
            told.append(String.format(Locale.ROOT, " hops%s:%d(%.2f)", landed < Integer.MAX_VALUE ? "+" : "", (WorkClock.nanos() - sliced) / 1_000_000L, nearest));
            return landed < Integer.MAX_VALUE;
        }

        private boolean exacts;
        private double exactBound = Double.POSITIVE_INFINITY;
        private boolean nearly;

        private void exact() {
            boolean asks = EXACT && !config.plain && !exacted && !swims && !grabs && !further && !joint && landed == Integer.MAX_VALUE && from.node.stands() && to != null && to.stands() && (rush || from.node.bounce == 0.0 && from.player.onGround);
            exacted = true;
            if (!asks) {
                return;
            }
            List<AABB> tops = map.together(from.node);
            AABB pad = RouteTailSpeed.grown(map.place(from.node), tops);
            AABB there = to.left == 0.0 && aim.region() != null ? inside(map.place(to), aim.region()) : map.place(to);
            if (map.map.surfaces[to.surface].perch) {
                if (RIMS && config.rushes && to.left > 0.0 && rim(pad, there)) {
                    hopeless = true;
                    told.append(" rim");
                    return;
                }
                held(pad, there);
                return;
            }
            RouteTailSpeed run = new RouteTailSpeed(tick -> worldAt(from.tick + tick), from.player, Arrays.asList(pad, there), tries, EXACT_WORK, rush ? () -> over() || cpu() > rushEnds : RouteChain.this::over).slimy(to.bounce > 0.0).springs(least(from.node, to)).until(to.latest - begins - from.tick);
            run.landings(RUN_KEPT, arrival -> harvested(this, arrival.player, arrival.keys, arrival.yaws));
            work += run.work;
            if (landed == Integer.MAX_VALUE && !over()) {
                lasts(world -> new RouteTailSpeed(tick -> world, from.player, Arrays.asList(pad, there), tries, EXACT_WORK, RouteChain.this::over).slimy(to.bounce > 0.0).springs(least(from.node, to)));
            }
            exactBound = run.bound;
            boolean refused = landed == Integer.MAX_VALUE && needBy == Integer.MAX_VALUE && run.asked > 0 && run.bound > EXACT_SURE && run.bound < Double.POSITIVE_INFINITY && whole(pad, tops) && (there.min.y <= pad.min.y || apart(pad, there));
            if (refused) {
                misses.merge(key(from, to), run.bound, Math::min);
                measured = true;
            }
            told.append(String.format(Locale.ROOT, " exact%s:%d(%.2f)", landed < Integer.MAX_VALUE ? "+" : refused ? "-" : "", (WorkClock.nanos() - sliced) / 1_000_000L, landed < Integer.MAX_VALUE ? 0.0 : run.bound));
            hopeless = refused || config.exactEnough && !settled() && run.asked == 0 && there.min.y - pad.min.y > EXACT_RISE;
            exacts = landed < Integer.MAX_VALUE;
        }

        private double least(RouteChainMap.Node from, RouteChainMap.Node to) {
            return RUSH_WEAK && rush ? map.leastEased(from, to) : map.least(from, to);
        }

        private boolean rim(AABB pad, AABB there) {
            double up = there.min.y - pad.min.y;
            return up >= 0.0 && up < RIM_HIGH && there.min.x < pad.max.x + RIM_NEAR && there.max.x > pad.min.x - RIM_NEAR && there.min.z < pad.max.z + RIM_NEAR && there.max.z > pad.min.z - RIM_NEAR;
        }

        private void held(AABB pad, AABB there) {
            double nearest = Double.POSITIVE_INFINITY;
            long ends = cpu() + HELD_CPU;
            BooleanSupplier stops = rush ? () -> over() || cpu() > ends : RouteChain.this::over;
            for (AABB floor : floors(there)) {
                for (int extra = 0; extra < 2 && landed == Integer.MAX_VALUE && !stops.getAsBoolean(); extra++) {
                    List<AABB> pads = new ArrayList<AABB>(Collections.nCopies(extra + 1, pad));
                    pads.add(there);
                    RouteTailSpeed run = new RouteTailSpeed(tick -> worldAt(from.tick + tick), from.player, pads, tries, EXACT_WORK, stops).over(floor).until(to.latest - begins - from.tick);
                    run.landings(RUN_KEPT, arrival -> harvested(this, arrival.player, arrival.keys, arrival.yaws));
                    work += run.work;
                    nearest = Math.min(nearest, run.bound);
                }
            }
            told.append(String.format(Locale.ROOT, " held%s:%d(%.2f)", landed < Integer.MAX_VALUE ? "+" : "", (WorkClock.nanos() - sliced) / 1_000_000L, landed < Integer.MAX_VALUE ? 0.0 : nearest));
            exacts = landed < Integer.MAX_VALUE;
        }

        private List<AABB> floors(AABB there) {
            List<AABB> out = new ArrayList<AABB>();
            java.util.BitSet under = map.map.surfaces[to.surface].floors;
            for (int f = under.nextSetBit(0); f >= 0; f = under.nextSetBit(f + 1)) {
                for (double[] r : map.map.surfaces[f].rects) {
                    if (r[0] < there.max.x + PlanReach.STEP && r[1] > there.min.x - PlanReach.STEP && r[2] < there.max.z + PlanReach.STEP && r[3] > there.min.z - PlanReach.STEP) {
                        out.add(new AABB(new Vec3dCore(r[0], there.min.y, r[2]), new Vec3dCore(r[1], there.min.y, r[3])));
                    }
                }
            }
            return out;
        }

        private AABB inside(AABB place, AABB goal) {
            double west = Math.max(place.min.x, goal.min.x);
            double east = Math.min(place.max.x, goal.max.x);
            double north = Math.max(place.min.z, goal.min.z);
            double south = Math.min(place.max.z, goal.max.z);
            return west < east && north < south ? new AABB(new Vec3dCore(west, place.min.y, north), new Vec3dCore(east, place.max.y, south)) : place;
        }

        private boolean whole(AABB pad, List<AABB> tops) {
            for (AABB top : tops) {
                if (top.min.x < pad.min.x - EXACT_LEVEL || top.max.x > pad.max.x + EXACT_LEVEL || top.min.z < pad.min.z - EXACT_LEVEL || top.max.z > pad.max.z + EXACT_LEVEL) {
                    return false;
                }
            }
            return true;
        }

        private boolean apart(AABB pad, AABB there) {
            return there.min.x > pad.max.x || there.max.x < pad.min.x || there.min.z > pad.max.z || there.max.z < pad.min.z;
        }

        private boolean echoes() {
            boolean asks = ECHOES && !echoed && !swims && !grabs && !further && !joint && landed == Integer.MAX_VALUE && !settled() && !from.node.stands() && to.stands();
            echoed = true;
            List<Stop> known = asks ? climbed(from, to) : Collections.<Stop>emptyList();
            if (known.isEmpty()) {
                return false;
            }
            Random random = new Random(from.tick);
            RouteChainEcho echo = new RouteChainEcho(tick -> worldAt(from.tick + tick), from.player, map.place(to));
            for (Stop stop : known) {
                RouteTailRun.Arrival arrival = echo.of(stop.before.player, stop.keys, stop.yaws, random);
                if (arrival != null) {
                    harvested(this, arrival.player, arrival.keys, arrival.yaws);
                }
            }
            work += echo.work;
            told.append(String.format(Locale.ROOT, " echo%s:%d(%.2f)", landed < Integer.MAX_VALUE ? "+" : "", (WorkClock.nanos() - sliced) / 1_000_000L, echo.miss));
            return landed < Integer.MAX_VALUE;
        }

        private void searches(long t0) {
            if (RISES && !risen && !swims && !grabs && !further) {
                rise();
            }
            if (swims && kicks()) {
                kicks(t0);
                return;
            }
            exact();
            if (hopeless) {
                done = hopeless && !solves();
                nanos += WorkClock.nanos() - t0;
                return;
            }
            if (exacts && config.exactEnough && !settled() && to.left > 0.0 && landed < Integer.MAX_VALUE && next == 0) {
                done = true;
                nanos += WorkClock.nanos() - t0;
                return;
            }
            if (safely(this::catches)) {
                done = config.exactEnough;
                nanos += WorkClock.nanos() - t0;
                return;
            }
            if (safely(this::crosses)) {
                done = config.exactEnough;
                nanos += WorkClock.nanos() - t0;
                return;
            }
            boolean plans = PLANS_FIRST && !swims && !grabs && from.node.stands() && next == 0;
            if (safely(this::leaves) && config.exactEnough && !settled() && to.left > 0.0 && next == 0) {
                done = true;
                nanos += WorkClock.nanos() - t0;
                return;
            }
            if (echoes() || safely(this::solves) || !plans && (safely(this::quick) || safely(this::solves) || safely(this::hops) || safely(this::reaches))) {
                nanos += WorkClock.nanos() - t0;
                return;
            }
            if (!opened) {
                opened = true;
                open();
                opens.incrementAndGet();
                again.addAndGet(before ? 1 : 0);
                opening.addAndGet(WorkClock.nanos() - t0);
                before = true;
            }
            if (next == 0 && skips()) {
                next++;
                work++;
                nanos += LENGTHY_NANOS[0];
            } else {
                search(t0);
            }
            if (QUICK_AFTER && plans && !quicked && landed == Integer.MAX_VALUE && !over() && !quicks.containsKey(key(from, to)) && quick()) {
                nanos += WorkClock.nanos() - t0;
                return;
            }
            while (grabs && !done && landed == Integer.MAX_VALUE && nanos + WorkClock.nanos() - t0 <= (nanos == 0L && looked ? GRAB_LOOK_NANOS : GRAB_RUN_NANOS) && stuck() && !over()) {
                search(t0);
            }
            while (trims() && nanos + WorkClock.nanos() - t0 <= TRIM_NANOS && !over()) {
                search(t0);
            }
            boolean corners = CORNERS && !cornered && !swims && !grabs && !further && !from.node.stands() && to.stands();
            while (corners && eager && !done && !skips() && landed == Integer.MAX_VALUE && nanos + WorkClock.nanos() - t0 <= CORNER_WAIT && !over()) {
                search(t0);
            }
            if (corners && landed == Integer.MAX_VALUE && (done || nanos + WorkClock.nanos() - t0 > CORNER_WAIT)) {
                cornered = true;
                corner();
            }
            if (CORNERS && CLIMBS_QUICKER && !cornered && !swims && !grabs && !further && !from.node.stands() && to.stands() && landed < Integer.MAX_VALUE && landed > least + 1 && !settled() && behindTime.on() && !over()) {
                cornered = true;
                corner();
            }
            done |= swims && turns.isEmpty();
            done &= !kicksOn() && (quicked || quickSeed == 0);
            nanos += WorkClock.nanos() - t0;
        }

        private boolean skips() {
            boolean plain = !done && !swims && !grabs && !further && !joint && to.stands() && to.bounce == 0.0;
            return LENGTHY_SKIPS && plain && !settled() && (least >= LENGTHY_FROM[0] && !climbs() || BEYOND && least >= BEYOND_FROM && from.node.stands() && strayed(misses.getOrDefault(key(from, to), 0.0)));
        }

        private boolean climbs() {
            return CLIMBS_FIRST && to != null && to.stands() && from.node.stands() && to.height > from.node.height + CLIMB_UP;
        }

        private boolean trims() {
            boolean plain = !done && !turns.isEmpty() && !swims && !grabs && !further && !joint && from.node.stands() && to.stands() && to.bounce == 0.0;
            return plain && landed < Integer.MAX_VALUE && landed > least + TRIM_FROM && !settled() && foremost(to);
        }

        private long turn() {
            return next > 1 || settled() ? config.sliceWork : (long) (FIRST_TURN * config.sliceWork);
        }

        private void search(long t0) {
            if (!done && !turns.isEmpty()) {
                PlanSearch search = turns.get(next++ % turns.size());
                long before = search.work();
                long sliceBegan = WorkClock.nanos();
                int had = landed;
                turnBegan = before;
                turnEnds = sliceBegan + (TURN_NANOS > 0L && next == 1 && !swims && !grabs && !settled() ? TURN_NANOS : JOINT_ENDS && !config.plain && joint && !swims && !grabs && !settled() && landed == Integer.MAX_VALUE ? Math.max(0L, jointNanos(config.plain) - nanos) : Long.MAX_VALUE / 4L);
                now = search;
                kepts = 0;
                search.slice(grabs ? work == 0L ? GRAB_FIRST : GRAB_WORK : swims ? RouteChainSwim.SLICE : turn());
                now = null;
                work += Math.max(1L, search.work() - before);
                if (names.containsKey(search) && told.length() < 400) {
                    told.append(' ').append(names.get(search)).append(landed < had ? "+" : "").append(':').append((WorkClock.nanos() - sliceBegan) / 1_000_000L).append(kepts > 0 ? String.format(Locale.ROOT, "(%d from %d to %d)", kepts, (landedAt - sliceBegan) / 1_000_000L, (keptAt - sliceBegan) / 1_000_000L) : "");
                }
                if (fresh && !swims) {
                    fresh = false;
                    for (double descent : config.descents) {
                        int target = least + (int) Math.round(descent * (landed - least));
                        if (target < landed) {
                            turns.add(search(target, -1));
                        }
                    }
                } else if (search.idle()) {
                    turns.remove(search);
                    names.remove(search);
                    RouteChainGrab grab = plates.remove(search);
                    grab(grab == null ? null : grab.after(search));
                    if (GRAB_HOLDS && grabs && !held && turns.isEmpty() && landed == Integer.MAX_VALUE) {
                        hold(false);
                    }
                }
                if (slipped != null && !walled) {
                    walled = true;
                    walled();
                }
                done = turns.isEmpty() || grabs && nanos + WorkClock.nanos() - t0 > given();
                if (slipped != null && (landed < Integer.MAX_VALUE || done || nanos + WorkClock.nanos() - t0 > slippedAt + LOOSE_NANOS)) {
                    if (landed == Integer.MAX_VALUE) {
                        slipped.run();
                    }
                    slipped = null;
                }
            }
        }
    }

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteChainRests rests;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private final Config config;
    private final Result result = new Result();
    private final StringBuilder note = new StringBuilder();
    private final List<Leg> legs = new ArrayList<Leg>();
    private final List<Stop> stops = new ArrayList<Stop>();
    private int closed;
    private volatile double passed = Double.POSITIVE_INFINITY;
    private double furthest = Double.POSITIVE_INFINITY;
    private long moved;
    private boolean eased;
    private final List<Leg> expired = new ArrayList<Leg>();
    private final Map<List<Object>, Integer> ledRuns = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, RouteChainKick> kicksKnown = new ConcurrentHashMap<List<Object>, RouteChainKick>();
    private final Map<List<Object>, Integer> quicks = new ConcurrentHashMap<List<Object>, Integer>();
    private long hurriesAt;
    private final Map<List<Object>, Integer> reaches = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<RouteChainMap.Node, List<FastPlayer>> weak = new ConcurrentHashMap<RouteChainMap.Node, List<FastPlayer>>();
    private final Map<List<Object>, Integer> ledFurther = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> farReaches = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> hopTurns = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, Double> misses = new ConcurrentHashMap<List<Object>, Double>();
    private long ledTurns;
    private final Map<List<Object>, Integer> refusals = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> ledGrabs = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Long> led = new HashMap<List<Object>, Long>();
    private final List<Leg> regrabs = new ArrayList<Leg>();
    private final Map<List<Object>, Integer> regrabbed = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Long> worked = new HashMap<List<Object>, Long>();
    private final Map<List<Object>, Integer> failed = new HashMap<List<Object>, Integer>();
    private final Set<List<Object>> stairs = new HashSet<List<Object>>();
    private final Map<List<Object>, Integer> blocked = new HashMap<List<Object>, Integer>();
    private final Map<RouteChainMap.Node, Integer> glanced = new HashMap<RouteChainMap.Node, Integer>();
    private int glanceTurn;
    private final AtomicInteger crashes = new AtomicInteger();
    private final Map<List<Object>, Integer> climbs = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<Integer, Integer> parched = new ConcurrentHashMap<Integer, Integer>();
    private final Map<List<Object>, Integer> dried = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> missed = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, List<double[]>> spreads = new HashMap<List<Object>, List<double[]>>();
    private final Map<List<Object>, Integer> joints = new HashMap<List<Object>, Integer>();
    private final long began = System.nanoTime();
    private RouteChainMap map;
    private volatile int limit = Integer.MAX_VALUE;
    private static final long NOT_DRY = -1L;
    private volatile long dryAt = NOT_DRY;
    private volatile boolean walking;
    private int ownLimit;
    private long walkingUntil;
    private int arrivals;
    private volatile int outside = Integer.MAX_VALUE;
    private final RouteChainSeams seams;
    private final RouteChainSeams.Config sewing = new RouteChainSeams.Config();
    private final AtomicLong aside = new AtomicLong();
    private final AtomicLong opens = new AtomicLong();
    private final AtomicLong again = new AtomicLong();
    private final AtomicLong opening = new AtomicLong();
    private final Map<List<Object>, Integer> pioneered = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> pioneeredAt = new HashMap<List<Object>, Integer>();
    private final Map<String, double[]> spent = new java.util.TreeMap<String, double[]>();
    private final AtomicLong seaming = new AtomicLong();
    private final AtomicLong chaining = new AtomicLong();
    private final List<PlanSearch.Given> given = new ArrayList<PlanSearch.Given>();
    private final ArrayDeque<PlanSearch.Given> finds = new ArrayDeque<PlanSearch.Given>();
    private boolean telling;
    private boolean mapped;
    private int begins;
    private final Set<List<Object>> waited = new HashSet<List<Object>>();
    private final List<Leg> staying = new ArrayList<Leg>();
    private final Map<RouteChainMap.Node, Integer> needed = new HashMap<RouteChainMap.Node, Integer>();
    private final Map<RouteChainMap.Node, Integer> ranTo = new HashMap<RouteChainMap.Node, Integer>();
    private final Map<RouteChainMap.Node, Integer> warmed = new HashMap<RouteChainMap.Node, Integer>();
    private final Map<Stop, Integer> ranFrom = new HashMap<Stop, Integer>();
    private final Map<List<Object>, Integer> runs = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Long> chased = new HashMap<List<Object>, Long>();
    private final Map<List<Object>, Integer> rerun = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> idleRuns = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Long> gripped = new HashMap<List<Object>, Long>();
    private final Set<List<Object>> alive = new HashSet<List<Object>>();
    private final Set<List<Object>> dead = new HashSet<List<Object>>();
    private final Set<List<Object>> known = new HashSet<List<Object>>();
    private boolean fronted;
    private final Map<List<Object>, Integer> furthering = new HashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> quickest = new HashMap<List<Object>, Integer>();
    private final Map<Stop, Integer> reran = new HashMap<Stop, Integer>();
    private final RouteChainLate behindTime = new RouteChainLate();
    private RouteChainLessons lessons = new RouteChainLessons();
    private final Map<List<Object>, Integer> taught = new HashMap<List<Object>, Integer>();
    private int chaseTurn;
    private final Map<List<Object>, Leg> ran = new HashMap<List<Object>, Leg>();
    private int runTurn;
    private final Map<List<Object>, Long> stayed = new HashMap<List<Object>, Long>();
    private int stayTurn;
    private RouteTailMend mend;
    private Stop root;
    private int mendTurn;
    private int busy;
    private int turn;
    private int swam;
    private RouteChainFirst first;
    private RouteChainWater water;
    private final Leg help = new Leg(null, null, 0, 0.0);
    private int head;
    private boolean rested;
    private final List<Stop> roots = new ArrayList<Stop>();

    public RouteChain(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.origin = origin.copy();
        this.goal = goal;
        this.reach = WaveRoute.reach(goal);
        this.config = config;
        this.arrivals = config.behind;
        sewing.cancelled = this::over;
        sewing.full = () -> config.crowded.getAsBoolean();
        sewing.threads = config.threads;
        sewing.patience = config.dry;
        sewing.plain = config.plain;
        sewing.onRoute = this::shortened;
        this.seams = new RouteChainSeams(world, timeline, origin, goal, sewing);
        this.rests = new RouteChainRests(this::worldAt, this.origin, reach::reached);
    }

    private void shortened(int[] keys, float[] yaws) {
        synchronized (this) {
            if (keys.length >= limit) {
                return;
            }
            limit = keys.length;
            result.keys = keys.clone();
            result.yaws = yaws.clone();
            note("SEAMS " + keys.length);
            dryAt = NOT_DRY;
            finds(keys, yaws);
        }
        tellFinds();
    }

    private void finds(int[] keys, float[] yaws) {
        if (config.onRoute != null) {
            synchronized (finds) {
                finds.addLast(new PlanSearch.Given(keys.clone(), yaws.clone()));
            }
        }
    }

    private void tellFinds() {
        while (true) {
            PlanSearch.Given newest;
            synchronized (finds) {
                newest = telling ? null : finds.pollLast();
                if (newest == null) {
                    return;
                }
                telling = true;
            }
            try {
                config.onRoute.accept(newest.keys, newest.yaws);
            } finally {
                synchronized (finds) {
                    telling = false;
                }
            }
        }
    }

    public synchronized void shorten(int[] keys, float[] yaws) {
        if (!mapped) {
            given.add(new PlanSearch.Given(keys.clone(), yaws.clone()));
            return;
        }
        boolean first = !result.found();
        int ticks = seams.shorter(keys, yaws);
        if (ticks < limit) {
            limit = ticks;
            result.keys = Arrays.copyOf(keys, limit);
            result.yaws = Arrays.copyOf(yaws, limit);
            note("GIVEN " + limit);
            dryAt = NOT_DRY;
            handOver(first);
            notifyAll();
        }
    }

    private boolean settled() {
        return result.found() && !walking;
    }

    private int under() {
        return walking ? ownLimit : Math.min(limit, outside);
    }

    private void walkOn(int ticks) {
        walking = OWN_WALK && !config.firstOnly;
        ownLimit = (int) (ticks * OWN_LONGER);
        walkingUntil = chaining.get() + (long) (OWN_SECONDS * config.threads * 1.0e9);
        if (walking) {
            note("own way goes on");
        }
    }

    private void handOver(boolean first) {
        if (first && map.prior) {
            map.prior = false;
            map.aim(goal.region());
        }
        for (Stop stop : first ? stops : new ArrayList<Stop>()) {
            seams.reached(stop.player, keys(stop), yaws(stop), stop.node.left);
        }
    }

    private boolean legs() {
        return !RouteChainLean.ON || !result.found() || walking || dryAt >= 0L && !tiredLegs();
    }

    private boolean tiredLegs() {
        long since = dryAt;
        return RouteChainLean.ON && result.found() && since >= 0L && chaining.get() - since > RouteChainLean.LEG_NANOS;
    }

    private void sewn(boolean more) {
        dryAt = more ? tiredLegs() ? dryAt : NOT_DRY : dryAt < 0L ? chaining.get() : dryAt;
    }

    private long rest() {
        long t0 = System.nanoTime();
        config.crew.help(REST_MILLIS);
        return Thread.currentThread().isInterrupted() ? IDLE_NANOS : System.nanoTime() - t0;
    }

    private void swumBetter(int[] keys, float[] yaws) {
        synchronized (this) {
            int before = limit;
            shorten(keys, yaws);
            if (limit < before) {
                finds(result.keys, result.yaws);
            }
        }
        tellFinds();
    }

    private boolean swum() {
        int[] keys;
        float[] yaws;
        synchronized (this) {
            if (water == null || !result.found()) {
                return false;
            }
            keys = result.keys;
            yaws = result.yaws;
        }
        long t0 = System.nanoTime();
        water.route(keys, yaws);
        boolean more = water.slice();
        seaming.addAndGet(more ? System.nanoTime() - t0 : 0L);
        return more;
    }

    private void sew() {
        while (result.found() && !over() && (chaining.get() + seaming.get()) * (walking ? OWN_SEAMS : config.seams) >= seaming.get()) {
            long t0 = System.nanoTime();
            boolean more = seams.slice();
            seaming.addAndGet(System.nanoTime() - t0);
            if (!more) {
                return;
            }
        }
    }

    public void shorterThan(int ticks) {
        outside = ticks;
    }

    public double look() {
        if (map == null) {
            map = RouteChainMap.withPerches(world, timeline, origin, Collections.singletonList(goal.region()), config.threads, config.plain, config.cancelled);
            map.trueEdges = map.trueEdges && config.rushes;
            map.aim(goal.region());
            if (RouteChainTruth.ON) {
                RouteChainTruth truth = new RouteChainTruth(map, world, origin, config.cancelled);
                truth.walks(TRUTH_NANOS);
                note(truth.note());
            }
            seams.map(map.map, map.fallen, map);
            water = RouteChainWater.ON && head == 0 ? new RouteChainWater(this, map, goal, origin, config.threads, this::over, this::swumBetter) : null;
        }
        return map.start.left;
    }

    public String noted() {
        return note.toString();
    }

    public double dry() {
        look();
        return map.dry();
    }

    public Result run() {
        look();
        sewing.threads = config.threads;
        result.left = map.start.left;
        note(String.format(Locale.ROOT, "map %s left %.0f, %s", map, map.start.left, map.times));
        if (config.leastLeft > 0.0 && (map.start.left < config.leastLeft || map.start.left == Double.POSITIVE_INFINITY)) {
            result.work += map.work();
            result.note = note.toString();
            return result;
        }
        if (RouteChainPrior.ON && given.isEmpty()) {
            map.prior = true;
            map.aim(goal.region());
            note(String.format(Locale.ROOT, "prior left %.0f", map.start.left));
        }
        if (given.isEmpty() || !config.onlyGiven) {
            RouteChainMap.Node own = STANDS_AT_START && origin.onGround ? map.on(map.map.surfaceUnder(origin), origin.posX, origin.posZ) : null;
            root = new Stop(null, origin.copy(), new int[0], new float[0], own != null && own.bounce == 0.0 && own.left < Double.POSITIVE_INFINITY ? own : map.start);
            stops.add(root);
            mend = MENDS && (map.start.latest < Double.POSITIVE_INFINITY || HURRIES && map.nodes.stream().anyMatch(node -> node.vanishes)) ? new RouteTailMend(world, timeline, origin, map, config.threads, () -> over() || settled(), config.crowded, this::mended).paired().orders(config.rushes && MEND_ORDERS) : null;
        }
        synchronized (this) {
            mapped = true;
            for (PlanSearch.Given route : given) {
                shorten(route.keys, route.yaws);
            }
        }
        atlas = config.climbs && begins == 0 && head == 0 && root != null ? new RouteAtlasFeed(this, origin, goal, () -> over() || result.found(), this::climbed, this::note) : null;
        int ahead = !result.found() ? RouteChainFirst.heads(config, map.start.left) : 0;
        first = ahead > 0 ? new RouteChainFirst(this, map, origin, goal, config, ahead) : null;
        lessons = first == null ? lessons : first.lessons;
        if (!stops.isEmpty() && guesses()) {
            guess(stops.get(0));
        }
        RouteChainGrowth[] growth = new RouteChainGrowth[1];
        Runnable worker = () -> {
            long idle = 0L;
            if (first != null) {
                first.work();
            }
            while (idle < (config.onlyGiven || tiredLegs() ? GIVEN_IDLE_NANOS : IDLE_NANOS)) {
                growth[0].looks(ticksFound(), this::wades);
                if (growth[0].leaves()) {
                    return;
                }
                if (first != null && !finished() && first.join()) {
                    continue;
                }
                if (RouteChainCrew.ALONE && !over() && config.crew.serve(config.threads, SERVE_MILLIS)) {
                    continue;
                }
                if (atlas != null && !finished() && atlas.due(chaining.get())) {
                    if (atlas.slice(foremost(atlas.nearest()), map)) {
                        idle = 0L;
                        continue;
                    }
                }
                Leg leg = legs() ? take() : null;
                if (leg == help) {
                    config.crew.help(0L);
                    continue;
                }
                if (leg != null) {
                    long t0 = System.nanoTime();
                    boolean fronts = leg.fronts;
                    leg.fronts = false;
                    slice(leg);
                    tellFinds();
                    long took = System.nanoTime() - t0;
                    chaining.addAndGet(took);
                    fronting.addAndGet(fronts ? took : 0L);
                    swum();
                    sew();
                    idle = 0L;
                } else if (!over() && !result.found() && starves()) {
                    idle = 0L;
                } else if (over() || !result.found()) {
                    return;
                } else {
                    swum();
                    long t0 = System.nanoTime();
                    boolean sewn = seams.slice();
                    seaming.addAndGet(System.nanoTime() - t0);
                    sewn(sewn || seams.working());
                    long rested = sewn ? 0L : rest();
                    idle = sewn || seams.working() ? 0L : idle + rested;
                }
            }
        };
        growth[0] = new RouteChainGrowth(config, worker);
        PlanLoose.together(config.threads, worker);
        growth[0].joins();
        note(growth[0].note());
        tellFinds();
        for (Leg leg : legs) {
            note(leg, "left");
        }
        costs();
        result.work += map.work();
        note(closed + " closed, " + opened());
        note(seams.note());
        if (atlas != null) {
            note(atlas.note());
        }
        if (mend != null) {
            note(mend.state());
        }
        if (water != null) {
            note(water.note());
        }
        if (first != null) {
            note(first.note());
        }
        result.note = note.toString();
        return result;
    }

    boolean finished() {
        return result.found() || over();
    }

    private int ticksFound() {
        int[] keys = result.keys;
        return keys == null ? 0 : keys.length;
    }

    void startAt(RouteChainMap known, RouteChainMap.Node node, FastPlayer resting, FastPlayer moving, RouteChainFirst first, int head, int since) {
        this.begins = since;
        this.map = new RouteChainMap(known);
        this.first = first;
        this.lessons = first.lessons;
        this.head = head;
        this.mapped = true;
        RouteChainMap.Node own = map.nodes.get(node.id);
        for (FastPlayer player : new FastPlayer[]{moving, resting}) {
            Stop root = new Stop(null, player, new int[0], new float[0], own);
            guess(root);
            roots.add(root);
        }
        stops.add(roots.get(0));
    }

    synchronized Map<Stop, Set<RouteChainMap.Node>> known() {
        Map<Stop, Set<RouteChainMap.Node>> out = new LinkedHashMap<Stop, Set<RouteChainMap.Node>>();
        for (Stop stop : stops) {
            out.put(stop, new HashSet<RouteChainMap.Node>(stop.tried));
        }
        for (Leg leg : legs) {
            if (!leg.looks && leg.landed == Integer.MAX_VALUE && out.containsKey(leg.from)) {
                out.get(leg.from).remove(leg.to);
            }
        }
        return out;
    }

    synchronized int adopt(Stop from, int[] keys, float[] yaws, Stop end, Map<Stop, Set<RouteChainMap.Node>> theirs) {
        FastPlayer[] states = states(from, keys, yaws);
        int shift = keys.length - end.tick;
        Map<Stop, Stop> own = new HashMap<Stop, Stop>();
        ArrayDeque<Stop> line = new ArrayDeque<Stop>();
        for (Stop stop = end; stop.before != null; stop = stop.before) {
            line.addFirst(stop);
        }
        Stop last = from;
        for (Stop stop : line) {
            int now = last.tick - from.tick;
            int tick = stop.tick + shift;
            if (tick > now && same(states[tick], stop.player)) {
                last = adopt(stop, last, Arrays.copyOfRange(keys, now, tick), Arrays.copyOfRange(yaws, now, tick), states[tick], theirs.get(stop));
                own.put(stop, last);
            }
        }
        for (Stop stop : theirs.keySet()) {
            Stop before = stop.before == null || own.containsKey(stop) ? null : own.get(stop.before);
            FastPlayer[] played = before == null ? null : states(before, stop.keys, stop.yaws);
            if (played != null && same(played[stop.keys.length], stop.player)) {
                own.put(stop, adopt(stop, before, stop.keys, stop.yaws, played[stop.keys.length], theirs.get(stop)));
            }
        }
        notifyAll();
        return own.containsKey(end) ? own.size() : 0;
    }

    private Stop adopt(Stop stop, Stop before, int[] keys, float[] yaws, FastPlayer player, Set<RouteChainMap.Node> tried) {
        Stop out = new Stop(before, player.copy(), keys, yaws, map.nodes.get(stop.node.id));
        out.rest = out.tick + stop.rest - stop.tick;
        out.crowd = stop.crowd;
        out.poor = stop.poor;
        out.swam = stop.swam;
        out.aloft = stop.aloft;
        for (RouteChainMap.Node node : tried == null ? Collections.<RouteChainMap.Node>emptySet() : tried) {
            out.tried.add(map.nodes.get(node.id));
        }
        out.node.visits++;
        out.node.came.add(out.tick);
        out.node.stops.add(out);
        stops.add(out);
        passed = dull(out) || weak(out) ? passed : Math.min(passed, out.node.left);
        if (first != null) {
            first.landed(head, out);
        }
        note(String.format(Locale.ROOT, "%s at %d TAKEN OVER [%.0f] from %s", map.name(out.node), out.tick, out.node.latest - begins, map.name(before.node)));
        return out;
    }

    private FastPlayer[] states(Stop from, int[] keys, float[] yaws) {
        FastPlayer p = from.player.copy();
        FastPlayer[] states = new FastPlayer[keys.length + 1];
        Movement189 movement = Movement189.on(worldAt(from.tick));
        states[0] = p.copy();
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.world(worldAt(from.tick + t));
            movement.tick(p, keys[t]);
            states[t + 1] = p.copy();
        }
        return states;
    }

    private static boolean exactly(FastPlayer a, FastPlayer b) {
        return a.posX == b.posX && a.posY == b.posY && a.posZ == b.posZ && a.motionX == b.motionX && a.motionY == b.motionY && a.motionZ == b.motionZ && a.onGround == b.onGround;
    }

    private static boolean same(FastPlayer a, FastPlayer b) {
        if (!TAKES_CLOSE) {
            return exactly(a, b);
        }
        return a.onGround == b.onGround && a.inWater == b.inWater && Math.abs(a.posY - b.posY) < (a.onGround ? SAME_HEIGHT : CLOSE_END) && Math.abs(a.motionY - b.motionY) < CLOSE_END
                && Far.of(a.posX - b.posX, a.posZ - b.posZ) < CLOSE_END && Far.of(a.motionX - b.motionX, a.motionZ - b.motionZ) < CLOSE_END;
    }

    public long idled() {
        return config.crew.idled();
    }

    private String opened() {
        return String.format(Locale.ROOT, "%d windows opened, %d of them again, in %.1f s", opens.get(), again.get(), opening.get() / 1.0e9);
    }

    synchronized String notes() {
        note(closed + " closed, " + opened());
        for (Leg leg : legs) {
            note(leg, "left");
        }
        if (config.crew.helped() > 0) {
            note.append(String.format(Locale.ROOT, "%n   resting threads helped %d times", config.crew.helped()));
        }
        return note.toString();
    }

    synchronized void drop() {
        legs.clear();
        stops.clear();
    }

    FastPlayer root(int[] keys, float[] yaws) {
        for (Stop stop : roots) {
            if (ends(stop, keys, yaws)) {
                return stop.player.copy();
            }
        }
        return null;
    }

    private boolean ends(Stop from, int[] keys, float[] yaws) {
        FastPlayer p = from.player.copy();
        Movement189 movement = Movement189.on(world);
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.world(worldAt(t));
            movement.tick(p, keys[t]);
        }
        return reach.reached(p);
    }

    private void slice(Leg leg) {
        try {
            leg.slice();
        } catch (RuntimeException e) {
            survives(e);
            leg.done = true;
        } finally {
            done(leg);
        }
    }

    private Leg picked() {
        while (true) {
            try {
                return next();
            } catch (RuntimeException e) {
                survives(e);
            }
        }
    }

    private boolean safely(BooleanSupplier part) {
        try {
            return part.getAsBoolean();
        } catch (RuntimeException e) {
            crashed(e, SURVIVES);
            return false;
        }
    }

    private void survives(RuntimeException problem) {
        crashed(problem, SURVIVES && crashes.incrementAndGet() <= MOST_CRASHES);
    }

    private void crashed(RuntimeException problem, boolean goesOn) {
        for (Throwable cause = problem; cause != null; cause = cause.getCause()) {
            if (cause instanceof CancellationException) {
                throw problem;
            }
        }
        if (!goesOn || over() || Thread.currentThread().isInterrupted()) {
            throw problem;
        }
        StackTraceElement[] at = problem.getStackTrace();
        note("CRASH " + problem + (at.length == 0 ? "" : " in " + at[0]) + (at.length < 2 ? "" : " from " + at[1]));
    }

    int step() {
        Leg leg;
        synchronized (this) {
            leg = over() ? null : picked();
            if (leg == null) {
                if (!over() && held()) {
                    return BUSY;
                }
                boolean dry = busy == 0 && arrivals >= MOST_ARRIVALS;
                if (busy == 0 && !rested && !roots.isEmpty()) {
                    rested = true;
                    stops.add(roots.get(1));
                    return BUSY;
                }
                arrivals += busy == 0 && !dry ? config.behind : 0;
                return dry || over() ? DRY : BUSY;
            }
            busy++;
            leg.busy = true;
            furthers(leg, 1);
        }
        long t0 = System.nanoTime();
        slice(leg);
        tellFinds();
        chaining.addAndGet(System.nanoTime() - t0);
        return STEPPED;
    }

    boolean joined(Stop from, int[] sent, float[] turns) {
        PlanSearch.Given route = rests.cut(sent, turns);
        int[] keys = route.keys;
        float[] yaws = route.yaws;
        if (head == 0) {
            boolean shorter;
            synchronized (this) {
                int before = limit;
                if (!result.found()) {
                    walkOn(keys.length);
                }
                shorten(keys, yaws);
                shorter = limit < before;
                if (shorter) {
                    finds(result.keys, result.yaws);
                }
            }
            tellFinds();
            return shorter;
        }
        synchronized (this) {
            if (result.found()) {
                return false;
            }
            result.keys = keys;
            result.yaws = yaws;
            notifyAll();
        }
        config.onRoute.accept(keys, yaws);
        return true;
    }

    private boolean over() {
        return config.cancelled.getAsBoolean() || config.firstOnly && result.found();
    }

    Map<List<Object>, RouteChainKick> kicksKnown() {
        return kicksKnown;
    }

    RouteChainCrew crew() {
        return config.crew;
    }

    FastWorld worldAt(int tick) {
        return timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

    FastWorld[] later(int tick) {
        return timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(tick, timeline.length - 1), timeline.length);
    }

    private double left(Stop stop) {
        if (stop.node.bounce == 0.0 || stop.ahead == null || stop.lent) {
            return stop.node.left;
        }
        double least = Double.POSITIVE_INFINITY;
        for (RouteChainMap.Reached at : stop.ahead) {
            RouteChainMap.Hop hop = stop.node.hops.get(at.node);
            least = at.node == stop.node ? least : Math.min(least, at.tick + at.node.left + (hop == null ? 0.0 : hop.wasted));
        }
        return Math.max(least, stop.node.left);
    }

    private double sooner(Stop stop) {
        double least = stop.node.left;
        if (stop.ahead != null) {
            least = Double.POSITIVE_INFINITY;
            for (RouteChainMap.Reached at : stop.ahead) {
                least = at.node == stop.node || at.node.part == stop.node.part ? least : Math.min(least, at.tick + at.node.left);
            }
        }
        return stop.tick + least;
    }

    private boolean late(Stop stop) {
        int before = 0;
        double mine = sooner(stop);
        for (Stop other : stop.node.stops) {
            before += other != stop && !(WAITERS_APART && other.paused < stop.paused) && !lower(other, stop) && sooner(other) < mine ? 1 : 0;
        }
        return before >= arrivals;
    }

    private double rank(Stop stop) {
        return stop.tick + (stop.ahead == null || ahead(stop) == Double.POSITIVE_INFINITY && stop.looks < MOST_LOOKS ? config.greed * stop.node.left : ahead(stop)) + config.again * stop.tries + stop.crowd + (widens(stop) ? WIDE_BEHIND : 0.0);
    }

    private boolean widens(Stop stop) {
        return WIDE_LATER && stop.ahead != null && stop.looks > 0 && stop.looks < MOST_LOOKS && !settled() && !stuck() && ahead(stop) == Double.POSITIVE_INFINITY && left(stop) > least();
    }

    private synchronized Leg take() {
        while (!over()) {
            walking &= chaining.get() < walkingUntil;
            Leg leg = picked();
            if (leg != null) {
                busy++;
                leg.busy = true;
                furthers(leg, 1);
                leg.eager = leg.eager || LEADS_CLIMB && !settled() && leg.to != null && !leg.grabs && !leg.swims && !leg.further && !leg.from.node.stands() && leg.to.stands() && leg.to.left < least();
                leg.looked = leg.looked || leg.grabs && leg.nanos == 0L && looked(leg);
                return leg;
            }
            boolean held = held();
            if (busy == 0 && !held && !settled() && arrivals < MOST_ARRIVALS) {
                arrivals += config.behind;
                continue;
            }
            if (busy == 0 && !held || result.found()) {
                result.dry |= !result.found();
                walking &= busy > 0;
                return null;
            }
            config.crew.resting(1);
            long napped = System.nanoTime();
            try {
                for (int nap = 0; nap < NAPS; nap++) {
                    if (config.crew.waits()) {
                        return help;
                    }
                    long t0 = System.nanoTime();
                    wait(NAP_MILLIS);
                    if (System.nanoTime() - t0 < TOLD_NANOS) {
                        break;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } finally {
                config.crew.resting(-1);
                config.crew.idled(System.nanoTime() - napped);
            }
        }
        return null;
    }

    private double least() {
        double least = Double.POSITIVE_INFINITY;
        for (Stop stop : stops) {
            least = poor(stop) || DEAD && begins + stop.tick > stop.node.latest ? least : Math.min(least, left(stop));
        }
        return least;
    }

    private boolean stuck() {
        return !settled() && chaining.get() - moved >= config.stalled * config.threads * 1.0e9;
    }

    private double moves() {
        double least = least();
        if (least < furthest) {
            furthest = least;
            moved = chaining.get();
        }
        return least;
    }

    private Leg joined() {
        Leg best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Leg leg : legs) {
            boolean fresh = leg.joint && !leg.swims && leg.next == 0 && leg.nanos == 0L && !leg.busy && !leg.done && !leg.waits() && !leg.hopeless();
            double value = fresh ? leg.from.tick + leg.least + leg.to.left : 0.0;
            if (fresh && value < least) {
                least = value;
                best = leg;
            }
        }
        return best;
    }

    private Leg front() {
        double least = moves();
        if (!stuck()) {
            leave(true);
            return null;
        }
        double most = least + config.frontier;
        Leg stay = STAYS && ++stayTurn % STAY_TURN == 0 ? stay(most) : null;
        if (stay != null) {
            return stay;
        }
        Leg best = null;
        int running = 0;
        for (Leg leg : legs) {
            running += leg.busy && leg.front ? 1 : 0;
            if (leg.busy || leg.done || leg.waits() || leg.work > config.patience || (leg.further || leg.joint || leg.landed < Integer.MAX_VALUE ? leg.to.left : left(leg.from)) > most || leg.hopeless()) {
                continue;
            }
            if (best == null || leg.effort() < best.effort()) {
                best = leg;
            }
        }
        if (running >= (config.threads + 1) / config.fronts) {
            return null;
        }
        Stop from = null;
        double effort = best == null ? Double.POSITIVE_INFINITY : best.effort();
        for (Stop stop : stops) {
            if (left(stop) <= most && usable(stop)) {
                double value = effort(stop);
                if (value < effort) {
                    effort = value;
                    from = stop;
                }
            }
        }
        Leg leg = from == null ? null : ready(from(from));
        return leg == null ? best : leg;
    }

    private void leave(boolean all) {
        for (Leg leg : new ArrayList<Leg>(staying)) {
            boolean ends = leg.done || leg.landed < Integer.MAX_VALUE || leg.beyond() || !legs.contains(leg);
            long spent = leg.spent() - leg.stayed;
            if (all || ends || spent > STAY_SPENT) {
                staying.remove(leg);
                leg.stays = false;
                stayed.merge(key(leg.from, leg.to), Math.max(spent, leg.done ? STAY_SPENT : 0L), Long::sum);
            }
        }
    }

    private double depth(Leg leg) {
        return FURTHERS && leg.further ? leg.to.left : left(leg.from);
    }

    private Leg hard(double most, boolean furthers, Set<List<Object>> known, ToDoubleFunction<Leg> had) {
        Leg best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Leg leg : legs) {
            boolean asks = !leg.busy && !leg.done && !leg.looks && (FURTHERS && furthers || !leg.further) && !leg.joint && !leg.grabs && !leg.swims && !leg.runs && leg.landed == Integer.MAX_VALUE;
            if (!asks || depth(leg) > most || leg.waits() || leg.hopeless() || known.contains(key(leg.from, leg.to))) {
                continue;
            }
            double value = leg.from.tick + leg.least + leg.to.left + DEPTH * depth(leg) + (SPREADS && leg.further ? 0.0 : rare(leg.least) + around(leg.from, leg.to, leg.least)) + had.applyAsDouble(leg);
            if (value < least) {
                least = value;
                best = leg;
            }
        }
        return best;
    }

    private Leg run(double most) {
        Set<List<Object>> known = new HashSet<List<Object>>();
        for (Map.Entry<List<Object>, Integer> e : runs.entrySet()) {
            if (e.getValue() >= MOST_RUNS) {
                known.add(e.getKey());
            }
        }
        Leg failed = null;
        while (failed == null) {
            Leg leg = hard(most, false, known, l -> config.deeper * runs.getOrDefault(key(l.from, l.to), 0));
            if (leg == null) {
                return null;
            }
            if (leg.work > 0L && jumpable(leg.from, leg.to, leg.least)) {
                failed = leg;
            }
            known.add(key(leg.from, leg.to));
        }
        return run(failed);
    }

    private Leg run(Leg failed) {
        List<Object> way = key(failed.from, failed.to);
        Stop from = RUNS_FROM > 0 ? soonest(failed) : failed.from;
        runs.merge(way, 1, Integer::sum);
        ranFrom.merge(from, 1, Integer::sum);
        ranTo.merge(failed.to, 1, Integer::sum);
        Leg out = new Leg(from, failed.to, failed.least, 1.0);
        out.runs = true;
        out.tries = runs.get(way);
        legs.add(out);
        return out;
    }

    private Stop soonest(Leg failed) {
        List<Object> way = key(failed.from, failed.to);
        Stop out = failed.from;
        for (Stop stop : stops) {
            boolean same = stop.node.stands() && stop.player.onGround && stop.node.bounce == 0.0 && stop.node.part == failed.from.node.part && key(stop, failed.to).equals(way) && begins + stop.tick <= stop.node.latest;
            out = same && ranOf(stop) < ranOf(out) ? stop : out;
        }
        return out;
    }

    private int ranOf(Stop stop) {
        return stop.tick + RERUN_APART * ranFrom.getOrDefault(stop, 0);
    }

    private static boolean jumpable(Stop from, RouteChainMap.Node to, int ticks) {
        return from.player.onGround && from.node.stands() && to.stands() && from.node.bounce == 0.0 && ticks <= RUN_FLIGHT && from.node.height - to.height <= RUN_DROP;
    }

    private Leg early() {
        double least = least();
        Map<RouteChainMap.Node, Integer> missed = new HashMap<RouteChainMap.Node, Integer>();
        int running = 0;
        for (Leg leg : legs) {
            running += leg.runs && leg.busy ? 1 : 0;
            if (!leg.looks && !leg.further && !leg.grabs && !leg.swims && !leg.mends && !leg.runs && leg.landed == Integer.MAX_VALUE && leg.next > 0 && leg.to.stands() && leg.to.left < least) {
                missed.merge(leg.to, 1, Integer::sum);
            }
        }
        if (running >= Math.max(1, config.threads / RUNS_SHARE)) {
            return null;
        }
        for (Stop stop : stops) {
            missed.remove(stop.node);
        }
        Leg best = null;
        double value = Double.POSITIVE_INFINITY;
        for (Map.Entry<RouteChainMap.Node, Integer> e : missed.entrySet()) {
            RouteChainMap.Node to = e.getKey();
            if (e.getValue() < RUNS_FROM) {
                continue;
            }
            boolean often = e.getValue() >= RUNS_FROM * (ranTo.getOrDefault(to, 0) + 1);
            for (Stop stop : stops) {
                RouteChainMap.Hop hop = map.along(stop.node, to);
                if (hop == null || left(stop) > least + config.frontier || begins + stop.tick > stop.node.latest || !jumpable(stop, to, hop.ticks)) {
                    continue;
                }
                int ran = runs.getOrDefault(key(stop, to), 0);
                double cost = ranOf(stop) + hop.ticks + to.left + config.deeper * ran;
                if (ran < MOST_RUNS && (ran == 0 || often) && cost < value) {
                    Leg leg = new Leg(stop, to, hop.ticks, 1.0);
                    value = leg.hopeless() ? value : cost;
                    best = leg.hopeless() ? best : leg;
                }
            }
        }
        return best == null ? null : run(best);
    }

    private Leg stay(double most) {
        leave(false);
        Leg run = RUNS && ++runTurn % 2 == 0 ? run(most) : null;
        if (run != null) {
            return run;
        }
        if (STAYS_END) {
            staying.stream().filter(leg -> !leg.busy && leg.dry()).forEach(leg -> leg.stays = false);
            staying.removeIf(leg -> !leg.stays);
        }
        while (staying.size() < (head > 0 ? 1 : MOST_STAYS)) {
            Set<List<Object>> known = new HashSet<List<Object>>();
            for (Leg leg : staying) {
                known.add(key(leg.from, leg.to));
            }
            Leg best = hard(most, true, known, leg -> config.deeper * Math.sqrt((double) stayed.getOrDefault(key(leg.from, leg.to), 0L) / config.stretch));
            if (best == null) {
                break;
            }
            best.stays = true;
            best.stayed = best.spent();
            staying.add(best);
        }
        Leg next = null;
        int running = 0;
        for (Leg leg : staying) {
            running += leg.busy ? 1 : 0;
            next = !leg.busy && (next == null || leg.spent() - leg.stayed < next.spent() - next.stayed) ? leg : next;
        }
        return running >= Math.max(1, config.threads / 2) ? null : next;
    }

    long aside() {
        return ASIDE && config.crew.shares(config.threads) ? aside.get() : 0L;
    }

    private static final class Rush {
        final Stop from;
        final RouteChainMap.Node to;
        final double ticks;
        double rank;
        int place;

        private Rush(Stop from, RouteChainMap.Node to, double ticks) {
            this.from = from;
            this.to = to;
            this.ticks = ticks;
        }

        private double whole() {
            return from.tick + ticks + to.left;
        }
    }

    private final PriorityQueue<Rush> rushes = new PriorityQueue<Rush>((a, b) -> Double.compare(a.rank, b.rank));
    private final PriorityQueue<Rush> freshest = new PriorityQueue<Rush>((a, b) -> a.place != b.place && !FRESH_AIMS ? Integer.compare(b.place, a.place) : Double.compare(a.rank, b.rank));
    private final Map<Object, Integer> aimed = new HashMap<Object, Integer>();
    private final Map<Object, Integer> places = new HashMap<Object, Integer>();
    private final Map<List<Object>, Integer> freshTo = new HashMap<List<Object>, Integer>();
    private final List<Rush> freshLater = new ArrayList<Rush>();
    private double freshBound;
    private long freshFrom;
    private boolean fewest;
    private final Map<Object, Integer> asked = new HashMap<Object, Integer>();
    private boolean freshTurn;
    private final Map<List<Object>, Integer> rushedTo = new HashMap<List<Object>, Integer>();
    private final AtomicLong rushed = new AtomicLong();
    private Map<Integer, List<RouteChainMap.Node>> plates;
    private boolean rushesOn;

    private double rank(Rush rush) {
        return rush.from.tick + rush.ticks + RUSH_GREED * rush.to.left + RUSH_AGAIN * rushedTo.getOrDefault(key(rush.from, rush.to), 0) + rush.from.crowd + (known(rush) ? RUSH_KNOWN : 0.0);
    }

    private static boolean known(Rush rush) {
        for (Stop stop : rush.to.stops) {
            if (stop.tick <= rush.from.tick + rush.ticks && rush.to.bounce <= 0.0) {
                return true;
            }
        }
        return false;
    }

    private void rushes(Stop stop) {
        if (!config.rushes || !rushesOn || settled() || !stop.node.stands() && (!RUSH_FRESH || stop.node.ladder < 0) || dull(stop) || head != 0) {
            return;
        }
        if (plates == null) {
            plates = new HashMap<Integer, List<RouteChainMap.Node>>();
            for (RouteChainMap.Node node : map.nodes) {
                if (node.stands()) {
                    plates.computeIfAbsent(node.part, k -> new ArrayList<RouteChainMap.Node>()).add(node);
                }
            }
        }
        Map<RouteChainMap.Node, Double> all = new HashMap<RouteChainMap.Node, Double>();
        boolean hangs = !stop.node.stands();
        boolean flies = stop.node.bounce > 0.0 || hangs;
        for (RouteChainMap.Node node : flies ? Collections.singletonList(stop.node) : plates.getOrDefault(stop.node.part, Collections.singletonList(stop.node))) {
            double walks = Far.of(node.x - stop.player.posX, node.z - stop.player.posZ) / RUSH_SPEED;
            for (RouteChainMap.Hop hop : node.hops.values()) {
                RouteChainMap.Node to = hop.to;
                boolean stands = to.stands();
                if (RUSH_WEAK && stop.node.bounce > 0.0 && !RouteChainMap.carries(stop.player.motionY, hop)) {
                    continue;
                }
                if (hop.swims || hop.refused || to.left == Double.POSITIVE_INFINITY || !stands && to.ladder < 0 || stands && to.part == stop.node.part && to.left > 0.0 || stands && !flies && to.height > stop.node.height + EXACT_RISE || !stands && (map.map.ladders[to.ladder].wet() || hangs && to.ladder == stop.node.ladder)) {
                    continue;
                }
                all.merge(to, walks + hop.ticks, Math::min);
            }
        }
        int place = places.computeIfAbsent(spotOf(stop.node), k -> places.size());
        for (Map.Entry<RouteChainMap.Node, Double> one : all.entrySet()) {
            Rush rush = new Rush(stop, one.getKey(), one.getValue());
            rush.rank = rank(rush);
            if (!hangs) {
                rushes.add(rush);
            }
            if (RUSH_FRESH) {
                rush = new Rush(stop, one.getKey(), one.getValue());
                rush.place = place;
                rush.rank = fresh(rush);
                freshest.add(rush);
            }
        }
    }

    private static Object spotOf(RouteChainMap.Node node) {
        return node.bounce > 0.0 ? node : node.stands() ? (Object) node.part : Arrays.<Object>asList("ladder", node.ladder);
    }

    private double fresh(Rush rush) {
        return rush.ticks + RUSH_GREED * rush.to.left + (FRESH_AIMS ? AIMED_AGAIN * aimed.getOrDefault(spotOf(rush.to), 0) : 0.0);
    }

    private Rush freshest() {
        if (freshBound == 0.0) {
            freshFrom = chaining.get();
        }
        double bound = map.start.left < Double.POSITIVE_INFINITY ? FRESH_LONGER * map.start.left + FRESH_ROOM + (chaining.get() - freshFrom) / FRESH_AFTER / config.threads * FRESH_WIDER : Double.POSITIVE_INFINITY;
        if (bound > freshBound + 1.0 || freshBound == 0.0) {
            freshBound = Math.max(freshBound, bound);
            freshest.addAll(freshLater);
            freshLater.clear();
        }
        while (true) {
            while (!freshest.isEmpty()) {
                Rush rush = freshest.poll();
                if (stale(rush)) {
                    continue;
                }
                if (rush.whole() > freshBound) {
                    freshLater.add(rush);
                    continue;
                }
                double rank = fresh(rush);
                if (FRESH_AIMS && rank > rush.rank + 0.5) {
                    rush.rank = rank;
                    freshest.add(rush);
                    continue;
                }
                aimed.merge(spotOf(rush.to), 1, Integer::sum);
                freshTo.merge(Arrays.<Object>asList(spotOf(rush.from.node), rush.to), 1, Integer::sum);
                return rush;
            }
            freshLater.removeIf(this::stale);
            double next = Double.POSITIVE_INFINITY;
            for (Rush rush : freshLater) {
                next = Math.min(next, rush.whole());
            }
            if (next == Double.POSITIVE_INFINITY) {
                return null;
            }
            freshBound = Math.max(next, freshBound + FRESH_WIDER);
            freshest.addAll(freshLater);
            freshLater.clear();
        }
    }

    private Rush leastAsked() {
        rushes.removeIf(rush -> rush.from.tried.contains(rush.to) || barred(rush));
        Rush best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Rush rush : rushes) {
            double score = Math.floor(rush.from.node.bare / ASKED_LEVEL) * ASKED_LEVEL + ASKED_COSTS * asked.getOrDefault(spotOf(rush.from.node), 0);
            if (score < least || score == least && rush.rank < best.rank) {
                best = known(rush) ? best : rush;
                least = best == rush ? score : least;
            }
        }
        rushes.remove(best);
        return best;
    }

    private boolean stale(Rush rush) {
        return places.containsKey(spotOf(rush.to)) || barred(rush) || rush.from.tried.contains(rush.to) || rush.to.left == Double.POSITIVE_INFINITY || freshTo.getOrDefault(Arrays.<Object>asList(spotOf(rush.from.node), rush.to), 0) >= FRESH_TRIES;
    }

    private void eases() {
        eased = true;
        map.eases(RouteChainMap.LEEWAY);
        note("eases");
    }

    private boolean starves() {
        if (atlas != null && atlas.rests() && atlas.slice(foremost(atlas.nearest()), map)) {
            return true;
        }
        starving = config.rushes && !starving;
        return starving;
    }

    private volatile boolean starving;
    private final Map<List<Object>, Integer> ends = new ConcurrentHashMap<List<Object>, Integer>();

    private synchronized boolean wades() {
        for (Leg leg : legs) {
            if (leg.swims && !leg.done && leg.landed == Integer.MAX_VALUE && !leg.hopeless()) {
                return true;
            }
        }
        return false;
    }

    private Leg rush() {
        if (!config.rushes || settled() || !starving && (chaining.get() - moved < (rushesOn ? RUSH_AGAIN_AFTER : RUSH_AFTER) * config.threads || rushed.get() > RUSH_FREE * config.threads + (wades() ? RUSH_WADES : RUSH_SHARE) * chaining.get())) {
            return null;
        }
        if (!rushesOn) {
            rushesOn = true;
            if (!eased) {
                eases();
            }
            stops.forEach(this::rushes);
        }
        freshTurn = !freshTurn;
        fewest = freshTurn != fewest;
        Rush fresh = freshTurn ? freshest() : null;
        if (fresh != null) {
            Leg leg = leg(fresh);
            leg.brief = true;
            return leg;
        }
        Rush asks = RUSH_FEWEST && fewest ? leastAsked() : null;
        if (asks != null) {
            return leg(asks);
        }
        while (!rushes.isEmpty()) {
            Rush rush = rushes.poll();
            double rank = rank(rush);
            if (rank > rush.rank + 0.5 && !rushes.isEmpty() && rank > rushes.peek().rank) {
                rush.rank = rank;
                rushes.add(rush);
                continue;
            }
            if (rush.from.tried.contains(rush.to) || rank >= RUSH_HOPELESS || barred(rush)) {
                continue;
            }
            return leg(rush);
        }
        return null;
    }

    private final Map<List<Object>, Integer> rushGrabs = new ConcurrentHashMap<List<Object>, Integer>();

    private List<Object> rushGrab(Stop from, RouteChainMap.Node to) {
        return Arrays.<Object>asList(spotOf(from.node), column(to));
    }

    private boolean barred(Rush rush) {
        return RUSH_GRABS > 0 && !rush.to.stands() && solid(rush.from) && rush.to.latest == Double.POSITIVE_INFINITY && rushGrabs.getOrDefault(rushGrab(rush.from, rush.to), 0) >= RUSH_GRABS;
    }

    private Leg leg(Rush rush) {
        rushedTo.merge(key(rush.from, rush.to), 1, Integer::sum);
        asked.merge(spotOf(rush.from.node), 1, Integer::sum);
        Leg leg = new Leg(rush.from, rush.to, (int) Math.ceil(rush.ticks), 1.0);
        leg.rush = true;
        starving = false;
        leg.grabs = !rush.to.stands();
        return leg;
    }

    private Leg record() {
        Leg best = null;
        double least = least();
        Leg pioneer = PIONEERS > 0 ? pioneer(least) : null;
        if (pioneer != null) {
            return pioneer;
        }
        for (Leg leg : legs) {
            if (!leg.busy && !leg.done && !leg.waits() && !leg.opened && leg.spent() == 0L && leg.to.left < least && failures(leg.from, leg.to) == 0 && !leg.hopeless() && (best == null || leg.rank() < best.rank())) {
                best = leg;
            }
        }
        return best;
    }

    private Leg pioneer(double least) {
        Stop best = null;
        for (Stop stop : stops) {
            if (stop.tries < PIONEERS && (!PIONEERS_PER_PLACE || pioneered.getOrDefault(waiting(stop, stop.paused), 0) < PIONEERS || soonest(stop)) && !poor(stop) && left(stop) <= least && usable(stop) && (best == null || rank(stop) < rank(best))) {
                best = stop;
            }
        }
        Leg leg = best == null ? null : ready(from(best));
        if (leg != null) {
            leg.eager = true;
            if (leg.to != null) {
                if (soonest(best)) {
                    boolean clearly = best.tick <= pioneeredAt.get(waiting(best, best.paused)) - PIONEERS_SOONER;
                    pioneered.merge(waiting(best, best.paused), clearly ? 0 : PIONEERS - 1, Math::min);
                }
                pioneeredAt.merge(waiting(best, best.paused), best.tick, Math::min);
                pioneered.merge(waiting(best, best.paused), 1, Integer::sum);
            }
        }
        return leg;
    }

    private boolean soonest(Stop stop) {
        return PIONEERS_SOONER > 0 && stop.tick < pioneeredAt.getOrDefault(waiting(stop, stop.paused), Integer.MIN_VALUE);
    }

    private Leg newest() {
        Stop best = null;
        for (Stop stop : stops) {
            if (stop.tries == 0 && usable(stop) && !widens(stop) && rank(stop) < (best == null ? Double.POSITIVE_INFINITY : rank(best))) {
                best = stop;
            }
        }
        return best == null ? null : ready(from(best));
    }

    private boolean held() {
        for (Leg leg : legs) {
            if (!leg.busy && !leg.done && leg.waits() && !leg.hopeless()) {
                return true;
            }
        }
        return false;
    }

    private Leg landedSwim() {
        for (Leg leg : legs) {
            if (leg.swims && leg.paid > 0L && !leg.busy && !leg.done && !leg.waits() && leg.work - leg.paid < RouteChainSwim.SHORTENS && !leg.hopeless()) {
                return leg;
            }
        }
        return null;
    }

    private boolean firstSwims(Stop from) {
        for (Leg leg : legs) {
            if (leg.from == from && leg.swims && !leg.second && !leg.done && !leg.hopeless() && leg.landed == Integer.MAX_VALUE) {
                return true;
            }
        }
        return false;
    }

    private Leg longSwim() {
        Leg best = null;
        for (Leg leg : legs) {
            boolean open = leg.swims && !(leg.second && firstSwims(leg.from)) && (leg.joint || leg.from.before == null && !config.guessed) && !leg.busy && !leg.done && !leg.waits() && !leg.hopeless() && !past(leg.to) && leg.work < SWIM_MOST;
            if (open && leg.landed == Integer.MAX_VALUE && (best == null || leg.rank() < best.rank())) {
                best = leg;
            }
        }
        return best;
    }

    private RouteAtlasFeed atlas;

    private static final boolean LINKED = !"false".equals(System.getProperty("pkc.chain.linked"));
    private static final int FRONT_FIRST = Integer.getInteger("pkc.chain.frontFirst", 2);
    private static final long FRONT_FREE = Long.getLong("pkc.chain.frontFreeMs", 4000L) * 1_000_000L;
    private static final double FRONT_SHARE = Double.parseDouble(System.getProperty("pkc.chain.frontShare", "0.2"));
    private final AtomicLong fronting = new AtomicLong();
    private int frontTurn;
    private int fedTurn;
    private double fedFront = Double.POSITIVE_INFINITY;
    private long fedAt;

    private Leg fed() {
        double front = Double.POSITIVE_INFINITY;
        for (Stop stop : stops) {
            front = stop.before != null && usable(stop) ? Math.min(front, stop.node.bare) : front;
        }
        if (front < fedFront) {
            fedFront = front;
            fedAt = chaining.get();
        }
        Leg best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Leg leg : legs) {
            if (leg.to != null && leg.from.node.bare <= front + RouteAtlasFeed.FRONT_WIDE && !leg.busy && !leg.done && !leg.waits() && !leg.hopeless()) {
                double rank = leg.from.tick + leg.least + leg.to.bare + RouteAtlasFeed.FRONT_PRICE * leg.nanos / 1.0e9 - (leg.grabs && atlas.wants(map.map.ladders[leg.to.ladder]) ? RouteAtlasFeed.WANTED : 0.0);
                if (rank < least) {
                    least = rank;
                    best = leg;
                }
            }
        }
        Stop from = null;
        for (Stop stop : stops) {
            if (stop.before != null && usable(stop) && stop.node.bare <= front + RouteAtlasFeed.FRONT_WIDE) {
                double rank = stop.tick + stop.node.bare + RouteAtlasFeed.FRONT_TRIED * stop.tries;
                if (rank < least) {
                    least = rank;
                    from = stop;
                }
            }
        }
        return from == null ? best : ready(from(from));
    }

    private synchronized Stop foremost(double nearest) {
        Stop best = null;
        for (Stop stop : stops) {
            if (stop.before != null && stop.node.stands() && stop.player.onGround && stop.player.motionY <= 0.0 && stop.node.bare < nearest && (best == null || stop.node.bare < best.node.bare || stop.node.bare == best.node.bare && stop.tick < best.tick)) {
                best = stop;
            }
        }
        return best;
    }

    private void climbed(FastPlayer p, int[] keys, float[] yaws) {
        boolean ends = WaveRoute.reach(goal).reached(p);
        synchronized (this) {
            if (ends) {
                shorten(keys, yaws);
                finds(result.keys, result.yaws);
            } else if (p.onGround) {
                ashore(p, keys, yaws);
            } else {
                hung(p, keys, yaws);
            }
        }
        tellFinds();
    }

    private RouteChainMap.Node rung(FastPlayer p) {
        RouteChainMap.Node node = null;
        for (RouteChainMap.Node rung : map.nodes) {
            PlanLadder ladder = rung.stands() || rung.ladder < 0 || rung.left == Double.POSITIVE_INFINITY ? null : map.map.ladders[rung.ladder];
            if (ladder != null && ladder.x == (int) Math.floor(p.posX) && ladder.z == (int) Math.floor(p.posZ) && Math.abs(rung.height - p.posY) < (node == null ? RUNG_NEAR : Math.abs(node.height - p.posY))) {
                node = rung;
            }
        }
        return node;
    }

    synchronized Stop linked(FastPlayer p, int[] keys, float[] yaws, RouteChainMap.Node node) {
        Stop last = stops.get(0);
        FastPlayer[] states = LINKED && !config.plain ? states(last, keys, yaws) : new FastPlayer[0];
        for (int t = 1; t < states.length - 1; t++) {
            FastPlayer now = states[t];
            FastPlayer had = states[t - 1];
            boolean lands = now.onGround && !had.onGround;
            boolean hangs = !now.onGround && !had.onGround && ((int) Math.floor(now.posX) != (int) Math.floor(had.posX) || (int) Math.floor(now.posZ) != (int) Math.floor(had.posZ));
            RouteChainMap.Node over = lands ? map.on(map.map.surfaceUnder(now), now.posX, now.posZ) : hangs ? rung(now) : null;
            if (over != null && over != last.node && over != node) {
                last = known(last, over, now, Arrays.copyOfRange(keys, last.tick, t), Arrays.copyOfRange(yaws, last.tick, t));
            }
        }
        return new Stop(last, p, Arrays.copyOfRange(keys, last.tick, keys.length), Arrays.copyOfRange(yaws, last.tick, keys.length), node);
    }

    private Stop known(Stop last, RouteChainMap.Node over, FastPlayer now, int[] keys, float[] yaws) {
        for (Stop stop : over.stops) {
            if (stop.tick == last.tick + keys.length && exactly(now, stop.player)) {
                return stop;
            }
        }
        return new Stop(last, now, keys, yaws, over);
    }

    private void hung(FastPlayer p, int[] keys, float[] yaws) {
        RouteChainMap.Node node = rung(p);
        if (stops.isEmpty() || node == null || keys.length + node.bare >= under()) {
            return;
        }
        for (Stop other : node.stops) {
            if (other.tick <= keys.length && Far.of(other.player.posX - p.posX, other.player.posZ - p.posZ) < GRIP && Math.abs(other.player.posY - p.posY) < GRIP) {
                return;
            }
        }
        Stop stop = linked(p, keys, yaws, node);
        stop.rest = Double.POSITIVE_INFINITY;
        stop.early = true;
        node.stops.add(stop);
        stops.add(stop);
        note(String.format(Locale.ROOT, "climb hangs on %s at %d", map.name(node), keys.length));
        notifyAll();
    }

    synchronized void ashore(FastPlayer p, int[] keys, float[] yaws) {
        RouteChainMap.Node node = map.on(map.map.surfaceUnder(p), p.posX, p.posZ);
        if (stops.isEmpty() || node == null || keys.length + node.bare >= under()) {
            return;
        }
        for (Stop other : node.stops) {
            if (other.tick <= keys.length && Far.of(other.player.posX - p.posX, other.player.posZ - p.posZ) < config.alike
                    && Far.of(other.player.motionX - p.motionX, other.player.motionZ - p.motionZ) < config.alike * SPEED) {
                return;
            }
        }
        Stop stop = linked(p, keys, yaws, node);
        stop.rest = Double.POSITIVE_INFINITY;
        stop.swam = true;
        stop.early = true;
        node.stops.add(stop);
        stops.add(stop);
        seams.reached(p, keys, yaws, node.left);
        note(String.format(Locale.ROOT, "swum ashore on %s at %d", map.name(node), keys.length));
        notifyAll();
    }

    private Leg ashore() {
        Stop best = null;
        double least = result.found() ? 0.0 : least();
        for (Stop stop : stops) {
            boolean due = stop.early ? stop.tries < EARLY_TRIES : stop.swam && !result.found() && stop.tries == 0 && left(stop) <= least;
            if (due && usable(stop) && (best == null || rank(stop) < rank(best))) {
                best = stop;
            }
        }
        return best == null ? null : from(best);
    }

    private Leg mends() {
        if (mend != null && !settled() && mend.moves()) {
            note(mend.state());
            stops.forEach(this::reaches);
        }
        if (mend != null && !settled()) {
            RouteChainMap.Node late = mend.misses();
            mendsBefore(MEND_BACK ? late : null);
        }
        if (mend == null || settled() || ++mendTurn % 4 == 0 || !mend.asks()) {
            return null;
        }
        Leg leg = new Leg(root, root.node, 0, 1.0);
        leg.mends = true;
        mend.begins();
        return leg;
    }

    private void mendsBefore(RouteChainMap.Node late) {
        Stop first = late == null ? null : earliest(late);
        int most = first == null ? 0 : first.tick - MEND_STEP;
        while (first != null && first.tick > most) {
            RouteChainMap.Node from = standsBefore(first.node);
            Stop before = from == null ? null : earliest(from);
            first = before != null && before.tick < first.tick ? before : null;
        }
        if (first != null && first.tick > 0 && mend.late(first.node, first.tick - mend.missedBy(), keys(first), yaws(first))) {
            note(String.format(Locale.ROOT, "steps back from %s to %s, %s", map.name(late), map.name(first.node), mend.state()));
            stops.forEach(this::reaches);
        }
    }

    private static Stop earliest(RouteChainMap.Node node) {
        Stop out = null;
        for (Stop stop : node.stops) {
            out = out == null || stop.tick < out.tick ? stop : out;
        }
        return out;
    }

    private RouteChainMap.Node standsBefore(RouteChainMap.Node node) {
        Stop best = null;
        RouteChainMap.Node out = null;
        for (Stop stop : node.stops) {
            Stop from = stop.before;
            while (from != null && from != root && (!from.node.stands() || from.node == node)) {
                from = from.before;
            }
            if (from != null && from != root && (best == null || stop.tick < best.tick)) {
                best = stop;
                out = from.node;
            }
        }
        return out;
    }

    private void mended(RouteChainMap.Node node, FastPlayer player, int[] keys, float[] yaws) {
        note("MENDED " + map.name(node) + " " + keys.length);
        Leg leg = new Leg(root, node, keys.length, 1.0);
        leg.mended = true;
        harvested(leg, player, keys, yaws);
        again(node, keys.length);
    }

    private synchronized void again(RouteChainMap.Node node, int ticks) {
        Stop from = null;
        for (Stop stop : node.stops) {
            from = stop.before == root && stop.tick == ticks ? stop : from;
        }
        if (from == null) {
            return;
        }
        Map<RouteChainMap.Node, Integer> onto = new HashMap<RouteChainMap.Node, Integer>();
        for (Stop stop : stops) {
            if (stop.before != null && stop.before != from && stop.before.node == node && stop.node.stands() && stop.node.latest < Double.POSITIVE_INFINITY) {
                onto.merge(stop.node, stop.keys.length, Math::min);
            }
        }
        for (Map.Entry<RouteChainMap.Node, Integer> to : onto.entrySet()) {
            if (from.tried.add(to.getKey())) {
                legs.add(new Leg(from, to.getKey(), to.getValue(), 1.0));
            }
        }
        notifyAll();
    }

    private Leg chase() {
        if (CHASE_TURN <= 0 || settled() || !behindTime.on() || ++chaseTurn % CHASE_TURN == 0) {
            return null;
        }
        Leg best = null;
        double most = CHASE_LEAST;
        for (Leg leg : legs) {
            if (leg.busy || leg.done || leg.looks || leg.mends || leg.runs || leg.swims || leg.dry() || leg.grabs && leg.landed < Integer.MAX_VALUE) {
                continue;
            }
            double saves = behindTime.saves(leg.from, leg.to, leg.least, leg.landed);
            double value = saves - CHASE_TICKS * (leg.nanos + (leg.further ? chased.getOrDefault(key(leg.from, leg.to), 0L) : 0L)) / 1.0e9;
            if (saves >= 1.0 && value > most) {
                most = value;
                best = leg;
            }
        }
        return best;
    }

    private void follow(Stop stop) {
        RouteChainLate.Step step = settled() || CHASE_TURN <= 0 ? null : behindTime.sooner(stop);
        if (step != null && mend != null && mend.freshens()) {
            stops.forEach(this::reaches);
        }
        if (step == null || step.then.swam && !stop.swam) {
            return;
        }
        RouteChainMap.Node to = step.then.node;
        Leg leg = new Leg(stop, to, Math.min(step.lasts, step.then.keys.length), 1.0);
        if (!to.stands()) {
            if (!stop.grabbed.add(cell(to))) {
                return;
            }
            leg.grabs = true;
            leg.climbed = true;
            leg.grabNanos = GRAB_RUN_NANOS;
            leg.floor = step.then.before.node.stands() ? step.then.before.node.height : Double.NaN;
        } else if (!stop.tried.add(to)) {
            return;
        }
        leg.follows = true;
        legs.add(leg);
        note(String.format(Locale.ROOT, "follows %s at %d to %s", map.name(stop.node), stop.tick, map.name(to)));
    }

    private Leg warm() {
        double near = least() + WARM_NEAR;
        Leg best = null;
        double value = Double.POSITIVE_INFINITY;
        for (Stop stop : stops) {
            if (!stop.player.onGround || !stop.node.stands() || stop.node.bounce != 0.0 || begins + stop.tick > stop.node.latest || warmed.getOrDefault(stop.node, 0) >= MOST_WARM || stop.node.left > near) {
                continue;
            }
            for (RouteChainMap.Hop hop : stop.node.hops.values()) {
                RouteChainMap.Node to = hop.to;
                double cost = stop.tick + hop.ticks + to.left;
                if (cost < value && to.stands() && to.stops.isEmpty() && !stop.warmed.contains(to) && !config.crew.flown(Arrays.<Object>asList(map.root(stop.node), map.corner(to))).isEmpty()) {
                    best = new Leg(stop, to, hop.ticks, 1.0);
                    value = cost;
                }
            }
        }
        if (best == null) {
            return null;
        }
        best.from.warmed.add(best.to);
        warmed.merge(best.from.node, 1, Integer::sum);
        best.runs = true;
        best.warm = true;
        best.tries = best.from.warmed.size();
        legs.add(best);
        return best;
    }

    private synchronized List<Stop> climbed(Stop from, RouteChainMap.Node to) {
        List<Stop> known = new ArrayList<Stop>();
        for (Stop stop : to.stops) {
            if (stop.before != null && stop.before != from && stop.before.node.ladder == from.node.ladder && !stop.before.node.stands() && stop.keys.length > 1) {
                known.add(stop);
            }
        }
        known.sort((a, b) -> Integer.compare(a.keys.length, b.keys.length));
        return new ArrayList<Stop>(known.subList(0, Math.min(MOST_ECHOES, known.size())));
    }

    private synchronized boolean afresh(Stop from) {
        boolean first = !from.afresh;
        from.afresh = true;
        return first;
    }

    private void ran(Leg leg) {
        List<Object> way = key(leg.from, leg.to);
        Leg before = ran.get(way);
        boolean counts = leg.quickest() < Integer.MAX_VALUE && leg.to.latest < Double.POSITIVE_INFINITY;
        if (counts) {
            quickest.merge(way, leg.quickest(), Math::min);
        }
        if (counts && (before == null || leg.from.tick + leg.quickest() < before.from.tick + before.quickest())) {
            ran.put(way, leg);
            idleRuns.remove(way);
        } else if (before != null && !leg.warm) {
            idleRuns.merge(way, 1, Integer::sum);
        }
    }

    private Leg rerun() {
        for (Map.Entry<List<Object>, Leg> ran : this.ran.entrySet()) {
            List<Object> way = ran.getKey();
            Leg old = ran.getValue();
            long busy = legs.stream().filter(leg -> leg.runs && (FOREMOST_FIRST ? leg.tries > MOST_RUNS : key(leg.from, leg.to).equals(way))).count();
            if (busy >= Math.max(1, config.threads / RERUN_SHARE) || rerun.getOrDefault(way, 0) >= MOST_RERUNS || idleRuns.getOrDefault(way, 0) >= RERUNS_IDLE) {
                continue;
            }
            int ends = Math.min(old.from.tick + old.quickest() + (old.landed == Integer.MAX_VALUE ? RouteTailMend.TURN / 2 : 0), RERUN_SOONEST ? soonest(old.to) : Integer.MAX_VALUE) - quickest.get(way) + (behindTime.on() ? RERUN_SCATTER : 0);
            Stop from = null;
            for (Stop stop : stops) {
                boolean same = stop.node.stands() && stop.player.onGround && stop.node.part == old.from.node.part && key(stop, old.to).equals(way);
                boolean asks = same && stop.tick < ends && reran.getOrDefault(stop, 0) < RERUN_TRIES;
                from = asks && (from == null || turnOf(stop) < turnOf(from)) ? stop : from;
            }
            if (from != null) {
                Leg out = new Leg(from, old.to, old.least, 1.0);
                out.runs = true;
                out.tries = MOST_RUNS + rerun.merge(way, 1, Integer::sum);
                reran.merge(from, 1, Integer::sum);
                legs.add(out);
                return out;
            }
        }
        return null;
    }

    private int turnOf(Stop stop) {
        return stop.tick + RERUN_APART * reran.getOrDefault(stop, 0);
    }

    private void kept(Leg leg) {
        PlanSearch now = leg.now;
        if (now == null || leg.grabs || leg.swims) {
            return;
        }
        leg.keptAt = WorkClock.nanos();
        leg.landedAt = leg.kepts++ == 0 ? leg.keptAt : leg.landedAt;
        if (ENOUGH > 0.0 && leg.kepts == 1 && !settled()) {
            now.rest((long) (ENOUGH * Math.max(ENOUGH_SHARE * config.sliceWork, now.work() - leg.turnBegan)));
        }
    }

    private void learned(Leg leg, Stop stop) {
        if (!leg.mended && !leg.swims && !stop.poor && leg.from != null && leg.from.node.bounce == 0.0) {
            lessons.learn(leg.from.node, stop.node, stop.tick - leg.from.tick);
            taught.remove(key(leg.from, stop.node));
        }
    }

    private Leg lesson() {
        if (!LESSONS || settled() || map == null) {
            return null;
        }
        Stop best = null;
        RouteChainMap.Node onto = null;
        int ticks = 0;
        double least = Double.POSITIVE_INFINITY;
        for (Stop stop : stops) {
            if (stop.beaten || poor(stop) || stop.node.bounce > 0.0) {
                continue;
            }
            for (Map.Entry<Integer, Integer> known : lessons.of(stop.node).entrySet()) {
                boolean climbs = ECHOES && LESSON_CLIMBS && !stop.node.stands() && map.nodes.get(known.getKey()).stands();
                if (known.getValue() > (climbs ? LONGEST_CLIMB : LESSON_LONGEST)) {
                    continue;
                }
                RouteChainMap.Node to = map.nodes.get(known.getKey());
                int at = stop.tick + known.getValue();
                double value = at + to.left;
                if (value < least && to.left < stop.node.left && at <= to.latest - begins && at < soonest(to) - (behindTime.on() || climbs ? 0 : LESSON_GAIN)
                        && taught.getOrDefault(key(stop, to), 0) < LESSON_TRIES && !asked(stop, to)) {
                    least = value;
                    best = stop;
                    onto = to;
                    ticks = known.getValue();
                }
            }
        }
        if (best == null) {
            return null;
        }
        taught.merge(key(best, onto), 1, Integer::sum);
        for (Leg leg : legs) {
            if (leg.from == best && leg.to == onto && !leg.busy) {
                return leg;
            }
        }
        RouteChainMap.Hop hop = best.node.hops.get(onto);
        Leg leg = new Leg(best, onto, hop == null || hop.swims ? ticks : Math.min(hop.ticks, ticks), 1.0);
        if (onto.stands()) {
            best.tried.add(onto);
        } else {
            best.grabbed.add(cell(onto));
            leg.grabs = true;
            leg.climbed = true;
            leg.grabNanos = GRAB_RUN_NANOS;
            leg.floor = best.node.stands() ? best.node.height : Double.NaN;
        }
        legs.add(leg);
        note(String.format(Locale.ROOT, "learned %s at %d to %s in %d", map.name(best.node), best.tick, map.name(onto), ticks));
        return leg;
    }

    private static int soonest(RouteChainMap.Node node) {
        int out = Integer.MAX_VALUE;
        for (Stop stop : node.stops) {
            out = Math.min(out, stop.tick);
        }
        return out;
    }

    private boolean asked(Stop stop, RouteChainMap.Node to) {
        boolean known = to.stands() ? stop.tried.contains(to) : stop.grabbed.contains(cell(to));
        for (Leg leg : legs) {
            if (known && leg.from == stop && leg.to == to) {
                return leg.busy || leg.done || leg.nanos > 0L;
            }
        }
        return known;
    }

    private Leg follower() {
        Leg best = null;
        if (!FOLLOWS_FIRST || settled() || !behindTime.on()) {
            return null;
        }
        for (Leg leg : legs) {
            if (leg.follows && !leg.busy && !leg.done && leg.landed == Integer.MAX_VALUE && leg.nanos <= FOLLOW_NANOS && (best == null || leg.to.left < best.to.left || leg.to == best.to && leg.from.tick < best.from.tick)) {
                best = leg;
            }
        }
        return best;
    }

    private Leg next() {
        Leg follower = follower();
        if (follower != null) {
            return follower;
        }
        Leg lesson = lesson();
        if (lesson != null) {
            return lesson;
        }
        boolean tired = chaining.get() - fedAt > RouteAtlasFeed.FRONT_TIRED * config.threads * 1.0e9;
        Leg ahead = FRONT_FIRST <= 0 || !rushesOn || fronting.get() > FRONT_FREE * config.threads + FRONT_SHARE * chaining.get() || atlas == null || settled() || ++frontTurn % (tired ? 2 * FRONT_FIRST : FRONT_FIRST) != 0 ? null : fed();
        if (ahead != null) {
            ahead.fronts = true;
            return ahead;
        }
        Leg rush = rush();
        if (rush != null) {
            return rush;
        }
        Leg fed = atlas == null || settled() || ++fedTurn % RouteAtlasFeed.FRONT_TURN == 0 != tired ? null : fed();
        if (fed != null) {
            return fed;
        }
        Leg cheap = !RouteChainPrior.CHEAPEST || settled() || !given.isEmpty() || ++cheapTurn % RouteChainPrior.REST == 0 ? null : cheapest();
        if (cheap != null) {
            return cheap;
        }
        Leg foremost = settled() || !FOREMOST_FIRST || PIONEERS <= 0 ? null : pioneer(least());
        if (foremost != null) {
            return foremost;
        }
        Leg mending = mends();
        if (mending != null) {
            return mending;
        }
        Leg holding = GRAB_HOLDS && !settled() ? holder() : null;
        if (holding != null) {
            return holding;
        }
        Leg again = regrab();
        if (again != null) {
            return again;
        }
        if (!eased && LEEWAY_AFTER > 0.0 && !settled() && chaining.get() - moved >= LEEWAY_AFTER * config.threads * 1.0e9) {
            eases();
        }
        Leg ashore = ashore();
        if (ashore != null) {
            return ashore;
        }
        Leg chased = chase();
        if (chased != null) {
            return chased;
        }
        Leg warm = settled() || !WARMS || !config.crew.flies() ? null : warm();
        if (warm != null) {
            return warm;
        }
        Leg rerun = settled() || RERUN_GAIN <= 0 ? null : rerun();
        if (rerun != null) {
            return rerun;
        }
        Leg landed = landedSwim();
        if (landed != null) {
            return landed;
        }
        Leg swim = settled() || ++swam % SWIM_TURN != 0 ? null : longSwim();
        if (swim != null) {
            return swim;
        }
        Leg newest = settled() || ++turn % config.newest != 0 ? null : newest();
        if (newest != null) {
            return newest;
        }
        Leg joined = JOINT_SOON && !settled() ? joined() : null;
        if (joined != null) {
            return joined;
        }
        Leg glance = glance();
        if (glance != null) {
            return glance;
        }
        Leg vanguard = vanguard();
        if (vanguard != null) {
            vanguard.leads = true;
            vanguard.ledAt = ++ledTurns;
            return vanguard;
        }
        Leg untried = untried();
        if (untried != null) {
            return untried;
        }
        boolean few = config.threads < RUNS_FIRST_FROM;
        Leg early = few || settled() || RUNS_FROM <= 0 ? null : early();
        if (early != null) {
            return early;
        }
        Leg record = settled() ? null : record();
        if (record != null) {
            return record;
        }
        Leg later = !few || settled() || RUNS_FROM <= 0 || !stuck() ? null : early();
        if (later != null) {
            return later;
        }
        Leg first = settled() ? null : front();
        if (first != null) {
            first.front = true;
            return first;
        }
        Leg open = null;
        for (Leg leg : legs) {
            if (!leg.busy && !leg.done && !leg.waits() && !leg.hopeless() && (open == null || leg.rank() < open.rank())) {
                open = leg;
            }
        }
        while (true) {
            Stop best = best();
            if (best == null || open != null && open.rank() <= rank(best)) {
                return open;
            }
            Leg leg = ready(from(best));
            if (leg != null) {
                return leg;
            }
        }
    }

    private int cheapTurn;
    private final Map<List<Object>, Double> dries = new HashMap<List<Object>, Double>();

    private void charges(Leg leg) {
        if (!RouteChainPrior.CHEAPEST || leg.to == null || settled()) {
            return;
        }
        double seconds = (leg.nanos - leg.charged) / 1.0e9;
        leg.charged = leg.nanos;
        if (leg.landed < Integer.MAX_VALUE) {
            dries.remove(key(leg.from, leg.to));
        } else {
            dries.merge(key(leg.from, leg.to), seconds, Double::sum);
        }
        map.dries(leg.from.node, leg.to, leg.landed < Integer.MAX_VALUE ? -1.0 : seconds);
    }

    private double costs(Stop from, RouteChainMap.Node to, int ticks, boolean swims) {
        return RouteChainPrior.seconds(from.node, to, ticks, swims) + RouteChainPrior.dry(dries.getOrDefault(key(from, to), 0.0), Math.min(3, failed.getOrDefault(key(from, to), 0))) + RouteChainPrior.TICK * (from.tick + ticks) + (to.bare == 0.0 ? 0.0 : to.work);
    }

    private Leg cheapest() {
        map.works();
        while (true) {
            Leg leg = null;
            double least = Double.POSITIVE_INFINITY;
            for (Leg at : legs) {
                if (at.busy || at.done || at.looks || at.landed < Integer.MAX_VALUE || at.to == null || !usable(at.from) || at.waits() || at.hopeless()) {
                    continue;
                }
                double value = costs(at.from, at.to, at.least, at.swims);
                if (value < least) {
                    least = value;
                    leg = at;
                }
            }
            Stop from = null;
            RouteChainMap.Reached to = null;
            for (Stop stop : stops) {
                if (!usable(stop)) {
                    continue;
                }
                if (stop.ahead == null) {
                    double value = RouteChainPrior.LOOK + RouteChainPrior.TICK * stop.tick + stop.node.work;
                    if (value < least) {
                        least = value;
                        from = stop;
                        to = null;
                    }
                    continue;
                }
                for (RouteChainMap.Reached at : stop.ahead) {
                    double value = tried(stop, at) ? Double.POSITIVE_INFINITY : costs(stop, at.node, at.tick, at.swims);
                    if (value < least && value(stop, at) < Double.POSITIVE_INFINITY) {
                        least = value;
                        from = stop;
                        to = at;
                    }
                }
            }
            if (from == null) {
                return leg;
            }
            if (to == null) {
                return from(from);
            }
            if (GRABS && !from.climbed) {
                from.climbed = true;
                climb(from);
                continue;
            }
            Leg fresh = leg(from, to);
            from.tries++;
            legs.add(fresh);
            if (ready(fresh) != null) {
                return fresh;
            }
        }
    }

    private Leg glance() {
        if (!GLANCES || settled() || !stuck() || ++glanceTurn % GLANCE_TURN != 0) {
            return null;
        }
        double front = least();
        Stop from = null;
        RouteChainMap.Reached best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Stop stop : stops) {
            for (RouteChainMap.Reached at : stop.ahead == null || !usable(stop) ? Collections.<RouteChainMap.Reached>emptyList() : stop.ahead) {
                double cost = at.tick + GLANCE_LEFT * Math.max(0.0, at.node.left - front) + GLANCE_AGAIN * glanced.getOrDefault(at.node, 0);
                boolean asks = cost < least && !at.swims && at.tick <= GLANCE_TICKS && at.node.stands() && at.node.stops.isEmpty() && glanced.getOrDefault(at.node, 0) < MOST_GLANCES;
                if (asks && !tried(stop, at) && value(stop, at) < Double.POSITIVE_INFINITY) {
                    least = cost;
                    from = stop;
                    best = at;
                }
            }
        }
        if (best == null) {
            return null;
        }
        glanced.merge(best.node, 1, Integer::sum);
        Leg leg = leg(from, best);
        from.tries++;
        legs.add(leg);
        return ready(leg);
    }

    private static final long SWIM_RESTS_NANOS = Long.getLong("pkc.chain.swimRestsMs", 0L) * 1_000_000L;
    private final Map<Integer, Long> swumAt = new ConcurrentHashMap<Integer, Long>();

    private boolean arrivedLately(RouteChainMap.Node to) {
        Long at = SWIM_RESTS_NANOS > 0L ? swumAt.get(to.surface) : null;
        return at != null && System.nanoTime() - at < SWIM_RESTS_NANOS;
    }

    private static Leg ready(Leg leg) {
        return leg == null || leg.waits() ? null : leg;
    }

    private double effort(Stop from, RouteChainMap.Node to, int least, long work) {
        return from.tick + least + to.left + DEPTH * left(from) + config.deeper * Math.sqrt(Math.max(work, config.shared * worked.getOrDefault(key(from, to), 0L)) / config.stretch);
    }

    private double effort(Stop stop) {
        if (stop.ahead == null) {
            return stop.tick + stop.node.left + DEPTH * left(stop);
        }
        double least = Double.POSITIVE_INFINITY;
        for (RouteChainMap.Reached at : stop.ahead) {
            if (!tried(stop, at) && value(stop, at) < Double.POSITIVE_INFINITY) {
                least = Math.min(least, effort(stop, at.node, at.tick, 0L) + (at.swims ? behind(stop, at.node) : rare(at.tick) + around(stop, at.node, at.tick)));
            }
        }
        return least;
    }

    private boolean usable(Stop stop) {
        return !stop.beaten && (!stop.looking || stop.ahead != null) && stop.tries < MOST_TRIES && !late(stop) && stop.tick + stop.node.bare < under() && begins + stop.tick <= stop.node.latest;
    }

    private Stop best() {
        Stop best = null;
        for (Stop stop : stops) {
            if (usable(stop) && rank(stop) < (best == null ? Double.POSITIVE_INFINITY : rank(best))) {
                best = stop;
            }
        }
        return best;
    }

    private Leg from(Stop stop) {
        if (stop.ahead == null) {
            stop.looking = true;
            return new Leg(stop, null, 0, 0);
        }
        if (ahead(stop) == Double.POSITIVE_INFINITY && stop.looks < MOST_LOOKS) {
            stop.ahead = null;
            return new Leg(stop, null, 0, 0);
        }
        if (GRABS && !stop.climbed) {
            stop.climbed = true;
            climb(stop);
        }
        Leg leg = leg(stop);
        stop.tries++;
        if (leg != null) {
            legs.add(leg);
        }
        return leg;
    }

    private Leg leg(Stop from) {
        RouteChainMap.Reached best = null;
        double least = Double.POSITIVE_INFINITY;
        for (RouteChainMap.Reached at : from.ahead) {
            double value = tried(from, at) ? Double.POSITIVE_INFINITY : value(from, at) + config.beside * beside(from, at);
            if (value < least) {
                least = value;
                best = at;
            }
        }
        return best == null ? null : leg(from, best);
    }

    private Leg leg(Stop from, RouteChainMap.Reached best) {
        (best.beside ? from.bathed : from.tried).add(best.node);
        Leg leg = new Leg(from, best.node, best.tick, best.hops);
        leg.swims = best.swims;
        leg.bathes = best.beside;
        leg.second = best.swims && later(from, best.node);
        leg.lone = best.swims && from.before == null && config.guessed;
        if (JOINT && best.swims && from.before != null) {
            leg.joined = true;
            leg.lone = true;
            joint(leg);
        }
        return leg;
    }

    private double value(Stop from, RouteChainMap.Reached at) {
        boolean last = at.node.bare == 0.0;
        if (at.node == from.node || !last && (!at.node.stands() || at.node.part == from.node.part && !map.exit(at.node))) {
            return Double.POSITIVE_INFINITY;
        }
        if (!last && !at.swims && at.node.stands() && at.node.height > top(from) + STEP_UP) {
            return Double.POSITIVE_INFINITY;
        }
        if (!at.swims && stairless(from.node, at.node)) {
            return Double.POSITIVE_INFINITY;
        }
        if (!last && !at.swims && blocked.getOrDefault(closed(from, at.node), 0) >= MOST_CLOSED) {
            return Double.POSITIVE_INFINITY;
        }
        if (!last && (passed(from, at) || !at.swims && map.slow(from.node, at.node))) {
            return Double.POSITIVE_INFINITY;
        }
        int failures = failures(from, at.node);
        double beside = failures == 0 ? RouteChainSwim.SECOND : 0.0;
        return config.greed * (at.tick + at.node.left) + (at.beside ? beside : BLAME * failures) + hard(at.tick, at.hops) + (!at.swims && map.bounces(from.node, at.node) ? BOUNCED : 0.0) + (at.swims ? behind(from, at.node) : rare(at.tick) + around(from, at.node, at.tick));
    }

    private boolean tooHigh(RouteChainMap.Node from, RouteChainMap.Node to) {
        return HEIGHTS && !config.plain && from.stands() && to.stands() && from.bounce == 0.0 && to.height - from.height > highest();
    }

    private double highest() {
        double up = HEIGHT_SPARE;
        for (double motion = map.map.effects.jump; motion > 0.0; motion = (motion - 0.08) * 0.98) {
            up += motion;
        }
        return up;
    }

    private boolean stairless(RouteChainMap.Node from, RouteChainMap.Node to) {
        if (!tooHigh(from, to)) {
            return false;
        }
        List<Object> pair = Arrays.<Object>asList(from, to);
        if (stairs.contains(pair)) {
            return false;
        }
        boolean stair = to.back.stream().anyMatch(hop -> hop.from != from && hop.from.bounce == 0.0 && from.hops.containsKey(hop.from));
        if (stair) {
            stairs.add(pair);
        }
        return !stair;
    }

    private DoubleSupplier seeks(RouteChainMap.Node to) {
        DoubleSupplier left = () -> settled() ? Double.POSITIVE_INFINITY : to.bare + unreached(to);
        double now = left.getAsDouble();
        return config.plain ? () -> now : left;
    }

    private static long jointNanos(boolean plain) {
        return plain ? PLAIN_JOINT_NANOS : JOINT_NANOS;
    }

    private double unreached(RouteChainMap.Node to) {
        return config.drySwims ? DRY_SWIM * Math.min(MOST_DRY, parched.getOrDefault(to.surface, 0)) : 0.0;
    }

    private double behind(Stop from, RouteChainMap.Node to) {
        RouteChainMap.Node swum = from.node.swum;
        double dry = config.drySwims && !settled() ? DRY_SWIM * Math.min(MOST_DRY, dried.getOrDefault(key(from, to), 0)) + ELSEWHERE_DRY * unreached(to) : 0.0;
        return behind(from) + dry + (past(to) ? RouteChainSwim.ELSEWHERE : 0.0) + (swum == to ? 0.0 : swum != null ? RouteChainSwim.ELSEWHERE : later(from, to) ? RouteChainSwim.SECOND : 0.0);
    }

    private boolean later(Stop from, RouteChainMap.Node to) {
        double mine = Double.POSITIVE_INFINITY;
        double best = Double.POSITIVE_INFINITY;
        for (Map.Entry<RouteChainMap.Node, Integer> swim : map.swimsTo(from.node).entrySet()) {
            double ticks = swim.getValue() + swim.getKey().left;
            mine = swim.getKey().surface == to.surface ? Math.min(mine, ticks) : mine;
            best = swim.getKey().stands() ? Math.min(best, ticks) : best;
        }
        return mine > best && mine < Double.POSITIVE_INFINITY;
    }

    private static boolean flat(Stop stop) {
        return VANGUARD_SPRINGS ? dull(stop) : poor(stop);
    }

    private static boolean dull(Stop stop) {
        return stop.node.bounce > PlanReach.BOUNCE && stop.player.motionY <= PlanReach.BOUNCE || poor(stop);
    }

    private boolean weak(Stop stop) {
        return WEAK_STAYS && stop.node.bounce > PlanReach.BOUNCE && map.poor(stop.node, stop.node, stop.player.motionY);
    }

    private boolean past(RouteChainMap.Node to) {
        return (passed < to.left || !AGAIN_SWIMS && passed == to.left && passed < Double.POSITIVE_INFINITY) && !result.found();
    }

    private synchronized boolean gains(Leg leg) {
        int soonest = Integer.MAX_VALUE;
        for (Stop stop : leg.to.stops) {
            soonest = Math.min(soonest, stop.tick);
        }
        return CLIMBS_ON && soonest < Integer.MAX_VALUE && leg.from.tick + leg.least + CLIMB_GAIN <= soonest;
    }

    private double behind(Stop from) {
        double[] way = map.toward(from.node, from.player);
        double mine = PlanKicks.reach(way, from.player);
        double most = mine;
        for (Stop other : from.node.stops) {
            most = Math.max(most, PlanKicks.reach(way, other.player));
        }
        return RouteChainSwim.PULL * (most - mine);
    }

    private static long lengthy(int least) {
        for (int i = 0; LENGTHY && i < LENGTHY_FROM.length; i++) {
            if (least >= LENGTHY_FROM[i]) {
                return LENGTHY_NANOS[i];
            }
        }
        return Long.MAX_VALUE;
    }

    private int visits(RouteChainMap.Node node, int tick) {
        if (!SOONER_ALONE || settled()) {
            return node.visits;
        }
        int out = 0;
        for (int other : node.came) {
            out += other <= tick ? 1 : 0;
        }
        return out;
    }

    private int beside(Stop from, RouteChainMap.Reached at) {
        int out = 0;
        for (Leg leg : legs) {
            out += leg.to == at.node && (leg.swims || !at.beside) && leg.from != from && leg.from.node.part == from.node.part && !lower(leg.from, from) && leg.landed == Integer.MAX_VALUE && !(leg.swims && behind(leg.from) > behind(from)) && !(SOONER_FREE && !settled() && from.tick < leg.from.tick && (leg.nanos < BARELY || leg.hopeless())) ? 1 : 0;
        }
        return out;
    }

    private double rare(int ticks) {
        if (settled() || RARE == 0.0 || ticks <= RARE_TICKS[0]) {
            return 0.0;
        }
        int i = 1;
        while (i < RARE_TICKS.length - 1 && ticks > RARE_TICKS[i]) {
            i++;
        }
        double share = Math.min(1.0, (ticks - RARE_TICKS[i - 1]) / (double) (RARE_TICKS[i] - RARE_TICKS[i - 1]));
        return RARE * (RARE_COSTS[i - 1] + share * (RARE_COSTS[i] - RARE_COSTS[i - 1]));
    }

    private double around(Stop from, RouteChainMap.Node to, int least) {
        if (AROUND == 0.0 || least < AROUND_FROM || settled()) {
            return 0.0;
        }
        double most = 0.0;
        for (RouteChainMap.Hop hop : from.node.hops.values()) {
            if (hop.to == to || hop.to == from.node || hop.swims || !hop.to.stands() || hop.ticks >= least || hop.to.part == from.node.part) {
                continue;
            }
            RouteChainMap.Hop on = hop.to.hops.get(to);
            if (on != null && !on.swims && hop.ticks + on.ticks <= least + AROUND_SLACK) {
                most = Math.max(most, around(from, hop.to, to));
            }
        }
        return AROUND * most;
    }

    private double around(Stop from, RouteChainMap.Node over, RouteChainMap.Node to) {
        long spent = Long.MAX_VALUE;
        for (Stop stop : over.stops) {
            if (!stop.beaten && !poor(stop) && stop.before != null && stop.before.node.part == from.node.part) {
                spent = Math.min(spent, worked.getOrDefault(key(stop, to), 0L));
            }
        }
        boolean been = spent < Long.MAX_VALUE;
        long work = been ? spent : worked.getOrDefault(key(from, over), 0L);
        return (been ? 1.0 : AROUND_UNSEEN) * Math.max(0.0, 1.0 - work / AROUND_WORK);
    }

    private double hard(int ticks, double hops) {
        return config.step * Math.max(0.0, hops - 1.0) + config.lengthy * Math.max(0, ticks - config.handy);
    }

    private boolean passed(Stop from, RouteChainMap.Reached at) {
        for (Stop before = from.before; before != null; before = before.before) {
            if (before.node == at.node) {
                return true;
            }
        }
        int sooner = 0;
        for (Stop other : at.node.stops) {
            sooner += !dull(other) && other.tick + config.longer <= from.tick + at.tick ? 1 : 0;
        }
        return sooner >= config.behind;
    }

    private static boolean tried(Stop from, RouteChainMap.Reached at) {
        return (at.beside ? from.bathed : from.tried).contains(at.node);
    }

    private double ahead(Stop from) {
        double least = Double.POSITIVE_INFINITY;
        for (RouteChainMap.Reached at : from.ahead) {
            least = tried(from, at) ? least : Math.min(least, value(from, at) + config.beside * beside(from, at));
        }
        return least;
    }

    private void learn(Stop stop) {
        if (stop.node.bounce > stop.player.motionY + HIGHER) {
            return;
        }
        double least = Double.POSITIVE_INFINITY;
        for (RouteChainMap.Reached at : stop.ahead) {
            if (at.node != stop.node) {
                least = Math.min(least, at.tick + at.node.left);
            }
        }
        if (stop.node.learned == 0.0 || least < stop.node.learned) {
            stop.node.learned = Math.min(least, FAR);
            map.aim(goal.region());
        }
    }

    private int failures(Stop from, RouteChainMap.Node to) {
        return failed.getOrDefault(key(from, to), 0);
    }

    private static List<Object> key(Stop from, RouteChainMap.Node to) {
        return key(from.node, to, poor(from));
    }

    private static List<Object> key(RouteChainMap.Node on, RouteChainMap.Node to, boolean poor) {
        return Arrays.<Object>asList(on.stands() && to.stands() ? -1 - on.part : on.id, to, poor);
    }

    private List<Object> closed(Stop from, RouteChainMap.Node to) {
        return WIDENS && from.node.stands() && from.node.bounce == 0.0 && to.stands() ? Arrays.<Object>asList(-1 - from.node.part, to, timeline == null ? 0 : Math.min(from.tick, timeline.length - 1) / SAME_WORLD) : way(from, to);
    }

    private List<Object> way(Stop from, RouteChainMap.Node to) {
        return Arrays.<Object>asList(from.node, to, poor(from), timeline == null ? 0 : Math.min(from.tick, timeline.length - 1) / SAME_WORLD);
    }

    private static boolean poor(Stop stop) {
        return stop.poor;
    }

    private static boolean lower(Stop one, Stop than) {
        return than.node.bounce > PlanReach.BOUNCE && one.player.motionY + HIGHER < than.player.motionY;
    }

    private static double rest(int tick, double[] way, FastPlayer p) {
        return tick + (way[2] - WindowRows.AHEAD * (way[0] * p.motionX + way[1] * p.motionZ)) / RUN;
    }

    private synchronized boolean known(Leg leg, FastPlayer p, int ticks) {
        RouteChainMap.Node at = map.on(map.map.surfaceUnder(p), p.posX, p.posZ);
        double[] way = map.toward(leg.to, p);
        int tick = leg.from.tick + ticks;
        return rivals(leg, at == null ? leg.to : at, p, way, tick, rest(tick, way, p)) == KNOWN;
    }

    private synchronized List<RouteChainMap.Reached> seen(Leg leg, FastPlayer p) {
        RouteChainMap.Node at = map.on(map.map.surfaceUnder(p), p.posX, p.posZ);
        double[] way = map.toward(leg.to, p);
        for (Stop other : (at == null ? leg.to : at).stops) {
            if (!other.lent && other.looks > 0 && other.ahead != null && !other.ahead.isEmpty() && Math.abs(Math.max(JUMP_UP, other.player.motionY) - Math.max(JUMP_UP, p.motionY)) <= HIGHER
                    && PlanKicks.reach(way, other.player) > PlanKicks.reach(way, p) - config.lends) {
                return other.ahead;
            }
        }
        return null;
    }

    private int rivals(Leg leg, RouteChainMap.Node node, FastPlayer p, double[] way, int tick, double rest) {
        int nearer = 0;
        int high = 0;
        for (Stop other : node.stops) {
            if (other.player.motionY + HIGHER < p.motionY) {
                continue;
            }
            high++;
            nearer += other.rest <= rest && !(WAITERS_APART && other.paused < leg.from.paused) ? 1 : 0;
            if (nearer >= arrivals && leg.to.left > 0.0 && !leg.mended) {
                return KNOWN;
            }
            if (other.tick <= tick && PlanKicks.reach(way, other.player) > PlanKicks.reach(way, p) - NEARER && Far.of(other.player.posX - p.posX, other.player.posZ - p.posZ) < config.alike
                    && Far.of(other.player.motionX - p.motionX, other.player.motionZ - p.motionZ) < config.alike * SPEED) {
                return KNOWN;
            }
        }
        return high;
    }

    private boolean unlikeWeak(RouteChainMap.Node to, FastPlayer p) {
        List<FastPlayer> had = p.motionY < STRONG || p.motionY <= to.dull - HIGHER ? null : weak.get(to);
        if (had == null || had.size() >= MOST_WEAK) {
            return false;
        }
        synchronized (had) {
            return had.stream().allMatch(other -> Far.of(other.posX - p.posX, other.posZ - p.posZ) > WEAK_APART || Far.of(other.motionX - p.motionX, other.motionZ - p.motionZ) > WEAK_APART * SPEED_SHARE);
        }
    }

    private double[] harvested(Leg leg, FastPlayer player, int[] keys, float[] yaws) {
        if (keys.length - config.longer > leg.landed) {
            return null;
        }
        FastPlayer p = player.copy();
        List<RouteChainMap.Reached> ahead = null;
        boolean lent = false;
        boolean lifted = false;
        if (p.motionY > PlanReach.BOUNCE || leg.to.bounce > 0.0) {
            RouteChainMap.Node than = leg.swims || map.weakly(leg.from.node, leg.to) ? leg.from.node : leg.to;
            lifted = RUSH_WEAK && RUSH_LIFTS && leg.rush && !leg.swims && map.lifts(leg.to, than, p.motionY, true);
            if (!lifted && !leg.swims && p.motionY < leg.to.dull + HIGHER && !unlikeWeak(leg.to, p)) {
                leg.told.append(String.format(Locale.ROOT, " dull %.3f of %.3f", p.motionY, leg.to.dull));
                return null;
            }
            if (ASKS_KNOWN && !leg.swims && keys.length >= leg.landed && known(leg, p, keys.length)) {
                return null;
            }
            ahead = LENDS_SPRINGS && !leg.swims ? seen(leg, p) : null;
            lent = ahead != null && map.nearer(leg.to, than, ahead);
            boolean lifts = RUSH_LIFTS && leg.rush && !lent;
            lifted = lifted && lifts || lifts && map.lifts(leg.to, than, p.motionY, false);
            ahead = lent ? ahead : lifts ? new ArrayList<RouteChainMap.Reached>() : map.reached(p, leg.to, NEAR_LOOKS, config.sight, this::over);
            if (!lent && !lifted && !map.nearer(leg.to, than, ahead)) {
                if (!leg.swims) {
                    leg.told.append(String.format(Locale.ROOT, " weak %.3f among %d", p.motionY, ahead.size()));
                    weak.computeIfAbsent(leg.to, k -> Collections.synchronizedList(new ArrayList<FastPlayer>())).add(p);
                    leg.to.dull = PLACED && map.carried(leg.to, leg.from.node, p.motionY) ? leg.to.dull : Math.max(leg.to.dull, p.motionY);
                }
                return null;
            }
        }
        synchronized (this) {
            if (leg.swims) {
                for (Leg other : legs) {
                    if (other.swims && other.to == leg.to) {
                        other.from.node.swum = leg.to;
                    }
                }
            }
            if (keys.length < leg.landed) {
                leg.gained(keys.length);
                leg.fresh = leg.landed < Integer.MAX_VALUE;
            }
            RouteChainMap.Node at = map.on(map.map.surfaceUnder(p), p.posX, p.posZ);
            Stop stop = new Stop(leg.from, p, keys, yaws, at == null ? leg.to : at);
            stop.poor = map.poor(stop.node, leg.from.node, p.motionY);
            double[] way = map.toward(leg.to, p);
            stop.rest = rest(stop.tick, way, p);
            int high = rivals(leg, stop.node, p, way, stop.tick, stop.rest);
            if (high == KNOWN) {
                return null;
            }
            if (lifted) {
                guess(stop);
            } else if (ahead != null) {
                stop.ahead = ahead;
                stop.looking = true;
                stop.lent = lent;
                stop.looks = lent ? 0 : 1;
            } else {
                borrow(stop, way);
                if (guesses() && !stop.lent && stop.node.bounce == 0.0) {
                    guess(stop);
                }
            }
            int visits = visits(stop.node, stop.tick);
            stop.node.visits++;
            stop.node.came.add(stop.tick);
            stop.crowd = config.crowd * (p.motionY > PlanReach.BOUNCE ? Math.min(high, visits) : visits);
            stop.swam = leg.swims || leg.from.swam;
            if (leg.swims && !stop.poor) {
                swumAt.putIfAbsent(leg.to.surface, System.nanoTime());
            }
            beat(stop, way);
            learned(leg, stop);
            kept(leg);
            stop.node.stops.add(stop);
            stops.add(stop);
            rushes(stop);
            passed = dull(stop) || weak(stop) ? passed : Math.min(passed, left(stop));
            if (result.found()) {
                seams.reached(stop.player, keys(stop), yaws(stop), stop.node.left);
            }
            result.windows++;
            if (first != null) {
                first.landed(head, stop);
            }
            String bounce = stop.node.bounce > PlanReach.BOUNCE ? String.format(Locale.ROOT, ", bounces %.3f%s", p.motionY, stop.poor ? " poor" : "") : "";
            note(String.format(Locale.ROOT, "%s at %d lands on %s at %d [%.0f, %.0f left] (%.2f %.2f, %.2f %.2f%s) after %.1f s, %.1fM", map.name(leg.from.node), leg.from.tick, map.name(stop.node), stop.tick, stop.node.latest - begins, stop.node.left, p.posX, p.posZ, p.motionX, p.motionZ, bounce, leg.nanos / 1.0e9, leg.work / 1.0e6));
            double by = by(stop.node);
            boolean near = !MENDS_NEAR || ahead(stop.node);
            if (stop.tick <= by) {
                behindTime.intime(stop);
            } else if (!settled() && near && behindTime.late(stop, by, stops)) {
                note("behind time at " + map.name(stop.node) + " " + behindTime.told());
                List<Stop> sooner = new ArrayList<Stop>(stops);
                sooner.sort((a, b) -> Integer.compare(a.tick, b.tick));
                sooner.forEach(this::follow);
            }
            follow(stop);
            if (mend != null && stop.tick > by && near && mend.late(stop.node, by, keys(stop), yaws(stop))) {
                note(mend.state());
                stops.forEach(this::reaches);
            } else if (mend != null && stop.node.latest < Double.POSITIVE_INFINITY && stop.node.left <= least() && mend.ahead(stop.node, by, keys(stop), yaws(stop))) {
                note("ahead " + mend.state());
                stops.forEach(this::reaches);
            } else if (mend != null) {
                reaches(stop);
            }
            if (leg.to.left == 0.0 && reach.reached(p)) {
                if (stop.tick < limit) {
                    limit = stop.tick;
                    publish(stop);
                } else if (walking) {
                    note("OWN " + stop.tick);
                    seams.add(keys(stop), yaws(stop));
                }
                walking = false;
            }
            notifyAll();
            return leg.to.left == 0.0 ? null : way;
        }
    }

    private synchronized boolean foremost(RouteChainMap.Node node) {
        return ahead(node);
    }

    private boolean ahead(RouteChainMap.Node node) {
        double least = least();
        return node.left <= least || node.left <= least + config.frontier && chaining.get() - moved >= AHEAD_STALLED * config.threads * 1.0e9;
    }

    private void reaches(Stop stop) {
        mend.reached(stop, stop.tick <= by(stop.node));
    }

    private double by(RouteChainMap.Node node) {
        return Math.min(node.timely - begins, needed.getOrDefault(node, Integer.MAX_VALUE));
    }

    private synchronized boolean timely(Leg leg) {
        Stop stop = leg.from;
        boolean timed = NEEDS && mend != null && !settled() && leg.landed == Integer.MAX_VALUE && leg.to.latest < Double.POSITIVE_INFINITY && leg.to.left < stop.node.left;
        return timed && stop.tick <= by(stop.node) && begins + stop.tick < leg.to.latest && begins + stop.tick + NEEDS_WITHIN > leg.to.latest;
    }

    private void needs(Leg leg) {
        Stop stop = leg.from;
        if (leg.lasts == Integer.MAX_VALUE) {
            return;
        }
        needed.put(stop.node, Math.min(stop.tick - 1, (int) by(leg.to) - leg.lasts));
        note("needs " + map.name(stop.node) + " by " + needed.get(stop.node) + " instead of " + stop.tick + ", " + leg.lasts + " ticks to " + map.name(leg.to));
        mends(stop);
    }

    private void mends(Stop stop) {
        if (ahead(stop.node) && mend.late(stop.node, by(stop.node), keys(stop), yaws(stop), EXACT_NEEDS && !config.plain ? MOST_HURRY : MOST_NEEDS)) {
            note(mend.state());
            stops.forEach(this::reaches);
        }
    }

    private void shut(Leg leg) {
        Stop stop = leg.from;
        RouteChainMap.Hop hop = stop.node.hops.get(leg.to);
        boolean timed = SHUTS && mend != null && !settled() && hop != null && leg.to.latest < Double.POSITIVE_INFINITY && leg.to.left < stop.node.left && stop.tick <= by(stop.node);
        if (!timed || begins + stop.tick + hop.ticks + SHUT_NEAR < leg.to.latest) {
            return;
        }
        needed.merge(stop.node, stop.tick - 1, Math::min);
        note("shut " + map.name(stop.node) + " at " + stop.tick + " to " + map.name(leg.to));
        mends(stop);
    }

    private boolean guesses() {
        return (first != null || GUESSES_ALWAYS && !config.plain) && !settled() && config.threads >= GUESS_THREADS;
    }

    private void guess(Stop stop) {
        stop.ahead = map.guessed(stop.node, LOOKS[0], config.sight);
        stop.looking = true;
        stop.lent = true;
    }

    private void borrow(Stop stop, double[] way) {
        for (Stop other : stop.node.stops) {
            if (!other.lent && other.looks > 0 && other.ahead != null && !other.ahead.isEmpty() && PlanKicks.reach(way, other.player) > PlanKicks.reach(way, stop.player) - config.lends) {
                stop.ahead = other.ahead;
                stop.looking = true;
                stop.lent = true;
                return;
            }
        }
    }

    private void beat(Stop stop, double[] way) {
        for (Stop other : stop.node.stops) {
            other.beaten |= other.tick >= stop.tick && other.player.motionY <= stop.player.motionY + HIGHER
                    && Far.of(other.player.posX - stop.player.posX, other.player.posZ - stop.player.posZ) < config.alike
                    && Far.of(other.player.motionX - stop.player.motionX, other.player.motionZ - stop.player.motionZ) < config.alike * SPEED
                    && PlanKicks.reach(way, stop.player) > PlanKicks.reach(way, other.player) - NEARER;
        }
    }

    static int[] keys(Stop stop) {
        int[] keys = new int[stop.tick];
        for (Stop at = stop; at.before != null; at = at.before) {
            System.arraycopy(at.keys, 0, keys, at.before.tick, at.keys.length);
        }
        return keys;
    }

    static float[] yaws(Stop stop) {
        float[] yaws = new float[stop.tick];
        for (Stop at = stop; at.before != null; at = at.before) {
            System.arraycopy(at.yaws, 0, yaws, at.before.tick, at.yaws.length);
        }
        return yaws;
    }

    private void publish(Stop stop) {
        PlanSearch.Given route = rests.cut(keys(stop), yaws(stop));
        int[] keys = route.keys;
        float[] yaws = route.yaws;
        limit = Math.min(limit, keys.length);
        boolean first = !result.found();
        result.keys = keys;
        result.yaws = yaws;
        if (head > 0) {
            config.onRoute.accept(keys, yaws);
            return;
        }
        seams.add(keys, yaws);
        handOver(first);
        note("ROUTE " + keys.length);
        finds(keys, yaws);
    }

    private synchronized void done(Leg leg) {
        busy--;
        leg.busy = false;
        furthers(leg, -1);
        leg.front = false;
        charges(leg);
        if (leg.leads) {
            leg.leads = false;
            leg.led += WorkClock.nanos() - leg.sliced;
            if (!leg.looks) {
                led.merge(key(leg.from, leg.to), WorkClock.nanos() - leg.sliced, Long::sum);
            }
        }
        if (leg.mends) {
            notifyAll();
            return;
        }
        if (leg.needBy < Integer.MAX_VALUE) {
            needed.merge(leg.from.node, leg.needBy, Math::min);
            note("needs " + map.name(leg.from.node) + " by " + leg.needBy + " instead of " + leg.from.tick + " to " + map.name(leg.to));
            Stop late = leg.from;
            if (!late.node.stands() && late.before != null && late.before.node.stands()) {
                needed.merge(late.before.node, leg.needBy - late.keys.length, Math::min);
                late = late.before;
            }
            leg.needBy = Integer.MAX_VALUE;
            mends(late);
        }
        if (leg.rush) {
            rushed.addAndGet(WorkClock.nanos() - leg.sliced);
            if (leg.landed < Integer.MAX_VALUE) {
                leg.from.tried.add(leg.to);
            } else if (leg.hopeless && misses.containsKey(key(leg.from, leg.to))) {
                refused(leg);
            }
            note(leg, leg.brief ? "onward" : "rush");
            notifyAll();
            return;
        }
        if (config.exactRefuses && leg.hopeless && leg.landed == Integer.MAX_VALUE && leg.to != null && misses.containsKey(key(leg.from, leg.to))) {
            refused(leg);
        }
        if (!leg.looks && leg.to != null) {
            dies(leg);
        }
        if (leg.looks && leg.from.ahead == null) {
            leg.from.ahead = new ArrayList<RouteChainMap.Reached>();
        }
        if (leg.looks) {
            note(String.format(Locale.ROOT, "%s at %d sees %d in %.1f s%s", map.name(leg.from.node), leg.from.tick, leg.from.ahead.size(), leg.nanos / 1.0e9, leg.from.ahead.size() > MOST_NAMES ? "" : map.names(leg.from.ahead)));
            learn(leg.from);
            notifyAll();
            return;
        }
        if (behindTime.on() && leg.to != null) {
            chased.merge(key(leg.from, leg.to), WorkClock.nanos() - leg.sliced, Long::sum);
        }
        if (leg.runs) {
            spent(leg);
            if (leg.warm) {
                legs.remove(leg);
                ran(leg);
                note(leg, "ran warm");
                notifyAll();
                return;
            }
            if (leg.missed > NEAR_RUN || leg.landed < Integer.MAX_VALUE && RUNS_LANDED > 0) {
                runs.merge(key(leg.from, leg.to), leg.missed > NEAR_RUN ? MOST_RUNS : MOST_RUNS / RUNS_LANDED, Integer::sum);
            }
            legs.remove(leg);
            ran(leg);
            note(leg, "ran up");
            needs(leg);
            notifyAll();
            return;
        }
        if (GRABS && leg.landed == Integer.MAX_VALUE && !leg.climbed && !leg.further && !leg.grabs && (leg.done || leg.spent() > GRAB_AFTER)) {
            leg.climbed = true;
            climb(leg.from);
        }
        if (leg.landed == Integer.MAX_VALUE && !leg.asked && !leg.further && !leg.grabs && (leg.done || leg.work > config.further || SPREADS && !leg.swims && leg.next > 0)) {
            leg.asked = true;
            further(leg);
        }
        if (SPREADS && leg.landed == Integer.MAX_VALUE && !leg.further && !leg.grabs && !leg.swims && !leg.joint && !settled() && (leg.done || leg.next > leg.spread)) {
            leg.spread = Math.max(leg.next, 1) + SPREAD_TURNS;
            spread(leg);
        }
        if (JOINT && leg.landed == Integer.MAX_VALUE && !leg.joined && !leg.further && !leg.grabs && (JOINT_SOON && leg.joint && !leg.swims || (leg.done || leg.work > (leg.swims ? RouteChainSwim.JOINS : config.further)) && (leg.swims || stuck() && (leg.done || leg.next >= JOINT_AFTER)))) {
            leg.joined = true;
            joint(leg);
        }
        if (speeds(leg)) {
            leg.joined = true;
            sped.merge(key(leg.from, leg.to), 1, Integer::sum);
            note("speed for " + map.name(leg.from.node) + " to " + map.name(leg.to));
            joint(leg);
        }
        if (leg.further) {
            leg.blamed = true;
        } else if (leg.landed == Integer.MAX_VALUE) {
            long spent = leg.spent();
            wasted(leg, worked.merge(key(leg.from, leg.to), spent - leg.booked, Long::sum));
            leg.booked = spent;
        } else if (worked.remove(key(leg.from, leg.to)) != null) {
            wasted(leg, 0L);
        }
        if (leg.landed == Integer.MAX_VALUE && !leg.waited && !leg.further && (leg.done || leg.late || leg.work > config.further)) {
            leg.waited = true;
            leg.blamed |= waits(leg);
        }
        if (leg.landed == Integer.MAX_VALUE && !leg.blamed && (leg.done || LENGTHY && leg.dry() || leg.work > 2 * config.windowWork * leg.patience()) && !over()) {
            leg.blamed = true;
            if (leg.grabs) {
                missed.merge(missed(leg.from, leg.to), 1, Integer::sum);
            }
            int blame = leg.done && (!leg.grabs || leg.nanos > leg.grabNanos) ? CLOSED : 1;
            failed.merge(key(leg.from, leg.to), blame, Integer::sum);
            RouteChainMap.Hop hop = leg.from.node.hops.get(leg.to);
            if (hop != null && !poor(leg.from) && !doors(leg)) {
                hop.failures += blame;
                map.aim(goal.region());
            }
        }
        if (leg.done) {
            if (leg.least < 0 && !leg.swims && !leg.grabs && !leg.looks && !leg.further && !leg.joint && !over()) {
                blocked.merge(closed(leg.from, leg.to), 1, Integer::sum);
                shut(leg);
            }
            note(leg, "done");
            spent(leg);
            legs.remove(leg);
            expired(leg);
        }
        tidy();
        notifyAll();
    }

    private boolean speeds(Leg leg) {
        boolean plain = JOINT && !settled() && !leg.joined && !leg.joint && !leg.further && !leg.grabs && !leg.swims && leg.landed == Integer.MAX_VALUE;
        return plain && leg.from.before != null && leg.from.before.node != leg.from.node && leg.from.node.stands() && leg.to.stands() && speeds(key(leg.from, leg.to));
    }

    private boolean speeds(List<Object> pair) {
        return !config.plain && misses.getOrDefault(pair, Double.POSITIVE_INFINITY) < SPEEDS_NEAR && sped.getOrDefault(pair, 0) < MOST_SPEEDS;
    }

    private void expired(Leg leg) {
        if (REGRABS && leg.grabs && leg.landed == Integer.MAX_VALUE && !leg.from.aloft && leg.nanos > Math.min(GRAB_LOOK_NANOS, leg.grabNanos) && !settled() && leg.regrabbed < (leg.strays ? STRAYED_REGRABS : MOST_REGRABS)) {
            boolean goesOn = GRABS_GO_ON && !leg.turns.isEmpty();
            if (!goesOn) {
                leg.close();
            }
            expired.add(leg);
            int open = 0;
            for (int i = expired.size() - 1; goesOn && i >= 0; i--) {
                open += expired.get(i).turns.isEmpty() ? 0 : 1;
                if (open > MOST_PAUSED) {
                    expired.get(i).close();
                }
            }
        }
    }

    private Leg unlooked(Leg again) {
        Leg best = null;
        for (Leg leg : legs) {
            boolean fresh = leg.grabs && !leg.busy && !leg.done && leg.nanos == 0L && leg.landed == Integer.MAX_VALUE && !leg.from.aloft && leg.from.node == again.from.node;
            if (fresh && column(leg.to).equals(column(again.to)) && !cell(leg.to).equals(cell(again.to)) && !looked(leg) && !leg.hopeless() && (best == null || leg.from.tick + leg.hoped < best.from.tick + best.hoped)) {
                best = leg;
            }
        }
        return best;
    }

    private List<Object> column(RouteChainMap.Node rung) {
        PlanLadder ladder = map.map.ladders[rung.ladder];
        return Arrays.<Object>asList(ladder.x, ladder.z);
    }

    private boolean leads(Leg leg) {
        boolean plain = !leg.looks && !leg.mends && !leg.runs && !leg.grabs && !leg.swims && !leg.further && !leg.joint && !leg.stays;
        return plain && !flat(leg.from) && !leg.skips() && leg.landed == Integer.MAX_VALUE && leg.to != null && front(leg.to) < front(leg.from.node) + config.frontier && led.getOrDefault(key(leg.from, leg.to), 0L) < VANGUARD_NANOS * holds(leg.from, leg.to);
    }

    private int holds(Stop from, RouteChainMap.Node to) {
        return misses.getOrDefault(key(from, to), Double.POSITIVE_INFINITY) < CLOSE_CALL ? VANGUARD_CLOSE : 1;
    }

    private static double front(RouteChainMap.Node node) {
        return Double.isNaN(node.front) ? node.bare : node.front;
    }

    private final Set<List<Object>> nearlies = new HashSet<List<Object>>();

    private void refused(Leg leg) {
        double bound = misses.getOrDefault(key(leg.from, leg.to), 0.0);
        List<Object> hop = key(leg.from.node, leg.to, false);
        if (leg.nearly) {
            nearlies.add(hop);
        }
        if (nearlies.contains(hop) || altered(leg) || refusals.merge(hop, bound > REFUSED_FAR ? REFUSALS : 1, Integer::sum) != REFUSALS && bound <= REFUSED_FAR) {
            return;
        }
        if (map.refuses(leg.from.node, leg.to) > 0) {
            note(String.format(Locale.ROOT, "refused %s to %s by %.2f, start left %.0f", map.name(leg.from.node), map.name(leg.to), bound, map.start.left));
        }
    }

    private void dies(Leg leg) {
        if (DIES && DEAD_CATCH > 0L && leg.grabs && !leg.swims) {
            ladderDies(leg);
        }
        List<Object> pair = key(leg.from, leg.to);
        double miss = misses.getOrDefault(pair, 0.0);
        if (leg.landed < Integer.MAX_VALUE || alive.contains(pair)) {
            alive.add(pair);
            dead.remove(pair);
        } else if (DIES && (miss > (quicks.getOrDefault(pair, 0) >= MOST_QUICKS ? DEAD_OFTEN : DEAD_MISS) || led.getOrDefault(pair, 0L) >= (miss < CLOSE_CALL && misses.containsKey(pair) ? DEAD_CLOSE_NANOS : DEAD_NANOS)) && !changes(leg) && !(leg.from.before != null && speeds(pair))) {
            dead.add(pair);
        }
    }

    private void ladderDies(Leg leg) {
        List<Object> ladder = Arrays.<Object>asList(leg.from.node, cell(leg.to));
        boolean caught = leg.landed < Integer.MAX_VALUE;
        long spent = caught ? 0L : gripped.merge(ladder, leg.nanos - leg.gripped, Long::sum);
        if (caught) {
            gripped.put(ladder, Long.MIN_VALUE / 2L);
        }
        leg.gripped = leg.nanos;
        if (!caught && (spent < DEAD_CATCH || changes(leg))) {
            return;
        }
        for (RouteChainMap.Hop hop : leg.from.node.hops.values()) {
            if (hop.to.stands() || hop.swims || !cell(hop.to).equals(cell(leg.to))) {
                continue;
            }
            List<Object> pair = key(leg.from.node, hop.to, false);
            if (caught) {
                dead.remove(pair);
            } else {
                dead.add(pair);
            }
        }
    }

    private Leg vanguard() {
        if (!VANGUARD || !stuck()) {
            return null;
        }
        if (!fronted || !known.equals(dead)) {
            fronted = true;
            known.clear();
            known.addAll(dead);
            map.fronts(hop -> known.contains(Arrays.<Object>asList(hop.from.stands() && hop.to.stands() ? -1 - hop.from.part : hop.from.id, hop.to, false)));
        }
        double nearest = Double.POSITIVE_INFINITY;
        for (Stop stop : stops) {
            nearest = flat(stop) || begins + stop.tick > stop.node.latest ? nearest : Math.min(nearest, front(stop.node));
        }
        hurries(nearest + VANGUARD_NEAR);
        int running = 0;
        Leg best = null;
        Leg grab = null;
        Leg later = null;
        boolean standing = false;
        boolean catching = false;
        double least = Double.POSITIVE_INFINITY;
        double soonest = Double.POSITIVE_INFINITY;
        for (Leg leg : legs) {
            running += leg.busy && leg.leads ? 1 : 0;
            catching |= leg.busy && leg.leads && leg.grabs;
            standing |= leg.busy && leg.leads && leg.further;
            if (comesLater(leg, nearest + VANGUARD_NEAR) && (later == null || front(leg.to) + leg.nanos / 1.0e8 < front(later.to) + later.nanos / 1.0e8)) {
                later = leg;
            }
            if (VANGUARD_GRABS && front(leg.from.node) <= nearest + VANGUARD_NEAR && catches(leg) && leg.from.tick < ledGrabs.getOrDefault(Arrays.<Object>asList(leg.from.node, cell(leg.to)), Integer.MAX_VALUE) && leg.from.tick + leg.least + front(leg.to) < soonest) {
                soonest = leg.from.tick + leg.least + front(leg.to);
                grab = leg;
            }
            if (leg.busy || leg.done || front(leg.from.node) > nearest + VANGUARD_NEAR || leg.waits() || !leads(leg) || leg.hopeless()) {
                continue;
            }
            double value = led(leg.from, leg.to, leg.least);
            if (value < least) {
                least = value;
                best = leg;
            }
        }
        if (running >= Math.max(1, config.threads / VANGUARD_SHARE)) {
            return null;
        }
        if (grab != null && !catching) {
            ledGrabs.put(Arrays.<Object>asList(grab.from.node, cell(grab.to)), grab.from.tick - VANGUARD_SOONER);
            return grab;
        }
        if (later != null && !standing) {
            ledFurther.merge(key(later.from, later.to), 1, Integer::sum);
            return later;
        }
        Leg fresh = fresh(nearest + VANGUARD_NEAR, least);
        if (fresh != null) {
            return fresh;
        }
        if (best != null) {
            List<Object> pair = key(best.from, best.to);
            boolean runs = VANGUARD_RUNS >= 0L && led.getOrDefault(pair, 0L) >= VANGUARD_RUNS * (1L + ledRuns.getOrDefault(pair, 0)) && ledRuns.getOrDefault(pair, 0) < MOST_LED_RUNS;
            if (runs && best.from.player.onGround && best.from.node.stands() && best.to.stands() && best.from.node.bounce == 0.0) {
                ledRuns.merge(pair, 1, Integer::sum);
                return run(best);
            }
            return best;
        }
        return null;
    }

    private boolean comesLater(Leg leg, double most) {
        boolean open = leg.further && leg.to != null && !leg.busy && !leg.done && !leg.mends && !leg.runs && !leg.grabs && !leg.swims && !leg.joint && leg.landed == Integer.MAX_VALUE;
        return open && leg.nanos < LED_FURTHER && ledFurther.getOrDefault(key(leg.from, leg.to), 0) < MOST_LED_FURTHER && front(leg.to) <= most && front(leg.to) < front(leg.from.node) && !leg.waits() && !leg.hopeless();
    }

    private boolean catches(Leg leg) {
        boolean first = leg.grabs && !leg.swims && !leg.busy && !leg.done && leg.nanos == 0L && leg.next == 0;
        return first && !flat(leg.from) && front(leg.to) < front(leg.from.node) + GRAB_LOOSE && !leg.waits() && !leg.hopeless();
    }

    private void hurries(double most) {
        if (!HURRIES || mend == null || System.nanoTime() < hurriesAt) {
            return;
        }
        hurriesAt = System.nanoTime() + HURRY_NANOS;
        Leg best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Leg leg : legs) {
            boolean ahead = leg.to != null && leg.from.node.stands() && !leg.further && !leg.joint && leg.landed == Integer.MAX_VALUE && front(leg.from.node) <= most && front(leg.to) < front(leg.from.node) && !dead.contains(key(leg.from, leg.to));
            double late = begins + leg.from.tick + leg.least - (ahead ? leg.to.latest : 0.0);
            if (ahead && late > 0.0 && late < least) {
                least = late;
                best = leg;
            }
        }
        if (best != null && mend.late(best.from.node, best.from.tick - least - HURRY_SPARE, keys(best.from), yaws(best.from), MOST_HURRY)) {
            note(String.format(Locale.ROOT, "hurries to %s at %d, %.0f too late for %s, %s", map.name(best.from.node), best.from.tick, least, map.name(best.to), mend.state()));
            stops.forEach(this::reaches);
        }
    }

    private static double back(RouteChainMap.Node from, RouteChainMap.Node to, double ticks) {
        double away = ticks < VANGUARD_SHORT ? VANGUARD_ASIDE : VANGUARD_BACK;
        return front(to) < front(from) && ticks < VANGUARD_LONG ? 0.0 : away;
    }

    private double led(Stop from, RouteChainMap.Node to, double ticks) {
        return from.tick + RouteChainMap.lengthened(ticks) + front(to) + back(from.node, to, ticks) + VANGUARD_AGAIN / holds(from, to) * led.getOrDefault(key(from, to), 0L) / 1.0e9 + MISS_COST * Math.min(MOST_MISS, misses.getOrDefault(key(from, to), 0.0));
    }

    private Leg fresh(double most, double least) {
        Stop from = null;
        RouteChainMap.Reached to = null;
        for (Stop stop : stops) {
            if (front(stop.node) > most || poor(stop) || stop.beaten || stop.tries >= MOST_TRIES || late(stop) || begins + stop.tick > stop.node.latest) {
                continue;
            }
            if (stop.ahead == null) {
                if (!stop.looking && stop.tick + front(stop.node) < least) {
                    least = stop.tick + front(stop.node);
                    from = stop;
                    to = null;
                }
                continue;
            }
            for (RouteChainMap.Reached at : stop.ahead) {
                if (at.swims || front(at.node) >= front(stop.node) + config.frontier || tried(stop, at) || led(stop, at.node, at.tick) >= least || value(stop, at) == Double.POSITIVE_INFINITY) {
                    continue;
                }
                least = led(stop, at.node, at.tick);
                from = stop;
                to = at;
            }
        }
        if (to == null) {
            return from == null ? null : ready(from(from));
        }
        if (GRABS && VANGUARD_CLIMBS && !from.climbed) {
            from.climbed = true;
            climb(from);
        }
        from.tries++;
        Leg leg = leg(from, to);
        legs.add(leg);
        return leg.hopeless() ? null : ready(leg);
    }

    private Leg untried() {
        if (!UNTRIED || !stuck()) {
            return null;
        }
        double near = least() + config.frontier;
        Leg best = null;
        int running = 0;
        for (Leg leg : legs) {
            boolean fresh = leg.nanos == 0L && !leg.looks && !leg.mends && !leg.runs && !leg.grabs && !leg.swims && !leg.further && !leg.joint && !leg.stays && leg.landed == Integer.MAX_VALUE && leg.to != null && leg.to.stands();
            running += fresh && leg.busy ? 1 : 0;
            if (fresh && !leg.busy && !leg.done && leg.from.node.left <= near && leg.from.node.stands() && !leg.waits() && !leg.hopeless() && (best == null || leg.from.tick + leg.hoped + leg.to.left < best.from.tick + best.hoped + best.to.left)) {
                best = leg;
            }
        }
        return running >= Math.max(1, config.threads / UNTRIED_SHARE) ? null : best;
    }

    private boolean caught(Leg leg) {
        for (Stop stop : stops) {
            if (!stop.node.stands() && stop.before != null && stop.before.node == leg.from.node && column(stop.node).equals(column(leg.to))) {
                return true;
            }
        }
        return false;
    }

    private Object place(RouteChainMap.Node from) {
        return from.ladder < 0 || from.stands() ? from : column(from);
    }

    private Leg holder() {
        Leg best = null;
        double value = Double.POSITIVE_INFINITY;
        for (Leg leg : legs) {
            if (!leg.grabs || leg.from.node.stands() || leg.from.aloft || leg.spot != null || leg.landed < Integer.MAX_VALUE) {
                continue;
            }
            if (leg.busy) {
                return null;
            }
            double cost = leg.from.tick + leg.least + leg.to.left + leg.nanos / 1.0e9;
            if (!leg.done && !leg.waits() && !leg.hopeless() && cost < value) {
                best = leg;
                value = cost;
            }
        }
        return best;
    }

    private Leg regrab() {
        if (expired.isEmpty() && regrabs.isEmpty() || settled()) {
            return null;
        }
        int running = 0;
        for (Leg leg : regrabs) {
            running += leg.busy ? 1 : 0;
        }
        if (running >= Math.max(1, config.threads / REGRAB_SHARE)) {
            return null;
        }
        moves();
        expired.removeIf(this::caught);
        regrabs.removeIf(leg -> !leg.busy && !legs.contains(leg));
        for (Leg leg : regrabs) {
            if (!leg.busy && !caught(leg) && !leg.done && leg.landed == Integer.MAX_VALUE && !leg.hopeless()) {
                return leg;
            }
        }
        if (chaining.get() - moved < REGRAB_STALLED * config.threads * 1.0e9) {
            return null;
        }
        Leg best = null;
        double value = Double.POSITIVE_INFINITY;
        for (Leg leg : expired) {
            int asked = regrabbed.getOrDefault(key(leg.from, leg.to), 0);
            double cost = leg.from.tick + leg.hoped + leg.to.left + REGRAB_AGAIN * asked;
            boolean waits = asked >= MOST_REGRABS || POOR_ONCE && !config.plain && poor(leg.from);
            for (Leg other : regrabs) {
                waits |= other.busy && other.from.node == leg.from.node && cell(other.to).equals(cell(leg.to));
            }
            if (!waits && cost < value && !leg.hopeless()) {
                best = leg;
                value = cost;
            }
        }
        if (best == null) {
            return null;
        }
        Leg beside = GRAB_SIBLINGS ? unlooked(best) : null;
        if (beside != null) {
            note("instead of " + map.name(best.to) + " again " + map.name(beside.from.node) + " at " + beside.from.tick + " to " + map.name(beside.to));
            return beside;
        }
        expired.remove(best);
        regrabbed.merge(key(best.from, best.to), 1, Integer::sum);
        best.regrabbed++;
        best.grabNanos = Math.max(GRAB_NANOS << best.regrabbed, best.lasting ? HOLD_NANOS : 0L);
        best.slippedAt = 0L;
        best.nanos = 0L;
        best.gripped = 0L;
        best.work = 0L;
        best.done = false;
        legs.add(best);
        regrabs.add(best);
        note("again " + map.name(best.from.node) + " at " + best.from.tick + " to " + map.name(best.to));
        return best;
    }

    private boolean doors(Leg leg) {
        PlanTimed timed = map.map.timed;
        if (!DOOR_BLAME || timed == null) {
            return false;
        }
        FastPlayer p = leg.from.player;
        RouteChainMap.Node to = leg.to;
        AABB near = new AABB(new Vec3dCore(Math.min(p.posX, to.x) - DOOR_NEAR, Math.min(p.posY, to.height) - DOOR_NEAR, Math.min(p.posZ, to.z) - DOOR_NEAR),
                new Vec3dCore(Math.max(p.posX, to.x) + DOOR_NEAR, Math.max(p.posY, to.height) + DOOR_NEAR, Math.max(p.posZ, to.z) + DOOR_NEAR));
        return !timed.changes(-1, Integer.MAX_VALUE, near).isEmpty();
    }

    private static AABB around(FastPlayer p, RouteChainMap.Node to) {
        return new AABB(new Vec3dCore(Math.min(p.posX, to.x) - WAIT_NEAR, Math.min(p.posY, to.height) - WAIT_NEAR, Math.min(p.posZ, to.z) - WAIT_NEAR),
                new Vec3dCore(Math.max(p.posX, to.x) + WAIT_NEAR, Math.max(p.posY, to.height) + WAIT_NEAR, Math.max(p.posZ, to.z) + WAIT_NEAR));
    }

    private boolean altered(Leg leg) {
        PlanTimed timed = map.map.timed;
        int now = begins + leg.from.tick;
        List<Integer> changes = timed == null ? Collections.<Integer>emptyList() : timed.changes(now, Math.min(timeline.length, now + ALTERED), around(leg.from.player, leg.to));
        if (!changes.isEmpty()) {
            note("altered at " + changes + " " + map.name(leg.from.node) + " to " + map.name(leg.to));
        }
        return !changes.isEmpty();
    }

    private static final int ALTERED = 80;

    private boolean changes(Leg leg) {
        PlanTimed timed = map.map.timed;
        return timed != null && !timed.changes(0, timeline.length, around(leg.from.player, leg.to)).isEmpty();
    }

    private boolean waits(Leg leg) {
        PlanTimed timed = map.map.timed;
        FastPlayer p = leg.from.player;
        if (!WAITS || timed == null || !p.onGround || leg.from.node.bounce > 0.0) {
            return false;
        }
        int now = begins + leg.from.tick;
        boolean out = false;
        for (int change : timed.changes(now, now + MOST_WAIT, around(p, leg.to))) {
            for (int at : new int[]{change - leg.hoped - RUN_UP, change - leg.hoped, change}) {
                out |= at - now >= LEAST_WAIT && (waited.contains(waiting(leg.from, at)) || waited(leg.from, at - now));
            }
        }
        return out;
    }

    private List<Object> waiting(Stop from, int at) {
        return Arrays.<Object>asList(from.node, at);
    }

    synchronized Stop pause(Stop from, int ticks) {
        return waited(from, ticks) ? stops.get(stops.size() - 1) : null;
    }

    private boolean waited(Stop from, int ticks) {
        FastPlayer p = from.player.copy();
        Movement189 movement = Movement189.on(worldAt(from.tick));
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        Arrays.fill(keys, 0, ticks - 1, FastMovement.SNEAK);
        Arrays.fill(yaws, p.yaw);
        for (int i = 0; i < ticks; i++) {
            movement.world(worldAt(from.tick + i));
            movement.tick(p, keys[i]);
            if (!p.onGround || p.posY != from.player.posY) {
                return false;
            }
        }
        waited.add(waiting(from, begins + from.tick + ticks));
        Stop stop = new Stop(from, p, keys, yaws, from.node);
        stop.rest = stop.tick;
        stop.paused = PAUSES ? stop.tick : 0;
        stop.node.stops.add(stop);
        stops.add(stop);
        return true;
    }

    private void tidy() {
        List<Leg> open = new ArrayList<Leg>();
        for (Leg leg : legs) {
            if (leg.opened && !leg.busy) {
                if (leg.hopeless()) {
                    leg.close();
                } else if (!leg.stays || config.crowded.getAsBoolean()) {
                    open.add(leg);
                }
            }
        }
        boolean crowded = config.crowded.getAsBoolean();
        int spare = crowded ? 0 : settled() ? config.openWhenFound : config.open;
        int most = spare + (first == null || result.found() ? config.threads : 1 + config.threads / first.size());
        while (open.size() > most) {
            Leg worst = open.get(0);
            for (Leg leg : open) {
                worst = leg.kept() < worst.kept() || leg.kept() == worst.kept() && leg.rank() > worst.rank() ? leg : worst;
            }
            worst.close();
            closed++;
            open.remove(worst);
        }
    }

    private void furthers(Leg leg, int by) {
        if (leg.further && leg.to != null) {
            leg.pair = by > 0 ? key(leg.from, leg.to) : leg.pair;
            furthering.merge(leg.pair, by, Integer::sum);
        }
    }

    private void climb(Stop from) {
        Map<List<Object>, Rung> rungs = new HashMap<List<Object>, Rung>();
        double top = top(from);
        for (RouteChainMap.Hop hop : from.node.hops.values()) {
            if (hop.to.stands() || Math.floor(hop.to.height) <= top) {
                rung(rungs, from, hop, 0, from.node.stands() ? from.node.height : Double.NaN, null);
            }
            if (hop.to.stands() && hop.to.height <= top && hop.to != from.node && !map.slow(from.node, hop.to) && !(VIAS && !settled() && (map.map.surfaces[hop.to.surface].bouncy || !hop.to.stops.isEmpty()))) {
                for (RouteChainMap.Hop next : hop.to.hops.values()) {
                    rung(rungs, from, next, hop.ticks, hop.to.height, hop.to);
                }
            }
        }
        List<Rung> best = new ArrayList<Rung>(rungs.values());
        best.sort((a, b) -> Double.compare(a.ticks + a.node.left, b.ticks + b.node.left));
        Stop start = aloft(from);
        for (Rung rung : best.subList(0, Math.min(MOST_GRABS, best.size()))) {
            if (from.grabbed.add(cell(rung.node))) {
                Leg leg = new Leg(start, rung.node, from.tick - start.tick + rung.ticks, RouteChainGrab.above(rung.floor - Math.floor(rung.node.height)) ? HIGH_GRAB : 1.0);
                leg.grabs = true;
                leg.grabNanos = GRAB_NANOS >> Math.min(GRAB_FADES, missed.getOrDefault(missed(from, rung.node), 0));
                leg.floor = rung.floor;
                leg.via = VIAS ? rung.via : null;
                legs.add(leg);
            }
        }
    }

    private double top(Stop stop) {
        if (!TOPS || stop.node.bounce <= PlanReach.BOUNCE) {
            return Double.POSITIVE_INFINITY;
        }
        double top = stop.node.height;
        for (double up = Math.max(stop.player.motionY, JUMP_UP + JUMP_BOOST * stop.player.jumpBoost); up > 0.0; up = (up - MovementRules.GRAVITY) * MovementRules.FALL_DRAG) {
            top += up;
        }
        return top;
    }

    private Stop aloft(Stop stop) {
        if (stop.before == null || stop.node.bounce <= PlanReach.BOUNCE || poor(stop)) {
            return stop;
        }
        FastWorld[] worlds = timeline == null ? new FastWorld[]{world} : later(stop.before.tick);
        Movement189 movement = Movement189.on(worlds[0]);
        FastPlayer p = stop.before.player.copy();
        FastPlayer left = null;
        int ticks = 0;
        boolean wet = false;
        for (int i = 0; i < stop.keys.length; i++) {
            p.yaw = stop.yaws[i];
            movement.world(worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, stop.keys[i]);
            wet |= p.inWater;
            left = p.inWater ? null : left == null ? p.copy() : left;
            ticks = p.inWater ? i + 2 : ticks;
        }
        if (!wet || left == null || left.onGround || ticks >= stop.keys.length) {
            return stop;
        }
        Stop out = new Stop(stop.before, left, Arrays.copyOf(stop.keys, ticks), Arrays.copyOf(stop.yaws, ticks), stop.node);
        out.crowd = stop.crowd;
        out.aloft = true;
        return out;
    }

    private void rung(Map<List<Object>, Rung> rungs, Stop from, RouteChainMap.Hop hop, int before, double floor, RouteChainMap.Node via) {
        if (!hop.to.stands() && hop.to.ladder != from.node.ladder && hop.to.left < from.node.left + GRAB_LOOSE) {
            Rung rung = new Rung(hop.to, before + hop.ticks, floor, via);
            rungs.merge(cell(hop.to), rung, (a, b) -> a.ticks <= b.ticks ? a : b);
        }
    }

    private boolean climbing(Leg leg) {
        List<Object> key = missed(leg.from, leg.to);
        for (Leg other : legs) {
            if (other != leg && other.busy && other.grabs && other.from.node == leg.from.node && key.equals(missed(other.from, other.to))) {
                return true;
            }
        }
        return false;
    }

    private boolean looked(Leg leg) {
        List<Object> key = missed(leg.from, leg.to);
        if (missed.getOrDefault(key, 0) > 0) {
            return true;
        }
        for (Leg other : legs) {
            if (other != leg && other.grabs && (other.busy || other.nanos > GRAB_LOOK_NANOS) && key.equals(missed(other.from, other.to))) {
                return true;
            }
        }
        return false;
    }

    private List<Object> missed(Stop from, RouteChainMap.Node rung) {
        return Arrays.<Object>asList(cell(rung), from.paused, MISSED_BY_PLACE ? place(from.node) : null);
    }

    private RouteChainMap.Node rung(RouteChainMap.Node wanted, FastPlayer p) {
        double height = p.posY + p.motionY;
        if (Math.floor(height) == Math.floor(wanted.height)) {
            return wanted;
        }
        RouteChainMap.Node best = wanted;
        for (RouteChainMap.Node node : map.nodes) {
            if (!node.stands() && node.ladder >= 0 && node.left < Double.POSITIVE_INFINITY && column(node).equals(column(wanted)) && Math.abs(node.height - height) < Math.abs(best.height - height)) {
                best = node;
            }
        }
        return best;
    }

    private List<Object> cell(RouteChainMap.Node rung) {
        PlanLadder ladder = map.map.ladders[rung.ladder];
        return Arrays.<Object>asList(ladder.x, (int) Math.floor(rung.height), ladder.z);
    }

    private static final class Rung {
        final RouteChainMap.Node node;
        final int ticks;
        final double floor;
        final RouteChainMap.Node via;

        Rung(RouteChainMap.Node node, int ticks, double floor, RouteChainMap.Node via) {
            this.via = via;
            this.node = node;
            this.ticks = ticks;
            this.floor = floor;
        }
    }

    private synchronized Leg caught(Leg leg, FastPlayer p) {
        PlanLadder ladder = map.map.ladders[leg.to.ladder];
        List<Object> cell = Arrays.<Object>asList(ladder.x, (int) Math.floor(p.posY + p.motionY), ladder.z);
        for (Leg other : legs) {
            if (other.grabs && other.from == leg.from && cell(other.to).equals(cell)) {
                return other;
            }
        }
        return leg;
    }

    private synchronized void grabbed(Leg leg, FastPlayer p, int[] keys, float[] yaws) {
        leg.gained(keys.length);
        Stop stop = new Stop(leg.from, p, keys, yaws, COLUMN_REACHES ? rung(leg.to, p) : leg.to);
        for (Stop other : stop.node.stops) {
            boolean quicker = SWIFT > 0.0 && Far.of(p.motionX, p.motionZ) > Far.of(other.player.motionX, other.player.motionZ) + SWIFT;
            if (!quicker && other.tick <= stop.tick && Far.of(other.player.posX - p.posX, other.player.posZ - p.posZ) < GRIP && Math.abs(other.player.posY - p.posY) < GRIP) {
                return;
            }
        }
        if (guesses()) {
            guess(stop);
        }
        learned(leg, stop);
        stop.node.stops.add(stop);
        stops.add(stop);
        rushes(stop);
        result.windows++;
        note(String.format(Locale.ROOT, "%s at %d grabs %s at %d after %.1f s (%.2f %.2f %.2f, %.2f %.2f)%s", map.name(leg.from.node), leg.from.tick, map.name(stop.node), stop.tick, leg.nanos / 1.0e9, p.posX, p.posY, p.posZ, p.motionX, p.motionZ, leg.spot == null ? "" : " AIMED"));
        follow(stop);
        notifyAll();
    }

    private void further(Leg failed) {
        Stop at = failed.from;
        if (at.before == null || !at.node.stands() || config.rushes && at.before.node.part == at.node.part || at.node.further.merge(Arrays.<Object>asList(at.before, failed.to), 1, Integer::sum) > MOST_FURTHER) {
            return;
        }
        AABB all = map.place(at.node);
        AABB there = map.place(failed.to);
        double byX = middle(there.min.x, there.max.x) - middle(all.min.x, all.max.x);
        double byZ = middle(there.min.z, there.max.z) - middle(all.min.z, all.max.z);
        boolean alongX = Math.abs(byX) > Math.abs(byZ);
        double side = Math.signum(alongX ? byX : byZ);
        double edge = alongX ? side > 0.0 ? all.max.x : all.min.x : side > 0.0 ? all.max.z : all.min.z;
        double most = Double.NEGATIVE_INFINITY;
        for (Stop stop : at.node.stops) {
            most = Math.max(most, side * (alongX ? stop.player.posX : stop.player.posZ));
        }
        double room = side * edge - most;
        if (room < config.room) {
            return;
        }
        double from = side * (most + config.closer * room);
        AABB region = new AABB(new Vec3dCore(alongX && side > 0.0 ? from : all.min.x, all.min.y, !alongX && side > 0.0 ? from : all.min.z),
                new Vec3dCore(alongX && side < 0.0 ? from : all.max.x, all.max.y, !alongX && side < 0.0 ? from : all.max.z));
        legs.add(new Leg(at.before, at.node, at.keys.length, 1.0, region));
    }

    private void spread(Leg failed) {
        Stop at = failed.from;
        RouteChainMap.Node node = at.node;
        if (at.before == null || at.aloft) {
            return;
        }
        if (!node.stands()) {
            if (node.ladder >= 0) {
                catches(at);
            }
            return;
        }
        List<Object> key = Arrays.<Object>asList(at.before.node, node);
        List<double[]> had = spreads.computeIfAbsent(key, k -> new ArrayList<double[]>());
        if (had.size() >= MOST_SPREAD) {
            return;
        }
        AABB all = map.place(node);
        double[] best = null;
        double most = SPREAD_NEAR;
        for (double x = Math.max(all.min.x, at.player.posX - SPREAD_FAR); x <= Math.min(all.max.x, at.player.posX + SPREAD_FAR); x += SPREAD_STEP) {
            for (double z = Math.max(all.min.z, at.player.posZ - SPREAD_FAR); z <= Math.min(all.max.z, at.player.posZ + SPREAD_FAR); z += SPREAD_STEP) {
                double near = apart(node, had, x, z);
                if (near > most) {
                    most = near;
                    best = new double[]{x, z};
                }
            }
        }
        if (best == null) {
            return;
        }
        had.add(best);
        AABB region = new AABB(new Vec3dCore(Math.max(all.min.x, best[0] - SPREAD_HALF), all.min.y, Math.max(all.min.z, best[1] - SPREAD_HALF)),
                new Vec3dCore(Math.min(all.max.x, best[0] + SPREAD_HALF), all.max.y, Math.min(all.max.z, best[1] + SPREAD_HALF)));
        legs.add(new Leg(at.before, node, at.keys.length, 1.0, region));
    }

    private void catches(Stop at) {
        double floor = at.before.node.stands() ? at.before.node.height : Double.NaN;
        for (Leg leg : legs) {
            floor = leg.grabs && leg.from == at.before && leg.to == at.node ? leg.floor : floor;
        }
        List<double[]> had = spreads.computeIfAbsent(Arrays.<Object>asList(at.before.node, cell(at.node)), k -> new ArrayList<double[]>());
        if (!CATCHES || Double.isNaN(floor) || had.size() >= MOST_CATCHES) {
            return;
        }
        PlanLadder ladder = map.map.ladders[at.node.ladder];
        double[] best = null;
        double most = SPREAD_NEAR;
        for (int i = 0; i < 4; i++) {
            double[] spot = {RouteChainGrab.QUARTER * (i % 2 == 0 ? 1 : 3), RouteChainGrab.QUARTER * (i < 2 ? 1 : 3)};
            double near = apart(at.node, had, ladder.x + spot[0], ladder.z + spot[1]);
            if (near > most) {
                most = near;
                best = spot;
            }
        }
        if (best == null) {
            return;
        }
        had.add(new double[]{ladder.x + best[0], ladder.z + best[1]});
        Leg leg = new Leg(at.before, at.node, at.keys.length, 1.0);
        leg.grabs = true;
        leg.climbed = true;
        leg.grabNanos = GRAB_RUN_NANOS;
        leg.floor = floor;
        leg.spot = best;
        legs.add(leg);
    }

    private static double apart(RouteChainMap.Node node, List<double[]> had, double x, double z) {
        double near = Double.POSITIVE_INFINITY;
        for (Stop stop : node.stops) {
            near = Math.min(near, Far.of(stop.player.posX - x, stop.player.posZ - z));
        }
        for (double[] point : had) {
            near = Math.min(near, Far.of(point[0] - x, point[1] - z));
        }
        return near;
    }

    private final Map<List<Object>, Integer> unsolved = new ConcurrentHashMap<List<Object>, Integer>();
    private final AtomicLong solving = new AtomicLong();

    private static boolean solid(Stop at) {
        return at != null && at.player.onGround && at.node.stands() && at.node.bounce == 0.0;
    }

    private final Map<List<Object>, Integer> sped = new HashMap<List<Object>, Integer>();

    private void joint(Leg failed) {
        Stop at = failed.from;
        int ticks = failed.hoped;
        while (failed.swims && at.before != null && at.before.before != null && ticks - failed.hoped + at.keys.length < RouteChainSwim.RUN_UP) {
            ticks += at.keys.length;
            at = at.before;
        }
        while (at.before != null && ticks + at.keys.length <= JOINT_TICKS) {
            ticks += at.keys.length;
            at = at.before;
            Set<RouteChainMap.Node> tried = failed.bathes ? at.bathed : at.tried;
            if (!tried.contains(failed.to)) {
                if (joints.merge(key(at, failed.to), 1, Integer::sum) <= MOST_JOINT) {
                    tried.add(failed.to);
                    Leg leg = new Leg(at, failed.to, ticks, 1.0);
                    leg.joint = true;
                    leg.between = at == failed.from.before ? failed.from.node : null;
                    leg.swims = failed.swims;
                    leg.bathes = failed.bathes;
                    leg.second = failed.second;
                    legs.add(leg);
                }
                return;
            }
            if (failed.swims) {
                return;
            }
        }
    }

    private static double middle(double low, double high) {
        return 0.5 * (low + high);
    }

    private void wasted(Leg leg, long work) {
        RouteChainMap.Hop hop = leg.from.node.hops.get(leg.to);
        if (hop != null && !poor(leg.from) && (work == 0L || !doors(leg))) {
            hop.wasted = config.waste * Math.sqrt((double) work / config.stretch);
            map.aim(goal.region());
        }
    }

    private synchronized void spent(Leg leg) {
        String kind = leg.looks ? "look" : leg.mends ? "mend" : leg.runs ? leg.warm ? "warm run" : leg.tries > MOST_RUNS ? "rerun" : "run" : leg.grabs ? "grab" : leg.swims ? "swim" : leg.further ? "further" : leg.joint ? "joint" : leg.follows ? "follow" : "plan";
        double[] sum = spent.computeIfAbsent(kind, key -> new double[4]);
        sum[0]++;
        sum[1] += leg.nanos / 1.0e9;
        sum[2] += leg.landed < Integer.MAX_VALUE ? 1.0 : 0.0;
        sum[3] += leg.landed < Integer.MAX_VALUE ? 0.0 : leg.nanos / 1.0e9;
    }

    private void costs() {
        note(String.format(Locale.ROOT, "COST solves %.1f s", solving.get() / 1.0e9));
        for (Leg leg : legs) {
            spent(leg);
        }
        for (Map.Entry<String, double[]> sum : spent.entrySet()) {
            double[] v = sum.getValue();
            note(String.format(Locale.ROOT, "COST %s: %.0f pieces, %.1f s, %.0f landed, %.1f s for nothing", sum.getKey(), v[0], v[1], v[2], v[3]));
        }
    }

    private void note(Leg leg, String what) {
        note(String.format(Locale.ROOT, "%s%s %s at %d to %s (first possible %d): %s in %.1f s, %.1fM", what, leg.further ? " further" : leg.grabs ? " grab" : (leg.joint ? " joint" : "") + (leg.swims ? " swim" : ""), map.name(leg.from.node), leg.from.tick, map.name(leg.to),
                leg.least, leg.quickest() < Integer.MAX_VALUE ? leg.quickest() + (leg.landed == Integer.MAX_VALUE ? " ticks too late" : " ticks") : "none", leg.nanos / 1.0e9, leg.work / 1.0e6) + (leg.led > 0L ? String.format(Locale.ROOT, " led %.1f s", leg.led / 1.0e9) : "") + (what.equals("left") && leg.to != null && stuck() ? String.format(Locale.ROOT, " front %.0f to %.0f%s%s%s", front(leg.from.node), front(leg.to), leads(leg) ? " leads" : "", leg.waits() ? " waits" : "", leg.hopeless() ? String.format(Locale.ROOT, " hopeless%s%s%s by %.0f", leg.beyond() ? " beyond" : "", late(leg.from) ? " late" : "", leg.via != null ? " via " + map.name(leg.via) : "", leg.to.latest - begins) : "") : "") + (leg.told.length() == 0 ? "" : " turns" + leg.told));
    }

    private synchronized void note(String text) {
        note.append(String.format(Locale.ROOT, "%n %6.1f s %s", (System.nanoTime() - began) / 1.0e9, text));
    }

    Landing springy(RouteChainMap.Node from, RouteChainMap.Node to) {
        return springy(map, from, to);
    }

    static Landing springy(RouteChainMap map, RouteChainMap.Node from, RouteChainMap.Node to) {
        AABB pad = map.whole(to);
        double fall = map.fall(to, from);
        if (fall == 0.0) {
            return new Landing(pad);
        }
        if (pad.max.x - pad.min.x < SPRING || pad.max.z - pad.min.z < SPRING) {
            return new Landing(pad, fall, 0.0, map.beyond(to, from));
        }
        return new Landing(new AABB(new Vec3dCore(pad.min.x + SIDE, pad.min.y, pad.min.z + SIDE), new Vec3dCore(pad.max.x - SIDE, pad.max.y, pad.max.z - SIDE)), fall, SIDE, map.beyond(to, from));
    }

    static final class Landing implements RouteGoal {
        private final AABB region;
        final double fall;
        final double rim;
        final List<double[]> beyond;

        Landing(AABB region) {
            this(region, 0.0, 0.0, Collections.<double[]>emptyList());
        }

        Landing(AABB region, double fall, double rim, List<double[]> beyond) {
            this.region = region;
            this.fall = fall;
            this.rim = rim;
            this.beyond = beyond;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && Math.abs(probe.position.y - region.min.y) < 1.0e-3 && probe.position.x >= region.min.x && probe.position.x <= region.max.x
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
}

package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.fastsim.Sines;
import de.legoshi.parkourcalc.core.fastsim.PressedBlocks;
import de.legoshi.parkourcalc.core.fastsim.SimTrace;
import de.legoshi.parkourcalc.core.fastsim.ExactLane;
import de.legoshi.parkourcalc.core.fastsim.ExactMemory;
import de.legoshi.parkourcalc.core.fastsim.ExactVerdict;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.routesearch.CalmerLength;
import de.legoshi.parkourcalc.core.routesearch.HopSearch;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.BlockGrid;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteGoalShut;
import de.legoshi.parkourcalc.core.routesearch.RouteCompressor;
import de.legoshi.parkourcalc.core.routesearch.RouteFewTurns;
import de.legoshi.parkourcalc.core.routesearch.RouteEngine;
import de.legoshi.parkourcalc.core.routesearch.RouteLander;
import de.legoshi.parkourcalc.core.routesearch.RouteMemory;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RowsPlan;
import de.legoshi.parkourcalc.core.routesearch.DistanceField;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.routesearch.RouteShortener;
import de.legoshi.parkourcalc.core.routesearch.RouteWarmup;
import de.legoshi.parkourcalc.core.routesearch.StagedRoute;
import de.legoshi.parkourcalc.core.routesearch.PlanLoose;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteAhead;
import de.legoshi.parkourcalc.core.routesearch.RouteBound;
import de.legoshi.parkourcalc.core.routesearch.TailSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSmoothing;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

public final class RouteSearchController {

    public enum Phase { IDLE, RUNNING, FOUND, FAILED }

    public enum Mode { ROUTE, SHORTEN }

    private static final double KEPT_QUIET_SECONDS = 4.0;
    private static final double KEPT_QUIET_SHARE = 2.0;
    private static final long REFUSED_NANOS = 3_000_000_000L;
    private static final int FIELD_MARGIN = 16;
    private static final int FIELD_BELOW = 24;
    private static final long UNLOOP_NANOS = 3_000_000_000L;
    private static final long LANDER_SLICE_NANOS = 200_000_000L;
    private static final long FIRST_SLICE_NANOS = Math.max(1L, Long.getLong("pkc.route.firstSliceMs", 25L)) * 1_000_000L;
    private static final int LANDER_THREADS_SET = Integer.getInteger("pkc.route.landerThreads", 0);
    private static final int FRONT_BEAM_WORKERS = Integer.getInteger("pkc.route.frontBeamWorkers", 0);
    private static final boolean FRONT_WIDE_LANE = Boolean.getBoolean("pkc.route.frontWideLane");
    private static final int FRONT_TWO_FROM = Integer.getInteger("pkc.route.frontTwoFrom", 8);
    private static final boolean RETRY_CAP_INSIDE = !"false".equals(System.getProperty("pkc.route.retryCapInside"));
    private static final int LANDER_THREADS = 3;
    private static final int PROBE_LANDERS = 2;
    private static final int WAVE_LANE_THREADS = 16;
    private static final int NARROW_BEAM = 1000;
    private static final int STAGED_LANDERS = 2;
    private static final long STAGED_BESIDE_SIMS = (long) (Double.parseDouble(System.getProperty("pkc.route.stagedBesideSims", "30")) * 1e6);
    private static final long STAGED_BESIDE_DELAY_NANOS = Long.getLong("pkc.route.stagedBesideDelayMs", 2000L) * 1_000_000L;
    private static final boolean STAGED_STAYS = Boolean.getBoolean("pkc.route.stagedStays");
    private static final int STAGED_RETRY_ROWS = Integer.getInteger("pkc.route.stagedRetryRows", 4);
    private static final int STAGED_RETRY_LEAD = Integer.getInteger("pkc.route.stagedRetryLead", 4);
    private static final long STAGED_RETRY_QUICK_SIMS = (long) (Double.parseDouble(System.getProperty("pkc.route.stagedRetryQuickSims", "3")) * 1e6);
    private static final long STAGED_RETRY_SIMS = (long) (Double.parseDouble(System.getProperty("pkc.route.stagedRetrySims", "15")) * 1e6);
    private static final int STAGED_SHARE = Math.max(1, Integer.getInteger("pkc.route.stagedShare", 2));
    private static final long PROBE_MAX_ROW_NANOS = 64_000_000_000L;
    private static final long PROBE_FIRST_PASS_NANOS = 2_000_000_000L;
    private static final int MEMBER_LANE_THREADS = 10;
    private static final long LANE_POLL_MILLIS = 50L;
    private static final long FEED_POLL_MILLIS = 15L;
    private static final double PROBE_WAITS = Double.parseDouble(System.getProperty("pkc.route.probeWaits", "0.4"));
    private static final long PROBE_MOST_NANOS = Long.getLong("pkc.route.probeMostMs", 2500L) * 1_000_000L;
    private static final long PROBE_GRACE_NANOS = Long.getLong("pkc.route.probeGraceMs", 250L) * 1_000_000L;
    private static final long FRONT_HOP_SIMS = Long.getLong("pkc.route.frontHopSims", 1_000_000L);
    private static final String FRONT_BEAMS = System.getProperty("pkc.route.frontBeams", "100:1000000:10,300:4500000:10,1000:10000000:1000,8000:90000000:1000");
    private static final long FRONT_HOP_NANOS = 20_000_000_000L;
    private static final long FRONT_HOP_LAND_NANOS = 150_000_000L;
    private static final long SPLICE_NANOS = Long.getLong("pkc.route.spliceMs", 12000L) * 1_000_000L;
    private static final long IMPROVE_NANOS = Long.getLong("pkc.route.improveMs", 16000L) * 1_000_000L;
    private static final long BASIN_NANOS = Long.getLong("pkc.route.basinMs", 5000L) * 1_000_000L;
    private static final int BASIN_EXTRAS = Integer.getInteger("pkc.route.basinExtras", 2);
    private static final long LATE_NANOS = Long.getLong("pkc.route.lateMs", 3000L) * 1_000_000L;
    private static final int RIVALS = Integer.getInteger("pkc.route.rivals", 6);
    private static final int RIVAL_POOL = 24;
    private static final double RIVAL_APART = 0.05;
    private static final double SAME_WORTH = 1.0e-3;
    private static final long QUIET_NANOS = Long.getLong("pkc.route.quietMs", 5000L) * 1_000_000L;
    private static final long PLAN_QUIET_NANOS = Long.getLong("pkc.route.planQuietMs", 10000L) * 1_000_000L;
    private static final long PAIRS_QUIET_NANOS = Long.getLong("pkc.route.pairsQuietMs", 30000L) * 1_000_000L;
    private static final boolean EARLY_END = !"false".equals(System.getProperty("pkc.route.earlyEnd"));
    private static final double EARLY_LEAST_SECONDS = Double.parseDouble(System.getProperty("pkc.route.earlyLeast", "1.5"));
    private static final double EARLY_PER_SECOND = Double.parseDouble(System.getProperty("pkc.route.earlyPerSecond", "2.0"));
    private static final double EARLY_MOST_SECONDS = Double.parseDouble(System.getProperty("pkc.route.earlyMost", "8.0"));
    private static final long EARLY_QUIET_NANOS = Long.getLong("pkc.route.earlyQuietMs", 5000L) * 1_000_000L;
    private static final long SWAP_QUIET_NANOS = Long.getLong("pkc.route.swapQuietMs", 10000L) * 1_000_000L;
    private static final int CALM_TAKES_LONG = 100;
    private static final boolean CHAIN_ALONE = !"false".equals(System.getProperty("pkc.route.chainAlone"));
    private static final long LONG_QUIET_NANOS = Long.getLong("pkc.route.longQuietMs", 20000L) * 1_000_000L;
    private static final double LONG_CORE_SECONDS = Double.parseDouble(System.getProperty("pkc.route.longCoreSeconds", "480"));
    private static final double LONG_SPENT_SECONDS = Double.parseDouble(System.getProperty("pkc.route.longSpentSeconds", "100"));
    private static final double SHUT_PATIENCE = Double.parseDouble(System.getProperty("pkc.route.shutPatience", "3"));
    private static final double LONG_SPENT_SHARE = Double.parseDouble(System.getProperty("pkc.route.longSpentShare", "0.2"));
    private static final double LONG_LAP_SHARE = Double.parseDouble(System.getProperty("pkc.route.longLapShare", "1.5"));
    private static final long EBB_NANOS = Long.getLong("pkc.route.ebbMs", 3000L) * 1_000_000L;
    private static final double EBB_SHARE = Double.parseDouble(System.getProperty("pkc.route.ebbShare", "0.3"));
    private static final int EBB_LIMIT = Integer.getInteger("pkc.route.ebbLimit", 2);
    private static final String[] EBB_RESTS = System.getProperty("pkc.route.ebbRests", "swap-lane,splice-lane,window-lane,squeeze-lane,mix-lane,engine-beside").split(",");
    private static final long SPENT_QUIET_NANOS = Long.getLong("pkc.route.spentQuietMs", 8000L) * 1_000_000L;
    private static final long SPENT_LAP_NANOS = Long.getLong("pkc.route.spentLapMs", 16000L) * 1_000_000L;
    private static final long CHAIN_QUIET_NANOS_PER_TICK = Long.getLong("pkc.route.chainQuietMs", 75L) * 1_000_000L;
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.quietShare", "1.5"));
    private static final boolean RIVAL_FULL = Boolean.getBoolean("pkc.route.rivalFull");
    private static final double RIVAL_FROM = Double.parseDouble(System.getProperty("pkc.route.rivalFrom", "1.0"));
    private static final long RIVAL_NANOS = Long.getLong("pkc.route.rivalMs", 2500L) * 1_000_000L;
    private static final long RETRY_HOP_SIMS = Long.getLong("pkc.route.retryHopSims", 300_000L);
    private static final long RETRY_BEAM_SIMS = Long.getLong("pkc.route.retryBeamSims", 600_000L);
    private static final String TAIL_BEAMS = System.getProperty("pkc.route.tailBeams", "100:1500000,300:4500000");
    private static final int RETRY_TAIL_WIDTH = Integer.getInteger("pkc.route.retryTailWidth", 100);
    private static final long RETRY_TAIL_SIMS = Long.getLong("pkc.route.retryTailSims", 0L);
    private static final long TAIL_POLL_MILLIS = 10L;
    private static final long TAIL_QUIET_PER_STATE = Long.getLong("pkc.route.tailQuiet", 2_000L);
    private static final int TAIL_THREADS = Integer.getInteger("pkc.route.tailThreads", 0);
    private static final int MOST_THREADS = Integer.getInteger("pkc.route.threads", 14);
    private static final int CORES_PER_FREE = 6;
    private static final Map<String, Double> SHARES_ENGINE = shares("pkc.route.sharesEngine", "field:20,snapshot:20,staged:12,staged-retry:12,engine:6,engine-beside:4,calm:4");
    private static final Map<String, Double> SHARES_BEFORE = shares("pkc.route.sharesBefore",
            "field:20,snapshot:20,plan:8,press:8,hop:8,staged:8,staged-retry:8,front-narrow:6,chain:4,search:2,tails:2,lander:2,front-lander:2,front-beam:1,front-retry:1,probe:1,exact:0.5");
    private static final Map<String, Double> SHARES_FAR = shares("pkc.route.sharesFar",
            "field:20,snapshot:20,chain:16,plan:2,press:8,hop:1,staged:2,front-narrow:0.5,search:0.5,tails:0.5,lander:1,front-lander:1,front-beam:0.2,front-retry:0.2,probe:0.5,exact:0.2");
    private static final boolean FAR_WITHOUT_PLAN = !"false".equals(System.getProperty("pkc.route.farWithoutPlan"));
    private static final int FAR_LIMIT = Integer.getInteger("pkc.route.farLimit", 14);
    private static final long FAR_LIMIT_NANOS = Long.getLong("pkc.route.farLimitMs", 20_000L) * 1_000_000L;
    private static final Map<String, Double> SHARES_PRESSED = shares("pkc.route.sharesPressed",
            "press:16,plan:3,exact:2,hop:1,staged:1,front-narrow:0.5,chain:0.5,search:0.5,tails:0.5,front-beam:0.3,front-retry:0.3");
    private static final Map<String, Double> SHARES_AFTER = shares("pkc.route.sharesAfter",
            "calm:20,plan:8,press:8,swap-lane:5,splice-lane:3,window-lane:2,chain:4,unloop:4,squeeze-lane:1,exact:2,front-beam:0.5,front-narrow:0.5,front-retry:0.5,staged:0.5,search:1");
    private static final Map<String, Double> SHARES_QUIET = shares("pkc.route.sharesQuiet",
            "calm:20,plan:6,press:6,swap-lane:5,exact:6,splice-lane:1,window-lane:1,chain:4,squeeze-lane:0.5,front-beam:0.3,front-narrow:0.3,front-retry:0.3,staged:0.3,tails:0.5,search:1");
    private static final Map<String, Double> SHARES_LATE = shares("pkc.route.sharesLate",
            "calm:20,plan:6,press:6,swap-lane:1,exact:6,splice-lane:1,window-lane:1,chain:4,squeeze-lane:0.5,front-beam:0.3,front-narrow:0.3,front-retry:0.3,staged:0.3,tails:0.5,search:1");
    private static final Map<String, Double> SHARES_LONG = shares("pkc.route.sharesLong",
            "chain:10,calm:1,plan:1,swap-lane:0.5,splice-lane:0.5,window-lane:0.5,unloop:1,squeeze-lane:0.3,exact:0.2,front-beam:0.2,front-narrow:0.2,front-retry:0.2,staged:0.3,search:1");
    private static final boolean EXACT_LEADS = !"false".equals(System.getProperty("pkc.route.exactLeads"));
    private static final Map<String, Double> SHARES_LONG_QUIET = shares("pkc.route.sharesLongQuiet",
            "chain:10,calm:1,plan:0.5,swap-lane:0.3,splice-lane:0.3,window-lane:0.3,unloop:1,squeeze-lane:0.3,exact:10,front-beam:0.2,front-narrow:0.2,front-retry:0.2,staged:0.2,search:1");
    private static final double SWAP_OWED = Double.parseDouble(System.getProperty("pkc.route.swapOwed", "5"));
    private static final double SWAP_OWED_WEIGHT = Double.parseDouble(System.getProperty("pkc.route.swapOwedWeight", "8"));
    private static final double SWAP_LEADS = Double.parseDouble(System.getProperty("pkc.route.swapLeadsBy", "4"));
    private static final int SWAP_LATELY = Integer.getInteger("pkc.route.swapLately", 3);
    private static final long WIDE_LATE_NANOS = Long.getLong("pkc.route.wideLateMs", 1500L) * 1_000_000L;
    private static final String SWAP_LANE = "swap-lane";
    private static final long ENGINE_ALONE_NANOS = Long.getLong("pkc.route.engineAloneMs", 3500L) * 1_000_000L;
    private static final long ENGINE_LONG_NANOS = Long.getLong("pkc.route.engineLongMs", manyCores() ? 2000L : 7000L) * 1_000_000L;
    private static final double ENGINE_LEAST_SHARE = 0.6;
    private static final boolean BURST_FROM_JOIN = !"false".equals(System.getProperty("pkc.route.burstFromJoin"));
    private static final long ENGINE_STAGED_NANOS = Long.getLong("pkc.route.engineStagedMs", 700L) * 1_000_000L;
    private static final long ENGINE_OUTDONE_NANOS = Long.getLong("pkc.route.engineOutdoneMs", 5_000L) * 1_000_000L;
    private static final long ENGINE_TIRED_NANOS = Long.getLong("pkc.route.engineTiredMs", 15000L) * 1_000_000L;
    private static final double ENGINE_TIRED_WEIGHT = Double.parseDouble(System.getProperty("pkc.route.engineTiredWeight", "2"));
    private static final long EXACT_SETTLED_NANOS = Long.getLong("pkc.route.exactSettledMs", 10000L) * 1_000_000L;
    private static final long ENGINE_PATIENT_NANOS = Long.getLong("pkc.route.enginePatientMs", 8000L) * 1_000_000L;
    private static final long ENGINE_MIDDLE_NANOS = Long.getLong("pkc.route.engineMiddleMs", 8000L) * 1_000_000L;
    private static final long ENGINE_RETRY_NANOS = Long.getLong("pkc.route.engineRetryMs", 400L) * 1_000_000L;
    private static final double ENGINE_CATCH_UP = Double.parseDouble(System.getProperty("pkc.route.engineCatchUp", "1.3"));
    private static final long ENGINE_CATCH_UP_NANOS = Long.getLong("pkc.route.engineCatchUpMs", 300L) * 1_000_000L;
    private static final long ENGINE_STAGES_NANOS = Long.getLong("pkc.route.engineStagesMs", manyCores() ? 1000L : 5000L) * 1_000_000L;
    private static final long JOINED_QUIET_NANOS = Long.getLong("pkc.route.joinedQuietMs", 4500L) * 1_000_000L;
    private static final double JOINED_QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.joinedQuiet", "0.55"));
    private static final int ENGINE_JOINED_LIMIT = Integer.getInteger("pkc.route.engineJoinedLimit", 4);
    private static final boolean ENGINE_FAR_STAGES = Boolean.getBoolean("pkc.route.engineFarStages");
    private static final boolean ENGINE_EXACT = Boolean.parseBoolean(System.getProperty("pkc.route.engineExact", "true"));
    private static final double ENGINE_EXACT_SECONDS = Double.parseDouble(System.getProperty("pkc.route.engineExactSeconds", "1.5"));
    private static final double ENGINE_EXACT_SHARE = Double.parseDouble(System.getProperty("pkc.route.engineExactShare", "0.5"));
    private static final String EXACT_TASK = "exact";
    private static final boolean ENGINE_LOOKS = RouteEngine.LONG_ON && !"false".equals(System.getProperty("pkc.route.engineLooks"));
    private static final int ENGINE_FAR = Integer.getInteger("pkc.route.engineFar", 90);
    private static final int ENGINE_LATER = Integer.getInteger("pkc.route.engineLater", 90);
    private static final int ENGINE_LIMIT = Integer.getInteger("pkc.route.engineLimit", 4);
    private static final double FEW_PLAN_ALONE = 16.0;
    private static final long FEW_PLAN_ALONE_NANOS = 10_000_000_000L;
    private static final double PLAN_ALONE = Double.parseDouble(System.getProperty("pkc.route.planAlone", "0"));
    private static final long PLAN_ALONE_NANOS = Long.getLong("pkc.route.planAloneMs", 2500L) * 1_000_000L;
    private static final String[] NOBODY = new String[0];
    private static final String[] WAIT_FOR_PLAN = System.getProperty("pkc.route.waitForPlan", "search,staged,staged-retry,front-narrow,front-beam,front-retry,tails,lander,front-lander,probe,exact").split(",");
    private static final String[] WAIT_FOR_EXACT = "engine,engine-beside,plan,press,hop,staged,staged-retry,chain,search,tails,lander,probe,front-narrow,front-beam,front-retry,front-lander,swap-lane,splice-lane,window-lane,squeeze-lane".split(",");
    private static final long JOINED_LAP_NANOS = Long.getLong("pkc.route.joinedLapMs", 3500L) * 1_000_000L;
    private static final int ENGINE_THREADS = Integer.getInteger("pkc.route.engineThreads", 1);
    private static final int ENGINE_LONG_THREADS = Integer.getInteger("pkc.route.engineLongThreads", 1);
    private static final String ENGINE_TASK = "engine";
    private static final String ENGINE_HELPS = "engine-beside";
    private static final String NARROW_FRONT = "100:";
    private static final int LIMIT = limit(Runtime.getRuntime().availableProcessors());
    private static final int SEARCH_LIMIT = LIMIT == 0 ? 0 : Integer.getInteger("pkc.route.searchLimit", Math.max(LIMIT, Math.min(8, Runtime.getRuntime().availableProcessors() - 1)));
    private static final int FIRST_LIMIT = LIMIT == 0 ? 0 : Integer.getInteger("pkc.route.firstLimit", Math.max(SEARCH_LIMIT, burst(Runtime.getRuntime().availableProcessors())));
    private static final long FIRST_LIMIT_NANOS = Long.getLong("pkc.route.firstLimitMs", 5000L) * 1_000_000L;
    private static final long GAINS_COME_NANOS = Long.getLong("pkc.route.gainsComeMs", 300L) * 1_000_000L;
    private static final int LANE_THREADS = Integer.getInteger("pkc.route.laneThreads", 4);
    private static final long SIDE_QUIET_NANOS = Long.getLong("pkc.route.sideQuietMs", 1000L) * 1_000_000L;
    private static final long SIDE_OVER_NANOS = Long.getLong("pkc.route.sideOverMs", 2500L) * 1_000_000L;
    private static final int CALM_LIMIT = Integer.getInteger("pkc.route.calmLimit", 4);
    private static final int LONG_CALM_LIMIT = Integer.getInteger("pkc.route.longCalmLimit", 8);
    private static final int LONG_LIMIT = Integer.getInteger("pkc.route.longLimit", 8);
    private static final int LONG_REST_LIMIT = Integer.getInteger("pkc.route.longRestLimit", 0);
    private static final long LONG_REST_AFTER_NANOS = Long.getLong("pkc.route.longRestAfterMs", 5000L) * 1_000_000L;
    private static final int SMALL_LONG_LIMIT = Integer.getInteger("pkc.route.smallLongLimit", Runtime.getRuntime().availableProcessors());
    private static final int CALM_BESIDE = Integer.getInteger("pkc.route.calmBeside", CALM_LIMIT);
    private static final int PLAN_THREADS = Integer.getInteger("pkc.route.planThreads", 8);
    private static final long PLAN_WORK = Long.getLong("pkc.route.planWork", 30_000_000L);
    private static final long PLAN_WATER_WORK = Long.getLong("pkc.route.planWaterWork", 90_000_000L);
    private static final long PLAN_CREW_WORK = Long.getLong("pkc.route.planCrewWork", 3_000_000L);
    private static final boolean RETRY_PLAN_WAITS = Boolean.getBoolean("pkc.route.retryPlanWaits");
    private static final long CARRIED_NANOS = Long.getLong("pkc.route.carriedMs", 2000L) * 1_000_000L;
    private static final int RETRY_PLAN_SHARE = Integer.getInteger("pkc.route.retryPlanShare", 1);
    private static final boolean READS_BESIDE = !"false".equals(System.getProperty("pkc.route.readsBeside"));
    private static final long CHECK_STEP_NANOS = Integer.getInteger("pkc.route.checkStepUs", 2500) * 1000L;
    private static final int CHECK_STEPS_FROM = Integer.getInteger("pkc.route.checkStepsFrom", 80);
    private static final boolean KEEP_LATER = !"false".equals(System.getProperty("pkc.route.keepLater"));
    private static final boolean JOINS = !"false".equals(System.getProperty("pkc.route.joins"));
    private static final boolean OFFERS = !"false".equals(System.getProperty("pkc.route.offers"));
    private static final long FEWER_NANOS = Long.getLong("pkc.route.fewerMs", 0L) * 1_000_000L;
    private static final String PLAN_TASK = "plan";
    private static final String LOOSE_TASK = "loose";
    private static final String CHAIN_TASK = "chain";
    private static final int LOOSE_THREADS = Integer.getInteger("pkc.route.looseThreads", 0);
    private static final long RETRY_FRONT_SIMS = Long.getLong("pkc.route.retryFrontSims", 8_000_000L);
    private static final long RETRY_SMALL_SIMS = Long.getLong("pkc.route.retrySmallSims", 750_000L);
    private static final long RETRY_SMALL_ROW_NANOS = Long.getLong("pkc.route.retrySmallRowMs", 250L) * 1_000_000L;
    private static final int RETRY_BEAM_WIDTH = Integer.getInteger("pkc.route.retryBeamWidth", 100);
    private static final int NEAR_MISSES = 200;
    private static final double NEAR_MISS_RADIUS = 0.5;
    private static final int UNLOOP_MIN_TICKS = 8;
    private static final long SLICE_NANOS = 40_000_000L;
    private static final boolean PLAN_FIRST = !"false".equals(System.getProperty("pkc.route.planFirst"));
    private static final int GIVE_WAY = Integer.getInteger("pkc.route.giveWay", 3);
    private static final int GIVE_WAY_BELOW = 12;
    private static final long GIVE_WAY_AFTER_NANOS = Long.getLong("pkc.route.giveWayAfterMs", 4000L) * 1_000_000L;
    private static final int GIVE_WAY_SMALL = 8;
    private static final int TURNS = Integer.getInteger("pkc.route.turns", 4);
    private static final long HALF_AFTER_NANOS = Long.getLong("pkc.route.halfAfterMs", 1000L) * 1_000_000L;
    private static final long TURNS_AFTER_NANOS = Long.getLong("pkc.route.turnsAfterMs", 2000L) * 1_000_000L;
    private static final long GIVE_WAY_SMALL_NANOS = Long.getLong("pkc.route.giveWaySmallMs", 0L) * 1_000_000L;
    private static final long STAGED_GIVES_WAY_NANOS = Long.getLong("pkc.route.stagedGivesWayMs", 3000L) * 1_000_000L;
    private static final int[] BEAMS = {300, 1500};
    private static final int FAST_BEAM = 3000;
    private static final int FAST_WIDER = 3;
    private static final long ARCHIVE_BYTES_PER_ENTRY = 700L;
    private static final long ARCHIVE_MOST_BYTES = 600_000_000L;
    private static final long HEAP_POLL_NANOS = 500_000_000L;
    private static final double HEAP_EXACT_SHARE = 0.7;
    private static final long EXACT_QUIET_NANOS = 300_000_000L;
    private static final int EXACT_WARM_TICKS = 8;
    private static final long EXACT_CALM_NANOS = Long.getLong("pkc.route.exactCalmMs", 1_000L) * 1_000_000L;
    private static final double HEAP_SWAP_SHARE = 0.75;
    private static final double HEAP_CHAIN_SHARE = 0.85;
    private static final double HEAP_STOP_SHARE = 0.92;
    private static final int PLAN_NEVER_TICKS = Integer.getInteger("pkc.route.planNeverTicks", 90);
    private static final int FAR_PLAN_TICKS = Integer.getInteger("pkc.route.farPlanTicks", 60);
    private static final long HEAP_SETTLE_NANOS = 3_000_000_000L;
    private static final String HEAP_FULL = "Stopped: the game is almost out of memory";
    private static final int[] FAST_HOLDS = {4, 8};
    private static final double FAST_GROUP_MARGIN = 15.0;
    private static final long SHORTEN_NANOS = 30_000_000_000L;
    private static final long PORTFOLIO_SLICE_NANOS = 15_000_000_000L;
    private static final long PORTFOLIO_TOTAL_NANOS = 60_000_000_000L;
    private static final long STAGED_NANOS = 150_000_000_000L;
    private static final long SHORTEN_STALL_NANOS = Long.getLong("pkc.route.shortenStallMs", 8000L) * 1_000_000L;
    private static final long SHORTEN_STALL_SIMS = Long.getLong("pkc.route.shortenStallSims", 20_000_000L);
    private static final long COMPRESS_NANOS = 15_000_000_000L;
    private static final long COMPRESS_STALL_NANOS = 4_000_000_000L;
    private static final long WAVE_NANOS = 20_000_000_000L;
    private static final double[][] PORTFOLIO = {{0.0, 0.0}, {5.0, 0.0}, {5.0, 0.15}, {10.0, 0.3}};
    private static final double SHORTEN_SPREAD = 0.25;
    private static final int FAST_RANDOM = 0;
    public static final int MAX_TICKS = 1000;
    private static final double HINT_SPAN = 16.0;
    private static final int HINT_DEPTH = 32;
    private static final double BODY_HEIGHT = 1.8;
    private static final long TRIM_NANOS = 40_000_000_000L;
    private static final long LONG_GOES_ON_NANOS = Long.getLong("pkc.route.longGoesOnMs", 240_000L) * 1_000_000L;
    private static final long IMPROVE_AFTER_WAVE_NANOS = 25_000_000_000L;
    private static final long TRIM_STAGE_NANOS = 10_000_000_000L;
    private static final long TRIM_STALL_NANOS = 4_000_000_000L;
    private static final boolean IMPROVE_CALMS = Boolean.getBoolean("pkc.route.improveCalms");
    private static final long TRIM_ROW_NANOS = Long.getLong("pkc.route.trimRowMs", 200L) * 1_000_000L;
    private static final long TRIM_PLAN_NANOS = Long.getLong("pkc.route.trimPlanMs", 15_000L) * 1_000_000L;
    private static final long TRIM_SWAP_NANOS = 3_000_000_000L;
    private static final boolean TRIM_EARLY = !"false".equals(System.getProperty("pkc.route.improveEarly"));
    private static final boolean TRIM_LEAN = !"false".equals(System.getProperty("pkc.route.improveLean"));
    private static final long TRIM_LONG_ROW_NANOS = Long.getLong("pkc.route.trimLongRowMs", 400L) * 1_000_000L;
    private static final long TRIM_LONG_QUIET_NANOS = Long.getLong("pkc.route.trimLongQuietMs", 18_000L) * 1_000_000L;
    private static final double TRIM_REACH = 0.1;
    private static final double TRIM_HEIGHT = 1.0e-6;
    private static final int MOST_AFTER = 1002;
    private static final int RETRY_ROWS = 20;

    private final InputData inputData;
    private final AngleSolverState solverState;
    private final Simulator simulator;
    private final MinecraftAccess mc;
    private final IntFunction<Checkpoint> checkpointAt;
    private final Runnable ensureSimulated;
    private final IntConsumer onUserChange;

    private int endRowId = -1;
    private List<Constraint> joint;
    private boolean startsInAir;
    private volatile boolean endInAir;
    private volatile RouteLander lander;
    private volatile RetryProbe probe;
    private volatile List<InputRow> seedRows;
    private List<InputRow> openingRoute;
    private volatile boolean switchPending;
    private volatile boolean probing;
    private final Object laneLock = new Object();
    private final Object exactLock = new Object();
    private List<InputRow> laneBest;
    private int laneVersion;
    private volatile int laneBestTicks;
    private volatile RouteJointLane mixing;
    private static final boolean STOP_PROVEN = !"false".equals(System.getProperty("pkc.route.stopProven"));
    private volatile RouteBound routeBound;
    private static final boolean EXACT_STOPS = !"false".equals(System.getProperty("pkc.route.exactStops"));
    private static final long EXACT_AFTER_NANOS = Long.getLong("pkc.route.exactAfterMs", 3000L) * 1_000_000L;
    private static final boolean EXACT_PRESSES = ExactLane.WORDS && Boolean.getBoolean("pkc.route.exactPresses");
    private static final int CHECK_THREADS = Integer.getInteger("pkc.route.checkThreads", 1);
    private static final long CHECK_NANOS = Long.getLong("pkc.route.checkMs", RouteEngine.ON ? 1_000L : 5_000L) * 1_000_000L;
    private static final int EXACT_LONGEST = Integer.getInteger("pkc.route.exactLongest", 70);
    private static final long EXACT_NEAR_NANOS = Long.getLong("pkc.route.exactNearMs", 8_000L) * 1_000_000L;
    private static final long EXACT_THIN_NANOS = Long.getLong("pkc.route.exactThinMs", 24_000L) * 1_000_000L;
    private static final long EXACT_FREE_NANOS = Long.getLong("pkc.route.exactFreeMs", 12_000L) * 1_000_000L;
    private static final int EXACT_SETTLED_WIDES = Integer.getInteger("pkc.route.exactSettledWides", 2);
    private static final long EXACT_TAIL_AGAIN_NANOS = Long.getLong("pkc.route.exactTailAgainMs", 1_500L) * 1_000_000L;
    private static final long EXACT_TAIL_NANOS = Long.getLong("pkc.route.exactTailMs", 6_000L) * 1_000_000L;
    private static final boolean EXACT_OTHERS = Boolean.getBoolean("pkc.route.exactOthers");
    private static final int EXACT_THREADS = Integer.getInteger("pkc.route.exactThreads", 0);
    private static final long EXACT_WAIT_NANOS = Long.getLong("pkc.route.exactWaitMs", 5_000L) * 1_000_000L;
    private final ExactMemory exactMemory = new ExactMemory();
    private final ExactMemory exactPressMemory = new ExactMemory();
    private volatile List<InputRow> exactPressed;
    private volatile ExactLane exact;
    private volatile List<InputRow> exactRows;
    private volatile boolean exactClosed;
    private boolean exactChecks;
    private volatile ExactVerdict exactVerdict;
    private volatile String exactNote = "";
    private volatile boolean planCovers;
    private volatile boolean laneStop;
    private volatile RouteSearch racePartner;
    private volatile StagedRoute staged;
    private volatile StagedRoute stagedRetryRun;
    private volatile List<InputRow> stagedRows;
    private volatile String stagedNote = "";
    private volatile String stagedRetryNote = "";
    private volatile int stagedShare;
    private boolean stagedEnabled = !"false".equals(System.getProperty("pkc.route.staged"));
    private boolean probeEarly = Boolean.getBoolean("pkc.route.probeEarly");
    private int depthBand = Integer.getInteger("pkc.route.depthBand", 60);
    private boolean frontEnabled = !"false".equals(System.getProperty("pkc.route.front"));
    private boolean frontTakesWorkers = Boolean.getBoolean("pkc.route.frontTakesWorkers");
    private boolean frontLander = !"false".equals(System.getProperty("pkc.route.frontLander"));
    private volatile RouteLander frontLand;
    private static final long FRONT_LANDER_WAIT_NANOS = 1_500_000_000L;
    private boolean fieldAsync = !"false".equals(System.getProperty("pkc.route.fieldAsync"));
    private boolean spliceLane = !"false".equals(System.getProperty("pkc.route.spliceLane"));
    private boolean compressLane = !"false".equals(System.getProperty("pkc.route.compressLane"));
    private int frontLanes = Integer.getInteger("pkc.route.frontLanes", 0);
    private boolean hopListen = !"false".equals(System.getProperty("pkc.route.hopListen"));
    private boolean hopCarry = !"false".equals(System.getProperty("pkc.route.hopCarry"));
    private boolean improveLane = !"false".equals(System.getProperty("pkc.route.improveLane"));
    private boolean windowLane = !"false".equals(System.getProperty("pkc.route.window"));
    private boolean windowPlain = Boolean.getBoolean("pkc.route.windowPlain");
    private boolean improveSqueeze = !"false".equals(System.getProperty("pkc.route.improveSqueeze"));
    private boolean shortenLate = !"false".equals(System.getProperty("pkc.route.shortenLate"));
    private boolean shortenStream = !"false".equals(System.getProperty("pkc.route.shortenStream"));
    private boolean shortenSpread = Boolean.getBoolean("pkc.route.shortenSpread");
    private boolean retryFront = !"false".equals(System.getProperty("pkc.route.retryFront"));
    private volatile List<InputRow> hopLater;
    private boolean tails = !"false".equals(System.getProperty("pkc.route.tails"));
    private boolean retryPlan = !"false".equals(System.getProperty("pkc.route.retryPlan"));
    private boolean tailCarry = !"false".equals(System.getProperty("pkc.route.tailCarry"));
    private boolean plans = !"false".equals(System.getProperty("pkc.route.plan"));
    private volatile Object tailRun;
    private volatile Object planRun;
    private volatile Object carriedRun;
    private volatile long retryPlanAt;
    private volatile List<InputRow> carriedLead;
    private final java.util.concurrent.atomic.AtomicReference<List<InputRow>> carriedRows =
            new java.util.concurrent.atomic.AtomicReference<List<InputRow>>();
    private volatile boolean tailWarm;
    private volatile WaveRoute unlooping;
    private volatile int unloopTicks;
    private volatile List<InputRow> tailLater;
    private volatile String tailSource = "front tails";
    private final java.util.concurrent.atomic.AtomicInteger tailLanes = new java.util.concurrent.atomic.AtomicInteger();
    private volatile RouteChainLane chainLane;
    private final java.util.concurrent.atomic.AtomicInteger chainLanes = new java.util.concurrent.atomic.AtomicInteger();
    private volatile HopSearch retryHop;
    private volatile int frontCheapLeft;
    private volatile boolean hopKept;
    private volatile long hopFirstSims;
    private volatile String seedSource = "probe";
    private volatile List<InputRow> firstRaw;
    private volatile boolean improvingBasin;
    private volatile long plainSince;
    private volatile boolean improveGained;
    private final List<List<InputRow>> basins = new ArrayList<List<InputRow>>();
    private final List<List<InputRow>> basinsSeen = new ArrayList<List<InputRow>>();
    private final Object frontLock = new Object();
    private volatile Object frontRun;
    private volatile List<InputRow> frontRows;
    private volatile String frontSource = "";
    private volatile String frontNote = "";
    private volatile int frontShare;
    private volatile HopSearch frontHop;
    private final List<RouteSearch> frontSearches = new ArrayList<RouteSearch>();
    private volatile FieldJob fieldJob;
    private volatile WaveRoute splicing;
    private volatile WaveRoute windowing;
    private volatile WaveRoute swapping;
    private volatile boolean trimCovered;
    private volatile boolean trimChained;
    volatile boolean rowsPlan = !"false".equals(System.getProperty("pkc.route.rowsPlan"));
    volatile boolean swapLane = !"false".equals(System.getProperty("pkc.route.swapLane"));
    private List<InputRow> plainBest;
    private int plainVersion;
    private volatile String firstSource = "";
    private boolean membersAfterLander = Boolean.getBoolean("pkc.route.membersAfterLander");
    private boolean probeFirstPass = Boolean.getBoolean("pkc.route.probeFirstPass");
    private long wideStart;
    private boolean raceWidths = !"false".equals(System.getProperty("pkc.route.race"));
    private final java.util.concurrent.atomic.AtomicBoolean warmupCancel = new java.util.concurrent.atomic.AtomicBoolean();
    private long refusedSince;
    private boolean walkedAfterRefusal;
    private boolean refusalNoted;
    private boolean warmupStarted;
    private volatile String warmupNote = "no warm-up";
    private volatile String p0Note = "";

    private static long gcMillis() {
        long sum = 0L;
        for (java.lang.management.GarbageCollectorMXBean b : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
            long t = b.getCollectionTime();
            if (t > 0) sum += t;
        }
        return sum;
    }
    private String probeNote = "";
    private volatile String landerNote = "";
    private Phase phase = Phase.IDLE;
    private int foundTicks;
    private volatile RouteSearch search;
    private volatile boolean portfolioStopped;
    private volatile RouteSearch portfolioMember;
    private volatile long portfolioExpanded;
    private volatile long portfolioNanos;
    private ConstraintGoal goal;
    private DistanceField field;
    private long sliceNanos = SLICE_NANOS;
    private long fieldNanos;
    private Checkpoint searchStart;
    private int searchEnd;
    private int beamStage;
    private long rowsSignature;
    private boolean resultNoted;
    private long resultRows;
    private long failedSignature;
    private boolean takenBack;
    private boolean noFastWorld;
    private boolean refused;
    private int gainTicks;
    private double gainSeconds;
    private PathChoice settledChoice;
    private java.util.function.BooleanSupplier prefersCalmer = () -> false;
    private String failure;
    private long expanded;
    private long elapsedNanos;
    private long baseExpanded;
    private long baseElapsed;
    private int depth;
    private int deepest;
    private volatile PlanSearch planned;
    private List<InputRow> reference = Collections.emptyList();
    private RouteSearch lastSearch;
    private Consumer<RouteSearchConfig> tuning;
    private boolean fastModel = true;
    private int fastBeam = FAST_BEAM;
    private int fastThreads;
    private volatile FastRoute fast;
    private RouteSearch.Patches searchPatches;
    private volatile long shutBelow;
    private volatile Thread worker;
    private volatile Throwable workerError;
    private volatile RouteShortener shortener;
    private volatile List<InputRow> shortened;
    private volatile RouteCompressor compressor;
    private volatile WaveRoute wave;
    private volatile WaveRoute calming;
    private volatile List<InputRow> waveRows;
    private volatile String calmNote = "";
    private volatile String choiceNote = "";
    private volatile int stops;
    private final List<Rival> rivals = new ArrayList<Rival>();
    private boolean runLogPending;
    private boolean spent;
    private boolean heapStopped;
    private volatile boolean chainTooBig;
    private long beamsStoppedAt;
    private volatile boolean beamsTooBig;
    private volatile boolean planTooBig;
    private volatile boolean planNever;
    private double shareAtStart;
    private boolean searchKept;
    private long heapReadAt;
    private java.util.function.DoubleSupplier heapShare = RouteHeap::shareAfterCollection;
    private volatile List<InputRow> wavePlain;
    private volatile long waveStarted;
    private int shortenedFrom;
    private Mode mode = Mode.ROUTE;
    private int trimFirst;
    private int trimLast;
    private int trimFrom;
    private volatile int trimBest;
    private volatile boolean calmsOwn;
    private volatile boolean calmsRest;
    private RouteProbe trimEnd;
    private long trimStarted;
    private volatile long firstFoundNanos;
    private long searchStartedNanos;
    private final StringBuilder stages = new StringBuilder();
    private int insertedAt = -1;
    private volatile int liveTicks;
    private volatile boolean userStopped;
    private volatile String lastGuideNote = "";
    private volatile String laneSource = "";
    private volatile List<InputRow> liveRows;
    private final List<List<InputRow>> refusedRows = new ArrayList<List<InputRow>>();
    private static final long AHEAD_WAIT_NANOS = 300_000_000L;
    private final RouteAhead ahead = new RouteAhead(new RouteMemory());
    private volatile RouteMemory.Request aheadRequest;
    private volatile long aheadSignature;
    private volatile String aheadNote = "";
    private long aheadSince;
    private boolean aheadAsked;
    private static final long AHEAD_ROW_WORK = Long.getLong("pkc.route.aheadRowWork", 5_000_000L);
    private static final String KNOWN = "front ahead";
    private volatile boolean aheadReady;
    private ConstraintGoal aheadGoal;
    private List<Integer> aheadRows;
    private java.util.function.BooleanSupplier busy = () -> false;
    private final RouteEarlierPress earlierPress;
    private boolean freesMiddle;
    private java.util.function.BooleanSupplier pressesButtons = () -> false;
    private IntFunction<Float> pitchAt = row -> 0f;
    private IntFunction<Vec3dCore> placeAt = row -> null;
    private static final double FAR = Double.parseDouble(System.getProperty("pkc.route.helperFarBlocks", "11"));
    private volatile boolean noWorldRead;
    private AfterJob afterJob;
    private RoutePress buttonPress;
    private PressJob pressJob;
    private static final int NOT_YET = 1_000_000;
    private List<BlockOverride> oldPress = Collections.emptyList();
    private boolean fewer;
    private List<BlockOverride> searchOverrides = Collections.emptyList();
    private List<BlockOverride> pressBlocks = Collections.emptyList();
    private int pressedAt = -1;
    private int[] pressClicks = new int[0];
    private boolean nothingToPress;
    private String pressNote = "";
    private volatile RowsBack rowsBack;
    private BackJob backJob;
    private CheckJob checkJob;
    private CheckJob checked;
    private boolean checksInSteps;
    private RemoteCheck remoteCheck;
    private RowsBack.Fit backFit;
    private boolean backHeld;
    private int backTicks;
    private boolean backCalm;
    private boolean keptShown;
    private boolean earlier = Boolean.getBoolean("pkc.route.earlier");
    private boolean earlierWanted;
    private boolean earlierOpen;
    private volatile RouteCrew crew = new RouteCrew();
    private Map<String, Double> shared;
    private double swapWeight;
    private int markedTicks;
    private volatile boolean onlyCalm;
    private final RunGroup warming = new RunGroup("pkc-route-warming");
    private final RouteFrames frames = new RouteFrames();
    private long haltAt = Long.MAX_VALUE;
    private long stoppedAt;
    private long overSince;
    private boolean ending;
    private RunGroup slowStopTold;
    private volatile RouteFeed feed = new RouteFeed(null, null, null, 1, 0, 0L);
    private volatile InputRow feedTemplate;
    private volatile float feedCame;
    private volatile String liveSource = "";
    private long firstInsertNanos;
    private float trimEndYaw;
    private long shortenNanos = SHORTEN_NANOS;
    private int endAt = -1;
    private int replaced;
    private int spanFirst = -1;
    private int spanRows;
    private int spanCap = Integer.MAX_VALUE;
    private int spanCurrent;
    private int retryRow = -1;
    private volatile List<RetryRow> retryStarts;
    private static final int PRESS_SHARE = 3;
    private static final String TOO_FAR = "The goal is too far away for one search";
    private static final String STILL_STOPPING = "The last search is still stopping, press again in a moment";
    private static final long LAST_RUN_WAIT_MILLIS = 500L;
    private static final long STOP_GRACE_NANOS = 100_000_000L;
    private static final long CALM_GRACE_NANOS = 600_000_000L;
    private static final long LONG_CALM_GRACE_NANOS = Long.getLong("pkc.route.longCalmGraceMs", 1000L) * 1_000_000L;
    private static final int LONG_CALM_TICKS = 100;
    private static final long MEMORY_GRACE_NANOS = 3_000_000_000L;
    private static final long SLOW_STOP_NANOS = 2_000_000_000L;
    private List<Integer> retries;
    private volatile long findDeadline = Long.MAX_VALUE;
    private volatile boolean deadlineHit;
    private long airFirstNanos = 5_000_000_000L;
    private long retryNanos = 8_000_000_000L;
    private long retryTotalNanos = 24_000_000_000L;
    private long retryStarted;

    public RouteSearchController(InputData inputData, AngleSolverState solverState, Simulator simulator,
                                 MinecraftAccess mc, IntFunction<Checkpoint> checkpointAt, Runnable ensureSimulated,
                                 IntConsumer onUserChange) {
        this.inputData = inputData;
        this.solverState = solverState;
        this.simulator = simulator;
        this.mc = mc;
        this.checkpointAt = checkpointAt;
        this.earlierPress = new RouteEarlierPress(mc, simulator, checkpointAt);
        this.ensureSimulated = ensureSimulated;
        this.onUserChange = onUserChange;
    }

    public boolean isActive() {
        return endIndex() >= 0;
    }

    public int endIndex() {
        if (endRowId < 0) return -1;
        List<InputRow> rows = inputData.getRows();
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (rows.get(i).getId() == endRowId) return i;
        }
        return -1;
    }

    public boolean isEnd(int rowIndex) {
        return endRowId >= 0 && rowIndex >= 0 && rowIndex < inputData.size()
                && inputData.get(rowIndex).getId() == endRowId;
    }

    public Phase phase() {
        if (mode == Mode.ROUTE && phase == Phase.FAILED && spanFirst < 0 && endIndex() < 0) return Phase.IDLE;
        return resultIsOld() ? Phase.IDLE : phase;
    }

    private boolean resultIsOld() {
        if (!resultNoted || phase != Phase.FOUND && phase != Phase.FAILED) return false;
        return inputData.rowSignatureHash() != resultRows || phase == Phase.FAILED && tasSignature() != failedSignature;
    }

    private void noteResult() {
        boolean over = phase == Phase.FOUND || phase == Phase.FAILED;
        if (over && !resultNoted) {
            long rows = inputData.rowSignatureHash();
            resultRows = takenBack ? ~rows : rows;
            failedSignature = tasSignature();
        }
        resultNoted = over;
        takenBack = false;
        if (phase == Phase.RUNNING && liveTicks != gainTicks) {
            gainTicks = liveTicks;
            gainSeconds = elapsedSeconds();
        }
    }

    private void settlePath() {
        PathChoice choice = pathChoice();
        if (choice == null || choice == settledChoice) return;
        settledChoice = choice;
        if (prefersCalmer.getAsBoolean()) showPath(1);
    }

    void setPrefersCalmer(java.util.function.BooleanSupplier prefersCalmer) {
        this.prefersCalmer = prefersCalmer;
    }

    void setPlaceAt(IntFunction<Vec3dCore> placeAt) {
        this.placeAt = placeAt;
    }

    void setPressesButtons(java.util.function.BooleanSupplier pressesButtons, IntFunction<Float> pitchAt) {
        this.pressesButtons = pressesButtons;
        this.pitchAt = pitchAt;
    }

    int pressedAt() {
        return pressedAt < 0 || insertedAt < 0 ? -1 : insertedAt + pressedAt;
    }

    boolean nothingToPress() {
        return nothingToPress;
    }

    int[] pressedTicks() {
        if (pressedAt() < 0) return new int[0];
        int[] out = pressClicks.clone();
        for (int i = 0; i < out.length; i++) out[i] += insertedAt;
        return out;
    }

    private void startPress() {
        if (!pressesButtons.getAsBoolean() || fast == null || spanFirst < 0) return;
        final FastRoute f = fast;
        final InputRow template = templateAt(searchEnd);
        final ConstraintGoal g = goal;
        final DistanceField at = field;
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        final FastWorld base = timeline != null ? timeline[0] : f.world;
        Float pitch = pitchAt.apply(searchEnd);
        buttonPress = new RoutePress(base, timeline, planStart(f, template), g,
                worlds -> new WaveRoute(worlds[0], f.start, g, at, template).timeline(worlds), searchEnd,
                pitch == null ? 0f : pitch, Math.max(1, leadingWorkers() / PRESS_SHARE), MAX_TICKS, this::pressLimit);
        buttonPress.start(crew);
    }

    private int pressLimit() {
        int shown = feed.ticks();
        if (spanCap == Integer.MAX_VALUE) return shown;
        return shown > 0 ? Math.min(shown, spanCap + 1) : spanCap + 1;
    }

    private void stopPress() {
        RoutePress p = buttonPress;
        if (p != null) p.cancel();
    }

    private boolean pressing(boolean changed) {
        RoutePress p = buttonPress;
        if (p == null) return false;
        boolean running = p.running();
        RoutePress.Found found = pressJob == null && afterJob == null ? p.take() : null;
        RowsBack back = rowsBack;
        if (found != null && back != null) {
            pressJob = new PressJob(back, fast, found, goal, () -> rowsBack != back);
        } else if (found != null && !changed) {
            showPress(found, null);
        }
        PressJob job = pressJob;
        if (job != null && !job.thread.isAlive()) {
            pressJob = null;
            if (!changed) showPress(job.found, job.fit);
        }
        if (running || pressJob != null || p.waiting()) return true;
        pressNote = p.note();
        nothingToPress = p.nothingToPress();
        stage("press [" + pressNote + "]", System.nanoTime(), 0, pressedAt < 0 ? 0 : liveTicks);
        buttonPress = null;
        if (pressedAt >= 0 && feed.ticks() == 0) {
            stopPortfolio();
            if (search != null) search.cancel();
        }
        return false;
    }

    private final class PressJob {
        final RoutePress.Found found;
        final Thread thread;
        volatile RowsBack.Fit fit;

        PressJob(RowsBack back, FastRoute from, RoutePress.Found found, ConstraintGoal goal, java.util.function.BooleanSupplier stopped) {
            this.found = found;
            thread = crew.urgent("pkc-route-back", () -> fit = found.after(back, from).fit(Collections.singletonList(found.rows), goal::reached, stopped));
            thread.start();
        }
    }

    private void showPress(RoutePress.Found found, RowsBack.Fit fit) {
        if (found.rows.size() > spanCap || backHeld && (fit == null || found.rows.size() == liveTicks && backCalm && !fit.calm())) return;
        if (liveTicks > 0 && (pressedAt >= 0 ? found.rows.size() > liveTicks : found.rows.size() >= liveTicks)) return;
        final BlockOverrides blocks = new BlockOverrides();
        List<BlockOverride> all = new ArrayList<BlockOverride>(searchOverrides);
        all.addAll(found.blocks);
        blocks.replaceAll(all);
        RouteSearch.Patches patches = row -> blocks.patchesAtRow(row);
        final FastRoute f = fast;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final ConstraintGoal g = goal;
        String failed = mc.runOnServerThread(() -> f.verify(simulator, cp, found.rows, patches, index, g));
        stage(failed == null ? "press verified" : "press refused: " + failed, System.nanoTime(), 0, found.rows.size());
        if (failed != null) return;
        dropPress();
        place(found.rows, "button");
        backFit = fit;
        steerBack(found.rows, searchEnd);
        pressBlocks = found.blocks;
        pressedAt = found.clicks[0];
        pressClicks = found.clicks;
        exactPressed = found.rows;
        List<BlockOverride> live = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        live.addAll(pressBlocks);
        inputData.getBlockOverrides().replaceAll(live);
        onUserChange.accept(searchEnd);
        rowsSignature = tasSignature();
    }

    int[] pressedClicks() {
        return pressedAt < 0 ? new int[0] : pressClicks.clone();
    }

    List<BlockOverride> pressedBlocks() {
        return new ArrayList<BlockOverride>(pressBlocks);
    }

    void endsAt(int row) {
        endRowId = inputData.get(row).getId();
    }

    void tellLonger(RouteHelperWire.State s) {
        PathChoice choice = pathChoice();
        if (choice == null || choice.count() < 2) return;
        s.lead = choice.lead;
        s.longer = choice.paths.get(1).rows;
        s.longerAfter = choice.paths.get(1).after;
        s.longerBack = choice.paths.get(1).ticksBack;
        s.longerTurns = choice.paths.get(1).turns;
        s.shortTurns = choice.paths.get(0).turns;
    }

    List<InputRow> rowsAfter(int next) {
        if (isClosing(next)) return Collections.emptyList();
        return new ArrayList<InputRow>(inputData.getRows().subList(next, Math.min(inputData.size(), next + RowsBack.touched())));
    }

    void joins(int lead) {
        if (phase != Phase.RUNNING) return;
        TickConstraints landing = solverState.tickConstraintsOrNull(endAt);
        joinStart = checkpointAt.apply(endAt - lead);
        if (landing == null || joinStart == null) return;
        joinBetween = new ConstraintGoal(landing.getConstraints());
        joinLead = lead;
        if (RouteJoint.fewer) feed.quickOnly();
    }

    private volatile RouteRun remote;
    private RouteBefore before;
    private long beforeSignature;
    private long beforeSince;
    private boolean beforeAsked;
    private int mostThreads;
    private long pausedAt;
    private long freedAt = Long.MIN_VALUE;
    private volatile long joinedAt = Long.MIN_VALUE;
    private boolean begunBefore;
    private RouteRun taken;
    private boolean beforePresses;
    private int beforeLead;
    private RouteKeeper keeper;
    private RouteKeeper.Ask keptAsk;
    private static final boolean NEAR = !"false".equals(System.getProperty("pkc.route.near"));
    private static final boolean KEEPS_STOPPED = Boolean.getBoolean("pkc.route.keptStopped");
    private static final int KEPT_NEAR = 1;
    private static final int KEPT_NONE = 2;
    private int keptFrom;
    private long servedAsk;
    private List<InputRow> hint;
    private volatile List<InputRow> planHint;
    private String keptRules;
    private List<InputRow> beforeJoint;
    private boolean remoteOff;
    private boolean remoteRefused;
    private boolean remoteOffers;
    private boolean trimKeepsLater;
    private RouteHelperWire.Press asked;
    private List<InputRow> remoteAfter = Collections.emptyList();
    private int remoteBack;

    private boolean goesAway() {
        return RouteHelper.ON && !remoteOff && !quiet && fastModel && RouteHelper.isReady();
    }

    boolean searchesOutside() {
        return remote != null;
    }

    private String rulesVersion() {
        FastWorld probe = mc.runOnServerThread(() -> mc.snapshotFastWorld(0, 0, 0, 0, 0, 0, Collections.<BlockPatch>emptyList()));
        return probe == null ? "" : probe.rules().version;
    }

    private boolean checksRemoteInSteps(RouteHelperWire.Route r) {
        return CHECK_STEP_NANOS > 0L && r.lead == 0 && r.first == searchEnd && r.blocks.isEmpty();
    }

    private final class RemoteCheck {
        final RouteHelperWire.Route route;
        final long began = System.nanoTime();
        private Checkpoint at = searchStart;
        private int tick;
        private boolean lands;

        RemoteCheck(RouteHelperWire.Route route) {
            this.route = route;
        }

        boolean step() {
            return mc.runOnServerThread(this::play);
        }

        private boolean play() {
            long until = System.nanoTime() + CHECK_STEP_NANOS;
            simulator.restoreCheckpoint(at);
            try {
                while (tick < route.rows.size()) {
                    simulator.setBlockPatches(searchPatches.at(searchEnd + tick));
                    simulator.applyInput(route.rows.get(tick));
                    simulator.tick();
                    tick++;
                    if (tick < route.rows.size() && System.nanoTime() >= until) {
                        at = simulator.saveCheckpoint();
                        return false;
                    }
                }
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
            lands = goal.reached(RouteProbe.read(simulator));
            return true;
        }
    }

    private void forgetRemote() {
        RouteRun r = remote;
        remote = null;
        remoteCheck = null;
        remoteRefused = false;
        remoteOffers = false;
        if (r != null) r.forget();
    }

    private boolean startsHelper(int e, Vec3dCore from) {
        boolean trims = mode == Mode.SHORTEN;
        boolean span = !trims && spanFirst >= 0;
        int next = trims ? trimLast + 1 : span ? spanFirst + spanRows : endIndex();
        RouteHelperWire.Press p = new RouteHelperWire.Press();
        p.start = e;
        p.end = next;
        p.span = span;
        p.trims = trims;
        p.keepsLater = trims && trimKeepsLater;
        p.fewer = fewer;
        asked = p;
        if (!goesAway() || openingRoute != null) return false;
        if (next > inputData.size() || !trims && next == inputData.size()) return false;
        int[] box = FastRoute.box(from, goal.region());
        if (box == null) return false;
        endAt = e;
        p.lead = trims ? 0 : joinLead;
        p.spanRows = trims ? trimFrom : spanRows;
        if (hint != null) p.hint.addAll(hint);
        p.threads = fastThreads;
        p.box = box;
        tellRows(p, span || trims ? Math.min(inputData.size(), next + MOST_AFTER) : next + 1);
        long began = System.nanoTime();
        Sines.follow(mc::sineAndCosine);
        if (Sines.kind() == Sines.Kind.ASKED) return false;
        boolean goesOn = taken != null && p.lead == beforeLead;
        if (taken != null && !goesOn) taken.forget();
        remote = goesOn ? taken : RouteHelper.press(p, mc);
        taken = null;
        stage(remote == null ? "own process not ready" : goesOn ? "own process, begun before the press" : "own process", began, 0, 0);
        return remote != null;
    }

    private void tellRows(RouteHelperWire.Press p, int all) {
        int e = p.start;
        int next = p.end;
        p.first = Math.max(0, e - Math.max(RETRY_ROWS, p.lead) - 1);
        p.goalAtEnd = endRowId >= 0 && endIndex() == next;
        p.presses = pressesButtons.getAsBoolean();
        for (int i = p.first; i < all; i++) {
            p.rows.add(inputData.get(i));
        }
        for (int i = p.first; i <= Math.min(next, inputData.size() - 1); i++) {
            p.pitches.add(pitchAt.apply(i));
        }
        for (int i = e; i <= Math.min(next, inputData.size() - 1); i++) {
            TickConstraints at = solverState.tickConstraintsOrNull(i);
            p.constraints.add(at == null ? Collections.<Constraint>emptyList() : at.getConstraints());
        }
        if (inputData.getBlockOverrides() != null) p.overrides.addAll(inputData.getBlockOverrides().all());
        mc.runOnServerThread(() -> {
            for (int i = p.first; i <= e; i++) {
                Checkpoint at = checkpointAt.apply(i);
                p.starts.add(at == null ? null : FastRoute.Start.read(simulator, at));
            }
            Checkpoint after = all > next + 1 ? checkpointAt.apply(next) : null;
            if (after != null) p.after = FastRoute.Start.read(simulator, after);
            return null;
        });
    }

    private void lookBefore() {
        RouteBefore look = before;
        if (look == null || !fastModel) return;
        look.poll();
        boolean ready = phase() == Phase.IDLE && canSearch() && !busy.getAsBoolean();
        long now = System.nanoTime();
        long signature = ready ? aheadSignature() : 0L;
        if (signature != beforeSignature) {
            beforeSignature = signature;
            beforeSince = now;
            beforeAsked = false;
            look.drop();
            return;
        }
        if (!ready || beforeAsked || now - beforeSince < RouteBefore.WAIT_NANOS || remote != null && !remote.state().done || !RouteHelper.isReady()) return;
        beforeAsked = true;
        beforePresses = pressesButtons.getAsBoolean();
        int lead = jointLead(startIndex());
        beforeLead = lead;
        RouteKeeper.Ask ask = endAsk();
        if (ask == null) return;
        int e = ask.first;
        int next = endIndex();
        int[] box = FastRoute.box(ask.place, ask.where.region());
        if (box == null || RouteChunks.refusal(mc, ask.place, ask.where.region()) != null) return;
        if (look.had(ask) || keeper.knows(ask)) return;
        List<RouteKept> near = NEAR ? keeper.near(ask) : Collections.<RouteKept>emptyList();
        look.begin(ask, near.isEmpty() ? null : new RouteNearRun(ask, near, Integer.MAX_VALUE, MAX_TICKS, true, keeper.store().build()).onlyBends(), known -> {
            RouteHelperWire.Press p = new RouteHelperWire.Press();
            p.start = e;
            p.end = next;
            p.span = true;
            p.spanRows = next - e;
            p.lead = lead;
            p.threads = fastThreads;
            p.most = RouteBefore.THREADS;
            p.box = box;
            if (known != null) p.hint.addAll(known);
            tellRows(p, next + 1);
            Sines.follow(mc::sineAndCosine);
            return Sines.kind() == Sines.Kind.ASKED ? null : RouteHelper.press(p, mc);
        });
    }

    RouteKeeper.Ask endAsk() {
        int e = startIndex();
        int next = endIndex();
        if (next < e || next >= inputData.size() || !isClosing(next) || !oldPress.isEmpty()) return null;
        FastRoute.Start from = keeper.read(e);
        if (from == null) return null;
        ConstraintGoal plain = new ConstraintGoal(solverState.tickConstraintsOrNull(next).getConstraints());
        if (!FastRoute.inReach(from.position, plain.region())) return null;
        ConstraintGoal where = new ConstraintGoal(plain.constraints(), surfaceHint(plain.region(), from.position.y));
        return new RouteKeeper.Ask(e, from, inputData.get(Math.max(0, e - 1)), where, pressesButtons.getAsBoolean() ? 1 : 0, 0L, 0, 0L, frozenPatches(), rules());
    }

    private String rules() {
        if (keptRules == null || keptRules.isEmpty()) keptRules = rulesVersion();
        return keptRules;
    }

    void setMost(int threads) {
        mostThreads = threads;
        begunBefore = threads > 0;
    }

    private void limit(RunGroup own, int threads) {
        own.limit(mostThreads > 0 && (threads <= 0 || threads > mostThreads) ? mostThreads : threads);
    }

    private void pollRemote() {
        if (phase != Phase.RUNNING) return;
        RouteRun r = remote;
        boolean trims = mode == Mode.SHORTEN;
        boolean changed = tasSignature() != rowsSignature || !trims && liveTicks == 0 && startIndex() != endAt;
        RouteHelperWire.State s = r.state();
        boolean over = s.over || r.broken();
        elapsedNanos = System.nanoTime() - searchStartedNanos;
        expanded = s.expanded;
        depth = s.depth;
        if (changed) {
            forgetRemote();
            if (liveTicks == 0) {
                fail("Stopped: the TAS changed");
                return;
            }
            takenBack = true;
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (r instanceof RouteHelper.Run && !userStopped) {
            RouteHelper.Run begun = (RouteHelper.Run) r;
            if (begun.outdated()) {
                forgetRemote();
                searchesAnew(KEPT_NONE);
                stage("the blocks have changed since the goal was marked", System.nanoTime(), 0, 0);
                return;
            }
            if (begun.comparing()) return;
        }
        if (remoteCheck == null) {
            RouteHelperWire.Route route = r.take();
            if (route != null && checksRemoteInSteps(route)) remoteCheck = new RemoteCheck(route);
            else if (route != null) showRemote(route);
        }
        if (remoteCheck != null) {
            if (remoteCheck.step()) {
                showRemote(remoteCheck.route);
                remoteCheck = null;
            }
            return;
        }
        if (remoteRefused && liveTicks == 0 && !userStopped) {
            searchesAfter(r);
            return;
        }
        if (!over || !remoteRefused && r.waiting()) return;
        nothingToPress = s.nothingToPress;
        if (liveTicks > 0) {
            if (r.known() && joinsKnown()) return;
            if (!r.known() && !userStopped && r.broken() && pressedAt < 0 && goesOnInside()) return;
            if (r instanceof RouteKeptRun && !((RouteKeptRun) r).note().isEmpty()) stage("kept [" + ((RouteKeptRun) r).note() + "]", searchStartedNanos, liveTicks, liveTicks);
            if (r instanceof RouteNearRun) stage("near routes [" + ((RouteNearRun) r).note() + "]", searchStartedNanos, 0, liveTicks);
            remoteOffers = pressedAt < 0;
            if (trims) trimBest = liveTicks;
            else rememberWritten();
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (!userStopped && (r.broken() || s.failure == null)) {
            searchesAfter(r);
            return;
        }
        if (!trims && !userStopped && RouteChunks.gapOnTheWay(mc, startPosition(searchStart), goal.region())) fail(RouteChunks.BETWEEN);
        else fail(s.failure == null ? "Stopped" : s.failure);
    }

    void setKept(RouteStore store) {
        keeper = store == null ? null : new RouteKeeper(mc, simulator, checkpointAt, store, crew);
        before = keeper == null || !RouteBefore.ON ? null : new RouteBefore(mc, crew, keeper, MAX_TICKS);
        if (store != null) store.open();
    }

    void hint(List<InputRow> rows) {
        hint = rows.isEmpty() ? null : rows;
    }

    RouteKeeper keeper() {
        return keeper;
    }

    private boolean startsKept(int e) {
        keptAsk = null;
        beforeJoint = null;
        if (keeper == null || quiet || !fastModel || mode != Mode.ROUTE || openingRoute != null) return false;
        long began = System.nanoTime();
        boolean span = spanFirst >= 0;
        int next = span ? spanFirst + spanRows : endIndex();
        FastRoute.Start from = keeper.read(e);
        if (from == null || next < e) return false;
        long after = 0L;
        if (next < inputData.size() && !isClosing(next)) {
            FastRoute.Start end = keeper.read(next);
            if (end == null) return false;
            after = RouteKept.mixed(RouteKept.startHash(end, null), RouteKept.rowsHash(inputData.getRows().subList(next, Math.min(inputData.size(), next + MOST_AFTER))));
            for (BlockOverride o : searchOverrides) after = RouteKept.mixed(RouteKept.mixed(after, BlockPatch.posKey(o.x, o.y, o.z)), 31L * o.startTick + o.endTick);
        }
        FastRoute.Start joined = joinLead > 0 ? keeper.read(e - joinLead) : null;
        keptAsk = new RouteKeeper.Ask(e, from, inputData.get(Math.max(0, e - 1)), goal, pressesButtons.getAsBoolean() ? 1 : 0, after,
                joinLead, joined == null ? 0L : RouteKept.startHash(joined, null), searchPatches, rules());
        if (taken != null) return false;
        List<RouteKeeper.Match> known = keptFrom > 0 ? Collections.<RouteKeeper.Match>emptyList() : keeper.find(keptAsk, spanCap, span ? copies(inputData.getRows().subList(e, next)) : Collections.<InputRow>emptyList());
        boolean shown = false;
        for (RouteKeeper.Match m : known) shown |= m.shown;
        boolean trusts = keptAsk.after == 0L && !shown;
        long asks = RouteKept.mixed(RouteKept.mixed(keptAsk.start, keptAsk.goal), keptAsk.after);
        if (servedAsk != asks) servedAsk = 0L;
        if (servedAsk != 0L && !known.isEmpty()) {
            RouteKeeper.Match best = known.get(0);
            List<InputRow> rows = best.kept.route().rows;
            hint = copies(rows.subList(best.from, rows.size()));
            stage("known route served before, searching on from it", began, 0, best.ticks());
            return false;
        }
        if (shown) known = Collections.<RouteKeeper.Match>emptyList();
        List<RouteKept> near = !known.isEmpty() || !NEAR || fewer || keptFrom >= KEPT_NONE ? Collections.<RouteKept>emptyList() : keeper.near(keptAsk);
        if (known.isEmpty() && near.isEmpty()) return false;
        RouteHelperWire.Press p = new RouteHelperWire.Press();
        p.start = e;
        p.end = next;
        p.span = span;
        p.fewer = fewer;
        asked = p;
        endAt = e;
        if (known.isEmpty()) {
            RouteNearRun bends = new RouteNearRun(keptAsk, near, spanCap, MAX_TICKS, trusts, keeper.store().build());
            remote = bends;
            bends.begin(crew, mc);
            stage("near routes, " + near.size() + " known", began, 0, 0);
            return true;
        }
        servedAsk = asks;
        RouteKeptRun run = new RouteKeptRun(keptAsk, known, MAX_TICKS, keeper.store());
        remote = run;
        run.begin(crew, mc);
        stage("kept route from tick " + known.get(0).from, began, 0, known.get(0).ticks());
        return true;
    }

    private void keepRoute() {
        if (keeper == null) return;
        RouteKeeper.Ask ask = keptAsk;
        if (ask != null && phase != Phase.RUNNING) {
            keptAsk = null;
            if (phase == Phase.FOUND && (!(remote instanceof RouteKeptRun) || ((RouteKeptRun) remote).fresh()) && pressedAt < 0 && liveTicks > 0 && insertedAt == ask.first
                    && searchEnd == ask.first && tasSignature() == rowsSignature && ask.first + liveTicks <= inputData.size()) keep(ask);
        }
        if (keeper.busy()) keeper.poll(() -> phase == Phase.FOUND && tasSignature() == rowsSignature);
    }

    private void keep(RouteKeeper.Ask ask) {
        int lead = beforeJoint == null ? 0 : turnedBefore;
        if (lead > 0 && lead != ask.lead) return;
        List<InputRow> shown = copies(inputData.getRows().subList(ask.first - lead, ask.first + liveTicks));
        List<InputRow> plain = lead > 0 ? beforeJoint : shown;
        if (plain.size() != liveTicks) return;
        boolean settled = secondsSinceGain() >= Math.max(KEPT_QUIET_SECONDS, KEPT_QUIET_SHARE * gainSeconds);
        boolean whole = KEEPS_STOPPED || !deadlineHit && (!userStopped || settled);
        int next = ask.first + liveTicks;
        RouteKept was = remote instanceof RouteKeptRun ? ((RouteKeptRun) remote).kept() : null;
        keeper.keep(ask, new RouteKeeper.Result(plain, shown, ask.after == 0L ? null : copies(rowsAfter(next)), backTicks, whole, was == null ? remote instanceof RouteNearRun : was.derived, was == null ? userStopped || deadlineHit ? 0 : RouteKept.SETTLED : ((RouteKeptRun) remote).passes(),
                () -> !checksLength() && !lookingForCalmer(), this::endState));
    }

    private RouteHelperWire.State endState() {
        if (remote != null) return remote.state();
        RouteHelperWire.State s = new RouteHelperWire.State();
        s.verdict = exactVerdict();
        tellLonger(s);
        return s;
    }

    private boolean joinsKnown() {
        if (joining == null) return smoothsJoint();
        if (joining.running()) return true;
        RouteJoint done = joining;
        joining = null;
        showJoint(done);
        return false;
    }

    private void searchesAfter(RouteRun r) {
        boolean refused = remoteRefused;
        if (!r.known()) {
            stage(refused ? "own process: the game refused its route" : "own process ended", System.nanoTime(), 0, 0);
            searchesInside();
            return;
        }
        boolean exact = r instanceof RouteKeptRun;
        String why = refused ? "known route refused by the game" : exact ? "kept route: the blocks have changed" : "near routes [" + ((RouteNearRun) r).note() + "]";
        if (!exact) hint = ((RouteNearRun) r).hint();
        if (refused && exact) keeper.drop(((RouteKeptRun) r).kept());
        searchesAnew(exact ? KEPT_NEAR : KEPT_NONE);
        stage(why, System.nanoTime(), 0, 0);
    }

    private void searchesAnew(int from) {
        keptFrom = from;
        try {
            searchesAgain();
        } finally {
            keptFrom = 0;
            hint = null;
        }
    }

    private void searchesInside() {
        remoteOff = true;
        try {
            searchesAgain();
        } finally {
            remoteOff = false;
        }
    }

    private void searchesAgain() {
        RouteHelperWire.Press p = asked;
        phase = Phase.IDLE;
        if (p.trims && p.keepsLater) shortenSpan(p.start, p.end - 1);
        else if (p.trims) shorten(p.start, p.end - 1);
        else if (p.fewer) improvePress(p.start, p.end - 1);
        else if (p.span) searchSpan(p.start, p.end - 1);
        else press();
    }

    private boolean goesOnInside() {
        boolean later = asked.span || asked.keepsLater;
        Mode was = mode;
        int ticks = liveTicks;
        int first = searchEnd;
        int from = trimFrom;
        forgetRemote();
        remoteOff = true;
        phase = Phase.IDLE;
        try {
            if (later) shortenSpan(first, first + ticks - 1);
            else shorten(first, first + ticks - 1);
        } finally {
            remoteOff = false;
        }
        if (phase == Phase.RUNNING) {
            calmsRest = true;
            stage("own process ended, the search goes on in the game", System.nanoTime(), ticks, ticks);
            return true;
        }
        mode = was;
        trimFrom = from;
        liveTicks = ticks;
        foundTicks = ticks;
        insertedAt = first;
        failure = null;
        return false;
    }

    private void settleRemote() {
        RouteRun r = remote;
        if (r == null || phase == Phase.RUNNING) return;
        if (resultIsOld()) {
            forgetRemote();
            return;
        }
        RouteHelperWire.State s = r.state();
        if (!remoteOffers || phase != Phase.FOUND || s.longer == null || tasSignature() != rowsSignature) return;
        remoteOffers = false;
        if (s.longer.size() - s.lead <= liveTicks) return;
        if (s.lead > 0) {
            if (s.lead == turnedBefore && passes(s.lead, s.longer, searchPatches)) offerJoint(searchEnd - s.lead, s.lead,
                    copies(inputData.getRows().subList(searchEnd - s.lead, searchEnd + liveTicks)), s.shortTurns, s.longer, s.longerTurns);
            return;
        }
        if (turnedBefore > 0 || !passes(0, s.longer, searchPatches)) return;
        offerRemote(s);
    }

    private void offerRemote(RouteHelperWire.State s) {
        List<InputRow> all = inputData.getRows();
        int next = searchEnd + liveTicks;
        int kept = s.longerAfter.size();
        if (next + kept > all.size()) return;
        List<InputRow> after = copies(all.subList(next, next + kept));
        List<InputRow> moved = copies(after);
        for (int i = 0; i < kept; i++) steer(moved.get(i), s.longerAfter.get(i));
        List<BlockOverride> overrides = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        boolean later = mode == Mode.SHORTEN || spanFirst >= 0;
        PathChoice choice = new PathChoice();
        choice.first = searchEnd;
        choice.paths.add(new Path(s.shortTurns, copies(all.subList(searchEnd, next)), after, overrides, backTicks));
        choice.paths.add(new Path(s.longerTurns, s.longer, moved, later ? shifted(overrides, searchEnd, next - 1, s.longer.size()) : overrides, s.longerBack));
        pathChoice = choice;
    }

    private static void steer(InputRow row, InputRow like) {
        if (!java.util.Objects.equals(row.getYaw(), like.getYaw())) row.setYaw(like.getYaw());
        if (!java.util.Objects.equals(row.getPitch(), like.getPitch())) row.setPitch(like.getPitch());
        for (InputRow.Key k : InputRow.Key.ALL) if (row.isKeyActive(k) != like.isKeyActive(k)) row.setKeyActive(k, like.isKeyActive(k));
    }

    private void showRemoteJoint(RouteHelperWire.Route r) {
        if (r.first != searchEnd || r.lead != joinLead || pressedAt >= 0 || r.rows.size() <= r.lead || r.rows.size() > r.lead + liveTicks) return;
        long began = System.nanoTime();
        boolean lands = passes(r.lead, r.rows, searchPatches);
        stage("joint", began, 0, lands ? r.lead : 0);
        if (!lands) return;
        turnRows(searchEnd - r.lead, r.lead, r.rows);
        joinLead = 0;
        onUserChange.accept(searchEnd - r.lead);
        rowsSignature = tasSignature();
    }

    private void showRemote(RouteHelperWire.Route r) {
        if (r.lead > 0) {
            showRemoteJoint(r);
            return;
        }
        if (liveTicks == 0 && r.first != searchEnd && r.first < endAt) {
            Checkpoint cp = checkpointAt.apply(r.first);
            if (cp == null) return;
            searchStart = cp;
            searchEnd = r.first;
            retryRow = r.first;
            replaced = endAt - r.first + spanRows;
            startsInAir = false;
        }
        int most = liveTicks > 0 ? liveTicks : mode == Mode.SHORTEN ? trimFrom : spanCap;
        if (r.first != searchEnd || r.rows.isEmpty() || r.rows.size() > most) return;
        final BlockOverrides blocks = new BlockOverrides();
        List<BlockOverride> own = new ArrayList<BlockOverride>(searchOverrides);
        own.addAll(r.blocks);
        blocks.replaceAll(own);
        RemoteCheck done = remoteCheck != null && remoteCheck.route == r ? remoteCheck : null;
        long began = done != null ? done.began : System.nanoTime();
        boolean lands = done != null ? done.lands : passes(0, r.rows, r.blocks.isEmpty() ? searchPatches : row -> blocks.patchesAtRow(row));
        stage(!lands ? "verify-failed" : done != null ? "verify in steps" : "verify", began, r.rows.size(), lands ? r.rows.size() : 0);
        if (!lands) {
            remoteRefused = true;
            return;
        }
        if (firstFoundNanos == 0L) firstFoundNanos = System.nanoTime();
        remoteAfter = r.after;
        remoteBack = r.back;
        if (mode == Mode.SHORTEN) {
            replaceTrim(r.rows);
            if (firstInsertNanos == 0L) firstInsertNanos = began;
            liveRows = r.rows;
            liveSource = r.source;
            rowsSignature = tasSignature();
            return;
        }
        dropPress();
        place(r.rows, r.source);
        steerBack(r.rows, searchEnd);
        if (!r.blocks.isEmpty() || r.clicks.length > 0) {
            pressBlocks = r.blocks;
            pressedAt = r.clicks[0];
            pressClicks = r.clicks;
            List<BlockOverride> live = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
            live.addAll(pressBlocks);
            inputData.getBlockOverrides().replaceAll(live);
        }
        liveRows = r.rows;
        onUserChange.accept(searchEnd);
        rowsSignature = tasSignature();
    }

    private boolean passes(int lead, List<InputRow> rows, RouteSearch.Patches patches) {
        final Checkpoint cp = lead > 0 ? joinStart : searchStart;
        final int first = searchEnd - lead;
        final ConstraintGoal g = goal;
        final ConstraintGoal between = joinBetween;
        final boolean fewer = RouteJoint.fewer && lead > 0 && rows.size() < lead + liveTicks;
        return mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(cp);
            boolean stood = !fewer;
            try {
                for (int i = 0; i < rows.size(); i++) {
                    if (!stood && i > 0) stood = between.reached(RouteProbe.read(simulator));
                    if (!fewer && lead > 0 && i == lead && !between.reached(RouteProbe.read(simulator))) return false;
                    simulator.setBlockPatches(patches.at(first + i));
                    simulator.applyInput(rows.get(i));
                    simulator.tick();
                }
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
            return stood && g.reached(RouteProbe.read(simulator));
        });
    }

    private void dropPress() {
        if (pressedAt < 0) return;
        List<BlockOverride> live = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        live.removeAll(pressBlocks);
        inputData.getBlockOverrides().replaceAll(live);
        pressBlocks = Collections.emptyList();
        pressedAt = -1;
        exactPressed = null;
    }

    private void startExact(InputRow template, final List<InputRow> first) {
        if (!ExactLane.ON) return;
        try {
            openExact(template, first);
        } catch (RuntimeException e) {
            exactNote = "not started: " + e;
        }
    }

    private void openExact(InputRow template, final List<InputRow> first) {
        final FastRoute f = fast;
        final RouteFeed own = feed;
        exactClosed = false;
        synchronized (exactLock) {
            if (exact != null && !exactChecks) return;
            stopExact();
            exact = null;
            exactChecks = false;
        }
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        ExactLane.Config c = new ExactLane.Config();
        int total = workerCount();
        c.threads = EXACT_THREADS > 0 ? EXACT_THREADS : total < 8 ? 1 : total < 16 ? 2 : 4;
        c.alone = Math.max(c.threads, total / 2);
        if (engineAlone) c.threads = c.alone = 1;
        c.memory = exactMemory;
        c.landed = rows -> rows == exactPressed;
        c.anyHeight = !ConstraintGoal.hasHeight(goal.constraints());
        c.longest = EXACT_LONGEST;
        c.climbs = false;
        c.tailNanos = EXACT_TAIL_NANOS;
        if (engineAlone) {
            c.tailAgainNanos = EXACT_TAIL_AGAIN_NANOS;
            c.freeRounds = 1;
            c.freeWide = Arrays.copyOf(c.freeWide, Math.min(c.freeWide.length, EXACT_SETTLED_WIDES));
        }
        c.freeNanos = EXACT_FREE_NANOS;
        c.nearNanos = engineAlone ? 0L : EXACT_NEAR_NANOS;
        c.thinNanos = EXACT_THIN_NANOS;
        if (EXACT_OTHERS) c.others = this::otherRoutes;
        c.beside = this::otherRoutes;
        if (quiet) c.tailsOver = EXACT_WARM_TICKS;
        c.searching = () -> {
            Thread w = worker;
            return w != null && w.isAlive() && !portfolioStopped;
        };
        c.stopped = () -> feed != own || !c.searching.getAsBoolean()
                || engineSettled > 0 && (!ENGINE_EXACT || crew.sinceGain(EXACT_TASK) > ENGINE_EXACT_SECONDS + ENGINE_EXACT_SHARE * own.gainSeconds())
                || engineSettled >= CALM_TAKES_LONG && own.quietNanos() > EXACT_SETTLED_NANOS;
        c.improving = () -> c.searching.getAsBoolean() && own.quietNanos() < EXACT_QUIET_NANOS;
        c.calming = () -> calming != null || own.calming();
        c.quiet = () -> own.best() != null && !c.calming.getAsBoolean() && own.quietNanos() > EXACT_CALM_NANOS;
        c.memoryFull = () -> heapShare.getAsDouble() > HEAP_EXACT_SHARE;
        c.rests = () -> !(ENGINE_EXACT && engineAlone) && restsForChain() || EXACT_AFTER_NANOS > 0L && chainAlone() && !exactLeads();
        c.door = (keys, yaws) -> {
            List<InputRow> rows = waveOn(template).rows(keys, yaws);
            if (rows == null || feed != own || portfolioStopped || exactClosed) return false;
            if (own.best() != null) return submit(rows, "exact");
            exactRows = rows;
            return true;
        };
        final FastWorld world = timeline != null ? timeline[0] : f.world;
        final FastPlayer from = planStart(f, template);
        final AABB region = goal.region();
        final Supplier<List<InputRow>> route = () -> {
            List<InputRow> best = own.best();
            List<InputRow> pressed = exactPressed;
            if (pressed != null && (best == null || pressed.size() <= best.size())) return pressed;
            return best != null ? best : exactRows != null ? exactRows : first;
        };
        final ExactLane lane = new ExactLane(world, timeline, from, region, route, c);
        final Supplier<ExactLane> check = () -> new ExactLane(world, timeline, from, region, route, checking(c, own));
        synchronized (exactLock) {
            if (portfolioStopped || feed != own) return;
            exact = lane;
        }
        crew.thread(EXACT_TASK, "pkc-route-exact", () -> {
            ExactLane next = null;
            try {
                lane.run();
                if (checksAfter(lane.verdict(), route.get(), own)) next = check.get();
            } finally {
                next = follow(lane, next);
            }
            if (next == null) return;
            try {
                next.run();
            } finally {
                follow(next, null);
            }
        }).start();
    }

    private ExactLane follow(ExactLane lane, ExactLane next) {
        synchronized (exactLock) {
            if (exact != lane) return null;
            exactVerdict = lane.verdict();
            exactNote = (exactNote.isEmpty() ? "" : exactNote + " ") + lane.note();
            exact = portfolioStopped ? null : next;
            exactChecks = exact != null;
            return exact;
        }
    }

    private boolean checksAfter(ExactVerdict hunted, List<InputRow> rows, RouteFeed own) {
        if (!ExactLane.WORDS || quiet || portfolioStopped || feed != own || rows == null || rows.size() > EXACT_LONGEST) return false;
        if (pressesButtons.getAsBoolean() && !EXACT_PRESSES) return false;
        return hunted.state != ExactVerdict.State.NOT_COVERED && !(hunted.state == ExactVerdict.State.SETTLED && hunted.shortest(rows.size()));
    }

    private ExactLane.Config checking(ExactLane.Config hunting, RouteFeed own) {
        ExactLane.Config c = new ExactLane.Config();
        c.threads = Math.min(CHECK_THREADS, hunting.threads);
        c.alone = c.threads;
        c.nanos = CHECK_NANOS;
        c.presses = EXACT_PRESSES && pressesButtons.getAsBoolean();
        c.memory = c.presses ? exactPressMemory : exactMemory;
        c.landed = hunting.landed;
        c.anyHeight = hunting.anyHeight;
        c.longest = EXACT_LONGEST;
        c.stopped = () -> feed != own || portfolioStopped;
        c.memoryFull = hunting.memoryFull;
        c.calming = hunting.calming;
        c.door = (keys, yaws) -> false;
        return c;
    }

    private void stopExact() {
        ExactLane lane = exact;
        if (lane != null) lane.cancel();
    }

    private void forgetExact() {
        synchronized (exactLock) {
            stopExact();
            exact = null;
            exactVerdict = null;
            exactNote = "";
            exactChecks = false;
        }
    }

    ExactVerdict exactVerdict() {
        if (remote != null) return remote.state().verdict;
        if (missesPresses()) return null;
        ExactLane lane = exact;
        return lane != null ? lane.verdict() : exactVerdict;
    }

    String exactNote() {
        ExactLane lane = exact;
        return lane == null ? exactNote : exactNote.isEmpty() ? lane.note() : exactNote + " then " + lane.note();
    }

    boolean checksLength() {
        if (remote != null) return remote.state().checks;
        return exact != null && !missesPresses();
    }

    private boolean missesPresses() {
        return !EXACT_PRESSES && (pressesButtons.getAsBoolean() || pressedAt >= 0);
    }

    boolean shortestPossible(int ticks) {
        ExactVerdict v = exactVerdict();
        return v != null && v.state == ExactVerdict.State.SETTLED && v.shortest(ticks);
    }

    boolean lookingForCalmer() {
        return longerJob != null || remote != null && phase != Phase.RUNNING && remote.state().choosing;
    }

    double secondsSinceGain() {
        return Math.max(0.0, elapsedSeconds() - gainSeconds);
    }

    boolean keepsOldRows() {
        return spanFirst >= 0 && spanCap < Integer.MAX_VALUE;
    }

    boolean refused() {
        return refused;
    }

    boolean lacksFastWorld() {
        return noFastWorld;
    }

    public Mode mode() {
        return mode;
    }

    public int trimFrom() {
        return trimFrom;
    }

    public int trimTicks() {
        int best = trimBest;
        return best > 0 ? best : trimFrom;
    }

    public boolean isRunning() {
        return phase == Phase.RUNNING;
    }

    public boolean startsInAir() {
        return mode == Mode.ROUTE && startsInAir;
    }

    public int startTick() {
        return searchEnd + 1;
    }

    public int retryTick() {
        return mode == Mode.ROUTE && retryRow >= 0 ? retryRow + 1 : -1;
    }

    public int replacedRows() {
        return mode == Mode.ROUTE && retryRow >= 0 ? replaced : 0;
    }

    public String failure() {
        return failure;
    }

    public int depth() {
        return depth;
    }

    public long expanded() {
        return expanded;
    }

    public double elapsedSeconds() {
        return elapsedNanos / 1.0e9;
    }

    public boolean wider() {
        return beamStage > 0;
    }

    public int maxTicks() {
        return MAX_TICKS;
    }

    public boolean canAddEnd() {
        return !isRunning() && endIndex() < 0 && inputData.size() > 0;
    }

    public int addEnd() {
        if (!canAddEnd()) return endIndex();
        leaveSpan();
        List<InputRow> rows = inputData.getRows();
        InputRow end = blankLike(rows.get(rows.size() - 1));
        rows.add(end);
        solverState.onRowsInserted(rows.size() - 1, 1, rows.size());
        endRowId = end.getId();
        phase = Phase.IDLE;
        mode = Mode.ROUTE;
        failure = null;
        onUserChange.accept(rows.size() - 1);
        return rows.size() - 1;
    }

    int addNextEnd() {
        if (isRunning()) return -1;
        endRowId = -1;
        return addEnd();
    }

    private int startIndex() {
        if (spanFirst >= 0 && phase == Phase.RUNNING) return spanFirst;
        int e = endIndex();
        return JOINS && e > 1 && isBlankLanding(e - 1) ? e - 1 : e;
    }

    boolean isIdle(int index) {
        InputRow row = inputData.get(index);
        for (InputRow.Key key : InputRow.Key.ALL) {
            if (row.isKeyActive(key)) return false;
        }
        return !row.isYawLocked() && !row.isPitchLocked() && !row.isTeleportEnabled();
    }

    private boolean isClosing(int index) {
        return index == inputData.size() - 1 && isIdle(index);
    }

    boolean isBlankLanding(int index) {
        TickConstraints at = solverState.tickConstraintsOrNull(index);
        return isIdle(index) && at != null && !new ConstraintGoal(at.getConstraints()).isEmpty();
    }

    private void keepJoint(int row) {
        List<Constraint> kept = joint;
        joint = null;
        if (kept != null && replaced == 0) solverState.tickConstraints(row).getConstraints().addAll(kept);
    }

    public void setReference(List<InputRow> rows) {
        List<InputRow> copies = new ArrayList<InputRow>();
        if (rows != null) {
            for (InputRow r : rows) copies.add(r.copy());
        }
        reference = copies;
    }

    void setTuning(Consumer<RouteSearchConfig> tuning) {
        this.tuning = tuning;
    }

    void setRetryNanos(long airFirst, long retry) {
        airFirstNanos = airFirst;
        retryNanos = retry;
    }

    void setOpeningRoute(List<InputRow> rows) {
        openingRoute = rows;
    }

    void setSliceNanos(long sliceNanos) {
        this.sliceNanos = sliceNanos;
    }

    long fieldNanos() {
        return fieldNanos;
    }

    void keepSearch() {
        searchKept = true;
    }

    void setHeapShare(java.util.function.DoubleSupplier share) {
        heapShare = share;
    }

    RouteSearch lastSearch() {
        return lastSearch;
    }

    int beamWidth() {
        if (fast != null) return beamStage == 0 ? fastBeam : fastBeam * FAST_WIDER;
        return BEAMS[beamStage];
    }

    void setFastModel(boolean on) {
        fastModel = on;
    }

    void setFastBeam(int beam) {
        fastBeam = beam > 0 ? beam : FAST_BEAM;
    }

    void setShortenNanos(long nanos) {
        shortenNanos = Math.max(0L, nanos);
    }

    int shortenedFrom() {
        return shortenedFrom;
    }

    void setFastThreads(int threads) {
        fastThreads = Math.max(0, threads);
    }

    private static Map<String, Double> shares(String property, String given) {
        Map<String, Double> shares = new LinkedHashMap<String, Double>();
        for (String lane : System.getProperty(property, given).split(",")) {
            int at = lane.indexOf(':');
            shares.put(lane.substring(0, at), Double.parseDouble(lane.substring(at + 1)));
        }
        return shares;
    }

    static int limit(int cores) {
        int asked = Integer.getInteger("pkc.route.limit", -1);
        return asked >= 0 ? asked : cores >= 16 ? 8 : cores >= 8 ? cores / 2 : 0;
    }

    private static boolean manyCores() {
        return limit(Runtime.getRuntime().availableProcessors()) > 0;
    }

    static int burst(int cores) {
        return Math.max(workersOn(cores), cores * 3 / 4);
    }

    private int calmThreads() {
        return LIMIT > 0 ? Math.min(leadingWorkers(), CALM_LIMIT) : leadingWorkers();
    }

    private int workerCount() {
        return LIMIT > 0 ? Math.min(allWorkers(), LANE_THREADS) : allWorkers();
    }

    private int leadingWorkers() {
        return LIMIT > 0 ? Math.min(allWorkers(), FIRST_LIMIT) : allWorkers();
    }

    private int allWorkers() {
        if (fastThreads > 0) return fastThreads;
        return workersOn(Runtime.getRuntime().availableProcessors());
    }

    private static int workersOn(int cores) {
        return Math.max(1, Math.min(MOST_THREADS, cores - Math.max(1, cores / CORES_PER_FREE)));
    }

    boolean usesFastModel() {
        return fast != null;
    }

    long fastSnapshotNanos() {
        return fast == null ? 0L : fast.snapshotNanos;
    }

    public int foundTicks() {
        return foundTicks;
    }

    FastWorld[] calmTimeline() {
        FastRoute f = fast;
        if (f == null) return null;
        FastWorld[] t = f.timeline(searchPatches, searchEnd, 40);
        return t != null ? t : new FastWorld[] {f.world};
    }

    String fastStart() {
        FastRoute f = fast;
        if (f == null || !(f.start instanceof de.legoshi.parkourcalc.core.fastsim.FastSimulator.State)) return "-";
        return ((de.legoshi.parkourcalc.core.fastsim.FastSimulator.State) f.start).player.describe();
    }

    String calmNote() {
        return feed.note() + calmNote;
    }

    double firstFoundSeconds() {
        long f = firstFoundNanos;
        return f == 0L ? Double.NaN : (f - searchStartedNanos) / 1.0e9;
    }

    int insertedAt() {
        return insertedAt;
    }

    String stageTimeline() {
        synchronized (stages) {
            return stages.toString();
        }
    }

    private void stage(String name, long from, int before, int after) {
        long now = System.nanoTime();
        synchronized (stages) {
            stages.append(String.format(Locale.ROOT, "%s %.1f-%.1fs %d->%d; ", name, (from - searchStartedNanos) / 1e9,
                    (now - searchStartedNanos) / 1e9, before, after));
        }
    }

    private static int size(List<InputRow> rows) {
        return rows == null ? 0 : rows.size();
    }

    private void markFound(RouteSearch r) {
        if (firstFoundNanos == 0L && r.status() == RouteSearch.Status.FOUND) firstFoundNanos = System.nanoTime();
    }

    public void clearStatus() {
        if (phase != Phase.FAILED && phase != Phase.FOUND) return;
        phase = Phase.IDLE;
        mode = Mode.ROUTE;
        failure = null;
    }

    public boolean hasGoal() {
        int e = endIndex();
        if (e < 0) return false;
        TickConstraints tc = solverState.tickConstraintsOrNull(e);
        return tc != null && !new ConstraintGoal(tc.getConstraints()).isEmpty();
    }

    public boolean canSearch() {
        return isActive() && !isRunning() && hasGoal();
    }

    public boolean canShorten() {
        return !isRunning() && inputData.size() > 1;
    }

    public void shorten(int first, int last) {
        if (!canShorten()) return;
        leaveSpan();
        freesMiddle = false;
        forgetAfter();
        ahead.pause();
        endWarmup();
        mode = Mode.SHORTEN;
        insertedAt = -1;
        joint = null;
        replaced = 0;
        retryRow = -1;
        retries = null;
        findDeadline = Long.MAX_VALUE;
        deadlineHit = false;
        trimFirst = first;
        trimLast = last;
        trimFrom = last - first + 1;
        trimBest = 0;
        calmsOwn = false;
        calmsRest = false;
        elapsedNanos = 0;
        expanded = 0;
        depth = 0;
        deepest = 0;
        planned = null;
        foundTicks = 0;
        String refused = lastRunOver() ? trimRefusal(first, last) : STILL_STOPPING;
        if (refused != null) {
            fail(refused);
            return;
        }
        ensureSimulated.run();
        Checkpoint cp = checkpointAt.apply(first);
        if (cp == null) {
            fail("The simulation does not reach Start yet");
            return;
        }
        final List<InputRow> human = new ArrayList<InputRow>(trimFrom);
        for (int i = first; i <= last; i++) human.add(inputData.get(i).copy());
        final RouteSearch.Patches p = frozenPatches();
        final RouteProbe end = played(human, cp, p, first);
        ConstraintGoal g = trimGoal(last + 1, end);
        if (g == null) {
            fail("Your path is in the air at End. Pick a tick on the ground or put X or Z constraints on it");
            return;
        }
        if (!g.reached(end)) {
            fail("Your rows do not reach the goal at End. Recalculate can search a way there");
            return;
        }
        goal = g;
        trimEnd = end;
        trimEndYaw = end.yaw;
        Vec3dCore startPos = startPosition(cp);
        if (!FastRoute.inReach(startPos, goal.region())) {
            fail(TOO_FAR);
            return;
        }
        field = null;
        searchStart = cp;
        searchEnd = first;
        searchPatches = p;
        shutBelow = 0L;
        final AABB region = goal.region();
        boolean away = goesAway();
        final FastRoute.Start from = away || !READS_BESIDE ? null : mc.runOnServerThread(() -> FastRoute.Start.read(simulator, cp));
        fast = away || READS_BESIDE ? null : mc.runOnServerThread(() -> FastRoute.build(mc, simulator, cp, region, p, first, MAX_TICKS));
        if (fast == null && !away && !READS_BESIDE) {
            noFastWorld = true;
            fail("Improve does not work on this Minecraft version yet");
            return;
        }
        failure = null;
        phase = Phase.RUNNING;
        resultNoted = false;
        gainTicks = 0;
        gainSeconds = 0.0;
        trimStarted = System.nanoTime();
        searchStartedNanos = trimStarted;
        resetOffers(trimFrom);
        rowsSignature = tasSignature();
        userStopped = false;
        stops = 0;
        runLogPending = true;
        spent = true;
        heapStopped = false;
        chainTooBig = false;
        beamsTooBig = false;
        planTooBig = false;
        planNever = false;
        RouteHeap.mark();
        shareAtStart = heapShare.getAsDouble();
        firstFoundNanos = 0L;
        synchronized (stages) {
            stages.setLength(0);
        }
        if (!away) launchTrim(human, startPos, from);
        else if (!startsHelper(first, startPos)) searchesInside();
    }

    private String trimRefusal(int first, int last) {
        if (first < 0 || last >= inputData.size() || last <= first) return "Pick at least two ticks from Start to End";
        if (isEnd(last) || (endRowId >= 0 && endIndex() >= first && endIndex() <= last)) return "There is a goal without a route between Start and End";
        return rowsRefusal(first, last, false);
    }

    private String rowsRefusal(int first, int last, boolean presses) {
        InputRow template = inputData.get(first);
        for (int i = first; i <= last; i++) {
            InputRow r = inputData.get(i);
            boolean button = r.isKeyActive(InputRow.Key.RIGHT_CLICK) && pressesIn(i, i);
            if (button && !presses) {
                return String.format(Locale.ROOT, "Tick %d presses a button. Set Buttons to Press, or leave that tick out", i + 1);
            }
            if (r.isKeyActive(InputRow.Key.LEFT_CLICK) || !button && r.isKeyActive(InputRow.Key.RIGHT_CLICK)
                    || r.isKeyActive(InputRow.Key.CLOSE_INVENTORY)) {
                return String.format(Locale.ROOT, "Tick %d has a click in it. Set Start after it or End before it", i + 1);
            }
            if (r.isTeleportEnabled()) return String.format(Locale.ROOT, "Tick %d teleports. Set Start after it or End before it", i + 1);
            if (!r.sameEffects(template) || r.getHotbarSlot() != template.getHotbarSlot()) {
                return String.format(Locale.ROOT, "Tick %d changes effects or the hotbar slot. Set Start after it or End before it", i + 1);
            }
        }
        return null;
    }

    private ConstraintGoal trimGoal(int next, RouteProbe end) {
        List<Constraint> own = new ArrayList<Constraint>();
        TickConstraints tc = next < inputData.size() ? solverState.tickConstraintsOrNull(next) : null;
        if (tc != null) {
            for (Constraint c : tc.getConstraints()) {
                if (ConstraintGoal.counts(c)) own.add(c.copy());
            }
        }
        boolean place = new ConstraintGoal(own).hasPlace();
        if (!place) {
            if (!end.onGround) return null;
            own.add(Constraint.range(Constraint.Field.X, end.position.x - TRIM_REACH, end.position.x + TRIM_REACH, true, true));
            own.add(Constraint.range(Constraint.Field.Z, end.position.z - TRIM_REACH, end.position.z + TRIM_REACH, true, true));
        }
        if (!ConstraintGoal.hasHeight(own)) {
            own.add(Constraint.range(Constraint.Field.Y, end.position.y - TRIM_HEIGHT, end.position.y + TRIM_HEIGHT, true, true));
        }
        return new ConstraintGoal(own);
    }

    private void launchTrim(final List<InputRow> human, final Vec3dCore startPos, final FastRoute.Start from) {
        final FastRoute read = fast;
        final int index = searchEnd;
        final RouteSearch.Patches patches = searchPatches;
        final ConstraintGoal g = goal;
        final InputRow template = human.get(0);
        feedTemplate = template;
        feedCame = turnBefore(index);
        workerError = null;
        portfolioStopped = false;
        shortener = null;
        compressor = null;
        wave = null;
        trimCovered = false;
        trimChained = false;
        noWorldRead = false;
        worker = crew.thread("pkc-route-shorten", () -> {
            FastRoute f = read != null ? read : worldFor(from, g.region(), patches, index);
            if (f != null) trimWorker(human, f, index, patches, g, template, startPos);
        });
        worker.start();
    }

    private FastRoute worldFor(FastRoute.Start from, AABB region, RouteSearch.Patches patches, int row) {
        long t0 = System.nanoTime();
        SimTrace.enter("snapshot");
        try {
            FastRoute f = mc.runOnServerThread(() -> FastRoute.build(mc, from, region, patches, row, MAX_TICKS));
            noWorldRead = f == null;
            fast = f;
            stage("snapshot", t0, 0, 0);
            return f;
        } catch (Throwable t) {
            workerError = failure(t);
            return null;
        } finally {
            SimTrace.enter(null);
        }
    }

    private void pollTrim() {
        boolean changed = tasSignature() != rowsSignature;
        if (changed) {
            stopPortfolio();
            RouteShortener sh = shortener;
            if (sh != null) sh.cancel();
            RouteCompressor rcx = compressor;
            if (rcx != null) rcx.cancel();
        }
        elapsedNanos = System.nanoTime() - trimStarted;
        RouteShortener sh = shortener;
        if (sh != null && sh.current() != null) depth = sh.current().depth();
        WaveRoute w = wave;
        if (w != null) depth = w.depth();
        RouteCompressor rc = compressor;
        if (rc != null) {
            int len = rc.length();
            if (len > 0 && len < trimTicks()) trimBest = len;
        }
        if (!changed) publishTrim();
        if (worker != null && worker.isAlive()) return;
        if ((!portfolioStopped || userStopped) && tasSignature() == rowsSignature) publishTrim();
        if (changed) {
            backJob = null;
            checkJob = null;
        }
        if (backJob != null || checkJob != null || !changed && (rowsBack != null || afterJob != null || checksInSteps) && feed.waiting()) return;
        compressor = null;
        shortener = null;
        if (noWorldRead) {
            noFastWorld = true;
            fail("Improve does not work on this Minecraft version yet");
            return;
        }
        if (liveTicks > 0) {
            trimBest = liveTicks;
            if (!changed) offerCalmerPath(trimFirst);
            takenBack = changed;
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (tasSignature() != rowsSignature) {
            fail("Stopped: the TAS changed");
            return;
        }
        if (calmsRest) {
            liveTicks = trimFrom;
            foundTicks = trimFrom;
            insertedAt = trimFirst;
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (workerError != null) {
            fail("Shortening failed: " + workerError);
            return;
        }
        fail("No shorter path found");
    }

    public static final class PathChoice {
        private final List<Path> paths = new ArrayList<Path>();
        private int first;
        private int lead;
        private int shown;

        public int count() {
            return paths.size();
        }

        public int ticks(int path) {
            return paths.get(path).rows.size() - lead;
        }

        public double turned(int path) {
            return paths.get(path).turns[1];
        }

        public double largest(int path) {
            return paths.get(path).turns[2];
        }

        public int shown() {
            return shown;
        }
    }

    private static final class Path {
        final double[] turns;
        final List<InputRow> rows;
        final List<InputRow> after;
        final List<BlockOverride> overrides;
        final int ticksBack;

        Path(double[] turns, List<InputRow> rows, List<InputRow> after, List<BlockOverride> overrides, int ticksBack) {
            this.turns = turns;
            this.rows = rows;
            this.after = after;
            this.overrides = overrides;
            this.ticksBack = ticksBack;
        }
    }

    private final class LongerJob {
        final int first;
        final List<InputRow> shortest;
        final double[] now;
        final CalmerLength.Result longer;
        final Thread thread;
        volatile RowsBack.Fit fit;

        LongerJob(int first, List<InputRow> shortest, double[] now, CalmerLength.Result longer, RowsBack back, ConstraintGoal goal,
                  java.util.function.BooleanSupplier stopped) {
            this.first = first;
            this.shortest = shortest;
            this.now = now;
            this.longer = longer;
            thread = crew.urgent("pkc-route-back", () -> fit = back.fit(Collections.singletonList(longer.rows), goal::reached, stopped));
            thread.start();
        }
    }

    private PathChoice pathChoice;
    private LongerJob longerJob;
    private final RouteJoint.Memory written = new RouteJoint.Memory();
    private RouteJoint joining;
    private Checkpoint joinStart;
    private ConstraintGoal joinBetween;
    private int joinLead;
    private long joinSignature;
    private int turnedBefore;

    public PathChoice pathChoice() {
        return phase == Phase.FOUND && pathChoice != null && tasSignature() == rowsSignature ? pathChoice : null;
    }

    private void offerCalmerPath(int first) {
        CalmerLength.Result longer = feed.longer();
        if (longer == null || fast == null || longer.rows.size() <= liveTicks || first + liveTicks > inputData.size()) return;
        List<InputRow> shortest = copies(inputData.getRows().subList(first, first + liveTicks));
        double[] now = waveOn(feedTemplate).turns(shortest);
        if (!CalmerLength.worthATick(longer.turns, now) || verify(longer.rows) != null) return;
        RowsBack back = rowsBack;
        if (back == null) {
            offerPath(first, shortest, now, longer.rows, longer.turns, null);
            return;
        }
        back.start(fast);
        longerJob = new LongerJob(first, shortest, now, longer, back, goal, () -> rowsBack != back);
    }

    private void settleLonger() {
        LongerJob job = longerJob;
        if (job == null || job.thread.isAlive()) return;
        longerJob = null;
        if (phase != Phase.FOUND || tasSignature() != rowsSignature) return;
        if (backHeld && (job.fit == null || backCalm && !job.fit.calm())) return;
        offerPath(job.first, job.shortest, job.now, job.longer.rows, job.longer.turns, job.fit);
    }

    void offerPath(int first, List<InputRow> shortest, double[] now, List<InputRow> longer, double[] turns, RowsBack.Fit fit) {
        boolean later = mode == Mode.SHORTEN || spanFirst >= 0;
        int next = first + shortest.size();
        int kept = later && !isClosing(next) ? Math.min(RowsBack.touched(), inputData.size() - next) : 0;
        List<InputRow> after = copies(inputData.getRows().subList(next, next + kept));
        List<InputRow> moved = copies(longer);
        moved.addAll(copies(after));
        if (kept > 0) turnAfter(moved, longer.size(), first, shortest, longer, fit);
        List<InputRow> joined = copies(moved.subList(0, longer.size()));
        double[] seen = fit == null ? turns : waveOn(feedTemplate).turns(joined);
        if (fit != null && !CalmerLength.worthATick(seen, now)) return;
        List<BlockOverride> overrides = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        PathChoice choice = new PathChoice();
        choice.first = first;
        choice.paths.add(new Path(now, shortest, after, overrides, backTicks));
        choice.paths.add(new Path(seen, joined, copies(moved.subList(longer.size(), moved.size())),
                later ? shifted(overrides, first, next - 1, longer.size()) : overrides, fit == null ? 0 : fit.ticksAfter()));
        pathChoice = choice;
        rowsSignature = tasSignature();
    }

    private void rememberWritten() {
        if (insertedAt < 0 || insertedAt + liveTicks > inputData.size()) return;
        written.add(inputData.getRows().subList(insertedAt, insertedAt + liveTicks));
    }

    private int jointLead(int e) {
        if (!RouteJoint.ON || !fastModel || !isBlankLanding(e)) return 0;
        int lead = written.lead(inputData.getRows(), e);
        for (int i = 1; i < lead; i++) {
            TickConstraints at = solverState.tickConstraintsOrNull(e - i);
            if (at != null && !at.getConstraints().isEmpty()) lead = i;
        }
        return lead;
    }

    private void readJoint(int e) {
        if (joining != null) joining.cancel();
        joining = null;
        joinLead = 0;
        turnedBefore = 0;
        if (spanFirst < 0) return;
        int lead = jointLead(e);
        TickConstraints landing = solverState.tickConstraintsOrNull(e);
        if (lead == 0 || landing == null) return;
        joinStart = checkpointAt.apply(e - lead);
        joinBetween = new ConstraintGoal(landing.getConstraints());
        joinLead = joinStart == null ? 0 : lead;
        if (RouteJoint.fewer && joinLead > 0) feed.quickOnly();
    }

    private boolean smoothsJoint() {
        if (joinLead == 0 || stops > 1 || pressedAt >= 0 || fast == null && (remote == null || !remote.known())) return false;
        int next = searchEnd + liveTicks;
        if (next < inputData.size() && !isClosing(next)) return false;
        List<InputRow> all = inputData.getRows();
        List<InputRow> route = all.subList(searchEnd, next);
        if (joinLead + liveTicks > RouteJoint.MOST_TICKS || !RouteJoint.fewer && !RouteJoint.rough(route)) return false;
        int first = searchEnd - joinLead;
        List<InputRow> longer = null;
        CalmerLength.Result calmer = feed.longer();
        if (calmer != null && calmer.rows.size() > liveTicks && verify(calmer.rows) == null) {
            longer = copies(all.subList(first, searchEnd));
            longer.addAll(copies(calmer.rows));
        }
        joining = new RouteJoint(mc, simulator, joinStart, first, joinLead, copies(all.subList(first, next)), longer,
                searchPatches, joinBetween, goal, workerCount(), crew);
        joinLead = 0;
        joinSignature = rowsSignature;
        joining.begin();
        return true;
    }

    private boolean showJoint(RouteJoint done) {
        RouteJoint.Smooth shortest = done.calm();
        stage("joint [" + done.note() + "]", System.nanoTime(), 0, shortest == null ? 0 : done.lead);
        if (shortest == null || rowsSignature != joinSignature) return false;
        turnRows(done.first, done.lead, shortest.rows);
        forgetExact();
        RouteJoint.Smooth longer = done.longer();
        if (longer != null && CalmerLength.worthATick(longer.turns, shortest.turns)) {
            offerJoint(done.first, done.lead, shortest.rows, shortest.turns, longer.rows, longer.turns);
        }
        onUserChange.accept(done.first);
        rowsSignature = tasSignature();
        return true;
    }

    private void turnRows(int first, int lead, List<InputRow> rows) {
        List<InputRow> all = inputData.getRows();
        beforeJoint = copies(all.subList(first + lead, first + lead + liveTicks));
        if (rows.size() < lead + liveTicks) place(rows.subList(lead, rows.size()), "joint");
        List<InputRow> fresh = copies(rows);
        for (int i = 0; i < fresh.size(); i++) all.set(first + i, fresh.get(i));
        liveRows = rows.subList(lead, rows.size());
        turnedBefore = lead;
    }

    private void offerJoint(int first, int lead, List<InputRow> shortest, double[] shortTurns, List<InputRow> longer, double[] longerTurns) {
        List<BlockOverride> overrides = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        List<InputRow> none = Collections.emptyList();
        PathChoice choice = new PathChoice();
        choice.first = first;
        choice.lead = lead;
        choice.paths.add(new Path(shortTurns, shortest, none, overrides, 0));
        choice.paths.add(new Path(longerTurns, longer, none,
                shifted(overrides, searchEnd, searchEnd + liveTicks - 1, longer.size() - lead), 0));
        pathChoice = choice;
    }

    int turnedBefore() {
        return mode == Mode.ROUTE ? turnedBefore : 0;
    }

    private void turnAfter(List<InputRow> all, int next, int first, List<InputRow> shortest, List<InputRow> longer, RowsBack.Fit fit) {
        RowsBack back = rowsBack;
        if (back != null) back.putOld(all, next);
        double facing = back != null ? back.endYaw : played(shortest, searchStart, searchPatches, first).yaw;
        InputRow after = all.get(next);
        double shift = facing - played(longer, searchStart, searchPatches, first).yaw;
        if (shift != 0.0 && !after.isYawLocked()) after.setYaw((float) ((after.getYaw() == null ? 0.0 : after.getYaw()) + shift));
        if (fit != null) fit.write(all, 0);
    }

    private static List<InputRow> copies(List<InputRow> rows) {
        List<InputRow> out = new ArrayList<InputRow>(rows.size());
        for (InputRow r : rows) out.add(r.copy());
        return out;
    }

    public void showPath(int path) {
        PathChoice choice = pathChoice();
        if (choice == null || path == choice.shown || path < 0 || path >= choice.paths.size()) return;
        Path to = choice.paths.get(path);
        List<InputRow> fresh = copies(to.rows);
        int first = choice.first;
        int current = choice.ticks(choice.shown);
        int same = Math.min(current, fresh.size());
        List<InputRow> all = inputData.getRows();
        for (int i = 0; i < same; i++) all.set(first + i, fresh.get(i));
        if (fresh.size() > same) {
            all.addAll(first + same, fresh.subList(same, fresh.size()));
            solverState.onRowsInserted(first + same, fresh.size() - same, inputData.size());
        } else if (current > same) {
            List<Integer> drop = new ArrayList<Integer>(current - same);
            for (int i = first + current - 1; i >= first + same; i--) drop.add(i);
            inputData.removeRows(drop);
            solverState.onRowsRemoved(drop);
        }
        int next = first + fresh.size();
        for (int i = 0; i < to.after.size(); i++) all.set(next + i, to.after.get(i).copy());
        inputData.getBlockOverrides().replaceAll(to.overrides);
        choice.shown = path;
        liveTicks = fresh.size() - choice.lead;
        foundTicks = liveTicks;
        if (mode == Mode.SHORTEN) trimBest = fresh.size();
        liveRows = to.rows.subList(choice.lead, to.rows.size());
        backTicks = to.ticksBack;
        if (spanFirst >= 0) spanCurrent = liveTicks;
        if (mode == Mode.ROUTE) rememberWritten();
        onUserChange.accept(first);
        rowsSignature = tasSignature();
        resultNoted = false;
    }

    private void replaceTrim(List<InputRow> rows) {
        final List<InputRow> fresh = new ArrayList<InputRow>(rows.size());
        for (InputRow r : rows) fresh.add(r.copy());
        final Checkpoint cp = searchStart;
        final RouteSearch.Patches p = searchPatches;
        final int first = trimFirst;
        float newYaw = played(fresh, cp, p, first).yaw;
        int current = liveTicks > 0 ? liveTicks : trimFrom;
        int last = trimFirst + current - 1;
        double pitchSum = pitchOf(trimFirst, current);
        List<InputRow> all = inputData.getRows();
        if (freesMiddle) {
            solverState.clearConstraintsInRange(trimFirst + 1, last);
            freesMiddle = false;
        }
        int m = fresh.size();
        int cut = current - m;
        for (int i = 0; i < m; i++) all.set(trimFirst + i, fresh.get(i));
        List<Integer> drop = new ArrayList<Integer>(cut);
        for (int i = last; i >= trimFirst + m; i--) drop.add(i);
        inputData.removeRows(drop);
        solverState.onRowsRemoved(drop);
        keepLater(trimFirst + m, newYaw, pitchSum);
        steerBack(rows, trimFirst);
        shiftOverrides(trimFirst, last, m);
        liveTicks = m;
        trimBest = m;
        insertedAt = trimFirst;
        foundTicks = m;
        failure = null;
        onUserChange.accept(trimFirst);
    }

    private void shiftOverrides(int first, int last, int kept) {
        BlockOverrides overrides = inputData.getBlockOverrides();
        if (overrides == null || overrides.isEmpty()) return;
        overrides.replaceAll(shifted(overrides.all(), first, last, kept));
    }

    static List<BlockOverride> shifted(List<BlockOverride> rows, int first, int last, int kept) {
        int cut = last - first + 1 - kept;
        int keptEnd = first + kept;
        int after = last + 2;
        List<BlockOverride> next = new ArrayList<BlockOverride>(rows.size());
        for (BlockOverride o : rows) {
            int s = o.startTick;
            int e = o.endTick;
            boolean inside = s >= keptEnd + 1 && s < after && e != BlockOverride.NO_END && e < after;
            if (inside) {
                next.add(o);
                continue;
            }
            int ns = s >= after ? s - cut : Math.min(s, keptEnd + 1);
            int ne = e == BlockOverride.NO_END ? e : e >= after ? e - cut : Math.min(e, keptEnd);
            next.add(ns == s && ne == e ? o : o.withTicks(ns, ne));
        }
        return next;
    }

    boolean isFar() {
        int last = inputData.size() - 1;
        int end = endIndex() >= 0 ? endIndex() : last >= 0 && isBlankLanding(last) ? last : solverState.getRouteEndTick();
        boolean closes = end >= 0 && end <= last && isBlankLanding(end);
        int start = closes ? end > 1 && isBlankLanding(end - 1) ? end - 1 : end : solverState.getRouteStartTick();
        Vec3dCore from = end < 0 || end > last || start < 0 ? null : placeAt.apply(start);
        TickConstraints at = from == null ? null : solverState.tickConstraintsOrNull(end);
        if (at == null || at.getConstraints().isEmpty()) return false;
        AABB to = new ConstraintGoal(at.getConstraints()).region();
        double x = Math.max(0.0, Math.max(to.min.x - from.x, from.x - to.max.x));
        double y = Math.max(0.0, Math.max(to.min.y - from.y, from.y - to.max.y));
        double z = Math.max(0.0, Math.max(to.min.z - from.z, from.z - to.max.z));
        return x * x + y * y + z * z > FAR * FAR;
    }

    public void windowShown(boolean solving) {
        boolean far = RouteHelper.ON && isFar();
        if (before != null && phase == Phase.IDLE && RouteHelper.changes(far)) {
            before.drop();
            beforeAsked = false;
        }
        if (RouteHelper.ON && mc.isReady() && RouteHelper.wanted(this::rulesVersion, remote != null || !isRunning(), far)) return;
        if (warmupStarted || !RouteWarmup.enabled() || isRunning() || solving || !mc.isReady()) return;
        warmupStarted = true;
        Thread t = warming.thread("warmup", "pkc-route-warmup", () -> {
            try {
                FastWorld probe = mc.runOnServerThread(() -> mc.snapshotFastWorld(0, 0, 0, 0, 0, 0,
                        Collections.<BlockPatch>emptyList()));
                if (probe == null || warmupCancel.get()) {
                    warmupNote = "warm-up skipped";
                    return;
                }
                long t0 = System.nanoTime();
                SimTrace.enter("warmup");
                int found = RouteWarmup.run(probe.rules(), RouteWarmup.DEFAULT_NANOS, RouteWarmup.threads(), warmupCancel);
                warmupNote = String.format(Locale.ROOT, "warm-up %d found in %.1fs%s", found, (System.nanoTime() - t0) / 1e9,
                        warmupCancel.get() ? ", cancelled" : "");
            } catch (Throwable e) {
                warmupNote = "warm-up failed: " + e;
            } finally {
                SimTrace.enter(null);
            }
        });
        t.start();
    }

    public void search() {
        if (!canSearch()) return;
        leaveSpan();
        press();
    }

    public void recalculate(int first, int last) {
        if (isRunning()) return;
        if (last < first && isEnd(first) && canSearch()) {
            search();
            return;
        }
        searchSpan(first, last);
    }

    void searchSpan(int first, int last) {
        if (isRunning()) return;
        ahead.pause();
        spanFirst = Math.max(0, first);
        spanRows = Math.max(0, last - first + 1);
        spanCap = Integer.MAX_VALUE;
        press();
        if (phase == Phase.RUNNING) rememberAfter(first, last + 1, searchPatches);
    }

    boolean pressesIn(int first, int last) {
        return !pressedIn(Math.max(0, first), Math.min(last, inputData.size() - 1)).isEmpty();
    }

    void improvePress(int first, int last) {
        fewer = true;
        searchSpan(first, last);
        fewer = false;
    }

    private List<BlockOverride> pressedIn(int first, int last) {
        List<BlockOverride> out = new ArrayList<BlockOverride>();
        if (inputData.getBlockOverrides() == null) return out;
        Set<Integer> levers = new HashSet<Integer>();
        for (BlockOverride o : inputData.getBlockOverrides().all()) {
            if (PressedBlocks.isLever(o.block)) levers.add(o.startTick);
        }
        for (BlockOverride o : inputData.getBlockOverrides().all()) {
            if (!PressedBlocks.isHatch(o.block) && !PressedBlocks.isLever(o.block)) continue;
            boolean atTheClick = o.endTick != BlockOverride.NO_END || o.player || levers.contains(o.startTick);
            boolean pressed = atTheClick ? clickedAt(first, last, o.startTick)
                    : clickedAt(first, last, o.startTick - PressedBlocks.STONE_TICKS) || clickedAt(first, last, o.startTick - PressedBlocks.WOODEN_TICKS);
            if (pressed) out.add(o);
        }
        return out;
    }

    private boolean clickedAt(int first, int last, int startTick) {
        for (int i = Math.max(first, startTick - 2); i <= Math.min(last, startTick - 1); i++) {
            if (inputData.get(i).isKeyActive(InputRow.Key.RIGHT_CLICK)) return true;
        }
        return false;
    }

    private List<BlockOverride> beforeOld(List<BlockOverride> live) {
        List<BlockOverride> out = new ArrayList<BlockOverride>(live.size());
        for (BlockOverride o : live) out.add(oldPress.contains(o) ? o.withTicks(NOT_YET, NOT_YET) : o);
        return out;
    }

    private List<BlockOverride> withoutOld(List<BlockOverride> live) {
        List<BlockOverride> out = new ArrayList<BlockOverride>(live);
        out.removeAll(oldPress);
        return out;
    }

    private void leaveSpan() {
        spanFirst = -1;
        forgetAfter();
        spanRows = 0;
        spanCap = Integer.MAX_VALUE;
    }

    private void press() {
        taken = takesOver() ? before.handOver(fastThreads) : null;
        endWarmup();
        mode = Mode.ROUTE;
        searchStartedNanos = System.nanoTime();
        String was = SimTrace.enter("setup");
        try {
            begin();
        } finally {
            SimTrace.enter(was);
            if (taken != null) taken.forget();
            taken = null;
        }
    }

    private boolean takesOver() {
        return before != null && before.handsOver() && !fewer && hint == null && openingRoute == null && goesAway()
                && (spanFirst < 0 || spanFirst == startIndex() && spanFirst + spanRows == endIndex()) && aheadSignature() == beforeSignature
                && pressesButtons.getAsBoolean() == beforePresses;
    }

    double coreSeconds() {
        return crew.coreSeconds();
    }

    void pause() {
        if (pausedAt != 0L || phase != Phase.RUNNING) return;
        pausedAt = System.nanoTime();
        crew.running().pause(true);
    }

    private void wake() {
        if (pausedAt == 0L) return;
        long slept = System.nanoTime() - pausedAt;
        pausedAt = 0L;
        searchStartedNanos += slept;
        if (findDeadline != Long.MAX_VALUE) findDeadline += slept;
        crew.running().pause(false);
    }

    void free(int threads) {
        wake();
        freedAt = System.nanoTime();
        mostThreads = 0;
        setFastThreads(threads);
        if (!limits()) crew.running().limit(0);
    }

    private void endWarmup() {
        if (before != null) before.drop();
        warmupCancel.set(true);
        if (warming.alive() > 0) warming.halt();
    }

    private boolean lastRunOver() {
        Thread w = worker;
        if (w == null || !w.isAlive()) return true;
        if (phase != Phase.RUNNING || userStopped) crew.running().halt();
        try {
            w.join(LAST_RUN_WAIT_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return !w.isAlive();
    }

    private void begin() {
        if (!lastRunOver()) {
            fail(STILL_STOPPING);
            return;
        }
        synchronized (stages) {
            stages.setLength(0);
        }
        firstFoundNanos = 0L;
        aheadRequest = null;
        insertedAt = -1;
        resetOffers(Integer.MAX_VALUE);
        userStopped = false;
        stops = 0;
        runLogPending = true;
        spent = true;
        heapStopped = false;
        chainTooBig = false;
        beamsTooBig = false;
        planTooBig = false;
        planNever = false;
        RouteHeap.mark();
        shareAtStart = heapShare.getAsDouble();
        joint = null;
        boolean span = spanFirst >= 0;
        oldPress = span ? pressedIn(spanFirst, spanFirst + spanRows - 1) : Collections.<BlockOverride>emptyList();
        String refused = span ? spanRefusal(spanFirst, spanFirst + spanRows - 1) : null;
        if (refused != null) {
            fail(refused);
            return;
        }
        ensureSimulated.run();
        int e = span ? spanFirst : startIndex();
        if (!span && e < endIndex()) joint = solverState.tickConstraints(e).copy().getConstraints();
        Checkpoint cp = checkpointAt.apply(e);
        if (cp == null) {
            fail("The simulation does not reach Start yet");
            return;
        }
        ConstraintGoal plain = span ? spanGoal(cp) : new ConstraintGoal(solverState.tickConstraintsOrNull(endIndex()).getConstraints());
        if (plain == null) {
            fail("End needs X or Z constraints, or rows before it that land there");
            return;
        }
        RouteProbe from = mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(cp);
            return RouteProbe.read(simulator);
        });
        Vec3dCore startPos = from.position;
        if (fastModel && !FastRoute.inReach(startPos, plain.region())) {
            fail(TOO_FAR);
            return;
        }
        String unloaded = RouteChunks.refusal(mc, startPos, plain.region());
        if (unloaded != null) {
            fail(unloaded);
            return;
        }
        startsInAir = inAir(from);
        goal = new ConstraintGoal(plain.constraints(), surfaceHint(plain.region(), startPos.y));
        searchPatches = span ? frozenPatches(live -> shifted(beforeOld(live), spanFirst, spanFirst + spanRows - 1, MAX_TICKS)) : frozenPatches();
        shutBelow = 0L;
        List<BlockOverride> live = inputData.getBlockOverrides() == null ? Collections.<BlockOverride>emptyList()
                : new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        searchOverrides = span ? shifted(beforeOld(live), spanFirst, spanFirst + spanRows - 1, MAX_TICKS) : live;
        stopPress();
        buttonPress = null;
        pressJob = null;
        pressBlocks = Collections.emptyList();
        pressedAt = -1;
        exactPressed = null;
        pressNote = "";
        nothingToPress = false;
        endAt = e;
        searchEnd = e;
        searchStart = cp;
        readJoint(e);
        replaced = 0;
        retryRow = -1;
        retries = null;
        stopProbe();
        probing = false;
        routeBound = null;
        planCovers = false;
        dropCarried();
        laneStop = false;
        laneBestTicks = 0;
        probeNote = "";
        stopStaged();
        stagedRows = null;
        stagedNote = "";
        stopFront();
        frontRows = null;
        frontNote = "";
        firstSource = "";
        wideStart = 0L;
        seedRows = openingRoute;
        seedSource = "probe";
        switchPending = false;
        rowsSignature = tasSignature();
        failure = null;
        expanded = 0;
        elapsedNanos = 0;
        baseExpanded = 0;
        baseElapsed = 0;
        depth = 0;
        deepest = 0;
        planned = null;
        search = null;
        fast = null;
        refusedSince = 0L;
        walkedAfterRefusal = false;
        refusalNoted = false;
        phase = Phase.RUNNING;
        resultNoted = false;
        gainTicks = 0;
        gainSeconds = 0.0;
        planHint = null;
        boolean started = startsKept(e) || startsHelper(e, startPos);
        List<InputRow> first = hint;
        hint = null;
        if (started) return;
        planHint = fewer || mode != Mode.ROUTE ? null : first;
        final long fieldStart = System.nanoTime();
        final Vec3dCore from0 = startPos;
        final AABB region = goal.region();
        if (fieldAsync && fastModel) {
            final FieldJob job = new FieldJob(e, cp, fieldStart);
            Thread t = crew.thread("pkc-route-field", () -> {
                SimTrace.enter("field");
                try {
                    job.field = mc.runOnServerThread(() -> DistanceField.build(worldGrid(), from0, region, FIELD_MARGIN, FIELD_BELOW,
                            new DistanceField.Costs()));
                } catch (Throwable x) {
                    job.error = x;
                } finally {
                    SimTrace.enter(null);
                }
            });
            job.thread = t;
            final FastRoute.Start start = mc.runOnServerThread(() -> FastRoute.Start.read(simulator, cp));
            job.look = lookAround(start, region, searchPatches, e, f -> job.fast = f);
            fieldJob = job;
            t.start();
            return;
        }
        fieldJob = null;
        String was = SimTrace.enter("field");
        field = DistanceField.build(worldGrid(), startPos, region, FIELD_MARGIN, FIELD_BELOW, new DistanceField.Costs());
        SimTrace.enter(was);
        finishBegin(e, cp, fieldStart, null);
    }

    private String oldRowsStay() {
        int best = feed.ticks();
        return best > 0 && best < Integer.MAX_VALUE
                ? String.format(Locale.ROOT, "The shortest new route has %d ticks, your %d ticks stay", best, spanRows)
                : String.format(Locale.ROOT, "No route of %d ticks or less found, your rows stay", spanRows);
    }

    private String spanRefusal(int first, int last) {
        if (last + 1 >= inputData.size()) return "End has to be a tick after Start";
        if (endRowId >= 0 && endIndex() >= first && endIndex() <= last) return "An unsearched goal lies between Start and End";
        return last < first ? null : rowsRefusal(first, last, pressesButtons.getAsBoolean());
    }

    private ConstraintGoal spanGoal(Checkpoint cp) {
        List<InputRow> old = new ArrayList<InputRow>(spanRows);
        for (int i = 0; i < spanRows; i++) old.add(inputData.get(spanFirst + i));
        RouteProbe end = played(old, cp, frozenPatches(), spanFirst);
        TickConstraints at = solverState.tickConstraintsOrNull(spanFirst + spanRows);
        ConstraintGoal own = at == null ? null : new ConstraintGoal(at.getConstraints());
        boolean place = own != null && own.hasPlace();
        if (!place && spanRows == 0) return null;
        trimEndYaw = end.yaw;
        spanCurrent = spanRows;
        if (place && (spanRows == 0 || !own.reached(end))) {
            if (fewer) spanCap = spanRows - 1;
            return own;
        }
        ConstraintGoal g = trimGoal(spanFirst + spanRows, end);
        if (g != null && g.reached(end)) spanCap = fewer ? spanRows - 1 : spanRows;
        return g;
    }

    private RouteProbe played(List<InputRow> rows, Checkpoint cp, RouteSearch.Patches p, int first) {
        return mc.runOnServerThread(() -> {
            try {
                simulator.restoreCheckpoint(cp);
                for (int i = 0; i < rows.size(); i++) {
                    simulator.setBlockPatches(p.at(first + i));
                    simulator.applyInput(rows.get(i));
                    simulator.tick();
                }
                return RouteProbe.read(simulator);
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
        });
    }

    private double pitchOf(int first, int count) {
        double sum = 0.0;
        for (int i = first; i < first + count; i++) {
            Float pitch = inputData.get(i).getPitch();
            if (pitch != null) sum += pitch;
        }
        return sum;
    }

    private double pitchMoved(int first, int count, List<InputRow> fresh) {
        Float at = pitchAt.apply(first);
        double from = at == null ? 0.0 : at;
        return pitchAfter(from, inputData.getRows().subList(first, first + count)) - pitchAfter(from, fresh);
    }

    private static double pitchAfter(double pitch, List<InputRow> rows) {
        double now = pitch;
        for (InputRow row : rows) {
            if (row.getPitch() != null) now = row.isPitchLocked() ? row.getPitch() : now + row.getPitch();
        }
        return now;
    }

    private void keepLater(int next, float newYaw, double pitchSum) {
        RowsBack back = rowsBack;
        if (back != null) {
            back.restore(inputData.getRows(), next);
            trimEndYaw = back.endYaw;
        }
        if (next < inputData.size() && !isClosing(next)) {
            InputRow after = inputData.get(next);
            double yawShift = (double) trimEndYaw - newYaw;
            if (yawShift != 0.0 && !after.isYawLocked()) {
                Float yaw = after.getYaw();
                after.setYaw((float) ((yaw == null ? 0.0 : yaw) + yawShift));
            }
            if (pitchSum != 0.0 && !after.isPitchLocked()) {
                Float pitch = after.getPitch();
                after.setPitch((float) ((pitch == null ? 0.0 : pitch) + pitchSum));
            }
        }
        trimEndYaw = newYaw;
    }

    private final class BackJob {
        final RouteFeed.Candidate candidate;
        final Thread thread;
        volatile RowsBack.Fit fit;

        BackJob(RowsBack back, RouteFeed.Candidate candidate, ConstraintGoal goal, java.util.function.BooleanSupplier stopped,
                java.util.function.BooleanSupplier patient) {
            this.candidate = candidate;
            List<List<InputRow>> choices = new ArrayList<List<InputRow>>(candidate.choices);
            if (!candidate.same) choices.add(candidate.plain);
            thread = crew.urgent("pkc-route-back", () -> fit = back.fit(choices, goal::reached, stopped, patient));
            thread.start();
        }
    }

    private final class AfterJob {
        final Thread thread;
        volatile RowsBack back;

        AfterJob(Supplier<RowsBack> reads) {
            thread = crew.urgent("pkc-route-after", () -> back = reads.get());
            thread.start();
        }
    }

    private void settleAfter() {
        AfterJob job = afterJob;
        if (job == null || job.thread.isAlive()) return;
        afterJob = null;
        rowsBack = job.back;
    }

    private final class CheckJob {
        final RouteFeed.Candidate candidate;
        final FastRoute.Check check;
        final long began = System.nanoTime();

        CheckJob(RouteFeed.Candidate candidate, FastRoute.Check check) {
            this.candidate = candidate;
            this.check = check;
        }

        boolean step() {
            return mc.runOnServerThread(() -> check.step(simulator, CHECK_STEP_NANOS));
        }
    }

    private RouteFeed.Candidate taken() {
        CheckJob job = checkJob;
        if (job == null) {
            RouteFeed.Candidate c = fitted();
            job = c == null ? null : checkFor(c);
            if (job == null) return c;
            checkJob = job;
            checksInSteps = true;
        }
        if (!job.step()) return null;
        checkJob = null;
        checked = job;
        return job.candidate;
    }

    private CheckJob checkFor(RouteFeed.Candidate c) {
        checked = null;
        if (CHECK_STEP_NANOS <= 0L || fast == null || c.plain.size() < CHECK_STEPS_FROM) return null;
        if (liveTicks > 0 && (c.same ? c.plain.size() > liveTicks : c.plain.size() >= liveTicks)) return null;
        RowsBack.Fit fit = backFit;
        List<InputRow> rows = fit != null ? fit.rows : c.choices.isEmpty() ? c.plain : c.choices.get(0);
        return new CheckJob(c, fast.new Check(searchStart, rows, searchPatches, searchEnd, goal));
    }

    private RouteFeed.Candidate fitted() {
        if (afterJob != null) return null;
        RowsBack back = rowsBack;
        if (back == null) return feed.take();
        BackJob job = backJob;
        if (job == null) {
            RouteFeed.Candidate c = feed.take();
            if (c != null && (fast == null || liveTicks == 0 && c.plain.size() > spanCap)) return c;
            if (c != null) back.start(fast);
            if (c == null) return null;
            final boolean keeps = KEEP_LATER && backHeld && c.plain.size() < liveTicks;
            backJob = new BackJob(back, c, goal, () -> rowsBack != back, () -> keeps && !portfolioStopped && !feed.waiting());
            return null;
        }
        if (job.thread.isAlive()) return null;
        backJob = null;
        backFit = job.fit;
        stage(back.note(), System.nanoTime(), job.candidate.plain.size(), job.candidate.plain.size());
        return job.candidate;
    }

    private boolean losesReturn(RouteFeed.Candidate c) {
        if (rowsBack == null || !backHeld) return false;
        if (c.plain.size() < liveTicks) return KEEP_LATER && backFit == null;
        return c.same && (backFit == null || backCalm && !backFit.calm());
    }

    private void steerBack(List<InputRow> rows, int first) {
        if (remote != null) {
            int next = first + rows.size();
            for (int i = 0; i < remoteAfter.size() && next + i < inputData.size(); i++) steer(inputData.get(next + i), remoteAfter.get(i));
            backTicks = remoteBack;
            return;
        }
        RowsBack back = rowsBack;
        if (back == null) return;
        RowsBack.Fit fit = backFit;
        backFit = null;
        backHeld = fit != null && fit.rows == rows;
        backCalm = backHeld && fit.calm();
        backTicks = backHeld ? fit.ticksAfter() : 0;
        if (backHeld) fit.write(inputData.getRows(), first);
    }

    private void forgetAfter() {
        afterJob = null;
        rowsBack = null;
        backJob = null;
        checkJob = null;
        checked = null;
        checksInSteps = false;
        backFit = null;
        backHeld = false;
        keptShown = false;
        backTicks = 0;
    }

    public int ticksBack() {
        return backTicks;
    }

    private void rememberAfter(int first, int next, RouteSearch.Patches patches) {
        forgetAfter();
        if (remote != null) return;
        if (!RowsBack.ON || !fastModel || next >= inputData.size() || isClosing(next)) return;
        Checkpoint end = checkpointAt.apply(next);
        RouteSearch.Patches was = frozenPatches();
        RouteSearch.Patches stays = oldPress.isEmpty() ? was : frozenPatches(this::beforeOld);
        Supplier<RowsBack> reads = !READS_BESIDE ? null
                : RowsBack.ask(mc, simulator, end, inputData.getRows(), first, next, patches, was, stays, placeAt);
        if (reads != null) afterJob = new AfterJob(reads);
        else rowsBack = RowsBack.of(mc, simulator, end, inputData.getRows(), first, next, patches, was, stays);
    }

    private void keepAfterSpan(int e, List<InputRow> rows, double pitchSum) {
        if (spanFirst < 0) return;
        keepLater(e + rows.size(), played(rows, searchStart, searchPatches, e).yaw, pitchSum);
        if (!oldPress.isEmpty()) {
            inputData.getBlockOverrides().replaceAll(withoutOld(inputData.getBlockOverrides().all()));
            oldPress = Collections.emptyList();
        }
        shiftOverrides(e, e + spanCurrent - 1, rows.size());
        spanCurrent = rows.size();
    }

    private Thread lookAround(FastRoute.Start start, AABB region, RouteSearch.Patches patches, int row, Consumer<FastRoute> ready) {
        Thread t = crew.thread("pkc-route-snapshot", () -> {
            SimTrace.enter("snapshot");
            long t0 = System.nanoTime();
            try {
                ready.accept(mc.runOnServerThread(() -> FastRoute.build(mc, start, region, patches, row, MAX_TICKS)));
                stage("snapshot", t0, 0, 0);
            } catch (RuntimeException ignored) {
            } finally {
                SimTrace.enter(null);
            }
        });
        t.start();
        return t;
    }

    private static final class FieldJob {
        final int end;
        final Checkpoint cp;
        final long started;
        Thread thread;
        Thread look;
        volatile DistanceField field;
        volatile FastRoute fast;
        volatile Throwable error;

        FieldJob(int end, Checkpoint cp, long started) {
            this.end = end;
            this.cp = cp;
            this.started = started;
        }
    }

    private static boolean over(Thread t) {
        if (t.isAlive()) {
            try {
                t.join(1L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        return !t.isAlive();
    }

    private boolean pollField() {
        FieldJob job = fieldJob;
        if (job == null) return false;
        if (!over(job.thread) || !over(job.look)) return true;
        fieldJob = null;
        if (!userStopped && (job.error != null || job.field == null)) {
            fail("Route search failed: " + job.error);
            return true;
        }
        if (userStopped) {
            fail("Stopped");
            return true;
        }
        if (tasSignature() != rowsSignature || startIndex() != endAt) {
            fail("Stopped: the TAS changed");
            return true;
        }
        field = job.field;
        String was = SimTrace.enter("setup");
        try {
            finishBegin(job.end, job.cp, job.started, job.fast);
        } finally {
            SimTrace.enter(was);
        }
        return true;
    }

    private void finishBegin(int e, Checkpoint cp, long fieldStart, FastRoute seen) {
        fieldNanos = System.nanoTime() - fieldStart;
        stage("field", fieldStart, 0, 0);
        readRetryRows();
        boolean capped = startsInAir && !retryRange().isEmpty();
        probing = capped && fastModel;
        engineFirst = RouteEngine.ON && fastModel && pressedAt < 0;
        if (probing) {
            startAt(e, cp, Long.MAX_VALUE, seen);
            if (fast != null) startProbe();
        } else {
            startAt(e, cp, capped ? System.nanoTime() + airFirstNanos : Long.MAX_VALUE, seen);
        }
        startPress();
        settle();
    }

    private void startProbe() {
        String was = SimTrace.enter("probe setup");
        try {
            launchProbe();
        } finally {
            SimTrace.enter(was);
        }
    }

    private void launchProbe() {
        List<Integer> order = retryOrder();
        List<RetryRow> rows = new ArrayList<RetryRow>();
        for (int row : order) {
            RetryRow r = retryStart(row);
            if (r != null) rows.add(r);
        }
        if (rows.isEmpty()) return;
        RetryProbe p = new RetryProbe(rows, baseConfig(), goal, searchPatches);
        synchronized (frontLock) {
            RetryProbe had = probe;
            if (had != null && had.foundRows != null) return;
            probe = p;
        }
        Thread t = crew.thread("pkc-route-probe", p);
        t.start();
    }

    private void stopProbe() {
        RetryProbe p = probe;
        probe = null;
        if (p == null) return;
        p.stop();
        if (probeNote.isEmpty()) probeNote = p.note.isEmpty() ? "no route" : p.note;
    }

    private String liveProbeNote() {
        RetryProbe p = probe;
        if (p == null) return probeNote;
        synchronized (p.trail) {
            return p.note.isEmpty() ? "running" : "running, " + p.note;
        }
    }

    private boolean probeLands() {
        RetryProbe p = probe;
        return p != null && p.foundAt != 0L;
    }

    private boolean probeWins(long began) {
        RetryProbe p = probe;
        long at = p == null ? 0L : p.foundAt;
        return at != 0L && (p.source.endsWith(KNOWN) || System.nanoTime() - at > probeGrace(at - began));
    }

    private static long probeGrace(long past) {
        return Math.min(PROBE_MOST_NANOS, (long) (PROBE_WAITS * Math.max(0L, past)));
    }

    private boolean switchReady() {
        RetryProbe p = probe;
        if (p == null || feed.ticks() > 0) return false;
        long at = p.foundAt;
        if (at != 0L && p.source.endsWith(KNOWN)) return true;
        if (at != 0L && p.source.startsWith("retry") && frontCheapLeft > 0 && !engineJoined) return false;
        long most = engineJoined ? Math.max(PROBE_GRACE_NANOS, probeGrace(at - searchStartedNanos)) : PROBE_GRACE_NANOS;
        return at != 0L && System.nanoTime() - at > most;
    }

    private final class RetryProbe implements Runnable {
        final List<RetryRow> rows;
        final RouteSearchConfig config;
        final ConstraintGoal g;
        final RouteSearch.Patches patches;
        volatile boolean stopped;
        volatile RouteSearch search;
        volatile RouteLander lander;
        volatile long foundAt;
        volatile int foundRow = -1;
        volatile Checkpoint foundCp;
        volatile FastRoute foundFast;
        volatile List<InputRow> foundRows;
        volatile String note = "";
        volatile String source = "probe";
        final StringBuilder trail = new StringBuilder();

        RetryProbe(List<RetryRow> rows, RouteSearchConfig config, ConstraintGoal g, RouteSearch.Patches patches) {
            this.rows = rows;
            this.config = config;
            this.g = g;
            this.patches = patches;
        }

        void stop() {
            stopped = true;
            RouteSearch s = search;
            if (s != null) s.cancel();
            RouteLander l = lander;
            if (l != null) l.close();
        }

        @Override
        public void run() {
            SimTrace.enter("probe");
            try {
                while (!stopped && config.rests.getAsBoolean()) {
                    Thread.sleep(LANE_POLL_MILLIS);
                }
                long budget = probeFirstPass && retryNanos > PROBE_FIRST_PASS_NANOS ? PROBE_FIRST_PASS_NANOS : retryNanos;
                while (!stopped && foundRows == null) {
                    for (int i = 0; i < rows.size() && !stopped && foundRows == null; i++) {
                        attempt(rows.get(i), budget);
                    }
                    if (budget >= PROBE_MAX_ROW_NANOS) break;
                    budget = budget < retryNanos ? retryNanos : Math.min(PROBE_MAX_ROW_NANOS, budget * 2);
                }
            } catch (Throwable t) {
                note = "probe stopped: " + t;
            } finally {
                SimTrace.enter(null);
            }
        }

        private void attempt(RetryRow at, long budget) {
            final int row = at.row;
            final Checkpoint cp = at.cp;
            final InputRow template = at.template;
            final FastRoute.Start start0 = at.start;
            final AABB region = g.region();
            SimTrace.enter("probe setup");
            FastRoute f = mc.runOnServerThread(() -> FastRoute.build(mc, start0, region, patches, row, MAX_TICKS));
            SimTrace.enter("probe");
            if (f == null || stopped) return;
            FastWorld[] timeline = f.timeline(patches, row, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            RouteLander l = new RouteLander(new WaveRoute(base, f.start, g, field, template).timeline(timeline), PROBE_LANDERS);
            lander = l;
            boolean extended = budget >= retryNanos;
            try {
                long rowStart = System.nanoTime();
                long rowEnd = rowStart + budget;
                for (int k = 0; k < PORTFOLIO.length && !stopped && foundRows == null; k++) {
                    long slice = rowEnd - System.nanoTime();
                    if (slice <= 0L) break;
                    RouteSearchConfig c = memberConfig(config, k);
                    RouteSearch m = new RouteSearch(f.sim, f.start, row, template, g, c, patches);
                    m.setWorkers(f.workers(probeWorkers()));
                    search = m;
                    if (stopped) m.cancel();
                    long end = System.nanoTime() + slice;
                    while (!stopped) {
                        long left = end - System.nanoTime();
                        if (left <= 0L && !extended && (!m.nearMisses().isEmpty() || l.tries() > 0)) {
                            extended = true;
                            rowEnd = rowStart + retryNanos;
                            end = rowEnd;
                            left = end - System.nanoTime();
                        }
                        if (left <= 0L) break;
                        long ran = System.nanoTime();
                        m.run(Math.min(feed.ticks() == 0 ? FIRST_SLICE_NANOS : LANDER_SLICE_NANOS, left));
                        long rest = smallCrew() ? giveWay(System.nanoTime() - ran) : 0L;
                        end += rest;
                        rowEnd += rest;
                        l.offer(m.nearMisses());
                        List<InputRow> hit = m.status() == RouteSearch.Status.FOUND ? m.rows() : l.best();
                        if (hit != null) {
                            found(row, cp, hit, m.status() == RouteSearch.Status.FOUND ? "p" + k : l.note());
                            break;
                        }
                        if (m.status() != RouteSearch.Status.RUNNING) break;
                    }
                    if (m.status() == RouteSearch.Status.RUNNING) {
                        m.cancel();
                        m.run(1_000_000L);
                    }
                }
            } finally {
                RouteSearch last = search;
                synchronized (trail) {
                    trail.append(String.format(Locale.ROOT, "%s%d %.0fs(%s, depth %d, expanded %d, misses %d, tries %d)",
                            trail.length() == 0 ? "" : " ", row + 1, (extended ? Math.max(budget, retryNanos) : budget) / 1e9,
                            last == null ? "-" : last.status().name().toLowerCase(Locale.ROOT), last == null ? 0 : last.depth(),
                            last == null ? 0L : last.expanded(), last == null ? 0 : last.nearMisses().size(), l.tries()));
                    if (foundRows == null) note = "no route: " + trail;
                }
                l.close();
                lander = null;
            }
        }

        private synchronized void found(int row, Checkpoint cp, List<InputRow> hit, String how) {
            if (foundRows != null) return;
            source = how.startsWith("front") ? "retry " + how : "probe";
            foundRow = row;
            foundCp = cp;
            foundRows = hit;
            note = String.format(Locale.ROOT, "tick %d: %d ticks by %s after %s", row + 1, hit.size(), how, trail);
            foundAt = System.nanoTime();
            RetryRow at = retryStart(row);
            if (at != null) lookAround(at.start, goal.region(), searchPatches, row, f -> foundFast = f);
        }
    }

    private RouteSearch narrowRacer(RouteSearchConfig config, int index, InputRow template, ConstraintGoal g,
                                    RouteSearch.Patches patches) {
        if (!raceWidths || config.beamWidth <= NARROW_BEAM || workerCount() < 4) return null;
        RouteSearchConfig c = memberConfig(config, 0);
        c.beamWidth = NARROW_BEAM;
        c.maxTicks = config.maxTicks;
        int share = Math.max(1, mainWorkers() / 3);
        RouteSearch n = new RouteSearch(fast.sim, fast.start, index, template, g, c, patches);
        n.setWorkers(fast.workers(share));
        return n;
    }

    private RouteSearch race(final RouteSearch wide, final RouteSearch narrow, final long nanos) throws InterruptedException {
        wide.setWorkers(fast.workers(Math.max(1, mainWorkers() - Math.max(1, mainWorkers() / 3))));
        racePartner = narrow;
        Thread t = crew.thread("pkc-route-narrow", () -> {
            SimTrace.enter("p0 narrow");
            try {
                runSliced(narrow, nanos, wide);
            } finally {
                SimTrace.enter(null);
            }
        });
        t.start();
        try {
            runSliced(wide, nanos, narrow);
        } finally {
            if (narrow.status() == RouteSearch.Status.RUNNING && wide.status() == RouteSearch.Status.FOUND) narrow.cancel();
            if (portfolioStopped) narrow.cancel();
            t.join();
            racePartner = null;
        }
        boolean w = wide.status() == RouteSearch.Status.FOUND;
        boolean n = narrow.status() == RouteSearch.Status.FOUND;
        if (n && (!w || narrow.rows().size() < wide.rows().size())) return narrow;
        if (narrow.status() == RouteSearch.Status.RUNNING) {
            narrow.cancel();
            narrow.run(1_000_000L);
        }
        return wide;
    }

    private int probeWorkers() {
        return Math.max(1, workerCount() / 2);
    }

    private int mainWorkers() {
        int n = probing ? Math.max(1, workerCount() - probeWorkers()) : workerCount();
        return Math.max(1, n - stagedShare - frontShare);
    }

    private static String widestBeam(java.util.Collection<String> tasks) {
        String best = null;
        int width = 0;
        for (String t : tasks) {
            if ("hop".equals(t) || "retry".equals(t)) continue;
            int w = Integer.parseInt(t.split(":")[0]);
            if (w > width) {
                width = w;
                best = t;
            }
        }
        return best;
    }

    private int landerThreads() {
        if (LANDER_THREADS_SET > 0) return LANDER_THREADS_SET;
        return Math.max(LANDER_THREADS, Math.min(8, workerCount() / 4));
    }

    private int frontBeamWorkers(int width) {
        if (FRONT_BEAM_WORKERS > 0) return FRONT_BEAM_WORKERS;
        if (workerCount() < 16 || width < 1000) return 1;
        return Math.min(6, workerCount() / 6);
    }

    private int frontLaneCount() {
        if (frontLanes > 0) return frontLanes;
        int total = leadingWorkers();
        return total >= 16 ? 4 : total >= Math.min(8, FRONT_TWO_FROM) ? 2 : 1;
    }

    private void startFront(final int index, final InputRow template, final ConstraintGoal g, final RouteSearch.Patches patches) {
        final FastRoute f = fast;
        if (!frontEnabled || f == null || field == null) return;
        final Object run = new Object();
        routeBound = null;
        planCovers = false;
        frontRun = run;
        frontRows = null;
        frontSource = "";
        frontNote = "";
        hopLater = null;
        hopFirstSims = 0L;
        final int lanes = frontLaneCount();
        final java.util.concurrent.ConcurrentLinkedQueue<String> tasks = new java.util.concurrent.ConcurrentLinkedQueue<String>();
        tasks.add("hop");
        List<String> tailTasks = new ArrayList<String>();
        if (tails) for (String b : TAIL_BEAMS.split(",")) if (!b.trim().isEmpty()) tailTasks.add("tails:" + b.trim());
        for (String b : FRONT_BEAMS.split(",")) if (!b.trim().isEmpty()) tasks.add(b.trim());
        final StringBuffer note = new StringBuffer();
        final List<String> cheap = new ArrayList<String>();
        for (String task : tasks) if (cheap.size() < 2) cheap.add(task);
        final java.util.concurrent.atomic.AtomicInteger cheapLeft = new java.util.concurrent.atomic.AtomicInteger(cheap.size());
        frontCheapLeft = cheap.size();
        final List<java.util.Queue<String>> queues = new ArrayList<java.util.Queue<String>>();
        String widest = widestBeam(tasks);
        String wide = FRONT_WIDE_LANE && lanes >= 2 && lanes < tasks.size() ? widest : null;
        if (wide != null) tasks.remove(wide);
        for (int i = wide == null ? 0 : 1; i < lanes; i++) queues.add(tasks);
        if (wide != null) {
            java.util.Queue<String> own = new java.util.concurrent.ConcurrentLinkedQueue<String>();
            own.add(wide);
            queues.add(own);
        }
        tailLater = null;
        tailRun = run;
        tailWarm = lanes >= 4;
        java.util.Queue<String> tailQueue = null;
        if (!tailTasks.isEmpty()) {
            java.util.Queue<String> own = new java.util.concurrent.ConcurrentLinkedQueue<String>(tailTasks);
            for (int i = 0; i < tailTasks.size(); i++) {
                queues.add(own);
                tailLanes.incrementAndGet();
            }
            tailQueue = own;
        }
        if (plans) {
            java.util.Queue<String> own = new java.util.concurrent.ConcurrentLinkedQueue<String>();
            own.add(PLAN_TASK);
            queues.add(own);
            tailLanes.incrementAndGet();
            if (LOOSE_THREADS > 0) {
                queues.add(new java.util.concurrent.ConcurrentLinkedQueue<String>(java.util.Collections.singleton(LOOSE_TASK)));
                tailLanes.incrementAndGet();
            }
            if (RouteChainLane.ON) {
                queues.add(new java.util.concurrent.ConcurrentLinkedQueue<String>(java.util.Collections.singleton(CHAIN_TASK)));
                tailLanes.incrementAndGet();
                chainLanes.incrementAndGet();
            }
        }
        if (retryFront && fastModel && retryRow < 0 && !retryRange().isEmpty()) {
            java.util.Queue<String> own = new java.util.concurrent.ConcurrentLinkedQueue<String>();
            own.add("retry");
            queues.add(own);
        }
        final java.util.concurrent.atomic.AtomicInteger alive = new java.util.concurrent.atomic.AtomicInteger(queues.size());
        final long t0 = System.nanoTime();
        frontShare = frontTakesWorkers ? lanes
                : widest == null ? 0 : frontBeamWorkers(Integer.parseInt(widest.split(":")[0])) - 1;
        final RouteLander ownLander = !frontLander ? null
                : crew.make("front-lander", () -> new RouteLander(waveOn(template), workerCount() >= 16 ? 2 : 1));
        frontLand = ownLander;
        frontLandTraced = ownLander;
        for (int i = 0; i < queues.size(); i++) {
            final java.util.Queue<String> queue = queues.get(i);
            final boolean chaining = CHAIN_TASK.equals(queue.peek());
            final boolean tailing = queue == tailQueue || PLAN_TASK.equals(queue.peek()) || LOOSE_TASK.equals(queue.peek()) || chaining;
            final boolean waits = queue == tailQueue && i > 0 && queues.get(i - 1) == queue;
            boolean leads = PLAN_TASK.equals(queue.peek()) || LOOSE_TASK.equals(queue.peek()) || chaining;
            Thread t = crew.thread("front", "pkc-route-front-" + i, () -> {
                try {
                    if (waits) awaitTails(run);
                    for (String next; (next = nextFront(run, queue)) != null; ) {
                        final String task = next;
                        if (startsLate(task) && !awaitLate(run, t0)) continue;
                        List<InputRow> rows = crew.make(frontLane(task), () -> PLAN_TASK.equals(task) ? frontPlan(run, f, template, g, note)
                                : LOOSE_TASK.equals(task) ? frontLoose(run, f, template, g, note)
                                : CHAIN_TASK.equals(task) ? frontChain(run, f, template, g, note)
                                : task.startsWith("tails:") ? frontTails(run, f, task, index, template, g, patches, note)
                                : "hop".equals(task) ? frontHop(run, f, template, g, note)
                                : "retry".equals(task) ? frontRetry(run, g, patches, note)
                                : frontBeam(run, f, task, index, template, g, patches, note));
                        if (cheap.contains(task) && cheapLeft.decrementAndGet() == 0 && frontRun == run) frontCheapLeft = 0;
                        if (rows == null) continue;
                        synchronized (frontLock) {
                            if (frontRun == run && (frontRows == null || rows.size() < frontRows.size())) {
                                frontSource = "hop".equals(task) ? "front hop" : "front b" + task.split(":")[0];
                                frontRows = rows;
                            }
                        }
                    }
                } catch (Throwable e) {
                    note.append(" failed: ").append(e);
                } finally {
                    SimTrace.enter(null);
                    if (tailing) tailLanes.decrementAndGet();
                    if (chaining) chainLanes.decrementAndGet();
                    if (alive.decrementAndGet() == 0) {
                        if (ownLander != null) {
                            try {
                                long until = System.nanoTime() + FRONT_LANDER_WAIT_NANOS;
                                while (frontRun == run && !portfolioStopped && frontRows == null && ownLander.waiting() > 0
                                        && System.nanoTime() < until) {
                                    Thread.sleep(LANE_POLL_MILLIS);
                                    frontLanded(run, ownLander);
                                }
                                frontLanded(run, ownLander);
                            } catch (Throwable ignored) {
                            }
                            note.append(" lander[").append(ownLander.note()).append(", tries ").append(ownLander.tries()).append("]");
                            ownLander.close();
                            if (frontLand == ownLander) frontLand = null;
                        }
                        String done = String.format(Locale.ROOT, "%d lanes, %.1fs:%s", lanes, (System.nanoTime() - t0) / 1e9, note);
                        if (frontRun == run) {
                            frontShare = 0;
                            frontCheapLeft = 0;
                            frontNote = done;
                            frontRun = null;
                        } else if (frontNote.isEmpty()) {
                            frontNote = done;
                        }
                    }
                }
            });
            t.start();
        }
    }

    private static String frontLane(String task) {
        return PLAN_TASK.equals(task) ? "plan" : LOOSE_TASK.equals(task) ? "loose" : CHAIN_TASK.equals(task) ? "chain"
                : task.startsWith("tails:") ? "tails" : "hop".equals(task) ? "hop" : "retry".equals(task) ? "front-retry" : task.startsWith(NARROW_FRONT) ? "front-narrow" : "front-beam";
    }

    private void startRetryPlan(final InputRow template, final ConstraintGoal g) {
        final FastRoute f = fast;
        if (!frontEnabled || !plans || !tailCarry || !retryPlan || f == null || field == null) return;
        final Object run = new Object();
        routeBound = null;
        planCovers = false;
        tailLater = null;
        tailRun = run;
        tailLanes.incrementAndGet();
        Thread t = crew.thread("pkc-route-retry-plan", () -> {
            StringBuffer note = new StringBuffer();
            long t0 = System.nanoTime();
            try {
                while (RETRY_PLAN_WAITS && !endInAir && carriedPlanRuns() && tailsWanted(run)) Thread.sleep(TAIL_POLL_MILLIS);
                retryPlanAt = System.nanoTime();
                frontPlan(run, f, template, g, note);
            } catch (Throwable e) {
                note.append(" failed: ").append(e);
            } finally {
                SimTrace.enter(null);
                tailLanes.decrementAndGet();
                frontNote += String.format(Locale.ROOT, " | retry row plan, %.1fs:%s", (System.nanoTime() - t0) / 1e9, note);
            }
        });
        t.start();
    }

    private boolean carriedPlanRuns() {
        Object carried = carriedRun;
        return carried != null && planRun == carried;
    }

    private String nextFront(Object run, java.util.Queue<String> queue) {
        if (portfolioStopped) return null;
        String task = queue.peek();
        boolean wanted = task != null && (frontRun == run && frontRows == null || outlastsFirst(task) && tailsWanted(run));
        return wanted ? queue.poll() : null;
    }

    private static boolean startsLate(String task) {
        return LIMIT > 0 && WIDE_LATE_NANOS > 0L && !outlastsFirst(task) && !"hop".equals(task) && !task.startsWith(NARROW_FRONT);
    }

    private boolean awaitLate(Object run, long began) throws InterruptedException {
        while (System.nanoTime() - began < WIDE_LATE_NANOS) {
            if (portfolioStopped || frontRun != run || frontRows != null || feed.ticks() > 0) return false;
            Thread.sleep(LANE_POLL_MILLIS);
        }
        return true;
    }

    private static boolean outlastsFirst(String task) {
        return PLAN_TASK.equals(task) || LOOSE_TASK.equals(task) || CHAIN_TASK.equals(task) || task.startsWith("tails:");
    }

    private void awaitTails(Object run) throws InterruptedException {
        while (!tailWarm && feed.ticks() == 0 && frontRows == null && tailsWanted(run)) Thread.sleep(TAIL_POLL_MILLIS);
    }

    private boolean carriedIsOver() {
        long began = retryPlanAt;
        return began != 0L && System.nanoTime() - began > CARRIED_NANOS;
    }

    private boolean planWanted(Object run) {
        if (planTooBig || planTooFar()) return false;
        if (LIMIT > 0 && FAR_WITHOUT_PLAN && feed.ticks() >= CALM_TAKES_LONG && farAway()) return false;
        return tailsWanted(run) || !portfolioStopped && carriedRun == run && !carriedIsOver();
    }

    private boolean planTooFar() {
        PlanSearch far = planned;
        planNever |= far != null && far.firstPossibleTick() >= PLAN_NEVER_TICKS && chainLanes.get() > 0 && farAway();
        return planNever;
    }

    private int leadTicks(Object run) {
        List<InputRow> lead = carriedLead;
        return carriedRun == run && lead != null ? lead.size() : 0;
    }

    private void carryPlan(int row) {
        if (carriedRun == null || row >= endAt) return;
        List<InputRow> lead = new ArrayList<InputRow>(endAt - row);
        for (int i = row; i < endAt; i++) lead.add(inputData.get(i).copy());
        carriedLead = lead;
    }

    private void dropCarried() {
        carriedRun = null;
        retryPlanAt = 0L;
        carriedLead = null;
        carriedRows.set(null);
    }

    private void planRoute(Object run, List<InputRow> rows) {
        synchronized (frontLock) {
            if (carriedRun == run) {
                carryRoute(rows);
                return;
            }
            if (frontRun == run && frontRows == null) {
                frontSource = "plan";
                frontRows = rows;
                return;
            }
        }
        tailRoute(run, rows, "plan");
    }

    private void carryRoute(List<InputRow> rows) {
        synchronized (frontLock) {
            List<InputRow> had = carriedRows.get();
            if (had == null || rows.size() < had.size()) carriedRows.set(rows);
        }
    }

    private boolean carryPlanOver() {
        synchronized (frontLock) {
            if (frontRows != null) return false;
            carriedRun = planRun;
            return true;
        }
    }

    private List<InputRow> carriedRoute() {
        List<InputRow> lead = carriedLead;
        List<InputRow> rows = lead == null ? null : carriedRows.getAndSet(null);
        if (rows == null) return null;
        List<InputRow> whole = new ArrayList<InputRow>(lead.size() + rows.size());
        for (InputRow row : lead) whole.add(row.copy());
        whole.addAll(rows);
        return whole;
    }

    private boolean tailsWanted(Object run) {
        return !portfolioStopped && tailRun == run && (tailCarry || frontRun == run && frontRows == null);
    }

    private void tailRoute(Object run, List<InputRow> rows, String source) {
        synchronized (frontLock) {
            if (frontRun == run && frontRows == null) {
                frontSource = source;
                frontRows = rows;
                return;
            }
            List<InputRow> later = tailLater;
            if (tailRun == run && (later == null || rows.size() < later.size())) {
                tailSource = source;
                tailLater = rows;
            }
            WaveRoute loop = unlooping;
            if (loop != null && rows.size() < unloopTicks) loop.cancel();
        }
        if (tailRun == run && feed.ticks() > 0) submit(rows, source);
    }

    private List<InputRow> frontTails(final Object run, FastRoute f, String task, int index, InputRow template, ConstraintGoal g,
                                      RouteSearch.Patches patches, StringBuffer note) {
        SimTrace.enter("front tails");
        long t0 = System.nanoTime();
        String[] parts = task.split(":");
        int width = Integer.parseInt(parts[1]);
        long cap = Long.parseLong(parts[2]);
        TailSearch search = tailSearch(f, width, index, template, g, patches, () -> tailsWanted(run), rows -> tailRoute(run, rows, "front tails"));
        RouteSearch beam = search.beam();
        try {
            while (search.covered() && tailsWanted(run) && beam.simTicks() < cap && search.advance()) {
                if (feed.ticks() > 0) search.shorterThan(feed.ticks());
                if (SimTrace.ON && feed.ticks() == 0) traceSlice("tails " + width, beam, null);
            }
        } finally {
            search.close();
            tailWarm = true;
        }
        List<InputRow> best = search.best();
        note.append(String.format(Locale.ROOT, " tails %d[%s, depth %d, %.2fM sims, %s, %.1fs]", width,
                best == null ? "none" : best.size() + " ticks, " + search.how(), beam.depth(), beam.simTicks() / 1e6, search.note(),
                (System.nanoTime() - t0) / 1e9));
        return null;
    }

    private boolean engineSettles(int index, InputRow template, ConstraintGoal g, RouteSearch.Patches patches) throws InterruptedException {
        final FastRoute f = fast;
        boolean far = f != null && RouteChainLane.clearlyLong(planStart(f, template), g);
        if (f == null || field == null || far && !RouteEngine.LONG_ON) {
            engineFirst = false;
            return false;
        }
        if (!far && ENGINE_LOOKS) {
            FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
            far = RouteChainLane.looksLong(timeline != null ? timeline[0] : f.world, timeline, planStart(f, template), g, () -> portfolioStopped);
        }
        engineTooFar = false;
        longAlone = ENGINE_LONG_NANOS;
        if (!far && engineSettles(index, template, g, patches, f, false)) return true;
        if (!far && !engineTooFar || portfolioStopped) return portfolioStopped;
        engineTooFar = false;
        engineFirst = true;
        return engineSettles(index, template, g, patches, f, true);
    }

    private boolean engineSettles(int index, InputRow template, ConstraintGoal g, RouteSearch.Patches patches, FastRoute f, boolean far) throws InterruptedException {
        final long began = System.nanoTime();
        final FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        final FastWorld base = timeline != null ? timeline[0] : f.world;
        final WaveRoute build = new WaveRoute(base, f.start, g, field, template).timeline(timeline);
        final RouteEngine.Task task = new RouteEngine.Task(base, timeline, planStart(f, template), g, far ? ENGINE_LONG_THREADS : ENGINE_THREADS, () -> feed.ticks(), () -> portfolioStopped || engineProven || engineTooFar || far && engineOutdone(),
                work -> crew.thread(ENGINE_HELPS, "pkc-route-engine-beside", work));
        engineSettled = 0;
        engineProven = false;
        engineRows = null;
        stagedOpened = false;
        engineAlone = true;
        engineShortest = Integer.MAX_VALUE;
        outdoneSince = 0L;
        final RouteEngine own = far ? RouteEngine.freshLong() : RouteEngine.fresh();
        final List<InputRow> near = planHint;
        planHint = null;
        if (near != null && build.lands(near)) engineShows(near);
        final List<InputRow> known = engineRows;
        Thread t = crew.thread(ENGINE_TASK, "pkc-route-engine", () -> {
            SimTrace.enter("engine");
            try {
                boolean settled = own.search(task, (keys, yaws) -> engineLands(build, keys, yaws));
                if (settled && !portfolioStopped && engineAlone) engineSettled = feed.ticks();
                stage(settled ? "engine settled" : "engine", began, 0, feed.ticks());
            } finally {
                SimTrace.enter(null);
            }
        });
        t.start();
        boolean stages = far && !ENGINE_FAR_STAGES || staged != null;
        long stagedPast = 0L;
        while (t.isAlive() && engineRows == known && (stagedRows == null || !far && known == null && engineCatchesUp(System.nanoTime() - began, stagedPast)) && !probeWins(began) && (far || own.firstPossibleTick() < ENGINE_FAR)
                && engineWaits(System.nanoTime() - began, far ? longAlone : probing ? ENGINE_STAGED_NANOS : middling(own) ? ENGINE_PATIENT_NANOS : staged != null ? ENGINE_STAGES_NANOS : ENGINE_ALONE_NANOS)) {
            t.join(LANE_POLL_MILLIS);
            if (stagedPast == 0L && stagedRows != null) {
                stagedPast = System.nanoTime() - began;
                stagedShows(stagedRows);
            }
            if (engineRows != known || System.nanoTime() - began < ENGINE_STAGED_NANOS) continue;
            if (stages || known != null) continue;
            stages = true;
            startStaged(index, template, g, patches);
        }
        if (!far && RouteEngine.LONG_ON && engineRows == known && stagedRows == null && !probeWins(began) && own.firstPossibleTick() >= ENGINE_LATER) {
            longAlone = own.firstPossibleTick() >= ENGINE_FAR ? ENGINE_LONG_NANOS : ENGINE_MIDDLE_NANOS;
            engineTooFar = true;
            t.join();
        }
        synchronized (laneLock) {
            engineAlone = engineRows != known;
        }
        if (engineAlone) stopStaged();
        engineFirst = engineAlone;
        if (engineAlone && ENGINE_EXACT) startExact(template, null);
        while (engineAlone && t.isAlive() && !engineProven) {
            t.join(LANE_POLL_MILLIS);
            engineProven = ENGINE_EXACT && shortestPossible(feed.ticks());
        }
        if (engineAlone) t.join();
        if (engineProven && !portfolioStopped) engineSettled = feed.ticks();
        engineFirst = engineSettled > 0;
        engineJoined = engineSettled == 0;
        if (BURST_FROM_JOIN && engineJoined && !engineTooFar) joinedAt = System.nanoTime();
        if (engineTooFar) return false;
        if (engineSettled == 0) {
            engine = own;
            engineRuns = t;
            return portfolioStopped;
        }
        stopProbe();
        onlyCalm = true;
        feed.finish();
        return true;
    }

    private static boolean middling(RouteEngine own) {
        return RouteEngine.LONG_ON && own.firstPossibleTick() >= ENGINE_LATER;
    }

    private static boolean engineCatchesUp(long past, long stagedPast) {
        return ENGINE_CATCH_UP > 0.0 && (stagedPast == 0L || past < ENGINE_CATCH_UP_NANOS + ENGINE_CATCH_UP * stagedPast);
    }

    private void stagedShows(List<InputRow> rows) {
        synchronized (laneLock) {
            if (engineRows != null) return;
            stagedOpened = true;
            if (firstFoundNanos == 0L) firstFoundNanos = System.nanoTime();
            firstRaw = rows;
            openLanes(rows, "staged");
        }
    }

    private boolean engineOutdone() {
        int best = engineJoined ? feed.ticks() : 0;
        if (best <= 0 || best >= engineShortest) {
            outdoneSince = 0L;
            return false;
        }
        long now = System.nanoTime();
        long since = outdoneSince;
        outdoneSince = since == 0L ? now : since;
        return since != 0L && now - since > ENGINE_OUTDONE_NANOS;
    }

    private boolean engineWaits(long past, long most) {
        return past < most || past < 2L * most && (crew.sinceGain(ENGINE_TASK) + crew.sinceGain(ENGINE_HELPS)) * 1.0e9 < ENGINE_LEAST_SHARE * most;
    }

    private boolean engineLands(WaveRoute build, int[] keys, float[] yaws) {
        List<InputRow> rows = build.rows(keys, yaws);
        if (rows == null || !build.lands(rows)) return false;
        engineShortest = Math.min(engineShortest, keys.length);
        engineShows(rows);
        return true;
    }

    private void engineShows(List<InputRow> rows) {
        if (carriedLead != null) {
            carryRoute(rows);
            return;
        }
        synchronized (laneLock) {
            boolean first = engineRows == null && !stagedOpened;
            engineRows = rows;
            if (engineAlone && first) {
                firstFoundNanos = System.nanoTime();
                firstRaw = rows;
                openLanes(rows, "plan");
                return;
            }
        }
        Object run = tailRun;
        if (engineAlone) submit(rows, "plan");
        else if (run != null) tailRoute(run, rows, "plan");
    }

    private List<InputRow> frontPlan(final Object run, FastRoute f, InputRow template, ConstraintGoal g, StringBuffer note) {
        SimTrace.enter("front plan");
        long t0 = System.nanoTime();
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        FastWorld base = timeline != null ? timeline[0] : f.world;
        FastPlayer start = planStart(f, template);
        final WaveRoute build = new WaveRoute(base, f.start, g, field, template).timeline(timeline);
        try {
            if (engineGoesOn(run, PLAN_THREADS > 0 ? Math.min(PLAN_THREADS, leadingWorkers()) : leadingWorkers(), build, note)) return null;
        } catch (InterruptedException e) {
            return null;
        }
        final StringBuffer gains = new StringBuffer();
        final int[] known = {Integer.MAX_VALUE};
        final PlanSearch[] search = new PlanSearch[1];
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxWork = PLAN_WORK;
        c.crewWork = PLAN_CREW_WORK;
        c.crewStays = () -> PLAN_FIRST && feed.ticks() == 0;
        c.waterWork = PLAN_WATER_WORK;
        int most = PLAN_THREADS > 0 ? Math.min(PLAN_THREADS, leadingWorkers()) : leadingWorkers();
        c.threads = carriedRun != null && carriedRun != run ? Math.max(1, most / RETRY_PLAN_SHARE) : most;
        c.cancelled = () -> {
            int best = feed.ticks() - leadTicks(run);
            if (best > 0 && best < known[0]) {
                known[0] = best;
                offerFound(search[0], build, run, best);
            }
            return !planWanted(run);
        };
        final RouteAhead.Found landing = (keys, yaws) -> {
            List<InputRow> rows = build.rows(keys, yaws);
            boolean lands = rows != null && build.lands(rows);
            gains.append(String.format(Locale.ROOT, " %d%s at %.2fs", keys.length, lands ? "" : " replay failed", (System.nanoTime() - t0) / 1e9));
            if (lands) {
                if (search[0] != null) search[0].keepCrew();
                planRoute(run, rows);
            }
            return lands;
        };
        c.onRoute = landing::lands;
        c.proves = STOP_PROVEN;
        planRun = run;
        List<InputRow> near = planHint;
        planHint = null;
        if (near != null && carriedRun == null && build.lands(near)) planRoute(run, near);
        PlanSearch.Result r;
        try {
            if (RouteAhead.ON) {
                RouteMemory.Request request = new RouteMemory.Request(base, timeline, start, g);
                aheadRequest = request;
                r = ahead.press(request, c.threads, () -> !planWanted(run), () -> Math.max(0, feed.ticks() - leadTicks(run)), landing);
            } else {
                search[0] = new PlanSearch(base, timeline, start, g, c);
                planned = search[0];
                r = search[0].run();
            }
        } catch (InterruptedException e) {
            return null;
        } finally {
            if (planRun == run) planRun = null;
            letGoOfPlan();
        }
        if (r == null) {
            note.append(" plan[stopped,").append(gains).append(']');
            return null;
        }
        if (tailRun == run) {
            routeBound = r.bound;
            planCovers = r.covered;
        }
        if (feed.ticks() > 0) note.append(" bound[").append(r.bound.note(feed.ticks())).append("]");
        note.append(String.format(Locale.ROOT, " plan[%s, first possible %d,%s %.1fM work, %.1fs]", r.note, r.firstPossibleTick, gains,
                r.work / 1e6, (System.nanoTime() - t0) / 1e9));
        return null;
    }

    private void offerFound(PlanSearch search, WaveRoute build, Object run, int best) {
        List<InputRow> rows = OFFERS && leadTicks(run) == 0 ? feed.best() : null;
        if (rows == null || rows.isEmpty()) {
            search.shorterThan(best);
            return;
        }
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        build.played(rows, keys, yaws);
        search.offer(keys, yaws);
    }

    private int tailThreads() {
        if (TAIL_THREADS > 0) return TAIL_THREADS;
        return workerCount() >= 16 ? 3 : workerCount() >= 8 ? 2 : 1;
    }

    private List<InputRow> frontLoose(final Object run, FastRoute f, InputRow template, ConstraintGoal g, StringBuffer note) {
        SimTrace.enter("front loose");
        long t0 = System.nanoTime();
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        FastWorld base = timeline != null ? timeline[0] : f.world;
        FastPlayer start = planStart(f, template);
        final WaveRoute build = new WaveRoute(base, f.start, g, field, template).timeline(timeline);
        final StringBuffer gains = new StringBuffer();
        final PlanLoose[] search = new PlanLoose[1];
        PlanLoose.Config c = new PlanLoose.Config();
        c.threads = LOOSE_THREADS;
        c.cancelled = () -> {
            int best = feed.ticks();
            if (best > 0) {
                search[0].shorterThan(best);
            }
            return !tailsWanted(run);
        };
        c.onRoute = (keys, yaws) -> {
            List<InputRow> rows = build.rows(keys, yaws);
            boolean lands = rows != null && build.lands(rows);
            gains.append(String.format(Locale.ROOT, " %d%s at %.2fs", keys.length, lands ? "" : " replay failed", (System.nanoTime() - t0) / 1e9));
            if (lands) {
                tailRoute(run, rows, "loose plan");
            }
        };
        search[0] = new PlanLoose(base, timeline, start, g, c);
        PlanLoose.Result r = search[0].run();
        note.append(String.format(Locale.ROOT, " loose[%s,%s %.1fM work, %.1fs]", r.note, gains, r.work / 1e6, (System.nanoTime() - t0) / 1e9));
        return null;
    }

    private List<InputRow> frontChain(final Object run, FastRoute f, InputRow template, ConstraintGoal g, StringBuffer note) {
        SimTrace.enter("front chain");
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        FastWorld base = timeline != null ? timeline[0] : f.world;
        WaveRoute build = new WaveRoute(base, f.start, g, field, template).timeline(timeline);
        RouteChainLane lane = new RouteChainLane(base, timeline, planStart(f, template), g, build, leadingWorkers(), () -> feed.ticks(), this::laneBest,
                () -> tailsWanted(run) && !chainTooBig, rows -> tailRoute(run, rows, "chain"));
        chainLane = lane;
        try {
            note.append(lane.run());
        } finally {
            if (chainLane == lane) {
                chainLane = null;
            }
        }
        return null;
    }

    private boolean restsForChain() {
        return engineFirst && !portfolioStopped || chainLeads();
    }

    private boolean chainLeads() {
        RouteChainLane lane = chainLane;
        return lane != null && lane.leads() && feed.ticks() == 0 && !portfolioStopped;
    }

    private List<InputRow> laneBest() {
        synchronized (laneLock) {
            return feed.ticks() == 0 ? null : laneBest;
        }
    }

    private void awaitChain() throws InterruptedException {
        while ((chainLanes.get() > 0 || beamsTooBig && tailLanes.get() > 0) && !portfolioStopped && landed() == null && !switchReady() && untilDeadline() > 0) {
            Thread.sleep(LANE_POLL_MILLIS);
        }
    }

    private TailSearch tailSearch(FastRoute f, int width, int index, InputRow template, ConstraintGoal g, RouteSearch.Patches patches,
                                  final java.util.function.BooleanSupplier wanted, Consumer<List<InputRow>> onRoute) {
        RouteSearchConfig c = baseConfig();
        c.beamWidth = width;
        c.landingValue = true;
        c.goalFunnel = true;
        c.archive = false;
        FastWorld[] timeline = f.timeline(patches, index, MAX_TICKS);
        FastWorld base = timeline != null ? timeline[0] : f.world;
        FastPlayer start = ((FastSimulator.State) f.start).player.copy();
        affect(start, template);
        int threads = tailThreads();
        TailSearch.Config tc = new TailSearch.Config();
        tc.threads = threads;
        tc.maxTicks = MAX_TICKS;
        tc.quietTicks = TAIL_QUIET_PER_STATE * width;
        tc.cancelled = () -> !wanted.getAsBoolean();
        tc.onRoute = onRoute;
        List<Simulator> own = f.workers(1 + threads);
        RouteSearch beam = new RouteSearch(own.get(0), f.start, index, template, g, c, patches);
        beam.setWorkers(own.subList(1, own.size()));
        return new TailSearch(beam, start, base, timeline, g, new WaveRoute(base, f.start, g, field, template).timeline(timeline), tc);
    }

    private void frontLanded(Object run, RouteLander own) {
        List<InputRow> lb = own.best();
        if (lb == null) return;
        synchronized (frontLock) {
            if (frontRun == run && (frontRows == null || lb.size() < frontRows.size())) {
                frontSource = "front lander";
                frontRows = lb;
            }
        }
    }

    static void affect(FastPlayer player, InputRow row) {
        if (row != null) {
            player.speed = row.getSpeedAmplifier();
            player.jumpBoost = row.getJumpBoostAmplifier();
            player.slowness = row.getSlownessAmplifier();
        }
    }

    private List<InputRow> frontHop(Object run, FastRoute f, InputRow template, ConstraintGoal g, StringBuffer note) {
        SimTrace.enter("front hop");
        long t0 = System.nanoTime();
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        FastWorld base = timeline != null ? timeline[0] : f.world;
        FastPlayer start = ((FastSimulator.State) f.start).player.copy();
        affect(start, template);
        HopSearch.Config c = new HopSearch.Config();
        c.maxSims = FRONT_HOP_SIMS;
        c.nanos = FRONT_HOP_NANOS;
        c.lateLandNanos = FRONT_HOP_LAND_NANOS;
        final WaveRoute build = new WaveRoute(base, f.start, g, field, template).timeline(timeline);
        if (hopListen) {
            c.listener = (keys, yaws, sims) -> {
                List<InputRow> got = build.rows(keys, yaws);
                if (got != null && build.lands(got)) hopRoute(run, got, sims);
            };
        }
        HopSearch h = new HopSearch(base, timeline, start, g, field, c);
        frontHop = h;
        if (frontRun != run || portfolioStopped) h.cancel();
        HopSearch.Result r = h.run();
        frontHop = null;
        List<InputRow> rows = r.found ? build.rows(r.keys, r.yaws) : null;
        if (hopListen && rows != null && build.lands(rows)) hopRoute(run, rows, r.sims);
        if (hopListen && hopFirstSims > 0L) note.append(String.format(Locale.ROOT, " hop first at %.2fM sims", hopFirstSims / 1e6));
        note.append(String.format(Locale.ROOT, " hop[%s, %.2fM sims, %.1fs]", rows != null ? rows.size() + " ticks"
                : r.found ? "found, replay failed" : "none", r.sims / 1e6, (System.nanoTime() - t0) / 1e9));
        return rows;
    }

    private List<InputRow> frontBeam(Object run, FastRoute f, String task, int index, InputRow template, ConstraintGoal g,
                                     RouteSearch.Patches patches, StringBuffer note) {
        String[] parts = task.split(":");
        int width = Integer.parseInt(parts[0]);
        long cap = parts.length > 1 ? Long.parseLong(parts[1]) : Long.MAX_VALUE;
        double dead = parts.length > 2 ? Double.parseDouble(parts[2]) : 0.0;
        SimTrace.enter("front b" + width);
        long t0 = System.nanoTime();
        RouteSearchConfig c = baseConfig();
        c.beamWidth = width;
        c.landingValue = true;
        c.goalFunnel = true;
        c.archive = false;
        if (dead > 0.0) c.landingDeadCost = dead;
        List<Simulator> own = f.workers(1 + frontBeamWorkers(width));
        RouteSearch m = new RouteSearch(own.get(0), f.start, index, template, g, c, patches);
        m.setWorkers(own.subList(1, own.size()));
        synchronized (frontSearches) {
            frontSearches.add(m);
            if (beamsTooBig) m.cancel();
        }
        try {
            while (frontRun == run && !portfolioStopped && frontRows == null && m.status() == RouteSearch.Status.RUNNING
                    && m.simTicks() < cap) {
                long began = System.nanoTime();
                m.run(feed.ticks() == 0 ? FIRST_SLICE_NANOS : LANDER_SLICE_NANOS);
                giveWay(System.nanoTime() - began);
                RouteLander fl = frontLand;
                if (fl != null && frontRun == run) {
                    fl.offer(m.nearMisses(), width);
                    frontLanded(run, fl);
                }
                if (SimTrace.ON && feed.ticks() == 0) traceSlice("b" + width, m, fl);
            }
        } finally {
            synchronized (frontSearches) {
                frontSearches.remove(m);
            }
        }
        List<InputRow> rows = null;
        boolean found = m.status() == RouteSearch.Status.FOUND;
        if (found) {
            rows = m.rows();
            FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            if (rows == null || !new WaveRoute(base, f.start, g, field, template).timeline(timeline).lands(rows)) rows = null;
        } else if (m.status() == RouteSearch.Status.RUNNING) {
            m.cancel();
            m.run(1_000_000L);
        }
        note.append(String.format(Locale.ROOT, " b%d[%s, depth %d, %.2fM sims, %.1fs]", width, rows != null ? rows.size() + " ticks"
                : found ? "found, replay failed" : "none", m.depth(), m.simTicks() / 1e6, (System.nanoTime() - t0) / 1e9));
        return rows;
    }

    private List<InputRow> frontRetry(Object run, ConstraintGoal g, RouteSearch.Patches patches, StringBuffer note) {
        SimTrace.enter("front retry");
        long t0 = System.nanoTime();
        long sims = 0L;
        boolean roomy = workerCount() >= 8;
        long cap = roomy ? RETRY_FRONT_SIMS : RETRY_SMALL_SIMS;
        int tried = 0;
        String hit = "none";
        List<Integer> order = knownRowsFirst(retryOrder());
        for (final int row : order) {
            RetryProbe live = probe;
            if (frontRun != run || portfolioStopped || frontRows != null || sims >= cap || (live != null && live.foundRows != null)) break;
            final RetryRow at = retryStart(row);
            if (at == null) continue;
            final Checkpoint cp = at.cp;
            final FastRoute.Start start0 = at.start;
            InputRow rowTemplate = at.template;
            final AABB region = g.region();
            FastRoute f = mc.runOnServerThread(() -> FastRoute.build(mc, start0, region, patches, row, MAX_TICKS));
            if (f == null) continue;
            tried++;
            FastWorld[] timeline = f.timeline(patches, row, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            WaveRoute build = new WaveRoute(base, f.start, g, field, rowTemplate).timeline(timeline);
            FastPlayer start = ((FastSimulator.State) f.start).player.copy();
            affect(start, rowTemplate);
            List<InputRow> tailed = null;
            boolean remembered = false;
            if (RouteAhead.ON) {
                RouteMemory.Route known = ahead.memory().recall(new RouteMemory.Request(base, timeline, planStart(f, rowTemplate), g));
                tailed = known == null ? null : build.rows(known.keys, known.yaws);
                remembered = tailed != null;
            }
            if (tailed == null && tails && RETRY_TAIL_SIMS > 0L) {
                TailSearch search = tailSearch(f, RETRY_TAIL_WIDTH, row, rowTemplate, g, patches,
                        () -> frontRun == run && !portfolioStopped, null);
                try {
                    while (search.covered() && search.best() == null && search.beam().simTicks() + search.ticks() < RETRY_TAIL_SIMS && search.advance()) {
                    }
                } finally {
                    search.close();
                }
                tailed = search.best();
                sims += search.beam().simTicks() + search.ticks();
            }
            HopSearch.Config c = new HopSearch.Config();
            c.maxSims = roomy ? RETRY_HOP_SIMS : RETRY_HOP_SIMS / 2L;
            if (RETRY_CAP_INSIDE) c.maxSims = Math.max(1L, Math.min(c.maxSims, cap - sims));
            c.nanos = roomy ? FRONT_HOP_NANOS : RETRY_SMALL_ROW_NANOS;
            c.lateLandNanos = FRONT_HOP_LAND_NANOS;
            c.afterNodes = 30;
            c.afterShare = 0.0;
            c.capInside = RETRY_CAP_INSIDE;
            HopSearch h = new HopSearch(base, timeline, start, g, field, c);
            retryHop = h;
            if (frontRun != run || portfolioStopped) h.cancel();
            HopSearch.Result r = tailed == null ? h.run() : null;
            retryHop = null;
            sims += r == null ? 0L : r.sims;
            List<InputRow> rows = r == null ? tailed : r.found ? build.rows(r.keys, r.yaws) : null;
            String how = remembered ? KNOWN : r == null ? "front tails" : "front hop";
            if (rows != null && !build.lands(rows)) rows = null;
            if (rows == null && roomy && frontRun == run && !portfolioStopped && frontRows == null) {
                RouteSearchConfig bc = baseConfig();
                bc.beamWidth = RETRY_BEAM_WIDTH;
                bc.landingValue = true;
                bc.goalFunnel = true;
                bc.archive = false;
                List<Simulator> own = f.workers(2);
                RouteSearch m = new RouteSearch(own.get(0), f.start, row, rowTemplate, g, bc, patches);
                m.setWorkers(own.subList(1, 2));
                synchronized (frontSearches) {
                    frontSearches.add(m);
                    if (beamsTooBig) m.cancel();
                }
                try {
                    while (frontRun == run && !portfolioStopped && frontRows == null && m.status() == RouteSearch.Status.RUNNING
                            && m.simTicks() < RETRY_BEAM_SIMS) {
                        m.run(LANDER_SLICE_NANOS);
                    }
                } finally {
                    synchronized (frontSearches) {
                        frontSearches.remove(m);
                    }
                }
                sims += m.simTicks();
                how = "front b" + RETRY_BEAM_WIDTH;
                if (m.status() == RouteSearch.Status.FOUND) {
                    rows = m.rows();
                    if (rows != null && !build.lands(rows)) rows = null;
                } else if (m.status() == RouteSearch.Status.RUNNING) {
                    m.cancel();
                    m.run(1_000_000L);
                }
            }
            if (rows != null && frontRun == run && !portfolioStopped && frontRows == null) {
                RetryProbe p = probe;
                if (p == null) {
                    p = new RetryProbe(Collections.singletonList(at), baseConfig(), g, patches);
                    p.found(row, cp, rows, how);
                    synchronized (frontLock) {
                        if (probe == null) probe = p;
                        else probe.found(row, cp, rows, how);
                    }
                } else {
                    p.found(row, cp, rows, how);
                }
                hit = String.format(Locale.ROOT, "tick %d: %d ticks by %s", row + 1, rows.size(), how);
                break;
            }
        }
        note.append(String.format(Locale.ROOT, " retry[%s, %d rows, %.2fM sims, %.1fs]", hit, tried, sims / 1e6,
                (System.nanoTime() - t0) / 1e9));
        return null;
    }

    private List<Integer> knownRowsFirst(List<Integer> rows) {
        if (!RouteAhead.ON) return rows;
        List<Integer> order = new ArrayList<Integer>(rows.size());
        for (int row : rows) {
            RetryRow at = retryStart(row);
            if (at != null && ahead.memory().startsAt(at.start.position.x, at.start.position.y, at.start.position.z)) order.add(row);
        }
        for (int row : rows) if (!order.contains(row)) order.add(row);
        return order;
    }

    private void hopRoute(Object run, List<InputRow> rows, long sims) {
        synchronized (frontLock) {
            if (frontRun == run && frontRows == null) {
                frontSource = "front hop";
                hopFirstSims = sims;
                frontRows = rows;
                return;
            }
            if (frontRun != run && !hopKept) return;
            List<InputRow> later = hopLater;
            if (later == null || rows.size() < later.size()) hopLater = rows;
        }
        if (hopLater == rows && feed.ticks() > 0) submit(rows, "front hop");
    }

    private void stopFront() {
        stopFront(false);
    }

    private void stopFront(boolean keepHop) {
        frontRun = null;
        frontShare = 0;
        frontCheapLeft = 0;
        HopSearch h = frontHop;
        hopKept = keepHop && h != null;
        if (h != null && !keepHop) h.cancel();
        HopSearch rh = retryHop;
        if (rh != null) rh.cancel();
        synchronized (frontSearches) {
            for (RouteSearch m : frontSearches) m.cancel();
        }
        RouteLander own = frontLand;
        frontLand = null;
        if (own != null) own.close();
    }

    private String liveFrontNote() {
        if (!frontEnabled) return "off";
        return frontRun != null ? "running" : frontNote.isEmpty() ? "not started" : frontNote;
    }

    private void startStaged(int index, InputRow template, final ConstraintGoal g, final RouteSearch.Patches patches) {
        stagedRows = null;
        stagedNote = "";
        stagedRetryNote = "";
        final FastRoute f = fast;
        final DistanceField base = field;
        if (f == null || base == null || !stagedEnabled) return;
        final int[] lane = {Math.max(1, workerCount() / 3)};
        StagedRoute.Setup setup = new StagedRoute.Setup() {
            @Override
            public RouteSearchConfig config(DistanceField stageField) {
                RouteSearchConfig c = baseConfig();
                c.field = stageField;
                c.rests = () -> chainLeads();
                return c;
            }

            @Override
            public List<Simulator> workers() {
                return f.workers(lane[0]);
            }

            @Override
            public void rest(long worked) {
                if (smallCrew() && System.nanoTime() - searchStartedNanos < STAGED_GIVES_WAY_NANOS) giveWay(worked);
            }

            @Override
            public DistanceField field(final Vec3dCore from, final AABB region) {
                return mc.runOnServerThread(() -> DistanceField.build(worldGrid(), from, region, FIELD_MARGIN, FIELD_BELOW,
                        new DistanceField.Costs()));
            }
        };
        FastWorld[] timeline = f.timeline(patches, index, MAX_TICKS);
        List<Simulator> own = f.workers(1);
        final StagedRoute st = new StagedRoute(own.get(0), timeline != null ? timeline[0] : f.world, timeline, f.start, index,
                template, g, base, patches, setup, STAGED_LANDERS);
        if (st.stages() <= 0) {
            stagedNote = "no ladder or floating water on the way";
            return;
        }
        if (st.onPath()) lane[0] = Math.max(1, leadingWorkers() / STAGED_SHARE);
        final int share = lane[0];
        staged = st;
        stagedShare = st.onPath() ? share : 0;
        final int count = st.stages();
        final long t0 = System.nanoTime();
        Thread t = crew.thread("pkc-route-staged", () -> {
            SimTrace.enter("staged");
            try {
                while (!st.onPath() && staged == st && System.nanoTime() - t0 < STAGED_BESIDE_DELAY_NANOS) {
                    Thread.sleep(10L);
                }
                List<InputRow> rows = st.run(findDeadline == Long.MAX_VALUE ? STAGED_NANOS : Math.max(1L, untilDeadline()),
                        st.onPath() ? Long.MAX_VALUE : STAGED_BESIDE_SIMS);
                stagedNote = String.format(Locale.ROOT, "%d stages%s, %s, %s in %.1fs", count, st.onPath() ? "" : " beside the path",
                        st.note(), rows == null ? "none" : rows.size() + " ticks", (System.nanoTime() - t0) / 1e9) + ", trail " + st.trail();
                if (rows != null && staged == st) stagedRows = rows;
            } catch (Throwable e) {
                stagedNote = "staged failed: " + e;
            } finally {
                SimTrace.enter(null);
                if (staged == st) stagedShare = 0;
            }
        });
        t.start();
        if (!st.onPath() || STAGED_RETRY_ROWS <= 0) return;
        final long retryAt = engineFirst ? ENGINE_RETRY_NANOS : Long.MAX_VALUE;
        Thread r = crew.thread("pkc-route-staged-retry", () -> {
            SimTrace.enter("staged retry");
            try {
                while (staged == st && t.isAlive() && !st.wide() && System.nanoTime() - t0 < retryAt) Thread.sleep(20L);
                if (staged == st && stagedRows == null) stagedRetry(st, g, patches, share, t);
            } catch (Throwable e) {
                stagedRetryNote = ", earlier rows failed: " + e;
            } finally {
                SimTrace.enter(null);
            }
        });
        r.start();
    }

    private void stagedRetry(StagedRoute main, final ConstraintGoal g, final RouteSearch.Patches patches, final int share,
                             Thread lane) throws InterruptedException {
        if (!fastModel || retryRow >= 0 || retryRange().isEmpty()) return;
        StringBuilder log = new StringBuilder();
        List<Integer> order = clearlyEarlierFirst(retryOrder());
        long quick = Math.min(STAGED_RETRY_QUICK_SIMS, STAGED_RETRY_SIMS);
        boolean done = stagedRetryPass(main, order, quick, g, patches, share, log);
        stagedRetryNote = ", earlier rows:" + (log.length() == 0 ? " none staged" : log.toString());
        while (!done && staged == main && lane.isAlive()) Thread.sleep(20L);
        if (done || staged != main || stagedRows != null || STAGED_RETRY_SIMS <= quick) return;
        stagedRetryPass(main, order, STAGED_RETRY_SIMS, g, patches, share, log);
        stagedRetryNote = ", earlier rows:" + (log.length() == 0 ? " none staged" : log.toString());
    }

    private List<Integer> clearlyEarlierFirst(List<Integer> rows) {
        List<Integer> order = new ArrayList<Integer>(rows.size());
        for (int row : rows) if (endAt - row >= STAGED_RETRY_LEAD) order.add(row);
        for (int row : rows) if (endAt - row < STAGED_RETRY_LEAD) order.add(row);
        return order;
    }

    private boolean stagedRetryPass(StagedRoute main, List<Integer> order, long cap, final ConstraintGoal g,
                                    final RouteSearch.Patches patches, final int share, StringBuilder log) {
        int tried = 0;
        for (final int row : order) {
            RetryProbe live = probe;
            if (staged != main || stagedRows != null || portfolioStopped || feed.ticks() > 0 || frontRows != null
                    || (live != null && live.foundRows != null)) {
                return true;
            }
            if (tried >= STAGED_RETRY_ROWS) break;
            final RetryRow at = retryStart(row);
            if (at == null) continue;
            final Checkpoint cp = at.cp;
            final FastRoute.Start start0 = at.start;
            InputRow rowTemplate = at.template;
            final AABB region = g.region();
            final FastRoute f = mc.runOnServerThread(() -> FastRoute.build(mc, start0, region, patches, row, MAX_TICKS));
            if (f == null) continue;
            final Vec3dCore from = start0.position;
            DistanceField rowField = mc.runOnServerThread(() -> DistanceField.build(worldGrid(), from, region, FIELD_MARGIN,
                    FIELD_BELOW, new DistanceField.Costs()));
            StagedRoute.Setup setup = new StagedRoute.Setup() {
                @Override
                public RouteSearchConfig config(DistanceField stageField) {
                    RouteSearchConfig c = baseConfig();
                    c.field = stageField;
                    c.rests = () -> chainLeads();
                    return c;
                }

                @Override
                public List<Simulator> workers() {
                    return f.workers(share);
                }

                @Override
                public DistanceField field(final Vec3dCore start, final AABB target) {
                    return mc.runOnServerThread(() -> DistanceField.build(worldGrid(), start, target, FIELD_MARGIN, FIELD_BELOW,
                            new DistanceField.Costs()));
                }
            };
            FastWorld[] timeline = f.timeline(patches, row, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            StagedRoute st = new StagedRoute(f.workers(1).get(0), base, timeline, f.start, row, rowTemplate, g, rowField, patches,
                    setup, STAGED_LANDERS);
            if (!st.onPath()) continue;
            tried++;
            stagedRetryRun = st;
            if (staged != main) st.cancel();
            List<InputRow> rows = st.run(findDeadline == Long.MAX_VALUE ? STAGED_NANOS : Math.max(1L, untilDeadline()), cap);
            stagedRetryRun = null;
            if (rows != null && !new WaveRoute(base, f.start, g, rowField, rowTemplate).timeline(timeline).lands(rows)) rows = null;
            log.append(String.format(Locale.ROOT, " tick %d: %s, %.2fM sims at %.1f s;", row + 1, rows == null ? "none" : rows.size() + " ticks",
                    st.simTicks() / 1e6, (System.nanoTime() - searchStartedNanos) / 1e9));
            if (rows == null || staged != main || stagedRows != null || portfolioStopped || feed.ticks() > 0 || frontRows != null) continue;
            RetryProbe p = probe;
            if (p == null) {
                p = new RetryProbe(Collections.singletonList(at), baseConfig(), g, patches);
                p.found(row, cp, rows, "front staged");
                synchronized (frontLock) {
                    if (probe == null) probe = p;
                    else probe.found(row, cp, rows, "front staged");
                }
            } else {
                p.found(row, cp, rows, "front staged");
            }
            return true;
        }
        return false;
    }

    private void stopStaged() {
        StagedRoute st = staged;
        staged = null;
        stagedShare = 0;
        StagedRoute retry = stagedRetryRun;
        if (retry != null) retry.cancel();
        if (st == null) return;
        st.cancel();
        if (stagedNote.isEmpty()) stagedNote = st.stages() + " stages, " + st.note() + ", stopped, trail " + st.trail();
    }

    private String liveStagedNote() {
        StagedRoute st = staged;
        if (st != null && stagedNote.isEmpty()) {
            return "running stage " + st.stage() + " of " + st.stages() + ", " + st.note() + stagedRetryNote;
        }
        return stagedNote.isEmpty() ? "off" : stagedNote + stagedRetryNote;
    }

    private void startAt(int row, Checkpoint cp, long deadline, FastRoute seen) {
        forgetExact();
        searchStart = cp;
        searchEnd = row;
        replaced = endAt - row + spanRows;
        findDeadline = deadline;
        deadlineHit = false;
        fast = seen;
        if (fastModel && seen == null) {
            final RouteSearch.Patches p = searchPatches;
            final AABB region = goal.region();
            long snapshotStart = System.nanoTime();
            String was = SimTrace.enter("snapshot");
            fast = mc.runOnServerThread(() -> FastRoute.build(mc, simulator, cp, region, p, row, MAX_TICKS));
            SimTrace.enter(was);
            stage("snapshot", snapshotStart, 0, 0);
        }
        if (fast != null && !fastPlaysLikeTheGame()) fast = null;
        beamStage = 0;
        baseExpanded = expanded;
        baseElapsed = elapsedNanos;
        launch();
    }

    private List<Integer> retryRange() {
        List<Integer> rows = new ArrayList<Integer>();
        if (spanFirst >= 0 && phase == Phase.RUNNING) return rows;
        int lo = Math.max(0, endAt - RETRY_ROWS);
        for (int i = endAt - 1; i >= lo; i--) {
            InputRow r = inputData.get(i);
            if (r.isKeyActive(InputRow.Key.LEFT_CLICK) || r.isKeyActive(InputRow.Key.RIGHT_CLICK)
                    || r.isKeyActive(InputRow.Key.CLOSE_INVENTORY) || r.isTeleportEnabled()) {
                break;
            }
            rows.add(i);
        }
        return rows;
    }

    private static final class RetryRow {
        final int row;
        final Checkpoint cp;
        final FastRoute.Start start;
        final InputRow template;
        final boolean air;

        RetryRow(int row, Checkpoint cp, FastRoute.Start start, InputRow template, boolean air) {
            this.row = row;
            this.cp = cp;
            this.start = start;
            this.template = template;
            this.air = air;
        }
    }

    private void readRetryRows() {
        List<Integer> rows = retryRange();
        List<RetryRow> out = new ArrayList<RetryRow>(rows.size());
        for (final int row : rows) {
            final Checkpoint cp = checkpointAt.apply(row);
            if (cp == null) continue;
            final InputRow template = inputData.get(Math.max(0, row - 1)).copy();
            out.add(mc.runOnServerThread(() -> {
                FastRoute.Start start = FastRoute.Start.read(simulator, cp);
                return new RetryRow(row, cp, start, template, inAir(RouteProbe.read(simulator)));
            }));
        }
        retryStarts = out;
    }

    private RetryRow retryStart(int row) {
        List<RetryRow> known = retryStarts;
        if (known == null) return null;
        for (RetryRow r : known) if (r.row == row) return r;
        return null;
    }

    private List<Integer> retryOrder() {
        List<RetryRow> known = retryStarts;
        if (known == null) return new ArrayList<Integer>();
        List<Integer> order = new ArrayList<Integer>(known.size() + 1);
        for (RetryRow r : known) if (!r.air) order.add(r.row);
        for (RetryRow r : known) if (r.air) order.add(r.row);
        return order;
    }

    private boolean retryEarlier() {
        if (spanFirst >= 0 || userStopped || tasSignature() != rowsSignature || startIndex() != endAt) return false;
        boolean endCapped = retries == null && findDeadline != Long.MAX_VALUE;
        if (retries == null) {
            retries = retryOrder();
            retryStarted = System.nanoTime();
            if (endCapped) retries.add(endAt);
        }
        if (System.nanoTime() - retryStarted > retryTotalNanos && retries.contains(endAt)) {
            retries.clear();
            retries.add(endAt);
        }
        while (!retries.isEmpty()) {
            int row = retries.remove(0);
            Checkpoint cp = checkpointAt.apply(row);
            if (cp == null) continue;
            final Checkpoint at = cp;
            RouteProbe from = mc.runOnServerThread(() -> {
                simulator.restoreCheckpoint(at);
                return RouteProbe.read(simulator);
            });
            startsInAir = inAir(from);
            retryRow = row == endAt ? -1 : row;
            startAt(row, cp, row == endAt ? Long.MAX_VALUE : System.nanoTime() + retryNanos, null);
            return true;
        }
        return false;
    }

    private long untilDeadline() {
        long d = findDeadline;
        if (d == Long.MAX_VALUE) return Long.MAX_VALUE / 4;
        return Math.max(0L, d - System.nanoTime());
    }

    private void expireAttempt(RouteSearch r) {
        if (r.status() != RouteSearch.Status.RUNNING || findDeadline == Long.MAX_VALUE) return;
        deadlineHit = true;
        r.cancel();
        r.run(1_000_000L);
    }

    public void cancel() {
        wake();
        stopRun(false);
    }

    private void stopRun(boolean calmGoesOn) {
        if (phase == Phase.RUNNING) {
            stops++;
            long now = System.nanoTime();
            haltAt = calmGoesOn ? now + MEMORY_GRACE_NANOS : stops > 1 ? now : now + (feed.ticks() >= LONG_CALM_TICKS ? LONG_CALM_GRACE_NANOS : feed.ticks() > 0 ? CALM_GRACE_NANOS : STOP_GRACE_NANOS);
            if (stoppedAt == 0L) stoppedAt = now;
            if (!quiet) System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] stop %d %s at %.1fs, %d threads, %d of them working", stops,
                    calmGoesOn ? "for memory" : "pressed", (now - searchStartedNanos) / 1e9, crew.running().alive(), crew.running().working()));
        }
        userStopped = true;
        if (remote != null) remote.stop();
        stopPress();
        stopSearches();
        if (!calmGoesOn) feed.stop(true);
        if (!calmGoesOn && joining != null) joining.cancel();
        if (phase == Phase.RUNNING && mode == Mode.ROUTE && search != null) search.cancel();
        RouteShortener sh = shortener;
        if (sh != null) sh.cancel();
        RouteCompressor rcx = compressor;
        if (rcx != null) rcx.cancel();
    }

    public void dismiss() {
        cancel();
        search = null;
        int e = endIndex();
        endRowId = -1;
        phase = Phase.IDLE;
        failure = null;
        if (e < 0) return;
        List<Integer> one = Collections.singletonList(e);
        inputData.removeRows(one);
        solverState.onRowsRemoved(one);
        onUserChange.accept(e);
    }

    public void onWorldChange() {
        onDocumentReplaced();
        ahead.close();
        if (warmupStarted) endWarmup();
        fast = null;
        field = null;
        searchStart = null;
        joinStart = null;
        written.clear();
        searchPatches = null;
    }

    public void onDocumentReplaced() {
        wake();
        aheadRequest = null;
        aheadSignature = 0L;
        if (before != null) before.drop();
        ahead.pause();
        stopPortfolio();
        if (search != null) search.cancel();
        RouteShortener sh = shortener;
        if (sh != null) sh.cancel();
        RouteCompressor rcx = compressor;
        if (rcx != null) rcx.cancel();
        search = null;
        lastSearch = null;
        joint = null;
        leaveSpan();
        endRowId = -1;
        phase = Phase.IDLE;
        mode = Mode.ROUTE;
        failure = null;
        resetOffers(Integer.MAX_VALUE);
    }

    private volatile boolean quiet;

    public void setQuiet(boolean on) {
        quiet = on;
    }

    public void poll() {
        if (pausedAt != 0L) return;
        long polled = System.nanoTime();
        frames.frame(polled, phase == Phase.RUNNING);
        endThreads();
        pollRun();
        frames.polled(System.nanoTime() - polled);
        settleLonger();
        settlePath();
        noteResult();
        if (exact != null && phase != Phase.RUNNING && resultIsOld()) stopExact();
        settleRemote();
        keepRoute();
        lookAhead();
        lookBefore();
        if (runLogPending && phase != Phase.RUNNING) {
            runLogPending = false;
            if (!quiet) System.out.println(runLine());
        }
        lookEarlier();
        if (spent && phase != Phase.RUNNING && longerJob == null && (worker == null || !worker.isAlive())) letGo();
    }

    private void endThreads() {
        RunGroup.sweep();
        long now = System.nanoTime();
        RunGroup own = crew.running();
        if (phase == Phase.RUNNING) {
            overSince = 0L;
            if (limits()) share(own);
            else own.takeTurns(TURNS > 1 && gainsGrowRare() ? TURNS : 0);
            if (mostThreads > 0 && !limits()) own.limit(mostThreads);
            if (now >= haltAt) own.halt();
            if (stoppedAt != 0L && own.halted() && now - haltAt > SLOW_STOP_NANOS) tellSlowStop(own);
            return;
        }
        own.takeTurns(0);
        holdOthers(own, NOBODY);
        boolean helps = backJob != null || longerJob != null || pressJob != null || joining != null;
        if (LIMIT > 0) limit(own, !ending ? 0 : helps ? LIMIT : 1);
        if (!ending || exact != null || backJob != null || longerJob != null || pressJob != null || joining != null) return;
        if (overSince == 0L) overSince = now;
        if (own.alive() == 0) {
            if (!quiet && stoppedAt != 0L) {
                System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] the last thread ended %d ms after the stop", (now - stoppedAt) / 1_000_000L));
            } else if (!quiet && now - overSince > STOP_GRACE_NANOS) {
                System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] the last thread ended %d ms after the search", (now - overSince) / 1_000_000L));
            }
            PlanSearch.letGo();
            feed.letGo();
            ending = false;
            stoppedAt = 0L;
            haltAt = Long.MAX_VALUE;
            return;
        }
        if (now - overSince > (userStopped ? 0L : STOP_GRACE_NANOS)) own.halt();
        if (now - overSince > SLOW_STOP_NANOS) tellSlowStop(own);
    }

    private boolean planAlone(RunGroup own, long now) {
        double alone = begunBefore ? Math.max(PLAN_ALONE, FEW_PLAN_ALONE) : PLAN_ALONE;
        return !RouteEngine.ON && alone > 0.0 && phase == Phase.RUNNING && !routeStands() && pressedAt < 0 && planRun != null && !farAway()
                && now - searchStartedNanos < (begunBefore ? FEW_PLAN_ALONE_NANOS : PLAN_ALONE_NANOS) && own.ledger().sinceMark("plan") < alone;
    }

    private boolean gainsEbb() {
        return EBB_LIMIT > 0 && engineJoined && !onlyCalm && !laneStop && feed.ticks() > 0 && feed.ticks() < CALM_TAKES_LONG
                && feed.quietNanos() > Math.max(EBB_NANOS, (long) (EBB_SHARE * feed.gainSeconds() * 1.0e9));
    }

    private boolean routeStands() {
        return feed.ticks() > 0 || frontRows != null;
    }

    private String[] held = NOBODY;

    private void holdOthers(RunGroup own, String[] lanes) {
        if (lanes == held) return;
        for (String lane : held) own.hold(lane, false);
        for (String lane : lanes) own.hold(lane, true);
        held = lanes;
    }

    private void share(RunGroup own) {
        holdOthers(own, planAlone(own, System.nanoTime()) ? WAIT_FOR_PLAN : onlyExactIsLeft() ? WAIT_FOR_EXACT : gainsEbb() ? EBB_RESTS : NOBODY);
        if (feed.ticks() != markedTicks) {
            markedTicks = feed.ticks();
            if (markedTicks > 0) own.ledger().mark();
        }
        boolean none = feed.ticks() == 0;
        if (engineAlone && engineRows == null && !onlyCalm) {
            limit(own, ENGINE_LIMIT);
            if (shared != SHARES_ENGINE) for (Map.Entry<String, Double> e : SHARES_ENGINE.entrySet()) own.weigh(e.getKey(), e.getValue());
            shared = SHARES_ENGINE;
            return;
        }
        boolean rare = !onlyCalm && gainsGrowRare();
        boolean far = none && farAway();
        long pressedFor = System.nanoTime() - Math.max(Math.max(searchStartedNanos, freedAt), joinedAt);
        boolean fresh = none ? pressedFor < FIRST_LIMIT_NANOS : !engineJoined && feed.ticks() < CALM_TAKES_LONG && feed.quietNanos() < GAINS_COME_NANOS;
        boolean pressed = none && pressedAt >= 0;
        limit(own, onlyCalm ? Math.min(SEARCH_LIMIT, feed.ticks() < CALM_TAKES_LONG ? CALM_LIMIT : LONG_CALM_LIMIT) : pressed ? Math.max(Math.min(2, LIMIT), LIMIT / 2) : fresh ? FIRST_LIMIT : far && pressedFor < FAR_LIMIT_NANOS ? Math.max(SEARCH_LIMIT, Math.min(FIRST_LIMIT, FAR_LIMIT)) : none ? SEARCH_LIMIT
                : chainAlone() && limits() ? Math.min(LIMIT > 0 ? SEARCH_LIMIT : SMALL_LONG_LIMIT, longWorking() + calmBeside(true))
                : Math.min(SEARCH_LIMIT, (engineJoined ? Math.min(gainsEbb() ? EBB_LIMIT : ENGINE_JOINED_LIMIT, working(rare)) : working(rare)) + calmBeside(rare)));
        Map<String, Double> shares = pressed ? SHARES_PRESSED : far ? SHARES_FAR : none ? SHARES_BEFORE : chainAlone() ? EXACT_LEADS && exactLeads() ? SHARES_LONG_QUIET : SHARES_LONG : rare ? planQuiet() > 0L ? SHARES_LATE : SHARES_QUIET : SHARES_AFTER;
        if (shares != shared) for (Map.Entry<String, Double> e : shares.entrySet()) own.weigh(e.getKey(), e.getValue());
        if (shares != shared && RouteEngine.ON && shares.containsKey("plan")) {
            own.weigh(ENGINE_TASK, shares.get("plan"));
            own.weigh(ENGINE_HELPS, shares.get("plan"));
        }
        Double plain = shares.get(SWAP_LANE);
        double swap = plain == null ? 0.0 : shares == SHARES_LATE && swapOwed() ? Math.max(plain, SWAP_OWED_WEIGHT)
                : (shares == SHARES_AFTER || shares == SHARES_QUIET) && feed.lately("swap", SWAP_LATELY) ? plain * SWAP_LEADS : plain;
        if (plain != null && (shares != shared || swap != swapWeight)) own.weigh(SWAP_LANE, swap);
        boolean tired = none && RouteEngine.ON && engineJoined && System.nanoTime() - searchStartedNanos > ENGINE_TIRED_NANOS;
        if (tired) {
            own.weigh(ENGINE_TASK, ENGINE_TIRED_WEIGHT);
            own.weigh(ENGINE_HELPS, ENGINE_TIRED_WEIGHT);
        }
        shared = shares;
        swapWeight = swap;
    }

    private volatile int engineSettled;
    private volatile boolean engineAlone;
    private volatile boolean engineFirst;
    private volatile boolean engineProven;
    private volatile boolean engineTooFar;
    private volatile long longAlone;
    private volatile boolean engineJoined;
    private volatile int engineShortest = Integer.MAX_VALUE;
    private volatile long outdoneSince;
    private volatile boolean stagedOpened;
    private volatile List<InputRow> engineRows;
    private volatile RouteEngine engine;
    private volatile Thread engineRuns;

    private void forgetEngine() {
        engine = null;
        engineRuns = null;
        engineRows = null;
    }

    private void engineLandedFirst() {
        List<InputRow> had = engineRows;
        synchronized (frontLock) {
            if (had == null || frontRun == null || frontRows != null) return;
            frontSource = "plan";
            frontRows = had;
        }
    }

    private boolean engineGoesOn(Object run, int threads, WaveRoute build, StringBuffer note) throws InterruptedException {
        RouteEngine on = engine;
        Thread runs = engineRuns;
        engine = null;
        engineRuns = null;
        if (on == null || !runs.isAlive() || carriedRun != null) return false;
        final PlanSearch[] search = new PlanSearch[1];
        final int[] known = {Integer.MAX_VALUE};
        search[0] = on.goOn(threads, () -> {
            int best = feed.ticks();
            PlanSearch s = search[0];
            if (s != null && best > 0 && best < known[0]) {
                known[0] = best;
                offerFound(s, build, run, best);
            }
            return planWanted(run);
        });
        if (search[0] == null) return false;
        planned = search[0];
        planRun = run;
        List<InputRow> had = engineRows;
        if (had != null && (feed.ticks() == 0 || had.size() < feed.ticks())) planRoute(run, had);
        try {
            runs.join();
        } finally {
            if (planRun == run) planRun = null;
            letGoOfPlan();
        }
        note.append(" plan[went on from the engine]");
        return true;
    }

    private int calmBeside(boolean rare) {
        return !feed.calming() ? 0 : RouteSmoothing.ON ? RouteSmoothing.THREADS : rare ? CALM_LIMIT / 2 : CALM_BESIDE;
    }

    private boolean exactLeads() {
        return feed.quietNanos() >= EXACT_AFTER_NANOS || EXACT_LEADS && feed.lately("exact", 1);
    }

    private boolean farAway() {
        RouteChainLane lane = chainLane;
        return lane != null && lane.farAway();
    }

    private boolean swapOwed() {
        WaveRoute swaps = swapping;
        return LIMIT > 0 && SWAP_OWED > 0.0 && swaps != null && !swaps.swapRests() && crew.sinceGain(SWAP_LANE) < SWAP_OWED;
    }

    private int longWorking() {
        return LONG_REST_LIMIT > 0 && feed.quietNanos() > LONG_REST_AFTER_NANOS ? Math.min(LONG_LIMIT, LONG_REST_LIMIT) : LONG_LIMIT;
    }

    private int working(boolean rare) {
        int turns = slower(rare);
        return turns == 1 ? SEARCH_LIMIT : Math.max(Math.min(2, LIMIT), LIMIT / turns) + (turns > 2 && swapOwed() ? 1 : 0);
    }

    private int slower(boolean rare) {
        if (rare && planQuiet() > 0L) return Math.max(1, TURNS);
        return rare || feed.ticks() < CALM_TAKES_LONG && feed.quietNanos() > HALF_AFTER_NANOS ? Math.min(2, Math.max(1, TURNS)) : 1;
    }

    private boolean gainsGrowRare() {
        int ticks = feed.ticks();
        return ticks > 0 && ticks < CALM_TAKES_LONG && (LIMIT > 0 || !smallCrew()) && feed.quietNanos() > TURNS_AFTER_NANOS;
    }

    private void tellSlowStop(RunGroup group) {
        if (slowStopTold == group) return;
        slowStopTold = group;
        if (!quiet) System.out.println("[PKC-ROUTE] threads that do not stop: " + group.busy(8));
    }

    public void shortenSpan(int first, int last) {
        trimKeepsLater = true;
        shorten(first, last);
        trimKeepsLater = false;
        freesMiddle = phase == Phase.RUNNING;
        if (freesMiddle) rememberAfter(first, last + 1, searchPatches);
    }

    private void lookEarlier() {
        if (!earlier) return;
        if (phase == Phase.RUNNING) {
            earlierWanted = mode == Mode.ROUTE;
            earlierOpen = false;
            earlierPress.stop();
            return;
        }
        if (earlierWanted) {
            earlierWanted = false;
            if (phase == Phase.FOUND && !userStopped && fast != null && liveTicks > 0 && tasSignature() == rowsSignature) {
                int threads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 4));
                earlierPress.start(inputData.getRows(), searchEnd, liveTicks, goal, searchPatches, threads, null);
                earlierOpen = true;
            }
        }
        if (!earlierOpen) return;
        if (tasSignature() != rowsSignature) {
            earlierOpen = false;
            earlierPress.stop();
        } else if (!earlierPress.running()) {
            earlierOpen = false;
            if (!quiet) System.out.println("[PKC-ROUTE] earlier start: " + earlierPress.note());
        }
    }

    void setEarlier(boolean on) {
        earlier = on;
    }

    String earlierNote() {
        return earlierPress.note();
    }

    private void letGo() {
        spent = false;
        worker = null;
        if (!searchKept) lastSearch = null;
        planned = null;
        portfolioMember = null;
        racePartner = null;
        wave = null;
        calming = null;
        unlooping = null;
        splicing = null;
        windowing = null;
        swapping = null;
        frontLandTraced = null;
        routeBound = null;
        shortener = null;
        compressor = null;
        synchronized (laneLock) {
            rivals.clear();
        }
    }

    private void watchHeap() {
        long now = System.nanoTime();
        if (now - heapReadAt < HEAP_POLL_NANOS) return;
        heapReadAt = now;
        PlanSearch.letIdleGo();
        double share = heapShare.getAsDouble();
        WaveRoute swaps = swapping;
        if (share > HEAP_SWAP_SHARE && swaps != null) swaps.cancel();
        if (share > HEAP_SWAP_SHARE && share != shareAtStart && !beamsTooBig && chainLanes.get() > 0 && feed.ticks() == 0) {
            stopBeams();
            stopsFarPlan(now, share);
            beamsStoppedAt = now;
            shareAtStart = share;
        }
        if ((beamsTooBig || planTooBig) && now - beamsStoppedAt < HEAP_SETTLE_NANOS && share <= HEAP_STOP_SHARE) shareAtStart = share;
        if (share > HEAP_CHAIN_SHARE && share != shareAtStart && !chainTooBig && chainLanes.get() > 0 && !stopsFarPlan(now, share)) {
            chainTooBig = true;
            shareAtStart = share;
        }
        if ((beamsTooBig || planTooBig || chainTooBig) && share == shareAtStart) return;
        if (share > HEAP_STOP_SHARE && !userStopped) {
            stopRun(true);
            heapStopped = true;
        }
    }

    private boolean stopsFarPlan(long now, double share) {
        PlanSearch far = planned;
        if (planTooBig || far == null || feed.ticks() > 0 || far.firstPossibleTick() < FAR_PLAN_TICKS) return false;
        planTooBig = true;
        beamsStoppedAt = now;
        shareAtStart = share;
        return true;
    }

    private void letGoOfPlan() {
        if (!planTooBig && !planNever && worker != null) return;
        planned = null;
        if (RouteAhead.ON && planTooBig) ahead.close();
    }

    private void stopBeams() {
        beamsTooBig = true;
        synchronized (frontSearches) {
            for (RouteSearch m : frontSearches) m.cancel();
        }
        RouteSearch p = search;
        if (p != null) p.cancel();
        RouteSearch m = portfolioMember;
        if (m != null) m.cancel();
        RouteSearch n = racePartner;
        if (n != null) n.cancel();
    }

    boolean beamsStopped() {
        return beamsTooBig;
    }

    boolean chainRuns() {
        return chainLanes.get() > 0;
    }

    String workNote() {
        return crew.ledger();
    }

    String runLine() {
        String result = phase == Phase.FOUND ? "found " + foundTicks + " ticks"
                : phase == Phase.FAILED ? "failed: " + failure : String.valueOf(phase).toLowerCase(Locale.ROOT);
        return String.format(Locale.ROOT, "[PKC-ROUTE] %s from tick %d, end tick %d, %s, stops %d%s, %.1fs | stages: %s| first by: %s | final by: %s | front: %s | lander: %s | probe: %s | staged: %s | %s | %s | calm: %s | choice: %s | gains: %s | exact: %s | %s | work: %s",
                mode == Mode.SHORTEN ? "shorten" : "route", searchEnd + 1, endAt + 1, result, stops, heapStopped ? " (memory full)" : "",
                (System.nanoTime() - searchStartedNanos) / 1e9, stageTimeline(), firstSource.isEmpty() ? "-" : firstSource, liveSource.isEmpty() ? "-" : liveSource, liveFrontNote(), liveLanderNote(), liveProbeNote(), liveStagedNote(), warmupNote, p0Note, feed.note() + calmNote + aheadNote, choiceNote, feed.ledger(), exactNote(), frames.note(), crew.ledger());
    }

    private void pollRun() {
        settleAfter();
        if (phase == Phase.RUNNING && remote == null) watchHeap();
        if (phase == Phase.RUNNING && mode == Mode.SHORTEN && remote == null) {
            pollTrim();
            return;
        }
        if (remote != null) {
            pollRemote();
            return;
        }
        if (phase == Phase.RUNNING && pollField()) return;
        if (phase != Phase.RUNNING || search == null) return;
        boolean changed = tasSignature() != rowsSignature || (liveTicks == 0 && startIndex() != endAt);
        if (changed) {
            stopPortfolio();
            search.cancel();
            RouteShortener sh = shortener;
            if (sh != null) sh.cancel();
            RouteCompressor rcx = compressor;
            if (rcx != null) rcx.cancel();
            stopPress();
        }
        if (!changed && gameRefuses() && searchesInTheGame()) return;
        boolean pressing = pressing(changed);
        final RouteSearch s = search;
        if (fast == null) {
            if (!changed && s.status() == RouteSearch.Status.RUNNING && System.nanoTime() > findDeadline) {
                deadlineHit = true;
                s.cancel();
            }
            mc.runOnServerThread(() -> s.step(sliceNanos));
        } else if (worker != null && worker.isAlive()) {
            progress(s);
            if (!changed) publishRoute();
            return;
        }
        if (fast != null && !changed) publishRoute();
        if (pressing) {
            elapsedNanos = Math.max(elapsedNanos, System.nanoTime() - searchStartedNanos);
            return;
        }
        if (changed) {
            backJob = null;
            checkJob = null;
        }
        if (backJob != null || checkJob != null || !changed && (rowsBack != null || afterJob != null || checksInSteps) && feed.waiting()) return;
        if (liveTicks > 0) {
            boolean joined = false;
            if (joining != null) {
                if (changed) joining.cancel();
                else if (joining.running()) return;
                else joined = showJoint(joining);
                joining = null;
            } else if (!changed && smoothsJoint()) {
                return;
            }
            if (!changed && pressedAt < 0 && !joined) offerCalmerPath(searchEnd);
            if (!changed) rememberWritten();
            search = null;
            compressor = null;
            shortener = null;
            takenBack = changed;
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        settle();
    }

    private void stopPortfolio() {
        stopSearches();
        feed.stop(userStopped);
    }

    private void stopSearches() {
        portfolioStopped = true;
        stopExact();
        RouteSearch m = portfolioMember;
        if (m != null) m.cancel();
        RouteSearch n = racePartner;
        if (n != null) n.cancel();
        WaveRoute w = wave;
        if (w != null) w.cancel();
        dropCarried();
        WaveRoute c = calming;
        if (c != null) c.cancel();
        closeLander();
        stopProbe();
        stopStaged();
        stopFront();
        tailRun = null;
        WaveRoute loop = unlooping;
        if (loop != null) loop.cancel();
        WaveRoute sp = splicing;
        if (sp != null) sp.cancel();
        WaveRoute ww = windowing;
        if (ww != null) ww.cancel();
        WaveRoute sw = swapping;
        if (sw != null) sw.cancel();
    }

    private void closeLander() {
        RouteLander l = lander;
        if (l == null) return;
        lander = null;
        landerNote = l.note() + ", tries " + l.tries() + ", " + l.work();
        l.close();
    }

    private boolean smallCrew() {
        return workerCount() < GIVE_WAY_SMALL;
    }

    private long giveWay(long worked) {
        long since = System.nanoTime();
        long after = smallCrew() ? GIVE_WAY_SMALL_NANOS : GIVE_WAY_AFTER_NANOS;
        if (LIMIT > 0 || !PLAN_FIRST || workerCount() >= GIVE_WAY_BELOW || since - searchStartedNanos < after) return 0L;
        long until = since + worked * GIVE_WAY;
        while (System.nanoTime() < until && planRun != null && feed.ticks() == 0 && frontRows == null && stagedRows == null && !portfolioStopped && !laneStop) {
            try {
                Thread.sleep(LANE_POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return System.nanoTime() - since;
    }

    private void runSliced(RouteSearch m, long nanos) {
        runSliced(m, nanos, null);
    }

    private void runSliced(RouteSearch m, long nanos, RouteSearch partner) {
        runSliced(m, nanos, partner, Integer.MAX_VALUE);
    }

    private long runSliced(RouteSearch m, long nanos, RouteSearch partner, int bandEnd) {
        long rested = 0L;
        long end = System.nanoTime() + nanos;
        while (true) {
            long left = end - System.nanoTime();
            if (left <= 0L) break;
            if (m.depth() >= bandEnd) break;
            long began = System.nanoTime();
            m.run(Math.min(feed.ticks() == 0 ? FIRST_SLICE_NANOS : LANDER_SLICE_NANOS, left));
            long rest = giveWay(System.nanoTime() - began);
            rested += rest;
            end += rest;
            RouteLander l = lander;
            if (l != null) l.offer(shorterMisses(m.nearMisses()));
            if (SimTrace.ON && feed.ticks() == 0) traceSlice("p", m, l);
            if (m.status() != RouteSearch.Status.RUNNING || portfolioStopped || laneStop) break;
            if (l != null && feed.ticks() == 0 && l.best() != null) break;
            if (feed.ticks() == 0 && stagedRows != null) break;
            if (feed.ticks() == 0 && frontRows != null) break;
            if (switchReady()) break;
            if (partner != null && partner.status() == RouteSearch.Status.FOUND) break;
        }
        return rested;
    }

    private final StringBuilder sliceTrail = new StringBuilder();

    private final java.util.Map<String, String> sliceSeen = new java.util.HashMap<String, String>();

    private void traceSlice(String who, RouteSearch m, RouteLander l) {
        List<RouteSearch.NearMiss> ms = m.nearMisses();
        String state = String.format(Locale.ROOT, "depth %d misses %d closest %s | lander tries %d waiting %d best %s", m.depth(), ms.size(),
                ms.isEmpty() ? "-" : String.format(Locale.ROOT, "%.3f at %dt", ms.get(0).distance, ms.get(0).ticks),
                l == null ? 0 : l.tries(), l == null ? 0 : l.waiting(), l == null || l.best() == null ? "-" : "" + l.best().size());
        synchronized (sliceTrail) {
            if (state.equals(sliceSeen.put(who, state))) return;
            sliceTrail.append(String.format(Locale.ROOT, "%n    %.2fs %s sims %.2fM %s", (System.nanoTime() - searchStartedNanos) / 1e9,
                    who, m.simTicks() / 1e6, state));
        }
    }

    private volatile RouteLander frontLandTraced;

    private void traceFirst() {
        synchronized (sliceTrail) {
            System.out.println("  slices up to the first route (p = portfolio member, bN = front beam):" + sliceTrail);
            sliceTrail.setLength(0);
            sliceSeen.clear();
        }
        traceLander("lander", lander);
        traceLander("front lander", frontLandTraced);
    }

    private void traceLander(String name, RouteLander l) {
        if (l == null) return;
        StringBuilder sb = new StringBuilder();
        for (String t : l.trail()) sb.append(String.format(Locale.ROOT, "%n    ")).append(t);
        System.out.println(String.format(Locale.ROOT, "  %s: %s, tries (seconds since it was made at %.2fs):%s", name,
                l.work(), l.sinceNanos(searchStartedNanos) / 1e9, sb));
    }

    private List<RouteSearch.NearMiss> shorterMisses(List<RouteSearch.NearMiss> misses) {
        int cap = laneBestTicks;
        if (cap <= 0) return misses;
        List<RouteSearch.NearMiss> out = new ArrayList<RouteSearch.NearMiss>(misses.size());
        for (RouteSearch.NearMiss n : misses) if (n.ticks < cap) out.add(n);
        return out;
    }

    private boolean submit(List<InputRow> rows, String source) {
        if (rows == null || rows.isEmpty()) return false;
        synchronized (laneLock) {
            for (List<InputRow> r : refusedRows) if (r == rows) return false;
            offerRival(rows, source);
            RouteJointLane mix = mixing;
            if (mix != null && !"mix".equals(source)) mix.offer(rows);
            if (!"splice".equals(source) && !"improve".equals(source) && (windowPlain || !"window".equals(source) && !"swap".equals(source)) && (plainBest == null || rows.size() < plainBest.size())) {
                plainBest = rows;
                plainVersion++;
                plainSince = System.nanoTime();
            }
            if (laneBest != null && rows.size() >= laneBest.size()) return false;
            laneBest = rows;
            laneSource = source;
            laneBestTicks = rows.size();
            laneVersion++;
            feed.found(rows, source);
            return true;
        }
    }

    private void collectLater() {
        List<InputRow> l = landed();
        if (l != null) submit(l, landedSource(l));
        List<InputRow> hl = hopLater;
        if (hl != null) submit(hl, "front hop");
        List<InputRow> tl = tailLater;
        if (tl != null) submit(tl, tailSource);
        List<InputRow> cd = carriedRoute();
        if (cd != null) submit(cd, "plan of the End row");
    }

    private Thread watchLanes() {
        final RouteFeed own = feed;
        Thread t = crew.thread("pkc-route-watch", () -> {
            try {
                while (!portfolioStopped && feed == own) {
                    collectLater();
                    Thread.sleep(FEED_POLL_MILLIS);
                }
            } catch (InterruptedException ignored) {
            }
        });
        t.start();
        return t;
    }

    private void openLanes(List<InputRow> first, String source) {
        synchronized (laneLock) {
            laneBest = first;
            laneBestTicks = first.size();
            laneSource = source;
            laneVersion = 0;
            plainBest = first;
            plainVersion = 0;
            plainSince = System.nanoTime();
            basins.clear();
            basinsSeen.clear();
            basinsSeen.add(first);
            feed.found(first, source);
        }
    }

    private boolean submitPlain(List<InputRow> rows, String source) {
        synchronized (laneLock) {
            int before = plainVersion;
            submit(rows, source);
            return plainVersion != before;
        }
    }

    private void awaitSide() {
        if (LIMIT <= 0) return;
        while (!laneStop && !portfolioStopped && tailLanes.get() > 0 && feed.ticks() < CALM_TAKES_LONG && feed.quietNanos() < SIDE_QUIET_NANOS) {
            java.util.concurrent.locks.LockSupport.parkNanos(LANE_POLL_MILLIS * 1_000_000L);
            if (Thread.currentThread().isInterrupted()) return;
        }
    }

    private boolean sidesOver() {
        return LIMIT > 0 && tailLanes.get() > 0 && feed.ticks() < CALM_TAKES_LONG && feed.quietNanos() > SIDE_OVER_NANOS;
    }

    private void improveSideBySide(final InputRow template, final int winner, final int index, final ConstraintGoal g,
                                   final RouteSearch.Patches patches, final long capEnd)
            throws InterruptedException {
        improvingBasin = false;
        laneStop = false;
        final int total = workerCount();
        final int waveThreads = Math.max(1, Math.min(WAVE_LANE_THREADS, total / 2));
        final int squeezeThreads = Math.max(2, total - waveThreads - Math.max(1, Math.min(MEMBER_LANE_THREADS, total - waveThreads - LANDER_THREADS))
                - LANDER_THREADS);
        final boolean ownCompress = compressLane;
        final boolean ownSplice = spliceLane;
        final boolean improving = improveLane && ownSplice;
        final boolean compressRuns = ownCompress && !(improving && improveSqueeze);
        final boolean lateShorten = shortenLate && (compressRuns || ownSplice);
        final boolean improveWide = compressRuns || ownSplice;
        final int shortenThreads = ownCompress ? Math.max(1, squeezeThreads - squeezeThreads / 2) : squeezeThreads;
        final int compressThreads = ownCompress ? Math.max(1, squeezeThreads / 2) : squeezeThreads;
        final int spliceThreads = Math.max(1, total / 4);
        final java.util.concurrent.atomic.AtomicIntegerArray doneOn = new java.util.concurrent.atomic.AtomicIntegerArray(
                new int[] {Integer.MAX_VALUE, Integer.MAX_VALUE, -1, compressRuns ? -1 : Integer.MAX_VALUE, ownSplice ? -1 : Integer.MAX_VALUE,
                        windowLane ? -1 : Integer.MAX_VALUE});
        Thread squeezeLane = crew.thread("pkc-route-squeeze-lane", () -> {
            try {
                awaitSide();
                while (!laneStop && !portfolioStopped) {
                    List<InputRow> rows;
                    int ver;
                    synchronized (laneLock) {
                        rows = plainBest;
                        ver = plainVersion;
                    }
                    if (ver == doneOn.get(2) || chainAlone()) {
                        Thread.sleep(LANE_POLL_MILLIS);
                        continue;
                    }
                    if (sidesOver()) {
                        doneOn.set(2, ver);
                        continue;
                    }
                    if (lateShorten && !cheapDone(doneOn) && System.nanoTime() - plainSince < LATE_NANOS) {
                        if (System.nanoTime() > capEnd) break;
                        Thread.sleep(LANE_POLL_MILLIS);
                        continue;
                    }
                    long budget = Math.min(shortenNanos, capEnd - System.nanoTime());
                    if (budget <= 0L) break;
                    boolean spare = shortenSpread && cheapDone(doneOn);
                    RouteShortener sh = shortener(template, winner, spare ? Math.max(shortenThreads, total / 2) : shortenThreads)
                            .stall(SHORTEN_STALL_NANOS).stallSims(SHORTEN_STALL_SIMS);
                    if (shortenStream) sh.onBest(got -> submit(got, "shorten"));
                    shortener = sh;
                    if (laneStop || portfolioStopped) {
                        shortener = null;
                        break;
                    }
                    long ts = System.nanoTime();
                    SimTrace.enter("improve shorten");
                    List<InputRow> cut = sh.shorten(rows, budget);
                    SimTrace.enter(null);
                    shortener = null;
                    stage("shorten", ts, rows.size(), size(cut));
                    if (submitPlain(cut, "shorten")) continue;
                    if (laneStop || portfolioStopped) break;
                    if (ownCompress) {
                        doneOn.set(2, ver);
                        continue;
                    }
                    long squeeze = Math.min(COMPRESS_NANOS, capEnd - System.nanoTime());
                    if (squeeze <= 0L) break;
                    RouteCompressor rc = new RouteCompressor(fast.workers(squeezeThreads), fast.start, index, patches, g)
                            .template(template).stall(COMPRESS_STALL_NANOS);
                    compressor = rc;
                    long tc = System.nanoTime();
                    SimTrace.enter("improve compress");
                    List<InputRow> squeezed = rc.compress(rows, squeeze);
                    SimTrace.enter(null);
                    compressor = null;
                    stage("compress", tc, rows.size(), size(squeezed));
                    if (submitPlain(squeezed, "compress")) continue;
                    doneOn.set(2, ver);
                }
            } catch (Throwable ignored) {
            } finally {
                SimTrace.enter(null);
                doneOn.set(2, Integer.MAX_VALUE);
            }
        });
        Thread compressOwn = crew.thread("pkc-route-compress-lane", () -> {
            try {
                awaitSide();
                while (compressRuns && !laneStop && !portfolioStopped) {
                    List<InputRow> rows;
                    int ver;
                    synchronized (laneLock) {
                        rows = plainBest;
                        ver = plainVersion;
                    }
                    if (ver == doneOn.get(3) || chainAlone()) {
                        Thread.sleep(LANE_POLL_MILLIS);
                        continue;
                    }
                    long squeeze = Math.min(COMPRESS_NANOS, capEnd - System.nanoTime());
                    if (squeeze <= 0L) break;
                    RouteCompressor rc = new RouteCompressor(fast.workers(compressThreads), fast.start, index, patches, g)
                            .template(template).stall(COMPRESS_STALL_NANOS);
                    compressor = rc;
                    long tc = System.nanoTime();
                    SimTrace.enter("improve compress");
                    List<InputRow> squeezed = rc.compress(rows, squeeze);
                    SimTrace.enter(null);
                    compressor = null;
                    stage("compress", tc, rows.size(), size(squeezed));
                    if (submitPlain(squeezed, "compress")) continue;
                    doneOn.set(3, ver);
                }
            } catch (Throwable ignored) {
            } finally {
                SimTrace.enter(null);
                doneOn.set(3, Integer.MAX_VALUE);
            }
        });
        Thread spliceOwn = crew.thread("pkc-route-splice-lane", () -> {
            try {
                awaitSide();
                int extras = 0;
                while (ownSplice && !laneStop && !portfolioStopped) {
                    List<InputRow> rows;
                    int ver;
                    synchronized (laneLock) {
                        rows = plainBest;
                        ver = plainVersion;
                    }
                    if (chainAlone()) {
                        Thread.sleep(LANE_POLL_MILLIS);
                        continue;
                    }
                    if (ver == doneOn.get(4)) {
                        List<InputRow> extra = improving && extras < BASIN_EXTRAS && !sidesOver() ? nextBasin() : null;
                        long left = Math.min(BASIN_NANOS, capEnd - System.nanoTime());
                        if (extra == null || left <= 0L) {
                            Thread.sleep(LANE_POLL_MILLIS);
                            continue;
                        }
                        extras++;
                        doneOn.set(4, -2);
                        improvingBasin = true;
                        try {
                            runImprove(template, extra, improveWide ? besidePlan(total) : Math.max(1, total / 4), left, null, "basin");
                        } finally {
                            improvingBasin = false;
                        }
                        doneOn.set(4, ver);
                        continue;
                    }
                    long budget = Math.min(improving ? IMPROVE_NANOS : SPLICE_NANOS, capEnd - System.nanoTime());
                    if (budget <= 0L) break;
                    if (improving) {
                        WaveRoute.Squeeze squeeze = !improveSqueeze ? null : (from, nanos) -> {
                            RouteCompressor rc = new RouteCompressor(fast.workers(compressThreads), fast.start, index, patches, g)
                                    .template(template).stall(COMPRESS_STALL_NANOS);
                            compressor = rc;
                            String was = SimTrace.enter("improve compress");
                            try {
                                return laneStop || portfolioStopped ? null : rc.compress(from, Math.min(nanos, COMPRESS_NANOS));
                            } finally {
                                SimTrace.enter(was);
                                compressor = null;
                            }
                        };
                        runImprove(template, rows, improveWide ? besidePlan(total) : Math.max(1, total / 4), budget, squeeze, "improve");
                        doneOn.set(4, ver);
                        continue;
                    }
                    WaveRoute w = waveOn(template);
                    splicing = w;
                    long ts = System.nanoTime();
                    SimTrace.enter("improve splice");
                    List<InputRow> cut = w.splice(rows, spliceThreads, budget);
                    SimTrace.enter(null);
                    splicing = null;
                    stage("splice [" + w.spliceBrief + "]", ts, rows.size(), size(cut));
                    submit(cut, "splice");
                    doneOn.set(4, ver);
                }
            } catch (Throwable ignored) {
            } finally {
                SimTrace.enter(null);
                splicing = null;
                doneOn.set(4, Integer.MAX_VALUE);
            }
        });
        final java.util.concurrent.atomic.AtomicInteger windowOn = new java.util.concurrent.atomic.AtomicInteger(-1);
        Thread windowOwn = crew.thread("pkc-route-window-lane", () -> {
            awaitSide();
            runWindows(template, doneOn, windowOn, capEnd);
        });
        final java.util.concurrent.atomic.AtomicBoolean swapOver = new java.util.concurrent.atomic.AtomicBoolean(!swapLane);
        Thread swapOwn = crew.thread("pkc-route-swap-lane", () -> {
            try {
                awaitSide();
                if (swapLane) runSwaps(template, swapShare(swapCrew(total)));
            } catch (Throwable ignored) {
            } finally {
                swapOver.set(true);
            }
        });
        final RouteJointLane mix = new RouteJointLane();
        Thread mixOwn = crew.thread("pkc-route-mix-lane", () -> {
            awaitSide();
            runMix(template, mix);
        });
        Thread[] lanes = {windowOwn, swapOwn, squeezeLane, compressOwn, spliceOwn, mixOwn};
        for (Thread t : lanes) {
            t.start();
        }
        int published = 0;
        int plainSeen = 0;
        try {
            while (!portfolioStopped) {
                List<InputRow> hl = hopLater;
                List<InputRow> tl = tailLater;
                if (improving) {
                    RouteLander ll = lander;
                    noteBasin(stagedRows);
                    noteBasin(ll == null ? null : ll.best());
                    noteBasin(frontRows);
                    noteBasin(hl);
                    noteBasin(tl);
                }
                List<InputRow> rows;
                int ver;
                int plainVer;
                boolean plainLeads;
                synchronized (laneLock) {
                    rows = laneBest;
                    ver = laneVersion;
                    plainVer = plainVersion;
                    plainLeads = laneBest == plainBest;
                }
                if (plainVer != plainSeen) {
                    plainSeen = plainVer;
                    WaveRoute sp = splicing;
                    if (sp != null && improving && (improvingBasin || !improveGained || plainLeads)) {
                        sp.cancel();
                        RouteCompressor rc = compressor;
                        if (rc != null && !compressRuns) rc.cancel();
                    }
                }
                if (ver != published) {
                    WaveRoute ww = windowing;
                    if (ww != null && windowOn.get() < ver) ww.cancel();
                    stage("new best", System.nanoTime(), 0, rows.size());
                    published = ver;
                    continue;
                }
                RouteBound proven = routeBound;
                if (STOP_PROVEN && proven != null && proven.shortest(rows.size())) {
                    stage("shortest for the known moves", System.nanoTime(), rows.size(), rows.size());
                    break;
                }
                if (engineSettled > 0 && rows.size() <= engineSettled) {
                    stage("settled by the engine", System.nanoTime(), rows.size(), rows.size());
                    break;
                }
                if (EXACT_STOPS && shortestPossible(rows.size())) {
                    stage("shortest possible", System.nanoTime(), rows.size(), rows.size());
                    break;
                }
                WaveRoute swaps = swapping;
                if (swaps != null) swaps.swapThreads(swapShare(swapCrew(total)));
                boolean swapped = swapOver.get() || swaps != null && swaps.swapResting(rows);
                boolean nearer = asksNearer();
                if (!nearer && gainsAreOver(swapped)) {
                    stage(swapped ? "quiet" : "quiet, swaps open", System.nanoTime(), rows.size(), rows.size());
                    break;
                }
                if (sidesOver()) {
                    WaveRoute sp = splicing;
                    if (sp != null) sp.cancel();
                    RouteCompressor rc = compressor;
                    if (rc != null) rc.cancel();
                    RouteShortener sh = shortener;
                    if (sh != null) sh.cancel();
                }
                boolean settled = true;
                for (int i = 0; i < doneOn.length(); i++) {
                    int d = doneOn.get(i);
                    if (d != Integer.MAX_VALUE && d != (i != 5 ? plainVer : ver)) settled = false;
                }
                if (hopKept && frontHop != null) settled = false;
                if (tailLanes.get() > 0 || chainLanes.get() > 0) settled = false;
                if (!swapped || mix.busy()) settled = false;
                if (staged != null && stagedShare > 0 && stagedRows == null) settled = false;
                if (settled && !nearer || System.nanoTime() > (chainAlone() ? capEnd + LONG_GOES_ON_NANOS : capEnd)) break;
                Thread.sleep(LANE_POLL_MILLIS);
            }
        } finally {
            laneStop = true;
            WaveRoute w = wave;
            if (w != null) w.cancel();
            RouteSearch m = portfolioMember;
            if (m != null) m.cancel();
            RouteShortener sh = shortener;
            if (sh != null) sh.cancel();
            RouteCompressor rc = compressor;
            if (rc != null) rc.cancel();
            WaveRoute sp = splicing;
            if (sp != null) sp.cancel();
            WaveRoute ww = windowing;
            if (ww != null) ww.cancel();
            WaveRoute sw = swapping;
            if (sw != null) sw.cancel();
            exactClosed = true;
            stopExact();
            for (Thread t : lanes) t.join();
            shortener = null;
            compressor = null;
            laneStop = false;
        }
    }

    private static final long SWAP_WAIT_NANOS = Long.getLong("pkc.route.swapWaitMs", 2000L) * 1_000_000L;
    private static final long SWAP_AFTER_NANOS = Long.getLong("pkc.route.swapAfterMs", 5000L) * 1_000_000L;
    private static final int SWAP_SHARE = Integer.getInteger("pkc.route.swapShare", 4);
    private static final int SWAP_CREW = Integer.getInteger("pkc.route.swapCrew", 8);

    private static final int BESIDE_SHARE = Integer.getInteger("pkc.route.besideShare", 4);

    private int besidePlan(int total) {
        return Math.max(1, total / (tailLanes.get() > 0 ? BESIDE_SHARE : 2));
    }

    private boolean limits() {
        return LIMIT > 0 || SMALL_LONG_LIMIT > 0 && feed.ticks() >= CALM_TAKES_LONG;
    }

    private boolean chainAlone() {
        return CHAIN_ALONE && chainLanes.get() > 0 && feed.ticks() >= CALM_TAKES_LONG;
    }

    private int swapCrew(int total) {
        return LIMIT > 0 ? Math.max(total, Math.min(allWorkers(), SWAP_CREW)) : total;
    }

    private int swapShare(int total) {
        if (chainAlone()) return 1;
        if (tailLanes.get() == 0) return Math.max(1, total * 3 / 4);
        String source = laneSource;
        boolean planLeads = source != null && (source.startsWith("plan") || source.startsWith("loose"));
        boolean fresh = System.nanoTime() - firstFoundNanos < SWAP_WAIT_NANOS;
        return Math.max(1, planLeads || fresh ? total / SWAP_SHARE : total / 2);
    }

    private boolean pairsOpen() {
        PlanSearch search = planned;
        return search != null && search.pairsOpen();
    }

    private boolean asksNearer() {
        ExactLane asking = exact;
        return asking != null && asking.near(feed.ticks()) && feed.quietNanos() < EXACT_WAIT_NANOS;
    }

    private boolean owesLap() {
        ExactLane asking = exact;
        return asking != null && asking.owesLap(feed.ticks());
    }

    private long planQuiet() {
        PlanSearch search = planned;
        return search == null ? Long.MAX_VALUE : search.nanosOn(feed.ticks() - 1);
    }

    static long earlyQuiet(double gainSeconds) {
        double most = EARLY_QUIET_NANOS / 1.0e9;
        double early = Math.min(most, EARLY_LEAST_SECONDS + EARLY_PER_SECOND * gainSeconds);
        return (long) (Math.max(early, Math.min(gainSeconds, EARLY_MOST_SECONDS)) * 1.0e9);
    }

    private long joinedQuiet() {
        return Math.max(JOINED_QUIET_NANOS, (long) (JOINED_QUIET_SHARE * feed.gainSeconds() * 1.0e9));
    }

    private boolean onlyExactIsLeft() {
        int ticks = feed.ticks();
        return engineJoined && !onlyCalm && ticks > 0 && ticks < CALM_TAKES_LONG && feed.quietNanos() > joinedQuiet() && owesLap();
    }

    private boolean longSpent(long quiet) {
        if (!limits() || LONG_SPENT_SECONDS <= 0.0 || feed.ticks() < CALM_TAKES_LONG || quiet < JOINED_QUIET_NANOS) return false;
        double since = crew.searchedSinceGain();
        double enough = Math.max(LONG_SPENT_SECONDS, LONG_SPENT_SHARE * (crew.coreSeconds() - since));
        return since > (owesLap() ? LONG_LAP_SHARE * enough : enough) * patience();
    }

    private double patience() {
        return SHUT_PATIENCE > 1.0 && goalShutBelow(feed.ticks()) ? SHUT_PATIENCE : 1.0;
    }

    private boolean goalShutBelow(int ticks) {
        long known = shutBelow;
        if (known >> 1 == ticks) return (known & 1L) != 0L;
        FastRoute f = fast;
        ConstraintGoal where = goal;
        RouteSearch.Patches patches = searchPatches;
        if (f == null || where == null || patches == null || ticks <= 0) return false;
        boolean shut = RouteGoalShut.justBelow(f.timeline(patches, searchEnd, MAX_TICKS), where.region(), ticks);
        if (shut) stage("goal shut just below", System.nanoTime(), ticks, ticks);
        shutBelow = (long) ticks << 1 | (shut ? 1L : 0L);
        return shut;
    }

    private boolean gainsAreOver(boolean swapped) {
        long quiet = feed.quietNanos();
        long pace = workerCount() < 16 ? 1L : 2L;
        if (engineJoined && feed.ticks() < CALM_TAKES_LONG) return quiet > joinedQuiet() + (owesLap() ? JOINED_LAP_NANOS : 0L);
        if (longSpent(quiet)) return true;
        if (limits() && feed.ticks() >= CALM_TAKES_LONG && quiet > (owesLap() ? Math.max(SPENT_QUIET_NANOS, SPENT_LAP_NANOS) : SPENT_QUIET_NANOS) && crew.coreSeconds() > LONG_CORE_SECONDS) return true;
        if (chainLanes.get() > 0 || feed.ticks() >= CALM_TAKES_LONG) return quiet > Math.max(feed.ticks() >= CALM_TAKES_LONG ? LONG_QUIET_NANOS : QUIET_NANOS, CHAIN_QUIET_NANOS_PER_TICK * feed.ticks()) * patience();
        if (EARLY_END && !pairsOpen() && !(quiet < SWAP_QUIET_NANOS && swapOwed()) && feed.planLanded() && feed.gainSeconds() <= EARLY_MOST_SECONDS && Math.min(quiet, planQuiet()) > earlyQuiet(feed.gainSeconds())) return true;
        if (tailLanes.get() > 0 && quiet < (pairsOpen() ? PAIRS_QUIET_NANOS : PLAN_QUIET_NANOS) / pace || quiet < QUIET_NANOS || !swapped && quiet < SWAP_QUIET_NANOS / pace) return false;
        return planCovers || tailLanes.get() > 0 || quiet > QUIET_SHARE * feed.gainSeconds() * 1.0e9;
    }

    private void runMix(InputRow template, RouteJointLane mix) {
        if (!RouteJointLane.ON) return;
        long began = System.nanoTime();
        int before = laneBestTicks;
        SimTrace.enter("improve mix");
        try {
            FastRoute f = fast;
            if (f == null) return;
            FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            WaveRoute build = new WaveRoute(base, f.start, goal, field, template).timeline(timeline);
            synchronized (laneLock) {
                mix.offer(laneBest);
                for (Rival r : rivals) if (r.rows != laneBest) mix.offer(r.rows);
                mixing = mix;
            }
            mix.run(build, base, timeline, planStart(f, template), goal, this::chainAlone, () -> laneStop || portfolioStopped, got -> submit(got, "mix"));
        } catch (Throwable ignored) {
        } finally {
            mixing = null;
            SimTrace.enter(null);
            stage("mix lane [" + mix.note() + "]", began, before, laneBestTicks);
        }
    }

    private void runSwaps(InputRow template, int threads) {
        WaveRoute w = waveOn(template);
        swapping = w;
        long ts = System.nanoTime();
        SimTrace.enter("improve swap");
        int before = laneBestTicks;
        try {
            if (laneStop || portfolioStopped) return;
            w.swapRests(() -> SWAP_AFTER_NANOS > 0L && chainAlone() && feed.quietNanos() < SWAP_AFTER_NANOS);
            w.swapLane(() -> {
                synchronized (laneLock) {
                    return laneBest;
                }
            }, got -> submit(got, "swap"), threads);
        } finally {
            SimTrace.enter(null);
            stage("swap lane [" + w.swapNote() + "]", ts, before, laneBestTicks);
        }
    }

    private void runWindows(InputRow template, java.util.concurrent.atomic.AtomicIntegerArray doneOn,
                            java.util.concurrent.atomic.AtomicInteger windowOn, long capEnd) {
        try {
            while (windowLane && !laneStop && !portfolioStopped && System.nanoTime() < capEnd) {
                List<InputRow> rows;
                int ver;
                synchronized (laneLock) {
                    rows = laneBest;
                    ver = laneVersion;
                }
                if (ver == doneOn.get(5) || chainAlone()) {
                    Thread.sleep(LANE_POLL_MILLIS);
                    continue;
                }
                WaveRoute w = waveOn(template);
                windowOn.set(ver);
                w.contactSwap = !swapLane && w.contactSwap;
                w.swapStale = () -> {
                    synchronized (laneLock) {
                        return laneStop || windowOn.get() != laneVersion;
                    }
                };
                windowing = w;
                if (laneStop || portfolioStopped) break;
                long tw = System.nanoTime();
                SimTrace.enter("improve window");
                List<InputRow> cut = null;
                try {
                    cut = w.window(rows, got -> {
                        synchronized (laneLock) {
                            if (submit(got, "window")) windowOn.set(laneVersion);
                        }
                    });
                } finally {
                    SimTrace.enter(null);
                    windowing = null;
                    stage("window [" + w.windowNote + ", " + w.windowSims / 1000L + "k sims]", tw, rows.size(), size(cut));
                }
                doneOn.set(5, windowOn.get());
            }
        } catch (Throwable ignored) {
        } finally {
            SimTrace.enter(null);
            windowing = null;
            doneOn.set(5, Integer.MAX_VALUE);
        }
    }

    private boolean cheapDone(java.util.concurrent.atomic.AtomicIntegerArray doneOn) {
        int plainVer;
        synchronized (laneLock) {
            plainVer = plainVersion;
            if (doneOn.get(5) != Integer.MAX_VALUE && doneOn.get(5) != laneVersion) return false;
        }
        for (int i = 3; i <= 4; i++) {
            int d = doneOn.get(i);
            if (d != Integer.MAX_VALUE && d != plainVer) return false;
        }
        return true;
    }

    private void noteBasin(List<InputRow> rows) {
        if (rows == null) return;
        synchronized (laneLock) {
            for (List<InputRow> seen : basinsSeen) if (seen == rows) return;
            basinsSeen.add(rows);
            if (rows != plainBest) basins.add(rows);
        }
    }

    private List<InputRow> nextBasin() {
        synchronized (laneLock) {
            List<InputRow> pick = null;
            for (List<InputRow> b : basins) if (b != plainBest && (pick == null || b.size() < pick.size())) pick = b;
            if (pick != null) basins.remove(pick);
            return pick;
        }
    }

    private void runImprove(InputRow template, List<InputRow> rows, int threads, long budget, WaveRoute.Squeeze squeeze,
                            String name) throws Exception {
        WaveRoute w = waveOn(template);
        splicing = w;
        long ts = System.nanoTime();
        String was = SimTrace.enter("improve " + name);
        List<InputRow> cut = null;
        improveGained = false;
        try {
            cut = w.improve(rows, threads, budget, squeeze, got -> {
                improveGained = true;
                submit(got, "improve");
            });
        } finally {
            SimTrace.enter(was);
            splicing = null;
            stage(name + " [" + w.improveNote + ", " + String.format(Locale.ROOT, "%.1fM sims", w.improveSims / 1e6) + "]", ts,
                    rows.size(), size(cut));
        }
        submit(cut, "improve");
    }

    private String liveLanderNote() {
        RouteLander l = lander;
        return l == null ? landerNote : l.note() + ", tries " + l.tries() + ", " + l.work();
    }

    private String landedSource(List<InputRow> rows) {
        return rows == exactRows ? "exact" : rows == stagedRows ? "staged" : rows == frontRows ? frontSource : "lander";
    }

    private List<InputRow> landed() {
        List<InputRow> asked = exactRows;
        List<InputRow> searched = searched();
        return asked != null && (searched == null || asked.size() <= searched.size()) ? asked : searched;
    }

    private List<InputRow> searched() {
        List<InputRow> st = stagedRows;
        RouteLander l = lander;
        List<InputRow> lb = l == null ? null : l.best();
        List<InputRow> fr = frontRows;
        List<InputRow> other = fr == null ? lb : lb != null && lb.size() < fr.size() ? lb : fr;
        if (st == null) return other;
        return other != null && other.size() < st.size() ? other : st;
    }

    private long tasSignature() {
        return tasSignature(goalRow());
    }

    private long tasSignature(int goalAt) {
        long h = inputData.rowSignatureHash();
        BlockOverrides overrides = inputData.getBlockOverrides();
        h = h * 31 + (overrides == null ? 0 : overrides.modCount());
        Vec3dCore at = simulator.getStartPosition();
        Vec3dCore speed = simulator.getStartVelocity();
        h = h * 31 + java.util.Arrays.hashCode(new double[] {at.x, at.y, at.z, speed.x, speed.y, speed.z, simulator.getStartYaw()});
        TickConstraints tc = solverState.tickConstraintsOrNull(goalAt);
        if (tc == null) return h;
        for (Constraint c : tc.getConstraints()) {
            if (!ConstraintGoal.counts(c)) continue;
            h = h * 31 + java.util.Arrays.hashCode(new double[] {c.getField().ordinal(), c.getOp().ordinal(), c.getValue(),
                    c.getLo(), c.getHi(), c.isLoInclusive() ? 1 : 0, c.isHiInclusive() ? 1 : 0});
        }
        return h;
    }

    private int goalRow() {
        if (mode == Mode.SHORTEN) return trimFirst + (liveTicks > 0 ? liveTicks : trimFrom);
        return liveTicks > 0 ? searchEnd + liveTicks : spanFirst >= 0 ? spanFirst + spanRows : endIndex();
    }

    private RouteSearch.Patches frozenPatches() {
        return frozenPatches(live -> live);
    }

    private RouteSearch.Patches frozenPatches(UnaryOperator<List<BlockOverride>> timing) {
        BlockOverrides live = inputData.getBlockOverrides();
        final BlockOverrides overrides = new BlockOverrides();
        if (live != null) overrides.replaceAll(timing.apply(new ArrayList<BlockOverride>(live.all())));
        return new RouteSearch.Patches() {
            @Override
            public List<BlockPatch> at(int row) {
                return overrides.isEmpty() ? Collections.<BlockPatch>emptyList() : overrides.patchesAtRow(row);
            }
        };
    }

    private void launch() {
        final RouteSearchConfig config = baseConfig();
        launchWith(config);
    }

    private RouteSearchConfig baseConfig() {
        final RouteSearchConfig config = new RouteSearchConfig();
        config.maxTicks = MAX_TICKS;
        config.beamWidth = beamWidth();
        config.reference = reference;
        config.field = field;
        config.rests = this::restsForChain;
        if (fast != null) {
            config.randomContinuations = FAST_RANDOM;
            config.holdTicks = FAST_HOLDS.clone();
            config.groupMargin = FAST_GROUP_MARGIN;
            config.nearMisses = NEAR_MISSES;
            config.nearMissRadius = NEAR_MISS_RADIUS;
            if (beamStage > 0) {
                config.archive = true;
                config.archiveMaxEntries = (int) Math.min(Integer.MAX_VALUE,
                        Math.min(ARCHIVE_MOST_BYTES, Runtime.getRuntime().maxMemory() / 3) / ARCHIVE_BYTES_PER_ENTRY);
            }
        }
        if (tuning != null) tuning.accept(config);
        return config;
    }

    private void launchWith(final RouteSearchConfig config) {
        final int index = searchEnd;
        shortener = null;
        shortened = null;
        wave = null;
        waveRows = null;
        wavePlain = null;
        calmNote = "";
        choiceNote = "";
        synchronized (laneLock) {
            rivals.clear();
        }
        final InputRow template = templateAt(index);
        feedTemplate = template;
        feedCame = turnBefore(index);
        final RouteSearch.Patches patches = searchPatches;
        final ConstraintGoal g = goal;
        if (fast != null) {
            final RouteSearch s = new RouteSearch(fast.sim, fast.start, index, template, g, config, patches);
            s.setWorkers(fast.workers(mainWorkers()));
            search = s;
            lastSearch = s;
            workerError = null;
            portfolioStopped = false;
            portfolioExpanded = 0;
            portfolioNanos = 0;
            final boolean portfolio = beamStage == 0;
            worker = crew.thread("pkc-route-search", () -> routeWorker(s, portfolio, config, index, template, g, patches));
            worker.start();
            return;
        }
        engineFirst = false;
        final Checkpoint cp = searchStart;
        search = mc.runOnServerThread(() -> new RouteSearch(simulator, cp, index, template, g, config, patches));
        lastSearch = search;
    }

    private void unloopBeside(InputRow template, List<InputRow> rows) {
        Thread t = crew.thread("pkc-route-unloop", () -> {
            unloop(template, rows);
            SimTrace.enter(null);
        });
        t.start();
    }

    private void unloop(InputRow template, List<InputRow> rows) {
        if (portfolioStopped || rows.size() < UNLOOP_MIN_TICKS || feed.ticks() < rows.size()) return;
        WaveRoute w = waveOn(template);
        unloopTicks = rows.size();
        unlooping = w;
        long t = System.nanoTime();
        List<InputRow> cut = null;
        String was = SimTrace.enter("unloop");
        try {
            if (!portfolioStopped) cut = w.unloop(rows, besidePlan(workerCount()), UNLOOP_NANOS);
        } catch (Throwable ignored) {
            cut = null;
        } finally {
            unlooping = null;
            SimTrace.enter(was);
        }
        stage("unloop [" + w.loopNote + "]", t, rows.size(), size(cut));
        if (cut != null && cut.size() < rows.size() && !portfolioStopped) submit(cut, "unloop");
    }

    private List<InputRow> waveRoute(InputRow template, List<InputRow> lead, long nanos) throws Exception {
        return waveRoute(template, lead, nanos, workerCount());
    }

    private List<InputRow> waveRoute(InputRow template, List<InputRow> lead, long nanos, int threads) throws Exception {
        if (nanos <= 0L) return null;
        WaveRoute w = waveOn(template);
        waveStarted = System.nanoTime();
        wave = w;
        try {
            if (portfolioStopped || laneStop) return null;
            return w.guided(lead, threads, nanos);
        } finally {
            wave = null;
            lastGuideNote = w.guideNote;
            portfolioNanos += System.nanoTime() - waveStarted;
        }
    }

    static final class Calmed {
        final List<List<InputRow>> choices;
        final double watch;
        final double sum;
        final double largest;
        final double worth;
        final String note;

        Calmed(List<List<InputRow>> choices, double[] turns, String note) {
            this.choices = choices;
            this.watch = turns[0];
            this.sum = turns[1];
            this.largest = turns[2];
            this.worth = turns[3];
            this.note = note;
        }

        boolean calmerThan(Calmed other) {
            if (other == null) return true;
            return worth < other.worth - SAME_WORTH;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%.2f %.0f/%.0f worth %.2f", watch, largest, sum, worth);
        }
    }

    private static final class Rival {
        final List<InputRow> rows;
        final String source;

        Rival(List<InputRow> rows, String source) {
            this.rows = rows;
            this.source = source;
        }
    }

    void offerRival(List<InputRow> rows, String source) {
        if (RIVALS <= 0 || rows == null || rows.isEmpty()) return;
        synchronized (laneLock) {
            for (Rival r : rivals) if (r.rows == rows || r.rows.size() < rows.size()) return;
            if (rivals.size() >= RIVAL_POOL && rivals.get(0).rows.size() == rows.size()) return;
            for (java.util.Iterator<Rival> it = rivals.iterator(); it.hasNext(); ) if (it.next().rows.size() > rows.size()) it.remove();
            rivals.add(new Rival(rows, source));
        }
    }

    private List<List<InputRow>> otherRoutes() {
        List<List<InputRow>> out = new ArrayList<List<InputRow>>();
        synchronized (laneLock) {
            for (Rival r : rivals) out.add(r.rows);
        }
        return out;
    }

    int rivalCount() {
        synchronized (laneLock) {
            return rivals.size();
        }
    }

    private void calmTheSmoothest(InputRow template) {
        List<InputRow> live = feed.best();
        if (portfolioStopped || live == null) return;
        long began = System.nanoTime();
        List<Rival> field = rivalsOf(template, live);
        if (field.isEmpty()) return;
        String was = SimTrace.enter("calm");
        StringBuilder note = new StringBuilder();
        Rival rival = null;
        try {
            WaveRoute w = waveOn(template);
            Calmed shown = new Calmed(Collections.singletonList(feed.calmest()), w.turns(feed.calmest()), "");
            note.append("live ").append(shown);
            if (shown.worth < RIVAL_FROM) return;
            Calmed best = shown;
            long end = began + RIVAL_NANOS;
            for (Rival r : field) {
                long left = end - System.nanoTime();
                if (left <= 0L || portfolioStopped) break;
                Calmed quick = calmed(template, r.rows, left, true);
                note.append(", ").append(r.source).append(' ').append(quick);
                if (quick == null || !quick.calmerThan(best) || verify(quick.choices.get(0)) != null) continue;
                best = quick;
                rival = r;
            }
            if (rival == null || portfolioStopped) return;
            feed.offerFewer(best.choices, rival.rows, rival.source);
            if (!RIVAL_FULL || RouteSmoothing.ON) return;
            Calmed full = calmed(template, rival.rows, 0L, false);
            note.append(" | full ").append(full);
            if (full != null) feed.offerFewer(full.choices, rival.rows, rival.source);
        } catch (Throwable t) {
            note.append(" threw ").append(t);
        } finally {
            SimTrace.enter(was);
            stage("rivals [" + note + "]", began, live.size(), rival == null ? 0 : live.size());
        }
    }

    private List<Rival> rivalsOf(InputRow template, List<InputRow> live) {
        List<Rival> pool;
        synchronized (laneLock) {
            pool = new ArrayList<Rival>(rivals);
        }
        List<Rival> field = new ArrayList<Rival>();
        WaveRoute w = waveOn(template);
        List<double[]> paths = new ArrayList<double[]>();
        paths.add(w.path(live));
        for (Rival r : pool) {
            if (field.size() == RIVALS) break;
            if (r.rows.size() != live.size()) continue;
            double[] path = w.path(r.rows);
            boolean fresh = true;
            for (double[] p : paths) if (WaveRoute.gap(p, path) < RIVAL_APART) fresh = false;
            if (!fresh) continue;
            paths.add(path);
            field.add(r);
        }
        return field;
    }

    private Calmed calmed(InputRow template, List<InputRow> rows, long nanos, boolean quick) {
        WaveRoute w = waveOn(template).threads(calmThreads());
        if (quick) w.quickNanos = nanos;
        calming = w;
        try {
            if (!portfolioStopped) w.calm(rows, quick);
        } finally {
            calming = null;
        }
        List<List<InputRow>> choices = w.calmChoices;
        return portfolioStopped || choices.isEmpty() ? null : new Calmed(choices, w.turns(choices.get(0)), w.calmNote);
    }

    private List<InputRow> fewerTurns(List<InputRow> rows) {
        FastRoute f = fast;
        ConstraintGoal g = goal;
        if (FEWER_NANOS <= 0L || f == null || g == null) return null;
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        return RouteFewTurns.fewer(timeline != null ? timeline[0] : f.world, timeline, f.start, g, rows, FEWER_NANOS, () -> false);
    }

    private void resetOffers(int ceiling) {
        forgetExact();
        forgetRemote();
        pathChoice = null;
        longerJob = null;
        feed.stop(false);
        crew.running().halt();
        crew = new RouteCrew();
        shared = null;
        markedTicks = 0;
        onlyCalm = false;
        engineSettled = 0;
        engineAlone = false;
        engineFirst = false;
        engineJoined = false;
        joinedAt = Long.MIN_VALUE;
        forgetEngine();
        if (LIMIT > 0 || mostThreads > 0) limit(crew.running(), FIRST_LIMIT);
        haltAt = Long.MAX_VALUE;
        overSince = 0L;
        stoppedAt = 0L;
        ending = true;
        final long began = System.nanoTime();
        feed = new RouteFeed(n -> waveOn(feedTemplate).threads(n), rows -> rateOf(rows), this::stage, calmThreads(), ceiling, began)
                .on(crew)
                .fewer(this::fewerTurns);
        liveTicks = 0;
        firstInsertNanos = 0L;
        synchronized (laneLock) {
            refusedRows.clear();
        }
    }

    private double rateOf(List<InputRow> rows) {
        if (fast == null) throw new java.util.concurrent.CancellationException("the run is over");
        return waveOn(feedTemplate).rank(rows);
    }

    private int bound(int fallback) {
        int o = feed.ticks();
        return o > 0 ? o : fallback;
    }

    private List<InputRow> improve(InputRow template, List<InputRow> rows, long waveNanos) {
        List<InputRow> best = rows;
        if (!portfolioStopped && waveNanos > 0L) {
            try {
                long tw = System.nanoTime();
                List<InputRow> waved = waveRoute(template, rows, waveNanos);
                stage("wave [" + lastGuideNote + "]", tw, rows.size(), size(waved));
                if (waved != null && waved.size() < best.size()) best = waved;
            } catch (Throwable ignored) {
                wave = null;
            }
        }
        if (!portfolioStopped || userStopped) feed.found(best, "wave");
        return best;
    }

    private List<InputRow> verified(RouteFeed.Candidate c) {
        RowsBack.Fit fit = backFit;
        List<InputRow> rows = fit != null && verify(fit.rows) == null ? fit.rows : null;
        if (rows == null) backFit = null;
        boolean loses = losesReturn(c);
        keptShown = loses && c.plain.size() < liveTicks;
        if (loses && !keptShown) {
            feed.verified(c, null);
            return null;
        }
        if (rows == null) rows = firstPassing(c, this::verify);
        if (keptShown && rows != null) {
            feed.verified(c, rows);
            feed.keeps(liveRows, liveSource);
            stage("kept, the rows after End need it", System.nanoTime(), liveTicks, liveTicks);
            return null;
        }
        keptShown = false;
        if (rows == null) calmNote += " | route verify failed";
        feed.verified(c, rows);
        return rows;
    }

    List<InputRow> firstPassing(RouteFeed.Candidate c, java.util.function.Function<List<InputRow>, String> check) {
        int n = c.choices.size();
        StringBuilder failed = new StringBuilder();
        for (int i = 0; i < n; i++) {
            String why = check.apply(c.choices.get(i));
            if (why == null) {
                choiceNote = String.format(Locale.ROOT, "calm choice %d of %d%s", i + 1, n, failed);
                return c.choices.get(i);
            }
            failed.append(String.format(Locale.ROOT, ", choice %d failed: %s", i + 1, why));
        }
        if (c.same) {
            choiceNote += " | recalm not used" + failed;
            return null;
        }
        String why = check.apply(c.plain);
        if (why != null) return null;
        choiceNote = (n == 0 ? "raw route, no calm choice" : "raw route") + failed;
        return c.plain;
    }

    private void publishRoute() {
        RouteFeed.Candidate c = taken();
        if (c == null || (portfolioStopped && !userStopped)) return;
        if (liveTicks > 0 && (c.same ? c.plain.size() > liveTicks : c.plain.size() >= liveTicks)) return;
        if (liveTicks == 0 && c.plain.size() > spanCap) return;
        if (tasSignature() != rowsSignature) return;
        List<InputRow> rows = verified(c);
        if (rows == null) {
            if (!keptShown) refused(c);
            if (liveTicks == 0 && refusedSince == 0L) refusedSince = System.nanoTime();
            return;
        }
        refusedSince = 0L;
        dropPress();
        int e = searchEnd;
        place(rows, c.source);
        steerBack(rows, e);
        liveRows = rows;
        feed.shown(liveTicks);
        remember(rows);
        onUserChange.accept(e);
        rowsSignature = tasSignature();
    }

    private void place(List<InputRow> rows, String source) {
        List<InputRow> copies = new ArrayList<InputRow>(rows.size());
        for (InputRow r : rows) copies.add(r.copy());
        List<InputRow> all = inputData.getRows();
        int e = searchEnd;
        double pitchSum = spanFirst >= 0 ? pitchMoved(e, spanCurrent, copies) : 0.0;
        if (liveTicks == 0) {
            putFirst(e, copies);
            insertedAt = e;
            firstInsertNanos = System.nanoTime();
            firstSource = source;
            stage("insert", firstInsertNanos, 0, copies.size());
        } else {
            long tr = System.nanoTime();
            int old = liveTicks;
            for (int i = 0; i < copies.size(); i++) all.set(e + i, copies.get(i));
            List<Integer> drop = new ArrayList<Integer>(old - copies.size());
            for (int i = e + old - 1; i >= e + copies.size(); i--) drop.add(i);
            inputData.removeRows(drop);
            solverState.onRowsRemoved(drop);
            stage("replace", tr, old, copies.size());
        }
        keepAfterSpan(e, copies, pitchSum);
        liveTicks = copies.size();
        liveSource = source;
        foundTicks = copies.size();
        failure = null;
    }

    private void remember(List<InputRow> rows) {
        RouteMemory.Request request = aheadRequest;
        if (request == null) return;
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        waveOn(feedTemplate).played(rows, keys, yaws);
        ahead.memory().remember(request, keys, yaws);
    }

    void setBusy(java.util.function.BooleanSupplier busy) {
        this.busy = busy;
    }

    private void lookAhead() {
        if (!RouteAhead.ON || !fastModel) return;
        boolean ready = canSearch() && !busy.getAsBoolean();
        long now = System.nanoTime();
        long signature = ready ? aheadSignature() : 0L;
        if (signature != aheadSignature) {
            aheadSignature = signature;
            aheadSince = now;
            aheadAsked = false;
            if (!isRunning()) ahead.pause();
            return;
        }
        if (ready && aheadAsked) lookAheadEarlier(signature);
        if (!ready || aheadAsked || now - aheadSince < AHEAD_WAIT_NANOS) return;
        final int e = startIndex();
        final Checkpoint cp = checkpointAt.apply(e);
        if (cp == null) {
            aheadSince = now;
            return;
        }
        aheadAsked = true;
        aheadRows = null;
        ConstraintGoal plain = new ConstraintGoal(solverState.tickConstraintsOrNull(endIndex()).getConstraints());
        aheadGoal = new ConstraintGoal(plain.constraints(), surfaceHint(plain.region(), startPosition(cp).y));
        final FastRoute.Start from = mc.runOnServerThread(() -> FastRoute.Start.read(simulator, cp));
        if (!FastRoute.inReach(from.position, aheadGoal.region())) return;
        prepareAhead(e, from, inputData.get(Math.max(0, e - 1)).copy(), signature, 0L);
    }

    private void lookAheadEarlier(long signature) {
        if (!aheadReady || !ahead.fruitless()) return;
        if (aheadRows == null) {
            int was = endAt;
            endAt = startIndex();
            readRetryRows();
            endAt = was;
            aheadRows = retryOrder();
        }
        if (aheadRows.isEmpty()) return;
        RetryRow at = retryStart(aheadRows.remove(0));
        if (at != null && !at.air) prepareAhead(at.row, at.start, at.template, signature, AHEAD_ROW_WORK);
    }

    private void prepareAhead(final int e, final FastRoute.Start from, final InputRow template, final long signature, final long work) {
        final ConstraintGoal g = aheadGoal;
        final RouteSearch.Patches p = frozenPatches();
        aheadReady = false;
        Thread t = crew.thread("pkc-route-ahead-setup", () -> {
            try {
                FastRoute f = mc.runOnServerThread(() -> FastRoute.build(mc, from, g.region(), p, e, MAX_TICKS));
                if (f == null || aheadSignature != signature) return;
                FastWorld[] timeline = f.timeline(p, e, MAX_TICKS);
                RouteMemory.Request request = new RouteMemory.Request(timeline != null ? timeline[0] : f.world, timeline,
                        planStart(f, template), g);
                aheadReady = ahead.prepare(request, () -> aheadSignature == signature, work);
            } catch (RuntimeException failed) {
                aheadNote = "ahead failed: " + failed;
            }
        });
        t.start();
    }

    private long aheadSignature() {
        int e = endIndex();
        return 1L + (31L * tasSignature(e) + e & Long.MAX_VALUE - 1L);
    }

    private static FastPlayer planStart(FastRoute f, InputRow template) {
        FastPlayer start = ((FastSimulator.State) f.start).player.copy();
        affect(start, template);
        return start;
    }

    private void refusedUnseen(RouteFeed.Candidate c) {
        if (feed.refuse(c, null, "")) return;
        List<InputRow> first = firstRaw;
        if (first == null || first == c.plain || feed.best() != c.plain) return;
        synchronized (laneLock) {
            refusedRows.add(c.plain);
            if (laneBest == c.plain) {
                laneBest = first;
                laneBestTicks = first.size();
                laneVersion++;
            }
            if (plainBest == c.plain) {
                plainBest = first;
                plainVersion++;
            }
        }
        feed.forget(c);
        feed.found(first, firstSource);
    }

    private void refused(RouteFeed.Candidate c) {
        if (liveTicks == 0) {
            refusedUnseen(c);
            return;
        }
        if (!feed.refuse(c, liveRows, liveSource)) return;
        synchronized (laneLock) {
            refusedRows.add(c.plain);
            if (laneBest == c.plain) {
                laneBest = liveRows;
                laneBestTicks = liveRows.size();
                laneVersion++;
            }
            if (plainBest == c.plain) {
                plainBest = liveRows;
                plainVersion++;
            }
        }
    }

    private void publishTrim() {
        RouteFeed.Candidate c = taken();
        if (c == null || (portfolioStopped && !userStopped)) return;
        int current = liveTicks > 0 ? liveTicks : trimFrom;
        if (calmsOwn && liveTicks == 0 ? !calmerOwn(c) : c.same ? c.plain.size() > current : c.plain.size() >= current) return;
        if (tasSignature() != rowsSignature) return;
        List<InputRow> rows = verified(c);
        if (rows == null) return;
        long tr = System.nanoTime();
        replaceTrim(rows);
        liveRows = rows;
        liveSource = c.source;
        feed.shown(rows.size());
        if (firstInsertNanos == 0L) firstInsertNanos = tr;
        stage(current == trimFrom ? "insert" : "replace", tr, current, rows.size());
        rowsSignature = tasSignature();
    }

    public boolean calmingAfterStop() {
        if (remote != null) return phase == Phase.RUNNING && userStopped && remote.state().calming;
        return phase == Phase.RUNNING && userStopped && (feed.calming() || calming != null || joining != null);
    }

    public int improvingTicks() {
        return phase == Phase.RUNNING ? liveTicks : 0;
    }

    String liveSource() {
        return liveSource;
    }

    double firstInsertSeconds() {
        long f = firstInsertNanos;
        return f == 0L ? Double.NaN : (f - searchStartedNanos) / 1.0e9;
    }

    private long waveBudget(boolean portfolio, long started) {
        return portfolio ? Math.min(WAVE_NANOS, started + PORTFOLIO_TOTAL_NANOS + WAVE_NANOS - System.nanoTime()) : WAVE_NANOS;
    }

    private void routeWorker(RouteSearch s, boolean portfolio, RouteSearchConfig config, int index, InputRow template,
                             ConstraintGoal g, RouteSearch.Patches patches) {
        RouteSearch current = s;
        Thread watch = null;
        SimTrace.enter(null);
        try {
            stopFront();
            tailRun = null;
            frontRows = null;
            exactRows = null;
            landerNote = "";
            synchronized (sliceTrail) {
                sliceTrail.setLength(0);
                sliceSeen.clear();
            }
            lander = crew.make("lander", () -> new RouteLander(waveOn(template), landerThreads()));
            SimTrace.enter("worker setup");
            long started = System.nanoTime();
            long capEnd = started + PORTFOLIO_TOTAL_NANOS;
            int winner = 0;
            int next = 1;
            List<InputRow> seed = seedRows;
            seedRows = null;
            boolean engineLeads = seed == null && portfolio && RouteEngine.ON && pressedAt < 0 && retryRow < 0;
            if (!engineLeads) engineFirst = false;
            if (seed != null) {
                if (firstFoundNanos == 0L) firstFoundNanos = System.nanoTime();
                stage("probe [" + probeNote + "]", started, 0, seed.size());
                s.cancel();
                s.run(1_000_000L);
                if (retryRow >= 0) {
                    stopStaged();
                    stagedRows = null;
                    hopLater = null;
                }
                if (portfolio && retryRow >= 0) startRetryPlan(template, g);
            } else if (engineLeads && engineSettles(index, template, g, patches)) {
                s.cancel();
                s.run(1_000_000L);
                return;
            } else if (portfolio) {
                if (retryRow < 0 && staged == null) startStaged(index, template, g, patches);
                if (retryRow < 0) startExact(template, null);
                if (retryRow < 0) {
                    startFront(index, template, g, patches);
                    engineLandedFirst();
                    if (frontShare > 0) s.setWorkers(fast.workers(mainWorkers()));
                }
                if (probeEarly && !probing && fastModel && probe == null && retryRow < 0 && !retryRange().isEmpty()) {
                    probing = true;
                    startProbe();
                    s.setWorkers(fast.workers(mainWorkers()));
                }
                long t0 = System.nanoTime();
                long slice = findDeadline == Long.MAX_VALUE ? PORTFOLIO_SLICE_NANOS : Math.max(1L, untilDeadline() / PORTFOLIO.length);
                long gc0 = gcMillis();
                Runtime rt = Runtime.getRuntime();
                long heapMb = (rt.totalMemory() - rt.freeMemory()) >> 20;
                RouteSearch narrow = narrowRacer(config, index, template, g, patches);
                if (depthBand > 0) {
                    BandOutcome b = runBanded(s, narrow, config, index, template, g, patches, slice, seed == null);
                    if (b.found != null) {
                        current = b.found;
                        search = b.found;
                        winner = b.member;
                    }
                    next = b.found != null ? b.member + 1 : membersAfterLander ? 1 : PORTFOLIO.length;
                    List<Simulator> sample = fast.workers(1);
                    p0Note = String.format(Locale.ROOT, "p0 %s | sims %.1fM expanded %dk | gc %d ms | workers %d %s sim %s | heap %d of %d MB | bands %s",
                            s.profile(), s.simTicks() / 1e6, s.expanded() / 1000, gcMillis() - gc0, mainWorkers(),
                            sample.isEmpty() ? "-" : sample.get(0).getClass().getSimpleName(), fast.sim.getClass().getSimpleName(),
                            heapMb, rt.maxMemory() >> 20, b.trail);
                    markFound(current);
                } else {
                    SimTrace.enter("p0");
                    if (narrow == null) {
                        runSliced(s, Math.min(slice, untilDeadline()));
                    } else {
                        RouteSearch won = race(s, narrow, Math.min(slice, untilDeadline()));
                        if (won == narrow) {
                            if (s.status() == RouteSearch.Status.RUNNING) {
                                s.cancel();
                                s.run(1_000_000L);
                            }
                            current = narrow;
                            search = narrow;
                        }
                    }
                    List<Simulator> sample = fast.workers(1);
                    p0Note = String.format(Locale.ROOT, "p0 %s | sims %.1fM expanded %dk | gc %d ms | workers %d %s sim %s | heap %d of %d MB",
                            s.profile(), s.simTicks() / 1e6, s.expanded() / 1000, gcMillis() - gc0, mainWorkers(),
                            sample.isEmpty() ? "-" : sample.get(0).getClass().getSimpleName(), fast.sim.getClass().getSimpleName(),
                            heapMb, rt.maxMemory() >> 20);
                    markFound(current);
                    stage(current == s ? "p0" : "p0 narrow " + NARROW_BEAM, t0, 0,
                            current.status() == RouteSearch.Status.FOUND ? current.rows().size() : 0);
                    while (current.status() != RouteSearch.Status.FOUND && next < PORTFOLIO.length && !portfolioStopped && !beamsTooBig
                            && untilDeadline() > 0 && landed() == null && !switchReady()) {
                        int k = next++;
                        if (!probing && fastModel && probe == null && retryRow < 0 && seed == null && !retryRange().isEmpty()) {
                            probing = true;
                            startProbe();
                        }
                        RouteSearch m = member(config, k, MAX_TICKS, index, template, g, patches);
                        long tk = System.nanoTime();
                        SimTrace.enter("p" + k);
                        runSliced(m, Math.min(slice, untilDeadline()));
                        markFound(m);
                        stage("p" + k, tk, 0, m.status() == RouteSearch.Status.FOUND ? m.rows().size() : 0);
                        settleMember(m);
                        if (m.status() == RouteSearch.Status.FOUND) {
                            if (s.status() == RouteSearch.Status.RUNNING) {
                                s.cancel();
                                s.run(1_000_000L);
                            }
                            current = m;
                            search = m;
                            winner = k;
                            break;
                        }
                        portfolioExpanded += m.expanded();
                        portfolioNanos += m.elapsedNanos();
                    }
                }
                if (current.status() != RouteSearch.Status.FOUND && landed() == null && !switchReady()) {
                    current = s;
                    search = s;
                    if (beamsTooBig) s.cancel();
                    if (portfolioStopped) {
                        s.run(1_000_000L);
                    } else {
                        SimTrace.enter("p0 rest");
                        runSliced(s, untilDeadline());
                    }
                    markFound(s);
                    if (s.status() != RouteSearch.Status.FOUND) awaitChain();
                    expireAttempt(s);
                }
            } else {
                SimTrace.enter("p0 wide");
                runSliced(s, untilDeadline());
                markFound(s);
                expireAttempt(s);
            }
            SimTrace.enter("worker settle");
            if (seed == null && current.status() != RouteSearch.Status.FOUND && landed() == null && switchReady() && carryPlanOver()) {
                if (s.status() == RouteSearch.Status.RUNNING) {
                    s.cancel();
                    s.run(1_000_000L);
                }
                switchPending = true;
                return;
            }
            List<InputRow> landedFirst = seed != null ? seed : current.status() == RouteSearch.Status.FOUND ? null : landed();
            boolean frontWon = seed == null && landedFirst != null && landedFirst == frontRows;
            String firstFrom = landedFirst == null ? "" : landedSource(landedFirst);
            if (landedFirst != null || current.status() == RouteSearch.Status.FOUND) {
                stopProbe();
                if (!frontWon || (LIMIT > 0 || SMALL_LONG_LIMIT > 0 && landedFirst != null && landedFirst.size() >= CALM_TAKES_LONG) && !STAGED_STAYS && (firstFrom.startsWith("plan") || firstFrom.startsWith("chain"))) stopStaged();
                stopFront(hopCarry && portfolio && frontWon && "front hop".equals(firstFrom));
            }
            if (landedFirst != null && seed == null) {
                if (firstFoundNanos == 0L) firstFoundNanos = System.nanoTime();
                stage(landedFirst == stagedRows ? "staged [" + stagedNote + "]" : frontWon ? firstFrom + " [" + liveFrontNote() + "]"
                        : "lander [" + liveLanderNote() + "]", started, 0, landedFirst.size());
                if (s.status() == RouteSearch.Status.RUNNING) {
                    s.cancel();
                    s.run(1_000_000L);
                }
            }
            if (portfolioStopped || (current.status() != RouteSearch.Status.FOUND && landedFirst == null)) {
                calmNote = "calm skipped: stopped=" + portfolioStopped + " status=" + current.status();
                if (userStopped && current.status() == RouteSearch.Status.FOUND) feed.found(current.rows(), "p0");
                if (userStopped && current.status() != RouteSearch.Status.FOUND && landedFirst != null) feed.found(landedFirst, firstFrom);
                return;
            }
            List<InputRow> found = landedFirst != null ? landedFirst : current.rows();
            firstRaw = found;
            openLanes(found, seed != null ? seedSource : landedFirst != null ? firstFrom : current == s ? "p0"
                    : winner == 0 ? "p0 narrow" : "p" + winner);
            watch = watchLanes();
            startExact(template, null);
            if (SimTrace.ON && !quiet) traceFirst();
            SimTrace.enter(null);
            if (portfolio) {
                unloopBeside(template, found);
                improveSideBySide(template, winner, index, g, patches,
                        Math.max(started + PORTFOLIO_TOTAL_NANOS, System.nanoTime() + IMPROVE_AFTER_WAVE_NANOS));
            } else {
                unloop(template, found);
                List<InputRow> best = improve(template, laneBest, waveBudget(false, started));
                if (shortenNanos > 0 && !portfolioStopped) {
                    RouteShortener sh = shortener(template, winner, workerCount());
                    shortener = sh;
                    long ts = System.nanoTime();
                    List<InputRow> cut = sh.shorten(best, shortenNanos);
                    stage("shorten", ts, best.size(), size(cut));
                    if (cut != null && cut.size() < bound(best.size())) improve(template, cut, waveBudget(false, started));
                }
            }
            stopStaged();
            tailRun = null;
            collectLater();
            dropCarried();
            closeLander();
            onlyCalm = true;
            feed.finish();
            calmTheSmoothest(template);
        } catch (Throwable t) {
            if (feed.ticks() > 0) {
                calmNote += " | improvement stopped: " + t;
            } else {
                workerError = failure(t);
                current.cancel();
                s.cancel();
            }
        } finally {
            if (watch != null) watch.interrupt();
            closeLander();
            forgetEngine();
            stopFront();
            tailRun = null;
            if (!switchPending) dropCarried();
            if (feed.ticks() > 0) feed.finish();
            if (feed.ticks() > 0) stopStaged();
            SimTrace.enter(null);
        }
    }

    private static final class BandOutcome {
        RouteSearch found;
        int member;
        String trail = "";
    }

    private BandOutcome runBanded(final RouteSearch s, final RouteSearch narrow, final RouteSearchConfig config, final int index,
                                  final InputRow template, final ConstraintGoal g, final RouteSearch.Patches patches, long slice,
                                  final boolean mayProbe) {
        final List<java.util.function.Supplier<RouteSearch>> makers = new ArrayList<java.util.function.Supplier<RouteSearch>>();
        final List<Integer> members = new ArrayList<Integer>();
        final List<String> names = new ArrayList<String>();
        final java.util.Map<RouteSearch, String> labels = new java.util.IdentityHashMap<RouteSearch, String>();
        labels.put(s, "p0");
        if (narrow != null) labels.put(narrow, "p0 narrow");
        makers.add(() -> s);
        members.add(0);
        names.add("p0");
        if (narrow != null) {
            narrow.setWorkers(fast.workers(mainWorkers()));
            makers.add(() -> narrow);
            members.add(0);
            names.add("p0 narrow " + NARROW_BEAM);
        }
        for (int k = 1; k < PORTFOLIO.length; k++) {
            final int kk = k;
            makers.add(() -> {
                if (portfolioStopped) return null;
                if (mayProbe && !probing && fastModel && probe == null && retryRow < 0 && !retryRange().isEmpty()) {
                    probing = true;
                    startProbe();
                }
                RouteSearch m = member(config, kk, MAX_TICKS, index, template, g, patches);
                portfolioMember = null;
                labels.put(m, "p" + kk);
                return m;
            });
            members.add(k);
            names.add("p" + k);
        }
        DepthBands.Result r = DepthBands.run(makers, depthBand, MAX_TICKS, slice, this::untilDeadline, new DepthBands.Runner() {
            @Override
            public long run(RouteSearch m, long nanos, int bandEnd) {
                if (m != s) portfolioMember = m;
                String was = SimTrace.enter(labels.get(m));
                try {
                    return runSliced(m, nanos, null, bandEnd);
                } finally {
                    SimTrace.enter(was);
                    portfolioMember = null;
                }
            }

            @Override
            public boolean stop() {
                return portfolioStopped || beamsTooBig || landed() != null || switchReady();
            }

            @Override
            public void band(int bandEnd, long startedNanos, String depths) {
                stage("band " + bandEnd + " [" + depths + "]", startedNanos, 0, 0);
            }
        });
        BandOutcome out = new BandOutcome();
        out.trail = r.trail.toString();
        if (r.found != null) {
            out.found = r.found;
            out.member = members.get(r.lane);
            stage(names.get(r.lane), searchStartedNanos, 0, r.found.rows().size());
        }
        for (RouteSearch m : r.lanes) {
            if (m == null || m == s || m == r.found) continue;
            settleMember(m);
            portfolioExpanded += m.expanded();
            portfolioNanos += m.elapsedNanos();
        }
        if (r.found != null && r.found != s && s.status() == RouteSearch.Status.RUNNING) {
            s.cancel();
            s.run(1_000_000L);
        }
        return out;
    }

    private RouteSearch member(RouteSearchConfig config, int k, int maxTicks, int index, InputRow template, ConstraintGoal g,
                               RouteSearch.Patches patches) {
        return member(config, k, maxTicks, index, template, g, patches, mainWorkers());
    }

    private RouteSearch member(RouteSearchConfig config, int k, int maxTicks, int index, InputRow template, ConstraintGoal g,
                               RouteSearch.Patches patches, int workers) {
        RouteSearchConfig c = memberConfig(config, k);
        c.maxTicks = maxTicks;
        RouteSearch m = new RouteSearch(fast.sim, fast.start, index, template, g, c, patches);
        m.setWorkers(fast.workers(workers));
        portfolioMember = m;
        if (portfolioStopped) m.cancel();
        return m;
    }

    private void settleMember(RouteSearch m) {
        if (m.status() == RouteSearch.Status.RUNNING) {
            m.cancel();
            m.run(1_000_000L);
        }
        portfolioMember = null;
    }

    private void trimWorker(List<InputRow> human, FastRoute f, int index, RouteSearch.Patches patches, ConstraintGoal g,
                            InputRow template, final Vec3dCore from) {
        List<InputRow> best = human;
        startExact(template, human);
        try {
            field = mc.runOnServerThread(() -> DistanceField.build(worldGrid(), from, g.region(), FIELD_MARGIN, FIELD_BELOW,
                    new DistanceField.Costs()));
            if (rowsPlan && !portfolioStopped && planTrim(template, human, f)) return;
            if (feed.best() != null) best = feed.best();
            if (provenEnough(best) || trimSettled(best.size())) return;
            long deadline = System.nanoTime() + TRIM_NANOS;
            long left = deadline - System.nanoTime();
            if (!portfolioStopped && left > 0) {
                List<InputRow> r = improve(template, best, Math.min(WAVE_NANOS, left));
                if (r.size() < best.size()) best = r;
            }
            left = deadline - System.nanoTime();
            if (!portfolioStopped && left > 0) {
                RouteShortener sh = shortener(template, 0).stall(TRIM_STALL_NANOS);
                shortener = sh;
                long ts = System.nanoTime();
                List<InputRow> r = sh.shorten(best, Math.min(TRIM_STAGE_NANOS, left));
                shortener = null;
                stage("shorten", ts, best.size(), size(r));
                if (r != null && r.size() < bound(best.size())) {
                    long wl = Math.min(TRIM_STAGE_NANOS, deadline - System.nanoTime());
                    best = improve(template, r, wl);
                }
            }
            left = deadline - System.nanoTime();
            if (!portfolioStopped && left > 0) {
                RouteCompressor rc = new RouteCompressor(f.workers(workerCount()), f.start, index, patches, g)
                        .template(template).stall(TRIM_STALL_NANOS);
                compressor = rc;
                long tc = System.nanoTime();
                List<InputRow> r = rc.compress(best, left);
                stage("compress", tc, best.size(), size(r));
                if (r.size() < bound(best.size())) {
                    long wl = Math.min(TRIM_STAGE_NANOS, deadline - System.nanoTime());
                    improve(template, r, wl);
                }
            }
        } catch (Throwable t) {
            if (feed.ticks() > 0) {
                calmNote += " | improvement stopped: " + t;
            } else {
                workerError = failure(t);
            }
        } finally {
            if ((IMPROVE_CALMS || calmsRest) && feed.ticks() == 0 && workerError == null && !portfolioStopped) {
                calmsOwn = true;
                feed.calms(human, "yours");
            }
            if (feed.ticks() > 0) feed.finish();
        }
    }

    private boolean calmerOwn(RouteFeed.Candidate c) {
        return calmsOwn && liveTicks == 0 && c.same && c.plain.size() == trimFrom && (rowsBack == null && afterJob == null || backFit != null);
    }

    private static Throwable failure(Throwable t) {
        for (Throwable at = t; at != null; at = at.getCause()) {
            if (at instanceof java.util.concurrent.CancellationException || at instanceof InterruptedException) return null;
        }
        return t;
    }

    private boolean trimSettled(int ticks) {
        return TRIM_LEAN && (trimChained || trimCovered && ticks < CALM_TAKES_LONG);
    }

    private boolean trimGainsAreOver() {
        return TRIM_EARLY && feed.ticks() > 0 && feed.ticks() < CALM_TAKES_LONG && feed.planLanded() && feed.gainSeconds() <= EARLY_MOST_SECONDS
                && feed.quietNanos() > earlyQuiet(feed.gainSeconds());
    }

    private boolean trimTimeIsUp(long until, long longUntil) {
        if (!TRIM_LEAN || !RowsPlan.tooLong(feed.ticks())) return System.nanoTime() > until;
        return System.nanoTime() > longUntil || feed.quietNanos() > Math.max(TRIM_LONG_QUIET_NANOS, (long) (feed.gainSeconds() * 1.0e9));
    }

    private boolean provenEnough(List<InputRow> rows) {
        return EXACT_STOPS && shortestPossible(rows.size());
    }

    private boolean planTrim(final InputRow template, final List<InputRow> old, FastRoute f) throws InterruptedException {
        final long until = System.nanoTime() + Math.max(TRIM_PLAN_NANOS, old.size() * TRIM_ROW_NANOS);
        final long longUntil = Math.max(until, System.nanoTime() + old.size() * TRIM_LONG_ROW_NANOS);
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        final WaveRoute swaps = waveOn(template);
        final int swapThreads = Math.max(1, workerCount() / SWAP_SHARE);
        RowsPlan.Config c = new RowsPlan.Config();
        c.threads = Math.max(1, workerCount() - swapThreads);
        c.shortest = () -> feed.ticks();
        c.cancelled = () -> portfolioStopped || trimTimeIsUp(until, longUntil) || provenEnough(feed.best() == null ? old : feed.best()) || trimGainsAreOver();
        c.onRoute = rows -> feed.found(rows, "plan");
        c.thread = crew::thread;
        RowsPlan plan = new RowsPlan(timeline != null ? timeline[0] : f.world, timeline, planStart(f, template), goal, waveOn(template), c);
        swapping = swaps;
        Thread beside = crew.thread("pkc-route-shorten-swap", () -> {
            SimTrace.enter("shorten swap");
            swaps.swapLane(() -> {
                List<InputRow> best = feed.best();
                return best == null ? old : best;
            }, rows -> feed.found(rows, "swap"), swapThreads);
        });
        long began = System.nanoTime();
        SimTrace.enter("shorten plan");
        beside.start();
        try {
            try {
                plan.run(old);
            } catch (RuntimeException e) {
                calmNote += " | plan search stopped: " + e;
            }
            long planOver = System.nanoTime();
            while (!plan.shortest() && !provenEnough(feed.best() == null ? old : feed.best()) && !portfolioStopped && beside.isAlive() && System.nanoTime() < until && !trimGainsAreOver()
                    && System.nanoTime() - planOver < TRIM_SWAP_NANOS) {
                beside.join(20L);
            }
        } finally {
            swaps.cancel();
            beside.join();
            swapping = null;
            SimTrace.enter(null);
        }
        trimCovered = plan.covered();
        trimChained = plan.chained() && feed.ticks() > 0;
        stage("shorten plan [" + plan.note() + "] swap [" + swaps.swapNote() + "]", began, old.size(), bound(old.size()));
        return plan.shortest();
    }

    private WaveRoute waveOn(InputRow template) {
        String was = SimTrace.enter("worlds");
        try {
            FastRoute f = fast;
            if (f == null) throw new java.util.concurrent.CancellationException("the run is over");
            FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            return new WaveRoute(base, f.start, goal, field, template).timeline(timeline).planned(planned).came(feedCame);
        } finally {
            SimTrace.enter(was);
        }
    }

    private List<InputRow> pick(List<InputRow> rows) {
        List<InputRow> better = shortened;
        List<InputRow> waved = waveRows;
        List<InputRow> plain = wavePlain;
        if (waved != null && waved.size() < rows.size() && (better == null || waved.size() < better.size())) {
            return waved;
        }
        if (plain != null && plain.size() < rows.size() && (better == null || plain.size() < better.size())) {
            return plain;
        }
        if (better != null && better.size() < rows.size()) {
            return better;
        }
        return rows;
    }

    private float turnBefore(int row) {
        InputRow before = row <= 0 || row > inputData.size() ? null : inputData.get(row - 1);
        return before == null || before.isYawLocked() || before.getYaw() == null ? 0.0F : before.getYaw();
    }

    private InputRow templateAt(int index) {
        return spanFirst >= 0 && spanRows > 0 ? inputData.get(index).copy() : inputData.get(Math.max(0, index - 1));
    }

    private List<InputRow> settled(List<InputRow> rows) {
        List<List<InputRow>> choices = new ArrayList<List<InputRow>>();
        try {
            List<InputRow> tidy = waveOn(feedTemplate).tidy(rows);
            if (tidy != null && tidy.size() == rows.size()) choices.add(tidy);
        } catch (Throwable t) {
            calmNote += " | tidy threw " + t;
        }
        List<InputRow> picked = firstPassing(new RouteFeed.Candidate(choices, rows, false), this::verify);
        return picked == null ? rows : picked;
    }

    public static int portfolioSize() {
        return PORTFOLIO.length;
    }

    public static RouteSearchConfig memberConfig(RouteSearchConfig base, int member) {
        RouteSearchConfig c = new RouteSearchConfig();
        c.maxTicks = base.maxTicks;
        c.beamWidth = base.beamWidth;
        c.reference = base.reference;
        c.field = base.field;
        c.randomContinuations = base.randomContinuations;
        c.holdTicks = base.holdTicks.clone();
        c.groupMargin = base.groupMargin;
        c.nearMisses = base.nearMisses;
        c.nearMissRadius = base.nearMissRadius;
        c.rests = base.rests;
        c.momentumWeight = PORTFOLIO[member][0];
        c.phaseShare = PORTFOLIO[member][1];
        return c;
    }

    private RouteShortener shortener(InputRow template, final int member) {
        return shortener(template, member, workerCount());
    }

    private RouteShortener shortener(InputRow template, final int member, final int workers) {
        final FastRoute f = fast;
        final ConstraintGoal g = goal;
        final RouteSearch.Patches patches = searchPatches;
        return new RouteShortener(f.sim, f.start, searchEnd, patches, () -> {
            RouteSearchConfig c = new RouteSearchConfig();
            c.beamWidth = fastBeam;
            c.field = field;
            c.randomContinuations = FAST_RANDOM;
            c.holdTicks = FAST_HOLDS.clone();
            c.groupMargin = FAST_GROUP_MARGIN;
            if (tuning != null) tuning.accept(c);
            c.momentumWeight = PORTFOLIO[member][0];
            c.phaseShare = PORTFOLIO[member][1];
            c.spreadCell = SHORTEN_SPREAD;
            return c;
        }, (cp, row, c) -> {
            RouteSearch rs = new RouteSearch(f.sim, cp, row, template, g, c, patches);
            rs.setWorkers(f.workers(workers));
            return rs;
        }).variant(c -> {
        });
    }

    private void progress(RouteSearch s) {
        RouteShortener sh = shortener;
        long extraExpanded = (sh == null ? 0L : sh.expanded()) + portfolioExpanded;
        long extraNanos = (sh == null ? 0L : sh.elapsedNanos()) + portfolioNanos;
        expanded = baseExpanded + s.expanded() + extraExpanded;
        elapsedNanos = baseElapsed + s.elapsedNanos() + extraNanos;
        RouteSearch live = sh == null ? null : sh.current();
        depth = live != null ? live.depth() : s.depth();
        WaveRoute w = wave;
        if (w != null) {
            elapsedNanos += System.nanoTime() - waveStarted;
            depth = w.depth();
        }
        elapsedNanos = Math.max(elapsedNanos, System.nanoTime() - searchStartedNanos);
        deepest = Math.max(deepest, depth);
    }

    static String searchedNote(int shortest, int longest, int deepest) {
        String planned = longest <= 0 ? "" : shortest == longest
                ? String.format(Locale.ROOT, " Planned routes of %d ticks were tried.", longest)
                : String.format(Locale.ROOT, " Planned routes of %d to %d ticks were tried.", shortest, longest);
        String free = deepest <= 0 ? "" : String.format(Locale.ROOT, " The free search got %d ticks far.", deepest);
        return "No route found." + planned + free;
    }

    private void settle() {
        RouteSearch s = search;
        progress(s);
        RouteSearch.Status st = s.status();
        if (st == RouteSearch.Status.RUNNING) {
            if (fast == null || worker.isAlive()) return;
            s.cancel();
            s.run(1_000_000L);
            st = RouteSearch.Status.CANCELLED;
        }
        if (switchPending) {
            switchPending = false;
            RetryProbe p = probe;
            stopProbe();
            if (p != null && p.foundRows != null && !userStopped && tasSignature() == rowsSignature
                    && startIndex() == endAt) {
                probeNote = p.note;
                seedSource = p.source;
                retryRow = p.foundRow;
                seedRows = p.foundRows;
                endInAir = startsInAir;
                startsInAir = false;
                carryPlan(p.foundRow);
                startAt(p.foundRow, p.foundCp, Long.MAX_VALUE, p.foundFast);
                return;
            }
        }
        boolean refusedAll = fast != null && refusedSince != 0L && st != RouteSearch.Status.FOUND
                && (st == RouteSearch.Status.CANCELLED || beamStage + 1 >= BEAMS.length);
        if (refusedAll && tasSignature() == rowsSignature && startIndex() == endAt && searchesInTheGame()) return;
        List<InputRow> waved = waveRows;
        if (waved != null && st != RouteSearch.Status.FOUND && workerError == null && fast != null && !portfolioStopped) {
            String parted = tasSignature() != rowsSignature || startIndex() != endAt
                    ? "Stopped: the TAS changed" : verify(waved);
            if (parted == null) {
                search = null;
                insert(waved);
                return;
            }
            if (st == RouteSearch.Status.CANCELLED) {
                search = null;
                fail(parted);
                return;
            }
        }
        boolean noRoute = workerError == null && (st == RouteSearch.Status.EXHAUSTED
                || (st == RouteSearch.Status.CANCELLED && deadlineHit && !userStopped));
        if (wideStart != 0L && st != RouteSearch.Status.FOUND) {
            stage("wide " + beamWidth(), wideStart, 0, 0);
            wideStart = 0L;
        }
        if (noRoute && (findDeadline != Long.MAX_VALUE || beamStage + 1 >= BEAMS.length) && retryEarlier()) return;
        if (spanCap < Integer.MAX_VALUE && feed.ticks() > 0 && st != RouteSearch.Status.FOUND && workerError == null && !userStopped
                && tasSignature() == rowsSignature) {
            search = null;
            fail(oldRowsStay());
            return;
        }
        if (st == RouteSearch.Status.EXHAUSTED && beamStage + 1 < BEAMS.length) {
            beamStage++;
            wideStart = System.nanoTime();
            baseExpanded = expanded;
            baseElapsed = elapsedNanos;
            launch();
            return;
        }
        search = null;
        if (workerError != null) {
            fail("Route search failed: " + workerError);
            return;
        }
        if (st == RouteSearch.Status.FOUND) {
            List<InputRow> rows = s.rows();
            if (fast != null) {
                if (tasSignature() != rowsSignature || startIndex() != endAt) {
                    fail("Stopped: the TAS changed");
                    return;
                }
                List<InputRow> better = shortened;
                compressor = null;
                shortener = null;
                shortened = null;
                shortenedFrom = rows.size();
                if (waved != null && waved.size() < rows.size() && (better == null || waved.size() < better.size())
                        && verify(waved) == null) {
                    insert(settled(waved));
                    return;
                }
                List<InputRow> plain = wavePlain;
                if (plain != null && plain.size() < rows.size() && (better == null || plain.size() < better.size())
                        && verify(plain) == null) {
                    insert(settled(plain));
                    return;
                }
                if (better != null && better.size() < rows.size() && verify(better) == null) {
                    insert(settled(better));
                    return;
                }
                String parted = verify(rows);
                if (parted != null) {
                    search = s;
                    if (searchesInTheGame()) return;
                    search = null;
                    fail(parted);
                    return;
                }
                insert(settled(rows));
                return;
            }
            insert(rows);
            return;
        }
        boolean ownStop = (deadlineHit || beamsTooBig && tasSignature() == rowsSignature && startIndex() == endAt) && !userStopped;
        if (st == RouteSearch.Status.CANCELLED && !ownStop) {
            fail(tasSignature() != rowsSignature || startIndex() != endAt
                    ? "Stopped: the TAS changed" : spanCap < Integer.MAX_VALUE && !userStopped ? oldRowsStay() : "Stopped");
            return;
        }
        if (retries != null) {
            fail(String.format(Locale.ROOT, "No route found from tick %d, nor from the %d rows before it", endAt + 1,
                    retryRange().size()));
            return;
        }
        if (spanCap < Integer.MAX_VALUE) {
            fail(oldRowsStay());
            return;
        }
        if (RouteChunks.gapOnTheWay(mc, startPosition(searchStart), goal.region())) {
            fail(RouteChunks.BETWEEN);
            return;
        }
        fail(startsInAir
                ? String.format(Locale.ROOT, "No route found. The search starts in the air at tick %d, check the row before it",
                        searchEnd + 1)
                : searchedNote(planned == null ? 0 : planned.firstPossibleTick(), planned == null ? 0 : planned.longestTried(), deepest));
    }

    private boolean fastPlaysLikeTheGame() {
        final FastRoute f = fast;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final RouteSearch.Patches p = searchPatches;
        final InputRow template = templateAt(index);
        long started = System.nanoTime();
        boolean same = mc.runOnServerThread(() -> f.playsLikeTheGame(simulator, cp, template, p, index));
        if (!same) stage("the game moves differently", started, 0, 0);
        return same;
    }

    private boolean searchesInTheGame() {
        if (userStopped || liveTicks > 0 || spanCap < Integer.MAX_VALUE) return false;
        if (fast.world.rules() == MovementRules.V1_8_9 && !walksApart()) return false;
        stopPortfolio();
        search.cancel();
        crew.running().halt();
        refusedSince = 0L;
        fast = null;
        beamStage = 0;
        launch();
        return true;
    }

    private boolean walksApart() {
        if (walkedAfterRefusal) return false;
        walkedAfterRefusal = true;
        final FastRoute f = fast;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final RouteSearch.Patches p = searchPatches;
        final InputRow template = templateAt(index);
        long started = System.nanoTime();
        boolean apart = mc.runOnServerThread(() -> !f.walksLikeTheGame(simulator, cp, template, p, index));
        stage(apart ? "the game moves differently" : "the game walks like the model", started, 0, 0);
        return apart;
    }

    private boolean gameRefuses() {
        return fast != null && refusedSince != 0L && liveTicks == 0 && System.nanoTime() - refusedSince > REFUSED_NANOS;
    }

    private String refusal(String why) {
        if (refusalNoted) return "verify-failed";
        refusalNoted = true;
        return "verify-failed [" + why + "]";
    }

    private String verify(List<InputRow> rows) {
        CheckJob job = checked;
        if (job != null && job.check.rows == rows) {
            checked = null;
            String failed = job.check.failed();
            stage(failed == null ? "verify in steps" : refusal(failed), job.began, rows.size(), failed == null ? rows.size() : 0);
            return failed;
        }
        final FastRoute f = fast;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final RouteSearch.Patches p = searchPatches;
        final ConstraintGoal g = goal;
        long tv = System.nanoTime();
        String was = SimTrace.enter("verify");
        String failed = mc.runOnServerThread(() -> f.verify(simulator, cp, rows, p, index, g));
        SimTrace.enter(was);
        stage(failed == null ? "verify" : refusal(failed), tv, rows.size(), failed == null ? rows.size() : 0);
        return failed;
    }

    private void insert(List<InputRow> found) {
        int e = searchEnd;
        if (found.isEmpty()) {
            fail("Your path already stands on the goal");
            return;
        }
        if (found.size() > spanCap) {
            fail(oldRowsStay());
            return;
        }
        List<InputRow> copies = new ArrayList<InputRow>(found.size());
        for (InputRow r : found) copies.add(r.copy());
        double pitchSum = spanFirst >= 0 ? pitchMoved(e, spanCurrent, copies) : 0.0;
        putFirst(e, copies);
        insertedAt = e;
        keepAfterSpan(e, copies, pitchSum);
        phase = Phase.FOUND;
        foundTicks = copies.size();
        failure = null;
        onUserChange.accept(e);
    }

    private void putFirst(int e, List<InputRow> copies) {
        List<InputRow> all = inputData.getRows();
        if (spanFirst < 0 || spanRows == 0) {
            dropReplaced();
            all.addAll(e, copies);
            solverState.onRowsInserted(e, copies.size(), inputData.size());
            keepJoint(e);
            if (spanFirst < 0) endRowId = -1;
            return;
        }
        int after = e + spanRows;
        int same = Math.min(spanRows, copies.size());
        solverState.clearConstraintsInRange(spanRows == 1 && isBlankLanding(e) ? e : e + 1, after - 1);
        for (int i = 0; i < same; i++) all.set(e + i, copies.get(i));
        if (copies.size() > same) {
            all.addAll(after, copies.subList(same, copies.size()));
            solverState.onRowsInserted(after, copies.size() - same, inputData.size());
            return;
        }
        List<Integer> drop = new ArrayList<Integer>(spanRows - same);
        for (int i = after - 1; i >= e + same; i--) drop.add(i);
        inputData.removeRows(drop);
        solverState.onRowsRemoved(drop);
    }

    private void dropReplaced() {
        int rows = replaced + (joint == null ? 0 : 1);
        if (rows <= 0) return;
        List<Integer> drop = new ArrayList<Integer>(rows);
        for (int i = searchEnd + rows - 1; i >= searchEnd; i--) drop.add(i);
        inputData.removeRows(drop);
        solverState.onRowsRemoved(drop);
    }

    private Vec3dCore startPosition(Checkpoint cp) {
        return mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(cp);
            return simulator.getCurrentPosition();
        });
    }

    private boolean inAir(RouteProbe p) {
        if (p.onGround || p.medium != Medium.NONE) return false;
        Vec3dCore at = p.position;
        return !mc.isClimbable((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
    }

    private BlockGrid worldGrid() {
        return new BlockGrid() {
            @Override
            public Kind kind(int x, int y, int z) {
                String state = mc.describeBlockState(x, y, z);
                if ("minecraft:air".equals(state)) return Kind.OPEN;
                if (mc.isClimbable(x, y, z)) return Kind.CLIMB;
                if (state == null || state.contains("lava")) return Kind.SOLID;
                List<AABB> shape = mc.getBlockCollisionBoxes(x, y, z);
                if (shape != null && !shape.isEmpty()) return BlockGrid.classify(shape, x, y, z);
                if (state.contains("water")) return Kind.WATER;
                return Kind.OPEN;
            }

            @Override
            public List<AABB> boxes(int x, int y, int z) {
                return mc.getBlockCollisionBoxes(x, y, z);
            }
        };
    }

    private double surfaceHint(AABB region, double startY) {
        if (Double.isInfinite(region.min.x) || Double.isInfinite(region.max.x)
                || Double.isInfinite(region.min.z) || Double.isInfinite(region.max.z)) return Double.NaN;
        if (region.max.x - region.min.x > HINT_SPAN || region.max.z - region.min.z > HINT_SPAN) return Double.NaN;
        double cx = (region.min.x + region.max.x) * 0.5;
        double cz = (region.min.z + region.max.z) * 0.5;
        int y0 = (int) Math.floor(startY) - HINT_DEPTH;
        int y1 = (int) Math.floor(startY) + HINT_DEPTH;
        List<AABB> boxes = mc.getCollisionBoxes((int) Math.floor(cx), y0, (int) Math.floor(cz),
                (int) Math.floor(cx), y1, (int) Math.floor(cz));
        double best = Double.NaN;
        for (AABB top : boxes) {
            if (!containsXz(top, cx, cz)) continue;
            double t = top.max.y;
            boolean open = true;
            for (AABB other : boxes) {
                if (containsXz(other, cx, cz) && other.min.y < t + BODY_HEIGHT - 1.0e-6 && other.max.y > t + 1.0e-6) {
                    open = false;
                    break;
                }
            }
            if (open && (Double.isNaN(best) || Math.abs(t - startY) < Math.abs(best - startY))) best = t;
        }
        return best;
    }

    private static boolean containsXz(AABB b, double x, double z) {
        return b.min.x <= x && x <= b.max.x && b.min.z <= z && z <= b.max.z;
    }

    private void fail(String reason) {
        failure = heapStopped && reason.equals("Stopped") ? HEAP_FULL : reason;
        refused = phase != Phase.RUNNING;
        phase = Phase.FAILED;
        resultNoted = false;
    }

    private static InputRow blankLike(InputRow template) {
        InputRow row = new InputRow();
        row.copyEffectsFrom(template);
        row.setHotbarSlot(template.getHotbarSlot());
        return row;
    }
}

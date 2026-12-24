package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;

final class PlanSolver {

    private static final boolean HELD_HURRY = !"false".equals(System.getProperty("pkc.plan.heldHurry"));
    private static final boolean HELD_ENDS = !"false".equals(System.getProperty("pkc.plan.heldEnds"));
    boolean keepsTurns = WindowRollout.KEEPS_TURNS;
    private static final boolean FIRMLY = !"false".equals(System.getProperty("pkc.route.firmly"));
    private static final boolean WALKS = !"false".equals(System.getProperty("pkc.plan.walks"));
    private static final double STROLL = 0.87;
    private static final double UNSURE = 0.01;
    static final double HOPELESS = 0.4;
    private static final int PATIENT_PASSES = 2;
    static final double SCREEN = 0.15;
    static final double CATCHES = 0.03;
    private static final boolean LEARNS = !"false".equals(System.getProperty("pkc.plan.catchOdds"));
    private static final double AGAIN = 0.25;
    private static final double REFUSED = 0.17;
    private static final int STEER_FAR = 8;
    private static final int CHASED_AT_ONCE = 20;
    private static final double SHORT_BEAM = 10.0;
    private static final double BEHIND = 0.14;
    private static final double TOUCHING = 2.0e-4;
    private static final double TOO_FAST = 2.0e-3;
    private static final boolean BUMPS = !"false".equals(System.getProperty("pkc.plan.bumps"));
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.plan.near", "0.03"));
    private static final double WALLED = Double.parseDouble(System.getProperty("pkc.plan.walled", "0.8"));
    private static final boolean SECONDS = !"false".equals(System.getProperty("pkc.plan.seconds"));
    private static final boolean STEERS_INTO_WALLS = !"false".equals(System.getProperty("pkc.plan.stopped"));
    private static final boolean BESIDE = !"false".equals(System.getProperty("pkc.plan.beside"));
    private static final double LOOSE = 0.01;
    private static final double PRESS_WORK = 30.0;
    private static final int TURNED_PER_WORK = 120;
    private static final double PRICE_WORK = 1000.0;
    private static final boolean SCREEN_PRICED = PlanOdds.PRICED && !"false".equals(System.getProperty("pkc.plan.screenPriced"));
    private static final boolean HOLDS_PRICED = SCREEN_PRICED && !"false".equals(System.getProperty("pkc.plan.holdsPriced"));
    private static final double SCREEN_PRICE_WORK = 100.0;
    private static final double PRESS_PASS = 0.01;
    private static final int MOST_BESIDE = 2;
    private static final boolean OLD = Boolean.getBoolean("pkc.plan.oldRelax");
    private static final double DEAD_END = 0.3;
    private static final double MARGIN = 2.0e-5;
    private static final int RELAX_ROUNDS = 25;
    private static final int SOLVE_ROUNDS = 40;
    private static final int FLOOR_WALLS = 2;
    private static final boolean THEN_IN_FLIGHT = !"false".equals(System.getProperty("pkc.plan.floorThenFlight"));
    private static final boolean CORNERS = !"false".equals(System.getProperty("pkc.plan.wallCorners"));
    private static final boolean WALLS_WHEN_CLOSED = !"false".equals(System.getProperty("pkc.plan.wallsWhenClosed"));
    private static final int CHASE_ROUNDS = 15;
    private static final int CHASE_TRIES = 6;
    private static final double CHASE_TURN = 0.7;
    private static final double CHASE_GAIN = 0.95;
    private static final double STANDSTILL = 0.05;
    private static final double BLOCKED = 1.0e-5;
    private static final boolean LETS_GO_BESIDE = !"false".equals(System.getProperty("pkc.plan.letsGoBeside"));
    private static final boolean REPEATS = !"false".equals(System.getProperty("pkc.plan.repeats"));
    private static final boolean ASIDE_LATER = !"false".equals(System.getProperty("pkc.plan.asideLater"));
    private static final int MOST_REPEATS = 3;
    private static final double REPEAT_GAIN = 0.7;
    private static final boolean CIRCLES = !"false".equals(System.getProperty("pkc.plan.circles"));
    private static final boolean STEERS_TURNS = !"false".equals(System.getProperty("pkc.plan.steersTurns"));
    private static final int FOLLOW_TURNS = 24;
    static final int[] LOOKS = {6, 4, 5};
    private static final double FINISHED = 0.1;
    private static final double ALMOST = 0.157;
    private static final double NEARLY = 0.2;
    private static final double UNEVEN = 1.0e-3;
    private static final int LEAPS_STRAIGHT = 1;
    private static final double GROUND_DRAG = 0.546;
    private static final double EDGE = 0.02;
    private static final double RIM = 0.005;
    private static final int STEER_AHEAD = 4;
    private static final double MOST_ASIDE = 0.85;
    private static final int FAST_WIDTH = 16;
    private static final int FAST_TURNS = 6;
    private static final int FOLLOW_WIDTH = 12;
    private static final int LOOK_AHEAD = 3;
    private static final double START_NOISE = 25.0;
    private static final int PLAIN_STARTS = 10;
    private static final double[] NEAR_NOISE = {0.3, 1.0, 3.0, 10.0};
    private static final double FIRST_PUSH = 0.1;
    static final double LEAST_PUSH = 3.0e-4;
    private static final double[] BACKS = {2.0, 6.0, 20.0};
    private static final int MOST_PUSHES = 40;
    private static final double LEAN = 1.0e-3;
    static final double FAILED = Double.MAX_VALUE;

    private static final double EDGE_FIRST = Double.parseDouble(System.getProperty("pkc.route.edgeFirst", "0.001"));
    private static final boolean EDGES = !"0".equals(System.getProperty("pkc.route.edges"));

    private final double goalX;
    private final double goalZ;
    private final WindowRollout rollout;
    private final PlanFollow beam;
    private final WindowRows rows;
    private final PlanEdgeTry edge;
    private final WindowDescent descent;
    private final WindowTrail trail;
    private final WindowDescent.Replay replay;
    private final WindowThrift catches = new WindowThrift();
    private final WindowThrift landings = new WindowThrift();
    private final PlanOdds[] looked;
    private static final boolean BY_TRAIL = !"false".equals(System.getProperty("pkc.route.byTrail"));
    private static final boolean STRAIGHTENS = !"false".equals(System.getProperty("pkc.route.straightens"));
    private static final double CORNERED = 0.004;
    private static final int TRAIL_ROUNDS = 1;
    private static final boolean PULL_EASED = !"false".equals(System.getProperty("pkc.route.pullEased"));
    private static final int PULL_HALVES = Integer.getInteger("pkc.route.pullHalves", 3);
    private static final boolean PULL_BRUSHES = !"false".equals(System.getProperty("pkc.plan.pullBrushes"));
    private static final boolean KEEPS = !"false".equals(System.getProperty("pkc.route.keeps"));
    private static final int[] TRAIL_LOOKS = {1, 3};
    private final PlanOdds trailed;
    private final PlanOdds beamed;
    private final PlanOdds aside;
    private final PlanOdds repeated;
    private final PlanOdds circled;
    private final PlanOdds parted;
    private final PlanOdds walled;
    private final PlanOdds firm;
    private final PlanOdds leaped = new PlanOdds();
    private final PlanOdds behind;
    private final PlanOdds heldPressed;
    private final PlanOdds cornered;
    private final PlanOdds corneredLate;
    private final PlanOdds floorThenFlight;
    private final PlanOdds pressed;
    private final PlanOdds seconds;
    private final PlanOdds passed = new PlanOdds();
    private final PlanOdds further = new PlanOdds(CATCHES, 0.06, 0.1, SCREEN, 0.3);
    private final PlanOdds chasing = new PlanOdds(CATCHES, 0.06, 0.1);
    private final PlanOdds steering = new PlanOdds(0.2, 0.3, HOPELESS);
    private final PlanPress press;
    private final PlanOdds bumped;
    private final PlanMovesOver over;
    private final PlanMovesFloorWalls floorWalls;

    PlanSolver(WindowScene scene, FastPlayer origin, WindowRows.Target target, WindowDescent.Replay replay, BooleanSupplier spent) {
        this(scene, origin, target, replay, new PlanStartOdds(), spent);
    }

    PlanSolver(WindowScene scene, FastPlayer origin, WindowRows.Target target, WindowDescent.Replay replay, PlanStartOdds odds, BooleanSupplier spent) {
        this.edge = new PlanEdgeTry(scene, origin, target);
        this.rollout = new WindowRollout(origin, scene);
        this.beam = new PlanFollow(rollout);
        this.rows = new WindowRows(scene, rollout, target);
        this.rows.margin = MARGIN;
        this.rows.stepsFromEdge = true;
        this.replay = replay;
        this.looked = odds.looked;
        this.trailed = odds.trailed;
        this.beamed = odds.beamed;
        this.aside = odds.aside;
        this.repeated = odds.repeated;
        this.circled = odds.circled;
        this.parted = odds.parted;
        this.walled = odds.walled;
        this.firm = odds.firm;
        this.behind = odds.behind;
        this.heldPressed = odds.heldPressed;
        this.cornered = odds.cornered;
        this.corneredLate = odds.corneredLate;
        this.floorThenFlight = odds.floorThenFlight;
        this.pressed = odds.pressed;
        this.seconds = odds.seconds;
        this.bumped = odds.bumped;
        double[] goal = target.rects.get(0);
        this.goalX = 0.5 * (goal[0] + goal[1]);
        this.goalZ = 0.5 * (goal[2] + goal[3]);
        this.descent = new WindowDescent(rollout, rows, replay, spent);
        this.trail = new WindowTrail(rollout, descent.math, descent.chain);
        this.descent.quick = OLD ? null : new PlanRelax(WindowRollout.MAX_TICKS);
        this.press = new PlanPress(descent, odds.pressedLate);
        this.over = new PlanMovesOver(descent, odds.over);
        this.floorWalls = new PlanMovesFloorWalls(descent, odds.floorWalls);
    }

    long sims() {
        return rollout.ticks;
    }

    long work() {
        return rollout.ticks + descent.math.work() + edge.work();
    }

    long effort() {
        return work() + descent.quick.turned / TURNED_PER_WORK;
    }

    private double price(long from) {
        return (effort() - from) / PRICE_WORK;
    }

    private double holdPrice(long from) {
        return HOLDS_PRICED ? screenPrice(from) : 1.0;
    }

    static double screenPrice(PlanRelax relax, long turned) {
        return SCREEN_PRICED ? (relax.turned - turned) / (TURNED_PER_WORK * SCREEN_PRICE_WORK) : 1.0;
    }

    private double screenPrice(long from) {
        return SCREEN_PRICED ? (effort() - from) / SCREEN_PRICE_WORK : 1.0;
    }

    void startAt(FastPlayer start, int tick) {
        rollout.startAt(start);
        rows.offset = tick;
        edge.startAt(start, tick);
    }



    private void prepare(PlanCandidate c) {
        rows.anyMotion = c.grab != null;
        rollout.keepsTurns = keepsTurns && c.grab == null && c.held == null;
        rows.wallsAfterClimb = c.blocked;
        rows.asideLater = c.aside;
        descent.hurried = false;
        Arrays.fill(rollout.eased, (byte) 0);
        descent.repeats = c::repeats;
        descent.thrift = c.grab == null ? landings : catches;
        descent.climbing = c.held != null;
        descent.longest = c.held != null ? c.ticks : WindowRollout.MAX_TICKS;
    }

    boolean screen(PlanCandidate c) {
        prepare(c);
        if (c.held == null && (!descent.play(c.plan, WindowSearch.CIRCLE) || rollout.length != c.ticks)) {
            return false;
        }
        if (!OLD && c.held == null) {
            descent.quick.toGoal = c.grab == null;
            descent.quick.uneven = false;
            c.start = descent.relaxOnce(c.plan, WindowSearch.CIRCLE, c.trail);
            c.miss = c.start == null ? FAILED : descent.relaxedMiss;
            if (c.start != null && (c.miss >= SCREEN && c.miss < REFUSED || c.grab != null && (!LEARNS || further.worth(c.miss)))) {
                double before = c.miss;
                better(c, descent.relaxFurther(c.plan, WindowSearch.CIRCLE, c.trail, c.start, c.miss));
                if (c.grab != null) {
                    further.tell(before, before >= CATCHES && c.miss < CATCHES);
                }
            } else if (SECONDS && c.start != null && c.miss >= AGAIN && descent.mayPass(c.miss) && seconds.worth(c.miss)) {
                double before = c.miss;
                long from = effort();
                better(c, descent.relaxFurther(c.plan, WindowSearch.CIRCLE, c.trail, c.start, c.miss));
                seconds.pay(before, saved(before, c.miss), screenPrice(from));
            }
            guided(c);
            if (c.miss > UNSURE) {
                overParts(c);
            }
            if (c.start != null && c.miss >= SCREEN && c.miss < AGAIN) {
                steerFreely(c);
            }
            if (c.miss > UNSURE && c.miss < SCREEN) {
                c.rough = c.grab == null || c.ticks > CHASED_AT_ONCE || LEARNS && !chasing.worth(c.miss);
                if (!c.rough) {
                    double before = c.miss;
                    better(c, chased(c));
                    chasing.tell(before, before >= CATCHES && c.miss < CATCHES);
                }
            }
            if (FIRMLY && c.start != null && c.miss > (c.grab == null ? UNSURE : SCREEN) && firm.worth(c.miss)) {
                double before = c.miss;
                long from = effort();
                better(c, descent.relaxFirmly(c.plan, WindowSearch.CIRCLE, c.trail));
                for (int i = 0; c.grab == null && i < c.others.size() && c.miss > UNSURE; i++) {
                    better(c, descent.relaxFirmly(c.plan, WindowSearch.CIRCLE, c.others.get(i)));
                }
                c.finer = c.grab == null && c.miss < before;
                firm.pay(before, saved(before, c.miss), screenPrice(from));
            }
            c.uneven = descent.quick.uneven;
            if (c.start != null && c.miss >= SCREEN && c.miss < (STEERS_INTO_WALLS ? FAILED : WALLED) && walled.worth(c.miss)) {
                walled.tell(c.miss, false);
                double before = c.miss;
                alongWalls(c);
                if (BESIDE && c.miss >= SCREEN) {
                    besideWalls(c, before);
                }
            }
            over.widen(c);
            return c.miss < SCREEN;
        }
        if (!OLD) {
            holding(c);
            guided(c);
            passing(c);
            over.widen(c);
            return c.miss < SCREEN;
        }
        double[] headings = c.held == null ? chase(c, along(c)) : follow(c, pressing(c), FOLLOW_WIDTH, FOLLOW_TURNS);
        if (headings == null) {
            return false;
        }
        c.start = descent.relax(c.plan, headings, RELAX_ROUNDS);
        c.miss = c.start == null ? FAILED : descent.relaxedMiss;
        c.start = c.held == null ? c.start : headings;
        return c.miss < SCREEN;
    }

    private double[] leapingStraight(PlanCandidate c) {
        descent.quick.straight = true;
        try {
            double[] out = null;
            double miss = SCREEN;
            for (int way = 0; way < 3 && (way == 0 || miss > UNEVEN); way++) {
                double[] next = way == 0 ? descent.relaxQuickly(c.plan, WindowSearch.CIRCLE, c.trail) : way == 1 ? descent.relaxFirmly(c.plan, WindowSearch.CIRCLE, c.trail) : chased(c);
                if (next != null && descent.relaxedMiss < miss) {
                    out = next;
                    miss = descent.relaxedMiss;
                }
            }
            return out;
        } finally {
            descent.quick.straight = false;
        }
    }

    private void guided(PlanCandidate c) {
        if (c.guided == null || c.miss <= UNSURE) {
            return;
        }
        climb(c, c.steer);
        boolean plays = c.miss > UNSURE && descent.play(c.plan, WindowSearch.CIRCLE) && rollout.length < c.guided.length;
        double[] start = plays ? descent.relaxQuickly(c.plan, WindowSearch.CIRCLE, c.guided) : null;
        if (start != null && descent.relaxedMiss < c.miss) {
            c.start = start;
            c.miss = descent.relaxedMiss;
            c.trail = c.guided;
        }
    }

    private void overParts(PlanCandidate c) {
        for (double[][] other : c.others) {
            double before = c.miss;
            if (before <= UNSURE || !parted.worth(before)) {
                continue;
            }
            long from = effort();
            double[] start = descent.relaxQuickly(c.plan, WindowSearch.CIRCLE, other);
            if (start != null && descent.relaxedMiss < before) {
                c.start = start;
                c.miss = descent.relaxedMiss;
                c.trail = other;
            }
            parted.pay(before, saved(before, c.miss), screenPrice(from));
        }
    }

    private static double beamLength(int ticks) {
        return Math.max(1.0, ticks / SHORT_BEAM);
    }

    private static boolean saved(double before, double after) {
        return after < before && (after < UNSURE || before >= SCREEN && after < SCREEN);
    }

    private void climb(PlanCandidate c, double[] headings) {
        if (headings == null || !descent.play(c.plan, headings) || rollout.length != c.ticks) {
            return;
        }
        double[] relaxed = descent.relax(c.plan, headings, RELAX_ROUNDS);
        if (relaxed != null && descent.relaxedMiss < c.miss) {
            c.miss = descent.relaxedMiss;
            c.pull = descent.quick == null ? null : descent.quick.leaning;
            c.played = headings;
            c.start = descent.play(c.plan, relaxed) && rollout.length == c.ticks ? relaxed : headings;
        }
    }

    private double[] patient(PlanCandidate c) {
        descent.play(c.plan, WindowSearch.CIRCLE);
        double[] headings = chase(c, along(c));
        PlanRelax quick = descent.quick;
        descent.quick = null;
        for (int pass = 0; pass < PATIENT_PASSES && headings != null; pass++) {
            headings = descent.relax(c.plan, headings, RELAX_ROUNDS);
        }
        descent.quick = quick;
        return headings;
    }

    private double[] chased(PlanCandidate c) {
        descent.play(c.plan, WindowSearch.CIRCLE);
        double[] headings = chase(c, along(c));
        return headings == null ? null : descent.relaxQuickly(c.plan, headings, null);
    }

    private void steerFreely(PlanCandidate c) {
        if (SCREEN_PRICED && !steering.worth(c.miss)) {
            return;
        }
        double before = c.miss;
        long from = effort();
        better(c, steeredFreely(c));
        steering.pay(before, saved(before, c.miss), screenPrice(from));
    }

    private double[] steeredFreely(PlanCandidate c) {
        double[] headings = headingAlong(c);
        return headings == null ? null : descent.relaxQuickly(c.plan, headings, null);
    }

    private double[] headingAlong(PlanCandidate c) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        rollout.begin(c.plan);
        for (int t = 0; t < c.ticks; t++) {
            FastPlayer p = rollout.player();
            int ahead = Math.min(STEER_FAR, c.ticks - t);
            double drag = p.onGround ? GROUND_DRAG : PlanReach.DRAG;
            double coast = 0.0;
            for (int k = 0; k < ahead; k++) {
                coast = 1.0 + drag * coast;
            }
            double[] at = c.trail[t + ahead];
            double dx = at[0] - p.posX - coast * p.motionX;
            double dz = at[1] - p.posZ - coast * p.motionZ;
            out[t] = Angles.deg(Math.atan2(-dx, dz));
            if (!rollout.step(c.plan, out[t])) {
                return null;
            }
        }
        Arrays.fill(out, c.ticks, out.length, out[c.ticks - 1]);
        return out;
    }

    private void better(PlanCandidate c, double[] start) {
        if (start != null && descent.relaxedMiss < c.miss) {
            c.start = start;
            c.miss = descent.relaxedMiss;
        }
    }


    private void alongWalls(PlanCandidate c) {
        double before = c.miss;
        rollout.realWalls = true;
        try {
            if (before < WALLED && behindWalls(c, before, descent.relaxQuickly(c.plan, c.start, null), c.start) || !STEERS_INTO_WALLS) {
                return;
            }
            double[] headings = headingAlong(c);
            if (headings == null) {
                return;
            }
            rollout.realWalls = stopped(c.ticks);
            behindWalls(c, before, descent.relaxQuickly(c.plan, headings, null), headings);
        } finally {
            rollout.realWalls = false;
        }
    }

    private void besideWalls(PlanCandidate c, double before) {
        if (c.start == null || !behind.worth(before)) {
            return;
        }
        long from = work();
        List<PlanPress.Start> found = press.starts(c, c.start, FAILED);
        for (int more = 1; more < MOST_BESIDE && !found.isEmpty() && found.get(0).miss > UNSURE; more++) {
            PlanPress.Start best = found.get(0);
            List<PlanPress.Start> next = press.starts(c, best.headings, best.miss, best.side);
            if (next.isEmpty()) {
                break;
            }
            found = next;
        }
        behind.tell(before, false, Math.max(1.0, (work() - from) / PRESS_WORK));
        if (found.isEmpty() || found.get(0).miss >= PRESS_PASS) {
            return;
        }
        c.pressed = found;
        beside(c, found.get(0));
        c.miss = found.get(0).miss;
        c.paid = () -> behind.gain(before);
    }

    private static void beside(PlanCandidate c, PlanPress.Start start) {
        c.start = start.headings;
        c.side = start.side;
    }

    private boolean behindWalls(PlanCandidate c, double before, double[] start, double[] from) {
        if (start == null || descent.relaxedMiss >= SCREEN) {
            return false;
        }
        c.miss = Math.max(BEHIND, descent.relaxedMiss);
        c.start = descent.play(c.plan, start) && rollout.length == c.ticks ? start : from;
        c.walls = rollout.realWalls;
        c.paid = () -> walled.gain(before);
        return true;
    }

    private boolean stopped(int ticks) {
        for (int t = 1; t <= ticks; t++) {
            if (rollout.states[t].collidedHorizontally) {
                return true;
            }
        }
        return false;
    }

    private void passing(PlanCandidate c) {
        WindowContact first = c.plan.contact(0);
        if (c.miss < FAILED || first.endsAtGrab || !passed.worth(c.miss)) {
            return;
        }
        first.passes = true;
        rollout.forget();
        holding(c);
        first.passes = c.miss < FAILED;
        rollout.forget();
        passed.tell(FAILED, c.miss < SCREEN);
    }

    private void holding(PlanCandidate c) {
        c.miss = FAILED;
        climb(c, steered(c));
        double first = c.miss;
        for (int i = 0; i < LOOKS.length; i++) {
            double before = c.miss;
            boolean nearly = before >= SCREEN && before < NEARLY;
            boolean settled = before <= UNSURE || before >= HOPELESS && before < FAILED;
            if (!nearly && (settled || !looked[i].worth(before))) {
                continue;
            }
            long from = effort();
            double[] headings = looking(c, c.trail, LOOKS[i], i == 0 ? c.held.release : c.ticks);
            double[] relaxed = headings == null ? null : descent.relaxRoughly(c.plan, headings);
            if (relaxed != null && descent.relaxedMiss < before) {
                c.miss = descent.relaxedMiss;
                c.pull = descent.quick.leaning;
                c.played = headings;
                c.start = relaxed;
            }
            looked[i].pay(before, saved(before, c.miss), holdPrice(from));
        }
        if (CIRCLES && c.grab == null && c.miss > UNSURE && circled.worth(c.miss)) {
            double before = c.miss;
            long from = effort();
            if (descent.play(c.plan, WindowSearch.CIRCLE) && rollout.length == c.ticks) {
                climb(c, descent.relaxQuickly(c.plan, WindowSearch.CIRCLE, c.trail));
            }
            circled.pay(before, saved(before, c.miss), holdPrice(from));
        }
        if (c.miss > UNSURE && (c.miss < HOPELESS || c.miss == FAILED) && beamed.worth(c.miss, beamLength(c.ticks))) {
            double before = c.miss;
            climb(c, follow(c, pressing(c), FAST_WIDTH, FAST_TURNS));
            beamed.tell(before, saved(before, c.miss), beamLength(c.ticks) * beamLength(c.ticks));
            if (c.miss < before) {
                return;
            }
        }
        repeat(c, repeated);
        aside(c);
        if (BY_TRAIL && c.miss >= SCREEN && trailed.worth(c.miss)) {
            double before = c.miss;
            alongTrail(c);
            trailed.tell(before, saved(before, c.miss));
        }
        if (c.miss < first && (c.miss < FINISHED || c.miss >= SCREEN && c.miss < ALMOST)) {
            climb(c, c.played);
        }
        if (c.start != null && !(descent.play(c.plan, c.start) && rollout.length == c.ticks)) {
            c.start = c.played;
        }
    }


    private void repeat(PlanCandidate c, PlanOdds odds) {
        if (!REPEATS || c.start == null || c.miss < (c.then != null ? UNSURE : SCREEN) || c.then == null && !odds.worth(c.miss)) {
            return;
        }
        double before = c.miss;
        long from = effort();
        double last = Double.MAX_VALUE;
        for (int i = 0; i < MOST_REPEATS && c.miss > UNSURE && c.miss < REPEAT_GAIN * last; i++) {
            last = c.miss;
            climb(c, c.start);
        }
        odds.pay(before, saved(before, c.miss), holdPrice(from));
    }

    private void aside(PlanCandidate c) {
        if (ASIDE_LATER && c.start != null && c.miss >= SCREEN && aside.worth(c.miss)) {
            double before = c.miss;
            long from = effort();
            rows.asideLater = true;
            for (int i = 0; i < MOST_REPEATS && c.miss > UNSURE; i++) {
                climb(c, c.start);
            }
            aside.pay(before, saved(before, c.miss), holdPrice(from));
            c.aside = c.miss < before;
            rows.asideLater = c.aside;
        }
    }

    private void alongTrail(PlanCandidate c) {
        double[] headings = steered(c);
        if (headings == null || !descent.play(c.plan, headings) || rollout.length != c.ticks) {
            return;
        }
        double[][] trail = c.trail;
        for (int round = 0; round < TRAIL_ROUNDS; round++) {
            descent.keeps = KEEPS;
            double[] relaxed = descent.relaxQuickly(c.plan, headings, trail);
            descent.keeps = false;
            if (relaxed == null || descent.relaxedMiss >= Math.min(c.miss, HOPELESS)) {
                return;
            }
            double[][] placed = new double[c.ticks + 1][];
            for (int t = 0; t <= c.ticks; t++) {
                placed[t] = new double[]{descent.quick.placeX[t], descent.quick.placeZ[t]};
            }
            trail = placed;
            for (int look : TRAIL_LOOKS) {
                climb(c, looking(c, trail, look, c.ticks));
            }
            if (c.miss < SCREEN) {
                return;
            }
        }
    }

    private static PlanLadder face(PlanCandidate c, int tick) {
        if (c.then != null && tick >= c.held.thenTurn - WindowRollout.SOONER) {
            return c.then;
        }
        return STEERS_TURNS && c.held.beside >= 0 && tick >= c.held.turn - WindowRollout.SOONER ? c.beside : c.ladder;
    }

    private static int holdsUntil(PlanCandidate c, int tick, int end) {
        if (c.then != null && tick >= c.held.turn && tick < c.held.thenTurn) {
            return Math.min(c.held.thenTurn, end);
        }
        return STEERS_TURNS && c.held.beside >= 0 && tick < c.held.turn ? Math.min(c.held.turn, end) : end;
    }

    private double[] steered(PlanCandidate c) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        rollout.begin(c.plan);
        for (int t = 0; t < c.ticks; t++) {
            FastPlayer p = rollout.player();
            boolean flies = PlanMovesSlips.flies(c.held, t);
            boolean holds = t < c.held.release && !flies;
            PlanLadder face = face(c, t);
            boolean alongZ = face.normalX != 0;
            double[] side = face.tangent();
            int ahead = Math.min(STEER_AHEAD, (flies ? c.held.turn : holds ? holdsUntil(c, t, c.held.release) : c.ticks) - t);
            double coast = 0.0;
            double gain = 0.0;
            for (int k = 0; k < ahead; k++) {
                coast = 1.0 + PlanReach.DRAG * coast;
                gain += PlanReach.AIR_PUSH * coast;
            }
            double[] at = PlanMovesTwice.aim(c, t, ahead, flies, c.trail[t + ahead]);
            double x = at[0];
            double z = at[1];
            if (holds) {
                x = alongZ ? x : Math.max(side[0] + EDGE, Math.min(side[1] - EDGE, x));
                z = alongZ ? Math.max(side[0] + EDGE, Math.min(side[1] - EDGE, z)) : z;
            }
            double dx = x - p.posX - coast * p.motionX;
            double dz = z - p.posZ - coast * p.motionZ;
            if (holds) {
                double part = Math.max(-MOST_ASIDE, Math.min(MOST_ASIDE, (alongZ ? dz : dx) / gain));
                double press = Math.sqrt(1.0 - part * part);
                dx = alongZ ? face.normalX * press : part;
                dz = alongZ ? part : face.normalZ * press;
            }
            out[t] = Angles.deg(Math.atan2(-dx, dz));
            if (!rollout.step(c.plan, out[t])) {
                return null;
            }
        }
        Arrays.fill(out, c.ticks, out.length, out[c.ticks - 1]);
        return out;
    }

    private double[] looking(PlanCandidate c, double[][] trail, int look, int firstEnd) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        rollout.begin(c.plan);
        for (int t = 0; t < c.ticks; t++) {
            FastPlayer p = rollout.player();
            boolean flies = PlanMovesSlips.flies(c.held, t);
            boolean holds = t < c.held.release && !flies;
            PlanLadder face = face(c, t);
            boolean alongZ = face.normalX != 0;
            double[] side = face.tangent();
            int ahead = Math.min(look, (flies ? c.held.turn : holds ? holdsUntil(c, t, firstEnd) : c.ticks) - t);
            double coast = coast(p.onGround ? GROUND_DRAG : PlanReach.DRAG, ahead);
            double[] at = PlanMovesTwice.aim(c, t, ahead, flies, trail[t + ahead]);
            double dx = at[0] - p.posX - coast * p.motionX;
            double dz = at[1] - p.posZ - coast * p.motionZ;
            if (holds) {
                double part = beside(alongZ ? dz : dx, ahead, alongZ ? p.posZ : p.posX, alongZ ? p.motionZ : p.motionX, side, holdsUntil(c, t, c.held.release) - t);
                double press = Math.sqrt(1.0 - part * part);
                dx = alongZ ? face.normalX * press : part;
                dz = alongZ ? part : face.normalZ * press;
            }
            out[t] = Angles.deg(Math.atan2(-dx, dz));
            if (!rollout.step(c.plan, out[t])) {
                return null;
            }
        }
        Arrays.fill(out, c.ticks, out.length, out[c.ticks - 1]);
        return out;
    }

    private static double beside(double way, int ahead, double place, double motion, double[] side, int holds) {
        double gain = (ahead - PlanReach.DRAG * coast(PlanReach.DRAG, ahead)) / (1.0 - PlanReach.DRAG);
        double glide = coast(PlanReach.DRAG, holds);
        double low = (side[0] + RIM - place) / glide - motion;
        double high = (side[1] - RIM - place) / glide - motion;
        double push = Math.max(low, Math.min(high, way / gain)) / PlanReach.AIR_PUSH;
        return Math.max(-MOST_ASIDE, Math.min(MOST_ASIDE, push));
    }

    private static double coast(double drag, int ticks) {
        double sum = 0.0;
        for (int k = 0; k < ticks; k++) {
            sum = 1.0 + drag * sum;
        }
        return sum;
    }

    private double[] pressing(PlanCandidate c) {
        double[] headings = along(c);
        Arrays.fill(headings, 0, Math.min(c.ticks, c.held.release), Angles.deg(Math.atan2(-c.ladder.normalX, c.ladder.normalZ)));
        if (c.held.beside >= 0) {
            PlanLadder beside = c.beside;
            Arrays.fill(headings, Math.min(c.ticks, c.held.turn), Math.min(c.ticks, c.held.release), Angles.deg(Math.atan2(-beside.normalX, beside.normalZ)));
        }
        if (c.then != null) {
            Arrays.fill(headings, Math.min(c.ticks, c.held.thenTurn), Math.min(c.ticks, c.held.release), Angles.deg(Math.atan2(-c.then.normalX, c.then.normalZ)));
        }
        return headings;
    }

    private double[] follow(PlanCandidate c, double[] first, int width, int turns) {
        int trails = beam.run(c, first, width, turns);
        double[] best = null;
        double least = FAILED;
        for (int i = 0; i < trails; i++) {
            double[] headings = beam.headings(i, c.ticks);
            if (descent.play(c.plan, headings) && rollout.length == c.ticks) {
                rows.collect(c.plan);
                if (rows.cost() < least) {
                    least = rows.cost();
                    best = headings;
                }
            }
        }
        return best;
    }

    int deadEnd(PlanCandidate c) {
        return c.start == null || c.held != null && !HELD_ENDS ? WindowRollout.NONE : descent.deadEnd(c.plan, c.played == null ? c.start : c.played, 2 * RELAX_ROUNDS, DEAD_END, c.enters);
    }

    boolean attempt(PlanCandidate c, int start, PlanTwins twins, PlanMap map) {
        if (!c.named) {
            c.twin = PlanTwins.name(c, map);
            c.named = true;
        }
        PlanTwins.Past past = twins.of(c.twin, start);
        if (past != null && !past.landed) {
            c.failed();
            c.closed |= past.closed;
            c.missed(past.nearest, past.headings, past.eased);
            return false;
        }
        if (past != null) {
            prepare(c);
            System.arraycopy(past.eased, 0, rollout.eased, 0, past.eased.length);
            if (descent.play(c.plan, past.headings) && replay.lands(rollout) && replay.gained()) {
                c.failed();
                return true;
            }
        }
        boolean landed = attempt(c, start);
        if (c.twin != null && past == null) {
            twins.tell(c.twin, start, new PlanTwins.Past(landed, c.nearest(), played(c.ticks), rollout.eased.clone(), c.closed));
        }
        return landed;
    }

    private static double[] leaning(PlanCandidate c, int start) {
        double[] straight = start % 2 != 0 ? c.straight : null;
        return straight != null ? straight : c.start;
    }

    boolean attempt(PlanCandidate c, int start) {
        prepare(c);
        if (start == 0 && c.eased != null) {
            System.arraycopy(c.eased, 0, rollout.eased, 0, c.ticks);
        }
        if (!c.pressed.isEmpty()) {
            beside(c, c.pressed.get(start % c.pressed.size()));
        }
        if (start == 0 && c.rough) {
            better(c, descent.relaxFurther(c.plan, WindowSearch.CIRCLE, c.trail, c.start, c.miss));
            better(c, chased(c));
        }
        if (start == (c.miss < TOO_FAST && !c.finer ? 4 : 1) && intoWalls(c)) {
            return true;
        }
        boolean leaps = start == LEAPS_STRAIGHT && c.uneven && c.start != null && !c.walls && c.side == null && leaped.worth(c.miss);
        if (leaps) {
            double[] straight = leapingStraight(c);
            c.straight = straight;
            boolean landed = straight != null && solves(c, straight.clone()) && replay.gained();
            leaped.tell(c.miss, landed);
            if (landed) {
                c.paid.run();
                return true;
            }
        }
        if (start == FLOOR_WALLS && alongFloorWalls(c)) {
            return true;
        }
        boolean edge = !c.brushes() && EDGES && start == 0 && !c.walls && c.side == null && c.miss < PlanEdgeTry.NEAR;
        boolean edgeFirst = edge && c.miss >= EDGE_FIRST && c.start != null;
        if (edgeFirst) {
            if (atTheEdge(c)) {
                c.paid.run();
                return true;
            }
            if (c.closed) {
                c.failed();
                c.missed(c.miss, c.start, new byte[rollout.eased.length]);
                return false;
            }
            prepare(c);
        }
        rollout.realWalls = c.walls;
        descent.against(c.side);
        double[] headings = headings(c, start);
        descent.against(null);
        rollout.realWalls = false;
        descent.hurried = c.held != null ? HELD_HURRY : start > 0;
        c.failed();
        if (headings == null) {
            return false;
        }
        if (solves(c, headings) && replay.gained()) {
            c.paid.run();
            return true;
        }
        c.blocked ^= LETS_GO_BESIDE && descent.worst < BLOCKED && c.held != null && c.grab == null && !c.ladder.wet();
        if (!descent.impossible) {
            c.missed(descent.worst, headings, rollout.eased);
        }
        if (STRAIGHTENS && start < PLAIN_STARTS && straightens(c, headings)) {
            c.paid.run();
            return true;
        }
        return edge && !edgeFirst && c.miss < PlanEdgeTry.NEAR && atTheEdge(c)
                || BUMPS && start == 0 && c.held == null && c.miss > UNSURE && bumps(c);
    }

    private boolean solves(PlanCandidate c, double[] headings) {
        if (c.side == null) {
            return c.walls ? descent.solveAlongWalls(c.plan, headings, SOLVE_ROUNDS) : descent.solve(c.plan, headings, SOLVE_ROUNDS);
        }
        descent.against(c.side);
        try {
            return descent.descend(c.plan, headings, SOLVE_ROUNDS);
        } finally {
            descent.against(null);
        }
    }

    private boolean straightens(PlanCandidate c, double[] headings) {
        if (c.walls || c.side != null || descent.impossible || descent.worst > CORNERED || !descent.measure(c.plan, headings)) {
            return false;
        }
        int tick = rows.cornered();
        boolean any = false;
        for (int t = 0; t < tick; t++) {
            if (rollout.eased[t] == 0 && rollout.gripsOn[t] != WindowRollout.NONE && (rollout.keys[t] & FastMovement.JUMP) == 0) {
                rollout.eased[t] = WindowRollout.STRAIGHT;
                any = true;
            }
        }
        return any && descent.descend(c.plan, headings, SOLVE_ROUNDS) && replay.gained();
    }

    private boolean bumps(PlanCandidate c) {
        if (!bumped.worth(c.miss)) {
            return false;
        }
        prepare(c);
        boolean lands = descent.solveAlongWalls(c.plan, along(c), SOLVE_ROUNDS) && replay.gained();
        bumped.tell(c.miss, lands);
        return lands;
    }

    private boolean alongFloorWalls(PlanCandidate c) {
        if (!floorWalls.worth(c)) {
            return false;
        }
        c.alongWalls = true;
        prepare(c);
        boolean landed = false;
        long from = effort();
        List<PlanMovesFloorWalls.Start> starts = floorWalls.starts(c);
        for (PlanMovesFloorWalls.Start start : starts) {
            landed = atTheEdge(c, start);
            if (landed) {
                break;
            }
        }
        floorWalls.tell(c.miss, landed, price(from));
        landed = landed || thenInFlight(c, starts);
        prepare(c);
        return landed;
    }

    private boolean thenInFlight(PlanCandidate c, List<PlanMovesFloorWalls.Start> starts) {
        if (!THEN_IN_FLIGHT || starts.isEmpty() || !floorThenFlight.worth(c.miss)) {
            return false;
        }
        boolean landed = false;
        long from = effort();
        for (int i = 0; i < starts.size() && !landed; i++) {
            prepare(c);
            landed = pressed(c, press.otherStarts(c, starts.get(i).headings, starts.get(i).side, false))
                    || pressed(c, press.otherStarts(c, starts.get(i).headings, starts.get(i).side, true));
        }
        floorThenFlight.pay(c.miss, landed, price(from));
        return landed;
    }

    private boolean atTheEdge(PlanCandidate c, PlanMovesFloorWalls.Start start) {
        edge.against(start.side);
        try {
            if (edge.ask(c, start.headings, start.x, start.z) != PlanEdgeTry.Verdict.OPEN) {
                return false;
            }
            prepare(c);
            descent.against(start.side);
            return fromTheEdge(c);
        } finally {
            edge.against(null);
            descent.against(null);
        }
    }

    private boolean fromTheEdge(PlanCandidate c) {
        for (int turn = 0; turn < PlanEdgeTry.TURNS; turn++) {
            double[] headings = edge.headings(turn, rollout.eased);
            if (descent.solve(c.plan, headings, SOLVE_ROUNDS) && replay.gained()) {
                return true;
            }
        }
        return walks(c, edge.walks(c));
    }

    private boolean intoWalls(PlanCandidate c) {
        PlanOdds odds = c.held == null ? pressed : heldPressed;
        if (c.walls || c.side != null || c.start == null || c.miss <= TOUCHING || !odds.worth(c.miss)) {
            return false;
        }
        boolean landed = false;
        long from = effort();
        double[] free = c.finer || c.held != null ? c.start : descent.relaxQuickly(c.plan, WindowSearch.CIRCLE, c.trail);
        if (free != null) {
            double below = c.finer ? Math.max(c.miss, LOOSE) : Math.min(c.miss, SCREEN);
            List<PlanPress.Start> starts = press.starts(c, free, below);
            landed = pressed(c, starts) || intoCorners(c, starts, cornered);
            if (!landed) {
                starts = press.lateStarts(c, free, below, null);
                landed = pressed(c, starts) || intoCorners(c, starts, corneredLate);
            }
        }
        odds.pay(c.miss, landed, price(from));
        return landed;
    }

    private boolean intoCorners(PlanCandidate c, List<PlanPress.Start> starts, PlanOdds odds) {
        if (!CORNERS || starts.isEmpty() || starts.get(0).miss <= UNSURE || !odds.worth(starts.get(0).miss)) {
            return false;
        }
        PlanPress.Start best = starts.get(0);
        long from = effort();
        boolean landed = pressed(c, press.starts(c, best.headings, best.miss, best.side)) || best.late && pressed(c, press.lateStarts(c, best.headings, best.miss, best.side));
        odds.pay(best.miss, landed, price(from));
        return landed;
    }

    private boolean pressed(PlanCandidate c, List<PlanPress.Start> starts) {
        for (PlanPress.Start start : starts) {
            if (press.solve(c, start, SOLVE_ROUNDS) && replay.gained()) {
                press.gained(start);
                return true;
            }
        }
        return false;
    }

    private boolean atTheEdge(PlanCandidate c) {
        PlanEdgeTry.Verdict verdict = edge.ask(c);
        c.closed = verdict == PlanEdgeTry.Verdict.CLOSED;
        c.tight = edge.tight;
        if (verdict != PlanEdgeTry.Verdict.OPEN) {
            return (c.closed || c.tight) && WALLS_WHEN_CLOSED && alongFloorWalls(c);
        }
        prepare(c);
        return fromTheEdge(c);
    }

    boolean alongEdge(PlanCandidate c, double[] along, double[] x, double[] z) {
        prepare(c);
        PlanEdgeWalks walks = edge.walks(c, along, x, z);
        c.closed |= walks.closed;
        return walks(c, walks);
    }

    private boolean walks(PlanCandidate c, PlanEdgeWalks walks) {
        for (PlanEdgeWalks.Start start = walks.next(); start != null; start = walks.next()) {
            System.arraycopy(start.eased, 0, rollout.eased, 0, start.eased.length);
            if (descent.solve(c.plan, start.headings, SOLVE_ROUNDS) && replay.gained()) {
                return true;
            }
        }
        return false;
    }

    void push(PlanCandidate c, Pushed pushed, double least) {
        double[] best = played(c.ticks);
        try {
            double step = FIRST_PUSH;
            for (int i = 0; i < MOST_PUSHES && step > least; i++) {
                boolean further = gains(c, best, pushed, step);
                best = further ? played(c.ticks) : best;
                step *= further ? 2.0 : 0.3;
            }
        } finally {
            rows.ahead = null;
        }
    }

    boolean pull(PlanCandidate c, int[] keys, float[] yaws, Pushed pushed, double step) {
        prepare(c);
        double[] from = new double[WindowRollout.MAX_TICKS];
        for (int t = 0; t < keys.length; t++) {
            from[t] = yaws[t] - WindowRollout.turn(keys[t]);
            rollout.eased[t] = !PULL_EASED || (keys[t] & FastMovement.W) != 0 ? 0 : (keys[t] & FastMovement.A) != 0 ? WindowRollout.SIDEWAYS : WindowRollout.RELEASED;
        }
        Arrays.fill(from, keys.length, from.length, from[keys.length - 1]);
        try {
            return pulled(c, from, pushed, step) || PULL_BRUSHES && brushed(c, from, pushed, step);
        } finally {
            rows.ahead = null;
        }
    }

    private boolean pulled(PlanCandidate c, double[] from, Pushed pushed, double step) {
        for (int half = 0; half <= PULL_HALVES; half++) {
            if (gains(c, from, pushed, step / (1 << half))) {
                return true;
            }
        }
        return false;
    }

    private boolean brushed(PlanCandidate c, double[] from, Pushed pushed, double step) {
        WindowSides.Side plate = plate(c);
        if (plate == null) {
            return false;
        }
        descent.against(plate);
        try {
            return pulled(c, from, pushed, step);
        } finally {
            descent.against(null);
        }
    }

    private static WindowSides.Side plate(PlanCandidate c) {
        WindowContact.Ladder ladder = c.plan.contact(c.plan.size() - 1).ladder;
        int last = c.ticks - 1;
        if (ladder == null || c.grab == null || last < 1) {
            return null;
        }
        int edge = ladder.normalX != 0 ? ladder.normalX > 0 ? 0 : 1 : ladder.normalZ > 0 ? 2 : 3;
        return WindowSides.joined(edge, ladder.wall, null, 1, last);
    }

    private boolean gains(PlanCandidate c, double[] from, Pushed pushed, double step) {
        double[] headings = from.clone();
        double[] ahead = pushed.beyond(step);
        double least = ahead[2] - step;
        rows.ahead = ahead;
        if (descent.descend(c.plan, headings, SOLVE_ROUNDS) && pushed.gained()) {
            return true;
        }
        for (double back : BACKS) {
            double nearer = rows.reached - back * descent.worst;
            if (descent.worst > step || nearer <= least) {
                return false;
            }
            rows.ahead = pushed.beyond(nearer - least);
            boolean solved = descent.descend(c.plan, headings, SOLVE_ROUNDS);
            if (solved && pushed.gained()) {
                return true;
            }
        }
        return false;
    }

    interface Pushed {
        double[] beyond(double step);

        boolean gained();
    }

    private double[] played(int ticks) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        for (int t = 0; t < rollout.length; t++) {
            out[t] = rollout.yaws[t] - WindowRollout.turn(rollout.keys[t]);
        }
        Arrays.fill(out, rollout.length, out.length, out[Math.max(0, rollout.length - 1)]);
        return out;
    }

    private double[] headings(PlanCandidate c, int start) {
        if (start < Math.max(1, c.pressed.size())) {
            return c.start.clone();
        }
        if (!OLD && c.grab != null && start <= 2) {
            boolean alongX = c.plan.contact(c.plan.size() - 1).ladder.normalX == 0;
            double toGoal = alongX ? goalX - c.trail[c.ticks][0] : goalZ - c.trail[c.ticks][1];
            double wish = LEAN * (start == 1 ? 1.0 : -1.0) * (toGoal < 0.0 ? -1.0 : 1.0);
            return descent.lean(c.plan, c.start, alongX ? wish : 0.0, alongX ? 0.0 : wish);
        }
        if (!OLD && c.held != null && c.grab == null && start == 1) {
            double[] other = follow(c, pressing(c), FOLLOW_WIDTH, FOLLOW_TURNS);
            if (other != null) {
                return other;
            }
        }
        if (!OLD && c.held == null && c.grab == null && c.closeAtLast()) {
            double[] other = patient(c);
            if (other != null) {
                return other;
            }
        }
        double[] near = start >= PLAIN_STARTS && start % 2 != 0 ? c.nearestHeadings(rollout.eased) : null;
        Random random = new Random(start * (near == null ? 31L : 77L));
        if (near != null) {
            double size = NEAR_NOISE[random.nextInt(NEAR_NOISE.length)];
            int from = random.nextInt(c.ticks);
            int to = Math.min(c.ticks, from + 1 + random.nextInt(c.ticks));
            WindowSearch.disturb(near, from, to, 0.6, size, random);
            return near;
        }
        double[] headings = leaning(c, start).clone();
        if (start > 1) {
            WindowSearch.disturb(headings, 0, c.ticks, 0.8, START_NOISE, random);
        }
        headings = OLD || (c.grab != null || c.held != null) && c.miss < NEAR ? descent.relax(c.plan, headings, RELAX_ROUNDS) : descent.relaxRoughly(c.plan, headings);
        if (headings != null && descent.relaxedMiss <= SCREEN && (start % 2 != 0 || start == 4) && ease(random)) {
            headings = OLD || (c.grab != null || c.held != null) && c.miss < NEAR ? descent.relax(c.plan, headings, RELAX_ROUNDS) : descent.relaxRoughly(c.plan, headings);
        }
        return headings == null || descent.relaxedMiss > SCREEN ? null : headings;
    }

    private boolean ease(Random random) {
        double least = 0.25 + 0.5 * random.nextDouble();
        boolean any = false;
        for (int t = 0; t < rollout.length; t++) {
            boolean leaps = (rollout.keys[t] & FastMovement.JUMP) != 0;
            double share = descent.shares[t];
            rollout.eased[t] = share < (leaps ? 0.4 * least : least) ? WindowRollout.RELEASED
                    : leaps && share < 0.4 + 0.5 * least || WALKS && !leaps && share < STROLL && rollout.states[t].onGround ? WindowRollout.SIDEWAYS : 0;
            any |= rollout.eased[t] != 0;
        }
        return any;
    }

    private double[] along(PlanCandidate c) {
        int n = c.ticks;
        double[] headings = new double[WindowRollout.MAX_TICKS];
        for (int t = 0; t < n; t++) {
            double[] a = c.trail[Math.max(0, t - 1)];
            double[] b = c.trail[Math.min(n, t + LOOK_AHEAD)];
            boolean still = Far.of(b[0] - a[0], b[1] - a[1]) < STANDSTILL;
            headings[t] = still && t > 0 ? headings[t - 1] : Angles.deg(Math.atan2(a[0] - b[0], b[1] - a[1]));
        }
        Arrays.fill(headings, n, headings.length, headings[n - 1]);
        return headings;
    }

    private double[] chase(PlanCandidate c, double[] first) {
        int n = c.ticks;
        double[] headings = first;
        double off = distance(c, headings);
        if (off == FAILED) {
            return null;
        }
        double damping = 1.0e-2;
        for (int round = 0; round < CHASE_ROUNDS; round++) {
            rollout.chain(rows.gates, descent.chain);
            for (int t = 1; t <= n; t++) {
                trail.missX[t] = rollout.states[t].posX - c.trail[t][0];
                trail.missZ[t] = rollout.states[t].posZ - c.trail[t][1];
            }
            boolean gained = false;
            for (int attempt = 0; attempt < CHASE_TRIES && !gained; attempt++) {
                double[] step = trail.step(n, damping);
                double[] next = headings.clone();
                for (int j = 0; j < n; j++) {
                    next[j] += Angles.deg(Math.max(-CHASE_TURN, Math.min(CHASE_TURN, step[j])));
                }
                double now = distance(c, next);
                if (now < off * CHASE_GAIN) {
                    off = now;
                    headings = next;
                    damping = Math.max(1.0e-5, damping * 0.3);
                    gained = true;
                } else {
                    damping *= 6.0;
                }
            }
            if (!gained) {
                break;
            }
        }
        return headings;
    }

    private double distance(PlanCandidate c, double[] headings) {
        if (!descent.play(c.plan, headings) || rollout.length != c.ticks) {
            return FAILED;
        }
        double sum = 0.0;
        for (int t = 1; t <= c.ticks; t++) {
            double dx = c.trail[t][0] - rollout.states[t].posX;
            double dz = c.trail[t][1] - rollout.states[t].posZ;
            sum += dx * dx + dz * dz;
        }
        return sum;
    }
}

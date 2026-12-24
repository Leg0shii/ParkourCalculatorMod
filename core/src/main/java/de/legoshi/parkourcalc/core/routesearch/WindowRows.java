package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class WindowRows {

    private static final int LEFT = 0;
    private static final int CLIMBS = 1;
    private static final int FREE = 2;
    private static final boolean BOUNDED = !"false".equals(System.getProperty("pkc.plan.boundedRows"));
    private static final int CAPACITY = 4000;
    private static final int OBSTACLES = 400;
    private static final int CANDIDATES = 300;
    private static final int AROUNDS = 4096;
    private static final boolean BESIDE_CLIMB = !"false".equals(System.getProperty("pkc.plan.besideClimb"));
    private static final double CLOSE_BY = 0.6;
    private static final double REACH = 1.5;
    private static final double RELEVANT = 1.0;
    private static final double FAR = 1.0e9;
    private static final double EDGE = 1.0e-8;
    private static final double PRESSED = 1.0e-5;
    private static final double HAIR = 1.0e-9;
    private static final double STUCK = 1.0e-10;
    private static final boolean STEP_CORNERS = !"false".equals(System.getProperty("pkc.plan.stepCorners"));
    private static final boolean ROOF_CORNERS = !"false".equals(System.getProperty("pkc.plan.roofCorners"));
    private static final boolean TOUCH_BLOCKS = !"false".equals(System.getProperty("pkc.plan.touchBlocks"));
    private static final boolean STUCK_ROWS = !"false".equals(System.getProperty("pkc.plan.stuckRows"));
    private static final boolean ASIDE = !"false".equals(System.getProperty("pkc.plan.aside"));
    private static final double CLEAR = 1.0e-3;
    private static final double GROUND_DRAG = 0.546;
    private static final double AIR_DRAG = 0.91;
    private static final double GATE_SPEED = 0.00525;
    static final double REST_SPEED = 0.0049;
    private static final boolean LOST_JUMPS = !"false".equals(System.getProperty("pkc.plan.lostJumps"));
    private static final boolean KNOCKS = !"false".equals(System.getProperty("pkc.route.knocks"));
    private static final double STEP = 0.6;
    private static final double UNREACHABLE = 3.0;
    static final double AHEAD = 6.5;
    private static final boolean STEPS = !"false".equals(System.getProperty("pkc.whole.steps"));
    private static final boolean LIDS = !"false".equals(System.getProperty("pkc.whole.lids"));
    private static final double EDGE_STEP_INSET = 0.01;
    private static final boolean STEPS_FREE = !"false".equals(System.getProperty("pkc.plan.stepsFree"));
    private static final double STEPS_NEAR = Double.parseDouble(System.getProperty("pkc.plan.stepsNear", "0.045"));
    private static final boolean STEPS_FARTHEST = !"false".equals(System.getProperty("pkc.plan.stepsFarthest"));

    static final class Gate {
        final int tick;
        final boolean alongX;
        final int sign;

        Gate(int tick, boolean alongX, int sign) {
            this.tick = tick;
            this.alongX = alongX;
            this.sign = sign;
        }

        boolean sameAxis(Gate o) {
            return tick == o.tick && alongX == o.alongX;
        }
    }

    private static final boolean WALLS_TO_LADDER = !"false".equals(System.getProperty("pkc.window.wallsToLadder"));

    static final class Target {
        final List<double[]> rects = new ArrayList<double[]>();
        double[] motion;

        Target(double[] rect) {
            rects.add(rect);
        }
    }

    final List<Gate> gates = new ArrayList<Gate>();
    double rest = REST_SPEED;
    double margin;
    boolean stepsFromEdge;
    boolean anyMotion;
    boolean wallsAfterClimb;
    boolean asideLater;
    int until = Integer.MAX_VALUE;
    final Set<Integer> grabs = new HashSet<Integer>();
    int offset;
    int count;
    final double[] value = new double[CAPACITY];
    final int[] tick = new int[CAPACITY];
    final double[] normalX = new double[CAPACITY];
    final double[] normalZ = new double[CAPACITY];
    final double[] lead = new double[CAPACITY];
    final boolean[] drifts = new boolean[CAPACITY];
    double[] ahead;
    final WindowSides sides = new WindowSides();
    PlanWholeSides chosen;
    double reached;

    private final WindowScene scene;
    private final WindowRollout rollout;
    private final Target target;
    private final double[] ownObstacles = new double[4 * OBSTACLES];
    private final boolean[] ownAtFeet = new boolean[OBSTACLES];
    private double[] obstacles = ownObstacles;
    private boolean[] atFeet = ownAtFeet;
    private int obstacleCount;
    private final Nearby[] nearby = new Nearby[WindowRollout.MAX_TICKS + 1];
    private final double[] xs = new double[2 * OBSTACLES + CANDIDATES + 8];
    private final double[] zs = new double[2 * OBSTACLES + CANDIDATES + 8];
    private int countX;
    private int countZ;
    private double aroundX;
    private double aroundZ;
    private double reach;
    private final double[] supported = new double[CANDIDATES];
    private final double[] wanted = new double[CANDIDATES];
    private final double[] beside = new double[2 * OBSTACLES];
    private final double[] box = new double[4];
    private final Around[] arounds = new Around[AROUNDS];
    private long seen;
    private List<double[]> footing;
    private double sunk;
    private boolean steady;
    private final boolean[] measured = new boolean[WindowRollout.MAX_TICKS + 1];
    private final boolean[] gathered = new boolean[WindowRollout.MAX_TICKS + 1];
    private final Beside[] besides = new Beside[WindowRollout.MAX_TICKS + 1];
    private final byte[] lost = new byte[WindowRollout.MAX_TICKS + 1];
    private final double[] sunkAt = new double[WindowRollout.MAX_TICKS + 1];
    private final double[] lows = new double[WindowRollout.MAX_TICKS + 1];
    private final double[] highs = new double[WindowRollout.MAX_TICKS + 1];
    private double lowest;
    private double highest;
    private double nearX;
    private double nearZ;
    private final int[] upTo = new int[WindowRollout.MAX_TICKS + 2];
    private int keptBase = -1;
    private int keptLength;
    private int keptTicks;

    WindowRows(WindowScene scene, WindowRollout rollout, Target target) {
        this.scene = scene;
        this.rollout = rollout;
        this.target = target;
    }

    double cost() {
        return adds(0.0, 0);
    }

    private double adds(double sum, int from) {
        for (int i = from; i < count; i++) {
            if (value[i] > 0.0) {
                sum += value[i] * value[i];
            }
        }
        return sum;
    }

    double worst() {
        double most = 0.0;
        for (int i = 0; i < count; i++) {
            most = Math.max(most, value[i] - margin);
        }
        return most;
    }

    int cornered() {
        for (int i = 0; i < count; i++) {
            for (int j = i + 1; j < count && value[i] > margin; j++) {
                if (value[j] > margin && tick[j] == tick[i] && Math.abs(normalX[i] * normalX[j] + normalZ[i] * normalZ[j]) < 0.5) {
                    return tick[i];
                }
            }
        }
        return 0;
    }

    double gainX(int row, int thrust) {
        int t = tick[row];
        double gain = rollout.gainX[t][thrust] - lead[row] * rollout.gainX[t - 1][thrust];
        return normalX[row] * gain;
    }

    double gainZ(int row, int thrust) {
        int t = tick[row];
        double gain = rollout.gainZ[t][thrust] - lead[row] * rollout.gainZ[t - 1][thrust];
        return normalZ[row] * gain;
    }

    double turnGain(int row, int thrust) {
        return gainZ(row, thrust) * rollout.thrustX[thrust] - gainX(row, thrust) * rollout.thrustZ[thrust];
    }

    void collect(WindowPlan plan) {
        collectBase();
        keptBase = count;
        keptLength = rollout.length;
        int most = Math.min(until, rollout.length);
        for (int t = 1; t <= most; t++) {
            collectTick(plan, t);
            upTo[t] = count;
        }
        keptTicks = most;
        rollout.fresh = Integer.MAX_VALUE;
    }

    double collectUnder(WindowPlan plan, double limit) {
        if (!BOUNDED || chosen != null || sides.passed != null) {
            collect(plan);
            return cost();
        }
        collectBase();
        int from = count == keptBase && rollout.length == keptLength ? Math.max(0, Math.min(keptTicks, rollout.fresh - 2)) : 0;
        keptBase = count;
        keptLength = rollout.length;
        keptTicks = from;
        rollout.fresh = Integer.MAX_VALUE;
        count = from == 0 ? count : upTo[from];
        double sum = adds(0.0, 0);
        int most = Math.min(until, rollout.length);
        for (int t = from + 1; t <= most && sum <= limit; t++) {
            int before = count;
            collectTick(plan, t);
            upTo[t] = count;
            keptTicks = t;
            sum = adds(sum, before);
        }
        return sum;
    }

    private void collectBase() {
        count = 0;
        for (int i = 0; i < gates.size(); i++) {
            Gate g = gates.get(i);
            if (g.tick >= 1 && g.tick < Math.min(rollout.length, until)) {
                if (g.sign == 0) {
                    addMotion(g.tick, g.alongX, 1, -rest);
                    addMotion(g.tick, g.alongX, -1, -rest);
                } else {
                    addMotion(g.tick, g.alongX, -g.sign, GATE_SPEED);
                }
            }
        }
        if (target.motion != null && !anyMotion && until >= rollout.length) {
            int end = rollout.length;
            addMotion(end, true, -1, target.motion[0]);
            addMotion(end, true, 1, -target.motion[1]);
            addMotion(end, false, -1, target.motion[2]);
            addMotion(end, false, 1, -target.motion[3]);
        }
        if (ahead != null) {
            getAhead(rollout.length);
        }
    }

    boolean xFirst() {
        return !scene.at(0).rules().longAxisFirst;
    }

    FastPlayer before(int t) {
        return rollout.states[t - 1];
    }

    private void getAhead(int t) {
        FastPlayer p = rollout.states[t];
        FastPlayer before = rollout.states[t - 1];
        double part = (ahead.length > 3 ? ahead[3] : AHEAD) * PlanPool.DRAG;
        reached = ahead[0] * (p.posX + part * (p.posX - before.posX)) + ahead[1] * (p.posZ + part * (p.posZ - before.posZ));
        add(t, -ahead[0], -ahead[1], (ahead[2] - reached) / (1.0 + part));
        lead[count - 1] = part / (1.0 + part);
    }

    private void addMotion(int t, boolean alongX, int normal, double bound) {
        FastPlayer a = rollout.states[t - 1];
        FastPlayer b = rollout.states[t];
        double drag = a.onGround ? GROUND_DRAG : AIR_DRAG;
        double moved = alongX ? b.posX - a.posX : b.posZ - a.posZ;
        add(t, alongX ? normal : 0, alongX ? 0 : normal, bound / drag + normal * moved - margin);
        lead[count - 1] = 1.0;
    }

    void add(int t, double nx, double nz, double violation) {
        if (count >= CAPACITY) {
            return;
        }
        lead[count] = 0.0;
        drifts[count] = false;
        tick[count] = t;
        normalX[count] = nx;
        normalZ[count] = nz;
        value[count] = violation + margin;
        count++;
    }

    private void keepOut(List<double[]> rects) {
        if (rects == null || rects.isEmpty()) {
            return;
        }
        own();
        for (int i = 0; i < rects.size(); i++) {
            double[] rect = rects.get(i);
            obstacle(rect, false);
        }
    }

    private static boolean staysDry(WindowContact contact) {
        return !contact.climbedTo && contact.ladder == null;
    }

    private void collectTick(WindowPlan plan, int t) {
        RunGroup.check();
        boolean end = t == rollout.length;
        boolean stepped = rollout.stepsTo[t - 1] >= 0;
        collectHop(t, end);
        boolean stands = !end && (rollout.standsOn[t] >= 0 || rollout.landsLowOn[t] >= 0);
        boolean bumps = !end && rollout.bumpsUnder[t] >= 0;
        int climb = end ? WindowRollout.NONE : rollout.climbsTo[t];
        int climbBefore = rollout.climbsTo[t - 1];
        boolean climbing = climb >= 0 || climbBefore >= 0;
        boolean lost = !end && !stepped && losesJump(t - 1);
        List<double[]> foreign = end || rollout.gripsOn[t] < 0 ? null : plan.contact(rollout.gripsOn[t]).foreign;
        List<double[]> webs = end ? Collections.<double[]>emptyList() : PlanWebs.around(scene.at(offset + t), rollout.states[t], !climbing && staysDry(plan.contact(rollout.heads[t])) && !PlanMovesPlunges.wet(plan.contact(rollout.heads[t]), t));
        if (!end && !stands && !climbing) {
            webs = PlanMovesPast.rungs(scene.at(offset + t), rollout.states[t], plan.contact(rollout.heads[t]), t, webs);
        }
        boolean brushes = PlanMovesPast.stays(end ? null : plan.contact(rollout.heads[t]), t);
        if (rollout.realWalls && !brushes && !end && !stands && !bumps && !stepped && !climbing && !lost && rollout.hops[t - 1] == null && foreign == null && webs.isEmpty()) {
            return;
        }
        WindowContact flown = climbing ? plan.contact(climb >= 0 ? climb : climbBefore) : null;
        boolean swims = climbing && rollout.whole != null && PlanWholeWorlds.swims(flown);
        if (swims && !end && rollout.unpressed[t - 1]) {
            kicksOff(flown, t);
            return;
        }
        if (climbing && !end) {
            onRungs(flown, swims, t);
        }
        if (climbing) {
            int after = leavesRungs(plan, flown, swims, climb, end, stands, t);
            if (after == LEFT) {
                return;
            }
            climbing = after == CLIMBS;
        }
        List<double[]> support = supports(plan, end, stepped, t);
        List<double[]> region = regions(plan, flown, end, stepped, bumps, swims, brushes, t);
        FastPlayer p = rollout.states[t];
        obstacles = ownObstacles;
        atFeet = ownAtFeet;
        obstacleCount = 0;
        sunk = !end && rollout.landsLowOn[t] >= 0 ? plan.contact(rollout.landsLowOn[t]).lower.height : Double.MAX_VALUE;
        boolean shut = !end && region != null && p.collidedHorizontally && !inside(region, p.posX, p.posZ, 0.0);
        if ((!rollout.realWalls || stepped || shut) && !climbing || climbing && stands) {
            gatherObstacles(p, t, end);
            if (chosen != null) {
                chosen.asked[t] = true;
            }
            if (flown != null) {
                besideWater(flown, climb, swims, end, t);
            }
        }
        if (!end && obstacleCount == 0 && ducks(t)) {
            gatherObstacles(p, t, false);
            if (rollout.realWalls) {
                keepAbove();
            }
        }
        keepOut(foreign);
        keepOut(webs);
        int gatheredCount = obstacleCount;
        if (chosen != null && support != null) {
            support = chosen.stands(t, rollout.states[t], chosen.standing(t, support, obstacles, obstacleCount, obstacles != ownObstacles), margin + EDGE, STEPS && mayStep(plan, stepped, t));
        }
        if (LIDS && chosen != null && !end && bumps && support == null && region != null && region.size() > 1) {
            chosen.asked[t] = true;
            region = chosen.stands(t, rollout.states[t], region, margin + EDGE);
        }
        obstacleCount = chosen != null && chosen.open ? 0 : obstacleCount;
        double regionInset = margin + (end ? 0.0 : EDGE);
        nearX = p.posX;
        nearZ = p.posZ;
        boolean behindWalls = !end && !stepped && (support != null && (climbing || rollout.realWalls) || lost && rollout.realWalls) && besideWalls(support, region, regionInset, p, t);
        if (!behindWalls && !allowed(support, region, regionInset, nearX, nearZ) && !alongSide(support, region, regionInset, p, end)
                && !nearest(support, region, regionInset, p.posX, p.posZ)) {
            add(t, 1, 0, UNREACHABLE);
            return;
        }
        boolean knocked = !end && knocked(plan, t);
        if ((lost || knocked) && obstacleCount == 0) {
            gatherObstacles(p, t, false);
            if (rollout.realWalls) {
                keepAbove();
            }
        }
        obstacleCount = chosen != null && chosen.open ? gatheredCount : obstacleCount;
        footing = rollout.standsOn[t - 1] >= 0 ? plan.contact(rollout.standsOn[t - 1]).rects : null;
        if (sides.passed != null) {
            own();
            obstacleCount = sides.without(obstacles, atFeet, obstacleCount, p, rollout.stop != null, t);
            keepOut(foreign);
            keepOut(webs);
        }
        int before = count;
        boolean hops = rollout.hops[t - 1] != null;
        addBox(t, p, support, region, end ? 0.0 : EDGE, stepped || hops, hops ? underRoof(t) : STEP_CORNERS || !stepped);
        if (swims && t <= flown.release && (chosen == null || !chosen.open)) {
            pressing(flown.kicked, p, before);
        }
    }

    private void onRungs(WindowContact flown, boolean swims, int t) {
        if (rollout.unpressed[t - 1]) {
            FastPlayer p = rollout.states[t];
            PlanLadder wall = flown.kicked != null ? flown.kicked : flown.faceAt(t);
            double left = wall.normalX != 0 ? wall.normalX * (wall.wall - p.posX) : wall.normalZ * (wall.wall - p.posZ);
            add(t, -wall.normalX, -wall.normalZ, left + PRESSED);
        }
        if (WindowRollout.LEANS && !swims && flown.climbedTo && flown.kicked != null && t <= flown.release) {
            leans(flown, t);
        }
        if (flown.beside != null && flown.climbedTo && (t == flown.turn || t == flown.thenTurn || t == flown.release && t > flown.turn)) {
            FastPlayer p = rollout.states[t];
            PlanLadder face = flown.faceAt(t);
            double left = face.normalX != 0 ? face.normalX * (face.wall - p.posX) : face.normalZ * (face.wall - p.posZ);
            add(t, -face.normalX, -face.normalZ, left + HAIR);
        }
        if (rollout.runs() && flown.climbedTo && flown.grip != null && flown.slack >= 0 && t == flown.slack + 1) {
            backOn(flown.faceAt(t), t);
        }
        if (BESIDE_CLIMB && flown.climbedTo && flown.grip != null && t <= flown.release) {
            besideClimb(flown, t);
        }
        if (flown.climbedTo && flown.grip != null && (flown.endsAtGrab || BESIDE_CLIMB) && t <= flown.release) {
            stayOn(BESIDE_CLIMB ? flown.faceAt(t) : flown.grip, t, t > flown.slipAt && t <= flown.slipTo);
            if (t == flown.slipTo && PlanMovesSlips.rounds(flown)) {
                FastPlayer p = rollout.states[t];
                PlanLadder next = flown.beside;
                add(t, next.normalX, next.normalZ, next.normalX != 0 ? next.normalX * (p.posX - next.wall) : next.normalZ * (p.posZ - next.wall));
            }
        }
    }

    private int leavesRungs(WindowPlan plan, WindowContact flown, boolean swims, int climb, boolean end, boolean stands, int t) {
        boolean climbing = true;
        if (swims) {
            if (end && flown.endsAtGrab) {
                collectHang(flown.ladder, t, true);
                return LEFT;
            }
            climbing = false;
        } else if (flown.grabsBare() || flown.climbedTo && flown.endsAtGrab) {
            boolean floats = !end && flown.ladder.wet() && (!flown.climbedTo || t > flown.release + 1);
            if (!floats) {
                collectHang(flown.ladder, t, end);
            }
            if (end || flown.climbedTo && !floats && (!WALLS_TO_LADDER || t <= flown.release)) {
                return LEFT;
            }
            climbing = false;
        } else if ((wallsAfterClimb && flown.climbedTo && flown.grip != null || rollout.whole != null && rollout.whole.covers(flown)) && t > flown.release) {
            climbing = false;
        } else if (flown.climbedTo) {
            boolean leaves = !end && !stands && climb < 0 && rollout.states[t].onGround;
            if (!end && !stands && !leaves) {
                return LEFT;
            }
            climbing = !leaves;
        } else {
            collectClimb(flown.ladder, t, climb >= 0 || end);
            if (!end && !stands) {
                return LEFT;
            }
        }
        return climbing ? CLIMBS : FREE;
    }

    private List<double[]> supports(WindowPlan plan, boolean end, boolean stepped, int t) {
        List<double[]> support = null;
        if (!end && rollout.landsLowOn[t] >= 0) {
            support = plan.contact(rollout.landsLowOn[t]).lower.rects;
        } else if (!end && rollout.standsOn[t] >= 0) {
            support = plan.contact(rollout.standsOn[t]).rects;
        } else if (stepped) {
            support = plan.contact(rollout.stepsTo[t - 1]).rects;
        }
        if (stepsFromEdge && support != null && !end && !stepped && rollout.standsOn[t] >= 0 && stepsBack(plan, support, t)) {
            support = null;
        }
        if (plan.over != 0L && !end && !stepped) {
            support = PlanMovesOver.at(plan, t) && rollout.standsOn[t] >= 0 ? null : support == null ? PlanMovesOver.back(plan, rollout, t) : support;
        }
        return support;
    }

    private List<double[]> regions(WindowPlan plan, WindowContact flown, boolean end, boolean stepped, boolean bumps, boolean swims, boolean brushes, int t) {
        List<double[]> region = end ? target.rects : bumps ? plan.contact(rollout.bumpsUnder[t]).ceiling == null ? null
                : plan.contact(rollout.bumpsUnder[t]).ceiling.rects : null;
        if (!end && flown != null && (flown.climbedTo || flown.ladder.wet()) && flown.endsAtGrab && t >= flown.ladder.since) {
            region = Collections.singletonList(flown.ladder.cell);
        }
        if (swims && !end && t < flown.release) {
            region = Collections.singletonList(flown.kicked.column());
        }
        if (brushes && region == null) {
            region = Collections.singletonList(plan.contact(rollout.heads[t]).rung);
        }
        if (region == null && rollout.hops[t - 1] != null) {
            region = ducksPast(t) == null ? rollout.hops[t - 1].roof : null;
        }
        boolean backOn = t == 1 && !stepped && region == null && rollout.standsOn[0] >= 0 && rollout.states[0].onGround
                && !inside(plan.contact(rollout.standsOn[0]).rects, rollout.states[0].posX, rollout.states[0].posZ, 0.0);
        if (backOn) {
            region = plan.contact(rollout.standsOn[0]).rects;
        }
        if (!end && region == null && bounced(plan, t)) {
            region = plan.contact(rollout.standsOn[t - 1]).bounces;
        }
        return region;
    }

    private void besideWater(WindowContact flown, int climb, boolean swims, boolean end, int t) {
        FastPlayer p = rollout.states[t];
        if (!end && flown.ladder != null && flown.ladder.wet() && t < flown.ladder.since && flown.ladder.water.spans(p.posY)) {
            own();
            obstacle(flown.ladder.cell, false);
        }
        if (swims && !end && t >= flown.release && flown.kicked.floods(p.posY)) {
            own();
            obstacle(flown.kicked.column(), false);
        }
        if (chosen != null && !end && climb >= 0 && (beforeLadder(flown, t) || swims && outsideLadder(flown, t))) {
            own();
            obstacle(flown.ladder.cell, false);
        }
    }

    private void pressing(PlanLadder wall, FastPlayer p, int from) {
        if (Math.abs(wall.normalX != 0 ? p.posX - wall.wall : p.posZ - wall.wall) > STUCK) {
            return;
        }
        for (int k = from; k < count; k++) {
            if (normalX[k] == wall.normalX && normalZ[k] == wall.normalZ && value[k] <= 2.0 * margin) {
                value[k] = 0.0;
            }
        }
    }

    private boolean beforeLadder(WindowContact flown, int t) {
        if (!flown.grabsBare() || flown.ladder.wet() || (rollout.states[t + 1].medium & Movement189.MEDIUM_LADDER) != 0) {
            return false;
        }
        return besideRungs(flown, t);
    }

    private boolean outsideLadder(WindowContact flown, int t) {
        return flown.catchesDry() && t >= flown.release && t < flown.ladder.since && besideRungs(flown, t);
    }

    private boolean besideRungs(WindowContact flown, int t) {
        int feet = WindowScene.floor(rollout.states[t].posY);
        return feet >= flown.ladder.plan.low && feet <= flown.ladder.plan.high;
    }

    private boolean bounced(WindowPlan plan, int t) {
        return rollout.standsOn[t - 1] >= 0 && !rollout.states[t - 1].onGround && !plan.contact(rollout.standsOn[t - 1]).bounces.isEmpty();
    }

    private boolean mayStep(WindowPlan plan, boolean stepped, int t) {
        return stepsFromEdge && !stepped && t > 1 && t + 1 < rollout.length && rollout.standsOn[t] >= 0 && rollout.standsOn[t] == rollout.standsOn[t + 1] && rollout.standsOn[t] == rollout.standsOn[t - 1]
                && plan.contact(rollout.standsOn[t]).rects.size() > 1;
    }

    private boolean offBefore(WindowPlan plan, int t) {
        if (t < 2 || rollout.standsOn[t - 1] < 0 || rollout.stepsTo[t - 2] >= 0) {
            return false;
        }
        FastPlayer p = rollout.states[t - 1];
        double before = PlanMovesOver.past(plan.contact(rollout.standsOn[t - 1]).rects, p.posX, p.posZ);
        return before > -EDGE && (!STEPS_FARTHEST || before >= beyond(plan, t));
    }

    private double beyond(WindowPlan plan, int t) {
        return PlanMovesOver.past(plan.contact(rollout.standsOn[t]).rects, rollout.states[t].posX, rollout.states[t].posZ);
    }

    private boolean fartherNext(WindowPlan plan, int t) {
        return STEPS_FARTHEST && rollout.stepsTo[t] < 0 && t + 1 < rollout.length && rollout.standsOn[t + 1] >= 0 && beyond(plan, t + 1) > Math.max(-EDGE, beyond(plan, t));
    }

    private boolean stepsBack(WindowPlan plan, List<double[]> support, int t) {
        FastPlayer p = rollout.states[t];
        FastPlayer q = rollout.states[t + 1];
        WindowContact from = plan.contact(rollout.standsOn[t]);
        WindowContact to = rollout.stepsTo[t] >= 0 ? plan.contact(rollout.stepsTo[t]) : from;
        return !rollout.realWalls && p.onGround && !offBefore(plan, t) && !fartherNext(plan, t) && to.height - from.height <= PlanMovesHeights.STEP_FROM_EDGE
                && !inside(support, p.posX, p.posZ, margin + EDGE) && inside(to.rects, q.posX, q.posZ, STEPS_FREE && heldNext(t) ? -STEPS_NEAR : EDGE_STEP_INSET);
    }

    private boolean heldNext(int t) {
        return rollout.stepsTo[t] >= 0 || t + 1 < rollout.length && rollout.standsOn[t + 1] >= 0;
    }

    private void collectHang(WindowContact.Ladder ladder, int t, boolean end) {
        FastPlayer p = rollout.states[t];
        if (!end && (t < ladder.since || !ladder.wet() && ladder.since == 0 && (rollout.states[t + 1].medium & Movement189.MEDIUM_LADDER) == 0)) {
            return;
        }
        double[] cell = end ? ladder.touch() : ladder.cell;
        boolean narrow = end && ladder.plan != null && ladder.plan.narrow();
        if (narrow && ladder.normalX != 0) {
            add(t, 0, -1, ladder.cell[2] - p.posZ);
            add(t, 0, 1, p.posZ - ladder.cell[3]);
        }
        if (end && ladder.normalX != 0 && (ladder.wet() || narrow && t > 1)) {
            FastPlayer before = rollout.states[t - 1];
            add(t - 1, 0, -1, cell[2] - before.posZ + HAIR);
            add(t - 1, 0, 1, before.posZ - cell[3] + HAIR);
        } else if (!end || ladder.normalZ == 0) {
            add(t, 0, -1, cell[2] - p.posZ);
            add(t, 0, 1, p.posZ - cell[3]);
        }
        if (!end || ladder.normalX == 0) {
            add(t, -1, 0, cell[0] - p.posX);
            add(t, 1, 0, p.posX - cell[1]);
        }
        if (end) {
            double left = ladder.normalX != 0 ? ladder.normalX * (ladder.wall - p.posX) : ladder.normalZ * (ladder.wall - p.posZ);
            boolean pressed = rollout.realWalls && p.collidedHorizontally && Math.abs(left) < 1.0e-9;
            if (!pressed) {
                add(t, -ladder.normalX, -ladder.normalZ, left + HAIR);
            }
            if (t > 1) {
                FastPlayer before = rollout.states[t - 1];
                double past = ladder.normalX != 0 ? ladder.normalX * (before.posX - ladder.wall) : ladder.normalZ * (before.posZ - ladder.wall);
                add(t - 1, ladder.normalX, ladder.normalZ, past - margin - HAIR);
            }
            if (ladder.dry != null) {
                stayDry(ladder.dry, ladder.normalX == 0, t);
            }
            if (TOUCH_BLOCKS && !ladder.wet() && (ladder.normalX == 0 || t > 1)) {
                reaches(ladder, cell, t);
            }
        }
    }

    private void reaches(WindowContact.Ladder ladder, double[] cell, int t) {
        FastPlayer p = rollout.states[t];
        boolean alongX = ladder.normalX == 0;
        int across = alongX ? 2 : 0;
        int along = 2 - across;
        int asked = alongX ? t : t - 1;
        double at = alongX ? p.posX : rollout.states[asked].posZ;
        double x = alongX ? p.posX : ladder.wall;
        double z = alongX ? ladder.wall : at;
        Around around = around(scene.at(offset + Math.min(t, rollout.length - 1)), WindowScene.floor(x - REACH), WindowScene.floor(x + REACH),
                WindowScene.floor(z - REACH), WindowScene.floor(z + REACH), WindowScene.floor(p.posY) - 1, WindowScene.floor(p.posY + WindowScene.BODY));
        for (int k = 0; k < around.count; k++) {
            double[] rects = around.rects;
            int r = 4 * k;
            boolean meets = around.bottom[k] < p.posY + WindowScene.BODY - 1.0e-6 && around.top[k] > p.posY + 1.0e-6;
            if (!meets || ladder.wall <= rects[r + across] + HAIR || ladder.wall >= rects[r + across + 1] - HAIR) {
                continue;
            }
            double low = at - rects[r + along];
            double high = rects[r + along + 1] - at;
            boolean below = rects[r + along] > cell[along];
            boolean above = rects[r + along + 1] < cell[along + 1];
            int side = below == above ? low < high ? 1 : -1 : below ? 1 : -1;
            double inside = side > 0 ? low : high;
            if (inside > -RELEVANT) {
                add(asked, alongX ? side : 0, alongX ? 0 : side, inside + HAIR);
            }
        }
    }

    void lids(PlanLadder wall, int t, double rises) {
        FastPlayer p = rollout.states[t];
        boolean alongX = wall.normalX == 0;
        int across = alongX ? 2 : 0;
        int along = 2 - across;
        double x = p.posX;
        double z = p.posZ;
        double at = alongX ? x : z;
        double head = p.posY + WindowScene.BODY - 1.0e-6;
        Around around = around(scene.at(offset + Math.min(t, rollout.length - 1)), WindowScene.floor(x - REACH), WindowScene.floor(x + REACH),
                WindowScene.floor(z - REACH), WindowScene.floor(z + REACH), WindowScene.floor(p.posY) - 1, WindowScene.floor(rises + WindowScene.BODY));
        for (int k = 0; k < around.count; k++) {
            double[] rects = around.rects;
            int r = 4 * k;
            boolean above = around.bottom[k] >= head && around.bottom[k] < rises + WindowScene.BODY - 1.0e-6;
            if (!above || wall.wall <= rects[r + across] + HAIR || wall.wall >= rects[r + across + 1] - HAIR) {
                continue;
            }
            double low = at - rects[r + along];
            double high = rects[r + along + 1] - at;
            int side = low < high ? 1 : -1;
            add(t, alongX ? side : 0, alongX ? 0 : side, Math.min(low, high));
        }
    }

    private void kicksOff(WindowContact flown, int t) {
        PlanLadder wall = flown.kicked;
        FastPlayer p = rollout.states[t];
        lids(wall, t, rollout.states[t + 1].posY);
        boolean alongX = wall.normalX == 0;
        double[] whole = wall.wholeAt(p.posY);
        double[] dry = wall.dryFor(p.posY, p.posY - rollout.states[t - 1].posY);
        if (dry != null) {
            stayDry(dry, alongX, t);
        }
        stayWet(flown, alongX, t);
        int beside = alongX ? t : t - 1;
        double at = alongX ? p.posX : rollout.states[beside].posZ;
        double left = alongX ? wall.normalZ * (wall.wall - p.posZ) : wall.normalX * (wall.wall - p.posX);
        if (left > STUCK || chosen != null && chosen.open) {
            add(t, -wall.normalX, -wall.normalZ, left + PRESSED);
        }
        if (beside == 0) {
            return;
        }
        add(beside, alongX ? -1 : 0, alongX ? 0 : -1, whole[0] - at + HAIR);
        add(beside, alongX ? 1 : 0, alongX ? 0 : 1, at - whole[1] + HAIR);
    }

    private void backOn(PlanLadder face, int t) {
        FastPlayer p = rollout.states[t];
        double off = face.normalX != 0 ? face.normalX * (face.wall - p.posX) : face.normalZ * (face.wall - p.posZ);
        add(t, -face.normalX, -face.normalZ, off - p.jumpMovementFactor + margin);
    }

    private void leans(WindowContact flown, int t) {
        PlanLadder wall = flown.kicked;
        FastPlayer p = rollout.states[t];
        boolean alongX = wall.normalX == 0;
        double[] dry = flown.kicks[t - 1] ? wall.dryFor(p.posY, p.posY - rollout.states[t - 1].posY) : null;
        if (dry != null) {
            stayDry(dry, alongX, t);
        }
        stayWet(flown, alongX, t);
    }

    private void stayWet(WindowContact flown, boolean alongX, int t) {
        if (t < flown.release) {
            FastPlayer p = rollout.states[t];
            double[] wet = flown.kicked.column();
            double at = alongX ? p.posX : p.posZ;
            add(t, alongX ? -1 : 0, alongX ? 0 : -1, wet[alongX ? 0 : 2] - at + HAIR);
            add(t, alongX ? 1 : 0, alongX ? 0 : 1, at - wet[alongX ? 1 : 3] + HAIR);
        }
    }

    private void besideClimb(WindowContact flown, int t) {
        FastPlayer p = rollout.states[t];
        PlanLadder face = flown.faceAt(t);
        for (PlanLadder side : flown.sides) {
            if ((side.normalX != 0) != (face.normalX != 0) && side.touches(p.posY) && PlanMovesCorners.bars(side, face, p) && !PlanMovesCorners.beyond(side, flown.sides, p, p.posY)) {
                add(t, side.normalX, side.normalZ, PlanMovesCorners.into(side, p) - margin);
            }
        }
    }

    private void stayOn(PlanLadder grip, int t, boolean slips) {
        if (PlanMovesCorners.pressesBefore(grip) && !slips) {
            within(grip.cell(), false, t);
            if (t > 1) {
                within(grip.tangent(), false, t - 1);
            }
            return;
        }
        within(slips ? grip.cell() : grip.tangent(), grip.normalX == 0, t);
    }

    private void within(double[] along, boolean alongX, int t) {
        FastPlayer p = rollout.states[t];
        double at = alongX ? p.posX : p.posZ;
        add(t, alongX ? -1 : 0, alongX ? 0 : -1, along[0] - at);
        add(t, alongX ? 1 : 0, alongX ? 0 : 1, at - along[1]);
    }

    private void stayDry(double[] dry, boolean alongX, int t) {
        FastPlayer p = rollout.states[t];
        FastPlayer before = rollout.states[t - 1];
        double next = alongX ? p.posX + PlanPool.DRAG * (p.posX - before.posX) : p.posZ + PlanPool.DRAG * (p.posZ - before.posZ);
        double low = next - (alongX ? dry[0] : dry[2]);
        double high = (alongX ? dry[1] : dry[3]) - next;
        int side = low < high ? 1 : -1;
        if (chosen == null || chosen.open || count >= CAPACITY) {
            add(t, alongX ? side : 0, alongX ? 0 : side, Math.min(low, high) + HAIR);
            drifts[count - 1] = true;
            return;
        }
        add(t, alongX ? side : 0, alongX ? 0 : side, (Math.min(low, high) + HAIR) / (1.0 + PlanPool.DRAG));
        lead[count - 1] = PlanPool.DRAG / (1.0 + PlanPool.DRAG);
    }

    private void collectClimb(WindowContact.Ladder ladder, int t, boolean climbs) {
        FastPlayer p = rollout.states[t];
        boolean entersNext = t < rollout.length && (rollout.states[t + 1].medium & Movement189.MEDIUM_LADDER) != 0;
        boolean holds = (p.medium & Movement189.MEDIUM_LADDER) != 0 && p.collidedHorizontally;
        if (entersNext || holds) {
            double[] cell = ladder.cell;
            if (cell[1] < FAR) {
                add(t, -1, 0, cell[0] - p.posX);
                add(t, 1, 0, p.posX - cell[1]);
            }
            if (cell[3] < FAR) {
                add(t, 0, -1, cell[2] - p.posZ);
                add(t, 0, 1, p.posZ - cell[3]);
            }
        }
        if (climbs && grabs.contains(t)) {
            double short0 = ladder.normalX != 0 ? ladder.normalX * (ladder.wall - p.posX) : ladder.normalZ * (ladder.wall - p.posZ);
            add(t, -ladder.normalX, -ladder.normalZ, short0 - margin - HAIR);
        }
    }

    private void collectHop(int t, boolean end) {
        FastPlayer p = rollout.states[t];
        PlanHop next = end ? null : rollout.hops[t];
        if (next != null && next.roof == null) {
            add(t, 0, -1, next.low - p.posZ + HAIR);
            add(t, 0, 1, p.posZ - next.high + HAIR);
        }
        PlanHop hop = rollout.hops[t - 1];
        double[] past = hop == null ? null : ducksPast(t);
        if (past != null) {
            double z = rollout.states[t - 1].posZ;
            add(t, -1, 0, past[0] - p.posX + HAIR);
            add(t, 1, 0, p.posX - past[1] + HAIR);
            if (t > 1) {
                add(t - 1, 0, -1, past[2] - z + HAIR);
                add(t - 1, 0, 1, z - past[3] + HAIR);
            }
        }
        if (hop != null && hop.roof == null) {
            add(t, -hop.sideX, 0, hop.sideX * (hop.face - p.posX) + HAIR);
            add(t, 0, -hop.sideZ, hop.sideZ * (hop.edge - p.posZ) + HAIR);
        }
    }

    private double[] ducksPast(int t) {
        return PlanMovesDucks.past(rollout.hops[t - 1].roof, rollout.states[t - 1], rollout.states[t]);
    }

    private boolean losesJump(int t) {
        if (steady && lost[t] != 0) {
            return lost[t] > 0;
        }
        boolean out = jumpLost(t);
        lost[t] = (byte) (!steady ? 0 : out ? 1 : -1);
        return out;
    }

    private boolean jumpLost(int t) {
        FastPlayer p = rollout.states[t];
        FastPlayer next = rollout.states[t + 1];
        return LOST_JUMPS && rollout.hops[t] == null && p.onGround && !next.onGround && next.collidedVertically && next.posY == p.posY && (rollout.keys[t] & FastMovement.JUMP) != 0;
    }

    private boolean ducks(int t) {
        return rollout.hops[t] != null && rollout.hops[t].roof != null;
    }

    private boolean knocked(WindowPlan plan, int t) {
        return KNOCKS && rollout.realWalls && rollout.bumpsUnder[t] >= 0 && plan.contact(rollout.bumpsUnder[t]).ceiling == null;
    }

    private void keepAbove() {
        own();
        own();
        int kept = 0;
        for (int i = 0; i < obstacleCount; i++) {
            if (!atFeet[i]) {
                System.arraycopy(obstacles, 4 * i, obstacles, 4 * kept, 4);
                atFeet[kept++] = true;
            }
        }
        obstacleCount = kept;
    }

    int within(WindowPlan plan, int t, double[] span, double[] out) {
        boolean end = t == rollout.length;
        FastPlayer p = rollout.states[t];
        heights(p, t, end, !end && rollout.landsLowOn[t] >= 0 ? plan.contact(rollout.landsLowOn[t]).lower.height : Double.MAX_VALUE);
        if (steady) {
            return beside(t, span, out);
        }
        double low = lowest;
        double high = highest;
        Around around = around(scene.at(offset + Math.min(t, rollout.length - 1)), WindowScene.floor(span[0]) - 1, WindowScene.floor(span[1]) + 1,
                WindowScene.floor(span[2]) - 1, WindowScene.floor(span[3]) + 1, WindowScene.floor(low) - 1, WindowScene.floor(high));
        long shut = scene.shuts.around(rollout.states, t, offset);
        seen++;
        int found = 0;
        for (int k = 0; k < around.count && 4 * found < out.length; k++) {
            int same = around.same[k];
            if (around.bottom[k] < high && around.top[k] > low && around.seen[same] != seen && !scene.shuts.lets(shut, around.rects, 4 * k, around.bottom[k], around.top[k])) {
                around.seen[same] = seen;
                double[] r = around.rects;
                if (r[4 * k] < span[1] && r[4 * k + 1] > span[0] && r[4 * k + 2] < span[3] && r[4 * k + 3] > span[2]) {
                    System.arraycopy(r, 4 * k, out, 4 * found++, 4);
                }
            }
        }
        return found;
    }

    private static final class Beside {
        final int[] box = new int[4];
        double[] rects = new double[64];
        int count;

        boolean covers(int west, int east, int north, int south) {
            return west >= box[0] && east <= box[1] && north >= box[2] && south <= box[3];
        }
    }

    private int beside(int t, double[] span, double[] out) {
        int west = WindowScene.floor(span[0]) - 1;
        int east = WindowScene.floor(span[1]) + 1;
        int north = WindowScene.floor(span[2]) - 1;
        int south = WindowScene.floor(span[3]) + 1;
        Beside known = besides[t];
        if (known == null) {
            known = new Beside();
            besides[t] = known;
        }
        if (!gathered[t] || !known.covers(west, east, north, south)) {
            gather(known, t, west, east, north, south);
            gathered[t] = true;
        }
        double[] r = known.rects;
        int found = 0;
        for (int k = 0; k < known.count && 4 * found < out.length; k++) {
            if (r[4 * k] < span[1] && r[4 * k + 1] > span[0] && r[4 * k + 2] < span[3] && r[4 * k + 3] > span[2]) {
                System.arraycopy(r, 4 * k, out, 4 * found++, 4);
            }
        }
        return found;
    }

    private void gather(Beside into, int t, int west, int east, int north, int south) {
        into.box[0] = west;
        into.box[1] = east;
        into.box[2] = north;
        into.box[3] = south;
        into.count = 0;
        Around around = around(scene.at(offset + Math.min(t, rollout.length - 1)), west, east, north, south, WindowScene.floor(lowest) - 1, WindowScene.floor(highest));
        seen++;
        for (int k = 0; k < around.count; k++) {
            int same = around.same[k];
            if (around.bottom[k] < highest && around.top[k] > lowest && around.seen[same] != seen) {
                around.seen[same] = seen;
                into.rects = into.rects.length < 4 * into.count + 4 ? Arrays.copyOf(into.rects, 2 * into.rects.length) : into.rects;
                System.arraycopy(around.rects, 4 * k, into.rects, 4 * into.count++, 4);
            }
        }
    }

    void steady(boolean on) {
        steady = on;
        Arrays.fill(measured, false);
        Arrays.fill(lost, (byte) 0);
        Arrays.fill(gathered, false);
    }

    private void heights(FastPlayer p, int t, boolean end, double sunk) {
        if (steady && measured[t] && sunkAt[t] == sunk) {
            lowest = lows[t];
            highest = highs[t];
            return;
        }
        measure(p, t, end, sunk);
        measured[t] = steady;
        sunkAt[t] = sunk;
        lows[t] = lowest;
        highs[t] = highest;
    }

    private void measure(FastPlayer p, int t, boolean end, double sunk) {
        double low = p.posY;
        double high = p.posY;
        if (!end && rollout.stepsTo[t] < 0) {
            low = Math.min(low, rollout.states[t + 1].posY);
            high = Math.max(high, rollout.states[t + 1].posY);
            if (ducks(t)) {
                high = Math.max(high, p.posY + Movement189.jumpMotion(p.jumpBoost));
            }
            if (losesJump(t - 1)) {
                high = Math.max(high, rollout.states[t - 1].posY + Movement189.jumpMotion(rollout.states[t - 1].jumpBoost));
            }
            if (KNOCKS && rollout.realWalls && rollout.bumpsUnder[t] >= 0) {
                high = Math.max(high, p.posY + (p.onGround ? Movement189.jumpMotion(p.jumpBoost) : p.motionY));
            }
        }
        highest = high + WindowScene.BODY - 1.0e-6;
        lowest = Math.min(low, sunk) + 1.0e-7;
    }

    private void gatherObstacles(FastPlayer p, int t, boolean end) {
        heights(p, t, end, sunk);
        double low = lowest;
        double high = highest;
        FastWorld world = scene.at(offset + Math.min(t, rollout.length - 1));
        double lifted = walksOver(world, t) || STEP_CORNERS && t > 0 && rollout.stepsTo[t - 1] >= 0 || underRoof(t) ? STEP : 0.0;
        int west = WindowScene.floor(p.posX - REACH);
        int east = WindowScene.floor(p.posX + REACH);
        int north = WindowScene.floor(p.posZ - REACH);
        int south = WindowScene.floor(p.posZ + REACH);
        Nearby known = nearby[t];
        if (known == null) {
            known = new Nearby();
            nearby[t] = known;
        }
        long shut = scene.shuts.around(rollout.states, t, offset);
        if (known.world == world && known.shut == shut && known.low == low && known.high == high && known.feet == p.posY && known.lifted == lifted && known.west == west && known.east == east
                && known.north == north && known.south == south) {
            obstacleCount = known.count;
            obstacles = known.rects;
            atFeet = known.atFeet;
            return;
        }
        Around around = around(world, west, east, north, south, WindowScene.floor(low) - 1, WindowScene.floor(high));
        seen++;
        for (int k = 0; k < around.count; k++) {
            double bottom = around.bottom[k];
            double top = around.top[k];
            if (bottom < high && top > low && !scene.shuts.lets(shut, around.rects, 4 * k, bottom, top)) {
                boolean now = bottom < p.posY + WindowScene.BODY - 1.0e-6 && top > p.posY + lifted + 1.0e-7;
                int same = around.same[k];
                if (around.seen[same] == seen) {
                    atFeet[around.slot[same]] |= now;
                } else if (obstacleCount < OBSTACLES) {
                    around.seen[same] = seen;
                    around.slot[same] = obstacleCount;
                    System.arraycopy(around.rects, 4 * k, obstacles, 4 * obstacleCount, 4);
                    atFeet[obstacleCount++] = now;
                }
            }
        }
        known.world = world;
        known.shut = shut;
        known.low = low;
        known.high = high;
        known.feet = p.posY;
        known.lifted = lifted;
        known.west = west;
        known.east = east;
        known.north = north;
        known.south = south;
        known.count = obstacleCount;
        if (known.alike(obstacles, atFeet, obstacleCount)) {
            obstacles = known.rects;
            atFeet = known.atFeet;
            return;
        }
        known.rects = Arrays.copyOf(obstacles, 4 * obstacleCount);
        known.atFeet = Arrays.copyOf(atFeet, obstacleCount);
        obstacles = known.rects;
        atFeet = known.atFeet;
    }

    private boolean underRoof(int t) {
        return ROOF_CORNERS && t > 0 && rollout.hops[t - 1] != null && rollout.hops[t - 1].roof != null;
    }

    private boolean walksOver(FastWorld world, int t) {
        if (t == 0) {
            return false;
        }
        FastPlayer from = rollout.states[t - 1];
        FastPlayer to = rollout.states[t];
        if (!from.onGround || !to.onGround || from.posY != to.posY || rollout.stepsTo[t - 1] >= 0 || (rollout.keys[t - 1] & FastMovement.JUMP) != 0) {
            return false;
        }
        double head = from.posY + WindowScene.BODY;
        Around above = around(world, WindowScene.floor(from.posX - REACH), WindowScene.floor(from.posX + REACH), WindowScene.floor(from.posZ - REACH),
                WindowScene.floor(from.posZ + REACH), WindowScene.floor(head) - 1, WindowScene.floor(head + STEP));
        for (int k = 0; k < above.count; k++) {
            if (above.bottom[k] < head + STEP - 1.0e-6 && above.top[k] > head + 1.0e-6 && (holds(above.rects, 4 * k, from) || holds(above.rects, 4 * k, to))) {
                return false;
            }
        }
        return true;
    }

    private static boolean holds(double[] rects, int at, FastPlayer p) {
        return p.posX > rects[at] && p.posX < rects[at + 1] && p.posZ > rects[at + 2] && p.posZ < rects[at + 3];
    }

    private Around around(FastWorld world, int west, int east, int north, int south, int from, int to) {
        int hash = (((west * 31 + north) * 31 + from) * 31 + east - west) * 31 + (south - north) * 7 + to - from;
        int at = (hash ^ hash >>> 11) & AROUNDS - 1;
        Around known = arounds[at];
        if (known == null || known.world != world || known.west != west || known.east != east || known.north != north || known.south != south || known.from != from || known.to != to) {
            known = new Around(world, west, east, north, south, from, to);
            arounds[at] = known;
        }
        return known;
    }

    private static final class Around {
        final FastWorld world;
        final int west;
        final int east;
        final int north;
        final int south;
        final int from;
        final int to;
        int count;
        double[] rects = new double[64];
        double[] bottom = new double[16];
        double[] top = new double[16];
        final int[] same;
        final int[] slot;
        final long[] seen;

        Around(FastWorld world, int west, int east, int north, int south, int from, int to) {
            this.world = world;
            this.west = west;
            this.east = east;
            this.north = north;
            this.south = south;
            this.from = from;
            this.to = to;
            for (int y = from; y <= to; y++) {
                for (int x = west; x <= east; x++) {
                    for (int z = north; z <= south; z++) {
                        BlockKind kind = world.at(x, y, z);
                        for (int q = 0; q < kind.boxCount; q++) {
                            add(WindowScene.grown(kind.boxes, q * 6, x, z), y + kind.boxes[q * 6 + 1], y + kind.boxes[q * 6 + 4]);
                        }
                    }
                }
            }
            same = new int[count];
            slot = new int[count];
            seen = new long[count];
            for (int k = 0; k < count; k++) {
                while (!equal(same[k], k)) {
                    same[k]++;
                }
            }
        }

        private void add(double[] rect, double low, double high) {
            if (count == bottom.length) {
                rects = Arrays.copyOf(rects, 8 * count);
                bottom = Arrays.copyOf(bottom, 2 * count);
                top = Arrays.copyOf(top, 2 * count);
            }
            System.arraycopy(rect, 0, rects, 4 * count, 4);
            bottom[count] = low;
            top[count++] = high;
        }

        private boolean equal(int a, int b) {
            return rects[4 * a] == rects[4 * b] && rects[4 * a + 1] == rects[4 * b + 1] && rects[4 * a + 2] == rects[4 * b + 2]
                    && rects[4 * a + 3] == rects[4 * b + 3];
        }
    }

    private void own() {
        if (obstacles != ownObstacles) {
            System.arraycopy(obstacles, 0, ownObstacles, 0, 4 * obstacleCount);
            System.arraycopy(atFeet, 0, ownAtFeet, 0, obstacleCount);
            obstacles = ownObstacles;
            atFeet = ownAtFeet;
        }
    }

    private static final class Nearby {
        FastWorld world;
        long shut;
        double low;
        double high;
        double feet;
        double lifted;
        int west;
        int east;
        int north;
        int south;
        int count;
        double[] rects;
        boolean[] atFeet;

        boolean alike(double[] others, boolean[] feet, int many) {
            if (rects == null || atFeet.length != many) {
                return false;
            }
            for (int i = 0; i < many; i++) {
                if (atFeet[i] != feet[i]) {
                    return false;
                }
            }
            for (int i = 0; i < 4 * many; i++) {
                if (rects[i] != others[i]) {
                    return false;
                }
            }
            return true;
        }
    }

    private void obstacle(double[] rect, boolean now) {
        for (int j = 0; j < obstacleCount; j++) {
            if (obstacles[j * 4] == rect[0] && obstacles[j * 4 + 1] == rect[1] && obstacles[j * 4 + 2] == rect[2]
                    && obstacles[j * 4 + 3] == rect[3]) {
                atFeet[j] |= now;
                return;
            }
        }
        if (obstacleCount < OBSTACLES) {
            System.arraycopy(rect, 0, obstacles, obstacleCount * 4, 4);
            atFeet[obstacleCount++] = now;
        }
    }

    private static boolean inside(List<double[]> rects, double x, double z, double inset) {
        for (int i = 0; i < rects.size(); i++) {
            double[] r = rects.get(i);
            if (x >= r[0] + inset && x <= r[1] - inset && z >= r[2] + inset && z <= r[3] - inset) {
                return true;
            }
        }
        return false;
    }

    private boolean allowed(List<double[]> support, List<double[]> region, double regionInset, double x, double z) {
        if (support != null && !inside(support, x, z, margin + EDGE) || region != null && !inside(region, x, z, regionInset)) {
            return false;
        }
        for (int i = 0; i < obstacleCount; i++) {
            if (x > obstacles[i * 4] - margin && x < obstacles[i * 4 + 1] + margin
                    && z > obstacles[i * 4 + 2] - margin && z < obstacles[i * 4 + 3] + margin) {
                return false;
            }
        }
        return true;
    }

    private boolean alongSide(List<double[]> support, List<double[]> region, double regionInset, FastPlayer p, boolean end) {
        boolean stuckX = p.motionX == 0.0;
        if (end || support == null || !p.collidedHorizontally || stuckX == (p.motionZ == 0.0) || inside(support, p.posX, p.posZ, margin + EDGE)) {
            return false;
        }
        double inset = margin + EDGE + HAIR;
        double best = FAR;
        double found = 0.0;
        for (int i = 0; i < support.size(); i++) {
            double[] r = support.get(i);
            double low = (stuckX ? r[2] : r[0]) + inset;
            double high = (stuckX ? r[3] : r[1]) - inset;
            double at = stuckX ? p.posZ : p.posX;
            double to = Math.max(low, Math.min(high, at));
            if (low <= high && Math.abs(to - at) < best
                    && allowed(support, region, regionInset, stuckX ? p.posX : to, stuckX ? to : p.posZ)) {
                best = Math.abs(to - at);
                found = to;
            }
        }
        if (best == FAR) {
            return false;
        }
        nearX = stuckX ? p.posX : found;
        nearZ = stuckX ? found : p.posZ;
        return true;
    }

    private boolean nearest(List<double[]> support, List<double[]> region, double regionInset, double x, double z) {
        return nearest(support, region, regionInset, x, z, CLOSE_BY) || nearest(support, region, regionInset, x, z, FAR);
    }

    private boolean nearest(List<double[]> support, List<double[]> region, double regionInset, double x, double z, double within) {
        countX = 0;
        countZ = 0;
        aroundX = x;
        aroundZ = z;
        reach = within;
        candidate(x, z);
        for (int i = 0; i < obstacleCount; i++) {
            candidate(obstacles[i * 4] - margin - HAIR, obstacles[i * 4 + 2] - margin - HAIR);
            candidate(obstacles[i * 4 + 1] + margin + HAIR, obstacles[i * 4 + 3] + margin + HAIR);
        }
        int n = edges(support, 1 + 2 * obstacleCount);
        edges(region, n);
        double best = within == FAR ? FAR : within * within;
        double most = best;
        for (int i = 0; i < countX; i++) {
            double atX = xs[i];
            double dx = atX - x;
            double alongX = dx * dx;
            if (alongX >= best) {
                continue;
            }
            int supports = support == null ? 0 : across(support, atX, margin + EDGE, supported);
            int regions = region == null ? 0 : across(region, atX, regionInset, wanted);
            if (support != null && supports == 0 || region != null && regions == 0) {
                continue;
            }
            int walls = besideAt(atX);
            for (int j = 0; j < countZ; j++) {
                double dz = zs[j] - z;
                double d = alongX + dz * dz;
                if (d < best && open(walls, zs[j]) && (support == null || within(supported, supports, zs[j]))
                        && (region == null || within(wanted, regions, zs[j]))) {
                    best = d;
                    nearX = atX;
                    nearZ = zs[j];
                }
            }
        }
        return best < most;
    }

    private static int across(List<double[]> rects, double x, double inset, double[] out) {
        int n = 0;
        for (int i = 0; i < rects.size() && n < out.length; i++) {
            double[] r = rects.get(i);
            if (x >= r[0] + inset && x <= r[1] - inset) {
                out[n++] = r[2] + inset;
                out[n++] = r[3] - inset;
            }
        }
        return n;
    }

    private static boolean within(double[] ranges, int count, double z) {
        for (int k = 0; k < count; k += 2) {
            if (z >= ranges[k] && z <= ranges[k + 1]) {
                return true;
            }
        }
        return false;
    }

    private int besideAt(double x) {
        int n = 0;
        for (int i = 0; i < obstacleCount; i++) {
            if (x > obstacles[i * 4] - margin && x < obstacles[i * 4 + 1] + margin) {
                beside[n++] = obstacles[i * 4 + 2] - margin;
                beside[n++] = obstacles[i * 4 + 3] + margin;
            }
        }
        return n;
    }

    private boolean open(int walls, double z) {
        for (int k = 0; k < walls; k += 2) {
            if (z > beside[k] && z < beside[k + 1]) {
                return false;
            }
        }
        return true;
    }

    private void candidate(double x, double z) {
        if (Math.abs(x - aroundX) < reach) {
            countX = fresh(xs, countX, x);
        }
        if (Math.abs(z - aroundZ) < reach) {
            countZ = fresh(zs, countZ, z);
        }
    }

    private static int fresh(double[] known, int n, double at) {
        for (int i = 0; i < n; i++) {
            if (known[i] == at) {
                return n;
            }
        }
        known[n] = at;
        return n + 1;
    }

    private int edges(List<double[]> rects, int n) {
        if (rects == null) {
            return n;
        }
        double inset = margin + EDGE + HAIR;
        for (int i = 0; i < rects.size() && n <= 2 * OBSTACLES + CANDIDATES; i++) {
            double[] r = rects.get(i);
            candidate(r[0] + inset, r[2] + inset);
            candidate(r[1] - inset, r[3] - inset);
            n += 2;
        }
        return n;
    }

    private boolean besideWalls(List<double[]> support, List<double[]> region, double regionInset, FastPlayer p, int t) {
        gatherObstacles(p, t, false);
        boolean found = allowed(support, region, regionInset, p.posX, p.posZ) || nearest(support, region, regionInset, p.posX, p.posZ);
        obstacleCount = 0;
        return found;
    }

    private boolean heldBeside(int t, int obstacle, boolean north) {
        double low = obstacles[obstacle * 4 + 2];
        double high = obstacles[obstacle * 4 + 3];
        if (t == 0) {
            return rollout.states[0].posZ > low && rollout.states[0].posZ < high;
        }
        if (footing == null) {
            return false;
        }
        FastPlayer p = rollout.states[t];
        boolean held = false;
        for (int i = 0; i < footing.size(); i++) {
            double[] r = footing.get(i);
            if (p.posX > r[0] - HALF_BODY && p.posX < r[1] + HALF_BODY && p.posZ > r[2] - HALF_BODY && p.posZ < r[3] + HALF_BODY) {
                if (north ? r[2] + EDGE + 2.0 * margin < low : r[3] - EDGE - 2.0 * margin > high) {
                    return false;
                }
                held = true;
            }
        }
        return held;
    }

    private void addBox(int t, FastPlayer p, List<double[]> support, List<double[]> region, double regionEdge, boolean stepped, boolean corners) {
        box[0] = -FAR;
        box[1] = FAR;
        box[2] = -FAR;
        box[3] = FAR;
        narrow(box, support, EDGE);
        narrow(box, region, regionEdge);
        boolean ends = PRESSES && (chosen != null || PRESSES_ALL) && !rollout.realWalls && t == rollout.length && region != null;
        double[] goal = ends ? box.clone() : null;
        for (int i = 0; i < obstacleCount; i++) {
            if (ends && atFeet[i] && pressed(goal, 4 * i, t)) {
                continue;
            }
            if (chosen != null && chosen.takes(this, t, p, obstacles, 4 * i, atFeet[i] && !stepped, box)) {
                continue;
            }
            double west = obstacles[i * 4] - nearX;
            double east = nearX - obstacles[i * 4 + 1];
            double north = obstacles[i * 4 + 2] - nearZ;
            double south = nearZ - obstacles[i * 4 + 3];
            double most = Math.max(Math.max(west, east), Math.max(north, south));
            if (most < -HAIR && t < rollout.length && haltedAlong(p, most == west || most == east)) {
                most = most == west || most == east ? Math.max(north, south) : Math.max(west, east);
            }
            if (most == west) {
                box[1] = Math.min(box[1], obstacles[i * 4]);
            } else if (most == east) {
                box[0] = Math.max(box[0], obstacles[i * 4 + 1]);
            } else if (atFeet[i] && west < 0.0 && east < 0.0 && !stepped && heldBeside(t - 1, i, most == north)) {
                if (rollout.states[t - 1].posX <= 0.5 * (obstacles[i * 4] + obstacles[i * 4 + 1])) {
                    box[1] = Math.min(box[1], obstacles[i * 4]);
                } else {
                    box[0] = Math.max(box[0], obstacles[i * 4 + 1]);
                }
            } else if (atFeet[i] && west < 0.0 && east < 0.0 && t > 1 && corners && (rollout.climbsTo[0] < 0 || asideLater && stoodBefore(t)) && tooEarly(t - 1, i, most == north) > Math.min(-west, -east) && (!ASIDE || leavesRoom(i, west > east))) {
                if (west > east) {
                    box[1] = Math.min(box[1], obstacles[i * 4]);
                } else {
                    box[0] = Math.max(box[0], obstacles[i * 4 + 1]);
                }
            } else {
                boolean stopsNorth = most == north;
                if (stopsNorth) {
                    box[3] = Math.min(box[3], obstacles[i * 4 + 2]);
                } else {
                    box[2] = Math.max(box[2], obstacles[i * 4 + 3]);
                }
                if (atFeet[i] && t > 1 && corners && west < 0.0 && east < 0.0) {
                    double before = rollout.states[t - 1].posZ;
                    double over = stopsNorth ? before - obstacles[i * 4 + 2] : obstacles[i * 4 + 3] - before;
                    if (over > -HALF_BODY) {
                        add(t - 1, 0, stopsNorth ? 1 : -1, over + HAIR);
                    }
                }
            }
        }
        if (sides.recording && support == null) {
            sides.record(obstacles, obstacleCount, box, p);
        }
        boolean stuckX = p.collidedHorizontally && p.motionX == 0.0 && (box[0] > p.posX || box[1] < p.posX);
        boolean stuckZ = p.collidedHorizontally && p.motionZ == 0.0 && (box[2] > p.posZ || box[3] < p.posZ);
        boolean aside = stuckX != stuckZ && t < rollout.length && (!STUCK_ROWS || (stuckZ ? leaves(box[0], box[1], p.posX) : leaves(box[2], box[3], p.posZ)));
        double clearX = aside && stuckZ ? CLEAR : 0.0;
        double clearZ = aside && stuckX ? CLEAR : 0.0;
        if (box[0] - p.posX > -RELEVANT && !(aside && stuckX)) {
            add(t, -1, 0, box[0] - p.posX + clearX);
        }
        if (p.posX - box[1] > -RELEVANT && !(aside && stuckX)) {
            add(t, 1, 0, p.posX - box[1] + clearX);
        }
        if (box[2] - p.posZ > -RELEVANT && !(aside && stuckZ)) {
            add(t, 0, -1, box[2] - p.posZ + clearZ);
        }
        if (p.posZ - box[3] > -RELEVANT && !(aside && stuckZ)) {
            add(t, 0, 1, p.posZ - box[3] + clearZ);
        }
    }

    private static boolean leaves(double low, double high, double at) {
        return low + CLEAR > at || high - CLEAR < at;
    }

    private static boolean haltedAlong(FastPlayer p, boolean alongX) {
        return p.collidedHorizontally && (alongX ? p.motionX == 0.0 && p.motionZ != 0.0 : p.motionZ == 0.0 && p.motionX != 0.0);
    }

    private boolean stoodBefore(int t) {
        for (int k = 1; k < t; k++) {
            if (rollout.standsOn[k] >= 0) {
                return true;
            }
        }
        return false;
    }

    private boolean leavesRoom(int i, boolean west) {
        return west ? obstacles[i * 4] - box[0] > 2.0 * margin + HAIR : box[1] - obstacles[i * 4 + 1] > 2.0 * margin + HAIR;
    }

    private boolean pressed(double[] goal, int at, int t) {
        boolean wideX = obstacles[at] <= goal[0] + HAIR && obstacles[at + 1] >= goal[1] - HAIR;
        boolean wideZ = obstacles[at + 2] <= goal[2] + HAIR && obstacles[at + 3] >= goal[3] - HAIR;
        FastPlayer before = rollout.states[t - 1];
        if (wideX && Math.abs(obstacles[at + 2] - goal[3]) < HAIR) {
            box[3] = FAR;
            comes(t, 0, 1, before.posZ - goal[3]);
        } else if (wideX && Math.abs(obstacles[at + 3] - goal[2]) < HAIR) {
            box[2] = -FAR;
            comes(t, 0, -1, goal[2] - before.posZ);
        } else if (wideZ && Math.abs(obstacles[at] - goal[1]) < HAIR) {
            box[1] = FAR;
            comes(t, 1, 0, before.posX - goal[1]);
        } else if (wideZ && Math.abs(obstacles[at + 1] - goal[0]) < HAIR) {
            box[0] = -FAR;
            comes(t, -1, 0, goal[0] - before.posX);
        } else {
            return false;
        }
        return true;
    }

    private void comes(int t, int alongX, int alongZ, double over) {
        if (t > 1 && over > -RELEVANT) {
            add(t - 1, alongX, alongZ, over);
        }
    }

    private double tooEarly(int before, int i, boolean stopsNorth) {
        double z = rollout.states[before].posZ;
        return stopsNorth ? z - obstacles[i * 4 + 2] : obstacles[i * 4 + 3] - z;
    }

    private static final double HALF_BODY = 0.3;
    private static final boolean PRESSES = !"false".equals(System.getProperty("pkc.whole.presses"));
    private static final boolean PRESSES_ALL = !"false".equals(System.getProperty("pkc.route.presses"));

    private void narrow(double[] box, List<double[]> rects, double edge) {
        if (rects == null) {
            return;
        }
        double[] held = null;
        double room = -1.0;
        for (int i = 0; i < rects.size(); i++) {
            double[] r = rects.get(i);
            double d = Math.min(Math.min(nearX - r[0], r[1] - nearX), Math.min(nearZ - r[2], r[3] - nearZ));
            if (d >= margin - 1.0e-12 && d > room) {
                room = d;
                held = r;
            }
        }
        if (held != null) {
            box[0] = Math.max(box[0], held[0] + edge);
            box[1] = Math.min(box[1], held[1] - edge);
            box[2] = Math.max(box[2], held[2] + edge);
            box[3] = Math.min(box[3], held[3] - edge);
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class WindowRollout {

    static final int MAX_TICKS = 140;
    static final int NONE = -1;
    static final boolean KEEPS_TURNS = !"false".equals(System.getProperty("pkc.route.keepsTurns"));
    private static final boolean SLIDES_HOLD = Boolean.getBoolean("pkc.plan.slidesHold");
    private static final double SNEAKING = 0.3 * 0.98 * Math.sqrt(2.0);
    static final int RUN = FastMovement.W | FastMovement.A | FastMovement.SPRINT;
    static final int LEAP = FastMovement.W | FastMovement.JUMP | FastMovement.SPRINT;
    static final byte SIDEWAYS = 1;
    static final byte RELEASED = 2;
    static final byte SLANTED = 3;
    static final byte STRAIGHT = 4;
    private static final double SAME_HEIGHT = 1.0e-6;
    static final double INERTIA = 0.005;
    private static final boolean GROUND_STOPS = !"false".equals(System.getProperty("pkc.plan.groundStops"));
    private static final double RUN_PUSH = 0.1274;
    private static final double LEAP_PUSH = 0.3249;
    private static final double LEAST_PART = 0.2;
    private static final double KEPT_HEIGHT = 1.0e-7;
    private static final double GRAVITY = 0.08;
    private static final double FALL_DRAG = 0.98F;
    private static final double GROUND_DRAG = 0.546;
    private static final double AIR_DRAG = 0.91;
    private static final double CLIMB_MOTION = 0.1;
    static final int SOONER = "false".equals(System.getProperty("pkc.plan.turnsSooner")) ? 0 : 1;
    private static final boolean KEEPS_OFF = !"false".equals(System.getProperty("pkc.plan.keepsOffWalls"));
    private static final PlanLadder[] NO_SIDES = {};
    static final boolean LEANS = !"false".equals(System.getProperty("pkc.route.leans"));
    private static final boolean GRIPS = !"false".equals(System.getProperty("pkc.route.grips"));
    static final double LEAST_PRESS = 1.0e-4;
    private static final double TURN_HAIR = 1.0e-9;
    private static final double FAR_TURNED = 1.0e5;
    private static final double SLIDE = 0.15F - 1.0e-9;

    static final class Phase {
        final int from;
        final int to;
        final boolean ground;

        Phase(int from, int to, boolean ground) {
            this.from = from;
            this.to = to;
            this.ground = ground;
        }

        int ticks() {
            return to - from;
        }
    }

    final FastPlayer[] states = new FastPlayer[MAX_TICKS + 1];
    final int[] standsOn = new int[MAX_TICKS];
    final int[] gripsOn = new int[MAX_TICKS];
    final int[] heads = new int[MAX_TICKS];
    final int[] landsLowOn = new int[MAX_TICKS];
    final int[] stepsTo = new int[MAX_TICKS];
    final PlanHop[] hops = new PlanHop[MAX_TICKS];
    final int[] bumpsUnder = new int[MAX_TICKS];
    final int[] climbsTo = new int[MAX_TICKS + 1];
    final boolean[] unpressed = new boolean[MAX_TICKS + 1];
    final PlanLadder[] past = new PlanLadder[MAX_TICKS];
    final int[] keys = new int[MAX_TICKS];
    boolean keepsTurns = KEEPS_TURNS;
    final float[] yaws = new float[MAX_TICKS];
    private static final int ROOMY = 16;
    double[][] gainX = new double[0][];
    double[][] gainZ = new double[0][];
    final double[] thrustX = new double[MAX_TICKS];
    final double[] thrustZ = new double[MAX_TICKS];
    int length;
    int[] givenKeys;
    float[] givenYaws;
    int stopAt = MAX_TICKS;
    boolean realWalls;
    PlanWholeWorlds whole;
    double[] heights;
    WindowSides.Side stop;
    private boolean runs;
    boolean ignoreInertia;
    boolean capped;
    long ticks;
    final byte[] eased = new byte[MAX_TICKS + 1];
    private final boolean[][] rests = new boolean[2][MAX_TICKS + 1];
    private boolean resting;
    private final double[] pushX = new double[MAX_TICKS];
    private final double[] pushZ = new double[MAX_TICKS];
    private final boolean[] pushOpen = new boolean[MAX_TICKS];
    private final double[] moveX = new double[MAX_TICKS];
    private final double[] moveZ = new double[MAX_TICKS];
    private final boolean[] pushed = new boolean[MAX_TICKS];
    private final double[] snappedX = new double[MAX_TICKS];
    private final double[] snappedZ = new double[MAX_TICKS];
    private final FastPlayer snapped = new FastPlayer();

    private FastPlayer origin;
    final WindowScene scene;
    private final Movement189 movement;
    private final FastPlayer player = new FastPlayer();
    int at;
    private boolean ground;
    private int left;
    private int t;
    private int hanging;
    private int airborne;
    private final WindowTrack track;
    private final double[] knownHeadings = new double[MAX_TICKS];
    private final byte[] knownEased = new byte[MAX_TICKS + 1];
    private WindowPlan knownPlan;
    private WindowSides.Side knownStop;
    private boolean knownWalls;
    private boolean knownEnd;
    private int knownStopAt;
    private int knownMost;
    private int known;
    private final double[] way = new double[2];
    private int repeated;
    int fresh;
    private boolean following;

    WindowRollout(FastPlayer origin, WindowScene scene) {
        this.origin = origin;
        this.scene = scene;
        this.movement = Movement189.on(scene.empty);
        this.track = new WindowTrack(scene.empty);
        for (int i = 0; i <= MAX_TICKS; i++) {
            states[i] = new FastPlayer();
        }
    }

    void forget() {
        knownPlan = null;
    }

    void startAt(FastPlayer start) {
        origin = start;
        knownPlan = null;
    }

    static final class Mark {
        private final FastPlayer player = new FastPlayer();
        int at;
        private boolean ground;
        private int left;
        private int t;
        private int hanging;
        private int airborne;
    }

    void rest(int tick, boolean alongX) {
        rests[alongX ? 0 : 1][tick] = true;
        resting = true;
        knownPlan = null;
    }

    void runs(boolean on) {
        if (runs != on) {
            runs = on;
            knownPlan = null;
        }
    }

    boolean runs() {
        return runs;
    }

    void moveOn() {
        if (resting) {
            Arrays.fill(rests[0], false);
            Arrays.fill(rests[1], false);
            resting = false;
            knownPlan = null;
        }
    }

    private boolean rests() {
        if (!resting || !rests[0][t] && !rests[1][t]) {
            return false;
        }
        player.motionX = rests[0][t] ? 0.0 : player.motionX;
        player.motionZ = rests[1][t] ? 0.0 : player.motionZ;
        states[t].motionX = player.motionX;
        states[t].motionZ = player.motionZ;
        return true;
    }

    void begin(WindowPlan plan) {
        knownPlan = null;
        fresh = 0;
        following = false;
        states[0].copyFrom(origin);
        player.copyFrom(origin);
        at = 0;
        ground = plan.startsOnGround;
        left = ground ? plan.contact(0).ground : 0;
        t = 0;
        hanging = 0;
        airborne = 0;
    }

    Mark mark() {
        Mark out = new Mark();
        mark(out);
        return out;
    }

    void mark(Mark out) {
        out.player.copyFrom(player);
        out.at = at;
        out.ground = ground;
        out.left = left;
        out.t = t;
        out.hanging = hanging;
        out.airborne = airborne;
    }

    void resume(Mark mark) {
        knownPlan = null;
        fresh = 0;
        following = false;
        player.copyFrom(mark.player);
        at = mark.at;
        ground = mark.ground;
        left = mark.left;
        t = mark.t;
        hanging = mark.hanging;
        airborne = mark.airborne;
    }

    boolean snaps(int tick) {
        return whole != null && tick > 0 && unpressed[tick - 1];
    }

    private boolean over(WindowPlan plan) {
        return ground && at == plan.size() - 1 && left == 0;
    }

    boolean play(WindowPlan plan, double[] headings) {
        boolean ends = run(plan, headings);
        System.arraycopy(headings, repeated, knownHeadings, repeated, t - repeated);
        known = t;
        knownEnd = ends;
        knownPlan = givenKeys == null ? plan : null;
        if (ends) {
            length = t;
            climbsTo[t] = NONE;
        }
        return ends;
    }

    int reached() {
        return known;
    }

    private boolean run(WindowPlan plan, double[] headings) {
        int same = same(plan, headings);
        repeated = Math.max(0, same);
        fresh = Math.min(fresh, repeated);
        if (same < 0) {
            begin(plan);
            track.keep(0, player, at, ground, left, hanging, airborne);
        } else {
            track.restore(states, same);
            following = true;
            t = same;
            ticks += same;
            glide(plan, headings);
            enter(t);
            if (t == known && knownEnd) {
                return true;
            }
        }
        while (!over(plan) && t < stopAt) {
            WindowContact contact = plan.contact(at);
            if (t >= plan.maxTicks || t >= MAX_TICKS) {
                if (!ground && contact.endsAtGrab) {
                    break;
                }
                return false;
            }
            if (!advance(plan, headings[t])) {
                return false;
            }
            if (!ground && contact.endsAtGrab && !contact.grabsBare() && (whole == null || !whole.flies(contact))
                    && (contact.climbedTo ? contact.ladder.plan.holds(player) : WindowScene.holds(player))) {
                break;
            }
            if (following && t < known && track.level(t)) {
                glide(plan, headings);
                enter(t);
                if (t == known && knownEnd) {
                    return true;
                }
            }
        }
        return true;
    }

    private int same(WindowPlan plan, double[] headings) {
        if (plan != knownPlan || stop != knownStop || realWalls != knownWalls || stopAt != knownStopAt || plan.maxTicks != knownMost || givenKeys != null) {
            knownStop = stop;
            knownWalls = realWalls;
            knownStopAt = stopAt;
            knownMost = plan.maxTicks;
            System.arraycopy(eased, 0, knownEased, 0, eased.length);
            return NONE;
        }
        if (!Arrays.equals(eased, knownEased)) {
            for (int i = 0; i < known; i++) {
                if (eased[i] != knownEased[i]) {
                    known = i;
                    knownEnd = false;
                }
            }
            System.arraycopy(eased, 0, knownEased, 0, eased.length);
        }
        int same = 0;
        while (same < known && Double.doubleToRawLongBits(headings[same]) == Double.doubleToRawLongBits(knownHeadings[same])) {
            same++;
        }
        return same;
    }

    private void enter(int tick) {
        player.copyFrom(states[tick]);
        at = track.contact(tick);
        ground = track.ground(tick);
        left = track.left(tick);
        hanging = track.hanging(tick);
        airborne = track.airborne(tick);
    }

    private void glide(WindowPlan plan, double[] headings) {
        int from = t;
        while (t < known && track.level(t)) {
            double heading = headings[t];
            double toward = pushed[t] ? press(plan.contact(track.contact(t)), states[t], heading) : heading;
            float yaw = facing(toward + turn(keys[t]));
            if (!track.slide(t, states[t], states[t + 1], yaw)) {
                break;
            }
            yaws[t] = yaw;
            t++;
        }
        ticks += t - from;
    }

    FastPlayer player() {
        return player;
    }

    boolean step(WindowPlan plan, double heading) {
        return !over(plan) && t < Math.min(plan.maxTicks, MAX_TICKS) && advance(plan, heading);
    }

    private boolean advance(WindowPlan plan, double heading) {
        FastPlayer p = player;
        boolean snaps = snaps(t);
        if (snaps) {
            PlanLadder wall = plan.contact(at).kicked;
            movement.setPosition(p, wall.normalX != 0 ? wall.wall : p.posX, p.posY, wall.normalZ != 0 ? wall.wall : p.posZ);
            p.motionX = wall.normalX != 0 ? 0.0 : p.motionX;
            p.motionZ = wall.normalZ != 0 ? 0.0 : p.motionZ;
            snappedX[t] = p.posX;
            snappedZ[t] = p.posZ;
        }
        boolean rests = rests();
        int last = plan.size() - 1;
        WindowContact contact = plan.contact(at);
        boolean leaves = ground && left == 1 && at != last;
        boolean steps = leaves && contact.exit == WindowContact.Exit.STEP;
        gripsOn[t] = ground ? at : NONE;
        heads[t] = at;
        boolean sinks = steps && plan.contact(at + 1).height < contact.height - SAME_HEIGHT;
        standsOn[t] = ground && (!leaves || steps) ? sinks ? at + 1 : at : NONE;
        landsLowOn[t] = NONE;
        stepsTo[t] = NONE;
        hops[t] = null;
        bumpsUnder[t] = NONE;
        climbsTo[t] = !ground && (contact.ladder != null || contact.climbedTo) ? at : NONE;
        keys[t] = leaves && contact.exit == WindowContact.Exit.JUMP ? LEAP : RUN;
        if (climbsTo[t] < 0 || contact.climbedTo) {
            hanging = 0;
            airborne = t + 1;
        } else if (hanging > 0 || hanging == 0 && t - airborne >= contact.ladder.entry) {
            hanging = WindowScene.holds(p) && !contact.grabsBare() ? -1 : hanging + 1;
            if (hanging > 0 && contact.ladder.sneaksAt(hanging - 1)) {
                keys[t] |= contact.ladder.key;
            }
        }
        if (PlanMovesHovers.sneaks(plan, at, ground, left, steps, p) || !ground && contact.sneaks(t)) {
            keys[t] |= FastMovement.SNEAK;
        }
        if (contact.catchesDry() && t >= contact.ladder.since && contact.ladder.sneaksAt(t - contact.ladder.since)) {
            keys[t] |= contact.ladder.key;
        }
        if (contact.climbedTo && t < contact.jumps.length && contact.jumps[t] || !ground && contact.swims(t)) {
            keys[t] |= FastMovement.JUMP;
        }
        if (eased[t] != 0 && climbsTo[t] < 0 && !steps) {
            keys[t] = eased(keys[t], eased[t]);
        }
        if (!runs && contact.climbedTo && t == contact.slack) {
            keys[t] &= ~(FastMovement.W | FastMovement.A);
        }
        pushed[t] = GRIPS && climbsTo[t] >= 0 && !p.onGround && !p.inWater && (keys[t] & FastMovement.A) != 0 && (keys[t] & FastMovement.W) != 0;
        double toward = pushed[t] ? press(contact, p, heading) : heading;
        yaws[t] = facing(toward + turn(keys[t]));
        if (givenKeys != null) {
            keys[t] = givenKeys[t];
            yaws[t] = givenYaws[t];
        }
        p.yaw = yaws[t];
        FastWorld world = ground ? groundWorld(plan, sinks ? at + 1 : at, leaves, steps) : airWorld(contact, p, hanging, t - airborne);
        past[t] = !ground && contact.passes && t >= contact.release && p.motionY < -SLIDE ? contact.fallsPast(p) : null;
        movement.world(past[t] == null ? world : scene.still(world));
        double before = p.posY;
        double fromX = p.posX;
        double fromZ = p.posZ;
        movement.tick(p, keys[t]);
        unpressed[t] = contact.climbedTo && climbsTo[t] >= 0 && t < contact.kicks.length && contact.kicks[t] && (!p.collidedHorizontally || LEANS && p.motionY != PlanPool.KICK);
        if (unpressed[t]) {
            p.motionY = PlanPool.KICK;
            p.collidedHorizontally = true;
        } else if (whole == null && !ground && PlanMovesSlips.misses(contact, t, p)) {
            unpressed[t] = true;
            p.motionY = PlanReach.CLIMB;
            p.collidedHorizontally = true;
        }
        if (p.onGround && p.inWater && climbsTo[t] >= 0 && (contact.ladder != null || Math.abs(p.posY - contact.height) > SAME_HEIGHT)) {
            p.onGround = false;
        }
        boolean lifted = whole != null && whole.flights && heights != null && at == 0 && !ground && keepsHeight(contact, p);
        if (stop != null) {
            stop.stops(scene.real, p, fromX, fromZ, t + 1);
            movement.setPosition(p, p.posX, p.posY, p.posZ);
        }
        ticks++;
        if (stop != null || unpressed[t] || past[t] != null || !ground && contact.brushes(t) || snaps || lifted || rests) {
            track.refuse(t);
        } else {
            track.record(t, states[t], p, keys[t], world, room(plan, contact, world));
        }
        boolean placed = false;
        if (!p.onGround && p.collidedVertically && p.posY > before) {
            bumpsUnder[t] = leaves ? at + 1 : at;
        }
        if (leaves) {
            if (steps) {
                movement.setPosition(p, p.posX, plan.contact(at + 1).height, p.posZ);
                placed = true;
                stepsTo[t] = at + 1;
                left = plan.contact(at + 1).ground;
            } else {
                if (contact.bumpsAtTakeoff()) {
                    placed = bump(contact, p);
                    hops[t] = contact.hop;
                    stepsTo[t] = contact.hop == null ? at + 1 : NONE;
                    bumpsUnder[t] = NONE;
                }
                if (p.onGround) {
                    return false;
                }
                ground = false;
            }
            at++;
        } else if (ground) {
            if (!p.onGround && p.motionY <= 0.0 && !PlanMovesHovers.keeps(p, before)
                    || realWalls && p.onGround && Math.abs(p.posY - contact.height) > SAME_HEIGHT) {
                return false;
            }
            left--;
        } else if (p.onGround) {
            if (contact.lower != null) {
                landsLowOn[t] = at;
                stepsTo[t] = at;
                movement.setPosition(p, p.posX, contact.height, p.posZ);
                placed = true;
            } else {
                standsOn[t] = at;
            }
            if (Math.abs(p.posY - contact.height) > SAME_HEIGHT) {
                return false;
            }
            ground = true;
            left = contact.ground;
        } else if (!contact.endsAtGrab && contact.ladder == null && p.motionY < 0.0 && p.posY < support(contact).height - 1.0e-9 && (whole == null || !whole.waits(contact, t))) {
            return false;
        }
        track.placed(t, placed);
        t++;
        following = following && t <= known && track.goesOn(t, at, ground, left, hanging, airborne) && WindowTrack.sameButSideways(states[t], p);
        states[t].copyFrom(p);
        track.keep(t, p, at, ground, left, hanging, airborne);
        return true;
    }

    private boolean keepsHeight(WindowContact contact, FastPlayer p) {
        int lands = t + 1;
        while (lands < heights.length && (lands <= contact.release || contact.endsAtGrab || !landsAt(contact, heights[lands]))) {
            lands++;
        }
        if (t + 1 >= lands || Math.abs(p.posY - heights[t + 1]) <= KEPT_HEIGHT && !p.onGround) {
            return false;
        }
        double fallen = (heights[t + 1] - heights[t] - GRAVITY) * FALL_DRAG;
        p.motionY = t + 2 < lands ? heights[t + 2] - heights[t + 1] : fallen;
        p.onGround = false;
        p.collidedVertically = false;
        movement.setPosition(p, p.posX, heights[t + 1], p.posZ);
        return true;
    }

    private static boolean landsAt(WindowContact contact, double height) {
        return Math.abs(height - contact.height) <= KEPT_HEIGHT || contact.lower != null && Math.abs(height - contact.lower.height) <= KEPT_HEIGHT;
    }

    private WindowTrack.Room room(WindowPlan plan, WindowContact contact, FastWorld world) {
        if (world == scene.empty) {
            return WindowTrack.Room.EMPTY;
        }
        WindowContact.Ceiling ceiling = ground && at + 1 < plan.size() ? plan.contact(at + 1).ceiling : contact.ceiling;
        boolean uniform = world == contact.plane || world == support(contact).plane || world == contact.open || ceiling != null && world == ceiling.phantom;
        return uniform ? WindowTrack.Room.UNIFORM : WindowTrack.Room.REAL;
    }

    private double press(WindowContact contact, FastPlayer p, double heading) {
        double push = p.jumpMovementFactor * ((keys[t] & FastMovement.SNEAK) != 0 ? SNEAKING : 1.0);
        pushOpen[t] = contact.grip == null || !contact.climbedTo;
        if (pushOpen[t]) {
            pushX[t] = push;
            pushZ[t] = heading;
            double wrapped = heading - 360.0 * Math.rint(heading / 360.0);
            double turned = wrapped + turn(keys[t]);
            if (Math.abs(heading) < FAR_TURNED && Math.abs(wrapped) < 180.0 - TURN_HAIR && (float) (turned - TURN_HAIR) == (float) (turned + TURN_HAIR)) {
                return wrapped;
            }
            return Angles.deg(Math.atan2(StrictMath.sin(Angles.rad(heading)), StrictMath.cos(Angles.rad(heading))));
        }
        way[0] = -StrictMath.sin(Angles.rad(heading));
        way[1] = StrictMath.cos(Angles.rad(heading));
        if (t < contact.release && t != contact.slack && (t < contact.slipAt || t >= contact.slipTo)) {
            boolean slipped = PlanMovesSlips.slipped(contact, t);
            boolean turned = slipped || t >= contact.turn - SOONER && contact.beside.within(p, push);
            boolean again = turned && contact.then != null && t >= contact.thenTurn - SOONER && contact.then.within(p, push);
            hold(again ? contact.then : turned ? contact.beside : contact.grip, again ? contact.beside : turned && !slipped ? contact.grip : null, KEEPS_OFF && !contact.endsAtGrab ? contact.sides : NO_SIDES, p, push, way);
        } else if (!PlanMovesSlips.round(contact, t, p, push, way)) {
            letGo(contact.grip, p, push, way);
            letGo(contact.beside, p, push, way);
            letGo(contact.then, p, push, way);
        }
        double x = way[0];
        double z = way[1];
        pushX[t] = push * x;
        pushZ[t] = push * z;
        return Angles.deg(Math.atan2(-x, z));
    }

    private double pushX(int tick) {
        closePush(tick);
        return pushX[tick] * wading(tick);
    }

    private double pushZ(int tick) {
        closePush(tick);
        return pushZ[tick] * wading(tick);
    }

    private double wading(int tick) {
        return wades(states[tick + 1]) ? PlanPool.PUSH / states[tick].jumpMovementFactor : 1.0;
    }

    private boolean wades(FastPlayer after) {
        return whole != null && after.inWater;
    }

    private double drag(FastPlayer before, FastPlayer after) {
        return wades(after) ? PlanPool.DRAG : before.onGround ? GROUND_DRAG : AIR_DRAG;
    }

    private void closePush(int tick) {
        if (pushOpen[tick]) {
            double push = pushX[tick];
            double turned = Angles.rad(pushZ[tick]);
            pushX[tick] = push * -StrictMath.sin(turned);
            pushZ[tick] = push * StrictMath.cos(turned);
            pushOpen[tick] = false;
        }
    }

    private void hold(PlanLadder face, PlanLadder left, PlanLadder[] sides, FastPlayer p, double push, double[] way) {
        boolean alongX = face.normalX == 0;
        double motion = alongX ? p.motionX : p.motionZ;
        double kept = Math.abs(motion) < INERTIA ? 0.0 : motion;
        double low = (-SLIDE - kept) / push;
        double high = (SLIDE - kept) / push;
        for (int i = left == null ? 0 : -1; i < sides.length; i++) {
            PlanLadder wall = i < 0 ? left : sides[i];
            if (i >= 0 && ((wall.normalX != 0) != alongX || !wall.touches(p.posY + p.motionY) || !PlanMovesCorners.bars(wall, face, p) || PlanMovesCorners.beyond(wall, sides, p, p.posY + p.motionY))) {
                continue;
            }
            int side = wall.normalX + wall.normalZ;
            double most = side * (wall.wall - (alongX ? p.posX : p.posZ) - kept) / push - LEAST_PRESS;
            low = side < 0 ? Math.max(low, -most) : low;
            high = side > 0 ? Math.min(high, most) : high;
        }
        double along = Math.max(low, Math.min(high, alongX ? way[0] : way[1]));
        double most = 1.0 - LEAST_PRESS;
        if (runs) {
            double off = alongX ? face.normalZ * (face.wall - p.posZ - p.motionZ) : face.normalX * (face.wall - p.posX - p.motionX);
            double need = off / push + LEAST_PRESS;
            most = need > LEAST_PRESS && need < 1.0 ? Math.min(most, Math.sqrt(1.0 - need * need)) : most;
        }
        along = Math.max(-most, Math.min(most, along));
        double into = Math.sqrt(1.0 - along * along);
        way[0] = alongX ? along : face.normalX * into;
        way[1] = alongX ? face.normalZ * into : along;
    }

    private static void letGo(PlanLadder face, FastPlayer p, double push, double[] way) {
        if (face == null || !face.climbsAt(p, push * way[0], push * way[1])) {
            return;
        }
        boolean alongX = face.normalX == 0;
        double along = Math.max(-1.0 + LEAST_PRESS, Math.min(1.0 - LEAST_PRESS, alongX ? way[0] : way[1]));
        double off = -Math.sqrt(1.0 - along * along);
        way[0] = alongX ? along : face.normalX * off;
        way[1] = alongX ? face.normalZ * off : along;
    }

    private float facing(double yaw) {
        double before = t == 0 ? origin.yaw : yaws[t - 1];
        return (float) (keepsTurns ? yaw + 360.0 * Math.rint((before - yaw) / 360.0) : yaw);
    }

    private static int eased(int keys, byte how) {
        if (how == STRAIGHT) {
            return keys & ~FastMovement.A;
        }
        if (how == SLANTED) {
            return keys | FastMovement.A;
        }
        return how == SIDEWAYS ? keys & ~FastMovement.W | FastMovement.A : keys & ~(FastMovement.W | FastMovement.A);
    }

    static double turn(int keys) {
        return (keys & FastMovement.A) == 0 ? 0.0 : (keys & FastMovement.W) == 0 ? 90.0 : 45.0;
    }

    private boolean bump(WindowContact contact, FastPlayer p) {
        if (!realWalls || Math.abs(p.posY - contact.bumpHeight) > SAME_HEIGHT) {
            movement.setPosition(p, p.posX, contact.bumpHeight, p.posZ);
            p.motionY = contact.bumpMotion;
            p.onGround = false;
            return true;
        }
        return false;
    }

    private static WindowContact support(WindowContact contact) {
        return contact.lower != null ? contact.lower : contact;
    }

    private FastWorld groundWorld(WindowPlan plan, int at, boolean leaves, boolean steps) {
        WindowContact contact = plan.contact(at);
        if (!leaves || steps) {
            return realWalls ? contact.planeInReal : contact.plane;
        }
        WindowContact next = plan.contact(at + 1);
        if (next.ceiling != null && !contact.slippery()) {
            return realWalls ? next.ceiling.real : next.ceiling.phantom;
        }
        if (next.ceiling != null && !realWalls && contact.roofed != null) {
            return contact.roofed;
        }
        return realWalls && contact.exit == WindowContact.Exit.JUMP ? scene.real : contact.open;
    }

    private FastWorld airWorld(WindowContact contact, FastPlayer p, int hanging, int flown) {
        if (contact.brushes(t)) {
            return contact.rungs;
        }
        if (contact.grabsBare()) {
            if (hanging != 0) {
                return realWalls && contact.ladder.wet() ? scene.real : contact.ladder.bare;
            }
            if (contact.ceiling != null && p.motionY > 0.0 && p.posY <= contact.ceiling.feet + 1.0e-9) {
                return realWalls ? contact.ceiling.real : contact.ceiling.phantom;
            }
            return realWalls ? scene.real : scene.empty;
        }
        if (whole != null && whole.flies(contact)) {
            return whole.flight(contact, t);
        }
        boolean apart = whole != null && whole.covers(contact);
        if (apart && (t < contact.release || contact.endsAtGrab)) {
            return whole.at(contact, t);
        }
        boolean climbed = contact.climbedTo && !apart;
        if (contact.climbedTo && contact.endsAtGrab) {
            return contact.flooded == null ? scene.real : t < contact.ladder.since ? contact.drained : contact.flooded;
        }
        if (contact.ladder != null) {
            if (hanging == 0) {
                return flown == contact.ladder.entry - 1 ? contact.ladder.threshold : contact.ladder.approach;
            }
            return (hanging < 0 || contact.ladder.entersFreely()) && p.posY >= contact.height - 1.0e-9 && p.motionY <= 0.0 ? contact.ladder.falling : contact.ladder.rising;
        }
        WindowContact support = support(contact);
        if (p.motionY <= 0.0 && p.posY >= support.height - 1.0e-9) {
            return climbed ? support.planeOverReal : realWalls ? support.planeInReal : support.plane;
        }
        if (contact.ceiling != null && p.motionY > 0.0 && p.posY <= contact.ceiling.feet + 1.0e-9) {
            return realWalls ? contact.ceiling.real : contact.ceiling.phantom;
        }
        return apart ? whole.at(contact, t) : realWalls || climbed ? scene.real : scene.empty;
    }

    void chain(List<WindowRows.Gate> gates, WindowChain chain) {
        chain.capped = false;
        double dragX = 0.0;
        double dragZ = 0.0;
        for (int i = 0; i < length; i++) {
            FastPlayer a = states[i];
            FastPlayer b = states[i + 1];
            double keepX = Math.abs(a.motionX) < INERTIA ? 0.0 : 1.0;
            double keepZ = Math.abs(a.motionZ) < INERTIA ? 0.0 : 1.0;
            double dx = b.posX - a.posX;
            double dz = b.posZ - a.posZ;
            boolean walls = hitsWalls(i);
            boolean hitX = walls && b.collidedHorizontally && b.motionX == 0.0;
            boolean hitZ = walls && b.collidedHorizontally && b.motionZ == 0.0;
            thrustX[i] = pushed[i] ? pushX(i) : hitX ? pushed(i, true) : dx - keepX * a.motionX;
            thrustZ[i] = pushed[i] ? pushZ(i) : hitZ ? pushed(i, false) : dz - keepZ * a.motionZ;
            boolean slides = SLIDES_HOLD && (b.medium & Movement189.MEDIUM_LADDER) != 0;
            boolean setX = hitX || slides && Math.abs(dx) >= SLIDE;
            boolean setZ = hitZ || slides && Math.abs(dz) >= SLIDE;
            chain.capped |= setX && !hitX || setZ && !hitZ;
            chain.pinnedX[i] = hitX;
            chain.pinnedZ[i] = hitZ;
            chain.freeX[i] = setX ? 0.0 : 1.0;
            chain.freeZ[i] = setZ ? 0.0 : 1.0;
            chain.carryX[i] = setX ? 0.0 : passes(gates, i, true, a.motionX, keepX) * dragX;
            chain.carryZ[i] = setZ ? 0.0 : passes(gates, i, false, a.motionZ, keepZ) * dragZ;
            double drag = drag(a, b);
            dragX = !hitX && Math.abs(dx) > 1.0e-4 ? b.motionX / dx : drag;
            dragZ = !hitZ && Math.abs(dz) > 1.0e-4 ? b.motionZ / dz : drag;
        }
    }

    private boolean hitsWalls(int tick) {
        return realWalls || stop != null || climbsTo[tick] >= 0;
    }

    void linearise(List<WindowRows.Gate> gates) {
        double dragX = 0.0;
        double dragZ = 0.0;
        if (gainX.length <= length) {
            int room = Math.min(MAX_TICKS, length + ROOMY - 1 & -ROOMY);
            gainX = new double[room + 1][room];
            gainZ = new double[room + 1][room];
        }
        for (int t = 0; t < length; t++) {
            Arrays.fill(gainX[t], t, length, 0.0);
            Arrays.fill(gainZ[t], t, length, 0.0);
        }
        for (int i = 0; i < length; i++) {
            FastPlayer a = states[i];
            FastPlayer b = states[i + 1];
            double keepX = Math.abs(a.motionX) < INERTIA ? 0.0 : 1.0;
            double keepZ = Math.abs(a.motionZ) < INERTIA ? 0.0 : 1.0;
            double dx = b.posX - a.posX;
            double dz = b.posZ - a.posZ;
            boolean walls = hitsWalls(i);
            boolean hitX = walls && b.collidedHorizontally && b.motionX == 0.0;
            boolean hitZ = walls && b.collidedHorizontally && b.motionZ == 0.0;
            thrustX[i] = pushed[i] ? pushX(i) : hitX ? pushed(i, true) : dx - keepX * a.motionX;
            thrustZ[i] = pushed[i] ? pushZ(i) : hitZ ? pushed(i, false) : dz - keepZ * a.motionZ;
            double carryX = hitX ? 0.0 : passes(gates, i, true, a.motionX, keepX) * dragX;
            double carryZ = hitZ ? 0.0 : passes(gates, i, false, a.motionZ, keepZ) * dragZ;
            carry(gainX[i], gainX[i + 1], moveX, carryX, i);
            carry(gainZ[i], gainZ[i + 1], moveZ, carryZ, i);
            moveX[i] = hitX ? 0.0 : 1.0;
            moveZ[i] = hitZ ? 0.0 : 1.0;
            gainX[i + 1][i] = moveX[i];
            gainZ[i + 1][i] = moveZ[i];
            double drag = drag(a, b);
            dragX = !hitX && Math.abs(dx) > 1.0e-4 ? b.motionX / dx : drag;
            dragZ = !hitZ && Math.abs(dz) > 1.0e-4 ? b.motionZ / dz : drag;
        }
    }

    private static void carry(double[] before, double[] after, double[] move, double kept, int until) {
        for (int j = 0; j < until; j++) {
            double moved = kept * move[j];
            move[j] = moved;
            after[j] = before[j] + moved;
        }
    }

    void link(int i, double[] out) {
        if (snaps(i)) {
            snapped.copyFrom(states[i]);
            snapped.motionX = snappedX[i] == snapped.posX ? snapped.motionX : 0.0;
            snapped.motionZ = snappedZ[i] == snapped.posZ ? snapped.motionZ : 0.0;
            snapped.posX = snappedX[i];
            snapped.posZ = snappedZ[i];
        }
        FastPlayer a = snaps(i) ? snapped : states[i];
        FastPlayer b = states[i + 1];
        double keepX = Math.abs(a.motionX) < INERTIA ? 0.0 : 1.0;
        double keepZ = Math.abs(a.motionZ) < INERTIA ? 0.0 : 1.0;
        double dx = b.posX - a.posX;
        double dz = b.posZ - a.posZ;
        boolean walls = hitsWalls(i);
        boolean slides = capped && (b.medium & Movement189.MEDIUM_LADDER) != 0;
        boolean slowedX = slides && Math.abs(dx) >= SLIDE;
        boolean slowedZ = slides && Math.abs(dz) >= SLIDE;
        boolean stopsX = walls && b.collidedHorizontally && b.motionX == 0.0 || slowedX && !ignoreInertia;
        boolean stopsZ = walls && b.collidedHorizontally && b.motionZ == 0.0 || slowedZ && !ignoreInertia;
        out[0] = stopsX || i == 0 ? 0.0 : (ignoreInertia ? 1.0 : passes(NO_GATES, i, true, a.motionX, keepX)) * dragged(i - 1, true);
        out[1] = stopsZ || i == 0 ? 0.0 : (ignoreInertia ? 1.0 : passes(NO_GATES, i, false, a.motionZ, keepZ)) * dragged(i - 1, false);
        out[2] = stopsX ? 0.0 : 1.0;
        out[3] = stopsZ ? 0.0 : 1.0;
        out[4] = pushed[i] ? pushX(i) : stopsX || slowedX ? pushed(i, true) : dx - keepX * a.motionX;
        out[5] = pushed[i] ? pushZ(i) : stopsZ || slowedZ ? pushed(i, false) : dz - keepZ * a.motionZ;
    }

    private double pushed(int tick, boolean alongX) {
        FastPlayer a = states[tick];
        if (a.onGround && !GROUND_STOPS || (keys[tick] & (FastMovement.W | FastMovement.A)) == 0) {
            return 0.0;
        }
        double heading = Angles.rad(yaws[tick] - turn(keys[tick]));
        if (a.onGround) {
            return groundPush(tick, alongX, heading) * (alongX ? -StrictMath.sin(heading) : StrictMath.cos(heading));
        }
        double push = a.jumpMovementFactor * ((keys[tick] & FastMovement.SNEAK) != 0 ? SNEAKING : 1.0) * ((keys[tick] & FastMovement.A) == 0 ? 0.98 : 1.0);
        return push * (alongX ? -StrictMath.sin(heading) : StrictMath.cos(heading));
    }

    private double groundPush(int tick, boolean stopsX, double heading) {
        FastPlayer a = states[tick];
        FastPlayer b = states[tick + 1];
        double part = Math.abs(stopsX ? StrictMath.cos(heading) : StrictMath.sin(heading));
        double free = stopsX ? b.motionZ : b.motionX;
        if (part > LEAST_PART && free != 0.0) {
            double before = stopsX ? a.motionZ : a.motionX;
            double moved = stopsX ? b.posZ - a.posZ : b.posX - a.posX;
            return Math.abs(moved - (Math.abs(before) < INERTIA ? 0.0 : before)) / part;
        }
        return (keys[tick] & FastMovement.JUMP) != 0 ? LEAP_PUSH : RUN_PUSH;
    }

    void places(PlanRelax from) {
        for (int t = 1; t <= length; t++) {
            states[t].posX = from.startX[t];
            states[t].posZ = from.startZ[t];
        }
    }

    private double dragged(int i, boolean alongX) {
        FastPlayer a = states[i];
        FastPlayer b = states[i + 1];
        double moved = snaps(i) ? alongX ? b.posX - snappedX[i] : b.posZ - snappedZ[i] : alongX ? b.posX - a.posX : b.posZ - a.posZ;
        double motion = alongX ? b.motionX : b.motionZ;
        boolean hit = hitsWalls(i) && b.collidedHorizontally && motion == 0.0;
        return !hit && Math.abs(moved) > 1.0e-4 ? motion / moved : drag(a, b);
    }

    private static final List<WindowRows.Gate> NO_GATES = Collections.emptyList();

    private double passes(List<WindowRows.Gate> gates, int tick, boolean alongX, double motion, double keep) {
        if (motion == 0.0) {
            return keep;
        }
        if (ignoreInertia) {
            return 1.0;
        }
        for (int i = 0; i < gates.size(); i++) {
            WindowRows.Gate g = gates.get(i);
            if (g.tick == tick && g.alongX == alongX) {
                return g.sign == 0 ? 0.0 : 1.0;
            }
        }
        return keep;
    }

    boolean firstGrab(int tick) {
        for (int i = tick - 1; i > 0 && climbsTo[i] == climbsTo[tick]; i--) {
            if (states[i].collidedHorizontally && (states[i].medium & Movement189.MEDIUM_LADDER) != 0) {
                return false;
            }
        }
        return true;
    }

    List<Integer> grabTicks() {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 1; t < length; t++) {
            if (climbsTo[t] >= 0 && states[t].collidedHorizontally && states[t].motionY > CLIMB_MOTION && firstGrab(t)) {
                out.add(t);
            }
        }
        return out;
    }

    List<Phase> phases() {
        List<Phase> out = new ArrayList<Phase>();
        int from = 0;
        boolean ground = states[0].onGround;
        for (int t = 1; t <= length; t++) {
            boolean open = t < length;
            boolean now = open && states[t].onGround;
            boolean cut = open && (stepsTo[t - 1] >= 0 || climbsTo[t] >= 0 && states[t].collidedHorizontally
                    && !states[t - 1].collidedHorizontally && firstGrab(t));
            if (!open || now != ground || cut) {
                out.add(new Phase(from, t, ground));
                from = t;
                ground = now;
            }
        }
        return out;
    }
}

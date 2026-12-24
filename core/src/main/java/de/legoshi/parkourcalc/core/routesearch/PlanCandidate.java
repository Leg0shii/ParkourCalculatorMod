package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

final class PlanCandidate {

    final WindowPlan plan;
    volatile boolean harvested;
    final int ticks;
    double[][] trail;
    final List<double[][]> others;
    final List<PlanTree.Landing> path;
    final PlanReach.Climb grab;
    final PlanReach.Climb held;
    final PlanLadder ladder;
    final int enters;
    final AtomicInteger touches = new AtomicInteger();
    final Set<PlanRoot> roots = ConcurrentHashMap.newKeySet();
    final PlanLadder beside;
    final PlanLadder then;
    boolean rough;
    double miss = Double.MAX_VALUE;
    double[] start;
    boolean walls;
    WindowSides.Side side;
    boolean finer;
    boolean waited;
    volatile double[] straight;
    boolean uneven;
    List<PlanPress.Start> pressed = Collections.emptyList();
    boolean blocked;
    Boolean fits;
    boolean aside;
    Runnable paid = () -> { };
    double[] pull;
    double[] played;
    double[][] guided;
    double[] steer;
    PlanDraft draft;
    PlanKey twin;
    boolean named;
    static final double SURE_MISS = Double.parseDouble(System.getProperty("pkc.plan.sureMiss", "0"));
    private static final int SURE_ROUNDS = Integer.getInteger("pkc.plan.sureRounds", 2);
    private static final int MOST_STARTS = 8;
    private static final double NEAR = 0.03;
    private static final int PATIENCE = 5;
    private static final int KICK_PATIENCE = 8;
    private static final int CALM_ROUNDS = 2;
    private static final double CLOSE = 3.0e-3;
    private static final double TOUCHING = 1.0e-6;
    static final double NO_ROOM = 1.0e-7;
    private static final int TIGHT_PATIENCE = Integer.getInteger("pkc.plan.tightPatience", 2);
    private static final int NO_ROOM_PATIENCE = Integer.getInteger("pkc.plan.noRoomPatience", 5);
    private static final int TOUCH_REPAIRS = 3;
    private static final int TOUCH_PATIENCE = 60;
    private static final int CLOSE_PATIENCE = 30;
    private static final double POSSIBLE = 1.0e-3;
    private static final int POSSIBLE_PATIENCE = 20;
    private static final double CLOSER = 0.9;

    private static final double REPAIRED = 0.02;
    private static final double SAME_MISS = 0.02;

    private final List<Double> misses = new ArrayList<Double>();
    private int idle;
    private int repairs;
    private int starts;
    volatile boolean closed;
    volatile boolean alongWalls;
    volatile boolean tight;
    private double nearest = Double.MAX_VALUE;
    private boolean close;
    private double[] nearestHeadings;
    private byte[] nearestEased;
    byte[] eased;

    PlanCandidate(WindowPlan plan, PlanDraft draft, PlanMap map) {
        this.plan = plan;
        this.draft = draft;
        this.ticks = draft.ticks;
        this.trail = draft.trail;
        this.others = draft.others;
        this.path = draft.path;
        grab = draft.grab;
        held = map.held == null ? null : draft.climbs[0];
        ladder = grab == null && held == null ? null : map.ladders[(held == null ? grab : held).ladder];
        beside = held == null || held.beside < 0 ? null : map.ladders[held.beside];
        then = held == null || held.then < 0 ? null : map.ladders[held.then];
        enters = grab == null ? Integer.MAX_VALUE : grab.enter;
        plan.maxTicks = grab == null ? plan.maxTicks : ticks;
    }

    static WindowPlan plan(PlanDraft draft, PlanMap map, WindowScene scene) {
        draft.place(map);
        WindowPlan out = new WindowPlan(map.origin.onGround);
        for (int i = 0; i < draft.surfaces.length; i++) {
            double[] at = draft.anchors[i];
            boolean grabs = draft.surfaces[i] < 0;
            double height = grabs ? draft.trail[draft.ticks][2] : map.surfaces[draft.surfaces[i]].height;
            PlanSurface stood = grabs ? null : map.surfaces[draft.surfaces[i]];
            WindowContact c = grabs ? new WindowContact(at[0], height, at[1]) : stood.perch ? PlanLift.contact(scene, stood, at) : scene.contactAt(at[0], height, at[1], draft.bounces[i], stood.slipperiness);
            if (c.kind == null && !grabs) {
                return null;
            }
            if (!grabs && !stood.perch) {
                c.rects = map.standsOn(draft.surfaces[i], c.rects);
            }
            c.ground = draft.ground[i];
            c.quiet = draft.quiet[i];
            int floor = PlanMovesHopLifts.hop(draft.floors[i]);
            int middle = PlanVault.middle(floor);
            int under = Math.max(PlanMovesHopLifts.lower(draft.floors[i]), middle);
            c.lower = under < 0 ? null : scene.contactAt(at[0], map.surfaces[under].height, at[1], false, map.surfaces[under].slipperiness);
            if (floor == PlanVault.LEG) {
                PlanVault.apply(out.contact(i - 1), height);
            } else if (middle >= 0) {
                PlanVault.apply(out.contact(i - 1), map.surfaces[middle].height);
            } else if (PlanMovesDucks.roof(floor)) {
                double[] from = draft.anchors[i - 1];
                PlanHop.under(scene.ceilingAt(draft.roofs[i], from[0], from[1])).apply(out.contact(i - 1));
            } else if (floor <= PlanHop.LEG) {
                map.hops[PlanHop.LEG - floor].apply(out.contact(i - 1));
            }
            if (c.lower != null && c.lower.kind == null) {
                return null;
            }
            if (c.lower != null) {
                c.lower.rects = map.standsOn(under, c.lower.rects);
            }
            c.exit = draft.exits[i];
            PlanReach.Leg leg = draft.legs[i];
            if (PlanMovesPlunges.plunges(leg)) {
                PlanMovesPlunges.apply(leg, c, map, scene);
            } else if (leg != null && leg.brushed != 0L) {
                c.brushed = leg.brushed;
                c.sneaked = leg.sneaked;
                c.rung = map.ladders[leg.rung].column();
                c.rungs = scene.rungs(map.ladders[leg.rung]);
            }
            c.climbedTo = i == 0 && map.held != null;
            c.release = c.climbedTo ? draft.climbs[0].release : 0;
            c.slack = c.climbedTo && !draft.climbs[0].slips() ? draft.climbs[0].slack - 1 : -1;
            c.slipAt = c.climbedTo && draft.climbs[0].slips() ? draft.climbs[0].slack - 1 : -1;
            c.slipTo = c.slipAt < 0 ? -1 : draft.climbs[0].turn - 1;
            if (!Double.isNaN(draft.roofs[i]) && !c.climbedTo && !PlanMovesDucks.roof(floor)) {
                double[] from = i == 0 ? new double[]{map.origin.posX, map.origin.posZ} : draft.anchors[i - 1];
                c.ceiling = scene.ceilingAt(draft.roofs[i], from[0], from[1]);
                if (i > 0 && out.contact(i - 1).slippery()) {
                    out.contact(i - 1).roofed = scene.roofed(c.ceiling, out.contact(i - 1));
                }
            }
            if (grabs) {
                int leave = draft.path.get(draft.path.size() - 1).leg.leave;
                c.endsAtGrab = true;
                c.ladder = catching(draft, map, scene, draft.grab.enter - leave - (i > 0 ? 1 : 0));
                c.ladder.since = c.climbedTo || c.ladder.wet() ? draft.grab.enter : 0;
                c.ladder.bare = c.climbedTo ? null : c.ladder.bare;
                PlanPool into = c.climbedTo && c.ladder.wet() ? map.pools[map.ladders[draft.grab.ladder].pool] : null;
                if (into != null && into != heldPool(map)) {
                    c.drained = scene.drained(into);
                    c.flooded = scene.flooded(into);
                }
            }
            if (c.climbedTo && map.ladders[map.held.ladder].wet() || c.climbedTo && grabs && map.ladders[draft.grab.ladder].wet()) {
                c.jumps = jumps(draft, map);
            }
            if (c.climbedTo && !map.ladders[map.held.ladder].wet()) {
                c.grip = map.ladders[map.held.ladder];
                c.sides = map.sides(map.held.ladder);
                c.beside = draft.climbs[0].beside < 0 ? null : map.ladders[draft.climbs[0].beside];
                c.turn = c.beside == null ? Integer.MAX_VALUE : draft.climbs[0].turn;
                c.then = draft.climbs[0].then < 0 ? null : map.ladders[draft.climbs[0].then];
                c.thenTurn = c.then == null ? Integer.MAX_VALUE : draft.climbs[0].thenTurn;
            }
            if (c.climbedTo && map.ladders[map.held.ladder].wet()) {
                c.kicked = map.ladders[map.held.ladder];
                c.kicks = presses(draft.climbs[0].kicks, c.release);
            }
            out.contacts.add(c);
        }
        return out;
    }

    boolean brushes() {
        for (PlanTree.Landing landing : path) {
            if (landing.leg.brushed != 0L) {
                return true;
            }
        }
        return false;
    }

    private static PlanPool heldPool(PlanMap map) {
        PlanLadder ladder = map.ladders[map.held.ladder];
        return ladder.wet() ? map.pools[ladder.pool] : null;
    }

    synchronized boolean hopeless(int asked) {
        int round = miss < SURE_MISS ? asked + SURE_ROUNDS : asked;
        if (closed || starts >= MOST_STARTS << round && nearest > NEAR) {
            return true;
        }
        int patience = nearest <= NO_ROOM ? NO_ROOM_PATIENCE : nearest <= TOUCHING ? TOUCH_PATIENCE : nearest < CLOSE ? CLOSE_PATIENCE : miss < POSSIBLE ? POSSIBLE_PATIENCE : PATIENCE;
        patience = held != null && ladder.wet() ? Math.min(patience, KICK_PATIENCE) : patience;
        patience = tight ? Math.min(patience, TIGHT_PATIENCE) : patience;
        return idle >= patience << Math.max(0, round - CALM_ROUNDS);
    }

    synchronized boolean repeats(double miss) {
        if (miss <= TOUCHING) {
            return ++repairs > TOUCH_REPAIRS;
        }
        if (miss > REPAIRED) {
            return false;
        }
        for (double known : misses) {
            if (Math.abs(known - miss) < SAME_MISS * known) {
                return true;
            }
        }
        misses.add(miss);
        return false;
    }

    synchronized boolean closeAtLast() {
        boolean now = !close && nearest < CLOSE;
        close |= now;
        return now;
    }

    synchronized int starts() {
        return starts;
    }

    synchronized boolean roomless() {
        return closed || tight && idle >= TIGHT_PATIENCE;
    }

    synchronized int nextStart() {
        return starts++;
    }

    synchronized void failed() {
        idle++;
    }

    private static WindowContact.Ladder catching(PlanDraft draft, PlanMap map, WindowScene scene, int entry) {
        PlanReach.Climb grab = draft.grab;
        PlanLadder ladder = map.ladders[grab.ladder];
        WindowContact.Ladder out = scene.bareLadder(ladder, entry, presses(grab.presses, grab.touch - grab.enter));
        if (ladder.wet()) {
            out.key = FastMovement.JUMP;
            PlanPool pool = map.pools[ladder.pool];
            out.water = pool;
            double[][] trail = draft.trail;
            double y = trail[draft.ticks][2];
            out.dry = pool.blocksKick(y, y - trail[draft.ticks - 1][2]) ? pool.dryRect() : null;
        }
        out.plan = ladder;
        out.touchHeight = draft.trail[draft.ticks][2];
        return out;
    }

    private static boolean[] presses(int pattern, int ticks) {
        boolean[] out = new boolean[ticks];
        for (int i = 0; i < ticks; i++) {
            out[i] = (pattern >> Math.min(i, 31) & 1) != 0;
        }
        return out;
    }

    private static boolean[] jumps(PlanDraft draft, PlanMap map) {
        boolean[] out = new boolean[draft.ticks];
        PlanReach.Climb held = draft.climbs[0];
        if (map.ladders[held.ladder].wet()) {
            System.arraycopy(presses(held.presses, held.release), 0, out, 0, held.release);
        }
        if (draft.grab != null && draft.path.size() == 1 && map.ladders[draft.grab.ladder].wet()) {
            int ticks = draft.grab.touch - draft.grab.enter;
            System.arraycopy(presses(draft.grab.presses, ticks), 0, out, draft.grab.enter, ticks);
        }
        return out;
    }

    synchronized void missed(double worst, double[] headings, byte[] eased) {
        if (worst < nearest * CLOSER) {
            idle = 0;
        }
        if (worst < nearest) {
            nearest = worst;
            nearestHeadings = headings.clone();
            nearestEased = eased.clone();
        }
    }

    synchronized double nearest() {
        return nearest;
    }

    synchronized double[] nearestHeadings(byte[] eased) {
        if (nearestHeadings == null) {
            return null;
        }
        System.arraycopy(nearestEased, 0, eased, 0, eased.length);
        return nearestHeadings.clone();
    }
}

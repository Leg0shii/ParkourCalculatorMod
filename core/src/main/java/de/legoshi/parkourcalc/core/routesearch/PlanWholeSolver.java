package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.Random;

final class PlanWholeSolver {

    interface Judge {
        boolean lands(int[] keys, float[] yaws);
    }

    static final class Piece {
        final WindowRollout rollout;
        final WindowRows rows;
        PlanCandidate plan;
        int from;
        double[] headings = new double[WindowRollout.MAX_TICKS];

        final PlanWholeSides sides = new PlanWholeSides();

        Piece(WindowScene scene, WindowRows.Target target, FastPlayer origin, PlanWholeWorlds worlds) {
            rollout = new WindowRollout(origin, scene);
            rows = new WindowRows(scene, rollout, target);
            rows.margin = MARGIN;
            rows.rest = STOPPED;
            rows.stepsFromEdge = true;
            rows.chosen = sides;
            rollout.whole = worlds;
        }
    }

    private static final boolean TOLD = Boolean.getBoolean("pkc.whole.tree");
    private static final double MARGIN = 2.0e-5;
    static final double PRESSING = MARGIN + 5.0e-9;
    private static final double STILL = 0.005;
    private static final double[] INSIDE = {3.0e-3, 1.0e-3, 3.0e-4};
    private static final double ROOMY = 0.3;
    private static final double CLAMPED = 0.15F - 5.0e-10;
    private static final double INSET = 1.0e-9;
    private static final double DRAG = 0.91F;
    private static final double SOLVED = 2.0e-9;
    private static final double[] HOLDS = {3.0, 1.0, 0.3, 0.1, 0.03, 0.01, 0.003, 0.001, 1.0e-4, 1.0e-5, 1.0e-5, 1.0e-5};
    private static final double[] NEXT = holds();
    private static final int MOST_NODES = Integer.getInteger("pkc.whole.nodes", 200);
    private static final int LEANS = Integer.getInteger("pkc.whole.leans", 8);
    private static final double[] LOOKS = {9.0, 1.0, 30.0, 3.0};
    private static final double AROUND = 1.2;
    private static final int AHEAD = 3;
    private static final double ASIDE = 0.3;
    private static final double FREE = 1.0e-4;
    private static final double HURRY = 1.0e-6;
    private static final double FAR = 0.5;
    private static final double LAST = 0.999;
    private static final double BOOSTED = 0.25;
    private static final double FULL_LEAP = 0.32;
    private static final double BOOST = 0.2F;
    private static final boolean SLANTS = !"false".equals(System.getProperty("pkc.whole.slants"));
    private static final boolean RESTS = !"false".equals(System.getProperty("pkc.whole.rests"));
    private static final double SLANTED = SLANTS ? 0.9347 : 1.0;
    private static final double SLANT = 27.52;
    private static final double WEAK = Double.parseDouble(System.getProperty("pkc.whole.weak", SLANTS ? "0.915" : "0.95"));
    private static final int SECTORS = 5;
    private static final boolean UNHURRIED = !"false".equals(System.getProperty("pkc.whole.unhurried"));
    private static final boolean SPLITS = !"false".equals(System.getProperty("pkc.whole.stands"));
    private static final boolean STOPS_AXES = !"false".equals(System.getProperty("pkc.whole.stopsAxes"));
    private static final double AFLOAT = Double.parseDouble(System.getProperty("pkc.whole.afloat", "0.6"));
    private static final byte WALKS = 1;
    private static final byte WAITS = 2;
    private static final double WALKED = 0.098;
    private static final double SPRINTED_AIR = 0.026;
    private static final double WALKED_AIR = 0.02;
    private static final double AIR_HAIR = 1.0e-4;
    private static final double WALKED_WEAK = 0.95;
    private static final boolean PINCHED = !"false".equals(System.getProperty("pkc.whole.pinched"));
    private static final double NO_ROOM = 1.0e-7;
    private static final double DEPTH = 1.0e-5;
    private static final double TIGHT = 2.0e-5;
    private static final double ROOM = 1.0e-7;
    private static final double SHIFT = 2.0e-3;
    private static final boolean REACHES = !"false".equals(System.getProperty("pkc.whole.reach"));
    private static final double SLACK = Double.parseDouble(System.getProperty("pkc.whole.slack", "1e-3"));
    private static final int LATER = 8;
    private static final int FORCINGS = Integer.getInteger("pkc.whole.forcings", 6);
    private static final double DONE = 3.0e-5;
    private static final int HINTED_NODES = 4;
    private static final double SETTLED = 1.0e-6;
    private static final int OUTER = 4;
    private static final double SAME_MISS = 0.95;
    private static final double FULL = 0.995;
    private static final double PRESSED = 0.98;
    private static final double MOST_TURN = 0.5;
    private static final int TRIES = 8;
    private static final int MOST_STALLS = 12;
    private static final double POLISH_BELOW = 3.0e-4;
    private static final int POLISH_ROUNDS = 200;
    private static final int POLISH_STALL = 60;
    private static final double SINE_CELL = 360.0 / 65536.0;
    private static final double TIES = 1.0e-4;
    private static final double FASTEST = 0.8;
    private static final double FAILED = Double.MAX_VALUE;
    private static final double CUT = 0.999;
    private static final double STOPPED = 0.00499;
    private static final boolean RESTS_PLAYED = !"false".equals(System.getProperty("pkc.whole.restsPlayed"));
    private static final int MOST_CUTS = 3;
    private static final int MOST_AGREED = 12;
    private static final double MOVES = 1.0e-6;
    private static final double AGREED = 1.0e-3;
    private static final boolean AGREES = !"false".equals(System.getProperty("pkc.whole.agrees"));
    private static final int CUT_NODES = 40;
    private static final double SLOW = 0.04;
    private static final double WIDE = 2.0e-2;
    private static final double BESIDE = Double.parseDouble(System.getProperty("pkc.whole.beside", "0.03"));
    private static final int STOP_TRIES = Integer.getInteger("pkc.whole.stopTries", 6);
    private static final boolean STEADY = !"false".equals(System.getProperty("pkc.whole.steady"));
    static final boolean LADDER_LIMIT = !"false".equals(System.getProperty("pkc.whole.ladderLimit"));
    private static final boolean SAME_ROWS = !"false".equals(System.getProperty("pkc.whole.sameRows"));
    private static final boolean CLOSES = !"false".equals(System.getProperty("pkc.whole.close"));
    private static final boolean EDGES = !"false".equals(System.getProperty("pkc.whole.edges"));
    private static final int EDGE_AFTER = Integer.getInteger("pkc.whole.edgeAfter", 0);
    private static final double CLOSE = 2.0e-3;
    private static final double CLOSED = 3.0e-6;
    private static final int CLOSE_PASSES = 3;
    private static final boolean STANDING = !"false".equals(System.getProperty("pkc.whole.standing"));
    private static final int GROUPED = Integer.getInteger("pkc.whole.grouped", 4);
    private static final double HARDLY = 1.0 + 1.0e-6;
    private static final double[] QUICK = {0.1, 0.01, 1.0e-3, 1.0e-4};

    final PlanWholeChain chain = new PlanWholeChain(WindowRollout.MAX_TICKS);
    double worst;
    boolean runs;
    int nodes;
    private double done = DONE;
    boolean proven;
    boolean guesses;
    private boolean leaf;
    private final List<PlanWholeSides.Choice> fixed = new ArrayList<PlanWholeSides.Choice>();
    String failed;
    private int stop;
    private double least;
    private final PlanWholeReach reach = new PlanWholeReach(WindowRollout.MAX_TICKS);
    private final double[][] windows = new double[4][WindowRollout.MAX_TICKS + 1];
    private boolean bounded;
    private final List<PlanWholeSides.Choice> aims = new ArrayList<PlanWholeSides.Choice>();
    private final List<PlanWholeSides.Choice> aimed = new ArrayList<PlanWholeSides.Choice>();
    private final List<PlanWholeSides.Choice> forced = new ArrayList<PlanWholeSides.Choice>();
    private final double[] span = new double[4];
    private final double[] stood = new double[4];
    private final double[] block = new double[4];
    private final double[] lastSpan = new double[4 * (WindowRollout.MAX_TICKS + 1)];
    private final double[] around = new double[4 * 64];
    private final double[] room = new double[4 * 1024];
    long reaches;
    long shut;
    private final List<PlanWholeSides.Choice> kept = new ArrayList<PlanWholeSides.Choice>();
    double[] known;
    long plays;
    long allNodes;
    long passes;
    private final WindowScene scene;
    private final PlanWholeWorlds worlds;
    private final WindowRows.Target target;
    private FastPlayer origin;
    private final Movement189 movement;
    private final List<Piece> pool = new ArrayList<Piece>();
    private final Judge judge;
    private PlanEdgeTry edges;
    private final double[] link = new double[6];
    private final double[] bestX = new double[WindowRollout.MAX_TICKS];
    private final double[] baseX = new double[WindowRollout.MAX_TICKS];
    private final double[] baseZ = new double[WindowRollout.MAX_TICKS];
    private final double[] thrownX = new double[WindowRollout.MAX_TICKS];
    private final double[] thrownZ = new double[WindowRollout.MAX_TICKS];
    private final double[] keptX = new double[WindowRollout.MAX_TICKS];
    private final double[] strong = new double[WindowRollout.MAX_TICKS];
    private final byte[] pace = new byte[WindowRollout.MAX_TICKS];
    private final double[] keptZ = new double[WindowRollout.MAX_TICKS];
    private boolean coasting;
    private final PlanWholeSides.Choice[][] walls = new PlanWholeSides.Choice[2][WindowRollout.MAX_TICKS + 1];
    private boolean walled;
    boolean stops;
    boolean dives;
    boolean stopsTwice;
    boolean slows;
    private boolean closing = CLOSES;
    private boolean closed;
    private boolean splits = SPLITS;
    private final int[] cutAxis = new int[MOST_CUTS + MOST_AGREED];
    private final int[] cutTick = new int[MOST_CUTS + MOST_AGREED];
    private int cuts;
    private double lowest;
    private final double[][] stopGains = new double[2][WindowRollout.MAX_TICKS];
    long stopped;
    private final PlanWholeStops beside = new PlanWholeStops();
    private final double[] pushedX = new double[WindowRollout.MAX_TICKS];
    private final double[] pushedZ = new double[WindowRollout.MAX_TICKS];
    private final double[] strength = new double[WindowRollout.MAX_TICKS];
    private final double[] heldX = new double[WindowRollout.MAX_TICKS];
    private final double[] heldZ = new double[WindowRollout.MAX_TICKS];
    private final double[] leafX = new double[WindowRollout.MAX_TICKS + 1];
    private final double[] leafZ = new double[WindowRollout.MAX_TICKS + 1];
    final double[] pathX = new double[WindowRollout.MAX_TICKS + 1];
    final double[] pathZ = new double[WindowRollout.MAX_TICKS + 1];
    private final double[] stopX = new double[WindowRollout.MAX_TICKS];
    private final double[] stopZ = new double[WindowRollout.MAX_TICKS];
    private Hint hint;
    private final double[] pinX = new double[WindowRollout.MAX_TICKS];
    private final double[] pinZ = new double[WindowRollout.MAX_TICKS];
    private final double[] bestZ = new double[WindowRollout.MAX_TICKS];
    private int count;
    private boolean atRoot;
    private int ticks;

    PlanWholeSolver(WindowScene scene, WindowRows.Target target, FastPlayer origin, Judge judge) {
        this.scene = scene;
        this.worlds = new PlanWholeWorlds(scene);
        this.target = target;
        this.origin = origin;
        this.judge = judge;
        this.movement = Movement189.on(scene.empty);
    }

    void startAt(FastPlayer start) {
        origin = start;
        for (Piece piece : pool) {
            piece.rollout.startAt(start);
        }
        if (edges != null) {
            edges.startAt(start, 0);
        }
    }

    long sims() {
        long sum = edges == null ? 0L : edges.work();
        for (Piece piece : pool) {
            sum += piece.rollout.ticks;
        }
        return sum;
    }

    void take(List<PlanCandidate> plans) {
        count = plans.size();
        ticks = 0;
        for (int i = 0; i < count; i++) {
            if (pool.size() == i) {
                pool.add(new Piece(scene, target, origin, worlds));
            }
            Piece piece = pool.get(i);
            piece.plan = plans.get(i);
            piece.from = ticks;
            piece.rows.offset = ticks;
            piece.sides.from = ticks;
            piece.sides.made.clear();
            piece.sides.open = false;
            piece.rows.anyMotion = piece.plan.grab != null;
            Arrays.fill(piece.rollout.eased, (byte) 0);
            piece.rollout.realWalls = false;
            piece.rollout.heights = heights(piece.plan);
            if (known != null) {
                System.arraycopy(known, ticks, piece.headings, 0, piece.plan.ticks);
            }
            ticks += piece.plan.ticks;
        }
    }

    private static double[] heights(PlanCandidate plan) {
        if (plan.held == null || plan.ladder.wet()) {
            return null;
        }
        double[] out = new double[plan.ticks + 1];
        for (int t = 0; t < out.length; t++) {
            out[t] = plan.trail[t][2];
        }
        return out;
    }

    boolean begin(List<PlanCandidate> plans) {
        take(plans);
        for (Piece piece : pool) {
            piece.rollout.runs(runs);
            Arrays.fill(piece.rollout.eased, (byte) 0);
        }
        if (known == null) {
            for (int i = 0; i < count; i++) {
                toward(pool.get(i));
            }
        }
        apart(true);
        try {
            return play();
        } finally {
            apart(false);
        }
    }

    private static void toward(Piece piece) {
        double[][] trail = piece.plan.trail;
        PlanReach.Climb held = piece.plan.held != null && piece.plan.ladder.wet() ? null : piece.plan.held;
        for (int t = 0; t < piece.plan.ticks; t++) {
            double[] to = trail[Math.min(piece.plan.ticks, t + AHEAD)];
            double x = to[0] - trail[t][0];
            double z = to[1] - trail[t][1];
            if (held != null && t < held.release) {
                PlanLadder on = piece.plan.ladder;
                PlanLadder beside = piece.plan.beside;
                boolean turned = beside != null && t >= held.turn;
                x = beside == null ? on.normalX : turned ? beside.normalX + ASIDE * on.normalX : ASIDE * on.normalX + beside.normalX;
                z = beside == null ? on.normalZ : turned ? beside.normalZ + ASIDE * on.normalZ : ASIDE * on.normalZ + beside.normalZ;
            }
            piece.headings[t] = Angles.deg(Math.atan2(-x, z));
        }
    }

    int ticks() {
        return ticks;
    }

    boolean unplayed() {
        return worst == FAILED;
    }

    void forget() {
        for (int i = 0; i < count; i++) {
            pool.get(i).rollout.forget();
        }
    }

    boolean plays() {
        forget();
        follow(LOOKS[0]);
        forget();
        return play();
    }

    private boolean play() {
        plays++;
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            if (i > 0) {
                Piece before = pool.get(i - 1);
                piece.rollout.startAt(touching(before.rollout.states[before.plan.ticks], wall(before), piece));
            }
            if (!piece.rollout.play(piece.plan.plan, piece.headings) || piece.rollout.length != piece.plan.ticks) {
                failed = i + ":" + piece.rollout.player().describe();
                return false;
            }
        }
        return true;
    }

    private static PlanLadder wall(Piece piece) {
        return piece.plan.plan.contact(piece.plan.plan.size() - 1).ladder.plan;
    }

    private static double[] clear(PlanLadder wall, Piece piece, double y) {
        double[] side = wall.wet() ? wall.wholeAt(y) : wall.tangent();
        PlanLadder beside = PlanWholeWorlds.APART ? piece.plan.beside : null;
        if (beside != null && (beside.normalX != 0) != (wall.normalX != 0)) {
            side = side.clone();
            if (beside.normalX + beside.normalZ < 0) {
                side[0] = Math.max(side[0], beside.wall);
            } else {
                side[1] = Math.min(side[1], beside.wall);
            }
        }
        return side;
    }

    private FastPlayer touching(FastPlayer end, PlanLadder wall, Piece piece) {
        FastPlayer p = end.copy();
        double[] side = clear(wall, piece, p.posY);
        p.posX = wall.normalX != 0 ? p.posX : Math.max(side[0] + INSET, Math.min(side[1] - INSET, p.posX));
        p.posZ = wall.normalZ != 0 || wall.wet() ? p.posZ : Math.max(side[0] + INSET, Math.min(side[1] - INSET, p.posZ));
        movement.setPosition(p, wall.normalX != 0 ? wall.wall : p.posX, p.posY, wall.normalZ != 0 ? wall.wall : p.posZ);
        p.motionX = wall.normalX != 0 ? 0.0 : p.motionX;
        p.motionZ = wall.normalZ != 0 ? 0.0 : p.motionZ;
        p.motionY = wall.wet() ? PlanPool.KICK : PlanReach.CLIMB;
        p.collidedHorizontally = true;
        return p;
    }

    private void load(boolean free, boolean planned) {
        chain.n = ticks;
        double moveX = 0.0;
        double moveZ = 0.0;
        double x = 0.0;
        double z = 0.0;
        int t = 0;
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            WindowRollout r = piece.rollout;
            PlanLadder wall = i == 0 ? null : wall(pool.get(i - 1));
            for (int j = 0; j < r.length && t < ticks; j++, t++) {
                FastPlayer a = r.states[j];
                FastPlayer b = r.states[j + 1];
                r.ignoreInertia = free;
                r.capped = LADDER_LIMIT;
                r.link(j, link);
                r.ignoreInertia = false;
                r.capped = false;
                boolean joint = i > 0 && j == 0;
                PlanLadder pressed = joint ? wall : r.snaps(j) ? piece.plan.plan.contact(0).kicked : null;
                pinX[t] = pressed != null && pressed.wet() && pressed.normalX != 0 ? pressed.wall : Double.NaN;
                pinZ[t] = pressed != null && pressed.wet() && pressed.normalZ != 0 ? pressed.wall : Double.NaN;
                double drag = joint && wall.wet() ? PlanPool.DRAG : DRAG;
                chain.keepX[t] = pressed != null && pressed.normalX != 0 ? 0.0 : 1.0;
                chain.keepZ[t] = pressed != null && pressed.normalZ != 0 ? 0.0 : 1.0;
                chain.carryX[t] = chain.keepX[t] == 0.0 ? 0.0 : joint ? link[2] * carried(a.motionX, drag) : link[0];
                chain.carryZ[t] = chain.keepZ[t] == 0.0 ? 0.0 : joint ? link[3] * carried(a.motionZ, drag) : link[1];
                chain.pushX[t] = link[2];
                chain.pushZ[t] = link[3];
                chain.nearX[t] = link[4];
                chain.nearZ[t] = link[5];
                chain.radius[t] = Math.sqrt(link[4] * link[4] + link[5] * link[5]);
                boolean ladder = (b.medium & Movement189.MEDIUM_LADDER) != 0 || planned && letsGo(piece, j);
                if (!free && ladder && Math.abs(b.posX - a.posX) >= CLAMPED) {
                    chain.carryX[t] = 0.0;
                    chain.pushX[t] = 0.0;
                }
                if (!free && ladder && Math.abs(b.posZ - a.posZ) >= CLAMPED) {
                    chain.carryZ[t] = 0.0;
                    chain.pushZ[t] = 0.0;
                }
                chain.slides[t] = ladder;
                if (planned && piece.plan.held != null && !piece.plan.ladder.wet() && j < piece.plan.held.release && !slack(piece, j)) {
                    climbing(piece, j, t, link);
                }
                if (t == 0) {
                    chain.freeX[0] = a.posX;
                    chain.freeZ[0] = a.posZ;
                }
                moveX = chain.carryX[t] * moveX + chain.pushX[t] * chain.nearX[t];
                moveZ = chain.carryZ[t] * moveZ + chain.pushZ[t] * chain.nearZ[t];
                x = chain.keepX[t] * x + moveX;
                z = chain.keepZ[t] * z + moveZ;
                chain.freeX[t + 1] = b.posX - x;
                chain.freeZ[t + 1] = b.posZ - z;
            }
        }
        chain.uncut();
    }

    private static boolean slack(Piece piece, int j) {
        PlanReach.Climb held = piece.plan.held;
        return piece.rollout.runs() && held != null && !held.slips() && held.slack > 0 && j == held.slack - 1;
    }

    private static boolean letsGo(Piece piece, int j) {
        PlanLadder ladder = piece.plan.ladder;
        if (piece.plan.held == null || j != piece.plan.held.release && !slack(piece, j) || ladder.wet()) {
            return false;
        }
        int feet = WindowScene.floor(piece.rollout.states[j].posY);
        return feet >= ladder.low && feet <= ladder.high;
    }

    private void coast(Node node) {
        System.arraycopy(baseX, 0, chain.carryX, 0, ticks);
        System.arraycopy(baseZ, 0, chain.carryZ, 0, ticks);
        System.arraycopy(thrownX, 0, chain.pushX, 0, ticks);
        System.arraycopy(thrownZ, 0, chain.pushZ, 0, ticks);
        System.arraycopy(keptX, 0, chain.keepX, 0, ticks);
        System.arraycopy(keptZ, 0, chain.keepZ, 0, ticks);
        System.arraycopy(strong, 0, chain.radius, 0, ticks);
        FastPlayer start = pool.get(0).rollout.states[0];
        chain.freeX[0] = start.posX;
        chain.freeZ[0] = start.posZ;
        double x = 0.0;
        double z = 0.0;
        chain.uncut();
        for (int c = 0; c < cuts; c++) {
            int axis = cutAxis[c];
            int t = cutTick[c];
            double[] carry = axis == 0 ? chain.carryX : chain.carryZ;
            chain.cut(axis, t - 1, CUT * STILL / carry[t]);
            carry[t] = 0.0;
        }
        for (int t = 0; t < ticks; t++) {
            x = t == 0 ? start.motionX : chain.carryX[t] * x;
            z = t == 0 ? start.motionZ : chain.carryZ[t] * z;
            for (Node at = node; at.before != null; at = at.before) {
                PlanWholeSides.Choice c = at.choice;
                if (c.rect == null && c.aim == null && c.tick == t) {
                    if (c.side < PlanWholeSides.NORTH) {
                        chain.carryX[t] = 0.0;
                        chain.pushX[t] = 0.0;
                        x = c.side == PlanWholeSides.WEST ? -PlanWholeChain.SLIDE : PlanWholeChain.SLIDE;
                    } else {
                        chain.carryZ[t] = 0.0;
                        chain.pushZ[t] = 0.0;
                        z = c.side == PlanWholeSides.NORTH ? -PlanWholeChain.SLIDE : PlanWholeChain.SLIDE;
                    }
                }
            }
            boolean alongX = walls[0][t] != null && chain.keepX[t] != 0.0;
            boolean alongZ = walls[1][t] != null && chain.keepZ[t] != 0.0;
            if (alongX) {
                chain.keepX[t] = 0.0;
                chain.carryX[t] = 0.0;
                x = 0.0;
            }
            if (alongZ) {
                chain.keepZ[t] = 0.0;
                chain.carryZ[t] = 0.0;
                z = 0.0;
            }
            if ((alongX || alongZ) && chain.radius[t] > BOOSTED) {
                chain.radius[t] -= BOOST;
            }
            chain.freeX[t + 1] = alongX ? edge(0, t) : chain.keepX[t] == 0.0 ? Double.isNaN(pinX[t]) ? walls(t).posX : pinX[t] : chain.freeX[t] + x;
            chain.freeZ[t + 1] = alongZ ? edge(1, t) : chain.keepZ[t] == 0.0 ? Double.isNaN(pinZ[t]) ? walls(t).posZ : pinZ[t] : chain.freeZ[t] + z;
        }
    }

    private double edge(int axis, int t) {
        return walls[axis][t].rect[walls[axis][t].side];
    }

    private double before(int axis, int t) {
        double past = edge(axis, t) - (axis == 0 ? chain.placeX[t] : chain.placeZ[t]);
        return Math.max(0.0, walls[axis][t].side % 2 == 0 ? past : -past);
    }

    private FastPlayer walls(int t) {
        for (int i = count - 1; i >= 0; i--) {
            Piece piece = pool.get(i);
            if (t >= piece.from) {
                return piece.rollout.states[t - piece.from + 1];
            }
        }
        throw new IllegalStateException("no piece at " + t);
    }

    private PlanWholeSides.Choice tooFast() {
        for (int t = 1; coasting && t < ticks; t++) {
            if (chain.slides[t]) {
                double x = chain.pushX[t] == 0.0 ? 0.0 : chain.placeX[t + 1] - chain.placeX[t];
                double z = chain.pushZ[t] == 0.0 ? 0.0 : chain.placeZ[t + 1] - chain.placeZ[t];
                if (Math.max(Math.abs(x), Math.abs(z)) > PlanWholeChain.SLIDE - HURRY) {
                    return new PlanWholeSides.Choice(t, null, Math.abs(x) > Math.abs(z) ? x < 0.0 ? PlanWholeSides.WEST : PlanWholeSides.EAST : z < 0.0 ? PlanWholeSides.NORTH : PlanWholeSides.SOUTH);
                }
            }
        }
        return null;
    }

    private void climbing(Piece piece, int j, int t, double[] link) {
        PlanLadder on = piece.plan.ladder;
        PlanLadder beside = piece.plan.beside;
        boolean turned = beside != null && j >= piece.plan.held.turn;
        boolean fixedX = (turned ? beside : on).normalX != 0;
        chain.pushX[t] = fixedX ? 0.0 : 1.0;
        chain.pushZ[t] = fixedX ? 1.0 : 0.0;
        chain.carryX[t] = fixedX ? 0.0 : link[0] == 0.0 ? DRAG : link[0];
        chain.carryZ[t] = !fixedX ? 0.0 : link[1] == 0.0 ? DRAG : link[1];
        if (j == 0) {
            chain.carryX[t] = fixedX ? 0.0 : DRAG;
            chain.carryZ[t] = fixedX ? DRAG : 0.0;
        }
        boolean pinned = turned || slack(piece, j - 1);
        if (pinned && fixedX) {
            chain.keepX[t] = 0.0;
        } else if (pinned) {
            chain.keepZ[t] = 0.0;
        }
    }

    private static double[] holds() {
        String[] text = System.getProperty("pkc.whole.holds", "3,1,0.3,0.1,0.03,0.01,0.003,0.001,1e-4,1e-5,1e-5,1e-5").split(",");
        double[] out = new double[text.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = Double.parseDouble(text[i]);
        }
        return out;
    }

    private static double carried(double motion, double drag) {
        return Math.abs(motion) < STILL ? 0.0 : drag;
    }

    private double collect() {
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            piece.sides.forget();
            piece.rows.collect(piece.plan.plan);
            if (walled) {
                piece.sides.stops(piece.rows, piece.rollout.states);
            }
            keepOnRungs(piece);
            if (i + 1 < count) {
                goesOn(piece, pool.get(i + 1));
            }
            sum += piece.rows.cost();
        }
        for (int t = 1; walled && t <= ticks; t++) {
            for (int axis = 0; axis < 2; axis++) {
                double before = walls[axis][t] == null ? 0.0 : before(axis, t);
                sum += before * before;
            }
        }
        return sum;
    }

    private static void goesOn(Piece piece, Piece next) {
        PlanLadder wall = next.plan.ladder;
        if (!wall.wet()) {
            return;
        }
        int t = piece.plan.ticks;
        FastPlayer p = piece.rollout.states[t];
        double[] pool = wall.column();
        boolean alongX = wall.normalX == 0;
        double at = alongX ? p.posX : p.posZ;
        double low = pool[alongX ? 0 : 2];
        double high = pool[alongX ? 1 : 3];
        boolean across = wall.wall > pool[alongX ? 2 : 0] && wall.wall < pool[alongX ? 3 : 1];
        if (next.plan.held.release > 0) {
            piece.rows.add(t, alongX ? -1 : 0, alongX ? 0 : -1, low - at);
            piece.rows.add(t, alongX ? 1 : 0, alongX ? 0 : 1, at - high);
        } else if (across && wall.floods(p.posY)) {
            double[] to = next.plan.trail[Math.min(next.plan.ticks, AHEAD)];
            int side = low + high > 2.0 * (alongX ? to[0] : to[1]) ? 1 : -1;
            piece.rows.add(t, alongX ? side : 0, alongX ? 0 : side, side > 0 ? at - low : high - at);
        }
        piece.rows.lids(wall, t, next.rollout.states[1].posY);
    }

    private static void keepOnRungs(Piece piece) {
        if (piece.plan.held == null || piece.plan.ladder.wet()) {
            return;
        }
        PlanLadder ladder = piece.plan.ladder;
        double[] cell = ladder.column();
        PlanLadder beside = piece.plan.beside;
        for (int t = 1; beside != null && t < Math.min(piece.plan.held.turn, piece.plan.ticks); t++) {
            FastPlayer p = piece.rollout.states[t];
            piece.rows.add(t, beside.normalX, beside.normalZ, beside.normalX != 0 ? beside.normalX * (p.posX - beside.wall) - piece.rows.margin : beside.normalZ * (p.posZ - beside.wall) - piece.rows.margin);
        }
        for (int t = 1; t <= Math.min(piece.plan.held.release, piece.plan.ticks - 1); t++) {
            FastPlayer p = piece.rollout.states[t];
            if (ladder.normalX == 0 || piece.plan.beside != null) {
                piece.rows.add(t, -1, 0, cell[0] - p.posX);
                piece.rows.add(t, 1, 0, p.posX - cell[1]);
            }
            if (ladder.normalZ == 0 || piece.plan.beside != null) {
                piece.rows.add(t, 0, -1, cell[2] - p.posZ);
                piece.rows.add(t, 0, 1, p.posZ - cell[3]);
            }
        }
    }

    private void limits() {
        limits(true);
    }

    private void limits(boolean drifting) {
        chain.open();
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            WindowRows rows = piece.rows;
            for (int k = 0; k < rows.count; k++) {
                if (rows.lead[k] != 0.0 || rows.drifts[k] && !drifting) {
                    continue;
                }
                FastPlayer p = piece.rollout.states[rows.tick[k]];
                boolean alongX = rows.normalX[k] != 0.0;
                if (walled && walls[alongX ? 0 : 1][piece.from + rows.tick[k]] != null) {
                    continue;
                }
                double normal = alongX ? rows.normalX[k] : rows.normalZ[k];
                chain.limit(piece.from + rows.tick[k], alongX, normal > 0.0, normal * (alongX ? p.posX : p.posZ) - rows.value[k]);
            }
        }
        for (int t = 1; walled && t <= ticks; t++) {
            for (int axis = 0; axis < 2; axis++) {
                if (walls[axis][t] != null) {
                    boolean upper = walls[axis][t].side % 2 != 0;
                    chain.limit(t, axis == 0, upper, upper ? edge(axis, t) : -edge(axis, t));
                }
            }
        }
    }

    private void place() {
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            for (int t = 1; t <= piece.plan.ticks && piece.from + t <= ticks; t++) {
                int at = piece.from + t;
                piece.rollout.states[t].posX = walled && walls[0][at] != null ? edge(0, at) : chain.placeX[at];
                piece.rollout.states[t].posZ = walled && walls[1][at] != null ? edge(1, at) : chain.placeZ[at];
            }
            if (i + 1 < count) {
                PlanLadder wall = wall(piece);
                FastPlayer next = pool.get(i + 1).rollout.states[0];
                next.posX = wall.normalX != 0 ? wall.wall : piece.rollout.states[piece.plan.ticks].posX;
                next.posZ = wall.normalZ != 0 ? wall.wall : piece.rollout.states[piece.plan.ticks].posZ;
            }
        }
    }

    double relax() {
        return relax(Math.sqrt(FAILED));
    }

    double inside(List<PlanCandidate> plans) {
        for (double margin : INSIDE) {
            margins(margin);
            try {
                if (begin(plans) && relax() < ROOMY * margin) {
                    return margin;
                }
            } finally {
                margins(MARGIN);
            }
        }
        begin(plans);
        relax();
        return 0.0;
    }

    static final class Hint {
        final List<PlanWholeSides.Choice> sides;
        final List<PlanWholeSides.Choice> aims;

        Hint(List<PlanWholeSides.Choice> sides, List<PlanWholeSides.Choice> aims) {
            this.sides = new ArrayList<PlanWholeSides.Choice>(sides);
            this.aims = new ArrayList<PlanWholeSides.Choice>(aims);
        }
    }

    Hint hint() {
        return new Hint(kept, aimed);
    }

    boolean fits(int tick, double most, Hint first) {
        hint = new Hint(first.sides, first.aims);
        hint.sides.removeIf(c -> c.tick > tick);
        hint.aims.removeIf(c -> c.tick >= tick);
        try {
            return relaxTo(tick, most) <= most;
        } finally {
            hint = null;
        }
    }

    double atRoot(int tick, double most) {
        atRoot = REACHES;
        try {
            return REACHES ? relaxTo(tick, most) : Double.NaN;
        } finally {
            atRoot = false;
        }
    }

    double slowed(double most) {
        slows = true;
        try {
            double miss = relax();
            return miss < most ? miss : FAILED;
        } finally {
            slows = false;
        }
    }

    double relaxTo(int tick, double most) {
        Piece piece = pool.get(count - 1);
        ticks = tick;
        done = most;
        piece.rows.until = tick - piece.from;
        try {
            return relax(most);
        } finally {
            piece.rows.until = Integer.MAX_VALUE;
            done = DONE;
            ticks = 0;
            for (int i = 0; i < count; i++) {
                ticks += pool.get(i).plan.ticks;
            }
        }
    }

    double relax(double most) {
        apart(true);
        try {
            return relaxed(most);
        } finally {
            apart(false);
        }
    }

    boolean beside() {
        return lowest < BESIDE * BESIDE;
    }

    private void apart(boolean on) {
        if (worlds.flights != (on && PlanWholeWorlds.APART)) {
            worlds.flights = on && PlanWholeWorlds.APART;
            pool.get(0).rollout.startAt(origin);
        }
    }

    private double relaxed(double most) {
        double best = FAILED;
        proven = false;
        nodes = 0;
        least = FAILED;
        lowest = FAILED;
        kept.clear();
        aimed.clear();
        if (hint != null) {
            kept.addAll(hint.sides);
            aimed.addAll(hint.aims);
        }
        cuts = 0;
        for (int outer = 0; outer < OUTER; outer++) {
            if (!play()) {
                return best;
            }
            coasting = outer == 0 && known == null;
            load(coasting, true);
            System.arraycopy(chain.carryX, 0, baseX, 0, ticks);
            System.arraycopy(chain.carryZ, 0, baseZ, 0, ticks);
            System.arraycopy(chain.pushX, 0, thrownX, 0, ticks);
            System.arraycopy(chain.pushZ, 0, thrownZ, 0, ticks);
            System.arraycopy(chain.keepX, 0, keptX, 0, ticks);
            System.arraycopy(chain.keepZ, 0, keptZ, 0, ticks);
            System.arraycopy(chain.radius, 0, strong, 0, ticks);
            opened(true);
            fixed.clear();
            fixed.addAll(kept);
            aims.clear();
            aims.addAll(aimed);
            choose(new Node(null, null));
            chain.afresh();
            if (coasting) {
                chain.follow();
                place();
            }
            collect();
            least = most * most;
            stop = nodes + (hint != null ? HINTED_NODES : MOST_NODES);
            leaf = false;
            bounded = false;
            Node root = new Node(null, null);
            if (REACHES) {
                limits(false);
                windows();
                if (!forces(root)) {
                    proven = true;
                    best = coasting ? Math.min(best, besideWalls()) : best;
                    opened(false);
                    return best;
                }
                if (atRoot) {
                    opened(false);
                    return Double.NaN;
                }
                if (!forced.isEmpty()) {
                    root.forced = forced.toArray(new PlanWholeSides.Choice[0]);
                    choose(root);
                    collect();
                }
            }
            branch(root, settle(HOLDS));
            if (coasting && leaf && slows && least > done * done) {
                slowed();
            }
            if (coasting && leaf && slows && AGREES && least < AGREED * AGREED) {
                agree(AGREED);
            }
            double miss = Math.sqrt(least);
            if (!leaf) {
                best = coasting && proven ? Math.min(best, besideWalls()) : best;
                opened(false);
                return best;
            }
            for (Piece piece : pool) {
                piece.sides.made.clear();
            }
            for (PlanWholeSides.Choice c : kept) {
                pieceAt(c.tick).sides.made.add(c);
            }
            opened(false);
            boolean settled = walled || cuts > 0 || miss > SAME_MISS * best || miss < done;
            best = Math.min(best, miss);
            if (miss <= best) {
                ease();
                settle();
            }
            steer(0);
            if (settled) {
                break;
            }
        }
        return best;
    }

    private void ease() {
        for (PlanWholeSides.Choice c : aimed) {
            if (c.aim.length < 2) {
                Piece piece = pieceOf(c.tick);
                piece.rollout.eased[c.tick - piece.from] = c.aim.length == 1 || Far.of(bestX[c.tick], bestZ[c.tick]) < 0.5 * WALKED ? WindowRollout.RELEASED : WindowRollout.SIDEWAYS;
            }
        }
        for (int t = 0; SLANTS && t < ticks; t++) {
            double share = strong[t] > FULL_LEAP ? Far.of(bestX[t], bestZ[t]) / strong[t] : 1.0;
            Piece piece = pieceOf(t);
            if (share > 0.5 && share < 0.5 * (1.0 + SLANTED) && piece.rollout.eased[t - piece.from] == 0) {
                piece.rollout.eased[t - piece.from] = WindowRollout.SLANTED;
            }
        }
    }

    private Piece pieceOf(int tick) {
        int i = count - 1;
        while (tick < pool.get(i).from) {
            i--;
        }
        return pool.get(i);
    }

    private boolean rest() {
        boolean any = false;
        for (int t = 0; t < ticks; t++) {
            Piece piece = pieceOf(t);
            int j = t - piece.from;
            if (piece.rollout.eased[j] != 0 || strength[t] <= 0.0 || strength[t] > BOOSTED || heldX[t] != 0.0 || heldZ[t] != 0.0 || piece.plan.held != null && j < piece.plan.held.release) {
                continue;
            }
            double push = Far.of(pushedX[t], pushedZ[t]);
            if (!piece.rollout.states[j].onGround) {
                if (push < AFLOAT * strength[t]) {
                    piece.rollout.eased[j] = WindowRollout.RELEASED;
                    strength[t] = 0.0;
                    any = true;
                }
                continue;
            }
            if (strength[t] <= WALKED) {
                continue;
            }
            if (push < 0.5 * (WALKED + strength[t])) {
                boolean walks = push > 0.5 * WALKED;
                piece.rollout.eased[j] = walks ? WindowRollout.SIDEWAYS : WindowRollout.RELEASED;
                strength[t] = walks ? WALKED : 0.0;
                any = true;
            }
        }
        return any;
    }

    byte[] eased() {
        byte[] out = new byte[ticks];
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            System.arraycopy(piece.rollout.eased, 0, out, piece.from, piece.plan.ticks);
        }
        return out;
    }

    private void slowed() {
        for (int more = 0; more < MOST_CUTS && least > done * done; more++) {
            chain.follow();
            double[] x = Arrays.copyOf(chain.stepX, ticks + 1);
            double[] z = Arrays.copyOf(chain.stepZ, ticks + 1);
            int bestAxis = -1;
            int bestTick = -1;
            double before = least;
            double[] thrustX = Arrays.copyOf(bestX, ticks);
            double[] thrustZ = Arrays.copyOf(bestZ, ticks);
            double bar = stopBar(x, z);
            for (int t = 1; t < ticks; t++) {
                for (int axis = 0; axis < 2; axis++) {
                    if (!mayStop(axis, t, axis == 0 ? x[t] : z[t]) || stopGains[axis][t] < bar) {
                        continue;
                    }
                    stopAt(axis, t, thrustX, thrustZ);
                    cuts--;
                    if (least < before) {
                        before = least;
                        bestAxis = axis;
                        bestTick = t;
                    }
                }
            }
            if (bestAxis < 0) {
                break;
            }
            cutAxis[cuts] = bestAxis;
            cutTick[cuts] = bestTick;
            cuts++;
            choose(new Node(null, null));
            System.arraycopy(bestX, 0, chain.thrustX, 0, ticks);
            System.arraycopy(bestZ, 0, chain.thrustZ, 0, ticks);
            chain.follow();
        }
    }

    private boolean mayStop(int axis, int t, double step) {
        double carry = axis == 0 ? baseX[t] : baseZ[t];
        double keep = axis == 0 ? keptX[t] : keptZ[t];
        return carry != 0.0 && keep != 0.0 && Math.abs(step) <= SLOW && !known(axis, t);
    }

    private double stopBar(double[] x, double[] z) {
        chain.stopGains(stopGains[0], stopGains[1]);
        double[] top = new double[2 * ticks];
        int found = 0;
        for (int t = 1; t < ticks; t++) {
            for (int axis = 0; axis < 2; axis++) {
                if (mayStop(axis, t, axis == 0 ? x[t] : z[t])) {
                    top[found++] = stopGains[axis][t];
                }
            }
        }
        Arrays.sort(top, 0, found);
        return found > STOP_TRIES ? top[found - STOP_TRIES] : -Double.MAX_VALUE;
    }

    private void stopAt(int axis, int t, double[] thrustX, double[] thrustZ) {
        cutAxis[cuts] = axis;
        cutTick[cuts] = t;
        cuts++;
        Node node = new Node(null, null);
        choose(node);
        if (forces(node)) {
            if (!forced.isEmpty()) {
                node.forced = forced.toArray(new PlanWholeSides.Choice[0]);
                choose(node);
            }
            System.arraycopy(thrustX, 0, chain.thrustX, 0, ticks);
            System.arraycopy(thrustZ, 0, chain.thrustZ, 0, ticks);
            chain.follow();
            place();
            collect();
            stop = nodes + CUT_NODES;
            branch(node, settle(NEXT));
        }
    }

    private void agree(double most) {
        boolean[][] asked = new boolean[2][ticks];
        for (int t = 1; t < ticks && cuts < cutAxis.length; t++) {
            for (int axis = 0; axis < 2 && cuts < cutAxis.length; axis++) {
                chain.follow();
                double carry = axis == 0 ? baseX[t] : baseZ[t];
                double keep = axis == 0 ? keptX[t] : keptZ[t];
                double speed = Math.abs(carry * (axis == 0 ? chain.stepX[t] : chain.stepZ[t]));
                if (asked[axis][t] || keep == 0.0 || speed < MOVES || speed >= STILL || known(axis, t)) {
                    continue;
                }
                asked[axis][t] = true;
                double was = least;
                double[] thrustX = Arrays.copyOf(bestX, ticks);
                double[] thrustZ = Arrays.copyOf(bestZ, ticks);
                least = most * most;
                stopAt(axis, t, thrustX, thrustZ);
                if (least >= most * most) {
                    cuts--;
                    least = was;
                }
                choose(new Node(null, null));
                System.arraycopy(bestX, 0, chain.thrustX, 0, ticks);
                System.arraycopy(bestZ, 0, chain.thrustZ, 0, ticks);
            }
        }
    }

    private boolean known(int axis, int t) {
        for (int c = 0; c < cuts; c++) {
            if (cutAxis[c] == axis && cutTick[c] == t) {
                return true;
            }
        }
        return false;
    }

    private double besideWalls() {
        if (!bounded || guesses) {
            return FAILED;
        }
        choose(new Node(null, null));
        fixed.clear();
        aims.clear();
        choose(new Node(null, null));
        unforced();
        reach.onwards = true;
        reach.run(chain, 0, SLACK);
        reach.run(chain, 1, SLACK);
        reach.onwards = false;
        int untilX = reach.passed(0);
        int untilZ = reach.passed(1);
        reach.back(chain, 0, SLACK);
        reach.back(chain, 1, SLACK);
        if (!stops) {
            proven = !stoppable(untilX, untilZ);
            return FAILED;
        }
        List<Node> tries = stops(untilX, untilZ);
        boolean settled = besideWalls(tries);
        if (stopsTwice && !(leaf && least < done * done)) {
            settled &= besideWalls(twice(untilX, untilZ));
        }
        proven = settled;
        return leaf ? Math.sqrt(least) : FAILED;
    }

    private boolean stoppable(int untilX, int untilZ) {
        List<PlanWholeSides.Choice> near = new ArrayList<PlanWholeSides.Choice>();
        boolean either = untilX == ticks && untilZ == ticks;
        boolean needsX = either || untilX < ticks;
        boolean needsZ = either || untilZ < ticks;
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            for (int t = 1; t <= piece.plan.ticks && piece.from + t <= ticks; t++) {
                near.clear();
                walls(piece, t, untilX, untilZ, needsX, needsZ, near);
                for (PlanWholeSides.Choice wall : near) {
                    needsX &= wall.side / 2 != 0;
                    needsZ &= wall.side / 2 != 1;
                }
                if (either ? !near.isEmpty() : !needsX && !needsZ) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean besideWalls(List<Node> tries) {
        boolean settled = true;
        for (Node node : tries) {
            stopped++;
            choose(node);
            if (!forces(node)) {
                continue;
            }
            if (!forced.isEmpty()) {
                node.forced = forced.toArray(new PlanWholeSides.Choice[0]);
                choose(node);
            }
            if (fallsShort()) {
                continue;
            }
            collect();
            chain.afresh();
            chain.follow();
            place();
            collect();
            stop = nodes + MOST_NODES;
            branch(node, settle(HOLDS));
            settled &= proven;
            if (leaf && least < done * done) {
                break;
            }
        }
        return settled;
    }

    private List<Node> twice(int untilX, int untilZ) {
        choose(new Node(null, null));
        unforced();
        beside.widen(reach, chain, ticks);
        List<PlanWholeSides.Choice> near = new ArrayList<PlanWholeSides.Choice>();
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            for (int t = 1; t <= piece.plan.ticks && piece.from + t <= ticks; t++) {
                near.clear();
                later(piece, t, near);
                for (PlanWholeSides.Choice wall : near) {
                    PlanWholeStops.Stop stop = new PlanWholeStops.Stop(wall);
                    beside.follow(stop, chain, BOOSTED, BOOST, SLACK, ticks);
                    if (stop.tail != null) {
                        beside.cover(stop.axis(), stop.tail, ticks);
                    }
                    beside.all.add(stop);
                }
            }
        }
        boolean[] whole = {untilX == ticks, untilZ == ticks};
        for (int axis = 0; axis < 2; axis++) {
            beside.cover(axis, beside.wide[axis], ticks);
        }
        for (int i = 0; i < count; i++) {
            beside.gather(pool.get(i), ticks);
        }
        List<Node> tries = new ArrayList<Node>();
        for (int axis = 0; axis < 2; axis++) {
            for (PlanWholeStops.Stop stop : beside.all) {
                for (PlanWholeStops.Stop then : beside.all) {
                    if (!whole[1 - axis] || stop.axis() != axis || then.axis() != axis || then.wall.tick <= stop.wall.tick || stop.onward == null || then.tail == null
                            || !PlanWholeStops.passes(stop, beside.base[1 - axis], SLACK) || !PlanWholeStops.passes(then, beside.base[1 - axis], SLACK)) {
                        continue;
                    }
                    double[] along = beside.joined(stop, then, SLACK, ticks);
                    if (along != null && clears(stop, along, beside.base[1 - axis])) {
                        tries.add(new Node(new Node(new Node(null, null), stop.wall), then.wall));
                    }
                }
            }
        }
        corners(tries);
        return tries;
    }

    private void corners(List<Node> tries) {
        List<List<PlanWholeStops.Stop>> groups = new ArrayList<List<PlanWholeStops.Stop>>();
        List<double[]> hulls = new ArrayList<double[]>();
        for (int axis = 0; axis < 2; axis++) {
            for (int at = 0; at <= ticks; at++) {
                List<PlanWholeStops.Stop> group = new ArrayList<PlanWholeStops.Stop>();
                for (PlanWholeStops.Stop stop : beside.all) {
                    if (stop.axis() == axis && stop.wall.tick == at && stop.loose != null) {
                        group.add(stop);
                    }
                }
                groups.add(group);
                hulls.add(PlanWholeStops.hull(PlanWholeStops.loose(group), ticks));
            }
        }
        for (int a = 1; a <= ticks; a++) {
            for (int b = 1; b <= ticks; b++) {
                double[] acrossX = hulls.get(a);
                double[] acrossZ = hulls.get(ticks + 1 + b);
                if (a == b || acrossX == null || acrossZ == null || !clears(acrossX, acrossZ)) {
                    continue;
                }
                for (PlanWholeStops.Stop x : groups.get(a)) {
                    if (!PlanWholeStops.passes(x, acrossZ, SLACK) || !clears(x.loose, acrossZ)) {
                        continue;
                    }
                    for (PlanWholeStops.Stop z : groups.get(ticks + 1 + b)) {
                        if (PlanWholeStops.passes(x, z.loose, SLACK) && PlanWholeStops.passes(z, x.loose, SLACK) && clears(x.loose, z.loose)) {
                            tries.add(new Node(new Node(new Node(null, null), x.wall), z.wall));
                        }
                    }
                }
            }
        }
    }

    private void later(Piece piece, int t, List<PlanWholeSides.Choice> out) {
        int at = piece.from + t;
        if (keptX[at - 1] == 0.0 || keptZ[at - 1] == 0.0) {
            return;
        }
        for (int side = 0; side < 4; side++) {
            stood[side] = beside.wide[side / 2][2 * at - 2 + side % 2];
            span[side] = stood[side] + (side % 2 == 0 ? -FASTEST : FASTEST);
        }
        if (stood[0] > stood[1] || stood[2] > stood[3]) {
            return;
        }
        double[] rects = Arrays.copyOf(room, 4 * piece.rows.within(piece.plan.plan, t, span, room));
        for (int k = 0; k < rects.length; k += 4) {
            double[] rect = Arrays.copyOfRange(rects, k, k + 4);
            for (int side = 0; side < 4; side++) {
                int axis = side / 2;
                double edge = rect[side];
                boolean lower = side % 2 == 0;
                boolean meets = lower ? stood[side] <= edge + SLACK && beside.far[axis][2 * at + 1] >= edge - SLACK : stood[side] >= edge - SLACK && beside.far[axis][2 * at] <= edge + SLACK;
                double west = axis == 0 ? stood[2] : Math.min(beside.far[0][2 * at], beside.wide[0][2 * at]);
                double east = axis == 0 ? stood[3] : Math.max(beside.far[0][2 * at + 1], beside.wide[0][2 * at + 1]);
                boolean across = west < rect[3 - 2 * axis] + SLACK && east > rect[2 - 2 * axis] - SLACK;
                boolean allowed = edge >= reach.low[axis][at] - SLACK && edge <= reach.high[axis][at] + SLACK;
                if (meets && across && allowed && !joins(out, 0, rect, side)) {
                    PlanWholeSides.Choice c = new PlanWholeSides.Choice(at, rect, side);
                    c.stops = true;
                    out.add(c);
                }
            }
        }
    }

    private List<Node> stops(int untilX, int untilZ) {
        List<PlanWholeSides.Choice> near = new ArrayList<PlanWholeSides.Choice>();
        int[] from = new int[ticks + 2];
        beside.begin(ticks);
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            for (int t = 1; t <= piece.plan.ticks && piece.from + t <= ticks; t++) {
                near.clear();
                walls(piece, t, untilX, untilZ, near);
                for (PlanWholeSides.Choice wall : near) {
                    beside.all.add(new PlanWholeStops.Stop(wall));
                }
                from[piece.from + t + 1] = beside.all.size();
            }
        }
        beside.ending(reach, chain, 0, ticks);
        beside.ending(reach, chain, 1, ticks);
        beside.unlimited(ticks);
        for (PlanWholeStops.Stop stop : beside.all) {
            stop.loose = beside.loosens(stop, chain, BOOSTED, BOOST, SLACK, ticks);
            if (stop.loose != null) {
                beside.cover(stop.axis(), stop.loose, ticks);
            }
        }
        boolean[] whole = {untilX == ticks, untilZ == ticks};
        for (int axis = 0; axis < 2; axis++) {
            whole[axis] = whole[axis] && reach.run(chain, axis, SLACK);
            if (whole[axis]) {
                beside.unstopped(reach, axis, ticks);
            }
        }
        for (int i = 0; i < count; i++) {
            beside.gather(pool.get(i), ticks);
        }
        List<Node> tries = new ArrayList<Node>();
        for (int at = 1; at <= ticks; at++) {
            Node[] alone = new Node[from[at + 1] - from[at]];
            for (int axis = 0; axis < 2; axis++) {
                if (whole[1 - axis]) {
                    alone(axis, from[at], from[at + 1], alone);
                }
            }
            boolean first = at - 1 <= pieceAt(at).from;
            for (int k = from[at]; k < from[at + 1]; k++) {
                PlanWholeStops.Stop stop = beside.all.get(k);
                if (alone[k - from[at]] != null) {
                    tries.add(alone[k - from[at]]);
                }
                for (int j = from[at]; stop.axis() == 0 && stop.loose != null && j < from[at + 1]; j++) {
                    PlanWholeStops.Stop other = beside.all.get(j);
                    if (other.axis() == 1 && other.loose != null && both(stop, other, first, from[at])) {
                        Node both = new Node(new Node(new Node(null, null), stop.wall), other.wall);
                        both.seed = new double[][]{stop.along[0], other.along[1], null};
                        tries.add(both);
                    }
                }
            }
        }
        return tries;
    }

    private double[][] loosened(List<PlanWholeStops.Stop> stops, double[][] along) {
        double[][] out = new double[along.length][];
        for (int i = 0; i < out.length; i++) {
            out[i] = along[i] == null ? null : beside.loosens(stops.get(i), chain, BOOSTED, BOOST, SLACK, ticks);
        }
        return out;
    }

    private void alone(int axis, int from, int to, Node[] out) {
        double[] across = beside.base[1 - axis];
        List<PlanWholeStops.Stop> stops = beside.open(axis, from, to);
        if (stops.isEmpty()) {
            return;
        }
        double[][] near = PlanWholeStops.loose(stops);
        beside.unlimited(ticks);
        boolean settled = false;
        for (int round = 0; round < GROUPED && !settled; round++) {
            double[] hull = PlanWholeStops.hull(near, ticks);
            if (hull == null) {
                return;
            }
            boolean[] stale = new boolean[2];
            for (int i = 0; i < count; i++) {
                if (!beside.narrows(pool.get(i), axis == 0 ? hull : across, axis == 0 ? across : hull, SLACK, stale, ticks)) {
                    return;
                }
            }
            settled = !stale[0] && !stale[1];
            if (stale[axis]) {
                choose(new Node(null, null));
                near = loosened(stops, near);
            }
            if (stale[1 - axis]) {
                choose(new Node(new Node(null, null), stops.get(0).wall));
                if (!runs(1 - axis, null)) {
                    return;
                }
                across = PlanWholeStops.ranges(reach, 1 - axis, ticks);
            }
        }
        for (int i = 0; i < near.length; i++) {
            PlanWholeStops.Stop stop = stops.get(i);
            if (near[i] != null && clears(stop, near[i], across) && along(stop, 2 + axis, from) && clears(stop, stop.along[2 + axis], across)
                    && along(stop, 3 - axis, from) && clears(stop, stop.along[2 + axis], stop.along[3 - axis])) {
                Node node = new Node(new Node(null, null), stop.wall);
                node.seed = new double[][]{stop.along[2], stop.along[3], beside.limits};
                out[beside.all.indexOf(stop) - from] = node;
            }
        }
    }

    private boolean runs(int axis, PlanWholeSides.Choice wall) {
        unforced();
        if (wall != null) {
            tighten(wall);
        }
        limited(beside.limits, axis);
        reaches++;
        return !reach.shut(axis, ticks, PRESSING) && reach.run(chain, axis, SLACK);
    }

    private void limited(double[] limits, int axis) {
        for (int t = 1; t <= ticks; t++) {
            narrow(axis, t, limits[4 * t + 2 * axis], limits[4 * t + 2 * axis + 1]);
        }
    }

    private boolean both(PlanWholeStops.Stop stop, PlanWholeStops.Stop other, boolean first, int from) {
        return PlanWholeStops.meets(stop, other, other.loose, first, SLACK) && clears(stop.loose, other.loose) && along(stop, 0, from) && along(other, 1, from)
                && PlanWholeStops.meets(stop, other, other.along[1], first, SLACK) && clears(stop.along[0], other.along[1]);
    }

    private boolean clears(PlanWholeStops.Stop stop, double[] own, double[] across) {
        return stop.axis() == 0 ? clears(own, across) : clears(across, own);
    }

    private boolean clears(double[] x, double[] z) {
        for (int i = 0; i < count; i++) {
            if (!beside.clears(pool.get(i), x, z, ticks)) {
                return false;
            }
        }
        return true;
    }

    private boolean along(PlanWholeStops.Stop stop, int kind, int first) {
        if (stop.along[kind] == null && !beside.known(stop, kind, first)) {
            choose(new Node(new Node(null, null), stop.wall));
            if (kind < 2) {
                beside.unlimited(ticks);
            }
            beside.put(stop, kind, reach, ticks, runs(kind & 1, stop.wall));
        }
        return PlanWholeStops.open(stop.along[kind]);
    }

    private boolean fallsShort() {
        chain.open();
        for (int t = 1; t <= ticks; t++) {
            for (int axis = 0; axis < 2; axis++) {
                chain.limit(t, axis == 0, false, -reach.low[axis][t]);
                chain.limit(t, axis == 0, true, reach.high[axis][t]);
            }
        }
        chain.enough = least;
        chain.afresh();
        for (double hold : QUICK) {
            chain.hold = hold;
            double cost = chain.relax();
            if (chain.floor > least) {
                return true;
            }
            if (cost < least) {
                return false;
            }
        }
        return false;
    }

    private void walls(Piece piece, int t, int untilX, int untilZ, List<PlanWholeSides.Choice> out) {
        walls(piece, t, untilX, untilZ, true, true, out);
    }

    private void walls(Piece piece, int t, int untilX, int untilZ, boolean asksX, boolean asksZ, List<PlanWholeSides.Choice> out) {
        int at = piece.from + t;
        if (at - 1 > Math.max(asksX ? untilX : -1, asksZ ? untilZ : -1) || keptX[at - 1] == 0.0 || keptZ[at - 1] == 0.0) {
            return;
        }
        for (int axis = 0; axis < 2; axis++) {
            reach.forward(chain, axis, at - 1, span);
        }
        System.arraycopy(span, 0, stood, 0, 4);
        for (int side = 0; side < 4; side++) {
            span[side] += side % 2 == 0 ? -FASTEST : FASTEST;
        }
        int found = piece.rows.within(piece.plan.plan, t, span, around);
        double[] now = new double[4];
        for (int axis = 0; axis < 2; axis++) {
            boolean known = at <= (axis == 0 ? untilX : untilZ);
            now[2 * axis] = span[2 * axis];
            now[2 * axis + 1] = span[2 * axis + 1];
            if (known) {
                reach.forward(chain, axis, at, now);
            }
        }
        if (at <= untilX + 1) {
            boolean stands = reach.least[0][at] <= reach.high[0][at] && reach.most[0][at] >= reach.low[0][at];
            now[0] = stands ? Math.max(reach.least[0][at], reach.low[0][at]) : reach.least[0][at];
            now[1] = stands ? Math.min(reach.most[0][at], reach.high[0][at]) : reach.most[0][at];
        }
        int first = out.size();
        for (int k = 0; k < found; k++) {
            double[] rect = Arrays.copyOfRange(around, 4 * k, 4 * k + 4);
            for (int side = 0; side < 4; side++) {
                int axis = side / 2;
                if (at - 1 > (axis == 0 ? untilX : untilZ) || !(axis == 0 ? asksX : asksZ)) {
                    continue;
                }
                double edge = rect[side];
                double step = side % 2 == 0 ? reach.fastest[axis][at] : -reach.slowest[axis][at];
                double[] beside = axis == 0 ? stood : now;
                boolean meets = side % 2 == 0 ? step > 0.0 && stood[side] <= edge + SLACK && reach.most[axis][at] >= edge - SLACK : step > 0.0 && stood[side] >= edge - SLACK && reach.least[axis][at] <= edge + SLACK;
                boolean across = beside[2 - 2 * axis] < rect[3 - 2 * axis] + SLACK && beside[3 - 2 * axis] > rect[2 - 2 * axis] - SLACK;
                boolean allowed = edge >= reach.low[axis][at] - SLACK && edge <= reach.high[axis][at] + SLACK;
                if (meets && across && allowed && reach.continues(chain, axis, at, edge, 4.0 * SLACK) && !joins(out, first, rect, side)) {
                    PlanWholeSides.Choice c = new PlanWholeSides.Choice(at, rect, side);
                    c.stops = true;
                    out.add(c);
                }
            }
        }
    }

    private static boolean joins(List<PlanWholeSides.Choice> walls, int first, double[] rect, int side) {
        int across = side < PlanWholeSides.NORTH ? 2 : 0;
        for (int i = first; i < walls.size(); i++) {
            PlanWholeSides.Choice c = walls.get(i);
            if (c.side == side && c.rect[side] == rect[side] && c.rect[across] <= rect[across + 1] && c.rect[across + 1] >= rect[across]) {
                c.rect[across] = Math.min(c.rect[across], rect[across]);
                c.rect[across + 1] = Math.max(c.rect[across + 1], rect[across + 1]);
                return true;
            }
        }
        return false;
    }

    private void opened(boolean open) {
        for (int i = 0; i < count; i++) {
            pool.get(i).rows.steady(open && STEADY);
            pool.get(i).sides.open = open;
        }
    }

    private Piece pieceAt(int tick) {
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            if (tick <= piece.from + piece.plan.ticks) {
                return piece;
            }
        }
        throw new IllegalStateException("no piece at " + tick);
    }

    private static final class Node {
        final Node before;
        final PlanWholeSides.Choice choice;
        final int depth;
        final long key;
        double cost;
        double[] thrustX;
        double[] thrustZ;
        PlanWholeSides.Choice[] children;
        PlanWholeSides.Choice[] forced;
        double[][] seed;

        Node(Node before, PlanWholeSides.Choice choice) {
            this.before = before;
            this.choice = choice;
            this.depth = before == null ? 0 : before.depth + 1;
            this.key = before == null ? 0L : before.key + choice.key();
        }

        boolean has(PlanWholeSides.Choice wanted) {
            for (Node node = this; node.before != null; node = node.before) {
                if (node.choice.key() == wanted.key()) {
                    return true;
                }
            }
            return false;
        }
    }

    private PriorityQueue<Node> queue() {
        if (dives) {
            return new PriorityQueue<Node>(16, (a, b) -> a.depth != b.depth ? b.depth - a.depth : Double.compare(a.cost, b.cost));
        }
        return new PriorityQueue<Node>(16, (a, b) -> a.cost != b.cost ? Double.compare(a.cost, b.cost) : b.depth - a.depth);
    }

    private void branch(Node root, double cost) {
        PriorityQueue<Node> open = queue();
        Set<Long> seen = new HashSet<Long>();
        look(root, cost, open);
        proven = false;
        while (!open.isEmpty()) {
            if (nodes >= stop) {
                return;
            }
            Node node = open.poll();
            if (node.cost > least || least < done * done) {
                break;
            }
            for (PlanWholeSides.Choice c : node.children) {
                Node next = new Node(node, c);
                if (!seen.add(next.key)) {
                    continue;
                }
                choose(next);
                if (bounded) {
                    if (!forces(next)) {
                        continue;
                    }
                    if (!forced.isEmpty()) {
                        next.forced = forced.toArray(new PlanWholeSides.Choice[0]);
                        choose(next);
                    }
                }
                System.arraycopy(node.thrustX, 0, chain.thrustX, 0, ticks);
                System.arraycopy(node.thrustZ, 0, chain.thrustZ, 0, ticks);
                chain.follow();
                place();
                collect();
                look(next, settle(NEXT), open);
                if (least < done * done) {
                    break;
                }
            }
        }
        proven = true;
    }

    private void aim(PlanWholeSides.Choice c) {
        if (c.aim == null || c.aim.length < 2) {
            return;
        }
        if (chain.aimLeast[c.tick] == 0.0 && pace[c.tick] == (c.aim.length == 4 ? WALKS : 0)) {
            chain.aim(c.tick, c.aim[0], c.aim[1], full(c.tick) * StrictMath.cos(c.aim[2]));
        }
    }

    private void slow(PlanWholeSides.Choice c) {
        if (c.aim != null && c.aim.length < 2) {
            pace[c.tick] = (byte) Math.max(pace[c.tick], c.aim.length == 0 ? WALKS : WAITS);
        }
    }

    private double full(int t) {
        return pace[t] == WALKS ? Math.min(WALKED, strong[t]) : SLANTED * strong[t];
    }

    private double part(int t) {
        boolean leaps = strong[t] > BOOSTED || splits && pace[t] == WALKS;
        if (!leaps || pace[t] == WAITS || chain.pushX[t] == 0.0 || chain.pushZ[t] == 0.0 || pace[t] == WALKS && !splits) {
            return 1.0;
        }
        double part = Far.of(chain.thrustX[t], chain.thrustZ[t]) / chain.radius[t];
        return part < (pace[t] == WALKS ? WALKED_WEAK : WEAK) ? part : 1.0;
    }

    private PlanWholeSides.Choice[] weak() {
        int found = -1;
        double weakest = 1.0;
        for (int t = 0; t < ticks; t++) {
            double part = part(t);
            if (part < weakest) {
                weakest = part;
                found = t;
            }
        }
        if (found < 0) {
            return null;
        }
        boolean first = chain.aimLeast[found] == 0.0;
        double wide = first ? Math.PI / SECTORS : 0.5 * width(found);
        double middle = first ? Math.atan2(chain.thrustZ[found], chain.thrustX[found]) : Math.atan2(chain.aimZ[found], chain.aimX[found]);
        int parts = first ? SECTORS : 2;
        PlanWholeSides.Choice[] out = new PlanWholeSides.Choice[first && UNHURRIED ? parts + 1 : parts];
        if (out.length > parts) {
            out[parts] = new PlanWholeSides.Choice(found, new double[pace[found] == WALKS ? 1 : 0]);
        }
        for (int i = 0; i < parts; i++) {
            double at = first ? middle + 2.0 * wide * ((i + 1) / 2) * (i % 2 == 0 ? 1 : -1) : middle + (i == 0 ? wide : -wide);
            out[i] = sector(found, StrictMath.cos(at), StrictMath.sin(at), wide);
        }
        return out;
    }

    private double width(int t) {
        return Math.acos(Math.min(1.0, chain.aimLeast[t] / full(t)));
    }

    private PlanWholeSides.Choice sector(int t, double x, double z, double wide) {
        return new PlanWholeSides.Choice(t, pace[t] == WALKS ? new double[]{x, z, wide, WALKED} : new double[]{x, z, wide});
    }

    private void windows() {
        bounded = true;
        for (int t = 1; t <= ticks; t++) {
            for (int side = 0; side < 4; side++) {
                windows[side][t] = chain.bound(t, side);
            }
        }
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            piece.sides.stands.keep();
            for (int t = 1; t < piece.plan.ticks && piece.from + t <= ticks; t++) {
                hull(piece, piece.from + t, piece.rollout.standsOn[t]);
                hull(piece, piece.from + t, piece.rollout.stepsTo[t - 1]);
                int under = piece.rollout.bumpsUnder[t];
                if (under >= 0 && piece.plan.plan.contact(under).ceiling != null) {
                    hull(piece.from + t, piece.plan.plan.contact(under).ceiling.rects);
                }
                standing(piece, t);
            }
        }
    }

    private void standing(Piece piece, int t) {
        double[] spread = STANDING ? piece.sides.stands.spread(t) : null;
        if (spread == null) {
            return;
        }
        piece.sides.stands.cut(t, room, piece.rows.within(piece.plan.plan, t, spread, room));
        spread = piece.sides.stands.spread(t);
        for (int side = 0; side < 4; side++) {
            double limit = side % 2 == 0 ? -spread[side] : spread[side];
            windows[side][piece.from + t] = windows[side][piece.from + t] == Double.MAX_VALUE ? Double.MAX_VALUE : Math.min(windows[side][piece.from + t], limit);
        }
    }

    private void hull(Piece piece, int t, int contact) {
        if (contact < 0) {
            return;
        }
        hull(t, piece.plan.plan.contact(contact).rects);
    }

    private void hull(int t, List<double[]> rects) {
        for (int k = 0; rects.size() > 1 && k < rects.size(); k++) {
            double[] r = rects.get(k);
            for (int side = 0; side < 4; side++) {
                double limit = side % 2 == 0 ? -r[side] : r[side];
                windows[side][t] = windows[side][t] == Double.MAX_VALUE ? Double.MAX_VALUE : Math.max(windows[side][t], limit);
            }
        }
    }

    private void unforced() {
        for (int axis = 0; axis < 2; axis++) {
            for (int t = 1; t <= ticks; t++) {
                reach.low[axis][t] = -windows[2 * axis][t];
                reach.high[axis][t] = windows[2 * axis + 1][t];
                if (walled && walls[axis][t] != null) {
                    beyond(axis, t);
                }
            }
        }
    }

    private void beyond(int axis, int t) {
        double edge = edge(axis, t);
        boolean fits = edge >= reach.low[axis][t] - SLACK && edge <= reach.high[axis][t] + SLACK;
        boolean upper = walls[axis][t].side % 2 != 0;
        reach.low[axis][t] = !fits ? Double.MAX_VALUE : upper ? -Double.MAX_VALUE : edge;
        reach.high[axis][t] = !fits ? -Double.MAX_VALUE : upper ? edge : Double.MAX_VALUE;
    }

    private void narrow(int axis, int t, double low, double high) {
        if (walled && walls[axis][t] != null) {
            if (edge(axis, t) < low - SLACK || edge(axis, t) > high + SLACK) {
                reach.low[axis][t] = Double.MAX_VALUE;
            }
            return;
        }
        reach.low[axis][t] = Math.max(reach.low[axis][t], low);
        reach.high[axis][t] = Math.min(reach.high[axis][t], high);
    }

    private boolean[] sown(double[][] seed) {
        boolean[] stale = {seed == null, seed == null};
        for (int axis = 0; seed != null && axis < 2; axis++) {
            if (seed[2] != null) {
                limited(seed[2], axis);
            }
            for (int t = 1; t <= ticks; t++) {
                reach.least[axis][t] = seed[axis][2 * t];
                reach.most[axis][t] = seed[axis][2 * t + 1];
                stale[axis] |= walls[axis][t] == null && (reach.least[axis][t] < reach.low[axis][t] - 2.0 * SLACK || reach.most[axis][t] > reach.high[axis][t] + 2.0 * SLACK);
            }
        }
        return stale;
    }

    private boolean forces(Node node) {
        forced.clear();
        unforced();
        for (int i = 0; i < count; i++) {
            for (PlanWholeSides.Choice c : pool.get(i).sides.made) {
                tighten(c);
            }
        }
        boolean[] stale = sown(node.seed);
        Arrays.fill(lastSpan, 0, 4 * (ticks + 1), Double.NaN);
        for (int round = 0; round < FORCINGS; round++) {
            for (int axis = 0; axis < 2; axis++) {
                if (stale[axis]) {
                    reaches++;
                    if (reach.shut(axis, ticks, PRESSING) || !reach.run(chain, axis, SLACK)) {
                        shut++;
                        return false;
                    }
                    stale[axis] = false;
                }
            }
            for (int i = 0; i < count; i++) {
                Piece piece = pool.get(i);
                for (int t = 1; t <= piece.plan.ticks && piece.from + t <= ticks; t++) {
                    if (piece.sides.asked[t] && !forces(piece, t, stale)) {
                        shut++;
                        return false;
                    }
                }
            }
            if (!stale[0] && !stale[1]) {
                break;
            }
        }
        return true;
    }

    private void tighten(PlanWholeSides.Choice c) {
        if (c.side == PlanWholeSides.STAND) {
            for (int axis = 0; axis < 2; axis++) {
                narrow(axis, c.tick, c.rect[2 * axis], c.rect[2 * axis + 1]);
            }
            return;
        }
        int axis = c.side / 2;
        double low = c.side % 2 == 0 ? -Double.MAX_VALUE : c.rect[c.side];
        double high = c.side % 2 == 0 ? c.rect[c.side] : Double.MAX_VALUE;
        narrow(axis, c.tick, low, high);
        int before = c.tick - 1;
        boolean first = before <= pieceAt(c.tick).from;
        if (!first && (c.stops || c.feet && axis == 1)) {
            narrow(axis, before, low, high);
        }
        if (c.stops && !(first && axis == 0)) {
            narrow(1 - axis, axis == 0 ? before : c.tick, c.rect[2 - 2 * axis], c.rect[3 - 2 * axis]);
        }
    }

    private boolean forces(Piece piece, int t, boolean[] stale) {
        int at = piece.from + t;
        span[0] = reach.least[0][at];
        span[1] = reach.most[0][at];
        span[2] = reach.least[1][at];
        span[3] = reach.most[1][at];
        for (int axis = 0; walled && axis < 2; axis++) {
            if (walls[axis][at] != null) {
                span[2 * axis] = edge(axis, at);
                span[2 * axis + 1] = edge(axis, at);
            }
        }
        int last = 4 * at;
        if (STEADY && !walled && span[0] == lastSpan[last] && span[1] == lastSpan[last + 1] && span[2] == lastSpan[last + 2] && span[3] == lastSpan[last + 3]) {
            return true;
        }
        System.arraycopy(span, 0, lastSpan, 4 * at, 4);
        if (!stands(piece, t, stale)) {
            return false;
        }
        int found = piece.rows.within(piece.plan.plan, t, span, around);
        for (int k = 0; k < found; k++) {
            System.arraycopy(around, 4 * k, block, 0, 4);
            int ways = 0;
            int only = 0;
            for (int side = 0; side < 4; side++) {
                if (PlanWholeSides.fits(side, block, span[0], span[1], span[2], span[3])) {
                    ways++;
                    only = side;
                }
            }
            if (ways == 0) {
                return false;
            }
            if (ways == 1 && !chosen(piece, at, block)) {
                PlanWholeSides.Choice c = new PlanWholeSides.Choice(at, block.clone(), only);
                forced.add(c);
                piece.sides.made.add(c);
                stale[only / 2] |= only % 2 == 0 ? span[only + 1] > block[only] + HARDLY * SLACK : span[only - 1] < block[only] - HARDLY * SLACK;
                tighten(c);
            }
        }
        return true;
    }

    private boolean stands(Piece piece, int t, boolean[] stale) {
        int at = piece.from + t;
        System.arraycopy(span, 0, stood, 0, 4);
        for (int axis = 0; axis < 2; axis++) {
            if (walled && walls[axis][at] != null) {
                continue;
            }
            stood[2 * axis] = Math.max(stood[2 * axis], reach.low[axis][at] + ROOM);
            stood[2 * axis + 1] = Math.min(stood[2 * axis + 1], reach.high[axis][at] - ROOM);
        }
        double[] before = {stood[0], stood[1], stood[2], stood[3]};
        if (!piece.sides.stands.within(t, stood)) {
            return false;
        }
        for (int axis = 0; axis < 2; axis++) {
            if (walled && walls[axis][at] != null) {
                continue;
            }
            if (stood[2 * axis] > before[2 * axis] + SHIFT) {
                reach.low[axis][at] = Math.max(reach.low[axis][at], stood[2 * axis]);
                stale[axis] = true;
            }
            if (stood[2 * axis + 1] < before[2 * axis + 1] - SHIFT) {
                reach.high[axis][at] = Math.min(reach.high[axis][at], stood[2 * axis + 1]);
                stale[axis] = true;
            }
        }
        return true;
    }

    private static boolean chosen(Piece piece, int tick, double[] rect) {
        for (PlanWholeSides.Choice c : piece.sides.made) {
            if (c.tick == tick && Arrays.equals(c.rect, rect)) {
                return true;
            }
        }
        return false;
    }

    private void choose(Node node) {
        for (int i = 0; i < count; i++) {
            pool.get(i).sides.made.clear();
        }
        for (PlanWholeSides.Choice c : fixed) {
            pieceAt(c.tick).sides.made.add(c);
        }
        chain.aimless();
        Arrays.fill(pace, 0, ticks, (byte) 0);
        for (Node at = node; at.before != null; at = at.before) {
            slow(at.choice);
        }
        for (PlanWholeSides.Choice c : aims) {
            slow(c);
        }
        for (Node at = node; at.before != null; at = at.before) {
            aim(at.choice);
        }
        for (PlanWholeSides.Choice c : aims) {
            aim(c);
        }
        for (Node at = node; at != null; at = at.before) {
            if (at.choice != null && at.choice.rect != null) {
                pieceAt(at.choice.tick).sides.made.add(at.choice);
            }
            for (int i = 0; at.forced != null && i < at.forced.length; i++) {
                pieceAt(at.forced[i].tick).sides.made.add(at.forced[i]);
            }
        }
        walls();
        if (coasting) {
            coast(node);
        }
        for (int t = 0; t < ticks; t++) {
            if (strong[t] > BOOSTED || pace[t] != 0) {
                chain.radius[t] = pace[t] == WAITS ? 0.0 : pace[t] == WALKS ? Math.min(WALKED, strong[t]) : strong[t];
            } else if (Math.abs(strong[t] - SPRINTED_AIR) < AIR_HAIR) {
                chain.radius[t] = t > 0 && pace[t - 1] != 0 ? strong[t] * WALKED_AIR / SPRINTED_AIR : strong[t];
            }
        }
    }

    private void walls() {
        for (int axis = 0; walled && axis < 2; axis++) {
            Arrays.fill(walls[axis], null);
        }
        walled = false;
        for (int i = 0; coasting && i < count; i++) {
            for (PlanWholeSides.Choice c : pool.get(i).sides.made) {
                if (c.stops) {
                    walls[c.side / 2][c.tick] = c;
                    walled = true;
                }
            }
        }
    }

    private void look(Node node, double cost, PriorityQueue<Node> open) {
        nodes++;
        allNodes++;
        lowest = Math.min(lowest, cost);
        if (PINCHED && pinched()) {
            return;
        }
        if (TOLD) {
            StringBuilder b = new StringBuilder("node " + Math.sqrt(cost));
            for (Node a = node; a.before != null; a = a.before) {
                b.append(" ").append(a.choice.tick).append("WENSo".charAt(a.choice.side)).append(a.choice.rect == null ? "fast" : String.format("%.2f/%.2f/%.2f/%.2f", a.choice.rect[0] % 100, a.choice.rect[1] % 100, a.choice.rect[2] % 100, a.choice.rect[3] % 100));
            }
            for (int i = 0; i < count; i++) {
                b.append(" | deep ").append(pool.get(i).sides.deepest).append("@").append(pool.get(i).sides.deepestTick);
            }
            System.out.println(b + trace());
        }
        if (cost >= least) {
            PlanWholeSides.Choice hurried = cost < FAR * FAR ? tooFast() : null;
            if (hurried != null && !node.has(hurried)) {
                node.cost = LAST * least;
                node.thrustX = Arrays.copyOf(chain.thrustX, ticks);
                node.thrustZ = Arrays.copyOf(chain.thrustZ, ticks);
                node.children = new PlanWholeSides.Choice[]{hurried};
                open.add(node);
            }
            return;
        }
        if (bounded && cost > SETTLED * SETTLED && cost < TIES * TIES) {
            if (!forces(node)) {
                return;
            }
            choose(node);
        }
        PlanWholeSides deepest = null;
        double near = cost > TIGHT * TIGHT ? -Math.sqrt(cost) - 2.0 * MARGIN : DEPTH;
        for (int i = 0; i < count; i++) {
            PlanWholeSides sides = pool.get(i).sides;
            if (sides.deepest > near && (deepest == null || sides.deepest > deepest.deepest)) {
                deepest = sides;
            }
        }
        PlanWholeSides.Choice fast = cost > done * done ? tooFast() : null;
        PlanWholeSides.Choice[] weak = weak();
        boolean fits = deepest == null && weak == null;
        fast = fast == null || !fits && cost < FREE * FREE || node.has(fast) ? null : fast;
        if (fits) {
            aimed.clear();
            for (int t = 0; t < ticks; t++) {
                if (pace[t] != 0) {
                    aimed.add(new PlanWholeSides.Choice(t, new double[pace[t] - 1]));
                }
                if (chain.aimLeast[t] != 0.0 && pace[t] != WAITS) {
                    aimed.add(sector(t, chain.aimX[t], chain.aimZ[t], width(t)));
                }
            }
            least = cost;
            leaf = true;
            kept.clear();
            for (int i = 0; i < count; i++) {
                kept.addAll(pool.get(i).sides.made);
            }
            System.arraycopy(chain.thrustX, 0, bestX, 0, ticks);
            System.arraycopy(chain.thrustZ, 0, bestZ, 0, ticks);
            keepLeaf();
            if (fast == null) {
                return;
            }
        }
        node.cost = cost < FREE * FREE ? 0.0 : cost;
        node.thrustX = Arrays.copyOf(chain.thrustX, ticks);
        node.thrustZ = Arrays.copyOf(chain.thrustZ, ticks);
        node.children = deepest != null ? reachable(deepest.children()) : weak != null ? weak : new PlanWholeSides.Choice[0];
        if (fast != null) {
            node.children = Arrays.copyOf(node.children, node.children.length + 1);
            node.children[node.children.length - 1] = fast;
        }
        open.add(node);
    }

    private boolean holds(int t) {
        Piece piece = pieceAt(t);
        return t == piece.from + piece.plan.ticks && piece.plan.grab != null || piece.plan.held != null && t - piece.from <= piece.plan.held.release;
    }

    private boolean pinched() {
        for (int t = 1; t <= ticks; t++) {
            for (int axis = 0; axis < 2; axis++) {
                double low = chain.bound(t, 2 * axis);
                double high = chain.bound(t, 2 * axis + 1);
                boolean wall = walled && walls[axis][t] != null || holds(t);
                if (!wall && low != Double.MAX_VALUE && high != Double.MAX_VALUE && low + high < NO_ROOM - 2.0 * MARGIN) {
                    return true;
                }
            }
        }
        return false;
    }

    private PlanWholeSides.Choice[] reachable(PlanWholeSides.Choice[] choices) {
        if (!bounded) {
            return choices;
        }
        int kept = 0;
        for (PlanWholeSides.Choice c : choices) {
            if (walled && (walls[0][c.tick] != null || walls[1][c.tick] != null)) {
                choices[kept++] = c;
                continue;
            }
            double west = reach.least[0][c.tick];
            double east = reach.most[0][c.tick];
            double north = reach.least[1][c.tick];
            double south = reach.most[1][c.tick];
            boolean fits = c.side == PlanWholeSides.STAND ? west <= c.rect[1] && east >= c.rect[0] && north <= c.rect[3] && south >= c.rect[2]
                    : PlanWholeSides.fits(c.side, c.rect, west, east, north, south);
            if (fits) {
                choices[kept++] = c;
            }
        }
        return Arrays.copyOf(choices, kept);
    }

    private double settle(double[] holds) {
        double cost = FAILED;
        boolean refused = false;
        chain.enough = least;
        boolean same = false;
        for (int pass = 0; pass < holds.length || pass < holds.length + LATER && cost >= least; pass++) {
            if (!same) {
                limits();
            }
            if (refused && chain.unchanged()) {
                return Math.max(cost, least);
            }
            passes++;
            chain.hold = holds[Math.min(pass, holds.length - 1)];
            double inside = chain.relax();
            same = SAME_ROWS && !refused && chain.floor <= least && pass < holds.length - 4 && inside >= (done > DONE ? done * done : SETTLED * SETTLED);
            if (same) {
                cost = Math.max(inside, 0.0);
                continue;
            }
            place();
            cost = collect();
            for (int j = 0; j < ticks; j++) {
                cost += chain.over(j) + (cuts > 0 ? chain.hurried(j) : 0.0);
            }
            cost = Math.max(cost, 0.0);
            refused = chain.floor > least;
            if (refused) {
                chain.remember();
                continue;
            }
            if (pass >= holds.length - 4 && (cost < least || pass >= holds.length) && Math.abs(cost - inside) < SETTLED * SETTLED || pass > 0 && cost < SETTLED * SETTLED || done > DONE && cost < done * done) {
                break;
            }
        }
        return closing && !refused && done <= DONE && cost > DONE * DONE && cost < CLOSE * CLOSE ? close(cost) : cost;
    }

    private double close(double cost) {
        closed = true;
        double now = cost;
        double[] thrustX = Arrays.copyOf(chain.thrustX, ticks);
        double[] thrustZ = Arrays.copyOf(chain.thrustZ, ticks);
        for (int pass = 0; pass < CLOSE_PASSES; pass++) {
            limits();
            if (pass > 0 && chain.unchanged()) {
                break;
            }
            chain.remember();
            passes++;
            chain.close(CLOSED * CLOSED);
            place();
            now = collect();
            for (int j = 0; j < ticks; j++) {
                now += chain.over(j);
            }
        }
        if (now > cost) {
            System.arraycopy(thrustX, 0, chain.thrustX, 0, ticks);
            System.arraycopy(thrustZ, 0, chain.thrustZ, 0, ticks);
            chain.follow();
            place();
            collect();
            return cost;
        }
        return now;
    }

    private void pin() {
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            for (int t = 1; t <= piece.plan.ticks; t++) {
                int at = piece.from + t;
                span[0] = pathX[at] - AROUND;
                span[1] = pathX[at] + AROUND;
                span[2] = pathZ[at] - AROUND;
                span[3] = pathZ[at] + AROUND;
                int found = piece.rows.within(piece.plan.plan, t, span, around);
                for (int k = 0; k < found; k++) {
                    double[] rect = Arrays.copyOfRange(around, 4 * k, 4 * k + 4);
                    if (!chosen(piece, at, rect)) {
                        piece.sides.made.add(new PlanWholeSides.Choice(at, rect, passes(rect, at, t > 1)));
                    }
                }
            }
        }
    }

    private int passes(double[] rect, int at, boolean moved) {
        boolean over = moved && pathX[at] > rect[0] && pathX[at] < rect[1];
        double north = over ? Math.max(pathZ[at], pathZ[at - 1]) : pathZ[at];
        double south = over ? Math.min(pathZ[at], pathZ[at - 1]) : pathZ[at];
        double[] clear = {rect[0] - pathX[at], pathX[at] - rect[1], rect[2] - north, south - rect[3]};
        int best = 0;
        for (int side = 1; side < 4; side++) {
            best = clear[side] > clear[best] ? side : best;
        }
        return best;
    }

    private void follow(double look) {
        steer(0);
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            if (i > 0) {
                Piece before = pool.get(i - 1);
                piece.rollout.startAt(touching(before.rollout.states[before.plan.ticks], wall(before), piece));
            }
            piece.rollout.begin(piece.plan.plan);
            for (int j = 0; j < piece.plan.ticks; j++) {
                follow(piece, j, look);
                if (!piece.rollout.step(piece.plan.plan, piece.headings[j])) {
                    return;
                }
            }
        }
    }

    private void follow(Piece piece, int j, double look) {
        int t = piece.from + j;
        double radius = strength[t];
        if (radius <= 0.0 || heldX[t] != 0.0 && heldZ[t] != 0.0) {
            return;
        }
        FastPlayer p = piece.rollout.states[j];
        double x = wanted(p.posX, p.motionX, pathX, t, look);
        double z = wanted(p.posZ, p.motionZ, pathZ, t, look);
        if (heldX[t] != 0.0 || heldZ[t] != 0.0) {
            boolean stopsX = heldX[t] != 0.0;
            double free = Math.max(-PRESSED * radius, Math.min(PRESSED * radius, stopsX ? z : x));
            double press = Math.copySign(Math.sqrt(radius * radius - free * free), stopsX ? heldX[t] : heldZ[t]);
            piece.headings[j] = Angles.deg(stopsX ? Math.atan2(-press, free) : Math.atan2(-free, press));
            return;
        }
        piece.headings[j] = Angles.deg(Math.atan2(-x, z)) - slant(piece, j);
    }

    private static double slant(Piece piece, int j) {
        return piece.rollout.eased[j] == WindowRollout.SLANTED ? SLANT : 0.0;
    }

    private static double wanted(double at, double motion, double[] path, int t, double look) {
        double kept = Math.abs(motion) < STILL ? 0.0 : motion;
        double off = at + kept - path[t + 1];
        double fast = kept - path[t + 1] + path[t];
        return -(off + look * fast) / (1.0 + look);
    }

    private void keepLeaf() {
        System.arraycopy(chain.placeX, 0, leafX, 0, ticks + 1);
        System.arraycopy(chain.placeZ, 0, leafZ, 0, ticks + 1);
        for (int t = 0; t < ticks; t++) {
            stopX[t] = chain.pushX[t] != 0.0 ? 0.0 : thrownX[t] == 0.0 ? chain.nearX[t] : chain.placeX[t + 1] - chain.placeX[t];
            stopZ[t] = chain.pushZ[t] != 0.0 ? 0.0 : thrownZ[t] == 0.0 ? chain.nearZ[t] : chain.placeZ[t + 1] - chain.placeZ[t];
        }
    }

    private void settle() {
        System.arraycopy(leafX, 0, pathX, 0, ticks + 1);
        System.arraycopy(leafZ, 0, pathZ, 0, ticks + 1);
        System.arraycopy(bestX, 0, pushedX, 0, ticks);
        System.arraycopy(bestZ, 0, pushedZ, 0, ticks);
        System.arraycopy(strong, 0, strength, 0, ticks);
        System.arraycopy(stopX, 0, heldX, 0, ticks);
        System.arraycopy(stopZ, 0, heldZ, 0, ticks);
    }

    private void steer(int lean) {
        for (int i = 0; i < count; i++) {
            steer(pool.get(i), lean);
        }
    }

    private void steer(Piece piece, int lean) {
        int side = lean % 2 == 0 ? 1 : -1;
        int same = 0;
        for (int j = 0; j < piece.plan.ticks && piece.from + j < ticks; j++) {
            int t = piece.from + j;
            double radius = strength[t];
            if (radius <= 0.0) {
                continue;
            }
            double x = pushedX[t];
            double z = pushedZ[t];
            boolean stopsX = heldX[t] != 0.0;
            boolean stopsZ = heldZ[t] != 0.0;
            if (stopsX && stopsZ) {
                piece.headings[j] = both(piece, j, t);
                continue;
            }
            if (stopsX || stopsZ) {
                double free = Math.max(-PRESSED * radius, Math.min(PRESSED * radius, stopsX ? z : x));
                double press = Math.copySign(Math.sqrt(radius * radius - free * free), stopsX ? heldX[t] : heldZ[t]);
                piece.headings[j] = Angles.deg(stopsX ? Math.atan2(-press, free) : Math.atan2(-free, press));
                continue;
            }
            double length = Math.sqrt(x * x + z * z);
            double heading = Angles.deg(Math.atan2(-x, z));
            if (length < FULL * radius && radius <= BOOSTED) {
                heading += side * Angles.deg(Math.acos(length / radius));
                same++;
                if (same > lean / 2) {
                    side = -side;
                    same = 0;
                }
            }
            piece.headings[j] = heading - slant(piece, j);
        }
    }

    private double both(Piece piece, int j, int t) {
        boolean climbs = piece.plan.held != null && !piece.plan.ladder.wet() && j < piece.plan.held.release && !slack(piece, j);
        if (!climbs) {
            return Angles.deg(Math.atan2(-heldX[t], heldZ[t]));
        }
        double rest = Math.sqrt(1.0 - PRESSED * PRESSED);
        double x = Math.copySign(thrownX[t] == 0.0 ? rest : PRESSED, heldX[t]);
        double z = Math.copySign(thrownZ[t] == 0.0 ? rest : PRESSED, heldZ[t]);
        return Angles.deg(Math.atan2(-x, z));
    }

    private double most() {
        double out = 0.0;
        for (int i = 0; i < count; i++) {
            out = Math.max(out, pool.get(i).rows.worst());
        }
        return out;
    }

    private double measured() {
        return play() ? collect() : FAILED;
    }

    double[] all() {
        double[] out = new double[ticks];
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            System.arraycopy(piece.headings, 0, out, piece.from, piece.plan.ticks);
        }
        return out;
    }

    private void set(double[] headings) {
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            System.arraycopy(headings, piece.from, piece.headings, 0, piece.plan.ticks);
        }
    }

    private void rows(double beyond) {
        chain.rows = 0;
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            WindowRows rows = piece.rows;
            for (int k = 0; k < rows.count; k++) {
                double back = rows.lead[k];
                chain.row(piece.from + rows.tick[k], rows.normalX[k] * (1.0 - back), rows.normalX[k] * back,
                        rows.normalZ[k] * (1.0 - back), rows.normalZ[k] * back, rows.value[k] + (rows.value[k] > 0.0 ? beyond : 0.0));
            }
        }
    }

    boolean landAtOnce(int most) {
        List<List<PlanWholeSides.Choice>> open = new ArrayList<List<PlanWholeSides.Choice>>();
        for (int i = 0; i < count; i++) {
            open.add(new ArrayList<PlanWholeSides.Choice>(pool.get(i).sides.made));
        }
        pin();
        follow(LOOKS[0]);
        boolean landed = descend(most);
        for (int i = 0; !landed && i < count; i++) {
            pool.get(i).sides.made.clear();
            pool.get(i).sides.made.addAll(open.get(i));
        }
        return landed;
    }

    boolean landLater(List<PlanCandidate> plans, double possible, int most) {
        double nearest = worst;
        closed = false;
        boolean landed = landAgain(plans, possible, most, true) || SPLITS && landAgain(plans, possible, most, false) || closed && landLoose(plans, possible, most);
        worst = Math.min(nearest, worst);
        return landed;
    }

    private boolean landLoose(List<PlanCandidate> plans, double possible, int most) {
        closing = false;
        slows = STOPS_AXES;
        try {
            return begin(plans) && relax(possible) < possible && land(most);
        } finally {
            closing = CLOSES;
            slows = false;
        }
    }

    private boolean landAgain(List<PlanCandidate> plans, double possible, int most, boolean cutting) {
        slows = cutting && STOPS_AXES;
        splits = cutting && SPLITS;
        try {
            if (!begin(plans) || relax(possible) >= possible || !cutting && !strolls()) {
                return false;
            }
            List<List<PlanWholeSides.Choice>> made = made();
            if ((!cutting || cuts > 0) && land(most)) {
                return true;
            }
            for (int i = 0; i < count; i++) {
                pool.get(i).sides.made.clear();
                pool.get(i).sides.made.addAll(made.get(i));
            }
            return RESTS && rest() && land(most);
        } finally {
            slows = false;
            splits = SPLITS;
        }
    }

    private boolean strolls() {
        for (PlanWholeSides.Choice c : aimed) {
            if (c.aim.length < 2) {
                return true;
            }
        }
        return false;
    }

    private List<List<PlanWholeSides.Choice>> made() {
        List<List<PlanWholeSides.Choice>> out = new ArrayList<List<PlanWholeSides.Choice>>();
        for (int i = 0; i < count; i++) {
            out.add(new ArrayList<PlanWholeSides.Choice>(pool.get(i).sides.made));
        }
        return out;
    }

    boolean land(int most) {
        rests(true);
        try {
            return landAt(most);
        } finally {
            rests(false);
        }
    }

    boolean landFirst(int most) {
        rests(true);
        try {
            pin();
            follow(LOOKS[0]);
            return descend(most);
        } finally {
            rests(false);
        }
    }

    private void rests(boolean on) {
        for (int i = 0; i < count; i++) {
            pool.get(i).rows.gates.clear();
            pool.get(i).rollout.moveOn();
        }
        for (int c = 0; on && c < cuts; c++) {
            Piece piece = pieceOf(cutTick[c]);
            int tick = cutTick[c] - piece.from;
            piece.rows.gates.add(new WindowRows.Gate(tick, cutAxis[c] == 0, 0));
            if (RESTS_PLAYED && tick >= 1) {
                piece.rollout.rest(tick, cutAxis[c] == 0);
            }
        }
    }

    private boolean landAt(int most) {
        double nearest = FAILED;
        List<List<PlanWholeSides.Choice>> open = new ArrayList<List<PlanWholeSides.Choice>>();
        for (int i = 0; i < count; i++) {
            open.add(new ArrayList<PlanWholeSides.Choice>(pool.get(i).sides.made));
        }
        for (int i = 0; i < 2 * LOOKS.length + LEANS; i++) {
            if (i == 0) {
                pin();
            }
            for (int k = 0; i == LOOKS.length && k < count; k++) {
                pool.get(k).sides.made.clear();
                pool.get(k).sides.made.addAll(open.get(k));
            }
            if (i < 2 * LOOKS.length) {
                follow(LOOKS[i % LOOKS.length]);
            } else {
                steer(i - 2 * LOOKS.length);
            }
            if (descend(most)) {
                return true;
            }
            nearest = Math.min(nearest, worst);
            if (EDGES && i == EDGE_AFTER && fromEdge(most)) {
                return true;
            }
        }
        worst = nearest;
        return false;
    }

    private boolean fromEdge(int most) {
        Piece piece = pool.get(0);
        if (count != 1 || piece.plan.held != null || piece.plan.grab != null) {
            return false;
        }
        List<PlanWholeSides.Choice> made = new ArrayList<PlanWholeSides.Choice>(piece.sides.made);
        piece.sides.made.clear();
        steer(0);
        double[] headings = piece.headings.clone();
        Arrays.fill(headings, ticks, headings.length, headings[ticks - 1]);
        if (edges == null) {
            edges = new PlanEdgeTry(scene, origin, target);
            edges.startAt(origin, 0);
        }
        byte[] eased = piece.rollout.eased.clone();
        boolean open = edges.ask(piece.plan, headings, pathX, pathZ) == PlanEdgeTry.Verdict.OPEN;
        for (int turn = 0; open && turn < PlanEdgeTry.TURNS; turn++) {
            double[] next = edges.headings(turn, piece.rollout.eased);
            System.arraycopy(next, 0, piece.headings, 0, ticks);
            if (descend(most)) {
                return true;
            }
        }
        System.arraycopy(eased, 0, piece.rollout.eased, 0, eased.length);
        piece.sides.made.addAll(made);
        return false;
    }

    boolean touchAt(int tick) {
        for (int i = 0; i + 1 < count; i++) {
            if (tick == pool.get(i + 1).from) {
                return true;
            }
        }
        return false;
    }

    FastPlayer at(int tick) {
        Piece piece = pieceAt(tick);
        return piece.rollout.states[tick - piece.from];
    }

    boolean descend(int most) {
        double cost = measured();
        worst = FAILED;
        if (cost == FAILED) {
            return false;
        }
        double[] best = all();
        double damping = 1.0e-4;
        int stalls = 0;
        for (int round = 0; round < most; round++) {
            if (most() <= SOLVED) {
                if (lands()) {
                    worst = 0.0;
                    return true;
                }
                worst = most();
                return false;
            }
            load(false, false);
            rows(0.0);
            boolean gained = false;
            for (int attempt = 0; attempt < TRIES && !gained; attempt++) {
                set(turned(best, chain.headings(damping)));
                double now = measured();
                if (now < cost * (1.0 - 1.0e-6)) {
                    stalls = now > 0.98 * cost ? stalls + 1 : 0;
                    cost = now;
                    best = all();
                    damping = Math.max(1.0e-9, 0.2 * damping);
                    gained = true;
                } else {
                    damping *= 6.0;
                }
            }
            if (!gained || stalls > MOST_STALLS) {
                set(best);
                measured();
                break;
            }
        }
        worst = most();
        return worst <= SOLVED ? lands() : worst < POLISH_BELOW && polish();
    }

    private static double[] turned(double[] from, double[] step) {
        double most = 0.0;
        for (double v : step) {
            most = Math.max(most, Math.abs(v));
        }
        double scale = most > MOST_TURN ? MOST_TURN / most : 1.0;
        double[] out = from.clone();
        for (int j = 0; j < out.length; j++) {
            out[j] += Angles.deg(scale * step[j]);
        }
        return out;
    }

    private void margins(double margin) {
        for (int i = 0; i < count; i++) {
            pool.get(i).rows.margin = margin;
        }
    }

    private boolean polish() {
        margins(0.0);
        try {
            double[] best = all();
            double cost = measured();
            Random random = new Random(7L);
            int since = 0;
            for (int round = 0; round < POLISH_ROUNDS && since < POLISH_STALL; round++) {
                if (most() <= SOLVED) {
                    boolean landed = lands();
                    worst = landed ? 0.0 : worst;
                    return landed;
                }
                if (round % 3 != 2) {
                    load(false, false);
                    rows(1.0e-7 + random.nextDouble() * 5.0e-6);
                    set(turned(best, chain.headings(1.0e-7)));
                } else {
                    double[] next = best.clone();
                    for (int i = random.nextInt(3); i >= 0; i--) {
                        next[random.nextInt(ticks)] += (random.nextInt(9) - 4) * SINE_CELL * (random.nextInt(3) == 0 ? 20.0 : 1.0);
                    }
                    set(next);
                }
                double now = measured();
                if (now < cost) {
                    cost = now;
                    best = all();
                    worst = Math.min(worst, most());
                    since = 0;
                } else {
                    since++;
                    set(best);
                    measured();
                }
            }
            return false;
        } finally {
            margins(MARGIN);
        }
    }

    private boolean lands() {
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            System.arraycopy(piece.rollout.keys, 0, keys, piece.from, piece.plan.ticks);
            System.arraycopy(piece.rollout.yaws, 0, yaws, piece.from, piece.plan.ticks);
        }
        return judge.lands(keys, yaws);
    }

    String describe(boolean played) {
        play();
        double[] headings = all();
        System.arraycopy(bestX, 0, chain.thrustX, 0, ticks);
        System.arraycopy(bestZ, 0, chain.thrustZ, 0, ticks);
        chain.follow();
        if (!played) {
            place();
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            PlanReach.Climb held = piece.plan.held;
            out.append("piece ").append(i).append(" ticks ").append(piece.from).append(" to ").append(piece.from + piece.plan.ticks).append(": ").append(piece.plan.plan.text());
            out.append(held == null ? "" : String.format(java.util.Locale.ROOT, ", climb until %d, turn %d, ladder %d, touched at y %.4f", held.release, held.turn, held.ladder, piece.plan.trail[0][2])).append("\n");
            for (int k = 0; k < piece.plan.plan.size(); k++) {
                out.append("  contact ").append(k).append(":");
                for (double[] r : piece.plan.plan.contact(k).rects == null ? new ArrayList<double[]>() : piece.plan.plan.contact(k).rects) {
                    out.append(" ").append(Arrays.toString(r));
                }
                out.append("\n");
            }
            for (int j = 0; j < piece.plan.ticks; j++) {
                FastPlayer p = piece.rollout.states[j];
                int t = piece.from + j;
                out.append(String.format(java.util.Locale.ROOT, "%d x %.5f y %.5f z %.5f keys %s heading %.3f push %.4f of %.4f%n", t, p.posX, p.posY, p.posZ,
                        Integer.toBinaryString(piece.rollout.keys[j]), headings[t], Far.of(chain.thrustX[t], chain.thrustZ[t]), chain.radius[t]));
            }
        }
        return out.toString();
    }

    String trace() {
        StringBuilder out = new StringBuilder();
        if (Boolean.getBoolean("pkc.whole.trace")) {
            place();
            for (int t = 0; t <= ticks; t++) {
                FastPlayer p = at(t);
                out.append(String.format(java.util.Locale.ROOT, "\n%d %.4f %.4f %.4f u %.4f/%.4f", t, p.posX, p.posY, p.posZ, t < ticks ? Far.of(chain.thrustX[t], chain.thrustZ[t]) : 0.0, t < ticks ? chain.radius[t] : 0.0));
                for (PlanWholeSides.Choice c : kept) {
                    if (c.tick == t) {
                        out.append(" ").append("WENSo".charAt(c.side)).append(java.util.Arrays.toString(c.rect));
                    }
                }
            }
        }
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            for (int k = 0; k < piece.rows.count; k++) {
                if (piece.rows.value[k] > 1.0e-4) {
                    out.append(String.format(java.util.Locale.ROOT, " [%d: %s%s %.4f]", piece.from + piece.rows.tick[k], piece.rows.normalX[k] != 0.0 ? "x" : "z",
                            piece.rows.normalX[k] + piece.rows.normalZ[k] > 0.0 ? "<" : ">", piece.rows.value[k]));
                }
            }
        }
        return out.toString();
    }
}

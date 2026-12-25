package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.Sines;
import de.legoshi.parkourcalc.core.route.near.WindowScene;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class PlanCalmModel {

    static final int W = FastMovement.W;
    static final int A = FastMovement.A;
    static final int S = FastMovement.S;
    static final int D = FastMovement.D;
    static final int R = FastMovement.SPRINT;
    static final int MOVES = W | A | S | D | R;
    static final int[] SETS = {W | R, W | A | R, W | D | R, A, D, S, S | A, S | D, 0};
    static final double[] SIDE = {0, -45, 45, -90, 90, 180, -135, 135, 0};
    static final int STILL = 8;
    static final double[] SIDE_SIN = new double[SIDE.length];
    static final double[] SIDE_COS = new double[SIDE.length];

    static {
        for (int i = 0; i < SIDE.length; i++) {
            SIDE_SIN[i] = StrictMath.sin(Angles.rad(SIDE[i]));
            SIDE_COS[i] = StrictMath.cos(Angles.rad(SIDE[i]));
        }
    }

    private static final double INPUT = 0.98F;
    private static final double SNEAK = 0.3;
    static final double BOOST = 0.2;
    static final double FAST = 1.3;
    private static final double AIR = 0.91F;
    private static final double GRIP = 0.16277136F;
    static final double RUNG_SPEED = 0.15F;
    static final double SAME = 1.0e-7;
    private static final double CELL = 360.0 / 65536.0;
    private static final int CELLS = 3;
    static final double SAFE = 3.0e-5;
    static final double HAIR = 1.0e-5;
    private static final double PUSH = 1.0e-4;
    private static final double MORE = 1.0e-4;
    private static final double NEAR = 2.0;
    private static final double WATER = 0.8F;
    private static final double LAVA = 0.5;
    private static final double WEB = 0.25;
    private static final double MIRE = 0.4;
    private static final double GRAVITY = 0.08;
    private static final double SINKS = 0.9800000190734863;
    private static final double BOUNCE = 0.1;
    private static final double FLOW = 0.03;
    private static final double SOAK = 0.401;
    private static final double SINGE = 0.4000000059604645;
    private static final double SINGED = 0.10000000149011612;
    private static final double SKIN = 0.001;
    private static final double HALF_CELL = Math.PI / 65536.0;
    private static final int ARCS = 1024;
    private static final double[] ARC_SIN = new double[ARCS];
    private static final double[] ARC_COS = new double[ARCS];

    static {
        for (int i = 0; i < ARCS; i++) {
            ARC_SIN[i] = StrictMath.sin(Angles.rad(i * (360.0 / ARCS)));
            ARC_COS[i] = StrictMath.cos(Angles.rad(i * (360.0 / ARCS)));
        }
    }
    private static final double FAR = 1.0e9;
    private static final double ALIKE = 1.0e-3;
    private static final double TIGHT = 1.0e-3;
    private static final int MOST_STRAIN = 4;
    private static final double SINK = 0.02;
    private static final double CLIMB = 0.6000000238418579;
    private static final double KICKED = 0.30000001192092896;
    private static final double DOUBT = 0.003;
    private static final double CLEAR = 2.0e-5;
    private static final double THIN = 1.0e-4;
    private static final double NOTCH = 0.05;
    private static final int MOST_CUTS = 20;
    private static final double STEP = 0.6F;
    private static final double LEAP = 0.42F;
    private static final double LIFT = 0.1F;
    private static final double SOLE = 0.20000000298023224;
    private static final double JOINED = 2.0e-5;

    static final int PLACE = 0;
    static final int RAW = 1;
    static final int MOVE = 2;
    static final int REACH = 3;

    final FastPlayer[] trace;
    private final int[] keys;
    private final float[] yaws;
    private final double[] goal;
    int viaTick;
    double[] via;
    private final FastWorld world;
    final double inertia;
    private final FastWorld[] worlds;
    private final boolean[][] freed;
    private final boolean guessed;

    final int n;
    String gap = "";
    boolean sprintsAtStart;
    boolean joins;
    final boolean[] ground;
    final boolean[] jumps;
    final boolean[] sneaks;
    private final boolean[] blocked;
    final double[] pace;
    final double[] drag;
    final double[] slows;
    private final boolean[] walks;
    private final boolean[] burns;
    final int[][] hit;
    final double[][] wall;
    final double[][] press;
    final double[][] bias;
    final boolean[] wet;
    final double[][] push;
    final double[][] kick;
    final int[][] cuts;
    final double[][] trim;
    final boolean[][] stuck;
    final List<List<double[]>> ledges = new ArrayList<List<double[]>>();
    final boolean[] rung;
    private final boolean[] rungCounts;
    private final List<List<double[]>> bodies = new ArrayList<List<double[]>>();
    private final List<List<double[]>> sweeps = new ArrayList<List<double[]>>();
    private final List<List<double[]>> floors = new ArrayList<List<double[]>>();
    private final List<List<double[]>> pools = new ArrayList<List<double[]>>();
    private final List<List<double[]>> dries = new ArrayList<List<double[]>>();
    private final List<List<double[]>> tops = new ArrayList<List<double[]>>();
    private final List<List<double[]>> rungs = new ArrayList<List<double[]>>();
    private final List<List<double[]>> blips = new ArrayList<List<double[]>>();
    private final List<List<double[]>> vines = new ArrayList<List<double[]>>();
    private final List<List<double[]>> odd = new ArrayList<List<double[]>>();
    private final List<List<double[]>> bogs = new ArrayList<List<double[]>>();
    private final List<List<double[]>> snares = new ArrayList<List<double[]>>();
    private final List<List<double[]>> leaps = new ArrayList<List<double[]>>();
    private final double[][] hops;
    private final double[][] caps;

    private final double[] sideRoom = new double[4];
    int count;
    double[] motion;
    int[] kind = new int[64];
    int[] tick = new int[64];
    int[] axis = new int[64];
    double[] sign = new double[64];
    double[] limit = new double[64];
    double[] give = new double[64];
    double[] rest = new double[64];

    final class Path {
        final double[][] thrust = new double[2][n];
        final double[][] place = new double[2][n + 1];
        final double[][] raw = new double[2][n];
        final double[][] move = new double[2][n];
        final boolean[][] keeps = new boolean[2][n];
        final boolean[][] clamped = new boolean[2][n];
        final double[] two = new double[2];
        double[] miss = new double[0];
        double missed;
        private float[] known;
        private int[] set;
        private int tied;
        private boolean enters;
    }

    PlanCalmModel(FastWorld world, FastWorld[] worlds, FastPlayer[] trace, int[] keys, float[] yaws, double[] goal) {
        this(world, worlds, trace, keys, yaws, goal, null);
    }

    PlanCalmModel(FastWorld world, FastWorld[] worlds, FastPlayer[] trace, int[] keys, float[] yaws, double[] goal, boolean[][] freed) {
        this(world, worlds, trace, keys, yaws, goal, freed, false);
    }

    PlanCalmModel(FastWorld world, FastWorld[] worlds, FastPlayer[] trace, int[] keys, float[] yaws, double[] goal, boolean[][] freed, boolean guessed) {
        this.guessed = guessed;
        this.freed = freed;
        this.world = world;
        this.worlds = worlds;
        this.trace = trace;
        inertia = world.rules().speedCut;
        this.keys = keys;
        this.yaws = yaws;
        this.goal = goal;
        n = keys.length;
        ground = new boolean[n];
        jumps = new boolean[n];
        sneaks = new boolean[n];
        blocked = new boolean[n];
        pace = new double[n];
        drag = new double[n];
        slows = new double[n];
        walks = new boolean[n];
        burns = new boolean[n];
        hit = new int[2][n];
        wall = new double[2][n];
        press = new double[2][n];
        bias = new double[2][n];
        wet = new boolean[n];
        push = new double[2][n];
        kick = new double[2][n];
        cuts = new int[2][n];
        trim = new double[2][n];
        stuck = new boolean[2][n];
        hops = new double[n][];
        caps = new double[n][];
        rung = new boolean[n + 1];
        rungCounts = new boolean[n + 1];
        read();
        if (gap.isEmpty()) {
            for (int t = 0; t < n; t++) {
                gather(t);
            }
        }
    }

    private FastWorld worldAt(int t) {
        return worlds == null ? world : worlds[Math.min(t, worlds.length - 1)];
    }

    static int floor(double v) {
        return (int) Math.floor(v);
    }

    static double x(FastPlayer p, int axis) {
        return axis == 0 ? p.posX : p.posZ;
    }

    private static double motion(FastPlayer p, int axis) {
        return axis == 0 ? p.motionX : p.motionZ;
    }

    static int setOf(int keys) {
        int moves = keys & (W | A | S | D);
        for (int i = 0; i < SETS.length; i++) {
            if ((SETS[i] & (W | A | S | D)) == moves) {
                return i;
            }
        }
        return STILL;
    }

    private void read() {
        sprintsAtStart = trace[0].jumpMovementFactor > 0.021F;
        double[] v = new double[2];
        boolean strays = false;
        for (int t = 0; t < n; t++) {
            FastPlayer a = trace[t];
            FastPlayer b = trace[t + 1];
            strays |= freed != null && t > 0 && (freed[0][t - 1] || freed[1][t - 1]);
            burns[t] = (b.medium & (Movement189.MEDIUM_WATER | Movement189.MEDIUM_LAVA)) == Movement189.MEDIUM_LAVA;
            wet[t] = burns[t] || (b.medium & Movement189.MEDIUM_WATER) != 0;
            ground[t] = a.onGround && !wet[t];
            jumps[t] = ground[t] && (keys[t] & FastMovement.JUMP) != 0 && b.jumpTicks == 10;
            sneaks[t] = (keys[t] & FastMovement.SNEAK) != 0;
            blocked[t] = a.collidedHorizontally;
            walks[t] = (keys[t] & (W | R)) == W && !b.sprinting;
            double slip = burns[t] ? LAVA : wet[t] ? WATER : a.onGround ? worldAt(t).at(floor(a.posX), floor(a.minY) - 1, floor(a.posZ)).slipperiness * AIR : AIR;
            slows[t] = a.inWeb ? WEB : 1.0;
            drag[t] = a.inWeb ? 0.0 : slip * loss(t, b);
            pace[t] = ground[t] ? 0.1 * (1.0 + 0.2 * a.speed) * Math.max(0.0, 1.0 - 0.15 * a.slowness) * GRIP / (slip * slip * slip) : 0.02;
            rung[t] = !wet[t] && (b.medium & Movement189.MEDIUM_LADDER) != 0;
            rungCounts[t] = !wet[t] && (a.motionY < -RUNG_SPEED || sneaks[t] && a.motionY < 0.0) || a.collidedHorizontally && t > 0 && !wet[t - 1];
            float turn = yaws[t] * (float) Math.PI / 180.0F;
            thrust(t, Sines.sin(turn), Sines.cos(turn), setOf(keys[t]), t == 0 ? sprintsAtStart : trace[t].jumpMovementFactor > 0.021F, v);
            for (int i = 0; i < 2; i++) {
                if (freed != null && freed[i][t]) {
                    continue;
                }
                double from = motion(a, i);
                double move = (Math.abs(from) < inertia ? 0.0 : from) + v[i];
                if (rung[t] && Math.abs(move) > RUNG_SPEED) {
                    move = Math.signum(move) * RUNG_SPEED;
                }
                move *= slows[t];
                double moved = x(b, i) - x(a, i);
                boolean stopped = b.collidedHorizontally && motion(b, i) == 0.0;
                if (wet[t] && !stopped && Math.abs(moved - move) < FLOW) {
                    push[i][t] = moved - move;
                    move = moved;
                }
                if (!stopped && ground[t] && sneaks[t] && Math.abs(move - moved) > ALIKE && cut(i, t, move, moved)) {
                    continue;
                }
                if (!stopped && !guessed) {
                    kick[i][t] = motion(b, i) - drag[t] * moved;
                }
                if (Math.abs(move - moved) <= ALIKE && !stopped) {
                    continue;
                }
                if (!stopped && (strays || guessed)) {
                    continue;
                }
                if (!stopped) {
                    gap = "move at " + t;
                    return;
                }
                boolean again = t > 0 && hit[i][t - 1] != 0 && Math.abs(moved) < SAME;
                boolean grazed = slows[t] == 1.0 && Math.abs(moved) > inertia;
                if (Math.abs(move - moved) <= SAME && !again && !grazed) {
                    continue;
                }
                hit[i][t] = again ? hit[i][t - 1] : (Math.abs(move - moved) <= SAME ? moved > 0.0 : move > moved) ? 1 : -1;
                wall[i][t] = x(b, i);
                press[i][t] = Math.abs(move - moved) <= SAME ? 0.0 : PUSH;
            }
        }
    }

    private double loss(int t, FastPlayer b) {
        double out = Math.pow(MIRE, touched(t, b, BlockKind.SOUL_SAND, true).size());
        if (b.onGround && !sneaks[t] && worldAt(t).at(floor(b.posX), floor(b.posY - SOLE), floor(b.posZ)).has(BlockKind.SLIME)) {
            double bounce = Math.abs(b.motionY / SINKS + GRAVITY);
            out *= bounce < BOUNCE ? 0.4 + 0.2 * bounce : 1.0;
        }
        return out;
    }

    private List<double[]> touched(int t, FastPlayer p, int flag, boolean inside) {
        List<double[]> out = new ArrayList<double[]>();
        FastWorld w = worldAt(t);
        for (int bx = floor(p.posX - NEAR); bx <= floor(p.posX + NEAR); bx++) {
            for (int bz = floor(p.posZ - NEAR); bz <= floor(p.posZ + NEAR); bz++) {
                double[] cell = cell(bx, bz, WindowScene.HALF_WIDTH - SKIN);
                boolean in = within(cell, p.posX, p.posZ);
                for (int by = floor(p.posY + SKIN); by <= floor(p.posY + WindowScene.BODY - SKIN); by++) {
                    if (in == inside && w.at(bx, by, bz).has(flag)) {
                        out.add(cell);
                    }
                }
            }
        }
        return out;
    }

    private static double[] cell(int bx, int bz, double wide) {
        return new double[]{bx - wide, bx + 1 + wide, bz - wide, bz + 1 + wide};
    }

    private boolean cut(int i, int t, double move, double moved) {
        double way = Math.signum(move);
        double left = Math.abs(move);
        for (int k = 1; k <= MOST_CUTS && left > 0.0; k++) {
            left = left <= NOTCH ? 0.0 : left - NOTCH;
            if (Math.abs(way * left - moved) < ALIKE) {
                cuts[i][t] = k;
                stuck[i][t] = left == 0.0;
                trim[i][t] = left == 0.0 ? 0.0 : -way * k * NOTCH;
                return true;
            }
        }
        return false;
    }

    private void ledge(int i, int t, double[][] place) {
        int o = 1 - i;
        double way = Math.signum(motion(trace[t + 1], i));
        double end = -FAR;
        for (double[] r : ledges.get(t)) {
            if (place[o][t] > r[2 * o] && place[o][t] < r[2 * o + 1] && place[i][t] > r[2 * i] && place[i][t] < r[2 * i + 1]) {
                end = Math.max(end, way > 0.0 ? r[2 * i + 1] : -r[2 * i]);
            }
        }
        if (end == -FAR) {
            return;
        }
        double back = (cuts[i][t] - 1) * NOTCH;
        row(RAW, t, i, -way, end + back + SAFE);
        if (stuck[i][t]) {
            row(MOVE, t, i, way, CLEAR - cuts[i][t] * NOTCH);
        }
    }

    boolean sprintsAfter(int t, int set, boolean before) {
        return (SETS[set] & W) != 0 && !sneaks[t] && !blocked[t] && (before || !walks[t]);
    }

    boolean sprints(int[] set) {
        boolean fast = sprintsAtStart;
        for (int t = 0; t < n; t++) {
            fast = sprintsAfter(t, set[t], fast);
        }
        return fast;
    }

    int keysOf(int t, int set) {
        return walks[t] ? SETS[set] & ~R : SETS[set];
    }

    boolean leans(int t) {
        for (int i = 0; i < 2 && t > 0; i++) {
            if (hit[i][t] != 0 && Math.abs(x(trace[t], i) - wall[i][t]) < SAME && push[i][t] == 0.0) {
                return true;
            }
        }
        return false;
    }

    void thrust(int t, double yaw, int set, boolean sprintBefore, double[] out) {
        double turns = Math.rint(yaw * (ARCS / 360.0));
        int arc = (int) turns & ARCS - 1;
        double rest = Angles.rad(yaw - turns * (360.0 / ARCS));
        double a = rest - (yaw < 0.0 ? -HALF_CELL : HALF_CELL);
        double b = rest - (yaw < -90.0 ? -HALF_CELL : HALF_CELL);
        double sin = ARC_SIN[arc] * near(a) + ARC_COS[arc] * small(a);
        double cos = ARC_COS[arc] * near(b) - ARC_SIN[arc] * small(b);
        thrust(t, sin, cos, set, sprintBefore, out);
    }

    private static double small(double a) {
        double q = a * a;
        return a * (1.0 - q / 6.0 * (1.0 - q / 20.0));
    }

    private static double near(double a) {
        double q = a * a;
        return 1.0 - 0.5 * q * (1.0 - q / 12.0 * (1.0 - q / 30.0));
    }

    void track(float[] yaws, int[] set, Path path, int from) {
        double[] at = {x(trace[0], 0), x(trace[0], 1)};
        double[] speed = {motion(trace[0], 0), motion(trace[0], 1)};
        double[] v = new double[2];
        boolean fast = sprintsAtStart;
        for (int t = 0; t < n; t++) {
            boolean fixed = t < from || set[t] == STILL || path.clamped[0][t] || path.clamped[1][t];
            double ahead = drag[t] < 1.0 ? drag[t] / (1.0 - drag[t]) : 0.0;
            float given = yaws[t];
            double least = Double.POSITIVE_INFINITY;
            for (int j = 0; j <= (fixed ? 0 : 2 * CELLS); j++) {
                float tried = (float) (given + CELL * ((j & 1) == 0 ? j / 2 : -(j + 1) / 2));
                exact(t, tried, set[t], fast, v);
                double cost = 0.0;
                for (int i = 0; i < 2 && !fixed; i++) {
                    if (hit[i][t] == 0) {
                        double faster = (path.keeps[i][t] ? speed[i] + push[i][t] : 0.0) + v[i] - path.move[i][t];
                        double off = at[i] - path.place[i][t] + slows[t] * faster;
                        double later = off + ahead * faster;
                        cost += off * off + later * later;
                    }
                }
                if (cost < least) {
                    least = cost;
                    yaws[t] = tried;
                }
            }
            exact(t, yaws[t], set[t], fast, v);
            for (int i = 0; i < 2; i++) {
                double move = (path.keeps[i][t] ? speed[i] + push[i][t] : 0.0) + v[i];
                double goes = slows[t] * (rung[t] && Math.abs(move) > RUNG_SPEED ? Math.signum(move) * RUNG_SPEED : move);
                at[i] = hit[i][t] != 0 ? wall[i][t] : at[i] + (stuck[i][t] ? 0.0 : goes + trim[i][t] + bias[i][t]);
                speed[i] = hit[i][t] != 0 ? 0.0 : drag[t] * goes + kick[i][t];
            }
            fast = sprintsAfter(t, set[t], fast);
        }
    }

    private void exact(int t, float yaw, int set, boolean sprintBefore, double[] out) {
        float turn = yaw * (float) Math.PI / 180.0F;
        thrust(t, Sines.sin(turn), Sines.cos(turn), set, sprintBefore, out);
    }

    private void thrust(int t, double sin, double cos, int set, boolean sprintBefore, double[] out) {
        boolean fast = !wet[t] && (ground[t] ? sprintsAfter(t, set, sprintBefore) : sprintBefore);
        double size = set == STILL ? 0.0 : pace[t] * (fast ? FAST : 1.0) * length(set, sneaks[t]);
        out[0] = -(sin * SIDE_COS[set] + cos * SIDE_SIN[set]) * size;
        out[1] = (cos * SIDE_COS[set] - sin * SIDE_SIN[set]) * size;
        if (jumps[t] && sprintsAfter(t, set, sprintBefore)) {
            out[0] -= sin * BOOST;
            out[1] += cos * BOOST;
        }
    }

    static double length(int set, boolean sneaks) {
        double one = INPUT * (sneaks ? SNEAK : 1.0);
        return SIDE[set] % 90.0 != 0.0 ? Math.min(1.0, one * Math.sqrt(2.0)) : one;
    }

    private void gather(int t) {
        RunGroup.check();
        FastPlayer a = trace[t];
        FastPlayer b = trace[t + 1];
        FastWorld w = worldAt(t);
        List<double[]> body = new ArrayList<double[]>();
        List<double[]> sweep = new ArrayList<double[]>();
        List<double[]> floor = new ArrayList<double[]>();
        List<double[]> ladders = new ArrayList<double[]>();
        List<double[]> pool = new ArrayList<double[]>();
        List<double[]> dry = new ArrayList<double[]>();
        List<double[]> over = new ArrayList<double[]>();
        List<double[]> tops = new ArrayList<double[]>();
        List<double[]> beside = new ArrayList<double[]>();
        List<double[]> leap = new ArrayList<double[]>();
        List<double[]> cap = new ArrayList<double[]>();
        List<double[]> lid = new ArrayList<double[]>();
        List<double[]> ledge = new ArrayList<double[]>();
        double head = a.posY + WindowScene.BODY - SAME;
        double foot = a.onGround || b.onGround ? Math.min(a.posY, b.posY) + STEP + SAME : -FAR;
        double out = a.posY + (b.collidedVertically ? 0.0 : b.posY - a.posY) * (burns[t] ? LAVA : WATER) - SINK + CLIMB;
        boolean leans = wet[t] && b.collidedHorizontally;
        boolean apart = t + 1 < n && !wet[t + 1] && !rung[t + 1] && !b.onGround;
        boolean stands = b.onGround;
        boolean bumps = b.collidedVertically && !b.onGround && b.posY >= a.posY;
        for (int bx = floor(b.posX - NEAR); bx <= floor(b.posX + NEAR); bx++) {
            for (int bz = floor(b.posZ - NEAR); bz <= floor(b.posZ + NEAR); bz++) {
                for (int by = floor(Math.min(a.posY, b.posY)) - 2; by <= floor(Math.max(a.posY, b.posY) + WindowScene.BODY) + 1; by++) {
                    BlockKind block = w.at(bx, by, bz);
                    for (int q = 0; q < block.boxCount; q++) {
                        double low = by + block.boxes[q * 6 + 1];
                        double top = by + block.boxes[q * 6 + 4];
                        double[] rect = WindowScene.grown(block.boxes, q * 6, bx, bz);
                        if (around(rect, a.posX, a.posZ, guessed ? GRAZES : SAME) && top > a.posY + SAME && low < a.posY + WindowScene.BODY - SAME) {
                            continue;
                        }
                        if (bumps && Math.abs(top - b.posY) < SAME) {
                            tops.add(rect);
                        }
                        if (stands && Math.abs(top - b.posY) < SAME || bumps && Math.abs(low - b.posY - WindowScene.BODY) < SAME) {
                            floor.add(rect);
                        } else if (top > b.posY + SAME && low < b.posY + WindowScene.BODY - SAME) {
                            (top <= foot && within(rect, b.posX, a.posZ) ? leap : body).add(rect);
                        }
                        if (cuts[0][t] + cuts[1][t] > 0 && top > a.posY - 1.0 && low < a.posY + WindowScene.BODY - 1.0) {
                            ledge.add(rect);
                        }
                        if (low >= head && low < head + LEAP + LIFT * a.jumpBoost) {
                            if (within(rect, b.posX, a.posZ)) {
                                cap.add(rect);
                            } else if (within(rect, b.posX, b.posZ)) {
                                lid.add(rect);
                            }
                        }
                        boolean fallen = top > b.posY + SAME && top <= a.posY + SAME;
                        boolean risen = low < b.posY + WindowScene.BODY - SAME && low >= a.posY + WindowScene.BODY - SAME;
                        if (fallen || risen) {
                            sweep.add(rect);
                        }
                    }
                    if (leans) {
                        for (int q = 0; q < block.boxCount; q++) {
                            if (by + block.boxes[q * 6 + 4] > out && by + block.boxes[q * 6 + 1] < out + WindowScene.BODY) {
                                over.add(WindowScene.grown(block.boxes, q * 6, bx, bz));
                            }
                        }
                        if ((block.has(BlockKind.WATER) || block.has(BlockKind.LAVA)) && by >= floor(out) && by <= floor(out + WindowScene.BODY)) {
                            over.add(new double[]{bx - WindowScene.HALF_WIDTH, bx + 1 + WindowScene.HALF_WIDTH,
                                    bz - WindowScene.HALF_WIDTH, bz + 1 + WindowScene.HALF_WIDTH});
                        }
                    }
                    if (block.has(BlockKind.WATER) && by + 1 > a.posY + SOAK && by < a.posY + WindowScene.BODY - SOAK) {
                        (wet[t] && !burns[t] ? pool : dry).add(cell(bx, bz, WindowScene.HALF_WIDTH - SKIN));
                    }
                    if (block.has(BlockKind.LAVA) && wet[t] == burns[t] && by + 1 > a.posY + SINGE && by <= a.posY + WindowScene.BODY - SINGE) {
                        (burns[t] ? pool : dry).add(cell(bx, bz, WindowScene.HALF_WIDTH - SINGED));
                    }
                    if (apart && by == floor(b.posY) && block.has(BlockKind.LADDER)) {
                        beside.add(new double[]{bx, bx + 1, bz, bz + 1});
                    }
                    if (rungCounts[t] && by == floor(a.posY) && block.has(BlockKind.LADDER)) {
                        ladders.add(new double[]{bx, bx + 1, bz, bz + 1});
                    }
                }
            }
        }
        if (jumps[t] && bumps && !over(floor, a)) {
            if (b.posY > a.posY + SAME && over(tops, b)) {
                floor = tops;
            } else if (!leap.isEmpty() || !cap.isEmpty()) {
                floor = tops;
                hops[t] = leap.isEmpty() ? cap.get(0) : leap.get(0);
                caps[t] = leap.isEmpty() ? cap.get(0) : null;
            } else if (!lid.isEmpty()) {
                floor = lid;
            } else {
                gap = "clipped jump at " + t;
            }
        }
        blips.add(stands && floor.isEmpty() ? blip(w, a, b, floor) : new ArrayList<double[]>());
        vines.add(beside);
        leaps.add(leap);
        ledges.add(ledge);
        odd.add(strange(w, t));
        bogs.add(touched(t, b, BlockKind.SOUL_SAND, false));
        snares.add(touched(t, b, BlockKind.WEB, b.inWeb));
        bodies.add(body);
        sweeps.add(sweep);
        floors.add(floor);
        rungs.add(ladders);
        pools.add(pool);
        dries.add(dry);
        this.tops.add(over);
    }

    private static List<double[]> blip(FastWorld w, FastPlayer a, FastPlayer b, List<double[]> floor) {
        List<double[]> kept = new ArrayList<double[]>();
        if (a.onGround || a.motionY >= 0.0 || Math.abs(b.posY - a.posY) > SAME) {
            return kept;
        }
        double pad = -FAR;
        for (int pass = 0; pass < 3; pass++) {
            for (int bx = floor(b.posX - NEAR); bx <= floor(b.posX + NEAR); bx++) {
                for (int bz = floor(b.posZ - NEAR); bz <= floor(b.posZ + NEAR); bz++) {
                    for (int by = floor(a.posY + a.motionY) - 2; by <= floor(a.posY); by++) {
                        BlockKind block = w.at(bx, by, bz);
                        for (int q = 0; q < block.boxCount; q++) {
                            double top = by + block.boxes[q * 6 + 4];
                            double[] rect = WindowScene.grown(block.boxes, q * 6, bx, bz);
                            if (top < a.posY + a.motionY - SAME || top > a.posY + SAME) {
                                continue;
                            }
                            if (pass == 0 && within(rect, a.posX, a.posZ)) {
                                pad = Math.max(pad, top);
                            } else if (pass == 1 && Math.abs(top - pad) < SAME) {
                                floor.add(rect);
                            } else if (pass == 2 && pad > -FAR && top > pad + SAME) {
                                kept.add(rect);
                            }
                        }
                    }
                }
            }
        }
        return kept;
    }

    private List<double[]> strange(FastWorld w, int t) {
        FastPlayer a = trace[t];
        List<double[]> out = new ArrayList<double[]>();
        boolean lands = t > 0 && a.collidedVertically;
        if (!ground[t] && !lands) {
            return out;
        }
        FastWorld before = worldAt(Math.max(0, t - 1));
        int x = floor(a.posX);
        int z = floor(a.posZ);
        int low = floor(a.posY - SOLE);
        float slip = w.at(x, floor(a.posY) - 1, z).slipperiness;
        boolean bounces = before.at(x, low, z).has(BlockKind.SLIME);
        for (int bx = floor(a.posX - NEAR); bx <= floor(a.posX + NEAR); bx++) {
            for (int bz = floor(a.posZ - NEAR); bz <= floor(a.posZ + NEAR); bz++) {
                if (ground[t] && w.at(bx, floor(a.posY) - 1, bz).slipperiness != slip
                        || lands && before.at(bx, low, bz).has(BlockKind.SLIME) != bounces) {
                    out.add(new double[]{bx, bx + 1, bz, bz + 1});
                }
            }
        }
        return out;
    }

    private static boolean over(List<double[]> rects, FastPlayer p) {
        for (double[] r : rects) {
            if (within(r, p.posX, p.posZ)) {
                return true;
            }
        }
        return false;
    }

    private static boolean around(double[] r, double x, double z, double deep) {
        return x > r[0] + deep && x < r[1] - deep && z > r[2] + deep && z < r[3] - deep;
    }

    private static boolean within(double[] r, double x, double z) {
        return x > r[0] && x < r[1] && z > r[2] && z < r[3];
    }

    boolean measured;
    private float[] known;
    private int loose;
    private int tied;
    boolean[][] held;
    private boolean[][] guarded;
    private int strain;
    private double[][] low;
    private double[][] high;
    private boolean[][] lowWall;
    private boolean[][] highWall;

    void freeze(double[][] place) {
        trapped = false;
        low = new double[2][n + 1];
        high = new double[2][n + 1];
        lowWall = new boolean[2][n + 1];
        highWall = new boolean[2][n + 1];
        for (int i = 0; i < 2; i++) {
            Arrays.fill(low[i], -FAR);
            Arrays.fill(high[i], FAR);
        }
        count = 0;
        for (int t = 0; t < n; t++) {
            contacts(t, place);
            sides(t, place);
        }
        for (int t = 0; t < n; t++) {
            double[] box = hops[t];
            if (box != null) {
                within(0, t + 1, box[0], box[1]);
                within(1, t, box[2], box[3]);
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int t = 0; t < n; t++) {
                shut(t, place, pass == 0);
            }
        }
        for (int i = 0; i < 2; i++) {
            ends(i);
            borders(i);
        }
    }

    void loosen() {
        for (int k = 0; k < count; k++) {
            int t = tick[k];
            if (kind[k] == PLACE && t > 0 && t + 2 <= n && trace[t].onGround && trace[t + 1].onGround && trace[t + 2].onGround) {
                limit[k] -= LOOSE;
            }
        }
    }

    private static final double GRAZES = 0.02;
    private static final double LOOSE = 1.0;

    private void contacts(int t, double[][] place) {
        if (trace[t + 1].collidedVertically && !floors.get(t).isEmpty()) {
            boolean steps = ground[t] && !jumps[t] && (trace[t + 1].posY > trace[t].posY + SAME || stepsBack(floors.get(t), t))
                    || !over(floors.get(t), trace[t]) && over(floors.get(t), trace[t + 1]);
            stay(floors.get(t), overGap(t, place, steps) ? t + 1 : t, place);
            if (sneaks[t] && ground[t] && trace[t + 1].onGround) {
                stay(floors.get(t), t + 1, place);
            }
        }
        if (!blips.get(t).isEmpty()) {
            stay(blips.get(t), t + 1, place);
        }
        if (rungCounts[t] && rung[t]) {
            stay(rungs.get(t), t, place);
        }
        if (wet[t] && t > 0) {
            stay(pools.get(t), t, place);
        }
        if (trace[t + 1].inWeb) {
            stay(snares.get(t), t + 1, place);
        }
        if ((trace[t + 1].medium & Movement189.MEDIUM_SOUL_SAND) != 0) {
            for (double[] cell : touched(t, trace[t + 1], BlockKind.SOUL_SAND, true)) {
                stay(Collections.singletonList(cell), t + 1, place);
            }
        }
        if (!tops.get(t).isEmpty()) {
            reach(t, place);
        }
    }

    private void sides(int t, double[][] place) {
        for (int i = 0; i < 2; i++) {
            if (cuts[i][t] > 0) {
                ledge(i, t, place);
            }
            if (hit[i][t] != 0) {
                lean(i, t, place);
                row(RAW, t, i, -hit[i][t], hit[i][t] * wall[i][t] + press[i][t]);
            }
        }
    }

    private void shut(int t, double[][] place, boolean first) {
        if (caps[t] != null) {
            avoid(caps[t], t, t, place, first);
        }
        for (double[] box : leaps.get(t)) {
            avoid(box, t + 1, t + 1, place, first);
        }
        for (double[] box : bodies.get(t)) {
            avoid(box, t, t + 1, place, first);
        }
        for (double[] box : vines.get(t)) {
            avoid(box, t + 1, t + 1, place, first);
        }
        for (double[] box : odd.get(t)) {
            avoid(box, t, t, place, first);
        }
        for (double[] box : bogs.get(t)) {
            avoid(box, t + 1, t + 1, place, first);
        }
        if (!trace[t + 1].inWeb) {
            for (double[] box : snares.get(t)) {
                avoid(box, t + 1, t + 1, place, first);
            }
        }
        shutRest(t, place, first);
    }

    private void shutRest(int t, double[][] place, boolean first) {
        for (double[] box : sweeps.get(t)) {
            avoid(box, t, t, place, first);
        }
        if (t > 0) {
            for (double[] box : dries.get(t)) {
                avoid(box, t, t, place, first);
            }
        }
        FastPlayer b = trace[t + 1];
        if (t + 1 < n && b.onGround && Math.abs(b.posY - trace[n].posY) < SAME && !within(goal, b.posX, b.posZ)) {
            avoid(goal, t + 1, t + 1, place, first);
        }
        if (rungCounts[t] && !rung[t]) {
            for (double[] box : rungs.get(t)) {
                avoid(box, t, t, place, first);
            }
        }
    }

    private void ends(int i) {
        within(i, n, goal[2 * i], goal[2 * i + 1]);
        if (via != null) {
            within(i, viaTick, via[2 * i], via[2 * i + 1]);
        }
        if (joins && hit[i][n - 1] == 0) {
            double move = (motion(trace[n], i) - kick[i][n - 1]) / drag[n - 1];
            row(MOVE, n - 1, i, 1, -move - JOINED);
            row(MOVE, n - 1, i, -1, move - JOINED);
        }
        if (motion != null && drag[n - 1] > 0.0 && hit[i][n - 1] == 0) {
            row(MOVE, n - 1, i, -1, (motion[2 * i] - kick[i][n - 1]) / drag[n - 1]);
            row(MOVE, n - 1, i, 1, (kick[i][n - 1] - motion[2 * i + 1]) / drag[n - 1]);
        }
    }

    private void borders(int i) {
        for (int t = 1; t <= n; t++) {
            if (hit[i][t - 1] != 0) {
                continue;
            }
            double room = Math.max(0.0, high[i][t] - low[i][t]);
            if (low[i][t] > -FAR) {
                border(t, i, -1, low[i][t], room);
            }
            if (high[i][t] < FAR) {
                border(t, i, 1, high[i][t], room);
            }
        }
    }

    private void reach(int t, double[][] place) {
        double[] at = new double[2];
        double[] from = {-FAR, -FAR};
        double[] to = {FAR, FAR};
        for (int i = 0; i < 2; i++) {
            at[i] = place[i][t + 1] + (hit[i][t] != 0 ? 0.0 : drag[t] * (place[i][t + 1] - place[i][t]) + kick[i][t]);
        }
        if (trace[t + 1].motionY == KICKED) {
            for (double[] box : tops.get(t)) {
                int best = -1;
                double most = -FAR;
                for (int side = 0; side < 4; side++) {
                    int i = side / 2;
                    double room = side % 2 == 0 ? box[2 * i] - at[i] : at[i] - box[2 * i + 1];
                    if (hit[i][t] != 0) {
                        room = room >= -SAME ? FAR : -FAR;
                    }
                    if (room > most) {
                        most = room;
                        best = side;
                    }
                }
                if (most > NEAR || best < 0) {
                    continue;
                }
                int i = best / 2;
                if (best % 2 == 0) {
                    to[i] = Math.min(to[i], box[2 * i]);
                } else {
                    from[i] = Math.max(from[i], box[2 * i + 1]);
                }
            }
        } else {
            double[] best = null;
            double most = -FAR;
            for (double[] r : tops.get(t)) {
                double room = Math.min(Math.min(at[0] - r[0], r[1] - at[0]), Math.min(at[1] - r[2], r[3] - at[1]));
                if (room > most) {
                    most = room;
                    best = r;
                }
            }
            if (best == null || most > NEAR) {
                return;
            }
            for (int i = 0; i < 2; i++) {
                from[i] = best[2 * i];
                to[i] = best[2 * i + 1];
            }
        }
        for (int i = 0; i < 2; i++) {
            if (hit[i][t] != 0) {
                continue;
            }
            if (from[i] > -FAR) {
                row(REACH, t, i, -1, from[i] + SAFE);
            }
            if (to[i] < FAR) {
                row(REACH, t, i, 1, -to[i] + SAFE);
            }
        }
    }

    private static double room(double[] r, double x, double z) {
        return Math.min(Math.min(x - r[0], r[1] - x), Math.min(z - r[2], r[3] - z));
    }

    private boolean overGap(int t, double[][] place, boolean known) {
        if (!ground[t] || jumps[t] || !trace[t + 1].onGround || Math.abs(trace[t + 1].posY - trace[t].posY) > SAME) {
            return known;
        }
        double before = -FAR;
        double after = -FAR;
        for (double[] r : floors.get(t)) {
            before = Math.max(before, room(r, place[0][t], place[1][t]));
            after = Math.max(after, room(r, place[0][t + 1], place[1][t + 1]));
        }
        return before < -GAPPED ? after > before : before <= GAPPED && known;
    }

    private static final double GAPPED = 0.01;

    private boolean stepsBack(List<double[]> rects, int t) {
        double before = -FAR;
        double after = -FAR;
        for (double[] r : rects) {
            before = Math.max(before, room(r, x(trace[t], 0), x(trace[t], 1)));
            after = Math.max(after, room(r, x(trace[t + 1], 0), x(trace[t + 1], 1)));
        }
        return before < -SAME && after > before;
    }

    private boolean walled(double[] r, int t, double[][] place) {
        if (t == 0) {
            return false;
        }
        double[] at = new double[2];
        for (int i = 0; i < 2; i++) {
            double inset = Math.min(ALIKE, 0.5 * (r[2 * i + 1] - r[2 * i]));
            at[i] = Math.max(r[2 * i] + inset, Math.min(r[2 * i + 1] - inset, place[i][t]));
        }
        for (double[] box : bodies.get(t - 1)) {
            if (within(box, at[0], at[1])) {
                return true;
            }
        }
        return false;
    }

    private void stay(List<double[]> rects, int t, double[][] place) {
        double[] best = null;
        double most = -FAR;
        for (double[] r : rects) {
            double room = room(r, place[0][t], place[1][t]) - (walled(r, t, place) ? NEAR : 0.0);
            if (room > most) {
                most = room;
                best = r;
            }
        }
        if (best == null) {
            return;
        }
        double[] wide = best.clone();
        for (boolean grows = true; grows; ) {
            grows = false;
            for (double[] r : rects) {
                for (int i = 0; i < 2; i++) {
                    int o = 2 - 2 * i;
                    if (Math.abs(r[o] - wide[o]) < SAME && Math.abs(r[o + 1] - wide[o + 1]) < SAME
                            && r[2 * i] <= wide[2 * i + 1] + SAME && r[2 * i + 1] >= wide[2 * i] - SAME
                            && (r[2 * i] < wide[2 * i] - SAME || r[2 * i + 1] > wide[2 * i + 1] + SAME)) {
                        wide[2 * i] = Math.min(wide[2 * i], r[2 * i]);
                        wide[2 * i + 1] = Math.max(wide[2 * i + 1], r[2 * i + 1]);
                        grows = true;
                    }
                }
            }
        }
        for (int i = 0; i < 2; i++) {
            within(i, t, wide[2 * i], wide[2 * i + 1]);
        }
    }

    private void within(int i, int t, double from, double to) {
        lowWall[i][t] &= from < low[i][t] - SAME;
        highWall[i][t] &= to > high[i][t] + SAME;
        low[i][t] = Math.max(low[i][t], from);
        high[i][t] = Math.min(high[i][t], to);
    }

    private void lean(int i, int t, double[][] place) {
        int o = 1 - i;
        int at = i == 0 ? t : t + 1;
        double p = place[o][at];
        double from = p;
        double to = p;
        boolean found = false;
        for (boolean grows = true; grows; ) {
            grows = false;
            for (double[] r : bodies.get(t)) {
                double face = hit[i][t] > 0 ? r[2 * i] : r[2 * i + 1];
                if (Math.abs(face - wall[i][t]) > SAME || r[2 * o] > to + SAME || r[2 * o + 1] < from - SAME) {
                    continue;
                }
                found = true;
                if (r[2 * o] < from - SAME) {
                    from = r[2 * o];
                    grows = true;
                }
                if (r[2 * o + 1] > to + SAME) {
                    to = r[2 * o + 1];
                    grows = true;
                }
            }
        }
        if (found) {
            within(o, at, from, to);
        }
    }

    double[] ban;
    boolean trapped;

    private void avoid(double[] box, int before, int after, double[][] place, boolean onlyForced) {
        double[] room = sideRoom;
        int ways = 0;
        int best = 0;
        for (int side = 0; side < 4; side++) {
            int i = side / 2;
            boolean below = side % 2 == 0;
            double edge = below ? box[2 * i] : -box[2 * i + 1];
            double way = below ? 1.0 : -1.0;
            boolean known = below ? high[i][after] <= box[2 * i] + SAME : low[i][after] >= box[2 * i + 1] - SAME;
            room[side] = edge - way * place[i][after];
            if (i == 1 && before != after) {
                known &= below ? high[i][before] <= box[2 * i] + SAME : low[i][before] >= box[2 * i + 1] - SAME;
                room[side] = Math.min(room[side], edge - way * place[i][before]);
            }
            boolean still = after > 0 && hit[i][after - 1] != 0 && room[side] >= -SAME && (i == 0 || before == after || before == 0 || hit[i][before - 1] != 0);
            if (known || still) {
                return;
            }
            boolean shut = below ? low[i][after] > box[2 * i] - THIN : high[i][after] < box[2 * i + 1] + THIN;
            if (i == 1 && before != after) {
                shut |= below ? low[i][before] > box[2 * i] - THIN : high[i][before] < box[2 * i + 1] + THIN;
            }
            if (shut || ban != null && ban[0] == i && ban[1] == way && Math.abs(ban[2] - (below ? box[2 * i] : box[2 * i + 1])) < SAME
                    && Math.abs(after - ban[3]) <= ban[4]) {
                room[side] = -FAR;
            }
            if (room[side] >= -SAME) {
                ways++;
            }
            if (room[side] > room[best]) {
                best = side;
            }
        }
        trapped |= ban != null && !onlyForced && room[best] == -FAR;
        if (onlyForced && ways != 1 || room[best] > NEAR || room[best] == -FAR) {
            return;
        }
        int i = best / 2;
        for (int t = i == 1 ? before : after; t <= after; t++) {
            if (best % 2 == 0) {
                highWall[i][t] |= box[2 * i] < high[i][t] - SAME;
                high[i][t] = Math.min(high[i][t], box[2 * i]);
            } else {
                lowWall[i][t] |= box[2 * i + 1] > low[i][t] + SAME;
                low[i][t] = Math.max(low[i][t], box[2 * i + 1]);
            }
        }
    }

    private void border(int t, int i, int way, double at, double room) {
        double safe = Math.min(SAFE, 0.25 * room);
        row(PLACE, t, i, way, safe - way * at);
        give[count - 1] = 0.5 * room - safe;
        rest[count - 1] = (way < 0 ? lowWall : highWall)[i][t] ? at : Double.NaN;
    }

    private void row(int what, int t, int i, double way, double bound) {
        if (count == kind.length) {
            kind = Arrays.copyOf(kind, 2 * count);
            tick = Arrays.copyOf(tick, 2 * count);
            axis = Arrays.copyOf(axis, 2 * count);
            sign = Arrays.copyOf(sign, 2 * count);
            limit = Arrays.copyOf(limit, 2 * count);
            give = Arrays.copyOf(give, 2 * count);
            rest = Arrays.copyOf(rest, 2 * count);
        }
        kind[count] = what;
        tick[count] = t;
        axis[count] = i;
        sign[count] = way;
        limit[count] = bound;
        count++;
    }

    static final class Rows {
        int count;
        int[] kind;
        int[] tick;
        int[] axis;
        double[] sign;
        double[] limit;
        double[] give;
        double[] rest;
    }

    Rows rows() {
        Rows out = new Rows();
        out.count = count;
        out.kind = kind.clone();
        out.tick = tick.clone();
        out.axis = axis.clone();
        out.sign = sign.clone();
        out.limit = limit.clone();
        out.give = give.clone();
        out.rest = rest.clone();
        return out;
    }

    boolean same(Rows other) {
        if (other.count != count) {
            return false;
        }
        for (int k = 0; k < count; k++) {
            if (kind[k] != other.kind[k] || tick[k] != other.tick[k] || axis[k] != other.axis[k] || sign[k] != other.sign[k]
                    || Math.abs(limit[k] - other.limit[k]) > ALIKE) {
                return false;
            }
        }
        return true;
    }

    void rows(Rows from) {
        count = from.count;
        kind = from.kind.clone();
        tick = from.tick.clone();
        axis = from.axis.clone();
        sign = from.sign.clone();
        limit = from.limit.clone();
        give = from.give.clone();
        rest = from.rest.clone();
    }

    void shift(double[] by, double way) {
        for (int k = 0; k < count; k++) {
            limit[k] += way * by[k];
        }
    }

    void firm() {
        for (int k = 0; k < count; k++) {
            if (kind[k] == RAW) {
                limit[k] += PUSH - press[axis[k]][tick[k]];
            }
        }
    }

    int flips(FastPlayer[] played) {
        for (int t = 0; t < n && held != null && played[t] != null; t++) {
            for (int i = 0; i < 2; i++) {
                if (Math.abs(motion(played[t], i)) >= inertia != held[i][t]) {
                    return t;
                }
            }
        }
        return n;
    }

    void tighten(FastPlayer[] played, Path path) {
        double step = SAFE * (1 << Math.min(strain++, MOST_STRAIN));
        int until = measured ? flips(played) : n;
        for (int k = 0; k < count; k++) {
            FastPlayer at = played[end(k)];
            if (at == null || end(k) > until) {
                continue;
            }
            if (kind[k] == MOVE && held != null && end(k) < n) {
                double past = Math.abs(motion(at, axis[k])) - inertia;
                double more = measured ? Math.abs(past) + HAIR : step;
                limit[k] += past >= 0.0 != held[axis[k]][end(k)] ? more : 0.0;
            }
            if (kind[k] != PLACE) {
                continue;
            }
            double now = x(at, axis[k]);
            double over = limit[k] + sign[k] * now;
            boolean rests = Math.abs(now - rest[k]) < SAME && path.move[axis[k]][tick[k] - 1] == 0.0;
            double off = over - Math.max(0.0, path.miss[k]);
            if (over < TIGHT && off > 0.0 && over > 0.0 && !rests) {
                double more = Math.min(give[k], Math.min(off, MORE));
                limit[k] += more;
                give[k] -= more;
            }
        }
    }

    double speed(Path path, int i, int t) {
        return drag[t - 1] * goes(path, i, t - 1) + kick[i][t - 1] + push[i][t];
    }

    void hold(Path path) {
        hold(path, path.keeps);
    }

    void hold(Path path, boolean[][] keeps) {
        held = new boolean[][]{keeps[0].clone(), keeps[1].clone()};
        guarded = new boolean[2][n];
        guard(path);
    }

    boolean guards(Path path) {
        int before = count;
        if (held != null) {
            guard(path);
        }
        return count > before;
    }

    private void guard(Path path) {
        for (int i = 0; i < 2; i++) {
            for (int t = 1; t < n; t++) {
                double speed = drag[t - 1] * path.move[i][t - 1] + kick[i][t - 1] + push[i][t];
                boolean flips = Math.abs(speed) >= inertia != held[i][t];
                if (guarded[i][t] || drag[t - 1] == 0.0 || hit[i][t - 1] != 0 || path.clamped[i][t - 1] || !flips && Math.abs(Math.abs(speed) - inertia) > DOUBT) {
                    continue;
                }
                guarded[i][t] = true;
                double rest = kick[i][t - 1] + push[i][t];
                if (held[i][t]) {
                    double way = Math.signum(speed);
                    row(MOVE, t - 1, i, -way, (inertia + CLEAR - way * rest) / drag[t - 1]);
                } else {
                    row(MOVE, t - 1, i, 1, (rest - inertia + CLEAR) / drag[t - 1]);
                    row(MOVE, t - 1, i, -1, (-rest - inertia + CLEAR) / drag[t - 1]);
                }
            }
        }
    }

    void known(float[] yaws, int from, int to) {
        known = yaws;
        loose = from;
        tied = to;
    }

    void run(double[] yaw, int[] set, Path out) {
        run(yaw, set, out, null, 0);
    }

    void run(double[] yaw, int[] set, Path out, Path like, int from) {
        RunGroup.check();
        boolean fast = sprintsAtStart;
        for (int t = 0; t < from; t++) {
            fast = sprintsAfter(t, set[t], fast);
        }
        if (from > 0) {
            like(out, like, from, 0);
            like(out, like, from, 1);
        }
        thrusts(yaw, set, out, like, from, n, fast);
        along(out, from, n, 0);
        along(out, from, n, 1);
        if (out.miss.length < count) {
            out.miss = new double[count + 16];
        }
        out.missed = Math.sqrt(from > 0 ? known(out, like, from) : misses(out));
    }

    void run(double[] yaw, int[] set, Path out, int from, int to, boolean sprints) {
        thrusts(yaw, set, out, null, from, to, sprints);
        along(out, from, to, 0);
        along(out, from, to, 1);
    }

    double after(Path path, int i, int t) {
        return hit[i][t] != 0 ? 0.0 : drag[t] * goes(path, i, t) + kick[i][t];
    }

    void drive(Path out) {
        along(out, 0, n, 0);
        along(out, 0, n, 1);
        if (out.miss.length < count) {
            out.miss = new double[count + 16];
        }
        out.missed = Math.sqrt(misses(out));
    }

    private void like(Path out, Path like, int from, int i) {
        System.arraycopy(like.thrust[i], 0, out.thrust[i], 0, from);
        System.arraycopy(like.place[i], 0, out.place[i], 0, from + 1);
        System.arraycopy(like.raw[i], 0, out.raw[i], 0, from);
        System.arraycopy(like.move[i], 0, out.move[i], 0, from);
        System.arraycopy(like.keeps[i], 0, out.keeps[i], 0, from);
        System.arraycopy(like.clamped[i], 0, out.clamped[i], 0, from);
    }

    private void thrusts(double[] yaw, int[] set, Path out, Path like, int from, int to, boolean sprints) {
        double[] v = out.two;
        double[] x = out.thrust[0];
        double[] z = out.thrust[1];
        boolean enters = false;
        boolean fast = sprints;
        for (int t = from; t < to; t++) {
            if (like != null && to == n && from > 0 && known != null && t >= tied && t > from && like.known == known && like.enters == fast && like.tied == tied && like.set == set) {
                System.arraycopy(like.thrust[0], t, x, t, n - t);
                System.arraycopy(like.thrust[1], t, z, t, n - t);
                out.enters = fast;
                enters = true;
                break;
            }
            if (t == tied) {
                out.enters = fast;
                enters = true;
            }
            if (known != null && (t < loose || t >= tied)) {
                exact(t, known[t], set[t], fast, v);
            } else {
                thrust(t, yaw[t], set[t], fast, v);
            }
            x[t] = v[0];
            z[t] = v[1];
            fast = sprintsAfter(t, set[t], fast);
        }
        out.known = enters ? known : null;
        out.tied = tied;
        out.set = set;
    }

    private void along(Path out, int from, int to, int i) {
        double p = x(trace[0], i);
        double speed = motion(trace[0], i);
        double[] place = out.place[i];
        place[0] = p;
        if (from > 0) {
            p = place[from];
            speed = hit[i][from - 1] != 0 ? 0.0 : drag[from - 1] * goes(out, i, from - 1) + kick[i][from - 1];
        }
        for (int t = from; t < to; t++) {
            speed += push[i][t];
            boolean keeps = held != null ? held[i][t] : Math.abs(speed) >= inertia;
            double move = (keeps ? speed : 0.0) + out.thrust[i][t];
            out.keeps[i][t] = keeps;
            out.move[i][t] = move;
            out.clamped[i][t] = rung[t] && Math.abs(move) > RUNG_SPEED;
            double goes = goes(out, i, t);
            out.raw[i][t] = p + goes;
            if (hit[i][t] != 0) {
                p = wall[i][t];
                speed = 0.0;
            } else {
                p += stuck[i][t] ? 0.0 : goes + trim[i][t] + bias[i][t];
                speed = drag[t] * goes + kick[i][t];
            }
            place[t + 1] = p;
        }
    }

    private double known(Path out, Path like, int from) {
        double sum = 0.0;
        for (int k = 0; k < count; k++) {
            double miss = end(k) <= from ? like.miss[k] : miss(out, k);
            out.miss[k] = miss;
            sum += miss > 0.0 ? miss * miss : 0.0;
        }
        return sum;
    }

    private double misses(Path out) {
        double sum = 0.0;
        for (int k = 0; k < count; k++) {
            double miss = miss(out, k);
            out.miss[k] = miss;
            sum += miss > 0.0 ? miss * miss : 0.0;
        }
        return sum;
    }

    double miss(Path out, int k) {
        int i = axis[k];
        int t = tick[k];
        int what = kind[k];
        double at = what == PLACE ? out.place[i][t] : what == RAW ? out.raw[i][t] : what == REACH ? out.place[i][t + 1] + drag[t] * goes(out, i, t) + kick[i][t] : out.move[i][t];
        boolean rests = what == PLACE && Math.abs(at - rest[k]) < SAME && out.move[i][t - 1] == 0.0;
        return rests ? 0.0 : limit[k] + sign[k] * at;
    }

    private double goes(Path path, int i, int t) {
        return slows[t] * (path.clamped[i][t] ? Math.signum(path.move[i][t]) * RUNG_SPEED : path.move[i][t]);
    }

    double margin(int k) {
        return kind[k] == RAW ? PUSH : kind[k] == MOVE ? CLEAR : SAFE;
    }

    double room(int k) {
        return kind[k] == PLACE ? Math.min(SAFE, give[k]) : kind[k] == MOVE && end(k) == n ? 0.0 : margin(k);
    }

    double drifts(int k, FastPlayer[] played, Path path) {
        int i = axis[k];
        int t = tick[k];
        if (played[end(k)] == null) {
            return 0.0;
        }
        if (kind[k] == PLACE) {
            return sign[k] * (x(played[t], i) - path.place[i][t]);
        }
        if (kind[k] == MOVE && drag[t] > 0.0 && hit[i][t] == 0) {
            return sign[k] * ((motion(played[t + 1], i) - kick[i][t]) / drag[t] - path.move[i][t]);
        }
        if (kind[k] == RAW && path.keeps[i][t]) {
            return sign[k] * slows[t] * (motion(played[t], i) + path.thrust[i][t] - path.move[i][t]);
        }
        return 0.0;
    }

    int end(int k) {
        return kind[k] == PLACE ? tick[k] : tick[k] + 1;
    }

    void slope(int k, Path path, double[] line, double[] pull) {
        slope(k, path, line, pull, 0);
    }

    void gains(int k, Path path, double[] line) {
        Arrays.fill(line, 0.0);
        int i = axis[k];
        double place = kind[k] == MOVE ? 0.0 : 1.0;
        double speed = 0.0;
        int t = tick[k] - 1;
        if (kind[k] == REACH) {
            t = tick[k];
            speed = 1.0;
        } else if (kind[k] != PLACE) {
            t = tick[k];
            double gain = kind[k] == RAW && path.clamped[i][t] ? 0.0 : kind[k] == RAW ? slows[t] : 1.0;
            line[t] = gain * sign[k];
            speed = path.keeps[i][t] ? gain : 0.0;
            t--;
        }
        for (; t >= 0 && hit[i][t] == 0; t--) {
            double gain = path.clamped[i][t] ? 0.0 : slows[t] * ((stuck[i][t] ? 0.0 : place) + drag[t] * speed);
            line[t] = gain * sign[k];
            speed = path.keeps[i][t] ? gain : 0.0;
        }
    }

    void slope(int k, Path path, double[] line, double[] pull, int from) {
        Arrays.fill(line, 0.0);
        Arrays.fill(pull, 0.0);
        int i = axis[k];
        double place = kind[k] == MOVE ? 0.0 : 1.0;
        double speed = 0.0;
        int t = tick[k] - 1;
        if (kind[k] == REACH) {
            t = tick[k];
            speed = 1.0;
        } else if (kind[k] != PLACE) {
            t = tick[k];
            boolean stiff = kind[k] == RAW && path.clamped[i][t];
            double gain = stiff ? 0.0 : kind[k] == RAW ? slows[t] : 1.0;
            put(k, t, gain, path, line, pull);
            speed = path.keeps[i][t] ? gain : 0.0;
            t--;
        }
        for (; t >= from && hit[i][t] == 0; t--) {
            double gain = path.clamped[i][t] ? 0.0 : slows[t] * ((stuck[i][t] ? 0.0 : place) + drag[t] * speed);
            put(k, t, gain, path, line, pull);
            speed = path.keeps[i][t] ? gain : 0.0;
        }
    }

    private void put(int k, int t, double gain, Path path, double[] line, double[] pull) {
        double g = gain * sign[k] * Math.PI / 180.0;
        line[t] = axis[k] == 0 ? -g * path.thrust[1][t] : g * path.thrust[0][t];
        pull[t] = -g * path.thrust[axis[k]][t] * Math.PI / 180.0;
    }

    boolean passesVia(FastPlayer[] played) {
        return via == null || within(via, played[viaTick].posX, played[viaTick].posZ);
    }

    int breaks(FastPlayer[] played) {
        for (int t = 1; t <= n; t++) {
            if (played[t] == null || played[t].onGround != trace[t].onGround || Math.abs(played[t].posY - trace[t].posY) > SAME) {
                return t;
            }
        }
        return 0;
    }

    double learn(FastPlayer[] played, Path path) {
        double off = 0.0;
        if (held != null) {
            guard(path);
        }
        boolean[] strays = new boolean[2];
        for (int t = 0; t < n; t++) {
            FastPlayer b = played[t + 1];
            if (b == null || b.onGround != trace[t + 1].onGround || Math.abs(b.posY - trace[t + 1].posY) > SAME) {
                return off;
            }
            for (int i = 0; i < 2; i++) {
                off = Math.max(off, Math.abs(x(b, i) - path.place[i][t + 1]));
                strays[i] = strays[i] || Math.abs(motion(played[t], i)) >= inertia != path.keeps[i][t] && push[i][t] == 0.0;
                if (hit[i][t] != 0) {
                    strays[i] = false;
                }
                if (hit[i][t] == 0 && !stuck[i][t] && !(b.collidedHorizontally && motion(b, i) == 0.0)) {
                    double goes = goes(path, i, t);
                    double extra = x(b, i) - x(played[t], i) - goes - trim[i][t];
                    if (!strays[i] && Math.abs(extra) < ALIKE) {
                        bias[i][t] = extra;
                    }
                }
            }
        }
        for (int k = 0; joins && k < count; k++) {
            if (kind[k] == MOVE && tick[k] == n - 1) {
                int i = axis[k];
                double moved = (motion(played[n], i) - kick[i][n - 1]) / drag[n - 1] - path.move[i][n - 1];
                double target = (motion(trace[n], i) - kick[i][n - 1]) / drag[n - 1];
                limit[k] = sign[k] * (Math.abs(moved) < ALIKE ? moved - target : -target) - JOINED;
            }
        }
        return off;
    }

    void forget() {
        strain = 0;
        held = null;
        known = null;
        Arrays.fill(bias[0], 0.0);
        Arrays.fill(bias[1], 0.0);
    }
}

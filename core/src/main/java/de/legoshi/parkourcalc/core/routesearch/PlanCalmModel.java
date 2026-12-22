package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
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
    private static final double[] SIDE_SIN = new double[SIDE.length];
    private static final double[] SIDE_COS = new double[SIDE.length];

    static {
        for (int i = 0; i < SIDE.length; i++) {
            SIDE_SIN[i] = Math.sin(Math.toRadians(SIDE[i]));
            SIDE_COS[i] = Math.cos(Math.toRadians(SIDE[i]));
        }
    }

    private static final double INPUT = 0.98F;
    private static final double SNEAK = 0.3;
    private static final double BOOST = 0.2;
    private static final double FAST = 1.3;
    private static final double INERTIA = 0.005;
    private static final double AIR = 0.91F;
    private static final double GRIP = 0.16277136F;
    private static final double RUNG_SPEED = 0.15F;
    private static final double SAME = 1.0e-7;
    private static final double SAFE = 3.0e-5;
    private static final double PUSH = 1.0e-4;
    private static final double NEAR = 2.0;
    private static final double WATER = 0.8F;
    private static final double FLOW = 0.03;
    private static final double SOAK = 0.401;
    private static final double SKIN = 0.001;
    private static final double FAR = 1.0e9;
    private static final double ALIKE = 1.0e-3;
    private static final double TIGHT = 1.0e-3;
    private static final int MOST_STRAIN = 4;
    private static final double SINK = 0.02;
    private static final double CLIMB = 0.6000000238418579;
    private static final double KICKED = 0.30000001192092896;
    private static final double DOUBT = 0.003;
    private static final double CLEAR = 2.0e-5;

    private static final int PLACE = 0;
    private static final int RAW = 1;
    private static final int MOVE = 2;
    private static final int REACH = 3;

    private final FastPlayer[] trace;
    private final int[] keys;
    private final float[] yaws;
    private final double[] goal;
    private final FastWorld world;
    private final FastWorld[] worlds;

    final int n;
    String gap = "";
    boolean sprintsAtStart;
    private final boolean[] ground;
    private final boolean[] jumps;
    private final boolean[] sneaks;
    private final boolean[] blocked;
    private final double[] pace;
    private final double[] drag;
    private final int[][] hit;
    private final double[][] wall;
    private final double[][] bias;
    private final boolean[] wet;
    private final double[][] push;
    private final double[][] kick;
    private final boolean[] rung;
    private final boolean[] rungCounts;
    private final List<List<double[]>> bodies = new ArrayList<List<double[]>>();
    private final List<List<double[]>> sweeps = new ArrayList<List<double[]>>();
    private final List<List<double[]>> floors = new ArrayList<List<double[]>>();
    private final List<List<double[]>> pools = new ArrayList<List<double[]>>();
    private final List<List<double[]>> tops = new ArrayList<List<double[]>>();
    private final List<List<double[]>> rungs = new ArrayList<List<double[]>>();

    int count;
    int[] kind = new int[64];
    int[] tick = new int[64];
    int[] axis = new int[64];
    double[] sign = new double[64];
    double[] limit = new double[64];

    final class Path {
        final double[][] thrust = new double[2][n];
        final double[][] place = new double[2][n + 1];
        final double[][] raw = new double[2][n];
        final double[][] move = new double[2][n];
        final boolean[][] keeps = new boolean[2][n];
        final boolean[][] clamped = new boolean[2][n];
        double[] miss = new double[0];
        double missed;
    }

    PlanCalmModel(FastWorld world, FastWorld[] worlds, FastPlayer[] trace, int[] keys, float[] yaws, double[] goal) {
        this.world = world;
        this.worlds = worlds;
        this.trace = trace;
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
        hit = new int[2][n];
        wall = new double[2][n];
        bias = new double[2][n];
        wet = new boolean[n];
        push = new double[2][n];
        kick = new double[2][n];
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

    private static double x(FastPlayer p, int axis) {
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
        for (int t = 0; t < n; t++) {
            FastPlayer a = trace[t];
            FastPlayer b = trace[t + 1];
            if ((b.medium & ~(Movement189.MEDIUM_LADDER | Movement189.MEDIUM_WATER)) != 0) {
                gap = "medium at " + t;
                return;
            }
            wet[t] = (b.medium & Movement189.MEDIUM_WATER) != 0;
            ground[t] = a.onGround && !wet[t];
            jumps[t] = ground[t] && (keys[t] & FastMovement.JUMP) != 0 && b.jumpTicks == 10;
            sneaks[t] = (keys[t] & FastMovement.SNEAK) != 0;
            blocked[t] = a.collidedHorizontally;
            double slip = wet[t] ? WATER : a.onGround ? worldAt(t).at(floor(a.posX), floor(a.minY) - 1, floor(a.posZ)).slipperiness * AIR : AIR;
            drag[t] = slip;
            pace[t] = ground[t] ? 0.1 * (1.0 + 0.2 * a.speed) * Math.max(0.0, 1.0 - 0.15 * a.slowness) * GRIP / (slip * slip * slip) : 0.02;
            rung[t] = !wet[t] && (b.medium & Movement189.MEDIUM_LADDER) != 0;
            rungCounts[t] = !wet[t] && (a.motionY < -RUNG_SPEED || sneaks[t] && a.motionY < 0.0) || a.collidedHorizontally && t > 0 && !wet[t - 1];
            thrust(t, yaws[t], setOf(keys[t]), t == 0 ? sprintsAtStart : trace[t].jumpMovementFactor > 0.021F, v);
            for (int i = 0; i < 2; i++) {
                double from = motion(a, i);
                double move = (Math.abs(from) < INERTIA ? 0.0 : from) + v[i];
                if (rung[t] && Math.abs(move) > RUNG_SPEED) {
                    move = Math.signum(move) * RUNG_SPEED;
                }
                double moved = x(b, i) - x(a, i);
                boolean stopped = b.collidedHorizontally && motion(b, i) == 0.0;
                if (wet[t] && !stopped && Math.abs(moved - move) < FLOW) {
                    push[i][t] = moved - move;
                    move = moved;
                }
                if (!stopped) {
                    kick[i][t] = motion(b, i) - drag[t] * moved;
                }
                if (Math.abs(move - moved) <= ALIKE && !stopped) {
                    continue;
                }
                if (!stopped) {
                    gap = "move at " + t;
                    return;
                }
                boolean again = t > 0 && hit[i][t - 1] != 0 && Math.abs(moved) < SAME;
                if (Math.abs(move - moved) <= SAME && !again) {
                    continue;
                }
                hit[i][t] = again ? hit[i][t - 1] : move > moved ? 1 : -1;
                wall[i][t] = x(b, i);
            }
        }
    }

    private boolean sprintsAfter(int t, int set) {
        return (SETS[set] & W) != 0 && !sneaks[t] && !blocked[t];
    }

    void thrust(int t, double yaw, int set, boolean sprintBefore, double[] out) {
        boolean fast = !wet[t] && (ground[t] ? sprintsAfter(t, set) : sprintBefore);
        double size = set == STILL ? 0.0 : pace[t] * (fast ? FAST : 1.0) * length(set, sneaks[t]);
        double rad = Math.toRadians(yaw);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        out[0] = -(sin * SIDE_COS[set] + cos * SIDE_SIN[set]) * size;
        out[1] = (cos * SIDE_COS[set] - sin * SIDE_SIN[set]) * size;
        if (jumps[t] && sprintsAfter(t, set)) {
            out[0] -= sin * BOOST;
            out[1] += cos * BOOST;
        }
    }

    private static double length(int set, boolean sneaks) {
        double one = INPUT * (sneaks ? SNEAK : 1.0);
        return SIDE[set] % 90.0 != 0.0 ? Math.min(1.0, one * Math.sqrt(2.0)) : one;
    }

    private void gather(int t) {
        FastPlayer a = trace[t];
        FastPlayer b = trace[t + 1];
        FastWorld w = worldAt(t);
        List<double[]> body = new ArrayList<double[]>();
        List<double[]> sweep = new ArrayList<double[]>();
        List<double[]> floor = new ArrayList<double[]>();
        List<double[]> ladders = new ArrayList<double[]>();
        List<double[]> pool = new ArrayList<double[]>();
        List<double[]> over = new ArrayList<double[]>();
        double out = a.posY + (b.posY - a.posY) * WATER - SINK + CLIMB;
        boolean leans = wet[t] && b.collidedHorizontally;
        boolean beside = t + 1 < n && !wet[t + 1] && !rung[t + 1] && !b.onGround;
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
                        if (stands && Math.abs(top - b.posY) < SAME || bumps && Math.abs(low - b.posY - WindowScene.BODY) < SAME) {
                            floor.add(rect);
                        } else if (top > b.posY + SAME && low < b.posY + WindowScene.BODY - SAME) {
                            body.add(rect);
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
                        pool.add(new double[]{bx - WindowScene.HALF_WIDTH + SKIN, bx + 1 + WindowScene.HALF_WIDTH - SKIN,
                                bz - WindowScene.HALF_WIDTH + SKIN, bz + 1 + WindowScene.HALF_WIDTH - SKIN});
                    }
                    if (beside && by == floor(b.posY) && block.has(BlockKind.LADDER)) {
                        body.add(new double[]{bx, bx + 1, bz, bz + 1});
                    }
                    if (rungCounts[t] && by == floor(a.posY) && block.has(BlockKind.LADDER)) {
                        ladders.add(new double[]{bx, bx + 1, bz, bz + 1});
                    }
                }
            }
        }
        if (jumps[t] && bumps && !over(floor, a)) {
            gap = "clipped jump at " + t;
        }
        bodies.add(body);
        sweeps.add(sweep);
        floors.add(floor);
        rungs.add(ladders);
        pools.add(pool);
        tops.add(over);
    }

    private static boolean over(List<double[]> rects, FastPlayer p) {
        for (double[] r : rects) {
            if (p.posX > r[0] && p.posX < r[1] && p.posZ > r[2] && p.posZ < r[3]) {
                return true;
            }
        }
        return false;
    }

    private boolean[][] held;
    private boolean[][] guarded;
    private int strain;
    private double[][] low;
    private double[][] high;

    void freeze(double[][] place) {
        low = new double[2][n + 1];
        high = new double[2][n + 1];
        for (int i = 0; i < 2; i++) {
            Arrays.fill(low[i], -FAR);
            Arrays.fill(high[i], FAR);
        }
        count = 0;
        for (int t = 0; t < n; t++) {
            if (trace[t + 1].collidedVertically && !floors.get(t).isEmpty()) {
                boolean steps = ground[t] && trace[t + 1].posY > trace[t].posY + SAME && !jumps[t];
                stay(floors.get(t), steps ? t + 1 : t, place);
                if (sneaks[t] && trace[t + 1].onGround) {
                    stay(floors.get(t), t + 1, place);
                }
            }
            if (rungCounts[t] && rung[t]) {
                stay(rungs.get(t), t, place);
            }
            if (wet[t] && t > 0) {
                stay(pools.get(t), t, place);
            }
            if (!tops.get(t).isEmpty()) {
                reach(t, place);
            }
            for (int i = 0; i < 2; i++) {
                if (hit[i][t] != 0) {
                    lean(i, t, place);
                    row(RAW, t, i, -hit[i][t], hit[i][t] * wall[i][t] + PUSH);
                }
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int t = 0; t < n; t++) {
                for (double[] box : bodies.get(t)) {
                    avoid(box, t, t + 1, place, pass == 0);
                }
                for (double[] box : sweeps.get(t)) {
                    avoid(box, t, t, place, pass == 0);
                }
                if (!wet[t] && t > 0) {
                    for (double[] box : pools.get(t)) {
                        avoid(box, t, t, place, pass == 0);
                    }
                }
                if (rungCounts[t] && !rung[t]) {
                    for (double[] box : rungs.get(t)) {
                        avoid(box, t, t, place, pass == 0);
                    }
                }
            }
        }
        for (int i = 0; i < 2; i++) {
            low[i][n] = Math.max(low[i][n], goal[2 * i]);
            high[i][n] = Math.min(high[i][n], goal[2 * i + 1]);
            for (int t = 1; t <= n; t++) {
                if (hit[i][t - 1] != 0) {
                    continue;
                }
                if (low[i][t] > -FAR) {
                    row(PLACE, t, i, -1, low[i][t] + SAFE);
                }
                if (high[i][t] < FAR) {
                    row(PLACE, t, i, 1, -high[i][t] + SAFE);
                }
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

    private void stay(List<double[]> rects, int t, double[][] place) {
        double[] best = null;
        double most = -FAR;
        for (double[] r : rects) {
            double room = Math.min(Math.min(place[0][t] - r[0], r[1] - place[0][t]), Math.min(place[1][t] - r[2], r[3] - place[1][t]));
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
            low[i][t] = Math.max(low[i][t], wide[2 * i]);
            high[i][t] = Math.min(high[i][t], wide[2 * i + 1]);
        }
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
            low[o][at] = Math.max(low[o][at], from);
            high[o][at] = Math.min(high[o][at], to);
        }
    }

    private void avoid(double[] box, int before, int after, double[][] place, boolean onlyForced) {
        double[] room = new double[4];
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
            if (room[side] >= -SAME) {
                ways++;
            }
            if (room[side] > room[best]) {
                best = side;
            }
        }
        if (onlyForced && ways != 1 || room[best] > NEAR) {
            return;
        }
        int i = best / 2;
        for (int t = i == 1 ? before : after; t <= after; t++) {
            if (best % 2 == 0) {
                high[i][t] = Math.min(high[i][t], box[2 * i]);
            } else {
                low[i][t] = Math.max(low[i][t], box[2 * i + 1]);
            }
        }
    }

    private void row(int what, int t, int i, double way, double bound) {
        if (count == kind.length) {
            kind = Arrays.copyOf(kind, 2 * count);
            tick = Arrays.copyOf(tick, 2 * count);
            axis = Arrays.copyOf(axis, 2 * count);
            sign = Arrays.copyOf(sign, 2 * count);
            limit = Arrays.copyOf(limit, 2 * count);
        }
        kind[count] = what;
        tick[count] = t;
        axis[count] = i;
        sign[count] = way;
        limit[count] = bound;
        count++;
    }

    void tighten(FastPlayer[] played) {
        double step = SAFE * (1 << Math.min(strain++, MOST_STRAIN));
        for (int k = 0; k < count; k++) {
            FastPlayer at = played[end(k)];
            if (at == null) {
                continue;
            }
            if (kind[k] == PLACE) {
                double over = limit[k] + sign[k] * x(at, axis[k]);
                limit[k] += over > 0.0 && over < TIGHT ? step : 0.0;
            } else if (kind[k] == MOVE && held != null) {
                limit[k] += Math.abs(motion(at, axis[k])) >= INERTIA != held[axis[k]][end(k)] ? step : 0.0;
            }
        }
    }

    void hold(Path path) {
        held = path.keeps.clone();
        for (int i = 0; i < 2; i++) {
            held[i] = path.keeps[i].clone();
        }
        guarded = new boolean[2][n];
        guard(path);
    }

    private void guard(Path path) {
        for (int i = 0; i < 2; i++) {
            for (int t = 1; t < n; t++) {
                double speed = drag[t - 1] * path.move[i][t - 1] + kick[i][t - 1] + push[i][t];
                boolean flips = Math.abs(speed) >= INERTIA != held[i][t];
                if (guarded[i][t] || hit[i][t - 1] != 0 || path.clamped[i][t - 1] || !flips && Math.abs(Math.abs(speed) - INERTIA) > DOUBT) {
                    continue;
                }
                guarded[i][t] = true;
                double rest = kick[i][t - 1] + push[i][t];
                if (held[i][t]) {
                    double way = Math.signum(speed);
                    row(MOVE, t - 1, i, -way, (INERTIA + CLEAR - way * rest) / drag[t - 1]);
                } else {
                    row(MOVE, t - 1, i, 1, (rest - INERTIA + CLEAR) / drag[t - 1]);
                    row(MOVE, t - 1, i, -1, (-rest - INERTIA + CLEAR) / drag[t - 1]);
                }
            }
        }
    }

    void run(double[] yaw, int[] set, Path out) {
        double[] v = new double[2];
        boolean fast = sprintsAtStart;
        for (int t = 0; t < n; t++) {
            thrust(t, yaw[t], set[t], fast, v);
            out.thrust[0][t] = v[0];
            out.thrust[1][t] = v[1];
            fast = sprintsAfter(t, set[t]);
        }
        for (int i = 0; i < 2; i++) {
            double p = x(trace[0], i);
            double speed = motion(trace[0], i);
            double[] place = out.place[i];
            place[0] = p;
            for (int t = 0; t < n; t++) {
                speed += push[i][t];
                boolean keeps = held != null ? held[i][t] : Math.abs(speed) >= INERTIA;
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
                    p += goes + bias[i][t];
                    speed = drag[t] * goes + kick[i][t];
                }
                place[t + 1] = p;
            }
        }
        if (out.miss.length < count) {
            out.miss = new double[count + 16];
        }
        double sum = 0.0;
        for (int k = 0; k < count; k++) {
            double at = kind[k] == PLACE ? out.place[axis[k]][tick[k]] : kind[k] == RAW ? out.raw[axis[k]][tick[k]] : kind[k] == REACH ? out.place[axis[k]][tick[k] + 1] + drag[tick[k]] * goes(out, axis[k], tick[k]) + kick[axis[k]][tick[k]]
                    : out.move[axis[k]][tick[k]];
            double miss = limit[k] + sign[k] * at;
            out.miss[k] = miss;
            sum += miss > 0.0 ? miss * miss : 0.0;
        }
        out.missed = Math.sqrt(sum);
    }

    private double goes(Path path, int i, int t) {
        return path.clamped[i][t] ? Math.signum(path.move[i][t]) * RUNG_SPEED : path.move[i][t];
    }

    int end(int k) {
        return kind[k] == PLACE ? tick[k] : tick[k] + 1;
    }

    void slope(int k, Path path, double[] line, double[] pull) {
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
            put(k, t, stiff ? 0.0 : 1.0, path, line, pull);
            speed = !stiff && path.keeps[i][t] ? 1.0 : 0.0;
            t--;
        }
        for (; t >= 0 && hit[i][t] == 0; t--) {
            double gain = path.clamped[i][t] ? 0.0 : place + drag[t] * speed;
            put(k, t, gain, path, line, pull);
            speed = path.keeps[i][t] ? gain : 0.0;
        }
    }

    private void put(int k, int t, double gain, Path path, double[] line, double[] pull) {
        double g = gain * sign[k] * Math.PI / 180.0;
        line[t] = axis[k] == 0 ? -g * path.thrust[1][t] : g * path.thrust[0][t];
        pull[t] = -g * path.thrust[axis[k]][t] * Math.PI / 180.0;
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
        for (int t = 0; t < n; t++) {
            FastPlayer b = played[t + 1];
            if (b == null || b.onGround != trace[t + 1].onGround || Math.abs(b.posY - trace[t + 1].posY) > SAME) {
                return off;
            }
            for (int i = 0; i < 2; i++) {
                off = Math.max(off, Math.abs(x(b, i) - path.place[i][t + 1]));
                if (hit[i][t] == 0 && !(b.collidedHorizontally && motion(b, i) == 0.0)) {
                    double goes = goes(path, i, t);
                    double extra = x(b, i) - x(played[t], i) - goes;
                    if (Math.abs(extra) < ALIKE) {
                        bias[i][t] = extra;
                    }
                }
            }
        }
        return off;
    }

    void forget() {
        strain = 0;
        held = null;
        Arrays.fill(bias[0], 0.0);
        Arrays.fill(bias[1], 0.0);
    }
}

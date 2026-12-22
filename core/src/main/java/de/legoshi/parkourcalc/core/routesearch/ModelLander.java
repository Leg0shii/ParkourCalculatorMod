package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.StandPatch;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;

public final class ModelLander {

    private static final int MAX = 160;
    private static final int ROWS = 80;
    private static final int ROUNDS = 12;
    private static final int SOLVE_STEPS = 120;
    private static final int CUTS = 9;
    private static final int SHORTEST_WINDOW = 3;
    private static final double EDGE = 5.0e-5;
    private static final double LEVEL = 1.0e-6;
    private static final double TRUST = 0.35;
    private static final double HOLD = 20.0;
    private static final double LADDER_SPEED = 0.1499;
    private static final double ACTIVE = 1.0e-3;
    private static final double INERTIA = 0.005;
    private static final double AIR_FRICTION = 0.91;
    private static final double RESTING_FALL = -0.0784000015258789;
    private static final double SUPPORT_REACH = 0.6;
    private static final float STRAFE_TURN = 45f;
    private static final int MOVE = FastMovement.W | FastMovement.A | FastMovement.S | FastMovement.D;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final Movement189 movement;
    private final double x0;
    private final double x1;
    private final double z0;
    private final double z1;
    private final double height;

    private final FastPlayer player = new FastPlayer();
    private final FastPlayer probe = new FastPlayer();
    private final FastPlayer[] at = new FastPlayer[MAX + 1];
    private long ticks;
    private int startTick;
    private int count;

    private int landedAt;
    private int crossing;
    private int earliestCrossing;
    private double crossingMiss;
    private double[] patch;

    private boolean landed;
    private int[] landedKeys;
    private float[] landedYaws;
    private double restError = Double.NaN;
    private double missBefore = Double.POSITIVE_INFINITY;
    private double missAfter = Double.POSITIVE_INFINITY;
    private int[] bestKeys;
    private float[] bestYaws;
    private String note = "";

    private final Map<FastWorld, StandPatch> stands = new IdentityHashMap<FastWorld, StandPatch>();

    private final double[] turn = new double[MAX];
    private final double[] bestTurn = new double[MAX];
    private final double[] thrustX = new double[MAX];
    private final double[] thrustZ = new double[MAX];
    private final double[] turnedX = new double[MAX];
    private final double[] turnedZ = new double[MAX];
    private final double[] friction = new double[MAX];
    private final boolean[] heldX = new boolean[MAX];
    private final boolean[] heldZ = new boolean[MAX];
    private final boolean[] wallX = new boolean[MAX];
    private final boolean[] wallZ = new boolean[MAX];
    private final double[] pathX = new double[MAX + 1];
    private final double[] pathZ = new double[MAX + 1];
    private final double[] modelX = new double[MAX + 1];
    private final double[] modelZ = new double[MAX + 1];
    private final boolean[] stoppedX = new boolean[MAX + 1];
    private final boolean[] stoppedZ = new boolean[MAX + 1];
    private final double[][] slope = new double[ROWS][MAX];
    private final double[][] normal = new double[ROWS][ROWS + 1];
    private final double[] excess = new double[ROWS];
    private final double[] step = new double[MAX];
    private final int[] rowTick = new int[ROWS];
    private final boolean[] rowOnX = new boolean[ROWS];
    private final double[] rowSign = new double[ROWS];
    private final double[] rowBound = new double[ROWS];
    private int rows;

    public ModelLander(FastWorld world, FastWorld[] timeline, double x0, double x1, double z0, double z1, double height) {
        this.world = world;
        this.timeline = timeline;
        this.movement = new Movement189(world);
        this.x0 = x0;
        this.x1 = x1;
        this.z0 = z0;
        this.z1 = z1;
        this.height = height;
        for (int i = 0; i <= MAX; i++) {
            at[i] = new FastPlayer();
        }
    }

    public boolean land(FastPlayer start, int[] planKeys, float[] planYaws) {
        return land(start, 0, planKeys, planYaws);
    }

    public boolean land(FastPlayer start, int firstTick, int[] planKeys, float[] planYaws) {
        landed = false;
        landedKeys = null;
        landedYaws = null;
        restError = Double.NaN;
        missBefore = Double.POSITIVE_INFINITY;
        missAfter = Double.POSITIVE_INFINITY;
        bestKeys = null;
        bestYaws = null;
        note = "";
        startTick = firstTick;
        if (planKeys.length == 0 || planKeys.length >= MAX || Double.isInfinite(height) || Double.isNaN(height)) {
            note = "not covered";
            return false;
        }
        count = planKeys.length + 1;
        int[] keys = Arrays.copyOf(planKeys, count);
        float[] yaws = Arrays.copyOf(planYaws, count);
        keys[count - 1] = planKeys[count - 2] & ~FastMovement.JUMP;
        yaws[count - 1] = planYaws[count - 2];
        at[0].copyFrom(start);
        earliestCrossing = 0;
        patch = null;
        if (rollToClosestCrossing(keys, yaws)) {
            return landedWith(keys, yaws, "lands as it is");
        }
        if (crossing < 0) {
            note = "no crossing";
            return false;
        }
        missBefore = crossingMiss;
        missAfter = crossingMiss;
        int goalTick = crossing;
        int open = windowStart(true);
        int[] strafed = keys.clone();
        float[] turned = yaws.clone();
        if (goalTick - open >= SHORTEST_WINDOW) {
            strafe(strafed, turned, open);
            if (roll(open, strafed, turned)) {
                return landedWith(strafed, turned, "lands with strafe");
            }
            if (crossing >= 0) {
                goalTick = crossing;
                keys = strafed;
                yaws = turned;
            } else if (roll(open, keys, yaws) || crossing < 0) {
                note = "crossing lost";
                return false;
            }
            if (solveWindow(open, goalTick, keys, yaws)) {
                return true;
            }
        }
        int whole = windowStart(false);
        if (restError == Double.POSITIVE_INFINITY || whole >= open || goalTick - whole < SHORTEST_WINDOW) {
            if (note.isEmpty()) {
                note = "window " + (goalTick - open);
            }
            return false;
        }
        String shortNote = note;
        double shortRest = restError;
        double shortMiss = missAfter;
        int[] shortKeys = bestKeys;
        float[] shortYaws = bestYaws;
        if (bestYaws != null) {
            keys = bestKeys;
            yaws = bestYaws;
        }
        patch = null;
        if (roll(0, keys, yaws)) {
            return landedWith(keys, yaws, "lands as it is");
        }
        if (crossing != goalTick || solveWindow(whole, goalTick, keys, yaws)) {
            return landed;
        }
        note = shortNote + " | " + note;
        restError = Double.isNaN(shortRest) ? restError : Math.min(shortRest, restError);
        if (shortYaws != null && shortMiss <= missAfter) {
            missAfter = shortMiss;
            bestKeys = shortKeys;
            bestYaws = shortYaws;
        }
        return false;
    }

    public boolean landed() {
        return landed;
    }

    public int[] landedKeys() {
        return landedKeys;
    }

    public float[] landedYaws() {
        return landedYaws;
    }

    public double restError() {
        return restError;
    }

    public double missBefore() {
        return missBefore;
    }

    public double missAfter() {
        return missAfter;
    }

    public int[] bestKeys() {
        return bestKeys;
    }

    public float[] bestYaws() {
        return bestYaws;
    }

    public long ticks() {
        return ticks;
    }

    public String note() {
        return note;
    }

    private boolean landedWith(int[] keys, float[] yaws, String how) {
        landed = true;
        landedKeys = Arrays.copyOf(keys, landedAt);
        landedYaws = Arrays.copyOf(yaws, landedAt);
        restError = 0.0;
        missAfter = 0.0;
        note = how;
        return true;
    }

    private boolean rollToClosestCrossing(int[] keys, float[] yaws) {
        if (roll(0, keys, yaws)) {
            return true;
        }
        int closest = -1;
        double closestMiss = Double.POSITIVE_INFINITY;
        while (crossing >= 0) {
            if (crossingMiss < closestMiss) {
                closestMiss = crossingMiss;
                closest = crossing;
            }
            earliestCrossing = crossing + 1;
            if (roll(crossing, keys, yaws)) {
                return true;
            }
        }
        if (closest >= 0) {
            earliestCrossing = closest;
            roll(closest, keys, yaws);
        }
        return false;
    }

    private int windowStart(boolean free) {
        int first = 0;
        for (int i = 0; i < crossing; i++) {
            FastPlayer a = at[i];
            FastPlayer b = at[i + 1];
            boolean web = b.inWeb || ((a.medium | b.medium) & Movement189.MEDIUM_WEB) != 0;
            if (web || free && (b.collidedHorizontally || a.medium != 0 || b.medium != 0 || b.inWater)) {
                first = i + 1;
            }
        }
        return first;
    }

    private void strafe(int[] keys, float[] yaws, int first) {
        for (int i = first; i < count; i++) {
            boolean jumps = (keys[i] & FastMovement.JUMP) != 0 && at[Math.min(i, crossing)].onGround;
            if (!jumps && (keys[i] & MOVE) == FastMovement.W && (keys[i] & FastMovement.SPRINT) != 0) {
                keys[i] |= FastMovement.A;
                yaws[i] += STRAFE_TURN;
            }
        }
    }

    private boolean solveWindow(int first, int goalTick, int[] keys, float[] yaws) {
        rows = 0;
        supportRows(first, goalTick, keys);
        int supports = rows;
        if (!goalRows(goalTick)) {
            restError = Double.POSITIVE_INFINITY;
            note = "the body does not fit over the goal at this height";
            return false;
        }
        double closest = crossingMiss;
        bestKeys = keys;
        bestYaws = yaws.clone();
        int to = goalTick + 1;
        int lost = 0;
        for (int round = 0; round < ROUNDS; round++) {
            linearize(first, to);
            restError = solve(first, to, supports);
            float[] trial = yaws;
            boolean kept = false;
            double scale = 1.0;
            for (int cut = 0; cut < CUTS && !kept; cut++, scale *= 0.5) {
                trial = yaws.clone();
                for (int i = first; i < to; i++) {
                    trial[i] = (float) (yaws[i] + Math.toDegrees(turn[i]) * scale);
                }
                for (int i = to; i < count; i++) {
                    trial[i] = trial[to - 1];
                }
                if (roll(first, keys, trial)) {
                    return landedWith(keys, trial, "landed in round " + round);
                }
                kept = crossing == goalTick;
            }
            if (!kept) {
                if (++lost > 4) {
                    break;
                }
                for (int i = 0; i < supports; i++) {
                    rowBound[i] -= ACTIVE * lost;
                }
                roll(first, keys, yaws);
                continue;
            }
            yaws = trial;
            if (crossingMiss < closest - 1.0e-9) {
                closest = crossingMiss;
                bestYaws = trial.clone();
            } else if (round > 4) {
                break;
            }
        }
        missAfter = closest;
        note = String.format(Locale.ROOT, "window %d rest %.4f miss %.4f to %.4f%s", goalTick - first, restError, missBefore,
                closest, lost > 4 ? " schedule lost" : "");
        return false;
    }

    private void supportRows(int first, int goalTick, int[] keys) {
        for (int i = first; i < goalTick; i++) {
            boolean jumps = (keys[i] & FastMovement.JUMP) != 0 && at[i].onGround && at[i + 1].motionY > 0.2;
            boolean lands = !at[i].onGround && at[i + 1].onGround;
            int t = jumps ? i - 1 : lands ? i : -1;
            if (t < first) {
                continue;
            }
            FastPlayer s = at[t];
            double level = jumps ? at[i].posY : at[i + 1].posY;
            if (!stands(s, t, s.posX, level, s.posZ)) {
                continue;
            }
            bound(t, true, 1.0, s.posX + extent(s, t, level, 1.0, 0.0) - EDGE);
            bound(t, true, -1.0, extent(s, t, level, -1.0, 0.0) - s.posX - EDGE);
            bound(t, false, 1.0, s.posZ + extent(s, t, level, 0.0, 1.0) - EDGE);
            bound(t, false, -1.0, extent(s, t, level, 0.0, -1.0) - s.posZ - EDGE);
        }
    }

    private boolean goalRows(int goalTick) {
        FastPlayer cross = at[goalTick];
        FastWorld w = worldAt(goalTick);
        if (!stands.containsKey(w)) {
            stands.put(w, StandPatch.of(w, null, x0, x1, z0, z1, height));
        }
        StandPatch stand = stands.get(w);
        double[] near = stand == null ? new double[]{x0, x1, z0, z1} : stand.nearest(cross.posX, cross.posY, cross.posZ);
        if (near == null) {
            return false;
        }
        double insetX = Math.min(EDGE, (near[1] - near[0]) * 0.1);
        double insetZ = Math.min(EDGE, (near[3] - near[2]) * 0.1);
        patch = new double[]{near[0] + insetX, near[1] - insetX, near[2] + insetZ, near[3] - insetZ};
        crossingMiss = Math.max(LEVEL, offPatch(cross.posX, cross.posZ));
        for (int t = goalTick; t <= goalTick + 1; t++) {
            boolean over = t == goalTick;
            if (over || !hitsX(goalTick)) {
                bound(t, true, 1.0, over ? patch[1] : x1 - insetX);
                bound(t, true, -1.0, over ? -patch[0] : -(x0 + insetX));
            }
            if (over || !hitsZ(goalTick)) {
                bound(t, false, 1.0, over ? patch[3] : z1 - insetZ);
                bound(t, false, -1.0, over ? -patch[2] : -(z0 + insetZ));
            }
        }
        return true;
    }

    private boolean hitsX(int tick) {
        return at[tick + 1].collidedHorizontally && at[tick + 1].motionX == 0.0;
    }

    private boolean hitsZ(int tick) {
        return at[tick + 1].collidedHorizontally && at[tick + 1].motionZ == 0.0;
    }

    private void bound(int tick, boolean onX, double sign, double limit) {
        if (rows == ROWS || Double.isInfinite(limit)) {
            return;
        }
        rowTick[rows] = tick;
        rowOnX[rows] = onX;
        rowSign[rows] = sign;
        rowBound[rows++] = limit;
    }

    private FastWorld worldAt(int tick) {
        return timeline == null ? world : timeline[Math.min(startTick + tick, timeline.length - 1)];
    }

    private boolean roll(int from, int[] keys, float[] yaws) {
        crossing = -1;
        landedAt = -1;
        crossingMiss = Double.POSITIVE_INFINITY;
        FastPlayer q = player;
        q.copyFrom(at[from]);
        for (int i = from; i < count; i++) {
            double fromX = q.posX;
            double fromY = q.posY;
            double fromZ = q.posZ;
            q.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(q, keys[i]);
            ticks++;
            at[i + 1].copyFrom(q);
            boolean level = q.onGround && Math.abs(q.posY - height) < LEVEL;
            if (level && flat(q.posX, q.posZ, x0, x1, z0, z1) == 0.0) {
                crossing = i;
                landedAt = i + 1;
                crossingMiss = 0.0;
                return true;
            }
            if (i < earliestCrossing) {
                continue;
            }
            if (level && i > 0 && !at[i].onGround) {
                crossing = i;
                crossingMiss = flat(q.posX, q.posZ, x0, x1, z0, z1);
                return false;
            }
            if (fromY >= height && q.posY < height && q.motionY < 0.0 && !q.onGround) {
                crossing = i;
                crossingMiss = Math.max(LEVEL, offPatch(fromX, fromZ));
                return false;
            }
        }
        return false;
    }

    private double offPatch(double x, double z) {
        return patch == null ? flat(x, z, x0, x1, z0, z1) : flat(x, z, patch[0], patch[1], patch[2], patch[3]);
    }

    private static double flat(double x, double z, double lowX, double highX, double lowZ, double highZ) {
        double dx = x < lowX ? lowX - x : x > highX ? x - highX : 0.0;
        double dz = z < lowZ ? lowZ - z : z > highZ ? z - highZ : 0.0;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private boolean stands(FastPlayer s, int tick, double x, double y, double z) {
        probe.copyFrom(s);
        movement.setPosition(probe, x, y, z);
        probe.motionX = 0.0;
        probe.motionZ = 0.0;
        probe.motionY = RESTING_FALL;
        movement.world(worldAt(tick));
        movement.tick(probe, 0);
        ticks++;
        return probe.onGround;
    }

    private double extent(FastPlayer s, int tick, double y, double dirX, double dirZ) {
        if (stands(s, tick, s.posX + dirX * SUPPORT_REACH, y, s.posZ + dirZ * SUPPORT_REACH)) {
            return Double.POSITIVE_INFINITY;
        }
        double lo = 0.0;
        double hi = SUPPORT_REACH;
        for (int k = 0; k < 12; k++) {
            double mid = 0.5 * (lo + hi);
            if (stands(s, tick, s.posX + dirX * mid, y, s.posZ + dirZ * mid)) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    private void linearize(int from, int to) {
        for (int i = from; i < to; i++) {
            FastPlayer a = at[i];
            FastPlayer b = at[i + 1];
            double keptX = Math.abs(a.motionX) < INERTIA ? 0.0 : a.motionX;
            double keptZ = Math.abs(a.motionZ) < INERTIA ? 0.0 : a.motionZ;
            double movedX = b.posX - a.posX;
            double movedZ = b.posZ - a.posZ;
            thrustX[i] = movedX - keptX;
            thrustZ[i] = movedZ - keptZ;
            boolean onX = Math.abs(movedX) > Math.abs(movedZ);
            double moved = onX ? movedX : movedZ;
            double left = onX ? b.motionX : b.motionZ;
            double f = Math.abs(moved) > 1.0e-4 ? left / moved : AIR_FRICTION;
            friction[i] = f > 0.3 && f < 1.0 ? f : AIR_FRICTION;
            boolean ladder = (a.medium & Movement189.MEDIUM_LADDER) != 0;
            heldX[i] = ladder && Math.abs(movedX) > LADDER_SPEED;
            heldZ[i] = ladder && Math.abs(movedZ) > LADDER_SPEED;
            wallX[i] = hitsX(i);
            wallZ[i] = hitsZ(i);
            pathX[i] = a.posX;
            pathZ[i] = a.posZ;
            turn[i] = 0.0;
        }
        pathX[to] = at[to].posX;
        pathZ[to] = at[to].posZ;
    }

    private void forward(int from, int to) {
        double px = pathX[from];
        double pz = pathZ[from];
        double vx = at[from].motionX;
        double vz = at[from].motionZ;
        modelX[from] = px;
        modelZ[from] = pz;
        for (int i = from; i < to; i++) {
            double c = Math.cos(turn[i]);
            double s = Math.sin(turn[i]);
            turnedX[i] = c * thrustX[i] - s * thrustZ[i];
            turnedZ[i] = s * thrustX[i] + c * thrustZ[i];
            stoppedX[i] = Math.abs(vx) < INERTIA;
            stoppedZ[i] = Math.abs(vz) < INERTIA;
            double ux = heldX[i] ? pathX[i + 1] - pathX[i] : (stoppedX[i] ? 0.0 : vx) + turnedX[i];
            double uz = heldZ[i] ? pathZ[i + 1] - pathZ[i] : (stoppedZ[i] ? 0.0 : vz) + turnedZ[i];
            px = wallX[i] ? pathX[i + 1] : px + ux;
            pz = wallZ[i] ? pathZ[i + 1] : pz + uz;
            vx = wallX[i] ? 0.0 : ux * friction[i];
            vz = wallZ[i] ? 0.0 : uz * friction[i];
            modelX[i + 1] = px;
            modelZ[i + 1] = pz;
        }
    }

    private double solve(int from, int to, int supports) {
        double last = Double.POSITIVE_INFINITY;
        double lambda = 1.0e-6;
        double best = Double.POSITIVE_INFINITY;
        for (int round = 0; round < SOLVE_STEPS; round++) {
            forward(from, to);
            int active = 0;
            double value = 0.0;
            for (int r = 0; r < rows; r++) {
                int t = rowTick[r];
                double p = rowOnX[r] ? modelX[t] : modelZ[t];
                double over = rowSign[r] * p - rowBound[r];
                if (over <= -ACTIVE) {
                    continue;
                }
                double weight = r < supports ? HOLD : 1.0;
                double push = weight * Math.max(0.0, over);
                value += push * push;
                excess[active] = push;
                double[] g = slope[active++];
                Arrays.fill(g, from, to, 0.0);
                double reach = 1.0;
                boolean[] wall = rowOnX[r] ? wallX : wallZ;
                boolean[] held = rowOnX[r] ? heldX : heldZ;
                boolean[] stopped = rowOnX[r] ? stoppedX : stoppedZ;
                for (int i = t - 1; i >= from && !wall[i]; i--) {
                    if (i < t - 1) {
                        reach = held[i + 1] || stopped[i + 1] ? 1.0 : 1.0 + friction[i] * reach;
                    }
                    if (held[i]) {
                        continue;
                    }
                    g[i] = weight * rowSign[r] * reach * (rowOnX[r] ? -turnedZ[i] : turnedX[i]);
                }
            }
            if (value < best) {
                best = value;
                System.arraycopy(turn, from, bestTurn, from, to - from);
            }
            if (value < 1.0e-14 || active == 0) {
                break;
            }
            lambda = value < last ? Math.max(1.0e-9, lambda * 0.3) : lambda * 6.0;
            last = value;
            for (int r = 0; r < active; r++) {
                for (int s = 0; s <= r; s++) {
                    double dot = 0.0;
                    for (int i = from; i < to; i++) {
                        dot += slope[r][i] * slope[s][i];
                    }
                    normal[r][s] = dot;
                    normal[s][r] = dot;
                }
                normal[r][r] += lambda + 1.0e-9;
                normal[r][active] = excess[r];
            }
            eliminate(active);
            double widest = 0.0;
            for (int i = from; i < to; i++) {
                double d = 0.0;
                for (int r = 0; r < active; r++) {
                    d -= slope[r][i] * normal[r][active] / normal[r][r];
                }
                step[i] = d;
                widest = Math.max(widest, Math.abs(d));
            }
            double scale = widest > TRUST ? TRUST / widest : 1.0;
            for (int i = from; i < to; i++) {
                turn[i] += scale * step[i];
            }
        }
        System.arraycopy(bestTurn, from, turn, from, to - from);
        return Math.sqrt(best);
    }

    private void eliminate(int size) {
        for (int c = 0; c < size; c++) {
            int pivot = c;
            for (int r = c + 1; r < size; r++) {
                if (Math.abs(normal[r][c]) > Math.abs(normal[pivot][c])) {
                    pivot = r;
                }
            }
            double[] swap = normal[c];
            normal[c] = normal[pivot];
            normal[pivot] = swap;
            for (int r = 0; r < size; r++) {
                if (r == c || normal[r][c] == 0.0) {
                    continue;
                }
                double f = normal[r][c] / normal[c][c];
                for (int s = c; s <= size; s++) {
                    normal[r][s] -= f * normal[c][s];
                }
            }
        }
    }
}

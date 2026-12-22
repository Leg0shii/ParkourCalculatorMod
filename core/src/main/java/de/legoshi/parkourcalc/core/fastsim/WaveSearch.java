package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

public final class WaveSearch {

    public interface Goal {
        boolean reached(FastPlayer p);
    }

    public interface Listener {
        void layer(int depth, int size);
    }

    public interface Rank {
        double remaining(FastPlayer p);
    }

    public static final class Config {
        public Listener listener;
        public Rank rank;
        public double rankPrune = 0.0;
        public double rankTrust = 1.0e5;
        public int headings = 16;
        public double groundCell = 1.0 / 16.0;
        public double airCell = 1.0 / 8.0;
        public double velocityCell = 1.0 / 32.0;
        public double specialCell = 1.0 / 64.0;
        public double specialVelocityCell = 1.0 / 128.0;
        public double verticalVelocityCell = 1.0 / 16.0;
        public int maxTicks = 200;
        public int layerCap = 2_000_000;
        public int chunk = 2048;
        public int slice = 128;
        public int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
        public double margin = 24.0;
        public double maxDrop = 24.0;
        public int bound = Integer.MAX_VALUE;
        public double boundSpeed = 0.75;
        public double boundClimb = 0.5;
        public double capSpeed = 0.28;
        public double capClimb = 0.12;
        public boolean sneak = true;
        public boolean back = true;
        public boolean strafeJumps = true;
        public boolean records = false;
        public double recordCell = 0.25;
        public double recordSpecialCell = 0.125;
        public double recordVelocityCell = 0.0;
        public double recordPositionGain = 1.0 / 32.0;
        public double recordVelocityGain = 1.0 / 64.0;
        public double recordSpecialScale = 0.25;
        public double recordLook = 4.0;
        public double[][] tube;
        public double tubeRadius = 0.75;
        public int tubeAhead = 8;
        public int tubeBehind = 1;
        public double tubeNear = 0.5;
        public int tubeLook = 0;
        public boolean tubeOpen = false;
        public double tubeEndRadius = 3.0;
        public int stallLayers = 0;
        public double stallGain = 0.5;
        public double stallSpan = 6.0;
        public double phaseShare = 0.0;
        public boolean phaseReach = true;
        public int polish = 0;
        public int polishSpan = 12;
        public int polishReach = 0;
        public int polishDirections = 16;
        public int polishPasses = 2;
        public double polishLook = 4.0;
        public boolean aligned = true;
        public FastWorld[] worlds;
        public float boost = 1.0F;
        public float lift = 1.0F;
        public int[] followKeys;
        public float[] followYaws;
        public int followSpan = 2;
        public double alignedSpeed = 0.05;
        public double[] calmTurns;
        public double calmBudget = Double.POSITIVE_INFINITY;
        public double calmRate = 1.0;
        public double calmGain = 8.0;
        public double calmYawCell = 30.0;
    }

    public static final class Result {
        public boolean found;
        public int ticks = -1;
        public int[] keys = new int[0];
        public float[] yaws = new float[0];
        public long sims;
        public long closed;
        public boolean capped;
        public double seconds;
        public List<Integer> layers = new ArrayList<Integer>();
        public String end = "";
        public List<FastPlayer> stuck = new ArrayList<FastPlayer>();
        public double stuckRank = Double.NaN;
        public long polished;
        public double cost;
        public long expandNanos;
        public long busyNanos;
        public long slowestNanos;
        public long acceptNanos;
        public long mergeNanos;
        public long capNanos;
        public long polishNanos;
        public long settleNanos;
        public long emitted;
        public long offered;

        public String profile() {
            return String.format(java.util.Locale.ROOT, "expand %.2f busy %.2f slowest %.2f settle %.2f accept %.2f merge %.2f cap %.2f polish %.2f emitted %.1fM offered %.1fM",
                    expandNanos / 1e9, busyNanos / 1e9, slowestNanos / 1e9, settleNanos / 1e9, acceptNanos / 1e9,
                    mergeNanos / 1e9, capNanos / 1e9, polishNanos / 1e9, emitted / 1e6, offered / 1e6);
        }
    }

    private static final byte LEADER = 1;
    private static final byte PRUNED = 2;
    private static final byte SPECIAL = 4;
    private static final int BASIN = 200_000;
    private static final double OPEN_LEAD = 1.0e6;
    private static final double[] POLISH_STEPS = {8.0, 2.0, 0.5, 0.125, 0.03};
    private static final double POLISH_GAIN = 1.0e-7;
    private static final double REACH_GAIN = 1.0e-5;
    private static final double[] ALIGNED = {0.0, 3.0, -3.0, 7.0, -7.0, 12.0, -12.0};
    private static final double[] ALIGNED_STRAFE = {0.0, 22.5, 45.0};
    private static final int DIRECTIONS = 8;
    private static final int WIDTH = DIRECTIONS * 3 + 6;
    private static final int STEER_KEYS = FastMovement.W | FastMovement.S | FastMovement.A | FastMovement.D
            | FastMovement.JUMP;
    private static final float[] DIRECTION_X = new float[DIRECTIONS];
    private static final float[] DIRECTION_Z = new float[DIRECTIONS];

    static {
        for (int k = 0; k < DIRECTIONS; k++) {
            DIRECTION_X[k] = (float) Math.cos(k * 2.0 * Math.PI / DIRECTIONS);
            DIRECTION_Z[k] = (float) Math.sin(k * 2.0 * Math.PI / DIRECTIONS);
        }
    }

    final FastWorld world;
    final FastPlayer start;
    final Goal goal;
    private final double gx0;
    private final double gx1;
    private final double gz0;
    private final double gz1;
    private final double gy;
    final Config config;
    final double ox;
    final double oy;
    final double oz;
    final double floorY;
    final double loX;
    final double hiX;
    final double loZ;
    final double hiZ;
    private final int[] commonKeys;
    private final float[] commonYaws;
    private final int[] groundKeys;
    private final float[] groundYaws;
    private final int[] waterKeys;
    private final float[] waterYaws;
    final int[] alignedAirKeys;
    final double[] alignedAirTurns;
    final int[] alignedGroundKeys;
    final double[] alignedGroundTurns;
    final boolean calm;
    private int[] calmAirKeys;
    private float[] calmAirTurns;
    private int[] calmGroundKeys;
    private float[] calmGroundTurns;
    final LongSet visited = new LongSet(1 << 20);
    final Shards records;
    final float[] gains = new float[WIDTH];
    private volatile List<FastPlayer> shown = new ArrayList<FastPlayer>();
    private int[] logParent = new int[1 << 20];
    private short[] logAction = new short[1 << 20];
    private int logSize;
    private final java.util.HashMap<Integer, float[]> forced = new java.util.HashMap<Integer, float[]>();
    private volatile boolean cancelled;
    private long polished;
    private int pinned;

    public WaveSearch(FastWorld world, FastPlayer start, Goal goal, double[] goalBox, Config config) {
        this.world = world;
        this.start = start.copy();
        this.goal = goal;
        this.gx0 = goalBox[0];
        this.gx1 = goalBox[1];
        this.gz0 = goalBox[2];
        this.gz1 = goalBox[3];
        this.gy = goalBox[4];
        this.config = config;
        this.records = config.records ? new Shards(1 << 12) : null;
        for (int k = 0; k < DIRECTIONS; k++) {
            gains[k] = (float) config.recordPositionGain;
            gains[DIRECTIONS + k] = (float) config.recordVelocityGain;
            gains[2 * DIRECTIONS + k] = (float) (config.recordPositionGain + config.recordLook * config.recordVelocityGain);
        }
        gains[3 * DIRECTIONS] = (float) config.recordPositionGain;
        gains[3 * DIRECTIONS + 1] = (float) config.recordPositionGain;
        gains[3 * DIRECTIONS + 2] = (float) config.recordVelocityGain;
        gains[3 * DIRECTIONS + 3] = (float) config.recordVelocityGain;
        gains[3 * DIRECTIONS + 4] = (float) config.recordVelocityGain;
        gains[3 * DIRECTIONS + 5] = (float) config.calmGain;
        this.calm = config.calmTurns != null;
        this.loX = Math.min(start.posX, gx0) - config.margin;
        this.hiX = Math.max(start.posX, gx1) + config.margin;
        this.loZ = Math.min(start.posZ, gz0) - config.margin;
        this.hiZ = Math.max(start.posZ, gz1) + config.margin;
        this.floorY = Math.min(start.posY, gy) - config.maxDrop;
        this.ox = Math.floor(loX);
        this.oy = Math.floor(floorY);
        this.oz = Math.floor(loZ);
        List<int[]> common = new ArrayList<int[]>();
        List<int[]> ground = new ArrayList<int[]>();
        List<int[]> water = new ArrayList<int[]>();
        int h = config.headings;
        int w = FastMovement.W;
        int a = FastMovement.A;
        int d = FastMovement.D;
        int s = FastMovement.S;
        int jump = FastMovement.JUMP;
        int sneak = FastMovement.SNEAK;
        int sprint = FastMovement.SPRINT;
        for (int k = 0; k < h; k++) common.add(new int[]{w | a | sprint, k * 360 / h + 45, k});
        common.add(new int[]{0, 0, 0});
        if (config.sneak) {
            for (int k = 0; k < 8; k++) common.add(new int[]{w | a | sneak, k * 45 + 45, 0});
            common.add(new int[]{sneak, 0, 0});
        }
        if (config.back) {
            for (int k = 0; k < 8; k++) common.add(new int[]{s, k * 45 + 180, 0});
        }
        for (int k = 0; k < h; k++) {
            ground.add(new int[]{w | sprint | jump, k * 360 / h, 0});
            if (config.strafeJumps) {
                ground.add(new int[]{w | a | sprint | jump, k * 360 / h, 0});
                ground.add(new int[]{w | d | sprint | jump, k * 360 / h, 0});
            }
            water.add(new int[]{w | a | sprint | jump, k * 360 / h + 45, 0});
        }
        ground.add(new int[]{jump, 0, 0});
        water.add(new int[]{jump, 0, 0});
        commonKeys = keysOf(common, null);
        commonYaws = yawsOf(common, null);
        groundKeys = keysOf(common, ground);
        groundYaws = yawsOf(common, ground);
        waterKeys = keysOf(common, water);
        waterYaws = yawsOf(common, water);
        int airCount = ALIGNED.length;
        int groundCount = airCount + ALIGNED.length + 2 * ALIGNED_STRAFE.length;
        alignedAirKeys = new int[airCount];
        alignedAirTurns = new double[airCount];
        alignedGroundKeys = new int[groundCount];
        alignedGroundTurns = new double[groundCount];
        int at = 0;
        for (double turn : ALIGNED) {
            alignedAirKeys[at] = w | a | sprint;
            alignedAirTurns[at] = 45.0 + turn;
            alignedGroundKeys[at] = w | a | sprint;
            alignedGroundTurns[at] = 45.0 + turn;
            at++;
        }
        for (double turn : ALIGNED) {
            alignedGroundKeys[at] = w | sprint | jump;
            alignedGroundTurns[at] = turn;
            at++;
        }
        for (double turn : ALIGNED_STRAFE) {
            alignedGroundKeys[at] = w | a | sprint | jump;
            alignedGroundTurns[at] = turn;
            at++;
            alignedGroundKeys[at] = w | d | sprint | jump;
            alignedGroundTurns[at] = -turn;
            at++;
        }
        if (calm) {
            calmSets();
        }
    }

    private void calmSets() {
        int w = FastMovement.W;
        int a = FastMovement.A;
        int d = FastMovement.D;
        int s = FastMovement.S;
        int jump = FastMovement.JUMP;
        int sneak = FastMovement.SNEAK;
        int sprint = FastMovement.SPRINT;
        List<int[]> turning = new ArrayList<int[]>();
        turning.add(new int[]{w | sprint});
        turning.add(new int[]{w | a | sprint});
        turning.add(new int[]{w | d | sprint});
        if (config.sneak) {
            turning.add(new int[]{w | sneak});
            turning.add(new int[]{w | a | sneak});
            turning.add(new int[]{w | d | sneak});
        }
        if (config.back) {
            turning.add(new int[]{s});
        }
        List<int[]> jumping = new ArrayList<int[]>();
        jumping.add(new int[]{w | sprint | jump});
        if (config.strafeJumps) {
            jumping.add(new int[]{w | a | sprint | jump});
            jumping.add(new int[]{w | d | sprint | jump});
        }
        int turns = config.calmTurns.length;
        int idle = config.sneak ? 2 : 1;
        calmAirKeys = new int[turning.size() * turns + idle];
        calmAirTurns = new float[calmAirKeys.length];
        calmGroundKeys = new int[(turning.size() + jumping.size()) * turns + idle + 1];
        calmGroundTurns = new float[calmGroundKeys.length];
        int at = 0;
        for (int[] keys : turning) {
            for (double turn : config.calmTurns) {
                calmAirKeys[at] = keys[0];
                calmAirTurns[at] = (float) turn;
                calmGroundKeys[at] = keys[0];
                calmGroundTurns[at] = (float) turn;
                at++;
            }
        }
        calmAirKeys[at] = 0;
        calmGroundKeys[at] = 0;
        at++;
        if (config.sneak) {
            calmAirKeys[at] = sneak;
            calmGroundKeys[at] = sneak;
            at++;
        }
        for (int[] keys : jumping) {
            for (double turn : config.calmTurns) {
                calmGroundKeys[at] = keys[0];
                calmGroundTurns[at] = (float) turn;
                at++;
            }
        }
        calmGroundKeys[at] = jump;
    }

    public static double turnCost(float startYaw, int[] keys, float[] yaws, double rate) {
        double cost = 0.0;
        double facing = startYaw;
        double last = 0.0;
        for (int i = 0; i < keys.length; i++) {
            double turn = (keys[i] & STEER_KEYS) == 0 ? 0.0 : wrap(yaws[i] - facing);
            cost += Math.abs(turn) + rate * Math.abs(turn - last);
            last = turn;
            facing += turn;
        }
        return cost;
    }

    boolean moving(FastPlayer p) {
        return !calm && config.aligned && p.motionX * p.motionX + p.motionZ * p.motionZ >= config.alignedSpeed * config.alignedSpeed;
    }

    static double course(FastPlayer p) {
        return Math.toDegrees(Math.atan2(-p.motionX, p.motionZ));
    }

    private static int[] keysOf(List<int[]> a, List<int[]> b) {
        int n = a.size() + (b == null ? 0 : b.size());
        int[] out = new int[n];
        for (int i = 0; i < a.size(); i++) out[i] = a.get(i)[0];
        for (int i = 0; b != null && i < b.size(); i++) out[a.size() + i] = b.get(i)[0];
        return out;
    }

    private static float[] yawsOf(List<int[]> a, List<int[]> b) {
        int n = a.size() + (b == null ? 0 : b.size());
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            int[] e = i < a.size() ? a.get(i) : b.get(i - a.size());
            out[i] = (float) wrap(e[1]);
        }
        return out;
    }

    static double wrap(double yaw) {
        double v = yaw % 360.0;
        if (v >= 180.0) v -= 360.0;
        if (v < -180.0) v += 360.0;
        return v;
    }

    public boolean seen(FastPlayer p) {
        if (records != null) return records.contains(cellOf(p));
        return visited.contains(keyOf(p));
    }

    public FastPlayer nearest(FastPlayer q) {
        double best = Double.POSITIVE_INFINITY;
        FastPlayer out = null;
        for (FastPlayer p : shown) {
            if (p.onGround != q.onGround) continue;
            double d = Math.abs(p.posX - q.posX) + Math.abs(p.posY - q.posY) + Math.abs(p.posZ - q.posZ)
                    + 4.0 * (Math.abs(p.motionX - q.motionX) + Math.abs(p.motionY - q.motionY) + Math.abs(p.motionZ - q.motionZ));
            if (d < best) {
                best = d;
                out = p;
            }
        }
        return out;
    }

    private boolean nearEnd(FastPlayer p) {
        double[] last = config.tube[config.tube.length - 1];
        double dx = p.posX - last[0];
        double dy = p.posY - last[1];
        double dz = p.posZ - last[2];
        return dx * dx + dy * dy + dz * dz <= config.tubeEndRadius * config.tubeEndRadius;
    }

    boolean outsideTube(FastPlayer p, int tick) {
        double[][] tube = config.tube;
        if (config.tubeOpen && tick >= tube.length - 1) return !nearEnd(p);
        int from = Math.max(0, tick - config.tubeBehind);
        int to = Math.min(tube.length - 1, tick + config.tubeAhead);
        double limit = config.tubeRadius * config.tubeRadius;
        for (int j = from; j <= to; j++) {
            double dx = p.posX - tube[j][0];
            double dy = p.posY - tube[j][1];
            double dz = p.posZ - tube[j][2];
            if (dx * dx + dy * dy + dz * dz <= limit) return false;
        }
        return true;
    }

    boolean special(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0 || p.inWater || p.collidedHorizontally || p.prevSneak;
    }

    private static long floor(double v) {
        long whole = (long) v;
        return whole + (Double.doubleToRawLongBits(v - whole + 0.0) >> 63);
    }

    long cellOf(FastPlayer p) {
        boolean ladder = (p.medium & Movement189.MEDIUM_LADDER) != 0;
        double cell = special(p) ? config.recordSpecialCell : config.recordCell;
        long cx = floor((p.posX - ox) / cell);
        long cz = floor((p.posZ - oz) / cell);
        long cy = floor((p.posY - oy) / (p.onGround ? 1.0 / 64.0 : cell));
        long vx = 0;
        long vz = 0;
        if (config.recordVelocityCell > 0.0) {
            vx = floor(p.motionX / config.recordVelocityCell);
            vz = floor(p.motionZ / config.recordVelocityCell);
        }
        long vy = floor(p.motionY / config.verticalVelocityCell);
        long flags = (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.prevSneak ? 4 : 0)
                | (p.prevMoveForward >= 0.8F ? 8 : 0) | (p.collidedHorizontally ? 16 : 0) | (p.inWater ? 32 : 0)
                | (ladder ? 64 : 0) | (p.jumpTicks > 0 ? 128 : 0) | (p.inWeb ? 256 : 0);
        if (calm) {
            long facing = floor((wrap(p.yaw) + 180.0) / config.calmYawCell);
            long swing = p.turnRate > 0.5F ? 1 : (p.turnRate < -0.5F ? 2 : 0);
            flags |= facing << 9 | swing << 20;
        }
        return mix(cx, cz, cy, vx, vz, vy, flags);
    }

    void features(FastPlayer p, float[] out, int at) {
        float x = (float) (p.posX - ox);
        float z = (float) (p.posZ - oz);
        float vx = (float) p.motionX;
        float vz = (float) p.motionZ;
        float look = (float) config.recordLook;
        for (int k = 0; k < DIRECTIONS; k++) {
            float along = DIRECTION_X[k] * x + DIRECTION_Z[k] * z;
            float speed = DIRECTION_X[k] * vx + DIRECTION_Z[k] * vz;
            out[at + k] = along;
            out[at + DIRECTIONS + k] = speed;
            out[at + 2 * DIRECTIONS + k] = along + look * speed;
        }
        float y = (float) (p.posY - oy);
        out[at + 3 * DIRECTIONS] = y;
        out[at + 3 * DIRECTIONS + 1] = -y;
        out[at + 3 * DIRECTIONS + 2] = (float) p.motionY;
        out[at + 3 * DIRECTIONS + 3] = (float) -p.motionY;
        out[at + 3 * DIRECTIONS + 4] = (float) -Math.sqrt(vx * vx + vz * vz);
        out[at + 3 * DIRECTIONS + 5] = -p.turnCost;
    }

    public void cancel() {
        cancelled = true;
    }

    private static final class Basin {
        double lowest = Double.POSITIVE_INFINITY;
        int depth;
        final List<FastPlayer> states = new ArrayList<FastPlayer>();
    }

    private boolean stalled(Basin basin, List<FastPlayer> layer, int depth) {
        double low = Double.POSITIVE_INFINITY;
        double[] ranks = new double[layer.size()];
        for (int i = 0; i < ranks.length; i++) {
            ranks[i] = config.rank.remaining(layer.get(i));
            if (ranks[i] < low) low = ranks[i];
        }
        if (low < basin.lowest - config.stallGain) {
            basin.lowest = low;
            basin.depth = depth;
            basin.states.clear();
        }
        for (int i = 0; i < ranks.length && basin.states.size() < BASIN; i++) {
            if (ranks[i] < basin.lowest + config.stallSpan) {
                basin.states.add(layer.get(i));
            }
        }
        return depth - basin.depth >= config.stallLayers;
    }

    private Chunk[] expandLayer(Result result, final List<FastPlayer> current, final int[] ids, final Chunk[] spare, final Worker[] workers,
                                ExecutorService pool, final int tick, final int chunk, final int per, int groups) throws Exception {
        final int slice = (chunk + per - 1) / per;
        final int size = current.size();
        final Chunk[] out = new Chunk[groups * per];
        final AtomicInteger cursor = new AtomicInteger();
        final int remaining = config.bound == Integer.MAX_VALUE ? Integer.MAX_VALUE : config.bound - tick;
        final int pin = pinned;
        pinned = -1;
        List<Future<Long>> futures = new ArrayList<Future<Long>>();
        for (int t = 0; t < config.threads; t++) {
            final int slot = t;
            futures.add(pool.submit(new Callable<Long>() {
                @Override
                public Long call() {
                    Worker worker = workers[slot];
                    if (worker == null) {
                        worker = new Worker();
                        workers[slot] = worker;
                    }
                    long sims = 0;
                    for (int c = cursor.getAndIncrement(); c < out.length && !cancelled; c = cursor.getAndIncrement()) {
                        worker.reuse = spare != null && c < spare.length ? spare[c] : null;
                        long began = System.nanoTime();
                        int group = c / per;
                        int end = Math.min(size, (group + 1) * chunk);
                        int from = Math.min(end, group * chunk + (c % per) * slice);
                        int to = c % per == per - 1 ? end : Math.min(end, from + slice);
                        out[c] = worker.expand(current, from, to, ids, remaining, tick, pin);
                        out[c].nanos = System.nanoTime() - began;
                        sims += out[c].sims;
                    }
                    return sims;
                }
            }));
        }
        for (Future<Long> f : futures) result.sims += f.get();
        return out;
    }

    private static void busy(Result result, Chunk[] out) {
        long slowest = 0L;
        for (Chunk c : out) {
            result.busyNanos += c.nanos;
            result.emitted += c.count;
            slowest = Math.max(slowest, c.nanos);
        }
        result.slowestNanos += slowest;
    }

    private void settleLayer(final Chunk[] out, final Worker[] workers, ExecutorService pool, final int per, final int groups)
            throws Exception {
        final AtomicInteger settled = new AtomicInteger();
        List<Future<?>> settles = new ArrayList<Future<?>>();
        for (int t = 0; t < Math.min(config.threads, groups); t++) {
            final int slot = t;
            settles.add(pool.submit(new Runnable() {
                @Override
                public void run() {
                    for (int g = settled.getAndIncrement(); g < groups; g = settled.getAndIncrement()) {
                        workers[slot].settle(out, g * per, (g + 1) * per);
                    }
                }
            }));
        }
        for (Future<?> f : settles) f.get();
    }

    private void gather(Chunk c, boolean[] taken, List<FastPlayer> next) {
        for (int i = 0; i < c.count; i++) {
            boolean fresh = taken != null ? taken[i] : visited.add(c.keys[i]);
            if (!(fresh | i == c.pinned)) {
                continue;
            }
            if (i == c.pinned) {
                pinned = next.size();
            }
            next.add(c.states[i]);
            append(c.parents[i], c.actions[i]);
        }
    }

    private static int[] idsFrom(int base, int count, int length) {
        int[] ids = new int[length];
        for (int i = 0; i < count; i++) {
            ids[i] = base + i;
        }
        return ids;
    }

    public Result run(long budgetNanos) throws Exception {
        final long t0 = System.nanoTime();
        final Result result = new Result();
        ExecutorService pool = Executors.newFixedThreadPool(config.threads);
        try {
            List<FastPlayer> layer = new ArrayList<FastPlayer>();
            layer.add(start.copy());
            visited.add(keyOf(start));
            if (records != null) {
                float[] f = new float[WIDTH];
                features(start, f, 0);
                records.offer(cellOf(start), f, 0, gains, 1.0F);
            }
            int[] ids = {0};
            final Worker[] workers = new Worker[config.threads];
            Chunk[] previous = null;
            pinned = config.followKeys != null ? 0 : -1;
            Basin basin = config.stallLayers > 0 && config.rank != null ? new Basin() : null;
            append(-1, (short) 0);
            for (int depth = 0; depth < config.maxTicks; depth++) {
                if (cancelled || System.nanoTime() - t0 > budgetNanos) {
                    result.end = "time";
                    break;
                }
                if (depth + 1 >= config.bound) {
                    result.end = "bound";
                    break;
                }
                result.layers.add(layer.size());
                shown = layer;
                if (config.listener != null) {
                    config.listener.layer(depth, layer.size());
                }
                if (basin != null && stalled(basin, layer, depth)) {
                    result.end = "stuck";
                    result.stuck = basin.states;
                    result.stuckRank = basin.lowest;
                    break;
                }
                int tick = depth + 1;
                int chunk = Math.max(1, config.chunk);
                int per = Math.max(1, chunk / Math.max(1, config.slice));
                int groups = (layer.size() + chunk - 1) / chunk;
                long expandBegan = System.nanoTime();
                Chunk[] out = expandLayer(result, layer, ids, previous, workers, pool, tick, chunk, per, groups);
                if (cancelled) {
                    result.end = "time";
                    break;
                }
                long settleBegan = System.nanoTime();
                result.expandNanos += settleBegan - expandBegan;
                busy(result, out);
                settleLayer(out, workers, pool, per, groups);
                long acceptBegan = System.nanoTime();
                result.settleNanos += acceptBegan - settleBegan;
                boolean[][] accepted = records != null ? accept(out, pool) : null;
                long mergeBegan = System.nanoTime();
                result.acceptNanos += mergeBegan - acceptBegan;
                List<FastPlayer> next = new ArrayList<FastPlayer>();
                int nextBase = logSize;
                Chunk hit = null;
                for (int c = 0; c < out.length; c++) {
                    result.offered += out[c].count;
                    if (out[c].goalParent >= 0 && (hit == null || out[c].goalCost < hit.goalCost)) {
                        hit = out[c];
                    }
                    gather(out[c], accepted != null ? accepted[c] : null, next);
                }
                previous = out;
                result.mergeNanos += System.nanoTime() - mergeBegan;
                if (hit != null) {
                    result.found = true;
                    result.ticks = tick;
                    route(result, hit.goalParent, hit.goalAction, tick);
                    result.end = "goal";
                    break;
                }
                if (next.isEmpty()) {
                    result.end = "exhausted";
                    break;
                }
                if (cancelled) {
                    result.end = "time";
                    break;
                }
                if (next.size() > config.layerCap) {
                    result.capped = true;
                    long capBegan = System.nanoTime();
                    next = cap(next, nextBase, tick, pool);
                    result.capNanos += System.nanoTime() - capBegan;
                    nextBase = logSize - next.size();
                }
                ids = idsFrom(nextBase, next.size(), next.size() + Math.max(0, config.polish) + Math.max(0, config.polishReach));
                if (config.polish > 0 || config.polishReach > 0) {
                    long polishBegan = System.nanoTime();
                    int goalId = polish(next, ids, tick, pool);
                    result.polishNanos += System.nanoTime() - polishBegan;
                    if (goalId >= 0) {
                        result.found = true;
                        result.ticks = tick;
                        route(result, goalId, (short) -1, tick);
                        result.end = "goal";
                        break;
                    }
                }
                layer = next;
            }
        } finally {
            pool.shutdownNow();
        }
        result.closed = records != null ? records.size() : visited.size();
        result.polished = polished;
        result.seconds = (System.nanoTime() - t0) / 1e9;
        return result;
    }

    FastWorld worldAt(int tick) {
        FastWorld[] worlds = config.worlds;
        if (worlds == null) {
            return world;
        }
        return worlds[Math.max(0, Math.min(tick, worlds.length - 1))];
    }

    private double behind(FastPlayer p, int tick) {
        double[][] tube = config.tube;
        int from = Math.max(0, tick - config.tubeBehind);
        int to = Math.min(tube.length - 1, tick + config.tubeAhead);
        double limit = config.tubeRadius * config.tubeRadius;
        for (int j = to; j >= from; j--) {
            double dx = p.posX - tube[j][0];
            double dy = p.posY - tube[j][1];
            double dz = p.posZ - tube[j][2];
            if (dx * dx + dy * dy + dz * dz > limit) continue;
            int after = Math.min(tube.length - 1, j + 1 + config.tubeLook);
            double ax = p.posX + config.tubeLook * p.motionX - tube[after][0];
            double ay = p.posY - tube[Math.min(tube.length - 1, j + 1)][1];
            double az = p.posZ + config.tubeLook * p.motionZ - tube[after][2];
            return tube.length - 1 - j + Math.sqrt(ax * ax + ay * ay + az * az) * config.tubeNear;
        }
        return tube.length;
    }

    double score(FastPlayer p, int tick) {
        if (config.tube != null && config.tubeOpen && tick >= config.tube.length - 1) {
            return (config.rank != null ? config.rank.remaining(p) : remaining(p, config.capSpeed, config.capClimb)) - OPEN_LEAD;
        }
        if (config.tube != null && config.rank == null) return behind(p, tick);
        return config.rank != null ? config.rank.remaining(p) : remaining(p, config.capSpeed, config.capClimb);
    }

    private double judged(FastPlayer p, int tick) {
        if (p.posY < floorY || p.posX < loX || p.posX > hiX || p.posZ < loZ || p.posZ > hiZ) return Double.POSITIVE_INFINITY;
        if (config.tube != null && outsideTube(p, tick)) return Double.POSITIVE_INFINITY;
        return score(p, tick);
    }

    private int[] chain(int id, int depth) {
        int[] out = new int[depth + 1];
        for (int d = depth; d >= 0; d--) {
            out[d] = id;
            id = logParent[id];
        }
        return out;
    }

    private void step(FastPlayer p, Movement189 movement, int id, short action, int[] keys, float[] yaws, int at) {
        float[] own = action < 0 ? forced.get(id) : null;
        if (own != null) {
            keys[at] = (int) own[0];
            yaws[at] = own[1];
        } else {
            int[] ks = keySet(p);
            float[] ys = yawSet(p);
            if (action < ks.length) {
                keys[at] = ks[action];
                yaws[at] = calm ? p.yaw + ys[action] : ys[action];
            } else {
                int extra = action - ks.length;
                int[] alignedKeys = p.onGround ? alignedGroundKeys : alignedAirKeys;
                if (extra < alignedKeys.length) {
                    keys[at] = alignedKeys[extra];
                    yaws[at] = (float) wrap(course(p) + (p.onGround ? alignedGroundTurns : alignedAirTurns)[extra]);
                } else {
                    int from = at + extra - alignedKeys.length - config.followSpan;
                    keys[at] = config.followKeys[from];
                    yaws[at] = config.followYaws[from];
                }
            }
        }
        if (calm) {
            yaws[at] = charge(p, keys[at], yaws[at]);
        }
        p.yaw = yaws[at];
        movement.world(worldAt(at));
        movement.tick(p, keys[at]);
    }

    float charge(FastPlayer p, int keys, float yaw) {
        if ((keys & STEER_KEYS) == 0) {
            p.turnCost += (float) (config.calmRate * Math.abs(p.turnRate));
            p.turnRate = 0.0F;
            return p.yaw;
        }
        float turn = (float) wrap(yaw - p.yaw);
        p.turnCost += (float) (Math.abs(turn) + config.calmRate * Math.abs(turn - p.turnRate));
        p.turnRate = turn;
        return p.yaw + turn;
    }

    private static final class Refined {
        int parent;
        int[] keys;
        float[] yaws;
        FastPlayer end;
        boolean goal;
    }

    private int polish(List<FastPlayer> next, int[] ids, final int tick, ExecutorService pool) throws Exception {
        final int regular = next.size();
        final int span = Math.min(tick, config.polishSpan);
        if (span <= 0) return -1;
        final double[] score = new double[regular];
        for (int i = 0; i < regular; i++) score[i] = score(next.get(i), tick);
        List<int[]> picks = new ArrayList<int[]>();
        if (config.polish > 0) {
            double cut = Double.POSITIVE_INFINITY;
            if (regular > config.polish) {
                double[] sorted = score.clone();
                Arrays.sort(sorted);
                cut = sorted[config.polish - 1];
            }
            for (int i = 0; i < regular && picks.size() < config.polish; i++) {
                if (score[i] <= cut) picks.add(new int[]{i, -1});
            }
        }
        if (config.polishReach > 0) reachPicks(next, score, picks);
        List<Future<Refined>> futures = new ArrayList<Future<Refined>>(picks.size());
        for (final int[] pick : picks) {
            final int id = ids[pick[0]];
            final double first = score[pick[0]];
            futures.add(pool.submit(new Callable<Refined>() {
                @Override
                public Refined call() {
                    return refine(id, tick, span, pick[1], first);
                }
            }));
        }
        List<Refined> done = new ArrayList<Refined>(futures.size());
        for (Future<Refined> future : futures) done.add(future.get());
        int added = 0;
        for (Refined r : done) {
            if (r == null) continue;
            int parent = r.parent;
            for (int e = 0; e < r.keys.length; e++) {
                forced.put(logSize, new float[]{r.keys[e], r.yaws[e]});
                append(parent, (short) -1);
                parent = logSize - 1;
            }
            if (r.goal) return parent;
            ids[regular + added] = parent;
            next.add(r.end);
            added++;
        }
        polished += added;
        return -1;
    }

    private void reachPicks(List<FastPlayer> next, final double[] score, List<int[]> picks) {
        final Map<Integer, int[]> extremes = new HashMap<Integer, int[]>();
        final Map<Integer, Double> lowest = new HashMap<Integer, Double>();
        int regular = score.length;
        for (int i = 0; i < regular; i++) {
            FastPlayer q = next.get(i);
            int ph = phase(q);
            int[] holders = extremes.get(ph);
            if (holders == null) {
                holders = new int[config.polishDirections];
                Arrays.fill(holders, i);
                extremes.put(ph, holders);
                lowest.put(ph, score[i]);
                continue;
            }
            if (score[i] < lowest.get(ph)) lowest.put(ph, score[i]);
            for (int k = 0; k < holders.length; k++) {
                if (reach(q, k) > reach(next.get(holders[k]), k)) holders[k] = i;
            }
        }
        List<Integer> phases = new ArrayList<Integer>(extremes.keySet());
        java.util.Collections.sort(phases, new java.util.Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int c = Double.compare(lowest.get(a), lowest.get(b));
                return c != 0 ? c : Integer.compare(a, b);
            }
        });
        int taken = 0;
        for (int ph : phases) {
            int[] holders = extremes.get(ph);
            for (int k = 0; k < holders.length; k++) {
                if (taken >= config.polishReach) return;
                picks.add(new int[]{holders[k], k});
                taken++;
            }
        }
    }

    private double reach(FastPlayer p, int direction) {
        double look = config.polishLook;
        double angle = direction * 2.0 * Math.PI / config.polishDirections;
        return (p.posX + look * p.motionX) * Math.cos(angle) + (p.posZ + look * p.motionZ) * Math.sin(angle);
    }

    private double aim(FastPlayer p, int tick, int direction, int home) {
        if (goal.reached(p)) return Double.NEGATIVE_INFINITY;
        if (direction < 0) return judged(p, tick);
        if (phase(p) != home || judged(p, tick) == Double.POSITIVE_INFINITY) return Double.POSITIVE_INFINITY;
        return -reach(p, direction);
    }

    private Refined refine(int id, int tick, int span, int direction, double first) {
        Movement189 movement = new Movement189(world).boost(config.boost).lift(config.lift);
        FastPlayer p = new FastPlayer();
        FastPlayer from = new FastPlayer();
        int[] keys = new int[tick];
        float[] yaws = new float[tick];
        int[] chain = chain(id, tick);
        p.copyFrom(start);
        for (int d = 0; d < tick; d++) {
            if (d == tick - span) from.copyFrom(p);
            step(p, movement, chain[d + 1], logAction[chain[d + 1]], keys, yaws, d);
        }
        int home = phase(p);
        double gain = direction < 0 ? POLISH_GAIN : REACH_GAIN;
        double best = direction < 0 ? first : -reach(p, direction);
        double begin = best;
        for (double turn : POLISH_STEPS) {
            for (int pass = 0; pass < config.polishPasses; pass++) {
                boolean moved = false;
                for (int d = tick - span; d < tick; d++) {
                    float keep = yaws[d];
                    for (int sign = -1; sign <= 1; sign += 2) {
                        yaws[d] = (float) wrap(keep + sign * turn);
                        p.copyFrom(from);
                        for (int e = tick - span; e < tick; e++) {
                            p.yaw = yaws[e];
                            movement.world(worldAt(e));
                            movement.tick(p, keys[e]);
                        }
                        double value = aim(p, tick, direction, home);
                        if (value < best - gain) {
                            best = value;
                            keep = yaws[d];
                            moved = true;
                        }
                    }
                    yaws[d] = keep;
                }
                if (!moved) break;
            }
            if (best == Double.NEGATIVE_INFINITY) break;
        }
        if (best >= begin - gain) return null;
        Refined out = new Refined();
        out.parent = chain[tick - span];
        out.keys = Arrays.copyOfRange(keys, tick - span, tick);
        out.yaws = Arrays.copyOfRange(yaws, tick - span, tick);
        p.copyFrom(from);
        for (int e = tick - span; e < tick; e++) {
            p.yaw = yaws[e];
            movement.world(worldAt(e));
            movement.tick(p, keys[e]);
        }
        out.end = p.copy();
        out.goal = best == Double.NEGATIVE_INFINITY;
        return out;
    }

    private int phase(FastPlayer p) {
        int y = (int) Math.floor((p.posY - oy) * 4.0);
        int vy = (int) Math.floor(p.motionY / config.verticalVelocityCell) + 64;
        int flags = (p.onGround ? 1 : 0) | ((p.medium & Movement189.MEDIUM_LADDER) != 0 ? 2 : 0) | (p.inWater ? 4 : 0);
        return (y * 256 + vy) * 8 + flags;
    }

    private boolean[][] accept(final Chunk[] out, ExecutorService pool) throws Exception {
        final boolean[][] accepted = new boolean[out.length][];
        for (int c = 0; c < out.length; c++) {
            accepted[c] = new boolean[out[c].count];
        }
        final AtomicInteger cursor = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<Future<?>>();
        for (int t = 0; t < Math.min(config.threads, Shards.COUNT); t++) {
            futures.add(pool.submit(new Runnable() {
                @Override
                public void run() {
                    for (int s = cursor.getAndIncrement(); s < Shards.COUNT; s = cursor.getAndIncrement()) {
                        for (int c = 0; c < out.length; c++) {
                            acceptPart(out[c], accepted[c], s);
                        }
                    }
                }
            }));
        }
        for (Future<?> f : futures) {
            f.get();
        }
        return accepted;
    }

    void acceptPart(Chunk chunk, boolean[] taken, int s) {
        Records part = records.parts[s];
        long[] keys = chunk.keys;
        for (int i = 0; i < chunk.count; i++) {
            if (Shards.of(keys[i]) != s) {
                continue;
            }
            float scale = special(chunk.states[i]) ? (float) config.recordSpecialScale : 1.0F;
            taken[i] = part.offer(keys[i], chunk.features, i * WIDTH, gains, scale);
        }
    }

    private double[] scores(final List<FastPlayer> next, final int tick, ExecutorService pool) throws Exception {
        final int n = next.size();
        final double[] score = new double[n];
        final int span = 4096;
        final int spans = (n + span - 1) / span;
        final AtomicInteger cursor = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<Future<?>>();
        for (int t = 0; t < Math.min(config.threads, spans); t++) {
            futures.add(pool.submit(new Runnable() {
                @Override
                public void run() {
                    for (int c = cursor.getAndIncrement(); c < spans; c = cursor.getAndIncrement()) {
                        int to = Math.min(n, (c + 1) * span);
                        rate(next, score, c * span, to, tick);
                    }
                }
            }));
        }
        for (Future<?> f : futures) {
            f.get();
        }
        return score;
    }

    void rate(List<FastPlayer> next, double[] score, int from, int to, int tick) {
        for (int i = from; i < to; i++) {
            score[i] = score(next.get(i), tick);
        }
    }

    private List<FastPlayer> cap(List<FastPlayer> next, int nextBase, int tick, ExecutorService pool) throws Exception {
        final int n = next.size();
        final double[] score = scores(next, tick, pool);
        boolean[] keep = new boolean[n];
        int kept = 0;
        if (pinned >= 0) {
            keep[pinned] = true;
            kept++;
        }
        if (config.phaseShare > 0.0) {
            kept = keepPhases(next, score, keep, kept);
        } else {
            double[] sorted = score.clone();
            Arrays.parallelSort(sorted);
            double cut = sorted[config.layerCap - 1];
            kept = keepBest(score, cut, keep, kept);
        }
        return compact(next, keep, kept, nextBase);
    }

    private int keepBest(double[] score, double cut, boolean[] keep, int kept) {
        for (int i = 0; i < score.length && kept < config.layerCap; i++) {
            if (score[i] > cut || keep[i]) {
                continue;
            }
            keep[i] = true;
            kept++;
        }
        return kept;
    }

    private List<FastPlayer> compact(List<FastPlayer> next, boolean[] keep, int kept, int nextBase) {
        List<FastPlayer> out = new ArrayList<FastPlayer>(kept);
        int leader = -1;
        logSize = nextBase;
        for (int i = 0; i < keep.length; i++) {
            if (!keep[i]) {
                continue;
            }
            if (i == pinned) {
                leader = out.size();
            }
            out.add(next.get(i));
            append(logParent[nextBase + i], logAction[nextBase + i]);
        }
        pinned = leader;
        return out;
    }

    private int keepPhases(List<FastPlayer> next, final double[] score, boolean[] keep, int kept) {
        final int n = score.length;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, new java.util.Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int c = Double.compare(score[a], score[b]);
                return c != 0 ? c : Integer.compare(a, b);
            }
        });
        java.util.HashMap<Integer, List<Integer>> groups = new java.util.HashMap<Integer, List<Integer>>();
        for (int o = 0; o < n; o++) {
            int i = order[o];
            int ph = phase(next.get(i));
            List<Integer> members = groups.get(ph);
            if (members == null) {
                members = new ArrayList<Integer>();
                groups.put(ph, members);
            }
            members.add(i);
        }
        int each = Math.max(1, (int) (config.layerCap * config.phaseShare / groups.size()));
        List<Integer> phases = new ArrayList<Integer>(groups.keySet());
        java.util.Collections.sort(phases);
        final double[] reach = new double[n];
        for (int ph : phases) {
            List<Integer> members = groups.get(ph);
            if (members.size() <= each) {
                for (int i : members) {
                    if (kept >= config.layerCap) break;
                    if (keep[i]) continue;
                    keep[i] = true;
                    kept++;
                }
                continue;
            }
            int lists = config.phaseReach ? DIRECTIONS + 1 : 1;
            Integer[][] ranked = new Integer[lists][];
            ranked[0] = members.toArray(new Integer[0]);
            for (int k = 1; k < lists; k++) {
                for (int i : members) {
                    FastPlayer q = next.get(i);
                    reach[i] = -((q.posX + config.recordLook * q.motionX) * DIRECTION_X[k - 1] + (q.posZ + config.recordLook * q.motionZ) * DIRECTION_Z[k - 1]);
                }
                Integer[] byReach = members.toArray(new Integer[0]);
                Arrays.sort(byReach, new java.util.Comparator<Integer>() {
                    @Override
                    public int compare(Integer a, Integer b) {
                        int c = Double.compare(reach[a], reach[b]);
                        return c != 0 ? c : Integer.compare(a, b);
                    }
                });
                ranked[k] = byReach;
            }
            int taken = 0;
            int[] at = new int[lists];
            while (taken < each && kept < config.layerCap) {
                boolean any = false;
                for (int k = 0; k < lists && taken < each && kept < config.layerCap; k++) {
                    while (at[k] < ranked[k].length && keep[ranked[k][at[k]]]) at[k]++;
                    if (at[k] >= ranked[k].length) continue;
                    keep[ranked[k][at[k]]] = true;
                    kept++;
                    taken++;
                    any = true;
                }
                if (!any) break;
            }
        }
        for (int o = 0; o < n && kept < config.layerCap; o++) {
            int i = order[o];
            if (keep[i]) continue;
            keep[i] = true;
            kept++;
        }
        return kept;
    }

    double remaining(FastPlayer p, double speed, double climb) {
        double dx = p.posX < gx0 ? gx0 - p.posX : (p.posX > gx1 ? p.posX - gx1 : 0.0);
        double dz = p.posZ < gz0 ? gz0 - p.posZ : (p.posZ > gz1 ? p.posZ - gz1 : 0.0);
        double flat = Math.sqrt(dx * dx + dz * dz) / speed;
        double up = (gy - p.posY) / climb;
        return Math.max(flat, up);
    }

    private void append(int parent, short action) {
        if (logSize == logParent.length) {
            logParent = Arrays.copyOf(logParent, logSize * 2);
            logAction = Arrays.copyOf(logAction, logSize * 2);
        }
        logParent[logSize] = parent;
        logAction[logSize] = action;
        logSize++;
    }

    private void route(Result result, int parent, short action, int ticks) {
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        int walked = action < 0 ? ticks : ticks - 1;
        int[] chain = chain(parent, walked);
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(world).boost(config.boost).lift(config.lift);
        for (int d = 0; d < walked; d++) {
            step(p, movement, chain[d + 1], logAction[chain[d + 1]], keys, yaws, d);
        }
        if (action >= 0) step(p, movement, -1, action, keys, yaws, ticks - 1);
        result.keys = keys;
        result.yaws = yaws;
        result.cost = p.turnCost;
        result.found = goal.reached(p);
    }

    int[] keySet(FastPlayer p) {
        if (calm) {
            boolean wet = p.inWater || (p.medium & Movement189.MEDIUM_LAVA) != 0;
            return p.onGround || wet ? calmGroundKeys : calmAirKeys;
        }
        if (p.inWater || (p.medium & Movement189.MEDIUM_LAVA) != 0) return waterKeys;
        return p.onGround ? groundKeys : commonKeys;
    }

    float[] yawSet(FastPlayer p) {
        if (calm) {
            boolean wet = p.inWater || (p.medium & Movement189.MEDIUM_LAVA) != 0;
            return p.onGround || wet ? calmGroundTurns : calmAirTurns;
        }
        if (p.inWater || (p.medium & Movement189.MEDIUM_LAVA) != 0) return waterYaws;
        return p.onGround ? groundYaws : commonYaws;
    }

    long keyOf(FastPlayer p) {
        boolean ladder = (p.medium & Movement189.MEDIUM_LADDER) != 0;
        boolean special = ladder || p.inWater || p.collidedHorizontally || p.prevSneak;
        double cell = special ? config.specialCell : (p.onGround ? config.groundCell : config.airCell);
        double velocity = special ? config.specialVelocityCell : config.velocityCell;
        long cx = floor((p.posX - ox) / cell);
        long cz = floor((p.posZ - oz) / cell);
        long cy = floor((p.posY - oy) / (p.onGround ? 1.0 / 64.0 : cell));
        long vx = floor(p.motionX / velocity);
        long vz = floor(p.motionZ / velocity);
        long vy = floor(p.motionY / config.verticalVelocityCell);
        long flags = (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.prevSneak ? 4 : 0)
                | (p.prevMoveForward >= 0.8F ? 8 : 0) | (p.collidedHorizontally ? 16 : 0) | (p.inWater ? 32 : 0)
                | (ladder ? 64 : 0) | (p.jumpTicks > 0 ? 128 : 0) | (p.inWeb ? 256 : 0);
        return mix(cx, cz, cy, vx, vz, vy, flags);
    }

    private static long mix(long cx, long cz, long cy, long vx, long vz, long vy, long flags) {
        long h = cx * 0x9E3779B97F4A7C15L;
        h = (h ^ h >>> 29) + cz;
        h *= 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 31) + cy;
        h *= 0x94D049BB133111EBL;
        h = (h ^ h >>> 30) + vx;
        h *= 0x9E3779B97F4A7C15L;
        h = (h ^ h >>> 29) + vz;
        h *= 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 31) + vy;
        h *= 0x94D049BB133111EBL;
        h = (h ^ h >>> 30) + flags;
        h *= 0x9E3779B97F4A7C15L;
        h ^= h >>> 32;
        return h == 0L ? 1L : h;
    }

    private static final class Chunk {
        long[] keys = new long[1024];
        FastPlayer[] states = new FastPlayer[1024];
        int[] parents = new int[1024];
        short[] actions = new short[1024];
        float[] features = new float[0];
        byte[] flags = new byte[1024];
        int count;
        long sims;
        long nanos;
        int goalParent = -1;
        short goalAction;
        float goalCost;
        int pinned = -1;

        Chunk reset() {
            Arrays.fill(states, 0, count, null);
            count = 0;
            sims = 0;
            goalParent = -1;
            pinned = -1;
            return this;
        }

        void add(long key, FastPlayer state, int parent, short action, byte flag) {
            if (count == keys.length) {
                keys = Arrays.copyOf(keys, count * 2);
                states = Arrays.copyOf(states, count * 2);
                parents = Arrays.copyOf(parents, count * 2);
                actions = Arrays.copyOf(actions, count * 2);
                flags = Arrays.copyOf(flags, count * 2);
            }
            keys[count] = key;
            states[count] = state;
            parents[count] = parent;
            actions[count] = action;
            flags[count] = flag;
            count++;
        }

        void add(long key, FastPlayer state, int parent, short action, byte flag, float[] f) {
            if ((count + 1) * WIDTH > features.length) {
                features = Arrays.copyOf(features, Math.max(1024, count * 2) * WIDTH);
            }
            System.arraycopy(f, 0, features, count * WIDTH, WIDTH);
            add(key, state, parent, action, flag);
        }

        void move(int from, int to, boolean wide) {
            keys[to] = keys[from];
            states[to] = states[from];
            parents[to] = parents[from];
            actions[to] = actions[from];
            flags[to] = flags[from];
            if (wide) {
                System.arraycopy(features, from * WIDTH, features, to * WIDTH, WIDTH);
            }
        }
    }

    private final class Worker {
        final Movement189 movement = new Movement189(world).boost(config.boost).lift(config.lift);
        private final FastPlayer scratch = new FastPlayer();
        private final LongSet local = new LongSet(1 << 16);
        private final Records localRecords = records != null ? new Records(1 << 14) : null;
        private final LongSet near = new LongSet(1 << 11);
        private final Records nearRecords = records != null ? new Records(1 << 11) : null;
        private final float[] f = new float[WIDTH];
        private final int[] followKeys = config.followKeys;
        private final double budget = calm ? config.calmBudget : Double.POSITIVE_INFINITY;
        Chunk reuse;

        void settle(Chunk[] out, int first, int last) {
            if (localRecords != null) {
                localRecords.clear();
            } else {
                local.clear();
            }
            for (int s = first; s < last; s++) {
                Chunk c = out[s];
                int kept = 0;
                int leader = -1;
                for (int i = 0; i < c.count; i++) {
                    byte flag = c.flags[i];
                    boolean keep;
                    if ((flag & LEADER) != 0) {
                        keep = true;
                        leader = kept;
                    } else if (localRecords != null) {
                        float scale = (flag & SPECIAL) != 0 ? (float) config.recordSpecialScale : 1.0F;
                        keep = localRecords.improves(c.keys[i], c.features, i * WIDTH, gains, scale);
                        if (keep) {
                            localRecords.offer(c.keys[i], c.features, i * WIDTH, gains, scale);
                            keep = (flag & PRUNED) == 0;
                        }
                    } else {
                        keep = local.add(c.keys[i]) && (flag & PRUNED) == 0;
                    }
                    if (!keep) {
                        continue;
                    }
                    if (kept != i) {
                        c.move(i, kept, localRecords != null);
                    }
                    kept++;
                }
                Arrays.fill(c.states, kept, c.count, null);
                c.count = kept;
                c.pinned = leader;
            }
        }

        Chunk expand(List<FastPlayer> layer, int from, int to, int[] ids, int remaining, int tick, int pin) {
            Chunk out = reuse != null ? reuse.reset() : new Chunk();
            reuse = null;
            if (nearRecords != null) {
                nearRecords.clear();
            } else {
                near.clear();
            }
            movement.world(worldAt(tick - 1));
            for (int i = from; i < to; i++) {
                spread(out, layer.get(i), ids[i], i == pin, remaining, tick);
            }
            return out;
        }

        private void spread(Chunk out, FastPlayer parent, int id, boolean pinnedHere, int remaining, int tick) {
            int[] keys = keySet(parent);
            float[] yaws = yawSet(parent);
            for (int a = 0; a < keys.length; a++) {
                scratch.copyFrom(parent);
                scratch.yaw = calm ? charge(scratch, keys[a], parent.yaw + yaws[a]) : yaws[a];
                movement.tick(scratch, keys[a]);
                offer(out, id, a, false, remaining, tick);
            }
            int[] extraKeys = parent.onGround ? alignedGroundKeys : alignedAirKeys;
            if (moving(parent)) {
                double[] extraTurns = parent.onGround ? alignedGroundTurns : alignedAirTurns;
                double course = course(parent);
                for (int a = 0; a < extraKeys.length; a++) {
                    scratch.copyFrom(parent);
                    scratch.yaw = (float) wrap(course + extraTurns[a]);
                    movement.tick(scratch, extraKeys[a]);
                    offer(out, id, keys.length + a, false, remaining, tick);
                }
            }
            if (followKeys != null) {
                follow(out, parent, id, pinnedHere, keys.length + extraKeys.length, remaining, tick);
            }
        }

        private void follow(Chunk out, FastPlayer parent, int id, boolean pinnedHere, int base, int remaining, int tick) {
            for (int a = 0; a <= 2 * config.followSpan; a++) {
                int source = tick - 1 + a - config.followSpan;
                if (source < 0 || source >= followKeys.length) {
                    continue;
                }
                scratch.copyFrom(parent);
                scratch.yaw = calm ? charge(scratch, followKeys[source], config.followYaws[source]) : config.followYaws[source];
                movement.tick(scratch, followKeys[source]);
                offer(out, id, base + a, pinnedHere && a == config.followSpan, remaining, tick);
            }
        }

        private void offer(Chunk out, int id, int action, boolean leader, int remaining, int tick) {
            out.sims++;
            if (scratch.turnCost > budget) {
                return;
            }
            if (goal.reached(scratch)) {
                if (out.goalParent < 0 || scratch.turnCost < out.goalCost) {
                    out.goalParent = id;
                    out.goalAction = (short) action;
                    out.goalCost = scratch.turnCost;
                }
                return;
            }
            if (leader) {
                lead(out, id, action);
                return;
            }
            if (scratch.posY < floorY || scratch.posX < loX || scratch.posX > hiX || scratch.posZ < loZ || scratch.posZ > hiZ) {
                return;
            }
            if (remaining != Integer.MAX_VALUE
                    && WaveSearch.this.remaining(scratch, config.boundSpeed, config.boundClimb) > remaining) {
                return;
            }
            if (config.tube != null && outsideTube(scratch, tick)) {
                return;
            }
            if (records != null) {
                long cell = cellOf(scratch);
                features(scratch, f, 0);
                boolean special = special(scratch);
                float scale = special ? (float) config.recordSpecialScale : 1.0F;
                if (!nearRecords.improves(cell, f, 0, gains, scale)) {
                    return;
                }
                if (!records.improves(cell, f, gains, scale)) {
                    return;
                }
                nearRecords.offer(cell, f, 0, gains, scale);
                boolean pruned = pruned(scratch, remaining);
                int flag = (pruned ? PRUNED : 0) | (special ? SPECIAL : 0);
                out.add(cell, pruned ? null : scratch.copy(), id, (short) action, (byte) flag, f);
                return;
            }
            long key = keyOf(scratch);
            if (visited.contains(key)) {
                return;
            }
            if (!near.add(key)) {
                return;
            }
            boolean pruned = pruned(scratch, remaining);
            out.add(key, pruned ? null : scratch.copy(), id, (short) action, pruned ? PRUNED : 0);
        }

        private void lead(Chunk out, int id, int action) {
            out.pinned = out.count;
            if (records != null) {
                features(scratch, f, 0);
                out.add(cellOf(scratch), scratch.copy(), id, (short) action, LEADER, f);
            } else {
                out.add(keyOf(scratch), scratch.copy(), id, (short) action, LEADER);
            }
        }

        private boolean pruned(FastPlayer p, int remaining) {
            if (remaining == Integer.MAX_VALUE || config.rank == null || config.rankPrune <= 0.0) {
                return false;
            }
            double r = config.rank.remaining(p);
            return r < config.rankTrust && r * config.rankPrune > remaining;
        }
    }

    static final class Records {
        private long[] keys;
        private float[] values;
        private int size;
        private int mask;

        Records(int capacity) {
            keys = new long[capacity];
            values = new float[capacity * WIDTH];
            mask = capacity - 1;
        }

        int size() {
            return size;
        }

        void clear() {
            Arrays.fill(keys, 0L);
            size = 0;
        }

        private int find(long key) {
            long[] t = keys;
            int m = t.length - 1;
            int i = (int) key & m;
            while (true) {
                long v = t[i];
                if (v == 0L) return -1 - i;
                if (v == key) return i;
                i = i + 1 & m;
            }
        }

        boolean contains(long key) {
            return find(key) >= 0;
        }

        boolean improves(long key, float[] f, float[] gains, float scale) {
            return improves(key, f, 0, gains, scale);
        }

        boolean improves(long key, float[] f, int from, float[] gains, float scale) {
            int i = find(key);
            if (i < 0) return true;
            float[] v = values;
            int at = i * WIDTH;
            for (int r = 0; r < WIDTH; r++) {
                if (f[from + r] > v[at + r] + gains[r] * scale) return true;
            }
            return false;
        }

        boolean offer(long key, float[] f, int from, float[] gains, float scale) {
            int i = find(key);
            if (i < 0) {
                i = -1 - i;
                keys[i] = key;
                System.arraycopy(f, from, values, i * WIDTH, WIDTH);
                size++;
                if (size * 2L > keys.length) grow();
                return true;
            }
            int at = i * WIDTH;
            boolean improved = false;
            for (int r = 0; r < WIDTH; r++) {
                if (f[from + r] > values[at + r] + gains[r] * scale) {
                    improved = true;
                    break;
                }
            }
            if (!improved) return false;
            for (int r = 0; r < WIDTH; r++) {
                if (f[from + r] > values[at + r]) values[at + r] = f[from + r];
            }
            return true;
        }

        private void grow() {
            long[] oldKeys = keys;
            float[] oldValues = values;
            keys = new long[oldKeys.length * 2];
            values = new float[keys.length * WIDTH];
            mask = keys.length - 1;
            for (int o = 0; o < oldKeys.length; o++) {
                long k = oldKeys[o];
                if (k == 0L) continue;
                int i = (int) k & mask;
                while (keys[i] != 0L) i = i + 1 & mask;
                keys[i] = k;
                System.arraycopy(oldValues, o * WIDTH, values, i * WIDTH, WIDTH);
            }
        }
    }

    static final class Shards {
        static final int COUNT = 64;
        final Records[] parts = new Records[COUNT];

        Shards(int capacity) {
            for (int i = 0; i < COUNT; i++) {
                parts[i] = new Records(capacity);
            }
        }

        static int of(long key) {
            return (int) (key >>> 58);
        }

        int size() {
            int sum = 0;
            for (Records part : parts) {
                sum += part.size();
            }
            return sum;
        }

        boolean contains(long key) {
            return parts[of(key)].contains(key);
        }

        boolean improves(long key, float[] f, float[] gains, float scale) {
            return parts[of(key)].improves(key, f, gains, scale);
        }

        boolean offer(long key, float[] f, int from, float[] gains, float scale) {
            return parts[of(key)].offer(key, f, from, gains, scale);
        }
    }

    static final class LongSet {
        private long[] table;
        private int size;
        private int mask;

        LongSet(int capacity) {
            table = new long[capacity];
            mask = capacity - 1;
        }

        int size() {
            return size;
        }

        void clear() {
            Arrays.fill(table, 0L);
            size = 0;
        }

        private static int slot(long key, int mask) {
            return (int) key & mask;
        }

        boolean contains(long key) {
            long[] t = table;
            int m = t.length - 1;
            int i = slot(key, m);
            while (true) {
                long v = t[i];
                if (v == 0L) return false;
                if (v == key) return true;
                i = i + 1 & m;
            }
        }

        boolean add(long key) {
            int i = slot(key, mask);
            while (true) {
                long v = table[i];
                if (v == key) return false;
                if (v == 0L) break;
                i = i + 1 & mask;
            }
            table[i] = key;
            size++;
            if (size * 2L > table.length) grow();
            return true;
        }

        private void grow() {
            long[] old = table;
            long[] next = new long[old.length * 2];
            int m = next.length - 1;
            for (long v : old) {
                if (v == 0L) continue;
                int i = slot(v, m);
                while (next[i] != 0L) i = i + 1 & m;
                next[i] = v;
            }
            mask = m;
            table = next;
        }
    }
}

package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
    }

    private static final int CHUNK = 2048;
    private static final int DIRECTIONS = 8;
    private static final int WIDTH = DIRECTIONS * 3 + 5;
    private static final float[] DIRECTION_X = new float[DIRECTIONS];
    private static final float[] DIRECTION_Z = new float[DIRECTIONS];

    static {
        for (int k = 0; k < DIRECTIONS; k++) {
            DIRECTION_X[k] = (float) Math.cos(k * 2.0 * Math.PI / DIRECTIONS);
            DIRECTION_Z[k] = (float) Math.sin(k * 2.0 * Math.PI / DIRECTIONS);
        }
    }

    private final FastWorld world;
    private final FastPlayer start;
    private final Goal goal;
    private final double gx0;
    private final double gx1;
    private final double gz0;
    private final double gz1;
    private final double gy;
    private final Config config;
    private final double ox;
    private final double oy;
    private final double oz;
    private final double floorY;
    private final double loX;
    private final double hiX;
    private final double loZ;
    private final double hiZ;
    private final int[] commonKeys;
    private final float[] commonYaws;
    private final int[] groundKeys;
    private final float[] groundYaws;
    private final int[] waterKeys;
    private final float[] waterYaws;
    private final LongSet visited = new LongSet(1 << 20);
    private final Records records;
    private final float[] gains = new float[WIDTH];
    private volatile List<FastPlayer> shown = new ArrayList<FastPlayer>();
    private int[] logParent = new int[1 << 20];
    private short[] logAction = new short[1 << 20];
    private int logSize;
    private volatile boolean cancelled;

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
        this.records = config.records ? new Records(1 << 18) : null;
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

    private static double wrap(double yaw) {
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

    private boolean outsideTube(FastPlayer p, int tick) {
        double[][] tube = config.tube;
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

    private boolean special(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0 || p.inWater || p.collidedHorizontally || p.prevSneak;
    }

    private long cellOf(FastPlayer p) {
        boolean ladder = (p.medium & Movement189.MEDIUM_LADDER) != 0;
        double cell = special(p) ? config.recordSpecialCell : config.recordCell;
        long cx = (long) Math.floor((p.posX - ox) / cell);
        long cz = (long) Math.floor((p.posZ - oz) / cell);
        long cy = (long) Math.floor((p.posY - oy) / (p.onGround ? 1.0 / 64.0 : cell));
        long vx = 0;
        long vz = 0;
        if (config.recordVelocityCell > 0.0) {
            vx = (long) Math.floor(p.motionX / config.recordVelocityCell);
            vz = (long) Math.floor(p.motionZ / config.recordVelocityCell);
        }
        long vy = (long) Math.floor(p.motionY / config.verticalVelocityCell);
        long flags = (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.prevSneak ? 4 : 0)
                | (p.prevMoveForward >= 0.8F ? 8 : 0) | (p.collidedHorizontally ? 16 : 0) | (p.inWater ? 32 : 0)
                | (ladder ? 64 : 0) | (p.jumpTicks > 0 ? 128 : 0) | (p.inWeb ? 256 : 0);
        return mix(cx, cz, cy, vx, vz, vy, flags);
    }

    private void features(FastPlayer p, float[] out, int at) {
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
    }

    public void cancel() {
        cancelled = true;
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
            int base = 0;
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
                if (config.listener != null) config.listener.layer(depth, layer.size());
                final List<FastPlayer> current = layer;
                final int layerBase = base;
                final int chunks = (current.size() + CHUNK - 1) / CHUNK;
                final Chunk[] out = new Chunk[chunks];
                final AtomicInteger cursor = new AtomicInteger();
                final int remaining = config.bound == Integer.MAX_VALUE ? Integer.MAX_VALUE : config.bound - depth - 1;
                final int tick = depth + 1;
                List<Future<Long>> futures = new ArrayList<Future<Long>>();
                for (int t = 0; t < config.threads; t++) {
                    futures.add(pool.submit(new Callable<Long>() {
                        @Override
                        public Long call() {
                            Worker worker = new Worker();
                            long sims = 0;
                            for (int c = cursor.getAndIncrement(); c < chunks; c = cursor.getAndIncrement()) {
                                out[c] = worker.expand(current, c * CHUNK, Math.min(current.size(), (c + 1) * CHUNK), layerBase, remaining, tick);
                                sims += out[c].sims;
                            }
                            return sims;
                        }
                    }));
                }
                for (Future<Long> f : futures) result.sims += f.get();
                int goalParent = -1;
                short goalAction = 0;
                List<FastPlayer> next = new ArrayList<FastPlayer>();
                int nextBase = logSize;
                for (Chunk c : out) {
                    if (c.goalParent >= 0 && goalParent < 0) {
                        goalParent = c.goalParent;
                        goalAction = c.goalAction;
                    }
                    for (int i = 0; i < c.count; i++) {
                        if (records != null) {
                            float scale = special(c.states[i]) ? (float) config.recordSpecialScale : 1.0F;
                            if (!records.offer(c.keys[i], c.features, i * WIDTH, gains, scale)) continue;
                        } else if (!visited.add(c.keys[i])) {
                            continue;
                        }
                        next.add(c.states[i]);
                        append(c.parents[i], c.actions[i]);
                    }
                }
                if (goalParent >= 0) {
                    result.found = true;
                    result.ticks = depth + 1;
                    route(result, goalParent, goalAction, depth + 1);
                    result.end = "goal";
                    break;
                }
                if (next.isEmpty()) {
                    result.end = "exhausted";
                    break;
                }
                if (next.size() > config.layerCap) {
                    result.capped = true;
                    next = cap(next, nextBase, tick);
                    nextBase = logSize - next.size();
                }
                layer = next;
                base = nextBase;
            }
        } finally {
            pool.shutdownNow();
        }
        result.closed = records != null ? records.size() : visited.size();
        result.seconds = (System.nanoTime() - t0) / 1e9;
        return result;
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
            int after = Math.min(tube.length - 1, j + 1);
            double ax = p.posX - tube[after][0];
            double ay = p.posY - tube[after][1];
            double az = p.posZ - tube[after][2];
            return tube.length - 1 - j + Math.sqrt(ax * ax + ay * ay + az * az) * config.tubeNear;
        }
        return tube.length;
    }

    private List<FastPlayer> cap(List<FastPlayer> next, int nextBase, int tick) {
        int n = next.size();
        double[] score = new double[n];
        for (int i = 0; i < n; i++) {
            if (config.tube != null && config.rank == null) {
                score[i] = behind(next.get(i), tick);
                continue;
            }
            score[i] = config.rank != null ? config.rank.remaining(next.get(i))
                    : remaining(next.get(i), config.capSpeed, config.capClimb);
        }
        double[] sorted = score.clone();
        Arrays.parallelSort(sorted);
        double cut = sorted[config.layerCap - 1];
        List<FastPlayer> kept = new ArrayList<FastPlayer>(config.layerCap);
        int[] parents = new int[config.layerCap];
        short[] actions = new short[config.layerCap];
        for (int i = 0; i < n && kept.size() < config.layerCap; i++) {
            if (score[i] > cut) continue;
            parents[kept.size()] = logParent[nextBase + i];
            actions[kept.size()] = logAction[nextBase + i];
            kept.add(next.get(i));
        }
        logSize = nextBase;
        for (int i = 0; i < kept.size(); i++) append(parents[i], actions[i]);
        return kept;
    }

    private double remaining(FastPlayer p, double speed, double climb) {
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
        short[] actions = new short[ticks];
        actions[ticks - 1] = action;
        int id = parent;
        for (int i = ticks - 2; i >= 0; i--) {
            actions[i] = logAction[id];
            id = logParent[id];
        }
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < ticks; i++) {
            int[] ks = keySet(p);
            float[] ys = yawSet(p);
            keys[i] = ks[actions[i]];
            yaws[i] = ys[actions[i]];
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
        }
        result.keys = keys;
        result.yaws = yaws;
        result.found = goal.reached(p);
    }

    private int[] keySet(FastPlayer p) {
        if (p.inWater || (p.medium & Movement189.MEDIUM_LAVA) != 0) return waterKeys;
        return p.onGround ? groundKeys : commonKeys;
    }

    private float[] yawSet(FastPlayer p) {
        if (p.inWater || (p.medium & Movement189.MEDIUM_LAVA) != 0) return waterYaws;
        return p.onGround ? groundYaws : commonYaws;
    }

    private long keyOf(FastPlayer p) {
        boolean ladder = (p.medium & Movement189.MEDIUM_LADDER) != 0;
        boolean special = ladder || p.inWater || p.collidedHorizontally || p.prevSneak;
        double cell = special ? config.specialCell : (p.onGround ? config.groundCell : config.airCell);
        double velocity = special ? config.specialVelocityCell : config.velocityCell;
        long cx = (long) Math.floor((p.posX - ox) / cell);
        long cz = (long) Math.floor((p.posZ - oz) / cell);
        long cy = (long) Math.floor((p.posY - oy) / (p.onGround ? 1.0 / 64.0 : cell));
        long vx = (long) Math.floor(p.motionX / velocity);
        long vz = (long) Math.floor(p.motionZ / velocity);
        long vy = (long) Math.floor(p.motionY / config.verticalVelocityCell);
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
        int count;
        long sims;
        int goalParent = -1;
        short goalAction;

        void add(long key, FastPlayer state, int parent, short action) {
            if (count == keys.length) {
                keys = Arrays.copyOf(keys, count * 2);
                states = Arrays.copyOf(states, count * 2);
                parents = Arrays.copyOf(parents, count * 2);
                actions = Arrays.copyOf(actions, count * 2);
            }
            keys[count] = key;
            states[count] = state;
            parents[count] = parent;
            actions[count] = action;
            count++;
        }

        void add(long key, FastPlayer state, int parent, short action, float[] f) {
            if ((count + 1) * WIDTH > features.length) {
                features = Arrays.copyOf(features, Math.max(1024, count * 2) * WIDTH);
            }
            System.arraycopy(f, 0, features, count * WIDTH, WIDTH);
            add(key, state, parent, action);
        }
    }

    private final class Worker {
        private final Movement189 movement = new Movement189(world);
        private final FastPlayer scratch = new FastPlayer();
        private final LongSet local = new LongSet(1 << 16);
        private final Records localRecords = records != null ? new Records(1 << 14) : null;
        private final float[] f = new float[WIDTH];

        Chunk expand(List<FastPlayer> layer, int from, int to, int layerBase, int remaining, int tick) {
            Chunk out = new Chunk();
            local.clear();
            if (localRecords != null) localRecords.clear();
            for (int i = from; i < to; i++) {
                FastPlayer parent = layer.get(i);
                int[] keys = keySet(parent);
                float[] yaws = yawSet(parent);
                for (int a = 0; a < keys.length; a++) {
                    scratch.copyFrom(parent);
                    scratch.yaw = yaws[a];
                    movement.tick(scratch, keys[a]);
                    out.sims++;
                    if (goal.reached(scratch)) {
                        if (out.goalParent < 0) {
                            out.goalParent = layerBase + i;
                            out.goalAction = (short) a;
                        }
                        continue;
                    }
                    if (scratch.posY < floorY || scratch.posX < loX || scratch.posX > hiX || scratch.posZ < loZ
                            || scratch.posZ > hiZ) {
                        continue;
                    }
                    if (remaining != Integer.MAX_VALUE
                            && WaveSearch.this.remaining(scratch, config.boundSpeed, config.boundClimb) > remaining) {
                        continue;
                    }
                    if (config.tube != null && outsideTube(scratch, tick)) continue;
                    if (records != null) {
                        long cell = cellOf(scratch);
                        features(scratch, f, 0);
                        float scale = special(scratch) ? (float) config.recordSpecialScale : 1.0F;
                        if (!records.improves(cell, f, gains, scale)) continue;
                        if (!localRecords.offer(cell, f, 0, gains, scale)) continue;
                        if (remaining != Integer.MAX_VALUE && config.rank != null && config.rankPrune > 0.0) {
                            double r = config.rank.remaining(scratch);
                            if (r < config.rankTrust && r * config.rankPrune > remaining) continue;
                        }
                        out.add(cell, scratch.copy(), layerBase + i, (short) a, f);
                        continue;
                    }
                    long key = keyOf(scratch);
                    if (visited.contains(key)) continue;
                    if (!local.add(key)) continue;
                    if (remaining != Integer.MAX_VALUE && config.rank != null && config.rankPrune > 0.0) {
                        double r = config.rank.remaining(scratch);
                        if (r < config.rankTrust && r * config.rankPrune > remaining) continue;
                    }
                    out.add(key, scratch.copy(), layerBase + i, (short) a);
                }
            }
            return out;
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
            int i = find(key);
            if (i < 0) return true;
            float[] v = values;
            int at = i * WIDTH;
            for (int r = 0; r < WIDTH; r++) {
                if (f[r] > v[at + r] + gains[r] * scale) return true;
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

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
        return visited.contains(keyOf(p));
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
                if (config.listener != null) config.listener.layer(depth, layer.size());
                final List<FastPlayer> current = layer;
                final int layerBase = base;
                final int chunks = (current.size() + CHUNK - 1) / CHUNK;
                final Chunk[] out = new Chunk[chunks];
                final AtomicInteger cursor = new AtomicInteger();
                final int remaining = config.bound == Integer.MAX_VALUE ? Integer.MAX_VALUE : config.bound - depth - 1;
                List<Future<Long>> futures = new ArrayList<Future<Long>>();
                for (int t = 0; t < config.threads; t++) {
                    futures.add(pool.submit(new Callable<Long>() {
                        @Override
                        public Long call() {
                            Worker worker = new Worker();
                            long sims = 0;
                            for (int c = cursor.getAndIncrement(); c < chunks; c = cursor.getAndIncrement()) {
                                out[c] = worker.expand(current, c * CHUNK, Math.min(current.size(), (c + 1) * CHUNK), layerBase, remaining);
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
                        if (!visited.add(c.keys[i])) continue;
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
                    next = cap(next, nextBase);
                    nextBase = logSize - next.size();
                }
                layer = next;
                base = nextBase;
            }
        } finally {
            pool.shutdownNow();
        }
        result.closed = visited.size();
        result.seconds = (System.nanoTime() - t0) / 1e9;
        return result;
    }

    private List<FastPlayer> cap(List<FastPlayer> next, int nextBase) {
        int n = next.size();
        double[] score = new double[n];
        for (int i = 0; i < n; i++) {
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
    }

    private final class Worker {
        private final Movement189 movement = new Movement189(world);
        private final FastPlayer scratch = new FastPlayer();
        private final LongSet local = new LongSet(1 << 16);

        Chunk expand(List<FastPlayer> layer, int from, int to, int layerBase, int remaining) {
            Chunk out = new Chunk();
            local.clear();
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
                    if (remaining != Integer.MAX_VALUE && config.rank != null && config.rankPrune > 0.0
                            && config.rank.remaining(scratch) * config.rankPrune > remaining) {
                        continue;
                    }
                    long key = keyOf(scratch);
                    if (visited.contains(key)) continue;
                    if (!local.add(key)) continue;
                    out.add(key, scratch.copy(), layerBase + i, (short) a);
                }
            }
            return out;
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

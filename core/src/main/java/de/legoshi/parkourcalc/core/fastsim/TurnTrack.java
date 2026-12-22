package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class TurnTrack {

    public static final class Config {
        public double radius = 0.05;
        public int cap = 8000;
        public int minCap = 250;
        public int paceFrom = 256;
        public double paceShare = 0.85;
        public int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
        public double rate = 1.0;
        public double keyCost = 4.0;
        public double startCost = 6.0;
        public double reverseCost = 20.0;
        public double yawCell = 5.0;
        public double velocityCell = 0.01;
        public int positionCells = 8;
        public int groupCells = 2;
        public double groupVelocity = 0.02;
        public double[] turns = {0.0, 1.0, -1.0, 3.0, -3.0, 7.0, -7.0, 15.0, -15.0, 30.0, -30.0, 45.0, -45.0, 90.0,
                -90.0, 180.0};
        public boolean sneak = true;
        public FastWorld[] worlds;
        public long nanos = 5_000_000_000L;
        public int passes = 3;
        public volatile boolean stop;
    }

    public static final class Result {
        public int[] keys = new int[0];
        public float[] yaws = new float[0];
        public boolean reached;
        public boolean found;
        public double before;
        public double after;
        public long sims;
        public int widest;
        public int cap;
    }

    private static final int CHUNK = 256;
    private static final int SLOWING = Movement189.MEDIUM_WEB | Movement189.MEDIUM_WATER | Movement189.MEDIUM_LAVA
            | Movement189.MEDIUM_LADDER;
    private static final int STEER = FastMovement.W | FastMovement.S | FastMovement.A | FastMovement.D
            | FastMovement.JUMP;
    private static final int HELD = FastMovement.W | FastMovement.S | FastMovement.A | FastMovement.D
            | FastMovement.SNEAK | FastMovement.SPRINT;

    private final FastWorld world;
    private final FastPlayer start;
    private final WaveSearch.Goal goal;
    private final Config config;
    private final int n;
    private final int[] refKeys;
    private final float[] refYaws;
    private final double[] rx;
    private final double[] ry;
    private final double[] rz;
    private final double[] rvx;
    private final double[] rvz;
    private final int[] marks;
    private final int[] plainKeys;
    private final int[] jumpKeys;
    private final double[] turnSin;
    private final double[] turnCos;

    private TurnTrack(FastWorld world, FastPlayer start, int[] keys, float[] yaws, WaveSearch.Goal goal, Config config) {
        this.world = world;
        this.start = start;
        this.goal = goal;
        this.config = config;
        this.n = keys.length;
        this.refKeys = keys;
        this.refYaws = yaws;
        this.rx = new double[n];
        this.ry = new double[n];
        this.rz = new double[n];
        this.rvx = new double[n];
        this.rvz = new double[n];
        this.marks = new int[n];
        this.turnSin = new double[config.turns.length];
        this.turnCos = new double[config.turns.length];
        for (int i = 0; i < config.turns.length; i++) {
            turnSin[i] = Math.sin(Math.toRadians(config.turns[i]));
            turnCos[i] = Math.cos(Math.toRadians(config.turns[i]));
        }
        int w = FastMovement.W;
        int a = FastMovement.A;
        int d = FastMovement.D;
        int s = FastMovement.S;
        int sneak = FastMovement.SNEAK;
        int sprint = FastMovement.SPRINT;
        int jump = FastMovement.JUMP;
        List<Integer> plain = new ArrayList<Integer>(Arrays.asList(w | sprint, w | a | sprint, w | d | sprint, s, a, d, 0));
        if (config.sneak) {
            plain.addAll(Arrays.asList(w | sneak, w | a | sneak, w | d | sneak, sneak));
        }
        plainKeys = new int[plain.size()];
        for (int i = 0; i < plainKeys.length; i++) {
            plainKeys[i] = plain.get(i);
        }
        jumpKeys = new int[]{w | sprint | jump, w | a | sprint | jump, w | d | sprint | jump, jump};
    }

    public static Result run(FastWorld world, FastPlayer start, int[] keys, float[] yaws, WaveSearch.Goal goal,
                             Config config) throws Exception {
        long end = System.nanoTime() + config.nanos;
        Result result = new TurnTrack(world, start, keys.clone(), yaws.clone(), goal, config)
                .search(passEnd(end, 0, config.passes));
        Result latest = result;
        for (int pass = 1; pass < config.passes && latest.found && !config.stop; pass++) {
            latest = new TurnTrack(world, start, result.keys.clone(), result.yaws.clone(), goal, config)
                    .search(passEnd(end, pass, config.passes));
            result.sims += latest.sims;
            result.widest = Math.max(result.widest, latest.widest);
            result.cap = Math.min(result.cap, latest.cap);
            if (latest.found) {
                result.keys = latest.keys;
                result.yaws = latest.yaws;
                result.after = latest.after;
            }
        }
        return result;
    }

    private static long passEnd(long end, int pass, int passes) {
        if (pass >= passes - 1) {
            return end;
        }
        long now = System.nanoTime();
        return now + Math.max(0L, end - now) / 2L;
    }

    private static double step(double turn, double last, Config config) {
        double sum = Math.abs(turn) + config.rate * Math.abs(turn - last);
        if (turn != 0.0) {
            if (last == 0.0) {
                sum += config.startCost;
            } else if (turn > 0.0 != last > 0.0) {
                sum += config.reverseCost;
            }
        }
        return sum;
    }

    public static double cost(float startYaw, int[] keys, float[] yaws, Config config) {
        double sum = 0.0;
        double facing = startYaw;
        double last = 0.0;
        for (int i = 0; i < keys.length; i++) {
            double turn = (keys[i] & STEER) == 0 ? 0.0 : wrap(yaws[i] - facing);
            sum += step(turn, last, config);
            if (i > 0) {
                sum += config.keyCost * Integer.bitCount((keys[i] ^ keys[i - 1]) & HELD);
            }
            last = turn;
            facing += turn;
        }
        return sum;
    }

    private static final class Layer {
        FastPlayer[] states;
        float[] cost;
        float[] rate;
        int[] parent;
        int[] keys;
        float[] yaws;
        int size;
        int lead = -1;
    }

    private static final class Batch {
        long[] cells = new long[1024];
        int[] slots = new int[1024];
        FastPlayer[] states = new FastPlayer[256];
        float[] cost = new float[256];
        float[] rate = new float[256];
        int[] parent = new int[256];
        int[] keys = new int[256];
        float[] yaws = new float[256];
        int size;
        int lead = -1;
        long sims;
        int goalParent = -1;
        int goalKeys;
        float goalYaw;
        float goalCost;

        int find(long cell) {
            int mask = cells.length - 1;
            int i = (int) (cell ^ cell >>> 32) & mask;
            while (true) {
                long v = cells[i];
                if (v == 0L) {
                    return -1 - i;
                }
                if (v == cell) {
                    return i;
                }
                i = i + 1 & mask;
            }
        }

        int claim(long cell) {
            if (size == states.length) {
                states = Arrays.copyOf(states, size * 2);
                cost = Arrays.copyOf(cost, size * 2);
                rate = Arrays.copyOf(rate, size * 2);
                parent = Arrays.copyOf(parent, size * 2);
                keys = Arrays.copyOf(keys, size * 2);
                yaws = Arrays.copyOf(yaws, size * 2);
            }
            if (cell != 0L) {
                if (size * 2 >= cells.length) {
                    long[] oldCells = cells;
                    int[] oldSlots = slots;
                    cells = new long[oldCells.length * 2];
                    slots = new int[cells.length];
                    for (int o = 0; o < oldCells.length; o++) {
                        if (oldCells[o] != 0L) {
                            int at = -1 - find(oldCells[o]);
                            cells[at] = oldCells[o];
                            slots[at] = oldSlots[o];
                        }
                    }
                }
                int at = -1 - find(cell);
                cells[at] = cell;
                slots[at] = size;
            }
            if (states[size] == null) {
                states[size] = new FastPlayer();
            }
            return size++;
        }
    }

    private Result search(long end) throws Exception {
        Result result = new Result();
        int cap = config.cap;
        result.cap = cap;
        result.keys = refKeys.clone();
        result.yaws = refYaws.clone();
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < n; i++) {
            p.yaw = refYaws[i];
            movement.world(at(i));
            movement.tick(p, refKeys[i]);
            rx[i] = p.posX;
            ry[i] = p.posY;
            rz[i] = p.posZ;
            rvx[i] = p.motionX;
            rvz[i] = p.motionZ;
            marks[i] = mark(p);
        }
        result.reached = n > 0 && goal.reached(p);
        result.before = cost(start.yaw, refKeys, refYaws, config);
        result.after = result.before;
        if (!result.reached) {
            return result;
        }
        ExecutorService pool = Executors.newFixedThreadPool(config.threads);
        try {
            Layer layer = new Layer();
            layer.states = new FastPlayer[]{start.copy()};
            layer.cost = new float[1];
            layer.rate = new float[1];
            layer.size = 1;
            layer.lead = 0;
            List<Layer> history = new ArrayList<Layer>();
            for (int tick = 0; tick < n; tick++) {
                if (config.stop || System.nanoTime() > end) {
                    return result;
                }
                final Layer current = layer;
                final int now = tick;
                long tickBegan = System.nanoTime();
                final int chunks = (current.size + CHUNK - 1) / CHUNK;
                List<Future<Batch>> futures = new ArrayList<Future<Batch>>();
                for (int c = 0; c < chunks; c++) {
                    final int from = c * CHUNK;
                    final int to = Math.min(current.size, from + CHUNK);
                    futures.add(pool.submit(new Callable<Batch>() {
                        @Override
                        public Batch call() {
                            return expand(current, from, to, now);
                        }
                    }));
                }
                List<Batch> batches = new ArrayList<Batch>();
                for (Future<Batch> f : futures) {
                    Batch b = f.get();
                    result.sims += b.sims;
                    batches.add(b);
                }
                if (tick == n - 1) {
                    Batch best = null;
                    for (Batch b : batches) {
                        if (b.goalParent >= 0 && (best == null || b.goalCost < best.goalCost)) {
                            best = b;
                        }
                    }
                    if (best == null || best.goalCost >= result.before) {
                        return result;
                    }
                    int[] keys = new int[n];
                    float[] yaws = new float[n];
                    keys[n - 1] = best.goalKeys;
                    yaws[n - 1] = best.goalYaw;
                    int node = best.goalParent;
                    for (int t = n - 2; t >= 0; t--) {
                        Layer made = history.get(t);
                        keys[t] = made.keys[node];
                        yaws[t] = made.yaws[node];
                        node = made.parent[node];
                    }
                    if (WaveYaw.replay(world, config.worlds, start, keys, yaws, goal)) {
                        result.keys = keys;
                        result.yaws = yaws;
                        result.after = cost(start.yaw, keys, yaws, config);
                        result.found = result.after < result.before;
                    }
                    return result;
                }
                layer = merge(batches, tick, cap);
                current.states = null;
                result.widest = Math.max(result.widest, layer.size);
                int left = n - tick - 1;
                if (current.size >= config.paceFrom) {
                    long after = System.nanoTime();
                    double perState = (after - tickBegan) / (double) current.size;
                    double room = (end - after) * config.paceShare / (perState * left);
                    cap = (int) Math.max(config.minCap, Math.min(config.cap, room));
                    result.cap = Math.min(result.cap, cap);
                }
                history.add(layer);
                if (layer.size == 0) {
                    return result;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return result;
    }

    private Layer merge(List<Batch> batches, int tick, int cap) {
        int total = 0;
        for (Batch b : batches) {
            total += b.size;
        }
        Batch all = new Batch();
        int[] source = new int[Math.max(1, total)];
        int[] index = new int[Math.max(1, total)];
        float[] cost = new float[Math.max(1, total)];
        int count = 0;
        int lead = -1;
        for (int bi = 0; bi < batches.size(); bi++) {
            Batch b = batches.get(bi);
            long[] cells = new long[b.size];
            for (int o = 0; o < b.cells.length; o++) {
                if (b.cells[o] != 0L) {
                    cells[b.slots[o]] = b.cells[o];
                }
            }
            for (int i = 0; i < b.size; i++) {
                if (i == b.lead) {
                    lead = count;
                    source[count] = bi;
                    index[count] = i;
                    cost[count] = b.cost[i];
                    count++;
                    continue;
                }
                int at = all.find(cells[i]);
                if (at >= 0) {
                    int held = all.slots[at];
                    if (b.cost[i] < cost[held]) {
                        source[held] = bi;
                        index[held] = i;
                        cost[held] = b.cost[i];
                    }
                    continue;
                }
                if (all.size * 2 >= all.cells.length) {
                    long[] oldCells = all.cells;
                    int[] oldSlots = all.slots;
                    all.cells = new long[oldCells.length * 2];
                    all.slots = new int[all.cells.length];
                    for (int o = 0; o < oldCells.length; o++) {
                        if (oldCells[o] != 0L) {
                            int to = -1 - all.find(oldCells[o]);
                            all.cells[to] = oldCells[o];
                            all.slots[to] = oldSlots[o];
                        }
                    }
                    at = all.find(cells[i]);
                }
                all.cells[-1 - at] = cells[i];
                all.slots[-1 - at] = count;
                all.size++;
                source[count] = bi;
                index[count] = i;
                cost[count] = b.cost[i];
                count++;
            }
        }
        boolean[] chosen = new boolean[count];
        if (count > cap) {
            long[] order = new long[count];
            for (int i = 0; i < count; i++) {
                order[i] = (long) Float.floatToIntBits(cost[i]) << 32 | i;
            }
            Arrays.parallelSort(order);
            int slots = Integer.highestOneBit(count) * 4;
            long[] groupKeys = new long[slots];
            int[] groupSizes = new int[slots];
            int[] rank = new int[count];
            int deepest = 0;
            for (int o = 0; o < count; o++) {
                int i = (int) order[o];
                long group = group(batches.get(source[i]).states[index[i]], tick);
                long h = group * 0x9E3779B97F4A7C15L;
                int at = (int) (h ^ h >>> 32) & slots - 1;
                while (groupSizes[at] != 0 && groupKeys[at] != group) {
                    at = at + 1 & slots - 1;
                }
                groupKeys[at] = group;
                rank[i] = groupSizes[at]++;
                deepest = Math.max(deepest, rank[i]);
            }
            int[] perRank = new int[deepest + 1];
            for (int i = 0; i < count; i++) {
                perRank[rank[i]]++;
            }
            int full = 0;
            int taken = 0;
            while (full <= deepest && taken + perRank[full] <= cap) {
                taken += perRank[full];
                full++;
            }
            for (int o = 0; o < count; o++) {
                int i = (int) order[o];
                if (rank[i] < full) {
                    chosen[i] = true;
                } else if (rank[i] == full && taken < cap) {
                    chosen[i] = true;
                    taken++;
                }
            }
        } else {
            Arrays.fill(chosen, true);
        }
        if (lead >= 0) {
            chosen[lead] = true;
        }
        int keep = 0;
        for (int i = 0; i < count; i++) {
            if (chosen[i]) {
                keep++;
            }
        }
        Layer out = new Layer();
        out.states = new FastPlayer[keep];
        out.cost = new float[keep];
        out.rate = new float[keep];
        out.parent = new int[keep];
        out.keys = new int[keep];
        out.yaws = new float[keep];
        for (int i = 0; i < count; i++) {
            if (!chosen[i]) {
                continue;
            }
            Batch b = batches.get(source[i]);
            int j = index[i];
            if (i == lead) {
                out.lead = out.size;
            }
            out.states[out.size] = b.states[j];
            out.cost[out.size] = b.cost[j];
            out.rate[out.size] = b.rate[j];
            out.parent[out.size] = b.parent[j];
            out.keys[out.size] = b.keys[j];
            out.yaws[out.size] = b.yaws[j];
            out.size++;
        }
        return out;
    }

    private Batch expand(Layer layer, int from, int to, int tick) {
        Batch out = new Batch();
        Movement189 movement = new Movement189(world);
        movement.world(at(tick));
        FastPlayer scratch = new FastPlayer();
        boolean jumping = (refKeys[tick] & FastMovement.JUMP) != 0;
        int[] options = jumping ? jumpKeys : plainKeys;
        double limit = config.radius * config.radius;
        boolean last = tick == n - 1;
        boolean open = !last && (marks[tick] & 2) == 0 && config.turns[0] == 0.0;
        for (int i = from; i < to; i++) {
            FastPlayer parent = layer.states[i];
            boolean calm = false;
            double driftX = Math.abs(parent.motionX) < 0.005D ? 0.0D : parent.motionX;
            double driftZ = Math.abs(parent.motionZ) < 0.005D ? 0.0D : parent.motionZ;
            float spent = layer.cost[i];
            float rate = layer.rate[i];
            int before = tick == 0 ? -1 : layer.keys == null ? -1 : layer.keys[i];
            for (int o = -1; o < options.length; o++) {
                int keys = o < 0 ? refKeys[tick] : options[o];
                boolean steer = (keys & STEER) != 0;
                int turns = o < 0 || !steer ? 1 : config.turns.length;
                boolean known = false;
                double pushX = 0.0;
                double pushZ = 0.0;
                double far = 0.0;
                for (int t = 0; t < turns; t++) {
                    float turn = !steer ? 0.0F : (o < 0 ? (float) wrap(refYaws[tick] - parent.yaw) : (float) config.turns[t]);
                    float yaw = !steer ? parent.yaw : (o < 0 ? refYaws[tick] : parent.yaw + turn);
                    if (known) {
                        double fx = parent.posX + driftX + pushX * turnCos[t] - pushZ * turnSin[t] - rx[tick];
                        double fz = parent.posZ + driftZ + pushX * turnSin[t] + pushZ * turnCos[t] - rz[tick];
                        if (fx * fx + fz * fz > far) {
                            continue;
                        }
                    }
                    scratch.copyFrom(parent);
                    scratch.yaw = yaw;
                    movement.tick(scratch, keys);
                    out.sims++;
                    if (o < 0) {
                        calm = open && (scratch.medium & SLOWING) == 0;
                    } else if (t == 0 && calm && !scratch.collidedHorizontally
                            && (!parent.onGround || (keys & FastMovement.SNEAK) == 0)) {
                        known = true;
                        pushX = scratch.posX - parent.posX - driftX;
                        pushZ = scratch.posZ - parent.posZ - driftZ;
                        double reach = config.radius + 1.0e-6 + 4.0e-4 * (Math.abs(pushX) + Math.abs(pushZ));
                        far = reach * reach;
                    }
                    float cost = spent + (float) step(turn, rate, config);
                    if (before >= 0) {
                        cost += (float) (config.keyCost * Integer.bitCount((keys ^ before) & HELD));
                    }
                    boolean leader = o < 0 && i == layer.lead;
                    if (last) {
                        if (goal.reached(scratch) && (out.goalParent < 0 || cost < out.goalCost)) {
                            out.goalParent = i;
                            out.goalKeys = keys;
                            out.goalYaw = yaw;
                            out.goalCost = cost;
                        }
                        continue;
                    }
                    if (!leader) {
                        if (mark(scratch) != marks[tick]) {
                            continue;
                        }
                        double dx = scratch.posX - rx[tick];
                        double dy = scratch.posY - ry[tick];
                        double dz = scratch.posZ - rz[tick];
                        if (dx * dx + dz * dz > limit || Math.abs(dy) > config.radius) {
                            continue;
                        }
                    }
                    int slot;
                    if (leader) {
                        slot = out.claim(0L);
                        out.lead = slot;
                    } else {
                        long cell = cell(scratch, steer ? turn : 0.0F, keys, tick);
                        int at = out.find(cell);
                        if (at >= 0) {
                            slot = out.slots[at];
                            if (cost >= out.cost[slot]) {
                                continue;
                            }
                        } else {
                            slot = out.claim(cell);
                        }
                    }
                    out.states[slot].copyFrom(scratch);
                    out.cost[slot] = cost;
                    out.rate[slot] = steer ? turn : 0.0F;
                    out.parent[slot] = i;
                    out.keys[slot] = keys;
                    out.yaws[slot] = yaw;
                }
            }
        }
        return out;
    }

    private long cell(FastPlayer p, float turn, int keys, int tick) {
        double size = config.radius / config.positionCells;
        long cx = (long) Math.floor((p.posX - rx[tick]) / size);
        long cy = (long) Math.floor((p.posY - ry[tick]) / size);
        long cz = (long) Math.floor((p.posZ - rz[tick]) / size);
        long vx = (long) Math.floor(p.motionX / config.velocityCell);
        long vy = (long) Math.floor(p.motionY / config.velocityCell);
        long vz = (long) Math.floor(p.motionZ / config.velocityCell);
        long facing = (long) Math.floor((wrap(p.yaw) + 180.0) / config.yawCell);
        long swing = turn > 0.25F ? 1 : (turn < -0.25F ? 2 : 0);
        long flags = (p.sprinting ? 1 : 0) | (p.prevSneak ? 2 : 0) | (p.prevMoveForward >= 0.8F ? 4 : 0)
                | (p.jumpTicks > 0 ? 8 : 0) | (p.sneaking ? 16 : 0) | swing << 5 | (long) (keys & HELD) << 7
                | (long) p.sprintingTicksLeft << 16;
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
        h = (h ^ h >>> 30) + facing;
        h *= 0x9E3779B97F4A7C15L;
        h = (h ^ h >>> 29) + flags;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return h == 0L ? 1L : h;
    }

    private long group(FastPlayer p, int tick) {
        double size = config.radius / config.groupCells;
        long cx = (long) Math.floor((p.posX - rx[tick]) / size);
        long cz = (long) Math.floor((p.posZ - rz[tick]) / size);
        long vx = (long) Math.floor((p.motionX - rvx[tick]) / config.groupVelocity);
        long vz = (long) Math.floor((p.motionZ - rvz[tick]) / config.groupVelocity);
        return (cx & 0xFFFFL) << 48 | (cz & 0xFFFFL) << 32 | (vx & 0xFFFFL) << 16 | (vz & 0xFFFFL);
    }

    private FastWorld at(int tick) {
        FastWorld[] worlds = config.worlds;
        if (worlds == null) {
            return world;
        }
        return worlds[Math.min(tick, worlds.length - 1)];
    }

    private static int mark(FastPlayer p) {
        return (p.onGround ? 1 : 0) | (p.collidedHorizontally ? 2 : 0) | (p.inWater ? 4 : 0)
                | ((p.medium & Movement189.MEDIUM_LADDER) != 0 ? 8 : 0);
    }

    private static double wrap(double yaw) {
        double v = yaw % 360.0;
        if (v >= 180.0) {
            v -= 360.0;
        }
        if (v < -180.0) {
            v += 360.0;
        }
        return v;
    }
}

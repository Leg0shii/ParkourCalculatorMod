package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.routesearch.RouteCost;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

public final class TickMap implements RouteCost {

    public interface Goal {
        boolean reached(FastPlayer p);
    }

    public static final class Config {
        public int headings = 16;
        public int maxEdgeTicks = 40;
        public int maxRunTicks = 10;
        public boolean airGraph = false;
        public boolean rollouts = true;
        public int rolloutHeadings = 8;
        public int maxNodes = 400_000;
        public double margin = 6.0;
        public double unknownPenalty = 12.0;
        public double runSpeed = 0.28;
        public int threads = Runtime.getRuntime().availableProcessors();
    }

    private static final int GROUND = 1;
    private static final int LADDER = 2;
    private static final int WATER = 3;
    private static final int AIR = 0;
    private static final int GOAL_NODE = 0;
    private static final int[] PATTERNS = {
            FastMovement.W | FastMovement.SPRINT,
            FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP,
            FastMovement.W | FastMovement.SNEAK,
            FastMovement.W | FastMovement.JUMP,
            0,
            FastMovement.JUMP,
            FastMovement.S,
            FastMovement.W | FastMovement.A | FastMovement.SPRINT | FastMovement.JUMP,
            FastMovement.W | FastMovement.D | FastMovement.SPRINT | FastMovement.JUMP,
            FastMovement.W | FastMovement.JUMP, FastMovement.W | FastMovement.JUMP,
            FastMovement.W | FastMovement.JUMP, FastMovement.W | FastMovement.JUMP,
            FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP, FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP,
            FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP, FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP
    };
    private static final float[] TURNS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 10, -10, 25, -25, 10, -10, 25, -25};

    private final FastWorld world;
    private final Goal goal;
    private final Config config;
    private final double bx0, by0, bz0, bx1, by1, bz1;
    private final LongIntMap nodeIds = new LongIntMap();
    private final List<FastPlayer> nodeStates = new ArrayList<FastPlayer>();
    private int[] edgeFrom = new int[1 << 16];
    private int[] edgeTo = new int[1 << 16];
    private short[] edgeCost = new short[1 << 16];
    private int edgeCount;
    private int[] value = new int[0];
    private final LongIntMap airValue = new LongIntMap();
    private long simTicks;

    public TickMap(FastWorld world, Goal goal, Config config, double[] start, double[] goalBox) {
        this.world = world;
        this.goal = goal;
        this.config = config;
        double m = config.margin;
        bx0 = Math.min(start[0], goalBox[0]) - m;
        bx1 = Math.max(start[0], goalBox[1]) + m;
        bz0 = Math.min(start[2], goalBox[2]) - m;
        bz1 = Math.max(start[2], goalBox[3]) + m;
        by0 = Math.min(start[1], goalBox[4]) - m;
        by1 = Math.max(start[1], goalBox[4]) + m;
        nodeIds.put(-1L, GOAL_NODE);
        nodeStates.add(null);
    }

    public long simTicks() {
        return simTicks;
    }

    public int nodes() {
        return nodeStates.size();
    }

    public int edges() {
        return edgeCount;
    }

    public int finiteNodes() {
        int c = 0;
        for (int v : value) if (v != Integer.MAX_VALUE) c++;
        return c;
    }

    public String summary() {
        int[] total = new int[4], fin = new int[4], min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        for (int i = 1; i < nodeStates.size(); i++) {
            int k = contact(nodeStates.get(i));
            total[k]++;
            if (value[i] != Integer.MAX_VALUE) {
                fin[k]++;
                min[k] = Math.min(min[k], value[i]);
            }
        }
        int[] outDeg = new int[nodeStates.size()];
        for (int e = 0; e < edgeCount; e++) outDeg[edgeFrom[e]]++;
        int[] zero = new int[4];
        for (int i = 1; i < nodeStates.size(); i++) if (outDeg[i] == 0) zero[contact(nodeStates.get(i))]++;
        StringBuilder sb = new StringBuilder("noOut " + Arrays.toString(zero) + " ");
        String[] names = {"air", "ground", "ladder", "water"};
        for (int k = 0; k < 4; k++) sb.append(names[k]).append(' ').append(fin[k]).append('/').append(total[k]).append(" min ").append(min[k] == Integer.MAX_VALUE ? "-" : String.valueOf(min[k])).append("  ");
        return sb.toString();
    }

    public int airCells() {
        return airValue.size();
    }

    public int valueAt(FastPlayer p) {
        int id = nodeIds.get(nodeKey(p));
        return id < 0 ? -1 : value[id];
    }

    public void build(FastPlayer start) throws Exception {
        enumerateStances();
        if (config.airGraph) addNode(start);
        ExecutorService pool = Executors.newFixedThreadPool(config.threads, r -> {
            Thread t = new Thread(r, "tickmap");
            t.setDaemon(true);
            return t;
        });
        try {
            int done = 1;
            while (done < nodeStates.size() && nodeStates.size() < config.maxNodes) {
                final int from = done;
                final int to = Math.min(nodeStates.size(), from + 4096);
                final List<int[]>[] found = expand(pool, from, to);
                for (int i = 0; i < to - from; i++) {
                    for (int[] e : found[i]) addEdge(e[0], e[1], e[2]);
                }
                done = to;
            }
            solve();
            fillAir(pool);
        } finally {
            pool.shutdownNow();
        }
    }

    @SuppressWarnings("unchecked")
    private List<int[]>[] expand(ExecutorService pool, final int from, final int to) throws Exception {
        final List<int[]>[] out = new List[to - from];
        final List<FastPlayer>[] arrivals = new List[to - from];
        final AtomicInteger cursor = new AtomicInteger(from);
        final long[] ticks = new long[config.threads];
        List<Callable<Void>> tasks = new ArrayList<Callable<Void>>();
        for (int w = 0; w < config.threads; w++) {
            final int worker = w;
            tasks.add(() -> {
                Movement189 model = new Movement189(world);
                FastPlayer p = new FastPlayer();
                for (int i = cursor.getAndIncrement(); i < to; i = cursor.getAndIncrement()) {
                    List<FastPlayer> arr = new ArrayList<FastPlayer>();
                    LongIntMap seen = new LongIntMap();
                    List<int[]> edges = new ArrayList<int[]>();
                    FastPlayer base = nodeStates.get(i);
                    for (int pi = 0; pi < PATTERNS.length; pi++) {
                        int pattern = PATTERNS[pi];
                        float turn = Boolean.getBoolean("pkc.tickmap.noTurns") ? 0f : TURNS[pi];
                        if (pi >= 9 && turn == 0f) continue;
                        for (int h = 0; h < config.headings; h++) {
                            float yaw = (float) (h * 360.0 / config.headings);
                            p.copyFrom(base);
                            p.yaw = yaw;
                            p.jumpTicks = 0;
                            int startKind = contact(base);
                            boolean jumps = (pattern & FastMovement.JUMP) != 0 && startKind == GROUND;
                            boolean airborne = false;
                            if (startKind == AIR && pi >= 9) continue;
                            int limit = startKind == AIR ? 1 : config.maxEdgeTicks;
                            for (int t = 1; t <= limit; t++) {
                                if (t > 1) p.yaw += turn;
                                model.tick(p, pattern);
                                ticks[worker]++;
                                if (goal.reached(p)) {
                                    edges.add(new int[]{i, GOAL_NODE, t});
                                    break;
                                }
                                if (!inside(p)) break;
                                int kind = contact(p);
                                if (kind == AIR && !(config.airGraph && (startKind == AIR || !airborne))) {
                                    airborne = true;
                                    continue;
                                }
                                if (kind == AIR) airborne = true;
                                long key = nodeKey(p);
                                int known = nodeIds.get(key);
                                if (known >= 0) {
                                    edges.add(new int[]{i, known, t});
                                } else {
                                    int local = seen.get(key);
                                    if (local < 0) {
                                        arr.add(p.copy());
                                        local = arr.size();
                                        seen.put(key, local);
                                    }
                                    edges.add(new int[]{i, -local, t});
                                }
                                if (kind == AIR || jumps || (airborne && kind == GROUND)) break;
                                if (!airborne && t >= config.maxRunTicks) break;
                            }
                        }
                    }
                    LongIntMap best = new LongIntMap();
                    List<int[]> unique = new ArrayList<int[]>();
                    for (int[] e : edges) {
                        long k = ((long) e[1] << 32) ^ (e[1] < 0 ? 0x7fffffffL : 0);
                        int at = best.get(k);
                        if (at < 0) {
                            best.put(k, unique.size());
                            unique.add(e);
                        } else if (e[2] < unique.get(at)[2]) {
                            unique.set(at, e);
                        }
                    }
                    out[i - from] = unique;
                    arrivals[i - from] = arr;
                }
                return null;
            });
        }
        for (Future<Void> f : pool.invokeAll(tasks)) f.get();
        for (long t : ticks) simTicks += t;
        for (int i = 0; i < to - from; i++) {
            List<FastPlayer> arr = arrivals[i];
            for (int[] e : out[i]) {
                if (e[1] < 0) e[1] = addNode(arr.get(-e[1] - 1));
            }
        }
        return out;
    }

    private void enumerateStances() {
        Movement189 model = new Movement189(world);
        FastPlayer p = new FastPlayer();
        int x0 = (int) Math.floor(bx0), x1 = (int) Math.floor(bx1);
        int y0 = (int) Math.floor(by0), y1 = (int) Math.floor(by1);
        int z0 = (int) Math.floor(bz0), z1 = (int) Math.floor(bz1);
        double[] tops = new double[16];
        for (int bx = x0; bx <= x1; bx++) {
            for (int bz = z0; bz <= z1; bz++) {
                for (int by = y0; by <= y1; by++) {
                    BlockKind k = world.at(bx, by, bz);
                    int n = 0;
                    for (int b = 0; b < k.boxCount && n < tops.length; b++) tops[n++] = by + k.boxes[b * 6 + 4];
                    boolean fluid = k.has(BlockKind.LADDER) || k.has(BlockKind.WATER);
                    for (int qx = 0; qx < 4; qx++) {
                        for (int qz = 0; qz < 4; qz++) {
                            double px = bx + (qx + 0.5) / 4.0;
                            double pz = bz + (qz + 0.5) / 4.0;
                            for (int t = 0; t < n; t++) settle(model, p, px, tops[t], pz, GROUND);
                            if (fluid) {
                                for (int qy = 0; qy < 4; qy++) settle(model, p, px, by + qy / 4.0, pz, -1);
                            }
                        }
                    }
                }
            }
        }
    }

    private void settle(Movement189 model, FastPlayer p, double x, double y, double z, int want) {
        model.reset(p, x, y, z, 0, -0.0784000015258789, 0, 0f);
        if (collides(p)) return;
        FastPlayer probe = p.copy();
        model.tick(probe, 0);
        int kind = contact(probe);
        if (want == GROUND) {
            if (kind != GROUND || Math.abs(probe.posY - y) > 1.0e-7) return;
        } else if (kind != LADDER && kind != WATER) {
            return;
        }
        if (!inside(probe)) return;
        probe.motionX = 0;
        probe.motionZ = 0;
        addNode(probe);
    }

    private boolean collides(FastPlayer p) {
        int ax = (int) Math.floor(p.minX), bx = (int) Math.floor(p.maxX - 1.0e-9);
        int ay = (int) Math.floor(p.minY), by = (int) Math.floor(p.maxY - 1.0e-9);
        int az = (int) Math.floor(p.minZ), bz = (int) Math.floor(p.maxZ - 1.0e-9);
        for (int x = ax; x <= bx; x++) {
            for (int y = ay - 1; y <= by; y++) {
                for (int z = az; z <= bz; z++) {
                    BlockKind k = world.at(x, y, z);
                    for (int b = 0; b < k.boxCount; b++) {
                        double cx0 = x + k.boxes[b * 6], cy0 = y + k.boxes[b * 6 + 1], cz0 = z + k.boxes[b * 6 + 2];
                        double cx1 = x + k.boxes[b * 6 + 3], cy1 = y + k.boxes[b * 6 + 4], cz1 = z + k.boxes[b * 6 + 5];
                        if (cx1 > p.minX && cx0 < p.maxX && cy1 > p.minY + 1.0e-7 && cy0 < p.maxY && cz1 > p.minZ && cz0 < p.maxZ) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean inside(FastPlayer p) {
        return p.posX >= bx0 && p.posX <= bx1 && p.posZ >= bz0 && p.posZ <= bz1 && p.posY >= by0 && p.posY <= by1;
    }

    private int addNode(FastPlayer p) {
        long key = nodeKey(p);
        int id = nodeIds.get(key);
        if (id >= 0) return id;
        if (nodeStates.size() >= config.maxNodes) return -2;
        id = nodeStates.size();
        nodeIds.put(key, id);
        FastPlayer s = p.copy();
        nodeStates.add(s);
        if (goal.reached(s)) addEdge(id, GOAL_NODE, 0);
        return id;
    }

    private void addEdge(int from, int to, int cost) {
        if (to < 0) return;
        if (edgeCount == edgeFrom.length) {
            edgeFrom = Arrays.copyOf(edgeFrom, edgeCount * 2);
            edgeTo = Arrays.copyOf(edgeTo, edgeCount * 2);
            edgeCost = Arrays.copyOf(edgeCost, edgeCount * 2);
        }
        edgeFrom[edgeCount] = from;
        edgeTo[edgeCount] = to;
        edgeCost[edgeCount] = (short) cost;
        edgeCount++;
    }

    private void solve() {
        int n = nodeStates.size();
        int[] start = new int[n + 1];
        for (int e = 0; e < edgeCount; e++) start[edgeTo[e] + 1]++;
        for (int i = 0; i < n; i++) start[i + 1] += start[i];
        int[] rev = new int[edgeCount];
        int[] fill = Arrays.copyOf(start, n);
        for (int e = 0; e < edgeCount; e++) rev[fill[edgeTo[e]]++] = e;
        value = new int[n];
        Arrays.fill(value, Integer.MAX_VALUE);
        value[GOAL_NODE] = 0;
        int maxCost = config.maxEdgeTicks + 1;
        IntQueue[] ring = new IntQueue[maxCost + 1];
        for (int i = 0; i <= maxCost; i++) ring[i] = new IntQueue();
        ring[0].add(GOAL_NODE);
        int pending = 1;
        for (int d = 0; pending > 0; d++) {
            IntQueue q = ring[d % (maxCost + 1)];
            while (q.size > 0) {
                int c = q.poll();
                pending--;
                if (value[c] != d) continue;
                for (int k = start[c]; k < start[c + 1]; k++) {
                    int e = rev[k];
                    int f = edgeFrom[e];
                    int nd = d + edgeCost[e];
                    if (nd < value[f]) {
                        value[f] = nd;
                        ring[nd % (maxCost + 1)].add(f);
                        pending++;
                    }
                }
            }
        }
    }

    private void fillAir(ExecutorService pool) throws Exception {
        final int n = nodeStates.size();
        final AtomicInteger cursor = new AtomicInteger(1);
        final List<LongIntMap> locals = new ArrayList<LongIntMap>();
        List<Callable<Void>> tasks = new ArrayList<Callable<Void>>();
        for (int w = 0; w < config.threads; w++) {
            final LongIntMap local = new LongIntMap();
            locals.add(local);
            tasks.add(() -> {
                Movement189 model = new Movement189(world);
                FastPlayer p = new FastPlayer();
                long[] keys = new long[config.maxEdgeTicks + 1];
                int[] at = new int[config.maxEdgeTicks + 1];
                for (int i = cursor.getAndIncrement(); i < n; i = cursor.getAndIncrement()) {
                    if (value[i] == Integer.MAX_VALUE) continue;
                    FastPlayer base = nodeStates.get(i);
                    for (int pi = 0; pi < PATTERNS.length; pi++) {
                        int pattern = PATTERNS[pi];
                        float turn = Boolean.getBoolean("pkc.tickmap.noTurns") ? 0f : TURNS[pi];
                        if (pi >= 9 && turn == 0f) continue;
                        for (int h = 0; h < config.headings; h++) {
                            p.copyFrom(base);
                            p.yaw = (float) (h * 360.0 / config.headings);
                            p.jumpTicks = 0;
                            int startKind = contact(base);
                            int count = 0;
                            int total = -1;
                            boolean airborne = false;
                            for (int t = 1; t <= config.maxEdgeTicks; t++) {
                                if (t > 1) p.yaw += turn;
                                model.tick(p, pattern);
                                if (goal.reached(p)) {
                                    total = t;
                                    break;
                                }
                                if (!inside(p)) break;
                                int kind = contact(p);
                                if (kind == AIR) {
                                    keys[count] = airKey(p);
                                    at[count++] = t;
                                    airborne = true;
                                    continue;
                                }
                                if (!airborne && kind == startKind) continue;
                                int id = nodeIds.get(nodeKey(p));
                                if (id >= 0 && value[id] != Integer.MAX_VALUE) total = t + value[id];
                                break;
                            }
                            if (total < 0) continue;
                            for (int k = 0; k < count; k++) {
                                int rest = total - at[k];
                                int old = local.get(keys[k]);
                                if (old < 0 || rest < old) local.put(keys[k], rest);
                            }
                        }
                    }
                }
                return null;
            });
        }
        for (Future<Void> f : pool.invokeAll(tasks)) f.get();
        for (LongIntMap local : locals) {
            for (int s = 0; s < local.capacity(); s++) {
                if (!local.usedAt(s)) continue;
                long k = local.keyAt(s);
                int v = local.valueAt(s);
                int old = airValue.get(k);
                if (old < 0 || v < old) airValue.put(k, v);
            }
        }
    }

    @Override
    public double ticksToGoal(RouteProbe probe) {
        double x = probe.position.x, y = probe.position.y, z = probe.position.z;
        double vx = probe.velocity.x, vy = probe.velocity.y, vz = probe.velocity.z;
        int kind;
        if (probe.medium == Medium.LADDER) kind = LADDER;
        else if (probe.medium == Medium.WATER) kind = WATER;
        else if (probe.onGround) kind = GROUND;
        else kind = AIR;
        if (kind == AIR) {
            int node = nodeIds.get(nodeKey(AIR, x, y, z, vx, vy, vz));
            if (node >= 0 && value[node] != Integer.MAX_VALUE) return value[node];
            int v = airValue.get(airKey(x, y, z, vx, vy, vz));
            if (v >= 0) return v;
            return config.rollouts ? rollout(probe) : Double.NaN;
        }
        int id = nodeIds.get(nodeKey(kind, x, y, z, vx, vz));
        if (id >= 0 && value[id] != Integer.MAX_VALUE) return value[id];
        int still = nodeIds.get(nodeKey(kind, x, y, z, 0, 0));
        if (still >= 0 && value[still] != Integer.MAX_VALUE) return value[still] + 2;
        return Double.NaN;
    }

    private final ThreadLocal<Movement189> rolloutModel = new ThreadLocal<Movement189>();
    private final java.util.concurrent.ConcurrentHashMap<Long, Integer> rolloutCache = new java.util.concurrent.ConcurrentHashMap<Long, Integer>();

    private double rollout(RouteProbe probe) {
        long key = mix(mix(mix(mix(mix(mix(Double.doubleToLongBits(Math.floor(probe.position.x * 16)))
                ^ Double.doubleToLongBits(Math.floor(probe.position.y * 16)))
                ^ Double.doubleToLongBits(Math.floor(probe.position.z * 16)))
                ^ Double.doubleToLongBits(Math.floor(probe.velocity.x * 32)))
                ^ Double.doubleToLongBits(Math.floor(probe.velocity.y * 32)))
                ^ Double.doubleToLongBits(Math.floor(probe.velocity.z * 32))) ^ (probe.sprinting ? 1 : 0);
        Integer cached = rolloutCache.get(key);
        if (cached != null) return cached < 0 ? Double.NaN : cached;
        Movement189 model = rolloutModel.get();
        if (model == null) {
            model = new Movement189(world);
            rolloutModel.set(model);
        }
        FastPlayer base = new FastPlayer();
        model.setPosition(base, probe.position.x, probe.position.y, probe.position.z);
        base.motionX = probe.velocity.x;
        base.motionY = probe.velocity.y;
        base.motionZ = probe.velocity.z;
        base.sprinting = probe.sprinting;
        base.jumpMovementFactor = probe.sprinting ? 0.026F : 0.02F;
        base.prevMoveForward = probe.sprinting ? 1.0F : 0.0F;
        FastPlayer p = new FastPlayer();
        int best = Integer.MAX_VALUE;
        for (int h = 0; h <= config.rolloutHeadings; h++) {
            p.copyFrom(base);
            p.yaw = (float) (h * 360.0 / config.rolloutHeadings);
            int keys = h == config.rolloutHeadings ? 0 : FastMovement.W | FastMovement.SPRINT;
            for (int t = 1; t <= config.maxEdgeTicks && t < best; t++) {
                model.tick(p, keys);
                if (goal.reached(p)) {
                    best = Math.min(best, t);
                    break;
                }
                if (!inside(p)) break;
                if (contact(p) == AIR) continue;
                int id = nodeIds.get(nodeKey(p));
                if (id < 0) id = nodeIds.get(nodeKey(contact(p), p.posX, p.posY, p.posZ, 0, 0, 0));
                if (id >= 0 && value[id] != Integer.MAX_VALUE) best = Math.min(best, t + value[id]);
                break;
            }
        }
        int out = best == Integer.MAX_VALUE ? -1 : best;
        if (rolloutCache.size() < 4_000_000) rolloutCache.put(key, out);
        return out < 0 ? Double.NaN : out;
    }

    private static int contact(FastPlayer p) {
        if ((p.medium & Movement189.MEDIUM_LADDER) != 0) return LADDER;
        if (p.inWater) return WATER;
        if (p.onGround) return GROUND;
        return AIR;
    }

    private long nodeKey(FastPlayer p) {
        return nodeKey(contact(p), p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ);
    }

    private long nodeKey(int kind, double x, double y, double z, double vx, double vz) {
        return nodeKey(kind, x, y, z, vx, 0, vz);
    }

    private long nodeKey(int kind, double x, double y, double z, double vx, double vy, double vz) {
        int vyClass = kind != AIR ? 0 : vy > 0.2 ? 0 : vy > 0.0 ? 1 : vy > -0.2 ? 2 : 3;
        long qx = (long) Math.floor(x * 4);
        long qz = (long) Math.floor(z * 4);
        long qy = kind == GROUND ? (long) Math.floor(y * 16 + 1.0e-4) : (long) Math.floor(y * 4);
        int dir = direction(vx, vz, kind == AIR ? 0.1 : config.runSpeed * 0.5);
        return mix(mix(mix(mix(qx) ^ qy) ^ qz) ^ (kind | dir << 2 | vyClass << 6));
    }

    private long airKey(FastPlayer p) {
        return airKey(p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ);
    }

    private long airKey(double x, double y, double z, double vx, double vy, double vz) {
        long qx = (long) Math.floor(x * 4);
        long qz = (long) Math.floor(z * 4);
        long qy = (long) Math.floor(y * 4);
        int vyc = vy > 0.2 ? 0 : vy > 0.0 ? 1 : vy > -0.2 ? 2 : 3;
        int dir = direction(vx, vz, 0.1);
        return mix(mix(mix(mix(qx) ^ qy) ^ qz) ^ (7 | vyc << 3 | dir << 5)) ^ 0x5bd1e995L;
    }

    private static int direction(double vx, double vz, double threshold) {
        double s = Math.sqrt(vx * vx + vz * vz);
        if (s < threshold) return 0;
        double a = StrictMath.atan2(vz, vx);
        int k = (int) Math.floor((a + Math.PI + Math.PI / 8) / (Math.PI / 4)) & 7;
        return 1 + k;
    }

    private static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        return h;
    }

    static final class IntQueue {
        int[] data = new int[16];
        int head;
        int size;

        void add(int v) {
            if (head + size == data.length) {
                if (head > 0) {
                    System.arraycopy(data, head, data, 0, size);
                    head = 0;
                }
                if (size == data.length) data = Arrays.copyOf(data, data.length * 2);
            }
            data[head + size] = v;
            size++;
        }

        int poll() {
            int v = data[head++];
            size--;
            if (size == 0) head = 0;
            return v;
        }
    }

    static final class LongIntMap {
        private long[] keys = new long[1 << 10];
        private int[] values = new int[1 << 10];
        private boolean[] used = new boolean[1 << 10];
        private int size;

        int get(long k) {
            int mask = used.length - 1;
            int i = (int) mix(k) & mask;
            while (used[i]) {
                if (keys[i] == k) return values[i];
                i = (i + 1) & mask;
            }
            return -1;
        }

        void put(long k, int v) {
            if ((size + 1) * 2 > used.length) grow();
            int mask = used.length - 1;
            int i = (int) mix(k) & mask;
            while (used[i]) {
                if (keys[i] == k) {
                    values[i] = v;
                    return;
                }
                i = (i + 1) & mask;
            }
            used[i] = true;
            keys[i] = k;
            values[i] = v;
            size++;
        }

        int size() {
            return size;
        }

        int capacity() {
            return used.length;
        }

        boolean usedAt(int s) {
            return used[s];
        }

        long keyAt(int s) {
            return keys[s];
        }

        int valueAt(int s) {
            return values[s];
        }

        private void grow() {
            long[] ok = keys;
            int[] ov = values;
            boolean[] ou = used;
            keys = new long[ok.length * 2];
            values = new int[ok.length * 2];
            used = new boolean[ok.length * 2];
            size = 0;
            for (int i = 0; i < ou.length; i++) {
                if (ou[i]) put(ok[i], ov[i]);
            }
        }
    }
}

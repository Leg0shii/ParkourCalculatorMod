package de.legoshi.parkourcalc.core.fastsim;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

public final class SpliceSearch {

    private static final int W = FastMovement.W;
    private static final int A = FastMovement.A;
    private static final int D = FastMovement.D;
    private static final int JUMP = FastMovement.JUMP;
    private static final int SPRINT = FastMovement.SPRINT;
    private static final float[] TURNS = {0f, 15f, -15f, 45f, -45f};
    private static final float REF_TURN = 7f;
    private static final double SYNC = 1.0e-4;

    public interface Landing {
        LandRepair.Config config(long budgetNanos);
    }

    public static final class Config {
        public int beam = 300;
        public int depth = 18;
        public int deepDepth = 64;
        public int stride = 2;
        public int ahead = 2;
        public double lead = 0.0;
        public double reachPos = 0.15;
        public double reachSpeed = 0.04;
        public int tries = 4;
        public int pool = 48;
        public long tryNanos = 500_000_000L;
        public long tryReplays = 4000L;
        public long budgetNanos = 10_000_000_000L;
        public int threads = 2;
        public int passes = 64;
        public int levels = 3;
        public int chains = 2;
        public int quickBeam = 120;
        public int quickStride = 3;
        public int leadAhead = 5;
        public double leadBonus = 0.25;
        public double leadSpeed = 4.0;
        public double fieldShare = 0.0;
        public double fieldSpeed = 0.0;
        public double routeShare = 0.4;
        public double routePace = 0.3;
        public double routeHeight = 0.5;
        public WaveSearch.Rank rank;
        public int deepStride = 0;
        public int[] order;
        public int target = 0;
        public long maxSims = 0L;
        public long[] spent;
        public int maxGains = 0;
        public boolean remember = true;
        public java.util.function.BiConsumer<int[], float[]> onBest;
        public BooleanSupplier cancelled;
    }

    public static final class Result {
        public boolean improved;
        public int[] keys;
        public float[] yaws;
        public long sims;
        public long landTicks;
        public long nanos;
        public long cpuNanos;
        public int skipped;
        public int wasted;
        public final List<String> passes = new ArrayList<String>();

        public String trail() {
            StringBuilder sb = new StringBuilder();
            for (String p : passes) {
                sb.append(sb.length() == 0 ? "" : " | ").append(p);
            }
            return sb.toString();
        }
    }

    private static final class Found {
        int from;
        int[] keys;
        float[] yaws;
        String how;
    }

    private static final class Join {
        int layer;
        int node;
        int at;
        int length;
        double apart;
    }

    private static final class Work {
        final ArrayList<FastPlayer> spare = new ArrayList<FastPlayer>();
        final long[] cells = new long[1 << 18];
        final int[] marks = new int[1 << 18];
        int stamp;
        Kids kids;

        Kids kids(int size, boolean ranked, boolean routed) {
            if (kids == null || kids.parent.length < size) {
                kids = new Kids(size, ranked, routed);
            }
            kids.count = 0;
            kids.most = size;
            return kids;
        }

        FastPlayer copy(FastPlayer from) {
            int n = spare.size();
            FastPlayer p = n == 0 ? new FastPlayer() : spare.remove(n - 1);
            p.copyFrom(from);
            return p;
        }

        void fresh() {
            stamp++;
            if (stamp == Integer.MAX_VALUE) {
                Arrays.fill(marks, 0);
                stamp = 1;
            }
        }

        boolean add(long cell) {
            long h = cell * 0x9E3779B97F4A7C15L;
            int i = (int) (h >>> 46);
            while (marks[i] == stamp) {
                if (cells[i] == cell) {
                    return false;
                }
                i = (i + 1) & (cells.length - 1);
            }
            marks[i] = stamp;
            cells[i] = cell;
            return true;
        }
    }

    private static final class Layer {
        FastPlayer[] states;
        int[] parent;
        int[] key;
        float[] yaw;
        int size;
    }

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal goal;
    private final Landing landing;
    private final Config config;
    private final AtomicLong sims = new AtomicLong();
    private final AtomicLong landTicks = new AtomicLong();
    private final AtomicLong cpu = new AtomicLong();
    private final AtomicInteger joins = new AtomicInteger();
    private final AtomicInteger landings = new AtomicInteger();
    private long end;
    private int beam;
    private int stride;
    private int ahead;
    private int tries;
    private double reachPos;
    private double reachSpeed;
    private long tryNanos;
    private int depth;
    private double lead;
    private double flatSpeed;
    private double fieldPart;
    private double routePart;

    private SpliceSearch(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, Landing landing,
                         Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.landing = landing;
        this.config = config;
    }

    public static Result improve(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws,
                                 WaveSearch.Goal goal, Landing landing, Config config) throws Exception {
        SpliceSearch search = new SpliceSearch(world, worlds, origin, goal, landing, config);
        long began = System.nanoTime();
        search.end = began + config.budgetNanos;
        int[] order = config.order != null ? config.order : (config.quickBeam > 0 ? new int[]{3, 0, 1, 2} : new int[]{0, 1, 2});
        Result plain = search.run(keys, yaws, order, "plain first");
        Result out = plain;
        if (config.chains > 1 && config.levels > 2 && plain.improved && !search.stopped()) {
            Result led = search.run(keys, yaws, new int[]{2, 0, 1}, "lead first");
            if (led.keys.length < plain.keys.length) {
                led.passes.addAll(0, plain.passes);
                out = led;
            } else {
                plain.passes.addAll(led.passes);
            }
        }
        out.sims = search.sims.get();
        out.landTicks = search.landTicks.get();
        out.nanos = System.nanoTime() - began;
        out.cpuNanos = search.cpu.get();
        return out;
    }

    private boolean stopped() {
        return System.nanoTime() > end || config.cancelled != null && config.cancelled.getAsBoolean();
    }

    private Result run(int[] startKeys, float[] startYaws, int[] order, String name) throws Exception {
        Result result = new Result();
        long began = System.nanoTime();
        int[] keys = startKeys.clone();
        float[] yaws = startYaws.clone();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, config.threads));
        try {
            int step = 0;
            int deepMisses = 0;
            int gains = 0;
            final HashSet<Integer> failed = new HashSet<Integer>();
            for (int pass = 0; pass < config.passes && !stopped() && keys.length > config.target
                    && (config.maxSims <= 0L || sims.get() + landTicks.get() < config.maxSims); pass++) {
                int level = order[step];
                beam = level == 3 ? config.quickBeam : config.beam;
                stride = Math.max(1, level == 3 ? config.quickStride
                        : (config.deepStride > 0 && (level == 1 || level == 2 || level == 4) ? config.deepStride : config.stride));
                ahead = level == 2 || level == 3 ? config.leadAhead : config.ahead;
                lead = level == 2 || level == 3 ? config.leadBonus : config.lead;
                tries = config.tries;
                reachPos = config.reachPos;
                reachSpeed = config.reachSpeed;
                tryNanos = config.tryNanos;
                depth = level == 0 || level == 3 ? config.depth : config.deepDepth;
                flatSpeed = level == 2 ? config.leadSpeed : 4.0;
                fieldPart = config.rank != null && level != 0 && level != 3 ? config.fieldShare : 0.0;
                routePart = level == 4 ? config.routeShare : 0.0;
                if (level == 4) {
                    fieldPart *= 0.5;
                }
                long passBegan = System.nanoTime();
                long simsBefore = sims.get();
                long landBefore = landTicks.get();
                long cpuBefore = cpu.get();
                int joinsBefore = joins.get();
                int landingsBefore = landings.get();
                final int n = keys.length;
                final FastPlayer[] ref = trace(keys, yaws);
                if (ref == null) {
                    result.passes.add("incumbent does not land");
                    break;
                }
                final int[] passKeys = keys;
                final float[] passYaws = yaws;
                final List<Integer> windows = new ArrayList<Integer>();
                boolean deep = level == 1 || level == 2 || level == 4;
                int shift = deep && level != 4 && config.deepStride > 1 && deepMisses % 2 == 1 ? stride / 2 : 0;
                for (int a = shift; a + 2 < n; a += stride) {
                    windows.add(a);
                }
                final AtomicInteger cursor = new AtomicInteger();
                final Found[] found = new Found[windows.size()];
                final boolean[] ran = new boolean[windows.size()];
                final int levelKey = level << 16;
                int known = 0;
                if (config.remember) {
                    for (int w = windows.size() - 1; w >= 0; w--) {
                        if (failed.contains(levelKey | windows.get(w))) {
                            windows.remove(w);
                            known++;
                        }
                    }
                }
                List<Future<?>> running = new ArrayList<Future<?>>();
                for (int t = 0; t < Math.max(1, config.threads); t++) {
                    running.add(pool.submit(new Runnable() {
                        @Override
                        public void run() {
                            ThreadMXBean bean = ManagementFactory.getThreadMXBean();
                            long c0 = bean.getCurrentThreadCpuTime();
                            Movement189 movement = Movement189.on(world);
                            Work work = new Work();
                            for (int w = cursor.getAndIncrement(); w < windows.size(); w = cursor.getAndIncrement()) {
                                if (stopped()) {
                                    break;
                                }
                                found[w] = window(movement, work, ref, passKeys, passYaws, windows.get(w));
                                ran[w] = !stopped();
                            }
                            cpu.addAndGet(bean.getCurrentThreadCpuTime() - c0);
                        }
                    }));
                }
                for (Future<?> f : running) {
                    f.get();
                }
                Found best = null;
                for (Found f : found) {
                    if (f != null && f.keys.length < n && (best == null || f.keys.length < best.keys.length)) {
                        best = f;
                    }
                }
                result.skipped += known;
                result.passes.add(String.format(Locale.ROOT,
                        "%s pass %d level %d: %d to %d%s, wall %.2fs, cpu %.2fs, beam sims %d, lander ticks %d, joins %d, landings %d, known %d",
                        name, pass + 1, level, n, best == null ? n : best.keys.length, best == null ? "" : " (window " + best.from + ", " + best.how + ")",
                        (System.nanoTime() - passBegan) / 1e9, (cpu.get() - cpuBefore) / 1e9, sims.get() - simsBefore,
                        landTicks.get() - landBefore, joins.get() - joinsBefore, landings.get() - landingsBefore, known));
                for (int w = 0; w < windows.size(); w++) {
                    if (ran[w] && found[w] == null) {
                        failed.add(levelKey | windows.get(w));
                    }
                }
                if (best != null) {
                    java.util.Iterator<Integer> it = failed.iterator();
                    while (it.hasNext()) {
                        int key = it.next();
                        int lv = key >>> 16;
                        int reach = (lv == 0 || lv == 3 ? config.depth : config.deepDepth)
                                + Math.max((lv == 2 ? config.leadAhead : config.ahead) + 1, 4) + 1;
                        if ((key & 0xFFFF) + reach > best.from) {
                            it.remove();
                        }
                    }
                }
                if (best == null) {
                    if (deep) {
                        deepMisses++;
                    }
                    step++;
                    if (step >= order.length || order[step] != 3 && order[step] >= config.levels) {
                        break;
                    }
                    continue;
                }
                step = 0;
                deepMisses = 0;
                keys = best.keys;
                yaws = best.yaws;
                result.improved = true;
                if (config.spent != null) {
                    config.spent[0] = sims.get() + landTicks.get();
                }
                if (config.onBest != null) {
                    config.onBest.accept(keys, yaws);
                }
                gains++;
                if (config.maxGains > 0 && gains >= config.maxGains) {
                    break;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        result.keys = keys;
        result.yaws = yaws;
        result.sims = sims.get();
        result.landTicks = landTicks.get();
        result.nanos = System.nanoTime() - began;
        result.cpuNanos = cpu.get();
        return result;
    }

    private FastPlayer[] trace(int[] keys, float[] yaws) {
        int n = keys.length;
        FastPlayer[] out = new FastPlayer[n + 1];
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        out[0] = p.copy();
        boolean landed = false;
        for (int i = 0; i < n; i++) {
            p.yaw = yaws[i];
            movement.world(WaveYaw.at(world, worlds, i));
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
            landed = goal.reached(p);
        }
        return landed ? out : null;
    }

    private static final class Kids {
        final FastPlayer[] states;
        final int[] parent;
        final int[] key;
        final float[] yaw;
        final double[] full;
        final double[] flat;
        final double[] prog;
        final double[] route;
        int count;
        int most;

        Kids(int size, boolean ranked, boolean routed) {
            states = new FastPlayer[size];
            parent = new int[size];
            key = new int[size];
            yaw = new float[size];
            full = new double[size];
            flat = new double[size];
            prog = ranked ? new double[size] : null;
            route = routed ? new double[size] : null;
        }
    }

    private Found window(Movement189 movement, Work work, FastPlayer[] ref, int[] keys, float[] yaws, int a) {
        int n = keys.length;
        int depth = Math.min(this.depth, n - a - 1);
        if (depth < 1) {
            return null;
        }
        List<Layer> layers = new ArrayList<Layer>();
        Layer first = new Layer();
        first.states = new FastPlayer[]{ref[a]};
        first.parent = new int[]{-1};
        first.key = new int[]{0};
        first.yaw = new float[]{0f};
        first.size = 1;
        layers.add(first);
        List<Join> pool = new ArrayList<Join>();
        for (int t = 1; t <= depth && !stopped(); t++) {
            Layer from = layers.get(t - 1);
            int cap = from.size * (routePart > 0.0 ? 125 : 80);
            Kids kids = work.kids(Math.min(cap, 1 << 16), fieldPart > 0.0, routePart > 0.0);
            work.fresh();
            movement.world(WaveYaw.at(world, worlds, a + t - 1));
            Found reached = expand(movement, work, ref, keys, yaws, a, layers, kids, pool);
            if (reached != null) {
                return reached;
            }
            Layer next = select(kids.states, kids.parent, kids.key, kids.yaw, kids.full, kids.flat, kids.prog, kids.route, kids.count,
                    pool, t, work);
            if (t > 1) {
                for (int i = 0; i < from.size; i++) {
                    work.spare.add(from.states[i]);
                }
                from.states = null;
            }
            layers.add(next);
            if (next.size == 0) {
                break;
            }
        }
        joins.addAndGet(pool.size());
        return pool.isEmpty() ? null : land(layers, pool, keys, yaws, a);
    }

    private Found expand(Movement189 movement, Work work, FastPlayer[] ref, int[] keys, float[] yaws, int a, List<Layer> layers, Kids kids,
                         List<Join> pool) {
        int n = keys.length;
        int t = layers.size();
        Layer from = layers.get(t - 1);
        FastPlayer scratch = new FastPlayer();
        int[] keySet = new int[12];
        float[] yawSet = new float[16];
        long local = 0L;
        Found reached = null;
        for (int s = 0; s < from.size && reached == null; s++) {
            FastPlayer p = from.states[s];
            int nk = keysAt(keySet, keys, a + t - 1);
            int ny = yawsAt(yawSet, ref, yaws, p, a + t);
            for (int ki = 0; ki < nk && kids.count < kids.most && reached == null; ki++) {
                for (int yi = 0; yi < ny && kids.count < kids.most; yi++) {
                    scratch.copyFrom(p);
                    scratch.yaw = yawSet[yi];
                    movement.tick(scratch, keySet[ki]);
                    local++;
                    if (goal.reached(scratch)) {
                        reached = straight(layers, keys, yaws, a, s, keySet[ki], yawSet[yi]);
                        break;
                    }
                    if (work.add(cell(scratch))) {
                        keep(work, ref, scratch, a, t, kids, pool, s, keySet[ki], yawSet[yi]);
                    }
                }
            }
        }
        sims.addAndGet(local);
        return reached;
    }

    private static int keysAt(int[] keySet, int[] keys, int tick) {
        int now = keys[Math.min(keys.length - 1, tick)];
        int next = keys[Math.min(keys.length - 1, tick + 1)];
        int nk = add(keySet, 0, now);
        nk = add(keySet, nk, next);
        nk = add(keySet, nk, next ^ JUMP);
        nk = add(keySet, nk, W | SPRINT);
        nk = add(keySet, nk, W | SPRINT | JUMP);
        nk = add(keySet, nk, W | SPRINT | A);
        nk = add(keySet, nk, W | SPRINT | D);
        return add(keySet, nk, 0);
    }

    private int yawsAt(float[] yawSet, FastPlayer[] ref, float[] yaws, FastPlayer p, int tick) {
        int n = yaws.length;
        float now = yaws[Math.min(n - 1, tick - 1)];
        float next = yaws[Math.min(n - 1, tick)];
        FastPlayer aim = ref[Math.min(n, tick + 3)];
        float heading = near((float) Math.toDegrees(Math.atan2(-(aim.posX - p.posX), aim.posZ - p.posZ)), next);
        int ny = add(yawSet, 0, now);
        ny = add(yawSet, ny, next);
        ny = add(yawSet, ny, next + REF_TURN);
        ny = add(yawSet, ny, next - REF_TURN);
        ny = add(yawSet, ny, p.yaw);
        for (float turn : TURNS) {
            ny = add(yawSet, ny, heading + turn);
        }
        return routePart > 0.0 ? straightYaws(yawSet, ny, ref, p, tick, next, n) : ny;
    }

    private int straightYaws(float[] yawSet, int ny, FastPlayer[] ref, FastPlayer p, int tick, float next, int n) {
        FastPlayer far = ref[routeAim(ref, p, tick, n)];
        double fx = far.posX - p.posX;
        double fz = far.posZ - p.posZ;
        if (fx * fx + fz * fz <= 0.09) {
            return ny;
        }
        float direct = near((float) Math.toDegrees(Math.atan2(-fx, fz)), next);
        ny = add(yawSet, ny, direct);
        ny = add(yawSet, ny, direct + 45f);
        ny = add(yawSet, ny, direct - 45f);
        ny = add(yawSet, ny, direct + 10f);
        return add(yawSet, ny, direct - 10f);
    }

    private static Found straight(List<Layer> layers, int[] keys, float[] yaws, int a, int state, int key, float yaw) {
        int t = layers.size();
        Found f = new Found();
        f.from = a;
        f.how = "goal in window at " + (a + t);
        f.keys = new int[a + t];
        f.yaws = new float[a + t];
        System.arraycopy(keys, 0, f.keys, 0, a);
        System.arraycopy(yaws, 0, f.yaws, 0, a);
        f.keys[a + t - 1] = key;
        f.yaws[a + t - 1] = yaw;
        path(layers, t - 1, state, f.keys, f.yaws, a);
        return f;
    }

    private void keep(Work work, FastPlayer[] ref, FastPlayer scratch, int a, int t, Kids kids, List<Join> pool, int parent, int key,
                      float yaw) {
        int n = ref.length - 1;
        int at = kids.count;
        rate(ref, scratch, a, t, n, kids, pool);
        kids.states[at] = work.copy(scratch);
        kids.parent[at] = parent;
        kids.key[at] = key;
        kids.yaw[at] = yaw;
        if (kids.prog != null) {
            kids.prog[at] = config.rank.remaining(scratch) - config.fieldSpeed
                    * Math.sqrt(scratch.motionX * scratch.motionX + scratch.motionZ * scratch.motionZ);
        }
        if (kids.route != null) {
            kids.route[at] = routeLeft(ref, scratch, a + t + 1, n);
        }
        kids.count++;
    }

    private void rate(FastPlayer[] ref, FastPlayer scratch, int a, int t, int n, Kids kids, List<Join> pool) {
        double bestFull = Double.POSITIVE_INFINITY;
        double bestFlat = Double.POSITIVE_INFINITY;
        for (int i = a + t + 1; i <= Math.min(n, a + t + ahead + 1); i++) {
            FastPlayer q = ref[i];
            double dx = scratch.posX - q.posX;
            double dz = scratch.posZ - q.posZ;
            double dy = Math.abs(scratch.posY - q.posY);
            double pos = Math.sqrt(dx * dx + dz * dz);
            double vx = scratch.motionX - q.motionX;
            double vz = scratch.motionZ - q.motionZ;
            double vy = Math.abs(scratch.motionY - q.motionY);
            double speed = Math.sqrt(vx * vx + vz * vz);
            boolean same = scratch.onGround == q.onGround && scratch.medium == q.medium
                    && scratch.inWater == q.inWater;
            double f = pos + 2.0 * dy + 4.0 * speed + 2.0 * vy + (same ? 0.0 : 0.5);
            double g = pos + flatSpeed * speed + 0.25 * dy - lead * (i - a - t);
            if (i <= a + t + ahead && f < bestFull) {
                bestFull = f;
            }
            if (g < bestFlat) {
                bestFlat = g;
            }
            if (i < n && same && dy < SYNC && vy < SYNC && pos < reachPos && speed < reachSpeed
                    && scratch.sneaking == q.sneaking) {
                Join j = new Join();
                j.layer = t;
                j.node = kids.count;
                j.at = i;
                j.length = a + t + n - i;
                j.apart = pos + 4.0 * speed;
                pool.add(j);
            }
        }
        kids.full[kids.count] = bestFull;
        kids.flat[kids.count] = bestFlat;
    }

    private Found land(List<Layer> layers, List<Join> pool, int[] keys, float[] yaws, int a) {
        int n = keys.length;
        Collections.sort(pool, new Comparator<Join>() {
            @Override
            public int compare(Join x, Join y) {
                int c = Integer.compare(x.length, y.length);
                return c != 0 ? c : Double.compare(x.apart, y.apart);
            }
        });
        int tried = 0;
        HashSet<Long> done = new HashSet<Long>();
        for (Join j : pool) {
            if (tried >= tries || stopped()) {
                break;
            }
            if (j.node < 0 || !done.add(((long) j.layer << 40) | ((long) j.at << 20) | j.node)) {
                continue;
            }
            tried++;
            landings.incrementAndGet();
            int head = a + j.layer;
            int[] k = new int[j.length];
            float[] y = new float[j.length];
            System.arraycopy(keys, 0, k, 0, a);
            System.arraycopy(yaws, 0, y, 0, a);
            path(layers, j.layer, j.node, k, y, a);
            System.arraycopy(keys, j.at, k, head, n - j.at);
            System.arraycopy(yaws, j.at, y, head, n - j.at);
            LandRepair.Config c = landing.config(Math.min(tryNanos, Math.max(1L, end - System.nanoTime())));
            c.maxReplays = config.tryReplays;
            LandRepair.Result fixed = LandRepair.repair(world, worlds, origin, k, y, goal, c);
            landTicks.addAndGet(fixed.ticksRun);
            if (fixed.landed && fixed.ticks < n) {
                Found f = new Found();
                f.from = a;
                f.how = String.format(Locale.ROOT, "joined tick %d after %d, apart %.4f, miss %.4f, %d replays", j.at, j.layer,
                        j.apart, fixed.missBefore, fixed.replays);
                f.keys = fixed.keys;
                f.yaws = fixed.yaws;
                return f;
            }
        }
        return null;
    }

    private double routeLeft(FastPlayer[] ref, FastPlayer s, int from, int n) {
        double best = Double.POSITIVE_INFINITY;
        double pace = config.routePace;
        for (int i = Math.min(from, n); i <= n; i++) {
            FastPlayer q = ref[i];
            double dx = s.posX - q.posX;
            double dz = s.posZ - q.posZ;
            double e = (n - i) + (Math.sqrt(dx * dx + dz * dz) + config.routeHeight * Math.abs(s.posY - q.posY)) / pace;
            if (e < best) {
                best = e;
            }
        }
        return best;
    }

    private int routeAim(FastPlayer[] ref, FastPlayer s, int from, int n) {
        double best = Double.POSITIVE_INFINITY;
        int at = n;
        double pace = config.routePace;
        for (int i = Math.min(from, n); i <= n; i++) {
            FastPlayer q = ref[i];
            double dx = s.posX - q.posX;
            double dz = s.posZ - q.posZ;
            double e = (n - i) + (Math.sqrt(dx * dx + dz * dz) + config.routeHeight * Math.abs(s.posY - q.posY)) / pace;
            if (e < best) {
                best = e;
                at = i;
            }
        }
        return at;
    }

    private Layer select(FastPlayer[] kids, int[] parent, int[] key, float[] yaw, final double[] full, final double[] flat,
                         final double[] prog, final double[] route, int count, List<Join> pool, int layer, Work work) {
        int[] byFull = order(full, count);
        int[] byFlat = order(flat, count);
        int[] slot = new int[count];
        Arrays.fill(slot, -1);
        Layer out = new Layer();
        int keep = Math.min(count, beam);
        out.states = new FastPlayer[keep];
        out.parent = new int[keep];
        out.key = new int[keep];
        out.yaw = new float[keep];
        if (route != null) {
            int[] byRoute = order(route, count);
            int share = (int) (keep * routePart);
            for (int i = 0; i < count && out.size < share; i++) {
                take(out, slot, byRoute[i], kids, parent, key, yaw);
            }
        }
        if (prog != null) {
            int[] byProg = order(prog, count);
            int share = out.size + (int) (keep * fieldPart);
            for (int i = 0; i < count && out.size < share; i++) {
                take(out, slot, byProg[i], kids, parent, key, yaw);
            }
        }
        int half = out.size + (keep - out.size) / 2;
        for (int i = 0; i < count && out.size < half; i++) {
            take(out, slot, byFull[i], kids, parent, key, yaw);
        }
        for (int i = 0; i < count && out.size < keep; i++) {
            take(out, slot, byFlat[i], kids, parent, key, yaw);
        }
        for (int i = 0; i < count && out.size < keep; i++) {
            take(out, slot, byFull[i], kids, parent, key, yaw);
        }
        thin(pool, layer);
        join(out, slot, pool, layer, kids, parent, key, yaw);
        for (int i = 0; i < count; i++) {
            if (slot[i] < 0) {
                work.spare.add(kids[i]);
            }
        }
        return out;
    }

    private void thin(List<Join> pool, int layer) {
        int kept = 0;
        for (Join j : pool) {
            if (j.layer == layer && j.node >= 0) {
                kept++;
            }
        }
        if (kept > config.pool) {
            List<Join> mine = new ArrayList<Join>();
            for (Join j : pool) {
                if (j.layer == layer) {
                    mine.add(j);
                }
            }
            Collections.sort(mine, new Comparator<Join>() {
                @Override
                public int compare(Join x, Join y) {
                    int c = Integer.compare(x.length, y.length);
                    return c != 0 ? c : Double.compare(x.apart, y.apart);
                }
            });
            for (int i = config.pool; i < mine.size(); i++) {
                mine.get(i).node = -1;
            }
        }
    }

    private static void join(Layer out, int[] slot, List<Join> pool, int layer, FastPlayer[] kids, int[] parent, int[] key, float[] yaw) {
        for (Join j : pool) {
            if (j.layer != layer || j.node < 0) {
                continue;
            }
            if (slot[j.node] < 0 && out.size < out.states.length) {
                take(out, slot, j.node, kids, parent, key, yaw);
            }
            if (slot[j.node] < 0) {
                out.states = Arrays.copyOf(out.states, out.size + 1);
                out.parent = Arrays.copyOf(out.parent, out.size + 1);
                out.key = Arrays.copyOf(out.key, out.size + 1);
                out.yaw = Arrays.copyOf(out.yaw, out.size + 1);
                take(out, slot, j.node, kids, parent, key, yaw);
            }
            j.node = slot[j.node];
        }
    }

    static int[] order(double[] value, int count) {
        int[] from = new int[count];
        for (int i = 0; i < count; i++) {
            from[i] = i;
        }
        int[] to = new int[count];
        for (int width = 1; width < count; width *= 2) {
            for (int low = 0; low < count; low += 2 * width) {
                merge(value, from, to, low, Math.min(low + width, count), Math.min(low + 2 * width, count));
            }
            int[] swap = from;
            from = to;
            to = swap;
        }
        return from;
    }

    private static void merge(double[] value, int[] from, int[] to, int low, int middle, int high) {
        int left = low;
        int right = middle;
        for (int i = low; i < high; i++) {
            if (left < middle && (right >= high || Double.compare(value[from[left]], value[from[right]]) <= 0)) {
                to[i] = from[left++];
            } else {
                to[i] = from[right++];
            }
        }
    }

    private static void take(Layer out, int[] slot, int i, FastPlayer[] kids, int[] parent, int[] key, float[] yaw) {
        if (slot[i] >= 0) {
            return;
        }
        slot[i] = out.size;
        out.states[out.size] = kids[i];
        out.parent[out.size] = parent[i];
        out.key[out.size] = key[i];
        out.yaw[out.size] = yaw[i];
        out.size++;
    }

    private static void path(List<Layer> layers, int layer, int node, int[] keys, float[] yaws, int a) {
        int at = node;
        for (int t = layer; t >= 1; t--) {
            Layer l = layers.get(t);
            keys[a + t - 1] = l.key[at];
            yaws[a + t - 1] = l.yaw[at];
            at = l.parent[at];
        }
    }

    private static long cell(FastPlayer p) {
        long h = Math.round(p.posX * 64.0);
        h = h * 1_000_003L + Math.round(p.posZ * 64.0);
        h = h * 1_000_003L + Math.round(p.posY * 128.0);
        h = h * 1_000_003L + Math.round(p.motionX * 128.0);
        h = h * 1_000_003L + Math.round(p.motionZ * 128.0);
        h = h * 1_000_003L + Math.round(p.motionY * 128.0);
        h = h * 31L + (p.onGround ? 1 : 0) + (p.sprinting ? 2 : 0) + (p.sneaking ? 4 : 0) + p.medium * 8L;
        return h;
    }

    private static float near(float heading, float around) {
        double h = heading;
        while (h - around > 180.0) {
            h -= 360.0;
        }
        while (h - around < -180.0) {
            h += 360.0;
        }
        return (float) h;
    }

    private static int add(int[] set, int size, int value) {
        for (int i = 0; i < size; i++) {
            if (set[i] == value) {
                return size;
            }
        }
        if (size < set.length) {
            set[size] = value;
            return size + 1;
        }
        return size;
    }

    private static int add(float[] set, int size, float value) {
        for (int i = 0; i < size; i++) {
            if (Math.abs(set[i] - value) < 0.5f) {
                return size;
            }
        }
        if (size < set.length) {
            set[size] = value;
            return size + 1;
        }
        return size;
    }
}

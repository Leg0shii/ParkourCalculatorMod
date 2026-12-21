package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class ExactLayers {

    static final class Config {
        double posCell = 1.0 / 32.0;
        double yCell = 1.0 / 64.0;
        double velCell = 1.0 / 32.0;
        double vyCell = 1.0 / 16.0;
        int yaws = 16;
        int[] keys = {FastMovement.W | FastMovement.SPRINT, FastMovement.W | FastMovement.A | FastMovement.SPRINT,
                FastMovement.W | FastMovement.D | FastMovement.SPRINT, 0, FastMovement.S};
        boolean jumps = true;
        int maxDepth = 200;
        long nanos = 30_000_000_000L;
        int threads = 16;
        long maxFrontier = 20_000_000L;
        int setBits = 27;
        boolean dominance;
        int sectors = 8;
    }

    interface Goal {
        boolean reached(FastPlayer p);
    }

    static final class Result {
        int ticks = -1;
        int[] actions;
        float[] yawsUsed;
        List<Integer> layerSizes = new ArrayList<Integer>();
        long sims;
        double seconds;
        String stop = "";
    }

    private static final class LongSet {
        final java.util.concurrent.atomic.AtomicLongArray table;
        final int mask;

        LongSet(int bits) {
            table = new java.util.concurrent.atomic.AtomicLongArray(1 << bits);
            mask = (1 << bits) - 1;
        }

        boolean add(long k) {
            if (k == 0L) k = 1L;
            int i = (int) (k ^ (k >>> 31)) & mask;
            while (true) {
                long t = table.get(i);
                if (t == k) return false;
                if (t == 0L) {
                    if (table.compareAndSet(i, 0L, k)) return true;
                    continue;
                }
                i = (i + 1) & mask;
            }
        }
    }

    private static final class SpeedMap {
        final java.util.concurrent.atomic.AtomicLongArray keys;
        final java.util.concurrent.atomic.AtomicLongArray speeds;
        final int mask;

        SpeedMap(int bits) {
            keys = new java.util.concurrent.atomic.AtomicLongArray(1 << bits);
            speeds = new java.util.concurrent.atomic.AtomicLongArray(1 << bits);
            mask = (1 << bits) - 1;
        }

        boolean improve(long k, double speed) {
            if (k == 0L) k = 1L;
            int i = (int) (k ^ (k >>> 31)) & mask;
            while (true) {
                long t = keys.get(i);
                if (t == 0L) {
                    if (!keys.compareAndSet(i, 0L, k)) continue;
                    t = k;
                }
                if (t == k) {
                    while (true) {
                        long old = speeds.get(i);
                        double o = old == 0L ? -1.0 : Double.longBitsToDouble(old);
                        if (speed <= o + 1.0e-4) return false;
                        if (speeds.compareAndSet(i, old, Double.doubleToRawLongBits(speed))) return true;
                    }
                }
                i = (i + 1) & mask;
            }
        }
    }

    static long dominanceCell(FastPlayer p, Config c) {
        long h = 1469598103934665603L;
        h = mix(h ^ (long) Math.floor(p.posX / c.posCell));
        h = mix(h ^ (long) Math.floor(p.posY / c.yCell));
        h = mix(h ^ (long) Math.floor(p.posZ / c.posCell));
        h = mix(h ^ (long) Math.floor(p.motionY / c.vyCell));
        double sp = Math.sqrt(p.motionX * p.motionX + p.motionZ * p.motionZ);
        int sector = sp < 0.01 ? c.sectors : (int) Math.floor((Math.atan2(p.motionZ, p.motionX) + Math.PI) / (2 * Math.PI) * c.sectors) % c.sectors;
        long flags = (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.jumpTicks > 0 ? 4 : 0) | ((long) p.medium << 3)
                | (p.sneaking ? 1024 : 0) | (p.collidedHorizontally ? 2048 : 0) | ((long) sector << 12);
        return mix(h ^ flags);
    }

    static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }

    static long cell(FastPlayer p, Config c) {
        long h = 1469598103934665603L;
        h = mix(h ^ (long) Math.floor(p.posX / c.posCell));
        h = mix(h ^ (long) Math.floor(p.posY / c.yCell));
        h = mix(h ^ (long) Math.floor(p.posZ / c.posCell));
        h = mix(h ^ (long) Math.floor(p.motionX / c.velCell));
        h = mix(h ^ (long) Math.floor(p.motionY / c.vyCell));
        h = mix(h ^ (long) Math.floor(p.motionZ / c.velCell));
        long flags = (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.jumpTicks > 0 ? 4 : 0) | ((long) p.medium << 3)
                | (p.sneaking ? 1024 : 0) | (p.collidedHorizontally ? 2048 : 0);
        return mix(h ^ flags);
    }

    static Result run(final FastWorld world, final FastWorld[] timeline, FastPlayer start, final Goal goal, final Config c) throws Exception {
        Result r = new Result();
        long t0 = System.nanoTime();
        final int yawN = c.yaws;
        final int keyN = c.keys.length * (c.jumps ? 2 : 1);
        final int actions = yawN * keyN;
        List<int[]> parents = new ArrayList<int[]>();
        List<int[]> moves = new ArrayList<int[]>();
        final LongSet seen = new LongSet(c.setBits);
        final SpeedMap best = c.dominance ? new SpeedMap(c.setBits) : null;
        seen.add(cell(start, c));
        FastPlayer[] frontier = {start.copy()};
        ExecutorService pool = Executors.newFixedThreadPool(c.threads);
        try {
            for (int depth = 0; depth < c.maxDepth; depth++) {
                if (System.nanoTime() - t0 > c.nanos) {
                    r.stop = "time";
                    break;
                }
                final FastPlayer[] front = frontier;
                final FastWorld w = timeline != null && depth < timeline.length ? timeline[depth] : world;
                int chunks = Math.min(c.threads * 4, Math.max(1, front.length));
                List<Future<Object[]>> futures = new ArrayList<Future<Object[]>>();
                for (int ch = 0; ch < chunks; ch++) {
                    final int lo = (int) ((long) front.length * ch / chunks);
                    final int hi = (int) ((long) front.length * (ch + 1) / chunks);
                    futures.add(pool.submit(() -> {
                        Movement189 m = new Movement189(w);
                        List<FastPlayer> kids = new ArrayList<FastPlayer>();
                        int[] buf = new int[64];
                        int n = 0;
                        long sims = 0;
                        FastPlayer q = new FastPlayer();
                        FastPlayer hit = null;
                        long hitMeta0 = 0;
                        long hitMeta1 = 0;
                        for (int i = lo; i < hi; i++) {
                            for (int a = 0; a < actions; a++) {
                                int yi = a / keyN;
                                int ki = a % keyN;
                                int keys = c.keys[c.jumps ? ki >> 1 : ki];
                                if (c.jumps && (ki & 1) == 1) keys |= FastMovement.JUMP;
                                q.copyFrom(front[i]);
                                q.yaw = 360.0f * yi / yawN;
                                m.tick(q, keys);
                                sims++;
                                if (hit == null && goal.reached(q)) {
                                    hit = q.copy();
                                    hitMeta0 = i;
                                    hitMeta1 = a;
                                }
                                boolean keep = best != null
                                        ? best.improve(dominanceCell(q, c), Math.sqrt(q.motionX * q.motionX + q.motionZ * q.motionZ))
                                        : seen.add(cell(q, c));
                                if (keep) {
                                    if (n * 2 + 2 > buf.length) buf = Arrays.copyOf(buf, buf.length * 2);
                                    buf[n * 2] = i;
                                    buf[n * 2 + 1] = a;
                                    kids.add(q);
                                    q = new FastPlayer();
                                    n++;
                                }
                            }
                        }
                        return new Object[]{kids, buf, n, hit, hitMeta0, hitMeta1, sims};
                    }));
                }
                List<FastPlayer> next = new ArrayList<FastPlayer>();
                List<Integer> par = new ArrayList<Integer>();
                List<Integer> mov = new ArrayList<Integer>();
                int hitParent = -1;
                int hitAction = -1;
                for (Future<Object[]> f : futures) {
                    Object[] o = f.get();
                    @SuppressWarnings("unchecked")
                    List<FastPlayer> kids = (List<FastPlayer>) o[0];
                    int[] buf = (int[]) o[1];
                    int n = (Integer) o[2];
                    r.sims += (Long) o[6];
                    if (o[3] != null && hitParent < 0) {
                        hitParent = (int) (long) (Long) o[4];
                        hitAction = (int) (long) (Long) o[5];
                    }
                    for (int k = 0; k < n; k++) {
                        next.add(kids.get(k));
                        par.add(buf[k * 2]);
                        mov.add(buf[k * 2 + 1]);
                    }
                }
                r.layerSizes.add(next.size());
                if (hitParent >= 0) {
                    int[] p = new int[1];
                    int[] mv = new int[1];
                    p[0] = hitParent;
                    mv[0] = hitAction;
                    parents.add(p);
                    moves.add(mv);
                    r.ticks = depth + 1;
                    int[] acts = new int[r.ticks];
                    int idx = 0;
                    for (int d = r.ticks - 1; d >= 0; d--) {
                        acts[d] = moves.get(d)[idx];
                        idx = parents.get(d)[idx];
                    }
                    r.actions = acts;
                    r.stop = "found";
                    break;
                }
                if (next.isEmpty()) {
                    r.stop = "exhausted";
                    break;
                }
                if (next.size() > c.maxFrontier) {
                    r.stop = "frontier " + next.size();
                    break;
                }
                int[] pa = new int[par.size()];
                int[] ma = new int[mov.size()];
                for (int i = 0; i < pa.length; i++) {
                    pa[i] = par.get(i);
                    ma[i] = mov.get(i);
                }
                parents.add(pa);
                moves.add(ma);
                frontier = next.toArray(new FastPlayer[0]);
            }
        } finally {
            pool.shutdownNow();
        }
        r.seconds = (System.nanoTime() - t0) / 1e9;
        return r;
    }

    interface Rank {
        double remaining(FastPlayer p);
    }

    static Result runBestFirst(final FastWorld world, final FastWorld[] timeline, FastPlayer start, final Goal goal, final Rank rank,
                               final double weight, final int batch, final Config c) throws Exception {
        Result r = new Result();
        long t0 = System.nanoTime();
        final int yawN = c.yaws;
        final int keyN = c.keys.length * (c.jumps ? 2 : 1);
        final int actions = yawN * keyN;
        final LongSet seen = new LongSet(c.setBits);
        final List<FastPlayer> nodes = new ArrayList<FastPlayer>();
        final List<Integer> parent = new ArrayList<Integer>();
        final List<Integer> move = new ArrayList<Integer>();
        final List<Integer> depthOf = new ArrayList<Integer>();
        java.util.PriorityQueue<double[]> open = new java.util.PriorityQueue<double[]>((a, b) -> Double.compare(a[0], b[0]));
        nodes.add(start.copy());
        parent.add(-1);
        move.add(-1);
        depthOf.add(0);
        seen.add(cell(start, c));
        open.add(new double[]{weight * rank.remaining(start), 0});
        ExecutorService pool = Executors.newFixedThreadPool(c.threads);
        int expanded = 0;
        int maxG = 0;
        try {
            while (!open.isEmpty()) {
                if (System.nanoTime() - t0 > c.nanos) {
                    r.stop = "time";
                    break;
                }
                final int[] ids = new int[Math.min(batch, open.size())];
                for (int i = 0; i < ids.length; i++) ids[i] = (int) open.poll()[1];
                expanded += ids.length;
                int chunks = Math.min(c.threads, ids.length);
                List<Future<Object[]>> futures = new ArrayList<Future<Object[]>>();
                for (int ch = 0; ch < chunks; ch++) {
                    final int lo = ids.length * ch / chunks;
                    final int hi = ids.length * (ch + 1) / chunks;
                    futures.add(pool.submit(() -> {
                        List<FastPlayer> kids = new ArrayList<FastPlayer>();
                        List<int[]> meta = new ArrayList<int[]>();
                        List<Double> hs = new ArrayList<Double>();
                        FastPlayer q = new FastPlayer();
                        int[] hit = null;
                        long sims = 0;
                        for (int i = lo; i < hi; i++) {
                            int id = ids[i];
                            FastPlayer from = nodes.get(id);
                            int d = depthOf.get(id);
                            if (d >= c.maxDepth) continue;
                            FastWorld w = timeline != null && d < timeline.length ? timeline[d] : world;
                            Movement189 m = new Movement189(w);
                            for (int a = 0; a < actions; a++) {
                                int yi = a / keyN;
                                int ki = a % keyN;
                                int keys = c.keys[c.jumps ? ki >> 1 : ki];
                                if (c.jumps && (ki & 1) == 1) keys |= FastMovement.JUMP;
                                q.copyFrom(from);
                                q.yaw = 360.0f * yi / yawN;
                                m.tick(q, keys);
                                sims++;
                                if (hit == null && goal.reached(q)) hit = new int[]{id, a, d + 1};
                                if (seen.add(cell(q, c))) {
                                    kids.add(q);
                                    meta.add(new int[]{id, a, d + 1});
                                    double h = rank.remaining(q);
                                    hs.add(h);
                                    q = new FastPlayer();
                                }
                            }
                        }
                        return new Object[]{kids, meta, hs, hit, sims};
                    }));
                }
                int[] found = null;
                for (Future<Object[]> f : futures) {
                    Object[] o = f.get();
                    @SuppressWarnings("unchecked") List<FastPlayer> kids = (List<FastPlayer>) o[0];
                    @SuppressWarnings("unchecked") List<int[]> meta = (List<int[]>) o[1];
                    @SuppressWarnings("unchecked") List<Double> hs = (List<Double>) o[2];
                    r.sims += (Long) o[4];
                    int[] hit = (int[]) o[3];
                    if (hit != null && (found == null || hit[2] < found[2])) found = hit;
                    for (int k = 0; k < kids.size(); k++) {
                        int id = nodes.size();
                        nodes.add(kids.get(k));
                        parent.add(meta.get(k)[0]);
                        move.add(meta.get(k)[1]);
                        depthOf.add(meta.get(k)[2]);
                        maxG = Math.max(maxG, meta.get(k)[2]);
                        double h = hs.get(k);
                        open.add(new double[]{meta.get(k)[2] + weight * h, id});
                    }
                }
                if (found != null) {
                    r.ticks = found[2];
                    int[] acts = new int[r.ticks];
                    acts[r.ticks - 1] = found[1];
                    int id = found[0];
                    for (int dd = r.ticks - 2; dd >= 0; dd--) {
                        acts[dd] = move.get(id);
                        id = parent.get(id);
                    }
                    r.actions = acts;
                    r.stop = "found";
                    break;
                }
                if (nodes.size() > c.maxFrontier) {
                    r.stop = "nodes " + nodes.size();
                    break;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        r.layerSizes.add(nodes.size());
        r.layerSizes.add(expanded);
        r.layerSizes.add(maxG);
        r.seconds = (System.nanoTime() - t0) / 1e9;
        return r;
    }

    static final class HopConfig {
        int runMax = 6;
        int hopMax = 30;
        int yaws = 16;
        int[] runKeys = {FastMovement.W | FastMovement.SPRINT, FastMovement.W | FastMovement.A | FastMovement.SPRINT,
                FastMovement.W | FastMovement.D | FastMovement.SPRINT, FastMovement.S, FastMovement.W | FastMovement.SNEAK};
        int[] hopKeys = {FastMovement.W | FastMovement.SPRINT, FastMovement.W | FastMovement.A | FastMovement.SPRINT,
                FastMovement.W | FastMovement.D | FastMovement.SPRINT, FastMovement.S, 0};
        int batch = 64;
        double weight = 0.0;
        boolean pareto;
        boolean groundTicks;
        int switchTicks;
        int switchYaws = 8;
    }

    private static boolean contact(FastPlayer p) {
        return p.onGround || (p.medium & Movement189.MEDIUM_LADDER) != 0 || p.inWater;
    }

    static Result runHops(final FastWorld world, FastPlayer start, final Goal goal, final Rank rank, final HopConfig h, final Config c) throws Exception {
        Result r = new Result();
        long t0 = System.nanoTime();
        final List<FastPlayer> nodes = new ArrayList<FastPlayer>();
        final List<Integer> gOf = new ArrayList<Integer>();
        final List<Integer> parent = new ArrayList<Integer>();
        final List<long[]> prog = new ArrayList<long[]>();
        final java.util.HashMap<Long, Integer> bestG = new java.util.HashMap<Long, Integer>();
        final java.util.HashMap<Long, List<double[]>> front = new java.util.HashMap<Long, List<double[]>>();
        java.util.PriorityQueue<double[]> open = new java.util.PriorityQueue<double[]>((a, b) -> Double.compare(a[0], b[0]));
        nodes.add(start.copy());
        gOf.add(0);
        parent.add(-1);
        prog.add(null);
        bestG.put(cell(start, c), 0);
        open.add(new double[]{0, 0});
        final int runActs = h.yaws * h.runKeys.length;
        final int hopActs = h.yaws * h.hopKeys.length;
        ExecutorService pool = Executors.newFixedThreadPool(c.threads);
        int bestTicks = Integer.MAX_VALUE;
        long[] bestProg = null;
        int bestParent = -1;
        int expanded = 0;
        try {
            while (!open.isEmpty()) {
                if (System.nanoTime() - t0 > c.nanos) {
                    r.stop = "time";
                    break;
                }
                double[] top = open.peek();
                if (gOf.get((int) top[1]) >= bestTicks) {
                    r.stop = "optimal";
                    break;
                }
                List<Integer> ids = new ArrayList<Integer>();
                while (!open.isEmpty() && ids.size() < h.batch) {
                    double[] e = open.poll();
                    int id = (int) e[1];
                    if (!h.pareto) {
                        Integer bg = bestG.get(cell(nodes.get(id), c));
                        if (bg != null && bg < gOf.get(id)) continue;
                    }
                    ids.add(id);
                }
                expanded += ids.size();
                List<Future<List<Object[]>>> futures = new ArrayList<Future<List<Object[]>>>();
                final int cap = bestTicks;
                for (final int id : ids) {
                    final FastPlayer from = nodes.get(id);
                    final int g0 = gOf.get(id);
                    for (int ra0 = -1; ra0 < runActs; ra0++) {
                        final int ra = ra0;
                        futures.add(pool.submit(() -> {
                            List<Object[]> out = new ArrayList<Object[]>();
                            Movement189 m = new Movement189(world);
                            FastPlayer base = from.copy();
                            FastPlayer q = new FastPlayer();
                            int runTop = h.groundTicks ? 1 : h.runMax;
                            for (int rn = ra < 0 ? 0 : 1; rn <= (ra < 0 ? 0 : runTop); rn++) {
                                if (ra >= 0) {
                                    base.yaw = 360.0f * (ra / h.runKeys.length) / h.yaws;
                                    m.tick(base, h.runKeys[ra % h.runKeys.length]);
                                    if (g0 + rn >= cap) break;
                                    if (goal.reached(base)) {
                                        out.add(new Object[]{base.copy(), g0 + rn, new long[]{ra, rn, -1, 0}, true});
                                        break;
                                    }
                                    if (!contact(base)) {
                                        FastPlayer fall = base.copy();
                                        for (int t = 1; t <= h.hopMax; t++) {
                                            m.tick(fall, h.runKeys[ra % h.runKeys.length]);
                                            int g = g0 + rn + t;
                                            if (g >= cap) break;
                                            if (goal.reached(fall)) {
                                                out.add(new Object[]{fall.copy(), g, new long[]{ra, rn + t, -1, 0}, true});
                                                break;
                                            }
                                            if (contact(fall)) {
                                                out.add(new Object[]{fall.copy(), g, new long[]{ra, rn + t, -1, 0}, false});
                                                break;
                                            }
                                        }
                                        break;
                                    }
                                    if (h.groundTicks || rn == h.runMax) {
                                        out.add(new Object[]{base.copy(), g0 + rn, new long[]{ra, rn, -1, 0}, false});
                                        if (h.groundTicks) break;
                                    }
                                }
                                if (h.groundTicks && ra >= 0) break;
                                for (int ha = 0; ha < hopActs; ha++) {
                                    q.copyFrom(base);
                                    q.yaw = 360.0f * (ha / h.hopKeys.length) / h.yaws;
                                    int keys = h.hopKeys[ha % h.hopKeys.length] | FastMovement.JUMP;
                                    boolean air = false;
                                    for (int t = 1; t <= h.hopMax; t++) {
                                        m.tick(q, keys);
                                        int g = g0 + rn + t;
                                        if (g >= cap) break;
                                        if (goal.reached(q)) {
                                            out.add(new Object[]{q.copy(), g, new long[]{ra, rn, ha, t}, true});
                                            break;
                                        }
                                        if (h.switchTicks > 0 && air && t % h.switchTicks == 0 && !contact(q)) {
                                            FastPlayer sw = new FastPlayer();
                                            for (int sa = 0; sa < h.switchYaws * h.hopKeys.length; sa++) {
                                                sw.copyFrom(q);
                                                sw.yaw = 360.0f * (sa / h.hopKeys.length) / h.switchYaws;
                                                int sk = h.hopKeys[sa % h.hopKeys.length];
                                                for (int u = t + 1; u <= h.hopMax; u++) {
                                                    m.tick(sw, sk);
                                                    int gg = g0 + rn + u;
                                                    if (gg >= cap) break;
                                                    if (goal.reached(sw)) {
                                                        out.add(new Object[]{sw.copy(), gg, new long[]{ra, rn, ha, u}, true});
                                                        break;
                                                    }
                                                    if (contact(sw)) {
                                                        out.add(new Object[]{sw.copy(), gg, new long[]{ra, rn, ha, u}, false});
                                                        break;
                                                    }
                                                }
                                            }
                                        }
                                        boolean ct = contact(q);
                                        if (!ct) air = true;
                                        if (air && ct) {
                                            out.add(new Object[]{q.copy(), g, new long[]{ra, rn, ha, t}, false});
                                            break;
                                        }
                                        if (!air && t >= 3) break;
                                    }
                                }
                            }
                            return out;
                        }));
                    }
                }
                int fi = 0;
                for (final int id : ids) {
                    for (int ra0 = -1; ra0 < runActs; ra0++) {
                        List<Object[]> out = futures.get(fi++).get();
                        for (Object[] o : out) {
                            FastPlayer q = (FastPlayer) o[0];
                            int g = (Integer) o[1];
                            r.sims++;
                            if ((Boolean) o[3]) {
                                if (g < bestTicks) {
                                    bestTicks = g;
                                    bestProg = (long[]) o[2];
                                    bestParent = id;
                                }
                                continue;
                            }
                            long k = h.pareto ? dominanceCell(q, c) : cell(q, c);
                            if (h.pareto) {
                                double sp = Math.sqrt(q.motionX * q.motionX + q.motionZ * q.motionZ);
                                List<double[]> labels = front.get(k);
                                if (labels == null) {
                                    labels = new ArrayList<double[]>();
                                    front.put(k, labels);
                                }
                                boolean dominated = false;
                                for (double[] l : labels) {
                                    if (l[0] <= g && l[1] >= sp - 1.0e-3) {
                                        dominated = true;
                                        break;
                                    }
                                }
                                if (dominated) continue;
                                for (java.util.Iterator<double[]> it = labels.iterator(); it.hasNext(); ) {
                                    double[] l = it.next();
                                    if (l[0] >= g && l[1] <= sp + 1.0e-3) it.remove();
                                }
                                labels.add(new double[]{g, sp});
                            } else {
                                Integer bg = bestG.get(k);
                                if (bg != null && bg <= g) continue;
                                bestG.put(k, g);
                            }
                            int nid = nodes.size();
                            nodes.add(q);
                            gOf.add(g);
                            parent.add(id);
                            prog.add((long[]) o[2]);
                            double hv = h.weight > 0 ? h.weight * rank.remaining(q) : 0.0;
                            open.add(new double[]{g + hv, nid});
                        }
                    }
                }
            }
            if (open.isEmpty() && r.stop.isEmpty()) r.stop = "exhausted";
        } finally {
            pool.shutdownNow();
        }
        r.ticks = bestTicks == Integer.MAX_VALUE ? -1 : bestTicks;
        if (bestProg != null) {
            StringBuilder sb = new StringBuilder();
            List<long[]> chain = new ArrayList<long[]>();
            chain.add(bestProg);
            for (int id = bestParent; id > 0; id = parent.get(id)) chain.add(0, prog.get(id));
            for (long[] pr : chain) {
                if (pr[0] >= 0) sb.append(String.format(Locale.ROOT, " run%s@%.0fx%d", keyName(h.runKeys[(int) pr[0] % h.runKeys.length]), 360.0 * (pr[0] / h.runKeys.length) / h.yaws, pr[1]));
                if (pr[2] >= 0) sb.append(String.format(Locale.ROOT, " hop%s@%.0fx%d", keyName(h.hopKeys[(int) pr[2] % h.hopKeys.length]), 360.0 * (pr[2] / h.hopKeys.length) / h.yaws, pr[3]));
                sb.append(" |");
            }
            r.stop += sb;
        }
        r.layerSizes.add(nodes.size());
        r.layerSizes.add(expanded);
        r.seconds = (System.nanoTime() - t0) / 1e9;
        return r;
    }

    static String keyName(int keys) {
        StringBuilder sb = new StringBuilder();
        if ((keys & FastMovement.W) != 0) sb.append('W');
        if ((keys & FastMovement.A) != 0) sb.append('A');
        if ((keys & FastMovement.S) != 0) sb.append('S');
        if ((keys & FastMovement.D) != 0) sb.append('D');
        if ((keys & FastMovement.SNEAK) != 0) sb.append('N');
        if (sb.length() == 0) sb.append('-');
        return sb.toString();
    }

    static String describe(Result r, Config c) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "exact %s ticks=%d sims=%.1fM %.1fs layers=", r.stop, r.ticks, r.sims / 1e6, r.seconds));
        int step = Math.max(1, r.layerSizes.size() / 12);
        for (int i = 0; i < r.layerSizes.size(); i += step) sb.append(i + 1).append(':').append(r.layerSizes.get(i)).append(' ');
        if (!r.layerSizes.isEmpty()) sb.append("last:").append(r.layerSizes.get(r.layerSizes.size() - 1));
        return sb.toString();
    }

    static String keysOf(int a, Config c) {
        int keyN = c.keys.length * (c.jumps ? 2 : 1);
        int yi = a / keyN;
        int ki = a % keyN;
        int keys = c.keys[c.jumps ? ki >> 1 : ki];
        StringBuilder sb = new StringBuilder();
        if ((keys & FastMovement.W) != 0) sb.append('W');
        if ((keys & FastMovement.A) != 0) sb.append('A');
        if ((keys & FastMovement.S) != 0) sb.append('S');
        if ((keys & FastMovement.D) != 0) sb.append('D');
        if (c.jumps && (ki & 1) == 1) sb.append('J');
        if (sb.length() == 0) sb.append('-');
        return sb + "@" + Arrays.toString(new float[]{360.0f * yi / c.yaws}).replace("[", "").replace("]", "");
    }
}

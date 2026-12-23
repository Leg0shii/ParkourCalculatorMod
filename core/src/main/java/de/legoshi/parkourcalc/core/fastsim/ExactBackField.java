package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;

final class ExactBackField implements ExactLookAhead {

    static final int SIDES = 8;
    private static final int EVERY_SIDE = (1 << SIDES) - 1;
    static final double HALF_ROOT = StrictMath.sqrt(0.5);
    private static final double[] DX = {1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT, 0, HALF_ROOT};
    private static final double[] DZ = {0, HALF_ROOT, 1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT};
    static final double[] LEADS = {0, 1, 1.5, 2, 3, 4, 5, 6, 8, 11};
    static final int COUNT = LEADS.length;
    static final double[] RUNS = {1, 1.5, 2, 3, 4, 5, 6, 8, 11};
    static final int RUN = RUNS.length;
    private static final double SNEAK = 0.4159;
    private static final double SLOWED = 0.25001;
    static final double AIR = 0.02601;
    private static final double AIR_KEEP = 0.9101;
    private static final double HANG = 0.1500001;
    static final double ROOM = 1.0e-5;
    private static final double REACH = 2.4001;
    private static final double[][] ANY = {null};
    private static final double NONE = -1.0e9;
    private static final boolean ALWAYS = !"false".equals(System.getProperty("pkc.back.always"));
    private static final boolean WADES = !"false".equals(System.getProperty("pkc.back.wades"));
    private static final boolean CHECKED = Boolean.getBoolean("pkc.back.checked");
    private static final int MOST_KINDS = 1 << 16;
    private static final double FAR = 1.0e8;
    private static final int KEPT = Integer.getInteger("pkc.back.kept", 64);
    private static final int LAST_BIT = 63;
    private static final int WALK = 0;
    private static final int JUMP = 1;
    private static final int GRIP = 6;
    private static final int FLY = 7;
    private static final int SWIM = 8;
    private static final int KINDS = 9;
    private static final double SWIM_PUSH = 0.02001;
    private static final double SWIM_KEEP = 0.8001;
    private static final boolean SWIMS = !"false".equals(System.getProperty("pkc.back.swims"));
    private static final double[] KEEPS = {0.5461, 0.7281, 0.8919};

    final ProofMap map;
    final ProofMap.Pad[] pads;
    private final int[] spots;
    private final int[][] soaks;
    private final boolean[] easy;
    final int horizon;
    final double seconds;
    long options;
    private final Way[][] ways;
    private final Push[][] pushes = new Push[KINDS][];
    final Run[][] runs = new Run[KINDS][];
    final double[][] ends;
    private static final boolean RUNNING = !"false".equals(System.getProperty("pkc.back.runs"));
    private static final int WAY = Integer.getInteger("pkc.back.way", 10000000);
    private static final int CHAIN = Integer.getInteger("pkc.back.chain", 5000);
    private static final int LEAST = Math.min(CHAIN, 20);
    private static final int WORTH = Integer.getInteger("pkc.back.worth", 700);
    private static final int TRICKLE = 20;
    private static final int DOLE = 20;
    private static final long FUNDS = 400000L;
    private static final long MOST_FUNDS = 2000000L;
    private final AtomicLong budget = new AtomicLong(FUNDS);
    private static final int SPAN = 4096;
    private static final boolean YIELDS = !"false".equals(System.getProperty("pkc.back.yields"));
    private static final boolean AGAIN = !"false".equals(System.getProperty("pkc.back.again"));
    private static final boolean STEADY = Boolean.getBoolean("pkc.back.steady");
    private final double fastest;
    private final boolean swims;
    private final double stream;
    private final List<FastWorld> worlds;
    final int[] soils;
    private final double[][] flat = new double[KINDS][];
    final double[][] steep = new double[KINDS][];
    private final double[][] pushFlat = new double[KINDS][];
    final double[][] pushSteep = new double[KINDS][];
    final double[][] rects;
    final double[][][] needs;
    private final ExactBackOpen open;
    private final Memory[][] failures;
    private final Memory[][] arrivals;
    private final Map<Asked, Memory> failedNodes = new ConcurrentHashMap<Asked, Memory>();
    private final Map<Asked, Memory> arrivedNodes = new ConcurrentHashMap<Asked, Memory>();
    private final double[][] floors;
    private final double[][][] grips;
    private final Pull[][] pulls = new Pull[KINDS][];
    private final double[] firsts = new double[KINDS];
    private final double[] keeps = new double[KINDS];

    private static final int THREADS = Integer.getInteger("pkc.back.threads", 1);

    interface Check {
        void settle(ExactBackField field, int left, List<Integer> fresh);
    }

    private final Check check;
    private final BooleanSupplier stop;
    private final Map<Integer, Set<Long>> again = new ConcurrentHashMap<Integer, Set<Long>>();

    private static final class Pull {
        final int[] at = new int[COUNT];
        final double[] share = new double[COUNT];
        final double[] less = new double[COUNT];
        final double[] placeLess = new double[COUNT];
        final double[] earlyLess = new double[COUNT];
    }

    private static final class Way {
        final int to;
        final long walk;
        final long jump;

        Way(int to, long walk, long jump) {
            this.to = to;
            this.walk = walk;
            this.jump = jump;
        }

        boolean walks(int n) {
            return (walk >>> Math.min(LAST_BIT, n) & 1L) != 0;
        }

        boolean takes(int n) {
            return ((walk | jump) >>> Math.min(LAST_BIT, n) & 1L) != 0;
        }
    }

    ExactBackField(ExactCase problem) {
        this(problem, null);
    }

    ExactBackField(ExactCase problem, Check check) {
        this(problem, check, () -> false);
    }

    ExactBackField(ExactCase problem, Check check, BooleanSupplier stop) {
        this.check = check;
        this.stop = stop;
        long begin = System.nanoTime();
        map = problem.map;
        worlds = problem.worlds;
        ProofMap.Pad[] own = map.useful();
        ProofMap.Pad[] webs = map.webPads(problem.horizon);
        spots = spots(own, webs);
        pads = new ProofMap.Pad[own.length + webs.length];
        for (int i = 0; i < pads.length; i++) pads[i] = spots[i] < 0 ? webs[-1 - spots[i]] : own[spots[i]];
        soaks = soaks();
        horizon = problem.horizon;
        fastest = map.fastest();
        ExactBlocksEffects effects = map.effects;
        for (int soil = 0; soil < KEEPS.length; soil++) {
            series(2 * soil + WALK, Math.max(0.1301, (effects.jumpPush - 0.2) * 1.03), KEEPS[soil]);
            series(2 * soil + JUMP, effects.jumpPush, KEEPS[soil]);
        }
        series(FLY, AIR, AIR_KEEP);
        series(GRIP, 0.0, AIR_KEEP);
        swims = SWIMS && worlds.get(0).rules() == MovementRules.V1_8_9;
        stream = swims && flows() ? ExactWater.FLOW + 1.0e-4 : 0.0;
        series(SWIM, SWIM_PUSH + stream, SWIM_KEEP);
        for (int kind = 0; kind < KINDS; kind++) {
            pulls[kind] = new Pull[horizon + 1];
            pushes[kind] = new Push[2 * horizon + 2];
            runs[kind] = new Run[horizon + 1];
            for (int n = 1; n <= horizon; n++) {
                pulls[kind][n] = pull(kind, n);
                runs[kind][n] = new Run(kind, n, firsts[kind], keeps[kind]);
                pushes[kind][2 * n] = push(kind, n, n);
                pushes[kind][2 * n + 1] = push(kind, n, n - 1);
            }
        }
        rects = new double[pads.length][];
        needs = new double[pads.length][horizon + 1][];
        failures = memories(pads.length, horizon + 1);
        arrivals = memories(pads.length, horizon + 1);
        floors = new double[pads.length][];
        easy = new boolean[pads.length];
        ends = new double[pads.length][SIDES];
        soils = new int[pads.length];
        grips = new double[pads.length][][];
        for (int i = 0; i < pads.length; i++) {
            ProofMap.Pad p = pads[i];
            rects[i] = rect(p);
            for (int d = 0; d < SIDES; d++) ends[i][d] = Math.max(DX[d] * p.x0, DX[d] * p.x1) + Math.max(DZ[d] * p.z0, DZ[d] * p.z1);
            double past = map.past(p);
            floors[i] = p.touch() ? rects[i].clone() : widened(rects[i], past);
            if (p.ladder) grips[i] = grips(p, past);
            if (!p.touch() && !p.goal) soils[i] = soil(p.x0 - past, p.x1 + past, p.z0 - past, p.z1 + past, p.foot, p.high);
        }
        open = new ExactBackOpen(this, spots, flat, pushFlat);
        ways = ways();
        fill();
        seconds = (System.nanoTime() - begin) / 1e9;
    }

    private static int[] spots(ProofMap.Pad[] own, ProofMap.Pad[] webs) {
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < own.length; i++) order.add(i);
        for (int i = 0; i < webs.length; i++) order.add(-1 - i);
        order.sort((a, b) -> Integer.compare(a < 0 ? webs[-1 - a].toGoal : own[a].toGoal, b < 0 ? webs[-1 - b].toGoal : own[b].toGoal));
        int[] out = new int[order.size()];
        for (int i = 0; i < out.length; i++) out[i] = order.get(i);
        return out;
    }

    private int[][] soaks() {
        int[][] out = new int[pads.length][];
        for (int i = 0; i < pads.length; i++) {
            ProofMap.Pad p = pads[i];
            int[] found = new int[pads.length];
            int count = 0;
            for (int j = 0; !p.web && !p.goal && j < pads.length; j++) {
                ProofMap.Pad w = pads[j];
                if (!w.web || w.low > p.high + ROOM || w.high < Math.min(p.low, p.foot) - ROOM) continue;
                double past = map.past(p) + ROOM;
                if (w.x0 <= p.x1 + past && w.x1 >= p.x0 - past && w.z0 <= p.z1 + past && w.z1 >= p.z0 - past) found[count++] = j;
            }
            out[i] = Arrays.copyOf(found, count);
        }
        return out;
    }

    long[] leads(int i, ProofNode node, boolean trips) {
        if (!pads[i].web) return map.ways(spots[i], node, trips);
        long[] masks = new long[2];
        map.caught(pads[i], node, trips, masks);
        return masks;
    }

    private boolean flows() {
        ExactWater water = new ExactWater(worlds);
        for (ProofMap.Pad p : pads) {
            if (!p.pool) continue;
            int[] from = {(int) Math.floor(p.x0) - 1, (int) Math.floor(p.low) - 1, (int) Math.floor(p.z0) - 1};
            int[] to = {(int) Math.floor(p.x1) + 1, (int) Math.floor(p.high) + 3, (int) Math.floor(p.z1) + 1};
            for (FastWorld world : worlds) if (water.flowing(world, from[0], from[1], from[2], to[0], to[1], to[2])) return true;
        }
        return false;
    }

    @Override
    public boolean always() {
        return ALWAYS;
    }

    @Override
    public boolean swims() {
        return swims;
    }

    private int kind(int i, boolean walk) {
        if (pads[i].ladder) return GRIP;
        return pads[i].pool ? SWIM : 2 * soils[i] + (walk ? WALK : JUMP);
    }

    private void series(int kind, double first, double keep) {
        firsts[kind] = first;
        keeps[kind] = keep;
        double[] a = flat[kind] = new double[horizon + 1];
        double[] b = steep[kind] = new double[horizon + 1];
        double[] pa = pushFlat[kind] = new double[horizon + 1];
        double[] pb = pushSteep[kind] = new double[horizon + 1];
        double airA = 0.0;
        double airB = 1.0;
        double sumA = 0.0;
        double sumB = 0.0;
        b[0] = 1.0;
        for (int n = 1; n <= horizon; n++) {
            a[n] = 1.0 + keep * airA;
            b[n] = keep * airB;
            pa[n] = first * a[n] + AIR * sumA;
            pb[n] = first * b[n] + AIR * sumB;
            airA = 1.0 + AIR_KEEP * airA;
            airB = AIR_KEEP * airB;
            sumA += airA;
            sumB += airB;
        }
    }

    private Pull pull(int kind, int n) {
        Pull out = new Pull();
        double a = flat[kind][n];
        double b = steep[kind][n];
        for (int g = 0; g < COUNT; g++) {
            double lead = LEADS[g];
            double c = (lead - a) / b;
            double short0 = 0.0;
            if (c < 0.0) {
                c = 0.0;
                short0 = (a - lead) * fastest;
            }
            c = Math.min(c, LEADS[COUNT - 1]);
            int at = 0;
            while (at < COUNT - 2 && LEADS[at + 1] < c) at++;
            out.at[g] = at;
            out.share[g] = (c - LEADS[at]) / (LEADS[at + 1] - LEADS[at]);
            out.less[g] = short0 + pushFlat[kind][n] + pushSteep[kind][n] * c;
            out.placeLess[g] = Math.max(0.0, a - lead) * fastest + pushFlat[kind][n];
            out.earlyLess[g] = Math.max(0.0, flat[kind][n - 1] - lead) * fastest + pushFlat[kind][n - 1];
        }
        return out;
    }

    private int soil(double x0, double x1, double z0, double z1, double low, double high) {
        float most = 0.0F;
        for (int x = (int) Math.floor(x0); x <= (int) Math.floor(x1); x++) {
            for (int z = (int) Math.floor(z0); z <= (int) Math.floor(z1); z++) {
                for (int y = (int) Math.floor(low - ROOM) - 1; y <= (int) Math.floor(high + ROOM) - 1; y++) {
                    for (FastWorld world : worlds) most = Math.max(most, world.at(x, y, z).slipperiness);
                }
            }
        }
        return most > 0.81F ? 2 : most > 0.61F ? 1 : 0;
    }

    private double[][] grips(ProofMap.Pad p, double past) {
        List<double[]> out = new ArrayList<double[]>();
        double half = ProofRuleLines.HALF;
        double wide = half + past;
        for (int x = (int) Math.floor(p.x0) - 1; x <= (int) Math.floor(p.x1) + 1; x++) {
            for (int z = (int) Math.floor(p.z0) - 1; z <= (int) Math.floor(p.z1) + 1; z++) {
                for (int y = (int) Math.floor(p.low) - 1; y <= (int) Math.floor(p.high + REACH); y++) {
                    for (BlockKind kind : ProofRuleLines.kinds(worlds, x, y, z)) {
                        for (int q = 0; q < kind.boxCount; q++) {
                            double[] b = ProofRuleLines.box(kind, q, x, y, z);
                            if (b[4] <= p.low - ROOM || b[1] >= p.high + REACH + ROOM) continue;
                            grip(out, p, b[0] - half, b[0] - half, b[2] - wide, b[5] + wide);
                            grip(out, p, b[3] + half, b[3] + half, b[2] - wide, b[5] + wide);
                            grip(out, p, b[0] - wide, b[3] + wide, b[2] - half, b[2] - half);
                            grip(out, p, b[0] - wide, b[3] + wide, b[5] + half, b[5] + half);
                        }
                    }
                }
            }
        }
        return out.toArray(new double[0][]);
    }

    private static void grip(List<double[]> out, ProofMap.Pad p, double x0, double x1, double z0, double z1) {
        double[] at = {Math.max(x0, p.x0 - ROOM), Math.min(x1, p.x1 + ROOM), Math.max(z0, p.z0 - ROOM), Math.min(z1, p.z1 + ROOM)};
        if (at[0] > at[1] || at[2] > at[3]) return;
        for (int i = out.size() - 1; i >= 0; i--) {
            double[] o = out.get(i);
            if (o[0] <= at[0] + ROOM && o[1] >= at[1] - ROOM && o[2] <= at[2] + ROOM && o[3] >= at[3] - ROOM) return;
            if (at[0] <= o[0] + ROOM && at[1] >= o[1] - ROOM && at[2] <= o[2] + ROOM && at[3] >= o[3] - ROOM) out.remove(i);
        }
        out.add(at);
    }

    private static double[] widened(double[] rect, double past) {
        double[] out = new double[SIDES];
        for (int d = 0; d < SIDES; d++) out[d] = rect[d] - past;
        return out;
    }

    private static double[] rect(ProofMap.Pad p) {
        double[] out = new double[SIDES];
        for (int d = 0; d < SIDES; d++) out[d] = Math.min(DX[d] * p.x0, DX[d] * p.x1) + Math.min(DZ[d] * p.z0, DZ[d] * p.z1) - ROOM;
        return out;
    }

    private Way[][] ways() {
        final Way[][] ways = new Way[pads.length][];
        IntStream all = IntStream.range(0, pads.length);
        (THREADS > 1 ? all.parallel() : all).forEach(i -> ways[i] = ways(i));
        return ways;
    }

    private Way[] ways(int i) {
        if (pads[i].goal || pads[i].pool && !swims) return null;
        goOn();
        long[] masks = new long[2];
        List<Way> own = new ArrayList<Way>();
        for (int j = 0; j < pads.length; j++) {
            if (!map.close(pads[i], pads[j], horizon - pads[i].fromStart - pads[j].toGoal)) continue;
            if (pads[i].web) {
                long freed = map.freed(pads[i], pads[j]);
                if (freed != 0) own.add(new Way(j, freed, 0));
                continue;
            }
            map.ways(pads[i], pads[j], masks);
            if ((masks[0] | masks[1]) != 0) own.add(pads[i].ladder ? new Way(j, masks[0], masks[1]) : new Way(j, masks[0] & ~masks[1], masks[1]));
        }
        return own.toArray(new Way[0]);
    }

    private void fill() {
        final double[] nothing = new double[SIDES * COUNT];
        Arrays.fill(nothing, NONE);
        ExecutorService pool = THREADS > 1 ? Executors.newFixedThreadPool(THREADS) : null;
        final AtomicLong taken = new AtomicLong();
        try {
            for (int k = 0; k <= horizon; k++) {
                final int left = k;
                taken.addAndGet(level(left, 0, 1, nothing, true));
                if (pool == null) taken.addAndGet(level(left, 0, 1, nothing, false));
                else {
                    List<Future<Long>> jobs = new ArrayList<Future<Long>>();
                    for (int t = 0; t < THREADS; t++) {
                        final int from = t;
                        jobs.add(pool.submit(new Callable<Long>() {
                            @Override
                            public Long call() {
                                return level(left, from, THREADS, nothing, false);
                            }
                        }));
                    }
                    for (Future<Long> f : jobs) taken.addAndGet(f.get());
                }
                if (check == null || k == 0) continue;
                List<Integer> fresh = new ArrayList<Integer>();
                for (int i = 0; i < pads.length; i++) if (!pads[i].goal && !pads[i].pool && needs[i][k] != needs[i][k - 1]) fresh.add(i);
                if (!fresh.isEmpty()) check.settle(this, k, fresh);
            }
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof CancellationException) throw new CancellationException();
            throw new IllegalStateException(e);
        } finally {
            if (pool != null) pool.shutdownNow();
        }
        options = taken.get();
    }

    void renew(int i, int k, Set<Long> good) {
        needs[i][k] = needs[i][k - 1];
        for (int w : soaks[i]) if (needs[w][k] != null) join(i, k, needs[w][k]);
        if (!good.isEmpty()) take(i, k, new double[SIDES * COUNT], good);
    }

    void repeat(int i, long option) {
        Set<Long> own = again.get(i);
        if (own == null) again.put(i, own = new HashSet<Long>());
        own.add(option);
    }

    static long option(int to, int n) {
        return (long) to << 20 | n;
    }

    private long level(int k, int first, int step, double[] nothing, boolean webs) {
        double[] made = new double[SIDES * COUNT];
        long taken = 0;
        for (int i = first; i < pads.length; i += step) {
            if (pads[i].web != webs) continue;
            if (pads[i].goal) {
                needs[i][k] = nothing;
                continue;
            }
            if (pads[i].pool && !swims) {
                if (k >= pads[i].toGoal) needs[i][k] = nothing;
                continue;
            }
            if (k == 0 || k < pads[i].toGoal || k > horizon - pads[i].fromStart) {
                if (k > 0) needs[i][k] = needs[i][k - 1];
                continue;
            }
            needs[i][k] = needs[i][k - 1];
            if (easy(i, k)) continue;
            goOn();
            for (int w : soaks[i]) if (needs[w][k] != null) join(i, k, needs[w][k]);
            taken += take(i, k, made, null);
        }
        return taken;
    }

    private void goOn() {
        if (stop.getAsBoolean()) throw new CancellationException();
    }

    private boolean easy(int i, int k) {
        if (easy[i]) return true;
        double[] need = needs[i][k];
        if (need == null || pads[i].pool || pads[i].web) return false;
        for (int r = 0; r < need.length; r++) if (need[r] > floors[i][r / COUNT]) return false;
        return easy[i] = true;
    }

    private long take(int i, int k, double[] made, Set<Long> good) {
        long taken = 0;
        Set<Long> asked = again.get(i);
        for (Way w : ways[i]) {
            int most = k - pads[w.to].toGoal;
            for (int n = 1; n <= most; n++) {
                int bit = Math.min(LAST_BIT, n);
                boolean walk = (w.walk >>> bit & 1L) != 0;
                if (!walk && (w.jump >>> bit & 1L) == 0) continue;
                double[] then = needs[w.to][k - n];
                if (then == null || needs[i][k - 1] != null && n < k && then == needs[w.to][k - n - 1] && (asked == null || !asked.contains(option(w.to, n)))) continue;
                if (good != null && !good.contains(option(w.to, n))) continue;
                if (pads[i].web) {
                    taken++;
                    if (freed(i, n, w.to, then, made)) join(i, k, made);
                    continue;
                }
                for (double[] grip : pads[i].ladder && !walk ? grips[i] : ANY) {
                    taken++;
                    if (made(i, kind(i, walk), n, w.to, then, grip, made)) join(i, k, made);
                }
            }
        }
        return taken;
    }

    private void join(int i, int k, double[] made) {
        double[] old = needs[i][k];
        if (old == null) {
            needs[i][k] = made.clone();
            return;
        }
        boolean own = old != needs[i][k - 1];
        for (int r = 0; r < made.length; r++) {
            if (made[r] >= old[r]) continue;
            if (!own) needs[i][k] = old = old.clone();
            own = true;
            old[r] = made[r];
        }
    }

    private boolean freed(int i, int n, int to, double[] then, double[] out) {
        ProofMap.Pad from = pads[i];
        double push = SLOWED * firsts[JUMP] + pushFlat[FLY][n - 1];
        double lead = SLOWED * fastest;
        for (int d = 0; d < SIDES; d++) {
            int row = d * COUNT;
            double need = rects[to][d] - push;
            for (int c = 0; c < COUNT; c++) need = Math.max(need, then[row + c] - push - pushSteep[FLY][n - 1] * LEADS[c]);
            if (need > ends[i][d] + lead + ROOM) return false;
            for (int g = 0; g < COUNT; g++) out[row + g] = Math.max(g == 0 ? need - lead : need, floors[i][d]);
        }
        return true;
    }

    private boolean soaked(Most from, int i, int ticks) {
        for (int w : soaks[i]) if (needs[w][ticks] != null && meets(from, needs[w][ticks])) return true;
        return false;
    }

    private boolean made(int i, int kind, int n, int to, double[] then, double[] grip, double[] out) {
        ProofMap.Pad from = pads[i];
        double[] floor = floors[i];
        Pull p = pulls[kind][n];
        ProofMap.Pad q = pads[to];
        double[] place = rects[to];
        int m = early(q, n);
        double[] less = m < n ? p.earlyLess : p.placeLess;
        double fast = map.fastest(from);
        for (int d = 0; d < SIDES; d++) {
            double most = Math.max(DX[d] * from.x0, DX[d] * from.x1) + Math.max(DZ[d] * from.z0, DZ[d] * from.z1);
            int row = d * COUNT;
            if (kind == GRIP) {
                double held = NONE;
                if (grip != null) {
                    most = Math.max(DX[d] * grip[0], DX[d] * grip[1]) + Math.max(DZ[d] * grip[2], DZ[d] * grip[3]);
                    held = Math.min(DX[d] * grip[0], DX[d] * grip[1]) + Math.min(DZ[d] * grip[2], DZ[d] * grip[3]) - ROOM;
                }
                double pull = HANG * (Math.abs(DX[d]) + Math.abs(DZ[d]));
                double need = m == 0 ? place[d] : place[d] - pushFlat[GRIP][m] - pull * flat[GRIP][m];
                for (int c = 0; c < COUNT; c++) {
                    need = Math.max(need, then[row + c] - pushFlat[GRIP][n] - pushSteep[GRIP][n] * LEADS[c] - pull * (flat[GRIP][n] + steep[GRIP][n] * LEADS[c]));
                }
                if (need > most + ROOM) return false;
                for (int g = 0; g < COUNT; g++) out[row + g] = Math.max(Math.max(need, held), floor[d]);
                continue;
            }
            most += map.past(from);
            for (int g = 0; g < COUNT; g++) {
                int at = row + p.at[g];
                double next = then[at] + p.share[g] * (then[at + 1] - then[at]);
                double need = Math.max(place[d] - less[g], next - p.less[g]);
                if (kind == SWIM) need -= LEADS[g] * stream;
                if (need > most + LEADS[g] * fast) return false;
                out[row + g] = Math.max(need, floor[d]);
            }
        }
        return true;
    }

    static final class Look {
        final ProofSet set;
        final double[] place = new double[SIDES];
        final double[] speed = new double[4];

        Look(ProofSet set) {
            this.set = set;
            for (int d = 0; d < SIDES; d++) place[d] = set.support(DX[d], DZ[d], 0.0);
            for (int a = 0; a < 4; a++) speed[a] = Math.max(0.0, set.supportSpeed(DX[2 * a], DZ[2 * a]));
        }

        double most(int d, double lead) {
            double out = Math.max(place[d], set.support(DX[d], DZ[d], lead));
            if ((d & 1) == 0) return out;
            return Math.max(out, place[d] + lead * HALF_ROOT * Math.max(speed[d >> 1], speed[(d >> 1) + 1 & 3]));
        }

        boolean reaches(int d, double lead, double need) {
            if (place[d] >= need) return true;
            double rough = place[d] + lead * ((d & 1) == 0 ? speed[d >> 1] : HALF_ROOT * (speed[d >> 1] + speed[(d >> 1) + 1 & 3]));
            return rough >= need && most(d, lead) >= need;
        }
    }

    static final class Run {
        final double[] lead = new double[RUN];
        final double[] crept = new double[RUN];
        final double[] back = new double[RUN];
        final double[] more = new double[RUN];
        final double[] creptMore = new double[RUN];

        Run(int kind, int n, double first, double keep) {
            boolean ground = kind != FLY && kind != GRIP;
            double sneak = kind == SWIM ? first : SNEAK * first;
            for (int g = 0; g < RUN; g++) {
                double lead = RUNS[g];
                double back = 0.0;
                double more = 0.0;
                for (int j = n; j > 1; j--) {
                    lead = Math.max(0.0, lead * AIR_KEEP - 1.0);
                    back = 1.0 + back * AIR_KEEP;
                    more += AIR * Math.max(lead, back);
                }
                double free = Math.max(0.0, lead * keep - 1.0);
                double held = ground ? lead * keep : free;
                this.back[g] = 1.0 + back * keep;
                this.lead[g] = free;
                this.crept[g] = held;
                this.more[g] = more + first * Math.max(free, this.back[g]);
                this.creptMore[g] = ground ? more + sneak * Math.max(held, this.back[g]) : this.more[g];
            }
        }
    }

    static final class Most {
        final double[] rows = new double[SIDES * COUNT];
        final double[] speeds = new double[SIDES];
        final double[] runs = new double[4 * RUN];

        double run(int e, double lead) {
            double rest = rows[((2 * e + 4) % SIDES) * COUNT];
            if (lead <= 0.0) return rest;
            int row = e * RUN;
            if (lead <= RUNS[0]) return rest + lead / RUNS[0] * (runs[row] - rest);
            int at = 0;
            while (at < RUN - 2 && RUNS[at + 1] < lead) at++;
            double share = (lead - RUNS[at]) / (RUNS[at + 1] - RUNS[at]);
            if (share > 1.0) return runs[row + RUN - 1] + (lead - RUNS[RUN - 1]) * speeds[2 * e];
            return runs[row + at] + share * (runs[row + at + 1] - runs[row + at]);
        }

        double far(int d, double lead) {
            int at = below(lead);
            int row = d * COUNT;
            double share = Math.min(1.0, (lead - LEADS[at]) / (LEADS[at + 1] - LEADS[at]));
            double over = Math.max(0.0, lead - LEADS[COUNT - 1]);
            return Math.min(rows[row] + lead * speeds[d], rows[row + at] + share * (rows[row + at + 1] - rows[row + at]) + over * speeds[d]);
        }

        double after(Run run, int e, int g) {
            double back = far((2 * e + 4) % SIDES, run.back[g]);
            return Math.max(Math.max(run(e, run.lead[g]), back) + run.more[g], Math.max(run(e, run.crept[g]), back) + run.creptMore[g]);
        }

        void sharpen(double[] fastest) {
            for (int e = 0; e < 4; e++) speeds[2 * e] = Math.max(0.0, Math.min(speeds[2 * e], fastest[e]));
            for (int d = 1; d < SIDES; d += 2) speeds[d] = Math.min(speeds[d], HALF_ROOT * (speeds[d - 1] + speeds[(d + 1) % SIDES]));
        }

        void close() {
            for (int e = 0; e < 4; e++) {
                double rest = rows[((2 * e + 4) % SIDES) * COUNT];
                for (int g = 0; g < RUN; g++) runs[e * RUN + g] = Math.min(runs[e * RUN + g], rest + RUNS[g] * speeds[2 * e]);
            }
        }

        Most() {
            Arrays.fill(rows, NONE);
        }

        Most faster(double push) {
            Most out = new Most();
            for (int r = 0; r < rows.length; r++) out.rows[r] = rows[r] < ExactBackReason.LOT ? rows[r] + LEADS[r % COUNT] * push : rows[r];
            for (int d = 0; d < SIDES; d++) out.speeds[d] = speeds[d] < ExactBackReason.LOT ? speeds[d] + push : speeds[d];
            for (int g = 0; g < runs.length; g++) out.runs[g] = runs[g] < ExactBackReason.LOT ? runs[g] + RUNS[g % RUN] * push : runs[g];
            return out;
        }

        Most rounded() {
            Most out = new Most();
            for (int r = 0; r < rows.length; r++) out.rows[r] = rows[r] - 1.0e-9;
            for (int d = 0; d < SIDES; d++) out.speeds[d] = speeds[d] - 1.0e-9;
            for (int g = 0; g < runs.length; g++) out.runs[g] = runs[g] - 1.0e-9;
            return out;
        }

        Most rising() {
            Most out = new Most();
            for (int d = 0; d < SIDES; d++) {
                double least = ExactBackReason.LOT;
                for (int r = (d + 1) * COUNT - 1; r >= d * COUNT; r--) out.rows[r] = least = Math.min(least, rows[r]);
            }
            System.arraycopy(speeds, 0, out.speeds, 0, SIDES);
            System.arraycopy(runs, 0, out.runs, 0, runs.length);
            return out;
        }

        boolean covers(Most o) {
            for (int r = 0; r < rows.length; r++) if (rows[r] < o.rows[r] && rows[r] < ExactBackReason.LOT) return false;
            for (int d = 0; d < SIDES; d++) if (speeds[d] < o.speeds[d] && speeds[d] < ExactBackReason.LOT) return false;
            for (int g = 0; g < runs.length; g++) if (runs[g] < o.runs[g] && runs[g] < ExactBackReason.LOT) return false;
            return true;
        }

    }

    private static Most most(Look look) {
        Most out = new Most();
        for (int d = 0; d < SIDES; d++) {
            for (int c = 0; c < COUNT; c++) out.rows[d * COUNT + c] = look.most(d, LEADS[c]);
            out.speeds[d] = (d & 1) == 0 ? look.speed[d >> 1] : HALF_ROOT * (look.speed[d >> 1] + look.speed[(d >> 1) + 1 & 3]);
        }
        for (int e = 0; e < 4; e++) {
            int back = (2 * e + 4) % SIDES;
            for (int g = 0; g < RUN; g++) out.runs[e * RUN + g] = Math.max(look.place[back], look.set.support(DX[back], DZ[back], -RUNS[g]));
        }
        out.close();
        return out;
    }

    private static int early(ProofMap.Pad to, int n) {
        return n > 1 && to.plain() ? n - 1 : n;
    }

    static final class Push {
        final int[] at = new int[COUNT];
        final double[] share = new double[COUNT];
        final double[] over = new double[COUNT];
        final double[] lead = new double[COUNT];
        final double[] more = new double[COUNT];
        int earlyAt;
        double earlyShare;
        double earlyOver;
        double early;
        double earlyMore;
    }

    private Push push(int kind, int n, int m) {
        Push out = new Push();
        for (int c = 0; c < COUNT; c++) {
            double lead = flat[kind][n] + LEADS[c] * steep[kind][n];
            out.lead[c] = lead;
            out.at[c] = below(lead);
            out.share[c] = Math.min(1.0, (lead - LEADS[out.at[c]]) / (LEADS[out.at[c] + 1] - LEADS[out.at[c]]));
            out.over[c] = Math.max(0.0, lead - LEADS[COUNT - 1]);
            out.more[c] = pushFlat[kind][n] + LEADS[c] * pushSteep[kind][n];
        }
        out.early = m == 0 ? 0.0 : flat[kind][m];
        out.earlyAt = below(out.early);
        out.earlyShare = Math.min(1.0, (out.early - LEADS[out.earlyAt]) / (LEADS[out.earlyAt + 1] - LEADS[out.earlyAt]));
        out.earlyOver = Math.max(0.0, out.early - LEADS[COUNT - 1]);
        out.earlyMore = m == 0 ? 0.0 : pushFlat[kind][m];
        return out;
    }

    private static int below(double lead) {
        int at = 0;
        while (at < COUNT - 2 && LEADS[at + 1] < lead) at++;
        return at;
    }

    static boolean falls(Most from, Push p, double[] need, int sides) {
        double[] rows = from.rows;
        for (int d = 0, row = 0; d < SIDES; d++, row += COUNT) {
            if ((sides >>> d & 1) == 0) continue;
            double own = from.speeds[d];
            double rest = rows[row];
            for (int c = COUNT - 1; c >= 0; c--) {
                double least = need[row + c] - (p.more[c] + ROOM);
                if (rest + p.lead[c] * own < least) return true;
                double low = rows[row + p.at[c]];
                if (low + p.share[c] * (rows[row + p.at[c] + 1] - low) + p.over[c] * own < least) return true;
            }
        }
        return false;
    }

    Push pushed(int kind, int n, int to) {
        return pushes[kind][2 * n + n - early(pads[to], n)];
    }

    double past(int to) {
        return pads[to].touch() || pads[to].goal ? ROOM : map.past(pads[to]);
    }

    double keep(int kind, int n) {
        return n > 1 ? AIR_KEEP : keeps[kind];
    }

    private Most after(Most from, int kind, int n, int to, double[] need) {
        ProofMap.Pad q = pads[to];
        Push p = pushed(kind, n, to);
        if (falls(from, p, need, EVERY_SIDE)) return null;
        double[] rows = from.rows;
        for (int d = 0; d < SIDES; d++) {
            int row = d * COUNT;
            double speed = from.speeds[d];
            double low = rows[row + p.earlyAt];
            double early = Math.min(rows[row] + p.early * speed, low + p.earlyShare * (rows[row + p.earlyAt + 1] - low) + p.earlyOver * speed);
            if (early + p.earlyMore < rects[to][d] - ROOM) return null;
        }
        Most out = new Most();
        double past = past(to);
        double keep = keep(kind, n);
        double[] quick = RUNNING ? quick(from, kind, n, to, q.touch() || q.goal) : null;
        for (int d = 0; d < SIDES; d++) {
            int row = d * COUNT;
            double own = from.speeds[d];
            out.speeds[d] = steep[kind][n] * own + pushSteep[kind][n];
        }
        if (quick != null) {
            out.sharpen(quick);
        }
        for (int d = 0; d < SIDES; d++) {
            int row = d * COUNT;
            double own = from.speeds[d];
            double speed = out.speeds[d];
            double place = ends[to][d] + (RUNNING ? Math.min(past, ROOM + speed / keep) : past);
            for (int c = 0; c < COUNT; c++) {
                double low = rows[row + p.at[c]];
                double far = Math.min(rows[row] + p.lead[c] * own, low + p.share[c] * (rows[row + p.at[c] + 1] - low) + p.over[c] * own);
                out.rows[row + c] = Math.min(place + LEADS[c] * speed, far + p.more[c]);
            }
        }
        if (quick == null) return out;
        for (int e = 0; e < 4; e++) for (int g = 0; g < RUN; g++) out.runs[e * RUN + g] = from.after(runs[kind][n], e, g);
        out.close();
        return out;
    }

    private double[] quick(Most from, int kind, int n, int to, boolean inside) {
        double[] out = new double[4];
        for (int e = 0; e < 4; e++) {
            double edge = ends[to][2 * e] + ROOM;
            double before = n > 1 ? steep[kind][n - 1] * from.speeds[2 * e] + pushSteep[kind][n - 1] : from.speeds[2 * e];
            for (int g = 0; g < RUN; g++) before = Math.min(before, ((n > 1 ? from.after(runs[kind][n - 1], e, g) : from.runs[e * RUN + g]) + edge) / RUNS[g]);
            out[e] = n > 1 ? AIR_KEEP * (Math.max(0.0, before) + AIR) : keeps[kind] * (Math.max(0.0, before) + firsts[kind]);
            if (inside) for (int g = 0; g < RUN; g++) out[e] = Math.min(out[e], (from.after(runs[kind][n], e, g) + edge) / RUNS[g]);
        }
        return out;
    }

    private static boolean meets(Most most, double[] need) {
        for (int r = 0; r < need.length; r++) if (most.rows[r] < need[r] - ROOM) return false;
        return true;
    }

    static double gripped(double[][] grips, int d) {
        if (grips == null) return -NONE;
        double most = NONE;
        for (double[] g : grips) most = Math.max(most, Math.max(DX[d] * g[0], DX[d] * g[1]) + Math.max(DZ[d] * g[2], DZ[d] * g[3]));
        return most;
    }

    static double hanging(int d) {
        return HANG * (Math.abs(DX[d]) + Math.abs(DZ[d]));
    }

    private static Most held(Most from, double[][] grips) {
        Most out = new Most();
        for (int d = 0; d < SIDES; d++) {
            double most = gripped(grips, d);
            most = Math.min(most, from.rows[d * COUNT]);
            out.speeds[d] = Math.min(from.speeds[d] + AIR, hanging(d));
            for (int c = 0; c < COUNT; c++) out.rows[d * COUNT + c] = Math.min(from.rows[d * COUNT + c] + LEADS[c] * AIR, most + LEADS[c] * out.speeds[d]);
        }
        for (int e = 0; e < 4; e++) for (int g = 0; g < RUN; g++) out.runs[e * RUN + g] = from.runs[e * RUN + g] + RUNS[g] * AIR;
        out.close();
        return out;
    }

    private final class Chain {
        final StringBuilder told;
        int left;
        Most reason;

        Chain(int tries, StringBuilder told) {
            left = tries;
            this.told = told;
        }

        boolean ends(Most from, int i, int ticks) {
            if (pads[i].goal || pads[i].pool && !(WADES && swims) || pads[i].web || soaked(from, i, ticks)) return true;
            if (told == null && arrivals[i][ticks].under(from)) return true;
            reason = failures[i][ticks].over(from);
            if (reason != null) return false;
            if (left < 0) return true;
            boolean ladder = pads[i].ladder;
            boolean wet = pads[i].pool && stream > 0.0;
            Most start = wet ? from.faster(stream) : from;
            Most slide = ladder ? held(from, null) : start;
            Most climb = ladder ? held(from, grips[i]) : start;
            int won = told == null && AGAIN ? arrivals[i][ticks].won : -1;
            if (won >= 0) {
                Way w = ways[i][won / SPAN];
                int n = won % SPAN;
                boolean walks = w.walks(n);
                if (--left < 0) return true;
                Most then = after(walks ? slide : climb, kind(i, walks), n, w.to, needs[w.to][ticks - n]);
                if (then != null && meets(then, needs[w.to][ticks - n]) && ends(then, w.to, ticks - n)) {
                    if (left >= 0) arrivals[i][ticks].keep(from);
                    return true;
                }
            }
            ExactBackReason slides = new ExactBackReason(ExactBackField.this, slide);
            ExactBackReason climbs = ladder ? new ExactBackReason(ExactBackField.this, climb) : slides;
            for (int j = 0; j < ways[i].length; j++) {
                Way w = ways[i][j];
                int widest = kind(i, w.jump == 0);
                int first = ExactBackOpen.first(w.walk | w.jump);
                for (int n = ticks - pads[w.to].toGoal; n >= first; n--) {
                    n = ExactBackOpen.last(w.walk | w.jump, n);
                    if (n >= first) n = open(slides, climbs, widest, w.to, ticks, n, first);
                    if (n < 1) break;
                    if (!w.takes(n)) continue;
                    double[] need = needs[w.to][ticks - n];
                    boolean walks = w.walks(n);
                    int kind = kind(i, walks);
                    if ((walks ? slides : climbs).skips(kind, n, w.to, need)) continue;
                    if (--left < 0) return true;
                    Most then = after(walks ? slide : climb, kind, n, w.to, need);
                    Most refused = null;
                    if (then != null && meets(then, need)) {
                        if (ends(then, w.to, ticks - n)) {
                            if (left >= 0) arrivals[i][ticks].keep(from, j * SPAN + n);
                            if (told != null) told.insert(0, name(w.to, n, !walks));
                            return true;
                        }
                        refused = reason;
                    }
                    (walks ? slides : climbs).fails(kind, n, w.to, need, then, refused);
                }
            }
            if (ladder) {
                ExactBackReason both = new ExactBackReason(ExactBackField.this, from);
                both.hangs(slide, null, slides.limit);
                both.hangs(climb, grips[i], climbs.limit);
                reason = both.limit;
            } else {
                reason = wet ? slides.limit.faster(-stream) : slides.limit;
            }
            if (soaks[i].length > 0) {
                ExactBackReason dry = new ExactBackReason(ExactBackField.this, from);
                dry.under(reason);
                for (int w : soaks[i]) if (needs[w][ticks] != null) dry.misses(needs[w][ticks]);
                reason = dry.limit;
            }
            failures[i][ticks].keep(reason);
            if (CHECKED) check(from, i, ticks);
            return false;
        }

        private void check(Most from, int i, int ticks) {
            if (!reason.faster(1.0e-9).covers(from)) throw new IllegalStateException("a reason that does not hold for its own start");
            Most start = pads[i].pool ? reason.rising().faster(stream) : reason.rising();
            Most slide = pads[i].ladder ? held(start, null) : start;
            Most climb = pads[i].ladder ? held(start, grips[i]) : start;
            for (Way w : ways[i]) {
                for (int n = ticks - pads[w.to].toGoal; n >= 1; n--) {
                    double[] need = needs[w.to][ticks - n];
                    if (!w.takes(n) || need == null) continue;
                    Most then = after(w.walks(n) ? slide : climb, kind(i, w.walks(n)), n, w.to, need);
                    if (then != null && meets(then, need) && failures[w.to][ticks - n].over(then.rounded()) == null) throw new IllegalStateException("a reason that lets a way through");
                }
            }
        }
    }

    private static final class Memory {
        final AtomicReferenceArray<Most> kept = new AtomicReferenceArray<Most>(KEPT);
        final AtomicInteger next = new AtomicInteger();
        volatile int won = -1;
        volatile int near = -1;

        void keep(Most most, int way) {
            won = way;
            keep(most);
        }

        void keep(Most most) {
            kept.set((next.getAndIncrement() & Integer.MAX_VALUE) % KEPT, most);
        }

        Most over(Most most) {
            for (int k = 0; k < KEPT; k++) {
                Most own = kept.get(k);
                if (own == null) return null;
                if (own.covers(most)) return own;
            }
            return null;
        }

        boolean under(Most most) {
            for (int k = 0; k < KEPT; k++) {
                Most own = kept.get(k);
                if (own == null) return false;
                if (most.covers(own)) return true;
            }
            return false;
        }
    }

    private static Memory[][] memories(int pads, int ticks) {
        Memory[][] out = new Memory[pads][ticks];
        for (Memory[] row : out) for (int t = 0; t < ticks; t++) row[t] = new Memory();
        return out;
    }

    private static final class Asked {
        final ProofNode node;
        final Look look;
        final double low;
        final double high;
        final double slow;
        final double fast;
        final boolean ground;
        final int soil;
        final boolean trips;
        final int ticks;
        final ExactBackOpen.Tops tops;

        Asked(ProofNode node, Look look, int soil, boolean trips, int ticks, ExactBackOpen.Tops tops) {
            this.node = node;
            this.look = look;
            low = node.low;
            high = node.high;
            slow = node.slow;
            fast = node.fast;
            ground = node.ground;
            this.soil = soil;
            this.trips = trips;
            this.ticks = ticks;
            this.tops = tops;
        }

        private Asked(Asked from) {
            node = null;
            look = null;
            low = from.low;
            high = from.high;
            slow = from.slow;
            fast = from.fast;
            ground = from.ground;
            soil = from.soil;
            trips = from.trips;
            ticks = from.ticks;
            tops = null;
        }

        Asked kind() {
            return new Asked(this);
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Asked)) return false;
            Asked o = (Asked) other;
            return low == o.low && high == o.high && slow == o.slow && fast == o.fast && ground == o.ground && soil == o.soil && trips == o.trips && ticks == o.ticks;
        }

        @Override
        public int hashCode() {
            int out = Double.hashCode(low) * 31 + Double.hashCode(high);
            out = (out * 31 + Double.hashCode(slow)) * 31 + Double.hashCode(fast);
            return ((out * 31 + ticks) * 31 + soil) * 4 + (ground ? 2 : 0) + (trips ? 1 : 0);
        }

        int kind(boolean jump) {
            return node.ground ? 2 * soil + (jump ? JUMP : WALK) : FLY;
        }
    }

    private int open(ExactBackReason a, ExactBackReason b, int kind, int to, int ticks, int most, int first) {
        int size = most;
        while (most >= first) {
            int least = Math.max(first, most - size + 1);
            double[] need = needs[to][ticks - least];
            if (need == null || a.skips(kind, most, to, need) && (a == b || b.skips(kind, most, to, need))) {
                most = least - 1;
                size *= 2;
            } else if (least == most) {
                return most;
            } else {
                size = (most - least + 1) / 2;
            }
        }
        return 0;
    }

    private boolean linked(Asked a, Chain chain) {
        int ticksLeft = a.ticks;
        Most first = most(a.look);
        Memory failed = memory(failedNodes, a);
        Memory arrived = memory(arrivedNodes, a);
        if (chain.told == null && arrived.under(first)) return true;
        if (failed.over(first) != null) return false;
        int won = chain.told == null && AGAIN ? arrived.won : -1;
        if (won >= 0) {
            int i = won / SPAN;
            int n = won % SPAN;
            boolean jump = (a.tops.jumps(i, a.node) >>> Math.min(LAST_BIT, n) & 1L) != 0;
            double[] need = needs[i][ticksLeft - n];
            if (--chain.left < 0) return true;
            Most then = after(first, a.kind(jump), n, i, need);
            if (then != null && meets(then, need) && chain.ends(then, i, ticksLeft - n)) {
                if (chain.left >= 0) arrived.keep(first);
                return true;
            }
        }
        ExactBackReason reasons = new ExactBackReason(this, first);
        ExactBackOpen.Tops tops = a.tops;
        for (int k = 0; k < tops.at.length; k++) {
            int i = tops.at[k];
            ProofMap.Pad p = pads[i];
            if (p.toGoal > ticksLeft) break;
            if ((p.touch() || p.goal) && ProofMap.holds(p, a.node, -FAR, FAR, -FAR, FAR) && (p.goal || p.pool && !swims || needs[i][ticksLeft] != null)) {
                if (!ProofMap.holds(p, a.node, -first.rows[4 * COUNT], first.rows[0], -first.rows[6 * COUNT], first.rows[2 * COUNT])) {
                    reasons.beside(p);
                } else if (p.goal || p.pool && !swims) {
                    return true;
                } else if (!meets(first, needs[i][ticksLeft])) {
                    reasons.misses(needs[i][ticksLeft]);
                } else if (chain.ends(first, i, ticksLeft)) {
                    if (chain.left >= 0) arrived.keep(first);
                    return true;
                } else {
                    reasons.under(chain.reason);
                }
            }
            int most = ticksLeft - p.toGoal;
            if (most < 1) continue;
            long walks = tops.walk[k];
            long jumps = tops.jump[k];
            if (p.web) {
                long[] caught = leads(i, a.node, a.trips);
                walks = caught[0];
                jumps = caught[1];
            }
            if ((walks | jumps) == 0) continue;
            int widest = a.kind(jumps != 0);
            int early = ExactBackOpen.first(walks | jumps);
            for (int n = most; n >= early; n--) {
                n = ExactBackOpen.last(walks | jumps, n);
                if (n >= early) n = open(reasons, reasons, widest, i, ticksLeft, n, early);
                if (n < 1) break;
                int bit = Math.min(LAST_BIT, n);
                boolean jump = (jumps >>> bit & 1L) != 0;
                double[] need = needs[i][ticksLeft - n];
                if (!jump && (walks >>> bit & 1L) == 0) continue;
                if (reasons.skips(a.kind(jump), n, i, need)) continue;
                if (--chain.left < 0) return true;
                Most then = after(first, a.kind(jump), n, i, need);
                Most refused = null;
                if (then != null && meets(then, need)) {
                    if (chain.ends(then, i, ticksLeft - n)) {
                        if (chain.left >= 0) arrived.keep(first, i * SPAN + n);
                        if (chain.told != null) chain.told.insert(0, name(i, n, jump));
                        return true;
                    }
                    refused = chain.reason;
                }
                reasons.fails(a.kind(jump), n, i, need, then, refused);
            }
        }
        if (CHECKED && !reasons.limit.covers(first)) throw new IllegalStateException("a reason that does not hold for its own node");
        failed.keep(reasons.limit);
        return false;
    }

    private static Memory memory(Map<Asked, Memory> all, Asked asked) {
        Memory out = all.get(asked);
        if (out != null) return out;
        if (all.size() >= MOST_KINDS) all.clear();
        Memory made = new Memory();
        Memory other = all.putIfAbsent(asked.kind(), made);
        return other == null ? made : other;
    }

    String way(ProofNode node, int ticksLeft) {
        Look look = new Look(node.set);
        int soil = node.ground ? soil(-look.place[4], look.place[0], -look.place[6], look.place[2], node.low, node.high) : 0;
        boolean trips = map.trips(node, -look.place[4], look.place[0], -look.place[6], look.place[2]);
        Chain chain = new Chain(WAY, new StringBuilder());
        boolean found = linked(new Asked(node, look, soil, trips, ticksLeft, open.tops(node, trips, ticksLeft)), chain);
        return " tries " + (WAY - chain.left) + (found ? chain.told : " none");
    }

    private String name(int i, int n, boolean jump) {
        ProofMap.Pad p = pads[i];
        String fast = p.slime && !p.goal ? String.format(java.util.Locale.ROOT, "{%.2f..%.2f}", p.slowest, p.swiftest) : "";
        return String.format(java.util.Locale.ROOT, " %s%d>%s[%.2f..%.2f %.3f..%.3f %.2f..%.2f]%s", jump ? "j" : "w", n, p.goal ? "GOAL" : p.ladder ? "ladder" : p.web ? "web" : p.pool ? "pool" : p.slime ? "slime" : "", p.x0, p.x1, p.low, p.high, p.z0, p.z1, fast);
    }

    private boolean unlinked(Asked asked) {
        long funds = budget.get();
        int allowed = STEADY ? CHAIN : (int) Math.min(CHAIN, LEAST + Math.max(0L, funds) / DOLE);
        Chain chain = new Chain(allowed, null);
        boolean refused = !linked(asked, chain);
        int spent = allowed - chain.left;
        long change = TRICKLE - spent + (refused && spent > LEAST ? WORTH : 0);
        if (funds + change <= MOST_FUNDS) budget.addAndGet(change);
        if (chain.left < 0 && YIELDS) memory(arrivedNodes, asked).keep(most(asked.look));
        return refused;
    }

    @Override
    public boolean dead(ProofNode node, int ticksLeft) {
        if (ticksLeft > horizon) return false;
        return CHAIN > 0 ? unlinked(asked(node, ticksLeft)) : rough(node, ticksLeft);
    }

    private Asked asked(ProofNode node, int ticksLeft) {
        Look look = new Look(node.set);
        double x0 = -look.place[4];
        double x1 = look.place[0];
        double z0 = -look.place[6];
        double z1 = look.place[2];
        int soil = node.ground ? soil(x0, x1, z0, z1, node.low, node.high) : 0;
        boolean trips = map.trips(node, x0, x1, z0, z1);
        return new Asked(node, look, soil, trips, ticksLeft, open.tops(node, trips, ticksLeft));
    }

    @Override
    public boolean rough(ProofNode node, int ticksLeft) {
        if (ticksLeft > horizon) return false;
        Asked asked = asked(node, ticksLeft);
        Look look = asked.look;
        double x0 = -look.place[4];
        double x1 = look.place[0];
        double z0 = -look.place[6];
        double z1 = look.place[2];
        ExactBackOpen.Tops tops = asked.tops;
        Memory arrived = memory(arrivedNodes, asked);
        int near = arrived.near;
        if (near >= 0) {
            int i = near / SPAN;
            int n = near % SPAN;
            if (lands(look, asked.kind((tops.jumps(i, node) >>> Math.min(LAST_BIT, n) & 1L) != 0), n, i, needs[i][ticksLeft - n])) return false;
        }
        for (int k = 0; k < tops.at.length; k++) {
            int i = tops.at[k];
            ProofMap.Pad p = pads[i];
            if (p.toGoal > ticksLeft) break;
            if ((p.touch() || p.goal) && ProofMap.holds(p, node, x0, x1, z0, z1)) {
                if (p.goal || p.pool && !swims) return false;
                if (needs[i][ticksLeft] != null && meets(look, needs[i][ticksLeft])) return false;
            }
            int most = ticksLeft - p.toGoal;
            if (most < 1) continue;
            long walks = tops.walk[k];
            long jumps = tops.jump[k];
            if (p.web) {
                long[] caught = leads(i, node, asked.trips);
                walks = caught[0];
                jumps = caught[1];
            }
            long any = (walks | jumps) & ~1L;
            if (any == 0) continue;
            if (any > 0) most = Math.min(most, LAST_BIT - Long.numberOfLeadingZeros(any));
            int kind = asked.kind(jumps != 0);
            for (int n = most; n >= 1; n--) {
                n = ExactBackOpen.last(any, n);
                if (n < 1) break;
                int bit = Math.min(LAST_BIT, n);
                if (!open.within(look, asked.kind(false), kind, n, rects[i])) break;
                double[] then = needs[i][ticksLeft - n];
                if (then == null) continue;
                if (!lands(look, asked.kind((jumps >>> bit & 1L) != 0), n, i, then)) continue;
                arrived.near = i * SPAN + n;
                return false;
            }
        }
        return true;
    }


    static boolean meets(Look look, double[] need) {
        for (int d = 0; d < SIDES; d++) {
            for (int g = 0; g < COUNT; g++) if (!look.reaches(d, LEADS[g], need[d * COUNT + g] - ROOM)) return false;
        }
        return true;
    }

    boolean near(Look look, int kind, int n, int to) {
        double[] place = rects[to];
        for (int d = 0; d < SIDES; d += 2) if (!look.reaches(d, flat[kind][n], place[d] - pushFlat[kind][n] - ROOM)) return false;
        return true;
    }

    boolean lands(Look look, int kind, int n, int to, double[] then) {
        double[] place = rects[to];
        int m = early(pads[to], n);
        double lead = m == 0 ? 0.0 : flat[kind][m];
        double push = m == 0 ? ROOM : pushFlat[kind][m] + ROOM;
        for (int d = 0; d < SIDES; d++) if (!look.reaches(d, lead, place[d] - push)) return false;
        double a = flat[kind][n];
        double b = steep[kind][n];
        for (int c = COUNT - 1; c >= 0; c--) {
            double far = a + b * LEADS[c];
            double less = pushFlat[kind][n] + pushSteep[kind][n] * LEADS[c] + ROOM;
            for (int d = 0; d < SIDES; d++) if (!look.reaches(d, far, then[d * COUNT + c] - less)) return false;
        }
        return true;
    }
}

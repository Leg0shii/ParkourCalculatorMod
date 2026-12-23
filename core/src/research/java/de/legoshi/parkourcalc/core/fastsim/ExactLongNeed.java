package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

final class ExactLongNeed {

    static final int NEVER = ExactLong.NEVER;
    private static final int TICKS = 140;
    private static final double SIDE = Double.parseDouble(System.getProperty("pkc.long.side", "0.9"));
    private static final double WIDE = 1.0 + 2 * ProofRuleLines.HALF;
    private static final double RUNG = (0.2D - 0.08D) * 0.9800000190734863D / 2.0;
    private static final double HALF = ProofRuleLines.HALF;
    private static final double HEIGHT = 1.8F;
    private static final double STEP = 0.6F;
    private static final double EPS = 1.0e-6;
    private static final double[] LIFTS = {0.0, 0.2, 0.45, 0.8, 1.4, 4.0};
    private static final double FALL = 0.1;
    private static final double FAR = 24.0;
    private static final int GROUP = 4;
    private static final double CREDIT = 11.2;
    private static final int STAND = 0;
    private static final int BLIP = 1;
    private static final int BOUNCE = 2;
    private static final int RUNGS = 3;
    private static final int SWIM = 4;

    static final class Chain {
        final double[] y = new double[TICKS + 1];
        final double[] v = new double[TICKS + 1];
        final short[] under = new short[900];
        double top;

        Chain(double first, double second) {
            double vy = first;
            for (int k = 1; k <= TICKS; k++) {
                if (Math.abs(vy) < 0.005D) vy = 0.0D;
                v[k] = vy;
                y[k] = y[k - 1] + vy;
                top = Math.max(top, y[k]);
                vy = k == 1 && !Double.isNaN(second) ? second : (vy - 0.08D) * 0.9800000190734863D;
            }
            int k = 1;
            for (int i = 0; i < under.length; i++) {
                while (k <= TICKS && !(v[k] < 0.0D && y[k] <= top - i * 0.1 + EPS)) k++;
                under[i] = (short) k;
            }
        }

        int below(double rise) {
            int k = under[(int) Math.max(0.0, Math.min(under.length - 1, (top - rise) * 10.0))];
            while (k <= TICKS && !(v[k] < 0.0D && y[k] <= rise + EPS)) k++;
            return k;
        }

        int lands(double low, double high, double level) {
            double start = Math.max(low, level - top);
            if (start > high + EPS) return NEVER;
            int k = below(level - start);
            return k <= TICKS ? k : NEVER;
        }
    }

    private static final class Reach {
        final double[] at = new double[TICKS + 3];
        final short[] first = new short[1000];

        void index() {
            int k = 0;
            for (int i = 0; i < first.length; i++) {
                while (k < at.length && at[k] < i * 0.05) k++;
                first[i] = (short) k;
            }
        }

        int when(double gap) {
            int k = first[(int) Math.min(first.length - 1, gap * 20.0)];
            while (k < at.length && at[k] < gap) k++;
            return k < at.length ? k : NEVER;
        }
    }

    static final class Spot {
        final int kind;
        final double x0;
        final double x1;
        final double z0;
        final double z1;
        final double low;
        final double high;
        final double speed;
        int bumps;
        final boolean slick;
        volatile int need = NEVER;
        Reach reach;
        boolean done;

        Spot(int kind, double x0, double x1, double z0, double z1, double low, double high, double speed, int bumps, boolean slick) {
            this.kind = kind;
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
            this.low = low;
            this.high = high;
            this.speed = speed;
            this.bumps = bumps;
            this.slick = slick;
        }

        double gap(double a0, double a1, double c0, double c1) {
            double dx = Math.max(0.0, Math.max(x0 - a1, a0 - x1));
            double dz = Math.max(0.0, Math.max(z0 - c1, c0 - z1));
            return dx == 0.0 ? dz : dz == 0.0 ? dx : Math.sqrt(dx * dx + dz * dz);
        }
    }

    private static final Chain[] SLOW_FALL = {new Chain((0.0D - 0.08D) * 0.9800000190734863D, Double.NaN)};
    private final Chain jump;
    private final Chain walk = SLOW_FALL[0];
    private final Chain climb = new Chain((0.2D - 0.08D) * 0.9800000190734863D, Double.NaN);
    private final Chain slide = new Chain(-0.15D, (-0.15D - 0.08D) * 0.9800000190734863D);
    private final Map<Long, Chain> chains = new ConcurrentHashMap<Long, Chain>();
    private final Reach stand = new Reach();
    private final Reach slick = new Reach();
    private final Reach rung = new Reach();
    private final Reach air = new Reach();
    private final Reach icyAir = new Reach();
    private final Reach icyStand = new Reach();
    private final int limit;
    private final int cx;
    private final int cz;
    private final int nx;
    private final int nz;
    private final Spot[][] columns;
    private final int[] columnNeed;
    private final int[] columnMost;
    private final int[] soonest = new int[2 * (int) FAR + 4];
    private final int[] icySoonest = new int[2 * (int) FAR + 4];
    private final Chain smack;
    private final int[] plain = new int[2 * (int) FAR + 4];
    private final boolean[] icy;
    private int[] coarse;
    private int gx;
    private int gz;
    private final Map<ExactLong.Key, Integer> cells = new ConcurrentHashMap<ExactLong.Key, Integer>();
    private final List<Spot> spots = new ArrayList<Spot>();
    private double[][][] near;
    private final int by;
    private final int wy;
    private final int bx;
    private final int bz;
    private final int wx;
    private final int wz;
    private final double[] drop = new double[2 * (int) FAR + 4];
    int settled;
    final java.util.concurrent.atomic.LongAdder asked = new java.util.concurrent.atomic.LongAdder();
    java.util.function.Consumer<String> say;

    ExactLongNeed(FastWorld[] worlds, FastPlayer constants, ProofSearch.Goal goal, int limit, java.util.function.Consumer<String> say) {
        this.say = say;
        this.limit = limit;
        double leap = (double) 0.42F + (constants.jumpBoost > 0 ? (double) ((float) constants.jumpBoost * 0.1F) : 0.0);
        jump = new Chain(leap, Double.NaN);
        smack = new Chain((-leap - 0.08D) * 0.9800000190734863D, Double.NaN);
        reaches(constants);
        FastWorld any = worlds[0];
        bx = any.minX();
        bz = any.minZ();
        by = any.minY();
        wy = any.maxY() - by + 1;
        wx = any.maxX() - bx + 1;
        wz = any.maxZ() - bz + 1;
        cx = (int) Math.floor((bx - 1.0) / SIDE);
        cz = (int) Math.floor((bz - 1.0) / SIDE);
        nx = (int) Math.floor((bx + wx + 1.0) / SIDE) - cx + 1;
        nz = (int) Math.floor((bz + wz + 1.0) / SIDE) - cz + 1;
        collect(worlds);
        columns = columns();
        columnNeed = new int[columns.length];
        columnMost = new int[columns.length];
        for (int d = 0; d < soonest.length; d++) while (soonest[d] < slick.at.length - 1 && Math.max(slick.at[soonest[d]], Math.max(rung.at[soonest[d]], air.at[soonest[d]])) < d) soonest[d]++;
        for (int d = 0; d < plain.length; d++) while (plain[d] < stand.at.length - 1 && Math.max(stand.at[plain[d]], rung.at[plain[d]]) < d) plain[d]++;
        icy = new boolean[columns.length];
        for (int i = 0; i < columns.length; i++) if (columns[i] != null) for (Spot s : columns[i]) icy[i] |= s.slick;
        for (int d = 0; d < icySoonest.length; d++) while (icySoonest[d] < icyAir.at.length - 1 && Math.max(icyAir.at[icySoonest[d]], icyStand.at[icySoonest[d]]) < d) icySoonest[d]++;
        drops();
        if (say != null) {
            int[] kinds = new int[5];
            for (Spot p : spots) kinds[p.kind]++;
            say.accept("spots stand " + kinds[STAND] + " blip " + kinds[BLIP] + " bounce " + kinds[BOUNCE] + " rungs " + kinds[RUNGS] + " wet " + kinds[SWIM]);
        }
        settle(goal);
        for (int i = 0; i < columnNeed.length; i++) {
            columnNeed[i] = NEVER;
            if (columns[i] != null) for (Spot s : columns[i]) columnNeed[i] = Math.min(columnNeed[i], s.need);
        }
        gx = (nx + GROUP - 1) / GROUP;
        gz = (nz + GROUP - 1) / GROUP;
        coarse = new int[gx * gz];
        java.util.Arrays.fill(coarse, NEVER);
        for (int a = 0; a < nx; a++) for (int c = 0; c < nz; c++) coarse[a / GROUP * gz + c / GROUP] = Math.min(coarse[a / GROUP * gz + c / GROUP], columnNeed[a * nz + c]);
    }

    private void reaches(FastPlayer p) {
        double walk = 0.10000000149011612D * (1.0D + 0.20000000298023224D * Math.max(0, p.speed)) * 1.0001 * (1.0D + 0.30000001192092896D);
        double thrust = 0.0261;
        double ground = 0.6 * 0.91;
        double most = (ground * (walk + 0.2) + thrust) / (1.0 - ground * 0.91);
        fill(stand.at, most, walk + 0.2, 0.6 * 0.91, thrust, 0.0);
        double excess = (0.98 * 0.91 - ground) * (0.91 * most + walk + 0.2);
        fill(slick.at, most, walk + 0.2, 0.98 * 0.91, thrust, excess);
        rung.at[0] = 0.0;
        double v = 0.15 * Math.sqrt(2.0);
        for (int k = 1; k < rung.at.length; k++) {
            rung.at[k] = rung.at[k - 1] + v;
            v = v * 0.91 + thrust;
        }
        for (int k = 1; k < air.at.length; k++) {
            air.at[k] = air.at[k - 1] + most + 1.0e-3;
            icyAir.at[k] = air.at[k] + CREDIT * excess;
            icyStand.at[k] = slick.at[k] + CREDIT * excess;
        }
        icyAir.index();
        icyStand.index();
        stand.index();
        slick.index();
        rung.index();
        air.index();
    }

    private static void fill(double[] out, double pending, double leap, double ground, double thrust, double excess) {
        out[0] = 0.0;
        out[1] = Math.max(pending, pending * 0.91 + leap - 0.2);
        double v = pending * 0.91 + leap;
        double left = excess;
        double at = pending;
        for (int k = 2; k < out.length; k++) {
            at += v;
            out[k] = at;
            v = v * (k == 2 ? ground : 0.91) + thrust;
        }
        out[2] += CREDIT * left;
        for (int k = 3; k < out.length; k++) {
            out[k] += CREDIT * left;
            left *= 0.91;
        }
    }

    private void collect(FastWorld[] worlds) {
        Map<Double, Map<Long, double[]>> pads = new TreeMap<Double, Map<Long, double[]>>();
        List<int[]> ladders = new ArrayList<int[]>();
        near = new double[wx * wz * wy][][];
        List<double[]> tops = new ArrayList<double[]>();
        for (int x = 0; x < wx; x++) {
            for (int z = 0; z < wz; z++) {
                for (int y = worlds[0].minY(); y <= worlds[0].maxY(); y++) {
                    List<double[]> here = new ArrayList<double[]>();
                    BlockKind before = null;
                    for (FastWorld w : worlds) {
                        BlockKind kind = w.at(bx + x, y, bz + z);
                        if (kind == before) continue;
                        before = kind;
                        for (int q = 0; q < kind.boxCount; q++) {
                            double[] b = ProofRuleLines.box(kind, q, bx + x, y, bz + z);
                            here.add(new double[] {b[0], b[1], b[2], b[3], b[4], b[5], kind.has(BlockKind.SLIME) ? 1 : 0, kind.slipperiness > 0.6001F ? 1 : 0});
                        }
                        if (kind.has(BlockKind.LADDER)) ladders.add(new int[] {bx + x, y, bz + z});
                        if (kind.has(BlockKind.WATER | BlockKind.LAVA | BlockKind.WEB)) {
                            spots.add(new Spot(SWIM, bx + x - HALF, bx + x + 1 + HALF, bz + z - HALF, bz + z + 1 + HALF, y - 1.45, y + 1.0, 0, 0, false));
                        }
                    }
                    if (!here.isEmpty()) near[(x * wz + z) * wy + y - by] = here.toArray(new double[0][]);
                    tops.addAll(here);
                }
            }
        }
        {
            for (double[] b : tops) {
                Map<Long, double[]> level = pads.get(b[4]);
                if (level == null) pads.put(b[4], level = new HashMap<Long, double[]>());
                double x0 = b[0] - HALF;
                double x1 = b[3] + HALF;
                double z0 = b[2] - HALF;
                double z1 = b[5] + HALF;
                for (int a = (int) Math.floor(x0 / SIDE); a <= (int) Math.floor(x1 / SIDE); a++) {
                    for (int c = (int) Math.floor(z0 / SIDE); c <= (int) Math.floor(z1 / SIDE); c++) {
                        double[] r = {Math.max(x0, a * SIDE), Math.min(x1, a * SIDE + SIDE), Math.max(z0, c * SIDE), Math.min(z1, c * SIDE + SIDE), b[6], b[6] + b[7]};
                        long key = ((long) a << 32) ^ (c & 0xFFFFFFFFL);
                        double[] old = level.get(key);
                        if (old == null) {
                            level.put(key, r);
                            continue;
                        }
                        old[0] = Math.min(old[0], r[0]);
                        old[1] = Math.max(old[1], r[1]);
                        old[2] = Math.min(old[2], r[2]);
                        old[3] = Math.max(old[3], r[3]);
                        old[4] = Math.max(old[4], r[4]);
                        old[5] = Math.max(old[5], r[5]);
                    }
                }
            }
        }
        for (Map.Entry<Double, Map<Long, double[]>> level : pads.entrySet()) {
            double y = level.getKey();
            for (double[] r : level.getValue().values()) {
                if (filled(r, y)) continue;
                spots.add(new Spot(STAND, r[0], r[1], r[2], r[3], y, y, 0, -1, r[5] > 0));
                double wall = wall(r, y);
                for (int h = 0; h + 1 < LIFTS.length; h++) {
                    if (LIFTS[h + 1] < wall) continue;
                    spots.add(new Spot(BLIP, r[0], r[1], r[2], r[3], y + LIFTS[h], y + LIFTS[h + 1], LIFTS[h], -1, r[5] > 0));
                }
                if (r[4] > 0) for (double v = 0.0; v < 3.9; v += FALL) spots.add(new Spot(BOUNCE, r[0], r[1], r[2], r[3], y, y, v, 0, true));
            }
        }
        for (int[] l : ladders) {
            for (double y = Math.floor(l[1] / RUNG) * RUNG; y < l[1] + 1; y += RUNG) {
                double low = Math.max(y, l[1]);
                double high = Math.min(y + RUNG, l[1] + 1);
                if (high - low < 1.0e-9) continue;
                spots.add(new Spot(RUNGS, l[0], l[0] + 1, l[2], l[2] + 1, low, high, 0, 0, false));
            }
        }
    }

    private interface Seen {
        void box(double[] b);
    }

    private void around(double[] r, double reach, double low, double high, Seen seen) {
        for (int x = Math.max(0, (int) Math.floor(r[0] - reach) - bx - 1); x <= Math.min(wx - 1, (int) Math.floor(r[1] + reach) - bx + 1); x++) {
            for (int z = Math.max(0, (int) Math.floor(r[2] - reach) - bz - 1); z <= Math.min(wz - 1, (int) Math.floor(r[3] + reach) - bz + 1); z++) {
                for (int y = Math.max(0, (int) Math.floor(low) - by - 1); y <= Math.min(wy - 1, (int) Math.floor(high) - by); y++) {
                    double[][] here = near[(x * wz + z) * wy + y];
                    if (here == null) continue;
                    for (double[] b : here) {
                        if (b[1] <= high && b[4] >= low && b[0] <= r[1] + reach && b[3] >= r[0] - reach && b[2] <= r[3] + reach && b[5] >= r[2] - reach) seen.box(b);
                    }
                }
            }
        }
    }

    private boolean filled(final double[] r, final double level) {
        final boolean[] full = new boolean[1];
        around(r, 0.0, level, level + HEIGHT, new Seen() {
            @Override
            public void box(double[] b) {
                if (b[1] < level + HEIGHT - EPS && b[4] > level + EPS && b[0] - HALF <= r[0] + EPS && b[3] + HALF >= r[1] - EPS && b[2] - HALF <= r[2] + EPS && b[5] + HALF >= r[3] - EPS) full[0] = true;
            }
        });
        return full[0];
    }

    private int bumps(final double[] r, final double low, final double high, Reach reach) {
        final int[] mask = new int[1];
        for (int j = 1; j <= 30 && jump.v[j] > 0.0D; j++) {
            final int tick = j;
            around(r, HALF + reach.at[j + 1], low + HEIGHT + jump.y[j - 1] - EPS, high + HEIGHT + jump.y[j] + EPS, new Seen() {
                @Override
                public void box(double[] b) {
                    double head = b[1] - HEIGHT;
                    if (head >= low + jump.y[tick - 1] - EPS && head <= high + jump.y[tick] + EPS) mask[0] |= 1 << tick;
                }
            });
        }
        return mask[0];
    }

    private double wall(final double[] r, final double level) {
        final double[] least = {NEVER};
        around(r, HALF + 1.0, level, level + HEIGHT + 0.1, new Seen() {
            @Override
            public void box(double[] b) {
                if (b[4] > level + EPS && b[1] < level + HEIGHT + EPS) least[0] = Math.min(least[0], Math.max(0.0, b[4] - level - STEP));
            }
        });
        return least[0];
    }

    private Spot[][] columns() {
        Map<Integer, List<Spot>> map = new HashMap<Integer, List<Spot>>();
        for (Spot s : spots) {
            int a = Math.max(0, Math.min(nx - 1, cell(s.x0, cx)));
            int c = Math.max(0, Math.min(nz - 1, cell(s.z0, cz)));
            int key = a * nz + c;
            List<Spot> list = map.get(key);
            if (list == null) map.put(key, list = new ArrayList<Spot>());
            list.add(s);
        }
        Spot[][] out = new Spot[nx * nz][];
        for (Map.Entry<Integer, List<Spot>> e : map.entrySet()) {
            e.getValue().sort((p, q) -> Double.compare(q.kind == BOUNCE ? 1.0e6 : q.high, p.kind == BOUNCE ? 1.0e6 : p.high));
            out[e.getKey()] = e.getValue().toArray(new Spot[0]);
        }
        return out;
    }

    private static int cell(double v, int origin) {
        return (int) Math.floor(v / SIDE + 1.0e-9) - origin;
    }

    private void settle(ProofSearch.Goal goal) {
        List<List<Spot>> buckets = new ArrayList<List<Spot>>();
        for (int i = 0; i <= limit + TICKS + 1; i++) buckets.add(new ArrayList<Spot>());
        for (Spot s : spots) {
            boolean done = s.kind == SWIM || (s.kind == STAND || s.kind == BLIP || s.kind == BOUNCE) && goal.y >= s.low - EPS && goal.y <= s.high + EPS
                    && s.gap(goal.minX, goal.maxX, goal.minZ, goal.maxZ) <= (s.kind == BLIP ? 1.6 : stand.at[1]);
            if (!done) continue;
            s.need = 0;
            buckets.get(0).add(s);
        }
        final int threads = Integer.getInteger("pkc.long.threads", 3);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int need = 0; need <= limit; need++) {
                List<Spot> list = buckets.get(need);
                for (int i = 0; i < columns.length; i++) {
                    columnMost[i] = 0;
                    if (columns[i] != null) for (Spot s : columns[i]) if (!s.done) columnMost[i] = Math.max(columnMost[i], s.need);
                }
                while (!list.isEmpty()) {
                    final List<Spot> now = list;
                    final int level = need;
                    final AtomicInteger next = new AtomicInteger();
                    List<Future<List<Spot>>> jobs = new ArrayList<Future<List<Spot>>>();
                    for (int t = 0; t < threads; t++) {
                        jobs.add(pool.submit(() -> {
                            List<Spot> out = new ArrayList<Spot>();
                            for (int i = next.getAndAdd(16); i < now.size(); i = next.getAndAdd(16)) {
                                for (int k = i; k < Math.min(now.size(), i + 16); k++) {
                                    Spot q = now.get(k);
                                    synchronized (q) {
                                        if (q.need != level || q.done) continue;
                                        q.done = true;
                                    }
                                    pull(q, level, out);
                                }
                            }
                            return out;
                        }));
                    }
                    list = new ArrayList<Spot>();
                    for (Future<List<Spot>> f : jobs) {
                        for (Spot p : f.get()) {
                            if (p.need == need) list.add(p);
                            else buckets.get(p.need).add(p);
                        }
                    }
                    settled += now.size();
                }
                buckets.set(need, null);
                if (say != null && need % 20 == 0) say.accept("need " + need + " settled " + settled + " of " + spots.size() + " asked " + asked.sum());
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            pool.shutdownNow();
        }
    }

    private void drops() {
        for (int d = 0; d < drop.length; d++) {
            int k = 1;
            while (k < TICKS && slick.at[k + 1] < d - 0.01) k++;
            double fallen = Double.POSITIVE_INFINITY;
            for (int j = 1; j <= k; j++) fallen = Math.min(fallen, jump.y[j]);
            drop[d] = k >= TICKS ? Double.POSITIVE_INFINITY : fallen >= 0.0D ? -jump.top - STEP - EPS : -jump.y[k - 1] - STEP - EPS;
        }
    }

    private void pull(Spot q, int level, List<Spot> out) {
        int a0 = Math.max(0, cell(q.x0 - FAR - WIDE, cx));
        int a1 = Math.min(nx - 1, cell(q.x1 + FAR, cx));
        int c0 = Math.max(0, cell(q.z0 - FAR - WIDE, cz));
        int c1 = Math.min(nz - 1, cell(q.z1 + FAR, cz));
        double base = q.kind == BLIP ? q.low - q.speed : q.low;
        double under = q.kind == RUNGS || q.kind == SWIM ? q.high : base;
        for (int a = a0; a <= a1; a++) {
            double dx = Math.max(0.0, Math.max((a + cx) * SIDE - q.x1, q.x0 - (a + cx) * SIDE - WIDE));
            for (int c = c0; c <= c1; c++) {
                Spot[] here = columns[a * nz + c];
                if (here == null || columnMost[a * nz + c] <= level) continue;
                double dz = Math.max(0.0, Math.max((c + cz) * SIDE - q.z1, q.z0 - (c + cz) * SIDE - WIDE));
                int away = (int) Math.sqrt(dx * dx + dz * dz);
                int early = level + Math.max(0, (icy[a * nz + c] ? soonest : plain)[away] - 1);
                if (columnMost[a * nz + c] <= early) continue;
                double least = base + drop[away];
                for (Spot p : here) {
                    if (p.kind != BOUNCE && p.high < least) break;
                    int own = p.need;
                    if (own <= early || own == level + 1 && p.kind != BLIP) continue;
                    if (!p.slick && p.low > under + EPS && own <= level + slide.below(under - p.low)) continue;
                    int most = Math.min(own, limit + 1) - level;
                    if ((p.slick ? slick : stand).when(q.gap(p.x0, p.x1, p.z0, p.z1)) - 1 >= most) continue;
                    asked.increment();
                    int t = time(p, q, most);
                    if (t >= most) continue;
                    synchronized (p) {
                        if (p.need <= level + t) continue;
                        p.need = level + t;
                    }
                    out.add(p);
                }
            }
        }
    }

    private int time(Spot p, Spot q, int most) {
        double gap = q.gap(p.x0, p.x1, p.z0, p.z1);
        int best = most;
        if (p.kind == RUNGS) {
            int up = from(climb, p.low, p.high, gap, rung, 0, q, best);
            if (up == 1 && q.kind == RUNGS && step(q) - step(p) > 2) up = 2;
            best = Math.min(best, up);
            best = Math.min(best, from(walk, p.low, p.high, gap, rung, 0, q, best));
            best = Math.min(best, from(slide, p.low, p.high, gap, rung, 0, q, best));
            return best;
        }
        Reach reach = p.reach != null ? p.reach : p.slick ? slick : stand;
        if (p.kind == SWIM) return 0;
        if (gap <= reach.at[2] && (q.kind == STAND || q.kind == BOUNCE && q.speed < 0.43 || q.kind == RUNGS) && q.low <= p.high + STEP + EPS && q.high >= p.low - EPS) best = Math.min(best, 1);
        if (p.kind == BLIP && gap <= 0.75 && q.kind == STAND && q.low <= p.high + STEP + EPS && q.low >= p.low - EPS) return 0;
        best = Math.min(best, from(walk, p.low, p.high, gap, reach, 1, q, best));
        best = Math.min(best, from(jump, p.low, p.high, gap, reach, 1, q, best));
        if (p.bumps < 0) p.bumps = bumps(new double[] {p.x0, p.x1, p.z0, p.z1}, p.low, p.high, reach);
        for (int j = 1; j <= 30 && p.bumps >> j != 0; j++) {
            if ((p.bumps >> j & 1) == 0) continue;
            double low = p.low + jump.y[j - 1];
            double high = p.high + jump.y[j];
            if (q.kind == RUNGS && j < best && q.low <= high + EPS && q.high >= low - EPS && reach.at[j + 1] >= gap) best = j;
            int t = after(walk, low, high, gap, reach, 1, j, q, best);
            best = Math.min(best, t);
            if (j == 1 && p.slick) best = Math.min(best, after(smack, low, high, gap, reach, 1, j, q, best));
        }
        if (p.kind == BOUNCE) {
            double v = (p.speed + FALL - 0.08D) * 0.9800000190734863D;
            if (v > 0.0D) best = Math.min(best, up(chain(v), p.low, gap, reach, 1, q, best));
        }
        return best;
    }

    private static long step(Spot s) {
        return (long) Math.floor((s.low + s.high) / 2 / RUNG);
    }

    private Chain chain(double vy) {
        long key = Double.doubleToLongBits(vy);
        Chain c = chains.get(key);
        if (c == null) chains.put(key, c = new Chain(vy, Double.NaN));
        return c;
    }

    private int from(Chain chain, double low, double high, double gap, Reach reach, int pending, Spot q, int most) {
        return after(chain, low, high, gap, reach, pending, 0, q, most);
    }

    private int after(Chain chain, double low, double high, double gap, Reach reach, int pending, int spent, Spot q, int most) {
        int soon = reach.when(gap);
        if (soon >= NEVER) return most;
        if (q.kind == RUNGS || q.kind == SWIM) {
            int k = Math.max(1, soon - spent - pending);
            for (; k <= TICKS && chain.v[k] >= 0.0D; k++) {
                if (k + spent >= most) return most;
                if (low + chain.y[k] <= q.high + EPS && high + chain.y[k] >= q.low - EPS) return k + spent;
            }
            k = Math.max(k, chain.below(q.high - low));
            return k > TICKS || k + spent >= most || high + chain.y[k] < q.low - EPS ? most : k + spent;
        }
        double level = q.kind == BLIP ? q.low - q.speed : q.low;
        int first = chain.lands(low, high, level);
        if (first == NEVER) return most;
        int k = Math.max(first, soon - spent - pending + 1);
        if (k + spent >= most || k > TICKS) return most;
        if (q.kind == BLIP || q.kind == BOUNCE) while (k <= TICKS && -chain.v[k] < q.speed - EPS) k++;
        else if (q.kind != STAND) return most;
        if (k + spent >= most || k > TICKS) return most;
        return k > first && high + chain.y[k - 1] <= level - EPS ? most : k + spent;
    }

    private int up(Chain chain, double low, double gap, Reach reach, int pending, Spot q, int most) {
        double level = q.kind == BLIP ? q.low - q.speed : q.low;
        if (q.kind == RUNGS || q.kind == SWIM) {
            if (low + chain.top < q.low - EPS) return most;
            for (int k = 1; k < most && k <= TICKS; k++) if (low + chain.y[k] >= q.low - EPS && reach.at[k + pending] >= gap) return k;
            return most;
        }
        int m = 1;
        if (q.kind == BLIP || q.kind == BOUNCE) while (m < TICKS && -walk.v[m] < q.speed - EPS) m++;
        double from = level - walk.y[m - 1];
        if (low + chain.top < from - EPS) return most;
        for (int k = 1; k + m < most && k + m <= TICKS; k++) if (low + chain.y[k] >= from - EPS && reach.at[k + m + pending - 1] >= gap) return k + m;
        return most;
    }

    int of(ExactLong.Place place, double grid, int most, boolean ice) {
        double x0 = Math.floor((place.tile.x0 + place.tile.x1) / 2 / grid) * grid;
        double z0 = Math.floor((place.tile.z0 + place.tile.z1) / 2 / grid) * grid;
        ExactLong.Key key = new ExactLong.Key(place.key.y, place.key.scale, place.vy, place.key.ground, ice ? 1 : 0, 0, 0, place.key.cell);
        Integer found = cells.get(key);
        if (found == null) {
            found = of(new ProofTiles.Tile(0, x0, x0 + grid, z0, z0 + grid), place.low, place.high, place.vy, place.key.ground, ice);
            cells.put(key, found);
        }
        return found > most ? found : of(place.tile, place.low, place.high, place.vy, place.key.ground, ice);
    }

    private static double apart(double a0, double a1, double b0, double b1) {
        return Math.max(0.0, Math.max(a0 - b1, b0 - a1));
    }

    private int early(double away, boolean ice) {
        return away >= soonest.length ? NEVER : Math.max(0, (ice ? icySoonest : soonest)[(int) away] - 1);
    }

    int of(ProofTiles.Tile t, double low, double high, double vy, boolean ground, boolean ice) {
        if (Math.abs(vy) < 0.005D) vy = 0.0D;
        Chain chain = chain(vy);
        double[] rect = {t.x0, t.x1, t.z0, t.z1};
        Spot p = new Spot(ground ? STAND : RUNGS, t.x0, t.x1, t.z0, t.z1, low, high, 0, ground ? -1 : 0, ground && slippery(rect, low, high));
        if (ice) p.reach = ground ? icyStand : icyAir;
        int a0 = Math.max(0, cell(t.x0 - FAR - WIDE, cx)) / GROUP;
        int a1 = Math.min(nx - 1, cell(t.x1 + FAR, cx)) / GROUP;
        int c0 = Math.max(0, cell(t.z0 - FAR - WIDE, cz)) / GROUP;
        int c1 = Math.min(nz - 1, cell(t.z1 + FAR, cz)) / GROUP;
        long[] order = new long[Math.max(0, (a1 - a0 + 1) * (c1 - c0 + 1))];
        int count = 0;
        for (int a = a0; a <= a1; a++) {
            double dx = apart(t.x0, t.x1, (a * GROUP + cx) * SIDE, ((a + 1) * GROUP + cx) * SIDE + WIDE);
            for (int c = c0; c <= c1; c++) {
                int least = coarse[a * gz + c];
                if (least >= NEVER) continue;
                double dz = apart(t.z0, t.z1, (c * GROUP + cz) * SIDE, ((c + 1) * GROUP + cz) * SIDE + WIDE);
                order[count++] = (long) (least + early(Math.sqrt(dx * dx + dz * dz), ice)) << 32 | a * gz + c;
            }
        }
        java.util.Arrays.sort(order, 0, count);
        int best = NEVER;
        for (int i = 0; i < count && (int) (order[i] >>> 32) < best; i++) {
            int group = (int) order[i];
            for (int a = group / gz * GROUP; a < Math.min(nx, (group / gz + 1) * GROUP); a++) {
                double dx = apart(t.x0, t.x1, (a + cx) * SIDE, (a + cx) * SIDE + WIDE);
                for (int c = group % gz * GROUP; c < Math.min(nz, (group % gz + 1) * GROUP); c++) {
                    Spot[] here = columns[a * nz + c];
                    if (here == null || columnNeed[a * nz + c] >= best) continue;
                    double dz = apart(t.z0, t.z1, (c + cz) * SIDE, (c + cz) * SIDE + WIDE);
                    int early = early(Math.sqrt(dx * dx + dz * dz), ice);
                    if (columnNeed[a * nz + c] + early >= best) continue;
                    for (Spot q : here) if (q.need + early < best) best = Math.min(best, q.need + left(p, q, chain, vy, ground, best - q.need));
                }
            }
        }
        return best;
    }

    private int left(Spot p, Spot q, Chain chain, double vy, boolean ground, int most) {
        double gap = q.gap(p.x0, p.x1, p.z0, p.z1);
        int k = most;
        if (ground) {
            k = Math.min(k, time(p, q, k));
            if (vy > 0.0D) k = Math.min(k, up(chain, p.low, gap, p.reach != null ? p.reach : slick, 1, q, k));
            return k;
        }
        Reach fly = p.reach != null ? p.reach : air;
        k = Math.min(k, from(chain, p.low, p.high, gap, fly, 0, q, k));
        if (q.kind == RUNGS && gap <= fly.at[1] && q.low <= p.high + EPS && q.high >= p.low - 0.15 - EPS) k = Math.min(k, 1);
        if (vy < -0.15D) k = Math.min(k, from(slide, p.low, p.high, gap, fly, 0, q, k));
        if (vy > 0.0D) k = Math.min(k, up(chain, p.high, gap, fly, 0, q, k));
        return k;
    }

    private boolean slippery(double[] r, final double low, final double high) {
        final boolean[] found = new boolean[1];
        around(r, HALF, low - 1.2, high + 0.2, new Seen() {
            @Override
            public void box(double[] b) {
                if (b[6] + b[7] > 0 && b[4] >= low - 1.1 && b[4] <= high + 0.1) found[0] = true;
            }
        });
        return found[0];
    }

    int size() {
        return spots.size();
    }
}

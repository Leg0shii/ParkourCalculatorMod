package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

final class ExactLongNeed {

    static final int NEVER = ExactLong.NEVER;
    private static final int TICKS = 140;
    private static final double SIDE = 0.45;
    private static final double RUNG = (0.2D - 0.08D) * 0.9800000190734863D / 2.0;
    private static final double HALF = ProofRuleLines.HALF;
    private static final double HEIGHT = 1.8F;
    private static final double STEP = 0.6F;
    private static final double EPS = 1.0e-6;
    private static final double[] LIFTS = {0.0, 0.1, 0.2, 0.3, 0.45, 0.6, 0.8, 1.0, 1.4, 2.0, 3.0, 4.0};
    private static final double FALL = 0.1;
    private static final double FAR = 24.0;
    private static final int STAND = 0;
    private static final int BLIP = 1;
    private static final int BOUNCE = 2;
    private static final int RUNGS = 3;
    private static final int SWIM = 4;

    static final class Chain {
        final double[] y = new double[TICKS + 1];
        final double[] v = new double[TICKS + 1];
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
        }

        int lands(double low, double high, double level) {
            double start = Math.max(low, level - top);
            if (start > high + EPS) return NEVER;
            for (int k = 1; k <= TICKS; k++) if (v[k] < 0.0D && start + y[k] <= level + EPS) return k;
            return NEVER;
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
        final int bumps;
        final boolean slick;
        int need = NEVER;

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
    private final double[] stand = new double[TICKS + 3];
    private final double[] slick = new double[TICKS + 3];
    private final double[] rung = new double[TICKS + 3];
    private final double[] air = new double[TICKS + 3];
    private final int limit;
    private final int cx;
    private final int cz;
    private final int nx;
    private final int nz;
    private final Spot[][] columns;
    private final int[] columnNeed;
    private final List<Spot> spots = new ArrayList<Spot>();
    private final List<double[]> boxes = new ArrayList<double[]>();
    private List<double[]>[] near;
    private final int bx;
    private final int bz;
    private final int wx;
    private final int wz;
    private final double[] drop = new double[2 * (int) FAR + 4];
    int settled;

    ExactLongNeed(FastWorld[] worlds, FastPlayer constants, ProofSearch.Goal goal, int limit) {
        this.limit = limit;
        double leap = (double) 0.42F + (constants.jumpBoost > 0 ? (double) ((float) constants.jumpBoost * 0.1F) : 0.0);
        jump = new Chain(leap, Double.NaN);
        reaches(constants);
        FastWorld any = worlds[0];
        bx = any.minX();
        bz = any.minZ();
        wx = any.maxX() - bx + 1;
        wz = any.maxZ() - bz + 1;
        cx = (int) Math.floor((bx - 1.0) / SIDE);
        cz = (int) Math.floor((bz - 1.0) / SIDE);
        nx = (int) Math.floor((bx + wx + 1.0) / SIDE) - cx + 1;
        nz = (int) Math.floor((bz + wz + 1.0) / SIDE) - cz + 1;
        collect(worlds);
        columns = columns();
        columnNeed = new int[columns.length];
        drops();
        settle(goal);
        for (int i = 0; i < columnNeed.length; i++) {
            columnNeed[i] = NEVER;
            if (columns[i] != null) for (Spot s : columns[i]) columnNeed[i] = Math.min(columnNeed[i], s.need);
        }
    }

    private void reaches(FastPlayer p) {
        double walk = 0.10000000149011612D * (1.0D + 0.20000000298023224D * Math.max(0, p.speed)) * 1.0001 * (1.0D + 0.30000001192092896D);
        double thrust = 0.0261;
        double ground = 0.6 * 0.91;
        double most = (ground * (walk + 0.2) + thrust) / (1.0 - ground * 0.91);
        fill(stand, most, walk + 0.2, 0.6 * 0.91, thrust, 0.0);
        double excess = (0.98 * 0.91 - ground) * (0.91 * most + walk + 0.2);
        fill(slick, most, walk + 0.2, 0.98 * 0.91, thrust, excess);
        rung[0] = 0.0;
        double v = 0.15 * Math.sqrt(2.0);
        for (int k = 1; k < rung.length; k++) {
            rung[k] = rung[k - 1] + v;
            v = v * 0.91 + thrust;
        }
        for (int k = 1; k < air.length; k++) air[k] = air[k - 1] + most;
    }

    private static void fill(double[] out, double pending, double leap, double ground, double thrust, double excess) {
        out[0] = 0.0;
        out[1] = pending;
        double v = pending * 0.91 + leap;
        double left = excess;
        for (int k = 2; k < out.length; k++) {
            out[k] = out[k - 1] + v;
            v = v * (k == 2 ? ground : 0.91) + thrust;
            left *= 0.91;
        }
        left = excess;
        for (int k = 3; k < out.length; k++) {
            out[k] += 7.5 * left;
            left *= 0.91;
        }
    }

    private void collect(FastWorld[] worlds) {
        Map<Double, Map<Long, double[]>> pads = new TreeMap<Double, Map<Long, double[]>>();
        List<int[]> ladders = new ArrayList<int[]>();
        near = new List[wx * wz];
        for (int x = 0; x < wx; x++) {
            for (int z = 0; z < wz; z++) {
                List<double[]> here = new ArrayList<double[]>();
                near[x * wz + z] = here;
                for (int y = worlds[0].minY(); y <= worlds[0].maxY(); y++) {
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
                }
            }
        }
        for (List<double[]> here : near) {
            for (double[] b : here) {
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
                spots.add(new Spot(STAND, r[0], r[1], r[2], r[3], y, y, 0, bumps(r, y, y), r[5] > 0));
                double wall = wall(r, y);
                for (int h = 0; h + 1 < LIFTS.length; h++) {
                    if (LIFTS[h + 1] < wall) continue;
                    spots.add(new Spot(BLIP, r[0], r[1], r[2], r[3], y + LIFTS[h], y + LIFTS[h + 1], LIFTS[h], bumps(r, y + LIFTS[h], y + LIFTS[h + 1]), r[5] > 0));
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

    private void around(double[] r, double reach, Seen seen) {
        for (int x = Math.max(0, (int) Math.floor(r[0] - reach) - bx - 1); x <= Math.min(wx - 1, (int) Math.floor(r[1] + reach) - bx + 1); x++) {
            for (int z = Math.max(0, (int) Math.floor(r[2] - reach) - bz - 1); z <= Math.min(wz - 1, (int) Math.floor(r[3] + reach) - bz + 1); z++) {
                for (double[] b : near[x * wz + z]) if (b[0] <= r[1] + reach && b[3] >= r[0] - reach && b[2] <= r[3] + reach && b[5] >= r[2] - reach) seen.box(b);
            }
        }
    }

    private int bumps(final double[] r, final double low, final double high) {
        final int[] mask = new int[1];
        for (int j = 1; j <= 7 && jump.v[j] > 0.0D; j++) {
            final int tick = j;
            around(r, HALF + stand[j + 1], new Seen() {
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
        around(r, HALF + 1.0, new Seen() {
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
                    && s.gap(goal.minX, goal.maxX, goal.minZ, goal.maxZ) <= (s.kind == BLIP ? 1.6 : stand[1]);
            if (!done) continue;
            s.need = 0;
            buckets.get(0).add(s);
        }
        for (int need = 0; need <= limit; need++) {
            List<Spot> list = buckets.get(need);
            for (int i = 0; i < list.size(); i++) {
                Spot q = list.get(i);
                if (q.need != need) continue;
                settled++;
                pull(q, buckets);
            }
            buckets.set(need, null);
        }
    }

    private void drops() {
        for (int d = 0; d < drop.length; d++) {
            int k = 1;
            while (k < TICKS && slick[k + 1] < d - 0.01) k++;
            double fallen = Double.POSITIVE_INFINITY;
            for (int j = 1; j <= k; j++) fallen = Math.min(fallen, jump.y[j]);
            drop[d] = k >= TICKS ? Double.POSITIVE_INFINITY : fallen >= 0.0D ? -jump.top - STEP - EPS : -jump.y[k - 1] - STEP - EPS;
        }
    }

    private void pull(Spot q, List<List<Spot>> buckets) {
        int a0 = Math.max(0, cell(q.x0 - FAR - 1.0, cx));
        int a1 = Math.min(nx - 1, cell(q.x1 + FAR, cx));
        int c0 = Math.max(0, cell(q.z0 - FAR - 1.0, cz));
        int c1 = Math.min(nz - 1, cell(q.z1 + FAR, cz));
        double base = q.kind == BLIP ? q.low - q.speed : q.low;
        for (int a = a0; a <= a1; a++) {
            double dx = Math.max(0.0, Math.max((a + cx) * SIDE - q.x1, q.x0 - (a + cx) * SIDE - 1.0));
            for (int c = c0; c <= c1; c++) {
                Spot[] here = columns[a * nz + c];
                if (here == null) continue;
                double dz = Math.max(0.0, Math.max((c + cz) * SIDE - q.z1, q.z0 - (c + cz) * SIDE - 1.0));
                double least = base + drop[(int) Math.sqrt(dx * dx + dz * dz)];
                for (Spot p : here) {
                    if (p.kind != BOUNCE && p.high < least) break;
                    if (p.need <= q.need) continue;
                    int most = Math.min(p.need, limit + 1) - q.need;
                    int t = time(p, q, most);
                    if (t >= most) continue;
                    p.need = q.need + t;
                    buckets.get(p.need).add(p);
                }
            }
        }
    }

    private int time(Spot p, Spot q, int most) {
        double gap = q.gap(p.x0, p.x1, p.z0, p.z1);
        int best = most;
        if (p.kind == RUNGS) {
            best = Math.min(best, from(climb, p.low, p.high, gap, rung, 0, q, best));
            best = Math.min(best, from(walk, p.low, p.high, gap, rung, 0, q, best));
            best = Math.min(best, from(slide, p.low, p.high, gap, rung, 0, q, best));
            return best;
        }
        double[] reach = p.slick ? slick : stand;
        if (p.kind == SWIM) return 0;
        if (gap <= reach[2] && (q.kind == STAND || q.kind == BOUNCE && q.speed < 0.43 || q.kind == RUNGS) && q.low <= p.high + STEP + EPS && q.high >= p.low - EPS) best = Math.min(best, 1);
        if (p.kind == BLIP && gap <= 0.75 && q.kind == STAND && q.low <= p.high + STEP + EPS && q.low >= p.low - EPS) return 0;
        best = Math.min(best, from(walk, p.low, p.high, gap, reach, 1, q, best));
        best = Math.min(best, from(jump, p.low, p.high, gap, reach, 1, q, best));
        for (int j = 1; j <= 7 && p.bumps >> j != 0; j++) {
            if ((p.bumps >> j & 1) == 0) continue;
            double low = p.low + jump.y[j - 1];
            double high = p.high + jump.y[j];
            if (q.kind == RUNGS && j < best && q.low <= high + EPS && q.high >= low - EPS && reach[j + 1] >= gap) best = j;
            int t = after(walk, low, high, gap, reach, 1, j, q, best);
            best = Math.min(best, t);
        }
        if (p.kind == BOUNCE) {
            double v = (p.speed + FALL - 0.08D) * 0.9800000190734863D;
            if (v > 0.0D) best = Math.min(best, up(chain(v), p.low, gap, reach, 1, q, best));
        }
        return best;
    }

    private Chain chain(double vy) {
        long key = Double.doubleToLongBits(vy);
        Chain c = chains.get(key);
        if (c == null) chains.put(key, c = new Chain(vy, Double.NaN));
        return c;
    }

    private int from(Chain chain, double low, double high, double gap, double[] reach, int pending, Spot q, int most) {
        return after(chain, low, high, gap, reach, pending, 0, q, most);
    }

    private int after(Chain chain, double low, double high, double gap, double[] reach, int pending, int spent, Spot q, int most) {
        if (q.kind == RUNGS || q.kind == SWIM) {
            for (int k = 1; k + spent < most && k <= TICKS; k++) {
                if (chain.v[k] < 0.0D && high + chain.y[k] < q.low - EPS) return most;
                if (low + chain.y[k] <= q.high + EPS && high + chain.y[k] >= q.low - EPS && reach[Math.min(reach.length - 1, k + spent + pending)] >= gap) return k + spent;
            }
            return most;
        }
        double level = q.kind == BLIP ? q.low - q.speed : q.low;
        int k = chain.lands(low, high, level);
        if (k == NEVER) return most;
        for (; k + spent < most && k <= TICKS; k++) {
            boolean fast = q.kind == STAND || (q.kind == BLIP || q.kind == BOUNCE) && -chain.v[k] >= q.speed - EPS;
            if (fast && reach[Math.min(reach.length - 1, k + spent + pending - 1)] >= gap) return k + spent;
            if (high + chain.y[k] <= level - EPS) return most;
        }
        return most;
    }

    private int up(Chain chain, double low, double gap, double[] reach, int pending, Spot q, int most) {
        double level = q.kind == BLIP ? q.low - q.speed : q.low;
        if (q.kind == RUNGS || q.kind == SWIM) {
            if (low + chain.top < q.low - EPS) return most;
            for (int k = 1; k < most && k <= TICKS; k++) if (low + chain.y[k] >= q.low - EPS && reach[k + pending] >= gap) return k;
            return most;
        }
        if (low + chain.top < level - EPS) return most;
        for (int k = 2; k < most && k <= TICKS; k++) if (low + chain.y[k - 1] >= level - EPS && reach[k + pending - 1] >= gap) return k;
        return most;
    }

    int of(ExactLong.Place place) {
        return of(place.tile, place.low, place.high, place.vy, place.key.ground);
    }

    int of(ProofTiles.Tile t, double low, double high, double vy, boolean ground) {
        if (Math.abs(vy) < 0.005D) vy = 0.0D;
        Chain chain = chain(vy);
        double[] rect = {t.x0, t.x1, t.z0, t.z1};
        Spot p = new Spot(ground ? STAND : RUNGS, t.x0, t.x1, t.z0, t.z1, low, high, 0, ground ? bumps(rect, low, high) : 0, ground && slippery(rect, low, high));
        int best = NEVER;
        for (int a = Math.max(0, cell(t.x0 - FAR - 1.0, cx)); a <= Math.min(nx - 1, cell(t.x1 + FAR, cx)); a++) {
            double dx = Math.max(0.0, Math.max((a + cx) * SIDE - t.x1, t.x0 - (a + cx) * SIDE - 1.0));
            for (int c = Math.max(0, cell(t.z0 - FAR - 1.0, cz)); c <= Math.min(nz - 1, cell(t.z1 + FAR, cz)); c++) {
                Spot[] here = columns[a * nz + c];
                if (here == null || columnNeed[a * nz + c] >= best) continue;
                double dz = Math.max(0.0, Math.max((c + cz) * SIDE - t.z1, t.z0 - (c + cz) * SIDE - 1.0));
                if (Math.sqrt(dx * dx + dz * dz) > air[Math.min(air.length - 1, best - columnNeed[a * nz + c] + 1)]) continue;
                for (Spot q : here) {
                    if (q.need >= best) continue;
                    int most = best - q.need;
                    double gap = q.gap(rect[0], rect[1], rect[2], rect[3]);
                    int k = most;
                    if (ground) {
                        k = Math.min(k, time(p, q, k));
                        if (vy > 0.0D) k = Math.min(k, up(chain, p.low, gap, slick, 1, q, k));
                    } else {
                        k = Math.min(k, from(chain, p.low, p.high, gap, air, 0, q, k));
                        if (q.kind == RUNGS && gap <= air[1] && q.low <= p.high + EPS && q.high >= p.low - 0.15 - EPS) k = Math.min(k, 1);
                        if (vy < -0.15D) k = Math.min(k, from(slide, p.low, p.high, gap, air, 0, q, k));
                        if (vy > 0.0D) k = Math.min(k, up(chain, p.high, gap, air, 0, q, k));
                    }
                    best = Math.min(best, q.need + k);
                }
            }
        }
        return best;
    }

    private boolean slippery(double[] r, final double low, final double high) {
        final boolean[] found = new boolean[1];
        around(r, HALF, new Seen() {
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

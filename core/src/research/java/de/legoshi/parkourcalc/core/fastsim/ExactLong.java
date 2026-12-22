package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

final class ExactLong {

    static final int NEVER = 1 << 20;
    static final boolean KEEP = Boolean.getBoolean("pkc.long.early");
    private static final boolean HOPS = Boolean.getBoolean("pkc.long.lands");
    static final int BLOCK = 16;
    private static final int MARGIN = 4;
    private static final double SLACK = 1.0e-7;
    private static final double INNER = 1.0e-8;
    private static final double ROUNDING = 1.0e-12;
    private static final double HEIGHT = 1.8F;
    private static final double TIE = 3.0e-12;
    private static final int PIECE = 3;
    private static final double LINE = 1.0e-4;
    private static final double EDGE = 2.0e-9;
    private static final double DRAG = 0.9800000190734863D;
    private static final double FALL = Math.log(DRAG);
    private static final double DEEPEST = 0.08D * DRAG / (1.0 - DRAG);
    private static final double CLIMB = (0.2D - 0.08D) * 0.9800000190734863D;
    private static final double HOLD = (0.0D - 0.08D) * 0.9800000190734863D;
    private static final double SLIDE = (-0.15D - 0.08D) * 0.9800000190734863D;
    private static final double LEAP = 0.42F;
    private static final double SLOWEST = 0.3;
    private static final double FASTER = 1.7;

    interface Watch {
        void layer(int tick, List<Place> entries);
    }

    static final class Settings {
        double grid = Double.parseDouble(System.getProperty("pkc.long.grid", "2"));
        double wide = Double.parseDouble(System.getProperty("pkc.long.wide", String.valueOf(CLIMB / 2.0)));
        double broad = Double.parseDouble(System.getProperty("pkc.long.broad", String.valueOf(CLIMB * 2.0)));
        double slop = Double.parseDouble(System.getProperty("pkc.long.slop", "1e-3"));
        double slip = Double.parseDouble(System.getProperty("pkc.long.slip", "1e-4"));
        boolean rough = Boolean.getBoolean("pkc.long.rough");
        double root = Double.parseDouble(System.getProperty("pkc.long.root", "0"));
        double[] split = split(System.getProperty("pkc.long.split", ""));
        int sides = Integer.getInteger("pkc.long.sides", 8);
        int threads = Integer.getInteger("pkc.long.threads", 3);

        Settings() {
        }

        Settings(String text) {
            String[] parts = text.split(":", -1);
            grid = Double.parseDouble(parts[0]);
            root = Double.parseDouble(parts[1]);
            split = split(parts[2]);
            if (parts.length > 3) sides = Integer.parseInt(parts[3]);
            if (sides > 8 && parts.length > 3) ExactLongBox.fine(sides);
            else ExactLongBox.shape();
        }
    }

    private static double[] split(String text) {
        if (text.isEmpty()) return new double[0];
        String[] parts = text.split(",");
        double[] o = new double[parts.length + 2];
        o[0] = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < parts.length; i++) o[i + 1] = Double.parseDouble(parts[i]);
        o[o.length - 1] = Double.POSITIVE_INFINITY;
        return o;
    }

    static final class Key {
        final long y;
        final int scale;
        final long vy;
        final boolean ground;
        final int block;
        final int partition;
        final int tile;
        final int cell;
        final int way;
        final long root;

        Key(long y, int scale, double vy, boolean ground, int block, int partition, int tile, int cell) {
            this(y, scale, vy, ground, block, partition, tile, cell, 0, 0L);
        }

        Key(long y, int scale, double vy, boolean ground, int block, int partition, int tile, int cell, int way, long root) {
            this.y = y;
            this.scale = scale;
            this.vy = Double.doubleToLongBits(vy + 0.0);
            this.ground = ground;
            this.block = block;
            this.partition = partition;
            this.tile = tile;
            this.cell = cell;
            this.way = way;
            this.root = root;
        }

        @Override
        public boolean equals(Object o) {
            Key k = (Key) o;
            return y == k.y && scale == k.scale && vy == k.vy && tile == k.tile && cell == k.cell && partition == k.partition && block == k.block && ground == k.ground && way == k.way && root == k.root;
        }

        @Override
        public int hashCode() {
            long h = y * 0x9E3779B97F4A7C15L + vy;
            h = (h ^ h >>> 31 ^ scale) * 0xBF58476D1CE4E5B9L + tile * 40503L + cell * 1000003L + partition * 7919L + block * 31L + way * 2097169L + root * 0x9FB21C651E98DF25L;
            h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
            return (int) (h >>> 32) ^ (ground ? 1 : 0);
        }
    }

    static final class Place {
        final Key key;
        final ProofTiles.Tile tile;
        final double vy;
        final double low;
        final double high;
        double[] set;
        double[] early;
        double[] fresh;
        double[] lines;
        double[] freshLines;
        volatile ExactLongLines.Mark mark;
        int gait;
        int freshGait;
        int since = NEVER;
        int opened;
        int need = NEVER;
        int least = -1;
        int icyLeast = -1;
        int slick = -1;
        boolean icy;
        boolean freshIcy;
        boolean late;
        volatile Object window;
        Place came;
        List<Place> sources;
        int witness = -1;
        int after;
        int soil;
        int barred = -1;
        volatile ExactLongTape tape;

        Place(Key key, ProofTiles.Tile tile, double vy, double low, double high) {
            this.key = key;
            this.tile = tile;
            this.vy = vy;
            this.low = low;
            this.high = high;
        }

        synchronized void from(Place p) {
            if (sources == null) sources = new ArrayList<Place>(4);
            if (!sources.contains(p)) sources.add(p);
        }
    }

    private final class Block {
        final int id;
        final ProofTiles tiles;
        final double[] region;
        final int[] times;

        Block(int id, int bx, int bz) {
            this.id = id;
            region = new double[] {bx * BLOCK - MARGIN, bottom, bz * BLOCK - MARGIN, bx * BLOCK + BLOCK + MARGIN, top, bz * BLOCK + BLOCK + MARGIN};
            ProofRules rules = new ProofRules(all, all[0], region, start);
            tiles = rules.tiles;
            times = differing(region);
        }
    }

    final class Worker {
        final Map<Integer, ProofRules> rules = new HashMap<Integer, ProofRules>();
        final ExactLongTape.Book book = new ExactLongTape.Book();
        final ExactLongTape.Book rough = new ExactLongTape.Book();
        final ExactLongTape.Desk desk = new ExactLongTape.Desk();
        final List<Place> touched = new ArrayList<Place>();
        long tapes;
        long edges;
        long ops;
        long played;
        long reached;
        long dominated;
        long cut;
        long recording;
        long wet;
        int firstWet = NEVER;
        boolean left;
        boolean leftNow;
        boolean ladder;
        int scale;
        boolean wetNow;
        boolean hit;

        ProofRules rules(Block b) {
            ProofRules r = rules.get(b.id);
            if (r == null) {
                r = new ProofRules(all, all[0], b.region, start);
                r.tiles = b.tiles;
                rules.put(b.id, r);
            }
            return r;
        }
    }

    final Settings settings;
    final FastPlayer start;
    final ProofSearch.Goal goal;
    final FastWorld[] all;
    private final int[] last;
    final double bottom;
    final double top;
    final double lowest;
    private final double[] world;
    private final Map<Integer, Block> blocks = new HashMap<Integer, Block>();
    final Map<Key, Place> places = new ConcurrentHashMap<Key, Place>();
    private final TreeSet<Double> levels = new TreeSet<Double>();
    private final Map<Double, Double> flights = new ConcurrentHashMap<Double, Double>();
    Watch watch;
    Place first;
    volatile Place finish;
    final Place goalPlace = new Place(new Key(0L, -1, 0.0, true, -1, -1, -1, -1), null, 0.0, 0.0, 0.0);
    private boolean asks;
    int limit = NEVER;
    int front;
    long bars;
    long odd;
    ExactLongNeed left;
    ExactCase known;
    ExactLongAhead field;
    ExactLongLines lines;
    double[] area;
    double[] ways;
    java.util.TreeMap<Integer, double[]> ends;
    final List<double[]> facts = new ArrayList<double[]>();
    int hops = Integer.getInteger("pkc.long.hops", 0);
    final List<Place> pending = new ArrayList<Place>();
    final java.util.concurrent.atomic.AtomicLongArray checks = new java.util.concurrent.atomic.AtomicLongArray(6);
    final java.util.concurrent.atomic.LongAdder shut = new java.util.concurrent.atomic.LongAdder();
    final java.util.concurrent.atomic.LongAdder late = new java.util.concurrent.atomic.LongAdder();
    final java.util.concurrent.atomic.LongAdder asking = new java.util.concurrent.atomic.LongAdder();
    int goalTick = -1;
    int tick;
    long wet;
    int firstWet = NEVER;
    int firstLeft = NEVER;
    boolean stopped;
    boolean through;
    int open;
    Consumer<String> say;

    ExactLong(FastWorld[] timeline, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, Settings settings) {
        this.settings = settings;
        this.start = start.copy();
        this.goal = goal;
        List<FastWorld> found = new ArrayList<FastWorld>();
        Map<FastWorld, Integer> seen = new IdentityHashMap<FastWorld, Integer>();
        if (timeline != null) {
            for (int i = 0; i <= horizon && i < timeline.length; i++) {
                if (!seen.containsKey(timeline[i])) found.add(timeline[i]);
                seen.put(timeline[i], i);
            }
        }
        if (found.isEmpty()) {
            found.add(world);
            seen.put(world, horizon);
        }
        all = found.toArray(new FastWorld[0]);
        last = new int[all.length];
        for (int i = 0; i < all.length; i++) last[i] = seen.get(all[i]);
        FastWorld any = all[0];
        bottom = any.minY();
        top = Math.max(any.maxY(), start.posY) + 4;
        this.world = new double[] {any.minX(), any.minZ(), any.maxX() + 1, any.maxZ() + 1};
        lowest = any.minY();
        for (FastWorld one : all) {
            for (int x = one.minX(); x <= one.maxX(); x++) {
                for (int z = one.minZ(); z <= one.maxZ(); z++) {
                    for (int y = one.minY(); y <= one.maxY(); y++) {
                        BlockKind kind = one.at(x, y, z);
                        for (int q = 0; q < kind.boxCount; q++) {
                            levels.add(y + kind.boxes[q * 6 + 1]);
                            levels.add(y + kind.boxes[q * 6 + 4]);
                        }
                    }
                }
            }
        }
    }

    private int[] differing(double[] region) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = all.length - 1; i >= 0; i--) {
            boolean same = false;
            for (int k : out) same |= last[k] >= last[i] && same(all[i], all[k], region);
            if (!same) out.add(i);
        }
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    private static boolean same(FastWorld a, FastWorld b, double[] region) {
        for (int x = (int) region[0] - 3; x <= region[3] + 3; x++) {
            for (int z = (int) region[2] - 3; z <= region[5] + 3; z++) {
                for (int y = (int) region[1]; y <= region[4]; y++) if (a.at(x, y, z) != b.at(x, y, z)) return false;
            }
        }
        return true;
    }

    private Block block(double x, double z) {
        int bx = (int) Math.floor(x / BLOCK);
        int bz = (int) Math.floor(z / BLOCK);
        int id = (bx & 0x7FFF) << 16 | bz & 0x7FFF;
        synchronized (blocks) {
            Block b = blocks.get(id);
            if (b == null) {
                b = new Block(id, bx, bz);
                blocks.put(id, b);
            }
            return b;
        }
    }

    private static double middle(double a, double b) {
        return Double.isInfinite(a) ? b - 1.0e-6 : Double.isInfinite(b) ? a + 1.0e-6 : (a + b) / 2;
    }

    ExactLongTape tape(Worker w, Place from, int gait, double fastest, int now) {
        ExactLongTape tape = from.tape;
        if (tape == null || (tape.gait & ~gait) != 0 || tape.fastest < fastest) {
            long begin = System.nanoTime();
            double level = SLOWEST;
            while (level < fastest) level *= FASTER;
            ProofTiles.Tile t = from.tile;
            double[] cover = ExactLongBox.around(t.x0 - 2 * SLACK, t.x1 + 2 * SLACK, t.z0 - 2 * SLACK, t.z1 + 2 * SLACK, Math.max(-level, edge(from, 0, 0) - 2 * SLACK), Math.min(level, edge(from, 0, 1) + 2 * SLACK),
                Math.max(-level, edge(from, 1, 0) - 2 * SLACK), Math.min(level, edge(from, 1, 1) + 2 * SLACK));
            w.wetNow = w.leftNow = false;
            record(w, w.book, from, gait, cover, hops > 0 ? Math.min(now, from.since) : now, true);
            tape = new ExactLongTape(w.book, gait, level);
            tape.risky = w.wetNow || w.leftNow;
            from.tape = tape;
            w.tapes++;
            w.edges += tape.edges.length;
            w.ops += tape.kind.length;
            w.recording += System.nanoTime() - begin;
        }
        return tape;
    }

    private double edge(Place p, int axis, int end) {
        if (p.key.way == 0) return end == 0 ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        int n = settings.split.length - 1;
        int bin = axis == 0 ? (p.key.way - 1) % n : (p.key.way - 1) / n;
        return settings.split[bin + end];
    }

    private void expand(Worker w, Place from, int now) {
        double fastest = 0.0;
        for (int d = 0; d < ExactLongBox.SIDES; d += ExactLongBox.QUARTER) fastest = Math.max(fastest, from.set[ExactLongBox.SPEED + d]);
        ExactLongTape tape = tape(w, from, from.gait, fastest, now);
        if (tape.risky) {
            w.wetNow = w.leftNow = false;
            record(w, w.rough, from, from.gait, from.set, now, false);
            w.left |= w.leftNow;
            if (w.wetNow) {
                w.wet++;
                w.firstWet = Math.min(w.firstWet, now);
            }
        }
        from.opened++;
        w.played++;
        tape.play(from.set, w.desk);
        if (from.slick < 0) {
            from.slick = 0;
            if (from.key.ground) for (FastWorld one : all) if (slippery(one, from) > 0.6001 * 0.91) from.slick = 1;
        }
        boolean icy = from.key.ground ? from.slick > 0 : from.icy;
        for (ExactLongTape.Edge e : tape.edges) {
            double[] set = w.desk.value[e.op];
            if (set == null || e.until < now) continue;
            if (hops > 0 && !e.seen) (e.target == null ? goalPlace : e.target).from(from);
            e.seen = true;
            if (e.target == null) {
                w.hit = true;
                if (finish == null) finish = from;
                if (ends != null) arrive(now + 1, set);
                continue;
            }
            if (left != null && limit < NEVER && now + 1 + least(e.target, limit - now - 1, icy) > limit) {
                w.cut++;
                continue;
            }
            double[] held = null;
            if (lines != null) {
                held = lines.next(from, from.set, from.lines, tape, e, w.desk);
                if (held == ExactLongLines.REFUSED) {
                    shut.increment();
                    continue;
                }
            }
            w.reached++;
            take(w, e, set, held, icy, from);
        }
    }

    private void arrive(int tick, double[] set) {
        synchronized (ends) {
            double[] own = ends.get(tick);
            if (own == null) ends.put(tick, set.clone());
            else ExactLongBox.join(own, set);
        }
    }

    private int least(Place p, int most, boolean icy) {
        if (left == null) return p.need;
        if (icy) {
            if (p.icyLeast < 0) p.icyLeast = left.of(p, settings.grid, most, true);
            return p.icyLeast;
        }
        if (p.least < 0) p.least = left.of(p, settings.grid, most, false);
        return p.least;
    }

    private void take(Worker w, ExactLongTape.Edge e, double[] set, double[] held, boolean icy, Place from) {
        Place place = e.target;
        if (place.set != null && (place.icy || !icy) && (place.gait & ~e.gait) == 0 && ExactLongBox.within(set, place.set) && (lines == null || lines.within(place, held, place.lines))) {
            w.dominated++;
            return;
        }
        synchronized (place) {
            if (place.fresh == null) {
                place.fresh = set.clone();
                place.freshLines = held;
                place.freshGait = e.gait;
                place.freshIcy = icy;
                if (place.set == null) {
                    place.came = from;
                }
                w.touched.add(place);
                return;
            }
            ExactLongBox.join(place.fresh, set);
            place.freshLines = ExactLongLines.join(place.freshLines, held);
            place.freshGait &= e.gait;
            place.freshIcy |= icy;
        }
    }

    private void settle(Place s, int now) {
        double[] set = s.fresh;
        s.fresh = null;
        double[] held = s.freshLines;
        s.freshLines = null;
        int gait = s.freshGait;
        if (s.set != null) {
            ExactLongBox.join(set, s.set);
            held = ExactLongLines.join(held, s.lines);
            gait &= s.gait;
        }
        ExactLongBox.inflate(set, settings.slop, settings.slip);
        ExactLongLines.inflate(held, LINE);
        s.lines = held;
        ProofTiles.Tile t = s.tile;
        final int q = ExactLongBox.QUARTER;
        set[0] = Math.min(set[0], t.x1 + SLACK);
        set[q] = Math.min(set[q], t.z1 + SLACK);
        set[2 * q] = Math.min(set[2 * q], SLACK - t.x0);
        set[3 * q] = Math.min(set[3 * q], SLACK - t.z0);
        if (s.key.way > 0) {
            int v = ExactLongBox.SPEED;
            set[v] = Math.min(set[v], edge(s, 0, 1) + SLACK);
            set[v + q] = Math.min(set[v + q], edge(s, 1, 1) + SLACK);
            set[v + 2 * q] = Math.min(set[v + 2 * q], SLACK - edge(s, 0, 0));
            set[v + 3 * q] = Math.min(set[v + 3 * q], SLACK - edge(s, 1, 0));
        }
        if ((KEEP || lines != null || hops > 0) && s.set == null) s.early = set.clone();
        s.set = set;
        s.gait = gait;
        s.icy |= s.freshIcy;
        s.since = Math.min(s.since, now);
        if (field != null) {
            long begin = System.nanoTime();
            s.late = late(s, now);
            asking.add(System.nanoTime() - begin);
            if (s.late) late.increment();
        }
    }

    private boolean late(Place s, int now) {
        return late(s, s.set, limit - now);
    }

    private boolean late(Place s, double[] set, int left) {
        if (left < 0) return true;
        if (!field.dead(s, set, left)) return false;
        if (known.liquids == null) return true;
        return !known.liquids.possible(new ExactLongView(set), s.low, s.high, s.vy, left);
    }

    private int front(List<Place> layer) {
        if (field == null || asks) return tick + 1;
        int left = limit - tick;
        List<Place> ends = new ArrayList<Place>(layer);
        ends.addAll(pending);
        for (Place p : ends) while (left > 0 && !late(p, p.set == null ? p.fresh : p.set, left - 1)) left--;
        return tick + Math.max(1, left);
    }

    private static boolean anchors(double vy, boolean ground) {
        return ground || vy == CLIMB || vy == SLIDE;
    }

    private long root(ProofTiles.Tile t) {
        long a = (long) Math.floor(middle(t.x0, t.x1) / settings.root);
        long c = (long) Math.floor(middle(t.z0, t.z1) / settings.root);
        return 1L << 62 | (a & 0xFFFFFFFL) << 28 | c & 0xFFFFFFFL;
    }

    private void record(final Worker w, final ExactLongTape.Book book, final Place from, int gait, double[] cover, int now, final boolean keep) {
        final ProofTiles.Tile tile = from.tile;
        final Block b = block(middle(tile.x0, tile.x1), middle(tile.z0, tile.z1));
        ProofRules rules = w.rules(b);
        ExactLongTape.Pen pen = book.start(cover);
        book.root = settings.root == 0.0 ? 0L : anchors(from.vy, from.key.ground) ? root(tile) : from.key.root;
        w.ladder = false;
        w.scale = Math.max(1, from.key.scale);
        for (FastWorld one : all) w.ladder |= one.at(floor(middle(tile.x0, tile.x1)), floor(from.low), floor(middle(tile.z0, tile.z1))).has(BlockKind.LADDER);
        double vy = from.vy;
        for (int t : b.times) {
            if (last[t] < now) continue;
            if (from.low == from.high) {
                step(w, book, pen, rules, b, from, gait, t, from.low, from.low, from.low, null, keep);
                continue;
            }
            ProofHeights heights = new ProofHeights(all[t], pen, from.low, from.high, vy, vy, from.key.ground, rules.effects);
            ExactHeights.Pulls pulls = heights.liquid() ? ExactHeights.pulls(ExactWater.TALL, rules.water, all[t], pen, tile) : null;
            for (double[] part : heights.parts(from.low, from.high, vy, pulls)) {
                if (part[1] - part[0] < 1.0e-8 && heights.grazes(tile, part[2])) continue;
                step(w, book, pen, rules, b, from, gait, t, part[0], part[1], part[2], heights, keep);
            }
        }
    }

    private void step(final Worker w, final ExactLongTape.Book book, ExactLongTape.Pen pen, ProofRules rules, final Block b, final Place from, int gait, final int time,
                      final double low, final double high, final double at, final ProofHeights heights, final boolean keep) {
        rules.unsupported = false;
        rules.leftRegion = false;
        book.keep = from.key.ground ? slippery(all[time], from) : 1.0;
        rules.step(new ProofNode(time, at, from.vy, from.key.ground, 0, 0, gait, pen, from.tile), new Consumer<ProofNode>() {
            @Override
            public void accept(ProofNode node) {
                if (node.set == null || node.set.empty()) return;
                double y0 = node.y;
                double y1 = node.y;
                boolean moved = false;
                if (heights != null) {
                    boolean fixed = heights.fixed(node.y, node.byV);
                    double[] range = ProofHeights.moved(new double[] {low, high, at}, node.y, fixed, node.ground, ROUNDING);
                    y0 = range[0];
                    y1 = range[1];
                    moved = !fixed && y0 != y1;
                }
                child(w, book, b, node, y0, y1, moved && low == from.low ? EDGE + ROUNDING : 0.0, moved && high == from.high ? EDGE + ROUNDING : 0.0, last[time], keep, from, moved ? node.y - at : Double.NaN);
            }
        });
        if (rules.leftRegion && at < bottom && from.vy <= 0.0) return;
        if (rules.leftRegion) w.leftNow = true;
        else if (rules.unsupported) w.wetNow = true;
    }

    private void child(Worker w, ExactLongTape.Book book, Block b, ProofNode node, double y0, double y1, double under, double over, int until, boolean keep, Place from, double shift) {
        if (y1 < lowest - 1.0) return;
        ProofSet set = node.set instanceof ExactLongTape.Pen ? node.set : book.creep(node.set);
        if (set == null) return;
        if (keep && node.ground && goal.y >= y0 - ExactCase.GOAL_TOLERANCE && goal.y <= y1 + ExactCase.GOAL_TOLERANCE) {
            ProofSet cut = set.cutPlace(ProofSet.X, goal.minX, goal.maxX);
            if (cut != null) cut = cut.cutPlace(ProofSet.Z, goal.minZ, goal.maxZ);
            if (cut != null) book.edge(null, ((ExactLongTape.Pen) cut).id, 0, until);
        }
        ProofTiles.Tile t = node.tile;
        double x0 = Math.max(t.x0 + INNER, -set.support(-1, 0, 0));
        double x1 = Math.min(t.x1 - INNER, set.support(1, 0, 0));
        double z0 = Math.max(t.z0 + INNER, -set.support(0, -1, 0));
        double z1 = Math.min(t.z1 - INNER, set.support(0, 1, 0));
        if (x0 > x1) x0 = x1 = Math.max(t.x0 + INNER, Math.min(t.x1 - INNER, (x0 + x1) / 2));
        if (z0 > z1) z0 = z1 = Math.max(t.z0 + INNER, Math.min(t.z1 - INNER, (z0 + z1) / 2));
        if (x0 < world[0] - 1 || x1 > world[2] + 1 || z0 < world[1] - 1 || z1 > world[3] + 1) w.leftNow = true;
        if (!keep || x1 < world[0] - 1 || x0 > world[2] + 1 || z1 < world[1] - 1 || z0 > world[3] + 1) return;
        double y = node.ground || node.vy == HOLD ? snap(node.y) : node.y;
        boolean climbs = !node.ground && (node.vy == CLIMB || node.vy == SLIDE || node.vy == HOLD && w.ladder);
        boolean hangs = node.ground && (y0 != y1 || Double.isNaN(near(y)));
        if (y0 == y1 && !climbs && !(hangs && settings.rough) && (node.ground || !settings.rough)) {
            Key like = new Key(Double.doubleToLongBits(y + 0.0), 0, node.vy, node.ground, 0, 0, 0, 0);
            spread(book, y == node.y ? b : null, like, node, y, y, set, x0, x1, z0, z1, until);
            return;
        }
        if (!node.ground && !climbs && w.scale >= PIECE && !Double.isNaN(shift)) {
            double line = flight(from.key.ground ? LEAP : from.vy) - flight(node.vy);
            if (Math.abs(line - shift) < TIE) {
                spread(book, null, new Key(from.key.y, w.scale, node.vy, false, 0, 0, 0, 0), node, from.low + line - TIE, from.high + line + TIE, set, x0, x1, z0, z1, until);
                return;
            }
        }
        int scale = hangs && settings.rough ? 2 : hangs || climbs || w.scale >= PIECE ? 1 : settings.rough ? 2 : w.scale;
        double wide = scale == 2 ? settings.broad : settings.wide;
        double flight = flight(node.ground ? LEAP : node.vy);
        long first = (long) Math.floor((y0 + under + flight + TIE) / wide);
        long most = Math.max(first, (long) Math.floor((y1 - over + flight - TIE) / wide));
        for (long k = first; k <= most; k++) {
            double low = k * wide - flight - EDGE;
            double high = (k + 1) * wide - flight + EDGE;
            if (!hangs) {
                spread(book, null, new Key(k, scale, node.vy, node.ground, 0, 0, 0, 0), node, low, high, set, x0, x1, z0, z1, until);
                continue;
            }
            int piece = PIECE;
            for (double at = low; at < high; piece++) {
                Double top = levels.higher(at + 2 * EDGE);
                double to = top == null || top >= high - 2 * EDGE ? high : top;
                if (y1 >= at && y0 <= to) {
                    spread(book, null, new Key(k, piece, node.vy, true, 0, 0, 0, 0), node, at == low ? low : at - EDGE, to == high ? high : to + EDGE, set, x0, x1, z0, z1, until);
                }
                at = to;
            }
        }
    }

    private double flight(double vy) {
        Double found = flights.get(vy);
        if (found != null) return found;
        double sum = 0.0;
        double v = vy;
        while (v > -0.005D) {
            if (Math.abs(v) < 0.005D) v = 0.0D;
            sum += v;
            v = (v - 0.08D) * 0.9800000190734863D;
        }
        sum += v / (1.0 - DRAG) + DEEPEST * Math.log(v + DEEPEST) / FALL;
        flights.put(vy, sum);
        return sum;
    }

    private void spread(ExactLongTape.Book book, Block b, Key like, ProofNode node, double low, double high, ProofSet set, double x0, double x1, double z0, double z1, int until) {
        double g = settings.grid;
        int a0 = (int) Math.floor(x0 / g);
        int a1 = (int) Math.floor(x1 / g);
        int c0 = (int) Math.floor(z0 / g);
        int c1 = (int) Math.floor(z1 / g);
        for (int a = a0; a <= a1; a++) {
            for (int c = c0; c <= c1; c++) {
                double gx0 = a * g;
                double gz0 = c * g;
                Block own = block(gx0 + g / 2, gz0 + g / 2);
                if (own == b) {
                    put(book, own, like, node, node.cellZ, set, node.tile, a0 == a1 && c0 == c1, a, c, low, high, until);
                    continue;
                }
                double nx0 = Math.max(x0, gx0);
                double nx1 = Math.min(x1, gx0 + g);
                double nz0 = Math.max(z0, gz0);
                double nz1 = Math.min(z1, gz0 + g);
                ProofTiles.Partition partition = own.tiles.of((low + high) / 2, node.vy, node.ground);
                List<ProofTiles.Tile> tiles = partition.touching(nx0, nx1, nz0, nz1);
                for (ProofTiles.Tile o : tiles) put(book, own, like, node, partition.id, set, o, a0 == a1 && c0 == c1 && tiles.size() == 1, a, c, low, high, until);
            }
        }
    }

    private void put(ExactLongTape.Book book, Block own, Key like, ProofNode node, int partition, ProofSet set, ProofTiles.Tile t, boolean whole, int a, int c, double low, double high, int until) {
        double g = settings.grid;
        ProofTiles.Tile tile = new ProofTiles.Tile(t.id, Math.max(t.x0, a * g), Math.min(t.x1, a * g + g), Math.max(t.z0, c * g), Math.min(t.z1, c * g + g));
        if (tile.x0 >= tile.x1 || tile.z0 >= tile.z1) return;
        if (!whole) {
            set = set.cutPlace(0, tile.x0 - SLACK, tile.x1 + SLACK);
            if (set != null) set = set.cutPlace(1, tile.z0 - SLACK, tile.z1 + SLACK);
            if (set == null) return;
        }
        int cell = (a & 0x7FFF) << 16 | c & 0x7FFF;
        long root = anchors(node.vy, node.ground) ? 0L : book.root;
        int bins = settings.split.length - 1;
        if (bins < 1) {
            Key key = new Key(like.y, like.scale, node.vy, node.ground, own.id, partition, t.id, cell, 0, root);
            book.edge(place(key, tile, node.vy, low, high), ((ExactLongTape.Pen) set).id, node.gait, until);
            return;
        }
        for (int i = 0; i < bins; i++) {
            ProofSet half = set.cutSpeed(0, settings.split[i], settings.split[i + 1]);
            if (half == null) continue;
            for (int j = 0; j < bins; j++) {
                ProofSet part = half.cutSpeed(1, settings.split[j], settings.split[j + 1]);
                if (part == null) continue;
                Key key = new Key(like.y, like.scale, node.vy, node.ground, own.id, partition, t.id, cell, 1 + i + j * bins, root);
                book.edge(place(key, tile, node.vy, low, high), ((ExactLongTape.Pen) part).id, node.gait, until);
            }
        }
    }

    private double snap(double y) {
        double low = near(y);
        if (!Double.isNaN(low)) return low;
        double head = near(y + HEIGHT);
        return Double.isNaN(head) ? y : head - HEIGHT;
    }

    private double near(double y) {
        Double level = levels.ceiling(y - EDGE);
        return level != null && level <= y + EDGE ? level : Double.NaN;
    }

    private static double slippery(FastWorld world, Place from) {
        double most = 0.6F;
        for (int y = floor(from.low) - 1; y <= floor(from.high) - 1; y++) {
            for (int x = floor(from.tile.x0); x <= floor(from.tile.x1); x++) {
                for (int z = floor(from.tile.z0); z <= floor(from.tile.z1); z++) most = Math.max(most, world.at(x, y, z).slipperiness);
            }
        }
        return most * 0.91F * 1.000001;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private Place place(Key key, ProofTiles.Tile tile, double vy, double low, double high) {
        Place p = places.get(key);
        if (p != null) return p;
        Place made = new Place(key, tile, vy, low, high);
        p = places.putIfAbsent(key, made);
        return p == null ? made : p;
    }

    void standing(double x0, double x1, double z0, double z1, double low, double high, java.util.function.BiConsumer<Place, double[]> out) {
        standing(x0, x1, z0, z1, low, high, HOLD, out);
    }

    void climbing(double x0, double x1, double z0, double z1, double low, double high, java.util.function.BiConsumer<Place, double[]> out) {
        standing(x0, x1, z0, z1, low, high, CLIMB, out);
    }

    private void standing(double x0, double x1, double z0, double z1, double low, double high, double vy, java.util.function.BiConsumer<Place, double[]> out) {
        stand(x0, x1, z0, z1, new Key(Double.doubleToLongBits(low + 0.0), 0, vy, true, 0, 0, 0, 0), vy, low, low, out);
        if (high <= low + SLACK) return;
        double flight = flight(LEAP);
        for (long k = (long) Math.floor((low + flight + EDGE) / settings.broad); k <= (long) Math.floor((high + flight - EDGE) / settings.broad); k++) {
            stand(x0, x1, z0, z1, new Key(k, 2, vy, true, 0, 0, 0, 0), vy, k * settings.broad - flight - EDGE, (k + 1) * settings.broad - flight + EDGE, out);
        }
    }

    private void stand(double x0, double x1, double z0, double z1, Key like, double vy, double low, double high, java.util.function.BiConsumer<Place, double[]> out) {
        double g = settings.grid;
        for (int a = (int) Math.floor(x0 / g); a <= (int) Math.floor(x1 / g); a++) {
            for (int c = (int) Math.floor(z0 / g); c <= (int) Math.floor(z1 / g); c++) {
                Block own = block(a * g + g / 2, c * g + g / 2);
                ProofTiles.Partition partition = own.tiles.of((low + high) / 2, HOLD, true);
                double nx0 = Math.max(x0, a * g);
                double nx1 = Math.min(x1, a * g + g);
                double nz0 = Math.max(z0, c * g);
                double nz1 = Math.min(z1, c * g + g);
                for (ProofTiles.Tile t : partition.touching(nx0, nx1, nz0, nz1)) {
                    ProofTiles.Tile tile = new ProofTiles.Tile(t.id, Math.max(t.x0, a * g), Math.min(t.x1, a * g + g), Math.max(t.z0, c * g), Math.min(t.z1, c * g + g));
                    if (tile.x0 >= tile.x1 || tile.z0 >= tile.z1) continue;
                    Key key = new Key(like.y, like.scale, vy, true, own.id, partition.id, t.id, (a & 0x7FFF) << 16 | c & 0x7FFF);
                    out.accept(place(key, tile, vy, low, high), new double[] {Math.max(tile.x0, nx0), Math.min(tile.x1, nx1), Math.max(tile.z0, nz0), Math.min(tile.z1, nz1)});
                }
            }
        }
    }

    boolean climbs(Place p) {
        if (p.key.ground || p.vy > CLIMB + SLACK || floor(p.low) != floor(p.high)) return false;
        for (FastWorld one : all) if (!one.at(floor(middle(p.tile.x0, p.tile.x1)), floor(p.low), floor(middle(p.tile.z0, p.tile.z1))).has(BlockKind.LADDER)) return false;
        return true;
    }

    Place origin() {
        begin(new ArrayList<Place>());
        return first;
    }

    private void begin(final List<Place> layer) {
        if (area != null) {
            first = null;
            final double fast = area[4];
            standing(area[0], area[1], area[2], area[3], start.posY, start.posY, new java.util.function.BiConsumer<Place, double[]>() {
                @Override
                public void accept(Place p, double[] r) {
                    p.set = ways == null ? ExactLongBox.around(r[0], r[1], r[2], r[3], -fast, fast, -fast, fast)
                        : ExactLongBox.around(r[0], r[1], r[2], r[3], -ways[8], ways[0], -ways[12], ways[4]);
                    if (ways != null && ExactLongBox.SIDES == 8) ExactLongBox.slower(p.set, ways);
                    p.gait = 0;
                    p.since = 0;
                    if (first == null) first = p;
                    layer.add(p);
                }
            });
            return;
        }
        Block b = block(start.posX, start.posZ);
        ProofTiles.Partition partition = b.tiles.of(start.posY, start.motionY, start.onGround);
        double g = settings.grid;
        int a = (int) Math.floor(start.posX / g);
        int c = (int) Math.floor(start.posZ / g);
        ProofTiles.Tile t = partition.touching(start.posX, start.posX, start.posZ, start.posZ).get(0);
        ProofTiles.Tile tile = new ProofTiles.Tile(t.id, Math.max(t.x0, a * g), Math.min(t.x1, a * g + g), Math.max(t.z0, c * g), Math.min(t.z1, c * g + g));
        Key key = new Key(Double.doubleToLongBits(start.posY), 0, start.motionY, start.onGround, b.id, partition.id, t.id, (a & 0x7FFF) << 16 | c & 0x7FFF);
        first = place(key, tile, start.motionY, start.posY, start.posY);
        first.set = ExactLongBox.around(start.posX, start.posX, start.posZ, start.posZ, start.motionX, start.motionX, start.motionZ, start.motionZ);
        first.gait = ProofNode.gait(start);
        first.since = 0;
        layer.add(first);
    }

    void clear() {
        finish = null;
        for (Place p : places.values()) {
            p.set = null;
            p.fresh = null;
            p.early = null;
            p.lines = null;
            p.freshLines = null;
            p.came = null;
            p.sources = null;
            p.late = false;
            p.freshIcy = false;
            p.since = NEVER;
            p.icy = false;
            if (p.tape != null) for (ExactLongTape.Edge e : p.tape.edges) e.seen = false;
        }
        pending.clear();
        goalPlace.sources = null;
        asks = false;
        goalTick = -1;
        stopped = false;
        firstLeft = firstWet = NEVER;
        wet = 0;
    }

    void run(int horizon, final long deadline) throws Exception {
        final int threads = settings.threads;
        final List<Worker> workers = new ArrayList<Worker>();
        for (int i = 0; i < threads; i++) workers.add(new Worker());
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Place> layer = new ArrayList<Place>();
        begin(layer);
        if (watch != null) watch.layer(0, layer);
        long begin = System.nanoTime();
        try {
            for (tick = 0; tick < horizon && !(layer.isEmpty() && pending.isEmpty() && !asks); tick++) {
                final List<Place> now = layer;
                final int then = tick + 1;
                final AtomicInteger next = new AtomicInteger();
                List<Future<?>> jobs = new ArrayList<Future<?>>();
                for (final Worker w : workers) {
                    jobs.add(pool.submit(() -> {
                        for (int i = next.getAndAdd(16); i < now.size(); i = next.getAndAdd(16)) {
                            if (System.nanoTime() > deadline) return;
                            for (int k = i; k < Math.min(now.size(), i + 16); k++) expand(w, now.get(k), then - 1);
                        }
                    }));
                }
                for (Future<?> f : jobs) f.get();
                if (System.nanoTime() > deadline) {
                    stopped = true;
                    front = front(now);
                    break;
                }
                boolean hit = false;
                layer = new ArrayList<Place>();
                for (Worker w : workers) {
                    hit |= w.hit;
                    if (w.left) firstLeft = Math.min(firstLeft, tick);
                    layer.addAll(w.touched);
                    w.touched.clear();
                }
                layer.addAll(pending);
                pending.clear();
                if ((hit || asks) && goalTick < 0) {
                    asks = hops > 0 && new ExactLongHop(this, workers.get(0), 20 * hops).check(goalPlace, then) == ExactLongHop.REFUSED;
                    if (!asks) goalTick = then;
                }
                final List<Place> fresh = layer;
                next.set(0);
                jobs.clear();
                for (int t = 0; t < threads; t++) {
                    jobs.add(pool.submit(() -> {
                        for (int i = next.getAndAdd(256); i < fresh.size(); i = next.getAndAdd(256)) for (int k = i; k < Math.min(fresh.size(), i + 256); k++) settle(fresh.get(k), then);
                    }));
                }
                for (Future<?> f : jobs) f.get();
                if (field != null) layer.removeIf(s -> s.late);
                if (!facts.isEmpty()) bar(layer, then);
                if (hops > 0) land(workers, pool, layer, then);
                if (watch != null) watch.layer(then, layer);
                if (say != null && (tick % 10 == 9 || goalTick == then)) say.accept(line(workers, layer, then, begin));
                if (goalTick >= 0 && !through) {
                    tick = then;
                    break;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        for (Worker w : workers) {
            wet += w.wet;
            firstWet = Math.min(firstWet, w.firstWet);
        }
        open = layer.size() + pending.size() + (asks ? 1 : 0);
        if (say != null) say.accept(line(workers, layer, tick, begin));
    }

    private boolean lands(Place s, int now) {
        if (s.since != now || s.sources == null || !s.key.ground && !climbs(s)) return false;
        for (Place q : s.sources) if (!q.key.ground && !climbs(q)) return true;
        return false;
    }

    private void land(List<Worker> workers, ExecutorService pool, List<Place> layer, final int now) throws Exception {
        final List<Place> asked = new ArrayList<Place>();
        for (Place s : layer) if (lands(s, now)) asked.add(s);
        if (asked.isEmpty()) return;
        long begin = System.nanoTime();
        final AtomicInteger next = new AtomicInteger();
        final java.util.Set<Place> refused = java.util.Collections.newSetFromMap(new ConcurrentHashMap<Place, Boolean>());
        List<Future<?>> jobs = new ArrayList<Future<?>>();
        for (final Worker w : workers) {
            jobs.add(pool.submit(() -> {
                ExactLongHop hop = new ExactLongHop(this, w, hops);
                for (int i = next.getAndIncrement(); i < asked.size(); i = next.getAndIncrement()) {
                    long before = hop.nodes;
                    int found = hop.check(asked.get(i), now);
                    checks.incrementAndGet(found);
                    if (HOPS) {
                        Place p = asked.get(i);
                        System.out.println(String.format(Locale.ROOT, "LAND %s at %d x %.3f y %.3f z %.3f %s starts %d ways %d nearest %.4f %s", found == 0 ? "open" : found == 1 ? "refused" : "tired", now, p.tile.x0, p.low, p.tile.z0, p.key.ground ? "g" : "l", hop.starts, hop.nodes - before, hop.nearest, hop.lastPath));
                    }
                    if (found == ExactLongHop.REFUSED) refused.add(asked.get(i));
                }
                checks.addAndGet(3, hop.nodes);
            }));
        }
        for (Future<?> f : jobs) f.get();
        checks.addAndGet(5, System.nanoTime() - begin);
        for (Place s : refused) postpone(s);
        layer.removeIf(refused::contains);
    }

    private void postpone(Place s) {
        s.fresh = s.set;
        s.freshLines = s.lines;
        s.freshGait = s.gait;
        s.freshIcy = s.icy;
        s.set = null;
        s.lines = null;
        s.early = null;
        s.since = NEVER;
        pending.add(s);
    }

    private void bar(List<Place> layer, int now) {
        List<Place> kept = new ArrayList<Place>(layer.size());
        for (Place s : layer) {
            int until = barred(s);
            if (until >= NEVER && s.vy != HOLD && s.vy != CLIMB) {
                odd++;
                until = 0;
            }
            if (until > now) {
                if (until < NEVER) postpone(s);
                bars++;
            } else kept.add(s);
        }
        layer.clear();
        layer.addAll(kept);
    }

    private int barred(Place s) {
        if (s.barred >= 0) return s.barred;
        int out = 0;
        if (s.key.ground) for (double[] f : facts) if (s.tile.x0 >= f[0] && s.tile.x1 <= f[1] && s.tile.z0 >= f[2] && s.tile.z1 <= f[3] && s.low >= f[4] - ExactCase.GOAL_TOLERANCE / 2 && s.high <= f[4] + ExactCase.GOAL_TOLERANCE / 2) out = Math.max(out, (int) f[5]);
        return s.barred = out;
    }

    String landed() {
        return String.format(Locale.ROOT, "landings open %d refused %d tired %d ways %d programs %d in %.1f s", checks.get(0), checks.get(1), checks.get(2), checks.get(3), checks.get(4), checks.get(5) / 1e9);
    }

    private String line(List<Worker> workers, List<Place> layer, int at, long begin) {
        long tapes = 0;
        long edges = 0;
        long ops = 0;
        long played = 0;
        long reached = 0;
        long dominated = 0;
        long recording = 0;
        long cut = 0;
        for (Worker w : workers) {
            tapes += w.tapes;
            edges += w.edges;
            ops += w.ops;
            played += w.played;
            reached += w.reached;
            dominated += w.dominated;
            recording += w.recording;
            cut += w.cut;
        }
        int old = 0;
        for (Place s : layer) if (s.since < at - 10) old++;
        return String.format(Locale.ROOT, "TICK %d open %d old %d places %d tapes %d edges %.1f ops %.1f played %d reached %.1f cut %.2f dominated %.2f late %d asking %.1f s goal %d recording %.1f of %.1f s memory %d MB %s", at, layer.size(), old, places.size(), tapes,
                edges / (double) Math.max(1, tapes), ops / (double) Math.max(1, tapes), played, reached / (double) Math.max(1, played), cut / (double) Math.max(1, reached + cut), dominated / (double) Math.max(1, reached), late.sum(), asking.sum() / 1e9 / workers.size(), goalTick, recording / 1e9 / workers.size(),
                (System.nanoTime() - begin) / 1e9, (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20, hops > 0 ? landed() : "");
    }

    int backward() {
        Map<Place, List<Place>> before = new IdentityHashMap<Place, List<Place>>();
        List<Place> now = new ArrayList<Place>();
        for (Place p : places.values()) p.need = NEVER;
        for (Place p : places.values()) {
            if (p.tape == null) continue;
            for (ExactLongTape.Edge e : p.tape.edges) {
                if (!e.seen) continue;
                if (e.target == null) {
                    if (p.need == NEVER) now.add(p);
                    p.need = 1;
                    continue;
                }
                List<Place> list = before.get(e.target);
                if (list == null) before.put(e.target, list = new ArrayList<Place>());
                list.add(p);
            }
        }
        int reached = now.size();
        for (int need = 2; !now.isEmpty(); need++) {
            List<Place> then = new ArrayList<Place>();
            for (Place p : now) {
                List<Place> list = before.get(p);
                if (list == null) continue;
                for (Place q : list) {
                    if (q.need <= need) continue;
                    q.need = need;
                    then.add(q);
                }
            }
            reached += then.size();
            now = then;
        }
        return reached;
    }

    long shut() {
        return shut.sum();
    }

    int blocks() {
        return blocks.size();
    }
}

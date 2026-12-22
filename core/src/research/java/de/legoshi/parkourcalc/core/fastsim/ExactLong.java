package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

final class ExactLong {

    static final int BLOCK = 16;
    private static final int MARGIN = 4;
    private static final double SLACK = 1.0e-7;
    private static final double INNER = 1.0e-8;
    private static final double ROUNDING = 1.0e-12;

    interface Ahead {
        boolean dead(double y0, double y1, double vy, boolean ground, ProofSet set, int tick);
    }

    interface Watch {
        void layer(int tick, List<ExactLongStore.Held> entries);
    }

    static final class Settings {
        double grid = Double.parseDouble(System.getProperty("pkc.long.grid", "2"));
        double wide = Double.parseDouble(System.getProperty("pkc.long.wide", "0.088"));
        double slop = Double.parseDouble(System.getProperty("pkc.long.slop", "1e-3"));
        double slip = Double.parseDouble(System.getProperty("pkc.long.slip", "1e-4"));
        int most = Integer.getInteger("pkc.long.sets", 1);
        boolean box = !"false".equals(System.getProperty("pkc.long.box"));
        int threads = Integer.getInteger("pkc.long.threads", 3);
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

    private final class Worker {
        final Map<Integer, ProofRules> rules = new HashMap<Integer, ProofRules>();
        final List<ExactLongStore.Child>[] out;
        final Map<String, ProofTiles.Tile> cut = new HashMap<String, ProofTiles.Tile>();
        long made;
        long wet;
        long steps;
        int firstWet = ExactLongStore.NEVER;
        boolean left;
        List<ExactLongStore.Held> hits = new ArrayList<ExactLongStore.Held>();

        @SuppressWarnings("unchecked")
        Worker(int shards) {
            out = new List[shards];
            for (int i = 0; i < shards; i++) out[i] = new ArrayList<ExactLongStore.Child>();
        }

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
    final ExactLongStore store;
    final List<ExactLongStore.Held> goals = new ArrayList<ExactLongStore.Held>();
    Ahead ahead;
    Watch watch;
    ExactLongStore.Held first;
    int goalTick = -1;
    int tick;
    long made;
    long steps;
    long wet;
    int firstWet = ExactLongStore.NEVER;
    int firstLeft = ExactLongStore.NEVER;
    boolean stopped;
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
        store = new ExactLongStore(64, settings.most, settings.slop, settings.slip, settings.wide);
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

    private void expand(Worker w, final ExactLongStore.Held from) {
        ProofTiles.Tile tile = from.place.tile;
        Block b = block(middle(tile.x0, tile.x1), middle(tile.z0, tile.z1));
        ProofRules rules = w.rules(b);
        for (int t : b.times) {
            if (last[t] < from.tick) continue;
            if (from.low == from.high) {
                step(w, rules, b, from, t, from.low, from.low, from.low, null);
                continue;
            }
            ProofHeights heights = new ProofHeights(all[t], from.set, from.low, from.high, from.place.vy);
            for (double[] part : heights.parts(from.low, from.high, from.place.vy)) {
                if (part[1] - part[0] < 1.0e-8 && heights.grazes(tile, part[2])) continue;
                step(w, rules, b, from, t, part[0], part[1], part[2], heights);
            }
        }
    }

    private static double middle(double a, double b) {
        return Double.isInfinite(a) ? b - 1.0e-6 : Double.isInfinite(b) ? a + 1.0e-6 : (a + b) / 2;
    }

    private void step(final Worker w, ProofRules rules, final Block b, final ExactLongStore.Held from, int time, final double low, final double high,
                      final double at, final ProofHeights heights) {
        ExactLongStore.Place p = from.place;
        w.steps++;
        rules.unsupported = false;
        rules.leftRegion = false;
        rules.step(new ProofNode(time, at, p.vy, p.key.ground, 0, 0, from.gait, from.set, p.tile), new Consumer<ProofNode>() {
            @Override
            public void accept(ProofNode node) {
                if (node.set == null || node.set.empty()) return;
                double y0 = node.y;
                double y1 = node.y;
                if (heights != null && !heights.fixed(node.y)) {
                    y0 = low + (node.y - at) - ROUNDING;
                    y1 = high + (node.y - at) + ROUNDING;
                }
                child(w, b, from, node, y0, y1);
            }
        });
        if (rules.leftRegion) w.left = true;
        else if (rules.unsupported) {
            w.wet++;
            w.firstWet = Math.min(w.firstWet, from.tick);
        }
    }

    private void child(Worker w, Block b, ExactLongStore.Held from, ProofNode node, double y0, double y1) {
        w.made++;
        if (settings.box && !(node.set instanceof ExactLongBox)) node.set = ExactLongBox.of(node.set);
        if (y1 < lowest - 1.0) return;
        if (goal.possible(node, y0, y1)) {
            if (w.hits.isEmpty() || w.hits.get(w.hits.size() - 1) != from) w.hits.add(from);
        }
        ProofTiles.Tile t = node.tile;
        double x0 = Math.max(t.x0 + INNER, -node.set.support(-1, 0, 0));
        double x1 = Math.min(t.x1 - INNER, node.set.support(1, 0, 0));
        double z0 = Math.max(t.z0 + INNER, -node.set.support(0, -1, 0));
        double z1 = Math.min(t.z1 - INNER, node.set.support(0, 1, 0));
        if (x0 > x1) x0 = x1 = Math.max(t.x0 + INNER, Math.min(t.x1 - INNER, (x0 + x1) / 2));
        if (z0 > z1) z0 = z1 = Math.max(t.z0 + INNER, Math.min(t.z1 - INNER, (z0 + z1) / 2));
        if (x1 < world[0] - 1 || x0 > world[2] + 1 || z1 < world[1] - 1 || z0 > world[3] + 1) {
            w.left = true;
            return;
        }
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
                    put(w, own, from, node, t, a0 == a1 && c0 == c1, a, c, y0, y1);
                    continue;
                }
                double nx0 = Math.max(x0, gx0);
                double nx1 = Math.min(x1, gx0 + g);
                double nz0 = Math.max(z0, gz0);
                double nz1 = Math.min(z1, gz0 + g);
                ProofTiles.Partition partition = own.tiles.of(node.y, node.vy, node.ground);
                List<ProofTiles.Tile> tiles = partition.touching(nx0, nx1, nz0, nz1);
                ProofNode other = new ProofNode(node.tick, node.y, node.vy, node.ground, 0, partition.id, node.gait, node.set, null);
                for (ProofTiles.Tile o : tiles) put(w, own, from, other, o, a0 == a1 && c0 == c1 && tiles.size() == 1, a, c, y0, y1);
            }
        }
    }

    private void put(Worker w, Block own, ExactLongStore.Held from, ProofNode node, ProofTiles.Tile t, boolean whole, int a, int c, double y0, double y1) {
        double g = settings.grid;
        ProofSet set = node.set;
        ProofTiles.Tile tile = new ProofTiles.Tile(t.id, Math.max(t.x0, a * g), Math.min(t.x1, a * g + g), Math.max(t.z0, c * g), Math.min(t.z1, c * g + g));
        if (tile.x0 >= tile.x1 || tile.z0 >= tile.z1) return;
        if (!whole) {
            set = set.cutPlace(0, tile.x0 - SLACK, tile.x1 + SLACK);
            if (set != null) set = set.cutPlace(1, tile.z0 - SLACK, tile.z1 + SLACK);
            if (set == null) return;
        }
        if (ahead != null && ahead.dead(y0, y1, node.vy, node.ground, set, from.tick + 1)) return;
        boolean exact = settings.wide <= 0.0 || node.ground && own.tiles.level(node.y);
        long y = exact ? Double.doubleToLongBits(node.y + 0.0) : (long) Math.floor(y0 / settings.wide);
        int cell = (a & 0x7FFF) << 16 | c & 0x7FFF;
        ExactLongStore.Key key = new ExactLongStore.Key(y, node.vy, node.ground, own.id, node.cellZ, t.id, cell);
        w.out[store.shard(key)].add(new ExactLongStore.Child(key, tile, node.vy, set, y0, y1, node.gait, from));
    }

    private void begin(List<ExactLongStore.Held> layer) {
        Block b = block(start.posX, start.posZ);
        ProofTiles.Partition partition = b.tiles.of(start.posY, start.motionY, start.onGround);
        double g = settings.grid;
        int a = (int) Math.floor(start.posX / g);
        int c = (int) Math.floor(start.posZ / g);
        ProofTiles.Tile t = partition.touching(start.posX, start.posX, start.posZ, start.posZ).get(0);
        ProofTiles.Tile tile = new ProofTiles.Tile(t.id, Math.max(t.x0, a * g), Math.min(t.x1, a * g + g), Math.max(t.z0, c * g), Math.min(t.z1, c * g + g));
        ExactLongStore.Key key = new ExactLongStore.Key(Double.doubleToLongBits(start.posY), start.motionY, start.onGround, b.id, partition.id, t.id, (a & 0x7FFF) << 16 | c & 0x7FFF);
        ExactLongStore.Place place = new ExactLongStore.Place(key, tile, start.motionY);
        first = new ExactLongStore.Held(place, 0, settings.box ? ExactLongBox.at(start.posX, start.posZ, start.motionX, start.motionZ)
                : ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ), start.posY, start.posY, ProofNode.gait(start));
        place.held[place.count++] = first;
        store.places[store.shard(key)].put(key, place);
        layer.add(first);
    }

    void run(int horizon, long deadline) throws Exception {
        final int threads = settings.threads;
        final List<Worker> workers = new ArrayList<Worker>();
        for (int i = 0; i < threads; i++) workers.add(new Worker(store.places.length));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<ExactLongStore.Held> layer = new ArrayList<ExactLongStore.Held>();
        begin(layer);
        if (watch != null) watch.layer(0, layer);
        long begin = System.nanoTime();
        try {
            for (tick = 0; tick < horizon && !layer.isEmpty(); tick++) {
                final List<ExactLongStore.Held> now = layer;
                final AtomicInteger next = new AtomicInteger();
                List<Future<?>> jobs = new ArrayList<Future<?>>();
                for (final Worker w : workers) {
                    jobs.add(pool.submit(() -> {
                        for (int i = next.getAndAdd(8); i < now.size(); i = next.getAndAdd(8)) {
                            if (System.nanoTime() > deadline) return;
                            for (int k = i; k < Math.min(now.size(), i + 8); k++) expand(w, now.get(k));
                        }
                    }));
                }
                for (Future<?> f : jobs) f.get();
                if (System.nanoTime() > deadline) {
                    stopped = true;
                    break;
                }
                boolean hit = false;
                for (Worker w : workers) {
                    goals.addAll(w.hits);
                    hit |= !w.hits.isEmpty();
                    w.hits.clear();
                    if (w.left) firstLeft = Math.min(firstLeft, tick);
                }
                if (hit && goalTick < 0) goalTick = tick + 1;
                final AtomicInteger shard = new AtomicInteger();
                final List<List<ExactLongStore.Held>> made = new ArrayList<List<ExactLongStore.Held>>();
                jobs.clear();
                final int then = tick + 1;
                for (int i = 0; i < threads; i++) {
                    final List<ExactLongStore.Held> out = new ArrayList<ExactLongStore.Held>();
                    made.add(out);
                    jobs.add(pool.submit(() -> {
                        for (int s = shard.getAndIncrement(); s < store.places.length; s = shard.getAndIncrement()) {
                            List<ExactLongStore.Place> touched = new ArrayList<ExactLongStore.Place>();
                            for (Worker w : workers) {
                                store.take(s, w.out[s], touched);
                                w.out[s].clear();
                            }
                            store.settle(touched, then, out);
                        }
                    }));
                }
                for (Future<?> f : jobs) f.get();
                layer = new ArrayList<ExactLongStore.Held>();
                for (List<ExactLongStore.Held> out : made) layer.addAll(out);
                if (watch != null) watch.layer(then, layer);
                if (say != null && (tick % 5 == 4 || hit && goalTick == tick + 1)) {
                    say.accept(String.format(java.util.Locale.ROOT, "TICK %d open %d old %d steps %d made %d places %d first goal %d seconds %.1f memory %d MB", tick + 1, layer.size(), old(layer), sum(workers, true), sum(workers, false), store.size(), goalTick,
                            (System.nanoTime() - begin) / 1e9, (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20));
                }
            }
        } finally {
            pool.shutdownNow();
        }
        for (Worker w : workers) {
            made += w.made;
            steps += w.steps;
            wet += w.wet;
            firstWet = Math.min(firstWet, w.firstWet);
        }
    }

    private static int old(List<ExactLongStore.Held> layer) {
        int n = 0;
        for (ExactLongStore.Held h : layer) if (h.place.since < h.tick - 10) n++;
        return n;
    }

    private static long sum(List<Worker> workers, boolean steps) {
        long n = 0;
        for (Worker w : workers) n += steps ? w.steps : w.made;
        return n;
    }

    int blocks() {
        return blocks.size();
    }
}

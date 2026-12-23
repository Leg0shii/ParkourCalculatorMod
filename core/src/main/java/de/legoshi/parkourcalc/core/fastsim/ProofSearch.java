package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class ProofSearch {

    static final class Goal {
        final double minX;
        final double maxX;
        final double minZ;
        final double maxZ;
        final double y;
        final double tolerance;

        Goal(double minX, double maxX, double minZ, double maxZ, double y, double tolerance) {
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
            this.y = y;
            this.tolerance = tolerance;
        }

        boolean possible(ProofNode node, double low, double high) {
            if (!node.ground || y < low - tolerance || y > high + tolerance) return false;
            ProofSet cut = node.set.cutPlace(ProofSet.X, minX, maxX);
            if (cut == null) return false;
            cut = cut.cutPlace(ProofSet.Z, minZ, maxZ);
            return cut != null && !cut.empty();
        }

        double least(double dx, double dz) {
            return Math.min(dx * minX, dx * maxX) + Math.min(dz * minZ, dz * maxZ);
        }
    }

    static final class Entry {
        final ProofNode node;
        final Entry parent;
        final int joins;
        final double low;
        final double high;
        List<Entry> sources;
        List<Entry> late;
        int toGoal;
        double[] probe;
        int cases = 63;
        boolean own;
        int id;
        volatile boolean hit;
        volatile boolean alive;
        ExactHeights shape;

        Entry(ProofNode node, Entry parent, int joins, double low, double high) {
            this.low = low;
            this.high = high;
            this.node = node;
            this.parent = parent;
            this.joins = joins;
            node.low = low;
            node.high = high;
        }

        Entry(ProofNode node, Entry parent, int joins, ExactHeights shape) {
            this(node, parent, joins, shape.low(), shape.high());
            this.shape = shape;
        }

        boolean level() {
            return shape == null && high - low < LEVEL;
        }

        double slow() {
            return shape == null ? node.vy : shape.slowest();
        }

        double fast() {
            return shape == null ? node.vy : shape.fastest();
        }
    }

    static final class Key {
        final long y;
        final long vy;
        final boolean ground;
        final int cellX;
        final int cellZ;
        final int gait;

        Key(ProofNode n, double low, double wide, boolean exact) {
            y = exact ? Double.doubleToLongBits(n.y + 0.0) : (long) Math.floor((low + fallen(n) + GRAZE) / wide);
            vy = Double.doubleToLongBits(n.vy + 0.0);
            ground = n.ground;
            cellX = n.cellX;
            cellZ = n.cellZ;
            gait = n.gait;
        }

        Key(ProofNode n, ExactHeights shape, double wide, double fast) {
            y = (long) Math.floor((shape.low() + shape.high()) / 2.0 / wide);
            vy = (long) Math.floor((shape.slowest() + shape.fastest()) / 2.0 / fast);
            ground = n.ground;
            cellX = n.cellX;
            cellZ = n.cellZ;
            gait = n.gait | RANGED;
        }

        int shard() {
            return hashCode() >>> 7 & SHARDS - 1;
        }

        @Override
        public boolean equals(Object o) {
            Key k = (Key) o;
            return y == k.y && vy == k.vy && ground == k.ground && cellX == k.cellX && cellZ == k.cellZ && gait == k.gait;
        }

        @Override
        public int hashCode() {
            long h = y * 0x9E3779B97F4A7C15L + vy;
            h = (h ^ h >>> 31) * 0xBF58476D1CE4E5B9L + cellX * 40503L + cellZ * 5L + gait;
            h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
            return (int) (h >>> 32) ^ (ground ? 1 : 0);
        }
    }

    static final class Result {
        int goalTick = -1;
        int reachedLayers;
        long nodes;
        long made;
        long joins;
        long pruned;
        long doubled;
        long ahead;
        long repeated;
        double seconds;
        boolean stopped;
        Entry goal;
        final List<List<Entry>> layers = new ArrayList<List<Entry>>();
        final List<Integer> perLayer = new ArrayList<Integer>();
    }

    interface Watch {
        void layer(int tick, Collection<Entry> entries);
    }

    private static final double ROUNDING = 1.0e-12;
    private static final double LEAD = 50.0;
    private static final double DROP = 3.92;
    private static final double GRAZE = 1.0e-9;
    private static final double LEVEL = 1.0e-6;
    private static final double SPARE = Double.parseDouble(System.getProperty("pkc.proof.spare", "0.25"));
    private static final int SHARDS = 64;
    private static final int CHUNK = 16;
    private static final int LATE = Integer.getInteger("pkc.proof.late", 1);
    private static final int EARLY = Integer.getInteger("pkc.proof.early", 20);
    static final int ANGLES = ProofSet.ANGLES;
    private static final double[] LEADS = {0.0, 2.0, 6.0};
    private static final int MOST_SPEEDS = 6;
    private static final int RANGED = 1 << 30;
    private static final boolean LIFTS = !"false".equals(System.getProperty("pkc.heights.lifts"));
    private static final double SWUM = 0.02;
    private static final boolean AIMED = !"false".equals(System.getProperty("pkc.heights.aimed"));

    private final Supplier<ProofRules> rules;
    private final ProofReach reach;
    private final Goal goal;
    private final int horizon;
    private final int threads;
    private final int setsPerKey;
    int[] setsAt;
    int[] levelSetsAt;
    private final double near;
    private final long deadline;
    private final boolean prune;
    private final Watch watch;
    double once;
    double[] frame;
    private final Map<Key, List<Entry>> seen = new HashMap<Key, List<Entry>>();
    private final double[] least = new double[ANGLES];
    private final double[] dirX = new double[ANGLES];
    private final double[] dirZ = new double[ANGLES];
    ProofMap map;
    ExactLookAhead[] ahead = {};
    private boolean looking = true;
    private long asked;
    private long lookedAt;
    private long lookedDead;
    private int blind;
    private static final int LOOKED = 5000;
    private static final int RARE = 50;
    private static final int BLIND = 3;
    ProofTrail trail;
    double[][] cuts;
    ProofTiles tiles;
    boolean through;
    ExactGate gate;
    boolean branches;
    boolean rough;
    int sectors;
    BooleanSupplier stop;
    double wide = ProofReach.WIDEST;
    double speeds;
    private volatile Boolean slime;
    ProofLiquids liquids;
    boolean unsupported;
    boolean leftRegion;

    ProofSearch(Supplier<ProofRules> rules, ProofReach reach, Goal goal, int horizon, int threads, int setsPerKey, double near,
                boolean prune, long nanos, Watch watch) {
        this.rules = rules;
        this.reach = reach;
        this.goal = goal;
        this.horizon = horizon;
        this.threads = threads;
        this.setsPerKey = setsPerKey;
        this.near = near;
        this.prune = prune;
        this.deadline = System.nanoTime() + nanos;
        this.watch = watch;
        double[][] axes = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
        for (int i = 0; i < ANGLES; i++) {
            double a = 2.0 * Math.PI * i / ANGLES;
            boolean axis = i % (ANGLES / 4) == 0;
            dirX[i] = axis ? axes[i / (ANGLES / 4)][0] : StrictMath.cos(a);
            dirZ[i] = axis ? axes[i / (ANGLES / 4)][1] : StrictMath.sin(a);
            least[i] = goal.least(dirX[i], dirZ[i]);
        }
    }

    boolean alive(ProofNode node, double[] lines) {
        for (int i = 0; i < ANGLES; i++) {
            if (!ProofReach.possible(node.set, lines, dirX[i], dirZ[i], least[i])) return false;
        }
        return true;
    }

    private static final class Made {
        final List<Map<Key, List<Entry>>> shards = new ArrayList<Map<Key, List<Entry>>>(SHARDS);
        long made;
        long pruned;
        long doubled;
        long ahead;
        Entry hit;
        final long[] joinsOf = new long[SHARDS];

        Made() {
            for (int i = 0; i < SHARDS; i++) shards.add(new HashMap<Key, List<Entry>>());
        }

        long joins() {
            long sum = 0;
            for (long n : joinsOf) sum += n;
            return sum;
        }
    }

    private static final double[] PROBE_X = new double[8];
    private static final double[] PROBE_Z = new double[8];

    static {
        for (int i = 0; i < 8; i++) {
            PROBE_X[i] = StrictMath.cos(Math.PI * i / 4.0);
            PROBE_Z[i] = StrictMath.sin(Math.PI * i / 4.0);
        }
    }

    private static double[] probe(Entry entry) {
        double[] found = entry.probe;
        if (found != null) return found;
        found = new double[8 * LEADS.length];
        for (int i = 0, n = 0; i < 8; i++) for (double lead : LEADS) found[n++] = entry.node.set.support(PROBE_X[i], PROBE_Z[i], lead);
        entry.probe = found;
        return found;
    }

    private static double growth(double[] a, double[] b) {
        double over = 0.0;
        double under = 0.0;
        for (int i = 0; i < a.length; i++) {
            over = Math.max(over, a[i] - b[i]);
            under = Math.max(under, b[i] - a[i]);
        }
        return Math.min(over, under);
    }

    private Key key(ProofNode node, double low, ExactHeights shape) {
        return shape == null ? new Key(node, low, wide, node.ground && (wide == ProofReach.WIDEST || tiles.level(node.y))) : new Key(node, shape, wide, speeds);
    }

    private static boolean covers(Entry e, ProofSet set, double low, double high, ExactHeights shape) {
        if (e.low > low || e.high < high) return false;
        return (shape == null ? e.shape == null : e.shape != null && e.shape.holds(shape)) && e.node.set.holds(set);
    }

    private static boolean held(Made made, Key key, ProofSet set, double low, double high, ExactHeights shape, Entry parent) {
        int shard = key.shard();
        List<Entry> list = made.shards.get(shard).get(key);
        if (list == null) return false;
        for (Entry e : list) {
            if (!covers(e, set, low, high, shape)) continue;
            made.joinsOf[shard]++;
            if (e.sources != null && e.sources.get(e.sources.size() - 1) != parent) e.sources.add(parent);
            return true;
        }
        return false;
    }

    private void add(Made made, Key key, Entry entry) {
        int shard = key.shard();
        Map<Key, List<Entry>> map = made.shards.get(shard);
        List<Entry> list = map.get(key);
        if (list == null) {
            list = new ArrayList<Entry>(1);
            map.put(key, list);
        }
        ProofNode node = entry.node;
        int best = -1;
        int most = setsAt == null ? setsPerKey : levelSetsAt != null && entry.level() ? levelSetsAt[node.tick] : setsAt[node.tick];
        double bestGrowth = Double.POSITIVE_INFINITY;
        int alike = 0;
        for (int i = 0; i < list.size(); i++) {
            Entry other = list.get(i);
            if (entry.shape == null ? Math.max(entry.high, other.high) - Math.min(entry.low, other.low) > most(node) : !entry.shape.near(other.shape, wide, speeds)) continue;
            alike++;
            double growth = most == 1 ? 0.0 : growth(probe(entry), probe(other));
            if (growth < bestGrowth) {
                bestGrowth = growth;
                best = i;
            }
        }
        if (best < 0 || bestGrowth > near && alike < most) {
            list.add(entry);
            return;
        }
        Entry into = list.get(best);
        if (!into.own) into.node.set = into.node.set.copy();
        into.node.set.join(node.set);
        double low = Math.min(entry.low, into.low);
        double high = Math.max(entry.high, into.high);
        Entry joined = into.shape == null ? new Entry(into.node, into.parent, into.joins + entry.joins + 1, low, high)
                : new Entry(into.node, into.parent, into.joins + entry.joins + 1, into.shape.join(entry.shape));
        joined.own = true;
        joined.sources = into.sources;
        if (into.probe != null && entry.probe != null) {
            joined.probe = into.probe;
            for (int i = 0; i < joined.probe.length; i++) joined.probe[i] = Math.max(joined.probe[i], entry.probe[i]);
        }
        if (joined.sources != null) for (Entry s : entry.sources) if (joined.sources.get(joined.sources.size() - 1) != s) joined.sources.add(s);
        list.set(best, joined);
        made.joinsOf[shard]++;
    }

    private double most(ProofNode node) {
        return node.ground ? wide : (1.0 + SPARE) * wide + GRAZE;
    }

    private void looks(Result result) {
        if (!looking) {
            looking = --blind <= 0;
            lookedAt = asked;
            lookedDead = result.ahead;
            return;
        }
        long since = asked - lookedAt;
        if (since < LOOKED) return;
        looking = (long) RARE * (result.ahead - lookedDead) >= since;
        blind = BLIND;
        lookedAt = asked;
        lookedDead = result.ahead;
    }

    private static void spread(ProofNode node, double low, double high, double slow, double fast) {
        node.low = low;
        node.high = high;
        node.slow = slow;
        node.fast = fast;
    }

    private boolean dead(ProofNode node, double low, double high, double slow, double fast, int left) {
        spread(node, low, high, slow, fast);
        for (ExactLookAhead a : ahead) if ((looking || a.always()) && a.dead(node, left)) return true;
        return false;
    }

    private boolean hopeless(ProofNode node, double low, double high, double slow, double fast, int left) {
        spread(node, low, high, slow, fast);
        for (ExactLookAhead a : ahead) if ((liquids == null || a.swims()) && (looking || a.always()) && a.rough(node, left)) return true;
        return false;
    }

    private boolean sunk(ProofNode node, double low, double high, double slow, double fast, int left) {
        spread(node, low, high, slow, fast);
        for (ExactLookAhead a : ahead) if (a.swims() && a.dead(node, left)) return true;
        return false;
    }

    private ProofSet framed(ProofSet set) {
        boolean in = -set.support(-1, 0, 0) >= frame[0] && set.support(1, 0, 0) <= frame[3] && -set.support(0, -1, 0) >= frame[2] && set.support(0, 1, 0) <= frame[5];
        if (in) return set;
        ProofSet part = set.cutPlace(ProofSet.X, frame[0], frame[3]);
        if (part != null) part = part.cutPlace(ProofSet.Z, frame[2], frame[5]);
        return part == null || part.empty() ? null : part;
    }

    private ProofNode trimmed(ProofNode node, double[] lines) {
        ProofSet set = node.set;
        for (int axis = 0; axis < 2; axis++) {
            double low = Double.NEGATIVE_INFINITY;
            double high = Double.POSITIVE_INFINITY;
            for (int side = -1; side <= 1; side += 2) {
                double dx = axis == 0 ? side : 0;
                double dz = axis == 0 ? 0 : side;
                double limit = ProofReach.reachable(set, lines, dx, dz, goal.least(dx, dz));
                if (-set.support(-dx, -dz, 0.0) >= limit) continue;
                if (side > 0) low = limit;
                else high = -limit;
            }
            if (low == Double.NEGATIVE_INFINITY && high == Double.POSITIVE_INFINITY) continue;
            set = set.cutPlace(axis, low, high);
            if (set == null) return null;
        }
        return set == node.set ? node : new ProofNode(node.tick, node.y, node.vy, node.ground, node.cellX, node.cellZ, node.gait, set, node.tile);
    }

    private ProofRules.Wanted wanted(final int tick, final double below, final double above) {
        if (trail == null) return null;
        return new ProofRules.Wanted() {
            @Override
            public boolean level(double y, double vy, boolean ground) {
                return ground && Math.abs(y - goal.y) <= wide + above - below + 1.0 || trail.level(tick, y + Math.min(0.0, below), y + Math.max(0.0, above), vy, ground);
            }
        };
    }

    private ProofRules.Wanted wanted(final int tick, ExactHeights.Piece piece) {
        if (trail == null || !AIMED) return null;
        final double turn = Math.max(0.0, Math.max(piece.shape.fastest() - piece.v, piece.v - piece.shape.slowest())) + ROUNDING;
        final double below = Math.max(0.0, piece.y - piece.shape.low()) + turn;
        final double above = Math.max(0.0, piece.shape.high() - piece.y) + turn;
        return new ProofRules.Wanted() {
            @Override
            public boolean level(double y, double vy, boolean ground) {
                return ground && Math.abs(y - goal.y) <= wide + above + below + 1.0 || trail.level(tick, y - below, y + above, vy - turn, vy + turn, ground);
            }
        };
    }

    private void expand(Entry from, ProofRules own, Made made) {
        RunGroup.check();
        ProofNode n = from.node;
        if (from.shape != null) {
            ProofTiles.Tile tile = own.tile(n);
            Map<Move, Held> moved = new LinkedHashMap<Move, Held>();
            for (ExactHeights.Turn turn : from.shape.turns(own, own.worldAt(n.tick), n, tile, LIFTS && !slime && wide >= SWUM)) {
                own.heightMode = turn.mode;
                for (ExactHeights.Piece piece : turn.pieces) {
                    if (ExactHeights.thin(piece) && turn.heights.grazes(tile, piece.y)) continue;
                    made.doubled++;
                    own.wanted = wanted(n.tick + 1, piece);
                    for (double soft : piece.turns()) {
                        own.soft = soft;
                        own.step(new ProofNode(n.tick, piece.y, piece.v, n.ground, n.cellX, n.cellZ, n.gait, n.set, n.tile), sink(piece, turn.heights, moved, made));
                    }
                    own.soft = 0.0;
                }
            }
            own.heightMode = 0;
            for (Held held : moved.values()) take(from, held, made);
            return;
        }
        if (from.low == from.high) {
            own.wanted = wanted(n.tick + 1, 0.0, 0.0);
            own.step(n, sink(from, new double[] {n.y, n.y, n.y}, null, made));
            return;
        }
        ProofHeights heights = new ProofHeights(own.worldAt(n.tick), n.set, from.low, from.high, n.vy, n.vy, n.ground, own.effects);
        ProofTiles.Tile tile = own.tile(n);
        for (double[] part : heights.parts(from.low, from.high, n.vy, heights.liquid() ? ExactHeights.pulls(n.crouched() ? ExactBlocksGame.LOW : ExactWater.TALL, own.water, own.worldAt(n.tick), n.set, tile) : null)) {
            if (part[1] - part[0] < 1.0e-8 && heights.grazes(tile, part[2])) continue;
            made.doubled++;
            own.wanted = wanted(n.tick + 1, part[0] - part[2], part[1] - part[2]);
            own.step(new ProofNode(n.tick, part[2], n.vy, n.ground, n.cellX, n.cellZ, n.gait, n.set, n.tile), sink(from, part, heights, made));
        }
    }

    private ProofNode eased(ProofNode n) {
        if (n.set == null || n.gait == 0) return n;
        int gait = rough || n.set instanceof ProofBox ? n.gait & ~(ProofNode.CONTACT | ProofNode.SLOW) : n.ground ? n.gait & ~ProofNode.SLOW : n.gait;
        return gait == n.gait ? n : new ProofNode(n.tick, n.y, n.vy, n.ground, n.cellX, n.cellZ, gait, n.set, n.tile);
    }

    private Consumer<ProofNode> sink(final Entry parent, final double[] part, final ProofHeights heights, final Made made) {
        return new Consumer<ProofNode>() {
            @Override
            public void accept(ProofNode given) {
                made.made++;
                ProofNode node = eased(given);
                if (node.set == null || node.set.empty()) return;
                double from = node.y;
                double to = node.y;
                if (heights != null) {
                    double[] range = ProofHeights.moved(part, node.y, heights.fixed(node.y, given.byV), node.ground, ROUNDING);
                    from = range[0];
                    to = range[1];
                }
                if (speeds > 0.0 && !node.ground && ExactHeights.wet(given.keepV)) take(parent, node, from, to, ExactHeights.span(from, to, node.vy), made);
                else shared(parent, node, from, to, made);
            }
        };
    }

    private static double fallen(ProofNode node) {
        return node.ground ? 0.0 : LEAD * node.vy + DROP * node.tick;
    }

    private void shared(Entry parent, ProofNode node, double from, double to, Made made) {
        double fallen = fallen(node);
        double line = (Math.floor((from + fallen + GRAZE) / wide) + 1.0) * wide - fallen;
        if (node.ground || to - line <= SPARE * wide) {
            take(parent, node, from, to, null, made);
            return;
        }
        take(parent, node, from, line, null, made);
        double middle = (line + to) / 2.0;
        take(parent, new ProofNode(node.tick, middle, node.vy, node.ground, node.cellX, node.cellZ, node.gait, node.set, node.tile), line, to, null, made);
    }

    private static final class Move {
        final long y;
        final long vy;
        final double byV;
        final double keepV;
        final ProofNode node;

        Move(ExactHeights.Piece piece, ProofNode node, boolean level, double byV, double keepV) {
            y = Math.round((level ? node.y : node.y - piece.y - byV * piece.v) * 1.0e9);
            vy = Math.round((node.vy - keepV * piece.v) * 1.0e9);
            this.byV = level ? 2.0 : byV;
            this.keepV = keepV;
            this.node = node;
        }

        @Override
        public boolean equals(Object o) {
            Move m = (Move) o;
            return y == m.y && vy == m.vy && byV == m.byV && keepV == m.keepV && node.cellX == m.node.cellX && node.cellZ == m.node.cellZ
                    && node.gait == m.node.gait && node.ground == m.node.ground;
        }

        @Override
        public int hashCode() {
            return (int) (y * 31 + vy) * 31 + node.cellX * 40503 + node.cellZ * 5 + node.gait;
        }
    }

    private static final class Held {
        ProofNode node;
        ExactHeights shape;
        final double keepV;
        boolean own;

        Held(ProofNode node, ExactHeights shape, double keepV) {
            this.node = node;
            this.shape = shape;
            this.keepV = keepV;
        }

        void join(ProofNode more, ExactHeights with) {
            if (!own) node.set = node.set.copy();
            own = true;
            node.set.join(more.set);
            shape = shape.join(with);
        }
    }

    private void take(Entry parent, Held held, Made made) {
        ProofNode node = held.node;
        ExactHeights shape = held.shape;
        double[] all = shape.speeds();
        boolean plain = all != null && all.length == 1 && held.keepV == 0.0 && shape.high() - shape.low() <= wide;
        if (plain && Math.abs(node.vy - all[0]) > 1.0e-12) node = new ProofNode(node.tick, node.y, all[0], node.ground, node.cellX, node.cellZ, node.gait, node.set, node.tile);
        take(parent, node, shape.low(), shape.high(), plain ? null : shape, made);
    }

    private static boolean slime(FastWorld world, ProofMap.Pad[] useful) {
        for (ProofMap.Pad p : useful) {
            if (p.slime) return true;
            for (int x = (int) Math.floor(p.x0 - 1.0); x <= p.x1 + 1.0; x++) {
                for (int z = (int) Math.floor(p.z0 - 1.0); z <= p.z1 + 1.0; z++) {
                    for (int y = (int) Math.floor(p.low - 1.5); y <= p.high; y++) if (world.at(x, y, z).has(BlockKind.SLIME)) return true;
                }
            }
        }
        return false;
    }

    private boolean slime(ProofRules rules, int horizon) {
        FastWorld last = null;
        for (int t = 0; t <= horizon; t++) {
            FastWorld world = rules.worldAt(t);
            if (world != last && (world.near(world.minX(), world.minY(), world.minZ(), world.maxX(), world.maxY(), world.maxZ()) & BlockKind.SLIME) != 0
                    && (map == null || !prune || slime(world, map.useful()))) return true;
            last = world;
        }
        return false;
    }

    private Consumer<ProofNode> sink(final ExactHeights.Piece piece, final ProofHeights heights, final Map<Move, Held> moved, final Made made) {
        return new Consumer<ProofNode>() {
            @Override
            public void accept(ProofNode given) {
                made.made++;
                ProofNode node = eased(given);
                if (node.set == null || node.set.empty()) return;
                boolean level = heights.fixed(node.y, given.byV);
                ExactHeights shape = ExactHeights.after(piece, node.y, node.vy, level, node.ground, given.byV, given.keepV);
                Move move = new Move(piece, node, level, given.byV, given.keepV);
                Held held = moved.get(move);
                if (held == null) moved.put(move, new Held(node, shape, given.keepV));
                else held.join(node, shape);
            }
        };
    }

    private double[] lines(ProofNode node, double from, double to, ExactHeights shape, int left) {
        if (left > EARLY && (trail != null || node.set instanceof ProofBox)) return null;
        if (shape == null) return reach.ways(left, from, to, node.vy, node.ground);
        double[] all = shape.speeds();
        if (all == null || all.length > MOST_SPEEDS) return null;
        double[] out = new double[0];
        for (double speed : all) {
            double[] range = shape.at(speed);
            if (range == null) continue;
            double[] more = reach.ways(left, range[0], range[1], speed, node.ground);
            int n = out.length;
            out = Arrays.copyOf(out, n + more.length);
            System.arraycopy(more, 0, out, n, more.length);
        }
        return out;
    }

    private void take(Entry parent, ProofNode node, double from, double to, ExactHeights shape, Made made) {
        double[] bounds = cuts == null || node.tick >= cuts.length ? null : cuts[node.tick];
        if (bounds != null) {
            ProofSet part = node.set.cutPlace(ProofSet.X, bounds[0], bounds[1]);
            if (part != null) part = part.cutPlace(ProofSet.Z, bounds[2], bounds[3]);
            if (part == null || part.empty()) {
                made.pruned++;
                return;
            }
            node = new ProofNode(node.tick, node.y, node.vy, node.ground, node.cellX, node.cellZ, node.gait, part, node.tile);
        }
        if (frame != null) {
            ProofSet part = framed(node.set);
            if (part == null) {
                made.pruned++;
                return;
            }
            if (part != node.set) node = new ProofNode(node.tick, node.y, node.vy, node.ground, node.cellX, node.cellZ, node.gait, part, node.tile);
        }
        if (gate != null) {
            node = gate.pin(node, from, to);
            if (node == null || gate.bans(node, from, to)) return;
        }
        if (goal.possible(node, from, to) && (gate == null || gate.due(node.tick))) {
            if (made.hit == null) made.hit = new Entry(node, parent, 0, from, to);
            parent.hit = true;
            parent.alive = true;
            if (gate != null && gate.take(node, from, to, shape == null ? node.vy : shape.slowest(), shape == null ? node.vy : shape.fastest())) return;
        }
        Key key = key(node, from, shape);
        if (held(made, key, node.set, from, to, shape, parent)) return;
        double slow = shape == null ? node.vy : shape.slowest();
        double fast = shape == null ? node.vy : shape.fastest();
        if (trail != null) {
            ProofSet kept = trail.within(node.tick, from, to, slow, fast, node.ground, node.set, node.tile);
            if (kept == null) {
                made.pruned++;
                return;
            }
            if (kept != node.set) node = new ProofNode(node.tick, node.y, node.vy, node.ground, node.cellX, node.cellZ, node.gait, kept, node.tile);
        }
        if (prune) {
            int left = horizon - node.tick;
            ProofNode cut = null;
            boolean wet = false;
            if (!once(node) ? liquids != null && sunk(node, from, to, slow, fast, left) : hopeless(node, from, to, slow, fast, left)) {
                made.pruned++;
                made.ahead++;
                return;
            }
            boolean ahead = map == null || (once(node) ? map.near(node.set, from, to, slow, fast, node.ground, left) : map.alive(node.set, from, to, slow, fast, node.ground, left));
            if (ahead) {
                wet = liquids != null && !(left > EARLY && (trail != null || node.set instanceof ProofBox)) && liquids.possible(node, from, to, slow, fast, left);
                double[] lines = wet ? null : lines(node, from, to, shape, left);
                cut = lines == null ? node : alive(node, lines) ? trimmed(node, lines) : null;
            }
            if (!wet && cut != null && !once(cut) && dead(cut, from, to, slow, fast, left)) {
                cut = null;
                made.ahead++;
            }
            if (cut != node && !(liquids != null && (ahead ? liquids.possible(node, from, to, slow, fast, left)
                    : liquids.beside(node.set, from, to, slow, fast, left)))) node = cut;
            if (node == null) {
                made.pruned++;
                return;
            }
        }
        Entry entry = shape == null ? new Entry(node, parent, 0, from, to) : new Entry(node, parent, 0, shape);
        if (through) {
            entry.sources = new ArrayList<Entry>(2);
            entry.sources.add(parent);
        }
        add(made, key, entry);
    }

    private Made spread(final List<Entry> now, final List<ProofRules> workers, ExactCrew crew) {
        return crew.run(now.size(), CHUNK, SHARDS, Made::new, (worker, index, made) -> {
            ProofRules own = workers.get(worker);
            boolean before = own.unsupported;
            own.unsupported = false;
            if (own.modes == null) {
                expand(now.get(index), own, made);
            } else {
                for (int mode : own.modesOf(now.get(index).node)) {
                    own.enter(now.get(index).node, mode);
                    expand(now.get(index), own, made);
                }
            }
            if (own.unsupported) now.get(index).hit = now.get(index).alive = true;
            own.unsupported |= before;
        }, new ExactCrew.Join<Made>() {
            @Override
            public void shard(Made into, Made from, int shard) {
                into.joinsOf[shard] += from.joinsOf[shard];
                for (Map.Entry<Key, List<Entry>> e : from.shards.get(shard).entrySet()) {
                    for (Entry entry : e.getValue()) add(into, e.getKey(), entry);
                }
                from.shards.set(shard, null);
            }

            @Override
            public void rest(Made into, Made from) {
                into.made += from.made;
                into.pruned += from.pruned;
                into.doubled += from.doubled;
                into.ahead += from.ahead;
                if (into.hit == null) into.hit = from.hit;
            }
        }, this::over);
    }

    private List<Entry> fresh(List<Entry> layer, Result result) {
        List<Entry> out = new ArrayList<Entry>(layer.size());
        for (Entry e : layer) {
            e.node.set = e.node.set.loosened(once);
            Key key = key(e.node, e.low, e.shape);
            List<Entry> list = seen.get(key);
            if (list == null) {
                list = new ArrayList<Entry>(2);
                seen.put(key, list);
            }
            Entry holder = null;
            for (Entry s : list) {
                if (!covers(s, e.node.set, e.low, e.high, e.shape)) continue;
                holder = s;
                break;
            }
            if (holder == null) {
                list.add(e);
                out.add(e);
                continue;
            }
            result.repeated++;
            if (e.sources == null) continue;
            if (holder.late == null) holder.late = new ArrayList<Entry>(e.sources.size());
            holder.late.addAll(e.sources);
        }
        return out;
    }

    private boolean once(ProofNode node) {
        return node.set instanceof ProofBox || setsPerKey <= LATE;
    }

    private List<Entry> open(final List<Entry> layer, ExactCrew crew, Result result) {
        if (!prune || ahead.length == 0 && map == null || layer.isEmpty() || !once(layer.get(0).node)) return layer;
        asked += layer.size();
        final boolean[] shut = new boolean[layer.size()];
        crew.run(layer.size(), CHUNK, 1, () -> shut, (worker, index, into) -> {
            Entry e = layer.get(index);
            int left = horizon - e.node.tick;
            double slow = e.slow();
            double fast = e.fast();
            if (map != null && !map.alive(e.node.set, e.low, e.high, slow, fast, e.node.ground, left)) {
                shut[index] = liquids == null || !liquids.beside(e.node.set, e.low, e.high, slow, fast, left);
                return;
            }
            shut[index] = dead(e.node, e.low, e.high, slow, fast, left) && (liquids == null || !liquids.possible(e.node, e.low, e.high, slow, fast, left))
                    || liquids != null && sunk(e.node, e.low, e.high, slow, fast, left);
        }, new ExactCrew.Join<boolean[]>() {
            @Override
            public void shard(boolean[] into, boolean[] from, int shard) {
            }

            @Override
            public void rest(boolean[] into, boolean[] from) {
            }
        }, this::over);
        List<Entry> out = new ArrayList<Entry>(layer.size());
        for (int i = 0; i < shut.length; i++) if (!shut[i]) out.add(layer.get(i));
        result.ahead += layer.size() - out.size();
        return out;
    }

    private static List<Entry> ordered(Made made) {
        List<Entry> out = new ArrayList<Entry>();
        for (Map<Key, List<Entry>> shard : made.shards) for (List<Entry> list : shard.values()) out.addAll(list);
        out.sort(ProofSearch::order);
        return out;
    }

    private static int order(Entry a, Entry b) {
        ProofNode n = a.node;
        ProofNode m = b.node;
        int by = Double.compare(a.low, b.low);
        if (by == 0) by = Double.compare(n.vy, m.vy);
        if (by == 0) by = Boolean.compare(n.ground, m.ground);
        if (by == 0) by = Integer.compare(n.gait, m.gait);
        if (by == 0 && n.tile != null && m.tile != null) {
            by = Double.compare(n.tile.x0, m.tile.x0);
            if (by == 0) by = Double.compare(n.tile.z0, m.tile.z0);
            if (by == 0) by = Double.compare(n.tile.x1, m.tile.x1);
            if (by == 0) by = Double.compare(n.tile.z1, m.tile.z1);
        }
        if (by == 0) by = Double.compare(a.high, b.high);
        if (by == 0) by = Double.compare(n.y, m.y);
        if (by == 0) by = Boolean.compare(a.shape != null, b.shape != null);
        if (by == 0 && a.shape != null) by = a.shape.order(b.shape);
        return by;
    }

    private boolean over() {
        return System.nanoTime() > deadline || stop != null && stop.getAsBoolean();
    }

    private List<ProofRules> workers() {
        List<ProofRules> workers = new ArrayList<ProofRules>();
        for (int i = 0; i < threads; i++) {
            ProofRules own = rules.get();
            if (speeds > 0.0 && slime == null) slime = slime(own, horizon);
            own.liquids = liquids;
            own.horizon = horizon;
            own.branches |= branches;
            if (branches) own.sectors = sectors;
            if (tiles == null) tiles = own.tiles;
            own.tiles = tiles;
            workers.add(own);
        }
        return workers;
    }

    Result run(ProofNode start) throws Exception {
        Result result = new Result();
        long begin = System.nanoTime();
        if (gate != null) gate.begin();
        List<Entry> layer = new ArrayList<Entry>();
        Entry first = new Entry(start, null, 0, start.y, start.y);
        layer.add(first);
        if (goal.possible(start, start.y, start.y)) {
            result.goalTick = 0;
            result.goal = first;
        }
        List<ProofRules> workers = workers();
        try (ExactCrew crew = new ExactCrew(threads)) {
            for (int tick = 0; tick < horizon && (through || result.goalTick < 0) && !layer.isEmpty(); tick++) {
                result.perLayer.add(layer.size());
                result.nodes += layer.size();
                if (through) result.layers.add(layer);
                if (watch != null) watch.layer(tick, layer);
                final List<Entry> now = layer;
                Made all = spread(now, workers, crew);
                if (all == null) {
                    result.stopped = true;
                    break;
                }
                result.made += all.made;
                result.joins += all.joins();
                result.pruned += all.pruned;
                result.doubled += all.doubled;
                result.ahead += all.ahead;
                if (!once(now.get(0).node)) asked += all.made;
                looks(result);
                if (all.hit != null && result.goalTick < 0) {
                    result.goalTick = tick + 1;
                    result.goal = all.hit;
                }
                layer = open(ordered(all), crew, result);
                if (once > 0.0) layer = fresh(layer, result);
                result.reachedLayers = tick + 1;
            }
            if (watch != null && !result.stopped && result.goalTick < 0) watch.layer(result.reachedLayers, layer);
        }
        for (ProofRules r : workers) {
            unsupported |= r.unsupported;
            leftRegion |= r.leftRegion;
        }
        if (gate != null) gate.end(through && !result.stopped && !unsupported && !leftRegion);
        result.seconds = (System.nanoTime() - begin) / 1e9;
        return result;
    }

    static String describe(Entry entry, ProofRules rules) {
        ProofNode n = entry.node;
        ProofTiles.Tile t = rules.tile(n);
        double[] sx = {t.x0, t.x1};
        double[] sz = {t.z0, t.z1};
        ProofSet s = n.set;
        return String.format(Locale.ROOT, "%3d y %.4f..%.4f vy %+.4f %s cell x %.3f..%.3f z %.3f..%.3f | x %.4f..%.4f z %.4f..%.4f vx %+.4f..%+.4f vz %+.4f..%+.4f joins %d",
                n.tick, entry.low, entry.high, n.vy, (n.ground ? "g" : "a") + (n.contact() ? "c" : "") + (n.slow() ? "s" : ""), sx[0], sx[1], sz[0], sz[1],
                -s.support(-1, 0, 0), s.support(1, 0, 0), -s.support(0, -1, 0), s.support(0, 1, 0),
                -speed(s, -1, 0), speed(s, 1, 0), -speed(s, 0, -1), speed(s, 0, 1), entry.joins);
    }

    private static double speed(ProofSet s, double dx, double dz) {
        double lead = 1.0e6;
        return (s.support(dx, dz, lead) + s.support(-dx, -dz, 0.0)) / lead;
    }
}

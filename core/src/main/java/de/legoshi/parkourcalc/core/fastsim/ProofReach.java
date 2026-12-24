package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;

final class ProofReach {

    private static final double HEIGHT = 1.8F;
    private static final double LOW = 1.65F;
    private static final double STEP = 0.6F;
    private static final double EDGE = 1.0e-6;
    private static final double SNAP = 1.0e-8;
    private static final double REST = -0.08D * 0.9800000190734863D;
    private static final double CLIMB = (0.2D - 0.08D) * 0.9800000190734863D;
    private static final double SINE = 1.00006;
    private static final double AIR_PUSH = 0.026 * SINE;
    private static final double JUMP_PUSH = 0.2 * SINE;
    private static final double STRAIGHT = 0.98 * SINE;
    private static final double SLACK = 1.0e-6;
    static final double RUNG = CLIMB;
    private static final double GRAIN = RUNG / 4.0;
    static final double WIDEST = RUNG * Double.parseDouble(System.getProperty("pkc.proof.wide", "1")) - GRAIN;
    private static final int NEVER = 1 << 20;
    private static final int ASKS = -1;
    private static final double LARGEST_FALL = 3.92;
    private static final double[] NOTHING = new double[0];
    private static final int ALIKE = 1 << 12;
    private final AtomicReferenceArray<double[]> alike;
    private static final ThreadLocal<double[][]> MERGING = new ThreadLocal<double[][]>();

    private final ExactBlocksEffects effects;
    private final double fastest;
    private final double[] tops;
    private final double[] peaks;
    private final double[] floors;
    private final double[] lips;
    private final double[] bottoms;
    private final boolean[] ladderRows;
    private final boolean[] iceRows;
    private final boolean[] slimeRows;
    private final boolean[] bounceRows;
    private boolean beds;
    private static final int MOST_BOUNCES = 24;
    private final Set<Long> bounces = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Key free;
    private final double[] bounceTops;
    private final int baseRow;
    private final double goalHeight;
    private final double goalTolerance;
    private final ProofMap map;
    private final int longest;
    private final int[] climb;
    private final Map<Key, Key> known = new ConcurrentHashMap<Key, Key>();

    static final class Key {
        final long y;
        final long vy;
        final boolean ground;
        final boolean loose;
        final AtomicReferenceArray<double[]> lines;
        volatile Way[] ways;

        Key(double y, double vy, boolean ground, boolean loose, int ticks) {
            this.loose = loose;
            this.y = Double.doubleToLongBits(y + 0.0);
            this.vy = Double.doubleToLongBits(vy + 0.0);
            this.ground = ground;
            this.lines = ticks < 0 ? null : new AtomicReferenceArray<double[]>(ticks + 1);
        }

        double height() {
            return Double.longBitsToDouble(y);
        }

        double speed() {
            return Double.longBitsToDouble(vy);
        }

        @Override
        public boolean equals(Object o) {
            Key k = (Key) o;
            return y == k.y && vy == k.vy && ground == k.ground && loose == k.loose;
        }

        @Override
        public int hashCode() {
            long h = y * 0x9E3779B97F4A7C15L + vy;
            h ^= h >>> 29;
            h *= 0xBF58476D1CE4E5B9L;
            return (int) (h >>> 32) ^ (ground ? 1 : 0) ^ (loose ? 2 : 0);
        }
    }

    private static final class Way {
        final Key to;
        final double keep;
        double push;

        Way(Key to, double keep, double push) {
            this.to = to;
            this.keep = keep;
            this.push = push;
        }
    }

    interface Sink {
        void take(double y, double vy, boolean ground, boolean loose);
    }

    ProofReach(List<FastWorld> worlds, double[] region, double goalHeight, double goalTolerance, int ticks) {
        this(worlds, region, goalHeight, goalTolerance, ticks, null);
    }

    ProofReach(List<FastWorld> worlds, double[] region, double goalHeight, double goalTolerance, int ticks, ProofMap map) {
        this(worlds, region, goalHeight, goalTolerance, ticks, map, map == null ? ExactBlocksEffects.NONE : map.effects);
    }

    ProofReach(List<FastWorld> worlds, double[] region, double goalHeight, double goalTolerance, int ticks, ProofMap map, ExactBlocksEffects effects) {
        this.effects = effects;
        fastest = Math.max(3.0, 1.5 * effects.iceSpeed);
        longest = ticks;
        alike = ticks > 0 ? new AtomicReferenceArray<double[]>(ALIKE) : null;
        this.map = map;
        this.goalHeight = goalHeight;
        this.goalTolerance = goalTolerance;
        TreeSet<Double> top = new TreeSet<Double>();
        TreeSet<Double> bottom = new TreeSet<Double>();
        int y0 = floor(region[1]) - 2;
        int y1 = floor(region[4]) + 3;
        baseRow = y0;
        ladderRows = new boolean[y1 - y0 + 1];
        iceRows = new boolean[y1 - y0 + 1];
        slimeRows = new boolean[y1 - y0 + 1];
        double lowest = Double.NEGATIVE_INFINITY;
        double highest = Double.POSITIVE_INFINITY;
        if (map != null) {
            double[] b = map.bounds();
            lowest = Math.min(b[1], map.lowStart) + (effects.game.lowSneak ? LOW : HEIGHT) - 0.1;
            if (map.slimes() == 0) highest = Math.max(b[4] + effects.apex + 0.01, map.apex) + HEIGHT + effects.leap;
        }
        for (FastWorld w : worlds) {
            for (int x = floor(region[0]) - 1; x <= floor(region[3]) + 1; x++) {
                for (int z = floor(region[2]) - 1; z <= floor(region[5]) + 1; z++) {
                    for (int y = y0; y <= y1; y++) {
                        BlockKind kind = w.at(x, y, z);
                        if (effects.game.grips(kind)) ladderRows[y - y0] = true;
                        if (kind.slipperiness > 0.9F) iceRows[y - y0] = true;
                        if (effects.game.bounces(kind)) slimeRows[y - y0] = true;
                        beds |= effects.game.bouncyBeds && kind.has(BlockKind.BED);
                        for (int i = 0; i < kind.boxCount; i++) {
                            top.add(y + kind.boxes[i * 6 + 4]);
                            double under = y + kind.boxes[i * 6 + 1];
                            if (under >= lowest && under <= highest) bottom.add(under);
                        }
                    }
                }
            }
        }
        bounceRows = slimeRows.clone();
        bounceTops = map == null ? null : map.slimeTops();
        if (map != null) {
            Arrays.fill(bounceRows, false);
            for (int row : map.slimeRows()) if (row >= y0 && row <= y1) bounceRows[row - y0] = true;
            Arrays.fill(ladderRows, false);
            for (int row : map.ladderRows()) if (row >= y0 && row <= y1) ladderRows[row - y0] = true;
        }
        double[][] below = map == null ? new double[2][0] : map.floors();
        floors = below[0];
        lips = below[1];
        tops = map == null ? array(top) : map.tops();
        bottoms = array(bottom);
        peaks = map == null ? lifted(tops) : map.peaks(tops);
        climb = climbTable();
        free = new Key(Double.NaN, 0.0, false, true, longest);
    }

    private static double[] lifted(double[] tops) {
        double[] out = tops.clone();
        for (int i = 0; i < out.length; i++) out[i] += LARGEST_FALL;
        return out;
    }

    private static double[] array(TreeSet<Double> values) {
        double[] out = new double[values.size()];
        int i = 0;
        for (double v : values) out[i++] = v;
        return out;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private static int from(double[] sorted, double low) {
        int i = Arrays.binarySearch(sorted, low);
        return i < 0 ? -i - 1 : i;
    }

    private boolean row(boolean[] rows, double y) {
        return rowAt(rows, floor(y - EDGE)) || rowAt(rows, floor(y + EDGE));
    }

    private boolean rows(boolean[] rows, double y, boolean loose) {
        return row(rows, y) || loose && row(rows, y + RUNG);
    }

    private boolean rowAt(boolean[] rows, int y) {
        int i = y - baseRow;
        return i >= 0 && i < rows.length && rows[i];
    }

    private boolean goalHere(double y, boolean ground, boolean loose) {
        double room = goalTolerance + EDGE;
        return ground && goalHeight >= y - room && goalHeight <= y + (loose ? RUNG : 0.0) + room;
    }

    double[] ways(int ticks, double y, double vy, boolean ground) {
        return ways(ticks, state(y, vy, ground, false));
    }

    double[] ways(int ticks, double low, double high, double vy, boolean ground) {
        if (low == high) return ways(ticks, low, vy, ground);
        double from = Math.floor(low / GRAIN) * GRAIN;
        double[] out = ways(ticks, state(from, vy, ground, true));
        for (int i = 1; from + i * RUNG < high; i++) {
            double[] more = ways(ticks, state(from + i * RUNG, vy, ground, true));
            int n = out.length;
            out = Arrays.copyOf(out, n + more.length);
            System.arraycopy(more, 0, out, n, more.length);
        }
        return out;
    }

    private Key state(double y, double vy, boolean ground, boolean loose) {
        Key found = known.get(new Key(y, vy, ground, loose, ASKS));
        if (found != null) return found;
        Key key = new Key(y, vy, ground, loose, longest);
        Key old = known.putIfAbsent(key, key);
        return old == null ? key : old;
    }

    private boolean hopeless(int ticks, double y, double vy, boolean loose) {
        double top = y + (loose ? RUNG : 0.0) + 0.01;
        for (double v = vy; v > 0.0; v = (v - 0.08D) * 0.98D) top += v;
        int i = from(tops, top + STEP) - 1;
        if (i >= 0 && climb[i] > ticks && !ladderNear(y, top) && !(vy < 0.0 && slimeBelow(y))) return true;
        double bottom = y - goalHeight - goalTolerance - EDGE;
        double v = Math.min(vy, 0.0);
        for (int t = 0; t < ticks && bottom > 0.0; t++) {
            bottom += v;
            v = (v - 0.08D) * 0.9800000190734863D;
        }
        return bottom > 0.0;
    }

    private boolean slimeBelow(double y) {
        for (int row = 0; row < bounceRows.length && row + baseRow <= y + 1.0; row++) if (bounceRows[row]) return true;
        return false;
    }

    private boolean ladderNear(double low, double high) {
        for (int row = floor(low) - 1; row <= floor(high) + 2; row++) if (rowAt(ladderRows, row)) return true;
        return false;
    }

    private int[] climbTable() {
        int n = tops.length;
        int[] cost = new int[n];
        for (int i = 0; i < n; i++) cost[i] = peaks[i] >= goalHeight - 0.01 ? 0 : NEVER;
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = n - 1; i >= 0; i--) {
                int best = i > 0 ? Math.min(cost[i], cost[i - 1]) : cost[i];
                for (int k = i + 1; k < n && best > 1; k++) {
                    int rise = riseTicks(peaks[i], tops[k]);
                    if (rise == NEVER) break;
                    best = Math.min(best, cost[k] + rise);
                }
                if (best < cost[i]) {
                    cost[i] = best;
                    changed = true;
                }
            }
        }
        return cost;
    }

    private int riseTicks(double from, double to) {
        double rise = to - from - EDGE;
        for (int n = 0; n < effects.rises.length; n++) if (rise <= effects.rises[n] + STEP + 0.0001) return n + 1;
        for (int row = floor(from); row <= floor(to); row++) if (rowAt(ladderRows, row)) return Math.max(1, (int) ((rise - effects.apex - STEP - 0.01) / 0.2));
        return NEVER;
    }

    private boolean offMap(int ticks, double y, Key key) {
        if (map == null) return false;
        if (key.loose) return key.speed() == CLIMB && map.least(y, y + RUNG, true) > ticks;
        if (!key.ground) return false;
        int i = from(tops, y - EDGE);
        return i < tops.length && tops[i] <= y + EDGE && map.least(tops[i], tops[i], false) > ticks;
    }

    private double[] ways(int ticks, Key key) {
        double[] found = key.lines.get(ticks);
        if (found != null) return found;
        found = NOTHING;
        double y = key.height();
        if (key == free || !hopeless(ticks, y, key.speed(), key.loose) && !offMap(ticks, y, key)) {
            boolean here = key == free || goalHere(y, key.ground, key.loose);
            found = ticks > 0 ? led(ways(key), ticks - 1, here) : here ? new double[2] : NOTHING;
        }
        found = shared(found);
        key.lines.set(ticks, found);
        return found;
    }

    private double[] shared(double[] made) {
        if (made.length == 0 || alike == null) return made;
        int hash = Arrays.hashCode(made);
        int at = (hash ^ hash >>> 15) & ALIKE - 1;
        double[] known = alike.get(at);
        if (known != null && Arrays.equals(known, made)) return known;
        alike.set(at, made);
        return made;
    }

    private Way[] ways(Key key) {
        Way[] ways = key.ways;
        if (ways != null) return ways;
        List<Way> out = new ArrayList<Way>();
        double y = key.height();
        if (key == free) {
            out.add(new Way(free, 0.91F, AIR_PUSH));
            roam(out, 0.6F * 0.91F);
            if (any(iceRows)) roam(out, 0.98F * 0.91F);
            if (any(slimeRows)) roam(out, 0.8F * 0.91F);
        } else if (key.ground) {
            leave(out, key, 0.6F * 0.91F);
            if (rows(iceRows, y - 1.0, key.loose)) leave(out, key, 0.98F * 0.91F);
            if (rows(slimeRows, y - 1.0, key.loose)) leave(out, key, 0.8F * 0.91F);
        } else {
            collect(out, key, false, 0.91F, AIR_PUSH);
        }
        ways = out.toArray(new Way[0]);
        key.ways = ways;
        return ways;
    }

    private static boolean any(boolean[] rows) {
        for (boolean row : rows) if (row) return true;
        return false;
    }

    private void roam(List<Way> out, double keep) {
        out.add(new Way(free, keep, Math.max(thrust(keep), thrust(keep) * STRAIGHT + JUMP_PUSH)));
    }

    private void leave(List<Way> out, Key key, double keep) {
        collect(out, key, false, keep, thrust(keep));
        collect(out, key, true, keep, Math.max(thrust(keep), thrust(keep) * STRAIGHT + JUMP_PUSH));
    }

    private double thrust(double keep) {
        return effects.run * 0.16277136 / (keep * keep * keep) * SINE;
    }

    private boolean bounce(double vy) {
        long speed = Double.doubleToLongBits(vy);
        return bounces.contains(speed) || bounces.size() < MOST_BOUNCES && (bounces.add(speed) || true);
    }

    private void collect(final List<Way> out, final Key key, final boolean jump, final double keep, final double push) {
        next(key.height(), key.speed(), key.ground, key.loose, jump, new Sink() {
            @Override
            public void take(double ny, double nvy, boolean nground, boolean nloose) {
                Key to = !jump && nvy > 0.0 && nvy != CLIMB && key.speed() < 0.0 && !bounce(nvy) ? free : state(ny, nvy, nground, nloose);
                for (Way way : out) {
                    if (way.to != to || way.keep != keep) continue;
                    way.push = Math.max(way.push, push);
                    return;
                }
                out.add(new Way(to, keep, push));
            }
        });
    }

    private double[] led(Way[] ways, int rest, boolean here) {
        double[][] tails = new double[ways.length][];
        int size = here ? 2 : 0;
        for (int i = 0; i < ways.length; i++) {
            tails[i] = ways(rest, ways[i].to);
            size += tails[i].length;
        }
        if (size == 0) return NOTHING;
        double[][] room = MERGING.get();
        if (room == null || room[0].length < size) MERGING.set(room = new double[2][2 * size]);
        double[] all = room[0];
        double[] other = room[1];
        int n = here ? 2 : 0;
        if (here) all[0] = all[1] = 0.0;
        for (int i = 0; i < ways.length; i++) {
            if (tails[i].length == 0) continue;
            n = merged(all, n, tails[i], ways[i], other);
            double[] swap = all;
            all = other;
            other = swap;
        }
        return envelope(all, n);
    }

    private static int merged(double[] all, int n, double[] tail, Way way, double[] out) {
        int a = 0;
        int k = 0;
        for (int i = 0; i < tail.length; i += 2) {
            double lead = 1.0 + way.keep * tail[i];
            while (a < n && all[a] <= lead) {
                out[k++] = all[a++];
                out[k++] = all[a++];
            }
            out[k++] = lead;
            out[k++] = tail[i + 1] + lead * way.push;
        }
        System.arraycopy(all, a, out, k, n - a);
        return k + n - a;
    }

    private double[] envelope(double[] all, int n) {
        int size = 0;
        for (int i = 0; i < n; ) {
            double lead = all[i];
            double push = all[i + 1];
            for (i += 2; i < n && all[i] == lead; i += 2) push = Math.max(push, all[i + 1]);
            size = above(all, size, lead, push);
        }
        return size == 0 ? NOTHING : Arrays.copyOf(all, size);
    }

    private int above(double[] hull, int before, double lead, double push) {
        int size = before;
        while (size > 0) {
            double begin = size == 2 ? -fastest : meet(hull[size - 4], hull[size - 3], hull[size - 2], hull[size - 1]);
            if (meet(hull[size - 2], hull[size - 1], lead, push) > begin) break;
            size -= 2;
        }
        if (size == 0 || meet(hull[size - 2], hull[size - 1], lead, push) < fastest) {
            hull[size++] = lead;
            hull[size++] = push;
        }
        return size;
    }

    private static double meet(double low, double lowPush, double high, double highPush) {
        return (lowPush - highPush) / (high - low);
    }

    void next(double y, double vy, boolean ground, boolean loose, boolean jump, Sink out) {
        double speed = effects.game.cut(vy);
        if (jump) speed = effects.leap;
        move(y, speed, ground, loose, false, out);
        if (speed < 0.0D && rows(ladderRows, y, loose)) {
            if (speed < -0.15D) move(y, -0.15D, ground, loose, true, out);
            move(y, 0.0D, ground, loose, true, out);
        }
    }

    private void snap(double y, double vy, boolean ground, boolean loose, Sink out) {
        double low = Math.floor((y + SNAP) / RUNG);
        double high = loose ? Math.floor((y + RUNG - SNAP) / RUNG) : low;
        for (double rung = low; rung <= high; rung++) out.take(rung * RUNG, vy, ground, true);
    }

    private void emit(double y, double vy, boolean ground, boolean loose, boolean held, Sink out) {
        if (held) snap(y, vy, ground, loose, out);
        else out.take(y, vy, ground, loose);
        if (rows(ladderRows, y, loose)) snap(y, CLIMB, ground, loose, out);
    }

    private void land(double y, double speed, boolean ground, Sink out) {
        boolean slime = bounceTops == null;
        for (int i = 0; !slime && i < bounceTops.length; i++) slime = Math.abs(bounceTops[i] - y) <= EDGE;
        if (slime) settle(y, speed, ground, false, false, out);
        else emit(y, REST, ground, false, false, out);
    }

    private void settle(double y, double speed, boolean ground, boolean loose, boolean held, Sink out) {
        emit(y, REST, ground, loose, held, out);
        if (rows(bounceRows, y - 0.20000000298023224D, loose)) {
            emit(y, (Math.abs(speed) - 0.08D) * 0.9800000190734863D, ground, loose, held, out);
            if (beds && speed < 0.0D) emit(y, (Math.abs(speed) * MovementRules.BED_BOUNCE - 0.08D) * 0.9800000190734863D, ground, loose, held, out);
        }
    }

    private void move(double y, double speed, boolean ground, boolean loose, boolean held, Sink out) {
        double width = loose ? RUNG : 0.0;
        emit(y + speed, (speed - 0.08D) * 0.9800000190734863D, false, loose, held, out);
        boolean step = ground;
        boolean lip = false;
        boolean floats = false;
        if (speed > 0.0D) {
            bump(y, speed, width, HEIGHT, out);
            if (effects.game.lowSneak) bump(y, speed, width, LOW, out);
        } else if (speed < 0.0D) {
            for (int i = from(floors, y + speed - EDGE); i < floors.length && floors[i] <= y + width + EDGE; i++) {
                lip |= lips[i] <= y + width + STEP + EDGE;
                floats |= lips[i] <= y + width + EDGE;
            }
            for (int i = from(tops, y + speed - EDGE); i < tops.length && tops[i] <= y + width + EDGE; i++) {
                step = true;
                land(tops[i], speed, true, out);
            }
        }
        if (step || lip) {
            boolean lands = speed < 0.0D;
            for (int i = from(tops, y + EDGE); i < tops.length && tops[i] <= y + width + STEP + EDGE; i++) {
                land(tops[i], speed, lands, out);
            }
            if (step || floats) settle(y, speed, lands, loose, held || loose || !ground, out);
        }
    }

    private void bump(double y, double speed, double width, double body, Sink out) {
        for (int i = from(bottoms, y + body - EDGE); i < bottoms.length && bottoms[i] < y + width + body + speed; i++) {
            settle(Math.max(y, bottoms[i] - body), speed, false, false, false, out);
        }
    }

    String kinds() {
        Map<String, Integer> count = new java.util.TreeMap<String, Integer>();
        for (Key k : known.keySet()) {
            String speed = String.format(java.util.Locale.ROOT, "%s%s", k.ground ? "g" : "a", k.loose ? "l" : "e");
            count.merge(speed, 1, Integer::sum);
        }
        Set<Long> speeds = new HashSet<Long>();
        for (Key k : known.keySet()) speeds.add(k.vy);
        return count + " speeds " + speeds.size() + " tops " + tops.length + " bottoms " + bottoms.length + " ladder rows " + rowCount(ladderRows) + " slime " + rowCount(bounceRows);
    }

    private static int rowCount(boolean[] rows) {
        int n = 0;
        for (boolean row : rows) if (row) n++;
        return n;
    }

    int states() {
        return known.size();
    }

    double farthest(int ticks, double speed) {
        double air = speed;
        double airWay = 0.0;
        double run = speed;
        double runWay = 0.0;
        double best = 0.0;
        double ice = 0.98F * 0.91F;
        boolean slippery = false;
        for (boolean row : iceRows) slippery |= row;
        double keep = slippery ? ice : slimeRows() ? 0.8F * 0.91F : 0.6F * 0.91F;
        double walk = thrust(0.6F * 0.91F);
        double jump = walk * STRAIGHT + JUMP_PUSH;
        for (int t = 0; t < ticks; t++) {
            double fromAir = air + AIR_PUSH;
            double fromRun = run + jump;
            double nextAir = Math.max(fromAir * 0.91F, fromRun * keep);
            double nextAirWay = Math.max(airWay + fromAir, runWay + fromRun);
            double nextRun = Math.max(fromAir * 0.91F, (run + walk) * keep);
            double nextRunWay = Math.max(airWay + fromAir, runWay + run + walk);
            air = nextAir;
            airWay = nextAirWay;
            run = nextRun;
            runWay = nextRunWay;
            best = Math.max(airWay, runWay);
        }
        return best;
    }

    private boolean slimeRows() {
        for (boolean row : slimeRows) if (row) return true;
        return false;
    }

    double[] heights(int ticks, double y, double vy, boolean ground) {
        double[] range = {y, y, 0};
        Set<Key> layer = new HashSet<Key>();
        layer.add(state(y, vy, ground, false));
        for (int rest = ticks - 1; rest >= 0; rest--) {
            Set<Key> grown = new HashSet<Key>();
            for (Key key : layer) {
                for (Way way : ways(key)) {
                    if (ways(rest, way.to).length == 0 || !grown.add(way.to)) continue;
                    if (way.to == free) {
                        range[0] = Math.min(range[0], baseRow + 2);
                        range[1] = Math.max(range[1], baseRow + slimeRows.length - 4);
                        range[2]++;
                        continue;
                    }
                    range[0] = Math.min(range[0], way.to.height());
                    range[1] = Math.max(range[1], way.to.height() + (way.to.loose ? RUNG : 0.0));
                    range[2]++;
                }
            }
            layer = grown;
        }
        return range;
    }

    static double reachable(ProofSet set, double[] lines, double dx, double dz, double least) {
        double fast = set.supportSpeed(dx, dz);
        double most = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < lines.length; i += 2) most = Math.max(most, Math.max(0.0, lines[i] * fast) + lines[i + 1]);
        return least - SLACK - most;
    }

    static boolean possible(ProofSet set, double[] lines, double dx, double dz, double least) {
        if (lines.length == 0) return false;
        double wanted = least - SLACK;
        double placeX = dx == 0.0 ? 0.0 : set.support(dx, 0.0, 0.0);
        double placeZ = dz == 0.0 ? 0.0 : set.support(0.0, dz, 0.0);
        double place = Math.min(placeX + placeZ, set.support(dx, dz, 0.0));
        for (int i = 0; i < lines.length; i += 2) {
            double lead = lines[i];
            double need = wanted - lines[i + 1];
            if (place >= need) return true;
            if (lead == 0.0) continue;
            if (set.support(dx, dz, lead) >= need) return true;
            if (dx == 0.0 || dz == 0.0) continue;
            if (placeX + set.support(0.0, dz, lead) >= need) return true;
            if (placeZ + set.support(dx, 0.0, lead) >= need) return true;
        }
        return false;
    }
}

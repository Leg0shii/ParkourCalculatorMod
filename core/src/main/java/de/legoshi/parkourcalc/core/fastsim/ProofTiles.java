package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

final class ProofTiles {

    static final double LIMIT = Double.parseDouble(System.getProperty("pkc.proof.tile", "2"));
    private static final double HALF = ProofRuleLines.HALF;
    private static final double HEIGHT = 1.8F;
    double leap = 0.42F;
    private static final double EDGE = 1.0e-7;
    private static final int ALONE = 16;
    private static final double TIE = 1.0e-9;
    private static final double CONTACT = 2.0e-11;
    private static final double MARGIN = 3.0e-5;
    private static final double GROUND_MARGIN = 0.0502;
    private static final double LAVA_INSET = 0.10000000149011612D;
    private static final int BOX = 0;
    private static final int KIND = 1;
    private static final int SLIP = 2;
    private static final int TOUCH = 3;

    private static final double SAME_LINE = 1.0e-9;
    static final double FITTED = Double.parseDouble(System.getProperty("pkc.proof.fitted", "0"));
    private static final boolean UNTOUCHED = !"false".equals(System.getProperty("pkc.proof.untouched"));

    static final class Tile {
        final int id;
        final double x0;
        final double x1;
        final double z0;
        final double z1;

        Tile(int id, double x0, double x1, double z0, double z1) {
            this.id = id;
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
        }

        double low(int axis) {
            return axis == 0 ? x0 : z0;
        }

        double high(int axis) {
            return axis == 0 ? x1 : z1;
        }
    }

    static boolean apart(Tile a, Tile b) {
        if (!UNTOUCHED || a == null || b == null) return false;
        return parted(a.x0, a.x1, b.x0, b.x1) || parted(a.z0, a.z1, b.z0, b.z1);
    }

    private static boolean parted(double a0, double a1, double b0, double b1) {
        return a1 == b0 || b1 == a0 || a1 < b0 - SAME_LINE || b1 < a0 - SAME_LINE;
    }

    private static final class Item {
        final int axis;
        final int type;
        final double at;
        final double[] origin;
        final double c0;
        final double c1;
        final double y0;
        final double y1;

        Item(int axis, int type, double at, double[] origin, double c0, double c1, double y0, double y1) {
            this.axis = axis;
            this.type = type;
            this.at = at;
            this.origin = origin;
            this.c0 = c0;
            this.c1 = c1;
            this.y0 = y0;
            this.y1 = y1;
        }
    }

    static final class Partition {
        final int id;
        final double[] atX;
        final double[] atZ;
        final Tile[] tile;

        Partition(int id, double[] atX, double[] atZ, Tile[] tile) {
            this.id = id;
            this.atX = atX;
            this.atZ = atZ;
            this.tile = tile;
        }

        List<Tile> touching(double x0, double x1, double z0, double z1) {
            int a0 = upper(atX, x0 + CONTACT);
            int a1 = Math.max(a0, upper(atX, x1 - CONTACT));
            int b0 = upper(atZ, z0 + CONTACT);
            int b1 = Math.max(b0, upper(atZ, z1 - CONTACT));
            List<Tile> out = new ArrayList<Tile>(2);
            for (int a = a0; a <= a1; a++) {
                for (int b = b0; b <= b1; b++) {
                    Tile t = tile[a * (atZ.length + 1) + b];
                    if (!out.contains(t)) out.add(t);
                }
            }
            return out;
        }
    }

    private static int upper(double[] sorted, double v) {
        int low = 0;
        int high = sorted.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (sorted[mid] <= v) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    private static int lower(double[] sorted, double v) {
        int low = 0;
        int high = sorted.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (sorted[mid] < v) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    private static final class State {
        final long y;
        final long vy;
        final boolean ground;

        State(double y, double vy, boolean ground) {
            this.y = Double.doubleToLongBits(y);
            this.vy = Double.doubleToLongBits(vy);
            this.ground = ground;
        }

        @Override
        public boolean equals(Object o) {
            State s = (State) o;
            return y == s.y && vy == s.vy && ground == s.ground;
        }

        @Override
        public int hashCode() {
            long h = (y * 0x9E3779B97F4A7C15L ^ vy) * 0xBF58476D1CE4E5B9L;
            return (int) (h >>> 32) ^ (ground ? 1 : 0);
        }
    }

    private final double limit;
    private final ExactBlocksGame game;
    private final int centre;
    private final List<FastWorld> worlds;
    private final int[] low;
    private final int[] high;
    private final Item[][] items;
    private final List<double[]> boxes;
    private final Set<double[]> changing;
    private final double[] levels;
    private final Map<State, Partition> known = new ConcurrentHashMap<State, Partition>();
    private final Map<String, Partition> shapes = new ConcurrentHashMap<String, Partition>();
    private final AtomicInteger count;
    private final ProofTiles base;
    private final Map<String, List<List<double[]>>> beside = new HashMap<String, List<List<double[]>>>();
    int fitted;

    ProofTiles(ProofTiles from, double limit) {
        this(from, limit, null);
    }

    ProofTiles(ProofTiles from, double limit, List<List<ProofSearch.Entry>> kept) {
        this.limit = limit;
        base = kept == null ? null : from;
        count = kept == null ? new AtomicInteger() : from.count;
        leap = from.leap;
        worlds = from.worlds;
        game = from.game;
        centre = from.centre;
        low = from.low;
        high = from.high;
        items = from.items;
        levels = from.levels;
        boxes = from.boxes;
        changing = from.changing;
        if (kept != null) for (List<ProofSearch.Entry> layer : kept) neighbours(layer);
    }

    private void neighbours(List<ProofSearch.Entry> layer) {
        Map<String, List<double[]>> here = new HashMap<String, List<double[]>>();
        for (ProofSearch.Entry e : layer) {
            Tile t = e.node.tile;
            if (t == null || !e.alive) continue;
            ProofSet set = e.node.set;
            here.computeIfAbsent(shape(e.node.y, e.node.vy, e.node.ground), k -> new ArrayList<double[]>()).add(new double[] {
                    Math.max(t.x0, -set.support(-1, 0, 0)), Math.min(t.x1, set.support(1, 0, 0)), Math.max(t.z0, -set.support(0, -1, 0)), Math.min(t.z1, set.support(0, 1, 0)), t.x0, t.x1, t.z0, t.z1});
        }
        for (Map.Entry<String, List<double[]>> e : here.entrySet()) if (e.getValue().size() > 1) beside.computeIfAbsent(e.getKey(), k -> new ArrayList<List<double[]>>()).add(e.getValue());
    }

    ProofTiles(List<FastWorld> worlds, int[] low, int[] high) {
        limit = LIMIT;
        base = null;
        count = new AtomicInteger();
        this.worlds = worlds;
        game = ExactBlocksGame.of(worlds.get(0));
        centre = BlockKind.LADDER | BlockKind.SLIME | (game.hatchLadders ? BlockKind.HATCH : 0) | (game.bouncyBeds ? BlockKind.BED : 0);
        this.low = low.clone();
        this.high = high.clone();
        items = new Item[(high[0] - low[0] + 1) * (high[1] - low[1] + 1) * (high[2] - low[2] + 1)][];
        boxes = new ArrayList<double[]>();
        changing = Collections.newSetFromMap(new IdentityHashMap<double[], Boolean>());
        TreeSet<Double> found = new TreeSet<Double>();
        List<Item> here = new ArrayList<Item>();
        for (int x = low[0]; x <= high[0]; x++) {
            for (int y = low[1]; y <= high[1]; y++) {
                for (int z = low[2]; z <= high[2]; z++) {
                    here.clear();
                    read(here, found, x, y, z);
                    if (!here.isEmpty()) items[index(x, y, z)] = here.toArray(new Item[0]);
                }
            }
        }
        levels = new double[found.size()];
        int n = 0;
        for (double v : found) levels[n++] = v;
    }

    private int index(int x, int y, int z) {
        return ((x - low[0]) * (high[2] - low[2] + 1) + z - low[2]) * (high[1] - low[1] + 1) + y - low[1];
    }

    private void read(List<Item> here, TreeSet<Double> found, int x, int y, int z) {
        List<BlockKind> kinds = ProofRuleLines.kinds(worlds, x, y, z);
        boolean fixed = kinds.size() == 1;
        for (BlockKind kind : kinds) {
            for (int q = 0; q < kind.boxCount; q++) {
                double[] b = ProofRuleLines.box(kind, q, x, y, z);
                boxes.add(b);
                if (!fixed) changing.add(b);
                found.add(b[1]);
                found.add(b[4]);
            }
            for (int axis = 0; axis < 2; axis++) {
                int side = axis == 0 ? 0 : 2;
                int cross = 2 - side;
                for (int q = 0; q < kind.boxCount; q++) {
                    double[] b = ProofRuleLines.box(kind, q, x, y, z);
                    if (!fixed || !ProofRuleLines.hidden(worlds, b, side, true, x, y, z)) {
                        here.add(new Item(axis, BOX, b[side] - HALF, new double[] {b[side], ProofRuleLines.LOW_FACE}, b[cross] - HALF, b[cross + 3] + HALF, b[1], b[4]));
                    }
                    if (!fixed || !ProofRuleLines.hidden(worlds, b, side, false, x, y, z)) {
                        here.add(new Item(axis, BOX, b[side + 3] + HALF, new double[] {b[side + 3], ProofRuleLines.HIGH_FACE}, b[cross] - HALF, b[cross + 3] + HALF, b[1], b[4]));
                    }
                }
                int n = axis == 0 ? x : z;
                int across = axis == 0 ? z : x;
                for (BlockKind before : ProofRuleLines.kinds(worlds, axis == 0 ? x - 1 : x, y, axis == 0 ? z : z - 1)) {
                    double[] origin = {n, ProofRuleLines.WHOLE};
                    if ((before.flags & centre) != (kind.flags & centre) || (before.flags & kind.flags & centre & BlockKind.HATCH) != 0) here.add(new Item(axis, KIND, n, origin, across, across + 1, y, y + 1));
                    if (before.slipperiness != kind.slipperiness) here.add(new Item(axis, SLIP, n, origin, across, across + 1, y, y + 1));
                }
                if (kind.has(BlockKind.WATER | BlockKind.WEB | BlockKind.SOUL_SAND)) touch(here, axis, n, across, y, 0.0D);
                if (kind.has(BlockKind.LAVA)) touch(here, axis, n, across, y, LAVA_INSET);
            }
        }
    }

    private static void touch(List<Item> here, int axis, int n, int across, int y, double inset) {
        here.add(new Item(axis, TOUCH, n - HALF + inset, new double[] {n + inset, ProofRuleLines.LOW_FACE}, across - HALF, across + 1 + HALF, y - 1, y + 2));
        here.add(new Item(axis, TOUCH, n + 1 + HALF - inset, new double[] {n + 1 - inset, ProofRuleLines.HIGH_FACE}, across - HALF, across + 1 + HALF, y - 1, y + 2));
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    ProofRuleLines[] near(double[] reachLow, double[] reachHigh, double feet, double least, double most, boolean ground) {
        double margin = ground ? GROUND_MARGIN : MARGIN;
        double[][] at = {new double[16], new double[16]};
        double[][][] origins = {new double[16][], new double[16][]};
        int[] n = new int[2];
        int x0 = Math.max(low[0], floor(reachLow[0] - margin - HALF) - 1);
        int x1 = Math.min(high[0], floor(reachHigh[0] + margin + HALF) + 1);
        int z0 = Math.max(low[2], floor(reachLow[1] - margin - HALF) - 1);
        int z1 = Math.min(high[2], floor(reachHigh[1] + margin + HALF) + 1);
        int y0 = Math.max(low[1], Math.min(floor(least) - 2, floor(feet) - 1));
        int y1 = Math.min(high[1], floor(most) + 2);
        double kindLow = floor(least - 0.21);
        double kindHigh = floor(most - HEIGHT + EDGE);
        double below = floor(feet) - 1;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    Item[] here = items[index(x, y, z)];
                    if (here == null) continue;
                    for (Item i : here) {
                        if (i.type == KIND) {
                            if (i.y0 < kindLow || i.y0 > kindHigh) continue;
                        } else if (i.type == SLIP) {
                            if (!ground || i.y0 != below) continue;
                        } else if (i.y1 < least - EDGE || i.y0 > most + EDGE) continue;
                        int cross = 1 - i.axis;
                        if (i.at < reachLow[i.axis] - margin || i.at > reachHigh[i.axis] + margin) continue;
                        if (i.c1 < reachLow[cross] - margin || i.c0 > reachHigh[cross] + margin) continue;
                        n[i.axis] = insert(at, origins, i.axis, n[i.axis], i);
                    }
                }
            }
        }
        return new ProofRuleLines[] {new ProofRuleLines(at[0], origins[0], n[0]), new ProofRuleLines(at[1], origins[1], n[1])};
    }

    private static int insert(double[][] at, double[][][] origins, int axis, int n, Item item) {
        double[] a = at[axis];
        int k = n;
        while (k > 0 && a[k - 1] > item.at + ProofRuleLines.SAME) k--;
        if (k > 0 && Math.abs(a[k - 1] - item.at) <= ProofRuleLines.SAME) {
            origins[axis][k - 1] = item.origin;
            a[k - 1] = item.at;
            return n;
        }
        if (n == a.length) {
            at[axis] = Arrays.copyOf(a, 2 * n);
            origins[axis] = Arrays.copyOf(origins[axis], 2 * n);
            a = at[axis];
        }
        System.arraycopy(a, k, a, k + 1, n - k);
        System.arraycopy(origins[axis], k, origins[axis], k + 1, n - k);
        a[k] = item.at;
        origins[axis][k] = item.origin;
        return n + 1;
    }

    Partition of(double y, double vy, boolean ground) {
        State state = new State(y, vy, ground);
        Partition found = known.get(state);
        if (found != null) return found;
        String shape = shape(y, vy, ground);
        List<List<double[]>> near = beside.get(shape);
        if (base != null && near == null) {
            found = base.of(y, vy, ground);
            known.put(state, found);
            return found;
        }
        synchronized (this) {
            found = shapes.get(shape);
            if (found == null) {
                found = build(y, least(y, vy, ground), most(y, vy, ground), ground, near);
                if (found == null) found = base.of(y, vy, ground);
                else if (near != null) fitted++;
                shapes.put(shape, found);
            }
        }
        known.put(state, found);
        return found;
    }

    private static double least(double y, double vy, boolean ground) {
        return ground ? y - 1.0 : y + Math.min(vy, 0.0);
    }

    private double most(double y, double vy, boolean ground) {
        return y + HEIGHT + (ground ? leap : Math.max(vy, 0.0));
    }

    private String shape(double y, double vy, boolean ground) {
        return ground + " " + floor(y) + " " + upper(levels, least(y, vy, ground)) + " " + upper(levels, y + EDGE) + " " + lower(levels, y + HEIGHT - EDGE) + " " + lower(levels, most(y, vy, ground));
    }

    boolean level(double y) {
        int i = upper(levels, y + ProofHeights.SAME);
        return i > 0 && levels[i - 1] >= y - ProofHeights.SAME;
    }

    boolean ceiling(double x0, double x1, double z0, double z1, double y0, double y1) {
        for (int x = floor(x0 - HALF); x <= floor(x1 + HALF); x++) {
            for (int z = floor(z0 - HALF); z <= floor(z1 + HALF); z++) {
                for (int y = floor(y0) - 1; y <= floor(y1); y++) {
                    for (FastWorld w : worlds) {
                        BlockKind kind = w.at(x, y, z);
                        for (int q = 0; q < kind.boxCount; q++) {
                            double under = y + kind.boxes[q * 6 + 1];
                            if (under >= y0 && under <= y1) return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    int partitions() {
        return shapes.size();
    }

    private Partition build(double feet, double least, double most, boolean ground, List<List<double[]>> near) {
        double head = feet + HEIGHT;
        TreeSet<Double> linesX = new TreeSet<Double>();
        TreeSet<Double> linesZ = new TreeSet<Double>();
        List<double[]> used = new ArrayList<double[]>();
        for (double[] b : boxes) {
            if (b[4] <= least || b[1] >= most) continue;
            used.add(b);
            linesX.add(b[0] - HALF);
            linesX.add(b[3] + HALF);
            linesZ.add(b[2] - HALF);
            linesZ.add(b[5] + HALF);
        }
        int row = floor(feet);
        List<double[]> centres = new ArrayList<double[]>();
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                int code = 0;
                int shared = -1;
                for (FastWorld w : worlds) {
                    int here = game.climbs(w, x, row, z) ? 1 : 0;
                    if (ground) {
                        float slip = w.at(x, row - 1, z).slipperiness;
                        if (slip > 0.9F) here |= 2;
                        else if (slip > 0.7F) here |= 4;
                    }
                    code |= here;
                    shared &= here;
                }
                if (code == 0) continue;
                if (shared != code) code |= ALONE;
                centres.add(new double[] {x, z, code});
                linesX.add((double) x);
                linesX.add(x + 1.0);
                linesZ.add((double) z);
                linesZ.add(z + 1.0);
            }
        }
        double[] atX = values(linesX, low[0], high[0] + 1);
        double[] atZ = values(linesZ, low[2], high[2] + 1);
        int nx = atX.length + 1;
        int nz = atZ.length + 1;
        double[] floors = new double[nx * nz];
        double[] ceilings = new double[nx * nz];
        int[] codes = new int[nx * nz];
        Arrays.fill(floors, Double.NEGATIVE_INFINITY);
        Arrays.fill(ceilings, Double.POSITIVE_INFINITY);
        for (double[] b : used) {
            int a0 = upper(atX, b[0] - HALF + TIE);
            int a1 = upper(atX, b[3] + HALF - TIE);
            int c0 = upper(atZ, b[2] - HALF + TIE);
            int c1 = upper(atZ, b[5] + HALF - TIE);
            for (int a = a0; a <= a1; a++) {
                for (int c = c0; c <= c1; c++) {
                    int k = a * nz + c;
                    if (b[4] <= feet + EDGE) floors[k] = Math.max(floors[k], b[4]);
                    else if (b[1] >= head - EDGE) ceilings[k] = Math.min(ceilings[k], b[1]);
                    else codes[k] |= 8;
                    if (changing.contains(b)) codes[k] |= ALONE;
                }
            }
        }
        for (double[] c : centres) {
            int a0 = upper(atX, c[0] + TIE);
            int a1 = upper(atX, c[0] + 1 - TIE);
            int b0 = upper(atZ, c[1] + TIE);
            int b1 = upper(atZ, c[1] + 1 - TIE);
            for (int a = a0; a <= a1; a++) for (int b = b0; b <= b1; b++) codes[a * nz + b] |= (int) c[2];
        }
        Tile[] tiles = new Tile[nx * nz];
        int id = 0;
        if (near != null) {
            List<int[]> wanted = joined(near, atX, atZ, floors, ceilings, codes);
            if (wanted.isEmpty()) return null;
            for (int[] w : wanted) {
                Tile t = new Tile(id++, start(atX, w[0]), end(atX, w[1]), start(atZ, w[2]), end(atZ, w[3]));
                for (int g = w[0]; g <= w[1]; g++) for (int e = w[2]; e <= w[3]; e++) tiles[g * nz + e] = t;
            }
        }
        for (int a = 0; a < nx; a++) {
            for (int c = 0; c < nz; c++) {
                int k = a * nz + c;
                if (tiles[k] != null) continue;
                int c1 = c;
                while (c1 + 1 < nz && tiles[a * nz + c1 + 1] == null && same(floors, ceilings, codes, k, a * nz + c1 + 1) && end(atZ, c1 + 1) - start(atZ, c) <= limit) c1++;
                int a1 = a;
                while (a1 + 1 < nx && end(atX, a1 + 1) - start(atX, a) <= limit) {
                    boolean whole = true;
                    for (int e = c; e <= c1 && whole; e++) whole = tiles[(a1 + 1) * nz + e] == null && same(floors, ceilings, codes, k, (a1 + 1) * nz + e);
                    if (!whole) break;
                    a1++;
                }
                Tile t = new Tile(id++, start(atX, a), end(atX, a1), start(atZ, c), end(atZ, c1));
                for (int g = a; g <= a1; g++) for (int e = c; e <= c1; e++) tiles[g * nz + e] = t;
            }
        }
        return new Partition(count.getAndIncrement(), atX, atZ, tiles);
    }

    private static int[] cells(double[] at, double from, double to, double low, double high) {
        int first = Double.isInfinite(low) ? 0 : upper(at, low + CONTACT);
        int last = Double.isInfinite(high) ? at.length : upper(at, high - CONTACT);
        int a = Math.min(last, Math.max(first, upper(at, from + CONTACT)));
        return new int[] {a, Math.min(last, Math.max(a, upper(at, to - CONTACT)))};
    }

    private List<int[]> joined(List<List<double[]>> near, double[] atX, double[] atZ, double[] floors, double[] ceilings, int[] codes) {
        List<int[]> out = new ArrayList<int[]>();
        for (List<double[]> layer : near) {
            List<int[]> own = new ArrayList<int[]>();
            for (double[] p : layer) {
                int[] a = cells(atX, p[0], p[1], p[4], p[5]);
                int[] c = cells(atZ, p[2], p[3], p[6], p[7]);
                own.add(new int[] {a[0], a[1], c[0], c[1]});
            }
            for (int i = 0; i < own.size(); i++) {
                for (int k = 0; k < i; k++) {
                    int[] all = around(own.get(i), own.get(k));
                    if (even(all, atX, atZ, floors, ceilings, codes)) add(out, all, atX, atZ, floors, ceilings, codes);
                }
            }
        }
        return out;
    }

    private void add(List<int[]> out, int[] range, double[] atX, double[] atZ, double[] floors, double[] ceilings, int[] codes) {
        int[] all = range;
        for (boolean grew = true; grew; ) {
            grew = false;
            for (int[] had : out) {
                if (inside(had, all) || had[0] > all[1] || all[0] > had[1] || had[2] > all[3] || all[2] > had[3]) continue;
                all = around(all, had);
                if (!even(all, atX, atZ, floors, ceilings, codes)) return;
                grew = true;
            }
        }
        final int[] whole = all;
        out.removeIf(o -> inside(o, whole));
        out.add(whole);
    }

    private static boolean inside(int[] a, int[] b) {
        return a[0] >= b[0] && a[1] <= b[1] && a[2] >= b[2] && a[3] <= b[3];
    }

    private static int[] around(int[] a, int[] b) {
        return new int[] {Math.min(a[0], b[0]), Math.max(a[1], b[1]), Math.min(a[2], b[2]), Math.max(a[3], b[3])};
    }

    private boolean even(int[] r, double[] atX, double[] atZ, double[] floors, double[] ceilings, int[] codes) {
        double most = Math.min(limit, FITTED);
        if (!(end(atX, r[1]) - start(atX, r[0]) <= most && end(atZ, r[3]) - start(atZ, r[2]) <= most)) return false;
        int nz = atZ.length + 1;
        int first = r[0] * nz + r[2];
        for (int a = r[0]; a <= r[1]; a++) for (int c = r[2]; c <= r[3]; c++) if (!same(floors, ceilings, codes, first, a * nz + c)) return false;
        return true;
    }

    private static boolean same(double[] floors, double[] ceilings, int[] codes, int a, int b) {
        return (codes[a] & ALONE) == 0 && floors[a] == floors[b] && ceilings[a] == ceilings[b] && codes[a] == codes[b];
    }

    private static double start(double[] at, int cell) {
        return cell == 0 ? Double.NEGATIVE_INFINITY : at[cell - 1];
    }

    private static double end(double[] at, int cell) {
        return cell == at.length ? Double.POSITIVE_INFINITY : at[cell];
    }

    private double[] values(TreeSet<Double> lines, double low, double high) {
        lines.add(low);
        lines.add(high);
        List<Double> out = new ArrayList<Double>();
        double last = Double.NEGATIVE_INFINITY;
        for (double v : lines) {
            if (v - last <= ProofRuleLines.SAME) continue;
            double width = v - last;
            if (!Double.isInfinite(width) && width > limit + TIE) {
                int parts = (int) Math.ceil(width / limit);
                for (int i = 1; i < parts; i++) out.add(last + width * i / parts);
            }
            out.add(v);
            last = v;
        }
        double[] at = new double[out.size()];
        for (int i = 0; i < at.length; i++) at[i] = out.get(i);
        return at;
    }
}

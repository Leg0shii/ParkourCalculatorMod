package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.hop.HopRects;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalArea;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

final class StepBlocks {

    static final double TALL = MovementRules.HEIGHT;
    static final double WET = 0.4;
    static final double SOAKED = 1.4;
    private static final double SIDE = 14.0;
    private static final double BELOW = 12.0;
    private static final double ABOVE = 6.0;
    private static final double EDGE = 1.0e-7;
    private static final int[][] SIDES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
    private static final int WIDEST = 6;
    private static final int SHALLOW = 2;
    private static final int HORIZON = 200;
    private static final double FALLS = 40.0;
    private static final double UNDER = 0.2;
    private static final int KINDS = BlockKind.SLIME | BlockKind.SOUL_SAND;

    private static final class Box {
        private final double low;
        private final double high;
        private final double[] rect;

        private Box(double low, double high, double[] rect) {
            this.low = low;
            this.high = high;
            this.rect = rect;
        }
    }

    static final class Top {
        final double height;
        final double[] rect;
        final double[] block;
        final int x;
        final int z;
        final int flags;
        final BitSet when;
        double[][] open;
        int surface = -1;

        private Top(double height, double[] block, int x, int z, int flags, BitSet when) {
            this.height = height;
            this.block = block;
            this.rect = new double[]{block[0] - MovementRules.HALF_WIDTH, block[1] + MovementRules.HALF_WIDTH, block[2] - MovementRules.HALF_WIDTH, block[3] + MovementRules.HALF_WIDTH};
            this.x = x;
            this.z = z;
            this.flags = flags;
            this.when = when;
        }

        boolean slime() {
            return (flags & BlockKind.SLIME) != 0;
        }
    }

    private static final int[][] AROUND = {{0, 0}, {-1, 0}, {1, 0}, {0, -1}, {0, 1}, {-1, -1}, {-1, 1}, {1, -1}, {1, 1}};

    final StepPatch.Grid grid;
    final List<List<Top>> surfaces = new ArrayList<List<Top>>();
    final List<int[]> rungs = new ArrayList<int[]>();
    private final int[] low = new int[3];
    private final int[] high = new int[3];
    private final List<FastWorld> worlds = new ArrayList<FastWorld>();
    private final List<Integer> since = new ArrayList<Integer>();
    private final Map<Integer, List<Box>> levels = new HashMap<Integer, List<Box>>();
    private final Map<Long, List<Box>> cells = new HashMap<Long, List<Box>>();
    private final TreeSet<Double> lows = new TreeSet<Double>();
    private final TreeSet<Double> highs = new TreeSet<Double>();
    private final Map<List<Double>, StepPatch> walls = new HashMap<List<Double>, StepPatch>();
    final Map<Integer, List<int[]>> pools = new HashMap<Integer, List<int[]>>();
    private final Map<Integer, StepPatch> water = new HashMap<Integer, StepPatch>();
    private final Map<List<Integer>, Integer> bodies = new HashMap<List<Integer>, Integer>();

    StepBlocks(FastWorld world, FastWorld[] timeline, FastPlayer origin, AABB open) {
        AABB goal = GoalArea.closed(open, origin);
        double[] from = {Math.min(origin.posX, goal.min.x) - SIDE, Math.min(origin.posY, goal.min.y) - (origin.onGround ? BELOW : FALLS), Math.min(origin.posZ, goal.min.z) - SIDE};
        double[] to = {Math.max(origin.posX, goal.max.x) + SIDE, Math.max(origin.posY, goal.max.y) + ABOVE, Math.max(origin.posZ, goal.max.z) + SIDE};
        for (int i = 0; i < 3; i++) {
            low[i] = (int) Math.floor(from[i]);
            high[i] = (int) Math.floor(to[i]);
        }
        grid = new StepPatch.Grid(low[0] - 1.0, high[0] + 2.0, low[2] - 1.0, high[2] + 2.0);
        Set<List<Integer>> changing = versions(world, timeline);
        List<Top> tops = new ArrayList<Top>();
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int y = low[1]; y <= high[1] + 2; y++) {
                    boolean changes = !changing.isEmpty() && changing.contains(Arrays.asList(x, y, z));
                    if (changes || world.at(x, y, z) != BlockKind.EMPTY) {
                        block(x, y, z, changes, origin, tops);
                    }
                }
            }
        }
        connect(tops);
    }

    private Set<List<Integer>> versions(FastWorld world, FastWorld[] timeline) {
        Set<List<Integer>> changing = new HashSet<List<Integer>>();
        worlds.add(world);
        since.add(0);
        for (int t = 0; timeline != null && t < Math.min(HORIZON, timeline.length); t++) {
            FastWorld last = worlds.get(worlds.size() - 1);
            if (timeline[t] != last && differs(last, timeline[t], changing)) {
                worlds.add(timeline[t]);
                since.add(t);
            }
        }
        return changing;
    }

    private boolean differs(FastWorld a, FastWorld b, Set<List<Integer>> changing) {
        boolean out = false;
        for (int y = low[1]; y <= high[1] + 2; y++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int x = low[0]; x <= high[0]; x++) {
                    if (!a.at(x, y, z).equals(b.at(x, y, z))) {
                        changing.add(Arrays.asList(x, y, z));
                        out = true;
                    }
                }
            }
        }
        return out;
    }

    private void block(int x, int y, int z, boolean changes, FastPlayer origin, List<Top> tops) {
        Map<BlockKind, BitSet> kinds = new HashMap<BlockKind, BitSet>();
        for (int i = 0; i < (changes ? worlds.size() : 1); i++) {
            kinds.computeIfAbsent(worlds.get(i).at(x, y, z), k -> new BitSet()).set(i);
        }
        if (kinds.keySet().stream().anyMatch(kind -> kind.has(BlockKind.LADDER))) {
            rungs.add(new int[]{x, y, z});
        }
        if (wets(x, y, z)) {
            pools.computeIfAbsent(y, k -> new ArrayList<int[]>()).add(new int[]{x, y, z});
            water.computeIfAbsent(y, k -> new StepPatch(grid)).add(around(x, z), false);
        }
        for (Map.Entry<BlockKind, BitSet> e : kinds.entrySet()) {
            BlockKind kind = e.getKey();
            for (int i = 0; i < kind.boxCount; i++) {
                double[] b = Arrays.copyOfRange(kind.boxes, i * 6, i * 6 + 6);
                int flags = kind.flags & KINDS | worlds.get(0).at(x, (int) Math.floor(y + b[4] - UNDER), z).flags & BlockKind.SLIME;
                Top top = new Top(y + b[4], new double[]{x + b[0], x + b[3], z + b[2], z + b[5]}, x, z, flags, changes ? e.getValue() : null);
                tops.add(top);
                if (!changes && !holds(top, y + b[1], origin)) {
                    Box box = new Box(y + b[1], top.height, top.rect);
                    levels.computeIfAbsent(y, k -> new ArrayList<Box>()).add(box);
                    cells.computeIfAbsent(cell(x, y, z), k -> new ArrayList<Box>()).add(box);
                    lows.add(y + b[1]);
                    highs.add(top.height);
                }
            }
        }
    }

    static double[] around(int x, int z) {
        return new double[]{x - MovementRules.HALF_WIDTH, x + 1.0 + MovementRules.HALF_WIDTH, z - MovementRules.HALF_WIDTH, z + 1.0 + MovementRules.HALF_WIDTH};
    }

    private static boolean holds(Top top, double low, FastPlayer p) {
        return low < p.posY + TALL - EDGE && top.height > p.posY + EDGE
                && p.posX > top.rect[0] + EDGE && p.posX < top.rect[1] - EDGE && p.posZ > top.rect[2] + EDGE && p.posZ < top.rect[3] - EDGE;
    }

    private void connect(List<Top> tops) {
        Map<List<Object>, List<Top>> known = new HashMap<List<Object>, List<Top>>();
        List<Top> open = new ArrayList<Top>();
        for (Top top : tops) {
            top.open = top.height <= high[1] + 1.0 ? open(top) : new double[0][];
            if (top.open.length > 0) {
                open.add(top);
                known.computeIfAbsent(place(top, 0, 0), k -> new ArrayList<Top>()).add(top);
            }
        }
        for (Top first : open) {
            if (first.surface >= 0) {
                continue;
            }
            List<Top> all = new ArrayList<Top>();
            Deque<Top> due = new ArrayDeque<Top>(Collections.singletonList(first));
            first.surface = surfaces.size();
            while (!due.isEmpty()) {
                Top at = due.poll();
                all.add(at);
                for (int i = 0; i < 9; i++) {
                    for (Top next : known.getOrDefault(place(at, i % 3 - 1, i / 3 - 1), Collections.<Top>emptyList())) {
                        if (next.surface < 0 && HopRects.touch(next.rect, at.rect)) {
                            next.surface = first.surface;
                            due.add(next);
                        }
                    }
                }
            }
            surfaces.add(all);
        }
    }

    private static List<Object> place(Top top, int x, int z) {
        return Arrays.<Object>asList(top.height, top.x + x, top.z + z, top.flags, top.when);
    }

    private long cell(int x, int y, int z) {
        return ((long) (x - low[0]) << 40) + ((long) (z - low[2]) << 20) + y - low[1];
    }

    private double[][] open(Top top) {
        List<double[]> out = new ArrayList<double[]>(Collections.singletonList(top.rect));
        for (int[] beside : AROUND) {
            for (int y = (int) Math.floor(top.height) - 2; y <= top.height + TALL && !out.isEmpty(); y++) {
                for (Box box : cells.getOrDefault(cell(top.x + beside[0], y, top.z + beside[1]), Collections.<Box>emptyList())) {
                    if (box.high > top.height + EDGE && box.low < top.height + TALL - EDGE && HopRects.touch(box.rect, top.rect)) {
                        out = HopRects.without(out, box.rect);
                    }
                }
            }
        }
        return out.toArray(new double[0][]);
    }

    StepPatch walls(double from, double to) {
        List<Double> key = Arrays.asList(highs.higher(from + EDGE), lows.lower(to - EDGE));
        StepPatch out = walls.get(key);
        if (out == null) {
            out = new StepPatch(grid);
            for (int y = (int) Math.floor(from) - 2; y <= to; y++) {
                for (Box box : levels.getOrDefault(y, Collections.<Box>emptyList())) {
                    if (box.high > from + EDGE && box.low < to - EDGE) {
                        out.add(box.rect, true);
                    }
                }
            }
            walls.put(key, out);
        }
        return out;
    }

    Iterable<Double> roofs(double from, double to) {
        return lows.subSet(from + TALL - EDGE, true, to + TALL - EDGE, false);
    }

    StepPatch water(double feet) {
        StepPatch low = water.get((int) Math.floor(feet + WET));
        StepPatch high = water.get((int) Math.floor(feet + SOAKED));
        return low == null || low == high ? high : high == null ? low : low.copy().add(high);
    }

    List<int[]> pools(double feet) {
        List<int[]> out = new ArrayList<int[]>();
        for (int y = (int) Math.floor(feet + WET); y <= Math.floor(feet + SOAKED); y++) {
            out.addAll(pools.getOrDefault(y, Collections.<int[]>emptyList()));
        }
        return out;
    }

    boolean wets(int x, int y, int z) {
        return worlds.get(0).at(x, y, z).has(BlockKind.WATER | BlockKind.LAVA);
    }

    int[] span(int x, int y, int z) {
        int low = y;
        int high = y;
        while (wets(x, low - 1, z)) {
            low--;
        }
        while (wets(x, high + 1, z)) {
            high++;
        }
        int[] out = {x, x, z, z, low, high};
        for (int side = 0; side < 4; side++) {
            int step = side % 2 * 2 - 1;
            while (out[1] - out[0] + out[3] - out[2] < WIDEST && alike(out, side, step)) {
                out[side] += step;
            }
        }
        return out;
    }

    private boolean alike(int[] box, int side, int step) {
        boolean along = side < 2;
        for (int i = along ? box[2] : box[0]; i <= (along ? box[3] : box[1]); i++) {
            int x = along ? box[side] + step : i;
            int z = along ? i : box[side] + step;
            if (!wets(x, box[4], z) || !wets(x, box[5], z) || wets(x, box[4] - 1, z) || wets(x, box[5] + 1, z)) {
                return false;
            }
        }
        return true;
    }

    boolean shallow(int[] span) {
        return span[5] - span[4] < SHALLOW && walls(span[4] - 1.0, span[4]).meets(new double[]{span[0] + UNDER, span[1] + 1.0 - UNDER, span[2] + UNDER, span[3] + 1.0 - UNDER});
    }

    boolean kicks(int x, int y, int z) {
        return walls(y - 1.0, y + 1.0).meets(around(x, z));
    }

    int[] boosts(int x, int y, int z) {
        boolean walls = kicks(x, y, z);
        return IntStream.range(0, SIDES.length).filter(i -> walls && !wets(x + SIDES[i][0], y, z + SIDES[i][1])
                && cells.getOrDefault(cell(x + SIDES[i][0], y, z + SIDES[i][1]), Collections.<Box>emptyList()).isEmpty()).toArray();
    }

    boolean connected(int[] a, int[] b) {
        return body(a) == body(b);
    }

    private int body(int[] at) {
        List<Integer> first = Arrays.asList(at[0], at[1], at[2]);
        Integer known = bodies.get(first);
        if (known != null) {
            return known;
        }
        int id = bodies.size();
        Deque<List<Integer>> due = new ArrayDeque<List<Integer>>(Collections.singletonList(first));
        bodies.put(first, id);
        while (!due.isEmpty()) {
            List<Integer> cell = due.poll();
            for (int side = 0; side < 6; side++) {
                int off = side % 2 * 2 - 1;
                int x = cell.get(0) + (side / 2 == 0 ? off : 0);
                int y = cell.get(1) + (side / 2 == 1 ? off : 0);
                int z = cell.get(2) + (side / 2 == 2 ? off : 0);
                List<Integer> next = Arrays.asList(x, y, z);
                if (x >= low[0] && x <= high[0] && z >= low[2] && z <= high[2] && y >= low[1] && y <= high[1] + 2 && wets(x, y, z) && bodies.putIfAbsent(next, id) == null) {
                    due.add(next);
                }
            }
        }
        return id;
    }

    int version(int tick) {
        int out = 0;
        while (out + 1 < since.size() && since.get(out + 1) <= tick) {
            out++;
        }
        return out;
    }

    int settled() {
        return since.get(since.size() - 1);
    }
}

package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.route.model.BlockKind;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ForkJoinTask;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public final class PlanLift {

    static final double HAIR = 1.0e-9;
    private static final double SAME = 1.0e-6;
    private static final double NEAR = 0.35;
    private static final double FIRST_REACH = 0.8;
    private static final double AIR_REACH = 0.4;
    private static final int PROBES = 4;
    private static final int ROUNDS = 2;
    private static final double FASTEST_FALL = 4.0;
    private static final double CLIMB = 2.0;
    private static final int MOST_PERCHES = 120;
    private static final double LIFTED_REACH = 4.0;

    final int floor;
    final int onto;
    private final boolean held;

    private PlanLift(int floor, int onto, boolean held) {
        this.floor = floor;
        this.onto = onto;
        this.held = held;
    }

    boolean fits(PlanSurface[] surfaces, double y, double nextY) {
        double low = surfaces[floor].height;
        double high = surfaces[onto].height;
        return low <= (held ? y - SAME : PlanMovesHopLifts.highest(y, SAME)) && low >= nextY - HAIR && (held ? Math.abs(high - y) < SAME : high > y + SAME && high <= y + PlanReach.STEP);
    }

    static PlanCells forward(PlanReach reach, PlanLift lift, PlanCells cells, double y, double distance, double speed) {
        PlanMap map = reach.map;
        double low = map.surfaces[lift.floor].height;
        double high = map.surfaces[lift.onto].height;
        PlanCells on = reach.kept(reach.on(cells, map.support[lift.floor]), map.free(low, Math.max(y, high) + WindowScene.BODY));
        return on == null ? null : reach.kept(reach.kept(reach.movedOn(on, distance, speed, high), map.support[lift.onto]), map.free(high, high + WindowScene.BODY));
    }

    static PlanCells backward(PlanReach reach, PlanLift lift, PlanCells later, double y, double distance) {
        PlanMap map = reach.map;
        double low = map.surfaces[lift.floor].height;
        double high = map.surfaces[lift.onto].height;
        PlanCells on = reach.kept(reach.on(later, map.support[lift.onto]), map.free(high, high + WindowScene.BODY));
        return on == null ? null : reach.kept(reach.kept(reach.movedOn(on, distance, 0.0, 0.0), map.support[lift.floor]), map.free(low, Math.max(y, high) + WindowScene.BODY));
    }

    static PlanLift[] collect(PlanSurface[] surfaces, PlanStop stop) {
        List<PlanLift> out = new ArrayList<PlanLift>();
        double highest = PlanMovesHeights.highest(surfaces);
        for (int i = 0; i < surfaces.length; i++) {
            stop.check();
            double most = PlanMovesHeights.lift(highest, surfaces[i].height);
            for (int k = 0; k < surfaces.length; k++) {
                double up = surfaces[k].height - surfaces[i].height;
                if (surfaces[i].perch || surfaces[i].bouncy || up <= SAME) {
                    continue;
                }
                if (surfaces[k].perch ? surfaces[k].floors.get(i) : up <= most && near(surfaces[i].rects, surfaces[k].rects)) {
                    out.add(new PlanLift(i, k, surfaces[k].perch));
                }
            }
        }
        return out.toArray(new PlanLift[0]);
    }

    static WindowContact contact(WindowScene scene, PlanSurface perch, double[] at) {
        WindowContact out = new WindowContact(at[0], perch.height, at[1]);
        out.rects.addAll(perch.rects);
        out.kind = BlockKind.EMPTY;
        out.cell = WindowScene.floor(perch.height);
        out.open = scene.empty;
        out.plane = scene.empty;
        out.planeInReal = scene.real;
        out.planeOverReal = scene.real;
        return out;
    }

    private static final class Corner {
        final double top;
        final double[] over;
        final double[] before;
        final Rect past;
        private int clear;

        Corner(double[] block, boolean east, boolean south) {
            double x = east ? block[1] : block[0];
            double z = south ? block[3] : block[2];
            double inX = east ? Math.max(block[0], x - NEAR) : Math.min(block[1], x + NEAR);
            double inZ = south ? Math.max(block[2], z - NEAR) : Math.min(block[3], z + NEAR);
            top = block[5];
            over = rect(x, inX, z, inZ);
            before = rect(x, east ? x + NEAR : x - NEAR, z, inZ);
            past = new Rect(rect(x, inX, z, south ? z + NEAR : z - NEAR));
        }

        private static double[] rect(double x, double otherX, double z, double otherZ) {
            return new double[]{Math.min(x, otherX), Math.max(x, otherX), Math.min(z, otherZ), Math.max(z, otherZ)};
        }

        boolean opens(Grid grid, double y) {
            if (clear == 0) {
                clear = open(grid, over, top, top) && open(grid, before, top, top) && open(grid, past.of, top, top) ? 1 : -1;
            }
            return clear > 0 && open(grid, before, y, top) && open(grid, past.of, y, top);
        }
    }

    private static boolean open(Grid grid, double[] rect, double low, double top) {
        RunGroup.check();
        for (int i = 0; i < PROBES * PROBES; i++) {
            double x = rect[0] + (rect[1] - rect[0]) * (i % PROBES + 0.5) / PROBES;
            double z = rect[2] + (rect[3] - rect[2]) * (i / PROBES + 0.5) / PROBES;
            boolean free = true;
            int cell = grid.cell(WindowScene.floor(x), WindowScene.floor(z));
            for (int k = cell < 0 ? 0 : grid.starts[cell]; free && cell >= 0 && k < grid.starts[cell + 1]; k++) {
                double[] b = grid.rects[grid.members[k]];
                free = x <= b[0] || x >= b[1] || z <= b[2] || z >= b[3] || b[5] <= low + SAME || b[4] >= top + WindowScene.BODY - SAME;
            }
            if (free) {
                return true;
            }
        }
        return false;
    }

    private static final class Rect {
        final double[] of;
        private final int hash;

        Rect(double[] of) {
            this.of = of;
            this.hash = Arrays.hashCode(of);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            return o == this || o instanceof Rect && Arrays.equals(of, ((Rect) o).of);
        }
    }

    private static final class Side {
        final double[] rect;
        final BitSet floors = new BitSet();

        Side(double[] rect) {
            this.rect = rect;
        }
    }

    private static final class Sides {
        final double height;
        final Map<Rect, Side> byRect = new LinkedHashMap<Rect, Side>();

        Sides(double height) {
            this.height = height;
        }

        void add(Rect rect, int floor) {
            byRect.computeIfAbsent(rect, k -> new Side(k.of)).floors.set(floor);
        }

        void addAll(Sides others) {
            others.byRect.forEach((rect, side) -> byRect.computeIfAbsent(rect, k -> new Side(k.of)).floors.or(side.floors));
        }

        static Sides joined(List<Sides> all) {
            for (Sides more : all.subList(1, all.size())) {
                all.get(0).addAll(more);
            }
            return all.get(0);
        }

        List<double[]> rects() {
            List<double[]> out = new ArrayList<double[]>();
            for (Side side : byRect.values()) {
                out.add(side.rect);
            }
            return out;
        }

        List<PlanSurface> perches() {
            List<Side> left = new ArrayList<Side>(byRect.values());
            List<PlanSurface> out = new ArrayList<PlanSurface>();
            while (!left.isEmpty()) {
                Side first = left.remove(0);
                List<double[]> rects = new ArrayList<double[]>();
                rects.add(first.rect);
                BitSet floors = (BitSet) first.floors.clone();
                for (int i = 0; i < left.size(); i++) {
                    if (floors.intersects(left.get(i).floors)) {
                        Side other = left.remove(i);
                        rects.add(other.rect);
                        floors.or(other.floors);
                        i = -1;
                    }
                }
                out.add(PlanSurface.perch(height, floors, rects));
            }
            return out;
        }
    }

    static List<PlanSurface> perches(List<PlanSurface> surfaces, double[][] blocks, double[] start, double[] goal, double jump, List<PlanMovesRests> falls) {
        double lowest = Double.MAX_VALUE;
        TreeMap<Double, List<double[]>> open = new TreeMap<Double, List<double[]>>();
        for (PlanSurface s : surfaces) {
            lowest = Math.min(lowest, s.height);
            open.computeIfAbsent(s.height, k -> new ArrayList<double[]>()).addAll(s.rects);
        }
        TreeMap<Long, List<Sides>> found = new TreeMap<Long, List<Sides>>();
        TreeSet<Long> seen = new TreeSet<Long>();
        Floors floors = new Floors(surfaces, blocks);
        double bottom = lowest;
        for (PlanMovesRests fall : falls) {
            fall.steps(bottom, (rects, reach, y, nextY) -> {
                Sides sides = rest(floors, rects, reach, y, nextY, true);
                if (!sides.byRect.isEmpty()) {
                    found.computeIfAbsent(Math.round(y / SAME), k -> new ArrayList<Sides>()).add(sides);
                }
            });
        }
        for (int round = 0; round < ROUNDS; round++) {
            List<Map.Entry<Double, List<double[]>>> froms = new ArrayList<Map.Entry<Double, List<double[]>>>(open.entrySet());
            double[] deepest = {lowest};
            boolean first = round == 0;
            List<List<Sides>> rested = each(froms.size()).mapToObj(i -> rests(floors, froms.get(i), deepest[0], jump, first)).collect(Collectors.toList());
            for (int i = 0; i < froms.size(); i++) {
                seen.add(Math.round(froms.get(i).getKey() / SAME));
                for (Sides sides : rested.get(i)) {
                    found.computeIfAbsent(Math.round(sides.height / SAME), k -> new ArrayList<Sides>()).add(sides);
                }
            }
            open.clear();
            for (Map.Entry<Long, List<Sides>> e : round + 1 < ROUNDS ? found.entrySet() : Collections.<Map.Entry<Long, List<Sides>>>emptySet()) {
                Sides joined = Sides.joined(e.getValue());
                e.setValue(new ArrayList<Sides>(Collections.singletonList(joined)));
                if (!seen.contains(e.getKey())) {
                    open.put(joined.height, joined.rects());
                }
            }
        }
        int most = Math.max(MOST_PERCHES, 2 * surfaces.size());
        List<List<Sides>> levels = new ArrayList<List<Sides>>(found.values());
        double[] least = each(levels.size()).mapToDouble(i -> levels.get(i).stream().mapToDouble(s -> detour(s.rects(), levels.get(i).get(0).height, start, goal)).min().orElse(Double.MAX_VALUE)).toArray();
        double[] sorted = least.clone();
        Arrays.sort(sorted);
        double far = sorted.length > most ? sorted[most - 1] : Double.MAX_VALUE;
        List<PlanSurface> out = each(levels.size()).filter(i -> least[i] <= far).mapToObj(i -> Sides.joined(levels.get(i)).perches()).collect(Collectors.toList())
                .stream().flatMap(List::stream).collect(Collectors.toList());
        double[] detours = each(out.size()).mapToDouble(i -> detour(out.get(i).rects, out.get(i).height, start, goal)).toArray();
        return IntStream.range(0, detours.length).boxed().sorted(Comparator.comparingDouble(i -> detours[i])).limit(most).map(out::get).collect(Collectors.toList());
    }

    public static List<PlanSurface> between(List<PlanSurface> surfaces, BitSet reached, double[][] blocks, double jump) {
        double lowest = surfaces.stream().mapToDouble(s -> s.height).min().orElse(0.0);
        TreeMap<Double, List<double[]>> open = new TreeMap<Double, List<double[]>>();
        List<double[]> rects = new ArrayList<double[]>();
        List<Integer> owners = new ArrayList<Integer>();
        for (int i = 0; i < surfaces.size(); i++) {
            if (reached.get(i)) {
                open.computeIfAbsent(surfaces.get(i).height, k -> new ArrayList<double[]>()).addAll(surfaces.get(i).rects);
            }
            for (double[] rect : surfaces.get(i).rects) {
                rects.add(rect);
                owners.add(i);
            }
        }
        Grid tops = new Grid(rects.toArray(new double[0][]));
        double up = 0.0;
        for (double vy = jump; vy > 0.0; vy = PlanReach.settled(PlanReach.falling(vy))) {
            up += vy;
        }
        double rise = up;
        Floors floors = new Floors(surfaces, blocks);
        List<Map.Entry<Double, List<double[]>>> froms = new ArrayList<Map.Entry<Double, List<double[]>>>(open.entrySet());
        TreeMap<Long, List<Sides>> found = new TreeMap<Long, List<Sides>>();
        for (List<Sides> rested : each(froms.size()).mapToObj(i -> rests(floors, froms.get(i), lowest, jump, false)).collect(Collectors.toList())) {
            for (Sides sides : rested) {
                found.computeIfAbsent(Math.round(sides.height / SAME), k -> new ArrayList<Sides>()).add(sides);
            }
        }
        List<List<Sides>> levels = new ArrayList<List<Sides>>(found.values());
        return each(levels.size()).mapToObj(i -> {
            Sides lifting = Sides.joined(levels.get(i));
            lifting.byRect.keySet().removeIf(rect -> !lifts(surfaces, owners, reached, tops, rect.of, lifting.height, rise));
            return lifting.perches();
        }).collect(Collectors.toList()).stream().flatMap(List::stream).collect(Collectors.toList());
    }

    private static boolean lifts(List<PlanSurface> surfaces, List<Integer> owners, BitSet reached, Grid tops, double[] side, double height, double rise) {
        List<double[]> at = Collections.singletonList(side);
        double under = -Double.MAX_VALUE;
        for (int i : tops.near(at, 0.0)) {
            double top = surfaces.get(owners.get(i)).height;
            under = top <= height ? Math.max(under, top) : under;
        }
        for (int i : tops.near(at, LIFTED_REACH)) {
            double top = surfaces.get(owners.get(i)).height;
            if (!reached.get(owners.get(i)) && top > under + rise && top <= height + rise) {
                return true;
            }
        }
        return false;
    }

    public static IntStream each(int count) {
        IntStream all = IntStream.range(0, count);
        return ForkJoinTask.inForkJoinPool() ? all.parallel() : all;
    }

    private static final class Grid {
        final double[][] rects;
        final int[] starts;
        final int[] members;
        private final int west;
        private final int north;
        private final int wide;
        private final int deep;

        Grid(double[][] rects) {
            this.rects = rects;
            int[] low = {Integer.MAX_VALUE, Integer.MAX_VALUE};
            int[] high = {Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (double[] r : rects) {
                low = new int[]{Math.min(low[0], WindowScene.floor(r[0])), Math.min(low[1], WindowScene.floor(r[2]))};
                high = new int[]{Math.max(high[0], WindowScene.floor(r[1])), Math.max(high[1], WindowScene.floor(r[3]))};
            }
            west = low[0];
            north = low[1];
            wide = rects.length == 0 ? 0 : high[0] - west + 1;
            deep = rects.length == 0 ? 0 : high[1] - north + 1;
            starts = new int[wide * deep + 1];
            for (double[] r : rects) {
                for (int z = WindowScene.floor(r[2]); z <= WindowScene.floor(r[3]); z++) {
                    for (int x = WindowScene.floor(r[0]); x <= WindowScene.floor(r[1]); x++) {
                        starts[cell(x, z) + 1]++;
                    }
                }
            }
            for (int i = 1; i < starts.length; i++) {
                starts[i] += starts[i - 1];
            }
            members = new int[starts[wide * deep]];
            int[] next = starts.clone();
            for (int i = 0; i < rects.length; i++) {
                for (int z = WindowScene.floor(rects[i][2]); z <= WindowScene.floor(rects[i][3]); z++) {
                    for (int x = WindowScene.floor(rects[i][0]); x <= WindowScene.floor(rects[i][1]); x++) {
                        members[next[cell(x, z)]++] = i;
                    }
                }
            }
        }

        int cell(int x, int z) {
            return x < west || z < north || x >= west + wide || z >= north + deep ? PlanMap.NONE : (z - north) * wide + x - west;
        }

        int[] near(List<double[]> to, double reach) {
            RunGroup.check();
            BitSet out = new BitSet();
            for (double[] r : to) {
                for (int z = WindowScene.floor(r[2] - reach); z <= WindowScene.floor(r[3] + reach); z++) {
                    for (int x = WindowScene.floor(r[0] - reach); x <= WindowScene.floor(r[1] + reach); x++) {
                        int cell = cell(x, z);
                        for (int k = cell < 0 ? 0 : starts[cell]; cell >= 0 && k < starts[cell + 1]; k++) {
                            if (!out.get(members[k]) && meets(r, rects[members[k]], reach)) {
                                out.set(members[k]);
                            }
                        }
                    }
                }
            }
            return out.stream().toArray();
        }
    }

    private static final class Floors {
        final PlanSurface[] surfaces;
        final Grid grid;
        private final double[] heights;
        private final int[] byHeight;
        private final int[][] beside;
        private final Rect[] sides;
        private final Corner[][] along;

        Floors(List<PlanSurface> from, double[][] blocks) {
            surfaces = from.toArray(new PlanSurface[0]);
            grid = new Grid(blocks);
            byHeight = IntStream.range(0, surfaces.length).filter(i -> !surfaces[i].bouncy).boxed().sorted(Comparator.comparingDouble(i -> surfaces[i].height)).mapToInt(i -> i).toArray();
            heights = Arrays.stream(byHeight).mapToDouble(i -> surfaces[i].height).toArray();
            beside = new int[surfaces.length][];
            sides = new Rect[blocks.length];
            along = new Corner[surfaces.length][];
            Corner[] made = new Corner[4 * blocks.length];
            each(byHeight.length).map(i -> byHeight[i]).forEach(i -> {
                PlanSurface floor = surfaces[i];
                int[] near = grid.near(floor.rects, NEAR);
                beside[i] = Arrays.stream(near).filter(k -> blocks[k][5] > floor.height + SAME && blocks[k][4] < floor.height + WindowScene.BODY).toArray();
                for (int k : beside[i]) {
                    sides[k] = sides[k] == null ? new Rect(Arrays.copyOf(blocks[k], 4)) : sides[k];
                }
                along[i] = Arrays.stream(near).filter(k -> blocks[k][5] > floor.height && blocks[k][5] <= floor.height + FASTEST_FALL + PlanReach.STEP)
                        .flatMap(k -> IntStream.range(4 * k, 4 * k + 4)).mapToObj(k -> corner(made, blocks, k)).filter(c -> near(floor.rects, c.before, 0.0)).toArray(Corner[]::new);
            });
        }

        private static Corner corner(Corner[] made, double[][] blocks, int index) {
            if (made[index] == null) {
                made[index] = new Corner(blocks[index / 4], index % 2 == 0, index % 4 < 2);
            }
            return made[index];
        }

        int[] between(double low, double high) {
            int from = Arrays.binarySearch(heights, low);
            from = from < 0 ? -1 - from : from;
            while (from > 0 && heights[from - 1] >= low) {
                from--;
            }
            int to = from;
            while (to < heights.length && heights[to] <= high) {
                to++;
            }
            int[] out = Arrays.copyOfRange(byHeight, from, to);
            Arrays.sort(out);
            return out;
        }
    }

    private static List<Sides> rests(Floors floors, Map.Entry<Double, List<double[]>> from, double lowest, double jump, boolean corners) {
        List<Sides> out = new ArrayList<Sides>();
        for (double motion : new double[]{jump, PlanReach.RESTING}) {
            double y = from.getKey();
            double reach = FIRST_REACH;
            for (double vy = motion; vy > 0.0 || y >= lowest; vy = PlanReach.falling(vy)) {
                vy = PlanReach.settled(vy);
                double nextY = y + vy;
                if (vy < 0.0 && y != from.getKey()) {
                    Sides sides = rest(floors, from.getValue(), reach, y, nextY, corners);
                    if (!sides.byRect.isEmpty()) {
                        out.add(sides);
                    }
                }
                y = nextY;
                reach += AIR_REACH;
            }
        }
        return out;
    }

    private static double detour(List<double[]> rects, double height, double[] start, double[] goal) {
        double best = Double.MAX_VALUE;
        for (double[] r : rects) {
            best = Math.min(best, WindowScene.distance(r, start[0], start[2]) + WindowScene.distance(r, goal[0], goal[2]));
        }
        return best + CLIMB * (Math.max(0.0, height - start[1]) + Math.max(0.0, goal[1] - height));
    }

    private static Sides rest(Floors floors, List<double[]> from, double reach, double y, double nextY, boolean corners) {
        RunGroup.check();
        Sides sides = new Sides(y);
        for (int i : floors.between(nextY, y - SAME)) {
            for (int k : floors.beside[i]) {
                double[] b = floors.grid.rects[k];
                if (b[5] <= y - SAME && near(from, b, reach)) {
                    sides.add(floors.sides[k], i);
                }
            }
            for (Corner c : corners ? floors.along[i] : new Corner[0]) {
                if (c.top > y + SAME && c.top <= y + PlanReach.STEP && near(from, c.before, reach) && c.opens(floors.grid, y)) {
                    sides.add(c.past, i);
                }
            }
        }
        return sides;
    }

    private static boolean near(List<double[]> a, List<double[]> b) {
        for (double[] rect : b) {
            if (near(a, rect, NEAR)) {
                return true;
            }
        }
        return false;
    }

    private static boolean near(List<double[]> rects, double[] o, double reach) {
        for (double[] r : rects) {
            if (meets(r, o, reach)) {
                return true;
            }
        }
        return false;
    }

    private static boolean meets(double[] r, double[] o, double reach) {
        return r[0] < o[1] + reach && r[1] > o[0] - reach && r[2] < o[3] + reach && r[3] > o[2] - reach;
    }
}

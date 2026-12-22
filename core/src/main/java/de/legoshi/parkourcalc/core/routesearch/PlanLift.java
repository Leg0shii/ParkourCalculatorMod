package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

final class PlanLift {

    static final double HAIR = 1.0e-9;
    private static final double SAME = 1.0e-6;
    private static final double NEAR = 0.35;
    private static final double FIRST_REACH = 0.8;
    private static final double AIR_REACH = 0.4;
    private static final int PROBES = 4;
    private static final int ROUNDS = 2;
    private static final int CORNERS = 4;
    private static final int MOST_PERCHES = 400;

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
        return low <= y - SAME && low >= nextY - HAIR && (held ? Math.abs(high - y) < SAME : high > y + SAME && high <= y + PlanReach.STEP);
    }

    static PlanCells forward(PlanReach reach, PlanLift lift, PlanCells cells, double y, double distance, double speed) {
        PlanMap map = reach.map;
        double low = map.surfaces[lift.floor].height;
        double high = map.surfaces[lift.onto].height;
        PlanCells on = reach.within(reach.within(cells, map.support[lift.floor]), map.free(low, Math.max(y, high) + WindowScene.BODY));
        return on == null ? null : reach.within(reach.within(reach.moved(on, distance, speed, high), map.support[lift.onto]), map.free(high, high + WindowScene.BODY));
    }

    static PlanCells backward(PlanReach reach, PlanLift lift, PlanCells later, double y, double distance) {
        PlanMap map = reach.map;
        double low = map.surfaces[lift.floor].height;
        double high = map.surfaces[lift.onto].height;
        PlanCells on = reach.within(reach.within(later, map.support[lift.onto]), map.free(high, high + WindowScene.BODY));
        return on == null ? null : reach.within(reach.within(reach.moved(on, distance, 0.0, 0.0), map.support[lift.floor]), map.free(low, Math.max(y, high) + WindowScene.BODY));
    }

    static PlanLift[] collect(PlanSurface[] surfaces, PlanStop stop) {
        List<PlanLift> out = new ArrayList<PlanLift>();
        for (int i = 0; i < surfaces.length; i++) {
            stop.check();
            for (int k = 0; k < surfaces.length; k++) {
                double up = surfaces[k].height - surfaces[i].height;
                if (surfaces[i].perch || surfaces[i].bouncy || up <= SAME) {
                    continue;
                }
                if (surfaces[k].perch ? surfaces[k].floors.get(i) : up <= 2.0 * PlanReach.STEP && near(surfaces[i].rects, surfaces[k].rects)) {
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
        final double[] past;
        private int clear;

        Corner(double[] block, boolean east, boolean south) {
            double x = east ? block[1] : block[0];
            double z = south ? block[3] : block[2];
            double inX = east ? Math.max(block[0], x - NEAR) : Math.min(block[1], x + NEAR);
            double inZ = south ? Math.max(block[2], z - NEAR) : Math.min(block[3], z + NEAR);
            top = block[5];
            over = rect(x, inX, z, inZ);
            before = rect(x, east ? x + NEAR : x - NEAR, z, inZ);
            past = rect(x, inX, z, south ? z + NEAR : z - NEAR);
        }

        private static double[] rect(double x, double otherX, double z, double otherZ) {
            return new double[]{Math.min(x, otherX), Math.max(x, otherX), Math.min(z, otherZ), Math.max(z, otherZ)};
        }

        boolean opens(Map<Long, List<double[]>> columns, double y) {
            if (clear == 0) {
                clear = open(columns, over, top, top) && open(columns, before, top, top) && open(columns, past, top, top) ? 1 : -1;
            }
            return clear > 0 && open(columns, before, y, top) && open(columns, past, y, top);
        }
    }

    private static List<Corner> corners(double[][] blocks) {
        List<Corner> out = new ArrayList<Corner>();
        for (double[] b : blocks) {
            for (int k = 0; k < CORNERS; k++) {
                out.add(new Corner(b, k % 2 == 0, k < 2));
            }
        }
        return out;
    }

    private static Map<Long, List<double[]>> columns(double[][] blocks) {
        Map<Long, List<double[]>> out = new HashMap<Long, List<double[]>>();
        for (double[] b : blocks) {
            for (int x = WindowScene.floor(b[0]); x <= WindowScene.floor(b[1]); x++) {
                for (int z = WindowScene.floor(b[2]); z <= WindowScene.floor(b[3]); z++) {
                    out.computeIfAbsent(column(x, z), k -> new ArrayList<double[]>()).add(b);
                }
            }
        }
        return out;
    }

    private static long column(int x, int z) {
        return (long) x << 32 | z & 0xffffffffL;
    }

    private static boolean open(Map<Long, List<double[]>> columns, double[] rect, double low, double top) {
        for (int i = 0; i < PROBES * PROBES; i++) {
            double x = rect[0] + (rect[1] - rect[0]) * (i % PROBES + 0.5) / PROBES;
            double z = rect[2] + (rect[3] - rect[2]) * (i / PROBES + 0.5) / PROBES;
            boolean free = true;
            Iterator<double[]> near = columns.getOrDefault(column(WindowScene.floor(x), WindowScene.floor(z)), Collections.<double[]>emptyList()).iterator();
            while (free && near.hasNext()) {
                double[] b = near.next();
                free = x <= b[0] || x >= b[1] || z <= b[2] || z >= b[3] || b[5] <= low + SAME || b[4] >= top + WindowScene.BODY - SAME;
            }
            if (free) {
                return true;
            }
        }
        return false;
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
        final Map<List<Double>, Side> byRect = new LinkedHashMap<List<Double>, Side>();

        Sides(double height) {
            this.height = height;
        }

        void add(double[] rect, int floor) {
            byRect.computeIfAbsent(Arrays.asList(rect[0], rect[1], rect[2], rect[3]), k -> new Side(rect)).floors.set(floor);
        }

        void addAll(Sides others) {
            for (Side side : others.byRect.values()) {
                byRect.computeIfAbsent(Arrays.asList(side.rect[0], side.rect[1], side.rect[2], side.rect[3]), k -> new Side(side.rect)).floors.or(side.floors);
            }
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

    static List<PlanSurface> perches(List<PlanSurface> surfaces, double[][] blocks, double[] start, double[] goal, double jump) {
        double lowest = Double.MAX_VALUE;
        TreeMap<Double, List<double[]>> open = new TreeMap<Double, List<double[]>>();
        for (PlanSurface s : surfaces) {
            lowest = Math.min(lowest, s.height);
            open.computeIfAbsent(s.height, k -> new ArrayList<double[]>()).addAll(s.rects);
        }
        TreeMap<Long, Sides> found = new TreeMap<Long, Sides>();
        TreeSet<Long> seen = new TreeSet<Long>();
        Map<Long, List<double[]>> columns = columns(blocks);
        List<Corner> corners = corners(blocks);
        Tops tops = new Tops(blocks);
        for (int round = 0; round < ROUNDS; round++) {
            for (Map.Entry<Double, List<double[]>> from : open.entrySet()) {
                seen.add(Math.round(from.getKey() / SAME));
                for (double motion : new double[]{jump, PlanReach.RESTING}) {
                    double y = from.getKey();
                    double reach = FIRST_REACH;
                    for (double vy = motion; vy > 0.0 || y >= lowest; vy = PlanReach.falling(vy)) {
                        vy = PlanReach.settled(vy);
                        double nextY = y + vy;
                        if (vy < 0.0 && y != from.getKey()) {
                            rest(surfaces, tops, columns, corners, from.getValue(), reach, y, nextY, found);
                        }
                        y = nextY;
                        reach += AIR_REACH;
                    }
                }
            }
            open.clear();
            corners = Collections.emptyList();
            along = new Corner[surfaces.size()][];
            for (Map.Entry<Long, Sides> e : found.entrySet()) {
                if (!seen.contains(e.getKey())) {
                    open.put(e.getValue().height, e.getValue().rects());
                }
            }
        }
        List<PlanSurface> out = new ArrayList<PlanSurface>();
        for (Sides sides : found.values()) {
            out.addAll(sides.perches());
        }
        out.sort(Comparator.comparingDouble(s -> detour(s.rects, start, goal)));
        return out.subList(0, Math.min(out.size(), Math.max(MOST_PERCHES, 2 * surfaces.size())));
    }

    private static final class Tops {
        final double[][] blocks;
        private final Integer[] order;
        private final double[] heights;

        Tops(double[][] blocks) {
            this.blocks = blocks;
            order = new Integer[blocks.length];
            heights = new double[blocks.length];
            for (int i = 0; i < order.length; i++) {
                order[i] = i;
            }
            Arrays.sort(order, Comparator.comparingDouble(i -> blocks[i][5]));
            for (int i = 0; i < order.length; i++) {
                heights[i] = blocks[order[i]][5];
            }
        }

        int[] between(double above, double upTo) {
            int from = after(above);
            int[] out = new int[Math.max(0, after(upTo) - from)];
            for (int i = 0; i < out.length; i++) {
                out[i] = order[from + i];
            }
            Arrays.sort(out);
            return out;
        }

        private int after(double height) {
            int low = 0;
            int high = heights.length;
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (heights[middle] <= height) {
                    low = middle + 1;
                } else {
                    high = middle;
                }
            }
            return low;
        }
    }

    private static double detour(List<double[]> rects, double[] start, double[] goal) {
        double best = Double.MAX_VALUE;
        for (double[] r : rects) {
            best = Math.min(best, WindowScene.distance(r, start[0], start[1]) + WindowScene.distance(r, goal[0], goal[1]));
        }
        return best;
    }

    private static void rest(List<PlanSurface> surfaces, Tops tops, Map<Long, List<double[]>> columns, List<Corner> corners, List<double[]> from, double reach, double y, double nextY, Map<Long, Sides> found) {
        Sides sides = new Sides(y);
        int[] beside = null;
        int[] above = null;
        for (int i = 0; i < surfaces.size(); i++) {
            PlanSurface floor = surfaces.get(i);
            if (floor.bouncy || floor.height > y - SAME || floor.height < nextY) {
                continue;
            }
            beside = beside == null ? tops.between(nextY, y - SAME) : beside;
            for (int k : beside) {
                double[] b = tops.blocks[k];
                if (b[5] > floor.height + SAME && b[4] < floor.height + WindowScene.BODY && near(floor.rects, b, NEAR) && near(from, b, reach)) {
                    sides.add(new double[]{b[0], b[1], b[2], b[3]}, i);
                }
            }
            above = above == null ? corners.isEmpty() ? new int[0] : tops.between(y + SAME, y + PlanReach.STEP) : above;
            for (int k = 0; k < above.length * CORNERS; k++) {
                Corner c = corners.get(above[k / CORNERS] * CORNERS + k % CORNERS);
                if (near(floor.rects, c.before, 0.0) && near(from, c.before, reach) && c.opens(columns, y)) {
                    sides.add(c.past, i);
                }
            }
        }
        if (!sides.byRect.isEmpty()) {
            found.computeIfAbsent(Math.round(y / SAME), k -> new Sides(y)).addAll(sides);
        }
    }

    private static double[][] beside(PlanSurface floor, double[][] blocks) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] b : blocks) {
            if (b[5] > floor.height + SAME && b[4] < floor.height + WindowScene.BODY && near(floor.rects, b, NEAR)) {
                out.add(b);
            }
        }
        return out.toArray(new double[0][]);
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
            if (r[0] < o[1] + reach && r[1] > o[0] - reach && r[2] < o[3] + reach && r[3] > o[2] - reach) {
                return true;
            }
        }
        return false;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.AbstractMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

final class PlanSurface {

    private static final double SAME = 1.0e-6;
    private static final double TOUCH = 1.0e-7;
    private static final boolean MERGES = !"false".equals(System.getProperty("pkc.route.mergeFlats"));
    private static final double LEAST_OVERLAP = 1.0e-3;
    private static final int COARSE_PROBES = 5;
    private static final double FINE_PROBE = 0.08;
    private static final int LAVA_OR_WEB = BlockKind.LAVA | BlockKind.WEB;
    private static final double WATERLINE = 0.8888889F;
    private static final BitSet ALWAYS = new BitSet();

    final double height;
    final float slipperiness;
    final boolean bouncy;
    final boolean perch;
    final BitSet floors;
    final List<double[]> rects = new ArrayList<double[]>();
    final List<List<double[]>> parts = new ArrayList<List<double[]>>();

    private PlanSurface(double height, float slipperiness, boolean bouncy) {
        this(height, slipperiness, bouncy, false, new BitSet());
    }

    private PlanSurface(double height, float slipperiness, boolean bouncy, boolean perch, BitSet floors) {
        this.height = height;
        this.slipperiness = slipperiness;
        this.bouncy = bouncy;
        this.perch = perch;
        this.floors = floors;
    }

    static PlanSurface perch(double height, BitSet floors, List<double[]> rects) {
        PlanSurface out = new PlanSurface(height, 0.6F, false, true, floors);
        out.rects.addAll(rects);
        return out;
    }

    static List<PlanSurface> collect(List<FastWorld> versions, FastWorld loose, int[] low, int[] high, Map<double[], BitSet> times, PlanStop stop) {
        Map<List<Comparable<?>>, List<double[]>> byKind = new TreeMap<List<Comparable<?>>, List<double[]>>(PlanSurface::compare);
        Map<List<Object>, double[]> known = new HashMap<List<Object>, double[]>();
        for (int v = 0; v < versions.size(); v++) {
            collect(versions.get(v), loose, low, high, (key, rect) -> byKind.computeIfAbsent(key, k -> new ArrayList<double[]>()).add(rect), known, times, versions.size() > 1 ? v : -1, stop);
        }
        List<PlanSurface> out = new ArrayList<PlanSurface>();
        for (Map.Entry<List<Comparable<?>>, List<double[]>> e : byKind.entrySet()) {
            int from = out.size();
            for (List<double[]> together : together(e.getValue(), times)) {
                split(e.getKey(), together, out);
            }
            join(out.subList(from, out.size()), times);
        }
        return out;
    }

    private static void join(List<PlanSurface> level, Map<double[], BitSet> times) {
        for (int i = 0; MERGES && i < level.size(); i++) {
            PlanSurface into = level.get(i);
            for (int k = i + 1; k < level.size(); k++) {
                PlanSurface other = level.get(k);
                if (into.meets(other) && into.times(times).equals(other.times(times))) {
                    if (into.parts.isEmpty()) {
                        into.parts.add(new ArrayList<double[]>(into.rects));
                    }
                    into.parts.add(other.rects);
                    into.rects.addAll(other.rects);
                    level.remove(k);
                    k = i;
                }
            }
        }
    }

    private boolean meets(PlanSurface other) {
        for (double[] a : rects) {
            for (double[] b : other.rects) {
                if (Math.min(a[1], b[1]) - Math.max(a[0], b[0]) > LEAST_OVERLAP && Math.min(a[3], b[3]) - Math.max(a[2], b[2]) > LEAST_OVERLAP) {
                    return true;
                }
            }
        }
        return false;
    }

    private BitSet times(Map<double[], BitSet> times) {
        BitSet out = new BitSet();
        for (double[] rect : rects) {
            out.or(times.getOrDefault(rect, out));
        }
        return out;
    }

    private static Collection<List<double[]>> together(List<double[]> rects, Map<double[], BitSet> times) {
        Map<BitSet, List<double[]>> out = new LinkedHashMap<BitSet, List<double[]>>();
        for (double[] rect : rects) {
            out.computeIfAbsent(times.getOrDefault(rect, ALWAYS), k -> new ArrayList<double[]>()).add(rect);
        }
        return out.values();
    }

    private static void collect(FastWorld world, FastWorld loose, int[] low, int[] high, BiConsumer<List<Comparable<?>>, double[]> to,
                                Map<List<Object>, double[]> known, Map<double[], BitSet> times, int version, PlanStop stop) {
        List<List<Map.Entry<List<Comparable<?>>, double[]>>> found = PlanLift.each(high[0] - low[0] + 1).mapToObj(i -> collect(world, loose, low[0] + i, low, high, stop)).collect(Collectors.toList());
        for (List<Map.Entry<List<Comparable<?>>, double[]>> slice : found) {
            for (Map.Entry<List<Comparable<?>>, double[]> e : slice) {
                double[] own = e.getValue();
                double[] same = version < 0 ? null : known.putIfAbsent(Arrays.<Object>asList(e.getKey(), own[0], own[1], own[2], own[3]), own);
                if (same == null) {
                    to.accept(e.getKey(), own);
                }
                if (version >= 0) {
                    times.computeIfAbsent(same == null ? own : same, k -> new BitSet()).set(version);
                }
            }
        }
    }

    private static List<Map.Entry<List<Comparable<?>>, double[]>> collect(FastWorld world, FastWorld loose, int x, int[] low, int[] high, PlanStop stop) {
        stop.check();
        List<Map.Entry<List<Comparable<?>>, double[]>> out = new ArrayList<Map.Entry<List<Comparable<?>>, double[]>>();
        for (int z = low[2]; z <= high[2]; z++) {
            for (int y = low[1]; y <= high[1]; y++) {
                BlockKind kind = world.at(x, y, z);
                if (kind.boxCount == 0 || kind.has(LAVA_OR_WEB)) {
                    continue;
                }
                boolean wet = kind.has(BlockKind.WATER);
                for (int q = 0; q < kind.boxCount; q++) {
                    double top = y + kind.boxes[q * 6 + 4];
                    if (wet && top < y + WATERLINE) {
                        continue;
                    }
                    double[] rect = WindowScene.grown(kind.boxes, q * 6, x, z);
                    if (standable(loose, rect, top)) {
                        for (float slip : PlanGrip.around(world, x, y, top, z)) {
                            List<Comparable<?>> key = Arrays.<Comparable<?>>asList(top, slip, PlanGrip.springs(top, slip));
                            out.add(new AbstractMap.SimpleEntry<List<Comparable<?>>, double[]>(key, rect.clone()));
                        }
                    }
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static int compare(List<Comparable<?>> a, List<Comparable<?>> b) {
        for (int i = 0; i < a.size(); i++) {
            int c = ((Comparable<Object>) a.get(i)).compareTo(b.get(i));
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    private static void split(List<Comparable<?>> key, List<double[]> left, List<PlanSurface> out) {
        while (!left.isEmpty()) {
            PlanSurface surface = new PlanSurface((Double) key.get(0), (Float) key.get(1), (Boolean) key.get(2));
            Deque<double[]> open = new ArrayDeque<double[]>();
            open.add(left.remove(left.size() - 1));
            while (!open.isEmpty()) {
                double[] rect = open.poll();
                surface.rects.add(rect);
                for (Iterator<double[]> it = left.iterator(); it.hasNext(); ) {
                    double[] other = it.next();
                    if (touches(rect, other)) {
                        it.remove();
                        open.add(other);
                    }
                }
            }
            out.add(surface);
        }
    }

    private static boolean touches(double[] a, double[] b) {
        double body = 2.0 * WindowScene.HALF_WIDTH - SAME;
        return b[0] + body <= a[1] && b[1] >= a[0] + body && b[2] + body <= a[3] && b[3] >= a[2] + body;
    }

    private static boolean standable(FastWorld world, double[] rect, double height) {
        RunGroup.check();
        List<double[]> blocked = blocked(world, rect, height);
        if (buried(blocked, new double[]{rect[0] + 1.0e-3, last(rect[0], rect[1]), rect[2] + 1.0e-3, last(rect[2], rect[3])})) {
            return false;
        }
        double insetX = (rect[1] - rect[0] - 0.02) / (COARSE_PROBES - 1);
        double insetZ = (rect[3] - rect[2] - 0.02) / (COARSE_PROBES - 1);
        for (int i = 0; i < COARSE_PROBES; i++) {
            for (int j = 0; j < COARSE_PROBES; j++) {
                if (free(blocked, rect[0] + 0.01 + insetX * i, rect[2] + 0.01 + insetZ * j)) {
                    return true;
                }
            }
        }
        for (double x = rect[0] + 1.0e-3; x < rect[1]; x += FINE_PROBE) {
            for (double z = rect[2] + 1.0e-3; z < rect[3]; z += FINE_PROBE) {
                if (free(blocked, x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double last(double from, double to) {
        double out = to - 0.01;
        for (double at = from + 1.0e-3; at < to; at += FINE_PROBE) {
            out = Math.max(out, at);
        }
        return out;
    }

    private static boolean buried(List<double[]> blocked, double[] probed) {
        for (double[] rect : blocked) {
            if (probed[0] > rect[0] + TOUCH && probed[1] < rect[1] - TOUCH && probed[2] > rect[2] + TOUCH && probed[3] < rect[3] - TOUCH) {
                return true;
            }
        }
        return false;
    }

    private static List<double[]> blocked(FastWorld world, double[] rect, double height) {
        double half = WindowScene.HALF_WIDTH;
        double low = height + SAME;
        double high = height + WindowScene.BODY - SAME;
        List<double[]> out = new ArrayList<double[]>();
        for (int bx = WindowScene.floor(rect[0] - half); bx <= WindowScene.floor(rect[1] + half); bx++) {
            for (int bz = WindowScene.floor(rect[2] - half); bz <= WindowScene.floor(rect[3] + half); bz++) {
                for (int by = WindowScene.floor(low) - 1; by <= WindowScene.floor(high); by++) {
                    BlockKind kind = world.at(bx, by, bz);
                    for (int q = 0; q < kind.boxCount; q++) {
                        if (high > by + kind.boxes[q * 6 + 1] && low < by + kind.boxes[q * 6 + 4]) {
                            out.add(WindowScene.grown(kind.boxes, q * 6, bx, bz));
                        }
                    }
                }
            }
        }
        return out;
    }

    private static boolean free(List<double[]> blocked, double x, double z) {
        for (double[] rect : blocked) {
            if (x > rect[0] + TOUCH && x < rect[1] - TOUCH && z > rect[2] + TOUCH && z < rect[3] - TOUCH) {
                return false;
            }
        }
        return true;
    }
}

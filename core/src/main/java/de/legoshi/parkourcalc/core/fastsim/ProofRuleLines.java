package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class ProofRuleLines {

    static final double HALF = 0.3F;
    static final double SAME = 1.0e-9;
    private static final double CONTACT = 8.0e-12;
    static final double INSET = 0.001D;
    private static final double LAVA_INSET = 0.10000000149011612D;
    private static final int CENTRE = BlockKind.LADDER | BlockKind.SLIME | BlockKind.BED | BlockKind.HATCH;

    final double[] at;
    static final double LOW_FACE = 0;
    static final double HIGH_FACE = 1;
    static final double WHOLE = 2;
    private final double[][] origin;

    private ProofRuleLines(TreeMap<Double, double[]> found) {
        double[] values = new double[found.size()];
        double[][] origins = new double[values.length][];
        int n = 0;
        for (Map.Entry<Double, double[]> e : found.entrySet()) {
            if (n > 0 && e.getKey() - values[n - 1] <= SAME) continue;
            values[n] = e.getKey();
            origins[n++] = e.getValue();
        }
        at = Arrays.copyOf(values, n);
        origin = Arrays.copyOf(origins, n);
    }

    ProofRuleLines(double[] values, double[][] origins, int n) {
        at = Arrays.copyOf(values, n);
        origin = origins;
    }

    int cells() {
        return at.length + 1;
    }

    double low(int cell) {
        return cell <= 0 ? Double.NEGATIVE_INFINITY : at[cell - 1];
    }

    double high(int cell) {
        return cell >= at.length ? Double.POSITIVE_INFINITY : at[cell];
    }

    int cell(double v) {
        int i = Arrays.binarySearch(at, v);
        int cell = i >= 0 ? i : -i - 1;
        if (cell < at.length && at[cell] - v <= CONTACT) return origin[cell][1] != LOW_FACE ? cell + 1 : cell;
        if (cell > 0 && v - at[cell - 1] <= CONTACT) return origin[cell - 1][1] != LOW_FACE ? cell : cell - 1;
        return cell;
    }

    int cell(double place, double low, double high) {
        int cell = cell(place);
        for (int i = Math.max(0, cell - 1); i <= Math.min(at.length - 1, cell); i++) {
            if (Math.abs(at[i] - place) > SAME) continue;
            double face = origin[i][0];
            boolean above = origin[i][1] == LOW_FACE ? high > face : origin[i][1] == HIGH_FACE ? low >= face : place >= face;
            return above ? i + 1 : i;
        }
        return cell;
    }

    double inside(int cell, double low, double high) {
        return within(low(cell), high(cell), low, high);
    }

    static double within(double a, double b, double low, double high) {
        double from = Math.max(a, low);
        double to = Math.min(b, high);
        double v = (from + to) / 2;
        double room = Math.min(1.0e-5, (b - a) / 4);
        if (v < a + room) v = a + room;
        if (v > b - room) v = b - room;
        return v;
    }

    static List<FastWorld> distinct(FastWorld[] timeline, FastWorld world) {
        List<FastWorld> out = new ArrayList<FastWorld>();
        if (timeline == null || timeline.length == 0) {
            out.add(world);
            return out;
        }
        Map<FastWorld, Boolean> seen = new IdentityHashMap<FastWorld, Boolean>();
        for (FastWorld w : timeline) {
            if (seen.put(w, Boolean.TRUE) == null) out.add(w);
        }
        return out;
    }

    static ProofRuleLines[] build(List<FastWorld> worlds, int[] low, int[] high) {
        List<TreeMap<Double, double[]>> found = new ArrayList<TreeMap<Double, double[]>>();
        found.add(new TreeMap<Double, double[]>());
        found.add(new TreeMap<Double, double[]>());
        for (int x = low[0]; x <= high[0]; x++) {
            RunGroup.check();
            for (int y = low[1]; y <= high[1]; y++) {
                for (int z = low[2]; z <= high[2]; z++) {
                    List<BlockKind> kinds = kinds(worlds, x, y, z);
                    boolean fixed = kinds.size() == 1;
                    for (BlockKind kind : kinds) {
                        for (int axis = 0; axis < 2; axis++) {
                            TreeMap<Double, double[]> lines = found.get(axis);
                            boxLines(lines, axis, worlds, kind, fixed, x, y, z);
                            int n = axis == 0 ? x : z;
                            for (BlockKind before : kinds(worlds, axis == 0 ? x - 1 : x, y, axis == 0 ? z : z - 1)) {
                                if (centre(before) != centre(kind) || (before.flags & kind.flags & BlockKind.HATCH) != 0 || before.slipperiness != kind.slipperiness) {
                                    lines.put((double) n, new double[] {n, WHOLE});
                                }
                            }
                            if (kind.has(BlockKind.WATER | BlockKind.WEB | BlockKind.SOUL_SAND)) touchLines(lines, n, 0.0D);
                            if (kind.has(BlockKind.LAVA)) touchLines(lines, n, LAVA_INSET);
                        }
                    }
                }
            }
        }
        return new ProofRuleLines[] {new ProofRuleLines(found.get(0)), new ProofRuleLines(found.get(1))};
    }

    private static int centre(BlockKind kind) {
        return kind.flags & CENTRE;
    }

    private static void touchLines(TreeMap<Double, double[]> lines, int n, double inset) {
        lines.put(n - HALF + inset, new double[] {n + inset, LOW_FACE});
        lines.put(n + 1 + HALF - inset, new double[] {n + 1 - inset, HIGH_FACE});
    }

    static List<BlockKind> kinds(List<FastWorld> worlds, int x, int y, int z) {
        BlockKind first = worlds.get(0).at(x, y, z);
        List<BlockKind> out = Collections.singletonList(first);
        for (int i = 1; i < worlds.size(); i++) {
            BlockKind kind = worlds.get(i).at(x, y, z);
            if (kind == first || out.contains(kind)) continue;
            if (out.size() == 1) out = new ArrayList<BlockKind>(out);
            out.add(kind);
        }
        return out;
    }

    private static void boxLines(TreeMap<Double, double[]> lines, int axis, List<FastWorld> worlds, BlockKind kind, boolean fixed, int x, int y, int z) {
        for (int q = 0; q < kind.boxCount; q++) {
            double[] box = box(kind, q, x, y, z);
            int side = axis == 0 ? 0 : 2;
            if (!fixed || !hidden(worlds, box, side, true, x, y, z)) lines.put(box[side] - HALF, new double[] {box[side], LOW_FACE});
            if (!fixed || !hidden(worlds, box, side, false, x, y, z)) lines.put(box[side + 3] + HALF, new double[] {box[side + 3], HIGH_FACE});
        }
    }

    static double[] box(BlockKind kind, int q, int x, int y, int z) {
        double[] b = kind.boxes;
        int o = q * 6;
        return new double[] {(double) x + b[o], (double) y + b[o + 1], (double) z + b[o + 2],
                (double) x + b[o + 3], (double) y + b[o + 4], (double) z + b[o + 5]};
    }

    static boolean hidden(List<FastWorld> worlds, double[] box, int side, boolean lowFace, int x, int y, int z) {
        double face = lowFace ? box[side] : box[side + 3];
        for (int back = 0; back <= 1; back++) {
            int step = lowFace ? -back : back;
            int bx = side == 0 ? x + step : x;
            int bz = side == 0 ? z : z + step;
            for (int by = y - 1; by <= y; by++) {
                BlockKind kind = worlds.get(0).at(bx, by, bz);
                if (kind.boxCount == 0 || !always(worlds, kind, bx, by, bz)) continue;
                for (int q = 0; q < kind.boxCount; q++) {
                    if (covers(kind.boxes, q * 6, box, face, side, lowFace, side == 0 ? bx : bz, by, side == 0 ? bz : bx)) return true;
                }
            }
        }
        return false;
    }

    private static boolean covers(double[] b, int o, double[] box, double face, int side, boolean lowFace, double along, double up, double beside) {
        double from = along + b[o + side];
        double to = along + b[o + side + 3];
        if (lowFace ? from >= face || to < face : to <= face || from > face) return false;
        if (up + b[o + 1] > box[1] || up + b[o + 4] < box[4]) return false;
        int cross = 2 - side;
        return beside + b[o + cross] <= box[cross] && beside + b[o + cross + 3] >= box[cross + 3];
    }

    private static boolean always(List<FastWorld> worlds, BlockKind first, int x, int y, int z) {
        for (int i = 1; i < worlds.size(); i++) if (worlds.get(i).at(x, y, z) != first) return false;
        return true;
    }
}

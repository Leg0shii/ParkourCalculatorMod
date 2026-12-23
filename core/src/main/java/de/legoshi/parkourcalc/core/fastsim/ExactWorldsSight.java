package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class ExactWorldsSight {

    private static final double[] CUBE = {0.0, 0.0, 0.0, 1.0, 1.0, 1.0};
    private static final double[] EYES = {1.54, 1.62};
    private static final double[] LATER_EYES = {1.27, 1.62};
    private static final double ARM = 5.1;
    private static final double CELL = 1.0 / 32.0;
    private static final int[] COARSE = {8, 2, 1};
    private static final double SURE = 1.0e-6;
    private static final int AROUND = 7;
    private static final int DEEPEST = 12;
    private static final int MOST_CELLS = 60000;
    private static final int MOST_BOXES = 8;
    private static final int[][] ORDERS = {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};

    private final double[] eyes;
    private final double[] target;
    private final double[][] walls;
    private final Map<Long, Boolean> known = new ConcurrentHashMap<Long, Boolean>();

    ExactWorldsSight(Collection<FastWorld> worlds, int[] button) {
        eyes = worlds.iterator().next().rules() == MovementRules.V26_3 ? LATER_EYES : EYES;
        target = target(worlds, button);
        walls = walls(worlds, button);
    }

    double[][] places(double minX, double minFeet, double minZ, double maxX, double maxFeet, double maxZ) {
        int[] low = {cell(minX), cell(minZ)};
        int[] high = {cell(maxX), cell(maxZ)};
        double cells = (high[0] - low[0] + 1.0) * (high[1] - low[1] + 1.0) * eyes.length * ((maxFeet - minFeet) / CELL + 2.0);
        if (!(cells <= MOST_CELLS)) return new double[][] {{minX, maxX, minZ, maxZ}};
        List<int[]> alongX = new ArrayList<int[]>();
        List<int[]> alongZ = new ArrayList<int[]>();
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[1]; z <= high[1]; z++) {
                if (!seen(x, z, minFeet, maxFeet)) continue;
                widen(alongX, 0, x, z);
                widen(alongZ, 2, x, z);
            }
        }
        alongZ.sort((p, q) -> Integer.compare(p[2], q[2]));
        merge(alongX);
        merge(alongZ);
        List<int[]> least = area(alongX) <= area(alongZ) ? alongX : alongZ;
        double[][] out = new double[least.size()][];
        for (int i = 0; i < out.length; i++) {
            int[] box = least.get(i);
            out[i] = new double[] {box[0] * CELL - SURE, (box[1] + 1) * CELL + SURE, box[2] * CELL - SURE, (box[3] + 1) * CELL + SURE};
        }
        return out;
    }

    private static void widen(List<int[]> rows, int axis, int x, int z) {
        int at = axis == 0 ? x : z;
        for (int[] row : rows) {
            if (row[axis] != at) continue;
            row[0] = Math.min(row[0], x);
            row[1] = Math.max(row[1], x);
            row[2] = Math.min(row[2], z);
            row[3] = Math.max(row[3], z);
            return;
        }
        rows.add(new int[] {x, x, z, z});
    }

    private static void merge(List<int[]> boxes) {
        while (boxes.size() > 1) {
            int best = 0;
            long least = Long.MAX_VALUE;
            for (int i = 0; i + 1 < boxes.size(); i++) {
                long more = area(joined(boxes.get(i), boxes.get(i + 1))) - area(boxes.get(i)) - area(boxes.get(i + 1));
                if (more >= least) continue;
                least = more;
                best = i;
            }
            if (least > 0 && boxes.size() <= MOST_BOXES) return;
            boxes.set(best, joined(boxes.get(best), boxes.remove(best + 1)));
        }
    }

    private static int[] joined(int[] a, int[] b) {
        return new int[] {Math.min(a[0], b[0]), Math.max(a[1], b[1]), Math.min(a[2], b[2]), Math.max(a[3], b[3])};
    }

    private static long area(int[] box) {
        return (box[1] - box[0] + 1L) * (box[3] - box[2] + 1L);
    }

    private static long area(List<int[]> boxes) {
        long out = 0;
        for (int[] box : boxes) out += area(box);
        return out;
    }

    private boolean seen(int x, int z, double minFeet, double maxFeet) {
        for (double eye : eyes) {
            for (int y = cell(minFeet + eye - SURE); y <= cell(maxFeet + eye + SURE); y++) if (seen(x, y, z, 0)) return true;
        }
        return false;
    }

    private boolean seen(int x, int y, int z, int level) {
        int many = COARSE[level];
        int i = Math.floorDiv(x, many);
        int j = Math.floorDiv(y, many);
        int k = Math.floorDiv(z, many);
        double wide = many * CELL;
        double[] eye = {i * wide, j * wide, k * wide, (i + 1) * wide, (j + 1) * wide, (k + 1) * wide};
        double far = 0.0;
        for (int axis = 0; axis < 3; axis++) {
            double gap = Math.max(0.0, Math.max(target[axis] - eye[axis + 3], eye[axis] - target[axis + 3]));
            far += gap * gap;
        }
        if (far > ARM * ARM) return false;
        long key = (long) level << 60 | (i - Math.floorDiv(cell(target[0]), many) + 1024L) << 40 | (j - Math.floorDiv(cell(target[1]), many) + 1024L) << 20 | k - Math.floorDiv(cell(target[2]), many) + 1024L;
        if (!known.computeIfAbsent(key, any -> open(eye, target, 0))) return false;
        return level + 1 == COARSE.length || seen(x, y, z, level + 1);
    }

    private boolean open(double[] eye, double[] aim, int depth) {
        boolean clear = true;
        for (double[] wall : walls) {
            if (crosses(eye, aim, wall, 1.0)) return false;
            if (clear && crosses(eye, aim, wall, 0.0)) clear = false;
        }
        if (clear || depth == DEEPEST) return true;
        int longest = 0;
        double most = -1.0;
        for (int i = 0; i < 6; i++) {
            double[] box = i < 3 ? eye : aim;
            double length = box[i % 3 + 3] - box[i % 3];
            if (length > most) {
                most = length;
                longest = i;
            }
        }
        double[] split = longest < 3 ? eye : aim;
        int axis = longest % 3;
        double middle = 0.5 * (split[axis] + split[axis + 3]);
        double[] lower = split.clone();
        double[] upper = split.clone();
        lower[axis + 3] = middle;
        upper[axis] = middle;
        if (longest < 3) return open(lower, aim, depth + 1) || open(upper, aim, depth + 1);
        return open(eye, lower, depth + 1) || open(eye, upper, depth + 1);
    }

    private static boolean crosses(double[] eye, double[] aim, double[] wall, double all) {
        double in = 0.0;
        double out = 1.0;
        for (int axis = 0; axis < 3; axis++) {
            double from = 0.5 * (eye[axis] + eye[axis + 3]);
            double way = 0.5 * (aim[axis] + aim[axis + 3]) - from;
            double room = all * 0.5 * (eye[axis + 3] - eye[axis]);
            double more = all * 0.5 * (aim[axis + 3] - aim[axis]) - room;
            double[] constant = {from - room - wall[axis] - SURE, wall[axis + 3] - from - room - SURE};
            double[] slope = {way - more, -way - more};
            for (int side = 0; side < 2; side++) {
                if (slope[side] == 0.0) {
                    if (constant[side] < 0.0) return false;
                } else if (slope[side] > 0.0) {
                    in = Math.max(in, -constant[side] / slope[side]);
                } else {
                    out = Math.min(out, constant[side] / -slope[side]);
                }
            }
        }
        return in < out;
    }

    private static double[] target(Collection<FastWorld> worlds, int[] button) {
        double[] out = {1.0, 1.0, 1.0, 0.0, 0.0, 0.0};
        for (FastWorld world : worlds) {
            double[] sight = world.at(button[0], button[1], button[2]).sight;
            double[] boxes = sight.length < 6 ? CUBE : sight;
            for (int i = 0; i + 5 < boxes.length; i += 6) {
                for (int axis = 0; axis < 3; axis++) {
                    out[axis] = Math.min(out[axis], boxes[i + axis]);
                    out[axis + 3] = Math.max(out[axis + 3], boxes[i + axis + 3]);
                }
            }
        }
        for (int i = 0; i < 6; i++) out[i] += button[i % 3];
        return out;
    }

    private static double[][] walls(Collection<FastWorld> worlds, int[] button) {
        Map<String, double[]> out = new LinkedHashMap<String, double[]>();
        int side = 2 * AROUND + 1;
        boolean[][][] solid = new boolean[side][side][side];
        for (int x = 0; x < side; x++) {
            for (int y = 0; y < side; y++) {
                for (int z = 0; z < side; z++) {
                    boolean all = x != AROUND || y != AROUND || z != AROUND;
                    for (FastWorld world : worlds) all = all && cube(world, button[0] + x - AROUND, button[1] + y - AROUND, button[2] + z - AROUND);
                    solid[x][y][z] = all;
                }
            }
        }
        for (int x = 0; x < side; x++) {
            for (int y = 0; y < side; y++) {
                for (int z = 0; z < side; z++) {
                    if (!solid[x][y][z]) continue;
                    for (int[] order : ORDERS) {
                        int[] box = {x, y, z, x, y, z};
                        for (int axis : order) grow(solid, box, axis);
                        double[] wall = new double[6];
                        for (int i = 0; i < 6; i++) wall[i] = button[i % 3] + box[i] - AROUND + (i < 3 ? 0 : 1);
                        out.put(Arrays.toString(box), wall);
                    }
                }
            }
        }
        List<double[]> walls = new ArrayList<double[]>(out.values());
        walls.sort((a, b) -> Double.compare(room(b), room(a)));
        return walls.toArray(new double[0][]);
    }

    private static double room(double[] box) {
        return (box[3] - box[0]) * (box[4] - box[1]) * (box[5] - box[2]);
    }

    private static void grow(boolean[][][] solid, int[] box, int axis) {
        while (box[axis + 3] + 1 < solid.length && filled(solid, box, axis, box[axis + 3] + 1)) box[axis + 3]++;
        while (box[axis] > 0 && filled(solid, box, axis, box[axis] - 1)) box[axis]--;
    }

    private static boolean filled(boolean[][][] solid, int[] box, int axis, int at) {
        int[] low = {box[0], box[1], box[2]};
        int[] high = {box[3], box[4], box[5]};
        low[axis] = at;
        high[axis] = at;
        for (int x = low[0]; x <= high[0]; x++) {
            for (int y = low[1]; y <= high[1]; y++) {
                for (int z = low[2]; z <= high[2]; z++) if (!solid[x][y][z]) return false;
            }
        }
        return true;
    }

    private static boolean cube(FastWorld world, int x, int y, int z) {
        if (!world.contains(x, y, z)) return false;
        BlockKind kind = world.at(x, y, z);
        return kind.boxCount == 1 && Arrays.equals(kind.sight, CUBE) && kind.has(BlockKind.FULL_SIDE);
    }

    private static int cell(double v) {
        return (int) Math.floor(v / CELL);
    }
}

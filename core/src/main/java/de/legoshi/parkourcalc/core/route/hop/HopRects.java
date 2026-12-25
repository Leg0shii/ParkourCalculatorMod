package de.legoshi.parkourcalc.core.route.hop;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

public final class HopRects {

    private static final double SAME = 1.0e-9;
    private static final double NEAR = 1.0e-6;

    private HopRects() {
    }

    public static double[] hull(double[][] rects) {
        double[] out = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (double[] r : rects) {
            out[0] = Math.min(out[0], r[0]);
            out[1] = Math.max(out[1], r[1]);
            out[2] = Math.min(out[2], r[2]);
            out[3] = Math.max(out[3], r[3]);
        }
        return out;
    }

    static double[] holding(double[][] rects, double x, double z) {
        for (double[] r : rects) {
            if (x > r[0] - NEAR && x < r[1] + NEAR && z > r[2] - NEAR && z < r[3] + NEAR) {
                return r;
            }
        }
        return null;
    }

    public static boolean touch(double[] a, double[] b) {
        return a[0] <= b[1] && b[0] <= a[1] && a[2] <= b[3] && b[2] <= a[3];
    }

    static boolean across(double[] a, double[] b) {
        return a[0] < b[1] && b[0] < a[1] && a[2] < b[3] && b[2] < a[3];
    }

    public static double gap(double[][] a, double[][] b) {
        double out = Double.POSITIVE_INFINITY;
        for (double[] one : a) {
            for (double[] two : b) {
                out = Math.min(out, gap(one, two));
            }
        }
        return out;
    }

    public static double gap(double[] a, double[] b) {
        double x = Math.max(0.0, Math.max(a[0] - b[1], b[0] - a[1]));
        double z = Math.max(0.0, Math.max(a[2] - b[3], b[2] - a[3]));
        return Math.sqrt(x * x + z * z);
    }

    static List<double[]> rooms(double[] from, double[] to, double[][] walls) {
        double[] whole = hull(new double[][]{from, to});
        double[] box = {whole[0] - NEAR, whole[1] + NEAR, whole[2] - NEAR, whole[3] + NEAR};
        List<double[]> near = new ArrayList<double[]>();
        for (double[] wall : walls) {
            if (across(wall, box)) {
                near.add(wall);
            }
        }
        if (near.isEmpty()) {
            return Collections.singletonList(box);
        }
        double[][] cuts = {cuts(box, near, 0), cuts(box, near, 2)};
        int wide = cuts[1].length - 1;
        boolean[] shut = new boolean[(cuts[0].length - 1) * wide];
        BitSet doors = new BitSet();
        for (int i = 0; i < shut.length; i++) {
            double[] cell = {cuts[0][i / wide], cuts[0][i / wide + 1], cuts[1][i % wide], cuts[1][i % wide + 1]};
            for (double[] wall : near) {
                shut[i] |= inside(cell, wall);
            }
            doors.set(i, !shut[i] && gap(cell, from) <= NEAR);
        }
        List<double[]> out = new ArrayList<double[]>();
        for (int door = doors.nextSetBit(0); door >= 0; door = doors.nextSetBit(door + 1)) {
            double[] room = null;
            BitSet open = new BitSet();
            open.set(door, !shut[door]);
            for (int i = door; open.get(i); i = Math.max(0, open.nextSetBit(0))) {
                open.clear(i);
                shut[i] = true;
                double[] cell = {cuts[0][i / wide], cuts[0][i / wide + 1], cuts[1][i % wide], cuts[1][i % wide + 1]};
                room = room == null ? cell : hull(new double[][]{room, cell});
                for (int next : new int[]{i - wide, i + wide, i % wide == 0 ? i : i - 1, i % wide == wide - 1 ? i : i + 1}) {
                    if (next >= 0 && next < shut.length && !shut[next]) {
                        open.set(next);
                    }
                }
            }
            if (room != null) {
                out.add(room);
            }
        }
        return out;
    }

    private static double[] cuts(double[] box, List<double[]> walls, int axis) {
        double[] all = new double[2 + 2 * walls.size()];
        int count = 0;
        all[count++] = box[axis];
        all[count++] = box[axis + 1];
        for (double[] wall : walls) {
            for (int side = axis; side < axis + 2; side++) {
                if (wall[side] > box[axis] && wall[side] < box[axis + 1]) {
                    all[count++] = wall[side];
                }
            }
        }
        Arrays.sort(all, 0, count);
        int kept = 1;
        for (int i = 1; i < count; i++) {
            if (all[i] > all[kept - 1]) {
                all[kept++] = all[i];
            }
        }
        return Arrays.copyOf(all, kept);
    }

    static double[] meet(double[] a, double[] b) {
        double[] out = {Math.max(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[2], b[2]), Math.min(a[3], b[3])};
        return out[0] < out[1] && out[2] < out[3] ? out : null;
    }

    static double[][] meet(double[][] rects, double[] box) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] rect : rects) {
            double[] both = meet(rect, box);
            if (both != null) {
                out.add(both);
            }
        }
        return out.isEmpty() ? null : out.toArray(new double[0][]);
    }

    public static List<double[]> without(List<double[]> from, double[] cut) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] r : from) {
            double west = Math.max(r[0], Math.min(r[1], cut[0]));
            double east = Math.max(r[0], Math.min(r[1], cut[1]));
            double north = Math.max(r[2], Math.min(r[3], cut[2]));
            double south = Math.max(r[2], Math.min(r[3], cut[3]));
            for (double[] part : new double[][]{{r[0], west, r[2], r[3]}, {east, r[1], r[2], r[3]}, {west, east, r[2], north}, {west, east, south, r[3]}}) {
                if (part[1] - part[0] > NEAR && part[3] - part[2] > NEAR) {
                    out.add(part);
                }
            }
        }
        return out;
    }

    static boolean covered(double[] rect, List<double[]> covers) {
        List<double[]> near = new ArrayList<double[]>();
        for (double[] cover : covers) {
            if (touch(rect, cover)) {
                near.add(cover);
            }
        }
        for (double[] cover : joined(near)) {
            if (inside(rect, cover)) {
                return true;
            }
        }
        return false;
    }

    static double[][] joined(List<double[]> rects) {
        List<double[]> all = new ArrayList<double[]>(rects);
        boolean again = true;
        while (again) {
            again = false;
            for (int i = 0; i < all.size(); i++) {
                for (int j = all.size() - 1; j > i; j--) {
                    double[] one = one(all.get(i), all.get(j));
                    if (one != null) {
                        all.set(i, one);
                        all.remove(j);
                        again = true;
                    }
                }
            }
        }
        return all.toArray(new double[0][]);
    }

    private static double[] one(double[] a, double[] b) {
        if (!touch(a, b)) {
            return null;
        }
        boolean x = same(a[0], b[0]) && same(a[1], b[1]);
        boolean z = same(a[2], b[2]) && same(a[3], b[3]);
        if (x || z) {
            return new double[]{Math.min(a[0], b[0]), Math.max(a[1], b[1]), Math.min(a[2], b[2]), Math.max(a[3], b[3])};
        }
        return inside(a, b) ? b : inside(b, a) ? a : null;
    }

    static boolean inside(double[] a, double[] b) {
        return a[0] >= b[0] - SAME && a[1] <= b[1] + SAME && a[2] >= b[2] - SAME && a[3] <= b[3] + SAME;
    }

    static boolean within(double[] a, double[] b, int axis) {
        return a[axis * 2] >= b[axis * 2] && a[axis * 2 + 1] <= b[axis * 2 + 1];
    }

    private static boolean same(double a, double b) {
        return Math.abs(a - b) < SAME;
    }
}

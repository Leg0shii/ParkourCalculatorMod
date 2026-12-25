package de.legoshi.parkourcalc.core.route.hop;

import java.util.ArrayList;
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

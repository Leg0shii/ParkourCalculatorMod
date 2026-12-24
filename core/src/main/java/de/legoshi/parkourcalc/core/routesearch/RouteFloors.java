package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

final class RouteFloors {

    static final boolean ON = !"false".equals(System.getProperty("pkc.order.wideFloors"));
    private static final int MOST_LINES = 160;
    private static final int MOST_MORE = 24;

    private RouteFloors() {
    }

    static List<double[]> wide(List<double[]> rects) {
        double[] xs = lines(rects, 0);
        double[] zs = lines(rects, 2);
        if (!ON || rects.size() < 2 || xs.length > MOST_LINES || zs.length > MOST_LINES) {
            return rects;
        }
        boolean[][] floor = floor(rects, xs, zs);
        List<double[]> out = new ArrayList<double[]>();
        for (int west = 0; west < xs.length - 1; west++) {
            boolean[] open = floor[west].clone();
            for (int east = west; east < xs.length - 1 && any(open, floor[east]); east++) {
                spans(floor, open, west, east, xs, zs, out);
            }
        }
        return out.size() > 2 * rects.size() + MOST_MORE ? rects : out;
    }

    private static double[] lines(List<double[]> rects, int axis) {
        TreeSet<Double> out = new TreeSet<Double>();
        for (double[] r : rects) {
            out.add(r[axis]);
            out.add(r[axis + 1]);
        }
        double[] lines = new double[out.size()];
        int n = 0;
        for (double line : out) {
            lines[n++] = line;
        }
        return lines;
    }

    private static boolean[][] floor(List<double[]> rects, double[] xs, double[] zs) {
        boolean[][] out = new boolean[xs.length - 1][zs.length - 1];
        for (double[] r : rects) {
            for (int x = 0; x < xs.length - 1; x++) {
                for (int z = 0; xs[x] >= r[0] && xs[x + 1] <= r[1] && z < zs.length - 1; z++) {
                    out[x][z] |= zs[z] >= r[2] && zs[z + 1] <= r[3];
                }
            }
        }
        return out;
    }

    private static boolean any(boolean[] open, boolean[] next) {
        boolean out = false;
        for (int z = 0; z < open.length; z++) {
            open[z] &= next[z];
            out |= open[z];
        }
        return out;
    }

    private static void spans(boolean[][] floor, boolean[] open, int west, int east, double[] xs, double[] zs, List<double[]> out) {
        for (int z = 0; z < open.length; z++) {
            int from = z;
            while (z < open.length && open[z]) {
                z++;
            }
            if (z > from && !(west > 0 && covers(floor[west - 1], from, z)) && !(east < floor.length - 1 && covers(floor[east + 1], from, z))) {
                out.add(new double[]{xs[west], xs[east + 1], zs[from], zs[z]});
            }
        }
    }

    private static boolean covers(boolean[] row, int from, int to) {
        for (int z = from; z < to; z++) {
            if (!row[z]) {
                return false;
            }
        }
        return true;
    }
}

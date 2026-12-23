package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

final class PlanWholeStands {

    private static final double INSIDE = -1.0e-3;
    static final double[] ANYWHERE = {-1.0e9, 1.0e9, -1.0e9, 1.0e9};

    static final class Union {
        final List<double[]> hull;
        private final List<double[]> rects;
        private double x;
        private double z;
        private double inset;
        private final boolean steps;

        Union(List<double[]> rects, boolean steps) {
            this.rects = rects;
            this.steps = steps;
            if (steps) {
                this.hull = Collections.singletonList(ANYWHERE);
                return;
            }
            double[] all = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
            for (double[] r : rects) {
                all[0] = Math.min(all[0], r[0]);
                all[1] = Math.max(all[1], r[1]);
                all[2] = Math.min(all[2], r[2]);
                all[3] = Math.max(all[3], r[3]);
            }
            this.hull = Collections.singletonList(all);
        }

        boolean same(List<double[]> other, boolean steps) {
            return steps == this.steps && PlanWholeStands.same(rects, other);
        }

        boolean within(double[] span) {
            if (steps) {
                return true;
            }
            double west = Double.MAX_VALUE;
            double east = -Double.MAX_VALUE;
            double north = Double.MAX_VALUE;
            double south = -Double.MAX_VALUE;
            for (double[] r : rects) {
                if (r[0] <= span[1] && r[1] >= span[0] && r[2] <= span[3] && r[3] >= span[2]) {
                    west = Math.min(west, r[0]);
                    east = Math.max(east, r[1]);
                    north = Math.min(north, r[2]);
                    south = Math.max(south, r[3]);
                }
            }
            span[0] = west;
            span[1] = east;
            span[2] = north;
            span[3] = south;
            return west < Double.MAX_VALUE;
        }

        double outside(double x, double z, double inset) {
            this.x = x;
            this.z = z;
            this.inset = inset;
            double least = Double.MAX_VALUE;
            for (int i = 0; i < rects.size() && least > INSIDE; i++) {
                least = Math.min(least, off(rects.get(i)));
            }
            return least;
        }

        private double off(double[] r) {
            return inset + Math.max(Math.max(r[0] - x, x - r[1]), Math.max(r[2] - z, z - r[3]));
        }

        PlanWholeSides.Choice[] children(int tick) {
            List<double[]> order = new ArrayList<double[]>(rects);
            order.sort(Comparator.comparingDouble(this::off));
            if (steps) {
                order.add(ANYWHERE);
            }
            PlanWholeSides.Choice[] out = new PlanWholeSides.Choice[order.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = new PlanWholeSides.Choice(tick, order.get(i), PlanWholeSides.STAND);
            }
            return out;
        }
    }

    private static final double OVERLAP = 1.0e-3;
    private static final double HAIR = 1.0e-9;

    private final List<double[]>[] apart = lists();
    private final List<double[]>[] together = lists();

    @SuppressWarnings("unchecked")
    private static List<double[]>[] lists() {
        return new List[WindowRollout.MAX_TICKS + 1];
    }

    private static boolean same(List<double[]> was, List<double[]> now) {
        boolean out = was != null && was.size() == now.size();
        for (int i = 0; out && i < now.size(); i++) {
            out = was.get(i) == now.get(i) || Arrays.equals(was.get(i), now.get(i));
        }
        return out;
    }

    List<double[]> joined(int t, List<double[]> rects) {
        if (rects.size() < 2) {
            return rects;
        }
        if (apart[t] != rects && !same(apart[t], rects)) {
            apart[t] = rects;
            together[t] = joined(rects);
        }
        return together[t];
    }

    static List<double[]> joined(List<double[]> rects) {
        double[][] all = rects.toArray(new double[0][]);
        boolean[] apart = new boolean[all.length];
        int count = all.length;
        int fresh = -1;
        for (int i = 0; i < count; i++) {
            boolean settled = apart[i];
            for (int k = settled ? Math.max(fresh, 0) : 0; k < (settled ? fresh + 1 : count); k++) {
                double[] both = k == i ? null : joined(all[i], all[k]);
                if (both != null) {
                    all[i] = both;
                    apart[i] = false;
                    count--;
                    System.arraycopy(all, k + 1, all, k, count - k);
                    System.arraycopy(apart, k + 1, apart, k, count - k);
                    fresh = k < i ? i - 1 : i;
                    i = -1;
                    break;
                }
            }
            if (i >= 0) {
                apart[i] = true;
            }
        }
        return count == rects.size() ? rects : new ArrayList<double[]>(Arrays.asList(all).subList(0, count));
    }

    static double[] joined(double[] a, double[] b) {
        boolean holds = covers(a, b);
        if (holds) {
            return a;
        }
        for (int axis = 0; axis < 4; axis += 2) {
            int across = 2 - axis;
            boolean level = Math.abs(a[across] - b[across]) < HAIR && Math.abs(a[across + 1] - b[across + 1]) < HAIR;
            if (level && Math.min(a[axis + 1], b[axis + 1]) - Math.max(a[axis], b[axis]) > OVERLAP) {
                double[] out = a.clone();
                out[axis] = Math.min(a[axis], b[axis]);
                out[axis + 1] = Math.max(a[axis + 1], b[axis + 1]);
                return out;
            }
        }
        return null;
    }

    private static boolean covers(double[] a, double[] b) {
        return b[0] >= a[0] - HAIR && b[1] <= a[1] + HAIR && b[2] >= a[2] - HAIR && b[3] <= a[3] + HAIR;
    }

    static List<double[]> inside(List<double[]> rects, double[] of) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] r : rects) {
            if (covers(of, r)) {
                out.add(r);
            }
        }
        return out;
    }

    private final Union[] known = new Union[WindowRollout.MAX_TICKS + 1];
    private final Union[] first = new Union[WindowRollout.MAX_TICKS + 1];
    private final boolean[] asked = new boolean[WindowRollout.MAX_TICKS + 1];

    void forget() {
        Arrays.fill(asked, false);
    }

    void keep() {
        for (int t = 0; t < first.length; t++) {
            first[t] = asked[t] ? known[t] : null;
        }
    }

    double[] spread(int t) {
        return first[t] == null || first[t].steps ? null : first[t].hull.get(0).clone();
    }

    void cut(int t, double[] blocks, int count) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] rect : first[t].rects) {
            double[] left = PlanWholeSides.without(rect, blocks, count);
            if (left != null) {
                out.add(left);
            }
        }
        first[t] = new Union(out, false);
    }

    boolean within(int t, double[] span) {
        return first[t] == null || first[t].within(span);
    }

    Union of(int t, List<double[]> rects) {
        return of(t, rects, false);
    }

    Union of(int t, List<double[]> rects, boolean steps) {
        asked[t] = true;
        Union out = known[t];
        if (out == null || !out.same(rects, steps)) {
            out = new Union(rects, steps);
            known[t] = out;
        }
        return out;
    }
}

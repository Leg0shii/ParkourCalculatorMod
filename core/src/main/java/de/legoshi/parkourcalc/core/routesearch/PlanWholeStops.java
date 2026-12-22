package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

final class PlanWholeStops {

    static final class Stop {
        final PlanWholeSides.Choice wall;
        final double[][] along = new double[4][];
        double[] loose;
        double[] tail;
        double[] onward;
        double[] past;
        private final double[][] keys = new double[2][];

        Stop(PlanWholeSides.Choice wall) {
            this.wall = wall;
            int axis = axis();
            keys[axis] = new double[]{wall.side, edge()};
            keys[1 - axis] = new double[]{wall.rect[2 - 2 * axis], wall.rect[3 - 2 * axis]};
        }

        int axis() {
            return wall.side / 2;
        }

        double edge() {
            return wall.rect[wall.side];
        }

        boolean same(Stop other, int axis) {
            return other.wall.tick == wall.tick && other.axis() == axis() && Arrays.equals(keys[axis], other.keys[axis]);
        }
    }

    private static final double[] NOWHERE = new double[0];
    private static final double WIDEST = 256.0;
    private static final int MOST_AROUND = 4 * 1024;

    final List<Stop> all = new ArrayList<Stop>();
    private final double[] hull = new double[4 * (WindowRollout.MAX_TICKS + 1)];
    private final double[][] blocks = new double[WindowRollout.MAX_TICKS + 1][];
    private final double[] found = new double[MOST_AROUND];
    private final double[] span = new double[4];
    private final double[] stood = new double[4];
    double[] limits;
    private final double[][] ends = new double[2][];
    private final double[][] starts = new double[2][];
    private final int[] until = new int[2];
    final double[][] base = new double[2][];
    final double[][] wide = new double[2][];
    final double[][] far = new double[2][];
    private double[] anywhere;

    void begin(int ticks) {
        all.clear();
        for (int k = 0; k < 4 * (ticks + 1); k++) {
            hull[k] = k % 2 == 0 ? Double.MAX_VALUE : -Double.MAX_VALUE;
        }
    }

    static boolean open(double[] along) {
        return along != NOWHERE;
    }

    boolean known(Stop stop, int kind, int first) {
        for (int i = first; i < all.size() && all.get(i).wall.tick == stop.wall.tick; i++) {
            Stop other = all.get(i);
            if (other != stop && other.along[kind] != null && stop.same(other, kind & 1)) {
                stop.along[kind] = other.along[kind];
                return true;
            }
        }
        return false;
    }

    void put(Stop stop, int kind, PlanWholeReach reach, int ticks, boolean open) {
        if (!open) {
            stop.along[kind] = NOWHERE;
            return;
        }
        int axis = kind & 1;
        double[] out = ranges(reach, axis, ticks);
        if (axis == stop.axis()) {
            out[2 * stop.wall.tick] = stop.edge();
            out[2 * stop.wall.tick + 1] = stop.edge();
        }
        stop.along[kind] = out;
    }

    static double[] ranges(PlanWholeReach reach, int axis, int ticks) {
        double[] out = new double[2 * (ticks + 1)];
        for (int t = 1; t <= ticks; t++) {
            out[2 * t] = reach.least[axis][t];
            out[2 * t + 1] = reach.most[axis][t];
        }
        return out;
    }

    void ending(PlanWholeReach reach, PlanWholeChain chain, int axis, int ticks) {
        ends[axis] = new double[2 * (ticks + 1)];
        for (int t = 1; t <= ticks; t++) {
            reach.ending(chain, axis, t, ends[axis]);
        }
        starts[axis] = ranges(reach, axis, ticks);
        until[axis] = reach.passed(axis);
    }

    void unstopped(PlanWholeReach reach, int axis, int ticks) {
        base[axis] = ranges(reach, axis, ticks);
        cover(axis, base[axis], ticks);
    }

    void cover(int axis, double[] along, int ticks) {
        for (int t = 1; t <= ticks; t++) {
            int at = 4 * t + 2 * axis;
            hull[at] = Math.min(hull[at], along[2 * t]);
            hull[at + 1] = Math.max(hull[at + 1], along[2 * t + 1]);
        }
    }

    void unlimited(int ticks) {
        limits = new double[4 * (ticks + 1)];
        for (int k = 0; k < 4 * (ticks + 1); k++) {
            limits[k] = k % 2 == 0 ? -Double.MAX_VALUE : Double.MAX_VALUE;
        }
    }

    List<Stop> open(int axis, int first, int last) {
        List<Stop> out = new ArrayList<Stop>();
        for (int i = first; i < last; i++) {
            if (all.get(i).axis() == axis && all.get(i).loose != null) {
                out.add(all.get(i));
            }
        }
        out.sort(Comparator.comparingDouble(Stop::edge));
        return out;
    }

    static double[] hull(double[][] along, int ticks) {
        double[] out = null;
        for (double[] one : along) {
            if (one == null) {
                continue;
            }
            if (out == null) {
                out = one.clone();
                continue;
            }
            for (int t = 1; t <= ticks; t++) {
                out[2 * t] = Math.min(out[2 * t], one[2 * t]);
                out[2 * t + 1] = Math.max(out[2 * t + 1], one[2 * t + 1]);
            }
        }
        return out;
    }

    static double[][] loose(List<Stop> stops) {
        double[][] out = new double[stops.size()][];
        for (int i = 0; i < out.length; i++) {
            out[i] = stops.get(i).loose;
        }
        return out;
    }

    boolean narrows(PlanWholeSolver.Piece piece, double[] x, double[] z, double slack, boolean[] stale, int ticks) {
        for (int t = 1; t <= piece.plan.ticks && piece.from + t <= ticks; t++) {
            int at = piece.from + t;
            double[] rects = blocks[at];
            if (rects == null) {
                continue;
            }
            span[0] = x[2 * at];
            span[1] = x[2 * at + 1];
            span[2] = z[2 * at];
            span[3] = z[2 * at + 1];
            for (int k = 0; k < rects.length; k += 4) {
                if (rects[k] >= span[1] || rects[k + 1] <= span[0] || rects[k + 2] >= span[3] || rects[k + 3] <= span[2]) {
                    continue;
                }
                int ways = 0;
                int only = 0;
                for (int side = 0; side < 4; side++) {
                    boolean fits = side % 2 == 0 ? span[side] <= rects[k + side] : span[side] >= rects[k + side];
                    ways += fits ? 1 : 0;
                    only = fits ? side : only;
                }
                if (ways == 0) {
                    return false;
                }
                if (ways == 1) {
                    limit(4 * at + (only ^ 1), rects[k + only], only % 2 == 0, only % 2 == 0 ? span[only + 1] : span[only - 1], slack, only / 2, stale);
                }
            }
            System.arraycopy(span, 0, stood, 0, 4);
            if (!piece.sides.stands.within(t, stood)) {
                return false;
            }
            for (int side = 0; side < 4; side++) {
                limit(4 * at + side, stood[side], side % 2 != 0, span[side], slack, side / 2, stale);
            }
        }
        return true;
    }

    private void limit(int at, double to, boolean upper, double now, double slack, int axis, boolean[] stale) {
        limits[at] = upper ? Math.min(limits[at], to) : Math.max(limits[at], to);
        stale[axis] |= upper ? now > to + 2.0 * slack : now < to - 2.0 * slack;
    }

    double[] loosens(Stop stop, PlanWholeChain chain, double boosted, double boost, double slack, int ticks) {
        int axis = stop.axis();
        return loosens(stop, chain, starts[axis], ends[axis], null, boosted, boost, slack, ticks);
    }

    private double[] loosens(Stop stop, PlanWholeChain chain, double[] starts, double[] ends, double[] past, double boosted, double boost, double slack, int ticks) {
        int axis = stop.axis();
        int at = stop.wall.tick;
        double[] carry = axis == 0 ? chain.carryX : chain.carryZ;
        double[] push = axis == 0 ? chain.pushX : chain.pushZ;
        double[] keep = axis == 0 ? chain.keepX : chain.keepZ;
        double[] out = new double[2 * (ticks + 1)];
        for (int t = 1; t < at; t++) {
            out[2 * t] = Math.max(starts[2 * t], limits[4 * t + 2 * axis] - slack);
            out[2 * t + 1] = Math.min(starts[2 * t + 1], limits[4 * t + 2 * axis + 1] + slack);
            if (out[2 * t] > out[2 * t + 1]) {
                return null;
            }
        }
        if (stop.edge() < limits[4 * at + 2 * axis] - slack || stop.edge() > limits[4 * at + 2 * axis + 1] + slack) {
            return null;
        }
        double low = stop.edge();
        double high = stop.edge();
        double slowest = 0.0;
        double fastest = 0.0;
        boolean fresh = false;
        out[2 * at] = low;
        out[2 * at + 1] = high;
        for (int j = at; j < ticks; j++) {
            int t = j + 1;
            fresh |= keep[j] == 0.0;
            if (fresh) {
                boolean known = t <= until[axis];
                low = known ? starts[2 * t] : -Double.MAX_VALUE;
                high = known ? starts[2 * t + 1] : Double.MAX_VALUE;
            } else {
                double r = push[j] * (chain.radius[j] - (j == at && chain.radius[j] > boosted ? boost : 0.0) + slack);
                slowest = carry[j] * slowest - r;
                fastest = carry[j] * fastest + r;
                if (chain.slides[j]) {
                    slowest = Math.max(slowest, -PlanWholeChain.SLIDE);
                    fastest = Math.min(fastest, PlanWholeChain.SLIDE);
                }
                low += slowest;
                high += fastest;
            }
            if (past != null) {
                past[2 * t] = low;
                past[2 * t + 1] = high;
            }
            low = Math.max(low, Math.max(ends[2 * t], limits[4 * t + 2 * axis] - slack));
            high = Math.min(high, Math.min(ends[2 * t + 1], limits[4 * t + 2 * axis + 1] + slack));
            if (low > high && past != null) {
                for (int k = 2 * t; k < 2 * (ticks + 1); k++) {
                    out[k] = k % 2 == 0 ? Double.MAX_VALUE : -Double.MAX_VALUE;
                    past[k] = k < 2 * t + 2 ? past[k] : out[k];
                }
                return out;
            }
            if (low > high) {
                return null;
            }
            out[2 * t] = low;
            out[2 * t + 1] = high;
        }
        return out;
    }

    void gather(PlanWholeSolver.Piece piece, int ticks) {
        for (int t = 1; t <= piece.plan.ticks && piece.from + t <= ticks; t++) {
            int at = piece.from + t;
            System.arraycopy(hull, 4 * at, span, 0, 4);
            boolean asked = piece.sides.asked[t] && span[0] <= span[1] && span[2] <= span[3] && Math.max(span[1] - span[0], span[3] - span[2]) < WIDEST;
            blocks[at] = asked ? Arrays.copyOf(found, 4 * piece.rows.within(piece.plan.plan, t, span, found)) : null;
        }
    }

    static boolean meets(Stop x, Stop z, double[] along, boolean first, double slack) {
        double[] over = z.wall.rect;
        double[] beside = x.wall.rect;
        int before = x.wall.tick - 1;
        return x.edge() >= over[0] - slack && x.edge() <= over[1] + slack
                && (first || along[2 * before] <= beside[3] + slack && along[2 * before + 1] >= beside[2] - slack);
    }

    void widen(PlanWholeReach reach, PlanWholeChain chain, int ticks) {
        begin(ticks);
        limits = new double[4 * (ticks + 1)];
        for (int axis = 0; axis < 2; axis++) {
            wide[axis] = starts[axis].clone();
            far[axis] = starts[axis].clone();
            wide[axis][0] = axis == 0 ? chain.freeX[0] : chain.freeZ[0];
            wide[axis][1] = wide[axis][0];
            for (int t = 1; t <= ticks; t++) {
                limits[4 * t + 2 * axis] = reach.low[axis][t];
                limits[4 * t + 2 * axis + 1] = reach.high[axis][t];
                if (t > until[axis] + 1) {
                    far[axis][2 * t] = Double.MAX_VALUE;
                    far[axis][2 * t + 1] = -Double.MAX_VALUE;
                }
                if (t > until[axis]) {
                    wide[axis][2 * t] = Double.MAX_VALUE;
                    wide[axis][2 * t + 1] = -Double.MAX_VALUE;
                }
            }
        }
    }

    void follow(Stop stop, PlanWholeChain chain, double boosted, double boost, double slack, int ticks) {
        int axis = stop.axis();
        int at = stop.wall.tick;
        stop.tail = loosens(stop, chain, wide[axis], ends[axis], null, boosted, boost, slack, ticks);
        if (at - 1 > until[axis]) {
            return;
        }
        stop.loose = loosens(stop, chain, starts[axis], ends[axis], null, boosted, boost, slack, ticks);
        if (anywhere == null || anywhere.length < 2 * (ticks + 1)) {
            anywhere = new double[2 * (WindowRollout.MAX_TICKS + 1)];
            for (int k = 0; k < anywhere.length; k++) {
                anywhere[k] = k % 2 == 0 ? -Double.MAX_VALUE : Double.MAX_VALUE;
            }
        }
        stop.past = new double[2 * (ticks + 1)];
        stop.onward = new double[2 * (ticks + 1)];
        double[] onward = loosens(stop, chain, starts[axis], anywhere, stop.past, boosted, boost, slack, ticks);
        if (onward == null) {
            stop.onward = null;
            return;
        }
        stop.onward = onward;
        for (int t = at; t <= ticks; t++) {
            wide[axis][2 * t] = Math.min(wide[axis][2 * t], onward[2 * t]);
            wide[axis][2 * t + 1] = Math.max(wide[axis][2 * t + 1], onward[2 * t + 1]);
            if (t > at) {
                far[axis][2 * t] = Math.min(far[axis][2 * t], stop.past[2 * t]);
                far[axis][2 * t + 1] = Math.max(far[axis][2 * t + 1], stop.past[2 * t + 1]);
            }
        }
    }

    double[] joined(Stop first, Stop then, double slack, int ticks) {
        int at = then.wall.tick;
        boolean lower = then.wall.side % 2 == 0;
        double edge = then.edge();
        if (lower ? first.onward[2 * at - 2] > edge + slack || first.past[2 * at + 1] < edge - slack : first.onward[2 * at - 1] < edge - slack || first.past[2 * at] > edge + slack) {
            return null;
        }
        double[] out = Arrays.copyOf(first.onward, 2 * (ticks + 1));
        System.arraycopy(then.tail, 2 * at, out, 2 * at, 2 * (ticks + 1 - at));
        return out;
    }

    static boolean passes(Stop stop, double[] across, double slack) {
        int before = stop.wall.tick - (stop.axis() == 0 ? 1 : 0);
        int at = 2 - 2 * stop.axis();
        return before == 0 || across[2 * before] <= stop.wall.rect[at + 1] + slack && across[2 * before + 1] >= stop.wall.rect[at] - slack;
    }

    boolean clears(PlanWholeSolver.Piece piece, double[] x, double[] z, int ticks) {
        for (int t = 1; t <= piece.plan.ticks && piece.from + t <= ticks; t++) {
            int at = piece.from + t;
            double[] rects = blocks[at];
            if (rects == null) {
                continue;
            }
            double west = x[2 * at];
            double east = x[2 * at + 1];
            double north = z[2 * at];
            double south = z[2 * at + 1];
            for (int k = 0; k < rects.length; k += 4) {
                if (west > rects[k] && east < rects[k + 1] && north > rects[k + 2] && south < rects[k + 3]) {
                    return false;
                }
            }
            span[0] = west;
            span[1] = east;
            span[2] = north;
            span[3] = south;
            if (!piece.sides.stands.within(t, span)) {
                return false;
            }
        }
        return true;
    }
}

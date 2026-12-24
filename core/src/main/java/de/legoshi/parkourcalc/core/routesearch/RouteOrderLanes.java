package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

final class RouteOrderLanes {

    static final double FAR = 1.0e8;
    private static final double SWITCH = 1.0e-7;
    private static final double THIN = 4.0e-3;
    private static final int MOST = 48;

    private final double[][][] lanes;
    private final double[][] costs;
    private final int[][] from;
    final int[] chosen;
    private final long[] banned;
    final double[] lowX;
    final double[] highX;
    final double[] lowZ;
    final double[] highZ;
    private double[][] walls = new double[32][];
    private int count;
    private double[][] out = new double[MOST][];
    private double[] left = new double[33];
    private double[] right = new double[33];
    private double[][] across = new double[32][];

    RouteOrderLanes(int most) {
        lanes = new double[most + 2][][];
        costs = new double[most + 2][MOST];
        from = new int[most + 2][MOST];
        chosen = new int[most + 2];
        banned = new long[most + 2];
        lowX = new double[most + 2];
        highX = new double[most + 2];
        lowZ = new double[most + 2];
        highZ = new double[most + 2];
    }

    void begin(int n) {
        Arrays.fill(lanes, 0, n + 1, null);
        Arrays.fill(banned, 0, n + 1, 0L);
    }

    void allow(int n) {
        Arrays.fill(banned, 0, n + 1, 0L);
    }

    void ban(int t) {
        banned[t] |= 1L << chosen[t];
    }

    double[] lane(int t) {
        return lanes[t] == null || chosen[t] < 0 ? null : lanes[t][chosen[t]];
    }

    int lanes(int t) {
        return lanes[t] == null ? 0 : lanes[t].length;
    }

    private static final int KNOWN = 20000;
    private final HashMap<Place, double[][]> known = new HashMap<Place, double[][]>();
    private Place asked;

    boolean asks(int t, int tick, double feet, double head, double clear, double inside, boolean slips, List<double[]> stands) {
        double[] own = new double[8 + (stands == null ? 0 : 4 * stands.size())];
        own[0] = lowX[t];
        own[1] = highX[t];
        own[2] = lowZ[t];
        own[3] = highZ[t];
        own[4] = feet;
        own[5] = head;
        own[6] = 2.0 * tick + (slips ? 1.0 : 0.0);
        own[7] = stands == null ? clear : clear + 16.0 + inside;
        for (int i = 8; i < own.length; i++) {
            own[i] = stands.get(i - 8 >> 2)[i & 3];
        }
        asked = new Place(own);
        double[][] all = known.get(asked);
        if (all == null) {
            return true;
        }
        lanes[t] = all == FREE ? null : all;
        return false;
    }

    boolean keeps(int t, boolean opens) {
        if (known.size() >= KNOWN) {
            known.clear();
        }
        known.put(asked, lanes[t] == null ? FREE : lanes[t]);
        return opens;
    }

    boolean opens(int t) {
        return lanes[t] == null || lanes[t].length > 0;
    }

    private static final double[][] FREE = {};

    private static final class Place {
        private final double[] own;
        private final int hash;

        private Place(double[] own) {
            this.own = own;
            long all = 17L;
            for (double each : own) {
                all = 31L * all + Double.doubleToLongBits(each);
            }
            all *= 0x9E3779B97F4A7C15L;
            hash = (int) (all >>> 32);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Place && hash == ((Place) o).hash && Arrays.equals(own, ((Place) o).own);
        }
    }

    void walls() {
        count = 0;
    }

    void wall(double[] b, int t) {
        if (b[1] <= lowX[t] || b[0] >= highX[t] || b[3] <= lowZ[t] || b[2] >= highZ[t]) {
            return;
        }
        for (int i = 0; i < count; i++) {
            double[] o = walls[i];
            if (o[0] <= b[0] && o[1] >= b[1] && o[2] <= b[2] && o[3] >= b[3]) {
                return;
            }
        }
        if (count == walls.length) {
            walls = Arrays.copyOf(walls, 2 * count);
            left = new double[2 * count + 1];
            right = new double[2 * count + 1];
            across = new double[2 * count][];
        }
        walls[count++] = b;
    }

    private static int side(double[] sides, int count, double at) {
        for (int i = 1; i < count; i++) {
            if (sides[i] == at) {
                return count;
            }
        }
        sides[count] = at;
        return count + 1;
    }

    boolean cut(int t, double clear, List<double[]> stands, double inside) {
        int found = 0;
        if (count == 0 && stands == null) {
            lanes[t] = null;
            return true;
        }
        left[0] = lowX[t];
        right[0] = highX[t];
        int lefts = 1;
        int rights = 1;
        for (int i = 0; i < count; i++) {
            lefts = side(left, lefts, walls[i][1]);
            rights = side(right, rights, walls[i][0]);
        }
        for (int i = 0; i < lefts; i++) {
            for (int j = 0; j < rights; j++) {
                double x0 = left[i];
                double x1 = right[j];
                if (x1 - x0 < -THIN || x0 < lowX[t] || x1 > highX[t]) {
                    continue;
                }
                int between = 0;
                for (int k = 0; k < count; k++) {
                    if (walls[k][0] < x1 && walls[k][1] > x0) {
                        across[between++] = walls[k];
                    }
                }
                double z0 = lowZ[t];
                boolean starts = i == 0;
                boolean ends = j == 0;
                while (z0 <= highZ[t]) {
                    double z1 = highZ[t];
                    double beyond = z1 + 1.0;
                    boolean moved = true;
                    while (moved) {
                        moved = false;
                        for (int k = 0; k < between; k++) {
                            double[] b = across[k];
                            if (b[2] < z0 + THIN && b[3] > z0) {
                                z0 = b[3];
                                moved = true;
                            }
                        }
                    }
                    if (z0 > highZ[t]) {
                        break;
                    }
                    for (int k = 0; k < between; k++) {
                        double[] b = across[k];
                        if (b[2] >= z0 && b[2] < z1) {
                            z1 = b[2];
                            beyond = b[3];
                        }
                    }
                    for (int k = 0; k < count; k++) {
                        double[] b = walls[k];
                        starts |= b[1] == x0 && b[2] < z1 && b[3] > z0;
                        ends |= b[0] == x1 && b[2] < z1 && b[3] > z0;
                    }
                    if (starts && ends) {
                        found = add(found, t, x0, x1, z0, z1, clear, stands, inside);
                    }
                    starts = i == 0;
                    ends = j == 0;
                    z0 = beyond;
                }
            }
        }
        lanes[t] = Arrays.copyOf(out, found);
        return found > 0;
    }

    private int add(int found, int t, double x0, double x1, double z0, double z1, double clear, List<double[]> stands, double inside) {
        double[] free = {x0 <= lowX[t] ? -FAR : x0 + clear, x1 >= highX[t] ? FAR : x1 - clear, z0 <= lowZ[t] ? -FAR : z0 + clear, z1 >= highZ[t] ? FAR : z1 - clear};
        if (stands == null) {
            return put(found, wide(free, free));
        }
        for (double[] r : stands) {
            if (r[1] > lowX[t] && r[0] < highX[t] && r[3] > lowZ[t] && r[2] < highZ[t]) {
                if (CORNERS && (Math.max(free[0], r[0] + inside) > Math.min(free[1], r[1] - inside) || Math.max(free[2], r[2] + inside) > Math.min(free[3], r[3] - inside))) {
                    continue;
                }
                found = put(found, wide(new double[]{Math.max(free[0], r[0] + inside), Math.min(free[1], r[1] - inside), Math.max(free[2], r[2] + inside), Math.min(free[3], r[3] - inside)}, free));
            }
        }
        return found;
    }

    private static double[] wide(double[] r, double[] free) {
        return new double[]{r[0], r[1], r[2], r[3], free[0], free[1], free[2], free[3]};
    }

    private static boolean within(double[] r, double[] o) {
        for (int i = 0; i < (CORNERS ? 8 : 4); i += 2) {
            if (o[i] > r[i] || o[i + 1] < r[i + 1]) {
                return false;
            }
        }
        return true;
    }

    private int put(int found, double[] r) {
        for (int axis = 0; axis < 4; axis += 2) {
            if (r[axis] > r[axis + 1]) {
                if (r[axis] > r[axis + 1] + THIN) {
                    return found;
                }
                double middle = 0.5 * (r[axis] + r[axis + 1]);
                r[axis] = middle;
                r[axis + 1] = middle;
            }
        }
        int kept = 0;
        for (int i = 0; i < found; i++) {
            double[] o = out[i];
            if (within(r, o)) {
                return found;
            }
            if (!within(o, r)) {
                out[kept++] = o;
            }
        }
        if (kept < MOST) {
            out[kept++] = r;
        }
        return kept;
    }

    private static double off(double at, double low, double high) {
        return at < low ? low - at : at > high ? at - high : 0.0;
    }

    double choose(int first, int n, double[] x, double[] z) {
        int last = -1;
        for (int t = first; t <= n; t++) {
            double[][] now = lanes[t];
            if (now == null) {
                continue;
            }
            boolean follows = last == t - 1 && last >= first;
            double least = 0.0;
            int cheapest = -1;
            if (last >= 0 && !follows) {
                least = Double.POSITIVE_INFINITY;
                for (int i = 0; i < lanes[last].length; i++) {
                    if (costs[last][i] < least) {
                        least = costs[last][i];
                        cheapest = i;
                    }
                }
            }
            for (int i = 0; i < now.length; i++) {
                double[] r = now[i];
                double best = least;
                int by = cheapest;
                if (follows) {
                    best = Double.POSITIVE_INFINITY;
                    double[][] was = lanes[t - 1];
                    for (int j = 0; j < was.length; j++) {
                        double cost = costs[t - 1][j];
                        if (cost >= best) {
                            continue;
                        }
                        cost += passes(was[j], r, x[t - 1], x[t], z[t - 1]);
                        if (cost < best) {
                            best = cost;
                            by = j;
                        }
                    }
                }
                double offX = off(x[t], r[0], r[1]);
                double offZ = off(z[t], r[2], r[3]);
                costs[t][i] = (banned[t] >> i & 1L) != 0L ? Double.POSITIVE_INFINITY : best + offX * offX + offZ * offZ;
                from[t][i] = by;
            }
            last = t;
        }
        Arrays.fill(chosen, 0, n + 1, -1);
        if (last < 0) {
            return 0.0;
        }
        int at = -1;
        double least = Double.POSITIVE_INFINITY;
        for (int i = 0; i < lanes[last].length; i++) {
            if (costs[last][i] < least) {
                least = costs[last][i];
                at = i;
            }
        }
        for (int t = last; t >= first && at >= 0; t--) {
            if (lanes[t] == null) {
                continue;
            }
            chosen[t] = at;
            at = from[t][at];
        }
        return least;
    }

    static final boolean CORNERS = !"false".equals(System.getProperty("pkc.order.setsCorners"));

    private static double passes(double[] was, double[] r, double before, double x, double z) {
        if (was[0] == r[0] && was[1] == r[1] && was[2] == r[2] && was[3] == r[3]) {
            return 0.0;
        }
        if (CORNERS) {
            double late = late(was, r, x);
            double soon = soon(was, r, before);
            if (Math.max(was[2], r[6]) > Math.min(was[3], r[7]) || late == Double.POSITIVE_INFINITY && soon == Double.POSITIVE_INFINITY) {
                return Double.POSITIVE_INFINITY;
            }
            double side = off(z, r[6], r[7]);
            return Math.min(late * late, soon * soon) + side * side + SWITCH;
        }
        double alongX = Double.POSITIVE_INFINITY;
        double alongZ = Double.POSITIVE_INFINITY;
        if (Math.max(was[0], r[0]) <= Math.min(was[1], r[1])) {
            double off = off(x, was[0], was[1]);
            alongX = off * off;
        }
        if (Math.max(was[2], r[2]) <= Math.min(was[3], r[3])) {
            double off = off(z, r[2], r[3]);
            alongZ = off * off;
        }
        return Math.min(alongX, alongZ) + SWITCH;
    }

    boolean crossesByX(int t, double[] x, double[] z) {
        double[] was = lane(t - 1);
        double[] r = lane(t);
        if (Math.max(was[0], r[0]) > Math.min(was[1], r[1])) {
            return false;
        }
        if (Math.max(was[2], r[2]) > Math.min(was[3], r[3])) {
            return true;
        }
        return off(x[t], was[0], was[1]) <= off(z[t - 1], r[2], r[3]);
    }

    private static double late(double[] was, double[] r, double x) {
        return Math.max(was[4], r[0]) > Math.min(was[5], r[1]) ? Double.POSITIVE_INFINITY : off(x, was[4], was[5]);
    }

    private static double soon(double[] was, double[] r, double before) {
        return Math.max(was[0], r[4]) > Math.min(was[1], r[5]) ? Double.POSITIVE_INFINITY : off(before, r[4], r[5]);
    }

    boolean late(int t, double[] x) {
        double[] was = lane(t - 1);
        double[] r = lane(t);
        return late(was, r, x[t]) <= soon(was, r, x[t - 1]);
    }

    long mark(int n) {
        long out = 7L;
        for (int t = 0; t <= n; t++) {
            double[] r = lane(t);
            for (int i = 0; r != null && i < 4; i++) {
                out = out * 0x9E3779B97F4A7C15L + Double.doubleToRawLongBits(r[i]);
            }
            out = out * 31L + 1L;
        }
        return out;
    }
}

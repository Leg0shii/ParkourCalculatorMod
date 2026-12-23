package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

final class RouteJointLift {

    private static final double KEEP = Double.parseDouble(System.getProperty("pkc.route.jointKeep", "0.3"));
    private static final int MOST_WAYS = Integer.getInteger("pkc.route.jointWays", 40);
    private static final int NEXT = 2;
    private static final double NEAR = 1.0e-2;
    private static final int AGAIN = Integer.getInteger("pkc.route.jointAgain", 3);
    private static final double SHARE = 0.2;
    private static final double MOST_SHARE = 1.1;

    private final RouteJointPool pool;
    private long tried;
    private long nanos;
    private long blocks;
    private long lost;
    private long again;
    private long opened;
    private long nearer;
    static final RouteJointCut OPENED = new RouteJointCut(new int[0][], new double[0][][]);
    private long lifted;
    private double part;

    RouteJointLift(RouteJointPool pool) {
        this.pool = pool;
    }

    RouteJointCut of(RouteJointPool.Row row, int a, int b, RouteJointPlan plan) {
        long began = System.nanoTime();
        long[] asked = new long[1];
        double[] shares = new double[2];
        RouteJointCut out = null;
        RouteJointPlan now = plan;
        for (int k = 0; k < AGAIN && out == null && now != null; k++) {
            RouteJointPlan[] parts = new RouteJointPlan[b - a + 2];
            out = of(row, a, b, now, asked, shares, parts);
            if (out != null || shares[0] > SHARE * now.cost) {
                break;
            }
            RouteJointPlan next = pool.joined(row, a, b, now, parts);
            synchronized (this) {
                again++;
                nearer += next != null && next.cost < 0.9 * now.cost ? 1 : 0;
            }
            if (next != null && next.cost < RouteJointPool.CLEAN) {
                out = OPENED;
            }
            now = next != null && next.cost < 0.9 * now.cost ? next : null;
        }
        synchronized (this) {
            tried++;
            blocks += asked[0];
            nanos += System.nanoTime() - began;
            lost += out == null ? 1 : 0;
            opened += out == OPENED ? 1 : 0;
            lifted += out == null || out == OPENED ? 0 : 1;
            part += Math.log(Math.max(1.0e-3, shares[0] / Math.max(1.0e-300, shares[1])));
        }
        return out;
    }

    private RouteJointCut of(RouteJointPool.Row row, int a, int b, RouteJointPlan plan, long[] asked, double[] shares, RouteJointPlan[] parts) {
        int slots = b - a + 2;
        int from = Math.max(0, a - 1);
        double[][] prices = new double[slots + 1][];
        for (int s = 1; s < slots; s++) {
            prices[s] = plan.prices(plan.stayStart(a + s - 1 - from));
        }
        shares[1] = plan.cost;
        double[] most = new double[slots];
        double[][] mine = new double[slots][];
        double sum = 0.0;
        for (int s = 0; s < slots; s++) {
            mine[s] = new double[s == 0 ? 1 : row.counts[a + s - 1]];
            int c = mine[s].length;
            mine[s][c - 1] = block(row, a, s, row.legs[a + s], c, prices, plan, asked, parts);
            most[s] = mine[s][c - 1];
            sum += most[s];
        }
        shares[0] = sum;
        if (!(sum > RouteJointPool.CLEAN && sum > SHARE * plan.cost && sum < MOST_SHARE * plan.cost)) {
            return null;
        }
        for (int s = 0; s < slots; s++) {
            for (int c = mine[s].length - 1; c > 0; c--) {
                mine[s][c - 1] = block(row, a, s, row.legs[a + s], c, prices, plan, asked);
                most[s] = Math.max(most[s], mine[s][c - 1]);
            }
        }
        double all = -KEEP * sum;
        for (double m : most) {
            all += m;
        }
        int[][] legs = new int[slots][];
        double[][][] value = new double[slots][][];
        for (int s = 0; s < slots; s++) {
            List<RouteJointPool.Leg> in = new ArrayList<RouteJointPool.Leg>();
            List<double[]> found = new ArrayList<double[]>();
            RouteJointPool.Leg own = row.legs[a + s];
            for (RouteJointPool.Leg leg : own.from.out) {
                if (leg.to != own.to || leg != own && in.size() >= MOST_WAYS) {
                    continue;
                }
                int highest = s == 0 ? 1 : own.from.highest;
                double[] v = new double[highest];
                int size = 0;
                while (size < highest) {
                    v[size] = leg == own && size < mine[s].length ? mine[s][size] : block(row, a, s, leg, size + 1, prices, plan, asked);
                    v[size] = size > 0 && !(leg == own && size < mine[s].length) ? Math.min(v[size - 1], v[size]) : v[size];
                    double before = most[s];
                    most[s] = Math.max(most[s], v[size]);
                    all += most[s] - before;
                    boolean over = v[size] <= RouteJointCut.OUT || v[size] + all - most[s] <= 0.0;
                    if (over && !(leg == own && size + 1 < mine[s].length)) {
                        break;
                    }
                    size++;
                }
                if (size > 0) {
                    in.add(leg);
                    found.add(Arrays.copyOf(v, size));
                }
            }
            legs[s] = new int[in.size()];
            value[s] = found.toArray(new double[0][]);
            for (int i = 0; i < legs[s].length; i++) {
                legs[s][i] = in.get(i).id;
            }
        }
        for (double[] v : value[0]) {
            v[0] -= KEEP * sum;
        }
        RouteJointCut out = new RouteJointCut(legs, value);
        out.prices = prices;
        if (Boolean.getBoolean("pkc.joint.debug") && tried < 60) {
            System.out.println("LIFT " + pool.exact() + " " + plan.cost + " sum " + sum + " " + Arrays.toString(Arrays.copyOfRange(row.counts, a, b + 1)) + " " + row + out);
        }
        return out;
    }

    private double block(RouteJointPool.Row row, int a, int slot, RouteJointPool.Leg leg, int count, double[][] prices, RouteJointPlan plan, long[] asked) {
        return block(row, a, slot, leg, count, prices, plan, asked, null);
    }

    private double block(RouteJointPool.Row row, int a, int slot, RouteJointPool.Leg leg, int count, double[][] prices, RouteJointPlan plan, long[] asked, RouteJointPlan[] parts) {
        double[] least = {Double.MAX_VALUE};
        boolean settled = false;
        int tries = leg != row.legs[a + slot] ? 1 : plan.banned.isEmpty() ? 2 : 3;
        for (int k = 0; k < tries; k++) {
            settled |= block(row, a, slot, leg, count, prices, plan, asked, k, least, parts) > RouteJointCut.OUT;
        }
        return settled ? least[0] : RouteJointCut.OUT;
    }

    private double block(RouteJointPool.Row row, int a, int slot, RouteJointPool.Leg leg, int count, double[][] prices, RouteJointPlan plan, long[] asked, int start, double[] least, RouteJointPlan[] parts) {
        asked[0]++;
        int at = a + slot;
        RouteJointPool.Leg before = at > 0 ? row.legs[at - 1] : null;
        RouteJointPool.Leg after = at + 1 < row.legs.length ? row.legs[at + 1] : null;
        int stay = slot == 0 && at > 0 ? row.counts[at - 1] : count;
        RouteJointPool.Leg[] legs = before == null ? after == null ? new RouteJointPool.Leg[]{leg} : new RouteJointPool.Leg[]{leg, after}
                : after == null ? new RouteJointPool.Leg[]{before, leg} : new RouteJointPool.Leg[]{before, leg, after};
        int[] counts = before == null ? after == null ? new int[0] : new int[]{NEXT} : after == null ? new int[]{stay} : new int[]{stay, NEXT};
        if (after != null && leg.to.springs) {
            counts[counts.length - 1] = 1;
        }
        RouteJointPlan p = pool.plan(new RouteJointPool.Row(legs, counts), 0);
        if (slot == 0) {
            p.window(at > 0 ? 1 : 0, at > 0 ? 0 : -1);
        } else if (!p.block(after == null ? p.n : p.stayStart(1))) {
            return RouteJointCut.OUT;
        }
        if (start > 0) {
            int from = Math.max(0, a - 1);
            int starts = slot == 0 ? plan.first + (plan.loose ? 2 : 0) : plan.stayStart(at - 1 - from);
            p.seed(plan, starts, slot == prices.length - 2 ? plan.n : plan.stayStart(at - from), start > 1);
        }
        double out = p.tilt(prices[slot], prices[slot + 1], pool.exact(), NEAR * plan.cost);
        if (parts != null && p.cost < least[0]) {
            parts[slot] = p;
        }
        least[0] = Math.min(least[0], p.cost);
        if (Boolean.getBoolean("pkc.joint.debug") && tried < 60) {
            System.out.println(String.format(Locale.ROOT, "BLOCK %d of %d own %b start %d c %d first %d n %d passes %d value %.3e cost %.3e left %.1e lost %s of %.1e", slot, prices.length - 1, leg == row.legs[at], start, count, p.first, p.n, p.passes, out, p.cost, p.chain.left, p.lost(), plan.cost));
        }
        return out;
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "%d widened (%d not, %d of %d solved again nearer, %d opened) in %.1f s, %d blocks, mean share %.2f", lifted, lost, nearer, again, opened, nanos / 1.0e9, blocks, Math.exp(part / Math.max(1, tried)));
    }
}

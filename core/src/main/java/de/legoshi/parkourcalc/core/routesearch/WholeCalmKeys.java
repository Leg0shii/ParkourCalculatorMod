package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.Far;

import java.util.Arrays;

final class WholeCalmKeys {

    private static final int SETS = PlanCalmModel.STILL;
    private static final double[] SLACK = Boolean.getBoolean("lc.zero") ? new double[]{0.0} : new double[]{-15.0, -6.0, 0.0, 6.0, 15.0};
    private static final double FREE_STEP = 15.0;
    private static final int MOST = 2 * SETS * SLACK.length + 2 * SETS + 1;
    private static final double NONE = Double.MAX_VALUE;

    static final class Taste {
        double strict = 0.02;
        double weak = Double.parseDouble(System.getProperty("lc.weak", "20"));
        double reverse = 1.0;
        double change = 0.03;
        double most = 60.0;
        int ways = Integer.getInteger("lc.ways", 14);
        boolean lets = true;
        boolean stays;
        boolean eased;
        PlanCalmModel.Path base;
        double[] noise;
    }

    private final PlanCalmModel model;
    private final int n;
    private final double from;
    private final double came;
    private final double[][] at;
    private final double[][] price;
    private final int[][] sets;
    private final int[] size;
    private final byte[][] back;
    private double[] worth = new double[0];
    private double[] turn = new double[0];
    private double[] worthNext = new double[0];
    private double[] turnNext = new double[0];
    private final double[] v = new double[2];
    private final boolean[] hops;
    private final boolean[] flick;
    private final double[][] band;
    private final double[] moved;

    WholeCalmKeys(PlanCalmModel model, double from, double came) {
        this.model = model;
        this.from = from;
        this.came = came;
        n = model.n;
        int most = MOST;
        hops = new boolean[n + 2];
        flick = new boolean[n + 2];
        band = new double[4][n];
        moved = new double[n];
        at = new double[n][most];
        price = new double[n][most];
        sets = new int[n][most];
        size = new int[n];
        back = new byte[n][];
    }

    void choose(double[] yaw, int[] set, PlanCalmModel.Path path, int open, int shut, Taste taste) {
        RunGroup.check();
        flicks(path.place);
        for (int t = open; t < shut; t++) {
            options(t, yaw, set, path, taste);
            cheapest(t, taste.ways);
        }
        chain(yaw, set, open, shut, taste);
    }

    private void options(int t, double[] yaw, int[] set, PlanCalmModel.Path path, Taste taste) {
        boolean fast = t == 0 ? model.sprintsAtStart : (PlanCalmModel.SETS[set[t - 1]] & PlanCalmModel.W) != 0;
        double length = Far.of(path.thrust[0][t], path.thrust[1][t]);
        double goes = RouteStyle.heading(path.place, t);
        int count = 0;
        model.thrust(t, 0.0, 1, true, v);
        double unit = Far.of(v[0], v[1]);
        if (length == 0.0 && unit == 0.0) {
            for (double add = 0.0; add < 360.0; add += FREE_STEP) {
                at[t][count] = yaw[t] + add;
                price[t][count] = away(at[t][count], goes);
                sets[t][count++] = set[t];
            }
            size[t] = count;
            return;
        }
        if (taste.stays) {
            model.thrust(t, yaw[t], set[t], fast, v);
            double x = (v[0] - path.thrust[0][t]) / unit;
            double z = (v[1] - path.thrust[1][t]) / unit;
            at[t][count] = yaw[t];
            price[t][count] = taste.weak * (x * x + z * z) + away(yaw[t], goes);
            sets[t][count++] = set[t];
        }
        if (taste.eased) {
            for (int s = 0; s <= SETS; s++) {
                model.thrust(t, yaw[t], s, fast, v);
                double x = (v[0] - path.thrust[0][t]) / unit;
                double z = (v[1] - path.thrust[1][t]) / unit;
                at[t][count] = yaw[t];
                price[t][count] = taste.weak * (x * x + z * z) + away(yaw[t], goes);
                sets[t][count++] = s;
            }
        }
        if (taste.base != null) {
            double[][] thrust = taste.base.thrust;
            double headed = Angles.deg(Math.atan2(-thrust[0][t], thrust[1][t]));
            for (int s = 0; s < SETS && Far.of(thrust[0][t], thrust[1][t]) > 0.0; s++) {
                model.thrust(t, 0.0, s, fast, v);
                double facing = headed - Angles.deg(Math.atan2(-v[0], v[1]));
                model.thrust(t, facing, s, fast, v);
                double x = (v[0] - path.thrust[0][t]) / unit;
                double z = (v[1] - path.thrust[1][t]) / unit;
                at[t][count] = facing;
                price[t][count] = taste.weak * (x * x + z * z) + away(facing, goes);
                sets[t][count++] = s;
            }
        }
        double heads = Angles.deg(Math.atan2(-path.thrust[0][t], path.thrust[1][t]));
        for (int s = 0; s < SETS; s++) {
            model.thrust(t, 0.0, s, fast, v);
            double own = Far.of(v[0], v[1]);
            double side = Angles.deg(Math.atan2(-v[0], v[1]));
            double cost = taste.noise == null ? 0.0 : taste.noise[t * SETS + s];
            for (double off : SLACK) {
                at[t][count] = heads - side + off;
                price[t][count] = cost + taste.weak * apart(own, length, off, unit) + away(at[t][count], goes);
                sets[t][count++] = s;
                if (off == 0.0 && taste.lets) {
                    at[t][count] = heads - side;
                    price[t][count] = taste.weak * length * length / (unit * unit) + away(at[t][count], goes);
                    sets[t][count++] = PlanCalmModel.STILL;
                }
            }
        }
        for (int j = 0; j < count; j++) {
            price[t][j] += lets(t, j, fast) ? 0.0 : 50.0;
        }
        size[t] = count;
    }

    private boolean lets(int t, int j, boolean fast) {
        if (t == 0) {
            return true;
        }
        boolean known = false;
        for (int i = 0; i < 2; i++) {
            if (model.hit[i][t] != 0 && model.hit[i][t - 1] != 0) {
                if (!known) {
                    model.thrust(t, at[t][j], sets[t][j], fast, v);
                    known = true;
                }
                if (v[i] * model.hit[i][t] < 3.0e-4) {
                    return false;
                }
            }
        }
        return true;
    }

    private static double apart(double own, double length, double off, double unit) {
        double along = own - length;
        double turned = 2.0 * StrictMath.sin(0.5 * Angles.rad(off));
        return (along * along + own * length * turned * turned) / (unit * unit);
    }

    private static double away(double yaw, double goes) {
        double off = PlanCalm.wrap(yaw - goes);
        return Double.isNaN(off) ? 0.0 : 0.001 * Math.abs(off) + 0.02 * Math.max(0.0, Math.abs(off) - 50.0);
    }

    private void cheapest(int t, int most) {
        int count = size[t];
        if (count <= most) {
            return;
        }
        double[] sorted = Arrays.copyOf(price[t], count);
        Arrays.sort(sorted);
        double bar = sorted[most - 1];
        int kept = 0;
        for (int i = 0; i < count && kept < most; i++) {
            if (price[t][i] <= bar) {
                at[t][kept] = at[t][i];
                price[t][kept] = price[t][i];
                sets[t][kept++] = sets[t][i];
            }
        }
        size[t] = kept;
    }

    private static double turned(double d, Taste taste) {
        double a = Math.abs(d);
        return RouteStyle.SQUARE * d * d + RouteStyle.TRAVEL * a + RouteStyle.HEAVY_WORTH * Math.max(0.0, a - RouteStyle.HEAVY) + 0.33 * Math.max(0.0, a - taste.most);
    }

    private double eased(int t, double was, double d, Taste taste) {
        double size = Math.abs(d);
        double before = Math.abs(was);
        if (hops[t] && size >= 30.0 && before <= 15.0) {
            return 0.0;
        }
        if (t > 0 && hops[t - 1] && before >= 30.0) {
            if (was * d < 0.0 && size >= 30.0 && Math.max(size, before) <= 54.0 && Math.abs(was + d) <= 12.0) {
                return 0.4 + 0.12 * Math.max(0.0, 43.0 - Math.min(size, before)) + 0.05 * Math.abs(was + d) - turned(was, taste) - turned(d, taste);
            }
            return change(0.0, was, taste) + change(was, d, taste);
        }
        if (t > 1 && hops[t - 2] && before >= 30.0 && size <= 15.0) {
            return 0.0;
        }
        return change(was, d, taste);
    }

    private void flicks(double[][] place) {
        for (int t = 0; t < n; t++) {
            hops[t] = model.jumps[t] && RouteStyle.straight(place, t);
        }
    }

    static void flicks(PlanCalmModel model, double from, double[] yaw, double[][] place, boolean[] flick) {
        int n = model.n;
        Arrays.fill(flick, false);
        for (int t = 0; t + 1 < n; t++) {
            if (!model.jumps[t]) {
                continue;
            }
            double out = yaw[t] - (t == 0 ? from : yaw[t - 1]);
            double back = yaw[t + 1] - yaw[t];
            if (out * back < 0.0 && Math.min(Math.abs(out), Math.abs(back)) >= 30.0 && Math.max(Math.abs(out), Math.abs(back)) <= 54.0
                    && Math.abs(out + back) <= 12.0 && RouteStyle.straight(place, t)) {
                flick[t] = true;
                flick[t + 1] = true;
            }
        }
    }

    void ease(double[] yaw, int[] set, PlanCalmModel.Path path, int open, int shut, Taste taste, int turns) {
        for (int turn = 0; turn < turns; turn++) {
            flicks(model, from, yaw, path.place, flick);
            for (int j = 0; j < 4; j++) {
                Arrays.fill(band[j], open, shut, 0.0);
            }
            Arrays.fill(moved, open, shut, 0.0);
            for (int t = open; t < Math.min(n, shut + 2); t++) {
                double before = t == 0 ? from : yaw[t - 1];
                double older = t == 0 ? from - came : t == 1 ? from : yaw[t - 2];
                double d = yaw[t] - before;
                double was = before - older;
                double size = Math.abs(d);
                if (flick[t]) {
                    boolean first = t + 1 < n && flick[t + 1] && model.jumps[t];
                    line(t, open, shut, 1.0, -1.0, 0.0, 0.024, 0.024 * (d - Math.signum(d) * 43.0));
                    if (!first) {
                        double both = d + was;
                        double w = 0.05 / Math.sqrt(both * both + 1.0);
                        line(t, open, shut, 1.0, 0.0, -1.0, w, w * both);
                    }
                    continue;
                }
                double w = 2.0 * RouteStyle.SQUARE + 0.004 / Math.sqrt(d * d + 0.1) + (size > 30.0 ? 0.03 / size : 0.0);
                line(t, open, shut, 1.0, -1.0, 0.0, w, w * d);
                if (t > 0 && flick[t - 1]) {
                    continue;
                }
                double c = d - was;
                w = 2.0 * RouteStyle.JERK + taste.change / Math.sqrt(c * c + 0.1);
                line(t, open, shut, 1.0, -2.0, 1.0, w, w * c);
            }
            for (int t = open; t < shut; t++) {
                boolean fast = t == 0 ? model.sprintsAtStart : (PlanCalmModel.SETS[set[t - 1]] & PlanCalmModel.W) != 0;
                model.thrust(t, 0.0, 1, true, v);
                double unit = Far.of(v[0], v[1]);
                double w = 1.0e-9;
                if (unit > 0.0) {
                    model.thrust(t, yaw[t], set[t], fast, v);
                    double lean = Math.PI / 180.0 / unit;
                    w += 2.0 * taste.weak * lean * lean * (v[0] * v[0] + v[1] * v[1]);
                    moved[t] += 2.0 * taste.weak * lean / unit * (-v[1] * (v[0] - path.thrust[0][t]) + v[0] * (v[1] - path.thrust[1][t]));
                }
                band[0][t] += w;
            }
            solve(open, shut);
            for (int t = open; t < shut; t++) {
                yaw[t] -= Math.max(-20.0, Math.min(20.0, moved[t]));
            }
        }
    }

    private void line(int t, int open, int shut, double a, double b, double c, double w, double g) {
        boolean x = t < shut;
        boolean y = t - 1 >= open && t - 1 < shut;
        boolean z = t - 2 >= open && t - 2 < shut;
        if (x) {
            band[0][t] += w * a * a;
            moved[t] += g * a;
            band[1][t] += y ? w * a * b : 0.0;
            band[2][t] += z ? w * a * c : 0.0;
        }
        if (y) {
            band[0][t - 1] += w * b * b;
            moved[t - 1] += g * b;
            band[1][t - 1] += z ? w * b * c : 0.0;
        }
        if (z) {
            band[0][t - 2] += w * c * c;
            moved[t - 2] += g * c;
        }
    }

    private void solve(int open, int shut) {
        for (int t = open; t < shut; t++) {
            double two = t - 2 >= open ? band[2][t] / band[0][t - 2] : 0.0;
            double one = t - 1 >= open ? (band[1][t] - (t - 2 >= open ? two * band[1][t - 1] * band[0][t - 2] : 0.0)) / band[0][t - 1] : 0.0;
            band[0][t] -= (t - 2 >= open ? two * two * band[0][t - 2] : 0.0) + (t - 1 >= open ? one * one * band[0][t - 1] : 0.0);
            band[1][t] = one;
            band[2][t] = two;
            moved[t] -= (t - 1 >= open ? one * moved[t - 1] : 0.0) + (t - 2 >= open ? two * moved[t - 2] : 0.0);
        }
        for (int t = shut - 1; t >= open; t--) {
            moved[t] = moved[t] / band[0][t] - (t + 1 < shut ? band[1][t + 1] * moved[t + 1] : 0.0) - (t + 2 < shut ? band[2][t + 2] * moved[t + 2] : 0.0);
        }
    }

    private static double change(double was, double d, Taste taste) {
        double change = d - was;
        return RouteStyle.JERK * change * change + taste.change * Math.abs(change)
                + (d * was < 0.0 ? taste.reverse * Math.min(1.0, Math.min(Math.abs(d), Math.abs(was)) / 2.0) : 0.0);
    }

    private void chain(double[] yaw, int[] set, int open, int shut, Taste taste) {
        double before = open == 0 ? from : yaw[open - 1];
        double led = open == 0 ? came : before - (open == 1 ? from : yaw[open - 2]);
        int was = 1;
        int now = size[open];
        room(now, 1);
        for (int j = 0; j < now; j++) {
            double d = PlanCalm.wrap(at[open][j] - before);
            turn[j] = d;
            worth[j] = price[open][j] + turned(d, taste) + (open > 0 || came != 0.0 ? eased(open, led, d, taste) : 0.0)
                    + (open > 0 ? RouteStyle.switches(PlanCalmModel.SETS[set[open - 1]], PlanCalmModel.SETS[sets[open][j]]) : 0.0);
        }
        for (int t = open + 1; t < shut; t++) {
            int to = size[t];
            if (back[t] == null || back[t].length < to * now) {
                back[t] = new byte[MOST * now];
            }
            room(to, now);
            for (int j = 0; j < to; j++) {
                for (int i = 0; i < now; i++) {
                    double d = PlanCalm.wrap(at[t][j] - at[t - 1][i]);
                    double least = NONE;
                    int best = 0;
                    for (int k = 0; k < was; k++) {
                        double cost = worth[i * was + k] + eased(t, turn[i * was + k], d, taste);
                        if (cost < least) {
                            least = cost;
                            best = k;
                        }
                    }
                    int slot = j * now + i;
                    back[t][slot] = (byte) best;
                    turnNext[slot] = d;
                    worthNext[slot] = least + price[t][j] + turned(d, taste) + RouteStyle.switches(PlanCalmModel.SETS[sets[t - 1][i]], PlanCalmModel.SETS[sets[t][j]]);
                }
            }
            double[] swap = worth;
            worth = worthNext;
            worthNext = swap;
            swap = turn;
            turn = turnNext;
            turnNext = swap;
            was = now;
            now = to;
        }
        pick(yaw, set, open, shut, was, now, before, taste);
    }

    private void room(int to, int now) {
        int need = to * now;
        if (worth.length < need) {
            worth = Arrays.copyOf(worth, need);
            turn = Arrays.copyOf(turn, need);
        }
        if (worthNext.length < need) {
            worthNext = new double[need];
            turnNext = new double[need];
        }
    }

    private void pick(double[] yaw, int[] set, int open, int shut, int was, int now, double before, Taste taste) {
        double least = NONE;
        int i = 0;
        int j = 0;
        for (int b = 0; b < now; b++) {
            for (int a = 0; a < was; a++) {
                double cost = worth[b * was + a];
                if (shut < n) {
                    double d = PlanCalm.wrap(yaw[shut] - at[shut - 1][b]);
                    double next = shut + 1 < n ? PlanCalm.wrap(yaw[shut + 1] - yaw[shut]) : d;
                    cost += turned(d, taste) + eased(shut, turn[b * was + a], d, taste) + (shut + 1 < n ? eased(shut + 1, d, next, taste) : 0.0)
                            + RouteStyle.switches(PlanCalmModel.SETS[sets[shut - 1][b]], PlanCalmModel.SETS[set[shut]]);
                }
                if (cost < least) {
                    least = cost;
                    i = a;
                    j = b;
                }
            }
        }
        int[] picked = new int[shut - open];
        for (int t = shut - 1; t >= open; t--) {
            picked[t - open] = j;
            if (t > open) {
                int older = back[t][j * size[t - 1] + i];
                j = i;
                i = older;
            }
        }
        double running = before;
        for (int t = open; t < shut; t++) {
            running += PlanCalm.wrap(at[t][picked[t - open]] - running);
            yaw[t] = running;
            set[t] = sets[t][picked[t - open]];
        }
        if (shut < n) {
            double turns = 360.0 * Math.rint((running - yaw[shut]) / 360.0);
            for (int t = shut; t < n && turns != 0.0; t++) {
                yaw[t] += turns;
            }
        }
    }
}

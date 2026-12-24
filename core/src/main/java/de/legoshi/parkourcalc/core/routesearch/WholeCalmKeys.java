package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.Far;

import java.util.Arrays;

final class WholeCalmKeys {

    private static final int SETS = PlanCalmModel.STILL;
    private static final double[] SLACK = Boolean.getBoolean("lc.zero") ? new double[]{0.0} : new double[]{-15.0, -6.0, 0.0, 6.0, 15.0};
    private static final double FREE_STEP = 15.0;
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

    WholeCalmKeys(PlanCalmModel model, double from, double came) {
        this.model = model;
        this.from = from;
        this.came = came;
        n = model.n;
        int most = 2 * SETS * SLACK.length + 1;
        at = new double[n][most];
        price = new double[n][most];
        sets = new int[n][most];
        size = new int[n];
        back = new byte[n][];
    }

    void choose(double[] yaw, int[] set, PlanCalmModel.Path path, int open, int shut, Taste taste) {
        RunGroup.check();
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
        size[t] = count;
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

    private static double eased(double was, double d, Taste taste) {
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
            worth[j] = price[open][j] + turned(d, taste) + (open > 0 || came != 0.0 ? eased(led, d, taste) : 0.0)
                    + (open > 0 ? RouteStyle.switches(PlanCalmModel.SETS[set[open - 1]], PlanCalmModel.SETS[sets[open][j]]) : 0.0);
        }
        for (int t = open + 1; t < shut; t++) {
            int to = size[t];
            if (back[t] == null || back[t].length < to * now) {
                back[t] = new byte[(2 * SETS * SLACK.length + 1) * now];
            }
            room(to, now);
            for (int j = 0; j < to; j++) {
                for (int i = 0; i < now; i++) {
                    double d = PlanCalm.wrap(at[t][j] - at[t - 1][i]);
                    double least = NONE;
                    int best = 0;
                    for (int k = 0; k < was; k++) {
                        double cost = worth[i * was + k] + eased(turn[i * was + k], d, taste);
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
                    cost += turned(d, taste) + eased(turn[b * was + a], d, taste) + eased(d, next, taste)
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

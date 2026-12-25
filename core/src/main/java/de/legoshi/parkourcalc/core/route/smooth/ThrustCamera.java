package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;

import java.util.Arrays;

final class ThrustCamera {

    static final Grid WIDE = new Grid(144, new int[]{1, 2, 3, 4, 5, 6, 8, 10, 13, 16, 20, 24});
    static final Grid FINE = new Grid(576, new int[]{1, 2, 3, 4, 6, 8, 11, 15, 20, 26, 34, 46, 64, 88});
    private static final int AGES = 6;
    private static final int SETS = PlanCalmModel.SETS.length;
    private static final int REST = 1;
    private static final int TURN = REST + 2 * AGES;
    private static final double CALM = 15.0;
    private static final double START = 0.6;
    private static final double BACK = 1.5;
    private static final double BACK_FULL = 14.0;
    private static final float FAR = 1.0e9F;
    private static final float ALIVE = 4.0F;
    private static final double OPEN = 9.0;
    private static final int MOST_ROWS = 100;
    private static final int ALL_ROWS = 1200;
    private static final int BINS = 256;

    static final class Grid {
        final int around;
        final double size;
        final int flick;
        final int back;
        final int states;
        final int[] step;
        final float[][] pass;
        final int[][] goes;
        final float[][] costs;

        Grid(int around, int[] levels) {
            this.around = around;
            size = 360.0 / around;
            flick = TURN + 2 * levels.length;
            back = flick + 2;
            states = back + 2;
            step = new int[states];
            pass = new float[states][states];
            goes = new int[states][];
            costs = new float[states][];
            for (int s = TURN; s < states; s++) {
                step[s] = way(s) * (s >= flick ? around / 8 : levels[(s - TURN) / 2]);
            }
            for (int from = 0; from < states; from++) {
                int[] kept = new int[states];
                float[] worth = new float[states];
                int count = 0;
                for (int to = 0; to < states; to++) {
                    pass[from][to] = (float) pass(from, to);
                    if (pass[from][to] < FAR) {
                        worth[count] = pass[from][to];
                        kept[count++] = to;
                    }
                }
                goes[from] = Arrays.copyOf(kept, count);
                costs[from] = Arrays.copyOf(worth, count);
            }
        }

        private int way(int s) {
            return s < TURN ? s == 0 ? 0 : s - REST < AGES ? 1 : -1 : (s - TURN) % 2 == 0 ? 1 : -1;
        }

        private double pass(int from, int to) {
            boolean out = to >= flick && to < back;
            double was = from >= flick ? 0.0 : step[from] * size;
            double now = to >= flick ? 0.0 : step[to] * size;
            if (from >= flick && from < back) {
                return to >= back && way(to) != way(from) ? 0.0 : FAR;
            }
            if (to >= back) {
                return FAR;
            }
            if (out) {
                return Math.abs(was) <= CALM ? 0.4 : FAR;
            }
            if (from >= back && Math.abs(now) > CALM) {
                return FAR;
            }
            double change = from >= back ? 0.0 : Math.abs(now - was);
            double cost = RouteStyle.JERK * change * change + RouteStyle.CHANGE * change;
            boolean free = from == 0 || from >= back;
            if (to == 0) {
                return free ? cost : FAR;
            }
            int age = from >= REST && from < TURN ? (from - REST) % AGES + 1 : 0;
            if (to < TURN) {
                return !free && way(from) == way(to) && (to - REST) % AGES == Math.min(AGES - 1, age) ? cost : FAR;
            }
            double turn = Math.abs(now);
            cost += (turn < 4.0 ? 0.15 : 0.0) + RouteStyle.SQUARE * turn * turn + RouteStyle.TRAVEL * turn + RouteStyle.HEAVY_WORTH * Math.max(0.0, turn - RouteStyle.HEAVY);
            if (free || way(from) == way(to)) {
                return cost + (free || age >= AGES ? START : 0.0);
            }
            return cost + START + (age < AGES ? 1.0 : 0.4) + BACK * (1.0 - age / 12.0) * Math.min(1.0, Math.max(turn, Math.abs(was)) / BACK_FULL + 0.3);
        }
    }

    private final Grid grid;
    private final int around;
    private final int states;
    private final double[] sines;
    private final double[] cosines;
    private final boolean[] flicks;
    private final PlanCalmModel model;
    private final int n;
    private double start;
    private int from;
    private int to;
    private boolean sprints;
    private final double[][][] push;
    private final double[] middle;
    private final float[][] swaps = new float[SETS][SETS];
    private final int[][] angle;
    private final int[][] set;
    private final int[] count;
    private final short[][] back;
    private float[] before = new float[0];
    private float[] later = new float[0];
    private float[] grown = new float[0];
    private byte[] grownFrom = new byte[0];
    private final double[] price;
    private final int[] bins = new int[BINS + 1];
    private int[] held = new int[0];
    private boolean[] runs = new boolean[0];
    private final float[][] rowPrice;
    private final int[] first;

    final double[] yaw;
    final int[] keys;
    final double[][] thrust;
    double after = Double.NaN;
    private int wide;

    ThrustCamera(PlanCalmModel model, Grid grid, double start, double[][] place, double keyWorth) {
        this.grid = grid;
        around = grid.around;
        states = grid.states;
        sines = new double[around];
        cosines = new double[around];
        price = new double[around * SETS];
        rowPrice = new float[2][around * SETS];
        first = new int[around + 1];
        this.model = model;
        n = model.n;
        push = new double[n][2 * SETS][];
        angle = new int[n][];
        set = new int[n][];
        count = new int[n];
        back = new short[n][];
        yaw = new double[n];
        keys = new int[n];
        thrust = new double[2][n];
        middle = new double[n];
        flicks = new boolean[n];
        window(0, n, start, model.sprintsAtStart, Double.NaN);
        double[] out = new double[2];
        for (int t = 0; t < n; t++) {
            for (int k = 0; k < SETS; k++) {
                for (int fast = 0; fast < 2; fast++) {
                    model.thrust(t, 0.0, k, fast == 1, out);
                    push[t][2 * k + fast] = out.clone();
                }
            }
            middle[t] = RouteStyle.heading(place, t);
            flicks[t] = model.jumps[t] && RouteStyle.straight(place, t);
        }
        for (int a = 0; a < SETS; a++) {
            for (int b = 0; b < SETS; b++) {
                swaps[a][b] = (float) (a == b ? 0.0 : keyWorth * RouteStyle.switches(PlanCalmModel.SETS[a], PlanCalmModel.SETS[b]));
            }
        }
    }

    void window(int from, int to, double start, boolean sprints, double after) {
        this.from = from;
        this.to = to;
        this.start = start;
        this.sprints = sprints;
        this.after = after;
        for (int a = 0; a < around; a++) {
            sines[a] = StrictMath.sin(Angles.rad(start + a * grid.size));
            cosines[a] = StrictMath.cos(Angles.rad(start + a * grid.size));
        }
    }

    private void list(int t, double[][] pull, double[][] aim, double[][] weight, double stiff) {
        double least = Double.MAX_VALUE;
        double wx = aim == null ? 0.0 : stiff * weight[0][t];
        double wz = aim == null ? 0.0 : stiff * weight[1][t];
        double ax = aim == null ? 0.0 : aim[0][t];
        double az = aim == null ? 0.0 : aim[1][t];
        double px = pull[0][t];
        double pz = pull[1][t];
        for (int a = 0; a < around; a++) {
            double sin = sines[a];
            double cos = cosines[a];
            double off = Double.isNaN(middle[t]) ? 0.0 : Math.max(0.0, Math.abs(RouteStyle.wrap(start + a * grid.size - middle[t])) - RouteStyle.AWAY) * RouteStyle.AWAY_WORTH;
            for (int k = 0; k < SETS; k++) {
                for (int fast = 0; fast < 2; fast++) {
                    double[] p = push[t][2 * k + fast];
                    double x = cos * p[0] - sin * p[1];
                    double z = cos * p[1] + sin * p[0];
                    rowPrice[fast][a * SETS + k] = (float) (px * x + pz * z + wx * (x - ax) * (x - ax) + wz * (z - az) * (z - az) + off);
                }
                double both = Math.min(rowPrice[0][a * SETS + k], rowPrice[1][a * SETS + k]);
                price[a * SETS + k] = both;
                least = Math.min(least, both);
            }
        }
        double open = OPEN * wide;
        Arrays.fill(bins, 0);
        for (double p : price) {
            if (p < least + open) {
                bins[(int) (BINS * Math.sqrt((p - least) / open))]++;
            }
        }
        int kept = bins[0];
        int bin = 1;
        while (bin < BINS && kept + bins[bin] <= Math.min(ALL_ROWS, MOST_ROWS * wide)) {
            kept += bins[bin++];
        }
        double bar = least + open * bin * bin / (BINS * BINS);
        if (angle[t] == null || angle[t].length < kept) {
            angle[t] = new int[kept + 32];
            set[t] = new int[kept + 32];
        }
        count[t] = 0;
        for (int at = 0; at < price.length && count[t] < ALL_ROWS; at++) {
            if (price[at] < bar) {
                angle[t][count[t]] = at / SETS;
                set[t][count[t]++] = at % SETS;
            }
        }
    }

    boolean plan(double[][] pull, double[][] aim, double[][] weight, double stiff) {
        for (wide = 1; wide <= 64; wide *= 4) {
            if (search(pull, aim, weight, stiff)) {
                return true;
            }
        }
        return false;
    }

    private boolean search(double[][] pull, double[][] aim, double[][] weight, double stiff) {
        float best = 0.0F;
        for (int t = from; t < to; t++) {
            list(t, pull, aim, weight, stiff);
            int size = count[t] * states;
            if (later.length < size) {
                later = new float[size + 64 * states];
            }
            if (back[t] == null || back[t].length < size) {
                back[t] = new short[size + 32 * states];
            }
            if (t > from) {
                grow(t - 1, best);
                held = held.length < count[t - 1] ? new int[count[t - 1] + 32] : held;
                runs = runs.length < held.length ? new boolean[held.length] : runs;
                for (int p = 0; p < count[t - 1]; p++) {
                    held[p] = set[t - 1][p];
                    runs[p] = model.sprintsAfter(t - 1, held[p], true);
                }
            }
            float least = FAR;
            for (int r = 0; r < count[t]; r++) {
                int a = angle[t][r];
                int k = set[t][r];
                float slow = rowPrice[0][a * SETS + k];
                float fast = rowPrice[1][a * SETS + k];
                for (int s = 0; s < states; s++) {
                    int was = a - grid.step[s];
                    was = was < 0 ? was + around : was >= around ? was - around : was;
                    float low = FAR;
                    int spot = 0;
                    if (s >= grid.flick && s < grid.back && !flicks[t]) {
                        later[r * states + s] = FAR;
                        continue;
                    }
                    if (t == from) {
                        if (was == 0 && grid.pass[0][s] < FAR) {
                            low = grid.pass[0][s] + (sprints ? fast : slow);
                        }
                    } else {
                        for (int p = first[was]; p < first[was + 1]; p++) {
                            float now = grown[p * states + s];
                            if (now >= FAR) {
                                continue;
                            }
                            now += swaps[held[p]][k] + (runs[p] ? fast : slow);
                            if (now < low) {
                                low = now;
                                spot = p;
                            }
                        }
                    }
                    later[r * states + s] = low;
                    if (low < FAR) {
                        back[t][r * states + s] = (short) (t == from ? 0 : spot * states + (grownFrom[spot * states + s] & 255));
                        least = Math.min(least, low);
                    }
                }
            }
            if (t == to - 1 && !Double.isNaN(after)) {
                least = seam();
            }
            if (least >= FAR) {
                return false;
            }
            best = least;
            float[] old = before;
            before = later;
            later = old;
        }
        return trail(best);
    }

    private float seam() {
        float least = FAR;
        for (int r = 0; r < count[to - 1]; r++) {
            double turn = RouteStyle.wrap(after - start - angle[to - 1][r] * grid.size);
            for (int s = 0; s < states; s++) {
                int at = r * states + s;
                if (later[at] >= FAR) {
                    continue;
                }
                double was = s >= grid.flick ? 0.0 : grid.step[s] * grid.size;
                double change = Math.abs(turn - was);
                double worth = RouteStyle.JERK * change * change + RouteStyle.CHANGE * change + RouteStyle.SQUARE * turn * turn + RouteStyle.TRAVEL * Math.abs(turn);
                later[at] += (float) worth;
                least = Math.min(least, later[at]);
            }
        }
        return least;
    }

    private void grow(int t, float best) {
        int size = count[t] * states;
        if (grown.length < size) {
            grown = new float[size + 64 * states];
            grownFrom = new byte[size + 64 * states];
        }
        Arrays.fill(first, 0);
        float bar = best + ALIVE * wide;
        for (int p = 0; p < count[t]; p++) {
            first[angle[t][p] + 1]++;
            int at = p * states;
            Arrays.fill(grown, at, at + states, FAR);
            for (int s = 0; s < states; s++) {
                float now = before[at + s];
                if (now > bar) {
                    continue;
                }
                int[] goes = grid.goes[s];
                float[] costs = grid.costs[s];
                for (int j = 0; j < goes.length; j++) {
                    float to = now + costs[j];
                    int spot = at + goes[j];
                    if (to < grown[spot]) {
                        grown[spot] = to;
                        grownFrom[spot] = (byte) s;
                    }
                }
            }
        }
        for (int a = 0; a < around; a++) {
            first[a + 1] += first[a];
        }
    }

    private boolean trail(float best) {
        int at = 0;
        while (at < count[to - 1] * states && before[at] != best) {
            at++;
        }
        double[] turn = new double[n];
        for (int t = to - 1; t >= from; t--) {
            keys[t] = set[t][at / states];
            turn[t] = grid.step[at % states] * grid.size;
            at = back[t][at] & 65535;
        }
        double facing = start;
        boolean fast = sprints;
        for (int t = from; t < to; t++) {
            facing += turn[t];
            yaw[t] = facing;
            int a = (int) Math.round((facing - start) / grid.size) % around;
            a = a < 0 ? a + around : a;
            double[] p = push[t][2 * keys[t] + (fast ? 1 : 0)];
            thrust[0][t] = cosines[a] * p[0] - sines[a] * p[1];
            thrust[1][t] = cosines[a] * p[1] + sines[a] * p[0];
            fast = model.sprintsAfter(t, keys[t], fast);
        }
        return true;
    }
}

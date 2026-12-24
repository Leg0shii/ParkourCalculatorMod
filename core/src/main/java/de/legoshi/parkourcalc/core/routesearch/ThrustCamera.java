package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;

import java.util.Arrays;

final class ThrustCamera {

    static final double GRID = 2.5;
    static final int AROUND = 144;
    private static final int[] LEVELS = {1, 2, 3, 4, 5, 6, 8, 10, 13, 16, 20, 24};
    private static final int AGES = 6;
    private static final int SETS = PlanCalmModel.SETS.length;
    private static final int REST = 1;
    private static final int TURN = REST + 2 * AGES;
    private static final int FLICK = TURN + 2 * LEVELS.length;
    private static final int RETURN = FLICK + 2;
    private static final int STATES = RETURN + 2;
    private static final int FLICKED = 18;
    private static final double CALM = 15.0;
    private static final double START = 0.6;
    private static final double BACK = 1.5;
    private static final double BACK_FULL = 14.0;
    private static final float FAR = 1.0e9F;
    private static final float ALIVE = Float.parseFloat(System.getProperty("pkc.thrust.alive", "10"));
    private static final double OPEN = 9.0;
    private static final int MOST_ROWS = Integer.getInteger("pkc.thrust.rows", 200);
    private static final double LEAST_OPEN = Double.parseDouble(System.getProperty("pkc.thrust.open", "0.05"));
    private final double[] sines = new double[AROUND];
    private final double[] cosines = new double[AROUND];
    private final boolean[] flicks;
    private static final int[] STEP = new int[STATES];
    private static final float[][] PASS = new float[STATES][STATES];
    private static final int[][] GOES = new int[STATES][];
    private static final float[][] COSTS = new float[STATES][];

    static {
        for (int s = TURN; s < STATES; s++) {
            STEP[s] = way(s) * (s >= FLICK ? FLICKED : LEVELS[(s - TURN) / 2]);
        }
        for (int from = 0; from < STATES; from++) {
            for (int to = 0; to < STATES; to++) {
                PASS[from][to] = (float) pass(from, to);
            }
        }
        for (int from = 0; from < STATES; from++) {
            int[] kept = new int[STATES];
            float[] costs = new float[STATES];
            int count = 0;
            for (int to = 0; to < STATES; to++) {
                if (PASS[from][to] < FAR) {
                    costs[count] = PASS[from][to];
                    kept[count++] = to;
                }
            }
            GOES[from] = Arrays.copyOf(kept, count);
            COSTS[from] = Arrays.copyOf(costs, count);
        }
    }

    private final PlanCalmModel model;
    private final int n;
    private final double start;
    private final double keyWorth;
    private final double[][][] push;
    private final double[] middle;
    private final float[][] swaps = new float[SETS][SETS];
    private final int[][] angle;
    private final int[][] set;
    private final int[] count;
    private final short[][] back;
    private float[] before = new float[0];
    private float[] after = new float[0];
    private float[] grown = new float[0];
    private byte[] grownFrom = new byte[0];
    private final double[] price = new double[AROUND * SETS];
    private final float[][] rowPrice = new float[2][AROUND * SETS];
    private final int[] first = new int[AROUND + 1];

    final double[] yaw;
    final int[] keys;
    final double[][] thrust;
    double cost;
    private int wide;

    ThrustCamera(PlanCalmModel model, double start, double[][] place, double keyWorth) {
        this.model = model;
        this.start = start;
        this.keyWorth = keyWorth;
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
        for (int a = 0; a < AROUND; a++) {
            sines[a] = StrictMath.sin(Angles.rad(start + a * GRID));
            cosines[a] = StrictMath.cos(Angles.rad(start + a * GRID));
        }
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

    private static int way(int s) {
        return s < TURN ? s == 0 ? 0 : s - REST < AGES ? 1 : -1 : (s - TURN) % 2 == 0 ? 1 : -1;
    }

    private static double pass(int from, int to) {
        boolean out = to >= FLICK && to < RETURN;
        double was = from >= FLICK ? 0.0 : STEP[from] * GRID;
        double now = to >= FLICK ? 0.0 : STEP[to] * GRID;
        if (from >= FLICK && from < RETURN) {
            return to >= RETURN && way(to) != way(from) ? 0.0 : FAR;
        }
        if (to >= RETURN) {
            return FAR;
        }
        if (out) {
            return Math.abs(was) <= CALM ? 0.4 : FAR;
        }
        if (from >= RETURN && Math.abs(now) > CALM) {
            return FAR;
        }
        double change = from >= RETURN ? 0.0 : Math.abs(now - was);
        double cost = RouteStyle.JERK * change * change + RouteStyle.CHANGE * change;
        boolean free = from == 0 || from >= RETURN;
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

    private void list(int t, double[][] pull, double[][] aim, double[][] weight, double stiff) {
        double least = Double.MAX_VALUE;
        double wx = aim == null ? 0.0 : stiff * weight[0][t];
        double wz = aim == null ? 0.0 : stiff * weight[1][t];
        double ax = aim == null ? 0.0 : aim[0][t];
        double az = aim == null ? 0.0 : aim[1][t];
        double px = pull[0][t];
        double pz = pull[1][t];
        for (int a = 0; a < AROUND; a++) {
            double sin = sines[a];
            double cos = cosines[a];
            double off = Double.isNaN(middle[t]) ? 0.0 : Math.max(0.0, Math.abs(PlanCalm.wrap(start + a * GRID - middle[t])) - RouteStyle.AWAY) * RouteStyle.AWAY_WORTH;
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
        double bar = least + OPEN * wide;
        int kept = 0;
        for (double p : price) {
            kept += p <= bar ? 1 : 0;
        }
        while (kept > MOST_ROWS * wide && bar - least > LEAST_OPEN) {
            bar = least + 0.8 * (bar - least);
            kept = 0;
            for (double p : price) {
                kept += p <= bar ? 1 : 0;
            }
        }
        if (angle[t] == null || angle[t].length < kept) {
            angle[t] = new int[kept + 32];
            set[t] = new int[kept + 32];
        }
        count[t] = 0;
        for (int at = 0; at < price.length; at++) {
            if (price[at] <= bar) {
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
        for (int t = 0; t < n; t++) {
            list(t, pull, aim, weight, stiff);
            int size = count[t] * STATES;
            if (after.length < size) {
                after = new float[size + 64 * STATES];
            }
            if (back[t] == null || back[t].length < size) {
                back[t] = new short[size + 32 * STATES];
            }
            if (t > 0) {
                grow(t - 1, best);
            }
            float least = FAR;
            for (int r = 0; r < count[t]; r++) {
                int a = angle[t][r];
                int k = set[t][r];
                float slow = rowPrice[0][a * SETS + k];
                float fast = rowPrice[1][a * SETS + k];
                for (int s = 0; s < STATES; s++) {
                    int was = a - STEP[s];
                    was = was < 0 ? was + AROUND : was >= AROUND ? was - AROUND : was;
                    float low = FAR;
                    int from = 0;
                    if (s >= FLICK && s < RETURN && !flicks[t]) {
                        after[r * STATES + s] = FAR;
                        continue;
                    }
                    if (t == 0) {
                        if (was == 0 && PASS[0][s] < FAR) {
                            low = PASS[0][s] + (model.sprintsAtStart ? fast : slow);
                        }
                    } else {
                        for (int p = first[was]; p < first[was + 1]; p++) {
                            float now = grown[p * STATES + s];
                            if (now >= FAR) {
                                continue;
                            }
                            int held = set[t - 1][p];
                            now += swaps[held][k] + (model.sprintsAfter(t - 1, held, true) ? fast : slow);
                            if (now < low) {
                                low = now;
                                from = p;
                            }
                        }
                    }
                    after[r * STATES + s] = low;
                    if (low < FAR) {
                        back[t][r * STATES + s] = (short) (t == 0 ? 0 : from * STATES + (grownFrom[from * STATES + s] & 255));
                        least = Math.min(least, low);
                    }
                }
            }
            if (least >= FAR) {
                return false;
            }
            best = least;
            float[] old = before;
            before = after;
            after = old;
        }
        return trail(best);
    }

    double style(double[][] pull, double[][] aim, double[][] weight, double stiff) {
        double out = cost;
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < n; t++) {
                double off = aim == null ? 0.0 : thrust[i][t] - aim[i][t];
                out -= pull[i][t] * thrust[i][t] + (aim == null ? 0.0 : stiff * weight[i][t] * off * off);
            }
        }
        return out;
    }

    private void grow(int t, float best) {
        int size = count[t] * STATES;
        if (grown.length < size) {
            grown = new float[size + 64 * STATES];
            grownFrom = new byte[size + 64 * STATES];
        }
        Arrays.fill(first, 0);
        float bar = best + ALIVE * wide;
        for (int p = 0; p < count[t]; p++) {
            first[angle[t][p] + 1]++;
            int at = p * STATES;
            Arrays.fill(grown, at, at + STATES, FAR);
            for (int s = 0; s < STATES; s++) {
                float now = before[at + s];
                if (now > bar) {
                    continue;
                }
                int[] goes = GOES[s];
                float[] costs = COSTS[s];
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
        for (int a = 0; a < AROUND; a++) {
            first[a + 1] += first[a];
        }
    }

    private boolean trail(float best) {
        cost = best;
        int at = 0;
        while (at < count[n - 1] * STATES && before[at] != best) {
            at++;
        }
        double[] turn = new double[n];
        for (int t = n - 1; t >= 0; t--) {
            keys[t] = set[t][at / STATES];
            turn[t] = STEP[at % STATES] * GRID;
            at = back[t][at] & 65535;
        }
        double facing = start;
        boolean fast = model.sprintsAtStart;
        for (int t = 0; t < n; t++) {
            facing += turn[t];
            yaw[t] = facing;
            int a = (int) Math.round((facing - start) / GRID) % AROUND;
            a = a < 0 ? a + AROUND : a;
            double[] p = push[t][2 * keys[t] + (fast ? 1 : 0)];
            thrust[0][t] = cosines[a] * p[0] - sines[a] * p[1];
            thrust[1][t] = cosines[a] * p[1] + sines[a] * p[0];
            fast = model.sprintsAfter(t, keys[t], fast);
        }
        return true;
    }
}

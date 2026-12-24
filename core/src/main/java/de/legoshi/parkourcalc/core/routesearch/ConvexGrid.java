package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.Arrays;

final class ConvexGrid {

    static final int STEP = Integer.getInteger("pkc.convex.step", 2);
    static final int YAWS = 360 / STEP;
    private static final int[] SIZES = STEP == 1 ? new int[]{1, 2, 3, 4, 6, 8, 11, 14, 18, 23, 29, 36, 45, 56} : new int[]{2, 4, 6, 8, 12, 16, 22, 30, 38, 46, 56};
    private static final double SOFT = Double.parseDouble(System.getProperty("pkc.convex.soft", "1.0"));
    private static final double SQUARE = 0.0004 * SOFT;
    private static final double TRAVEL = 0.002 * SOFT + 1.0 / 90.0;
    private static final double JERK = 0.0008 * SOFT;
    private static final double CHANGE = 0.02 * SOFT + 1.0 / 90.0;
    private static final double START = 0.85;
    private static final double RESUME = 1.6;
    private static final double BACK = 5.0;
    private static final double BACK_RESTED = 3.2;
    private static final double WOBBLE = 1.0;
    private static final float NONE = 1.0e9F;

    private static final int COUNT;
    private static final int[] RATE;
    private static final int[] SIGN;
    private static final int[] SIDE;
    private static final boolean[] FALLS;
    private static final int[][] INTO;
    private static final int[][] SHIFT;
    private static final float[][] PAY;
    private static final float SPAN = Float.parseFloat(System.getProperty("pkc.convex.span", "1"));

    static {
        COUNT = 4 * SIZES.length + 3;
        RATE = new int[COUNT];
        SIGN = new int[COUNT];
        FALLS = new boolean[COUNT];
        for (int i = 0; i < 4 * SIZES.length; i++) {
            SIGN[i] = (i & 1) == 0 ? 1 : -1;
            FALLS[i] = (i & 2) != 0;
            RATE[i] = SIGN[i] * SIZES[i / 4];
        }
        SIGN[COUNT - 2] = 1;
        SIGN[COUNT - 1] = -1;
        SIDE = new int[COUNT];
        for (int s = 0; s < COUNT; s++) {
            SIDE[s] = SIGN[s] > 0 ? 0 : SIGN[s] < 0 ? 1 : 2;
        }
        INTO = new int[COUNT][2 * SIZES.length + 1];
        SHIFT = new int[COUNT][2 * SIZES.length + 1];
        PAY = new float[COUNT][2 * SIZES.length + 1];
        for (int s = 0; s < COUNT; s++) {
            int edges = 0;
            for (int size = 0; size <= SIZES.length; size++) {
                for (int side = 1; side >= (size == 0 ? 1 : -1); side -= 2) {
                    int rate = size == 0 ? 0 : side * SIZES[size - 1];
                    INTO[s][edges] = next(s, size, side, rate) * YAWS;
                    SHIFT[s][edges] = (rate / STEP + YAWS) % YAWS;
                    PAY[s][edges++] = (float) price(s, rate);
                }
            }
        }
    }

    private int n;
    private final float[][] worth = new float[2][COUNT * YAWS];
    private final int[][] alive = new int[2][COUNT * YAWS];
    private final int[] lives = new int[2];
    private final int[][] touched = new int[2][COUNT * YAWS];
    private final int[] touches = new int[2];
    private final float[][][][] rest;
    private final float[][][][] goal;
    private final float[][] swept = new float[2][YAWS];
    private final float[][] taken = new float[2][COUNT * YAWS];
    private final byte[][][] came;
    private final byte[][] flew;
    final float[][][] price;
    final byte[][][] keys;
    final int[] yaw;
    final int[] set;
    double cost;

    ConvexGrid(int n) {
        this.n = n;
        came = new byte[n][2][COUNT * YAWS];
        flew = new byte[n][2 * COUNT * YAWS];
        price = new float[n][4][YAWS];
        rest = new float[n + 1][2][3][YAWS];
        goal = new float[n][2][3][YAWS];
        for (int f = 0; f < 2; f++) {
            Arrays.fill(worth[f], NONE);
            Arrays.fill(taken[f], NONE);
        }
        keys = new byte[n][4][YAWS];
        yaw = new int[n];
        set = new int[n];
    }

    private static boolean alike(double now, double before) {
        return Math.abs(Math.abs(now) - Math.abs(before)) <= Math.max(0.5, 0.1 * Math.max(Math.abs(now), Math.abs(before)));
    }

    private static int next(int s, int size, int side, int rate) {
        if (size == 0) {
            return SIGN[s] == 0 ? COUNT - 3 : SIGN[s] > 0 ? COUNT - 2 : COUNT - 1;
        }
        boolean falls = false;
        if (RATE[s] != 0 && SIGN[s] == side) {
            falls = alike(rate, RATE[s]) ? FALLS[s] : Math.abs(rate) < Math.abs(RATE[s]);
        }
        return 4 * (size - 1) + (side > 0 ? 0 : 1) + (falls ? 2 : 0);
    }

    private static double price(int s, double rate) {
        double size = Math.abs(rate);
        double change = Math.abs(rate - RATE[s]);
        double out = SQUARE * size * size + TRAVEL * size + 0.03 * Math.max(0.0, size - 30.0) + JERK * change * change + CHANGE * change;
        if (size < 1.0) {
            return out;
        }
        int side = rate > 0 ? 1 : -1;
        if (SIGN[s] == 0) {
            return out + START;
        }
        if (SIGN[s] != side) {
            return out + (RATE[s] == 0 ? BACK_RESTED : BACK);
        }
        if (RATE[s] == 0) {
            return out + RESUME;
        }
        return out + (FALLS[s] && size > Math.abs(RATE[s]) && !alike(rate, RATE[s]) ? WOBBLE : 0.0);
    }

    private static int side(int s) {
        return SIDE[s];
    }

    private static int state(double lead) {
        if (Math.abs(lead) < 3.0) {
            return COUNT - 3;
        }
        int best = 0;
        for (int s = 0; s < 4 * SIZES.length; s++) {
            if (!FALLS[s] && Math.abs(RATE[s] - lead) < Math.abs(RATE[best] - lead)) {
                best = s;
            }
        }
        return best;
    }

    void solve(double lead, boolean fast) {
        solve(lead, fast, came.length, Double.NaN, 0.0, false);
    }

    void solve(double lead, boolean fast, int ticks, double joins, double after, boolean endsFast) {
        n = ticks;
        ahead(joins, endsFast);
        for (int f = 0; f < 2; f++) {
            clear(f);
        }
        int first = state(lead) * YAWS;
        worth[fast ? 1 : 0][first] = 0.0F;
        alive[fast ? 1 : 0][0] = first;
        lives[fast ? 1 : 0] = 1;
        float limit = rest[0][fast ? 1 : 0][side(first / YAWS)][0] + SPAN;
        for (int t = 0; t < n; t++) {
            RunGroup.check();
            float edge = turn(t, 0, limit, NONE);
            turn(t, 1, limit, edge);
            limit = press(t) + SPAN;
        }
        if (!Double.isNaN(joins)) {
            join(joins, after, endsFast ? 1 : 0);
        }
        back();
    }

    private void clear(int f) {
        for (int i = 0; i < lives[f]; i++) {
            worth[f][alive[f][i]] = NONE;
        }
        lives[f] = 0;
    }

    private void ahead(double joins, boolean endsFast) {
        boolean open = Double.isNaN(joins);
        for (int g = 0; g < 2; g++) {
            boolean shut = !open && g != (endsFast ? 1 : 0);
            for (int y = 0; y < YAWS; y++) {
                double turn = open ? 0.0 : PlanCalm.wrap(joins - y * STEP);
                float pay = (float) (TRAVEL * Math.abs(turn));
                rest[n][g][0][y] = shut ? NONE : pay + (turn > -1.0 ? 0.0F : (float) BACK_RESTED);
                rest[n][g][1][y] = shut ? NONE : pay + (turn < 1.0 ? 0.0F : (float) BACK_RESTED);
                rest[n][g][2][y] = Math.min(rest[n][g][0][y], rest[n][g][1][y]);
            }
        }
        for (int t = n - 1; t >= 0; t--) {
            for (int f = 0; f < 2; f++) {
                float[][] into = goal[t][f];
                for (int side = 0; side < 3; side++) {
                    for (int y = 0; y < YAWS; y++) {
                        into[side][y] = Math.min(price[t][2 * f][y] + rest[t + 1][0][side][y], price[t][2 * f + 1][y] + rest[t + 1][1][side][y]);
                    }
                }
                sweep(into[0], swept[0], -1);
                sweep(into[1], swept[1], 1);
                float[][] out = rest[t][f];
                for (int y = 0; y < YAWS; y++) {
                    float up = swept[0][y];
                    float down = swept[1][y];
                    out[0][y] = Math.min(Math.min(into[0][y], up), down + (float) BACK_RESTED);
                    out[1][y] = Math.min(Math.min(into[1][y], down), up + (float) BACK_RESTED);
                    out[2][y] = Math.min(into[2][y], Math.min(up, down) + (float) START);
                }
            }
        }
    }

    private static void sweep(float[] into, float[] out, int way) {
        float step = (float) (TRAVEL * STEP);
        float so = NONE;
        int y = way > 0 ? 0 : YAWS - 1;
        for (int i = 0; i < 2 * YAWS; i++) {
            out[y] = so;
            so = Math.min(so, into[y]) + step;
            y += way;
            y = y == YAWS ? 0 : y < 0 ? YAWS - 1 : y;
        }
    }

    private float turn(int t, int f, float limit, float edge) {
        float[] from = worth[f];
        float[] to = taken[f];
        byte[] who = came[t][f];
        float[][] goal = this.goal[t][f];
        int[] list = touched[f];
        int size = 0;
        for (int i = 0; i < lives[f]; i++) {
            int cell = alive[f][i];
            float cost = from[cell];
            int s = cell / YAWS;
            int y = cell - s * YAWS;
            if (cost + rest[t][f][side(s)][y] >= limit) {
                continue;
            }
            int[] into = INTO[s];
            float[] pay = PAY[s];
            int[] shift = SHIFT[s];
            for (int k = 0; k < into.length; k++) {
                int yaw = y + shift[k];
                yaw = yaw >= YAWS ? yaw - YAWS : yaw;
                float sum = cost + pay[k];
                float whole = sum + goal[side(into[k] / YAWS)][yaw];
                if (whole >= edge) {
                    continue;
                }
                edge = Math.min(edge, whole + SPAN);
                int at = into[k] + yaw;
                if (sum < to[at]) {
                    if (to[at] == NONE) {
                        list[size++] = at;
                    }
                    to[at] = sum;
                    who[at] = (byte) s;
                }
            }
        }
        touches[f] = size;
        return edge;
    }

    private float press(int t) {
        clear(0);
        clear(1);
        float least = NONE;
        byte[] who = flew[t];
        for (int f = 0; f < 2; f++) {
            float[] from = taken[f];
            for (int i = 0; i < touches[f]; i++) {
                int cell = touched[f][i];
                int y = cell % YAWS;
                float cost = from[cell];
                from[cell] = NONE;
                for (int g = 0; g < 2; g++) {
                    float sum = cost + price[t][2 * f + g][y];
                    float whole = sum + rest[t + 1][g][side(cell / YAWS)][y];
                    if (whole < 1.0e7F && sum < worth[g][cell]) {
                        if (worth[g][cell] == NONE) {
                            alive[g][lives[g]++] = cell;
                        }
                        worth[g][cell] = sum;
                        who[g * COUNT * YAWS + cell] = (byte) f;
                        least = Math.min(least, whole);
                    }
                }
            }
        }
        return least;
    }

    private void join(double joins, double after, int fast) {
        for (int i = 0; i < lives[fast]; i++) {
            int cell = alive[fast][i];
            double turn = PlanCalm.wrap(joins - cell % YAWS * STEP);
            worth[fast][cell] += (float) (price(cell / YAWS, turn) + price(state(turn), after));
        }
        clear(1 - fast);
    }

    static double walk(double lead, double[] yaw, double from, int first, int last, double[] each) {
        double sum = 0.0;
        double before = lead;
        for (int t = first; t < last; t++) {
            double turn = PlanCalm.wrap(yaw[t] - (t == first ? from : yaw[t - 1]));
            double own = price(state(before), turn);
            sum += own;
            if (each != null) {
                each[t] = own;
            }
            before = turn;
        }
        return sum;
    }

    private void back() {
        int at = 0;
        int g = 0;
        for (int f = 0; f < 2; f++) {
            for (int i = 0; i < lives[f]; i++) {
                if (worth[f][alive[f][i]] < worth[g][at]) {
                    g = f;
                    at = alive[f][i];
                }
            }
        }
        cost = worth[g][at];
        for (int t = n - 1; t >= 0; t--) {
            int f = flew[t][g * COUNT * YAWS + at];
            int y = at % YAWS;
            int s = at / YAWS;
            set[t] = keys[t][2 * f + g][y];
            yaw[t] = RATE[s];
            int older = came[t][f][at];
            at = older * YAWS + ((y - RATE[s] / STEP) % YAWS + YAWS) % YAWS;
            g = f;
        }
        int turned = 0;
        for (int t = 0; t < n; t++) {
            turned += yaw[t];
            yaw[t] = turned;
        }
    }
}

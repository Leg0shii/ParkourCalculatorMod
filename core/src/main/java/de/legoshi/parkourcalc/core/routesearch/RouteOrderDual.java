package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class RouteOrderDual {

    static final int SIDES = 4;
    static final int STEP = 4;
    private static final int KINDS = 8;
    private static final double OPEN = 1.0e9;
    private static final double STIFF = 1000.0;
    private static final double SMOOTH = 1.0e-3;
    private static final double SMOOTHEST = 0.03;
    private static final double SETTLED = 1.0e-4;
    private static final double ARMIJO = 1.0e-4;
    private static final int ROUNDS = 40;
    private static final int HALVES = 20;
    private static final double SHORTER = 0.4;
    private static final double EDGE = 1.0e-12;

    int n;
    final double[] push;
    final double[] drag;
    final double[] freeX;
    final double[] freeZ;
    final double[] placeX;
    final double[] placeZ;
    final double[] thrustX;
    final double[] thrustZ;
    private final double[] haltX;
    final boolean[] stillX;
    final boolean[] stillZ;
    private final double[] haltZ;
    final double[] leanX;
    final double[] leanZ;
    private final double[] pullX;
    private final double[] pullZ;
    private final double[] bound;
    private final int[] rowOf;
    private final double[] end;
    private final double[] endZ;
    private final double[] speed;
    private int rows;
    private int[] tick = new int[16];
    private int[] side = new int[16];
    private double[] limit = new double[16];
    private double[] price = new double[16];
    private double[] next = new double[16];
    private double[] slope = new double[16];
    private double[] step = new double[16];
    private int[] open = new int[16];
    private boolean[] moves = new boolean[16];
    private final double[] spare;
    private double[][] lever = new double[16][];
    private double[][] bend = new double[16][16];
    private double[][] root = new double[16][16];
    private boolean[] solid = new boolean[16];
    private double smooth;
    long rounds;

    RouteOrderDual(int most) {
        push = new double[most + 1];
        drag = new double[most + 1];
        freeX = new double[most + 1];
        freeZ = new double[most + 1];
        placeX = new double[most + 1];
        placeZ = new double[most + 1];
        thrustX = new double[most + 1];
        thrustZ = new double[most + 1];
        haltX = new double[most + 1];
        stillX = new boolean[most + 1];
        stillZ = new boolean[most + 1];
        haltZ = new double[most + 1];
        leanX = new double[most + 1];
        leanZ = new double[most + 1];
        pullX = new double[most + 1];
        pullZ = new double[most + 1];
        end = new double[most + 1];
        endZ = new double[most + 1];
        speed = new double[most + 1];
        spare = new double[most + 1];
        bound = new double[KINDS * (most + 1)];
        rowOf = new int[KINDS * (most + 1)];
    }

    void begin(int ticks) {
        n = ticks;
        rows = 0;
        Arrays.fill(bound, 0, KINDS * (n + 1), OPEN);
        Arrays.fill(rowOf, 0, KINDS * (n + 1), -1);
        Arrays.fill(leanX, 0.0);
        Arrays.fill(leanZ, 0.0);
        Arrays.fill(haltX, Double.NaN);
        Arrays.fill(stillX, false);
        Arrays.fill(stillZ, false);
        Arrays.fill(haltZ, Double.NaN);
    }

    void halt(boolean alongX, int at, double wall) {
        (alongX ? haltX : haltZ)[at] = wall;
    }

    double halt(boolean alongX, int at) {
        return (alongX ? haltX : haltZ)[at];
    }

    double bound(int at, int which) {
        return bound[KINDS * at + which];
    }

    double price(int at, int which) {
        int row = rowOf[KINDS * at + which];
        return row < 0 ? 0.0 : price[row];
    }

    void row(int at, int which, double most) {
        int key = KINDS * at + which;
        bound[key] = most;
        if (rowOf[key] >= 0) {
            limit[rowOf[key]] = most;
            return;
        }
        if (rows == tick.length) {
            grow();
        }
        rowOf[key] = rows;
        boolean steps = which >= STEP;
        tick[rows] = steps ? at + 1 : at;
        side[rows] = which % STEP;
        moves[rows] = steps;
        limit[rows] = most;
        price[rows] = 0.0;
        lever[rows] = lever[rows] == null || lever[rows].length < push.length ? new double[push.length] : lever[rows];
        lift(rows);
        rows++;
    }

    private void lift(int i) {
        boolean alongX = side[i] < 2;
        double[] halt = alongX ? haltX : haltZ;
        boolean[] still = alongX ? stillX : stillZ;
        levers(tick[i], lever[i], null, halt, still);
        if (moves[i] && Double.isNaN(halt[tick[i] - 1])) {
            levers(tick[i] - 1, spare, null, halt, still);
            for (int j = 0; j < tick[i] - 1; j++) {
                lever[i][j] -= spare[j];
            }
        }
    }

    void still(boolean alongX, int at) {
        (alongX ? stillX : stillZ)[at] = true;
        for (int i = 0; i < rows; i++) {
            lift(i);
        }
    }

    private void grow() {
        int wide = 2 * tick.length;
        tick = Arrays.copyOf(tick, wide);
        side = Arrays.copyOf(side, wide);
        moves = Arrays.copyOf(moves, wide);
        limit = Arrays.copyOf(limit, wide);
        price = Arrays.copyOf(price, wide);
        next = new double[wide];
        slope = new double[wide];
        step = new double[wide];
        open = new int[wide];
        lever = Arrays.copyOf(lever, wide);
        bend = new double[wide][wide];
        root = new double[wide][wide];
        solid = new boolean[wide];
    }

    private void levers(int at, double[] out, double[] last, double[] halt, boolean[] still) {
        double carried = 1.0;
        double sum = 0.0;
        for (int j = at - 1; j >= 0; j--) {
            if (j < at - 1 && !Double.isNaN(halt[j + 1])) {
                Arrays.fill(out, 0, j + 1, 0.0);
                if (last != null) {
                    Arrays.fill(last, 0, j + 1, 0.0);
                }
                break;
            }
            boolean goesOn = j < at - 1 && !still[j + 1];
            sum = 1.0 + (goesOn ? drag[j] * sum : 0.0);
            carried *= goesOn ? drag[j] : j < at - 1 ? 0.0 : 1.0;
            out[j] = push[j] * sum;
            if (last != null) {
                last[j] = push[j] * carried;
            }
        }
        Arrays.fill(out, at, n, 0.0);
    }

    void pin(int at) {
        push[at] = 0.0;
        for (int i = 0; i < rows; i++) {
            lever[i][at] = 0.0;
        }
    }

    double solve(double wishX, double wishZ, double ahead) {
        levers(n, end, speed, haltX, stillX);
        for (int j = 0; j < n; j++) {
            end[j] += ahead * drag[n - 1] * speed[j];
        }
        levers(n, endZ, speed, haltZ, stillZ);
        for (int j = 0; j < n; j++) {
            endZ[j] += ahead * drag[n - 1] * speed[j];
        }
        smooth = SMOOTHEST;
        climb(wishX, wishZ);
        smooth = SMOOTH;
        climb(wishX, wishZ);
        follow();
        double miss = 0.0;
        for (int i = 0; i < rows; i++) {
            double over = at(i) - limit[i];
            miss += over > 0.0 ? over * over : 0.0;
        }
        return miss;
    }

    private void climb(double wishX, double wishZ) {
        double now = value(price, wishX, wishZ);
        for (int round = 0; round < ROUNDS; round++) {
            rounds++;
            follow();
            int free = 0;
            double worst = 0.0;
            for (int i = 0; i < rows; i++) {
                slope[i] = limit[i] - at(i) + price[i] / (2.0 * STIFF);
                if (price[i] > 0.0 || slope[i] < 0.0) {
                    open[free++] = i;
                    worst = Math.max(worst, Math.abs(slope[i]));
                }
            }
            if (worst < SETTLED) {
                return;
            }
            newton(free);
            double size = 1.0;
            boolean fell = false;
            for (int half = 0; half < HALVES && !fell; half++) {
                double fall = 0.0;
                System.arraycopy(price, 0, next, 0, rows);
                for (int k = 0; k < free; k++) {
                    int i = open[k];
                    next[i] = Math.max(0.0, price[i] + size * step[k]);
                    fall += slope[i] * (next[i] - price[i]);
                }
                double then = value(next, wishX, wishZ);
                fell = fall < 0.0 && then <= now + ARMIJO * fall;
                if (fell) {
                    now = then;
                    System.arraycopy(next, 0, price, 0, rows);
                }
                size *= SHORTER;
            }
            if (!fell) {
                value(price, wishX, wishZ);
                return;
            }
        }
    }

    private double value(double[] prices, double wishX, double wishZ) {
        for (int j = 0; j < n; j++) {
            pullX[j] = wishX * end[j] + push[j] * leanX[j];
            pullZ[j] = wishZ * endZ[j] + push[j] * leanZ[j];
        }
        double sum = 0.0;
        for (int i = 0; i < rows; i++) {
            double p = prices[i];
            if (p == 0.0) {
                continue;
            }
            double signed = (side[i] & 1) == 0 ? -p : p;
            double[] pull = side[i] < 2 ? pullX : pullZ;
            double[] by = lever[i];
            for (int j = 0; j < tick[i]; j++) {
                pull[j] -= signed * by[j];
            }
            double start = from(i, side[i] < 2 ? freeX : freeZ);
            sum += p * limit[i] - signed * start + p * p / (4.0 * STIFF);
        }
        for (int j = 0; j < n; j++) {
            double length = Math.sqrt(pullX[j] * pullX[j] + pullZ[j] * pullZ[j] + smooth * smooth * push[j] * push[j]);
            sum += length;
            thrustX[j] = length == 0.0 ? 0.0 : pullX[j] / length;
            thrustZ[j] = length == 0.0 ? 0.0 : pullZ[j] / length;
        }
        return sum;
    }

    private double from(int i, double[] places) {
        int at = tick[i];
        if (!moves[i]) {
            return places[at];
        }
        double wall = (side[i] < 2 ? haltX : haltZ)[at - 1];
        return places[at] - (Double.isNaN(wall) ? places[at - 1] : wall);
    }

    private double at(int i) {
        double place = from(i, side[i] < 2 ? placeX : placeZ);
        return (side[i] & 1) == 0 ? -place : place;
    }

    private void follow() {
        double moveX = 0.0;
        double moveZ = 0.0;
        double sumX = 0.0;
        double sumZ = 0.0;
        placeX[0] = freeX[0];
        placeZ[0] = freeZ[0];
        for (int j = 0; j < n; j++) {
            double slows = j == 0 ? 0.0 : drag[j - 1];
            boolean fromX = !Double.isNaN(haltX[j]);
            boolean fromZ = !Double.isNaN(haltZ[j]);
            moveX = (fromX || stillX[j] ? 0.0 : slows * moveX) + push[j] * thrustX[j];
            moveZ = (fromZ || stillZ[j] ? 0.0 : slows * moveZ) + push[j] * thrustZ[j];
            sumX = fromX ? 0.0 : sumX;
            sumZ = fromZ ? 0.0 : sumZ;
            sumX += moveX;
            sumZ += moveZ;
            placeX[j + 1] = freeX[j + 1] + sumX;
            placeZ[j + 1] = freeZ[j + 1] + sumZ;
        }
    }

    private void newton(int free) {
        for (int a = 0; a < free; a++) {
            Arrays.fill(bend[a], 0, a + 1, 0.0);
            bend[a][a] = 1.0 / (2.0 * STIFF);
        }
        for (int a = 0; a < free; a++) {
            int i = open[a];
            boolean alongX = side[i] < 2;
            double sign = (side[i] & 1) == 0 ? -1.0 : 1.0;
            double[] by = lever[i];
            for (int b = 0; b <= a; b++) {
                int k = open[b];
                boolean same = side[k] < 2 == alongX;
                double both = (side[k] & 1) == 0 ? -sign : sign;
                double[] other = lever[k];
                double sum = 0.0;
                for (int j = Math.min(tick[i], tick[k]) - 1; j >= 0; j--) {
                    double length = Math.sqrt(pullX[j] * pullX[j] + pullZ[j] * pullZ[j] + smooth * smooth * push[j] * push[j]);
                    if (length == 0.0) {
                        continue;
                    }
                    double turn = same ? 1.0 - (alongX ? thrustX[j] * thrustX[j] : thrustZ[j] * thrustZ[j]) : -thrustX[j] * thrustZ[j];
                    sum += by[j] * other[j] * turn / length;
                }
                bend[a][b] += both * sum;
            }
        }
        int held = 0;
        for (int a = 0; a < free; a++) {
            solid[a] = false;
        }
        while (true) {
            if (!face(free)) {
                break;
            }
            int before = held;
            for (int a = 0; a < free; a++) {
                if (!solid[a] && price[open[a]] + step[a] < 0.0) {
                    solid[a] = true;
                    held++;
                }
            }
            if (held == before) {
                double fall = 0.0;
                for (int a = 0; a < free; a++) {
                    fall += slope[open[a]] * step[a];
                }
                if (fall < 0.0) {
                    return;
                }
                break;
            }
        }
        for (int a = 0; a < free; a++) {
            step[a] = -slope[open[a]] / bend[a][a];
        }
    }

    private boolean face(int free) {
        for (int a = 0; a < free; a++) {
            if (solid[a]) {
                step[a] = -price[open[a]];
                continue;
            }
            step[a] = -slope[open[a]];
            for (int b = 0; b < free; b++) {
                step[a] += solid[b] ? bend[Math.max(a, b)][Math.min(a, b)] * price[open[b]] : 0.0;
            }
        }
        for (int a = 0; a < free; a++) {
            if (solid[a]) {
                continue;
            }
            for (int b = 0; b <= a; b++) {
                if (solid[b]) {
                    continue;
                }
                double sum = bend[a][b];
                for (int c = 0; c < b; c++) {
                    sum -= solid[c] ? 0.0 : root[a][c] * root[b][c];
                }
                if (a == b) {
                    if (sum <= EDGE) {
                        return false;
                    }
                    root[a][a] = Math.sqrt(sum);
                } else {
                    root[a][b] = sum / root[b][b];
                }
            }
        }
        for (int a = 0; a < free; a++) {
            if (!solid[a]) {
                for (int c = 0; c < a; c++) {
                    step[a] -= solid[c] ? 0.0 : root[a][c] * step[c];
                }
                step[a] /= root[a][a];
            }
        }
        for (int a = free - 1; a >= 0; a--) {
            if (!solid[a]) {
                for (int c = a + 1; c < free; c++) {
                    step[a] -= solid[c] ? 0.0 : root[c][a] * step[c];
                }
                step[a] /= root[a][a];
            }
        }
        return true;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.Random;

final class PlanKeysRamp {

    private static final int LEAST = 3;
    private static final int MOST = Integer.getInteger("pkc.route.rampMost", 8);
    private static final int SETS = 3;
    private static final double CHANGE = 2.0e-5;

    private final PlanCalmModel model;
    private final boolean wraps;
    private final double[] turned = new double[MOST];
    private final int[] picked = new int[MOST];
    private final int[] best = new int[MOST];
    private final double[][][] pushes = new double[2 * MOST][SETS][2];
    private final double[][][] off = new double[MOST + 1][2][2];
    private double[][] thrust;
    private double change;
    private double least;
    private int from;
    private int to;

    PlanKeysRamp(PlanCalmModel model, boolean wraps) {
        this.model = model;
        this.wraps = wraps;
    }

    static int roughest(double start, double led, double[] yaw, int open, int shut, Random random) {
        double sum = 0.0;
        int out = -1;
        double before = open >= 2 ? PlanCalm.wrap(yaw[open - 1] - yaw[open - 2]) : open == 1 ? PlanCalm.wrap(yaw[0] - start) : led;
        for (int t = open; t < shut; t++) {
            double turn = PlanCalm.wrap(yaw[t] - (t == 0 ? start : yaw[t - 1]));
            double rough = (turn - before) * (turn - before);
            sum += rough;
            out = random.nextDouble() * sum < rough ? t : out;
            before = turn;
        }
        return out;
    }

    boolean lay(double start, int middle, int open, int shut, double[] yaw, int[] set, double[][] thrust, Random random) {
        int size = LEAST + random.nextInt(MOST - LEAST + 1);
        int side = random.nextInt(4);
        from = side == 0 ? middle - size : side == 1 ? middle : middle - random.nextInt(size + 1);
        to = from + size;
        if (middle < 0 || from < open || to >= shut) {
            return false;
        }
        for (int t = from; t < to; t++) {
            if (thrust[0][t] == 0.0 && thrust[1][t] == 0.0) {
                return false;
            }
        }
        this.thrust = thrust;
        change = CHANGE * Math.pow(10.0, 2.0 * random.nextDouble());
        least = Double.MAX_VALUE;
        turn(from == 0 ? start : yaw[from - 1], yaw[to]);
        pick(from, from == 0 ? 0 : set[from - 1], 0.0);
        System.arraycopy(turned, 0, yaw, from, size);
        System.arraycopy(best, 0, set, from, size);
        return true;
    }

    private void turn(double before, double after) {
        double over = wraps ? PlanCalm.wrap(after - before) : after - before;
        for (int t = from; t < to; t++) {
            turned[t - from] = before + over * (t - from + 1) / (to - from + 1);
            for (int s = 0; s < SETS; s++) {
                model.thrust(t, turned[t - from], s, false, pushes[2 * (t - from)][s]);
                model.thrust(t, turned[t - from], s, true, pushes[2 * (t - from) + 1][s]);
            }
        }
    }

    private void pick(int t, int before, double cost) {
        if (cost >= least) {
            return;
        }
        double[] place = off[t - from][0];
        double[] speed = off[t - from][1];
        if (t == to) {
            double end = cost + speed[0] * speed[0] + speed[1] * speed[1];
            if (end < least) {
                least = end;
                System.arraycopy(picked, 0, best, 0, to - from);
            }
            return;
        }
        double[][] push = pushes[2 * (t - from) + ((PlanCalmModel.SETS[before] & PlanCalmModel.W) != 0 ? 1 : 0)];
        double[][] next = off[t - from + 1];
        for (int s = 0; s < SETS; s++) {
            double more = s == before ? 0.0 : change;
            for (int i = 0; i < 2; i++) {
                double moved = model.hit[i][t] != 0 ? 0.0 : speed[i] + push[s][i] - thrust[i][t];
                next[0][i] = place[i] + moved;
                next[1][i] = moved * model.drag[t];
                more += next[0][i] * next[0][i];
            }
            picked[t - from] = s;
            pick(t + 1, s, cost + more);
        }
    }
}

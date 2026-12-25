package de.legoshi.parkourcalc.core.route.far;

import java.util.Arrays;

class RouteTailCourse {

    private static final int ROUNDS = 80;
    private static final double STOPS = 0.005;
    private static final double FULL = 0.995;
    private static final int MENDS = 60;
    private static final double SPARE = 5.0e-4;
    private static final double NEAR = 0.01;
    private static final double SOFT = 1.0e-3;
    private static final double SOFTEST = 1.0e-7;
    private static final double HARD = 1.0e4;
    private static final double WIDEST = 0.5;
    private static final double CLEARLY = 0.12;
    private static final double SHARP = 2.0e-4;
    private static final double LEANS = 1.0e-4;
    private static final double ROUND = 1.0e-5;
    private static final double ROUNDEST = 0.03;
    private static final double ROUNDER = 0.15;
    private static final double ROUGHER = 25.0;

    final RouteTailDesk desk;
    final double[] from;
    final double[] speed;
    final double[] onward;
    final double[][] low;
    final double[][] high;
    final double[][] stops;
    final double[] pushes;
    final double[] drags;
    double[] wx;
    double[] wz;
    double off = Double.POSITIVE_INFINITY;
    private double rounding = ROUNDEST;

    RouteTailCourse(RouteTailDesk desk, int all, double[] from, double[] speed, double[] onward) {
        this.desk = desk;
        this.from = from;
        this.speed = speed;
        this.onward = onward;
        this.low = new double[2][all + 1];
        this.high = new double[2][all + 1];
        this.stops = new double[2][all + 1];
        for (int axis = 0; axis < 2; axis++) {
            Arrays.fill(low[axis], Double.NEGATIVE_INFINITY);
            Arrays.fill(high[axis], Double.POSITIVE_INFINITY);
            Arrays.fill(stops[axis], Double.NaN);
        }
        this.pushes = new double[all];
        this.drags = new double[all];
        this.wx = new double[all];
        this.wz = new double[all];
    }

    void within(int t, int axis, double sign, double edge, double margin) {
        if (sign > 0.0) {
            high[axis][t] = Math.min(high[axis][t], edge - margin);
        } else if (sign < 0.0) {
            low[axis][t] = Math.max(low[axis][t], edge + margin);
        }
    }

    double solve() {
        int all = pushes.length;
        desk.ticks(all);
        reaches();
        int bounds = 0;
        int[] at = desk.at;
        int[] axis = desk.axis;
        double[] free = desk.free;
        double[] pull = desk.pull;
        for (int a = 0; a < 2; a++) {
            double x = from[a];
            double v = speed[a];
            for (int t = 0; t < all; t++) {
                x += v;
                v *= drags[t];
                double unheld = x;
                if (stops[a][t + 1] == stops[a][t + 1]) {
                    x = stops[a][t + 1];
                    v = 0.0;
                }
                if (low[a][t + 1] > Double.NEGATIVE_INFINITY || high[a][t + 1] < Double.POSITIVE_INFINITY) {
                    at[bounds] = t + 1;
                    axis[bounds] = a;
                    free[bounds++] = unheld;
                }
            }
        }
        double far = Math.max(1.0e-9, Math.sqrt(onward[0] * onward[0] + onward[1] * onward[1]));
        Arrays.fill(pull, 0, bounds, 0.0);
        double[] here = desk.here;
        int[] open = desk.open;
        double[] slope = desk.slope;
        rounding = ROUNDEST;
        double value = dual(bounds, far);
        for (int round = 0; round < ROUNDS; round++) {
            if (value > CLEARLY * CLEARLY / 2.0) {
                off = Math.sqrt(2.0 * value);
                return off;
            }
            desk.work += all / 4;
            int moving = 0;
            double steepest = 0.0;
            for (int j = 0; j < bounds; j++) {
                double over = here[j] - high[axis[j]][at[j]];
                double under = here[j] - low[axis[j]][at[j]];
                double g = pull[j] > 0.0 || pull[j] == 0.0 && over > 0.0 ? over - pull[j] : pull[j] < 0.0 || under < 0.0 ? under - pull[j] : 0.0;
                if (g != 0.0 || pull[j] != 0.0) {
                    slope[moving] = g;
                    open[moving++] = j;
                    steepest = Math.max(steepest, Math.abs(g));
                }
            }
            if (steepest < (rounding > ROUND ? SHARP * ROUGHER : SHARP)) {
                if (rounding <= ROUND) {
                    break;
                }
                rounding = Math.max(ROUND, rounding * ROUNDER);
                value = dual(bounds, far);
                continue;
            }
            curves(moving);
            double[] had = desk.had;
            System.arraycopy(pull, 0, had, 0, bounds);
            desk.aimed(moving);
            double[] step = desk.step;
            double size = 1.0;
            boolean better = false;
            for (int tries = 0; tries < 14 && !better; tries++) {
                for (int i = 0; i < moving; i++) {
                    int j = open[i];
                    double next = had[j] + size * step[i];
                    pull[j] = had[j] != 0.0 && next * had[j] < 0.0 || had[j] == 0.0 && next * slope[i] < 0.0 ? 0.0 : next;
                }
                double now = dual(bounds, far);
                better = now >= value;
                value = better ? now : value;
                size *= 0.4;
            }
            if (!better) {
                System.arraycopy(had, 0, pull, 0, bounds);
                boolean sharpest = rounding <= ROUND;
                rounding = Math.max(ROUND, rounding * ROUNDER);
                value = dual(bounds, far);
                if (sharpest) {
                    break;
                }
            }
        }
        off = 0.0;
        for (int j = 0; j < bounds; j++) {
            off = Math.max(off, Math.abs(pull[j]));
        }
        for (int t = 0; t < all; t++) {
            wx[t] = -desk.qx[t] / desk.sizes[t];
            wz[t] = -desk.qz[t] / desk.sizes[t];
        }
        return off;
    }

    private void reaches() {
        int all = pushes.length;
        for (int a = 0; a < 2; a++) {
            double[] reach = a == 0 ? desk.reach : desk.reachZ;
            Arrays.fill(reach, 0, all * (all + 1), 0.0);
            for (int t = 0; t < all; t++) {
                int row = t * (all + 1);
                double share = 1.0;
                double sum = 0.0;
                for (int k = t; k < all; k++) {
                    sum += share;
                    reach[row + k + 1] = sum;
                    share *= drags[k];
                    if (stops[a][k + 1] == stops[a][k + 1]) {
                        break;
                    }
                }
            }
        }
    }

    private void curves(int moving) {
        double[] curve = desk.curve(moving);
        for (int t = 0; t < pushes.length; t++) {
            curves(curve, moving, t);
        }
        for (int i = 0; i < moving; i++) {
            curve[i * moving + i] += 1.0;
        }
    }

    private void curves(double[] curve, int moving, int t) {
        int[] at = desk.at;
        int[] axis = desk.axis;
        int[] open = desk.open;
        int row = t * (pushes.length + 1);
        double part = pushes[t] / desk.sizes[t];
        double qx = desk.qx[t] / desk.sizes[t];
        double qz = desk.qz[t] / desk.sizes[t];
        for (int i = 0; i < moving; i++) {
            double weight = (axis[open[i]] == 0 ? desk.reach : desk.reachZ)[row + at[open[i]]];
            if (weight == 0.0) {
                continue;
            }
            int over = i * moving;
            int side = axis[open[i]];
            double qi = side == 0 ? qx : qz;
            for (int k = 0; k <= i; k++) {
                int other = axis[open[k]];
                double same = side == other ? 1.0 : 0.0;
                curve[over + k] += part * weight * (other == 0 ? desk.reach : desk.reachZ)[row + at[open[k]]] * (same - qi * (other == 0 ? qx : qz));
            }
        }
    }

    double walks(double[] turn, double[][] at, boolean held) {
        double worst = 0.0;
        for (int a = 0; a < 2; a++) {
            double x = from[a];
            double v = speed[a];
            for (int t = 0; t < pushes.length; t++) {
                v = Math.abs(v) < STOPS ? 0.0 : v;
                v += pushes[t] * (a == 0 ? StrictMath.cos(turn[t]) : StrictMath.sin(turn[t]));
                x += v;
                v *= drags[t];
                at[a][t + 1] = x;
                worst = Math.max(worst, Math.max(x - high[a][t + 1], low[a][t + 1] - x));
                if (stops[a][t + 1] == stops[a][t + 1]) {
                    x = stops[a][t + 1];
                    v = 0.0;
                    at[a][t + 1] = held ? x : at[a][t + 1];
                }
            }
        }
        desk.work += pushes.length / 2;
        return worst;
    }

    private double merit(double[][] at) {
        double sum = 0.0;
        for (int a = 0; a < 2; a++) {
            for (int t = 1; t <= pushes.length; t++) {
                double off = Math.max(0.0, Math.max(at[a][t] - high[a][t], low[a][t] - at[a][t]) + SPARE);
                sum += off * off;
            }
        }
        return sum;
    }

    private double[] step(double[] turn, double[][] at, double soft) {
        int all = pushes.length;
        int held = 0;
        desk.bounds(4 * all);
        int[] when = desk.at;
        int[] axis = desk.axis;
        double[] lacks = desk.free;
        for (int a = 0; a < 2; a++) {
            for (int t = 1; t <= all; t++) {
                double over = at[a][t] - high[a][t] + SPARE;
                double under = low[a][t] + SPARE - at[a][t];
                double off = Math.max(over, under);
                if (off > -NEAR) {
                    when[held] = t;
                    axis[held] = a;
                    lacks[held++] = off <= 0.0 ? 0.0 : over > under ? -over : under;
                }
            }
        }
        double[] slope = desk.slopes(held * all);
        for (int j = 0; j < held; j++) {
            double sum = 0.0;
            for (int t = when[j] - 1; t >= 0 && (t == when[j] - 1 || stops[axis[j]][t + 1] != stops[axis[j]][t + 1]); t--) {
                sum = 1.0 + drags[t] * sum;
                slope[j * all + t] = pushes[t] * sum * (axis[j] == 0 ? -StrictMath.sin(turn[t]) : StrictMath.cos(turn[t]));
            }
        }
        double[] curve = desk.curve(held);
        for (int i = 0; i < held; i++) {
            for (int k = 0; k <= i; k++) {
                double sum = 0.0;
                for (int t = 0; t < all; t++) {
                    sum += slope[i * all + t] * slope[k * all + t];
                }
                curve[i * held + k] = sum;
            }
            curve[i * held + i] += soft;
        }
        desk.work += held * held / 4;
        RouteTailDesk.solved(curve, lacks, held);
        double[] step = new double[all];
        double widest = 0.0;
        for (int t = 0; t < all; t++) {
            for (int j = 0; j < held; j++) {
                step[t] += slope[j * all + t] * lacks[j];
            }
            widest = Math.max(widest, Math.abs(step[t]));
        }
        double scale = Math.min(1.0, WIDEST / Math.max(1.0e-9, widest));
        for (int t = 0; t < all; t++) {
            step[t] *= scale;
        }
        return step;
    }

    void turns() {
        int all = pushes.length;
        double[] turn = new double[all];
        double side = 1.0;
        for (int t = 0; t < all; t++) {
            double size = Math.min(1.0, Math.sqrt(wx[t] * wx[t] + wz[t] * wz[t]));
            turn[t] = StrictMath.atan2(wz[t], wx[t]);
            if (size < FULL) {
                turn[t] += side * StrictMath.acos(size);
                side = -side;
            }
        }
        double[][] at = new double[2][all + 1];
        walks(turn, at, false);
        double merit = merit(at);
        double soft = SOFT;
        for (int round = 0; round < MENDS && merit > 0.0 && soft < HARD; round++) {
            double[] step = step(turn, at, soft);
            double[] next = new double[all];
            for (int t = 0; t < all; t++) {
                next[t] = turn[t] + step[t];
            }
            double[][] there = new double[2][all + 1];
            walks(next, there, false);
            double now = merit(there);
            if (now < merit) {
                merit = now;
                turn = next;
                at = there;
                soft = Math.max(SOFTEST, soft / 5.0);
            } else {
                soft *= 6.0;
            }
        }
        off = walks(turn, at, false);
        for (int t = 0; t < all; t++) {
            wx[t] = StrictMath.cos(turn[t]);
            wz[t] = StrictMath.sin(turn[t]);
        }
    }

    private double dual(int bounds, double far) {
        int all = pushes.length;
        double[] here = desk.here;
        double[] free = desk.free;
        double[] pull = desk.pull;
        int[] at = desk.at;
        int[] axis = desk.axis;
        double value = 0.0;
        for (int j = 0; j < bounds; j++) {
            here[j] = free[j];
            value += pull[j] * (free[j] - (pull[j] > 0.0 ? high[axis[j]][at[j]] : pull[j] < 0.0 ? low[axis[j]][at[j]] : 0.0)) - 0.5 * pull[j] * pull[j];
        }
        for (int t = 0; t < all; t++) {
            value -= pushes[t] * pulled(t, bounds, far);
        }
        return value;
    }

    private double pulled(int t, int bounds, double far) {
        double[] reach = desk.reach;
        double[] pull = desk.pull;
        double[] here = desk.here;
        int[] at = desk.at;
        int[] axis = desk.axis;
        int row = t * (pushes.length + 1);
        double qx = -LEANS * reach[row + pushes.length] * onward[0] / far;
        double qz = -LEANS * desk.reachZ[row + pushes.length] * onward[1] / far;
        for (int j = 0; j < bounds; j++) {
            double more = pull[j] == 0.0 ? 0.0 : pull[j] * (axis[j] == 0 ? reach : desk.reachZ)[row + at[j]];
            if (axis[j] == 0) {
                qx += more;
            } else {
                qz += more;
            }
        }
        double size = Math.sqrt(qx * qx + qz * qz + rounding * rounding);
        for (int j = 0; j < bounds; j++) {
            here[j] -= (axis[j] == 0 ? reach : desk.reachZ)[row + at[j]] * pushes[t] * (axis[j] == 0 ? qx : qz) / size;
        }
        desk.qx[t] = qx;
        desk.qz[t] = qz;
        desk.sizes[t] = size;
        return size;
    }
}

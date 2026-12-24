package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class RouteTailSpeed {

    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int LEAP = RUN | FastMovement.JUMP;
    private static final int SLANTED = RUN | FastMovement.A;
    private static final float SLANT = 45.0F;
    private static final double SAME = 0.01;
    private static final double LEAST = 1.0e-6;
    private static final double INSIDE = 0.004;
    private static final double DEEP = 1.0;
    private static final double SHORT = 10.0;
    private static final double JUMP = 0.42;
    private static final double COVER = 0.15;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    private static final int LONGEST = 160;
    private static final int LONGEST_FLIGHT = 60;
    private static final int LONGEST_RUN = 20;
    private static final int LONGEST_STAY = 2;
    private static final int ROUNDS = Integer.getInteger("pkc.speed.rounds", 80);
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
    private static final double LEANS = Double.parseDouble(System.getProperty("pkc.speed.leans", "1.0e-4"));
    private static final double ROUND = Double.parseDouble(System.getProperty("pkc.speed.round", "1.0e-5"));
    private static final double ROUNDEST = Double.parseDouble(System.getProperty("pkc.speed.roundest", "0.03"));
    private static final double ROUNDER = Double.parseDouble(System.getProperty("pkc.speed.rounder", "0.15"));
    private static final double ROUGHER = 25.0;
    private static final double FITS = Double.parseDouble(System.getProperty("pkc.speed.fits", "0.004"));
    private static final double SLANT_NEAR = 0.25;
    private static final double[] BENT = {6.0, 2.0, 0.7, 0.2};
    private static final int BENDS = 700;
    private static final double BEND_NEAR = 0.01;
    private static final int MOST_FLOWN = 12;
    private static final int MOST_LONGER = 5;
    private static final double WIDE = 0.02;

    private static final int GROUND = 0;
    private static final int JUMPS = 1;
    private static final int AIR = 2;
    private static final int ASLANT = 3;
    private static final int FIRST = 4;
    private static final int FIRST_JUMP = 5;

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final AABB[] pads;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    private final Random random;
    private final long most;
    private final double[][] push;
    private final double[][] drag;
    private double needed = Double.NEGATIVE_INFINITY;
    private double until = Double.POSITIVE_INFINITY;
    private int ticks;
    private double clearly = CLEARLY;
    long work;
    double miss = Double.POSITIVE_INFINITY;
    double bound = Double.POSITIVE_INFINITY;
    int asked;
    int flown;

    private final class Timing {
        final int[] kind;
        final boolean slants;
        final double inside;
        final double[][] low;
        final double[][] high;
        double[] wx;
        double[] wz;
        final double[] pushes;
        final double[] drags;
        double off = SHORT;
        double rounding = ROUNDEST;
        int[] ground;
        int runs;
        int longer;

        Timing(int[] grounds, int[] flights, boolean slants, double inside) {
            this.inside = inside;
            int all = 0;
            for (int i = 0; i < grounds.length; i++) {
                all += grounds[i] + flights[i];
            }
            this.kind = new int[all];
            this.slants = slants;
            this.low = new double[2][all + 1];
            this.high = new double[2][all + 1];
            for (int axis = 0; axis < 2; axis++) {
                Arrays.fill(low[axis], Double.NEGATIVE_INFINITY);
                Arrays.fill(high[axis], Double.POSITIVE_INFINITY);
            }
            int t = 0;
            for (int i = 0; i < grounds.length; i++) {
                for (int g = 0; g < grounds[i]; g++, t++) {
                    kind[t] = GROUND;
                    within(t, pads[i]);
                }
                int takeoff = t;
                kind[t++] = JUMPS;
                while (t < takeoff + flights[i]) {
                    kind[t++] = AIR;
                }
                within(t - 1, pads[i + 1]);
                rises(takeoff, i);
            }
            within(all, pads[pads.length - 1]);
            this.wx = new double[all];
            this.wz = new double[all];
            this.pushes = new double[all];
            this.drags = new double[all];
            int pad = -1;
            int next = 0;
            for (int k = 0; k < all; k++) {
                boolean lands = k == 0 || kind[k] != AIR && (kind[k - 1] == AIR || k == next);
                pad += lands ? 1 : 0;
                next = kind[k] == JUMPS ? k + flights[pad] : next;
                pushes[k] = push[pad][k == 0 ? kind[k] == JUMPS ? FIRST_JUMP : FIRST : kind[k] == AIR && slants ? ASLANT : kind[k]];
                drags[k] = drag[pad][kind[k]];
            }
        }

        private void within(int t, AABB pad) {
            low[0][t] = Math.max(low[0][t], pad.min.x + inside);
            high[0][t] = Math.min(high[0][t], pad.max.x - inside);
            low[1][t] = Math.max(low[1][t], pad.min.z + inside);
            high[1][t] = Math.min(high[1][t], pad.max.z - inside);
        }

        private void rises(int takeoff, int i) {
            double up = pads[i + 1].min.y - pads[i].min.y;
            if (up <= SAME) {
                return;
            }
            double[] gaps = {pads[i + 1].min.x - pads[i].max.x, pads[i].min.x - pads[i + 1].max.x, pads[i + 1].min.z - pads[i].max.z, pads[i].min.z - pads[i + 1].max.z};
            int side = 0;
            for (int k = 1; k < 4; k++) {
                side = gaps[k] > gaps[side] ? k : side;
            }
            double y = 0.0;
            double vy = JUMP;
            for (int t = takeoff; t < kind.length && y + vy < up; t++) {
                y += vy;
                vy = (vy - GRAVITY) * DRAG;
                int axis = side / 2;
                if (side % 2 == 0) {
                    high[axis][t + 1] = Math.min(high[axis][t + 1], (axis == 0 ? pads[i + 1].min.x : pads[i + 1].min.z) - LEAST);
                } else {
                    low[axis][t + 1] = Math.max(low[axis][t + 1], (axis == 0 ? pads[i + 1].max.x : pads[i + 1].max.z) + LEAST);
                }
            }
        }

        double solve() {
            int all = kind.length;
            double[][] reach = new double[all][all + 1];
            for (int t = 0; t < all; t++) {
                double share = 1.0;
                double sum = 0.0;
                for (int k = t; k < all; k++) {
                    sum += share;
                    reach[t][k + 1] = sum;
                    share *= drags[k];
                }
            }
            int bounds = 0;
            int[] at = new int[2 * all];
            int[] axis = new int[2 * all];
            double[] free = new double[2 * all];
            double[] pull = new double[2 * all];
            for (int a = 0; a < 2; a++) {
                double x = a == 0 ? origin.posX : origin.posZ;
                double v = a == 0 ? origin.motionX : origin.motionZ;
                for (int t = 0; t < all; t++) {
                    x += v;
                    v *= drags[t];
                    if (low[a][t + 1] > Double.NEGATIVE_INFINITY || high[a][t + 1] < Double.POSITIVE_INFINITY) {
                        at[bounds] = t + 1;
                        axis[bounds] = a;
                        free[bounds++] = x;
                    }
                }
            }
            AABB last = pads[pads.length - 1];
            double[] onward = {(last.min.x + last.max.x) / 2.0 - origin.posX, (last.min.z + last.max.z) / 2.0 - origin.posZ};
            double far = Math.max(1.0e-9, Math.sqrt(onward[0] * onward[0] + onward[1] * onward[1]));
            double[] here = new double[bounds];
            double[][] q = new double[2][all];
            double[] sizes = new double[all];
            rounding = ROUNDEST;
            double value = dual(reach, at, axis, free, pull, bounds, onward, far, here, q, sizes);
            for (int round = 0; round < ROUNDS; round++) {
                if (value > clearly * clearly / 2.0) {
                    off = Math.sqrt(2.0 * value);
                    return off;
                }
                work += all / 4;
                int moving = 0;
                int[] open = new int[bounds];
                double[] slope = new double[bounds];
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
                    value = dual(reach, at, axis, free, pull, bounds, onward, far, here, q, sizes);
                    continue;
                }
                double[][] curve = new double[moving][moving];
                for (int t = 0; t < all; t++) {
                    double part = pushes[t] / sizes[t];
                    double qx = q[0][t] / sizes[t];
                    double qz = q[1][t] / sizes[t];
                    for (int i = 0; i < moving; i++) {
                        double wi = reach[t][at[open[i]]];
                        double qi = axis[open[i]] == 0 ? qx : qz;
                        for (int k = 0; wi != 0.0 && k <= i; k++) {
                            double wk = reach[t][at[open[k]]];
                            double same = axis[open[i]] == axis[open[k]] ? 1.0 : 0.0;
                            curve[i][k] += part * wi * wk * (same - qi * (axis[open[k]] == 0 ? qx : qz));
                        }
                    }
                }
                for (int i = 0; i < moving; i++) {
                    curve[i][i] += 1.0;
                }
                double[] had = pull.clone();
                double[] step = aimed(curve, slope, had, open, moving);
                double size = 1.0;
                boolean better = false;
                for (int tries = 0; tries < 14 && !better; tries++) {
                    for (int i = 0; i < moving; i++) {
                        int j = open[i];
                        double next = had[j] + size * step[i];
                        pull[j] = had[j] != 0.0 && next * had[j] < 0.0 || had[j] == 0.0 && next * slope[i] < 0.0 ? 0.0 : next;
                    }
                    double now = dual(reach, at, axis, free, pull, bounds, onward, far, here, q, sizes);
                    better = now >= value;
                    value = better ? now : value;
                    size *= 0.4;
                }
                if (Boolean.getBoolean("pkc.speed.rounds.told") && (round % 5 == 4 || !better)) {
                    System.out.println(String.format("ROUND %d of %s value %.3g rounding %.2g steepest %.3g moving %d size %.3g %s", round, Arrays.toString(ground), value, rounding, steepest, moving, size, better));
                }
                if (!better) {
                    System.arraycopy(had, 0, pull, 0, bounds);
                    boolean sharpest = rounding <= ROUND;
                    rounding = Math.max(ROUND, rounding * ROUNDER);
                    value = dual(reach, at, axis, free, pull, bounds, onward, far, here, q, sizes);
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
                wx[t] = -q[0][t] / sizes[t];
                wz[t] = -q[1][t] / sizes[t];
            }
            return off;
        }

        private double walks(double[] turn, double[][] at) {
            double worst = 0.0;
            for (int a = 0; a < 2; a++) {
                double x = a == 0 ? origin.posX : origin.posZ;
                double v = a == 0 ? origin.motionX : origin.motionZ;
                for (int t = 0; t < kind.length; t++) {
                    v = Math.abs(v) < STOPS ? 0.0 : v;
                    v += pushes[t] * (a == 0 ? StrictMath.cos(turn[t]) : StrictMath.sin(turn[t]));
                    x += v;
                    v *= drags[t];
                    at[a][t + 1] = x;
                    worst = Math.max(worst, Math.max(x - high[a][t + 1], low[a][t + 1] - x));
                }
            }
            work += kind.length / 2;
            return worst;
        }

        private double merit(double[][] at) {
            double sum = 0.0;
            for (int a = 0; a < 2; a++) {
                for (int t = 1; t <= kind.length; t++) {
                    double off = Math.max(0.0, Math.max(at[a][t] - high[a][t], low[a][t] - at[a][t]) + SPARE);
                    sum += off * off;
                }
            }
            return sum;
        }

        private double[] step(double[] turn, double[][] at, double soft) {
            int all = kind.length;
            int held = 0;
            int[] when = new int[4 * all];
            int[] axis = new int[4 * all];
            double[] lacks = new double[4 * all];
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
            double[][] slope = new double[held][all];
            for (int j = 0; j < held; j++) {
                double sum = 0.0;
                for (int t = when[j] - 1; t >= 0; t--) {
                    sum = 1.0 + drags[t] * sum;
                    slope[j][t] = pushes[t] * sum * (axis[j] == 0 ? -StrictMath.sin(turn[t]) : StrictMath.cos(turn[t]));
                }
            }
            double[][] curve = new double[held][held];
            for (int i = 0; i < held; i++) {
                for (int k = 0; k <= i; k++) {
                    for (int t = 0; t < all; t++) {
                        curve[i][k] += slope[i][t] * slope[k][t];
                    }
                }
                curve[i][i] += soft;
            }
            work += held * held / 4;
            double[] pulls = solved(curve, lacks, held);
            double[] step = new double[all];
            double widest = 0.0;
            for (int t = 0; t < all; t++) {
                for (int j = 0; j < held; j++) {
                    step[t] += slope[j][t] * pulls[j];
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
            int all = kind.length;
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
            walks(turn, at);
            double merit = merit(at);
            double soft = SOFT;
            for (int round = 0; round < MENDS && merit > 0.0 && soft < HARD; round++) {
                double[] step = step(turn, at, soft);
                double[] next = new double[all];
                for (int t = 0; t < all; t++) {
                    next[t] = turn[t] + step[t];
                }
                double[][] there = new double[2][all + 1];
                walks(next, there);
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
            double least = walks(turn, at);
            double[] best = turn;
            off = least;
            for (int t = 0; t < all; t++) {
                wx[t] = StrictMath.cos(best[t]);
                wz[t] = StrictMath.sin(best[t]);
            }
        }

        private double dual(double[][] reach, int[] at, int[] axis, double[] free, double[] pull, int bounds, double[] onward, double far, double[] here, double[][] q, double[] sizes) {
            int all = kind.length;
            double value = 0.0;
            for (int j = 0; j < bounds; j++) {
                here[j] = free[j];
                value += pull[j] * (free[j] - (pull[j] > 0.0 ? high[axis[j]][at[j]] : pull[j] < 0.0 ? low[axis[j]][at[j]] : 0.0)) - 0.5 * pull[j] * pull[j];
            }
            for (int t = 0; t < all; t++) {
                q[0][t] = -LEANS * reach[t][all] * onward[0] / far;
                q[1][t] = -LEANS * reach[t][all] * onward[1] / far;
                for (int j = 0; j < bounds; j++) {
                    q[axis[j]][t] += pull[j] == 0.0 ? 0.0 : pull[j] * reach[t][at[j]];
                }
                sizes[t] = Math.sqrt(q[0][t] * q[0][t] + q[1][t] * q[1][t] + rounding * rounding);
                value -= pushes[t] * sizes[t];
                for (int j = 0; j < bounds; j++) {
                    here[j] -= reach[t][at[j]] * pushes[t] * q[axis[j]][t] / sizes[t];
                }
            }
            return value;
        }
    }

    private static double[] aimed(double[][] curve, double[] slope, double[] had, int[] open, int moving) {
        boolean[] rests = new boolean[moving];
        double[] step = new double[moving];
        boolean changes = true;
        for (int turn = 0; turn < moving && changes; turn++) {
            int free = 0;
            int[] at = new int[moving];
            for (int i = 0; i < moving; i++) {
                if (!rests[i]) {
                    at[free++] = i;
                }
            }
            double[][] left = new double[free][free];
            double[] wants = new double[free];
            for (int i = 0; i < free; i++) {
                wants[i] = slope[at[i]];
                for (int k = 0; k <= i; k++) {
                    left[i][k] = curve[at[i]][at[k]];
                }
                for (int k = 0; k < moving; k++) {
                    wants[i] += rests[k] ? had[open[k]] * curve[Math.max(at[i], k)][Math.min(at[i], k)] : 0.0;
                }
            }
            double[] out = solved(left, wants, free);
            changes = false;
            for (int i = 0; i < free; i++) {
                double was = had[open[at[i]]];
                double next = was + out[i];
                step[at[i]] = out[i];
                if (was != 0.0 && next * was < 0.0 || was == 0.0 && next * slope[at[i]] < 0.0) {
                    rests[at[i]] = true;
                    step[at[i]] = -was;
                    changes = true;
                }
            }
        }
        return step;
    }

    private static double[] solved(double[][] curve, double[] slope, int size) {
        double[] out = slope.clone();
        for (int i = 0; i < size; i++) {
            for (int k = 0; k <= i; k++) {
                double sum = curve[i][k];
                for (int m = 0; m < k; m++) {
                    sum -= curve[i][m] * curve[k][m];
                }
                curve[i][k] = i == k ? Math.sqrt(Math.max(1.0e-12, sum)) : sum / curve[k][k];
            }
        }
        for (int i = 0; i < size; i++) {
            for (int m = 0; m < i; m++) {
                out[i] -= curve[i][m] * out[m];
            }
            out[i] /= curve[i][i];
        }
        for (int i = size - 1; i >= 0; i--) {
            for (int m = i + 1; m < size; m++) {
                out[i] -= curve[m][i] * out[m];
            }
            out[i] /= curve[i][i];
        }
        return Arrays.copyOf(out, size);
    }

    RouteTailSpeed(IntFunction<FastWorld> worlds, FastPlayer origin, List<AABB> places, int seed, long most, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.origin = origin;
        this.pads = places.toArray(new AABB[0]);
        this.push = new double[pads.length][6];
        this.drag = new double[pads.length][3];
        this.most = most;
        this.stopped = stopped;
        this.movement = Movement189.on(worlds.apply(0));
        this.random = new Random(seed);
    }

    RouteTailSpeed until(double until) {
        this.until = until;
        return this;
    }

    RouteTailSpeed springs(double bounce) {
        this.needed = bounce;
        return this;
    }

    double apart(double far) {
        clearly = far;
        int[] flights = flights();
        if (flights != null) {
            for (int[] group : grounds(flights.length)) {
                if (!stops() && bound > FITS) {
                    soonest(group, flights, false);
                }
            }
        }
        clearly = CLEARLY;
        return bound;
    }

    private int[] flights() {
        int[] flights = new int[pads.length - 1];
        for (int i = 0; i < flights.length; i++) {
            flights[i] = flight(pads[i + 1].min.y - pads[i].min.y);
            if (flights[i] < 0) {
                return null;
            }
        }
        return origin.onGround && measures() ? flights : null;
    }

    void landings(int count, Consumer<RouteTailRun.Arrival> found) {
        int[] flights = flights();
        if (flights == null) {
            return;
        }
        int landed = 0;
        for (int pass = 0; pass < 2 && landed == 0; pass++) {
            if (pass == 1 && bound > SLANT_NEAR) {
                break;
            }
            PriorityQueue<Timing> open = new PriorityQueue<Timing>((a, b) -> Integer.compare(a.kind.length, b.kind.length));
            for (int[] ground : grounds(flights.length)) {
                Timing soonest = stops() ? null : soonest(ground, flights, pass == 1);
                if (soonest != null) {
                    open.add(soonest);
                }
            }
            for (int tries = 0; tries < MOST_FLOWN && landed < count && !open.isEmpty() && !stops(); tries++) {
                Timing timing = open.poll();
                if (timing.kind.length > until) {
                    break;
                }
                RouteTailRun.Arrival arrival = lands(timing);
                if (arrival != null) {
                    landed++;
                    miss = 0.0;
                    found.accept(arrival);
                } else {
                    Timing next = timing.longer < MOST_LONGER ? longer(timing, flights) : null;
                    if (next != null) {
                        open.add(next);
                    }
                }
            }
        }
        miss = Math.min(miss, Math.max(LEAST, bound));
    }

    private Timing longer(Timing timing, int[] flights) {
        for (int longer = timing.longer + 1; longer <= MOST_LONGER; longer++) {
            Timing next = timing(longer(timing.ground, timing.runs, timing.ground[timing.runs] + longer - timing.longer - (timing.longer == 0 ? 1 : 0)), timing.runs, flights, timing.slants, WIDE);
            next.longer = longer;
            if (next.kind.length > Math.min(until, LONGEST) || stops()) {
                return null;
            }
            if (off(next) <= FITS) {
                return next;
            }
        }
        return null;
    }

    private Timing soonest(int[] group, int[] flights, boolean slants) {
        int runs = group[group.length - 1];
        int[] ground = Arrays.copyOf(group, group.length - 1);
        int least = 0;
        for (int i = 0; i < ground.length; i++) {
            least += ground[i] + flights[i];
        }
        int low = runs > 0 ? LONGEST_STAY + 1 : 0;
        int high = (int) Math.min(LONGEST_RUN, Math.min(until, LONGEST) - least);
        if (high < low) {
            return null;
        }
        Timing best = timing(longer(ground, runs, high), runs, flights, slants, INSIDE);
        if (off(best) > FITS) {
            return null;
        }
        while (low < high && !stops()) {
            int middle = (low + high) / 2;
            Timing half = timing(longer(ground, runs, middle), runs, flights, slants, INSIDE);
            if (off(half) <= FITS) {
                best = half;
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return best;
    }

    private Timing timing(int[] ground, int runs, int[] flights, boolean slants, double inside) {
        Timing out = new Timing(ground, flights, slants, inside);
        out.ground = ground;
        out.runs = runs;
        return out;
    }

    private double off(Timing timing) {
        asked++;
        double off = timing.solve();
        bound = Math.min(bound, off);
        return off;
    }

    private static int[] longer(int[] ground, int runs, int ticks) {
        int[] out = ground.clone();
        out[runs] = ticks;
        return out;
    }

    private boolean stops() {
        return work > most || stopped.getAsBoolean();
    }

    private static List<int[]> grounds(int leaps) {
        List<int[]> out = new ArrayList<int[]>();
        for (int runs = 0; runs < leaps; runs++) {
            int codes = 1;
            for (int i = 1; i < leaps; i++) {
                codes *= LONGEST_STAY + 1;
            }
            for (int code = 0; code < codes; code++) {
                int[] one = new int[leaps + 1];
                int rest = code;
                for (int i = 0; i < leaps; i++) {
                    if (i != runs) {
                        one[i] = rest % (LONGEST_STAY + 1);
                        rest /= LONGEST_STAY + 1;
                    }
                }
                one[leaps] = runs;
                out.add(one);
            }
        }
        return out;
    }

    private static int flight(double up) {
        double y = 0.0;
        double vy = JUMP;
        for (int t = 1; t < LONGEST_FLIGHT; t++) {
            if (vy < 0.0 && y + vy <= up) {
                return y >= up ? t : -1;
            }
            y += vy;
            vy = (vy - GRAVITY) * DRAG;
        }
        return -1;
    }

    private boolean measures() {
        for (int pad = 0; pad < pads.length - 1; pad++) {
            boolean known = pad == 0 && measures(pad, origin.copy()) || measures(pad, centred(pads[pad]));
            if (!known && pad == 0) {
                return false;
            }
            if (!known) {
                System.arraycopy(push[0], 0, push[pad], 0, push[pad].length);
                System.arraycopy(drag[0], 0, drag[pad], 0, drag[pad].length);
            }
        }
        return true;
    }

    private FastPlayer centred(AABB pad) {
        FastPlayer stands = origin.copy();
        double x = (pad.min.x + pad.max.x) / 2.0 - origin.posX;
        double z = (pad.min.z + pad.max.z) / 2.0 - origin.posZ;
        double y = pad.min.y - origin.posY;
        stands.posX += x;
        stands.minX += x;
        stands.maxX += x;
        stands.posY += y;
        stands.minY += y;
        stands.maxY += y;
        stands.posZ += z;
        stands.minZ += z;
        stands.maxZ += z;
        return stands;
    }

    private boolean measures(int pad, FastPlayer stands) {
        for (int side = 0; side < 4; side++) {
            float yaw = 90.0F * side;
            FastPlayer p = stands.copy();
            boolean clear = measure(p, RUN, yaw, pad, FIRST, GROUND) && p.onGround;
            FastPlayer q = p.copy();
            clear = clear && measure(p, RUN, yaw, pad, GROUND, GROUND) && measure(q, LEAP, yaw, pad, JUMPS, JUMPS);
            FastPlayer s = q.copy();
            clear = clear && measure(q, RUN, yaw, pad, AIR, AIR) && measure(s, SLANTED, yaw + SLANT, pad, ASLANT, AIR) && measure(stands.copy(), LEAP, yaw, pad, FIRST_JUMP, JUMPS);
            if (clear) {
                return true;
            }
        }
        return false;
    }

    private boolean measure(FastPlayer p, int key, float yaw, int pad, int kind, int slows) {
        double x = p.posX;
        double z = p.posZ;
        double vx = p.motionX;
        double vz = p.motionZ;
        p.yaw = yaw;
        movement.world(worlds.apply(0));
        movement.tick(p, key);
        work++;
        double mx = p.posX - x;
        double mz = p.posZ - z;
        push[pad][kind] = Math.sqrt((mx - vx) * (mx - vx) + (mz - vz) * (mz - vz));
        double moved = Math.abs(mx) > Math.abs(mz) ? mx : mz;
        drag[pad][slows] = Math.abs(moved) > 1.0e-6 ? (Math.abs(mx) > Math.abs(mz) ? p.motionX : p.motionZ) / moved : 0.546;
        return !p.collidedHorizontally;
    }

    private RouteTailRun.Arrival lands(Timing timing) {
        flown++;
        timing.turns();
        int[] keys = new int[timing.kind.length];
        float[] yaws = new float[keys.length];
        for (int t = 0; t < keys.length; t++) {
            boolean slants = timing.slants && timing.kind[t] == AIR;
            keys[t] = timing.kind[t] == JUMPS ? LEAP : slants ? SLANTED : RUN;
            yaws[t] = (float) Angles.deg(Math.atan2(-timing.wx[t], timing.wz[t])) + (slants ? SLANT : 0.0F);
        }
        if (Boolean.getBoolean("pkc.speed.told")) {
            told(timing, keys, yaws);
        }
        FastPlayer p = origin.copy();
        double least = again(p, keys, yaws);
        double had = least;
        miss = Math.min(miss, Math.max(LEAST, least));
        if (least == 0.0) {
            return new RouteTailRun.Arrival(Arrays.copyOf(keys, ticks), Arrays.copyOf(yaws, ticks), p);
        }
        if (timing.off > timing.inside + BEND_NEAR) {
            if (Boolean.getBoolean("pkc.speed.told")) {
                System.out.println("FLOWN off " + timing.off + " all " + keys.length + " longer " + timing.longer + " no bends");
            }
            return null;
        }
        for (int i = 0; i < BENDS && least < SHORT / 2.0 && !stops(); i++) {
            float[] next = yaws.clone();
            int from = random.nextInt(next.length);
            int to = from + 1 + random.nextInt(next.length - from);
            float by = (float) (BENT[random.nextInt(BENT.length)] * random.nextGaussian());
            for (int t = from; t < to; t++) {
                next[t] += by;
            }
            p = origin.copy();
            double now = again(p, keys, next);
            if (now == 0.0) {
                return new RouteTailRun.Arrival(Arrays.copyOf(keys, ticks), Arrays.copyOf(next, ticks), p);
            }
            if (now <= least) {
                least = now;
                yaws = next;
            }
        }
        miss = Math.min(miss, Math.max(LEAST, least));
        if (Boolean.getBoolean("pkc.speed.told")) {
            System.out.println("FLOWN off " + timing.off + " all " + keys.length + " longer " + timing.longer + " first " + had + " then " + least);
        }
        return null;
    }

    private void told(Timing timing, int[] keys, float[] yaws) {
        FastPlayer p = origin.copy();
        double x = p.posX;
        double z = p.posZ;
        double vx = p.motionX;
        double vz = p.motionZ;
        for (int t = 0; t < keys.length; t++) {
            vx += timing.pushes[t] * timing.wx[t];
            vz += timing.pushes[t] * timing.wz[t];
            x += vx;
            z += vz;
            double bx = p.motionX;
            double bz = p.motionZ;
            boolean ground = p.onGround;
            p.yaw = yaws[t];
            movement.world(worlds.apply(t));
            movement.tick(p, keys[t]);
            if (Math.abs(p.posX - x) > 0.003 || Math.abs(p.posZ - z) > 0.003) {
                System.out.println(String.format("OFF at %d of %d kind %d w %.3f yaw %.1f model %.4f %.4f sim %.4f %.4f before v %.4f %.4f ground %b wall %b", t, keys.length, timing.kind[t], Math.sqrt(timing.wx[t] * timing.wx[t] + timing.wz[t] * timing.wz[t]), yaws[t], x, z, p.posX, p.posZ, bx, bz, ground, p.collidedHorizontally));
                return;
            }
            vx *= timing.drags[t];
            vz *= timing.drags[t];
        }
        System.out.println("SAME");
    }

    private double again(FastPlayer p, int[] keys, float[] yaws) {
        ticks = 0;
        int leap = 0;
        boolean air = false;
        double nearest = SHORT;
        double before = 0.0;
        boolean above = false;
        int leaps = pads.length - 1;
        for (int t = 0; t < LONGEST; t++) {
            int key = t < keys.length ? keys[t] : keys[keys.length - 1];
            float yaw = t < keys.length ? yaws[t] : yaws[keys.length - 1];
            boolean jumps = (key & FastMovement.JUMP) != 0;
            if (jumps && (air || leap >= leaps || !p.onGround)) {
                return (leaps - leap) * SHORT + SHORT;
            }
            p.yaw = yaw;
            movement.world(worlds.apply(t));
            movement.tick(p, key);
            ticks++;
            work++;
            if (jumps) {
                leap++;
                air = true;
                nearest = SHORT;
                above = p.posY > pads[leap].min.y + SAME;
                before = away(p, pads[leap]);
                continue;
            }
            if (!air) {
                if (!p.onGround) {
                    return (leaps - leap) * SHORT + SHORT;
                }
                continue;
            }
            AABB pad = pads[leap];
            double off = away(p, pad);
            boolean over = p.posY > pad.min.y + SAME;
            boolean ends = leap == leaps;
            if (p.onGround) {
                boolean on = (off < 0.03 || !ends && before < 0.03) && Math.abs(p.posY - pad.min.y) < SAME;
                if (on && ends) {
                    return p.motionY < needed ? RouteTailRun.WEAK * (1.0 + needed - p.motionY) : 0.0;
                }
                if (!on) {
                    return (leaps - leap) * SHORT + Math.max(LEAST, Math.min(nearest, off + Math.abs(p.posY - pad.min.y)));
                }
                air = false;
                continue;
            }
            nearest = over ? SHORT : Math.min(nearest, above ? before : off + pad.min.y - p.posY);
            if (p.posY < pad.min.y - DEEP && p.motionY < 0.0) {
                return (leaps - leap) * SHORT + Math.max(LEAST, nearest);
            }
            above = over;
            before = off;
        }
        return (leaps + 1) * SHORT;
    }

    static AABB grown(AABB first, List<AABB> tops) {
        AABB out = first;
        boolean grows = true;
        while (grows) {
            grows = false;
            for (AABB top : tops) {
                AABB both = new AABB(new Vec3dCore(Math.min(out.min.x, top.min.x), out.min.y, Math.min(out.min.z, top.min.z)), new Vec3dCore(Math.max(out.max.x, top.max.x), out.max.y, Math.max(out.max.z, top.max.z)));
                boolean more = size(both) > size(out) + LEAST && Math.abs(top.min.y - out.min.y) < LEAST && covered(both, tops);
                out = more ? both : out;
                grows |= more;
            }
        }
        return out;
    }

    private static double size(AABB box) {
        return (box.max.x - box.min.x) * (box.max.z - box.min.z);
    }

    private static boolean covered(AABB box, List<AABB> tops) {
        int alongX = (int) Math.ceil((box.max.x - box.min.x) / COVER);
        int alongZ = (int) Math.ceil((box.max.z - box.min.z) / COVER);
        for (int i = 0; i <= alongX; i++) {
            double x = box.min.x + (box.max.x - box.min.x) * i / alongX;
            for (int k = 0; k <= alongZ; k++) {
                double z = box.min.z + (box.max.z - box.min.z) * k / alongZ;
                if (tops.stream().noneMatch(top -> x >= top.min.x - LEAST && x <= top.max.x + LEAST && z >= top.min.z - LEAST && z <= top.max.z + LEAST)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static double away(FastPlayer p, AABB top) {
        double x = Math.max(0.0, Math.max(top.min.x - p.posX, p.posX - top.max.x));
        double z = Math.max(0.0, Math.max(top.min.z - p.posZ, p.posZ - top.max.z));
        return Math.sqrt(x * x + z * z);
    }
}

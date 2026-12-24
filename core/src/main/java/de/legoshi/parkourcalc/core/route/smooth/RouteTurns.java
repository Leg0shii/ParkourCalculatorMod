package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.Random;
import java.util.function.BooleanSupplier;

final class RouteTurns {

    private static final long SEED = 7L;
    private static final int LEAD = 50;
    private static final int TAIL = 50;
    private static final int MARK = 10;
    private static final int RESTART = 500;
    private static final int MOVES = 3;
    private static final int PAIR = 3;
    private static final int MOST_CELLS = 300;
    private static final int[] STEPS = {1, 1, 2, 3, 5, 8, 20, 60, 150};
    private static final double DRIFT = 1.0e-3;

    private final FastWorld world;
    private final FastWorld[] later;
    private final Movement189 movement;
    private final int[] keys;
    private final float[] yaws;
    private final GoalReach goal;
    private final BooleanSupplier stop;
    private final Random random = new Random(SEED);
    private final double[] path;
    private final boolean[] ground;
    private final FastPlayer[] marks;
    private final int[] cells;
    private long left;
    private double drift;

    RouteTurns(FastWorld world, FastWorld[] later, FastPlayer origin, int[] keys, float[] yaws, GoalReach goal, long mostTicks,
               BooleanSupplier stop) {
        this.world = world;
        this.later = later;
        this.movement = Movement189.on(world);
        this.keys = keys;
        this.yaws = yaws;
        this.goal = goal;
        this.stop = stop;
        this.left = mostTicks;
        this.cells = new int[keys.length];
        this.path = new double[3 * keys.length];
        this.ground = new boolean[keys.length];
        this.marks = new FastPlayer[keys.length / MARK + 1];
        marks[0] = origin.copy();
        FastPlayer p = origin.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            tick(p, i);
            path[3 * i] = p.posX;
            path[3 * i + 1] = p.posY;
            path[3 * i + 2] = p.posZ;
            ground[i] = p.onGround;
        }
    }

    float[] settle() {
        int from = 0;
        int parted = play(cells, from, keys.length, true);
        while (parted < keys.length) {
            from = Math.max(0, parted - LEAD) / MARK * MARK;
            int[] better = around(from, parted);
            if (better == null) {
                return null;
            }
            System.arraycopy(better, 0, cells, 0, cells.length);
            parted = play(cells, from, keys.length, true);
        }
        float[] out = new float[keys.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = target(cells, i);
        }
        return out;
    }

    private int[] around(int from, int parted) {
        int end = Math.min(keys.length, parted + 1 + TAIL);
        int[] now = cells.clone();
        int reached = parted;
        double off = Double.POSITIVE_INFINITY;
        int[] best = null;
        double least = Double.POSITIVE_INFINITY;
        int spare = 0;
        for (int i = 0; left > 0L && !stop.getAsBoolean(); i++) {
            if (best != null && spare-- <= 0) {
                break;
            }
            if (i % RESTART == 0) {
                now = cells.clone();
                reached = parted;
                off = Double.POSITIVE_INFINITY;
            }
            int[] tried = nudged(now, from, Math.min(keys.length - 1, reached));
            int to = play(tried, from, end, false);
            if (to >= end) {
                if (best == null) {
                    spare = i / 4 + 40;
                }
                if (drift < least) {
                    least = drift;
                    best = tried;
                }
            }
            if (to > reached || to == reached && drift <= off) {
                reached = to;
                off = drift;
                now = tried;
            }
        }
        return best;
    }

    private int play(int[] tried, int from, int end, boolean marking) {
        FastPlayer p = marks[from / MARK].copy();
        drift = 0.0;
        for (int i = from; i < end; i++) {
            if (marking && i % MARK == 0) {
                marks[i / MARK] = p.copy();
            }
            p.yaw += FacingTurn.to(p.yaw, target(tried, i));
            tick(p, i);
            double off = Math.max(Math.abs(p.posX - path[3 * i]), Math.max(Math.abs(p.posY - path[3 * i + 1]), Math.abs(p.posZ - path[3 * i + 2])));
            drift = Math.max(off, drift);
            if (p.onGround != ground[i] || off >= DRIFT) {
                return i;
            }
        }
        drift = Math.max(Math.abs(p.posX - path[3 * end - 3]), Math.abs(p.posZ - path[3 * end - 1]));
        return end == keys.length && !goal.reached(p) ? end - 1 : end;
    }

    private float target(int[] tried, int i) {
        return tried[i] == 0 ? yaws[i] : (float) (yaws[i] + tried[i] * FacingTurn.CELL);
    }

    private void tick(FastPlayer p, int i) {
        movement.world(later == null ? world : later[Math.min(i, later.length - 1)]);
        movement.tick(p, keys[i]);
        left--;
    }

    private int[] nudged(int[] now, int from, int to) {
        int[] out = now.clone();
        for (int k = random.nextInt(MOVES) + 1; k > 0; k--) {
            int at = from + random.nextInt(to - from + 1);
            int step = STEPS[random.nextInt(STEPS.length)] * (random.nextBoolean() ? 1 : -1);
            nudge(out, at, step);
            if (random.nextBoolean()) {
                nudge(out, Math.max(from, at - 1 - random.nextInt(PAIR)), -step);
            }
        }
        return out;
    }

    private static void nudge(int[] out, int at, int step) {
        out[at] = Math.max(-MOST_CELLS, Math.min(MOST_CELLS, out[at] + step));
    }
}

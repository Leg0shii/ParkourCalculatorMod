package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Random;
import java.util.function.BooleanSupplier;

final class RouteLanding {

    private static final double WIDE = 1.0e6;
    private static final double CLOSE = 1.0e-3;
    private static final double KEPT = 1.0e-6;
    private static final double HOPELESS = 0.3;
    private static final double PRICE = 1.0e4;
    private static final double LAST_PRICE = 1.0e6;
    private static final long MEND_NANOS = 400_000_000L;
    private static final int LAND_TURNS = 6;
    private static final double[] QUICK = {1.0e5, 1.0e7};
    private static final double[] STIFFS = {1.0e4, 1.0e5, 1.0e6, 1.0e7, 1.0e8, 1.0e9, 1.0e10};
    private static final double[] LAST = {1.0e7, 1.0e8, 1.0e9, 1.0e10};
    private static final double[] SHARP = {0.2, 0.04};
    private static final double[] PINS = {0.15, 0.4, 1.0, 2.0};

    final FastWorld world;
    final FastWorld[] worlds;
    final FastPlayer origin;
    final GoalReach goal;
    final double[] rect;
    private final BooleanSupplier cancelled;

    RouteLanding(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, BooleanSupplier cancelled) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin.copy();
        this.goal = GoalReach.of(goal);
        this.cancelled = cancelled;
        AABB r = goal.region();
        rect = new double[]{finite(r.min.x, origin.posX - WIDE), finite(r.max.x, origin.posX + WIDE),
                finite(r.min.z, origin.posZ - WIDE), finite(r.max.z, origin.posZ + WIDE)};
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }

    PlanCalm.Result land(PlanCalmModel model, int[] keys, float[] yaws, double most, long seed) {
        int n = keys.length;
        double[][] place = new double[2][n + 1];
        double[] yaw = new double[n];
        int[] set = new int[n];
        for (int t = 0; t <= n; t++) {
            place[0][t] = model.trace[t].posX;
            place[1][t] = model.trace[t].posZ;
            if (t < n) {
                yaw[t] = yaws[t];
                set[t] = PlanCalmModel.setOf(keys[t]);
            }
        }
        RouteLook look = RouteLook.along(model.trace);
        PlanKeysNewton newton = new PlanKeysNewton(model, origin.yaw);
        PlanCalmModel.Path path = model.new Path();
        model.freeze(place);
        for (int turn = 0; turn < 2; turn++) {
            if (turn > 0) {
                model.freeze(path.place);
            }
            newton.refine(yaw, set, STIFFS, 20, PlanCalm.NONE, 1.0, null);
            model.run(yaw, set, path);
        }
        if (path.missed > CLOSE && path.missed < HOPELESS && seed > 0L) {
            mend(look, model, newton, path, yaw, set, seed);
        }
        if (path.missed > CLOSE || rate(look, floats(yaw)) > most) {
            return null;
        }
        model.freeze(path.place);
        model.firm();
        model.hold(path);
        PlanCalm.Result out = new PlanCalm.Result();
        out.keys = new int[n];
        for (int turn = 0; turn < LAND_TURNS && !cancelled.getAsBoolean(); turn++) {
            newton.refine(yaw, set, LAST, 30, PlanCalm.NONE, 1.0, null);
            model.run(yaw, set, path);
            for (int t = 0; t < n; t++) {
                out.keys[t] = keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, set[t]);
            }
            out.yaws = floats(yaw);
            FastPlayer[] played = play(out.keys, out.yaws);
            if (played[n] != null && goal.reached(played[n])) {
                out.found = true;
                out.cost = rate(look, out.yaws);
                return sharpen(look, newton, yaw, set, out);
            }
            model.learn(played, path);
            model.tighten(played, path);
        }
        return null;
    }

    private void mend(RouteLook look, PlanCalmModel model, PlanKeysNewton newton, PlanCalmModel.Path path, double[] yaw, int[] set, long seed) {
        int n = yaw.length;
        Random random = new Random(seed);
        double[] now = yaw.clone();
        int[] keys = set.clone();
        double miss = path.missed;
        double cost = rate(look, floats(yaw));
        long began = System.nanoTime();
        double done = 0.0;
        while (done < 1.0 && miss > KEPT && !cancelled.getAsBoolean()) {
            done = (double) (System.nanoTime() - began) / MEND_NANOS;
            double heat = 30.0 * Math.pow(0.05, done);
            double[] next = now.clone();
            int[] nextKeys = keys.clone();
            for (int moves = random.nextInt(2); moves >= 0; moves--) {
                int first = random.nextInt(n);
                int until = Math.min(n, first + 1 + random.nextInt(4));
                int other = random.nextInt(3) == 0 ? random.nextInt(PlanCalmModel.STILL) : random.nextBoolean() ? keys[Math.max(0, first - 1)] : keys[Math.min(n - 1, until)];
                for (int t = first; t < until && other != PlanCalmModel.STILL; t++) {
                    next[t] += PlanCalmModel.SIDE[nextKeys[t]] - PlanCalmModel.SIDE[other];
                    nextKeys[t] = other;
                }
            }
            newton.refine(next, nextKeys, QUICK, 8, PlanCalm.NONE, 1.0, null);
            model.run(next, nextKeys, path);
            double price = PRICE * Math.pow(LAST_PRICE / PRICE, done);
            double nextCost = rate(look, floats(next));
            if (price * path.missed + nextCost < price * miss + cost - heat * Math.log(1.0 - random.nextDouble())) {
                miss = path.missed;
                cost = nextCost;
                now = next;
                keys = nextKeys;
            }
        }
        System.arraycopy(now, 0, yaw, 0, n);
        System.arraycopy(keys, 0, set, 0, n);
        newton.refine(yaw, set, STIFFS, 20, PlanCalm.NONE, 1.0, null);
        model.run(yaw, set, path);
    }

    private PlanCalm.Result sharpen(RouteLook look, PlanKeysNewton newton, double[] from, int[] set, PlanCalm.Result landed) {
        double[] yaw = from.clone();
        PlanCalm.Result out = landed;
        for (double soft : SHARP) {
            newton.refine(yaw, set, LAST, 30, PlanCalm.NONE, soft, null);
            out = calmer(look, out, yaw);
        }
        boolean[] still = new boolean[yaw.length];
        for (double edge : PINS) {
            for (int t = 0; t < yaw.length; t++) {
                still[t] = Math.abs(PlanCalm.wrap(yaw[t] - (t == 0 ? origin.yaw : yaw[t - 1]))) < edge;
            }
            double[] pinned = yaw.clone();
            newton.refine(pinned, set, LAST, 30, PlanCalm.NONE, SHARP[SHARP.length - 1], still);
            PlanCalm.Result next = calmer(look, out, pinned);
            yaw = next == out ? yaw : pinned;
            out = next;
        }
        return out;
    }

    private PlanCalm.Result calmer(RouteLook look, PlanCalm.Result than, double[] yaw) {
        PlanCalm.Result out = new PlanCalm.Result();
        out.keys = than.keys;
        out.yaws = floats(yaw);
        out.cost = rate(look, out.yaws);
        if (out.cost >= than.cost) {
            return than;
        }
        FastPlayer[] played = play(out.keys, out.yaws);
        out.found = played[played.length - 1] != null && goal.reached(played[played.length - 1]);
        return out.found ? out : than;
    }

    private static float[] floats(double[] yaw) {
        float[] out = new float[yaw.length];
        for (int t = 0; t < yaw.length; t++) {
            out[t] = (float) yaw[t];
        }
        return out;
    }

    private double rate(RouteLook look, float[] yaws) {
        return PlanCalm.rate(origin.yaw, yaws) + (look == null ? 0.0 : look.cost(yaws));
    }

    FastPlayer[] play(int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null || worlds.length == 0 ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
            if (i + 1 < keys.length && goal.reached(p)) {
                return out;
            }
        }
        return out;
    }
}

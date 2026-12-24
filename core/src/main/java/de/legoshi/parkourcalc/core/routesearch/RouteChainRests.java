package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.Arrays;
import java.util.function.IntFunction;
import java.util.function.Predicate;

final class RouteChainRests {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.chainCutsRests"));
    private static final int LEAST = 4;
    private static final int MOST = 6;
    private static final int PARTS = 4;
    private static final double SAME = 1.0e-6;

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final Predicate<FastPlayer> reached;

    RouteChainRests(IntFunction<FastWorld> worlds, FastPlayer origin, Predicate<FastPlayer> reached) {
        this.worlds = worlds;
        this.origin = origin;
        this.reached = reached;
    }

    PlanSearch.Given cut(int[] keys, float[] yaws) {
        PlanSearch.Given best = new PlanSearch.Given(keys, yaws);
        FastPlayer[] states = ON ? play(keys, yaws) : null;
        int before = Integer.MAX_VALUE;
        for (int round = 0; round < MOST && states != null; round++) {
            int[] rest = longest(states, before);
            if (rest[1] < LEAST) {
                break;
            }
            before = rest[1];
            for (int part = PARTS; part > 0; part--) {
                int less = rest[1] * part / PARTS;
                PlanSearch.Given shorter = without(best, rest[0], less);
                FastPlayer[] played = less == 0 ? null : play(shorter.keys, shorter.yaws);
                if (played != null) {
                    best = new PlanSearch.Given(Arrays.copyOf(shorter.keys, played.length - 1), Arrays.copyOf(shorter.yaws, played.length - 1));
                    states = played;
                    break;
                }
            }
        }
        return best;
    }

    private static PlanSearch.Given without(PlanSearch.Given route, int from, int ticks) {
        int[] keys = new int[route.keys.length - ticks];
        float[] yaws = new float[keys.length];
        System.arraycopy(route.keys, 0, keys, 0, from);
        System.arraycopy(route.yaws, 0, yaws, 0, from);
        System.arraycopy(route.keys, from + ticks, keys, from, keys.length - from);
        System.arraycopy(route.yaws, from + ticks, yaws, from, keys.length - from);
        return new PlanSearch.Given(keys, yaws);
    }

    private static int[] longest(FastPlayer[] states, int under) {
        int[] best = {0, 0};
        int from = 0;
        for (int t = 1; t < states.length; t++) {
            from = still(states[t - 1], states[t]) ? from : t;
            if (t - from > best[1] && t - from < under) {
                best = new int[]{from, t - from};
            }
        }
        return best;
    }

    private static boolean still(FastPlayer a, FastPlayer b) {
        return a.onGround && b.onGround && Math.abs(a.posX - b.posX) < SAME && Math.abs(a.posY - b.posY) < SAME && Math.abs(a.posZ - b.posZ) < SAME;
    }

    private FastPlayer[] play(int[] keys, float[] yaws) {
        FastPlayer[] states = new FastPlayer[keys.length + 1];
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(worlds.apply(0));
        states[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds.apply(i));
            movement.tick(p, keys[i]);
            states[i + 1] = p.copy();
            if (reached.test(p)) {
                return Arrays.copyOf(states, i + 2);
            }
        }
        return null;
    }
}

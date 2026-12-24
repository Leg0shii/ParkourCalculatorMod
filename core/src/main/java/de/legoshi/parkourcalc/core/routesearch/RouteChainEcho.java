package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Arrays;
import java.util.Random;
import java.util.function.IntFunction;

final class RouteChainEcho {

    private static final double RISE = 0.1176;
    private static final double SAME = 1.0e-3;
    private static final int AROUND = 2;
    private static final int LATER = 2;
    private static final int THROWS = 24;
    private static final boolean STEERS = !"false".equals(System.getProperty("pkc.route.echoSteers"));
    private static final int SETTLES = 16;
    private static final double PULL = 5.0;
    private static final double NEAR = 0.04;
    private static final double[] WIDTHS = {0.0, 0.5, 1.5, 4.0, 10.0};

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final AABB region;
    private final Movement189 movement;
    long work;
    double miss = Double.POSITIVE_INFINITY;

    RouteChainEcho(IntFunction<FastWorld> worlds, FastPlayer origin, AABB region) {
        this.worlds = worlds;
        this.origin = origin;
        this.region = region;
        this.movement = Movement189.on(worlds.apply(0));
    }

    RouteTailRun.Arrival of(FastPlayer began, int[] keys, float[] yaws, Random random) {
        int steady = steady(began, keys, yaws);
        int higher = steady < 0 ? 0 : (int) Math.round((origin.posY - began.posY) / RISE);
        RouteTailRun.Arrival best = null;
        for (int off = 0; off <= 2 * AROUND && best == null; off++) {
            int less = higher + (off % 2 == 0 ? off / 2 : -(off + 1) / 2);
            if (steady < 0 && less != 0 || steady + less >= keys.length) {
                continue;
            }
            int[] pressed = shifted(keys, steady, less);
            float[] turned = shifted(yaws, steady, less);
            for (int i = 0; i < THROWS && best == null; i++) {
                RunGroup.check();
                best = played(pressed, bent(turned, WIDTHS[i % WIDTHS.length], random));
            }
        }
        return best != null || !STEERS || steady < 0 ? best : steered(began, keys, yaws, steady, random);
    }

    private RouteTailRun.Arrival steered(FastPlayer began, int[] keys, float[] yaws, int steady, Random random) {
        FastPlayer there = began.copy();
        for (int t = 0; t <= steady; t++) {
            tick(there, t, keys[t], yaws[t]);
        }
        int key = keys[steady];
        double push = push(key, yaws[steady]);
        if (Double.isNaN(push)) {
            return null;
        }
        FastPlayer p = origin.copy();
        int[] pressed = new int[SETTLES];
        float[] turned = new float[SETTLES];
        int rises = 0;
        for (int t = 0; t < SETTLES; t++) {
            double x = -StrictMath.sin(push) + PULL * (there.posX - p.posX - p.motionX);
            double z = StrictMath.cos(push) + PULL * (there.posZ - p.posZ - p.motionZ);
            pressed[t] = key;
            turned[t] = yaws[steady] + (float) Angles.deg(turn(StrictMath.atan2(-x, z) - push));
            double y = p.posY;
            tick(p, t, key, turned[t]);
            rises = Math.abs(p.posY - y - RISE) < SAME ? rises + 1 : 0;
            if (rises >= 2 && away(p.posX - there.posX, p.posZ - there.posZ) < NEAR) {
                return onward(keys, yaws, steady, (int) Math.round((p.posY - there.posY) / RISE), Arrays.copyOf(pressed, t + 1), Arrays.copyOf(turned, t + 1), random);
            }
        }
        return null;
    }

    private RouteTailRun.Arrival onward(int[] keys, float[] yaws, int steady, int higher, int[] pressed, float[] turned, Random random) {
        for (int off = 0; off <= 2 * AROUND; off++) {
            int from = steady + 1 + higher + (off % 2 == 0 ? off / 2 : -(off + 1) / 2);
            int stays = Math.max(0, steady + 1 - from);
            int rest = keys.length - Math.max(from, steady + 1);
            if (rest <= 0) {
                continue;
            }
            int[] all = Arrays.copyOf(pressed, pressed.length + stays + rest);
            float[] ways = Arrays.copyOf(turned, all.length);
            Arrays.fill(all, pressed.length, pressed.length + stays, keys[steady]);
            Arrays.fill(ways, pressed.length, pressed.length + stays, yaws[steady]);
            System.arraycopy(keys, keys.length - rest, all, all.length - rest, rest);
            System.arraycopy(yaws, yaws.length - rest, ways, all.length - rest, rest);
            for (int i = 0; i < THROWS; i++) {
                RunGroup.check();
                RouteTailRun.Arrival out = played(all, bent(ways, WIDTHS[i % WIDTHS.length], random));
                if (out != null) {
                    return out;
                }
            }
        }
        return null;
    }

    private static double push(int key, float yaw) {
        int ahead = ((key & FastMovement.W) != 0 ? 1 : 0) - ((key & FastMovement.S) != 0 ? 1 : 0);
        int left = ((key & FastMovement.A) != 0 ? 1 : 0) - ((key & FastMovement.D) != 0 ? 1 : 0);
        return ahead == 0 && left == 0 ? Double.NaN : Angles.rad(yaw) - StrictMath.atan2(left, ahead);
    }

    private static double away(double x, double z) {
        return Math.sqrt(x * x + z * z);
    }

    private static double turn(double by) {
        return StrictMath.atan2(StrictMath.sin(by), StrictMath.cos(by));
    }

    private static float[] bent(float[] yaws, double width, Random random) {
        float[] out = yaws.clone();
        int from = random.nextInt(yaws.length);
        float by = (float) (width * random.nextGaussian());
        for (int t = from; t < out.length; t++) {
            out[t] += by;
        }
        return out;
    }

    private int steady(FastPlayer began, int[] keys, float[] yaws) {
        FastPlayer p = began.copy();
        int rises = 0;
        for (int t = 0; t < keys.length; t++) {
            double y = p.posY;
            tick(p, t, keys[t], yaws[t]);
            rises = Math.abs(p.posY - y - RISE) < SAME ? rises + 1 : 0;
            if (rises == 2) {
                return t;
            }
        }
        return -1;
    }

    private RouteTailRun.Arrival played(int[] keys, float[] yaws) {
        FastPlayer p = origin.copy();
        int last = keys.length - 1;
        for (int t = 0; t < keys.length + LATER; t++) {
            tick(p, t, keys[Math.min(t, last)], yaws[Math.min(t, last)]);
            double away = away(Math.max(0.0, Math.max(region.min.x - p.posX, p.posX - region.max.x)), Math.max(0.0, Math.max(region.min.z - p.posZ, p.posZ - region.max.z)));
            if (p.onGround && t > 0) {
                miss = Math.min(miss, away + Math.abs(p.posY - region.min.y));
                if (away == 0.0 && Math.abs(p.posY - region.min.y) < SAME) {
                    int[] pressed = Arrays.copyOf(keys, t + 1);
                    float[] turned = Arrays.copyOf(yaws, t + 1);
                    for (int i = keys.length; i <= t; i++) {
                        pressed[i] = keys[last];
                        turned[i] = yaws[last];
                    }
                    return new RouteTailRun.Arrival(pressed, turned, p);
                }
            }
        }
        return null;
    }

    private void tick(FastPlayer p, int at, int key, float yaw) {
        p.yaw = yaw;
        movement.world(worlds.apply(at));
        movement.tick(p, key);
        work++;
    }

    private static int[] shifted(int[] keys, int at, int less) {
        int[] out = new int[keys.length - less];
        for (int i = 0; i < out.length; i++) {
            out[i] = keys[from(i, at, less)];
        }
        return out;
    }

    private static float[] shifted(float[] yaws, int at, int less) {
        float[] out = new float[yaws.length - less];
        for (int i = 0; i < out.length; i++) {
            out[i] = yaws[from(i, at, less)];
        }
        return out;
    }

    private static int from(int i, int at, int less) {
        return less == 0 || i <= at ? i : less > 0 ? i + less : Math.max(at, i + less);
    }
}

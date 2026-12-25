package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntFunction;

public final class WayOut {

    private static final int HEADINGS = 24;
    private static final int[] KEYS = {FastMovement.W | FastMovement.SPRINT, FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP};
    private static final double FASTEST = 0.3;
    private static final double CLIMBING = 6.0;
    private static final int LONGEST_FALL = 60;
    private static final int MOST_TICKS = 110;
    public static final double TURN = 360.0 / HEADINGS;

    public final FastPlayer player;
    public final int ticks;
    public final int pressed;
    public final double heading;
    public final double rank;

    private WayOut(FastPlayer player, int ticks, int pressed, double heading, double rank) {
        this.player = player;
        this.ticks = ticks;
        this.pressed = pressed;
        this.heading = heading;
        this.rank = rank;
    }

    public static boolean caught(FastPlayer p) {
        return p.inWeb || (p.medium & Movement189.MEDIUM_LAVA) != 0;
    }

    public static WayOut nearest(RouteEngine.Task task) {
        IntFunction<FastWorld> worlds = t -> task.worlds == null ? task.world : task.worlds[Math.min(t, task.worlds.length - 1)];
        WayOut best = null;
        double least = Double.POSITIVE_INFINITY;
        for (WayOut way : all(worlds, task.origin(), task.goal, MOST_TICKS)) {
            double rank = way.landing(worlds, task.goal.region());
            if (best == null || rank < least) {
                best = way;
                least = rank;
            }
        }
        return best;
    }

    public static List<WayOut> all(IntFunction<FastWorld> worlds, FastPlayer origin, RouteGoal goal, int most) {
        List<WayOut> ways = new ArrayList<WayOut>();
        for (int keys : KEYS) {
            for (int i = 0; i < HEADINGS; i++) {
                WayOut way = along(worlds, origin, goal, most, keys, i * TURN - 180.0);
                if (way != null) ways.add(way);
            }
        }
        return ways;
    }

    public static WayOut along(IntFunction<FastWorld> worlds, FastPlayer origin, RouteGoal goal, int most, int keys, double heading) {
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(worlds.apply(0));
        for (int t = 0; t < most; t++) {
            p.yaw = (float) heading;
            movement.world(worlds.apply(t));
            movement.tick(p, keys);
            if (!caught(p)) {
                p.medium &= ~Movement189.MEDIUM_WEB;
                return new WayOut(p, t + 1, keys, heading, t + 1 + left(p, goal.region()) / FASTEST);
            }
        }
        return null;
    }

    private double landing(IntFunction<FastWorld> worlds, AABB region) {
        double least = Double.POSITIVE_INFINITY;
        for (int i = 0; i < HEADINGS; i++) {
            FastPlayer p = player.copy();
            Movement189 movement = Movement189.on(worlds.apply(ticks));
            p.yaw = (float) (i * TURN - 180.0);
            for (int t = 0; t < LONGEST_FALL && !p.onGround && !p.inWater; t++) {
                movement.world(worlds.apply(ticks + t));
                movement.tick(p, KEYS[0]);
                if (p.onGround || p.inWater) {
                    least = Math.min(least, ticks + t + left(p, region) / FASTEST + Math.max(0.0, region.min.y - p.posY) * CLIMBING);
                }
            }
        }
        return least;
    }

    private static double left(FastPlayer p, AABB r) {
        return Far.of(outside(p.posX, r.min.x, r.max.x), outside(p.posZ, r.min.z, r.max.z)) + Math.max(0.0, r.min.y - p.posY);
    }

    private static double outside(double v, double low, double high) {
        return Math.max(0.0, Math.max(low - v, v - high));
    }

    public int[] keys(int[] after) {
        int[] all = new int[ticks + after.length];
        Arrays.fill(all, 0, ticks, pressed);
        System.arraycopy(after, 0, all, ticks, after.length);
        return all;
    }

    public float[] yaws(float[] after) {
        float[] all = new float[ticks + after.length];
        Arrays.fill(all, 0, ticks, (float) heading);
        System.arraycopy(after, 0, all, ticks, after.length);
        return all;
    }
}

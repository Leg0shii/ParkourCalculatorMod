package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainRise {

    static final double HIGHEST = 3.0;
    private static final int TURNS = 24;
    private static final int MOST = 45;
    private static final int LANDS_WITHIN = 14;
    private static final double BELOW = 0.3;
    private static final double SUNK = 0.5;
    private static final double SINKS = 1.0;
    private static final double SAME = 1.0e-3;
    private static final int KEPT = 3;

    static final class Arrival {
        final int[] keys;
        final float[] yaws;
        final FastPlayer player;

        private Arrival(int[] keys, float[] yaws, FastPlayer player) {
            this.keys = keys;
            this.yaws = yaws;
            this.player = player;
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer from;
    private final AABB goal;
    private final Movement189 movement;
    private final BooleanSupplier stopped;
    private final List<Arrival> found = new ArrayList<Arrival>();
    private int least = Integer.MAX_VALUE;

    RouteChainRise(IntFunction<FastWorld> worlds, FastPlayer from, AABB goal, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.from = from;
        this.goal = goal;
        this.movement = Movement189.on(worlds.apply(0));
        this.stopped = stopped;
    }

    List<Arrival> search() {
        for (int turn = 0; turn < TURNS && !stopped.getAsBoolean(); turn++) {
            climb(yaw(turn));
        }
        return found;
    }

    private static float yaw(int turn) {
        return turn * 360.0F / TURNS - 180.0F;
    }

    private void climb(float yaw) {
        FastPlayer p = from.copy();
        for (int tick = 0; tick < Math.min(MOST, least); tick++) {
            if (p.posY > goal.min.y - BELOW) {
                leave(p, tick, yaw);
            }
            tick(p, tick, yaw);
            if (reached(p)) {
                keep(p, tick + 1, tick + 1, yaw, yaw);
                return;
            }
            if (p.onGround || p.posY < from.posY - SINKS) {
                return;
            }
        }
    }

    private void leave(FastPlayer at, int began, float yaw) {
        for (int turn = 0; turn < TURNS; turn++) {
            FastPlayer p = at.copy();
            float next = yaw(turn);
            for (int tick = began; tick < Math.min(began + LANDS_WITHIN, least); tick++) {
                tick(p, tick, next);
                if (reached(p)) {
                    keep(p, tick + 1, began, yaw, next);
                    break;
                }
                if (p.onGround || p.posY < goal.min.y - SUNK) {
                    break;
                }
            }
        }
    }

    private void tick(FastPlayer p, int tick, float yaw) {
        p.yaw = yaw;
        movement.world(worlds.apply(tick));
        movement.tick(p, FastMovement.W);
    }

    private boolean reached(FastPlayer p) {
        return p.onGround && Math.abs(p.posY - goal.min.y) < SAME && p.posX >= goal.min.x && p.posX <= goal.max.x && p.posZ >= goal.min.z && p.posZ <= goal.max.z;
    }

    private void keep(FastPlayer p, int ticks, int turned, float before, float after) {
        if (ticks < least) {
            found.clear();
            least = ticks;
        }
        if (found.size() >= KEPT) {
            return;
        }
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        Arrays.fill(keys, FastMovement.W);
        Arrays.fill(yaws, 0, turned, before);
        Arrays.fill(yaws, turned, ticks, after);
        found.add(new Arrival(keys, yaws, p.copy()));
    }
}

package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;

import java.util.function.IntFunction;

final class RouteOrderPast {

    private static final int[] MORE = {FastMovement.SPRINT, 0, FastMovement.SPRINT | FastMovement.JUMP, FastMovement.JUMP};

    private final FastPlayer[] states;
    private final IntFunction<FastWorld> worlds;
    private final int[] keys;
    private int known;

    RouteOrderPast(FastPlayer[] states, IntFunction<FastWorld> worlds) {
        this.states = states;
        this.worlds = worlds;
        this.keys = new int[states.length - 1];
    }

    FastPlayer at(int tick) {
        return states[tick];
    }

    synchronized PlanSearch.Given before(int tick, PlanSearch.Given then) {
        Movement189 movement = Movement189.on(worlds.apply(known));
        for (; known < tick; known++) {
            movement.world(worlds.apply(known));
            int press = pressed(movement, states[known], states[known + 1]);
            if (press < 0) {
                return null;
            }
            keys[known] = press;
        }
        int[] all = new int[tick + then.keys.length];
        float[] yaws = new float[all.length];
        System.arraycopy(keys, 0, all, 0, tick);
        for (int t = 0; t < tick; t++) {
            yaws[t] = states[t + 1].yaw;
        }
        System.arraycopy(then.keys, 0, all, tick, then.keys.length);
        System.arraycopy(then.yaws, 0, yaws, tick, then.yaws.length);
        return new PlanSearch.Given(all, yaws);
    }

    private static int pressed(Movement189 movement, FastPlayer from, FastPlayer to) {
        int held = (to.moveForward > 0.0F ? FastMovement.W : to.moveForward < 0.0F ? FastMovement.S : 0)
                | (to.moveStrafe > 0.0F ? FastMovement.A : to.moveStrafe < 0.0F ? FastMovement.D : 0)
                | (to.sneaking ? FastMovement.SNEAK : 0);
        for (int more : MORE) {
            FastPlayer p = from.copy();
            p.yaw = to.yaw;
            movement.tick(p, held | more);
            if (p.posX == to.posX && p.posY == to.posY && p.posZ == to.posZ && p.motionX == to.motionX && p.motionY == to.motionY && p.motionZ == to.motionZ && p.sprinting == to.sprinting) {
                return held | more;
            }
        }
        return -1;
    }
}

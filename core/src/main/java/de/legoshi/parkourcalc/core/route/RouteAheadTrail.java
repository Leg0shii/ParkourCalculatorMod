package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.Arrays;

final class RouteAheadTrail {

    final FastPlayer[] states;
    final int[] keys;
    final float[] yaws;

    RouteAheadTrail(FastPlayer[] states, int[] keys, float[] yaws) {
        this.states = states;
        this.keys = keys;
        this.yaws = yaws;
    }

    int ticks() {
        return keys.length;
    }

    RouteAheadTrail from(int tick) {
        return new RouteAheadTrail(Arrays.copyOfRange(states, tick, states.length), Arrays.copyOfRange(keys, tick, keys.length),
                Arrays.copyOfRange(yaws, tick, yaws.length));
    }

    boolean waits(int tick) {
        return states[tick].onGround;
    }

    boolean runs(int tick) {
        return tick > 0 && states[tick].onGround && states[tick + 1].onGround;
    }

    RouteAheadTrail longer(int tick) {
        RouteAheadTrail out = moved(tick, tick, 1);
        out.keys[tick] &= ~FastMovement.JUMP;
        return out;
    }

    RouteAheadTrail shorter(int tick) {
        return moved(tick, tick + 1, -1);
    }

    private RouteAheadTrail moved(int tick, int next, int more) {
        FastPlayer[] s = Arrays.copyOf(states, states.length + more);
        int[] k = Arrays.copyOf(keys, keys.length + more);
        float[] y = Arrays.copyOf(yaws, yaws.length + more);
        int to = next + more;
        System.arraycopy(states, next, s, to, states.length - next);
        System.arraycopy(keys, next, k, to, keys.length - next);
        System.arraycopy(yaws, next, y, to, yaws.length - next);
        return new RouteAheadTrail(s, k, y);
    }
}

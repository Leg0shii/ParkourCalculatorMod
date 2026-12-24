package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;

final class PlanTouch {

    final FastPlayer player;
    final int ladder;
    final int[] keys;
    final float[] yaws;

    PlanTouch(FastPlayer player, int ladder, int[] keys, float[] yaws) {
        this.player = player;
        this.ladder = ladder;
        this.keys = keys;
        this.yaws = yaws;
    }
}

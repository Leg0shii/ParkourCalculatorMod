package de.legoshi.parkourcalc.core.route.wild;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;

public final class WildArrival {

    public final WildArrival before;
    public final FastPlayer player;
    public final int tick;
    public final int[] keys;
    public final float[] yaws;
    public volatile Object known;
    final double left;
    WildPlace place;
    int tries;
    boolean dropped;

    WildArrival(WildArrival before, FastPlayer player, int tick, int[] keys, float[] yaws, Object known, double left) {
        this.before = before;
        this.player = player;
        this.tick = tick;
        this.keys = keys;
        this.yaws = yaws;
        this.known = known;
        this.left = left;
    }
}

package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.sim.BlockOverride;

import java.util.List;

public interface RoutePresser {

    boolean search(RouteEngine.Task task, float pitch, boolean goesOn, Found found);

    interface Found {
        boolean take(Pressed route);
    }

    interface Blocks {
        FastWorld[] on(FastWorld[] worlds, int firstTick);
    }

    final class Pressed {
        public final int[] keys;
        public final float[] yaws;
        public final Float[] pitches;
        public final int[] clicks;
        public final List<BlockOverride> blocks;
        public final Blocks worlds;

        public Pressed(int[] keys, float[] yaws, Float[] pitches, int[] clicks, List<BlockOverride> blocks, Blocks worlds) {
            this.keys = keys;
            this.yaws = yaws;
            this.pitches = pitches;
            this.clicks = clicks;
            this.blocks = blocks;
            this.worlds = worlds;
        }
    }
}

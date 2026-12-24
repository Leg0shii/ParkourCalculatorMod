package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.sim.BlockOverride;

import java.util.List;
import java.util.function.UnaryOperator;

public interface RoutePresser {

    boolean search(RouteEngine.Task task, float pitch, Found found);

    interface Found {
        boolean take(Pressed route);
    }

    final class Pressed {
        public final int[] keys;
        public final float[] yaws;
        public final Float[] pitches;
        public final int[] clicks;
        public final List<BlockOverride> blocks;
        public final UnaryOperator<FastWorld[]> worldsAfter;

        public Pressed(int[] keys, float[] yaws, Float[] pitches, int[] clicks, List<BlockOverride> blocks, UnaryOperator<FastWorld[]> worldsAfter) {
            this.keys = keys;
            this.yaws = yaws;
            this.pitches = pitches;
            this.clicks = clicks;
            this.blocks = blocks;
            this.worldsAfter = worldsAfter;
        }
    }
}

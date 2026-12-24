package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.Random;
import java.util.function.BooleanSupplier;

final class WindowSearch {

    static final double[] CIRCLE = circle();

    private final WindowScene scene;
    private final WindowRollout rollout;
    private final WindowRows rows;

    WindowSearch(FastPlayer[] trace, int[] keys, float[] yaws, WindowScene.Timeline timeline, WindowRows.Target target,
                 WindowDescent.Replay replay, final BooleanSupplier spent) {
        this.scene = new WindowScene(timeline, trace);
        this.rollout = new WindowRollout(trace[0], scene);
        this.rows = new WindowRows(scene, rollout, target);
        new WindowDescent(rollout, rows, replay, spent);
        scene.read(trace, keys);
    }

    private static double[] circle() {
        double[] out = new double[WindowRollout.MAX_TICKS];
        for (int i = 0; i < out.length; i++) {
            out[i] = 90.0 * (i % 4);
        }
        return out;
    }

    static void disturb(double[] headings, int from, int to, double keep, double size, Random random) {
        double drift = 0.0;
        for (int j = from; j < to; j++) {
            drift = keep * drift + random.nextGaussian() * size;
            headings[j] += drift;
        }
    }

}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Random;
import java.util.function.BooleanSupplier;

final class WindowSearch {

    static final double[] CIRCLE = circle();

    private final FastPlayer[] trace;
    private final int[] keys;
    private final WindowScene scene;
    private final WindowRollout rollout;
    private final WindowRows rows;

    WindowSearch(FastPlayer[] trace, int[] keys, float[] yaws, WindowScene.Timeline timeline, WindowRows.Target target,
                 WindowDescent.Replay replay, final BooleanSupplier spent) {
        this.trace = trace;
        this.keys = keys;
        this.scene = new WindowScene(timeline, trace);
        this.rollout = new WindowRollout(trace[0], scene);
        this.rows = new WindowRows(scene, rollout, target);
        new WindowDescent(rollout, rows, replay, spent);
        scene.read(trace, keys);
        headings(yaws);
        double[] rect = target.rects.get(0);
    }

    private double[] headings(float[] yaws) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        for (int i = 0; i < keys.length; i++) {
            int forward = side(keys[i], FastMovement.W, FastMovement.S);
            int right = side(keys[i], FastMovement.D, FastMovement.A);
            out[i] = forward != 0 || right != 0 ? yaws[i] + Angles.deg(Math.atan2(right, forward))
                    : drift(trace[i], trace[i + 1]);
        }
        return out;
    }

    private static int side(int keys, int positive, int negative) {
        return ((keys & positive) != 0 ? 1 : 0) - ((keys & negative) != 0 ? 1 : 0);
    }

    private static double drift(FastPlayer a, FastPlayer b) {
        double dx = b.posX - a.posX;
        double dz = b.posZ - a.posZ;
        double x = dx - (Math.abs(a.motionX) < 0.005 ? 0.0 : a.motionX);
        double z = dz - (Math.abs(a.motionZ) < 0.005 ? 0.0 : a.motionZ);
        return Far.of(x, z) < 1.0e-3 ? Angles.deg(Math.atan2(-dx, dz)) : Angles.deg(Math.atan2(-x, z));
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

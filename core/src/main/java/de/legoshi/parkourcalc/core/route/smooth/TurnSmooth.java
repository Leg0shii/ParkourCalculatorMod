package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;

public final class TurnSmooth {


    private final int n;
    private final double[] turn;
    private final FastPlayer[] before;

    private TurnSmooth(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws,
                       GoalReach goal) {
        this.n = keys.length;
        this.turn = new double[n];
        double prev = start.yaw;
        double sum = 0.0;
        for (int i = 0; i < n; i++) {
            sum += wrap(yaws[i] - prev);
            prev = yaws[i];
            turn[i] = sum;
        }
        Movement189.on(world);
        this.before = new FastPlayer[n];
        for (int i = 0; i < n; i++) {
            before[i] = new FastPlayer();
        }
    }

    public static double watch(float startYaw, float[] yaws) {
        double[] d = new double[yaws.length];
        double prev = startYaw;
        for (int i = 0; i < yaws.length; i++) {
            d[i] = wrap(yaws[i] - prev);
            prev = yaws[i];
        }
        return EvenTurn.watchOnce(d);
    }

    public static double wrap(double yaw) {
        double v = yaw % 360.0;
        if (v >= 180.0) {
            v -= 360.0;
        }
        if (v < -180.0) {
            v += 360.0;
        }
        return v;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntFunction;

final class RouteChainAir {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.airJoins"));
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.route.airJoinNear", "0.4"));
    private static final int TRIES = Integer.getInteger("pkc.route.airJoinTries", 3);
    private static final int BACK = 45;
    private static final int APART = 3;
    private static final double SAME = 1.0e-7;
    private static final double MOTION_WEIGHT = 5.0;

    private RouteChainAir() {
    }

    static PlanSearch.Given join(IntFunction<FastWorld> worlds, FastPlayer[] states, int[] keys, float[] yaws, int[] ownKeys, float[] ownYaws, int onto, int under) {
        int from = Math.max(1, ownKeys.length - BACK);
        FastPlayer[] own = new FastPlayer[ownKeys.length + 1];
        FastPlayer p = states[0].copy();
        Movement189 movement = Movement189.on(worlds.apply(0));
        for (int t = 0; t < ownKeys.length; t++) {
            if (t >= from) {
                own[t] = p.copy();
            }
            movement.world(worlds.apply(t));
            p.yaw = ownYaws[t];
            movement.tick(p, ownKeys[t]);
        }
        for (double[] c : places(states, own, from, ownKeys.length, onto, keys.length, under)) {
            int leaves = (int) c[0];
            int enters = (int) c[1];
            RowsJoin.Result back = RowsJoin.join(worlds, states, keys, yaws, own[leaves].copy(), leaves, enters, under);
            if (back.keys != null) {
                int[] allKeys = Arrays.copyOf(ownKeys, leaves + back.keys.length);
                float[] allYaws = Arrays.copyOf(ownYaws, allKeys.length);
                System.arraycopy(back.keys, 0, allKeys, leaves, back.keys.length);
                System.arraycopy(back.yaws, 0, allYaws, leaves, back.keys.length);
                return new PlanSearch.Given(allKeys, allYaws);
            }
        }
        return null;
    }

    private static List<double[]> places(FastPlayer[] states, FastPlayer[] own, int from, int to, int onto, int ticks, int under) {
        List<double[]> all = new ArrayList<double[]>();
        for (int lead = onto - to; lead > 0 && ticks - lead < under; lead--) {
            for (int m = from; m < to && m + lead + 1 < ticks; m++) {
                FastPlayer a = own[m];
                FastPlayer b = states[m + lead];
                if (a.onGround != b.onGround || Math.abs(a.posY - b.posY) > SAME || Math.abs(a.motionY - b.motionY) > SAME || Far.of(a.posX - b.posX, a.posZ - b.posZ) > NEAR) {
                    continue;
                }
                double off = Far.of(a.posX - b.posX, a.posZ - b.posZ) + MOTION_WEIGHT * Far.of(a.motionX - b.motionX, a.motionZ - b.motionZ);
                all.add(new double[]{m, m + lead, off});
            }
        }
        all.sort((x, y) -> Double.compare(x[2], y[2]));
        List<double[]> out = new ArrayList<double[]>();
        for (double[] c : all) {
            boolean fresh = out.size() < TRIES;
            for (double[] o : out) {
                fresh &= Math.abs(o[0] - c[0]) > APART || o[1] - o[0] != c[1] - c[0];
            }
            if (fresh) {
                out.add(c);
            }
        }
        return out;
    }
}

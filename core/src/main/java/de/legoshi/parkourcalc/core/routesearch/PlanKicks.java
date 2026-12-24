package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PlanKicks {

    static final class Kick {
        private final int tick;
        private final double height;
        private final double reach;
        volatile boolean behind;

        private Kick(int tick, double height, double reach) {
            this.tick = tick;
            this.height = height;
            this.reach = reach;
        }

        private boolean beats(Kick o) {
            return tick <= o.tick && height >= o.height - SAME && reach >= o.reach - SAME;
        }
    }

    private static final boolean REFUSES = Boolean.getBoolean("pkc.plan.lateKicks");
    private static final int LATE = 2;
    private static final double SAME = 1.0e-3;
    private final Map<List<Integer>, List<Kick>> best = new HashMap<List<Integer>, List<Kick>>();

    static double[] ahead(PlanMap map, PlanLadder wall, FastPlayer player) {
        return new double[]{wall.normalX != 0 ? 0.0 : Math.signum(map.goalX - player.posX), wall.normalX != 0 ? Math.signum(map.goalZ - player.posZ) : 0.0, 0.0};
    }

    static double reach(double[] ahead, FastPlayer p) {
        return reach(ahead, p, WindowRows.AHEAD);
    }

    static double reach(double[] ahead, FastPlayer p, double rate) {
        return ahead[0] * (p.posX + rate * p.motionX) + ahead[1] * (p.posZ + rate * p.motionZ);
    }

    synchronized boolean late(PlanLadder wall, int tick, int height) {
        if (!REFUSES) {
            return false;
        }
        for (Map.Entry<List<Integer>, List<Kick>> e : best.entrySet()) {
            if (e.getKey().get(0) == wall.pool && e.getKey().get(1) == wall.normalX && e.getKey().get(2) == wall.normalZ) {
                for (Kick k : e.getValue()) {
                    if (k.tick <= tick - LATE && PlanPool.height(k.height) >= height) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    synchronized Kick add(PlanMap map, PlanLadder wall, FastPlayer player, int tick) {
        double[] ahead = ahead(map, wall, player);
        Kick kick = new Kick(tick, player.posY, reach(ahead, player));
        List<Kick> known = best.computeIfAbsent(Arrays.asList(wall.pool, wall.normalX, wall.normalZ, (int) ahead[0], (int) ahead[1]), k -> new ArrayList<Kick>());
        for (Kick o : known) {
            kick.behind |= o.beats(kick);
        }
        if (!kick.behind) {
            known.removeIf(o -> o.behind = kick.beats(o));
            known.add(kick);
        }
        return kick;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;

public final class TailSearch {

    public static final class Config {
        public int threads = 1;
    }


    private final List<TailAim> aims = new ArrayList<TailAim>();
    private final boolean covered;

    public TailSearch(RouteSearch beam, FastPlayer start, FastWorld world, FastWorld[] timeline, RouteGoal goal, WaveRoute build,
                      Config config) {
        AABB region = goal.region();
        this.covered = !Double.isInfinite(region.min.y) && !Double.isInfinite(region.min.x) && !Double.isInfinite(region.max.x)
                && !Double.isInfinite(region.min.z) && !Double.isInfinite(region.max.z);
        if (covered) {
            for (int i = 0; i < Math.max(1, config.threads); i++) aims.add(new TailAim(world, timeline, region));
        }
        new ModelLander(world, timeline, region.min.x, region.max.x, region.min.z, region.max.z, region.min.y);
    }

    private static final class Try implements Comparable<Try> {
        private final double miss;
        private final int ticks;
        private final int order;

        private Try(List<InputRow> prefix, TailAim.Tail tail, double miss, int ticks, int order, String from) {
            this.miss = miss;
            this.ticks = ticks;
            this.order = order;
        }

        @Override
        public int compareTo(Try o) {
            int c = Double.compare(miss, o.miss);
            if (c == 0) c = Integer.compare(ticks, o.ticks);
            return c != 0 ? c : Integer.compare(order, o.order);
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Locale;

public final class RouteEarlier {

    public static final class Config {
        public int mostTicks = 72;
    }

    public static final class Offer {
        public final int rowsBack;
        public final int sooner;

        Offer(int rowsBack, int sooner, int[] keys, float[] yaws) {
            this.rowsBack = rowsBack;
            this.sooner = sooner;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "arrives %d %s sooner when it starts %d %s earlier", sooner, sooner == 1 ? "tick" : "ticks",
                    rowsBack, rowsBack == 1 ? "row" : "rows");
        }
    }

    private final class Hunt {
        final int rowsBack;
        long used;
        boolean done;
        String end = "";

        Hunt(int rowsBack, FastPlayer start) {
            this.rowsBack = rowsBack;
        }

        int most() {
            return rowsBack + routeTicks - gained() - 1;
        }

        boolean fits() {
            return most() + SPARE <= config.mostTicks;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d back %.1fM%s", rowsBack, used / 1.0e6, done || fits() ? end : " too long");
        }
    }

    private static final int SPARE = 1;

    private final int routeTicks;
    private final Config config;

    public RouteEarlier(FastWorld[] worlds, FastPlayer past, int[] keys, float[] yaws, int olderRows, RouteGoal goal, Config config) {
        this.routeTicks = keys.length - olderRows;
        WaveRoute.reach(goal);
        this.config = config;
    }

    private synchronized int gained() {
        return 0;
    }

}

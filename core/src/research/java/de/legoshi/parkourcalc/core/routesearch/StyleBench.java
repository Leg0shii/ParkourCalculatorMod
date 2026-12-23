package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.lang.management.ManagementFactory;

public final class StyleBench {

    private StyleBench() {
    }

    public static long cpu() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
    }

    public static void watch() {
        final long from = cpu();
        WaveRoute.LEDGER.setLength(0);
        WaveRoute.ledgerClock = () -> cpu() - from;
    }

    public static double style(FastWorld world, FastWorld[] timeline, FastPlayer start, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer[] played = new FastPlayer[keys.length + 1];
        played[0] = start.copy();
        for (int i = 0; i < keys.length; i++) {
            played[i + 1] = played[i].copy();
            played[i + 1].yaw = yaws[i];
            movement.world(timeline == null || timeline.length == 0 ? world : timeline[Math.min(i, timeline.length - 1)]);
            movement.tick(played[i + 1], keys[i]);
        }
        return RouteStyle.cost(start.yaw, yaws, keys, played);
    }

    public static double wiggles(float from, float[] yaws) {
        return RouteStill.price(from, yaws);
    }

    public static String told() {
        return WaveRoute.LEDGER.toString();
    }
}

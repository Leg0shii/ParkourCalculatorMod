package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

final class RouteChunks {
    static final String START = "The blocks at Start are not loaded, go closer to them";
    static final String GOAL = "The blocks at the goal are not loaded, go closer to them";
    static final String BETWEEN = "No route found. Some blocks on the way are not loaded, go closer to them";

    private RouteChunks() {
    }

    static String refusal(MinecraftAccess mc, Vec3dCore from, AABB goal) {
        if (mc.isSinglePlayer()) return null;
        if (!loaded(mc, from.x, from.z)) return START;
        return loaded(mc, nearest(from.x, goal.min.x, goal.max.x), nearest(from.z, goal.min.z, goal.max.z)) ? null : GOAL;
    }

    static boolean gapOnTheWay(MinecraftAccess mc, Vec3dCore from, AABB goal) {
        if (mc.isSinglePlayer()) return false;
        double dx = nearest(from.x, goal.min.x, goal.max.x) - from.x;
        double dz = nearest(from.z, goal.min.z, goal.max.z) - from.z;
        int steps = (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dz)));
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0.0 : (double) i / steps;
            if (!loaded(mc, from.x + dx * t, from.z + dz * t)) return true;
        }
        return false;
    }

    private static double nearest(double at, double low, double high) {
        double near = Math.min(at, high);
        return near < low ? low : near;
    }

    private static boolean loaded(MinecraftAccess mc, double x, double z) {
        return mc.isChunkLoaded((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
    }
}

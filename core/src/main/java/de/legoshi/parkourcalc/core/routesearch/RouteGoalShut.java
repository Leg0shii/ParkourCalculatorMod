package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

public final class RouteGoalShut {

    private static final int NEAR = 10;

    private RouteGoalShut() {
    }

    public static boolean justBelow(FastWorld[] timeline, AABB region, int ticks) {
        if (timeline == null || region == null || ticks < 2 || ticks > timeline.length) return false;
        FastWorld lands = timeline[ticks - 1];
        int shut = ticks - 2;
        int least = Math.max(0, ticks - 1 - NEAR);
        while (shut >= least && same(lands, timeline[shut], region)) shut--;
        if (shut < least) return false;
        while (shut >= 0 && !same(lands, timeline[shut], region)) shut--;
        return shut >= 0;
    }

    private static boolean same(FastWorld a, FastWorld b, AABB region) {
        if (a == b) return true;
        int maxX = upper(region.max.x, a.maxX());
        int maxY = upper(region.max.y, a.maxY());
        int maxZ = upper(region.max.z, a.maxZ());
        for (int y = lower(region.min.y - 1.0, a.minY()); y <= maxY; y++) {
            for (int z = lower(region.min.z, a.minZ()); z <= maxZ; z++) {
                for (int x = lower(region.min.x, a.minX()); x <= maxX; x++) {
                    if (!a.at(x, y, z).equals(b.at(x, y, z))) return false;
                }
            }
        }
        return true;
    }

    private static int lower(double bound, int edge) {
        return (int) Math.max(edge, Math.floor(bound));
    }

    private static int upper(double bound, int edge) {
        return (int) Math.min(edge, Math.floor(bound));
    }
}

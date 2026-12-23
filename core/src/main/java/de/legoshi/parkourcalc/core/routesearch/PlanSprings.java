package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.List;

final class PlanSprings {

    private static final boolean DEEP = !"false".equals(System.getProperty("pkc.plan.deepSlime"));
    private static final int MOST = 24;
    private static final int FLOORS = Integer.getInteger("pkc.plan.floors", 1);
    private static final double LEAP = 1.25;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    private static final double JUMP = 0.42;

    private PlanSprings() {
    }

    static int deepest(FastWorld world, int[] low, int[] high, double back, double from) {
        for (int y = low[1] - MOST; DEEP && y < low[1]; y++) {
            double top = y + 1.0 + rise(from + LEAP - y - 1.0);
            if (top >= low[1] && holds(world, low, high, y, BlockKind.SLIME) && (top >= back || rung(world, low, high, top))) {
                return y;
            }
        }
        return low[1] - FLOORS;
    }

    static double fallen(double motion) {
        double drop = 0.0;
        for (double down = 0.0; down < -motion && drop < MOST; drop += down) {
            down = (down + GRAVITY) * DRAG;
        }
        return drop;
    }

    static List<PlanSurface> below(List<PlanSurface> stands, int height) {
        List<PlanSurface> out = new ArrayList<PlanSurface>();
        for (PlanSurface s : stands) {
            if ((s.bouncy || s.height > height - FLOORS) && s.height <= height) {
                out.add(s);
            }
        }
        return out;
    }

    static int last(PlanMap map, PlanCells[][] remaining, int ticks) {
        double lowest = Double.MAX_VALUE;
        double from = map.origin.posY;
        for (int s = 0; s < map.surfaces.length; s++) {
            if (map.goals[s]) {
                lowest = Math.min(lowest, map.surfaces[s].height);
                from = Math.max(from, map.surfaces[s].height);
            }
        }
        int last = 0;
        for (int s = map.springsFrom; s < map.surfaces.length; s++) {
            double height = map.surfaces[s].height;
            int left = back(map.surfaces[s].bouncy ? from + LEAP - height : 0.0, lowest - height);
            while (left <= ticks && remaining[left][s] == null) {
                left++;
            }
            last = Math.max(last, ticks - left);
        }
        return last;
    }

    static int back(double drop, double height) {
        int out = 0;
        double left = height;
        for (double up = bounce(drop); up > 0.0 && left > 0.0; up = (up - GRAVITY) * DRAG) {
            left -= up;
            out++;
        }
        return out + (int) Math.ceil(Math.max(0.0, left) / JUMP);
    }

    static boolean wants(PlanMap map, List<PlanTree.Landing> path, int contact, int tick, int last) {
        return contact >= map.springsFrom || contact >= 0 && tick < last || !misses(map, path);
    }

    static boolean misses(PlanMap map, List<PlanTree.Landing> path) {
        for (PlanTree.Landing landing : path) {
            if (landing.surface >= map.springsFrom) {
                return false;
            }
        }
        return true;
    }

    private static double bounce(double drop) {
        double motion = 0.0;
        for (double left = drop; left > 0.0; left -= motion) {
            motion = (motion + GRAVITY) * DRAG;
        }
        return (motion - GRAVITY) * DRAG;
    }

    static double rise(double drop) {
        double out = 0.0;
        for (double up = bounce(drop); up > 0.0; up = (up - GRAVITY) * DRAG) {
            out += up;
        }
        return out;
    }

    private static boolean rung(FastWorld world, int[] low, int[] high, double top) {
        for (int y = low[1]; y <= top; y++) {
            if (holds(world, low, high, y, BlockKind.LADDER)) {
                return true;
            }
        }
        return false;
    }

    private static boolean holds(FastWorld world, int[] low, int[] high, int y, int flag) {
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                if (world.at(x, y, z).has(flag)) {
                    return true;
                }
            }
        }
        return false;
    }
}

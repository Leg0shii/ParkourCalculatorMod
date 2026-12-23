package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Collections;
import java.util.List;

final class PlanMovesDucks {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.ducksPast"));
    static final int PAST = PlanHop.ROOF - 500;

    private PlanMovesDucks() {
    }

    static boolean roof(int floor) {
        return floor == PlanHop.ROOF || floor == PAST;
    }

    static boolean may(PlanMap map) {
        for (int i = 0; ON && i < map.surfaces.length; i++) {
            double height = map.surfaces[i].height;
            if (map.keeps(i) && map.ceilingsBetween(height + 2.0 * PlanReach.SAME, height + map.effects.jump).length > 0) {
                return true;
            }
        }
        return false;
    }

    static PlanCells past(PlanReach reach, PlanCells ahead, PlanCells under, double distance) {
        return !ON || !reach.map.rare || under == null ? null : reach.within(ahead, along(under, (int) Math.ceil(distance * PlanMap.PER_BLOCK)));
    }

    private static PlanCells along(PlanCells cells, int rows) {
        PlanCells out = new PlanCells(cells.low - rows, cells.high + rows, cells.west, cells.east);
        int width = cells.width();
        for (int z = cells.low; z <= cells.high; z++) {
            for (int w = 0; w < width; w++) {
                long word = cells.bits[(z - cells.low) * width + w];
                for (int to = z - rows; word != 0L && to <= z + rows; to++) {
                    out.bits[(to - out.low) * width + w] |= word;
                }
            }
        }
        return out;
    }

    static double[] past(List<double[]> roof, FastPlayer from, FastPlayer to) {
        double[] out = null;
        double nearest = Double.MAX_VALUE;
        double inside = -Double.MAX_VALUE;
        for (double[] rect : ON && roof != null ? roof : Collections.<double[]>emptyList()) {
            double before = depth(rect, to.posX, from.posZ);
            double after = depth(rect, to.posX, to.posZ);
            inside = Math.max(inside, after);
            if (-before < nearest) {
                nearest = -before;
                out = rect;
            }
        }
        return -nearest > inside ? out : null;
    }

    private static double depth(double[] rect, double x, double z) {
        return Math.min(Math.min(x - rect[0], rect[1] - x), Math.min(z - rect[2], rect[3] - z));
    }
}

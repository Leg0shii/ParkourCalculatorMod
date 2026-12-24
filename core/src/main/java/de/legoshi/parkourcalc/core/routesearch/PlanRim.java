package de.legoshi.parkourcalc.core.routesearch;

import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

final class PlanRim {

    static final boolean ON = !"false".equals(System.getProperty("pkc.plan.rims"));
    static final String UNSEEN = ", landings on the very edge";
    private static final double OVER = 1.0e-6;

    private PlanRim() {
    }

    static double[] around(double[] rect) {
        return new double[]{rect[0] - OVER, rect[1] + OVER, rect[2] - OVER, rect[3] + OVER};
    }

    static PlanCells standing(PlanReach reach, PlanMap map, PlanCells cells, int surface) {
        PlanCells on = reach.on(cells, map.support[surface]);
        if (map.inner == null || on == null) {
            return on;
        }
        PlanCells whole = reach.on(cells, map.inner[surface]);
        if (whole == null) {
            reach.back(on);
            return null;
        }
        boolean any = false;
        for (int z = on.low; z <= on.high; z++) {
            int row = on.row(z);
            for (int w = on.west; w <= on.east; w++) {
                long near = whole.at(z, w) | whole.at(z - 1, w) | whole.at(z + 1, w) | whole.at(z, w) << 1 | whole.at(z, w) >>> 1
                        | whole.at(z, w - 1) >>> 63 | whole.at(z, w + 1) << 63;
                on.bits[row + w] &= near;
                any |= on.bits[row + w] != 0L;
            }
        }
        reach.back(whole);
        if (!any) {
            reach.back(on);
        }
        return any ? on : null;
    }

    static PlanForward ways(PlanMap map, int ticks, BooleanSupplier stopped) {
        PlanMap wide = map.rimmed();
        try {
            PlanForward ways = new PlanForward(wide, PlanForward.spared(ticks), stopped);
            int first = ways.seekGoal();
            return first >= 0 && first <= ticks && used(ways, wide, ticks) ? ways : null;
        } catch (CancellationException e) {
            return null;
        }
    }

    private static boolean used(PlanForward ways, PlanMap map, int ticks) {
        for (PlanCells[] left : ways.remaining(ticks)) {
            for (int s = 0; left != null && s < left.length; s++) {
                if (left[s] != null && beyond(left[s], map.inner[s])) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean beyond(PlanCells cells, PlanCells inner) {
        for (int z = cells.low; z <= cells.high; z++) {
            for (int w = cells.west; w <= cells.east; w++) {
                if ((cells.bits[cells.row(z) + w] & ~inner.at(z, w)) != 0L) {
                    return true;
                }
            }
        }
        return false;
    }
}

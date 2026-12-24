package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Collections;
import java.util.Locale;

public final class GrabProbe {

    private GrabProbe() {
    }

    public static void run(FastWorld world, FastPlayer at, RouteGoal goal) {
        RouteChainMap map = new RouteChainMap(world, at, Collections.singletonList(goal.region()), 4, () -> false);
        System.out.println("GRABS " + map);
        for (RouteChainMap.Node node : map.nodes) {
            for (RouteChainMap.Hop hop : node.hops.values()) {
                if (hop.to.stands() || !node.stands()) {
                    continue;
                }
                PlanLadder ladder = map.map.ladders[hop.to.ladder];
                double low = Math.floor(hop.to.height);
                double away = away(map.map, node.cells, ladder.x, ladder.z);
                int flight = flight(node.height - low, node.bounce);
                System.out.println(String.format(Locale.ROOT, "HOP %s to %s ticks %d away %.2f flight %d far %.2f", map.name(node), map.name(hop.to), hop.ticks, away, flight, 0.6 + 0.345 * (flight - 1)));
            }
        }
    }

    private static int flight(double floor, double bounce) {
        double height = floor;
        double speed = Math.max(0.42, bounce);
        int ticks = 0;
        while (speed > 0.0 || height + speed >= 0.0) {
            height += speed;
            speed = (speed - 0.08) * 0.98;
            ticks++;
        }
        return height < 0.0 ? 0 : ticks;
    }

    private static double away(PlanMap map, PlanCells cells, int x, int z) {
        double least = Double.POSITIVE_INFINITY;
        for (int row = cells.low; row <= cells.high; row++) {
            for (int w = cells.west; w <= cells.east; w++) {
                long word = cells.bits[cells.row(row) + w];
                for (int b = 0; word != 0L && b < 64; b++) {
                    if ((word >>> b & 1L) != 0L) {
                        double dx = Math.max(0.0, Math.max(x - map.x(w * 64 + b), map.x(w * 64 + b) - x - 1.0));
                        double dz = Math.max(0.0, Math.max(z - map.z(row), map.z(row) - z - 1.0));
                        least = Math.min(least, Math.hypot(dx, dz));
                    }
                }
            }
        }
        return least;
    }
}

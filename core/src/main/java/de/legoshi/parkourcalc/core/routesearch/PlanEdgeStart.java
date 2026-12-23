package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;

import java.util.Arrays;
import java.util.Random;

final class PlanEdgeStart {

    private static final double FULL = 0.97;
    private static final double IDLE = 0.25;
    private static final double KEPT = 0.5;

    private final PlanEdge edge;
    private final PlanEdge.Found found;

    PlanEdgeStart(PlanEdge edge, PlanEdge.Found widest) {
        this.edge = edge;
        found = edge.pressed(widest, KEPT);
    }

    double[] headings(int turn, byte[] eased) {
        Random random = new Random(turn);
        double[] out = new double[WindowRollout.MAX_TICKS];
        Arrays.fill(eased, (byte) 0);
        double side = 1.0;
        double last = 0.0;
        for (int j = 0; j < edge.n; j++) {
            double share = Math.min(1.0, edge.share(found, j));
            double way = Angles.deg(Math.atan2(-found.thrustX[j], found.thrustZ[j]));
            if (share < 1.0e-3) {
                way = last;
            }
            double wall = edge.wayIntoWall(found, j);
            if (!Double.isNaN(wall)) {
                way = wall;
            } else if (share < FULL) {
                if (share < IDLE + (turn == 0 ? 0.0 : 0.5 * random.nextDouble() - 0.25)) {
                    eased[j] = WindowRollout.RELEASED;
                } else {
                    way += side * Angles.deg(Math.acos(share));
                    side = turn == 0 || random.nextBoolean() ? -side : side;
                }
            }
            out[j] = way;
            last = way;
        }
        Arrays.fill(out, edge.n, out.length, last);
        return out;
    }
}

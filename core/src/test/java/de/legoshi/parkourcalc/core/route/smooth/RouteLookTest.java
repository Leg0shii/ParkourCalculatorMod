package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteLookTest {

    private static final int TICKS = 12;

    private static FastPlayer[] walk(double dx, double dz) {
        FastPlayer[] out = new FastPlayer[TICKS + 1];
        for (int t = 0; t <= TICKS; t++) {
            out[t] = new FastPlayer();
            out[t].posX = dx * t;
            out[t].posZ = dz * t;
        }
        return out;
    }

    private static float[] facing(double yaw) {
        float[] out = new float[TICKS];
        Arrays.fill(out, (float) yaw);
        return out;
    }

    @Test
    public void lookingAlongTheWayIsFree() {
        RouteLook south = RouteLook.along(walk(0.0, 0.3));
        assertEquals(0.0, south.cost(facing(0.0)), 0.0);
        assertEquals(0.0, south.cost(facing(360.0)), 0.0);
        assertTrue(south.cost(facing(90.0)) > 0.0);
        assertTrue(south.cost(facing(180.0)) > south.cost(facing(90.0)));
    }

    @Test
    public void bothSidesCostTheSame() {
        RouteLook west = RouteLook.along(walk(-0.3, 0.0));
        assertEquals(0.0, west.cost(facing(90.0)), 0.0);
        assertEquals(west.cost(facing(170.0)), west.cost(facing(10.0)), 1.0e-6);
    }

    @Test
    public void itCostsWhatTheScoreTakesForLookingAway() {
        FastPlayer[] slow = walk(0.0, 0.11);
        double[][] place = new double[2][TICKS + 1];
        for (int t = 0; t <= TICKS; t++) {
            place[1][t] = slow[t].posZ;
        }
        double[] yaw = new double[TICKS];
        Arrays.fill(yaw, 120.0);
        double away = WatchScore.of(120.0, yaw, RouteTrend.path(place)).offHeadingDeg;
        assertTrue(away > 0.0);
        assertEquals(RouteLook.WORTH * away / WatchScore.OFF_HEADING_PER_POINT_DEG, RouteLook.along(slow).cost(facing(120.0)), 1.0e-6);
    }

    @Test
    public void standingLeavesTheCameraFree() {
        assertEquals(0.0, RouteLook.along(walk(0.0, 0.0)).cost(facing(180.0)), 0.0);
    }
}

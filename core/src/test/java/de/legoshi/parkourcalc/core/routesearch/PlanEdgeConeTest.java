package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanEdgeConeTest {

    private static final double DRAG = 0.91;
    private static final double PUSH = 0.026;
    private static final int TICKS = 12;

    private static PlanEdgeCone flight() {
        PlanEdgeCone cone = new PlanEdgeCone(TICKS);
        Arrays.fill(cone.radius, PUSH);
        Arrays.fill(cone.keep[0], DRAG);
        Arrays.fill(cone.keep[1], DRAG);
        cone.speed[0] = 0.2;
        cone.begin();
        return cone;
    }

    private static double furthest() {
        double place = 0.0;
        double move = 0.0;
        for (int t = 0; t < TICKS; t++) {
            move = (t == 0 ? 0.2 : DRAG * move) + PUSH;
            place += move;
        }
        return place;
    }

    @Test
    public void roomIsWhatTheFullPushLeavesOver() {
        for (double spare : new double[]{0.03, 0.0, -0.4}) {
            PlanEdgeCone cone = flight();
            cone.row(TICKS, 0, false, -1.0, spare - furthest());
            assertEquals(spare, cone.solve(-Double.MAX_VALUE), 1.0e-6);
        }
    }

    @Test
    public void aCappedTickMovesByTheCapAndCarriesIt() {
        int capped = 7;
        double place = 0.0;
        double move = 0.0;
        for (int t = 0; t < TICKS; t++) {
            move = t == capped ? 0.15 : (t == 0 ? 0.2 : DRAG * move) + PUSH;
            place += move;
        }
        PlanEdgeCone cone = flight();
        cone.glide[0][capped] = 0.15;
        cone.row(TICKS, 0, false, -1.0, 0.02 - place);
        assertEquals(0.02, cone.solve(-Double.MAX_VALUE), 1.0e-6);
    }

    @Test
    public void twoWallsShareWhatIsMissing() {
        PlanEdgeCone cone = flight();
        cone.row(TICKS, 1, false, 1.0, -0.1);
        cone.row(TICKS, 1, false, -1.0, -0.1);
        assertEquals(-0.1, cone.solve(-Double.MAX_VALUE), 1.0e-6);
    }

    @Test
    public void givesUpOnlyBelowTheLimit() {
        PlanEdgeCone cone = flight();
        cone.row(TICKS, 0, false, -1.0, -0.2 - furthest());
        cone.solve(-0.1);
        assertTrue(cone.gaveUp);
        cone.solve(-0.3);
        assertTrue(!cone.gaveUp);
    }
}

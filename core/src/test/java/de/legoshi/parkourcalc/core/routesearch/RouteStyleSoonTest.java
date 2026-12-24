package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteStyleSoonTest {

    private static double soon(double... turn) {
        return RouteStyle.soon(0.0, turn, new boolean[turn.length + 1]);
    }

    @Test
    public void oneTurnOverSeveralTicksIsOneSnap() {
        assertEquals(0.0, soon(0, 25, 40, 40, 25, 0, 0), 0.0);
    }

    @Test
    public void sevenTicksOfRestAreFree() {
        assertEquals(0.0, soon(40, 0, 0, 0, 0, 0, 0, 0, 40), 0.0);
    }

    @Test
    public void theSoonerTheDearer() {
        double one = soon(40, 0, 40, 0, 0, 0, 0, 0);
        double four = soon(40, 0, 0, 0, 0, 40, 0, 0);
        assertEquals(1.0, one, 1e-12);
        assertTrue(four > 0.0 && four < one);
    }

    @Test
    public void smallTurnsAreNoSnaps() {
        assertEquals(0.0, soon(14, 0, 4, 0, 14, 0, 14), 0.0);
    }

    @Test
    public void flicksOnStraightsAreFreeAmongThemselves() {
        double[] turn = new double[8];
        boolean[] flick = {true, true, false, false, true, true, false, false, false};
        assertEquals(0.0, RouteStyle.soon(0.0, turn, flick), 0.0);
        turn[7] = 40.0;
        assertTrue(RouteStyle.soon(0.0, turn, flick) > 0.0);
    }
}

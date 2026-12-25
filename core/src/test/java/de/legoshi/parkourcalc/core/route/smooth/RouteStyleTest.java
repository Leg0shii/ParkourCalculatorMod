package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteStyleTest {

    private static double style(double lead, double[] yaws, double[][] place) {
        return RouteStyle.near(0.0, lead, yaws, new int[yaws.length], place, null);
    }

    private static double style(double lead, double... yaws) {
        return style(lead, yaws, new double[2][yaws.length + 1]);
    }

    private static double turns(double... turns) {
        return RouteWobble.price(turns);
    }

    @Test
    public void aTurnThatStopsAndGoesCostsMoreThanASteadyOne() {
        assertTrue(turns(5.4, 5.4, 5.4, 5.4, 5.4) < turns(14, 0, 4, 0, 9));
        assertTrue(turns(1, 4, 6, 19) < turns(5, 3, 10, 12));
        assertTrue(style(0.0, 5, 10, 15, 20, 25) < style(0.0, 13, 13, 17, 17, 25));
    }

    @Test
    public void aCounterTurnNobodySeesCostsNothing() {
        assertEquals(turns(4, 5, 9, 0, 0, 5), turns(4, 5, 9, -0.04, 0, 5), 1.0e-9);
        assertTrue(turns(4, 5, 9, -3, 0, 5) > turns(4, 5, 9, 0, 0, 5));
    }

    @Test
    public void ofTwoEvenTurnsTheSmallerOneWins() {
        double[] wide = new double[10];
        double[] small = new double[10];
        for (int t = 0; t < 10; t++) {
            wide[t] = 9.0 * (t + 1);
            small[t] = 4.0 * (t + 1);
        }
        assertTrue(style(9.0, wide) > style(4.0, small));
    }

    @Test
    public void driftingOnALadderIsNoDirectionToLookInto() {
        double[][] climb = {new double[13], new double[13]};
        for (int t = 1; t <= 12; t++) {
            climb[1][t] = climb[1][t - 1] + (t <= 6 ? 0.2 : -0.05);
        }
        double[] turned = new double[12];
        for (int t = 6; t < 12; t++) {
            turned[t] = 25.0 * (t - 5);
        }
        assertEquals(0.0, style(0.0, new double[12], climb), 1.0e-9);
        assertTrue(style(0.0, turned, climb) > 0.0);
    }

    @Test
    public void theFirstTurnGoesOnFromTheTurnBeforeTheStart() {
        assertTrue(style(-7.0, -6, -11, -15, -18) - style(0.0, -6, -11, -15, -18) < style(-7.0, 1, 2, 3, 4) - style(0.0, 1, 2, 3, 4));
    }

    @Test
    public void aTurnBackAfterALongRestIsNoTurnBack() {
        double[] late = new double[24];
        double[] soon = new double[24];
        Arrays.fill(late, 20, 24, 5.0);
        Arrays.fill(soon, 2, 24, 5.0);
        assertTrue(style(-7.0, late) < style(-7.0, soon));
    }

    @Test
    public void theLeanOfABendIsItsSlope() {
        double[][] place = new double[2][30];
        for (int t = 1; t < 30; t++) {
            place[0][t] = place[0][t - 1] + 0.2;
            place[1][t] = place[1][t - 1] + 0.01 * t;
        }
        int[] at = RouteStyle.bends(29, 14);
        double[][] leans = RouteStyle.leans(place, at);
        for (int i = 0; i < 2; i++) {
            for (int k = 0; k < 3; k++) {
                double before = RouteStyle.bent(place, 14);
                place[i][at[k]] += 1.0e-6;
                assertEquals((RouteStyle.bent(place, 14) - before) / 1.0e-6, leans[i][k], 1.0e-4);
                place[i][at[k]] -= 1.0e-6;
            }
        }
    }

    @Test
    public void aFlickOnANearlyStraightCourseIsMissedByItsBend() {
        double[] yaws = new double[30];
        int[] keys = new int[30];
        yaws[14] = 45.0;
        keys[14] = FastMovement.JUMP;
        double[][] place = new double[2][31];
        for (int t = 1; t <= 30; t++) {
            double way = t <= 14 ? 0.0 : Math.toRadians(16.0);
            place[0][t] = place[0][t - 1] - 0.2 * Math.sin(way);
            place[1][t] = place[1][t - 1] + 0.2 * Math.cos(way);
        }
        double[] bent = new double[1];
        assertTrue(RouteStyle.near(0.0, 0.0, yaws, keys, place, bent) < RouteStyle.near(0.0, 0.0, yaws, keys, place, null));
        assertTrue(bent[0] > 0.0);
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteShelfTest {

    private static final float[] YAWS = {0.0F, 1.0F};

    private final RouteShelf shelf = new RouteShelf(2);

    @Test
    public void onlyTheCalmestRoutesStay() {
        shelf.put(new int[]{1, 1}, YAWS, 5.0);
        shelf.put(new int[]{1, 2}, YAWS, 7.0);
        shelf.put(new int[]{2, 2}, YAWS, 3.0);
        shelf.put(new int[]{2, 1}, YAWS, 9.0);
        List<RouteShelf.Route> best = shelf.best();
        assertEquals(2, best.size());
        assertEquals(3.0, best.get(0).score, 0.0);
        assertEquals(5.0, best.get(1).score, 0.0);
        assertEquals(3.0, shelf.least(), 0.0);
    }

    @Test
    public void theSameKeysTakeOnePlace() {
        shelf.put(new int[]{1, 1}, YAWS, 5.0);
        shelf.put(new int[]{1, 1}, new float[]{0.0F, 2.0F}, 4.0);
        shelf.put(new int[]{1, 1}, YAWS, 4.5);
        shelf.put(new int[]{1, 2}, YAWS, 6.0);
        List<RouteShelf.Route> best = shelf.best();
        assertEquals(2, best.size());
        assertEquals(4.0, best.get(0).score, 0.0);
        assertEquals(2.0F, best.get(0).yaws[1], 0.0F);
        assertEquals(6.0, best.get(1).score, 0.0);
    }

    @Test
    public void theSameWayTakesOnePlace() {
        shelf.put(new int[]{1, 1}, YAWS, 5.0, new double[]{0.0, 0.0, 1.0, 0.0});
        shelf.put(new int[]{1, 2}, YAWS, 4.0, new double[]{0.0, 0.0, 1.0, 0.05});
        shelf.put(new int[]{2, 2}, YAWS, 4.5, new double[]{0.0, 0.0, 1.0, 0.02});
        shelf.put(new int[]{2, 1}, YAWS, 9.0, new double[]{0.0, 0.0, 1.0, 0.4});
        List<RouteShelf.Route> best = shelf.best();
        assertEquals(2, best.size());
        assertEquals(4.0, best.get(0).score, 0.0);
        assertEquals(9.0, best.get(1).score, 0.0);
    }

    @Test
    public void anEmptyShelfIsNeverCalm() {
        assertTrue(shelf.best().isEmpty());
        assertEquals(Double.MAX_VALUE, shelf.least(), 0.0);
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanTimingsTest {

    private final PlanTimings.Order order = new PlanTimings.Order();

    private void screened(int times, double miss) {
        for (int i = 0; i < times; i++) {
            order.screened(miss);
        }
    }

    @Test
    public void anOrderWaitsOnceItsTimingsStayFarOff() {
        screened(5, 0.3);
        assertFalse(order.far());
        screened(10, 0.3);
        assertTrue(order.far());
    }

    @Test
    public void anOrderThatComesCloserKeepsItsTurn() {
        for (int i = 0; i < 20; i++) {
            order.screened(0.5 - 0.01 * i);
        }
        assertFalse(order.far());
    }

    @Test
    public void anOrderThatWasNearOnceNeverWaits() {
        screened(1, 0.01);
        screened(50, 0.3);
        assertFalse(order.far());
    }
}

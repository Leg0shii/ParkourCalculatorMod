package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanClimbsArrivalsTest {

    private static PlanClimbs.Node node(int id) {
        return new PlanClimbs.Node(id, new PlanReach.Climb(id, 0, 0, 0, 0, 0), false);
    }

    @Test
    public void aFarPlaceNobodyReachedYetIsNotReached() {
        assertEquals(-1, new PlanClimbs.Arrivals().first(node(500)));
        assertFalse(new PlanClimbs.Arrivals().has(node(500), 3));
    }

    @Test
    public void aFarPlaceKeepsItsTick() {
        PlanClimbs.Arrivals arrivals = new PlanClimbs.Arrivals();
        arrivals.add(node(70), 5);
        arrivals.add(node(900), 7);
        assertEquals(5, arrivals.first(node(70)));
        assertEquals(7, arrivals.first(node(900)));
        assertTrue(arrivals.has(node(70), 5));
        assertFalse(arrivals.has(node(71), 5));
    }
}

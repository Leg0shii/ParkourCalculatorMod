package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainCrewTest {

    @Test
    public void oneKickSearchPerFourThreadsTowardsOneBlock() {
        RouteChainCrew crew = new RouteChainCrew();
        assertFalse(crew.full(7, 0, 4));
        crew.kicking(7, 1);
        assertTrue(crew.full(7, 2, 4));
        assertFalse(crew.full(8, 2, 4));
        assertFalse(crew.full(7, 0, 8));
        crew.kicking(7, -1);
        assertFalse(crew.full(7, 0, 4));
    }

    @Test
    public void aRealArrivalThatWaitsGoesFirst() {
        RouteChainCrew crew = new RouteChainCrew();
        crew.kicking(7, 1);
        assertTrue(crew.full(7, 0, 4));
        crew.kicking(7, -1);
        assertTrue(crew.full(7, 1, 4));
        assertTrue(crew.full(7, 2, 4));
        assertTrue(crew.behind(7, 2));
        assertFalse(crew.full(7, 0, 4));
        assertFalse(crew.behind(8, 2));
    }
}

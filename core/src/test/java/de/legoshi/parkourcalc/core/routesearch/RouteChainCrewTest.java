package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainCrewTest {

    @Test
    public void oneKickSearchPerFourThreadsTowardsOneBlock() {
        RouteChainCrew crew = new RouteChainCrew();
        assertFalse(crew.full(7, 0, 4));
        crew.kicking(7, false, 1);
        assertTrue(crew.full(7, 2, 4));
        assertFalse(crew.full(8, 2, 4));
        crew.kicking(7, false, -1);
        assertFalse(crew.full(7, 0, 4));
    }

    @Test
    public void aRealArrivalThatWaitsGoesFirst() {
        RouteChainCrew crew = new RouteChainCrew();
        crew.kicking(7, false, 1);
        assertTrue(crew.full(7, 0, 4));
        crew.kicking(7, false, -1);
        assertTrue(crew.full(7, 1, 4));
        assertTrue(crew.full(7, 2, 4));
        assertTrue(crew.behind(7, 2));
        assertFalse(crew.full(7, 0, 4));
        assertFalse(crew.behind(8, 2));
    }

    @Test
    public void manyThreadsShareOneKickSearchTowardsOneBlock() {
        RouteChainCrew crew = new RouteChainCrew();
        assertFalse(crew.shares(4));
        assertTrue(crew.shares(12));
        assertTrue(crew.seeks(7, 12, false));
        crew.kicking(7, true, 1);
        assertTrue(crew.full(7, 2, 12));
        assertFalse(crew.seeks(7, 12, false));
        assertTrue(crew.seeks(8, 12, false));
        assertTrue(crew.seeks(7, 12, true));
        crew.leaves(7);
        crew.kicking(7, true, -1);
        crew.leaves(7);
        assertTrue(crew.seeks(7, 12, false));
        assertTrue(crew.seeks(7, 16, false));
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteMemoryStateTest {

    @Test
    public void theTurnBeforeTheStartDoesNotMakeAnotherStart() {
        FastPlayer a = new FastPlayer();
        FastPlayer b = a.copy();
        b.turnRate = 12.5F;
        assertTrue(RouteMemory.sameState(a, b));
    }

    @Test
    public void anotherPlaceOrSpeedIsAnotherStart() {
        FastPlayer a = new FastPlayer();
        FastPlayer b = a.copy();
        b.posX += 1.0e-9;
        assertFalse(RouteMemory.sameState(a, b));
        FastPlayer c = a.copy();
        c.speed = a.speed + 1;
        assertFalse(RouteMemory.sameState(a, c));
    }
}

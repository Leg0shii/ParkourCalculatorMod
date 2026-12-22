package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteBoundTest {

    private static RouteBound tried(int found) {
        RouteBound bound = new RouteBound();
        bound.opens(27);
        bound.landed(found);
        bound.tried(found);
        return bound;
    }

    @Test
    public void everythingShorterTriedAndTheRouteFoundByPlansIsShortest() {
        assertTrue(tried(30).shortest(30));
        assertFalse(tried(30).shortest(31));
        assertEquals("shortest for the known moves", tried(30).note(30));
    }

    @Test
    public void aShorterRouteThePlansNeverFoundGivesNoVerdict() {
        RouteBound bound = tried(32);
        assertFalse(bound.shortest(31));
        assertEquals("open under 31, route not found by plans", bound.note(31));
    }

    @Test
    public void openPlansUnderTheRouteGiveNoVerdict() {
        RouteBound ladders = tried(30);
        ladders.climbs(29);
        assertFalse(ladders.shortest(30));
        assertEquals("open under 30, 29: 1 ladder plans", ladders.note(30));
        RouteBound close = tried(30);
        close.missed(28, 0.001);
        assertFalse(close.shortest(30));
        RouteBound longer = tried(30);
        longer.climbs(30);
        longer.missed(29, 0.2);
        assertTrue(longer.shortest(30));
    }
}

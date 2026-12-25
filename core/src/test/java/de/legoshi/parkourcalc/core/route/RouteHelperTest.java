package de.legoshi.parkourcalc.core.route;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteHelperTest {

    @Test
    public void aSmallProcessOnlyStartsWhenTheGameHasLessRoom() {
        assertFalse(RouteHelper.isWorthIt(598L, 4_900L));
        assertTrue(RouteHelper.isWorthIt(900L, 4_900L));
        assertTrue(RouteHelper.isWorthIt(700L, 500L));
        assertFalse(RouteHelper.isWorthIt(400L, 300L));
    }
}

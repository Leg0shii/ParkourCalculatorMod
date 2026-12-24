package de.legoshi.parkourcalc.core.route;

import static org.junit.Assert.assertEquals;

import org.junit.Before;
import org.junit.Test;

public class RouteHeapTest {

    private static final long SECOND = 1_000_000_000L;

    private int cleanings;

    @Before
    public void fresh() {
        RouteHeap.forgetCleaning();
    }

    private double cleaned(double share, double seconds, double left) {
        return RouteHeap.cleaned(share, (long) (seconds * SECOND), () -> cleanings++, () -> left);
    }

    @Test
    public void garbageDoesNotCountAsUsedMemory() {
        assertEquals(0.4, cleaned(0.95, 0.0, 0.4), 0.0);
        assertEquals(1, cleanings);
    }

    @Test
    public void memoryStillInUseCounts() {
        assertEquals(0.94, cleaned(0.95, 0.0, 0.94), 0.0);
        assertEquals(0.94, cleaned(0.96, 9.0, 0.2), 0.0);
        assertEquals(1, cleanings);
    }

    @Test
    public void aShareWithRoomNeedsNoCleaning() {
        assertEquals(0.6, cleaned(0.6, 0.0, 0.1), 0.0);
        assertEquals(0, cleanings);
    }

    @Test
    public void cleaningsKeepADistance() {
        assertEquals(0.4, cleaned(0.95, 0.0, 0.4), 0.0);
        assertEquals(0.7, cleaned(0.95, 1.0, 0.93), 0.0);
        assertEquals(0.7, cleaned(0.85, 3.0, 0.93), 0.0);
        assertEquals(1, cleanings);
        assertEquals(0.93, cleaned(0.95, 2.0, 0.93), 0.0);
        assertEquals(2, cleanings);
    }
}

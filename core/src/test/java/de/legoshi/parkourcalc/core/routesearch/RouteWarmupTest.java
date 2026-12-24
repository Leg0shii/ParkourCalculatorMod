package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteWarmupTest {

    @Test
    public void aCancelledWarmupDoesNothing() {
        long from = System.nanoTime();
        assertEquals(0, RouteWarmup.run(MovementRules.V1_8_9, 10_000_000_000L, 2, new AtomicBoolean(true)));
        assertTrue(System.nanoTime() - from < 2_000_000_000L);
    }

    @Test
    public void theWarmupEndsNearItsBudget() {
        long from = System.nanoTime();
        int found = RouteWarmup.run(MovementRules.V1_8_9, 1_500_000_000L, 2, new AtomicBoolean());
        assertTrue(found >= 0);
        assertTrue(System.nanoTime() - from < 6_000_000_000L);
    }

    @Test
    public void aCancelStopsARunningWarmup() throws Exception {
        final AtomicBoolean cancel = new AtomicBoolean();
        final long[] ended = new long[1];
        Thread run = new Thread(new Runnable() {
            @Override
            public void run() {
                RouteWarmup.run(MovementRules.V1_8_9, 30_000_000_000L, 2, cancel);
                ended[0] = System.nanoTime();
            }
        });
        run.start();
        Thread.sleep(700L);
        long asked = System.nanoTime();
        cancel.set(true);
        run.join(10_000L);
        assertTrue(ended[0] != 0L);
        assertTrue(ended[0] - asked < 3_000_000_000L);
    }
}

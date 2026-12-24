package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.DoubleSupplier;

import static org.junit.Assert.assertEquals;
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
        assertFalse(crew.shares(2));
        assertTrue(crew.shares(4));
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

    @Test
    public void helpersLeaveASearchWhosePlaceWasMissed() throws InterruptedException {
        RouteChainCrew crew = new RouteChainCrew();
        double[] near = {0.0};
        List<String> helped = Collections.synchronizedList(new ArrayList<String>());
        CountDownLatch asked = new CountDownLatch(2);
        CountDownLatch free = new CountDownLatch(1);
        Thread missed = seek(crew, "missed", () -> near[0], helped, asked, free);
        Thread open = seek(crew, "open", () -> 17.0, helped, asked, free);
        asked.await();
        near[0] = 50.0;
        assertTrue(crew.help(2000L));
        assertEquals(Collections.singletonList("open"), new ArrayList<String>(helped));
        free.countDown();
        missed.join();
        open.join();
    }

    private static Thread seek(RouteChainCrew crew, String name, DoubleSupplier left, List<String> helped, CountDownLatch asked, CountDownLatch free) {
        Thread thread = new Thread(() -> {
            RouteChainCrew.Seek seek = crew.starts("chain", left);
            crew.all(2, hand(() -> {
                asked.countDown();
                await(free);
            }), () -> hand(() -> helped.add(name)));
            crew.ends(seek);
        });
        thread.start();
        return thread;
    }

    private static void await(CountDownLatch free) {
        try {
            free.await();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RouteChainCrew.Hand hand(Runnable part) {
        return new RouteChainCrew.Hand() {
            @Override
            public void take(int at) {
                part.run();
            }

            @Override
            public void rest() {
            }
        };
    }
}

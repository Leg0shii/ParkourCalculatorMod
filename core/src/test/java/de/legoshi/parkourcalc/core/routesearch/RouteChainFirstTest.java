package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class RouteChainFirstTest {

    @Test
    public void piecesFromPlacesAheadJoinToOneRoute() {
        RouteChainWarm course = new RouteChainWarm(0);
        assertTrue(course.run(60_000_000_000L, 0L, () -> false));
        FastPlayer p = course.start.copy();
        Movement189 movement = Movement189.on(course.world);
        for (int t = 0; t < course.result.keys.length; t++) {
            p.yaw = course.result.yaws[t];
            movement.tick(p, course.result.keys[t]);
        }
        assertTrue(WaveRoute.reach(course.goal).reached(p));
        assertTrue(course.result.note, course.result.note.contains(" whole ") || course.result.note.contains("ROUTE"));
    }

    @Test
    public void everyWarmCourseHasAWay() {
        for (int round = 0; round < 5; round++) {
            RouteChainWarm course = new RouteChainWarm(round);
            assertTrue("round " + round, course.run(30_000_000_000L, 0L, () -> false));
        }
    }
}

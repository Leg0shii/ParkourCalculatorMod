package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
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

    @Test
    public void anEndPieceThatStandsStillCanWaitLongerOrShorter() {
        RouteChainFirst.Tail tail = standing(4, 10, 4);
        assertEquals(1, tail.rests().size());
        int[] rest = tail.rests().get(0);
        for (int more = -6; more <= 7; more++) {
            RouteChainFirst.Tail bent = tail.bent(rest[1], more);
            assertEquals(tail.keys.length + more, bent.keys.length);
            assertEquals(tail.states[tail.keys.length].posZ, bent.states[bent.keys.length].posZ, 0.0);
            for (int t = 0; t < bent.keys.length; t++) {
                double step = bent.states[t + 1].posZ - bent.states[t].posZ;
                assertTrue(step == 0.0 || step == 0.25);
                assertEquals(step == 0.0 ? 0 : 1, bent.keys[t]);
            }
        }
    }

    @Test
    public void anEndPieceThatNeverStandsStillHasNoRest() {
        assertTrue(standing(5, 1, 5).rests().isEmpty());
    }

    private static RouteChainFirst.Tail standing(int before, int still, int after) {
        int length = before + still + after;
        int[] keys = new int[length];
        float[] yaws = new float[length];
        FastPlayer[] states = new FastPlayer[length + 1];
        states[0] = new FastPlayer();
        states[0].onGround = true;
        for (int t = 0; t < length; t++) {
            keys[t] = t < before || t >= before + still ? 1 : 0;
            states[t + 1] = states[t].copy();
            states[t + 1].posZ += 0.25 * keys[t];
        }
        return new RouteChainFirst.Tail(keys, yaws, states, 0, null);
    }
}

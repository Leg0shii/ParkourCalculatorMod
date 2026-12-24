package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LadderHandoverTest {

    private static final int TICKS = 9;
    private static final int LEAVES = 5;

    private static FastPlayer[] climb() {
        FastPlayer[] trace = new FastPlayer[TICKS + 1];
        for (int t = 0; t <= TICKS; t++) {
            FastPlayer p = new FastPlayer();
            boolean second = t > LEAVES;
            p.medium = Movement189.MEDIUM_LADDER;
            p.collidedHorizontally = t >= 2;
            p.posY = 10.0 + 0.1 * t;
            p.posZ = second ? 0.7 + 0.01 * (t - LEAVES) : t >= 2 ? 0.7 : 0.7 + 0.05 * (2 - t);
            p.motionZ = t >= 2 && !second ? 0.0 : 0.01;
            p.posX = second ? 4.7 : 4.7 - 0.05 * (LEAVES + 1 - t);
            p.motionX = second ? 0.0 : 0.05;
            trace[t] = p;
        }
        return trace;
    }

    @Test
    public void theFirstWallIsHeldLonger() {
        FastPlayer[] trace = climb();
        FastPlayer[] moved = LadderHandover.moved(trace, 1);
        assertEquals(0.0, moved[LEAVES + 1].motionZ, 0.0);
        assertEquals(0.7, moved[LEAVES + 1].posZ, 0.0);
        assertTrue(moved[LEAVES + 1].motionX != 0.0);
        assertTrue(moved[LEAVES + 1].posX < 4.7 && moved[LEAVES + 1].posX > trace[LEAVES].posX);
        assertEquals(0.0, moved[LEAVES + 2].motionX, 0.0);
        for (int t = 0; t <= TICKS; t++) {
            assertEquals(trace[t].posY, moved[t].posY, 0.0);
        }
    }

    @Test
    public void theSecondWallIsReachedSooner() {
        FastPlayer[] moved = LadderHandover.moved(climb(), -1);
        assertEquals(0.0, moved[LEAVES].motionX, 0.0);
        assertEquals(4.7, moved[LEAVES].posX, 0.0);
        assertTrue(moved[LEAVES].motionZ != 0.0);
    }

    @Test
    public void aClimbOnOneWallIsLeftAlone() {
        FastPlayer[] trace = climb();
        for (FastPlayer p : trace) {
            p.motionX = 0.05;
        }
        assertNull(LadderHandover.moved(trace, 1));
    }
}

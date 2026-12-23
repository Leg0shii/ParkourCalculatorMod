package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ExactWindowTest {

    private static List<FastPlayer> heights(double... rises) {
        List<FastPlayer> out = new ArrayList<FastPlayer>();
        double y = 10.0;
        out.add(at(y));
        for (double rise : rises) out.add(at(y += rise));
        return out;
    }

    private static FastPlayer at(double y) {
        FastPlayer p = new FastPlayer();
        p.posY = y;
        return p;
    }

    @Test
    public void aLadderIsAClimbAndAJumpIsNot() {
        assertTrue(ExactWindow.climbs(heights(0.0, 0.42, 0.33, 0.1176, 0.1176, 0.1176), 0, 6));
        assertFalse(ExactWindow.climbs(heights(0.0, 0.42, 0.3332, 0.2481, 0.1647, 0.083, 0.003, -0.0784), 0, 8));
        assertFalse(ExactWindow.climbs(heights(0.0, 0.0, 0.0, 0.0), 0, 4));
    }

    @Test
    public void onlyTheStretchCounts() {
        assertFalse(ExactWindow.climbs(heights(0.1176, 0.1176, 0.1176, 0.0, -0.2, -0.3, -0.4), 4, 7));
    }

    @Test
    public void aClimbGetsTheTimeOfTheNextRound() {
        assertTrue(ExactWindow.nanos(1200L, 0, true) == ExactWindow.nanos(1200L, 1));
        assertTrue(ExactWindow.nanos(1200L, ExactWindow.ROUNDS - 1, true) == 1200L);
    }
}

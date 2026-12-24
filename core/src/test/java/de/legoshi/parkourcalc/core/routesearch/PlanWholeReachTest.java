package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanWholeReachTest {

    private static final double SLACK = 1.0e-6;

    private static void open(PlanWholeReach reach, int ticks) {
        for (int axis = 0; axis < 2; axis++) {
            Arrays.fill(reach.low[axis], 0, ticks + 1, -Double.MAX_VALUE);
            Arrays.fill(reach.high[axis], 0, ticks + 1, Double.MAX_VALUE);
        }
    }

    private static void assertHolds(PlanWholePath path, String name) {
        PlanWholeReach reach = new PlanWholeReach(path.n);
        open(reach, path.n);
        for (int axis = 0; axis < 2; axis++) {
            System.arraycopy(path.low[axis], 0, reach.low[axis], 0, path.n + 1);
            System.arraycopy(path.high[axis], 0, reach.high[axis], 0, path.n + 1);
            assertTrue(name + " axis " + axis, reach.run(path.chain, axis, SLACK));
            for (int t = 0; t <= path.n; t++) {
                double at = path.at[axis][t];
                assertTrue(name + " axis " + axis + " tick " + t + " at " + at + " in " + reach.least[axis][t] + " " + reach.most[axis][t],
                        at >= reach.least[axis][t] - 1.0e-9 && at <= reach.most[axis][t] + 1.0e-9);
            }
        }
    }

    @Test
    public void holdsEveryPathInsideItsWindows() {
        Random random = new Random(21L);
        for (int k = 0; k < 1200; k++) {
            PlanWholePath path = new PlanWholePath(random, 5 + random.nextInt(36), false);
            path.windows(0.1 + 0.4 * random.nextDouble(), k % 3 == 0 ? 0.0 : 0.05, 0.0);
            assertHolds(path, "path " + k);
        }
    }

    @Test
    public void holdsPathsALadderSlowsDown() {
        Random random = new Random(22L);
        for (int k = 0; k < 1000; k++) {
            PlanWholePath path = new PlanWholePath(random, 5 + random.nextInt(36), true);
            path.windows(0.3, 0.05, 0.0);
            assertHolds(path, "path " + k);
        }
    }

    @Test
    public void holdsLongPathsWithFewWindows() {
        Random random = new Random(23L);
        for (int k = 0; k < 80; k++) {
            PlanWholePath path = new PlanWholePath(random, WindowRollout.MAX_TICKS, false);
            path.windows(0.02, 1.0, 0.0);
            assertHolds(path, "path " + k);
        }
    }

    @Test
    public void holdsLongPathsWithAWindowAtTheEnd() {
        Random random = new Random(24L);
        for (int n = 10; n <= WindowRollout.MAX_TICKS; n += 5) {
            PlanWholePath path = new PlanWholePath(random, n, false);
            Arrays.fill(path.chain.slides, false);
            path.windows(0.0, 0.0, 0.0);
            path.low[0][n] = path.at[0][n] - 0.01;
            path.high[1][n] = path.at[1][n] + 0.01;
            assertHolds(path, "ticks " + n);
        }
    }

    private static PlanWholeChain straight(int n, double radius) {
        PlanWholeChain chain = new PlanWholeChain(n);
        chain.n = n;
        for (int j = 0; j < n; j++) {
            chain.carryX[j] = 0.91;
            chain.keepX[j] = 1.0;
            chain.pushX[j] = 1.0;
            chain.radius[j] = radius;
        }
        return chain;
    }

    @Test
    public void refusesWhatIsTooFar() {
        PlanWholeReach reach = new PlanWholeReach(3);
        open(reach, 3);
        double farthest = 0.1 * (1.0 + 1.91 + 1.0 + 0.91 * 1.91);
        reach.low[0][3] = farthest - 1.0e-6;
        assertTrue(reach.run(straight(3, 0.1), 0, 0.0));
        assertEquals(farthest, reach.most[0][3], 1.0e-9);
        assertEquals(0.1, reach.most[0][1], 1.0e-9);
        assertEquals(0.1, reach.least[0][1], 1.0e-5);
        reach.low[0][3] = farthest + 1.0e-6;
        assertFalse(reach.run(straight(3, 0.1), 0, 0.0));
    }

    @Test
    public void slowsDownOnALadder() {
        PlanWholeChain chain = straight(3, 0.02);
        chain.freeX[1] = 0.3;
        chain.freeX[2] = 0.3 + 0.273;
        chain.freeX[3] = chain.freeX[2] + 0.91 * 0.273;
        chain.slides[1] = true;
        PlanWholeReach reach = new PlanWholeReach(3);
        open(reach, 3);
        assertTrue(reach.run(chain, 0, 0.0));
        assertEquals(0.32 + PlanWholeChain.SLIDE, reach.most[0][2], 1.0e-9);
        assertEquals(0.28 + PlanWholeChain.SLIDE, reach.least[0][2], 1.0e-9);
        assertEquals(0.28 + 1.91 * PlanWholeChain.SLIDE - 0.02, reach.least[0][3], 1.0e-9);
    }
}

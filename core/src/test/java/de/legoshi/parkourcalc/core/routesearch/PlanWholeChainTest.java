package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanWholeChainTest {

    private static final double[] HOLDS = {3.0, 0.3, 0.03, 0.003, 1.0e-4, 1.0e-5, 1.0e-6, 1.0e-7, 1.0e-7, 1.0e-7};
    private static final double[] SOLVER_HOLDS = {3.0, 1.0, 0.3, 0.1, 0.03, 0.01, 0.003, 0.001, 1.0e-4, 1.0e-5, 1.0e-5, 1.0e-5};
    private static final int PATHS = 400;

    @Test
    public void neverRefusesLimitsAPathKeeps() {
        Random random = new Random(11L);
        for (int k = 0; k < PATHS; k++) {
            PlanWholePath path = new PlanWholePath(random, 5 + random.nextInt(36), false);
            path.windows(0.5, k % 3 == 0 ? 0.0 : 0.05, 0.0);
            PlanWholeChain chain = path.chain;
            System.arraycopy(path.thrustX, 0, chain.thrustX, 0, path.n);
            System.arraycopy(path.thrustZ, 0, chain.thrustZ, 0, path.n);
            chain.follow();
            assertEquals("path " + k, 0.0, chain.miss(), 1.0e-20);
            chain.afresh();
            for (double hold : HOLDS) {
                chain.hold = hold;
                chain.relax();
                assertEquals("path " + k + " hold " + hold, 0.0, chain.floor, 1.0e-20);
            }
            assertTrue("path " + k + " misses " + chain.miss(), chain.miss() < 1.0e-4);
        }
    }

    @Test
    public void closesTheMissOfLimitsAPathKeeps() {
        Random random = new Random(13L);
        int open = 0;
        int closed = 0;
        for (int k = 0; k < PATHS; k++) {
            PlanWholePath path = new PlanWholePath(random, 5 + random.nextInt(36), false);
            path.windows(0.5, k % 3 == 0 ? 0.0 : 0.001, 0.0);
            PlanWholeChain chain = path.chain;
            chain.afresh();
            for (double hold : SOLVER_HOLDS) {
                chain.hold = hold;
                chain.relax();
            }
            double before = chain.miss();
            if (before < 1.0e-9) {
                continue;
            }
            open++;
            double after = chain.close(1.0e-11);
            assertEquals("path " + k, chain.miss(), after, 1.0e-15);
            assertTrue("path " + k + " from " + before + " to " + after, after <= before);
            closed += after < 1.0e-9 ? 1 : 0;
        }
        assertTrue(closed + " closed of " + open, open > PATHS / 10 && closed > 0.95 * open);
    }

    @Test
    public void neverPutsTheFloorOverWhatThrustsReach() {
        Random random = new Random(12L);
        int tight = 0;
        int missed = 0;
        for (int k = 0; k < PATHS; k++) {
            PlanWholePath path = new PlanWholePath(random, 5 + random.nextInt(36), false);
            path.windows(0.3, 0.02, k % 2 == 0 ? 0.3 : 2.0);
            PlanWholeChain chain = path.chain;
            double least = Double.MAX_VALUE;
            double floor = 0.0;
            chain.afresh();
            for (double hold : HOLDS) {
                chain.hold = hold;
                chain.relax();
                least = Math.min(least, chain.miss());
                floor = Math.max(floor, chain.floor);
            }
            double[] bestX = chain.thrustX.clone();
            double[] bestZ = chain.thrustZ.clone();
            for (int tries = 0; tries < 60; tries++) {
                System.arraycopy(bestX, 0, chain.thrustX, 0, path.n);
                System.arraycopy(bestZ, 0, chain.thrustZ, 0, path.n);
                path.scatter(tries % 3 == 0 ? 1.0 : tries % 3 == 1 ? 1.0e-2 : 1.0e-4);
                chain.follow();
                least = Math.min(least, chain.miss());
                if (tries % 10 == 0) {
                    chain.relax();
                    least = Math.min(least, chain.miss());
                    floor = Math.max(floor, chain.floor);
                }
            }
            assertTrue("path " + k + " floor " + floor + " over " + least, floor <= least * (1.0 + 1.0e-9) + 1.0e-15);
            missed += least > 1.0e-6 ? 1 : 0;
            tight += least > 1.0e-6 && floor > 0.99 * least ? 1 : 0;
        }
        assertTrue(tight + " tight of " + missed, missed > PATHS / 2 && tight > 0.8 * missed);
    }

    @Test
    public void theGainOfAStopIsHowFastTheMissFallsWithTheCarry() {
        Random random = new Random(14L);
        int gains = 0;
        for (int k = 0; k < PATHS; k++) {
            PlanWholePath path = new PlanWholePath(random, 5 + random.nextInt(36), false);
            path.windows(0.5, 0.05, 0.0);
            PlanWholeChain chain = path.chain;
            Arrays.fill(chain.freeX, 0.0);
            Arrays.fill(chain.freeZ, 0.0);
            System.arraycopy(path.thrustX, 0, chain.thrustX, 0, path.n);
            System.arraycopy(path.thrustZ, 0, chain.thrustZ, 0, path.n);
            chain.follow();
            double[][] gain = new double[2][path.n];
            chain.stopGains(gain[0], gain[1]);
            for (int axis = 0; axis < 2; axis++) {
                double[] carry = axis == 0 ? chain.carryX : chain.carryZ;
                int t = 1 + random.nextInt(path.n - 1);
                double was = carry[t];
                carry[t] = was * (1.0 + 1.0e-6);
                chain.follow();
                double more = chain.miss();
                carry[t] = was * (1.0 - 1.0e-6);
                chain.follow();
                double less = chain.miss();
                carry[t] = was;
                double kept = axis == 0 ? chain.keepX[t - 1] : chain.keepZ[t - 1];
                double slope = kept == 0.0 ? 0.0 : (more - less) / 2.0e-6;
                assertEquals("path " + k + " axis " + axis + " tick " + t, slope, gain[axis][t], 1.0e-4 * Math.abs(slope) + 1.0e-6);
                gains += Math.abs(slope) > 1.0e-3 ? 1 : 0;
            }
        }
        assertTrue("only " + gains, gains > PATHS / 2);
    }

    @Test
    public void countsTwoLimitsAtOnePlaceTwice() {
        PlanWholeChain chain = new PlanWholeChain(1);
        chain.n = 1;
        chain.keepX[0] = 1.0;
        chain.keepZ[0] = 1.0;
        chain.pushX[0] = 1.0;
        chain.pushZ[0] = 1.0;
        chain.radius[0] = 0.1;
        chain.open();
        chain.limit(1, true, false, -1.1);
        chain.limit(1, true, false, -1.1);
        chain.hold = 1.0e-9;
        chain.afresh();
        for (int i = 0; i < 5; i++) {
            chain.relax();
        }
        double best = 2.0 * PlanRelax.DISK_WEIGHT / (2.0 + PlanRelax.DISK_WEIGHT);
        assertEquals(best, chain.miss(), 1.0e-6);
        assertEquals(best, chain.floor, 1.0e-6);
    }
}

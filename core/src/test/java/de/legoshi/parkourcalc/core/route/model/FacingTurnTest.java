package de.legoshi.parkourcalc.core.route.model;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class FacingTurnTest {

    @Test
    public void theLeastTurnIsTheRemainderBitForBit() {
        double[] edges = {0.0, -0.0, 180.0, -180.0, 360.0, -360.0, 540.0, -540.0, 720.0, Math.nextUp(180.0), Math.nextDown(540.0), Double.NaN};
        for (double turn : edges) {
            assertEquals(Double.doubleToLongBits(Math.IEEEremainder(turn, 360.0)), Double.doubleToLongBits(FacingTurn.least(turn)));
        }
        Random random = new Random(5L);
        for (int i = 0; i < 300_000; i++) {
            double turn = (random.nextDouble() - 0.5) * (i % 2 == 0 ? 1300.0 : 5000.0);
            assertEquals(Double.doubleToLongBits(Math.IEEEremainder(turn, 360.0)), Double.doubleToLongBits(FacingTurn.least(turn)));
        }
    }

    @Test
    public void aTurnGoesTheShortWayAndEndsOnTheSameDirection() {
        Random random = new Random(3L);
        for (int i = 0; i < 200_000; i++) {
            float facing = (random.nextFloat() - 0.5f) * 2000f;
            float target = (random.nextFloat() - 0.5f) * 1000f;
            float turn = FacingTurn.to(facing, target);
            float got = facing + turn;
            assertTrue(facing + " to " + target + " turns " + turn, Math.abs(turn) <= 180.02f);
            assertEquals(0.0, Math.IEEEremainder((double) got - target, 360.0), 3.0 * FacingTurn.CELL);
        }
    }

    @Test
    public void aTurnWithoutAWrapPushesExactlyLikeTheTarget() {
        Random random = new Random(5L);
        for (int i = 0; i < 200_000; i++) {
            float facing = (random.nextFloat() - 0.5f) * 360f;
            float target = Math.max(-180f, Math.min(180f, facing + (random.nextFloat() - 0.5f) * 300f));
            assertTrue(facing + " to " + target, Math.abs(target - facing) > 180f || FacingTurn.pushesAlike(facing + FacingTurn.to(facing, target), target));
        }
    }

    @Test
    public void aTurnAcrossTheBackPushesLikeTheTargetExceptOnACellEdge() {
        assertTrue(FacingTurn.pushesAlike(-129.33992f + FacingTurn.to(-129.33992f, 229.303513f), 229.303513f));
        Random random = new Random(9L);
        int edges = 0;
        for (int i = 0; i < 100_000; i++) {
            float facing = 91f + random.nextFloat() * 88f;
            float target = -91f - random.nextFloat() * 88f;
            edges += FacingTurn.pushesAlike(facing + FacingTurn.to(facing, target), target) ? 0 : 1;
            edges += FacingTurn.pushesAlike(target + FacingTurn.to(target, facing), facing) ? 0 : 1;
        }
        assertTrue(edges + " of 200000 miss the cell", edges < 1000);
    }
}

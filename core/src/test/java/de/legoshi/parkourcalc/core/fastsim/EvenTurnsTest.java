package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EvenTurnsTest {

    private static final int W = FastMovement.W;
    private static final int JUMP = FastMovement.JUMP;
    private static final int SPRINT = FastMovement.SPRINT;
    private static final int TICKS = 30;
    private static final long BUDGET = 700_000_000L;

    private final FastWorld world = TurnSmoothTest.floor();
    private final FastPlayer start = TurnSmoothTest.start(world);
    private final int[] keys = new int[TICKS];
    private final float[] yaws = new float[TICKS];

    public EvenTurnsTest() {
        for (int i = 0; i < TICKS; i++) {
            keys[i] = W | SPRINT | (i == 6 ? JUMP : 0);
            yaws[i] = 20f + (i % 2 == 0 ? 9f : -9f);
        }
    }

    @Test
    public void aShakyRunTurnsCalmlyAndEndsInTheSameState() {
        EvenTurns.Result r = EvenTurns.calm(world, null, start, keys, yaws, null, BUDGET, 2, () -> false);
        assertNotNull(r);
        assertTrue(r.before + " to " + r.after, r.after < 0.5 * r.before);
        assertTrue(WaveYaw.travel(start.yaw, r.yaws) < 0.5 * WaveYaw.travel(start.yaw, yaws));
        FastPlayer old = TurnSmoothTest.end(world, start, keys, yaws);
        FastPlayer now = TurnSmoothTest.end(world, start, r.keys, r.yaws);
        assertEquals(old.posX, now.posX, 2.0e-6);
        assertEquals(old.posZ, now.posZ, 2.0e-6);
        assertEquals(old.posY, now.posY, 1.0e-7);
        assertEquals(old.motionX, now.motionX, 1.0e-6);
        assertEquals(old.motionZ, now.motionZ, 1.0e-6);
    }

    @Test
    public void aGoalLeavesTheEndFree() {
        FastPlayer old = TurnSmoothTest.end(world, start, keys, yaws);
        WaveSearch.Goal goal = TurnSmoothTest.near(old, 0.3);
        EvenTurns.Result fixed = EvenTurns.calm(world, null, start, keys, yaws, null, BUDGET, 2, () -> false);
        EvenTurns.Result free = EvenTurns.calm(world, null, start, keys, yaws, goal, BUDGET, 2, () -> false);
        assertNotNull(fixed);
        assertNotNull(free);
        assertTrue(goal.reached(TurnSmoothTest.end(world, start, free.keys, free.yaws)));
        assertTrue(free.after + " free, " + fixed.after + " fixed", free.after < fixed.after);
    }

    @Test
    public void aStopEndsItAtOnce() {
        long began = System.nanoTime();
        assertNull(EvenTurns.calm(world, null, start, keys, yaws, null, 20_000_000_000L, 2, () -> true));
        assertTrue(System.nanoTime() - began < 5_000_000_000L);
    }
}

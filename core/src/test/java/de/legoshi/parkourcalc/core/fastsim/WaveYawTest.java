package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WaveYawTest {

    private static final int W = FastMovement.W;
    private static final int A = FastMovement.A;
    private static final int D = FastMovement.D;
    private static final int JUMP = FastMovement.JUMP;
    private static final int SPRINT = FastMovement.SPRINT;

    @Test
    public void alternatingStrafeSidesBecomeOneFacing() {
        FastWorld world = floor();
        FastPlayer start = start(world);
        int n = 44;
        int[] keys = new int[n];
        float[] yaws = new float[n];
        Random rnd = new Random(7);
        for (int i = 0; i < n; i++) {
            if (i == 3 || i == 4 || i == 30) {
                keys[i] = 0;
                yaws[i] = rnd.nextFloat() * 360f - 180f;
            } else if (i == 8) {
                keys[i] = W | A | SPRINT | JUMP;
                yaws[i] = 45f;
            } else if (i % 2 == 0) {
                keys[i] = W | A | SPRINT;
                yaws[i] = 45f;
            } else {
                keys[i] = W | D | SPRINT;
                yaws[i] = -45f;
            }
        }
        FastPlayer end = end(world, start, keys, yaws);
        assertTrue(end.onGround);
        WaveSearch.Goal goal = near(end, 0.01);
        WaveYaw.Result r = WaveYaw.smooth(world, start, keys, yaws, goal);
        assertTrue(r.reached);
        assertTrue(WaveYaw.replay(world, start, r.keys, r.yaws, goal));
        assertEquals(r.after, WaveYaw.travel(start.yaw, r.yaws), 1.0e-9);
        assertTrue(r.before > 2000.0);
        assertTrue("after " + r.after, r.after <= 45.0 + 1.0e-6);
        assertEquals(W | A | SPRINT | JUMP, r.keys[8]);
    }

    @Test
    public void aGoalThatAllowsNoRoundingStillEndsOnARouteThatReachesIt() {
        FastWorld world = floor();
        FastPlayer start = start(world);
        int n = 40;
        int[] keys = new int[n];
        float[] yaws = new float[n];
        for (int i = 0; i < n; i++) {
            boolean left = i % 3 != 0;
            keys[i] = W | (left ? A : D) | SPRINT | (i == 10 ? JUMP : 0);
            yaws[i] = left ? 67.5f : -22.5f;
        }
        FastPlayer end = end(world, start, keys, yaws);
        assertTrue(end.onGround);
        WaveSearch.Goal goal = near(end, 0.0);
        WaveYaw.Result r = WaveYaw.smooth(world, start, keys, yaws, goal);
        assertTrue(r.reached);
        assertTrue(WaveYaw.replay(world, start, r.keys, r.yaws, goal));
        assertTrue(r.after <= r.before);
    }

    private static WaveSearch.Goal near(final FastPlayer end, final double tolerance) {
        return new WaveSearch.Goal() {
            @Override
            public boolean reached(FastPlayer p) {
                return p.onGround && Math.abs(p.posX - end.posX) <= tolerance && Math.abs(p.posZ - end.posZ) <= tolerance;
            }
        };
    }

    private static FastPlayer end(FastWorld world, FastPlayer start, int[] keys, float[] yaws) {
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
        }
        return p;
    }

    private static FastPlayer start(FastWorld world) {
        FastPlayer p = new FastPlayer();
        new Movement189(world).reset(p, 0.5, 1.0, 0.5, 0.0, 0.0, 0.0, 0f);
        return p;
    }

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-24, 0, -24, 24, 6, 24);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = -24; x <= 24; x++) {
            for (int z = -24; z <= 24; z++) {
                world.set(x, 0, z, stone);
            }
        }
        return world;
    }
}

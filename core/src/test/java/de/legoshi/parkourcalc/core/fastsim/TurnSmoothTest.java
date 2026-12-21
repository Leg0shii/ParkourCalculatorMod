package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TurnSmoothTest {

    private static final int W = FastMovement.W;
    private static final int JUMP = FastMovement.JUMP;
    private static final int SPRINT = FastMovement.SPRINT;
    private static final long BUDGET = 2_000_000_000L;

    @Test
    public void aZigzagRunBecomesOneCalmTurnThatStillLands() {
        FastWorld world = floor();
        FastPlayer start = start(world);
        int n = 30;
        int[] keys = new int[n];
        float[] yaws = new float[n];
        for (int i = 0; i < n; i++) {
            keys[i] = W | SPRINT | (i == 6 ? JUMP : 0);
            yaws[i] = 20f + (i % 2 == 0 ? 9f : -9f);
        }
        FastPlayer end = end(world, start, keys, yaws);
        assertTrue(end.onGround);
        WaveSearch.Goal goal = near(end, 0.05);
        TurnSmooth.Result r = TurnSmooth.smooth(world, null, start, keys, yaws, goal, BUDGET);
        assertTrue(r.reached);
        assertTrue(WaveYaw.replay(world, start, r.keys, r.yaws, goal));
        assertTrue("watch " + r.watchBefore + " to " + r.watchAfter, r.watchAfter < r.watchBefore);
        double before = WaveYaw.travel(start.yaw, yaws);
        double after = WaveYaw.travel(start.yaw, r.yaws);
        assertTrue("travel " + before + " to " + after, after < before * 0.2);
        assertTrue("largest " + largest(start.yaw, r.yaws), largest(start.yaw, r.yaws) < 18.0);
        assertArrayEquals(keys, r.keys);
    }

    @Test
    public void aRouteThatDoesNotLandComesBackUnchanged() {
        FastWorld world = floor();
        FastPlayer start = start(world);
        int n = 12;
        int[] keys = new int[n];
        float[] yaws = new float[n];
        for (int i = 0; i < n; i++) {
            keys[i] = W | SPRINT;
            yaws[i] = i % 2 == 0 ? 30f : -30f;
        }
        WaveSearch.Goal never = new WaveSearch.Goal() {
            @Override
            public boolean reached(FastPlayer p) {
                return false;
            }
        };
        TurnSmooth.Result r = TurnSmooth.smooth(world, null, start, keys, yaws, never, BUDGET);
        assertFalse(r.reached);
        assertArrayEquals(yaws, r.yaws, 0f);
    }

    private static double largest(float startYaw, float[] yaws) {
        double worst = 0.0;
        double prev = startYaw;
        for (float yaw : yaws) {
            worst = Math.max(worst, Math.abs(yaw - prev));
            prev = yaw;
        }
        return worst;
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

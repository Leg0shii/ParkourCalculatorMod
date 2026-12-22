package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TurnTrackTest {

    private static final int W = FastMovement.W;
    private static final int A = FastMovement.A;
    private static final int D = FastMovement.D;
    private static final int JUMP = FastMovement.JUMP;
    private static final int SPRINT = FastMovement.SPRINT;

    @Test
    public void aShakyRunWithKeyNoiseBecomesACalmOneOnTheSamePath() throws Exception {
        FastWorld world = floor();
        FastPlayer start = start(world);
        int n = 24;
        int[] keys = new int[n];
        float[] yaws = new float[n];
        for (int i = 0; i < n; i++) {
            boolean left = i % 4 < 2;
            keys[i] = W | SPRINT | (left ? A : D) | (i == 6 ? JUMP : 0);
            yaws[i] = 20f + (left ? 45f : -45f) + (i % 2 == 0 ? 6f : -6f);
        }
        FastPlayer end = end(world, start, keys, yaws);
        assertTrue(end.onGround);
        WaveSearch.Goal goal = near(end, 0.05);
        TurnTrack.Config config = config();
        TurnTrack.Result r = TurnTrack.run(world, start, keys, yaws, goal, config);
        assertTrue(r.reached);
        assertTrue(r.found);
        assertTrue(WaveYaw.replay(world, start, r.keys, r.yaws, goal));
        assertEquals(n, r.keys.length);
        assertEquals(r.after, TurnTrack.cost(start.yaw, r.keys, r.yaws, config), 1.0e-6);
        assertTrue("cost " + r.before + " to " + r.after, r.after < r.before * 0.25);
        double before = WaveYaw.travel(start.yaw, yaws);
        double after = WaveYaw.travel(start.yaw, r.yaws);
        assertTrue("travel " + before + " to " + after, after < before * 0.2);
        assertTrue("largest " + largest(start.yaw, r.yaws), largest(start.yaw, r.yaws) <= 30.0);
        assertTrue("watch", TurnSmooth.watch(start.yaw, r.yaws) < TurnSmooth.watch(start.yaw, yaws));
        assertTrue("key changes " + changes(r.keys) + " of " + changes(keys), changes(r.keys) < changes(keys));
        for (int i = 0; i < n; i++) {
            assertEquals(i == 6, (r.keys[i] & JUMP) != 0);
        }
    }

    @Test
    public void aShortBudgetNarrowsTheSearchInsteadOfGivingUp() throws Exception {
        FastWorld world = floor();
        FastPlayer start = start(world);
        int n = 24;
        int[] keys = new int[n];
        float[] yaws = new float[n];
        for (int i = 0; i < n; i++) {
            boolean left = i % 4 < 2;
            keys[i] = W | SPRINT | (left ? A : D) | (i == 6 ? JUMP : 0);
            yaws[i] = 20f + (left ? 45f : -45f) + (i % 2 == 0 ? 6f : -6f);
        }
        WaveSearch.Goal goal = near(end(world, start, keys, yaws), 0.05);
        TurnTrack.Config config = config();
        config.cap = 32000;
        config.passes = 1;
        config.nanos = 1_500_000_000L;
        long began = System.nanoTime();
        TurnTrack.Result r = TurnTrack.run(world, start, keys, yaws, goal, config);
        double seconds = (System.nanoTime() - began) / 1e9;
        assertTrue("found after " + seconds + " s with cap " + r.cap, r.found);
        assertTrue("cap " + r.cap, r.cap < config.cap);
        assertTrue("seconds " + seconds, seconds < 6.0);
        assertTrue(WaveYaw.replay(world, start, r.keys, r.yaws, goal));
        assertTrue("cost " + r.before + " to " + r.after, r.after < r.before * 0.5);
    }

    @Test
    public void aRouteThatDoesNotLandComesBackUnchanged() throws Exception {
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
        TurnTrack.Result r = TurnTrack.run(world, start, keys, yaws, never, config());
        assertFalse(r.reached);
        assertFalse(r.found);
        assertArrayEquals(keys, r.keys);
        assertArrayEquals(yaws, r.yaws, 0f);
    }

    @Test
    public void aStoppedRunKeepsTheRoute() throws Exception {
        FastWorld world = floor();
        FastPlayer start = start(world);
        int n = 12;
        int[] keys = new int[n];
        float[] yaws = new float[n];
        for (int i = 0; i < n; i++) {
            keys[i] = W | SPRINT;
            yaws[i] = i % 2 == 0 ? 30f : -30f;
        }
        WaveSearch.Goal goal = near(end(world, start, keys, yaws), 0.05);
        TurnTrack.Config config = config();
        config.stop = true;
        TurnTrack.Result r = TurnTrack.run(world, start, keys, yaws, goal, config);
        assertTrue(r.reached);
        assertFalse(r.found);
        assertArrayEquals(yaws, r.yaws, 0f);
    }

    @Test
    public void theCostCountsTurnsRateStartsReversalsAndKeyChanges() {
        TurnTrack.Config config = config();
        int[] keys = {W | SPRINT, W | SPRINT, W | SPRINT | A, 0};
        float[] yaws = {10f, 5f, 5f, 90f};
        double first = 10.0 + config.rate * 10.0 + config.startCost;
        double second = 5.0 + config.rate * 15.0 + config.reverseCost;
        double third = config.rate * 5.0 + config.keyCost;
        double fourth = config.keyCost * 3.0;
        assertEquals(first + second + third + fourth, TurnTrack.cost(0f, keys, yaws, config), 1.0e-9);
    }

    private static TurnTrack.Config config() {
        TurnTrack.Config config = new TurnTrack.Config();
        config.threads = 2;
        config.cap = 2000;
        config.nanos = 20_000_000_000L;
        return config;
    }

    private static int changes(int[] keys) {
        int sum = 0;
        for (int i = 1; i < keys.length; i++) {
            sum += Integer.bitCount((keys[i] ^ keys[i - 1]) & ~JUMP);
        }
        return sum;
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

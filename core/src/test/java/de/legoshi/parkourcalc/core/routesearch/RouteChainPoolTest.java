package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainPoolTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int[][] BLOCKS = {{-1, 0, -3}, {0, 0, -3}, {-1, 0, -2}, {0, 0, -2}, {-1, 0, -1}, {0, 0, -1}, {0, 0, 0}, {1, 1, 3}, {3, 2, 4}, {7, 2, 9}};
    private static final double STANDING = -0.0784000015258789;
    private static final int WAITS = 4;
    private static final int FLIGHTS = 8;
    private static final long MOST_TURNED_AWAY = 20_000L;
    private static final long LONGEST_NANOS = 120_000_000_000L;

    private static final class Top implements RouteGoal {
        private final AABB region;

        Top(int[] block) {
            region = new AABB(new Vec3dCore(block[0] - 0.3, block[1] + 1.0, block[2] - 0.3), new Vec3dCore(block[0] + 1.3, block[1] + 1.0, block[2] + 1.3));
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && probe.position.y == region.min.y && probe.position.x >= region.min.x && probe.position.x <= region.max.x
                    && probe.position.z >= region.min.z && probe.position.z <= region.max.z;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }

    private static FastWorld world() {
        FastWorld world = new FastWorld(-8, -4, -10, 16, 12, 18);
        for (int x = -8; x < 16; x++) {
            for (int z = -10; z < 18; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int[] block : BLOCKS) {
            world.set(block[0], block[1], block[2], STONE);
        }
        return world;
    }

    @Test
    public void bothSolversShortenARouteThatWaits() {
        shortens(1, 1);
    }

    @Test
    public void severalFreshSolversShareTheWork() {
        shortens(21, 3);
    }

    private static void shortens(int threads, int workers) {
        FastWorld world = world();
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, -1.5);
        start.onGround = true;
        start.motionY = STANDING;
        RouteGoal goal = new Top(BLOCKS[BLOCKS.length - 1]);
        long began = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 2;
        config.firstOnly = true;
        config.cancelled = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChain.Result known = new RouteChain(world, null, start, goal, config).run();
        assertTrue(known.note, known.found());
        int[] keys = new int[known.keys.length + WAITS];
        float[] yaws = new float[keys.length];
        Arrays.fill(yaws, 0, WAITS, known.yaws[0]);
        System.arraycopy(known.keys, 0, keys, WAITS, known.keys.length);
        System.arraycopy(known.yaws, 0, yaws, WAITS, known.yaws.length);
        RouteChainPool pool = new RouteChainPool(threads, () -> new RouteJointRows(world, null, start, goal, config.cancelled));
        for (int i = 0; i < FLIGHTS; i++) {
            pool.add(Arrays.copyOf(keys, WAITS + 1 + i), Arrays.copyOf(yaws, WAITS + 1 + i), false);
        }
        pool.add(keys, yaws, true);
        AtomicInteger shortest = new AtomicInteger(keys.length);
        PlanLoose.together(workers, () -> {
            while (pool.busy() && !config.cancelled.getAsBoolean()) {
                pool.slice((k, y) -> {
                    shortest.accumulateAndGet(k.length, Math::min);
                    pool.add(k, y, true);
                });
            }
        });
        assertFalse(pool.note(), pool.busy());
        assertTrue(pool.note(), shortest.get() < keys.length);
        assertTrue(pool.note(), pool.note().contains("renewed 3 times"));
        assertTrue(pool.note(), turnedAway(pool.note()) < MOST_TURNED_AWAY);
    }

    private static long turnedAway(String note) {
        Matcher told = Pattern.compile("turned away (\\d+)").matcher(note);
        long most = -1L;
        while (told.find()) {
            most = Math.max(most, Long.parseLong(told.group(1)));
        }
        assertTrue(note, most >= 0L);
        return most;
    }

    @Test
    public void solverKeepsAThreadOfItsOwnOnSmallMachines() {
        assertEquals(0.4, RouteChainPool.share(1), 1.0e-9);
        assertEquals(0.4, RouteChainPool.share(4), 1.0e-9);
        assertEquals(3.0 / 14.0, RouteChainPool.share(14), 1.0e-9);
        assertEquals(5.0 / 28.0, RouteChainPool.share(28), 1.0e-9);
        assertEquals(0.15, RouteChainPool.share(64), 1.0e-9);
    }
}

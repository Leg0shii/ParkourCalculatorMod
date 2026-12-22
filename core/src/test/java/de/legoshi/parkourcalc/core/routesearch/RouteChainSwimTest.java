package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainSwimTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final int[][] BLOCKS = {{-7, 0, 0}, {-6, 0, 0}, {-5, 0, 0}, {-4, 0, 0}, {0, 0, 0}, {1, 0, 0}, {2, 0, 0}, {5, 1, -1}, {5, 2, -1}, {5, 3, -1}, {8, 1, 0}, {11, 1, 0}};
    private static final long LONGEST_NANOS = 20_000_000_000L;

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

    @Test
    public void kicksOffAWallInFloatingWaterBetweenTwoJumps() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = -20; x < 30; x++) {
            for (int z = -20; z < 20; z++) {
                for (int y = -10; y < 30; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int[] block : BLOCKS) {
            world.set(block[0], block[1], block[2], STONE);
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, -6.5, 1.0, 0.5);
        start.onGround = true;
        assertFalse(search(world, start).found());
        world.set(5, 1, 0, WATER);
        RouteChain.Result found = search(world, start);
        assertTrue(found.note, found.found());
        Movement189 movement = new Movement189(world);
        FastPlayer p = start.copy();
        for (int i = 0; i < found.keys.length; i++) {
            p.yaw = found.yaws[i];
            movement.tick(p, found.keys[i]);
        }
        int[] goal = BLOCKS[BLOCKS.length - 1];
        assertTrue(p.onGround);
        assertEquals(goal[1] + 1.0, p.posY, 0.0);
        assertEquals(goal[0] + 0.5, p.posX, 0.8);
        assertEquals(goal[2] + 0.5, p.posZ, 0.8);
    }

    private static RouteChain.Result search(FastWorld world, FastPlayer start) {
        long began = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 2;
        config.firstOnly = true;
        config.cancelled = () -> System.nanoTime() - began > LONGEST_NANOS;
        return new RouteChain(world, null, start, new Top(BLOCKS[BLOCKS.length - 1]), config).run();
    }
}

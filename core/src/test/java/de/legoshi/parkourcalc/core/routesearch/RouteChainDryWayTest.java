package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteChainDryWayTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final int[][] BLOCKS = {{-2, 0, 0}, {-1, 0, 0}, {0, 0, 0}, {1, 0, 0}, {2, 0, 0}, {5, 1, -1}, {5, 2, -1}, {5, 3, -1}, {8, 1, 0}, {11, 1, 0}};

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
    public void aWayThroughWaterIsNoDryWay() {
        FastWorld world = world();
        RouteChain chain = chain(world);
        assertTrue(chain.look() < Double.POSITIVE_INFINITY);
        assertEquals(Double.POSITIVE_INFINITY, chain.dry(), 0.0);
    }

    @Test
    public void aWayBesideTheWaterIsADryWay() {
        FastWorld world = world();
        world.set(5, 0, 1, STONE);
        RouteChain chain = chain(world);
        assertTrue(chain.look() <= chain.dry());
        assertTrue(chain.dry() < Double.POSITIVE_INFINITY);
    }

    private static RouteChain chain(FastWorld world) {
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, -1.5, 1.0, 0.5);
        start.onGround = true;
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 1;
        config.cancelled = () -> false;
        return new RouteChain(world, null, start, new Top(BLOCKS[BLOCKS.length - 1]), config);
    }

    private static FastWorld world() {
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
        world.set(5, 1, 0, WATER);
        return world;
    }
}

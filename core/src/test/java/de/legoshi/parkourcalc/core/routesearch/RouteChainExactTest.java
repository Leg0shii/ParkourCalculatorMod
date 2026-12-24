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

public class RouteChainExactTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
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
    public void aPlainJumpIsAskedExactlyFirst() {
        int[][] blocks = {{0, 0, 0}, {3, 0, 0}, {6, 0, 1}};
        RouteChain.Result found = run(blocks);
        assertTrue(found.note, found.note.contains("exact+"));
    }

    @Test
    public void aJumpThatIsTooFarIsDroppedAndTheWayAroundIsFound() {
        int[][] blocks = {{0, 0, 0}, {2, 0, 2}, {4, 0, 2}, {5, 0, 0}};
        RouteChain.Result found = run(blocks);
        assertTrue(found.note, found.note.contains("exact-"));
    }

    private static RouteChain.Result run(int[][] blocks) {
        FastWorld world = new FastWorld(-8, -4, -10, 16, 12, 18);
        for (int x = -8; x < 16; x++) {
            for (int z = -10; z < 18; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int[] block : blocks) {
            world.set(block[0], block[1], block[2], STONE);
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, blocks[0][0] + 0.5, blocks[0][1] + 1.0, blocks[0][2] + 0.5);
        start.onGround = true;
        start.motionY = -0.0784000015258789;
        int[] goal = blocks[blocks.length - 1];
        long began = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 1;
        config.firstOnly = true;
        config.cancelled = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChain.Result found = new RouteChain(world, null, start, new Top(goal), config).run();
        assertTrue(found.note, found.found());
        Movement189 movement = new Movement189(world);
        FastPlayer p = start.copy();
        for (int i = 0; i < found.keys.length; i++) {
            p.yaw = found.yaws[i];
            movement.tick(p, found.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(goal[1] + 1.0, p.posY, 0.0);
        assertEquals(goal[0] + 0.5, p.posX, 0.8);
        assertEquals(goal[2] + 0.5, p.posZ, 0.8);
        return found;
    }
}

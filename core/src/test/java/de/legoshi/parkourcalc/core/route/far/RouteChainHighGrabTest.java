package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteChainHighGrabTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final int EDGE = 9;
    private static final int[] GOAL = {EDGE + 4, 3, 0};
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
    public void aLadderAboveTheTakeOffIsCaughtFromTheFarEndOfAPlatform() {
        FastWorld world = new FastWorld(-8, -4, -10, 20, 12, 10);
        for (int x = -8; x < 20; x++) {
            for (int z = -10; z < 10; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int x = 0; x <= EDGE; x++) {
            world.set(x, 0, 0, STONE);
        }
        for (int y = 2; y <= 3; y++) {
            world.set(GOAL[0] - 1, y, GOAL[2], LADDER);
            world.set(GOAL[0], y, GOAL[2], STONE);
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        long began = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 2;
        config.firstOnly = true;
        config.cancelled = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChain.Result found = new RouteChain(world, null, start, new Top(GOAL), config).run();
        assertTrue(found.found());
        Movement189 movement = new Movement189(world);
        FastPlayer p = start.copy();
        for (int i = 0; i < found.keys.length; i++) {
            p.yaw = found.yaws[i];
            movement.tick(p, found.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(GOAL[1] + 1.0, p.posY, 0.0);
        assertEquals(GOAL[0] + 0.5, p.posX, 0.8);
        assertEquals(GOAL[2] + 0.5, p.posZ, 0.8);
    }
}

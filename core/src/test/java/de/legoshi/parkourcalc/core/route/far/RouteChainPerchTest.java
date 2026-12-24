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

import static org.junit.Assert.assertTrue;

public class RouteChainPerchTest {

    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind EDGE = BlockKind.of("minecraft:iron_trapdoor", 0, 0.6F, new double[]{0, 0, 0.9375, 1, 1, 1});
    private static final BlockKind CARPET = BlockKind.of("minecraft:carpet", 0, 0.6F, new double[]{0, 0, 0, 1, 0.0625, 1});
    private static final int FAR = 5;
    private static final long LONGEST_NANOS = 20_000_000_000L;

    @Test
    public void anEdgeThatHoldsThePlayerForOneTickIsNotRefusedAsTooFar() {
        FastWorld world = new FastWorld(-6, -6, -6, 8, 12, 14);
        for (int x = -6; x < 8; x++) {
            for (int z = -6; z < 14; z++) {
                for (int y = -6; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        world.set(0, 0, -1, SLAB);
        world.set(0, 0, 0, SLAB);
        world.set(0, 0, FAR - 1, EDGE);
        world.set(0, 0, FAR, STONE);
        world.set(0, 1, FAR, CARPET);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 0.5, -0.5);
        start.onGround = true;
        start.motionY = -0.0784000015258789;
        AABB region = new AABB(new Vec3dCore(-0.3, 1.0625, FAR - 0.3), new Vec3dCore(1.3, 1.0625, FAR + 1.3));
        long began = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 4;
        config.firstOnly = true;
        config.exactEnough = true;
        config.exactRefuses = true;
        config.cancelled = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChain.Result found = new RouteChain(world, null, start, new OnCarpet(region), config).run();
        assertTrue(found.found());
    }

    private static final class OnCarpet implements RouteGoal {
        private final AABB region;

        OnCarpet(AABB region) {
            this.region = region;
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
}

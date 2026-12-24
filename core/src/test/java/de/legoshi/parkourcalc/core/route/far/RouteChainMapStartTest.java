package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainMapStartTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLIME = BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1});
    private static final double RESTING = -0.0784;
    private static final double SPRUNG = 0.83;

    @Test
    public void aStartThatFliesUpFromSlimeReachesWhatNoJumpReaches() {
        assertFalse(reaches(RESTING));
        assertTrue(reaches(SPRUNG));
    }

    private static boolean reaches(double speed) {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        world.set(0, 0, 0, SLIME);
        for (int x = 0; x < 3; x++) {
            for (int z = 2; z < 5; z++) {
                world.set(x, 3, z, STONE);
            }
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        start.motionY = speed;
        AABB goal = new AABB(new Vec3dCore(-0.3, 4.0, 1.7), new Vec3dCore(3.3, 4.0, 5.3));
        RouteChainMap map = new RouteChainMap(world, null, start, Collections.singletonList(goal), 1, () -> false);
        for (RouteChainMap.Node to : map.start.hops.keySet()) {
            if (to.height == 4.0) {
                return true;
            }
        }
        return false;
    }
}

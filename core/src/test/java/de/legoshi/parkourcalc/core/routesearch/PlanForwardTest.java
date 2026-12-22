package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class PlanForwardTest {

    @Test
    public void ladderBelowEveryFloorIsReached() {
        FastWorld world = new FastWorld(-20, -10, -20, 20, 30, 20);
        world.set(0, 6, 0, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1}));
        for (int y = 3; y <= 6; y++) {
            world.set(1, y, 0, BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0, 0, 0, 0.125, 1, 1}));
        }
        FastPlayer from = new FastPlayer();
        new Movement189(world).setPosition(from, 1.6, 4.5, 0.5);
        from.motionX = -0.1;
        from.motionY = -0.0784;
        from.onGround = false;
        PlanMap map = new PlanMap(world, from, new AABB(new Vec3dCore(0.0, 7.0, 0.0), new Vec3dCore(1.0, 7.0, 1.0)), false);
        assertTrue(map.hasGoal());
        assertTrue(new PlanForward(map, 60, () -> false).seekGoal() > 0);
    }
}

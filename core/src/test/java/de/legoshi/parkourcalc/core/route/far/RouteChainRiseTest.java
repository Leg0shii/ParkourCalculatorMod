package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainRiseTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0, 0, 0, 0.125, 1, 1});

    private static FastWorld world() {
        FastWorld world = new FastWorld(0, 0, 0, 12, 12, 12);
        for (int y = 1; y <= 3; y++) {
            world.set(3, y, 5, STONE);
            world.set(3, y, 6, STONE);
            world.set(4, y, 6, STONE);
        }
        world.set(4, 1, 5, LADDER);
        return world;
    }

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, 4.9, 1.2, 5.68);
        p.motionX = -0.05;
        p.motionY = -0.078;
        p.motionZ = 0.1;
        p.sprinting = true;
        p.jumpMovementFactor = MovementRules.SPRINT_AIR_PUSH;
        return p;
    }

    @Test
    public void fromTheLadderOntoItsOwnThinTop() {
        FastWorld world = world();
        AABB top = new AABB(new Vec3dCore(4.0, 2.0, 5.0), new Vec3dCore(4.4249, 2.0, 5.7));
        List<RouteChainRise.Arrival> found = new RouteChainRise(tick -> world, start(), top, () -> false).search();
        assertFalse(found.isEmpty());
        for (RouteChainRise.Arrival arrival : found) {
            FastPlayer p = start();
            Movement189 movement = new Movement189(world);
            for (int i = 0; i < arrival.keys.length; i++) {
                p.yaw = arrival.yaws[i];
                movement.tick(p, arrival.keys[i]);
            }
            assertTrue(p.onGround);
            assertEquals(2.0, p.posY, 1.0e-9);
            assertEquals(arrival.player.posX, p.posX, 0.0);
            assertEquals(arrival.player.posZ, p.posZ, 0.0);
            assertTrue("" + arrival.keys.length, arrival.keys.length <= 25);
        }
    }

    @Test
    public void nothingWithoutALadder() {
        FastWorld world = world();
        world.set(4, 1, 5, BlockKind.of("minecraft:air", 0, 0.6F, new double[0]));
        AABB top = new AABB(new Vec3dCore(4.0, 2.0, 5.0), new Vec3dCore(4.4249, 2.0, 5.7));
        assertTrue(new RouteChainRise(tick -> world, start(), top, () -> false).search().isEmpty());
    }
}

package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteChainLinkedTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int[][] BLOCKS = {{0, 0, 0}, {3, 0, 0}, {6, 1, 0}, {9, 1, 0}, {12, 1, 0}};

    @Test
    public void aWholeWayKnowsThePlacesItCameOver() {
        FastWorld world = world();
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        int[] last = BLOCKS[BLOCKS.length - 1];
        RouteGoal goal = new RouteChain.Landing(new AABB(new Vec3dCore(last[0] - 0.3, last[1] + 1.0, last[2] - 0.3), new Vec3dCore(last[0] + 1.3, last[1] + 1.0, last[2] + 1.3)));
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 1;
        config.cancelled = () -> false;
        RouteChain chain = new RouteChain(world, null, start, goal, config);
        RouteChain.Result route = chain.run();
        assertTrue(route.found());

        FastPlayer player = start.copy();
        Movement189 movement = Movement189.on(world);
        for (int t = 0; t < route.keys.length; t++) {
            player.yaw = route.yaws[t];
            movement.tick(player, route.keys[t]);
        }
        RouteChain.Stop end = chain.linked(player, route.keys, route.yaws, null);
        assertEquals(route.keys.length, end.tick);
        assertArrayEquals(route.keys, RouteChain.keys(end));
        assertTrue(Arrays.equals(route.yaws, RouteChain.yaws(end)));
        int places = 0;
        for (RouteChain.Stop stop = end.before; stop.before != null; stop = stop.before) {
            assertTrue(stop.node.stands());
            assertEquals(stop.node.height, stop.player.posY, 1.0e-6);
            assertTrue(stop.player.onGround);
            places++;
        }
        assertTrue(places + "", places >= BLOCKS.length - 2);
    }

    private static FastWorld world() {
        FastWorld world = new FastWorld(-8, -6, -8, 24, 14, 16);
        for (int x = -8; x < 16; x++) {
            for (int z = -8; z < 8; z++) {
                for (int y = -6; y < 8; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int[] block : BLOCKS) {
            world.set(block[0], block[1], block[2], STONE);
        }
        return world;
    }
}

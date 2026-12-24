package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class RouteTailMendTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int LENGTH = 16;
    private static final int STEP = 4;
    private static final long LONGEST_NANOS = 20_000_000_000L;

    @Test
    public void shortensTheWayToADoorUntilItIsInTime() {
        FastWorld world = new FastWorld(-6, -4, -6, 12, 14, LENGTH + 12);
        for (int x = -6; x < 6; x++) {
            for (int z = -6; z < LENGTH + 6; z++) {
                for (int y = -4; y < 10; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int z = 0; z <= LENGTH; z++) {
            world.set(0, 0, z, STONE);
        }
        for (int z = LENGTH - STEP; z <= LENGTH; z++) {
            world.set(0, 1, z, STONE);
        }
        FastPlayer start = new FastPlayer();
        Movement189 movement = new Movement189(world);
        movement.setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        FastPlayer p = start.copy();
        int[] keys = new int[200];
        int ticks = 0;
        while (!p.onGround || p.posY < 2.0) {
            keys[ticks] = FastMovement.W | (p.posZ > LENGTH - STEP - 1.0 ? FastMovement.JUMP : 0);
            movement.tick(p, keys[ticks++]);
        }
        AABB goal = new AABB(new Vec3dCore(-0.3, 2.0, LENGTH - STEP - 0.3), new Vec3dCore(1.3, 2.0, LENGTH + 1.3));
        RouteChainMap map = new RouteChainMap(world, null, start, Collections.singletonList(goal), 1, () -> false);
        map.aim(goal);
        RouteChainMap.Node door = map.on(map.map.surfaceUnder(p), p.posX, p.posZ);
        assertNotNull(door);
        int least = ticks - STEP;
        int[][] found = new int[1][];
        FastPlayer[] end = new FastPlayer[1];
        long began = System.nanoTime();
        RouteTailMend mend = new RouteTailMend(world, null, start, map, 1, () -> found[0] != null || System.nanoTime() - began > LONGEST_NANOS, () -> false, (node, player, k, y) -> {
            found[0] = k;
            end[0] = player;
        });
        assertFalse(mend.late(door, ticks, Arrays.copyOf(keys, ticks), new float[ticks]));
        assertFalse(mend.asks());
        assertTrue(mend.late(door, least, Arrays.copyOf(keys, ticks), new float[ticks]));
        while (mend.asks() && System.nanoTime() - began < LONGEST_NANOS) {
            mend.begins();
            mend.slice();
        }
        assertNotNull(mend.state(), found[0]);
        assertTrue(found[0].length <= least);
        assertTrue(end[0].onGround);
        assertEquals(2.0, end[0].posY, 0.0);
    }
}

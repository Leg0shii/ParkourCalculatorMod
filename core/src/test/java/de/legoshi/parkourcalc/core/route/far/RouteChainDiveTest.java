package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainDiveTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 2, 0.6F, new double[]{0, 0, 0.875, 1, 1, 1});
    private static final int[] GRIP = {4, 6, 5};

    @Test
    public void aLadderIsCaughtByFallingThroughHangingWater() {
        List<FastPlayer> caught = new ArrayList<FastPlayer>();
        RouteChainDive dive = dive(true);
        int first = dive.search(() -> false, (player, keys, yaws) -> caught.add(replay(keys, yaws)));
        assertTrue(first > 0);
        assertFalse(caught.isEmpty());
        for (FastPlayer p : caught) {
            assertTrue(p.motionY < 0.0);
            assertTrue(caughtNext(p));
        }
    }

    @Test
    public void withoutWaterThereIsNothingToDiveThrough() {
        assertEquals(-1, dive(false).search(() -> false, (player, keys, yaws) -> {
            throw new AssertionError("caught without water");
        }));
    }

    private static boolean caughtNext(FastPlayer before) {
        Movement189 movement = new Movement189(world(true));
        for (int yaw = 0; yaw < 360; yaw += 5) {
            FastPlayer p = before.copy();
            p.yaw = yaw;
            movement.tick(p, FastMovement.W);
            if (Math.floor(p.posX) == GRIP[0] && Math.floor(p.posY) == GRIP[1] && Math.floor(p.posZ) == GRIP[2]) {
                return true;
            }
        }
        return false;
    }

    private static FastPlayer replay(int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world(true));
        FastPlayer p = start(movement);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
        }
        return p;
    }

    private static RouteChainDive dive(boolean wet) {
        FastWorld world = world(wet);
        return new RouteChainDive(new FastWorld[]{world}, start(new Movement189(world)), GRIP[0], GRIP[1], GRIP[2]);
    }

    private static FastPlayer start(Movement189 movement) {
        FastPlayer start = new FastPlayer();
        movement.setPosition(start, 0.5, 15.0, 0.5);
        start.onGround = true;
        return start;
    }

    private static FastWorld world(boolean wet) {
        FastWorld world = new FastWorld(-10, 0, -10, 20, 30, 20);
        for (int x = -10; x < 20; x++) {
            for (int z = -10; z < 20; z++) {
                for (int y = 0; y < 30; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        world.set(0, 14, 0, STONE);
        world.set(GRIP[0], GRIP[1], GRIP[2], LADDER);
        if (wet) {
            world.set(3, 10, 4, WATER);
            world.set(3, 10, 3, WATER);
        }
        return world;
    }
}

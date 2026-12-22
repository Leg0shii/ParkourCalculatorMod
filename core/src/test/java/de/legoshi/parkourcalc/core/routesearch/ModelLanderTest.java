package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.StandPatch;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModelLanderTest {

    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int TICKS = 24;

    @Test
    public void turnsAJumpThatLandsBesideTheBlockOntoIt() {
        FastWorld world = pillar(3, 3);
        FastPlayer start = start(world);
        ModelLander lander = new ModelLander(world, null, 3 - 0.3, 5 + 0.3, 3 - 0.3, 4 + 0.3, 2.0);
        assertFalse(lands(world, start, keys(), yaws(0f)));
        boolean landed = lander.land(start, keys(), yaws(0f));
        assertTrue(lander.note(), landed);
        assertTrue(lander.missBefore() > 0.1);
        assertEquals(0.0, lander.restError(), 0.0);
        assertTrue(lands(world, start, lander.landedKeys(), lander.landedYaws()));
        assertTrue(lander.ticks() < 2000);
    }

    @Test
    public void saysHowFarAJumpOutOfReachStaysShort() {
        FastWorld world = pillar(3, 9);
        ModelLander lander = new ModelLander(world, null, 3 - 0.3, 5 + 0.3, 9 - 0.3, 10 + 0.3, 2.0);
        boolean landed = lander.land(start(world), keys(), yaws(0f));
        assertFalse(lander.note(), landed);
        assertTrue(lander.note(), lander.restError() > 0.5);
        assertNull(lander.landedKeys());
        assertTrue(lander.missAfter() <= lander.missBefore());
    }

    @Test
    public void onlyTheTopOfTheBlockInsideTheBoxCounts() {
        FastWorld world = pillar(3, 5);
        StandPatch patch = StandPatch.of(world, null, 0.0, 9.0, 0.0, 9.0, 2.0);
        assertNotNull(patch);
        assertEquals(0.0, patch.distance(4.0, 2.1, 5.5), 0.0);
        assertEquals(0.7, patch.distance(2.0, 2.1, 5.5), 1.0e-4);
        assertNull(StandPatch.of(world, null, 0.0, 2.0, 0.0, 2.0, 2.0));
    }

    @Test
    public void aCeilingClosesTheBlockForFeetThatAreTooHigh() {
        FastWorld world = pillar(3, 5);
        for (int x = 2; x <= 5; x++) {
            for (int z = 4; z <= 6; z++) {
                world.set(x, 4, z, stone());
            }
        }
        StandPatch patch = StandPatch.of(world, null, 2.7, 5.3, 4.7, 6.3, 2.0);
        assertNotNull(patch);
        assertEquals(0.0, patch.distance(4.0, 2.1, 5.5), 0.0);
        assertTrue(Double.isInfinite(patch.distance(4.0, 2.3, 5.5)));
        assertNull(patch.nearest(4.0, 2.3, 5.5));
    }

    private static boolean lands(FastWorld world, FastPlayer from, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = from.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
            if (p.onGround && p.posY == 2.0) {
                return true;
            }
        }
        return false;
    }

    private static int[] keys() {
        int[] keys = new int[TICKS];
        Arrays.fill(keys, RUN);
        keys[4] |= FastMovement.JUMP;
        return keys;
    }

    private static float[] yaws(float yaw) {
        float[] yaws = new float[TICKS];
        Arrays.fill(yaws, yaw);
        return yaws;
    }

    private static FastPlayer start(FastWorld world) {
        FastPlayer p = new FastPlayer();
        new Movement189(world).reset(p, 2.0, 1.0, 0.0, 0.0, -0.0784000015258789, 0.0, 0f);
        p.onGround = true;
        return p;
    }

    private static BlockKind stone() {
        return BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    }

    private static FastWorld pillar(int x, int z) {
        FastWorld world = new FastWorld(-8, 0, -8, 16, 8, 16);
        for (int bx = -8; bx <= 16; bx++) {
            for (int bz = -8; bz <= 16; bz++) {
                world.set(bx, 0, bz, stone());
            }
        }
        world.set(x, 1, z, stone());
        world.set(x + 1, 1, z, stone());
        return world;
    }
}

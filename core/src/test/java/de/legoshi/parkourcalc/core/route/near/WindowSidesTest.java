package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class WindowSidesTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final double EAST = 1.7;
    private static final double SOUTH = 1.7;

    private final FastWorld world = new FastWorld(-5, -5, -5, 10, 10, 10);

    private FastPlayer moved(double x, double z) {
        FastPlayer p = new FastPlayer();
        new Movement189(world).setPosition(p, x, 1.0, z);
        p.motionX = 0.3;
        p.motionZ = 0.3;
        return p;
    }

    private void corner() {
        for (int i = 0; i <= 2; i++) {
            world.set(2, 1, i, STONE);
            world.set(i, 1, 2, STONE);
        }
    }

    @Test
    public void oneWallStopsOnlyItsAxis() {
        corner();
        FastPlayer p = moved(1.9, 1.9);
        new WindowSides.Side(0, EAST).stops(world, p, 1.6, 1.6, 1);
        assertEquals(EAST, p.posX, 0.0);
        assertEquals(0.0, p.motionX, 0.0);
        assertEquals(1.9, p.posZ, 0.0);
        assertEquals(0.3, p.motionZ, 0.0);
        assertTrue(p.collidedHorizontally);
    }

}

package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class HopLadderTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 2, 0.6F, new double[]{0, 0, 0.8125, 1, 1, 1});
    private static final int NORTH = 2;
    private static final int SOUTH = 3;
    private static final double NEAR = 1.0e-5;

    @Test
    public void aCornerBlockIsAWallOverPartOfTheLadder() {
        FastWorld world = new FastWorld(-5, -5, -5, 10, 15, 10);
        world.set(0, 1, 0, LADDER);
        world.set(1, 1, -1, STONE);
        HopScene scene = new HopScene(new HopScenes(), 0, world, new int[]{-3, 0, -3}, new int[]{3, 4, 3}, new FastPlayer());
        HopRung rung = scene.rungs.get(0);
        List<double[]> corner = scene.walls(rung, NORTH, 1.0);
        assertEquals(1, corner.size());
        assertArrayEquals(new double[]{0.3, 0.7, 1.0}, corner.get(0), NEAR);
        List<double[]> ladder = scene.walls(rung, SOUTH, 1.0);
        assertEquals(1, ladder.size());
        assertEquals(0.5125, ladder.get(0)[0], NEAR);
        assertTrue(Double.isInfinite(ladder.get(0)[1]));
    }
}

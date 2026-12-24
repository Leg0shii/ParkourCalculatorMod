package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class ButtonRayTest {

    private static final int[] BUTTON = {0, 1, 3};
    private static final double[] CUBE = {0.0, 0.0, 0.0, 1.0, 1.0, 1.0};

    private static BlockKind kind(String name, int meta, double... boxes) {
        return BlockKind.of("minecraft:" + name, meta, 0.6F, boxes);
    }

    private static boolean seen(BlockKind between, double x, double y, double yaw, double pitch) {
        FastWorld world = new FastWorld(-4, -4, -4, 5, 5, 5);
        world.set(0, 1, 4, kind("stone", 0, CUBE));
        world.set(0, 1, 3, kind("stone_button", 4));
        world.set(0, 1, 2, between);
        FastPlayer p = new FastPlayer();
        p.posX = x;
        p.posY = y - 1.62;
        p.posZ = 0.5;
        return ButtonRay.hits(world, p, (float) yaw, pitch, BUTTON);
    }

    private static boolean seen(BlockKind between) {
        return seen(between, 0.5, 1.5, 0.0, 0.0);
    }

    @Test
    public void buttonBoxesOfTheGame() {
        double[][] out = {{0.3125, 0.875, 0.375, 0.6875, 1, 0.625}, {0, 0.375, 0.3125, 0.125, 0.625, 0.6875}, {0.875, 0.375, 0.3125, 1, 0.625, 0.6875},
                {0.3125, 0.375, 0, 0.6875, 0.625, 0.125}, {0.3125, 0.375, 0.875, 0.6875, 0.625, 1}, {0.3125, 0, 0.375, 0.6875, 0.125, 0.625}};
        double[][] in = {{0.3125, 0.9375, 0.375, 0.6875, 1, 0.625}, {0, 0.375, 0.3125, 0.0625, 0.625, 0.6875}, {0.9375, 0.375, 0.3125, 1, 0.625, 0.6875},
                {0.3125, 0.375, 0, 0.6875, 0.625, 0.0625}, {0.3125, 0.375, 0.9375, 0.6875, 0.625, 1}, {0.3125, 0, 0.375, 0.6875, 0.0625, 0.625}};
        for (int meta = 0; meta < 6; meta++) {
            assertArrayEquals(out[meta], kind("stone_button", meta).sight, 0.0);
            assertArrayEquals(in[meta], kind("wooden_button", meta | 8).sight, 0.0);
        }
    }

    @Test
    public void blocksWithoutCollisionHideOnlyWithTheirOwnBox() {
        assertEquals(true, seen(BlockKind.EMPTY));
        assertEquals(true, seen(kind("water", 0)));
        assertEquals(true, seen(kind("fire", 0)));
        assertEquals(true, seen(kind("redstone_wire", 0)));
        assertEquals(true, seen(kind("stone_pressure_plate", 0)));
        assertEquals(true, seen(kind("rail", 0)));
        assertEquals(true, seen(kind("brown_mushroom", 0)));
        assertEquals(false, seen(kind("tallgrass", 1)));
        assertEquals(false, seen(kind("web", 0)));
        assertEquals(false, seen(kind("vine", 1)));
        assertEquals(true, seen(kind("vine", 2)));
        assertEquals(false, seen(kind("stone_button", 3)));
        assertEquals(false, seen(kind("wall_sign", 2)));
        assertEquals(true, seen(kind("wall_sign", 5)));
    }

    @Test
    public void anOpenFenceGateStillHidesTheButton() {
        assertEquals(false, seen(kind("fence_gate", 4)));
    }

    @Test
    public void aFenceIsOneBlockHighForTheLook() {
        BlockKind fence = kind("fence", 0, 0.375, 0, 0.375, 0.625, 1.5, 0.625);
        assertEquals(1.0, fence.sight[4], 0.0);
        assertEquals(false, seen(fence));
    }

    @Test
    public void aFenceCornerHidesItsWholeSquare() {
        BlockKind corner = kind("fence", 0, 0.375, 0, 0, 0.625, 1.5, 0.625, 0, 0, 0.375, 0.625, 1.5, 0.625);
        assertArrayEquals(new double[]{0, 0, 0, 0.625, 1, 0.625}, corner.sight, 0.0);
        BlockKind pane = kind("glass_pane", 0, 0, 0, 0.4375, 0.5, 1, 0.5625);
        assertArrayEquals(new double[]{0, 0, 0.4375, 0.5625, 1, 0.5625}, pane.sight, 0.0);
        BlockKind wall = kind("cobblestone_wall", 0, 0, 0, 0.3125, 1, 1.5, 0.6875);
        assertArrayEquals(new double[]{0, 0, 0.3125, 1, 0.8125, 0.6875}, wall.sight, 0.0);
    }

    @Test
    public void blocksWhoseLookBoxIsLargerThanTheirCollision() {
        assertArrayEquals(CUBE, kind("soul_sand", 0, 0, 0, 0, 1, 0.875, 1).sight, 0.0);
        assertArrayEquals(CUBE, kind("cactus", 0, 0.0625, 0, 0.0625, 0.9375, 0.9375, 0.9375).sight, 0.0);
        assertArrayEquals(new double[]{0, 0, 0, 1, 0.25, 1}, kind("snow_layer", 1, 0, 0, 0, 1, 0.125, 1).sight, 0.0);
    }
}

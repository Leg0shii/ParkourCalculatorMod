package de.legoshi.parkourcalc.core.route.model;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class PressedBlocksTest {

    private static final double[] CUBE = {0.0, 0.0, 0.0, 1.0, 1.0, 1.0};

    private final FastWorld world = new FastWorld(-8, -8, -8, 8, 8, 8);

    private static BlockKind kind(String name, int meta, double... boxes) {
        return BlockKind.of("minecraft:" + name, meta, 0.6F, boxes);
    }

    private void set(int x, int y, int z, String name, int meta) {
        boolean none = name.endsWith("button") || name.equals("lever");
        world.set(x, y, z, kind(name, meta, none ? new double[0] : name.endsWith("door") || name.endsWith("gate")
                ? PressedBlocks.box(kind(name, meta), false, (meta & 4) != 0) : CUBE));
    }

    private PressedBlocks at(int x, int y, int z) {
        List<PressedBlocks> found = PressedBlocks.findSwitches(world, new int[]{x, y, z}, new int[]{x, y, z});
        found.addAll(PressedBlocks.findByHand(world, new int[]{x, y, z}, new int[]{x, y, z}));
        assertEquals(1, found.size());
        return found.get(0);
    }

    private void hatch(int x, int y, int z, int meta) {
        int[][] behind = {{0, 1}, {0, -1}, {1, 0}, {-1, 0}};
        set(x, y, z, "iron_trapdoor", meta);
        set(x + behind[meta & 3][0], y, z + behind[meta & 3][1], "stone", 0);
    }

    private FastWorld[] forever() {
        FastWorld[] out = new FastWorld[60];
        Arrays.fill(out, world);
        return out;
    }

    @Test
    public void openTrapdoorBoxesOfTheGame() {
        double far = 0.8125;
        double[][] open = {{0, 0, far, 1, 1, 1}, {0, 0, 0, 1, 1, 0.1875}, {far, 0, 0, 1, 1, 1}, {0, 0, 0, 0.1875, 1, 1}};
        for (int meta = 0; meta < 16; meta++) {
            BlockKind k = kind("iron_trapdoor", meta);
            assertArrayEquals(open[meta & 3], PressedBlocks.box(k, false, true), 0.0);
            assertArrayEquals(meta >= 8 ? new double[]{0, far, 0, 1, 1, 1} : new double[]{0, 0, 0, 1, 0.1875, 1}, PressedBlocks.box(k, false, false), 0.0);
        }
        assertEquals("minecraft:trapdoor[facing=north,half=top,open=false]", PressedBlocks.spec(kind("trapdoor", 8), false));
        assertEquals("minecraft:trapdoor[facing=south,half=bottom,open=true]", PressedBlocks.spec(kind("trapdoor", 1), true));
        assertEquals("minecraft:trapdoor[facing=east,half=bottom,open=true]", PressedBlocks.spec(kind("trapdoor", 3), true));
    }

    @Test
    public void doorAndGateBoxesOfTheGame() {
        double far = 0.8125;
        double[] west = {0, 0, 0, 0.1875, 1, 1};
        double[] north = {0, 0, 0, 1, 1, 0.1875};
        double[] east = {far, 0, 0, 1, 1, 1};
        double[] south = {0, 0, far, 1, 1, 1};
        double[][] shut = {west, north, east, south};
        double[][] open = {north, east, south, west};
        double[][] hinged = {south, west, north, east};
        for (int meta = 0; meta < 4; meta++) {
            assertArrayEquals(shut[meta], PressedBlocks.box(kind("wooden_door", meta), false, false), 0.0);
            assertArrayEquals(shut[meta], PressedBlocks.box(kind("wooden_door", meta), true, false), 0.0);
            assertArrayEquals(open[meta], PressedBlocks.box(kind("wooden_door", meta), false, true), 0.0);
            assertArrayEquals(hinged[meta], PressedBlocks.box(kind("wooden_door", meta), true, true), 0.0);
        }
        assertArrayEquals(new double[]{0, 0, 0.375, 1, 1.5, 0.625}, PressedBlocks.box(kind("fence_gate", 2), false, false), 0.0);
        assertArrayEquals(new double[]{0.375, 0, 0, 0.625, 1.5, 1}, PressedBlocks.box(kind("fence_gate", 1), false, false), 0.0);
        assertEquals(0, PressedBlocks.box(kind("fence_gate", 1), false, true).length);
        assertEquals("minecraft:wooden_door[facing=east,half=lower,open=true]", PressedBlocks.spec(kind("wooden_door", 0), true));
        assertEquals("minecraft:fence_gate[facing=west,open=true]", PressedBlocks.spec(kind("fence_gate", 1), true));
    }

    @Test
    public void aLeverNamesItsWallAndItsState() {
        String[] facing = {"down_x", "east", "west", "south", "north", "up_z", "up_x", "down_z"};
        for (int meta = 0; meta < 16; meta++) {
            String spec = PressedBlocks.leverSpec(kind("lever", meta), meta >= 8);
            assertEquals("minecraft:lever[facing=" + facing[meta & 7] + ",powered=" + (meta >= 8) + "]", spec);
            assertTrue(PressedBlocks.isLever(spec));
        }
        assertFalse(PressedBlocks.isLever("minecraft:iron_trapdoor[open=true]"));
    }

    @Test
    public void aWoodenDoorIsClickedAtEitherHalf() {
        set(0, 0, 0, "wooden_door", 0);
        set(0, 1, 0, "wooden_door", 8);
        for (int y = 0; y < 2; y++) {
            PressedBlocks hand = at(0, y, 0);
            assertArrayEquals(new int[]{0, 0, 0}, hand.hatches.get(0));
            assertArrayEquals(new double[]{0, 0, 0, 1, 1, 0.1875}, hand.opened(world).at(0, 1, 0).boxes, 0.0);
        }
    }

}

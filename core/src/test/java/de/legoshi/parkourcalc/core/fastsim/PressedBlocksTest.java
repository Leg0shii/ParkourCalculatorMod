package de.legoshi.parkourcalc.core.fastsim;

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

    private List<PressedBlocks> buttons() {
        return PressedBlocks.find(world, new int[]{-8, -8, -8}, new int[]{8, 8, 8});
    }

    private PressedBlocks at(int x, int y, int z) {
        List<PressedBlocks> found = PressedBlocks.findAll(world, new int[]{x, y, z}, new int[]{x, y, z});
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
    public void everyButtonSidePowersTheBlockItHangsOn() {
        int[][] wall = {{0, 1, 0}, {-1, 0, 0}, {1, 0, 0}, {0, 0, -1}, {0, 0, 1}, {0, -1, 0}};
        for (int meta = 0; meta < 6; meta++) {
            for (int other = 0; other < 6; other++) {
                FastWorld fresh = new FastWorld(-8, -8, -8, 8, 8, 8);
                fresh.set(0, 0, 0, kind("stone_button", meta));
                fresh.set(wall[meta][0], wall[meta][1], wall[meta][2], kind("stone", 0, CUBE));
                int[] hatch = {2 * wall[other][0], 2 * wall[other][1], 2 * wall[other][2]};
                fresh.set(hatch[0], hatch[1], hatch[2] + 1, kind("stone", 0, CUBE));
                fresh.set(hatch[0], hatch[1], hatch[2], kind("iron_trapdoor", 0, 0, 0, 0, 1, 0.1875, 1));
                int found = PressedBlocks.find(fresh, new int[]{0, 0, 0}, new int[]{0, 0, 0}).size();
                assertEquals("button " + meta + " trapdoor behind side " + other, meta == other ? 1 : 0, found);
            }
        }
    }

    @Test
    public void onlyNormalCubesPassThePowerOn() {
        for (String wall : new String[]{"stone", "soul_sand", "slime", "end_portal_frame", "glass", "redstone_block", "tnt", "leaves"}) {
            set(0, 0, 0, "stone_button", 1);
            set(-1, 0, 0, wall, 0);
            hatch(-2, 0, 0, 0);
            boolean passes = Arrays.asList("stone", "soul_sand", "slime", "end_portal_frame").contains(wall);
            assertEquals(wall, passes ? 1 : 0, buttons().size());
        }
    }

    @Test
    public void aButtonOnATopSlabPowersOnlyItsOwnNeighbours() {
        set(0, 0, 0, "stone_button", 5);
        world.set(0, -1, 0, kind("stone_slab", 8, 0, 0.5, 0, 1, 1, 1));
        hatch(0, -2, 0, 0);
        assertTrue(buttons().isEmpty());
        hatch(1, 0, 0, 0);
        assertEquals(1, buttons().size());
        assertEquals(1, buttons().get(0).hatches.size());
        assertArrayEquals(new int[]{1, 0, 0}, buttons().get(0).hatches.get(0));
    }

    @Test
    public void aButtonThatWouldBreakATrapdoorIsLeftOut() {
        set(0, 0, 0, "stone_button", 1);
        set(-1, 0, 0, "stone", 0);
        hatch(0, 0, 1, 1);
        set(0, 0, 0, "stone_button", 2);
        set(1, 0, 0, "stone", 0);
        set(0, 0, 1, "iron_trapdoor", 0);
        set(0, 0, 2, "stone", 0);
        assertEquals(1, buttons().size());
        set(0, 0, 2, "glass", 0);
        assertTrue(buttons().isEmpty());
        set(0, 0, 2, "glowstone", 0);
        assertEquals(1, buttons().size());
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
    public void aButtonOpensBothHalvesOfADoorAndAGate() {
        set(0, 0, 0, "wooden_button", 5);
        set(0, -1, 0, "stone", 0);
        set(1, -2, 0, "stone", 0);
        set(1, -1, 0, "iron_door", 0);
        set(1, 0, 0, "iron_door", 9);
        set(-1, 0, 0, "fence_gate", 0);
        PressedBlocks press = buttons().get(0);
        assertEquals(PressedBlocks.WOODEN_TICKS, press.ticks);
        assertEquals(2, press.hatches.size());
        FastWorld open = press.opened(world);
        assertEquals(4, open.at(1, -1, 0).meta);
        assertEquals(9, open.at(1, 0, 0).meta);
        assertArrayEquals(new double[]{0, 0, 0.8125, 1, 1, 1}, open.at(1, -1, 0).boxes, 0.0);
        assertArrayEquals(new double[]{0, 0, 0.8125, 1, 1, 1}, open.at(1, 0, 0).boxes, 0.0);
        assertEquals(0, open.at(-1, 0, 0).boxes.length);
    }

    @Test
    public void theLiveGameShowsTheTrapdoorOneTickAfterTheClick() {
        set(0, 0, 0, "stone_button", 1);
        set(-1, 0, 0, "stone", 0);
        hatch(-2, 0, 0, 0);
        PressedBlocks press = buttons().get(0);
        FastWorld[] rows = press.timeline(forever(), 5);
        FastWorld[] live = press.live(forever(), 5);
        assertNotSame(world, rows[5]);
        assertSame(world, live[5]);
        assertNotSame(world, live[6]);
        assertNotSame(world, live[24]);
        assertSame(world, live[25]);
        assertSame(world, rows[25]);
    }

    @Test
    public void aTrapdoorThatStoodOpenShutsWhenTheButtonComesBack() {
        set(0, 0, 0, "stone_button", 1);
        set(-1, 0, 0, "stone", 0);
        hatch(-2, 0, 0, 0);
        hatch(0, 0, 1, 4);
        PressedBlocks press = buttons().get(0);
        assertEquals(1, press.hatches.size());
        FastWorld[] rows = press.timeline(forever(), 5);
        assertEquals(4, rows[24].at(0, 0, 1).meta);
        assertEquals(0, rows[25].at(0, 0, 1).meta);
        assertEquals(0, rows[59].at(0, 0, 1).meta);
        assertEquals(0, rows[59].at(-2, 0, 0).meta);
    }

    @Test
    public void aLeverStaysOnAndTurnsOffAgain() {
        set(0, 0, 0, "lever", 7);
        set(0, 1, 0, "stone", 0);
        hatch(0, 2, 0, 0);
        assertTrue(buttons().isEmpty());
        PressedBlocks on = at(0, 0, 0);
        assertEquals(PressedBlocks.FOREVER, on.ticks);
        assertTrue(on.stays() && on.opens());
        assertEquals(1, PressedBlocks.findSwitches(world, new int[]{0, 0, 0}, new int[]{0, 0, 0}).size());
        assertEquals(4, on.timeline(forever(), 5)[59].at(0, 2, 0).meta);
        set(0, 0, 0, "lever", 15);
        set(0, 2, 0, "iron_trapdoor", 4);
        PressedBlocks off = at(0, 0, 0);
        assertFalse(off.opens());
        assertEquals(0, off.timeline(forever(), 5)[59].at(0, 2, 0).meta);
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
    public void aWoodenTrapdoorIsClickedByHandAndMovesAtOnce() {
        set(0, 0, 0, "trapdoor", 12);
        set(2, 0, 0, "iron_trapdoor", 0);
        assertTrue(buttons().isEmpty());
        assertTrue(PressedBlocks.findAll(world, new int[]{2, 0, 0}, new int[]{2, 0, 0}).isEmpty());
        PressedBlocks hand = at(0, 0, 0);
        assertEquals(0, hand.delay);
        assertSame(world, hand.live(forever(), 5)[4]);
        assertEquals(8, hand.live(forever(), 5)[5].at(0, 0, 0).meta);
        assertEquals(8, hand.live(forever(), 5)[59].at(0, 0, 0).meta);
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

    @Test
    public void aHatchHeldOpenAtTheStartMayMoveInAnyTickOfTheExactSearch() {
        set(0, 0, 0, "stone_button", 1 | 8);
        set(-1, 0, 0, "stone", 0);
        hatch(-2, 0, 0, 4);
        FastPlayer start = new FastPlayer();
        start.posX = -1.5;
        start.posY = 1.0;
        start.posZ = 0.5;
        ProofSearch.Goal goal = new ProofSearch.Goal(-3.0, -2.0, 0.0, 1.0, 1.0, 1.0e-6);
        assertTrue(buttons().isEmpty());
        assertEquals("1 -2,0,0", ExactWorldsPresses.modes(null, world, start, goal, 10).hands());
        set(0, 0, 0, "stone_button", 1);
        assertNull(ExactWorldsPresses.modes(null, world, start, goal, 10));
    }
}

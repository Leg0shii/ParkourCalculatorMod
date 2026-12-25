package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class RouteWorldTest {

    private static final String[] BLOCKS = {"minecraft:air", "minecraft:stone", "minecraft:fence", "minecraft:trapdoor[open=false]", "minecraft:trapdoor[open=true]"};
    private static final int[] BOX = {-12, -10, -12, 32, 20, 12};
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}};

    private final FastWorld floor = ArrayWorldAccess.floor(30);
    private long read;

    private final class Blocks extends ArrayWorldAccess {
        Blocks() {
            super(floor, new FastSimulator(Movement189.on(floor)));
        }

        @Override
        public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
            read += (x1 - x0 + 1L) * (y1 - y0 + 1L) * (z1 - z0 + 1L);
            FastWorld wide = super.snapshotFastWorld(x0 - 1, y0 - 1, z0 - 1, x1 + 1, y1 + 1, z1 + 1, patches);
            for (BlockPatch p : patches) wide.set(p.x, p.y, p.z, kind(p.block));
            FastWorld out = new FastWorld(x0, y0, z0, x1, y1, z1);
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    for (int x = x0; x <= x1; x++) out.set(x, y, z, joined(wide, x, y, z));
                }
            }
            return out;
        }
    }

    private static BlockKind kind(String block) {
        switch (Arrays.asList(BLOCKS).indexOf(block)) {
            case 0:
                return BlockKind.EMPTY;
            case 1:
                return BlockKind.of(block, 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
            case 2:
                return BlockKind.of(block, 0, 0.6F, new double[]{0.375, 0, 0.375, 0.625, 1.5, 0.625});
            case 3:
                return BlockKind.of("minecraft:trapdoor", 0, 0.6F, new double[]{0, 0, 0, 1, 0.1875, 1});
            default:
                return BlockKind.of("minecraft:trapdoor", 4, 0.6F, new double[]{0, 0, 0.8125, 1, 1, 1});
        }
    }

    private static BlockKind joined(FastWorld world, int x, int y, int z) {
        BlockKind own = world.at(x, y, z);
        if (!own.id.equals("minecraft:fence")) return own;
        int sides = 0;
        for (int i = 0; i < SIDES.length; i++) {
            if (world.at(x + SIDES[i][0], y + SIDES[i][1], z + SIDES[i][2]) != BlockKind.EMPTY) sides |= 1 << i;
        }
        return BlockKind.of(own.id, sides, 0.6F, new double[]{0.375, 0, 0.375, 0.625 + sides * 0.01, 1.5, 0.625});
    }

    private void readsLikeAWholeCopyPerTick(List<BlockOverride> rows, int first, int ticks) {
        BlockOverrides overrides = new BlockOverrides();
        overrides.replaceAll(rows);
        Blocks blocks = new Blocks();
        FastWorld[] timeline = RouteWorld.read(blocks, BOX, rows, first, ticks).timeline();
        for (int tick = 0; tick <= ticks; tick++) {
            FastWorld whole = blocks.snapshotFastWorld(BOX[0], BOX[1], BOX[2], BOX[3], BOX[4], BOX[5], overrides.patchesAtRow(first + tick));
            FastWorld seen = timeline[Math.min(tick, timeline.length - 1)];
            for (int y = BOX[1]; y <= BOX[4]; y++) {
                for (int z = BOX[2]; z <= BOX[5]; z++) {
                    for (int x = BOX[0]; x <= BOX[3]; x++) {
                        assertEquals("tick " + tick + ": " + x + " " + y + " " + z, whole.at(x, y, z), seen.at(x, y, z));
                    }
                }
            }
        }
    }

    @Test
    public void neighbouringBlocksThatSwitchBackReadLikeAWholeCopyPerTick() {
        for (int seed = 0; seed < 30; seed++) {
            Random random = new Random(seed);
            List<BlockOverride> rows = new ArrayList<BlockOverride>();
            for (int i = 0; i < 40; i++) {
                int from = 1 + random.nextInt(70);
                int to = random.nextInt(6) == 0 ? BlockOverride.NO_END : from + random.nextInt(20);
                int x = random.nextInt(4) + (random.nextInt(5) == 0 ? 30 : 0);
                rows.add(new BlockOverride(from, to, x, random.nextInt(4) - 2, random.nextInt(4), BLOCKS[random.nextInt(BLOCKS.length)], BLOCKS[random.nextInt(BLOCKS.length)]));
            }
            readsLikeAWholeCopyPerTick(rows, random.nextInt(30), 60);
        }
    }

    @Test
    public void blocksFarApartAreReadOnlyWhereTheyChange() {
        List<BlockOverride> rows = new ArrayList<BlockOverride>();
        for (int i = 0; i < 40; i++) {
            rows.add(new BlockOverride(5 + 3 * i, 9 + 3 * i, i % 2 == 0 ? -11 : 31, 15 * (i % 2), i % 2 == 0 ? -11 : 11, BLOCKS[1 + i % 4], BLOCKS[0]));
        }
        RouteWorld.read(new Blocks(), BOX, rows, 0, 150).timeline();
        long whole = (BOX[3] - BOX[0] + 1L) * (BOX[4] - BOX[1] + 1L) * (BOX[5] - BOX[2] + 1L);
        assertTrue(read + " of " + whole, read < whole + 10_000L);
        readsLikeAWholeCopyPerTick(rows, 0, 150);
    }

    @Test
    public void changesOutsideTheAreaLeaveOneWorld() {
        RouteWorld world = RouteWorld.read(new Blocks(), BOX, Arrays.asList(new BlockOverride(5, 20, 900, 3, 900, BLOCKS[1], BLOCKS[0])), 0, 60);
        assertEquals(1, world.timeline().length);
        assertSame(world.base, world.timeline()[0]);
    }
}

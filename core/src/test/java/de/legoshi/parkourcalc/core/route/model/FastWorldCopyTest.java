package de.legoshi.parkourcalc.core.route.model;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;

public class FastWorldCopyTest {

    private static final BlockKind[] KINDS = {
            BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1}),
            BlockKind.of("minecraft:ice", 0, 0.98F, new double[]{0, 0, 0, 1, 1, 1}),
            BlockKind.of("minecraft:slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1})
    };

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-24, 0, -24, 24, 6, 24);
        for (int x = -24; x <= 24; x++) {
            for (int z = -24; z <= 24; z++) world.set(x, 0, z, KINDS[0]);
        }
        return world;
    }

    @Test
    public void aChangeStaysInTheWorldItWasMadeIn() {
        Random random = new Random(11L);
        FastWorld[] worlds = {floor(), null, null, null};
        BlockKind[][][][] known = new BlockKind[worlds.length][][][];
        known[0] = all(worlds[0]);
        for (int i = 1; i < worlds.length; i++) {
            worlds[i] = worlds[random.nextInt(i)].copy();
            known[i] = all(worlds[i]);
        }
        for (int round = 0; round < 4000; round++) {
            int at = random.nextInt(worlds.length);
            int x = random.nextInt(12);
            int y = random.nextInt(7);
            int z = random.nextInt(12);
            BlockKind kind = KINDS[random.nextInt(KINDS.length)];
            worlds[at].set(x, y, z, kind);
            known[at][x][y][z] = kind;
            if (round % 500 == 499) {
                int from = random.nextInt(worlds.length);
                int to = random.nextInt(worlds.length);
                worlds[to] = worlds[from].copy();
                known[to] = all(worlds[from]);
            }
        }
        for (int i = 0; i < worlds.length; i++) {
            for (int x = 0; x < 12; x++) {
                for (int y = 0; y < 7; y++) {
                    for (int z = 0; z < 12; z++) {
                        assertEquals(known[i][x][y][z], worlds[i].at(x, y, z));
                    }
                }
            }
        }
    }

    private static BlockKind[][][] all(FastWorld world) {
        BlockKind[][][] out = new BlockKind[12][7][12];
        for (int x = 0; x < 12; x++) {
            for (int y = 0; y < 7; y++) {
                for (int z = 0; z < 12; z++) {
                    out[x][y][z] = world.at(x, y, z);
                }
            }
        }
        return out;
    }
}

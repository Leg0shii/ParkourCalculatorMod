package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastWorld;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

final class PlanGrip {

    static final float PLAIN = 0.6F;
    static final float SLIME = 0.8F;
    private static final double FELT_BELOW = 0.2F;
    private static final int REACH = 4;
    private static final double SAME_HEIGHT = 1.0e-6;

    static int cell(double height) {
        return WindowScene.floor(height + SAME_HEIGHT) - 1;
    }

    static float under(FastWorld world, int x, double height, int z) {
        return world.at(x, cell(height), z).slipperiness;
    }

    static boolean springs(double height, float slip) {
        return slip == SLIME && WindowScene.floor(height - FELT_BELOW) == cell(height);
    }

    static boolean springsAt(FastWorld world, int x, double height, int z) {
        return springs(height, under(world, x, height, z));
    }

    static BlockKind still(BlockKind kind, float slip) {
        return kind.has(BlockKind.SLIME) && slip != SLIME ? new BlockKind(kind.id, kind.meta, kind.flags & ~BlockKind.SLIME, slip, kind.boxes) : kind;
    }

    static Set<Float> around(FastWorld world, int x, int y, double height, int z) {
        Set<Float> out = new TreeSet<Float>();
        out.add(under(world, x, height, z));
        for (int bx = x - 1; bx <= x + 1; bx++) {
            for (int bz = z - 1; bz <= z + 1; bz++) {
                if (!tops(world.at(bx, y, bz), height - y)) {
                    out.add(under(world, bx, height, bz));
                }
            }
        }
        return out;
    }

    static boolean mixed(FastWorld world, int cell, int[] low, int[] high, int border) {
        for (int x = low[0] - border; x <= high[0] + border; x++) {
            for (int z = low[2] - border; z <= high[2] + border; z++) {
                if (world.at(x, cell, z).slipperiness != PLAIN) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean tops(BlockKind kind, double height) {
        RunGroup.check();
        for (int q = 0; q < kind.boxCount; q++) {
            if (Math.abs(kind.boxes[q * 6 + 4] - height) < SAME_HEIGHT) {
                return true;
            }
        }
        return false;
    }

    static List<double[]> foreign(FastWorld world, double x, double height, double z, float grip) {
        List<double[]> out = new ArrayList<double[]>();
        boolean plain = grip == PLAIN;
        for (int bz = WindowScene.floor(z) - REACH; bz <= WindowScene.floor(z) + REACH; bz++) {
            double[] row = null;
            for (int bx = WindowScene.floor(x) - REACH; bx <= WindowScene.floor(x) + REACH; bx++) {
                float here = under(world, bx, height, bz);
                plain &= here == PLAIN;
                if (here == grip) {
                    row = null;
                } else if (row == null) {
                    row = new double[]{bx, bx + 1.0, bz, bz + 1.0};
                    out.add(row);
                } else {
                    row[1] = bx + 1.0;
                }
            }
        }
        return plain ? null : out;
    }

    private PlanGrip() {
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.List;

final class PlanGrip {

    static final float PLAIN = 0.6F;
    private static final int REACH = 4;
    private static final double SAME_HEIGHT = 1.0e-6;

    static int cell(double height) {
        return WindowScene.floor(height + SAME_HEIGHT) - 1;
    }

    static float under(FastWorld world, int x, double height, int z) {
        return world.at(x, cell(height), z).slipperiness;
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

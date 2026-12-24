package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class PlanWebs {

    private static final int REACH = 2;
    private static final double INSET = 0.001;
    private static final double WADES = 0.4000000059604645;

    static List<double[]> around(FastWorld world, FastPlayer p, boolean dry) {
        int near = near(world, p, 0.0);
        if ((near & (BlockKind.WEB | BlockKind.WATER)) == 0) {
            return Collections.emptyList();
        }
        List<double[]> out = p.onGround ? Collections.<double[]>emptyList() : around(world, p, BlockKind.WEB, 0.0);
        if (!dry) {
            return out;
        }
        List<double[]> water = around(world, p, BlockKind.WATER, WADES);
        if (out.isEmpty()) {
            return water;
        }
        out.addAll(water);
        return out;
    }

    private static int near(FastWorld world, FastPlayer p, double clear) {
        int x = WindowScene.floor(p.posX);
        int z = WindowScene.floor(p.posZ);
        return world.near(x - REACH, WindowScene.floor(p.posY + clear + INSET), z - REACH,
                x + REACH, WindowScene.floor(p.posY + WindowScene.BODY - clear - INSET), z + REACH);
    }

    private static List<double[]> around(FastWorld world, FastPlayer p, int medium, double clear) {
        int x = WindowScene.floor(p.posX);
        int z = WindowScene.floor(p.posZ);
        int low = WindowScene.floor(p.posY + clear + INSET);
        int high = WindowScene.floor(p.posY + WindowScene.BODY - clear - INSET);
        if ((near(world, p, clear) & medium) == 0) {
            return Collections.emptyList();
        }
        List<double[]> out = new ArrayList<double[]>();
        double body = WindowScene.HALF_WIDTH - INSET;
        for (int bx = x - REACH; bx <= x + REACH; bx++) {
            for (int bz = z - REACH; bz <= z + REACH; bz++) {
                boolean fills = false;
                for (int by = low; by <= high; by++) {
                    fills |= world.at(bx, by, bz).has(medium);
                }
                if (fills) {
                    out.add(new double[]{bx - body, bx + 1.0 + body, bz - body, bz + 1.0 + body});
                }
            }
        }
        return out;
    }

    private PlanWebs() {
    }
}

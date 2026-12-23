package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.List;

final class PlanMovesPast {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.pastRungs"));
    private static final int REACH = 2;

    private PlanMovesPast() {
    }

    static boolean stays(WindowContact contact, int tick) {
        return ON && contact != null && contact.rung != null && contact.brushes(tick);
    }

    static List<double[]> rungs(FastWorld world, FastPlayer p, WindowContact contact, int tick, List<double[]> known) {
        if (!ON || p.onGround || p.motionY >= -PlanReach.SLIDE || contact.ladder != null || contact.climbedTo || contact.endsAtGrab || contact.brushes(tick) || contact.sneaks(tick)
                || p.posY - PlanReach.SLIDE <= contact.height) {
            return known;
        }
        int x = WindowScene.floor(p.posX);
        int y = WindowScene.floor(p.posY);
        int z = WindowScene.floor(p.posZ);
        if ((world.near(x - REACH, y, z - REACH, x + REACH, y, z + REACH) & BlockKind.LADDER) == 0) {
            return known;
        }
        List<double[]> out = known.isEmpty() ? new ArrayList<double[]>() : known;
        for (int bx = x - REACH; bx <= x + REACH; bx++) {
            for (int bz = z - REACH; bz <= z + REACH; bz++) {
                if (world.at(bx, y, bz).has(BlockKind.LADDER)) {
                    out.add(new double[]{bx, bx + 1.0, bz, bz + 1.0});
                }
            }
        }
        return out;
    }
}

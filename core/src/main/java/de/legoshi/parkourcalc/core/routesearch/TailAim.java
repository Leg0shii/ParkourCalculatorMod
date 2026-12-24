package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;

public final class TailAim {

    private static final double AIM_INSET = 0.03;
    private static final double INSET_SHARE = 0.25;
    private static final int LADDER_BELOW = 4;

    public static final class Tail {

    }

    private static final class Box {
        final double x0;
        final double x1;
        final double z0;
        final double z1;
        final double y;

        Box(double x0, double x1, double z0, double z1, double y) {
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
            this.y = y;
            Math.min(AIM_INSET, (x1 - x0) * INSET_SHARE);
            Math.min(AIM_INSET, (z1 - z0) * INSET_SHARE);
        }

    }

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final Box goal;



    public TailAim(FastWorld world, FastWorld[] timeline, AABB region) {
        this.world = world;
        this.timeline = timeline;
        Movement189.on(world);
        this.goal = new Box(region.min.x, region.max.x, region.min.z, region.max.z, region.min.y);
        boxes();
    }

    private Box[] boxes() {
        List<Box> out = new ArrayList<Box>();
        out.add(goal);
        FastWorld w = worldAt(0);
        for (int x = (int) Math.floor(goal.x0 - 1.0); x <= (int) Math.floor(goal.x1 + 1.0); x++) {
            for (int z = (int) Math.floor(goal.z0 - 1.0); z <= (int) Math.floor(goal.z1 + 1.0); z++) {
                for (int y = (int) Math.floor(goal.y) - LADDER_BELOW; y <= (int) Math.floor(goal.y); y++) {
                    if (w.at(x, y, z).has(BlockKind.LADDER)) {
                        out.add(new Box(x + 0.02, x + 0.98, z + 0.02, z + 0.98, y + 0.01));
                    }
                }
            }
        }
        return out.toArray(new Box[0]);
    }

    private FastWorld worldAt(int tick) {
        return timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

}

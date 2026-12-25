package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class RouteWorld {

    private static final int MARGIN = 24;
    private static final int ABOVE = 16;
    private static final int BELOW = 24;
    private static final long MOST_CELLS = 32_000_000L;
    private static final int MOST_SIDE = 1024;

    static final AABB EVERYWHERE = new AABB(new Vec3dCore(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY),
            new Vec3dCore(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY));

    final FastWorld base;
    final List<FastWorld> changes = new ArrayList<FastWorld>();
    int[] changeAt = {};

    RouteWorld(FastWorld base) {
        this.base = base;
    }

    static RouteWorld read(MinecraftAccess mc, int[] box, List<BlockOverride> blocks, int first, int ticks) {
        BlockOverrides overrides = new BlockOverrides();
        overrides.replaceAll(blocks);
        List<List<BlockPatch>> lists = new ArrayList<List<BlockPatch>>();
        int[] at = new int[ticks + 1];
        for (int i = 0; i <= ticks; i++) {
            List<BlockPatch> now = overrides.patchesAtRow(first + i);
            at[i] = i > 0 && now.isEmpty() ? at[i - 1] : lists.indexOf(now);
            if (at[i] >= 0) continue;
            at[i] = lists.size();
            lists.add(now);
        }
        RouteWorld world = new RouteWorld(read(mc, box, lists.get(0)));
        int[] near = around(lists, world.base);
        if (lists.size() < 2 || near == null) return world;
        world.changeAt = at;
        for (List<BlockPatch> list : lists) world.changes.add(read(mc, near, list));
        return world;
    }

    private static FastWorld read(MinecraftAccess mc, int[] box, List<BlockPatch> patches) {
        FastWorld world = mc.runOnServerThread(() -> mc.snapshotFastWorld(box[0], box[1], box[2], box[3], box[4], box[5], patches));
        if (world == null) throw new IllegalStateException("the blocks can not be read");
        return world;
    }

    private static int[] around(List<List<BlockPatch>> lists, FastWorld world) {
        int[] box = null;
        for (List<BlockPatch> list : lists) {
            for (BlockPatch p : list) {
                if (!world.contains(p.x, p.y, p.z)) continue;
                int[] own = {p.x - 1, p.y - 1, p.z - 1, p.x + 1, p.y + 1, p.z + 1};
                if (box == null) box = own;
                for (int i = 0; i < 3; i++) {
                    box[i] = Math.min(box[i], own[i]);
                    box[i + 3] = Math.max(box[i + 3], own[i + 3]);
                }
            }
        }
        return box;
    }

    FastWorld[] timeline() {
        if (changes.isEmpty()) return new FastWorld[]{base};
        FastWorld[] merged = new FastWorld[changes.size()];
        FastWorld[] out = new FastWorld[changeAt.length];
        for (int i = 0; i < out.length; i++) {
            int at = changeAt[i];
            if (merged[at] == null) merged[at] = merge(changes.get(at));
            out[i] = merged[at];
        }
        return out;
    }

    private FastWorld merge(FastWorld change) {
        FastWorld out = base.copy();
        for (int y = change.minY(); y <= change.maxY(); y++) {
            for (int z = change.minZ(); z <= change.maxZ(); z++) {
                for (int x = change.minX(); x <= change.maxX(); x++) out.set(x, y, z, change.at(x, y, z));
            }
        }
        return out;
    }

    static FastWorld[] stretched(FastWorld[] timeline, int ticks) {
        FastWorld[] out = Arrays.copyOf(timeline, ticks + 1);
        for (int i = timeline.length; i <= ticks; i++) out[i] = timeline[timeline.length - 1];
        return out;
    }

    static int[] box(List<Vec3dCore> places, AABB goal) {
        double[] lo = {finite(goal.min.x), finite(goal.min.y), finite(goal.min.z)};
        double[] hi = {finite(goal.max.x), finite(goal.max.y), finite(goal.max.z)};
        double[] from = new double[3];
        double[] to = new double[3];
        double cells = 1.0;
        for (int a = 0; a < 3; a++) {
            double first = Double.isNaN(lo[a]) ? hi[a] : lo[a];
            double last = Double.isNaN(hi[a]) ? lo[a] : hi[a];
            for (Vec3dCore p : places) {
                double at = a == 0 ? p.x : a == 1 ? p.y : p.z;
                first = Double.isNaN(first) ? at : Math.min(first, at);
                last = Double.isNaN(last) ? at : Math.max(last, at);
            }
            from[a] = Math.floor(first) - (a == 1 ? BELOW : MARGIN);
            to[a] = Math.floor(last) + (a == 1 ? ABOVE : MARGIN);
            if (!(to[a] - from[a] < MOST_SIDE)) return null;
            cells *= to[a] - from[a] + 1.0;
        }
        if (cells > MOST_CELLS) return null;
        return new int[]{(int) from[0], (int) from[1], (int) from[2], (int) to[0], (int) to[1], (int) to[2]};
    }

    private static double finite(double v) {
        return Double.isInfinite(v) ? Double.NaN : v;
    }
}

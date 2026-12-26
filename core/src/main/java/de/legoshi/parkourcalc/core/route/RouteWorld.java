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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class RouteWorld {

    private static final int MARGIN = 24;
    private static final int ABOVE = 16;
    private static final int BELOW = 24;
    private static final long MOST_CELLS = 32_000_000L;
    private static final int MOST_SIDE = 1024;

    static final AABB EVERYWHERE = new AABB(new Vec3dCore(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY),
            new Vec3dCore(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY));

    final FastWorld base;
    final List<List<FastWorld>> changes = new ArrayList<List<FastWorld>>();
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
        if (lists.size() < 2) return world;
        world.changeAt = at;
        world.changes.addAll(mc.runOnServerThread(() -> changes(mc, lists, world.base)));
        return world;
    }

    private static FastWorld read(MinecraftAccess mc, int[] box, List<BlockPatch> patches) {
        return mc.runOnServerThread(() -> snapshot(mc, box, patches));
    }

    private static FastWorld snapshot(MinecraftAccess mc, int[] box, List<BlockPatch> patches) {
        FastWorld world = mc.snapshotFastWorld(box[0], box[1], box[2], box[3], box[4], box[5], patches);
        if (world == null) throw new IllegalStateException("the blocks can not be read");
        return world;
    }

    private static List<List<FastWorld>> changes(MinecraftAccess mc, List<List<BlockPatch>> lists, FastWorld world) {
        List<List<FastWorld>> out = new ArrayList<List<FastWorld>>();
        for (int i = 0; i < lists.size(); i++) {
            List<BlockPatch> now = lists.get(i);
            Set<BlockPatch> changed = new LinkedHashSet<BlockPatch>(lists.get(Math.max(0, i - 1)));
            for (BlockPatch p : now) {
                if (!changed.remove(p)) changed.add(p);
            }
            List<FastWorld> near = new ArrayList<FastWorld>();
            for (BlockPatch p : changed) {
                if (world.contains(p.x, p.y, p.z)) near.add(snapshot(mc, new int[]{p.x - 1, p.y - 1, p.z - 1, p.x + 1, p.y + 1, p.z + 1}, now));
            }
            out.add(near);
        }
        return out;
    }

    FastWorld[] timeline() {
        if (changes.stream().allMatch(List::isEmpty)) return new FastWorld[]{base};
        List<FastWorld> merged = new ArrayList<FastWorld>();
        for (List<FastWorld> near : changes) {
            FastWorld before = merged.isEmpty() ? base : merged.get(merged.size() - 1);
            merged.add(near.isEmpty() ? before : merge(before, near));
        }
        FastWorld[] out = new FastWorld[changeAt.length];
        for (int i = 0; i < out.length; i++) out[i] = merged.get(changeAt[i]);
        return out;
    }

    private static FastWorld merge(FastWorld before, List<FastWorld> near) {
        FastWorld out = before.copy();
        for (FastWorld change : near) {
            for (int y = change.minY(); y <= change.maxY(); y++) {
                for (int z = change.minZ(); z <= change.maxZ(); z++) {
                    for (int x = change.minX(); x <= change.maxX(); x++) out.set(x, y, z, change.at(x, y, z));
                }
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

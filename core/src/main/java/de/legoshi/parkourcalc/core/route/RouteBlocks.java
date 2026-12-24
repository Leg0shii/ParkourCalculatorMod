package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.route.goal.RoutePatches;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class RouteBlocks {

    static final long UNKNOWN = 0L;
    private static final int SIDE = 16;
    private static final int LAYERS = 4;

    private RouteBlocks() {
    }

    static int[] box(List<Vec3dCore> path, AABB goal) {
        double[] low = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] high = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (Vec3dCore at : path) {
            reach(low, high, 0, at.x);
            reach(low, high, 1, at.y);
            reach(low, high, 2, at.z);
        }
        reach(low, high, 0, goal.min.x);
        reach(low, high, 0, goal.max.x);
        reach(low, high, 1, goal.min.y);
        reach(low, high, 1, goal.max.y);
        reach(low, high, 2, goal.min.z);
        reach(low, high, 2, goal.max.z);
        int[] out = new int[6];
        for (int i = 0; i < 3; i++) {
            out[i] = (int) Math.floor(low[i]) - SIDE;
            out[i + 3] = (int) Math.floor(high[i]) + SIDE;
        }
        return out;
    }

    private static void reach(double[] low, double[] high, int axis, double at) {
        if (Double.isNaN(at) || Double.isInfinite(at)) return;
        low[axis] = Math.min(low[axis], at);
        high[axis] = Math.max(high[axis], at);
    }

    static long hash(MinecraftAccess mc, int[] box, RoutePatches patches, int first, int ticks, BooleanSupplier stopped) {
        if (first < 0) return UNKNOWN;
        List<BlockPatch> shown = patches.at(first);
        Map<BlockKind, Long> known = new IdentityHashMap<BlockKind, Long>();
        long h = 5L;
        for (int y = box[1]; y <= box[4]; y += LAYERS) {
            if (stopped.getAsBoolean()) return UNKNOWN;
            final int low = y;
            final int high = Math.min(box[4], y + LAYERS - 1);
            FastWorld w = mc.runOnServerThread(() -> mc.snapshotFastWorld(box[0], low, box[2], box[3], high, box[5], shown));
            if (w == null) return UNKNOWN;
            h = layers(h, w, known);
        }
        List<BlockPatch> last = Collections.emptyList();
        for (int t = 0; t <= ticks; t++) {
            List<BlockPatch> now = patches.at(first + t);
            if (now == last || now.equals(last)) continue;
            last = now;
            h = RouteKept.mixed(h, t);
            for (BlockPatch p : now) h = RouteKept.mixed(RouteKept.mixed(h, BlockPatch.posKey(p.x, p.y, p.z)), String.valueOf(p.block));
        }
        return h == UNKNOWN ? 1L : h;
    }

    static final class Shown {
        private final int[] box;
        private final List<BlockPatch> patches;
        private final long[] parts;

        Shown(List<BlockPatch> patches, FastWorld w) {
            box = new int[] {w.minX(), w.minY(), w.minZ(), w.maxX(), w.maxY(), w.maxZ()};
            this.patches = patches;
            parts = new long[Math.max(0, (w.maxY() - w.minY()) / LAYERS + 1)];
            Map<BlockKind, Long> known = new IdentityHashMap<BlockKind, Long>();
            for (int i = 0; i < parts.length; i++) {
                int low = w.minY() + i * LAYERS;
                parts[i] = layers(5L, w, low, Math.min(w.maxY(), low + LAYERS - 1), known);
            }
        }

        boolean stillThere(MinecraftAccess mc, BooleanSupplier stopped) {
            Map<BlockKind, Long> known = new IdentityHashMap<BlockKind, Long>();
            for (int i = 0; i < parts.length && !stopped.getAsBoolean(); i++) {
                int low = box[1] + i * LAYERS;
                int high = Math.min(box[4], low + LAYERS - 1);
                FastWorld w = mc.runOnServerThread(() -> mc.snapshotFastWorld(box[0], low, box[2], box[3], high, box[5], patches));
                if (w != null && layers(5L, w, w.minY(), w.maxY(), known) != parts[i]) return false;
            }
            return true;
        }
    }

    private static long layers(long h, FastWorld w, Map<BlockKind, Long> known) {
        return layers(h, w, w.minY(), w.maxY(), known);
    }

    private static long layers(long from, FastWorld w, int low, int high, Map<BlockKind, Long> known) {
        long h = RouteKept.mixed(from, w.rules().version);
        BlockKind now = null;
        int run = 0;
        for (int y = low; y <= high; y++) {
            for (int z = w.minZ(); z <= w.maxZ(); z++) {
                for (int x = w.minX(); x <= w.maxX(); x++) {
                    BlockKind k = w.at(x, y, z);
                    if (k == now) {
                        run++;
                        continue;
                    }
                    if (now != null) h = RouteKept.mixed(RouteKept.mixed(h, run), kind(now, known));
                    now = k;
                    run = 1;
                }
            }
        }
        return now == null ? h : RouteKept.mixed(RouteKept.mixed(h, run), kind(now, known));
    }

    private static long kind(BlockKind k, Map<BlockKind, Long> known) {
        Long had = known.get(k);
        if (had != null) return had;
        long h = RouteKept.mixed(k.flags, k.id);
        h = RouteKept.mixed(h, k.meta);
        h = RouteKept.mixed(h, Float.floatToIntBits(k.slipperiness));
        for (double side : k.boxes) h = RouteKept.mixed(h, Double.doubleToLongBits(side));
        known.put(k, h);
        return h;
    }
}

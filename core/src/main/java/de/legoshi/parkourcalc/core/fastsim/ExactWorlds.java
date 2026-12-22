package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

final class ExactWorlds {

    private static final int LOWEST = 0;

    private final FastWorld[] timeline;
    private final FastWorld world;
    private final int horizon;
    private final List<FastWorld> all;

    ExactWorlds(FastWorld[] timeline, FastWorld world, int horizon) {
        this.timeline = timeline;
        this.world = world;
        this.horizon = horizon;
        this.all = from(0);
    }

    List<FastWorld> all() {
        return all;
    }

    FastWorld at(int tick) {
        return at(timeline, world, tick);
    }

    static FastWorld at(FastWorld[] timeline, FastWorld world, int tick) {
        return timeline == null || timeline.length == 0 ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

    static List<FastWorld> distinct(FastWorld[] timeline, FastWorld world, FastWorld[][] others, int ticks) {
        List<FastWorld> out = new ArrayList<FastWorld>();
        Set<FastWorld> seen = Collections.newSetFromMap(new IdentityHashMap<FastWorld, Boolean>());
        gather(timeline, world, ticks, seen, out);
        for (int i = 0; others != null && i < others.length; i++) gather(others[i], world, ticks, seen, out);
        return out;
    }

    private static void gather(FastWorld[] timeline, FastWorld world, int ticks, Set<FastWorld> seen, List<FastWorld> out) {
        if (timeline == null || timeline.length == 0) {
            if (seen.add(world)) out.add(world);
            return;
        }
        for (int t = 0; t < timeline.length && t <= ticks; t++) if (seen.add(timeline[t])) out.add(timeline[t]);
    }

    List<FastWorld> from(int tick) {
        List<FastWorld> out = new ArrayList<FastWorld>();
        Set<FastWorld> seen = Collections.newSetFromMap(new IdentityHashMap<FastWorld, Boolean>());
        for (int t = tick; t <= Math.max(tick, horizon); t++) {
            FastWorld w = at(t);
            if (seen.add(w)) out.add(w);
            if (timeline == null || t >= timeline.length) break;
        }
        return out;
    }

    List<Integer> changes(double[] region) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 1; timeline != null && t <= horizon; t++) if (at(t) != at(t - 1) && differs(at(t - 1), at(t), region)) out.add(t);
        return out;
    }

    private static boolean differs(FastWorld a, FastWorld b, double[] region) {
        for (int x = floor(region[0]) - 1; x <= floor(region[3]) + 1; x++) {
            for (int z = floor(region[2]) - 1; z <= floor(region[5]) + 1; z++) {
                for (int y = floor(region[1]) - 2; y <= floor(region[4]) + 2; y++) if (!a.at(x, y, z).equals(b.at(x, y, z))) return true;
            }
        }
        return false;
    }

    static double known(FastWorld w) {
        return w.minY() <= LOWEST ? Double.NEGATIVE_INFINITY : w.minY();
    }

    String unseen(double[] region) {
        StringBuilder out = new StringBuilder();
        for (FastWorld w : all) {
            if (region[0] - 1.0 < w.minX()) out.append("x-");
            if (region[3] + 1.0 > w.maxX() + 1) out.append("x+");
            if (region[1] - 1.0 < known(w)) out.append("y-");
            if (region[4] + 2.0 > w.maxY() + 1) out.append("y+");
            if (region[2] - 1.0 < w.minZ()) out.append("z-");
            if (region[5] + 1.0 > w.maxZ() + 1) out.append("z+");
            if (out.length() > 0) return out.toString();
        }
        return "";
    }

    Map<String, Integer> special(double[] region) {
        Map<String, Integer> out = new TreeMap<String, Integer>();
        for (BlockKind kind : kinds(region)) {
            if (kind.has(BlockKind.LADDER)) out.merge("ladder", 1, Integer::sum);
            if (kind.has(BlockKind.WEB)) out.merge("web", 1, Integer::sum);
            if (kind.has(BlockKind.SOUL_SAND)) out.merge("soul", 1, Integer::sum);
            if (kind.has(BlockKind.SLIME)) out.merge("slime", 1, Integer::sum);
            if (kind.has(BlockKind.WATER)) out.merge("water", 1, Integer::sum);
            if (kind.has(BlockKind.LAVA)) out.merge("lava", 1, Integer::sum);
            if (kind.slipperiness > 0.9F) out.merge("ice", 1, Integer::sum);
            for (int q = 0; q < kind.boxCount; q++) if (kind.boxes[q * 6 + 4] > 1.0) out.merge("tall", 1, Integer::sum);
        }
        return out;
    }

    Set<String> ids(double[] region) {
        Set<String> out = new TreeSet<String>();
        for (BlockKind kind : kinds(region)) out.add(kind.id);
        return out;
    }

    private List<BlockKind> kinds(double[] region) {
        List<BlockKind> out = new ArrayList<BlockKind>();
        for (FastWorld w : all) {
            for (int x = floor(region[0]) - 1; x <= floor(region[3]) + 1; x++) {
                for (int z = floor(region[2]) - 1; z <= floor(region[5]) + 1; z++) {
                    for (int y = floor(region[1]) - 2; y <= floor(region[4]) + 2; y++) if (!w.at(x, y, z).has(BlockKind.AIR)) out.add(w.at(x, y, z));
                }
            }
        }
        return out;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}

package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

final class ExactWorlds {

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

    static double known(FastWorld w) {
        return w.minY() <= (w.rules().carriedPosition ? -64 : 0) ? Double.NEGATIVE_INFINITY : w.minY();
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

}

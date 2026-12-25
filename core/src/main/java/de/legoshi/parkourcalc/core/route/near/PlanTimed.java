package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalArea;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class PlanTimed {

    private static final int REACH = 10;
    private static final int MOST_VERSIONS = 32;

    final FastWorld loose;
    private final List<FastWorld> versions;
    private final List<Integer> since;
    private final List<List<int[]>> cells;

    private PlanTimed(FastWorld loose, List<FastWorld> versions, List<Integer> since, List<List<int[]>> cells) {
        this.cells = cells;
        this.loose = loose;
        this.versions = versions;
        this.since = since;
    }

    public static PlanTimed of(FastWorld first, FastWorld[] timeline, int ticks, FastPlayer origin, AABB goal) {
        double[] here = {origin.posX, origin.posY, origin.posZ};
        AABB area = GoalArea.closed(goal, origin);
        double[] from = {area.min.x, area.min.y, area.min.z};
        double[] to = {area.max.x, area.max.y, area.max.z};
        int[] low = new int[3];
        int[] high = new int[3];
        for (int i = 0; i < 3; i++) {
            low[i] = WindowScene.floor(Math.min(here[i], from[i])) - REACH;
            high[i] = WindowScene.floor(Math.max(here[i], to[i])) + REACH;
        }
        List<FastWorld> versions = new ArrayList<FastWorld>();
        List<Integer> since = new ArrayList<Integer>();
        versions.add(first);
        since.add(0);
        List<List<int[]>> cells = new ArrayList<List<int[]>>();
        cells.add(new ArrayList<int[]>());
        FastWorld loose = WindowShuts.without(first, origin);
        for (int t = 1; timeline != null && t < Math.min(ticks, timeline.length) && versions.size() < MOST_VERSIONS; t++) {
            if (timeline[t] == timeline[t - 1]) {
                continue;
            }
            List<int[]> changed = changed(timeline[t - 1], timeline[t], low, high);
            if (changed.isEmpty()) {
                continue;
            }
            loose = loose == null ? first.copy() : loose;
            for (int[] at : changed) {
                loose.set(at[0], at[1], at[2], common(loose.at(at[0], at[1], at[2]), timeline[t].at(at[0], at[1], at[2])));
            }
            cells.add(changed);
            versions.add(timeline[t]);
            since.add(t);
        }
        return loose == null ? null : new PlanTimed(loose, versions, since, cells);
    }

    public int settled() {
        return since.get(since.size() - 1);
    }

    private static List<int[]> changed(FastWorld a, FastWorld b, int[] low, int[] high) {
        List<int[]> out = new ArrayList<int[]>();
        for (int y = Math.max(low[1], a.minY()); y <= Math.min(high[1], a.maxY()); y++) {
            for (int z = Math.max(low[2], a.minZ()); z <= Math.min(high[2], a.maxZ()); z++) {
                for (int x = Math.max(low[0], a.minX()); x <= Math.min(high[0], a.maxX()); x++) {
                    if (a.at(x, y, z) != b.at(x, y, z) && !a.at(x, y, z).equals(b.at(x, y, z))) {
                        out.add(new int[]{x, y, z});
                    }
                }
            }
        }
        return out;
    }

    private static BlockKind common(BlockKind a, BlockKind b) {
        double[] boxes = new double[a.boxes.length];
        int n = 0;
        for (int i = 0; i < a.boxes.length; i += 6) {
            double[] box = Arrays.copyOfRange(a.boxes, i, i + 6);
            for (int k = 0; k < b.boxes.length; k += 6) {
                if (Arrays.equals(box, Arrays.copyOfRange(b.boxes, k, k + 6))) {
                    System.arraycopy(box, 0, boxes, n, 6);
                    n += 6;
                    break;
                }
            }
        }
        BlockKind like = b.has(BlockKind.LADDER | BlockKind.WATER) ? b : a;
        return new BlockKind(like.id, like.meta, like.flags & ~BlockKind.AIR, like.slipperiness, Arrays.copyOf(boxes, n));
    }

    public PlanTimed changing(Integer... ticks) {
        return new PlanTimed(loose, versions, Arrays.asList(ticks), cells);
    }

    PlanTimed later(int tick) {
        List<Integer> out = new ArrayList<Integer>();
        for (int at : since) {
            out.add(at - tick);
        }
        return new PlanTimed(loose, versions, out, cells);
    }

    public List<Integer> changes(int after, int until, AABB near) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 1; i < versions.size(); i++) {
            if (since.get(i) > after && since.get(i) <= until && cells.get(i).stream().anyMatch(at -> at[0] + 1 > near.min.x && at[0] < near.max.x
                    && at[1] + 1 > near.min.y && at[1] < near.max.y && at[2] + 1 > near.min.z && at[2] < near.max.z)) {
                out.add(since.get(i));
            }
        }
        return out;
    }

    public List<int[]> cells() {
        List<int[]> out = new ArrayList<int[]>();
        cells.forEach(out::addAll);
        return out;
    }

    List<FastWorld> versions() {
        return versions;
    }

    public int version(int tick) {
        int out = 0;
        while (out + 1 < since.size() && since.get(out + 1) <= tick) {
            out++;
        }
        return out;
    }
}

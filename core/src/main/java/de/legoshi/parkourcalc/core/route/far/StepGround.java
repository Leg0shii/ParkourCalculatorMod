package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.hop.HopRects;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class StepGround {

    private static final double ON = 0.01;

    private static final class Top {
        private final StepLand.Node node;
        private final AABB pad;

        private Top(StepLand.Node node, AABB pad) {
            this.node = node;
            this.pad = pad;
        }

        private boolean holds(FastPlayer p) {
            return Math.abs(p.posY - pad.min.y) < ON && p.posX >= pad.min.x && p.posX <= pad.max.x && p.posZ >= pad.min.z && p.posZ <= pad.max.z;
        }
    }

    private final Map<Long, List<Top>> tops = new HashMap<Long, List<Top>>();
    private final Map<Long, StepLand.Node> rungs = new HashMap<Long, StepLand.Node>();
    private final List<StepLand.Node> pools = new ArrayList<StepLand.Node>();
    private final RouteGoal[] goals;

    StepGround(StepLand map, boolean all) {
        goals = new RouteGoal[map.nodes.size()];
        for (StepLand.Node node : map.nodes) {
            if (node.stands() || node.dips()) {
                goals[node.id] = StepGoals.on(node);
            }
            if (!node.near && !all) {
                continue;
            }
            if (node.stands()) {
                add(node, goals[node.id].region());
            } else if (node.boosts() || node.dips()) {
                pools.add(node);
            } else if (node.hangs()) {
                rungs.put(cell((int) Math.floor(node.x), (int) node.height, (int) Math.floor(node.z)), node);
            }
        }
    }

    RouteGoal goal(StepLand.Node node) {
        return goals[node.id];
    }

    private void add(StepLand.Node node, AABB pad) {
        for (int x = (int) Math.floor(pad.min.x); x <= pad.max.x; x++) {
            for (int z = (int) Math.floor(pad.min.z); z <= pad.max.z; z++) {
                tops.computeIfAbsent(cell(x, 0, z), k -> new ArrayList<Top>()).add(new Top(node, pad));
            }
        }
    }

    StepLand.Node under(FastPlayer p, FastWorld world) {
        int x = (int) Math.floor(p.posX);
        int z = (int) Math.floor(p.posZ);
        if (!p.onGround) {
            return StepWorlds.climbs(p, world) ? rungs.get(cell(x, (int) Math.floor(p.posY), z)) : pool(p);
        }
        double[] at = {p.posX, p.posX, p.posZ, p.posZ};
        StepLand.Node out = null;
        double least = Double.MAX_VALUE;
        for (Top top : tops.getOrDefault(cell(x, 0, z), Collections.<Top>emptyList())) {
            double off = top.holds(p) && (p.motionY <= 0.0 || top.node.slime) ? Arrays.stream(top.node.rects).mapToDouble(rect -> HopRects.gap(rect, at)).min().orElse(least) : least;
            if (off < least) {
                least = off;
                out = top.node;
            }
        }
        return out;
    }

    private StepLand.Node pool(FastPlayer p) {
        StepLand.Node out = null;
        double least = Double.MAX_VALUE;
        for (StepLand.Node pool : pools) {
            double off = Math.abs(pool.x - p.posX) + Math.abs(pool.z - p.posZ);
            if (off < least && (pool.dips() ? out == null && StepTrial.dip(goals[pool.id], pool).holds(p) : StepTrial.boost(pool).holds(p))) {
                least = off;
                out = pool;
            }
        }
        return out;
    }

    static long cell(int x, int y, int z) {
        return (long) (x & 0xFFFFFF) << 34 | (long) (z & 0xFFFFFF) << 10 | y & 0x3FF;
    }
}

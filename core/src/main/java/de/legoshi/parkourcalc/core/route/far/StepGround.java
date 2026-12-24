package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class StepGround {

    private static final double ON = 0.01;

    private static final class Top {
        private final RouteChainMap.Node node;
        private final AABB pad;

        private Top(RouteChainMap.Node node, AABB pad) {
            this.node = node;
            this.pad = pad;
        }

        private boolean holds(FastPlayer p) {
            return Math.abs(p.posY - pad.min.y) < ON && p.posX >= pad.min.x && p.posX <= pad.max.x && p.posZ >= pad.min.z && p.posZ <= pad.max.z;
        }
    }

    private final Map<Long, List<Top>> tops = new HashMap<Long, List<Top>>();
    private final Map<Long, RouteChainMap.Node> rungs = new HashMap<Long, RouteChainMap.Node>();
    private final RouteGoal[] goals;

    StepGround(FastWorld world, RouteChainMap map) {
        goals = new RouteGoal[map.nodes.size()];
        for (RouteChainMap.Node node : map.nodes) {
            if (node.stands() && node != map.start) {
                goals[node.id] = StepGoals.on(world, map.map, node);
            }
            if (!StepMap.near(node) || node == map.start) {
                continue;
            }
            if (node.stands()) {
                add(node, goals[node.id].region());
            } else if (node.ladder >= 0) {
                PlanLadder ladder = map.map.ladders[node.ladder];
                rungs.putIfAbsent(cell(ladder.x, (int) Math.floor(node.height), ladder.z), node);
            }
        }
    }

    RouteGoal goal(RouteChainMap.Node node) {
        return goals[node.id];
    }

    private void add(RouteChainMap.Node node, AABB pad) {
        for (int x = (int) Math.floor(pad.min.x); x <= pad.max.x; x++) {
            for (int z = (int) Math.floor(pad.min.z); z <= pad.max.z; z++) {
                tops.computeIfAbsent(cell(x, 0, z), k -> new ArrayList<Top>()).add(new Top(node, pad));
            }
        }
    }

    RouteChainMap.Node under(FastPlayer p, FastWorld world) {
        int x = (int) Math.floor(p.posX);
        int z = (int) Math.floor(p.posZ);
        if (!p.onGround) {
            return StepWorlds.climbs(p, world) ? rungs.get(cell(x, (int) Math.floor(p.posY), z)) : null;
        }
        for (Top top : tops.getOrDefault(cell(x, 0, z), Collections.<Top>emptyList())) {
            if (top.holds(p)) {
                return top.node;
            }
        }
        return null;
    }

    static long cell(int x, int y, int z) {
        return (long) (x & 0xFFFFFF) << 34 | (long) (z & 0xFFFFFF) << 10 | y & 0x3FF;
    }
}

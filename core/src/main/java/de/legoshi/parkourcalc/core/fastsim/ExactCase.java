package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

final class ExactCase {

    static final double GOAL_TOLERANCE = 1.0e-4;

    final FastWorld world;
    final FastWorld[] timeline;
    final FastPlayer start;
    final ProofSearch.Goal goal;
    final int horizon;
    final List<FastWorld> worlds;
    final ProofMap map;
    final ProofReach reach;
    final ProofLiquids liquids;
    final double[] region;
    final double[] heights;
    final double margin;
    final double length;
    final double mapSeconds;
    final double seconds;

    ExactCase(FastWorld[] allTimes, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, boolean mapped) {
        long begin = System.nanoTime();
        this.world = world;
        this.start = start.copy();
        this.goal = goal;
        this.horizon = horizon;
        timeline = allTimes == null ? null : Arrays.copyOf(allTimes, Math.min(allTimes.length, horizon + 1));
        worlds = distinct(allTimes, world, horizon + 1);
        FastWorld any = worlds.get(0);
        ExactBlocksEffects effects = ExactBlocksEffects.of(start);
        double low = Math.max(any.minY(), Math.min(start.posY, goal.y) - Math.max(0.6, -0.5 * start.motionY) * horizon - 2.0);
        double high = Math.min(any.maxY(), Math.max(start.posY, goal.y) + effects.climb * horizon + rise(start.motionY) + 3.0);
        double speed = Math.hypot(start.motionX, start.motionZ);
        double gapX = gap(start.posX, goal.minX, goal.maxX);
        double gapZ = gap(start.posZ, goal.minZ, goal.maxZ);
        length = new ProofReach(worlds, around(effects.stride * horizon, low, high), goal.y, GOAL_TOLERANCE, 0, null, effects).farthest(horizon, speed);
        margin = margin(length, gapX, gapZ);
        double[] wide = around(margin, low, high);
        long before = System.nanoTime();
        map = mapped ? new ProofMap(worlds, wide, goal, start) : null;
        if (map != null) {
            map.limit(horizon, new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0,
                    ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ)));
        }
        mapSeconds = (System.nanoTime() - before) / 1e9;
        reach = new ProofReach(worlds, wide, goal.y, GOAL_TOLERANCE, horizon + 2, map, effects);
        heights = map == null ? reach.heights(horizon, start.posY, start.motionY, start.onGround)
                : new double[] {Math.min(Math.min(map.bounds()[1], map.lowStart), Math.min(start.posY, goal.y)), map.top(), 0};
        ProofLiquids wet = new ProofLiquids(worlds, wide, goal, reach, start, horizon, map == null || map.slimes() > 0, map);
        liquids = wet.size() > 0 ? wet : null;
        double bottom = liquids != null && map == null ? Math.min(heights[0], low) : heights[0];
        region = around(margin, Math.floor(bottom) - 2.0, Math.ceil(liquids != null && map == null ? high : heights[1]) + 3.0);
        seconds = (System.nanoTime() - begin) / 1e9;
    }

    int least() {
        if (map == null) return 0;
        int least = NEVER;
        for (ProofMap.Pad pad : map.useful()) least = Math.min(least, pad.fromStart + pad.toGoal);
        return least;
    }

    static final int NEVER = ProofMap.NEVER;

    private double[] around(double margin, double low, double high) {
        return new double[] {
                Math.min(start.posX, goal.minX) - margin, low, Math.min(start.posZ, goal.minZ) - margin,
                Math.max(start.posX, goal.maxX) + margin, high, Math.max(start.posZ, goal.maxZ) + margin};
    }

    static double margin(double length, double gapX, double gapZ) {
        double x = Math.sqrt(Math.max(0.0, length * length - gapZ * gapZ)) - gapX;
        double z = Math.sqrt(Math.max(0.0, length * length - gapX * gapX)) - gapZ;
        return Math.max(0.0, Math.max(x, z)) / 2.0 + 1.0;
    }

    private static double gap(double at, double low, double high) {
        return Math.max(0.0, Math.max(low - at, at - high));
    }

    private static List<FastWorld> distinct(FastWorld[] timeline, FastWorld world, int ticks) {
        List<FastWorld> out = new ArrayList<FastWorld>();
        if (timeline == null) {
            out.add(world);
            return out;
        }
        Set<FastWorld> seen = Collections.newSetFromMap(new IdentityHashMap<FastWorld, Boolean>());
        for (int i = 0; i <= ticks && i < timeline.length; i++) if (seen.add(timeline[i])) out.add(timeline[i]);
        return out;
    }

    ProofRules rules() {
        return new ProofRules(timeline, world, region, start);
    }

    private static double rise(double vy) {
        double up = 0.0;
        for (double v = vy; v > 0.0; v = (v - 0.08D) * 0.98D) up += v;
        return up;
    }

    ProofNode first(ProofRules rules, boolean box, boolean paired, ExactSetShape shape) {
        ProofSet at = box ? ProofBox.at(start.posX, start.posZ, start.motionX, start.motionZ)
                : ProofSet.point(shape, start.posX, start.posZ, start.motionX, start.motionZ, paired);
        return new ProofNode(0, start.posY, start.motionY, start.onGround, rules.cellX(start), rules.cellZ(start), ProofNode.gait(start), at, null);
    }
}

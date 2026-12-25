package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

final class HopGuide {

    static final int NEVER = 1000;
    private static final int LONGEST = 100;
    private static final double LEVEL = 1.0e-3;
    private static final double RUN = 0.36;
    private static final double WALK = 0.3;
    private static final double RISE = (MovementRules.LADDER_CLIMB - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
    private static final double[] LEAD = new double[LONGEST];
    private static final double[] PUSH = new double[LONGEST];
    private static final double[] GLIDE = new double[LONGEST];
    private static final double[] SWIM = new double[LONGEST];
    private static final double[] DRIFT = new double[LONGEST];
    private static final int[] CLIMBS = new int[LONGEST];
    private static final double INCH = 0.05;
    private static final double SUNK = 0.8;
    private static final double SLOPE = 0.6 * MovementRules.AIR_DRAG;
    private static final int PARTS = 4;
    private static final double PART = 1.0 / PARTS;
    private static final double[] SINK = new double[LONGEST];
    private static final double LEAP = HopTree.RUN_PUSH + MovementRules.SPRINT_JUMP_PUSH;

    static {
        double air = MovementRules.SPRINT_AIR_PUSH;
        for (int k = 1; k < LONGEST; k++) {
            LEAD[k] = 1.0 + LEAD[k - 1] * MovementRules.AIR_DRAG;
            PUSH[k] = PUSH[k - 1] + air * LEAD[k];
            GLIDE[k] = 1.0 + GLIDE[k - 1] * MovementRules.WATER_DRAG;
            SWIM[k] = SWIM[k - 1] + MovementRules.AIR_PUSH * GLIDE[k];
            DRIFT[k] = DRIFT[k - 1] + HopWater.SWIM * GLIDE[k];
        }
        Arrays.fill(CLIMBS, NEVER);
        CLIMBS[0] = 0;
        for (double kick = 0.01; kick <= HopWater.KICK; kick += 0.01) {
            double y = 0.0;
            int ticks = 1;
            for (double v = kick; v > 0.0; v = (v - MovementRules.GRAVITY) * MovementRules.FALL_DRAG) {
                y += v;
                ticks++;
            }
            for (int i = 1; i * INCH < y + INCH; i++) {
                CLIMBS[i] = Math.min(CLIMBS[i], ticks);
            }
        }
        for (int i = 1; i < LONGEST; i++) {
            CLIMBS[i] = Math.min(CLIMBS[i], i > (int) (HopWater.KICK / INCH) ? 1 + CLIMBS[i - (int) Math.round(HopWater.KICK / INCH)] : NEVER);
        }
        double vy = RISE;
        for (int k = 1; k < LONGEST; k++) {
            SINK[k] = SINK[k - 1] + vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
    }

    private static final class Spot {
        private final double low;
        private final double high;
        private final double[][] rects;
        private final double[] hull;
        private final boolean climbs;
        private boolean swims;
        private boolean flows;
        private int left = NEVER;
        private int slow = NEVER;
        private int[] next;

        private Spot(double low, double high, double[][] rects, boolean climbs) {
            this.low = low;
            this.high = high;
            this.rects = rects;
            this.hull = HopRects.hull(rects);
            this.climbs = climbs;
        }
    }

    private final List<Spot> spots = new ArrayList<Spot>();
    private final HopGoal goal;
    private final double[] heights = new double[LONGEST];
    private final double jump;
    private int[] every;

    HopGuide(Collection<HopScene> scenes, HopGoal goal, double jump) {
        this.goal = goal;
        this.jump = jump;
        Map<String, Integer> known = new HashMap<String, Integer>();
        for (HopScene scene : scenes) {
            for (HopPad pad : scene.pads) {
                String key = pad.height + Arrays.deepToString(pad.tops);
                Integer id = known.get(key);
                if (id == null) {
                    known.put(key, id = spots.size());
                    spots.add(new Spot(pad.height, pad.height, pad.tops, false));
                }
                pad.id = id;
            }
            for (HopRung rung : scene.rungs) {
                String key = rung.x + " " + rung.z + " " + rung.low + " " + rung.top;
                Integer id = known.get(key);
                if (id == null) {
                    known.put(key, id = spots.size());
                    for (int part = 0; part < (rung.top - rung.low) * PARTS; part++) {
                        double y = rung.low + part * PART;
                        spots.add(new Spot(y, y + PART, new double[][]{rung.cell()}, true));
                    }
                }
                rung.id = id;
            }
            for (HopWater.Pool pool : scene.water.pools) {
                String key = "water " + pool.low + " " + pool.high + Arrays.deepToString(pool.rects);
                if (known.put(key, spots.size()) == null) {
                    Spot spot = new Spot(pool.low, pool.high, pool.rects, true);
                    spot.swims = true;
                    spot.flows = pool.flows;
                    spots.add(spot);
                }
            }
        }
        spread();
    }

    private void spread() {
        int n = spots.size();
        every = new int[n];
        int[][] cost = new int[n][n];
        int[][] slow = new int[n][n];
        for (int i = 0; i < n; i++) {
            every[i] = i;
            Spot from = spots.get(i);
            int[] next = new int[n];
            int count = 0;
            for (int j = 0; j < n; j++) {
                cost[i][j] = i == j ? NEVER : between(from, spots.get(j), RUN);
                slow[i][j] = cost[i][j] == NEVER || from.climbs ? NEVER : between(from, spots.get(j), MovementRules.LADDER_SPEED);
                if (cost[i][j] < NEVER) {
                    next[count++] = j;
                }
            }
            from.next = Arrays.copyOf(next, count);
        }
        PriorityQueue<int[]> open = new PriorityQueue<int[]>((a, b) -> Integer.compare(a[0], b[0]));
        for (int i = 0; i < n; i++) {
            Spot spot = spots.get(i);
            if (spot.climbs == goal.climbs && !spot.swims && goal.level(spot.low) && HopRects.touch(spot.hull, goal.box)) {
                spot.left = 0;
                spot.slow = 0;
                open.add(new int[]{0, i});
            }
        }
        while (!open.isEmpty()) {
            int[] at = open.poll();
            Spot to = spots.get(at[1]);
            if (at[0] > to.slow) {
                continue;
            }
            for (int i = 0; i < n; i++) {
                Spot from = spots.get(i);
                int fast = (from.climbs ? to.slow : to.left) + cost[i][at[1]];
                int calm = from.climbs ? fast : to.left + slow[i][at[1]];
                if (fast < from.left || calm < from.slow) {
                    from.left = Math.min(from.left, fast);
                    from.slow = Math.min(from.slow, calm);
                    open.add(new int[]{from.left, i});
                }
            }
        }
    }

    private int between(Spot a, Spot b, double speed) {
        double gap = Double.POSITIVE_INFINITY;
        for (double[] one : a.rects) {
            for (double[] two : b.rects) {
                gap = Math.min(gap, HopRects.gap(one, two));
            }
        }
        if (a.swims) {
            double up = b.low - a.high;
            return up > HopWater.HOP || gap > HopWater.FAR ? NEVER : 1 + Math.max(Math.max((int) (gap / RUN), climbs(up, b)), sinks(a.low, -SUNK, b.high));
        }
        if (a.climbs && b.climbs && gap == 0.0 && a.hull[0] == b.hull[0] && a.hull[2] == b.hull[2]) {
            return a.high == b.low ? (int) (PART / RISE) : b.high == a.low ? (int) (PART / MovementRules.LADDER_FALL) : NEVER;
        }
        if (a.climbs) {
            return off(a.low, a.high, b, gap, gap);
        }
        double rise = b.low - a.low;
        if (rise > 0.0 && rise <= MovementRules.STEP_HEIGHT && gap == 0.0 || rise == 0.0 && gap == 0.0) {
            return 1;
        }
        return Math.min(leaves(a, jump, b, gap, speed), rise < 0.0 ? leaves(a, 0.0, b, gap, speed) : NEVER);
    }

    private static int off(double low, double high, Spot b, double gap, double least) {
        int best = NEVER;
        for (int k = 1; k < LONGEST - 1 && k < best; k++) {
            double reach = MovementRules.LADDER_SPEED * LEAD[k] + PUSH[k];
            if (least > reach || low + SINK[b.climbs ? k : k + 1] >= b.high + (b.climbs ? 0.0 : LEVEL)) {
                continue;
            }
            double waits = Math.max((b.low - high - SINK[k]) / RISE, (gap - reach) / MovementRules.LADDER_SPEED);
            best = Math.min(best, (int) Math.max(0.0, Math.ceil(waits - LEVEL)) + k + (b.climbs ? 0 : 1));
        }
        return best;
    }

    private int leaves(Spot a, double up, Spot b, double gap, double speed) {
        int flight = flight(a.low, up);
        for (int k = 1; k < flight; k++) {
            if (meets(b, k)) {
                int ticks = gap <= RUN * lead(k, up) + push(k, up) ? 0 : NEVER;
                for (int way = 0; way < HopShade.WAYS && ticks < HopRunup.NEVER; way++) {
                    ticks = Math.max(ticks, HopShade.runup(way, a.hull, b.hull, lead(k, up), push(k, up), speed));
                }
                if (ticks < HopRunup.NEVER) {
                    return ticks + k + (b.climbs ? 0 : 1);
                }
            }
        }
        return NEVER;
    }

    private static double lead(int k, double up) {
        return up > 0.0 ? 1.0 + SLOPE * LEAD[k - 1] : 1.0 + SLOPE * LEAD[k - 1];
    }

    private static double push(int k, double up) {
        return (up > 0.0 ? LEAP : HopTree.RUN_PUSH) * lead(k, up) + PUSH[k - 1];
    }

    private int flight(double y, double vy) {
        heights[0] = y;
        for (int k = 1; k < LONGEST; k++) {
            heights[k] = heights[k - 1] + vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
        return LONGEST - 1;
    }

    private boolean meets(Spot b, int k) {
        if (b.climbs) {
            double before = heights[Math.max(0, k - 1)];
            return Math.max(before, heights[k]) >= b.low && Math.min(before, heights[k]) < b.high;
        }
        return heights[k + 1] <= b.low && heights[k] >= b.low && heights[k + 1] < heights[k];
    }

    int left(HopNode node) {
        double[] box = node.shade.box();
        if (goal.climbs ? node.rung != null && goal.level(node.y) : node.ground && goal.level(node.y)) {
            double gap = HopRects.gap(box, goal.box);
            int id = node.ground ? node.pad.id : cell(node);
            if (spots.get(id).left == 0) {
                return (int) (gap / RUN);
            }
        }
        if (node.caught) {
            return drifts(node, box);
        }
        return node.ground ? stands(node, box) : node.rung != null ? hangs(node, box) : flies(node);
    }

    private int drifts(HopNode node, double[] box) {
        int best = NEVER;
        for (Spot b : spots) {
            if (b.left < NEVER && b.low <= node.y + jump) {
                best = Math.min(best, 1 + (int) (gap(box, b) / RUN) + b.left);
            }
        }
        return best;
    }

    private int stands(HopNode node, double[] box) {
        Spot at = spots.get(node.pad.id);
        int best = NEVER;
        for (int id : at.next) {
            Spot b = spots.get(id);
            if (b.left >= best) {
                continue;
            }
            double gap = gap(box, b);
            double rise = b.low - at.low;
            int ticks = Math.min(ticks(node, at, b, jump, best), rise <= 0.0 ? ticks(node, at, b, 0.0, best) : NEVER);
            if (rise >= 0.0 && rise <= MovementRules.STEP_HEIGHT) {
                ticks = Math.min(ticks, 1 + (int) (gap / WALK));
            }
            best = Math.min(best, ticks + b.left);
        }
        return best;
    }

    private int ticks(HopNode node, Spot at, Spot b, double up, int most) {
        int flight = flight(node.y, up);
        int best = NEVER;
        for (int k = 1; k < flight && k + b.left < most && k < best; k++) {
            if (meets(b, k)) {
                int ticks = 0;
                for (int way = 0; way < HopShade.WAYS; way++) {
                    ticks = Math.max(ticks, node.shade.runup(way, at.hull, b.hull, lead(k, up), push(k, up)));
                }
                best = Math.min(best, ticks + k + (b.climbs ? 0 : 1));
            }
        }
        return best;
    }

    private static double gap(double[] box, Spot b) {
        double out = Double.POSITIVE_INFINITY;
        for (double[] rect : b.rects) {
            out = Math.min(out, HopRects.gap(box, rect));
        }
        return out;
    }

    private static int cell(HopNode node) {
        return node.rung.id + Math.max(0, Math.min((node.rung.top - node.rung.low) * PARTS - 1, (int) ((node.y - node.rung.low) * PARTS)));
    }

    private int hangs(HopNode node, double[] box) {
        int best = NEVER;
        Spot at = spots.get(cell(node));
        int flight = flight(node.y, node.vy);
        for (int id : at.next) {
            Spot b = spots.get(id);
            if (b.slow >= best) {
                continue;
            }
            boolean same = b.climbs && b.hull[0] == at.hull[0] && b.hull[2] == at.hull[2];
            int ticks = same ? (int) (Math.max((b.low - node.y) / RISE, (node.y - b.high) / MovementRules.LADDER_FALL))
                    : Math.min(ticks(node, b, flight), off(node.y, node.y, b, gap(box, b), 0.0));
            best = Math.min(best, Math.max(1, ticks) + b.slow);
        }
        return best;
    }

    private static int climbs(double up, Spot b) {
        return up <= 0.0 ? 0 : b.climbs ? (int) (up / HopWater.KICK) : CLIMBS[Math.min(LONGEST - 1, (int) (up / INCH))];
    }

    private static int sinks(double y, double vy, double to) {
        int out = 0;
        while (y > to && out < NEVER) {
            y += vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            out++;
        }
        return out;
    }

    private int swims(HopNode node, Spot pool, double[] box) {
        int best = NEVER;
        for (int id : pool.next) {
            Spot b = spots.get(id);
            double wide = Double.POSITIVE_INFINITY;
            for (double[] rect : pool.rects) {
                wide = Math.min(wide, gap(rect, b));
            }
            double[] to = {b.hull[0] - wide, b.hull[1] + wide, b.hull[2] - wide, b.hull[3] + wide};
            int ticks = Math.max(climbs(b.low - node.y, b), sinks(node.y, node.vy, b.high) - (int) (wide / RUN));
            while (ticks + b.left < best && ticks < LONGEST - 1 && !node.shade.reaches(to, GLIDE[ticks], pool.flows ? DRIFT[ticks] : SWIM[ticks])) {
                ticks++;
            }
            best = Math.min(best, ticks + (int) (wide / RUN) + b.left);
        }
        return best;
    }

    private int flies(HopNode node) {
        double[] box = node.shade.box();
        int wet = NEVER;
        for (Spot pool : spots) {
            if (pool.swims && pool.left < NEVER && node.y >= pool.low && node.y <= pool.high) {
                boolean surely = false;
                boolean touches = false;
                for (double[] rect : pool.rects) {
                    surely |= HopRects.inside(box, rect);
                    touches |= HopRects.touch(rect, box);
                }
                wet = touches ? Math.min(wet, swims(node, pool, box)) : wet;
                if (surely) {
                    return wet;
                }
            }
        }
        int flight = flight(node.y, node.vy);
        int[] from = node.before != null && node.before.near != null && node.kind == HopNode.Kind.FLY ? node.before.near : every;
        int[] near = new int[from.length];
        int count = 0;
        int best = NEVER;
        for (int id : from) {
            Spot b = spots.get(id);
            boolean here = b.swims && node.y >= b.low && node.y <= b.high && gap(box, b) == 0.0;
            int ticks = b.left < NEVER && !here ? ticks(node, b, flight) : NEVER;
            if (ticks < NEVER) {
                near[count++] = id;
                best = Math.min(best, ticks + b.left);
            }
        }
        node.near = Arrays.copyOf(near, count);
        return Math.min(best, wet);
    }

    private int ticks(HopNode node, Spot b, int flight) {
        for (int k = 0; k < flight && (heights[k] >= b.low || heights[k + 1] > heights[k]); k++) {
            if (meets(b, k) && node.shade.reaches(b.hull, LEAD[k], PUSH[k])) {
                return k + (b.climbs ? 0 : 1);
            }
        }
        return NEVER;
    }
}

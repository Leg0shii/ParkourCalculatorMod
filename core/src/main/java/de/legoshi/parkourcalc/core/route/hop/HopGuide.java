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
    private static final double RUN = 0.36;
    private static final double WALK = 0.3;
    private static final double RISE = (MovementRules.LADDER_CLIMB - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
    private static final double[] LEAD = new double[LONGEST];
    private static final double[] PUSH = new double[LONGEST];
    private static final double SLOPE = 0.6 * MovementRules.AIR_DRAG;
    private static final double LEAP = HopTree.RUN_PUSH + MovementRules.SPRINT_JUMP_PUSH;

    static {
        double air = MovementRules.SPRINT_AIR_PUSH;
        for (int k = 1; k < LONGEST; k++) {
            LEAD[k] = 1.0 + LEAD[k - 1] * MovementRules.AIR_DRAG;
            PUSH[k] = PUSH[k - 1] + air * LEAD[k];
        }
    }

    private static final class Spot {
        private final double low;
        private final double high;
        private final double[][] rects;
        private final double[] hull;
        private final boolean climbs;
        private int left = NEVER;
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
                    for (int y = rung.low; y < rung.top; y++) {
                        spots.add(new Spot(y, y + 1.0, new double[][]{rung.cell()}, true));
                    }
                }
                rung.id = id;
            }
        }
        spread();
    }

    private void spread() {
        int n = spots.size();
        every = new int[n];
        int[][] cost = new int[n][n];
        for (int i = 0; i < n; i++) {
            every[i] = i;
            Spot from = spots.get(i);
            int[] next = new int[n];
            int count = 0;
            for (int j = 0; j < n; j++) {
                cost[i][j] = i == j ? NEVER : between(from, spots.get(j));
                if (cost[i][j] < NEVER) {
                    next[count++] = j;
                }
            }
            from.next = Arrays.copyOf(next, count);
        }
        PriorityQueue<int[]> open = new PriorityQueue<int[]>((a, b) -> Integer.compare(a[0], b[0]));
        for (int i = 0; i < n; i++) {
            Spot spot = spots.get(i);
            if (spot.climbs == goal.climbs && goal.level(spot.low) && HopRects.touch(spot.hull, goal.box)) {
                spot.left = 0;
                open.add(new int[]{0, i});
            }
        }
        while (!open.isEmpty()) {
            int[] at = open.poll();
            if (at[0] > spots.get(at[1]).left) {
                continue;
            }
            for (int i = 0; i < n; i++) {
                int sum = at[0] + cost[i][at[1]];
                if (cost[i][at[1]] < NEVER && sum < spots.get(i).left) {
                    spots.get(i).left = sum;
                    open.add(new int[]{sum, i});
                }
            }
        }
    }

    private int between(Spot a, Spot b) {
        double gap = Double.POSITIVE_INFINITY;
        for (double[] one : a.rects) {
            for (double[] two : b.rects) {
                gap = Math.min(gap, HopRects.gap(one, two));
            }
        }
        if (a.climbs && b.climbs && gap == 0.0 && a.hull[0] == b.hull[0] && a.hull[2] == b.hull[2]) {
            return a.low + 1.0 == b.low ? (int) (1.0 / RISE) : b.low + 1.0 == a.low ? (int) (1.0 / MovementRules.LADDER_FALL) : NEVER;
        }
        if (a.climbs) {
            return leaves(a.high, 0.0, b, gap, 0.15);
        }
        double rise = b.low - a.low;
        if (rise > 0.0 && rise <= MovementRules.STEP_HEIGHT && gap == 0.0 || rise == 0.0 && gap == 0.0) {
            return 1;
        }
        return Math.min(leaves(a.low, jump, b, gap, RUN), rise < 0.0 ? leaves(a.low, 0.0, b, gap, RUN) : NEVER);
    }

    private int leaves(double y, double up, Spot b, double gap, double speed) {
        int flight = flight(y, up);
        for (int k = 1; k < flight; k++) {
            if (meets(b, k)) {
                double reach = speed * lead(k, up) + push(k, up);
                if (gap <= reach) {
                    return k + (b.climbs ? 0 : 1);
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
            return heights[k] >= b.low && heights[k] < b.high;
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
        return node.ground ? stands(node, box) : node.rung != null ? hangs(node, box) : flies(node);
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
            int ticks = Math.min(ticks(node, b, gap, jump), rise <= 0.0 ? ticks(node, b, gap, 0.0) : NEVER);
            if (rise >= 0.0 && rise <= MovementRules.STEP_HEIGHT) {
                ticks = Math.min(ticks, 1 + (int) (gap / WALK));
            }
            best = Math.min(best, ticks + b.left);
        }
        return best;
    }

    private int ticks(HopNode node, Spot b, double gap, double up) {
        int flight = flight(node.y, up);
        int best = NEVER;
        for (int k = 1; k < flight; k++) {
            if (meets(b, k)) {
                int ticks = k + (b.climbs ? 0 : 1);
                if (!node.shade.reaches(b.hull, lead(k, up), push(k, up))) {
                    double fast = Math.max(WALK, 0.0);
                    ticks += 1 + (int) (Math.max(0.0, gap - fast * lead(k, up) - push(k, up)) / WALK);
                }
                best = Math.min(best, ticks);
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
        return node.rung.id + Math.max(0, Math.min(node.rung.top - 1, (int) Math.floor(node.y)) - node.rung.low);
    }

    private int hangs(HopNode node, double[] box) {
        int best = NEVER;
        for (int id : spots.get(cell(node)).next) {
            Spot b = spots.get(id);
            int ticks = (int) (Math.max(0.0, b.low - node.y) / RISE);
            ticks = Math.max(ticks, b.climbs ? 1 : 1 + (int) (Math.max(0.0, gap(box, b) - 0.5) / WALK));
            best = Math.min(best, ticks + b.left);
        }
        return best;
    }

    private int flies(HopNode node) {
        int flight = flight(node.y, node.vy);
        int[] from = node.before != null && node.before.near != null && node.kind == HopNode.Kind.FLY ? node.before.near : every;
        int[] near = new int[from.length];
        int count = 0;
        int best = NEVER;
        for (int id : from) {
            Spot b = spots.get(id);
            int ticks = b.left < NEVER ? ticks(node, b, flight) : NEVER;
            if (ticks < NEVER) {
                near[count++] = id;
                best = Math.min(best, ticks + b.left);
            }
        }
        node.near = Arrays.copyOf(near, count);
        return best;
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

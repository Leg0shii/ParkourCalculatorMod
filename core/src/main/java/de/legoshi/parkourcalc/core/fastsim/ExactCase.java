package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

final class ExactCase implements Cloneable {

    static final double GOAL_TOLERANCE = 1.0e-4;
    private static final double BESIDE = 0.31;

    final FastWorld world;
    final FastWorld[] timeline;
    ExactWorldsModes modes;
    final FastPlayer start;
    final ProofSearch.Goal goal;
    final int horizon;
    final List<FastWorld> worlds;
    final ProofMap map;
    final ProofReach reach;
    final ProofLiquids liquids;
    final double[] region;
    final double[] heights;
    private static final double DEEPER = 12.0;

    final double margin;
    private static final double MOST_DISTANT = 250000.0;
    final boolean leavesWorld;
    private final double deepest;
    private final double highest;
    private Boolean enclosed;
    private static final int MOST_COLUMNS = 3000;
    private static final double ICE = 0.8918;
    private static final int OUTSIDE = 5;
    private static final double UNDER = 4.0;
    final String beyond;
    private static final double HEAD = 0.85;
    private final ExactBlocksEffects effects;
    private double[] out;
    private double[] back;
    final double length;
    final double mapSeconds;
    final double seconds;

    ExactCase(FastWorld[] allTimes, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, boolean mapped) {
        this(allTimes, world, start, goal, horizon, mapped, null, null);
    }

    ExactCase(FastWorld[] allTimes, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, boolean mapped, ExactWorldsModes modes) {
        this(allTimes, world, start, goal, horizon, mapped, modes, null);
    }

    ExactCase(FastWorld[] allTimes, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, boolean mapped, ExactWorldsModes modes, BooleanSupplier stop) {
        this(allTimes, world, start, goal, horizon, mapped, modes, stop, null);
    }

    ExactCase(FastWorld[] allTimes, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, boolean mapped, ExactWorldsModes modes, BooleanSupplier stop, IntSupplier above) {
        this(allTimes, world, start, goal, horizon, mapped, modes, stop, above, null);
    }

    ExactCase(FastWorld[] allTimes, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, boolean mapped, ExactWorldsModes modes, BooleanSupplier stop, IntSupplier above, double[] frame) {
        this.modes = modes;
        long begin = System.nanoTime();
        this.world = world;
        this.start = start.copy();
        this.goal = goal;
        this.horizon = horizon;
        timeline = allTimes == null ? null : Arrays.copyOf(allTimes, Math.min(allTimes.length, horizon + 1));
        worlds = ExactWorlds.distinct(allTimes, world, modes == null ? null : modes.others(), horizon + 1);
        FastWorld any = worlds.get(0);
        effects = ExactBlocksEffects.of(start, world);
        deepest = Math.min(start.posY, goal.y) - depth(Math.max(0.0, start.posY - goal.y), start.motionY, horizon, effects.climb);
        highest = Math.max(start.posY, goal.y) + height(Math.abs(start.motionY), horizon, effects.climb);
        double low = Math.max(any.minY(), deepest - 2.0);
        double high = Math.min(any.maxY(), highest + 3.0);
        double half = ExactStart.half();
        double speed = ExactStart.speed(start);
        double gapX = gap(start.posX, goal.minX, goal.maxX);
        double gapZ = gap(start.posZ, goal.minZ, goal.maxZ);
        check(stop);
        length = farthest(speed, low, high, stop) + half;
        if (half > 0.0) {
            out = out.clone();
            for (int n = 0; n < out.length; n++) out[n] += half;
        }
        String elsewhere = deepest - 1.0 < ExactWorlds.known(any) ? "below" : sidesTouched(any) ? "side" : "";
        boolean over = highest > any.maxY() - HEAD;
        boolean under = over && elsewhere.isEmpty() && mapped && horizon < (above == null ? above(worlds, start, goal, horizon, stop) : above.getAsInt());
        beyond = !elsewhere.isEmpty() ? elsewhere : over && !under ? "above" : "";
        leavesWorld = !beyond.isEmpty();
        margin = margin(length, Math.max(0.0, gapX - half), Math.max(0.0, gapZ - half)) + half;
        double[] wide = clip(around(margin, low, high), frame);
        long before = System.nanoTime();
        map = mapped ? new ProofMap(worlds, wide, goal, start, stop) : null;
        if (map != null) {
            map.limit(horizon, new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0,
                    ExactStart.set(start)));
        }
        check(stop);
        mapSeconds = (System.nanoTime() - before) / 1e9;
        reach = new ProofReach(worlds, wide, goal.y, GOAL_TOLERANCE, horizon + 2, map, effects);
        if (modes != null) modes.prepare(wide, reach, goal, map != null ? map.fastest : Math.max(speed, effects.iceSpeed), horizon);
        heights = map == null ? reach.heights(horizon, start.posY, start.motionY, start.onGround)
                : new double[] {Math.min(Math.min(map.bounds()[1], map.lowStart), Math.min(start.posY, goal.y)), map.top(), 0};
        check(stop);
        ProofLiquids wet = new ProofLiquids(worlds, wide, goal, reach, start, horizon, map == null || map.slimes() > 0, map);
        liquids = wet.size() > 0 ? wet : null;
        if (map != null) map.ready();
        if (modes != null) modes.between(map, start, map != null ? map.fastest : Math.max(speed, effects.iceSpeed));
        double bottom = liquids != null && map == null ? Math.min(heights[0], low) : heights[0];
        double floor = Math.floor(bottom) - 2.0;
        if (map != null) floor = Math.min(floor, Math.max(Math.floor(low), floor - DEEPER));
        region = clip(around(margin, floor, Math.ceil(liquids != null && map == null ? high : heights[1]) + 3.0), frame);
        if (under) region[4] = Math.min(region[4], any.maxY() - 1.0);
        seconds = (System.nanoTime() - begin) / 1e9;
    }

    private double farthest(double speed, double low, double high, BooleanSupplier stop) {
        double[] dry = ways(over("stone", 0.6F), speed);
        double[] late = ways(over("stone", 0.6F), Math.max(speed, effects.iceSpeed));
        double reach = dry[horizon] + ExactStart.half();
        List<int[]> columns = new ArrayList<int[]>();
        for (FastWorld w : worlds) {
            int x0 = Math.max(w.minX(), (int) Math.floor(Math.min(start.posX - reach, goal.minX - late[horizon])) - 1);
            int x1 = Math.min(w.maxX(), (int) Math.floor(Math.max(start.posX + reach, goal.maxX + late[horizon])) + 1);
            int z0 = Math.max(w.minZ(), (int) Math.floor(Math.min(start.posZ - reach, goal.minZ - late[horizon])) - 1);
            int z1 = Math.min(w.maxZ(), (int) Math.floor(Math.max(start.posZ + reach, goal.maxZ + late[horizon])) + 1);
            for (int x = x0; x <= x1; x++) {
                check(stop);
                for (int z = z0; z <= z1; z++) if (slides(w, x, z, low, high, false)) columns.add(new int[] {x, z});
            }
        }
        out = dry;
        back = late;
        if (columns.isEmpty()) return dry[horizon];
        boolean ice = false;
        for (FastWorld w : worlds) {
            for (int x = w.minX(); x <= w.maxX() && !ice; x++) {
                check(stop);
                for (int z = w.minZ(); z <= w.maxZ() && !ice; z++) ice = slides(w, x, z, low, high, true);
            }
        }
        double top = Math.max(speed, ice ? effects.iceSpeed : effects.slimeSpeed);
        double[] fast = ways(ice ? over("ice", 0.98F) : over("slime", 0.8F), top);
        double[] home = ways(over("stone", 0.6F), top);
        int first = horizon + 1;
        for (int[] at : columns) first = Math.min(first, ticks(dry, fromStart(at)));
        out = dry.clone();
        for (int n = first + 1; n <= horizon; n++) out[n] = Math.max(dry[n], dry[first] + fast[n - first]);
        double[] slid = ways(ice ? over("ice", 0.98F) : over("slime", 0.8F), Math.max(speed, effects.iceSpeed));
        int near = horizon + 1;
        for (int[] at : columns) near = Math.min(near, ticks(late, toGoal(at)));
        back = late.clone();
        for (int n = near + 1; n <= horizon; n++) back[n] = Math.max(late[n], slid[n - near] + late[near]);
        int last = horizon + 1;
        for (int[] at : columns) {
            int back = ticks(home, toGoal(at));
            int there = Math.max(first, ticks(fast, fromStart(at)));
            if (there + back <= horizon) last = Math.min(last, back);
        }
        double most = dry[horizon];
        for (int n = first; n + last <= horizon; n++) {
            for (int k = last; n + k <= horizon; k++) most = Math.max(most, dry[n] + fast[horizon - n - k] + home[k]);
        }
        return most;
    }

    private static boolean slides(FastWorld w, int x, int z, double low, double high, boolean ice) {
        for (int y = Math.max(w.minY(), (int) Math.floor(low) - 2); y <= Math.min(w.maxY(), high + 3); y++) {
            BlockKind kind = w.at(x, y, z);
            if (kind.slipperiness > 0.9F || !ice && kind.has(BlockKind.SLIME)) return true;
        }
        return false;
    }

    private double fromStart(int[] at) {
        return Math.max(0.0, Math.hypot(beside(at[0], start.posX, start.posX), beside(at[1], start.posZ, start.posZ)) - ExactStart.half());
    }

    private double toGoal(int[] at) {
        return Math.hypot(beside(at[0], goal.minX, goal.maxX), beside(at[1], goal.minZ, goal.maxZ));
    }

    private static int ticks(double[] way, double gap) {
        for (int n = 0; n < way.length; n++) if (way[n] >= gap) return n;
        return way.length;
    }

    static int above(List<FastWorld> worlds, FastPlayer start, ProofSearch.Goal goal, int most, BooleanSupplier stop) {
        return above(worlds, start, goal, worlds.get(0).maxY() - HEAD, most, stop);
    }

    private static int above(List<FastWorld> worlds, FastPlayer start, ProofSearch.Goal goal, double level, int most, BooleanSupplier stop) {
        FastWorld any = worlds.get(0);
        double[] all = {any.minX(), any.minY(), any.minZ(), any.maxX(), any.maxY(), any.maxZ()};
        ProofMap map = new ProofMap(worlds, all, goal, start, stop);
        return map.over(level, most, new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0,
                ExactStart.set(start)));
    }

    private boolean sidesTouched(FastWorld w) {
        double[] there = {start.posX - w.minX() - 1.0, start.posZ - w.minZ() - 1.0, w.maxX() - start.posX, w.maxZ() - start.posZ};
        double[] home = {goal.minX - w.minX() - 1.0, goal.minZ - w.minZ() - 1.0, w.maxX() - goal.maxX, w.maxZ() - goal.maxZ};
        double[] outside = null;
        for (int a = 0; a < 4; a++) if (inTime(there[a], home[a])) return true;
        for (int a = 0; a < 4; a++) {
            if (out[horizon] < there[a]) continue;
            for (int b = 0; b < 4; b++) {
                if (a == b || back[horizon] < home[b]) continue;
                if (outside == null) outside = ways(over("ice", 0.98F), Math.max(Math.hypot(start.motionX, start.motionZ), effects.iceSpeed));
                if (roundInTime(there[a], there[b], home[b], outside)) return true;
            }
        }
        return false;
    }

    private boolean roundInTime(double there, double corner, double home, double[] outside) {
        for (int n = 0; n <= horizon; n++) {
            if (out[n] < there) continue;
            int left = horizon - n - ticks(outside, Math.max(0.0, corner - out[n]));
            if (left >= 0 && back[left] >= home) return true;
        }
        return false;
    }

    private double[] ways(ProofReach table, double speed) {
        double[] out = new double[horizon + 1];
        for (int n = 1; n <= horizon; n++) out[n] = table.farthest(n, speed);
        return out;
    }

    private boolean inTime(double there, double home) {
        for (int n = 0; n <= horizon; n++) if (out[n] >= there && back[horizon - n] >= home) return true;
        return false;
    }

    private static double beside(int block, double low, double high) {
        return Math.max(0.0, Math.max(block - BESIDE - high, low - block - 1 - BESIDE));
    }

    private ProofReach over(String name, float slipperiness) {
        FastWorld world = new FastWorld(0, 0, 0, 0, 0, 0);
        world.set(0, 0, 0, BlockKind.of("minecraft:" + name, 0, slipperiness, new double[] {0, 0, 0, 1, 1, 1}));
        return new ProofReach(Collections.singletonList(world), new double[6], 0.0, GOAL_TOLERANCE, 0, null, effects);
    }

    private static void check(BooleanSupplier stop) {
        if (stop != null && stop.getAsBoolean()) throw new CancellationException();
    }

    static double height(double speed, int ticks, double climb) {
        double up = 0.0;
        double rise = speed;
        double highest = 0.0;
        for (int n = 1; n <= ticks; n++) {
            up += Math.max(climb, rise);
            rise = (rise - 0.08D) * 0.9800000190734863D;
            double down = 0.0;
            double v = 0.0;
            for (int left = ticks - n; left > 0; left--) {
                v = (v - 0.08D) * 0.9800000190734863D;
                down -= v;
            }
            highest = Math.max(highest, Math.min(up, down));
        }
        return highest;
    }

    static double depth(double fall, double speed, int ticks, double climb) {
        double v = Math.min(speed, 0.0);
        double down = 0.0;
        double deepest = 0.0;
        for (int n = 1; n < ticks; n++) {
            v = (v - 0.08D) * 0.9800000190734863D;
            down -= v;
            double up = 0.0;
            double rise = -v;
            for (int left = ticks - n; left > 0; left--) {
                up += Math.max(climb, rise);
                rise = (rise - 0.08D) * 0.9800000190734863D;
            }
            deepest = Math.max(deepest, Math.min(down - fall, up));
        }
        return deepest;
    }

    ExactCase(FastWorld[] allTimes, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, double[] inside) {
        long begin = System.nanoTime();
        modes = null;
        this.world = world;
        this.start = start.copy();
        this.goal = goal;
        this.horizon = horizon;
        timeline = allTimes == null ? null : Arrays.copyOf(allTimes, Math.min(allTimes.length, horizon + 1));
        worlds = ExactWorlds.distinct(allTimes, world, null, horizon + 1);
        map = null;
        mapSeconds = 0.0;
        effects = ExactBlocksEffects.of(start, world);
        reach = new ProofReach(worlds, inside, goal.y, GOAL_TOLERANCE, horizon + 2, null, effects);
        heights = new double[] {inside[1], inside[4], 0.0};
        liquids = null;
        region = inside;
        deepest = Double.NEGATIVE_INFINITY;
        highest = inside[4];
        enclosed = false;
        margin = 0.0;
        length = 0.0;
        beyond = "";
        leavesWorld = false;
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

    private static double[] clip(double[] box, double[] frame) {
        if (frame == null) return box;
        for (int k = 0; k < 3; k++) {
            box[k] = Math.max(box[k], frame[k]);
            box[k + 3] = Math.min(box[k + 3], frame[k + 3]);
        }
        return box;
    }

    static double margin(double length, double gapX, double gapZ) {
        double x = Math.sqrt(Math.max(0.0, length * length - gapZ * gapZ)) - gapX;
        double z = Math.sqrt(Math.max(0.0, length * length - gapX * gapX)) - gapZ;
        return Math.max(0.0, Math.max(x, z)) / 2.0 + 1.0;
    }

    private static double gap(double at, double low, double high) {
        return Math.max(0.0, Math.max(low - at, at - high));
    }

    ExactCase with(ExactWorldsModes own) {
        try {
            ExactCase out = (ExactCase) clone();
            out.modes = own;
            return out;
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    String unseen() {
        String sides = new ExactWorlds(timeline, world, horizon).unseen(region);
        if (sides.isEmpty() && !leavesWorld) return "";
        if (enclosed()) return "";
        return sides.isEmpty() ? "far " + beyond : sides;
    }

    private List<int[]> columns() {
        FastWorld any = worlds.get(0);
        double low = Math.max(any.minY(), deepest - 2.0);
        double high = Math.min(any.maxY(), highest + 3.0);
        List<int[]> out = new ArrayList<int[]>();
        for (int x = any.minX(); x <= any.maxX(); x++) {
            for (int z = any.minZ(); z <= any.maxZ(); z++) {
                boolean slides = false;
                for (FastWorld w : worlds) slides |= slides(w, x, z, low, high, false);
                if (slides) out.add(new int[] {x, z});
                if (out.size() > MOST_COLUMNS) return null;
            }
        }
        return out;
    }

    private boolean tooFar(List<double[]> outs, List<double[]> ins) {
        if (outs.isEmpty() || ins.isEmpty()) return true;
        List<int[]> columns = columns();
        if (columns == null) return false;
        double speed = ExactStart.speed(start);
        double half = ExactStart.half();
        double[] dry = ways(over("stone", 0.6F), speed);
        double top = Math.max(speed, frozen() ? effects.iceSpeed : effects.slimeSpeed);
        double most = Math.max(speed, effects.iceSpeed);
        double[] left = left(ways(over("stone", 0.6F), top));
        int many = columns.size();
        double[] close = new double[many];
        double[] enter = new double[many];
        int[] from = new int[many];
        for (int i = 0; i < many; i++) {
            int[] at = columns.get(i);
            close[i] = near(at, outs);
            enter[i] = near(at, ins);
            from[i] = ticks(dry, fromStart(at));
        }
        spread(columns, left, from);
        double begin = Double.POSITIVE_INFINITY;
        double end = Double.POSITIVE_INFINITY;
        for (double[] r : outs) begin = Math.min(begin, Math.hypot(gap(start.posX, r[0], r[1]), gap(start.posZ, r[2], r[3])) - half);
        for (double[] r : ins) {
            end = Math.min(end, Math.hypot(apart(r[0], r[1], goal.minX, goal.maxX), apart(r[2], r[3], goal.minZ, goal.maxZ)));
        }
        int there = ticks(dry, begin);
        for (int i = 0; i < many; i++) there = Math.min(there, from[i] + ticks(left, close[i]));
        double quick = top;
        for (int m = 0; there + m <= horizon; m += OUTSIDE) {
            for (int i = 0; i < OUTSIDE; i++) quick = Math.min(most, (quick + effects.jumpPush) * ICE);
            double[] own = ways(over("stone", 0.6F), Math.max(top, quick));
            double[] after = left(own);
            int[] home = new int[many];
            for (int i = 0; i < many; i++) home[i] = ticks(after, toGoal(columns.get(i)));
            spread(columns, after, home);
            int back = ticks(own, end);
            for (int i = 0; i < many; i++) back = Math.min(back, ticks(own, enter[i]) + home[i]);
            if (Boolean.getBoolean("pkc.case.edge")) System.out.println("EDGE there " + there + " outside " + m + " back " + back + " of " + horizon + " rims " + outs.size() + " " + ins.size() + " apart " + begin + " " + end);
            if (there + m + back <= horizon) return false;
        }
        return true;
    }

    private double near(int[] column, List<double[]> rims) {
        double best = Double.POSITIVE_INFINITY;
        for (double[] r : rims) best = Math.min(best, Math.hypot(beside(column[0], r[0], r[1]), beside(column[1], r[2], r[3])));
        return best;
    }

    private double[] left(double[] way) {
        double[] out = way.clone();
        for (int n = 1; n <= horizon; n++) out[n] = way[1] + way[n - 1];
        return out;
    }

    private static double apart(double a0, double a1, double b0, double b1) {
        return Math.max(0.0, Math.max(a0 - b1, b0 - a1));
    }

    private boolean frozen() {
        for (FastWorld w : worlds) {
            for (int x = w.minX(); x <= w.maxX(); x++) {
                for (int z = w.minZ(); z <= w.maxZ(); z++) if (slides(w, x, z, w.minY(), w.maxY(), true)) return true;
            }
        }
        return false;
    }

    private static void spread(List<int[]> columns, double[] left, int[] time) {
        int many = time.length;
        boolean[] done = new boolean[many];
        for (int round = 0; round < many; round++) {
            int next = -1;
            for (int i = 0; i < many; i++) if (!done[i] && (next < 0 || time[i] < time[next])) next = i;
            if (time[next] >= left.length) return;
            done[next] = true;
            int[] a = columns.get(next);
            for (int i = 0; i < many; i++) {
                if (done[i]) continue;
                int[] b = columns.get(i);
                double gap = Math.hypot(Math.max(0.0, Math.abs(a[0] - b[0]) - 1 - 2 * BESIDE), Math.max(0.0, Math.abs(a[1] - b[1]) - 1 - 2 * BESIDE));
                time[i] = Math.min(time[i], time[next] + ticks(left, gap));
            }
        }
    }

    private boolean enclosed() {
        if (enclosed == null) {
            enclosed = false;
            double tall = highest;
            for (double cell : ExactWorldsEdge.CELLS) {
                double there = ExactWorldsEdge.nearest(worlds, start, out[horizon], deepest, highest, cell);
                enclosed = !inTime(there, 0.0);
                if (enclosed) break;
                double here = ExactWorldsEdge.nearest(worlds, goal, back[horizon], deepest, highest, cell);
                enclosed = !inTime(there, here);
                double level = worlds.get(0).maxY() - UNDER;
                if (!enclosed && tall > level && horizon < above(worlds, start, goal, level, horizon, () -> false)) tall = level;
                if (!enclosed) enclosed = tooFar(ExactWorldsEdge.rims(worlds, start, deepest, tall, cell), ExactWorldsEdge.rims(worlds, goal, deepest, highest, cell));
                if (enclosed) break;
            }
        }
        return enclosed;
    }

    double deepest() {
        return deepest;
    }

    ProofRules rules() {
        ProofRules rules = new ProofRules(timeline, world, region, start, modes);
        rules.unsupported |= distant();
        return rules;
    }

    private boolean distant() {
        return Math.min(region[0], region[2]) < -MOST_DISTANT || Math.max(region[3], region[5]) > MOST_DISTANT;
    }

    ProofNode first(ProofRules rules, boolean box, boolean paired, ExactSetShape shape) {
        ProofSet at = ExactStart.top != null ? ExactStart.set(shape, box) : box ? ProofBox.at(start.posX, start.posZ, start.motionX, start.motionZ)
                : ProofSet.point(shape, start.posX, start.posZ, start.motionX, start.motionZ, paired);
        return new ProofNode(0, start.posY, start.motionY, start.onGround, rules.cellX(start), rules.cellZ(start), ProofNode.gait(start), at,
                ExactStart.top == null ? null : ExactStart.top.tile(world));
    }
}

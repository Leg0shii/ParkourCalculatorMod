package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

public final class HopSearch {

    private static final double WIDE = 6.0;
    private static final double DEEP = 3.0;
    private static final double TALL = 3.0;
    private static final int TWINS = 2;

    public interface Found {
        boolean at(int[] keys, float[] yaws, FastPlayer end);
    }

    private final FastWorld[] worlds;
    private final Map<FastWorld, HopScene> scenes = new IdentityHashMap<FastWorld, HopScene>();
    private final HopTree tree;
    private final HopGuide guide;
    private final HopPath path;
    private Found found;
    private BooleanSupplier ends;
    @SuppressWarnings("unchecked")
    private final ArrayDeque<HopNode>[] open = new ArrayDeque[HopDesk.MOST + 1];
    private final Map<List<Object>, List<HopNode>> states = new HashMap<List<Object>, List<HopNode>>();
    private int first = HopDesk.MOST;
    private int limit = HopDesk.MOST;
    public long grown;
    public long checked;
    public long closed;
    public long finals;

    public HopSearch(FastWorld[] worlds, FastPlayer start, HopGoal goal, BooleanSupplier stopped, Found found) {
        this(worlds, start, goal);
        ends = stopped;
        this.found = found;
    }

    public HopSearch(FastWorld[] worlds, FastPlayer start, HopGoal goal) {
        this.worlds = worlds;
        double[] low = {Math.min(start.posX, goal.box[0]) - WIDE, Math.min(start.posY, goal.height) - DEEP, Math.min(start.posZ, goal.box[2]) - WIDE};
        double[] high = {Math.max(start.posX, goal.box[1]) + WIDE, Math.max(start.posY, goal.height) + TALL, Math.max(start.posZ, goal.box[3]) + WIDE};
        for (FastWorld world : worlds) {
            if (!scenes.containsKey(world)) {
                scenes.put(world, new HopScene(world, low, high, start));
            }
        }
        this.guide = new HopGuide(scenes.values(), goal, Movement189.jumpMotion(start.jumpBoost));
        this.tree = new HopTree(goal, start);
        this.path = new HopPath(this::scene, start, goal, () -> ends.getAsBoolean());
        put(tree.root(scene(0)));
    }

    private HopScene scene(int tick) {
        return scenes.get(worlds[Math.min(tick, worlds.length - 1)]);
    }

    public void shorterThan(int ticks) {
        limit = Math.min(limit, ticks);
    }

    public int firstPossibleTick() {
        return first;
    }

    public long solves() {
        return path.solves;
    }

    private void put(HopNode node) {
        int left = node.ends ? 0 : node.ground && node.pad == null ? 0 : guide.left(node);
        int sum = node.tick + left;
        if (node.before != null && !node.ends) {
            sum = Math.max(sum, node.before.score);
        }
        if (sum >= limit) {
            return;
        }
        node.score = sum;
        sum = Math.min(sum + node.late, open.length - 1);
        if (!node.ends && twins(node)) {
            return;
        }
        if (open[sum] == null) {
            open[sum] = new ArrayDeque<HopNode>();
        }
        open[sum].push(node);
        first = Math.min(first, sum);
    }

    private boolean twins(HopNode node) {
        List<HopNode> known = states.computeIfAbsent(node.state(), key -> new ArrayList<HopNode>());
        int same = 0;
        for (HopNode other : known) {
            same += !other.isShut() && node.shade.inside(other.shade) ? 1 : 0;
        }
        known.add(node);
        return same >= TWINS;
    }

    public interface Keys {
        boolean take(int[] keys, float[] yaws);
    }

    public boolean run(BooleanSupplier stopped, Keys taken) {
        ends = stopped;
        found = (keys, yaws, end) -> taken.take(keys, yaws);
        return run(stopped);
    }

    public boolean run(BooleanSupplier stopped) {
        while (!stopped.getAsBoolean()) {
            while (first < limit && (open[first] == null || open[first].isEmpty())) {
                first++;
            }
            if (first >= limit) {
                return true;
            }
            HopNode node = open[first].pop();
            if (node.isShut()) {
                continue;
            }
            if (node.ends) {
                finals++;
                if (!path.opens(node, null) || !path.opens(node, (keys, yaws, end) -> {
                    if (found.at(keys, yaws, end)) {
                        shorterThan(keys.length);
                    }
                })) {
                    if (stopped.getAsBoolean()) {
                        open[first].push(node);
                        return false;
                    }
                    blame(node);
                }
                continue;
            }
            if (node.fresh) {
                checked++;
                if (!path.opens(node, null)) {
                    if (stopped.getAsBoolean()) {
                        open[first].push(node);
                        return false;
                    }
                    closed++;
                    node.shut = true;
                    blame(node);
                    continue;
                }
            }
            grown++;
            tree.grow(node, scene(node.tick), this::put);
        }
        return false;
    }

    private void blame(HopNode node) {
        HopNode[] line = node.line();
        int last = node.tick;
        int fine = last - 1;
        while (fine > 0 && line[fine].sides == null) {
            fine--;
        }
        while (last - fine > 1) {
            int middle = (fine + last) / 2;
            if (path.opens(line[middle], null)) {
                fine = middle;
            } else {
                last = middle;
            }
        }
        line[last].shut = !ends.getAsBoolean();
    }
}

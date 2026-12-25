package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;

public final class HopSearch {

    private static final double WIDE = 6.0;
    private static final double TALL = 3.0;
    private static final int TIGHT = 6;
    private static final int MOST_TIMES = 4;
    private static final int TWINS = 2;
    private static final int MOST_TWINS = 4;
    private static final int WAITS = 2;
    private static final int DIVES = 4;

    public interface Found {
        boolean at(int[] keys, float[] yaws, FastPlayer end);
    }

    public interface Keys {
        boolean take(int[] keys, float[] yaws);
    }

    private final FastWorld[] worlds;
    private final Map<FastWorld, HopScene> scenes = new IdentityHashMap<FastWorld, HopScene>();
    private final HopTree tree;
    private final HopGuide guide;
    private final HopPath path;
    private Found found;
    private BooleanSupplier stopped;
    @SuppressWarnings("unchecked")
    private final ArrayDeque<HopNode>[] open = new ArrayDeque[3 * HopDesk.MOST];
    @SuppressWarnings("unchecked")
    private final PriorityQueue<HopNode>[] near = new PriorityQueue[HopDesk.MOST + 1];
    private int first = open.length;
    private int most;
    private int level;
    private int turn;
    private final Map<List<Object>, List<HopNode>> states = new HashMap<List<Object>, List<HopNode>>();
    private int limit = HopDesk.MOST;
    public long grown;
    public long checked;
    public long closed;
    public long ends;

    public HopSearch(FastWorld[] worlds, FastPlayer start, HopGoal goal, BooleanSupplier stopped, Found found) {
        this(worlds, start, goal);
        this.stopped = stopped;
        this.found = found;
    }

    public HopSearch(FastWorld[] worlds, FastPlayer start, HopGoal goal) {
        this.worlds = worlds;
        this.tree = new HopTree(goal, start);
        HopGuide best = null;
        for (int times = 1; times <= MOST_TIMES && (best == null || best.left(tree.root(scene(0))) >= HopGuide.NEVER); times *= 2) {
            best = guide(start, goal, times);
        }
        this.guide = best;
        this.path = new HopPath(this::scene, start, goal, () -> this.stopped.getAsBoolean());
        put(tree.root(scene(0)));
    }

    private HopGuide guide(FastPlayer start, HopGoal goal, int times) {
        double wide = WIDE * times;
        double tall = TALL * times;
        double[] low = {Math.min(start.posX, goal.box[0]) - wide, Math.min(start.posY, goal.height) - tall, Math.min(start.posZ, goal.box[2]) - wide};
        double[] high = {Math.max(start.posX, goal.box[1]) + wide, Math.max(start.posY, goal.height) + tall, Math.max(start.posZ, goal.box[3]) + wide};
        scenes.clear();
        for (FastWorld world : worlds) {
            if (!scenes.containsKey(world)) {
                scenes.put(world, new HopScene(world, low, high, start));
            }
        }
        return new HopGuide(scenes.values(), goal, Movement189.jumpMotion(start.jumpBoost), Movement189.sprintSpeed(start.speed, start.slowness), high[1], start.motionY, times == 1 ? 0.0 : HopRunup.PAST);
    }

    private HopScene scene(int tick) {
        return scenes.get(worlds[Math.min(tick, worlds.length - 1)]);
    }

    public void shorterThan(int ticks) {
        limit = Math.min(limit, ticks);
    }

    public int firstPossibleTick() {
        return Math.min(limit, first);
    }

    public long solves() {
        return path.solves;
    }

    private void put(HopNode node) {
        int left = node.ends ? 0 : guide.left(node);
        int sum = node.tick + left;
        if (node.before != null && !node.ends) {
            sum = Math.max(sum, node.before.score);
        }
        if (sum >= limit) {
            return;
        }
        node.score = sum;
        int same = node.ends ? 0 : same(node);
        if (same >= MOST_TWINS) {
            return;
        }
        node.late += same >= TWINS ? (same - TWINS + 1) * WAITS : 0;
        node.far = left;
        line(node);
    }

    private void line(HopNode node) {
        int place = place(node);
        if (open[place] == null) {
            open[place] = new ArrayDeque<HopNode>();
        }
        open[place].push(node);
        first = Math.min(first, place);
        if (near[node.far] == null) {
            near[node.far] = new PriorityQueue<HopNode>(Comparator.comparingInt((HopNode other) -> other.score + other.late).thenComparingInt(other -> -other.tick));
        }
        near[node.far].add(node);
        most = Math.max(most, node.far);
    }

    private int place(HopNode node) {
        return Math.min(node.score + node.late, open.length - 1);
    }

    private int same(HopNode node) {
        List<HopNode> known = states.computeIfAbsent(node.state(), key -> new ArrayList<HopNode>());
        int same = 0;
        for (HopNode other : known) {
            same += !other.isShut() && node.shade.inside(other.shade) ? 1 : 0;
        }
        known.add(node);
        return same;
    }

    private HopNode next() {
        HopNode node = turn++ % DIVES == 0 ? dive() : null;
        while (node == null && first < open.length) {
            node = open[first] == null ? null : open[first].poll();
            if (node == null) {
                first++;
            } else if (node.taken || node.score >= limit || place(node) != first) {
                node = null;
            }
        }
        return node;
    }

    private HopNode dive() {
        for (int tries = 0; tries <= most; tries++) {
            level = level <= 0 ? most : level - 1;
            while (near[level] != null && !near[level].isEmpty()) {
                HopNode node = near[level].poll();
                if (!node.taken && node.score < limit && !node.isShut()) {
                    return node;
                }
            }
        }
        return null;
    }

    public boolean run(BooleanSupplier stopped, Keys taken) {
        found = (keys, yaws, end) -> taken.take(keys, yaws);
        return run(stopped);
    }

    public boolean run(BooleanSupplier stopped) {
        this.stopped = stopped;
        while (!stopped.getAsBoolean()) {
            HopNode node = next();
            if (node == null) {
                return true;
            }
            if (node.isShut()) {
                continue;
            }
            int held = node.tight();
            if (held > node.held) {
                node.late += held - node.held;
                node.held = held;
                line(node);
                continue;
            }
            node.taken = true;
            if (node.ends) {
                ends++;
                int before = limit;
                boolean opens = path.opens(node, null) && path.opens(node, (keys, yaws, end) -> {
                    if (found.at(keys, yaws, end)) {
                        shorterThan(keys.length);
                    }
                });
                if (limit == before && !stopped.getAsBoolean()) {
                    HopNode tight = culprit(node, true);
                    tight.tight += TIGHT;
                }
                if (!opens && stopped.getAsBoolean()) {
                    return again(node);
                }
                if (!opens) {
                    blame(node);
                }
                continue;
            }
            if (node.fresh) {
                checked++;
                if (!path.opens(node, null)) {
                    if (stopped.getAsBoolean()) {
                        return again(node);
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

    private boolean again(HopNode node) {
        node.taken = false;
        line(node);
        return false;
    }

    private void blame(HopNode node) {
        HopNode culprit = culprit(node, false);
        culprit.shut = !stopped.getAsBoolean();
    }

    private HopNode culprit(HopNode node, boolean exact) {
        HopNode[] line = node.line();
        int last = node.tick;
        int fine = last - 1;
        while (fine > 0 && (exact || line[fine].sides == null)) {
            fine--;
        }
        while (last - fine > 1) {
            int middle = (fine + last) / 2;
            if (path.opens(line[middle], exact, null)) {
                fine = middle;
            } else {
                last = middle;
            }
        }
        return line[last];
    }
}

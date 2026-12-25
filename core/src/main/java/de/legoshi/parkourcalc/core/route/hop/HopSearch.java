package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;

public final class HopSearch {

    private static final int TIGHT = 6;
    private static final int MOST_TIMES = 4;
    private static final int TWINS = 2;
    private static final int MOST_TWINS = 4;
    private static final int WAITS = 2;
    private static final int DIVES = 4;
    private static final int LONG = 6000;
    private static final int HARD = 800;

    public interface Found {
        boolean at(int[] keys, float[] yaws, FastPlayer end);
    }

    public interface Keys {
        boolean take(int[] keys, float[] yaws);
    }

    private final FastWorld[] worlds;
    private final Map<FastWorld, HopScene> scenes = new IdentityHashMap<FastWorld, HopScene>();
    private final HopTree tree;
    private final HopScenes known;
    private final FastPlayer start;
    private final HopGuide rough;
    private HopGuide guide;
    private HopLeap.Effort effort;
    private boolean shorter;
    private final HopPath path;
    private Found found;
    private BooleanSupplier stopped;
    @SuppressWarnings("unchecked")
    private final PriorityQueue<HopNode>[] near = new PriorityQueue[HopDesk.MOST + 1];
    private int most;
    private int level;
    private int turn;
    private final boolean whole;
    private boolean learning;
    private final Map<List<Object>, List<HopNode>> states = new HashMap<List<Object>, List<HopNode>>();
    private HopTrail trail;
    private HopQueue open;
    private HopQueue learned;
    private int limit = HopDesk.MOST;
    public long grown;
    public long checked;
    public long closed;
    public long ends;

    public HopSearch(FastWorld[] worlds, FastPlayer start, HopGoal goal, BooleanSupplier stopped, Found found) {
        this(new HopScenes(), true, worlds, start, goal);
        this.stopped = stopped;
        this.found = found;
    }

    public HopSearch(HopScenes known, FastWorld[] worlds, FastPlayer start, HopGoal goal, BooleanSupplier stopped, Found found) {
        this(known, false, worlds, start, goal);
        this.stopped = stopped;
        this.found = found;
    }

    public HopSearch(FastWorld[] worlds, FastPlayer start, HopGoal goal) {
        this(new HopScenes(), true, worlds, start, goal);
    }

    private HopSearch(HopScenes known, boolean whole, FastWorld[] worlds, FastPlayer start, HopGoal goal) {
        this.whole = whole;
        this.worlds = worlds;
        this.known = known;
        this.start = start;
        this.tree = new HopTree(goal, start);
        HopGuide best = null;
        for (int times = 1; times <= MOST_TIMES && (best == null || best.aims() && best.left(tree.root(scene(0))) >= HopGuide.NEVER); times *= 2) {
            scenes.clear();
            best = known.guide(worlds, start, goal, scenes, times);
        }
        this.rough = best;
        this.guide = best;
        this.path = new HopPath(this::scene, start, goal, () -> this.stopped.getAsBoolean());
        begin();
    }

    private void begin(HopLeap.Effort next) {
        effort = next;
        learning = next == HopLeap.Effort.QUICK;
        guide = rough.exact(scenes.values(), start, tree.root(scene(0)), next, limit, stopped);
        begin();
    }

    private void begin() {
        trail = new HopTrail();
        open = new HopQueue(node -> node.score + node.late);
        learned = new HopQueue(node -> node.score + node.late + trail.late(node));
        states.clear();
        Arrays.fill(near, null);
        put(tree.root(scene(0)));
    }

    private HopScene scene(int tick) {
        return scenes.get(worlds[Math.min(tick, worlds.length - 1)]);
    }

    public void shorterThan(int ticks) {
        limit = Math.min(limit, ticks);
    }

    public int firstPossibleTick() {
        return Math.min(limit, open.first());
    }

    public int provenTicks() {
        return Math.min(limit, open.least());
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
        node.home = node.home();
        int same = node.ends ? 0 : same(node);
        if (same >= MOST_TWINS) {
            return;
        }
        node.late += same >= TWINS ? (same - TWINS + 1) * WAITS : 0;
        node.far = left;
        line(node);
    }

    private void line(HopNode node) {
        open.push(node);
        if (learning) {
            learned.push(node);
        }
        if (near[node.far] == null) {
            near[node.far] = new PriorityQueue<HopNode>(Comparator.comparingInt((HopNode other) -> other.score + other.late).thenComparingInt(other -> -other.tick));
        }
        near[node.far].add(node);
        most = Math.max(most, node.far);
    }

    private int same(HopNode node) {
        List<HopNode> known = states.computeIfAbsent(node.state(), key -> new ArrayList<HopNode>());
        int same = 0;
        for (int i = 0; i < known.size() && same < MOST_TWINS; i++) {
            same += node.shade.inside(known.get(i).shade) && !known.get(i).isShut() ? 1 : 0;
        }
        if (same < MOST_TWINS) {
            known.add(node);
        }
        return same;
    }

    private HopNode next() {
        turn++;
        HopNode node = turn % DIVES == 1 ? dive() : null;
        if (node == null && learning) {
            node = learned.poll(limit);
        }
        return node == null ? open.poll(limit) : node;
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
            if (whole && checked >= HARD && (effort == null || !shorter && limit < HopDesk.MOST)) {
                shorter = limit < HopDesk.MOST;
                begin(shorter ? HopLeap.Effort.CLOSE : HopLeap.Effort.QUICK);
            }
            HopNode node = next();
            boolean spent = effort == HopLeap.Effort.QUICK && (node == null || checked >= LONG) || effort == HopLeap.Effort.CLOSE && open.first() >= limit;
            if (spent) {
                begin(HopLeap.Effort.SURE);
                continue;
            }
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
                boolean passes = path.opens(node, null);
                boolean opens = passes && path.opens(node, (keys, yaws, end) -> {
                    if (found.at(keys, yaws, end)) {
                        shorterThan(keys.length);
                        learning = false;
                    }
                });
                if ((passes || !whole) && limit == before && !stopped.getAsBoolean()) {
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
            if (learning) {
                trail.reached(node);
                trail.tried(node);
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
        while (fine > 0 && (exact || line[fine].sides == null && !line[fine].vague)) {
            fine--;
        }
        while (last - fine > 1) {
            int middle = (fine + last) / 2;
            if (!path.isBlamed(line[middle], exact)) {
                fine = middle;
            } else {
                last = middle;
            }
        }
        return line[last];
    }
}

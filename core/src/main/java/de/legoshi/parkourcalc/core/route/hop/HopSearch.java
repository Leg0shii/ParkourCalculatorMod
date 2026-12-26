package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.stream.Stream;

public final class HopSearch {

    private static final int TIGHT = 6;
    private static final int MOST_TIMES = 4;
    private static final int TWINS = 2;
    private static final int MOST_TWINS = 4;
    private static final int WIDE_TWINS = 12;
    private static final int WAITS = 2;
    private static final int DIVES = 4;
    private static final int ODDITY = 8;
    private static final int PLAIN = 2;
    private static final int PLAIN_FROM = 1000;
    private static final int TIE_DIVES = 16;
    private static final int MOST_DOUBT = 12;
    private static final int LONG = 6000;
    private static final int PARTS = 4;
    private static final int HARD = 800;
    private static final long RECENT = 4000;
    private static final int EARLY = 150;
    private static final int LATER = 4;
    private static final long WAIT_NANOS = 100_000L;
    private static final long IDLE_NANOS = 2_000_000L;
    private static final double CLOSER = 0.25;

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
    private final HopGoal goal;
    private final HopGuide rough;
    private final HopGuide strict;
    private volatile HopGuide guide;
    private volatile HopGuide order;
    private HopLeap.Effort effort;
    private final Hand first;
    private Found found;
    private volatile BooleanSupplier stopped;
    private volatile RouteEngine.Tries tries = RouteEngine.Tries.NONE;
    private int[] lead = new int[0];
    private float[] turns = new float[0];
    private volatile boolean over;
    private volatile boolean spent;
    private boolean sharpens;
    private int due = EARLY;
    private long began;
    private long searched;
    private int least;
    private boolean empty;
    private volatile boolean wide;
    private long widened;
    private final PriorityQueue<HopNode> finished = new PriorityQueue<HopNode>(Comparator.comparingInt(HopNode::rank));
    private long worked;
    private long finishing;
    private final Set<HopNode> busy = new HashSet<HopNode>();
    @SuppressWarnings("unchecked")
    private final PriorityQueue<HopNode>[] near = new PriorityQueue[HopDesk.MOST + 1];
    private int most;
    private int level;
    private int turn;
    private final boolean whole;
    private boolean learning;
    private final Map<List<Object>, List<HopNode>> states = new HashMap<List<Object>, List<HopNode>>();
    private final List<HopNode> twins = new ArrayList<HopNode>();
    private HopTrail trail;
    private HopQueue open;
    private HopQueue learned;
    private HopQueue plain;
    private volatile int limit = HopDesk.MOST;
    private int ties;
    private volatile int size;
    public long grown;
    public long checked;
    public long closed;
    public long ends;

    public HopSearch(FastWorld[] worlds, FastPlayer start, HopGoal goal, BooleanSupplier stopped, Found found) {
        this(new HopScenes(), true, worlds, start, goal);
        this.stopped = stopped;
        this.found = found;
    }

    public HopSearch(HopScenes known, boolean whole, FastWorld[] worlds, FastPlayer start, HopGoal goal, BooleanSupplier stopped, Found found) {
        this(known, whole, worlds, start, goal);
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
        this.goal = goal;
        this.tree = new HopTree(goal, start);
        HopGuide best = null;
        int width = 1;
        for (int times = 1; times <= MOST_TIMES && (best == null || best.aims() && best.left(tree.root(scene(0))) >= HopGuide.NEVER); times *= 2) {
            scenes.clear();
            best = known.guide(worlds, start, goal, scenes, times, HopRunup.PAST);
            width = times;
        }
        this.rough = best;
        this.strict = known.guide(worlds, start, goal, scenes, width, 0.0);
        this.wide = !whole;
        this.guide = wide ? rough : strict;
        this.order = strict;
        this.first = new Hand(() -> true);
        begin();
    }

    public void tells(RouteEngine.Tries tries) {
        tells(tries, new int[0], new float[0]);
    }

    public void tells(RouteEngine.Tries tries, int[] keys, float[] yaws) {
        lead = keys;
        turns = yaws;
        this.tries = tries;
    }

    private void begin(HopLeap.Effort next) {
        long now = System.nanoTime();
        long until = whole ? Long.MAX_VALUE : now + searched + now - began;
        boolean orders = !whole && next == HopLeap.Effort.QUICK;
        HopGuide sharp = (orders || !wide ? strict : rough).exact(scenes.values(), start, tree.root(scene(0)), next, limit, () -> stopped.getAsBoolean() || System.nanoTime() > until);
        synchronized (this) {
            effort = next;
            due = System.nanoTime() > until ? due * LATER : Integer.MAX_VALUE;
            learning = whole && next == HopLeap.Effort.QUICK && limit == HopDesk.MOST;
            order = orders ? sharp : order;
            guide = orders ? new HopGuide(rough) : sharp;
            sharpens = false;
            begin();
        }
    }

    private void begin() {
        trail = new HopTrail();
        open = new HopQueue(node -> node.rank());
        learned = new HopQueue(node -> node.rank() + trail.late(node));
        plain = new HopQueue(node -> node.rank() + ODDITY * node.odd);
        states.clear();
        twins.clear();
        size = 0;
        finished.clear();
        Arrays.fill(near, null);
        HopNode root = tree.root(scene(0));
        root.far = root.ends ? 0 : guide.left(root);
        least = root.far;
        put(root);
    }

    private HopScene scene(int tick) {
        return scenes.get(worlds[Math.min(tick, worlds.length - 1)]);
    }

    public int size() {
        return size;
    }

    public synchronized void shorterThan(int ticks) {
        limit = Math.min(limit, ticks);
    }

    synchronized void takesTies(int most) {
        ties = most;
    }

    private int mostTwins() {
        return wide ? WIDE_TWINS : MOST_TWINS;
    }

    private int bar() {
        return ties > 0 && limit < HopDesk.MOST ? limit + 1 : limit;
    }

    public synchronized int firstPossibleTick() {
        return possible(open.first());
    }

    public synchronized int provenTicks() {
        return possible(open.least());
    }

    private int possible(int waiting) {
        return Math.min(limit, sharpens ? least : Stream.concat(busy.stream(), finished.stream()).mapToInt(node -> node.score).reduce(waiting, Math::min));
    }

    private void put(HopNode node) {
        int sum = node.tick + node.far;
        if (node.before != null && !node.ends) {
            sum = Math.max(sum, node.before.score);
        }
        if (sum >= bar()) {
            return;
        }
        node.score = sum;
        node.home = node.home();
        int same = node.ends ? 0 : same(node);
        if (same >= mostTwins()) {
            if (wide) {
                twins.add(node);
                size++;
            }
            return;
        }
        node.late += same >= TWINS ? (same - TWINS + 1) * WAITS : 0;
        line(node);
    }

    private void line(HopNode node) {
        empty = false;
        size++;
        open.push(node);
        if (wide) {
            plain.push(node);
        }
        if (learning) {
            learned.push(node);
        }
        int at = Math.min(HopDesk.MOST, node.far + node.doubt);
        if (near[at] == null) {
            near[at] = new PriorityQueue<HopNode>(Comparator.comparingInt((HopNode other) -> other.rank()).thenComparingInt(other -> -other.tick));
        }
        near[at].add(node);
        most = Math.max(most, at);
    }

    private int same(HopNode node) {
        List<HopNode> known = states.computeIfAbsent(node.state(), key -> new ArrayList<HopNode>());
        int same = 0;
        for (int i = 0; i < known.size() && same < mostTwins(); i++) {
            same += known.get(i).home.tick <= node.home.tick && node.shade.inside(known.get(i).shade) && !known.get(i).isShut() ? 1 : 0;
        }
        if (same < mostTwins()) {
            known.add(node);
        }
        return same;
    }

    private HopNode next() {
        boolean owes = checked >= HARD && 2 * finishing > worked;
        HopNode first = owes ? null : rested();
        for (HopNode node = first == null ? queued() : null; node != null; node = queued()) {
            if (!node.rests && !(node.ends && owes)) {
                return node;
            }
            if (!node.rests) {
                node.rests = true;
                finished.add(node);
            }
        }
        return first == null ? rested() : first;
    }

    private HopNode rested() {
        HopNode node = finished.poll();
        while (node != null && node.score >= bar()) {
            node = finished.poll();
        }
        if (node != null) {
            node.rests = false;
        }
        return node;
    }

    private HopNode queued() {
        turn++;
        HopNode node = turn % DIVES == 1 ? dive(turn % TIE_DIVES == 1 ? bar() : limit) : null;
        if (node == null && wide && turn > PLAIN_FROM && turn % DIVES >= DIVES - PLAIN) {
            node = plain.poll(bar());
        }
        if (node == null && learning) {
            node = learned.poll(bar());
        }
        return node == null ? open.poll(bar()) : node;
    }

    private HopNode dive(int bar) {
        for (int tries = 0; tries <= most; tries++) {
            level = level <= 0 ? most : level - 1;
            while (near[level] != null && !near[level].isEmpty()) {
                HopNode node = near[level].poll();
                if (!node.taken && node.score < bar && !node.isShut()) {
                    return node;
                }
            }
        }
        return null;
    }

    public boolean run(BooleanSupplier stopped, IntSupplier hands, int most, Function<Runnable, Thread> crew, Keys taken) {
        found = (keys, yaws, end) -> taken.take(keys, yaws);
        return run(stopped, hands, most, crew);
    }

    private boolean run(BooleanSupplier stopped, IntSupplier hands, int most, Function<Runnable, Thread> crew) {
        List<Thread> others = new ArrayList<Thread>();
        begin(stopped);
        began = System.nanoTime();
        for (int i = 1; i < most; i++) {
            int before = i;
            others.add(crew.apply(new Hand(() -> hands.getAsInt() > before)));
        }
        try {
            first.run();
        } finally {
            over = true;
            others.forEach(HopSearch::join);
            searched += System.nanoTime() - began;
        }
        return spent;
    }

    public boolean run(BooleanSupplier stopped, Keys taken) {
        return run(stopped, () -> 1, 1, null, taken);
    }

    public boolean run(BooleanSupplier stopped) {
        return run(stopped, () -> 1, 1, null);
    }

    private void begin(BooleanSupplier ends) {
        Thread main = Thread.currentThread();
        over = false;
        stopped = () -> over || Thread.currentThread() == main && ends.getAsBoolean();
    }

    private static void join(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private synchronized HopLeap.Effort due() {
        HopLeap.Effort next = null;
        if (!sharpens && !whole && checked >= due) {
            next = HopLeap.Effort.QUICK;
        } else if (!sharpens && whole && effort == null && checked - widened >= HARD && limit == HopDesk.MOST) {
            next = HopLeap.Effort.QUICK;
        } else if (!sharpens && whole && effort != HopLeap.Effort.SURE && checked - widened >= HARD && (limit < HopDesk.MOST || empty && busy.isEmpty() || checked - widened >= LONG)) {
            next = HopLeap.Effort.SURE;
        }
        sharpens |= next != null;
        return next;
    }

    private synchronized HopNode take() {
        for (HopNode node = next(); node != null; node = next()) {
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
            busy.add(node);
            return node;
        }
        empty = true;
        if (busy.isEmpty() && !sharpens && (!whole || effort != HopLeap.Effort.QUICK)) {
            if (!twins.isEmpty()) {
                size -= twins.size();
                twins.forEach(this::line);
                twins.clear();
                return take();
            }
            if (!wide && limit == HopDesk.MOST) {
                wide = true;
                widened = checked;
                effort = null;
                guide = rough;
                begin();
                return take();
            }
            spent = true;
            over = true;
        }
        return null;
    }

    private synchronized void again(HopNode node) {
        node.taken = false;
        line(node);
    }

    private synchronized void put(HopNode node, List<HopNode> next, HopGuide by) {
        if (by != guide) {
            return;
        }
        if (learning) {
            trail.reached(node);
            trail.tried(node);
        }
        grown++;
        next.forEach(this::put);
    }

    private boolean lands(int[] keys, float[] yaws, FastPlayer end) {
        boolean tie = ties > 0 && keys.length == limit;
        if (keys.length >= limit && !tie || !found.at(keys, yaws, end) && !tie) {
            return false;
        }
        synchronized (this) {
            ties -= tie ? 1 : 0;
            shorterThan(keys.length);
            learning = false;
        }
        return true;
    }

    private final class Hand implements Runnable {

        private final HopPath path = new HopPath(HopSearch.this::scene, start, goal, () -> stopped.getAsBoolean());
        private final BooleanSupplier wanted;
        private HopGuide known;
        private HopGuide mine;
        private HopGuide orders;
        private double looked = Double.POSITIVE_INFINITY;

        private Hand(BooleanSupplier wanted) {
            this.wanted = wanted;
        }

        @Override
        public void run() {
            while (!stopped.getAsBoolean()) {
                boolean works = wanted.getAsBoolean();
                HopLeap.Effort next = works ? due() : null;
                HopNode node = works && next == null ? take() : null;
                if (next != null) {
                    begin(next);
                } else if (node == null) {
                    LockSupport.parkNanos(works ? WAIT_NANOS : IDLE_NANOS);
                } else {
                    long before = path.solves;
                    try {
                        visit(node);
                    } finally {
                        synchronized (HopSearch.this) {
                            worked += path.solves - before;
                            finishing += node.ends ? path.solves - before : 0;
                            if (worked > RECENT) {
                                worked /= 2;
                                finishing /= 2;
                            }
                            busy.remove(node);
                        }
                    }
                }
            }
        }

        private void visit(HopNode node) {
            if (node.ends) {
                ends(node);
                return;
            }
            if (node.fresh) {
                boolean opens = path.opens(node, null);
                if (!opens && stopped.getAsBoolean()) {
                    again(node);
                    return;
                }
                HopNode culprit = opens ? null : culprit(node, false);
                synchronized (HopSearch.this) {
                    checked++;
                    closed += opens ? 0 : 1;
                    node.shut |= !opens;
                    if (!opens) {
                        culprit.shut |= !stopped.getAsBoolean();
                        return;
                    }
                }
            }
            tells(node);
            HopGuide by = guide;
            if (by != known) {
                known = by;
                mine = new HopGuide(by);
                orders = whole ? mine : new HopGuide(order);
            }
            List<HopNode> next = new ArrayList<HopNode>();
            tree.grow(node, scene(node.tick), to -> {
                to.far = to.ends ? 0 : mine.left(to);
                to.doubt = to.ends || whole ? 0 : Math.max(0, Math.min(MOST_DOUBT, orders.left(to) - to.far));
                next.add(to);
            });
            put(node, next, by);
        }

        private void tells(HopNode node) {
            double least = tries.least();
            if (least <= 0.0) {
                return;
            }
            double[] box = node.shade.box();
            double[] aim = tries.aim();
            double far = tries.left(Math.max(box[0], Math.min(box[1], aim[0])), node.y, Math.max(box[2], Math.min(box[3], aim[1])));
            if (far >= least || !node.fresh && far > looked - CLOSER) {
                return;
            }
            if (!node.fresh) {
                looked = far;
                if (!path.opens(node, null)) {
                    return;
                }
            }
            double[][] places = path.places();
            double[] last = places == null ? null : places[node.tick];
            if (last != null && tries.left(last[0], last[1], last[2]) < tries.least()) {
                tries.take(lead, turns, places);
            }
        }

        private void ends(HopNode node) {
            boolean[] landed = {false};
            boolean passes = path.opens(node, null);
            HopNode tight = passes && whole ? stiff(node) : null;
            boolean opens = passes && (tight != null || path.opens(node, (keys, yaws, end) -> landed[0] |= lands(keys, yaws, end)));
            tight = tight == null && passes && !landed[0] && node.tick < limit && !stopped.getAsBoolean() ? culprit(node, true) : tight;
            if (!opens && stopped.getAsBoolean()) {
                again(node);
                return;
            }
            HopNode culprit = opens ? null : culprit(node, false);
            synchronized (HopSearch.this) {
                ends++;
                if (tight != null) {
                    tight.tight += TIGHT;
                }
                if (culprit != null) {
                    culprit.shut |= !stopped.getAsBoolean();
                }
            }
        }

        private HopNode stiff(HopNode node) {
            for (HopNode at = node.before; at != null; at = at.before) {
                if (at.tight > 0) {
                    return at;
                }
            }
            HopNode[] line = node.line();
            for (int part = 1; part < PARTS; part++) {
                HopNode at = line[node.tick * part / PARTS];
                if (path.isBlamed(at, true) && !stopped.getAsBoolean()) {
                    return culprit(at, true);
                }
            }
            return null;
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
}

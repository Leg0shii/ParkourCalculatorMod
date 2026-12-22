package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class PlanSearch {

    public static final class Config {
        public long maxWork = 60_000_000L;
        public int threads = 1;
        public long crewWork = Long.MAX_VALUE;
        public int maxTicks = 72;
        int leastTicks = 1;
        End end;
        public int extraTicks = 24;
        public int mostPlans = 3000;
        public long listWork = 400_000L;
        public int firstAttempts = 16;
        public int attemptGrowth = 4;
        public int mostStarts = 200;
        public int rounds = 7;
        public int mostTouches = 3;
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onRoute;
    }

    public static final class Result {
        public boolean covered;
        public boolean found;
        public int ticks = -1;
        public int[] keys;
        public float[] yaws;
        public int firstPossibleTick = -1;
        public long work;
        public long sims;
        public String note = "";
    }

    interface End {
        WindowRows.Target target();

        boolean finish(FastPlayer player, int tick);
    }

    private static final class Root {
        final FastPlayer start;
        final int offset;
        final int[] keys;
        final float[] yaws;
        final PlanMap map;
        final PlanDeadEnds deadEnds = new PlanDeadEnds();

        Root(FastPlayer start, int[] keys, float[] yaws, PlanMap map) {
            this.start = start;
            this.offset = keys.length;
            this.keys = keys;
            this.yaws = yaws;
            this.map = map;
        }
    }

    private static final class Level {
        final Root root;
        final int target;
        final int rank;
        final int extra;
        int listed;
        int left;
        int attempts;
        long work;
        boolean cut;
        final List<PlanCandidate> passed = new ArrayList<PlanCandidate>();

        Level(Root root, int target, int extra) {
            this.root = root;
            this.target = target;
            this.rank = target + extra;
            this.extra = extra;
        }

        double nearest() {
            double out = Double.MAX_VALUE;
            for (PlanCandidate c : passed) {
                out = Math.min(out, c.nearest());
            }
            return out;
        }
    }

    private static final int CLIMB_RANK = 4;
    private static final int SPARE_CLIMB_RANK = 3;
    private static final double PLACES = 50.0;
    private static final double SAME_HEIGHT = 1.0e-6;

    private enum Stage { MAP, LIST, SCREEN, SOLVE }

    private abstract static class Task {
        final Stage stage;
        final Level level;
        final int round;
        long order;

        Task(Stage stage, Level level, int round) {
            this.stage = stage;
            this.level = level;
            this.round = round;
        }

        abstract void run(PlanSolver solver, Replay replay);
    }

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final Config config;
    private final PriorityQueue<Task> queue = new PriorityQueue<Task>(64, Comparator.<Task>comparingInt(t -> t.round)
            .thenComparingInt(t -> t.level.rank).thenComparingLong(t -> t.order));
    private final List<Level> levels = new ArrayList<Level>();
    private final AtomicLong work = new AtomicLong();
    private final AtomicLong sims = new AtomicLong();
    private final AtomicLongArray nanos = new AtomicLongArray(Stage.values().length);
    private final AtomicInteger roots = new AtomicInteger();
    private final Result result = new Result();
    private volatile int limit;
    private volatile int firstPossibleTick = -1;
    private PlanMap map;
    private Root first;
    private final Set<List<Object>> grabs = ConcurrentHashMap.<List<Object>>newKeySet();
    private final Map<List<Object>, Integer> touches = new ConcurrentHashMap<List<Object>, Integer>();
    private PlanForward forward;
    private WindowScene scene;
    private long orders;
    private int running;
    private Throwable failure;

    public PlanSearch(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.origin = start.copy();
        this.goal = goal;
        this.config = config;
        this.limit = Math.min(config.maxTicks, WindowRollout.MAX_TICKS) + 1;
    }

    public synchronized void shorterThan(int ticks) {
        limit = Math.min(limit, ticks);
    }

    public int firstPossibleTick() {
        return firstPossibleTick;
    }

    public Result run() {
        long began = System.nanoTime();
        String gap = prepare();
        nanos.addAndGet(Stage.MAP.ordinal(), System.nanoTime() - began);
        result.covered = gap.isEmpty();
        if (result.covered) {
            search();
        }
        result.firstPossibleTick = firstPossibleTick;
        result.work = work.get() + (forward == null ? 0L : forward.work());
        result.sims = sims.get();
        result.note = result.covered ? describe() : "not covered: " + gap;
        return result;
    }

    private String prepare() {
        if (!goal.needsGround()) {
            return "goal in the air";
        }
        if ((origin.medium & ~Movement189.MEDIUM_LADDER) != 0 || origin.inWater || origin.inWeb) {
            return "start in a medium";
        }
        if (origin.speed != 0 || origin.slowness != 0 || origin.jumpBoost != 0) {
            return "movement effect";
        }
        map = new PlanMap(worldAt(0), origin, goal.region());
        if (origin.onGround && map.start < 0) {
            return "no ground under the start";
        }
        if (!map.hasGoal()) {
            return "no ground in the goal";
        }
        forward = new PlanForward(map, limit - 1, config.cancelled);
        firstPossibleTick = forward.seekGoal();
        return firstPossibleTick >= 0 ? "" : config.cancelled.getAsBoolean() ? "stopped" : "goal out of reach";
    }

    private void search() {
        FastPlayer low = origin.copy();
        FastPlayer high = origin.copy();
        AABB r = goal.region();
        low.posX = Math.min(low.posX, finite(r.min.x, low.posX));
        low.posY = Math.min(low.posY, finite(r.min.y, low.posY));
        low.posZ = Math.min(low.posZ, finite(r.min.z, low.posZ));
        high.posX = Math.max(high.posX, finite(r.max.x, high.posX));
        high.posY = Math.max(high.posY, finite(r.max.y, high.posY));
        high.posZ = Math.max(high.posZ, finite(r.max.z, high.posZ));
        first = new Root(origin, new int[0], new float[0], map);
        scene = new WindowScene(this::worldAt, new FastPlayer[]{low, high});
        for (int target = Math.max(config.leastTicks, firstPossibleTick); target < limit && target <= Math.max(config.leastTicks, firstPossibleTick) + config.extraTicks; target++) {
            Level level = new Level(first, target, 0);
            levels.add(level);
            add(listing(level, 0));
        }
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 1; i < config.threads; i++) {
            Thread t = new Thread(() -> work(false), "pkc-route-plan-" + i);
            t.setDaemon(true);
            t.start();
            crew.add(t);
        }
        work(true);
        boolean interrupted = false;
        for (Thread t : crew) {
            while (t.isAlive()) {
                try {
                    t.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (failure != null) {
            throw new IllegalStateException("plan search failed", failure);
        }
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }

    private FastWorld worldAt(int tick) {
        return timeline == null || timeline.length == 0 ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

    private boolean stopped() {
        return work.get() >= config.maxWork || config.cancelled.getAsBoolean();
    }

    private synchronized void add(Task task) {
        task.order = orders++;
        queue.add(task);
        notifyAll();
    }

    private synchronized Task take(boolean lead) {
        while (true) {
            if (!lead && work.get() >= config.crewWork) {
                return null;
            }
            if (failure != null || stopped()) {
                queue.clear();
                notifyAll();
                return null;
            }
            Task task = queue.poll();
            if (task != null) {
                if (task.level.target < limit) {
                    running++;
                    return task;
                }
                continue;
            }
            if (running == 0) {
                notifyAll();
                return null;
            }
            try {
                wait(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
    }

    private synchronized void finished(Throwable problem) {
        running--;
        if (problem != null && failure == null) {
            failure = problem;
        }
        notifyAll();
    }

    private void work(boolean lead) {
        final int[] current = {Integer.MAX_VALUE};
        Replay replay = new Replay();
        PlanSolver solver = new PlanSolver(scene, origin, config.end == null ? new WindowRows.Target(target()) : config.end.target(), replay,
                () -> current[0] >= limit || stopped());
        for (Task task = take(lead); task != null; task = take(lead)) {
            current[0] = task.level.target;
            replay.start(task.level);
            solver.startAt(task.level.root.start, task.level.root.offset);
            long workBefore = solver.work() + replay.ticks;
            long simsBefore = solver.sims() + replay.ticks;
            long began = System.nanoTime();
            Throwable problem = null;
            try {
                task.run(solver, replay);
            } catch (RuntimeException | Error e) {
                problem = e;
            }
            work.addAndGet(solver.work() + replay.ticks - workBefore);
            nanos.addAndGet(task.stage.ordinal(), System.nanoTime() - began);
            sims.addAndGet(solver.sims() + replay.ticks - simsBefore);
            finished(problem);
        }
    }

    private double[] target() {
        AABB r = goal.region();
        double wide = 1.0e6;
        return new double[]{finite(r.min.x, origin.posX - wide), finite(r.max.x, origin.posX + wide),
                finite(r.min.z, origin.posZ - wide), finite(r.max.z, origin.posZ + wide)};
    }

    private Task listing(final Level level, final int round) {
        return new Task(Stage.LIST, level, round) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                Root root = level.root;
                int ticks = level.target - root.offset;
                PlanTree tree = new PlanTree(root.map, forward.remaining(ticks), forward.remainingWithoutLadders(ticks), ticks, forward.climbs, root.deadEnds, grabs, config.mostPlans << round,
                        config.listWork << 2 * round, () -> level.target >= limit || stopped());
                tree.grow();
                work.addAndGet(tree.work());
                synchronized (level) {
                    level.work += tree.work();
                    level.cut = tree.cut;
                    List<PlanDraft> fresh = tree.plans.subList(Math.min(level.listed, tree.plans.size()), tree.plans.size());
                    level.listed = tree.plans.size();
                    level.left = fresh.size();
                    for (PlanDraft draft : fresh) {
                        add(screening(level, round, draft));
                    }
                    if (fresh.isEmpty()) {
                        attempts(level, round);
                    }
                }
                if (!tree.grabs.isEmpty()) {
                    int extra = level.extra + (tree.plans.isEmpty() ? 0 : SPARE_CLIMB_RANK);
                    Level near = new Level(root, level.target, extra);
                    Level far = new Level(root, level.target, extra + CLIMB_RANK);
                    for (PlanDraft draft : tree.grabs) {
                        (draft.climbsAgain ? far : near).left++;
                    }
                    for (PlanDraft draft : tree.grabs) {
                        add(screening(draft.climbsAgain ? far : near, round, draft));
                    }
                }
                if (round == 0 && root != first && level.target < firstPossibleTick + config.extraTicks) {
                    add(listing(new Level(root, level.target + 1, level.extra + (tree.plans.isEmpty() ? 1 : 0)), 0));
                }
            }
        };
    }

    private Task screening(final Level level, int round, final PlanDraft draft) {
        return new Task(Stage.SCREEN, level, round) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                boolean dead = level.root.deadEnds.covers(draft.path, 0, draft.ticks);
                WindowPlan plan = dead ? null : PlanCandidate.plan(draft, level.root.map, scene);
                PlanCandidate candidate = plan == null ? null : new PlanCandidate(plan, draft, level.root.map);
                boolean passes = candidate != null && solver.screen(candidate);
                int tick = passes || candidate == null ? -1 : solver.deadEnd(candidate);
                if (tick > 0) {
                    level.root.deadEnds.add(draft.path, tick);
                }
                synchronized (level) {
                    if (Boolean.getBoolean("pkc.dbg") && candidate != null && candidate.grab != null) System.out.println("DBG screen " + plan.text() + " target " + level.target + " enter " + candidate.grab.enter + " touch " + candidate.grab.touch + " sneaks " + candidate.grab.sneaks + " ladder " + candidate.grab.ladder + " ticks " + candidate.ticks + " y " + draft.trail[draft.ticks][2] + " miss " + candidate.miss);
                    if (passes) {
                        level.passed.add(candidate);
                    }
                    if (--level.left == 0) {
                        level.passed.sort(Comparator.comparingDouble(c -> c.miss));
                        attempts(level, round);
                    }
                }
            }
        };
    }

    private void attempts(Level level, int round) {
        long wanted = config.firstAttempts;
        for (int i = 0; i < round; i++) {
            wanted *= config.attemptGrowth;
        }
        int size = level.passed.size();
        level.left = size == 0 ? 0 : (int) Math.max(0L, Math.min(wanted, (long) size * config.mostStarts) - level.attempts);
        for (int i = 0; i < level.left; i++) {
            int at = level.attempts + i;
            add(attempt(level, round, level.passed.get(at % size), at / size));
        }
        level.attempts += level.left;
        if (level.left == 0) {
            next(level, round);
        }
    }

    private Task attempt(final Level level, int round, final PlanCandidate candidate, final int start) {
        return new Task(Stage.SOLVE, level, round) {
            @Override
            void run(PlanSolver solver, Replay replay) {
                if (candidate.grab == null || touches.getOrDefault(PlanDeadEnds.whole(candidate.path), 0) < config.mostTouches) {
                    replay.toward(candidate);
                    solver.attempt(candidate, start);
                    if (Boolean.getBoolean("pkc.dbg") && start % 20 == 19 && candidate.grab != null) System.out.println("DBG try " + candidate.plan.text() + " enter " + candidate.grab.enter + " touch " + candidate.grab.touch + " sneaks " + candidate.grab.sneaks + " start " + start + " nearest " + candidate.nearest());
                }
                synchronized (level) {
                    if (--level.left == 0) {
                        next(level, round);
                    }
                }
            }
        };
    }

    private void next(Level level, int round) {
        if (round + 1 < config.rounds && (level.cut || !level.passed.isEmpty())) {
            if (level.cut) {
                add(listing(level, round + 1));
            } else {
                attempts(level, round + 1);
            }
        }
    }

    private boolean touched(Level level, PlanCandidate candidate, FastPlayer player, int[] keys, float[] yaws) {
        Root root = level.root;
        int ladder = map.ladderUnder(player);
        if (ladder < 0) {
            return false;
        }
        List<Object> place = Arrays.<Object>asList(ladder, root.offset + keys.length, Math.round(player.posY * PLACES),
                Math.round(player.posX * PLACES), Math.round(player.posZ * PLACES), Math.round(player.motionX * PLACES), Math.round(player.motionZ * PLACES));
        if (touches.putIfAbsent(place, 1) != null) {
            return false;
        }
        touches.merge(PlanDeadEnds.whole(candidate.path), 1, Integer::sum);
        Root next = new Root(player.copy(), joined(root.keys, keys), joined(root.yaws, yaws), map.holding(player.copy(), ladder));
        roots.incrementAndGet();
        add(listing(new Level(next, level.target, level.extra), 0));
        return true;
    }

    private static int[] joined(int[] a, int[] b) {
        int[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static float[] joined(float[] a, float[] b) {
        float[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private synchronized void found(int[] keys, float[] yaws) {
        if (keys.length >= limit) {
            return;
        }
        limit = keys.length;
        result.found = true;
        result.ticks = keys.length;
        result.keys = keys;
        result.yaws = yaws;
        if (config.onRoute != null) {
            config.onRoute.accept(keys.clone(), yaws.clone());
        }
    }

    private final class Replay implements WindowDescent.Replay {
        final Movement189 movement = new Movement189(world);
        final WaveSearch.Goal reach = WaveRoute.reach(goal);
        Root root;
        Level level;
        PlanCandidate grabbing;
        boolean gained;
        long ticks;

        void start(Level level) {
            root = level.root;
            this.level = level;
            grabbing = null;
            gained = false;
        }

        void toward(PlanCandidate candidate) {
            grabbing = candidate.grab == null ? null : candidate;
        }

        @Override
        public boolean lands(WindowRollout rollout) {
            FastPlayer p = root.start.copy();
            for (int i = 0; i < rollout.length; i++) {
                p.yaw = rollout.yaws[i];
                movement.world(worldAt(root.offset + i));
                movement.tick(p, rollout.keys[i]);
                ticks++;
                if (config.end == null ? reach.reached(p) : i == rollout.length - 1 && config.end.finish(p, root.offset + i + 1)) {
                    gained = true;
                    found(joined(root.keys, Arrays.copyOf(rollout.keys, i + 1)), joined(root.yaws, Arrays.copyOf(rollout.yaws, i + 1)));
                    return true;
                }
                if (grabbing != null && WindowScene.holds(p) && touched(level, grabbing, p, Arrays.copyOf(rollout.keys, i + 1), Arrays.copyOf(rollout.yaws, i + 1))) {
                    gained = true;
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean gained() {
            return gained;
        }
    }

    private String describe() {
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "first possible %d, %d surfaces, %d ladders, %d dead ends, %d grabs, %d touched, %.1fM work", firstPossibleTick,
                map.surfaces.length, map.ladders.length, first == null ? 0 : first.deadEnds.size(), grabs.size(), roots.get(), result.work / 1.0e6));
        for (Stage stage : Stage.values()) {
            out.append(String.format(Locale.ROOT, ", %s %.2f s", stage.name().toLowerCase(Locale.ROOT), nanos.get(stage.ordinal()) / 1.0e9));
        }
        for (Level level : levels) {
            synchronized (level) {
                if (level.listed > 0 || level.cut) {
                    out.append(String.format(Locale.ROOT, " | %d: %d%s plans, %d pass, %d tries", level.target, level.listed,
                            level.cut ? "+" : "", level.passed.size(), level.attempts - level.left));
                    double nearest = level.nearest();
                    if (nearest < 1.0) {
                        out.append(String.format(Locale.ROOT, ", miss %.4f", nearest));
                    }
                }
            }
        }
        return out.toString();
    }
}

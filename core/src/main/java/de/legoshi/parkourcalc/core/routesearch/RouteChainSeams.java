package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.LandRepair;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class RouteChainSeams {

    public static final class Config {
        public int threads = 1;
        public long maxWork = Long.MAX_VALUE;
        public long firstWork = 50_000L;
        public long firstNanos = 60_000_000L;
        public int shortest = 6;
        public int longest = 60;
        public int apart = 5;
        public int quickTicks = 14;
        public double floor = 0.05;
        public double sized = 1.0;
        public double trust = 0.5;
        public double alike = 3.0;
        public double shared = 0.1;
        public double[] descents = {};
        public int leastSlack = 5;
        public int others = 4;
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onRoute;
    }

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public long work;
        public String note = "";
    }

    private static final int FIRST_JOINT = 2;
    private static final double RUN = 0.36;
    private static final double RISE = 0.2;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    private static final double WIDE = 1.0e6;
    private static final long REPAIR_REPLAYS = 400L;
    private static final long REPAIR_NANOS = 500_000_000L;
    private static final double SAME_HEIGHT = 1.0e-3;
    private static final double SAME_PLACE = 0.8;
    private static final double GUIDED = 0.2;
    private static final int GUIDED_SPARE = 2;
    private static final double PRIOR = 0.3;
    private static final double MILLION = 1.0e6;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private final Config config;
    private final AtomicLong work = new AtomicLong();
    private final AtomicLong opens = new AtomicLong();
    private final AtomicLong searches = new AtomicLong();
    private final StringBuilder note = new StringBuilder();
    private final long began = System.nanoTime();
    private final List<Route> others = new ArrayList<Route>();
    private List<Hunt> hunts = new ArrayList<Hunt>();
    private final Set<List<Integer>> tried = new HashSet<List<Integer>>();
    private Route best;
    private int busy;
    private Throwable failure;

    public RouteChainSeams(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin.copy();
        this.goal = goal;
        this.reach = WaveRoute.reach(goal);
        this.config = config;
    }

    private static final class Route {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] states;

        Route(int[] keys, float[] yaws, FastPlayer[] states) {
            this.keys = keys;
            this.yaws = yaws;
            this.states = states;
        }

        int ticks() {
            return keys.length;
        }
    }

    public Result improve(int[] keys, float[] yaws) {
        boolean lands = add(keys, yaws);
        PlanLoose.together(config.threads, () -> {
            while (slice()) {
                Thread.yield();
            }
        });
        if (failure != null) {
            throw new IllegalStateException("seam search failed", failure);
        }
        Result result = new Result();
        synchronized (this) {
            result.keys = best == null ? keys : best.keys.clone();
            result.yaws = best == null ? yaws : best.yaws.clone();
            result.work = work.get();
            for (Hunt h : hunts) {
                note("left " + h);
            }
            note(String.format(Locale.ROOT, "opens %.1f s, searches %.1f s", opens.get() / 1.0e9, searches.get() / 1.0e9));
            result.note = lands || best != null ? note.toString() : "does not land";
        }
        return result;
    }

    public synchronized boolean add(int[] keys, float[] yaws) {
        Route route = play(keys, yaws);
        if (route == null) {
            return false;
        }
        Route other = best;
        boolean shorter = best == null || route.ticks() < best.ticks();
        if (shorter) {
            best = route;
            for (Hunt h : hunts) {
                h.lost = true;
            }
        } else {
            other = route;
        }
        if (other != null && !knows(other)) {
            others.add(0, other);
            if (others.size() > config.others) {
                others.remove(others.size() - 1);
            }
        }
        hunts = plan(hunts);
        notifyAll();
        return shorter;
    }

    private boolean knows(Route route) {
        for (Route other : others) {
            if (Arrays.equals(other.keys, route.keys) && Arrays.equals(other.yaws, route.yaws)) {
                return true;
            }
        }
        return best != route && Arrays.equals(best.keys, route.keys) && Arrays.equals(best.yaws, route.yaws);
    }

    public synchronized int ticks() {
        return best == null ? Integer.MAX_VALUE : best.ticks();
    }

    public boolean slice() {
        Hunt h = take();
        if (h == null) {
            return false;
        }
        PlanSearch.Result hit = null;
        Throwable problem = null;
        try {
            hit = h.slice();
        } catch (RuntimeException | Error e) {
            problem = e;
        }
        finished(h, hit, problem);
        return true;
    }

    private synchronized Hunt take() {
        while (failure == null && !config.cancelled.getAsBoolean() && work.get() < config.maxWork) {
            Hunt next = null;
            for (Hunt h : hunts) {
                if (!h.busy && !h.done && (next == null || h.rank() < next.rank())) {
                    next = h;
                }
            }
            if (next != null) {
                next.busy = true;
                busy++;
                return next;
            }
            if (busy == 0) {
                return null;
            }
            try {
                wait(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private void finished(Hunt h, PlanSearch.Result hit, Throwable problem) {
        Route from;
        int at;
        synchronized (this) {
            from = best;
            at = h.from;
        }
        Route shorter = problem == null && hit != null && hit.found && !h.lost ? joined(h, hit, from, at) : null;
        synchronized (this) {
            busy--;
            h.busy = false;
            if (problem != null) {
                failure = problem;
            } else if (shorter != null && best != from && !h.lost && shorter.ticks() >= best.ticks()) {
                shorter = joined(h, hit, best, h.from);
            }
            if (shorter != null && shorter.ticks() < best.ticks()) {
                int saved = best.ticks() - shorter.ticks();
                note(String.format(Locale.ROOT, "-> %d by %s at %d", shorter.ticks(), h, hit.keys.length));
                adopt(h, shorter, saved);
            } else if (hit != null && hit.found) {
                note(String.format(Locale.ROOT, "no join of %s at %d, %d ends %s", h, hit.keys.length, h.into == null ? 0 : h.into.ends.size(), shorter == null ? "none" : "" + shorter.ticks()));
                if (h.moved) {
                    h.lost = true;
                    hunts = plan(hunts);
                }
            }
            notifyAll();
        }
    }

    private void adopt(Hunt by, Route shorter, int saved) {
        int end = by.to;
        int start = by.from;
        best = shorter;
        for (Hunt h : hunts) {
            if (h.from <= start && h.to >= end) {
                h.to -= saved;
                h.shorterThan(h.to - h.from);
                h.moved = true;
            } else if (h.from >= end) {
                h.from -= saved;
                h.to -= saved;
                h.moved = true;
            } else if (h.to <= start) {
                h.moved = true;
            } else {
                h.lost = true;
            }
        }
        hunts = plan(hunts);
        if (config.onRoute != null) {
            config.onRoute.accept(best.keys.clone(), best.yaws.clone());
        }
    }

    private List<Hunt> plan(List<Hunt> known) {
        List<Hunt> next = new ArrayList<Hunt>();
        Set<List<Integer>> have = new HashSet<List<Integer>>();
        for (Hunt h : known) {
            if (!h.lost && h.guide == null && h.to > h.from && h.to <= best.ticks() && (h.done || h.opened) && have.add(Arrays.asList(h.from, h.to))) {
                next.add(h);
            }
        }
        for (Hunt h : known) {
            if (!h.lost && h.guide != null && h.opened && !h.done && h.to - h.from > h.guide.keys.length) {
                next.add(h);
            }
        }
        for (Route other : others) {
            guided(other, next);
        }
        List<Integer> joints = joints();
        for (int i = 0; i < joints.size(); i++) {
            for (int j = i + 1; j < joints.size(); j++) {
                int from = joints.get(i);
                int to = joints.get(j);
                boolean whole = to == best.ticks();
                if (to - from >= config.shortest && to - from <= config.longest && (whole || best.states[to].onGround) && have.add(Arrays.asList(from, to))) {
                    next.add(new Hunt(from, to));
                }
            }
        }
        return next;
    }

    private void guided(Route other, List<Hunt> next) {
        List<Integer> mine = contacts(best);
        List<Integer> theirs = contacts(other);
        List<int[]> same = new ArrayList<int[]>();
        same.add(new int[]{0, 0});
        int at = 0;
        for (int a : mine) {
            for (int i = at; i < theirs.size(); i++) {
                FastPlayer p = best.states[a];
                FastPlayer q = other.states[theirs.get(i)];
                if (Math.abs(p.posY - q.posY) < SAME_HEIGHT && Math.hypot(p.posX - q.posX, p.posZ - q.posZ) < SAME_PLACE) {
                    same.add(new int[]{a, theirs.get(i)});
                    at = i + 1;
                    break;
                }
            }
        }
        same.add(new int[]{best.ticks(), other.ticks()});
        for (int i = 0; i + 1 < same.size(); i++) {
            for (int wide = 0; wide <= 1; wide++) {
                int[] a = same.get(Math.max(0, i - wide));
                int[] b = same.get(Math.min(same.size() - 1, i + 1 + wide));
                int[] c = same.get(i);
                int[] d = same.get(i + 1);
                if (d[0] - c[0] > d[1] - c[1] && b[0] - a[0] > b[1] - a[1] && b[0] - a[0] <= WindowRollout.MAX_TICKS && tried.add(Arrays.asList(a[0], b[0], b[1] - a[1], best.ticks(), other.ticks()))) {
                    Hunt h = new Hunt(a[0], b[0]);
                    h.guide = new PlanSearch.Given(Arrays.copyOfRange(other.keys, a[1], b[1]), Arrays.copyOfRange(other.yaws, a[1], b[1]));
                    next.add(h);
                }
            }
        }
    }

    private static List<Integer> contacts(Route route) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = FIRST_JOINT + 1; t < route.ticks(); t++) {
            FastPlayer b = route.states[t];
            if (b.onGround && !route.states[t - 1].onGround && !b.inWater && (b.medium & ~Movement189.MEDIUM_LADDER) == 0) {
                out.add(t);
            }
        }
        return out;
    }

    private List<Integer> joints() {
        List<Integer> joints = new ArrayList<Integer>();
        joints.add(0);
        int last = 0;
        for (int t = FIRST_JOINT + 1; t < best.ticks(); t++) {
            FastPlayer a = best.states[t - 1];
            FastPlayer b = best.states[t];
            boolean lands = b.onGround && !a.onGround && !b.inWater && (b.medium & ~Movement189.MEDIUM_LADDER) == 0;
            boolean grabs = !b.onGround && WindowScene.holds(b) && !WindowScene.holds(a);
            if ((lands || grabs) && t - last >= config.apart) {
                joints.add(t);
                last = t;
            }
        }
        joints.add(best.ticks());
        return joints;
    }

    private Route joined(Hunt h, PlanSearch.Result hit, Route route, int from) {
        int ticks = hit.keys.length;
        for (End end : h.into == null || h.moved ? new ArrayList<End>() : h.into.ends) {
            Route whole = end.tick != ticks ? null : play(joined(route.keys, from, hit.keys, end.keys), joined(route.yaws, from, hit.yaws, end.yaws));
            if (whole != null) {
                return whole;
            }
        }
        int to = h.to;
        if (to > route.ticks() || ticks >= to - from) {
            return null;
        }
        int[] rest = Arrays.copyOfRange(route.keys, to, route.ticks());
        float[] turns = Arrays.copyOfRange(route.yaws, to, route.ticks());
        int[] keys = joined(route.keys, from, hit.keys, rest);
        float[] yaws = joined(route.yaws, from, hit.yaws, turns);
        Route plain = play(keys, yaws);
        if (plain != null) {
            return plain;
        }
        return repaired(route, from, keys, yaws);
    }

    private Route repaired(Route route, int from, int[] keys, float[] yaws) {
        LandRepair.Config c = new LandRepair.Config();
        double[] rect = goalRect();
        c.x0 = rect[0];
        c.x1 = rect[1];
        c.z0 = rect[2];
        c.z1 = rect[3];
        c.height = goal.region().min.y;
        c.maxReplays = REPAIR_REPLAYS;
        c.budgetNanos = REPAIR_NANOS;
        c.cancelled = config.cancelled;
        FastWorld[] later = later(from);
        LandRepair.Result r = LandRepair.repair(later == null ? world : later[0], later, route.states[from], Arrays.copyOfRange(keys, from, keys.length),
                Arrays.copyOfRange(yaws, from, yaws.length), reach, c);
        work.addAndGet(r.ticksRun);
        return r.landed ? play(joined(keys, from, r.keys, new int[0]), joined(yaws, from, r.yaws, new float[0])) : null;
    }

    private static int[] joined(int[] head, int from, int[] middle, int[] tail) {
        int[] out = Arrays.copyOf(head, from + middle.length + tail.length);
        System.arraycopy(middle, 0, out, from, middle.length);
        System.arraycopy(tail, 0, out, from + middle.length, tail.length);
        return out;
    }

    private static float[] joined(float[] head, int from, float[] middle, float[] tail) {
        float[] out = Arrays.copyOf(head, from + middle.length + tail.length);
        System.arraycopy(middle, 0, out, from, middle.length);
        System.arraycopy(tail, 0, out, from + middle.length, tail.length);
        return out;
    }

    private FastWorld[] later(int tick) {
        return worlds == null ? null : Arrays.copyOfRange(worlds, Math.min(tick, worlds.length - 1), worlds.length);
    }

    private double[] goalRect() {
        AABB r = goal.region();
        return new double[]{finite(r.min.x, -WIDE), finite(r.max.x, WIDE), finite(r.min.z, -WIDE), finite(r.max.z, WIDE)};
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }

    private static double quickest(FastPlayer a, FastPlayer b) {
        double run = Math.hypot(b.posX - a.posX, b.posZ - a.posZ) / RUN;
        double up = b.posY - a.posY;
        if (up >= 0.0) {
            return Math.max(run, up / RISE);
        }
        int fall = 0;
        double speed = 0.0;
        for (double y = up; y < 0.0; fall++) {
            speed = (speed + GRAVITY) * DRAG;
            y += speed;
        }
        return Math.max(run, fall);
    }

    private final class Turn {
        final PlanSearch search;
        final WindowTail tail;
        final Into into;
        final String name;

        Turn(PlanSearch search, WindowTail tail, Into into, String name) {
            this.into = into;
            this.name = name;
            this.search = search;
            this.tail = tail;
        }
    }

    private final class Hunt {
        int from;
        int to;
        double possible;
        boolean opened;
        boolean busy;
        boolean done;
        boolean moved;
        boolean lost;
        long used;
        long nanos;
        long sunk;
        int next;
        PlanForward mapped;
        Into into;
        String name = "";
        PlanSearch.Given guide;
        boolean grafted;
        List<Turn> turns = new ArrayList<Turn>();

        Hunt(int from, int to) {
            this.from = from;
            this.to = to;
            this.possible = quickest(best.states[from], best.states[to]);
        }

        double rank() {
            double least = possible;
            double beside = 0.0;
            double opens = config.firstNanos * Math.max(1.0, (double) (to - from) / config.quickTicks) * PRIOR;
            double weight = PRIOR;
            for (Hunt h : hunts) {
                double both = h == this ? 0.0 : Math.min(to, h.to) - Math.max(from, h.from);
                if (sunk == 0L && h.sunk > 0L && h.from >= from && h.to <= to) {
                    least = Math.max(least, quickest(best.states[from], best.states[h.from]) + h.possible + quickest(best.states[h.to], best.states[to]));
                }
                if (both > 0.0 && h.sunk > 0L) {
                    double alike = Math.pow(both / (Math.max(to, h.to) - Math.min(from, h.from)), config.alike);
                    beside += alike * (h.nanos - h.sunk);
                    opens += alike * h.sunk;
                    weight += alike;
                }
            }
            double lost = Math.pow(Math.max(config.floor, (to - from - least) / (to - from)), config.trust);
            return (Math.max(nanos - sunk, sunk > 0L ? config.firstNanos : opens / weight) + config.shared * beside) * (guide == null ? 1.0 : GUIDED) / lost;
        }

        void shorterThan(int ticks) {
            for (Turn turn : turns) {
                turn.search.shorterThan(ticks);
            }
        }

        PlanSearch.Result slice() {
            long t0 = System.nanoTime();
            if (guide != null && !grafted) {
                grafted = true;
                name = "graft";
                PlanSearch.Result hit = new PlanSearch.Result();
                hit.found = true;
                hit.keys = guide.keys;
                hit.yaws = guide.yaws;
                return hit;
            }
            if (!opened) {
                Route route;
                synchronized (RouteChainSeams.this) {
                    opened = true;
                    route = best;
                    if (lost) {
                        done = true;
                        return null;
                    }
                }
                open(route);
            }
            PlanSearch.Result hit = null;
            if (!turns.isEmpty()) {
                Turn turn = turns.get(next++ % turns.size());
                long before = turn.search.work() + mapped.work() + (turn.tail == null ? 0L : turn.tail.ticks);
                hit = turn.search.slice(Math.max(config.firstWork, used / turns.size()));
                spend(turn.search.work() + mapped.work() + (turn.tail == null ? 0L : turn.tail.ticks) - before);
                into = turn.into;
                name = turn.name;
                if (!hit.found && turn.search.idle()) {
                    turns.remove(turn);
                }
            }
            done = turns.isEmpty();
            long took = System.nanoTime() - t0;
            nanos += took;
            (sunk == 0L ? opens : searches).addAndGet(took);
            sunk = sunk == 0L ? nanos : sunk;
            if (done) {
                note("done " + this);
            }
            return hit;
        }

        private void spend(long cost) {
            used += Math.max(1L, cost);
            work.addAndGet(cost);
        }

        private void open(Route route) {
            int ticks = to - from;
            boolean whole = to == route.ticks();
            WindowTail first = whole ? null : tail(route);
            WindowRows.Target target = whole ? null : first.target(to - 1);
            if (!whole && target == null) {
                return;
            }
            RouteGoal aim = goal;
            if (!whole) {
                double[] rect = target.rects.get(0);
                double height = route.states[to].posY;
                FastPlayer last = route.states[to - 1];
                aim = new Joint(new AABB(new Vec3dCore(Math.min(rect[0], last.posX), height, Math.min(rect[2], last.posZ)),
                        new Vec3dCore(Math.max(rect[1], last.posX), height, Math.max(rect[3], last.posZ))));
            }
            PlanSearch.Config plain = plain(ticks);
            FastPlayer start = route.states[from];
            mapped = PlanSearch.mapped(worldAt(from), later(from), start, aim, plain);
            if (mapped == null) {
                return;
            }
            possible = mapped.firstGoalTick;
            spend(mapped.work());
            if (possible >= ticks) {
                return;
            }
            double slack = ticks - possible;
            for (int i = slack < config.leastSlack ? config.descents.length : 0; i < config.descents.length; i++) {
                PlanSearch.Config c = wide(ticks, (int) Math.round(possible + config.descents[i] * slack));
                turns.add(turn(route, c, aim, target, i == 0 ? first : null));
            }
            if (guide != null) {
                plain.given.add(guide);
                plain.ownOrders = false;
                plain.maxTicks = Math.min(ticks - 1, guide.keys.length + GUIDED_SPARE);
                if (possible > plain.maxTicks) {
                    return;
                }
            }
            turns.add(turn(route, plain, aim, target, turns.isEmpty() ? first : null));
        }

        private Turn turn(Route route, PlanSearch.Config c, RouteGoal aim, WindowRows.Target target, WindowTail known) {
            WindowTail own = target == null ? null : known == null ? tail(route) : known;
            c.mapped = mapped;
            Into into = target == null ? null : new Into(own, target, from, route.ticks());
            c.end = into;
            return new Turn(new PlanSearch(worldAt(from), later(from), route.states[from], aim, c), own, into, guide != null ? "guided" : c.coarse ? "to " + c.leastTicks : "all");
        }

        private WindowTail tail(Route route) {
            return new WindowTail(world, worlds, route.states[to], Arrays.copyOfRange(route.keys, to, route.ticks()),
                    Arrays.copyOfRange(route.yaws, to, route.ticks()), reach, goalRect(), goal.region().min.y, config.cancelled);
        }

        private PlanSearch.Config plain(int ticks) {
            PlanSearch.Config c = new PlanSearch.Config();
            c.threads = 1;
            c.eager = true;
            c.slices = true;
            c.maxTicks = ticks - 1;
            c.cancelled = config.cancelled;
            return c;
        }

        private PlanSearch.Config wide(int ticks, int target) {
            PlanSearch.Config c = plain(ticks);
            c.leastTicks = Math.min(target, ticks - 1);
            c.listWork = 100_000L;
            c.eagerMiss = 0.15;
            c.byOrder = false;
            c.dive = 0.1;
            c.ways = true;
            c.spread = 1.0;
            c.mostRepeats = 0;
            c.coarse = true;
            c.mostAlike = 6;
            return c;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d-%d %s (%.0f of %d) %.1fM %.1f s%s", from, to, name, possible, to - from, used / MILLION, nanos / 1.0e9, moved ? " moved" : "");
        }
    }

    private FastWorld worldAt(int tick) {
        return worlds == null ? world : worlds[Math.min(tick, worlds.length - 1)];
    }

    private synchronized void note(String text) {
        note.append(String.format(Locale.ROOT, "%n %6.1f s %s", (System.nanoTime() - began) / 1.0e9, text));
    }

    private static final class Joint implements RouteGoal {
        private final AABB region;

        Joint(AABB region) {
            this.region = region;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return false;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }

    private static final class Into implements PlanSearch.End {
        private final WindowTail tail;
        private final WindowRows.Target target;
        private final int offset;
        private final int ticks;
        private final List<End> ends = new ArrayList<End>();

        Into(WindowTail tail, WindowRows.Target target, int offset, int ticks) {
            this.ticks = ticks;
            this.tail = tail;
            this.target = target;
            this.offset = offset;
        }

        @Override
        public WindowRows.Target target() {
            return target;
        }

        @Override
        public synchronized boolean finish(FastPlayer player, int tick) {
            boolean lands = tail.finish(player, offset + tick) && offset + tick + tail.landedKeys.length < ticks;
            if (lands) {
                ends.add(new End(tick, tail.landedKeys, tail.landedYaws));
            }
            return lands;
        }
    }

    private static final class End {
        private final int tick;
        private final int[] keys;
        private final float[] yaws;

        End(int tick, int[] keys, float[] yaws) {
            this.tick = tick;
            this.keys = keys;
            this.yaws = yaws;
        }
    }

    private Route play(int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        List<FastPlayer> states = new ArrayList<FastPlayer>();
        states.add(p.copy());
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            work.incrementAndGet();
            states.add(p.copy());
            if (reach.reached(p)) {
                return new Route(Arrays.copyOf(keys, i + 1), Arrays.copyOf(yaws, i + 1), states.toArray(new FastPlayer[0]));
            }
        }
        return null;
    }
}

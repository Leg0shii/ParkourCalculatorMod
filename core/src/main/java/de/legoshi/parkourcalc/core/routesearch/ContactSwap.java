package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class ContactSwap {

    public static final class Config {
        public long maxWork = 60_000_000L;
        public long firstWork = 100_000L;
        public int workGrowth = 4;
        public int passes = 5;
        public int longest = 72;
        public int quickTicks = 12;
        public int threads = 1;
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onRoute;
    }

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public long work;
        public long sims;
        public String note = "";
    }

    private static final int SHORTEST = 4;
    private static final int FIRST_JOINT = 2;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private final Config config;
    private final StringBuilder note = new StringBuilder();
    private final Set<List<Object>> closed = ConcurrentHashMap.<List<Object>>newKeySet();
    private final AtomicLong work = new AtomicLong();
    private final AtomicLong sims = new AtomicLong();

    public ContactSwap(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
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
        Route best = play(keys, yaws);
        Result result = new Result();
        result.keys = keys;
        result.yaws = yaws;
        while (best != null && !spent()) {
            Route shorter = shorter(best);
            if (shorter == null) {
                break;
            }
            best = shorter;
            result.keys = best.keys;
            result.yaws = best.yaws;
            note(String.format(Locale.ROOT, " -> %d at %.1fM work", best.ticks(), work.get() / 1.0e6));
            if (config.onRoute != null) {
                config.onRoute.accept(best.keys.clone(), best.yaws.clone());
            }
        }
        result.work = work.get();
        result.sims = sims.get();
        result.note = (best == null ? "does not land" : note.toString().trim());
        return result;
    }

    private boolean spent() {
        return work.get() >= config.maxWork || config.cancelled.getAsBoolean();
    }

    private Route shorter(final Route route) {
        final List<Stretch> stretches = stretches(route);
        final Hunt hunt = new Hunt();
        long budget = config.firstWork;
        final long last = (long) (config.firstWork * Math.pow(config.workGrowth, config.passes - 1));
        for (int pass = 0; pass < config.passes && !stretches.isEmpty() && hunt.found == null && !spent(); pass++, budget *= config.workGrowth) {
            final long room = budget;
            List<Stretch> ready = new ArrayList<Stretch>(stretches);
            ready.removeIf(s -> room < entry(s) && room < last);
            final Iterator<Stretch> left = ready.iterator();
            Runnable work = () -> {
                for (Stretch s = next(left, hunt); s != null; s = next(left, hunt)) {
                    try {
                        search(route, s, room, hunt);
                    } catch (RuntimeException | Error e) {
                        hunt.failure = e;
                    }
                }
            };
            List<Thread> crew = new ArrayList<Thread>();
            for (int i = 1; i < Math.min(config.threads, stretches.size()); i++) {
                Thread t = new Thread(work, "pkc-route-swap-" + i);
                t.setDaemon(true);
                t.start();
                crew.add(t);
            }
            work.run();
            join(crew);
            if (hunt.failure != null) {
                throw new IllegalStateException("contact swap failed", hunt.failure);
            }
            stretches.removeIf(s -> s.exhausted);
        }
        return hunt.found;
    }

    private long entry(Stretch s) {
        long size = s.ticks() / config.quickTicks;
        return config.firstWork * size * size;
    }

    private Stretch next(Iterator<Stretch> left, Hunt hunt) {
        synchronized (left) {
            return hunt.over() || spent() || !left.hasNext() ? null : left.next();
        }
    }

    private static void join(List<Thread> crew) {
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
    }

    private static final class Hunt {
        volatile Route found;
        volatile Throwable failure;

        boolean over() {
            return found != null || failure != null;
        }

        synchronized void offer(Route route) {
            if (found == null || route.ticks() < found.ticks()) {
                found = route;
            }
        }
    }

    private static final class Stretch {
        final int from;
        final int to;
        final List<Object> name;
        volatile boolean exhausted;

        Stretch(Route route, int from, int to) {
            this.from = from;
            this.to = to;
            FastPlayer a = route.states[from];
            FastPlayer b = route.states[to];
            name = Arrays.<Object>asList(from, to, a.posX, a.posY, a.posZ, a.motionX, a.motionZ, b.posX, b.posY, b.posZ, b.motionX, b.motionZ);
        }

        int ticks() {
            return to - from;
        }
    }

    private List<Stretch> stretches(Route route) {
        List<Integer> joints = new ArrayList<Integer>();
        joints.add(0);
        for (int t = 1; t < route.ticks(); t++) {
            FastPlayer a = route.states[t - 1];
            FastPlayer b = route.states[t];
            boolean lands = b.onGround && !a.onGround && !b.inWater && (b.medium & ~Movement189.MEDIUM_LADDER) == 0;
            boolean grabs = !b.onGround && WindowScene.holds(b) && !WindowScene.holds(a);
            if ((lands || grabs) && t > FIRST_JOINT) {
                joints.add(t);
            }
        }
        joints.add(route.ticks());
        List<Stretch> out = new ArrayList<Stretch>();
        for (int hops = 2; hops < joints.size(); hops++) {
            for (int i = 0; i + hops < joints.size(); i++) {
                int from = joints.get(i);
                int to = joints.get(i + hops);
                boolean whole = to == route.ticks();
                if (to - from >= SHORTEST && to - from <= config.longest && (whole || route.states[to].onGround)) {
                    Stretch stretch = new Stretch(route, from, to);
                    if (!closed.contains(stretch.name)) {
                        out.add(stretch);
                    }
                }
            }
        }
        out.sort(Comparator.comparingInt(Stretch::ticks));
        return out;
    }

    private void search(Route route, Stretch stretch, long budget, Hunt hunt) {
        int from = stretch.from;
        int to = stretch.to;
        boolean whole = to == route.ticks();
        FastPlayer start = route.states[from];
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxWork = Math.min(budget, config.maxWork - work.get());
        c.threads = 1;
        c.eager = true;
        c.maxTicks = to - from - 1;
        c.leastTicks = to - from - 1;
        c.cancelled = () -> hunt.over() || config.cancelled.getAsBoolean();
        RouteGoal end = goal;
        WindowTail tail = null;
        if (!whole) {
            AABB r = goal.region();
            double wide = 1.0e6;
            tail = new WindowTail(world, worlds, route.states[to], Arrays.copyOfRange(route.keys, to, route.ticks()),
                    Arrays.copyOfRange(route.yaws, to, route.ticks()), reach,
                    new double[]{finite(r.min.x, -wide), finite(r.max.x, wide), finite(r.min.z, -wide), finite(r.max.z, wide)}, r.min.y, config.cancelled);
            WindowRows.Target target = tail.target(to - 1);
            work.addAndGet(tail.ticks);
            if (target == null) {
                stretch.exhausted = true;
                return;
            }
            double[] rect = target.rects.get(0);
            double height = route.states[to].posY;
            FastPlayer last = route.states[to - 1];
            end = new Joint(new AABB(new Vec3dCore(Math.min(rect[0], last.posX), height, Math.min(rect[2], last.posZ)),
                    new Vec3dCore(Math.max(rect[1], last.posX), height, Math.max(rect[3], last.posZ))));
            c.end = new Into(tail, target, from);
        }
        long before = tail == null ? 0L : tail.ticks;
        FastWorld[] later = worlds == null ? null : Arrays.copyOfRange(worlds, Math.min(from, worlds.length - 1), worlds.length);
        PlanSearch search = new PlanSearch(world, later, start, end, c);
        PlanSearch.Result hit = search.run();
        long used = hit.work + (tail == null ? 0L : tail.ticks - before);
        work.addAndGet(used);
        sims.addAndGet(hit.sims);
        note(String.format(Locale.ROOT, "%n [%d-%d %.1fM %s]", from, to, hit.work / 1.0e6, hit.note));
        if (!hit.found) {
            if (hit.work < c.maxWork && !hunt.over() && !config.cancelled.getAsBoolean()) {
                stretch.exhausted = true;
                closed.add(stretch.name);
            }
            return;
        }
        int joint = from + hit.keys.length;
        int[] keys = Arrays.copyOf(route.keys, joint + (tail == null ? 0 : tail.landedKeys.length));
        float[] yaws = Arrays.copyOf(route.yaws, keys.length);
        System.arraycopy(hit.keys, 0, keys, from, hit.keys.length);
        System.arraycopy(hit.yaws, 0, yaws, from, hit.yaws.length);
        if (tail != null) {
            System.arraycopy(tail.landedKeys, 0, keys, joint, tail.landedKeys.length);
            System.arraycopy(tail.landedYaws, 0, yaws, joint, tail.landedYaws.length);
        }
        Route out = play(keys, yaws);
        if (out != null && out.ticks() < route.ticks()) {
            hunt.offer(out);
        }
    }

    private synchronized void note(String text) {
        note.append(text);
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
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

        Into(WindowTail tail, WindowRows.Target target, int offset) {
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
            return tail.finish(player, offset + tick);
        }
    }

    private Route play(int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        List<FastPlayer> states = new ArrayList<FastPlayer>();
        states.add(p.copy());
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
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

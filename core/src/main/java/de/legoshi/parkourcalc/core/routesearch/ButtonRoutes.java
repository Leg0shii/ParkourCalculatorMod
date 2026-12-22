package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.ButtonAim;
import de.legoshi.parkourcalc.core.fastsim.ButtonRay;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.PressedBlocks;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

public final class ButtonRoutes {

    public static final class Config {
        public int threads = 1;
        public int maxTicks = 110;
        public long mostWork = 25_000_000L;
        public BooleanSupplier cancelled = () -> false;
        public IntSupplier shortest = () -> 0;
        public Consumer<ButtonAim.Pressed> onRoute = r -> { };
    }

    private static final class Task {
        final Place at;
        final PressedBlocks press;
        final int click;
        final double from;
        final double share;
        final Step step;
        final ButtonAim.Start start;
        PlanSearch search;
        int length;
        double lag;
        long spent;

        private Task(Place at, PressedBlocks press, int click, double from, double share, Step step, ButtonAim.Start start) {
            this.at = at;
            this.press = press;
            this.click = click;
            this.from = from;
            this.share = share;
            this.step = step;
            this.start = start;
        }

        static Task click(Place at, PressedBlocks press, int click, double from) {
            return new Task(at, press, click, from, click == ButtonAim.ANY ? ANY_SHARE : 1.0, null, null);
        }

        static Task step(Place at, PressedBlocks press, Step step, double from) {
            Task out = new Task(at, press, 1, from, STEP_SHARE, step, null);
            out.search = step.search;
            return out;
        }

        static Task start(Place at, PressedBlocks press, ButtonAim.Start start, double from) {
            return new Task(at, press, start.click, from, 1.0, null, start);
        }

        double rank() {
            return from + lag + spent / share / SLICE;
        }
    }

    private static final class Shared {
        boolean drawn;
        PlanForward ways;
        ButtonTicks ticks;
    }

    private static final class Place {
        final FastWorld[] plain;
        final FastPlayer origin;
        final int[] keys;
        final float[] yaws;
        final Map<PressedBlocks, Shared> maps = new IdentityHashMap<PressedBlocks, Shared>();

        Place(FastWorld[] plain, FastPlayer origin, int[] keys, float[] yaws) {
            this.plain = plain;
            this.origin = origin;
            this.keys = keys;
            this.yaws = yaws;
        }
    }

    private static final class Step {
        final List<Place> places = new ArrayList<Place>();
        PlanSearch search;
        volatile boolean done;
    }

    private static final int AROUND = 16;
    private static final double FASTEST = 0.45;
    private static final long SLICE = 300_000L;
    private static final double ANY_SHARE = 4.0;
    private static final double LATER = 5.0;
    private static final int AIMS = 6;
    private static final int AGAIN = 8;
    private static final int SLACK = 2;
    private static final long AGAIN_WORK = 150_000L;
    private static final long EASED_ENOUGH = 1_800_000_000L;
    private static final long EASED_NANOS = 60_000_000L;
    private static final double STEP_SHARE = 8.0;
    private static final int PLACES = 3;
    private static final int LONGER = 1;
    private static final double SOON = 0.05;
    private static final double APART = 1.0e-3;
    private static final double SIDE = 0.2999;

    private final FastWorld[] plain;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private final Config config;
    private final PriorityQueue<Task> open = new PriorityQueue<Task>((x, y) -> Double.compare(x.rank(), y.rank()));
    private final StringBuilder note = new StringBuilder();
    private final long began = System.nanoTime();
    private final Place base;
    private int busy;
    private int plans;
    private int landings;
    private int missed;
    private long work;
    private ButtonAim.Pressed best;
    private Throwable failure;

    public ButtonRoutes(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, Config config) {
        this.plain = new FastWorld[config.maxTicks + 1];
        for (int i = 0; i < plain.length; i++) {
            plain[i] = timeline == null || timeline.length == 0 ? world : timeline[Math.min(i, timeline.length - 1)];
        }
        this.origin = origin.copy();
        this.goal = goal;
        this.reach = WaveRoute.reach(goal);
        this.config = config;
        this.base = new Place(plain, this.origin, new int[0], new float[0]);
    }

    public static List<PressedBlocks> buttons(FastWorld world, FastPlayer origin, RouteGoal goal) {
        double[] from = {origin.posX, origin.posY, origin.posZ};
        AABB r = PlanArea.closed(goal.region(), origin);
        double[] a = {r.min.x, r.min.y, r.min.z};
        double[] b = {r.max.x, r.max.y, r.max.z};
        int[] low = new int[3];
        int[] high = new int[3];
        for (int i = 0; i < 3; i++) {
            low[i] = (int) Math.floor(Math.min(from[i], a[i])) - AROUND;
            high[i] = (int) Math.floor(Math.max(from[i], b[i])) + AROUND;
        }
        return PressedBlocks.find(world, low, high);
    }

    public ButtonAim.Pressed run(List<PressedBlocks> buttons) {
        List<PressedBlocks> order = new ArrayList<PressedBlocks>(buttons);
        order.sort((x, y) -> Double.compare(detour(x), detour(y)));
        for (PressedBlocks press : order) {
            double from = LATER * order.indexOf(press);
            open.add(Task.click(base, press, ButtonAim.ANY, from));
            for (int[] hatch : press.hatches) {
                Step step = onto(press, hatch, from);
                if (step != null) {
                    open.add(Task.step(base, press, step, from));
                }
            }
        }
        Thread[] crew = new Thread[Math.max(1, config.threads)];
        for (int i = 1; i < crew.length; i++) {
            crew[i] = new Thread(this::work, "pkc-route-button");
            crew[i].setDaemon(true);
            crew[i].start();
        }
        work();
        for (int i = 1; i < crew.length; i++) {
            try {
                crew[i].join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (failure != null) {
            throw new IllegalStateException(failure);
        }
        return best;
    }

    private Step onto(PressedBlocks press, int[] hatch, double from) {
        BlockKind closed = plain[0].at(hatch[0], hatch[1], hatch[2]);
        if (closed.boxCount != 1) {
            return null;
        }
        double[] b = closed.boxes;
        double top = hatch[1] + b[4];
        double[] seen = new ButtonAim(origin, reach, press).seenFrom(plain[0], hatch[0] + b[0] - SIDE, hatch[0] + b[3] + SIDE, top, hatch[2] + b[2] - SIDE, hatch[2] + b[5] + SIDE);
        if (seen == null) {
            return null;
        }
        List<Constraint> on = new ArrayList<Constraint>();
        on.add(Constraint.range(Constraint.Field.X, seen[0], seen[1], true, true));
        on.add(Constraint.range(Constraint.Field.Z, seen[2], seen[3], true, true));
        on.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, top));
        Step step = new Step();
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.maxTicks = config.maxTicks;
        c.cancelled = () -> config.cancelled.getAsBoolean() || step.done;
        c.pauses = true;
        c.siblings = true;
        c.accepts = (keys, yaws) -> reached(press, step, from, keys, yaws);
        c.waterBeside = false;
        step.search = new PlanSearch(plain[0], plain, origin, new ConstraintGoal(on, top), c);
        return step;
    }

    private boolean reached(PressedBlocks press, Step step, double from, int[] keys, float[] yaws) {
        FastPlayer on = ButtonAim.play(plain, origin, keys, yaws)[keys.length];
        Place next = new Place(Arrays.copyOfRange(plain, keys.length, plain.length), on, keys, yaws);
        List<ButtonAim.Start> starts = new ButtonAim(on, reach, press).openings(next.plain);
        synchronized (this) {
            for (Place o : step.places) {
                if (keys.length > o.keys.length + LONGER || keys.length == o.keys.length && Math.abs(on.posX - o.origin.posX) + Math.abs(on.posZ - o.origin.posZ)
                        + Math.abs(on.motionX - o.origin.motionX) + Math.abs(on.motionZ - o.origin.motionZ) < APART) {
                    return false;
                }
            }
            step.places.add(next);
            step.done = step.places.size() >= PLACES;
            note.append(String.format(Locale.ROOT, ", on the trapdoor after %d at %.2fs", keys.length, (System.nanoTime() - began) / 1e9));
            for (ButtonAim.Start start : starts) {
                open.add(Task.start(next, press, start, from + SOON * start.loss));
            }
            open.add(Task.click(next, press, ButtonAim.ANY, from));
            notifyAll();
        }
        return false;
    }

    public synchronized String note() {
        return String.format(Locale.ROOT, "%d plans, %d landed, %d without a look, %.1fM work, %.2fs%s", plans, landings, missed, work / 1e6, (System.nanoTime() - began) / 1e9, note);
    }

    public ButtonAim.Pressed calm(ButtonAim.Pressed route, long nanos, int threads) {
        return new ButtonAim(origin, reach, route.press).calm(plain, route, nanos, threads, config.cancelled);
    }

    public ButtonAim.Pressed easier(ButtonAim.Pressed route, int ticks, long nanos, int threads) {
        long until = System.nanoTime() + nanos;
        AtomicLong gained = new AtomicLong(Long.MAX_VALUE);
        BooleanSupplier over = () -> config.cancelled.getAsBoolean() || System.nanoTime() > until || System.nanoTime() - EASED_ENOUGH > gained.get();
        ButtonAim aim = new ButtonAim(origin, reach, route.press);
        List<ButtonAim.Start> starts = aim.eased(plain, route, ticks);
        AtomicInteger next = new AtomicInteger();
        ButtonAim.Pressed[] found = {ticks == route.keys.length ? route : null};
        int[] counts = new int[2];
        Runnable each = () -> {
            for (int i = next.getAndIncrement(); i < starts.size() && !over.getAsBoolean(); i = next.getAndIncrement()) {
                ButtonAim.Pressed one = rest(aim, route.press, starts.get(i), ticks, over);
                ButtonAim.Pressed calm = one == null ? null : aim.calm(plain, one, EASED_NANOS, 1, over);
                synchronized (counts) {
                    counts[0]++;
                    counts[1] += calm == null ? 0 : 1;
                    if (calm != null && (found[0] == null || calm.cost < found[0].cost)) {
                        found[0] = calm;
                        gained.set(System.nanoTime());
                    }
                }
            }
        };
        Thread[] crew = new Thread[Math.max(1, threads)];
        for (int i = 1; i < crew.length; i++) {
            crew[i] = new Thread(each, "pkc-route-eased");
            crew[i].setDaemon(true);
            crew[i].start();
        }
        each.run();
        for (int i = 1; i < crew.length; i++) {
            try {
                crew[i].join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        synchronized (this) {
            note.append(String.format(Locale.ROOT, ", easier at %d: %d of %d starts, %d landed, cost %.0f", ticks, counts[0], starts.size(), counts[1], found[0] == null ? 0.0 : found[0].cost));
        }
        return found[0];
    }

    private ButtonAim.Pressed rest(ButtonAim aim, PressedBlocks press, ButtonAim.Start start, int ticks, BooleanSupplier over) {
        int from = start.keys.length;
        ButtonAim.Pressed[] found = new ButtonAim.Pressed[1];
        FastWorld[] later = press.timeline(plain, start.click);
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.maxWork = AGAIN_WORK;
        c.maxTicks = ticks - from;
        c.cancelled = over;
        c.waterBeside = false;
        c.onRoute = (keys, yaws) -> {
            ButtonAim.Pressed next = aim.joined(plain, start, keys, yaws);
            found[0] = next == null ? found[0] : next;
        };
        new PlanSearch(later[from], Arrays.copyOfRange(later, from, later.length), start.after, goal, c).run();
        return found[0];
    }

    public boolean holds(ButtonAim.Pressed route) {
        return new ButtonAim(origin, reach, route.press).holds(plain, route);
    }

    public FastWorld[] timeline(ButtonAim.Pressed route) {
        return route.press.timeline(plain, route.click);
    }

    private double detour(PressedBlocks press) {
        AABB r = PlanArea.closed(goal.region(), origin);
        double least = Double.POSITIVE_INFINITY;
        for (int[] at : press.hatches) {
            double x = at[0] + 0.5;
            double y = at[1] + 0.5;
            double z = at[2] + 0.5;
            double there = Math.sqrt(square(x - origin.posX) + square(y - origin.posY) + square(z - origin.posZ));
            double on = Math.sqrt(square(x - (r.min.x + r.max.x) / 2.0) + square(y - r.min.y) + square(z - (r.min.z + r.max.z) / 2.0));
            least = Math.min(least, there + on);
        }
        return least;
    }

    private static double square(double v) {
        return v * v;
    }

    private int soonest(PressedBlocks press) {
        double dx = press.button[0] + 0.5 - origin.posX;
        double dz = press.button[2] + 0.5 - origin.posZ;
        double far = Math.sqrt(dx * dx + dz * dz) - 5.0;
        return Math.max(1, (int) Math.ceil(far / FASTEST));
    }

    private synchronized int limit() {
        int most = best == null ? config.maxTicks + 1 : best.keys.length;
        int other = config.shortest.getAsInt();
        return other > 0 ? Math.min(most, other) : most;
    }

    private int left(Place at) {
        return limit() - at.keys.length;
    }

    private synchronized Task next() {
        while (failure == null && !config.cancelled.getAsBoolean()) {
            Task t = open.poll();
            if (t != null && t.click < left(t.at)) {
                busy++;
                return t;
            }
            if (t != null) {
                continue;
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

    private void work() {
        for (Task t = next(); t != null; t = next()) {
            List<Task> more = new ArrayList<Task>();
            try {
                if (t.step != null || t.start != null) {
                    slice(t, more);
                } else {
                    plan(t, more);
                }
            } catch (Throwable e) {
                synchronized (this) {
                    failure = e;
                }
            }
            synchronized (this) {
                busy--;
                open.addAll(more);
                notifyAll();
            }
        }
    }

    private Shared shared(Place at, PressedBlocks press) {
        Shared known;
        synchronized (this) {
            known = at.maps.computeIfAbsent(press, k -> new Shared());
        }
        synchronized (known) {
            if (!known.drawn) {
                known.drawn = true;
                PlanSearch.Config c = new PlanSearch.Config();
                c.maxTicks = at.plain.length - 1;
                c.cancelled = config.cancelled;
                c.anyTick = true;
                PlanForward ways = PlanSearch.mapped(at.plain[0], press.timeline(at.plain, 1), at.origin, goal, c);
                known.ways = ways == null || ways.map.timed == null ? null : ways;
                known.ticks = known.ways == null ? null : new ButtonTicks(ways, press.ticks);
            }
            return known;
        }
    }

    private void plan(Task t, List<Task> more) {
        boolean any = t.click == ButtonAim.ANY;
        Shared known = shared(t.at, t.press);
        if (known.ways == null || t.click >= left(t.at) || known.ways.firstGoalTick >= left(t.at)) {
            return;
        }
        int length = known.ticks.length(left(t.at) - 1);
        if (any && t.search == null) {
            for (int click = t.at == base ? soonest(t.press) : 1; click < t.at.plain.length - 1; click++) {
                Task one = Task.click(t.at, t.press, click, t.from);
                one.length = length;
                one.lag = known.ticks.lag(click, length);
                more.add(one);
            }
        }
        if (!any && t.length != length) {
            double lag = known.ticks.lag(t.click, length);
            boolean later = lag > t.lag;
            t.length = length;
            t.lag = lag;
            if (later) {
                more.add(t);
                return;
            }
        }
        if (t.search == null) {
            t.search = search(t, known.ways);
        }
        slice(t, more);
    }

    private void slice(Task t, List<Task> more) {
        if (t.search == null) {
            t.search = opened(t);
        }
        t.search.shorterThan(left(t.at) - (t.start == null ? 0 : t.start.keys.length));
        long before = t.search.work();
        PlanSearch.Result r = t.search.slice(SLICE);
        t.spent += Math.max(1L, r.work - before);
        synchronized (this) {
            plans++;
            work += r.work - before;
        }
        if (r.covered && (t.step == null || !t.step.done) && !t.search.idle() && t.spent < config.mostWork) {
            more.add(t);
        }
    }

    private PlanSearch search(Task t, PlanForward ways) {
        boolean any = t.click == ButtonAim.ANY;
        ButtonAim aim = new ButtonAim(t.at.origin, reach, t.press);
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.maxTicks = Math.max(1, left(t.at) - 1);
        c.cancelled = () -> config.cancelled.getAsBoolean() || t.click >= left(t.at);
        c.pauses = true;
        c.accepts = (keys, yaws) -> landed(aim, t, keys, yaws);
        c.mapped = ways;
        c.view = ways.map.at(any ? ways.map.timed.changing(0, ButtonAim.OPEN_FROM, Integer.MAX_VALUE) : ways.map.timed.changing(0, t.click, t.click + t.press.ticks));
        c.waterBeside = false;
        return new PlanSearch(t.at.plain[0], any ? t.press.openFrom(t.at.plain, ButtonAim.OPEN_FROM) : t.press.timeline(t.at.plain, t.click), t.at.origin, goal, c);
    }

    private PlanSearch opened(Task t) {
        ButtonAim aim = new ButtonAim(t.at.origin, reach, t.press);
        FastWorld[] later = t.press.timeline(t.at.plain, t.start.click);
        int from = t.start.keys.length;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.maxTicks = Math.max(1, left(t.at) - 1 - from);
        c.cancelled = () -> config.cancelled.getAsBoolean() || from >= left(t.at) - 1;
        c.pauses = true;
        c.waterBeside = false;
        c.accepts = (keys, yaws) -> settled(t, aim.joined(t.at.plain, t.start, keys, yaws), from + keys.length);
        return new PlanSearch(later[from], Arrays.copyOfRange(later, from, later.length), t.start.after, goal, c);
    }

    private ButtonAim.Pressed again(ButtonAim aim, Task t, int[] keys, float[] yaws) {
        List<ButtonAim.Start> starts = aim.starts(t.at.plain, keys, yaws, t.click);
        ButtonAim.Pressed[] found = new ButtonAim.Pressed[1];
        int tried = 0;
        for (ButtonAim.Start start : starts) {
            int from = start.keys.length;
            int most = Math.min(best() == null ? keys.length + SLACK : left(t.at) - 1, found[0] == null ? left(t.at) : found[0].keys.length - 1) - from;
            if (tried++ >= AGAIN || most < 1 || found[0] != null && found[0].keys.length <= keys.length || config.cancelled.getAsBoolean()) {
                break;
            }
            PlanSearch.Config c = new PlanSearch.Config();
            c.threads = 1;
            c.maxWork = AGAIN_WORK;
            c.maxTicks = most;
            c.cancelled = config.cancelled;
            c.waterBeside = false;
            c.onRoute = (k, y) -> {
                ButtonAim.Pressed next = aim.joined(t.at.plain, start, k, y);
                if (next != null && (found[0] == null || next.keys.length < found[0].keys.length)) {
                    found[0] = next;
                }
            };
            FastWorld[] later = t.press.timeline(t.at.plain, start.click);
            PlanSearch.Result r = new PlanSearch(later[from], Arrays.copyOfRange(later, from, later.length), start.after, goal, c).run();
            synchronized (this) {
                work += r.work;
            }
        }
        return found[0];
    }

    private synchronized ButtonAim.Pressed best() {
        return best;
    }

    private boolean landed(ButtonAim aim, Task t, int[] keys, float[] yaws) {
        if (keys.length >= left(t.at)) {
            return false;
        }
        ButtonAim.Pressed route = aim.aim(t.at.plain, keys, yaws, Math.min(t.click, keys.length - 1), t.click == ButtonAim.ANY ? 2 * AIMS : AIMS, config.cancelled);
        if (route == null) {
            route = again(aim, t, keys, yaws);
        }
        return settled(t, route, keys.length);
    }

    private boolean settled(Task t, ButtonAim.Pressed found, int wanted) {
        ButtonAim.Pressed route = found == null || t.at == base ? found : new ButtonAim(origin, reach, t.press).after(plain, t.at.keys, t.at.yaws, found);
        synchronized (this) {
            landings++;
            if (route == null) {
                missed++;
                return false;
            }
            if (route.keys.length >= limit()) {
                return false;
            }
            best = route;
            note.append(String.format(Locale.ROOT, ", %d (click %d, cost %.0f) at %.2fs", route.keys.length, route.click, route.cost, (System.nanoTime() - began) / 1e9));
        }
        config.onRoute.accept(route);
        return route.keys.length - t.at.keys.length <= wanted;
    }
}

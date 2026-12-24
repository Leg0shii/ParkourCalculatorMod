package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.route.near.PlanArea;
import de.legoshi.parkourcalc.core.route.near.PlanForward;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import de.legoshi.parkourcalc.core.route.smooth.PlanCalm;
import de.legoshi.parkourcalc.core.route.smooth.RouteSiblings;
import de.legoshi.parkourcalc.core.route.smooth.WaveRoute;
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
import java.util.function.IntConsumer;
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

        void refused(long since) {
            spent += (System.nanoTime() - since) / NANOS_PER_WORK;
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
    private static final int HANDS = 4;
    private static final double FASTEST = 0.45;
    private static final long SLICE = 300_000L;
    private static final long NANOS_PER_WORK = 300L;
    private static final double ANY_SHARE = 4.0;
    private static final double LATER = 5.0;
    private static final long QUICK_NANOS = 500_000_000L;
    private static final long EASIER_NANOS = 3_000_000_000L;
    private static final long BEFORE_NANOS = 1_000_000_000L;
    private static final long AFTER_NANOS = 1_500_000_000L;
    private static final long LAST_NANOS = 1_000_000_000L;
    private static final int LEAST_AFTER = 5;
    private static final double BEFORE_ROOM = 1.0e-3;
    private static final double BEFORE_MOTION = 3.0e-4;
    private static final double SAME_LEVEL = 1.0e-7;
    private static final int AIMS = 6;
    private static final int AGAIN = 8;
    private static final int SLACK = 2;
    private static final long AGAIN_WORK = 150_000L;
    private static final int MOST_BACK = 64;
    private static final long EASED_ENOUGH = 1_000_000_000L;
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
    private final GoalReach reach;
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
        this.reach = GoalReach.of(goal);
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
        List<PressedBlocks> out = PressedBlocks.findSwitches(world, low, high);
        out.addAll(PressedBlocks.findReleases(world, low, high));
        List<PressedBlocks> hands = PressedBlocks.findByHand(world, low, high);
        hands.sort((x, y) -> Double.compare(detour(x, origin, r), detour(y, origin, r)));
        out.addAll(hands.subList(0, Math.min(HANDS, hands.size())));
        return out;
    }

    public ButtonAim.Pressed run(List<PressedBlocks> buttons) {
        List<PressedBlocks> order = new ArrayList<PressedBlocks>(buttons);
        order.sort((x, y) -> turn(x) != turn(y) ? Integer.compare(turn(x), turn(y)) : Double.compare(detour(x), detour(y)));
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

    private static int turn(PressedBlocks press) {
        return press.after > 0 ? 2 : press.byHand() ? 1 : 0;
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

    private ButtonAim.Pressed calm(ButtonAim.Pressed route, long nanos, int threads) {
        return new ButtonAim(origin, reach, route.press).calm(plain, route, nanos, threads, config.cancelled);
    }

    public ButtonAim.Pressed smooth(ButtonAim.Pressed route, int threads, Consumer<ButtonAim.Pressed> onCalmer) {
        ButtonAim.Pressed out = calmer(route, calm(route, QUICK_NANOS, threads), onCalmer);
        out = calmer(out, easier(out, EASIER_NANOS, threads), onCalmer);
        out = calmer(out, calmBefore(out, BEFORE_NANOS, threads), onCalmer);
        out = calmer(out, calmAfter(out, AFTER_NANOS, threads), onCalmer);
        return calmer(out, calm(out, LAST_NANOS, threads), onCalmer);
    }

    ButtonAim.Pressed quick(ButtonAim.Pressed route, long nanos, int threads) {
        ButtonAim.Pressed next = calm(route, nanos, threads);
        return next.cost < route.cost ? next : route;
    }

    private ButtonAim.Pressed calmer(ButtonAim.Pressed route, ButtonAim.Pressed next, Consumer<ButtonAim.Pressed> onCalmer) {
        if (next.cost >= route.cost || config.cancelled.getAsBoolean()) {
            return route;
        }
        onCalmer.accept(next);
        return next;
    }

    private ButtonAim.Pressed calmAfter(ButtonAim.Pressed route, long nanos, int threads) {
        ButtonAim aim = new ButtonAim(origin, reach, route.press);
        ButtonAim.Start start = aim.pressed(plain, route);
        int from = route.click + 1;
        if (route.keys.length - from < LEAST_AFTER || config.cancelled.getAsBoolean()) {
            return route;
        }
        long until = System.nanoTime() + nanos;
        FastWorld[] later = Arrays.copyOfRange(route.press.timeline(plain, route.click), from, plain.length);
        double[] rect = WaveRoute.calmRect(goal, start.after);
        RouteSiblings.Solver solver = (keys, yaws, c) -> PlanCalm.solve(later[0], later, start.after, keys, yaws, reach, rect, c);
        PlanCalm.Config c = new PlanCalm.Config();
        c.nanos = nanos / 3;
        c.threads = threads;
        c.cancelled = config.cancelled;
        int[] keys = Arrays.copyOfRange(route.keys, from, route.keys.length);
        float[] yaws = Arrays.copyOfRange(route.yaws, from, route.keys.length);
        PlanCalm.Result plan = solver.calm(keys, yaws, c);
        plan = plan == null || !plan.found ? null : plan;
        RouteSiblings.Config s = new RouteSiblings.Config();
        s.threads = threads;
        s.nanos = until - System.nanoTime();
        s.cancelled = config.cancelled;
        RouteSiblings siblings = new RouteSiblings(later[0], later, start.after, goal, solver, s);
        PlanCalm.Result out = siblings.calmest(keys, yaws, plan);
        ButtonAim.Pressed joined = out == null ? null : aim.joined(plain, start, out.keys, out.yaws);
        synchronized (this) {
            note.append(String.format(Locale.ROOT, ", after the click rate %.0f to %.0f, cost %.0f to %.0f", plan == null ? -1.0 : plan.cost, out == null ? -1.0 : out.cost, route.cost, joined == null ? -1.0 : joined.cost));
        }
        return joined == null || joined.cost >= route.cost ? route : joined;
    }

    private ButtonAim.Pressed calmBefore(ButtonAim.Pressed route, long nanos, int threads) {
        int n = route.click - 1;
        if (n < LEAST_AFTER || config.cancelled.getAsBoolean()) {
            return route;
        }
        ButtonAim aim = new ButtonAim(origin, reach, route.press);
        FastPlayer end = ButtonAim.play(plain, origin, Arrays.copyOf(route.keys, n), Arrays.copyOf(route.yaws, n))[n];
        PlanCalm.Config c = new PlanCalm.Config();
        c.nanos = nanos;
        c.threads = threads;
        c.cancelled = config.cancelled;
        c.after = route.yaws[n];
        c.motion = new double[]{end.motionX - BEFORE_MOTION, end.motionX + BEFORE_MOTION, end.motionZ - BEFORE_MOTION, end.motionZ + BEFORE_MOTION};
        double[] rect = {end.posX - BEFORE_ROOM, end.posX + BEFORE_ROOM, end.posZ - BEFORE_ROOM, end.posZ + BEFORE_ROOM};
        GoalReach there = p -> p.onGround == end.onGround && Math.abs(p.posY - end.posY) < SAME_LEVEL && Math.abs(p.motionY - end.motionY) < SAME_LEVEL
                && Math.abs(p.posX - end.posX) <= BEFORE_ROOM + SAME_LEVEL && Math.abs(p.posZ - end.posZ) <= BEFORE_ROOM + SAME_LEVEL
                && Math.abs(p.motionX - end.motionX) <= 2.0 * BEFORE_MOTION && Math.abs(p.motionZ - end.motionZ) <= 2.0 * BEFORE_MOTION;
        PlanCalm.Result out = PlanCalm.solve(plain[0], plain, origin, Arrays.copyOf(route.keys, n), Arrays.copyOf(route.yaws, n), there, rect, c);
        ButtonAim.Pressed next = null;
        if (out.found) {
            int[] keys = Arrays.copyOf(route.keys, route.click + 1);
            float[] yaws = Arrays.copyOf(route.yaws, route.click + 1);
            System.arraycopy(out.keys, 0, keys, 0, n);
            System.arraycopy(out.yaws, 0, yaws, 0, n);
            next = aim.rejoined(plain, route, aim.pressed(plain, route.as(keys, yaws)), route.keys.length);
        }
        synchronized (this) {
            note.append(String.format(Locale.ROOT, ", before the click rate %.0f, cost %.0f to %.0f", out.found ? out.cost : -1.0, route.cost, next == null ? -1.0 : next.cost));
        }
        return next == null || next.cost >= route.cost ? route : next;
    }

    private ButtonAim.Pressed easier(ButtonAim.Pressed route, long nanos, int threads) {
        int ticks = route.keys.length;
        long until = System.nanoTime() + nanos;
        AtomicLong gained = new AtomicLong(Long.MAX_VALUE);
        BooleanSupplier over = () -> config.cancelled.getAsBoolean() || System.nanoTime() > until || System.nanoTime() - EASED_ENOUGH > gained.get();
        ButtonAim aim = new ButtonAim(origin, reach, route.press);
        List<ButtonAim.Start> starts = new ArrayList<ButtonAim.Start>();
        List<ButtonAim.Pressed> back = new ArrayList<ButtonAim.Pressed>();
        share(threads, aim.easedParts(route), over, part -> {
            List<ButtonAim.Start> some = aim.eased(plain, route, ticks, part);
            for (ButtonAim.Start start : some) {
                ButtonAim.Pressed one = over.getAsBoolean() ? null : aim.rejoined(plain, route, start, ticks);
                if (one != null) {
                    synchronized (back) {
                        back.add(one);
                    }
                }
            }
            synchronized (starts) {
                starts.addAll(some);
            }
        });
        back.sort((x, y) -> Double.compare(x.cost, y.cost));
        starts.sort((x, y) -> Double.compare(x.loss, y.loss));
        double listed = (System.nanoTime() - until + nanos) / 1e9;
        int near = Math.min(back.size(), MOST_BACK);
        ButtonAim.Pressed[] found = {route};
        int[] counts = new int[2];
        share(threads, near + starts.size(), over, i -> {
            ButtonAim.Pressed one = i < near ? back.get(i) : rest(aim, route.press, starts.get(i - near), ticks, over);
            ButtonAim.Pressed calm = one == null ? null : aim.calm(plain, one, EASED_NANOS, 1, over);
            synchronized (counts) {
                counts[0]++;
                counts[1] += calm == null ? 0 : 1;
                if (calm != null && calm.cost < found[0].cost) {
                    found[0] = calm;
                    gained.set(System.nanoTime());
                }
            }
        });
        synchronized (this) {
            note.append(String.format(Locale.ROOT, ", easier: %d starts and %d back on the path in %.2fs, %d tried, %d landed, cost %.0f to %.0f", starts.size(), back.size(), listed, counts[0], counts[1], route.cost, found[0].cost));
        }
        return found[0];
    }

    private static void share(int threads, int count, BooleanSupplier over, IntConsumer each) {
        AtomicInteger next = new AtomicInteger();
        Runnable work = () -> {
            for (int i = next.getAndIncrement(); i < count && !over.getAsBoolean(); i = next.getAndIncrement()) {
                each.accept(i);
            }
        };
        Thread[] crew = new Thread[Math.max(1, threads)];
        for (int i = 1; i < crew.length; i++) {
            crew[i] = new Thread(work, "pkc-route-eased");
            crew[i].setDaemon(true);
            crew[i].start();
        }
        work.run();
        for (int i = 1; i < crew.length; i++) {
            try {
                crew[i].join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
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

    public PressRoute alone(ButtonAim.Pressed route) {
        return PressRoute.of(origin, route, plain, goal);
    }

    private double detour(PressedBlocks press) {
        return detour(press, origin, PlanArea.closed(goal.region(), origin));
    }

    private static double detour(PressedBlocks press, FastPlayer origin, AABB r) {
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
                one.lag = known.ticks.lag(click + t.press.after, length);
                more.add(one);
            }
        }
        if (!any && t.length != length) {
            double lag = known.ticks.lag(t.click + t.press.after, length);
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
        c.view = ways.map.at(any ? ways.map.timed.changing(0, ButtonAim.OPEN_FROM + t.press.after, Integer.MAX_VALUE) : ways.map.timed.changing(0, t.click + t.press.after, t.click + t.press.ticks));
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
        long before = System.nanoTime();
        if (!aim.seesOnTheWay(t.at.plain, keys, yaws, t.click)) {
            t.refused(before);
            return settled(t, null, keys.length);
        }
        ButtonAim.Pressed route = aim.aim(t.at.plain, keys, yaws, Math.min(t.click, keys.length - 1), t.click == ButtonAim.ANY ? 2 * AIMS : AIMS, config.cancelled);
        if (route == null) {
            route = again(aim, t, keys, yaws);
        }
        if (route == null) {
            t.refused(before);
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

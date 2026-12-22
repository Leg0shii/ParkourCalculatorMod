package de.legoshi.parkourcalc.core.routesearch;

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
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

public final class ButtonRoutes {

    public static final class Config {
        public int threads = 1;
        public int maxTicks = 110;
        public long firstWork = 300_000L;
        public int growth = 4;
        public int rounds = 4;
        public BooleanSupplier cancelled = () -> false;
        public IntSupplier shortest = () -> 0;
        public Consumer<ButtonAim.Pressed> onRoute = r -> { };
    }

    private static final class Task {
        final PressedBlocks press;
        final int click;
        final int round;
        final double rank;
        final int least;

        Task(PressedBlocks press, int click, int round, double rank, int least) {
            this.least = least;
            this.press = press;
            this.click = click;
            this.round = round;
            this.rank = rank;
        }
    }

    private static final class Shared {
        boolean drawn;
        PlanForward ways;
    }

    private static final int AROUND = 16;
    private static final double FASTEST = 0.45;
    private static final int STRIDE = 4;
    private static final long ANY_SHARE = 6L;
    private static final double LATER = 30.0;
    private static final int AIMS = 6;
    private static final int AGAIN = 8;
    private static final int SLACK = 2;
    private static final long AGAIN_WORK = 150_000L;

    private final FastWorld[] plain;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private final Config config;
    private final PriorityQueue<Task> open = new PriorityQueue<Task>((x, y) -> Double.compare(x.rank, y.rank));
    private final StringBuilder note = new StringBuilder();
    private final long began = System.nanoTime();
    private final Map<PressedBlocks, Shared> maps = new IdentityHashMap<PressedBlocks, Shared>();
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
            int first = soonest(press);
            open.add(new Task(press, ButtonAim.ANY, 0, LATER * order.indexOf(press) - 1.0, 1));
            for (int click = first; click < config.maxTicks; click++) {
                int off = click - first;
                open.add(new Task(press, click, 0, LATER * order.indexOf(press) + off + (off % STRIDE == 0 ? 0.0 : off % 2 == 0 ? 8.0 : 16.0), 1));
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

    public synchronized String note() {
        return String.format(Locale.ROOT, "%d plans, %d landed, %d without a look, %.1fM work, %.2fs%s", plans, landings, missed, work / 1e6, (System.nanoTime() - began) / 1e9, note);
    }

    public ButtonAim.Pressed calm(ButtonAim.Pressed route, long nanos, int threads) {
        return new ButtonAim(origin, reach, route.press).calm(plain, route, nanos, threads, config.cancelled);
    }

    public boolean holds(ButtonAim.Pressed route) {
        return new ButtonAim(origin, reach, route.press).holds(plain, route);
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
        int most = best == null ? config.maxTicks : best.keys.length;
        int other = config.shortest.getAsInt();
        return other > 0 ? Math.min(most, other - 1) : most;
    }

    private synchronized Task next() {
        while (failure == null && !config.cancelled.getAsBoolean()) {
            Task t = open.poll();
            if (t != null && t.click < limit() && (best == null || t.round < 2 || t.click + 1 < limit())) {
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
            Task more = null;
            try {
                more = plan(t);
            } catch (Throwable e) {
                synchronized (this) {
                    failure = e;
                }
            }
            synchronized (this) {
                busy--;
                if (more != null) {
                    open.add(more);
                }
                notifyAll();
            }
        }
    }

    private PlanForward shared(PressedBlocks press) {
        Shared known;
        synchronized (this) {
            known = maps.computeIfAbsent(press, k -> new Shared());
        }
        synchronized (known) {
            if (!known.drawn) {
                known.drawn = true;
                PlanSearch.Config c = new PlanSearch.Config();
                c.maxTicks = config.maxTicks;
                c.cancelled = config.cancelled;
                c.anyTick = true;
                PlanForward ways = PlanSearch.mapped(plain[0], press.timeline(plain, 1), origin, goal, c);
                known.ways = ways == null || ways.map.timed == null ? null : ways;
            }
            return known.ways;
        }
    }

    private Task plan(Task t) {
        boolean any = t.click == ButtonAim.ANY;
        long budget = any ? ANY_SHARE * config.firstWork : config.firstWork;
        for (int i = 0; i < t.round; i++) {
            budget *= config.growth;
        }
        ButtonAim aim = new ButtonAim(origin, reach, t.press);
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.maxWork = budget;
        c.maxTicks = Math.max(1, limit());
        c.cancelled = () -> config.cancelled.getAsBoolean() || t.click >= limit();
        c.onRoute = (keys, yaws) -> landed(aim, t, keys, yaws);
        PlanForward ways = shared(t.press);
        if (ways == null) {
            return null;
        }
        if (t.click >= limit() || ways.firstGoalTick > limit()) {
            return null;
        }
        c.mapped = ways;
        c.view = ways.map.at(any ? ways.map.timed.changing(0, ButtonAim.OPEN_FROM, Integer.MAX_VALUE) : ways.map.timed.changing(0, t.click, t.click + t.press.ticks + 1));
        c.leastTicks = t.least;
        c.waterBeside = false;
        PlanSearch.Result r = new PlanSearch(plain[0], any ? t.press.openFrom(plain, ButtonAim.OPEN_FROM) : t.press.timeline(plain, t.click), origin, goal, c).run();
        synchronized (this) {
            plans++;
            work += r.work;
        }
        if (r.found && r.ticks + 1 < limit()) {
            return new Task(t.press, t.click, t.round, t.rank + 1.0, r.ticks + 1);
        }
        boolean more = r.covered && r.work >= budget && t.round + 1 < config.rounds;
        return more ? new Task(t.press, t.click, t.round + 1, any ? t.rank + 6.0 : t.rank + 40.0 * (t.round + 1), t.least) : null;
    }

    private ButtonAim.Pressed again(ButtonAim aim, Task t, int[] keys, float[] yaws) {
        List<ButtonAim.Start> starts = aim.starts(plain, keys, yaws, t.click);
        ButtonAim.Pressed[] found = new ButtonAim.Pressed[1];
        int tried = 0;
        for (ButtonAim.Start start : starts) {
            int from = start.keys.length;
            int most = Math.min(best() == null ? keys.length + SLACK : limit() - 1, found[0] == null ? limit() : found[0].keys.length - 1) - from;
            if (tried++ >= AGAIN || most < 1 || config.cancelled.getAsBoolean()) {
                break;
            }
            PlanSearch.Config c = new PlanSearch.Config();
            c.threads = 1;
            c.maxWork = AGAIN_WORK;
            c.maxTicks = most;
            c.cancelled = config.cancelled;
            c.waterBeside = false;
            c.onRoute = (k, y) -> {
                ButtonAim.Pressed next = aim.joined(plain, start, k, y);
                if (next != null && (found[0] == null || next.keys.length < found[0].keys.length)) {
                    found[0] = next;
                }
            };
            FastWorld[] later = t.press.timeline(plain, start.click);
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

    private void landed(ButtonAim aim, Task t, int[] keys, float[] yaws) {
        if (keys.length > limit()) {
            return;
        }
        ButtonAim.Pressed route = aim.aim(plain, keys, yaws, Math.min(t.click, keys.length - 1), t.click == ButtonAim.ANY ? 2 * AIMS : AIMS, config.cancelled);
        if (route == null) {
            route = again(aim, t, keys, yaws);
        }
        synchronized (this) {
            landings++;
            if (route == null) {
                missed++;
                return;
            }
            if (route.keys.length > limit() || best != null && route.keys.length == best.keys.length && route.cost >= best.cost) {
                return;
            }
            best = route;
            note.append(String.format(Locale.ROOT, ", %d (click %d, cost %.0f) at %.2fs", keys.length, route.click, route.cost, (System.nanoTime() - began) / 1e9));
        }
        config.onRoute.accept(route);
    }
}

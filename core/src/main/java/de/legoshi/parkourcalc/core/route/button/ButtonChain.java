package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.solver.WorkDeadline;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.route.near.PlanArea;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

public final class ButtonChain {

    public static final class Config {
        public int threads = 1;
        public int maxTicks = 110;
        public BooleanSupplier cancelled = () -> false;
        public IntSupplier shortest = () -> 0;
        public Consumer<PressRoute> onRoute = r -> { };
    }

    private static final class Place {
        final PressRoute way;
        final FastPlayer origin;
        final FastWorld[] plain;
        final Map<List<Integer>, Integer> held;

        Place(PressRoute way, FastPlayer origin, FastWorld[] plain, Map<List<Integer>, Integer> held) {
            this.way = way;
            this.origin = origin;
            this.plain = plain;
            this.held = held;
        }

        int ticks() {
            return way == null ? 0 : way.keys.length;
        }

        int presses() {
            return way == null ? 0 : way.legs.size();
        }
    }

    private static final class Task {
        final Place at;
        final PressedBlocks press;
        final ConstraintGoal onto;
        final Object spot;
        final double rank;
        final boolean again;

        Task(Place at, PressedBlocks press, ConstraintGoal onto, Object spot, double rank) {
            this(at, press, onto, spot, rank, false);
        }

        private Task(Place at, PressedBlocks press, ConstraintGoal onto, Object spot, double rank, boolean again) {
            this.at = at;
            this.press = press;
            this.onto = onto;
            this.spot = spot;
            this.rank = rank;
            this.again = again;
        }

        Task later() {
            return new Task(at, press, onto, spot, rank + LATER, true);
        }
    }

    private static final int MOST_PRESSES = 6;
    private static final int MOST_EACH = 10;
    private static final double PER_BLOCK = 4.0;
    private static final double PER_BLOCK_UP = 8.0;
    private static final double PER_PRESS = 2.0;
    private static final double SIDE = 0.3;
    private static final double EDGE = 1.0e-4;
    private static final double LATER = 12.0;
    private static final long FIRST_NANOS = 1_500_000_000L;
    private static final long TASK_NANOS = 6_000_000_000L;
    private static final long SETTLE_NANOS = 300_000_000L;
    private static final long CALM_NANOS = 200_000_000L;

    private final FastPlayer origin;
    private final FastWorld[] plain;
    private final RouteGoal goal;
    private final Config config;
    private final PriorityQueue<Task> open = new PriorityQueue<Task>((x, y) -> Double.compare(x.rank, y.rank));
    private final Map<Object, Integer> reached = new HashMap<Object, Integer>();
    private final StringBuilder note = new StringBuilder();
    private final long began = System.nanoTime();
    private int busy;
    private int tried;
    private PressRoute best;
    private Throwable failure;

    public ButtonChain(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, Config config) {
        this.plain = new FastWorld[config.maxTicks + 1];
        for (int i = 0; i < plain.length; i++) {
            plain[i] = timeline == null || timeline.length == 0 ? world : timeline[Math.min(i, timeline.length - 1)];
        }
        this.origin = origin.copy();
        this.goal = goal;
        this.config = config;
    }

    public PressRoute run() {
        expand(new Place(null, origin, plain, Collections.<List<Integer>, Integer>emptyMap()));
        Thread[] crew = new Thread[Math.max(1, config.threads)];
        for (int i = 1; i < crew.length; i++) {
            crew[i] = new Thread(this::work, "pkc-route-chain-press");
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
        return String.format(Locale.ROOT, "%d legs tried, %.2fs%s", tried, (System.nanoTime() - began) / 1e9, note);
    }

    private synchronized int limit() {
        int most = best == null ? config.maxTicks + 1 : best.keys.length;
        int other = config.shortest.getAsInt();
        return other > 0 ? Math.min(most, other) : most;
    }

    private void expand(Place at) {
        List<Task> more = new ArrayList<Task>();
        List<PressedBlocks> all = ButtonRoutes.buttons(at.plain[0], at.origin, goal);
        for (PressedBlocks press : all.subList(0, Math.min(MOST_EACH, all.size()))) {
            Integer until = at.held.get(cell(press.button));
            if (until != null && until > at.ticks()) {
                continue;
            }
            double from = at.ticks() + press.after + PER_PRESS * at.presses();
            if (at.way != null) {
                more.add(new Task(at, press, null, null, from + ahead(at.origin.posX, at.origin.posY, at.origin.posZ)));
            }
            FastWorld moved = press.opened(at.plain[0]);
            for (int[] hatch : press.hatches) {
                BlockKind k = moved.at(hatch[0], hatch[1], hatch[2]);
                if (k.boxCount != 1 || at.presses() + 1 >= MOST_PRESSES) {
                    continue;
                }
                double top = hatch[1] + k.boxes[4];
                more.add(new Task(at, press, onto(k.boxes, hatch, top), Arrays.asList(cell(hatch), k.meta, states(moved, all)),
                        from + ahead(hatch[0] + 0.5, top, hatch[2] + 0.5)));
            }
        }
        synchronized (this) {
            open.addAll(more);
            notifyAll();
        }
    }

    private static List<Integer> cell(int[] at) {
        return Arrays.asList(at[0], at[1], at[2]);
    }

    private static Set<Object> states(FastWorld world, List<PressedBlocks> all) {
        Set<Object> out = new HashSet<Object>();
        for (PressedBlocks press : all) {
            for (int[] at : press.hatches) {
                out.add(Arrays.asList(cell(at), world.at(at[0], at[1], at[2]).meta));
            }
        }
        return out;
    }

    private static ConstraintGoal onto(double[] box, int[] at, double top) {
        List<Constraint> on = new ArrayList<Constraint>();
        on.add(Constraint.range(Constraint.Field.X, at[0] + box[0] - SIDE + EDGE, at[0] + box[3] + SIDE - EDGE, true, true));
        on.add(Constraint.range(Constraint.Field.Z, at[2] + box[2] - SIDE + EDGE, at[2] + box[5] + SIDE - EDGE, true, true));
        on.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, top));
        return new ConstraintGoal(on, top);
    }

    private double ahead(double x, double y, double z) {
        AABB r = PlanArea.closed(goal.region(), origin);
        double dx = Math.max(0.0, Math.max(r.min.x - x, x - r.max.x));
        double dy = Math.max(0.0, Math.max(r.min.y - y, y - r.max.y));
        double dz = Math.max(0.0, Math.max(r.min.z - z, z - r.max.z));
        return PER_BLOCK * Math.sqrt(dx * dx + dz * dz) + (y < r.min.y ? PER_BLOCK_UP : PER_BLOCK) * dy;
    }

    private synchronized Task next() {
        while (failure == null && !config.cancelled.getAsBoolean()) {
            Task t = open.poll();
            if (t != null) {
                Integer known = t.spot == null ? null : reached.get(t.spot);
                if (t.at.ticks() + 1 >= limit() || known != null && known <= t.at.ticks()) {
                    continue;
                }
                busy++;
                tried++;
                return t;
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
            try {
                WorkDeadline until = WorkDeadline.in(WorkDeadline.Clock.THREAD_CPU, t.again ? TASK_NANOS : FIRST_NANOS);
                PressRoute way = leg(t.at, t.press, t.onto == null ? goal : t.onto, 1, Integer.MAX_VALUE, until);
                if (way != null) {
                    landed(t, way);
                } else if (!t.again && until.over()) {
                    synchronized (this) {
                        open.add(t.later());
                    }
                }
            } catch (Throwable e) {
                synchronized (this) {
                    failure = e;
                }
            }
            synchronized (this) {
                busy--;
                notifyAll();
            }
        }
    }

    private PressRoute leg(Place at, PressedBlocks press, RouteGoal to, int threads, int most, WorkDeadline until) {
        long[] first = new long[1];
        ButtonRoutes.Config c = config(threads);
        c.shortest = () -> Math.max(1, (most == Integer.MAX_VALUE ? limit() : most) - at.ticks());
        c.cancelled = () -> config.cancelled.getAsBoolean() || until.over() || first[0] != 0L && System.nanoTime() - first[0] > SETTLE_NANOS;
        c.onRoute = r -> first[0] = first[0] == 0L ? System.nanoTime() : first[0];
        ButtonRoutes routes = new ButtonRoutes(at.plain[0], at.plain, at.origin, to, c);
        ButtonAim.Pressed route = routes.run(Collections.singletonList(press));
        if (route == null) {
            return null;
        }
        c.cancelled = config.cancelled;
        return joined(at, routes.quick(route, CALM_NANOS, threads), to);
    }

    private ButtonRoutes.Config config(int threads) {
        ButtonRoutes.Config c = new ButtonRoutes.Config();
        c.threads = threads;
        c.maxTicks = config.maxTicks;
        c.cancelled = config.cancelled;
        return c;
    }

    private PressRoute joined(Place at, ButtonAim.Pressed route, RouteGoal to) {
        return at.way == null ? PressRoute.of(origin, route, at.plain, to) : at.way.then(route, at.plain, to);
    }

    private Place place(Place at, PressRoute way) {
        PressRoute.Leg leg = way.legs.get(way.legs.size() - 1);
        Map<List<Integer>, Integer> held = new HashMap<List<Integer>, Integer>(at.held);
        if (!leg.route.press.stays()) {
            held.put(cell(leg.route.press.button), leg.click() + leg.route.press.ticks);
        }
        return new Place(way, PressRoute.end(at.origin, leg.route, at.plain), PressRoute.later(leg.route, at.plain), held);
    }

    private void landed(Task t, PressRoute way) {
        boolean there = t.onto == null || GoalReach.of(goal).reached(way.end());
        synchronized (this) {
            if (way.keys.length >= limit()) {
                return;
            }
            note.append(String.format(Locale.ROOT, ", %d with %d at %.2fs", way.keys.length, way.legs.size(), (System.nanoTime() - began) / 1e9));
            if (there) {
                best = way;
            } else {
                Integer known = reached.get(t.spot);
                if (known != null && known <= way.keys.length) {
                    return;
                }
                reached.put(t.spot, way.keys.length);
            }
        }
        if (there) {
            config.onRoute.accept(way);
        } else {
            expand(place(t.at, way));
        }
    }

    public PressRoute smooth(PressRoute route, int threads, Consumer<PressRoute> onCalmer) {
        PressRoute out = route;
        for (int i = route.legs.size() - 1; i >= 0; i--) {
            for (int k = i; k < route.legs.size() && !config.cancelled.getAsBoolean(); k++) {
                PressRoute next = calmed(out, k, threads);
                if (next == null || next.cost() >= out.cost()) {
                    break;
                }
                out = next;
                onCalmer.accept(out);
            }
        }
        return out;
    }

    private PressRoute calmed(PressRoute route, int which, int threads) {
        Place at = new Place(null, origin, plain, Collections.<List<Integer>, Integer>emptyMap());
        for (int i = 0; i < which; i++) {
            PressRoute.Leg leg = route.legs.get(i);
            at = place(at, joined(at, leg.route, leg.goal));
        }
        PressRoute.Leg leg = route.legs.get(which);
        ButtonRoutes routes = new ButtonRoutes(at.plain[0], at.plain, at.origin, leg.goal, config(threads));
        PressRoute out = joined(at, routes.smooth(leg.route, threads, r -> { }), leg.goal);
        for (int i = which + 1; i < route.legs.size() && out != null; i++) {
            at = place(at, out);
            PressRoute.Leg rest = route.legs.get(i);
            out = leg(at, rest.route.press, rest.goal, threads, rest.from + rest.route.keys.length + 1, WorkDeadline.wallAbsolute(System.nanoTime() + TASK_NANOS));
        }
        return out;
    }
}

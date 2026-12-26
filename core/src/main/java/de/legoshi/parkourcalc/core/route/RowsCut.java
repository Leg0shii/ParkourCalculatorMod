package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.RouteRows.Played;
import de.legoshi.parkourcalc.core.route.far.StepWorlds;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RowsReturn;
import de.legoshi.parkourcalc.core.route.wild.RouteWild;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

final class RowsCut {

    private static final double SAME_HEIGHT = 1.0e-9;
    private static final double NEAR = 0.1;
    private static final double SPAN_TICKS = 12.0;
    private static final double SPAN_NANOS = 4.0e7;
    private static final long SPAN_MOST_NANOS = 600_000_000L;
    private static final long STAYS_MOST_NANOS = 10_000_000_000L;
    private static final long QUIET_NANOS = 1_500_000_000L;
    private static final long IDLE_NANOS = 20_000_000L;
    private static final int DONE = 9;

    private final Played old;
    private final Map<List<Object>, Integer> tried = new HashMap<List<Object>, Integer>();
    private final Set<List<Object>> close = Collections.newSetFromMap(new ConcurrentHashMap<List<Object>, Boolean>());
    private volatile boolean settled;
    private final int size;
    private final FastWorld[] before;
    private final FastWorld[] later;

    RowsCut(List<InputRow> route, List<InputRow> behind, FastPlayer from, FastWorld[] before, FastWorld[] later) {
        this.before = before;
        this.later = later;
        size = route.size();
        List<InputRow> all = new ArrayList<InputRow>(route);
        all.addAll(behind);
        old = RouteRows.play(all, from, worlds(0, size, all.size()));
    }

    boolean cut(Played way, int below, BooleanSupplier over, RouteEngine.Found found) {
        boolean any = false;
        for (int saved = Math.max(1, size - below + 1); saved < size; saved++) {
            int[] keys = null;
            float[] yaws = null;
            double least = Double.POSITIVE_INFINITY;
            for (int at = 0; at < way.keys.length && at + saved <= size && !over.getAsBoolean(); at++) {
                if (!same(way.states[at], old.states[at + saved])) continue;
                RowsReturn.Result back = RowsReturn.back(worlds(at, size - saved, old.keys.length), way.states[at].copy(), Arrays.copyOfRange(old.keys, at + saved, old.keys.length),
                        Arrays.copyOfRange(old.yaws, at + saved, old.yaws.length), Arrays.copyOfRange(old.states, at + saved, old.states.length), 0, null, 1, old.keys.length, over);
                if (back.keys == null) continue;
                int[] allKeys = Arrays.copyOf(way.keys, size - saved);
                float[] allYaws = Arrays.copyOf(way.yaws, size - saved);
                for (int i = at; i < allKeys.length; i++) {
                    boolean bent = i - at < back.ticks;
                    allKeys[i] = old.keys[i + saved];
                    allYaws[i] = bent ? back.yaws[i - at] : old.yaws[i + saved];
                }
                double rough = rough(way.states[0].yaw, allYaws);
                if (rough >= least) continue;
                least = rough;
                keys = allKeys;
                yaws = allYaws;
            }
            if (keys == null || !found.take(keys, yaws)) return any;
            any = true;
        }
        return any;
    }

    boolean settled() {
        return settled;
    }

    void spans(Supplier<Played> now, RouteEngine.Task task, Supplier<RouteEngine> engines, RouteEngine.Found found, int stay, Runnable then) {
        AtomicLong gain = new AtomicLong(System.nanoTime());
        BooleanSupplier quiet = () -> System.nanoTime() - gain.get() > QUIET_NANOS;
        RouteEngine.Found gains = (keys, yaws) -> {
            boolean taken = found.take(keys, yaws);
            if (taken) gain.set(System.nanoTime());
            return taken;
        };
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 1; i < task.threads; i++) {
            boolean stays = i <= stay;
            crew.add(task.beside(() -> work(now, task, engines, stays ? () -> false : quiet, stays ? STAYS_MOST_NANOS : SPAN_MOST_NANOS, gains)));
        }
        work(now, task, engines, quiet, SPAN_MOST_NANOS, gains);
        then.run();
        for (Thread t : crew) {
            try {
                t.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void work(Supplier<Played> now, RouteEngine.Task task, Supplier<RouteEngine> engines, BooleanSupplier ends, long most, RouteEngine.Found found) {
        while (!task.over() && !ends.getAsBoolean()) {
            Span span = next(now.get(), most);
            settled = span == null && most == STAYS_MOST_NANOS;
            if (span == null) {
                if (most != STAYS_MOST_NANOS) return;
                LockSupport.parkNanos(IDLE_NANOS);
                continue;
            }
            boolean done = shorten(span, task, engines.get(), found);
            if (!span.taken) {
                shorten(span, task, new RouteWild(Arrays.copyOfRange(span.way.keys, span.from, span.to), Arrays.copyOfRange(span.way.yaws, span.from, span.to), System.nanoTime()), found);
            }
            if (done) {
                synchronized (tried) {
                    tried.put(span.name(), DONE);
                }
            }
            follow(span, task, engines, found);
            if (span.late && !span.taken && now.get().keys.length < span.way.keys.length) {
                synchronized (tried) {
                    tried.remove(span.name());
                }
            }
        }
    }

    private void follow(Span span, RouteEngine.Task task, Supplier<RouteEngine> engines, RouteEngine.Found found) {
        double each = span.nanos / (double) (span.to - span.from) / (span.to - span.from);
        while (!span.taken && span.next != null && !task.over()) {
            Span to = null;
            for (int joint : joints(span.way)) {
                if (to == null && joint > span.to + 1 && !hangs(span.way, joint)) to = new Span(span.way, span.to, joint, span.next.keys, span.next.yaws, span.next.at, span.next.start);
            }
            if (to == null) return;
            to.nanos = (long) (each * (to.to - to.from) * (to.to - to.from));
            shorten(to, task, engines.get(), found);
            span = to;
        }
    }

    private static final class Span {
        private final Played way;
        private final int from;
        private final int to;
        private final int[] keys;
        private final float[] yaws;
        private final int at;
        private final FastPlayer start;
        private long nanos;
        private boolean taken;
        private boolean late;
        private Span next;

        private Span(Played way, int from, int to) {
            this(way, from, to, way.keys, way.yaws, from, way.states[from]);
        }

        private Span(Played way, int from, int to, int[] keys, float[] yaws, int at, FastPlayer start) {
            this.way = way;
            this.from = from;
            this.to = to;
            this.keys = keys;
            this.yaws = yaws;
            this.at = at;
            this.start = start;
        }

        private List<Object> name() {
            FastPlayer p = way.states[from];
            FastPlayer q = way.states[to];
            return Arrays.<Object>asList(to - from, to == way.keys.length, p.posX, p.posY, p.posZ, p.motionX, p.motionZ, q.posX, q.posY, q.posZ, q.motionX, q.motionZ);
        }
    }

    private Span next(Played way, long most) {
        if (way == null) return null;
        List<Integer> joints = joints(way);
        synchronized (tried) {
            Span out = null;
            long least = Long.MAX_VALUE;
            for (int a = 0; a < joints.size(); a++) {
                for (int b = a + 1; b < joints.size(); b++) {
                    Span span = new Span(way, joints.get(a), joints.get(b));
                    double size = (span.to - span.from) / SPAN_TICKS;
                    if (span.to - span.from < 2 || hangs(way, span.to)) continue;
                    span.nanos = (long) (SPAN_NANOS * size * size) << 2 * tried.getOrDefault(span.name(), 0);
                    long rank = close.contains(span.name()) ? span.nanos >> 2 : span.nanos;
                    if (span.nanos >= most || rank >= least) continue;
                    least = rank;
                    out = span;
                }
            }
            if (out != null) tried.merge(out.name(), 1, Integer::sum);
            return out;
        }
    }

    private List<Integer> joints(Played way) {
        List<Integer> joints = new ArrayList<Integer>();
        joints.add(0);
        for (int i = 1; i < way.keys.length; i++) if (way.states[i].onGround ? !way.states[i - 1].onGround : hangs(way, i) && !hangs(way, i - 1)) joints.add(i);
        joints.add(way.keys.length);
        return joints;
    }

    private boolean hangs(Played way, int tick) {
        return tick < way.keys.length && StepWorlds.climbs(way.states[tick], before[Math.min(tick, before.length - 1)]);
    }

    private boolean shorten(Span span, RouteEngine.Task task, RouteEngine engine, RouteEngine.Found found) {
        Played way = span.way;
        int n = way.keys.length;
        long until = System.nanoTime() + span.nanos;
        BooleanSupplier over = () -> System.nanoTime() > until;
        RouteEngine.Task part = task.to(span.to == n ? task.goal : new Near(way.states[span.to]), worlds(span.at, n, n - span.at), span.start, () -> span.to - span.at, over);
        engine.search(part, (keys, yaws) -> {
            int at = span.at + keys.length;
            int saved = span.to - at;
            if (saved <= 0) return false;
            int[] allKeys = Arrays.copyOf(span.keys, n - saved);
            float[] allYaws = Arrays.copyOf(span.yaws, n - saved);
            System.arraycopy(keys, 0, allKeys, span.at, keys.length);
            System.arraycopy(yaws, 0, allYaws, span.at, keys.length);
            if (span.to < n) {
                FastPlayer p = span.start.copy();
                Movement189 movement = Movement189.on(before[0]);
                for (int i = span.at; i < at; i++) {
                    p.yaw = allYaws[i];
                    movement.world(before[Math.min(i, before.length - 1)]);
                    movement.tick(p, allKeys[i]);
                }
                if (!same(p, way.states[span.to])) return false;
                RowsReturn.Result back = RowsReturn.back(worlds(at, n - saved, n), p, Arrays.copyOfRange(way.keys, span.to, n), Arrays.copyOfRange(way.yaws, span.to, n), Arrays.copyOfRange(way.states, span.to, n + 1), 1, n);
                if (back.keys == null) {
                    close.add(span.name());
                    if (span.next == null || at < span.next.at) span.next = new Span(way, span.to, 0, allKeys, allYaws, at, p);
                    return false;
                }
                for (int i = at; i < n - saved; i++) {
                    allKeys[i] = way.keys[i + saved];
                    allYaws[i] = i - at < back.ticks ? back.yaws[i - at] : way.yaws[i + saved];
                }
            }
            boolean taken = found.take(allKeys, allYaws);
            span.taken |= taken;
            span.late |= !taken;
            return taken;
        });
        return !over.getAsBoolean();
    }

    private static final class Near implements RouteGoal {
        private final FastPlayer p;

        private Near(FastPlayer p) {
            this.p = p;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && Math.abs(probe.position.x - p.posX) <= NEAR && Math.abs(probe.position.z - p.posZ) <= NEAR;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return new AABB(new Vec3dCore(p.posX - NEAR, p.posY, p.posZ - NEAR), new Vec3dCore(p.posX + NEAR, p.posY, p.posZ + NEAR));
        }
    }

    private static boolean same(FastPlayer p, FastPlayer q) {
        return p.onGround == q.onGround && p.sprinting == q.sprinting && p.inWater == q.inWater && Math.abs(p.posY - q.posY) < SAME_HEIGHT && Math.abs(p.motionY - q.motionY) < SAME_HEIGHT;
    }

    private static double rough(float from, float[] yaws) {
        double sum = 0.0;
        for (int i = 0; i < yaws.length; i++) {
            double turn = Math.IEEEremainder(yaws[i] - (i == 0 ? from : yaws[i - 1]), 360.0);
            sum += turn * turn;
        }
        return sum;
    }

    private FastWorld[] worlds(int from, int end, int count) {
        FastWorld[] out = new FastWorld[count + 1];
        for (int i = 0; i < out.length; i++) {
            int t = from + i;
            out[i] = t < end ? before[Math.min(t, before.length - 1)] : later[Math.min(t - end, later.length - 1)];
        }
        return out;
    }
}

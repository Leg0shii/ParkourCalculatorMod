package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RowsPlan;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

final class RouteJoint {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.joint"));
    static final int MOST_LEAD = Integer.getInteger("pkc.route.jointLead", 30);
    static final int MOST_TICKS = Integer.getInteger("pkc.route.jointTicks", 120);
    private static final long NANOS = Long.getLong("pkc.route.jointMs", 6000L) * 1_000_000L;
    static boolean fewer = Boolean.getBoolean("pkc.route.jointFewer");
    private static final long FEWER_NANOS = Long.getLong("pkc.route.jointFewerMs", 2500L) * 1_000_000L;
    private static final long FEWER_QUIET_NANOS = Long.getLong("pkc.route.jointFewerQuietMs", 700L) * 1_000_000L;
    private static final int ROUGH_TICKS = 3;
    private static final double WORTH_IT = 0.8;
    private static final double ROUGH = Double.parseDouble(System.getProperty("pkc.route.jointRough", "30"));

    static final class Written {
        private final List<InputRow> route;

        Written(List<InputRow> rows) {
            route = new ArrayList<InputRow>(rows.size());
            for (InputRow row : rows) route.add(row.copy());
        }

        int untouchedBefore(List<InputRow> rows, int end) {
            int count = 0;
            while (count < route.size() && count < end && same(rows.get(end - 1 - count), route.get(route.size() - 1 - count))) count++;
            return count;
        }

        private static boolean same(InputRow a, InputRow b) {
            for (InputRow.Key key : InputRow.Key.ALL) if (a.isKeyActive(key) != b.isKeyActive(key)) return false;
            return Objects.equals(a.getYaw(), b.getYaw()) && a.isYawLocked() == b.isYawLocked() && Objects.equals(a.getPitch(), b.getPitch())
                    && a.getHotbarSlot() == b.getHotbarSlot() && a.sameEffects(b) && !a.isTeleportEnabled();
        }
    }

    static final class Memory {
        private static final int MOST = 4;
        private final ArrayDeque<Written> last = new ArrayDeque<Written>();

        void add(List<InputRow> rows) {
            last.addFirst(new Written(rows));
            while (last.size() > MOST) last.removeLast();
        }

        void clear() {
            last.clear();
        }

        int lead(List<InputRow> all, int end) {
            int most = 0;
            for (Written w : last) most = Math.max(most, RouteJoint.lead(w, all, end));
            return most;
        }
    }

    static final class Smooth {
        final List<InputRow> rows;
        final double[] turns;

        private Smooth(List<InputRow> rows, double[] turns) {
            this.rows = rows;
            this.turns = turns;
        }
    }

    final int first;
    final int lead;
    private final MinecraftAccess mc;
    private final Simulator simulator;
    private final Checkpoint start;
    private final RouteSearch.Patches patches;
    private final ConstraintGoal between;
    private final ConstraintGoal goal;
    private final List<InputRow> rows;
    private final List<InputRow> longer;
    private final int threads;
    private final RouteCrew crew;
    private final Thread thread;
    private final Thread beside;
    private final List<WaveRoute> calming = new CopyOnWriteArrayList<WaveRoute>();
    private volatile FastRoute fast;
    private volatile boolean cancelled;
    private volatile Smooth calm;
    private volatile Smooth calmLonger;
    private volatile String note = "";

    RouteJoint(MinecraftAccess mc, Simulator simulator, Checkpoint start, int first, int lead, List<InputRow> rows,
               List<InputRow> longer, RouteSearch.Patches patches, ConstraintGoal between, ConstraintGoal goal, int threads, RouteCrew crew) {
        this.mc = mc;
        this.simulator = simulator;
        this.start = start;
        this.first = first;
        this.lead = lead;
        this.rows = rows;
        this.longer = longer;
        this.patches = patches;
        this.between = between;
        this.goal = goal;
        this.threads = threads;
        this.crew = crew;
        thread = crew.thread("pkc-route-joint", this::run);
        beside = longer == null ? null : crew.thread("pkc-route-joint-longer", () -> calmLonger = smooth(longer, lead, true));
    }

    static int lead(Written written, List<InputRow> all, int end) {
        if (written == null || end >= all.size()) return 0;
        int most = Math.min(MOST_LEAD, written.untouchedBefore(all, end));
        InputRow next = all.get(end);
        for (int i = 0; i < most; i++) {
            InputRow row = all.get(end - 1 - i);
            boolean looks = row.getPitch() != null && row.getPitch() != 0f;
            if (looks || row.isYawLocked() || row.isKeyActive(InputRow.Key.LEFT_CLICK) || row.isKeyActive(InputRow.Key.RIGHT_CLICK)
                    || !row.sameEffects(next)) return i;
        }
        return most;
    }

    static boolean rough(List<InputRow> rows) {
        for (int i = 0; i < Math.min(ROUGH_TICKS, rows.size()); i++) {
            Float turn = rows.get(i).getYaw();
            if (turn != null && Math.abs(turn) > ROUGH) return true;
        }
        return false;
    }

    void begin() {
        thread.start();
    }

    boolean running() {
        return thread.isAlive();
    }

    void cancel() {
        cancelled = true;
        for (WaveRoute w : calming) w.cancel();
    }

    Smooth calm() {
        return cancelled ? null : calm;
    }

    Smooth longer() {
        return cancelled ? null : calmLonger;
    }

    String note() {
        return note;
    }

    private void run() {
        try {
            int most = longer == null ? rows.size() : Math.max(rows.size(), longer.size());
            fast = mc.runOnServerThread(() -> FastRoute.build(mc, simulator, start, around(), patches, first, most));
            if (fast == null) return;
            List<InputRow> shorter = fewer ? fewer() : null;
            if (shorter != null) {
                calm = smooth(shorter, between(shorter), true);
                return;
            }
            if (!rough(rows.subList(lead, rows.size()))) return;
            if (beside != null) beside.start();
            Smooth shortest = smooth(rows, lead, false);
            if (shortest == null) return;
            if (beside != null) beside.join();
            calm = shortest;
        } catch (InterruptedException stopped) {
            tell("stopped; ");
        } catch (RuntimeException failed) {
            tell("failed: " + failed);
        } finally {
            if (calm == null) cancel();
        }
    }

    private List<InputRow> fewer() {
        final long began = System.nanoTime();
        final AtomicReference<List<InputRow>> best = new AtomicReference<List<InputRow>>();
        final AtomicInteger offered = new AtomicInteger();
        final AtomicReference<List<InputRow>> shortest = new AtomicReference<List<InputRow>>(rows);
        final AtomicReference<Double> foundAt = new AtomicReference<Double>(0.0);
        FastWorld[] timeline = fast.timeline(patches, first, rows.size());
        FastWorld world = timeline != null ? timeline[0] : fast.world;
        RowsPlan.Config c = new RowsPlan.Config();
        c.threads = threads;
        c.thread = crew::thread;
        c.cancelled = () -> {
            long most = best.get() == null ? FEWER_NANOS : Math.min(FEWER_NANOS, FEWER_QUIET_NANOS + (long) (1.5e9 * foundAt.get()));
            return cancelled || System.nanoTime() - began > most;
        };
        c.shortest = () -> {
            List<InputRow> now = best.get();
            return now == null ? 0 : now.size();
        };
        c.onRoute = found -> {
            offered.incrementAndGet();
            shortest.accumulateAndGet(found, RouteJoint::shorter);
            if (found.size() <= lead || found.size() >= rows.size() || standsBetween(found).isEmpty()) return;
            synchronized (best) {
                if (best.get() != null && best.get().size() <= found.size()) return;
                foundAt.set((System.nanoTime() - began) / 1e9);
                best.set(found);
            }
        };
        FastPlayer from = ((FastSimulator.State) fast.start).player.copy();
        from.speed = rows.get(0).getSpeedAmplifier();
        from.jumpBoost = rows.get(0).getJumpBoostAmplifier();
        from.slowness = rows.get(0).getSlownessAmplifier();
        new RowsPlan(world, timeline, from, goal, new WaveRoute(world, fast.start, goal, null, rows.get(0)).timeline(timeline), c).run(rows);
        List<InputRow> found = best.get();
        boolean holds = found != null && mc.runOnServerThread(() -> holds(found, between(found)));
        tell(String.format(Locale.ROOT, "fewer: %d to %d at %.1f s, %d offered, shortest %d between at %s, %.1f s; ", rows.size(),
                holds ? found.size() : rows.size(), foundAt.get(), offered.get(), shortest.get().size(), standsBetween(shortest.get()), (System.nanoTime() - began) / 1e9));
        return holds && !cancelled ? found : null;
    }

    private static List<InputRow> shorter(List<InputRow> old, List<InputRow> now) {
        return old == null || now.size() < old.size() ? now : old;
    }

    private int between(List<InputRow> found) {
        int nearest = -1;
        for (int tick : standsBetween(found)) if (nearest < 0 || Math.abs(tick - lead) < Math.abs(nearest - lead)) nearest = tick;
        return nearest;
    }

    private List<Integer> standsBetween(List<InputRow> found) {
        FastWorld[] timeline = fast.timeline(patches, first, rows.size());
        FastWorld world = timeline != null ? timeline[0] : fast.world;
        Movement189 movement = Movement189.on(world);
        FastSimulator sim = new FastSimulator(movement);
        sim.restoreCheckpoint(fast.start);
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i < found.size(); i++) {
            sim.applyInput(found.get(i));
            movement.world(timeline == null ? world : timeline[Math.min(i, timeline.length - 1)]);
            sim.tick();
            if (between.reached(RouteProbe.read(sim))) out.add(i + 1);
        }
        return out;
    }

    private synchronized void tell(String more) {
        note += more;
    }

    private Smooth smooth(List<InputRow> from, int middle, boolean keepsOld) {
        long begin = System.nanoTime();
        FastWorld[] timeline = fast.timeline(patches, first, from.size());
        WaveRoute wave = new WaveRoute(timeline != null ? timeline[0] : fast.world, fast.start, goal, null, from.get(0))
                .timeline(timeline).threads(threads).via(middle, between.region());
        wave.seeksCalmerLength = false;
        if (cancelled) return null;
        if (!wave.lands(from)) {
            tell("these rows do not land here; ");
            return null;
        }
        double[] now = wave.turns(from);
        calming.add(wave);
        Thread clock = clock(wave);
        if (!cancelled) wave.calm(from);
        clock.interrupt();
        List<InputRow> best = null;
        double[] least = now;
        int off = 0;
        for (List<InputRow> choice : wave.calmChoices) {
            if (choice.size() != from.size()) continue;
            double[] turns = wave.turns(choice);
            if (turns[3] >= least[3] || turns[2] > now[2]) continue;
            if (mc.runOnServerThread(() -> holds(choice, middle))) {
                best = choice;
                least = turns;
            } else {
                off++;
            }
        }
        tell(String.format(Locale.ROOT, "%d with %d before in %.1f s, largest %.0f to %.0f, sum %.0f to %.0f, worth %.1f to %.1f, %d choices, %d refused; ",
                from.size(), lead, (System.nanoTime() - begin) / 1e9, now[2], least[2], now[1], least[1], now[3], least[3],
                wave.calmChoices.size(), off));
        if (best != null && worthIt(now, least)) return new Smooth(best, least);
        return keepsOld ? new Smooth(from, now) : null;
    }

    static boolean worthIt(double[] now, double[] fresh) {
        return fresh[3] <= WORTH_IT * now[3];
    }

    private static Thread clock(WaveRoute wave) {
        Thread clock = new Thread(() -> {
            try {
                Thread.sleep(NANOS / 1_000_000L);
            } catch (InterruptedException done) {
                return;
            }
            wave.cancel();
        }, "pkc-route-joint-clock");
        clock.setDaemon(true);
        clock.start();
        return clock;
    }

    private AABB around() {
        AABB a = goal.region();
        AABB b = between.region();
        return new AABB(new Vec3dCore(Math.min(a.min.x, b.min.x), Math.min(a.min.y, b.min.y), Math.min(a.min.z, b.min.z)),
                new Vec3dCore(Math.max(a.max.x, b.max.x), Math.max(a.max.y, b.max.y), Math.max(a.max.z, b.max.z)));
    }

    private boolean holds(List<InputRow> choice, int middle) {
        String missed = fast.verify(simulator, start, choice, patches, first, goal);
        if (missed != null) {
            tell(missed + "; ");
            return false;
        }
        try {
            simulator.restoreCheckpoint(start);
            for (int i = 0; i < middle; i++) {
                simulator.setBlockPatches(patches.at(first + i));
                simulator.applyInput(choice.get(i));
                simulator.tick();
            }
            RouteProbe at = RouteProbe.read(simulator);
            if (!between.reached(at)) tell(String.format(Locale.ROOT, "refused at %.4f %.4f %.4f ground %b; ", at.position.x, at.position.y, at.position.z, at.onGround));
            return between.reached(at);
        } finally {
            simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
        }
    }
}

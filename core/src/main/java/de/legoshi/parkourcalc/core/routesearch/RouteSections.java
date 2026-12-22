package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

final class RouteSections {

    static final int WORTH_TICKS = Integer.getInteger("pkc.route.sectionTicks", 60);
    private static final int SHORTEST = Integer.getInteger("pkc.route.sectionShortest", 18);
    private static final int LONGEST = Integer.getInteger("pkc.route.sectionLongest", 45);
    private static final long SECTION_NANOS = Long.getLong("pkc.route.sectionEachMs", 120L) * 1_000_000L;
    private static final long JOIN_NANOS = 500_000_000L;
    private static final double ROOM = Double.parseDouble(System.getProperty("pkc.route.sectionRoom", "0.0005"));
    private static final double MOTION = Double.parseDouble(System.getProperty("pkc.route.sectionMotion", "0.0003"));
    private static final int STRIDE = Integer.getInteger("pkc.route.sectionStride", 5);
    private static final long QUIET_NANOS = Long.getLong("pkc.route.sectionQuietMs", 2500L) * 1_000_000L;
    private static final double CALMER = 0.995;
    private static final double GAIN = 0.5;
    private static final double LOSS = 12.0;
    private static final double SAME = 1.0e-7;
    private static final double SEEN = 5.0;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal goal;
    private final double[] goalRect;
    private final BooleanSupplier cancelled;
    private final long until;
    private final StringBuilder told = new StringBuilder();
    private volatile long gained = System.nanoTime();
    private Lead lead;
    private int tried;
    private int calmer;
    private int joined;
    private int lost;

    RouteSections(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] goalRect, long nanos, BooleanSupplier cancelled) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.goalRect = goalRect;
        this.cancelled = cancelled;
        until = System.nanoTime() + nanos;
    }

    PlanCalm.Result calm(PlanCalm.Result first, int threads) {
        lead = new Lead(first);
        Thread[] crew = new Thread[Math.max(1, threads) - 1];
        for (int i = 0; i < crew.length; i++) {
            crew[i] = new Thread(this::work, "pkc-route-sections-" + i);
            crew[i].setDaemon(true);
            crew[i].start();
        }
        work();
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
        return lead.route;
    }

    String note() {
        return String.format(Locale.ROOT, "%d sections, %d calmer, %d joined, %d lost%s", tried, calmer, joined, lost, told);
    }

    private boolean over() {
        long now = System.nanoTime();
        return now > until || now > gained + QUIET_NANOS || cancelled.getAsBoolean();
    }

    private void work() {
        long seed = 1L;
        while (!over()) {
            Lead now;
            Section next;
            synchronized (this) {
                now = lead;
                next = now.next();
                if (next == null) {
                    return;
                }
                next.visits++;
                seed = 1000L * ++tried;
            }
            PlanCalm.Result part = part(now, next, seed);
            if (part == null) {
                continue;
            }
            synchronized (this) {
                calmer++;
            }
            for (int go = 0; go < 3 && !over(); go++) {
                Lead onto;
                synchronized (this) {
                    onto = lead;
                }
                int[] keys = onto.route.keys.clone();
                float[] yaws = onto.route.yaws.clone();
                System.arraycopy(part.keys, 0, keys, next.from, part.keys.length);
                System.arraycopy(part.yaws, 0, yaws, next.from, part.yaws.length);
                if (PlanCalm.rate(world, worlds, origin, keys, yaws) > onto.route.cost - GAIN + LOSS) {
                    break;
                }
                PlanCalm.Result whole = join(onto, keys, yaws);
                synchronized (this) {
                    if (whole == null || whole.cost > onto.route.cost - GAIN) {
                        lost++;
                        break;
                    }
                    if (whole.cost < lead.route.cost - GAIN && lead == onto) {
                        joined++;
                        gained = whole.cost < CALMER * lead.route.cost ? System.nanoTime() : gained;
                        told.append(String.format(Locale.ROOT, " %d-%d %.0f", next.from, next.to, whole.cost));
                        Lead old = lead;
                        lead = new Lead(whole);
                        lead.remember(old, next);
                        break;
                    }
                }
            }
        }
    }

    private FastWorld worldAt(int tick) {
        return worlds == null || worlds.length == 0 ? world : worlds[Math.min(tick, worlds.length - 1)];
    }

    private FastWorld[] later(int tick) {
        return worlds == null || worlds.length == 0 ? null : Arrays.copyOfRange(worlds, Math.min(tick, worlds.length - 1), worlds.length);
    }

    private PlanCalm.Result join(Lead onto, int[] keys, float[] yaws) {
        PlanCalm.Config c = new PlanCalm.Config();
        c.nanos = JOIN_NANOS;
        c.cancelled = cancelled;
        c.draftKeys = keys;
        c.draftYaws = yaws;
        PlanCalm.Result out = PlanCalm.solve(world, worlds, origin, onto.route.keys, onto.route.yaws, goal, goalRect, c);
        return out.found ? out : null;
    }

    private PlanCalm.Result part(Lead now, Section s, long seed) {
        FastPlayer end = now.states[s.to];
        int[] keys = Arrays.copyOfRange(now.route.keys, s.from, s.to);
        float[] yaws = Arrays.copyOfRange(now.route.yaws, s.from, s.to);
        boolean last = s.to == now.route.keys.length;
        PlanCalm.Config c = new PlanCalm.Config();
        c.nanos = SECTION_NANOS;
        c.seed = seed;
        c.warmth = s.visits % 2 == 0 ? PlanCalm.WARM : c.warmth;
        c.cancelled = this::over;
        double[] rect = goalRect;
        WaveSearch.Goal aim = goal;
        if (!last) {
            rect = new double[]{end.posX - ROOM, end.posX + ROOM, end.posZ - ROOM, end.posZ + ROOM};
            c.after = now.route.yaws[s.to];
            c.motion = new double[]{end.motionX - MOTION, end.motionX + MOTION, end.motionZ - MOTION, end.motionZ + MOTION};
            aim = p -> p.onGround == end.onGround && Math.abs(p.posY - end.posY) < SAME && Math.abs(p.posX - end.posX) <= ROOM + SAME && Math.abs(p.posZ - end.posZ) <= ROOM + SAME
                    && Math.abs(p.motionX - end.motionX) <= 2.0 * MOTION && Math.abs(p.motionZ - end.motionZ) <= 2.0 * MOTION;
        }
        PlanCalm.Result out = PlanCalm.solve(worldAt(s.from), later(s.from), now.states[s.from], keys, yaws, aim, rect, c);
        if (!out.found) {
            return null;
        }
        float[] all = now.route.yaws.clone();
        int[] played = now.route.keys.clone();
        System.arraycopy(out.keys, 0, played, s.from, out.keys.length);
        System.arraycopy(out.yaws, 0, all, s.from, out.yaws.length);
        return PlanCalm.rate(world, worlds, origin, played, all) < now.route.cost - GAIN + LOSS ? out : null;
    }

    private static final class Section {
        final int from;
        final int to;
        final double rough;
        int visits;

        Section(int from, int to, double rough) {
            this.from = from;
            this.to = to;
            this.rough = rough;
        }
    }

    private final class Lead {
        final PlanCalm.Result route;
        final FastPlayer[] states;
        final List<Section> sections = new ArrayList<Section>();

        Lead(PlanCalm.Result route) {
            this.route = route;
            int n = route.keys.length;
            states = new FastPlayer[n + 1];
            states[0] = origin.copy();
            Movement189 movement = Movement189.on(world);
            double[] rough = new double[n + 1];
            float before = origin.yaw;
            List<Integer> joints = new ArrayList<Integer>();
            joints.add(0);
            for (int t = 0; t < n; t++) {
                FastPlayer p = states[t].copy();
                p.yaw = route.yaws[t];
                movement.world(worldAt(t));
                movement.tick(p, route.keys[t]);
                states[t + 1] = p;
                rough[t + 1] = rough[t] + Math.abs(PlanCalm.wrap(route.yaws[t] - before));
                before = route.yaws[t];
                if (t + 1 < n && (STRIDE > 0 && (t + 1) % STRIDE == 0 || p.onGround && !states[t].onGround)) {
                    joints.add(t + 1);
                }
            }
            joints.add(n);
            for (int from : joints) {
                for (int to : joints) {
                    double turn = rough[to] - rough[from];
                    if (to - from >= SHORTEST && to - from <= LONGEST && turn > SEEN) {
                        sections.add(new Section(from, to, turn));
                    }
                }
            }
        }

        void remember(Lead old, Section changed) {
            for (Section s : sections) {
                for (Section o : old.sections) {
                    if (s.from == o.from && s.to == o.to && (s.to <= changed.from || s.from >= changed.to)) {
                        s.visits = o.visits;
                    }
                }
            }
        }

        Section next() {
            Section best = null;
            double most = 0.0;
            for (Section s : sections) {
                double hope = s.rough / Math.sqrt(s.to - s.from) / (1.0 + s.visits);
                if (hope > most) {
                    best = s;
                    most = hope;
                }
            }
            return best;
        }
    }
}

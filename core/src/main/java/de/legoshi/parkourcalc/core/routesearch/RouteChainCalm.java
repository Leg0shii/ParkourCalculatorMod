package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

public final class RouteChainCalm {

    public static final class Config {
        public int threads = 1;
        public IntSupplier crew;
        public int most = Integer.MAX_VALUE;
        public int quietTries;
        public double rough = Double.MAX_VALUE;
        public long nanos = 1_500_000_000L;
        LongSupplier clock = System::nanoTime;
        boolean judged;
        public long seed;
        public long firstNanos = 250_000_000L;
        public long quietNanos = 2_000_000_000L;
        public int[] sizes = {40, 64, 100};
        public int step = 2;
        public double tires = 0.6;
        public double beside = 0.5;
        public double rests = 0.3;
        public double frail = 0.2;
        public double firm = 3.0;
        public double shares = 0.2;
        public int slides = 3;
        public int nudges = 60;
        public int nudged = 10;
        public int rejoins = 300;
        public double worth = 2000.0;
        public double steep = 100.0;
        public double grows = 1.0;
        public double enough = 12.0;
        public double least = 0.02;
        public double slow = 0.98;
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onCalmer;
    }

    static final long QUICK_NANOS = Long.getLong("pkc.route.chainCalmQuickMs", 1200L) * 1_000_000L;
    static final long FULL_NANOS = Long.getLong("pkc.route.chainCalmMs", 12000L) * 1_000_000L;
    private static final int LONG_TICKS = Integer.getInteger("pkc.route.chainCalmTicks", 72);
    private static final boolean NOTES = Boolean.getBoolean("pkc.route.chainCalmNote");
    private static final double SCORE_WORTH = Double.parseDouble(System.getProperty("pkc.route.chainCalmScore", "0"));
    private static final boolean TRACKED = Boolean.getBoolean("pkc.route.chainCalmTracked");
    private static final int LANDINGS = Integer.getInteger("pkc.route.chainCalmLandings", 0);
    private static final double NEAR = 1.0e-3;
    private static final double TIGHT = 4.0e-5;
    private static final String GAP = "not covered";
    private static final int NUDGES = 3;
    private static final int CELLS = 4;
    private static final double CELL = 360.0 / 65536.0;
    private static final double FLICK = 60.0;
    private static final double WIDE = 1.0e6;
    private static final double PUSHED = 3.0e-5;
    private static final int PUSHES = 8;
    private static final double WARM_FROM = 2.0;
    private static final long SEEDS_APART = 1000L;

    private static final int REMEMBERED = 60;
    private static final int MOST_JOINTS = 24;
    private static final double ALIKE = 2.0e-3;
    private static final List<Known> MEMORY = new ArrayList<Known>();

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal reach;
    private final double[] rect;
    private final Config config;
    private final long began;
    private final List<Window> busy = new ArrayList<Window>();
    private final StringBuilder note = new StringBuilder();
    private Route route;
    private double rate;
    private double paced;
    private long pacedAt;
    private int pacedTries;
    private double[][] tired;
    private double[] ends;
    private double[] sturdy;
    private boolean[] closed;
    private int tries;
    private int gains;
    private int lost;
    private String reused = "";
    private final double[] goalAt;

    public RouteChainCalm(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin.copy();
        this.reach = WaveRoute.reach(goal);
        AABB r = goal.region();
        this.rect = new double[]{finite(r.min.x, -WIDE), finite(r.max.x, WIDE), finite(r.min.z, -WIDE), finite(r.max.z, WIDE)};
        this.config = config;
        began = config.clock.getAsLong();
        goalAt = new double[]{origin.posX, origin.posY, origin.posZ, origin.motionX, origin.motionZ, rect[0], rect[1], rect[2], rect[3], r.min.y};
    }

    RouteChainCalm(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal reach, double[] rect, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin.copy();
        this.reach = reach;
        this.rect = rect;
        this.config = config;
        began = config.clock.getAsLong();
        goalAt = new double[]{origin.posX, origin.posY, origin.posZ, origin.motionX, origin.motionZ, rect[0], rect[1], rect[2], rect[3], Double.NaN};
    }

    RouteChainCalm(RouteSmoother.Task task, Config config) {
        this(task, null, config);
    }

    RouteChainCalm(RouteSmoother.Task task, int[] keys, Config config) {
        this.world = task.world;
        this.worlds = task.worlds;
        this.origin = task.origin();
        this.reach = task.goal;
        this.rect = task.rect == null ? new double[]{-WIDE, WIDE, -WIDE, WIDE} : task.rect.clone();
        this.config = config;
        began = config.clock.getAsLong();
        goalAt = new double[]{origin.posX, origin.posY, origin.posZ, origin.motionX, origin.motionZ, rect[0], rect[1], rect[2], rect[3], task.ticks()};
    }

    public static boolean covers(int ticks) {
        return LONG_TICKS > 0 && ticks >= LONG_TICKS;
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

    private static final class Window {
        final int from;
        final int to;
        final int nth;
        final int size;
        Route route;
        RouteShelf landed;
        double worn;

        Window(int from, int to, int size, int nth) {
            this.size = size;
            this.from = from;
            this.to = to;
            this.nth = nth;
        }
    }

    public static void forget() {
        synchronized (MEMORY) {
            MEMORY.clear();
        }
    }

    public PlanCalm.Result calm(int[] keys, float[] yaws) {
        route = play(keys, yaws);
        PlanCalm.Result out = new PlanCalm.Result();
        out.keys = keys;
        out.yaws = yaws;
        out.cost = PlanCalm.NONE;
        if (route == null || route.ticks() != keys.length) {
            out.note = "route misses";
            return out;
        }
        double before = rate(route);
        rate = before;
        paced = before;
        pacedAt = began;
        tired = new double[config.sizes.length][keys.length + 1];
        ends = new double[keys.length + 1];
        sturdy = sturdy(route);
        closed = new boolean[keys.length];
        reuse();
        PlanLoose.together(config.threads, this::work);
        out.keys = route.keys;
        out.yaws = route.yaws;
        out.found = rate < before;
        out.cost = !out.found ? PlanCalm.NONE : RouteStyle.ON ? rate : PlanCalm.rate(origin.yaw, route.yaws, route.states);
        out.seconds = (config.clock.getAsLong() - began) / 1.0e9;
        if (rate < before && gains == 0) {
            remember(new Known(route, rate, goalAt));
        }
        out.note = String.format(Locale.ROOT, "windows %d%s gained %d of %d, %d did not join, rate %.0f to %.0f in %.1f s%s", keys.length, reused, gains, tries, lost, before,
                rate, out.seconds, note);
        return out;
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }

    private static final class Known {
        final Route route;
        final double rate;
        final double[] goalAt;

        Known(Route route, double rate, double[] goalAt) {
            this.route = route;
            this.rate = rate;
            this.goalAt = goalAt;
        }
    }

    private static void remember(Known known) {
        synchronized (MEMORY) {
            if (MEMORY.size() >= REMEMBERED) {
                MEMORY.remove(0);
            }
            MEMORY.add(known);
        }
    }

    private void reuse() {
        List<Known> all = new ArrayList<Known>();
        synchronized (MEMORY) {
            for (Known k : MEMORY) {
                if (Arrays.equals(k.goalAt, goalAt)) {
                    all.add(0, k);
                }
            }
        }
        double first = rate;
        for (Known k : all) {
            if (k.route.ticks() == route.ticks() && k.rate < rate && play(k.route) != null) {
                route = k.route;
                rate = k.rate;
            }
            int shift = k.route.ticks() - route.ticks();
            int joints = 0;
            for (int t = Math.min(route.ticks(), k.route.ticks()) - 1; t > 0 && joints < MOST_JOINTS; t--) {
                if (near(route.states[t], k.route.states[t])) {
                    joints++;
                    if (better(mixed(k.route, t, route, t))) {
                        break;
                    }
                }
            }
            joints = 0;
            for (int t = Math.max(1, -shift); t < route.ticks() && joints < MOST_JOINTS; t++) {
                if (near(route.states[t], k.route.states[t + shift])) {
                    joints++;
                    if (better(mixed(route, t, k.route, t + shift))) {
                        break;
                    }
                }
            }
        }
        if (rate < first) {
            reused = String.format(Locale.ROOT, " reused %.0f to %.0f at %.3f s", first, rate, (config.clock.getAsLong() - began) / 1.0e9);
            sturdy = sturdy(route);
        }
    }

    private boolean better(Route next) {
        Route played = next.ticks() == route.ticks() && (RouteStyle.ON || PlanCalm.rate(origin.yaw, next.yaws) < rate) ? play(next) : null;
        double now = played == null ? PlanCalm.NONE : rate(played);
        if (now >= rate) {
            return false;
        }
        route = played;
        rate = now;
        return true;
    }

    private double rate(Route on) {
        return RouteStyle.ON ? PlanCalm.STYLE * RouteStyle.whole(origin, on.yaws, on.keys, on.states)
                : PlanCalm.rate(origin.yaw, on.yaws, on.states) + (SCORE_WORTH > 0.0 ? SCORE_WORTH * RouteTrend.score(origin, on.yaws, on.keys, on.states) : 0.0);
    }

    private static Route mixed(Route head, int until, Route tail, int from) {
        int[] keys = Arrays.copyOf(head.keys, until + tail.ticks() - from);
        float[] yaws = Arrays.copyOf(head.yaws, keys.length);
        System.arraycopy(tail.keys, from, keys, until, tail.ticks() - from);
        System.arraycopy(tail.yaws, from, yaws, until, tail.ticks() - from);
        return new Route(keys, yaws, null);
    }

    private static boolean near(FastPlayer a, FastPlayer b) {
        return a.onGround == b.onGround && Math.abs(a.posY - b.posY) < ALIKE && Math.abs(a.posX - b.posX) < ALIKE && Math.abs(a.posZ - b.posZ) < ALIKE
                && Math.abs(a.motionX - b.motionX) < ALIKE && Math.abs(a.motionZ - b.motionZ) < ALIKE;
    }

    private long left() {
        return config.nanos - (config.clock.getAsLong() - began);
    }

    private void work() {
        for (Window w = take(); w != null; w = take()) {
            finished(w, solve(w));
        }
    }

    private synchronized Window take() {
        while (left() > 0L && !config.cancelled.getAsBoolean()) {
            long now = config.clock.getAsLong();
            if (rate < config.slow * paced) {
                paced = rate;
                pacedAt = now;
                pacedTries = tries;
            } else if (now - pacedAt > config.quietNanos && tries - pacedTries >= config.quietTries && flick() <= FLICK) {
                return null;
            }
            if (tries >= config.most && (tries / 2 >= config.most || rate <= config.rough * route.keys.length)) {
                return null;
            }
            Window w = config.crew != null && busy.size() >= config.crew.getAsInt() ? null : roughest();
            if (w != null) {
                w.route = route;
                busy.add(w);
                tries++;
                return w;
            }
            if (busy.isEmpty()) {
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

    private double flick() {
        double most = 0.0;
        float before = origin.yaw;
        for (float yaw : route.yaws) {
            most = Math.max(most, Math.abs(PlanCalm.wrap(yaw - before)));
            before = yaw;
        }
        return most;
    }

    private Window roughest() {
        int n = route.ticks();
        double[] rough = new double[n + 1];
        float before = origin.yaw;
        for (int t = 0; t < n; t++) {
            double turn = Math.abs(PlanCalm.wrap(route.yaws[t] - before));
            rough[t] = turn + PlanCalm.steep(turn);
            before = route.yaws[t];
        }
        Window best = null;
        double most = 0.0;
        for (int size = 0; size < config.sizes.length; size++) {
            double[] sum = new double[n + 2];
            for (int t = 0; t <= n; t++) {
                sum[t + 1] = sum[t] + rough[t] * Math.pow(config.tires, tired[size][t]);
            }
            for (int from = 0; from < n; from += config.step) {
                for (int to = Math.min(n, from + config.sizes[size] - config.slides); to <= Math.min(n, from + config.sizes[size] + config.slides); to++) {
                    double whole = sum[to] - sum[from + 1];
                    double worth = whole * Math.pow(sturdy[to], config.firm) * Math.pow(config.tires, ends[to]) / Math.pow(to - from, config.grows);
                    if (whole > config.enough && worth > most) {
                        worth *= open(from, to);
                        if (worth > most) {
                            most = worth;
                            best = new Window(from, to, size, tries);
                        }
                    }
                }
            }
        }
        if (best != null) {
            for (int t = best.from; t < best.to; t++) {
                best.worn += tired[best.size][t] / (best.to - best.from);
            }
        }
        return best;
    }

    private double[] sturdy(Route on) {
        double[] out = new double[on.ticks() + 1];
        Arrays.fill(out, 1.0);
        for (int t = 0; t < on.ticks(); t++) {
            int holds = 0;
            for (int push = 0; push < PUSHES; push++) {
                FastPlayer p = on.states[t].copy();
                double way = push % 2 == 0 ? PUSHED : -PUSHED;
                if (push < 2) {
                    p.posX += way;
                    p.minX += way;
                    p.maxX += way;
                } else if (push < 4) {
                    p.posZ += way;
                    p.minZ += way;
                    p.maxZ += way;
                } else if (push < 6) {
                    p.motionX += way;
                } else {
                    p.motionZ += way;
                }
                holds += lands(on, t, p) ? 1 : 0;
            }
            out[t] = config.frail + (1.0 - config.frail) * holds / PUSHES;
        }
        return out;
    }

    private double open(int from, int to) {
        for (int t = from; t < to; t++) {
            if (closed[t]) {
                return 0.0;
            }
        }
        double out = 1.0;
        for (Window w : busy) {
            out *= from <= w.to && w.from <= to ? config.shares : 1.0;
        }
        return out;
    }

    private PlanCalm.Result solve(Window w) {
        Route on = w.route;
        boolean last = w.to == on.ticks();
        FastPlayer end = on.states[w.to];
        double[] box = last ? rect : new double[]{end.posX - TIGHT, end.posX + TIGHT, end.posZ - TIGHT, end.posZ + TIGHT};
        WaveSearch.Goal goal = last ? reach : p -> joins(p, end) && lands(on, w.to, p);
        PlanCalm.Config c = new PlanCalm.Config();
        c.nanos = Math.min(left(), (long) (config.firstNanos * (1.0 + w.worn) * (w.to - w.from) / config.sizes[0]));
        c.seed = SEEDS_APART * w.nth + config.seed;
        c.warmth = w.worn > WARM_FROM ? PlanCalm.WARM : c.warmth;
        c.clock = config.clock;
        c.judged |= config.judged;
        c.cancelled = config.cancelled;
        c.worth = config.worth;
        c.steep = config.steep;
        c.mend = last || config.nudges == 0 ? null : r -> nudged(w, r, goal, config.nudges);
        c.joins = !last;
        c.tracks = TRACKED;
        c.shelf = w.landed = LANDINGS > 0 ? new RouteShelf(LANDINGS) : null;
        c.after = last ? Double.NaN : on.yaws[w.to];
        return PlanCalm.solve(worldAt(w.from), later(w.from), on.states[w.from], Arrays.copyOfRange(on.keys, w.from, w.to),
                Arrays.copyOfRange(on.yaws, w.from, w.to), goal, box, c);
    }

    private boolean nudged(Window w, PlanCalm.Result r, WaveSearch.Goal goal, int tries) {
        int n = r.keys.length;
        int first = Math.max(0, n - config.nudged);
        Movement189 movement = Movement189.on(world);
        FastPlayer at = run(movement, w.route.states[w.from].copy(), w.from, r.keys, r.yaws, 0, first);
        if (!joins(run(movement, at.copy(), w.from, r.keys, r.yaws, first, n), w.route.states[w.to])) {
            return false;
        }
        Random random = new Random(SEEDS_APART * w.nth + n + config.seed);
        for (int i = 0; i < tries; i++) {
            float[] yaws = r.yaws.clone();
            for (int k = 0; k < NUDGES; k++) {
                yaws[first + random.nextInt(n - first)] += (float) (CELL * (random.nextInt(2 * CELLS + 1) - CELLS));
            }
            if (goal.reached(run(movement, at.copy(), w.from, r.keys, yaws, first, n))) {
                System.arraycopy(yaws, 0, r.yaws, 0, n);
                return true;
            }
        }
        return false;
    }

    private FastPlayer run(Movement189 movement, FastPlayer p, int offset, int[] keys, float[] yaws, int from, int to) {
        for (int t = from; t < to; t++) {
            p.yaw = yaws[t];
            movement.world(worldAt(offset + t));
            movement.tick(p, keys[t]);
        }
        return p;
    }

    private static boolean joins(FastPlayer p, FastPlayer end) {
        return Math.abs(p.posX - end.posX) < NEAR && Math.abs(p.posZ - end.posZ) < NEAR && Math.abs(p.posY - end.posY) < NEAR
                && Math.abs(p.motionX - end.motionX) < NEAR && Math.abs(p.motionZ - end.motionZ) < NEAR && p.onGround == end.onGround;
    }

    private void finished(Window w, PlanCalm.Result hit) {
        Route told = null;
        synchronized (this) {
            busy.remove(w);
            double before = rate;
            boolean landed = hit.found && hit.keys.length == w.to - w.from;
            Route next = landed ? calmest(w, play(spliced(w, hit))) : null;
            next = landed && next == null && route != w.route ? rejoined(w, hit) : next;
            if (next != null && next.ticks() == route.ticks()) {
                double now = rate(next);
                if (now < rate) {
                    route = next;
                    remember(new Known(next, now, goalAt));
                    sturdy = sturdy(next);
                    rate = now;
                    told = next;
                    gains++;
                }
            } else if (landed) {
                lost++;
            }
            boolean gained = before - rate > config.least * before / Math.max(1.0, (double) route.ticks() / (w.to - w.from));
            for (int size = 0; size < tired.length; size++) {
                for (int t = w.from; t < w.to; t++) {
                    tired[size][t] = gained ? tired[size][t] * config.rests : tired[size][t] + (landed && next == null ? config.frail : size == w.size ? 1.0 : config.beside);
                }
            }
            ends[w.to] += landed ? 0.0 : 1.0;
            int gap = landed ? -1 : gapAt(hit.note);
            if (gap >= 0 && w.from + gap < w.to) {
                closed[w.from + gap] = true;
            }
            if (NOTES) {
                note.append(String.format(Locale.ROOT, "%n %5.2f s %d-%d sturdy %.1f %s%.0f to %.0f: %s", (config.clock.getAsLong() - began) / 1.0e9, w.from, w.to, sturdy[w.to],
                        landed ? next == null ? "no join " : "" : "none ", before, rate, hit.note));
            }
            notifyAll();
        }
        if (told != null && config.onCalmer != null) {
            config.onCalmer.accept(told.keys.clone(), told.yaws.clone());
        }
    }

    private Route calmest(Window w, Route found) {
        Route out = found;
        double least = found == null || found.ticks() != route.ticks() ? PlanCalm.NONE : rate(found);
        for (RouteShelf.Route other : w.landed == null ? Collections.<RouteShelf.Route>emptyList() : w.landed.best()) {
            Route next = play(spliced(w, other.keys, other.yaws));
            double now = next == null || next.ticks() != route.ticks() ? PlanCalm.NONE : rate(next);
            if (now < least) {
                out = next;
                least = now;
            }
        }
        return out;
    }

    private Route rejoined(Window w, PlanCalm.Result hit) {
        if (w.to == route.ticks()) {
            return null;
        }
        Route on = route;
        FastPlayer end = on.states[w.to];
        Window again = new Window(w.from, w.to, w.size, w.nth);
        again.route = on;
        return nudged(again, hit, p -> joins(p, end) && lands(on, w.to, p), config.rejoins) ? play(spliced(w, hit)) : null;
    }

    private static int gapAt(String told) {
        int at = told.startsWith(GAP) ? told.indexOf(" at ") : -1;
        int end = at < 0 ? -1 : told.indexOf(',', at);
        return end < 0 ? -1 : Integer.parseInt(told.substring(at + 4, end).trim());
    }

    private Route spliced(Window w, PlanCalm.Result hit) {
        return spliced(w, hit.keys, hit.yaws);
    }

    private Route spliced(Window w, int[] partKeys, float[] partYaws) {
        int[] keys = route.keys.clone();
        float[] yaws = route.yaws.clone();
        System.arraycopy(partKeys, 0, keys, w.from, partKeys.length);
        System.arraycopy(partYaws, 0, yaws, w.from, partYaws.length);
        return new Route(keys, yaws, null);
    }

    private FastWorld worldAt(int tick) {
        return worlds == null ? world : worlds[Math.min(tick, worlds.length - 1)];
    }

    private FastWorld[] later(int tick) {
        return worlds == null ? null : Arrays.copyOfRange(worlds, Math.min(tick, worlds.length - 1), worlds.length);
    }

    private boolean lands(Route on, int from, FastPlayer at) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = at.copy();
        for (int t = from; t < on.ticks(); t++) {
            p.yaw = on.yaws[t];
            movement.world(worldAt(t));
            movement.tick(p, on.keys[t]);
            if (reach.reached(p)) {
                return t == on.ticks() - 1;
            }
        }
        return false;
    }

    private Route play(Route next) {
        return play(next.keys, next.yaws);
    }

    private Route play(int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        FastPlayer[] states = new FastPlayer[keys.length + 1];
        states[0] = p.copy();
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.world(worldAt(t));
            movement.tick(p, keys[t]);
            states[t + 1] = p.copy();
            if (reach.reached(p)) {
                return t == keys.length - 1 ? new Route(keys, yaws, states) : null;
            }
        }
        return null;
    }
}

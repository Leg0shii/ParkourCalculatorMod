package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteTailWindows {

    interface Landings {
        RouteGoal at(FastPlayer[] states, int tick);
    }

    interface Joins {
        PlanSearch.Given back(PlanSearch.Given route, FastPlayer[] states, FastPlayer at, int[] keys, float[] yaws, int onto);
    }

    interface Offers {
        boolean offer(int[] keys, float[] yaws);
    }

    private static final int LEAST_SPAN = 6;
    private static final int LONGEST = Integer.getInteger("pkc.tail.longest", 64);
    private static final int AHEAD = 24;
    private static final int MOST_OPEN = Integer.getInteger("pkc.tail.open", 3);
    private static final long FIRST_WORK = Long.getLong("pkc.tail.work", 2_000_000L);
    private static final double GROWTH = Double.parseDouble(System.getProperty("pkc.tail.growth", "2"));
    private static final double ARRIVED = Double.parseDouble(System.getProperty("pkc.tail.arrived", "6"));
    private static final int ARRIVALS_AHEAD = 3;
    private static final int MOST_ARRIVALS = 3;
    private static final boolean AIMED = !"false".equals(System.getProperty("pkc.tail.aimed"));
    private static final double PLACE = 0.05;
    private static final double PACE = 0.02;
    private static final int MOST_KINDS = 4000;
    private static final int MOST_KNOWN = 12;
    private static final int MOST_TESTS = 8;
    private static final int LONGEST_HOP = 20;
    private static final long HOP_WORK = Long.getLong("pkc.tail.hopWork", 60_000L);
    private static final double NEAR = 1.0e-6;
    private static final double GLIDE = 5.0;
    private static final double FAST = 0.3;
    private static final int CLIMB = 6;
    private static final int LEAST_CATCH = 3;
    private static final int LONGEST_CATCH = 40;
    private static final int LATER = 2;
    private static final int CATCH_SHARE = 8;
    private static final double CLIMBED = 0.1176;
    private static final double MOST_HIGHER = 10.0;
    private static final double CATCH_GAIN = 0.9;
    private static final double FASTEST = 0.36;
    private static final double OVERLAP = 0.9;
    private static final double ALIKE = 0.75;
    private static final double SECOND = 1.0e9;
    private static final double SAME = 1.0e-6;
    private static final double LEAST_SECONDS = 3.0;

    private final IntFunction<FastWorld> worlds;
    private final IntFunction<FastWorld[]> later;
    private final RouteGoal goal;
    private final Landings landings;
    private final RouteChainWalk.Places places;
    private final int threads;
    private final BooleanSupplier stopped;
    private final Joins joins;
    private final Offers offers;
    private final List<Window> windows = new ArrayList<Window>();
    private List<Mark> marks = new ArrayList<Mark>();
    private PlanSearch.Given route;
    private FastPlayer[] states;
    private long work;
    private final StringBuilder note = new StringBuilder();
    private final long began = System.nanoTime();

    RouteTailWindows(IntFunction<FastWorld> worlds, IntFunction<FastWorld[]> later, RouteGoal goal, Landings landings, RouteChainWalk.Places places, int threads, BooleanSupplier stopped, Joins joins, Offers offers,
                     FastPlayer start, int[] keys, float[] yaws) {
        this.worlds = worlds;
        this.later = later;
        this.goal = goal;
        this.landings = landings;
        this.places = places;
        this.threads = threads;
        this.stopped = stopped;
        this.joins = joins;
        this.offers = offers;
        take(start, new PlanSearch.Given(keys, yaws));
    }

    void run() {
        while (slice()) {
            Thread.yield();
        }
    }

    boolean slice() {
        Window next = stopped.getAsBoolean() ? null : best();
        if (next == null) {
            return false;
        }
        next.slice();
        return true;
    }

    void given(PlanSearch.Given shorter) {
        if (shorter.keys.length < route.keys.length) {
            take(states[0], shorter);
        }
    }

    PlanSearch.Given route() {
        return route;
    }

    private Window best() {
        Window best = null;
        for (Window w : windows) {
            if (w.rank() > (best == null ? 0.0 : best.rank()) && !behind(w)) {
                best = w;
            }
        }
        return best;
    }

    private boolean behind(Window w) {
        for (Window other : windows) {
            if (other != w && w.arrived && other.arrived && other.from.tick == w.from.tick && other.to == w.to && other.rank() > 0.0
                    && (other.lead > w.lead || other.lead == w.lead && other.seconds > w.seconds)) {
                return true;
            }
        }
        return false;
    }

    private void take(FastPlayer start, PlanSearch.Given now) {
        int ticks = now.keys.length;
        FastPlayer[] played = play(start, 0, now.keys, now.yaws);
        List<Mark> old = marks;
        List<Mark> fresh = new ArrayList<Mark>();
        int known = 0;
        int climbing = 0;
        for (int t = 0; t <= ticks; t++) {
            FastPlayer p = played[t];
            boolean lands = t == 0 ? p.onGround : t == ticks || p.onGround && !played[t - 1].onGround && p.motionY < PlanReach.BOUNCE && !p.inWater && (p.medium & ~Movement189.MEDIUM_LADDER) == 0;
            climbing = climbs(p, worlds.apply(t)) ? climbing + 1 : 0;
            boolean holds = !lands && climbing % CLIMB == 1;
            if (!lands && !holds) {
                continue;
            }
            Mark mark = null;
            for (int k = known; k < old.size() && mark == null; k++) {
                if (old.get(k).last == (t == ticks) && old.get(k).holds == holds && old.get(k).catches == (holds && climbing == 1) && (t == ticks || places.same(old.get(k).at, p))) {
                    mark = old.get(k);
                    known = k + 1;
                }
            }
            if (mark == null) {
                mark = new Mark();
                mark.last = t == ticks;
                mark.holds = holds;
                mark.catches = holds && climbing == 1;
                mark.goal = t == 0 || holds ? null : t == ticks ? goal : landings.at(played, t);
            }
            mark.at = p;
            mark.tick = t;
            mark.reach = mark.goal == null ? null : WaveRoute.reach(mark.goal);
            fresh.add(mark);
        }
        route = now;
        states = played;
        marks = fresh;
        List<Window> kept = new ArrayList<Window>();
        for (Window w : windows) {
            if (fresh.contains(w.to) && w.allowed() > 0 && (w.arrived ? w.from.tick < w.to.tick && w.lead > 0.0 : fresh.contains(w.from) && same(w.at, w.from.at) && w.from.tick == w.keys.length)) {
                kept.add(w);
            } else {
                w.search = null;
            }
        }
        for (int i = 0; i < fresh.size(); i++) {
            Mark a = fresh.get(i);
            for (int j = i + 1; j < fresh.size() && fresh.get(j).tick - a.tick <= LONGEST; j++) {
                Mark b = fresh.get(j);
                if (b.ends() && !home(a, b) && b.tick - a.tick >= (b.catches ? LEAST_CATCH : LEAST_SPAN) && b.tick - a.tick <= (b.catches ? LONGEST_CATCH : LONGEST) && !asked(kept, a, b)) {
                    kept.add(new Window(a, b, a.at, Arrays.copyOf(now.keys, a.tick), Arrays.copyOf(now.yaws, a.tick), false));
                }
            }
        }
        windows.clear();
        windows.addAll(kept);
    }

    private boolean home(Mark from, Mark to) {
        for (int t = from.tick + 1; !to.holds && !to.last && t < to.tick; t++) {
            if (to.reach.reached(states[t])) {
                return true;
            }
        }
        return false;
    }

    private static boolean asked(List<Window> windows, Mark from, Mark to) {
        for (Window w : windows) {
            if (w.from == from && w.to == to && !w.arrived) {
                return true;
            }
        }
        return false;
    }

    private static boolean same(FastPlayer p, FastPlayer q) {
        return p.posX == q.posX && p.posY == q.posY && p.posZ == q.posZ && p.motionX == q.motionX && p.motionY == q.motionY && p.motionZ == q.motionZ;
    }

    private FastPlayer[] play(FastPlayer start, int tick, int[] keys, float[] yaws) {
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        FastPlayer p = start.copy();
        Movement189 movement = Movement189.on(worlds.apply(tick));
        out[0] = start.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds.apply(tick + i));
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    private void arrived(Window by, PlanSearch.Given way) {
        FastPlayer[] walked = play(by.at, by.keys.length, way.keys, way.yaws);
        FastPlayer at = walked[way.keys.length];
        int[] keys = Arrays.copyOf(by.keys, by.keys.length + way.keys.length);
        float[] yaws = Arrays.copyOf(by.yaws, keys.length);
        System.arraycopy(way.keys, 0, keys, by.keys.length, way.keys.length);
        System.arraycopy(way.yaws, 0, yaws, by.keys.length, way.keys.length);
        int lead = by.to.tick - keys.length;
        if (lead <= 0 || !by.to.last && !by.to.fresh(at, keys.length)) {
            return;
        }
        PlanSearch.Given whole = by.to.last ? new PlanSearch.Given(keys, yaws) : joins.back(route, states, at, keys, yaws, by.to.tick);
        say(String.format(Locale.ROOT, "%d to %d%s in %d of %d%s", by.from.tick, by.to.tick, by.arrived ? " after a gain" : "", way.keys.length, by.to.tick - by.keys.length, by.to.last ? " ends" : whole == null ? " does not join" : " joins"));
        if (whole != null && whole.keys.length < route.keys.length) {
            if (offers.offer(whole.keys, whole.yaws)) {
                say("ROUTE " + whole.keys.length);
                take(states[0], whole);
            }
            return;
        }
        ahead(by.to, by.to, at, keys, yaws);
        int climbing = 0;
        for (int i = 1; i < way.keys.length; i++) {
            FastPlayer p = walked[i];
            climbing = climbs(p, worlds.apply(by.keys.length + i)) ? climbing + 1 : 0;
            if (climbing % CLIMB == 1) {
                Mark inside = new Mark();
                inside.at = p;
                inside.tick = by.to.tick - way.keys.length + i;
                inside.holds = true;
                ahead(inside, by.to, p, Arrays.copyOf(keys, by.keys.length + i), Arrays.copyOf(yaws, by.keys.length + i));
            }
        }
    }

    private static boolean climbs(FastPlayer p, FastWorld world) {
        return !p.onGround && world.at((int) Math.floor(p.posX), (int) Math.floor(p.posY), (int) Math.floor(p.posZ)).has(BlockKind.LADDER);
    }

    private void ahead(Mark from, Mark reached, FastPlayer at, int[] keys, float[] yaws) {
        int next = marks.indexOf(reached) + 1;
        int landings = 0;
        for (int j = next; next > 0 && j < marks.size() && landings < ARRIVALS_AHEAD; j++) {
            Mark to = marks.get(j);
            landings += to.holds || home(from, to) ? 0 : 1;
            if (to.ends() && !home(from, to) && to.tick - keys.length >= LEAST_CATCH && to.tick - keys.length <= (to.catches ? LONGEST_CATCH : LONGEST)) {
                windows.add(new Window(from, to, at, keys, yaws, true));
            }
        }
    }

    private void crowd(Window used) {
        List<Window> open = new ArrayList<Window>();
        for (Window w : windows) {
            if (w.search != null) {
                open.add(w);
            }
        }
        open.sort((a, b) -> Double.compare(b.rank(), a.rank()));
        for (int i = MOST_OPEN; i < open.size(); i++) {
            open.get(i).search = null;
        }
    }

    private void say(String text) {
        note.append(String.format(Locale.ROOT, "%n    %5.1f s ", (System.nanoTime() - began) / SECOND)).append(text);
    }

    long work() {
        return work;
    }

    String note() {
        StringBuilder out = new StringBuilder(note);
        List<Window> asked = new ArrayList<Window>(windows);
        asked.sort((a, b) -> Double.compare(b.seconds, a.seconds));
        for (Window w : asked) {
            if (w.seconds > 0.0) {
                out.append(String.format(Locale.ROOT, "%n    asked %d to %d%s: %d ticks, least %s, %.1f s, %d of %d go on", w.from.tick, w.to.tick, w.arrived ? " after a gain" : "", w.allowed() + 1, w.least > LONGEST + 1000 ? "done" : Integer.toString(w.least), w.seconds, w.passed, w.tested));
            }
        }
        return out.toString();
    }

    private static final class Mark {
        private FastPlayer at;
        private RouteGoal goal;
        private WaveSearch.Goal reach;
        private int tick;
        private boolean last;
        private boolean holds;
        private boolean catches;
        private final List<Long> known = new ArrayList<Long>();

        private boolean ends() {
            return catches || !holds;
        }

        private boolean fresh(FastPlayer p, int ticks) {
            long kind = kind(p).hashCode() * 1000L + ticks;
            if (known.size() >= MOST_KNOWN || known.contains(kind)) {
                return false;
            }
            known.add(kind);
            return true;
        }
    }

    private static List<Long> kind(FastPlayer p) {
        return Arrays.asList(Math.round(p.posX / PLACE), Math.round(p.posZ / PLACE), Math.round(p.motionX / PACE), Math.round(p.motionZ / PACE), p.sprinting ? 1L : 0L);
    }

    private final class Window {
        private final Mark from;
        private final Mark to;
        private final FastPlayer at;
        private final int[] keys;
        private final float[] yaws;
        private final boolean arrived;
        private final double lead;
        private final List<PlanSearch.Given> found = new ArrayList<PlanSearch.Given>();
        private final Set<List<Long>> kinds = new HashSet<List<Long>>();
        private int tested;
        private int passed;
        private int least;
        private double seconds;
        private long budget = FIRST_WORK;
        private PlanSearch search;
        private final List<PlanSearch> grabs = new ArrayList<PlanSearch>();

        Window(Mark from, Mark to, FastPlayer at, int[] keys, float[] yaws, boolean arrived) {
            this.from = from;
            this.to = to;
            this.at = at;
            this.keys = keys;
            this.yaws = yaws;
            this.arrived = arrived;
            this.lead = arrived ? from.tick - keys.length + (from.holds ? Math.min(MOST_HIGHER, (at.posY - from.at.posY) / CLIMBED) : 0.0) : 0.0;
            this.least = to.catches ? (int) Math.ceil(Far.of(to.at.posX - at.posX, to.at.posZ - at.posZ) / FASTEST) : (int) Math.ceil(RouteBound.least(at, to.goal.region()));
        }

        int allowed() {
            return to.tick - keys.length - 1;
        }

        double rank() {
            int slack = allowed() + 1 - least;
            double span = allowed() + 1;
            return slack <= 0 ? 0.0 : (arrived ? ARRIVED * (1.0 + Math.max(0.0, lead)) : 1.0) * slack / (span * span) / (seconds + OVERLAP * beside() + LEAST_SECONDS);
        }

        private double beside() {
            double out = 0.0;
            for (Window w : windows) {
                if (w != this && w.seconds > 0.0) {
                    int common = Math.min(to.tick, w.to.tick) - Math.max(from.tick, w.from.tick);
                    int both = Math.max(to.tick, w.to.tick) - Math.min(from.tick, w.from.tick);
                    out += common >= ALIKE * both ? w.seconds : 0.0;
                }
            }
            return out;
        }

        private PlanSearch open() {
            PlanSearch.Config c = new PlanSearch.Config();
            c.threads = threads;
            c.pauses = true;
            c.maxWork = Long.MAX_VALUE;
            c.maxTicks = allowed();
            c.mapTicks = Math.min(c.maxTicks + AHEAD, WindowRollout.MAX_TICKS);
            if (!(arrived && from.holds)) {
                c.given.add(new PlanSearch.Given(Arrays.copyOfRange(route.keys, from.tick, to.tick), Arrays.copyOfRange(route.yaws, from.tick, to.tick), states[from.tick]));
                c.expected = to.tick - from.tick;
            }
            c.cancelled = stopped;
            if (!to.last && AIMED) {
                c.accepts = this::keeps;
            }
            c.onRoute = (k, y) -> {
                synchronized (found) {
                    found.add(new PlanSearch.Given(k, y));
                }
            };
            return new PlanSearch(worlds.apply(keys.length), later.apply(keys.length), at.copy(), to.goal, c);
        }

        private boolean keeps(int[] k, float[] y) {
            FastPlayer p = at.copy();
            Movement189 movement = Movement189.on(worlds.apply(keys.length));
            for (int i = 0; i < k.length; i++) {
                p.yaw = y[i];
                movement.world(worlds.apply(keys.length + i));
                movement.tick(p, k[i]);
            }
            List<Long> kind = new ArrayList<Long>(kind(p));
            kind.add((long) k.length);
            synchronized (found) {
                if (kinds.size() < MOST_KINDS && kinds.add(kind)) {
                    found.add(new PlanSearch.Given(k, y, p));
                }
            }
            return false;
        }

        private double there(PlanSearch.Given way, Mark next) {
            AABB to = next.goal.region();
            FastPlayer p = way.from;
            double x = Math.max(to.min.x - p.posX, 0.0) + Math.min(to.max.x - p.posX, 0.0);
            double z = Math.max(to.min.z - p.posZ, 0.0) + Math.min(to.max.z - p.posZ, 0.0);
            double far = Far.of(x, z);
            double toward = far < NEAR ? 0.0 : (p.motionX * x + p.motionZ * z) / far;
            return way.keys.length + (far - GLIDE * toward) / FAST;
        }

        private List<PlanSearch.Given> goingOn(List<PlanSearch.Given> ways) {
            int index = marks.indexOf(to) + 1;
            while (index > 0 && index < marks.size() && (marks.get(index).holds || home(to, marks.get(index)))) {
                index++;
            }
            if (index <= 0 || index >= marks.size() || marks.get(index).tick - to.tick > LONGEST_HOP) {
                return ways;
            }
            Mark next = marks.get(index);
            ways.sort((a, b) -> Double.compare(there(a, next), there(b, next)));
            AtomicInteger taken = new AtomicInteger();
            List<PlanSearch.Given> out = Collections.synchronizedList(new ArrayList<PlanSearch.Given>());
            PlanLoose.together(threads, () -> {
                for (int i = taken.getAndIncrement(); i < Math.min(MOST_TESTS, ways.size()) && out.size() < MOST_ARRIVALS && !stopped.getAsBoolean(); i = taken.getAndIncrement()) {
                    PlanSearch.Given way = ways.get(i);
                    int tick = keys.length + way.keys.length;
                    int most = next.tick - tick - 1;
                    if (most < RouteBound.least(way.from, next.goal.region())) {
                        continue;
                    }
                    PlanSearch.Config c = new PlanSearch.Config();
                    c.maxWork = HOP_WORK;
                    c.maxTicks = most;
                    c.mapTicks = most + AHEAD;
                    c.cancelled = stopped;
                    PlanSearch.Result hop = new PlanSearch(worlds.apply(tick), later.apply(tick), way.from.copy(), next.goal, c).run();
                    if (hop.keys != null) {
                        out.add(way);
                    }
                }
            });
            tested += Math.min(taken.get(), ways.size());
            passed += out.size();
            return out;
        }

        private void openCatches() {
            FastWorld[] ahead = later.apply(keys.length);
            FastWorld[] around = ahead == null ? new FastWorld[]{worlds.apply(keys.length)} : ahead;
            int x = (int) Math.floor(to.at.posX);
            int y = (int) Math.floor(to.at.posY);
            int z = (int) Math.floor(to.at.posZ);
            for (int up = 0; up <= 1; up++) {
                if (around[0].at(x, y + up, z).has(BlockKind.LADDER)) {
                    for (double high : RouteTailCatch.HEIGHTS) {
                        grabs.add(new RouteTailCatch(around, x, y + up, z, high).search(at, allowed() + 1 + LATER, stopped, this::caught));
                    }
                }
            }
        }

        private void caught(FastPlayer p, int[] k, float[] y) {
            if (sooner(p, k.length) <= 0.0) {
                return;
            }
            List<Long> kind = new ArrayList<Long>(kind(p));
            kind.add((long) k.length);
            synchronized (found) {
                if (kinds.size() < MOST_KINDS && kinds.add(kind)) {
                    found.add(new PlanSearch.Given(k, y, p));
                }
            }
        }

        private double sooner(FastPlayer p, int ticks) {
            return to.tick - keys.length - ticks + Math.min(MOST_HIGHER, (p.posY - to.at.posY) / CLIMBED) - CATCH_GAIN;
        }

        private void sliceCatches() {
            if (grabs.isEmpty() && budget == FIRST_WORK) {
                openCatches();
            }
            AtomicInteger taken = new AtomicInteger();
            PlanLoose.together(Math.min(threads, Math.max(1, grabs.size())), () -> {
                for (int i = taken.getAndIncrement(); i < grabs.size(); i = taken.getAndIncrement()) {
                    grabs.get(i).slice(budget / CATCH_SHARE);
                }
            });
            grabs.removeIf(PlanSearch::idle);
            work += budget / CATCH_SHARE * 2;
            budget = (long) (budget * GROWTH);
            if (grabs.isEmpty()) {
                least = Integer.MAX_VALUE / 2;
            }
            List<PlanSearch.Given> ways;
            synchronized (found) {
                ways = new ArrayList<PlanSearch.Given>(found);
                found.clear();
            }
            ways.sort((a, b) -> Double.compare(sooner(b.from, b.keys.length), sooner(a.from, a.keys.length)));
            int kept = 0;
            for (PlanSearch.Given way : ways) {
                if (kept < MOST_ARRIVALS && windows.contains(this) && to.fresh(way.from, keys.length + way.keys.length)) {
                    kept++;
                    int[] k = Arrays.copyOf(keys, keys.length + way.keys.length);
                    float[] y = Arrays.copyOf(yaws, k.length);
                    System.arraycopy(way.keys, 0, k, keys.length, way.keys.length);
                    System.arraycopy(way.yaws, 0, y, keys.length, way.keys.length);
                    say(String.format(Locale.ROOT, "%d to ladder %d%s in %d of %d, %.2f higher", from.tick, to.tick, arrived ? " after a gain" : "", way.keys.length, to.tick - keys.length, way.from.posY - to.at.posY));
                    ahead(to, to, way.from, k, y);
                }
            }
        }

        void slice() {
            long t0 = System.nanoTime();
            if (to.catches) {
                sliceCatches();
                seconds += (System.nanoTime() - t0) / SECOND;
                return;
            }
            if (search == null) {
                search = open();
                crowd(this);
            }
            search.shorterThan(allowed() + 1);
            PlanSearch.Result hit = search.slice(budget);
            work += budget;
            budget = (long) (budget * GROWTH);
            if (hit.firstPossibleTick < 0) {
                least = Integer.MAX_VALUE / 2;
            } else {
                least = Math.max(least, hit.firstPossibleTick);
            }
            if (search.idle()) {
                least = Integer.MAX_VALUE / 2;
                search = null;
            }
            List<PlanSearch.Given> ways;
            synchronized (found) {
                ways = new ArrayList<PlanSearch.Given>(found);
                found.clear();
            }
            ways.sort((a, b) -> Integer.compare(a.keys.length, b.keys.length));
            if (AIMED && !to.last && !ways.isEmpty()) {
                List<PlanSearch.Given> on = goingOn(ways);
                if (!on.isEmpty()) {
                    ways = on;
                }
            }
            seconds += (System.nanoTime() - t0) / SECOND;
            for (PlanSearch.Given way : ways.subList(0, Math.min(MOST_ARRIVALS, ways.size()))) {
                if (windows.contains(this)) {
                    arrived(this, way);
                }
            }
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class RouteJointRows {

    private static final long SLICE_NANOS = 150_000_000L;
    private static final int MOST_WAITING = 400;
    private static final int THREADS = Integer.getInteger("pkc.route.jointThreads", 4);
    private static final double CLIMB_SHARE = Double.parseDouble(System.getProperty("pkc.route.jointClimbShare", "0.3"));
    private static final long CLIMB_AFTER = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.route.jointClimbAfter", "3")));
    private static final long RUNS_AFTER = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.route.jointRunsAfter", "6")));
    private static final double FRESH_SHARE = Double.parseDouble(System.getProperty("pkc.route.jointFreshShare", "0"));
    private static final long FRESH_NANOS = 30_000_000L;
    private static final int VARY_EACH = Integer.getInteger("pkc.route.jointVaryEach", 6);
    private static final boolean WISHES = !"false".equals(System.getProperty("pkc.route.jointWishes"));

    private static final class Given {
        final int[] keys;
        final float[] yaws;
        final boolean arrives;
        FastPlayer from;

        Given(int[] keys, float[] yaws, boolean arrives) {
            this.keys = keys;
            this.yaws = yaws;
            this.arrives = arrives;
        }
    }

    private final RouteGoal goal;
    final RouteJointPool pool;
    private final BooleanSupplier stopped;
    private final StringBuilder note = new StringBuilder();
    private final List<Given> waiting = new ArrayList<Given>();
    private int best = Integer.MAX_VALUE;
    private int fresh = Integer.getInteger("pkc.route.jointFresh", -1);
    private RouteJointPool.Row shortest;
    private RouteJointPool.Row wished;
    private final List<double[]> open = new ArrayList<double[]>();
    private int wishAt;
    private List<double[]> wishes = new ArrayList<double[]>();
    private int wishTicks = -1;
    private int running;
    private boolean alone;
    private boolean climbing;
    private int climbed = -1;
    private long foundNanos;
    private RouteJointPool.Row placed;
    private boolean done = true;
    private final AtomicInteger rounds = new AtomicInteger();
    private int routes;
    private int refused;
    private int besides;
    private int landings;
    private final long born = System.nanoTime();
    private long nanos;
    private long landNanos;
    private long pickNanos;

    public RouteJointRows(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, BooleanSupplier stopped) {
        this(world, worlds, start, goal, null, 0.0, 0.0, stopped);
    }

    public RouteJointRows(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, FastPlayer end, double place, double speed, BooleanSupplier stopped) {
        this.goal = goal;
        this.stopped = stopped;
        AABB region = goal.region();
        double[] box = {region.min.x, region.max.x, region.min.z, region.max.z};
        if (end != null) {
            box = new double[]{end.posX - place, end.posX + place, end.posZ - place, end.posZ + place, end.motionX - speed, end.motionX + speed, end.motionZ - speed, end.motionZ + speed};
        }
        pool = new RouteJointPool(world, worlds, start, box);
        pool.over = stopped;
        pool.reached = WaveRoute.reach(goal)::reached;
    }

    public static PlanSearch.Given shorter(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, int[] keys, float[] yaws, long mostNanos, BooleanSupplier stopped) {
        return shorter(world, worlds, start, goal, null, 0.0, 0.0, keys, yaws, mostNanos, stopped);
    }

    public static PlanSearch.Given shorter(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, FastPlayer end, double place, double speed, int[] keys, float[] yaws, long mostNanos, BooleanSupplier stopped) {
        long began = System.nanoTime();
        BooleanSupplier over = () -> stopped.getAsBoolean() || System.nanoTime() - began > mostNanos;
        RouteJointRows rows = new RouteJointRows(world, worlds, start, goal, end, place, speed, over);
        rows.add(keys, yaws, true);
        PlanSearch.Given[] out = new PlanSearch.Given[1];
        while (out[0] == null && !over.getAsBoolean() && rows.slice((k, y) -> out[0] = new PlanSearch.Given(k, y))) {
            continue;
        }
        return out[0];
    }

    public RouteJointRows inventing(int most) {
        pool.hops = true;
        pool.catches = true;
        fresh = most;
        return this;
    }

    public synchronized void add(int[] keys, float[] yaws, boolean arrives) {
        if (arrives) {
            best = Math.min(best, keys.length);
        }
        if (waiting.size() < MOST_WAITING || arrives) {
            waiting.add(new Given(keys.clone(), yaws.clone(), arrives));
        }
    }

    public synchronized void beside(FastPlayer from, int[] keys, float[] yaws, boolean arrives) {
        Given given = new Given(keys.clone(), yaws.clone(), arrives);
        given.from = from.copy();
        waiting.add(given);
    }

    private synchronized List<Given> take() {
        if (alone && !climbing || running >= THREADS || stopped.getAsBoolean() || waiting.isEmpty() && (done || best == Integer.MAX_VALUE)) {
            return null;
        }
        running++;
        List<Given> out = new ArrayList<Given>(waiting);
        waiting.clear();
        done &= out.isEmpty();
        return out;
    }

    public synchronized boolean busy() {
        return running > 0 || best != Integer.MAX_VALUE && (!done || !waiting.isEmpty());
    }

    private synchronized int best() {
        return best;
    }

    public boolean slice(BiConsumer<int[], float[]> found) {
        List<Given> fresh = take();
        if (fresh == null) {
            return false;
        }
        long began = System.nanoTime();
        RouteJointLand landed = null;
        boolean worked = !fresh.isEmpty();
        try {
            if (worked) {
                pool.thin(false);
            }
            for (Given g : fresh) {
                if (g.from != null) {
                    int more = pool.beside(g.from, g.keys, g.yaws, g.arrives);
                    synchronized (this) {
                        besides += more;
                    }
                    continue;
                }
                RouteJointPool.Row row = pool.row(g.keys, g.yaws, g.arrives);
                synchronized (this) {
                    routes++;
                    refused += row != null ? 0 : 1;
                    if (row != null && g.arrives && (shortest == null || row.ticks() < shortest.ticks())) {
                        shortest = row;
                    }
                }
            }
            RouteJointLand[] out = new RouteJointLand[1];
            while (out[0] == null && !done() && !stopped.getAsBoolean() && System.nanoTime() - began < SLICE_NANOS && round(out)) {
                worked = true;
            }
            landed = out[0];
        } finally {
            synchronized (this) {
                nanos += System.nanoTime() - began;
                running--;
                if (landed != null && landed.keys.length < best) {
                    best = landed.keys.length;
                    foundNanos = nanos;
                    note.append(' ').append(best).append(String.format(Locale.ROOT, " at %.1f", (System.nanoTime() - born) / 1.0e9));
                } else {
                    landed = null;
                }
            }
        }
        if (landed != null) {
            found.accept(landed.keys, landed.yaws);
        }
        return worked;
    }

    private synchronized boolean done() {
        return done;
    }

    private boolean round(RouteJointLand[] out) {
        int below = best();
        if (below != Integer.MAX_VALUE && (rounds.incrementAndGet() % VARY_EACH == 0 || climbs())) {
            int legs = pool.legs();
            boolean more = pool.vary(below, false, shortest);
            synchronized (this) {
                climbed = more ? -1 : legs;
            }
        }
        if (below != Integer.MAX_VALUE && stalled(RUNS_AFTER)) {
            pool.runs();
        }
        RouteJointPool.Row over = below == Integer.MAX_VALUE ? null : places();
        if (over != null) {
            boolean more = pool.fresh(over, 0, System.nanoTime() + FRESH_NANOS);
            synchronized (this) {
                placed = more ? null : over;
            }
        }
        long asked = System.nanoTime();
        RouteJointPool.Row row = below == Integer.MAX_VALUE ? null : pool.next(below);
        long picked = System.nanoTime() - asked;
        boolean joins;
        synchronized (this) {
            pickNanos += picked;
            joins = row == null && climbing;
            if (row == null && !joins && (alone || running > 1)) {
                return false;
            }
            alone |= row == null && !joins;
        }
        if (joins) {
            return pool.vary(below, true, shortest);
        }
        if (row == null) {
            boolean more = true;
            try {
                more = below != Integer.MAX_VALUE && (shortest != null && wishing(shortest) || pool.runs() || pool.forgive() || pool.outdated() || climb(below) || pool.thin(true) || pool.deeper()
                        || fresh >= 0 && shortest != null && pool.fresh(shortest, fresh, System.nanoTime() + SLICE_NANOS));
            } finally {
                synchronized (this) {
                    alone = false;
                    done = !more;
                }
            }
            return true;
        }
        try {
            solve(row, out);
        } finally {
            pool.leave(row);
        }
        return true;
    }

    private synchronized RouteJointPool.Row places() {
        return nanos - foundNanos > CLIMB_AFTER && pool.freshNanos.get() < FRESH_SHARE * nanos && shortest != placed ? shortest : null;
    }

    private synchronized boolean stalled(long most) {
        return nanos - foundNanos > most;
    }

    private synchronized boolean climbs() {
        return nanos - foundNanos > CLIMB_AFTER && pool.varyNanos.get() < CLIMB_SHARE * nanos && pool.legs() != climbed;
    }

    private boolean climb(int below) {
        synchronized (this) {
            climbing = true;
        }
        boolean more = pool.vary(below, true, shortest);
        synchronized (this) {
            climbing = false;
            return more || running > 1;
        }
    }

    private void solve(RouteJointPool.Row row, RouteJointLand[] out) {
        RouteJointPlan plan = pool.solve(row);
        if (plan.cost >= RouteJointPool.CLEAN) {
            return;
        }
        long began = System.nanoTime();
        RouteJointLand land = pool.land(row, plan, goal);
        boolean landed = land != null && (land.landed || land.land(goal));
        synchronized (this) {
            landings++;
            landNanos += System.nanoTime() - began;
        }
        if (landed) {
            out[0] = land;
        } else if (!stopped.getAsBoolean()) {
            pool.close(row);
            pool.suspect(row, land == null ? -1 : land.broke);
        }
    }

    private boolean wishing(RouteJointPool.Row row) {
        if (!WISHES) {
            return false;
        }
        if (wished != row) {
            wished = row;
            wishAt = 0;
            open.clear();
        }
        if (wishAt >= row.counts.length) {
            return false;
        }
        double[] wish = pool.wish(row, wishAt++);
        if (wish != null) {
            open.add(wish);
        }
        if (wishAt == row.counts.length) {
            List<double[]> sorted = new ArrayList<double[]>(open);
            sorted.sort((a, b) -> Double.compare(a[3], b[3]));
            synchronized (this) {
                wishes = sorted;
                wishTicks = row.ticks();
            }
        }
        return true;
    }

    public synchronized List<double[]> wishes(int ticks) {
        return wishTicks == ticks ? wishes : new ArrayList<double[]>();
    }

    public String note() {
        return String.format(Locale.ROOT, "whole route: at least %d, %d routes (%d refused), %d flights (%d from beside), %d of %d own climbs, %d of %d own landings, %d landings in %.1f s, picks %.1f s (%d looks), whole %.1f s, learning %.1f s, climbs %.1f s, places %.1f s, %d cuts %s, %d put off, %s, %d asked again, deep %d shaken %d, %d windows, %d totals with %d looks, %.1f s, found%s",
                pool.least(), routes, refused, pool.legs(), besides, pool.catchKept, pool.catchTried, pool.freshKept, pool.freshTried, landings, landNanos / 1.0e9, pickNanos / 1.0e9, pool.lookSum(), pool.wholeNanos.get() / 1.0e9, pool.learnNanos.get() / 1.0e9, pool.varyNanos.get() / 1.0e9, pool.freshNanos.get() / 1.0e9, pool.cutCount, Arrays.toString(pool.widths), pool.putOff, pool.lift.note(), pool.askedAgain, pool.level, pool.shaken, pool.windows, pool.totals, pool.totalLooks, nanos / 1.0e9, note.length() == 0 ? " nothing" : note);
    }
}

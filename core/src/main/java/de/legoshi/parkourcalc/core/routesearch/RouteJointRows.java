package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class RouteJointRows {

    private static final long SLICE_NANOS = 150_000_000L;
    private static final int MOST_WAITING = 400;
    private static final int VARY_EACH = Integer.getInteger("pkc.route.jointVaryEach", 6);
    private static final boolean WISHES = !"false".equals(System.getProperty("pkc.route.jointWishes"));

    private static final class Given {
        final int[] keys;
        final float[] yaws;
        final boolean arrives;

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
    private boolean busy;
    private boolean done = true;
    private int rounds;
    private int routes;
    private int refused;
    private int landings;
    private long nanos;
    private long sliced;
    private long landNanos;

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

    private synchronized List<Given> take() {
        if (busy || stopped.getAsBoolean() || waiting.isEmpty() && (done || best == Integer.MAX_VALUE)) {
            return null;
        }
        busy = true;
        List<Given> out = new ArrayList<Given>(waiting);
        waiting.clear();
        done &= out.isEmpty();
        return out;
    }

    public synchronized boolean busy() {
        return busy || best != Integer.MAX_VALUE && (!done || !waiting.isEmpty());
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
        sliced = began;
        RouteJointLand landed = null;
        try {
            if (!fresh.isEmpty()) {
                pool.thin(false);
            }
            for (Given g : fresh) {
                routes++;
                RouteJointPool.Row row = pool.row(g.keys, g.yaws, g.arrives);
                refused += row != null ? 0 : 1;
                if (row != null && g.arrives && (shortest == null || row.ticks() < shortest.ticks())) {
                    shortest = row;
                }
            }
            while (landed == null && !done && !stopped.getAsBoolean() && System.nanoTime() - began < SLICE_NANOS) {
                landed = round();
            }
            if (landed != null) {
                synchronized (this) {
                    best = Math.min(best, landed.keys.length);
                }
                note.append(' ').append(landed.keys.length).append(String.format(Locale.ROOT, " at %.1f", (nanos + System.nanoTime() - began) / 1.0e9));
            }
        } finally {
            nanos += System.nanoTime() - began;
            synchronized (this) {
                busy = false;
            }
        }
        if (landed != null) {
            found.accept(landed.keys, landed.yaws);
        }
        return true;
    }

    private RouteJointLand round() {
        int below = best();
        if (below != Integer.MAX_VALUE && ++rounds % VARY_EACH == 0) {
            pool.vary(below, false);
        }
        RouteJointPool.Row row = below == Integer.MAX_VALUE ? null : pool.next(below);
        if (row == null) {
            if (below != Integer.MAX_VALUE && shortest != null && wishing(shortest)) {
                return null;
            }
            done = below == Integer.MAX_VALUE || !pool.forgive() && !pool.outdated() && !pool.vary(below, true) && !pool.thin(true) && !pool.deeper() && !(fresh >= 0 && shortest != null && pool.fresh(shortest, fresh, System.nanoTime() + SLICE_NANOS));
            return null;
        }
        RouteJointPlan plan = pool.solve(row);
        if (plan.cost >= RouteJointPool.CLEAN) {
            return null;
        }
        landings++;
        long began = System.nanoTime();
        RouteJointLand land = pool.land(row, plan, goal);
        boolean landed = land != null && (land.landed || land.land(goal));
        landNanos += System.nanoTime() - began;
        if (landed) {
            return land;
        }
        if (!stopped.getAsBoolean()) {
            pool.close(row);
            pool.suspect(row, land == null ? -1 : land.broke);
        }
        return null;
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
        return String.format(Locale.ROOT, "whole route: %d routes (%d refused), %d flights, %d of %d own climbs, %d of %d own landings, %d landings in %.1f s, %d cuts, %d asked again, deep %d shaken %d, %d windows, %.1f s, found%s",
                routes, refused, pool.legs(), pool.catchKept, pool.catchTried, pool.freshKept, pool.freshTried, landings, landNanos / 1.0e9, pool.cutCount, pool.askedAgain, pool.level, pool.shaken, pool.windows, nanos / 1.0e9, note.length() == 0 ? " nothing" : note);
    }
}

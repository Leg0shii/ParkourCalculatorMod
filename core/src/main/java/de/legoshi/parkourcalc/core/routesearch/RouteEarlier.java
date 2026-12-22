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
import java.util.function.Consumer;

public final class RouteEarlier {

    public static final class Config {
        public int threads = 1;
        public long maxWork = 60_000_000L;
        public long firstWork = 100_000L;
        public int workGrowth = 2;
        public int[] rowsBack = {1, 2, 3, 4, 6, 8, 10, 12, 16, 20, 26, 32};
        public int mostTicks = 72;
        public boolean sameOrder = !"false".equals(System.getProperty("pkc.earlier.same"));
        public boolean ownOrders = !"false".equals(System.getProperty("pkc.earlier.own"));
        public double[] depths = {0.0, 0.5, 1.0};
        public BooleanSupplier cancelled = () -> false;
        public Consumer<Offer> onOffer;
    }

    public static final class Offer {
        public final int rowsBack;
        public final int sooner;
        public final int[] keys;
        public final float[] yaws;
        public final String how;

        Offer(int rowsBack, int sooner, int[] keys, float[] yaws, String how) {
            this.rowsBack = rowsBack;
            this.sooner = sooner;
            this.keys = keys;
            this.yaws = yaws;
            this.how = how;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "arrives %d %s sooner when it starts %d %s earlier", sooner, sooner == 1 ? "tick" : "ticks", rowsBack, rowsBack == 1 ? "row" : "rows");
        }
    }

    private static final int SPARE = 1;

    private final class Hunt {
        final int rowsBack;
        final boolean same;
        final double depth;
        final FastPlayer start;
        PlanSearch search;
        int target;
        int first = -1;
        long used;
        boolean busy;
        boolean done;
        String end = "";

        Hunt(int rowsBack, boolean same, double depth, FastPlayer start) {
            this.rowsBack = rowsBack;
            this.same = same;
            this.depth = depth;
            this.start = start;
        }

        double rank() {
            double size = (rowsBack + routeTicks) / (double) routeTicks;
            return Math.max(used, config.firstWork) * size * size * (same ? 0.5 : 1.0);
        }

        int wanted() {
            int most = rowsBack + routeTicks - sooner - 1;
            return first < 0 || depth == 0.0 ? most : Math.max(first, most - (int) Math.round(depth * (most - first)));
        }

        PlanSearch.Result slice() {
            int most = rowsBack + routeTicks - sooner - 1;
            if (search == null || !same && target != wanted()) {
                target = wanted();
                open(most);
            }
            search.shorterThan(most + 1 + SPARE);
            long before = search.work();
            PlanSearch.Result hit = search.slice(Math.max(config.firstWork, used));
            long cost = Math.max(1L, search.work() - before);
            used += cost;
            first = Math.max(first, search.firstPossibleTick());
            if (!hit.found && search.idle()) {
                done = true;
                end = hit.covered ? "dry" : hit.note;
            }
            synchronized (RouteEarlier.this) {
                work += cost;
            }
            return hit;
        }

        private void open(int most) {
            PlanSearch.Config c = new PlanSearch.Config();
            c.maxWork = config.maxWork;
            c.slices = true;
            c.maxTicks = Math.min(config.mostTicks, most + SPARE);
            c.extraTicks = config.mostTicks;
            c.leastTicks = same ? 1 : target;
            c.ownOrders = !same;
            c.cancelled = config.cancelled;
            int from = olderRows - rowsBack;
            if (same) {
                c.given.add(new PlanSearch.Given(Arrays.copyOfRange(keys, from, keys.length), Arrays.copyOfRange(yaws, from, yaws.length)));
            }
            FastWorld[] later = Arrays.copyOfRange(worlds, Math.min(from, worlds.length - 1), worlds.length);
            search = new PlanSearch(later[0], later, start, goal, c);
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%s%d%s first %s %.2fM %s", same ? "same " : "own ", rowsBack, same ? "" : String.format(Locale.ROOT, "/%.1f", depth),
                    first < 0 ? "none" : String.valueOf(first - rowsBack - routeTicks), used / 1.0e6, end);
        }
    }

    private final FastWorld[] worlds;
    private final FastPlayer past;
    private final int[] keys;
    private final float[] yaws;
    private final int olderRows;
    private final int routeTicks;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private final Config config;
    private final List<Hunt> hunts = new ArrayList<Hunt>();
    private volatile Offer best;
    private volatile int sooner;
    private long work;
    private int busy;
    private Throwable failure;

    public RouteEarlier(FastWorld[] worlds, FastPlayer past, int[] keys, float[] yaws, int olderRows, RouteGoal goal, Config config) {
        this.worlds = worlds;
        this.past = past;
        this.keys = keys;
        this.yaws = yaws;
        this.olderRows = olderRows;
        this.routeTicks = keys.length - olderRows;
        this.goal = goal;
        this.reach = WaveRoute.reach(goal);
        this.config = config;
    }

    public Offer search() {
        FastPlayer[] states = play();
        for (int back : config.rowsBack) {
            if (back <= olderRows) {
                if (config.sameOrder) {
                    hunts.add(new Hunt(back, true, 0.0, states[olderRows - back]));
                }
                for (double depth : config.ownOrders ? config.depths : new double[0]) {
                    hunts.add(new Hunt(back, false, depth, states[olderRows - back]));
                }
            }
        }
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 1; i < config.threads; i++) {
            Thread t = new Thread(this::work, "pkc-route-earlier-" + i);
            t.setDaemon(true);
            t.start();
            crew.add(t);
        }
        work();
        for (Thread t : crew) {
            try {
                t.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (failure != null) {
            throw new IllegalStateException("earlier start search failed", failure);
        }
        return best;
    }

    public String note() {
        StringBuilder out = new StringBuilder(best == null ? "nothing sooner" : best + " by " + best.how);
        out.append(String.format(Locale.ROOT, ", %.1fM work", work / 1.0e6));
        for (Hunt h : hunts) {
            out.append(" [").append(h).append(']');
        }
        return out.toString();
    }

    private FastPlayer[] play() {
        Movement189 movement = new Movement189(worlds[0]);
        FastPlayer p = past.copy();
        FastPlayer[] out = new FastPlayer[olderRows + 1];
        out[0] = p.copy();
        for (int i = 0; i < olderRows; i++) {
            tick(movement, p, i, keys[i], yaws[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    private void tick(Movement189 movement, FastPlayer p, int row, int key, float yaw) {
        p.yaw = yaw;
        movement.world(worlds[Math.min(row, worlds.length - 1)]);
        movement.tick(p, key);
    }

    private boolean lands(Hunt h, PlanSearch.Result hit) {
        Movement189 movement = new Movement189(worlds[0]);
        FastPlayer p = h.start.copy();
        for (int i = 0; i < hit.keys.length; i++) {
            tick(movement, p, olderRows - h.rowsBack + i, hit.keys[i], hit.yaws[i]);
        }
        return reach.reached(p);
    }

    private void work() {
        for (Hunt h = take(); h != null; h = take()) {
            PlanSearch.Result hit = null;
            Throwable problem = null;
            try {
                hit = h.slice();
            } catch (RuntimeException | Error e) {
                problem = e;
            }
            finished(h, hit, problem);
        }
    }

    private synchronized Hunt take() {
        while (failure == null && !config.cancelled.getAsBoolean() && work < config.maxWork) {
            Hunt next = null;
            for (Hunt h : hunts) {
                if (!h.busy && !h.done && (next == null || h.rank() < next.rank())) {
                    next = h;
                }
            }
            if (next != null) {
                next.busy = true;
                busy++;
                return next;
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

    private synchronized void finished(Hunt h, PlanSearch.Result hit, Throwable problem) {
        busy--;
        h.busy = false;
        if (problem != null) {
            failure = problem;
        } else if (hit != null && hit.found && hit.keys != null) {
            int gain = h.rowsBack + routeTicks - hit.keys.length;
            if (gain > sooner && lands(h, hit)) {
                sooner = gain;
                best = new Offer(h.rowsBack, gain, hit.keys.clone(), hit.yaws.clone(), h.toString());
                if (config.onOffer != null) {
                    config.onOffer.accept(best);
                }
            }
        }
        notifyAll();
    }
}

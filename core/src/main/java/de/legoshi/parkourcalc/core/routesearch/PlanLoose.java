package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class PlanLoose {

    public static final class Config {
        public long maxWork = 200_000_000L;
        public long firstWork = 3_000_000L;
        public int workGrowth = 3;
        public long landWork = 500_000L;
        public long listWork = Long.getLong("pkc.x.lw", 100_000L);
        public int threads = 1;
        public boolean squeeze = true;
        public int[] spares = {24, 34, 18, 12};
        public double[] descents = {0.8, 0.55, 0.3};
        public boolean byOrder = false;
        public double dive = 0.1;
        public double spread = 1.0;
        public double tried = 0.15;
        public int repeats = 0;
        public int alike = Integer.getInteger("pkc.x.alike", 6);
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onRoute;
    }

    public static final class Result {
        public volatile int[] keys;
        public volatile float[] yaws;
        public volatile long work;
        public long sims;
        public String note = "";

        public boolean found() {
            return keys != null;
        }
    }

    private static final int MOST_TICKS = 100;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final Config config;
    private final Result result = new Result();
    private final StringBuilder note = new StringBuilder();
    private volatile int limit = Integer.MAX_VALUE;
    private volatile boolean routed;
    private final List<PlanSearch> running = new ArrayList<PlanSearch>();
    private int least;
    private boolean hungry;

    public PlanLoose(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.origin = origin.copy();
        this.goal = goal;
        this.config = config;
    }

    public synchronized void shorterThan(int ticks) {
        if (ticks < limit) {
            limit = ticks;
            routed = true;
            for (PlanSearch search : running) {
                search.shorterThan(limit);
            }
        }
    }

    public Result run() {
        land();
        if (routed && config.squeeze) {
            squeeze();
        }
        result.note = note.toString().trim();
        return result;
    }

    private boolean spent() {
        return result.work >= config.maxWork || config.cancelled.getAsBoolean();
    }

    private void land() {
        PlanSearch[] searches = new PlanSearch[config.spares.length];
        Queue<Integer> turns = new ConcurrentLinkedQueue<Integer>();
        for (int i = 0; i < searches.length; i++) {
            turns.add(i);
        }
        int crew = Math.max(1, Math.min(config.threads, searches.length));
        Runnable worker = () -> {
            for (Integer i = turns.poll(); i != null && !routed && !spent(); i = turns.poll()) {
                if (searches[i] == null) {
                    searches[i] = prepared(MOST_TICKS, config.spares[i], config.maxWork, Math.max(1, config.threads / crew));
                }
                if (!advance(searches[i], "spare " + config.spares[i], config.landWork)) {
                    turns.clear();
                } else if (!searches[i].idle()) {
                    turns.add(i);
                }
            }
        };
        together(crew, worker);
    }

    private static void together(int crew, Runnable worker) {
        AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        List<Thread> helpers = new ArrayList<Thread>();
        for (int i = 1; i < crew; i++) {
            Thread t = new Thread(worker, "pkc-route-loose-" + i);
            t.setDaemon(true);
            t.setUncaughtExceptionHandler((thread, problem) -> failure.compareAndSet(null, problem));
            t.start();
            helpers.add(t);
        }
        worker.run();
        boolean interrupted = false;
        for (Thread t : helpers) {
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
        if (failure.get() != null) {
            throw new IllegalStateException("loose plan search failed", failure.get());
        }
    }

    private boolean search(int target, long budget) {
        return advance(prepared(target, -1, budget, config.threads), "to " + target, budget);
    }

    private PlanSearch prepared(int target, int spare, long budget, int threads) {
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxWork = budget;
        c.threads = threads;
        c.maxTicks = target;
        c.leastTicks = target;
        c.spare = spare;
        c.extraTicks = MOST_TICKS;
        c.listWork = config.listWork;
        c.eager = true;
        c.slices = true;
        c.eagerMiss = config.tried;
        c.byOrder = config.byOrder;
        c.dive = config.dive;
        c.spread = config.spread;
        c.mostRepeats = config.repeats;
        c.coarse = !Boolean.getBoolean("pkc.x.fine");
        c.mostAlike = config.alike;
        final int before = limit;
        c.cancelled = () -> config.cancelled.getAsBoolean() || limit < before;
        c.onRoute = this::found;
        return new PlanSearch(world, timeline, origin, goal, c);
    }

    private boolean advance(PlanSearch search, String name, long budget) {
        final int before = limit;
        long share = Math.min(budget, config.maxWork - result.work);
        long work = search.work();
        long sims = search.sims();
        synchronized (this) {
            running.add(search);
            search.shorterThan(Math.min(limit, MOST_TICKS + 1));
        }
        PlanSearch.Result hit = search.slice(share);
        synchronized (this) {
            running.remove(search);
            work = hit.work - work;
            result.work += work;
            result.sims += hit.sims - sims;
            hungry |= work >= share;
            note.append(String.format(Locale.ROOT, " [%s: %s, %.1fM]", name, hit.found ? hit.ticks + " ticks" : "none", work / 1.0e6));
            least = Math.max(least, hit.firstPossibleTick);
            if (!hit.covered) {
                note.append(' ').append(hit.note);
            }
        }
        return hit.covered || limit < before;
    }

    private void squeeze() {
        int swapped = 0;
        long budget = config.firstWork;
        hungry = false;
        for (int i = 0; !spent() && limit > least; ) {
            int before = limit;
            if (i == 0 && result.found() && result.keys.length == before && swapped != before) {
                swap(budget);
                swapped = limit;
            } else if (i > 0) {
                int target = least + (int) Math.round(config.descents[i - 1] * (before - least));
                if (target < before && !search(target, budget)) {
                    return;
                }
            }
            if (limit < before && i > 0) {
                i = 0;
            } else if (++i > config.descents.length) {
                if (!hungry) {
                    return;
                }
                hungry = false;
                i = 0;
                swapped = 0;
                budget *= config.workGrowth;
            }
        }
    }

    private void swap(long budget) {
        ContactSwap.Config c = new ContactSwap.Config();
        c.maxWork = Math.min(budget, config.maxWork - result.work);
        c.threads = config.threads;
        final int before = limit;
        c.cancelled = () -> config.cancelled.getAsBoolean() || limit < before && limit < result.keys.length;
        c.onRoute = this::found;
        ContactSwap.Result shorter = new ContactSwap(world, timeline, origin, goal, c).improve(result.keys, result.yaws);
        result.work += shorter.work;
        result.sims += shorter.sims;
        hungry |= shorter.work >= c.maxWork;
        note.append(String.format(Locale.ROOT, " [swap: %d, %.1fM]", result.keys.length, shorter.work / 1.0e6));
    }

    private synchronized void found(int[] keys, float[] yaws) {
        if (keys.length >= limit) {
            return;
        }
        result.keys = keys;
        result.yaws = yaws;
        limit = keys.length;
        routed = true;
        if (config.onRoute != null) {
            config.onRoute.accept(keys.clone(), yaws.clone());
        }
    }
}

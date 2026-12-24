package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

public final class PlanLoose {

    public static final class Config {
        public long maxWork = 200_000_000L;
        public long landWork = 500_000L;
        public long squeezeWork = 1_000_000L;
        public long listWork = 100_000L;
        public int threads = 1;
        public boolean squeeze = true;
        public int[] spares = {24, 34, 18, 12};
        public double[] descents = {0.8, 0.55, 0.3};
        public boolean byOrder = false;
        public double dive = 0.1;
        public boolean ways = true;
        public double spread = 1.0;
        public double tried = 0.15;
        public int repeats = 0;
        public int alike = 6;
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

    private static final class Turn {
        final String name;
        final PlanSearch search;
        volatile boolean busy;
        volatile boolean done;

        Turn(String name, PlanSearch search) {
            this.name = name;
            this.search = search;
        }
    }

    private static final int MOST_TICKS = 100;
    private static final int NEAR_SHARE = 8;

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
    private PlanForward mapped;
    private int least;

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
        mapped = PlanSearch.mapped(world, timeline, origin, goal, config());
        if (mapped != null) {
            least = mapped.firstGoalTick;
            result.work += mapped.work();
            land();
            if (routed && config.squeeze) {
                squeeze();
            }
        } else {
            note.append("no map");
        }
        result.note = note.toString().trim();
        return result;
    }

    private boolean spent() {
        return result.work >= config.maxWork || config.cancelled.getAsBoolean();
    }

    private void land() {
        List<Turn> open = new ArrayList<Turn>();
        for (int spare : config.spares) {
            open.add(new Turn("spare " + spare, prepared(MOST_TICKS, spare)));
        }
        Queue<Turn> turns = new ConcurrentLinkedQueue<Turn>(open);
        together(Math.min(config.threads, open.size()), () -> {
            for (Turn turn = turns.poll(); turn != null && !routed && !spent(); turn = turns.poll()) {
                advance(turn, config.landWork);
                if (!turn.done) {
                    turns.add(turn);
                }
            }
        });
    }

    private void squeeze() {
        Map<Integer, Turn> known = new HashMap<Integer, Turn>();
        AtomicInteger busy = new AtomicInteger();
        together(Math.min(config.threads, config.descents.length), () -> {
            while (!spent()) {
                Turn turn = next(known, busy);
                if (turn != null) {
                    advance(turn, config.squeezeWork);
                    synchronized (known) {
                        turn.busy = false;
                        busy.decrementAndGet();
                        known.notifyAll();
                    }
                } else if (rests(known, busy)) {
                    return;
                }
            }
        });
    }

    private Turn next(Map<Integer, Turn> known, AtomicInteger busy) {
        synchronized (known) {
            Turn next = null;
            int shortest = limit;
            for (double descent : config.descents) {
                int wanted = least + (int) Math.round(descent * (shortest - least));
                if (wanted >= shortest) {
                    continue;
                }
                int target = wanted;
                int near = Math.max(1, (shortest - least) / NEAR_SHARE);
                for (int k : known.keySet()) {
                    target = k < shortest && Math.abs(k - wanted) <= near ? k : target;
                }
                Turn turn = known.computeIfAbsent(target, k -> new Turn("to " + k, prepared(k, -1)));
                if (!turn.busy && !turn.done && (next == null || turn.search.work() < next.search.work())) {
                    next = turn;
                }
            }
            for (int target = shortest - 1; target >= least && next == null; target--) {
                next = known.containsKey(target) ? null : new Turn("to " + target, prepared(target, -1));
                if (next != null) {
                    known.put(target, next);
                }
            }
            if (next != null) {
                next.busy = true;
                busy.incrementAndGet();
            }
            known.keySet().removeIf(target -> target >= shortest && !known.get(target).busy);
            return next;
        }
    }

    private static boolean rests(Map<Integer, Turn> known, AtomicInteger busy) {
        synchronized (known) {
            if (busy.get() == 0) {
                return true;
            }
            try {
                known.wait(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return true;
            }
            return false;
        }
    }

    static void together(int crew, Runnable worker) {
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
        Throwable problem = failure.get();
        if (problem instanceof CancellationException) {
            throw (CancellationException) problem;
        }
        if (problem != null) {
            throw new IllegalStateException("loose plan search failed: " + problem + " at " + Arrays.stream(problem.getStackTrace()).limit(4).map(StackTraceElement::toString).collect(Collectors.joining(" < ")), problem);
        }
    }

    private PlanSearch prepared(int target, int spare) {
        PlanSearch.Config c = config();
        c.threads = Math.max(1, config.threads / (spare >= 0 ? config.spares.length : config.descents.length));
        c.maxTicks = target;
        c.leastTicks = target;
        c.spare = spare;
        c.mapped = mapped;
        c.cancelled = () -> config.cancelled.getAsBoolean() || (spare >= 0 ? routed : target >= limit);
        c.onRoute = this::found;
        return new PlanSearch(world, timeline, origin, goal, c);
    }

    private PlanSearch.Config config() {
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxWork = config.maxWork;
        c.threads = config.threads;
        c.maxTicks = MOST_TICKS;
        c.extraTicks = MOST_TICKS;
        c.listWork = config.listWork;
        c.eager = true;
        c.slices = true;
        c.eagerMiss = config.tried;
        c.byOrder = config.byOrder;
        c.dive = config.dive;
        c.ways = config.ways;
        c.spread = config.spread;
        c.mostRepeats = config.repeats;
        c.coarse = true;
        c.mostAlike = config.alike;
        c.cancelled = config.cancelled;
        return c;
    }

    private void advance(Turn turn, long budget) {
        PlanSearch search = turn.search;
        long work = search.work();
        long sims = search.sims();
        synchronized (this) {
            running.add(search);
            search.shorterThan(Math.min(limit, MOST_TICKS + 1));
        }
        PlanSearch.Result hit = search.slice(Math.min(budget, config.maxWork - result.work));
        synchronized (this) {
            running.remove(search);
            turn.done = search.idle();
            spend(turn.name, hit.found ? hit.ticks : 0, hit.work - work, hit.sims - sims);
        }
    }

    private synchronized void spend(String name, int ticks, long work, long sims) {
        result.work += work;
        result.sims += sims;
        note.append(String.format(Locale.ROOT, " [%s: %s, %.1fM]", name, ticks > 0 ? ticks + " ticks" : "none", work / 1.0e6));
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

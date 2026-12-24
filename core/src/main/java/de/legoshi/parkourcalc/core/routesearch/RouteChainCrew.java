package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

final class RouteChainCrew {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.chainCrew"));

    static final boolean ALONE = !"false".equals(System.getProperty("pkc.route.chainOneSearch"));

    private static final boolean ONE = !"false".equals(System.getProperty("pkc.route.chainOneKick"));
    private static final int MOST_HELPERS = 7;
    private static final int THREADS_PER_KICK = 4;
    private static final int LEVELS = 3;
    private static final int MOST_FLOWN = 8;
    private static final int HANDS_FROM = Integer.getInteger("pkc.route.chainHandsFrom", 3);
    static final boolean FIRST = !"false".equals(System.getProperty("pkc.route.chainGoesFirst"));
    private static final int THREADS_PER_SHARED_KICK = Integer.getInteger("pkc.route.chainKickThreads", 7);
    private static final boolean FOREMOST = !"false".equals(System.getProperty("pkc.route.chainHelpsForemost"));
    private static final long ASKED_NANOS = 1_000_000_000L;
    private static final long NAP_MILLIS = 2L;

    private final ArrayDeque<Job> jobs = new ArrayDeque<Job>();
    private final Map<Integer, Integer> sought = new HashMap<Integer, Integer>();
    private final Map<Integer, long[]> asked = new HashMap<Integer, long[]>();
    private final Map<Object, List<RouteTailRun.Flight>> flown = new ConcurrentHashMap<Object, List<RouteTailRun.Flight>>();
    private final AtomicInteger resting = new AtomicInteger();
    private final AtomicLong idled = new AtomicLong();
    private final AtomicInteger kicking = new AtomicInteger();
    private final AtomicInteger helped = new AtomicInteger();
    private final AtomicInteger climbing = new AtomicInteger();
    private final AtomicInteger hands = new AtomicInteger();
    final RouteChainClimb.Rooms rooms = new RouteChainClimb.Rooms();
    private final List<Seek> seeks = new CopyOnWriteArrayList<Seek>();
    private final ThreadLocal<Seek> own = new ThreadLocal<Seek>();

    static final class Seek {
        private final Object chain;
        private final DoubleSupplier left;

        private Seek(Object chain, DoubleSupplier left) {
            this.chain = chain;
            this.left = left;
        }
    }

    interface Hand {
        void take(int part);

        void rest();
    }

    private static final class Job {
        final int parts;
        final Supplier<Hand> hands;
        final Seek seek;
        final AtomicInteger next = new AtomicInteger();
        int helpers;
        int running;
        Throwable problem;

        Job(int parts, Supplier<Hand> hands, Seek seek) {
            this.parts = parts;
            this.hands = hands;
            this.seek = seek;
        }
    }

    void flies(Object way, List<RouteTailRun.Flight> flights) {
        if (!flights.isEmpty()) {
            flown.merge(way, new ArrayList<RouteTailRun.Flight>(flights), (before, now) -> {
                List<RouteTailRun.Flight> all = new ArrayList<RouteTailRun.Flight>(now);
                all.addAll(before);
                return new ArrayList<RouteTailRun.Flight>(all.subList(0, Math.min(MOST_FLOWN, all.size())));
            });
        }
    }

    boolean flies() {
        return !flown.isEmpty();
    }

    List<RouteTailRun.Flight> flown(Object way) {
        return flown.getOrDefault(way, Collections.<RouteTailRun.Flight>emptyList());
    }

    Seek starts(Object chain, DoubleSupplier left) {
        Seek seek = new Seek(chain, left);
        seeks.add(seek);
        own.set(seek);
        return seek;
    }

    void ends(Seek seek) {
        seeks.remove(seek);
        own.remove();
    }

    private boolean open(Job job) {
        return job.helpers < MOST_HELPERS && job.next.get() < job.parts && (!FOREMOST || job.seek == null || !passed(job.seek));
    }

    private boolean passed(Seek seek) {
        double left = seek.left.getAsDouble();
        for (Seek other : seeks) {
            if (other.chain == seek.chain && other.left.getAsDouble() < left) {
                return true;
            }
        }
        return false;
    }

    void resting(int more) {
        resting.addAndGet(more);
    }

    void idled(long nanos) {
        idled.addAndGet(nanos);
    }

    long idled() {
        return idled.get();
    }

    synchronized boolean waits() {
        for (Job open : jobs) {
            if (open(open)) {
                return true;
            }
        }
        return false;
    }

    boolean rests() {
        return ON && resting.get() > 0;
    }

    boolean shares(int threads) {
        return ON && threads >= HANDS_FROM;
    }

    private int most(int threads) {
        return Math.max(1, threads / (ALONE && shares(threads) ? THREADS_PER_SHARED_KICK : THREADS_PER_KICK));
    }

    boolean seeks(int surface, int threads, boolean free) {
        synchronized (sought) {
            if (!free && ONE && sought.getOrDefault(surface, 0) >= most(threads)) {
                return false;
            }
            sought.merge(surface, 1, Integer::sum);
            return true;
        }
    }

    void leaves(int surface) {
        synchronized (sought) {
            sought.merge(surface, -1, Integer::sum);
        }
    }

    void kicking(int surface, boolean held, int more) {
        kicking.addAndGet(more);
        if (!held) {
            synchronized (sought) {
                sought.merge(surface, more, Integer::sum);
            }
        }
    }

    boolean full(int surface, int level, int threads) {
        synchronized (sought) {
            boolean full = ONE && sought.getOrDefault(surface, 0) >= most(threads);
            if (full && !behind(surface, level)) {
                asked.computeIfAbsent(surface, k -> new long[LEVELS])[level] = System.nanoTime();
            }
            return full || behind(surface, level);
        }
    }

    boolean behind(int surface, int level) {
        synchronized (sought) {
            long[] at = asked.get(surface);
            for (int before = 0; at != null && before < level; before++) {
                if (at[before] != 0L && System.nanoTime() - at[before] < ASKED_NANOS) {
                    return true;
                }
            }
            return false;
        }
    }

    boolean needs(int threads) {
        return ON && kicking.get() * (MOST_HELPERS + 1) >= threads;
    }

    void climbing(int more) {
        climbing.addAndGet(more);
    }

    boolean serve(int threads, long millis) {
        int kicks = kicking.get() + climbing.get();
        if (kicks == 0 || !shares(threads)) {
            return false;
        }
        if (hands.incrementAndGet() > Math.min(kicks * MOST_HELPERS, threads / 2)) {
            hands.decrementAndGet();
            return false;
        }
        boolean before = RunGroup.first(FIRST);
        try {
            help(millis);
        } finally {
            RunGroup.first(before);
            hands.decrementAndGet();
        }
        return true;
    }

    int helped() {
        return helped.get();
    }

    void all(int parts, Hand own, Supplier<Hand> hands) {
        Job job = new Job(parts, hands, this.own.get());
        synchronized (this) {
            jobs.add(job);
            notifyAll();
        }
        try {
            work(job, own);
        } finally {
            boolean cut = false;
            synchronized (this) {
                job.next.set(parts);
                jobs.remove(job);
                while (job.running > 0) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        cut = true;
                    }
                }
            }
            if (cut) {
                Thread.currentThread().interrupt();
            }
        }
        if (job.problem != null) {
            throw new IllegalStateException(job.problem);
        }
    }

    private static void work(Job job, Hand hand) {
        for (int part = job.next.getAndIncrement(); part < job.parts; part = job.next.getAndIncrement()) {
            hand.take(part);
        }
        hand.rest();
    }

    boolean help(long millis) {
        Job job = null;
        long began = System.nanoTime();
        long until = began + millis * 1_000_000L;
        resting.incrementAndGet();
        try {
            synchronized (this) {
                while (job == null) {
                    for (Job open : jobs) {
                        if (open(open)) {
                            job = open;
                            break;
                        }
                    }
                    if (job != null) {
                        job.helpers++;
                        job.running++;
                    } else if (System.nanoTime() >= until) {
                        return false;
                    } else {
                        wait(NAP_MILLIS);
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            resting.decrementAndGet();
            idled(System.nanoTime() - began);
        }
        try {
            work(job, job.hands.get());
            helped.incrementAndGet();
        } catch (RuntimeException e) {
            fail(job, e);
        } catch (Error e) {
            fail(job, e);
        } finally {
            synchronized (this) {
                job.running--;
                notifyAll();
            }
        }
        return true;
    }

    private synchronized void fail(Job job, Throwable problem) {
        job.problem = problem;
        job.next.set(job.parts);
    }
}

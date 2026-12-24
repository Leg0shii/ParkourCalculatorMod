package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.routesearch.RouteChain;
import de.legoshi.parkourcalc.core.routesearch.RouteGoal;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

final class RouteChainLane {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.chain"));
    private static final boolean FOLLOWS = !"false".equals(System.getProperty("pkc.route.chainFollows"));
    private static final boolean NOTES = Boolean.getBoolean("pkc.chain.note");
    private static final int THREADS = Integer.getInteger("pkc.route.chainThreads", 14);
    private static final int RESTS_BELOW = Integer.getInteger("pkc.route.chainRestsBelow", THREADS);
    private static final int LONG_TICKS = Integer.getInteger("pkc.route.chainTicks", 80);
    private static final long WAIT_NANOS = Long.getLong("pkc.route.chainWaitMs", 1500L) * 1_000_000L;
    private static final long SMALL_WAIT_NANOS = Long.getLong("pkc.route.chainSmallWaitMs", 1500L) * 1_000_000L;
    private static final int SMALL_CREW = 8;
    private static final long SHORT_WAIT_NANOS = Long.getLong("pkc.route.chainShortWaitMs", 2500L) * 1_000_000L;
    private static final long SMALL_SHORT_WAIT_NANOS = Long.getLong("pkc.route.chainSmallShortWaitMs", 2500L) * 1_000_000L;
    private static final long EMPTY_NANOS = Long.getLong("pkc.route.chainEmptyMs", 90000L) * 1_000_000L;
    private static final long LONG_EMPTY_NANOS = Long.getLong("pkc.route.chainLongEmptyMs", 240000L) * 1_000_000L;
    private static final long POLL_MILLIS = 20L;
    private static final long LEND_MILLIS = 100L;
    private static final boolean LENDS = !"false".equals(System.getProperty("pkc.route.chainLends"));
    private static final double CROWDED = 0.5;
    private static final double RUN = 0.36;
    private static final double CLEARLY_LONG = 45.0;
    private static final double AT_ONCE = 60.0;
    private static final double LOOKS_FROM = 25.0;
    private static final double SURELY_LONG = Double.parseDouble(System.getProperty("pkc.route.chainSurely", "60"));
    private static final double SMALL_SURELY_LONG = Double.parseDouble(System.getProperty("pkc.route.chainSmallSurely", "50"));
    private static final boolean LOOKS_LATER = !"false".equals(System.getProperty("pkc.route.chainLooksLater"));
    private static final boolean WET = !"false".equals(System.getProperty("pkc.route.chainWet"));
    private static final boolean LATE_LEADS = !"false".equals(System.getProperty("pkc.route.chainLateLeads"));
    private static final long LEADS_AFTER_NANOS = Long.getLong("pkc.route.chainLeadsAfterMs", 6000L) * 1_000_000L;
    private static final int LOOKERS = 3;
    private static final boolean PLAIN = !"false".equals(System.getProperty("pkc.route.chainPlain"));
    private static final int SHORTENERS = Integer.getInteger("pkc.route.shorteners", 4);
    private static final boolean FIRST = !"false".equals(System.getProperty("pkc.route.chainFirst"));
    private static final long FIRST_NANOS = Long.getLong("pkc.route.chainFirstMs", 45000L) * 1_000_000L;
    private static final long IDLE_AFTER_NANOS = 3_000_000_000L;
    private static final double MOST_IDLE = 0.25;

    private final FastWorld base;
    private final FastWorld[] timeline;
    private final FastPlayer start;
    private final RouteGoal goal;
    private final WaveRoute build;
    private final int workers;
    private final IntSupplier known;
    private final Supplier<List<InputRow>> best;
    private final BooleanSupplier wanted;
    private final Consumer<List<InputRow>> onRoute;
    private final StringBuffer gains = new StringBuffer();
    private volatile int shortest = Integer.MAX_VALUE;
    private volatile int lent;
    private volatile long patience = EMPTY_NANOS;
    private volatile long leadsSince;
    private volatile long leadsFrom;
    private volatile LongSupplier idled;
    private volatile boolean idles;
    private volatile boolean farAway;

    RouteChainLane(FastWorld base, FastWorld[] timeline, FastPlayer start, RouteGoal goal, WaveRoute build, int workers,
                   IntSupplier known, Supplier<List<InputRow>> best, BooleanSupplier wanted, Consumer<List<InputRow>> onRoute) {
        this.base = base;
        this.timeline = timeline;
        this.start = start.copy();
        this.start.follows = FOLLOWS;
        this.start.facing = start.yaw;
        this.goal = goal;
        this.build = build;
        this.workers = workers;
        this.known = known;
        this.best = best;
        this.wanted = wanted;
        this.onRoute = onRoute;
    }

    String run() {
        long t0 = System.nanoTime();
        final RouteChain[] chain = new RouteChain[1];
        RouteChain.Config c = new RouteChain.Config();
        c.plain = PLAIN;
        int lookers = Math.max(1, Math.min(THREADS, clearlyLong() ? workers : workers / LOOKERS));
        c.threads = Math.max(lookers, Math.min(SHORTENERS, workers));
        c.leastLeft = clearlyLong() ? 0.0 : CLEARLY_LONG;
        c.crowded = () -> RouteHeap.shareAfterCollection() > CROWDED;
        c.cancelled = () -> {
            int best = known.getAsInt();
            if (best > 0) {
                chain[0].shorterThan(best);
            }
            return enough() || best == 0 && System.nanoTime() - t0 > patience;
        };
        c.onRoute = (keys, found) -> {
            if (keys.length >= shortest) {
                return;
            }
            float[] yaws = FOLLOWS ? FacingTurn.followed(start.yaw, found) : found;
            List<InputRow> rows = build.rows(keys, yaws);
            boolean lands = rows != null && build.lands(rows);
            gains.append(String.format(Locale.ROOT, " %d%s at %.2fs", keys.length, lands ? "" : build.replays(keys, yaws) ? " turns failed" : " replay failed", (System.nanoTime() - t0) / 1e9));
            if (lands) {
                shortest = Math.min(shortest, keys.length);
                onRoute.accept(rows);
            }
        };
        chain[0] = new RouteChain(base, timeline, start, goal, c);
        c.threads = lookers;
        double left = clearlyLong() || straight() < LOOKS_FROM ? 0.0 : chain[0].look();
        boolean sure = clearlyLong() || surely(left);
        farAway = sure;
        if (!sure && !waited(t0, workers < SMALL_CREW ? SMALL_WAIT_NANOS : WAIT_NANOS)) {
            return " chain[stopped]";
        }
        if (enough()) {
            return " chain[not needed]";
        }
        if (!sure && LOOKS_LATER && known.getAsInt() == 0) {
            c.threads = Math.max(1, Math.min(THREADS, workers / 2));
            sure = surely(chain[0].look());
            farAway = sure && known.getAsInt() == 0;
        }
        if (!sure && WET && known.getAsInt() == 0 && bathes(chain[0])) {
            c.leastLeft = 0.0;
            sure = true;
            farAway = true;
        }
        spread(c, sure || LATE_LEADS);
        AtomicBoolean over = new AtomicBoolean();
        Thread lender = new Thread(() -> lend(chain[0], over), "pkc-route-chain-lend");
        lender.setDaemon(true);
        if (LENDS) {
            lender.start();
        }
        RouteChain.Result r = null;
        idled = chain[0]::idled;
        leadsSince = sure ? System.nanoTime() : 0L;
        leadsFrom = !sure && LATE_LEADS && chain[0].look() >= c.leastLeft ? t0 + LEADS_AFTER_NANOS : 0L;
        try {
            r = chain[0].run();
            if (r.windows == 0 && !r.found() && r.left < c.leastLeft && waited(t0, workers < SMALL_CREW ? SMALL_SHORT_WAIT_NANOS : SHORT_WAIT_NANOS) && !enough()) {
                c.leastLeft = 0.0;
                if (LATE_LEADS) {
                    spread(c, true);
                    leadsFrom = t0 + LEADS_AFTER_NANOS;
                }
                r = chain[0].run();
            }
        } finally {
            leadsSince = 0L;
            leadsFrom = 0L;
            over.set(true);
            if (NOTES) {
                System.out.println(chain[0].noted());
            }
        }
        return String.format(Locale.ROOT, " chain[about %.0f ticks, %d landings, %d lent,%s %.1fM work, %.1fs%s]", r.left, r.windows, lent, gains, r.work / 1e6,
                (System.nanoTime() - t0) / 1e9, r.dry ? ", nothing left to try" : wanted.getAsBoolean() ? "" : ", stopped");
    }

    private void spread(RouteChain.Config c, boolean sure) {
        c.threads = Math.max(1, Math.min(THREADS, sure ? workers : workers / 2));
        patience = sure ? Math.max(EMPTY_NANOS, LONG_EMPTY_NANOS) : EMPTY_NANOS;
    }

    private boolean bathes(RouteChain chain) {
        return chain.look() < Double.POSITIVE_INFINITY && !(chain.dry() < CLEARLY_LONG);
    }

    private boolean late() {
        long from = leadsFrom;
        return from != 0L && System.nanoTime() >= from;
    }

    boolean farAway() {
        return farAway || late();
    }

    boolean leads() {
        long since = late() ? leadsFrom : leadsSince;
        if (!FIRST || since == 0L || workers > RESTS_BELOW || idles) {
            return false;
        }
        long took = System.nanoTime() - since;
        idles = took > IDLE_AFTER_NANOS && idled.getAsLong() > MOST_IDLE * took * Math.min(workers, THREADS);
        return !idles && took < FIRST_NANOS;
    }

    private boolean waited(long from, long nanos) {
        while (known.getAsInt() == 0 && wanted.getAsBoolean() && System.nanoTime() - from < nanos) {
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    private void lend(RouteChain chain, AtomicBoolean over) {
        try {
            while (!over.get() && wanted.getAsBoolean()) {
                List<InputRow> rows = best.get();
                if (rows != null && rows.size() < shortest) {
                    shortest = rows.size();
                    int[] keys = new int[rows.size()];
                    float[] yaws = new float[rows.size()];
                    build.played(rows, keys, yaws);
                    chain.shorten(keys, yaws);
                    lent++;
                }
                Thread.sleep(LEND_MILLIS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean enough() {
        int best = known.getAsInt();
        return !wanted.getAsBoolean() || best > 0 && best <= LONG_TICKS;
    }

    private boolean surely(double left) {
        return left >= (workers < SMALL_CREW ? SMALL_SURELY_LONG : SURELY_LONG) && left < Double.POSITIVE_INFINITY;
    }

    private boolean clearlyLong() {
        return clearlyLong(start, goal);
    }

    static boolean clearlyLong(FastPlayer start, RouteGoal goal) {
        return straight(start, goal) >= AT_ONCE;
    }

    static boolean looksLong(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, BooleanSupplier stopped) {
        if (straight(start, goal) < LOOKS_FROM) {
            return false;
        }
        RouteChain.Config c = new RouteChain.Config();
        c.plain = PLAIN;
        c.cancelled = stopped;
        double left = new RouteChain(world, timeline, start, goal, c).look();
        return left >= AT_ONCE && left < Double.POSITIVE_INFINITY;
    }

    private double straight() {
        return straight(start, goal);
    }

    private static double straight(FastPlayer start, RouteGoal goal) {
        AABB region = goal.region();
        double x = Math.max(0.0, Math.max(region.min.x - start.posX, start.posX - region.max.x));
        double z = Math.max(0.0, Math.max(region.min.z - start.posZ, start.posZ - region.max.z));
        return Far.of(x, z) / RUN;
    }
}

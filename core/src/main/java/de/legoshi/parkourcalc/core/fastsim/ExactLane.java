package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public final class ExactLane implements Runnable {

    public static final boolean ON = !"false".equals(System.getProperty("pkc.route.exact"));
    public static final boolean WORDS = !"false".equals(System.getProperty("pkc.route.exactWords"));

    public interface Door {
        boolean found(int[] keys, float[] yaws);
    }

    public static final class Config {
        public int threads = 1;
        public int alone = 1;
        public long nanos = Long.getLong("pkc.route.exactMs", 60_000L) * 1_000_000L;
        public long firstNanos = Long.getLong("pkc.route.exactFirstMs", 1_500L) * 1_000_000L;
        public long bytes = Math.min(250_000_000L, Runtime.getRuntime().maxMemory() / 8);
        public long hungerMostNanos = Long.getLong("pkc.route.exactHungerForMs", 12_000L) * 1_000_000L;
        public long hungerNanos = Long.getLong("pkc.route.exactHungerMs", 4_000L) * 1_000_000L;
        public int most = Integer.getInteger("pkc.route.exactMost", 120);
        public int longest = Integer.MAX_VALUE;
        public boolean anyHeight;
        public boolean climbs = true;
        public int tailFirst = 20;
        public int tailsOver = QUICK_TICKS;
        public String decides = System.getProperty("pkc.route.exactDecide", ExactDuel.WALK);
        public long tailNanos;
        public long wholeNanos;
        public int wholeThreads = 1;
        public long otherNanos = 1_500_000_000L;
        public long freeNanos;
        public long nearNanos;
        public int longFrom = Integer.getInteger("pkc.route.exactLongFrom", 100);
        public long thinNanos;
        public double[] thin = {0.04, 0.15, 0.4};
        public int thinLeast = QUICK_TICKS;
        public int nearMost = 110;
        public int[] freeWide = Arrays.stream(System.getProperty("pkc.route.exactWides", "40,18,30,70").split(",")).mapToInt(Integer::parseInt).toArray();
        public Supplier<List<List<InputRow>>> others = Collections::emptyList;
        public Supplier<List<List<InputRow>>> beside = Collections::emptyList;
        public BooleanSupplier stopped = () -> false;
        public BooleanSupplier searching = () -> false;
        public BooleanSupplier improving = () -> false;
        public BooleanSupplier quiet = () -> false;
        public BooleanSupplier ripe = () -> false;
        public BooleanSupplier calming = () -> false;
        public BooleanSupplier memoryFull = () -> false;
        public BooleanSupplier rests = () -> false;
        public Runnable changed = () -> { };
        public Door door;
        public boolean presses;
        public Predicate<List<InputRow>> landed = rows -> false;
        public ExactMemory memory = new ExactMemory();
    }

    private static final int NOTE_MOST = 8_000;
    private static final long HASTY_NANOS = 2_000_000L;
    private static final int HASTY_MOST = 50;
    private static final long POLL_MILLIS = 20L;
    private static final int GLANCE_MOST = 45;
    private static final int QUICK_TICKS = 30;
    private static final int STEP = 3;
    private static final int STEP_MOST = 24;
    private static final int REACH = 8;
    private static final int HUNGER_MOST = 60;
    private static final int TAIL_LEAST = 3;
    private static final int HANDED_MOST = 3;
    private static final int TAIL_STEP = 5;
    private static final int TAIL_LEAP = 20;
    private static final int OTHER_STEP = 10;
    private static final int FREE_BEFORE = 15;
    private static final long POLL_NEAR = 10L;
    private static final boolean FREE_ON = !"false".equals(System.getProperty("pkc.route.exactGoOn"));
    private static final boolean FREE_SHIFT = !"false".equals(System.getProperty("pkc.route.exactShift"));
    private static final double REST_NEAR = 0.3;
    private static final double EQUAL = 1.0e-4;
    private static final int FREE_LEAST = 5;
    private static final int SLACK_FROM = Integer.getInteger("pkc.route.exactSlackFrom", 1000000);
    private static final int FREE_BOLD = Integer.getInteger("pkc.route.exactBold", 8);
    private static final int THIN_BOLD = 4;
    private static final int THIN_MOST = 4;
    private static final int THIN_SHARE = 4;
    private static final int FREE_ROOM = 6;
    private static final int FREE_LAPS = 4;
    private static final boolean FREE_SLACK = !"false".equals(System.getProperty("pkc.route.exactSlack"));
    private static final int FREE_TWICE = Integer.getInteger("pkc.route.exactTwoLess", 2);
    private static final boolean FREE_FIRST = !"false".equals(System.getProperty("pkc.route.exactFreeFirst"));
    private static final int FREE_CROWD = 6;
    private static final int FREE_MANY = Integer.getInteger("pkc.route.exactMany", 4);
    private static final double WHOLE_SHARE = 0.9;
    private static final boolean FAR_PART = !"false".equals(System.getProperty("pkc.route.exactFarPart"));
    private static final int FAR_SHARE = Integer.getInteger("pkc.route.exactFar", 3);
    private static final long STILL_NANOS = Long.getLong("pkc.route.exactStillMs", 6_000L) * 1_000_000L;
    private static final long FAR_NANOS = Long.getLong("pkc.route.exactFarMs", 12_000L) * 1_000_000L;
    private static final int NEAR_EARLY = 2;
    private static final int NEAR_MOST = 5;
    private static final double NEAR_WIDE = 0.6;
    private static final double NEAR_TALL = 0.7;
    private static final double TAIL_QUICK = 1.0;
    private static final double QUICK_SECONDS = 0.25;
    private static final double SLOW_SECONDS = 4.0;
    private static final double LEAST_SECONDS = 3.0;
    private static final double PATIENCE = 10.0;
    private static final long BOX_BYTES = 400L;
    private static final double BESIDE = 0.3 + 1.0e-6;
    private static final double SAME_HEIGHT = ExactCase.GOAL_TOLERANCE;
    private static final int NONE = Integer.MAX_VALUE;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer start;
    private final AABB goal;
    private final Supplier<List<InputRow>> route;
    private final Config config;
    private final long began = System.nanoTime();
    private final StringBuffer log = new StringBuffer();
    private volatile ExactVerdict verdict = new ExactVerdict(ExactVerdict.State.ASKING, 0, 0, "", 0.0);
    private volatile boolean cancelled;
    private volatile boolean full;
    private int refused;
    private int ceiling = NONE;
    private int glanced = NONE;
    private int hopeless;
    private int cut = NONE;
    private int hunted = NONE;
    private int tried;
    private int step = STEP;
    private double lastSeconds;
    private double height;
    private int above = NONE;
    private volatile int asked;
    private boolean lookedUp;
    private volatile Way latest;
    private Way tailed;
    private int left;
    private int leap;
    private int reached;
    private int wall = NONE;
    private int askedFrom;
    private boolean tailsOver;
    private boolean wholeAgain;
    private int whole = NONE;
    private volatile boolean deciding;
    private volatile int none;
    private int tooWide = NONE;
    private int handedAt;
    private final Map<List<InputRow>, Integer> othersAsked = new IdentityHashMap<List<InputRow>, Integer>();
    private int handed;
    private long followed;
    private int freeLevel;
    private volatile int lapped;
    private int freeStart;
    private int freeLap;
    private int freeNext = -1;
    private int freeHit = -1;
    private final Deque<int[]> freeHot = new ArrayDeque<int[]>();
    private int freeTurn;
    private final Set<Integer> freeTwo = new HashSet<Integer>();
    private int neared = NONE;
    private volatile boolean closed;
    private final List<Walker> walkers = new ArrayList<Walker>();
    private final List<Thin> thins = new ArrayList<Thin>();
    private final Deque<double[]> thinOpen = new ArrayDeque<double[]>();
    private int thinned = NONE;
    private int thinLess = 1;
    private volatile int own;
    private final Queue<int[]> freeCut = new PriorityQueue<int[]>(Comparator.<int[]>comparingInt(cut -> cut[1]).thenComparingInt(cut -> cut[2]).thenComparingInt(cut -> cut[0]));
    private final ExactAsked freeAsked = new ExactAsked();
    private final ExactSlack freeSlack = new ExactSlack();
    private List<Integer> freePlan;
    private int freePlanned;
    private final Map<Double, Integer> cleared = new HashMap<Double, Integer>();

    public ExactLane(FastWorld world, FastWorld[] timeline, FastPlayer start, AABB goal, Supplier<List<InputRow>> route, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.start = start.copy();
        this.goal = widened(goal);
        this.route = route;
        this.config = config;
    }

    public ExactVerdict verdict() {
        return verdict;
    }

    public boolean near(int best) {
        int at = asked;
        return at > 0 && best - 1 - at <= STEP;
    }

    public boolean owesLap(int best) {
        return config.freeNanos > 0L && !cancelled && lapped != best;
    }

    public boolean deciding() {
        return deciding && !closed && !cancelled;
    }

    public boolean noneBelow(int best) {
        return none >= best - 1;
    }

    public void cancel() {
        cancelled = true;
    }

    public String note() {
        return verdict + (log.length() == 0 ? "" : " [" + log.toString().trim() + "]");
    }

    @Override
    public void run() {
        ExactVerdict.State end = ExactVerdict.State.SPENT;
        String why = "";
        try {
            why = notCovered();
            end = why.isEmpty() ? ask() : ExactVerdict.State.NOT_COVERED;
        } catch (CancellationException e) {
            why = "stopped";
        } catch (InterruptedException e) {
            why = "stopped";
            Thread.currentThread().interrupt();
        } catch (OutOfMemoryError e) {
            why = "out of memory";
        } catch (Throwable e) {
            end = ExactVerdict.State.NOT_COVERED;
            why = e instanceof IllegalStateException ? e.getMessage() : String.valueOf(e.getCause() == null ? e : e.getCause());
        }
        closed = true;
        for (Thin thin : thins) thin.end();
        for (Walker walker : walkers) walker.end();
        List<InputRow> rows = route.get();
        if (rows != null && steady(rows) && refused > 0 && !config.presses) config.memory.along(world, timeline, replay(rows), goal);
        say(end, end == ExactVerdict.State.SPENT && why.isEmpty() ? "time is over" : why);
    }

    private ExactVerdict.State ask() throws Exception {
        refused = config.memory.refused(world, timeline, start, goal);
        if (refused > 0) {
            note("%d known", refused);
            say(ExactVerdict.State.ASKING, "");
        }
        long turned = System.nanoTime();
        int hasty = 0;
        while (true) {
            check();
            long now = System.nanoTime();
            hasty = now - turned < HASTY_NANOS ? hasty + 1 : 0;
            turned = now;
            if (hasty > HASTY_MOST) Thread.sleep(1L);
            if (config.memoryFull.getAsBoolean() && !late()) {
                Thread.sleep(POLL_MILLIS);
                continue;
            }
            if (config.rests.getAsBoolean()) {
                Thread.sleep(POLL_MILLIS);
                continue;
            }
            int best = ticks();
            if (best > 0 && !steady(route.get())) throw new IllegalStateException("movement effects change on the way");
            if (best > 0 && refused >= best - 1) {
                boolean there = arrives(route.get());
                if (there && refused >= best) throw new IllegalStateException("a route of " + best + " ticks where " + refused + " were refused");
                if (there) {
                    if (elsewhere(best)) return ExactVerdict.State.SETTLED;
                    continue;
                }
                if (!config.searching.getAsBoolean()) throw new IllegalStateException("the route ends at another height");
            }
            if (best > 0 && decides(best)) continue;
            if (best > 0 && tails(best)) continue;
            int horizon = best <= 0 ? first() : best > config.longest || best > QUICK_TICKS && improving() ? 0 : next(best);
            if (horizon <= 0) {
                asked = 0;
                boolean done = best > 0 && refused >= highest(best);
                if (done && verdict.state != ExactVerdict.State.OPEN) say(ExactVerdict.State.OPEN, "");
                if (done && !config.searching.getAsBoolean()) return ExactVerdict.State.OPEN;
                if (!config.climbs && best > 0 && !config.searching.getAsBoolean()) return ExactVerdict.State.SPENT;
                Thread.sleep(POLL_MILLIS);
                continue;
            }
            if (late()) return ExactVerdict.State.SPENT;
            boolean glance = horizon == best - 1 && glances(best);
            if (glance) glanced = horizon;
            boolean last = horizon >= cut;
            asked = horizon;
            put(horizon, glance ? config.climbs ? config.firstNanos : config.nanos : last ? config.nanos : (long) (1.0e9 * Math.max(LEAST_SECONDS, PATIENCE * lastSeconds)), glance);
        }
    }

    private boolean decides(int best) throws Exception {
        if (config.wholeNanos <= 0L || best > config.longest || best >= whole || !config.ripe.getAsBoolean() && improving()) return false;
        whole = best;
        asked = best - 1;
        deciding = true;
        try {
            put(best - 1, config.wholeNanos, true);
        } finally {
            deciding = false;
        }
        return true;
    }

    private boolean late() {
        return System.nanoTime() - began > config.nanos && !config.searching.getAsBoolean();
    }

    private int highest(int best) {
        return Math.min(Math.min(best, ceiling) - 1, config.most);
    }

    private int first() {
        long hungry = System.nanoTime() - began - config.hungerNanos;
        if (config.door == null || Math.max(refused, hopeless) >= HUNGER_MOST || hungry < 0L || hungry > config.hungerMostNanos) return 0;
        if (ceiling == NONE) return climb(config.most + 1);
        tried = Math.max(tried, ceiling) + 1;
        return tried <= Math.min(ceiling + REACH, config.most) ? tried : 0;
    }

    private boolean glances(int best) {
        return best <= (config.climbs ? GLANCE_MOST : config.tailNanos > 0L ? config.tailsOver : config.most) && glanced > best - 1;
    }

    int next(int best) {
        if (config.climbs) return climb(best);
        return glances(best) && best - 1 > refused && (best - 1 < ceiling || best - 1 < hunted) ? best - 1 : 0;
    }

    private int climb(int best) {
        int top = highest(best);
        if (top <= refused) return config.door != null && best - 1 > ceiling && best - 1 < hunted && best <= config.most ? best - 1 : 0;
        if (top == best - 1 && glances(best)) return top;
        int limit = Math.min(top, cut - 1);
        if (limit <= refused) return top - refused <= STEP ? top : refused + 1;
        int from = Math.max(refused, hopeless);
        int most = cut == NONE || from >= cut ? step : Math.min(step, Math.max(1, (cut - from) / 2));
        return Math.min(limit, from + most);
    }

    private boolean tails(int best) throws Exception {
        if (config.climbs || config.door == null || config.tailNanos <= 0L || best <= config.tailsOver || improving()) return false;
        if (best == handedAt && handed >= HANDED_MOST) return false;
        Way way = way();
        if (way == null || way.ticks() != best) return true;
        if (way != tailed) follow(way);
        boolean windows = tailsOver || left > config.tailFirst || freeHit >= 0 || best >= config.longFrom && freeLevel == 0;
        if (windows && (freeHit < 0 && !freesFirst() && near(way) || frees(way))) return true;
        if ((reached > 0 || tailsOver) && others(way, tailsOver ? 2 : 1)) return true;
        if (tailsOver) {
            if (wholeAgain || way.clicks || best > config.longest || Math.max(refused, hopeless) >= best - 1) return false;
            wholeAgain = true;
            asked = best - 1;
            put(best - 1, config.nanos, true);
            return true;
        }
        int from = way.ticks() - left;
        if (from <= 0) {
            asked = best - 1;
            put(best - 1, config.tailNanos, true);
            if (refused < best - 1 && !tailsOver && ticks() == best) shorter();
            return true;
        }
        FastWorld[] later = timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(from, timeline.length - 1), timeline.length);
        FastWorld there = later == null ? world : later[0];
        FastPlayer at = way.states.get(from);
        asked = best - 1;
        askedFrom = from;
        if (config.memory.refused(there, later, at, goal) >= left - 1) {
            longer(best);
            return true;
        }
        long since = System.nanoTime();
        full = false;
        BooleanSupplier stop = new Halt(() -> over() || tooBig() || late() || !still(at, from, best) || System.nanoTime() - since > config.tailNanos);
        int answer = tail(way, there, later, from, left - 1, stop, since);
        double seconds = (System.nanoTime() - since) / 1.0e9;
        if (answer == ExactRun.Decide.FOUND) {
            handed = best == handedAt ? handed + 1 : 1;
            handedAt = best;
            return true;
        }
        if (!still(at, from, best)) return true;
        if (stop.getAsBoolean()) {
            shorter();
            return true;
        }
        leap = seconds < TAIL_QUICK ? TAIL_LEAP : TAIL_STEP;
        longer(best);
        return true;
    }

    private void longer(int best) {
        reached = left;
        if (left >= tooWide) {
            tooWide = NONE;
            wall = NONE;
        }
        int most = Math.min(best, config.longest);
        if (wall < NONE) {
            halfway();
            return;
        }
        if (left >= most) tailsOver = true;
        left = most - left - leap < TAIL_STEP ? most : left + leap;
    }

    private void shorter() {
        wall = left;
        tooWide = left;
        halfway();
    }

    private void halfway() {
        left = (reached + wall) / 2;
        if (left - reached < TAIL_LEAST || full) tailsOver = true;
    }

    private void follow(Way way) {
        int from = askedFrom;
        boolean same = tailed != null && from > 0 && from < way.ticks() - TAIL_LEAST && from < tailed.ticks() && same(way.states.get(from), tailed.states.get(from));
        if (tailed == null || tailed.ticks() != way.ticks()) othersAsked.clear();
        freeLevel = 0;
        lapped = 0;
        freeStart = freeNext >= 0 ? freeNext : freeStart + freeLap;
        freeNext = -1;
        freeLap = 0;
        freePlan = null;
        freeTwo.clear();
        freeCut.clear();
        if (config.freeNanos > 0L) freeAsked.follow(way.states, timeline == null ? 1 : timeline.length);
        tailed = way;
        followed = System.nanoTime();
        left = same ? way.ticks() - from : Math.min(config.tailFirst, way.ticks());
        leap = same ? TAIL_STEP : TAIL_LEAP;
        reached = 0;
        wall = tooWide;
        askedFrom = 0;
        tailsOver = way.clicks;
        wholeAgain = false;
    }

    private boolean still(FastPlayer at, int from, int best) {
        Way now = way();
        return now != null && now.ticks() == best && same(now.states.get(from), at);
    }

    private static boolean same(FastPlayer a, FastPlayer b) {
        return ExactMemory.state(a).equals(ExactMemory.state(b));
    }

    private boolean frees(Way way) throws Exception {
        int best = way.ticks();
        if (config.freeNanos <= 0L || way.clicks) return false;
        int crew = crew();
        if (thins(way, crew)) return true;
        int span = Math.max(1, best - FREE_LEAST);
        if (level(best, span) >= config.freeWide.length && freeCut.isEmpty()) return thinks(way);
        asked = best - 1;
        full = false;
        List<Free> open = Collections.synchronizedList(new ArrayList<Free>());
        int busy = 0;
        for (Thin thin : thins) busy += thin.walkers;
        for (Walker walker : walkers) if (walker.isAlive()) busy++;
        int hands = Math.max(1, crew - busy);
        long ranked = System.nanoTime();
        if (slack(best)) freeSlack.follow(way.states, timeline, world, hands, new Halt(() -> over() || tooBig() || late()));
        ranked = System.nanoTime() - ranked;
        if (ranked > POLL_MILLIS * 5_000_000L) note("ranked %.2fs", ranked / 1.0e9);
        AtomicBoolean done = new AtomicBoolean();
        long until = System.nanoTime() + (hands > 1 ? FREE_LAPS : 1) * ExactWindow.nanos(config.freeNanos, 0);
        List<Walker> now = new ArrayList<Walker>();
        for (int i = 0; i < hands; i++) {
            Walker walker = new Walker(() -> next(way, span, hands, crew, done, open, until), i > 0);
            now.add(walker);
            walker.start();
        }
        walkers.addAll(now);
        try {
            while (now.stream().allMatch(Thread::isAlive) && ticks() == best && !over()) now.get(0).join(POLL_NEAR);
        } finally {
            done.set(true);
        }
        if (!slack(best) || over()) for (Walker walker : now) walker.join();
        for (Walker walker : now) walker.join(POLL_NEAR);
        settle(span, hands);
        check();
        return true;
    }

    private void settle(int span, int hands) throws Exception {
        List<Free> ended = new ArrayList<Free>();
        for (Walker walker : walkers) {
            synchronized (walker.ended) {
                ended.addAll(walker.ended);
                walker.ended.clear();
            }
        }
        walkers.removeIf(walker -> !walker.isAlive() && walker.ended.isEmpty());
        for (Free free : ended) {
            if (free.failed instanceof Error) throw (Error) free.failed;
            if (free.failed != null) free.said = "failed " + free.failed;
            boolean found = !free.moves.isEmpty();
            boolean no = free.said.startsWith("no");
            boolean spent = free.said.equals(ExactWindow.CLOSE) || free.said.startsWith("cut") && free.seconds * 1.0e9 >= WHOLE_SHARE * free.nanos;
            boolean same = free.way == tailed;
            if (same && free.less == 1 && (no || spent)) freeAsked.answered(free.from, free.at, free.to, free.reach, free.wide, no ? ExactAsked.DONE : free.round + 1);
            if (same && free.less == 1 && free.said.startsWith("cut") && free.round + 1 < ExactWindow.ROUNDS) freeCut.add(new int[] {free.at, free.round + 1, free.wide});
            note("free %d to %d %s%s%s%s%s %.2fs", free.at, free.to, free.shifted ? "moved " : "", free.round > 0 ? "again " : "", free.less > 1 ? free.less + " less " : "", free.said, found && !free.taken ? " but not taken" : "", free.seconds);
            if (!found && !free.broken() && !free.lost) freeSlack.missed(free.at, free.to);
            if (!free.taken) continue;
            int at = Math.max(0, free.at - free.from + free.rest.start());
            freeNext = Math.max(0, at - free.wide);
            for (Free other : ended) if (other.broken() && other.at < freeNext && other.at > at - span / 2) freeNext = other.at;
            freeHit = at;
            int ticks = free.rest.start() + free.moves.size();
            hot(ticks, at, free.wide, free.less, hands);
            handed = ticks + free.less == handedAt ? handed + 1 : 1;
            handedAt = ticks + free.less;
        }
    }

    private final class Walker extends Thread {

        private final Supplier<Free> next;
        private final boolean aside;
        private final List<Free> ended = new ArrayList<Free>();

        private Walker(Supplier<Free> next, boolean aside) {
            super("route-exact-free");
            this.next = next;
            this.aside = aside;
            setDaemon(true);
            setPriority(Thread.currentThread().getPriority());
        }

        private void end() {
            try {
                join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void run() {
            for (Free free = next.get(); free != null; free = next.get()) {
                free.aside = aside;
                free.run();
                synchronized (ended) {
                    ended.add(free);
                }
                if (aside && smooths()) return;
            }
        }
    }

    private boolean thins(Way way, int crew) throws Exception {
        int best = way.ticks();
        for (Thin last : new ArrayList<Thin>(thins)) {
            if (last.isAlive()) continue;
            thins.remove(last);
            if (last.failed instanceof Error) throw (Error) last.failed;
            int ticks = (last.rest == null ? last.from : last.rest.start()) + last.moves.size();
            boolean found = !last.moves.isEmpty();
            boolean taken = found && (last.rest == null ? ticks < ticks() && open(last.moves, last.from, last.way) : last.rest.hand(last.moves));
            if (last.spot != null) {
                freeSlack.answered(last.spot, found, last.failed != null || last.seconds * 1.0e9 >= WHOLE_SHARE * FAR_NANOS || !last.said.startsWith("cut") || last.said.equals(ExactWindow.CLOSE));
                note("open %d to %d %d less %s%s %.2fs", last.at, last.to, last.less, last.failed != null ? "failed " + last.failed : last.said, found && !taken ? " but not taken" : "", last.seconds);
                if (taken) return true;
                continue;
            }
            note("beside %d by %.2f %s%s %.2fs", last.way.ticks() - last.less, last.wide, last.failed != null ? "failed " + last.failed : last.said, found && !taken ? " but not taken" : "", last.seconds);
            if (!found && last.waited && last.way.ticks() == best) thinOpen.addFirst(new double[] {last.wide, last.less});
            if (!taken) continue;
            thinLess = Math.min(THIN_BOLD, 2 * last.less);
            return true;
        }
        if (config.thinNanos <= 0L || best <= config.thinLeast) return false;
        int most = Math.min(THIN_MOST, Math.max(1, crew / THIN_SHARE));
        if (best < thinned) {
            thinOpen.clear();
            int bold = thinLess > 1 ? thinLess : most > 1 ? 2 : 1;
            thinLess = 1;
            if (bold > 1 && best > config.thinLeast + bold) thinOpen.add(new double[] {config.thin[0], bold});
            for (double wide : config.thin) thinOpen.add(new double[] {wide, 1});
        }
        thinned = best;
        boolean still = System.nanoTime() - followed > STILL_NANOS;
        int fars = FAR_SHARE > 0 && still && slack(best) && !late() && !tooBig() ? crew / FAR_SHARE : 0;
        if (fars > 0) freeSlack.follow(way.states, timeline, world, crew, new Halt(() -> over() || tooBig() || late()));
        int running = 0;
        for (Thin thin : thins) if (thin.spot != null) running++;
        for (; running < fars; running++) {
            ExactSlack.Spot spot = freeSlack.take();
            if (spot == null) break;
            begin(new Thin(way, crew, spot));
        }
        crew -= running;
        int whole = 0;
        for (Thin thin : thins) if (thin.spot == null) whole++;
        boolean turn = (freeLevel > 0 || still && crew >= 2 * THIN_SHARE || config.freeWide.length == 0) && !smooths();
        for (; turn && whole < most && !thinOpen.isEmpty(); whole++) {
            double[] next = thinOpen.poll();
            begin(new Thin(way, crew, next[0], (int) next[1], Math.max(1, crew / 2 / most)));
        }
        return false;
    }



    private void begin(Thin thin) {
        thin.setDaemon(true);
        thin.setPriority(Thread.currentThread().getPriority());
        thins.add(thin);
        thin.start();
    }

    private boolean thinks(Way way) throws Exception {
        if (thins.isEmpty()) {
            if (thinOpen.isEmpty()) return false;
            Thread.sleep(POLL_MILLIS);
            check();
            return true;
        }
        asked = way.ticks() - 1;
        thins.get(0).join(POLL_MILLIS);
        check();
        return true;
    }

    private final class Thin extends Thread {

        private final Way way;
        private final int crowd;
        private final double wide;
        private final int less;
        private final int walkers;
        private final ExactSlack.Spot spot;
        private volatile Rest rest;
        private final int at;
        private final int to;
        private int from;
        private volatile boolean ended;
        private volatile boolean waited;
        private List<ExactLand.Move> moves = Collections.emptyList();
        private String said = "cut";
        private double seconds;
        private Throwable failed;

        private Thin(Way way, int crowd, double wide, int less, int walkers) {
            super("route-exact-beside");
            this.walkers = walkers;
            this.wide = wide;
            this.less = less;
            this.way = way;
            this.crowd = crowd;
            spot = null;
            at = 0;
            to = way.ticks();
            from = 0;
            rest = null;
        }

        private Thin(Way way, int crowd, ExactSlack.Spot spot) {
            super("route-exact-open");
            this.way = way;
            this.crowd = crowd;
            this.spot = spot;
            walkers = 1;
            wide = 0.0;
            at = spot.from;
            to = ExactWindow.end(way.states, at, spot.wide);
            from = Math.max(0, at - FREE_BEFORE);
            less = Math.max(1, Math.min(spot.less, (to - at) / FREE_ROOM));
            rest = new Rest(way, from);
        }

        @Override
        public void run() {
            long since = System.nanoTime();
            int best = way.ticks();
            try {
                if (look(best) && from < at) {
                    from = at;
                    rest = new Rest(way, from);
                    look(best);
                }
            } catch (CancellationException e) {
                said = "cut in the setup";
            } catch (Throwable e) {
                failed = e;
            }
            seconds = (System.nanoTime() - since) / 1.0e9;
        }

        private boolean look(int best) throws Exception {
            BooleanSupplier stop = new Halt(() -> ended || over() || tooBig() || late() || (spot != null && FREE_ON ? rest.lost() : ticks() <= best - less) || waits());
            FastWorld[] later = later(from);
            ExactWindow window = new ExactWindow(later, later == null ? world : later[0], way.states.subList(from, best + 1), target(), stop);
            window.thin = wide;
            if (spot != null) window.round = 1;
            if (spot != null) window.near = FAR_PART;
            window.walkers = walkers;
            window.decides = config.decides;
            window.watch = new Load(crowd);
            if (FREE_ON && spot != null) window.renew(rest);
            window.ask(at - from, to - from, less, spot != null ? FAR_NANOS : less > 1 && crowd < 2 * THIN_SHARE ? config.thinNanos / 2L : config.thinNanos);
            moves = window.moves;
            said = window.said;
            return window.tight && moves.isEmpty();
        }

        private boolean waits() {
            if (smooths()) waited = true;
            return waited;
        }

        private void end() {
            ended = true;
            try {
                join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private int level(int best, int span) {
        if (freeLap >= span) {
            freeLevel++;
            freeLap = 0;
            freeHit = -1;
        }
        if (freeLevel > 0) lapped = best;
        while (freeLevel < config.freeWide.length && config.freeWide[freeLevel] >= best) freeLevel++;
        return freeLevel;
    }

    private void hot(int ticks, int at, int wide, int less, int hands) {
        freeHot.clear();
        int bold = Math.min(FREE_BOLD, 2 * less);
        freeHot.add(new int[] {ticks, at, wide, bold});
        if (less > 1 && less < bold) freeHot.add(new int[] {ticks, at, wide, less});
        if (hands < FREE_MANY) return;
        freeHot.add(new int[] {ticks, at - wide / 3, wide, 2});
        freeHot.add(new int[] {ticks, at + wide / 3, wide, 2});
    }

    private boolean slack(int best) {
        return FREE_SLACK && best >= Math.min(SLACK_FROM, config.longFrom);
    }

    private void plan(Way way, int span, int wide) {
        freePlan = new ArrayList<Integer>();
        Map<Integer, Double> worth = new HashMap<Integer, Double>();
        for (int at = 0; at < span; at += Math.max(1, wide * 2 / 3)) {
            freePlan.add(at);
            worth.put(at, freeSlack.worth(at, ExactWindow.end(way.states, at, wide)));
        }
        freePlan.sort(Comparator.<Integer>comparingDouble(at -> -worth.get(at)));
        freePlanned = freePlan.size();
    }

    private Free next(Way way, int span, int hands, int crew, AtomicBoolean done, List<Free> open, long until) {
        synchronized (open) {
            if (done.get() || over() || ticks() != way.ticks() || !open.isEmpty() && System.nanoTime() > until) return null;
            Free free = null;
            while (free == null) {
                int level = level(way.ticks(), span);
                if (level >= config.freeWide.length) {
                    int[] cut = freeCut.poll();
                    if (cut == null) return null;
                    free = new Free(way, cut[0], cut[2], cut[1], 1, crew, done);
                    break;
                }
                int wide = config.freeWide[level];
                int[] hot = freeHot.poll();
                if (hot != null) {
                    if (hot[0] == way.ticks() && hot[1] >= 0 && hot[1] < span && (hot[3] != 2 || freeTwo.add(hot[1]))) free = new Free(way, hot[1], hot[2], 0, hot[3], crew, done);
                    if (free != null && twice(open, free)) free = null;
                    continue;
                }
                boolean sorted = slack(way.ticks());
                if (sorted && freePlan == null) plan(way, span, wide);
                if (sorted && freePlan.isEmpty()) {
                    freePlan = null;
                    freeLap = span;
                    continue;
                }
                int at = sorted ? freePlan.get(0) : (freeStart + freeLap) % span;
                int round = freeAsked.answer(at, wide);
                if (FREE_TWICE > 0 && hands >= (sorted ? FREE_CROWD : FREE_MANY) && level == 0 && round == ExactAsked.NEW && !freeTwo.contains(at) && (sorted ? freePlan.size() > freePlanned / FREE_TWICE : freeTurn++ % FREE_TWICE == 0)) {
                    freeTwo.add(at);
                    free = new Free(way, at, wide, round, 2, crew, done);
                    break;
                }
                if (sorted) freePlan.remove(0);
                else freeLap += Math.min(span - at, freeAsked.next(at, wide) - at);
                if (round == ExactAsked.NEW) free = new Free(way, at, wide, round, 1, crew, done);
                else if (round < ExactWindow.ROUNDS) freeCut.add(new int[] {at, round, wide});
            }
            open.add(free);
            return free;
        }
    }

    private static boolean twice(List<Free> open, Free next) {
        for (Free free : open) if (free.way == next.way && free.at == next.at && free.to == next.to && free.less == next.less && free.round == next.round) return true;
        return false;
    }

    private boolean freesFirst() {
        return FREE_FIRST && config.freeNanos > 0L && freeLevel == 0;
    }

    private boolean near(Way way) throws Exception {
        int best = way.ticks();
        if (config.nearNanos <= 0L || way.clicks || best >= neared || best > config.nearMost) return false;
        neared = best;
        asked = best - 1;
        full = false;
        long since = System.nanoTime();
        BooleanSupplier stop = new Halt(() -> over() || tooBig() || late() || ticks() != best || System.nanoTime() - since > config.nearNanos);
        List<List<FastPlayer>> routes = new ArrayList<List<FastPlayer>>();
        routes.add(way.states);
        for (List<InputRow> rows : config.beside.get()) {
            if (rows == way.rows || rows.size() > best + NEAR_EARLY || routes.size() >= NEAR_MOST) continue;
            Way other = new Way(rows);
            if (!other.clicks) routes.add(other.states);
        }
        ExactCase problem;
        try {
            problem = new ExactCase(timeline, world, start, target(), best - 1, true, null, stop, () -> 0);
        } catch (CancellationException e) {
            check();
            note("near %d %s in the setup", best - 1, full ? "too big" : "cut");
            return true;
        }
        ExactDuel end = new ExactDuel(problem, stop, config.nearNanos, ExactDuel.WALK);
        ExactLearn.Order along = ExactLandNear.along(routes, best - 1);
        end.walk.orders = worker -> along;
        ExactRun run = run(problem, stop, end);
        run.ahead.add(new ExactLandNear(routes, best - 1, NEAR_EARLY, NEAR_WIDE, NEAR_TALL));
        ExactReport report = answer(run, config.nearNanos - (System.nanoTime() - since));
        boolean found = !end.found().isEmpty();
        String said = found ? "found" : report.refused >= best - 1 ? "no" : stop.getAsBoolean() ? "cut" : "open";
        note("near %d %s%s %.2fs", best - 1, said, found && !open(end.found(), 0, way) ? " but not taken" : "", (System.nanoTime() - since) / 1.0e9);
        return true;
    }

    private boolean improving() {
        int best = ticks();
        return best != own && best < config.longFrom && config.improving.getAsBoolean();
    }

    private boolean smooths() {
        return config.calming.getAsBoolean() && ticks() < config.longFrom;
    }

    private int crew() {
        if (deciding) return config.wholeThreads;
        if (smooths() || ticks() <= 0 && config.searching.getAsBoolean()) return 1;
        return config.searching.getAsBoolean() && !config.quiet.getAsBoolean() && ticks() != own && ticks() < config.longFrom ? config.threads : Math.max(config.threads, config.alone);
    }

    private final class Rest implements ExactWindow.Rest {

        private final Way way;
        private final int from;
        private int landing;
        private List<InputRow> seen;
        private Way live;
        private Way used;
        private int liveSooner;
        private int sooner;
        private boolean lost;

        private Rest(Way way, int from) {
            this.way = way;
            this.from = from;
            live = way;
            used = way;
            seen = way.rows;
        }

        private synchronized boolean lost() {
            List<InputRow> rows = route.get();
            if (lost || rows == null || rows == seen) return lost;
            seen = rows;
            if (rows.size() >= live.ticks()) return false;
            Way now = landing > 0 ? new Way(rows) : null;
            int by = now == null || now.clicks ? -1 : sooner(now);
            if (by < 0) {
                lost = true;
            } else {
                live = now;
                liveSooner = by;
            }
            return lost;
        }

        private int sooner(Way now) {
            int gained = way.ticks() - now.ticks();
            int by = landing == way.ticks() ? gained : nearest(now, landing, gained);
            if (by <= 0) return by;
            return by <= from && FREE_SHIFT && nearest(now, from, gained) == by ? by : -1;
        }

        private int nearest(Way now, int tick, int gained) {
            FastPlayer q = way.states.get(tick);
            int best = -1;
            double least = Double.MAX_VALUE;
            for (int by = 0; by <= Math.min(gained, tick); by++) {
                if (tick - by >= now.states.size()) continue;
                FastPlayer p = now.states.get(tick - by);
                double away = Math.abs(p.posX - q.posX) + Math.abs(p.posY - q.posY) + Math.abs(p.posZ - q.posZ);
                if (away >= least) continue;
                least = away;
                best = beside(p, q) ? by : -1;
            }
            return best;
        }

        @Override
        public synchronized boolean moved() {
            return lost() || live != used;
        }

        @Override
        public synchronized boolean passed(int less) {
            return !lost() && live != used && live.ticks() <= used.ticks() - less;
        }

        @Override
        public synchronized List<FastPlayer> follow(int joint) {
            landing = joint > 0 ? from + joint : way.ticks();
            if (lost()) return null;
            used = live;
            sooner = liveSooner;
            if (sooner > 0 || landing == way.ticks()) return used.states.subList(from - sooner, used.states.size());
            List<FastPlayer> out = new ArrayList<FastPlayer>(way.states.subList(from, landing));
            out.addAll(used.states.subList(landing, used.states.size()));
            return out;
        }

        @Override
        public synchronized FastWorld[] timeline() {
            return later(from - sooner);
        }

        @Override
        public synchronized int[] keys() {
            int[] out = Arrays.copyOfRange(used.keys, start(), used.keys.length);
            if (sooner == 0) System.arraycopy(way.keys, from, out, 0, landing - from);
            return out;
        }

        @Override
        public synchronized float[] yaws() {
            float[] out = Arrays.copyOfRange(used.yaws, start(), used.yaws.length);
            if (sooner == 0) System.arraycopy(way.yaws, from, out, 0, landing - from);
            return out;
        }

        private synchronized int start() {
            return from - sooner;
        }

        private synchronized boolean hand(List<ExactLand.Move> moves) {
            return start() + moves.size() < ticks() && open(moves, start(), sooner > 0 ? used : way);
        }
    }

    private FastWorld[] later(int from) {
        return timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(from, timeline.length - 1), timeline.length);
    }

    private static boolean beside(FastPlayer a, FastPlayer b) {
        return a.onGround == b.onGround && Math.abs(a.posY - b.posY) <= SAME_HEIGHT && Math.abs(a.posX - b.posX) <= REST_NEAR && Math.abs(a.posZ - b.posZ) <= REST_NEAR;
    }

    private final class Free implements Runnable {

        private final Way way;
        private final int at;
        private final int to;
        private int from;
        private final int round;
        private final int wide;
        private final int less;
        private final int crowd;
        private final AtomicBoolean done;
        private List<ExactLand.Move> moves = Collections.emptyList();
        private String said = "cut";
        private double seconds;
        private long nanos;
        private int reach;
        private Throwable failed;
        private boolean aside;
        private boolean taken;
        private boolean lost;
        private boolean shifted;
        private volatile Rest rest;

        private Free(Way way, int at, int wide, int round, int less, int crowd, AtomicBoolean done) {
            this.way = way;
            this.crowd = crowd;
            this.round = round;
            this.wide = wide;
            this.at = at;
            this.done = done;
            to = ExactWindow.end(way.states, at, wide);
            from = Math.max(0, at - FREE_BEFORE);
            this.less = Math.max(1, Math.min(less, (to - at) / FREE_ROOM));
            rest = new Rest(way, from);
        }

        @Override
        public void run() {
            long since = System.nanoTime();
            try {
                ask(since);
            } catch (CancellationException e) {
                said = "cut in the setup";
            } catch (Throwable e) {
                failed = e;
                done.set(true);
            }
            seconds = (System.nanoTime() - since) / 1.0e9;
        }

        private boolean broken() {
            return moves.isEmpty() && said.startsWith("cut") && !said.equals(ExactWindow.CLOSE) && seconds * 1.0e9 < WHOLE_SHARE * nanos;
        }

        private void ask(long since) throws Exception {
            int best = way.ticks();
            nanos = ExactWindow.nanos(config.freeNanos, round, ExactWindow.tube(wide) && ExactWindow.climbs(way.states, at, to));
            if (!look(best, nanos - (System.nanoTime() - since)) || from == at) return;
            from = at;
            rest = new Rest(way, from);
            look(best, nanos);
            if (said.startsWith("no")) said = ExactWindow.CLOSE;
        }

        private boolean look(int best, long nanos) throws Exception {
            BooleanSupplier stop = new Halt(() -> over() || tooBig() || late() || rest.lost() || aside && smooths());
            FastWorld[] later = later(from);
            FastWorld there = later == null ? world : later[0];
            ExactWindow window = new ExactWindow(later, there, way.states.subList(from, best + 1), target(), stop);
            window.round = round;
            window.tube = ExactWindow.tube(wide);
            window.decides = config.decides;
            window.watch = new Load(crowd);
            if (FREE_ON) window.renew(rest);
            window.ask(at - from, to - from, less, nanos);
            moves = window.moves;
            said = window.said;
            reach = from + window.reach;
            lost = rest.lost();
            shifted = rest.start() < from;
            taken = !moves.isEmpty() && rest.hand(moves);
            return window.tight && moves.isEmpty() && !lost;
        }
    }

    private boolean others(Way live, int most) throws Exception {
        int best = live.ticks();
        for (List<InputRow> rows : config.others.get()) {
            int times = othersAsked.getOrDefault(rows, 0);
            if (rows == live.rows || rows.size() != best || times >= most) continue;
            othersAsked.put(rows, times + 1);
            int last = config.tailFirst + times * OTHER_STEP;
            int from = best - last;
            if (from <= 0) continue;
            Way way = new Way(rows);
            FastPlayer at = way.states.get(from);
            if (way.clicks || same(at, live.states.get(from))) continue;
            FastWorld[] later = timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(from, timeline.length - 1), timeline.length);
            FastWorld there = later == null ? world : later[0];
            if (config.memory.refused(there, later, at, goal) >= last - 1) continue;
            asked = best - 1;
            full = false;
            long since = System.nanoTime();
            BooleanSupplier stop = new Halt(() -> over() || tooBig() || late() || ticks() != best || System.nanoTime() - since > config.otherNanos);
            note("another");
            if (tail(way, there, later, from, last - 1, stop, since) == ExactRun.Decide.FOUND) {
                tailed = way;
                askedFrom = from;
                handed = best == handedAt ? handed + 1 : 1;
                handedAt = best;
            }
            return true;
        }
        return false;
    }

    private int tail(Way way, FastWorld there, FastWorld[] later, int from, int horizon, BooleanSupplier stop, long since) throws Exception {
        FastPlayer at = way.states.get(from);
        ExactCase problem;
        try {
            problem = new ExactCase(later, there, at, target(), horizon, true, null, stop, () -> 0);
        } catch (CancellationException e) {
            check();
            note("last %d %s in the setup", horizon + 1, full ? "too big" : "cut");
            return ExactRun.Decide.UNKNOWN;
        }
        boolean known = !problem.leavesWorld && covers(problem.region);
        ExactDuel end = new ExactDuel(problem, stop, config.tailNanos, config.decides);
        ExactReport report = answer(run(problem, stop, end), config.tailNanos - (System.nanoTime() - since));
        double seconds = (System.nanoTime() - since) / 1.0e9;
        if (!end.found().isEmpty()) {
            boolean taken = open(end.found(), from, way);
            note("last %d in %d%s %.2fs", horizon + 1, end.found().size(), taken ? "" : " but not taken", seconds);
            return taken ? ExactRun.Decide.FOUND : ExactRun.Decide.UNKNOWN;
        }
        boolean no = report.refused >= horizon;
        if (no && known) config.memory.refuse(there, later, at, goal, horizon, problem.region);
        note("last %d %s%s %.2fs %d", horizon + 1, known ? "" : "beyond the known blocks ", no ? "no" : stop.getAsBoolean() ? "cut" : "open", seconds, report.nodes);
        return no ? ExactRun.Decide.REFUSED : ExactRun.Decide.UNKNOWN;
    }

    private ExactReport answer(ExactRun run, long nanos) throws Exception {
        try {
            return run.run(Math.max(1L, nanos));
        } catch (CancellationException e) {
            throw e;
        } catch (RuntimeException e) {
            note("failed %s", e);
            return new ExactReport();
        }
    }

    private ExactRun run(ExactCase problem, BooleanSupplier stop, ExactDuel end) {
        ExactRun run = new ExactRun(problem);
        run.threads = crew();
        run.stopped = stop;
        run.watch = new Load(1);
        run.decide = end;
        run.passes = run.passes.stream().filter(pass -> !pass.paired).collect(Collectors.toList());
        return run;
    }

    private void put(int horizon, long nanos, boolean glance) throws Exception {
        long since = System.nanoTime();
        full = false;
        BooleanSupplier stop = new Halt(() -> over() || tooBig() || late() || overtaken(horizon) || System.nanoTime() - since > nanos);
        ExactCase problem;
        try {
            problem = new ExactCase(timeline, world, start, target(), horizon, true, modes(target(), horizon), stop, () -> config.climbs ? above(stop) : 0);
        } catch (CancellationException e) {
            note("%d %s in the setup %.2fs", horizon, full ? "too big" : "cut", (System.nanoTime() - since) / 1.0e9);
            if (!glance || full) unfinished(horizon);
            return;
        }
        boolean known = !problem.leavesWorld && covers(problem.region);
        if (!known && config.climbs) {
            unknown(horizon);
            note("%d leaves the known blocks %s", horizon, problem.leavesWorld ? problem.beyond : new ExactWorlds(timeline, world, horizon).unseen(problem.region));
            return;
        }
        hopeless = Math.max(hopeless, Math.min(horizon, problem.least()) - 1);
        ExactDuel end = config.door == null || problem.modes != null ? null : new ExactDuel(problem, stop, nanos, config.decides);
        ExactRun run = run(problem, stop, end);
        long left = nanos - (System.nanoTime() - since);
        ExactReport report = run.run(Math.max(1L, left));
        double seconds = (System.nanoTime() - since) / 1.0e9;
        if (end != null && !end.found().isEmpty()) {
            note("%d found%s %.2fs %d", horizon, open(end.found(), 0, null) ? "" : " but not taken", seconds, report.nodes);
            if (overtaken(horizon)) return;
        }
        if (report.refused >= horizon && !known) {
            tailsOver = true;
            hopeless = Math.max(hopeless, horizon);
            none = Math.max(none, horizon);
            note("%d no in the known blocks %.2fs %d", horizon, seconds, report.nodes);
            return;
        }
        if (report.refused >= horizon) {
            refuse(horizon, problem.region);
            lastSeconds = seconds;
            step = seconds < QUICK_SECONDS ? Math.min(STEP_MOST, 2 * step) : seconds > SLOW_SECONDS ? 1 : STEP;
            if (cut <= horizon) cut = NONE;
            note("%d no %.2fs %d", horizon, seconds, report.nodes);
            say(ExactVerdict.State.ASKING, "");
            return;
        }
        if (known && report.open != null && report.certain()) refuse(report.open.ticks() - 1, problem.region);
        boolean stopped = report.stopped || stop.getAsBoolean();
        String state = !known ? "beyond the known blocks" : full ? "too big" : stopped ? "cut" : report.open == null ? "not covered" : "open";
        note("%d %s%s %.2fs %d", horizon, state, report.open == null ? "" : " at " + report.open.ticks(), seconds, report.nodes);
        say(ExactVerdict.State.ASKING, "");
        if (glance && stopped) return;
        if (stopped) {
            unfinished(horizon);
            return;
        }
        ceiling = Math.min(ceiling, horizon);
        hunted = Math.min(hunted, horizon);
    }

    String covered() {
        return notCovered();
    }

    int least(int horizon) {
        try {
            return new ExactCase(timeline, world, start, target(), horizon, true, null, config.stopped, () -> 0).least();
        } catch (CancellationException e) {
            return 0;
        }
    }

    int refusedUpTo(int horizon, BooleanSupplier over, long nanos) throws Exception {
        long since = System.nanoTime();
        BooleanSupplier stop = new Halt(() -> over() || over.getAsBoolean() || System.nanoTime() - since > nanos);
        ExactCase problem;
        try {
            problem = new ExactCase(timeline, world, start, target(), horizon, true, null, stop, () -> 0);
        } catch (CancellationException e) {
            note("%d cut in the setup %.2fs", horizon, (System.nanoTime() - since) / 1.0e9);
            return 0;
        }
        ExactDuel end = config.door == null ? null : new ExactDuel(problem, stop, nanos, config.decides);
        ExactReport report = run(problem, stop, end).run(Math.max(1L, nanos - (System.nanoTime() - since)));
        boolean found = end != null && !end.found().isEmpty() && open(end.found(), 0, null);
        int up = report.refused >= horizon ? horizon : report.open == null || report.unsupported || report.leftRegion ? 0 : report.open.ticks() - 1;
        note("%d %s %d %.2fs", horizon, found ? "found" : up >= horizon ? "no" : stop.getAsBoolean() ? "cut" : "open", up, (System.nanoTime() - since) / 1.0e9);
        return up;
    }

    String log() {
        return log.toString().trim();
    }

    private int above(BooleanSupplier stop) {
        if (!lookedUp) above = ExactCase.above(ExactWorlds.distinct(timeline, world, null, config.most + 1), start, target(), config.most, stop);
        lookedUp = true;
        return above;
    }

    private ProofSearch.Goal target() {
        return new ProofSearch.Goal(goal.min.x, goal.max.x, goal.min.z, goal.max.z, height, ExactCase.GOAL_TOLERANCE);
    }

    private boolean open(List<ExactLand.Move> moves, int from, Way before) {
        int[] keys = new int[from + moves.size()];
        float[] yaws = new float[keys.length];
        for (int t = 0; t < keys.length; t++) {
            keys[t] = t < from ? before.keys[t] : moves.get(t - from).keys;
            yaws[t] = t < from ? before.yaws[t] : moves.get(t - from).yaw;
        }
        boolean taken = config.door.found(keys, yaws);
        if (taken) own = keys.length;
        return taken;
    }

    private boolean tooBig() {
        if (!full && config.memoryFull.getAsBoolean()) full = true;
        return full;
    }

    private void unknown(int horizon) {
        ceiling = Math.min(ceiling, horizon);
        hunted = 0;
        tried = config.most;
        step = Math.max(1, step / 2);
    }

    private void unfinished(int horizon) {
        if (overtaken(horizon)) return;
        if (full || horizon >= cut) {
            ceiling = Math.min(ceiling, horizon);
        } else {
            cut = horizon;
            step = Math.max(1, step / 2);
        }
    }

    private void refuse(int ticks, double[] region) {
        if (ticks <= refused) return;
        refused = ticks;
        none = Math.max(none, ticks);
        config.memory.refuse(world, timeline, start, goal, ticks, region);
    }

    private boolean overtaken(int horizon) {
        int best = ticks();
        return best > 0 && best <= horizon;
    }

    private int ticks() {
        List<InputRow> rows = route.get();
        return rows == null ? 0 : rows.size();
    }

    private boolean steady(List<InputRow> rows) {
        for (InputRow row : rows) {
            if (row.getSpeedAmplifier() != start.speed || row.getSlownessAmplifier() != start.slowness || row.getJumpBoostAmplifier() != start.jumpBoost) return false;
        }
        return true;
    }

    private Way way() {
        List<InputRow> rows = route.get();
        Way last = latest;
        if (rows == null || last != null && last.rows == rows) return rows == null ? null : last;
        Way now = new Way(rows);
        latest = now;
        return now;
    }

    List<FastPlayer> replay(List<InputRow> rows) {
        return new Way(rows).states;
    }

    private final class Way {

        private final List<InputRow> rows;
        private final List<FastPlayer> states = new ArrayList<FastPlayer>();
        private final int[] keys;
        private final float[] yaws;
        private final boolean clicks;

        Way(List<InputRow> rows) {
            this.rows = rows;
            keys = new int[rows.size()];
            yaws = new float[keys.length];
            states.add(start.copy());
            Movement189 model = new Movement189(world);
            FastSimulator sim = new FastSimulator(model);
            sim.restoreCheckpoint(new FastSimulator.State(start));
            boolean any = false;
            for (int i = 0; i < keys.length; i++) {
                InputRow row = rows.get(i);
                if (timeline != null) model.world(timeline[Math.min(i, timeline.length - 1)]);
                sim.applyInput(row);
                keys[i] = sim.keys();
                yaws[i] = sim.player().yaw;
                any |= row.isKeyActive(InputRow.Key.LEFT_CLICK) || row.isKeyActive(InputRow.Key.RIGHT_CLICK);
                sim.tick();
                states.add(sim.player().copy());
            }
            clicks = any;
        }

        int ticks() {
            return keys.length;
        }
    }

    private ExactWorldsModes modes(ProofSearch.Goal to, int horizon) {
        if (!config.presses) return null;
        return ExactWorldsPresses.modes(timeline, world, start, to, horizon, true);
    }

    boolean arrives(List<InputRow> rows) {
        if (config.landed.test(rows)) return true;
        List<FastPlayer> way = replay(rows);
        FastPlayer p = way.get(way.size() - 1);
        return p.onGround && Math.abs(p.posY - height) <= SAME_HEIGHT && p.posX >= goal.min.x && p.posX <= goal.max.x && p.posZ >= goal.min.z && p.posZ <= goal.max.z;
    }

    private boolean over() {
        return closed || cancelled || config.stopped.getAsBoolean();
    }

    private void check() {
        if (over()) throw new CancellationException();
    }

    static final class Halt implements BooleanSupplier {

        private final BooleanSupplier reason;
        private volatile boolean halted;

        Halt(BooleanSupplier reason) {
            this.reason = reason;
        }

        @Override
        public boolean getAsBoolean() {
            if (!halted && reason.getAsBoolean()) halted = true;
            return halted;
        }
    }

    private final class Load implements ProofSearch.Watch {

        private final Map<ExactSetShape, Long> pairs = new IdentityHashMap<ExactSetShape, Long>();
        private final long most;
        private long bytes;

        private Load(int crowd) {
            most = config.bytes / Math.max(1, crowd);
        }

        private long bytes(ProofSet set) {
            if (set instanceof ProofBox) return BOX_BYTES;
            int plain = set.shape.angles * set.shape.width;
            long more = set.isPaired() ? pairs.computeIfAbsent(set.shape, s -> (long) s.pairs().product(new double[plain]).length) : 0L;
            return BOX_BYTES + 8L * (plain + more);
        }

        @Override
        public void layer(int tick, Collection<ProofSearch.Entry> entries) {
            if (tick == 0) bytes = 0L;
            for (ProofSearch.Entry e : entries) bytes += bytes(e.node.set);
            if (bytes > most) full = true;
        }
    }

    private String notCovered() {
        if (world.rules() != MovementRules.V1_8_9) return "only the 1.8.9 rules";
        for (double side : new double[] {goal.min.x, goal.max.x, goal.min.z, goal.max.z}) {
            if (Double.isInfinite(side) || Double.isNaN(side)) return "the goal has no end on one side";
        }
        TreeSet<Double> tops = new TreeSet<Double>();
        for (FastWorld w : worlds()) tops(w, goal.min.y - SAME_HEIGHT, goal.max.y + SAME_HEIGHT, tops);
        if (tops.isEmpty()) return "nothing to stand on in the goal";
        if (tops.last() - tops.first() > SAME_HEIGHT) return "the goal holds several heights";
        height = tops.first();
        return "";
    }

    private static AABB widened(AABB g) {
        double x = g.max.x - g.min.x < 2.0 * EQUAL ? EQUAL : 0.0;
        double z = g.max.z - g.min.z < 2.0 * EQUAL ? EQUAL : 0.0;
        return new AABB(new Vec3dCore(g.min.x - x, g.min.y, g.min.z - z), new Vec3dCore(g.max.x + x, g.max.y, g.max.z + z));
    }

    private boolean elsewhere(int best) throws Exception {
        if (!config.anyHeight) return true;
        int horizon = best - 1;
        double low = start.posY;
        double fall = Math.min(0.0, start.motionY);
        for (int t = 0; t < horizon; t++) {
            low += fall;
            fall = (fall - 0.08) * 0.98;
        }
        double high = start.posY + 1.0 + horizon * Math.max(ExactBlocksEffects.of(start, world).climb, Math.abs(start.motionY));
        TreeSet<Double> tops = new TreeSet<Double>();
        for (FastWorld w : worlds()) {
            if (low - 1.0 < ExactWorlds.known(w) || high + 1.0 > w.maxY()) throw new IllegalStateException("another height of the goal may lie beyond the known blocks");
            tops(w, low - SAME_HEIGHT, high, tops);
        }
        for (double top : tops) {
            if (Math.abs(top - height) <= SAME_HEIGHT || cleared.getOrDefault(top, 0) >= horizon) continue;
            if (!clears(top, horizon)) return false;
            cleared.put(top, horizon);
        }
        return true;
    }

    private boolean clears(double top, int horizon) throws Exception {
        asked = horizon;
        full = false;
        long since = System.nanoTime();
        BooleanSupplier stop = new Halt(() -> over() || tooBig() || late() || overtaken(horizon) || System.nanoTime() - since > config.nanos);
        ProofSearch.Goal there = new ProofSearch.Goal(goal.min.x, goal.max.x, goal.min.z, goal.max.z, top, ExactCase.GOAL_TOLERANCE);
        ExactReport report = null;
        boolean known = false;
        boolean taken = false;
        try {
            ExactCase problem = new ExactCase(timeline, world, start, there, horizon, true, modes(there, horizon), stop, () -> 0);
            known = !problem.leavesWorld && covers(problem.region);
            ExactDuel end = config.door == null || problem.modes != null ? null : new ExactDuel(problem, stop, config.nanos, config.decides);
            report = run(problem, stop, end).run(config.nanos);
            taken = end != null && !end.found().isEmpty() && open(end.found(), 0, null);
        } catch (CancellationException e) {
            check();
        }
        boolean no = known && report != null && report.refused >= horizon;
        note("%d at height %.4f %s %.2fs", horizon, top, taken ? "found" : no ? "no" : "open", (System.nanoTime() - since) / 1.0e9);
        if (no) return true;
        if (taken || overtaken(horizon)) return false;
        throw new IllegalStateException("another height of the goal is open");
    }

    private List<FastWorld> worlds() {
        List<FastWorld> all = new ArrayList<FastWorld>();
        for (FastWorld w : timeline == null ? new FastWorld[] {world} : timeline) if (!all.contains(w)) all.add(w);
        return all;
    }

    private void tops(FastWorld w, double from, double to, TreeSet<Double> tops) {
        double low = Math.max(from, w.minY());
        double high = Math.min(to, w.maxY() + 1.0);
        for (int x = floor(goal.min.x - BESIDE); x <= floor(goal.max.x + BESIDE); x++) {
            for (int z = floor(goal.min.z - BESIDE); z <= floor(goal.max.z + BESIDE); z++) {
                for (int y = floor(low) - 1; y <= floor(high); y++) {
                    BlockKind kind = w.at(x, y, z);
                    for (int i = 0; i < kind.boxCount; i++) {
                        double top = y + kind.boxes[i * 6 + 4];
                        if (top >= low && top <= high && !buried(w, x, top, z)) tops.add(top);
                    }
                }
            }
        }
    }

    private static boolean buried(FastWorld w, int x, double top, int z) {
        int y = floor(top + SAME_HEIGHT);
        if (y > w.maxY() || Math.abs(top - y) > SAME_HEIGHT) return false;
        BlockKind above = w.at(x, y, z);
        if (above.boxCount != 1) return false;
        double[] b = above.boxes;
        return b[0] <= 0.0 && b[1] <= 0.0 && b[2] <= 0.0 && b[3] >= 1.0 && b[4] >= 1.0 && b[5] >= 1.0;
    }

    private boolean covers(double[] region) {
        for (FastWorld w : worlds()) {
            if (!(region[0] - 1.0 >= w.minX() && region[1] - 1.0 >= ExactWorlds.known(w) && region[2] - 1.0 >= w.minZ()
                    && region[3] + 1.0 <= w.maxX() && region[4] + 1.0 <= w.maxY() && region[5] + 1.0 <= w.maxZ())) return false;
        }
        return true;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private void note(String format, Object... values) {
        if (log.length() > NOTE_MOST) return;
        log.append(' ').append(String.format(Locale.ROOT, format, values)).append(',');
    }

    private void say(ExactVerdict.State state, String why) {
        verdict = new ExactVerdict(state, ticks(), refused, why, (System.nanoTime() - began) / 1.0e9);
        config.changed.run();
    }
}

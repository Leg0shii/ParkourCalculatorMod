package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.anglesolver.solver.BandQp;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.HeadingBand;
import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

public final class RouteTrend {

    static final double FLICK = 60.0;

    static final double DRIFT = Double.parseDouble(System.getProperty("pkc.route.drift", "0.1"));
    private static final double JERK_PER_POINT = 90.0;
    private static final boolean SEAMS = Boolean.parseBoolean(System.getProperty("pkc.route.seams", "true"));
    private static final double SEAM = 2.0;
    private static final double TURNING = 0.5;
    private static final double CAME = Double.parseDouble(System.getProperty("pkc.route.seamLeast", "3"));
    private static final double FLICK_PER_POINT = 3.0;
    private static final Weights ENERGY = new Weights(Norm.L2, 0.0, 1.0, 1.0, 0.0);
    private static final Weights EASE = new Weights(Norm.L1, 0.0, 1.0, 1.0, 0.0);
    private static final Weights EASE_LOOK = new Weights(Norm.L1, 0.2, 1.0, 1.0, 1.0);
    private static final Weights SPARSE_LOOK = new Weights(Norm.LOG, 0.2, 1.0, 1.0, 1.0);
    private static final Weights TASTED = new Weights(Norm.STYLE, 1.0, 1.0, 0.0, 0.0);
    private static final Weights TASTED_LOOK = new Weights(Norm.STYLE, 1.0, 1.0, 0.0, 1.0);
    private static final Weights[][] CHAINS = Integer.getInteger("pkc.route.trendChains", 1) == 0 ? new Weights[][]{
            {ENERGY, EASE_LOOK}, {ENERGY, EASE}, {ENERGY, SPARSE_LOOK, EASE_LOOK}, {EASE_LOOK}} : Integer.getInteger("pkc.route.trendChains", 1) == 1 ? new Weights[][]{
            {TASTED_LOOK}, {ENERGY, EASE_LOOK}, {TASTED}, {EASE_LOOK}} : new Weights[][]{{TASTED_LOOK}, {TASTED}};
    private static final double SCALE = 500.0;
    private static final double AWAY_EPS = 5.0;
    private static final boolean KEYED = Boolean.parseBoolean(System.getProperty("pkc.route.trendKeyed", "true"));
    private static final double TURNED_PER_POINT = 900.0;
    private static final double EPS = 0.5;
    private static final double LOOK_SCALE = 100.0;
    private static final double STEEP = 40.0;
    private static final double AGAINST = 100.0;
    private static final boolean POINT = Boolean.parseBoolean(System.getProperty("pkc.route.trendPoint", "true"));
    private static final double OFF = Double.parseDouble(System.getProperty("pkc.route.trendOff", "2"));
    private static final double TASTE = Double.parseDouble(System.getProperty("pkc.route.trendTaste", "30"));
    private static final double TRAVEL = Double.parseDouble(System.getProperty("pkc.route.trendTravel", "0.7"));
    private static final double REVERSE = Double.parseDouble(System.getProperty("pkc.route.trendReverse", "2.5"));
    private static final double CAP = 1.0e7;
    private static final double NEAR = 0.4;
    private static final double LINE_SHRINK = 0.4;
    private static final int LINE_STEPS = 5;
    private static final int TRIES = 5;
    private static final int STEPS = Integer.getInteger("pkc.route.trendSteps", 40);
    private static final double CLOSE = 1.0e-3;
    private static final double SAME = 1.0e-3;
    private static final int MOST = Integer.getInteger("pkc.route.trendWays", 18);
    private static final double SETTLED = 1.0e-7;
    private static final int LAND_TURNS = 10;
    private static final int MERGES = Integer.getInteger("pkc.route.trendMerges", 3);
    private static final double MERGE_WORTH = 6.0;
    private static final double FAR = 2.0;
    private static final int STILL = 2;
    private static final double SLOW = 1.5;
    private static final double SEEN = 0.3;
    private static final int LONGEST_WAIT = 6;
    private static final int HOLDS = 3;
    private static final double WRONG = 10.0;
    private static final double GAIN = Double.parseDouble(System.getProperty("pkc.route.trendGain", "1.0e-4"));
    private static final double HEAT = Double.parseDouble(System.getProperty("pkc.route.trendHeat", "0.5"));
    private static final int IDLE = Integer.getInteger("pkc.route.trendIdle", 40);
    private static final int WINDOW = Integer.getInteger("pkc.route.trendWindow", 60);
    static final int WHOLE = Integer.getInteger("pkc.route.trendWhole", 90);
    private static final int JOINS = 3;
    private static final int CELL_TURNS = 8;
    private static final double HAIR = 5.0e-4;
    private static final int SOON = 8;
    private static final int SEEN_BEFORE = HeadingBand.LOOK_AHEAD_TICKS + 1;
    private static final int SEEN_AFTER = HeadingBand.LOOK_BACK_TICKS + 1;
    private static final int LOOK_PAD = HeadingBand.LOOK_AHEAD_TICKS + 4;
    private static final int KINDS = 4;
    private static final double SPREAD = 0.25;
    private static final double[] SLACK = {-16.0, -8.0, 0.0, 8.0, 16.0};
    private static final double FREE_STEP = 15.0;
    private static final int RAMP_LOOKS = Integer.getInteger("pkc.route.trendRampLooks", 30);
    private static final double RAMP_FAR = Double.parseDouble(System.getProperty("pkc.route.trendRampFar", "1.0"));
    private static final int RAMP_FIRST = Integer.getInteger("pkc.route.trendRampFirst", 16);
    private static final double ROUGH = Double.parseDouble(System.getProperty("pkc.route.trendRough", "3"));
    private static final int RAMPS = Integer.getInteger("pkc.route.trendRamps", 2);
    private static final int FIELD_LEAST = Integer.getInteger("pkc.route.trendFieldLeast", 2);
    private static final int FIELD_TRIES = Integer.getInteger("pkc.route.trendFieldTries", 16);
    private static final double[][] STENCILS = {{1.0, -1.0}, {1.0, -2.0, 1.0}, {1.0, -3.0, 3.0, -1.0}};
    private static final double NONE = Double.MAX_VALUE;

    private enum Norm {
        L1, L2, LOG, STYLE
    }

    private static final class Weights {
        final Norm norm;
        final double travel;
        final double accel;
        final double jerk;
        final double heading;

        Weights(Norm norm, double travel, double accel, double jerk, double heading) {
            this.norm = norm;
            this.travel = travel;
            this.accel = accel;
            this.jerk = jerk;
            this.heading = heading;
        }
    }

    static final class Result {
        int[] keys;
        float[] yaws;
        double score = NONE;
        private int[] set;
        private double[] yaw;
        private FastPlayer[] played;
    }

    private static final class Look {
        private final HeadingBand band;
        private final int first;
        private final double[] goes;

        Look(HeadingBand band, int first) {
            this.band = band;
            this.first = first;
            goes = null;
        }

        Look(double[][] place, int n) {
            band = null;
            first = 0;
            goes = new double[n];
            for (int t = 0; t < n; t++) {
                goes[t] = RouteStyle.heading(place, t);
            }
        }

        double excess(int t, double yaw) {
            if (goes != null) {
                double off = PlanCalm.wrap(yaw - goes[t]);
                return Double.isNaN(off) || Math.abs(off) <= RouteStyle.AWAY ? 0.0 : off - Math.signum(off) * RouteStyle.AWAY;
            }
            return band.excess(t - first, yaw);
        }

        double cost(int t, double yaw) {
            double off = excess(t, yaw);
            if (goes != null) {
                double a = Math.abs(off);
                return SCALE * RouteStyle.AWAY_WORTH * (Math.sqrt(a * a + AWAY_EPS * AWAY_EPS) - AWAY_EPS);
            }
            return band.weight(t - first) * off * off / LOOK_SCALE;
        }

        double bend(int t, double off) {
            return goes != null ? SCALE * RouteStyle.AWAY_WORTH / Math.sqrt(off * off + AWAY_EPS * AWAY_EPS) : 2.0 * band.weight(t - first) / LOOK_SCALE;
        }

        double weight(int t) {
            return goes != null ? 1.0 : band.weight(t - first);
        }
    }

    private static final class Start {
        final Result given;
        final FastPlayer[] trace;
        final AtomicReference<Result> lead;
        final AtomicInteger seeds = new AtomicInteger();
        final boolean loose;
        volatile boolean covered = true;
        volatile double landed = NONE;

        Start(Result given, FastPlayer[] trace, boolean loose) {
            this.given = given;
            this.trace = trace;
            this.loose = loose;
            lead = new AtomicReference<Result>(loose ? new Result() : given);
        }
    }

    private static final double QUIET_TICKS = 30.0;
    private static final double STILL_GAINS = 0.995;
    private static final double GOES_ON = 0.97;
    private static final int BESIDES = Integer.getInteger("pkc.route.trendBesides", 12);
    private static final int[] SHIFTS = {1, -1, 0, 2, -2};
    private static final int[] NO_SNEAKS = {};
    private static final double BESIDE = 0.1;
    private static final int MOST_GAPS = 3;
    private static final double STUCK = 2.0;
    private static final int QUIET_STARTS = 10;
    private static final int LOOSE_TRIES = Integer.getInteger("pkc.route.trendLooseTries", 80);
    private static final int[] SNEAKS_MORE = {0, 1, -1, 2};
    private static final long LATE_PARTS = 4L;
    private static final long LATE_PARTS_MOST = Long.getLong("pkc.route.trendLate", 4L);

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal goal;
    private final double[] rect;
    private final BooleanSupplier cancelled;
    private final AtomicInteger tried = new AtomicInteger();
    private final AtomicInteger close = new AtomicInteger();
    private final AtomicInteger landed = new AtomicInteger();
    private final List<Start> starts = new ArrayList<Start>();
    private volatile String note = "";
    private volatile long until;
    private long whole;
    private long quiet;
    private boolean rough;
    private double leading;
    private int least;
    private boolean brief;
    private int looseTries = LOOSE_TRIES;
    private int ripe;
    private volatile long gainedAt;
    private volatile long movedAt;
    private long latest;

    private int viaTick;
    private double[] via;

    RouteTrend(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] rect,
               BooleanSupplier cancelled) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.rect = rect;
        this.cancelled = cancelled;
    }

    void quiet(long coreNanos, int threads) {
        quiet = (long) (coreNanos * Math.pow(Math.max(1.0, starts.isEmpty() ? 1.0 : Math.min(WHOLE, starts.get(0).given.keys.length) / QUIET_TICKS), 1.5) / Math.max(1, threads));
    }

    private volatile int[] field;
    private volatile int nextCut;

    private void gained(double score) {
        synchronized (starts) {
            if (score < STILL_GAINS * leading) {
                leading = score;
                gainedAt = clock.getAsLong();
            }
        }
    }

    private void moved(double share) {
        if (share < GOES_ON) {
            movedAt = clock.getAsLong();
        }
    }

    private boolean goesOn(long now) {
        if (!rough || leading <= ROUGH || now - movedAt > whole / LATE_PARTS && !unripe() || now >= latest) {
            return false;
        }
        until = Math.min(latest, now + whole / LATE_PARTS);
        return true;
    }

    void looseTries(int tries) {
        looseTries = Math.min(LOOSE_TRIES, tries);
    }

    void brief() {
        brief = true;
    }

    static long scaled(long nanos, int ticks) {
        return ticks > WHOLE ? nanos * ticks / WINDOW : nanos;
    }

    String note() {
        return note;
    }

    LongSupplier clock = System::nanoTime;

    void via(int tick, double[] region) {
        viaTick = tick;
        via = region;
    }

    int starts() {
        return starts.size();
    }

    void start(int[] keys, float[] yaws) {
        for (Start start : starts) {
            if (Arrays.equals(start.given.keys, keys) && Arrays.equals(start.given.yaws, yaws)) {
                return;
            }
        }
        FastPlayer[] trace = play(keys, yaws);
        if (trace[keys.length] == null || !goal.reached(trace[keys.length])) {
            return;
        }
        Result given = new Result();
        given.keys = keys;
        given.yaws = yaws;
        given.score = score(origin, yaws, keys, trace);
        starts.add(new Start(given, trace, false));
    }


    private static final int MOST_SHIFT = Integer.getInteger("pkc.dual.shift", 12);

    private static final int SHIFT_STEP = Integer.getInteger("pkc.dual.shiftStep", 1);
    private static final int ENTRIES = 3;
    private static final int[][] ENTRY_WAYS = {{1, 0}, {0, -1}, {0, -2}, {-1, 0}, {0, 1}, {1, 1}, {1, -1}, {-1, -1}};

    static final class Variant {
        final String name;
        final FastPlayer[] trace;
        final int[] keys;
        final float[] yaws;
        final boolean loose;

        private Variant(Start from, String name) {
            this.name = name;
            trace = from.trace;
            keys = from.given.keys;
            yaws = from.given.yaws;
            loose = from.loose;
        }
    }

    List<Variant> variants() {
        besides();
        List<Variant> out = new ArrayList<Variant>();
        for (Start start : starts) {
            out.add(new Variant(start, start.loose ? "beside" : "given"));
        }
        Start given = starts.get(0);
        LadderEntry entries = given.given.keys.length > WHOLE ? null : new LadderEntry(world, worlds, goal, given.trace, given.given.keys, given.given.yaws);
        for (int[] way : entries == null ? new int[0][] : ENTRY_WAYS) {
            for (LadderEntry.Way entry : entries.moved(way[0], way[1], ENTRIES)) {
                Result by = new Result();
                by.keys = entry.keys;
                by.yaws = given.given.yaws;
                by.score = given.given.score;
                Start next = new Start(by, entry.trace, true);
                starts.add(next);
                out.add(new Variant(next, "entry " + way[0] + "," + way[1]));
            }
        }
        for (int far = 3; far <= MOST_SHIFT; far += SHIFT_STEP) {
            for (int way = -1; way <= 1; way += 2) {
                Start from = starts.get(0);
                FastPlayer[] trace = LadderHandover.moved(from.trace, way * far);
                if (trace != null && fresh(trace)) {
                    Start next = new Start(from.given, trace, true);
                    starts.add(next);
                    out.add(new Variant(next, "shift " + way * far));
                }
            }
        }
        return out;
    }

    private void besides() {
        List<Start> known = new ArrayList<Start>(starts);
        known.removeIf(start -> start.given.keys.length > WHOLE);
        known.sort((a, b) -> Double.compare(a.given.score, b.given.score));
        int most = known.size() + BESIDES;
        for (int i = 0; i < known.size() && starts.size() < most; i++) {
            Start slid = slid(known.get(i));
            if (slid != null) {
                starts.add(slid);
                known.set(i, slid);
            }
        }
        for (int shift : SHIFTS) {
            for (int i = 0; i < known.size() && starts.size() < most; i++) {
                FastPlayer[] trace = LadderHandover.moved(known.get(i).trace, shift);
                if (trace != null && fresh(trace)) {
                    starts.add(new Start(known.get(i).given, trace, true));
                }
            }
        }
    }

    private boolean fresh(FastPlayer[] trace) {
        for (Start other : starts) {
            if (alike(other.trace, trace)) {
                return false;
            }
        }
        return true;
    }

    private Start slid(Start start) {
        List<Integer> gaps = gaps(start.trace);
        if (gaps.isEmpty() && Arrays.equals(slidesFirst(start.given.keys, start.trace, 0), start.given.keys)) {
            return null;
        }
        int all = 1 << gaps.size();
        for (int filled = gaps.size(); filled >= 0; filled--) {
            for (int mask = 0; mask < all; mask++) {
                for (int more : Integer.bitCount(mask) == filled ? SNEAKS_MORE : NO_SNEAKS) {
                    int[] keys = slidesFirst(start.given.keys, start.trace, more);
                    Start out = mask == 0 && Arrays.equals(keys, start.given.keys) ? null : beside(start, keys, gaps, mask);
                    if (out != null) {
                        return out;
                    }
                }
            }
        }
        return null;
    }

    private static List<Integer> gaps(FastPlayer[] trace) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 1; t + 2 < trace.length && out.size() < MOST_GAPS; t++) {
            if (climbs(trace[t]) && !trace[t + 1].collidedHorizontally && (trace[t + 1].medium & Movement189.MEDIUM_LADDER) != 0 && climbs(trace[t + 2])) {
                out.add(t);
            }
        }
        return out;
    }

    static boolean climbs(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0 && p.collidedHorizontally;
    }

    static int[] slidesFirst(int[] given, FastPlayer[] trace, int more) {
        int[] keys = given.clone();
        for (int from = 0; from < keys.length; ) {
            int to = from;
            int sneaks = more;
            while (to < keys.length && slides(trace[to], trace[to + 1])) {
                sneaks += (keys[to++] & FastMovement.SNEAK) != 0 ? 1 : 0;
            }
            for (int t = from; t < to; t++) {
                keys[t] = keys[t] & ~FastMovement.SNEAK | (t >= to - sneaks ? FastMovement.SNEAK : 0);
            }
            from = Math.max(to, from + 1);
        }
        return keys;
    }

    private static boolean slides(FastPlayer before, FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0 && !p.onGround && !before.onGround && !before.collidedHorizontally;
    }

    private Start beside(Start start, int[] keys, List<Integer> gaps, int mask) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        float[] yaws = start.given.yaws.clone();
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            int gap = gaps.indexOf(i);
            boolean fills = gap >= 0 && (mask >> gap & 1) != 0;
            if (fills) {
                keys[i] = keys[i - 1];
                yaws[i] = yaws[i - 1];
            }
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            FastPlayer known = start.trace[i + 1];
            double x = known.posX - p.posX;
            double z = known.posZ - p.posZ;
            if (p.onGround != known.onGround || fills && !p.collidedHorizontally || Math.abs(x) > BESIDE || Math.abs(z) > BESIDE) {
                return null;
            }
            if (!fills) {
                pin(p, known, x, z);
            }
            out[i + 1] = p.copy();
            if (goal.reached(p) != (i + 1 == keys.length)) {
                return null;
            }
        }
        Result given = new Result();
        given.keys = keys;
        given.yaws = yaws;
        given.score = start.given.score;
        return fresh(out) ? new Start(given, out, true) : null;
    }

    private static void pin(FastPlayer p, FastPlayer known, double x, double z) {
        p.posX = known.posX;
        p.posZ = known.posZ;
        p.minX += x;
        p.maxX += x;
        p.minZ += z;
        p.maxZ += z;
        p.motionX = known.motionX;
        p.motionZ = known.motionZ;
        if (climbs(known) && !p.collidedHorizontally && (p.medium & Movement189.MEDIUM_LADDER) != 0) {
            p.collidedHorizontally = true;
            p.motionY = known.motionY;
        }
    }

    private static boolean alike(FastPlayer[] a, FastPlayer[] b) {
        for (int t = 0; t < a.length; t++) {
            if (Math.abs(a[t].posX - b[t].posX) > BESIDE || Math.abs(a[t].posZ - b[t].posZ) > BESIDE || Math.abs(a[t].posY - b[t].posY) > SAME
                    || climbs(a[t]) && ((a[t].motionX == 0.0) != (b[t].motionX == 0.0) || (a[t].motionZ == 0.0) != (b[t].motionZ == 0.0))) {
                return false;
            }
        }
        return true;
    }

    Result smooth(long nanos, int threads) {
        until = clock.getAsLong() + nanos;
        whole = nanos;
        latest = until + LATE_PARTS_MOST * nanos / LATE_PARTS;
        if (starts.isEmpty()) {
            note = "no route lands";
            return null;
        }
        Start best = starts.get(0);
        for (Start start : starts) {
            best = start.given.score < best.given.score ? start : best;
        }
        if (best.given.keys.length > WHOLE) {
            starts.retainAll(Collections.singleton(best));
        }
        leading = best.given.score;
        rough = leading > ROUGH;
        gainedAt = clock.getAsLong();
        double most = FAR * best.given.score + MERGE_WORTH;
        starts.removeIf(start -> start.given.score > most);
        if (rough && !brief && BESIDES > 0) {
            besides();
        }
        least = RAMP_FIRST * Math.min(QUIET_STARTS, starts.size());
        for (Start start : starts) {
            ripe += start.loose ? looseTries : 0;
        }
        AtomicInteger seeds = new AtomicInteger();
        field = new int[starts.size()];
        for (int i = 0; i < field.length; i++) {
            field[i] = i;
        }
        nextCut = field.length <= FIELD_LEAST ? Integer.MAX_VALUE : FIELD_TRIES * field.length;
        List<Thread> helpers = new ArrayList<Thread>();
        for (int i = 1; i < threads; i++) {
            Thread helper = new Thread(() -> work(seeds), "route-trend-" + i);
            helper.setDaemon(true);
            helper.start();
            helpers.add(helper);
        }
        boolean interrupted = false;
        try {
            work(seeds);
        } finally {
            for (Thread helper : helpers) {
                while (helper.isAlive()) {
                    try {
                        helper.join();
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        Result out = null;
        StringBuilder told = new StringBuilder(note);
        for (Start start : starts) {
            Result lead = start.lead.get();
            told.append(start.loose ? "beside " : "").append(String.format(Locale.ROOT, "score %.2f to %.2f, ", start.given.score, lead.score == NONE ? -1.0 : lead.score));
            out = out == null || lead.score < out.score ? lead : out;
        }
        note = told.append(String.format(Locale.ROOT, "tries %d, close %d, landed %d", tried.get(), close.get(), landed.get())).toString();
        return out;
    }

    private Worker laying;

    boolean opens(long nanos) {
        until = System.nanoTime() + nanos;
        latest = until;
        whole = nanos;
        Start start = starts.get(0);
        leading = start.given.score;
        PlanCalmModel model = new PlanCalmModel(world, worlds, start.trace, start.given.keys, start.given.yaws, rect, null, false);
        model.viaTick = viaTick;
        model.via = via;
        note = model.gap;
        laying = model.gap.isEmpty() ? new Worker(model, start) : null;
        return laying != null;
    }

    FastPlayer[] trace() {
        return starts.get(0).trace;
    }

    Result lead() {
        return starts.get(0).lead.get();
    }

    double lay(double[] yaw, int[] set) {
        return laying.lay(yaw, set);
    }

    double lay(double[] yaw, int[] set, double[] flicks, int from, int to) {
        return laying.lay(yaw, set, flicks, from, to);
    }

    double[] led() {
        Result now = lead();
        return (now.set == null ? laying.given : now).yaw.clone();
    }

    int[] keyed() {
        Result now = lead();
        return (now.set == null ? laying.given : now).set.clone();
    }

    FastPlayer[] played() {
        Result now = lead();
        return (now.set == null ? laying.given : now).played;
    }

    double[][] closest() {
        return laying.closest;
    }

    String laid() {
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < laying.model.count; k++) {
            if (laying.path.miss[k] > 1.0e-3) {
                out.append(String.format(java.util.Locale.ROOT, " k%d t%d a%d %+.0f %.4f", laying.model.kind[k], laying.model.tick[k], laying.model.axis[k], laying.model.sign[k], laying.path.miss[k]));
            }
        }
        for (int t = 0; t < laying.n; t++) {
            out.append(String.format(java.util.Locale.ROOT, " %.1f/%d", laying.yaw[t], laying.set[t]));
        }
        return out.toString();
    }

    private boolean unripe() {
        return leading > ROUGH && tried.get() < ripe;
    }

    private boolean spent() {
        long now = clock.getAsLong();
        return now >= until && !goesOn(now) || quiet > 0L && now - gainedAt > quiet && (!rough || tried.get() >= least && !unripe()) || cancelled.getAsBoolean();
    }

    private void work(AtomicInteger seeds) {
        Worker[] workers = new Worker[starts.size()];
        boolean any = false;
        for (int i = 0; i < workers.length; i++) {
            Start start = starts.get(i);
            PlanCalmModel model = new PlanCalmModel(world, worlds, start.trace, start.given.keys, start.given.yaws, rect, null, start.loose);
            model.viaTick = viaTick;
            model.via = via;
            if (model.gap.isEmpty()) {
                workers[i] = new Worker(model, start);
                any = true;
            } else {
                start.covered = false;
                note = "not covered: " + model.gap + ", ";
            }
        }
        while (any && !spent()) {
            int[] now = field;
            int at = now[seeds.getAndIncrement() % now.length];
            int seed = starts.get(at).seeds.getAndIncrement();
            if (workers[at] != null) {
                workers[at].run(seed);
            }
            if (tried.get() >= nextCut) {
                narrow();
            }
        }
    }

    private synchronized void narrow() {
        if (tried.get() < nextCut) {
            return;
        }
        Integer[] order = new Integer[field.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = field[i];
        }
        Arrays.sort(order, (a, b) -> Double.compare(hope(starts.get(a)), hope(starts.get(b))));
        int[] kept = new int[Math.max(Math.min(FIELD_LEAST, order.length), (order.length + 1) / 2)];
        for (int i = 0; i < kept.length; i++) {
            kept[i] = order[i];
        }
        field = kept;
        nextCut = kept.length <= FIELD_LEAST ? Integer.MAX_VALUE : tried.get() + FIELD_TRIES * kept.length;
    }

    private static double hope(Start start) {
        double lead = start.lead.get().score;
        double first = start.loose ? start.landed : start.given.score;
        return !start.covered || lead == NONE ? NONE : lead * lead / first * (!start.loose && lead > GOES_ON * first ? STUCK : 1.0);
    }

    static double worth(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws) {
        RouteTrend trend = new RouteTrend(world, worlds, origin, null, null, null);
        return score(origin, yaws, keys, trend.play(keys, yaws));
    }

    private FastPlayer[] play(int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
            if (goal != null && i + 1 < keys.length && goal.reached(p)) {
                return out;
            }
        }
        return out;
    }

    static double score(FastPlayer origin, float[] yaws, int[] keys, FastPlayer[] played) {
        if (RouteStyle.ON) {
            return RouteStyle.whole(origin, yaws, keys, played);
        }
        return watched(origin, yaws, played);
    }

    static double other(FastPlayer origin, float[] yaws, int[] keys, FastPlayer[] played) {
        return RouteStyle.ON ? watched(origin, yaws, played) : RouteStyle.whole(origin, yaws, keys, played);
    }

    private static double watched(FastPlayer origin, float[] yaws, FastPlayer[] played) {
        double[] wrapped = new double[yaws.length];
        double[][] place = new double[2][yaws.length + 1];
        for (int t = 0; t <= yaws.length; t++) {
            if (t < yaws.length) {
                wrapped[t] = PlanCalm.wrap(yaws[t]);
            }
            place[0][t] = played[t].posX;
            place[1][t] = played[t].posZ;
        }
        return score(origin.yaw, wrapped, place) + seam(origin, wrapped);
    }

    private static double came(FastPlayer origin) {
        return SEAMS && Math.abs(origin.turnRate) >= CAME ? origin.turnRate : 0.0;
    }

    static double seam(FastPlayer origin, float[] yaws) {
        double[] wrapped = new double[yaws.length];
        for (int t = 0; t < yaws.length; t++) {
            wrapped[t] = PlanCalm.wrap(yaws[t]);
        }
        return seam(origin, wrapped);
    }

    static double seam(FastPlayer origin, double[] yaw) {
        double came = came(origin);
        if (came == 0.0 || yaw.length == 0) {
            return 0.0;
        }
        double before = origin.yaw;
        double out = Math.abs(PlanCalm.wrap(yaw[0] - before) - came) / JERK_PER_POINT;
        for (int t = 0; t < Math.min(yaw.length, WatchScore.SHORT_HOLD_TICKS); t++) {
            double turn = PlanCalm.wrap(yaw[t] - before);
            if (Math.abs(turn) >= TURNING) {
                return turn * came < 0.0 ? out + SEAM : out;
            }
            before = yaw[t];
        }
        return out;
    }

    static double score(double from, double[] yaw, double[][] place) {
        double[] turns = new double[yaw.length];
        double before = from;
        for (int t = 0; t < yaw.length; t++) {
            turns[t] = PlanCalm.wrap(yaw[t] - before);
            before = yaw[t];
        }
        double[] seen = EvenTurn.seen(turns);
        double[] facing = new double[yaw.length];
        before = from;
        for (int t = 0; t < yaw.length; t++) {
            before += seen[t];
            facing[t] = before;
        }
        WatchScore watch = WatchScore.of(from, facing, path(place));
        double out = watch.cost;
        for (int t = 0; t < yaw.length; t++) {
            out += Math.max(0.0, Math.abs(turns[t]) - FLICK) / FLICK_PER_POINT;
            out += Math.abs(turns[t]) / TURNED_PER_POINT;
            out += t == 0 ? 0.0 : Math.abs(turns[t] - turns[t - 1]) / JERK_PER_POINT;
        }
        return out + WatchScore.W_WOBBLE * Math.max(0, EvenTurn.stutters(seen) - watch.wobbles);
    }

    static ForwardPath path(double[][] place) {
        return path(place, 0, place[0].length - 1);
    }

    private static ForwardPath path(double[][] place, int from, int to) {
        double[] none = new double[to - from + 1];
        double[][] walked = new double[2][to - from + 1];
        walk(place, from, to, walked);
        return new ForwardPath(walked[0], none, walked[1], none, none, none);
    }

    private static void walk(double[][] place, int from, int to, double[][] walked) {
        walked[0][0] = place[0][from];
        walked[1][0] = place[1][from];
        for (int t = 1; t <= to - from; t++) {
            double x = place[0][from + t] - place[0][from + t - 1];
            double z = place[1][from + t] - place[1][from + t - 1];
            boolean goes = Far.of(x, z) >= DRIFT;
            walked[0][t] = walked[0][t - 1] + (goes ? x : 0.0);
            walked[1][t] = walked[1][t - 1] + (goes ? z : 0.0);
        }
    }

    private static double psi(double v, Norm norm, int order) {
        double a = Math.abs(v);
        if (norm == Norm.STYLE) {
            double line = Math.sqrt(a * a + EPS * EPS) - EPS;
            double over = Math.max(0.0, a - RouteStyle.HEAVY);
            return SCALE * (order == 0 ? RouteStyle.SQUARE * a * a + RouteStyle.TRAVEL * line + RouteStyle.HEAVY_WORTH * (Math.sqrt(over * over + EPS * EPS) - EPS)
                    : RouteStyle.JERK * a * a + RouteStyle.CHANGE * line);
        }
        return norm == Norm.L2 ? 0.5 * a * a : norm == Norm.L1 ? a - EPS * Math.log(1.0 + a / EPS) : Math.log(1.0 + a / EPS) + EPS / (a + EPS) - 1.0;
    }

    private static double bend(double v, Norm norm, int order) {
        if (norm == Norm.STYLE) {
            double over = Math.max(0.0, Math.abs(v) - RouteStyle.HEAVY);
            double a = Math.sqrt(v * v + EPS * EPS);
            return SCALE * (order == 0 ? 2.0 * RouteStyle.SQUARE + RouteStyle.TRAVEL / a + RouteStyle.HEAVY_WORTH * over / Math.sqrt(over * over + EPS * EPS) / a
                    : 2.0 * RouteStyle.JERK + RouteStyle.CHANGE / a);
        }
        double a = Math.abs(v) + EPS;
        return norm == Norm.L2 ? 1.0 : norm == Norm.L1 ? 1.0 / a : 1.0 / (a * a);
    }

    private final class Worker {
        final PlanCalmModel model;
        final Result given;
        final AtomicReference<Result> lead;
        final int n;
        final double[][] start;
        final double[] v = new double[2];
        double[] yaw;
        int[] set;
        PlanCalmModel.Path path;
        PlanCalmModel.Path next;
        Result now;
        double[][] place;
        int[] way;
        int[] rise;
        double[] least;
        int idle;
        double dared = NONE;
        int open;
        int shut;
        final int[] tightest;
        Result base;
        final RouteCells cells;
        final PlanKeysRamp ramp;
        final boolean exact;
        final double led;
        double damping;
        double reached;
        Look facing;
        double[] entry;
        double[] spare;
        double[] slope;
        double[] pull;
        double[] grads;
        double[][] bands;
        final double[][][] worths = new double[2][][];
        final double[][][] turns = new double[2][][];
        final int[][][] backs;
        final List<double[]> pool = new ArrayList<double[]>();
        final List<double[]> lines = new ArrayList<double[]>();
        final List<Double> bounds = new ArrayList<Double>();

        private final Start home;

        Worker(PlanCalmModel model, Start from) {
            this.model = model;
            n = model.n;
            backs = new int[n][][];
            led = RouteStyle.ON ? origin.turnRate : came(origin);
            cells = new RouteCells(model);
            ramp = new PlanKeysRamp(model, false);
            start = new double[2][n + 1];
            for (int t = 0; t <= n; t++) {
                start[0][t] = from.trace[t].posX;
                start[1][t] = from.trace[t].posZ;
            }
            lead = from.lead;
            home = from;
            Result own = new Result();
            own.keys = from.given.keys;
            own.score = from.given.score;
            own.set = new int[n];
            own.yaw = unwrapped(from.given.yaws);
            own.yaws = from.given.yaws;
            for (int t = 0; t < n; t++) {
                own.set[t] = PlanCalmModel.setOf(own.keys[t]);
            }
            own.played = from.trace;
            given = own;
            way = new int[n];
            rise = new int[n];
            this.least = new double[n];
            open = 0;
            shut = n;
            tightest = new int[2 * KINDS * 2 * (n / SOON + 1)];
            path = model.new Path();
            next = model.new Path();
            exact = n > WHOLE || !from.loose && tight();
            model.measured = exact;
        }

        private boolean tight() {
            model.freeze(start);
            model.run(given.yaw, given.set, path);
            for (int k = 0; k < model.count; k++) {
                if (path.miss[k] > 0.0) {
                    return true;
                }
            }
            return false;
        }

        private void follow(Result from) {
            base = from;
            allow();
        }

        private void allow() {
            if (base == null) {
                return;
            }
            model.known(base.yaws, 0, 0);
            model.run(base.yaw, base.set, next);
            model.known(base.yaws, open, shut);
            double[] spare = new double[model.count];
            for (int k = 0; k < model.count; k++) {
                if (next.miss[k] <= 0.0 || next.miss[k] >= HAIR) {
                    continue;
                }
                double asked = next.miss[k] + SETTLED;
                double most = model.margin(k) - PlanCalmModel.HAIR;
                spare[k] = asked <= most || !movable(k) ? asked : most;
            }
            model.shift(spare, -1.0);
            model.run(yaw, set, path);
        }

        private boolean movable(int k) {
            if (model.end(k) <= open) {
                return false;
            }
            double[] slope = new double[n];
            model.slope(k, next, slope, new double[n], open);
            for (int t = open; t < shut; t++) {
                if (slope[t] != 0.0) {
                    return true;
                }
            }
            return false;
        }

        private void wind(int from) {
            double turns = from <= 0 || from >= n ? 0.0 : 360.0 * Math.rint((yaw[from - 1] - yaw[from]) / 360.0);
            for (int t = from; turns != 0.0 && t < n; t++) {
                yaw[t] += turns;
            }
        }

        private void window(Random random, Result from) {
            double[] rough = new double[n + 1];
            double was = 0.0;
            for (int t = 0; t < n; t++) {
                double turn = from.yaw[t] - (t == 0 ? origin.yaw : from.yaw[t - 1]);
                rough[t + 1] = rough[t] + SPREAD + Math.abs(turn - was) + Math.max(0.0, Math.abs(turn) - FLICK) * JERK_PER_POINT / FLICK_PER_POINT;
                was = turn;
            }
            double at = random.nextDouble() * rough[n];
            int middle = 0;
            while (middle < n - 1 && rough[middle + 1] < at) {
                middle++;
            }
            int size = WINDOW / 2 + random.nextInt(WINDOW);
            open = Math.max(0, Math.min(n - size, middle - random.nextInt(size)));
            shut = Math.min(n, open + size);
        }

        void run(int seed) {
            Random random = new Random(97L * seed + 13L);
            Result known = lead.get();
            if (now == null || idle > IDLE) {
                now = known.set == null || random.nextInt(3) == 0 ? given : known;
                place = start;
                idle = 0;
                dared = NONE;
            }
            boolean windowed = exact;
            if (windowed && known.set != null && known.score < now.score - SAME) {
                now = known;
                place = null;
                dared = NONE;
            }
            Result from = seed < CHAINS.length && !windowed ? given : now;
            if (windowed) {
                window(random, from);
            }
            double[][] around = place != null && from == now && random.nextBoolean() ? place : start;
            yaw = from.yaw.clone();
            set = from.set.clone();
            model.forget();
            model.freeze(around);
            model.run(yaw, set, path);
            if (windowed) {
                follow(from);
            }
            way = new int[n];
            rise = new int[n];
            this.least = new double[n];
            boolean early = seed < RAMP_FIRST;
            if (seed >= CHAINS.length && (early || !windowed || seed % 3 != 0)) {
                if (!early && random.nextInt(HOLDS) == 0) {
                    hold(random);
                }
                if (RAMPS <= 0 || !early && random.nextInt(RAMPS) != 0 || !evened(random)) {
                    rekey(random);
                }
            }
            tried.incrementAndGet();
            Weights[] chain = CHAINS[seed < CHAINS.length ? seed : random.nextInt(CHAINS.length)];
            for (Weights w : chain) {
                solve(w, STEPS);
            }
            idle++;
            if (path.missed >= CLOSE) {
                return;
            }
            close.incrementAndGet();
            double score = own();
            for (int round = 0; round < MERGES && score < now.score + MERGE_WORTH; round++) {
                double[] was = yaw;
                int[] ways = way;
                int[] rises = rise;
                double[] leasts = least;
                if (!settle(random) && !merge(random)) {
                    break;
                }
                solve(chain[chain.length - 1], STEPS);
                double merged = path.missed < CLOSE ? own() : NONE;
                if (merged >= score) {
                    yaw = was;
                    way = ways;
                    rise = rises;
                    least = leasts;
                    model.run(yaw, set, path);
                    continue;
                }
                score = merged;
            }
            double heat = HEAT * Math.max(0.0, (until - clock.getAsLong()) / (double) whole);
            if (score < now.score - heat * Math.log(1.0 - random.nextDouble())) {
                idle = score < now.score - SAME ? 0 : idle;
                Result kept = new Result();
                kept.score = score;
                kept.yaw = yaw.clone();
                kept.set = set.clone();
                if (!windowed) {
                    now = kept;
                    place = new double[][]{path.place[0].clone(), path.place[1].clone()};
                }
            }
            if (score < Math.min(known.score, windowed ? NONE : dared) - SAME) {
                dared = score;
                Weights last = chain[chain.length - 1];
                Result out = land(last);
                for (int join = 0; windowed && out != null && out != lead.get() && join < JOINS && !spent(); join++) {
                    Result other = lead.get();
                    if (other.set == null) {
                        break;
                    }
                    double[] own = yaw;
                    int[] ownSet = set;
                    yaw = other.yaw.clone();
                    set = other.set.clone();
                    System.arraycopy(ownSet, open, set, open, shut - open);
                    double turns = open == 0 ? 0.0 : 360.0 * Math.rint((own[open] - yaw[open - 1]) / 360.0);
                    for (int t = open; t < shut; t++) {
                        yaw[t] = own[t] - turns;
                    }
                    wind(shut);
                    model.forget();
                    model.freeze(start);
                    model.run(other.yaw, other.set, path);
                    follow(other);
                    solve(last, STEPS);
                    if (path.missed >= CLOSE || own() >= other.score - SAME) {
                        break;
                    }
                    out = land(last);
                }
            }
        }

        private double[] flicked;

        double lay(double[] turned, int[] pressed, double[] flicks, int from, int to) {
            Result basis = lead.get().set == null ? given : lead.get();
            open = from;
            shut = to;
            flicked = flicks;
            double[][] around = basis == given ? start : placed(basis.played);
            double best = NONE;
            double closest = NONE;
            for (int i = 0; i < WINDOW_TURNS.length && best == NONE && !spent(); i++) {
                boolean shaped = WINDOW_TURNS[i] > 0;
                yaw = basis.yaw.clone();
                set = basis.set.clone();
                model.forget();
                model.freeze(around);
                model.run(yaw, set, path);
                follow(basis);
                yaw = turned.clone();
                set = pressed.clone();
                model.run(yaw, set, path);
                way = new int[n];
                rise = new int[n];
                least = new double[n];
                double before = 0.0;
                for (int t = 0; shaped && t < shut; t++) {
                    double turn = turned[t] - flicks[t] - (t == 0 ? origin.yaw : turned[t - 1] - flicks[t - 1]);
                    if (t >= open) {
                        way[t] = Math.abs(turn) < 0.3 ? STILL : turn > 0.0 ? 1 : -1;
                        rise[t] = t == 0 || turn * before <= 0.0 || Math.abs(turn - before) < 0.6 ? 0 : turn > before ? 1 : -1;
                    }
                    before = turn;
                }
                Weights[] chain = CHAINS[Math.abs(WINDOW_TURNS[i]) - 1];
                for (Weights w : chain) {
                    solve(w, LAYS);
                }
                Weights last = chain[chain.length - 1];
                for (int again = 0; again < AGAIN && path.missed >= CLOSE && path.missed < 0.2; again++) {
                    model.freeze(path.place);
                    model.hold(path);
                    allow();
                    solve(last, LAYS);
                    model.held = null;
                    model.run(yaw, set, path);
                }
                if (path.missed < closest) {
                    closest = path.missed;
                    this.closest = new double[][]{path.thrust[0].clone(), path.thrust[1].clone()};
                }
                if (path.missed >= CLOSE) {
                    if (path.missed > HOPELESS) {
                        break;
                    }
                    continue;
                }
                best = own();
                if (best < lead.get().score - SAME) {
                    land(last);
                }
            }
            flicked = null;
            return best == NONE ? -closest : best;
        }

        private double[][] placed(FastPlayer[] played) {
            double[][] out = new double[2][n + 1];
            for (int t = 0; t <= n; t++) {
                out[0][t] = played[t].posX;
                out[1][t] = played[t].posZ;
            }
            return out;
        }

        private double[] calmed(double[] u) {
            if (flicked == null) {
                return u;
            }
            double[] out = u.clone();
            for (int t = 0; t < n; t++) {
                out[t] -= flicked[t];
            }
            return out;
        }

        private final int[] WINDOW_TURNS = shapes(System.getProperty("pkc.convex.windowShapes", "1,3,-2"));

        private final int AGAIN = Integer.getInteger("pkc.convex.again", 2);
        private final boolean KEEPING = Boolean.parseBoolean(System.getProperty("pkc.convex.holds", "true"));

        double[][] closest;

        double lay(double[] turned, int[] pressed) {
            double best = NONE;
            double least = NONE;
            for (int way = 0; way < TURNS.length; way++) {
                boolean shaped = TURNS[way] > 0;
                if (!shaped && best < NONE) {
                    break;
                }
                double[] got = laid(turned, pressed, CHAINS[Math.abs(TURNS[way]) - 1], shaped);
                best = Math.min(best, got[0]);
                if (got[0] == NONE && got[1] > HOPELESS) {
                    way = TURNS.length;
                }
                if (got[1] < least) {
                    least = got[1];
                    closest = new double[][]{path.thrust[0].clone(), path.thrust[1].clone()};
                }
            }
            return best == NONE ? -least : best;
        }

        private final double HOPELESS = Double.parseDouble(System.getProperty("pkc.convex.hopeless", "0.02"));
        private final int[] TURNS = shapes(System.getProperty("pkc.convex.shapes", "1,3,-2"));
        private final int LAYS = Integer.getInteger("pkc.convex.steps", 16);

        private int[] shapes(String text) {
            String[] parts = text.split(",");
            int[] out = new int[parts.length];
            for (int i = 0; i < out.length; i++) {
                out[i] = Integer.parseInt(parts[i]);
            }
            return out;
        }

        private double[] laid(double[] turned, int[] pressed, Weights[] chain, boolean shaped) {
            yaw = turned.clone();
            set = pressed.clone();
            model.forget();
            model.freeze(start);
            if (exact) {
                follow(given);
            } else {
                model.run(yaw, set, path);
            }
            if (OWN_WALLS > 0.0 && path.missed >= CLOSE) {
                double missed = path.missed;
                double[][] now = {path.place[0].clone(), path.place[1].clone()};
                model.freeze(now);
                model.run(yaw, set, path);
                if (path.missed < OWN_WALLS * missed) {
                    moved++;
                } else {
                    model.freeze(start);
                }
                if (exact) {
                    follow(given);
                } else {
                    model.run(yaw, set, path);
                }
            }
            way = new int[n];
            rise = new int[n];
            least = new double[n];
            double before = 0.0;
            for (int t = 0; shaped && t < n; t++) {
                double turn = turned[t] - (t == 0 ? origin.yaw : turned[t - 1]);
                way[t] = Math.abs(turn) < 0.3 ? STILL : turn > 0.0 ? 1 : -1;
                rise[t] = t == 0 || turn * before <= 0.0 || Math.abs(turn - before) < 0.6 ? 0 : turn > before ? 1 : -1;
                before = turn;
            }
            for (Weights w : chain) {
                solve(w, LAYS);
            }
            Weights last = chain[chain.length - 1];
            for (int again = 0; again < AGAIN && path.missed >= CLOSE && path.missed < 0.2; again++) {
                model.freeze(path.place);
                if (KEEPING) {
                    model.hold(path);
                }
                solve(last, LAYS);
                model.held = null;
                model.run(yaw, set, path);
            }
            if (path.missed >= CLOSE) {
                return new double[]{NONE, path.missed};
            }
            double score = own();
            if (score < lead.get().score - SAME) {
                land(last);
            }
            return new double[]{score, path.missed};
        }

        private final double OWN_WALLS = Double.parseDouble(System.getProperty("pkc.convex.walls", "0.95"));
        int moved;

        private boolean evened(Random random) {
            double[] known = yaw;
            int[] pressed = set;
            double[][] thrust = {path.thrust[0].clone(), path.thrust[1].clone()};
            double far = Math.pow(10.0, RAMP_FAR + 2.0 * random.nextDouble());
            double least = NONE;
            double[] turned = null;
            int[] picked = null;
            for (int look = 0; look < RAMP_LOOKS && !spent(); look++) {
                yaw = known.clone();
                set = pressed.clone();
                if (!ramp.lay(origin.yaw, PlanKeysRamp.roughest(origin.yaw, led, known, open, shut, random), open, shut, yaw, set, thrust, random)) {
                    continue;
                }
                model.run(yaw, set, path);
                double cost = own() + far * path.missed;
                if (cost < least) {
                    least = cost;
                    turned = yaw;
                    picked = set;
                }
            }
            yaw = turned == null ? known : turned;
            set = turned == null ? pressed : picked;
            model.run(yaw, set, path);
            return turned != null;
        }

        private int[] keys() {
            int[] out = new int[n];
            for (int t = 0; t < n; t++) {
                out[t] = given.keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, set[t]);
            }
            return out;
        }

        private double own() {
            return RouteStyle.ON ? RouteStyle.whole(origin.yaw, origin.turnRate, yaw, keys(), path.place) : score(origin.yaw, yaw, path.place) + seam(origin, yaw);
        }

        private double against(int t, double turn) {
            return way[t] == STILL ? turn : way[t] * turn < least[t] ? turn - way[t] * least[t] : 0.0;
        }

        private boolean hold(Random random) {
            int seen = 0;
            int at = -1;
            int before = -1;
            int last = -1;
            for (int from = open; from < shut; from++) {
                if (Math.abs(u(from) - u(from - 1)) <= WatchScore.VISIBLE_DEG) {
                    continue;
                }
                if (last < 0 || (u(from) - u(from - 1)) * (u(last) - u(last - 1)) < 0.0) {
                    if (last >= 0 && from - last < WatchScore.LONG_HOLD_TICKS && random.nextInt(++seen) == 0) {
                        at = from;
                        before = last;
                    }
                    last = from;
                }
            }
            if (at < 0) {
                return false;
            }
            int sign = u(before) > u(before - 1) ? 1 : -1;
            int ticks = 1 + random.nextInt(LONGEST_WAIT);
            way = way.clone();
            if (random.nextBoolean()) {
                Arrays.fill(way, at, Math.min(shut, at + ticks), sign);
            } else {
                least = least.clone();
                Arrays.fill(way, Math.max(open, before - ticks), before, sign);
                Arrays.fill(least, Math.max(open, before - ticks), before, SEEN);
            }
            return true;
        }

        private boolean settle(Random random) {
            int kind = random.nextInt(5);
            return kind == 0 && still(random) || kind == 1 && even(random) || kind > 1 && kind < 4 && hold(random);
        }

        private boolean even(Random random) {
            double[] turn = new double[n];
            for (int t = 0; t < n; t++) {
                turn[t] = u(t) - u(t - 1);
            }
            int seen = 0;
            int at = -1;
            int until = -1;
            for (int from = open; from < shut; ) {
                int to = from + 1;
                while (to < shut && turn[to] * turn[from] > 0.0) {
                    to++;
                }
                if (WatchScore.dips(turn, from, to) > 0 && random.nextInt(++seen) == 0) {
                    at = from;
                    until = to;
                }
                from = to;
            }
            if (at < 0) {
                return false;
            }
            int peak = at;
            for (int t = at; t < until; t++) {
                peak = Math.abs(turn[t]) > Math.abs(turn[peak]) ? t : peak;
            }
            int sign = turn[at] > 0.0 ? 1 : -1;
            rise = rise.clone();
            for (int t = at + 1; t < until; t++) {
                rise[t] = t <= peak ? sign : -sign;
            }
            return true;
        }

        private boolean still(Random random) {
            int seen = 0;
            int at = -1;
            int until = -1;
            for (int from = open; from < shut; ) {
                int to = from;
                double most = 0.0;
                while (to < shut && way[to] != STILL && Math.abs(u(to) - u(to - 1)) < SLOW) {
                    most = Math.max(most, Math.abs(u(to) - u(to - 1)));
                    to++;
                }
                if (most > WatchScore.VISIBLE_DEG && random.nextInt(++seen) == 0) {
                    at = from;
                    until = to;
                }
                from = to + 1;
            }
            if (at < 0) {
                return false;
            }
            way = way.clone();
            Arrays.fill(way, at, until, STILL);
            return true;
        }

        private boolean merge(Random random) {
            int[] sign = new int[n];
            int last = 0;
            for (int t = 0; t < n; t++) {
                double d = yaw[t] - (t == 0 ? origin.yaw : yaw[t - 1]);
                sign[t] = Math.abs(d) > WatchScore.VISIBLE_DEG ? d > 0.0 ? 1 : -1 : last;
                last = sign[t];
            }
            int at = -1;
            int until = -1;
            double least = NONE;
            for (int from = open; from < shut; ) {
                int to = from + 1;
                while (to < shut && sign[to] == sign[from]) {
                    to++;
                }
                double mass = Math.abs(yaw[to - 1] - (from == 0 ? origin.yaw : yaw[from - 1])) * (0.3 + random.nextDouble());
                if (sign[from] != 0 && mass < least) {
                    least = mass;
                    at = from;
                    until = to;
                }
                from = to;
            }
            if (at < 0 || at == open && until == shut) {
                return false;
            }
            way = sign;
            this.least = new double[n];
            Arrays.fill(way, at, until, -sign[at]);
            return true;
        }

        private Result land(Weights w) {
            model.freeze(path.place);
            model.firm();
            model.hold(path);
            cells.remember();
            allow();
            for (int turn = 0; turn < LAND_TURNS && !spent(); turn++) {
                solve(w, 12);
                if (path.missed > CLOSE) {
                    return null;
                }
                Result out = new Result();
                out.keys = new int[n];
                out.yaws = new float[n];
                for (int t = 0; t < n; t++) {
                    out.keys[t] = given.keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, set[t]);
                    out.yaws[t] = (float) yaw[t];
                }
                FastPlayer[] played = exact ? rounded(out) : play(out.keys, out.yaws);
                if (played[n] != null && goal.reached(played[n]) && model.breaks(played) == 0) {
                    landed.incrementAndGet();
                    out.score = score(origin, out.yaws, out.keys, played);
                    out.yaw = exact ? realised(out.yaws) : yaw.clone();
                    out.set = set.clone();
                    out.played = played;
                    for (Result known = lead.get(); out.score < known.score; known = lead.get()) {
                        if (lead.compareAndSet(known, out)) {
                            home.landed = home.landed == NONE ? out.score : home.landed;
                            gained(out.score);
                            moved(out.score / known.score);
                            WaveRoute.lead(out.score, w == TASTED ? "T" : w == TASTED_LOOK ? "L" : "e");
                            break;
                        }
                    }
                    return out;
                }
                if (exact) {
                    model.guards(path);
                } else {
                    model.learn(played, path);
                }
                model.tighten(played, path);
            }
            return null;
        }

        private double[] realised(float[] yaws) {
            double[] real = new double[n];
            for (int t = 0; t < n; t++) {
                real[t] = yaw[t] + PlanCalm.wrap(yaws[t] - yaw[t]);
            }
            return real;
        }

        private FastPlayer[] rounded(Result out) {
            for (int t = 0; t < n; t++) {
                out.yaws[t] = (float) (base.yaws[t] + PlanCalm.wrap(yaw[t] - base.yaw[t]));
            }
            model.track(out.yaws, set, path, open);
            int[] moved = new int[n];
            FastPlayer[] played = null;
            for (int i = 0; i < CELL_TURNS && !spent(); i++) {
                model.known(out.yaws, 0, 0);
                model.run(yaw, set, next);
                int changes = cells.fix(out.yaws, played, next, moved);
                if (played != null && changes == 0) {
                    break;
                }
                played = play(out.keys, out.yaws);
                if (played[n] != null && goal.reached(played[n]) && model.breaks(played) == 0) {
                    break;
                }
            }
            model.known(base.yaws, open, shut);
            return played == null ? play(out.keys, out.yaws) : played;
        }

        private double[] unwrapped(float[] yaws) {
            double[] out = new double[n];
            double at = origin.yaw;
            for (int t = 0; t < n; t++) {
                at += PlanCalm.wrap(yaws[t] - at);
                out[t] = at;
            }
            return out;
        }

        private Look look(double[] u, PlanCalmModel.Path along, int from, int to) {
            RunGroup.check();
            if (RouteStyle.ON) {
                return new Look(along.place, n);
            }
            int first = Math.max(0, from - LOOK_PAD);
            int last = Math.min(n, to + LOOK_PAD);
            int size = last - first;
            if (seenYaw.length < size) {
                seenYaw = new double[size];
                walked = new double[2][size + 1];
            }
            walk(along.place, first, last, walked);
            System.arraycopy(u, first, seenYaw, 0, size);
            HeadingBand old = freeBand;
            freeBand = null;
            return new Look(HeadingBand.of(walked[0], walked[1], seenYaw, size, old), first);
        }

        private double[] seenYaw = new double[0];
        private double[][] walked;
        private HeadingBand freeBand;
        private BandQp.Factor factor;

        private void drop(Look look) {
            if (look != null && look.band != null) {
                freeBand = look.band;
            }
        }

        private Look look(double[] u, PlanCalmModel.Path along) {
            return look(u, along, seen(), Math.min(n, shut + SEEN_AFTER));
        }

        private int seen() {
            return Math.max(0, open - SEEN_BEFORE);
        }

        private double outside(Weights w) {
            if (open == 0 && shut == n) {
                return 0.0;
            }
            Look band = w.heading > 0.0 ? look(yaw, path, 0, n) : null;
            double sum = 0.0;
            for (int t = 0; t < n; t++) {
                if (t < open || t >= shut + STENCILS.length - 1) {
                    double d = u(t) - u(t - 1);
                    double d1 = t >= 1 ? u(t - 1) - u(t - 2) : led;
                    double d2 = t >= 2 ? u(t - 2) - u(t - 3) : 0.0;
                    sum += w.travel * psi(d, w.norm, 0);
                    sum += t >= 1 || led != 0.0 ? w.accel * psi(d - d1, w.norm, 1) : 0.0;
                    sum += t >= 2 ? w.jerk * psi(d - 2.0 * d1 + d2, w.norm, 2) : 0.0;
                }
                if (band != null && (t < seen() || t >= shut + SEEN_AFTER)) {
                    sum += w.heading * band.cost(t, yaw[t]);
                }
            }
            drop(band);
            return sum;
        }

        private double u(int t) {
            return t < 0 ? origin.yaw : yaw[t];
        }

        private double cost(double[] u, Weights w, Look band) {
            RunGroup.check();
            u = calmed(u);
            double sum = 0.0;
            for (int t = seen(); band != null && t < Math.min(n, shut + SEEN_AFTER); t++) {
                sum += w.heading * band.cost(t, u[t]);
            }
            double d1 = open >= 1 ? u[open - 1] - (open == 1 ? origin.yaw : u[open - 2]) : led;
            double d2 = open >= 2 ? u[open - 2] - (open == 2 ? origin.yaw : u[open - 3]) : 0.0;
            for (int t = open; t < Math.min(n, shut + STENCILS.length - 1); t++) {
                double d = u[t] - (t == 0 ? origin.yaw : u[t - 1]);
                sum += w.travel * psi(d, w.norm, 0);
                sum += t >= 1 || led != 0.0 ? w.accel * psi(d - d1, w.norm, 1) : 0.0;
                sum += t >= 2 ? w.jerk * psi(d - 2.0 * d1 + d2, w.norm, 2) : 0.0;
                double over = Math.max(0.0, Math.abs(d) - FLICK);
                sum += 0.5 * STEEP * over * over;
                double wrong = against(t, d);
                sum += 0.5 * AGAINST * wrong * wrong;
                sum += t >= 1 && rise[t] * (d - d1) < 0.0 ? 0.5 * AGAINST * (d - d1) * (d - d1) : 0.0;
                d2 = d1;
                d1 = d;
            }
            return sum;
        }

        private void assemble(double[] u, Weights w, Look band, double[][] h, double[] g) {
            u = calmed(u);
            double d1 = open >= 1 ? u[open - 1] - (open == 1 ? origin.yaw : u[open - 2]) : led;
            double d2 = open >= 2 ? u[open - 2] - (open == 2 ? origin.yaw : u[open - 3]) : 0.0;
            for (int t = open; t < Math.min(n, shut + STENCILS.length - 1); t++) {
                double d = u[t] - (t == 0 ? origin.yaw : u[t - 1]);
                term(h, g, t, STENCILS[0], d, w.travel * bend(d, w.norm, 0));
                if (t >= 1 || led != 0.0) {
                    term(h, g, t, STENCILS[1], d - d1, w.accel * bend(d - d1, w.norm, 1));
                }
                if (t >= 2) {
                    term(h, g, t, STENCILS[2], d - 2.0 * d1 + d2, w.jerk * bend(d - 2.0 * d1 + d2, w.norm, 2));
                }
                if (Math.abs(d) > FLICK) {
                    term(h, g, t, STENCILS[0], d - Math.signum(d) * FLICK, STEEP);
                }
                double wrong = against(t, d);
                if (wrong != 0.0) {
                    term(h, g, t, STENCILS[0], wrong, AGAINST);
                }
                if (t >= 1 && rise[t] * (d - d1) < 0.0) {
                    term(h, g, t, STENCILS[1], d - d1, AGAINST);
                }
                if (band != null) {
                    double off = band.excess(t, u[t]);
                    if (off != 0.0 && t < shut) {
                        double q = w.heading * band.bend(t, off);
                        h[t - open][0] += q;
                        g[t - open] += q * off;
                    }
                }
                d2 = d1;
                d1 = d;
            }
        }

        private void term(double[][] h, double[] g, int t, double[] stencil, double value, double q) {
            for (int x = Math.max(0, t - shut + 1); x < stencil.length && x <= t - open; x++) {
                g[t - x - open] += q * value * stencil[x];
                for (int y = x; y < stencil.length && y <= t - open; y++) {
                    h[t - x - open][y - x] += q * stencil[x] * stencil[y];
                }
            }
        }

        private int behind(int k) {
            int late = model.end(k) - shut - SOON;
            return late < 0 ? -1 : 2 * KINDS * 2 * (late / SOON) + 2 * KINDS * model.axis[k] + 2 * model.kind[k] + (model.sign[k] > 0.0 ? 1 : 0);
        }

        private void solve(Weights w, int steps) {
            damping = 1.0e-3;
            model.run(yaw, set, path);
            drop(facing);
            facing = w.heading > 0.0 ? look(yaw, path) : null;
            reached = cost(yaw, w, facing);
            entry = yaw;
            double beside = outside(w);
            for (int step = 0; step < steps && !spent(); step++) {
                fresh(shut - open);
                assemble(yaw, w, facing, bands, grads);
                tightest();
                rows();
                double before = reached;
                double missed = path.missed;
                boolean moved = false;
                for (int tries = 0; tries < TRIES && !moved; tries++, damping *= 6.0) {
                    factor = BandQp.factor(bands, damping, factor);
                    moved = along(w, BandQp.solve(factor, grads, lines, bounds, CAP), missed);
                }
                damping = Math.max(1.0e-6, damping / 18.0);
                if (!moved || missed < SETTLED && before - reached < GAIN * Math.max(1.0, beside + reached)) {
                    return;
                }
            }
        }

        private void fresh(int size) {
            if (grads == null || grads.length != size) {
                bands = new double[size][BandQp.BAND + 1];
                grads = new double[size];
                pool.clear();
            } else {
                for (double[] line : bands) {
                    Arrays.fill(line, 0.0);
                }
                Arrays.fill(grads, 0.0);
            }
            if (slope == null) {
                slope = new double[n];
                pull = new double[n];
            }
            lines.clear();
            bounds.clear();
        }

        private void tightest() {
            Arrays.fill(tightest, -1);
            for (int k = 0; k < model.count; k++) {
                int at = behind(k);
                if (at >= 0 && (tightest[at] < 0 || path.miss[k] > path.miss[tightest[at]])) {
                    tightest[at] = k;
                }
            }
        }

        private void rows() {
            for (int k = 0; k < model.count; k++) {
                if (path.miss[k] < -NEAR || model.end(k) <= open || behind(k) >= 0 && tightest[behind(k)] != k) {
                    continue;
                }
                model.slope(k, path, slope, pull, open);
                if (lines.size() == pool.size()) {
                    pool.add(new double[grads.length]);
                }
                double[] line = pool.get(lines.size());
                if (turned(line)) {
                    lines.add(line);
                    bounds.add(path.miss[k]);
                }
            }
        }

        private boolean turned(double[] line) {
            boolean moves = false;
            for (int t = 0; t < line.length; t++) {
                line[t] = -slope[open + t];
                moves |= line[t] != 0.0;
            }
            return moves;
        }

        private boolean along(Weights w, double[] move, double missed) {
            double alpha = 1.0;
            for (int line = 0; line < LINE_STEPS; line++, alpha *= LINE_SHRINK) {
                double[] u = spare == null ? new double[n] : spare;
                spare = u;
                System.arraycopy(yaw, 0, u, 0, n);
                for (int t = 0; t < move.length; t++) {
                    u[open + t] += alpha * move[t];
                }
                model.run(u, set, next, path, open);
                Look to = w.heading <= 0.0 ? null : RouteStyle.ON ? facing : look(u, next);
                double cost = cost(u, w, to);
                boolean lands = next.missed < SETTLED && missed < SETTLED && cost < reached - 1.0e-9;
                if (lands || missed >= SETTLED && next.missed < (1.0 - 0.3 * alpha) * missed) {
                    spare = yaw == entry ? null : yaw;
                    yaw = u;
                    reached = cost;
                    if (facing != to) {
                        drop(facing);
                    }
                    facing = to;
                    PlanCalmModel.Path was = path;
                    path = next;
                    next = was;
                    return true;
                }
                if (to != facing) {
                    drop(to);
                }
            }
            return false;
        }

        private void rekey(Random random) {
            int wide = shut - open;
            int size = Math.max(4, (int) (wide * (0.2 + 0.9 * random.nextDouble())));
            int first = open + random.nextInt(wide + size / 2) - size / 2;
            int last = Math.min(shut, first + size);
            first = Math.max(open, first);
            double taste = TASTE * random.nextDouble();
            double strict = POINT ? Math.pow(10.0, 1.2 * random.nextDouble() - 0.7) : 0.05 + 0.4 * random.nextDouble();
            double weak = POINT ? Math.pow(10.0, 1.5 + 1.5 * random.nextDouble()) : 40.0 + 160.0 * random.nextDouble();
            double reverse = Math.pow(10.0, REVERSE * random.nextDouble());
            boolean styled = KEYED && random.nextInt(4) != 0;
            if (styled) {
                taste = 1.2 * random.nextDouble() * random.nextDouble();
                strict = Math.pow(10.0, 1.5 * random.nextDouble() - 2.3);
                weak = Math.pow(10.0, 1.6 * random.nextDouble() + 0.2);
                reverse = 2.0 * random.nextDouble();
            }
            Look band = look(yaw, path, 0, n);
            double[][] at = new double[n][];
            double[][] price = new double[n][];
            int[][] sets = new int[n][];
            for (int t = 0; t < n; t++) {
                options(t, t >= first && t < last, random, taste, strict, weak, band, at, price, sets, styled);
                cheapest(t, at, price, sets);
            }
            choose(at, price, sets, reverse, styled);
            drop(band);
        }

        private void options(int t, boolean open, Random random, double taste, double strict, double weak, Look band,
                             double[][] at, double[][] price, int[][] sets, boolean styled) {
            boolean fast = t == 0 ? model.sprintsAtStart : (PlanCalmModel.SETS[set[t - 1]] & PlanCalmModel.W) != 0;
            double size = Far.of(path.thrust[0][t], path.thrust[1][t]);
            if (!open) {
                at[t] = new double[]{yaw[t]};
                price[t] = new double[1];
                sets[t] = new int[]{set[t]};
                return;
            }
            if (size == 0.0) {
                int count = (int) (360.0 / FREE_STEP);
                at[t] = new double[count];
                price[t] = new double[count];
                sets[t] = new int[count];
                Arrays.fill(sets[t], set[t]);
                for (int i = 0; i < count; i++) {
                    at[t][i] = yaw[t] + i * FREE_STEP;
                }
                return;
            }
            double heads = Angles.deg(Math.atan2(-path.thrust[0][t], path.thrust[1][t]));
            int count = PlanCalmModel.STILL * SLACK.length;
            at[t] = new double[count];
            price[t] = new double[count];
            sets[t] = new int[count];
            for (int s = 0; s < PlanCalmModel.STILL; s++) {
                model.thrust(t, 0.0, s, fast, v);
                double own = Far.of(v[0], v[1]);
                double side = Angles.deg(Math.atan2(-v[0], v[1]));
                double cost = taste * random.nextDouble() + weak * Math.abs(own - size) / size;
                for (int i = 0; i < SLACK.length; i++) {
                    int slot = s * SLACK.length + i;
                    at[t][slot] = heads - side + SLACK[i];
                    double look = yaw[t] + PlanCalm.wrap(at[t][slot] - yaw[t]);
                    double off = band.excess(t, look);
                    price[t][slot] = cost + strict * Math.abs(SLACK[i]) + (styled ? RouteStyle.AWAY_WORTH * Math.abs(off) : POINT ? OFF * Math.abs(off) : band.weight(t) * off * off / LOOK_SCALE);
                    sets[t][slot] = s;
                }
            }
        }

        private void cheapest(int t, double[][] at, double[][] price, int[][] sets) {
            int count = price[t].length;
            if (count <= MOST) {
                return;
            }
            double[] sorted = price[t].clone();
            Arrays.sort(sorted);
            double bar = sorted[MOST];
            if (bar == sorted[0]) {
                return;
            }
            int kept = 0;
            for (int i = 0; i < count && kept < MOST; i++) {
                if (price[t][i] < bar) {
                    at[t][kept] = at[t][i];
                    price[t][kept] = price[t][i];
                    sets[t][kept++] = sets[t][i];
                }
            }
            kept = Math.max(1, kept);
            at[t] = Arrays.copyOf(at[t], kept);
            price[t] = Arrays.copyOf(price[t], kept);
            sets[t] = Arrays.copyOf(sets[t], kept);
        }

        private double turned(int t, double d) {
            double a = Math.abs(d);
            return RouteStyle.SQUARE * d * d + RouteStyle.TRAVEL * a + RouteStyle.HEAVY_WORTH * Math.max(0.0, a - RouteStyle.HEAVY)
                    + Math.max(0.0, a - FLICK) + (way[t] * d < 0.0 ? 0.05 * a : 0.0);
        }

        private void opens(double[] at, double[] price, double[][] worth, double[][] turn, double reverse, boolean styled) {
            for (int j = 0; j < at.length; j++) {
                double d = PlanCalm.wrap(at[j] - origin.yaw);
                double far = Math.abs(d);
                turn[j][0] = d;
                worth[j][0] = styled ? price[j] + turned(0, d) + (led != 0.0 ? eased(led, d, reverse) : 0.0)
                        : price[j] + (way[0] * d < 0.0 ? WRONG : TRAVEL) * far + STEEP * Math.max(0.0, far - FLICK) + (led != 0.0 ? plain(led, d, reverse) : 0.0);
            }
        }

        private double[][] room(double[][][] kept, int which, int rows, int width) {
            double[][] out = kept[which];
            if (out == null || out.length < rows || out[0].length < width) {
                out = new double[rows + 4][width + 4];
                kept[which] = out;
            }
            return out;
        }

        private double eased(double was, double d, double reverse) {
            double change = d - was;
            return RouteStyle.JERK * change * change + RouteStyle.CHANGE * Math.abs(change)
                    + (d * was < 0.0 ? reverse * Math.min(1.0, Math.min(Math.abs(d), Math.abs(was)) / 2.0) : 0.0);
        }

        private double plain(double was, double d, double reverse) {
            return Math.abs(d - was) + (d * was < 0.0 ? reverse : 0.0);
        }

        private int eased(double[] worth, double[] turn, int count, double d, double reverse) {
            double least = NONE;
            int best = 0;
            for (int k = 0; k < count; k++) {
                double change = d - turn[k];
                double cost = worth[k] + RouteStyle.JERK * change * change + RouteStyle.CHANGE * Math.abs(change);
                if (cost < least) {
                    cost += d * turn[k] < 0.0 ? reverse * Math.min(1.0, Math.min(Math.abs(d), Math.abs(turn[k])) / 2.0) : 0.0;
                    if (cost < least) {
                        least = cost;
                        best = k;
                    }
                }
            }
            return best;
        }

        private int plain(double[] worth, double[] turn, int count, double d, double reverse) {
            double least = NONE;
            int best = 0;
            for (int k = 0; k < count; k++) {
                double cost = worth[k] + plain(turn[k], d, reverse);
                if (cost < least) {
                    least = cost;
                    best = k;
                }
            }
            return best;
        }

        private void choose(double[][] at, double[][] price, int[][] sets, double reverse, boolean styled) {
            RunGroup.check();
            double[][] worth = room(worths, 0, at[0].length, 1);
            double[][] turn = room(turns, 0, at[0].length, 1);
            opens(at[0], price[0], worth, turn, reverse, styled);
            for (int t = 1; t < n; t++) {
                int from = at[t - 1].length;
                int to = at[t].length;
                int before = t == 1 ? 1 : at[t - 2].length;
                double[][] sum = room(worths, t % 2, to, from);
                double[][] turned = room(turns, t % 2, to, from);
                if (backs[t] == null || backs[t].length < to || backs[t][0].length < from) {
                    backs[t] = new int[to][from];
                }
                for (int j = 0; j < to; j++) {
                    for (int i = 0; i < from; i++) {
                        double d = PlanCalm.wrap(at[t][j] - at[t - 1][i]);
                        int best = styled ? eased(worth[i], turn[i], before, d, reverse) : plain(worth[i], turn[i], before, d, reverse);
                        double was = turn[i][best];
                        turned[j][i] = d;
                        backs[t][j][i] = best;
                        sum[j][i] = price[t][j] + (styled ? worth[i][best] + eased(was, d, reverse) + turned(t, d) + RouteStyle.switches(PlanCalmModel.SETS[sets[t - 1][i]], PlanCalmModel.SETS[sets[t][j]])
                                : worth[i][best] + plain(was, d, reverse) + (way[t] * d < 0.0 ? WRONG : TRAVEL) * Math.abs(d) + STEEP * Math.max(0.0, Math.abs(d) - FLICK));
                    }
                }
                worth = sum;
                turn = turned;
            }
            int i = 0;
            int j = 0;
            int before = n == 1 ? 1 : at[n - 2].length;
            for (int b = 0; b < at[n - 1].length; b++) {
                for (int a = 0; a < before; a++) {
                    if (worth[b][a] < worth[j][i]) {
                        i = a;
                        j = b;
                    }
                }
            }
            int[] pick = new int[n];
            for (int t = n - 1; t >= 0; t--) {
                pick[t] = j;
                if (t > 0) {
                    int older = backs[t][j][i];
                    j = i;
                    i = older;
                }
            }
            double running = origin.yaw;
            for (int t = 0; t < n; t++) {
                running += PlanCalm.wrap(at[t][pick[t]] - running);
                yaw[t] = running;
                set[t] = sets[t][pick[t]];
            }
        }
    }
}

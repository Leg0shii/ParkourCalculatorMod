package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.LandRepair;
import de.legoshi.parkourcalc.core.fastsim.SimTrace;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

public final class RouteLander {

    private static final long TRY_NANOS = 3_000_000_000L;
    private static final int SOURCE_SPAN = 1 << 20;
    private static final boolean RETIME = Boolean.getBoolean("pkc.route.landRetime");
    private static final boolean MODEL = !"false".equals(System.getProperty("pkc.route.modelLander"));
    private static final int RAW_EVERY = Integer.getInteger("pkc.route.modelRawEvery", 4);
    private static final long REPLAYS_PER_TICK = Long.getLong("pkc.route.landReplays", 45L);
    private static final int ROUND_GROWTH = 4;
    private static final int LAST_ROUND = 3;
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.route.landNear", "0.1"));
    private static final double PROGRESS = 0.8;
    private static final double MODEL_START = Double.parseDouble(System.getProperty("pkc.route.modelStart", "0.05"));
    private static final double LATE_SHARE = Double.parseDouble(System.getProperty("pkc.route.landLateShare", "0.1"));
    private static final long LATE_POLL_MILLIS = 20L;
    private static final double STAGE_CLOSE = Double.parseDouble(System.getProperty("pkc.route.stageClose", "0.1"));
    private static final double STAGE_FAR = Double.parseDouble(System.getProperty("pkc.route.stageFar", "0.3"));
    private static final double STAGE_LATE_SHARE = Double.parseDouble(System.getProperty("pkc.route.stageLateShare", "0.35"));
    private static final double REPEAT_GAIN = 0.5;
    private static final float SAME_YAW = 1000.0F;
    private static final double STAGE_SHARE = Double.parseDouble(System.getProperty("pkc.route.stageShare", "1"));

    private final WaveRoute route;
    private final ScheduledThreadPoolExecutor pool;
    private final Set<Long> tried = new HashSet<Long>();
    private final AtomicInteger tries = new AtomicInteger();
    private final AtomicInteger modelTries = new AtomicInteger();
    private final AtomicLong modelTicks = new AtomicLong();
    private final long repairTicksBefore;
    private final long began = System.nanoTime();
    private final String stage = SimTrace.stage() == null ? "lander" : SimTrace.stage() + "/lander";
    private final Object lock = new Object();
    private volatile List<InputRow> best;
    private volatile boolean closed;
    private volatile String note = "";
    private final List<String> trail = Collections.synchronizedList(new ArrayList<String>());
    private final List<Attempt> pending = new ArrayList<Attempt>();
    private final List<ModelLander> models = new ArrayList<ModelLander>();
    private final FastPlayer start;
    private final boolean grounded;
    private final AtomicInteger running = new AtomicInteger();
    private final AtomicLong lateNanos = new AtomicLong();
    private final AtomicLong slowNanos = new AtomicLong();
    private final Map<Long, Double> failed = new HashMap<Long, Double>();
    private final Set<List<Object>> modelStarts = Collections.synchronizedSet(new HashSet<List<Object>>());
    private long firstOffer;
    private int sequence;
    private int repairs;

    public RouteLander(WaveRoute route, int threads) {
        this.route = route;
        this.grounded = route.landsOnGround();
        this.repairTicksBefore = route.repairTicks.get();
        int n = Math.max(1, threads);
        this.pool = new ScheduledThreadPoolExecutor(n);
        for (int i = 0; i < n && MODEL; i++) {
            ModelLander model = route.modelLander();
            if (model != null) {
                models.add(model);
            }
        }
        this.start = models.isEmpty() ? null : route.startPlayer();
    }

    public void offer(List<RouteSearch.NearMiss> misses) {
        offer(misses, 0);
    }

    public void offer(List<RouteSearch.NearMiss> misses, int source) {
        if (closed || misses == null) {
            return;
        }
        for (RouteSearch.NearMiss miss : misses) {
            if (miss.rows == null || miss.rows.isEmpty() || !shorter(miss.ticks)) {
                continue;
            }
            synchronized (pending) {
                long key = ((long) (source * SOURCE_SPAN + miss.ticks) << 32) ^ Double.doubleToLongBits(miss.distance);
                if (closed || !tried.add(key)) {
                    continue;
                }
                queue(new Attempt(miss, sequence++, false, start == null));
            }
        }
    }

    public List<InputRow> best() {
        return best;
    }

    public String note() {
        return note;
    }

    public List<String> trail() {
        synchronized (trail) {
            return new ArrayList<String>(trail);
        }
    }

    public long sinceNanos(long origin) {
        return began - origin;
    }

    public int tries() {
        return tries.get();
    }

    public int modelTries() {
        return modelTries.get();
    }

    public long modelTicks() {
        return modelTicks.get();
    }

    public long repairTicks() {
        return route.repairTicks.get() - repairTicksBefore;
    }

    public String work() {
        return String.format(Locale.ROOT, "%.3fM repair ticks in %d tries, %.3fM model ticks in %d", repairTicks() / 1e6, tries(),
                modelTicks() / 1e6, modelTries());
    }

    public int waiting() {
        synchronized (pending) {
            return pending.size() + running.get();
        }
    }

    public boolean promising() {
        synchronized (pending) {
            if (running.get() > 0) {
                return true;
            }
            for (Attempt a : pending) {
                if (!a.late && !a.slow) {
                    return true;
                }
            }
            return false;
        }
    }

    public void close() {
        closed = true;
        pool.getQueue().clear();
        synchronized (pending) {
            pending.clear();
        }
        pool.shutdown();
    }

    private boolean shorter(int ticks) {
        List<InputRow> have = best;
        return have == null || ticks < have.size();
    }

    private void queue(Attempt attempt) {
        if (firstOffer == 0L) {
            firstOffer = System.nanoTime();
        }
        pending.add(attempt);
        submit(0L);
    }

    private void submit(long delayMillis) {
        try {
            pool.schedule(new Runnable() {
                @Override
                public void run() {
                    SimTrace.enter(stage);
                    try {
                        next();
                    } finally {
                        SimTrace.enter(null);
                    }
                }
            }, delayMillis, TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            closed = true;
        }
    }

    private void next() {
        Attempt attempt;
        boolean raw;
        synchronized (pending) {
            for (java.util.Iterator<Attempt> it = pending.iterator(); it.hasNext(); ) {
                if (!shorter(it.next().miss.ticks)) {
                    it.remove();
                }
            }
            if (closed || pending.isEmpty()) {
                return;
            }
            raw = start == null || RAW_EVERY > 0 && repairs % RAW_EVERY == RAW_EVERY - 1;
            attempt = pick(raw);
            while (attempt != null && attempt.repeats()) {
                attempt.late = true;
                attempt = pick(raw);
            }
            if (attempt == null) {
                submit(LATE_POLL_MILLIS);
                return;
            }
            if (attempt.modeled) {
                repairs++;
            } else {
                raw = false;
            }
            pending.remove(attempt);
            running.incrementAndGet();
        }
        long from = System.nanoTime();
        try {
            if (attempt.modeled) {
                attempt.repair(raw);
            } else {
                attempt.model();
            }
        } finally {
            running.decrementAndGet();
            if (attempt.late || attempt.slow) {
                (attempt.late ? lateNanos : slowNanos).addAndGet(System.nanoTime() - from);
            }
        }
    }

    private Attempt pick(boolean raw) {
        Attempt best = null;
        long passed = System.nanoTime() - firstOffer;
        boolean noLate = lateNanos.get() > (grounded ? LATE_SHARE : STAGE_LATE_SHARE) * passed;
        boolean noSlow = slowNanos.get() > STAGE_SHARE * passed;
        for (Attempt a : pending) {
            if (a.late ? noLate : a.slow && noSlow) {
                continue;
            }
            if (best == null || a.before(best, raw)) {
                best = a;
            }
        }
        return best;
    }

    private void landed(List<InputRow> rows, RouteSearch.NearMiss miss, String how) {
        synchronized (lock) {
            if (best != null && best.size() <= rows.size()) {
                return;
            }
            best = rows;
            note = String.format(Locale.ROOT, "landed a near miss of %d ticks (%.3f off)%s as %d ticks at %.1fs, try %d",
                    miss.ticks, miss.distance, how, rows.size(), (System.nanoTime() - began) / 1e9, tries.get());
        }
    }

    private final class Attempt {

        private final RouteSearch.NearMiss miss;
        private final int order;
        private final long offered = System.nanoTime();
        private final boolean retime;
        private boolean modeled;
        private boolean late;
        private boolean slow;
        private boolean startedRaw;
        private int round;
        private double value;
        private double rest;
        private long contacts;
        private int[] keys;
        private float[] yaws;
        private String modelNote = "";

        Attempt(RouteSearch.NearMiss miss, int order, boolean retime, boolean modeled) {
            this.miss = miss;
            this.order = order;
            this.retime = retime;
            this.modeled = modeled;
            this.value = miss.distance;
        }

        private void model() {
            int[] plan = new int[miss.rows.size()];
            float[] turns = new float[miss.rows.size()];
            route.played(miss.rows, plan, turns);
            modelTicks.addAndGet(plan.length);
            if (solve(plan, turns, miss.distance)) {
                return;
            }
            modeled = true;
            if (!grounded) {
                late = rest > STAGE_FAR;
                slow = rest > STAGE_CLOSE;
            }
            again();
        }

        private boolean solve(int[] plan, float[] turns, double closest) {
            ModelLander model;
            synchronized (models) {
                model = models.remove(models.size() - 1);
            }
            List<InputRow> rows = null;
            try {
                modelTries.incrementAndGet();
                long before = model.ticks();
                if (model.land(start, plan, turns)) {
                    rows = route.rows(model.landedKeys(), model.landedYaws());
                } else if (model.bestKeys() != null && model.missAfter() < closest && model.restError() <= MODEL_START) {
                    keys = model.bestKeys();
                    yaws = model.bestYaws();
                }
                if (!Double.isNaN(model.restError())) {
                    value = Math.min(value, model.restError());
                    rest = model.restError();
                }
                if (!modeled) {
                    contacts = model.contacts();
                }
                modelNote = model.note();
                modelTicks.addAndGet(model.ticks() - before);
            } finally {
                synchronized (models) {
                    models.add(model);
                }
            }
            if (rows != null) {
                if (!modeled) {
                    tries.incrementAndGet();
                }
                trail.add(String.format(Locale.ROOT, "%dt %.4f model landed %d after %d repair rounds (%s) offered %.2f at %.2fs", miss.ticks, miss.distance,
                        rows.size(), round, modelNote, (offered - began) / 1e9, (System.nanoTime() - began) / 1e9));
                landed(rows, miss, " by the model");
                return true;
            }
            return false;
        }

        private boolean repeats() {
            if (grounded || !modeled || late || contacts == 0L) {
                return false;
            }
            Double before = failed.get(contacts);
            if (before == null || rest < REPEAT_GAIN * before) {
                failed.put(contacts, rest);
                return false;
            }
            return true;
        }

        private List<Object> startPath() {
            List<Object> path = new ArrayList<Object>();
            for (int i = 0; i < keys.length; i++) {
                path.add(keys[i]);
                path.add(Math.round(yaws[i] * SAME_YAW));
            }
            return path;
        }

        private void again() {
            synchronized (pending) {
                if (!closed) {
                    queue(this);
                }
            }
        }

        private void repair(boolean raw) {
            if (round == 0) {
                tries.incrementAndGet();
            }
            long from = System.nanoTime();
            BooleanSupplier stop = new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                    return closed || !shorter(miss.ticks);
                }
            };
            boolean fromModel = round == 0 && !raw && keys != null && (grounded || modelStarts.add(startPath()));
            if (round == 0 && !fromModel) {
                startedRaw = true;
                keys = new int[miss.rows.size()];
                yaws = new float[miss.rows.size()];
                route.played(miss.rows, keys, yaws);
            }
            long cap = Long.MAX_VALUE;
            if (start != null && grounded && !retime && round < LAST_ROUND) {
                cap = REPLAYS_PER_TICK * keys.length;
                for (int i = 0; i < round; i++) {
                    cap *= ROUND_GROWTH;
                }
            }
            LandRepair.Result fixed;
            LandRepair.retime(retime);
            try {
                fixed = route.repairRound(keys, yaws, TRY_NANOS, cap, stop);
            } finally {
                LandRepair.retime(false);
            }
            if (fixed == null) {
                return;
            }
            List<InputRow> rows = fixed.landed ? route.rows(fixed.keys, fixed.yaws) : null;
            trail.add(String.format(Locale.ROOT, "%dt %.4f%s round %d%s %s offered %.2f run %.2f-%.2fs [miss %.4f to %.4f, %d replays, %dk ticks; model %s]",
                    miss.ticks, miss.distance, retime ? " retimed" : "", round, fromModel ? "" : " raw", rows == null ? "no" : "landed " + rows.size(),
                    (offered - began) / 1e9, (from - began) / 1e9, (System.nanoTime() - began) / 1e9, fixed.missBefore, fixed.missAfter,
                    fixed.replays, fixed.ticksRun / 1000, modelNote));
            if (rows != null) {
                landed(rows, miss, retime ? " retimed" : "");
                return;
            }
            boolean more = fixed.replays >= cap;
            if (start != null && !retime && fixed.missAfter < fixed.missBefore) {
                keys = fixed.keys;
                yaws = fixed.yaws;
                round++;
                if (solve(fixed.keys, fixed.yaws, fixed.missAfter)) {
                    return;
                }
                round--;
            }
            if (more) {
                round++;
                value = Math.min(value, fixed.missAfter);
                late = fixed.missAfter > NEAR || fixed.missAfter > PROGRESS * fixed.missBefore;
                again();
            } else if (!startedRaw) {
                keys = null;
                round = 0;
                late = true;
                value = miss.distance;
                again();
            } else if (RETIME && !retime && shorter(miss.ticks + 1)) {
                synchronized (pending) {
                    if (!closed) {
                        queue(new Attempt(miss, sequence++, true, true));
                    }
                }
            }
        }

        private boolean before(Attempt other, boolean raw) {
            if (modeled != other.modeled) {
                return !modeled;
            }
            if (late != other.late) {
                return !late;
            }
            if (slow != other.slow) {
                return !slow;
            }
            if (retime != other.retime) {
                return !retime;
            }
            int c = modeled && !raw ? Double.compare(value, other.value) : 0;
            if (c == 0) {
                c = Double.compare(miss.distance, other.miss.distance);
            }
            return c != 0 ? c < 0 : order < other.order;
        }
    }
}

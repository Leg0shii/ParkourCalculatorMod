package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.SimTrace;
import de.legoshi.parkourcalc.core.routesearch.CalmerLength;
import de.legoshi.parkourcalc.core.routesearch.RouteChainCalm;
import de.legoshi.parkourcalc.core.routesearch.RouteSmoothing;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;

final class RouteFeed {

    private static final double CLEANER = 1.0e-6;
    private static final long FIRST_LOOK_NANOS = Long.getLong("pkc.route.feedFirstMs", 130L) * 1_000_000L;
    private static final int FIRST_LOOK_CAP = Integer.getInteger("pkc.route.calmFirstCap", 250);
    private static final long QUICK_NANOS = Long.getLong("pkc.route.quickCalmMs", 6000L) * 1_000_000L;
    private static final long QUICK_AFTER_NANOS = Long.getLong("pkc.route.calmQuietMs", 400L) * 1_000_000L;
    private static final long FULL_AFTER_NANOS = Long.getLong("pkc.route.calmFullMs", 1500L) * 1_000_000L;

    private static final boolean QUICK_SKIPS = "true".equals(System.getProperty("pkc.route.quickSkips"));
    private static final boolean QUICK_PASS = !"false".equals(System.getProperty("pkc.route.quickPass"));

    private static final long LONG_FULL_AFTER_NANOS = Long.getLong("pkc.route.calmLongMs", 5000L) * 1_000_000L;
    private static final long LONG_FIRST_AFTER_NANOS = Long.getLong("pkc.route.calmLongFirstMs", 1000L) * 1_000_000L;
    private static final long LONG_SOON_NANOS = Long.getLong("pkc.route.calmLongSoonMs", 2500L) * 1_000_000L;
    private static final int BESIDE = Integer.getInteger("pkc.route.calmShare", 4);
    private static final int FULL_BESIDE = Integer.getInteger("pkc.route.calmFullShare", 2);
    private static final long CALM_ENDS_NANOS = Long.getLong("pkc.route.calmEndsMs", 8000L) * 1_000_000L;
    private static final long LONG_ROUTE_NANOS = Long.getLong("pkc.route.longCalmWaitMs", 18000L) * 1_000_000L;
    private static final int LONG_ROUTE_TICKS = 90;
    private static final double SAME_RATE = 1.0e-6;

    private static final long SMOOTH_AFTER_NANOS = Long.getLong("pkc.route.smootherAfterMs", 300L) * 1_000_000L;
    private static final long CUT_AGAIN_MILLIS = 100L;
    private static final long LAST_LOOK_NANOS = Long.getLong("pkc.route.lastLookMs", 200L) * 1_000_000L;
    private static final long WRAP_NANOS = Long.getLong("pkc.route.wrapMs", 800L) * 1_000_000L;
    private static final long LAST_WAIT_MILLIS = 400L;
    static final int RAW = 0;
    static final int FIRST = 1;
    static final int QUICK = 2;
    static final int FULL = 3;

    interface Rate {
        double of(List<InputRow> rows);
    }

    interface Stage {
        void done(String name, long from, int before, int after);
    }

    static final class Candidate {
        final List<List<InputRow>> choices;
        final List<InputRow> plain;
        final boolean same;
        String source = "";
        private double[] rates = new double[0];
        private List<InputRow> before;
        private double beforeRate = Double.NaN;

        Candidate(List<List<InputRow>> choices, List<InputRow> plain, boolean same) {
            this.choices = choices;
            this.plain = plain;
            this.same = same;
        }
    }

    private static final class Gain {
        final int ticks;
        final String source;
        final long found;
        long shown;
        final long[] calm = new long[FULL + 1];

        Gain(int ticks, String source, long found) {
            this.ticks = ticks;
            this.source = source;
            this.found = found;
        }
    }

    private final IntFunction<WaveRoute> calmers;
    private final Rate rate;
    private final Stage stage;
    private final int threads;
    private final int ceiling;
    private final long began;
    private final List<Gain> gains = new ArrayList<Gain>();
    private volatile int ticks;
    private volatile String note = "";
    private volatile WaveRoute running;
    private volatile boolean alone;
    private UnaryOperator<List<InputRow>> fewer = rows -> null;
    private List<InputRow> best;
    private List<InputRow> calmest;
    private String source = "";
    private double shownRate;
    private int level = FULL;
    private long gainedAt;
    private boolean planLanded;
    private int stops;
    private boolean closing;
    private boolean cut;
    private boolean overdue;
    private boolean holds;
    private int calming;
    private WaveRoute calmed;
    private List<InputRow> calmedRows;
    private RouteCrew crew = new RouteCrew();
    private Thread worker;
    private Candidate pending;
    private List<InputRow> kept;
    private String keptSource = "";
    private long calmEndsNanos = CALM_ENDS_NANOS;
    private CalmerLength.Result longer;
    private List<InputRow> slower;

    RouteFeed(IntFunction<WaveRoute> calmers, Rate rate, Stage stage, int threads, int ceiling, long began) {
        this.calmers = calmers;
        this.rate = rate;
        this.stage = stage;
        this.threads = threads;
        this.ceiling = ceiling;
        this.began = began;
    }

    int ticks() {
        return ticks;
    }

    String note() {
        return note;
    }

    boolean calming() {
        return running != null;
    }

    synchronized List<InputRow> best() {
        return best;
    }

    synchronized List<InputRow> calmest() {
        return calmest;
    }

    synchronized String source() {
        return source;
    }

    synchronized long quietNanos() {
        return System.nanoTime() - gainedAt;
    }

    synchronized boolean planLanded() {
        return planLanded;
    }

    synchronized double gainSeconds() {
        return (gainedAt - began) / 1.0e9;
    }

    synchronized boolean settled() {
        return level >= FULL && running == null && kept == null;
    }

    boolean found(List<InputRow> rows, String from) {
        return found(rows, from, false);
    }

    boolean calms(List<InputRow> rows, String from) {
        return found(rows, from, true);
    }

    private boolean found(List<InputRow> rows, String from, boolean own) {
        if (!taken(rows, from, own)) return false;
        double raw = rate.of(rows) + SAME_RATE;
        synchronized (this) {
            if (calmest == rows && Double.isNaN(shownRate)) shownRate = raw;
        }
        return true;
    }

    private synchronized boolean taken(List<InputRow> rows, String from, boolean own) {
        if (rows == null || rows.isEmpty() || !own && rows.size() >= ceiling || stops > 1) return false;
        if (ticks > 0 && rows.size() >= ticks) return false;
        if (calmest != null && calmest.size() == rows.size() + 1) slower = calmest;
        best = rows;
        calmest = rows;
        source = from;
        level = RAW;
        longer = null;
        kept = null;
        shownRate = Double.NaN;
        gainedAt = System.nanoTime();
        planLanded |= from.startsWith("plan") || from.startsWith("exact");
        gains.add(new Gain(rows.size(), from, gainedAt));
        pending = new Candidate(Collections.<List<InputRow>>emptyList(), rows, false);
        pending.source = from;
        if (own) pending = null;
        ticks = rows.size();
        cut();
        if (worker == null) {
            worker = crew.calm("pkc-route-feed", this::work);
            worker.start();
        }
        notifyAll();
        return true;
    }

    synchronized boolean lately(String from, int last) {
        for (int i = Math.max(0, gains.size() - last); i < gains.size(); i++) if (from.equals(gains.get(i).source)) return true;
        return false;
    }

    RouteFeed on(RouteCrew threads) {
        crew = threads;
        return this;
    }

    RouteFeed calmEndsAfter(long nanos) {
        calmEndsNanos = nanos;
        return this;
    }

    RouteFeed fewer(UnaryOperator<List<InputRow>> fewerTurns) {
        fewer = fewerTurns;
        return this;
    }

    boolean offer(List<List<InputRow>> choices, List<InputRow> rows, String from) {
        return choices.size() > 0 && rows.size() == ticks && offer(rated(choices, false), rows, from);
    }

    boolean offerFewer(List<List<InputRow>> choices, List<InputRow> rows, String from) {
        return choices.size() > 0 && rows.size() == ticks && offer(rated(choices, true), rows, from);
    }

    private static final class Rated {
        final List<List<InputRow>> choices = new ArrayList<List<InputRow>>();
        double[] rates = new double[0];
    }

    private Rated rated(List<List<InputRow>> choices, boolean cleans) {
        Rated out = new Rated();
        double[] rates = new double[choices.size()];
        int least = 0;
        for (int i = 0; i < rates.length; i++) {
            rates[i] = rate.of(choices.get(i));
            if (rates[i] < rates[least]) least = i;
        }
        List<InputRow> clean = cleans && rates.length > 0 ? cleaned(choices.get(least)) : null;
        if (clean == null) {
            out.choices.addAll(choices);
            out.rates = rates;
            return out;
        }
        out.choices.add(clean);
        out.choices.addAll(choices);
        out.rates = new double[rates.length + 1];
        out.rates[0] = rates[least] - CLEANER;
        System.arraycopy(rates, 0, out.rates, 1, rates.length);
        return out;
    }

    private List<InputRow> cleaned(List<InputRow> rows) {
        try {
            List<InputRow> clean = fewer.apply(rows);
            return clean != null && clean.size() == rows.size() ? clean : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean offer(Rated rated, List<InputRow> rows, String from) {
        List<List<InputRow>> choices = rated.choices;
        double[] rates = rated.rates;
        if (choices.isEmpty() || rows.size() != ticks) return false;
        while (true) {
            List<InputRow> against;
            double known;
            synchronized (this) {
                against = calmest;
                known = shownRate;
            }
            if (against == null) return false;
            double bar = Double.isNaN(known) ? rate.of(against) + SAME_RATE : known;
            synchronized (this) {
                if (rows.size() != ticks) return false;
                if (calmest != against) continue;
                Candidate next = calmer(choices, rates, rows, bar, pending);
                if (next == null) return false;
                if (pending == null) {
                    next.before = against;
                    next.beforeRate = bar;
                }
                next.source = from;
                pending = next;
                shownRate = next.rates[0];
                calmest = next.choices.get(0);
                source = from;
                return true;
            }
        }
    }

    private static Candidate calmer(List<List<InputRow>> choices, double[] rates, List<InputRow> rows, double bar, Candidate had) {
        List<List<InputRow>> kept = new ArrayList<List<InputRow>>();
        List<Double> keptRates = new ArrayList<Double>();
        for (int i = 0; i < rates.length; i++) {
            if (rates[i] >= bar) continue;
            int at = kept.size();
            while (at > 0 && keptRates.get(at - 1) > rates[i]) at--;
            kept.add(at, choices.get(i));
            keptRates.add(at, rates[i]);
        }
        if (kept.isEmpty()) return null;
        if (had != null) {
            kept.addAll(had.choices);
            for (double d : had.rates) keptRates.add(d);
        }
        Candidate next = new Candidate(kept, rows, had == null || had.same);
        next.rates = new double[kept.size()];
        for (int i = 0; i < next.rates.length; i++) next.rates[i] = keptRates.get(i);
        if (had != null) {
            next.before = had.before;
            next.beforeRate = had.beforeRate;
        }
        return next;
    }

    synchronized void verified(Candidate c, List<InputRow> passed) {
        List<InputRow> first = c.choices.isEmpty() ? c.plain : c.choices.get(0);
        if (passed == first || passed == null && !c.same) return;
        List<InputRow> now = passed == null ? c.before : passed;
        double nowRate = passed == null ? c.beforeRate : Double.NaN;
        for (int i = 0; i < c.rates.length; i++) if (c.choices.get(i) == passed) nowRate = c.rates[i];
        if (calmest == first) {
            calmest = now;
            shownRate = nowRate;
        } else if (pending != null && pending.before == first) {
            pending.before = now;
            pending.beforeRate = nowRate;
        }
    }

    private void cut() {
        cut(0L);
    }

    private void cut(long wrapNanos) {
        WaveRoute w = running;
        if (w == null) return;
        cut = true;
        w.wrapUp(wrapNanos);
    }

    synchronized boolean waiting() {
        return pending != null;
    }

    synchronized Candidate take() {
        Candidate c = pending;
        pending = null;
        return c;
    }

    synchronized void shown(int shownTicks) {
        if (shownTicks == ticks) kept = null;
        for (Gain g : gains) if (g.ticks == shownTicks && g.shown == 0L) g.shown = System.nanoTime();
    }

    synchronized boolean refuse(Candidate c, List<InputRow> live, String from) {
        if (c.same || c.plain.size() != ticks) return false;
        if (c.plain != best) {
            pending = new Candidate(Collections.<List<InputRow>>emptyList(), best, false);
            pending.source = source;
            return false;
        }
        if (live == null || live.isEmpty()) return false;
        best = live;
        calmest = live;
        source = from;
        ticks = live.size();
        level = FULL;
        shownRate = Double.NaN;
        pending = null;
        cut();
        return true;
    }

    synchronized void keeps(List<InputRow> live, String from) {
        kept = live;
        keptSource = from;
        notifyAll();
    }

    private void backToKept() {
        best = kept;
        calmest = kept;
        source = keptSource;
        ticks = kept.size();
        kept = null;
        longer = null;
        shownRate = Double.NaN;
        level = FIRST;
        long now = System.nanoTime();
        Gain gain = new Gain(ticks, source, now);
        gain.shown = now;
        gains.add(gain);
    }

    synchronized void forget(Candidate c) {
        if (c.plain != best) return;
        best = null;
        calmest = null;
        ticks = 0;
        level = FULL;
        pending = null;
        cut();
    }

    synchronized void stop(boolean keepBest) {
        stops = keepBest ? stops + 1 : 2;
        cut(stops > 1 ? 0L : LAST_LOOK_NANOS);
        notifyAll();
    }

    void alone() {
        synchronized (this) {
            alone = true;
            widen();
            notifyAll();
        }
    }

    private void widen() {
        WaveRoute w = running;
        if (alone && w != null) w.widen(threads);
    }

    void finish() {
        Thread w;
        synchronized (this) {
            closing = true;
            alone = true;
            widen();
            w = worker;
            notifyAll();
        }
        if (w == null) return;
        boolean interrupted = false;
        long end = System.nanoTime() + closingNanos();
        while (w.isAlive()) {
            try {
                boolean late = System.nanoTime() >= end;
                if (late) {
                    synchronized (this) {
                        overdue = true;
                        cut(stops > 1 ? 0L : WRAP_NANOS);
                    }
                }
                w.join(late ? LAST_WAIT_MILLIS : CUT_AGAIN_MILLIS);
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private synchronized long closingNanos() {
        return best != null && best.size() > LONG_ROUTE_TICKS ? LONG_ROUTE_NANOS : calmEndsNanos;
    }

    private void work() {
        SimTrace.enter("calm");
        try {
            while (true) {
                List<InputRow> rows;
                String from;
                int next;
                int stopped;
                synchronized (this) {
                    next = nextLevel();
                    if (next < 0) {
                        worker = null;
                        return;
                    }
                    if (next == RAW) continue;
                    rows = best;
                    from = source;
                    stopped = stops;
                }
                WaveRoute w = calmers.apply(alone || stopped > 0 ? threads : Math.max(1, threads / (next == FULL ? FULL_BESIDE : BESIDE)));
                synchronized (this) {
                    if (best != rows || stops != stopped) continue;
                    running = w;
                    widen();
                    calming = next;
                    cut = false;
                }
                calm(w, rows, from, next);
            }
        } catch (InterruptedException | java.util.concurrent.CancellationException ignored) {
        } finally {
            synchronized (this) {
                if (worker == Thread.currentThread()) worker = null;
                if (worker == null) running = null;
            }
            SimTrace.enter(null);
        }
    }

    synchronized void holds(boolean held) {
        holds = held;
        notifyAll();
    }

    private int nextLevel() throws InterruptedException {
        if (stops > 1 || overdue && level >= QUICK) return -1;
        if (holds && level >= FIRST && stops == 0 && !closing) {
            wait(CUT_AGAIN_MILLIS);
            return RAW;
        }
        if (RouteSmoothing.ON && level < QUICK) {
            long left = (best.size() > LONG_ROUTE_TICKS && gains.size() > 1 ? SMOOTH_AFTER_NANOS : 0L) - (System.nanoTime() - gainedAt);
            if (left <= 0L || closing || alone || overdue || stops > 0) return QUICK;
            wait(Math.max(1L, left / 1_000_000L));
            return RAW;
        }
        if (level < FIRST) {
            long left = firstAfter() - (System.nanoTime() - gainedAt);
            if (left <= 0L || closing || alone || overdue || stops > 0) return stops > 0 ? QUICK : FIRST;
            wait(Math.max(1L, left / 1_000_000L));
            return RAW;
        }
        if (level < QUICK && (QUICK_PASS || stops > 0 || overdue)) {
            if (QUICK_SKIPS && alone && stops == 0 && !overdue) return FULL;
            if (LONG_SOON_NANOS > 0L && stops == 0 && !overdue && RouteChainCalm.covers(best.size())) {
                long soon = LONG_SOON_NANOS - (System.nanoTime() - gainedAt);
                if (soon <= 0L || closing || alone) {
                    level = QUICK;
                    return FULL;
                }
                wait(Math.max(1L, soon / 1_000_000L));
                return RAW;
            }
            long left = QUICK_AFTER_NANOS - (System.nanoTime() - gainedAt);
            if (left <= 0L || closing || stops > 0) return QUICK;
            wait(Math.max(1L, left / 1_000_000L));
            return RAW;
        }
        if (stops > 0) {
            if (kept == null || pending != null) return -1;
            backToKept();
            return RAW;
        }
        if (level < FULL) {
            long left = fullAfter() - (System.nanoTime() - gainedAt);
            if (left <= 0L || closing || alone) return FULL;
            wait(Math.max(1L, left / 1_000_000L));
            return RAW;
        }
        if (closing && (kept == null || overdue)) return -1;
        if (closing && pending == null) {
            backToKept();
            return RAW;
        }
        if (closing) wait(CUT_AGAIN_MILLIS);
        else wait();
        return RAW;
    }

    private long firstAfter() {
        return best != null && best.size() > LONG_ROUTE_TICKS && gains.size() > 1 ? LONG_FIRST_AFTER_NANOS : 0L;
    }

    private long fullAfter() {
        return best != null && best.size() > LONG_ROUTE_TICKS ? Math.max(FULL_AFTER_NANOS, LONG_FULL_AFTER_NANOS) : FULL_AFTER_NANOS;
    }

    private static List<List<InputRow>> sized(WaveRoute w, List<InputRow> rows) {
        List<List<InputRow>> out = new ArrayList<List<InputRow>>();
        for (List<InputRow> c : w.calmChoices) if (c != null && c.size() == rows.size()) out.add(c);
        return out;
    }

    private boolean offered(WaveRoute w, List<InputRow> rows, String from) {
        synchronized (this) {
            if (best != rows) return false;
        }
        return offer(sized(w, rows), rows, from);
    }

    private synchronized List<InputRow> slower(List<InputRow> rows) {
        return slower != null && slower.size() == rows.size() + 1 ? slower : null;
    }

    synchronized CalmerLength.Result longer() {
        return longer;
    }

    void letGo() {
        calmed = null;
        calmedRows = null;
    }

    private void calm(WaveRoute w, List<InputRow> rows, String from, int next) {
        long t = System.nanoTime();
        String how = RouteSmoothing.ON ? next == FULL ? "longer" : "smooth" : next == FIRST ? "first calm" : next == QUICK ? "quick calm" : "calm";
        List<List<InputRow>> choices = new ArrayList<List<InputRow>>();
        Rated rated = new Rated();
        final boolean[] early = new boolean[1];
        String told;
        try {
            boolean last;
            synchronized (this) {
                last = next < FULL && (stops > 0 || overdue);
                if (next < FULL) w.near = calmest;
            }
            if (last) w.lastNanos = LAST_LOOK_NANOS;
            if (last && RouteSmoothing.ON) w.wrapUp(LAST_LOOK_NANOS);
            w.quickNanos = next == FIRST ? FIRST_LOOK_NANOS : QUICK_NANOS;
            if (next == FIRST || last) w.quickCap = FIRST_LOOK_CAP;
            w.onCalmed = () -> early[0] |= offered(w, rows, from);
            if (next == FULL && calmedRows == rows) w.continues(calmed);
            w.slower = slower(rows);
            w.calm(rows, next < FULL);
            calmed = next == FULL ? null : w;
            calmedRows = rows;
            choices.addAll(sized(w, rows));
            if (choices.isEmpty() && next > FIRST) {
                List<InputRow> tidy = w.tidy(rows);
                if (tidy != null && tidy.size() == rows.size()) choices.add(tidy);
            }
            rated = rated(choices, next > FIRST && best() == rows);
            told = String.format(Locale.ROOT, "%s %.1fs: %s choices=%d", how, (System.nanoTime() - t) / 1e9, w.calmNote, choices.size());
        } catch (Throwable e) {
            told = how + " threw " + e;
        }
        synchronized (this) {
            running = null;
            boolean current = best == rows;
            boolean taken = false;
            if (current) {
                note = told;
                taken = offer(rated, rows, from) || early[0];
                longer = w.calmerLength == null ? longer : w.calmerLength;
                if (!cut || overdue || RouteSmoothing.ON && stops > 0) {
                    level = next;
                    gains.get(gains.size() - 1).calm[next] = System.nanoTime();
                }
            }
            stage.done(how + (current ? taken ? "" : " kept" : " cut"), t, rows.size(), taken ? rows.size() : 0);
        }
    }

    synchronized String ledger() {
        StringBuilder sb = new StringBuilder();
        for (Gain g : gains) {
            sb.append(sb.length() == 0 ? "" : ", ").append(String.format(Locale.ROOT, "%d %s %.2f", g.ticks, g.source, (g.found - began) / 1e9));
            sb.append(g.shown == 0L ? " not shown" : String.format(Locale.ROOT, " +%d ms", (g.shown - g.found) / 1_000_000L));
            for (int i = FIRST; i <= FULL; i++) {
                if (g.calm[i] != 0L) sb.append(i == FIRST ? " calm " : "/").append(String.format(Locale.ROOT, "%.1f", (g.calm[i] - g.found) / 1e9));
            }
        }
        return sb.toString();
    }
}

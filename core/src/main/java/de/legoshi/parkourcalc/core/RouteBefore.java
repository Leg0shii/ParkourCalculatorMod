package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

final class RouteBefore {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.before"));
    static final int THREADS = Integer.getInteger("pkc.route.beforeThreads", 1);
    static final long WAIT_NANOS = Long.getLong("pkc.route.beforeWaitMs", 500L) * 1_000_000L;
    static final double MOST_CORE = Double.parseDouble(System.getProperty("pkc.route.beforeCore", "20"));
    private static final boolean SLEEPS = !"false".equals(System.getProperty("pkc.route.beforeSleeps"));
    private static final long SLEEP_NANOS = Long.getLong("pkc.route.beforeSleepMs", 300_000L) * 1_000_000L;
    private static final double LEAST_CORE = 1.0;
    private static final long BARELY_NANOS = 1_000_000_000L;
    private static final int MOST_ASKED = 256;
    private static final long MOST_NANOS = Long.getLong("pkc.route.beforeMs", 60_000L) * 1_000_000L;

    private final MinecraftAccess mc;
    private final RouteCrew crew;
    private final RouteKeeper keeper;
    private final int most;
    private final Set<Long> asked = new LinkedHashSet<Long>();
    private final Map<Long, Double> spent = new LinkedHashMap<Long, Double>();
    private double share;
    private double used;
    private long sleptAt;
    private double slept;
    private RouteKeeper.Ask ask;
    private RouteRun run;
    private Function<List<InputRow>, RouteRun> after;
    private List<InputRow> best;
    private RouteHelperWire.Route last;
    private long began;
    private List<InputRow> told;
    private volatile Thread keeping;
    private volatile String note = "";

    RouteBefore(MinecraftAccess mc, RouteCrew crew, RouteKeeper keeper, int most) {
        this.mc = mc;
        this.crew = crew;
        this.keeper = keeper;
        this.most = most;
    }

    String note() {
        return note;
    }

    boolean had(RouteKeeper.Ask ask) {
        return asked.contains(key(ask)) || left(ask) < LEAST_CORE;
    }

    private double left(RouteKeeper.Ask ask) {
        return MOST_CORE - spent.getOrDefault(ask.goal, 0.0);
    }

    private void spend() {
        if (used <= 0.0) return;
        if (spent.size() >= MOST_ASKED && !spent.containsKey(ask.goal)) spent.remove(spent.keySet().iterator().next());
        spent.merge(ask.goal, used, Double::sum);
        used = 0.0;
    }

    private static long key(RouteKeeper.Ask ask) {
        return RouteKept.mixed(ask.start, ask.goal);
    }

    boolean running() {
        return run != null;
    }

    void begin(RouteKeeper.Ask ask, RouteNearRun near, Function<List<InputRow>, RouteRun> after) {
        drop();
        if (asked.size() >= MOST_ASKED) asked.remove(asked.iterator().next());
        asked.add(key(ask));
        this.ask = ask;
        share = left(ask);
        used = 0.0;
        sleptAt = 0L;
        this.after = after;
        best = null;
        last = null;
        told = null;
        began = System.nanoTime();
        run = near != null ? near : after.apply(null);
        note = run == null ? "not started" : "running";
        if (near != null) near.begin(crew, mc);
    }

    void poll() {
        RouteRun r = run;
        if (r == null) return;
        for (RouteHelperWire.Route found = r.take(); found != null; found = r.take()) {
            last = found;
            if (!(r instanceof RouteNearRun) && found.lead == 0 && found.first == ask.first && found.blocks.isEmpty() && found.clicks.length == 0) best = found.rows;
        }
        RouteHelperWire.State s = r.state();
        if (sleptAt == 0L) used = Math.max(used, s.coreSeconds);
        if (!r.broken() && !s.done) {
            if (best != told && (keeping == null || !keeping.isAlive())) keep(false, new RouteHelperWire.State());
            if (sleptAt != 0L) {
                if (System.nanoTime() - sleptAt > SLEEP_NANOS) drop();
            } else if (s.coreSeconds > share || System.nanoTime() - began > MOST_NANOS) {
                if (SLEEPS && last == null && r instanceof RouteHelper.Run) {
                    sleep((RouteHelper.Run) r);
                    return;
                }
                drop();
                asked.add(key(ask));
            }
            return;
        }
        if (r.waiting()) return;
        if (r instanceof RouteNearRun && r.broken()) {
            Function<List<InputRow>, RouteRun> next = after;
            after = null;
            run = next == null ? null : next.apply(((RouteNearRun) r).hint());
            return;
        }
        run = null;
        if (r instanceof RouteNearRun) {
            note = "a known route bends to this start";
            return;
        }
        boolean proven = best != null && s.verdict != null && s.verdict.shortest(best.size());
        end(!r.broken() && proven, s);
    }

    private void sleep(RouteHelper.Run r) {
        r.pause();
        sleptAt = System.nanoTime();
        slept = used;
        note = String.format(Locale.ROOT, "sleeps after %.1fs, %.1f core s", (sleptAt - began) / 1.0e9, used);
        System.out.println("[PKC-ROUTE] before the press: " + note);
        spend();
    }

    boolean handsOver() {
        RouteRun r = run;
        return r instanceof RouteHelper.Run && !r.broken() && !r.state().done;
    }

    RouteRun handOver(int threads) {
        poll();
        if (!handsOver()) return null;
        RouteHelper.Run r = (RouteHelper.Run) run;
        run = null;
        if (sleptAt == 0L) end(false, new RouteHelperWire.State());
        else System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] before the press: wakes after %.1fs, %.1f core s while it slept",
                (System.nanoTime() - sleptAt) / 1.0e9, r.state().coreSeconds - slept));
        r.free(threads, last);
        return r;
    }

    void drop() {
        RouteRun r = run;
        if (r == null) return;
        run = null;
        r.forget();
        if (best == null && System.nanoTime() - began < BARELY_NANOS) asked.remove(key(ask));
        end(false, new RouteHelperWire.State());
    }

    private void end(boolean finished, RouteHelperWire.State state) {
        note = String.format(Locale.ROOT, "%s %d ticks in %.1fs", finished ? "finished" : "stopped", best == null ? 0 : best.size(), (System.nanoTime() - began) / 1.0e9);
        System.out.println("[PKC-ROUTE] before the press: " + note);
        spend();
        if (finished || best != told) keep(finished, state);
    }

    private void keep(boolean finished, RouteHelperWire.State state) {
        List<InputRow> rows = best;
        told = rows;
        if (rows == null || rows.isEmpty()) return;
        RouteKeeper.Ask from = ask;
        Thread before = keeping;
        keeping = crew.urgent("pkc-route-before-keeps", () -> {
            try {
                if (before != null) before.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            RouteWay here = RouteWay.read(from, mc, most);
            if (here != null) keeper.keep(from, here, rows, finished, false, state);
        });
        keeping.start();
    }
}

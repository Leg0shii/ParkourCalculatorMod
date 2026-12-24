package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;

final class RouteBefore {

    static final boolean ON = Boolean.getBoolean("pkc.route.before");
    static final int THREADS = Integer.getInteger("pkc.route.beforeThreads", 2);
    static final long WAIT_NANOS = Long.getLong("pkc.route.beforeWaitMs", 1000L) * 1_000_000L;
    private static final long MOST_NANOS = Long.getLong("pkc.route.beforeMs", 60_000L) * 1_000_000L;

    private final MinecraftAccess mc;
    private final RouteCrew crew;
    private final RouteKeeper keeper;
    private final int most;
    private RouteKeeper.Ask ask;
    private RouteRun run;
    private Function<List<InputRow>, RouteRun> after;
    private List<InputRow> best;
    private long began;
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

    boolean running() {
        return run != null;
    }

    void begin(RouteKeeper.Ask ask, RouteNearRun near, Function<List<InputRow>, RouteRun> after) {
        drop();
        this.ask = ask;
        this.after = after;
        best = null;
        began = System.nanoTime();
        run = near != null ? near : after.apply(null);
        note = run == null ? "not started" : "running";
        if (near != null) near.begin(crew, mc);
    }

    void poll() {
        RouteRun r = run;
        if (r == null) return;
        for (RouteHelperWire.Route found = r.take(); found != null; found = r.take()) {
            if (found.lead == 0 && found.first == ask.first && found.blocks.isEmpty() && found.clicks.length == 0) best = found.rows;
        }
        RouteHelperWire.State s = r.state();
        if (!r.broken() && !s.done) {
            if (System.nanoTime() - began > MOST_NANOS) drop();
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
        boolean proven = best != null && s.verdict != null && s.verdict.shortest(best.size());
        keep(best, !r.broken() && (r instanceof RouteNearRun || proven), r instanceof RouteNearRun, s);
    }

    void drop() {
        RouteRun r = run;
        if (r == null) return;
        run = null;
        r.forget();
        keep(best, false, false, new RouteHelperWire.State());
    }

    private void keep(List<InputRow> rows, boolean finished, boolean derived, RouteHelperWire.State state) {
        double seconds = (System.nanoTime() - began) / 1.0e9;
        note = String.format(Locale.ROOT, "%s %d ticks in %.1fs", finished ? "finished" : "stopped", rows == null ? 0 : rows.size(), seconds);
        System.out.println("[PKC-ROUTE] before the press: " + note);
        if (rows == null || rows.isEmpty()) return;
        RouteKeeper.Ask from = ask;
        crew.urgent("pkc-route-before-keeps", () -> {
            RouteWay here = RouteWay.read(from, mc, most);
            if (here != null) keeper.keep(from, here, rows, finished, derived, state);
        }).start();
    }
}

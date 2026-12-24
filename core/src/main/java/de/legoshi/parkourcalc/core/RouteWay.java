package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;
import java.util.Locale;

final class RouteWay {

    static final int THREADS = Integer.getInteger("pkc.route.nearThreads", 2);

    final FastWorld base;
    final FastWorld[] timeline;
    final FastPlayer start;
    final WaveRoute build;
    private final RouteKeeper.Ask ask;
    private volatile boolean stopped;
    private volatile boolean calming;
    private String note = "";
    private double worth;

    private RouteWay(RouteKeeper.Ask ask, FastRoute f, int rows) {
        this.ask = ask;
        timeline = f.timeline(ask.patches, ask.first, rows);
        base = timeline != null ? timeline[0] : f.world;
        start = player(f.start);
        build = new WaveRoute(base, f.start, ask.where, null, ask.before).timeline(timeline);
    }

    static RouteWay read(RouteKeeper.Ask ask, MinecraftAccess mc, int rows) {
        FastRoute f = mc.runOnServerThread(() -> FastRoute.build(mc, ask.from, ask.where.region(), ask.patches, ask.first, rows));
        return f == null ? null : new RouteWay(ask, f, rows);
    }

    FastPlayer player(Checkpoint at) {
        FastPlayer p = ((FastSimulator.State) at).player.copy();
        RouteSearchController.affect(p, ask.before);
        return p;
    }

    double worth() {
        return worth;
    }

    List<InputRow> calmer(List<InputRow> known, boolean quick) {
        long began = System.nanoTime();
        double before = build.worth(known);
        worth = before;
        build.threads(THREADS);
        calming = true;
        List<InputRow> calm = stopped ? null : build.calm(known, quick);
        calming = false;
        boolean same = calm != null && calm.size() == known.size() && build.lands(calm);
        double after = same ? build.worth(calm) : before;
        if (after < before) worth = after;
        note = String.format(Locale.ROOT, "calm %.2f to %.2f in %.2fs", before, Math.min(before, after), (System.nanoTime() - began) / 1.0e9);
        return after < before ? calm : null;
    }

    String note() {
        return note;
    }

    void stop() {
        stopped = true;
        if (calming) build.cancel();
    }
}

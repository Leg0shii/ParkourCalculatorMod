package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class RouteWay {

    static final int THREADS = Integer.getInteger("pkc.route.nearThreads", 2);

    private static final double SETTLED_FROM = 0.97;

    final FastWorld base;
    final FastWorld[] timeline;
    final FastPlayer start;
    final WaveRoute build;
    private final RouteKeeper.Ask ask;
    private volatile boolean stopped;
    private volatile boolean calming;
    private String note = "";
    private boolean settled;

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

    List<Vec3dCore> path(int[] keys, float[] yaws) {
        List<Vec3dCore> out = new ArrayList<Vec3dCore>();
        FastPlayer p = start.copy();
        Movement189 movement = Movement189.on(base);
        out.add(new Vec3dCore(p.posX, p.posY, p.posZ));
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            if (timeline != null) movement.world(timeline[Math.min(i, timeline.length - 1)]);
            movement.tick(p, keys[i]);
            out.add(new Vec3dCore(p.posX, p.posY, p.posZ));
        }
        return out;
    }

    List<InputRow> calmer(List<InputRow> known, boolean quick) {
        long began = System.nanoTime();
        double before = build.rank(known);
        build.threads(THREADS);
        RouteCalmJob.Answer outside = outside(known, quick);
        calming = true;
        List<InputRow> calm = outside != null ? outside.rows : stopped ? null : build.calm(known, quick);
        calming = false;
        boolean same = calm != null && calm.size() == known.size() && build.lands(calm);
        double after = same ? build.rank(calm) : before;
        settled = after > SETTLED_FROM * before;
        note = String.format(Locale.ROOT, "calm %.2f to %.2f in %.2fs%s", before, Math.min(before, after), (System.nanoTime() - began) / 1.0e9, outside == null ? "" : " outside");
        return after < before ? calm : null;
    }

    private RouteCalmJob.Answer outside(List<InputRow> known, boolean quick) {
        if (timeline != null || stopped) return null;
        try {
            return RouteCalmJob.outside(ask, base, known, quick, () -> stopped);
        } catch (IOException e) {
            return null;
        }
    }

    boolean settled() {
        return settled;
    }

    String note() {
        return note;
    }

    void stop() {
        stopped = true;
        if (calming) build.cancel();
    }
}

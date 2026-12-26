package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.route.RouteAsk.Progress;
import de.legoshi.parkourcalc.core.route.RouteAsk.Route;
import de.legoshi.parkourcalc.core.route.model.RouteSight;
import de.legoshi.parkourcalc.core.route.model.Sines;
import de.legoshi.parkourcalc.core.sim.BlockOverride;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

final class RouteRun implements RouteJob.Told {

    final boolean known;
    private final RouteHelper helper;
    private final Deque<Route> routes = new ArrayDeque<Route>();
    private volatile Progress progress = new Progress();
    private volatile RouteSight sight;
    private volatile RouteJob job;
    private int stops;
    private boolean hurries;
    private boolean sent;
    private boolean forgotten;

    private RouteRun(RouteHelper helper, boolean known) {
        this.helper = helper;
        this.known = known;
    }

    static RouteRun of(Route found) {
        RouteRun run = new RouteRun(null, true);
        run.route(found);
        run.progress.over = true;
        return run;
    }

    static RouteRun begin(RouteAsk ask, MinecraftAccess mc, RouteHelper helper) {
        RouteRun run = new RouteRun(helper, false);
        Thread t = new Thread(() -> run.work(ask, mc), "pkc-route");
        t.setDaemon(true);
        t.start();
        return run;
    }

    private void work(RouteAsk ask, MinecraftAccess mc) {
        try {
            RouteJob.Worlds worlds = read(ask, mc);
            Sines.follow(mc::sineAndCosine);
            if (helper != null) {
                synchronized (this) {
                    if (forgotten) return;
                    helper.press(this, ask, worlds);
                    sent = true;
                    if (hurries) helper.tell(RouteWire.HURRY, this);
                    if (stops > 0) helper.tell(stops > 1 ? RouteWire.FORGET : RouteWire.STOP, this);
                }
                return;
            }
            RouteJob own = new RouteJob(ask, worlds, this);
            synchronized (this) {
                job = own;
                if (hurries) own.hurry();
                for (int i = 0; i < stops; i++) own.stop();
            }
            own.run();
        } catch (Throwable t) {
            t.printStackTrace();
            Progress failed = new Progress();
            failed.failure = "Route search failed: " + t;
            failed.over = true;
            progress = failed;
        }
    }

    private static RouteJob.Worlds read(RouteAsk ask, MinecraftAccess mc) {
        RouteJob.Worlds worlds = new RouteJob.Worlds();
        int[] box = RouteWorld.box(Collections.singletonList(ask.start.position), ask.goal().region());
        worlds.search = RouteWorld.read(mc, box, ask.blocks, ask.first, RouteAsk.MOST_TICKS);
        if (ask.later.isEmpty()) return worlds;
        box = RouteWorld.box(ask.places, RouteWorld.EVERYWHERE);
        worlds.now = later(ask, mc, box, ask.blocksNow);
        worlds.later = later(ask, mc, box, ask.blocksLater);
        return worlds;
    }

    private static RouteWorld later(RouteAsk ask, MinecraftAccess mc, int[] box, List<BlockOverride> blocks) {
        return RouteWorld.read(mc, box, blocks, ask.next(), ask.later.size());
    }

    @Override
    public synchronized void route(Route route) {
        routes.removeIf(r -> r.lead == 0 || route.lead > 0);
        routes.add(route);
    }

    @Override
    public void progress(Progress now) {
        Progress copy = new Progress();
        copy.over = now.over;
        copy.smoothing = now.smoothing;
        copy.searched = now.searched;
        copy.nothingToPress = now.nothingToPress;
        copy.rough = now.rough;
        copy.missed = now.missed;
        copy.failure = now.failure;
        progress = copy;
    }

    @Override
    public void sight(RouteSight now) {
        sight = now;
    }

    RouteSight sight() {
        return sight;
    }

    Progress progress() {
        return progress;
    }

    boolean isLocal() {
        return helper == null;
    }

    boolean broken() {
        return helper != null && helper.isOver() && !progress.over;
    }

    String failure() {
        return progress.failure != null || !broken() ? progress.failure : helper.isFull() ? RouteJob.FULL : "Route search failed: Its own process stopped";
    }

    synchronized Route take() {
        return routes.poll();
    }

    synchronized void hurry() {
        hurries = true;
        if (job != null) job.hurry();
        if (sent) helper.tell(RouteWire.HURRY, this);
    }

    synchronized void stop() {
        stops++;
        if (job != null) job.stop();
        if (sent) helper.tell(RouteWire.STOP, this);
    }

    synchronized void forget() {
        stops = 2;
        forgotten = true;
        if (job != null) job.forget();
        if (sent) helper.tell(RouteWire.FORGET, this);
    }
}

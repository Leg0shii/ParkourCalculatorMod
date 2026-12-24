package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.routesearch.RouteMemory;
import de.legoshi.parkourcalc.core.routesearch.RouteNear;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;

final class RouteNearRun implements RouteRun {

    static final String SOURCE = "near";
    private static final long WORK = Long.getLong("pkc.route.nearWork", 1_000_000L);
    private static final long LONG_WORK = Long.getLong("pkc.route.nearTickWork", 20_000L);
    private static final boolean ALWAYS = Boolean.getBoolean("pkc.route.nearAlways");
    private static final boolean CALMS = !"false".equals(System.getProperty("pkc.route.nearCalms"));
    private static final boolean QUICK = Boolean.getBoolean("pkc.route.nearQuick");
    private static final int CALM_PASSES = Integer.getInteger("pkc.route.nearPasses", 2);

    private final RouteKeeper.Ask ask;
    private final List<RouteKept> near;
    private final int cap;
    private final int rows;
    private final boolean trusts;
    private final String version;
    private volatile RouteHelperWire.State state = new RouteHelperWire.State();
    private volatile boolean broken;
    private volatile boolean stopped;
    private boolean onlyBends;
    private volatile String note = "";
    private volatile RouteWay way;
    private RouteHelperWire.Route next;
    private WaveRoute build;
    private List<InputRow> best;
    private volatile List<InputRow> hint;

    RouteNearRun(RouteKeeper.Ask ask, List<RouteKept> near, int cap, int rows, boolean trusts, String version) {
        this.ask = ask;
        this.near = near;
        this.cap = cap;
        this.rows = rows;
        this.trusts = trusts;
        this.version = version;
    }

    RouteNearRun onlyBends() {
        onlyBends = true;
        return this;
    }

    void begin(RouteCrew crew, MinecraftAccess mc) {
        crew.thread("pkc-route-near", () -> {
            try {
                run(mc);
            } catch (Throwable e) {
                note += ", failed: " + e;
                broken = best == null;
            } finally {
                RouteHelperWire.State end = new RouteHelperWire.State();
                end.over = true;
                end.done = true;
                state = end;
            }
        }).start();
    }

    private boolean sameGoal(RouteKept k) {
        if (k.goal == ask.goal) return true;
        RouteHelperWire.Route r = k.route();
        return ask.kind == 0 && r.clicks.length == 0 && r.blocks.isEmpty() && k.holds(RouteKept.region(ask.where.region()));
    }

    private void run(MinecraftAccess mc) {
        RouteWay here = RouteWay.read(ask, mc, rows);
        if (here == null || stopped) {
            broken = true;
            return;
        }
        way = here;
        build = here.build;
        FastWorld base = here.base;
        FastWorld[] timeline = here.timeline;
        RouteNear search = new RouteNear(base, timeline, here.start, ask.where);
        for (RouteKept k : near) {
            Checkpoint from = FastRoute.standing(base, k.start());
            List<InputRow> known = k.route().rows;
            int[] keys = new int[known.size()];
            float[] yaws = new float[known.size()];
            new WaveRoute(base, from, ask.where, null, ask.before).timeline(timeline).played(known, keys, yaws);
            search.add(here.player(from), keys, yaws, trusts && k.finished && k.build.equals(version) && !k.derived && k.after == 0L && sameGoal(k) && k.blocks == RouteBlocks.hash(mc, k.box, ask.patches, ask.first, k.ticks(), () -> stopped));
        }
        RouteMemory.Route bent = search.bent();
        note = search.note();
        List<InputRow> first = bent == null || bent.keys.length > cap ? null : build.rows(bent.keys, bent.yaws);
        if (first == null || first.size() > search.expected() || !offer(first)) {
            hint = first;
            broken = true;
            return;
        }
        if (onlyBends) return;
        RouteMemory.Route shorter = search.bentShorter(best.size());
        if (shorter != null) offer(build.rows(shorter.keys, shorter.yaws));
        int ticks = best.size();
        if (!search.beside() || ALWAYS) search.shorter(ticks, RouteWay.THREADS, WORK + LONG_WORK * ticks, (keys, yaws) -> {
            if (keys.length < best.size()) offer(build.rows(keys, yaws));
        }, () -> stopped);
        note = search.note();
        if (!CALMS || stopped) return;
        for (int pass = 0; pass < CALM_PASSES && !stopped; pass++) {
            boolean quick = pass == 0 || QUICK;
            boolean calmer = offer(here.calmer(best, quick));
            note += ", " + here.note();
            if ((!calmer || here.settled()) && (QUICK || !quick)) return;
        }
    }

    private boolean offer(List<InputRow> found) {
        if (found == null || !build.lands(found)) return false;
        RouteHelperWire.Route r = new RouteHelperWire.Route();
        r.first = ask.first;
        r.source = SOURCE;
        r.rows = found;
        synchronized (this) {
            best = found;
            next = r;
        }
        return true;
    }

    List<InputRow> hint() {
        return hint;
    }

    String note() {
        return note;
    }

    @Override
    public RouteHelperWire.State state() {
        return state;
    }

    @Override
    public boolean broken() {
        return broken;
    }

    @Override
    public boolean known() {
        return true;
    }

    @Override
    public synchronized boolean waiting() {
        return next != null;
    }

    @Override
    public synchronized RouteHelperWire.Route take() {
        RouteHelperWire.Route out = next;
        next = null;
        return out;
    }

    @Override
    public void stop() {
        stopped = true;
        RouteWay w = way;
        if (w != null) w.stop();
    }

    @Override
    public void forget() {
        stop();
    }
}

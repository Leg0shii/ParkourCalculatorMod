package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.ExactVerdict;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;

final class RouteKeptRun implements RouteRun {

    static final String SOURCE = "kept";

    private static final int MOST_PASSES = Integer.getInteger("pkc.route.keptPasses", 3);
    private static final double CALM_TICK = 0.06;
    private static final boolean QUICK = !"false".equals(System.getProperty("pkc.route.keptQuick"));

    private final RouteKeeper.Ask ask;
    private final int rows;
    private final RouteStore store;
    private final List<RouteKeeper.Match> known;
    private volatile RouteKeeper.Match match;
    private volatile RouteHelperWire.State state = new RouteHelperWire.State();
    private volatile boolean broken;
    private volatile boolean stopped;
    private RouteHelperWire.Route next;
    private RouteHelperWire.Route joint;

    private volatile RouteWay way;
    private volatile boolean calmer;
    private volatile String note = "";

    RouteKeptRun(RouteKeeper.Ask ask, List<RouteKeeper.Match> known, int rows, RouteStore store) {
        this.rows = rows;
        this.store = store;
        this.ask = ask;
        this.known = known;
    }

    RouteKept kept() {
        RouteKeeper.Match m = match;
        return m == null ? null : m.kept;
    }

    void begin(RouteCrew crew, MinecraftAccess mc) {
        crew.urgent("pkc-route-kept", () -> {
            try {
                for (RouteKeeper.Match m : known) {
                    long now = stopped ? RouteBlocks.UNKNOWN : RouteBlocks.hash(mc, m.kept.box, ask.patches, ask.first - m.from, m.kept.ticks(), () -> stopped);
                    if (now != m.kept.blocks || stopped) continue;
                    boolean again = calmsAgain(m);
                    match = m;
                    offer(m, !again);
                    if (again) crew.thread("pkc-route-again", () -> calms(m.kept, mc)).start();
                    return;
                }
                broken = !stopped;
            } catch (Throwable e) {
                note = "failed: " + e;
                broken = true;
            } finally {
                if (stopped) over(new RouteHelperWire.State());
            }
        }).start();
    }

    private boolean calmsAgain(RouteKeeper.Match m) {
        return m.from == 0 && m.kept.after == 0L && m.kept.passes < MOST_PASSES;
    }

    private void calms(RouteKept kept, MinecraftAccess mc) {
        try {
            RouteWay here = stopped ? null : RouteWay.read(ask, mc, rows);
            way = here;
            if (here == null || stopped) return;
            List<InputRow> known = kept.route().rows;
            boolean enough = here.build.worth(known) <= CALM_TICK * known.size();
            List<InputRow> calm = enough ? null : here.calmer(known, QUICK);
            note = enough ? "calm enough" : here.note();
            if (calm != null) {
                RouteHelperWire.Route better = new RouteHelperWire.Route();
                better.first = ask.first;
                better.source = SOURCE;
                better.rows = calm;
                calmer = true;
                synchronized (this) {
                    next = better;
                }
            } else if (!stopped) {
                store.keep(kept.settled());
            }
        } catch (Throwable e) {
            note = "calm failed: " + e;
        } finally {
            over(ended(match));
        }
    }

    boolean fresh() {
        RouteKept k = kept();
        return calmer || k != null && match.from == 0 && k.loose();
    }

    int passes() {
        RouteWay w = way;
        int before = kept().passes;
        return !calmer ? before : w.settled() ? RouteKept.SETTLED : before + 1;
    }

    String note() {
        return note;
    }

    private void offer(RouteKeeper.Match m, boolean last) {
        RouteKept kept = m.kept;
        int from = m.from;
        int first = ask.first;
        boolean joins = RouteKeeper.joins(ask, m);
        RouteHelperWire.Route plain = kept.route();
        plain.first = first;
        plain.source = SOURCE;
        if (from > 0) plain.rows = new ArrayList<InputRow>(plain.rows.subList(from, plain.rows.size()));
        RouteHelperWire.Route both = joins && last ? kept.joint() : null;
        if (both != null) both.first = first;
        synchronized (this) {
            next = plain;
            joint = both;
        }
        if (last) over(ended(m));
    }

    private RouteHelperWire.State ended(RouteKeeper.Match m) {
        RouteKept kept = m.kept;
        int from = m.from;
        boolean joins = RouteKeeper.joins(ask, m);
        RouteHelperWire.State end = kept.state();
        if (from > 0 || !joins && end.lead > 0) end.longer = null;
        ExactVerdict v = end.verdict;
        if (v != null && from > 0) end.verdict = new ExactVerdict(v.state, v.ticks - from, v.refused - from, v.why, v.seconds);
        end.failure = null;
        return end;
    }

    private void over(RouteHelperWire.State end) {
        end.over = true;
        end.done = true;
        end.checks = false;
        end.calming = false;
        end.choosing = false;
        state = end;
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
    public synchronized RouteHelperWire.Route take() {
        RouteHelperWire.Route out = next;
        next = joint;
        joint = null;
        return out;
    }

    @Override
    public synchronized boolean waiting() {
        return next != null;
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

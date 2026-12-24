package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.ExactVerdict;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;

final class RouteKeptRun implements RouteRun {

    static final String SOURCE = "kept";

    private final RouteKeeper.Ask ask;
    private final List<RouteKeeper.Match> known;
    private volatile RouteKeeper.Match match;
    private volatile RouteHelperWire.State state = new RouteHelperWire.State();
    private volatile boolean broken;
    private volatile boolean stopped;
    private RouteHelperWire.Route next;
    private RouteHelperWire.Route joint;

    RouteKeptRun(RouteKeeper.Ask ask, List<RouteKeeper.Match> known) {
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
                    match = m;
                    offer(m.kept, m.from);
                    return;
                }
                broken = !stopped;
            } catch (RuntimeException e) {
                broken = true;
            } finally {
                if (stopped) over(new RouteHelperWire.State());
            }
        }).start();
    }

    private void offer(RouteKept kept, int from) {
        int first = ask.first;
        boolean joins = RouteKeeper.joins(ask, match);
        RouteHelperWire.Route plain = kept.route();
        plain.first = first;
        plain.source = SOURCE;
        if (from > 0) plain.rows = new ArrayList<InputRow>(plain.rows.subList(from, plain.rows.size()));
        RouteHelperWire.Route both = joins ? kept.joint() : null;
        if (both != null) both.first = first;
        RouteHelperWire.State end = kept.state();
        if (from > 0 || !joins && end.lead > 0) end.longer = null;
        ExactVerdict v = end.verdict;
        if (v != null && from > 0) end.verdict = new ExactVerdict(v.state, v.ticks - from, v.refused - from, v.why, v.seconds);
        end.failure = null;
        synchronized (this) {
            next = plain;
            joint = both;
        }
        over(end);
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
    }

    @Override
    public void forget() {
        stopped = true;
    }
}

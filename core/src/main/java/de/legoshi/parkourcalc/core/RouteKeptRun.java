package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.ExactVerdict;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;

final class RouteKeptRun implements RouteRun {

    static final String SOURCE = "kept";

    final RouteKept kept;
    private final int from;
    private final int first;
    private final boolean joins;
    private volatile RouteHelperWire.State state = new RouteHelperWire.State();
    private volatile boolean broken;
    private volatile boolean stopped;
    private RouteHelperWire.Route next;
    private RouteHelperWire.Route joint;

    RouteKeptRun(RouteKept kept, int from, int first, boolean joins) {
        this.kept = kept;
        this.from = from;
        this.first = first;
        this.joins = joins;
    }

    void begin(RouteCrew crew, MinecraftAccess mc, RouteSearch.Patches patches) {
        crew.urgent("pkc-route-kept", () -> {
            try {
                long now = RouteBlocks.hash(mc, kept.box, patches, first - from, kept.ticks(), () -> stopped);
                if (now == kept.blocks && !stopped) offer();
                else broken = !stopped;
            } catch (RuntimeException e) {
                broken = true;
            } finally {
                if (stopped) over(new RouteHelperWire.State());
            }
        }).start();
    }

    private void offer() {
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

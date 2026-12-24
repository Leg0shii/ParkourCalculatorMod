package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.PlanCalm;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteKeeper {

    private static final long STEP_NANOS = 2_000_000L;
    private static final long PATIENCE_NANOS = 20_000_000_000L;
    private static final int MOST_TICKS = 600;
    private static final double NEAR_GOAL = 3.0;
    private static final int MOST_TRIED = 4;
    private static final int MOST_NEAR = 6;

    static final class Ask {
        final int first;
        final long start;
        final long goal;
        final int kind;
        final long after;
        final int lead;
        final long joint;
        final FastRoute.Start from;
        final InputRow before;
        final ConstraintGoal where;
        final RouteSearch.Patches patches;
        final Vec3dCore place;
        final float yaw;
        final String rules;

        Ask(int first, FastRoute.Start from, InputRow before, ConstraintGoal where, int kind, long after, int lead, long joint,
            RouteSearch.Patches patches, String rules) {
            this.first = first;
            this.from = from;
            this.before = before;
            this.start = RouteKept.startHash(from, before);
            this.kind = kind;
            this.goal = RouteKept.mixed(RouteKept.goalHash(where), kind);
            this.after = after;
            this.lead = lead;
            this.joint = joint;
            this.where = where;
            this.patches = patches;
            this.place = from.position;
            this.yaw = from.yaw;
            this.rules = rules;
        }
    }

    static final class Match {
        final RouteKept kept;
        final int from;
        boolean shown;

        Match(RouteKept kept, int from) {
            this.kept = kept;
            this.from = from;
        }

        int ticks() {
            return kept.ticks() - from;
        }
    }

    static final class Result {
        final List<InputRow> plain;
        final List<InputRow> shown;
        final List<InputRow> after;
        final int back;
        final boolean finished;
        final boolean derived;
        final int passes;
        final BooleanSupplier settled;
        final java.util.function.Supplier<RouteHelperWire.State> state;

        Result(List<InputRow> plain, List<InputRow> shown, List<InputRow> after, int back, boolean finished, boolean derived, int passes, BooleanSupplier settled,
               java.util.function.Supplier<RouteHelperWire.State> state) {
            this.plain = plain;
            this.shown = shown;
            this.after = after;
            this.back = back;
            this.finished = finished;
            this.derived = derived;
            this.passes = passes;
            this.settled = settled;
            this.state = state;
        }
    }

    private final class Job {
        final Ask ask;
        final Result result;
        final int lead;
        final int ticks;
        final long began = System.nanoTime();
        final long[] states;
        final float[] yaws;
        final List<Vec3dCore> path = new ArrayList<Vec3dCore>();
        long here;
        int next;

        Job(Ask ask, Result result) {
            this.ask = ask;
            this.result = result;
            lead = result.shown.size() - result.plain.size();
            ticks = result.plain.size();
            states = new long[ticks];
            yaws = new float[ticks + 1];
            path.add(ask.place);
        }
    }

    private final MinecraftAccess mc;
    private final Simulator simulator;
    private final IntFunction<Checkpoint> checkpointAt;
    private final RouteStore store;
    private final RouteCrew crew;
    private Job job;
    private volatile String note = "";

    RouteKeeper(MinecraftAccess mc, Simulator simulator, IntFunction<Checkpoint> checkpointAt, RouteStore store, RouteCrew crew) {
        this.mc = mc;
        this.simulator = simulator;
        this.checkpointAt = checkpointAt;
        this.store = store;
        this.crew = crew;
    }

    RouteStore store() {
        return store;
    }

    String note() {
        return note;
    }

    boolean busy() {
        return job != null;
    }

    FastRoute.Start read(int row) {
        Checkpoint at = checkpointAt.apply(row);
        return at == null ? null : mc.runOnServerThread(() -> FastRoute.Start.read(simulator, at));
    }

    List<Match> find(Ask ask, int cap, List<InputRow> present) {
        List<Match> out = new ArrayList<Match>();
        for (RouteKept k : store.to(ask.goal)) {
            int from = k.after == ask.after && k.rules.equals(ask.rules) ? k.at(ask.start) : -1;
            if (from < 0 || from > 0 && (k.after != 0L || k.blocks == RouteBlocks.UNKNOWN)) continue;
            Match m = new Match(k, from);
            if (m.ticks() > cap || !k.finished || !k.build.equals(store.build())) continue;
            m.shown = same(present, k, from);
            out.add(m);
        }
        out.sort(Comparator.comparingInt(Match::ticks).thenComparingInt(m -> m.from).thenComparingDouble(m -> m.kept.rough));
        return out.size() > MOST_TRIED ? out.subList(0, MOST_TRIED) : out;
    }

    boolean knows(Ask ask) {
        return !find(ask, MOST_TICKS, Collections.<InputRow>emptyList()).isEmpty();
    }

    static boolean joins(Ask ask, Match known) {
        return ask.lead > 0 && known.from == 0 && known.kept.joint.length > 0 && known.kept.jointStart == ask.joint;
    }

    List<RouteKept> near(Ask ask) {
        return store.near(ask.place, RouteKept.region(ask.where.region()), ask.rules, NEAR_GOAL, MOST_NEAR);
    }

    private static boolean same(List<InputRow> present, RouteKept k, int from) {
        if (present.size() != k.ticks() - from) return false;
        List<InputRow> rows = k.route().rows;
        for (int i = 0; i < present.size(); i++) {
            if (!same(present.get(i), rows.get(from + i))) return false;
        }
        return true;
    }

    private static boolean same(InputRow a, InputRow b) {
        for (InputRow.Key key : InputRow.Key.ALL) {
            if (a.isKeyActive(key) != b.isKeyActive(key)) return false;
        }
        return a.isYawLocked() == b.isYawLocked() && Objects.equals(a.getYaw(), b.getYaw());
    }

    void drop(RouteKept kept) {
        store.drop(kept);
    }

    void keep(Ask ask, Result result) {
        job = result.plain.isEmpty() || result.plain.size() > MOST_TICKS ? null : new Job(ask, result);
    }

    void poll(BooleanSupplier unchanged) {
        Job j = job;
        if (j == null) return;
        boolean open = unchanged.getAsBoolean();
        long until = System.nanoTime() + STEP_NANOS;
        while (open && j.next <= j.ticks && System.nanoTime() < until) open = reads(j);
        boolean waits = open && !j.result.settled.getAsBoolean() && System.nanoTime() - j.began < PATIENCE_NANOS;
        if (open && (j.next <= j.ticks || waits)) return;
        job = null;
        final RouteHelperWire.State state = j.result.state.get();
        crew.urgent("pkc-route-keeps", () -> store(j, state)).start();
    }

    private boolean reads(Job j) {
        int i = j.next;
        FastRoute.Start at = read(j.ask.first + i);
        if (at == null) return false;
        InputRow before = i == 0 ? null : j.result.shown.get(j.lead + i - 1);
        if (i == 0) j.here = RouteKept.startHash(at, null);
        else if (i < j.ticks) j.states[i] = RouteKept.startHash(at, before);
        j.yaws[i] = at.yaw;
        j.path.add(at.position);
        j.next++;
        return true;
    }

    private void store(Job j, RouteHelperWire.State state) {
        try {
            int[] box = RouteBlocks.box(j.path, j.ask.where.region());
            long blocks = j.next <= j.ticks ? RouteBlocks.UNKNOWN : RouteBlocks.hash(mc, box, j.ask.patches, j.ask.first, j.ticks, () -> false);
            RouteKept k = new RouteKept();
            k.goal = j.ask.goal;
            k.after = j.ask.after;
            k.blocks = blocks;
            k.box = box;
            k.finished = j.result.finished && blocks != RouteBlocks.UNKNOWN;
            k.build = store.build();
            k.rules = j.ask.rules;
            k.states = j.lead > 0 ? new long[j.ticks] : j.states.clone();
            k.states[0] = j.ask.start;
            k.start = RouteHelperWire.pack(out -> RouteHelperWire.start(out, j.ask.from));
            k.region = RouteKept.region(j.ask.where.region());
            k.derived = j.result.derived;
            k.passes = j.result.passes;
            k.rough = j.next <= j.ticks ? Double.MAX_VALUE : PlanCalm.rate(j.yaws[0], Arrays.copyOfRange(j.yaws, 1, j.ticks + 1));
            k.route = packed(j.result.plain, 0, j.result);
            k.state = RouteHelperWire.pack(out -> RouteHelperWire.state(out, state));
            if (j.lead > 0) {
                k.joint = packed(j.result.shown, j.lead, j.result);
                k.jointStart = j.ask.joint;
            }
            boolean fresh = store.keep(k);
            if (j.lead > 0 && k.finished) store.keep(turned(j, k));
            note = (fresh ? "kept" : "known already") + (k.finished ? "" : ", not finished") + ", " + store.size() + " routes, " + store.bytes() / 1024 + " KB";
        } catch (Throwable e) {
            note = "not kept: " + e;
        }
    }

    void keep(Ask ask, RouteWay way, List<InputRow> rows, boolean finished, boolean derived, RouteHelperWire.State state) {
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        way.build.played(rows, keys, yaws);
        RouteKept k = new RouteKept();
        k.goal = ask.goal;
        k.after = ask.after;
        k.box = RouteBlocks.box(way.path(keys, yaws), ask.where.region());
        k.blocks = RouteBlocks.hash(mc, k.box, ask.patches, ask.first, rows.size(), () -> false);
        k.finished = finished && k.blocks != RouteBlocks.UNKNOWN;
        k.derived = derived;
        k.build = store.build();
        k.rules = ask.rules;
        k.states = new long[rows.size()];
        k.states[0] = ask.start;
        k.start = RouteHelperWire.pack(out -> RouteHelperWire.start(out, ask.from));
        k.region = RouteKept.region(ask.where.region());
        k.rough = PlanCalm.rate(ask.yaw, yaws);
        k.route = packed(rows, 0, new Result(rows, rows, null, 0, finished, derived, 0, () -> true, () -> state));
        k.state = RouteHelperWire.pack(out -> RouteHelperWire.state(out, state));
        note = store.keep(k) ? "kept before the press" : "known already";
    }

    private RouteKept turned(Job j, RouteKept plain) {
        RouteKept k = new RouteKept();
        k.goal = plain.goal;
        k.after = plain.after;
        k.blocks = plain.blocks;
        k.box = plain.box;
        k.finished = true;
        k.derived = plain.derived;
        k.passes = plain.passes;
        k.region = plain.region;
        k.build = plain.build;
        k.rules = plain.rules;
        k.states = j.states.clone();
        InputRow before = j.result.shown.get(j.lead - 1);
        k.states[0] = RouteKept.mixed(j.here, Arrays.hashCode(before.getEffectLevels()));
        k.rough = plain.rough;
        k.route = packed(j.result.shown.subList(j.lead, j.result.shown.size()), 0, j.result);
        k.state = RouteHelperWire.pack(out -> RouteHelperWire.state(out, new RouteHelperWire.State()));
        return k;
    }

    private static byte[] packed(List<InputRow> rows, int lead, Result result) {
        RouteHelperWire.Route r = new RouteHelperWire.Route();
        r.lead = lead;
        r.rows = rows;
        r.after = result.after == null ? Collections.<InputRow>emptyList() : result.after;
        r.back = result.back;
        return RouteHelperWire.pack(out -> RouteHelperWire.route(out, r));
    }
}

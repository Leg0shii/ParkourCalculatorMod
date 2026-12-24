package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Sines;
import de.legoshi.parkourcalc.core.fastsim.SimTrace;
import de.legoshi.parkourcalc.core.routesearch.CalmerLength;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteMemory;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RoutePatches;
import de.legoshi.parkourcalc.core.routesearch.RouteWarmup;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteAhead;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

public final class RouteSearchController extends RouteTas {

    private static final double KEPT_QUIET_SECONDS = 4.0;
    private static final double KEPT_QUIET_SHARE = 2.0;
    private static final int MOST_AFTER = 1002;

    private boolean warmupStarted;

    private boolean refused;
    private double gainSeconds;
    private int trimLast;
    private final RouteAhead ahead = new RouteAhead(new RouteMemory());
    private BooleanSupplier busy = () -> false;
    private static final double FAR = 30.0;
    private RemoteCheck remoteCheck;

    public RouteSearchController(InputData inputData, AngleSolverState solverState, Simulator simulator,
                                 MinecraftAccess mc, IntFunction<Checkpoint> checkpointAt, Runnable ensureSimulated,
                                 IntConsumer onUserChange) {
        super(inputData, solverState, simulator, mc, checkpointAt, ensureSimulated, onUserChange);
    }

    private void noteResult() {
        boolean over = phase == Phase.FOUND || phase == Phase.FAILED;
        if (over && !resultNoted) {
            long rows = inputData.rowSignatureHash();
            resultRows = takenBack ? ~rows : rows;
            failedSignature = tasSignature();
        }
        resultNoted = over;
        takenBack = false;
        if (phase == Phase.RUNNING && liveTicks != gainTicks) {
            gainTicks = liveTicks;
            gainSeconds = elapsedSeconds();
        }
    }

    void setPrefersCalmer(BooleanSupplier prefersCalmer) {
        this.prefersCalmer = prefersCalmer;
    }

    void setPlaceAt(IntFunction<Vec3dCore> placeAt) {
        this.placeAt = placeAt;
    }

    int pressedAt() {
        return pressedAt < 0 || insertedAt < 0 ? -1 : insertedAt + pressedAt;
    }

    int[] pressedTicks() {
        if (pressedAt() < 0) return new int[0];
        int[] out = pressClicks.clone();
        for (int i = 0; i < out.length; i++) out[i] += insertedAt;
        return out;
    }

    private volatile RouteRun remote;
    private RouteBefore before;
    private long beforeSignature;
    private long beforeSince;
    private boolean beforeAsked;
    private RouteRun taken;
    private boolean beforePresses;
    private int beforeLead;
    private RouteKeeper keeper;
    private RouteKeeper.Ask keptAsk;
    private static final int KEPT_NEAR = 1;
    private static final int KEPT_NONE = 2;
    private int keptFrom;
    private long servedAsk;
    private String keptRules;
    private List<InputRow> beforeJoint;
    private boolean remoteOff;
    private boolean remoteRefused;
    private boolean remoteOffers;
    private boolean trimKeepsLater;
    private RouteHelperWire.Press asked;
    private List<InputRow> remoteAfter = Collections.emptyList();
    private int remoteBack;

    boolean searchesOutside() {
        return remote != null;
    }

    private boolean goesAway() {
        return !remoteOff && RouteHelper.isReady();
    }

    private String rulesVersion() {
        FastWorld probe = mc.runOnServerThread(() -> mc.snapshotFastWorld(0, 0, 0, 0, 0, 0, Collections.<BlockPatch>emptyList()));
        return probe == null ? "" : probe.rules().version;
    }

    private boolean checksRemoteInSteps(RouteHelperWire.Route r) {
        return r.lead == 0 && r.first == searchEnd && r.blocks.isEmpty();
    }

    private final class RemoteCheck {
        final RouteHelperWire.Route route;
        final long began = System.nanoTime();
        private Checkpoint at = searchStart;
        private int tick;
        private boolean lands;

        RemoteCheck(RouteHelperWire.Route route) {
            this.route = route;
        }

        boolean step() {
            return mc.runOnServerThread(this::play);
        }

        private boolean play() {
            long until = System.nanoTime() + CHECK_STEP_NANOS;
            simulator.restoreCheckpoint(at);
            try {
                while (tick < route.rows.size()) {
                    simulator.setBlockPatches(searchPatches.at(searchEnd + tick));
                    simulator.applyInput(route.rows.get(tick));
                    simulator.tick();
                    tick++;
                    if (tick < route.rows.size() && System.nanoTime() >= until) {
                        at = simulator.saveCheckpoint();
                        return false;
                    }
                }
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
            lands = goal.reached(RouteProbe.read(simulator));
            return true;
        }
    }

    private void forgetRemote() {
        RouteRun r = remote;
        remote = null;
        remoteCheck = null;
        remoteRefused = false;
        remoteOffers = false;
        if (r != null) r.forget();
    }

    private boolean startsHelper(int e, Vec3dCore from) {
        boolean trims = mode == Mode.SHORTEN;
        boolean span = !trims && spanFirst >= 0;
        int next = trims ? trimLast + 1 : span ? spanFirst + spanRows : endIndex();
        RouteHelperWire.Press p = new RouteHelperWire.Press();
        p.start = e;
        p.end = next;
        p.span = span;
        p.trims = trims;
        p.keepsLater = trims && trimKeepsLater;
        p.fewer = fewer;
        asked = p;
        if (next > inputData.size()) return false;
        int[] box = FastRoute.box(from, goal.region());
        if (box == null) return false;
        endAt = e;
        p.lead = trims ? 0 : joinLead;
        p.spanRows = trims ? trimFrom : spanRows;
        if (hint != null) p.hint.addAll(hint);
        p.threads = fastThreads;
        p.box = box;
        tellRows(p, span || trims ? Math.min(inputData.size(), next + MOST_AFTER) : next + 1);
        long began = System.nanoTime();
        Sines.follow(mc::sineAndCosine);
        boolean away = goesAway() && Sines.kind() != Sines.Kind.ASKED && (trims || next < inputData.size());
        boolean goesOn = away && taken != null && p.lead == beforeLead;
        if (taken != null && !goesOn) taken.forget();
        remote = goesOn ? taken : away ? RouteHelper.press(p, mc) : null;
        taken = null;
        stage(remote == null ? "search in the game" : goesOn ? "own process, begun before the press" : "own process", began, 0, 0);
        if (remote == null) remote = RouteLocalRun.begin(p, mc);
        return true;
    }

    private void tellRows(RouteHelperWire.Press p, int all) {
        int e = p.start;
        int next = p.end;
        p.first = Math.max(0, e - Math.max(RETRY_ROWS, p.lead) - 1);
        p.goalAtEnd = endRowId >= 0 && endIndex() == next;
        p.presses = pressesButtons.getAsBoolean();
        for (int i = p.first; i < all; i++) {
            p.rows.add(inputData.get(i));
        }
        for (int i = p.first; i <= Math.min(next, inputData.size() - 1); i++) {
            p.pitches.add(pitchAt.apply(i));
        }
        for (int i = e; i <= Math.min(next, inputData.size() - 1); i++) {
            TickConstraints at = solverState.tickConstraintsOrNull(i);
            p.constraints.add(at == null ? Collections.<Constraint>emptyList() : at.getConstraints());
        }
        if (inputData.getBlockOverrides() != null) p.overrides.addAll(inputData.getBlockOverrides().all());
        mc.runOnServerThread(() -> {
            for (int i = p.first; i <= e; i++) {
                Checkpoint at = checkpointAt.apply(i);
                p.starts.add(at == null ? null : FastRoute.Start.read(simulator, at));
            }
            Checkpoint after = all > next + 1 ? checkpointAt.apply(next) : null;
            if (after != null) p.after = FastRoute.Start.read(simulator, after);
            return null;
        });
    }

    private void lookBefore() {
        RouteBefore look = before;
        if (look == null) return;
        look.poll();
        boolean ready = phase() == Phase.IDLE && canSearch() && !busy.getAsBoolean();
        long now = System.nanoTime();
        long signature = ready ? aheadSignature() : 0L;
        if (signature != beforeSignature) {
            beforeSignature = signature;
            beforeSince = now;
            beforeAsked = false;
            look.drop();
            return;
        }
        if (!ready || beforeAsked || now - beforeSince < RouteBefore.WAIT_NANOS || remote != null && !remote.state().done || !RouteHelper.isReady()) return;
        beforeAsked = true;
        beforePresses = pressesButtons.getAsBoolean();
        int lead = jointLead(startIndex());
        beforeLead = lead;
        RouteKeeper.Ask ask = endAsk();
        if (ask == null) return;
        int e = ask.first;
        int next = endIndex();
        int[] box = FastRoute.box(ask.place, ask.where.region());
        if (box == null || RouteChunks.refusal(mc, ask.place, ask.where.region()) != null) return;
        if (look.had(ask) || keeper.knows(ask)) return;
        List<RouteKept> near = keeper.near(ask);
        look.begin(ask, near.isEmpty() ? null : new RouteNearRun(ask, near, Integer.MAX_VALUE, MAX_TICKS, true, keeper.store().build()).onlyBends(), known -> {
            RouteHelperWire.Press p = new RouteHelperWire.Press();
            p.start = e;
            p.end = next;
            p.span = true;
            p.spanRows = next - e;
            p.lead = lead;
            p.threads = fastThreads;
            p.most = RouteBefore.THREADS;
            p.box = box;
            if (known != null) p.hint.addAll(known);
            tellRows(p, next + 1);
            Sines.follow(mc::sineAndCosine);
            return Sines.kind() == Sines.Kind.ASKED ? null : RouteHelper.press(p, mc);
        });
    }

    RouteKeeper.Ask endAsk() {
        int e = startIndex();
        int next = endIndex();
        if (next < e || next >= inputData.size() || !isClosing(next) || !oldPress.isEmpty()) return null;
        FastRoute.Start from = keeper.read(e);
        if (from == null) return null;
        ConstraintGoal plain = new ConstraintGoal(solverState.tickConstraintsOrNull(next).getConstraints());
        if (!FastRoute.inReach(from.position, plain.region())) return null;
        ConstraintGoal where = new ConstraintGoal(plain.constraints(), ground.surfaceHint(plain.region(), from.position.y));
        return new RouteKeeper.Ask(e, from, inputData.get(Math.max(0, e - 1)), where, pressesButtons.getAsBoolean() ? 1 : 0, 0L, 0, 0L, frozenPatches(), rules());
    }

    private String rules() {
        if (keptRules == null || keptRules.isEmpty()) keptRules = rulesVersion();
        return keptRules;
    }

    private void limit(RunGroup own, int threads) {
        own.limit(threads);
    }

    private void pollRemote() {
        if (phase != Phase.RUNNING) return;
        RouteRun r = remote;
        boolean trims = mode == Mode.SHORTEN;
        boolean changed = tasSignature() != rowsSignature || !trims && liveTicks == 0 && startIndex() != endAt;
        RouteHelperWire.State s = r.state();
        boolean over = s.over || r.broken();
        elapsedNanos = System.nanoTime() - searchStartedNanos;
        if (changed) {
            forgetRemote();
            if (liveTicks == 0) {
                fail("Stopped: the TAS changed");
                return;
            }
            takenBack = true;
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (r instanceof RouteHelper.Run && !userStopped) {
            RouteHelper.Run begun = (RouteHelper.Run) r;
            if (begun.outdated()) {
                forgetRemote();
                searchesAnew(KEPT_NONE);
                stage("the blocks have changed since the goal was marked", System.nanoTime(), 0, 0);
                return;
            }
            if (begun.comparing()) return;
        }
        if (remoteCheck == null) {
            RouteHelperWire.Route route = r.take();
            if (route != null && checksRemoteInSteps(route)) remoteCheck = new RemoteCheck(route);
            else if (route != null) showRemote(route);
        }
        if (remoteCheck != null) {
            if (remoteCheck.step()) {
                showRemote(remoteCheck.route);
                remoteCheck = null;
            }
            return;
        }
        if (remoteRefused && liveTicks == 0 && !userStopped) {
            searchesAfter(r);
            return;
        }
        if (!over || !remoteRefused && r.waiting()) return;
        nothingToPress = s.nothingToPress;
        if (liveTicks > 0) {
            if (r.known() && joinsKnown()) return;
            if (!r.known() && !userStopped && r.broken() && pressedAt < 0 && goesOnInside()) return;
            if (r instanceof RouteKeptRun && !((RouteKeptRun) r).note().isEmpty()) stage("kept [" + ((RouteKeptRun) r).note() + "]", searchStartedNanos, liveTicks, liveTicks);
            if (r instanceof RouteNearRun) stage("near routes [" + ((RouteNearRun) r).note() + "]", searchStartedNanos, 0, liveTicks);
            remoteOffers = pressedAt < 0;
            if (!trims) rememberWritten();
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (!userStopped && (r.broken() || s.failure == null)) {
            searchesAfter(r);
            return;
        }
        if (!trims && !userStopped && RouteChunks.gapOnTheWay(mc, ground.startPosition(searchStart), goal.region())) fail(RouteChunks.BETWEEN);
        else fail(s.failure == null ? "Stopped" : s.failure);
    }

    void setKept(RouteStore store) {
        keeper = store == null ? null : new RouteKeeper(mc, simulator, checkpointAt, store, crew);
        before = keeper == null ? null : new RouteBefore(mc, crew, keeper, MAX_TICKS);
        if (store != null) store.open();
    }

    private boolean startsKept(int e) {
        keptAsk = null;
        beforeJoint = null;
        if (keeper == null || mode != Mode.ROUTE) return false;
        long began = System.nanoTime();
        boolean span = spanFirst >= 0;
        int next = span ? spanFirst + spanRows : endIndex();
        FastRoute.Start from = keeper.read(e);
        if (from == null || next < e) return false;
        long after = 0L;
        if (next < inputData.size() && !isClosing(next)) {
            FastRoute.Start end = keeper.read(next);
            if (end == null) return false;
            after = RouteKept.mixed(RouteKept.startHash(end, null), RouteKept.rowsHash(inputData.getRows().subList(next, Math.min(inputData.size(), next + MOST_AFTER))));
            for (BlockOverride o : searchOverrides) after = RouteKept.mixed(RouteKept.mixed(after, BlockPatch.posKey(o.x, o.y, o.z)), 31L * o.startTick + o.endTick);
        }
        FastRoute.Start joined = joinLead > 0 ? keeper.read(e - joinLead) : null;
        keptAsk = new RouteKeeper.Ask(e, from, inputData.get(Math.max(0, e - 1)), goal, pressesButtons.getAsBoolean() ? 1 : 0, after,
                joinLead, joined == null ? 0L : RouteKept.startHash(joined, null), searchPatches, rules());
        if (taken != null) return false;
        List<RouteKeeper.Match> known = keptFrom > 0 ? Collections.<RouteKeeper.Match>emptyList() : keeper.find(keptAsk, spanCap, span ? RouteRows.copies(inputData.getRows().subList(e, next)) : Collections.<InputRow>emptyList());
        boolean shown = false;
        for (RouteKeeper.Match m : known) shown |= m.shown;
        boolean trusts = keptAsk.after == 0L && !shown;
        long asks = RouteKept.mixed(RouteKept.mixed(keptAsk.start, keptAsk.goal), keptAsk.after);
        if (servedAsk != asks) servedAsk = 0L;
        if (servedAsk != 0L && !known.isEmpty()) {
            RouteKeeper.Match best = known.get(0);
            List<InputRow> rows = best.kept.route().rows;
            hint = RouteRows.copies(rows.subList(best.from, rows.size()));
            stage("known route served before, searching on from it", began, 0, best.ticks());
            return false;
        }
        if (shown) known = Collections.<RouteKeeper.Match>emptyList();
        List<RouteKept> near = !known.isEmpty() || fewer || keptFrom >= KEPT_NONE ? Collections.<RouteKept>emptyList() : keeper.near(keptAsk);
        if (known.isEmpty() && near.isEmpty()) return false;
        RouteHelperWire.Press p = new RouteHelperWire.Press();
        p.start = e;
        p.end = next;
        p.span = span;
        p.fewer = fewer;
        asked = p;
        endAt = e;
        if (known.isEmpty()) {
            RouteNearRun bends = new RouteNearRun(keptAsk, near, spanCap, MAX_TICKS, trusts, keeper.store().build());
            remote = bends;
            bends.begin(crew, mc);
            stage("near routes, " + near.size() + " known", began, 0, 0);
            return true;
        }
        servedAsk = asks;
        RouteKeptRun run = new RouteKeptRun(keptAsk, known, MAX_TICKS, keeper.store());
        remote = run;
        run.begin(crew, mc);
        stage("kept route from tick " + known.get(0).from, began, 0, known.get(0).ticks());
        return true;
    }

    private void keepRoute() {
        if (keeper == null) return;
        RouteKeeper.Ask ask = keptAsk;
        if (ask != null && phase != Phase.RUNNING) {
            keptAsk = null;
            if (phase == Phase.FOUND && (!(remote instanceof RouteKeptRun) || ((RouteKeptRun) remote).fresh()) && pressedAt < 0 && liveTicks > 0 && insertedAt == ask.first
                    && searchEnd == ask.first && tasSignature() == rowsSignature && ask.first + liveTicks <= inputData.size()) keep(ask);
        }
        if (keeper.busy()) keeper.poll(() -> phase == Phase.FOUND && tasSignature() == rowsSignature);
    }

    private void keep(RouteKeeper.Ask ask) {
        int lead = beforeJoint == null ? 0 : turnedBefore;
        if (lead > 0 && lead != ask.lead) return;
        List<InputRow> shown = RouteRows.copies(inputData.getRows().subList(ask.first - lead, ask.first + liveTicks));
        List<InputRow> plain = lead > 0 ? beforeJoint : shown;
        if (plain.size() != liveTicks) return;
        boolean settled = secondsSinceGain() >= Math.max(KEPT_QUIET_SECONDS, KEPT_QUIET_SHARE * gainSeconds);
        boolean whole = (!userStopped || settled);
        int next = ask.first + liveTicks;
        RouteKept was = remote instanceof RouteKeptRun ? ((RouteKeptRun) remote).kept() : null;
        keeper.keep(ask, new RouteKeeper.Result(plain, shown, ask.after == 0L ? null : RouteRows.copies(rowsAfter(next)), backTicks, whole, was == null ? remote instanceof RouteNearRun : was.derived, was == null ? userStopped ? 0 : RouteKept.SETTLED : ((RouteKeptRun) remote).passes(),
                () -> !lookingForCalmer(), this::endState));
    }

    private RouteHelperWire.State endState() {
        if (remote != null) return remote.state();
        RouteHelperWire.State s = new RouteHelperWire.State();
        tellLonger(s);
        return s;
    }

    private boolean joinsKnown() {
        if (joining == null) return smoothsJoint();
        if (joining.running()) return true;
        RouteJoint done = joining;
        joining = null;
        showJoint(done);
        return false;
    }

    private void searchesAfter(RouteRun r) {
        boolean refused = remoteRefused;
        if (!r.known()) {
            stage(refused ? "own process: the game refused its route" : "own process ended", System.nanoTime(), 0, 0);
            searchesInside();
            return;
        }
        boolean exact = r instanceof RouteKeptRun;
        String why = refused ? "known route refused by the game" : exact ? "kept route: the blocks have changed" : "near routes [" + ((RouteNearRun) r).note() + "]";
        if (!exact) hint = ((RouteNearRun) r).hint();
        if (refused && exact) keeper.drop(((RouteKeptRun) r).kept());
        searchesAnew(exact ? KEPT_NEAR : KEPT_NONE);
        stage(why, System.nanoTime(), 0, 0);
    }

    private void searchesAnew(int from) {
        keptFrom = from;
        try {
            searchesAgain();
        } finally {
            keptFrom = 0;
            hint = null;
        }
    }

    private void searchesInside() {
        remoteOff = true;
        try {
            searchesAgain();
        } finally {
            remoteOff = false;
        }
    }

    private void searchesAgain() {
        RouteHelperWire.Press p = asked;
        phase = Phase.IDLE;
        if (p.trims && p.keepsLater) shortenSpan(p.start, p.end - 1);
        else if (p.trims) shorten(p.start, p.end - 1);
        else if (p.fewer) improvePress(p.start, p.end - 1);
        else if (p.span) searchSpan(p.start, p.end - 1);
        else press();
    }

    private boolean goesOnInside() {
        boolean later = asked.span || asked.keepsLater;
        Mode was = mode;
        int ticks = liveTicks;
        int first = searchEnd;
        int from = trimFrom;
        forgetRemote();
        remoteOff = true;
        phase = Phase.IDLE;
        try {
            if (later) shortenSpan(first, first + ticks - 1);
            else shorten(first, first + ticks - 1);
        } finally {
            remoteOff = false;
        }
        if (phase == Phase.RUNNING) {
            stage("own process ended, the search goes on in the game", System.nanoTime(), ticks, ticks);
            return true;
        }
        mode = was;
        trimFrom = from;
        liveTicks = ticks;
        foundTicks = ticks;
        insertedAt = first;
        failure = null;
        return false;
    }

    private void settleRemote() {
        RouteRun r = remote;
        if (r == null || phase == Phase.RUNNING) return;
        if (resultIsOld()) {
            forgetRemote();
            return;
        }
        RouteHelperWire.State s = r.state();
        if (!remoteOffers || phase != Phase.FOUND || s.longer == null || tasSignature() != rowsSignature) return;
        remoteOffers = false;
        if (s.longer.size() - s.lead <= liveTicks) return;
        if (s.lead > 0) {
            if (s.lead == turnedBefore && passes(s.lead, s.longer, searchPatches)) offerJoint(searchEnd - s.lead, s.lead,
                    RouteRows.copies(inputData.getRows().subList(searchEnd - s.lead, searchEnd + liveTicks)), s.shortTurns, s.longer, s.longerTurns);
            return;
        }
        if (turnedBefore > 0 || !passes(0, s.longer, searchPatches)) return;
        offerRemote(s);
    }

    void offerRemote(RouteHelperWire.State s) {
        List<InputRow> all = inputData.getRows();
        int next = searchEnd + liveTicks;
        int kept = s.longerAfter.size();
        if (next + kept > all.size()) return;
        List<InputRow> after = RouteRows.copies(all.subList(next, next + kept));
        List<InputRow> moved = RouteRows.copies(after);
        for (int i = 0; i < kept; i++) steer(moved.get(i), s.longerAfter.get(i));
        List<BlockOverride> overrides = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        boolean later = mode == Mode.SHORTEN || spanFirst >= 0;
        PathChoice choice = new PathChoice();
        choice.first = searchEnd;
        choice.paths.add(new Path(s.shortTurns, RouteRows.copies(all.subList(searchEnd, next)), after, overrides, backTicks));
        choice.paths.add(new Path(s.longerTurns, s.longer, moved, later ? RouteRows.shifted(overrides, searchEnd, next - 1, s.longer.size()) : overrides, s.longerBack));
        pathChoice = choice;
    }

    private static void steer(InputRow row, InputRow like) {
        if (!Objects.equals(row.getYaw(), like.getYaw())) row.setYaw(like.getYaw());
        if (!Objects.equals(row.getPitch(), like.getPitch())) row.setPitch(like.getPitch());
        for (InputRow.Key k : InputRow.Key.ALL) if (row.isKeyActive(k) != like.isKeyActive(k)) row.setKeyActive(k, like.isKeyActive(k));
    }

    private void showRemoteJoint(RouteHelperWire.Route r) {
        if (r.first != searchEnd || r.lead != joinLead || pressedAt >= 0 || r.rows.size() != r.lead + liveTicks) return;
        long began = System.nanoTime();
        boolean lands = passes(r.lead, r.rows, searchPatches);
        stage("joint", began, 0, lands ? r.lead : 0);
        if (!lands) return;
        turnRows(searchEnd - r.lead, r.lead, r.rows);
        joinLead = 0;
        onUserChange.accept(searchEnd - r.lead);
        rowsSignature = tasSignature();
    }

    private void showRemote(RouteHelperWire.Route r) {
        if (r.lead > 0) {
            showRemoteJoint(r);
            return;
        }
        if (liveTicks == 0 && r.first != searchEnd && r.first < endAt) {
            Checkpoint cp = checkpointAt.apply(r.first);
            if (cp == null) return;
            searchStart = cp;
            searchEnd = r.first;
            replaced = endAt - r.first + spanRows;
            startsInAir = false;
        }
        int most = liveTicks > 0 ? liveTicks : mode == Mode.SHORTEN ? trimFrom : spanCap;
        if (r.first != searchEnd || r.rows.isEmpty() || r.rows.size() > most) return;
        final BlockOverrides blocks = new BlockOverrides();
        List<BlockOverride> own = new ArrayList<BlockOverride>(searchOverrides);
        own.addAll(r.blocks);
        blocks.replaceAll(own);
        RemoteCheck done = remoteCheck != null && remoteCheck.route == r ? remoteCheck : null;
        long began = done != null ? done.began : System.nanoTime();
        boolean lands = done != null ? done.lands : passes(0, r.rows, r.blocks.isEmpty() ? searchPatches : row -> blocks.patchesAtRow(row));
        stage(!lands ? "verify-failed" : done != null ? "verify in steps" : "verify", began, r.rows.size(), lands ? r.rows.size() : 0);
        if (!lands) {
            remoteRefused = true;
            return;
        }
        if (firstFoundNanos == 0L) firstFoundNanos = System.nanoTime();
        remoteAfter = r.after;
        remoteBack = r.back;
        if (mode == Mode.SHORTEN) {
            replaceTrim(r.rows);
            if (firstInsertNanos == 0L) firstInsertNanos = began;
            liveSource = r.source;
            rowsSignature = tasSignature();
            return;
        }
        dropPress();
        place(r.rows, r.source);
        steerBack(r.rows, searchEnd);
        if (!r.blocks.isEmpty() || r.clicks.length > 0) {
            pressBlocks = r.blocks;
            pressedAt = r.clicks[0];
            pressClicks = r.clicks;
            List<BlockOverride> live = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
            live.addAll(pressBlocks);
            inputData.getBlockOverrides().replaceAll(live);
        }
        onUserChange.accept(searchEnd);
        rowsSignature = tasSignature();
    }

    private boolean passes(int lead, List<InputRow> rows, RoutePatches patches) {
        final Checkpoint cp = lead > 0 ? joinStart : searchStart;
        final int first = searchEnd - lead;
        final ConstraintGoal g = goal;
        final ConstraintGoal between = joinBetween;
        return mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(cp);
            try {
                for (int i = 0; i < rows.size(); i++) {
                    if (lead > 0 && i == lead && !between.reached(RouteProbe.read(simulator))) return false;
                    simulator.setBlockPatches(patches.at(first + i));
                    simulator.applyInput(rows.get(i));
                    simulator.tick();
                }
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
            return g.reached(RouteProbe.read(simulator));
        });
    }

    boolean lookingForCalmer() {
        return remote != null && phase != Phase.RUNNING && remote.state().choosing;
    }

    double secondsSinceGain() {
        return Math.max(0.0, elapsedSeconds() - gainSeconds);
    }

    boolean keepsOldRows() {
        return spanFirst >= 0 && spanCap < Integer.MAX_VALUE;
    }

    boolean refused() {
        return refused;
    }

    int addNextEnd() {
        if (isRunning()) return -1;
        endRowId = -1;
        return addEnd();
    }

    @Override
    int allWorkers() {
        return workersOn(Runtime.getRuntime().availableProcessors());
    }

    public void shorten(int first, int last) {
        if (!canShorten()) return;
        leaveSpan();
        freesMiddle = false;
        forgetAfter();
        endWarmup();
        mode = Mode.SHORTEN;
        insertedAt = -1;
        joint = null;
        replaced = 0;
        trimFirst = first;
        trimLast = last;
        trimFrom = last - first + 1;
        elapsedNanos = 0;
        foundTicks = 0;
        String refused = trimRefusal(first, last);
        if (refused != null) {
            fail(refused);
            return;
        }
        ensureSimulated.run();
        Checkpoint cp = checkpointAt.apply(first);
        if (cp == null) {
            fail("The simulation does not reach Start yet");
            return;
        }
        final List<InputRow> human = new ArrayList<InputRow>(trimFrom);
        for (int i = first; i <= last; i++) human.add(inputData.get(i).copy());
        final RoutePatches p = frozenPatches();
        final RouteProbe end = ground.played(human, cp, p, first);
        ConstraintGoal g = trimGoal(last + 1, end);
        if (g == null) {
            fail("Your path is in the air at End. Pick a tick on the ground or put X or Z constraints on it");
            return;
        }
        if (!g.reached(end)) {
            fail("Your rows do not reach the goal at End. Recalculate can search a way there");
            return;
        }
        goal = g;
        trimEndYaw = end.yaw;
        Vec3dCore startPos = ground.startPosition(cp);
        if (!FastRoute.inReach(startPos, goal.region())) {
            fail(TOO_FAR);
            return;
        }
        searchStart = cp;
        searchEnd = first;
        searchPatches = p;
        final AABB region = goal.region();
        failure = null;
        phase = Phase.RUNNING;
        resultNoted = false;
        gainTicks = 0;
        gainSeconds = 0.0;
        trimStarted = System.nanoTime();
        searchStartedNanos = trimStarted;
        resetOffers(trimFrom);
        rowsSignature = tasSignature();
        userStopped = false;
        stops = 0;
        runLogPending = true;
        spent = true;
        RouteHeap.mark();
        firstFoundNanos = 0L;
        synchronized (stages) {
            stages.setLength(0);
        }
        if (!startsHelper(first, startPos)) fail(TOO_FAR);
    }

    private boolean smoothsJoint() {
        if (joinLead == 0 || stops > 1 || pressedAt >= 0 || (remote == null || !remote.known())) return false;
        int next = searchEnd + liveTicks;
        if (next < inputData.size() && !isClosing(next)) return false;
        List<InputRow> all = inputData.getRows();
        List<InputRow> route = all.subList(searchEnd, next);
        if (joinLead + liveTicks > RouteJoint.MOST_TICKS || !RouteJoint.rough(route)) return false;
        int first = searchEnd - joinLead;
        List<InputRow> longer = null;
        CalmerLength.Result calmer = feed.longer();
        if (calmer != null && calmer.rows.size() > liveTicks && verify(calmer.rows) == null) {
            longer = RouteRows.copies(all.subList(first, searchEnd));
            longer.addAll(RouteRows.copies(calmer.rows));
        }
        joining = new RouteJoint(mc, simulator, joinStart, first, joinLead, RouteRows.copies(all.subList(first, next)), longer,
                searchPatches, joinBetween, goal, workerCount(), crew);
        joinLead = 0;
        joinSignature = rowsSignature;
        joining.begin();
        return true;
    }

    @Override
    void turnRows(int first, int lead, List<InputRow> rows) {
        List<InputRow> all = inputData.getRows();
        beforeJoint = RouteRows.copies(all.subList(first + lead, first + rows.size()));
        List<InputRow> fresh = RouteRows.copies(rows);
        for (int i = 0; i < fresh.size(); i++) all.set(first + i, fresh.get(i));
        rows.subList(lead, rows.size());
        turnedBefore = lead;
    }

    @Override
    public void showPath(int path) {
        PathChoice choice = pathChoice();
        if (choice == null || path == choice.shown || path < 0 || path >= choice.paths.size()) return;
        Path to = choice.paths.get(path);
        List<InputRow> fresh = RouteRows.copies(to.rows);
        int first = choice.first;
        int current = choice.ticks(choice.shown);
        int same = Math.min(current, fresh.size());
        List<InputRow> all = inputData.getRows();
        for (int i = 0; i < same; i++) all.set(first + i, fresh.get(i));
        if (fresh.size() > same) {
            all.addAll(first + same, fresh.subList(same, fresh.size()));
            solverState.onRowsInserted(first + same, fresh.size() - same, inputData.size());
        } else if (current > same) {
            List<Integer> drop = new ArrayList<Integer>(current - same);
            for (int i = first + current - 1; i >= first + same; i--) drop.add(i);
            inputData.removeRows(drop);
            solverState.onRowsRemoved(drop);
        }
        int next = first + fresh.size();
        for (int i = 0; i < to.after.size(); i++) all.set(next + i, to.after.get(i).copy());
        inputData.getBlockOverrides().replaceAll(to.overrides);
        choice.shown = path;
        liveTicks = fresh.size() - choice.lead;
        foundTicks = liveTicks;
        if (mode == Mode.SHORTEN) fresh.size();
        to.rows.subList(choice.lead, to.rows.size());
        backTicks = to.ticksBack;
        if (spanFirst >= 0) spanCurrent = liveTicks;
        if (mode == Mode.ROUTE) rememberWritten();
        onUserChange.accept(first);
        rowsSignature = tasSignature();
        resultNoted = false;
    }

    boolean isFar() {
        int last = inputData.size() - 1;
        int end = endIndex() >= 0 ? endIndex() : last >= 0 && isBlankLanding(last) ? last : solverState.getRouteEndTick();
        boolean closes = end >= 0 && end <= last && isBlankLanding(end);
        int start = closes ? end > 1 && isBlankLanding(end - 1) ? end - 1 : end : solverState.getRouteStartTick();
        Vec3dCore from = end < 0 || end > last || start < 0 ? null : placeAt.apply(start);
        TickConstraints at = from == null ? null : solverState.tickConstraintsOrNull(end);
        if (at == null || at.getConstraints().isEmpty()) return false;
        AABB to = new ConstraintGoal(at.getConstraints()).region();
        double x = Math.max(0.0, Math.max(to.min.x - from.x, from.x - to.max.x));
        double y = Math.max(0.0, Math.max(to.min.y - from.y, from.y - to.max.y));
        double z = Math.max(0.0, Math.max(to.min.z - from.z, from.z - to.max.z));
        return x * x + y * y + z * z > FAR * FAR;
    }

    public void windowShown(boolean solving) {
        boolean far = isFar();
        if (before != null && phase == Phase.IDLE && RouteHelper.changes(far)) {
            before.drop();
            beforeAsked = false;
        }
        if (mc.isReady() && RouteHelper.wanted(this::rulesVersion, remote != null || !isRunning(), far)) return;
        if (warmupStarted || isRunning() || solving || !mc.isReady()) return;
        warmupStarted = true;
        Thread t = warming.thread("warmup", "pkc-route-warmup", () -> {
            try {
                FastWorld probe = mc.runOnServerThread(() -> mc.snapshotFastWorld(0, 0, 0, 0, 0, 0,
                        Collections.<BlockPatch>emptyList()));
                if (probe == null || warmupCancel.get()) {
                    warmupNote = "warm-up skipped";
                    return;
                }
                long t0 = System.nanoTime();
                SimTrace.enter("warmup");
                int found = RouteWarmup.run(probe.rules(), RouteWarmup.DEFAULT_NANOS, RouteWarmup.threads(), warmupCancel);
                warmupNote = String.format(Locale.ROOT, "warm-up %d found in %.1fs%s", found, (System.nanoTime() - t0) / 1e9,
                        warmupCancel.get() ? ", cancelled" : "");
            } catch (Throwable e) {
                warmupNote = "warm-up failed: " + e;
            } finally {
                SimTrace.enter(null);
            }
        });
        t.start();
    }

    @Override
    void press() {
        taken = takesOver() ? before.handOver(fastThreads) : null;
        endWarmup();
        mode = Mode.ROUTE;
        searchStartedNanos = System.nanoTime();
        String was = SimTrace.enter("setup");
        try {
            begin();
        } finally {
            SimTrace.enter(was);
            if (taken != null) taken.forget();
            taken = null;
        }
    }

    private boolean takesOver() {
        return before != null && before.handsOver() && !fewer && hint == null && goesAway()
                && (spanFirst < 0 || spanFirst == startIndex() && spanFirst + spanRows == endIndex()) && aheadSignature() == beforeSignature
                && pressesButtons.getAsBoolean() == beforePresses;
    }

    private void endWarmup() {
        if (before != null) before.drop();
        warmupCancel.set(true);
        if (warming.alive() > 0) warming.halt();
    }

    private void begin() {
        synchronized (stages) {
            stages.setLength(0);
        }
        firstFoundNanos = 0L;
        insertedAt = -1;
        resetOffers(Integer.MAX_VALUE);
        userStopped = false;
        stops = 0;
        runLogPending = true;
        spent = true;
        RouteHeap.mark();
        joint = null;
        boolean span = spanFirst >= 0;
        oldPress = span ? pressedIn(spanFirst, spanFirst + spanRows - 1) : Collections.<BlockOverride>emptyList();
        String refused = span ? spanRefusal(spanFirst, spanFirst + spanRows - 1) : null;
        if (refused != null) {
            fail(refused);
            return;
        }
        ensureSimulated.run();
        int e = span ? spanFirst : startIndex();
        if (!span && e < endIndex()) joint = solverState.tickConstraints(e).copy().getConstraints();
        Checkpoint cp = checkpointAt.apply(e);
        if (cp == null) {
            fail("The simulation does not reach Start yet");
            return;
        }
        ConstraintGoal plain = span ? spanGoal(cp) : new ConstraintGoal(solverState.tickConstraintsOrNull(endIndex()).getConstraints());
        if (plain == null) {
            fail("End needs X or Z constraints, or rows before it that land there");
            return;
        }
        RouteProbe from = mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(cp);
            return RouteProbe.read(simulator);
        });
        Vec3dCore startPos = from.position;
        if (!FastRoute.inReach(startPos, plain.region())) {
            fail(TOO_FAR);
            return;
        }
        String unloaded = RouteChunks.refusal(mc, startPos, plain.region());
        if (unloaded != null) {
            fail(unloaded);
            return;
        }
        startsInAir = ground.inAir(from);
        goal = new ConstraintGoal(plain.constraints(), ground.surfaceHint(plain.region(), startPos.y));
        searchPatches = span ? frozenPatches(live -> RouteRows.shifted(beforeOld(live), spanFirst, spanFirst + spanRows - 1, MAX_TICKS)) : frozenPatches();
        List<BlockOverride> live = inputData.getBlockOverrides() == null ? Collections.<BlockOverride>emptyList()
                : new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        searchOverrides = span ? RouteRows.shifted(beforeOld(live), spanFirst, spanFirst + spanRows - 1, MAX_TICKS) : live;
        pressBlocks = Collections.emptyList();
        pressedAt = -1;
        nothingToPress = false;
        endAt = e;
        searchEnd = e;
        searchStart = cp;
        readJoint(e);
        replaced = 0;
        firstSource = "";
        rowsSignature = tasSignature();
        failure = null;
        elapsedNanos = 0;
        refusalNoted = false;
        phase = Phase.RUNNING;
        resultNoted = false;
        gainTicks = 0;
        gainSeconds = 0.0;
        boolean started = startsKept(e) || startsHelper(e, startPos);
        hint = null;
        if (!started) fail(TOO_FAR);
    }

    @Override
    void steerBack(List<InputRow> rows, int first) {
        if (remote != null) {
            int next = first + rows.size();
            for (int i = 0; i < remoteAfter.size() && next + i < inputData.size(); i++) steer(inputData.get(next + i), remoteAfter.get(i));
            backTicks = remoteBack;
            return;
        }
        RowsBack back = rowsBack;
        if (back == null) return;
        backTicks = 0;
    }

    @Override
    void forgetAfter() {
        afterJob = null;
        rowsBack = null;
        backTicks = 0;
    }

    @Override
    void rememberAfter(int first, int next, RoutePatches patches) {
        forgetAfter();
        if (remote != null) return;
        if (next >= inputData.size() || isClosing(next)) return;
        Checkpoint end = checkpointAt.apply(next);
        RoutePatches was = frozenPatches();
        RoutePatches stays = oldPress.isEmpty() ? was : frozenPatches(this::beforeOld);
        Supplier<RowsBack> reads = RowsBack.ask(mc, simulator, end, inputData.getRows(), first, next, patches, was, stays, placeAt);
        if (reads != null) afterJob = new AfterJob(reads);
        else rowsBack = RowsBack.of(mc, simulator, end, inputData.getRows(), first, next, patches, was, stays);
    }

    @Override
    public void cancel() {
        stopRun(false);
    }

    private void stopRun(boolean calmGoesOn) {
        if (phase == Phase.RUNNING) {
            stops++;
            long now = System.nanoTime();
            haltAt = calmGoesOn ? now + MEMORY_GRACE_NANOS : stops > 1 ? now : now + (feed.ticks() >= LONG_CALM_TICKS ? LONG_CALM_GRACE_NANOS : feed.ticks() > 0 ? CALM_GRACE_NANOS : STOP_GRACE_NANOS);
            if (stoppedAt == 0L) stoppedAt = now;
            System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] stop %d %s at %.1fs, %d threads, %d of them working", stops,
                    calmGoesOn ? "for memory" : "pressed", (now - searchStartedNanos) / 1e9, crew.running().alive(), crew.running().working()));
        }
        userStopped = true;
        if (remote != null) remote.stop();
        if (!calmGoesOn) feed.stop(true);
        if (!calmGoesOn && joining != null) joining.cancel();
    }

    public void onWorldChange() {
        onDocumentReplaced();
        ahead.close();
        if (warmupStarted) endWarmup();
        searchStart = null;
        joinStart = null;
        written.clear();
        searchPatches = null;
    }

    public void onDocumentReplaced() {
        if (before != null) before.drop();
        stopPortfolio();
        joint = null;
        leaveSpan();
        endRowId = -1;
        phase = Phase.IDLE;
        mode = Mode.ROUTE;
        failure = null;
        resetOffers(Integer.MAX_VALUE);
    }

    @Override
    public void poll() {
        long polled = System.nanoTime();
        frames.frame(polled, phase == Phase.RUNNING);
        endThreads();
        pollRun();
        frames.polled(System.nanoTime() - polled);
        settlePath();
        noteResult();
        settleRemote();
        keepRoute();
        lookBefore();
        if (runLogPending && phase != Phase.RUNNING) {
            runLogPending = false;
            System.out.println(runLine());
        }
        if (spent && phase != Phase.RUNNING) letGo();
    }

    private void endThreads() {
        RunGroup.sweep();
        long now = System.nanoTime();
        RunGroup own = crew.running();
        if (phase == Phase.RUNNING) {
            overSince = 0L;
            if (limits()) share(own);
            else own.takeTurns(0);
            if (now >= haltAt) own.halt();
            if (stoppedAt != 0L && own.halted() && now - haltAt > SLOW_STOP_NANOS) tellSlowStop(own);
            return;
        }
        own.takeTurns(0);
        boolean helps = joining != null;
        if (LIMIT > 0) limit(own, !ending ? 0 : helps ? LIMIT : 1);
        if (!ending || joining != null) return;
        if (overSince == 0L) overSince = now;
        if (own.alive() == 0) {
            if (stoppedAt != 0L) {
                System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] the last thread ended %d ms after the stop", (now - stoppedAt) / 1_000_000L));
            } else if (now - overSince > STOP_GRACE_NANOS) {
                System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] the last thread ended %d ms after the search", (now - overSince) / 1_000_000L));
            }
            PlanSearch.letGo();
            feed.letGo();
            ending = false;
            stoppedAt = 0L;
            haltAt = Long.MAX_VALUE;
            return;
        }
        if (now - overSince > (userStopped ? 0L : STOP_GRACE_NANOS)) own.halt();
        if (now - overSince > SLOW_STOP_NANOS) tellSlowStop(own);
    }

    private void share(RunGroup own) {
        int ticks = feed.ticks();
        if (ticks != markedTicks) {
            markedTicks = ticks;
            if (ticks > 0) own.ledger().mark();
        }
        boolean far = ticks >= CALM_TAKES_LONG;
        long pressedFor = System.nanoTime() - Math.max(searchStartedNanos, freedAt);
        boolean fresh = ticks == 0 ? pressedFor < FIRST_LIMIT_NANOS : !far && feed.quietNanos() < GAINS_COME_NANOS;
        limit(own, fresh ? FIRST_LIMIT : SEARCH_LIMIT);
        own.weigh(PRESS_TASK, HUNT_WEIGHT);
        own.weigh(HUNT_TASK, HUNT_WEIGHT);
        own.weigh(CALM_TASK, far ? FAR_CALM_WEIGHT : CALM_WEIGHT);
    }

    private void tellSlowStop(RunGroup group) {
        if (slowStopTold == group) return;
        slowStopTold = group;
        System.out.println("[PKC-ROUTE] threads that do not stop: " + group.busy(8));
    }

    public void shortenSpan(int first, int last) {
        trimKeepsLater = true;
        shorten(first, last);
        trimKeepsLater = false;
        freesMiddle = phase == Phase.RUNNING;
        if (freesMiddle) rememberAfter(first, last + 1, searchPatches);
    }

    private void letGo() {
        spent = false;
    }

    String runLine() {
        String result = phase == Phase.FOUND ? "found " + foundTicks + " ticks"
                : phase == Phase.FAILED ? "failed: " + failure : String.valueOf(phase).toLowerCase(Locale.ROOT);
        return String.format(Locale.ROOT, "[PKC-ROUTE] %s from tick %d, end tick %d, %s, stops %d%s, %.1fs | stages: %s| first by: %s | final by: %s | %s | calm: %s | choice: %s | gains: %s | %s | work: %s",
                mode == Mode.SHORTEN ? "shorten" : "route", searchEnd + 1, endAt + 1, result, stops, "",
                (System.nanoTime() - searchStartedNanos) / 1e9, stageTimeline(), firstSource.isEmpty() ? "-" : firstSource, liveSource.isEmpty() ? "-" : liveSource, warmupNote, feed.note() + calmNote, choiceNote, feed.ledger(), frames.note(), crew.ledger());
    }

    private void pollRun() {
        settleAfter();
        if (remote != null) pollRemote();
    }

    private void stopPortfolio() {
        feed.stop(userStopped);
    }

    private void resetOffers(int ceiling) {
        forgetRemote();
        pathChoice = null;
        feed.stop(false);
        crew.running().halt();
        crew = new RouteCrew();
        markedTicks = 0;
        if (LIMIT > 0) limit(crew.running(), FIRST_LIMIT);
        haltAt = Long.MAX_VALUE;
        overSince = 0L;
        stoppedAt = 0L;
        ending = true;
        final long began = System.nanoTime();
        feed = new RouteFeed(n -> waveOn(feedTemplate).threads(n), rows -> rateOf(rows), this::stage, calmThreads(), ceiling, began)
                .on(crew)
                .fewer(this::fewerTurns);
        liveTicks = 0;
        firstInsertNanos = 0L;
        synchronized (laneLock) {
            refusedRows.clear();
        }
    }

    private double rateOf(List<InputRow> rows) {
        throw new CancellationException("the run is over");
    }

    void setBusy(BooleanSupplier busy) {
        this.busy = busy;
    }

    private long aheadSignature() {
        int e = endIndex();
        return 1L + (31L * tasSignature(e) + e & Long.MAX_VALUE - 1L);
    }

    public boolean calmingAfterStop() {
        if (remote != null) return phase == Phase.RUNNING && userStopped && remote.state().calming;
        return phase == Phase.RUNNING && userStopped && (feed.calming() || joining != null);
    }

    private WaveRoute waveOn(InputRow template) {
        String was = SimTrace.enter("worlds");
        try {
            throw new CancellationException("the run is over");
        } finally {
            SimTrace.enter(was);
        }
    }

    private String verify(List<InputRow> rows) {
        final FastRoute f = null;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final RoutePatches p = searchPatches;
        final ConstraintGoal g = goal;
        long tv = System.nanoTime();
        String was = SimTrace.enter("verify");
        String failed = mc.runOnServerThread(() -> f.verify(simulator, cp, rows, p, index, g));
        SimTrace.enter(was);
        stage(failed == null ? "verify" : refusal(failed), tv, rows.size(), failed == null ? rows.size() : 0);
        return failed;
    }

    private void fail(String reason) {
        failure = reason;
        refused = phase != Phase.RUNNING;
        phase = Phase.FAILED;
        resultNoted = false;
    }

}

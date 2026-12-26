package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.RouteAsk.Progress;
import de.legoshi.parkourcalc.core.route.RouteAsk.Route;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.ButtonHint;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RouteSight;
import de.legoshi.parkourcalc.core.route.model.Sines;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.LongSupplier;

public final class RouteSearchController {

    public enum Phase { IDLE, RUNNING, FOUND, FAILED }

    private static final long DEFAULT_BUDGET_MS = 120_000L;
    private static final long NANOS_PER_MS = 1_000_000L;
    private static final int CORES = Runtime.getRuntime().availableProcessors();
    private static final int THREADS = Math.max(1, Math.min(8, CORES - Math.max(1, CORES / 6)));
    private static final long CHECK_NANOS = 2_500_000L;
    private static final double SETTLED_SECONDS = 4.0;
    private static final int MOST_KNOWN = 60;
    private static final double HINT_SPAN = 16.0;
    private static final long HELPER_NANOS = 3_000_000_000L;
    private static final int HINT_DEPTH = 32;
    private static final double BODY_HEIGHT = 1.8;

    private final InputData inputs;
    private final MinecraftAccess mc;
    private final Simulator simulator;
    private final IntFunction<Checkpoint> checkpointAt;
    private final Runnable ensureSimulated;
    private final IntConsumer onUserChange;
    private final AngleSolverState state;
    private final RouteTas tas;
    private final Map<UUID, Route> known = new LinkedHashMap<UUID, Route>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Route> eldest) {
            return size() > MOST_KNOWN;
        }
    };
    private IntFunction<Vec3dCore> placeAt = row -> null;
    private IntFunction<Float> pitchAt = row -> 0f;
    private BooleanSupplier pressesButtons = () -> false;
    private BooleanSupplier waits = () -> false;
    private Phase phase = Phase.IDLE;
    private int endRowId = -1;
    private RouteAsk ask;
    private UUID key;
    private UUID served;
    private RouteRun run;
    private Check check;
    private Checkpoint start;
    private Checkpoint leadStart;
    private Route shown;
    private boolean refused;
    private boolean userStopped;
    private boolean nothingToPress;
    private boolean rough;
    private int missed;
    private String failure;
    private long signature;
    private long startedAt;
    private double seconds;
    private double gainedAt;
    private double takenAt;
    private long overAt;
    private double searchedAt;
    private double firstAt;
    private long waitsUntil;
    private boolean edited;
    private boolean searched;
    private int written;
    private int runs;
    private RouteSight sight;
    private boolean hurried;
    private LongSupplier budget = () -> DEFAULT_BUDGET_MS;
    private IntConsumer onWritten = ticks -> { };

    public RouteSearchController(InputData inputs, AngleSolverState state, Simulator simulator, MinecraftAccess mc,
                                 IntFunction<Checkpoint> checkpointAt, Runnable ensureSimulated, IntConsumer onUserChange) {
        this.inputs = inputs;
        this.state = state;
        this.simulator = simulator;
        this.mc = mc;
        this.checkpointAt = checkpointAt;
        this.ensureSimulated = ensureSimulated;
        this.onUserChange = onUserChange;
        tas = new RouteTas(inputs, state, simulator);
    }

    public void setPlaceAt(IntFunction<Vec3dCore> placeAt) {
        this.placeAt = placeAt;
    }

    void setPressesButtons(BooleanSupplier pressesButtons, IntFunction<Float> pitchAt) {
        this.pressesButtons = pressesButtons;
        this.pitchAt = pitchAt;
    }

    void setBudget(LongSupplier budgetMs) {
        budget = budgetMs;
    }

    public void setWaits(BooleanSupplier waits) {
        this.waits = waits;
    }

    void setOnWritten(IntConsumer onWritten) {
        this.onWritten = onWritten;
    }

    public Phase phase() {
        return phase == Phase.RUNNING || signature == signature() ? phase : Phase.IDLE;
    }

    private long signature() {
        return phase == Phase.FOUND ? inputs.rowSignatureHash() : tas.signature();
    }

    public boolean isRunning() {
        return phase == Phase.RUNNING;
    }

    boolean isIdle(int row) {
        return tas.isIdle(row);
    }

    boolean isBlankLanding(int row) {
        return tas.isBlankLanding(row);
    }

    boolean isClosing(int row) {
        return tas.isClosing(row);
    }

    List<Constraint> goal(int row) {
        return tas.goal(row);
    }

    public boolean isEnd(int row) {
        return endRowId >= 0 && row >= 0 && row < inputs.size() && inputs.get(row).getId() == endRowId;
    }

    void endsAt(int row) {
        endRowId = inputs.get(row).getId();
    }

    int addNextEnd() {
        if (isRunning() || inputs.size() == 0) return -1;
        int row = inputs.size();
        inputs.getRows().add(RouteRows.blankLike(inputs.get(row - 1)));
        state.onRowsInserted(row, 1, row + 1);
        endsAt(row);
        phase = Phase.IDLE;
        onUserChange.accept(row);
        return row;
    }

    boolean pressesIn(int first, int last) {
        return !tas.pressedIn(first, last).isEmpty();
    }

    void searchSpan(int first, int last) {
        press(first, last, Job.SEARCH);
    }

    void shortenSpan(int first, int last) {
        press(first, last, Job.SHORTEN);
    }

    void improvePress(int first, int last) {
        press(first, last, Job.SHORTEN_WITH_CLICKS);
    }

    void smoothSpan(int first, int last) {
        press(first, last, Job.SMOOTH);
    }

    private enum Job { SEARCH, SHORTEN, SHORTEN_WITH_CLICKS, SMOOTH }

    private void press(int first, int last, Job job) {
        if (isRunning()) return;
        forget();
        runs++;
        startedAt = System.nanoTime();
        seconds = 0.0;
        gainedAt = takenAt = 0.0;
        overAt = 0L;
        searchedAt = Double.NaN;
        firstAt = Double.NaN;
        shown = null;
        ask = null;
        failure = null;
        userStopped = nothingToPress = edited = searched = rough = false;
        missed = 0;
        sight = null;
        hurried = false;
        String refusal = refusal(first, last, job);
        if (refusal == null) refusal = ask(first, last, job);
        if (refusal != null) {
            fail(refusal, true);
            return;
        }
        phase = Phase.RUNNING;
        signature = signature();
        key = UUID.nameUUIDFromBytes(RouteWire.json(ask).getBytes(StandardCharsets.UTF_8));
        Route had = known.get(key);
        boolean again = key.equals(served);
        served = null;
        if (had != null && !again) {
            served = key;
            run = RouteRun.of(had);
            return;
        }
        if (had != null) ask.known = had.rows.subList(had.lead, had.rows.size());
        RouteHelper helper = RouteHelper.ready();
        Sines.follow(mc::sineAndCosine);
        if (helper == null && RouteHelper.isStarting() && Sines.kind() != Sines.Kind.ASKED) waitsUntil = startedAt + HELPER_NANOS;
        else begin(helper);
    }

    private void waitForHelper() {
        seconds = (System.nanoTime() - startedAt) / 1.0e9;
        if (signature != signature()) {
            waitsUntil = 0L;
            endedByEdit();
            return;
        }
        RouteHelper helper = RouteHelper.ready();
        if (helper == null && RouteHelper.isStarting() && System.nanoTime() < waitsUntil) return;
        waitsUntil = 0L;
        begin(helper);
    }

    private void endedByEdit() {
        edited = isRunning();
        if (isRunning() && shown == null) fail("Stopped: the TAS changed", false);
        else phase = Phase.IDLE;
    }

    private void begin(RouteHelper helper) {
        Sines.follow(mc::sineAndCosine);
        run = RouteRun.begin(ask, mc, Sines.kind() == Sines.Kind.ASKED ? null : helper);
    }

    private String refusal(int first, int last, Job job) {
        boolean given = job == Job.SHORTEN || job == Job.SMOOTH;
        if (last + 1 >= inputs.size()) return "End has to be a tick after Start";
        for (int i = first; i <= last; i++) {
            if (isEnd(i)) return given ? "There is a goal without a route between Start and End" : "An unsearched goal lies between Start and End";
        }
        return tas.refusal(first, last, !given && pressesButtons.getAsBoolean(), job == Job.SMOOTH);
    }

    private String ask(int first, int last, Job job) {
        boolean given = job == Job.SHORTEN || job == Job.SMOOTH;
        ensureSimulated.run();
        start = checkpointAt.apply(first);
        if (start == null) return "The simulation does not reach Start yet";
        RouteAsk a = tas.read(first, last, placeAt);
        BlockOverrides now = overrides(a.blocksNow);
        RouteProbe[] seen = new RouteProbe[2];
        mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(start);
            seen[0] = RouteProbe.read(simulator);
            try {
                for (int i = 0; i < a.old.size(); i++) tick(a.old.get(i), now.patchesAtRow(first + i));
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
            seen[1] = RouteProbe.read(simulator);
            return null;
        });
        a.goal = tas.goal(last + 1, seen[1], last >= first);
        if (a.goal == null) {
            return given ? "Your path is in the air at End. Pick a tick on the ground or put X or Z constraints on it"
                    : "End needs X or Z constraints, or rows before it that land there";
        }
        ConstraintGoal goal = new ConstraintGoal(a.goal);
        boolean lands = last >= first && goal.reached(seen[1]);
        if (given && !lands) return "Your rows do not reach the goal at End. Search can find a way there";
        Vec3dCore from = seen[0].position;
        if (RouteWorld.box(Collections.singletonList(from), goal.region()) == null) return "The goal is too far away for one search";
        if (!loaded(from.x, from.z)) return "The blocks at Start are not loaded, go closer to them";
        if (!loaded(nearest(from.x, goal.region().min.x, goal.region().max.x), nearest(from.z, goal.region().min.z, goal.region().max.z))) {
            return "The blocks at the goal are not loaded, go closer to them";
        }
        a.startsInAir = !given && !seen[0].onGround && seen[0].medium == Medium.NONE
                && !mc.isClimbable((int) Math.floor(from.x), (int) Math.floor(from.y), (int) Math.floor(from.z));
        a.surface = surface(goal.region(), from.y);
        a.shortens = job == Job.SHORTEN;
        a.alone = job == Job.SHORTEN || job == Job.SHORTEN_WITH_CLICKS;
        a.smooths = job == Job.SMOOTH;
        a.presses = !given && pressesButtons.getAsBoolean();
        a.hints = a.presses ? mc.runOnServerThread(() -> hints(tas.hints())) : a.hints;
        a.budget = budget.getAsLong() * NANOS_PER_MS;
        a.most = a.alone ? a.old.size() - 1 : lands ? a.old.size() : RouteAsk.MOST_TICKS;
        a.threads = THREADS;
        Float pitch = pitchAt.apply(first);
        a.pitch = pitch == null ? 0f : pitch;
        while (!a.later.isEmpty() && RouteWorld.box(a.places, goal.region()) == null) {
            a.later.subList(a.later.size() / 2, a.later.size()).clear();
            a.places.subList(a.later.size(), a.places.size()).clear();
        }
        leadStart = a.lead > 0 ? checkpointAt.apply(first - a.lead) : null;
        if (leadStart == null) a.lead = 0;
        Checkpoint end = a.later.isEmpty() ? null : checkpointAt.apply(last + 1);
        if (end == null) a.later.clear();
        mc.runOnServerThread(() -> {
            a.start = RouteAsk.State.read(simulator, start);
            if (leadStart != null) a.leadStart = RouteAsk.State.read(simulator, leadStart);
            if (end != null) a.end = RouteAsk.State.read(simulator, end);
            return null;
        });
        ask = a;
        return null;
    }

    private List<ButtonHint> hints(List<BlockOverride> rows) {
        List<ButtonHint> out = new ArrayList<ButtonHint>();
        for (BlockOverride o : rows) {
            FastWorld near = !o.spec().valid() ? null : mc.snapshotFastWorld(o.x - 1, o.y - 1, o.z - 1, o.x + 1, o.y + 1, o.z + 1,
                    Collections.singletonList(new BlockPatch(o.x, o.y, o.z, o.block, o.before)));
            if (near != null) out.add(new ButtonHint(o, near.at(o.x, o.y, o.z)));
        }
        return out;
    }

    private static BlockOverrides overrides(List<BlockOverride> rows) {
        BlockOverrides out = new BlockOverrides();
        out.replaceAll(rows);
        return out;
    }

    private void tick(InputRow row, List<BlockPatch> patches) {
        simulator.setBlockPatches(patches);
        simulator.applyInput(row);
        simulator.tick();
    }

    private boolean loaded(double x, double z) {
        return mc.isSinglePlayer() || mc.isChunkLoaded((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
    }

    private static double nearest(double at, double low, double high) {
        return Math.max(low, Math.min(at, high));
    }

    private double surface(AABB region, double startY) {
        double wide = Math.max(region.max.x - region.min.x, region.max.z - region.min.z);
        if (!(wide <= HINT_SPAN)) return Double.NaN;
        double x = (region.min.x + region.max.x) * 0.5;
        double z = (region.min.z + region.max.z) * 0.5;
        int y = (int) Math.floor(startY);
        List<AABB> boxes = new ArrayList<AABB>(mc.getCollisionBoxes((int) Math.floor(x), y - HINT_DEPTH, (int) Math.floor(z),
                (int) Math.floor(x), y + HINT_DEPTH, (int) Math.floor(z)));
        boxes.removeIf(b -> x < b.min.x || x > b.max.x || z < b.min.z || z > b.max.z);
        double best = Double.NaN;
        for (AABB top : boxes) {
            double at = top.max.y;
            boolean open = boxes.stream().noneMatch(b -> b.min.y < at + BODY_HEIGHT - 1.0e-6 && b.max.y > at + 1.0e-6);
            if (open && !(Math.abs(at - startY) >= Math.abs(best - startY))) best = at;
        }
        return best;
    }

    private void fail(String reason, boolean atOnce) {
        phase = Phase.FAILED;
        failure = reason;
        refused = atOnce;
        signature = signature();
    }

    public void poll() {
        if (waitsUntil != 0L) waitForHelper();
        if (run == null) return;
        Progress progress = run.progress();
        boolean broken = run.broken();
        if (overAt == 0L && (progress.over || broken)) overAt = System.nanoTime();
        if (isRunning()) seconds = ((overAt == 0L ? System.nanoTime() : overAt) - startedAt) / 1.0e9;
        if (signature != signature()) {
            forget();
            endedByEdit();
            return;
        }
        if (progress.searched && !searched) {
            searched = true;
            searchedAt = seconds;
        }
        if (shown == null && run.sight() != sight) sees(run.sight());
        if (waits.getAsBoolean()) return;
        if (check == null) {
            Route next = run.take();
            if (next != null) check = new Check(next);
        }
        if (check != null) {
            if (!mc.runOnServerThread(check::step)) return;
            Route tried = check.route;
            boolean holds = check.holds;
            check = null;
            if (holds) take(tried);
            else System.out.println("[PKC-ROUTE] the game refuses a route of " + tried.ticks() + " ticks");
            return;
        }
        if (!isRunning() || !progress.over && !broken) return;
        if (run.known && shown == null && !userStopped) {
            goOn();
            return;
        }
        nothingToPress = progress.nothingToPress;
        rough = progress.rough;
        missed = progress.missed;
        String failed = broken && userStopped ? null : run.failure();
        if (shown == null) {
            fail(failed != null ? failed : userStopped ? "Stopped" : "No route found", false);
            return;
        }
        failure = failed;
        phase = Phase.FOUND;
        signature = signature();
        tas.remember();
        if (failed == null && !rough && !run.known && shown.clicks.length == 0 && !((userStopped || hurried) && secondsSinceGain() < SETTLED_SECONDS)) known.put(key, shown);
    }

    private void sees(RouteSight now) {
        if (sight != null && ((now.closest < sight.closest || Double.isNaN(sight.closest) && now.closest > 0.0) || now.reached > sight.reached)) gainedAt = seconds;
        sight = now;
    }

    private void goOn() {
        known.remove(key);
        RouteHelper helper = RouteHelper.ready();
        searched = false;
        overAt = 0L;
        run.forget();
        begin(helper);
    }

    void take(Route route) {
        if (route.ticks() > (shown == null ? ask.most : shown.ticks())) return;
        if (shown == null || route.ticks() < shown.ticks()) gainedAt = seconds;
        if (shown == null) firstAt = seconds;
        takenAt = seconds;
        shown = route;
        tas.write(route);
        written++;
        onWritten.accept(route.ticks());
        onUserChange.accept(ask.first - route.lead);
        signature = signature();
    }

    private final class Check {
        private final Route route;
        private final BlockOverrides blocks;
        private Checkpoint at;
        private int tick;
        private boolean holds;

        private Check(Route route) {
            this.route = route;
            at = route.lead > 0 ? leadStart : start;
            blocks = overrides(ask.blocks);
            if (!route.blocks.isEmpty()) {
                List<BlockOverride> all = new ArrayList<BlockOverride>(ask.blocks);
                all.addAll(route.blocks);
                blocks.replaceAll(all);
            }
        }

        private boolean step() {
            long until = System.nanoTime() + CHECK_NANOS;
            simulator.restoreCheckpoint(at);
            try {
                while (tick < route.rows.size()) {
                    if (route.lead > 0 && tick == route.lead && !new ConstraintGoal(ask.between).reached(RouteProbe.read(simulator))) return true;
                    tick(route.rows.get(tick), blocks.patchesAtRow(ask.first - route.lead + tick));
                    tick++;
                    if (tick < route.rows.size() && System.nanoTime() >= until) {
                        at = simulator.saveCheckpoint();
                        return false;
                    }
                }
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
            holds = new ConstraintGoal(ask.goal).reached(RouteProbe.read(simulator));
            return true;
        }
    }

    void forgetResult() {
        if (isRunning()) return;
        forget();
        phase = Phase.IDLE;
    }

    public void cancel() {
        if (!isRunning()) return;
        userStopped = true;
        if (run != null) run.stop();
        else {
            waitsUntil = 0L;
            fail("Stopped", false);
        }
    }

    void smoothNow() {
        if (!canSmoothNow()) return;
        hurried = true;
        run.hurry();
    }

    boolean canSmoothNow() {
        return isRunning() && !userStopped && !hurried && !searched && run != null && !run.known && shown != null && shown.clicks.length == 0;
    }

    double closest() {
        return sight == null ? Double.NaN : sight.closest;
    }

    public RouteSight sight() {
        return shown == null ? sight : null;
    }

    boolean isHurried() {
        return hurried;
    }

    boolean wasStopped() {
        return userStopped;
    }

    boolean isStopping() {
        return isRunning() && userStopped;
    }

    private void forget() {
        if (run != null) run.forget();
        run = null;
        check = null;
        waitsUntil = 0L;
    }

    public void onWorldChange() {
        onDocumentReplaced();
        known.clear();
        tas.clear();
        start = null;
        leadStart = null;
    }

    public void onDocumentReplaced() {
        forget();
        endRowId = -1;
        phase = Phase.IDLE;
        shown = null;
        served = null;
    }

    public void windowShown(boolean solving) {
        if (mc.isReady() && !solving) RouteHelper.wanted();
    }

    boolean wasEdited() {
        return edited;
    }

    boolean isSearched() {
        return searched;
    }

    boolean isRemembered() {
        return run != null && run.known;
    }

    double searchedSeconds() {
        return searchedAt;
    }

    double firstSeconds() {
        return firstAt;
    }

    double limitSeconds() {
        if (ask == null) return seconds;
        return Math.max(ask.budget / 1.0e9, Math.ceil(seconds));
    }

    int runs() {
        return runs;
    }

    int written() {
        return written;
    }

    boolean isLocal() {
        return run != null && run.isLocal();
    }

    public int foundTicks() {
        return shown == null ? 0 : shown.ticks();
    }

    int insertedAt() {
        return shown == null ? -1 : ask.first;
    }

    Route shown() {
        return shown;
    }

    RouteAsk ask() {
        return ask;
    }

    double elapsedSeconds() {
        return seconds;
    }

    double secondsSinceTaken() {
        return Math.max(0.0, seconds - takenAt);
    }

    double secondsSinceGain() {
        return Math.max(0.0, seconds - gainedAt);
    }

    boolean refused() {
        return refused;
    }

    boolean nothingToPress() {
        return nothingToPress;
    }

    boolean rough() {
        return rough;
    }

    int missed() {
        return missed;
    }

    String failure() {
        return failure;
    }
}

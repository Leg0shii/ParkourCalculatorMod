package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.RouteAsk.Progress;
import de.legoshi.parkourcalc.core.route.RouteAsk.Route;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.Sines;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Medium;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public final class RouteSearchController {

    public enum Phase { IDLE, RUNNING, FOUND, FAILED }

    private static final int CORES = Runtime.getRuntime().availableProcessors();
    private static final int THREADS = Math.max(1, Math.min(8, CORES - Math.max(1, CORES / 6)));
    private static final long CHECK_NANOS = 2_500_000L;
    private static final double SETTLED_SECONDS = 4.0;
    private static final int MOST_KNOWN = 60;
    private static final double HINT_SPAN = 16.0;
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
    private final Map<String, List<Route>> known = new LinkedHashMap<String, List<Route>>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<Route>> eldest) {
            return size() > MOST_KNOWN;
        }
    };
    private IntFunction<Vec3dCore> placeAt = row -> null;
    private IntFunction<Float> pitchAt = row -> 0f;
    private BooleanSupplier prefersCalmer = () -> false;
    private BooleanSupplier pressesButtons = () -> false;
    private Phase phase = Phase.IDLE;
    private int endRowId = -1;
    private RouteAsk ask;
    private String key;
    private String served;
    private RouteRun run;
    private Check check;
    private Checkpoint start;
    private Checkpoint leadStart;
    private Route shown;
    private final Route[] paths = new Route[2];
    private boolean startsInAir;
    private boolean refused;
    private boolean userStopped;
    private boolean nothingToPress;
    private String failure;
    private long signature;
    private long startedAt;
    private double seconds;
    private double gainedAt;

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

    void setPrefersCalmer(BooleanSupplier prefersCalmer) {
        this.prefersCalmer = prefersCalmer;
    }

    void setPressesButtons(BooleanSupplier pressesButtons, IntFunction<Float> pitchAt) {
        this.pressesButtons = pressesButtons;
        this.pitchAt = pitchAt;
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
        press(first, last, false, false);
    }

    void shortenSpan(int first, int last) {
        press(first, last, true, true);
    }

    void improvePress(int first, int last) {
        press(first, last, false, true);
    }

    private void press(int first, int last, boolean shortens, boolean fewer) {
        if (isRunning()) return;
        forget();
        startedAt = System.nanoTime();
        seconds = 0.0;
        gainedAt = 0.0;
        shown = null;
        ask = null;
        startsInAir = userStopped = nothingToPress = false;
        String refusal = refusal(first, last, shortens);
        if (refusal == null) refusal = ask(first, last, shortens, fewer);
        if (refusal != null) {
            fail(refusal, true);
            return;
        }
        phase = Phase.RUNNING;
        signature = signature();
        key = RouteWire.json(ask);
        List<Route> had = known.get(key);
        boolean again = key.equals(served);
        served = null;
        if (had != null && !again) {
            served = key;
            run = RouteRun.of(had);
            return;
        }
        if (had != null) ask.known = had.get(0).rows.subList(had.get(0).lead, had.get(0).rows.size());
        begin(RouteHelper.ready());
    }

    private void begin(RouteHelper helper) {
        Sines.follow(mc::sineAndCosine);
        run = RouteRun.begin(ask, mc, Sines.kind() == Sines.Kind.ASKED ? null : helper);
    }

    private String refusal(int first, int last, boolean shortens) {
        if (last + 1 >= inputs.size()) return "End has to be a tick after Start";
        for (int i = first; i <= last; i++) {
            if (isEnd(i)) return shortens ? "There is a goal without a route between Start and End" : "An unsearched goal lies between Start and End";
        }
        return tas.refusal(first, last, !shortens && pressesButtons.getAsBoolean());
    }

    private String ask(int first, int last, boolean shortens, boolean fewer) {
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
            return shortens ? "Your path is in the air at End. Pick a tick on the ground or put X or Z constraints on it"
                    : "End needs X or Z constraints, or rows before it that land there";
        }
        ConstraintGoal goal = new ConstraintGoal(a.goal);
        boolean lands = last >= first && goal.reached(seen[1]);
        if (shortens && !lands) return "Your rows do not reach the goal at End. Recalculate can search a way there";
        Vec3dCore from = seen[0].position;
        if (RouteWorld.box(Collections.singletonList(from), goal.region()) == null) return "The goal is too far away for one search";
        if (!loaded(from.x, from.z)) return "The blocks at Start are not loaded, go closer to them";
        if (!loaded(nearest(from.x, goal.region().min.x, goal.region().max.x), nearest(from.z, goal.region().min.z, goal.region().max.z))) {
            return "The blocks at the goal are not loaded, go closer to them";
        }
        startsInAir = !shortens && !seen[0].onGround && seen[0].medium == Medium.NONE
                && !mc.isClimbable((int) Math.floor(from.x), (int) Math.floor(from.y), (int) Math.floor(from.z));
        a.surface = surface(goal.region(), from.y);
        a.shortens = shortens;
        a.presses = !shortens && pressesButtons.getAsBoolean();
        a.most = fewer ? a.old.size() - 1 : lands ? a.old.size() : RouteAsk.MOST_TICKS;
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
        if (run == null) return;
        Progress progress = run.progress();
        boolean broken = run.broken();
        if (isRunning()) seconds = (System.nanoTime() - startedAt) / 1.0e9;
        if (signature != signature()) {
            forget();
            if (isRunning() && shown == null) fail("Stopped: the TAS changed", false);
            else phase = Phase.IDLE;
            return;
        }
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
        if (broken && !userStopped || run.known && shown == null) {
            goOn();
            return;
        }
        nothingToPress = progress.nothingToPress;
        if (shown == null) {
            fail(progress.failure != null ? progress.failure : userStopped ? "Stopped" : "No route found", false);
            return;
        }
        tas.remember();
        phase = Phase.FOUND;
        signature = signature();
        keep();
    }

    private void goOn() {
        if (run.known) known.remove(key);
        RouteHelper helper = run.known ? RouteHelper.ready() : null;
        if (shown != null) ask.known = shown.rows.subList(shown.lead, shown.rows.size());
        run.forget();
        begin(helper);
    }

    private void take(Route route) {
        if (route.longer) {
            if (phase != Phase.FOUND) return;
            paths[1] = route;
            keep();
            if (prefersCalmer.getAsBoolean()) showPath(1);
            return;
        }
        if (route.ticks() > (shown == null ? ask.most : shown.ticks())) return;
        if (shown == null || route.ticks() < shown.ticks()) gainedAt = seconds;
        paths[0] = route;
        show(route);
    }

    private void show(Route route) {
        shown = route;
        tas.write(route);
        onUserChange.accept(ask.first - route.lead);
        signature = signature();
    }

    private void keep() {
        if (run.known || shown.clicks.length > 0 || userStopped && secondsSinceGain() < SETTLED_SECONDS) return;
        List<Route> kept = new ArrayList<Route>(Arrays.asList(paths));
        kept.removeIf(r -> r == null);
        known.put(key, kept);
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

    public void cancel() {
        userStopped = true;
        if (run != null) run.stop();
    }

    private void forget() {
        if (run != null) run.forget();
        run = null;
        check = null;
        Arrays.fill(paths, null);
    }

    public void onWorldChange() {
        onDocumentReplaced();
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

    void showPath(int path) {
        if (hasPaths() && paths[path] != shown) show(paths[path]);
    }

    boolean hasPaths() {
        return phase() == Phase.FOUND && paths[1] != null;
    }

    boolean lookingForCalmer() {
        return phase == Phase.FOUND && run != null && !run.progress().ended;
    }

    boolean calmingAfterStop() {
        return isRunning() && userStopped && run.progress().smoothing;
    }

    boolean searchesOutside() {
        return run != null && run.isOutside();
    }

    int improvingTicks() {
        return isRunning() ? foundTicks() : 0;
    }

    public int foundTicks() {
        return shown == null ? 0 : shown.ticks();
    }

    int insertedAt() {
        return shown == null ? -1 : ask.first;
    }

    int turnedBefore() {
        return shown == null ? 0 : shown.lead;
    }

    int ticksBack() {
        return shown == null ? 0 : shown.back;
    }

    int[] pressedTicks() {
        return shown == null ? new int[0] : Arrays.stream(shown.clicks).map(click -> click + ask.first).toArray();
    }

    double elapsedSeconds() {
        return seconds;
    }

    double secondsSinceGain() {
        return Math.max(0.0, seconds - gainedAt);
    }

    boolean keepsOldRows() {
        return ask != null && ask.most < RouteAsk.MOST_TICKS;
    }

    boolean startsInAir() {
        return startsInAir;
    }

    int startTick() {
        return ask == null ? 0 : ask.first + 1;
    }

    boolean refused() {
        return refused;
    }

    boolean nothingToPress() {
        return nothingToPress;
    }

    String failure() {
        return failure;
    }
}

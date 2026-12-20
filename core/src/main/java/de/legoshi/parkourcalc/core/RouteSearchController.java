package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.BlockGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public final class RouteSearchController {

    public enum Phase { IDLE, RUNNING, FOUND, FAILED }

    public enum GoalMode { AUTO, STAND, ENTER }

    public enum Effort {
        QUICK(100), NORMAL(300), WIDE(1000);

        public final int beamWidth;

        Effort(int beamWidth) {
            this.beamWidth = beamWidth;
        }
    }

    private static final long SLICE_NANOS = 15_000_000L;
    public static final int MIN_TICKS = 1;
    public static final int MAX_TICKS = 2000;

    private final InputData inputData;
    private final Simulator simulator;
    private final MinecraftAccess mc;
    private final IntFunction<Checkpoint> checkpointAt;
    private final Runnable ensureSimulated;
    private final IntConsumer onUserChange;

    private int fromTick = 1;
    private int[] target;
    private GoalMode goalMode = GoalMode.AUTO;
    private Effort effort = Effort.NORMAL;
    private int maxTicks = 200;
    private boolean allowSneak = true;

    private Phase phase = Phase.IDLE;
    private RouteSearch search;
    private BlockGoal goal;
    private long rowsSignature;
    private int searchedFrom;
    private List<InputRow> found = Collections.emptyList();
    private String failure;
    private long expanded;
    private long simTicks;
    private long elapsedNanos;
    private int depth;
    private int searchMaxTicks;

    public RouteSearchController(InputData inputData, Simulator simulator, MinecraftAccess mc,
                                 IntFunction<Checkpoint> checkpointAt, Runnable ensureSimulated,
                                 IntConsumer onUserChange) {
        this.inputData = inputData;
        this.simulator = simulator;
        this.mc = mc;
        this.checkpointAt = checkpointAt;
        this.ensureSimulated = ensureSimulated;
        this.onUserChange = onUserChange;
    }

    public Phase phase() {
        return phase;
    }

    public boolean isRunning() {
        return phase == Phase.RUNNING;
    }

    public int fromTick() {
        return fromTick;
    }

    public void setFromTick(int tick) {
        fromTick = Math.max(1, Math.min(inputData.size() + 1, tick));
    }

    public int[] target() {
        return target == null ? null : target.clone();
    }

    public void setTarget(int[] block) {
        target = block == null ? null : block.clone();
    }

    public GoalMode goalMode() {
        return goalMode;
    }

    public void setGoalMode(GoalMode mode) {
        goalMode = mode;
    }

    public Effort effort() {
        return effort;
    }

    public void setEffort(Effort e) {
        effort = e;
    }

    public int maxTicks() {
        return maxTicks;
    }

    public void setMaxTicks(int ticks) {
        maxTicks = Math.max(MIN_TICKS, Math.min(MAX_TICKS, ticks));
    }

    public boolean allowSneak() {
        return allowSneak;
    }

    public void setAllowSneak(boolean allow) {
        allowSneak = allow;
    }

    public int depth() {
        return depth;
    }

    public int searchMaxTicks() {
        return searchMaxTicks;
    }

    public long expanded() {
        return expanded;
    }

    public long simTicks() {
        return simTicks;
    }

    public double elapsedSeconds() {
        return elapsedNanos / 1.0e9;
    }

    public int foundTicks() {
        return found.size();
    }

    public int searchedFrom() {
        return searchedFrom;
    }

    public String failure() {
        return failure;
    }

    public BlockGoal.Mode resolvedMode() {
        return goal == null ? null : goal.mode();
    }

    public boolean canStart() {
        return phase != Phase.RUNNING && target != null && fromTick >= 1 && fromTick <= inputData.size() + 1;
    }

    public void start() {
        if (!canStart()) return;
        ensureSimulated.run();
        final int index = fromTick - 1;
        final Checkpoint cp = checkpointAt.apply(index);
        if (cp == null) {
            fail("The simulation does not reach tick " + fromTick + " yet");
            return;
        }
        final int[] t = target.clone();
        List<AABB> boxes = mc.getBlockCollisionBoxes(t[0], t[1], t[2]);
        goal = new BlockGoal(t[0], t[1], t[2], modeFor(t, boxes), boxes);
        final RouteSearchConfig config = new RouteSearchConfig();
        config.maxTicks = maxTicks;
        config.beamWidth = effort.beamWidth;
        config.allowSneak = allowSneak;
        final InputRow template = templateRow(index);
        final BlockOverrides overrides = inputData.getBlockOverrides();
        final RouteSearch.Patches patches = new RouteSearch.Patches() {
            @Override
            public List<BlockPatch> at(int row) {
                return overrides == null || overrides.isEmpty() ? Collections.<BlockPatch>emptyList() : overrides.patchesAtRow(row);
            }
        };
        search = mc.runOnServerThread(() -> new RouteSearch(simulator, cp, index, template, goal, config, patches));
        searchedFrom = fromTick;
        searchMaxTicks = maxTicks;
        rowsSignature = inputData.rowSignatureHash();
        found = Collections.emptyList();
        failure = null;
        expanded = 0;
        simTicks = 0;
        elapsedNanos = 0;
        depth = 0;
        phase = Phase.RUNNING;
        settle();
    }

    public void cancel() {
        if (phase != Phase.RUNNING || search == null) return;
        search.cancel();
    }

    public void poll() {
        if (phase != Phase.RUNNING || search == null) return;
        if (inputData.rowSignatureHash() != rowsSignature) {
            search.cancel();
        }
        final RouteSearch s = search;
        mc.runOnServerThread(() -> s.step(SLICE_NANOS));
        settle();
    }

    public boolean canApply() {
        return phase == Phase.FOUND && !found.isEmpty() && inputData.rowSignatureHash() == rowsSignature;
    }

    public void apply() {
        if (!canApply()) return;
        int index = searchedFrom - 1;
        List<InputRow> rows = inputData.getRows();
        while (rows.size() > index) rows.remove(rows.size() - 1);
        List<InputRow> copies = new ArrayList<InputRow>(found.size());
        for (InputRow r : found) copies.add(r.copy());
        rows.addAll(copies);
        phase = Phase.IDLE;
        found = Collections.emptyList();
        onUserChange.accept(index);
    }

    public void onDocumentReplaced() {
        if (search != null) search.cancel();
        search = null;
        phase = Phase.IDLE;
        found = Collections.emptyList();
        failure = null;
        target = null;
        fromTick = 1;
    }

    private void settle() {
        RouteSearch s = search;
        expanded = s.expanded();
        simTicks = s.simTicks();
        elapsedNanos = s.elapsedNanos();
        depth = s.depth();
        RouteSearch.Status st = s.status();
        if (st == RouteSearch.Status.RUNNING) return;
        search = null;
        if (st == RouteSearch.Status.FOUND) {
            found = s.rows();
            if (found.isEmpty()) {
                fail("The player already " + (goal.mode() == BlockGoal.Mode.STAND ? "stands on" : "is in") + " the target at tick " + searchedFrom);
                return;
            }
            phase = Phase.FOUND;
            return;
        }
        if (st == RouteSearch.Status.CANCELLED) {
            fail(inputData.rowSignatureHash() != rowsSignature ? "Stopped: the TAS changed" : "Stopped");
            return;
        }
        fail(String.format(Locale.ROOT, "No route within %d ticks", searchMaxTicks));
    }

    private void fail(String reason) {
        failure = reason;
        found = Collections.emptyList();
        phase = Phase.FAILED;
    }

    private BlockGoal.Mode modeFor(int[] t, List<AABB> boxes) {
        if (goalMode == GoalMode.STAND) return BlockGoal.Mode.STAND;
        if (goalMode == GoalMode.ENTER) return BlockGoal.Mode.ENTER;
        if (boxes == null || boxes.isEmpty() || mc.isClimbable(t[0], t[1], t[2])) return BlockGoal.Mode.ENTER;
        return BlockGoal.Mode.STAND;
    }

    private InputRow templateRow(int index) {
        if (inputData.size() == 0) return new InputRow();
        int i = Math.max(0, Math.min(inputData.size() - 1, index));
        return inputData.get(i);
    }
}

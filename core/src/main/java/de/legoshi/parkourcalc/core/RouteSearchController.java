package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteConstraint;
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
    private static final int[] BEAMS = {300, 1500};

    private final List<RouteConstraint> constraints = new ArrayList<RouteConstraint>();
    private int[] filledFrom;
    private int maxTicks = 200;

    private Phase phase = Phase.IDLE;
    private RouteSearch search;
    private ConstraintGoal goal;
    private int beamStage;
    private Checkpoint searchStart;
    private long rowsSignature;
    private int searchedFrom;
    private List<InputRow> found = Collections.emptyList();
    private String failure;
    private long expanded;
    private long simTicks;
    private long elapsedNanos;
    private long baseExpanded;
    private long baseSimTicks;
    private long baseElapsed;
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

    public List<RouteConstraint> constraints() {
        return constraints;
    }

    public int[] filledFrom() {
        return filledFrom == null ? null : filledFrom.clone();
    }

    public void fillFromBlock(int[] block) {
        if (block == null) return;
        List<AABB> boxes = mc.getBlockCollisionBoxes(block[0], block[1], block[2]);
        boolean passable = mc.isClimbable(block[0], block[1], block[2]);
        constraints.clear();
        constraints.addAll(ConstraintGoal.forBlock(block[0], block[1], block[2], boxes, passable));
        filledFrom = block.clone();
    }

    public RouteConstraint constraintFor(RouteConstraint.Field field) {
        for (RouteConstraint c : constraints) {
            if (c.field() == field) return c;
        }
        return null;
    }

    public void setOp(RouteConstraint.Field field, RouteConstraint.Op op) {
        RouteConstraint c = constraintFor(field);
        if (op == null) {
            constraints.remove(c);
            return;
        }
        if (c != null) {
            c.setOp(op);
            return;
        }
        double seed = seedFor(field);
        constraints.add(op == RouteConstraint.Op.BETWEEN ? RouteConstraint.between(field, seed, seed)
                : RouteConstraint.scalar(field, op, seed));
    }

    private double seedFor(RouteConstraint.Field field) {
        if (filledFrom == null) return 0.0;
        if (field == RouteConstraint.Field.X) return filledFrom[0] + 0.5;
        if (field == RouteConstraint.Field.Z) return filledFrom[2] + 0.5;
        return filledFrom[1];
    }

    public boolean groundRequired() {
        return constraintFor(RouteConstraint.Field.GROUND) != null;
    }

    public void setGroundRequired(boolean required) {
        RouteConstraint c = constraintFor(RouteConstraint.Field.GROUND);
        if (required && c == null) constraints.add(RouteConstraint.onGround());
        if (!required && c != null) constraints.remove(c);
    }

    public int maxTicks() {
        return maxTicks;
    }

    public void setMaxTicks(int ticks) {
        maxTicks = Math.max(MIN_TICKS, Math.min(MAX_TICKS, ticks));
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

    public boolean wider() {
        return beamStage > 0;
    }

    public boolean canStart() {
        return phase != Phase.RUNNING && new ConstraintGoal(constraints).hasBounds() && fromTick >= 1 && fromTick <= inputData.size() + 1;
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
        goal = new ConstraintGoal(constraints);
        searchStart = cp;
        beamStage = 0;
        launch(index);
        searchedFrom = fromTick;
        searchMaxTicks = maxTicks;
        rowsSignature = inputData.rowSignatureHash();
        found = Collections.emptyList();
        failure = null;
        expanded = 0;
        simTicks = 0;
        elapsedNanos = 0;
        baseExpanded = 0;
        baseSimTicks = 0;
        baseElapsed = 0;
        depth = 0;
        phase = Phase.RUNNING;
        settle();
    }

    private void launch(final int index) {
        final RouteSearchConfig config = new RouteSearchConfig();
        config.maxTicks = maxTicks;
        config.beamWidth = BEAMS[beamStage];
        final InputRow template = templateRow(index);
        final BlockOverrides overrides = inputData.getBlockOverrides();
        final RouteSearch.Patches patches = new RouteSearch.Patches() {
            @Override
            public List<BlockPatch> at(int row) {
                return overrides == null || overrides.isEmpty() ? Collections.<BlockPatch>emptyList() : overrides.patchesAtRow(row);
            }
        };
        final Checkpoint cp = searchStart;
        final ConstraintGoal g = goal;
        search = mc.runOnServerThread(() -> new RouteSearch(simulator, cp, index, template, g, config, patches));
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
        constraints.clear();
        filledFrom = null;
        fromTick = 1;
    }

    private void settle() {
        RouteSearch s = search;
        expanded = baseExpanded + s.expanded();
        simTicks = baseSimTicks + s.simTicks();
        elapsedNanos = baseElapsed + s.elapsedNanos();
        depth = s.depth();
        RouteSearch.Status st = s.status();
        if (st == RouteSearch.Status.RUNNING) return;
        if (st == RouteSearch.Status.EXHAUSTED && beamStage + 1 < BEAMS.length) {
            beamStage++;
            baseExpanded = expanded;
            baseSimTicks = simTicks;
            baseElapsed = elapsedNanos;
            launch(searchedFrom - 1);
            return;
        }
        search = null;
        if (st == RouteSearch.Status.FOUND) {
            found = s.rows();
            if (found.isEmpty()) {
                fail("The goal already holds at tick " + searchedFrom);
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

    private InputRow templateRow(int index) {
        if (inputData.size() == 0) return new InputRow();
        int i = Math.max(0, Math.min(inputData.size() - 1, index));
        return inputData.get(i);
    }
}

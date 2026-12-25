package de.legoshi.parkourcalc.core.sim;

import de.legoshi.parkourcalc.core.PlaybackController;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SimulationRunner {

    public static final int SPARSE_THRESHOLD = Integer.MAX_VALUE;
    public static final int SPARSE_STRIDE = 1;
    private static final int SLICE_TICKS = 16;
    private static final InputRow TELEPORT_NOOP_ROW = new InputRow();

    private final Simulator simulator;

    private final List<TickState> path = new ArrayList<>();
    private final List<Checkpoint> sparseCheckpoints = new ArrayList<>();
    private final List<ServerSimEvent> serverEvents = new ArrayList<>();
    private long serverEventsRev;
    private List<BlockOverride> simulatedOverrides = Collections.emptyList();
    private BlockOverrides simulatedTable;
    private int simulatedModCount;
    private List<InputRow> lastSimulatedRows = Collections.emptyList();
    private BlockOverrides lastSimulatedOverrides;
    private int checkpointStride = 1;

    private int progressiveNextRow = -1;
    private int progressiveTargetRows;
    private List<InputRow> progressiveRows;
    private BlockOverrides progressiveOverrides;

    private float startPitch = PlaybackController.DEFAULT_PITCH;

    public static final double DEFAULT_DRAG_TOLERANCE = 1.0e-6;

    public SimulationRunner(Simulator simulator) {
        this.simulator = simulator;
    }

    public List<TickState> simulate(InputData inputData) {
        return simulateUpTo(inputData, inputData.size());
    }

    public List<TickState> simulateUpTo(InputData inputData, int maxRows) {
        cancelProgressive();
        List<InputRow> rows = inputData.getRows();
        int limit = Math.min(rows.size(), Math.max(0, maxRows));
        checkpointStride = limit > SPARSE_THRESHOLD ? SPARSE_STRIDE : 1;
        path.clear();
        sparseCheckpoints.clear();
        serverEvents.clear();
        serverEventsRev++;
        simulator.resetToStart();
        simulator.takeServerSimEvents();
        path.add(snapshot());
        sparseCheckpoints.add(simulator.saveCheckpoint());

        BlockOverrides blockOverrides = inputData.getBlockOverrides();
        lastSimulatedOverrides = blockOverrides;
        if (checkpointStride > 1) {
            lastSimulatedRows = new ArrayList<>(rows.subList(0, limit));
            replayWithOverrides(0, limit, lastSimulatedRows, blockOverrides);
        } else {
            lastSimulatedRows = Collections.emptyList();
            replayWithOverrides(0, limit, rows, blockOverrides);
        }
        simulator.onPassEnd();
        return path;
    }

    public boolean canResumeFrom(int dirtyTick) {
        return dirtyTick > 0 && !sparseCheckpoints.isEmpty() && dirtyTick < path.size()
                && (dirtyTick / checkpointStride) < sparseCheckpoints.size();
    }

    public boolean hasDirectCheckpoint(int index) {
        return index >= 0 && index < path.size() && (index % checkpointStride) == 0
                && (index / checkpointStride) < sparseCheckpoints.size();
    }

    public List<TickState> simulateFrom(int dirtyTick, InputData inputData) {
        return simulateFromUpTo(dirtyTick, inputData, inputData.size());
    }

    public List<TickState> simulateFromUpTo(int dirtyTick, InputData inputData, int maxRows) {
        cancelProgressive();
        if (!canResumeFrom(dirtyTick)) {
            return simulateUpTo(inputData, maxRows);
        }

        List<InputRow> rows = inputData.getRows();
        int limit = Math.min(rows.size(), Math.max(dirtyTick, maxRows));
        restoreToTick(dirtyTick, rows);

        if (path.size() > dirtyTick + 1) {
            path.subList(dirtyTick + 1, path.size()).clear();
        }
        int keepSlots = (dirtyTick / checkpointStride) + 1;
        if (sparseCheckpoints.size() > keepSlots) {
            sparseCheckpoints.subList(keepSlots, sparseCheckpoints.size()).clear();
        }
        for (int i = serverEvents.size() - 1; i >= 0; i--) {
            if (serverEvents.get(i).tick >= dirtyTick) {
                serverEvents.remove(i);
                serverEventsRev++;
            }
        }
        simulator.takeServerSimEvents();

        BlockOverrides blockOverrides = inputData.getBlockOverrides();
        lastSimulatedOverrides = blockOverrides;
        if (checkpointStride > 1) {
            lastSimulatedRows = new ArrayList<>(rows.subList(0, limit));
            replayWithOverrides(dirtyTick, limit, lastSimulatedRows, blockOverrides);
        } else {
            lastSimulatedRows = Collections.emptyList();
            replayWithOverrides(dirtyTick, limit, rows, blockOverrides);
        }
        simulator.onPassEnd();
        return path;
    }

    private void replayWithOverrides(int startRow, int endRow, List<InputRow> rows, BlockOverrides blockOverrides) {
        try {
            replayRange(startRow, endRow, rows, blockOverrides);
        } finally {
            simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
        }
        recordSimulatedOverrides(blockOverrides);
    }

    private void recordSimulatedOverrides(BlockOverrides blockOverrides) {
        if (blockOverrides != null) {
            simulatedOverrides = new ArrayList<>(blockOverrides.all());
            simulatedTable = blockOverrides;
            simulatedModCount = blockOverrides.modCount();
        }
    }

    public int firstRowChangedBy(BlockOverrides blockOverrides) {
        if (blockOverrides == simulatedTable && blockOverrides.modCount() == simulatedModCount) return -1;
        return BlockOverrides.firstChangedRow(simulatedOverrides, blockOverrides.all());
    }

    public int beginProgressive(int dirtyTick, InputData inputData, int firstChunk) {
        cancelProgressive();
        List<InputRow> rows = inputData.getRows();
        BlockOverrides blockOverrides = inputData.getBlockOverrides();
        int total = rows.size();
        int start;
        if (dirtyTick > 0 && canResumeFrom(dirtyTick)) {
            restoreToTick(dirtyTick, rows);
            if (path.size() > dirtyTick + 1) {
                path.subList(dirtyTick + 1, path.size()).clear();
            }
            int keepSlots = (dirtyTick / checkpointStride) + 1;
            if (sparseCheckpoints.size() > keepSlots) {
                sparseCheckpoints.subList(keepSlots, sparseCheckpoints.size()).clear();
            }
            for (int i = serverEvents.size() - 1; i >= 0; i--) {
                if (serverEvents.get(i).tick >= dirtyTick) {
                    serverEvents.remove(i);
                    serverEventsRev++;
                }
            }
            simulator.takeServerSimEvents();
            start = dirtyTick;
        } else {
            checkpointStride = total > SPARSE_THRESHOLD ? SPARSE_STRIDE : 1;
            path.clear();
            sparseCheckpoints.clear();
            serverEvents.clear();
            serverEventsRev++;
            simulator.resetToStart();
            simulator.takeServerSimEvents();
            path.add(snapshot());
            sparseCheckpoints.add(simulator.saveCheckpoint());
            start = 0;
        }
        progressiveRows = new ArrayList<>(rows);
        progressiveOverrides = blockOverrides;
        lastSimulatedRows = progressiveRows;
        lastSimulatedOverrides = blockOverrides;
        progressiveTargetRows = total;
        int end = Math.min(total, start + Math.max(1, firstChunk));
        replayWithOverrides(start, end, progressiveRows, progressiveOverrides);
        if (end >= total) {
            progressiveNextRow = -1;
            progressiveRows = null;
            progressiveOverrides = null;
            simulator.onPassEnd();
        } else {
            progressiveNextRow = end;
        }
        return end;
    }

    public int stepProgressive(int chunkTicks) {
        if (progressiveNextRow < 0 || progressiveRows == null) return -1;
        resumeProgressive();
        int start = progressiveNextRow;
        int end = Math.min(progressiveTargetRows, start + Math.max(1, chunkTicks));
        replayWithOverrides(start, end, progressiveRows, progressiveOverrides);
        return progressedTo(end);
    }

    public int stepProgressiveFor(long nanos) {
        if (progressiveNextRow < 0 || progressiveRows == null) return -1;
        long until = System.nanoTime() + nanos;
        resumeProgressive();
        int end = progressiveNextRow;
        do {
            int start = end;
            end = Math.min(progressiveTargetRows, start + SLICE_TICKS);
            replayWithOverrides(start, end, progressiveRows, progressiveOverrides);
        } while (end < progressiveTargetRows && System.nanoTime() < until);
        return progressedTo(end);
    }

    private void resumeProgressive() {
        if (checkpointStride != 1) return;
        simulator.restoreCheckpoint(sparseCheckpoints.get(progressiveNextRow));
        simulator.takeServerSimEvents();
    }

    private int progressedTo(int end) {
        if (end >= progressiveTargetRows) {
            progressiveNextRow = -1;
            progressiveRows = null;
            progressiveOverrides = null;
            simulator.onPassEnd();
        } else {
            progressiveNextRow = end;
        }
        return end;
    }

    public boolean isProgressiveActive() {
        return progressiveNextRow >= 0;
    }

    public int progressiveCompletedTicks() {
        return progressiveNextRow < 0 ? path.size() : progressiveNextRow;
    }

    public int progressiveTotalTicks() {
        return progressiveTargetRows;
    }

    public void cancelProgressive() {
        if (progressiveNextRow >= 0) {
            progressiveNextRow = -1;
            progressiveRows = null;
            progressiveOverrides = null;
            simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            simulator.onPassEnd();
        }
    }

    private void restoreToTick(int targetTick, List<InputRow> rows) {
        int slot = targetTick / checkpointStride;
        int base = slot * checkpointStride;
        simulator.restoreCheckpoint(sparseCheckpoints.get(slot));
        if (base >= targetTick) return;
        BlockOverrides ov = lastSimulatedOverrides;
        try {
            for (int i = base; i < targetTick; i++) {
                InputRow row = i < lastSimulatedRows.size() ? lastSimulatedRows.get(i) : rows.get(i);
                stepRow(row, i, ov);
                simulator.takeServerSimEvents();
            }
        } finally {
            simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
        }
    }

    private void stepRow(InputRow row, int rowIndex, BlockOverrides blockOverrides) {
        if (blockOverrides != null && !blockOverrides.isEmpty()) {
            simulator.setBlockPatches(blockOverrides.patchesAtRow(rowIndex));
        }
        if (row.isTeleportEnabled()) {
            simulator.teleport(
                    new Vec3dCore(row.getTeleportX(), row.getTeleportY(), row.getTeleportZ()),
                    Vec3dCore.GROUND_REST_VELOCITY);
            simulator.applyInput(TELEPORT_NOOP_ROW);
        } else {
            simulator.applyInput(row);
        }
        simulator.tick();
    }

    private void replayRange(int startRow, int endRow, List<InputRow> rows, BlockOverrides blockOverrides) {
        for (int i = startRow; i < endRow; i++) {
            stepRow(rows.get(i), i, blockOverrides);
            List<ServerSimEvent> ev = simulator.takeServerSimEvents();
            if (!ev.isEmpty()) {
                serverEvents.addAll(ev);
                serverEventsRev++;
            }
            path.add(snapshot());
            int tick = i + 1;
            if (tick % checkpointStride == 0) {
                sparseCheckpoints.add(simulator.saveCheckpoint());
            }
        }
    }

    public List<ServerSimEvent> getServerEvents() {
        return Collections.unmodifiableList(serverEvents);
    }

    public long getServerEventsRev() {
        return serverEventsRev;
    }

    public boolean firstTickOnGround() {
        if (path.isEmpty()) {
            simulator.resetToStart();
            path.add(snapshot());
            sparseCheckpoints.add(simulator.saveCheckpoint());
        }
        return path.get(0).onGround;
    }

    private TickState snapshot() {
        return new TickState(
                simulator.getCurrentPosition(),
                simulator.isCurrentOnGround(),
                simulator.isCurrentSneaking(),
                simulator.isCurrentWallCollision(),
                simulator.getCurrentYaw(),
                simulator.getCurrentSubtickPath(),
                simulator.getCurrentVelocity(),
                simulator.isCurrentSoftCollision(),
                simulator.getCurrentCollisionAngleDegrees(),
                simulator.isCurrentSprinting(),
                simulator.getCurrentMoveForward(),
                simulator.getCurrentMoveStrafe(),
                simulator.getCurrentTickMedium(),
                simulator.getCurrentTickGroundFriction(),
                simulator.getCurrentTickSoulsandCells(),
                simulator.getCurrentTickFlow(),
                simulator.isCurrentTickInWater(),
                simulator.getCurrentServerSample()
        );
    }

    public Checkpoint getCheckpoint(int index) {
        if (index < 0 || index >= path.size()) return null;
        int slot = index / checkpointStride;
        if (slot >= sparseCheckpoints.size()) return null;
        if (index % checkpointStride == 0) {
            return sparseCheckpoints.get(slot);
        }
        int base = slot * checkpointStride;
        if (index > lastSimulatedRows.size()) return null;
        simulator.restoreCheckpoint(sparseCheckpoints.get(slot));
        try {
            for (int i = base; i < index; i++) {
                stepRow(lastSimulatedRows.get(i), i, lastSimulatedOverrides);
                simulator.takeServerSimEvents();
            }
        } finally {
            simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
        }
        Checkpoint cp = simulator.saveCheckpoint();
        simulator.onPassEnd();
        return cp;
    }

    public List<TickState> getPath() {
        return Collections.unmodifiableList(path);
    }

    /** Drop the cached entity and any state captured against the old world. */
    public void invalidate() {
        progressiveNextRow = -1;
        progressiveTargetRows = 0;
        progressiveRows = null;
        progressiveOverrides = null;
        path.clear();
        sparseCheckpoints.clear();
        serverEvents.clear();
        serverEventsRev++;
        simulatedOverrides = Collections.emptyList();
        simulatedTable = null;
        lastSimulatedRows = Collections.emptyList();
        lastSimulatedOverrides = null;
        simulator.invalidate();
    }

    public Vec3dCore getStartPosition() {
        return simulator.getStartPosition();
    }

    public void setStartPosition(Vec3dCore pos) {
        simulator.setStartPosition(pos);
    }

    public Vec3dCore getStartVelocity() {
        return simulator.getStartVelocity();
    }

    public void setStartVelocity(Vec3dCore vel) {
        simulator.setStartVelocity(vel);
    }

    public float getStartYaw() {
        return simulator.getStartYaw();
    }

    public void setStartYaw(float yaw) {
        simulator.setStartYaw(yaw);
    }

    public StartResumeState getStartResumeState() {
        return simulator.getStartResumeState();
    }

    public void setStartResumeState(StartResumeState resume) {
        simulator.setStartResumeState(resume);
    }

    public StartResumeState describeResumeAt(int index) {
        Checkpoint c = getCheckpoint(index);
        return c == null ? null : simulator.describeCheckpoint(c);
    }

    public float getStartPitch() {
        return startPitch;
    }

    public void setStartPitch(float pitch) {
        startPitch = Math.max(-90f, Math.min(90f, pitch));
        simulator.setStartPitch(startPitch);
    }

    public void onReplayStart(int startTick) {
        simulator.onReplayStart(startTick);
    }

    public void onReplayEnd() {
        simulator.onReplayEnd();
    }
}

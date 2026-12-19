package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.sim.SimulationRunner;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

public final class StartDragController implements BoxDragController.StartDragHandler {

    private static final long MAX_LIVE_SIM_INTERVAL_NANOS = 50_000_000L;
    private static final long FAST_SIM_BUDGET_NANOS = 4_000_000L;
    private static final int MIN_PREVIEW_HORIZON = 500;

    private final StartDragGate gate;
    private final StartDragGate.SimProbe probe;
    private final SimulationRunner runner;
    private final BoxController boxController;
    private final SelectionManager selection;
    private final Runnable markDirty;
    private final IntConsumer reSimulateFull;
    private final IntConsumer reSimulatePreview;

    private boolean livePreviewActive;
    private int previewHorizon = Integer.MAX_VALUE;
    private long lastLiveSimNanos;
    private long lastLiveSimDurationNanos;
    private Vec3dCore pendingPosition;
    private boolean pendingRigid;
    private boolean hadDeferredMove;

    public StartDragController(SimulationRunner runner, BoxController boxController, SelectionManager selection,
                               Runnable markDirty, IntConsumer reSimulate, double tolerance) {
        this(runner, boxController, selection, markDirty, reSimulate, null, tolerance);
    }

    public StartDragController(SimulationRunner runner, BoxController boxController, SelectionManager selection,
                               Runnable markDirty, IntConsumer reSimulate, IntConsumer reSimulatePreview, double tolerance) {
        this.runner = runner;
        this.boxController = boxController;
        this.selection = selection;
        this.markDirty = markDirty;
        this.reSimulateFull = reSimulate;
        this.reSimulatePreview = reSimulatePreview;
        this.probe = new StartDragGate.SimProbe() {
            @Override
            public void simulateAt(Vec3dCore start) {
                runner.setStartPosition(start);
                if (livePreviewActive && reSimulatePreview != null) {
                    reSimulatePreview.accept(previewHorizon);
                } else {
                    reSimulateFull.accept(-1);
                }
            }

            @Override
            public Vec3dCore tickPosition(int index) {
                return boxController.getPosition(index);
            }
        };
        this.gate = new StartDragGate(probe, tolerance);
    }

    public boolean isDragActive() {
        return gate.isActive() || livePreviewActive;
    }

    @Override
    public void onBegin(boolean rigid) {
        lastLiveSimNanos = 0L;
        lastLiveSimDurationNanos = 0L;
        pendingPosition = null;
        hadDeferredMove = false;
        int maxSelected = 0;
        List<Integer> indices = null;
        List<Vec3dCore> positions = null;
        if (rigid) {
            indices = new ArrayList<>();
            positions = new ArrayList<>();
            for (int idx : selection.getSelectedBoxes()) {
                Vec3dCore p = boxController.getPosition(idx);
                if (p == null) continue;
                indices.add(idx);
                positions.add(p);
                if (idx > maxSelected) maxSelected = idx;
            }
        }
        int total = boxController.size();
        if (reSimulatePreview != null && total > MIN_PREVIEW_HORIZON * 2) {
            livePreviewActive = true;
            previewHorizon = Math.max(MIN_PREVIEW_HORIZON, maxSelected + 1);
        } else {
            livePreviewActive = false;
            previewHorizon = Integer.MAX_VALUE;
        }
        if (rigid) {
            gate.begin(runner.getStartPosition(), indices, positions);
        }
    }

    @Override
    public void onMove(Vec3dCore position, boolean rigid) {
        long now = System.nanoTime();
        long minInterval = (!livePreviewActive && lastLiveSimDurationNanos <= FAST_SIM_BUDGET_NANOS)
                ? 0L
                : MAX_LIVE_SIM_INTERVAL_NANOS;
        if (minInterval > 0L && lastLiveSimNanos != 0L && now - lastLiveSimNanos < minInterval) {
            pendingPosition = position;
            pendingRigid = rigid;
            hadDeferredMove = true;
            return;
        }
        lastLiveSimNanos = now;
        pendingPosition = null;
        applyMove(position, rigid);
        lastLiveSimDurationNanos = System.nanoTime() - now;
    }

    private void applyMove(Vec3dCore position, boolean rigid) {
        if (!rigid || !gate.isActive()) {
            probe.simulateAt(position);
            markDirty.run();
            return;
        }
        gate.move(position);
    }

    @Override
    public void onEnd(boolean rigid) {
        boolean wasPreview = livePreviewActive;
        if (pendingPosition != null) {
            Vec3dCore last = pendingPosition;
            boolean lastRigid = pendingRigid;
            pendingPosition = null;
            applyMove(last, lastRigid);
        }
        boolean moved = false;
        if (rigid && gate.isActive()) {
            moved = gate.end();
        }
        livePreviewActive = false;
        previewHorizon = Integer.MAX_VALUE;
        if (wasPreview) {
            reSimulateFull.accept(-1);
        }
        if (moved || (!rigid && hadDeferredMove)) {
            markDirty.run();
        }
        hadDeferredMove = false;
        if (!wasPreview) {
            selection.retainBelow(boxController.size());
        }
    }
}

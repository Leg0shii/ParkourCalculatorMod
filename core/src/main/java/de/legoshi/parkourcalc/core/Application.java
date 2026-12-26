package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ports.BlockPicker;
import de.legoshi.parkourcalc.core.render.TickFocus;
import de.legoshi.parkourcalc.core.render.WorldMarks;
import de.legoshi.parkourcalc.core.route.RouteGame;
import de.legoshi.parkourcalc.core.route.RouteGlow;
import de.legoshi.parkourcalc.core.route.RouteKeys;
import de.legoshi.parkourcalc.core.route.RouteSearchController;
import de.legoshi.parkourcalc.core.route.RouteSpan;
import de.legoshi.parkourcalc.core.route.YawUnlock;
import de.legoshi.parkourcalc.core.sim.BlockHit;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.ports.FilePickerPort;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.PickedBlock;
import de.legoshi.parkourcalc.core.ports.PlaybackBridge;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.io.OsSystemBridge;
import de.legoshi.parkourcalc.core.perf.Perf;
import de.legoshi.parkourcalc.core.save.FileSystemSaveStore;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.SimulationRunner;
import de.legoshi.parkourcalc.core.sim.StartResumeState;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.UnloadedChunks;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.BoxDragController;
import de.legoshi.parkourcalc.core.ui.BoxSelectController;
import de.legoshi.parkourcalc.core.ui.ConstraintSelection;
import de.legoshi.parkourcalc.core.ui.FileMenu;
import de.legoshi.parkourcalc.core.ui.HudMessages;
import de.legoshi.parkourcalc.core.ui.HudMessagesPanel;
import de.legoshi.parkourcalc.core.ui.ReplayKeystrokesPanel;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputOverlay;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.MainWindowOverlay;
import de.legoshi.parkourcalc.core.ui.OverlayManager;
import de.legoshi.parkourcalc.core.ui.PerfOverlay;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.WorldPick;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.SettingsIO;
import de.legoshi.parkourcalc.core.ui.StartDragController;
import de.legoshi.parkourcalc.core.ui.StartStateTable;
import de.legoshi.parkourcalc.core.ui.SettingsModal;
import de.legoshi.parkourcalc.core.ui.ServerEventLogPanel;
import de.legoshi.parkourcalc.core.ui.TickInfoPanel;
import de.legoshi.parkourcalc.core.ui.YawGizmoController;
import de.legoshi.parkourcalc.core.ui.theme.HudMessageStyle;
import de.legoshi.parkourcalc.core.ui.util.TeleportCommand;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverEngine;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.BlockSelection;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintText;
import de.legoshi.parkourcalc.core.anglesolver.FlowVector;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.anglesolver.Slipperiness;
import de.legoshi.parkourcalc.core.anglesolver.SolveResult;
import de.legoshi.parkourcalc.core.anglesolver.StateOverride;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.ui.ConstraintKeyController;
import de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverTable;
import de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverWindow;
import de.legoshi.parkourcalc.core.ui.anglesolver.GraphEditorWindow;
import de.legoshi.parkourcalc.core.anglesolver.graph.GraphPresetIO;
import de.legoshi.parkourcalc.core.anglesolver.graph.SolveRunLog;
import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.undo.UndoController;
import imgui.ImGui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Single-instance orchestrator wired by loaders via mixins / event handlers. */
public final class Application {

    private final MinecraftAccess mc;
    private boolean simulatedInUnloadedChunks;
    private int firstUnloadedTick = -1;
    private static final int PROGRESSIVE_SIM_THRESHOLD = 2500;
    private static final int PROGRESSIVE_SIM_CHUNK = 2000;
    private static final int ROUTE_SLICE_FIRST = 20;
    private static final int ROUTE_SLICE_LEAST = 40;
    private static final int RESTORED_FIRST = 80;
    private static final int EDITED_FIRST = 250;
    private static final long ROUTE_SLICE_NANOS = 2_500_000L;
    private static final long ROUTE_SLICES_SHOWN_NANOS = 150_000_000L;
    private boolean progressiveInSlices;
    private boolean finishing;
    private long slicesShownAt;

    private final Simulator simulator;

    private final InputData inputData = new InputData();
    private final OverlayManager overlayManager = new OverlayManager();
    private final BoxController boxController = new BoxController();
    private final Settings settings = new Settings();
    private final SelectionManager selection;
    private final ConstraintSelection constraintSelection = new ConstraintSelection();
    private de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverConstraintSource constraintSource;
    private AngleSolverTable angleSolverTable;
    private final SimulationRunner runner;
    private final BoxDragController dragController;
    private final StartDragController startDragController;
    private final BoxSelectController selectController;
    private final BoxSelectController blockPickController;
    private final YawGizmoController yawGizmo;
    private final SaveController saveController;
    private final PlaybackController playback;

    private Path settingsPath;
    private boolean startInitialized;
    private BlockOverrideCheck.Pending blockCheckPending = BlockOverrideCheck.pending(Collections.<int[]>emptyList());
    private final BlockOverrideCheck.Reach blockReach;
    private String modVersion = "?";
    private InputOverlay inputOverlay;
    private FilePickerPort filePicker;
    private BlockPicker blockPicker;
    private AngleSolverState angleSolverState;
    private AngleSolverEngine solverEngine;
    private TurnProfileController turnProfile;
    private AttemptTracker attemptTracker;
    private PracticeMacro practiceMacro;
    private PlaybackBridge playbackBridge;
    private final de.legoshi.parkourcalc.core.record.HumanRecorder recorder;
    private ConstraintKeyController constraintKeyController;
    private UndoController<de.legoshi.parkourcalc.core.save.SaveFile> undoController;
    private RunTicksController runTicks;
    private final HudMessages hudMessages = new HudMessages();
    private final OsSystemBridge systemBridge = new OsSystemBridge();

    private de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel forwardModel;
    private de.legoshi.parkourcalc.core.anglesolver.solver.PhysicsVariant physicsVariant =
            de.legoshi.parkourcalc.core.anglesolver.solver.PhysicsVariant.VANILLA;
    private de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverWindow angleSolverWindow;
    private NoTurnSearchController noTurnSearch;
    private SenseSearchController senseSearch;
    private RouteSearchController routeSearch;
    private RouteSpan routeSpan;
    private RouteKeys routeKeys;
    private java.util.function.Function<RouteGame.Key, String> routeKeyNames = key -> null;
    private final BlockOverrideWorld blockOverrideWorld;
    private final WorldMarks worldMarks;
    private RouteGlow routeGlow;
    private final BlockPlacing blockPlacing;

    public Application(Simulator simulator, MinecraftAccess mc) {
        this.mc = mc;
        this.simulator = simulator;
        this.selection = new SelectionManager(mc);
        this.runner = new SimulationRunner(simulator);
        this.saveController = new SaveController(inputData, runner, mc, this::runSimulation);
        this.saveController.setRetriggerFrom(tick -> runSimulation(tick, true, RESTORED_FIRST));
        this.startDragController = new StartDragController(runner, boxController, selection,
                saveController::markDirty, this::runSimulation, this::runSimulationPreview,
                SimulationRunner.DEFAULT_DRAG_TOLERANCE);
        // Start box is the "Start" anchor: draggable to reposition, and tap-selectable as path index 0.
        this.dragController = new BoxDragController(boxController, startDragController);
        this.selectController = new BoxSelectController(this::pickWorld, this::commitWorldTap);
        this.blockPickController = new BoxSelectController(this::pickBlockOverride, this::commitWorldTap, true);
        this.yawGizmo = new YawGizmoController(
                boxController,
                this::handleStartYawChange,
                this::handleTickYawChange,
                this::handleStartPitchChange,
                this::handleTickPitchChange
        );
        this.playback = new PlaybackController(inputData, runner, settings);
        this.playback.setStartRangeResolver(this::resolvePlaybackStartRange);
        this.blockOverrideWorld = new BlockOverrideWorld(inputData, selection);
        this.worldMarks = new WorldMarks(settings, blockOverrideWorld, () -> routeGlow);
        this.playback.setOnReplayRow(blockOverrideWorld::setReplayRow);
        this.blockOverrideWorld.setBlockReader(mc::describeBlockState);
        this.blockOverrideWorld.setShapeSource(mc::blockShape);
        this.blockOverrideWorld.setOnDesync((row, tick, expectedPlaced) -> pushHudMessage(
                "Tick " + tick + ": block at " + row.x + " " + row.y + " " + row.z
                        + (expectedPlaced ? " not placed" : " still there"), HudMessageStyle.COLOR_WARN));
        this.blockReach = BlockOverrideCheck.reachOf(mc);
        this.blockPlacing = new BlockPlacing(mc, inputData, blockOverrideWorld, settings, hudMessages, this::onBlockOverridesChanged);
        this.blockPlacing.setUiOpener(this::setControlPanelOpen);
        this.recorder = new de.legoshi.parkourcalc.core.record.HumanRecorder(saveController::getSaveStore, mc::getMouseSensitivity);
    }

    private PlaybackController.StartRange resolvePlaybackStartRange() {
        finishProgressiveSimulationNow();
        if (selection.isEmpty()) return null;

        int rowCount = inputData.size();
        if (rowCount == 0) return null;

        Set<Integer> rows = selection.getSelectedRows();
        int first;
        int stopExclusive;
        if (rows.isEmpty()) {
            first = 0;
            stopExclusive = rowCount;
        } else {
            first = Collections.min(rows);
            int last = Collections.max(rows);
            if (first < 0 || first >= rowCount) return null;
            stopExclusive = (rows.size() == 1) ? rowCount : Math.min(last + 1, rowCount);
        }

        TickState pre = boxController.getState(first);
        Vec3dCore pos = pre != null ? pre.position : runner.getStartPosition();
        Vec3dCore vel = pre != null ? pre.velocity : runner.getStartVelocity();
        float yaw = pre != null ? pre.yaw : runner.getStartYaw();
        return new PlaybackController.StartRange(first, stopExclusive, pos, vel, yaw, getCheckpointSafe(first));
    }

    private de.legoshi.parkourcalc.core.sim.Checkpoint getCheckpointSafe(int index) {
        if (runner.hasDirectCheckpoint(index)) {
            return runner.getCheckpoint(index);
        }
        return mc.runOnServerThread(() -> runner.getCheckpoint(index));
    }

    private StartResumeState describeResumeSafe(int index) {
        if (runner.hasDirectCheckpoint(index)) {
            return runner.describeResumeAt(index);
        }
        return mc.runOnServerThread(() -> runner.describeResumeAt(index));
    }

    private void promptSaveSelectionAsTas(FileMenu fileMenu) {
        finishProgressiveSimulationNow();
        Set<Integer> rows = selection.getSelectedRows();
        if (rows.isEmpty()) return;
        int first = Collections.min(rows);
        List<InputRow> copied = new ArrayList<>(rows.size());
        List<Integer> sourceRows = new ArrayList<>(rows.size());
        for (int idx : rows) {
            if (idx >= 0 && idx < inputData.size()) {
                copied.add(inputData.get(idx).copy());
                sourceRows.add(idx);
            }
        }
        if (copied.isEmpty()) return;

        TickState pre = boxController.getState(first);
        Vec3dCore pos = pre != null ? pre.position : runner.getStartPosition();
        Vec3dCore vel = pre != null ? pre.velocity : runner.getStartVelocity();
        float yaw = pre != null ? pre.yaw : runner.getStartYaw();
        float pitch = pre != null ? boxController.getPitch(first) : runner.getStartPitch();
        StartResumeState resume = pre != null ? describeResumeSafe(first) : runner.getStartResumeState();
        fileMenu.promptSaveSelectionAsTas(copied, sourceRows, pos, vel, yaw, pitch, resume);
    }

    public void setPhysicsVariant(de.legoshi.parkourcalc.core.anglesolver.solver.PhysicsVariant variant) {
        physicsVariant = variant == null ? de.legoshi.parkourcalc.core.anglesolver.solver.PhysicsVariant.VANILLA : variant;
    }

    public de.legoshi.parkourcalc.core.anglesolver.solver.PhysicsVariant getPhysicsVariant() {
        return physicsVariant;
    }

    public void setModVersion(String modVersion) {
        this.modVersion = modVersion;
    }

    public void setupUi() {
        inputOverlay = new InputOverlay(inputData, settings, selection, this::onUserChange,
                this::setStartToPlayer, playback, mc, boxController, this::pushHudMessage
        );
        inputOverlay.setShortcutsEnabled(() -> imgui.ImGui.isWindowFocused(imgui.flag.ImGuiFocusedFlags.RootAndChildWindows));
        inputOverlay.setUnloadedChunkWarning(() -> simulatedInUnloadedChunks);
        inputOverlay.setRowFlags(() -> settings.viewOnejumpSetup || settings.viewOnejumpKeys || settings.viewTurnProfile,
                new InputOverlay.RowFlag("Keys", "Onejump: an attempt must press exactly these keys at this tick. Drag to paint."
                        + " Shift click a key cell to make that key optional at that tick (hollow): it may be pressed or not.",
                        InputRow::isOnejumpKeys, r -> r.setOnejumpKeys(!r.isOnejumpKeys()))
                        .visibleWhen(() -> settings.viewOnejumpKeys),
                new InputOverlay.RowFlag("Turn", "Onejump: the facing of this tick is checked and drawn in the Turn Profile."
                        + " Right click: Still, the facing must not move at all at this tick (catches a preturn).",
                        r -> r.getOnejumpFace() != InputRow.ONEJUMP_FACE_OFF,
                        r -> r.setOnejumpFace(r.getOnejumpFace() != InputRow.ONEJUMP_FACE_OFF
                                ? InputRow.ONEJUMP_FACE_OFF : InputRow.ONEJUMP_FACE_CHECK),
                        "Still", r -> r.getOnejumpFace() == InputRow.ONEJUMP_FACE_STILL,
                        r -> r.setOnejumpFace(r.getOnejumpFace() == InputRow.ONEJUMP_FACE_STILL
                                ? InputRow.ONEJUMP_FACE_CHECK : InputRow.ONEJUMP_FACE_STILL))
                        .visibleWhen(() -> settings.viewTurnProfile),
                new InputOverlay.RowFlag("LB", "Onejump: the land block tick, the first tick before the player is on the"
                        + " ground again. Its X or Z constraint is the landing constraint and the attempt is judged here."
                        + " One row only; it also sets the solver's goal tick.",
                        InputRow::isOnejumpLand, this::toggleLandRow).visibleWhen(() -> settings.viewOnejumpSetup));

        angleSolverState = new AngleSolverState();
        FileSystemSaveStore saveStore = saveController.getSaveStore();
        String mcVersion = saveStore != null ? saveStore.getMcVersion() : null;
        forwardModel = ExactJumpModel.forMcVersion(mcVersion, physicsVariant).withVelocityCodec(mc.velocityPacketCodec());
        inputOverlay.setMcVersion(mcVersion);
        constraintKeyController = new ConstraintKeyController(
                mc, angleSolverState, selection, constraintSelection, saveController::markDirty,
                forwardModel.modern(), inputData::size, settings, this::pushHudMessage);
        saveController.setAngleSolver(angleSolverState);
        saveController.setDebugSource(boxController, settings);
        saveController.setEnsureSimulated(this::finishProgressiveSimulationNow);
        saveController.setSimulating(runner::isProgressiveActive);
        angleSolverTable = new AngleSolverTable(angleSolverState, settings, selection, constraintSelection, inputData::size);
        inputOverlay.setAngleSolver(angleSolverTable);
        inputOverlay.setConstraintDeleteHandlers(this::countSelectedConstraints, this::removeSelectedConstraints);
        angleSolverTable.setConstraintDeleteHandlers(this::countSelectedConstraints, this::removeSelectedConstraints);
        StartStateTable startStateTable = new StartStateTable(runner, () -> onUserChange(-1), this::copyStartTeleportCommand,
                this::setStartToPlayer);
        inputOverlay.setStartState(startStateTable);
        FileSystemSaveStore graphStore = saveStore == null ? null : new FileSystemSaveStore(
                saveStore.getSaveDir().resolve("graphs"), saveStore.getModVersion(), saveStore.getMcVersion(),
                null, GraphPresetIO.infoParser());
        saveController.setGraphStore(graphStore);
        AngleSolverEngine angleSolverEngine = new AngleSolverEngine(angleSolverState, boxController, inputData, this::onUserChange, forwardModel);
        angleSolverEngine.setOnStartMoved(runner::setStartPosition);
        angleSolverEngine.setOnStartYawChanged(runner::setStartYaw);
        angleSolverEngine.setSprintTapLookup(tick -> {
            StartResumeState resume = runner.describeResumeAt(tick);
            return resume == null ? -1 : resume.sprintWindow;
        });
        angleSolverEngine.setUltrawarm(mc::isUltrawarm);
        this.solverEngine = angleSolverEngine;
        if (saveStore != null) {
            angleSolverEngine.setRunLog(new SolveRunLog(saveStore.getSaveDir().resolve("runs"),
                    saveStore.getModVersion(), saveStore.getMcVersion()));
        }
        saveController.setSolverEngine(angleSolverEngine);
        undoController = new UndoController<>(
                () -> SaveIO.undoSignature(inputData, runner.getStartPosition(), runner.getStartVelocity(),
                        runner.getStartYaw(), runner.getStartPitch(), runner.getStartResumeState(), angleSolverState),
                () -> SaveIO.buildUndoSnapshot(inputData, runner.getStartPosition(), runner.getStartVelocity(),
                        runner.getStartYaw(), runner.getStartPitch(), runner.getStartResumeState(), angleSolverState),
                SaveIO::undoJson,
                saveController::applySnapshotJson);
        undoController.readsAhead(SaveIO::parseSafe, saveController::applySnapshot);
        saveController.setUndoController(undoController);
        VelocityMapController velocityMapController = new VelocityMapController(
                angleSolverState, boxController, runner, saveController, inputData, forwardModel,
                this::onUserChange, Math.max(2, Runtime.getRuntime().availableProcessors() - 2));
        GraphEditorWindow graphEditorWindow = new GraphEditorWindow(angleSolverEngine);
        AngleSolverWindow angleSolverWindow = new AngleSolverWindow(angleSolverState, settings, inputData::size, angleSolverEngine, velocityMapController.widget(), graphStore, graphEditorWindow);
        angleSolverWindow.setApplySurfaceState(this::applyPathSurfaceState);
        angleSolverWindow.setStartGate(this::routeLetsStart);
        this.angleSolverWindow = angleSolverWindow;
        angleSolverWindow.setPlayerYawSupplier(mc::getPlayerYaw);
        angleSolverWindow.setTeleportAtRow(t -> t >= 0 && t < inputData.size() && inputData.get(t).isTeleportEnabled());
        runTicks = new RunTicksController(angleSolverState, angleSolverEngine, inputData, constraintSelection,
                () -> runSimulationSync(-1), saveController::markDirty, this::pushHudMessage);
        runTicks.setRunSimulationFrom(this::runSimulationSync);
        runTicks.setEnsureSimulated(this::finishProgressiveSimulationNow);
        angleSolverWindow.setRunTicksControls(runTicks);
        noTurnSearch = new NoTurnSearchController(inputData, runner, boxController, angleSolverState,
                angleSolverEngine, forwardModel, mc, this::onUserChange, this::pushHudMessage, runTicks::isRunning,
                settings, this::saveSettings);
        senseSearch = new SenseSearchController(inputData, angleSolverState, angleSolverEngine,
                forwardModel, this::onUserChange, mc::getMouseSensitivity, mc::setMouseSensitivity);
        routeSearch = new RouteSearchController(inputData, angleSolverState, simulator, mc, this::getCheckpointSafe,
                this::finishProgressiveSimulationNow, this::onRouteShown);
        routeSearch.setPlaceAt(row -> {
            TickState at = boxController.getState(row);
            return at == null ? null : at.position;
        });
        routeSearch.setWaits(this::isPlaybackRunning);
        inputOverlay.setYawUnlock(new YawUnlock(inputData, simulator, mc, this::getCheckpointSafe,
                this::finishProgressiveSimulationNow, this::onUserChange, this::pushHudMessage)::unlock);
        RouteGame routeGame = routeGame();
        routeSpan = new RouteSpan(inputData, angleSolverState, routeSearch, settings, selection, routeGame);
        routeKeys = new RouteKeys(routeSpan, routeSearch, settings, selection,
                () -> inputData.rowSignatureHash() * 31 + inputData.getBlockOverrides().modCount(), routeGame);
        routeGlow = new RouteGlow(routeSpan, routeSearch, routeGame, settings);
        angleSolverTable.setRouteGoalRow(routeSpan::isOpenGoal);
        angleSolverTable.setRouteMarks(routeSpan);
        inputOverlay.setRouteSpanMenu(routeSpan);
        constraintKeyController.setGoalRow(routeSpan);
        constraintKeyController.setHeightRow(row -> routeSpan.isGoal(row));
        de.legoshi.parkourcalc.core.ui.anglesolver.StratfinderWindow stratfinderWindow =
                new de.legoshi.parkourcalc.core.ui.anglesolver.StratfinderWindow(noTurnSearch);
        turnProfile = new TurnProfileController(angleSolverEngine, angleSolverState, inputData,
                () -> settings.viewOnejumpSetup || settings.viewTurnProfile || settings.viewOnejumpKeys,
                mc::getMouseSensitivity, () -> settings.turnProfileAttempts, () -> settings.onejumpSpreadAttempts,
                new TurnProfileStore(saveController::getSaveStore), saveController::currentName,
                t -> boxController.getState(t),
                () -> SaveIO.undoSignature(inputData, runner.getStartPosition(), runner.getStartVelocity(),
                        runner.getStartYaw(), runner.getStartPitch(), runner.getStartResumeState(), angleSolverState));
        attemptTracker = new AttemptTracker(turnProfile, () -> settings.viewTurnProfile || settings.viewOnejumpKeys
                || settings.viewOnejumpSetup, this::isPlaybackRunning, () -> settings.onejumpTurnTiming);
        practiceMacro = new PracticeMacro(turnProfile, attemptTracker, settings);
        practiceMacro.setBridge(playbackBridge);
        playback.setOnStart(practiceMacro::stop);
        attemptTracker.setResetListener(practiceMacro::onReset);
        attemptTracker.setMacroMode(practiceMacro::activeMode);
        attemptTracker.setStopKeysOnFail(() -> settings.onejumpStopKeysOnFail);
        attemptTracker.setStopTurnOnFail(() -> settings.onejumpStopTurnOnFail);
        saveController.setDocumentListener(new SaveController.DocumentListener() {
            @Override
            public void saved(String name) {
                turnProfile.onTasSaved(name);
            }

            @Override
            public void replaced() {
                angleSolverTable.onTasReplaced();
                blockOverrideWorld.refresh(true);
                turnProfile.onTasReplaced();
                practiceMacro.stop();
                noTurnSearch.onDocumentReplaced();
                senseSearch.onDocumentReplaced();
                routeSearch.onDocumentReplaced();
                routeSpan.onTasReplaced();
            }

            @Override
            public void deleted(String name) {
                turnProfile.onTasDeleted(name);
            }
        });
        attemptTracker.setForecastEnabled(() -> (settings.onejumpOffsetLive || settings.onejumpOffsetHover)
                && turnProfile.isChecked());
        turnProfile.setSurfaceApplier((from, to) -> applyPathSurfaceState(from, to, false));
        de.legoshi.parkourcalc.core.ui.anglesolver.TurnProfileWindow turnProfileWindow =
                new de.legoshi.parkourcalc.core.ui.anglesolver.TurnProfileWindow(turnProfile, attemptTracker, settings,
                        this::saveSettings);
        de.legoshi.parkourcalc.core.ui.anglesolver.OnejumpKeysWindow onejumpKeysWindow =
                new de.legoshi.parkourcalc.core.ui.anglesolver.OnejumpKeysWindow(turnProfile, attemptTracker, settings,
                        this::saveSettings);
        de.legoshi.parkourcalc.core.ui.anglesolver.OnejumpSetupWindow onejumpSetupWindow =
                new de.legoshi.parkourcalc.core.ui.anglesolver.OnejumpSetupWindow(turnProfile, attemptTracker, settings,
                        this::saveSettings);

        constraintSource = new de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverConstraintSource(
                angleSolverState, boxController, () -> settings.showConstraints, settings, selection, constraintSelection);
        de.legoshi.parkourcalc.core.render.PathRenderPlan.setConstraintSource(constraintSource);
        de.legoshi.parkourcalc.core.render.PathRenderPlan.setDeviationTickSource(angleSolverState::getApplyDeviationTick);
        de.legoshi.parkourcalc.core.render.PathRenderPlan.setSolverStartTickSource(angleSolverState::getStartTick);
        de.legoshi.parkourcalc.core.render.PathRenderPlan.setSolverGoalTickSource(angleSolverState::getLandingTick);
        de.legoshi.parkourcalc.core.render.PathRenderPlan.setFocusSource(this::tickFocus);
        de.legoshi.parkourcalc.core.render.PathRenderPlan.setLiveSource(
                new de.legoshi.parkourcalc.core.ui.anglesolver.LiveBestPathSource(
                        angleSolverEngine, boxController, () -> settings.viewAngleSolver));
        de.legoshi.parkourcalc.core.render.PathRenderPlan.setReachProbe(new de.legoshi.parkourcalc.core.render.ReachProbe() {
            @Override
            public double eyeHeight(boolean sneaking) {
                return mc.getEyeHeight(sneaking);
            }

            @Override
            public double hitDistance(double originX, double originY, double originZ,
                                      double dirX, double dirY, double dirZ, double maxDistance) {
                return mc.clipBlockDistance(new Vec3dCore(originX, originY, originZ),
                        new Vec3dCore(dirX, dirY, dirZ), maxDistance);
            }

            @Override
            public double blockReach() {
                return settings.hitDistanceGameReach ? mc.getBlockReach() : 4.5;
            }

            @Override
            public double[] lookDirection(float yawDeg, float pitchDeg) {
                Vec3dCore d = mc.getLookVector(yawDeg, pitchDeg);
                return new double[] {d.x, d.y, d.z};
            }
        });

        TickInfoPanel tickInfoPanel = new TickInfoPanel(boxController, inputData, selection, settings, runner, this::pushHudMessage);
        ServerEventLogPanel serverEventLogPanel = new ServerEventLogPanel(runner, selection);
        PerfOverlay perfOverlay = new PerfOverlay();
        FileMenu fileMenu = new FileMenu(saveController, filePicker, settings, this::saveSettings);
        inputOverlay.setSaveSelectionAsTasHandler(() -> promptSaveSelectionAsTas(fileMenu));
        SettingsModal settingsModal = new SettingsModal(settings, this::saveSettings);
        settingsModal.setPairedSimulationHook(simulator.supportsPairedSimulation(), this::applyPairedSimulationChange);
        settingsModal.setOnejumpHook(practiceMacro::stop);
        HudMessagesPanel hudMessagesPanel = new HudMessagesPanel(hudMessages, settings);
        MainWindowOverlay mainWindow = new MainWindowOverlay(
                inputOverlay, inputData, fileMenu, settings, this::saveSettings,tickInfoPanel, perfOverlay,
                settingsModal, systemBridge, saveController::getSaveStore, modVersion, mc, this::undo, this::redo,
                hudMessagesPanel
        );
        mainWindow.setServerEventLogPanel(serverEventLogPanel);
        mainWindow.setReplayKeystrokesPanel(new ReplayKeystrokesPanel(playback, settings));
        mainWindow.setStratfinderMenu(stratfinderWindow::isOpen, () -> {
            if (stratfinderWindow.isOpen()) {
                stratfinderWindow.close();
                return;
            }
            if (!settings.viewAngleSolver) {
                settings.viewAngleSolver = true;
                saveSettings();
            }
            stratfinderWindow.open();
        });
        overlayManager.register(mainWindow);
        overlayManager.register(angleSolverWindow);
        overlayManager.register(new de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow(routeKeys, routeKeyNames, settings, this::saveSettings));
        overlayManager.register(graphEditorWindow);
        overlayManager.register(stratfinderWindow);
        overlayManager.register(turnProfileWindow);
        overlayManager.register(new de.legoshi.parkourcalc.core.ui.anglesolver.SenseFinderWindow(senseSearch, settings,
                this::saveSettings));
        overlayManager.register(onejumpKeysWindow);
        overlayManager.register(onejumpSetupWindow);
        overlayManager.register(new de.legoshi.parkourcalc.core.ui.BlockOverridesWindow(inputData, mc, settings,
                blockOverrideWorld, blockPlacing, this::saveSettings, this::onBlockOverridesChanged));
        overlayManager.register(new de.legoshi.parkourcalc.core.ui.RecorderWindow(recorder, settings, this::toggleRecording,
                this::saveSettings, systemBridge));
    }

    public de.legoshi.parkourcalc.core.record.HumanRecorder getRecorder() {
        return recorder;
    }

    public AttemptTracker getAttemptTracker() {
        return attemptTracker;
    }

    public void toggleRecording() {
        if (recorder.isRecording()) {
            java.nio.file.Path file = recorder.stop();
            if (file != null) pushHudMessage("Recording saved: " + file.getFileName());
            else pushHudMessage("Recording not saved: " + recorder.lastError(), HudMessageStyle.COLOR_WARN);
            return;
        }
        if (isPlaybackRunning()) {
            pushHudMessage("Stop playback before recording", HudMessageStyle.COLOR_WARN);
            return;
        }
        if (recorder.start()) pushHudMessage("Recording started");
        else pushHudMessage("Recording not started: " + recorder.lastError(), HudMessageStyle.COLOR_WARN);
    }

    public void setFilePicker(FilePickerPort filePicker) {
        this.filePicker = filePicker;
    }

    public void setBlockPicker(BlockPicker blockPicker) {
        this.blockPicker = blockPicker;
    }

    public AngleSolverState getAngleSolverState() {
        return angleSolverState;
    }

    public void initSettingsStorage(Path path) {
        this.settingsPath = path;
        SettingsIO.load(path, settings);
        de.legoshi.parkourcalc.core.anglesolver.noturn.PoolScreenAccelerator.setEnabled(settings.stratfinderGpu);
        ConstraintText.statsPrecision = settings.solverStatsPrecision;
        if (!simulator.supportsPairedSimulation()) {
            settings.pairedSimulation = false;
        }
        simulator.setPairedSimulation(settings.pairedSimulation);
        simulator.setPairedDamage(settings.pairedDamage);
    }

    public void applyPairedSimulationChange() {
        Vec3dCore startPos = runner.getStartPosition();
        Vec3dCore startVel = runner.getStartVelocity();
        float startYaw = runner.getStartYaw();
        StartResumeState startResume = runner.getStartResumeState();
        mc.runOnServerThread(() -> {
            simulator.setPairedSimulation(settings.pairedSimulation);
            simulator.setPairedDamage(settings.pairedDamage);
            runner.invalidate();
            return null;
        });
        runner.setStartPosition(startPos);
        runner.setStartVelocity(startVel);
        runner.setStartYaw(startYaw);
        runner.setStartResumeState(startResume);
        boxController.clearAll();
        runSimulation();
    }

    public void saveSettings() {
        SettingsIO.saveAsync(settingsPath, settings);
    }

    public void toggleShowPath() {
        settings.showPath = !settings.showPath;
        saveSettings();
        pushHudMessage(settings.showPath ? "Path shown" : "Path hidden");
    }

    /** Loader calls this each frame with the display height; resolves the auto-scale sentinel once, then persists. */
    public void resolveAutoScaleIfNeeded(int displayHeightPx) {
        if (settings.scaleIndex != Settings.AUTO_SCALE_INDEX) return;
        if (displayHeightPx <= 0) return;
        settings.scaleIndex = Settings.resolveAutoScaleIndex(displayHeightPx);
        saveSettings();
    }

    public void runSimulation() {
        runSimulation(-1);
    }

    private void runSimulationPreview(int maxRows) {
        if (senseSearch != null) senseSearch.invalidate();
        if (!mc.isReady() || !saveController.isSessionActive()) return;
        List<TickState> path = mc.runOnServerThread(() -> runner.simulateUpTo(inputData, maxRows));
        boxController.clearAll();
        for (TickState s : path) {
            boxController.add(s);
        }
        boxController.updatePitchesFrom(0, path.size(), runner.getStartPitch(), inputData.getRows());
    }

    private void runSimulationSync(int requestedDirtyTick) {
        runSimulation(requestedDirtyTick, false);
    }

    private void runSimulation(int requestedDirtyTick) {
        runSimulation(requestedDirtyTick, true);
    }

    private void runSimulation(int requestedDirtyTick, boolean allowProgressive) {
        runSimulation(requestedDirtyTick, allowProgressive, 0);
    }

    private void runSimulation(int requestedDirtyTick, boolean allowProgressive, int wantedSliceAfter) {
        if (senseSearch != null) senseSearch.invalidate();
        if (!mc.isReady()) return;
        if (!saveController.isSessionActive()) return;
        long t0 = Perf.now();
        int overrideRow = runner.firstRowChangedBy(inputData.getBlockOverrides());
        int firstDirty = requestedDirtyTick >= 0 && overrideRow >= 0
                ? Math.min(requestedDirtyTick, overrideRow) : requestedDirtyTick;
        if (runner.isProgressiveActive() && firstDirty > runner.progressiveCompletedTicks()) {
            firstDirty = runner.progressiveCompletedTicks();
        }
        final int dirtyTick = firstDirty;
        if (runner.isProgressiveActive()) showAddedTicks();
        boolean incremental = dirtyTick > 0 && runner.canResumeFrom(dirtyTick)
                && boxController.size() > dirtyTick && !DebugFlags.COMPARE_PARTIAL_SIM;
        int startRow = incremental ? dirtyTick : 0;
        int remaining = inputData.size() - startRow;
        int sliceAfter = wantedSliceAfter == 0 && remaining > PROGRESSIVE_SIM_THRESHOLD ? EDITED_FIRST : wantedSliceAfter;
        boolean slices = sliceAfter > 0 && incremental && remaining > sliceAfter + ROUTE_SLICE_LEAST;
        if (allowProgressive && (slices || remaining > PROGRESSIVE_SIM_THRESHOLD) && !DebugFlags.COMPARE_PARTIAL_SIM
                && !startDragController.isDragActive()) {
            progressiveInSlices = slices;
            slicesShownAt = System.nanoTime();
            int firstChunk = slices ? sliceAfter : PROGRESSIVE_SIM_CHUNK;
            List<TickState> firstPath = mc.runOnServerThread(() -> {
                runner.beginProgressive(incremental ? dirtyTick : -1, inputData, firstChunk);
                return new ArrayList<>(runner.getPath());
            });
            if (incremental) {
                boxController.replaceFrom(dirtyTick + 1, firstPath.subList(dirtyTick + 1, firstPath.size()));
            } else {
                boxController.clearAll();
                for (TickState s : firstPath) {
                    boxController.add(s);
                }
            }
            boxController.updatePitchesFrom(incremental ? dirtyTick + 1 : 0, firstPath.size(),
                    runner.getStartPitch(), inputData.getRows());
            if (!incremental) {
                firstUnloadedTick = UnloadedChunks.firstUnloadedFrom(mc, boxController.getStates(), 0);
            } else if (firstUnloadedTick < 0 || firstUnloadedTick > dirtyTick) {
                firstUnloadedTick = UnloadedChunks.firstUnloadedFrom(mc, boxController.getStates(), dirtyTick + 1);
            }
            simulatedInUnloadedChunks = firstUnloadedTick >= 0;
            Perf.stop("runSimulation", t0);
            return;
        }
        List<TickState> path = mc.runOnServerThread(() -> dirtyTick < 0
                ? runner.simulate(inputData)
                : runner.simulateFrom(dirtyTick, inputData));
        if (DebugFlags.COMPARE_PARTIAL_SIM && dirtyTick >= 0) {
            Vec3dCore startPos = runner.getStartPosition();
            Vec3dCore startVel = runner.getStartVelocity();
            float startYaw = runner.getStartYaw();
            List<TickState> fresh = mc.runOnServerThread(() -> {
                runner.invalidate();
                runner.setStartPosition(startPos);
                runner.setStartVelocity(startVel);
                runner.setStartYaw(startYaw);
                return runner.simulate(inputData);
            });
            DebugFlags.compareAndLog(path, fresh, dirtyTick);
            path = fresh;
        }
        if (incremental) {
            boxController.replaceFrom(dirtyTick + 1, path.subList(dirtyTick + 1, path.size()));
        } else {
            boxController.clearAll();
            for (TickState s : path) {
                boxController.add(s);
            }
        }
        boxController.updatePitchesFrom(incremental ? dirtyTick + 1 : 0, path.size(),
                runner.getStartPitch(), inputData.getRows());
        if (!incremental) {
            firstUnloadedTick = UnloadedChunks.firstUnloadedFrom(mc, boxController.getStates(), 0);
        } else if (firstUnloadedTick < 0 || firstUnloadedTick > dirtyTick) {
            firstUnloadedTick = UnloadedChunks.firstUnloadedFrom(mc, boxController.getStates(), dirtyTick + 1);
        }
        simulatedInUnloadedChunks = firstUnloadedTick >= 0;
        if (!startDragController.isDragActive()) {
            selection.retainBelow(boxController.size());
        }
        if (turnProfile != null) turnProfile.refresh();
        checkBlockOverrides();
        Perf.stop("runSimulation", t0);
    }

    private void checkBlockOverrides() {
        long t0 = Perf.now();
        List<int[]> waiting = new ArrayList<>();
        blockOverrideWorld.setSimProblems(BlockOverrideCheck.run(inputData, boxController, blockReach, waiting));
        blockCheckPending = BlockOverrideCheck.pending(waiting);
        Perf.stop("blockOverrideCheck", t0);
    }

    private void onBlockOverridesChanged(int hint) {
        saveController.markDirty();
        int row = runner.firstRowChangedBy(inputData.getBlockOverrides());
        if (row < 0 || row >= inputData.size()) {
            checkBlockOverrides();
            return;
        }
        runSimulation(row);
    }

    private void tickProgressiveSimulation() {
        if (!runner.isProgressiveActive() || !mc.isReady() || !saveController.isSessionActive()) return;
        mc.runOnServerThread(() -> progressiveInSlices && !finishing
                ? runner.stepProgressiveFor(ROUTE_SLICE_NANOS) : runner.stepProgressive(PROGRESSIVE_SIM_CHUNK));
        long now = System.nanoTime();
        if (!progressiveInSlices || !runner.isProgressiveActive() || now - slicesShownAt > ROUTE_SLICES_SHOWN_NANOS) {
            slicesShownAt = now;
            showAddedTicks();
        }
        if (!runner.isProgressiveActive()) {
            if (!startDragController.isDragActive()) {
                selection.retainBelow(boxController.size());
            }
            if (turnProfile != null) turnProfile.refresh();
            checkBlockOverrides();
        }
    }

    private void showAddedTicks() {
        int prevSize = boxController.size();
        List<TickState> full = runner.getPath();
        if (prevSize == 0 || full.size() <= prevSize) return;
        boxController.replaceFrom(prevSize, full.subList(prevSize, full.size()));
        boxController.updatePitchesFrom(prevSize, boxController.size(),
                runner.getStartPitch(), inputData.getRows());
        if (firstUnloadedTick < 0) {
            firstUnloadedTick = UnloadedChunks.firstUnloadedFrom(mc, boxController.getStates(), prevSize);
            simulatedInUnloadedChunks = firstUnloadedTick >= 0;
        }
    }

    private void finishProgressiveSimulationNow() {
        finishing = true;
        try {
            while (runner.isProgressiveActive() && mc.isReady() && saveController.isSessionActive()) {
                tickProgressiveSimulation();
            }
        } finally {
            finishing = false;
        }
    }

    private void onRouteShown(int dirtyTick) {
        saveController.markDirty();
        runSimulation(dirtyTick, true, Math.max(1, routeSearch.foundTicks()) + ROUTE_SLICE_FIRST);
    }

    private void showStatus() {
        if (blockPlacing.isActive()) return;
        String status = status();
        if (status == null) hudMessages.clearStatus();
        else hudMessages.setStatus(status, HudMessages.COLOR_DEFAULT);
        hudMessages.setStatusAccent(status != null && routeSearch.isRunning() ? routeGlow.accentArgb() : 0);
    }

    private String status() {
        if (runTicks != null && runTicks.isRunning()) return runTicks.status();
        if (solverEngine != null && solverEngine.isSolving()) {
            SolveResult live = solverEngine.liveBestResult();
            String text = String.format(Locale.ROOT, "Solving %.1fs", solverEngine.elapsedSeconds());
            return live == null ? text : text + " · " + live.getMet() + "/" + live.getTotal();
        }
        if (runner.isProgressiveActive() && !progressiveInSlices) {
            return "Simulating path " + runner.progressiveCompletedTicks() + " / " + runner.progressiveTotalTicks();
        }
        return routeKeys == null ? null : routeKeys.status();
    }

    private void simulateTo(int row) {
        finishing = true;
        try {
            while (runner.isProgressiveActive() && boxController.getState(row) == null
                    && mc.isReady() && saveController.isSessionActive()) {
                tickProgressiveSimulation();
                showAddedTicks();
            }
        } finally {
            finishing = false;
        }
    }

    private RouteGame routeGame() {
        return new RouteGame() {
            @Override
            public TickState stateAt(int row) {
                return boxController.getState(row);
            }

            @Override
            public Float pitchAt(int row) {
                return boxController.getPitch(row);
            }

            @Override
            public void simulateTo(int row) {
                if (row == ALL_ROWS) finishProgressiveSimulationNow();
                else Application.this.simulateTo(row);
            }

            @Override
            public void changed() {
                saveController.markDirty();
            }

            @Override
            public void settingsChanged() {
                saveSettings();
            }

            @Override
            public String blocker() {
                if (solverEngine.isSolving() || runTicks.isRunning()) return "Finish the current solve first";
                return isPlaybackRunning() ? "Stop playback before searching" : null;
            }

            @Override
            public void storeUndo() {
                undoController.store();
            }

            @Override
            public void wakeHelper() {
                routeSearch.windowShown(solverEngine.isSolving());
            }

            @Override
            public void say(String slot, String text, int color) {
                if (slot == null) pushHudMessage(text, color);
                else hudMessages.replace(slot, text, color, System.nanoTime());
            }
        };
    }

    private TickFocus tickFocus() {
        int[] hidden = routeGlow.hidden();
        return markedTicks().hiding(hidden[0], hidden[1]);
    }

    private TickFocus markedTicks() {
        if (settings.viewRoute && !solverEngine.isSolving()) {
            return routeSpan.isMarked() ? TickFocus.of(routeSpan.start(), routeSpan.end(), settings.dimOutsideRange) : TickFocus.NONE;
        }
        if (!settings.viewAngleSolver) return TickFocus.NONE;
        return TickFocus.of(angleSolverState.getStartTick(), angleSolverState.getLandingTick(), settings.dimOutsideRange);
    }

    private boolean routeLetsStart() {
        if (routeSearch == null || !routeSearch.isRunning()) return true;
        pushHudMessage("Route is still searching", HudMessageStyle.COLOR_WARN);
        return false;
    }

    /** Fired by the loader on disconnect / world join. */
    public void onWorldChange() {
        blockPlacing.reset();
        blockOverrideWorld.releaseAll();
        playback.stop();
        if (playbackBridge != null) playbackBridge.onWorldChange();
        if (solverEngine != null) solverEngine.cancel();
        if (noTurnSearch != null) noTurnSearch.cancel();
        if (senseSearch != null) senseSearch.cancel();
        if (routeSearch != null) routeSearch.onWorldChange();
        if (routeKeys != null) routeKeys.onWorldChange();
        runner.invalidate();
        boxController.clearAll();
        inputData.clear();
        inputData.getBlockOverrides().clear();
        saveController.endSession();
        if (undoController != null) undoController.onDocumentReplaced(null);
        if (runTicks != null) runTicks.reset();
        if (angleSolverState != null) angleSolverState.clearResult();
        if (angleSolverTable != null) angleSolverTable.onTasReplaced();
        if (practiceMacro != null) practiceMacro.stop();
        if (attemptTracker != null) attemptTracker.reset();
        if (recorder.isRecording()) recorder.stop();
        simulatedInUnloadedChunks = false;
        firstUnloadedTick = -1;
        blockCheckPending = BlockOverrideCheck.pending(Collections.<int[]>emptyList());
        hudMessages.clearStatus();
        startInitialized = false;
    }

    public void undo() {
        if (undoController == null) return;
        boolean done = undoController.undo();
        if (done && routeSpan != null) routeSpan.onUndo();
        pushHudMessage(done ? "Undo" : "Nothing to undo",
                done ? HudMessages.COLOR_DEFAULT : HudMessageStyle.COLOR_WARN);
    }

    public void redo() {
        if (undoController == null) return;
        boolean done = undoController.redo();
        if (done && routeSpan != null) routeSpan.onUndo();
        pushHudMessage(done ? "Redo" : "Nothing to redo",
                done ? HudMessages.COLOR_DEFAULT : HudMessageStyle.COLOR_WARN);
    }

    public void pushHudMessage(String text) {
        pushHudMessage(text, HudMessages.COLOR_DEFAULT);
    }

    public void pushHudMessage(String text, int colorArgb) {
        hudMessages.push(text, colorArgb, System.nanoTime());
    }

    public void setStartToPlayer() {
        if (!mc.isReady()) return;
        runner.setStartPosition(mc.getPlayerPosition());
        runner.setStartYaw(mc.getPlayerYaw());
        onUserChange(-1);
    }

    public void copyTeleportCommand() {
        finishProgressiveSimulationNow();
        int row = firstSelectedRow();
        TickState state = row >= 0 ? boxController.getState(row) : null;
        if (state == null) {
            copyStartTeleportCommand();
            return;
        }
        ImGui.setClipboardText(TeleportCommand.format(state.position,
                boxController.getAppliedYaw(row), boxController.getAppliedPitch(row)));
        pushHudMessage("Copied teleport for tick " + (row + 1));
    }

    public void copyStartTeleportCommand() {
        ImGui.setClipboardText(TeleportCommand.format(
                runner.getStartPosition(), runner.getStartYaw(), runner.getStartPitch()));
        pushHudMessage("Copied teleport for start");
    }

    private WorldPick pickWorld(Vec3dCore rayOrigin, Vec3dCore rayDirection) {
        return boxController.pickWorld(rayOrigin, rayDirection, clickableConstraints(), () -> blockAhead(rayOrigin, rayDirection));
    }

    private de.legoshi.parkourcalc.core.render.ConstraintBoxSource clickableConstraints() {
        return constraintSource != null ? constraintSource : de.legoshi.parkourcalc.core.render.ConstraintBoxSource.NONE;
    }

    private double blockAhead(Vec3dCore eye, Vec3dCore look) {
        return mc.clipBlockDistance(eye, look, mc.getBlockReach());
    }

    private WorldPick pickBlockOverride(Vec3dCore rayOrigin, Vec3dCore rayDirection) {
        if (!settings.viewBlockOverrides || !blockOverrideWorld.isAvailable()) return null;
        double reach = mc.getBlockReach();
        BlockOverride picked = blockOverrideWorld.rowAlong(rayOrigin, rayDirection, reach);
        if (picked == null) return null;
        BlockHit hit = mc.getLookedAtHit();
        if (hit != null && (hit.x != picked.x || hit.y != picked.y || hit.z != picked.z)) {
            Vec3dCore toHit = hit.hitVec == null ? null : hit.hitVec.sub(rayOrigin);
            double world = toHit == null ? -1 : Math.sqrt(toHit.x * toHit.x + toHit.y * toHit.y + toHit.z * toHit.z);
            double own = blockOverrideWorld.distanceAlong(rayOrigin, rayDirection, picked, reach);
            if (world >= 0 && world + 1.0e-6 < own) return null;
        }
        int row = inputData.getBlockOverrides().indexOf(picked);
        return row < 0 ? null : WorldPick.blockOverride(row);
    }

    private void commitWorldTap(WorldPick pick) {
        if (pick == null) return;
        if (pick.kind == WorldPick.Kind.BLOCK_OVERRIDE) {
            BlockOverrides blocks = inputData.getBlockOverrides();
            if (pick.index < blocks.size()) blockOverrideWorld.select(blocks.get(pick.index));
            return;
        }
        if (pick.kind == WorldPick.Kind.CONSTRAINT) {
            if (pick.index >= boxController.size() - 1) return;
            selection.selectOnly(pick.index + 1);
            selection.requestScrollIntoView();
            constraintSelection.focus(pick.index, pick.constraintIndices);
            return;
        }
        if (pick.index < 0) return;
        if (pick.index >= boxController.size() - 1) return;
        selection.selectOnly(pick.index + 1);
        selection.requestScrollIntoView();
        constraintSelection.clear();
    }

    private void handleStartYawChange(float yaw) {
        runner.setStartYaw(yaw);
        onUserChange(-1);
    }

    private void handleTickYawChange(int rowIndex, float absoluteYaw) {
        if (rowIndex < 0 || rowIndex >= inputData.getRows().size()) return;
        InputRow row = inputData.getRows().get(rowIndex);
        if (row.isYawLocked()) {
            // Locked rows store the absolute facing directly.
            row.setYaw(absoluteYaw);
        } else {
            // InputRow.yaw is a delta added to states[rowIndex] (pre-row entity yaw) by Simulator.applyYaw.
            float prevTickYaw = boxController.getYaw(rowIndex);
            float delta = absoluteYaw - prevTickYaw;
            while (delta > 180.0f) delta -= 360.0f;
            while (delta < -180.0f) delta += 360.0f;
            row.setYaw(delta);
        }
        onUserChange(rowIndex);
    }

    private void handleStartPitchChange(float pitch) {
        runner.setStartPitch(pitch);
        onUserChange(-1);
    }

    private void handleTickPitchChange(int rowIndex, float absolutePitch) {
        if (rowIndex < 0 || rowIndex >= inputData.getRows().size()) return;
        InputRow row = inputData.getRows().get(rowIndex);
        if (row.isPitchLocked()) {
            row.setPitch(absolutePitch);
        } else {
            row.setPitch(absolutePitch - boxController.getPitch(rowIndex));
        }
        onUserChange(rowIndex);
    }

    private void onUserChange(int dirtyTick) {
        saveController.markDirty();
        runSimulation(dirtyTick);
    }

    /** Loader calls this from its world-render hook to advance drag picking. */
    public void tickDrag() {
        if (!mc.isReady()) return;
        if (!startInitialized) {
            runner.setStartPosition(mc.getPlayerPosition());
            startInitialized = true;
            saveController.tryReopenLastSave();
        }
        tickProgressiveSimulation();
        if (undoController != null && (runTicks == null || !runTicks.isRunning())
                && (routeSearch == null || !routeSearch.isRunning())
                && !dragController.isDragging() && !yawGizmo.isEngaged()) {
            undoController.tick(System.nanoTime());
        }
        pollSolver();
        blockPlacing.tick();
        if (noTurnSearch != null) noTurnSearch.poll();
        if (senseSearch != null) senseSearch.poll();
        if (routeSearch != null) {
            routeSearch.poll();
            routeKeys.poll();
        }
        showStatus();
        boolean pathInert = isControlPanelOpen() || !settings.showPath;
        if (pathInert && !dragController.isDragging() && !yawGizmo.isEngaged()) {
            dragController.tick(Vec3dCore.ZERO, Vec3dCore.ZERO, false, 0.0, 0.0, true, false);
            selectController.tick(Vec3dCore.ZERO, Vec3dCore.ZERO, false, 0.0, 0.0, true);
            yawGizmo.tick(Vec3dCore.ZERO, Vec3dCore.ZERO, false, false, 0.0, 0.0, true);
            return;
        }
        Vec3dCore eye = mc.getEyePosition();
        Vec3dCore look = mc.getLookDirection();
        double cursorX = mc.getCursorScreenX();
        double cursorY = mc.getCursorScreenY();
        dragController.tick(
                eye,
                look,
                mc.isMousePressedLeft(),
                cursorX,
                cursorY,
                pathInert,
                mc.isShiftDown()
        );
        selectController.tick(
                eye,
                look,
                mc.isSelectTickPressed(),
                cursorX,
                cursorY,
                pathInert
        );
        blockPickController.tick(
                mc.getEyePosition(),
                mc.getLookDirection(),
                mc.isMousePressedRight(),
                mc.getCursorScreenX(),
                mc.getCursorScreenY(),
                pathInert || !settings.viewBlockOverrides || blockPlacing.isActive()
        );
        yawGizmo.tick(
                eye,
                look,
                mc.isMousePressedRight(),
                mc.isCtrlDown(),
                cursorX,
                cursorY,
                pathInert
        );
    }

    public void onConstraintKey(boolean enter, boolean remove) {
        if (constraintKeyController != null) constraintKeyController.onKey(enter, remove);
    }

    public void onGoalKey() {
        if (constraintKeyController == null || !mc.isReady()) return;
        if (!settings.viewRoute) {
            settings.viewRoute = true;
            saveSettings();
        }
        constraintKeyController.onGoalKey();
    }

    public void removeSelectedConstraints() {
        if (constraintKeyController != null) constraintKeyController.removeSelected();
    }

    public int countSelectedConstraints() {
        return constraintKeyController != null ? constraintKeyController.countSelected() : 0;
    }

    public void captureAngleSolverBlock(BlockSelection.Kind kind) {
        if (blockPicker == null || angleSolverState == null || kind == null) return;
        BlockHit look = mc.getLookedAtHit();
        if (look == null) return;
        PickedBlock hit = blockPicker.pickBlock(look.x, look.y, look.z);
        if (hit == null) return;
        angleSolverState.toggleBlock(new BlockSelection(kind, hit.x, hit.y, hit.z, hit.box, hit.boxes));
    }

    public void clearAngleSolverBlocks() {
        if (angleSolverState != null) angleSolverState.clearBlocks();
    }

    private void pollSolver() {
        if (solverEngine == null) return;
        if (runTicks != null) {
            runTicks.poll();
            if (runTicks.isRunning()) return;
        }
        boolean wasSolving = solverEngine.isSolving();
        solverEngine.poll();
        if (solverEngine.isSolving() || !wasSolving) return;
        SolveResult done = angleSolverState.getResult();
        if (done == null) return;
        saveController.markDirty();
        if (done.isSuccess() && !done.getYaws().isEmpty()) {
            solverEngine.apply();
            if (angleSolverState.getApplyDeviation() != null) {
                pushHudMessage("Solved · sim diverged at T" + (angleSolverState.getApplyDeviationTick() + 1),
                        HudMessageStyle.COLOR_WARN);
            } else {
                pushHudMessage("Solved · applied", HudMessageStyle.COLOR_OK);
            }
        } else {
            pushHudMessage(done.headline() + " · " + done.getMet() + "/" + done.getTotal() + " constraints met",
                    HudMessageStyle.COLOR_DANGER);
        }
    }

    public void solveAngleSolver() {
        if (solverEngine == null) return;
        if (runTicks != null && runTicks.isRunning()) {
            runTicks.cancel();
            return;
        }
        if (solverEngine.isSolving()) {
            solverEngine.stopAndUseBest();
            if (!solverEngine.isSolving()) pushHudMessage("Solve cancelled", HudMessageStyle.COLOR_WARN);
            return;
        }
        if (!mc.isReady() || !routeLetsStart()) return;
        finishProgressiveSimulationNow();
        if (solveRangeCrossesTeleport()) {
            pushHudMessage("Can't solve: the solve range crosses a teleport", HudMessageStyle.COLOR_WARN);
            return;
        }
        if (runTicks != null) runTicks.start();
        else solverEngine.solve();
    }

    private boolean solveRangeCrossesTeleport() {
        if (angleSolverState == null) return false;
        int lo = Math.min(angleSolverState.getStartTick(), angleSolverState.getLandingTick());
        int hi = Math.max(angleSolverState.getStartTick(), angleSolverState.getLandingTick());
        for (int t = lo; t <= hi; t++) {
            if (t >= 0 && t < inputData.size() && inputData.get(t).isTeleportEnabled()) return true;
        }
        return false;
    }

    public void setSolverStartTickFromSelection() {
        if (angleSolverState == null) return;
        int tick = firstSelectedRow();
        if (tick < 0) {
            pushHudMessage("No tick selected", HudMessageStyle.COLOR_WARN);
            return;
        }
        angleSolverState.setStartTick(tick);
        saveController.markDirty();
        pushHudMessage("Solver start · T" + (tick + 1));
    }

    public void setRouteKeyNames(java.util.function.Function<RouteGame.Key, String> names) {
        routeKeyNames = names;
    }

    public void pressRouteKey() {
        if (routeKeys != null && mc.isReady()) routeKeys.press();
    }

    public void setRouteStartFromSelection() {
        if (routeSpan != null && mc.isReady()) routeSpan.markStart();
    }

    public void setRouteEndFromSelection() {
        if (routeSpan != null && mc.isReady()) routeSpan.markEnd();
    }

    public void setSolverLandingTickFromSelection() {
        if (angleSolverState == null) return;
        int tick = firstSelectedRow();
        if (tick < 0) {
            pushHudMessage("No tick selected", HudMessageStyle.COLOR_WARN);
            return;
        }
        angleSolverState.setLandingTick(tick);
        saveController.markDirty();
        pushHudMessage("Solver goal · T" + (tick + 1));
    }

    public void setSolverGoalFromLook(boolean customAngle) {
        if (angleSolverState == null) return;
        if (!mc.isReady()) {
            pushHudMessage("No player", HudMessageStyle.COLOR_WARN);
            return;
        }
        double yaw = Angles.wrap(mc.getPlayerYaw());
        if (customAngle) {
            angleSolverState.setCustomAngle(true);
            angleSolverState.setCustomAngleDeg(yaw);
        } else {
            angleSolverState.setGoalFromYaw(yaw);
        }
        saveController.markDirty();
        pushHudMessage("Solver goal · " + angleSolverState.goalLabel());
    }

    private int firstSelectedRow() {
        Set<Integer> rows = selection.getSelectedRows();
        return rows.isEmpty() ? -1 : rows.iterator().next();
    }

    private void toggleLandRow(InputRow row) {
        boolean on = !row.isOnejumpLand();
        for (InputRow other : inputData.getRows()) other.setOnejumpLand(false);
        row.setOnejumpLand(on);
        if (on && angleSolverState != null) {
            int tick = inputData.getRows().indexOf(row);
            if (tick >= 0) angleSolverState.setLandingTick(tick);
        }
    }

    public void applyPathSurfaceState() {
        if (angleSolverState == null) return;
        applyPathSurfaceState(angleSolverState.getStartTick(), angleSolverState.getLandingTick(), true);
    }

    public void applyPathSurfaceState(int from, int to, boolean notify) {
        if (angleSolverState == null) return;
        finishProgressiveSimulationNow();
        int start = Math.max(0, from);
        int end = Math.min(Math.min(inputData.size(), boxController.size() - 1), to);
        if (end <= start) {
            if (notify) pushHudMessage("Solver range invalid", HudMessageStyle.COLOR_WARN);
            return;
        }
        boolean changed = false;
        Set<Integer> damageTicks = new HashSet<>();
        for (de.legoshi.parkourcalc.core.sim.ServerSimEvent ev : runner.getServerEvents()) {
            if (ev.kind == de.legoshi.parkourcalc.core.sim.ServerSimEvent.Kind.DAMAGE_RULED) damageTicks.add(ev.tick);
        }
        for (int t = start; t < end; t++) {
            TickState s = boxController.getState(t + 1);
            if (s == null || !s.hasSurfaceSample()) continue;
            Slipperiness slip = Double.isNaN(s.groundFriction)
                    ? Slipperiness.AIR : Slipperiness.fromFriction(s.groundFriction);
            Medium medium = s.medium;
            boolean slipDefault = slip == angleSolverState.getDefaultSlipperiness();
            boolean mediumNone = medium == Medium.NONE;
            boolean damage = damageTicks.contains(t);
            TickState pre = boxController.getState(t);
            FlowVector flow = pre != null ? pre.flow : FlowVector.NONE;
            boolean flows = flow.pushes();
            TickConstraints tc = angleSolverState.tickConstraintsOrNull(t);
            if (tc == null && slipDefault && mediumNone && !damage && !flows) continue;
            StateOverride ov = angleSolverState.tickConstraints(t).getOverride();
            ov.setDamage(damage);
            if (slipDefault) ov.clearSlipperiness();
            else ov.setSlipperiness(slip);
            if (mediumNone) {
                ov.clearMedium();
            } else {
                ov.setMedium(medium);
                if (medium == Medium.SOULSAND) ov.setSoulsandCells(Math.max(1, s.soulsandCells));
            }
            ov.setFlowVector(flow);
            changed = true;
        }
        if (changed) saveController.markDirty();
        if (notify) pushHudMessage("Surface state applied · T" + (start + 1) + "-T" + end);
    }

    public boolean isControlPanelOpen() {
        return overlayManager.isControlPanelOpen();
    }

    public boolean isReady() {
        return mc.isReady();
    }

    public void setControlPanelOpen(boolean open) {
        overlayManager.setControlPanelOpen(open);
    }

    public void setOverlayOpener(java.util.function.Consumer<Boolean> opener) {
        blockPlacing.setUiOpener(opener);
    }

    public boolean placingMouse(int button, boolean down) {
        return blockPlacing.onMouse(button, down);
    }

    public boolean placingEscape() {
        return blockPlacing.onEscape();
    }

    public void togglePlacing() {
        blockPlacing.toggle();
    }

    public boolean shouldSuppressLeftClick() {
        if (blockPlacing.isActive()) return true;
        if (isPlaybackRunning()) return false;
        if (isControlPanelOpen() || !settings.showPath) return false;
        if (dragController.isDragging()) return true;
        if (!mc.isReady()) return false;
        Vec3dCore eye = mc.getEyePosition();
        Vec3dCore look = mc.getLookDirection();
        return yawGizmo.isCursorOverAnyBox(eye, look)
                || boxController.isCursorOverConstraint(eye, look, clickableConstraints(), () -> blockAhead(eye, look));
    }

    public boolean shouldSuppressRightClick() {
        if (blockPlacing.isActive()) return true;
        if (isPlaybackRunning()) return false;
        if (isControlPanelOpen() || !settings.showPath) return false;
        if (yawGizmo.isEngaged()) return true;
        if (!mc.isReady()) return false;
        return yawGizmo.isCursorOverAnyBox(mc.getEyePosition(), mc.getLookDirection());
    }

    public boolean shouldSuppressAnyClick() {
        if (isPlaybackRunning()) return false;
        if (isControlPanelOpen() || !settings.showPath) return false;
        if (dragController.isDragging() || yawGizmo.isEngaged()) return true;
        if (!mc.isReady()) return false;
        Vec3dCore eye = mc.getEyePosition();
        Vec3dCore look = mc.getLookDirection();
        return yawGizmo.isCursorOverAnyBox(eye, look)
                || boxController.isCursorOverConstraint(eye, look, clickableConstraints(), () -> blockAhead(eye, look));
    }

    public YawGizmoController getYawGizmo() {
        return yawGizmo;
    }

    public OverlayManager getOverlayManager() {
        return overlayManager;
    }

    public boolean isEditingYaw() {
        return inputOverlay != null && inputOverlay.isEditingYaw();
    }

    public void navigateYaw(boolean forward) {
        if (inputOverlay != null) inputOverlay.navigateYaw(forward);
    }

    public BoxController getBoxController() {
        return boxController;
    }

    public de.legoshi.parkourcalc.core.sim.Checkpoint getCheckpoint(int index) {
        finishProgressiveSimulationNow();
        return getCheckpointSafe(index);
    }

    public Settings getSettings() {
        return settings;
    }

    public SelectionManager getSelection() {
        return selection;
    }

    public void setSaveStore(FileSystemSaveStore saveStore) {
        saveController.setSaveStore(saveStore);
    }

    public FileSystemSaveStore getSaveStore() {
        return saveController.getSaveStore();
    }

    public void setPlaybackBridge(PlaybackBridge bridge) {
        playbackBridge = bridge;
        playback.setBridge(bridge);
        if (practiceMacro != null) practiceMacro.setBridge(bridge);
    }

    public void setBlockPatcher(de.legoshi.parkourcalc.core.ports.BlockPatcher patcher) {
        blockOverrideWorld.setPatcher(patcher);
    }

    public WorldMarks getWorldMarks() {
        return worldMarks;
    }

    public PlaybackController getPlayback() {
        return playback;
    }

    public boolean isPlaybackRunning() {
        return playback.isRunning();
    }

    public void tickPlayback() {
        playback.tick();
        if (constraintSource != null) constraintSource.onClientTick();
        if (angleSolverTable != null) angleSolverTable.onClientTick();
        blockOverrideWorld.tick();
        if (!blockCheckPending.isEmpty() && mc.isReady() && blockCheckPending.anyLoaded(blockReach)) checkBlockOverrides();
        if (practiceMacro != null && !playback.isRunning()) practiceMacro.tick();
        if (turnProfile != null) turnProfile.tick();
        if (routeSearch != null && (settings.viewAngleSolver || settings.viewRoute)) routeSearch.windowShown(solverEngine.isSolving());
    }

    public String hudBadgeLabel() {
        if (playback.isRunning()) return de.legoshi.parkourcalc.core.ui.theme.MacroBadgeStyle.LABEL;
        return practiceMacro == null ? null : practiceMacro.label();
    }

    public float hudBadgeAlpha() {
        return playback.isRunning() ? playback.teleportNoticeAlpha() : 0f;
    }

    public void postTickPlayback() {
        playback.postTick();
    }

    public void renderPlayback() {
        playback.renderFrame();
    }

    public void extendPathAndSolveToBlock(double targetX, double targetY, double targetZ) {
        if (!routeLetsStart()) return;
        finishProgressiveSimulationNow();
        List<InputRow> rows = this.inputData.getRows();
        int originalSize = rows.size();

        boolean wasAbove = false;
        double startY = runner.getStartPosition().y;
        if (originalSize > 0) {
            TickState lastState = this.boxController.getState(originalSize - 1);
            if (lastState != null) {
                startY = lastState.position.y;
            }
        }
        if (startY > targetY) {
            wasAbove = true;
        }

        // 1. Probe-Airtime-Ticks mit W + Sprint anhängen
        int maxSimTicks = 100;
        for (int i = 0; i < maxSimTicks; i++) {
            InputRow newRow = new InputRow();
            newRow.setKeyActive(InputRow.Key.W, true);
            newRow.setKeyActive(InputRow.Key.SPRINT, true);
            rows.add(newRow);
        }

        this.runSimulationSync(originalSize);

        // 2. Exakten Lande-Tick finden
        int crossingIndex = -1;
        for (int i = originalSize; i < rows.size(); i++) {
            TickState state = this.boxController.getState(i);
            if (state == null) continue;

            if (state.position.y > targetY) {
                wasAbove = true;
            }

            if (wasAbove && state.position.y <= targetY && state.velocity.y <= 0) {
                crossingIndex = i;
                break;
            }
        }

        if (crossingIndex == -1) {
            while (rows.size() > originalSize) {
                rows.remove(rows.size() - 1);
            }
            this.runSimulationSync(-1);
            pushHudMessage("Target height not reached", HudMessageStyle.COLOR_WARN);
            return;
        }

        // 3. Überflüssige Ticks nach der Landung abschneiden
        while (rows.size() > crossingIndex + 1) {
            rows.remove(rows.size() - 1);
        }

        int jumpTick = crossingIndex;
        this.selection.clear();
        this.selection.handleClick(jumpTick);
        this.onConstraintKey(false, false);

        InputRow landingRow = rows.get(jumpTick);
        if (landingRow != null) {
            landingRow.setKeyActive(InputRow.Key.JUMP, true);
        }

        TickConstraints tc = this.angleSolverState.tickConstraints(jumpTick);
        if (tc != null && tc.getOverride() != null) {
            tc.getOverride().setSlipperiness(Slipperiness.DEFAULT);
        }

        this.runSimulationSync(jumpTick);
        this.angleSolverState.setLandingTick(jumpTick);
        saveController.markDirty();
        this.solveAngleSolver();
        pushHudMessage("Path extended to T" + (jumpTick + 1) + " · solving...", HudMessages.COLOR_DEFAULT);
    }
}


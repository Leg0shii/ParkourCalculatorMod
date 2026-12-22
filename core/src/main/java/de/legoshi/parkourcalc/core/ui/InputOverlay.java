package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.PlaybackController;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.perf.Perf;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverTable;
import de.legoshi.parkourcalc.core.ui.anglesolver.SolverWidgets;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.ui.theme.ChipFlow;
import de.legoshi.parkourcalc.core.ui.theme.Controls;
import de.legoshi.parkourcalc.core.ui.theme.Fonts;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import de.legoshi.parkourcalc.core.ui.util.TeleportCommand;
import de.legoshi.parkourcalc.core.RouteSearchController;
import de.legoshi.parkourcalc.core.ui.util.TooltipUtil;
import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImGuiInputTextCallbackData;
import imgui.ImGuiStyle;
import imgui.ImVec2;
import imgui.callback.ImGuiInputTextCallback;
import imgui.flag.*;
import imgui.type.ImInt;
import imgui.type.ImString;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class InputOverlay {

    private static final String ID_CONTEXT_MENU = "context_menu";
    private static final String ID_YAW_INPUT = "##yaw";

    private static final String COL_INDEX = "Tick";
    private static final String START_LABEL = "Start";
    private static final String COL_YAW = "Yaw";
    private static final String COL_PITCH = "Pit";
    private static final String COL_EFFECTS = "Effects";
    private static final String COL_HOTBAR = "Slot";
    private static final float INDEX_DIGIT_WIDTH = 32f;
    private static final float INDEX_DIGIT_SLACK = 6f;
    private static final float TABLE_MIN_HEIGHT = 80f;
    private static final String YAW_WIDTH_SAMPLE = " -1234.000000";
    private static final InputRow.Key[] MOVEMENT_KEYS = {
            InputRow.Key.W, InputRow.Key.A, InputRow.Key.S, InputRow.Key.D
    };
    private static final InputRow.Key[] MODIFIER_KEYS = {
            InputRow.Key.SPRINT, InputRow.Key.SNEAK, InputRow.Key.JUMP
    };
    private static final InputRow.Key[] MOUSE_KEYS = {
            InputRow.Key.LEFT_CLICK, InputRow.Key.RIGHT_CLICK, InputRow.Key.CLOSE_INVENTORY
    };

    private static final String ID_EFFECTS_POPUP = "effects_popup";
    private static final String ID_HOTBAR_SUFFIX = "##hotbar";
    private static final String ID_PITCH_INPUT = "##pitch";

    private static final String EFFECTS_TITLE = "Effects";
    private static final String EFFECTS_TICK = "tick %d";
    private static final String EFFECTS_EMPTY = "Add an effect";
    private static final String EFFECTS_LABEL = "Effect";
    private static final String EFFECTS_TO_FOLLOWING = "Following";
    private static final String EFFECTS_TO_SELECTED = "Selected";
    private static final String EFFECTS_TO_ALL = "All";
    private static final String EFFECTS_ADD = "+ add";
    private static final String EFFECTS_COPY_LABEL = "Copy to";
    private static final String EFFECTS_CLEAR_LABEL = "Clear";
    private static final String EFFECTS_ADD_CHIP = "+";
    private static final float EFFECTS_COLUMN_WIDTH = 150;
    private static final float EFFECTS_CONTROL_WIDTH = 190;
    private static final float EFFECTS_LEVEL_WIDTH = 56;

    private static final String[] HOTBAR_LABELS = {
            "-", "1", "2", "3", "4", "5", "6", "7", "8", "9"
    };
    private static final float HOTBAR_CELL_WIDTH = 54;
    private static final float HOTBAR_COLUMN_WIDTH = 64;

    private static final String MENU_SET_TO_PLAYER = "Set to user position";
    private static final String MENU_TELEPORT_TO_TICK = "Teleport player to tick %d";
    private static final String MENU_COPY_TELEPORT = "Copy teleport command";
    private static final String COL_TELEPORT = "Teleport";
    private static final String TELEPORT_X_LABEL = "X";
    private static final String TELEPORT_Y_LABEL = "Y";
    private static final String TELEPORT_Z_LABEL = "Z";
    private static final String TELEPORT_ADD_LABEL = "+";
    private static final String TELEPORT_REMOVE_BTN = "Remove";
    private static final float TELEPORT_FIELD_WIDTH = 110;
    private static final float TELEPORT_COLUMN_WIDTH = 190;
    private static final String LABEL_ROWS = "Rows:";
    private static final String MENU_ADD_AT_END = "Add %d row(s) at end";
    private static final String MENU_ADD_ABOVE = "Add %d row(s) above";
    private static final String MENU_ADD_BELOW = "Add %d row(s) below";
    private static final String MENU_DELETE = "Delete %d row(s)";
    private static final String MENU_DELETE_SHORTCUT = "Del";
    private static final String MENU_DELETE_CONSTRAINTS = "Delete %d constraint(s)";
    private static final String MENU_DELETE_CONSTRAINTS_SHORTCUT = "X";

    private static final String MENU_DUPLICATE = "Duplicate selected";
    private static final String MENU_SAVE_AS_NEW_TAS = "Save selected as new TAS";
    private static final String MENU_ADD_END = "Add End row";
    private static final String MENU_SHORTEN = "Shorten selection";
    private static final String ROUTE_ADD_END_TIP = "Adds an End row after the last tick, to search a new route from where your TAS stops.";
    private static final String MENU_ROUTE_START = "Set Route Start to tick %d";
    private static final String MENU_ROUTE_END = "Set Route End to tick %d";
    private static final String MENU_ROUTE_SPAN = "Set Route Start and End to ticks %d and %d";
    private static final String SHORTEN_TIP = "Searches a path with fewer ticks from the first selected tick to where your path stands after the last one (the X or Z constraints of the row after the selection, else within 0.1 blocks of your landing), and replaces the selection with it once it holds on the real simulation. The rows after it move up; Ctrl+Z brings your path back.";
    private static final String ADD_END_TIP = "Adds an End row after the last tick. Put X or Z constraints on it, then press Route in the Angle Solver to search the ticks up to it.";

    private static final String MENU_SET_OBJECTIVE_TICK = "Set solver objective tick";
    private static final String MENU_RESET_OBJECTIVE_TICK = "Objective tick back to the goal tick";
    private static final String MENU_LOCK_YAW = "Lock yaw value";
    private static final String MENU_YAW_INCREASING = "Yaw may only increase on %d row(s) (dF >= 0)";
    private static final String MENU_YAW_DECREASING = "Yaw may only decrease on %d row(s) (dF <= 0)";
    private static final String MENU_YAW_CONSTANT = "Keep yaw constant on %d row(s) (dF = 0)";
    private static final String MENU_YAW_ANY = "Remove dF on %d row(s)";
    private static final String MENU_UNLOCK_YAW = "Unlock yaw value";

    private static final String MENU_LOCK_PITCH = "Lock pitch value";
    private static final String MENU_UNLOCK_PITCH = "Unlock pitch value";

    private static final String YAW_FORMAT_DISPLAY = "% 12.6f";
    private final StringBuilder angleFmtBuf = new StringBuilder(16);

    private String formatAngle6(float v) {
        if (Float.isNaN(v) || Float.isInfinite(v) || Math.abs(v) >= 1.0e7f) {
            return String.format(Locale.ROOT, YAW_FORMAT_DISPLAY, v);
        }
        boolean neg = Float.floatToRawIntBits(v) < 0;
        long scaled = Math.round(Math.abs((double) v) * 1_000_000.0);
        long whole = scaled / 1_000_000L;
        long frac = scaled - whole * 1_000_000L;
        StringBuilder sb = angleFmtBuf;
        sb.setLength(0);
        sb.append(neg ? '-' : ' ');
        sb.append(whole);
        sb.append('.');
        for (int div = 100_000; div >= 1; div /= 10) {
            sb.append((char) ('0' + (frac / div) % 10));
        }
        int pad = 12 - sb.length();
        if (pad > 0) {
            for (int p = 0; p < pad; p++) sb.insert(0, ' ');
        }
        return sb.toString();
    }

    private static final String DRAG_DROP_TYPE = "INPUT_ROW";

    private static final String PITCH_FORMAT_DISPLAY = "% 12.6f";

    private static final int SOLVER_COLUMN_COUNT = 2; // Constraints + State
    private static final float ROW_COUNT_INPUT_WIDTH = 240;

    private static final String WARN_MULTIPLAYER =
            "Multiplayer: simulator only sees blocks inside your render distance.";
    private static final String WARN_UNLOADED_CHUNKS =
            "Path ran through unloaded chunks. Go there and press %s to re-simulate.";

    private static final String EMPTY_HINT = "Right-click to add ticks";

    private final InputData data;
    private final Settings settings;
    private final IntConsumer onDataChangedAt;
    private final Runnable onSetPlayerPosition;
    private final PlaybackController playback;
    private final MinecraftAccess mc;
    private String mcVersion;
    private final TreeMap<Integer, Float> effectsRowH = new TreeMap<>();
    private int lastKnownRowCount = -1;
    private float lastKnownRowScale = -1f;
    private long lastEffectsModCount = -1L;
    private static final float MAX_SPACER_ROW_H = 32768f;
    private final ImInt effectCombo = new ImInt();
    private int effectPressRow = -1;
    private MovementEffect effectPressEffect;
    private int draggingEffectRow = -1;
    private MovementEffect draggingEffect;
    private int effectDropRow = -1;
    private float fxCellMinX;
    private float fxCellMaxX;
    private final BoxController boxController;
    private final Consumer<String> hudMessage;
    private BooleanSupplier unloadedChunkWarning = () -> false;

    private final SelectionManager selection;
    private final KeyDragSelect keyDragSelect = new KeyDragSelect();
    private final RowDragSelect rowDragSelect = new RowDragSelect();
    private final ImString yawInput = new ImString(32);
    private final ImString pitchInput = new ImString(32);
    private final ImString teleportXInput = new ImString(32);
    private final ImString teleportYInput = new ImString(32);
    private final ImString teleportZInput = new ImString(32);
    private final ImInt rowsToAdd = new ImInt(1);
    private final ImInt ampBuf = new ImInt();
    private final ImInt hotbarBuf = new ImInt();

    private final List<InputRow> clipboard = new ArrayList<>();
    private final List<TickConstraints> clipboardTicks = new ArrayList<>();
    private Runnable onSaveSelectionAsTas;
    private IntSupplier countSelectedConstraints;
    private Runnable deleteSelectedConstraints;

    private int draggingRowIndex = -1;
    private int draggingTeleportRow = -1;
    private int teleportDropRow = -1;
    private int teleportPressRow = -1;
    private float tpCellMinX;
    private float tpCellMaxX;
    private int editingYawRow = -1;
    private int pendingYawFocusRow = -1;
    private int collapseYawSelectionRow = -1;
    private int collapseYawFramesLeft;
    private int yawCallbackRow = -1;
    private int carryYawCursorPos;
    private int hoveredRow = -1;
    private float scrollViewMinY = Float.NEGATIVE_INFINITY;
    private float scrollViewMaxY = Float.POSITIVE_INFINITY;
    private int pendingLockToggleRow = -1;
    private Consumer<Collection<Integer>> yawUnlock;
    private int pitchCallbackRow = -1;
    private int pendingPitchLockToggleRow = -1;
    private int pendingSelectionScrollPath = -1;
    private int pendingSelectionScrollFrames;
    private float lastStartDrawerH;
    private float lastSolverDrawerH;

    private static final int CALLBACK_ALWAYS = ImGuiInputTextFlags.CallbackAlways;
    private static final int CALLBACK_CHAR_FILTER = ImGuiInputTextFlags.CallbackCharFilter;
    private static final int COLLAPSE_FRAMES = 4;
    private static final int SELECTION_SCROLL_SETTLE_FRAMES = 3;

    private static void discardEventChar(ImGuiInputTextCallbackData data) {
        data.setEventChar((char) 0);
    }

    private final ImGuiInputTextCallback yawSelectionCallback = new ImGuiInputTextCallback() {
        @Override
        public void accept(ImGuiInputTextCallbackData data) {
            if (data.getEventFlag() == CALLBACK_CHAR_FILTER) {
                char c = (char) data.getEventChar();
                if (c == 'f' || c == 'F') {
                    discardEventChar(data); // swallow it; F toggles the row lock instead of typing
                    if (yawCallbackRow >= 0) pendingLockToggleRow = yawCallbackRow;
                }
                return;
            }
            if (yawCallbackRow >= 0 && yawCallbackRow == collapseYawSelectionRow) {
                int pos = Math.min(carryYawCursorPos, data.getBuf().length());
                data.setCursorPos(pos);
                data.setSelectionStart(pos);
                data.setSelectionEnd(pos);
                if (--collapseYawFramesLeft <= 0) {
                    collapseYawSelectionRow = -1;
                }
            } else {
                carryYawCursorPos = data.getCursorPos();
            }
        }
    };

    private final ImGuiInputTextCallback pitchLockCallback = new ImGuiInputTextCallback() {
        @Override
        public void accept(ImGuiInputTextCallbackData data) {
            if (data.getEventFlag() == CALLBACK_CHAR_FILTER) {
                char c = (char) data.getEventChar();
                if (c == 'f' || c == 'F') {
                    discardEventChar(data);
                    if (pitchCallbackRow >= 0) pendingPitchLockToggleRow = pitchCallbackRow;
                }
            }
        }
    };

    private Supplier<Float> footerHeightProvider = () -> 0f;

    public void setFooterHeightProvider(Supplier<Float> provider) {
        this.footerHeightProvider = provider;
    }

    public InputOverlay(InputData data, Settings settings, SelectionManager selection, IntConsumer onDataChangedAt,
                        Runnable onSetPlayerPosition, PlaybackController playback,
                        MinecraftAccess mc, BoxController boxController, Consumer<String> hudMessage
    ) {
        this.data = data;
        this.settings = settings;
        this.selection = selection;
        this.onDataChangedAt = onDataChangedAt;
        this.onSetPlayerPosition = onSetPlayerPosition;
        this.playback = playback;
        this.mc = mc;
        this.boxController = boxController;
        this.hudMessage = hudMessage;
    }

    private AngleSolverTable angleSolver;
    private RouteSpanMenu routeSpan;

    public void setRouteSearch(RouteSearchController routeSearch, Runnable openSolver) {
        this.routeSearch = routeSearch;
        this.openSolverForRoute = openSolver;
    }

    public void addRouteEnd() {
        if (routeSearch == null || !routeSearch.canAddEnd()) return;
        openSolverForRoute.run();
        int end = routeSearch.addEnd();
        if (end < 0) return;
        selection.selectOnly(end + 1);
        selection.requestScrollIntoView();
    }

    public void setAngleSolver(AngleSolverTable angleSolver) {
        this.angleSolver = angleSolver;
    }

    private StartStateTable startState;

    public void setStartState(StartStateTable startState) {
        this.startState = startState;
    }

    public void setSaveSelectionAsTasHandler(Runnable handler) {
        this.onSaveSelectionAsTas = handler;
    }

    public void setConstraintDeleteHandlers(IntSupplier count, Runnable delete) {
        this.countSelectedConstraints = count;
        this.deleteSelectedConstraints = delete;
    }

    public static final class RowFlag {
        final String label;
        final String tooltip;
        final Predicate<InputRow> get;
        final Consumer<InputRow> toggle;
        final String altLabel;
        final Predicate<InputRow> alt;
        final Consumer<InputRow> altToggle;
        BooleanSupplier visible = () -> true;

        public RowFlag visibleWhen(BooleanSupplier visible) {
            this.visible = visible != null ? visible : () -> true;
            return this;
        }

        public RowFlag(String label, String tooltip, Predicate<InputRow> get, Consumer<InputRow> toggle) {
            this(label, tooltip, get, toggle, null, null, null);
        }

        public RowFlag(String label, String tooltip, Predicate<InputRow> get, Consumer<InputRow> toggle,
                       String altLabel, Predicate<InputRow> alt, Consumer<InputRow> altToggle) {
            this.label = label;
            this.tooltip = tooltip;
            this.get = get;
            this.toggle = toggle;
            this.altLabel = altLabel;
            this.alt = alt;
            this.altToggle = altToggle;
        }

        void set(InputRow row, boolean value) {
            if (get.test(row) != value) toggle.accept(row);
        }
    }

    private static final RowFlag[] NO_FLAGS = new RowFlag[0];
    private RowFlag[] rowFlags = NO_FLAGS;
    private BooleanSupplier rowFlagsVisible = () -> true;
    private BooleanSupplier shortcutsEnabled = () -> true;
    private boolean flagMenuHovered;

    public void setRowFlags(BooleanSupplier visible, RowFlag... flags) {
        this.rowFlagsVisible = visible;
        this.rowFlags = flags;
    }

    private RowFlag[] activeFlags() {
        if (!rowFlagsVisible.getAsBoolean()) return NO_FLAGS;
        int n = 0;
        for (RowFlag f : rowFlags) if (f.visible.getAsBoolean()) n++;
        if (n == rowFlags.length) return rowFlags;
        RowFlag[] out = new RowFlag[n];
        int i = 0;
        for (RowFlag f : rowFlags) if (f.visible.getAsBoolean()) out[i++] = f;
        return out;
    }

    public void setShortcutsEnabled(BooleanSupplier enabled) {
        this.shortcutsEnabled = enabled;
    }

    private void solverRowsInserted(int index, int count) {
        if (angleSolver != null) angleSolver.onRowsInserted(index, count, data.size());
    }

    private boolean isSolverActive() {
        return angleSolver != null && angleSolver.isActive();
    }

    private int clampedExpandedRow() {
        if (!isSolverActive()) return -1;
        int r = angleSolver.expandedRow();
        return (r >= 0 && r < data.size()) ? r : -1;
    }

    private void notifyChange(int dirtyTick) {
        onDataChangedAt.accept(dirtyTick);
    }

    private void notifyFullResim() {
        onDataChangedAt.accept(-1);
    }

    private float uiScale() {
        int idx = settings.scaleIndex;
        if (idx < 0 || idx >= Settings.PRESET_SCALES.length) idx = Settings.DEFAULT_SCALE_INDEX;
        return Settings.PRESET_SCALES[idx];
    }

    private float indexColumnDataWidth() {
        int maxRowNum = Math.max(1, data.size());
        float scale = uiScale();
        float textW = Math.max(ImGui.calcTextSize(String.valueOf(maxRowNum)).x, ImGui.calcTextSize(START_LABEL).x);
        float cellPadX = ImGui.getStyle().getCellPadding().x;
        float base = Math.max(INDEX_DIGIT_WIDTH * scale, textW + 2f * cellPadX + INDEX_DIGIT_SLACK * scale);
        if (isSolverActive()) base += angleSolver.gutterExtraWidth();
        return base;
    }

    private static float yawInputWidth() {
        float textW = ImGui.calcTextSize(YAW_WIDTH_SAMPLE).x;
        float framePadX = ImGui.getStyle().getFramePadding().x;
        return textW + 2f * framePadX;
    }

    private static float yawColumnWidth() {
        return yawInputWidth() + yawLockStripWidth() + ThemeManager.tableScrollbarSlack() + ImGui.getStyle().getFramePadding().x;
    }

    /** Reserved strip on the left of the yaw cell where the lock padlock is drawn, so it never overlaps the value. */
    private static float yawLockStripWidth() {
        return ImGui.getFrameHeight() * 0.8f;
    }

    private boolean isKeyColumnVisible(InputRow.Key key) {
        switch (key) {
            case W: return true;
            case A: return settings.showColA;
            case S: return settings.showColS;
            case D: return settings.showColD;
            case SPRINT: return settings.showColSprint;
            case SNEAK: return settings.showColSneak;
            case JUMP: return settings.showColJump;
            case LEFT_CLICK: return settings.showColLeftClick;
            case RIGHT_CLICK: return settings.showColRightClick;
            case CLOSE_INVENTORY: return settings.showColCloseInventory;
            default: return true;
        }
    }

    private boolean isYawColumnVisible() {
        return settings.showColYaw;
    }

    private boolean isPitchColumnVisible() {
        return settings.showColPitch;
    }

    private boolean isEffectsColumnVisible() {
        return settings.showColEffects;
    }

    private float effectsColumnWidth() {
        return ThemeManager.tableColumnWidth(COL_EFFECTS, EFFECTS_COLUMN_WIDTH * uiScale());
    }

    private boolean isHotbarColumnVisible() {
        return settings.showColHotbar;
    }

    private boolean isTeleportColumnVisible() {
        return settings.showColTeleport;
    }

    private int baseColumnCount() {
        int count = 1;
        for (InputRow.Key key : MOVEMENT_KEYS) if (isKeyColumnVisible(key)) count++;
        for (InputRow.Key key : MODIFIER_KEYS) if (isKeyColumnVisible(key)) count++;
        for (InputRow.Key key : MOUSE_KEYS) if (isKeyColumnVisible(key)) count++;
        count += activeFlags().length;
        if (isHotbarColumnVisible()) count++;
        if (isTeleportColumnVisible()) count++;
        if (isYawColumnVisible()) count++;
        if (isPitchColumnVisible()) count++;
        return count;
    }

    private int totalColumnCount(boolean solverActive) {
        return baseColumnCount()
                + (isEffectsColumnVisible() ? 1 : 0)
                + (solverActive ? SOLVER_COLUMN_COUNT : 0);
    }

    public float desiredPaneWidth() {
        boolean solver = isSolverActive();
        int columnCount = totalColumnCount(solver);

        ImGuiStyle style = ImGui.getStyle();
        float cellPadX = style.getCellPadding().x;
        float winPadX = style.getWindowPadding().x;
        float borderSlop = 2f;
        float scale = uiScale();

        float columnSum = ThemeManager.tableLeftmostColumnWidth(COL_INDEX, indexColumnDataWidth());
        if (isYawColumnVisible()) columnSum += ThemeManager.tableColumnWidth(COL_YAW, yawColumnWidth());
        if (isPitchColumnVisible()) columnSum += ThemeManager.tableColumnWidth(COL_PITCH, yawColumnWidth());
        for (InputRow.Key key : MOVEMENT_KEYS) {
            if (isKeyColumnVisible(key)) columnSum += ThemeManager.tableColumnWidth(headerLabel(key), 0f);
        }
        for (InputRow.Key key : MODIFIER_KEYS) {
            if (isKeyColumnVisible(key)) columnSum += ThemeManager.tableColumnWidth(headerLabel(key), 0f);
        }
        for (InputRow.Key key : MOUSE_KEYS) {
            if (isKeyColumnVisible(key)) columnSum += ThemeManager.tableColumnWidth(headerLabel(key), 0f);
        }
        for (RowFlag f : activeFlags()) columnSum += ThemeManager.tableColumnWidth(f.label, 0f);
        if (isHotbarColumnVisible()) columnSum += ThemeManager.tableColumnWidth(COL_HOTBAR, HOTBAR_COLUMN_WIDTH * scale);
        if (isTeleportColumnVisible()) columnSum += ThemeManager.tableColumnWidth(COL_TELEPORT, TELEPORT_COLUMN_WIDTH * scale);
        if (isEffectsColumnVisible()) columnSum += effectsColumnWidth();
        if (solver) {
            columnSum += angleSolver.minConstraintsColumnWidth() + angleSolver.minStateColumnWidth();
        }

        float contentW = columnSum + 2f * cellPadX * columnCount + borderSlop;
        return contentW + 2f * winPadX;
    }

    public float minUsablePaneWidth() {
        int columnCount = 1;

        ImGuiStyle style = ImGui.getStyle();
        float cellPadX = style.getCellPadding().x;
        float winPadX = style.getWindowPadding().x;
        float borderSlop = 2f;

        float columnSum = ThemeManager.tableLeftmostColumnWidth(COL_INDEX, indexColumnDataWidth());
        for (InputRow.Key key : MOVEMENT_KEYS) {
            if (!isKeyColumnVisible(key)) continue;
            columnSum += ThemeManager.tableColumnWidth(headerLabel(key), 0f);
            columnCount++;
        }

        float contentW = columnSum + 2f * cellPadX * columnCount + borderSlop;
        return contentW + 2f * winPadX;
    }

    public void renderBody() {
        long t0 = Perf.now();
        try {
            renderBodyInternal();
        } finally {
            Perf.stop("InputOverlay.renderBody", t0);
        }
    }

    private void renderBodyInternal() {
        renderMultiplayerWarning();

        boolean solverActive = isSolverActive();
        int columnCount = totalColumnCount(solverActive);

        int drawerRow = clampedExpandedRow();
        float footerH = footerHeightProvider.get();

        float avail = Math.max(TABLE_MIN_HEIGHT, ImGui.getContentRegionAvail().y - footerH);
        renderInlineSolverBody(solverActive, drawerRow, columnCount, avail);

        renderContextMenu();
        handleKeyboardShortcuts();

        keyDragSelect.update();
        int dragChangeStart = keyDragSelect.applyIfReleased(data.getRows());
        if (dragChangeStart >= 0) {
            notifyChange(dragChangeStart);
        }
    }

    private void renderEmptyTableHint() {
        ImVec2 rectMin = ImGui.getItemRectMin();
        ImVec2 rectMax = ImGui.getItemRectMax();
        ImVec2 textSize = ImGui.calcTextSize(EMPTY_HINT);
        float x = (rectMin.x + rectMax.x - textSize.x) * 0.5f;
        float y = (rectMin.y + rectMax.y - textSize.y) * 0.5f;
        ImGui.getWindowDrawList().addText(x, y, ThemeManager.textDimColor(), EMPTY_HINT);
    }

    // One scrolling child so expand/collapse keeps its scroll; an expanded tick splits the rows into two
    // segments around the inline drawer (else one culled segment).
    private void renderInlineSolverBody(boolean solverActive, int drawerRow, int columnCount, float avail) {
        // Sticky header: a header-only twin table above the scroll child. The child always shows
        // its scrollbar so the twin's width (content minus scrollbar) matches the rows exactly.
        float headerTop = ImGui.getCursorPosY();
        float headerW = ImGui.getContentRegionAvail().x - ImGui.getStyle().getScrollbarSize();
        if (ThemeManager.beginStandardTableWithFlags("##tas-header", columnCount, ThemeManager.standardTableFlagsNoScroll(), headerW, 0f)) {
            setupColumns(solverActive, true, false);
            ThemeManager.endStandardTable();
        }
        ImGui.setCursorPosY(ImGui.getCursorPosY() - ImGui.getStyle().getItemSpacing().y); // rows sit flush under the header
        float bodyH = Math.max(TABLE_MIN_HEIGHT, avail - (ImGui.getCursorPosY() - headerTop));
        ImGui.beginChild("##solver_inline", 0f, bodyH, false, ImGuiWindowFlags.AlwaysVerticalScrollbar);
        ImVec2 clipMin = ImGui.getWindowPos();
        ImVec2 clipSize = ImGui.getWindowSize();

        keyDragSelect.clearRowBounds();
        rowDragSelect.clearRowBounds();
        hoveredRow = -1;
        flagMenuHovered = false;
        teleportDropRow = -1;
        effectDropRow = -1;
        int total = data.getRows().size();
        float scale = ThemeManager.uiScale();
        if (total != lastKnownRowCount || scale != lastKnownRowScale) {
            effectsRowH.clear();
            if (angleSolver != null) angleSolver.clearRowHeights();
            lastKnownRowCount = total;
            lastKnownRowScale = scale;
            lastEffectsModCount = data.getModCount();
        } else if (!effectsRowH.isEmpty() && data.getModCount() != lastEffectsModCount) {
            effectsRowH.entrySet().removeIf(e -> e.getKey() >= total || !data.get(e.getKey()).hasEffects());
            lastEffectsModCount = data.getModCount();
        }
        pruneEffectRowHeights();
        if (solverActive) angleSolver.beginRows(clipMin.x, clipMin.y, clipMin.x + clipSize.x, clipMin.y + clipSize.y);

        handleAutoScroll();

        float viewTop = clipMin.y;
        float viewBot = clipMin.y + clipSize.y;
        scrollViewMinY = viewTop;
        scrollViewMaxY = viewBot;

        // One state across the segments so a drag can start in one and drop in the other (gh-119).
        DragDropState dragDrop = new DragDropState();
        float spacingY = ImGui.getStyle().getItemSpacing().y;
        boolean startOpen = startState != null && startState.isExpanded() && hasStartRow();
        boolean tickHead = !startOpen;

        if (startOpen) {
            renderInlineSegment("##tas-seg-start", columnCount, solverActive, true, 0, 0, viewTop, viewBot, dragDrop);
            ImGui.setCursorPosY(ImGui.getCursorPosY() - spacingY);
            float startDrawerTop = ImGui.getCursorScreenPos().y;
            startState.renderDrawer(ImGui.getContentRegionAvail().x);
            float startDrawerBottom = ImGui.getCursorScreenPos().y - spacingY;
            lastStartDrawerH = startDrawerBottom - startDrawerTop;
            drawDrawerDecorations(startState.drawerDrawList(), clipMin, clipSize,
                    startGMinX, startGMinY, startGMaxX, startDrawerTop, startDrawerBottom);
            ImGui.setCursorPosY(ImGui.getCursorPosY() - spacingY);
        }

        if (drawerRow < 0) {
            renderInlineSegment("##tas-seg-a", columnCount, solverActive, tickHead, 0, total, viewTop, viewBot, dragDrop);
        } else {
            renderInlineSegment("##tas-seg-a", columnCount, solverActive, tickHead, 0, drawerRow + 1, viewTop, viewBot, dragDrop);
            // The expanded tick is the last row in segment A, so the gutter rect it carried out still bounds it.
            float unionTop = angleSolver.gutterMinY();
            float unionLeft = angleSolver.gutterMinX();
            float unionRight = angleSolver.gutterMaxX();
            ImGui.setCursorPosY(ImGui.getCursorPosY() - spacingY); // butt the drawer flush under the expanded tick
            float drawerTop = ImGui.getCursorScreenPos().y;
            angleSolver.renderDrawer(drawerRow, ImGui.getContentRegionAvail().x);
            float unionBottom = ImGui.getCursorScreenPos().y - spacingY;
            lastSolverDrawerH = unionBottom - drawerTop;
            if (drawerRow + 1 < total) {
                ImGui.setCursorPosY(ImGui.getCursorPosY() - spacingY);
                renderInlineSegment("##tas-seg-b", columnCount, solverActive, false, drawerRow + 1, total, viewTop, viewBot, dragDrop);
            }
            drawDrawerDecorations(angleSolver.drawerDrawList(), clipMin, clipSize,
                    unionLeft, unionTop, unionRight, drawerTop, unionBottom);
        }

        if (data.getRows().isEmpty() && !hasStartRow()) {
            renderEmptyTableHint();
        }
        renderDropIndicator(ImGui.getWindowDrawList(), dragDrop);
        applyDragDrop(dragDrop);
        rowDragSelect.update(selection, viewTop, viewBot, ThemeManager.tableRowHeight());
        applyTeleportDrag();
        applyEffectDrag();
        if (solverActive) angleSolver.endRows();
        ImGui.endChild();
    }

    // Thin accent rail down the left edge plus top/bottom drop shadow, tying a row and its inline
    // drawer into one block. Drawn on the drawer child's own draw list (above the table content, below
    // every other window/popup) and clipped to the scroll region.
    private void drawDrawerDecorations(ImDrawList dl, ImVec2 clipMin, ImVec2 clipSize,
                                       float unionLeft, float unionTop, float unionRight, float drawerTop, float unionBottom) {
        if (dl == null) return;
        float s = ThemeManager.uiScale();
        dl.pushClipRect(clipMin.x, clipMin.y, clipMin.x + clipSize.x, clipMin.y + clipSize.y, false);
        float shadowH = 10f * s;
        dl.addRectFilled(unionLeft, drawerTop, unionRight, drawerTop + 1f * s, ThemeManager.shadowColor(0.85f));
        dl.addRectFilledMultiColor(unionLeft, drawerTop, unionRight, drawerTop + shadowH,
                color(ThemeManager.shadowColor(0.55f)), color(ThemeManager.shadowColor(0.55f)),
                color(ThemeManager.shadowColor(0f)), color(ThemeManager.shadowColor(0f))
        );
        dl.addRectFilled(unionLeft, unionBottom - 1f * s, unionRight, unionBottom, ThemeManager.shadowColor(0.85f));
        dl.addRectFilledMultiColor(unionLeft, unionBottom - shadowH, unionRight, unionBottom,
                color(ThemeManager.shadowColor(0f)), color(ThemeManager.shadowColor(0f)),
                color(ThemeManager.shadowColor(0.55f)), color(ThemeManager.shadowColor(0.55f))
        );
        dl.addRectFilled(unionLeft, unionTop, unionLeft + ThemeManager.XS * s, unionBottom, ThemeManager.accentColor());
        dl.popClipRect();
    }

    private void renderInlineSegment(String id, int columnCount, boolean solverActive, boolean head, int from, int to, float viewTop, float viewBot, DragDropState dragDrop) {
        int flags = ThemeManager.standardTableFlagsNoScroll();
        if (!ThemeManager.beginStandardTableWithFlags(id, columnCount, flags, 0f, 0f)) return;
        setupColumns(solverActive, false, false); // headers live in the sticky twin table above the scroll child
        if (head && hasStartRow()) renderStartRowCells(true);
        int clampedTo = Math.min(to, data.getRows().size());
        renderSolverRowsCulled(from, clampedTo, viewTop, viewBot, dragDrop, solverActive);
        ThemeManager.endStandardTable();
    }

    // addRectFilledMultiColor takes unsigned-32 colors as long; mask off sign extension.
    private static long color(int u32) {
        return u32 & 0xFFFFFFFFL;
    }

    private void renderMultiplayerWarning() {
        if (mc == null || !mc.isReady() || mc.isSinglePlayer()) return;
        ThemeManager.pushTextColor(ThemeManager.warningColor());
        ImGui.textWrapped(WARN_MULTIPLAYER);
        if (unloadedChunkWarning.getAsBoolean()) {
            String key = mc.getRerunSimulationKeyName();
            ImGui.textWrapped(String.format(WARN_UNLOADED_CHUNKS, key == null ? "the Rerun simulation key" : key));
        }
        ThemeManager.popTextColor();
    }

    public void setMcVersion(String mcVersion) {
        this.mcVersion = mcVersion;
    }

    public void setUnloadedChunkWarning(BooleanSupplier warning) {
        this.unloadedChunkWarning = warning;
    }

    private void setupColumns(boolean solverActive, boolean renderHeaders, boolean scrollFreeze) {
        float scale = uiScale();
        ImGui.tableSetupColumn(COL_INDEX,
                ImGuiTableColumnFlags.WidthFixed | ImGuiTableColumnFlags.NoResize,
                ThemeManager.tableLeftmostColumnWidth(COL_INDEX, indexColumnDataWidth())
        );
        setupKeyColumns(MOVEMENT_KEYS);
        setupKeyColumns(MODIFIER_KEYS);
        setupKeyColumns(MOUSE_KEYS);
        for (RowFlag f : activeFlags()) {
            ImGui.tableSetupColumn(f.label, ImGuiTableColumnFlags.WidthFixed, ThemeManager.tableNumericColumnWidth(f.label, 0f));
        }
        if (isHotbarColumnVisible()) {
            ImGui.tableSetupColumn(COL_HOTBAR, ImGuiTableColumnFlags.WidthFixed, ThemeManager.tableColumnWidth(COL_HOTBAR, HOTBAR_COLUMN_WIDTH * scale));
        }
        if (isYawColumnVisible()) {
            ImGui.tableSetupColumn(COL_YAW, ImGuiTableColumnFlags.WidthFixed, ThemeManager.tableColumnWidth(COL_YAW, yawColumnWidth()));
        }
        if (isPitchColumnVisible()) {
            ImGui.tableSetupColumn(COL_PITCH, ImGuiTableColumnFlags.WidthFixed, ThemeManager.tableColumnWidth(COL_PITCH, yawColumnWidth()));
        }
        if (isEffectsColumnVisible()) {
            ImGui.tableSetupColumn(COL_EFFECTS, ImGuiTableColumnFlags.WidthFixed, effectsColumnWidth());
        }
        if (solverActive) {
            ImGui.tableSetupColumn(angleSolver.constraintsColumnHeaderLabel(), ImGuiTableColumnFlags.WidthStretch, 1.0f);
            ImGui.tableSetupColumn(angleSolver.stateColumnHeaderLabel(), ImGuiTableColumnFlags.WidthStretch, 0.8f);
        }
        if (isTeleportColumnVisible()) {
            ImGui.tableSetupColumn(COL_TELEPORT, ImGuiTableColumnFlags.WidthStretch, 1.0f);
        }
        if (scrollFreeze) ImGui.tableSetupScrollFreeze(1, 1);
        if (renderHeaders) renderColumnHeadersWithTooltips(solverActive);
    }

    private void renderColumnHeadersWithTooltips(boolean solverActive) {
        ThemeManager.tableHeaderRow();
        ThemeManager.paintTableHeader();
        int col = 0;
        ImGui.tableSetColumnIndex(col++);
        ThemeManager.tableLeftmostCellPad();
        ThemeManager.tableHeaderCentered(COL_INDEX);
        TooltipUtil.onHover(headerColTooltip(COL_INDEX));
        col = renderKeyColumnHeaders(MOVEMENT_KEYS, col);
        col = renderKeyColumnHeaders(MODIFIER_KEYS, col);
        col = renderKeyColumnHeaders(MOUSE_KEYS, col);
        for (RowFlag f : activeFlags()) {
            ImGui.tableSetColumnIndex(col++);
            ThemeManager.tableHeaderCentered(f.label);
            TooltipUtil.onHover(f.tooltip);
        }
        if (isHotbarColumnVisible()) {
            ImGui.tableSetColumnIndex(col++);
            ThemeManager.tableHeaderCentered(COL_HOTBAR);
            TooltipUtil.onHover(headerColTooltip(COL_HOTBAR));
        }
        if (isYawColumnVisible()) {
            ImGui.tableSetColumnIndex(col++);
            ThemeManager.tableHeaderCentered(COL_YAW);
            TooltipUtil.onHover(headerColTooltip(COL_YAW));
        }
        if (isPitchColumnVisible()) {
            ImGui.tableSetColumnIndex(col++);
            ThemeManager.tableHeaderCentered(COL_PITCH);
            TooltipUtil.onHover(headerColTooltip(COL_PITCH));
        }
        if (isEffectsColumnVisible()) {
            ImGui.tableSetColumnIndex(col++);
            ThemeManager.tableHeaderCentered(COL_EFFECTS);
            TooltipUtil.onHover(headerColTooltip(COL_EFFECTS));
        }
        if (solverActive) {
            ImGui.tableSetColumnIndex(col++);
            ThemeManager.tableHeaderCentered(angleSolver.constraintsColumnHeaderLabel());
            ImGui.tableSetColumnIndex(col++);
            ThemeManager.tableHeaderCentered(angleSolver.stateColumnHeaderLabel());
        }
        if (isTeleportColumnVisible()) {
            ImGui.tableSetColumnIndex(col++);
            ThemeManager.tableHeaderCentered(COL_TELEPORT);
            TooltipUtil.onHover(headerColTooltip(COL_TELEPORT));
        }
        ThemeManager.tableRightmostCellTrailingPad();
    }

    private void setupKeyColumns(InputRow.Key[] keys) {
        for (InputRow.Key key : keys) {
            if (!isKeyColumnVisible(key)) continue;
            String label = headerLabel(key);
            ImGui.tableSetupColumn(label, ImGuiTableColumnFlags.WidthFixed, ThemeManager.tableNumericColumnWidth(label, 0f));
        }
    }

    private int renderKeyColumnHeaders(InputRow.Key[] keys, int col) {
        for (InputRow.Key key : keys) {
            if (!isKeyColumnVisible(key)) continue;
            ImGui.tableSetColumnIndex(col++);
            ThemeManager.tableHeaderCentered(headerLabel(key));
            TooltipUtil.onHover(headerTooltip(key));
        }
        return col;
    }

    private static String headerColTooltip(String col) {
        switch (col) {
            case COL_INDEX: return "Tick number (1-based). Each row is one game tick.";
            case COL_YAW: return "Yaw in degrees (-180 to 180). Empty = inherit previous tick's yaw.";
            case COL_PITCH: return "Pitch turn per tick; press F to lock a cell to an absolute pitch (-90 up to 90 down). Empty = inherit previous tick's pitch.";
            case COL_EFFECTS: return "Movement effects active on this tick. Click a cell to edit it; only the effects this Minecraft version has are listed.";
            case COL_HOTBAR: return "Held hotbar slot (1-9) to switch to during playback. Empty = keep the previous slot.";
            case COL_TELEPORT: return "Teleport the player to X/Y/Z at the start of this tick, before its inputs. Applies to both the simulation and the replay.";
            default: return col;
        }
    }

    private static String headerLabel(InputRow.Key key) {
        switch (key) {
            case SPRINT: return "Spr";
            case SNEAK: return "Snk";
            case JUMP: return "Spc";
            case LEFT_CLICK: return "LMB";
            case RIGHT_CLICK: return "RMB";
            case CLOSE_INVENTORY: return "Inv";
            default: return key.name();
        }
    }

    private static String headerTooltip(InputRow.Key key) {
        switch (key) {
            case W: return "Forward (W)";
            case A: return "Strafe left (A)";
            case S: return "Backward (S)";
            case D: return "Strafe right (D)";
            case SPRINT: return "Sprint hold (Ctrl)";
            case SNEAK: return "Sneak hold (Shift)";
            case JUMP: return "Jump (Space)";
            case LEFT_CLICK: return "Left click / attack (hold)";
            case RIGHT_CLICK: return "Right click / use (hold)";
            case CLOSE_INVENTORY: return "Close the open inventory / container screen on this tick (playback only)";
            default: return key.name();
        }
    }

    private static void emitSpacer(double height) {
        double rem = height;
        while (rem > 0.0) {
            float chunk = rem > MAX_SPACER_ROW_H ? MAX_SPACER_ROW_H : (float) rem;
            ImGui.tableNextRow(0, chunk);
            rem -= chunk;
        }
    }

    private TreeSet<Integer> collectTallRows(int from, int to, boolean hasFx, boolean hasSolver) {
        TreeSet<Integer> tall = new TreeSet<>();
        if (hasFx) {
            tall.addAll(effectsRowH.subMap(from, true, to, false).keySet());
        }
        if (hasSolver) {
            tall.addAll(angleSolver.tallRows().subMap(from, true, to, false).keySet());
        }
        return tall;
    }

    private void renderSolverRowsCulled(int from, int to, float viewTop, float viewBot, DragDropState dragDrop, boolean solverActive) {
        if (from >= to) return;
        final List<InputRow> rows = data.getRows();
        final float baseRowH = ThemeManager.tableRowHeight();
        boolean hasFx = isEffectsColumnVisible() && !effectsRowH.isEmpty();
        boolean hasSolver = solverActive && angleSolver.hasTallRows();

        double y = ImGui.getCursorScreenPos().y;
        int i = from;
        double lead = 0.0;

        if (!hasFx && !hasSolver) {
            if (viewTop > y) {
                int skip = (int) Math.floor((viewTop - y) / baseRowH);
                if (skip > to - from) skip = to - from;
                if (skip > 0) {
                    lead = skip * (double) baseRowH;
                    y += lead;
                    i = from + skip;
                }
            }
            if (lead > 0.0) emitSpacer(lead);
            while (i < to && y <= viewBot) {
                renderRow(i, rows.get(i), dragDrop, solverActive);
                y += baseRowH;
                i++;
            }
            double trail = (to - i) * (double) baseRowH;
            if (trail > 0.0) emitSpacer(trail);
            return;
        }

        TreeSet<Integer> tall = collectTallRows(from, to, hasFx, hasSolver);
        for (int t : tall) {
            if (t > i) {
                double spanH = (t - i) * (double) baseRowH;
                if (y + spanH <= viewTop) {
                    lead += spanH;
                    y += spanH;
                    i = t;
                } else {
                    if (viewTop > y) {
                        int skip = (int) Math.floor((viewTop - y) / baseRowH);
                        if (skip > t - i) skip = t - i;
                        if (skip > 0) {
                            double skipH = skip * (double) baseRowH;
                            lead += skipH;
                            y += skipH;
                            i += skip;
                        }
                    }
                    break;
                }
            }
            float h = rowHeight(t, baseRowH, solverActive);
            if (y + h <= viewTop) {
                lead += h;
                y += h;
                i = t + 1;
            } else {
                break;
            }
        }
        if (i < to && y < viewTop && (tall.isEmpty() || i > tall.last())) {
            int skip = (int) Math.floor((viewTop - y) / baseRowH);
            if (skip > to - i) skip = to - i;
            if (skip > 0) {
                double skipH = skip * (double) baseRowH;
                lead += skipH;
                y += skipH;
                i += skip;
            }
        }
        if (lead > 0.0) emitSpacer(lead);

        while (i < to && y <= viewBot) {
            renderRow(i, rows.get(i), dragDrop, solverActive);
            y += rowHeight(i, baseRowH, solverActive);
            i++;
        }

        if (i < to) {
            double trail = (to - i) * (double) baseRowH;
            for (int t : tall.tailSet(i, true)) {
                float h = rowHeight(t, baseRowH, solverActive);
                if (h > baseRowH) trail += (h - baseRowH);
            }
            if (trail > 0.0) emitSpacer(trail);
        }
    }

    private void handleAutoScroll() {
        if (selection.consumeScrollRequest() && !selection.isEmpty()) {
            pendingSelectionScrollPath = selection.getSelected().iterator().next();
            pendingSelectionScrollFrames = SELECTION_SCROLL_SETTLE_FRAMES;
        }
        if (pendingSelectionScrollFrames > 0) {
            if (applyPendingSelectionScroll()) {
                pendingSelectionScrollFrames--;
            } else {
                pendingSelectionScrollFrames = 0;
                pendingSelectionScrollPath = -1;
            }
        }
        scrollPendingYawFocusIntoView();
        scrollPlaybackTickIntoView();
    }

    private boolean applyPendingSelectionScroll() {
        int path = pendingSelectionScrollPath;
        if (path < 0) return false;
        if (path > 0 && path - 1 >= data.size()) return false;
        float top = path == 0 ? 0f : rowTopY(path - 1);
        float h = path == 0 ? ThemeManager.tableRowHeight() : rowHeightAt(path - 1);
        float viewportH = ImGui.getWindowHeight();
        ImGui.setScrollY(Math.max(0f, top - (viewportH - h) * 0.5f));
        return true;
    }

    private float rowTopY(int rowIndex) {
        float baseRowH = ThemeManager.tableRowHeight();
        double y = 0.0;
        if (hasStartRow()) {
            y += baseRowH;
            if (startState != null && startState.isExpanded()) y += lastStartDrawerH;
        }
        boolean solverActive = isSolverActive();
        y += rowIndex * (double) baseRowH;
        boolean hasFx = isEffectsColumnVisible() && !effectsRowH.isEmpty();
        boolean hasSolver = solverActive && angleSolver.hasTallRows();
        if (hasFx || hasSolver) {
            for (int t : collectTallRows(0, rowIndex, hasFx, hasSolver)) {
                float h = rowHeight(t, baseRowH, solverActive);
                if (h > baseRowH) y += (h - baseRowH);
            }
        }
        int drawerRow = clampedExpandedRow();
        if (drawerRow >= 0 && drawerRow < rowIndex) y += lastSolverDrawerH;
        return (float) y;
    }

    private float rowHeightAt(int rowIndex) {
        return rowHeight(rowIndex, ThemeManager.tableRowHeight(), isSolverActive());
    }

    private float rowHeight(int rowIndex, float baseRowH, boolean solverActive) {
        float h = solverActive ? angleSolver.rowHeight(rowIndex, baseRowH) : baseRowH;
        if (!isEffectsColumnVisible() || effectsRowH.isEmpty()) return h;
        Float fx = effectsRowH.get(rowIndex);
        return fx == null ? h : Math.max(h, fx);
    }

    private void pruneEffectRowHeights() {
        if (!effectsRowH.isEmpty() && effectsRowH.lastKey() >= data.size()) {
            effectsRowH.tailMap(data.size(), true).clear();
        }
    }

    private boolean hasStartRow() {
        return boxController != null && boxController.getState(0) != null;
    }

    private float startGMinX;
    private float startGMinY;
    private float startGMaxX;

    private void renderStartRowCells(boolean withChevron) {
        int columnCount = totalColumnCount(isSolverActive());
        float s = uiScale();
        float rowH = ThemeManager.tableRowHeight();
        ImGui.tableNextRow(0, rowH);
        boolean expanded = withChevron && startState != null && startState.isExpanded();
        if (expanded) {
            ThemeManager.paintExpandedDrawerRowBg();
        } else {
            ThemeManager.paintTableRowBg(0);
        }
        if (selection.isSelected(0)) {
            ThemeManager.paintTableRowTint(ThemeManager.rgbaTintColor(settings.tickSelectedHighlight));
        } else if (settings.highlightOnGroundRows && isOnGroundAtTick(0)) {
            ThemeManager.paintTableRowTint(ThemeManager.rgbaTintColor(settings.tickGroundHighlight));
        }
        ImGui.tableNextColumn();
        ThemeManager.tableLeftmostCellPad();
        ImVec2 origin = ImGui.getCursorScreenPos();
        float itemSpacingY = ImGui.getStyle().getItemSpacing().y;
        float gutterItemH = rowH - itemSpacingY;
        int flags = ImGuiSelectableFlags.SpanAllColumns | ImGuiSelectableFlags.AllowItemOverlap;
        if (ThemeManager.rightAlignedSelectable("startrowsel", "", selection.isSelected(0), flags, 0f, gutterItemH)) {
            selection.handleClick(0);
        }
        ImVec2 selMin = ImGui.getItemRectMin();
        ImVec2 selMax = ImGui.getItemRectMax();
        float cellPadY = ImGui.getStyle().getCellPadding().y;
        float centerH = rowH - 2f * cellPadY;
        startGMinX = selMin.x;
        startGMinY = selMin.y - cellPadY;
        startGMaxX = selMax.x;
        ImDrawList dl = ImGui.getWindowDrawList();
        float labelX = origin.x;
        float cy = origin.y + centerH * 0.5f;
        if (withChevron) {
            float chevW = 12f * s;
            ImGui.setCursorScreenPos(origin.x, origin.y);
            boolean chevClicked = ImGui.invisibleButton("startchev", chevW, gutterItemH);
            boolean open = startState != null && startState.isExpanded();
            int chevCol = open ? ThemeManager.accentColor() : ThemeManager.textDimColor();
            if (open) {
                SolverWidgets.triangleDown(dl, origin.x + chevW * 0.5f, cy, 3.3f * s, chevCol);
            } else {
                SolverWidgets.triangleRight(dl, origin.x + chevW * 0.5f, cy, 3.3f * s, chevCol);
            }
            if (chevClicked && startState != null) {
                startState.toggleExpanded();
            }
            labelX = origin.x + chevW;
        }
        float ty = origin.y + (centerH - ImGui.getFontSize()) * 0.5f;
        dl.addText(labelX + 4f * s, ty, ThemeManager.textMutedColor(), START_LABEL);
        for (int c = 1; c < columnCount; c++) {
            ImGui.tableNextColumn();
        }
        ThemeManager.tableRightmostCellTrailingPad();
    }

    private void renderRow(int index, InputRow row, DragDropState dragDrop, boolean solverActive) {
        ImGui.pushID(row.getId());
        float baseRowH = ThemeManager.tableRowHeight();
        // Wrapping constraint/state chips grow the row; size it to last frame's content so single-line
        // cells can be centered within the taller row instead of clinging to the top.
        float rowH = rowHeight(index, baseRowH, solverActive);
        float centerY = (rowH - baseRowH) * 0.5f;
        ImGui.tableNextRow(0, rowH);

        setRowBackground(index);

        ImGui.tableNextColumn();
        renderRowNumber(index, solverActive, rowH, dragDrop);

        float rMinX, rMinY, rMaxX, rMaxY;
        if (solverActive) {
            rMinX = angleSolver.gutterMinX(); rMinY = angleSolver.gutterMinY();
            rMaxX = angleSolver.gutterMaxX(); rMaxY = angleSolver.gutterMaxY();
        } else {
            ImVec2 rowMin = ImGui.getItemRectMin();
            ImVec2 rowMax = ImGui.getItemRectMax();
            rMinX = rowMin.x; rMinY = rowMin.y; rMaxX = rowMax.x; rMaxY = rowMax.y;
        }

        keyDragSelect.recordRowBounds(index, rMinY, rMaxY);
        rowDragSelect.recordRowBounds(index, rMinY, rMaxY);
        if (ImGui.isMouseHoveringRect(rMinX, rMinY, rMaxX, rMaxY)) {
            hoveredRow = index + 1;
        }

        renderKeyColumns(row, index, rowH);
        if (isHotbarColumnVisible()) renderHotbarColumn(row, index);
        if (isYawColumnVisible()) renderYawColumn(row, index, centerY);
        if (isPitchColumnVisible()) renderPitchColumn(row, index, centerY);
        if (isEffectsColumnVisible()) renderEffectsColumn(row, index, rowH);
        if (solverActive) {
            ImGui.tableNextColumn();
            angleSolver.renderConstraintsCell(index, rowH);
            ImGui.tableNextColumn();
            angleSolver.renderStateCell(index, rowH);
        }
        if (isTeleportColumnVisible()) renderTeleportColumn(row, index);
        ThemeManager.tableRightmostCellTrailingPad();

        if (solverActive) {
            angleSolver.drawStartLandingInset(index, rMinX, rMinY, rMaxX, rMaxY);
        }

        if (isTeleportColumnVisible() && row.isTeleportEnabled() && tpCellMinX > rMinX) {
            float tintMinY = Math.max(rMinY, scrollViewMinY);
            float tintMaxY = Math.min(rMaxY, scrollViewMaxY);
            if (tintMaxY > tintMinY) {
                ImDrawList dl = ImGui.getWindowDrawList();
                dl.pushClipRect(rMinX, tintMinY, tpCellMinX, tintMaxY, false);
                dl.addRectFilled(rMinX, rMinY, tpCellMinX, rMaxY, ThemeManager.bgTintColor(0.66f));
                dl.popClipRect();
            }
        }

        if (draggingEffectRow >= 0 && draggingEffectRow != index && isEffectsColumnVisible()) {
            float my = ImGui.getMousePos().y;
            if (my >= rMinY && my < rMaxY) {
                effectDropRow = index;
                ImGui.getWindowDrawList().addRect(fxCellMinX, rMinY, fxCellMaxX, rMaxY,
                        ThemeManager.effectColor(), ChipFlow.CHIP_ROUNDING * uiScale(), 0, 2f);
            }
        }

        if (draggingTeleportRow >= 0 && draggingTeleportRow != index && isTeleportColumnVisible()) {
            float my = ImGui.getMousePos().y;
            if (my >= rMinY && my < rMaxY) {
                teleportDropRow = index;
                ImGui.getWindowDrawList().addRect(tpCellMinX, rMinY, tpCellMaxX, rMaxY,
                        ThemeManager.teleportColor(), 3f * uiScale(), 0, 2f);
            }
        }

        ImGui.popID();
    }

    private void setRowBackground(int rowIndex) {
        if (isSolverActive() && angleSolver.isExpanded(rowIndex)) {
            ThemeManager.paintExpandedDrawerRowBg();
        } else {
            ThemeManager.paintTableRowBg(rowIndex);
        }
        int tint = 0;
        // A light selection fill, so it doesn't clash with chips drawn over solver rows.
        if (selection.isSelected(rowIndex + 1)) {
            tint = ThemeManager.rgbaTintColor(settings.tickSelectedHighlight);
        } else if (draggingRowIndex == rowIndex) {
            tint = ThemeManager.rgbaTintColor(settings.tickSelectedHighlight);
        } else if (playback != null && playback.currentTick() == rowIndex) {
            tint = ThemeManager.warningTintColor(0.25f);
        } else if (settings.highlightOnGroundRows && isOnGroundAtTick(rowIndex)) {
            tint = ThemeManager.rgbaTintColor(settings.tickGroundHighlight);
        }
        ThemeManager.paintTableRowTint(tint);
    }


    private boolean isOnGroundAtTick(int pathIndex) {
        if (boxController == null) return false;
        TickState s = boxController.getState(pathIndex);
        return s != null && s.onGround;
    }

    private void renderRowNumber(int rowIndex, boolean solverActive, float rowH, DragDropState dragDrop) {
        if (solverActive) {
            angleSolver.renderGutter(rowIndex, rowH, () -> rowSelectableItem(rowIndex,
                    angleSolver.gutterMinX(), angleSolver.gutterMinY(),
                    angleSolver.gutterMaxX(), angleSolver.gutterMaxY(), dragDrop));
            return;
        }
        ThemeManager.tableLeftmostCellPad();
        boolean isSelected = selection.isSelected(rowIndex + 1);
        int flags = ImGuiSelectableFlags.SpanAllColumns | ImGuiSelectableFlags.AllowItemOverlap;
        boolean clicked = ThemeManager.rightAlignedSelectable("row" + rowIndex, String.valueOf(rowIndex + 1), isSelected, flags);
        ImVec2 rowMin = ImGui.getItemRectMin();
        ImVec2 rowMax = ImGui.getItemRectMax();
        boolean clickConsumed = rowSelectableItem(rowIndex, rowMin.x, rowMin.y, rowMax.x, rowMax.y, dragDrop);
        if (clicked && !clickConsumed) {
            selection.handleClick(rowIndex + 1);
        }
    }

    private boolean rowSelectableItem(int index, float rowMinX, float rowMinY, float rowMaxX, float rowMaxY, DragDropState dragDrop) {
        if (ImGui.isItemActive() && ImGui.isMouseClicked(0)) {
            Set<Integer> keep = selection.isCtrlHeld() ? selection.getSelected() : Collections.<Integer>emptySet();
            rowDragSelect.press(index, selection.isSelected(index + 1), keep);
        }
        handleRowDragDrop(index, rowMinX, rowMinY, rowMaxX, rowMaxY, dragDrop);
        return rowDragSelect.isActive();
    }

    private void handleRowDragDrop(int index, float rowMinX, float rowMinY, float rowMaxX, float rowMaxY, DragDropState state) {
        if (selection.size() > 1) {
            return; // Don't allow drag when multiple rows selected
        }

        if (rowDragSelect.movesRow(index) && ImGui.beginDragDropSource(ImGuiDragDropFlags.SourceNoPreviewTooltip)) {
            draggingRowIndex = index;
            // The payload is never read back: imgui-java only weak-references the Java object, so a
            // GC mid-drag silently drops it. The move is resolved from draggingRowIndex instead.
            ImGui.setDragDropPayload(DRAG_DROP_TYPE, Integer.valueOf(index));
            ImGui.endDragDropSource();
        }

        if (draggingRowIndex == -1) return;

        // Manual drop targeting. ImGui's item-rect target only covered the one-line gutter
        // selectable, leaving dead bands in the cell padding and on grown solver rows; judge the
        // mouse against the full row rect widened halfway into the gaps instead, and only within
        // the visible scroll region (culled overscan rows sit outside it).
        ImVec2 mouse = ImGui.getMousePos();
        float clipTop = ImGui.getWindowPos().y;
        float clipBot = clipTop + ImGui.getWindowHeight();
        if (mouse.y < clipTop || mouse.y > clipBot) return;
        if (mouse.x < rowMinX || mouse.x > rowMaxX) return;
        float gapInset = ImGui.getStyle().getCellPadding().y;
        if (mouse.y < rowMinY - gapInset - 1f || mouse.y >= rowMaxY + gapInset + 1f) return;

        boolean insertAbove = mouse.y < (rowMinY + rowMaxY) / 2;
        state.dropLineY = insertAbove ? rowMinY - gapInset : rowMaxY + gapInset;
        state.rowMinX = rowMinX;
        state.rowMaxX = rowMaxX;
        state.moveTo = insertAbove ? index : index + 1;
    }

    private void renderDropIndicator(ImDrawList drawList, DragDropState state) {
        if (draggingRowIndex != -1 && state.dropLineY > 0) {
            drawList.addLine(state.rowMinX, state.dropLineY, state.rowMaxX, state.dropLineY, ThemeManager.warningColor(), 2.0f);
        }
    }

    private void applyDragDrop(DragDropState state) {
        if (draggingRowIndex == -1) return;
        if (ImGui.isMouseReleased(0)) {
            int from = draggingRowIndex;
            int to = state.moveTo;
            draggingRowIndex = -1;
            if (to != -1 && data.moveRow(from, to)) {
                effectsRowH.clear();
                if (angleSolver != null) {
                    angleSolver.onRowMoved(from, to);
                }
                selection.clear();
                notifyChange(Math.min(from, to));
            }
        } else if (!ImGui.isMouseDown(0)) {
            draggingRowIndex = -1;
        }
    }

    private void renderKeyColumns(InputRow row, int rowIndex, float rowH) {
        renderKeyCells(row, rowIndex, rowH, MOVEMENT_KEYS);
        renderKeyCells(row, rowIndex, rowH, MODIFIER_KEYS);
        renderKeyCells(row, rowIndex, rowH, MOUSE_KEYS);
        for (RowFlag f : activeFlags()) renderFlagCell(row, rowIndex, f, rowH);
    }

    private void renderFlagCell(InputRow row, int rowIndex, RowFlag flag, float rowH) {
        ImGui.tableNextColumn();
        boolean actual = flag.get.test(row);
        boolean value = keyDragSelect.getDisplayValue(flag, rowIndex, actual);
        ImVec2 cellOrigin = ImGui.getCursorScreenPos();
        float cellW = ImGui.getContentRegionAvail().x;
        float cellPadY = ImGui.getStyle().getCellPadding().y;
        float hitH = rowH - ImGui.getStyle().getItemSpacing().y;
        ImGui.alignTextToFramePadding();
        ImGui.selectable("##flag" + flag.label, value, 0, 0f, hitH);
        if (ImGui.isItemClicked(0)) keyDragSelect.startDrag(flag, rowIndex, actual, flag::set);
        if (flag.altToggle != null && ImGui.isItemHovered()) {
            flagMenuHovered = true;
            if (ImGui.isItemClicked(1)) {
                flag.altToggle.accept(row);
                notifyChange(rowIndex);
            }
        }
        if (value) {
            String text = flag.alt != null && flag.alt.test(row) ? flag.altLabel : flag.label;
            ImVec2 textSize = ImGui.calcTextSize(text);
            float tx = cellOrigin.x + (cellW - textSize.x) * 0.5f;
            float ty = cellOrigin.y + (rowH - 2f * cellPadY - textSize.y) * 0.5f;
            ImGui.getWindowDrawList().addText(tx, ty, ThemeManager.textColor(), text);
        }
    }

    private void renderKeyCells(InputRow row, int rowIndex, float rowH, InputRow.Key[] keys) {
        for (InputRow.Key key : keys) {
            if (!isKeyColumnVisible(key)) continue;
            renderKeyCell(row, rowIndex, key, rowH);
        }
    }

    private void renderKeyCell(InputRow row, int rowIndex, InputRow.Key key, float rowH) {
        ImGui.tableNextColumn();

        boolean actualValue = row.isKeyActive(key);
        boolean displayValue = keyDragSelect.getDisplayValue(key, rowIndex, actualValue);

        ImVec2 cellOrigin = ImGui.getCursorScreenPos();
        float cellW = ImGui.getContentRegionAvail().x;
        float cellPadY = ImGui.getStyle().getCellPadding().y;

        // Hitbox fills the row so a click anywhere in the cell toggles the key, not just the middle line.
        // Sized rowH - ItemSpacing.y so the fixed-height item doesn't inflate the row.
        float hitH = rowH - ImGui.getStyle().getItemSpacing().y;
        ImGui.alignTextToFramePadding();
        ImGui.selectable("##key" + key.name(), displayValue, 0, 0f, hitH);
        boolean onejump = rowFlagsVisible.getAsBoolean() && rowFlags.length > 0;
        if (ImGui.isItemClicked(0)) {
            if (onejump && ImGui.getIO().getKeyShift()) {
                row.setOnejumpOptional(key, !row.isOnejumpOptional(key));
                notifyChange(rowIndex);
            } else {
                keyDragSelect.startDrag(key, rowIndex, actualValue);
            }
        }
        boolean optional = onejump && row.isOnejumpOptional(key);

        if (displayValue || optional) {
            String cellLabel = headerLabel(key);
            ImVec2 textSize = ImGui.calcTextSize(cellLabel);
            float tx = cellOrigin.x + (cellW - textSize.x) * 0.5f;
            float ty = cellOrigin.y + (rowH - 2f * cellPadY - textSize.y) * 0.5f;
            if (optional) {
                float pad = 2f * ThemeManager.uiScale();
                ImGui.getWindowDrawList().addRect(tx - pad * 2f, ty - pad, tx + textSize.x + pad * 2f, ty + textSize.y + pad,
                        ThemeManager.textDimColor(), 2f * ThemeManager.uiScale(), 0, 1f);
            }
            ImGui.getWindowDrawList().addText(tx, ty, displayValue && !optional ? ThemeManager.textColor()
                    : ThemeManager.textDimColor(), cellLabel);
        }
    }

    private void renderYawColumn(InputRow row, int rowIndex, float centerY) {
        ImGui.tableNextColumn();
        if (centerY > 0f) ImGui.setCursorPosY(ImGui.getCursorPosY() + centerY);

        Float yaw = row.getYaw();

        if (yaw == null) {
            yawInput.set("");
        } else {
            yawInput.set(formatAngle6(yaw));
        }

        boolean selectedRow = selection.isSelected(rowIndex + 1);
        boolean populated = yaw != null;
        boolean locked = row.isYawLocked();
        if (selectedRow) ThemeManager.pushSelectedFrameBg(settings.tickSelectedHighlight);
        if (populated) ThemeManager.pushPopulatedFrameBorder();
        float inputW = yawInputWidth();
        float lockStripX = ImGui.getCursorScreenPos().x;
        ImGui.setCursorPosX(ImGui.getCursorPosX() + yawLockStripWidth());
        if (pendingYawFocusRow == rowIndex) {
            ImGui.setKeyboardFocusHere();
            collapseYawSelectionRow = rowIndex; // keyboard focus auto-selects all; collapse it to a cursor instead
            collapseYawFramesLeft = COLLAPSE_FRAMES;
            pendingYawFocusRow = -1;
        }
        yawCallbackRow = rowIndex;
        boolean changed = Controls.tableInputText(ID_YAW_INPUT, yawInput, inputW, CALLBACK_ALWAYS | CALLBACK_CHAR_FILTER, yawSelectionCallback);
        if (locked) drawLockIcon(lockStripX);
        if (ImGui.isItemActivated()) {
            editingYawRow = rowIndex;
        }
        if (editingYawRow == rowIndex && ImGui.isItemDeactivated()) {
            editingYawRow = -1;
        }
        if (populated) ThemeManager.popPopulatedFrameBorder();
        if (selectedRow) ThemeManager.popSelectedFrameBg();

        if (pendingLockToggleRow == rowIndex) {
            row.setYawLocked(!row.isYawLocked());
            pendingLockToggleRow = -1;
            notifyChange(rowIndex);
        }
        if (changed) {
            parseAndSetYaw(row);
            notifyChange(rowIndex);
        }
    }

    /** Small padlock centered in the reserved strip left of the yaw input, so it never overlaps the value. */
    private void drawLockIcon(float stripLeftX) {
        ImDrawList dl = ImGui.getWindowDrawList();
        ImVec2 mn = ImGui.getItemRectMin();
        ImVec2 mx = ImGui.getItemRectMax();
        int color = ThemeManager.lockedColor();
        float h = mx.y - mn.y;
        float bodyW = h * 0.42f;
        float bodyH = h * 0.34f;
        float shackleR = bodyW * 0.32f;
        float glyphH = bodyH + shackleR; // body plus the shackle that rises above it
        float cx = stripLeftX + yawLockStripWidth() * 0.5f; // centered in the strip
        float cy = mn.y + h * 0.5f; // centered on the input
        float bodyLeft = cx - bodyW * 0.5f;
        float bodyTop = cy - glyphH * 0.5f + shackleR;
        dl.addRectFilled(bodyLeft, bodyTop, bodyLeft + bodyW, bodyTop + bodyH, color, 2f);
        dl.addCircle(cx, bodyTop, shackleR, color, 12, 1.5f);
    }

    private void renderPitchColumn(InputRow row, int rowIndex, float centerY) {
        ImGui.tableNextColumn();
        if (centerY > 0f) ImGui.setCursorPosY(ImGui.getCursorPosY() + centerY);

        Float pitch = row.getPitch();
        if (pitch == null) {
            pitchInput.set("");
        } else {
            pitchInput.set(formatAngle6(pitch));
        }

        boolean selectedRow = selection.isSelected(rowIndex + 1);
        boolean populated = pitch != null;
        boolean locked = row.isPitchLocked();
        if (selectedRow) ThemeManager.pushSelectedFrameBg(settings.tickSelectedHighlight);
        if (populated) ThemeManager.pushPopulatedFrameBorder();
        float inputW = yawInputWidth();
        float lockStripX = ImGui.getCursorScreenPos().x;
        ImGui.setCursorPosX(ImGui.getCursorPosX() + yawLockStripWidth());
        pitchCallbackRow = rowIndex;
        boolean changed = Controls.tableInputText(ID_PITCH_INPUT, pitchInput, inputW, CALLBACK_CHAR_FILTER, pitchLockCallback);
        if (locked) drawLockIcon(lockStripX);
        if (populated) ThemeManager.popPopulatedFrameBorder();
        if (selectedRow) ThemeManager.popSelectedFrameBg();

        if (pendingPitchLockToggleRow == rowIndex) {
            row.setPitchLocked(!row.isPitchLocked());
            if (row.isPitchLocked()) clampPitchToAbsoluteRange(row);
            pendingPitchLockToggleRow = -1;
            notifyChange(rowIndex);
        }
        if (changed) {
            parseAndSetPitch(row);
            notifyChange(rowIndex);
        }
    }

    public boolean isEditingYaw() {
        return editingYawRow >= 0;
    }

    public String playbackStatusHint() {
        return playback != null ? playback.statusHint() : "";
    }


    public void navigateYaw(boolean forward) {
        int from = editingYawRow;
        if (from < 0) return;
        int to = -1;
        if (forward && from < data.size() - 1) {
            to = from + 1;
        } else if (!forward && from > 0) {
            to = from - 1;
        }
        if (to >= 0) {
            pendingYawFocusRow = to;
        }
    }

    private void scrollPlaybackTickIntoView() {
        if (playback == null) return;
        int tick = playback.currentTick();
        if (tick < 0) return;
        float top = rowTopY(tick);
        float viewportH = ImGui.getWindowHeight();
        float anchor = viewportH / 3f;
        ImGui.setScrollY(Math.max(0f, top - anchor));
    }

    private void scrollPendingYawFocusIntoView() {
        if (pendingYawFocusRow < 0) return;
        float top = rowTopY(pendingYawFocusRow);
        float bottom = top + rowHeightAt(pendingYawFocusRow);
        float scroll = ImGui.getScrollY();
        float viewportH = ImGui.getWindowHeight();
        if (top < scroll) {
            ImGui.setScrollY(top);
        } else if (bottom > scroll + viewportH) {
            ImGui.setScrollY(bottom - viewportH);
        }
    }

    private void renderHotbarColumn(InputRow row, int rowIndex) {
        ImGui.tableNextColumn();
        float hotW = HOTBAR_CELL_WIDTH * uiScale();
        hotbarBuf.set(row.getHotbarSlot());
        ThemeManager.centerNextItem(hotW);
        if (Controls.tableCombo(ID_HOTBAR_SUFFIX, hotbarBuf, HOTBAR_LABELS, hotW)) {
            row.setHotbarSlot(hotbarBuf.get());
            notifyChange(rowIndex);
        }
    }

    private void renderEffectsColumn(InputRow row, int rowIndex, float grownRowH) {
        ImGui.tableNextColumn();
        ImVec2 origin = ImGui.getCursorScreenPos();
        float cellW = ImGui.getContentRegionAvail().x;
        fxCellMinX = origin.x;
        fxCellMaxX = origin.x + cellW;
        float baseRowH = ThemeManager.tableRowHeight();
        final List<MovementEffect> shown = activeEffects(row);
        if (shown.isEmpty()) {
            effectsRowH.remove(rowIndex);
            ChipFlow.Layout layout = ChipFlow.compute(cellW, baseRowH, new float[] { effectAddChipWidth() });
            ChipFlow.place(origin, cellW, grownRowH, layout, i -> renderEffectAddChip());
        } else {
            float[] widths = new float[shown.size()];
            for (int i = 0; i < widths.length; i++) widths[i] = effectChipWidth(shown.get(i), row.getEffectLevel(shown.get(i)));
            ChipFlow.Layout layout = ChipFlow.compute(cellW, baseRowH, widths);
            if (layout.cellH > baseRowH + 0.5f) {
                effectsRowH.put(rowIndex, layout.cellH);
            } else {
                effectsRowH.remove(rowIndex);
            }
            ChipFlow.place(origin, cellW, grownRowH, layout, i -> renderEffectChip(row, rowIndex, shown.get(i)));
        }
        renderEffectsPopup(row, rowIndex);
    }

    private static List<MovementEffect> activeEffects(InputRow row) {
        List<MovementEffect> out = new ArrayList<>();
        for (MovementEffect effect : MovementEffect.all()) {
            if (row.getEffectLevel(effect) > 0) out.add(effect);
        }
        return out;
    }

    private static String effectChipKey(MovementEffect effect) {
        return effect.leveled ? effect.tag : "";
    }

    private static String effectChipValue(MovementEffect effect, int level) {
        return effect.leveled ? String.valueOf(level) : effect.tag;
    }

    private float effectChipWidth(MovementEffect effect, int level) {
        float s = uiScale();
        float pad = ChipFlow.CHIP_PAD * s;
        float gap = ChipFlow.CHIP_GAP * s;
        String key = effectChipKey(effect);
        float keyW = key.isEmpty() ? 0f : ImGui.calcTextSize(key).x + gap;
        Fonts.pushBold();
        float valueW = ImGui.calcTextSize(effectChipValue(effect, level)).x;
        Fonts.popBold();
        return pad + SolverWidgets.gripWidth() + gap + keyW + valueW + pad;
    }

    private float effectAddChipWidth() {
        return 2f * ChipFlow.CHIP_PAD * uiScale() + ImGui.calcTextSize(EFFECTS_ADD_CHIP).x;
    }

    private void renderEffectChip(InputRow row, int rowIndex, MovementEffect effect) {
        float s = uiScale();
        float h = ImGui.getFrameHeight();
        float pad = ChipFlow.CHIP_PAD * s;
        float gap = ChipFlow.CHIP_GAP * s;
        float rounding = ChipFlow.CHIP_ROUNDING * s;
        float grip = SolverWidgets.gripWidth();
        ImDrawList dl = ImGui.getWindowDrawList();
        int level = row.getEffectLevel(effect);
        boolean available = effect.availableIn(mcVersion);
        String key = effectChipKey(effect);
        String value = effectChipValue(effect, level);

        ImGui.invisibleButton("fxchip" + effect.id, effectChipWidth(effect, level), h);
        ImVec2 mn = ImGui.getItemRectMin();
        ImVec2 mx = ImGui.getItemRectMax();
        boolean hover = ImGui.isItemHovered();
        if (hover && ImGui.isMouseClicked(0)) {
            effectPressRow = rowIndex;
            effectPressEffect = effect;
        }
        boolean pressed = effectPressRow == rowIndex && effectPressEffect == effect;
        if (pressed && draggingEffectRow < 0 && ImGui.isMouseDragging(0)) {
            draggingEffectRow = rowIndex;
            draggingEffect = effect;
        }
        boolean dragSource = draggingEffectRow == rowIndex && draggingEffect == effect;

        ChipFlow.dropShadow(dl, mn, mx);
        dl.addRectFilled(mn.x, mn.y, mx.x, mx.y, ThemeManager.panelColor(), rounding);
        dl.addRectFilled(mn.x, mn.y, mx.x, mx.y, ThemeManager.effectTintColor(hover || dragSource ? 0.22f : 0.12f), rounding);
        dl.addRect(mn.x, mn.y, mx.x, mx.y, hover || dragSource ? ThemeManager.effectColor() : ThemeManager.effectTintColor(0.55f), rounding, 0, 1f);

        float cy = mn.y + h * 0.5f;
        float ty = mn.y + (h - ImGui.getFontSize()) * 0.5f;
        float x = mn.x + pad;
        SolverWidgets.gripDots(dl, x + s, cy, ThemeManager.textDimColor());
        x += grip + gap;
        float textStart = x;
        if (!key.isEmpty()) {
            dl.addText(x, ty, available ? ThemeManager.textMutedColor() : ThemeManager.textDimColor(), key);
            x += ImGui.calcTextSize(key).x + gap;
        }
        Fonts.pushBold();
        dl.addText(x, ty, available ? ThemeManager.effectColor() : ThemeManager.textDimColor(), value);
        x += ImGui.calcTextSize(value).x;
        Fonts.popBold();
        if (!available) dl.addLine(textStart, cy, x, cy, ThemeManager.textDimColor(), 1f);
        if (dragSource) dl.addRectFilled(mn.x, mn.y, mx.x, mx.y, ThemeManager.bgTintColor(0.6f), rounding);

        if (hover && draggingEffectRow < 0) TooltipUtil.onHover(effectChipTooltip(effect, level, available));
        if (pressed && draggingEffectRow < 0 && hover && ImGui.isMouseReleased(0)) {
            effectPressRow = -1;
            ImGui.openPopup(ID_EFFECTS_POPUP);
        }
        if (hover && ImGui.isMouseClicked(2)) {
            effectPressRow = -1;
            row.setEffectLevel(effect, 0);
            notifyChange(rowIndex);
        }
    }

    private String effectChipTooltip(MovementEffect effect, int level, boolean available) {
        String name = effect.leveled ? effect.label + " " + level : effect.label;
        if (!available) name += ", not in " + mcVersion + ", ignored";
        return name + "\nClick to edit, drag to move (Alt copies), middle click removes.";
    }

    private void renderEffectAddChip() {
        float s = uiScale();
        float h = ImGui.getFrameHeight();
        float textW = ImGui.calcTextSize(EFFECTS_ADD_CHIP).x;
        ImDrawList dl = ImGui.getWindowDrawList();
        ImGui.invisibleButton("fxadd", effectAddChipWidth(), h);
        ImVec2 mn = ImGui.getItemRectMin();
        ImVec2 mx = ImGui.getItemRectMax();
        boolean hover = ImGui.isItemHovered();
        int tint = hover ? ThemeManager.effectColor() : ThemeManager.textDimColor();
        dl.addRect(mn.x, mn.y, mx.x, mx.y, tint, ChipFlow.CHIP_ROUNDING * s, 0, 1f);
        dl.addText(mn.x + (mx.x - mn.x - textW) * 0.5f, mn.y + (h - ImGui.getFontSize()) * 0.5f, tint, EFFECTS_ADD_CHIP);
        if (hover) TooltipUtil.onHover("Add movement effects to this tick");
        if (ImGui.isItemClicked(0)) ImGui.openPopup(ID_EFFECTS_POPUP);
    }

    private List<MovementEffect> effectOptions(InputRow row, MovementEffect current) {
        List<MovementEffect> out = new ArrayList<>();
        for (MovementEffect effect : MovementEffect.all()) {
            if (effect == current) {
                out.add(effect);
            } else if (effect.availableIn(mcVersion) && row.getEffectLevel(effect) <= 0) {
                out.add(effect);
            }
        }
        return out;
    }

    private MovementEffect nextFreeEffect(InputRow row) {
        for (MovementEffect effect : MovementEffect.all()) {
            if (effect.availableIn(mcVersion) && row.getEffectLevel(effect) <= 0) return effect;
        }
        return null;
    }

    private float effectsLabelWidth() {
        float w = Math.max(ImGui.calcTextSize(EFFECTS_LABEL).x, ImGui.calcTextSize(EFFECTS_COPY_LABEL).x);
        w = Math.max(w, ImGui.calcTextSize(EFFECTS_CLEAR_LABEL).x);
        return w + ThemeManager.SM * uiScale();
    }

    private boolean beginEffectsForm(String id) {
        if (!ThemeManager.beginStandardFormTable(id, 3)) return false;
        ImGui.tableSetupColumn("l", ImGuiTableColumnFlags.WidthFixed, effectsLabelWidth());
        ImGui.tableSetupColumn("c", ImGuiTableColumnFlags.WidthFixed, effectsControlWidth());
        ImGui.tableSetupColumn("t", ImGuiTableColumnFlags.WidthFixed, SolverWidgets.deleteXWidth());
        return true;
    }

    private void renderEffectsPopup(InputRow row, int rowIndex) {
        if (!ImGui.beginPopup(ID_EFFECTS_POPUP)) return;
        float s = uiScale();
        float controlW = effectsControlWidth();
        Fonts.pushBold();
        Controls.labelCell(EFFECTS_TITLE);
        Fonts.popBold();
        ImGui.sameLine();
        ThemeManager.pushTextColor(ThemeManager.textDimColor());
        Controls.labelCell(String.format(EFFECTS_TICK, rowIndex + 1));
        ThemeManager.popTextColor();
        effectsSeparator();

        List<MovementEffect> active = activeEffects(row);
        if (active.isEmpty()) {
            renderEffectPicker(row, rowIndex);
            renderEffectsActions(row, rowIndex);
            ImGui.endPopup();
            return;
        }
        MovementEffect removed = null;
        MovementEffect replacedFrom = null;
        MovementEffect replacedTo = null;
        if (beginEffectsForm("##fx_edit")) {
            Controls.pushInputFrameHeight();
            for (int i = 0; i < active.size(); i++) {
                MovementEffect effect = active.get(i);
                ImGui.pushID(effect.id);
                ImGui.tableNextRow();
                ImGui.tableNextColumn();
                if (i == 0) Controls.labelCell(EFFECTS_LABEL);
                ImGui.tableNextColumn();
                List<MovementEffect> options = effectOptions(row, effect);
                String[] items = new String[options.size()];
                for (int k = 0; k < items.length; k++) items[k] = options.get(k).label;
                effectCombo.set(Math.max(0, options.indexOf(effect)));
                float levelW = EFFECTS_LEVEL_WIDTH * s;
                float gap = ImGui.getStyle().getItemSpacing().x;
                float comboW = effect.leveled ? controlW - levelW - gap : controlW;
                if (Controls.combo("##fxtype", effectCombo, items, comboW)) {
                    replacedFrom = effect;
                    replacedTo = options.get(effectCombo.get());
                }
                if (effect.leveled) {
                    ImGui.sameLine();
                    ampBuf.set(row.getEffectLevel(effect));
                    ImGui.setNextItemWidth(levelW);
                    if (ImGui.inputInt("##fxlevel", ampBuf, 0, 0)) {
                        row.setEffectLevel(effect, Math.max(1, ampBuf.get()));
                        notifyChange(rowIndex);
                    }
                }
                ImGui.tableNextColumn();
                if (SolverWidgets.deleteX("fxremove")) removed = effect;
                ImGui.popID();
            }
            ImGui.tableNextRow();
            ImGui.tableNextColumn();
            ImGui.tableNextColumn();
            MovementEffect next = nextFreeEffect(row);
            if (next == null) {
                Controls.disabledButton(EFFECTS_ADD);
            } else if (Controls.secondaryButton(EFFECTS_ADD)) {
                row.setEffectLevel(next, 1);
                notifyChange(rowIndex);
            }
            ImGui.tableNextColumn();
            Controls.popInputFrameHeight();
            ThemeManager.endStandardFormTable();
        }
        if (removed != null) {
            row.setEffectLevel(removed, 0);
            notifyChange(rowIndex);
        }
        if (replacedFrom != null && replacedTo != null && replacedTo != replacedFrom) {
            int level = row.getEffectLevel(replacedFrom);
            row.setEffectLevel(replacedFrom, 0);
            row.setEffectLevel(replacedTo, Math.max(1, replacedTo.clampLevel(level)));
            notifyChange(rowIndex);
        }

        renderEffectsActions(row, rowIndex);
        ImGui.endPopup();
    }

    private void renderEffectsActions(InputRow row, int rowIndex) {
        boolean following = rowIndex + 1 < data.size();
        boolean selected = selectionHasOtherRow(rowIndex);
        boolean all = data.size() > 1;
        boolean ownEffects = row.hasEffects();
        boolean copy = ownEffects && (following || selected || all);
        boolean clear = anyRowHasEffects();
        if (!copy && !clear) return;
        effectsSeparator();
        if (!beginEffectsForm("##fx_actions")) return;
        Controls.pushInputFrameHeight();
        float controlW = effectsControlWidth();
        float gap = ImGui.getStyle().getItemSpacing().x;
        float w = (controlW - 2f * gap) / 3f;
        if (copy) {
            ImGui.tableNextRow();
            ImGui.tableNextColumn();
            Controls.labelCell(EFFECTS_COPY_LABEL);
            ImGui.tableNextColumn();
            copyButton(row, rowIndex, EFFECTS_TO_FOLLOWING, following, w);
            ImGui.sameLine(0, gap);
            copyButton(row, rowIndex, EFFECTS_TO_SELECTED, selected, w);
            ImGui.sameLine(0, gap);
            copyButton(row, rowIndex, EFFECTS_TO_ALL, all, w);
            ImGui.tableNextColumn();
        }
        if (clear) {
            ImGui.pushID("fxclear");
            ImGui.tableNextRow();
            ImGui.tableNextColumn();
            Controls.labelCell(EFFECTS_CLEAR_LABEL);
            ImGui.tableNextColumn();
            if (!anyRowHasEffects(rowIndex)) {
                Controls.disabledDangerButton(EFFECTS_TO_FOLLOWING, w);
            } else if (Controls.dangerButton(EFFECTS_TO_FOLLOWING, w)) {
                for (int i = rowIndex; i < data.size(); i++) data.get(i).clearEffects();
                notifyChange(rowIndex);
            }
            ImGui.sameLine(0, gap);
            if (!selected) {
                Controls.disabledDangerButton(EFFECTS_TO_SELECTED, w);
            } else if (Controls.dangerButton(EFFECTS_TO_SELECTED, w)) {
                int firstRow = rowIndex;
                for (int i : selection.getSelectedRows()) {
                    if (i < 0 || i >= data.size()) continue;
                    data.get(i).clearEffects();
                    firstRow = Math.min(firstRow, i);
                }
                notifyChange(firstRow);
            }
            ImGui.sameLine(0, gap);
            if (Controls.dangerButton(EFFECTS_TO_ALL, w)) {
                for (InputRow other : data.getRows()) other.clearEffects();
                notifyFullResim();
            }
            ImGui.tableNextColumn();
            ImGui.popID();
        }
        Controls.popInputFrameHeight();
        ThemeManager.endStandardFormTable();
    }

    private void copyButton(InputRow row, int rowIndex, String target, boolean enabled, float width) {
        if (!enabled) {
            Controls.disabledButton(target, width);
        } else if (Controls.secondaryButton(target, width)) {
            copyEffects(row, rowIndex, target);
        }
    }

    private float effectsControlWidth() {
        float button = 0f;
        for (String label : new String[]{EFFECTS_TO_FOLLOWING, EFFECTS_TO_SELECTED, EFFECTS_TO_ALL}) {
            button = Math.max(button, Controls.buttonWidth(label));
        }
        float row = 3f * button + 2f * ImGui.getStyle().getItemSpacing().x;
        return Math.max(EFFECTS_CONTROL_WIDTH * uiScale(), row);
    }

    private boolean selectionHasOtherRow(int rowIndex) {
        for (int i : selection.getSelectedRows()) {
            if (i != rowIndex && i < data.size()) return true;
        }
        return false;
    }

    private boolean anyRowHasEffects() {
        return data.anyRowHasEffects(0);
    }

    private boolean anyRowHasEffects(int from) {
        return data.anyRowHasEffects(from);
    }

    private float effectsFormWidth() {
        float cellPadX = ImGui.getStyle().getCellPadding().x;
        return effectsLabelWidth() + effectsControlWidth() + SolverWidgets.deleteXWidth() + 6f * cellPadX;
    }


    private void effectsSeparator() {
        ThemeManager.sectionSpacing();
        ImVec2 pos = ImGui.getCursorScreenPos();
        float left = ImGui.getWindowPos().x + ImGui.getStyle().getWindowPadding().x;
        float right = ImGui.getWindowPos().x + ImGui.getWindowWidth() - ImGui.getStyle().getWindowPadding().x;
        ImGui.getWindowDrawList().addLine(left, pos.y, right, pos.y, ImGui.getColorU32(ImGuiCol.Separator), 1f);
        ImGui.dummy(0f, 1f);
        ThemeManager.sectionSpacing();
    }

    private void renderEffectPicker(InputRow row, int rowIndex) {
        float s = uiScale();
        float formW = effectsFormWidth();
        ThemeManager.pushTextColor(ThemeManager.textDimColor());
        Controls.labelCell(EFFECTS_EMPTY);
        ThemeManager.popTextColor();
        float startX = ImGui.getCursorScreenPos().x;
        float gap = ChipFlow.CHIP_SPACING * s;
        float usedX = 0f;
        boolean first = true;
        MovementEffect picked = null;
        for (MovementEffect effect : MovementEffect.all()) {
            if (!effect.availableIn(mcVersion)) continue;
            float w = effectPickChipWidth(effect);
            if (!first && usedX + gap + w <= formW) {
                ImGui.sameLine(0, gap);
                usedX += gap + w;
            } else {
                if (!first) ImGui.setCursorScreenPos(startX, ImGui.getCursorScreenPos().y);
                usedX = w;
            }
            first = false;
            if (renderEffectPickChip(effect, w)) picked = effect;
        }
        ImGui.dummy(formW, 0f);
        if (picked != null) {
            row.setEffectLevel(picked, 1);
            notifyChange(rowIndex);
        }
    }

    private float effectPickChipWidth(MovementEffect effect) {
        return 2f * ChipFlow.CHIP_PAD * uiScale() + ImGui.calcTextSize(EFFECTS_ADD_CHIP + " " + effect.label).x;
    }

    private boolean renderEffectPickChip(MovementEffect effect, float w) {
        float s = uiScale();
        float h = ImGui.getFrameHeight();
        float pad = ChipFlow.CHIP_PAD * s;
        float rounding = ChipFlow.CHIP_ROUNDING * s;
        ImDrawList dl = ImGui.getWindowDrawList();
        boolean clicked = ImGui.invisibleButton("fxpick" + effect.id, w, h);
        ImVec2 mn = ImGui.getItemRectMin();
        ImVec2 mx = ImGui.getItemRectMax();
        boolean hover = ImGui.isItemHovered();
        dl.addRectFilled(mn.x, mn.y, mx.x, mx.y, ThemeManager.panelColor(), rounding);
        dl.addRectFilled(mn.x, mn.y, mx.x, mx.y, ThemeManager.effectTintColor(hover ? 0.22f : 0.12f), rounding);
        dl.addRect(mn.x, mn.y, mx.x, mx.y, hover ? ThemeManager.effectColor() : ThemeManager.effectTintColor(0.55f), rounding, 0, 1f);
        float ty = mn.y + (h - ImGui.getFontSize()) * 0.5f;
        String plus = EFFECTS_ADD_CHIP + " ";
        dl.addText(mn.x + pad, ty, ThemeManager.textDimColor(), plus);
        dl.addText(mn.x + pad + ImGui.calcTextSize(plus).x, ty, ThemeManager.effectColor(), effect.label);
        return clicked;
    }

    private void copyEffects(InputRow row, int rowIndex, String target) {
        if (EFFECTS_TO_FOLLOWING.equals(target)) {
            for (int i = rowIndex + 1; i < data.size(); i++) data.get(i).copyEffectsFrom(row);
            notifyChange(rowIndex + 1);
        } else if (EFFECTS_TO_SELECTED.equals(target)) {
            int first = rowIndex;
            for (int i : selection.getSelectedRows()) {
                if (i < 0 || i >= data.size() || i == rowIndex) continue;
                data.get(i).copyEffectsFrom(row);
                first = Math.min(first, i);
            }
            notifyChange(first);
        } else {
            for (InputRow other : data.getRows()) {
                if (other != row) other.copyEffectsFrom(row);
            }
            notifyFullResim();
        }
    }

    private void applyEffectDrag() {
        if (draggingEffectRow >= 0 && draggingEffectRow < data.size() && draggingEffect != null) {
            InputRow src = data.get(draggingEffectRow);
            int level = src.getEffectLevel(draggingEffect);
            String label = draggingEffect.leveled ? draggingEffect.tag + " " + level : draggingEffect.tag;
            boolean copy = ImGui.getIO().getKeyAlt();
            String tail = effectDropRow >= 0 && effectDropRow != draggingEffectRow
                    ? (copy ? "  copy to T" : "  -> T") + (effectDropRow + 1) : "";
            float s = uiScale();
            float pad = ChipFlow.CHIP_PAD * s;
            float h = ImGui.getFrameHeight();
            float labelW = ImGui.calcTextSize(label).x;
            float tailW = ImGui.calcTextSize(tail).x;
            ImVec2 m = ImGui.getMousePos();
            float x = m.x + 12f * s;
            float y = m.y + 4f * s;
            float w = pad + labelW + tailW + pad;
            float rounding = ChipFlow.CHIP_ROUNDING * s;
            ImDrawList dl = ImGui.getForegroundDrawList();
            dl.addRectFilled(x, y, x + w, y + h, ThemeManager.panelColor(), rounding);
            dl.addRect(x, y, x + w, y + h, ThemeManager.effectColor(), rounding, 0, 1f);
            float ty = y + (h - ImGui.getFontSize()) * 0.5f;
            dl.addText(x + pad, ty, ThemeManager.effectColor(), label);
            dl.addText(x + pad + labelW, ty, ThemeManager.okColor(), tail);
        }
        if (!ImGui.isMouseDown(0)) {
            if (draggingEffectRow >= 0 && ImGui.isMouseReleased(0)) {
                moveEffect(draggingEffectRow, effectDropRow, draggingEffect, ImGui.getIO().getKeyAlt());
            }
            draggingEffectRow = -1;
            draggingEffect = null;
            effectDropRow = -1;
            effectPressRow = -1;
            effectPressEffect = null;
        }
    }

    private void moveEffect(int from, int to, MovementEffect effect, boolean copy) {
        if (effect == null || from == to || from < 0 || from >= data.size() || to < 0 || to >= data.size()) return;
        InputRow src = data.get(from);
        int level = src.getEffectLevel(effect);
        if (level <= 0) return;
        data.get(to).setEffectLevel(effect, level);
        if (!copy) src.setEffectLevel(effect, 0);
        notifyChange(Math.min(from, to));
    }

    private void parseAndSetYaw(InputRow row) {
        String text = yawInput.get().trim();
        if (text.isEmpty()) {
            row.setYaw(null);
        } else {
            try {
                float y = Float.parseFloat(text);
                if (!Float.isNaN(y) && !Float.isInfinite(y)) row.setYaw(y);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private void parseAndSetPitch(InputRow row) {
        String text = pitchInput.get().trim();
        if (text.isEmpty()) {
            row.setPitch(null);
        } else {
            try {
                float limit = row.isPitchLocked() ? 90f : 180f;
                float p = Float.parseFloat(text);
                if (p < -limit) p = -limit;
                if (p > limit) p = limit;
                if (!Float.isNaN(p)) row.setPitch(p);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    public void addRowsAtEnd(int count) {
        insertRowsAt(data.size(), count);
    }

    private void insertRowsAt(int index, int count) {
        if (count <= 0) return;
        data.addRows(index, count);
        solverRowsInserted(index, count);
        selection.adjustForInsert(index + 1, count);
        notifyChange(index);
    }

    public void duplicateSelectedRows() {
        Set<Integer> selected = selection.getSelectedRows();
        if (selected.isEmpty()) return;
        List<Integer> descending = selection.getSelectedRowsDescending();
        int dirtyTick = Integer.MAX_VALUE;
        for (int idx : descending) {
            if (idx >= 0 && idx < data.size() && idx < dirtyTick) dirtyTick = idx;
        }
        data.duplicateRows(selected);
        if (angleSolver != null) {
            for (int idx : descending) {
                if (idx >= 0) angleSolver.onRowDuplicated(idx);
            }
        }
        selection.clear();
        notifyChange(dirtyTick == Integer.MAX_VALUE ? -1 : dirtyTick);
    }

    public void copySelectedRows() {
        Set<Integer> rows = selection.getSelectedRows();
        if (rows.isEmpty()) return;
        clipboard.clear();
        clipboardTicks.clear();
        for (int idx : rows) {
            if (idx >= 0 && idx < data.size()) {
                clipboard.add(data.get(idx).copy());
                clipboardTicks.add(angleSolver != null ? angleSolver.snapshotTick(idx) : null);
            }
        }
    }

    public void pasteRows() {
        if (clipboard.isEmpty()) return;
        Set<Integer> selected = selection.getSelectedRows();
        int insertAt = selected.isEmpty() ? data.size() : Collections.max(selected) + 1;
        insertAt = Math.min(insertAt, data.size());
        List<InputRow> batch = new ArrayList<>(clipboard.size());
        for (int i = 0; i < clipboard.size(); i++) {
            batch.add(clipboard.get(i).copy());
        }
        data.insertRows(insertAt, batch);
        solverRowsInserted(insertAt, clipboard.size());
        if (angleSolver != null) {
            for (int i = 0; i < clipboard.size() && i < clipboardTicks.size(); i++) {
                angleSolver.applyTickSnapshot(insertAt + i, clipboardTicks.get(i));
            }
        }
        selection.selectRows(insertAt, clipboard.size());
        notifyChange(insertAt);
    }

    private void renderContextMenu() {

        boolean blockedByOtherPopup = ImGui.isPopupOpen("", ImGuiPopupFlags.AnyPopup) && !ImGui.isPopupOpen(ID_CONTEXT_MENU);
        if (!blockedByOtherPopup && !flagMenuHovered && ImGui.isMouseReleased(1) && ImGui.isWindowHovered(ImGuiHoveredFlags.ChildWindows | ImGuiHoveredFlags.AllowWhenBlockedByPopup)) {
            if (hoveredRow >= 0 && !selection.isSelected(hoveredRow)) {
                selection.selectOnly(hoveredRow);
            }
            ImGui.openPopup(ID_CONTEXT_MENU);
        }
        if (!ImGui.beginPopup(ID_CONTEXT_MENU)) {
            return;
        }

        // Segment 1: actions that add new ticks (count input + add / duplicate).
        renderRowCountInput();
        renderAddRowOptions();
        renderDuplicateOption();
        renderSaveAsNewTasOption();
        renderAddEndOption();
        renderShortenOption();
        renderRouteSpanOptions();

        // Segment 2: position / yaw state for the current rows.
        ThemeManager.paddedSeparator();
        if (contextButton(MENU_SET_TO_PLAYER)) {
            onSetPlayerPosition.run();
            notifyFullResim();
        }
        renderTeleportToTickOption();
        renderCopyAsTeleportOption();
        renderYawLockOption();
        renderPitchLockOption();
        renderYawDirectionOption();
        renderObjectiveTickOption();

        // Segment 3: destructive action, kept at the very bottom.
        renderDeleteOption();

        ImGui.endPopup();
    }

    private void renderTeleportToTickOption() {
        if (playback == null || boxController == null || !playback.canTeleportToTick()) return;
        int row = selection.singleSelectedRow();
        if (row < 0) return;
        TickState state = boxController.getState(row);
        if (state == null) return;
        if (contextButton(String.format(MENU_TELEPORT_TO_TICK, row + 1))) {
            playback.teleportToTick(state.position, boxController.getAppliedYaw(row), boxController.getAppliedPitch(row));
        }
    }

    private void renderCopyAsTeleportOption() {
        if (boxController == null) return;
        int row = selection.singleSelectedRow();
        if (row < 0) return;
        TickState state = boxController.getState(row);
        if (state == null) return;
        if (contextButton(MENU_COPY_TELEPORT)) {
            ImGui.setClipboardText(TeleportCommand.format(state.position,
                    boxController.getAppliedYaw(row), boxController.getAppliedPitch(row)));
            if (hudMessage != null) {
                hudMessage.accept("Copied teleport for tick " + (row + 1));
            }
        }
    }

    private void renderTeleportColumn(InputRow row, int rowIndex) {
        ImGui.tableNextColumn();
        tpCellMinX = ImGui.getCursorScreenPos().x;
        tpCellMaxX = tpCellMinX + ImGui.getContentRegionAvail().x;
        String popupId = "tpedit" + rowIndex;
        if (row.isTeleportEnabled()) {
            renderTeleportChip(row, rowIndex, popupId);
        } else {
            renderTeleportAddChip(row, rowIndex, popupId);
        }
        renderTeleportPopup(row, rowIndex, popupId);
    }

    private void renderTeleportChip(InputRow row, int rowIndex, String popupId) {
        float s = uiScale();
        float h = ImGui.getFrameHeight();
        float pad = 6f * s;
        ImDrawList dl = ImGui.getWindowDrawList();
        String label = "TP " + fmtChip(row.getTeleportX()) + ", " + fmtChip(row.getTeleportY()) + ", " + fmtChip(row.getTeleportZ());
        float w = pad + ImGui.calcTextSize(label).x + pad;

        ImGui.invisibleButton("tpchip" + rowIndex, w, h);
        ImVec2 mn = ImGui.getItemRectMin();
        ImVec2 mx = ImGui.getItemRectMax();
        boolean hover = ImGui.isItemHovered();
        if (hover && ImGui.isMouseClicked(0)) {
            teleportPressRow = rowIndex;
        }
        if (teleportPressRow == rowIndex && draggingTeleportRow < 0 && ImGui.isMouseDragging(0)) {
            draggingTeleportRow = rowIndex;
        }
        boolean dragSource = draggingTeleportRow == rowIndex;
        dl.addRectFilled(mn.x, mn.y, mx.x, mx.y, ThemeManager.panelColor(), 3f * s);
        dl.addRectFilled(mn.x, mn.y, mx.x, mx.y, ThemeManager.teleportTintColor(hover || dragSource ? 0.22f : 0.12f), 3f * s);
        dl.addRect(mn.x, mn.y, mx.x, mx.y, hover || dragSource ? ThemeManager.teleportColor() : ThemeManager.teleportTintColor(0.55f), 3f * s, 0, 1f);
        float ty = mn.y + (h - ImGui.getFontSize()) * 0.5f;
        dl.addText(mn.x + pad, ty, ThemeManager.teleportColor(), label);
        if (teleportPressRow == rowIndex && draggingTeleportRow < 0 && hover && ImGui.isMouseReleased(0)) {
            teleportPressRow = -1;
            syncTeleportInputs(row);
            ImGui.openPopup(popupId);
        }
        if (hover && ImGui.isMouseClicked(2)) {
            teleportPressRow = -1;
            row.setTeleportEnabled(false);
            notifyChange(rowIndex);
        }
    }

    private void renderTeleportAddChip(InputRow row, int rowIndex, String popupId) {
        float s = uiScale();
        float h = ImGui.getFrameHeight();
        float pad = 6f * s;
        ImDrawList dl = ImGui.getWindowDrawList();
        float textW = ImGui.calcTextSize(TELEPORT_ADD_LABEL).x;
        float w = pad + textW + pad;

        ImGui.invisibleButton("tpadd" + rowIndex, w, h);
        ImVec2 mn = ImGui.getItemRectMin();
        ImVec2 mx = ImGui.getItemRectMax();
        boolean hover = ImGui.isItemHovered();
        int tint = hover ? ThemeManager.teleportColor() : ThemeManager.textDimColor();
        dl.addRect(mn.x, mn.y, mx.x, mx.y, tint, 3f * s, 0, 1f);
        float ty = mn.y + (h - ImGui.getFontSize()) * 0.5f;
        dl.addText(mn.x + (w - textW) * 0.5f, ty, tint, TELEPORT_ADD_LABEL);
        if (ImGui.isItemClicked(0)) {
            Vec3dCore seed = teleportSeedPosition(rowIndex);
            row.setTeleportDestination(seed.x, seed.y, seed.z);
            row.setTeleportEnabled(true);
            syncTeleportInputs(row);
            notifyChange(rowIndex);
            ImGui.openPopup(popupId);
        }
    }

    private void renderTeleportPopup(InputRow row, int rowIndex, String popupId) {
        if (!ImGui.beginPopup(popupId)) return;
        float width = TELEPORT_FIELD_WIDTH * uiScale();
        boolean changed = false;
        changed |= Controls.decimalField(TELEPORT_X_LABEL, teleportXInput, width);
        changed |= Controls.decimalField(TELEPORT_Y_LABEL, teleportYInput, width);
        changed |= Controls.decimalField(TELEPORT_Z_LABEL, teleportZInput, width);
        if (changed) {
            row.setTeleportDestination(
                    parseCoord(teleportXInput, row.getTeleportX()),
                    parseCoord(teleportYInput, row.getTeleportY()),
                    parseCoord(teleportZInput, row.getTeleportZ()));
            notifyChange(rowIndex);
        }
        ThemeManager.paddedSeparator();
        if (mc != null && mc.isReady() && Controls.secondaryButton(MENU_SET_TO_PLAYER, ImGui.getContentRegionAvail().x)) {
            Vec3dCore p = mc.getPlayerPosition();
            row.setTeleportDestination(p.x, p.y, p.z);
            syncTeleportInputs(row);
            notifyChange(rowIndex);
        }
        if (Controls.dangerButton(TELEPORT_REMOVE_BTN, ImGui.getContentRegionAvail().x)) {
            row.setTeleportEnabled(false);
            notifyChange(rowIndex);
            ImGui.closeCurrentPopup();
        }
        ImGui.endPopup();
    }

    private Vec3dCore teleportSeedPosition(int rowIndex) {
        if (mc != null && mc.isReady()) return mc.getPlayerPosition();
        if (boxController != null) {
            TickState st = boxController.getState(rowIndex);
            if (st != null && st.position != null) return st.position;
        }
        return Vec3dCore.ZERO;
    }

    private void applyTeleportDrag() {
        if (draggingTeleportRow >= 0 && draggingTeleportRow < data.size()) {
            InputRow src = data.get(draggingTeleportRow);
            String label = "TP " + fmtChip(src.getTeleportX()) + ", " + fmtChip(src.getTeleportY()) + ", " + fmtChip(src.getTeleportZ());
            String tail = teleportDropRow >= 0 && teleportDropRow != draggingTeleportRow ? "  -> T" + (teleportDropRow + 1) : "";
            float s = uiScale();
            float pad = 6f * s;
            float h = ImGui.getFrameHeight();
            float labelW = ImGui.calcTextSize(label).x;
            float tailW = ImGui.calcTextSize(tail).x;
            ImVec2 m = ImGui.getMousePos();
            float x = m.x + 12f * s;
            float y = m.y + 4f * s;
            float w = pad + labelW + tailW + pad;
            ImDrawList dl = ImGui.getForegroundDrawList();
            dl.addRectFilled(x, y, x + w, y + h, ThemeManager.panelColor(), 3f * s);
            dl.addRect(x, y, x + w, y + h, ThemeManager.teleportColor(), 3f * s, 0, 1f);
            float ty = y + (h - ImGui.getFontSize()) * 0.5f;
            dl.addText(x + pad, ty, ThemeManager.teleportColor(), label);
            dl.addText(x + pad + labelW, ty, ThemeManager.okColor(), tail);
        }
        if (!ImGui.isMouseDown(0)) {
            if (draggingTeleportRow >= 0 && ImGui.isMouseReleased(0)) {
                moveTeleport(draggingTeleportRow, teleportDropRow);
            }
            draggingTeleportRow = -1;
            teleportDropRow = -1;
            teleportPressRow = -1;
        }
    }

    private void moveTeleport(int from, int to) {
        if (from == to || from < 0 || from >= data.size() || to < 0 || to >= data.size()) return;
        InputRow src = data.get(from);
        if (!src.isTeleportEnabled()) return;
        InputRow dst = data.get(to);
        dst.setTeleportDestination(src.getTeleportX(), src.getTeleportY(), src.getTeleportZ());
        dst.setTeleportEnabled(true);
        src.setTeleportEnabled(false);
        notifyChange(Math.min(from, to));
    }

    private void syncTeleportInputs(InputRow row) {
        teleportXInput.set(formatCoord(row.getTeleportX()));
        teleportYInput.set(formatCoord(row.getTeleportY()));
        teleportZInput.set(formatCoord(row.getTeleportZ()));
    }

    private static String fmtChip(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String formatCoord(double value) {
        return String.format(Locale.ROOT, "%.5f", value);
    }

    private static double parseCoord(ImString buf, double fallback) {
        try {
            return Double.parseDouble(buf.get().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void renderYawDirectionOption() {
        if (!isSolverActive() || selection.isEmpty()) return;
        Set<Integer> rows = selection.getSelectedRows();
        int n = rows.size();
        ThemeManager.paddedSeparator();
        if (contextButton(String.format(MENU_YAW_INCREASING, n))) {
            angleSolver.setYawDirection(rows, Constraint.Op.GE);
        }
        if (contextButton(String.format(MENU_YAW_DECREASING, n))) {
            angleSolver.setYawDirection(rows, Constraint.Op.LE);
        }
        if (contextButton(String.format(MENU_YAW_CONSTANT, n))) {
            angleSolver.setYawDirection(rows, Constraint.Op.EQ);
        }
        if (angleSolver.anyYawDirection(rows) && contextButton(String.format(MENU_YAW_ANY, n))) {
            angleSolver.setYawDirection(rows, null);
        }
    }

    private void renderObjectiveTickOption() {
        if (angleSolver == null || !angleSolver.offersObjectiveTick()) return;
        int row = selection.singleSelectedRow();
        if (row < 0) return;
        if (angleSolver.isObjectiveTick(row)) {
            if (contextButton(MENU_RESET_OBJECTIVE_TICK)) angleSolver.setObjectiveTick(-1);
        } else if (contextButton(MENU_SET_OBJECTIVE_TICK)) {
            angleSolver.setObjectiveTick(row);
        }
    }

    private void renderYawLockOption() {
        if (!isYawColumnVisible() || selection.isEmpty()) return;
        boolean anyUnlocked = false;
        boolean anyLocked = false;
        for (int idx : selection.getSelectedRows()) {
            if (idx < 0 || idx >= data.size()) continue;
            if (data.get(idx).isYawLocked()) {
                anyLocked = true;
            } else {
                anyUnlocked = true;
            }
        }
        if (anyUnlocked && contextButton(MENU_LOCK_YAW)) setYawLockForSelection(true);
        if (anyLocked && contextButton(MENU_UNLOCK_YAW)) unlockSelectedYaws();
    }

    public void setYawUnlock(Consumer<Collection<Integer>> unlock) {
        yawUnlock = unlock;
    }

    private void unlockSelectedYaws() {
        if (yawUnlock == null) {
            setYawLockForSelection(false);
        } else {
            yawUnlock.accept(new ArrayList<>(selection.getSelectedRows()));
        }
    }

    private void setYawLockForSelection(boolean locked) {
        int dirtyTick = Integer.MAX_VALUE;
        for (int idx : selection.getSelectedRows()) {
            if (idx < 0 || idx >= data.size()) continue;
            data.get(idx).setYawLocked(locked);
            if (idx < dirtyTick) dirtyTick = idx;
        }
        if (dirtyTick != Integer.MAX_VALUE) notifyChange(dirtyTick);
    }

    private void renderPitchLockOption() {
        if (!isPitchColumnVisible() || selection.isEmpty()) return;
        boolean anyUnlocked = false;
        for (int idx : selection.getSelectedRows()) {
            if (idx >= 0 && idx < data.size() && !data.get(idx).isPitchLocked()) {
                anyUnlocked = true;
                break;
            }
        }

        if (anyUnlocked) {
            if (contextButton(MENU_LOCK_PITCH)) setPitchLockForSelection(true);
        } else {
            if (contextButton(MENU_UNLOCK_PITCH)) setPitchLockForSelection(false);
        }
    }

    private void setPitchLockForSelection(boolean locked) {
        int dirtyTick = Integer.MAX_VALUE;
        for (int idx : selection.getSelectedRows()) {
            if (idx < 0 || idx >= data.size()) continue;
            InputRow row = data.get(idx);
            row.setPitchLocked(locked);
            if (locked) clampPitchToAbsoluteRange(row);
            if (idx < dirtyTick) dirtyTick = idx;
        }
        if (dirtyTick != Integer.MAX_VALUE) notifyChange(dirtyTick);
    }

    private static void clampPitchToAbsoluteRange(InputRow row) {
        Float p = row.getPitch();
        if (p == null) return;
        if (p < -90f) row.setPitch(-90f);
        else if (p > 90f) row.setPitch(90f);
    }

    private void renderDuplicateOption() {
        if (selection.isEmpty()) return;

        if (contextButton(MENU_DUPLICATE)) {
            duplicateSelectedRows();
        }
    }

    private void renderSaveAsNewTasOption() {
        if (onSaveSelectionAsTas == null || selection.getSelectedRows().isEmpty()) return;

        if (contextButton(MENU_SAVE_AS_NEW_TAS)) {
            onSaveSelectionAsTas.run();
        }
    }

    private void renderAddEndOption() {
        if (routeSearch == null || !routeSearch.canAddEnd() || routeSpan != null) return;
        if (contextButton(MENU_ADD_END)) addRouteEnd();
        TooltipUtil.onHover(ADD_END_TIP);
    }

    private void renderShortenOption() {
        if (routeSearch == null || !routeSearch.canShorten() || routeSpan != null) return;
        java.util.Set<Integer> rows = selection.getSelectedRows();
        if (rows.size() < 2) return;
        int first = Integer.MAX_VALUE;
        int last = -1;
        for (int r : rows) {
            first = Math.min(first, r);
            last = Math.max(last, r);
        }
        if (last - first + 1 != rows.size()) return;
        if (contextButton(MENU_SHORTEN)) {
            openSolverForRoute.run();
            routeSearch.shorten(first, last);
        }
        TooltipUtil.onHover(SHORTEN_TIP);
    }

    public interface RouteSpanMenu {
        boolean shown();

        void setStart(int row);

        void setEnd(int row);

        void addEndRow();
    }

    public void setRouteSpanMenu(RouteSpanMenu routeSpan) {
        this.routeSpan = routeSpan;
    }

    private void renderRouteSpanOptions() {
        if (routeSpan == null || !routeSpan.shown()) return;
        java.util.Set<Integer> rows = selection.getSelectedRows();
        if (rows.isEmpty() || routeSearch.isRunning()) return;
        int first = java.util.Collections.min(rows);
        int last = java.util.Collections.max(rows);
        ThemeManager.paddedSeparator();
        if (rows.size() > 1) {
            if (contextButton(String.format(MENU_ROUTE_SPAN, first + 1, last + 1))) {
                routeSpan.setStart(first);
                routeSpan.setEnd(last);
            }
            return;
        }
        if (contextButton(String.format(MENU_ROUTE_START, first + 1))) routeSpan.setStart(first);
        if (contextButton(String.format(MENU_ROUTE_END, first + 1))) routeSpan.setEnd(first);
        if (!routeSearch.canAddEnd()) return;
        if (contextButton(MENU_ADD_END)) routeSpan.addEndRow();
        TooltipUtil.onHover(ROUTE_ADD_END_TIP);
    }

    private void renderRowCountInput() {
        Controls.inputInt(LABEL_ROWS, rowsToAdd, ROW_COUNT_INPUT_WIDTH * uiScale());
        rowsToAdd.set(Math.max(1, Math.min(1000, rowsToAdd.get())));
    }

    private void renderAddRowOptions() {
        int count = rowsToAdd.get();

        if (contextButton(String.format(MENU_ADD_AT_END, count))) addRowsAtEnd(count);

        int selectedRow = selection.singleSelectedRow();
        if (selectedRow >= 0) {
            if (contextButton(String.format(MENU_ADD_ABOVE, count))) insertRowsAt(selectedRow, count);

            if (contextButton(String.format(MENU_ADD_BELOW, count))) insertRowsAt(selectedRow + 1, count);
        }
    }

    private void renderDeleteOption() {
        if (selection.isEmpty()) {
            return;
        }

        ThemeManager.paddedSeparator();
        renderDeleteConstraintsOption();
        int rowCount = selection.getSelectedRows().size();
        if (rowCount == 0) return;
        String label = String.format(MENU_DELETE, rowCount) + " (" + MENU_DELETE_SHORTCUT + ")";
        if (contextDangerButton(label)) {
            deleteSelectedRows();
        }
    }

    private void renderDeleteConstraintsOption() {
        if (!isSolverActive() || countSelectedConstraints == null || deleteSelectedConstraints == null) {
            return;
        }
        int count = countSelectedConstraints.getAsInt();
        if (count <= 0) {
            return;
        }
        String label = String.format(MENU_DELETE_CONSTRAINTS, count) + " (" + MENU_DELETE_CONSTRAINTS_SHORTCUT + ")";
        if (contextDangerButton(label)) {
            deleteSelectedConstraints.run();
        }
    }

    // menuItem closes the popup on click by itself; plain buttons don't, so these wrappers do.
    private boolean contextButton(String label) {
        boolean clicked = Controls.secondaryButton(label, ImGui.getContentRegionAvail().x);
        if (clicked) ImGui.closeCurrentPopup();
        return clicked;
    }

    private boolean contextDangerButton(String label) {
        boolean clicked = Controls.dangerButton(label, ImGui.getContentRegionAvail().x);
        if (clicked) ImGui.closeCurrentPopup();
        return clicked;
    }

    public void deleteSelectedRows() {
        Set<Integer> rows = selection.getSelectedRows();
        if (rows.isEmpty()) {
            selection.clear();
            return;
        }
        int dirtyTick = java.util.Collections.min(rows);
        List<Integer> descending = selection.getSelectedRowsDescending();
        data.removeRows(descending);
        if (angleSolver != null) angleSolver.onRowsRemoved(descending);
        selection.clear();
        notifyChange(Math.max(0, dirtyTick));
    }

    private void handleKeyboardShortcuts() {
        if (ImGui.getIO().getWantTextInput() || !shortcutsEnabled.getAsBoolean()) {
            return;
        }
        if (ImGui.isKeyPressed(ImGui.getKeyIndex(ImGuiKey.Delete)) && !selection.isEmpty()) {
            deleteSelectedRows();
        }
        if (ImGui.isKeyPressed(ImGui.getKeyIndex(ImGuiKey.Insert))) {
            insertRowsAtSelectionOrEnd(rowsToAdd.get());
        }
    }

    private void insertRowsAtSelectionOrEnd(int count) {
        int selectedRow = selection.singleSelectedRow();
        insertRowsAt(selectedRow >= 0 ? selectedRow : data.size(), count);
    }

    private RouteSearchController routeSearch;
    private Runnable openSolverForRoute = () -> { };

    private static class DragDropState {
        int moveTo = -1;
        float dropLineY = -1;
        float rowMinX = 0;
        float rowMaxX = 0;
    }
}

package de.legoshi.parkourcalc.core.ui.anglesolver;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintText;
import de.legoshi.parkourcalc.core.anglesolver.FlowDirection;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.anglesolver.Potion;
import de.legoshi.parkourcalc.core.anglesolver.PotionDose;
import de.legoshi.parkourcalc.core.anglesolver.Slipperiness;
import de.legoshi.parkourcalc.core.anglesolver.StateOverride;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.ui.ConstraintSelection;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.theme.ChipFlow;
import de.legoshi.parkourcalc.core.ui.theme.Controls;
import de.legoshi.parkourcalc.core.ui.theme.Fonts;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import de.legoshi.parkourcalc.core.ui.util.TooltipUtil;
import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImVec2;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiInputTextFlags;
import imgui.flag.ImGuiSelectableFlags;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiTableColumnFlags;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImInt;
import imgui.type.ImString;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.IntSupplier;

/**
 * The Angle Solver's table-side UI: the gutter chevron / start-landing flags, the inline
 * "Constraints / state" column (draggable constraint chips + peach state-override chips),
 * the start/landing inset bars, and the per-row editor drawer. InputOverlay owns the table
 * and calls into this class only when the solver is active.
 */
public final class AngleSolverTable {

    private static final String[] INPUTS = {"Keep", "Force 45"};
    private static final String[] SPRINTS = {"Always", "Derive"};
    private static final String[] SPRINT_TIPS = {null,
            "WARNING: derives this tick's sprint state from the current recorded path.\n"
                    + "The path is the source of truth here: a recording that hits a wall loses\n"
                    + "sprint from that tick on, and the solve inherits it, so a broken path can\n"
                    + "make a solvable segment report no solution until the route is re-recorded."};

    private final AngleSolverState state;
    private final Settings settings;
    private final SelectionManager selection;
    private final ConstraintSelection constraintSelection;
    private final IntSupplier rowCount;
    private IntSupplier countSelectedConstraints;
    private Runnable deleteSelectedConstraints;

    private int expandedRow = -1;

    // Drawer height: measured from the prior frame's content so bottom padding matches the top.
    private int measuredTick = -1;
    private float measuredContentH = -1f;

    private int selectedStateTick = -1;
    private DragKind selectedStateKind;
    private float viewMinX = Float.NEGATIVE_INFINITY;
    private float viewMinY = Float.NEGATIVE_INFINITY;
    private float viewMaxX = Float.POSITIVE_INFINITY;
    private float viewMaxY = Float.POSITIVE_INFINITY;
    private Potion selectedStatePotion;

    // Chip drag (manual): tracked across frames while a chip is held. A dragged chip is either a
    // constraint (dragIndex into the tick's list) or one facet of the tick's state override.
    private enum DragKind { CONSTRAINT, STATE_INPUTS, STATE_SPRINT, STATE_SLIP, STATE_MEDIUM, STATE_DAMAGE, STATE_ADD, STATE_REMOVE }

    private static final String FLOW_TIP = "Direction the fluid flows at this tick. Flowing water pushes up to 0.014b per tick,"
            + " flowing lava 0.00233b (0.007b in the Nether) on 1.13+ and nothing on 1.8.9/1.12.2, added to the motion"
            + " before the momentum cancellation. On 1.13+ the push shrinks with the fluid depth over the feet below 0.4b;"
            + " H records that real depth-scaled flow, a direction picked here is the full-strength flow."
            + " Diagonals are the normalized corner flow.";
    private static final String DAMAGE_TIP = "Fall damage is ruled on this tick's landing: the server's velocity packet"
            + " replaces the motion of the next tick in the solver model. Apply state fills this from the paired simulation.";

    private boolean dragging;
    private DragKind dragKind = DragKind.CONSTRAINT;
    private int dragTick = -1;
    private int dragIndex = -1;
    private Potion dragPotion;
    private String dragLabel = "";
    private boolean dragAlt;
    private int dropTick = -1; // cell under the cursor during drag; one frame lagged for the highlight
    private Runnable deferredAction;

    private final Map<Integer, float[]> constraintCellRects = new HashMap<>();
    private final Map<Integer, float[]> stateCellRects = new HashMap<>();

    // Per-row grown height (max of the constraint/state cells), carried a frame so single-line columns center.
    private final TreeMap<Integer, Float> rowContentH = new TreeMap<>();

    // Full-row gutter rect carried out to InputOverlay (the chevron is the last item drawn there).
    private float gMinX, gMinY, gMaxX, gMaxY;

    private final ImString numBuf = new ImString(32);
    private final ImInt slipBuf = new ImInt();
    private final ImInt mediumBuf = new ImInt();
    private final ImInt soulsandCellsBuf = new ImInt();
    private final ImInt doseCombo = new ImInt();
    private final ImInt levelBuf = new ImInt();
    private final ImInt fieldCombo = new ImInt();
    private final ImInt opCombo = new ImInt();
    private final ImInt refBuf = new ImInt();
    private final ImInt wholeBuf = new ImInt();
    private final String[] slipItems = Slipperiness.comboItems();
    private final String[] mediumItems = Medium.comboItems();
    private final String[] flowItems = FlowDirection.comboItems();
    private final ImInt flowBuf = new ImInt();
    private static final String[] FIELD_ITEMS = buildFieldItems();
    private static final Constraint.Op[] SCALAR_OPS =
            {Constraint.Op.GT, Constraint.Op.LT, Constraint.Op.GE, Constraint.Op.LE, Constraint.Op.EQ};
    // One combo carries the form: the scalar comparisons, then the four range brackets (lo/hi
    // inclusivity encoded as bit 2 / bit 1 of the offset past SCALAR_OPS, matching opItemIndex).
    private static final String[] OP_ITEMS = {">", "<", ">=", "<=", "=", "( )", "( ]", "[ )", "[ ]"};

    private static String[] buildFieldItems() {
        Constraint.Field[] all = Constraint.Field.values();
        String[] items = new String[all.length];
        for (int i = 0; i < all.length; i++) items[i] = all[i].label;
        return items;
    }

    private static int opItemIndex(Constraint c) {
        if (c.isRange()) return SCALAR_OPS.length + (c.isLoInclusive() ? 2 : 0) + (c.isHiInclusive() ? 1 : 0);
        for (int i = 0; i < SCALAR_OPS.length; i++) if (SCALAR_OPS[i] == c.getOp()) return i;
        return 0;
    }

    private static final String[] DF_OP_ITEMS = {"=", ">=", "<=", "[ ]"};
    private static final Constraint.Op[] DF_OPS =
            {Constraint.Op.EQ, Constraint.Op.GE, Constraint.Op.LE, Constraint.Op.IN};

    private static int dfOpItemIndex(Constraint c) {
        for (int i = 0; i < DF_OPS.length; i++) if (DF_OPS[i] == c.getOp()) return i;
        return 0;
    }

    private static String dfTooltip(Constraint c) {
        if (c.isRange()) {
            return "dF in [lo, hi]: the turn on this tick stays between lo and hi degrees (positive is the"
                    + " increasing way, right). A range wider than 180 degrees is cut by the same amount at"
                    + " both ends until it is 180 wide. On Tick 1 it is measured from the start facing.";
        }
        if (c.isDirectionalDf()) {
            return (c.getOp() == Constraint.Op.GE
                    ? "dF >= v: the facing turns the increasing way (right) by at least v degrees on this tick,"
                    : "dF <= v: the facing turns the decreasing way (left) by at least -v degrees on this tick,")
                    + " never back. 0 forbids any turn the other way; put one on every tick of a"
                    + " section to forbid a turn-out there (the row context menu does that for the selection)."
                    + " On Tick 1 it is measured from the start facing.";
        }
        return "dF = v: the facing turns by exactly v degrees on this tick (positive is the increasing way,"
                + " right). 0 holds the facing of the previous tick (on Tick 1 the start facing is solved for"
                + " and Apply moves it). Pick >= or <= to only allow a turn one way, or the range to keep"
                + " the turn between two values.";
    }

    public AngleSolverTable(AngleSolverState state, Settings settings, SelectionManager selection,
                            ConstraintSelection constraintSelection, IntSupplier rowCount) {
        this.state = state;
        this.settings = settings;
        this.selection = selection;
        this.constraintSelection = constraintSelection;
        this.rowCount = rowCount;
    }

    private static final String ROUTE_START_FLAG = "Start";
    private static final String ROUTE_END_FLAG = "End";
    private static final String ROUTE_GOAL_FLAG = "Goal";
    private static final String ROUTE_GOAL_TICK = "...";
    private java.util.function.IntPredicate routeGoalRow;
    private RouteMarks routeMarks;
    private boolean constraintsShown;

    public interface RouteMarks {
        boolean shown();

        int start();

        int end();
    }

    public void setRouteMarks(RouteMarks routeMarks) {
        this.routeMarks = routeMarks;
    }

    private boolean inRoute(int rowIndex) {
        return routeMarks != null && routeMarks.shown() && rowIndex >= routeMarks.start() && rowIndex <= Math.max(routeMarks.start(), routeMarks.end());
    }

    public void setRouteGoalRow(java.util.function.IntPredicate routeGoalRow) {
        this.routeGoalRow = routeGoalRow;
    }

    public boolean isActive() {
        return settings.viewAngleSolver || settings.viewRoute || settings.showConstraints && constraintsShown;
    }

    public void onClientTick() {
        latchConstraints();
        if (isActive()) state.clampTicks(Math.max(1, rowCount.getAsInt()));
    }

    public void onTasReplaced() {
        constraintsShown = false;
        latchConstraints();
    }

    private void latchConstraints() {
        constraintsShown = settings.showConstraints && (constraintsShown || rowCount.getAsInt() > 0 && state.hasConstraints());
    }

    public boolean offersObjectiveTick() {
        return isActive() && state.isCustomAngle();
    }

    public boolean isObjectiveTick(int tick) {
        return state.hasObjectiveTick() && state.getObjectiveTick() == tick;
    }

    public void setObjectiveTick(int tick) {
        if (tick >= rowCount.getAsInt()) return;
        if (tick < 0 || tick == state.getLandingTick()) state.clearObjectiveTick();
        else state.setObjectiveTick(tick);
    }

    public void setConstraintDeleteHandlers(IntSupplier count, Runnable delete) {
        this.countSelectedConstraints = count;
        this.deleteSelectedConstraints = delete;
    }

    public void setYawDirection(Collection<Integer> rows, Constraint.Op op) {
        for (int tick : rows) {
            if (tick < 0 || tick >= rowCount.getAsInt()) continue;
            List<Constraint> list = state.tickConstraints(tick).getConstraints();
            list.removeIf(c -> c.getField() == Constraint.Field.DF);
            if (op != null) list.add(Constraint.scalar(Constraint.Field.DF, op, 0.0));
        }
        clearConstraintSelection();
    }

    public boolean anyYawDirection(Collection<Integer> rows) {
        for (int tick : rows) {
            TickConstraints tc = state.tickConstraintsOrNull(tick);
            if (tc == null) continue;
            for (Constraint c : tc.getConstraints()) if (c.getField() == Constraint.Field.DF) return true;
        }
        return false;
    }

    // ---- row-edit forwarding (gh-89): InputOverlay reports row edits so the per-tick solver data
    // (constraints, overrides, start/landing) follows its rows. Plain delegates to the model.

    public void onRowsInserted(int index, int count, int rowCount) {
        state.onRowsInserted(index, count, rowCount);
        rowContentH.clear();
    }

    public TickConstraints snapshotTick(int row) {
        TickConstraints tc = state.tickConstraintsOrNull(row);
        return tc != null ? tc.copy() : null;
    }

    public void applyTickSnapshot(int row, TickConstraints snapshot) {
        if (snapshot == null) return;
        TickConstraints dst = state.tickConstraints(row);
        for (Constraint c : snapshot.getConstraints()) {
            dst.getConstraints().add(c.copy());
        }
        dst.getOverride().copyFrom(snapshot.getOverride());
    }

    public void onRowsRemoved(java.util.List<Integer> descendingIndices) {
        state.onRowsRemoved(descendingIndices);
        rowContentH.clear();
    }

    public void onRowMoved(int from, int to) {
        state.onRowMoved(from, to);
        rowContentH.clear();
        expandedRow = AngleSolverState.mapRowMove(expandedRow, from, to);
        measuredTick = AngleSolverState.mapRowMove(measuredTick, from, to);
        constraintSelection.remapTick(t -> AngleSolverState.mapRowMove(t, from, to));
        selectedStateTick = AngleSolverState.mapRowMove(selectedStateTick, from, to);
    }

    public void onRowDuplicated(int sourceIndex) {
        state.onRowDuplicated(sourceIndex);
        rowContentH.clear();
    }


    public String constraintsColumnHeaderLabel() {
        return "Constraints";
    }

    public String stateColumnHeaderLabel() {
        return "State";
    }

    public float minConstraintsColumnWidth() {
        return 150f * ThemeManager.uiScale();
    }

    public float minStateColumnWidth() {
        return 120f * ThemeManager.uiScale();
    }

    public float gutterExtraWidth() {
        return 34f * ThemeManager.uiScale();
    }

    public boolean isExpanded(int rowIndex) {
        return expandedRow == rowIndex;
    }

    /** Grown height of this row from the prior frame's chip layout, floored at the single-line base. */
    public float rowHeight(int rowIndex, float baseRowH) {
        if (rowContentH.isEmpty()) return baseRowH;
        Float h = rowContentH.get(rowIndex);
        return (h == null || h < baseRowH) ? baseRowH : h;
    }

    public boolean hasTallRows() {
        return !rowContentH.isEmpty();
    }

    public NavigableMap<Integer, Float> tallRows() {
        return rowContentH;
    }

    public void clearRowHeights() {
        rowContentH.clear();
    }

    public int expandedRow() {
        return expandedRow;
    }

    private void toggleExpanded(int rowIndex) {
        expandedRow = (expandedRow == rowIndex) ? -1 : rowIndex;
    }

    public float gutterMinX() { return gMinX; }
    public float gutterMinY() { return gMinY; }
    public float gutterMaxX() { return gMaxX; }
    public float gutterMaxY() { return gMaxY; }

    // ---- per-frame drag lifecycle ----------------------------------------------

    public void beginRows() {
        if (!constraintCellRects.isEmpty()) constraintCellRects.clear();
        if (!stateCellRects.isEmpty()) stateCellRects.clear();
    }

    public void beginRows(float viewMinX, float viewMinY, float viewMaxX, float viewMaxY) {
        beginRows();
        this.viewMinX = viewMinX;
        this.viewMinY = viewMinY;
        this.viewMaxX = viewMaxX;
        this.viewMaxY = viewMaxY;
    }

    public void endRows() {
        if (deferredAction != null) {
            deferredAction.run();
            deferredAction = null;
        }
        if (!dragging) {
            dropTick = -1;
            return;
        }
        dragAlt = ImGui.getIO().getKeyAlt();
        ImVec2 mouse = ImGui.getMousePos();
        Map<Integer, float[]> targets = dragKind == DragKind.CONSTRAINT ? constraintCellRects : stateCellRects;
        int hover = tickAtIn(targets, mouse.x, mouse.y);
        dropTick = hover;
        drawGhost(hover);
        if (ImGui.isMouseReleased(0)) {
            if (hover >= 0) applyDrop(hover);
            dragging = false;
            dragTick = -1;
            dragIndex = -1;
            dragPotion = null;
            dropTick = -1;
        }
    }

    private void applyDrop(int hover) {
        if (dragKind == DragKind.CONSTRAINT) {
            if (dragAlt) {
                state.copyConstraint(dragTick, dragIndex, hover);
            } else if (hover != dragTick) {
                state.moveConstraint(dragTick, dragIndex, hover);
                clearConstraintSelection();
            }
            return;
        }
        if (hover == dragTick && !dragAlt) return;
        StateOverride src = state.tickConstraints(dragTick).getOverride();
        StateOverride dst = state.tickConstraints(hover).getOverride();
        switch (dragKind) {
            case STATE_INPUTS:
                dst.setInputs(src.getInputs());
                if (!dragAlt) src.clearInputs();
                break;
            case STATE_SPRINT:
                dst.setSprint(src.getSprint());
                if (!dragAlt) src.clearSprint();
                break;
            case STATE_SLIP:
                dst.setSlipperiness(src.getSlipperiness());
                if (!dragAlt) src.clearSlipperiness();
                break;
            case STATE_MEDIUM:
                if (src.overridesMedium()) {
                    dst.setMedium(src.getMedium());
                    dst.setSoulsandCells(src.getSoulsandCells());
                }
                dst.setFlowVector(src.getFlowVector());
                if (!dragAlt) {
                    src.clearMedium();
                    src.clearFlow();
                }
                break;
            case STATE_DAMAGE:
                dst.setDamage(true);
                if (!dragAlt) src.clearDamage();
                break;
            case STATE_ADD: {
                PotionDose srcDose = src.findAdded(dragPotion);
                int lvl = srcDose != null ? srcDose.level : 1;
                PotionDose dstDose = dst.findAdded(dragPotion);
                if (dstDose == null) dst.getAdded().add(new PotionDose(dragPotion, lvl));
                else dstDose.level = lvl;
                if (!dragAlt) src.removeAdded(dragPotion);
                break;
            }
            case STATE_REMOVE:
                dst.getRemoved().add(dragPotion);
                if (!dragAlt) src.getRemoved().remove(dragPotion);
                break;
            default:
                break;
        }
    }

    private static int tickAtIn(Map<Integer, float[]> rects, float x, float y) {
        for (Map.Entry<Integer, float[]> e : rects.entrySet()) {
            float[] r = e.getValue();
            if (x >= r[0] && x <= r[2] && y >= r[1] && y <= r[3]) return e.getKey();
        }
        return -1;
    }

    private void drawGhost(int hover) {
        ImDrawList dl = ImGui.getForegroundDrawList();
        ImVec2 m = ImGui.getMousePos();
        float s = ThemeManager.uiScale();
        String tail = (hover >= 0)
                ? (dragAlt ? "  copy -> T" + (hover + 1) : "  move -> T" + (hover + 1))
                : "";
        float pad = 6f * s;
        float labelW = ImGui.calcTextSize(dragLabel).x;
        float tailW = ImGui.calcTextSize(tail).x;
        float h = ImGui.getFrameHeight();
        float x = m.x + 12f * s;
        float y = m.y + 4f * s;
        float w = pad + labelW + tailW + pad;
        boolean stateDrag = dragKind != DragKind.CONSTRAINT;
        int family = stateDrag ? ThemeManager.peachColor() : ThemeManager.accentColor();
        dl.addRectFilled(x, y, x + w, y + h, ThemeManager.panelColor(), ChipFlow.CHIP_ROUNDING * s);
        dl.addRect(x, y, x + w, y + h, family, ChipFlow.CHIP_ROUNDING * s, 0, 1f);
        float ty = y + (h - ImGui.getFontSize()) * 0.5f;
        dl.addText(x + pad, ty, ThemeManager.textColor(), dragLabel);
        dl.addText(x + pad + labelW, ty, dragAlt ? ThemeManager.okColor() : family, tail);
    }

    // ---- gutter (chevron + flag + number + selection) --------------------------

    public void renderGutter(int rowIndex, float rowH, BooleanSupplier selectableHook) {
        ThemeManager.tableLeftmostCellPad();
        ImVec2 origin = ImGui.getCursorScreenPos();
        float s = ThemeManager.uiScale();

        // A fixed-height item advances the table cell by size + ItemSpacing.y, which becomes the row height.
        // Subtract the spacing so the gutter lands the row on exactly rowH (else it inflates by ItemSpacing.y).
        float itemSpacingY = ImGui.getStyle().getItemSpacing().y;
        float gutterItemH = rowH - itemSpacingY;

        boolean sel = selection.isSelected(rowIndex + 1);
        int flags = ImGuiSelectableFlags.SpanAllColumns | ImGuiSelectableFlags.AllowItemOverlap;
        boolean clicked = ThemeManager.rightAlignedSelectable("row" + rowIndex, "", sel, flags, 0f, gutterItemH);
        ImVec2 selMin = ImGui.getItemRectMin();
        ImVec2 selMax = ImGui.getItemRectMax();
        float cellPadY = ImGui.getStyle().getCellPadding().y;
        // Cell content is inset by cellPadY top and bottom, so glyphs center within this, not rowH.
        float centerH = rowH - 2f * cellPadY;
        gMinX = selMin.x;
        gMinY = selMin.y - cellPadY;
        gMaxX = selMax.x;
        gMaxY = gMinY + rowH;
        // Row drag-drop must attach to the selectable (ImGui targets the last item), so the hook
        // runs here, before the chevron becomes the last item (gh-119).
        boolean clickConsumed = selectableHook != null && selectableHook.getAsBoolean();
        if (clicked && !clickConsumed) {
            selection.handleClick(rowIndex + 1);
            constraintSelection.clear();
        }

        ImDrawList dl = ImGui.getWindowDrawList();
        float chevW = 12f * s;
        float cy = origin.y + centerH * 0.5f;
        ImGui.setCursorScreenPos(origin.x, origin.y);
        boolean chevClicked = ImGui.invisibleButton("chev" + rowIndex, chevW, gutterItemH);
        boolean open = isExpanded(rowIndex);
        int chevCol = open ? ThemeManager.accentColor() : ThemeManager.textDimColor();
        if (open) SolverWidgets.triangleDown(dl, origin.x + chevW * 0.5f, cy, 3.3f * s, chevCol);
        else SolverWidgets.triangleRight(dl, origin.x + chevW * 0.5f, cy, 3.3f * s, chevCol);
        if (chevClicked) toggleExpanded(rowIndex);

        float x = origin.x + chevW;
        boolean routeGoal = routeGoalRow != null && routeGoalRow.test(rowIndex);
        if (routeGoal) x = drawFlag(dl, x, origin.y, centerH, ROUTE_GOAL_FLAG, ThemeManager.accentColor());
        else if (inRoute(rowIndex) && rowIndex == routeMarks.start()) x = drawFlag(dl, x, origin.y, centerH, ROUTE_START_FLAG, ThemeManager.accentColor());
        else if (inRoute(rowIndex) && rowIndex == routeMarks.end()) x = drawFlag(dl, x, origin.y, centerH, ROUTE_END_FLAG, ThemeManager.accentColor());
        else if (state.isStart(rowIndex)) x = drawFlag(dl, x, origin.y, centerH, "S", ThemeManager.okColor());
        else if (state.isLanding(rowIndex)) x = drawFlag(dl, x, origin.y, centerH, "G", ThemeManager.dangerColor());

        float ty = origin.y + (centerH - ImGui.getFontSize()) * 0.5f;
        dl.addText(x + 4f * s, ty, ThemeManager.textMutedColor(), routeGoal ? ROUTE_GOAL_TICK : String.valueOf(rowIndex + 1));
    }

    private float drawFlag(ImDrawList dl, float x, float top, float rowH, String letter, int color) {
        float s = ThemeManager.uiScale();
        float pad = 3f * s;
        float fontH = ImGui.getFontSize();
        float bw = ImGui.calcTextSize(letter).x + 2f * pad;
        float bh = fontH + pad;
        float by = top + (rowH - bh) * 0.5f;
        dl.addRectFilled(x, by, x + bw, by + bh, color, 2f * s);
        dl.addText(x + pad, by + (bh - fontH) * 0.5f, ThemeManager.bgDarkColor(), letter);
        return x + bw + 4f * s;
    }

    public void drawStartLandingInset(int rowIndex, float minX, float minY, float maxX, float maxY) {
        int col;
        if (inRoute(rowIndex)) col = ThemeManager.accentColor();
        else if (state.isStart(rowIndex)) col = ThemeManager.okColor();
        else if (state.isLanding(rowIndex)) col = ThemeManager.dangerColor();
        else return;
        float s = ThemeManager.uiScale();
        float barMaxX = minX + 3f * s;
        float clipMinX = Math.max(minX, viewMinX);
        float clipMinY = Math.max(minY, viewMinY);
        float clipMaxX = Math.min(barMaxX, viewMaxX);
        float clipMaxY = Math.min(maxY, viewMaxY);
        if (clipMaxX <= clipMinX || clipMaxY <= clipMinY) return;
        // This draws after all columns, when the active clip rect is the last (narrow) column; on a scrollable
        // table that clip would cull this far-left bar. Scope the draw to its own rect so it always shows.
        ImDrawList dl = ImGui.getWindowDrawList();
        dl.pushClipRect(clipMinX, clipMinY, clipMaxX, clipMaxY, false);
        dl.addRectFilled(minX, minY, barMaxX, maxY, col);
        dl.popClipRect();
    }

    // ---- constraints / state cell ----------------------------------------------

    // grownRowH is the row's full rendered height (last frame's wrapped content). The drop target rect and
    // drop highlight use it so they span the whole multi-line row, not just this cell's own content line.
    private static final class ConstraintChipMeasure {
        final String field;
        final String op;
        final String val;
        final float fieldW;
        final float opW;
        final float valW;
        final float totalW;

        ConstraintChipMeasure(String field, String op, String val, float fieldW, float opW, float valW, float totalW) {
            this.field = field;
            this.op = op;
            this.val = val;
            this.fieldW = fieldW;
            this.opW = opW;
            this.valW = valW;
            this.totalW = totalW;
        }
    }

    public void renderConstraintsCell(int rowIndex, float grownRowH) {
        ImVec2 origin = ImGui.getCursorScreenPos();
        float cellW = ImGui.getContentRegionAvail().x;
        float baseRowH = ThemeManager.tableRowHeight();

        TickConstraints tc = state.tickConstraintsOrNull(rowIndex);
        final List<Constraint> raw = tc == null ? null : tc.getConstraints();
        if (raw == null || raw.isEmpty()) {
            if (dragging) constraintCellRects.put(rowIndex, cellRect(origin, cellW, grownRowH));
            rowContentH.remove(rowIndex);
            drawDropHighlight(rowIndex, origin, cellW, grownRowH, true);
            return;
        }
        final List<Constraint> list = new ArrayList<>(raw);

        int n = list.size();
        float s = ThemeManager.uiScale();
        float pad = ChipFlow.CHIP_PAD * s;
        float gap = ChipFlow.CHIP_GAP * s;
        float grip = SolverWidgets.gripWidth();
        final ConstraintChipMeasure[] measured = new ConstraintChipMeasure[n];
        float[] chipW = new float[n];
        for (int i = 0; i < n; i++) {
            Constraint c = list.get(i);
            String field = ConstraintText.fieldLabel(c);
            String op = c.isRange() ? "" : c.getOp().glyph;
            String val = ConstraintText.chip(c);
            Fonts.pushBold();
            float fieldW = ImGui.calcTextSize(field).x;
            Fonts.popBold();
            float opW = op.isEmpty() ? 0f : ImGui.calcTextSize(op).x;
            float valW = ImGui.calcTextSize(val).x;
            float totalW = pad + grip + gap + fieldW + gap + (op.isEmpty() ? 0f : opW + gap) + valW + pad;
            measured[i] = new ConstraintChipMeasure(field, op, val, fieldW, opW, valW, totalW);
            chipW[i] = totalW;
        }
        ChipFlow.Layout layout = ChipFlow.compute(cellW, baseRowH, chipW);

        if (dragging) constraintCellRects.put(rowIndex, cellRect(origin, cellW, grownRowH));
        if (layout.cellH > baseRowH + 0.5f) {
            rowContentH.put(rowIndex, layout.cellH);
        } else {
            rowContentH.remove(rowIndex);
        }
        drawDropHighlight(rowIndex, origin, cellW, grownRowH, true);
        ChipFlow.place(origin, cellW, grownRowH, layout, i -> renderConstraintChip(rowIndex, i, list.get(i), measured[i]));
    }

    public void renderStateCell(int rowIndex, float grownRowH) {
        ImVec2 origin = ImGui.getCursorScreenPos();
        float cellW = ImGui.getContentRegionAvail().x;
        float baseRowH = ThemeManager.tableRowHeight();

        TickConstraints tc = state.tickConstraintsOrNull(rowIndex);
        StateOverride ov = tc == null ? null : tc.getOverride();
        if (ov == null || ov.isEmpty()) {
            if (dragging) stateCellRects.put(rowIndex, cellRect(origin, cellW, grownRowH));
            drawDropHighlight(rowIndex, origin, cellW, grownRowH, false);
            return;
        }

        final List<StateChipSpec> specs = collectStateChips(ov);
        int n = specs.size();
        float s = ThemeManager.uiScale();
        float pad = ChipFlow.CHIP_PAD * s;
        float gap = ChipFlow.CHIP_GAP * s;
        float grip = SolverWidgets.gripWidth();
        float[] chipW = new float[n];
        for (int i = 0; i < n; i++) {
            StateChipSpec sp = specs.get(i);
            sp.keyW = ImGui.calcTextSize(sp.key).x;
            Fonts.pushBold();
            sp.valW = ImGui.calcTextSize(sp.value).x;
            Fonts.popBold();
            sp.totalW = pad + grip + gap + sp.keyW + gap + sp.valW + pad;
            chipW[i] = sp.totalW;
        }
        ChipFlow.Layout layout = ChipFlow.compute(cellW, baseRowH, chipW);

        if (dragging) stateCellRects.put(rowIndex, cellRect(origin, cellW, grownRowH));
        mergeRowContentHeight(rowIndex, layout.cellH, baseRowH);
        drawDropHighlight(rowIndex, origin, cellW, grownRowH, false);
        ChipFlow.place(origin, cellW, grownRowH, layout, i -> {
            StateChipSpec sp = specs.get(i);
            stateChip(rowIndex, sp);
        });
    }

    private void mergeRowContentHeight(int rowIndex, float cellH, float baseRowH) {
        if (cellH <= baseRowH + 0.5f) return;
        Float cur = rowContentH.get(rowIndex);
        if (cur == null || cellH > cur) {
            rowContentH.put(rowIndex, cellH);
        }
    }

    // Full cell rect (origin is the cell's content top-left, inset by cell padding): grow back out by the
    // padding so the drop hitbox and its highlight span the whole cell edge-to-edge and top-to-bottom.
    private float[] cellRect(ImVec2 origin, float cellW, float grownRowH) {
        float padX = ImGui.getStyle().getCellPadding().x;
        float padY = ImGui.getStyle().getCellPadding().y;
        float x0 = origin.x - padX;
        float y0 = origin.y - padY;
        return new float[]{x0, y0, origin.x + cellW + padX, y0 + grownRowH};
    }

    private void drawDropHighlight(int rowIndex, ImVec2 origin, float cellW, float grownRowH, boolean constraintColumn) {
        if (!dragging || dropTick != rowIndex) return;
        if (constraintColumn != (dragKind == DragKind.CONSTRAINT)) return;
        float[] r = cellRect(origin, cellW, grownRowH);
        int fill = constraintColumn ? ThemeManager.accentTintColor(0.16f) : ThemeManager.peachTintColor(0.16f);
        int border = constraintColumn ? ThemeManager.accentColor() : ThemeManager.peachColor();
        ImDrawList dl = ImGui.getWindowDrawList();
        dl.addRectFilled(r[0], r[1], r[2], r[3], fill, 0f);
        dl.addRect(r[0], r[1], r[2], r[3], border, 0f, 0, 1f);
    }

    // ---- chip layout: wrap onto new lines and center each line in the cell -------

    private static String constraintDragLabel(Constraint c) {
        String op = c.isRange() ? "" : c.getOp().glyph;
        return ConstraintText.fieldLabel(c) + (op.isEmpty() ? " " : " " + op + " ") + ConstraintText.chip(c);
    }

    private void renderConstraintChip(int tick, int index, Constraint c, ConstraintChipMeasure m) {
        float s = ThemeManager.uiScale();
        float h = ImGui.getFrameHeight();
        ImDrawList dl = ImGui.getWindowDrawList();

        String field = m.field;
        String op = m.op;
        String val = m.val;
        float pad = ChipFlow.CHIP_PAD * s;
        float gap = ChipFlow.CHIP_GAP * s;
        float grip = SolverWidgets.gripWidth();
        float fieldW = m.fieldW;
        float valW = m.valW;
        float w = m.totalW;

        ImGui.invisibleButton("chip" + tick + "_" + index, w, h);
        ImVec2 mn = ImGui.getItemRectMin();
        ImVec2 mx = ImGui.getItemRectMax();
        boolean hover = ImGui.isItemHovered();
        boolean selected = constraintSelection.highlights(tick, index, selection);

        boolean off = !c.isEnabled();
        ChipFlow.dropShadow(dl, mn, mx);
        int fill = off ? ThemeManager.bgTintColor(0.25f) : ThemeManager.accentTintColor(selected ? 0.22f : 0.12f);
        int border = off ? ThemeManager.textDimColor()
                : (hover || selected) ? ThemeManager.accentColor() : ThemeManager.accentTintColor(0.55f);
        ChipFlow.body(dl, mn, mx, fill, border, selected ? 1.5f : 1f);

        float cy = mn.y + h * 0.5f;
        float ty = mn.y + (h - ImGui.getFontSize()) * 0.5f;
        float x = mn.x + pad;
        SolverWidgets.gripDots(dl, x + s, cy, ThemeManager.textDimColor());
        x += grip + gap;
        float textStart = x;
        Fonts.pushBold();
        dl.addText(x, ty, off ? ThemeManager.textDimColor() : ThemeManager.accentColor(), field);
        Fonts.popBold();
        x += fieldW + gap;
        if (!op.isEmpty()) {
            dl.addText(x, ty, off ? ThemeManager.textDimColor() : ThemeManager.textMutedColor(), op);
            x += m.opW + gap;
        }
        dl.addText(x, ty, off ? ThemeManager.textDimColor() : ThemeManager.textColor(), val);
        if (off) dl.addLine(textStart, cy, x + valW, cy, ThemeManager.textDimColor(), 1f * s);

        boolean isSource = dragging && dragTick == tick && dragIndex == index;
        if (isSource) ChipFlow.dimSource(dl, mn, mx);

        if (!dragging && ImGui.isItemActive() && ImGui.isMouseDragging(0)) {
            dragging = true;
            dragKind = DragKind.CONSTRAINT;
            dragTick = tick;
            dragIndex = index;
            dragPotion = null;
            dragLabel = constraintDragLabel(c);
        }

        // A plain click (pressed and released on the chip without dragging) opens the tick and selects it.
        if (!dragging && ImGui.isItemDeactivated()) {
            expandedRow = tick;
            constraintSelection.focusOne(tick, index);
            selection.handleClick(tick + 1);
            clearStateSelection();
        }

        if (ImGui.isItemClicked(2)) {
            deferredAction = () -> {
                state.deleteConstraint(tick, index);
                clearConstraintSelection();
            };
        }

        if (ImGui.beginPopupContextItem("chipctx" + tick + "_" + index)) {
            renderChipMenu(tick, index);
            ImGui.endPopup();
        }
    }

    private void renderChipMenu(int tick, int index) {
        Constraint c = state.tickConstraints(tick).getConstraints().get(index);
        int bulk = selectedConstraintCountIncluding(tick, index);
        String toggleLabel = c.isEnabled() ? "Disable" : "Enable";
        String duplicateLabel = "Duplicate here";
        String deleteLabel = bulk > 1 ? "Delete " + bulk + " constraints (X)" : "Delete";
        float width = Math.max(Controls.buttonWidth(toggleLabel),
                Math.max(Controls.buttonWidth(duplicateLabel), Controls.buttonWidth(deleteLabel)));
        width = Math.max(width, ImGui.getContentRegionAvail().x);
        if (Controls.secondaryButton(toggleLabel, width)) {
            c.setEnabled(!c.isEnabled());
            ImGui.closeCurrentPopup();
        }
        if (Controls.secondaryButton(duplicateLabel, width)) {
            state.duplicateConstraint(tick, index);
            ImGui.closeCurrentPopup();
        }
        ThemeManager.paddedSeparator();
        if (Controls.dangerButton(deleteLabel, width)) {
            if (bulk > 1) {
                deleteSelectedConstraints.run();
            } else {
                state.deleteConstraint(tick, index);
            }
            clearConstraintSelection();
            ImGui.closeCurrentPopup();
        }
    }

    private int selectedConstraintCountIncluding(int tick, int index) {
        if (countSelectedConstraints == null || deleteSelectedConstraints == null) return 0;
        if (!constraintSelection.highlights(tick, index, selection)) return 0;
        return countSelectedConstraints.getAsInt();
    }

    private static final class StateChipSpec {
        final DragKind kind;
        final Potion potion;
        final String key;
        final String value;
        final boolean struck;
        float keyW;
        float valW;
        float totalW;

        StateChipSpec(DragKind kind, Potion potion, String key, String value, boolean struck) {
            this.kind = kind;
            this.potion = potion;
            this.key = key;
            this.value = value;
            this.struck = struck;
        }
    }

    private List<StateChipSpec> collectStateChips(StateOverride ov) {
        List<StateChipSpec> specs = new ArrayList<>();
        if (ov.overridesInputs()) {
            specs.add(new StateChipSpec(DragKind.STATE_INPUTS, null, "Inputs", ov.getInputs().label, false));
        }
        if (ov.overridesSprint()) {
            specs.add(new StateChipSpec(DragKind.STATE_SPRINT, null, "Sprint", ov.getSprint().label, false));
        }
        if (ov.overridesSlipperiness()) {
            specs.add(new StateChipSpec(DragKind.STATE_SLIP, null, "Slip", ov.getSlipperiness().label, false));
        }
        if (ov.overridesMedium()) {
            String mediumLabel = ov.getMedium() == Medium.SOULSAND && ov.getSoulsandCells() > 1
                    ? ov.getMedium().label + " x" + ov.getSoulsandCells()
                    : ov.overridesFlow() ? ov.getMedium().label + " " + ov.getFlow().label
                    : ov.getMedium().label;
            specs.add(new StateChipSpec(DragKind.STATE_MEDIUM, null, "Medium", mediumLabel, false));
        } else if (ov.overridesFlow()) {
            specs.add(new StateChipSpec(DragKind.STATE_MEDIUM, null, "Medium", "Flow " + ov.getFlow().label, false));
        }
        if (ov.overridesDamage()) {
            specs.add(new StateChipSpec(DragKind.STATE_DAMAGE, null, "Damage", "Fall", false));
        }
        for (PotionDose d : ov.getAdded()) {
            specs.add(new StateChipSpec(DragKind.STATE_ADD, d.potion, "Potion", "+" + d.potion.label + amp(d.level), false));
        }
        for (Potion p : ov.getRemoved()) {
            specs.add(new StateChipSpec(DragKind.STATE_REMOVE, p, "Potion", p.label, true));
        }
        return specs;
    }

    private void stateChip(int tick, StateChipSpec sp) {
        DragKind kind = sp.kind;
        Potion potion = sp.potion;
        String key = sp.key;
        String value = sp.value;
        boolean struck = sp.struck;
        float s = ThemeManager.uiScale();
        float h = ImGui.getFrameHeight();
        ImDrawList dl = ImGui.getWindowDrawList();
        float pad = ChipFlow.CHIP_PAD * s;
        float gap = ChipFlow.CHIP_GAP * s;
        float grip = SolverWidgets.gripWidth();
        float keyW = sp.keyW;
        float valW = sp.valW;
        float w = sp.totalW;

        String id = "schip" + tick + "_" + kind.name() + (potion == null ? "" : potion.name());
        ImGui.invisibleButton(id, w, h);
        ImVec2 mn = ImGui.getItemRectMin();
        ImVec2 mx = ImGui.getItemRectMax();
        boolean hover = ImGui.isItemHovered();
        boolean selected = isStateSelected(tick, kind, potion);

        ChipFlow.dropShadow(dl, mn, mx);
        ChipFlow.body(dl, mn, mx, ThemeManager.peachTintColor(selected ? 0.22f : 0.12f),
                (hover || selected) ? ThemeManager.peachColor() : ThemeManager.peachTintColor(0.55f), selected ? 1.5f : 1f);

        float cy = mn.y + h * 0.5f;
        float ty = mn.y + (h - ImGui.getFontSize()) * 0.5f;
        float x = mn.x + pad;
        SolverWidgets.gripDots(dl, x + s, cy, ThemeManager.textDimColor());
        x += grip + gap;
        dl.addText(x, ty, ThemeManager.textMutedColor(), key);
        x += keyW + gap;
        Fonts.pushBold();
        dl.addText(x, ty, struck ? ThemeManager.textDimColor() : ThemeManager.peachColor(), value);
        Fonts.popBold();
        if (struck) dl.addLine(x, cy, x + valW, cy, ThemeManager.textDimColor(), 1f);

        boolean isSource = dragging && dragKind == kind && dragTick == tick && dragPotion == potion;
        if (isSource) ChipFlow.dimSource(dl, mn, mx);

        if (!dragging && ImGui.isItemActive() && ImGui.isMouseDragging(0)) {
            dragging = true;
            dragKind = kind;
            dragTick = tick;
            dragIndex = -1;
            dragPotion = potion;
            dragLabel = key + " " + value;
        }

        if (!dragging && ImGui.isItemDeactivated()) {
            expandedRow = tick;
            selectedStateTick = tick;
            selectedStateKind = kind;
            selectedStatePotion = potion;
            clearConstraintSelection();
        }

        if (ImGui.isItemClicked(2)) {
            deferredAction = () -> {
                StateOverride ov = state.tickConstraints(tick).getOverride();
                if (ov != null) {
                    switch (kind) {
                        case STATE_INPUTS: ov.clearInputs(); break;
                        case STATE_SPRINT: ov.clearSprint(); break;
                        case STATE_SLIP: ov.clearSlipperiness(); break;
                        case STATE_MEDIUM:
                            ov.clearMedium();
                            ov.clearFlow();
                            break;
                        case STATE_DAMAGE: ov.clearDamage(); break;
                        case STATE_ADD: ov.removeAdded(potion); break;
                        case STATE_REMOVE: ov.getRemoved().remove(potion); break;
                        default: break;
                    }
                }
                clearStateSelection();
            };
        }
    }

    private boolean isStateSelected(int tick, DragKind kind, Potion potion) {
        return selectedStateTick == tick && selectedStateKind == kind && selectedStatePotion == potion;
    }

    private void clearStateSelection() {
        selectedStateTick = -1;
        selectedStateKind = null;
        selectedStatePotion = null;
    }

    private void clearConstraintSelection() {
        constraintSelection.clear();
    }

    // ---- editor drawer ----------------------------------------------------------

    private float drawerHeight(int tick) {
        float s = ThemeManager.uiScale();
        float fhs = ImGui.getFrameHeightWithSpacing();
        float inputRow = fhs + 8f * s; // table rows push framePadding.y from XXS(2) to BUTTON_PAD_Y(6)
        float spacing = ThemeManager.SM * s;
        float sectionHead = 2f * spacing + fhs; // sectionSpacing + title + separator
        TickConstraints tc = state.tickConstraintsOrNull(tick);
        int cn = tc == null ? 0 : tc.getConstraints().size();
        int potions = tc == null ? 0 : tc.getOverride().getAdded().size();
        int sandRow = tc != null && tc.getOverride().getMedium() == Medium.SOULSAND ? 1 : 0;
        float pad = 2f * ThemeManager.LG * s; // child top + bottom window padding
        float stateRows = (5f + sandRow + potions + 1f) * inputRow;  // Inputs, Sprint, Slipperiness, Medium, Damage, doses, + add
        float constraintRows = (cn + 1f) * inputRow;        // constraint rows + add button
        return pad
                + sectionHead + stateRows
                + sectionHead + constraintRows
                + fhs; // slack
    }

    // The drawer child's own draw list, carried out so InputOverlay draws its rail/shadow decorations into this window.
    private ImDrawList drawerDrawList;

    public ImDrawList drawerDrawList() {
        return drawerDrawList;
    }

    public void renderDrawer(int tick, float width) {
        float s = ThemeManager.uiScale();
        float pad = ThemeManager.LG * s;
        // The estimate seeds the first frame; thereafter the measured content height sizes the child exactly.
        float h = (measuredTick == tick && measuredContentH > 0f) ? measuredContentH : drawerHeight(tick);

        ThemeManager.pushDrawerChildBg();
        ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0f, 0f);
        ImGui.beginChild("##solver_drawer", width, h, false, ImGuiWindowFlags.NoScrollbar);

        // Explicit symmetric padding: an inset, transparent inner pane. WindowPadding alone wasn't holding
        // the stretch-column editor tables off the colored edges, so the inner child physically narrows the
        // content region on every side (headers, separators and tables included).
        ImGui.setCursorPos(pad, pad);
        ImGui.pushStyleColor(ImGuiCol.ChildBg, 0f, 0f, 0f, 0f);
        ImGui.beginChild("##solver_drawer_body", width - 2f * pad, h - 2f * pad, false, ImGuiWindowFlags.NoScrollbar);

        sectionHeader("State");
        renderOverrideEditor(tick);

        ThemeManager.sectionSpacing();
        sectionHeader("Constraints");
        renderConstraintEditor(tick);

        float spacingY = ImGui.getStyle().getItemSpacing().y;
        float bodyH = ImGui.getCursorPosY() - spacingY; // inner pane has zero padding, so this is the bare content height

        ImGui.endChild();
        ImGui.popStyleColor();
        drawerDrawList = ImGui.getWindowDrawList();
        ImGui.endChild();
        ImGui.popStyleVar();
        ThemeManager.popDrawerChildBg();

        measuredContentH = bodyH + 2f * pad;
        measuredTick = tick;
    }

    private void sectionHeader(String title) {
        ImGui.textDisabled(title);
        ThemeManager.bottomPaddedSeparator();
    }

    // ---- constraint editor (aligned table: grip | field | op | value | x) ------

    private void renderConstraintEditor(int tick) {
        float s = ThemeManager.uiScale();
        List<Constraint> list = state.tickConstraints(tick).getConstraints();
        int delete = -1;
        if (ThemeManager.beginStandardFormTable("##cons_edit", 6)) {
            ImGui.tableSetupColumn("g", ImGuiTableColumnFlags.WidthFixed, SolverWidgets.gripWidth() + 4f * s + gripLeftPad());
            ImGui.tableSetupColumn("e", ImGuiTableColumnFlags.WidthFixed, ImGui.getFrameHeight());
            ImGui.tableSetupColumn("f", ImGuiTableColumnFlags.WidthFixed, 72f * s);
            ImGui.tableSetupColumn("o", ImGuiTableColumnFlags.WidthFixed, 72f * s);
            ImGui.tableSetupColumn("v", ImGuiTableColumnFlags.WidthStretch);
            ImGui.tableSetupColumn("x", ImGuiTableColumnFlags.WidthFixed, SolverWidgets.deleteXWidth());
            Controls.pushInputFrameHeight();
            for (int i = 0; i < list.size(); i++) {
                Constraint c = list.get(i);
                ImGui.pushID(i);
                ImGui.tableNextRow();
                ImGui.tableNextColumn();
                if (constraintSelection.highlights(tick, i, selection)) drawSelectedRowHighlight();
                editorGrip(tick, i, c);
                ImGui.tableNextColumn();
                if (ImGui.checkbox("##on", c.isEnabled())) c.setEnabled(!c.isEnabled());
                TooltipUtil.onHover(c.isEnabled() ? "Disable (kept, ignored by Solve)" : "Enable");
                boolean dim = !c.isEnabled();
                if (dim) ImGui.pushStyleVar(ImGuiStyleVar.Alpha, ImGui.getStyle().getAlpha() * 0.45f);
                ImGui.tableNextColumn();
                fieldCombo.set(c.getField().ordinal());
                if (Controls.combo("##fld", fieldCombo, FIELD_ITEMS, ImGui.getContentRegionAvail().x)) {
                    c.setField(Constraint.Field.values()[fieldCombo.get()]);
                }
                ImGui.tableNextColumn();
                if (c.getField() == Constraint.Field.DF) {
                    opCombo.set(dfOpItemIndex(c));
                    if (Controls.combo("##dfop", opCombo, DF_OP_ITEMS, ImGui.getContentRegionAvail().x)) {
                        c.setOp(DF_OPS[opCombo.get()]);
                    }
                    TooltipUtil.onHover(dfTooltip(c));
                } else {
                    opCombo.set(opItemIndex(c));
                    if (Controls.combo("##op", opCombo, OP_ITEMS, ImGui.getContentRegionAvail().x)) {
                        int v = opCombo.get();
                        if (v < SCALAR_OPS.length) {
                            c.setOp(SCALAR_OPS[v]);
                        } else {
                            c.setOp(Constraint.Op.IN);
                            int b = v - SCALAR_OPS.length;
                            c.setInclusive((b & 2) != 0, (b & 1) != 0);
                        }
                    }
                }
                ImGui.tableNextColumn();
                renderConstraintValues(c);
                if (c.getField() == Constraint.Field.DF) TooltipUtil.onHover(dfTooltip(c));
                ImGui.tableNextColumn();
                if (SolverWidgets.deleteX("del")) delete = i;
                if (dim) ImGui.popStyleVar();
                ImGui.popID();
            }
            Controls.popInputFrameHeight();
            ThemeManager.endStandardFormTable();
        }
        if (delete >= 0) {
            state.deleteConstraint(tick, delete);
            clearConstraintSelection();
        }

        if (Controls.secondaryButton("+ add constraint")) state.addConstraint(tick);
    }

    private void renderConstraintValues(Constraint c) {
        float s = ThemeManager.uiScale();
        float numW = 108f * s;
        if (c.getField() == Constraint.Field.X || c.getField() == Constraint.Field.Z) {
            refBuf.set(c.getRefTick() == null ? 0 : c.getRefTick() + 1);
            ImGui.setNextItemWidth(44f * s);
            if (ImGui.inputInt("##ref", refBuf, 0)) {
                int v = refBuf.get();
                c.setRefTick(v <= 0 ? null : v - 1);
            }
            TooltipUtil.onHover("Reference tick: value is relative to " + c.getField().label
                    + " at T# (0 = absolute)");
            ImGui.sameLine();
            if (c.isRelative()) {
                ThemeManager.pushTextColor(ThemeManager.textMutedColor());
                ImGui.alignTextToFramePadding();
                ImGui.text("+");
                ThemeManager.popTextColor();
                ImGui.sameLine();
            }
        }
        if (c.getField() == Constraint.Field.DX || c.getField() == Constraint.Field.DZ) {
            String otherLabel = c.getField() == Constraint.Field.DX ? "dZ##vs" : "dX##vs";
            String otherName = c.getField() == Constraint.Field.DX ? "dZ" : "dX";
            String selfName = c.getField() == Constraint.Field.DX ? "dX" : "dZ";
            if (ImGui.checkbox(otherLabel, c.isVsOther())) c.setVsOther(!c.isVsOther());
            TooltipUtil.onHover("Compare against " + otherName + " as magnitudes: |" + selfName + "| vs |" + otherName + "| + value."
                    + " Collision resolves the larger-delta axis first (26.x).");
            ImGui.sameLine();
            if (c.isVsOther()) {
                ThemeManager.pushTextColor(ThemeManager.textMutedColor());
                ImGui.alignTextToFramePadding();
                ImGui.text("+");
                ThemeManager.popTextColor();
                ImGui.sameLine();
            }
        }
        if (c.isRange()) {
            ImGui.setNextItemWidth(numW);
            valueField(c, "##lo", c.getTypedLo(), c::setLo);
            if (ImGui.isItemDeactivated()) c.orderRange();
            ImGui.sameLine();
            ThemeManager.pushTextColor(ThemeManager.textMutedColor());
            ImGui.alignTextToFramePadding();
            ImGui.text("to");
            ThemeManager.popTextColor();
            ImGui.sameLine();
            ImGui.setNextItemWidth(numW);
            valueField(c, "##hi", c.getTypedHi(), c::setHi);
            if (ImGui.isItemDeactivated()) c.orderRange();
        } else {
            ImGui.setNextItemWidth(numW);
            valueField(c, "##v", c.getValue(), c::setValue);
        }
    }

    private void valueField(Constraint c, String id, double value, DoubleConsumer apply) {
        if (c.isWholeNumber()) {
            wholeField(id, value, apply);
        } else {
            numberField(id, value, apply);
        }
    }

    private void wholeField(String id, double value, DoubleConsumer apply) {
        wholeBuf.set((int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, Math.round(value))));
        if (ImGui.inputInt(id, wholeBuf, 0)) apply.accept(wholeBuf.get());
    }

    /** Locale-independent replacement for inputDouble, whose native printf renders comma decimals under some C locales (gh-124). */
    private void numberField(String id, double value, DoubleConsumer apply) {
        numBuf.set(ConstraintText.exact(value));
        if (ImGui.inputText(id, numBuf, ImGuiInputTextFlags.CharsDecimal)) {
            try {
                apply.accept(Double.parseDouble(numBuf.get().trim()));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private float gripLeftPad() {
        return ThemeManager.SM * ThemeManager.uiScale();
    }

    /** Drag handle for an in-drawer constraint row: feeds the same CONSTRAINT drag/drop pipeline as the inline chips. */
    private void editorGrip(int tick, int index, Constraint c) {
        float s = ThemeManager.uiScale();
        float h = ImGui.getFrameHeight();
        ImVec2 p = ImGui.getCursorScreenPos();
        float w = SolverWidgets.gripWidth() + 2f * s + gripLeftPad();
        ImGui.invisibleButton("egrip", w, h);
        boolean hover = ImGui.isItemHovered();
        SolverWidgets.gripDots(ImGui.getWindowDrawList(), p.x + s + gripLeftPad(), p.y + h * 0.5f,
                hover ? ThemeManager.textMutedColor() : ThemeManager.textDimColor());

        if (!dragging && ImGui.isItemActive() && ImGui.isMouseDragging(0)) {
            dragging = true;
            dragKind = DragKind.CONSTRAINT;
            dragTick = tick;
            dragIndex = index;
            dragPotion = null;
            dragLabel = constraintDragLabel(c);
        }
    }

    // ---- state override editor (aligned table: label | control | trailing) -----

    private float overrideLabelWidth() {
        float max = 0f;
        for (String l : new String[]{"Inputs", "Sprint", "Slipperiness", "Medium", "Potion"}) max = Math.max(max, ImGui.calcTextSize(l).x);
        return max + ThemeManager.SM * ThemeManager.uiScale();
    }

    private void renderOverrideEditor(int tick) {
        float s = ThemeManager.uiScale();
        StateOverride ov = state.tickConstraints(tick).getOverride();
        if (!ThemeManager.beginStandardFormTable("##ov_edit", 3)) return;
        ImGui.tableSetupColumn("l", ImGuiTableColumnFlags.WidthFixed, overrideLabelWidth() + gripLeftPad());
        ImGui.tableSetupColumn("c", ImGuiTableColumnFlags.WidthFixed, 190f * s);
        ImGui.tableSetupColumn("t", ImGuiTableColumnFlags.WidthStretch);
        Controls.pushInputFrameHeight();

        ovRowStart("Inputs", isStateSelected(tick, DragKind.STATE_INPUTS, null));
        AngleSolverState.InputMode effInputs = ov.overridesInputs() ? ov.getInputs() : state.getDefaultInputs();
        int sel = SolverWidgets.segmented("ovinputs", INPUTS, effInputs.ordinal(), ImGui.getContentRegionAvail().x);
        if (sel >= 0) {
            AngleSolverState.InputMode chosen = AngleSolverState.InputMode.values()[sel];
            if (chosen == state.getDefaultInputs()) ov.clearInputs();
            else ov.setInputs(chosen);
        }
        ImGui.tableNextColumn();
        overrideTrailing(ov.overridesInputs(), "inherits default (" + state.getDefaultInputs().label + ")", "ovinr", ov::clearInputs);

        ovRowStart("Sprint", isStateSelected(tick, DragKind.STATE_SPRINT, null));
        AngleSolverState.SprintMode effSprint = ov.overridesSprint() ? ov.getSprint() : state.getDefaultSprint();
        int spSel = SolverWidgets.segmented("ovsprint", SPRINTS, SPRINT_TIPS, effSprint.ordinal(), ImGui.getContentRegionAvail().x);
        if (spSel >= 0) {
            AngleSolverState.SprintMode chosen = AngleSolverState.SprintMode.values()[spSel];
            if (chosen == state.getDefaultSprint()) ov.clearSprint();
            else ov.setSprint(chosen);
        }
        ImGui.tableNextColumn();
        overrideTrailing(ov.overridesSprint(), "inherits default (" + state.getDefaultSprint().label + ")", "ovspr", ov::clearSprint);

        ovRowStart("Slipperiness", isStateSelected(tick, DragKind.STATE_SLIP, null));
        slipBuf.set((ov.overridesSlipperiness() ? ov.getSlipperiness() : state.getDefaultSlipperiness()).ordinal());
        if (Controls.combo("##ovslip", slipBuf, slipItems, ImGui.getContentRegionAvail().x)) {
            Slipperiness chosen = Slipperiness.values()[slipBuf.get()];
            if (chosen == state.getDefaultSlipperiness()) ov.clearSlipperiness();
            else ov.setSlipperiness(chosen);
        }
        ImGui.tableNextColumn();
        overrideTrailing(ov.overridesSlipperiness(), "inherits default (" + state.getDefaultSlipperiness().label + ")", "ovslr", ov::clearSlipperiness);

        ovRowStart("Medium", isStateSelected(tick, DragKind.STATE_MEDIUM, null));
        mediumBuf.set((ov.overridesMedium() ? ov.getMedium() : Medium.NONE).ordinal());
        if (Controls.combo("##ovmedium", mediumBuf, mediumItems, ImGui.getContentRegionAvail().x)) {
            Medium chosen = Medium.values()[mediumBuf.get()];
            if (chosen == Medium.NONE) ov.clearMedium();
            else ov.setMedium(chosen);
        }
        ImGui.tableNextColumn();
        overrideTrailing(ov.overridesMedium(), "inherits default (" + Medium.NONE.label + ")", "ovmdr", ov::clearMedium);

        if (StateOverride.flows(ov.getMedium()) || ov.overridesFlow()) {
            ovRowStart("Flow", false);
            flowBuf.set(ov.getFlow().ordinal());
            if (Controls.combo("##ovflow", flowBuf, flowItems, ImGui.getContentRegionAvail().x)) {
                ov.setFlow(FlowDirection.values()[flowBuf.get()]);
            }
            TooltipUtil.onHover(FLOW_TIP);
            ImGui.tableNextColumn();
        }

        if (ov.getMedium() == Medium.SOULSAND) {
            ovRowStart("Sand cells", false);
            soulsandCellsBuf.set(ov.getSoulsandCells());
            if (Controls.inputInt("##ovsandcells", soulsandCellsBuf, ImGui.getContentRegionAvail().x)) {
                ov.setSoulsandCells(soulsandCellsBuf.get());
            }
            TooltipUtil.onHover("Soulsand blocks the hitbox overlaps at the end of the tick; each one multiplies motion by 0.4 on 1.8.9/1.12.2. H fills this from the simulation.");
            ImGui.tableNextColumn();
        }

        ovRowStart("Damage", isStateSelected(tick, DragKind.STATE_DAMAGE, null));
        if (Controls.checkbox("##ovdamage", ov.isDamage())) {
            ov.setDamage(!ov.isDamage());
        }
        TooltipUtil.onHover(DAMAGE_TIP);
        ImGui.tableNextColumn();
        overrideTrailing(ov.overridesDamage(), "inherits default (none)", "ovdmr", ov::clearDamage);

        renderPotionRows(tick, ov);

        Controls.popInputFrameHeight();
        ThemeManager.endStandardFormTable();
    }

    private void ovRowStart(String label, boolean selected) {
        ImGui.tableNextRow();
        ImGui.tableNextColumn();
        if (selected) drawSelectedRowHighlight();
        ImGui.setCursorPosX(ImGui.getCursorPosX() + gripLeftPad());
        Controls.labelCell(label);
        ImGui.tableNextColumn();
    }

    /** Pill behind a selected editor row, drawn before the row's content so widgets sit on top. */
    private void drawSelectedRowHighlight() {
        float s = ThemeManager.uiScale();
        // Anchor the left edge to the row's first column (the grip) so the grip is always inside the pill;
        // the right edge runs to the window bound to cover the delete-x.
        ImVec2 pos = ImGui.getCursorScreenPos();
        float winX = ImGui.getWindowPos().x;
        float winW = ImGui.getWindowWidth();
        float cellPadY = ImGui.getStyle().getCellPadding().y;
        float left = pos.x - ThemeManager.XS * s;
        float top = pos.y - cellPadY;
        float h = ImGui.getFrameHeight() + cellPadY * 2f;
        ImGui.getWindowDrawList().addRectFilled(
                left, top, winX + winW, top + h, ThemeManager.selectedRowBg(), 3f * s);
    }

    private void renderPotionRows(int tick, StateOverride ov) {
        float s = ThemeManager.uiScale();
        List<PotionDose> doses = ov.getAdded();
        Potion removeP = null;
        for (int i = 0; i < doses.size(); i++) {
            PotionDose d = doses.get(i);
            ImGui.pushID("pd" + i);
            ImGui.tableNextRow();
            ImGui.tableNextColumn();
            if (isStateSelected(tick, DragKind.STATE_ADD, d.potion)) drawSelectedRowHighlight();
            if (i == 0) {
                ImGui.setCursorPosX(ImGui.getCursorPosX() + gripLeftPad());
                Controls.labelCell("Potion");
            }
            ImGui.tableNextColumn();
            List<Potion> options = availableOverridePotions(ov, d.potion);
            String[] items = new String[options.size()];
            for (int k = 0; k < items.length; k++) items[k] = options.get(k).label;
            doseCombo.set(Math.max(0, options.indexOf(d.potion)));
            float gap = ImGui.getStyle().getItemSpacing().x;
            float levelW = 56f * s;
            float comboW = Math.max(60f * s, ImGui.getContentRegionAvail().x - levelW - gap);
            if (Controls.combo("##povp", doseCombo, items, comboW)) d.potion = options.get(doseCombo.get());
            ImGui.sameLine();
            levelBuf.set(d.level);
            ImGui.setNextItemWidth(levelW);
            // step 0 hides the +/- buttons, which would otherwise eat the whole narrow field.
            if (ImGui.inputInt("##povl", levelBuf, 0, 0)) {
                d.level = Math.max(PotionDose.MIN_LEVEL, Math.min(PotionDose.MAX_LEVEL, levelBuf.get()));
            }
            ImGui.tableNextColumn();
            cursorToRightDeleteX();
            if (SolverWidgets.deleteX("povx")) removeP = d.potion;
            ImGui.popID();
        }
        if (removeP != null) ov.removeAdded(removeP);

        ImGui.tableNextRow();
        ImGui.tableNextColumn();
        if (doses.isEmpty()) {
            ImGui.setCursorPosX(ImGui.getCursorPosX() + gripLeftPad());
            Controls.labelCell("Potion");
        }
        ImGui.tableNextColumn();
        Potion next = nextOverridePotion(ov);
        if (next == null) Controls.disabledButton("+ add");
        else if (Controls.secondaryButton("+ add")) ov.getAdded().add(new PotionDose(next, 1));
        ImGui.tableNextColumn();
        if (!ov.overridesPotion()) {
            ThemeManager.pushTextColor(ThemeManager.textDimColor());
            ImGui.alignTextToFramePadding();
            ImGui.text("inherits default");
            ThemeManager.popTextColor();
        }
    }

    private List<Potion> availableOverridePotions(StateOverride ov, Potion current) {
        List<Potion> out = new ArrayList<>();
        for (Potion p : Potion.values()) {
            if (p == current) { out.add(p); continue; }
            if (ov.hasAdded(p)) continue;
            out.add(p);
        }
        return out;
    }

    private Potion nextOverridePotion(StateOverride ov) {
        for (Potion p : Potion.values()) {
            if (!ov.hasAdded(p)) return p;
        }
        return null;
    }

    private void overrideTrailing(boolean overriding, String inheritHint, String resetId, Runnable reset) {
        if (overriding) {
            cursorToRightDeleteX();
            if (SolverWidgets.deleteX(resetId)) reset.run();
        } else {
            ThemeManager.pushTextColor(ThemeManager.textDimColor());
            ImGui.alignTextToFramePadding();
            ImGui.text(inheritHint);
            ThemeManager.popTextColor();
        }
    }

    private void cursorToRightDeleteX() {
        float avail = ImGui.getContentRegionAvail().x;
        float w = SolverWidgets.deleteXWidth();
        if (avail > w) ImGui.setCursorPosX(ImGui.getCursorPosX() + avail - w);
    }

    private static String amp(int level) {
        String[] roman = {"", "", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        if (level <= 1) return "";
        return level < roman.length ? " " + roman[level] : " " + level;
    }
}

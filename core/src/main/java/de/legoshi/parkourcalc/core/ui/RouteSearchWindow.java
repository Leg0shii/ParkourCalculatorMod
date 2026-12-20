package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.RouteSearchController;
import de.legoshi.parkourcalc.core.imgui.RenderInterface;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintText;
import de.legoshi.parkourcalc.core.routesearch.RouteConstraint;
import de.legoshi.parkourcalc.core.ui.anglesolver.SolverWidgets;
import de.legoshi.parkourcalc.core.ui.theme.Controls;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import de.legoshi.parkourcalc.core.ui.util.TooltipUtil;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.ImGuiStyle;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiInputTextFlags;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImBoolean;
import imgui.type.ImInt;
import imgui.type.ImString;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntSupplier;

public final class RouteSearchWindow implements RenderInterface {

    private static final String WINDOW_ID = "Route Search";
    private static final float WIN_W = 400f;
    private static final float WIN_H = 420f;

    private static final String[] OPS = opLabels();
    private static final String FROM_TIP = "The search starts from the state before this tick";
    private static final String BLOCK_TIP = "Fills the goal from a block: stand on it, or be inside a ladder, vine or water block";
    private static final String PICK_TIP = "Click the block in the world";
    private static final String GOAL_TIP = "The route ends on the first tick where all of these hold. X, Y and Z are the player's feet position, any leaves an axis free";

    private final RouteSearchController host;
    private final Settings settings;
    private final Runnable onSettingsChanged;
    private final IntSupplier selectedTick;
    private final Runnable pickBlock;
    private final ImBoolean open = new ImBoolean(false);
    private final ImString fromText = new ImString(12);
    private final ImString blockText = new ImString(48);
    private final ImString maxText = new ImString(8);
    private final ImInt comboIndex = new ImInt();
    private final List<ImString[]> valueTexts = new ArrayList<ImString[]>();
    private final List<double[]> shownValues = new ArrayList<double[]>();
    private int[] shownBlock;
    private int shownFrom = -1;
    private int shownMax = -1;

    public RouteSearchWindow(RouteSearchController host, Settings settings, Runnable onSettingsChanged,
                             IntSupplier selectedTick, Runnable pickBlock) {
        this.host = host;
        this.settings = settings;
        this.onSettingsChanged = onSettingsChanged;
        this.selectedTick = selectedTick;
        this.pickBlock = pickBlock;
    }

    @Override
    public void render(ImGuiIO io) {
        open.set(settings.viewRouteSearch);
        if (!open.get()) return;
        float scale = ThemeManager.uiScale();
        ImGui.setNextWindowSize(WIN_W * scale, WIN_H * scale, ImGuiCond.FirstUseEver);
        if (ImGui.begin(WINDOW_ID, open, ImGuiWindowFlags.NoCollapse)) {
            body();
        }
        ImGui.end();
        if (settings.viewRouteSearch != open.get()) {
            settings.viewRouteSearch = open.get();
            if (!open.get()) host.cancel();
            onSettingsChanged.run();
        }
    }

    private void body() {
        syncFields();
        boolean busy = host.isRunning();
        ImGuiStyle style = ImGui.getStyle();
        float labelW = 0f;
        for (String l : new String[]{"From tick", "Max ticks", "Block", "Goal"}) {
            labelW = Math.max(labelW, ImGui.calcTextSize(l).x);
        }
        labelW += style.getItemSpacingX();
        float pad = 2f * style.getFramePaddingX();
        float blockW = ImGui.calcTextSize("-30000 255 -30000").x + pad;
        float shortW = ImGui.calcTextSize("000000").x + pad;

        if (busy) ImGui.beginDisabled(true);
        Controls.pushInputFrameHeight();
        SolverWidgets.rowLabel("From tick", labelW);
        TooltipUtil.onHover(FROM_TIP);
        if (Controls.inputTextHint("##route_from", "1", fromText, shortW, ImGuiInputTextFlags.CharsDecimal)) {
            host.setFromTick(parseInt(fromText.get(), host.fromTick()));
            shownFrom = host.fromTick();
        }
        ImGui.sameLine();
        int sel = selectedTick.getAsInt();
        if (sel > 0 && sel != host.fromTick()) {
            if (Controls.secondaryButton("Selected row")) host.setFromTick(sel);
        } else {
            Controls.disabledButton("Selected row");
        }

        SolverWidgets.rowLabel("Max ticks", labelW);
        if (Controls.inputTextHint("##route_max", "200", maxText, shortW, ImGuiInputTextFlags.CharsDecimal)) {
            host.setMaxTicks(parseInt(maxText.get(), host.maxTicks()));
            shownMax = host.maxTicks();
        }

        SolverWidgets.rowLabel("Block", labelW);
        TooltipUtil.onHover(BLOCK_TIP);
        if (Controls.inputTextHint("##route_block", "x y z", blockText, blockW, ImGuiInputTextFlags.EnterReturnsTrue)) {
            fillFrom(parseBlock(blockText.get()));
        }
        TooltipUtil.onHover(BLOCK_TIP);
        ImGui.sameLine();
        if (Controls.secondaryButton("Pick block")) pickBlock.run();
        TooltipUtil.onHover(PICK_TIP);

        goalRows(labelW, pad);
        Controls.popInputFrameHeight();
        if (busy) ImGui.endDisabled();

        ImGui.spacing();
        ImGui.separator();
        ImGui.spacing();
        actions(busy);
        ImGui.spacing();
        status();
    }

    private void goalRows(float labelW, float pad) {
        List<RouteConstraint> rows = host.constraints();
        syncValues(rows);
        float axisW = ImGui.calcTextSize("X").x + ImGui.getStyle().getItemSpacingX();
        float opW = ImGui.calcTextSize("( )").x + pad + ImGui.getFrameHeight();
        float numW = ImGui.calcTextSize("-30000.00").x + pad;
        RouteConstraint.Field[] axes = {RouteConstraint.Field.X, RouteConstraint.Field.Y, RouteConstraint.Field.Z};
        for (int a = 0; a < axes.length; a++) {
            RouteConstraint.Field axis = axes[a];
            if (a == 0) {
                SolverWidgets.rowLabel("Goal", labelW);
                TooltipUtil.onHover(GOAL_TIP);
            } else {
                ImGui.setCursorPosX(ImGui.getCursorPosX() + labelW);
            }
            SolverWidgets.rowLabel(axis.label, axisW);
            RouteConstraint c = host.constraintFor(axis);
            comboIndex.set(c == null ? 0 : c.op().ordinal() + 1);
            if (Controls.combo("##route_op" + a, comboIndex, OPS, opW)) {
                int pick = comboIndex.get();
                host.setOp(axis, pick == 0 ? null : RouteConstraint.Op.values()[pick - 1]);
                forgetShown();
                return;
            }
            if (c == null) continue;
            int i = rows.indexOf(c);
            ImString[] texts = valueTexts.get(i);
            ImGui.sameLine();
            if (Controls.decimalField("##route_lo" + a, texts[0], numW)) {
                c.setValue(parseDouble(texts[0].get(), c.value()));
                shownValues.get(i)[0] = c.value();
            }
            if (c.op() == RouteConstraint.Op.BETWEEN) {
                ImGui.sameLine();
                if (Controls.decimalField("##route_hi" + a, texts[1], numW)) {
                    c.setHi(parseDouble(texts[1].get(), c.hi()));
                    shownValues.get(i)[1] = c.hi();
                }
            }
        }
        ImGui.setCursorPosX(ImGui.getCursorPosX() + labelW);
        if (Controls.checkbox("On ground", host.groundRequired())) {
            host.setGroundRequired(!host.groundRequired());
            forgetShown();
        }
    }

    private void forgetShown() {
        for (double[] shown : shownValues) {
            shown[0] = Double.NaN;
            shown[1] = Double.NaN;
        }
    }

    private void syncValues(List<RouteConstraint> rows) {
        while (valueTexts.size() < rows.size()) {
            valueTexts.add(new ImString[]{new ImString(24), new ImString(24)});
            shownValues.add(new double[]{Double.NaN, Double.NaN});
        }
        for (int i = 0; i < rows.size(); i++) {
            RouteConstraint c = rows.get(i);
            double[] shown = shownValues.get(i);
            ImString[] texts = valueTexts.get(i);
            if (Double.compare(shown[0], c.value()) != 0) {
                shown[0] = c.value();
                texts[0].set(ConstraintText.exact(c.value()));
            }
            if (Double.compare(shown[1], c.hi()) != 0) {
                shown[1] = c.hi();
                texts[1].set(ConstraintText.exact(c.hi()));
            }
        }
    }

    private void fillFrom(int[] block) {
        if (block == null) return;
        host.fillFromBlock(block);
        forgetShown();
    }

    private void actions(boolean busy) {
        boolean applyFirst = host.canApply();
        if (busy) {
            if (Controls.dangerButton("Stop")) host.cancel();
        } else if (!host.canStart()) {
            Controls.disabledButton("Search");
            TooltipUtil.onHover("Set a goal first: pick a block or set X, Y or Z");
        } else if (applyFirst ? Controls.secondaryButton("Search") : Controls.primaryButton("Search")) {
            host.start();
        }
        ImGui.sameLine();
        if (applyFirst) {
            if (Controls.primaryButton("Apply")) host.apply();
            TooltipUtil.onHover(applyText());
        } else {
            Controls.disabledButton("Apply");
        }
    }

    private void status() {
        switch (host.phase()) {
            case RUNNING: {
                int max = Math.max(1, host.searchMaxTicks());
                String label = String.format(Locale.ROOT, "%sTick %d of %d   %s states   %.1f s",
                        host.wider() ? "Wider search   " : "", host.depth(), max, count(host.expanded()), host.elapsedSeconds());
                SolverWidgets.progressStrip("##route_progress", host.depth() / (float) max,
                        ThemeManager.accentTintColor(0.35f), label);
                break;
            }
            case FOUND: {
                ThemeManager.pushTextColor(ThemeManager.okColor());
                ImGui.text(String.format(Locale.ROOT, "Found a route, %d ticks", host.foundTicks()));
                ThemeManager.popTextColor();
                ThemeManager.pushTextColor(ThemeManager.textDimColor());
                ImGui.text(String.format(Locale.ROOT, "%s states in %.1f s", count(host.expanded()), host.elapsedSeconds()));
                ImGui.textWrapped(applyText());
                ThemeManager.popTextColor();
                break;
            }
            case FAILED: {
                ThemeManager.pushTextColor(ThemeManager.dangerColor());
                ImGui.textWrapped(host.failure() == null ? "No route" : host.failure());
                ThemeManager.popTextColor();
                if (host.expanded() > 0) {
                    ThemeManager.pushTextColor(ThemeManager.textDimColor());
                    ImGui.text(String.format(Locale.ROOT, "%s states in %.1f s", count(host.expanded()), host.elapsedSeconds()));
                    ThemeManager.popTextColor();
                }
                break;
            }
            default: {
                ThemeManager.pushTextColor(ThemeManager.textDimColor());
                ImGui.textWrapped("Searches keys and turns on the real simulation, with walls, ladders, water and lava.");
                ThemeManager.popTextColor();
            }
        }
    }

    private String applyText() {
        int from = host.searchedFrom();
        return String.format(Locale.ROOT, "Replaces tick %d onward with %d ticks", from, host.foundTicks());
    }

    private void syncFields() {
        int[] b = host.filledFrom();
        if (!sameBlock(b, shownBlock)) {
            shownBlock = b;
            if (b != null) blockText.set(b[0] + " " + b[1] + " " + b[2]);
            forgetShown();
        }
        if (host.fromTick() != shownFrom) {
            shownFrom = host.fromTick();
            fromText.set(Integer.toString(shownFrom));
        }
        if (host.maxTicks() != shownMax) {
            shownMax = host.maxTicks();
            maxText.set(Integer.toString(shownMax));
        }
    }

    private static boolean sameBlock(int[] a, int[] b) {
        if (a == null || b == null) return a == b;
        return a[0] == b[0] && a[1] == b[1] && a[2] == b[2];
    }

    private static double parseDouble(String s, double fallback) {
        try {
            double v = Double.parseDouble(s.trim());
            return Double.isNaN(v) || Double.isInfinite(v) ? fallback : v;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String[] opLabels() {
        RouteConstraint.Op[] ops = RouteConstraint.Op.values();
        String[] out = new String[ops.length + 1];
        out[0] = "any";
        for (int i = 0; i < ops.length; i++) out[i + 1] = ops[i].label;
        return out;
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static int[] parseBlock(String s) {
        String[] parts = s.trim().split("[\\s,]+");
        if (parts.length != 3) return null;
        int[] out = new int[3];
        try {
            for (int i = 0; i < 3; i++) out[i] = (int) Math.floor(Double.parseDouble(parts[i]));
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    private static String count(long n) {
        if (n >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", n / 1.0e6);
        if (n >= 10_000L) return String.format(Locale.ROOT, "%dk", n / 1000L);
        return Long.toString(n);
    }
}

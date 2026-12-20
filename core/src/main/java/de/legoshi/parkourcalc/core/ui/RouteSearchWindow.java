package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.RouteSearchController;
import de.legoshi.parkourcalc.core.imgui.RenderInterface;
import de.legoshi.parkourcalc.core.routesearch.BlockGoal;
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
import imgui.type.ImString;

import java.util.Locale;
import java.util.function.IntSupplier;

public final class RouteSearchWindow implements RenderInterface {

    private static final String WINDOW_ID = "Route Search";
    private static final float WIN_W = 400f;
    private static final float WIN_H = 330f;

    private static final String[] GOALS = {"Auto", "Stand on", "Enter"};
    private static final String[] GOAL_TIPS = {
            "Stand on a block with a top, enter a ladder, vine, water or air block",
            "Land on top of the block",
            "Any part of the player inside the block"};
    private static final String[] EFFORTS = {"Quick", "Normal", "Wide"};
    private static final String[] EFFORT_TIPS = {
            "Keeps 100 states per tick",
            "Keeps 300 states per tick",
            "Keeps 1000 states per tick, for long routes through water or around walls"};
    private static final String FROM_TIP = "The search starts from the state before this tick";
    private static final String TARGET_TIP = "Block position x y z";
    private static final String PICK_TIP = "Click the block in the world";
    private static final String SNEAK_TIP = "Lets the search use sneak, for ladder holds and edges";

    private final RouteSearchController host;
    private final Settings settings;
    private final Runnable onSettingsChanged;
    private final IntSupplier selectedTick;
    private final Runnable pickBlock;
    private final ImBoolean open = new ImBoolean(false);
    private final ImString fromText = new ImString(12);
    private final ImString targetText = new ImString(48);
    private final ImString maxText = new ImString(8);
    private int[] shownTarget;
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
        for (String l : new String[]{"From tick", "Target", "Goal", "Effort", "Max ticks"}) {
            labelW = Math.max(labelW, ImGui.calcTextSize(l).x);
        }
        labelW += style.getItemSpacingX();
        float fieldW = ImGui.calcTextSize("-30000 255 -30000").x + 2f * style.getFramePaddingX();
        float shortW = ImGui.calcTextSize("000000").x + 2f * style.getFramePaddingX();
        float segW = Math.max(fieldW, Math.max(SolverWidgets.segmentedMinWidth(GOALS), SolverWidgets.segmentedMinWidth(EFFORTS)));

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
            if (Controls.secondaryButton("Selected row")) {
                host.setFromTick(sel);
            }
        } else {
            Controls.disabledButton("Selected row");
        }

        SolverWidgets.rowLabel("Target", labelW);
        TooltipUtil.onHover(TARGET_TIP);
        if (Controls.inputTextHint("##route_target", "x y z", targetText, fieldW)) {
            host.setTarget(parseBlock(targetText.get()));
            shownTarget = host.target();
        }
        ImGui.sameLine();
        if (Controls.secondaryButton("Pick block")) pickBlock.run();
        TooltipUtil.onHover(PICK_TIP);

        SolverWidgets.rowLabel("Goal", labelW);
        int g = SolverWidgets.segmented("##route_goal", GOALS, GOAL_TIPS, host.goalMode().ordinal(), segW);
        if (g >= 0) host.setGoalMode(RouteSearchController.GoalMode.values()[g]);
        SolverWidgets.rowLabel("Effort", labelW);
        int e = SolverWidgets.segmented("##route_effort", EFFORTS, EFFORT_TIPS, host.effort().ordinal(), segW);
        if (e >= 0) host.setEffort(RouteSearchController.Effort.values()[e]);

        SolverWidgets.rowLabel("Max ticks", labelW);
        if (Controls.inputTextHint("##route_max", "200", maxText, shortW, ImGuiInputTextFlags.CharsDecimal)) {
            host.setMaxTicks(parseInt(maxText.get(), host.maxTicks()));
            shownMax = host.maxTicks();
        }
        ImGui.sameLine();
        if (Controls.checkbox("Allow sneak", host.allowSneak())) host.setAllowSneak(!host.allowSneak());
        TooltipUtil.onHover(SNEAK_TIP);
        Controls.popInputFrameHeight();
        if (busy) ImGui.endDisabled();

        ImGui.spacing();
        ImGui.separator();
        ImGui.spacing();
        actions(busy);
        ImGui.spacing();
        status();
    }

    private void actions(boolean busy) {
        boolean applyFirst = host.canApply();
        if (busy) {
            if (Controls.dangerButton("Stop")) host.cancel();
        } else if (!host.canStart()) {
            Controls.disabledButton("Search");
            TooltipUtil.onHover("Set a target block first");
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
                String label = String.format(Locale.ROOT, "Tick %d of %d   %s states   %.1f s", host.depth(), max,
                        count(host.expanded()), host.elapsedSeconds());
                SolverWidgets.progressStrip("##route_progress", host.depth() / (float) max,
                        ThemeManager.accentTintColor(0.35f), label);
                break;
            }
            case FOUND: {
                ThemeManager.pushTextColor(ThemeManager.okColor());
                ImGui.text(String.format(Locale.ROOT, "Found a route, %d ticks%s", host.foundTicks(), modeSuffix()));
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
                ImGui.textWrapped("Searches keys and turns on the real simulation, with walls, ladders, water and lava. "
                        + "Apply replaces every tick from the start tick on.");
                ThemeManager.popTextColor();
            }
        }
    }

    private String modeSuffix() {
        BlockGoal.Mode m = host.resolvedMode();
        if (m == null || host.goalMode() != RouteSearchController.GoalMode.AUTO) return "";
        return m == BlockGoal.Mode.STAND ? " (stand on)" : " (enter)";
    }

    private String applyText() {
        int from = host.searchedFrom();
        return String.format(Locale.ROOT, "Replaces tick %d onward with %d ticks", from, host.foundTicks());
    }

    private void syncFields() {
        int[] t = host.target();
        if (!sameBlock(t, shownTarget)) {
            shownTarget = t;
            targetText.set(t == null ? "" : t[0] + " " + t[1] + " " + t[2]);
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

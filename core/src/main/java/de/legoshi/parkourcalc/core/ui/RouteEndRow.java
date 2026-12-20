package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.RouteSearchController;
import de.legoshi.parkourcalc.core.ui.anglesolver.SolverWidgets;
import de.legoshi.parkourcalc.core.ui.theme.Controls;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import de.legoshi.parkourcalc.core.ui.util.TooltipUtil;
import imgui.ImDrawList;
import imgui.ImGui;

import java.util.Locale;

public final class RouteEndRow {

    private static final String SEARCH = "Search route";
    private static final String STOP = "Stop";
    private static final String NO_GOAL = "Add X or Z constraints to End";
    private static final String READY = "Ends on ground inside End";
    private static final String SEARCH_TIP = "Searches keys and turns on the real simulation and puts the found ticks above End";

    private final RouteSearchController host;
    private final Runnable openSolver;

    public RouteEndRow(RouteSearchController host, Runnable openSolver) {
        this.host = host;
        this.openSolver = openSolver;
    }

    public int endIndex() {
        return host.endIndex();
    }

    public float rowHeight() {
        return Controls.buttonHeight() + 2f * ImGui.getStyle().getCellPadding().y;
    }

    public boolean isEnd(int rowIndex) {
        return host.isEnd(rowIndex);
    }

    public boolean canBeginAfter(int rowIndex) {
        return host.canBeginAfter(rowIndex);
    }

    public void beginAfter(int rowIndex) {
        openSolver.run();
        host.beginAfter(rowIndex);
    }

    public void renderCells(float minX, float maxX, float top, float rowH) {
        float pad = ImGui.getStyle().getCellPadding().x;
        float frameH = Controls.buttonHeight();
        float y = top + Math.max(0f, (rowH - frameH) * 0.5f);
        ImGui.pushClipRect(minX, top, maxX, top + rowH, false);
        float inset = ImGui.getStyle().getCellPadding().y * 0.5f;
        ImGui.getWindowDrawList().addRectFilled(minX + inset, top + inset, maxX - inset, top + rowH - inset,
                ThemeManager.panelColor(), ImGui.getStyle().getFrameRounding());
        ImGui.setCursorScreenPos(minX + pad, y);
        boolean running = host.isRunning();
        if (running) {
            if (Controls.dangerButton(STOP)) host.cancel();
        } else if (host.canSearch()) {
            if (Controls.primaryButton(SEARCH)) host.search();
            TooltipUtil.onHover(SEARCH_TIP);
        } else {
            Controls.disabledButton(SEARCH);
        }
        float x = ImGui.getItemRectMax().x + ImGui.getStyle().getItemSpacingX() * 2f;
        float textY = top + (rowH - ImGui.getFontSize()) * 0.5f;
        ImDrawList dl = ImGui.getWindowDrawList();
        if (running) {
            float r = ImGui.getFontSize() * 0.35f;
            SolverWidgets.spinner(dl, x + r, top + rowH * 0.5f, r, r * 0.3f, ThemeManager.accentColor(), ImGui.getTime());
            x += 2f * r + ImGui.getStyle().getItemSpacingX();
            dl.addText(x, textY, ThemeManager.textDimColor(), String.format(Locale.ROOT, "Tick %d · %s states · %.1f s",
                    host.depth(), count(host.expanded()), host.elapsedSeconds()));
        } else if (host.phase() == RouteSearchController.Phase.FAILED) {
            dl.addText(x, textY, ThemeManager.dangerColor(), host.failure());
        } else {
            dl.addText(x, textY, ThemeManager.textDimColor(), host.hasGoal() ? READY : NO_GOAL);
        }
        ImGui.popClipRect();
    }

    private static String count(long n) {
        if (n >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", n / 1.0e6);
        if (n >= 10_000L) return String.format(Locale.ROOT, "%dk", n / 1000L);
        return Long.toString(n);
    }
}

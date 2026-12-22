package de.legoshi.parkourcalc.core.ui.anglesolver;

import de.legoshi.parkourcalc.core.imgui.RenderInterface;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.theme.Controls;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import de.legoshi.parkourcalc.core.ui.util.TooltipUtil;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.ImVec2;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImBoolean;
import imgui.type.ImInt;

import java.util.Locale;

public final class RouteWindow implements RenderInterface {

    public enum Phase {IDLE, RUNNING, CALMING, FOUND, FAILED, STOPPED}

    public static final class Path {
        final int ticks;
        final double turned;
        final double largest;

        public Path(int ticks, double turned, double largest) {
            this.ticks = ticks;
            this.turned = turned;
            this.largest = largest;
        }
    }

    public interface Host {
        int rowCount();

        int start();

        int end();

        void setStart(int row);

        void setEnd(int row);

        boolean canAddEndRow();

        void addEndRow();

        String goalText();

        boolean ownGoal();

        String cannotImprove();

        String cannotRecalculate();

        void improve();

        void recalculate();

        void stop();

        Phase phase();

        boolean improving();

        int ticksNow();

        double elapsedSeconds();

        String status();

        String message();

        String warning();

        Path[] paths();

        int pathShown();

        void showPath(int path);
    }

    public static final String TITLE = "Route";
    public static final String WINDOW_ID = "###route_window";
    private static final float WIN_W = 350f;
    private static final String TICKS = "Ticks";
    private static final String GOAL = "Goal";
    private static final String IMPROVE = "Improve";
    private static final String RECALCULATE = "Recalculate";
    private static final String STOP = "Stop";
    private static final String ADD_END = "Add End row";
    private static final String ADD_END_TIP = "Adds an empty tick after the last one and makes it the Route End, to search a new route from where your TAS stops."
            + " Put X or Z constraints on it, then press Recalculate.";
    private static final String NO_END = "Right-click ticks in the tick list to set Route Start and Route End, or add an End row after the last tick.";
    private static final String ONLY_START = "Route Start is tick %d. Right-click the tick where the path has to arrive to set Route End.";
    private static final String START_TIP = "Route Start: the search begins where your path stands at this tick, with its speed and facing."
            + " Rows before it are never changed.";
    private static final String END_TIP = "Route End: the tick where the path has to arrive. Its X, Y and Z constraints say where.";
    private static final String GOAL_TIP = "Where the path has to stand at Route End. Put X or Z constraints on that tick to choose the place;"
            + " without them it is within 0.1 blocks of where your path stands there now.";
    private static final String IMPROVE_TIP = "Looks for a path with fewer ticks and uses your rows as the guide."
            + " Your rows stay until a shorter path is found.";
    private static final String RECALCULATE_TIP = "Ignores the rows between Start and End and searches the way from Start anew."
            + " If your rows already reach the End, only a path that is not longer replaces them."
            + " Takes longer than Improve on hard stretches.";
    private static final String BOTH_TIP = " Constraints on the ticks between Start and End are removed once a path is put in."
            + " Ctrl+Z brings your rows back.";
    private static final String STOP_TIP = "Stop the search and keep the shortest path found so far.";

    private static final String PATH = "Path";
    private static final String TURNS = "Turns";
    private static final String SHORTEST_TIP = "The shortest path found.";
    private static final String CALMER_TIP = "One tick longer, but the camera turns less. Click to put it into the TAS, click the shortest one to go back.";

    private final Host host;
    private final Settings settings;
    private final Runnable onSettingsChanged;
    private final ImBoolean open = new ImBoolean(false);
    private final ImInt startBuf = new ImInt();
    private final ImInt endBuf = new ImInt();

    public RouteWindow(Host host, Settings settings, Runnable onSettingsChanged) {
        this.host = host;
        this.settings = settings;
        this.onSettingsChanged = onSettingsChanged;
    }

    @Override
    public void render(ImGuiIO io) {
        open.set(settings.viewRoute);
        if (!open.get()) return;
        float scale = ThemeManager.uiScale();
        ImGui.setNextWindowPos(40f, 90f, ImGuiCond.FirstUseEver);
        ImGui.setNextWindowSizeConstraints(WIN_W * scale, 0f, WIN_W * scale, Math.max(200f * scale, io.getDisplaySizeY() - 130f));
        ThemeManager.pushHeaderChrome();
        boolean visible = ImGui.begin(WINDOW_ID, open, ImGuiWindowFlags.NoCollapse | ImGuiWindowFlags.AlwaysAutoResize);
        if (visible) ThemeManager.drawModalTitle(TITLE);
        ThemeManager.popHeaderChrome();
        if (visible) body(io, scale);
        ImGui.end();
        if (settings.viewRoute != open.get()) {
            settings.viewRoute = open.get();
            onSettingsChanged.run();
        }
    }

    private void body(ImGuiIO io, float scale) {
        boolean busy = running();
        if (host.end() < 0) {
            noEnd();
            return;
        }
        float labelW = Math.max(ImGui.calcTextSize(TICKS).x, ImGui.calcTextSize(GOAL).x) + ThemeManager.SM * scale;
        if (busy) ImGui.beginDisabled(true);
        ticks(labelW, scale);
        if (busy) ImGui.endDisabled();
        goal(labelW);
        if (!busy && host.canAddEndRow()) {
            if (Controls.secondaryButton(ADD_END)) host.addEndRow();
            TooltipUtil.onHover(ADD_END_TIP);
        }
        ThemeManager.sectionSpacing();
        actions(busy);
        if (host.phase() != Phase.IDLE) {
            ThemeManager.paddedSeparator();
            panel(io, scale);
            Path[] paths = host.phase() == Phase.FOUND ? host.paths() : null;
            if (paths != null) {
                ThemeManager.sectionSpacing();
                paths(paths, Math.max(ImGui.calcTextSize(PATH).x, ImGui.calcTextSize(TURNS).x) + ThemeManager.SM * scale);
            }
        }
    }

    private void paths(Path[] paths, float labelW) {
        int shown = host.pathShown();
        SolverWidgets.rowLabel(PATH, labelW);
        String[] labels = {String.format(Locale.ROOT, "%d ticks", paths[0].ticks), String.format(Locale.ROOT, "%d ticks, calmer", paths[1].ticks)};
        int clicked = SolverWidgets.segmented("routePath", labels, new String[]{SHORTEST_TIP, CALMER_TIP}, shown, ImGui.getContentRegionAvail().x);
        if (clicked >= 0 && clicked != shown) host.showPath(clicked);
        SolverWidgets.rowLabel(TURNS, labelW);
        float left = ImGui.getCursorPosX();
        for (int i = 0; i < paths.length; i++) {
            if (i > 0) ImGui.setCursorPosX(left);
            ThemeManager.pushTextColor(i == shown ? ThemeManager.textColor() : ThemeManager.textMutedColor());
            ImGui.text(String.format(Locale.ROOT, "%d ticks: %.0f° in all, max %.0f°", paths[i].ticks, paths[i].turned, paths[i].largest));
            ThemeManager.popTextColor();
        }
    }

    private void noEnd() {
        ThemeManager.pushTextColor(ThemeManager.textMutedColor());
        ImGui.textWrapped(host.start() < 0 ? NO_END : String.format(Locale.ROOT, ONLY_START, host.start() + 1));
        ThemeManager.popTextColor();
        ThemeManager.sectionSpacing();
        if (Controls.primaryButton(ADD_END)) host.addEndRow();
        TooltipUtil.onHover(ADD_END_TIP);
    }

    private boolean running() {
        return host.phase() == Phase.RUNNING || host.phase() == Phase.CALMING;
    }

    private void ticks(float labelW, float scale) {
        Controls.pushInputFrameHeight();
        SolverWidgets.rowLabel(TICKS, labelW);
        float gap = ImGui.getStyle().getItemInnerSpacing().x;
        float fieldW = Math.max(40f * scale, (ImGui.getContentRegionAvail().x - ImGui.calcTextSize("to").x - 2f * gap) * 0.5f);
        int last = Math.max(0, host.rowCount() - 1);
        startBuf.set(host.start() + 1);
        if (Controls.inputInt("##routeStart", startBuf, fieldW)) host.setStart(Math.max(0, Math.min(last, startBuf.get() - 1)));
        TooltipUtil.onHover(START_TIP);
        ImGui.sameLine(0, gap);
        ThemeManager.pushTextColor(ThemeManager.textDimColor());
        ImGui.alignTextToFramePadding();
        ImGui.text("to");
        ThemeManager.popTextColor();
        ImGui.sameLine(0, gap);
        endBuf.set(host.end() + 1);
        if (Controls.inputInt("##routeEnd", endBuf, fieldW)) host.setEnd(Math.max(0, Math.min(last, endBuf.get() - 1)));
        TooltipUtil.onHover(END_TIP);
        Controls.popInputFrameHeight();
    }

    private void goal(float labelW) {
        SolverWidgets.rowLabel(GOAL, labelW);
        ThemeManager.pushTextColor(host.ownGoal() ? ThemeManager.textColor() : ThemeManager.textMutedColor());
        ImGui.textWrapped(host.goalText());
        ThemeManager.popTextColor();
        TooltipUtil.onHover(GOAL_TIP);
    }

    private void actions(boolean busy) {
        button(IMPROVE, IMPROVE_TIP, busy, host.cannotImprove(), true, host::improve);
        ImGui.sameLine();
        button(RECALCULATE, RECALCULATE_TIP, busy, host.cannotRecalculate(), false, host::recalculate);
        if (!busy) return;
        ImGui.sameLine();
        Controls.cursorToRightAlignedButton(STOP);
        if (Controls.secondaryButton(STOP)) host.stop();
        TooltipUtil.onHover(STOP_TIP);
    }

    private static void button(String label, String tip, boolean busy, String refusal, boolean primary, Runnable action) {
        if (busy || refusal != null) {
            Controls.disabledButton(label);
            TooltipUtil.onHover(refusal != null ? refusal : tip + BOTH_TIP);
            return;
        }
        if (primary ? Controls.primaryButton(label) : Controls.secondaryButton(label)) action.run();
        TooltipUtil.onHover(tip + BOTH_TIP);
    }

    private void panel(ImGuiIO io, float scale) {
        float pad = ThemeManager.SM * scale;
        Phase phase = host.phase();
        String clock = String.format(Locale.ROOT, "%.1fs", host.elapsedSeconds());
        String warning = host.warning();
        float width = ImGui.getContentRegionAvailX() - 4f * pad;
        int rows = Math.max(4, 2 + (running() ? 1 : lines(host.message(), width)) + (warning == null ? 0 : lines(warning, width)));
        if (running()) {
            AngleSolverWindow.beginResultChild(io, ThemeManager.accentTintColor(0.10f), ThemeManager.accentTintColor(0.45f), rows, pad);
            AngleSolverWindow.drawPanelHeader(runningHeader(), ThemeManager.textColor(), Float.NaN, 0f, true, clock, null, pad, scale);
            ThemeManager.pushTextColor(ThemeManager.textMutedColor());
            ImGui.text(host.status());
            ThemeManager.popTextColor();
        } else if (phase == Phase.FOUND) {
            AngleSolverWindow.beginResultChild(io, ThemeManager.okTintColor(0.10f), ThemeManager.okTintColor(0.45f), rows, pad);
            AngleSolverWindow.drawPanelHeader(host.improving() ? "Path improved" : "Route found", ThemeManager.okColor(), Float.NaN, 0f,
                    false, clock, null, pad, scale);
            ImGui.textWrapped(host.message());
        } else {
            AngleSolverWindow.beginResultChild(io, ThemeManager.dangerTintColor(0.10f), ThemeManager.dangerTintColor(0.45f), rows, pad);
            AngleSolverWindow.drawPanelHeader(phase == Phase.STOPPED ? "Stopped" : host.improving() ? "No shorter path" : "No route",
                    ThemeManager.dangerColor(), Float.NaN, 0f, false, clock, null, pad, scale);
            ImGui.textWrapped(host.message());
        }
        if (warning != null) {
            ThemeManager.pushTextColor(ThemeManager.warningColor());
            ImGui.textWrapped(warning);
            ThemeManager.popTextColor();
        }
        AngleSolverWindow.endResultChild();
    }

    private static int lines(String text, float width) {
        ImVec2 size = new ImVec2();
        ImGui.calcTextSize(size, text, false, width);
        return Math.round(size.y / ImGui.getTextLineHeight());
    }

    private String runningHeader() {
        if (host.phase() == Phase.CALMING) return "Calming turns";
        if (host.ticksNow() > 0) return String.format(Locale.ROOT, "%d ticks, still improving", host.ticksNow());
        return host.improving() ? "Improving" : "Searching route";
    }
}

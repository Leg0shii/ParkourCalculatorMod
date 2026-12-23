package de.legoshi.parkourcalc.core.ui.anglesolver;

import de.legoshi.parkourcalc.core.imgui.RenderInterface;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.theme.Controls;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import de.legoshi.parkourcalc.core.ui.util.TooltipUtil;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImBoolean;
import imgui.type.ImInt;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class RouteWindow implements RenderInterface {

    public enum Mode {EXTEND, IMPROVE, RECALCULATE}

    public enum Tone {PLAIN, RUNNING, OK, WARNING, FAILED}

    public static final class Line {
        final String label;
        final String text;
        final Tone tone;

        private Line(String label, String text, Tone tone) {
            this.label = label;
            this.text = text;
            this.tone = tone;
        }
    }

    public static final class Panel {
        public final Tone tone;
        public final String header;
        public final double seconds;
        public final List<Line> lines = new ArrayList<Line>();

        public Panel(Tone tone, String header, double seconds) {
            this.tone = tone;
            this.header = header;
            this.seconds = seconds;
        }

        public Panel row(String label, String text) {
            lines.add(new Line(label, text, Tone.PLAIN));
            return this;
        }

        public Panel warn(String label, String text) {
            lines.add(new Line(label, text, Tone.WARNING));
            return this;
        }

        public Panel text(String text) {
            return row(null, text);
        }

        public Panel next(String text) {
            lines.add(new Line(null, text, Tone.RUNNING));
            return this;
        }

        @Override
        public String toString() {
            StringBuilder all = new StringBuilder(header);
            for (Line l : lines) all.append('\n').append(l.label == null ? "" : l.label + ": ").append(l.text);
            return all.toString();
        }
    }

    public interface Host {
        int rowCount();

        int start();

        int end();

        void setStart(int row);

        void setEnd(int row);

        Mode mode();

        void setMode(Mode mode);

        String[] goalLines();

        boolean hasGoal();

        boolean calmer();

        void setCalmer(boolean calmer);

        boolean pressesButtons();

        void setPressesButtons(boolean presses);

        boolean canSearch();

        boolean isRunning();

        void search();

        void stop();

        Panel panel();
    }

    public static final String TITLE = "Route";
    public static final String WINDOW_ID = "###route_window";
    private static final float WIN_W = 390f;
    private static final int PANEL_ROWS = 6;
    private static final String TICKS = "Ticks";
    private static final String MODE = "Mode";
    private static final String GOAL = "Goal";
    private static final String PATH = "Path";
    private static final String BUTTONS = "Buttons";
    private static final String SEARCH = "Search";
    private static final String STOP = "Stop";
    private static final String[] LABELS = {TICKS, MODE, GOAL, PATH, BUTTONS};
    private static final String[] MODES = {"Extend", "Improve", "Recalculate"};
    private static final String[] MODE_TIPS = {
            "Goes on from the end of your TAS to a new goal block. The rows you already have stay as they are.",
            "Makes the part from Start to End shorter. Starts from your rows and replaces them only with fewer ticks.",
            "Searches the part from Start to End from scratch and ignores your rows there."
                    + " Use it when the way itself is bad or the goal has moved."
                    + " If your rows already reach the goal, it never puts in a longer route."};
    private static final String[] PATHS = {"Shortest", "Calmer"};
    private static final String[] PATH_TIPS = {
            "The path with the fewest ticks.",
            "Up to one tick longer, but the camera turns less. Without such a path the shortest one stays."};
    private static final String[] PRESSES = {"Ignore", "Press"};
    private static final String[] PRESS_TIPS = {
            "Route leaves buttons and levers alone. Trapdoors stay as they are.",
            "Route may press a button or flick a lever on the way when that moves a trapdoor it needs."
                    + " It turns the camera there, clicks and goes on over the moved trapdoor."
                    + " The shorter path wins, with or without a press."};
    private static final String EXTEND_TICKS_TIP = "Extend goes on from the end of your TAS. Pick Improve or Recalculate to choose the ticks.";
    private static final String START_TIP = "The search begins where your path stands at this tick, with its speed and facing."
            + " Rows before it are never changed.";
    private static final String END_TIP = "The tick where the path has to arrive.";
    private static final String GOAL_TIP = "Where the path has to stand at the last of these ticks.";
    private static final String SEARCH_TIP = "Search, then put the path into your TAS. Ctrl+Z brings your rows back.";
    private static final String STOP_TIP = "Stop the search and keep the shortest path found so far.";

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
        boolean busy = host.isRunning();
        float labelW = 0f;
        for (String l : LABELS) labelW = Math.max(labelW, ImGui.calcTextSize(l).x);
        labelW += ThemeManager.SM * scale;
        Controls.pushInputFrameHeight();
        ticks(labelW, scale, busy);
        if (busy) ImGui.beginDisabled(true);
        SolverWidgets.rowLabel(MODE, labelW);
        int mode = SolverWidgets.segmented("routeMode", MODES, MODE_TIPS, host.mode().ordinal(), ImGui.getContentRegionAvail().x);
        if (mode >= 0 && !busy) host.setMode(Mode.values()[mode]);
        goal(labelW);
        if (busy) ImGui.endDisabled();
        SolverWidgets.rowLabel(PATH, labelW);
        int path = SolverWidgets.segmented("routePath", PATHS, PATH_TIPS, host.calmer() ? 1 : 0, ImGui.getContentRegionAvail().x);
        if (path >= 0) host.setCalmer(path == 1);
        if (busy) ImGui.beginDisabled(true);
        SolverWidgets.rowLabel(BUTTONS, labelW);
        int press = SolverWidgets.segmented("routeButtons", PRESSES, PRESS_TIPS, host.pressesButtons() ? 1 : 0, ImGui.getContentRegionAvail().x);
        if (press >= 0 && !busy) host.setPressesButtons(press == 1);
        if (busy) ImGui.endDisabled();
        Controls.popInputFrameHeight();
        ThemeManager.sectionSpacing();
        action(busy);
        ThemeManager.paddedSeparator();
        panel(io, scale);
    }

    private void ticks(float labelW, float scale, boolean busy) {
        boolean automatic = host.mode() == Mode.EXTEND;
        if (busy || automatic) ImGui.beginDisabled(true);
        SolverWidgets.rowLabel(TICKS, labelW);
        ImGui.beginGroup();
        float gap = ImGui.getStyle().getItemInnerSpacing().x;
        float fieldW = Math.max(40f * scale, (ImGui.getContentRegionAvail().x - ImGui.calcTextSize("to").x - 2f * gap) * 0.5f);
        int last = Math.max(0, host.rowCount() - 1);
        startBuf.set(host.start() + 1);
        if (Controls.inputInt("##routeStart", startBuf, fieldW)) host.setStart(Math.max(0, Math.min(last, startBuf.get() - 1)));
        if (!automatic) TooltipUtil.onHover(START_TIP);
        ImGui.sameLine(0, gap);
        ThemeManager.pushTextColor(ThemeManager.textDimColor());
        ImGui.alignTextToFramePadding();
        ImGui.text("to");
        ThemeManager.popTextColor();
        ImGui.sameLine(0, gap);
        endBuf.set(host.end() + 1);
        if (Controls.inputInt("##routeEnd", endBuf, fieldW)) host.setEnd(Math.max(0, Math.min(last, endBuf.get() - 1)));
        if (!automatic) TooltipUtil.onHover(END_TIP);
        ImGui.endGroup();
        if (busy || automatic) ImGui.endDisabled();
        if (automatic) TooltipUtil.onHover(EXTEND_TICKS_TIP);
    }

    private void goal(float labelW) {
        String[] lines = host.goalLines();
        SolverWidgets.rowLabel(GOAL, labelW);
        ThemeManager.pushTextColor(host.hasGoal() ? ThemeManager.textColor() : ThemeManager.textMutedColor());
        ImGui.text(lines[0] + "\n" + lines[1]);
        ThemeManager.popTextColor();
        TooltipUtil.onHover(GOAL_TIP);
    }

    private void action(boolean busy) {
        if (busy) {
            if (Controls.secondaryButton(STOP)) host.stop();
            TooltipUtil.onHover(STOP_TIP);
        } else if (!host.canSearch()) {
            Controls.disabledButton(SEARCH);
        } else {
            if (Controls.primaryButton(SEARCH)) host.search();
            TooltipUtil.onHover(SEARCH_TIP);
        }
    }

    private void panel(ImGuiIO io, float scale) {
        float pad = ThemeManager.SM * scale;
        Panel panel = host.panel();
        String clock = Double.isNaN(panel.seconds) ? null : String.format(Locale.ROOT, "%.1fs", panel.seconds);
        float labelW = 0f;
        for (Line l : panel.lines) {
            if (l.label != null) labelW = Math.max(labelW, ImGui.calcTextSize(l.label).x + 2f * pad);
        }
        AngleSolverWindow.beginResultChild(io, fill(panel.tone), border(panel.tone), PANEL_ROWS, pad);
        AngleSolverWindow.drawPanelHeader(panel.header, header(panel.tone), Float.NaN, 0f, panel.tone == Tone.RUNNING, clock, null, pad, scale);
        for (Line l : panel.lines) {
            if (l.label != null) {
                float left = ImGui.getCursorPosX();
                ThemeManager.pushTextColor(ThemeManager.textMutedColor());
                ImGui.text(l.label);
                ThemeManager.popTextColor();
                ImGui.sameLine();
                ImGui.setCursorPosX(left + labelW);
            }
            ThemeManager.pushTextColor(l.tone == Tone.WARNING ? ThemeManager.warningColor()
                    : l.tone == Tone.RUNNING ? ThemeManager.accentColor() : ThemeManager.textColor());
            ImGui.textWrapped(l.text);
            ThemeManager.popTextColor();
        }
        AngleSolverWindow.endResultChild();
    }

    private static int fill(Tone tone) {
        switch (tone) {
            case RUNNING:
                return ThemeManager.accentTintColor(0.10f);
            case OK:
                return ThemeManager.okTintColor(0.10f);
            case WARNING:
                return ThemeManager.warningTintColor(0.10f);
            case FAILED:
                return ThemeManager.dangerTintColor(0.10f);
            default:
                return ThemeManager.accentTintColor(0.04f);
        }
    }

    private static int border(Tone tone) {
        switch (tone) {
            case RUNNING:
                return ThemeManager.accentTintColor(0.45f);
            case OK:
                return ThemeManager.okTintColor(0.45f);
            case WARNING:
                return ThemeManager.warningTintColor(0.45f);
            case FAILED:
                return ThemeManager.dangerTintColor(0.45f);
            default:
                return ThemeManager.accentTintColor(0.20f);
        }
    }

    private static int header(Tone tone) {
        switch (tone) {
            case OK:
                return ThemeManager.okColor();
            case WARNING:
                return ThemeManager.warningColor();
            case FAILED:
                return ThemeManager.dangerColor();
            default:
                return ThemeManager.textColor();
        }
    }
}

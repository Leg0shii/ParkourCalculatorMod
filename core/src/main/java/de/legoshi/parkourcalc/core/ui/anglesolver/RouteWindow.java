package de.legoshi.parkourcalc.core.ui.anglesolver;

import de.legoshi.parkourcalc.core.imgui.RenderInterface;
import de.legoshi.parkourcalc.core.route.RouteGame.Key;
import de.legoshi.parkourcalc.core.route.RouteKeys;
import de.legoshi.parkourcalc.core.route.RouteSpan;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.theme.ColorFade;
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
import java.util.function.Function;

public final class RouteWindow implements RenderInterface {

    public enum Mode {EXTEND, IMPROVE, RECALCULATE}

    public enum Tone {PLAIN, MUTED, RUNNING, OK, WARNING, FAILED}

    public enum Step {NOT_RUN, RUNS, OVER, FAILED}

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
        public Step[] steps = {Step.NOT_RUN, Step.NOT_RUN, Step.NOT_RUN};

        public Panel(Tone tone, String header, double seconds) {
            this.tone = tone;
            this.header = header;
            this.seconds = seconds;
        }

        public Panel steps(Step[] steps) {
            this.steps = steps;
            return this;
        }

        public Panel muted(String label, String text) {
            lines.add(new Line(label, text, Tone.MUTED));
            return this;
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

    public static final String TITLE = "Route";
    public static final String WINDOW_ID = "###route_window";
    private static final float WIN_W = 390f;
    private static final int PANEL_ROWS = 9;
    private static final String TICKS = "Ticks";
    private static final String MODE = "Mode";
    private static final String GOAL = "Goal";
    private static final String CLICKS = "Clicks";
    private static final String WIDEST = "After End";
    private static final String WIDEST_VALUE = "At ticks 11118, 11130 and 11142";
    private static final String SEARCH = "Search";
    private static final String STOP = "Stop";
    private static final String[] LABELS = {TICKS, GOAL, MODE, CLICKS};
    private static final String[] STEPS = {"Search", "Shorten", "Smooth"};
    private static final String[] MODES = {"Extend", "Improve", "Recalculate"};
    private static final String[] MODE_TIPS = {
            "Goes on from the end of your TAS to a new goal block. The rows you already have stay as they are.",
            "Makes the part from Start to End shorter. Starts from your rows and replaces them only with fewer ticks.",
            "Searches the part from Start to End from scratch and ignores your rows there."
                    + " Use it when the way itself is bad or the goal has moved."
                    + " If your rows already reach the goal, it never puts in a longer route."};
    private static final String[] CLICK_CHOICES = {"None", "Allowed"};
    private static final String[] CLICK_TIPS = {
            "Route clicks nothing. Buttons, levers and trapdoors stay as they are.",
            "Route may click a button, a lever or a wooden trapdoor on the way when that moves a trapdoor it needs."
                    + " It turns the camera there, clicks and goes on over the moved trapdoor."
                    + " The shorter path wins, with or without a click."};
    private static final String EXTEND_TICKS_TIP = "Extend goes on from the end of your TAS. Pick Improve or Recalculate to choose the ticks.";
    private static final String START_TIP = "The search begins where your path stands at this tick, with its speed and facing."
            + " Rows before it are never changed.";
    private static final String END_TIP = "The tick where the path has to arrive.";
    private static final String GOAL_TIP = "Where the path has to stand at the last of these ticks.";
    private static final String SEARCH_TIP = "Search, then put the path into your TAS. Ctrl+Z brings your rows back.";
    private static final String STOP_TIP = "Stop the search and keep the shortest path found so far.";

    private final RouteKeys keys;
    private final RouteSpan host;
    private final Function<Key, String> keyName;
    private final ColorFade[] stepFades = {new ColorFade(), new ColorFade(), new ColorFade()};
    private final ColorFade tintFade = new ColorFade();
    private final ColorFade borderFade = new ColorFade();
    private final ColorFade headerFade = new ColorFade();
    private final Settings settings;
    private final Runnable onSettingsChanged;
    private final ImBoolean open = new ImBoolean(false);
    private final ImInt startBuf = new ImInt();
    private final ImInt endBuf = new ImInt();

    public RouteWindow(RouteKeys keys, Function<Key, String> keyName, Settings settings, Runnable onSettingsChanged) {
        this.keys = keys;
        this.keyName = keyName;
        host = keys.span();
        this.settings = settings;
        this.onSettingsChanged = onSettingsChanged;
    }

    @Override
    public void render(ImGuiIO io) {
        open.set(settings.viewRoute);
        if (!open.get()) return;
        float scale = ThemeManager.uiScale();
        ImGui.setNextWindowPos(40f, 90f, ImGuiCond.FirstUseEver);
        float width = Math.max(WIN_W * scale, leastWidth(scale));
        ImGui.setNextWindowSizeConstraints(width, 0f, width, Math.max(200f * scale, io.getDisplaySizeY() - 130f));
        ThemeManager.pushHeaderChrome();
        boolean visible = ImGui.begin(WINDOW_ID, open, ImGuiWindowFlags.NoCollapse | ImGuiWindowFlags.AlwaysAutoResize);
        if (visible) ThemeManager.drawModalTitle(TITLE);
        ThemeManager.popHeaderChrome();
        if (visible) body(scale);
        ImGui.end();
        if (settings.viewRoute != open.get()) {
            settings.viewRoute = open.get();
            onSettingsChanged.run();
        }
    }

    private static float leastWidth(float scale) {
        float pad = ThemeManager.SM * scale;
        float form = labelWidth(scale) + MODES.length * (ImGui.calcTextSize(MODES[2]).x + ThemeManager.SM * scale);
        float box = resultLabelWidth(pad) + ImGui.calcTextSize(WIDEST_VALUE).x + 2f * pad;
        return Math.max(form, box) + 2f * ImGui.getStyle().getWindowPaddingX();
    }

    private static float labelWidth(float scale) {
        float width = 0f;
        for (String l : LABELS) width = Math.max(width, ImGui.calcTextSize(l).x);
        return width + ThemeManager.SM * scale;
    }

    private static float resultLabelWidth(float pad) {
        return ImGui.calcTextSize(WIDEST).x + 2f * pad;
    }

    private void body(float scale) {
        boolean busy = keys.isBusy();
        float labelW = labelWidth(scale);
        Controls.pushInputFrameHeight();
        ticks(labelW, scale, busy);
        if (busy) ImGui.beginDisabled(true);
        goal(labelW);
        SolverWidgets.rowLabel(MODE, labelW);
        int mode = SolverWidgets.segmented("routeMode", MODES, MODE_TIPS, host.mode().ordinal(), ImGui.getContentRegionAvail().x);
        if (mode >= 0 && !busy) host.setMode(Mode.values()[mode]);
        SolverWidgets.rowLabel(CLICKS, labelW);
        int clicks = SolverWidgets.segmented("routeClicks", CLICK_CHOICES, CLICK_TIPS, settings.routeButtons ? 1 : 0, ImGui.getContentRegionAvail().x);
        if (clicks >= 0 && !busy) host.setPressesButtons(clicks == 1);
        if (busy) ImGui.endDisabled();
        Controls.popInputFrameHeight();
        ThemeManager.sectionSpacing();
        action(busy);
        ThemeManager.paddedSeparator();
        panel(scale);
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
        if (!automatic) TooltipUtil.onHover(START_TIP + inBrackets(Key.START));
        ImGui.sameLine(0, gap);
        ThemeManager.pushTextColor(ThemeManager.textDimColor());
        ImGui.alignTextToFramePadding();
        ImGui.text("to");
        ThemeManager.popTextColor();
        ImGui.sameLine(0, gap);
        endBuf.set(host.end() + 1);
        if (Controls.inputInt("##routeEnd", endBuf, fieldW)) host.setEnd(Math.max(0, Math.min(last, endBuf.get() - 1)));
        if (!automatic) TooltipUtil.onHover(END_TIP + inBrackets(Key.END));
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
        ImGui.setCursorPosY(ImGui.getCursorPosY() + ImGui.getStyle().getFramePaddingY());
    }

    private String inBrackets(Key key) {
        String name = keyName.apply(key);
        return name == null || name.isEmpty() ? "" : " (" + name + ")";
    }

    private void action(boolean busy) {
        float width = Math.max(Controls.buttonWidth(SEARCH), Controls.buttonWidth(STOP));
        if (keys.isStopping()) {
            Controls.disabledButton(STOP, width);
        } else if (busy) {
            if (Controls.secondaryButton(STOP, width)) keys.click();
            TooltipUtil.onHover(STOP_TIP + inBrackets(Key.SEARCH));
        } else if (!host.isRunning() && !host.canSearch()) {
            Controls.disabledButton(SEARCH, width);
        } else {
            if (Controls.primaryButton(SEARCH, width)) keys.click();
            TooltipUtil.onHover(SEARCH_TIP + inBrackets(Key.SEARCH));
        }
    }

    private void panel(float scale) {
        float pad = ThemeManager.SM * scale;
        Panel panel = keys.panel();
        double now = ImGui.getTime();
        String clock = Double.isNaN(panel.seconds) ? null : String.format(Locale.ROOT, "%.1fs", panel.seconds);
        float labelW = resultLabelWidth(pad);
        AngleSolverWindow.beginResultChild(Float.MAX_VALUE, tintFade.at(tint(panel.tone, 0.10f, 0.04f), now),
                borderFade.at(tint(panel.tone, 0.45f, 0.20f), now), PANEL_ROWS, pad);
        AngleSolverWindow.drawPanelHeader(panel.header, headerFade.at(header(panel.tone), now), Float.NaN, 0f, panel.tone == Tone.RUNNING, clock, null, pad, scale);
        steps(panel.steps, now);
        for (Line l : panel.lines) {
            if (l.label != null) {
                float left = ImGui.getCursorPosX();
                ThemeManager.pushTextColor(ThemeManager.textMutedColor());
                ImGui.text(l.label);
                ThemeManager.popTextColor();
                ImGui.sameLine();
                ImGui.setCursorPosX(left + labelW);
            }
            ThemeManager.pushTextColor(text(l.tone));
            ImGui.textWrapped(l.text);
            ThemeManager.popTextColor();
        }
        AngleSolverWindow.endResultChild();
    }

    private void steps(Step[] steps, double now) {
        int[] bars = new int[STEPS.length];
        int current = -1;
        for (int i = 0; i < bars.length; i++) {
            bars[i] = stepFades[i].at(bar(steps[i]), now);
            if (steps[i] == Step.RUNS) current = i;
        }
        SolverWidgets.steps(STEPS, bars, current);
    }

    private static int bar(Step step) {
        switch (step) {
            case RUNS:
                return ThemeManager.accentColor();
            case OVER:
                return ThemeManager.okColor();
            case FAILED:
                return ThemeManager.dangerColor();
            default:
                return ThemeManager.hoverColor();
        }
    }

    private static int text(Tone tone) {
        switch (tone) {
            case WARNING:
                return ThemeManager.warningColor();
            case RUNNING:
                return ThemeManager.accentColor();
            case MUTED:
                return ThemeManager.textMutedColor();
            default:
                return ThemeManager.textColor();
        }
    }

    private static int tint(Tone tone, float strong, float plain) {
        switch (tone) {
            case OK:
                return ThemeManager.okTintColor(strong);
            case WARNING:
                return ThemeManager.warningTintColor(strong);
            case FAILED:
                return ThemeManager.dangerTintColor(strong);
            default:
                return ThemeManager.accentTintColor(tone == Tone.RUNNING ? strong : plain);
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

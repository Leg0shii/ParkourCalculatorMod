package de.legoshi.parkourcalc.core.ui.anglesolver;

import de.legoshi.parkourcalc.core.anglesolver.BudgetText;
import de.legoshi.parkourcalc.core.imgui.RenderInterface;
import de.legoshi.parkourcalc.core.route.RouteGame.Key;
import de.legoshi.parkourcalc.core.route.RouteKeys;
import de.legoshi.parkourcalc.core.route.RouteSpan;
import de.legoshi.parkourcalc.core.route.RouteSpan.Run;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.theme.ColorFade;
import de.legoshi.parkourcalc.core.ui.theme.Controls;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import de.legoshi.parkourcalc.core.ui.util.TooltipUtil;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiInputTextFlags;
import imgui.flag.ImGuiTableColumnFlags;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImBoolean;
import imgui.type.ImInt;
import imgui.type.ImString;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public final class RouteWindow implements RenderInterface {

    public enum Tone {PLAIN, MUTED, RUNNING, OK, WARNING, FAILED}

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
        public final List<Line> lines = new ArrayList<Line>();
        public String clock;
        public String stages;
        public float share = Float.NaN;

        public Panel(Tone tone, String header) {
            this.tone = tone;
            this.header = header;
        }

        public static Panel running(String header, float share, String clock, String stages) {
            Panel panel = new Panel(Tone.RUNNING, header);
            panel.share = share;
            panel.clock = clock;
            panel.stages = stages;
            return panel;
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
    private static final int PANEL_ROWS = 8;
    private static final String TICKS = "Ticks";
    private static final String GOAL = "Goal";
    private static final String CLICKS = "Clicks";
    private static final String BUDGET = "Budget";
    private static final String WIDEST = "After End";
    private static final String WIDEST_VALUE = "At ticks 11118, 11130 and 11142";
    private static final String STOP = "Stop";
    private static final String[] LABELS = {TICKS, GOAL, CLICKS, BUDGET};
    private static final Run[] RUNS = Run.values();
    private static final String[] BUTTONS = {"Search", "Improve", "Smooth"};
    private static final String[] BUTTON_TIPS = {
            "Finds a way from Start to the goal, makes it shorter and smooths it. Rows that are already there are replaced.",
            "Looks for a way with fewer ticks from Start to End. Your rows only change when it finds one.",
            "Makes the camera calmer from Start to End. The number of ticks stays the same."};
    private static final String SMOOTH_NOW_TIP = "End the search and smooth the shortest path found so far.";
    private static final float SLIDER_SECONDS = 120f;
    private static final float LEAST_SECONDS = 1f;
    private static final String BUDGET_TIP = "How long each button may run at most. Stop keeps the best path found so far.";
    private static final String BUDGET_FIELD_TIP = "Type a budget outside the slider range, in seconds or milliseconds.";
    private static final String[] CLICK_CHOICES = {"None", "Allowed"};
    private static final String[] CLICK_TIPS = {
            "Route clicks nothing. Buttons, levers and trapdoors stay as they are.",
            "Route may click a button, a lever or a wooden trapdoor on the way when that moves a trapdoor or piston it needs."
                    + " It turns the camera there, clicks and goes on over the moved block."
                    + " The shorter path wins, with or without a click."};
    private static final String START_TIP = "The search begins where your path stands at this tick, with its speed and facing."
            + " Rows before it are never changed.";
    private static final String END_TIP = "The tick where the path has to arrive.";
    private static final String GOAL_TIP = "Where the path has to stand at the last of these ticks. Look at a block and press the goal key to pick the next one.";
    private static final String STOP_TIP = "Stop the search and keep the shortest path found so far.";

    private final RouteKeys keys;
    private final RouteSpan host;
    private final Function<Key, String> keyName;
    private final RunLook look = new RunLook();
    private final ColorFade tintFade = new ColorFade();
    private final ColorFade borderFade = new ColorFade();
    private final ColorFade headerFade = new ColorFade();
    private final Settings settings;
    private final Runnable onSettingsChanged;
    private final ImBoolean open = new ImBoolean(false);
    private final ImInt startBuf = new ImInt();
    private final ImInt endBuf = new ImInt();
    private final ImString endText = new ImString(8);
    private final float[] budgetSlider = new float[1];
    private final ImString budgetText = new ImString(16);
    private boolean budgetTyped;
    private int budgetShown = -1;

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
        float form = labelWidth(scale) + SolverWidgets.segmentedMinWidth(CLICK_CHOICES);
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
        SolverWidgets.rowLabel(CLICKS, labelW);
        int clicks = SolverWidgets.segmented("routeClicks", CLICK_CHOICES, CLICK_TIPS, settings.routeButtons ? 1 : 0, ImGui.getContentRegionAvail().x);
        if (clicks >= 0 && !busy) host.setPressesButtons(clicks == 1);
        budget(labelW, scale);
        if (busy) ImGui.endDisabled();
        Controls.popInputFrameHeight();
        ThemeManager.sectionSpacing();
        action(busy);
        ThemeManager.paddedSeparator();
        panel(scale);
    }

    private void ticks(float labelW, float scale, boolean busy) {
        if (busy) ImGui.beginDisabled(true);
        SolverWidgets.rowLabel(TICKS, labelW);
        ImGui.beginGroup();
        float gap = ImGui.getStyle().getItemInnerSpacing().x;
        float fieldW = Math.max(40f * scale, (ImGui.getContentRegionAvail().x - ImGui.calcTextSize("to").x - 2f * gap) * 0.5f);
        int last = Math.max(0, host.rowCount() - 1);
        startBuf.set(host.start() + 1);
        if (Controls.inputInt("##routeStart", startBuf, fieldW)) host.setStart(Math.max(0, Math.min(last, startBuf.get() - 1)));
        TooltipUtil.onHover(START_TIP + inBrackets(Key.START));
        ImGui.sameLine(0, gap);
        ThemeManager.pushTextColor(ThemeManager.textDimColor());
        ImGui.alignTextToFramePadding();
        ImGui.text("to");
        ThemeManager.popTextColor();
        ImGui.sameLine(0, gap);
        String hint = host.endHint();
        if (hint != null) {
            endText.set("");
            if (Controls.inputTextHint("##routeGoalEnd", hint, endText, fieldW, ImGuiInputTextFlags.CharsDecimal | ImGuiInputTextFlags.EnterReturnsTrue)) end(endText.get(), last);
        } else {
            endBuf.set(host.end() + 1);
            if (Controls.inputInt("##routeEnd", endBuf, fieldW)) host.setEnd(Math.max(0, Math.min(last, endBuf.get() - 1)));
        }
        TooltipUtil.onHover(END_TIP + inBrackets(Key.END));
        ImGui.endGroup();
        if (busy) ImGui.endDisabled();
    }

    private void end(String typed, int last) {
        try {
            host.setEnd(Math.max(0, Math.min(last, Integer.parseInt(typed.trim()) - 1)));
        } catch (NumberFormatException ignored) {
            endText.set("");
        }
    }

    private void budget(float labelW, float scale) {
        SolverWidgets.rowLabel(BUDGET, labelW);
        float gap = ImGui.getStyle().getItemInnerSpacing().x;
        float fieldW = ImGui.calcTextSize("000.0 s").x + 2f * ImGui.getStyle().getFramePaddingX();
        ImGui.setNextItemWidth(Math.max(40f * scale, ImGui.getContentRegionAvail().x - fieldW - gap));
        budgetSlider[0] = Math.min(SLIDER_SECONDS, host.budgetMs() / 1000f);
        if (Controls.sliderFloat("##routeBudget", budgetSlider, LEAST_SECONDS, SLIDER_SECONDS, "%.1f s")) host.setBudgetMs(Math.round(budgetSlider[0] * 10f) * 100);
        TooltipUtil.onHover(BUDGET_TIP);
        ImGui.sameLine(0, gap);
        if (!budgetTyped && host.budgetMs() != budgetShown) {
            budgetShown = host.budgetMs();
            budgetText.set(BudgetText.format(budgetShown));
        }
        ImGui.setNextItemWidth(fieldW);
        boolean entered = ImGui.inputText("##routeBudgetField", budgetText, ImGuiInputTextFlags.EnterReturnsTrue | ImGuiInputTextFlags.AutoSelectAll);
        budgetTyped = ImGui.isItemActive();
        if (entered || ImGui.isItemDeactivatedAfterEdit()) {
            int ms = BudgetText.parseMs(budgetText.get());
            if (ms >= 0) host.setBudgetMs(ms);
            budgetShown = -1;
        }
        TooltipUtil.onHover(BUDGET_FIELD_TIP);
    }

    private void goal(float labelW) {
        String[] lines = host.goalLines();
        SolverWidgets.rowLabel(GOAL, labelW);
        ThemeManager.pushTextColor(host.hasGoal() ? ThemeManager.textColor() : ThemeManager.textMutedColor());
        ImGui.text(lines[0] + "\n" + lines[1]);
        ThemeManager.popTextColor();
        TooltipUtil.onHover(GOAL_TIP + inBrackets(Key.GOAL));
        ImGui.setCursorPosY(ImGui.getCursorPosY() + ImGui.getStyle().getFramePaddingY());
    }

    private String inBrackets(Key key) {
        String name = keyName.apply(key);
        return name == null || name.isEmpty() ? "" : " (" + name + ")";
    }

    private void action(boolean busy) {
        float gap = ImGui.getStyle().getItemSpacingX();
        float width = (ImGui.getContentRegionAvailX() - (RUNS.length - 1) * gap) / RUNS.length;
        Run primary = host.isRunning() ? host.running() : host.primary();
        for (Run run : RUNS) {
            if (run != Run.SEARCH) ImGui.sameLine(0f, gap);
            boolean stops = busy && run == Run.SEARCH;
            String name = stops ? STOP : BUTTONS[run.ordinal()];
            boolean blue = !busy && run == primary;
            if (stops ? keys.isStopping() : !keys.can(run)) {
                Controls.disabledButton(name, width);
                continue;
            }
            if (blue ? Controls.primaryButton(name, width) : Controls.secondaryButton(name, width)) keys.click(run);
            String tip = stops ? STOP_TIP : busy ? SMOOTH_NOW_TIP : BUTTON_TIPS[run.ordinal()];
            TooltipUtil.onHover(tip + (stops || blue ? inBrackets(Key.SEARCH) : ""));
        }
    }

    private void panel(float scale) {
        float pad = ThemeManager.SM * scale;
        Panel panel = keys.panel();
        double now = ImGui.getTime();
        int text = headerFade.at(header(panel.tone), now);
        int tint = tintFade.at(tint(panel.tone, 0.10f, 0.04f), now);
        int border = borderFade.at(tint(panel.tone, 0.45f, 0.20f), now);
        if (panel.tone == Tone.RUNNING) {
            look.runs(panel.header, panel.share);
        } else {
            look.ends(now);
            look.settles(now, text, tint, border);
        }
        AngleSolverWindow.beginResultChild(Float.MAX_VALUE, look.tint, look.border, PANEL_ROWS, pad);
        AngleSolverWindow.drawPanelHeader(look, panel.header, panel.clock, panel.stages, pad, scale);
        boolean table = false;
        for (Line l : panel.lines) {
            if (l.label == null) {
                if (table) ThemeManager.endStandardFormTable();
                table = false;
                ThemeManager.pushTextColor(text(l.tone));
                ImGui.textWrapped(l.text);
                ThemeManager.popTextColor();
                continue;
            }
            if (!table) {
                table = ThemeManager.beginStandardFormTable("##route_result", 2);
                if (!table) break;
                ImGui.tableSetupColumn("label", ImGuiTableColumnFlags.WidthFixed);
                ImGui.tableSetupColumn("value", ImGuiTableColumnFlags.WidthStretch);
            }
            ImGui.tableNextRow();
            ImGui.tableNextColumn();
            ThemeManager.pushTextColor(ThemeManager.textMutedColor());
            ImGui.text(l.label);
            ThemeManager.popTextColor();
            ImGui.tableNextColumn();
            ThemeManager.pushTextColor(text(l.tone));
            AngleSolverWindow.textRightInCell(l.text);
            ThemeManager.popTextColor();
        }
        if (table) ThemeManager.endStandardFormTable();
        AngleSolverWindow.endResultChild();
    }

    private static int text(Tone tone) {
        switch (tone) {
            case WARNING:
                return ThemeManager.warningColor();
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

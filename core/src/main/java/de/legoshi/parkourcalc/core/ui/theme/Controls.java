package de.legoshi.parkourcalc.core.ui.theme;

import imgui.ImGui;
import imgui.ImVec2;
import imgui.callback.ImGuiInputTextCallback;
import imgui.flag.ImGuiInputTextFlags;
import imgui.flag.ImGuiMouseCursor;
import imgui.flag.ImGuiStyleVar;
import imgui.type.ImBoolean;
import imgui.type.ImFloat;
import imgui.type.ImInt;
import imgui.type.ImString;

/** Form-control helpers: every interactive control draws the shared focus ring and routes through ThemeManager state colors. */
public final class Controls {

    private static final float DEFAULT_NUM_WIDTH = 90.0f;
    private static final float FOCUS_RING_THICKNESS = 2.0f;
    private static final float FOCUS_RING_ROUNDING = 3.0f;
    private static final float BUTTON_PAD_X = 10.0f; // one knob: every button's horizontal padding
    private static final float BUTTON_PAD_Y = 6.0f;  // one knob: every button's vertical padding

    // ---- text / numeric inputs -------------------------------------------------

    public static boolean tableInputText(String label, ImString holder, float width, int flags, ImGuiInputTextCallback callback) {
        beginLabeled(label, width);
        boolean changed = ImGui.inputText(idFor(label), holder, flags, callback);
        drawFocusRingIfActive();
        return changed;
    }

    public static boolean inputTextHint(String label, String hint, ImString holder, float width) {
        return inputTextHint(label, hint, holder, width, 0);
    }

    public static boolean tableInputTextHint(String label, String hint, ImString holder, float width) {
        beginLabeled(label, width);
        boolean changed = ImGui.inputTextWithHint(idFor(label), hint, holder);
        drawFocusRingIfActive();
        return changed;
    }

    public static boolean inputTextHint(String label, String hint, ImString holder, float width, int flags) {
        pushInputFrameHeight();
        beginLabeled(label, width);
        boolean changed = ImGui.inputTextWithHint(idFor(label), hint, holder, flags);
        popInputFrameHeight();
        drawFocusRingIfActive();
        return changed;
    }

    public static boolean inputInt(String label, ImInt holder, float width) {
        pushInputFrameHeight();
        beginLabeled(label, width <= 0 ? DEFAULT_NUM_WIDTH : width);
        boolean changed = ImGui.inputInt(idFor(label), holder);
        popInputFrameHeight();
        drawFocusRingIfActive();
        return changed;
    }

    public static boolean decimalField(String label, ImString holder, float width) {
        pushInputFrameHeight();
        beginLabeled(label, width <= 0 ? DEFAULT_NUM_WIDTH : width);
        boolean changed = ImGui.inputText(idFor(label), holder, ImGuiInputTextFlags.CharsDecimal);
        popInputFrameHeight();
        drawFocusRingIfActive();
        return changed;
    }

    // ---- sliders ---------------------------------------------------------------

    public static boolean sliderFloat(String label, float[] ref, float lo, float hi, String fmt) {
        pushInputFrameHeight();
        beginLabeled(label, 0);
        ImGui.pushStyleVar(ImGuiStyleVar.GrabMinSize, ThemeManager.sliderGrabMinSize());
        boolean changed = ImGui.sliderFloat(idFor(label), ref, lo, hi, fmt);
        ImGui.popStyleVar();
        popInputFrameHeight();
        drawFocusRingIfActive();
        return changed;
    }

    public static boolean sliderInt(String label, int[] ref, int lo, int hi, String fmt) {
        pushInputFrameHeight();
        beginLabeled(label, 0);
        ImGui.pushStyleVar(ImGuiStyleVar.GrabMinSize, ThemeManager.sliderGrabMinSize());
        boolean changed = ImGui.sliderInt(idFor(label), ref, lo, hi, fmt);
        ImGui.popStyleVar();
        popInputFrameHeight();
        drawFocusRingIfActive();
        return changed;
    }

    // ---- checkbox / combo ------------------------------------------------------

    public static boolean checkbox(String label, boolean currentValue) {
        pushInputFrameHeight();
        boolean clicked = ImGui.checkbox(label, currentValue);
        popInputFrameHeight();
        drawFocusRingIfActive();
        return clicked;
    }

    public static boolean combo(String label, ImInt selectedIdx, String[] items) {
        return combo(label, selectedIdx, items, 0);
    }

    public static boolean combo(String label, ImInt selectedIdx, String[] items, float width) {
        pushInputFrameHeight();
        beginLabeled(label, width);
        boolean changed = ImGui.combo(idFor(label), selectedIdx, items);
        popInputFrameHeight();
        drawFocusRingIfActive();
        return changed;
    }

    /** Compact combo sized to a tick-table row; skips the button-height padding the standalone combos use. */
    public static boolean tableCombo(String label, ImInt selectedIdx, String[] items, float width) {
        beginLabeled(label, width);
        boolean changed = ImGui.combo(idFor(label), selectedIdx, items);
        drawFocusRingIfActive();
        return changed;
    }

    // ---- buttons ---------------------------------------------------------------

    public static boolean primaryButton(String label) {
        return primaryButton(label, 0f);
    }

    public static boolean primaryButton(String label, float width) {
        ThemeManager.pushPrimaryButton();
        boolean clicked = styledButton(label, width);
        ThemeManager.popPrimaryButton();
        return clicked;
    }

    public static boolean secondaryButton(String label) {
        return styledButton(label, 0f);
    }

    public static boolean secondaryButton(String label, float width) {
        return styledButton(label, width);
    }

    public static boolean dangerButton(String label) {
        return dangerButton(label, 0f);
    }

    public static boolean dangerButton(String label, float width) {
        ThemeManager.pushDangerButton();
        boolean clicked = styledButton(label, width);
        ThemeManager.popDangerButton();
        return clicked;
    }

    /** Non-interactive button styled as a muted frame; the blanket disabled-alpha is locally cancelled so the frame stays readable. */
    public static void disabledButton(String label) {
        disabledButton(label, 0f);
    }

    public static void disabledButton(String label, float width) {
        ThemeManager.pushDisabledButton();
        inertButton(label, width);
        ThemeManager.popDisabledButton();
    }

    public static void disabledDangerButton(String label, float width) {
        ThemeManager.pushDisabledDangerButton();
        inertButton(label, width);
        ThemeManager.popDisabledDangerButton();
    }

    private static void inertButton(String label, float width) {
        ImGui.beginDisabled(true);
        ImGui.pushStyleVar(ImGuiStyleVar.Alpha, 1.0f);
        ImGui.pushStyleVar(ImGuiStyleVar.FramePadding, BUTTON_PAD_X * ThemeManager.uiScale(), BUTTON_PAD_Y * ThemeManager.uiScale());
        ImGui.button(label, width, 0f);
        ImGui.popStyleVar(2);
        ImGui.endDisabled();
    }

    /** On-screen width of a styled button for this label, including the shared BUTTON_PAD_X padding (which the default FramePadding underestimates). */
    public static float buttonHeight() {
        return ImGui.getFontSize() + 2f * BUTTON_PAD_Y * ThemeManager.uiScale();
    }

    public static float buttonWidth(String label) {
        return ImGui.calcTextSize(label).x + 2f * BUTTON_PAD_X * ThemeManager.uiScale();
    }

    /** Advances the cursor so the next styled button of this label sits flush against the content's right edge. */
    public static void cursorToRightAlignedButton(String label) {
        float avail = ImGui.getContentRegionAvail().x;
        float w = buttonWidth(label);
        if (avail > w) ImGui.setCursorPosX(ImGui.getCursorPosX() + avail - w);
    }

    /** Gives standalone inputs the button's vertical FramePadding so they match button height; horizontal padding is left at the style default. Public so custom widgets can wrap themselves to the same height. */
    public static void pushInputFrameHeight() {
        ImGui.pushStyleVar(ImGuiStyleVar.FramePadding, ImGui.getStyle().getFramePadding().x, BUTTON_PAD_Y * ThemeManager.uiScale());
    }

    public static void popInputFrameHeight() {
        ImGui.popStyleVar();
    }

    /** Every button routes through here so they all inherit BUTTON_PAD_* (FramePadding is shared with inputs, so it's pushed only around buttons). */
    private static boolean styledButton(String label, float width) {
        ImGui.pushStyleVar(ImGuiStyleVar.FramePadding, BUTTON_PAD_X * ThemeManager.uiScale(), BUTTON_PAD_Y * ThemeManager.uiScale());
        boolean clicked = width > 0f ? ImGui.button(label, width, 0f) : ImGui.button(label);
        ImGui.popStyleVar();
        drawFocusRingIfActive();
        return clicked;
    }

    // ---- tabs ------------------------------------------------------------------

    public static boolean beginTabBar(String id) {
        // ImGui captures FramePadding here to reserve the bar height; match the per-tab padding so labels stay centered.
        ImGui.pushStyleVar(ImGuiStyleVar.FramePadding, BUTTON_PAD_X * ThemeManager.uiScale(), BUTTON_PAD_Y * ThemeManager.uiScale());
        boolean open = ImGui.beginTabBar(id);
        ImGui.popStyleVar();
        return open;
    }

    public static void endTabBar() {
        ImGui.endTabBar();
    }

    public static boolean beginTab(String label) {
        // No custom focus ring: ImGui marks the active tab as focused, so a ring would show on every click.
        // Keyboard nav still highlights via ImGuiCol.NavHighlight (= FOCUS).
        // Match button sizing: ImGui measures the tab from FramePadding at submit, so push it only around the call.
        ImGui.pushStyleVar(ImGuiStyleVar.FramePadding, BUTTON_PAD_X * ThemeManager.uiScale(), BUTTON_PAD_Y * ThemeManager.uiScale());
        boolean open = ImGui.beginTabItem(label);
        ImGui.popStyleVar();
        return open;
    }

    public static void endTab() {
        ImGui.endTabItem();
    }

    // ---- hyperlink -------------------------------------------------------------

    /** Accent-colored text that underlines and shows a hand cursor on hover; returns true on click. */
    public static boolean hyperlink(String text) {
        ThemeManager.pushTextColor(ThemeManager.accentColor());
        ImGui.text(text);
        ThemeManager.popTextColor();

        ImVec2 min = ImGui.getItemRectMin();
        ImVec2 max = ImGui.getItemRectMax();
        if (ImGui.isItemHovered()) {
            ImGui.setMouseCursor(ImGuiMouseCursor.Hand);
            ImGui.getWindowDrawList().addLine(min.x, max.y, max.x, max.y, ThemeManager.accentColor());
        }
        return ImGui.isItemClicked(0);
    }

    // ---- layout helper for label-control pairs --------------------------------

    public static void labelCell(String label) {
        ImGui.alignTextToFramePadding();
        ImGui.text(label);
    }

    // ---- internals -------------------------------------------------------------

    private static boolean hasVisibleLabel(String label) {
        return label != null && !label.isEmpty() && !label.startsWith("##");
    }

    private static String idFor(String label) {
        if (label == null || label.isEmpty()) return "##unnamed";
        if (label.startsWith("##")) return label;
        return "##" + label;
    }

    private static void beginLabeled(String label, float width) {
        if (hasVisibleLabel(label)) {
            ImGui.alignTextToFramePadding();
            ImGui.text(label);
            ImGui.sameLine();
        }
        if (width > 0) ImGui.setNextItemWidth(width);
    }

    private static void drawFocusRingIfActive() {
        if (!ImGui.isItemActive() && !ImGui.isItemFocused()) return;
        ImVec2 min = ImGui.getItemRectMin();
        ImVec2 max = ImGui.getItemRectMax();
        ImGui.getWindowDrawList().addRect(
                min.x + 1.0f, min.y + 1.0f, max.x - 1.0f, max.y - 1.0f,
                ThemeManager.focusColor(),
                FOCUS_RING_ROUNDING,
                0,
                FOCUS_RING_THICKNESS
        );
    }
}

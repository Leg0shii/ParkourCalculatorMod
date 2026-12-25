package de.legoshi.parkourcalc.core.ui.anglesolver;

import de.legoshi.parkourcalc.core.ui.theme.Controls;
import de.legoshi.parkourcalc.core.ui.theme.Fonts;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import de.legoshi.parkourcalc.core.ui.util.TooltipUtil;
import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImVec2;
import imgui.flag.ImDrawFlags;

/**
 * Immediate-mode widgets the Angle Solver needs that aren't in {@code Controls}:
 * segmented control, spinner, delete-x, grip dots, triangles, row label. All chrome
 * is drawn from {@code ThemeManager} colors; directional glyphs are drawn as triangles
 * because the in-game font only rasterizes Latin / Cyrillic / Japanese ranges.
 */
public final class SolverWidgets {

    private static final float ROUND = 3f;
    private static final float SEG_PAD_X = 12f;

    private static float s() {
        return ThemeManager.uiScale();
    }

    private static float textY(float mnY, float h) {
        return mnY + (h - ImGui.getFontSize()) * 0.5f;
    }

    public static void triangleDown(ImDrawList dl, float cx, float cy, float r, int col) {
        dl.addTriangleFilled(cx - r, cy - r * 0.6f, cx + r, cy - r * 0.6f, cx, cy + r * 0.7f, col);
    }

    public static void triangleRight(ImDrawList dl, float cx, float cy, float r, int col) {
        dl.addTriangleFilled(cx - r * 0.6f, cy - r, cx - r * 0.6f, cy + r, cx + r * 0.7f, cy, col);
    }

    public static void gripDots(ImDrawList dl, float x, float cy, int col) {
        float scale = s();
        float dot = 1.1f * scale;
        float gx = 2.2f * scale;
        float gy = 3.0f * scale;
        for (int c = 0; c < 2; c++) {
            for (int r = 0; r < 3; r++) {
                dl.addCircleFilled(x + c * gx, cy + (r - 1) * gy, dot, col, 6);
            }
        }
    }

    public static float gripWidth() {
        return 4f * s();
    }

    public static float deleteXWidth() {
        return ImGui.calcTextSize("×").x + 8f * s();
    }

    public static boolean deleteX(String id) {
        float scale = s();
        float h = ImGui.getFrameHeight();
        boolean clicked = ImGui.invisibleButton(id, deleteXWidth(), h);
        boolean hover = ImGui.isItemHovered();
        ImVec2 mn = ImGui.getItemRectMin();
        ImGui.getWindowDrawList().addText(mn.x + 4f * scale, mn.y + (h - ImGui.getFontSize()) * 0.5f,
                hover ? ThemeManager.dangerColor() : ThemeManager.textDimColor(), "×");
        return clicked;
    }

    /** Rotating ring of dots (a busy indicator); glyph-free so it renders on any loader font. {@code t}
     *  is elapsed seconds, used only to advance the head. */
    public static void spinner(ImDrawList dl, float cx, float cy, float radius, float dotR, int color, double t) {
        int n = 8;
        int head = (int) (t * 10.0) % n;
        if (head < 0) head += n;
        int rgb = color & 0xFFFFFF;
        for (int i = 0; i < n; i++) {
            double ang = -Math.PI / 2.0 + (2.0 * Math.PI * i) / n;
            float x = cx + (float) (Math.cos(ang) * radius);
            float y = cy + (float) (Math.sin(ang) * radius);
            int dist = (head - i + n) % n;
            float alpha = 0.15f + 0.85f * (1.0f - dist / (float) n);
            int col = rgb | (((int) (alpha * 255f) & 0xFF) << 24);
            dl.addCircleFilled(x, y, dotR, col, 8);
        }
    }

    public static void progressStrip(String id, float fraction, int fill, String text) {
        float scale = s();
        float h = ImGui.getFrameHeight();
        float w = ImGui.getContentRegionAvail().x;
        ImDrawList dl = ImGui.getWindowDrawList();
        ImVec2 mn = ImGui.getCursorScreenPos();
        ImGui.dummy(w, h);
        float mxX = mn.x + w;
        float mxY = mn.y + h;
        float r = ROUND * scale;
        dl.addRectFilled(mn.x, mn.y, mxX, mxY, ThemeManager.panelColor(), r);
        float f = Math.max(0f, Math.min(1f, fraction));
        if (f > 0f) {
            float fx = mn.x + Math.max(2f * r, w * f);
            dl.pushClipRect(mn.x, mn.y, Math.min(mxX, fx), mxY, true);
            dl.addRectFilled(mn.x, mn.y, mxX, mxY, fill, r);
            dl.popClipRect();
        }
        dl.addRect(mn.x, mn.y, mxX, mxY, ThemeManager.borderColor(), r, 0, 1f);
        if (text != null && !text.isEmpty()) {
            ImVec2 ts = ImGui.calcTextSize(text);
            dl.addText(mn.x + (w - ts.x) * 0.5f, textY(mn.y, h), ThemeManager.textColor(), text);
        }
    }

    public static void steps(String[] labels, int[] bars, int current) {
        float scale = s();
        float gap = ThemeManager.SM * scale;
        float bar = 3f * scale;
        float lift = ThemeManager.XS * scale;
        float full = ImGui.getContentRegionAvail().x;
        float w = (full - gap * (labels.length - 1)) / labels.length;
        ImVec2 at = ImGui.getCursorScreenPos();
        ImDrawList dl = ImGui.getWindowDrawList();
        for (int i = 0; i < labels.length; i++) {
            float x = at.x + i * (w + gap);
            dl.addRectFilled(x, at.y, x + w, at.y + bar, bars[i], bar * 0.5f);
            if (i == current) Fonts.pushBold();
            dl.addText(x, at.y + bar + lift, i == current ? ThemeManager.textColor() : ThemeManager.textMutedColor(), labels[i]);
            if (i == current) Fonts.popBold();
        }
        ImGui.dummy(full, bar + 2f * lift + ImGui.getTextLineHeight());
    }

    public static void rowLabel(String text, float minWidth) {
        float startX = ImGui.getCursorPosX();
        ImGui.alignTextToFramePadding();
        ImGui.text(text);
        ImGui.sameLine();
        if (ImGui.getCursorPosX() < startX + minWidth) {
            ImGui.setCursorPosX(startX + minWidth);
        }
    }

    public static float segmentedMinWidth(String[] labels) {
        float maxText = 0f;
        for (String l : labels) maxText = Math.max(maxText, ImGui.calcTextSize(l).x);
        return labels.length * (maxText + 2f * SEG_PAD_X * s());
    }

    /** Single-choice segmented control. {@code fillWidth} > 0 splits that total width evenly across the segments so the control aligns to a form column. Returns the clicked index, or -1 if none this frame. */
    public static int segmented(String id, String[] labels, int selected, float fillWidth) {
        return segmented(id, labels, null, selected, fillWidth);
    }

    /** Segmented control with an optional per-segment hover tooltip; null array or null entries show none. */
    public static int segmented(String id, String[] labels, String[] tooltips, int selected, float fillWidth) {
        return segmented(id, labels, tooltips, selected, fillWidth, -1, false);
    }

    public static final int DROPDOWN_CLICKED = -2;
    private static float dropdownLeft;
    private static float dropdownBottom;

    public static float dropdownLeft() {
        return dropdownLeft;
    }

    public static float dropdownBottom() {
        return dropdownBottom;
    }

    public static float dropdownArrowWidth() {
        return ImGui.getFrameHeight();
    }

    private static boolean splitMainHovered;
    private static boolean splitArrowHovered;

    public static boolean splitMainHovered() {
        return splitMainHovered;
    }

    public static boolean splitArrowHovered() {
        return splitArrowHovered;
    }

    public static int splitButton(String id, String label, boolean enabled, boolean dropdownOpen) {
        float scale = s();
        float h = Controls.buttonHeight();
        float mainW = Controls.buttonWidth(label);
        float arrowW = h;
        ImDrawList dl = ImGui.getWindowDrawList();
        ImGui.pushID(id);
        boolean mainClicked = ImGui.invisibleButton("main", mainW, h) && enabled;
        ImVec2 mn = ImGui.getItemRectMin();
        ImVec2 mx = ImGui.getItemRectMax();
        splitMainHovered = ImGui.isItemHovered();
        boolean mainActive = ImGui.isItemActive();
        ImGui.sameLine(0, 0);
        boolean arrowClicked = ImGui.invisibleButton("arrow", arrowW, h);
        ImVec2 amn = ImGui.getItemRectMin();
        ImVec2 amx = ImGui.getItemRectMax();
        splitArrowHovered = ImGui.isItemHovered();
        boolean arrowActive = ImGui.isItemActive();
        dropdownLeft = amn.x;
        dropdownBottom = amx.y;
        ImGui.popID();

        int border = enabled ? ThemeManager.accentBorderColor() : ThemeManager.borderColor();
        int text = enabled ? ThemeManager.bgDarkColor() : ThemeManager.textMutedColor();
        int mainFill = fill(enabled, splitMainHovered, mainActive);
        int arrowFill = fill(enabled, splitArrowHovered || dropdownOpen, arrowActive);
        float round = ImGui.getStyle().getFrameRounding();
        dl.addRectFilled(mn.x, mn.y, mx.x, mx.y, mainFill, round, ImDrawFlags.RoundCornersLeft);
        dl.addRectFilled(amn.x, amn.y, amx.x, amx.y, arrowFill, round, ImDrawFlags.RoundCornersRight);
        dl.addLine(amn.x, amn.y, amn.x, amx.y, border, 1f);
        dl.addRect(mn.x, mn.y, amx.x, amx.y, border, round, ImDrawFlags.RoundCornersAll, 1f);
        ImVec2 ts = ImGui.calcTextSize(label);
        dl.addText(mn.x + (mx.x - mn.x - ts.x) * 0.5f, textY(mn.y, h), text, label);
        float cx = (amn.x + amx.x) * 0.5f;
        float cy = (amn.y + amx.y) * 0.5f;
        if (dropdownOpen) triangleDown(dl, cx, cy, 3.3f * scale, text);
        else triangleRight(dl, cx, cy, 3.3f * scale, text);
        if (mainClicked) return 0;
        if (arrowClicked) return DROPDOWN_CLICKED;
        return -1;
    }

    private static int fill(boolean enabled, boolean hovered, boolean active) {
        if (!enabled) return ThemeManager.panelColor();
        if (active) return ThemeManager.accentActiveColor();
        if (hovered) return ThemeManager.accentHoverColor();
        return ThemeManager.accentColor();
    }

    public static int segmented(String id, String[] labels, String[] tooltips, int selected, float fillWidth,
                                int dropdownIndex, boolean dropdownOpen) {
        float scale = s();
        float h = ImGui.getFrameHeight();
        ImDrawList dl = ImGui.getWindowDrawList();
        boolean locked = ImGui.getStyle().getAlpha() < 1f;
        int onBg = locked ? ThemeManager.hoverColor() : ThemeManager.accentColor();
        int offBg = locked ? ThemeManager.panelColor() : ThemeManager.hoverColor();
        int border = ThemeManager.borderColor();
        int onText = locked ? ThemeManager.textMutedColor() : ThemeManager.bgDarkColor();
        int offText = locked ? ThemeManager.textDimColor() : ThemeManager.textMutedColor();

        int clicked = -1;
        float left = 0, right = 0, top = 0, bottom = 0;
        float segW = fillWidth > 0f ? fillWidth / labels.length : 0f;
        ImGui.pushID(id);
        for (int i = 0; i < labels.length; i++) {
            float w = segW > 0f ? segW : ImGui.calcTextSize(labels[i]).x + 2f * SEG_PAD_X * scale;
            boolean dropdown = i == dropdownIndex;
            float arrowW = dropdown ? dropdownArrowWidth() : 0f;
            if (segW <= 0f) w += arrowW;
            if (i > 0) ImGui.sameLine(0, 0);
            if (ImGui.invisibleButton("seg" + i, w - arrowW, h)) clicked = i;
            ImVec2 mn = ImGui.getItemRectMin();
            ImVec2 mx = ImGui.getItemRectMax();
            boolean on = i == selected;
            boolean hover = ImGui.isItemHovered();
            if (dropdown) {
                ImGui.sameLine(0, 0);
                if (ImGui.invisibleButton("seg" + i + "arrow", arrowW, h)) clicked = DROPDOWN_CLICKED;
                ImVec2 amn = ImGui.getItemRectMin();
                ImVec2 amx = ImGui.getItemRectMax();
                boolean arrowHover = ImGui.isItemHovered();
                dropdownLeft = amn.x;
                dropdownBottom = amx.y;
                int arrowFill = on ? onBg : (arrowHover && !locked ? ThemeManager.accentTintColor(0.18f) : offBg);
                dl.addRectFilled(amn.x, amn.y, amx.x, amx.y, arrowFill, 0f);
                dl.addLine(amn.x, amn.y, amn.x, amx.y, border, 1f);
                float cx = (amn.x + amx.x) * 0.5f;
                float cy = (amn.y + amx.y) * 0.5f;
                int arrowCol = on ? onText : offText;
                if (dropdownOpen) triangleDown(dl, cx, cy, 3.3f * scale, arrowCol);
                else triangleRight(dl, cx, cy, 3.3f * scale, arrowCol);
            }
            if (i == 0) { left = mn.x; top = mn.y; bottom = mx.y; }
            right = mx.x + arrowW;
            if (hover && tooltips != null && i < tooltips.length && tooltips[i] != null) {
                TooltipUtil.wrappedTooltip(tooltips[i]);
            }
            int fill = on ? onBg : (hover && !locked ? ThemeManager.accentTintColor(0.18f) : offBg);
            dl.addRectFilled(mn.x, mn.y, mx.x, mx.y, fill, 0f);
            if (i > 0) dl.addLine(mn.x, mn.y, mn.x, mx.y, border, 1f);
            ImVec2 ts = ImGui.calcTextSize(labels[i]);
            float tx = mn.x + (mx.x - mn.x - ts.x) * 0.5f;
            float ty = textY(mn.y, h);
            if (on) Fonts.pushBold();
            dl.addText(tx, ty, on ? onText : offText, labels[i]);
            if (on) Fonts.popBold();
        }
        dl.addRect(left, top, right, bottom, border, ROUND * scale, 0, 1f);
        ImGui.popID();
        return clicked;
    }
}

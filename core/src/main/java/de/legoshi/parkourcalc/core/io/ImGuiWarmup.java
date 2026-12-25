package de.legoshi.parkourcalc.core.io;

import imgui.ImDrawData;
import imgui.ImDrawList;
import imgui.ImFont;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.ImGuiInputTextCallbackData;
import imgui.ImGuiStyle;
import imgui.ImVec2;
import imgui.ImVec4;
import imgui.callback.ImGuiInputTextCallback;
import imgui.flag.ImDrawFlags;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiHoveredFlags;
import imgui.flag.ImGuiInputTextFlags;
import imgui.flag.ImGuiKey;
import imgui.flag.ImGuiPopupFlags;
import imgui.flag.ImGuiSelectableFlags;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiTableBgTarget;
import imgui.flag.ImGuiTableColumnFlags;
import imgui.flag.ImGuiTableFlags;
import imgui.flag.ImGuiTableRowFlags;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImInt;
import imgui.type.ImString;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

final class ImGuiWarmup {

    private static final int WARMUP_FRAMES = 300;

    private ImGuiWarmup() {
    }

    static void run(AtomicBoolean cancel) {
        if (cancel.get()) return;
        boolean created = false;
        try {
            ImGui.createContext();
            created = true;
            ImGuiIO io = ImGui.getIO();
            io.setIniFilename(null);
            io.setDisplaySize(1280f, 720f);
            io.setDisplayFramebufferScale(1f, 1f);
            ImFont font = io.getFonts().addFontDefault();
            io.getFonts().build();
            io.setFontDefault(font);
            ImGui.styleColorsDark();

            ImString str = new ImString(32);
            str.set("0.000000");
            ImInt intBuf = new ImInt(0);
            float[] floatBuf = new float[]{0f};
            int[] intArr = new int[]{0};
            String[] comboItems = new String[]{"a", "b"};
            ImVec2 v2 = new ImVec2();
            ImVec4 v4 = new ImVec4();
            ImGuiInputTextCallback cb = new ImGuiInputTextCallback() {
                @Override
                public void accept(ImGuiInputTextCallbackData data) {
                }
            };
            int tableFlags = ImGuiTableFlags.RowBg | ImGuiTableFlags.SizingFixedFit
                    | ImGuiTableFlags.BordersOuter | ImGuiTableFlags.BordersInnerV;
            int cbFlags = ImGuiInputTextFlags.CallbackAlways | ImGuiInputTextFlags.CallbackCharFilter;

            for (int i = 0; i < WARMUP_FRAMES; i++) {
                if (cancel.get()) break;
                ImGuiIO frameIo = ImGui.getIO();
                frameIo.setDisplaySize(1280f, 720f);
                frameIo.setDisplayFramebufferScale(1f, 1f);
                frameIo.setDeltaTime(1f / 60f);
                frameIo.setMousePos(-1f, -1f);
                frameIo.getMousePos(v2);
                frameIo.setMouseDown(0, false);
                frameIo.setMouseWheel(frameIo.getMouseWheel());
                frameIo.setKeyCtrl(false);
                frameIo.setKeyShift(false);
                frameIo.setKeyAlt(false);
                frameIo.setKeySuper(false);
                frameIo.setKeysDown(0, frameIo.getKeysDown(0));
                frameIo.getKeyAlt();
                frameIo.getKeyShift();
                frameIo.getWantTextInput();
                frameIo.getWantSetMousePos();
                frameIo.getDisplaySizeX();

                ImGui.newFrame();
                ImGuiStyle st = ImGui.getStyle();
                st.getCellPadding();
                st.getFramePadding();
                st.getItemSpacing();
                st.getWindowPadding();
                st.getScrollbarSize();
                st.getFrameRounding();

                ImGui.setNextWindowPos(0f, 0f, ImGuiCond.Always);
                ImGui.setNextWindowSize(800f, 600f, ImGuiCond.Always);
                ImGui.setNextWindowSizeConstraints(100f, 100f, 2000f, 2000f);
                ImGui.pushStyleVar(ImGuiStyleVar.FramePadding, 4f, 2f);
                ImGui.pushStyleVar(ImGuiStyleVar.Alpha, 1f);
                ImGui.pushStyleColor(ImGuiCol.Header, 0f, 0f, 0f, 0f);
                ImGui.pushStyleColor(ImGuiCol.Text, 0xFFFFFFFF);
                if (ImGui.begin("##warmup", ImGuiWindowFlags.MenuBar | ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoCollapse)) {
                    if (ImGui.beginMenuBar()) {
                        if (ImGui.beginMenu("F", true)) {
                            ImGui.menuItem("M");
                            ImGui.endMenu();
                        }
                        ImGui.endMenuBar();
                    }
                    ImGui.getWindowPos();
                    ImGui.getWindowSize();
                    ImGui.getWindowPosX();
                    ImGui.getWindowPosY();
                    ImGui.getWindowWidth();
                    ImGui.getWindowHeight();
                    ImGui.getScrollY();
                    ImGui.getFrameHeight();
                    ImGui.getFontSize();
                    ImGui.getTextLineHeight();
                    ImGui.getContentRegionAvail();
                    ImGui.getContentRegionAvailX();
                    ImGui.getContentRegionAvailY();
                    ImGui.getCursorPosX();
                    ImGui.getCursorPosY();
                    ImGui.getCursorScreenPos();
                    ImGui.setCursorPosX(ImGui.getCursorPosX());
                    ImGui.setCursorPosY(ImGui.getCursorPosY());
                    ImGui.colorConvertFloat4ToU32(1f, 1f, 1f, 1f);
                    ImGui.getColorU32(ImGuiCol.Text);
                    ImGui.pushFont(font);
                    ImGui.calcTextSize("Sample");
                    ImGui.popFont();
                    ImDrawList dl = ImGui.getWindowDrawList();
                    ImGui.getForegroundDrawList();
                    dl.pushClipRect(0f, 0f, 100f, 100f, false);
                    dl.addRectFilled(0f, 0f, 10f, 10f, 0xFF000000);
                    dl.addRectFilled(0f, 0f, 10f, 10f, 0xFF000000, 2f);
                    dl.addRectFilled(0f, 0f, 10f, 10f, 0xFF000000, 2f, ImDrawFlags.RoundCornersAll);
                    dl.addRectFilledMultiColor(0f, 0f, 10f, 10f, 0, 0, 0, 0);
                    dl.addRect(0f, 0f, 10f, 10f, 0xFF000000, 2f, 0, 1f);
                    dl.addLine(0f, 0f, 10f, 10f, 0xFF000000, 1f);
                    dl.addTriangleFilled(0f, 0f, 5f, 0f, 2f, 5f, 0xFF000000);
                    dl.addCircle(5f, 5f, 2f, 0xFF000000, 8, 1f);
                    dl.addCircleFilled(5f, 5f, 2f, 0xFF000000, 8);
                    dl.addText(0f, 0f, 0xFFFFFFFF, "1");
                    dl.popClipRect();

                    ImGui.beginChild("##wc", 0f, 300f, false, ImGuiWindowFlags.AlwaysVerticalScrollbar);
                    if (ImGui.beginTable("##wt", 3, tableFlags, 0f, 0f)) {
                        ImGui.tableSetupColumn("a", ImGuiTableColumnFlags.WidthFixed, 40f);
                        ImGui.tableSetupColumn("b", ImGuiTableColumnFlags.WidthFixed, 60f);
                        ImGui.tableSetupColumn("c", ImGuiTableColumnFlags.WidthStretch, 1f);
                        ImGui.tableSetupScrollFreeze(0, 1);
                        ImGui.tableNextRow(ImGuiTableRowFlags.Headers, 24f);
                        ImGui.tableSetBgColor(ImGuiTableBgTarget.RowBg0, 0xFF111111);
                        ImGui.tableSetBgColor(ImGuiTableBgTarget.RowBg1, 0x20FFFFFF);
                        ImGui.tableSetColumnIndex(0);
                        ImGui.tableHeader("##a");
                        ImGui.tableNextRow();
                        ImGui.tableNextRow(0, 24f);
                        ImGui.tableNextColumn();
                        ImGui.pushID(i);
                        ImGui.pushID("k");
                        ImGui.alignTextToFramePadding();
                        ImGui.selectable("##s1", false, 0);
                        ImGui.selectable("##s2", false, ImGuiSelectableFlags.SpanAllColumns | ImGuiSelectableFlags.AllowItemOverlap, 0f, 20f);
                        ImGui.getItemRectMin();
                        ImGui.getItemRectMax();
                        ImGui.isItemHovered();
                        ImGui.isItemActive();
                        ImGui.isItemFocused();
                        ImGui.isItemClicked();
                        ImGui.isItemClicked(0);
                        ImGui.isItemActivated();
                        ImGui.isItemDeactivated();
                        ImGui.setCursorScreenPos(0f, 0f);
                        ImGui.invisibleButton("##ib", 12f, 20f);
                        ImGui.tableNextColumn();
                        ImGui.setNextItemWidth(50f);
                        ImGui.inputText("##it", str, cbFlags, cb);
                        ImGui.inputInt("##ii", intBuf);
                        ImGui.tableNextColumn();
                        ImGui.getColumnWidth();
                        ImGui.dummy(4f, 4f);
                        ImGui.sameLine();
                        ImGui.sameLine(0f, 2f);
                        ImGui.text("x");
                        ImGui.textDisabled("y");
                        ImGui.textWrapped("z");
                        ImGui.button("b1");
                        ImGui.button("b2", 20f, 0f);
                        ImGui.beginDisabled(true);
                        ImGui.endDisabled();
                        ImGui.combo("##cb", intBuf, comboItems);
                        ImGui.sliderFloat("##sf", floatBuf, 0f, 1f, "%.1f");
                        ImGui.sliderInt("##si", intArr, 0, 10, "%d");
                        ImGui.checkbox("##ck", false);
                        ImGui.separator();
                        ImGui.popID();
                        ImGui.popID();
                        ImGui.endTable();
                    }
                    ImGui.isWindowHovered(ImGuiHoveredFlags.ChildWindows);
                    ImGui.isWindowFocused(0);
                    ImGui.isMouseHoveringRect(0f, 0f, 10f, 10f);
                    ImGui.getMousePos();
                    ImGui.isMouseDown(0);
                    ImGui.isMouseClicked(0);
                    ImGui.isMouseReleased(0);
                    ImGui.isMouseDragging(0);
                    ImGui.isKeyPressed(ImGui.getKeyIndex(ImGuiKey.Delete));
                    ImGui.isPopupOpen("", ImGuiPopupFlags.AnyPopup);
                    if (ImGui.beginPopup("##wp")) ImGui.endPopup();
                    ImGui.endChild();
                }
                ImGui.end();
                ImGui.popStyleColor();
                ImGui.popStyleColor(1);
                ImGui.popStyleVar();
                ImGui.popStyleVar(1);
                ImGui.render();

                ImDrawData dd = ImGui.getDrawData();
                int lists = dd.getCmdListsCount();
                dd.getDisplayPos(v2);
                dd.getDisplaySize(v2);
                dd.getFramebufferScale(v2);
                for (int c = 0; c < lists; c++) {
                    dd.getCmdListVtxBufferSize(c);
                    dd.getCmdListIdxBufferSize(c);
                    dd.getCmdListVtxBufferData(c);
                    dd.getCmdListIdxBufferData(c);
                    int cmds = dd.getCmdListCmdBufferSize(c);
                    if (cmds > 0) {
                        dd.getCmdListCmdBufferElemCount(c, 0);
                        dd.getCmdListCmdBufferIdxOffset(c, 0);
                        dd.getCmdListCmdBufferVtxOffset(c, 0);
                        dd.getCmdListCmdBufferTextureId(c, 0);
                        dd.getCmdListCmdBufferClipRect(c, 0, v4);
                    }
                }
                String.format(Locale.ROOT, "% 12.6f", 0.123456f);
            }
        } catch (Throwable ignored) {
        } finally {
            if (created) {
                try {
                    ImGui.destroyContext();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}

package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.imgui.RenderInterface;
import de.legoshi.parkourcalc.core.perf.Perf;
import de.legoshi.parkourcalc.core.ui.theme.Modal;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.flag.ImGuiConfigFlags;
import imgui.flag.ImGuiPopupFlags;

import java.util.ArrayList;
import java.util.List;

/** Visibility gate for registered overlays. isControlPanelOpen() = main UI visible. */
public class OverlayManager implements RenderInterface {

    private final List<RenderInterface> overlays = new ArrayList<>();
    private boolean uiOpen = false;
    private boolean needsClosePass = false;

    public OverlayManager() {}

    public void register(RenderInterface overlay) {
        overlays.add(overlay);
    }

    public void setControlPanelOpen(boolean open) {
        if (this.uiOpen && !open) {
            this.needsClosePass = true;
        }
        this.uiOpen = open;
    }

    public boolean isControlPanelOpen() {
        return uiOpen;
    }

    public void tickAlways() {
        tickAlways(true);
    }

    public void tickAlways(boolean allowDetached) {
        for (int i = 0; i < overlays.size(); i++) {
            overlays.get(i).tickAlways(uiOpen, allowDetached);
        }
    }

    public boolean hasVisibleContent(boolean allowDetached) {
        if (uiOpen || needsClosePass) return true;
        if (!allowDetached) return false;
        for (int i = 0; i < overlays.size(); i++) {
            if (overlays.get(i).hasDetachedContent()) return true;
        }
        return false;
    }

    @Override
    public void render(ImGuiIO io) {
        render(io, true);
    }

    /** allowDetached=false hides the pinned (detached) panels, e.g. while a blocking MC screen is open. */
    public void render(ImGuiIO io, boolean allowDetached) {
        if (!ThemeManager.isApplied()) ThemeManager.apply(1.0f);
        Perf.frame();
        for (int i = 0; i < overlays.size(); i++) {
            RenderInterface overlay = overlays.get(i);
            if (uiOpen) {
                overlay.render(io);
            } else if (allowDetached) {
                overlay.renderDetached(io);
            } else if (needsClosePass) {
                overlay.dismissTransientPopups();
            }
        }
        escapeClosesPopups(io);
        Modal.endFrame();
        if (!uiOpen) {
            needsClosePass = false;
        }
    }

    private void escapeClosesPopups(ImGuiIO io) {
        boolean popupOpen = uiOpen && ImGui.isPopupOpen("", ImGuiPopupFlags.AnyPopupId | ImGuiPopupFlags.AnyPopupLevel);
        if (popupOpen && !Modal.anyFocused()) {
            io.addConfigFlags(ImGuiConfigFlags.NavEnableKeyboard);
        } else {
            io.removeConfigFlags(ImGuiConfigFlags.NavEnableKeyboard);
        }
    }
}

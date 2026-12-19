package de.legoshi.parkourcalc.fabric.imgui;

import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import de.legoshi.parkourcalc.core.io.ImGuiNativeCache;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.theme.Fonts;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import de.legoshi.parkourcalc.fabric.FabricParkourCalculator;
import imgui.ImFont;
import imgui.ImFontConfig;
import imgui.ImFontGlyphRangesBuilder;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.gl3.ImGuiImplGl3;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.backend.opengl.FrameBufferAttachment;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import org.apache.commons.io.IOUtils;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Manages ImGui initialization, rendering lifecycle, and cleanup.
 */
public final class ImGuiImpl {

    private static final String FONT_PATH = "/assets/parkourcalculatormod/fonts/JetBrainsMono-Regular.ttf";
    private static final String BOLD_FONT_PATH = "/assets/parkourcalculatormod/fonts/JetBrainsMono-Bold.ttf";
    private static final int BASE_FONT_SIZE = 18;
    private static final String INI_FILENAME = "parkourcalculator.ini";

    private static final ImGuiSdlPlatform platform = new ImGuiSdlPlatform();
    private static final ImGuiImplGl3 imGuiGl3 = new ImGuiImplGl3();

    private static Settings settings;
    private static IntConsumer autoScaleResolver;
    private static byte[] regularFontData;
    private static byte[] boldFontData;
    private static short[] glyphRanges;
    private static int appliedScaleIndex = -1;

    private ImGuiImpl() {}

    public static void create(Settings settingsRef, IntConsumer autoScaleResolverRef) {
        settings = settingsRef;
        autoScaleResolver = autoScaleResolverRef;

        ImGuiNativeCache.awaitPrepared();
        ImGui.createContext();

        ImGuiIO io = ImGui.getIO();
        io.setIniFilename(INI_FILENAME);

        int initialIdx = resolveScaleIndex(settings.scaleIndex);
        configureFontsForScale(initialIdx);
        applyThemeAndScale(initialIdx);

        platform.init();
        normalizePixelStore();
        imGuiGl3.init("#version 150");
        io.getFonts().clearTexData();
    }

    public static void beginImGuiRendering() {
        autoScaleResolver.accept(currentFramebufferHeight());
        applyPendingScale();
        bindMinecraftFramebuffer();

        platform.newFrame();
        // the platform layer feeds the polled cursor pos into ImGui during newFrame, so the
        // off-screen override below has to run AFTER it to win.
        if (!FabricParkourCalculator.isUiFocused()) {
            ImGuiIO io = ImGui.getIO();
            io.setMousePos(-Float.MAX_VALUE, -Float.MAX_VALUE);
            for (int i = 0; i < 5; i++) {
                io.setMouseDown(i, false);
            }
        }
        ImGui.newFrame();
    }

    private static int resolveScaleIndex(int idx) {
        return idx < 0 || idx >= Settings.PRESET_SCALES.length ? Settings.DEFAULT_SCALE_INDEX : idx;
    }

    private static void applyPendingScale() {
        int desired = resolveScaleIndex(settings.scaleIndex);
        if (desired == appliedScaleIndex) return;
        configureFontsForScale(desired);
        normalizePixelStore();
        int lastActiveTexture = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        int lastTexture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        try {
            imGuiGl3.updateFontsTexture();
        } finally {
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, lastTexture);
            GL13C.glActiveTexture(lastActiveTexture);
        }
        ImGui.getIO().getFonts().clearTexData();
        applyThemeAndScale(desired);
    }

    public static void onHidden() {
        platform.resetTextInput();
    }

    private static void applyThemeAndScale(int newIdx) {
        ThemeManager.apply(Settings.PRESET_SCALES[newIdx], settings.scrollbarSize, settings.scrollbarGrabMinSize);
        appliedScaleIndex = newIdx;
    }

    private static void normalizePixelStore() {
        GL11C.glPixelStorei(GL11C.GL_UNPACK_ALIGNMENT, 4);
        GL11C.glPixelStorei(GL11C.GL_UNPACK_ROW_LENGTH, 0);
        GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_ROWS, 0);
        GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_PIXELS, 0);
        GL21C.glBindBuffer(GL21C.GL_PIXEL_UNPACK_BUFFER, 0);
    }

    public static void endImGuiRendering() {
        ImGui.render();
        GL33C.glBindSampler(0, 0);
        imGuiGl3.renderDrawData(ImGui.getDrawData());

        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
    }

    public static void dispose() {
        imGuiGl3.dispose();
        platform.dispose();

        ImGui.destroyContext();
    }

    public static void keyCallback(int scancode, int keycode, int action) {
        platform.keyCallback(scancode, keycode, action);
    }

    public static void charCallback(int codepoint) {
        platform.charCallback(codepoint);
    }

    public static void mouseButtonCallback(int button, int action) {
        platform.mouseButtonCallback(button, action);
    }

    public static void scrollCallback(double xOffset, double yOffset) {
        platform.scrollCallback(xOffset, yOffset);
    }

    private static int currentFramebufferHeight() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return 0;
        RenderTarget fb = mc.gameRenderer.mainRenderTarget();
        return fb == null ? 0 : fb.height;
    }

    private static void bindMinecraftFramebuffer() {
        RenderTarget framebuffer = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        GlDevice glDevice = (GlDevice) ((FrontendGpuDevice) RenderSystem.getDevice()).backend;
        FrameBufferAttachment color = (GlTexture) Objects.requireNonNull(framebuffer.getColorTexture());
        int framebufferId = glDevice.frameBufferCache()
                .getFbo(glDevice.directStateAccess(), Collections.singletonList(color), null);

        GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebufferId);
        GL11C.glViewport(0, 0, framebuffer.width, framebuffer.height);
    }

    private static void configureFontsForScale(int scaleIdx) {
        ImGuiIO io = ImGui.getIO();
        io.getFonts().clear();

        if (glyphRanges == null) glyphRanges = buildGlyphRanges();
        if (regularFontData == null) regularFontData = readFontBytes(FONT_PATH);
        if (boldFontData == null) boldFontData = readFontBytes(BOLD_FONT_PATH);

        ImFontConfig config = new ImFontConfig();
        config.setGlyphRanges(glyphRanges);

        int px = Math.round(BASE_FONT_SIZE * Settings.PRESET_SCALES[scaleIdx]);
        ImFont regular = io.getFonts().addFontFromMemoryTTF(regularFontData, px, config);
        ImFont bold = io.getFonts().addFontFromMemoryTTF(boldFontData, px, config);

        io.getFonts().build();
        config.destroy();
        io.setFontDefault(regular);
        Fonts.setBoldFont(bold);
    }

    private static byte[] readFontBytes(String path) {
        try (InputStream fontStream = ImGuiImpl.class.getResourceAsStream(path)) {
            Objects.requireNonNull(fontStream, "Font not found: " + path);
            return IOUtils.toByteArray(fontStream);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load font: " + path, e);
        }
    }

    private static short[] buildGlyphRanges() {
        ImFontGlyphRangesBuilder builder = new ImFontGlyphRangesBuilder();
        builder.addRanges(ImGui.getIO().getFonts().getGlyphRangesDefault());
        builder.addRanges(ImGui.getIO().getFonts().getGlyphRangesCyrillic());
        return builder.buildRanges();
    }
}
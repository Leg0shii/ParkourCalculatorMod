package de.legoshi.parkourcalc.forge.core.lwjgl2;

import com.github.koxx12dev.fuckyou.ImGuiLwjgl2;
import de.legoshi.parkourcalc.core.io.ImGuiNativeCache;
import de.legoshi.parkourcalc.core.perf.Perf;
import de.legoshi.parkourcalc.core.ui.OverlayManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.theme.Fonts;
import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;
import imgui.ImFont;
import imgui.ImFontConfig;
import imgui.ImFontGlyphRangesBuilder;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.callback.ImStrConsumer;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Shared ImGui lifecycle for the Forge 1.8.9 / 1.12.2 loaders, both of which run on
 * LWJGL 2. Knows nothing about Forge, Minecraft, or LWJGL 2 input; call sites feed
 * it the current framebuffer dimensions, and Forge wiring stays per-loader.
 */
public final class Lwjgl2ImGuiHost {

    private static final String FONT_PATH = "/assets/parkourcalculatormod/fonts/JetBrainsMono-Regular.ttf";
    private static final String BOLD_FONT_PATH = "/assets/parkourcalculatormod/fonts/JetBrainsMono-Bold.ttf";
    private static final int BASE_FONT_SIZE = 18;
    private static final String INI_FILENAME = "parkourcalculator.ini";

    private final OverlayManager overlayManager;
    private final Settings settings;
    private final IntConsumer autoScaleResolver;
    private final BooleanSupplier isUiFocused;
    private BooleanSupplier isEditingYaw = () -> false;
    private BooleanSupplier allowDetached = () -> true;
    private final ImGuiLwjgl2 imguiLwjgl2 = new ImGuiLwjgl2();
    private final ImGuiGl3Compat imguiGl3 = new ImGuiGl3Compat();

    private byte[] regularFontData;
    private byte[] boldFontData;
    private short[] glyphRanges;
    private final MissedClicks clicks = new MissedClicks();
    private boolean initialized;
    private boolean initFailed;
    private long lastFrameNanos;
    private int appliedScaleIndex = -1;

    public Lwjgl2ImGuiHost(OverlayManager overlayManager, Settings settings, IntConsumer autoScaleResolver, BooleanSupplier isUiFocused) {
        this.overlayManager = overlayManager;
        this.settings = settings;
        this.autoScaleResolver = autoScaleResolver;
        this.isUiFocused = isUiFocused;
    }

    /** Yaw-cell row nav is driven loader-side via the GuiScreen; suppress the shim's native Tab-out while editing. */
    public void setEditingYawSupplier(BooleanSupplier isEditingYaw) {
        this.isEditingYaw = isEditingYaw;
    }

    /** False while a blocking MC screen is open, so the pinned panels stay hidden behind it. */
    public void setAllowDetachedSupplier(BooleanSupplier allowDetached) {
        this.allowDetached = allowDetached;
    }

    /** GuiScreen relays typed chars here; MC drains LWJGL2's queue before the shim sees them. */
    public void forwardChar(char codepoint) {
        if (codepoint == 0) return;
        imguiLwjgl2.charCallback(codepoint);
    }

    public void forwardMouse(int button, boolean down, int x, int y) {
        clicks.event(button, down, x, y);
    }

    private void showMissedClicks(int displayHeight) {
        ImGuiIO io = ImGui.getIO();
        for (int b = 0; b < MissedClicks.BUTTONS; b++) {
            int[] shown = clicks.frame(b, Mouse.isButtonDown(b));
            if (shown == null) continue;
            io.setMousePos(shown[1], displayHeight - shown[2] - 1);
            io.setMouseDown(b, shown[0] == 1);
        }
    }

    public void renderFrame(int displayWidth, int displayHeight) {
        if (initFailed) return;
        boolean allow = allowDetached.getAsBoolean();
        overlayManager.tickAlways(allow);
        if (!overlayManager.hasVisibleContent(allow)) return;
        autoScaleResolver.accept(displayHeight);
        try {
            ensureInitialized();
        } catch (Throwable t) {
            // Disable the overlay instead of crashing the client on every render tick.
            initFailed = true;
            System.err.println("[ParkourCalculator] ImGui overlay init failed; overlay disabled");
            t.printStackTrace();
            return;
        }
        applyPendingScale();

        long now = System.nanoTime();
        float deltaSeconds = Math.max(1e-4f, (now - lastFrameNanos) / 1_000_000_000f);
        lastFrameNanos = now;

        // Shim's newFrame signature is (displayWidth, displayHeight, deltaTime). Wrong
        // order silently breaks rendering: ImGuiGl3Compat.renderDrawData early-returns when
        // displaySize * framebufferScale rounds to zero, even though ImGui still
        // generates vertices. Call this from a render hook that fires while MC's main
        // framebuffer is still bound (Forge 1.8.9 / 1.12.2: RenderTickEvent.END), so
        // our draws end up in framebufferMc and get composited by its later blit.
        imguiLwjgl2.newFrame(displayWidth, displayHeight, deltaSeconds);

        ImGuiIO modifierIo = ImGui.getIO();
        modifierIo.setKeyCtrl(Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL));
        modifierIo.setKeyShift(Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT));
        modifierIo.setKeyAlt(Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU));

        // imguiLwjgl2 polls LWJGL2 directly; pinned overlays would still see play-mode clicks.
        if (!isUiFocused.getAsBoolean()) {
            ImGuiIO io = ImGui.getIO();
            io.setMousePos(-Float.MAX_VALUE, -Float.MAX_VALUE);
            for (int i = 0; i < 5; i++) {
                io.setMouseDown(i, false);
            }
            clicks.reset();
        } else {
            showMissedClicks(displayHeight);
        }
        // Always drain so the delta doesn't accumulate while play mode hides the UI.
        int dwheel = Mouse.getDWheel();
        if (isUiFocused.getAsBoolean() && dwheel != 0) {
            ImGuiIO io = ImGui.getIO();
            io.setMouseWheel(io.getMouseWheel() + dwheel / 120f);
        }

        if (isEditingYaw.getAsBoolean()) {
            ImGui.getIO().setKeysDown(Keyboard.KEY_TAB, false);
        }
        long tNew = Perf.now();
        ImGui.newFrame();
        Perf.stop("imgui.newFrame", tNew);
        long tOv = Perf.now();
        overlayManager.render(ImGui.getIO(), allow);
        Perf.stop("imgui.overlays", tOv);
        long tRen = Perf.now();
        ImGui.render();
        Perf.stop("imgui.render", tRen);
        long tGl = Perf.now();
        imguiGl3.renderDrawData(ImGui.getDrawData());
        Perf.stop("imgui.gl3Draw", tGl);
    }

    private void ensureInitialized() {
        if (initialized) return;
        ImGuiNativeCache.awaitPrepared();
        ImGui.createContext();
        ImGui.getIO().setIniFilename(INI_FILENAME);
        imguiLwjgl2.init();
        installGuardedClipboardCopy();
        int initialIdx = resolveScaleIndex(settings.scaleIndex);
        configureFontsForScale(initialIdx);
        imguiGl3.init();
        applyThemeAndScale(initialIdx);
        lastFrameNanos = System.nanoTime();
        initialized = true;
    }

    private static void installGuardedClipboardCopy() {
        ImGui.getIO().setSetClipboardTextFn(new ImStrConsumer() {
            @Override
            public void accept(String text) {
                AwtClipboard.setString(text);
            }
        });
    }

    private static int resolveScaleIndex(int idx) {
        return idx < 0 || idx >= Settings.PRESET_SCALES.length ? Settings.DEFAULT_SCALE_INDEX : idx;
    }

    private void applyPendingScale() {
        int desired = resolveScaleIndex(settings.scaleIndex);
        if (desired == appliedScaleIndex) return;
        configureFontsForScale(desired);
        imguiGl3.updateFontsTexture();
        applyThemeAndScale(desired);
    }

    private void applyThemeAndScale(int newIdx) {
        ThemeManager.apply(Settings.PRESET_SCALES[newIdx], settings.scrollbarSize, settings.scrollbarGrabMinSize);
        appliedScaleIndex = newIdx;
    }

    private void configureFontsForScale(int scaleIdx) {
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

    private static short[] buildGlyphRanges() {
        ImFontGlyphRangesBuilder builder = new ImFontGlyphRangesBuilder();
        builder.addRanges(ImGui.getIO().getFonts().getGlyphRangesDefault());
        return builder.buildRanges();
    }

    private static byte[] readFontBytes(String path) {
        try (InputStream fontStream = Lwjgl2ImGuiHost.class.getResourceAsStream(path)) {
            Objects.requireNonNull(fontStream, "Font not found: " + path);
            ByteArrayOutputStream buf = new ByteArrayOutputStream(fontStream.available());
            byte[] chunk = new byte[8192];
            int n;
            while ((n = fontStream.read(chunk)) != -1) {
                buf.write(chunk, 0, n);
            }
            return buf.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load font: " + path, e);
        }
    }
}

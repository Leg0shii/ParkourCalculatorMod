package de.legoshi.parkourcalc.core.render;

import de.legoshi.parkourcalc.core.BlockOverrideWorld;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import de.legoshi.parkourcalc.core.ui.Settings;

import java.util.function.Supplier;

public final class WorldMarks {

    public interface Glow {
        boolean shown();

        void render(GlowPen pen);
    }

    private final Settings settings;
    private final BlockOverrideWorld blocks;
    private final Supplier<Glow> glow;

    public WorldMarks(Settings settings, BlockOverrideWorld blocks, Supplier<Glow> glow) {
        this.settings = settings;
        this.blocks = blocks;
        this.glow = glow;
    }

    public boolean shown() {
        return BlockOverrideOutlines.shouldRender(settings, blocks);
    }

    public boolean glows() {
        Glow now = glow.get();
        return now != null && now.shown();
    }

    public void render(BoxRenderer faces) {
        BlockOverrideOutlines.render(faces, settings, blocks);
    }

    public void renderGlow(BoxRenderer faces, double camX, double camY, double camZ) {
        glow.get().render(new GlowPen(faces, camX, camY, camZ, BoxStyle.pathMaxDistanceSq(settings)));
    }

    static void line(BoxRenderer faces, double ax, double ay, double az, double bx, double by, double bz, double width, int argb) {
        double dx = bx - ax;
        double dy = by - ay;
        double dz = bz - az;
        double flat = Math.hypot(dx, dz);
        double length = Math.hypot(flat, dy);
        if (length < 1.0e-6) return;
        double h = width * 0.5;
        double sx = flat < 1.0e-9 ? h : -dz / flat * h;
        double sz = flat < 1.0e-9 ? 0.0 : dx / flat * h;
        ribbon(faces, ax, ay, az, bx, by, bz, sx, 0.0, sz, argb);
        ribbon(faces, ax, ay, az, bx, by, bz, dy * sz / length, (dz * sx - dx * sz) / length, -dy * sx / length, argb);
    }

    private static void ribbon(BoxRenderer faces, double ax, double ay, double az, double bx, double by, double bz,
                               double x, double y, double z, int argb) {
        faces.drawTriangle(ax - x, ay - y, az - z, ax + x, ay + y, az + z, bx + x, by + y, bz + z, argb);
        faces.drawTriangle(ax - x, ay - y, az - z, bx + x, by + y, bz + z, bx - x, by - y, bz - z, argb);
    }
}

package de.legoshi.parkourcalc.core.render;

import de.legoshi.parkourcalc.core.BlockOverrideWorld;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import de.legoshi.parkourcalc.core.ui.Settings;

import java.util.function.Supplier;

public final class WorldMarks {

    private static final double LINE_WIDTH = 0.02;
    private static final double END_HALF = 0.1;
    private static final double END_HEIGHT = 0.02;
    private static final double FAINTEST = 0.35;

    private final Settings settings;
    private final BlockOverrideWorld blocks;
    private final Supplier<double[]> closestTry;

    public WorldMarks(Settings settings, BlockOverrideWorld blocks, Supplier<double[]> closestTry) {
        this.settings = settings;
        this.blocks = blocks;
        this.closestTry = closestTry;
    }

    public boolean shown() {
        return isWay(closestTry.get()) || BlockOverrideOutlines.shouldRender(settings, blocks);
    }

    public void render(BoxRenderer faces) {
        BlockOverrideOutlines.render(faces, settings, blocks);
        double[] way = closestTry.get();
        if (isWay(way)) closest(faces, way, BoxStyle.routeClosestArgb(settings));
    }

    private static boolean isWay(double[] way) {
        return way != null && way.length >= 6;
    }

    private static void closest(BoxRenderer faces, double[] way, int argb) {
        int last = way.length - 3;
        for (int i = 0; i < last; i += 3) {
            line(faces, way[i], way[i + 1], way[i + 2], way[i + 3], way[i + 4], way[i + 5], LINE_WIDTH,
                    faded(argb, FAINTEST + (1.0 - FAINTEST) * (i + 3) / last));
        }
        faces.drawBox(new AABB(new Vec3dCore(way[last] - END_HALF, way[last + 1], way[last + 2] - END_HALF),
                new Vec3dCore(way[last] + END_HALF, way[last + 1] + END_HEIGHT, way[last + 2] + END_HALF)), argb);
    }

    private static int faded(int argb, double share) {
        return (int) Math.round(255.0 * ArgbColor.alpha(argb) * share) << 24 | argb & 0xFFFFFF;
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

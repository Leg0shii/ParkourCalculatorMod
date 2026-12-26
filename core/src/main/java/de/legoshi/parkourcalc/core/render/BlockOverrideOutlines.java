package de.legoshi.parkourcalc.core.render;

import de.legoshi.parkourcalc.core.BlockOverrideWorld;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import de.legoshi.parkourcalc.core.ui.Settings;

import java.util.List;

public final class BlockOverrideOutlines {

    public static final double PREVIEW_SCALE = 1.75;
    private static final double INSET = 0.002;
    private static final int DASHES_PER_EDGE = 4;
    private static final double DASH_FILL = 0.55;

    private BlockOverrideOutlines() {
    }

    public static boolean shouldRender(Settings settings, BlockOverrideWorld world) {
        if (world == null || !world.isAvailable()) return false;
        if (world.isReplaying() && !settings.blockOverrideOutlinesDuringReplay) return false;
        return world.preview() != null || world.previewButton() != null || (settings.viewBlockOverrides && !world.rows().isEmpty());
    }

    public static void render(BoxRenderer faces, Settings settings, BlockOverrideWorld world) {
        if (!shouldRender(settings, world)) return;
        double thickness = BoxStyle.blockOverrideOutlineWidth(settings);
        int[] preview = world.preview();
        if (preview != null) {
            cube(faces, preview[0], preview[1], preview[2], world.previewArgb(), false, thickness * PREVIEW_SCALE);
        }
        if (world.previewButton() != null) button(faces, world, world.previewButton(), BoxStyle.blockOverrideSelectedArgb(settings), thickness);
        if (!settings.viewBlockOverrides) return;
        int row = world.viewRow();
        int placed = BoxStyle.blockOverridePlacedArgb(settings);
        int ahead = BoxStyle.blockOverrideAheadArgb(settings);
        int selected = BoxStyle.blockOverrideSelectedArgb(settings);
        BlockOverride chosen = world.selected();
        for (BlockOverride b : world.rows()) {
            if (!b.spec().valid()) continue;
            boolean active = b.activeAtRow(row);
            int argb = b == chosen ? selected : active ? placed : ahead;
            shape(faces, world.shape(b.block), b.x, b.y, b.z, argb, !active && !(b == chosen && b.waits()), thickness);
        }
        if (chosen != null && world.previewButton() == null && chosen.button() != null && chosen.spec().valid()) button(faces, world, chosen, selected, thickness);
    }

    private static void button(BoxRenderer faces, BlockOverrideWorld world, BlockOverride row, int argb, double thickness) {
        int[] at = row.button();
        List<AABB> boxes = world.shapeAt(at[0], at[1], at[2]);
        shape(faces, boxes, at[0], at[1], at[2], argb, false, thickness);
        Vec3dCore from = middle(boxes, at[0], at[1], at[2]);
        Vec3dCore to = middle(world.shape(row.block), row.x, row.y, row.z);
        WorldMarks.line(faces, from.x, from.y, from.z, to.x, to.y, to.z, thickness, argb);
    }

    private static Vec3dCore middle(List<AABB> boxes, int x, int y, int z) {
        AABB box = boxes.get(0);
        return new Vec3dCore(x + (box.min.x + box.max.x) / 2.0, y + (box.min.y + box.max.y) / 2.0, z + (box.min.z + box.max.z) / 2.0);
    }

    private static void shape(BoxRenderer faces, List<AABB> boxes, int bx, int by, int bz, int argb, boolean dashed, double thickness) {
        for (AABB box : boxes) {
            edges(faces, bx + box.min.x, by + box.min.y, bz + box.min.z, bx + box.max.x, by + box.max.y, bz + box.max.z,
                    argb, dashed, thickness);
        }
    }

    private static void cube(BoxRenderer faces, int bx, int by, int bz, int argb, boolean dashed, double thickness) {
        edges(faces, bx, by, bz, bx + 1, by + 1, bz + 1, argb, dashed, thickness);
    }

    private static void edges(BoxRenderer faces, double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                              int argb, boolean dashed, double thickness) {
        double x0 = minX - INSET;
        double y0 = minY - INSET;
        double z0 = minZ - INSET;
        double x1 = maxX + INSET;
        double y1 = maxY + INSET;
        double z1 = maxZ + INSET;
        edge(faces, x0, y0, z0, x1, y0, z0, argb, dashed, thickness);
        edge(faces, x1, y0, z0, x1, y1, z0, argb, dashed, thickness);
        edge(faces, x1, y1, z0, x0, y1, z0, argb, dashed, thickness);
        edge(faces, x0, y1, z0, x0, y0, z0, argb, dashed, thickness);
        edge(faces, x0, y0, z1, x1, y0, z1, argb, dashed, thickness);
        edge(faces, x1, y0, z1, x1, y1, z1, argb, dashed, thickness);
        edge(faces, x1, y1, z1, x0, y1, z1, argb, dashed, thickness);
        edge(faces, x0, y1, z1, x0, y0, z1, argb, dashed, thickness);
        edge(faces, x0, y0, z0, x0, y0, z1, argb, dashed, thickness);
        edge(faces, x1, y0, z0, x1, y0, z1, argb, dashed, thickness);
        edge(faces, x0, y1, z0, x0, y1, z1, argb, dashed, thickness);
        edge(faces, x1, y1, z0, x1, y1, z1, argb, dashed, thickness);
    }

    private static void edge(BoxRenderer faces, double ax, double ay, double az, double dx, double dy, double dz,
                             int argb, boolean dashed, double thickness) {
        if (!dashed) {
            segment(faces, ax, ay, az, dx, dy, dz, 0.0, 1.0, argb, thickness);
            return;
        }
        for (int i = 0; i < DASHES_PER_EDGE; i++) {
            double t0 = (double) i / DASHES_PER_EDGE;
            segment(faces, ax, ay, az, dx, dy, dz, t0, t0 + DASH_FILL / DASHES_PER_EDGE, argb, thickness);
        }
    }

    private static void segment(BoxRenderer faces, double ax, double ay, double az, double dx, double dy, double dz,
                                double t0, double t1, int argb, double thickness) {
        double h = thickness * 0.5;
        double lx = ax != dx ? ax + (dx - ax) * t0 : ax - h;
        double hx = ax != dx ? ax + (dx - ax) * t1 : ax + h;
        double ly = ay != dy ? ay + (dy - ay) * t0 : ay - h;
        double hy = ay != dy ? ay + (dy - ay) * t1 : ay + h;
        double lz = az != dz ? az + (dz - az) * t0 : az - h;
        double hz = az != dz ? az + (dz - az) * t1 : az + h;
        faces.drawBox(new AABB(
                new Vec3dCore(Math.min(lx, hx), Math.min(ly, hy), Math.min(lz, hz)),
                new Vec3dCore(Math.max(lx, hx), Math.max(ly, hy), Math.max(lz, hz))), argb);
    }
}

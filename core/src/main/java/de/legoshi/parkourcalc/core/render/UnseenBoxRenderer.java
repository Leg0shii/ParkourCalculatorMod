package de.legoshi.parkourcalc.core.render;

import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.sim.AABB;

final class UnseenBoxRenderer implements BoxRenderer {

    private final BoxRenderer renderer;

    UnseenBoxRenderer(BoxRenderer renderer) {
        this.renderer = renderer;
    }

    @Override
    public void drawBox(AABB box, int argb) {
        renderer.drawBox(new AABB(box.min, box.min), 0);
    }

    @Override
    public void drawLine(double x1, double y1, double z1, double x2, double y2, double z2, int argb) {
        renderer.drawLine(x1, y1, z1, x1, y1, z1, 0);
    }

    @Override
    public void drawTriangle(double x1, double y1, double z1, double x2, double y2, double z2, double x3, double y3, double z3, int argb) {
        renderer.drawTriangle(x1, y1, z1, x1, y1, z1, x1, y1, z1, 0);
    }
}

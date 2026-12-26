package de.legoshi.parkourcalc.core.render;

import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;

public final class Triangles implements BoxRenderer {

    public final List<Integer> corners = new ArrayList<Integer>();
    public final List<AABB> boxes = new ArrayList<AABB>();

    @Override
    public void drawBox(AABB box, int argb) {
        boxes.add(box);
    }

    @Override
    public void drawLine(double x1, double y1, double z1, double x2, double y2, double z2, int argb) {
    }

    @Override
    public void drawTriangle(double x1, double y1, double z1, double x2, double y2, double z2, double x3, double y3, double z3, int argb) {
        drawTriangle(x1, y1, z1, x2, y2, z2, x3, y3, z3, argb, argb, argb);
    }

    @Override
    public void drawTriangle(double x1, double y1, double z1, double x2, double y2, double z2, double x3, double y3, double z3, int argb1, int argb2, int argb3) {
        if (Double.isNaN(x1 + y1 + z1 + x2 + y2 + z2 + x3 + y3 + z3)) throw new AssertionError("a corner is nowhere");
        corners.add(argb1);
        corners.add(argb2);
        corners.add(argb3);
    }
}

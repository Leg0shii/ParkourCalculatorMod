package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Collections;
import java.util.List;

public interface BlockGrid {

    enum Kind { OPEN, SOLID, WATER, CLIMB, STEP, THIN }

    double STEP_HEIGHT = 0.6;
    double FULL_AREA = 0.9;

    Kind kind(int x, int y, int z);

    default List<AABB> boxes(int x, int y, int z) {
        return Collections.emptyList();
    }

    static Kind classify(List<AABB> boxes, int x, int y, int z) {
        if (boxes == null || boxes.isEmpty()) return Kind.OPEN;
        double high = 0.0;
        boolean low = false;
        for (AABB b : boxes) {
            double ax = Math.max(b.min.x, x);
            double bx = Math.min(b.max.x, x + 1.0);
            double az = Math.max(b.min.z, z);
            double bz = Math.min(b.max.z, z + 1.0);
            double area = Math.max(0.0, bx - ax) * Math.max(0.0, bz - az);
            if (b.max.y - y > STEP_HEIGHT) {
                high += area;
            } else if (area >= FULL_AREA) {
                low = true;
            }
        }
        if (high >= FULL_AREA) return Kind.SOLID;
        if (low) return Kind.STEP;
        return Kind.THIN;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Collections;
import java.util.List;

public interface BlockGrid {

    enum Kind { OPEN, SOLID, WATER, CLIMB }

    Kind kind(int x, int y, int z);

    default List<AABB> boxes(int x, int y, int z) {
        return Collections.emptyList();
    }
}

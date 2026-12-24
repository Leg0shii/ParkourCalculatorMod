package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.routesearch.BlockGrid.Kind;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DistanceFieldTest {

    private static final Vec3dCore START = new Vec3dCore(0.5, 0.0, 0.5);

    @Test
    public void shapesAreClassifiedByHeightAndArea() {
        assertEquals(Kind.STEP, BlockGrid.classify(java.util.Collections.singletonList(
                new AABB(new Vec3dCore(0, 0, 0), new Vec3dCore(1, 0.5, 1))), 0, 0, 0));
        assertEquals(Kind.SOLID, BlockGrid.classify(java.util.Collections.singletonList(
                new AABB(new Vec3dCore(0, 0, 0), new Vec3dCore(1, 1, 1))), 0, 0, 0));
        assertEquals(Kind.THIN, BlockGrid.classify(java.util.Collections.singletonList(
                new AABB(new Vec3dCore(0.4375, 0, 0.5), new Vec3dCore(0.5625, 1, 1))), 0, 0, 0));
        assertEquals(Kind.STEP, BlockGrid.classify(java.util.Collections.singletonList(
                new AABB(new Vec3dCore(0, 0, 0), new Vec3dCore(1, 0.1875, 1))), 0, 0, 0));
        assertEquals(Kind.OPEN, BlockGrid.classify(java.util.Collections.<AABB>emptyList(), 0, 0, 0));
    }

    @Test
    public void aLadderCellIsEnteredTouchingItsBox() {
        AABB ladder = new AABB(new Vec3dCore(4, 48, 8442.875), new Vec3dCore(5, 49, 8443));
        double[] free = DistanceField.freeArea(4, 8442, java.util.Collections.singletonList(ladder));
        assertEquals(4.0, free[0], 1e-9);
        assertEquals(5.0, free[1], 1e-9);
        assertEquals(8442.475, free[2], 1e-9);
        assertEquals(8442.575, free[3], 1e-9);
        assertEquals(8442.9375, free[5], 1e-9);
    }

    private static DistanceField build(Grid g, AABB goal) {
        return DistanceField.build(g, START, goal, 8, 8, new DistanceField.Costs());
    }

    private static AABB goalOnTop(int x, int feetY, int z) {
        return new AABB(new Vec3dCore(x, feetY, z), new Vec3dCore(x + 1, feetY, z + 1));
    }

    private static Grid floor() {
        return new Grid().box(Kind.SOLID, -8, -1, -8, 12, -1, 8);
    }

    private static final class Grid implements BlockGrid {
        private final Map<Long, Kind> cells = new HashMap<Long, Kind>();
        private final Map<Long, java.util.List<AABB>> shapes = new HashMap<Long, java.util.List<AABB>>();

        Grid withBoxes(int x, int y, int z, AABB box) {
            shapes.put(key(x, y, z), java.util.Collections.singletonList(box));
            return this;
        }

        @Override
        public java.util.List<AABB> boxes(int x, int y, int z) {
            java.util.List<AABB> b = shapes.get(key(x, y, z));
            return b == null ? java.util.Collections.<AABB>emptyList() : b;
        }

        Grid box(Kind kind, int x0, int y0, int z0, int x1, int y1, int z1) {
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        cells.put(key(x, y, z), kind);
                    }
                }
            }
            return this;
        }

        @Override
        public Kind kind(int x, int y, int z) {
            Kind k = cells.get(key(x, y, z));
            return k == null ? Kind.OPEN : k;
        }

        private static long key(int x, int y, int z) {
            return ((long) (x & 0xFFFFF) << 40) | ((long) (y & 0xFFFFF) << 20) | (z & 0xFFFFF);
        }
    }
}

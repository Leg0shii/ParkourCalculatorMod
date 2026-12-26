package de.legoshi.parkourcalc.core.render;

import de.legoshi.parkourcalc.core.BlockOverrideWorld;
import de.legoshi.parkourcalc.core.FakeMinecraftAccess;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WorldMarksTest {

    private final List<Integer> alphas = new ArrayList<Integer>();
    private final List<AABB> boxes = new ArrayList<AABB>();
    private double[] way;

    private final BoxRenderer faces = new BoxRenderer() {
        @Override
        public void drawBox(AABB box, int argb) {
            boxes.add(box);
        }

        @Override
        public void drawLine(double x1, double y1, double z1, double x2, double y2, double z2, int argb) {
        }

        @Override
        public void drawTriangle(double x1, double y1, double z1, double x2, double y2, double z2,
                                 double x3, double y3, double z3, int argb) {
            alphas.add(argb >>> 24);
        }
    };

    @Test
    public void theClosestTryGetsStrongerTowardsItsEnd() {
        WorldMarks marks = new WorldMarks(new Settings(), new BlockOverrideWorld(new InputData(), new SelectionManager(new FakeMinecraftAccess())), () -> way);
        assertFalse(marks.shown());
        way = new double[]{0, 64, 0};
        assertFalse(marks.shown());
        way = new double[]{0, 64, 0, 0.3, 64.4, 0, 0.6, 64.7, 0.1, 0.9, 64.9, 0.2};
        assertTrue(marks.shown());
        marks.render(faces);
        assertEquals(12, alphas.size());
        assertTrue("" + alphas, alphas.get(0) > 80 && alphas.get(0) < alphas.get(4) && alphas.get(4) < alphas.get(8));
        assertEquals(1, boxes.size());
        assertEquals(64.9, boxes.get(0).min.y, 1.0e-9);
    }
}

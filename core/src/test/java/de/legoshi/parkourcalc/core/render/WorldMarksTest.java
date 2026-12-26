package de.legoshi.parkourcalc.core.render;

import de.legoshi.parkourcalc.core.BlockOverrideWorld;
import de.legoshi.parkourcalc.core.FakeMinecraftAccess;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WorldMarksTest {

    private static final double[] WAY = {0, 64, 0, 0.3, 64.4, 0, 0.6, 64.7, 0.1, 0.9, 64.9, 0.2};

    private final Triangles faces = new Triangles();
    private final Settings settings = new Settings();
    private boolean glows;
    private double[] way = WAY;

    private final WorldMarks marks = new WorldMarks(settings, new BlockOverrideWorld(new InputData(), new SelectionManager(new FakeMinecraftAccess())), () -> new WorldMarks.Glow() {
        @Override
        public boolean shown() {
            return glows;
        }

        @Override
        public void render(GlowPen pen) {
            pen.strip(way, 0.2, 0x336699, 1.0, true, true);
        }
    });

    @Test
    public void aSoftLineFadesToItsSides() {
        assertFalse(marks.glows());
        glows = true;
        assertTrue(marks.glows());
        assertFalse(marks.shown());
        marks.renderGlow(faces, 0.0, 66.0, 5.0);
        assertEquals(12, faces.corners.size() / 3);
        long clear = faces.corners.stream().filter(corner -> corner >>> 24 == 0).count();
        long full = faces.corners.stream().filter(corner -> corner >>> 24 == 255).count();
        assertEquals(faces.corners.size(), clear + full);
        assertEquals(clear, full);
        assertTrue(faces.corners.stream().allMatch(corner -> (corner & 0xFFFFFF) == 0x336699));
    }

    @Test
    public void nothingIsDrawnBeyondTheRenderDistance() {
        settings.unlimitedPathRender = false;
        settings.pathRenderDistance = 20;
        marks.renderGlow(faces, 0.0, 66.0, 40.0);
        assertEquals(0, faces.corners.size());
        marks.renderGlow(faces, 0.0, 66.0, 10.0);
        assertEquals(12, faces.corners.size() / 3);
    }

    @Test
    public void aJumpArcStartsAndEndsOnItsBlocks() {
        double[] arc = GlowPen.arc(new double[]{1, 64, 1, 4, 65, 1}, 1.0);
        int last = arc.length - 3;
        assertEquals(64.0, arc[1], 1.0e-9);
        assertEquals(4.0, arc[last], 1.0e-9);
        assertEquals(65.0, arc[last + 1], 1.0e-9);
        double[] down = GlowPen.arc(new double[]{1, 64, 1, 4, 54, 1}, 1.0);
        assertEquals(54.0, down[down.length - 2], 1.0e-9);
    }
}

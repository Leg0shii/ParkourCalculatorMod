package de.legoshi.parkourcalc.render;

import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.render.PathRenderPlan;
import de.legoshi.parkourcalc.core.render.TickFocus;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class TickFocusTest {

    private final BoxController boxes = new BoxController();
    private final Settings settings = new Settings();
    private final SelectionManager selection = new SelectionManager(null);

    public TickFocusTest() {
        settings.showYawArrows = false;
        settings.showHitbox = false;
        settings.showFullHitbox = false;
        settings.showSubtick = false;
        settings.showHitDistanceLines = false;
        for (int i = 0; i < 5; i++) {
            boxes.add(new TickState(new Vec3dCore(i, 64.0, 0.5), true, false, false, 0f, Collections.<Vec3dCore>emptyList(), new Vec3dCore(0, 0, 0), false, 0.0));
        }
    }

    @After
    public void noFocus() {
        PathRenderPlan.setFocusSource(null);
    }

    @Test
    public void onlyTheTicksOutsideTheRangeAreDimmed() {
        PathRenderPlan.setFocusSource(() -> TickFocus.of(1, 3, 50));
        assertEquals(Arrays.asList(75, 255, 255, 255, 75), outlineAlphas());
        PathRenderPlan.setFocusSource(() -> TickFocus.of(1, 3, 90));
        assertEquals(Arrays.asList(13, 255, 255, 255, 13), outlineAlphas());
    }

    @Test
    public void aSelectedTickStaysAsItIs() {
        PathRenderPlan.setFocusSource(() -> TickFocus.of(1, 3, 50));
        selection.selectRows(4, 1);
        assertEquals(Arrays.asList(75, 255, 255, 255, 255), outlineAlphas());
    }

    @Test
    public void theLinesLeadUpToTheirTick() {
        settings.showSubtick = true;
        PathRenderPlan.setFocusSource(() -> TickFocus.of(1, 3, 50));
        int full = Math.round(settings.subtickPath[3] * 255);
        int dim = (int) Math.round(full * (1.0 - Math.sqrt(0.5)));
        assertEquals(Arrays.asList(dim, full, full, dim), lineAlphas());
    }

    @Test
    public void nothingIsDimmedWithoutARange() {
        int plain = plan().chunkHash;
        for (TickFocus none : Arrays.asList(TickFocus.of(-1, 3, 50), TickFocus.of(2, 2, 50), TickFocus.of(1, 3, 0), TickFocus.of(0, 4, 50))) {
            PathRenderPlan.setFocusSource(() -> none);
            assertEquals(Arrays.asList(255, 255, 255, 255, 255), outlineAlphas());
            assertEquals("no rebuild", plain, plan().chunkHash);
        }
        PathRenderPlan.setFocusSource(() -> TickFocus.of(0, 3, 50));
        assertNotEquals(plain, plan().chunkHash);
    }

    @Test
    public void hiddenTicksKeepTheirPlaceInTheBufferButCannotBeSeen() {
        settings.showSubtick = true;
        int plain = plan().chunkHash;
        PathRenderPlan.setFocusSource(() -> TickFocus.NONE.hiding(1, 2));
        assertEquals(Arrays.asList(255, 0, 0, 255, 255), outlineAlphas());
        assertEquals(4, lineAlphas().size());
        assertEquals(boxes.getTickAabb(1).min, boxes.getTickAabb(1).max);
        assertNotEquals(boxes.getTickAabb(3).min, boxes.getTickAabb(3).max);
        assertNotEquals(plain, plan().chunkHash);
    }

    private PathRenderPlan plan() {
        return PathRenderPlan.build(boxes, settings, selection);
    }

    private List<Integer> outlineAlphas() {
        List<Integer> alphas = new ArrayList<Integer>();
        plan().lineEmitter.accept(new Alphas(alphas, new ArrayList<Integer>()));
        return alphas;
    }

    private List<Integer> lineAlphas() {
        List<Integer> alphas = new ArrayList<Integer>();
        plan().lineEmitter.accept(new Alphas(new ArrayList<Integer>(), alphas));
        return alphas;
    }

    private static final class Alphas implements BoxRenderer {
        private final List<Integer> boxes;
        private final List<Integer> lines;

        private Alphas(List<Integer> boxes, List<Integer> lines) {
            this.boxes = boxes;
            this.lines = lines;
        }

        @Override
        public void drawBox(AABB box, int argb) {
            boxes.add(argb >>> 24);
        }

        @Override
        public void drawLine(double x0, double y0, double z0, double x1, double y1, double z1, int argb) {
            lines.add(argb >>> 24);
        }

        @Override
        public void drawTriangle(double x1, double y1, double z1, double x2, double y2, double z2, double x3, double y3, double z3, int argb) {
        }
    }
}

package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.render.GlowPen;
import de.legoshi.parkourcalc.core.render.Triangles;
import de.legoshi.parkourcalc.core.route.RouteSpan.Run;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class RouteGlowTest extends RouteBench {

    private static final int[] NOTHING = {-1, -1};

    private RouteGlow glow;

    @Before
    public void glows() {
        glow = new RouteGlow(span, search, this, settings);
        glow.setClock(() -> now);
    }

    private boolean draws(float[] color) {
        Triangles faces = new Triangles();
        glow.render(new GlowPen(faces, 0.0, 4.0, 6.0, Double.POSITIVE_INFINITY));
        int rgb = BoxStyle.rgb(color);
        return faces.corners.stream().anyMatch(corner -> (corner & 0xFFFFFF) == rgb);
    }

    @Test
    public void aLightRunsTheFoundRouteOnceThenTheTickBoxesAreBack() {
        assertFalse(glow.shown());
        int ticks = route(9.0);
        assertTrue(glow.shown());
        now += SECOND / 2;
        assertTrue(draws(settings.routeFound));
        assertArrayEquals(new int[]{search.insertedAt() + 1, search.insertedAt() + ticks}, glow.hidden());
        now += 6 * SECOND;
        assertFalse(glow.shown());
        assertArrayEquals(NOTHING, glow.hidden());
    }

    @Test
    public void theRowsAreDrawnWhileTheyAreSmoothed() {
        walk(24);
        for (int i = 2; i < 24; i++) inputs.get(i).setYaw(i % 2 == 0 ? 60f : -60f);
        span.setSpan(2, 20);
        now += 10 * SECOND;
        keys.click(Run.SMOOTH);
        assertTrue(box(), search.isRunning());
        assertArrayEquals(new int[]{3, 20}, glow.hidden());
        assertTrue(draws(settings.routeTurn));
        assertEquals(0xFF000000 | BoxStyle.rgb(settings.routeSmooth), glow.accentArgb());
        search.cancel();
        untilDone();
    }

    @Test
    public void theLastLookStaysWhenNoRouteIsFound() {
        settings.routeBudgetMs = 1500;
        int goal = mark(6.0);
        state.tickConstraints(goal).getConstraints().add(de.legoshi.parkourcalc.core.anglesolver.Constraint.range(
                de.legoshi.parkourcalc.core.anglesolver.Constraint.Field.Y, 3.0, 3.0, true, true));
        searchToTheEnd();
        now += SECOND;
        assertTrue(box(), glow.shown());
        assertTrue(draws(settings.routeSearch));
        assertArrayEquals(NOTHING, glow.hidden());
        walk(inputs.size() + 1);
        now += SECOND;
        assertFalse(glow.shown());
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class PlanWholeStandsTest {

    private final List<double[]> corner = Arrays.asList(new double[]{0.0, 1.0, 0.0, 3.0}, new double[]{0.0, 3.0, 2.0, 3.0});

    @Test
    public void theHullCoversEveryRectAndTheGapIsMeasured() {
        PlanWholeStands.Union union = new PlanWholeStands().of(4, corner);
        assertArrayEquals(new double[]{0.0, 3.0, 0.0, 3.0}, union.hull.get(0), 0.0);
        assertEquals(1.0, union.outside(2.0, 1.0, 0.0), 1.0e-12);
        assertTrue(union.outside(0.5, 1.0, 0.0) < 0.0);
        PlanWholeSides.Choice[] children = union.children(4);
        assertEquals(2, children.length);
        assertEquals(PlanWholeSides.STAND, children[0].side);
    }

    @Test
    public void theReachCutsTheRectsItMisses() {
        PlanWholeStands stands = new PlanWholeStands();
        stands.of(4, corner);
        stands.keep();
        double[] span = {1.5, 4.0, 0.0, 5.0};
        assertTrue(stands.within(4, span));
        assertArrayEquals(new double[]{0.0, 3.0, 2.0, 3.0}, span, 0.0);
        assertFalse(stands.within(4, new double[]{1.5, 4.0, 0.0, 1.5}));
        assertTrue(stands.within(5, new double[]{1.5, 4.0, 0.0, 1.5}));
    }

    @Test
    public void aStepOffTheEdgeIsOfferedAfterTheBlocks() {
        PlanWholeStands stands = new PlanWholeStands();
        PlanWholeStands.Union union = stands.of(4, corner, true);
        stands.keep();
        double[] span = {1.5, 4.0, 0.0, 1.5};
        assertTrue(stands.within(4, span));
        assertArrayEquals(new double[]{1.5, 4.0, 0.0, 1.5}, span, 0.0);
        PlanWholeSides.Choice[] children = union.children(4);
        assertEquals(3, children.length);
        assertSame(PlanWholeStands.ANYWHERE, children[2].rect);
    }

    @Test
    public void twoTicksInARowNeverStepOffTheEdge() {
        PlanWholeSides sides = new PlanWholeSides();
        sides.open = true;
        FastPlayer player = new FastPlayer();
        assertSame(PlanWholeStands.ANYWHERE, sides.stands(4, player, corner, 0.0, true).get(0));
        sides.made.add(new PlanWholeSides.Choice(3, PlanWholeStands.ANYWHERE, PlanWholeSides.STAND));
        assertArrayEquals(new double[]{0.0, 3.0, 0.0, 3.0}, sides.stands(4, player, corner, 0.0, true).get(0), 0.0);
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanNearbyTest {

    private static PlanDraft way(int block, int leaves, int touch) {
        PlanTree.Landing block1 = new PlanTree.Landing(new PlanReach.Leg(0, leaves, WindowContact.Exit.JUMP), block, leaves + 8, null, 0.0);
        PlanReach.Climb grab = new PlanReach.Climb(0, leaves + 14, 0, leaves + 14 + touch, 40, PlanReach.NEVER);
        PlanTree.Landing ladder = new PlanTree.Landing(new PlanReach.Leg(leaves + 8, leaves + 9, WindowContact.Exit.JUMP).into(grab), PlanOrders.ladder(0), leaves + 14 + touch, null, 0.0);
        return new PlanDraft(Arrays.asList(block1, ladder), leaves + 14 + touch, null);
    }

    @Test
    public void aWayNextToAFarMissWaits() {
        PlanNearby nearby = new PlanNearby();
        assertFalse(nearby.far(way(3, 4, 2)));
        nearby.screened(way(3, 4, 2), 0.5);
        assertTrue(nearby.far(way(3, 4, 2)));
        assertTrue(nearby.far(way(3, 5, 2)));
        assertTrue(nearby.far(way(3, 3, 2)));
    }

    @Test
    public void enoughLongerStaysMayFitAgain() {
        PlanNearby nearby = new PlanNearby();
        nearby.screened(way(3, 4, 2), 0.5);
        assertFalse(nearby.far(way(3, 7, 2)));
        assertFalse(nearby.far(way(3, 6, 3)));
    }

    @Test
    public void otherBlocksSayNothing() {
        PlanNearby nearby = new PlanNearby();
        nearby.screened(way(3, 4, 2), 0.5);
        assertFalse(nearby.far(way(5, 4, 2)));
    }

    @Test
    public void lostAndNearlyFittingWaysHoldNobodyBack() {
        PlanNearby nearby = new PlanNearby();
        nearby.screened(way(3, 4, 2), 3.2);
        nearby.screened(way(3, 5, 2), 0.02);
        assertFalse(nearby.far(way(3, 4, 2)));
        assertFalse(nearby.far(way(3, 5, 2)));
    }

    @Test
    public void aWayThatNearlyFitsBringsItsNeighboursBack() {
        PlanNearby nearby = new PlanNearby();
        nearby.screened(way(3, 4, 2), 0.7);
        PlanDraft beside = way(3, 5, 2);
        PlanDraft elsewhere = way(5, 5, 2);
        nearby.screened(way(5, 4, 2), 0.7);
        List<PlanDraft> waiting = new ArrayList<PlanDraft>(Arrays.asList(beside, elsewhere));
        assertTrue(nearby.far(beside));
        assertFalse(nearby.closes(way(3, 5, 3), 0.02));
        assertTrue(nearby.closes(way(3, 5, 3), 0.002));
        assertFalse(nearby.far(beside));
        assertEquals(Collections.singletonList(beside), nearby.back(way(3, 5, 3), waiting));
        assertEquals(Collections.singletonList(elsewhere), waiting);
    }
}

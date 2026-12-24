package de.legoshi.parkourcalc.core.route.smooth;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class EvenTurnTest {

    @Test
    public void aTurnThatStopsAndGoesStutters() {
        assertEquals(2, EvenTurn.stutters(new double[]{14, 0, 4, 0, 9, 0}));
        assertEquals(1, EvenTurn.stutters(new double[]{5, 3, 10, 19}));
    }

    @Test
    public void steadyAndGrowingTurnsDoNot() {
        assertEquals(0, EvenTurn.stutters(new double[]{3, 3, 3, 3}));
        assertEquals(0, EvenTurn.stutters(new double[]{1, 4, 6, 19}));
        assertEquals(0, EvenTurn.stutters(new double[]{-1, -4, -6, 5, 3, 1}));
        assertEquals(0, EvenTurn.stutters(new double[]{9, 0, 0, 0, 0, 0, 0, 0, 9}));
    }

    @Test
    public void anEvenTurnRatesBelowTheSameTurnInPieces() {
        assertTrue(EvenTurn.watch(new double[]{5.4, 5.4, 5.4, 5.4, 5.4}) < EvenTurn.watch(new double[]{14, 0, 4, 0, 9}));
        assertTrue(PlanCalm.rate(0.0F, new float[]{5, 10, 15, 20, 25}) < PlanCalm.rate(0.0F, new float[]{13, 13, 17, 17, 25}));
    }

    @Test
    public void aCounterTurnNobodySeesCostsNothing() {
        assertEquals(EvenTurn.watch(new double[]{4, 5, 9, 0, 0, 5}), EvenTurn.watch(new double[]{4, 5, 9, -0.055, 0, 5}), 0.0);
        assertTrue(EvenTurn.watch(new double[]{4, 5, 9, -3, 0, 5}) > EvenTurn.watch(new double[]{4, 5, 9, 0, 0, 5}));
    }
}

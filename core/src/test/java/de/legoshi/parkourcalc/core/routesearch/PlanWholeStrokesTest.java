package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanWholeStrokesTest {

    private final boolean[] first = {true, true, true};
    private final boolean[] second = {true, false, true, false};

    private boolean landed(boolean[] atFirst, boolean[] atSecond) {
        PlanWholeStrokes strokes = new PlanWholeStrokes(Arrays.asList(first, second));
        return strokes.lands(() -> Arrays.equals(first, atFirst), () -> Arrays.equals(second, atSecond), () -> false);
    }

    @Test
    public void findsTheKeysThatFitAndPutsTheOldOnesBack() {
        assertTrue(landed(new boolean[]{true, false, true}, new boolean[]{true, true, true, true}));
        assertArrayEquals(new boolean[]{true, true, true}, first);
        assertArrayEquals(new boolean[]{true, false, true, false}, second);
    }

    @Test
    public void changesAtMostThreeTicks() {
        assertFalse(landed(new boolean[]{true, false, false}, new boolean[]{true, true, true, true}));
        assertArrayEquals(new boolean[]{true, true, true}, first);
        assertArrayEquals(new boolean[]{true, false, true, false}, second);
    }

    @Test
    public void aStoppedSearchTriesNothing() {
        PlanWholeStrokes strokes = new PlanWholeStrokes(Collections.singletonList(first));
        assertFalse(strokes.lands(() -> true, () -> true, () -> true));
    }
}

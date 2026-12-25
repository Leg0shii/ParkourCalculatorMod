package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Mode;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Step;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Tone;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class RouteKeysTest extends RouteBench {

    private void seams(int... pairs) {
        state.setRouteSeams(pairs);
    }

    private void assertSpan(int start, int end) {
        assertEquals("Start", start, span.start());
        assertEquals("End", end, span.end());
    }

    private void idle(int from, int count) {
        for (int i = 0; i < count; i++) inputs.getRows().add(from, new InputRow());
        state.onRowsInserted(from, count, inputs.size());
    }

    @Test
    public void aSelectedTickBecomesStartOrEnd() {
        rows(20);
        selection.selectRows(4, 6);
        span.markStart();
        assertEquals("Route start · T5-T20", lastSaid());
        assertEquals(Mode.IMPROVE, span.mode());
        span.markEnd();
        assertEquals("Route end · T5-T10", lastSaid());
        assertSpan(4, 9);
        span.setMode(Mode.RECALCULATE);
        span.markStart();
        assertEquals(Mode.RECALCULATE, span.mode());
    }

    @Test
    public void withoutASelectionTheKeysWalkOverTheSeams() {
        rows(100);
        seams(20, 20, 50, 30, 80, 10);
        span.markStart();
        assertEquals("Route improve · T76-T86 · seam 3 of 3", lastSaid());
        assertSpan(75, 85);
        span.markStart();
        assertEquals("Route improve · T36-T66 · seam 2 of 3", lastSaid());
        span.markStart();
        span.markStart();
        assertEquals("Route improve · T11-T31 · seam 1 of 3 · no earlier one", lastSaid());
        span.markEnd();
        assertEquals("Route improve · T36-T66 · seam 2 of 3", lastSaid());
        span.markEnd();
        span.markEnd();
        assertEquals("Route improve · T76-T86 · seam 3 of 3 · no later one", lastSaid());
        span.markStart();
        span.onUndo();
        span.markStart();
        assertEquals("Route improve · T76-T86 · seam 3 of 3", lastSaid());
    }

    @Test
    public void withoutASeamTheKeysTakeTheFirstRouteOrSaySo() {
        rows(20);
        span.markStart();
        assertEquals("No tick selected", lastSaid());
        assertEquals(Mode.EXTEND, span.mode());
        state.setRouteStartTick(0);
        state.setRouteEndTick(19);
        span.markEnd();
        assertEquals("Route improve · T1-T20", lastSaid());
        assertSpan(0, 19);
    }

    @Test
    public void nKeepsAGoalWithoutARouteAsTheEnd() {
        rows(20);
        int goal = mark(12.0);
        selection.selectRows(6, 1);
        span.markStart();
        assertEquals(Mode.RECALCULATE, span.mode());
        assertEquals("Route recalculate · T7 to the goal", lastSaid());
        assertSpan(6, goal);
        selection.selectRows(4, 1);
        span.markStart();
        assertSpan(4, goal);
        assertEquals(Mode.RECALCULATE, span.mode());
        selection.selectRows(9, 1);
        span.markEnd();
        assertEquals(Mode.IMPROVE, span.mode());
        assertSpan(4, 9);
    }

    @Test
    public void aClickOnRecalculateStaysWhateverIsMarked() {
        rows(40);
        seams(20, 10);
        span.setMode(Mode.RECALCULATE);
        span.markStart();
        assertEquals("Route recalculate · T16-T26 · seam 1 of 1", lastSaid());
        selection.selectRows(30, 1);
        span.markEnd();
        assertEquals(Mode.RECALCULATE, span.mode());
    }

    @Test
    public void theSelectionTheKeyUsedIsClearedAndAnyOtherStays() {
        walk(20);
        selection.selectRows(4, 1);
        span.markStart();
        selection.selectRows(16, 1);
        span.markEnd();
        now += SECOND;
        keys.press();
        assertTrue(search.isRunning());
        assertTrue(selection.isEmpty());
        now += SECOND;
        keys.press();
        untilDone();
        selection.selectRows(4, 1);
        span.markStart();
        selection.selectRows(18, 1);
        now += 2 * SECOND;
        keys.press();
        assertFalse(selection.isEmpty());
        search.cancel();
        untilDone();
    }

    @Test
    public void oneKeyStartsAndStops() {
        walk(20);
        span.setMode(Mode.IMPROVE);
        keys.press();
        assertTrue(search.isRunning());
        assertEquals("an undo step before the search", 1, stored);
        now += SECOND / 10;
        keys.press();
        assertFalse("a second press right away does nothing", search.isStopping());
        now += SECOND;
        keys.press();
        untilDone();
        assertFalse(search.isRunning());
        int messages = said.size();
        now += SECOND / 2;
        keys.press();
        assertFalse("a late stop does not start the next search", search.isRunning());
        assertEquals(messages, said.size());
        selection.selectRows(3, 1);
        keys.press();
        assertTrue("something was chosen since", search.isRunning());
        search.cancel();
        untilDone();
    }

    @Test
    public void everyRefusalIsSaidAndChecksAgain() {
        keys.press();
        assertEquals("Route · look at the goal block and press B", lastSaid());
        assertEquals(0, stored);
        walk(20);
        span.setSpan(2, 10);
        blocker = "Finish the current solve first";
        keys.press();
        assertEquals(blocker, lastSaid());
        blocker = null;
        inputs.get(5).setKeyActive(InputRow.Key.LEFT_CLICK, true);
        keys.press();
        assertTrue(lastSaid(), lastSaid().startsWith("Can't search: tick 6 "));
        inputs.get(5).setKeyActive(InputRow.Key.LEFT_CLICK, false);
        keys.press();
        assertTrue(search.isRunning());
        search.cancel();
        untilDone();
    }

    @Test
    public void aMissedGoalAtTheEndIsAMissedLanding() {
        walk(30);
        double x = stateAt(29).position.x;
        state.tickConstraints(29).getConstraints().add(x(x - 0.97));
        span.setSpan(2, 24);
        searchToTheEnd();
        assertEquals(Tone.WARNING, panel().tone);
        assertTrue(box(), box().contains("misses its landing\nCtrl+Z brings your rows back."));
        assertTrue(lastSaid(), lastSaid().endsWith("misses its landing"));
    }

    @Test
    public void theClosedWindowOpensWithTheKey() {
        mark(3.0);
        settings.viewRoute = false;
        keys.press();
        assertTrue(settings.viewRoute);
        assertTrue(search.isRunning());
        search.cancel();
        untilDone();
    }

    @Test
    public void marksDuringASearchAreRefusedOnlyWhereTheyMatter() {
        walk(20);
        selection.selectRows(4, 1);
        span.markStart();
        selection.selectRows(10, 1);
        span.markEnd();
        keys.press();
        assertTrue(span.refusesMark(NOTHING));
        assertEquals("Route is still searching", lastSaid());
        assertTrue(span.refusesMark(Collections.singleton(10)));
        assertFalse(span.refusesMark(Collections.singleton(11)));
        assertFalse(span.refusesMark(Collections.singleton(3)));
        span.markStart();
        assertEquals("Route is still searching", lastSaid());
        search.cancel();
        untilDone();
        assertFalse(span.refusesMark(NOTHING));
    }

    @Test
    public void theMarkSaysWhatItDid() {
        rows(20);
        int goal = mark(3.0);
        span.marked(true, goal);
        assertEquals("Route goal · next", lastSaid());
        span.setMode(Mode.RECALCULATE);
        state.setRouteStartTick(4);
        state.setRouteEndTick(9);
        span.marked(true, 9);
        assertEquals("Route goal · T5-T10", lastSaid());
        span.marked(false, 6);
        assertEquals("Constraint · T7", lastSaid());
        span.nothingToMark();
        assertEquals("Route · no block in sight", lastSaid());
        int before = said.size();
        settings.viewRoute = false;
        span.marked(false, 6);
        span.nothingToMark();
        assertEquals(before, said.size());
    }

    @Test
    public void extendExtendImproveOverTheSeamAndExtendAgain() {
        int one = route(3.0);
        assertEquals("Route found · " + one + " ticks · T3-T" + (one + 3), lastSaid());
        assertTrue(box(), box().endsWith("\nOr press N to improve over the seam."));
        int two = route(7.0);
        int seam = 2 + one;
        assertArrayEquals(new int[]{2, one, seam, two}, state.getRouteSeams());
        assertEquals(3, Arrays.stream(panel().steps).filter(s -> s == Step.OVER).count());
        span.markStart();
        assertEquals(Mode.IMPROVE, span.mode());
        int start = span.start();
        assertTrue(start < seam && span.end() > seam);
        int undo = stored;
        now += SECOND / 10;
        keys.press();
        assertTrue("N lifts the pause after a search", search.isRunning());
        assertEquals(undo + 1, stored);
        untilDone();
        assertEquals("the seams are kept", 4, state.getRouteSeams().length);
        assertTrue(box(), box().endsWith("\nOr press N for the seam before."));
        span.markStart();
        assertTrue(lastSaid(), lastSaid().endsWith("seam 1 of 2"));
        int rows = inputs.size();
        assertEquals("B goes on at the end", rows, mark(12.0));
        assertEquals(Mode.EXTEND, span.mode());
    }

    @Test
    public void bExtendsAfterARecalculateThatIsOver() {
        route(5.0);
        span.setMode(Mode.RECALCULATE);
        state.setRouteStartTick(2);
        state.setRouteEndTick(inputs.size() - 1);
        assertEquals("before the search the goal is that of End", inputs.size() - 1, span.rowForMark(NOTHING, true));
        searchToTheEnd();
        assertTrue(lastSaid(), lastSaid().endsWith(" · same length"));
        assertEquals(Tone.OK, panel().tone);
        int rows = inputs.size();
        assertEquals(rows, span.rowForMark(NOTHING, true));
        assertEquals(Mode.EXTEND, span.mode());
    }

    @Test
    public void aFailedExtendLeavesNoSeamAndSaysSoOnce() {
        rows(4);
        mark(28.0);
        state.tickConstraints(inputs.size() - 1).getConstraints().add(
                de.legoshi.parkourcalc.core.anglesolver.Constraint.range(de.legoshi.parkourcalc.core.anglesolver.Constraint.Field.Y, 9.0, 9.5, true, true));
        now += SECOND;
        keys.press();
        now += SECOND;
        keys.press();
        untilDone();
        assertEquals("Route stopped · your rows are unchanged", lastSaid());
        int messages = said.size();
        keys.poll();
        assertEquals(messages, said.size());
        assertEquals(0, state.getRouteSeams().length);
        assertArrayEquals(new Step[]{Step.NOT_RUN, Step.NOT_RUN, Step.NOT_RUN}, panel().steps);
    }

    @Test
    public void theSelectionBehindTheEndFollowsItsRows() {
        walk(16);
        rows(30);
        int id = inputs.get(20).getId();
        span.setMode(Mode.IMPROVE);
        span.setStart(2);
        span.setEnd(15);
        selection.selectRows(20, 1);
        searchToTheEnd();
        assertTrue(lastSaid(), lastSaid().startsWith("Route shortened · "));
        assertEquals(id, inputs.get(selection.getSelectedRows().iterator().next()).getId());
    }

    @Test
    public void seamsMoveWithTheirRows() {
        rows(40);
        seams(10, 8, 30, 12);
        idle(5, 3);
        assertArrayEquals(new int[]{13, 8, 33, 12}, state.getRouteSeams());
        inputs.getRows().remove(13);
        state.onRowsRemoved(Collections.singletonList(13));
        assertArrayEquals(new int[]{32, 12}, state.getRouteSeams());
    }

    @Test
    public void nothingFlashesAndTheKeyNamesAreTheirs() {
        walk(20);
        span.setMode(Mode.IMPROVE);
        assertTrue(box(), box().contains("Press R to search. For other ticks select one, then N for Start or M for End."));
        names.remove(Key.SEARCH);
        assertTrue(box(), box().contains("Press Search. For"));
        names.remove(Key.START);
        assertTrue(box(), box().endsWith("Press Search."));
        String ready = box();
        keys.press();
        assertEquals("the first look stays", ready, keys.panel().toString());
        assertFalse(keys.isBusy());
        assertNull(keys.status());
        now += SECOND / 5;
        assertTrue(keys.isBusy());
        assertEquals("19 ticks now", keys.panel().header);
        assertTrue(keys.status(), keys.status().startsWith("Shortening route "));
        assertArrayEquals(new Step[]{Step.OVER, Step.RUNS, Step.NOT_RUN}, keys.panel().steps);
        now += SECOND;
        keys.press();
        assertEquals("Stopping route", keys.status());
        assertTrue(keys.panel().header, keys.panel().header.startsWith("Stopping"));
        untilDone();
        assertNull(keys.status());
    }

    @Test
    public void anotherWorldSaysNothing() {
        mark(3.0);
        keys.press();
        search.onWorldChange();
        keys.onWorldChange();
        int messages = said.size();
        keys.poll();
        assertEquals(messages, said.size());
    }

    @Test
    public void anEditDuringTheSearchEndsItWithAMessage() {
        mark(12.0);
        keys.press();
        inputs.get(0).setKeyActive(InputRow.Key.W, true);
        search.poll();
        keys.poll();
        assertEquals("Route stopped · the TAS changed", lastSaid());
    }

    @Test
    public void theHintOffersTheSeamOnlyWhileTheKeyGoesThere() {
        int ticks = route(5.0);
        assertTrue(box(), box().endsWith("press B.\nOr press N to improve over the seam."));
        selection.selectRows(ticks, 1);
        assertTrue(box(), box().endsWith("Next: deselect tick " + (ticks + 1) + ", then look at a block and press B."));
        selection.selectRows(inputs.size() - 1, 1);
        assertTrue(box(), box().endsWith("Next: look at a block and press B."));
    }

    @Test
    public void anUndoneGoalEndsTheModeThatOnlyItOpened() {
        for (boolean undo : new boolean[]{true, false}) {
            int rows = inputs.size();
            int goal = mark(12.0);
            int before = state.getRouteStartTick();
            selection.selectRows(1, 1);
            span.markStart();
            selection.clear();
            assertEquals(Mode.RECALCULATE, span.mode());
            if (undo) {
                span.onUndo();
                assertEquals("an undo of something else keeps the start", Mode.RECALCULATE, span.mode());
                selection.selectRows(3, 3);
                span.markStart();
                selection.clear();
                state.setRouteStartTick(1);
                span.onUndo();
                assertEquals("an undo of the second start keeps the first", Mode.RECALCULATE, span.mode());
                state.setRouteStartTick(before);
                span.onUndo();
            } else {
                inputs.getRows().remove(goal);
                state.onRowsRemoved(Collections.singletonList(goal));
                keys.poll();
            }
            assertEquals(Mode.EXTEND, span.mode());
            state.tickConstraints(goal).getConstraints().clear();
            while (inputs.size() > rows) inputs.getRows().remove(inputs.size() - 1);
        }
    }

    @Test
    public void aClickOnTheSameModeChoosesItAnew() {
        route(5.0);
        span.setMode(Mode.RECALCULATE);
        span.setSpan(2, inputs.size() - 1);
        searchToTheEnd();
        span.setMode(Mode.RECALCULATE);
        assertEquals(inputs.size() - 1, span.rowForMark(NOTHING, true));
        assertEquals(Mode.RECALCULATE, span.mode());
    }

    @Test
    public void namesKeepTheirCapitalInARefusal() {
        rows(20);
        span.setMode(Mode.IMPROVE);
        span.setSpan(4, 4);
        keys.press();
        assertEquals("Can't search: Improve needs at least two ticks from Start to End", lastSaid());
    }

    @Test
    public void aShortCheckAfterEndDoesNotShow() {
        walk(16);
        rows(30);
        span.setMode(Mode.IMPROVE);
        span.setSpan(2, 15);
        now += SECOND;
        keys.press();
        simulated = false;
        String running = "";
        while (search.isRunning()) {
            running = keys.panel().header;
            keys.status();
            now += 1_000_000L;
            search.poll();
            keys.poll();
        }
        assertTrue(keys.status(), keys.status().startsWith("Smoothing route"));
        assertEquals(running, keys.panel().header);
        now += SECOND / 5;
        assertTrue(keys.status(), keys.status().startsWith("Checking route"));
        assertFalse(keys.isBusy());
        simulated = true;
        keys.poll();
        assertNull(keys.status());
    }

    @Test
    public void markingATickSimulatesOnlyForAnOpenGoal() {
        rows(20);
        selection.selectRows(5, 1);
        span.markStart();
        assertEquals(0, simulations);
        span.setMode(Mode.EXTEND);
        selection.clear();
        mark(12.0);
        simulations = 0;
        selection.selectRows(5, 1);
        span.markStart();
        assertEquals(1, simulations);
    }

    @Test
    public void aRouteFromAnEarlierTickKeepsItsTicksAndMode() {
        for (boolean ready : new boolean[]{true, false}) {
            int goal = mark(ready ? 5.0 : 9.0);
            selection.selectRows(1, 1);
            span.markStart();
            assertSpan(1, goal);
            now += 10 * SECOND;
            keys.press();
            simulated = ready;
            untilDone();
            assertEquals(Mode.RECALCULATE, span.mode());
            assertSpan(1, inputs.size() - 1);
            simulated = true;
            keys.poll();
            assertEquals(Mode.RECALCULATE, span.mode());
            assertSpan(1, inputs.size() - 1);
        }
    }

    @Test
    public void anExtendFromTheEndOfARouteLeavesItsLengthAlone() {
        List<int[]> seams = Collections.singletonList(new int[]{5, 33});
        assertArrayEquals(new int[]{5, 33, 38, 22}, RouteSeams.after(seams, 38, 0, 22, RouteSeams.Change.BEGUN));
    }
}

package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.FakeMinecraftAccess;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Face;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.ConstraintKeyController;
import de.legoshi.parkourcalc.core.ui.ConstraintSelection;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.SettingsIO;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Mode;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Panel;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Tone;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class RouteSpanTest {

    private static final Set<Integer> NOTHING = Collections.emptySet();

    private final InputData inputs = new InputData();
    private final AngleSolverState state = new AngleSolverState();
    private final Settings settings = new Settings();
    private boolean simulated = true;
    private boolean floatsAtTheEnd;
    private RouteSearchController search;
    private RouteSpan span;

    @Before
    public void twoIdleTicksOnAFloor() {
        FastWorld world = ArrayWorldAccess.floor(30);
        FastSimulator sim = new FastSimulator(Movement189.on(world));
        sim.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
        sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        sim.setStartYaw(-90f);
        inputs.getRows().add(new InputRow());
        inputs.getRows().add(new InputRow());
        search = new RouteSearchController(inputs, state, sim, new ArrayWorldAccess(world, sim), row -> {
            play(sim, row);
            return sim.saveCheckpoint();
        }, () -> { }, t -> { });
        settings.viewRoute = true;
        span = new RouteSpan(inputs, state, search, settings, row -> {
            if (!simulated) return null;
            if (row < 0 || row > inputs.size()) return null;
            play(sim, row);
            return new TickState(sim.getCurrentPosition(), sim.isCurrentOnGround() && !(floatsAtTheEnd && row == inputs.size()), false, false, sim.getCurrentYaw(), null,
                    sim.getCurrentVelocity(), false, Double.NaN);
        }, row -> 0f, () -> "B", () -> { }, () -> { });
    }

    private void play(FastSimulator sim, int rows) {
        sim.resetToStart();
        for (int i = 0; i < rows; i++) {
            sim.applyInput(inputs.get(i));
            sim.tick();
        }
    }

    private void twentyRows() {
        while (inputs.size() < 20) inputs.getRows().add(new InputRow());
        span.setMode(Mode.IMPROVE);
    }

    private int mark(double from) {
        int row = span.rowForMark(NOTHING);
        state.tickConstraints(row).getConstraints().add(Constraint.range(Constraint.Field.X, from, from + 1.0, true, true));
        return row;
    }

    private void searchToTheEnd() {
        span.search();
        ArrayWorldAccess.untilDone(search);
        search.poll();
    }

    @Test
    public void extendAsksForAGoalAndNothingElse() {
        assertEquals(Mode.EXTEND, span.mode());
        assertFalse(span.canSearch());
        assertEquals("No goal yet\nLook at the goal block and press B.", span.panel().toString());
        assertArrayEquals(new String[]{"X not set", "Z not set"}, span.goalLines());
        assertEquals(span.start() + 1, span.end());
        assertEquals(2, inputs.size());
    }

    @Test
    public void goalAfterGoalNeedsOnlyAMarkAndSearch() {
        int goal = mark(3.0);
        assertEquals(3, goal);
        assertEquals(2, span.start());
        assertEquals(3, span.end());
        assertEquals("a second mark stays on the same goal", 3, span.rowForMark(NOTHING));
        assertEquals("also with the goal selected", 3, span.rowForMark(Collections.singleton(3)));
        assertEquals("another selected tick gets its own constraint", -1, span.rowForMark(Collections.singleton(1)));
        assertTrue(span.canSearch());
        assertEquals("Ready\nRoute goes from tick 3 to the goal.", span.panel().toString());
        searchToTheEnd();
        Panel first = span.panel();
        assertEquals(first.toString(), Tone.OK, first.tone);
        assertTrue(first.toString(), first.toString().contains("Ticks: 3 to " + (inputs.size() - 1)));
        assertTrue(first.toString(), first.toString().endsWith("Next: look at a block and press B."));
        assertFalse(span.canSearch());

        int landing = inputs.size() - 1;
        assertEquals(landing, span.start());
        assertEquals(landing + 1, span.end());
        List<InputRow> kept = new ArrayList<InputRow>(inputs.getRows().subList(0, landing));
        assertEquals(landing + 1, mark(7.0));
        assertEquals(landing, span.start());
        assertEquals("Ready\nRoute goes on from tick " + (landing + 1) + " to the goal.", span.panel().toString());
        searchToTheEnd();
        Panel second = span.panel();
        assertEquals(second.toString(), Tone.OK, second.tone);
        assertTrue(second.toString(), second.toString().contains("Ticks: " + (landing + 1) + " to " + (inputs.size() - 1)));
        assertEquals(kept, inputs.getRows().subList(0, landing));
        assertTrue("the old goal is gone", state.tickConstraints(landing).getConstraints().isEmpty());
        assertEquals(inputs.size(), mark(9.0));
    }

    @Test
    public void theGoalStaysWhileThePathIsSimulatedAgain() {
        mark(3.0);
        assertTrue(span.canSearch());
        simulated = false;
        assertTrue(span.canSearch());
        assertEquals("Ready\nRoute goes from tick 3 to the goal.", span.panel().toString());
        simulated = true;
        searchToTheEnd();
        assertFalse(span.hasGoal());
        simulated = false;
        assertFalse(span.hasGoal());
    }

    @Test
    public void anotherGoalForgetsTheStoppedSearch() {
        int goal = mark(12.0);
        span.search();
        search.poll();
        span.stop();
        ArrayWorldAccess.untilDone(search);
        search.poll();
        assertEquals("Stopped\nNo route yet. Your rows are unchanged.", span.panel().toString());
        List<Constraint> marked = state.tickConstraints(goal).getConstraints();
        marked.clear();
        marked.add(Constraint.range(Constraint.Field.X, 3.0, 4.0, true, true));
        assertEquals("Ready\nRoute goes from tick 3 to the goal.", span.panel().toString());
    }

    @Test
    public void aMarkOnAnEmptyTasStartsAtTheFirstTick() {
        inputs.clear();
        assertEquals(1, mark(3.0));
        assertEquals(0, span.start());
        assertTrue(span.canSearch());
        assertEquals("Ready\nRoute goes from tick 1 to the goal.", span.panel().toString());
        searchToTheEnd();
        Panel found = span.panel();
        assertEquals(found.toString(), Tone.OK, found.tone);
        assertTrue(found.toString(), found.toString().contains("Ticks: 1 to " + (inputs.size() - 1)));
        assertFalse(state.tickConstraints(inputs.size() - 1).getConstraints().isEmpty());
    }

    @Test
    public void anEmptyTasTakesNoGoalWhileTicksAreChosen() {
        inputs.clear();
        span.setMode(Mode.IMPROVE);
        assertEquals(-1, span.rowForMark(NOTHING));
        assertEquals(0, inputs.size());
    }

    @Test
    public void marksOnTheBlockYouStandOnDoNotPileUpTicks() {
        assertStandingMarksKeepOneGoalTick(0.0, 3.0);
        searchToTheEnd();
        assertEquals(Tone.OK, span.panel().tone);
        assertStandingMarksKeepOneGoalTick(3.0, 7.0);
    }

    private void assertStandingMarksKeepOneGoalTick(double here, double next) {
        mark(here);
        int rows = inputs.size();
        mark(here);
        mark(here);
        assertEquals(rows, inputs.size());
        int goal = span.rowForMark(NOTHING);
        assertEquals(rows - 1, goal);
        assertEquals(rows, inputs.size());
        state.tickConstraints(goal).getConstraints().clear();
        state.tickConstraints(goal).getConstraints().add(Constraint.range(Constraint.Field.X, next, next + 1.0, true, true));
        assertTrue(span.canSearch());
    }

    private void markAt(double x, double z) {
        int row = mark(x);
        state.tickConstraints(row).getConstraints().add(Constraint.range(Constraint.Field.Z, z, z + 1.0, true, true));
    }

    private void assertNoBlankTicksAndOneGoal(int from) {
        int last = inputs.size() - 1;
        for (int i = from; i <= last; i++) {
            InputRow row = inputs.get(i);
            boolean keys = false;
            for (InputRow.Key key : InputRow.Key.ALL) keys |= row.isKeyActive(key);
            assertEquals("keys in tick " + (i + 1), i < last, keys);
            float turn = row.getYaw() == null ? 0f : row.getYaw();
            assertTrue("tick " + (i + 1) + " turns " + turn, Math.abs(turn) <= 180.1f);
            if (i == last) assertEquals("the End row does not turn", 0f, turn, 0f);
            assertEquals("constraints in tick " + (i + 1), i == last ? 2 : 0, state.tickConstraints(i).getConstraints().size());
        }
    }

    @Test
    public void routesInARowJoinWithoutABlankTickOrATurnOnTheOldEnd() {
        double[][] goals = {{3.0, 4.0}, {-2.0, 6.0}, {-4.0, 1.0}, {4.0, 0.0}};
        for (double[] goal : goals) {
            int ticks = inputs.size();
            markAt(goal[0], goal[1]);
            searchToTheEnd();
            assertEquals(span.panel().toString(), Tone.OK, span.panel().tone);
            assertTrue(inputs.size() > ticks);
            assertNoBlankTicksAndOneGoal(2);
        }
    }

    @Test
    public void anOldEndWithATurnOnItIsReplacedAsWell() {
        markAt(3.0, 4.0);
        searchToTheEnd();
        inputs.get(inputs.size() - 1).setYaw(-480.576172f);
        inputs.get(inputs.size() - 1).setPitch(-20f);
        markAt(-2.0, 6.0);
        searchToTheEnd();
        assertEquals(span.panel().toString(), Tone.OK, span.panel().tone);
        assertNoBlankTicksAndOneGoal(2);
    }

    @Test
    public void improveTakesOverTheRouteThatWasJustFound() {
        mark(3.0);
        searchToTheEnd();
        span.setMode(Mode.IMPROVE);
        assertEquals(2, span.start());
        assertEquals(inputs.size() - 1, span.end());
        assertTrue(span.canSearch());
    }

    @Test
    public void anEndWithoutAStartIsImprovedFromTheFirstTick() {
        twentyRows();
        state.setRouteStartTick(-1);
        state.setRouteEndTick(19);
        assertEquals(0, span.start());
        assertTrue(span.canSearch());
        span.search();
        assertTrue(span.panel().toString(), search.isRunning());
    }

    @Test
    public void theResultKeepsItsTicksWhenStartAndEndMove() {
        mark(3.0);
        searchToTheEnd();
        span.setMode(Mode.IMPROVE);
        String found = span.panel().toString();
        span.setStart(4);
        span.setEnd(5);
        search.poll();
        assertEquals(found, span.panel().toString());
    }

    @Test
    public void theResultGoesAwayWhenTheRowsChange() {
        mark(3.0);
        searchToTheEnd();
        inputs.getRows().add(new InputRow());
        assertEquals("No goal yet", span.panel().header);
    }

    @Test
    public void startAndEndFollowTheirRows() {
        twentyRows();
        span.setStart(4);
        span.setEnd(12);
        inputs.getRows().add(0, new InputRow());
        state.onRowsInserted(0, 1, inputs.size());
        inputs.getRows().remove(8);
        state.onRowsRemoved(Collections.singletonList(8));
        assertEquals(5, span.start());
        assertEquals(12, span.end());
    }

    @Test
    public void startAndEndAreSavedWithTheTas() {
        twentyRows();
        span.setStart(4);
        span.setEnd(12);
        SaveFile file = SaveIO.buildUndoSnapshot(inputs, Vec3dCore.ZERO, Vec3dCore.ZERO, 0f, 0f, null, state);
        assertEquals(Integer.valueOf(4), file.angleSolver.routeStart);
        assertEquals(Integer.valueOf(12), file.angleSolver.routeEnd);
    }

    @Test
    public void startBehindTheEndMovesTheEnd() {
        twentyRows();
        span.setStart(4);
        span.setEnd(12);
        span.setStart(15);
        assertEquals(15, span.end());
        span.setEnd(3);
        assertEquals(3, span.start());
    }

    @Test
    public void choosingTicksLeavesExtend() {
        twentyRows();
        span.setMode(Mode.EXTEND);
        span.setStart(4);
        assertEquals(Mode.IMPROVE, span.mode());
        span.setMode(Mode.RECALCULATE);
        span.setEnd(9);
        assertEquals(Mode.RECALCULATE, span.mode());
    }

    @Test
    public void marksGoWhereTheyAlwaysWentOnceATickIsSelected() {
        twentyRows();
        span.setEnd(12);
        assertEquals(-1, span.rowForMark(Collections.singleton(5)));
        assertEquals(12, span.rowForMark(NOTHING));
        settings.viewRoute = false;
        assertEquals(-1, span.rowForMark(NOTHING));
    }

    private ConstraintKeyController constraintKey(SelectionManager selection, FakeMinecraftAccess mc) {
        mc.addBlock(5, 64, 8, new AABB(new Vec3dCore(5.0, 64.0, 8.0), new Vec3dCore(6.0, 65.0, 9.0)));
        mc.lookedAtBlock = new int[]{5, 64, 8};
        mc.lookedAtFace = Face.POS_Y;
        mc.lookedAtHitVec = new Vec3dCore(5.5, 65.0, 8.5);
        ConstraintKeyController key = new ConstraintKeyController(mc, state, selection, new ConstraintSelection(), () -> { },
                false, inputs::size, settings, s -> { });
        key.setGoalRow(span);
        key.setHeightRow(span::isGoal);
        span.setSelection(selection::getSelectedRows);
        return key;
    }

    @Test
    public void aSelectedTickGetsTheConstraintWithTheRouteWindowOpenAndClosed() {
        FakeMinecraftAccess mc = new FakeMinecraftAccess();
        SelectionManager selection = new SelectionManager(mc);
        ConstraintKeyController key = constraintKey(selection, mc);
        while (inputs.size() < 20) inputs.getRows().add(new InputRow());
        int row = 4;
        for (boolean open : new boolean[]{false, true}) {
            settings.viewRoute = open;
            for (Mode mode : Mode.values()) {
                span.setMode(mode);
                selection.selectRows(++row, 1);
                key.onKey(false, false);
                assertEquals(mode + " open " + open, 2, state.tickConstraints(row).getConstraints().size());
            }
            span.setMode(Mode.EXTEND);
            selection.selectRows(19, 1);
            key.onKey(false, false);
            assertFalse(open + "", state.tickConstraints(19).getConstraints().isEmpty());
            state.tickConstraints(19).getConstraints().clear();
        }
        assertEquals("no rows are added", 20, inputs.size());
    }

    @Test
    public void withNothingSelectedTheConstraintGoesToTheSolverGoalUnlessTheRouteWindowIsOpen() {
        FakeMinecraftAccess mc = new FakeMinecraftAccess();
        SelectionManager selection = new SelectionManager(mc);
        ConstraintKeyController key = constraintKey(selection, mc);
        while (inputs.size() < 20) inputs.getRows().add(new InputRow());
        state.setLandingTick(11);
        settings.viewRoute = false;
        key.onKey(false, false);
        assertEquals(2, state.tickConstraints(11).getConstraints().size());
        assertEquals(20, inputs.size());
        settings.viewRoute = true;
        key.onKey(false, false);
        assertEquals(22, inputs.size());
        assertEquals("X, Z and the block's height", 3, state.tickConstraints(21).getConstraints().size());
    }

    @Test
    public void theHintSaysToDeselectFirst() {
        FakeMinecraftAccess mc = new FakeMinecraftAccess();
        SelectionManager selection = new SelectionManager(mc);
        constraintKey(selection, mc);
        selection.selectRows(1, 1);
        assertEquals("No goal yet\nDeselect tick 2, then look at the goal block and press B.", span.panel().toString());
        selection.clear();
        assertEquals("No goal yet\nLook at the goal block and press B.", span.panel().toString());
    }

    @Test
    public void improveNeedsRowsBetweenStartAndEnd() {
        twentyRows();
        span.setStart(9);
        span.setEnd(9);
        assertFalse(span.canSearch());
        assertEquals("Not ready", span.panel().header);
        span.setStart(4);
        assertTrue(span.canSearch());
        assertEquals("Ready\n5 ticks now. Route looks for fewer.", span.panel().toString());
    }

    private String improvedFromAPathThatFloatsAtTheEnd(boolean emptyEnd) {
        for (int i = 0; i < 14; i++) {
            InputRow row = new InputRow();
            row.setKeyActive(InputRow.Key.W, i < 13 || !emptyEnd);
            inputs.getRows().add(row);
        }
        span.setMode(Mode.IMPROVE);
        span.setStart(2);
        span.setEnd(15);
        floatsAtTheEnd = true;
        span.search();
        floatsAtTheEnd = false;
        ArrayWorldAccess.untilDone(search);
        search.poll();
        assertTrue(span.panel().toString(), span.panel().header.contains("fewer"));
        return span.panel().toString();
    }

    @Test
    public void anEmptyLastRowIsNoLandingBehindTheEnd() {
        String panel = improvedFromAPathThatFloatsAtTheEnd(true);
        assertFalse(panel, panel.contains("After End"));
    }

    @Test
    public void aLastRowWithKeysIsStillWatched() {
        String panel = improvedFromAPathThatFloatsAtTheEnd(false);
        assertTrue(panel, panel.contains("lands too early now"));
    }

    @Test
    public void aRefusalGoesAwayWhenTheTicksOrTheModeChange() {
        twentyRows();
        inputs.get(5).setKeyActive(InputRow.Key.LEFT_CLICK, true);
        span.setStart(2);
        span.setEnd(10);
        span.search();
        assertEquals("Can't search these ticks", span.panel().header);
        span.setStart(7);
        assertEquals("Ready\n3 ticks now. Route looks for fewer.", span.panel().toString());
        span.setStart(2);
        span.search();
        span.setMode(Mode.RECALCULATE);
        assertEquals("Ready", span.panel().header);
    }

    @Test
    public void aSettingsFileThatStillHoldsTheOldPathChoiceOpens() throws IOException {
        Path file = Files.createTempFile("pkc-settings", ".json");
        try {
            Files.write(file, "{\"viewRoute\":true,\"routeCalmer\":true,\"routeButtons\":true}".getBytes(StandardCharsets.UTF_8));
            SettingsIO.load(file, settings);
        } finally {
            Files.delete(file);
        }
        assertTrue(settings.viewRoute && settings.routeButtons);
    }

    @Test
    public void anotherTasLoadedDuringASearchKeepsItsOwnStart() {
        mark(3.0);
        span.search();
        assertTrue(search.isRunning());
        while (inputs.size() < 20) inputs.getRows().add(new InputRow());
        state.setRouteStartTick(7);
        state.setRouteEndTick(12);
        search.onDocumentReplaced();
        span.setMode(Mode.IMPROVE);
        assertEquals(7, span.start());
        assertEquals(12, span.end());
    }
}

package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteSpanTest {

    private final InputData inputs = new InputData();
    private final AngleSolverState state = new AngleSolverState();
    private RouteSpan span;

    @Before
    public void twentyRows() {
        for (int i = 0; i < 20; i++) inputs.getRows().add(new InputRow());
        RouteSearchController search = new RouteSearchController(inputs, state,
                new MediumWorldFakeSimulator(new MediumWorldFakeSimulator.World()), new FakeMinecraftAccess(),
                i -> (Checkpoint) null, () -> { }, t -> { });
        span = new RouteSpan(inputs, state, search, () -> true, row -> row != 9, search::addEnd, () -> { });
    }

    @Test
    public void nothingIsMarkedBeforeTheEndIsSet() {
        assertEquals(-1, span.end());
        assertEquals(-1, span.start());
    }

    @Test
    public void startAndEndFollowTheirRows() {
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
        span.setStart(4);
        span.setEnd(12);
        SaveFile file = SaveIO.buildUndoSnapshot(inputs, Vec3dCore.ZERO, Vec3dCore.ZERO, 0f, 0f, null, state);
        assertEquals(Integer.valueOf(4), file.angleSolver.routeStart);
        assertEquals(Integer.valueOf(12), file.angleSolver.routeEnd);
    }

    @Test
    public void startBehindTheEndMovesTheEnd() {
        span.setStart(4);
        span.setEnd(12);
        span.setStart(15);
        assertEquals(15, span.end());
        span.setEnd(3);
        assertEquals(3, span.start());
    }

    @Test
    public void improveNeedsRowsAndRecalculateNeedsAPlace() {
        span.setStart(9);
        span.setEnd(9);
        assertNotNull(span.cannotImprove());
        assertNotNull(span.cannotRecalculate());
        span.setStart(4);
        assertNull(span.cannotImprove());
        assertNotNull(span.cannotRecalculate());
        state.tickConstraints(9).getConstraints().add(Constraint.range(Constraint.Field.X, 1.0, 2.0, true, true));
        assertNull(span.cannotRecalculate());
        assertTrue(span.goalText().startsWith("X"));
    }

    @Test
    public void theEndRowBecomesStartAndEnd() {
        span.addEndRow();
        assertEquals(20, span.end());
        assertEquals(20, span.start());
        assertNotNull(span.cannotImprove());
    }

    @Test
    public void startStaysAndEndMovesWhenARouteGoesInBetween() {
        RouteSearchController search = anEndRowToSearch();
        span.recalculate();
        for (int i = 0; i < 100_000 && search.isRunning(); i++) search.poll();
        assertEquals(RouteWindow.Phase.FOUND, span.phase());
        assertEquals(2, span.start());
        assertEquals(2 + span.ticksNow(), span.end());
        assertTrue(span.message(), span.message().contains("from tick 3 to"));
        inputs.getRows().add(0, new InputRow());
        state.onRowsInserted(0, 1, inputs.size());
        assertEquals(3, span.start());
    }

    @Test
    public void anotherTasLoadedDuringASearchKeepsItsOwnStart() {
        RouteSearchController search = anEndRowToSearch();
        span.recalculate();
        assertTrue(search.isRunning());
        assertEquals(2, span.start());
        while (inputs.size() < 20) inputs.getRows().add(new InputRow());
        state.setRouteStartTick(7);
        state.setRouteEndTick(12);
        search.onDocumentReplaced();
        assertEquals(7, span.start());
        assertEquals(12, span.end());
    }

    private RouteSearchController anEndRowToSearch() {
        MediumWorldFakeSimulator sim = new MediumWorldFakeSimulator(new MediumWorldFakeSimulator.World()
                .add(MediumWorldFakeSimulator.Cell.SOLID, -10, -1, -10, 30, 0, 10));
        sim.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
        sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        sim.setStartYaw(-90f);
        while (inputs.size() > 2) inputs.getRows().remove(inputs.size() - 1);
        RouteSearchController search = new RouteSearchController(inputs, state, sim, new FakeMinecraftAccess(), row -> {
            sim.resetToStart();
            for (int i = 0; i < row; i++) {
                sim.applyInput(inputs.get(i));
                sim.tick();
            }
            return sim.saveCheckpoint();
        }, () -> { }, t -> { });
        span = new RouteSpan(inputs, state, search, () -> true, row -> true, search::addEnd, () -> { });
        span.addEndRow();
        state.tickConstraints(2).getConstraints().add(Constraint.range(Constraint.Field.X, 3.0, 4.0, true, true));
        return search;
    }
}

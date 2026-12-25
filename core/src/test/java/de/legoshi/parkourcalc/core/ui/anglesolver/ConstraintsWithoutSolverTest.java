package de.legoshi.parkourcalc.core.ui.anglesolver;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.render.ConstraintPlate;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.ConstraintSelection;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ConstraintsWithoutSolverTest {

    private final AngleSolverState state = new AngleSolverState();
    private final Settings settings = new Settings();
    private final SelectionManager selection = new SelectionManager(null);
    private final ConstraintSelection focus = new ConstraintSelection();
    private final BoxController boxes = new BoxController();
    private final int[] rows = {3};
    private final AngleSolverTable table = new AngleSolverTable(state, settings, selection, focus, () -> rows[0]);
    private final AngleSolverConstraintSource source = new AngleSolverConstraintSource(
            state, boxes, () -> settings.showConstraints, settings, selection, focus);

    public ConstraintsWithoutSolverTest() {
        settings.viewAngleSolver = false;
        settings.viewRoute = false;
        for (int i = 0; i < 3; i++) boxes.add(tickAt(i));
    }

    private static TickState tickAt(double x) {
        return new TickState(new Vec3dCore(x, 64.0, 0.5), true, false, false, 0f, Collections.<Vec3dCore>emptyList(), new Vec3dCore(0, 0, 0), false, 0.0);
    }

    private void tick() {
        source.onClientTick();
        table.onClientTick();
    }

    private void constrain(int tick, double value) {
        state.tickConstraints(tick).getConstraints().add(Constraint.scalar(Constraint.Field.X, Constraint.Op.GT, value));
    }

    @Test
    public void aTasWithoutConstraintsLooksAsBefore() {
        tick();
        assertFalse(table.isActive());
        assertEquals(0, size(source.populatedTicks()));
    }

    @Test
    public void theFirstConstraintShowsWithBothWindowsClosed() {
        tick();
        source.revision();
        constrain(1, 0.5);
        tick();
        assertTrue(table.isActive());
        assertEquals(1, source.platesAt(1).size());
    }

    @Test
    public void deletingTheLastConstraintKeepsTheColumns() {
        constrain(1, 0.5);
        tick();
        state.tickConstraints(1).getConstraints().clear();
        tick();
        assertTrue(table.isActive());
        table.onTasReplaced();
        assertFalse(table.isActive());
    }

    @Test
    public void showConstraintsOffHidesPlatesAndColumns() {
        constrain(1, 0.5);
        tick();
        assertNotEquals(0L, source.revision());
        settings.showConstraints = false;
        tick();
        assertFalse(table.isActive());
        assertEquals(0L, source.revision());
        assertTrue(source.platesAt(1).isEmpty());
        settings.viewAngleSolver = true;
        assertTrue(table.isActive());
    }

    @Test
    public void platesAreReusedUntilSomethingChanges() {
        constrain(1, 0.5);
        tick();
        long first = source.revision();
        List<ConstraintPlate> plates = source.platesAt(1);
        tick();
        assertEquals(first, source.revision());
        assertSame(plates, source.platesAt(1));

        selection.selectRows(1, 1);
        assertNotEquals(first, source.revision());
        assertTrue(source.platesAt(1).get(0).highlighted);
        selection.clear();
        assertEquals(first, source.revision());
        assertFalse(source.platesAt(1).get(0).highlighted);
    }

    @Test
    public void anEditedConstraintShowsAfterTheNextTick() {
        constrain(1, 0.5);
        tick();
        long first = source.revision();
        constrain(2, 0.5);
        assertEquals("one frame draws from one snapshot", 1, size(source.populatedTicks()));
        tick();
        assertNotEquals(first, source.revision());
        assertEquals(2, size(source.populatedTicks()));
        state.tickConstraints(1).getConstraints().clear();
        tick();
        assertEquals(1, size(source.populatedTicks()));
        assertTrue(source.platesAt(1).isEmpty());
    }

    @Test
    public void theColumnsStayWhenATasWithConstraintsIsLoadedAndGoWithTheWorld() {
        constrain(1, 0.5);
        tick();
        table.onTasReplaced();
        assertTrue(table.isActive());
        rows[0] = 0;
        table.onTasReplaced();
        tick();
        assertFalse(table.isActive());
    }

    @Test
    public void pathAndStyleChangesShowWithoutATick() {
        constrain(1, 0.5);
        tick();
        long first = source.revision();
        List<ConstraintPlate> plates = source.platesAt(1);
        settings.constraintFrontHeight += 1f;
        assertEquals(first, source.revision());
        assertNotSame(plates, source.platesAt(1));
        plates = source.platesAt(1);
        boxes.add(tickAt(9));
        source.revision();
        assertNotSame(plates, source.platesAt(1));
    }

    @Test
    public void startAndGoalStayInsideTheTasWithoutTheWindow() {
        constrain(1, 0.5);
        state.setLandingTick(2);
        rows[0] = 2;
        tick();
        assertEquals(1, state.getLandingTick());
    }

    private static int size(Iterable<Integer> ticks) {
        int n = 0;
        for (int ignored : ticks) n++;
        return n;
    }
}

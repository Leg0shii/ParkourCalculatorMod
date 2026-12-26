package de.legoshi.parkourcalc.ui;

import de.legoshi.parkourcalc.core.FakeMinecraftAccess;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.ConstraintKeyController;
import de.legoshi.parkourcalc.core.ui.ConstraintSelection;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteGoalMarkTest {

    private static final int GOAL = 3;

    private final Set<List<Integer>> plates = new HashSet<List<Integer>>();
    private final Set<List<Integer>> vines = new HashSet<List<Integer>>();
    private final AngleSolverState state = new AngleSolverState();
    private FakeMinecraftAccess mc;
    private ConstraintKeyController controller;
    private SelectionManager selection;
    private Set<Integer> asked;
    private int rowForMark = GOAL;

    @Before
    public void setUp() {
        mc = new FakeMinecraftAccess() {
            @Override
            public double[] getPressurePlateFootprint(int x, int y, int z) {
                return plates.contains(Arrays.asList(x, y, z)) ? new double[] {x + 0.125, x + 0.875, z + 0.125, z + 0.875} : null;
            }

            @Override
            public boolean isClimbable(int x, int y, int z) {
                return vines.contains(Arrays.asList(x, y, z));
            }
        };
        selection = new SelectionManager(mc);
        controller = new ConstraintKeyController(mc, state, selection, new ConstraintSelection(), () -> { },
                false, () -> GOAL + 1, new Settings(), s -> { });
        controller.setHeightRow(row -> row == GOAL);
        controller.setGoalRow(new ConstraintKeyController.GoalRow() {
            @Override
            public int rowForMark(Set<Integer> selectedRows, boolean plain) {
                asked = selectedRows;
                return rowForMark;
            }

            @Override
            public boolean marksBlocks(boolean plain) {
                return true;
            }
        });
    }

    private void block(int x, int y, int z) {
        mc.addBlock(x, y, z, new AABB(new Vec3dCore(x, y, z), new Vec3dCore(x + 1.0, y + 1.0, z + 1.0)));
    }

    private void press(double x, double y, double z, double toX, double toY, double toZ) {
        mc.eyePosition = new Vec3dCore(x, y, z);
        mc.lookDirection = new Vec3dCore(toX - x, toY - y, toZ - z);
        controller.onKey(false, false);
    }

    private Constraint only(Constraint.Field field) {
        Constraint found = null;
        for (Constraint c : state.tickConstraints(GOAL).getConstraints()) {
            if (c.getField() != field) continue;
            assertNull("one constraint on " + field, found);
            found = c;
        }
        return found;
    }

    private void assertBlock(double x0, double x1, double y, double z0, double z1) {
        assertEquals(y, only(Constraint.Field.Y).getValue(), 1.0e-9);
        assertEquals(x0, only(Constraint.Field.X).getLo(), 1.0e-6);
        assertEquals(x1, only(Constraint.Field.X).getHi(), 1.0e-6);
        assertEquals(z0, only(Constraint.Field.Z).getLo(), 1.0e-6);
        assertEquals(z1, only(Constraint.Field.Z).getHi(), 1.0e-6);
    }

    @Test
    public void aPlateIsStoodOnAtTheHeightOfTheBlockUnderIt() {
        block(0, 63, 4);
        plates.add(Arrays.asList(0, 64, 4));
        press(0.5, 65.62, 0.5, 0.5, 64.0, 4.5);
        assertBlock(-0.3, 1.3, 64.0, 3.7, 5.3);
    }

    @Test
    public void aPlateSeenFromBelowOrFromAboveIsTheSameGoal() {
        block(0, 63, 4);
        plates.add(Arrays.asList(0, 64, 4));
        press(0.5, 63.9, 0.5, 0.5, 64.4, 4.5);
        assertBlock(-0.3, 1.3, 64.0, 3.7, 5.3);
        state.tickConstraints(GOAL).getConstraints().clear();
        press(0.5, 70.0, 4.4, 0.5, 64.0, 4.5);
        assertBlock(-0.3, 1.3, 64.0, 3.7, 5.3);
    }

    @Test
    public void theSideOfTheGoalBlockMarksTheBlock() {
        block(0, 65, 4);
        press(0.5, 65.62, 0.5, 0.5, 65.5, 4.5);
        assertBlock(-0.3, 1.3, 66.0, 3.7, 5.3);
    }

    @Test
    public void theSideOfAWallMarksItsTop() {
        for (int y = 64; y < 67; y++) block(0, y, 4);
        press(0.5, 65.62, 0.5, 0.5, 64.5, 4.5);
        assertBlock(-0.3, 1.3, 67.0, 3.7, 5.3);
    }

    @Test
    public void aVineOnAWallMarksTheTopOfTheWallBehindIt() {
        for (int y = 64; y < 67; y++) {
            block(0, y, 4);
            vines.add(Arrays.asList(0, y, 3));
        }
        press(0.5, 65.62, 0.5, 0.5, 64.5, 4.5);
        assertBlock(-0.3, 1.3, 67.0, 3.7, 5.3);
    }

    @Test
    public void aBlockWithoutRoomOnTopKeepsTheWallLimit() {
        block(0, 64, 4);
        for (int x = -1; x <= 1; x++) {
            for (int z = 3; z <= 5; z++) mc.worldBoxes.add(new AABB(new Vec3dCore(x, 66.0, z), new Vec3dCore(x + 1.0, 66.5, z + 1.0)));
        }
        press(0.5, 64.5, 0.5, 0.5, 64.5, 4.5);
        assertNull(only(Constraint.Field.X));
        assertEquals(3.7, only(Constraint.Field.Z).getValue(), 1.0e-6);
    }

    @Test
    public void theUndersideMarksTheBlockToo() {
        block(0, 69, 4);
        press(0.5, 65.62, 0.5, 0.5, 69.0, 4.5);
        assertBlock(-0.3, 1.3, 70.0, 3.7, 5.3);
    }

    @Test
    public void aWallBesideTheGoalLimitsIt() {
        block(0, 63, 4);
        press(0.5, 65.62, 0.5, 0.5, 64.0, 4.5);
        assertBlock(-0.3, 1.3, 64.0, 3.7, 5.3);
        block(1, 66, 4);
        press(0.5, 66.5, 4.5, 1.0, 66.5, 4.5);
        Constraint limit = state.tickConstraints(GOAL).getConstraints().get(3);
        assertEquals(Constraint.Field.X, limit.getField());
        assertEquals(Constraint.Op.LE, limit.getOp());
        assertEquals(0.7, limit.getValue(), 1.0e-6);
    }

    @Test
    public void theSideOfAnotherBlockMovesTheGoal() {
        block(0, 63, 4);
        press(0.5, 65.62, 0.5, 0.5, 64.0, 4.5);
        block(1, 66, 4);
        press(0.5, 66.5, 4.5, 1.0, 66.5, 4.5);
        block(4, 65, 9);
        press(4.5, 65.62, 0.5, 4.5, 65.5, 9.5);
        assertBlock(3.7, 5.3, 66.0, 8.7, 10.3);
        assertEquals("the limit of the old goal is gone", 3, state.tickConstraints(GOAL).getConstraints().size());
    }

    @Test
    public void withTheOtherKeyTheSideStaysAWallToPass() {
        block(0, 65, 4);
        mc.eyePosition = new Vec3dCore(0.5, 65.62, 0.5);
        mc.lookDirection = new Vec3dCore(0.0, -0.1, 4.0);
        controller.onKey(true, false);
        assertNull(only(Constraint.Field.X));
        assertEquals(Constraint.Op.GE, only(Constraint.Field.Z).getOp());
    }

    @Test
    public void theGoalKeyTakesTheBlockWhateverIsSelected() {
        block(0, 65, 4);
        selection.selectRows(1, 1);
        rowForMark = -1;
        mc.eyePosition = new Vec3dCore(0.5, 65.62, 0.5);
        mc.lookDirection = new Vec3dCore(0.0, -0.12, 4.0);
        controller.onGoalKey();
        assertNull(state.tickConstraintsOrNull(1));
        assertNull(state.tickConstraintsOrNull(GOAL));
        rowForMark = GOAL;
        controller.onGoalKey();
        assertBlock(-0.3, 1.3, 66.0, 3.7, 5.3);
        assertTrue(asked.isEmpty());
        assertNull(state.tickConstraintsOrNull(1));
        assertEquals(1, selection.getSelectedRows().size());
    }
}

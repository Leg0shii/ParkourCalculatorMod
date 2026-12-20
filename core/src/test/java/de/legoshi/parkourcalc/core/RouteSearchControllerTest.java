package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.Cell;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.World;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteSearchControllerTest {

    private static final int POLL_LIMIT = 100_000;

    @Test
    public void addEndAppendsOneEndRowAfterTheLastTick() {
        Rig rig = new Rig(4);
        rig.state.tickConstraints(2).getConstraints().add(Constraint.scalar(Constraint.Field.X, Constraint.Op.GT, 1.0));
        assertTrue(rig.controller.canAddEnd());
        assertEquals(4, rig.controller.addEnd());
        assertEquals(5, rig.inputs.size());
        assertTrue(rig.controller.isEnd(4));
        assertEquals(4, rig.lastDirty);
        assertEquals(1, rig.state.tickConstraintsOrNull(2).getConstraints().size());
        assertTrue(rig.state.tickConstraintsOrNull(4) == null || rig.state.tickConstraintsOrNull(4).getConstraints().isEmpty());
        assertFalse(rig.controller.canSearch());
        assertFalse(rig.controller.canAddEnd());
    }

    @Test
    public void foundTicksGoAboveEndAndItsConstraintsStayOnTheLandingRow() {
        Rig rig = new Rig(2);
        rig.controller.addEnd();
        int end = rig.controller.endIndex();
        rig.state.setFootprint(end, 5.001, 6.999, -0.999, 0.999);
        assertTrue(rig.controller.canSearch());
        rig.controller.search();
        rig.finish();
        assertFalse(rig.controller.isActive());
        assertEquals(RouteSearchController.Phase.FOUND, rig.controller.phase());
        int landing = rig.inputs.size() - 1;
        assertEquals(landing - end, rig.controller.foundTicks());
        assertTrue(landing > end);
        assertEquals(2, rig.rangeCount(landing));
        assertEquals(end, rig.lastDirty);
        Vec3dCore p = rig.positionAtStartOf(landing);
        assertEquals(1.0, p.y, 1e-9);
        assertTrue(p.x >= 5.001 && p.x <= 6.999);
    }

    @Test
    public void editingTheTasStopsTheSearch() {
        Rig rig = new Rig(1);
        rig.controller.addEnd();
        rig.state.tickConstraints(rig.controller.endIndex()).getConstraints()
                .add(Constraint.scalar(Constraint.Field.X, Constraint.Op.GT, 25.0));
        rig.controller.search();
        rig.inputs.getRows().add(0, new InputRow());
        rig.finish();
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("Stopped: the TAS changed", rig.controller.failure());
    }

    @Test
    public void deletingTheEndRowEndsTheSession() {
        Rig rig = new Rig(1);
        rig.controller.addEnd();
        rig.inputs.getRows().remove(rig.controller.endIndex());
        assertFalse(rig.controller.isActive());
        assertFalse(rig.controller.canSearch());
    }

    @Test
    public void facingConstraintsAreNoGoal() {
        Rig rig = new Rig(1);
        rig.controller.addEnd();
        List<Constraint> list = rig.state.tickConstraints(rig.controller.endIndex()).getConstraints();
        list.add(Constraint.scalar(Constraint.Field.F, Constraint.Op.EQ, 0.0));
        assertFalse(rig.controller.hasGoal());
        list.add(Constraint.scalar(Constraint.Field.Z, Constraint.Op.LE, 0.0));
        assertTrue(rig.controller.hasGoal());
    }

    private static final class Rig {
        final MediumWorldFakeSimulator sim;
        final FakeMinecraftAccess mc = new FakeMinecraftAccess();
        final InputData inputs = new InputData();
        final AngleSolverState state = new AngleSolverState();
        final RouteSearchController controller;
        int lastDirty = -1;

        Rig(int rows) {
            World world = new World()
                    .add(Cell.SOLID, -10, -1, -10, 30, 0, 10)
                    .add(Cell.SOLID, 5, 0, -1, 7, 1, 1);
            sim = new MediumWorldFakeSimulator(world);
            sim.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
            sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
            sim.setStartYaw(-90f);
            for (int i = 0; i < rows; i++) inputs.getRows().add(new InputRow());
            controller = new RouteSearchController(inputs, state, sim, mc, this::checkpointAt, () -> { },
                    t -> lastDirty = t);
        }

        Checkpoint checkpointAt(int index) {
            sim.resetToStart();
            for (int i = 0; i < index; i++) {
                sim.applyInput(inputs.get(i));
                sim.tick();
            }
            return sim.saveCheckpoint();
        }

        Vec3dCore positionAtStartOf(int index) {
            checkpointAt(index);
            return sim.getCurrentPosition();
        }

        int rangeCount(int tick) {
            int n = 0;
            for (Constraint c : state.tickConstraints(tick).getConstraints()) if (c.isRange()) n++;
            return n;
        }

        void finish() {
            for (int i = 0; i < POLL_LIMIT && controller.isRunning(); i++) controller.poll();
            assertFalse(controller.isRunning());
        }
    }
}

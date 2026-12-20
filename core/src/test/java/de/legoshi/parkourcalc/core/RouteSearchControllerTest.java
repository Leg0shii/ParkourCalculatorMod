package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.Cell;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.World;
import de.legoshi.parkourcalc.core.routesearch.RouteConstraint;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class RouteSearchControllerTest {

    private static final int POLL_LIMIT = 100_000;

    @Test
    public void appliedRouteReplacesEveryTickFromTheStartTick() {
        Rig rig = new Rig(6);
        rig.controller.setFromTick(3);
        rig.controller.fillFromBlock(new int[]{5, 0, 0});
        rig.controller.start();
        rig.finish();
        assertEquals(RouteSearchController.Phase.FOUND, rig.controller.phase());
        int found = rig.controller.foundTicks();
        assertTrue(found > 0);
        rig.controller.apply();
        assertEquals(2 + found, rig.inputs.size());
        assertEquals(2, rig.lastDirty);
        assertEquals(RouteSearchController.Phase.IDLE, rig.controller.phase());
        assertTrue(rig.landsOnTarget());
    }

    @Test
    public void aBlockWithATopFillsAStandGoal() {
        Rig rig = new Rig(1);
        rig.controller.fillFromBlock(new int[]{5, 0, 0});
        List<RouteConstraint> rows = rig.controller.constraints();
        assertEquals(4, rows.size());
        assertEquals(RouteConstraint.Op.BETWEEN, rows.get(0).op());
        assertEquals(4.7, rows.get(0).lo(), 1e-9);
        assertEquals(6.3, rows.get(0).hi(), 1e-9);
        assertEquals(1.0, rows.get(2).value(), 0.0);
        assertEquals(RouteConstraint.Field.GROUND, rows.get(3).field());
    }

    @Test
    public void anEmptyBlockFillsAnEnterGoal() {
        Rig rig = new Rig(1);
        rig.controller.fillFromBlock(new int[]{8, 3, 0});
        List<RouteConstraint> rows = rig.controller.constraints();
        assertEquals(3, rows.size());
        assertEquals(RouteConstraint.Field.Y, rows.get(2).field());
        assertEquals(3 - 1.8, rows.get(2).lo(), 1e-9);
        assertEquals(4.0, rows.get(2).hi(), 0.0);
    }

    @Test
    public void axisOpsAddChangeAndDropOneRowEach() {
        Rig rig = new Rig(1);
        rig.controller.fillFromBlock(new int[]{8, 3, 0});
        rig.controller.setOp(RouteConstraint.Field.Y, RouteConstraint.Op.GE);
        assertEquals(RouteConstraint.Op.GE, rig.controller.constraintFor(RouteConstraint.Field.Y).op());
        rig.controller.setOp(RouteConstraint.Field.Z, null);
        assertEquals(null, rig.controller.constraintFor(RouteConstraint.Field.Z));
        rig.controller.setOp(RouteConstraint.Field.Z, RouteConstraint.Op.BETWEEN);
        assertEquals(0.5, rig.controller.constraintFor(RouteConstraint.Field.Z).hi(), 0.0);
        rig.controller.setGroundRequired(true);
        rig.controller.setGroundRequired(true);
        assertEquals(4, rig.controller.constraints().size());
        rig.controller.setGroundRequired(false);
        assertFalse(rig.controller.groundRequired());
    }

    @Test
    public void searchNeedsAPositionRow() {
        Rig rig = new Rig(1);
        assertFalse(rig.controller.canStart());
        rig.controller.constraints().add(RouteConstraint.onGround());
        assertFalse(rig.controller.canStart());
        rig.controller.setOp(RouteConstraint.Field.X, RouteConstraint.Op.GE);
        assertTrue(rig.controller.canStart());
    }

    @Test
    public void editingTheTasStopsTheSearch() {
        Rig rig = new Rig(3);
        rig.controller.fillFromBlock(new int[]{15, -1, 0});
                rig.controller.start();
        rig.inputs.getRows().add(new InputRow());
        rig.finish();
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("Stopped: the TAS changed", rig.controller.failure());
        assertFalse(rig.controller.canApply());
    }

    @Test
    public void startPastTheSimulationFails() {
        Rig rig = new Rig(2);
        rig.reach = 1;
        rig.controller.setFromTick(3);
        rig.controller.fillFromBlock(new int[]{5, 0, 0});
        rig.controller.start();
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("The simulation does not reach tick 3 yet", rig.controller.failure());
    }

    @Test
    public void tooFewTicksReportsNoRoute() {
        Rig rig = new Rig(1);
        rig.controller.fillFromBlock(new int[]{5, 0, 0});
        rig.controller.setMaxTicks(4);
        rig.controller.start();
        rig.finish();
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("No route within 4 ticks", rig.controller.failure());
    }

    private static final class Rig {
        final MediumWorldFakeSimulator sim;
        final FakeMinecraftAccess mc = new FakeMinecraftAccess();
        final InputData inputs = new InputData();
        final RouteSearchController controller;
        int lastDirty = -1;
        int reach = Integer.MAX_VALUE;

        Rig(int rows) {
            World world = new World()
                    .add(Cell.SOLID, -10, -1, -10, 30, 0, 10)
                    .add(Cell.SOLID, 5, 0, -1, 7, 1, 1);
            sim = new MediumWorldFakeSimulator(world);
            sim.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
            sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
            sim.setStartYaw(-90f);
            mc.addBlock(5, 0, 0, new AABB(new Vec3dCore(5, 0, 0), new Vec3dCore(6, 1, 1)));
            for (int i = 0; i < rows; i++) inputs.getRows().add(new InputRow());
            controller = new RouteSearchController(inputs, sim, mc, this::checkpointAt, () -> { }, t -> lastDirty = t);
        }

        Checkpoint checkpointAt(int index) {
            if (index > reach) return null;
            sim.resetToStart();
            for (int i = 0; i < index; i++) {
                sim.applyInput(inputs.get(i));
                sim.tick();
            }
            return sim.saveCheckpoint();
        }

        void finish() {
            for (int i = 0; i < POLL_LIMIT && controller.isRunning(); i++) controller.poll();
            assertFalse(controller.isRunning());
        }

        boolean landsOnTarget() {
            sim.resetToStart();
            List<InputRow> rows = new ArrayList<InputRow>(inputs.getRows());
            for (InputRow r : rows) {
                sim.applyInput(r);
                sim.tick();
            }
            Vec3dCore p = sim.getCurrentPosition();
            assertNotNull(p);
            return sim.isCurrentOnGround() && Math.abs(p.y - 1.0) < 1e-6 && p.x + 0.3 > 5.0 && p.x - 0.3 < 6.0;
        }
    }
}

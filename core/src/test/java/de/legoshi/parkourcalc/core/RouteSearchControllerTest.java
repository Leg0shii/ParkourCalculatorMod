package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class RouteSearchControllerTest {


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
    public void theNextRouteStartsAtTheLandingTickOfTheLastOne() {
        Rig rig = new Rig(1, ArrayWorldAccess.floor(20));
        rig.controller.addEnd();
        rig.state.setFootprint(rig.controller.endIndex(), 2.0, 3.0, -0.5, 0.5);
        rig.controller.search();
        rig.finish();
        assertEquals(RouteSearchController.Phase.FOUND, rig.controller.phase());
        int size = rig.inputs.size();
        int joint = size - 1;
        int end = rig.controller.addEnd();
        assertEquals(size, end);
        assertEquals(2, rig.rangeCount(joint));
        rig.state.setFootprint(end, 6.0, 7.0, -0.5, 0.5);
        rig.controller.search();
        rig.finish();
        assertEquals(RouteSearchController.Phase.FOUND, rig.controller.phase());
        assertEquals(size + rig.controller.foundTicks(), rig.inputs.size());
        assertEquals(2, rig.rangeCount(joint));
        assertEquals(2, rig.rangeCount(rig.inputs.size() - 1));
        double[] first = rig.state.footprintOrNull(joint);
        assertEquals(2.0, first[0], 0.0);
        assertTrue(rig.positionAtStartOf(joint).x >= 2.0 && rig.positionAtStartOf(joint).x <= 3.0);
        double x = rig.positionAtStartOf(rig.inputs.size() - 1).x;
        assertTrue(x >= 6.0 && x <= 7.0);
        assertTrue(rig.inputs.get(joint).isKeyActive(InputRow.Key.W) || rig.inputs.get(joint).isKeyActive(InputRow.Key.S)
                || rig.inputs.get(joint).isKeyActive(InputRow.Key.A) || rig.inputs.get(joint).isKeyActive(InputRow.Key.D));
    }

    @Test
    public void aSearchThatFailsLeavesTheLandingRowInPlace() {
        Rig rig = new Rig(3);
        rig.state.setFootprint(2, 1.0, 2.0, -0.5, 0.5);
        assertEquals(3, rig.controller.addEnd());
        rig.state.setFootprint(3, 1.0, 2.0, -0.5, 0.5);
        rig.controller.search();
        assertEquals(3, rig.controller.startTick());
        rig.inputs.getRows().add(0, new InputRow());
        rig.finish();
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals(5, rig.inputs.size());
        assertEquals(2, rig.rangeCount(2));
        assertEquals(2, rig.rangeCount(3));
    }

    @Test
    public void aRowBeforeTheEndThatPressesAKeyStays() {
        Rig rig = new Rig(3);
        rig.state.setFootprint(2, 1.0, 2.0, -0.5, 0.5);
        rig.inputs.get(2).setKeyActive(InputRow.Key.W, true);
        rig.controller.addEnd();
        rig.state.setFootprint(3, 6.0, 7.0, -0.5, 0.5);
        rig.controller.search();
        assertEquals(4, rig.controller.startTick());
        rig.inputs.getRows().add(0, new InputRow());
        rig.finish();
    }

    private static Rig routeWithIdleRows(int idle) {
        Rig rig = new Rig(2);
        rig.controller.addEnd();
        rig.state.setFootprint(rig.controller.endIndex(), 5.001, 6.999, -0.999, 0.999);
        rig.controller.search();
        rig.finish();
        assertEquals(RouteSearchController.Phase.FOUND, rig.controller.phase());
        for (int i = 0; i < idle; i++) rig.inputs.getRows().add(2, new InputRow());
        rig.state.onRowsInserted(2, idle, rig.inputs.size());
        return rig;
    }

    @Test
    public void aBlockBehindTheOldRowsStaysOutOfALongerRoute() {
        List<BlockOverride> rows = new ArrayList<BlockOverride>();
        rows.add(new BlockOverride(4, 20, 0, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(1, 2, 1, 0, 0, "minecraft:stone", "minecraft:air"));
        List<BlockOverride> out = RouteSearchController.shifted(rows, 2, 2, 1000);
        assertEquals(1003, out.get(0).startTick);
        assertEquals(1019, out.get(0).endTick);
        assertEquals(1, out.get(1).startTick);
        assertEquals(2, out.get(1).endTick);
        out = RouteSearchController.shifted(rows, 3, 2, 1000);
        assertEquals(1004, out.get(0).startTick);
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
    public void aStartOnTheGroundIsNotInTheAir() {
        Rig rig = new Rig(1);
        rig.controller.addEnd();
        rig.state.tickConstraints(rig.controller.endIndex()).getConstraints()
                .add(Constraint.scalar(Constraint.Field.X, Constraint.Op.GT, 25.0));
        rig.controller.search();
        assertFalse(rig.controller.startsInAir());
        rig.inputs.getRows().add(0, new InputRow());
        rig.finish();
    }

    @Test
    public void aStartAboveTheGroundIsReportedAsInTheAir() {
        Rig rig = new Rig(1);
        rig.sim.setStartPosition(new Vec3dCore(0.5, 3.0, 0.5));
        rig.controller.addEnd();
        rig.state.tickConstraints(rig.controller.endIndex()).getConstraints()
                .add(Constraint.scalar(Constraint.Field.X, Constraint.Op.GT, 25.0));
        rig.controller.search();
        assertTrue(rig.controller.startsInAir());
        assertEquals(rig.controller.endIndex() + 1, rig.controller.startTick());
        rig.inputs.getRows().add(0, new InputRow());
        rig.finish();
    }

    private static RouteSearchController.Calmed calmed(double worth) {
        return new RouteSearchController.Calmed(new ArrayList<List<InputRow>>(), new double[]{0.0, 0.0, 0.0, worth}, "");
    }

    @Test
    public void theFirstCalmChoiceThatPassesIsUsedAndTheRawRouteOnlyWhenNoneDoes() {
        Rig rig = new Rig(0);
        List<InputRow> calm = rowsOf(3);
        List<InputRow> tidy = rowsOf(3);
        List<InputRow> raw = rowsOf(3);
        RouteFeed.Candidate c = new RouteFeed.Candidate(Arrays.asList(calm, tidy), raw, false);
        assertSame(calm, rig.controller.firstPassing(c, r -> null));
        assertSame(tidy, rig.controller.firstPassing(c, r -> r == calm ? "off" : null));
        assertSame(raw, rig.controller.firstPassing(c, r -> r == raw ? null : "off"));
        assertNull(rig.controller.firstPassing(c, r -> "off"));
        RouteFeed.Candidate recalm = new RouteFeed.Candidate(Arrays.asList(calm), raw, true);
        assertNull(rig.controller.firstPassing(recalm, r -> r == raw ? null : "off"));
        RouteFeed.Candidate none = new RouteFeed.Candidate(new ArrayList<List<InputRow>>(), raw, false);
        assertSame(raw, rig.controller.firstPassing(none, r -> null));
    }

    private static String described(Rig rig) {
        StringBuilder out = new StringBuilder();
        for (InputRow r : rig.inputs.getRows()) {
            for (InputRow.Key k : InputRow.Key.values()) out.append(r.isKeyActive(k) ? k.name() : "");
            out.append(r.getYaw()).append('\n');
        }
        return out.toString();
    }

    private static void offerATickMore(Rig rig, int first) {
        int ticks = rig.controller.foundTicks();
        List<InputRow> shortest = new ArrayList<InputRow>();
        for (InputRow r : rig.inputs.getRows().subList(first, first + ticks)) shortest.add(r.copy());
        List<InputRow> longer = new ArrayList<InputRow>();
        longer.add(new InputRow());
        for (InputRow r : shortest) longer.add(r.copy());
        rig.controller.offerPath(first, shortest, new double[]{4.0, 140.0, 39.0, 5.8}, longer, new double[]{3.0, 117.0, 25.0, 4.9}, null);
    }

    private static List<InputRow> rowsOf(int n) {
        List<InputRow> rows = new ArrayList<InputRow>();
        for (int i = 0; i < n; i++) rows.add(new InputRow());
        return rows;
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

    @Test
    public void aFlickedLeverCountsAsAPress() {
        Rig rig = new Rig(6);
        rig.inputs.get(3).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
        BlockOverride hatch = new BlockOverride(4, BlockOverride.NO_END, 9, 9, 9, "minecraft:iron_trapdoor[open=true]", "minecraft:iron_trapdoor[open=false]");
        BlockOverride lever = new BlockOverride(4, BlockOverride.NO_END, 9, 10, 9, "minecraft:lever[facing=west,powered=true]", "minecraft:lever[facing=west,powered=false]", true);
        rig.inputs.getBlockOverrides().add(hatch);
        assertFalse(rig.controller.pressesIn(1, 4));
        rig.inputs.getBlockOverrides().add(lever);
        assertTrue(rig.controller.pressesIn(1, 4));
        assertFalse(rig.controller.pressesIn(4, 5));
        rig.inputs.getBlockOverrides().clear();
        String shut = "minecraft:trapdoor[facing=north,half=top,open=false]";
        String open = "minecraft:trapdoor[facing=north,half=top,open=true]";
        rig.inputs.getBlockOverrides().add(new BlockOverride(4, BlockOverride.NO_END, 9, 10, 9, shut, open, true));
        assertTrue(rig.controller.pressesIn(1, 4));
        rig.inputs.getBlockOverrides().clear();
        rig.inputs.getBlockOverrides().add(new BlockOverride(4, BlockOverride.NO_END, 9, 10, 9, shut, open));
        assertFalse(rig.controller.pressesIn(1, 4));
        rig.inputs.getBlockOverrides().clear();
        rig.inputs.getBlockOverrides().add(new BlockOverride(24, BlockOverride.NO_END, 9, 10, 9, shut, open));
        assertTrue(rig.controller.pressesIn(1, 4));
    }

    @Test
    public void shortenKeepsBlockOverrideTimingAroundTheCut() {
        List<BlockOverride> rows = new ArrayList<BlockOverride>();
        rows.add(new BlockOverride(3, 8, 0, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(15, BlockOverride.NO_END, 1, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(9, 20, 2, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(2, 11, 3, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(10, 11, 4, 0, 0, "minecraft:stone", "minecraft:air"));
        List<BlockOverride> out = RouteSearchController.shifted(rows, 4, 10, 4);
        assertEquals(3, out.get(0).startTick);
        assertEquals(8, out.get(0).endTick);
        assertEquals(12, out.get(1).startTick);
        assertEquals(BlockOverride.NO_END, out.get(1).endTick);
        assertEquals(9, out.get(2).startTick);
        assertEquals(17, out.get(2).endTick);
        assertEquals(2, out.get(3).startTick);
        assertEquals(8, out.get(3).endTick);
        assertEquals(10, out.get(4).startTick);
        assertEquals(11, out.get(4).endTick);
    }

    private static FastWorld withPlatform() {
        FastWorld world = ArrayWorldAccess.floor(30);
        ArrayWorldAccess.fill(world, 5, 0, -1, 7, 1, 1);
        return world;
    }

    private static final class Rig {
        final FastSimulator sim;
        final ArrayWorldAccess mc;
        final InputData inputs = new InputData();
        final AngleSolverState state = new AngleSolverState();
        final RouteSearchController controller;
        int lastDirty = -1;

        Rig(int rows) {
            this(rows, withPlatform());
        }

        Rig(int rows, FastWorld world) {
            sim = new FastSimulator(Movement189.on(world));
            mc = new ArrayWorldAccess(world, sim);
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
            ArrayWorldAccess.untilDone(controller);
            assertFalse(controller.isRunning());
        }
    }

    @Test
    public void theWaitForAShorterRouteGrowsWithTheTimeTheLastGainTook() {
        assertEquals(2.5, RouteSearchController.earlyQuiet(0.5) / 1.0e9, 1.0e-6);
        assertEquals(5.0, RouteSearchController.earlyQuiet(2.0) / 1.0e9, 1.0e-6);
        assertEquals(6.5, RouteSearchController.earlyQuiet(6.5) / 1.0e9, 1.0e-6);
        assertEquals(8.0, RouteSearchController.earlyQuiet(20.0) / 1.0e9, 1.0e-6);
    }
}

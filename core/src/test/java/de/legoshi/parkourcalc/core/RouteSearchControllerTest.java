package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.Cell;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.World;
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

    private static final int POLL_LIMIT = 100_000;

    @Test
    public void aFailedSearchNamesWhatItTried() {
        assertEquals("No route found. Planned routes of 33 to 57 ticks were tried. The free search got 214 ticks far.",
                RouteSearchController.searchedNote(33, 57, 214));
        assertEquals("No route found. Planned routes of 33 ticks were tried.", RouteSearchController.searchedNote(33, 33, 0));
        assertEquals("No route found. The free search got 214 ticks far.", RouteSearchController.searchedNote(-1, 0, 214));
        assertEquals("No route found.", RouteSearchController.searchedNote(-1, 0, 0));
    }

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
        Rig rig = new Rig(1, new World().add(Cell.SOLID, -10, -1, -10, 20, 0, 10));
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
    public void recalculateReplacesTheRowsBetweenStartAndEnd() {
        Rig rig = routeWithIdleRows(6);
        int landing = rig.inputs.size() - 1;
        int old = landing - 2;
        for (int i = 0; i < 3; i++) rig.inputs.getRows().add(new InputRow());
        rig.state.onRowsInserted(landing + 1, 3, rig.inputs.size());
        rig.inputs.get(landing + 1).setYaw(12f);
        rig.inputs.get(0).setYaw(3f);
        rig.inputs.get(1).setYaw(-3f);
        rig.state.tickConstraints(2).getConstraints().add(Constraint.range(Constraint.Field.Z, 0.0, 1.0, true, true));
        rig.state.tickConstraints(5).getConstraints().add(Constraint.range(Constraint.Field.Z, 0.0, 1.0, true, true));
        rig.checkpointAt(landing + 2);
        float facing = rig.sim.getCurrentYaw();
        rig.controller.recalculate(2, landing - 1);
        rig.finish();
        assertEquals(RouteSearchController.Phase.FOUND, rig.controller.phase());
        int found = rig.controller.foundTicks();
        assertTrue(found + " of " + old, found > 0 && found <= old);
        assertEquals(2 + found + 1 + 3, rig.inputs.size());
        assertEquals(3f, rig.inputs.get(0).getYaw(), 0f);
        assertEquals(-3f, rig.inputs.get(1).getYaw(), 0f);
        assertEquals(1, rig.rangeCount(2));
        for (int i = 3; i < 2 + found; i++) assertEquals("tick " + i, 0, rig.rangeCount(i));
        assertEquals(2, rig.rangeCount(2 + found));
        Vec3dCore at = rig.positionAtStartOf(2 + found);
        assertTrue(at.x >= 5.001 && at.x <= 6.999);
        rig.checkpointAt(2 + found + 2);
        assertEquals(0.0, Math.IEEEremainder(facing - rig.sim.getCurrentYaw(), 360.0), 1.0e-3);
    }

    @Test
    public void recalculateKeepsTheOldRowsWhenNothingShorterExists() {
        Rig rig = routeWithIdleRows(0);
        int landing = rig.inputs.size() - 1;
        List<InputRow> before = new ArrayList<InputRow>(rig.inputs.getRows());
        rig.controller.recalculate(landing - 2, landing - 1);
        rig.finish();
        assertTrue(rig.inputs.size() <= before.size());
        for (int i = 0; i < landing - 2; i++) assertEquals("tick " + i, before.get(i), rig.inputs.get(i));
        assertEquals(2, rig.rangeCount(rig.inputs.size() - 1));
        Vec3dCore at = rig.positionAtStartOf(rig.inputs.size() - 1);
        assertTrue(at.x >= 5.001 && at.x <= 6.999);
    }

    @Test
    public void recalculateWithNothingBetweenStartAndEndIsARoute() {
        Rig rig = new Rig(5);
        rig.state.setFootprint(2, 5.001, 6.999, -0.999, 0.999);
        rig.controller.recalculate(2, 1);
        rig.finish();
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        int found = rig.controller.foundTicks();
        assertEquals(5 + found, rig.inputs.size());
        assertEquals(0, rig.rangeCount(2));
        assertEquals(2, rig.rangeCount(2 + found));
        Vec3dCore at = rig.positionAtStartOf(2 + found);
        assertTrue(at.x >= 5.001 && at.x <= 6.999);
    }

    @Test
    public void recalculateReplacesRowsThatMissTheEndByARouteOfAnyLength() {
        Rig rig = new Rig(5);
        rig.state.setFootprint(3, 5.001, 6.999, -0.999, 0.999);
        rig.controller.recalculate(2, 2);
        rig.finish();
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        int found = rig.controller.foundTicks();
        assertTrue(found > 1);
        assertEquals(4 + found, rig.inputs.size());
        assertEquals(2, rig.rangeCount(2 + found));
    }

    @Test
    public void recalculateKeepsTheSolverStartAndTheEffectsOfTheOldRows() {
        Rig rig = routeWithIdleRows(6);
        int landing = rig.inputs.size() - 1;
        for (int i = 2; i < landing; i++) rig.inputs.get(i).setHotbarSlot(4);
        rig.state.setStartTick(2);
        rig.controller.recalculate(2, landing - 1);
        rig.finish();
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        assertEquals(2, rig.state.getStartTick());
        int found = rig.controller.foundTicks();
        for (int i = 2; i < 2 + found; i++) assertEquals("tick " + i, 4, rig.inputs.get(i).getHotbarSlot());
        assertEquals(2 + found + 1, rig.inputs.size());
    }

    @Test
    public void recalculateKeepsWhatChangesOnTheStartRowDuringTheRun() {
        Rig rig = routeWithIdleRows(6);
        int landing = rig.inputs.size() - 1;
        rig.controller.recalculate(2, landing - 1);
        rig.state.tickConstraints(2).getConstraints().add(Constraint.range(Constraint.Field.Z, 0.0, 1.0, true, true));
        rig.finish();
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        assertEquals(1, rig.rangeCount(2));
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
    public void recalculateOnTheEndRowLeavesNoIdleRowBehindTheLastRoute() {
        Rig rig = new Rig(1, new World().add(Cell.SOLID, -10, -1, -10, 20, 0, 10));
        rig.controller.addEnd();
        rig.state.setFootprint(rig.controller.endIndex(), 2.0, 3.0, -0.5, 0.5);
        rig.controller.recalculate(1, 0);
        rig.finish();
        assertEquals(RouteSearchController.Phase.FOUND, rig.controller.phase());
        int size = rig.inputs.size();
        int end = rig.controller.addEnd();
        rig.state.setFootprint(end, 6.0, 7.0, -0.5, 0.5);
        rig.controller.recalculate(end, end - 1);
        rig.finish();
        assertEquals(RouteSearchController.Phase.FOUND, rig.controller.phase());
        assertEquals(size + rig.controller.foundTicks(), rig.inputs.size());
        assertEquals(size - 1, rig.controller.insertedAt());
        assertEquals(2, rig.rangeCount(size - 1));
    }

    @Test
    public void recalculateNamesWhatIsMissing() {
        Rig rig = new Rig(5);
        rig.controller.recalculate(2, 1);
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("End needs X or Z constraints, or rows before it that land there", rig.controller.failure());
        rig.controller.recalculate(2, 4);
        assertEquals("End has to be a tick after Start", rig.controller.failure());
        rig.inputs.get(3).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
        rig.controller.recalculate(2, 3);
        assertEquals("Tick 4 has a click in it. Set Start after it or End before it", rig.controller.failure());
        assertEquals(5, rig.inputs.size());
        assertEquals(5, rig.controller.addEnd());
        assertEquals(RouteSearchController.Phase.IDLE, rig.controller.phase());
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

    @Test
    public void aDeadStartRetriesFromAnEarlierGroundedRowAndReplacesTheRowsAfterIt() {
        Rig rig = new Rig(0, new World().add(Cell.SOLID, -10, -1, -10, 3, 0, 10));
        for (int i = 0; i < 25; i++) {
            InputRow r = new InputRow();
            r.setKeyActive(InputRow.Key.W, true);
            rig.inputs.getRows().add(r);
        }
        rig.controller.setRetryNanos(1_000_000_000L, 4_000_000_000L);
        rig.controller.addEnd();
        int end = rig.controller.endIndex();
        assertTrue(rig.positionAtStartOf(end).y < -0.5);
        rig.state.setFootprint(end, 1.0, 2.0, -0.5, 0.5);
        rig.controller.search();
        assertTrue(rig.controller.startsInAir());
        rig.finish();
        assertEquals(RouteSearchController.Phase.FOUND, rig.controller.phase());
        int retry = rig.controller.retryTick();
        int replaced = rig.controller.replacedRows();
        assertTrue(retry > 0 && retry <= end);
        assertEquals(end - (retry - 1), replaced);
        assertEquals(25 - replaced + rig.controller.foundTicks() + 1, rig.inputs.size());
        for (int i = 0; i < retry - 1; i++) assertTrue(rig.inputs.get(i).isKeyActive(InputRow.Key.W));
        int landing = rig.inputs.size() - 1;
        assertEquals(2, rig.rangeCount(landing));
        Vec3dCore p = rig.positionAtStartOf(landing);
        assertEquals(0.0, p.y, 1e-9);
        assertTrue(p.x >= 1.0 && p.x <= 2.0);
        assertEquals(retry - 1, rig.lastDirty);
    }

    @Test
    public void onlyARouteThatIsBetterToWatchReplacesTheLiveOne() {
        RouteSearchController.Calmed live = calmed(4.5);
        assertTrue(calmed(1.5).calmerThan(live));
        assertFalse(live.calmerThan(calmed(1.5)));
        assertFalse(live.calmerThan(live));
        assertTrue(live.calmerThan(null));
    }

    @Test
    public void theRivalPoolKeepsOnlyRoutesOfTheShortestLength() throws Exception {
        RouteSearchController controller = new Rig(1).controller;
        List<InputRow> three = Arrays.asList(new InputRow(), new InputRow(), new InputRow());
        controller.offerRival(three, "a");
        controller.offerRival(three, "a");
        assertEquals(1, controller.rivalCount());
        controller.offerRival(Arrays.asList(new InputRow(), new InputRow(), new InputRow()), "b");
        assertEquals(2, controller.rivalCount());
        controller.offerRival(Arrays.asList(new InputRow(), new InputRow()), "c");
        assertEquals(1, controller.rivalCount());
        controller.offerRival(three, "a");
        assertEquals(1, controller.rivalCount());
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

    @Test
    public void theCalmerPathCanBeShownAndTakenBack() {
        Rig rig = new Rig(2);
        rig.controller.addEnd();
        rig.state.setFootprint(rig.controller.endIndex(), 5.001, 6.999, -0.999, 0.999);
        int first = rig.controller.endIndex();
        rig.controller.search();
        rig.finish();
        int ticks = rig.controller.foundTicks();
        int rows = rig.inputs.size();
        String before = described(rig);
        offerATickMore(rig, first);
        RouteSearchController.PathChoice choice = rig.controller.pathChoice();
        assertEquals(0, choice.shown());
        assertEquals(ticks, choice.ticks(0));
        assertEquals(ticks + 1, choice.ticks(1));
        assertEquals(25.0, choice.largest(1), 0.0);

        rig.controller.showPath(1);
        assertEquals(1, rig.controller.pathChoice().shown());
        assertEquals(ticks + 1, rig.controller.foundTicks());
        assertEquals(rows + 1, rig.inputs.size());
        assertEquals(2, rig.rangeCount(first + ticks + 1));
        assertEquals(0, rig.rangeCount(first + ticks));
        Vec3dCore at = rig.positionAtStartOf(first + ticks + 1);
        assertTrue(at.x >= 5.001 && at.x <= 6.999);

        rig.controller.showPath(0);
        assertEquals(0, rig.controller.pathChoice().shown());
        assertEquals(before, described(rig));
        assertEquals(2, rig.rangeCount(first + ticks));

        rig.inputs.get(0).setYaw(5f);
        assertNull(rig.controller.pathChoice());
        rig.controller.showPath(1);
        assertEquals(rows, rig.inputs.size());
    }

    @Test
    public void theRowsBehindKeepTheirFacingWhenTheCalmerPathIsShown() {
        Rig rig = routeWithIdleRows(6);
        int landing = rig.inputs.size() - 1;
        for (int i = 0; i < 3; i++) rig.inputs.getRows().add(new InputRow());
        rig.state.onRowsInserted(landing + 1, 3, rig.inputs.size());
        rig.inputs.get(landing + 1).setYaw(12f);
        rig.checkpointAt(landing + 2);
        float facing = rig.sim.getCurrentYaw();
        rig.controller.recalculate(2, landing - 1);
        rig.finish();
        int ticks = rig.controller.foundTicks();
        int rows = rig.inputs.size();
        offerATickMore(rig, 2);
        for (int path = 1; path >= 0; path--) {
            rig.controller.showPath(path);
            assertEquals(path, rig.controller.pathChoice().shown());
            assertEquals(rows + path, rig.inputs.size());
            assertEquals(2, rig.rangeCount(2 + ticks + path));
            rig.checkpointAt(2 + ticks + path + 2);
            assertEquals(0.0, Math.IEEEremainder(facing - rig.sim.getCurrentYaw(), 360.0), 1.0e-3);
        }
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
    public void aTickThatPressesAButtonNamesTheButtonsRow() {
        Rig rig = new Rig(6);
        rig.inputs.get(3).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
        BlockOverride hatch = new BlockOverride(5, 24, 9, 9, 9, "minecraft:iron_trapdoor[open=true]", "minecraft:iron_trapdoor[open=false]");
        rig.inputs.getBlockOverrides().add(hatch);
        assertTrue(rig.controller.pressesIn(1, 4));
        assertFalse(rig.controller.pressesIn(4, 5));
        rig.controller.recalculate(1, 4);
        assertEquals("Tick 4 presses a button. Set Buttons to Press, or leave that tick out", rig.controller.failure());
        rig.inputs.getBlockOverrides().replaceAll(Collections.singletonList(hatch.withTicks(4, BlockOverride.NO_END)));
        assertFalse(rig.controller.pressesIn(1, 4));
        rig.inputs.getBlockOverrides().replaceAll(Collections.singletonList(hatch.withTicks(7, 26)));
        assertFalse(rig.controller.pressesIn(1, 4));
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
    public void shortenRefusesASelectionThatClicks() {
        Rig rig = new Rig(6);
        rig.inputs.get(3).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
        assertTrue(rig.controller.canShorten());
        rig.controller.shorten(1, 4);
        assertEquals(RouteSearchController.Mode.SHORTEN, rig.controller.mode());
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("Tick 4 has a click in it. Set Start after it or End before it", rig.controller.failure());
        assertEquals(6, rig.inputs.size());
    }

    @Test
    public void shortenNeedsAGroundedEndOrConstraintsOnTheNextRow() {
        Rig rig = new Rig(8);
        rig.inputs.get(2).setKeyActive(InputRow.Key.JUMP, true);
        rig.controller.shorten(1, 3);
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("Your path is in the air at End. Pick a tick on the ground or put X or Z constraints on it",
                rig.controller.failure());
        rig.controller.clearStatus();
        assertEquals(RouteSearchController.Phase.IDLE, rig.controller.phase());
        assertEquals(RouteSearchController.Mode.ROUTE, rig.controller.mode());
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

    private static final class Rig {
        final MediumWorldFakeSimulator sim;
        final FakeMinecraftAccess mc = new FakeMinecraftAccess();
        final InputData inputs = new InputData();
        final AngleSolverState state = new AngleSolverState();
        final RouteSearchController controller;
        int lastDirty = -1;

        Rig(int rows) {
            this(rows, new World()
                    .add(Cell.SOLID, -10, -1, -10, 30, 0, 10)
                    .add(Cell.SOLID, 5, 0, -1, 7, 1, 1));
        }

        Rig(int rows, World world) {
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

    @Test
    public void theWaitForAShorterRouteGrowsWithTheTimeTheLastGainTook() {
        assertEquals(2.5, RouteSearchController.earlyQuiet(0.5) / 1.0e9, 1.0e-6);
        assertEquals(5.0, RouteSearchController.earlyQuiet(2.0) / 1.0e9, 1.0e-6);
        assertEquals(6.5, RouteSearchController.earlyQuiet(6.5) / 1.0e9, 1.0e-6);
        assertEquals(8.0, RouteSearchController.earlyQuiet(20.0) / 1.0e9, 1.0e-6);
    }
}

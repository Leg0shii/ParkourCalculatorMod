package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WaveRouteTest {

    private static final long BUDGET = 20_000_000_000L;
    private static final int LAYER_CAP = 4000;
    private static final int GUIDED_CAP = 16000;

    @Test
    public void findsTheStepAndTheRowsReplayOntoIt() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        WaveRoute route = route(world, start, goal);
        List<InputRow> rows = route.run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(rows);
        assertFalse(rows.isEmpty());
        assertTrue(reaches(world, start, goal, rows));
        assertTrue(jumps(rows));
    }

    @Test
    public void aBoundAtTheFoundLengthFindsNothingLonger() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> first = route(world, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(first);
        List<InputRow> again = route(world, start, goal).run(first.size() + 1, 2, BUDGET);
        assertNotNull(again);
        assertEquals(first.size(), again.size());
        List<InputRow> shorter = route(world, start, goal).run(first.size(), 2, BUDGET);
        assertTrue(shorter == null || shorter.size() < first.size());
        if (shorter != null) {
            assertTrue(reaches(world, start, goal, shorter));
        }
    }

    @Test
    public void aCancelledRouteReturnsNothing() throws Exception {
        FastWorld world = step();
        WaveRoute route = route(world, start(world, 0f), onStep());
        route.cancel();
        assertNull(route.run(WaveRoute.NO_BOUND, 2, BUDGET));
    }

    @Test
    public void absoluteFacingsBecomeRowsThatLandFromAnyStartFacing() throws Exception {
        FastWorld world = step();
        Checkpoint facingAhead = start(world, 0f);
        ConstraintGoal goal = onStep();
        WaveRoute found = route(world, facingAhead, goal);
        assertNotNull(found.run(WaveRoute.NO_BOUND, 2, BUDGET));
        int ticks = found.last().ticks;
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        System.arraycopy(found.last().keys, 0, keys, 0, ticks);
        System.arraycopy(found.last().yaws, 0, yaws, 0, ticks);
        Checkpoint facingAway = start(world, 537.25f);
        List<InputRow> rows = route(world, facingAway, goal).rows(keys, yaws);
        assertNotNull(rows);
        assertEquals(ticks, rows.size());
        assertTrue(reaches(world, facingAway, goal, rows));
        for (int i = 0; i < ticks; i++) {
            assertEquals((keys[i] & FastMovement.JUMP) != 0, rows.get(i).isKeyActive(InputRow.Key.JUMP));
            assertEquals((keys[i] & FastMovement.SPRINT) != 0, rows.get(i).isKeyActive(InputRow.Key.SPRINT));
        }
    }

    @Test
    public void insertedRowsTurnRelativelyTheShortWayAndStillLandOnATightGoal() throws Exception {
        FastWorld world = step();
        WaveRoute found = route(world, start(world, 0f), onStep());
        assertNotNull(found.run(WaveRoute.NO_BOUND, 2, BUDGET));
        int[] keys = Arrays.copyOf(found.last().keys, found.last().ticks);
        for (float startYaw : new float[]{0f, -43.013306f, 176.5f, -179.9f, 359.99f, -537.25f, 1043.7f}) {
            Checkpoint start = start(world, startYaw);
            for (int turns = -2; turns <= 2; turns++) {
                float[] yaws = Arrays.copyOf(found.last().yaws, keys.length);
                for (int i = 0; i < yaws.length; i++) {
                    yaws[i] += 360f * (i % 2 == 0 ? turns : -turns);
                }
                double landed = landedX(world, start, keys, yaws);
                ConstraintGoal tight = onStepFrom(landed - 1.0e-4);
                List<InputRow> rows = route(world, start, tight).rows(keys, yaws);
                assertNotNull("start " + startYaw + " turns " + turns, rows);
                assertEquals(keys.length, rows.size());
                assertTrue(reaches(world, start, tight, rows));
                assertTurnsStayRelative(rows);
            }
        }
    }

    @Test
    public void rowsWithLockedFacingsBecomeRelativeRowsThatLand() throws Exception {
        FastWorld world = step();
        WaveRoute found = route(world, start(world, 0f), onStep());
        assertNotNull(found.run(WaveRoute.NO_BOUND, 2, BUDGET));
        Checkpoint start = start(world, 183f);
        int[] keys = Arrays.copyOf(found.last().keys, found.last().ticks);
        float[] yaws = Arrays.copyOf(found.last().yaws, keys.length);
        List<InputRow> locked = locked(keys, yaws);
        assertTrue(reaches(world, start, onStep(), locked));
        WaveRoute route = route(world, start, onStep());
        int[] playedKeys = new int[keys.length];
        float[] playedYaws = new float[keys.length];
        route.played(locked, playedKeys, playedYaws);
        List<InputRow> relative = route.rows(playedKeys, playedYaws);
        assertNotNull(relative);
        assertTrue(reaches(world, start, onStep(), relative));
        assertTurnsStayRelative(relative);
    }

    @Test
    public void theSpliceSearchCutsTheWaitOutOfASlowRoute() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> first = route(world, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(first);
        List<InputRow> slow = new ArrayList<InputRow>();
        for (int i = 0; i < 5; i++) {
            slow.add(new InputRow());
        }
        slow.addAll(first);
        assertTrue(reaches(world, start, goal, slow));
        WaveRoute route = new WaveRoute(world, start, goal, null, null);
        List<InputRow> spliced = route.splice(slow, 2, BUDGET);
        assertNotNull(route.spliceNote, spliced);
        assertTrue(route.spliceNote, spliced.size() <= first.size());
        assertTrue(reaches(world, start, goal, spliced));
        assertTrue(route.lands(spliced));
    }

    @Test
    public void retimeDropsTheWaitAndTheImprovePipelineIsNotLonger() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> first = route(world, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(first);
        List<InputRow> slow = new ArrayList<InputRow>();
        for (int i = 0; i < 5; i++) {
            slow.add(new InputRow());
        }
        slow.addAll(first);
        WaveRoute route = new WaveRoute(world, start, goal, null, null);
        List<InputRow> timed = route.retime(slow, BUDGET);
        assertNotNull(route.retimeNote, timed);
        assertTrue(route.retimeNote, timed.size() < slow.size());
        assertTrue(route.lands(timed));
        List<InputRow> improved = route.improve(slow, 2, BUDGET);
        assertNotNull(route.improveNote, improved);
        assertTrue(route.improveNote, improved.size() <= timed.size());
        assertTrue(reaches(world, start, goal, improved));
        assertTrue(route.lands(improved));
    }

    @Test
    public void theGuidedSearchCutsTheWaitOutOfASlowRoute() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> first = route(world, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(first);
        List<InputRow> slow = new ArrayList<InputRow>();
        for (int i = 0; i < 5; i++) {
            slow.add(new InputRow());
        }
        slow.addAll(first);
        assertTrue(reaches(world, start, goal, slow));
        List<InputRow> guided = new WaveRoute(world, start, goal, null, null).tune(c -> c.layerCap = GUIDED_CAP).guided(slow, 2, BUDGET);
        assertNotNull(guided);
        assertTrue(guided.size() < slow.size());
        assertTrue(reaches(world, start, goal, guided));
    }

    @Test
    public void aRouteThatStandsStillFirstIsCutBackToTheDirectLine() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> first = route(world, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(first);
        List<InputRow> looped = new ArrayList<InputRow>();
        for (int i = 0; i < 8; i++) {
            looped.add(new InputRow());
        }
        looped.addAll(first);
        WaveRoute route = new WaveRoute(world, start, goal, null, null);
        List<InputRow> cut = route.unloop(looped, 2, BUDGET);
        assertNotNull(cut);
        assertTrue(cut.size() <= first.size() + 3);
        assertTrue(reaches(world, start, goal, cut));
        assertTrue(route.loopNote.startsWith("cut " + looped.size() + " to "));
        assertNull(route.unloop(first.subList(0, 3), 2, BUDGET));
    }

    @Test
    public void aRouteWithOneWastedTickLosesIt() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> first = route(world, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(first);
        List<InputRow> slow = new ArrayList<InputRow>();
        slow.add(new InputRow());
        slow.addAll(first);
        WaveRoute route = new WaveRoute(world, start, goal, null, null);
        List<InputRow> cut = route.trim(slow, 2, BUDGET);
        assertNotNull(cut);
        assertTrue(cut.size() < slow.size());
        assertTrue(reaches(world, start, goal, cut));
        assertTrue(route.trimNote.startsWith("trim " + slow.size() + " to "));
    }

    @Test
    public void aRouteThatLandsBesideTheGoalIsRepairedOntoIt() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> first = route(world, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(first);
        List<InputRow> turned = new ArrayList<InputRow>();
        for (int i = 0; i < first.size(); i++) {
            InputRow source = first.get(i);
            InputRow row = new InputRow();
            for (InputRow.Key key : InputRow.Key.ALL) {
                row.setKeyActive(key, source.isKeyActive(key));
            }
            float yaw = source.getYaw() == null ? 0f : source.getYaw();
            boolean shift = source.isYawLocked() || i == 0;
            row.setYaw(shift ? Float.valueOf(yaw + 25f) : source.getYaw());
            row.setYawLocked(source.isYawLocked());
            turned.add(row);
        }
        assertFalse(reaches(world, start, goal, turned));
        WaveRoute route = new WaveRoute(world, start, goal, null, null);
        List<InputRow> fixed = route.repair(turned, BUDGET);
        assertNotNull(fixed);
        assertTrue(reaches(world, start, goal, fixed));
        assertTrue(fixed.size() <= first.size() + 12);
    }

    @Test
    public void aNearMissOfTheFirstSearchIsLandedInTheBackground() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> first = route(world, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(first);
        List<InputRow> turned = new ArrayList<InputRow>();
        for (int i = 0; i < first.size(); i++) {
            InputRow source = first.get(i);
            InputRow row = new InputRow();
            for (InputRow.Key key : InputRow.Key.ALL) {
                row.setKeyActive(key, source.isKeyActive(key));
            }
            float yaw = source.getYaw() == null ? 0f : source.getYaw();
            boolean shift = source.isYawLocked() || i == 0;
            row.setYaw(shift ? Float.valueOf(yaw + 25f) : source.getYaw());
            row.setYawLocked(source.isYawLocked());
            turned.add(row);
        }
        assertFalse(reaches(world, start, goal, turned));
        RouteLander lander = new RouteLander(new WaveRoute(world, start, goal, null, null), 2);
        List<RouteSearch.NearMiss> misses = new ArrayList<RouteSearch.NearMiss>();
        misses.add(new RouteSearch.NearMiss(turned.size(), 0.2, turned));
        lander.offer(misses);
        lander.offer(misses);
        long end = System.nanoTime() + BUDGET;
        while (lander.best() == null && System.nanoTime() < end) {
            Thread.sleep(10L);
        }
        lander.close();
        assertNotNull(lander.best());
        assertTrue(reaches(world, start, goal, lander.best()));
        assertEquals(1, lander.tries());
        assertTrue(lander.note().startsWith("landed a near miss of " + turned.size() + " ticks"));
    }

    @Test
    public void calmDropsSpaceHeldInTheAirAndKeepsTheLength() throws Exception {
        FastWorld world = step();
        Checkpoint start = start(world, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> first = route(world, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(first);
        int takeoff = 0;
        while (!first.get(takeoff).isKeyActive(InputRow.Key.JUMP)) {
            takeoff++;
        }
        List<InputRow> held = new ArrayList<InputRow>();
        for (int i = 0; i < first.size(); i++) {
            InputRow row = first.get(i).copy();
            if (i > takeoff && i <= takeoff + 4) {
                row.setKeyActive(InputRow.Key.JUMP, true);
            }
            held.add(row);
        }
        assertTrue(reaches(world, start, goal, held));
        List<InputRow> calm = new WaveRoute(world, start, goal, null, null).calm(held);
        assertNotNull(calm);
        List<InputRow> quick = new WaveRoute(world, start, goal, null, null).calm(held, true);
        assertNotNull(quick);
        assertEquals(held.size(), quick.size());
        assertTrue(reaches(world, start, goal, quick));
        assertEquals(held.size(), calm.size());
        assertTrue(reaches(world, start, goal, calm));
        assertTrue(calm.get(takeoff).isKeyActive(InputRow.Key.JUMP));
        for (int i = takeoff + 1; i <= takeoff + 4; i++) {
            assertFalse(calm.get(i).isKeyActive(InputRow.Key.JUMP));
        }
        WaveRoute fallbacks = new WaveRoute(world, start, goal, null, null);
        fallbacks.calm(held);
        assertFalse(fallbacks.calmChoices.isEmpty());
        for (List<InputRow> choice : fallbacks.calmChoices) {
            assertEquals(held.size(), choice.size());
            assertTrue(reaches(world, start, goal, choice));
            for (int i = takeoff + 1; i <= takeoff + 4; i++) {
                assertFalse(choice.get(i).isKeyActive(InputRow.Key.JUMP));
            }
        }
        List<InputRow> tidy = new WaveRoute(world, start, goal, null, null).tidy(held);
        assertNotNull(tidy);
        assertEquals(held.size(), tidy.size());
        assertTrue(reaches(world, start, goal, tidy));
        assertTrue(tidy.get(takeoff).isKeyActive(InputRow.Key.JUMP));
        for (int i = takeoff + 1; i <= takeoff + 4; i++) {
            assertFalse(tidy.get(i).isKeyActive(InputRow.Key.JUMP));
        }
    }

    @Test
    public void aWallThatOpensLaterIsWaitedForAndThenPassed() throws Exception {
        FastWorld open = step();
        FastWorld shut = step();
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int z = -8; z <= 8; z++) {
            for (int y = 1; y <= 5; y++) {
                shut.set(2, y, z, stone);
            }
        }
        int opensAt = 14;
        FastWorld[] worlds = new FastWorld[opensAt + 1];
        for (int i = 0; i < opensAt; i++) {
            worlds[i] = shut;
        }
        worlds[opensAt] = open;
        Checkpoint start = start(open, 0f);
        ConstraintGoal goal = onStep();
        List<InputRow> free = route(open, start, goal).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(free);
        List<InputRow> timed = route(shut, start, goal).timeline(worlds).run(WaveRoute.NO_BOUND, 2, BUDGET);
        assertNotNull(timed);
        assertTrue(timed.size() > free.size());
        assertTrue(reaches(worlds, start, goal, timed));
        assertFalse(reaches(shut, start, goal, timed));
        List<InputRow> slow = new ArrayList<InputRow>();
        for (int i = 0; i < 4; i++) {
            slow.add(new InputRow());
        }
        slow.addAll(timed);
        assertTrue(reaches(worlds, start, goal, slow));
        List<InputRow> guided = new WaveRoute(shut, start, goal, null, null).timeline(worlds)
                .tune(c -> c.layerCap = GUIDED_CAP).guided(slow, 2, BUDGET);
        assertNotNull(guided);
        assertTrue(guided.size() < slow.size());
        assertTrue(reaches(worlds, start, goal, guided));
    }

    private static boolean reaches(FastWorld[] worlds, Checkpoint start, ConstraintGoal goal, List<InputRow> rows) {
        Movement189 movement = new Movement189(worlds[0]);
        FastSimulator sim = new FastSimulator(movement);
        sim.restoreCheckpoint(start);
        for (int i = 0; i < rows.size(); i++) {
            sim.applyInput(rows.get(i));
            movement.world(worlds[Math.min(i, worlds.length - 1)]);
            sim.tick();
        }
        return goal.reached(RouteProbe.read(sim));
    }

    private static void assertTurnsStayRelative(List<InputRow> rows) {
        for (InputRow row : rows) {
            assertFalse(row.isYawLocked());
            assertTrue("turn " + row.getYaw(), row.getYaw() == null || Math.abs(row.getYaw()) <= 180.02f);
        }
    }

    private static List<InputRow> locked(int[] keys, float[] yaws) {
        List<InputRow> rows = new ArrayList<InputRow>();
        for (int i = 0; i < keys.length; i++) {
            InputRow row = new InputRow();
            row.setKeyActive(InputRow.Key.W, (keys[i] & FastMovement.W) != 0);
            row.setKeyActive(InputRow.Key.S, (keys[i] & FastMovement.S) != 0);
            row.setKeyActive(InputRow.Key.A, (keys[i] & FastMovement.A) != 0);
            row.setKeyActive(InputRow.Key.D, (keys[i] & FastMovement.D) != 0);
            row.setKeyActive(InputRow.Key.JUMP, (keys[i] & FastMovement.JUMP) != 0);
            row.setKeyActive(InputRow.Key.SPRINT, (keys[i] & FastMovement.SPRINT) != 0);
            row.setYaw(yaws[i]);
            row.setYawLocked(true);
            rows.add(row);
        }
        return rows;
    }

    private static double landedX(FastWorld world, Checkpoint start, int[] keys, float[] yaws) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.restoreCheckpoint(start);
        for (InputRow row : locked(keys, yaws)) {
            sim.applyInput(row);
            sim.tick();
        }
        return sim.player().posX;
    }

    private static ConstraintGoal onStepFrom(double x) {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, x, 5, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, 0, 1, false, false));
        return new ConstraintGoal(rows, 2.0);
    }

    private static WaveRoute route(FastWorld world, Checkpoint start, ConstraintGoal goal) {
        return new WaveRoute(world, start, goal, null, null).tune(c -> c.layerCap = LAYER_CAP);
    }

    private static boolean reaches(FastWorld world, Checkpoint start, ConstraintGoal goal, List<InputRow> rows) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.restoreCheckpoint(start);
        for (InputRow row : rows) {
            sim.applyInput(row);
            sim.tick();
        }
        return goal.reached(RouteProbe.read(sim));
    }

    private static boolean jumps(List<InputRow> rows) {
        for (InputRow row : rows) {
            if (row.isKeyActive(InputRow.Key.JUMP)) {
                return true;
            }
        }
        return false;
    }

    private static ConstraintGoal onStep() {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 4, 5, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, 0, 1, false, false));
        return new ConstraintGoal(rows, 2.0);
    }

    private static Checkpoint start(FastWorld world, float yaw) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(yaw);
        sim.resetToStart();
        return sim.saveCheckpoint();
    }

    private static FastWorld step() {
        FastWorld world = new FastWorld(-8, 0, -8, 12, 6, 8);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = -8; x <= 12; x++) {
            for (int z = -8; z <= 8; z++) {
                world.set(x, 0, z, stone);
            }
        }
        for (int z = -2; z <= 2; z++) {
            world.set(4, 1, z, stone);
        }
        return world;
    }
}

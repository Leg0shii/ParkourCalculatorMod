package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.RouteSearchController.Phase;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class RouteSearchTest {

    private static final double[] PLATFORM = {5.001, 6.999, -0.999, 0.999, 1.0};
    private static final double[] OUT_OF_REACH = {29.0, 30.0, 0.0, 1.0, 9.0};

    @Test
    public void aRouteGoesAboveTheEndRowAndTheGoalStaysOnTheLandingRow() {
        Rig rig = new Rig(2);
        int end = rig.goal(PLATFORM);
        rig.press();
        rig.finish();
        assertEquals(rig.search.failure(), Phase.FOUND, rig.search.phase());
        int landing = rig.inputs.size() - 1;
        assertEquals(landing - end, rig.search.foundTicks());
        assertTrue(rig.search.isEnd(landing));
        assertEquals(3, rig.state.tickConstraints(landing).getConstraints().size());
        assertEquals(end, rig.lastDirty);
        rig.standsOn(landing, PLATFORM);
        assertEquals("only the thread of the game uses its simulator", Collections.emptySet(), rig.foreign);
    }

    @Test
    public void theSamePressAgainShowsTheKnownRouteAtOnce() {
        Rig rig = new Rig(2);
        int end = rig.goal(PLATFORM);
        rig.press();
        rig.finish();
        List<InputRow> found = RouteRows.copies(rig.inputs.getRows());
        rig.inputs.getRows().subList(end, rig.inputs.size() - 1).clear();
        rig.state.onRowsRemoved(rows(end, found.size() - 1 - end));
        rig.press();
        long pressed = System.nanoTime();
        rig.finish();
        assertTrue(System.nanoTime() - pressed < 500_000_000L);
        assertEquals(found.size(), rig.inputs.size());
        for (int i = 0; i < found.size(); i++) assertTrue("row " + i, RouteRows.same(found.get(i), rig.inputs.get(i)));
        assertEquals(Phase.FOUND, rig.search.phase());
    }

    @Test
    public void aSharpTurnBetweenTwoGoalsIsSmoothedOnBothSides() {
        double[] corner = {8.7, 10.3, -4.3, -2.7, 0.0};
        double[] beside = {8.7, 10.3, 5.7, 7.3, 0.0};
        Rig rig = new Rig(1);
        int end = rig.goal(corner);
        rig.press();
        rig.finish();
        int middle = end + rig.search.foundTicks();
        assertEquals(0, rig.search.shown().lead);
        List<InputRow> before = RouteRows.copies(rig.inputs.getRows().subList(0, middle));
        int next = rig.goal(beside);
        rig.search.searchSpan(middle, next - 1);
        rig.finish();
        int lead = rig.search.shown().lead;
        for (int i = middle; lead == 0 && i < middle + 3; i++) assertEquals("turn of row " + i, 0.0, rig.turn(i), 30.0);
        assertEquals(middle, rig.search.insertedAt());
        assertEquals(middle - lead, rig.lastDirty);
        rig.standsOn(middle, corner);
        rig.standsOn(middle + rig.search.foundTicks(), beside);
        for (int i = 0; i < middle - lead; i++) assertTrue("row " + i, RouteRows.same(before.get(i), rig.inputs.get(i)));
    }

    @Test
    public void aReplayDuringTheSearchKeepsItsRows() {
        Rig rig = new Rig(1);
        boolean[] replays = {true};
        rig.search.setWaits(() -> replays[0]);
        rig.goal(PLATFORM);
        List<InputRow> before = RouteRows.copies(rig.inputs.getRows());
        rig.press();
        long until = System.currentTimeMillis() + 60_000L;
        double seconds = -1.0;
        while (seconds != rig.search.elapsedSeconds() && System.currentTimeMillis() < until) {
            seconds = rig.search.elapsedSeconds();
            LockSupport.parkNanos(20_000_000L);
            rig.search.poll();
        }
        assertTrue(rig.search.isRunning());
        assertEquals(0, rig.search.foundTicks());
        assertEquals(before.size(), rig.inputs.size());
        for (int i = 0; i < before.size(); i++) assertTrue("row " + i, RouteRows.same(before.get(i), rig.inputs.get(i)));
        replays[0] = false;
        rig.finish();
        assertEquals(Phase.FOUND, rig.search.phase());
        assertEquals("the clock stands still once the search is over", seconds, rig.search.elapsedSeconds(), 0.0);
    }

    private static List<Integer> rows(int from, int count) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = from + count - 1; i >= from; i--) out.add(i);
        return out;
    }

    @Test
    public void improveTakesTicksOutAndTheRowsBehindRunAsBefore() {
        Rig rig = new Rig(2);
        int end = rig.goal(PLATFORM);
        rig.press();
        rig.finish();
        int ticks = rig.search.foundTicks();
        for (int i = 0; i < 6; i++) rig.inputs.getRows().add(end, new InputRow());
        for (int i = 0; i < 12; i++) rig.inputs.getRows().add(new InputRow());
        rig.state.onRowsInserted(end, 6, rig.inputs.size());
        int size = rig.inputs.size();
        rig.search.shortenSpan(end, end + 5 + ticks);
        rig.finish();
        assertEquals(rig.search.failure(), Phase.FOUND, rig.search.phase());
        assertTrue(rig.search.foundTicks() <= ticks);
        assertEquals(size - 6 - ticks + rig.search.foundTicks(), rig.inputs.size());
        rig.standsOn(end + rig.search.foundTicks(), PLATFORM);
        rig.standsOn(rig.inputs.size(), PLATFORM);
    }

    @Test
    public void anyChangeOfTheTasStopsTheSearch() {
        List<Runnable> changes = new ArrayList<Runnable>();
        Rig[] now = {null};
        changes.add(() -> now[0].inputs.getRows().add(0, new InputRow()));
        changes.add(() -> now[0].sim.setStartPosition(new Vec3dCore(-0.8, 0.0, -0.8)));
        changes.add(() -> now[0].state.setFootprint(now[0].inputs.size() - 1, 8.0, 9.0, -1.0, 1.0, 1.0));
        changes.add(() -> now[0].inputs.getBlockOverrides().add(new BlockOverride(1, BlockOverride.NO_END, 6, 1, 0, "minecraft:stone", "minecraft:air")));
        for (Runnable change : changes) {
            Rig rig = now[0] = new Rig(3);
            rig.goal(OUT_OF_REACH);
            rig.press();
            rig.search.poll();
            assertTrue(rig.search.isRunning());
            change.run();
            rig.finish();
            assertEquals(Phase.FAILED, rig.search.phase());
            assertEquals("Stopped: the TAS changed", rig.search.failure());
        }
    }

    @Test
    public void rowsTakenBackDuringTheSearchLeaveNoResult() {
        Rig rig = new Rig(1);
        rig.goal(PLATFORM);
        int before = rig.inputs.size();
        rig.press();
        rig.untilARoute();
        while (rig.inputs.size() > before) rig.inputs.getRows().remove(1);
        rig.finish();
        assertEquals(Phase.IDLE, rig.search.phase());
    }

    @Test
    public void onlyAStartAboveTheGroundIsReportedAsInTheAir() {
        for (double height : new double[]{0.0, 3.0}) {
            Rig rig = new Rig(1);
            rig.sim.setStartPosition(new Vec3dCore(0.5, height, 0.5));
            rig.goal(OUT_OF_REACH);
            rig.press();
            assertEquals(height > 0.0, rig.search.ask().startsInAir);
            assertEquals(1, rig.search.ask().first);
            rig.search.cancel();
            rig.finish();
            assertEquals("Stopped", rig.search.failure());
        }
    }

    @Test
    public void aGoalFarOutsideTheWorldIsRefusedAtOnce() {
        Rig rig = new Rig(3);
        rig.goal(1.0e6, 1.0e6 + 1.0, 0.0, 1.0, 1.0);
        rig.press();
        assertEquals(Phase.FAILED, rig.search.phase());
        assertEquals("The goal is too far away for one search", rig.search.failure());
    }

    @Test
    public void stopKeepsTheBestRouteAndASecondPressMeanwhileChangesNothing() {
        Rig rig = new Rig(1);
        int end = rig.goal(PLATFORM);
        rig.press();
        rig.untilARoute();
        int ticks = rig.search.foundTicks();
        rig.search.searchSpan(0, 0);
        assertEquals("the first search goes on", end, rig.search.ask().first);
        rig.search.cancel();
        long stopped = System.nanoTime();
        rig.finish();
        assertTrue(System.nanoTime() - stopped < 3_000_000_000L);
        assertEquals(Phase.FOUND, rig.search.phase());
        assertTrue(rig.search.foundTicks() <= ticks);
        rig.standsOn(rig.inputs.size() - 1, PLATFORM);
    }

    @Test
    public void anotherWorldEndsTheSearchAndTheNextPressWorks() throws InterruptedException {
        for (boolean route : new boolean[]{false, true}) {
            Rig rig = new Rig(1);
            rig.goal(route ? PLATFORM : OUT_OF_REACH);
            rig.press();
            if (route) rig.untilARoute();
            rig.search.onWorldChange();
            assertEquals(Phase.IDLE, rig.search.phase());
            int rows = rig.inputs.size();
            for (int i = 0; i < 50; i++) {
                rig.search.poll();
                Thread.sleep(2L);
            }
            assertEquals(rows, rig.inputs.size());
            rig.goal(PLATFORM);
            rig.press();
            rig.finish();
            assertEquals(rig.search.failure(), Phase.FOUND, rig.search.phase());
        }
    }

    @Test
    public void theSearchEndsWhenTheOwnProcessIsKilledAndKeepsItsRoute() throws InterruptedException {
        for (boolean route : new boolean[]{false, true}) {
            RouteHelper helper = ready();
            Rig rig = new Rig(1);
            rig.goal(route ? PLATFORM : OUT_OF_REACH);
            rig.press();
            assertFalse(rig.search.isLocal());
            if (route) rig.untilARoute();
            int rows = rig.inputs.size();
            helper.close();
            rig.finish();
            assertFalse("nothing is searched again in the game", rig.search.isLocal());
            assertEquals("Route search failed: Its own process stopped", rig.search.failure());
            assertEquals(route ? Phase.FOUND : Phase.FAILED, rig.search.phase());
            if (route) rig.standsOn(rig.inputs.size() - 1, PLATFORM);
            else assertEquals(rows, rig.inputs.size());
        }
    }

    private static RouteHelper ready() throws InterruptedException {
        long late = System.currentTimeMillis() + 30_000L;
        while (RouteHelper.ready() == null && System.currentTimeMillis() < late) {
            RouteHelper.wanted();
            Thread.sleep(20L);
        }
        assertNotNull(RouteHelper.ready());
        return RouteHelper.ready();
    }

    @Test
    public void theOwnProcessFindsRoutesThatHoldOnEveryVersion() throws InterruptedException {
        RouteHelper helper = ready();
        for (MovementRules rules : new MovementRules[]{MovementRules.V1_8_9, MovementRules.V1_12_2, MovementRules.V26_3}) {
            Rig rig = new Rig(1, rules);
            rig.goal(PLATFORM);
            rig.press();
            assertFalse(rig.search.isLocal());
            rig.finish();
            assertEquals(rig.search.failure(), Phase.FOUND, rig.search.phase());
            rig.standsOn(rig.inputs.size() - 1, PLATFORM);
        }
        assertSame("one process did all of it", helper, RouteHelper.ready());
    }

    @Test
    public void aSearchLetGoWhileItReadsTheWorldLeavesTheNextOneAlone() throws InterruptedException {
        ready();
        Rig rig = new Rig(1);
        rig.goal(PLATFORM);
        CountDownLatch slow = new CountDownLatch(1);
        rig.slow = slow;
        rig.press();
        rig.reading.await();
        rig.slow = new CountDownLatch(0);
        rig.sim.setStartPosition(new Vec3dCore(0.4, 0.0, 0.5));
        rig.search.poll();
        assertEquals(Phase.FAILED, rig.search.phase());
        rig.press();
        assertFalse(rig.search.isLocal());
        rig.untilARoute();
        slow.countDown();
        rig.finish();
        assertEquals(rig.search.failure(), Phase.FOUND, rig.search.phase());
    }

    @Test
    public void aBlockBehindTheOldRowsStaysOutOfALongerRoute() {
        List<BlockOverride> rows = new ArrayList<BlockOverride>();
        rows.add(new BlockOverride(4, 20, 0, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(1, 2, 1, 0, 0, "minecraft:stone", "minecraft:air"));
        List<BlockOverride> out = RouteRows.shifted(rows, 2, 2, 1000);
        assertEquals(1003, out.get(0).startTick);
        assertEquals(1019, out.get(0).endTick);
        assertEquals(1, out.get(1).startTick);
        assertEquals(2, out.get(1).endTick);
        out = RouteRows.shifted(rows, 3, 2, 1000);
        assertEquals(1004, out.get(0).startTick);
    }

    @Test
    public void aFlickedLeverCountsAsAPress() {
        Rig rig = new Rig(6);
        rig.inputs.get(3).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
        BlockOverride hatch = new BlockOverride(4, BlockOverride.NO_END, 9, 9, 9, "minecraft:iron_trapdoor[open=true]", "minecraft:iron_trapdoor[open=false]");
        BlockOverride lever = new BlockOverride(4, BlockOverride.NO_END, 9, 10, 9, "minecraft:lever[facing=west,powered=true]", "minecraft:lever[facing=west,powered=false]", true);
        rig.inputs.getBlockOverrides().add(hatch);
        rig.inputs.getBlockOverrides().add(lever);
        assertTrue(rig.search.pressesIn(1, 4));
        assertFalse(rig.search.pressesIn(4, 5));
        rig.inputs.getBlockOverrides().clear();
        String shut = "minecraft:trapdoor[facing=north,half=top,open=false]";
        String open = "minecraft:trapdoor[facing=north,half=top,open=true]";
        rig.inputs.getBlockOverrides().add(new BlockOverride(4, BlockOverride.NO_END, 9, 10, 9, shut, open, true));
        assertTrue(rig.search.pressesIn(1, 4));
        rig.inputs.getBlockOverrides().clear();
        rig.inputs.getBlockOverrides().add(new BlockOverride(4, BlockOverride.NO_END, 9, 10, 9, shut, open));
        assertFalse(rig.search.pressesIn(1, 4));
        rig.inputs.getBlockOverrides().clear();
        rig.inputs.getBlockOverrides().add(new BlockOverride(24, BlockOverride.NO_END, 9, 10, 9, shut, open));
        assertTrue(rig.search.pressesIn(1, 4));
    }

    @Test
    public void aTrapdoorThatStaysOpenToTheEndOfACutTasCountsAsAPress() {
        BlockOverride hatch = new BlockOverride(4, BlockOverride.NO_END, 9, 9, 9, "minecraft:iron_trapdoor[open=true]", "minecraft:iron_trapdoor[open=false]");
        for (int rows : new int[]{6, 60}) {
            Rig rig = new Rig(rows);
            rig.inputs.get(3).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
            rig.inputs.getBlockOverrides().add(hatch);
            assertEquals(rows < 34, rig.search.pressesIn(1, 4));
        }
    }

    @Test
    public void shortenKeepsBlockOverrideTimingAroundTheCut() {
        List<BlockOverride> rows = new ArrayList<BlockOverride>();
        rows.add(new BlockOverride(3, 8, 0, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(15, BlockOverride.NO_END, 1, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(9, 20, 2, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(2, 11, 3, 0, 0, "minecraft:stone", "minecraft:air"));
        rows.add(new BlockOverride(10, 11, 4, 0, 0, "minecraft:stone", "minecraft:air"));
        List<BlockOverride> out = RouteRows.shifted(rows, 4, 10, 4);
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
        final FastSimulator sim;
        final InputData inputs = new InputData();
        final AngleSolverState state = new AngleSolverState();
        final Set<String> foreign = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
        final RouteSearchController search;
        final CountDownLatch reading = new CountDownLatch(1);
        volatile CountDownLatch slow = new CountDownLatch(0);
        int lastDirty = -1;

        Rig(int rows) {
            this(rows, MovementRules.V1_8_9);
        }

        Rig(int rows, MovementRules rules) {
            FastWorld world = ArrayWorldAccess.floor(30).play(rules);
            ArrayWorldAccess.fill(world, 5, 0, -1, 7, 1, 1);
            sim = new FastSimulator(Movement189.on(world));
            sim.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
            sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
            sim.setStartYaw(-90f);
            for (int i = 0; i < rows; i++) inputs.getRows().add(new InputRow());
            ArrayWorldAccess blocks = new ArrayWorldAccess(world, sim) {
                @Override
                public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
                    CountDownLatch until = slow;
                    reading.countDown();
                    try {
                        until.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return super.snapshotFastWorld(x0, y0, z0, x1, y1, z1, patches).play(rules);
                }
            };
            Thread game = Thread.currentThread();
            Simulator watched = (Simulator) Proxy.newProxyInstance(Rig.class.getClassLoader(), new Class<?>[]{Simulator.class}, (self, method, args) -> {
                if (Thread.currentThread() != game) foreign.add(method.getName() + " on " + Thread.currentThread().getName());
                try {
                    return method.invoke(sim, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
            search = new RouteSearchController(inputs, state, watched, blocks, this::checkpointAt, () -> { }, t -> lastDirty = t);
            search.setPlaceAt(row -> {
                checkpointAt(row);
                return sim.getCurrentPosition();
            });
        }

        Checkpoint checkpointAt(int index) {
            sim.resetToStart();
            for (int i = 0; i < index; i++) {
                sim.applyInput(inputs.get(i));
                sim.tick();
            }
            return sim.saveCheckpoint();
        }

        double turn(int row) {
            checkpointAt(row);
            float before = sim.getCurrentYaw();
            checkpointAt(row + 1);
            return sim.getCurrentYaw() - before;
        }

        int goal(double... box) {
            int end = search.addNextEnd();
            state.setFootprint(end, box[0], box[1], box[2], box[3], box[4]);
            return end;
        }

        void press() {
            int end = inputs.size() - 1;
            search.searchSpan(end, end - 1);
        }

        void standsOn(int row, double[] box) {
            checkpointAt(row);
            Vec3dCore p = sim.getCurrentPosition();
            assertEquals(box[4], p.y, 1.0e-9);
            assertTrue(p.x + " " + p.z, p.x >= box[0] && p.x <= box[1] && p.z >= box[2] && p.z <= box[3]);
        }

        void untilARoute() {
            long late = System.currentTimeMillis() + 60_000L;
            while (search.isRunning() && search.foundTicks() == 0 && System.currentTimeMillis() < late) search.poll();
            assertTrue(search.isRunning());
        }

        void finish() {
            ArrayWorldAccess.untilDone(search);
            assertFalse(search.isRunning());
        }
    }
}

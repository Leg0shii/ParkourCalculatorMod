package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ExactLaneTest {

    private final FastWorld world = new FastWorld(-40, -40, -40, 40, 40, 40);
    private final FastPlayer start = new FastPlayer();
    private final AABB goal = box(2.0, 3.0);

    private static AABB box(double from, double to) {
        return new AABB(new Vec3dCore(0.2, 1.0, from), new Vec3dCore(0.8, 1.0, to));
    }

    @Before
    public void aPlayerAtRestOnAFloor() {
        for (int x = -30; x <= 30; x++) {
            for (int z = -30; z <= 30; z++) world.set(x, 0, z, BlockKind.of("minecraft:stone", 0, 0.6F, new double[] {0, 0, 0, 1, 1, 1}));
        }
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        start.motionY = -0.0784000015258789;
    }

    private List<InputRow> walk(int ticks, int waits) {
        List<InputRow> rows = new ArrayList<InputRow>();
        for (int i = 0; i < ticks + waits; i++) {
            InputRow row = new InputRow();
            if (i >= waits) {
                row.setKeyActive(InputRow.Key.W, true);
                row.setKeyActive(InputRow.Key.A, true);
                row.setKeyActive(InputRow.Key.SPRINT, true);
            }
            row.setYaw(45.0F);
            row.setYawLocked(true);
            row.setSpeedAmplifier(start.speed);
            row.setSlownessAmplifier(start.slowness);
            rows.add(row);
        }
        return rows;
    }

    private ExactLane lane(AABB to, List<InputRow> rows, ExactLane.Config config) {
        config.nanos = 20_000_000_000L;
        config.firstNanos = config.nanos;
        return new ExactLane(world, null, start, to, () -> rows, config);
    }

    private List<InputRow> shortest() {
        ExactLane probe = lane(goal, walk(1, 0), new ExactLane.Config());
        probe.run();
        for (int ticks = 1; ticks < 20; ticks++) {
            if (probe.arrives(walk(ticks, 0))) return walk(ticks, 0);
        }
        return null;
    }

    @Test
    public void aCheckAfterTheSearchGoesOnFromWhatTheHuntRefused() {
        List<InputRow> rows = shortest();
        ExactLane.Config hunting = new ExactLane.Config();
        hunting.climbs = false;
        hunting.memory.refuse(world, null, start, goal, rows.size() - 2, new double[] {-1, 0, -1, 2, 3, 4});
        ExactLane hunt = lane(goal, rows, hunting);
        hunt.cancel();
        hunt.run();
        assertFalse(hunt.verdict().state == ExactVerdict.State.SETTLED);
        ExactLane.Config checking = new ExactLane.Config();
        checking.memory = hunting.memory;
        checking.longest = 70;
        checking.door = (keys, yaws) -> false;
        ExactLane check = lane(goal, rows, checking);
        check.run();
        assertEquals(ExactVerdict.State.SETTLED, check.verdict().state);
        assertTrue(check.verdict().shortest(rows.size()));
        assertTrue(check.note(), check.note().contains((rows.size() - 2) + " known"));
    }

    @Test
    public void aFieldThatIsStoppedIsLeftOutAndTheAnswerStaysTheSame() {
        ProofSearch.Goal to = new ProofSearch.Goal(goal.min.x, goal.max.x, goal.min.z, goal.max.z, 1.0, ExactCase.GOAL_TOLERANCE);
        ExactCase problem = new ExactCase(null, world, start, to, 9, true, null, () -> false, () -> 0);
        AtomicInteger asked = new AtomicInteger();
        try {
            new ExactBackField(problem, null, () -> asked.incrementAndGet() > 0);
            fail("not stopped");
        } catch (CancellationException e) {
            assertEquals(1, asked.get());
        }
    }

    @Test
    public void settlesTheShortestWalkAndKeepsAPlainBoundForALongerOne() {
        List<InputRow> rows = shortest();
        assertNotNull(rows);
        ExactLane lane = lane(goal, rows, new ExactLane.Config());
        lane.run();
        ExactVerdict v = lane.verdict();
        assertFalse(lane.note(), v.overtaken(rows.size()));
        ExactLane late = lane(goal, walk(rows.size(), 4), new ExactLane.Config());
        late.run();
        ExactVerdict w = late.verdict();
        assertEquals(late.note(), ExactVerdict.State.OPEN, w.state);
        assertFalse(late.note(), w.shortest(rows.size() + 4));
        assertTrue(late.note(), w.atLeast() <= rows.size());
        assertEquals(lane.note(), ExactVerdict.State.SETTLED, v.state);
        assertTrue(lane.note(), v.shortest(rows.size()));
    }

    @Test
    public void aWayThatStaysOpenComesBackAsAShorterRoute() {
        int least = shortest().size();
        hunts(least, walk(least, 2));
    }

    @Test
    public void findsAFirstRouteWhenThereIsNone() {
        hunts(shortest().size(), null);
    }

    private void hunts(int least, List<InputRow> first) {
        hunts(least, first, true, 0L);
        hunts(least, first, false, 0L);
    }

    @Test
    public void aLongRouteIsShortenedFromItsEnd() {
        int least = shortest().size();
        List<InputRow> slow = waitsOnTheWay(judge(least));
        String said = hunts(least, slow, false, 5_000_000_000L);
        assertTrue(said, said.contains(" in "));
    }

    @Test
    public void theEndOfAnotherRouteOfTheSameLengthIsAskedToo() {
        int least = shortest().size();
        ExactLane judge = judge(least);
        List<InputRow> other = waitsOnTheWay(judge);
        AtomicReference<List<InputRow>> best = new AtomicReference<List<InputRow>>(walk(least, other.size() - least));
        for (boolean asks : new boolean[]{false, true}) {
            ExactLane.Config config = new ExactLane.Config();
            config.climbs = false;
            config.tailNanos = 5_000_000_000L;
            config.otherNanos = config.tailNanos;
            config.tailFirst = 7;
            config.longest = 7;
            config.tailsOver = 4;
            if (asks) config.others = () -> Collections.singletonList(other);
            config.door = (keys, yaws) -> {
                List<InputRow> rows = rows(keys, yaws);
                if (!judge.arrives(rows) || rows.size() >= best.get().size()) return false;
                best.set(rows);
                return true;
            };
            ExactLane lane = new ExactLane(world, null, start, goal, best::get, config);
            lane.run();
            assertEquals(lane.note(), asks, best.get().size() < other.size());
            assertEquals(lane.note(), asks, lane.note().contains("another"));
        }
    }

    @Test
    public void aGoalWithoutAHeightAsksEveryFloorInItsBox() {
        List<InputRow> rows = shortest();
        world.set(0, 0, 3, BlockKind.EMPTY);
        world.set(0, -1, 3, BlockKind.of("minecraft:stone", 0, 0.6F, new double[] {0, 0, 0, 1, 1, 1}));
        for (boolean any : new boolean[]{false, true}) {
            ExactLane.Config config = new ExactLane.Config();
            config.anyHeight = any;
            ExactLane lane = lane(box(2.0, 3.5), rows, config);
            lane.run();
            assertEquals(lane.note(), ExactVerdict.State.SETTLED, lane.verdict().state);
            assertEquals(lane.note(), any, lane.note().contains("at height 0.0000 no"));
        }
    }

    @Test
    public void aGoalOnOneLineTakesWhatTheConstraintTakes() {
        List<InputRow> rows = shortest();
        List<FastPlayer> way = lane(goal, rows, new ExactLane.Config()).replay(rows);
        double line = way.get(way.size() - 1).posZ + 5.0e-5;
        ExactLane lane = lane(box(line, line), rows, new ExactLane.Config());
        lane.run();
        assertEquals(lane.note(), ExactVerdict.State.SETTLED, lane.verdict().state);
    }

    @Test
    public void aWaitInTheMiddleIsFoundWithTheRestHeldToItsContacts() {
        int least = shortest().size();
        ExactLane judge = judge(least);
        List<InputRow> slow = waitsOnTheWay(judge);
        AtomicReference<List<InputRow>> best = new AtomicReference<List<InputRow>>(slow);
        ExactLane.Config config = new ExactLane.Config();
        config.climbs = false;
        config.tailNanos = 5_000_000_000L;
        config.freeNanos = config.tailNanos;
        config.tailFirst = 3;
        config.longest = 3;
        config.tailsOver = 4;
        config.threads = 2;
        config.freeWide = new int[] {5};
        config.door = (keys, yaws) -> {
            List<InputRow> rows = rows(keys, yaws);
            if (!judge.arrives(rows) || rows.size() >= best.get().size()) return false;
            best.set(rows);
            return true;
        };
        ExactLane lane = new ExactLane(world, null, start, goal, best::get, config);
        lane.run();
        assertTrue(lane.note(), lane.note().contains("found"));
        assertEquals(lane.note(), least, best.get().size());
    }

    @Test
    public void aWaitIsFoundInTheTubeAroundTheRoute() {
        int least = shortest().size();
        ExactLane judge = judge(least);
        List<InputRow> slow = waitsOnTheWay(judge);
        AtomicReference<List<InputRow>> best = new AtomicReference<List<InputRow>>(slow);
        ExactLane.Config config = new ExactLane.Config();
        config.climbs = false;
        config.tailNanos = 5_000_000_000L;
        config.nearNanos = config.tailNanos;
        config.tailFirst = 3;
        config.longest = 3;
        config.tailsOver = 4;
        config.threads = 2;
        config.door = (keys, yaws) -> {
            List<InputRow> rows = rows(keys, yaws);
            if (!judge.arrives(rows) || rows.size() >= best.get().size()) return false;
            best.set(rows);
            return true;
        };
        ExactLane lane = new ExactLane(world, null, start, goal, best::get, config);
        lane.run();
        assertTrue(lane.note(), lane.note().contains("near") && lane.note().contains("found"));
        assertEquals(lane.note(), least, best.get().size());
    }

    @Test
    public void aWalkThatEndsBeforeItsTimeIsNotBegunAnew() throws Exception {
        ProofSearch.Goal there = new ProofSearch.Goal(goal.min.x, goal.max.x, goal.min.z, goal.max.z, goal.max.y, ExactCase.GOAL_TOLERANCE);
        ExactCase problem = new ExactCase(null, world, start, there, shortest().size(), true);
        AtomicInteger walks = new AtomicInteger();
        AtomicInteger asked = new AtomicInteger();
        ExactRun run = new ExactRun(problem);
        run.threads = 1;
        run.decide = (trail, open, nanos) -> {
            ExactLandDecide decide = new ExactLandDecide(problem, () -> false, nanos);
            decide.anew = 200_000_000L;
            decide.before = learn -> learn.rules.leftRegion = true;
            decide.orders = lap -> {
                walks.incrementAndGet();
                return ExactLandDecide.shuffled(lap);
            };
            asked.incrementAndGet();
            return decide.decide(trail, open, nanos);
        };
        run.run(500_000_000L);
        assertTrue(asked.get() > 0);
        assertEquals(asked.get(), walks.get());
    }

    @Test
    public void aWaitIsFoundCloseBesideTheWholeRoute() {
        int least = shortest().size();
        ExactLane judge = judge(least);
        AtomicReference<List<InputRow>> best = new AtomicReference<List<InputRow>>(waitsOnTheWay(judge));
        ExactLane.Config config = new ExactLane.Config();
        config.climbs = false;
        config.tailNanos = 5_000_000_000L;
        config.freeNanos = config.tailNanos;
        config.thinNanos = config.tailNanos;
        config.thinLeast = 4;
        config.freeWide = new int[0];
        config.tailFirst = 3;
        config.longest = 3;
        config.tailsOver = 4;
        config.threads = 2;
        config.door = (keys, yaws) -> {
            List<InputRow> rows = rows(keys, yaws);
            if (!judge.arrives(rows) || rows.size() >= best.get().size()) return false;
            best.set(rows);
            return true;
        };
        int slow = best.get().size();
        ExactLane lane = new ExactLane(world, null, start, goal, best::get, config);
        lane.run();
        assertTrue(lane.note(), lane.note().contains("beside " + (slow - 1) + " by 0.04 found"));
        assertTrue(lane.note(), best.get().size() < slow);
    }

    private ExactLane judge(int least) {
        ExactLane judge = lane(goal, walk(least, 0), new ExactLane.Config());
        judge.run();
        return judge;
    }

    private List<InputRow> waitsOnTheWay(ExactLane judge) {
        for (int n = 1; ; n++) {
            List<InputRow> rows = walk(3, 0);
            rows.addAll(walk(n, 2));
            if (judge.arrives(rows)) return rows;
        }
    }

    private String hunts(int least, List<InputRow> first, boolean climbs, long tailNanos) {
        AtomicReference<List<InputRow>> best = new AtomicReference<List<InputRow>>(first);
        ExactLane.Config config = new ExactLane.Config();
        config.climbs = climbs;
        config.tailNanos = tailNanos;
        config.tailFirst = 7;
        config.tailsOver = 4;
        config.nanos = 20_000_000_000L;
        config.firstNanos = config.nanos;
        config.hungerNanos = 0L;
        ExactLane judge = lane(goal, walk(least, 0), new ExactLane.Config());
        judge.run();
        config.door = (keys, yaws) -> {
            List<InputRow> rows = rows(keys, yaws);
            if (!judge.arrives(rows) || best.get() != null && rows.size() >= best.get().size()) return false;
            best.set(rows);
            return true;
        };
        ExactLane lane = new ExactLane(world, null, start, goal, best::get, config);
        lane.run();
        assertTrue(lane.note(), lane.note().contains("found") || tailNanos > 0L);
        assertEquals(lane.note(), least, best.get().size());
        assertEquals(lane.note(), ExactVerdict.State.SETTLED, lane.verdict().state);
        return lane.note();
    }

    private static List<InputRow> rows(int[] keys, float[] yaws) {
        List<InputRow> rows = new ArrayList<InputRow>();
        for (int i = 0; i < keys.length; i++) {
            InputRow row = new InputRow();
            row.setKeyActive(InputRow.Key.W, (keys[i] & FastMovement.W) != 0);
            row.setKeyActive(InputRow.Key.S, (keys[i] & FastMovement.S) != 0);
            row.setKeyActive(InputRow.Key.A, (keys[i] & FastMovement.A) != 0);
            row.setKeyActive(InputRow.Key.D, (keys[i] & FastMovement.D) != 0);
            row.setKeyActive(InputRow.Key.JUMP, (keys[i] & FastMovement.JUMP) != 0);
            row.setKeyActive(InputRow.Key.SNEAK, (keys[i] & FastMovement.SNEAK) != 0);
            row.setKeyActive(InputRow.Key.SPRINT, (keys[i] & FastMovement.SPRINT) != 0);
            row.setYaw(yaws[i]);
            row.setYawLocked(true);
            rows.add(row);
        }
        return rows;
    }

    @Test
    public void saysWhichGoalsItDoesNotCover() {
        ExactLane.Config config = new ExactLane.Config();
        ExactLane open = lane(new AABB(new Vec3dCore(0.2, 1.0, 2.0), new Vec3dCore(0.8, 1.0, Double.POSITIVE_INFINITY)), walk(9, 0), config);
        open.run();
        assertEquals(open.note(), ExactVerdict.State.NOT_COVERED, open.verdict().state);
        world.set(0, 1, 2, BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[] {0, 0, 0, 1, 0.5, 1}));
        ExactLane steps = lane(new AABB(new Vec3dCore(0.2, 1.0, 2.0), new Vec3dCore(0.8, 1.5, 3.0)), walk(9, 0), config);
        steps.run();
        assertEquals(steps.note(), ExactVerdict.State.NOT_COVERED, steps.verdict().state);
    }

    private ExactLane changing() {
        List<InputRow> rows = shortest();
        rows.get(1).setSpeedAmplifier(1);
        ExactLane lane = lane(goal, rows, new ExactLane.Config());
        lane.run();
        return lane;
    }

    @Test
    public void settlesAWalkUnderSpeedAndUnderSlowness() {
        int plain = shortest().size();
        assertEquals(ExactVerdict.State.NOT_COVERED, changing().verdict().state);
        for (int level : new int[] {2, -3}) {
            start.speed = Math.max(level, 0);
            start.slowness = Math.max(-level, 0);
            List<InputRow> rows = shortest();
            assertTrue(rows.size() + " " + plain, level > 0 ? rows.size() < plain : rows.size() > plain);
            ExactLane lane = lane(goal, rows, new ExactLane.Config());
            lane.run();
            assertEquals(lane.note(), ExactVerdict.State.SETTLED, lane.verdict().state);
        }
    }

    @Test
    public void pressesInReachAreAskedToo() {
        List<InputRow> rows = shortest();
        world.set(4, 1, 1, kind("stone_button", 1));
        world.set(3, 1, 1, kind("stone", 0, 0, 0, 0, 1, 1, 1));
        world.set(2, 1, 1, kind("iron_trapdoor", 0, PressedBlocks.box(kind("iron_trapdoor", 0), false, false)));
        world.set(2, 1, 2, kind("stone", 0, 0, 0, 0, 1, 1, 1));
        ExactLane.Config config = new ExactLane.Config();
        config.presses = true;
        assertNotNull(ExactWorldsPresses.modes(null, world, start, new ProofSearch.Goal(goal.min.x, goal.max.x, goal.min.z, goal.max.z, 1.0, ExactCase.GOAL_TOLERANCE), rows.size() + 12));
        ExactLane lane = lane(goal, rows, config);
        lane.run();
        assertEquals(lane.note(), ExactVerdict.State.SETTLED, lane.verdict().state);
        world.set(4, 1, 1, kind("lever", 1));
        config.memory = new ExactMemory();
        ExactLane lever = lane(goal, rows, config);
        lever.run();
        assertEquals(lever.note(), ExactVerdict.State.SETTLED, lever.verdict().state);
    }

    private static BlockKind kind(String name, int meta, double... boxes) {
        return BlockKind.of("minecraft:" + name, meta, 0.6F, boxes);
    }

    @Test
    public void remembersARefusalUntilTheWorldChanges() {
        List<InputRow> rows = shortest();
        ExactLane.Config config = new ExactLane.Config();
        lane(goal, rows, config).run();
        ExactLane again = lane(goal, rows, config);
        again.run();
        assertEquals(again.note(), ExactVerdict.State.SETTLED, again.verdict().state);
        assertTrue(again.note(), again.note().contains((rows.size() - 1) + " known"));
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[] {0, 0, 0, 1, 1, 1});
        world.set(35, 1, 35, stone);
        assertEquals(rows.size() - 1, config.memory.refused(world, null, start, goal));
        world.set(1, 1, 1, stone);
        assertEquals(0, config.memory.refused(world, null, start, goal));
    }

    @Test
    public void aLaterStartOnTheSameRowsKeepsWhatIsLeftOfTheRefusal() {
        List<InputRow> rows = shortest();
        ExactLane.Config config = new ExactLane.Config();
        ExactLane first = lane(goal, rows, config);
        first.run();
        List<FastPlayer> way = first.replay(rows);
        for (int t = 0; t < rows.size() - 1; t++) assertEquals(rows.size() - 1 - t, config.memory.refused(world, null, way.get(t), goal));
        AABB inside = new AABB(new Vec3dCore(0.3, 1.0, 2.0), new Vec3dCore(0.8, 1.0, 2.5));
        assertEquals(rows.size() - 1, config.memory.refused(world, null, start, inside));
        assertEquals(0, config.memory.refused(world, null, start, box(1.9, 3.0)));
        FastPlayer other = way.get(2).copy();
        other.motionX += 1.0e-9;
        assertEquals(0, config.memory.refused(world, null, other, goal));
        FastPlayer beside = start.copy();
        beside.collidedHorizontally = !beside.collidedHorizontally;
        assertEquals(0, config.memory.refused(world, null, beside, goal));
        FastPlayer slow = start.copy();
        slow.jumpMovementFactor = slow.jumpMovementFactor == 0.02F ? 0.026F : 0.02F;
        assertEquals(0, config.memory.refused(world, null, slow, goal));
    }

    @Test
    public void aCancelledLaneClaimsNothing() {
        ExactLane lane = lane(goal, walk(9, 0), new ExactLane.Config());
        lane.cancel();
        lane.run();
        assertEquals(0, lane.verdict().refused);
        assertEquals(ExactVerdict.State.SPENT, lane.verdict().state);
    }

    @Test
    public void aStopStaysAStop() {
        AtomicBoolean reason = new AtomicBoolean(true);
        ExactLane.Halt halt = new ExactLane.Halt(reason::get);
        assertTrue(halt.getAsBoolean());
        reason.set(false);
        assertTrue(halt.getAsBoolean());
    }

    @Test
    public void looksAtOneTickLessFirst() {
        assertEquals(29, lane(goal, walk(1, 0), new ExactLane.Config()).next(30));
        assertTrue(lane(goal, walk(1, 0), new ExactLane.Config()).next(200) < 20);
    }

    @Test
    public void withoutClimbingItOnlyAsksForOneTickLess() {
        ExactLane.Config config = new ExactLane.Config();
        config.climbs = false;
        assertEquals(29, lane(goal, walk(1, 0), config).next(30));
        assertEquals(66, lane(goal, walk(1, 0), config).next(67));
    }
}

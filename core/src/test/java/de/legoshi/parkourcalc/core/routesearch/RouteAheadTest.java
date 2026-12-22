package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteAheadTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});

    private final RouteMemory memory = new RouteMemory();
    private final RouteAhead ahead = new RouteAhead(memory);
    private final List<int[]> keys = new ArrayList<int[]>();
    private final List<float[]> yaws = new ArrayList<float[]>();

    @After
    public void close() {
        ahead.close();
    }

    private static FastWorld world() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        return world;
    }

    private static FastPlayer start(double x, double z) {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, x, 1.0, z);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        return p;
    }

    private static ConstraintGoal goal(double reach) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 9.0 - reach, 10.0 + reach, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 1.0 - reach, 2.0 + reach, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        return new ConstraintGoal(box, 2.0);
    }

    private static RouteMemory.Request request(FastWorld world, double x) {
        return new RouteMemory.Request(world, null, start(x, 0.5), goal(0.3));
    }

    private PlanSearch.Result press(RouteMemory.Request r) throws InterruptedException {
        keys.clear();
        yaws.clear();
        long end = System.nanoTime() + 20_000_000_000L;
        PlanSearch.Result out = ahead.press(r, 2, () -> System.nanoTime() > end, () -> keys.isEmpty() ? 0 : keys.get(keys.size() - 1).length, (k, y) -> {
            assertEquals("every offered route replays from the pressed start", k.length, r.landing(k, y, 0));
            keys.add(k);
            yaws.add(y);
            return true;
        });
        return out;
    }

    private int ticks() {
        return keys.isEmpty() ? -1 : keys.get(keys.size() - 1).length;
    }

    @Test
    public void aSecondPressStartsWithTheBestRoute() throws InterruptedException {
        press(request(world(), 0.5));
        int best = ticks();
        assertTrue(best > 0);
        press(request(world(), 0.5));
        assertEquals(1, keys.size());
        assertEquals(best, ticks());
    }

    @Test
    public void aSearchBeforeThePressHandsItsRouteOver() throws InterruptedException {
        assertTrue(ahead.prepare(request(world(), 0.5)));
        long end = System.nanoTime() + 20_000_000_000L;
        while (memory.recall(request(world(), 0.5)) == null && System.nanoTime() < end) {
            Thread.sleep(5L);
        }
        assertNotNull(memory.recall(request(world(), 0.5)));
        press(request(world(), 0.5));
        assertTrue(ticks() > 0);
    }

    @Test
    public void aStartWithoutARouteMakesRoomForTheNext() throws InterruptedException {
        FastWorld closed = world();
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 4; z++) {
                for (int y = 1; y <= 5; y++) {
                    if (Math.abs(x) == 3 || z == -3 || z == 4) {
                        closed.set(x, y, z, STONE);
                    }
                }
            }
        }
        assertFalse(ahead.fruitless());
        assertTrue(ahead.prepare(request(closed, 0.5), () -> true, 200_000L));
        long end = System.nanoTime() + 20_000_000_000L;
        while (!ahead.fruitless() && System.nanoTime() < end) {
            Thread.sleep(5L);
        }
        assertTrue(ahead.fruitless());
        assertFalse(memory.startsAt(0.5, 1.0, 0.5));
        assertTrue(ahead.prepare(request(world(), 0.5), () -> true, 200_000L));
        while (memory.recall(request(world(), 0.5)) == null && System.nanoTime() < end) {
            Thread.sleep(5L);
        }
        assertFalse(ahead.fruitless());
        FastPlayer from = request(world(), 0.5).start;
        assertTrue(memory.startsAt(from.posX, from.posY, from.posZ));
    }

    @Test
    public void aBlockInTheWayDropsTheRoute() throws InterruptedException {
        press(request(world(), 0.5));
        int open = ticks();
        FastWorld walled = world();
        for (int z = -3; z <= 4; z++) {
            for (int y = 1; y <= 3; y++) {
                walled.set(4, y, z, STONE);
            }
        }
        RouteMemory.Request r = request(walled, 0.5);
        assertFalse(RouteMemory.same(request(world(), 0.5), r));
        assertNull(memory.recall(r));
        press(r);
        press(request(world(), 0.5));
        assertEquals(open, ticks());
    }

    @Test
    public void aMissingBlockDropsTheRoute() throws InterruptedException {
        press(request(world(), 0.5));
        assertTrue(ticks() > 0);
        FastWorld gone = world();
        gone.set(9, 1, 1, BlockKind.EMPTY);
        press(request(gone, 0.5));
        assertEquals(-1, ticks());
    }

    @Test
    public void aNewBlockThatHelpsIsUsed() throws InterruptedException {
        press(request(world(), 0.5));
        int before = ticks();
        FastWorld closer = world();
        closer.set(9, 1, 1, BlockKind.EMPTY);
        closer.set(9, 1, 1, STONE);
        closer.set(4, 1, 0, STONE);
        closer.set(5, 1, 0, STONE);
        press(request(closer, 0.5));
        assertTrue(ticks() > 0 && ticks() <= before);
    }

    @Test
    public void aBlockThatChangesLaterCounts() {
        FastWorld now = world();
        FastWorld later = world();
        later.set(6, 0, 0, BlockKind.EMPTY);
        FastWorld[] still = new FastWorld[30];
        Arrays.fill(still, now);
        FastWorld[] changes = still.clone();
        Arrays.fill(changes, 12, 30, later);
        RouteMemory.Request a = new RouteMemory.Request(now, still, start(0.5, 0.5), goal(0.3));
        assertTrue(RouteMemory.same(a, a.copy()));
        assertTrue(RouteMemory.same(a, request(world(), 0.5)));
        assertFalse(RouteMemory.same(a, new RouteMemory.Request(now, changes, start(0.5, 0.5), goal(0.3))));
    }

    @Test
    public void aBlockChangedAfterwardsInTheGivenWorldDoesNotReachTheMemory() throws InterruptedException {
        FastWorld live = world();
        press(request(live, 0.5));
        live.set(9, 1, 1, BlockKind.EMPTY);
        press(request(live, 0.5));
        assertEquals(-1, ticks());
    }

    @Test
    public void aRouteFoundWhileThePressLooksItUpIsShown() throws InterruptedException {
        press(request(world(), 0.5));
        final int[] known = keys.get(keys.size() - 1);
        final float[] turns = yaws.get(yaws.size() - 1);
        final int[] asked = {0};
        RouteMemory late = new RouteMemory() {
            @Override
            public Route recall(Request request) {
                Route route = super.recall(request);
                if (++asked[0] == 2) {
                    Place place = place(request);
                    keep(place, new Route(known, turns));
                    place.search.shorterThan(known.length);
                    place.search.run(2, Thread.NORM_PRIORITY, Long.MAX_VALUE / 4, null);
                    while (place.search.running()) {
                        Thread.yield();
                    }
                }
                return route;
            }
        };
        RouteAhead own = new RouteAhead(late);
        final int[] shown = {0};
        long end = System.nanoTime() + 30_000_000_000L;
        own.press(request(world(), 0.5), 2, () -> shown[0] > 0 || System.nanoTime() > end, () -> shown[0], (k, y) -> {
            shown[0] = k.length;
            return true;
        });
        own.close();
        assertTrue(asked[0] >= 2);
        assertEquals(known.length, shown[0]);
    }

    @Test(timeout = 60_000L)
    public void manyPressesInARowNeverLockUp() throws InterruptedException {
        for (int i = 0; i < 40; i++) {
            RouteAhead own = new RouteAhead(new RouteMemory());
            RouteMemory.Request r = request(world(), 0.5 + 0.01 * i);
            own.prepare(r);
            Thread.sleep(i % 8);
            final int[] shown = {0};
            long end = System.nanoTime() + 30_000_000_000L;
            own.press(r, 2, () -> shown[0] > 0 || System.nanoTime() > end, () -> shown[0], (k, y) -> {
                shown[0] = k.length;
                return true;
            });
            assertTrue("press " + i, shown[0] > 0);
            own.close();
        }
    }

    @Test
    public void aStartNextToAKnownRouteGetsARouteThatReplays() throws InterruptedException {
        press(request(world(), 0.5));
        int known = ticks();
        RouteMemory.Route near = memory.repair(request(world(), 0.501));
        assertNotNull(near);
        assertEquals(near.keys.length, request(world(), 0.501).landing(near.keys, near.yaws, 0));
        assertTrue(near.keys.length <= known);
        FastWorld gone = world();
        gone.set(9, 1, 1, BlockKind.EMPTY);
        assertNull(memory.repair(request(gone, 0.501)));
    }

    @Test
    public void seesAChangedBlockAtAGoalWithOnlyOneWall() {
        ConstraintGoal past = new ConstraintGoal(Collections.singletonList(Constraint.scalar(Constraint.Field.X, Constraint.Op.GE, 20.0)));
        FastWorld changed = world();
        changed.set(20, 0, 0, STONE);
        RouteMemory.Request before = new RouteMemory.Request(world(), null, start(0.5, 0.5), past);
        assertTrue(RouteMemory.same(before, new RouteMemory.Request(world(), null, start(0.5, 0.5), past)));
        assertFalse(RouteMemory.same(before, new RouteMemory.Request(changed, null, start(0.5, 0.5), past)));
    }

    @Test
    public void anotherStartOrGoalIsAnotherPlace() throws InterruptedException {
        RouteMemory.Request plain = request(world(), 0.5);
        assertTrue(RouteMemory.same(plain, request(world(), 0.5)));
        assertFalse(RouteMemory.same(plain, request(world(), 0.5000001)));
        assertFalse(RouteMemory.same(plain, new RouteMemory.Request(world(), null, start(0.5, 0.5), goal(0.2))));
        FastPlayer jumped = start(0.5, 0.5);
        jumped.jumpTicks = 3;
        assertFalse(RouteMemory.same(plain, new RouteMemory.Request(world(), null, jumped, goal(0.3))));
        press(plain);
        press(request(world(), 0.8));
        assertTrue(ticks() > 0);
    }

    @Test
    public void theRestOfAKnownRouteIsKnownToo() throws InterruptedException {
        RouteMemory.Request r = request(world(), 0.5);
        press(r);
        int best = ticks();
        FastPlayer p = start(0.5, 0.5);
        Movement189 movement = new Movement189(world());
        for (int i = 0; i < 4; i++) {
            p.yaw = yaws.get(yaws.size() - 1)[i];
            movement.tick(p, keys.get(keys.size() - 1)[i]);
        }
        RouteMemory.Route rest = memory.recall(new RouteMemory.Request(world(), null, p, goal(0.3)));
        assertNotNull(rest);
        assertTrue(rest.keys.length <= best - 4);
    }

    @Test
    public void aRouteFromAnotherLaneIsKept() throws InterruptedException {
        RouteMemory.Request r = request(world(), 0.5);
        press(r);
        int[] k = keys.get(keys.size() - 1);
        float[] y = yaws.get(yaws.size() - 1);
        RouteMemory other = new RouteMemory();
        other.remember(r, k, y);
        assertEquals(k.length, other.recall(r).keys.length);
        other.clear();
        assertNull(other.recall(r));
    }

    @Test
    public void aRouteThatWasOnlyShownElsewhereIsFoundAgain() throws InterruptedException {
        RouteMemory.Request r = request(world(), 0.5);
        AtomicBoolean told = new AtomicBoolean();
        ahead.press(r, 1, told::get, () -> {
            told.set(true);
            return 1;
        }, (k, y) -> true);
        press(r);
        assertTrue(ticks() > 0);
    }

    @Test
    public void nothingRunsBeforeThePressWhileAPressRuns() throws InterruptedException {
        final boolean[] took = {true};
        ahead.press(request(world(), 0.5), 1, () -> {
            took[0] = ahead.prepare(request(world(), 0.8));
            return true;
        }, () -> 0, (k, y) -> true);
        assertFalse(took[0]);
        assertTrue(ahead.prepare(request(world(), 0.8)));
        ahead.pause();
    }

    private static RouteMemory.Request longCourse(int jumps) {
        FastWorld world = new FastWorld(-20, -10, -20, 20 + 5 * jumps, 30, 20);
        for (int i = 0; i <= jumps; i++) {
            world.set(5 * i, 0, i % 2, STONE);
            world.set(5 * i + 1, 0, i % 2, STONE);
        }
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 5.0 * jumps - 0.3, 5.0 * jumps + 2.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, jumps % 2 - 0.3, jumps % 2 + 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        return new RouteMemory.Request(world, null, start(0.5, 0.5), new ConstraintGoal(box, 1.0));
    }

    @Test
    public void aRouteOverSixtyTicksIsThereBeforeThePress() throws InterruptedException {
        assertTrue(ahead.prepare(longCourse(7)));
        long end = System.nanoTime() + 60_000_000_000L;
        while (memory.recall(longCourse(7)) == null && System.nanoTime() < end) {
            assertFalse("still looking", ahead.fruitless());
            Thread.sleep(5L);
        }
        RouteMemory.Route known = memory.recall(longCourse(7));
        assertNotNull(known);
        assertTrue(known.keys.length + " ticks", known.keys.length > 60);
        press(longCourse(7));
        assertTrue(keys.get(0).length <= known.keys.length);
    }

    @Test
    public void aPressWhileTheLongSearchStartsKeepsItsOwnSearch() throws InterruptedException {
        for (int wait = 1450; wait <= 1650; wait += 50) {
            assertTrue(ahead.prepare(longCourse(6)));
            Thread.sleep(wait);
            RouteMemory.Request near = request(world(), 0.5);
            press(near);
            assertTrue(ticks() > 0);
            memory.clear();
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class RouteAheadStressTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final long LONG = 5_000_000_000L;

    private final RouteMemory memory = new RouteMemory();
    private final RouteAhead ahead = new RouteAhead(memory);

    @Before
    public void failsAloud() {
        PlanSearch.strict = true;
    }

    @After
    public void close() {
        ahead.close();
    }

    private static FastWorld world() {
        FastWorld world = new FastWorld(-20, -10, -20, 40, 30, 20);
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        return world;
    }

    private static FastWorld wide() {
        FastWorld world = new FastWorld(-20, -10, -20, 40, 30, 20);
        for (int x = 0; x <= 12; x++) {
            for (int z = -6; z <= 6; z++) {
                if ((x * 5 + z * 3 & 7) < 3 || x == 0 && z == 0) {
                    world.set(x, (x + z & 3) == 1 ? 1 : 0, z, STONE);
                }
            }
        }
        world.set(17, 1, 1, STONE);
        return world;
    }

    private static FastPlayer start(double x) {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, x, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        return p;
    }

    private static RouteMemory.Request request(FastWorld world, double x, int block) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, block - 0.3, block + 1.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 0.7, 2.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        return new RouteMemory.Request(world, null, start(x), new ConstraintGoal(box, 2.0));
    }

    private static RouteMemory.Request near() {
        return request(world(), 0.5, 9);
    }

    private static RouteMemory.Request far() {
        return request(wide(), 0.5, 17);
    }

    private static boolean alive() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.isAlive() && (t.getName().startsWith("pkc-route-ahead") || t.getName().startsWith("pkc-route-plan") || t.getName().startsWith("pkc-route-map"))) {
                return true;
            }
        }
        return false;
    }

    private static long untilQuiet(long most) throws InterruptedException {
        long began = System.nanoTime();
        while (alive() && System.nanoTime() - began < most) {
            Thread.sleep(2L);
        }
        return System.nanoTime() - began;
    }

    private PlanSearch.Result press(RouteMemory.Request r, AtomicInteger shown) throws InterruptedException {
        return press(ahead, r, shown);
    }

    private static PlanSearch.Result press(RouteAhead own, RouteMemory.Request r, AtomicInteger shown) throws InterruptedException {
        long end = System.nanoTime() + LONG;
        return own.press(r, 2, () -> System.nanoTime() > end, shown::get, (k, y) -> {
            assertEquals(k.length, r.landing(k, y, 0));
            shown.set(k.length);
            return true;
        });
    }

    @Test
    public void anEndingPressLeavesTheNextPressAlone() throws Exception {
        CountDownLatch waits = new CountDownLatch(1);
        CountDownLatch leaves = new CountDownLatch(1);
        AtomicBoolean over = new AtomicBoolean();
        Thread first = new Thread(() -> {
            try {
                ahead.press(far(), 1, over::get, () -> {
                    waits.countDown();
                    try {
                        leaves.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return 0;
                }, (k, y) -> true);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        first.start();
        assertTrue(waits.await(10L, TimeUnit.SECONDS));
        AtomicBoolean took = new AtomicBoolean();
        AtomicInteger polls = new AtomicInteger();
        long end = System.nanoTime() + 700_000_000L;
        ahead.press(far(), 1, () -> {
            over.set(true);
            leaves.countDown();
            if (polls.incrementAndGet() > 1 && !first.isAlive()) {
                took.set(took.get() | ahead.prepare(near()));
            }
            return System.nanoTime() > end;
        }, () -> 0, (k, y) -> true);
        long left = end - System.nanoTime();
        first.join();
        assertTrue("the second press ended " + left / 1000000L + " ms too early", left <= 0L);
        assertFalse(took.get());
    }

    @Test
    public void aPressThatBreaksDoesNotSpoilTheNextOne() throws InterruptedException {
        try {
            ahead.press(near(), 1, () -> false, () -> 0, (k, y) -> {
                throw new IllegalArgumentException("listener");
            });
            fail();
        } catch (IllegalStateException expected) {
            assertTrue(memory.recall(near()) != null);
        }
        ahead.press(near(), 1, () -> true, () -> 0, (k, y) -> true);
        AtomicInteger shown = new AtomicInteger();
        assertTrue(press(near(), shown) != null);
        assertTrue(shown.get() > 0);
    }

    @Test
    public void aRouteFoundWhileThePressStartsIsShown() throws InterruptedException {
        AtomicReference<RouteMemory.Route> best = new AtomicReference<RouteMemory.Route>();
        ahead.press(near(), 2, () -> false, () -> 0, (k, y) -> {
            best.set(new RouteMemory.Route(k, y));
            return true;
        });
        int ticks = best.get().keys.length;
        int[] keys = new int[ticks + 3];
        float[] yaws = new float[ticks + 3];
        System.arraycopy(best.get().keys, 0, keys, 3, ticks);
        System.arraycopy(best.get().yaws, 0, yaws, 3, ticks);
        assertEquals(keys.length, near().landing(keys, yaws, 0));
        RouteAhead own = new RouteAhead(new RouteMemory());
        own.memory().remember(near(), keys, yaws);
        AtomicInteger shown = new AtomicInteger();
        AtomicInteger polls = new AtomicInteger();
        own.press(near(), 1, () -> polls.getAndIncrement() > 0, shown::get, (k, y) -> {
            if (k.length == keys.length) {
                own.memory().remember(near(), best.get().keys, best.get().yaws);
                own.memory().place(near()).search.shorterThan(ticks);
            }
            shown.set(k.length);
            return true;
        });
        own.close();
        assertEquals(ticks, shown.get());
    }

    @Test
    public void theNextRouteIsShownWhenTheBestIsRefused() throws InterruptedException {
        AtomicReference<RouteMemory.Route> best = new AtomicReference<RouteMemory.Route>();
        ahead.press(near(), 2, () -> false, () -> 0, (k, y) -> {
            best.set(new RouteMemory.Route(k, y));
            return true;
        });
        int ticks = best.get().keys.length;
        int[] keys = new int[ticks + 1];
        float[] yaws = new float[ticks + 1];
        System.arraycopy(best.get().keys, 0, keys, 1, ticks);
        System.arraycopy(best.get().yaws, 0, yaws, 1, ticks);
        RouteAhead own = new RouteAhead(new RouteMemory());
        own.memory().remember(near(), keys, yaws);
        own.memory().remember(near(), best.get().keys, best.get().yaws);
        AtomicInteger shown = new AtomicInteger();
        own.press(near(), 1, () -> shown.get() > 0, () -> 0, (k, y) -> {
            if (k.length > ticks) {
                shown.set(k.length);
            }
            return k.length > ticks;
        });
        own.close();
        assertEquals(ticks + 1, shown.get());
    }

    @Test
    public void closingDuringAPressEndsEverythingAndKeepsNothing() throws Exception {
        for (int i = 0; i < 40; i++) {
            RouteAhead own = new RouteAhead(new RouteMemory());
            AtomicReference<Throwable> problem = new AtomicReference<Throwable>();
            RouteMemory.Request r = i % 4 == 3 ? far() : near();
            AtomicBoolean over = new AtomicBoolean();
            if (i % 2 == 0) {
                own.prepare(r);
            }
            Thread press = new Thread(() -> {
                try {
                    own.press(r, 2, over::get, () -> 0, (k, y) -> r.landing(k, y, 0) == k.length);
                } catch (Throwable t) {
                    problem.set(t);
                }
            });
            press.start();
            Thread.sleep(i % 10);
            over.set(true);
            own.close();
            own.close();
            press.join(4000L);
            assertFalse("press " + i + " goes on after close", press.isAlive());
            assertNull("press " + i, problem.get());
            assertTrue("press " + i, own.memory().places().isEmpty());
            assertTrue("press " + i, untilQuiet(2_000_000_000L) < 2_000_000_000L);
        }
    }

    @Test
    public void nothingComesBackIntoAClearedMemory() throws InterruptedException {
        AtomicReference<RouteAhead> own = new AtomicReference<RouteAhead>();
        for (int i = 0; i < 6; i++) {
            own.set(new RouteAhead(new RouteMemory()));
            if (i % 2 == 0) {
                own.get().prepare(near());
            }
            own.get().press(near(), 1 + i % 2, () -> false, () -> 0, (k, y) -> {
                own.get().close();
                return true;
            });
            assertTrue(untilQuiet(2_000_000_000L) < 2_000_000_000L);
            assertTrue("run " + i, own.get().memory().places().isEmpty());
        }
    }

    @Test
    public void aPauseStopsSoonAndTheSearchGoesOnAfterwards() throws InterruptedException {
        long most = 0L;
        for (int i = 0; i < 4; i++) {
            assertTrue(ahead.prepare(far()));
            ahead.pause();
            assertTrue(ahead.prepare(far()));
            Thread.sleep(400L);
            assertTrue(alive());
            ahead.pause();
            most = Math.max(most, i == 0 ? 0L : untilQuiet(2_000_000_000L));
        }
        assertTrue("quiet after " + most / 1000000L + " ms", most < 1_500_000_000L);
    }

    @Test
    public void anotherGoalReplacesTheRunningSearch() throws InterruptedException {
        ahead.prepare(far());
        Thread.sleep(50L);
        ahead.prepare(near());
        long end = System.nanoTime() + LONG;
        while (memory.recall(near()) == null && System.nanoTime() < end) {
            Thread.sleep(2L);
        }
        assertTrue(memory.recall(near()) != null);
        ahead.pause();
        assertTrue(untilQuiet(3_000_000_000L) < 3_000_000_000L);
    }

    @Test
    public void aSearchNobodyWantsAnyMoreDoesNotStart() {
        assertFalse(ahead.prepare(near(), () -> false));
        assertTrue(memory.places().isEmpty());
        assertFalse(alive());
    }

    @Test
    public void manyPlacesStayBounded() {
        for (int i = 0; i < 30; i++) {
            ahead.prepare(request(world(), 0.5 + 0.001 * i, 9));
        }
        int searches = 0;
        for (RouteMemory.Place place : memory.places()) {
            searches += place.search != null ? 1 : 0;
        }
        assertTrue(memory.places().size() <= 12);
        assertTrue(searches <= 3);
    }
}

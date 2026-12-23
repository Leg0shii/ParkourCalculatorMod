package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import org.junit.Test;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class RouteCrewTest {

    private static final long PATIENCE_MILLIS = 4000L;

    @Test
    public void everyThreadOfARunYieldsToTheGame() {
        RouteCrew crew = new RouteCrew();
        Thread lane = crew.thread("lane", () -> { });
        assertEquals(Thread.MIN_PRIORITY, lane.getPriority());
        assertTrue(lane.isDaemon());
        assertEquals("lane", lane.getName());
        Thread child = crew.make(() -> new Thread(() -> { }, "child"));
        assertEquals(Thread.MIN_PRIORITY, child.getPriority());
        ThreadFactory pool = crew.make(Executors::defaultThreadFactory);
        assertEquals(Thread.MIN_PRIORITY, pool.newThread(() -> { }).getPriority());
    }

    @Test
    public void aHaltEndsTheThreadsAndTheirChildren() throws Exception {
        RouteCrew crew = new RouteCrew();
        CountDownLatch up = new CountDownLatch(2);
        Thread lane = crew.thread("lane", () -> {
            Thread child = new Thread(() -> spin(up), "child");
            child.setDaemon(true);
            child.start();
            spin(up);
        });
        lane.start();
        assertTrue(up.await(PATIENCE_MILLIS, TimeUnit.MILLISECONDS));
        RunGroup run = crew.running();
        assertEquals(2, run.alive());
        run.halt();
        long end = System.nanoTime() + PATIENCE_MILLIS * 1_000_000L;
        while (run.alive() > 0 && System.nanoTime() < end) Thread.sleep(1L);
        assertEquals(run.busy(4), 0, run.alive());
        RunGroup.check();
        AtomicReference<RunGroup> next = new AtomicReference<RunGroup>();
        crew.make(() -> {
            RunGroup.check();
            next.set(crew.running());
            return "made";
        });
        assertNotSame(run, next.get());
    }

    @Test
    public void threadsThatTakeTurnsWorkAQuarterOfTheTime() throws Exception {
        RouteCrew crew = new RouteCrew();
        AtomicLong slowed = new AtomicLong();
        AtomicLong free = new AtomicLong();
        Thread lane = crew.thread("lane", () -> count(slowed));
        Thread feed = crew.urgent("feed", () -> count(free));
        crew.running().takeTurns(4);
        lane.start();
        feed.start();
        Thread.sleep(400L);
        long quarter = slowed.get();
        long whole = free.get();
        assertTrue(quarter + " against " + whole, quarter > 0L && quarter < whole * 0.6);
        crew.running().takeTurns(0);
        crew.running().halt();
        long end = System.nanoTime() + PATIENCE_MILLIS * 1_000_000L;
        while (crew.running().alive() > 0 && System.nanoTime() < end) Thread.sleep(1L);
        assertEquals(0, crew.running().alive());
    }

    private static void count(AtomicLong turns) {
        try {
            while (true) {
                RunGroup.check();
                long until = System.nanoTime() + 100_000L;
                while (System.nanoTime() < until) turns.addAndGet(0L);
                turns.incrementAndGet();
            }
        } catch (CancellationException stopped) {
            assertEquals("stopped", stopped.getMessage());
        }
    }

    private static void spin(CountDownLatch up) {
        up.countDown();
        try {
            while (true) RunGroup.check();
        } catch (CancellationException stopped) {
            assertEquals("stopped", stopped.getMessage());
        }
    }

    @Test
    public void makePassesExceptionsOn() {
        IllegalStateException thrown = new IllegalStateException("no lander");
        try {
            new RouteCrew().make(() -> {
                throw thrown;
            });
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(thrown, e);
        }
    }

    @Test
    public void makeKeepsTheInterruptOfItsCaller() {
        Thread.currentThread().interrupt();
        String made = new RouteCrew().make(() -> "made");
        assertTrue(Thread.interrupted());
        assertEquals("made", made);
    }

    @Test
    public void theLedgerAddsThreadSecondsPerLane() {
        RouteCrew crew = new RouteCrew();
        assertEquals("", crew.ledger());
        crew.enter("wave");
        assertEquals("wave 0.0+", crew.ledger());
        crew.leave("wave", System.nanoTime() - 20_000_000_000L, 3);
        assertSpent(60.0, crew.ledger(), "wave ");
        crew.enter("wave");
        crew.leave("wave", System.nanoTime() - 10_000_000_000L, 4);
        assertSpent(100.0, crew.ledger(), "wave ");
        crew.enter("swap");
        crew.enter("swap");
        crew.leave("swap", System.nanoTime() - 5_000_000_000L, 1);
        String[] lanes = crew.ledger().split(", ");
        assertEquals(2, lanes.length);
        assertSpent(100.0, lanes[0], "wave ");
        assertTrue(lanes[1], lanes[1].endsWith("+"));
        assertSpent(5.0, lanes[1].substring(0, lanes[1].length() - 1), "swap ");
    }

    private static void assertSpent(double seconds, String entry, String lane) {
        assertTrue(entry, entry.startsWith(lane));
        double spent = Double.parseDouble(entry.substring(lane.length()));
        assertTrue(entry, spent >= seconds && spent < seconds + 4.0);
    }
}

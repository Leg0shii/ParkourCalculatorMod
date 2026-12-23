package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.concurrent.LaneLedger;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import org.junit.Test;

import java.util.List;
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
        Thread child = crew.make("test", () -> new Thread(() -> { }, "child"));
        assertEquals(Thread.MIN_PRIORITY, child.getPriority());
        ThreadFactory pool = crew.make("test", Executors::defaultThreadFactory);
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
        crew.make("test", () -> {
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
            new RouteCrew().make("test", () -> {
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
        String made = new RouteCrew().make("test", () -> "made");
        assertTrue(Thread.interrupted());
        assertEquals("made", made);
    }

    @Test
    public void theLedgerCountsTheWorkOfEveryLaneAndItsChildren() throws Exception {
        RouteCrew crew = new RouteCrew();
        assertTrue(crew.ledger(), crew.ledger().startsWith("all 0.0 s"));
        Thread lane = crew.thread("pkc-route-swap", () -> {
            Thread child = new Thread(() -> burn(300L), "child");
            child.start();
            try {
                child.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        lane.start();
        lane.join(PATIENCE_MILLIS);
        crew.make("window", () -> {
            burn(100L);
            return null;
        });
        List<LaneLedger.Entry> entries = crew.running().ledger().entries();
        assertEquals(crew.ledger(), 2, entries.size());
        assertEquals("swap", entries.get(0).lane);
        assertEquals("window", entries.get(1).lane);
        assertTrue(crew.ledger(), entries.get(0).seconds() > 0.1 && entries.get(0).seconds() < 1.0);
        assertTrue(crew.ledger(), entries.get(1).seconds() > 0.02);
        assertTrue(crew.ledger(), entries.get(0).gigabytes() > 0.0);
    }

    private static void burn(long millis) {
        long until = System.nanoTime() + millis * 1_000_000L;
        long sum = 0L;
        while (System.nanoTime() < until) sum += new byte[1024].length;
        assertTrue(sum > 0L);
    }
}

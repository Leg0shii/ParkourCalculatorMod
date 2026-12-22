package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.RouteCrew.Rank;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class RouteCrewTest {

    private static final long PATIENCE_MILLIS = 4000L;
    private static final int SECOND_YIELDED = 3;
    private static final int REST_YIELDED = 1;

    private final CountDownLatch release = new CountDownLatch(1);
    private final List<Thread> started = new ArrayList<Thread>();

    @After
    public void endTheThreads() throws Exception {
        release.countDown();
        for (Thread t : started) {
            t.join(PATIENCE_MILLIS);
        }
        new RouteCrew(true);
    }

    @Test
    public void everyRankStartsAtNormalPriorityInItsOwnGroup() {
        RouteCrew crew = new RouteCrew(true);
        Thread lead = crew.thread(Rank.LEAD, "lead", () -> { });
        Thread second = crew.thread(Rank.SECOND, "second", () -> { });
        Thread rest = crew.thread(Rank.REST, "rest", () -> { });
        assertPriorities(Thread.NORM_PRIORITY, lead, second, rest);
        assertSame(Thread.currentThread().getThreadGroup(), lead.getThreadGroup());
        assertNotSame(lead.getThreadGroup(), second.getThreadGroup());
        assertNotSame(lead.getThreadGroup(), rest.getThreadGroup());
        assertNotSame(second.getThreadGroup(), rest.getThreadGroup());
        assertTrue(lead.isDaemon() && second.isDaemon() && rest.isDaemon());
        assertEquals("rest", rest.getName());
    }

    @Test
    public void yieldToLeadLowersRunningThreadsButNotTheLead() throws Exception {
        RouteCrew crew = new RouteCrew(true);
        Thread lead = running(crew, Rank.LEAD, "lead");
        Thread second = running(crew, Rank.SECOND, "second");
        Thread rest = running(crew, Rank.REST, "rest");
        Thread worker = running(crew, Rank.LEAD, "pkc-route-worker-0");
        assertPriorities(Thread.NORM_PRIORITY, lead, second, rest, worker);
        crew.yieldToLead();
        assertPriorities(Thread.NORM_PRIORITY, lead);
        assertPriorities(SECOND_YIELDED, second);
        assertPriorities(REST_YIELDED, rest, worker);
        crew.yieldToLead();
        assertPriorities(SECOND_YIELDED, second);
    }

    @Test
    public void yieldToLeadLowersLaterThreadsAndTheirChildrenButNotTheLead() throws Exception {
        RouteCrew crew = new RouteCrew(true);
        crew.yieldToLead();
        assertPriorities(Thread.NORM_PRIORITY, running(crew, Rank.LEAD, "lead"));
        assertPriorities(SECOND_YIELDED, running(crew, Rank.SECOND, "second"));
        assertPriorities(REST_YIELDED, running(crew, Rank.REST, "rest"));
        Thread child = crew.make(Rank.REST, () -> new Thread(() -> { }, "child"));
        assertPriorities(REST_YIELDED, child);
    }

    @Test
    public void aNewCrewRestoresThePriorities() throws Exception {
        RouteCrew old = new RouteCrew(true);
        old.yieldToLead();
        ThreadGroup group = old.thread(Rank.REST, "old", () -> { }).getThreadGroup();
        RouteCrew crew = new RouteCrew(true);
        Thread second = running(crew, Rank.SECOND, "second");
        Thread rest = running(crew, Rank.REST, "rest");
        assertSame(group, rest.getThreadGroup());
        assertPriorities(Thread.NORM_PRIORITY, second, rest);
        crew.yieldToLead();
        assertPriorities(SECOND_YIELDED, second);
        assertPriorities(REST_YIELDED, rest);
    }

    @Test
    public void makeRunsInTheRankAndPassesTheResultOn() {
        RouteCrew crew = new RouteCrew(true);
        ThreadGroup rest = crew.thread(Rank.REST, "rest", () -> { }).getThreadGroup();
        assertSame(rest, crew.make(Rank.REST, () -> Thread.currentThread().getThreadGroup()));
        assertNotSame(Thread.currentThread(), crew.make(Rank.LEAD, Thread::currentThread));
    }

    @Test
    public void makePassesExceptionsOn() {
        IllegalStateException thrown = new IllegalStateException("no lander");
        try {
            new RouteCrew(true).make(Rank.REST, () -> {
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
        String made = new RouteCrew(true).make(Rank.SECOND, () -> "made");
        assertTrue(Thread.interrupted());
        assertEquals("made", made);
    }

    @Test
    public void theLedgerAddsThreadSecondsPerLane() {
        RouteCrew crew = new RouteCrew(true);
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

    private static void assertPriorities(int priority, Thread... threads) {
        for (Thread t : threads) {
            assertEquals(t.getName(), priority, t.getPriority());
        }
    }

    private Thread running(RouteCrew crew, Rank rank, String name) throws Exception {
        CountDownLatch up = new CountDownLatch(1);
        Thread t = crew.thread(rank, name, () -> {
            up.countDown();
            try {
                release.await(PATIENCE_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        started.add(t);
        t.start();
        assertTrue(name, up.await(PATIENCE_MILLIS, TimeUnit.MILLISECONDS));
        assertFalse(name, Thread.currentThread() == t);
        return t;
    }
}

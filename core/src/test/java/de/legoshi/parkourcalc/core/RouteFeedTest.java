package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.routesearch.RouteGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class RouteFeedTest {

    private static final int CEILING = 100;
    private static final int THREADS = 8;
    private static final long PATIENCE_MILLIS = 4000L;
    private static final long FINISH_LIMIT_MILLIS = 7500L;
    private static final long LONG_QUIET_NANOS = 60_000_000_000L;
    private static final FastWorld WORLD = floor();
    private static final Checkpoint START = start();

    private final Map<List<InputRow>, Double> rates = Collections.synchronizedMap(new IdentityHashMap<List<InputRow>, Double>());
    private final List<Play> plays = Collections.synchronizedList(new ArrayList<Play>());
    private final List<Calm> calms = Collections.synchronizedList(new ArrayList<Calm>());
    private final List<String> stages = Collections.synchronizedList(new ArrayList<String>());
    private final CountDownLatch release = new CountDownLatch(1);
    private final RouteFeed feed = new RouteFeed(this::calmer, rows -> rates.get(rows),
            (name, from, before, after) -> stages.add(name + " " + before), THREADS, CEILING, System.nanoTime());

    @After
    public void endTheFeed() throws Exception {
        release.countDown();
        feed.stop(false);
        for (Calm c : new ArrayList<Calm>(calms)) {
            if (c.thread != null) {
                c.thread.join(PATIENCE_MILLIS);
            }
        }
    }

    @Test
    public void aRunThatIsOverEndsTheCalmThreadQuietly() throws Exception {
        final List<Throwable> thrown = Collections.synchronizedList(new ArrayList<Throwable>());
        final Thread[] calm = new Thread[1];
        final CountDownLatch asked = new CountDownLatch(1);
        RouteFeed late = new RouteFeed(n -> {
            calm[0] = Thread.currentThread();
            calm[0].setUncaughtExceptionHandler((t, e) -> thrown.add(e));
            asked.countDown();
            throw new CancellationException("over");
        }, rows -> 1.0, (name, from, before, after) -> { }, THREADS, CEILING, System.nanoTime());
        assertTrue(late.found(route(10, 100.0), "a"));
        assertTrue(asked.await(PATIENCE_MILLIS, TimeUnit.MILLISECONDS));
        calm[0].join(PATIENCE_MILLIS);
        assertFalse(calm[0].isAlive());
        assertEquals(Collections.emptyList(), thrown);
    }

    @Test
    public void aShorterRouteIsHandedOutWhileCalmingStillRuns() throws Exception {
        plays.add(c -> release.await(PATIENCE_MILLIS, TimeUnit.MILLISECONDS));
        List<InputRow> first = route(10, 100.0);
        List<InputRow> shorter = route(8, 200.0);
        assertTrue(feed.found(first, "a"));
        assertSame(first, feed.take().plain);
        awaitCalm(0);
        assertTrue(feed.found(shorter, "b"));
        assertEquals(8, feed.ticks());
        RouteFeed.Candidate c = feed.take();
        assertNotNull(c);
        assertSame(shorter, c.plain);
        assertTrue(c.choices.isEmpty());
        assertFalse(c.same);
        assertEquals("b", c.source);
        assertTrue(feed.calming());
        assertEquals(1, calms.size());
        assertEquals(1L, release.getCount());
    }

    @Test
    public void aShorterRouteCancelsTheRunningCalmAndItsLateResultIsDropped() throws Exception {
        List<InputRow> first = route(10, 100.0);
        List<InputRow> late = route(10, 1.0);
        List<InputRow> shorter = route(8, 200.0);
        plays.add(c -> {
            c.awaitCancel();
            c.choose(late);
        });
        feed.found(first, "a");
        Calm cut = awaitCalm(0);
        assertFalse(cut.cancelled());
        feed.found(shorter, "b");
        assertTrue(cut.cancelled());
        awaitCalm(1);
        await(() -> !feed.calming());
        assertTrue(stages.contains("first calm cut 10"));
        assertSame(shorter, feed.best());
        assertSame(shorter, feed.calmest());
        RouteFeed.Candidate c = feed.take();
        assertSame(shorter, c.plain);
        assertTrue(c.choices.isEmpty());
        assertNull(feed.take());
    }

    @Test
    public void theOwnPathIsCalmedAtItsLengthAndOnlyTheCalmerOneIsHandedOut() throws Exception {
        List<InputRow> own = route(CEILING, 100.0);
        List<InputRow> calmer = route(CEILING, 1.0);
        plays.add(c -> c.choose(calmer));
        assertFalse(feed.found(own, "yours"));
        assertTrue(feed.calms(own, "yours"));
        await(feed::waiting);
        RouteFeed.Candidate c = feed.take();
        assertTrue(c.same);
        assertSame(own, c.plain);
        assertSame(calmer, c.choices.get(0));
    }

    @Test
    public void theCalmPassKnowsTheRouteThatWasShownOneTickLonger() throws Exception {
        plays.add(Calm::awaitCancel);
        plays.add(Calm::awaitCancel);
        List<InputRow> first = route(9, 100.0);
        feed.found(first, "a");
        assertNull(awaitCalm(0).route.slower);
        feed.found(route(8, 200.0), "b");
        assertSame(first, awaitCalm(1).route.slower);
        feed.found(route(6, 200.0), "c");
        assertNull(awaitCalm(2).route.slower);
    }

    @Test
    public void aLongerOrEqualRouteNeverReplacesTheShownOne() {
        List<InputRow> shown = route(8, 200.0);
        assertFalse(feed.found(null, "none"));
        assertFalse(feed.found(new ArrayList<InputRow>(), "empty"));
        assertFalse(feed.found(route(CEILING, 1.0), "ceiling"));
        assertEquals(0, feed.ticks());
        assertTrue(feed.found(shown, "a"));
        assertSame(shown, feed.take().plain);
        assertFalse(feed.found(route(8, 1.0), "equal"));
        assertFalse(feed.found(route(9, 1.0), "longer"));
        List<InputRow> longer = route(9, 1.0);
        assertFalse(feed.offer(Collections.singletonList(longer), longer, "longer"));
        assertNull(feed.take());
        assertEquals(8, feed.ticks());
        assertSame(shown, feed.best());
        assertSame(shown, feed.calmest());
        assertEquals("a", feed.source());
    }

    @Test
    public void aChoiceOfEqualLengthReplacesOnlyWhenItTurnsLess() {
        List<InputRow> shown = route(8, 50.0);
        List<InputRow> calmer = route(8, 40.0);
        feed.found(shown, "a");
        feed.take();
        assertFalse(offer(route(8, 60.0), shown));
        assertFalse(feed.offer(Collections.<List<InputRow>>emptyList(), shown, "none"));
        assertNull(feed.take());
        assertTrue(offer(calmer, shown));
        assertSame(calmer, feed.calmest());
        RouteFeed.Candidate c = feed.take();
        assertSame(calmer, c.choices.get(0));
        assertSame(shown, c.plain);
        assertTrue(c.same);
        assertFalse(offer(route(8, 45.0), shown));
        assertFalse(offer(route(8, 40.0), shown));
        assertNull(feed.take());
        assertSame(calmer, feed.calmest());
        assertTrue(offer(route(8, 30.0), shown));
        assertEquals(8, feed.ticks());
    }

    @Test
    public void theCalmOfTheShownRouteIsHandedOut() throws Exception {
        List<InputRow> shown = route(8, 50.0);
        List<InputRow> calmer = route(8, 40.0);
        plays.add(c -> {
            release.await(PATIENCE_MILLIS, TimeUnit.MILLISECONDS);
            c.choose(calmer);
        });
        feed.found(shown, "a");
        assertFalse(feed.take().same);
        awaitCalm(0);
        release.countDown();
        await(() -> feed.calmest() == calmer);
        RouteFeed.Candidate c = feed.take();
        assertSame(calmer, c.choices.get(0));
        assertTrue(c.same);
        assertEquals(Math.max(1, THREADS / 4), calms.get(0).threads);
    }

    @Test
    public void aRefusedRouteFallsBackToTheLiveOne() throws Exception {
        List<InputRow> live = route(10, 100.0);
        List<InputRow> refused = route(7, 50.0);
        List<InputRow> next = route(9, 80.0);
        feed.found(live, "a");
        feed.take();
        await(() -> stages.contains("first calm kept 10"));
        plays.add(Calm::awaitCancel);
        plays.add(Calm::awaitCancel);
        feed.found(refused, "b");
        RouteFeed.Candidate c = feed.take();
        Calm running = awaitCalm(1);
        assertFalse(feed.refuse(c, null, "a"));
        assertFalse(feed.refuse(c, new ArrayList<InputRow>(), "a"));
        assertSame(refused, feed.best());
        assertTrue(feed.refuse(c, live, "a"));
        assertTrue(running.cancelled());
        assertEquals(10, feed.ticks());
        assertSame(live, feed.best());
        assertSame(live, feed.calmest());
        assertEquals("a", feed.source());
        assertNull(feed.take());
        assertFalse(feed.refuse(c, live, "a"));
        assertTrue(feed.found(next, "c"));
        assertSame(next, feed.take().plain);
    }

    @Test
    public void aRouteThatStaysShownIsCalmedAtTheEndInsteadOfTheShorterOne() throws Exception {
        List<InputRow> shown = route(10, 100.0);
        List<InputRow> shorter = route(8, 50.0);
        List<InputRow> calmer = route(10, 40.0);
        feed.found(shown, "a");
        assertSame(shown, feed.take().plain);
        awaitCalm(0);
        feed.found(shorter, "b");
        assertSame(shorter, feed.take().plain);
        feed.keeps(shown, "a");
        awaitCalm(1);
        plays.clear();
        for (int i = 0; i < 6; i++) {
            plays.add(c -> {
                if (feed.best() == shown) c.choose(calmer);
            });
        }
        feed.finish();
        assertEquals(10, feed.ticks());
        assertSame(shown, feed.best());
        assertSame(calmer, feed.calmest());
        RouteFeed.Candidate c = feed.take();
        assertTrue(c.same);
        assertSame(shown, c.plain);
        assertSame(calmer, c.choices.get(0));
    }

    @Test
    public void theKeptRouteIsForgottenOnceTheShorterOneIsShown() throws Exception {
        List<InputRow> shorter = route(8, 60.0);
        List<InputRow> shown = route(10, 100.0);
        feed.found(shown, "a");
        feed.take();
        feed.found(shorter, "b");
        feed.take();
        feed.keeps(shown, "a");
        feed.shown(8);
        feed.finish();
        assertEquals(8, feed.ticks());
        assertSame(shorter, feed.best());
    }

    @Test
    public void aNewShorterRouteEndsTheKeptOne() throws Exception {
        List<InputRow> shown = route(10, 100.0);
        List<InputRow> shorter = route(7, 50.0);
        feed.found(shown, "a");
        feed.take();
        feed.found(route(8, 60.0), "b");
        feed.take();
        feed.keeps(shown, "a");
        feed.found(shorter, "c");
        feed.take();
        feed.finish();
        assertEquals(7, feed.ticks());
        assertSame(shorter, feed.best());
    }

    @Test
    public void finishCutsACalmThatHangsAndKeepsItsResult() throws Exception {
        List<InputRow> shown = route(8, 50.0);
        List<InputRow> calmer = route(8, 40.0);
        plays.add(c -> { });
        plays.add(c -> {
            c.awaitCancel();
            c.choose(calmer);
        });
        feed.found(shown, "a");
        feed.take();
        awaitCalm(0);
        quietFor(LONG_QUIET_NANOS);
        feed.calmEndsAfter(1_000_000_000L);
        long began = System.nanoTime();
        feed.finish();
        long millis = (System.nanoTime() - began) / 1_000_000L;
        assertTrue("finish took " + millis + " ms", millis < FINISH_LIMIT_MILLIS);
        assertEquals(2, calms.size());
        assertTrue(calms.get(1).cancelled());
        assertFalse(calms.get(1).thread.isAlive());
        assertFalse(feed.calming());
        assertSame(calmer, feed.calmest());
        assertSame(calmer, feed.take().choices.get(0));
    }

    @Test
    public void aLongRouteFinishesItsCalmPassWhenTheSearchHasEnded() throws Exception {
        List<InputRow> shown = route(95, 500.0);
        List<InputRow> calmer = route(95, 400.0);
        plays.add(c -> { });
        plays.add(c -> { });
        plays.add(c -> {
            Thread.sleep(2500L);
            c.choose(calmer);
        });
        feed.found(shown, "a");
        feed.take();
        awaitCalm(0);
        quietFor(LONG_QUIET_NANOS);
        feed.finish();
        assertEquals(3, calms.size());
        assertFalse(calms.get(2).cancelled());
        assertSame(calmer, feed.calmest());
    }

    @Test
    public void aGainAfterFinishIsStillCalmed() throws Exception {
        List<InputRow> first = route(10, 100.0);
        List<InputRow> shorter = route(8, 50.0);
        List<InputRow> calmer = route(8, 40.0);
        feed.found(first, "a");
        feed.finish();
        int before = calms.size();
        assertEquals(3, before);
        assertTrue(feed.settled());
        assertFalse(calms.get(0).thread.isAlive());
        plays.addAll(Collections.<Play>nCopies(before, c -> { }));
        plays.add(c -> c.choose(calmer));
        assertTrue(feed.found(shorter, "b"));
        awaitCalm(before);
        feed.finish();
        assertTrue(feed.settled());
        assertSame(calmer, feed.calmest());
        RouteFeed.Candidate c = feed.take();
        assertSame(shorter, c.plain);
        assertSame(calmer, c.choices.get(0));
        assertFalse(c.same);
    }

    @Test
    public void stopEndsACalmThatHangsAndTheThread() throws Exception {
        plays.add(Calm::awaitCancel);
        feed.found(route(8, 50.0), "a");
        Calm running = awaitCalm(0);
        feed.stop(false);
        assertTrue(running.cancelled());
        running.thread.join(PATIENCE_MILLIS);
        assertFalse(running.thread.isAlive());
        assertFalse(feed.calming());
        assertEquals(1, calms.size());
        assertFalse(feed.found(route(6, 10.0), "late"));
        assertEquals(8, feed.ticks());
    }

    @Test
    public void stopEndsTheThreadThatWaitsForTheNextCalm() throws Exception {
        feed.found(route(8, 50.0), "a");
        Calm first = awaitCalm(0);
        await(() -> first.thread.getState() == Thread.State.TIMED_WAITING);
        feed.stop(false);
        first.thread.join(PATIENCE_MILLIS);
        assertFalse(first.thread.isAlive());
    }

    @Test
    public void aStopThatKeepsTheBestCalmsItOnceMoreWithEveryThread() throws Exception {
        List<InputRow> shown = route(8, 50.0);
        List<InputRow> calmer = route(8, 40.0);
        plays.add(Calm::awaitCancel);
        plays.add(c -> c.choose(calmer));
        feed.found(shown, "a");
        Calm running = awaitCalm(0);
        feed.stop(true);
        assertTrue(running.cancelled());
        running.thread.join(PATIENCE_MILLIS);
        assertFalse(running.thread.isAlive());
        assertEquals(2, calms.size());
        assertEquals(THREADS, calms.get(1).threads);
        assertSame(calmer, feed.calmest());
        assertSame(calmer, feed.take().choices.get(0));
    }

    @Test
    public void aSpareChoiceThatTurnsMoreThanTheShownRouteIsLeftOut() {
        List<InputRow> shown = route(8, 50.0);
        List<InputRow> rough = route(8, 70.0);
        List<InputRow> calmer = route(8, 40.0);
        List<InputRow> calmest = route(8, 30.0);
        feed.found(shown, "a");
        feed.take();
        assertTrue(feed.offer(Arrays.asList(calmer, rough, calmest), shown, "calm"));
        assertEquals(Arrays.asList(calmest, calmer), feed.take().choices);
        assertFalse(feed.offer(Collections.singletonList(rough), shown, "calm"));
    }

    @Test
    public void aCalmThatFailsTheReplayLeavesTheBarAtTheShownRoute() {
        List<InputRow> shown = route(8, 50.0);
        List<InputRow> failing = route(8, 20.0);
        List<InputRow> later = route(8, 40.0);
        feed.found(shown, "a");
        feed.take();
        assertTrue(offer(failing, shown));
        feed.verified(feed.take(), null);
        assertSame(shown, feed.calmest());
        assertFalse(offer(route(8, 55.0), shown));
        assertTrue(offer(later, shown));
        assertSame(later, feed.take().choices.get(0));
    }

    @Test
    public void theBarFollowsTheChoiceThatPassedTheReplay() {
        List<InputRow> shown = route(8, 50.0);
        List<InputRow> first = route(8, 20.0);
        List<InputRow> second = route(8, 40.0);
        feed.found(shown, "a");
        feed.take();
        feed.offer(Arrays.asList(first, second), shown, "calm");
        feed.verified(feed.take(), second);
        assertSame(second, feed.calmest());
        assertFalse(offer(route(8, 45.0), shown));
        assertTrue(offer(route(8, 30.0), shown));
    }

    private boolean offer(List<InputRow> choice, List<InputRow> rows) {
        return feed.offer(Collections.singletonList(choice), rows, "calm");
    }

    private List<InputRow> route(int ticks, double rate) {
        List<InputRow> rows = new ArrayList<InputRow>();
        for (int i = 0; i < ticks; i++) {
            rows.add(new InputRow());
        }
        rates.put(rows, rate);
        return rows;
    }

    private void quietFor(long nanos) throws Exception {
        Field gained = RouteFeed.class.getDeclaredField("gainedAt");
        gained.setAccessible(true);
        synchronized (feed) {
            gained.setLong(feed, System.nanoTime() - nanos);
        }
    }

    private Calm awaitCalm(int index) throws InterruptedException {
        await(() -> calms.size() > index && calms.get(index).thread != null);
        return calms.get(index);
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        long end = System.nanoTime() + PATIENCE_MILLIS * 1_000_000L;
        while (!done.getAsBoolean()) {
            assertTrue("waited too long", System.nanoTime() < end);
            Thread.sleep(1L);
        }
    }

    private WaveRoute calmer(int threads) {
        Calm calm = new Calm(threads);
        synchronized (calms) {
            calm.play = calms.size() < plays.size() ? plays.get(calms.size()) : c -> { };
            calms.add(calm);
        }
        return calm.route;
    }

    private interface Play {
        void run(Calm calm) throws InterruptedException;
    }

    private static final class Calm implements RouteGoal {
        final int threads;
        final WaveRoute route = new WaveRoute(WORLD, START, this, null, null);
        Play play;
        volatile Thread thread;

        Calm(int threads) {
            this.threads = threads;
        }

        @Override
        public AABB region() {
            if (thread == null) {
                thread = Thread.currentThread();
                try {
                    play.run(this);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return new AABB(new Vec3dCore(0, 0, 0), new Vec3dCore(1, 1, 1));
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return false;
        }

        void choose(List<InputRow> rows) {
            route.calmChoices = Collections.singletonList(rows);
        }

        void awaitCancel() throws InterruptedException {
            long end = System.nanoTime() + 2L * PATIENCE_MILLIS * 1_000_000L;
            while (!cancelled() && System.nanoTime() < end) {
                Thread.sleep(1L);
            }
        }

        boolean cancelled() {
            WaveRoute probe = route.tune(config -> {
                throw new IllegalStateException();
            });
            try {
                return probe.run(2, 1, 1L) == null;
            } catch (Exception alive) {
                return false;
            }
        }
    }

    private static Checkpoint start() {
        FastSimulator sim = new FastSimulator(new Movement189(WORLD));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(0f);
        sim.resetToStart();
        return sim.saveCheckpoint();
    }

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-2, 0, -2, 2, 4, 2);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                world.set(x, 0, z, stone);
            }
        }
        return world;
    }
}

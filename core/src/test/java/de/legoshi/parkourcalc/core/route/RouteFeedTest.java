package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.smooth.WaveRoute;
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
    private final List<String> stages = Collections.synchronizedList(new ArrayList<String>());
    private final CountDownLatch release = new CountDownLatch(1);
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

    private List<InputRow> route(int ticks, double rate) {
        List<InputRow> rows = new ArrayList<InputRow>();
        for (int i = 0; i < ticks; i++) {
            rows.add(new InputRow());
        }
        rates.put(rows, rate);
        return rows;
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        long end = System.nanoTime() + PATIENCE_MILLIS * 1_000_000L;
        while (!done.getAsBoolean()) {
            assertTrue("waited too long", System.nanoTime() < end);
            Thread.sleep(1L);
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

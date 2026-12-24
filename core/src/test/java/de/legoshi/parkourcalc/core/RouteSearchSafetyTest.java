package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.Cell;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.World;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteBound;
import de.legoshi.parkourcalc.core.routesearch.RouteCompressor;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.routesearch.RouteShortener;
import de.legoshi.parkourcalc.core.routesearch.StagedRoute;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class RouteSearchSafetyTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});

    @Test
    public void aWorkerThatDiesBeforeTheFirstRouteEndsTheRun() throws Exception {
        Rig rig = new Rig(20);
        rig.controller.setTuning(c -> {
            if (Thread.currentThread().getName().equals("pkc-route-search")) throw new OutOfMemoryError("injected");
        });
        rig.controller.search();
        rig.poll(60.0);
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertTrue(rig.controller.failure(), rig.controller.failure().contains("injected"));
    }

    @Test
    public void movingTheStartStopsTheSearch() throws Exception {
        Rig rig = new Rig(3);
        rig.controller.search();
        rig.poll(0.2);
        assertTrue(rig.controller.isRunning());
        rig.raw.setStartPosition(new Vec3dCore(-0.8, 2.0, -0.8));
        rig.stopsBecauseOfTheChange();
    }

    @Test
    public void theShownTimeRunsWhileNoRouteIsFound() throws Exception {
        Rig rig = new Rig(3);
        long pressed = System.nanoTime();
        rig.controller.search();
        rig.poll(1.5);
        double real = (System.nanoTime() - pressed) / 1.0e9;
        assertTrue(rig.controller.isRunning());
        assertEquals(real, rig.controller.elapsedSeconds(), 0.5);
        rig.controller.cancel();
        rig.poll(20.0);
    }

    @Test
    public void changingTheEndConstraintsStopsTheSearch() throws Exception {
        Rig rig = new Rig(3);
        rig.controller.search();
        rig.poll(0.2);
        assertTrue(rig.controller.isRunning());
        rig.state.setFootprint(rig.controller.endIndex(), 8.0, 9.0, -1.0, 1.0, 1.0);
        rig.stopsBecauseOfTheChange();
    }

    @Test
    public void changingABlockOverrideStopsTheSearch() throws Exception {
        Rig rig = new Rig(3);
        rig.controller.search();
        rig.poll(0.2);
        assertTrue(rig.controller.isRunning());
        rig.inputs.getBlockOverrides().add(new BlockOverride(1, BlockOverride.NO_END, 6, 1, 0, "minecraft:stone", "minecraft:air"));
        rig.stopsBecauseOfTheChange();
    }

    @Test
    public void recalculateLooksForAWayBackOntoTheRowsAfterTheEnd() throws Exception {
        Rig rig = new Rig(3);
        rig.replays = true;
        rig.state.setFootprint(rig.controller.endIndex(), 2.8, 5.2, -0.2, 2.2, 3.0);
        rig.controller.search();
        rig.pollUntil(20.0, () -> rig.inputs.size() > 4);
        rig.controller.cancel();
        rig.poll(20.0);
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        int landing = rig.inputs.size() - 1;
        for (int i = 0; i < 4; i++) rig.inputs.getRows().add(new InputRow());
        rig.controller.recalculate(3, landing - 1);
        rig.pollUntil(20.0, () -> rig.controller.stageTimeline().contains("back off"));
        rig.controller.cancel();
        rig.poll(20.0);
        assertTrue(rig.controller.stageTimeline() + rig.controller.failure(), rig.controller.stageTimeline().contains("back off"));
    }

    @Test
    public void lanesNeverTouchTheSimulatorOfTheGame() throws Exception {
        Rig rig = new Rig(20);
        rig.controller.search();
        rig.poll(2.0);
        assertTrue(rig.controller.isRunning());
        rig.controller.cancel();
        rig.poll(60.0);
        assertFalse(rig.controller.isRunning());
        assertEquals(Collections.emptySet(), rig.foreign);
    }

    @Test
    public void manyPressesLeaveNeitherMemoryNorThreadsBehind() throws Exception {
        Rig rig = new Rig(20);
        long first = 0L;
        long last = 0L;
        for (int press = 0; press < 8; press++) {
            rig.controller.search();
            rig.poll(1.0);
            assertTrue(rig.controller.isRunning());
            WeakReference<RouteSearch> search = new WeakReference<RouteSearch>(rig.controller.lastSearch());
            assertNotNull(rig.controller.lastSearch());
            rig.controller.cancel();
            rig.poll(10.0);
            assertFalse(rig.controller.isRunning());
            for (int i = 0; i < 200 && routeThreads() > 0; i++) Thread.sleep(20L);
            assertEquals(0, routeThreads());
            rig.controller.poll();
            last = liveBytes();
            assertNull("press " + press, search.get());
            assertEquals(Collections.emptyList(), searchesHeldBy(rig.controller));
            if (press == 1) first = last;
        }
        assertTrue(first + " to " + last, last - first < 8L << 20);
    }

    private static List<String> searchesHeldBy(RouteSearchController controller) throws IllegalAccessException {
        List<Class<?>> large = Arrays.<Class<?>>asList(PlanSearch.class, WaveRoute.class, StagedRoute.class, RouteSearch.class, RouteShortener.class, RouteCompressor.class, RouteBound.class);
        List<String> out = new ArrayList<String>();
        for (Field field : RouteSearchController.class.getDeclaredFields()) {
            field.setAccessible(true);
            if (large.contains(field.getType()) && field.get(controller) != null) {
                out.add(field.getName());
            }
        }
        return out;
    }

    @Test
    public void aFullHeapStopsTheSearch() throws Exception {
        Rig rig = new Rig(20);
        rig.controller.setHeapShare(() -> 0.95);
        rig.controller.search();
        rig.poll(10.0);
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("Stopped: the game is almost out of memory", rig.controller.failure());
        rig.controller.setHeapShare(() -> 0.5);
        rig.controller.search();
        rig.poll(1.0);
        assertTrue(rig.controller.isRunning());
        rig.controller.cancel();
        rig.poll(10.0);
        assertEquals("Stopped", rig.controller.failure());
    }

    @Test
    public void aFillingHeapStopsTheBeamsBeforeTheLongSearch() throws Exception {
        Rig rig = new Rig(20);
        double[] share = {0.5};
        rig.controller.setHeapShare(() -> share[0]);
        rig.controller.search();
        rig.pollUntil(20.0, rig.controller::chainRuns);
        assertTrue(rig.controller.chainRuns());
        share[0] = 0.95;
        rig.pollUntil(5.0, rig.controller::beamsStopped);
        assertTrue(rig.controller.beamsStopped());
        rig.poll(1.5);
        assertTrue(String.valueOf(rig.controller.failure()), rig.controller.isRunning());
        assertTrue(rig.controller.chainRuns());
        share[0] = 0.96;
        rig.pollUntil(20.0, () -> !rig.controller.chainRuns());
        assertFalse(rig.controller.chainRuns());
        rig.controller.cancel();
        rig.poll(10.0);
        assertFalse(rig.controller.isRunning());
    }

    @Test
    public void theLongSearchKeepsRunningWhileTheStoppedBeamsLetGoOfTheHeap() throws Exception {
        Rig rig = new Rig(20);
        double[] share = {0.5};
        rig.controller.setHeapShare(() -> share[0]);
        rig.controller.search();
        rig.pollUntil(20.0, rig.controller::chainRuns);
        share[0] = 0.8;
        rig.pollUntil(5.0, rig.controller::beamsStopped);
        assertTrue(rig.controller.beamsStopped());
        share[0] = 0.88;
        rig.poll(4.5);
        assertTrue(String.valueOf(rig.controller.failure()), rig.controller.chainRuns());
        share[0] = 0.89;
        rig.pollUntil(20.0, () -> !rig.controller.chainRuns());
        assertFalse(rig.controller.chainRuns());
        rig.controller.cancel();
        rig.poll(10.0);
        assertFalse(rig.controller.isRunning());
    }

    @Test
    public void aStoppedWaveSearchDoesNotStartItsNextLayer() throws Exception {
        FastWorld world = new FastWorld(-8, 0, -8, 24, 12, 8);
        Rig.fill(world, -4, 0, -4, 20, 0, 4);
        FastPlayer start = new FastPlayer();
        start.posX = 0.5;
        start.posY = 1.0;
        start.posZ = 0.5;
        start.onGround = true;
        WaveSearch.Result three = wave(world, start, 3, 12);
        WaveSearch.Result stopped = wave(world, start, 12, 3);
        assertEquals("time", stopped.end);
        assertFalse(stopped.found);
        assertTrue(three.sims > 0L);
        assertEquals(three.sims, stopped.sims);
    }

    private static WaveSearch.Result wave(FastWorld world, FastPlayer start, int ticks, int stopAt) throws Exception {
        WaveSearch.Config config = new WaveSearch.Config();
        config.threads = 2;
        config.maxTicks = ticks;
        final WaveSearch[] search = new WaveSearch[1];
        config.listener = (depth, size) -> {
            if (depth == stopAt) search[0].cancel();
        };
        search[0] = new WaveSearch(world, start, p -> false, new double[]{18.0, 19.0, 0.0, 1.0, 1.0}, config);
        return search[0].run(30_000_000_000L);
    }

    private static int routeThreads() {
        int n = 0;
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().startsWith("pkc-route") && !t.getName().startsWith("pkc-route-helper-")) n++;
        return n;
    }

    private static long liveBytes() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(30L);
        }
        return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
    }

    @Test
    public void aGoalFarOutsideTheWorldIsRefusedAtOnce() {
        Rig rig = new Rig(3);
        rig.state.setFootprint(rig.controller.endIndex(), 1.0e6, 1.0e6 + 1.0, 0.0, 1.0, 1.0);
        rig.controller.search();
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("The goal is too far away for one search", rig.controller.failure());
    }

    @Test
    public void theSnapshotReachesPastAWallThatIsOpenOnOneSide() {
        Vec3dCore from = new Vec3dCore(0.5, 1.0, 0.5);
        double inf = Double.POSITIVE_INFINITY;
        int side = FastRoute.WIDE_MARGIN;
        int below = FastRoute.WIDE_BELOW;
        AABB east = new AABB(new Vec3dCore(30.0, -inf, -inf), new Vec3dCore(inf, inf, inf));
        assertArrayEquals(new int[]{-side, 1 - below, -side, 30 + side, 17, side}, FastRoute.box(from, east));
        AABB west = new AABB(new Vec3dCore(-inf, -inf, -inf), new Vec3dCore(-30.0, inf, inf));
        assertArrayEquals(new int[]{-30 - side, 1 - below, -side, side, 17, side}, FastRoute.box(from, west));
        assertNotNull(FastRoute.box(from, new AABB(new Vec3dCore(300.0, 1.0, 300.0), new Vec3dCore(301.0, 1.0, 301.0))));
        assertNull(FastRoute.box(from, new AABB(new Vec3dCore(0.0, 1.0e6, 0.0), new Vec3dCore(1.0, 1.0e6, 1.0))));
    }

    @Test
    public void aThrowingSimulatorLeavesNoSearchThreadsBehind() throws Exception {
        World world = new World().add(Cell.SOLID, -10, -1, -10, 40, 0, 10);
        MediumWorldFakeSimulator sim = new MediumWorldFakeSimulator(world);
        sim.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        ConstraintGoal goal = new ConstraintGoal(Arrays.asList(Constraint.range(Constraint.Field.X, 30.0, 31.0, true, true),
                Constraint.range(Constraint.Field.Z, 0.0, 1.0, true, true)), 0.0);
        RouteSearch search = new RouteSearch(sim, sim.saveCheckpoint(), 0, new InputRow(), goal, new RouteSearchConfig(),
                RouteSearch.Patches.NONE);
        int before = searchWorkers();
        search.setWorkers(Arrays.asList(throwing(world), throwing(world), throwing(world)));
        boolean thrown = false;
        try {
            search.run(5_000_000_000L);
        } catch (RuntimeException e) {
            thrown = true;
        }
        assertTrue(thrown);
        assertEquals(RouteSearch.Status.CANCELLED, search.status());
        for (int i = 0; i < 100 && searchWorkers() > before; i++) Thread.sleep(20L);
        assertTrue(searchWorkers() <= before);
    }

    private static int searchWorkers() {
        int n = 0;
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().startsWith("pkc-route-worker")) n++;
        return n;
    }

    private static Simulator throwing(World world) {
        final Simulator inner = new MediumWorldFakeSimulator(world);
        final int[] ticks = {0};
        return proxy(inner, m -> {
            if (m.getName().equals("tick") && ++ticks[0] > 500) throw new IllegalStateException("boom");
        });
    }

    private interface Watch {
        void called(Method m);
    }

    private static Simulator proxy(final Simulator inner, final Watch watch) {
        return (Simulator) Proxy.newProxyInstance(RouteSearchSafetyTest.class.getClassLoader(), new Class<?>[]{Simulator.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object self, Method m, Object[] args) throws Throwable {
                        watch.called(m);
                        try {
                            return m.invoke(inner, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    }
                });
    }

    private static final class Rig {
        final FastSimulator raw;
        final InputData inputs = new InputData();
        final AngleSolverState state = new AngleSolverState();
        final Set<String> foreign = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
        final RouteSearchController controller;
        boolean replays;

        Rig(int lead) {
            FastWorld world = new FastWorld(-8, 0, -12, 24, 24, 12);
            fill(world, -2, 1, -2, 1, 1, 2);
            fill(world, 3, 1, 0, 4, 2, 1);
            fill(world, 14, 0, -1, 14, 0, 0);
            raw = new FastSimulator(new Movement189(world.copy()));
            for (int i = 0; i < lead; i++) inputs.getRows().add(new InputRow());
            raw.setStartPosition(new Vec3dCore(0.5, 2.0, 0.5));
            raw.setStartVelocity(Vec3dCore.ZERO);
            raw.setStartYaw(0.0F);
            raw.resetToStart();
            final Checkpoint[] path = new Checkpoint[lead + 1];
            path[0] = raw.saveCheckpoint();
            for (int i = 0; i < lead; i++) {
                raw.applyInput(inputs.get(i));
                raw.tick();
                path[i + 1] = raw.saveCheckpoint();
            }
            final Thread game = Thread.currentThread();
            Simulator sim = proxy(raw, m -> {
                if (Thread.currentThread() != game) foreign.add(m.getName() + " on " + Thread.currentThread().getName());
            });
            controller = new RouteSearchController(inputs, state, sim, new ArrayWorldAccess(world, raw),
                    r -> replays ? replayed(r) : r >= 0 && r < path.length ? path[r] : null, () -> { }, r -> { });
            controller.setFastThreads(3);
            controller.setQuiet(true);
            controller.addEnd();
            state.setFootprint(controller.endIndex(), 14.2, 15.3, -1.3, 1.3, 1.0);
        }

        private Checkpoint replayed(int rows) {
            raw.resetToStart();
            for (int i = 0; i < rows; i++) {
                raw.applyInput(inputs.get(i));
                raw.tick();
            }
            return raw.saveCheckpoint();
        }

        void poll(double seconds) throws InterruptedException {
            pollUntil(seconds, () -> false);
        }

        void pollUntil(double seconds, java.util.function.BooleanSupplier done) throws InterruptedException {
            long until = System.nanoTime() + (long) (seconds * 1.0e9);
            while (controller.isRunning() && !done.getAsBoolean() && System.nanoTime() < until) {
                controller.poll();
                Thread.sleep(5L);
            }
        }

        void stopsBecauseOfTheChange() throws InterruptedException {
            poll(60.0);
            assertEquals(RouteSearchController.Phase.FAILED, controller.phase());
            assertEquals("Stopped: the TAS changed", controller.failure());
        }

        private static void fill(FastWorld w, int x0, int y0, int z0, int x1, int y1, int z1) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    for (int x = x0; x <= x1; x++) w.set(x, y, z, STONE);
                }
            }
        }
    }
}

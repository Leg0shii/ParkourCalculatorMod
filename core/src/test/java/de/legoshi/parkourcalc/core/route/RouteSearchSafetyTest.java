package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.Cell;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.World;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RoutePatches;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import de.legoshi.parkourcalc.core.route.near.RouteBound;
import de.legoshi.parkourcalc.core.route.smooth.WaveRoute;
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
        assertEquals(RouteSearch.Phase.FAILED, rig.controller.phase());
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
        final RouteSearch controller;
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
            controller = new RouteSearch(inputs, state, sim, new ArrayWorldAccess(world, raw),
                    r -> replays ? replayed(r) : r >= 0 && r < path.length ? path[r] : null, () -> { }, r -> { });
            controller.setFastThreads(3);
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
            assertEquals(RouteSearch.Phase.FAILED, controller.phase());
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

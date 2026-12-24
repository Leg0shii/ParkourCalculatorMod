package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RoutePairTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int IDLE = 4;
    private static final long STUCK_MILLIS = 60_000L;

    private final InputData inputs = new InputData();
    private final AngleSolverState state = new AngleSolverState();
    private final FastWorld world = new FastWorld(-22, -10, -22, 30, 20, 22);
    private FastSimulator game;
    private RouteSearchController controller;
    private long usualNanos;

    @Before
    public void aBlockBetweenTwoFloors() throws ReflectiveOperationException {
        usualNanos = RouteJoint.fewerNanos;
        RouteJoint.fewerNanos = 20_000_000_000L;
        for (int x = -6; x <= 4; x++) for (int z = -1; z <= 1; z++) world.set(x, -1, z, STONE);
        for (int x = 8; x <= 10; x++) for (int z = -1; z <= 1; z++) world.set(x, -1, z, STONE);
        for (int x = 9; x <= 14; x++) for (int z = 6; z <= 18; z++) world.set(x, -1, z, STONE);
        game = new FastSimulator(Movement189.on(world));
        game.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
        game.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        game.setStartYaw(-90.0F);
        game.resetToStart();
        for (int i = 0; i < IDLE; i++) inputs.getRows().add(new InputRow());
        controller = new RouteSearchController(inputs, state, game, new ArrayWorldAccess(world, game), this::checkpointAt, () -> { }, t -> { });
        controller.setFastThreads(3);
        Field here = RouteSearchController.class.getDeclaredField("remoteOff");
        here.setAccessible(true);
        here.setBoolean(controller, true);
    }

    @After
    public void switchBack() {
        RouteJoint.fewer = Boolean.getBoolean("pkc.route.jointFewer");
        RouteJoint.fewerNanos = usualNanos;
    }

    private Checkpoint checkpointAt(int index) {
        game.resetToStart();
        for (int i = 0; i < index; i++) {
            game.applyInput(inputs.get(i));
            game.tick();
        }
        return game.saveCheckpoint();
    }

    private void press(double x0, double x1, double z0, double z1) {
        begin(x0, x1, z0, z1);
        finish();
    }

    private void begin(double x0, double x1, double z0, double z1) {
        controller.addNextEnd();
        int end = controller.endIndex();
        state.setFootprint(end, x0, x1, z0, z1, 0.0);
        int from = end > 0 && controller.isBlankLanding(end - 1) ? end - 1 : end;
        controller.searchSpan(from, end - 1);
    }

    private void finish() {
        long until = System.currentTimeMillis() + STUCK_MILLIS;
        while (System.currentTimeMillis() < until && controller.isRunning()) {
            controller.poll();
            Thread.yield();
        }
        controller.poll();
        assertEquals(controller.failure(), RouteSearchController.Phase.FOUND, controller.phase());
    }

    private Vec3dCore at(int row) {
        checkpointAt(row);
        return game.getCurrentPosition();
    }

    @Test
    public void aSecondRouteMayBeginInsideTheFirst() {
        RouteJoint.fewer = true;
        press(7.7, 11.3, -1.3, 2.3);
        int first = inputs.size() - 1 - IDLE;
        press(9.0, 10.0, 12.0, 13.0);
        assertEquals("joint", controller.liveSource());
        Vec3dCore middle = at(IDLE + first);
        assertTrue(middle.toString(), middle.x > 7.7 && middle.x < 11.3 && middle.z > -1.3 && middle.z < 2.3);
        Vec3dCore end = at(inputs.size() - 1);
        assertTrue(end.toString(), end.x > 8.7 && end.x < 10.3 && end.z > 11.7 && end.z < 13.3);
        press(12.0, 13.0, 17.0, 18.0);
        end = at(inputs.size() - 1);
        assertTrue(end.toString(), end.x > 11.7 && end.x < 13.3 && end.z > 16.7 && end.z < 18.3);
    }

    @Test
    public void stoppingWhileBothAreSearchedKeepsTheSecondRoute() {
        RouteJoint.fewer = true;
        press(7.7, 11.3, -1.3, 2.3);
        for (long wait : new long[]{0L, 300L, 900L, 2500L}) {
            int rows = inputs.size();
            begin(9.0, 10.0, 12.0, 13.0);
            long shown = 0L;
            while (controller.isRunning() && (shown == 0L || System.nanoTime() - shown < wait * 1_000_000L)) {
                controller.poll();
                if (shown == 0L && inputs.size() > rows + 2) shown = System.nanoTime();
                Thread.yield();
            }
            controller.cancel();
            finish();
            Vec3dCore end = at(inputs.size() - 1);
            assertTrue(wait + " " + end, end.x > 8.7 && end.x < 10.3 && end.z > 11.7 && end.z < 13.3);
            while (inputs.size() > rows) inputs.getRows().remove(inputs.size() - 1);
            state.clearConstraintsInRange(0, rows + 1);
            controller.onDocumentReplaced();
        }
    }
}

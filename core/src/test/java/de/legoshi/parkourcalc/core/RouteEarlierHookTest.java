package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class RouteEarlierHookTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int LEAD = 12;

    private final InputData inputs = new InputData();
    private final AngleSolverState state = new AngleSolverState();
    private RouteSearchController controller;

    @Before
    public void aJumpBehindIdleRows() {
        FastWorld world = new FastWorld(-8, 0, -12, 24, 24, 12);
        for (int x = -2; x <= 3; x++) {
            world.set(x, 1, 0, STONE);
        }
        world.set(7, 1, 0, STONE);
        FastSimulator game = new FastSimulator(new Movement189(world.copy()));
        for (int i = 0; i < LEAD; i++) {
            inputs.getRows().add(new InputRow());
        }
        game.setStartPosition(new Vec3dCore(0.5, 2.0, 0.5));
        game.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        game.setStartYaw(0.0F);
        game.resetToStart();
        Checkpoint[] path = new Checkpoint[LEAD + 1];
        path[0] = game.saveCheckpoint();
        for (int i = 0; i < LEAD; i++) {
            game.applyInput(inputs.get(i));
            game.tick();
            path[i + 1] = game.saveCheckpoint();
        }
        controller = new RouteSearchController(inputs, state, game, new ArrayWorldAccess(world, game),
                r -> r >= 0 && r < path.length ? path[r] : null, () -> { }, r -> { });
        controller.setFastThreads(3);
        controller.setQuiet(true);
        controller.addEnd();
        state.setFootprint(controller.endIndex(), 6.7, 8.3, -0.3, 1.3, 2.0);
    }

    private void poll(boolean untilNote) {
        long until = System.nanoTime() + 40_000_000_000L;
        while (System.nanoTime() < until && (controller.isRunning() || untilNote && !controller.earlierNote().startsWith("arrives"))) {
            controller.poll();
            try {
                Thread.sleep(5L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @Test
    public void aFoundRouteAsksForAnEarlierStartAndTheRowsStay() {
        controller.setEarlier(true);
        controller.search();
        poll(false);
        assertEquals(RouteSearchController.Phase.FOUND, controller.phase());
        int size = inputs.size();
        poll(true);
        assertTrue(controller.earlierNote(), controller.earlierNote().startsWith("arrives "));
        assertEquals(size, inputs.size());
        for (int i = 0; i < LEAD; i++) {
            assertFalse(inputs.get(i).isKeyActive(InputRow.Key.W));
        }
    }

    @Test
    public void withoutTheSwitchNothingStarts() {
        controller.search();
        poll(false);
        controller.poll();
        assertEquals("", controller.earlierNote());
    }
}

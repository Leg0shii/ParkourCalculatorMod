package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Assume;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteOwnProcessTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final boolean COMPILED = Boolean.getBoolean("pkc.route.helperCompiledExpected");

    private final InputData inputs = new InputData();
    private FastSimulator game;

    private static FastWorld course(MovementRules rules) {
        FastWorld world = new FastWorld(-12, -10, -12, 30, 20, 12).play(rules);
        for (int x = -4; x <= 15; x++) {
            for (int z = -4; z <= 4; z++) {
                if (x < 3 || x > 5) world.set(x, -1, z, STONE);
            }
        }
        for (int y = 0; y < 3; y++) {
            for (int z = -4; z <= 1; z++) world.set(9, y, z, STONE);
        }
        return world;
    }

    private Checkpoint checkpointAt(int index) {
        game.resetToStart();
        for (int i = 0; i < index; i++) {
            game.applyInput(inputs.get(i));
            game.tick();
        }
        return game.saveCheckpoint();
    }

    @Test
    public void aPressOnTheOldRulesIsSearchedOutsideAndItsRouteHolds() throws InterruptedException {
        press(MovementRules.V1_8_9);
    }

    @Test
    public void aPressOnTheRulesOfTheMiddleVersionsIsSearchedOutsideAndItsRouteHolds() throws InterruptedException {
        press(MovementRules.V1_12_2);
    }

    @Test
    public void aPressOnTheNewestRulesIsSearchedOutsideAndItsRouteHolds() throws InterruptedException {
        press(MovementRules.V26_3);
    }

    private void press(MovementRules rules) throws InterruptedException {
        Assume.assumeTrue(RouteHelper.ON);
        FastWorld world = course(rules);
        game = new FastSimulator(Movement189.on(world));
        game.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
        game.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        game.setStartYaw(-90.0F);
        game.resetToStart();
        inputs.getRows().add(new InputRow());
        AngleSolverState state = new AngleSolverState();
        ArrayWorldAccess blocks = new ArrayWorldAccess(world, game) {
            @Override
            public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
                return super.snapshotFastWorld(x0, y0, z0, x1, y1, z1, patches).play(rules);
            }
        };
        RouteSearchController controller = new RouteSearchController(inputs, state, game, blocks,
                this::checkpointAt, () -> { }, t -> { });
        state.setFootprint(controller.addEnd(), 11.0, 12.0, -0.9, 0.9);
        long late = System.currentTimeMillis() + 60_000L;
        while (!RouteHelper.isReady() && System.currentTimeMillis() < late) {
            controller.windowShown(false);
            Thread.sleep(20L);
        }
        assertTrue(RouteHelper.isReady());
        assertEquals(COMPILED, RouteHelper.isCompiled());
        controller.search();
        boolean outside = false;
        while (controller.isRunning() && System.currentTimeMillis() < late) {
            controller.poll();
            outside |= controller.searchesOutside();
            if (controller.improvingTicks() > 0) controller.cancel();
            Thread.sleep(2L);
        }
        assertEquals(controller.failure(), RouteSearchController.Phase.FOUND, controller.phase());
        assertTrue(outside);
        checkpointAt(inputs.size() - 1);
        assertTrue(game.getCurrentPosition().x >= 11.0 && game.getCurrentPosition().x <= 12.0);
    }
}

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
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteOtherVersionTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final long STUCK_MILLIS = 60_000L;

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-12, -10, -12, 30, 20, 12).play(MovementRules.V1_12_2);
        for (int x = -10; x <= 20; x++) {
            for (int z = -8; z <= 8; z++) world.set(x, -1, z, STONE);
        }
        return world;
    }

    private static final class Rig {
        final InputData inputs = new InputData();
        final AngleSolverState state = new AngleSolverState();
        final FastSimulator game;
        final RouteSearchController controller;

        Rig(FastWorld world, FastSimulator game, final int hiddenX) {
            this.game = game;
            game.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
            game.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
            game.setStartYaw(-90.0F);
            game.resetToStart();
            ArrayWorldAccess mc = new ArrayWorldAccess(world, game) {
                @Override
                public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
                    FastWorld out = super.snapshotFastWorld(x0, y0, z0, x1, y1, z1, patches).play(MovementRules.V1_12_2);
                    for (int y = 0; y < 2; y++) {
                        for (int z = -8; z <= 8; z++) {
                            if (out.contains(hiddenX, y, z)) out.set(hiddenX, y, z, BlockKind.EMPTY);
                        }
                    }
                    return out;
                }
            };
            inputs.getRows().add(new InputRow());
            controller = new RouteSearchController(inputs, state, game, mc, this::checkpointAt, () -> { }, t -> { });
            controller.setQuiet(true);
        }

        Checkpoint checkpointAt(int index) {
            game.resetToStart();
            for (int i = 0; i < index; i++) {
                game.applyInput(inputs.get(i));
                game.tick();
            }
            return game.saveCheckpoint();
        }

        void press(double x0, double x1) {
            state.setFootprint(controller.addEnd(), x0, x1, -0.9, 0.9);
            controller.search();
            long until = System.currentTimeMillis() + STUCK_MILLIS;
            while (controller.isRunning() && System.currentTimeMillis() < until) {
                controller.poll();
                if (controller.improvingTicks() > 0) controller.cancel();
                Thread.yield();
            }
            assertFalse(controller.isRunning());
        }

        Vec3dCore end() {
            checkpointAt(inputs.size() - 1);
            return game.getCurrentPosition();
        }
    }

    @Test
    public void aGameThatMovesLikeTheModelIsSearchedWithTheModel() {
        FastWorld world = floor();
        Rig rig = new Rig(world, new FastSimulator(Movement189.on(world)), 30);
        rig.press(5.0, 7.0);
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        assertTrue(rig.controller.usesFastModel());
        assertTrue(rig.end().x >= 5.0 && rig.end().x <= 7.0);
    }

    @Test
    public void aGameThatMovesDifferentlyIsSearchedInTheGame() {
        FastWorld world = floor();
        Rig rig = new Rig(world, new FastSimulator(Movement189.on(floor().play(MovementRules.V26_3))), 30);
        rig.press(5.0, 7.0);
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        assertFalse(rig.controller.usesFastModel());
        assertTrue(rig.end().x >= 5.0 && rig.end().x <= 7.0);
    }

    @Test
    public void aRouteTheGameRefusesIsSearchedAgainInTheGame() {
        FastWorld world = floor();
        for (int z = -3; z <= 3; z++) {
            for (int y = 0; y < 2; y++) world.set(4, y, z, STONE);
        }
        Rig rig = new Rig(world, new FastSimulator(Movement189.on(world)), 4);
        rig.press(6.0, 8.0);
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        assertFalse(rig.controller.usesFastModel());
        assertTrue(rig.end().x >= 6.0 && rig.end().x <= 8.0);
    }

    @Test
    public void aShownRouteTakenBackDuringTheSearchLeavesNoResult() {
        FastWorld world = floor();
        Rig rig = new Rig(world, new FastSimulator(Movement189.on(world)), 30);
        rig.state.setFootprint(rig.controller.addEnd(), 5.0, 7.0, -0.9, 0.9);
        int before = rig.inputs.size();
        rig.controller.search();
        long until = System.currentTimeMillis() + STUCK_MILLIS;
        while (rig.controller.isRunning() && System.currentTimeMillis() < until) {
            rig.controller.poll();
            if (rig.controller.improvingTicks() > 0) break;
            Thread.yield();
        }
        assertTrue(rig.controller.isRunning());
        assertTrue(rig.inputs.size() > before);
        while (rig.inputs.size() > before) rig.inputs.getRows().remove(1);
        while (rig.controller.isRunning() && System.currentTimeMillis() < until) {
            rig.controller.poll();
            Thread.yield();
        }
        assertEquals(RouteSearchController.Phase.IDLE, rig.controller.phase());
    }
}

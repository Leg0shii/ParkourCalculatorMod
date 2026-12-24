package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteReadsBesideTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int SLOW = 30;
    private static final int LATER = 20;
    private static final long STUCK_MILLIS = 60_000L;

    private static final class Rig {
        final InputData inputs = new InputData();
        final Set<Thread> readers = ConcurrentHashMap.newKeySet();
        final FastSimulator game;
        final RouteSearchController controller;

        Rig(final boolean blocks) {
            FastWorld world = new FastWorld(-12, -10, -12, 40, 20, 12);
            for (int x = -10; x <= 38; x++) {
                for (int z = -8; z <= 8; z++) world.set(x, -1, z, STONE);
            }
            game = new FastSimulator(Movement189.on(world));
            game.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
            game.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
            game.setStartYaw(-90.0F);
            game.resetToStart();
            ArrayWorldAccess mc = new ArrayWorldAccess(world, game) {
                @Override
                public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
                    readers.add(Thread.currentThread());
                    return blocks ? super.snapshotFastWorld(x0, y0, z0, x1, y1, z1, patches) : null;
                }
            };
            for (int i = 0; i < SLOW + LATER; i++) {
                InputRow row = new InputRow();
                row.setKeyActive(InputRow.Key.W, i % 3 != 0 || i >= SLOW);
                inputs.getRows().add(row);
            }
            controller = new RouteSearchController(inputs, new AngleSolverState(), game, mc, this::checkpointAt, () -> { }, t -> { });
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

        Vec3dCore placeAt(int index) {
            checkpointAt(index);
            return game.getCurrentPosition();
        }

        void improve() {
            controller.shortenSpan(0, SLOW - 1);
            long until = System.currentTimeMillis() + STUCK_MILLIS;
            while (controller.isRunning() && System.currentTimeMillis() < until) {
                controller.poll();
                Thread.yield();
            }
            assertFalse(controller.isRunning());
        }
    }

    @Test
    public void improveReadsTheBlocksBesideTheGame() {
        Rig rig = new Rig(true);
        rig.controller.setPlaceAt(rig::placeAt);
        rig.improve();
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        assertTrue(rig.inputs.size() < SLOW + LATER);
        assertFalse(rig.readers.isEmpty());
        assertFalse(rig.readers.contains(Thread.currentThread()));
    }

    @Test
    public void improveWorksWithoutTheSimulatedPlaces() {
        Rig rig = new Rig(true);
        rig.improve();
        assertEquals(rig.controller.failure(), RouteSearchController.Phase.FOUND, rig.controller.phase());
        assertTrue(rig.inputs.size() < SLOW + LATER);
    }

    @Test
    public void improveSaysWhenTheBlocksCanNotBeRead() {
        Rig rig = new Rig(false);
        rig.controller.setPlaceAt(rig::placeAt);
        rig.improve();
        assertEquals(RouteSearchController.Phase.FAILED, rig.controller.phase());
        assertEquals("Improve does not work on this Minecraft version yet", rig.controller.failure());
        assertTrue(rig.controller.lacksFastWorld());
        assertEquals(SLOW + LATER, rig.inputs.size());
    }
}

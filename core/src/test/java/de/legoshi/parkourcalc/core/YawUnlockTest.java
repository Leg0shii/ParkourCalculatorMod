package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.save.FileSystemSaveStore;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.SimulationRunner;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.undo.UndoController;
import org.junit.Test;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class YawUnlockTest {

    private static final int COURSES = 160;
    private static final double SAME_PATH = 1.0e-3;

    @Test
    public void unlockedAnglesKeepThePathOnRandomCourses() {
        int locked = 0;
        int kept = 0;
        for (int seed = 0; seed < COURSES; seed++) {
            Rig rig = new Rig(seed);
            List<Integer> selected = rig.lockedRows();
            double[] before = rig.path();
            rig.unlock.unlock(selected);
            rig.assertSamePath("course " + seed, before);
            locked += selected.size();
            for (int row : selected) {
                InputRow r = rig.inputs.get(row);
                if (r.isYawLocked()) kept++;
                else assertTrue("turn " + r.getYaw(), r.getYaw() == null || Math.abs(r.getYaw()) <= 182f);
            }
        }
        assertTrue(kept + " of " + locked + " stay locked", kept * 100 < locked);
    }

    @Test
    public void withoutTimeForCorrectionsAnglesStayLockedInsteadOfChangingThePath() {
        for (int seed = 0; seed < COURSES; seed++) {
            Rig rig = new Rig(seed);
            rig.unlock.setMostNanos(0L);
            double[] before = rig.path();
            rig.unlock.unlock(rig.lockedRows());
            rig.assertSamePath("course " + seed, before);
        }
    }

    @Test
    public void aPathThatWouldPartIsCorrectedByOtherTurns() {
        int parted = 0;
        int corrected = 0;
        for (int seed = 0; seed < COURSES; seed++) {
            Rig without = new Rig(seed);
            without.unlock.setMostNanos(0L);
            without.unlock.unlock(without.lockedRows());
            if (without.lockedRows().isEmpty()) continue;
            parted++;
            Rig rig = new Rig(seed);
            rig.unlock.unlock(rig.lockedRows());
            if (rig.lockedRows().isEmpty()) corrected++;
        }
        assertTrue("courses that part: " + parted, parted >= 4);
        assertTrue(corrected + " of " + parted + " corrected", corrected * 4 >= parted * 3);
    }

    @Test
    public void onlySelectedAnglesOpenAndTheTasChangesOnce() {
        Rig rig = new Rig(3);
        List<Integer> selected = rig.lockedRows().subList(4, 9);
        double[] before = rig.path();
        rig.unlock.unlock(selected);
        rig.assertSamePath("part", before);
        assertEquals(1, rig.changes.size());
        for (int row : rig.lockedBefore) assertEquals(!selected.contains(row) || rig.keptMessage != null, rig.inputs.get(row).isYawLocked());
    }

    @Test
    public void aLockedRowWithoutAnAngleJustOpens() {
        Rig rig = new Rig(1);
        InputRow row = new InputRow();
        row.setYawLocked(true);
        rig.inputs.getRows().add(row);
        rig.unlock.unlock(Collections.singletonList(rig.inputs.size() - 1));
        assertFalse(row.isYawLocked());
        assertNull(row.getYaw());
        assertEquals(1, rig.changes.size());
    }

    @Test
    public void oneUndoLocksEveryAngleAgain() throws Exception {
        Rig rig = new Rig(5);
        AngleSolverState solver = new AngleSolverState();
        SaveController saves = new SaveController(rig.inputs, rig.runner, rig.world, () -> { });
        saves.setSaveStore(new FileSystemSaveStore(Files.createTempDirectory("pkc-unlock"), "test", "1.8.9", () -> null));
        saves.setAngleSolver(solver);
        UndoController<SaveFile> undo = new UndoController<>(
                () -> SaveIO.undoSignature(rig.inputs, rig.runner.getStartPosition(), rig.runner.getStartVelocity(),
                        rig.runner.getStartYaw(), rig.runner.getStartPitch(), rig.runner.getStartResumeState(), solver),
                () -> SaveIO.buildUndoSnapshot(rig.inputs, rig.runner.getStartPosition(), rig.runner.getStartVelocity(),
                        rig.runner.getStartYaw(), rig.runner.getStartPitch(), rig.runner.getStartResumeState(), solver),
                SaveIO::undoJson, saves::applySnapshotJson);
        saves.setUndoController(undo);
        List<Float> yaws = new ArrayList<Float>();
        for (InputRow row : rig.inputs.getRows()) yaws.add(row.getYaw());
        long now = settle(undo, 1L);
        rig.unlock.unlock(rig.lockedRows());
        settle(undo, now);
        assertTrue(undo.undo());
        assertEquals(rig.lockedBefore, rig.lockedRows());
        for (int i = 0; i < yaws.size(); i++) assertEquals(yaws.get(i), rig.inputs.get(i).getYaw());
    }

    private static long settle(UndoController<?> undo, long now) {
        for (int i = 0; i < 2; i++) {
            now += UndoController.POLL_INTERVAL_NANOS + 50_000_000L;
            undo.tick(now);
        }
        undo.awaitPendingCapture();
        return now;
    }

    private static final class Rig {
        final InputData inputs = new InputData();
        final FastSimulator sim;
        final ArrayWorldAccess world;
        final SimulationRunner runner;
        final List<Integer> changes = new ArrayList<Integer>();
        final List<Integer> lockedBefore;
        final YawUnlock unlock;
        String keptMessage;

        Rig(int seed) {
            Random random = new Random(seed);
            FastWorld blocks = course(random);
            sim = new FastSimulator(new Movement189(blocks));
            world = new ArrayWorldAccess(blocks, sim);
            runner = new SimulationRunner(sim);
            runner.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
            runner.setStartVelocity(Vec3dCore.ZERO);
            runner.setStartYaw((random.nextFloat() - 0.5f) * 2400f);
            float facing = (random.nextFloat() - 0.5f) * 360f;
            for (int i = 0; i < 130; i++) {
                InputRow row = new InputRow();
                row.setKeyActive(InputRow.Key.W, true);
                row.setKeyActive(InputRow.Key.A, random.nextInt(4) == 0);
                row.setKeyActive(InputRow.Key.SPRINT, true);
                row.setKeyActive(InputRow.Key.JUMP, random.nextInt(5) == 0);
                facing = (float) Math.IEEEremainder(facing + random.nextGaussian() * 25.0, 360.0);
                boolean locked = i >= 10 && i < 90 && i % 40 < 30;
                row.setYaw(locked ? facing + (random.nextInt(8) == 0 ? 360f : 0f) : (float) (random.nextGaussian() * 6.0));
                row.setYawLocked(locked);
                inputs.getRows().add(row);
            }
            lockedBefore = lockedRows();
            unlock = new YawUnlock(inputs, sim, world, runner::getCheckpoint, () -> runner.simulate(inputs),
                    changes::add, text -> keptMessage = text);
        }

        List<Integer> lockedRows() {
            List<Integer> out = new ArrayList<Integer>();
            for (int i = 0; i < inputs.size(); i++) if (inputs.get(i).isYawLocked()) out.add(i);
            return out;
        }

        double[] path() {
            sim.setStartPosition(runner.getStartPosition());
            sim.setStartVelocity(runner.getStartVelocity());
            sim.setStartYaw(runner.getStartYaw());
            sim.resetToStart();
            double[] path = new double[3 * inputs.size()];
            for (int i = 0; i < inputs.size(); i++) {
                sim.applyInput(inputs.get(i));
                sim.tick();
                Vec3dCore p = sim.getCurrentPosition();
                path[3 * i] = p.x;
                path[3 * i + 1] = p.y;
                path[3 * i + 2] = p.z;
            }
            return path;
        }

        void assertSamePath(String name, double[] before) {
            double[] after = path();
            for (int i = 0; i < before.length; i++) assertEquals(name + " tick " + i / 3, before[i], after[i], SAME_PATH);
        }

        private static FastWorld course(Random random) {
            FastWorld world = new FastWorld(-40, 0, -40, 40, 8, 40);
            BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
            for (int x = -40; x <= 40; x++) {
                for (int z = -40; z <= 40; z++) {
                    world.set(x, 0, z, stone);
                    if (Math.abs(x) + Math.abs(z) > 1 && random.nextInt(6) == 0) world.set(x, 1, z, stone);
                }
            }
            return world;
        }
    }
}

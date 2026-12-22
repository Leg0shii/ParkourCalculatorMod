package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class HopSearchTest {

    private static FastWorld course() {
        FastWorld world = new FastWorld(-6, 0, -10, 18, 12, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = 0; x <= 2; x++) world.set(x, 0, 0, stone);
        for (int x = 6; x <= 7; x++) world.set(x, 0, 0, stone);
        world.set(9, 1, 0, stone);
        return world;
    }

    private static BlockGrid grid(final FastWorld world) {
        return new BlockGrid() {
            @Override
            public Kind kind(int x, int y, int z) {
                List<AABB> b = boxes(x, y, z);
                return b.isEmpty() ? Kind.OPEN : BlockGrid.classify(b, x, y, z);
            }

            @Override
            public List<AABB> boxes(int x, int y, int z) {
                BlockKind k = world.at(x, y, z);
                List<AABB> out = new ArrayList<AABB>();
                for (int i = 0; i < k.boxCount; i++) {
                    out.add(new AABB(new Vec3dCore(x + k.boxes[i * 6], y + k.boxes[i * 6 + 1], z + k.boxes[i * 6 + 2]),
                            new Vec3dCore(x + k.boxes[i * 6 + 3], y + k.boxes[i * 6 + 4], z + k.boxes[i * 6 + 5])));
                }
                return out;
            }
        };
    }

    @Test
    public void hopsAcrossTwoGapsAndTheRouteReplays() {
        FastWorld world = course();
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        sim.player().onGround = true;
        Checkpoint start = sim.saveCheckpoint();
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 8.7, 10.3, true, true));
        rows.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        ConstraintGoal goal = new ConstraintGoal(rows, 2.0);
        DistanceField field = DistanceField.build(grid(world), new Vec3dCore(0.5, 1.0, 0.5), goal.region(), 8, 4,
                new DistanceField.Costs());
        HopSearch.Config config = new HopSearch.Config();
        config.nanos = 20_000_000_000L;
        config.maxSims = 3_000_000L;
        FastPlayer origin = ((FastSimulator.State) start).player.copy();
        HopSearch.Result result = new HopSearch(world, null, origin, goal, field, config).run();
        assertTrue(result.profile(), result.found);
        assertEquals(result.ticks, result.keys.length);
        assertTrue("ticks " + result.ticks, result.ticks <= 60);
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        for (int i = 0; i < result.ticks; i++) {
            p.yaw = result.yaws[i];
            movement.tick(p, result.keys[i]);
        }
        assertTrue(p.describe(), p.onGround && p.posX >= 8.7 && p.posX <= 10.3 && p.posZ >= -0.3 && p.posZ <= 1.3
                && Math.abs(p.posY - 2.0) < 1.0e-9);
        WaveRoute wave = new WaveRoute(world, start, goal, field, new InputRow());
        List<InputRow> built = wave.rows(result.keys, result.yaws);
        assertNotNull(built);
        assertTrue(wave.lands(built));
    }

    @Test
    public void aStartHighInTheAirFallsToTheFloorAndWalksToTheGoal() {
        FastWorld world = new FastWorld(-6, 0, -10, 18, 40, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = 0; x <= 6; x++) {
            for (int z = -1; z <= 1; z++) world.set(x, 0, z, stone);
        }
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 24.0, 0.5));
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        sim.player().onGround = false;
        Checkpoint start = sim.saveCheckpoint();
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 3.7, 5.3, true, true));
        rows.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        ConstraintGoal goal = new ConstraintGoal(rows, 1.0);
        DistanceField field = DistanceField.build(grid(world), new Vec3dCore(0.5, 24.0, 0.5), goal.region(), 8, 4,
                new DistanceField.Costs());
        HopSearch.Config config = new HopSearch.Config();
        config.nanos = 20_000_000_000L;
        config.maxSims = 1_000_000L;
        FastPlayer origin = ((FastSimulator.State) start).player.copy();
        HopSearch.Result result = new HopSearch(world, null, origin, goal, field, config).run();
        assertTrue(result.profile(), result.found);
        assertTrue(result.profile(), result.sims > 0L);
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        for (int i = 0; i < result.ticks; i++) {
            p.yaw = result.yaws[i];
            movement.tick(p, result.keys[i]);
        }
        assertTrue(p.describe(), p.onGround && p.posX >= 3.7 && p.posX <= 5.3 && p.posZ >= -0.3 && p.posZ <= 1.3
                && Math.abs(p.posY - 1.0) < 1.0e-9);
    }
}

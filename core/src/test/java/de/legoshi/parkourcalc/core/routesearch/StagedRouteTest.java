package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StagedRouteTest {

    private static final Vec3dCore START = new Vec3dCore(0.5, 1.0, 0.5);

    @Test
    public void aColumnCountsOnlyWhileClimbingInsideIt() {
        ColumnGoal goal = new ColumnGoal(8, 3, 1, 4);
        assertTrue(goal.reached(probe(8.5, 2.0, 3.5, Medium.LADDER, true)));
        assertFalse(goal.reached(probe(8.5, 2.0, 3.5, Medium.LADDER, false)));
        assertFalse(goal.reached(probe(8.5, 2.0, 3.5, Medium.NONE, true)));
        assertFalse(goal.reached(probe(7.99, 2.0, 3.5, Medium.LADDER, true)));
        assertFalse(goal.reached(probe(8.5, 4.0, 3.5, Medium.LADDER, true)));
        assertFalse(goal.reached(probe(8.5, 0.99, 3.5, Medium.LADDER, true)));
        assertFalse(goal.needsGround());
        AABB region = goal.region();
        assertTrue(region.min.x > 8.0 && region.max.x < 9.0 && region.min.z > 3.0 && region.max.z < 4.0);
        assertEquals(1.0, region.min.y, 0.0);
        assertTrue(region.max.y < 4.0);
    }

    @Test
    public void theFieldNamesTheLadderOnTheWay() {
        FastWorld world = tower();
        ConstraintGoal goal = top();
        DistanceField field = DistanceField.build(grid(world), START, goal.region(), 8, 4, new DistanceField.Costs());
        List<int[]> columns = field.climbColumns(probe(START.x, START.y, START.z, Medium.NONE, false));
        assertEquals(1, columns.size());
        assertArrayEquals(new int[]{8, 3, 1, 4}, columns.get(0));
        assertTrue(field.climbColumns(probe(8.5, 2.0, 3.5, Medium.LADDER, true)).isEmpty());
    }

    @Test
    public void aRouteInStagesClimbsTheLadderAndReachesTheGoal() {
        final FastWorld world = tower();
        ConstraintGoal goal = top();
        final BlockGrid grid = grid(world);
        DistanceField field = DistanceField.build(grid, START, goal.region(), 8, 4, new DistanceField.Costs());
        FastSimulator sim = simulator(world);
        Checkpoint start = sim.saveCheckpoint();
        StagedRoute route = new StagedRoute(simulator(world), world, null, start, 0, new InputRow(), goal, field, null,
                setup(world, grid), 2);
        assertEquals(1, route.stages());
        List<InputRow> rows = route.run(40_000_000_000L);
        assertNotNull(route.note(), rows);
        sim.restoreCheckpoint(start);
        boolean climbed = false;
        for (InputRow row : rows) {
            sim.applyInput(row);
            sim.tick();
            climbed |= sim.getCurrentTickMedium() == Medium.LADDER;
        }
        assertTrue(climbed);
        assertTrue(goal.reached(RouteProbe.read(sim)));
        assertTrue(route.note().contains("stage 2 of 2"));
    }

    @Test
    public void withoutALadderOnTheWayThereIsNothingToStage() {
        FastWorld world = tower();
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 3.7, 5.3, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, false, false));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        ConstraintGoal goal = new ConstraintGoal(rows, 1.0);
        BlockGrid grid = grid(world);
        DistanceField field = DistanceField.build(grid, START, goal.region(), 8, 4, new DistanceField.Costs());
        FastSimulator sim = simulator(world);
        StagedRoute route = new StagedRoute(sim, world, null, sim.saveCheckpoint(), 0, new InputRow(), goal, field, null,
                setup(world, grid), 1);
        assertEquals(0, route.stages());
        assertNull(route.run(1_000_000_000L));
    }

    private static StagedRoute.Setup setup(final FastWorld world, final BlockGrid grid) {
        return new StagedRoute.Setup() {
            @Override
            public RouteSearchConfig config(DistanceField field) {
                RouteSearchConfig config = new RouteSearchConfig();
                config.maxTicks = 120;
                config.beamWidth = 400;
                config.holdTicks = new int[]{4, 8};
                config.groupMargin = 15.0;
                config.nearMisses = 200;
                config.nearMissRadius = 0.5;
                config.field = field;
                return config;
            }

            @Override
            public List<Simulator> workers() {
                List<Simulator> out = new ArrayList<Simulator>();
                out.add(new FastSimulator(new Movement189(world)));
                out.add(new FastSimulator(new Movement189(world)));
                return out;
            }

            @Override
            public DistanceField field(Vec3dCore from, AABB region) {
                return DistanceField.build(grid, from, region, 8, 4, new DistanceField.Costs());
            }
        };
    }

    private static FastSimulator simulator(FastWorld world) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(START);
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        return sim;
    }

    private static ConstraintGoal top() {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 8.7, 10.3, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, 2.7, 4.3, false, false));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 4.0));
        return new ConstraintGoal(rows, 4.0);
    }

    private static FastWorld tower() {
        FastWorld world = new FastWorld(-6, 0, -10, 18, 12, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        BlockKind ladder = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
        for (int x = -6; x <= 18; x++) {
            for (int z = -10; z <= 10; z++) {
                world.set(x, 0, z, stone);
            }
        }
        for (int y = 1; y <= 3; y++) {
            world.set(9, y, 3, stone);
            world.set(8, y, 3, ladder);
        }
        return world;
    }

    private static RouteProbe probe(double x, double y, double z, Medium medium, boolean wall) {
        return new RouteProbe(new Vec3dCore(x, y, z), Vec3dCore.ZERO, false, false, false, wall, medium, 0.0F);
    }

    private static BlockGrid grid(final FastWorld world) {
        return new BlockGrid() {
            @Override
            public Kind kind(int x, int y, int z) {
                BlockKind k = world.at(x, y, z);
                if (k.has(BlockKind.LADDER)) return Kind.CLIMB;
                List<AABB> b = boxes(x, y, z);
                if (!b.isEmpty()) return BlockGrid.classify(b, x, y, z);
                return Kind.OPEN;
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
}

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
    private static final Vec3dCore LEDGE = new Vec3dCore(0.5, 6.0, 0.5);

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
    public void aFloatingWaterBlockCountsOnlyForASwimmerWhoStaysIn() {
        FastWorld world = pond();
        WaterGoal goal = new WaterGoal(4, 0, 6, 7);
        int floated = 0;
        int sank = 0;
        for (int drop = 0; drop < 40; drop++) {
            FastSimulator sim = new FastSimulator(new Movement189(world));
            sim.setStartPosition(new Vec3dCore(4.5, 6.7 + drop * 0.11, 0.5));
            sim.setStartVelocity(Vec3dCore.ZERO);
            sim.setStartYaw(0.0F);
            sim.resetToStart();
            InputRow row = new InputRow();
            row.setKeyActive(InputRow.Key.JUMP, true);
            Boolean said = null;
            boolean stayed = true;
            for (int t = 0; t < 80; t++) {
                Vec3dCore at = sim.getCurrentPosition();
                boolean in = goal.inside(at.x, at.y, at.z);
                if (in && said == null) said = goal.reached(RouteProbe.read(sim));
                if (said != null && at.y < 6.0 - 1.4) stayed = false;
                sim.applyInput(row);
                sim.tick();
                if (in) assertEquals("drop " + drop + " tick " + t, Medium.WATER, sim.getCurrentTickMedium());
            }
            assertNotNull(said);
            assertEquals("drop " + drop, stayed, said.booleanValue());
            if (stayed) floated++; else sank++;
        }
        assertTrue(floated > 3);
        assertTrue(sank > 3);
        assertFalse(goal.needsGround());
        assertEquals(6.0, goal.region().min.y, 0.0);
    }

    @Test
    public void theFieldNamesFloatingWaterOnTheWayButNotAPool() {
        FastWorld world = pond();
        ConstraintGoal goal = shore();
        DistanceField field = DistanceField.build(grid(world), LEDGE, goal.region(), 8, 4, new DistanceField.Costs());
        List<int[]> anchors = field.anchors(probe(LEDGE.x, LEDGE.y, LEDGE.z, Medium.NONE, false));
        assertEquals(1, anchors.size());
        assertArrayEquals(new int[]{DistanceField.ANCHOR_WATER, 4, 0, 6, 7}, anchors.get(0));
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        world.set(4, 5, 0, stone);
        DistanceField pool = DistanceField.build(grid(world), LEDGE, goal.region(), 8, 4, new DistanceField.Costs());
        assertTrue(pool.anchors(probe(LEDGE.x, LEDGE.y, LEDGE.z, Medium.NONE, false)).isEmpty());
    }

    @Test
    public void aRouteInStagesSwimsThroughFloatingWaterToTheGoal() {
        final FastWorld world = pond();
        ConstraintGoal goal = shore();
        final BlockGrid grid = grid(world);
        DistanceField field = DistanceField.build(grid, LEDGE, goal.region(), 8, 4, new DistanceField.Costs());
        FastSimulator sim = simulator(world, LEDGE);
        Checkpoint start = sim.saveCheckpoint();
        StagedRoute route = new StagedRoute(simulator(world, LEDGE), world, null, start, 0, new InputRow(), goal, field, null,
                setup(world, grid), 2);
        assertEquals(1, route.stages());
        List<InputRow> rows = route.run(40_000_000_000L);
        assertNotNull(route.note(), rows);
        sim.restoreCheckpoint(start);
        boolean swam = false;
        for (InputRow row : rows) {
            sim.applyInput(row);
            sim.tick();
            swam |= sim.getCurrentTickMedium() == Medium.WATER;
        }
        assertTrue(swam);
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
        return simulator(world, START);
    }

    private static FastSimulator simulator(FastWorld world, Vec3dCore from) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(from);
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

    private static ConstraintGoal shore() {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 4.7, 6.3, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, false, false));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 7.0));
        return new ConstraintGoal(rows, 7.0);
    }

    private static FastWorld pond() {
        FastWorld world = new FastWorld(-6, 0, -10, 18, 14, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        BlockKind water = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
        for (int x = -6; x <= 18; x++) {
            for (int z = -10; z <= 10; z++) {
                world.set(x, 0, z, stone);
            }
        }
        for (int x = -2; x <= 0; x++) {
            for (int z = -1; z <= 1; z++) {
                for (int y = 1; y <= 5; y++) {
                    world.set(x, y, z, stone);
                }
            }
        }
        for (int y = 1; y <= 6; y++) {
            world.set(5, y, 0, stone);
        }
        world.set(4, 6, 0, water);
        return world;
    }

    @Test
    public void aNarrowTopOnTheWayIsAStage() {
        final FastWorld world = new FastWorld(-6, 0, -4, 12, 12, 4);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        BlockKind post = BlockKind.of("minecraft:glass_pane", 0, 0.6F, new double[]{0.4375, 0, 0.4375, 0.5625, 1, 0.5625});
        for (int z = -4; z <= 4; z++) {
            for (int x = -6; x <= 0; x++) world.set(x, 4, z, stone);
            for (int x = 8; x <= 12; x++) world.set(x, 4, z, stone);
        }
        world.set(4, 4, 0, post);
        Vec3dCore from = new Vec3dCore(-1.5, 5.0, 0.5);
        List<Constraint> on = new ArrayList<Constraint>();
        on.add(Constraint.range(Constraint.Field.X, 8.0, 9.0, true, true));
        on.add(Constraint.range(Constraint.Field.Z, -1.0, 2.0, true, true));
        on.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 5.0));
        ConstraintGoal goal = new ConstraintGoal(on, 5.0);
        BlockGrid grid = grid(world);
        DistanceField field = DistanceField.build(grid, from, goal.region(), 8, 4, new DistanceField.Costs());
        FastSimulator sim = simulator(world, from);
        Checkpoint start = sim.saveCheckpoint();
        StagedRoute route = new StagedRoute(simulator(world, from), world, null, start, 0, new InputRow(), goal, field, null,
                setup(world, grid), 2);
        assertEquals(1, route.stages());
        assertTrue(route.onPath());
        List<InputRow> rows = route.run(40_000_000_000L);
        assertNotNull(route.note(), rows);
        sim.restoreCheckpoint(start);
        boolean stood = false;
        for (InputRow row : rows) {
            sim.applyInput(row);
            sim.tick();
            Vec3dCore p = sim.getCurrentPosition();
            stood |= p.x > 4.0 && p.x < 5.0 && p.y == 5.0;
        }
        assertTrue(stood);
        assertTrue(goal.reached(RouteProbe.read(sim)));
    }

    @Test
    public void theLandingBehindABlockedEdgeIsAStage() {
        final FastWorld world = new FastWorld(-6, 0, -6, 26, 40, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = -3; x <= 6; x++) world.set(x, 33, 0, stone);
        for (int x = 1; x <= 3; x++) world.set(x, 35, 0, stone);
        for (int z = 2; z <= 6; z++) {
            for (int x = 17; x <= 20; x++) world.set(x, 2, z, stone);
        }
        Vec3dCore from = new Vec3dCore(-1.5, 34.0, 1.2);
        List<Constraint> on = new ArrayList<Constraint>();
        on.add(Constraint.range(Constraint.Field.X, 17.0, 20.0, true, true));
        on.add(Constraint.range(Constraint.Field.Z, 2.0, 6.0, true, true));
        on.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 3.0));
        ConstraintGoal goal = new ConstraintGoal(on, 3.0);
        DistanceField field = DistanceField.build(grid(world), from, goal.region(), 16, 24, new DistanceField.Costs());
        RouteProbe start = RouteProbe.read(simulator(world, from));
        assertTrue(field.anchors(start, true).isEmpty());
        DistanceField exact = field.exactTops();
        assertNotNull(exact);
        List<int[]> stops = exact.anchors(start, true);
        assertEquals(1, stops.size());
        assertArrayEquals(new int[]{DistanceField.ANCHOR_TOP, 4, 0, 33, 34}, stops.get(0));
        AABB area = exact.standArea(4, 33, 0);
        assertEquals(4.3, area.min.x, 1.0e-3);
        assertEquals(1.3, area.max.z, 1.0e-3);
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
                if (k.has(BlockKind.WATER)) return Kind.WATER;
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

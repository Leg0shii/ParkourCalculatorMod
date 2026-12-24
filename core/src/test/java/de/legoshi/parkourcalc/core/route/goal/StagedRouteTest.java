package de.legoshi.parkourcalc.core.route.goal;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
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

package de.legoshi.parkourcalc.core.route.goal;

import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.Cell;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.World;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ConstraintGoalTest {

    private static final long BUDGET = 20_000_000_000L;

    private static String describeRows(List<InputRow> rows) {
        StringBuilder out = new StringBuilder();
        for (InputRow r : rows) {
            for (InputRow.Key k : InputRow.Key.ALL) {
                if (r.isKeyActive(k)) out.append(k.name()).append(' ');
            }
            out.append(r.getYaw()).append('|');
        }
        return out.toString();
    }

    private static final Vec3dCore VINE_START = new Vec3dCore(5.5, -0.5, 0.95);

    private static World vineWorld() {
        return new World()
                .add(Cell.SOLID, 0, -1, 2, 3, 0, 8)
                .add(Cell.SOLID, -2, -8, -3, 10, 3, 0)
                .add(Cell.LADDER, 5, -1, 0, 6, 3, 1);
    }

    @Test
    public void goalNeedsGroundInsideTheConstraints() {
        ConstraintGoal goal = stand(2, 0, 0, 1.0);
        assertTrue(goal.reached(probe(2.5, 1.0, 0.5, true)));
        assertTrue(goal.reached(probe(2.05, 1.0, 0.5, true)));
        assertFalse(goal.reached(probe(2.5, 1.0, 0.5, false)));
        assertFalse(goal.reached(probe(1.95, 1.0, 0.5, true)));
    }

    @Test
    public void heightRulesOutAFloorBelowTheBox() {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 2, 6, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, 0, 1, false, false));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 0.0));
        ConstraintGoal goal = new ConstraintGoal(rows);
        assertTrue(goal.reached(probe(4.5, 0.0, 0.5, true)));
        assertFalse(goal.reached(probe(3.0, -3.0, 0.5, true)));
        assertEquals(0.0, goal.region().min.y, 0.0);
        assertEquals(0.0, goal.region().max.y, 0.0);
    }

    @Test
    public void onlyAbsolutePositionsCount() {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.scalar(Constraint.Field.F, Constraint.Op.EQ, 0.0));
        rows.add(Constraint.scalar(Constraint.Field.DX, Constraint.Op.GT, 0.1));
        assertTrue(new ConstraintGoal(rows).isEmpty());
        Constraint off = Constraint.scalar(Constraint.Field.X, Constraint.Op.GT, 0.0);
        off.setEnabled(false);
        rows.add(off);
        assertTrue(new ConstraintGoal(rows).isEmpty());
        rows.add(Constraint.scalar(Constraint.Field.Z, Constraint.Op.GT, 0.0));
        assertEquals(1, new ConstraintGoal(rows).constraints().size());
    }

    private static BlockGrid grid(final World world) {
        return (x, y, z) -> {
            if (world.solidAt(x + 0.5, y + 0.5, z + 0.5)) return BlockGrid.Kind.SOLID;
            if (world.ladderAt(x + 0.5, y + 0.5, z + 0.5)) return BlockGrid.Kind.CLIMB;
            if (world.statesAt(x + 0.5, y + 0.5, z + 0.5).contains(Cell.WATER)) return BlockGrid.Kind.WATER;
            return BlockGrid.Kind.OPEN;
        };
    }

    private static ConstraintGoal stand(int x, int y, int z, double top) {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, x, x + 1, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, z, z + 1, false, false));
        return new ConstraintGoal(rows, top);
    }

    private static RouteProbe probe(double x, double y, double z, boolean ground) {
        return new RouteProbe(new Vec3dCore(x, y, z), Vec3dCore.ZERO, ground, false, false, false, null, 0f);
    }

    private static boolean hasJump(List<InputRow> rows) {
        for (InputRow r : rows) {
            if (r.isKeyActive(InputRow.Key.JUMP)) return true;
        }
        return false;
    }

    private static String describe(List<InputRow> rows) {
        StringBuilder sb = new StringBuilder();
        for (InputRow r : rows) {
            for (InputRow.Key k : InputRow.Key.ALL) {
                if (r.isKeyActive(k)) sb.append(k.name()).append(' ');
            }
            sb.append(r.getYaw()).append('|');
        }
        return sb.toString();
    }

}

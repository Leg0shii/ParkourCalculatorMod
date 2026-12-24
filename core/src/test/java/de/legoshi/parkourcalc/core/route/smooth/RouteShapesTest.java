package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteShapesTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final long CORE_NANOS = 1_500_000_000L;

    private final FastWorld world = new FastWorld(-20, -10, -20, 90, 30, 40);
    private final FastPlayer first = new FastPlayer();
    private int[] keys = new int[0];
    private float[] yaws = new float[0];
    private double[] rect;
    private ConstraintGoal goal;

    private void hops(int count) {
        new Movement189(world).setPosition(first, 0.5, 1.0, 0.5);
        first.motionY = -0.0784000015258789;
        first.onGround = true;
        for (int hop = 0; hop <= count; hop++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    world.set(5 * hop + x, 0, 3 * (hop % 2) + z, STONE);
                }
            }
        }
        FastPlayer at = first.copy();
        Movement189 movement = new Movement189(world);
        for (int hop = 1; hop <= count; hop++) {
            rect = new double[]{5 * hop - 1.0, 5 * hop + 2.0, 3 * (hop % 2) - 1.0, 3 * (hop % 2) + 2.0};
            List<Constraint> box = new ArrayList<Constraint>();
            box.add(Constraint.range(Constraint.Field.X, rect[0], rect[1], true, true));
            box.add(Constraint.range(Constraint.Field.Z, rect[2], rect[3], true, true));
            box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
            goal = new ConstraintGoal(box, 1.0);
            PlanSearch.Result part = new PlanSearch(world, null, at, goal, new PlanSearch.Config()).run();
            assertTrue(part.note, part.found);
            int had = keys.length;
            keys = Arrays.copyOf(keys, had + part.keys.length);
            yaws = Arrays.copyOf(yaws, keys.length);
            System.arraycopy(part.keys, 0, keys, had, part.keys.length);
            System.arraycopy(part.yaws, 0, yaws, had, part.yaws.length);
            for (int t = 0; t < part.keys.length; t++) {
                at.yaw = part.yaws[t];
                movement.tick(at, part.keys[t]);
            }
        }
    }

    private void calmer(double share) {
        RouteSmoother.Task task = new RouteSmoother.Task(world, null, first, GoalReach.of(goal), rect, 0, null, keys, yaws, 1, CORE_NANOS, () -> false);
        double before = task.worth(keys, yaws);
        double[] worth = {before};
        new RouteShapes().smooth(task, (nextKeys, nextYaws) -> {
            assertEquals(keys.length, nextKeys.length);
            assertTrue(task.lands(nextKeys, nextYaws));
            double next = task.worth(nextKeys, nextYaws);
            assertTrue(next < worth[0]);
            worth[0] = next;
        });
        assertTrue(before + " to " + worth[0], worth[0] < share * before);
        assertTrue("" + task.spentNanos(), task.spentNanos() < 1.5 * CORE_NANOS);
    }

    @Test
    public void aShortRouteTurnsCalmerWithinItsCoreTime() {
        hops(3);
        assertTrue("" + keys.length, !RouteChainCalm.covers(keys.length));
        calmer(0.8);
    }

    @Test
    public void aLongRouteTurnsCalmerWithinItsCoreTime() {
        hops(12);
        assertTrue("" + keys.length, RouteChainCalm.covers(keys.length));
        calmer(0.8);
    }
}

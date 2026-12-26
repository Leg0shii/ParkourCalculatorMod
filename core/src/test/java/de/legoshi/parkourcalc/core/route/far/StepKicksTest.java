package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class StepKicksTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final String[] VERSIONS = {"1.8.9", "1.12.2"};
    private static final long SECONDS = 30L;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 20, 20);
    private final FastPlayer start = new FastPlayer();

    private void lands(double west, double top, int most) {
        for (String version : VERSIONS) {
            world.play(MovementRules.forVersion(version));
            lands(version, west, top, most);
        }
    }

    private void lands(String version, double west, double top, int most) {
        Movement189.on(world).setPosition(start, -1.5, 1.0, 0.5);
        start.onGround = true;
        ConstraintGoal goal = new ConstraintGoal(Arrays.asList(Constraint.range(Constraint.Field.X, west - 0.3, west + 1.3, true, true),
                Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true), Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, top)), top);
        long end = System.nanoTime() + SECONDS * 1_000_000_000L;
        int[][] keys = {new int[0]};
        float[][] yaws = {null};
        RouteEngine.Task task = new RouteEngine.Task(world, null, start, goal, 2, () -> keys[0].length,
                () -> keys[0].length > 0 && keys[0].length <= most || System.nanoTime() > end, Thread::new);
        new RouteSteps().search(task, (k, y) -> {
            keys[0] = k;
            yaws[0] = y;
            return true;
        });
        assertTrue(version + " finds no route", keys[0].length > 0);
        assertTrue(version + " takes " + keys[0].length + " ticks", keys[0].length <= most);
        FastPlayer player = start.copy();
        for (int i = 0; i < keys[0].length; i++) {
            player.yaw = yaws[0][i];
            Movement189.on(world).tick(player, keys[0][i]);
        }
        assertTrue(version + " misses", player.onGround);
        assertEquals(version, top, player.posY, 1.0e-6);
    }

    private void wall(int from, int to) {
        for (int x = from; x <= to; x++) {
            for (int y = -1; y <= 5; y++) {
                world.set(x, y, -1, STONE);
            }
        }
    }

    private void floor() {
        for (int x = -2; x <= 0; x++) {
            world.set(x, 0, 0, STONE);
        }
    }

    @Test
    public void twoFloatingWatersInARowAreSwumThrough() {
        floor();
        wall(3, 9);
        world.set(3, 1, 0, WATER);
        world.set(6, 1, 0, WATER);
        world.set(9, 0, 0, STONE);
        lands(9, 1.0, 60);
    }

    @Test
    public void aBlockAboveTheFirstWaterLeavesTheWayOutToTheSide() {
        floor();
        wall(3, 9);
        world.set(3, 1, 0, WATER);
        world.set(3, 2, 0, BlockKind.of("minecraft:skull", 0, 0.6F, new double[]{0.25, 0, 0, 0.75, 1, 0.75}));
        world.set(6, 1, 0, WATER);
        world.set(9, 0, 0, STONE);
        lands(9, 1.0, 130);
    }
}

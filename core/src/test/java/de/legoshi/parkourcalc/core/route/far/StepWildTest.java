package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.Movement263;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RouteSight;
import de.legoshi.parkourcalc.core.route.wild.RouteWild;
import org.junit.Test;

import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StepWildTest {

    private static final long MOST_NANOS = 40_000_000_000L;
    private static final BlockKind STONE = Movement263.kind("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1}, false);
    private static final BlockKind SLAB = Movement263.kind("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1}, false);

    private final RouteSight sight = new RouteSight();
    private Consumer<RouteSight> look;
    private final RouteEngine.Tries tries = new RouteEngine.Tries() {
        @Override
        public double left(double x, double y, double z) {
            return 0.0;
        }

        @Override
        public double least() {
            return Double.MIN_VALUE;
        }

        @Override
        public double[] aim() {
            return null;
        }

        @Override
        public void near(double far, Supplier<double[][]> way) {
        }

        @Override
        public void blocks(Consumer<RouteSight> next) {
            look = next;
        }
    };

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-12, -4, -12, 20, 12, 16);
        world.play(MovementRules.V26_3);
        for (int x = -12; x <= 20; x++) {
            for (int z = -12; z <= 16; z++) {
                world.set(x, -1, z, STONE);
            }
        }
        return world;
    }

    private static FastWorld wallBlip() {
        FastWorld world = floor();
        world.set(0, 0, 1, SLAB);
        world.set(0, 1, 1, STONE);
        world.set(0, 2, 1, STONE);
        world.set(-1, 2, 1, STONE);
        world.set(1, 0, 0, STONE);
        world.set(1, 1, 0, SLAB);
        return world;
    }

    private static FastPlayer start(FastWorld world, double x, double z) {
        FastPlayer player = new FastPlayer();
        Movement189.on(world).reset(player, x, 0.0, z, 0.0, -0.0784000015258789, 0.0, 0.0F);
        player.onGround = true;
        return player.following();
    }

    private static RouteGoal goal(double x0, double x1, double z0, double z1, double y) {
        return new ConstraintGoal(Arrays.asList(Constraint.range(Constraint.Field.X, x0, x1, true, true), Constraint.range(Constraint.Field.Z, z0, z1, true, true),
                Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y)), y);
    }

    private int[][] search(RouteEngine engine, FastWorld world, FastPlayer start, RouteGoal goal, int most) {
        int[][] best = new int[1][];
        long until = System.nanoTime() + MOST_NANOS;
        RouteEngine.Task task = new RouteEngine.Task(world, null, start, goal, 2, () -> best[0] == null ? most : best[0].length, () -> best[0] != null || System.nanoTime() > until, Thread::new).tells(tries);
        engine.search(task, (keys, yaws) -> {
            FastPlayer p = start.copy();
            Movement189 movement = Movement189.on(world);
            for (int i = 0; i < keys.length; i++) {
                p.yaw = yaws[i];
                movement.tick(p, keys[i]);
            }
            assertTrue(GoalReach.of(goal).reached(p));
            best[0] = keys;
            if (look != null) look.accept(sight);
            return true;
        });
        return best;
    }

    @Test
    public void aStepUpWithNothingBelowIsFound() {
        FastWorld world = wallBlip();
        FastPlayer start = start(world, -1.5, -3.5);
        RouteGoal goal = goal(0.71, 2.29, -0.29, 0.69, 1.5);
        assertFalse(new StepLand(world, null, start, goal.region(), () -> false).leads());
        assertTrue(search(new RouteSteps(), world, start, goal, 0)[0] != null);
    }

    @Test
    public void theSearchGoesOnFromAPlaceItThoughtOutOfReach() {
        FastWorld world = wallBlip();
        world.set(5, 1, 0, SLAB);
        assertTrue(search(new RouteSteps(), world, start(world, -1.5, -3.5), goal(4.71, 6.29, -0.29, 1.29, 1.5), 0)[0] != null);
        assertEquals(1, sight.quirks.size());
        assertEquals(1.5, sight.quirkPads.get(0)[4], 0.0);
        double[] hop = sight.quirks.get(0);
        assertEquals(1.5, hop[hop.length - 2], 1.0e-3);
    }

    @Test
    public void aKnownWayGetsShorter() {
        FastWorld world = floor();
        world.set(0, 0, 6, STONE);
        int[] keys = new int[40];
        Arrays.fill(keys, 1);
        for (int i = 30; i < keys.length; i++) {
            keys[i] = 17;
        }
        FastPlayer start = start(world, 0.5, 0.5);
        int[] best = search(new RouteWild(keys, new float[keys.length], 1L), world, start, goal(-0.29, 1.29, 5.71, 7.29, 1.0), keys.length)[0];
        assertTrue(best != null && best.length < keys.length);
    }
}

package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.ModelReplay;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteCalmer.Path;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.hop.RouteHops;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class RouteCalmedTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final double TOP = 2.0;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final RouteCalmed calmed = new RouteCalmed();
    private Path shortest;

    @Before
    public void twoJumpsWithTheBackToThem() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        new Movement189(world).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        from.yaw = 90.0F;
        new RouteHops().search(task(), (keys, yaws) -> {
            shortest = new Path(keys, yaws, 0.0F, 0, null);
            return true;
        });
        assertNotNull(shortest);
    }

    private static ConstraintGoal goal() {
        return new ConstraintGoal(Arrays.asList(Constraint.range(Constraint.Field.X, 8.7, 10.3, true, true),
                Constraint.range(Constraint.Field.Z, 0.7, 2.3, true, true), Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, TOP)), TOP);
    }

    private RouteEngine.Task task() {
        return new RouteEngine.Task(world, null, from, goal(), 1, () -> shortest == null ? 0 : shortest.keys.length, stopped::get, Thread::new);
    }

    private double landed(int[] keys, float[] yaws) {
        assertTrue(ModelReplay.replay(world, null, from, keys, yaws, GoalReach.of(goal())));
        return RouteCalmed.worth(task(), shortest.with(keys, yaws));
    }

    @Test
    public void everyOfferLandsAtTheSameTickAndIsCalmer() {
        double[] least = {landed(shortest.keys, shortest.yaws)};
        double before = least[0];
        calmed.calm(task(), shortest, true, (keys, yaws) -> {
            assertEquals(shortest.keys.length, keys.length);
            double now = landed(keys, yaws);
            assertTrue(now < least[0]);
            least[0] = now;
            return true;
        });
        assertTrue(least[0] < before);
    }

    @Test
    public void routesOfTheSameLengthAreCalmedSideBySide() {
        int[] more = {0};
        RouteHops hops = new RouteHops(() -> 1);
        hops.search(until(5.0).until(() -> more[0] > 0), (keys, yaws) -> {
            if (keys.length != shortest.keys.length) return false;
            more[0]++;
            calmed.also(shortest.with(keys, yaws));
            return true;
        });
        assertTrue(more[0] > 0);
        double[] least = {landed(shortest.keys, shortest.yaws)};
        double before = least[0];
        calmed.calm(until(2.0).on(3), shortest, false, (keys, yaws) -> {
            double now = landed(keys, yaws);
            assertTrue(now < least[0]);
            least[0] = now;
            return true;
        });
        assertTrue(least[0] < 0.5 * before);
    }

    private RouteEngine.Task until(double seconds) {
        long ends = System.nanoTime() + (long) (seconds * 1.0e9);
        return task().until(() -> System.nanoTime() > ends);
    }

    @Test
    public void aStopEndsItAtOnce() {
        stopped.set(true);
        long began = System.nanoTime();
        calmed.calm(task(), shortest, false, (keys, yaws) -> {
            throw new AssertionError("a route after the stop");
        });
        assertTrue(System.nanoTime() - began < 1_000_000_000L);
    }
}

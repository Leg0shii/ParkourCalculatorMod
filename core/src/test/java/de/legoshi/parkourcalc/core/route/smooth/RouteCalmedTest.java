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
import de.legoshi.parkourcalc.core.route.near.RouteSolo;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
        new RouteSolo().search(task(), (keys, yaws) -> {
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
    public void aTickMoreLandsAndIsClearlyCalmer() {
        Path longer = calmed.longer(task(), shortest);
        assertNotNull(longer);
        assertEquals(shortest.keys.length + 1, longer.keys.length);
        assertTrue(landed(longer.keys, longer.yaws) < 0.75 * landed(shortest.keys, shortest.yaws));
    }

    @Test
    public void aPieceOfTheWayBackEndsWhereItEnded() {
        for (int x = 3; x < 30; x++) {
            world.set(x, 0, 0, STONE);
        }
        int[] keys = new int[40];
        float[] yaws = new float[40];
        for (int t = 0; t < 40; t++) {
            keys[t] = FastMovement.W;
            yaws[t] = -90.0F + (t / 4 % 2 == 0 ? 20.0F : -20.0F);
        }
        FastPlayer[] end = {null};
        ModelReplay.replay(world, null, from, keys, yaws, p -> (end[0] = p) != null);
        int[] offers = {0};
        RouteCalmed.even(new FastWorld[]{world}, from, keys, yaws, 300_000_000L, stopped::get, (newKeys, newYaws) -> {
            offers[0]++;
            assertTrue(ModelReplay.replay(world, null, from, newKeys, newYaws, p -> Math.abs(p.posX - end[0].posX) < 2.0e-3 && Math.abs(p.posZ - end[0].posZ) < 2.0e-3));
            assertTrue(RouteCalmed.worth(task(), shortest.with(newKeys, newYaws)) < RouteCalmed.worth(task(), shortest.with(keys, yaws)));
            return true;
        });
        assertTrue(offers[0] > 0);
    }

    @Test
    public void aStopEndsItAtOnce() {
        stopped.set(true);
        long began = System.nanoTime();
        assertNull(calmed.longer(task(), shortest));
        assertTrue(System.nanoTime() - began < 1_000_000_000L);
    }
}

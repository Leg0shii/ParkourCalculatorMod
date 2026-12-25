package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.hop.RouteHops;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RouteCalmer.Path;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StepShortenTest {

    private static final int IDLE = 6;
    private static final long SECONDS = 20L;

    private final FastWorld world = course();
    private final ConstraintGoal goal = goal();
    private Path shortest;
    private final List<int[]> found = Collections.synchronizedList(new ArrayList<int[]>());

    private static FastWorld course() {
        FastWorld world = new FastWorld(-6, 0, -10, 24, 12, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = 0; x <= 2; x++) world.set(x, 0, 0, stone);
        world.set(6, 0, 0, stone);
        world.set(9, 1, 1, stone);
        return world;
    }

    private static ConstraintGoal goal() {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 8.7, 10.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 0.7, 2.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        return new ConstraintGoal(box, 2.0);
    }

    private FastPlayer origin() {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        sim.player().onGround = true;
        return sim.player().copy();
    }

    @Before
    public void findsTheShortest() {
        RouteEngine.Task task = new RouteEngine.Task(world, null, origin(), goal, 1, () -> 0, () -> false, Thread::new);
        assertTrue(new RouteHops().search(task, (keys, yaws) -> (shortest = new Path(keys, yaws, 0.0F, 0, null)) != null));
    }

    private boolean shorten(int[] keys, float[] yaws, int threads) {
        long end = System.nanoTime() + SECONDS * 1_000_000_000L;
        int[] best = {keys.length};
        RouteEngine.Task task = new RouteEngine.Task(world, null, origin(), goal, threads, () -> best[0], () -> best[0] <= shortest.keys.length || System.nanoTime() > end, Thread::new);
        return new StepShorten().shorten(task, given -> given.take(keys, yaws), (k, y) -> {
            found.add(k);
            best[0] = Math.min(best[0], k.length);
            return true;
        });
    }

    private void shortensALateStart(int threads) {
        int[] keys = new int[shortest.keys.length + IDLE];
        float[] yaws = new float[keys.length];
        System.arraycopy(shortest.keys, 0, keys, IDLE, shortest.keys.length);
        System.arraycopy(shortest.yaws, 0, yaws, IDLE, shortest.yaws.length);
        assertTrue(shorten(keys, yaws, threads));
        assertEquals(shortest.keys.length, found.stream().mapToInt(k -> k.length).min().getAsInt());
    }

    @Test
    public void aLateStartIsShortenedOnOneThread() {
        shortensALateStart(1);
    }

    @Test
    public void aLateStartIsShortenedOnFourThreads() {
        shortensALateStart(4);
    }

    @Test
    public void aWaitOnTheGoalBlockIsCutAway() {
        int[] keys = Arrays.copyOf(shortest.keys, shortest.keys.length + IDLE);
        float[] yaws = Arrays.copyOf(shortest.yaws, keys.length);
        assertTrue(shorten(keys, yaws, 1));
        assertEquals(shortest.keys.length, found.stream().mapToInt(k -> k.length).min().getAsInt());
    }

    @Test
    public void aRouteThatDoesNotReachTheGoalIsRefused() {
        assertFalse(shorten(new int[8], new float[8], 2));
        assertTrue(found.isEmpty());
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteSectionsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int TICKS = 76;

    private final FastWorld world = new FastWorld(-20, -10, -20, 60, 30, 20);
    private final FastPlayer origin = new FastPlayer();
    private final int[] keys = new int[TICKS];
    private final float[] yaws = new float[TICKS];

    private FastPlayer end() {
        for (int x = -1; x <= 40; x++) {
            for (int side = -1; side <= 1; side++) {
                world.set(x, 0, side, STONE);
            }
        }
        new Movement189(world).setPosition(origin, 0.5, 1.0, 0.5);
        origin.motionY = -0.0784000015258789;
        origin.onGround = true;
        origin.yaw = -90.0F;
        for (int t = 0; t < TICKS; t++) {
            keys[t] = FastMovement.W | FastMovement.SPRINT | (t % 14 == 6 ? FastMovement.JUMP : 0);
            yaws[t] = -90.0F + (t / 4 % 2 == 0 ? 20.0F : -20.0F);
        }
        return play(keys, yaws);
    }

    private FastPlayer play(int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.tick(p, keys[t]);
        }
        return p;
    }

    @Test
    public void calmsALongRouteAndStillEndsInTheGoal() {
        FastPlayer end = end();
        double[] rect = {end.posX - 0.1, end.posX + 0.3, -1.0, 2.0};
        WaveSearch.Goal goal = p -> p.onGround && p.posX >= rect[0] && p.posX <= rect[1] && p.posZ >= rect[2] && p.posZ <= rect[3];
        PlanCalm.Result rough = new PlanCalm.Result();
        rough.found = true;
        rough.keys = keys;
        rough.yaws = yaws;
        rough.cost = PlanCalm.rate(world, null, origin, keys, yaws);
        RouteSections sections = new RouteSections(world, null, origin, goal, rect, 3_000_000_000L, () -> false);
        PlanCalm.Result calm = sections.calm(rough, 2);
        assertEquals(TICKS, calm.keys.length);
        assertTrue(sections.note(), calm.cost < 0.6 * rough.cost);
        assertEquals(calm.cost, PlanCalm.rate(world, null, origin, calm.keys, calm.yaws), 1.0e-9);
        assertTrue(goal.reached(play(calm.keys, calm.yaws)));
    }

    @Test
    public void aSectionCanEndExactlyWhereTheRouteWas() {
        FastPlayer end = end();
        double near = 0.0005;
        PlanCalm.Config config = new PlanCalm.Config();
        config.nanos = 1_000_000_000L;
        config.motion = new double[]{end.motionX - near, end.motionX + near, end.motionZ - near, end.motionZ + near};
        double[] rect = {end.posX - near, end.posX + near, end.posZ - near, end.posZ + near};
        WaveSearch.Goal goal = p -> Math.abs(p.posX - end.posX) < 2.0 * near && Math.abs(p.posZ - end.posZ) < 2.0 * near && Math.abs(p.motionX - end.motionX) < 2.0 * near
                && Math.abs(p.motionZ - end.motionZ) < 2.0 * near;
        PlanCalm.Result calm = PlanCalm.solve(world, null, origin, keys, yaws, goal, rect, config);
        assertTrue(calm.note, calm.found);
        assertTrue(calm.cost < PlanCalm.rate(world, null, origin, keys, yaws));
        assertTrue(goal.reached(play(calm.keys, calm.yaws)));
    }

    @Test
    public void aSectionTurnsTowardsTheTickBehindIt() {
        FastPlayer end = end();
        double[] rect = {end.posX - 0.1, end.posX + 0.1, end.posZ - 0.1, end.posZ + 0.1};
        WaveSearch.Goal goal = p -> p.onGround && p.posX >= rect[0] && p.posX <= rect[1] && p.posZ >= rect[2] && p.posZ <= rect[3];
        PlanCalm.Config config = new PlanCalm.Config();
        config.nanos = 1_000_000_000L;
        config.after = -50.0;
        PlanCalm.Result calm = PlanCalm.solve(world, null, origin, keys, yaws, goal, rect, config);
        assertTrue(calm.note, calm.found);
        assertEquals(-50.0, calm.yaws[TICKS - 1], 25.0);
        assertEquals(calm.cost, PlanCalm.rate(world, null, origin, calm.keys, calm.yaws) + Math.abs(-50.0 - calm.yaws[TICKS - 1]), 1.0e-3);
    }
}

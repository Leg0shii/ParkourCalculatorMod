package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanCalmTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final double[] RECT = {8.7, 10.3, 0.7, 2.3};

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = start();
    private final PlanCalm.Config config = new PlanCalm.Config();

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        return p;
    }

    private static ConstraintGoal goal(double y) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, RECT[0], RECT[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, RECT[2], RECT[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
        return new ConstraintGoal(box, y);
    }

    private void assertCalms(double y) {
        PlanSearch.Result route = new PlanSearch(world, null, from, goal(y), new PlanSearch.Config()).run();
        assertTrue(route.note, route.found);
        config.runs = 6;
        config.nanos = 20_000_000_000L;
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, route.keys, route.yaws, WaveRoute.reach(goal(y)), RECT, config);
        assertTrue(calm.note, calm.found);
        assertEquals(route.keys.length, calm.keys.length);
        assertTrue(PlanCalm.rate(from.yaw, calm.yaws) < PlanCalm.rate(from.yaw, route.yaws));
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < calm.keys.length; i++) {
            p.yaw = calm.yaws[i];
            movement.tick(p, calm.keys[i]);
        }
        assertTrue(WaveRoute.reach(goal(y)).reached(p));
    }

    private void path() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
    }

    @Test
    public void calmsTwoJumps() {
        path();
        world.set(9, 1, 1, STONE);
        assertCalms(2.0);
    }

    @Test
    public void calmsALadderClimb() {
        path();
        for (int y = 0; y <= 4; y++) {
            world.set(9, y, 1, STONE);
            if (y > 0) {
                world.set(8, y, 1, LADDER);
            }
        }
        assertCalms(5.0);
    }

    @Test
    public void leavesARouteThatMissesAlone() {
        path();
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, new int[5], new float[5], WaveRoute.reach(goal(2.0)), RECT, config);
        assertFalse(calm.found);
        assertEquals(5, calm.keys.length);
    }
}

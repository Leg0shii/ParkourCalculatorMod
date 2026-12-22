package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanCalmTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final BlockKind LEDGE = BlockKind.of("minecraft:stained_glass_pane", 0, 0.6F, new double[]{0.75, 0, 0, 1, 1, 1});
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
    public void calmsASwim() {
        for (int x = 0; x <= 8; x++) {
            for (int z = -1; z <= 1; z++) {
                boolean pool = x >= 2 && x <= 4 && z == 0;
                world.set(x, 0, z, pool ? WATER : STONE);
                world.set(x, -1, z, STONE);
            }
        }
        int[] keys = new int[80];
        float[] yaws = new float[80];
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        int n = 0;
        while ((p.posX < 6.0 || !p.onGround) && n < keys.length) {
            keys[n] = FastMovement.W | FastMovement.SPRINT | (p.posY < 1.0 ? FastMovement.JUMP : 0);
            yaws[n] = -90.0F + (n % 2 == 0 ? 12.0F : -12.0F);
            p.yaw = yaws[n];
            movement.tick(p, keys[n]);
            n++;
        }
        assertEquals("x " + p.posX, 1.0, p.posY, 0.0);
        double[] rect = {6.0, 7.0, 0.2, 0.8};
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, rect[0], rect[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, rect[2], rect[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        config.runs = 6;
        config.nanos = 20_000_000_000L;
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, Arrays.copyOf(keys, n), Arrays.copyOf(yaws, n),
                WaveRoute.reach(new ConstraintGoal(box, 1.0)), rect, config);
        assertTrue(calm.note, calm.found);
        assertTrue(calm.cost < 0.5 * PlanCalm.rate(from.yaw, Arrays.copyOf(yaws, n)));
    }

    @Test
    public void calmsAWalkThatStepsBackOverAGap() {
        for (int x = 0; x <= 7; x++) {
            world.set(x, 0, 0, x == 3 ? LEDGE : STONE);
        }
        int[] keys = new int[16];
        float[] yaws = new float[keys.length];
        Movement189 movement = new Movement189(world);
        movement.setPosition(from, 0.64, 1.0, 0.5);
        FastPlayer p = from.copy();
        int over = 0;
        for (int t = 0; t < keys.length; t++) {
            keys[t] = FastMovement.W | FastMovement.SPRINT;
            yaws[t] = -90.0F + (t % 2 == 0 ? 6.0F : -6.0F);
            p.yaw = yaws[t];
            over += p.posX > 3.3 && p.posX < 3.45 ? 1 : 0;
            movement.tick(p, keys[t]);
            assertTrue(p.onGround);
            assertEquals(1.0, p.posY, 0.0);
        }
        assertEquals(1, over);
        double[] rect = {p.posX - 0.005, p.posX + 1.0, 0.2, 0.8};
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, rect[0], rect[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, rect[2], rect[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        config.runs = 6;
        config.nanos = 20_000_000_000L;
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, keys, yaws, WaveRoute.reach(new ConstraintGoal(box, 1.0)), rect, config);
        assertTrue(calm.note, calm.found);
        assertTrue(calm.cost < 0.5 * PlanCalm.rate(from.yaw, yaws));
    }

    @Test
    public void leavesARouteThatMissesAlone() {
        path();
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, new int[5], new float[5], WaveRoute.reach(goal(2.0)), RECT, config);
        assertFalse(calm.found);
        assertEquals(5, calm.keys.length);
    }
}

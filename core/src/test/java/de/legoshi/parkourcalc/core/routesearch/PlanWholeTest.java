package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanWholeTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});

    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private final PlanWhole.Config config = new PlanWhole.Config();

    @Before
    public void runUp() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        new Movement189(world).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        config.maxTicks = 48;
        config.mostTouches = 1;
        config.onlyWithLadder = false;
    }

    private static ConstraintGoal on(double x, double z, double y) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, x - 0.3, x + 1.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, z - 0.3, z + 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
        return new ConstraintGoal(box, y);
    }

    private PlanWhole.Result lands(double x, double z, double y) {
        PlanWhole.Result r = new PlanWhole(world, null, from, on(x, z, y), config).run();
        assertTrue(r.notes.toString(), r.ticks > 0);
        assertEquals(r.ticks, r.keys.length);
        assertEquals(r.ticks, r.yaws.length);
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < r.ticks; i++) {
            p.yaw = r.yaws[i];
            movement.tick(p, r.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(y, p.posY, 1.0e-9);
        assertTrue(Math.abs(p.posX - x - 0.5) <= 0.8 && Math.abs(p.posZ - z - 0.5) <= 0.8);
        return r;
    }

    private void twoJumps() {
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
    }

    private void tower() {
        for (int y = 0; y <= 4; y++) {
            world.set(6, y, 0, STONE);
            world.set(5, y, 0, y == 0 ? world.at(5, y, 0) : LADDER);
        }
    }

    @Test
    public void landsTwoJumpsAndRepeats() {
        twoJumps();
        PlanWhole.Result first = lands(9, 1, 2.0);
        PlanWhole.Result second = lands(9, 1, 2.0);
        assertArrayEquals(first.keys, second.keys);
        assertArrayEquals(first.yaws, second.yaws, 0.0F);
    }

    @Test
    public void isNeverLongerThanThePlanSearch() {
        twoJumps();
        int known = new PlanSearch(world, null, from, on(9, 1, 2.0), new PlanSearch.Config()).run().ticks;
        assertTrue(lands(9, 1, 2.0).ticks <= known);
    }

    @Test
    public void climbsALadderToATopNoJumpReaches() {
        tower();
        assertEquals(46, lands(6, 0, 5.0).ticks);
    }

    @Test
    public void kicksOffAWallInFloatingWaterToAGoalNoJumpReaches() {
        world.set(7, 1, 0, STONE);
        for (int y = 0; y <= 3; y++) {
            world.set(5, y, -1, STONE);
        }
        assertEquals(-1, new PlanWhole(world, null, from, on(7, 0, 2.0), config).run().ticks);
        world.set(5, 1, 0, WATER);
        assertEquals(26, lands(7, 0, 2.0).ticks);
    }
}

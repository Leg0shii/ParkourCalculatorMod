package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanWholeTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});

    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);

    private static final double TIGHT = 2.0e-3;
    private static final int PATHS = 8;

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
        pool();
        world.set(5, 1, 0, BlockKind.EMPTY);
        assertEquals(-1, new PlanWhole(world, null, from, on(7, 0, 2.0), config).run().ticks);
        world.set(5, 1, 0, WATER);
        assertEquals(26, lands(7, 0, 2.0).ticks);
    }

    private void pool() {
        world.set(7, 1, 0, STONE);
        for (int y = 0; y <= 3; y++) {
            world.set(5, y, -1, STONE);
        }
        world.set(5, 1, 0, WATER);
    }

    private void beyondThePool() {
        pool();
        world.set(7, 1, 0, BlockKind.EMPTY);
        for (int x = 8; x <= 9; x++) {
            for (int z = -3; z <= 3; z++) {
                world.set(x, 0, z, SLAB);
            }
        }
    }

    private PlanWhole from(double x, double z, int ticks) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, x, x + 0.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, z, z + 0.6, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 0.5));
        config.leastTicks = ticks;
        config.maxTicks = ticks;
        return new PlanWhole(world, null, from, new ConstraintGoal(box, 0.5), config);
    }

    @Test
    public void pushesNoHarderThanWaterAllowsInTheTickItIsEntered() {
        beyondThePool();
        assertEquals(31, from(8.63, 0.8, 31).run().ticks);
        assertEquals(32, from(9.17, -0.3, 32).run().ticks);
        assertTrue(from(8.665, 0.8, 31).misses(31, () -> false).open.isEmpty());
        assertTrue(from(9.2, -0.3, 32).misses(32, () -> false).open.isEmpty());
    }

    private FastPlayer swims(Random random, int[] ticks) {
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        double wide = random.nextInt(3) * 4.0;
        double edge = 2.5 + 0.8 * random.nextDouble();
        double across = 40.0 * (random.nextDouble() - 0.5);
        double after = 60.0 * (random.nextDouble() - 0.5);
        double press = 20.0 + 60.0 * random.nextDouble();
        boolean leapt = false;
        boolean kicked = false;
        for (int t = 0; t < 45; t++) {
            boolean leaps = p.onGround && !leapt && p.posX > edge;
            leapt |= leaps;
            boolean strokes = p.inWater && random.nextInt(4) != 0;
            double heading = -90.0 + (kicked ? after : p.inWater ? -press : across * p.posX / 5.0) + wide * random.nextGaussian();
            p.yaw = (float) (heading + (leaps ? 0.0 : 45.0));
            movement.tick(p, FastMovement.W | FastMovement.SPRINT | (leaps ? 0 : FastMovement.A) | (leaps || strokes ? FastMovement.JUMP : 0));
            kicked |= p.inWater && p.collidedHorizontally && p.motionY == PlanPool.KICK;
            ticks[0] = t + 1;
            if (leapt && p.onGround) {
                return kicked && p.posY == 0.5 ? p : null;
            }
        }
        return null;
    }

    @Test
    public void neverRefusesARandomRealPathOutOfWater() {
        beyondThePool();
        Random random = new Random(7L);
        int tried = 0;
        for (int i = 0; i < 100000 && tried < PATHS; i++) {
            int[] ticks = new int[1];
            FastPlayer end = swims(random, ticks);
            if (end == null) {
                continue;
            }
            tried++;
            double x = end.posX - end.motionX / 0.91F;
            double z = end.posZ - end.motionZ / 0.91F;
            List<Constraint> box = new ArrayList<Constraint>();
            box.add(Constraint.range(Constraint.Field.X, x - TIGHT, x + TIGHT, true, true));
            box.add(Constraint.range(Constraint.Field.Z, z - TIGHT, z + TIGHT, true, true));
            box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 0.5));
            PlanWhole.Misses misses = new PlanWhole(world, null, from, new ConstraintGoal(box, 0.5), config).misses(ticks[0], () -> false);
            boolean open = false;
            for (String plan : misses.plans) {
                open |= plan.contains("L");
            }
            assertTrue("path " + i + ", " + tried + ", of " + ticks[0] + " ticks to " + x + " " + z + " " + misses.plans, open);
        }
        assertEquals(PATHS, tried);
    }

    @Test
    public void keepsTheWayThatSwimsOneMoreTickAfterTheKick() {
        assertCourse("water-kick", 28);
        assertCourse("pool-fall", 49);
    }

    private static void assertCourse(String name, int ticks) {
        RouteCourseFile course = RouteCourseFile.named(name);
        PlanWhole.Config kicks = new PlanWhole.Config();
        kicks.leastTicks = ticks;
        kicks.maxTicks = ticks;
        kicks.mostTouches = 3;
        kicks.onlyWithLadder = false;
        PlanWhole.Result found = new PlanWhole(course.world, null, course.start.copy(), course.goal, kicks).run();
        assertEquals(name, ticks, found.ticks);
        FastPlayer p = course.start.copy();
        Movement189 movement = Movement189.on(course.world);
        for (int t = 0; t < ticks; t++) {
            p.yaw = found.yaws[t];
            movement.tick(p, found.keys[t]);
        }
        assertTrue(name, WaveRoute.reach(course.goal).reached(p));
    }
}

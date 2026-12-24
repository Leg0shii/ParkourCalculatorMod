package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PlanSearchTest {

    @BeforeClass
    public static void everyStepCounts() {
        PlanSearch.strict = true;
    }

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});

    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});

    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});

    private static final BlockKind TRAPDOOR = BlockKind.of("minecraft:trapdoor", 0, 0.6F, new double[]{0, 0, 0, 1, 0.1875, 1});

    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);

    private static final BlockKind SLIME = BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1});

    private static final BlockKind CARPET = BlockKind.of("minecraft:carpet", 0, 0.6F, new double[]{0, 0, 0, 1, 0.0625, 1});

    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);

    private static final BlockKind WEB = BlockKind.of("minecraft:web", 0, 0.6F, new double[0]);

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final PlanSearch.Config config = new PlanSearch.Config();
    private final List<Integer> lengths = new ArrayList<Integer>();
    private final FastPlayer from = start();

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        Movement189 movement = new Movement189(new FastWorld(0, 0, 0, 1, 1, 1));
        movement.setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        return p;
    }

    private static ConstraintGoal on(double x, double z, double y) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, x - 0.3, x + 1.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, z - 0.3, z + 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
        return new ConstraintGoal(box, y);
    }

    private static ConstraintGoal at(FastPlayer end) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, end.posX - 0.01, end.posX + 0.01, true, true));
        box.add(Constraint.range(Constraint.Field.Z, end.posZ - 0.01, end.posZ + 0.01, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, end.posY));
        return new ConstraintGoal(box, end.posY);
    }

    private PlanSearch search(ConstraintGoal goal) {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
        return new PlanSearch(world, null, from, goal, config);
    }

    @Test
    public void aStoppedSearchEndsWithTheStopItself() {
        CancellationException stop = new CancellationException("stopped");
        PlanSearch search = search(on(6, 0, 1.0));
        config.onRoute = (keys, yaws) -> {
            throw stop;
        };
        try {
            search.run();
            fail("the stop was lost");
        } catch (IllegalStateException e) {
            assertSame(stop, e);
        }
    }

    private void assertLands(PlanSearch.Result r, double x, double z, double y) {
        assertLands(r, x, z, y, 0.0);
    }

    private void assertLands(PlanSearch.Result r, double x, double z, double y, double past) {
        FastPlayer p = new FastPlayer();
        p.copyFrom(from);
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < r.ticks; i++) {
            p.yaw = r.yaws[i];
            movement.tick(p, r.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(y, p.posY, 1.0e-9);
        assertTrue(Math.abs(p.posX - x - 0.5) <= 0.8 + past && Math.abs(p.posZ - z - 0.5) <= 0.8);
    }

    @Test
    public void refusesAGoalThatNoRunCanReachInTime() {
        config.maxTicks = 20;
        PlanSearch.Result r = search(on(29, 1, 2.0)).run();
        assertFalse(r.covered);
        assertEquals("not covered: goal out of reach", r.note);
    }

    @Test
    public void provesNothingBeyondTheLongestLength() {
        FastWorld high = new FastWorld(-20, -10, -20, 70, 90, 20);
        high.set(0, 69, 0, STONE);
        high.set(30, 0, 0, STONE);
        new Movement189(high).setPosition(from, 0.5, 70.0, 0.5);
        config.proves = true;
        config.maxWork = 3_000_000L;
        PlanSearch.Result r = new PlanSearch(high, null, from, on(30, 0, 1.0), config).run();
        assertFalse(r.found);
    }

    private PlanKept.Contact firstLanding(PlanSearch.Result r) {
        return landings(r, 0).get(0);
    }

    private List<PlanKept.Contact> landings(PlanSearch.Result r, int later) {
        List<PlanKept.Contact> out = new ArrayList<PlanKept.Contact>();
        FastPlayer p = new FastPlayer();
        p.copyFrom(from);
        Movement189 movement = new Movement189(world);
        for (int t = 0, leave = 0; t < r.ticks; t++) {
            p.yaw = r.yaws[t];
            movement.tick(p, r.keys[t]);
            if (p.onGround && t + 1 - leave > 1) {
                out.add(new PlanKept.Contact(leave + later, t + 1 + later, p.copy()));
            }
            leave = p.onGround ? t + 1 : leave;
        }
        return out;
    }

    @Test
    public void keepsTheTicksOfAJumpAndMovesItsLanding() {
        PlanSearch.Result free = search(on(9, 1, 2.0)).run();
        PlanKept.Contact first = firstLanding(free);
        config.byOrder = false;
        config.kept = Collections.singletonList(new PlanKept.Contact(first.leave + 1, first.tick + 1, first.landed));
        PlanSearch.Result later = new PlanSearch(world, null, from, on(9, 1, 2.0), config).run();
        assertTrue(later.found);
        assertLands(later, 9, 1, 2.0);
        PlanKept.Contact kept = firstLanding(later);
        assertEquals(first.leave + 1, kept.leave);
        assertEquals(first.tick + 1, kept.tick);
        assertTrue(later.ticks > free.ticks);
    }

    @Test
    public void takesOneTickOutOfARouteAndKeepsItsContacts() {
        PlanSearch.Result free = search(on(9, 1, 2.0)).run();
        PlanKept.Contact first = firstLanding(free);
        config.byOrder = false;
        config.shifted = landings(free, 1);
        config.leastTicks = free.ticks;
        config.maxTicks = free.ticks;
        PlanSearch.Result shorter = new PlanSearch(world, null, from, on(9, 1, 2.0), config).run();
        assertTrue(shorter.found);
        assertLands(shorter, 9, 1, 2.0);
        assertEquals(free.ticks, shorter.ticks);
        PlanKept.Contact kept = firstLanding(shorter);
        assertTrue(kept.tick == first.tick || kept.tick == first.tick + 1);
    }

    @Test
    public void provesAGoalUnderTheStart() {
        config.proves = true;
        PlanSearch.Result r = search(on(0, 0, 1.0)).run();
        assertTrue(r.note, r.found);
        assertEquals(1, r.ticks);
    }

    @Test
    public void landsOnTheLastBitOfACornerOutOfTheAir() {
        from.sprinting = true;
        from.onGround = false;
        from.jumpMovementFactor = 0.026F;
        from.prevMoveForward = 1.0F;
        new Movement189(world).setPosition(from, 1.470910507515, 1.65658248110962, -0.530279679804);
        from.motionX = -0.15613490034644265;
        from.motionY = -0.5169479491049732;
        from.motionZ = 0.20896294088225353;
        world.set(0, 0, 0, STONE);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(0, 0, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertEquals(2, r.ticks);
    }

    @Test
    public void stepsBackOntoItsBlockForARunUp() {
        world.set(0, 5, 0, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1}));
        world.set(1, 5, 0, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 0.125, 1, 1}));
        world.set(6, -8, 8, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1}));
        new Movement189(world).setPosition(from, 1.370680009656, 6.0, -0.300067463613);
        from.motionX = -0.03288913730679145;
        from.motionY = -0.0784000015258789;
        from.motionZ = -0.12001266039208135;
        from.onGround = true;
        config.proves = true;
        PlanSearch.Result r = new PlanSearch(world, null, from, on(6, 8, -7.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 6, 8, -7.0);
        assertEquals(r.note, 36, r.ticks);
    }

    @Test
    public void climbsAStairByTheVeryEdgeOfEveryStep() {
        BlockKind step = BlockKind.of("minecraft:stone_slab", 8, 0.6F, new double[]{0, 0.5, 0, 1, 1, 1});
        world.set(0, 0, 0, step);
        for (int i = 0; i < 4; i++) {
            world.set(0, 1 + i, 1 + 3 * i, step);
        }
        world.set(0, 5, 15, step);
        new Movement189(world).setPosition(from, 0.4992758342632, 1.0, -0.2524187936971);
        config.proves = true;
        PlanSearch.Result r = new PlanSearch(world, null, from, on(0, 15, 6.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 0, 15, 6.0);
        assertEquals(r.note, 45, r.ticks);
    }

    @Test
    public void landsTwoJumpsAndRepeats() {
        PlanSearch.Result first = search(on(9, 1, 2.0)).run();
        assertTrue(first.note, first.found);
        assertLands(first, 9, 1, 2.0);
        assertTrue(first.firstPossibleTick <= first.ticks);
        assertEquals(first.ticks, (int) lengths.get(lengths.size() - 1));
        PlanSearch.Result second = search(on(9, 1, 2.0)).run();
        assertArrayEquals(first.keys, second.keys);
        assertArrayEquals(first.yaws, second.yaws, 0.0F);
        assertEquals(first.work, second.work);
    }

    @Test
    public void resumesAKnownRouteAtTheSameLength() {
        PlanSearch.Result known = search(on(9, 1, 2.0)).run();
        PlanSearch siblings = search(on(9, 1, 2.0));
        lengths.clear();
        config.siblings = true;
        config.ownOrders = false;
        config.leastTicks = known.ticks;
        config.maxTicks = known.ticks;
        config.maxWork = 3_000_000L;
        config.given.add(new PlanSearch.Given(known.keys, known.yaws));
        PlanSearch.Result last = siblings.run();
        assertTrue(last.note, last.found);
        assertLands(last, 9, 1, 2.0);
        assertTrue("" + lengths, lengths.size() > 1);
        for (int ticks : lengths) {
            assertEquals(known.ticks, ticks);
        }
    }

    @Test
    public void findsNothingBelowTheIncumbent() {
        PlanSearch.Result free = search(on(6, 0, 1.0)).run();
        assertTrue(free.note, free.found);
        lengths.clear();
        PlanSearch bounded = search(on(6, 0, 1.0));
        bounded.shorterThan(free.ticks);
        assertFalse(bounded.run().found);
        assertTrue(lengths.isEmpty());
    }

    @Test
    public void aStopWhileLookingForDetoursLeavesTheLengthOpen() {
        config.proves = true;
        FastWorld high = new FastWorld(-20, -10, -20, 30, 80, 20);
        high.set(0, 64, 0, STONE);
        high.set(4, 0, 0, STONE);
        high.set(2, 0, 8, STONE);
        new Movement189(high).setPosition(from, 0.5, 65.0, 0.5);
        boolean[] stopped = new boolean[1];
        config.cancelled = () -> stopped[0];
        PlanSearch.Result whole = new PlanSearch(high, null, from, on(4, 0, 1.0), config).run();
        assertTrue(whole.bound.note(whole.ticks), whole.bound.shortest(whole.ticks));
        config.cancelled = () -> {
            for (StackTraceElement at : stopped[0] ? new StackTraceElement[0] : new Throwable().getStackTrace()) {
                stopped[0] |= at.getMethodName().equals("detours");
            }
            return stopped[0];
        };
        PlanSearch.Result cut = new PlanSearch(high, null, from, on(4, 0, 1.0), config).run();
        assertTrue(stopped[0]);
        assertEquals(whole.ticks, cut.ticks);
        assertFalse(cut.bound.shortest(cut.ticks));
    }

    @Test
    public void severalThreadsReachTheSameLength() {
        int alone = search(on(9, 1, 2.0)).run().ticks;
        config.threads = 3;
        PlanSearch.Result together = search(on(9, 1, 2.0)).run();
        assertEquals(alone, together.ticks);
        assertLands(together, 9, 1, 2.0);
    }

    @Test
    public void climbsALadderToATopNoJumpReaches() {
        assertClimbs();
    }

    @Test
    public void climbsAtTheSideOfABlockDiagonalToTheLadder() {
        world.set(0, 0, 0, STONE);
        world.set(1, 0, 0, STONE);
        for (int y : new int[]{0, 1, 3, 4}) {
            world.set(1, y, 1, STONE);
        }
        for (int y = 0; y <= 2; y++) {
            world.set(2, y, 0, LADDER);
            world.set(3, y, 0, STONE);
        }
        from.motionX = 0.09698571931551614;
        from.sprinting = true;
        config.proves = true;
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
        config.cancelled = () -> lengths.contains(16);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(3, 0, 3.0), config).run();
        assertEquals(r.note, 16, r.ticks);
        assertLands(r, 3, 0, 3.0);
    }

    @Test
    public void climbsFromAStartOnTheLadder() {
        Movement189 movement = new Movement189(world);
        movement.setPosition(from, 5.575, 2.3, 0.5);
        from.motionY = -0.2;
        from.onGround = false;
        from.medium = Movement189.MEDIUM_LADDER;
        assertClimbs();
    }

    @Test
    public void runsAlongAVineOntoTheTopOfALadderBehindACorner() {
        world.set(0, 1, 0, BlockKind.of("minecraft:vine", 8, 0.6F, new double[0]));
        world.set(1, 1, 0, STONE);
        world.set(1, 3, 0, STONE);
        world.set(1, 1, 1, BlockKind.of("minecraft:ladder", 3, 0.6F, new double[]{0, 0, 0, 1, 1, 0.125}));
        Movement189 movement = new Movement189(world);
        movement.setPosition(from, 0.699999988079071, 1.0571066, 0.1988856);
        from.motionY = 0.1176;
        from.motionZ = 0.0547;
        from.onGround = false;
        from.sprinting = true;
        from.collidedHorizontally = true;
        from.medium = Movement189.MEDIUM_LADDER;
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
        config.cancelled = () -> lengths.contains(12);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(1, 1, 2.0), config).run();
        assertEquals(r.note, 12, r.ticks);
        assertLands(r, 1, 1, 2.0);
    }

    @Test
    public void kicksOffAWallInFloatingWaterToAGoalNoJumpReaches() {
        ConstraintGoal goal = on(8, 0, 2.0);
        search(goal);
        world.set(6, 0, 0, AIR);
        world.set(9, 1, 1, AIR);
        world.set(8, 1, 0, STONE);
        assertFalse(new PlanSearch(world, null, from, goal, config).run().covered);
        world.set(5, 1, 0, WATER);
        world.set(5, 1, -1, STONE);
        config.cancelled = () -> !lengths.isEmpty();
        PlanSearch.Result r = new PlanSearch(world, null, from, goal, config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 8, 0, 2.0);
    }

    @Test
    public void bouncesOnASlimeBlockBetweenOtherBlocks() {
        ConstraintGoal goal = on(8, 0, 3.0);
        search(goal);
        for (int y = 1; y <= 3; y++) {
            world.set(0, y, 0, STONE);
        }
        new Movement189(world).setPosition(from, 0.5, 4.0, 0.5);
        world.set(9, 1, 1, AIR);
        world.set(8, 2, 0, STONE);
        config.maxWork = 20_000_000L;
        for (int z = -1; z <= 1; z++) {
            for (int x = 3; x <= 7; x++) {
                world.set(x, 0, z, STONE);
            }
        }
        assertFalse(new PlanSearch(world, null, from, goal, config).run().found);
        world.set(5, 0, 0, SLIME);
        config.cancelled = () -> !lengths.isEmpty();
        PlanSearch.Result r = new PlanSearch(world, null, from, goal, config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 8, 0, 3.0);
    }

    @Test
    public void bouncesOffASlimeBlockFarBelow() {
        for (int y = 1; y <= 9; y++) {
            world.set(0, y, 0, STONE);
        }
        world.set(8, 5, 0, STONE);
        new Movement189(world).setPosition(from, 0.5, 10.0, 0.5);
        for (int z = -1; z <= 1; z++) {
            for (int x = 3; x <= 5; x++) {
                world.set(x, 0, z, SLIME);
            }
        }
        config.cancelled = () -> !lengths.isEmpty();
        PlanSearch.Result r = new PlanSearch(world, null, from, on(8, 0, 6.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 8, 0, 6.0);
    }

    @Test
    public void bouncesWhereEveryOtherWayIsLonger() {
        for (int y = 1; y <= 9; y++) {
            world.set(0, y, 0, STONE);
        }
        world.set(8, 5, 0, STONE);
        new Movement189(world).setPosition(from, 0.5, 10.0, 0.5);
        for (int z = -1; z <= 1; z++) {
            for (int x = 3; x <= 5; x++) {
                world.set(x, 0, z, SLIME);
            }
        }
        config.cancelled = () -> !lengths.isEmpty();
        PlanSearch.Result alone = new PlanSearch(world, null, from, on(8, 0, 6.0), config).run();
        assertTrue(alone.note, alone.found);
        lengths.clear();
        world.set(1, 8, -6, STONE);
        world.set(7, 6, -5, STONE);
        config.maxTicks = alone.ticks;
        config.mapTicks = 3 * alone.ticks;
        PlanSearch.Result r = new PlanSearch(world, null, from, on(8, 0, 6.0), config).run();
        assertTrue(alone.ticks + " ticks, then " + r.note, r.found);
        assertTrue(alone.ticks + " ticks, then " + r.note, r.firstPossibleTick > alone.ticks);
        assertLands(r, 8, 0, 6.0);
    }

    @Test
    public void landsOnABlockTheGameStepsOntoFromBelow() {
        for (int x = 1; x <= 4; x++) {
            for (int z = -1; z <= 1; z++) {
                world.set(x, 0, z, SLAB);
            }
        }
        world.set(0, 1, 0, STONE);
        world.set(5, 0, 0, STONE);
        new Movement189(world).setPosition(from, 0.5, 2.0, 0.5);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(5, 0, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertEquals(16, r.ticks);
        assertLands(r, 5, 0, 1.0);
    }

    @Test
    public void isHeldHardlyAboveTheFloorByASlabItSlipsPast() {
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                world.set(x, 0, z, STONE);
            }
        }
        world.set(0, 1, 0, SLAB);
        Movement189 movement = new Movement189(world);
        movement.setPosition(from, 1.75, 1.5 - 0.0784000015258789, 1.0);
        from.motionX = -0.2;
        from.motionY = -0.15523200451660202;
        from.motionZ = 0.13;
        from.onGround = false;
        FastPlayer end = new FastPlayer();
        end.copyFrom(from);
        for (int t = 0; t < 3; t++) {
            movement.tick(end, 0);
        }
        assertTrue(end.onGround);
        assertEquals(1.0358, end.posY, 1.0e-4);
        PlanSearch.Result r = new PlanSearch(world, null, from, at(end), config).run();
        assertTrue(r.note, r.found);
        assertEquals(3, r.ticks);
    }

    @Test
    public void jumpsOutOfATrapdoorThatClosedOnThePlayer() {
        world.set(0, 0, 0, STONE);
        world.set(0, 2, 0, TRAPDOOR);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(0, 0, 2.1875), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 0, 0, 2.1875);
    }

    @Test
    public void bouncesOnACarpetOverASlimeBlock() {
        for (int x = 3; x <= 7; x++) {
            for (int z = -1; z <= 1; z++) {
                world.set(x, 0, z, STONE);
                world.set(x, 1, z, CARPET);
            }
        }
        world.set(0, 3, 0, STONE);
        world.set(8, 2, 0, STONE);
        new Movement189(world).setPosition(from, 0.5, 4.0, 0.5);
        config.maxWork = 20_000_000L;
        assertFalse(new PlanSearch(world, null, from, on(8, 0, 3.0), config).run().found);
        world.set(5, 0, 0, SLIME);
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
        config.cancelled = () -> !lengths.isEmpty();
        PlanSearch.Result r = new PlanSearch(world, null, from, on(8, 0, 3.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 8, 0, 3.0);
    }

    @Test
    public void endsPastTheEdgeOfTheBlockItLandsOn() {
        world.set(0, 0, 0, STONE);
        world.set(3, 0, 0, STONE);
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 4.35, 4.6, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 0.0, 1.0, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        PlanSearch.Result r = new PlanSearch(world, null, from, new ConstraintGoal(box, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 3, 0, 1.0, 0.3);
    }

    @Test
    public void walksALittleSofterIntoTheCornerOfABlock() {
        world.set(-1, -3, -3, STONE);
        assertCatchesTheLadderAfterASofterStep();
    }

    @Test
    public void catchesALadderBelowTheLowestFloor() {
        assertCatchesTheLadderAfterASofterStep();
    }

    private void assertCatchesTheLadderAfterASofterStep() {
        world.set(0, 0, 0, BlockKind.of("minecraft:ladder", 3, 0.6F, new double[]{0, 0, 0, 1, 1, 0.125}));
        world.set(4, 0, 3, BlockKind.of("minecraft:ladder", 2, 0.6F, new double[]{0, 0, 0.875, 1, 1, 1}));
        world.set(4, 0, 4, STONE);
        world.set(4, 3, 4, STONE);
        for (int y = 0; y <= 2; y++) {
            world.set(0, y, -1, STONE);
        }
        world.set(4, -2, 4, STONE);
        new Movement189(world).setPosition(from, 1.0583012686065558, 1.0, 0.33546550625396776);
        from.motionX = 0.15098134404162034;
        from.motionZ = -0.004981403457558844;
        from.sprinting = true;
        from.sprintingTicksLeft = 500;
        from.jumpMovementFactor = 0.025999999F;
        from.moveForward = 0.98F;
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
        config.cancelled = () -> lengths.contains(23);
        config.maxWork = 400_000L;
        PlanSearch.Result r = new PlanSearch(world, null, from, on(4, 4, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertEquals(23, r.ticks);
        assertLands(r, 4, 4, 1.0);
    }

    @Test
    public void landsAfterAWallStopsTheFall() {
        for (int y = -2; y <= 8; y++) {
            for (int z = -1; z <= 1; z++) {
                world.set(1, y, z, STONE);
            }
        }
        world.set(0, 0, 2, STONE);
        new Movement189(world).setPosition(from, 0.6, 4.0, 0.5);
        from.motionX = 0.25;
        from.motionY = -0.2;
        from.motionZ = 0.15;
        from.onGround = false;
        PlanSearch.Result r = new PlanSearch(world, null, from, on(0, 2, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertEquals(8, r.ticks);
        assertLands(r, 0, 2, 1.0);
    }

    @Test
    public void catchesABlockItsFirstTickOnlyJustReaches() {
        world.set(1, 0, 1, STONE);
        new Movement189(world).setPosition(from, 2.4705, 1.65658248110962, 0.4701);
        from.motionX = -0.15613490034644265;
        from.motionY = -0.5169479491049732;
        from.motionZ = 0.20896294088225353;
        from.onGround = false;
        from.sprinting = true;
        from.moveForward = 0.98F;
        from.jumpMovementFactor = 0.026F;
        PlanSearch.Result r = new PlanSearch(world, null, from, on(1, 1, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertEquals(2, r.ticks);
        assertLands(r, 1, 1, 1.0);
    }

    @Test
    public void goesOnAfterAWallItCannotAvoid() {
        for (int x = -1; x <= 7; x++) {
            for (int z = -1; z <= 4; z++) {
                boolean way = x == 0 && z >= 0 && z <= 3 || z == 3 && x >= 0 && x <= 6;
                world.set(x, 0, z, STONE);
                world.set(x, 1, z, way ? AIR : STONE);
                world.set(x, 2, z, way ? AIR : STONE);
                world.set(x, 3, z, x == 0 && z == 0 ? AIR : STONE);
            }
        }
        new Movement189(world).setPosition(from, 0.40172, 1.96637, 0.66832);
        from.motionX = 0.0001;
        from.motionY = -0.2305;
        from.motionZ = 0.2113;
        from.onGround = false;
        from.sprinting = true;
        from.moveForward = 0.98F;
        from.jumpMovementFactor = 0.026F;
        config.cancelled = () -> !lengths.isEmpty();
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(5, 3, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 5, 3, 1.0);
    }

    @Test
    public void standsOnTheRimOfASlimeBlockLikeOnStone() {
        world.set(0, 0, 0, SLIME);
        world.set(5, 0, 0, STONE);
        new Movement189(world).setPosition(from, 1.15, 1.0, 0.5);
        config.cancelled = () -> !lengths.isEmpty();
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(5, 0, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 5, 0, 1.0);
    }

    @Test
    public void everyFastFallTheGameLandsIsWithinReach() {
        world.set(0, 0, 0, STONE);
        Movement189 movement = new Movement189(world);
        int landed = 0;
        for (int i = 5; i < 150; i++) {
            FastPlayer p = new FastPlayer();
            movement.setPosition(p, 0.5, 2.249, 1.3 + 0.01 * i);
            p.motionY = -0.0784000015258789;
            p.motionZ = -0.25;
            FastPlayer start = new FastPlayer();
            start.copyFrom(p);
            p.yaw = 180.0F;
            int ticks = 0;
            while (!p.onGround && p.posY > 0.5) {
                movement.tick(p, FastMovement.W | FastMovement.SPRINT);
                ticks++;
            }
            if (p.onGround) {
                landed++;
                ConstraintGoal goal = at(p);
                int first = new PlanForward(new PlanMap(world, start, goal.region(), false), ticks + 2, () -> false).seekGoal();
                assertTrue(i + " lands after " + ticks + ", said " + first, first >= 0 && first <= ticks);
            }
        }
        assertTrue(landed > 50);
    }

    @Test
    public void slipsPastACornerInsteadOfWaitingBehindIt() {
        for (int x = 0; x <= 1; x++) {
            world.set(x, 0, 0, STONE);
            world.set(x, 0, 1, STONE);
        }
        for (int y = 1; y <= 3; y++) {
            world.set(0, y, 1, STONE);
        }
        world.set(-2, 0, 3, STONE);
        new Movement189(world).setPosition(from, 1.45, 1.0, 0.5);
        from.motionZ = 0.3;
        PlanSearch.Result r = new PlanSearch(world, null, from, on(-2, 3, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertEquals(16, r.ticks);
        assertLands(r, -2, 3, 1.0);
    }

    @Test
    public void runsIntoTheEdgeOfALowCeilingToDropBelowIt() {
        for (int z = -1; z <= 5; z++) {
            world.set(0, z <= 0 ? 0 : -1, z, STONE);
            world.set(0, z <= 1 ? 3 : 2, z, STONE);
            for (int y = -1; y <= 3; y++) {
                world.set(-1, y, z, STONE);
                world.set(1, y, z, STONE);
            }
        }
        new Movement189(world).setPosition(from, 0.4, 1.0, 0.606);
        from.motionZ = 0.226;
        PlanSearch.Result r = new PlanSearch(world, null, from, on(0, 2, 0.0), config).run();
        assertTrue(r.note, r.found);
        assertEquals(7, r.ticks);
        assertLands(r, 0, 2, 0.0);
    }

    private void assertClimbs() {
        for (int y = 1; y <= 4; y++) {
            world.set(6, y, 0, STONE);
            world.set(5, y, 0, LADDER);
        }
        config.cancelled = () -> !lengths.isEmpty();
        PlanSearch.Result r = search(on(6, 0, 5.0)).run();
        assertTrue(r.note, r.found);
        assertLands(r, 6, 0, 5.0);
    }

    @Test
    public void jumpsHigherWithJumpBoost() {
        assertFalse(search(on(3, 0, 3.0)).run().found);
        from.jumpBoost = 2;
        world.set(3, 2, 0, STONE);
        PlanSearch.Result r = search(on(3, 0, 3.0)).run();
        assertTrue(r.note, r.found);
        assertLands(r, 3, 0, 3.0);
    }

    @Test
    public void landsOnABlockThatAppearsLater() {
        floor();
        assertLandsOnceItIsThere(5, 0, 24, 25);
    }

    @Test
    public void waitsOnTheWayForABlockThatAppearsLater() {
        floor();
        world.set(6, 0, 0, STONE);
        assertLandsOnceItIsThere(10, 0, 44, 45);
    }

    @Test
    public void landsAfterALadderOnABlockThatAppearsLater() {
        floor();
        world.set(6, 0, 0, STONE);
        for (int y = 1; y <= 4; y++) {
            world.set(6, y, 0, STONE);
            world.set(5, y, 0, LADDER);
        }
        config.cancelled = () -> !lengths.isEmpty();
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
        assertLandsOnceItIsThere(9, 4, 50, 0);
    }

    private void floor() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
    }

    private void assertLandsOnceItIsThere(int x, int y, int since, int ticks) {
        FastWorld later = world.copy();
        later.set(x, y, 0, STONE);
        FastWorld[] timeline = new FastWorld[config.maxTicks + 2];
        for (int t = 0; t < timeline.length; t++) {
            timeline[t] = t < since ? world : later;
        }
        PlanSearch.Result r = new PlanSearch(world, timeline, from, on(x, 0, y + 1.0), config).run();
        assertTrue(r.note, r.found);
        assertTrue(r.ticks > since);
        assertTrue(r.ticks + " ticks", ticks == 0 || r.ticks == ticks);
        FastPlayer p = new FastPlayer();
        p.copyFrom(from);
        for (int i = 0; i < r.ticks; i++) {
            p.yaw = r.yaws[i];
            new Movement189(timeline[i]).tick(p, r.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(y + 1.0, p.posY, 1.0e-9);
    }

    @Test
    public void jumpsUpThroughATrapdoorThatClosesAroundThePlayer() {
        assertClimbsOutThroughTheTrapdoor(3);
    }

    @Test
    public void jumpsUpThroughATrapdoorItStartsIn() {
        assertClimbsOutThroughTheTrapdoor(0);
    }

    private void assertClimbsOutThroughTheTrapdoor(int since) {
        world.set(0, 0, 0, STONE);
        for (int y = 1; y <= 4; y++) {
            world.set(-1, y, 0, STONE);
            world.set(0, y, -1, STONE);
            world.set(0, y, 1, STONE);
            world.set(1, Math.min(y, 2), 0, STONE);
        }
        FastWorld closed = world.copy();
        closed.set(0, 2, 0, TRAPDOOR);
        FastWorld[] timeline = new FastWorld[config.maxTicks + 2];
        for (int t = 0; t < timeline.length; t++) {
            timeline[t] = t < since ? world : closed;
        }
        PlanSearch.Result r = new PlanSearch(timeline[0], since == 0 ? null : timeline, from, on(1, 0, 3.0), config).run();
        assertTrue(r.note, r.found);
        FastPlayer p = new FastPlayer();
        p.copyFrom(from);
        for (int i = 0; i < r.ticks; i++) {
            p.yaw = r.yaws[i];
            new Movement189(timeline[i]).tick(p, r.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(3.0, p.posY, 1.0e-9);
    }

    @Test
    public void keepsJumpingOnIceUnderALowRoof() {
        BlockKind ice = BlockKind.of("minecraft:ice", 0, 0.98F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = 0; x <= 14; x++) {
            world.set(x, 0, 0, x < 3 ? STONE : ice);
            world.set(x, 3, 0, x < 3 ? AIR : STONE);
        }
        PlanSearch.Result r = new PlanSearch(world, null, from, on(14, 0, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 14, 0, 1.0);
        assertTrue(r.ticks <= 26);
    }

    @Test
    public void leavesAWebItStartsIn() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(0, 1, 0, WEB);
        world.set(5, 0, 0, STONE);
        from.inWeb = true;
        from.medium = Movement189.MEDIUM_WEB;
        PlanSearch.Result r = new PlanSearch(world, null, from, on(5, 0, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 5, 0, 1.0);
    }

    @Test
    public void fliesAroundAWebBesideTheJump() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(4, 2, 0, WEB);
        world.set(6, 0, 0, STONE);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(6, 0, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 6, 0, 1.0);
    }

    @Test
    public void reachesAGoalWithOnlyOneWall() {
        floor();
        world.set(6, 0, 0, STONE);
        world.set(10, 0, 0, STONE);
        world.set(14, 0, 0, STONE);
        for (Constraint.Op op : new Constraint.Op[]{Constraint.Op.GE, Constraint.Op.GT}) {
            ConstraintGoal past = new ConstraintGoal(Collections.singletonList(Constraint.scalar(Constraint.Field.X, op, 13.7)));
            PlanSearch.Result r = new PlanSearch(world, null, from, past, config).run();
            assertTrue(r.note, r.found);
            assertLands(r, 14, 0, 1.0);
        }
    }

    @Test
    public void bouncesOffSlimeFarBelowTheGoal() {
        world.set(0, 9, 0, STONE);
        for (int x = 3; x <= 6; x++) {
            world.set(x, -6, 0, SLIME);
        }
        world.set(10, 0, 0, STONE);
        new Movement189(world).setPosition(from, 0.5, 10.0, 0.5);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(10, 0, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 10, 0, 1.0);
    }

    @Test
    public void fallsAlongABeamBeforeItWalksUnderneath() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        for (int z = -1; z <= 1; z++) {
            world.set(1, 3, z, STONE);
        }
        new Movement189(world).setPosition(from, 0.65, 1.97, 0.5);
        from.onGround = false;
        from.motionX = 0.2;
        from.motionY = 0.0;
        config.maxWork = 40_000L;
        config.cancelled = () -> !lengths.isEmpty();
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
        PlanSearch.Result r = new PlanSearch(world, null, from, on(2, 0, 1.0), config).run();
        assertTrue(r.note, r.found);
        assertLands(r, 2, 0, 1.0);
    }

    @Test
    public void saysWhatItDoesNotCover() {
        PlanSearch.Result r = search(on(20, 0, 25.0)).run();
        assertFalse(r.covered);
        assertTrue(r.note, r.note.startsWith("not covered"));
    }

    @Test
    public void catchesALadderAfterABounceOnSlimeAsSoonAsTheGameDoes() {
        ConstraintGoal goal = on(9, 0, 2.0);
        search(goal);
        world.set(6, 0, 0, AIR);
        world.set(9, 1, 1, AIR);
        for (int x = 3; x <= 5; x++) {
            world.set(x, -5, 0, SLIME);
        }
        for (int y = -2; y <= 1; y++) {
            world.set(9, y, 0, STONE);
            world.set(8, y, 0, LADDER);
        }
        config.cancelled = () -> lengths.contains(51);
        PlanSearch.Result r = new PlanSearch(world, null, from, goal, config).run();
        assertEquals(51, r.ticks);
        assertLands(r, 9, 0, 2.0);
    }
}

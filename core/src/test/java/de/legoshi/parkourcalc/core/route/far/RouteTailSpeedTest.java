package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteTailSpeedTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind CARPET = BlockKind.of("minecraft:carpet", 0, 0.6F, new double[]{0, 0, 0, 1, 0.0625, 1});
    private static final BlockKind PANE = BlockKind.of("minecraft:glass_pane", 0, 0.6F, new double[]{0, 0, 0.4375, 1, 1, 0.5625});
    private static final BlockKind FAR_EDGE = BlockKind.of("minecraft:stone", 1, 0.6F, new double[]{0, 0, 0, 1, 1, 0.33});
    private static final long WORK = 4_000_000L;

    @Test
    public void aJumpOverThreeBlocksLands() {
        FastWorld world = world(new int[][]{{0, 0, 0}, {4, 0, 0}});
        List<RouteTailRun.Arrival> found = landings(new RouteTailSpeed(t -> world, stands(world), Arrays.asList(top(0, 0, 0), top(4, 0, 0)), 0, WORK, () -> false));
        assertFalse(found.isEmpty());
        assertLands(world, found.get(0), top(4, 0, 0));
    }

    @Test
    public void aJumpOverSixBlocksIsClearlyTooFar() {
        FastWorld world = world(new int[][]{{0, 0, 0}, {7, 0, 0}});
        RouteTailSpeed run = new RouteTailSpeed(t -> world, stands(world), Arrays.asList(top(0, 0, 0), top(7, 0, 0)), 0, WORK, () -> false);
        assertTrue(landings(run).isEmpty());
        assertTrue("bound " + run.bound, run.bound > 0.1 && run.bound < Double.POSITIVE_INFINITY);
    }

    @Test
    public void aRunUpOnAPaneEndsAtItsRealEdge() {
        FastWorld world = world(new int[0][]);
        world.set(0, 0, 0, PANE);
        world.set(0, 0, -4, FAR_EDGE);
        AABB wide = new AABB(new Vec3dCore(-0.3, 1.0, 0.1), new Vec3dCore(1.3, 1.0, 0.9));
        AABB there = new AABB(new Vec3dCore(-0.3, 1.0, -4.3), new Vec3dCore(1.3, 1.0, -3.7 + 0.33));
        assertEquals(0.1375, RouteTailSpeed.tight(world, wide).min.z, 1.0e-9);
        assertEquals(0.8625, RouteTailSpeed.tight(world, wide).max.z, 1.0e-9);
        List<RouteTailRun.Arrival> found = landings(new RouteTailSpeed(t -> world, stands(world), Arrays.asList(wide, there), 0, WORK, () -> false));
        assertFalse(found.isEmpty());
        assertLands(world, found.get(0), there);
    }

    @Test
    public void theTopOfALadderEndsAtItsRealEdge() {
        FastWorld world = world(new int[][]{{0, 0, 0}, {0, 1, 0}});
        world.set(1, 0, 0, BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0, 0, 0, 0.125, 1, 1}));
        AABB wide = new AABB(new Vec3dCore(1.3, 1.0, -0.3), new Vec3dCore(1.5, 1.0, 1.3));
        assertEquals(1.425, RouteTailSpeed.tight(world, wide).max.x, 1.0e-9);
        assertEquals(1.3, RouteTailSpeed.tight(world, wide).min.x, 1.0e-9);
    }

    @Test
    public void aCeilingBesideTheWayMakesTheHopShorter() {
        FastWorld open = world(new int[0][]);
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 3; z++) {
                open.set(x, 0, z, STONE);
            }
        }
        FastWorld low = open.copy();
        for (int x = 0; x < 7; x++) {
            low.set(x, 3, 2, STONE);
        }
        AABB floor = new AABB(new Vec3dCore(-0.3, 1.0, -0.3), new Vec3dCore(7.3, 1.0, 3.3));
        AABB there = new AABB(new Vec3dCore(2.7, 1.0, -0.3), new Vec3dCore(4.3, 1.0, 3.3));
        List<RouteTailRun.Arrival> far = landings(new RouteTailSpeed(t -> open, stands(open), Arrays.asList(floor, there), 0, WORK, () -> false));
        List<RouteTailRun.Arrival> near = landings(new RouteTailSpeed(t -> low, stands(low), Arrays.asList(floor, there), 0, WORK, () -> false));
        assertFalse(far.isEmpty());
        RouteTailRun.Arrival last = near.get(near.size() - 1);
        assertTrue(last.keys.length + " and " + far.get(0).keys.length, last.keys.length < far.get(0).keys.length);
        assertLands(low, last, there);
    }

    @Test
    public void twoJumpsInARowLand() {
        FastWorld world = world(new int[][]{{0, 0, 0}, {4, 0, 0}, {8, 0, 1}});
        List<RouteTailRun.Arrival> found = landings(new RouteTailSpeed(t -> world, stands(world), Arrays.asList(top(0, 0, 0), top(4, 0, 0), top(8, 0, 1)), 0, WORK, () -> false));
        assertFalse(found.isEmpty());
        assertLands(world, found.get(0), top(8, 0, 1));
    }

    @Test
    public void aWallInTheWayIsPassedOnItsSide() {
        FastWorld world = world(new int[][]{{0, 0, 0}, {3, 0, 0}, {2, 1, 0}, {2, 2, 0}, {2, 3, 0}});
        List<RouteTailRun.Arrival> found = landings(new RouteTailSpeed(t -> world, stands(world), Arrays.asList(top(0, 0, 0), top(3, 0, 0)), 0, WORK, () -> false));
        assertFalse(found.isEmpty());
        assertLands(world, found.get(0), top(3, 0, 0));
    }

    @Test
    public void aPlayerIsHeldInTheAirAtALowEdge() {
        FastWorld world = world(new int[][]{{0, 0, 3}, {0, 0, 4}});
        world.set(0, 0, -2, SLAB);
        world.set(0, 0, -1, SLAB);
        world.set(0, 0, 0, SLAB);
        world.set(0, 1, 4, CARPET);
        FastPlayer start = stands(world);
        new Movement189(world).setPosition(start, 0.5, 0.5, -1.5);
        double held = lastHeightAbove(1.0, world, start);
        AABB from = new AABB(new Vec3dCore(-0.299, 0.5, -2.299), new Vec3dCore(1.299, 0.5, 1.299));
        AABB floor = new AABB(new Vec3dCore(-0.299, held, 2.701), new Vec3dCore(1.299, held, 3.699));
        AABB there = new AABB(new Vec3dCore(-0.299, held, 3.701), new Vec3dCore(1.299, held, 4.299));
        List<RouteTailRun.Arrival> found = landings(new RouteTailSpeed(t -> world, start, Arrays.asList(from, there), 0, WORK, () -> false).over(floor));
        assertFalse(found.isEmpty());
        FastPlayer p = replayed(world, found.get(0), start);
        assertTrue(p.onGround);
        assertEquals(held, p.posY, 1.0E-9);
        assertTrue("height " + p.posY, p.posY > 1.0625);
    }

    private static double lastHeightAbove(double floor, FastWorld world, FastPlayer start) {
        FastWorld open = world(new int[0][]);
        open.set(0, 0, -2, SLAB);
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(open);
        double height = p.posY;
        for (int t = 0; t < 14; t++) {
            movement.tick(p, FastMovement.JUMP);
            if (p.motionY < 0.0 && p.posY < floor) {
                return height;
            }
            height = p.posY;
        }
        throw new AssertionError("the jump never came down");
    }

    @Test
    public void aStartThatHardlyMovesOnOneAxisKeepsItsFullPush() {
        FastWorld world = world(new int[0][]);
        for (double slow = -0.02; slow <= 0.0; slow += 0.001) {
            FastPlayer start = new FastPlayer();
            new Movement189(world).setPosition(start, 0.5, 20.0, 0.5);
            start.motionX = -0.113;
            start.motionY = 0.604;
            start.motionZ = slow;
            AABB there = new AABB(new Vec3dCore(0.0, 18.0, -3.0), new Vec3dCore(1.0, 18.0, -2.1));
            double bound = new RouteTailSpeed(t -> world, start, Arrays.asList(top(0, 19, 0), there), 0, WORK, () -> false).apart(0.5);
            assertTrue("at " + slow + " bound " + bound, bound < 0.004);
        }
    }

    @Test
    public void aLadderIsCaught() {
        FastWorld world = world(new int[][]{{0, 0, 0}, {4, 0, 0}, {4, 1, 0}, {4, 2, 0}});
        for (int y = 0; y < 3; y++) {
            world.set(3, y, 0, LADDER);
        }
        PlanLadder ladder = PlanLadder.collect(world, new int[]{3, 0, 0}, new int[]{3, 2, 0}, false).get(0);
        AABB cell = new AABB(new Vec3dCore(3.0, 1.0, 0.0), new Vec3dCore(4.0, 2.0, 1.0));
        List<RouteTailRun.Arrival> found = landings(new RouteTailSpeed(t -> world, stands(world), Arrays.asList(top(0, 0, 0), cell), 0, WORK, () -> false).against(ladder));
        assertFalse(found.isEmpty());
        FastPlayer p = replayed(world, found.get(0));
        assertFalse(p.onGround);
        assertEquals(3.5, p.posX, 0.5);
        assertEquals(1.5, p.posY, 0.5);
        assertEquals(0.5, p.posZ, 0.5);
        assertEquals(0.0, RouteChainHold.slips(t -> world, ladder, p, cell), 0.0);
    }

    @Test
    public void aLadderIsCaughtFromAboveItsWall() {
        FastWorld world = new FastWorld(-10, 0, -10, 21, 30, 21);
        for (int y = 8; y < 11; y++) {
            world.set(3, y, -1, STONE);
            world.set(3, y, 0, BlockKind.of("minecraft:ladder", 3, 0.6F, new double[]{0, 0, 0, 1, 1, 0.125}));
        }
        PlanLadder ladder = PlanLadder.collect(world, new int[]{3, 8, 0}, new int[]{3, 10, 0}, false).get(0);
        AABB cell = new AABB(new Vec3dCore(3.0, 10.0, 0.0), new Vec3dCore(4.0, 11.0, 1.0));
        for (double up = 0.5; up < 0.565; up += 0.01) {
            FastPlayer start = new FastPlayer();
            new Movement189(world).setPosition(start, 0.5, 20.0, 0.5);
            start.motionX = -0.141;
            start.motionY = up;
            start.motionZ = -0.053;
            List<RouteTailRun.Arrival> found = landings(new RouteTailSpeed(t -> world, start, Arrays.asList(top(0, 19, 0), cell), 0, WORK, () -> false).against(ladder));
            assertFalse("nothing at " + up, found.isEmpty());
            FastPlayer p = replayed(world, found.get(0), start);
            assertFalse(p.onGround);
            assertEquals(0.0, RouteChainHold.slips(t -> world, ladder, p, cell), 0.0);
        }
    }

    @Test
    public void aLadderIsLeftOverItsTop() {
        FastWorld world = world(new int[][]{{0, 0, 0}, {4, 0, 0}, {4, 1, 0}, {4, 2, 0}});
        for (int y = 0; y < 3; y++) {
            world.set(3, y, 0, LADDER);
        }
        PlanLadder ladder = PlanLadder.collect(world, new int[]{3, 0, 0}, new int[]{3, 2, 0}, false).get(0);
        AABB cell = new AABB(new Vec3dCore(3.0, 1.0, 0.0), new Vec3dCore(4.0, 2.0, 1.0));
        RouteTailRun.Arrival caught = landings(new RouteTailSpeed(t -> world, stands(world), Arrays.asList(top(0, 0, 0), cell), 0, WORK, () -> false).against(ladder)).get(0);
        List<RouteTailRun.Arrival> found = new ArrayList<RouteTailRun.Arrival>();
        new RouteTailLeave(t -> world, caught.player, ladder, top(4, 2, 0), WORK, () -> false).landings(1, found::add);
        assertFalse(found.isEmpty());
        FastPlayer p = caught.player.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < found.get(0).keys.length; i++) {
            p.yaw = found.get(0).yaws[i];
            movement.tick(p, found.get(0).keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(3.0, p.posY, 0.0);
        assertEquals(4.5, p.posX, 0.8);
        assertEquals(0.5, p.posZ, 0.8);
    }

    private static List<RouteTailRun.Arrival> landings(RouteTailSpeed run) {
        List<RouteTailRun.Arrival> out = new ArrayList<RouteTailRun.Arrival>();
        run.landings(1, out::add);
        return out;
    }

    private static void assertLands(FastWorld world, RouteTailRun.Arrival arrival, AABB top) {
        FastPlayer p = replayed(world, arrival);
        assertTrue(p.onGround);
        assertEquals(top.min.y, p.posY, 0.0);
        assertEquals((top.min.x + top.max.x) / 2.0, p.posX, 0.8);
        assertEquals((top.min.z + top.max.z) / 2.0, p.posZ, 0.8);
        assertEquals(p.posX, arrival.player.posX, 0.0);
        assertEquals(p.posZ, arrival.player.posZ, 0.0);
    }

    private static FastPlayer replayed(FastWorld world, RouteTailRun.Arrival arrival) {
        return replayed(world, arrival, stands(world));
    }

    private static FastPlayer replayed(FastWorld world, RouteTailRun.Arrival arrival, FastPlayer start) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = start.copy();
        for (int i = 0; i < arrival.keys.length; i++) {
            p.yaw = arrival.yaws[i];
            movement.tick(p, arrival.keys[i]);
        }
        return p;
    }

    private static FastPlayer stands(FastWorld world) {
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        start.motionY = -0.0784000015258789;
        return start;
    }

    private static AABB top(int x, int y, int z) {
        return new AABB(new Vec3dCore(x - 0.299, y + 1.0, z - 0.299), new Vec3dCore(x + 1.299, y + 1.0, z + 1.299));
    }

    private static FastWorld world(int[][] blocks) {
        FastWorld world = new FastWorld(-8, -4, -10, 16, 12, 18);
        for (int x = -8; x < 16; x++) {
            for (int z = -10; z < 18; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int[] block : blocks) {
            world.set(block[0], block[1], block[2], STONE);
        }
        return world;
    }
}

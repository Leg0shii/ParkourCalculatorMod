package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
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
        Movement189 movement = new Movement189(world);
        FastPlayer p = stands(world);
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

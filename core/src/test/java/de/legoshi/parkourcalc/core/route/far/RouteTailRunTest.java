package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteTailRunTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int LONG = 5;
    private static final int WAYS = 8;

    private static List<RouteTailRun.Arrival> landings(RouteTailRun run) {
        List<RouteTailRun.Arrival> out = new ArrayList<RouteTailRun.Arrival>();
        run.landings(WAYS, out::add);
        out.sort(Comparator.comparingInt(a -> a.keys.length));
        return out;
    }

    @Test
    public void takesTheWholeBlockForItsRunUp() {
        FastWorld world = world();
        FastPlayer start = standing(4.5, 0.5);
        List<RouteTailRun.Arrival> ways = ways(world, start);
        assertFalse(ways.isEmpty());
        for (RouteTailRun.Arrival way : ways) {
            assertTrue(way.player.onGround);
            assertTrue(way.player.posX > LONG + 3.0);
        }
        assertFalse(jumps(world, start));
    }

    @Test
    public void theRowsLeadToThePlayerItNames() {
        FastWorld world = world();
        for (RouteTailRun.Arrival way : ways(world, standing(2.5, 0.5))) {
            FastPlayer p = standing(2.5, 0.5);
            Movement189 movement = Movement189.on(world);
            for (int i = 0; i < way.keys.length; i++) {
                p.yaw = way.yaws[i];
                movement.tick(p, way.keys[i]);
            }
            assertTrue(p.onGround);
            assertEquals(way.player.describe(), p.describe());
        }
    }

    @Test
    public void walksAroundWhatStandsOnTheBlock() {
        FastWorld world = world();
        for (int x = 0; x < LONG; x++) {
            world.set(x, 0, 1, STONE);
            world.set(x, 0, 2, STONE);
        }
        for (int z = 0; z < 2; z++) {
            world.set(2, 1, z, STONE);
            world.set(2, 2, z, STONE);
        }
        assertTrue(ways(world, standing(3.6, 0.5), 3).stream().anyMatch(way -> way.player.posX > LONG + 3.0));
    }

    @Test
    public void climbsALadderBelowTheTarget() {
        FastWorld world = world();
        for (int z = 0; z < 2; z++) {
            world.set(LONG + 4, 0, z, AIR);
        }
        world.set(LONG + 3, 1, 0, STONE);
        world.set(LONG + 2, 1, 0, LADDER);
        AABB target = new AABB(new Vec3dCore(LONG + 2.7, 2.0, -0.3), new Vec3dCore(LONG + 4.3, 2.0, 1.3));
        List<RouteTailRun.Arrival> ways = landings(new RouteTailRun(tick -> world, standing(2.5, 0.5), Collections.singletonList(top(1)), target, 1, () -> false));
        assertFalse(ways.isEmpty());
        assertEquals(2.0, ways.get(0).player.posY, 0.0);
    }

    @Test
    public void jumpsFromABlockWithoutRoomToRun() {
        FastWorld world = world();
        for (int x = 0; x < LONG - 1; x++) {
            world.set(x, 0, 0, AIR);
        }
        world.set(LONG + 2, 0, 0, STONE);
        AABB block = new AABB(new Vec3dCore(LONG - 1.3, 1.0, -0.3), new Vec3dCore(LONG + 0.3, 1.0, 1.3));
        AABB target = new AABB(new Vec3dCore(LONG + 1.7, 1.0, -0.3), new Vec3dCore(LONG + 3.3, 1.0, 1.3));
        FastPlayer start = standing(4.5, 0.5);
        start.motionX = 0.1;
        assertFalse(quick(world, start, block, target).isEmpty());
    }

    @Test
    public void aFlightAboveTheTargetIsAMiss() {
        FastWorld world = world();
        AABB far = new AABB(new Vec3dCore(LONG + 9.7, 1.0, -0.3), new Vec3dCore(LONG + 11.3, 1.0, 1.3));
        RouteTailRun run = new RouteTailRun(tick -> world, standing(2.5, 0.5), Collections.singletonList(top(1)), far, 1, () -> false).quick(200_000L, true);
        assertTrue(landings(run).isEmpty());
        assertTrue(run.miss > 1.0);
    }

    @Test
    public void takesTheHalfStepBelowForItsRunUp() {
        FastWorld world = world();
        for (int x = 0; x < LONG - 1; x++) {
            world.set(x, 0, 0, SLAB);
        }
        AABB block = new AABB(new Vec3dCore(LONG - 1.3, 1.0, -0.3), new Vec3dCore(LONG + 0.3, 1.0, 1.3));
        AABB half = new AABB(new Vec3dCore(-0.3, 0.5, -0.3), new Vec3dCore(LONG - 0.7, 0.5, 1.3));
        AABB target = new AABB(new Vec3dCore(LONG + 4.4, 1.0, -0.3), new Vec3dCore(LONG + 5.3, 1.0, 1.3));
        FastPlayer start = standing(4.5, 0.5);
        assertTrue(landings(new RouteTailRun(tick -> world, start, Collections.singletonList(block), target, 1, () -> false)).isEmpty());
        List<RouteTailRun.Arrival> ways = landings(new RouteTailRun(tick -> world, start, Arrays.asList(block, half), target, 1, () -> false));
        assertFalse(ways.isEmpty());
        assertEquals(1.0, ways.get(0).player.posY, 0.0);
    }

    private static List<RouteTailRun.Arrival> quick(FastWorld world, FastPlayer start, AABB block, AABB target) {
        List<RouteTailRun.Arrival> ways = new ArrayList<RouteTailRun.Arrival>();
        for (int seed = 0; seed < 5; seed++) {
            ways.addAll(landings(new RouteTailRun(tick -> world, start, Collections.singletonList(block), target, seed, () -> false).quick(200_000L, true)));
        }
        return ways;
    }

    private static AABB top(int wide) {
        return new AABB(new Vec3dCore(-0.3, 1.0, -0.3), new Vec3dCore(LONG + 0.3, 1.0, wide + 0.3));
    }

    private static List<RouteTailRun.Arrival> ways(FastWorld world, FastPlayer start) {
        return ways(world, start, 1);
    }

    private static List<RouteTailRun.Arrival> ways(FastWorld world, FastPlayer start, int wide) {
        AABB target = new AABB(new Vec3dCore(LONG + 3.7, 1.0, -0.3), new Vec3dCore(LONG + 5.3, 1.0, 1.3));
        return landings(new RouteTailRun(tick -> world, start, Collections.singletonList(top(wide)), target, 1, () -> false));
    }

    private static boolean jumps(FastWorld world, FastPlayer from) {
        Movement189 movement = Movement189.on(world);
        for (int wait = 0; wait < 3; wait++) {
            FastPlayer p = from.copy();
            for (int i = 0; i < 20 && p.posY > 0.9; i++) {
                p.yaw = -90.0F;
                movement.tick(p, FastMovement.W | FastMovement.SPRINT | (i == wait ? FastMovement.JUMP : 0));
                if (p.onGround && p.posX > LONG + 3.0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static FastPlayer standing(double x, double z) {
        FastPlayer p = new FastPlayer();
        new Movement189(world()).setPosition(p, x, 1.0, z);
        p.onGround = true;
        return p;
    }

    private static FastWorld world() {
        FastWorld world = new FastWorld(-6, -4, -6, 22, 10, 14);
        for (int x = -6; x < 16; x++) {
            for (int z = -6; z < 8; z++) {
                for (int y = -4; y < 6; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int x = 0; x < LONG; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(LONG + 4, 0, 0, STONE);
        return world;
    }
}

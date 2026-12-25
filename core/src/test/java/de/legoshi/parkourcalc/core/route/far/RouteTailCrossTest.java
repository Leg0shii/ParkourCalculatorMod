package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteTailCrossTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 3, 0.6F, new double[]{0, 0, 0, 1, 1, 0.125});
    private static final BlockKind FACING_BACK = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0, 0, 0, 0.125, 1, 1});
    private static final int HIGH_X = 6;
    private static final int LOW_X = 3;
    private static final int FRONT = 11;
    private static final long WORK = 400_000L;

    @Test
    public void runsAlongTheWallFromTheTopOfOneLadderIntoALowerOne() {
        FastWorld world = world();
        lands(world, start(world));
    }

    @Test
    public void crossesWhileStillFlyingTowardsTheFirstLadder() {
        FastWorld world = world();
        FastPlayer start = start(world);
        new Movement189(world).setPosition(start, HIGH_X + 1.1, 4.6, FRONT + 0.6);
        start.motionX = -0.09;
        start.motionZ = -0.1;
        lands(world, start);
    }

    private static void lands(FastWorld world, FastPlayer start) {
        AABB goal = new AABB(new Vec3dCore(LOW_X - 0.3, 7.0, FRONT - 1.3), new Vec3dCore(LOW_X + 1.3, 7.0, FRONT + 0.3));
        RouteChainMap map = RouteChainMap.withPerches(world, null, start, Collections.singletonList(goal), 1, () -> false);
        PlanLadder high = ladder(map, HIGH_X);
        PlanLadder low = ladder(map, LOW_X);
        AABB rungs = new AABB(new Vec3dCore(LOW_X, low.low, FRONT), new Vec3dCore(LOW_X + 1.0, low.high + 1.0, FRONT + 1.0));
        int[] landed = new int[1];
        new RouteTailCross(tick -> world, start, high, low, rungs, WORK, () -> false).landings(3, arrival -> {
            FastPlayer p = start.copy();
            Movement189 movement = new Movement189(world);
            for (int i = 0; i < arrival.keys.length; i++) {
                p.yaw = arrival.yaws[i];
                movement.tick(p, arrival.keys[i]);
            }
            assertEquals(arrival.player.posX, p.posX, 0.0);
            assertEquals(arrival.player.posY, p.posY, 0.0);
            assertEquals(LOW_X, (int) Math.floor(p.posX));
            assertTrue(p.posY >= low.low && p.posY < low.high + 1.0);
            assertEquals(0.0, RouteChainHold.slips(tick -> world, low, p, rungs), 0.0);
            landed[0]++;
        });
        assertTrue(landed[0] > 0);
    }

    private static PlanLadder ladder(RouteChainMap map, int x) {
        for (PlanLadder ladder : map.map.ladders) {
            if (ladder.x == x) {
                return ladder;
            }
        }
        throw new AssertionError("no ladder at " + x);
    }

    private static FastPlayer start(FastWorld world) {
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, HIGH_X + 0.5, 4.1, FRONT + 0.5);
        start.motionY = -0.0784;
        start.sprinting = true;
        return start;
    }

    private static FastWorld world() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 30);
        for (int x = 0; x < 10; x++) {
            for (int y = 0; y < 7; y++) {
                world.set(x, y, FRONT - 1, STONE);
            }
        }
        for (int y = 0; y < 2; y++) {
            world.set(HIGH_X, 4 + y, FRONT, LADDER);
            world.set(LOW_X, 2 + y, FRONT, FACING_BACK);
            world.set(LOW_X - 1, 2 + y, FRONT, STONE);
        }
        return world;
    }
}

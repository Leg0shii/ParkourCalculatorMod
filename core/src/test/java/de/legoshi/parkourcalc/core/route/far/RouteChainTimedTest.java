package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteChainTimedTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int[][] BLOCKS = {{-1, 0, -3}, {0, 0, -3}, {-1, 0, -2}, {0, 0, -2}, {-1, 0, -1}, {0, 0, -1}, {0, 0, 0}, {1, 1, 3}, {3, 2, 4}};
    private static final int[] FAR = {7, 2, 9};
    private static final int[] NEAR = {6, 2, 7};
    private static final int FIRST = 7;
    private static final int LATE = 8;
    private static final int SOON = 12;
    private static final int MUCH_LATER = 150;
    private static final int GONE = 19;
    private static final int TICKS = 400;
    private static final long LONGEST_NANOS = 20_000_000_000L;

    private static final class Top implements RouteGoal {
        private final AABB region;

        Top(int[] block) {
            region = new AABB(new Vec3dCore(block[0] - 0.3, block[1] + 1.0, block[2] - 0.3), new Vec3dCore(block[0] + 1.3, block[1] + 1.0, block[2] + 1.3));
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && probe.position.y == region.min.y && probe.position.x >= region.min.x && probe.position.x <= region.max.x
                    && probe.position.z >= region.min.z && probe.position.z <= region.max.z;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }

    @Test
    public void jumpsOverABlockThatIsNotThereAtTheStart() {
        landsWithTheBlock(BLOCKS[LATE], SOON, TICKS, FAR);
    }

    @Test
    public void waitsForABlockThatComesMuchLater() {
        landsWithTheBlock(BLOCKS[LATE], MUCH_LATER, TICKS, NEAR);
    }

    @Test
    public void landsOnABlockThatIsAboutToGo() {
        landsWithTheBlock(BLOCKS[FIRST], 0, GONE, BLOCKS[FIRST]);
    }

    @Test
    public void knowsByWhichTickItHasToBeThere() {
        assertTrue(latest(GONE) >= 0.0);
        assertTrue(latest(GONE) < GONE);
        assertEquals(latest(GONE) + SOON, latest(GONE + SOON), 0.0);
        assertEquals(Double.POSITIVE_INFINITY, latest(TICKS), 0.0);
        assertEquals(1, vanishing(GONE));
        assertEquals(0, vanishing(TICKS));
    }

    private static double latest(int until) {
        return map(until).start.latest;
    }

    private static int vanishing(int until) {
        int count = 0;
        for (RouteChainMap.Node node : map(until).nodes) {
            count += node.vanishes ? 1 : 0;
        }
        return count;
    }

    private static RouteChainMap map(int until) {
        FastWorld[] timeline = timeline(BLOCKS[FIRST], 0, until, BLOCKS[FIRST]);
        AABB goal = new Top(BLOCKS[FIRST]).region();
        RouteChainMap map = new RouteChainMap(timeline[0], timeline, start(timeline[0]), Collections.singletonList(goal), 1, () -> false);
        map.aim(goal);
        return map;
    }

    private static FastPlayer start(FastWorld world) {
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, -1.5);
        start.onGround = true;
        return start;
    }

    private static FastWorld[] timeline(int[] changing, int from, int until, int[] goal) {
        FastWorld world = new FastWorld(-8, -4, -10, 16, 12, 18);
        for (int x = -8; x < 16; x++) {
            for (int z = -10; z < 18; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int[] block : BLOCKS) {
            world.set(block[0], block[1], block[2], STONE);
        }
        world.set(goal[0], goal[1], goal[2], STONE);
        FastWorld whole = world.copy();
        world.set(changing[0], changing[1], changing[2], AIR);
        FastWorld[] timeline = new FastWorld[TICKS];
        Arrays.fill(timeline, world);
        Arrays.fill(timeline, from, until, whole);
        return timeline;
    }

    private static void landsWithTheBlock(int[] changing, int from, int until, int[] goal) {
        FastWorld[] timeline = timeline(changing, from, until, goal);
        FastPlayer start = start(timeline[0]);
        long began = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 2;
        config.firstOnly = true;
        config.cancelled = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChain.Result found = new RouteChain(timeline[0], timeline, start, new Top(goal), config).run();
        assertTrue(found.found());
        Movement189 movement = new Movement189(timeline[0]);
        FastPlayer p = start.copy();
        for (int i = 0; i < found.keys.length; i++) {
            p.yaw = found.yaws[i];
            movement.world(timeline[i]);
            movement.tick(p, found.keys[i]);
        }
        assertTrue(found.keys.length > from);
        assertTrue(p.onGround);
        assertEquals(goal[1] + 1.0, p.posY, 0.0);
        assertEquals(goal[0] + 0.5, p.posX, 0.8);
        assertEquals(goal[2] + 0.5, p.posZ, 0.8);
    }
}

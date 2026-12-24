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

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainSwimTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final int[][] BLOCKS = {{-2, 0, 0}, {-1, 0, 0}, {0, 0, 0}, {1, 0, 0}, {2, 0, 0}, {5, 1, -1}, {5, 2, -1}, {5, 3, -1}, {8, 1, 0}, {11, 1, 0}};
    private static final long LONGEST_NANOS = 120_000_000_000L;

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
    public void kicksOffAWallInFloatingWaterBetweenTwoJumps() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = -20; x < 30; x++) {
            for (int z = -20; z < 20; z++) {
                for (int y = -10; y < 30; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int[] block : BLOCKS) {
            world.set(block[0], block[1], block[2], STONE);
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, -1.5, 1.0, 0.5);
        start.onGround = true;
        assertFalse(search(world, start).found());
        world.set(5, 1, 0, WATER);
        RouteChain.Result found = search(world, start);
        assertTrue(found.found());
        Movement189 movement = new Movement189(world);
        FastPlayer p = start.copy();
        for (int i = 0; i < found.keys.length; i++) {
            p.yaw = found.yaws[i];
            movement.tick(p, found.keys[i]);
        }
        int[] goal = BLOCKS[BLOCKS.length - 1];
        assertTrue(p.onGround);
        assertEquals(goal[1] + 1.0, p.posY, 0.0);
        assertEquals(goal[0] + 0.5, p.posX, 0.8);
        assertEquals(goal[2] + 0.5, p.posZ, 0.8);
    }

    @Test
    public void waterInTheMiddleOfAnImaginedDryJumpIsStillOffered() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = -20; x < 30; x++) {
            for (int z = -20; z < 20; z++) {
                for (int y = -10; y < 30; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        world.set(0, 0, 0, STONE);
        world.set(1, 0, 0, STONE);
        world.set(4, 0, 0, STONE);
        world.set(3, 1, 1, STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        RouteChainMap map = map(world, start);
        assertTrue(map.swimsTo(map.under(start)).isEmpty());
        world.set(3, 1, 0, WATER);
        map = map(world, start);
        boolean offered = false;
        for (RouteChainMap.Node to : map.swimsTo(map.under(start)).keySet()) {
            offered |= to.stands() && Math.abs(to.x - 4.5) < 1.0 && Math.abs(to.height - 1.0) < 1.0e-6;
        }
        assertTrue(offered);
    }

    @Test
    public void theTargetOfAWaterHopIsTheWholePad() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = -20; x < 30; x++) {
            for (int z = -20; z < 20; z++) {
                for (int y = -10; y < 30; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        world.set(0, 0, 0, STONE);
        for (int x = 3; x < 6; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(8, 0, 0, STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        RouteChainMap map = map(world, start);
        FastPlayer there = start.copy();
        new Movement189(world).setPosition(there, 4.5, 1.0, 0.5);
        AABB pad = map.whole(map.under(there));
        assertEquals(2.7, pad.min.x, 1.0e-3);
        assertEquals(6.3, pad.max.x, 1.0e-3);
        assertEquals(-0.3, pad.min.z, 1.0e-3);
        assertEquals(1.3, pad.max.z, 1.0e-3);
        assertEquals(1.0, pad.min.y, 0.0);
    }

    @Test
    public void aHopOntoSlimeAsksForTheFallTheNextJumpNeeds() {
        BlockKind slime = BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1});
        FastWorld world = new FastWorld(-20, -10, -20, 30, 40, 20);
        for (int x = -20; x < 30; x++) {
            for (int z = -20; z < 20; z++) {
                for (int y = -10; y < 40; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        world.set(0, 9, 0, STONE);
        world.set(3, 0, 0, slime);
        world.set(5, 3, 0, STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 10.0, 0.5);
        start.onGround = true;
        RouteChainMap map = map(world, start, 5, 3, 0);
        FastPlayer there = start.copy();
        new Movement189(world).setPosition(there, 3.5, 1.0, 0.5);
        RouteChainMap.Node pad = map.under(there);
        assertTrue(pad.bounce > 0.8);
        double fall = map.fall(pad, pad);
        assertTrue("fall " + fall, fall > 0.75 && fall < 0.95);
        List<double[]> beyond = map.beyond(pad, pad);
        assertEquals(1, beyond.size());
        assertEquals(4.0, beyond.get(0)[2], 1.0e-9);
        assertTrue(map.poor(pad, pad, 0.5));
        assertFalse(map.poor(pad, pad, pad.bounce));
        new Movement189(world).setPosition(there, 5.5, 4.0, 0.5);
        assertEquals(0.0, map.fall(map.under(there), pad), 0.0);
    }

    @Test
    public void aLowFallOntoSlimeCountsWhenItLeadsOnFromThere() {
        BlockKind slime = BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1});
        BlockKind rungs = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0, 0, 0, 0.125, 1, 1});
        FastWorld world = new FastWorld(-20, -10, -20, 30, 40, 20);
        for (int x = -20; x < 30; x++) {
            for (int z = -20; z < 20; z++) {
                for (int y = -10; y < 40; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        world.set(0, 4, 0, STONE);
        world.set(-1, 4, 0, STONE);
        for (int y = 5; y < 15; y++) {
            world.set(-2, y, 0, STONE);
            world.set(-1, y, 0, rungs);
        }
        world.set(3, 0, 0, slime);
        world.set(6, 2, 0, STONE);
        world.set(6, 3, -3, STONE);
        world.set(6, 4, -6, STONE);
        world.set(9, 4, -7, STONE);
        world.set(12, 4, -4, STONE);
        world.set(11, 5, 0, STONE);
        world.set(7, 5, 0, STONE);
        world.set(8, 3, 4, STONE);
        world.set(12, 4, 3, STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 5.0, 0.5);
        start.onGround = true;
        RouteChainMap map = map(world, start, 7, 5, 0);
        FastPlayer there = start.copy();
        new Movement189(world).setPosition(there, 3.5, 1.0, 0.5);
        RouteChainMap.Node pad = map.under(there);
        RouteChainMap.Node low = map.under(start);
        assertTrue(low.hops.containsKey(pad));
        assertTrue("best " + pad.bounce + " low " + low.hops.get(pad).bounce, pad.bounce > low.hops.get(pad).bounce + 0.2);
        assertTrue(map.weakly(low, pad));
        assertFalse(map.slow(low, pad));
    }

    private static RouteChainMap map(FastWorld world, FastPlayer start) {
        return map(world, start, 4, 0, 0);
    }

    private static RouteChainMap map(FastWorld world, FastPlayer start, int... block) {
        AABB goal = new Top(block).region();
        RouteChainMap map = new RouteChainMap(world, null, start, Collections.singletonList(goal), 1, () -> false);
        map.aim(goal);
        return map;
    }

    private static RouteChain.Result search(FastWorld world, FastPlayer start) {
        long began = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 2;
        config.firstOnly = true;
        config.cancelled = () -> System.nanoTime() - began > LONGEST_NANOS;
        return new RouteChain(world, null, start, new Top(BLOCKS[BLOCKS.length - 1]), config).run();
    }
}

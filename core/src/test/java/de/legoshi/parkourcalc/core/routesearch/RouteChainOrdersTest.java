package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainOrdersTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int[][] BLOCKS = {{-1, 0, -3}, {0, 0, -3}, {-1, 0, -2}, {0, 0, -2}, {-1, 0, -1}, {0, 0, -1}, {0, 0, 0}, {1, 1, 3}, {3, 2, 4}, {7, 2, 9}};
    private static final int[] ASIDE = {-3, 1, 2};
    private static final double STANDING = -0.0784000015258789;
    private static final int WAITS = 4;
    private static final int HALL = 9;
    private static final int LONG = 400;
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

    private static FastWorld world() {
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
        return world;
    }

    @Test
    public void aRouteThatWaitsGetsShorter() {
        FastWorld world = world();
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, -1.5);
        start.onGround = true;
        start.motionY = STANDING;
        RouteGoal goal = new Top(BLOCKS[BLOCKS.length - 1]);
        long began = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 2;
        config.firstOnly = true;
        config.cancelled = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChain.Result known = new RouteChain(world, null, start, goal, config).run();
        assertTrue(known.note, known.found());
        int[] keys = new int[known.keys.length + WAITS];
        float[] yaws = new float[keys.length];
        Arrays.fill(yaws, 0, WAITS, known.yaws[0]);
        System.arraycopy(known.keys, 0, keys, WAITS, known.keys.length);
        System.arraycopy(known.yaws, 0, yaws, WAITS, known.yaws.length);
        RouteChainMap map = new RouteChainMap(world, null, start, Collections.singletonList(goal.region()), 1, config.cancelled);
        map.aim(goal.region());
        AtomicInteger shortest = new AtomicInteger(keys.length);
        RouteChainOrders orders = new RouteChainOrders(t -> world, start, goal, 3, config.cancelled, (k, y) -> {
            assertTrue(WaveRoute.reach(goal).reached(states(world, start, k, y)[k.length]));
            shortest.accumulateAndGet(k.length, Math::min);
        });
        FastPlayer[] states = states(world, start, keys, yaws);
        orders.meet(keys, yaws, states);
        assertFalse(orders.step());
        orders.on(map);
        assertTrue(orders.step());
        rest(orders);
        assertTrue(orders.note(), shortest.get() < keys.length);
        assertFalse(orders.busy());
        orders.meet(keys, yaws, states);
        assertFalse(orders.step());
    }

    @Test
    public void aDetourOverAnotherBlockIsLeftOut() {
        FastWorld world = world();
        world.set(ASIDE[0], ASIDE[1], ASIDE[2], STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, -1.5);
        start.onGround = true;
        start.motionY = STANDING;
        RouteGoal goal = new Top(BLOCKS[BLOCKS.length - 1]);
        long began = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 2;
        config.firstOnly = true;
        config.cancelled = () -> System.nanoTime() - began > 3 * LONGEST_NANOS;
        RouteChain.Result there = new RouteChain(world, null, start, new Top(ASIDE), config).run();
        assertTrue(there.note, there.found());
        FastPlayer middle = states(world, start, there.keys, there.yaws)[there.keys.length];
        RouteChain.Result on = new RouteChain(world, null, middle, goal, config).run();
        assertTrue(on.note, on.found());
        int[] keys = Arrays.copyOf(there.keys, there.keys.length + on.keys.length);
        float[] yaws = Arrays.copyOf(there.yaws, keys.length);
        System.arraycopy(on.keys, 0, keys, there.keys.length, on.keys.length);
        System.arraycopy(on.yaws, 0, yaws, there.keys.length, on.yaws.length);
        RouteChainMap map = new RouteChainMap(world, null, start, Collections.singletonList(goal.region()), 1, config.cancelled);
        map.aim(goal.region());
        FastPlayer[][] shortest = {states(world, start, keys, yaws)};
        assertTrue(onTop(shortest[0], ASIDE));
        RouteChainOrders orders = new RouteChainOrders(t -> world, start, goal, 7, config.cancelled, (k, y) -> {
            FastPlayer[] found = states(world, start, k, y);
            assertTrue(WaveRoute.reach(goal).reached(found[k.length]));
            shortest[0] = found.length < shortest[0].length ? found : shortest[0];
        });
        orders.on(map);
        orders.meet(keys, yaws, shortest[0]);
        assertTrue(orders.step());
        rest(orders);
        assertTrue(orders.note(), shortest[0].length <= keys.length);
        assertFalse(orders.note(), onTop(shortest[0], ASIDE));
    }

    @Test
    public void aLongRunUnderALowRoofBecomesShortHops() {
        FastWorld world = new FastWorld(-6, -4, -6, 8, 12, 34);
        for (int x = -6; x < 8; x++) {
            for (int z = -6; z < 34; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int z = 0; z <= HALL; z++) {
            world.set(0, 0, z, STONE);
            world.set(0, 3, z, z > HALL - 3 ? AIR : STONE);
        }
        int[] end = {0, 0, HALL + 4};
        world.set(end[0], end[1], end[2], STONE);
        FastPlayer start = new FastPlayer();
        Movement189 movement = new Movement189(world);
        movement.setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        start.motionY = STANDING;
        RouteGoal goal = new Top(end);
        FastPlayer player = start.copy();
        int[] keys = new int[LONG];
        int ticks = 0;
        while (ticks == 0 || !WaveRoute.reach(goal).reached(player)) {
            keys[ticks] = FastMovement.W | FastMovement.SPRINT | (player.onGround && player.posZ > HALL + 0.95 ? FastMovement.JUMP : 0);
            movement.tick(player, keys[ticks++]);
        }
        keys = Arrays.copyOf(keys, ticks);
        long began = System.nanoTime();
        BooleanSupplier over = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChainMap map = new RouteChainMap(world, null, start, Collections.singletonList(goal.region()), 1, over);
        map.aim(goal.region());
        FastPlayer[][] shortest = {states(world, start, keys, new float[ticks])};
        int runs = landings(shortest[0]);
        RouteChainOrders orders = new RouteChainOrders(t -> world, start, goal, 7, over, (k, y) -> {
            FastPlayer[] found = states(world, start, k, y);
            assertTrue(WaveRoute.reach(goal).reached(found[k.length]));
            shortest[0] = found.length < shortest[0].length ? found : shortest[0];
        });
        orders.on(map);
        orders.meet(keys, new float[ticks], shortest[0]);
        assertTrue(orders.step());
        rest(orders);
        assertTrue(orders.note(), shortest[0].length < ticks + 1);
        assertTrue(orders.note(), landings(shortest[0]) > runs + 1);
    }

    private static void rest(RouteChainOrders orders) {
        int steps = 0;
        while (RouteChainPieces.ON && orders.step()) {
            steps++;
        }
        assertTrue(steps > 0 || !RouteChainPieces.ON);
    }

    private static int landings(FastPlayer[] states) {
        int out = 0;
        for (int t = 1; t < states.length; t++) {
            out += states[t].onGround && !states[t - 1].onGround ? 1 : 0;
        }
        return out;
    }

    private static boolean onTop(FastPlayer[] states, int[] block) {
        return Arrays.stream(states).anyMatch(p -> p.onGround && p.posY == block[1] + 1.0 && Math.abs(p.posX - block[0] - 0.5) <= 0.8 && Math.abs(p.posZ - block[2] - 0.5) <= 0.8);
    }

    private static FastPlayer[] states(FastWorld world, FastPlayer start, int[] keys, float[] yaws) {
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        Movement189 movement = Movement189.on(world);
        FastPlayer player = start.copy();
        out[0] = player.copy();
        for (int t = 0; t < keys.length; t++) {
            player.yaw = yaws[t];
            movement.tick(player, keys[t]);
            out[t + 1] = player.copy();
        }
        return out;
    }

    @Test
    public void onlyThePartBehindTheLastWaterIsAsked() {
        FastPlayer[] states = new FastPlayer[8];
        for (int t = 0; t < states.length; t++) {
            states[t] = new FastPlayer();
            states[t].onGround = t < 2 || t == 6 || t == 7;
        }
        assertEquals(0, RouteChainOrders.ashore(states));
        states[3].inWater = true;
        states[4].inWater = true;
        assertEquals(6, RouteChainOrders.ashore(states));
        states[7].inWater = true;
        assertEquals(7, RouteChainOrders.ashore(states));
    }
}

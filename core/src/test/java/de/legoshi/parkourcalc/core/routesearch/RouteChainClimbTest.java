package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainClimbTest {

    private static final int MOST_ROUNDS = 20;
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind VINE = BlockKind.of("minecraft:vine", 1, 0.6F, new double[0]);

    private static FastWorld world(boolean second) {
        FastWorld world = new FastWorld(0, -10, 0, 20, 20, 20);
        world.set(10, 1, 10, STONE);
        world.set(10, 3, 10, STONE);
        world.set(10, 1, 9, VINE);
        if (second) {
            world.set(9, 1, 10, VINE);
        }
        world.set(10, 1, 11, BlockKind.of("minecraft:ladder", 3, 0.6F, new double[]{0, 0, 0, 1, 1, 0.2}));
        return world;
    }

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, 10.6, 1.5, 9.5);
        p.motionX = 0.0;
        p.motionY = -0.15;
        p.motionZ = 0.1;
        p.sprinting = true;
        p.jumpMovementFactor = MovementRules.SPRINT_AIR_PUSH;
        return p;
    }

    private static RouteChain.Landing top() {
        return new RouteChain.Landing(new AABB(new Vec3dCore(9.7001, 2.0, 11.3001), new Vec3dCore(11.2999, 2.0, 11.4999)));
    }

    @Test
    public void fromVineToVineAroundTheCornerAndOntoTheLadder() {
        FastWorld world = world(true);
        RouteChainClimb climb = new RouteChainClimb(new FastWorld[]{world}, start(), top());
        assertTrue(climb.possible());
        List<Integer> lengths = new ArrayList<Integer>();
        int first = climb.search(RouteChainClimb.MOST, () -> false, (player, keys, yaws) -> {
            FastPlayer p = start();
            Movement189 movement = new Movement189(world);
            for (int i = 0; i < keys.length; i++) {
                p.yaw = yaws[i];
                movement.tick(p, keys[i]);
            }
            assertTrue(p.onGround);
            assertEquals(2.0, p.posY, 1.0e-9);
            assertEquals(player.posX, p.posX, 0.0);
            lengths.add(keys.length);
        });
        assertFalse(lengths.isEmpty());
        assertEquals(Collections.min(lengths).intValue(), first);
        assertTrue("" + first, first <= 70);
    }

    @Test
    public void theLastRunHitsTheEdgeOfTheVine() {
        FastWorld world = world(true);
        FastPlayer from = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(from, 9.63552, 1.05711, 10.07245);
        from.motionX = 0.02109;
        from.motionY = -0.0784;
        from.motionZ = 0.06593;
        List<Integer> lengths = new ArrayList<Integer>();
        RouteChainClimb climb = new RouteChainClimb(new FastWorld[]{world}, from.copy(), top());
        assertTrue(climb.possible());
        int first = climb.search(RouteChainClimb.MOST, () -> false, (player, keys, yaws) -> {
            FastPlayer p = from.copy();
            Movement189 movement = new Movement189(world);
            for (int i = 0; i < keys.length; i++) {
                p.yaw = yaws[i];
                movement.tick(p, keys[i]);
            }
            assertTrue(p.onGround);
            assertEquals(2.0, p.posY, 1.0e-9);
            assertEquals(player.posX, p.posX, 0.0);
            assertEquals(player.posZ, p.posZ, 0.0);
            lengths.add(keys.length);
        });
        assertEquals(Collections.min(lengths).intValue(), first);
        assertTrue("" + first, first <= 20);
    }

    @Test
    public void helpingThreadsChangeNothingInTheResult() throws InterruptedException {
        List<int[]> alone = new ArrayList<int[]>();
        long work = keys(null, alone);
        RouteChainCrew crew = new RouteChainCrew();
        AtomicBoolean over = new AtomicBoolean();
        Thread[] helping = new Thread[3];
        for (int i = 0; i < helping.length; i++) {
            helping[i] = new Thread(() -> {
                while (!over.get()) {
                    crew.serve(8, 5L);
                }
            });
            helping[i].start();
        }
        crew.climbing(1);
        List<int[]> together = new ArrayList<int[]>();
        long same = keys(crew, together);
        for (int round = 0; round < MOST_ROUNDS && crew.helped() == 0; round++) {
            together.clear();
            same = keys(crew, together);
        }
        crew.climbing(-1);
        over.set(true);
        for (Thread thread : helping) {
            thread.join();
        }
        assertFalse(crew.serve(8, 5L));
        assertTrue(crew.helped() > 0);
        assertEquals(work, same);
        assertEquals(alone.size(), together.size());
        for (int i = 0; i < alone.size(); i++) {
            assertArrayEquals(alone.get(i), together.get(i));
        }
    }

    private static long keys(RouteChainCrew crew, List<int[]> out) {
        FastPlayer from = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(from, 9.63552, 1.05711, 10.07245);
        from.motionX = 0.02109;
        from.motionY = -0.0784;
        from.motionZ = 0.06593;
        RouteChainClimb climb = new RouteChainClimb(new FastWorld[]{world(true)}, from, top());
        climb.crew = crew;
        assertTrue(climb.possible());
        assertTrue(climb.search(RouteChainClimb.MOST, () -> false, (player, keys, yaws) -> out.add(keys)) > 0);
        return climb.work();
    }

    @Test
    public void withoutTheSecondVineThereIsNoWay() {
        assertFalse(new RouteChainClimb(new FastWorld[]{world(false)}, start(), top()).possible());
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainKickTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);

    private static FastWorld world(boolean wet) {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        if (wet) {
            world.set(4, 2, 0, WATER);
        }
        for (int y = 1; y <= 4; y++) {
            world.set(5, y, 0, STONE);
        }
        world.set(4, 3, 0, LADDER);
        world.set(4, 4, 0, LADDER);
        return world;
    }

    private static FastPlayer start(double height) {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, 0.5, height, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        return p;
    }

    private static ConstraintGoal top() {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 4.7, 6.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 5.0));
        return new ConstraintGoal(box, 5.0);
    }

    private static FastWorld twoWaters() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = -3; x <= 2; x++) {
            world.set(x, 1, 0, STONE);
        }
        world.set(4, 2, 0, WATER);
        for (int y = 1; y <= 3; y++) {
            world.set(4, y, 1, STONE);
        }
        world.set(7, 2, 0, WATER);
        for (int y = 1; y <= 4; y++) {
            world.set(8, y, 0, STONE);
        }
        world.set(7, 3, 0, LADDER);
        world.set(7, 4, 0, LADDER);
        return world;
    }

    private static ConstraintGoal farTop() {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 7.7, 9.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 5.0));
        return new ConstraintGoal(box, 5.0);
    }

    @Test
    public void aKickOutOfTheWaterReachesTheLadderAndTheStandAboveIt() {
        lands(world(true), 1.0, top(), false);
    }

    @Test
    public void theFirstWaterLeadsToTheSecondOneAndUpFromThere() {
        lands(twoWaters(), 2.0, farTop(), true);
    }

    private static void lands(FastWorld world, double height, ConstraintGoal goal, boolean chained) {
        RouteChainKick kick = new RouteChainKick(new FastWorld[]{world}, start(height), goal, 150, 24);
        kick.quick = true;
        assertTrue(kick.possible());
        assertEquals(chained, kick.chained());
        List<FastPlayer> ends = new ArrayList<FastPlayer>();
        int ticks = kick.search(80, () -> kick.work() > 4_000_000L, (player, keys, yaws) -> {
            FastPlayer p = start(height);
            Movement189 movement = new Movement189(world);
            for (int i = 0; i < keys.length; i++) {
                p.yaw = yaws[i];
                movement.tick(p, keys[i]);
            }
            assertEquals(p.posX, player.posX, 0.0);
            assertEquals(p.posY, player.posY, 0.0);
            assertEquals(p.posZ, player.posZ, 0.0);
            ends.add(p);
        });
        assertTrue(ticks > 0);
        assertFalse(ends.isEmpty());
        for (FastPlayer end : ends) {
            assertTrue(end.onGround);
            assertEquals(5.0, end.posY, 0.0);
        }
    }

    @Test
    public void aGivenWayIsNeverLostInANarrowSearch() {
        FastWorld world = world(true);
        List<int[]> keys = new ArrayList<int[]>();
        List<float[]> yaws = new ArrayList<float[]>();
        RouteChainKick first = new RouteChainKick(new FastWorld[]{world}, start(1.0), top(), 150, 24);
        first.quick = true;
        int ticks = first.search(80, () -> false, (player, k, y) -> {
            keys.add(k);
            yaws.add(y);
        });
        assertTrue(ticks > 0);
        FastPlayer[] way = new FastPlayer[ticks];
        FastPlayer p = start(1.0);
        Movement189 movement = new Movement189(world);
        for (int t = 0; t < ticks; t++) {
            way[t] = p.copy();
            p.yaw = yaws.get(0)[t];
            movement.tick(p, keys.get(0)[t]);
        }
        RouteChainKick again = new RouteChainKick(new FastWorld[]{world}, start(1.0), top(), 1, 8);
        again.quick = true;
        again.loose = true;
        again.along(way, keys.get(0), yaws.get(0));
        int found = again.search(ticks, () -> false, (player, k, y) -> assertTrue(player.onGround));
        assertTrue(found > 0 && found <= ticks);
    }

    @Test
    public void restingThreadsChangeNothingInTheResult() throws InterruptedException {
        List<int[]> alone = new ArrayList<int[]>();
        long work = keys(null, alone);
        RouteChainCrew crew = new RouteChainCrew();
        boolean[] over = new boolean[1];
        Thread[] resting = new Thread[3];
        for (int i = 0; i < resting.length; i++) {
            resting[i] = new Thread(() -> {
                while (true) {
                    crew.help(5L);
                    synchronized (over) {
                        if (over[0]) {
                            return;
                        }
                    }
                }
            });
            resting[i].start();
        }
        List<int[]> together = new ArrayList<int[]>();
        long same = keys(crew, together);
        synchronized (over) {
            over[0] = true;
        }
        for (Thread thread : resting) {
            thread.join();
        }
        assertTrue(crew.helped() > 0);
        assertEquals(work, same);
        assertEquals(alone.size(), together.size());
        for (int i = 0; i < alone.size(); i++) {
            assertArrayEquals(alone.get(i), together.get(i));
        }
    }

    private static long keys(RouteChainCrew crew, List<int[]> out) {
        RouteChainKick kick = new RouteChainKick(new FastWorld[]{world(true)}, start(1.0), top(), 150, 24);
        kick.quick = true;
        kick.crew = crew;
        assertTrue(kick.search(80, () -> false, (player, keys, yaws) -> out.add(keys)) > 0);
        return kick.work();
    }

    @Test
    public void withoutWaterThereIsNoKick() {
        assertFalse(new RouteChainKick(new FastWorld[]{world(false)}, start(1.0), top(), 400, 24).possible());
    }

    @Test
    public void theTickOfACrossingIsTheOneOfTheFlight() {
        java.util.Random random = new java.util.Random(5);
        for (int i = 0; i < 20000; i++) {
            double gap = random.nextDouble() * 12.0 - 1.0;
            double pace = random.nextDouble() * 0.8 - 0.3;
            double speed = pace;
            int ticks = 0;
            for (double at = 0.0; at < gap && ticks < 26; ticks++) {
                speed += ticks == 1 ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
                at += speed;
                speed *= MovementRules.AIR_DRAG;
            }
            org.junit.Assert.assertEquals(ticks, RouteChainKick.crosses(gap, pace));
        }
    }
}

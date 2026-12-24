package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainPiecesTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 2, 0.6F, new double[]{0, 0, 0.875, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final double STANDING = -0.0784000015258789;
    private static final double EDGE = 0.95;
    private static final int BLOCKS = 4;
    private static final int GAP = 4;
    private static final int HOP = 12;
    private static final int HELD = 30;
    private static final int LONG = 200;
    private static final long LONGEST_NANOS = 20_000_000_000L;

    @Test
    public void aHopOnTheSpotIsTakenOutOfALongerRoute() {
        FastWorld world = new FastWorld(-6, -4, -6, 8, 12, BLOCKS * GAP + 6);
        for (int x = -6; x < 8; x++) {
            for (int z = -6; z < BLOCKS * GAP + 6; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, z >= 0 && z % GAP == 0 && z < BLOCKS * GAP && x == 0 && y == 0 ? STONE : AIR);
                }
            }
        }
        FastPlayer start = new FastPlayer();
        Movement189 movement = new Movement189(world);
        movement.setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        start.motionY = STANDING;
        int last = (BLOCKS - 1) * GAP;
        RouteGoal goal = new RouteChainSeams.Landing(new AABB(new Vec3dCore(-0.3, 1.0, last - 0.3), new Vec3dCore(1.3, 1.0, last + 1.3)));
        FastPlayer player = start.copy();
        int[] keys = new int[LONG];
        int ticks = 0;
        while (ticks < HOP || !GoalReach.of(goal).reached(player)) {
            boolean edge = player.onGround && (player.posZ + 0.3) % GAP > EDGE;
            keys[ticks] = ticks < HOP ? ticks == 0 ? FastMovement.JUMP : 0 : FastMovement.W | FastMovement.SPRINT | (edge ? FastMovement.JUMP : 0);
            movement.tick(player, keys[ticks++]);
            assertTrue("fell at " + ticks, player.posY > 0.9 && ticks < LONG);
        }
        keys = Arrays.copyOf(keys, ticks);
        float[] yaws = new float[ticks];
        long began = System.nanoTime();
        BooleanSupplier over = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChainMap map = new RouteChainMap(world, null, start, Collections.singletonList(goal.region()), 1, over);
        map.aim(goal.region());
        int[] shortest = {ticks};
        RouteChainPieces pieces = new RouteChainPieces(t -> world, goal, over, (k, y) -> {
            FastPlayer[] found = states(world, start, k, y);
            assertTrue(GoalReach.of(goal).reached(found[k.length]));
            shortest[0] = Math.min(shortest[0], k.length);
        });
        assertFalse(pieces.due());
        pieces.meet(keys, yaws, states(world, start, keys, yaws));
        assertTrue(pieces.due());
        while (pieces.due() && !over.getAsBoolean()) {
            pieces.step(map);
        }
        assertTrue(pieces.note(), shortest[0] <= ticks - HOP + 2);
        pieces.meet(keys, yaws, states(world, start, keys, yaws));
        assertFalse(pieces.due());
    }

    @Test
    public void aPlayerWhoHangsOnALadderForTooLongLeavesItSooner() {
        FastWorld world = new FastWorld(-6, -4, -6, 8, 12, 12);
        for (int x = -6; x < 8; x++) {
            for (int z = -6; z < 12; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int z = -3; z <= 0; z++) {
            world.set(0, 0, z, STONE);
        }
        for (int y = 1; y <= 3; y++) {
            world.set(0, y, 3, LADDER);
            world.set(0, y, 4, STONE);
        }
        FastPlayer start = new FastPlayer();
        Movement189 movement = new Movement189(world);
        movement.setPosition(start, 0.5, 1.0, -2.5);
        start.onGround = true;
        start.motionY = STANDING;
        RouteGoal goal = new RouteChainSeams.Landing(new AABB(new Vec3dCore(-0.3, 4.0, 3.7), new Vec3dCore(1.3, 4.0, 5.3)));
        FastPlayer player = start.copy();
        int[] keys = new int[LONG];
        int ticks = 0;
        int held = 0;
        while (!GoalReach.of(goal).reached(player)) {
            boolean hangs = (player.medium & Movement189.MEDIUM_LADDER) != 0 && held < HELD;
            held += hangs ? 1 : 0;
            keys[ticks] = hangs ? FastMovement.SNEAK : FastMovement.W | FastMovement.SPRINT | (player.onGround && player.posZ > EDGE ? FastMovement.JUMP : 0);
            movement.tick(player, keys[ticks++]);
            assertTrue("fell at " + ticks + " " + player, player.posY > 0.9 && ticks < LONG);
        }
        assertEquals(HELD, held);
        keys = Arrays.copyOf(keys, ticks);
        float[] yaws = new float[ticks];
        long began = System.nanoTime();
        BooleanSupplier over = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChainMap map = new RouteChainMap(world, null, start, Collections.singletonList(goal.region()), 1, over);
        map.aim(goal.region());
        int[] shortest = {ticks};
        RouteChainPieces pieces = new RouteChainPieces(t -> world, goal, over, (k, y) -> {
            assertTrue(GoalReach.of(goal).reached(states(world, start, k, y)[k.length]));
            shortest[0] = Math.min(shortest[0], k.length);
        });
        pieces.meet(keys, yaws, states(world, start, keys, yaws));
        while (pieces.due() && !over.getAsBoolean()) {
            pieces.step(map);
        }
        assertTrue(shortest[0] + " of " + ticks + pieces.note(), shortest[0] <= ticks - HELD + 5);
    }

    @Test
    public void aPlayerWhoWaitsInWaterLeavesItSooner() {
        FastWorld world = new FastWorld(-6, -4, -6, 8, 12, 12);
        for (int x = -6; x < 8; x++) {
            for (int z = -6; z < 12; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int z = -3; z < 8; z++) {
            boolean pool = z > 0 && z < 5;
            for (int y = pool ? -4 : 0; y <= 0; y++) {
                world.set(0, y, z, pool ? WATER : STONE);
            }
        }
        FastPlayer start = new FastPlayer();
        Movement189 movement = new Movement189(world);
        movement.setPosition(start, 0.5, 1.0, -2.5);
        start.onGround = true;
        start.motionY = STANDING;
        RouteGoal goal = new RouteChainSeams.Landing(new AABB(new Vec3dCore(-0.3, 1.0, 4.7), new Vec3dCore(1.3, 1.0, 6.3)));
        FastPlayer player = start.copy();
        int[] keys = new int[LONG];
        int ticks = 0;
        int held = 0;
        while (!GoalReach.of(goal).reached(player)) {
            boolean waits = player.inWater && held < HELD;
            held += waits ? 1 : 0;
            keys[ticks] = waits ? FastMovement.JUMP : FastMovement.W | FastMovement.SPRINT | (player.inWater ? FastMovement.JUMP : 0);
            movement.tick(player, keys[ticks++]);
            assertTrue("fell at " + ticks + " " + player.posY + " " + player.posZ, player.posY > -3.0 && ticks < LONG);
        }
        assertEquals(HELD, held);
        keys = Arrays.copyOf(keys, ticks);
        float[] yaws = new float[ticks];
        long began = System.nanoTime();
        BooleanSupplier over = () -> System.nanoTime() - began > LONGEST_NANOS;
        RouteChainMap map = new RouteChainMap(world, null, start, Collections.singletonList(goal.region()), 1, over);
        map.aim(goal.region());
        int[] shortest = {ticks};
        RouteChainPieces pieces = new RouteChainPieces(t -> world, goal, over, (k, y) -> {
            assertTrue(GoalReach.of(goal).reached(states(world, start, k, y)[k.length]));
            shortest[0] = Math.min(shortest[0], k.length);
        });
        pieces.meet(keys, yaws, states(world, start, keys, yaws));
        while (pieces.due() && !over.getAsBoolean()) {
            pieces.step(map);
        }
        assertTrue(shortest[0] + " of " + ticks + pieces.note(), shortest[0] <= ticks - HELD + 5);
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
}

package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteChainRestsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int WALKS = 12;
    private static final int RESTS = 40;
    private static final int GONE = 25;

    @Test
    public void aStandstillIsCutOut() {
        FastWorld world = floor();
        int[] keys = keys();
        PlanSearch.Given route = new RouteChainRests(tick -> world, start(), p -> p.posZ >= goal(world, keys)).cut(keys, new float[keys.length]);
        assertTrue(route.keys.length + "", route.keys.length < 2 * WALKS + RESTS / 2);
        assertTrue(ends(world, route).posZ >= goal(world, keys));
    }

    @Test
    public void aWaitForABlockIsCutOnlyAsFarAsTheBlockAllows() {
        FastWorld closed = floor();
        FastWorld open = floor();
        for (int x = -2; x <= 2; x++) {
            closed.set(x, 1, 4, STONE);
            closed.set(x, 2, 4, STONE);
        }
        int[] keys = keys();
        double goal = goal(open, keys);
        PlanSearch.Given route = new RouteChainRests(tick -> tick < GONE ? closed : open, start(), p -> p.posZ >= goal).cut(keys, new float[keys.length]);
        assertTrue(route.keys.length + "", route.keys.length < keys.length && route.keys.length > GONE);
    }

    @Test
    public void aRouteWithoutAStandstillStaysAsItIs() {
        FastWorld world = floor();
        int[] keys = new int[WALKS];
        Arrays.fill(keys, FastMovement.W);
        double goal = goal(world, keys);
        PlanSearch.Given route = new RouteChainRests(tick -> world, start(), p -> p.posZ >= goal).cut(keys, new float[WALKS]);
        assertEquals(WALKS, route.keys.length);
    }

    private static double goal(FastWorld world, int[] keys) {
        return ends(world, new PlanSearch.Given(keys, new float[keys.length])).posZ - 0.01;
    }

    private static FastPlayer ends(FastWorld world, PlanSearch.Given route) {
        FastPlayer p = start();
        Movement189 movement = Movement189.on(world);
        for (int i = 0; i < route.keys.length; i++) {
            p.yaw = route.yaws[i];
            movement.tick(p, route.keys[i]);
        }
        return p;
    }

    private static int[] keys() {
        int[] keys = new int[2 * WALKS + RESTS];
        Arrays.fill(keys, 0, WALKS, FastMovement.W);
        Arrays.fill(keys, WALKS + RESTS, keys.length, FastMovement.W);
        return keys;
    }

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(floor()).setPosition(p, 0.5, 1.0, 0.5);
        p.onGround = true;
        return p;
    }

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-6, -4, -6, 22, 10, 14);
        for (int x = -6; x < 16; x++) {
            for (int z = -6; z < 8; z++) {
                for (int y = -4; y < 6; y++) {
                    world.set(x, y, z, y <= 0 ? STONE : AIR);
                }
            }
        }
        return world;
    }
}

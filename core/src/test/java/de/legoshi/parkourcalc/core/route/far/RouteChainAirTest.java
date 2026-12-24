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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class RouteChainAirTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int IDLE = 3;
    private static final int TICKS = 70;
    private static final int OWN = 29;

    private final FastWorld world = new FastWorld(-20, -4, -20, 60, 20, 20);

    private FastPlayer[] play(FastPlayer from, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        FastPlayer p = from.copy();
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    @Test
    public void aSoonerWayThatEndsInAJumpComesBackOntoTheOldRows() {
        for (int x = -20; x < 60; x++) {
            for (int z = -20; z < 20; z++) {
                for (int y = -4; y < 20; y++) {
                    world.set(x, y, z, y == 0 ? STONE : AIR);
                }
            }
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        int[] keys = new int[TICKS];
        float[] yaws = new float[TICKS];
        for (int t = 0; t < TICKS; t++) {
            int run = t - IDLE;
            keys[t] = run < 0 ? 0 : FastMovement.W | FastMovement.SPRINT | (run % 12 == 0 ? FastMovement.JUMP : 0);
            yaws[t] = -90.0F;
        }
        FastPlayer[] states = play(start, keys, yaws);
        int[] ownKeys = Arrays.copyOfRange(keys, IDLE, IDLE + OWN);
        float[] ownYaws = new float[OWN];
        Arrays.fill(ownYaws, -89.4F);
        FastPlayer end = play(start, ownKeys, ownYaws)[OWN];
        assertFalse(end.onGround);
        PlanSearch.Given back = RouteChainAir.join(t -> world, states, keys, yaws, ownKeys, ownYaws, OWN + IDLE, TICKS);
        assertNotNull(back);
        assertTrue(back.keys.length + " ticks", back.keys.length < TICKS);
        FastPlayer[] all = play(start, back.keys, back.yaws);
        FastPlayer last = all[back.keys.length];
        assertEquals(states[TICKS].posX, last.posX, 1.0e-4);
        assertEquals(states[TICKS].posZ, last.posZ, 1.0e-4);
        assertEquals(states[TICKS].posY, last.posY, 1.0e-9);
    }
}

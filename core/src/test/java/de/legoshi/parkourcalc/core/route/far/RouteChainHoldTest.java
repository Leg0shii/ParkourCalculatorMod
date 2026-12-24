package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteChainHoldTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final double WALL = 5.575;

    private final FastWorld world = world();
    private final int[] keys = new int[RouteChainHold.MOST];
    private final float[] yaws = new float[RouteChainHold.MOST];

    private static FastWorld world() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int y = 1; y <= 3; y++) {
            world.set(5, y, 0, LADDER);
            world.set(6, y, 0, STONE);
        }
        return world;
    }

    private static PlanLadder ladder() {
        return PlanLadder.narrow(5, 0, 1, 3, 1, 0, WALL, 1, 4, new double[]{0.0, 1.0});
    }

    private FastPlayer caught(double x, double speed) {
        FastPlayer p = new FastPlayer();
        new Movement189(world).setPosition(p, x, 1.6, 0.5);
        p.motionX = speed;
        p.motionY = -0.5;
        p.sprinting = true;
        return p;
    }

    private static int wall(FastPlayer[] states) {
        for (int i = 0; i < states.length; i++) {
            if (states[i] != null && states[i].collidedHorizontally) {
                return i;
            }
        }
        return -1;
    }

    @Test
    public void aPlayerWhoDriftsAwayInTheLowestCellHoldsOnAndReachesTheWall() {
        FastPlayer from = caught(5.35, -0.05);
        FastPlayer[] states = RouteChainHold.states(new FastWorld[]{world}, ladder(), from, keys, yaws);
        int wall = wall(states);
        assertTrue("wall at " + wall, wall > 0);
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i <= wall; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
            assertTrue(p.posY >= 1.0);
        }
        assertEquals(p.posX, states[wall].posX, 0.0);
        assertEquals(p.posY, states[wall].posY, 0.0);
        assertEquals(WALL, p.posX, 1.0e-3);
    }

    @Test
    public void aPlayerWhoFliesOutOfTheCellIsNotHeld() {
        FastPlayer[] states = RouteChainHold.states(new FastWorld[]{world}, ladder(), caught(5.2, -0.3), keys, yaws);
        assertEquals(-1, wall(states));
        assertNull(states[states.length - 1]);
    }
}

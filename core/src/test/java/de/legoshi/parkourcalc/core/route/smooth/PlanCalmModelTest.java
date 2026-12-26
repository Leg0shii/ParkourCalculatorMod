package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanCalmModelTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind EDGE = BlockKind.of("minecraft:stone", 1, 0.6F, new double[]{0, 0, 0, 1, 1, 0.125});
    private static final double EDGE_FROM = 0.7;
    private static final double CEILING_TO = 0.3;
    private static final int TICKS = 12;

    @Test
    public void aLandingThatStepsUpKeepsThePlayerOverTheLowBlock() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        world.set(2, 0, 1, EDGE);
        world.set(3, 1, 0, STONE);
        FastPlayer player = new FastPlayer();
        new Movement189(world).setPosition(player, 0.5, 3.6, 0.5);
        player.motionX = 0.25;
        player.sprinting = true;
        player.jumpMovementFactor = 0.026F;
        int[] keys = new int[TICKS];
        float[] yaws = new float[TICKS];
        Arrays.fill(keys, FastMovement.W | FastMovement.SPRINT);
        Arrays.fill(yaws, -74.0F);
        FastPlayer[] trace = played(world, player, keys, yaws);
        int step = 0;
        while (trace[step].onGround || !trace[step + 1].onGround) step++;
        assertTrue(trace[step].posY < 2.0 && trace[step + 1].posY == 2.0);

        PlanCalmModel model = new PlanCalmModel(world, null, trace, keys, yaws, new double[]{2.7, 4.3, -0.3, 1.3}, false, null);
        double[][] place = places(trace);
        model.freeze(place);
        assertTrue(staysOver(model.rows(), step, EDGE_FROM));
        assertFalse(staysOver(model.rows(), step - 1, EDGE_FROM));

        assertFalse(stays(model.rows(), 4, trace[4].posZ));
        double[] keeps = new double[TICKS + 1];
        keeps[4] = 1.0e-4;
        model = new PlanCalmModel(world, null, trace, keys, yaws, new double[]{2.7, 4.3, -0.3, 1.3}, false, keeps);
        model.freeze(place);
        assertTrue(stays(model.rows(), 4, trace[4].posZ));
        assertFalse(stays(model.rows(), 5, trace[5].posZ));

        for (int t = 4; t <= TICKS; t++) {
            trace[t].posZ += 0.01;
        }
        model = new PlanCalmModel(world, null, trace, keys, yaws, new double[]{2.7, 4.3, -0.3, 1.3}, false, null);
        assertEquals("move at 3", model.gap);
        assertEquals(4, model.gapTick);
        model = new PlanCalmModel(world, null, trace, keys, yaws, new double[]{2.7, 4.3, -0.3, 1.3}, false, keeps);
        assertEquals("", model.gap);
    }

    @Test
    public void aJumpIntoTheSideOfALowCeilingStartsBesideIt() {
        int jump = 2;
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = -4; x < 8; x++) {
            for (int z = -3; z < 3; z++) world.set(x, 0, z, STONE);
            world.set(x, 3, -1, STONE);
        }
        FastPlayer player = new FastPlayer();
        new Movement189(world).setPosition(player, 0.5, 1.0, 0.34);
        player.motionX = 0.15;
        player.motionY = -0.0784000015258789;
        player.onGround = true;
        player.sprinting = true;
        player.jumpMovementFactor = 0.026F;
        int[] keys = new int[jump + 2];
        float[] yaws = new float[keys.length];
        Arrays.fill(keys, FastMovement.W | FastMovement.SPRINT);
        keys[jump] |= FastMovement.JUMP;
        Arrays.fill(yaws, -95.0F);
        FastPlayer[] trace = played(world, player, keys, yaws);
        assertTrue(trace[jump].posZ > CEILING_TO && trace[jump + 1].posZ < CEILING_TO);
        assertEquals(1.0, trace[jump + 1].posY, 0.0);
        assertFalse(trace[jump + 1].onGround);

        PlanCalmModel model = new PlanCalmModel(world, null, trace, keys, yaws, new double[]{-3.0, 7.0, -2.0, 2.0}, false, null);
        assertEquals("", model.gap);
        model.freeze(places(trace));
        assertTrue(staysOver(model.rows(), jump, CEILING_TO));
        assertFalse(staysOver(model.rows(), jump + 1, CEILING_TO));
    }

    @Test
    public void aPlayerPressedAgainstAWallStaysOnTheBlockBelow() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        world.set(0, 0, 0, STONE);
        world.set(0, 0, -2, STONE);
        world.set(0, 1, 1, STONE);
        FastPlayer player = new FastPlayer();
        new Movement189(world).setPosition(player, 0.5, 1.0, 0.7);
        player.motionY = -0.0784000015258789;
        player.onGround = true;
        int[] keys = new int[2];
        float[] yaws = new float[keys.length];
        FastPlayer[] trace = played(world, player, keys, yaws);
        assertTrue(trace[1].onGround && trace[2].onGround);

        PlanCalmModel model = new PlanCalmModel(world, null, trace, keys, yaws, new double[]{-0.3, 1.3, -0.3, 1.3}, false, null);
        double[][] place = places(trace);
        place[1][1] += 5.0e-5;
        model.freeze(place);
        assertTrue(staysOver(model.rows(), 1, -0.3));
    }

    private static FastPlayer[] played(FastWorld world, FastPlayer player, int[] keys, float[] yaws) {
        FastPlayer[] trace = new FastPlayer[keys.length + 1];
        trace[0] = player.copy();
        Movement189 movement = new Movement189(world);
        for (int t = 0; t < keys.length; t++) {
            player.yaw = yaws[t];
            movement.tick(player, keys[t]);
            trace[t + 1] = player.copy();
        }
        return trace;
    }

    private static double[][] places(FastPlayer[] trace) {
        double[][] place = new double[2][trace.length];
        for (int t = 0; t < trace.length; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        return place;
    }

    private static boolean stays(PlanCalmModel.Rows rows, int tick, double z) {
        int sides = 0;
        for (int i = 0; i < rows.count; i++) {
            sides += rows.tick[i] == tick && rows.axis[i] == 1 && Math.abs(Math.abs(rows.limit[i]) - z) < 2.0e-4 ? 1 : 0;
        }
        return sides == 2;
    }

    private static boolean staysOver(PlanCalmModel.Rows rows, int tick, double from) {
        for (int i = 0; i < rows.count; i++) {
            if (rows.tick[i] == tick && rows.axis[i] == 1 && rows.sign[i] < 0.0 && Math.abs(rows.limit[i] - from) < 1.0e-3) return true;
        }
        return false;
    }
}

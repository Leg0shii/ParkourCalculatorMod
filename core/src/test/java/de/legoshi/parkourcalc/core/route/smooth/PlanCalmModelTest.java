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
        FastPlayer[] trace = new FastPlayer[TICKS + 1];
        trace[0] = player.copy();
        Movement189 movement = new Movement189(world);
        for (int t = 0; t < TICKS; t++) {
            player.yaw = yaws[t];
            movement.tick(player, keys[t]);
            trace[t + 1] = player.copy();
        }
        int step = 0;
        while (trace[step].onGround || !trace[step + 1].onGround) step++;
        assertTrue(trace[step].posY < 2.0 && trace[step + 1].posY == 2.0);

        PlanCalmModel model = new PlanCalmModel(world, null, trace, keys, yaws, new double[]{2.7, 4.3, -0.3, 1.3}, false, null);
        double[][] place = new double[2][TICKS + 1];
        for (int t = 0; t <= TICKS; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        model.freeze(place);
        assertTrue(staysOver(model.rows(), step));
        assertFalse(staysOver(model.rows(), step - 1));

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

    private static boolean stays(PlanCalmModel.Rows rows, int tick, double z) {
        int sides = 0;
        for (int i = 0; i < rows.count; i++) {
            sides += rows.tick[i] == tick && rows.axis[i] == 1 && Math.abs(Math.abs(rows.limit[i]) - z) < 2.0e-4 ? 1 : 0;
        }
        return sides == 2;
    }

    private static boolean staysOver(PlanCalmModel.Rows rows, int tick) {
        for (int i = 0; i < rows.count; i++) {
            if (rows.tick[i] == tick && rows.axis[i] == 1 && rows.sign[i] < 0.0 && Math.abs(rows.limit[i] - EDGE_FROM) < 1.0e-3) return true;
        }
        return false;
    }
}

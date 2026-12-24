package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanKeysRampTest {

    private static final int TICKS = 16;
    private static final int FLICK = 9;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final float[] yaws = new float[TICKS];
    private final int[] keys = new int[TICKS];

    private FastPlayer[] walk(int[] pressed, float[] facing) {
        FastPlayer p = new FastPlayer();
        Movement189 movement = new Movement189(world);
        movement.setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        FastPlayer[] out = new FastPlayer[pressed.length + 1];
        out[0] = p.copy();
        for (int t = 0; t < pressed.length; t++) {
            p.yaw = facing[t];
            movement.tick(p, pressed[t]);
            out[t + 1] = p.copy();
        }
        return out;
    }

    @Test
    public void spreadsAFlickOverSwitchingKeysAndKeepsThePath() {
        for (int x = -15; x <= 15; x++) {
            for (int z = -15; z <= 15; z++) {
                world.set(x, 0, z, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1}));
            }
        }
        Arrays.fill(keys, PlanCalmModel.SETS[1]);
        Arrays.fill(yaws, 0, FLICK, 135.0F);
        Arrays.fill(yaws, FLICK, TICKS, 75.0F);
        FastPlayer[] trace = walk(keys, yaws);
        PlanCalmModel model = new PlanCalmModel(world, null, trace, keys, yaws, new double[]{-15.0, 15.0, -15.0, 15.0});
        assertEquals("", model.gap);
        double[][] place = new double[2][TICKS + 1];
        for (int t = 0; t <= TICKS; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        model.freeze(place);
        PlanCalmModel.Path path = model.new Path();
        double[] yaw = new double[TICKS];
        int[] set = new int[TICKS];
        for (int t = 0; t < TICKS; t++) {
            yaw[t] = yaws[t];
            set[t] = 1;
        }
        model.run(yaw, set, path);
        PlanKeysRamp ramp = new PlanKeysRamp(model, false);
        double nearest = Double.MAX_VALUE;
        double held = 0.0;
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed);
            double[] turned = yaw.clone();
            int[] picked = set.clone();
            int middle = PlanKeysRamp.roughest(135.0, 0.0, yaw, 0, TICKS, random);
            if (!ramp.lay(135.0, middle, 0, TICKS, turned, picked, path.thrust, random)) {
                assertTrue(Arrays.equals(yaw, turned) && Arrays.equals(set, picked));
                continue;
            }
            double most = 0.0;
            float[] facing = new float[TICKS];
            int[] pressed = new int[TICKS];
            for (int t = 0; t < TICKS; t++) {
                most = Math.max(most, t == 0 ? 0.0 : Math.abs(turned[t] - turned[t - 1]));
                facing[t] = (float) turned[t];
                pressed[t] = PlanCalmModel.SETS[picked[t]];
            }
            if (most < 10.0) {
                FastPlayer end = walk(pressed, facing)[TICKS];
                double missed = Math.hypot(end.posX - trace[TICKS].posX, end.posZ - trace[TICKS].posZ);
                if (missed < nearest) {
                    nearest = missed;
                    FastPlayer same = walk(keys, facing)[TICKS];
                    held = Math.hypot(same.posX - trace[TICKS].posX, same.posZ - trace[TICKS].posZ);
                }
            }
        }
        assertTrue("nearest end " + nearest + ", with the same keys " + held, nearest < 0.05 && nearest < 0.5 * held);
    }
}

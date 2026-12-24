package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WindowRestTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int TICKS = 14;
    private static final int AT = 5;

    @Test
    public void aRestingSpeedIsPlayedAsStoppedOnItsAxisOnly() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = -2; x <= 12; x++) {
            for (int z = -3; z <= 3; z++) {
                world.set(x, 0, z, STONE);
            }
        }
        Movement189 movement = Movement189.on(world);
        FastPlayer start = new FastPlayer();
        movement.setPosition(start, 0.5, 1.0, 0.5);
        start.motionX = 0.15;
        start.motionY = -0.0784000015258789;
        start.onGround = true;
        start.sprinting = true;
        int[] keys = new int[TICKS];
        FastPlayer[] states = new FastPlayer[TICKS + 1];
        FastPlayer p = new FastPlayer();
        p.copyFrom(start);
        for (int t = 0; t <= TICKS; t++) {
            states[t] = new FastPlayer();
            states[t].copyFrom(p);
            if (t < TICKS) {
                keys[t] = FastMovement.W | FastMovement.SPRINT | (t == 0 ? FastMovement.JUMP : 0);
                p.yaw = -88.0F;
                movement.tick(p, keys[t]);
            }
        }
        WindowScene scene = new WindowScene(t -> world, states);
        WindowPlan plan = scene.read(states, keys);
        WindowRollout rollout = new WindowRollout(start, scene);
        double[] headings = new double[WindowRollout.MAX_TICKS];
        Arrays.fill(headings, -88.0);
        assertTrue(rollout.play(plan, headings));
        double[][] free = places(rollout);
        double speed = rollout.states[AT].motionZ;
        assertTrue(Math.abs(speed) > 1.0e-4);
        rollout.rest(AT, false);
        assertTrue(rollout.play(plan, headings));
        double[][] rested = places(rollout);
        assertEquals(free[AT][1], rested[AT][1], 0.0);
        assertEquals(free[AT + 1][1] - speed, rested[AT + 1][1], 1.0e-9);
        for (int t = 0; t < free.length; t++) {
            assertEquals(free[t][0], rested[t][0], 0.0);
        }
        rollout.moveOn();
        assertTrue(rollout.play(plan, headings));
        double[][] again = places(rollout);
        for (int t = 0; t < free.length; t++) {
            assertEquals(free[t][1], again[t][1], 0.0);
        }
    }

    private static double[][] places(WindowRollout rollout) {
        double[][] out = new double[rollout.length + 1][];
        for (int t = 0; t < out.length; t++) {
            out[t] = new double[]{rollout.states[t].posX, rollout.states[t].posZ};
        }
        return out;
    }
}

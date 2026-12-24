package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class RouteStillTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int TICKS = 30;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 30);
    private final FastPlayer from = new FastPlayer();

    private FastPlayer run(int[] keys, float[] yaws, int ticks) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(world);
        for (int t = 0; t < ticks; t++) {
            p.yaw = yaws[t];
            movement.tick(p, keys[t]);
        }
        return p;
    }

    private float[] still(float[] yaws) {
        for (int x = -10; x < 20; x++) {
            for (int z = -10; z < 20; z++) {
                world.set(x, 0, z, STONE);
            }
        }
        new Movement189(world).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        int[] keys = new int[yaws.length];
        Arrays.fill(keys, FastMovement.W | FastMovement.SPRINT);
        FastPlayer known = run(keys, yaws, yaws.length);
        double[] rect = {known.posX - 1.0, known.posX + 1.0,
                0.5 * (known.posZ + run(keys, yaws, yaws.length - 1).posZ), known.posZ + 1.0};
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, rect[0], rect[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, rect[2], rect[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        RouteStill.Result out = RouteStill.still(world, null, from, GoalReach.of(new ConstraintGoal(box, 1.0)), rect, keys, yaws,
                -1, null, 2_000_000_000L, () -> false);
        assertNotNull(out);
        assertTrue(out.after < out.before);
        FastPlayer p = run(keys, out.yaws, keys.length);
        assertTrue(p.posX >= rect[0] && p.posX <= rect[1] && p.posZ >= rect[2] && p.posZ <= rect[3]);
        return out.yaws;
    }

    @Test
    public void smallTurnsBackAndForthBecomeOneSteadyHold() {
        float[] yaws = new float[TICKS];
        for (int t = 0; t < TICKS; t++) {
            yaws[t] = t % 2 == 0 ? 0.5F : 0.0F;
        }
        float[] out = still(yaws);
        for (int t = 1; t < TICKS; t++) {
            assertEquals("turn at " + t, 0.0F, out[t] - out[t - 1], 0.0F);
        }
    }

    @Test
    public void turnsTooSmallForTheGameBecomeZeroAndACurveStaysOneTurn() {
        float[] yaws = new float[TICKS];
        for (int t = 1; t < TICKS; t++) {
            yaws[t] = yaws[t - 1] + (t >= 10 && t < 20 ? 5.0F : t % 2 == 0 ? 0.002F : -0.001F);
        }
        float[] out = still(yaws);
        for (int t = 1; t < TICKS; t++) {
            float turn = out[t] - out[t - 1];
            assertTrue("turn at " + t + " is " + turn, turn == 0.0F || turn >= FacingTurn.CELL);
        }
        assertEquals(50.0, out[TICKS - 1] - out[0], 5.0);
    }

    @Test
    public void aFacingThatPushesAlikeNeedsNoTurn() {
        assertEquals(0.0F, FacingTurn.to(10.0F, 10.0004F), 0.0F);
    }
}

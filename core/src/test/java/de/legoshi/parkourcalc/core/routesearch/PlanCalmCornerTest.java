package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PlanCalmCornerTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final double[] RECT = {-100.0, 100.0, -100.0, 100.0};
    private static final int TICKS = 24;

    private final double[][] place = new double[2][TICKS + 1];

    private PlanCalmModel walk(double x0, double z, boolean pillar) {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = -1; x <= 12; x++) {
            for (int side = -2; side <= 2; side++) {
                world.set(x, 0, side, STONE);
            }
        }
        if (pillar) {
            world.set(3, 1, 1, STONE);
        }
        Movement189 movement = new Movement189(world);
        FastPlayer p = new FastPlayer();
        movement.setPosition(p, x0, 1.0, z);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        int[] keys = new int[TICKS];
        float[] yaws = new float[TICKS];
        Arrays.fill(keys, FastMovement.W | FastMovement.SPRINT);
        Arrays.fill(yaws, -90.0F);
        FastPlayer[] trace = new FastPlayer[TICKS + 1];
        trace[0] = p.copy();
        for (int t = 0; t < TICKS; t++) {
            p.yaw = yaws[t];
            movement.tick(p, keys[t]);
            trace[t + 1] = p.copy();
        }
        for (int t = 0; t <= TICKS; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        PlanCalmModel model = new PlanCalmModel(world, null, trace, keys, yaws, RECT);
        assertEquals("", model.gap);
        model.freeze(place);
        return model;
    }

    @Test
    public void movesATickToTheOtherSideOfACornerAndBack() {
        Random random = new Random(3L);
        int crossed = 0;
        for (int start = 0; start < 6; start++) {
            PlanCalmModel model = walk(0.4 + 0.05 * start, 0.69, true);
            PlanCalmModel.Rows rows = model.rows();
            for (int i = 0; i < 200; i++) {
                double[][] moved = PlanCalmCorner.across(model, place, random);
                model.freeze(moved);
                crossed += model.same(rows) ? 0 : 1;
                model.rows(rows);
                assertTrue(model.same(rows));
            }
        }
        assertTrue("crossed " + crossed, crossed > 10);
    }

    @Test
    public void leavesARouteWithRoomAlone() {
        assertNull(PlanCalmCorner.across(walk(0.5, 0.0, true), place, new Random(3L)));
        assertNull(PlanCalmCorner.across(walk(0.5, 0.0, false), place, new Random(3L)));
    }
}

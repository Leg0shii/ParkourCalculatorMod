package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteTurnsTest {

    private static final int TICKS = 216;
    private static final int LENGTH = 90;
    private static final double SPARE = 1.0e-5;

    private final int[] keys = new int[TICKS];
    private final float[] yaws = new float[TICKS];
    private final double[] edgeOff = new double[TICKS];
    private final double[] edgeOn = new double[TICKS];
    private int gaps;
    private double spare = SPARE;

    private static BlockKind floor(double from, double to) {
        return BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{from, 0, 0, to, 1, 1});
    }

    private FastWorld world(boolean open) {
        FastWorld world = new FastWorld(-20, -10, -20, LENGTH + 20, 30, 20);
        for (int x = -2; x < LENGTH; x++) {
            double from = 0.0;
            double to = 1.0;
            for (int g = 0; open && g < gaps; g++) {
                if (edgeOff[g] < x + 1 && edgeOn[g] > x) {
                    to = Math.max(0.0, Math.min(to, edgeOff[g] <= x ? to : edgeOff[g] - x));
                    from = edgeOff[g] <= x ? Math.min(1.0, edgeOn[g] - x) : from;
                }
            }
            for (int z = -4; z <= 4 && to > from; z++) {
                world.set(x, 0, z, floor(from, to));
            }
        }
        return world;
    }

    private FastPlayer origin(FastWorld world) {
        FastPlayer p = new FastPlayer();
        new Movement189(world).setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        p.yaw = -90.0F;
        return p;
    }

    private FastPlayer run(FastWorld world, float[] facings, boolean relative, boolean measure) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin(world);
        boolean before = true;
        double last = p.posX;
        double held = last;
        gaps = measure ? 0 : gaps;
        for (int t = 0; t < TICKS; t++) {
            p.yaw = relative ? p.yaw + FacingTurn.to(p.yaw, facings[t]) : facings[t];
            movement.tick(p, keys[t]);
            if (measure && before && !p.onGround) {
                edgeOff[gaps] = held - 0.3 + spare;
            }
            if (measure && !before && p.onGround) {
                edgeOn[gaps++] = last + 0.3 - spare;
            }
            before = p.onGround;
            held = last;
            last = p.posX;
        }
        return p;
    }

    private void course() {
        for (int t = 0; t < TICKS; t++) {
            keys[t] = FastMovement.W | FastMovement.SPRINT | (t % 14 == 6 ? FastMovement.JUMP : 0);
            yaws[t] = -90.0F + (t / 4 % 2 == 0 ? 20.013F : -20.017F) + (t % 40 < 4 ? 360.0F : 0.0F);
        }
        run(world(false), yaws, false, true);
    }

    private float[] settled(FastWorld world, GoalReach goal, long work) {
        return new RouteTurns(world, null, origin(world), keys, yaws, goal, work, () -> false).settle();
    }

    @Test
    public void aLongRouteOverTightEdgesStillLandsWithRelativeTurns() {
        course();
        FastWorld world = world(true);
        FastPlayer end = run(world, yaws, false, false);
        assertTrue(gaps > 10 && end.onGround);
        GoalReach goal = p -> p.onGround && p.posX >= end.posX - SPARE;
        assertFalse(goal.reached(run(world, yaws, true, false)));
        float[] settled = settled(world, goal, 3_000_000L);
        assertNotNull(settled);
        assertTrue(goal.reached(run(world, settled, true, false)));
    }

    @Test
    public void edgesTenTimesTighterStillLandWithManyStatesPerTick() {
        spare = Double.parseDouble(System.getProperty("pkc.test.spare", "1.0e-6"));
        course();
        FastWorld world = world(true);
        FastPlayer end = run(world, yaws, false, false);
        assertTrue(gaps > 10 && end.onGround);
        GoalReach goal = p -> p.onGround && p.posX >= end.posX - SPARE;
        float[] settled = new RouteTurnsBeam(world, null, origin(world), keys, yaws, goal, 3_000_000L, () -> false).settle();
        assertNotNull(settled);
        assertTrue(goal.reached(run(world, settled, true, false)));
    }

    @Test
    public void aPlayerThatFollowsItsFacingWalksWhatTheRelativeTurnsWalk() {
        course();
        FastWorld world = world(false);
        Movement189 movement = new Movement189(world);
        for (float start : new float[]{-90.0F, 624.0738F, -1000.5F}) {
            FastPlayer found = origin(world);
            found.yaw = start;
            FastPlayer rows = found.copy();
            found.follows = true;
            found.facing = start;
            float[] facings = new float[yaws.length];
            for (int t = 0; t < yaws.length; t++) facings[t] = FacingTurn.follow(t == 0 ? start : facings[t - 1], yaws[t]);
            for (int t = 0; t < TICKS; t++) {
                found.yaw = yaws[t];
                movement.tick(found, keys[t]);
                rows.yaw += FacingTurn.to(rows.yaw, facings[t]);
                movement.tick(rows, keys[t]);
                assertEquals(found.posX, rows.posX, 0.0);
                assertEquals(found.posZ, rows.posZ, 0.0);
            }
        }
    }

    @Test
    public void theWorkIsLimited() {
        course();
        assertNull(settled(world(true), p -> false, 100_000L));
        assertNull(new RouteTurnsBeam(world(true), null, origin(world(true)), keys, yaws, p -> false, 100_000L, () -> false).settle());
    }
}

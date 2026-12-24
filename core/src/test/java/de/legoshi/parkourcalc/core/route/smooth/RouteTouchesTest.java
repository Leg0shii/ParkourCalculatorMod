package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteTouchesTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int MOST = 60;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private int[] keys = new int[MOST];
    private float[] yaws = new float[MOST];
    private int touched;

    private RouteLanding run(boolean wall) {
        for (int x = 0; x <= 15; x++) {
            for (int z = -1; z <= 1 && (x < 10 || x > 11); z++) {
                world.set(x, 0, z, STONE);
            }
        }
        if (wall) {
            world.set(5, 1, 2, STONE);
            world.set(5, 2, 2, STONE);
        }
        Movement189 movement = Movement189.on(world);
        movement.setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        from.yaw = -90.0F;
        FastPlayer p = from.copy();
        int n = 0;
        while (n < MOST && (p.posX < 11.7 || !p.onGround)) {
            keys[n] = RUN | (p.onGround && p.posX > 9.0 ? FastMovement.JUMP : 0);
            yaws[n] = p.posX < 5.0 ? -75.0F : -90.0F;
            p.yaw = yaws[n];
            movement.tick(p, keys[n++]);
            touched += p.collidedHorizontally ? 1 : 0;
        }
        assertTrue(p.onGround && n < MOST);
        keys = Arrays.copyOf(keys, n);
        yaws = Arrays.copyOf(yaws, n);
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 11.7, 16.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, -1.3, 2.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        return new RouteLanding(world, null, from, new ConstraintGoal(box, 1.0), () -> false);
    }

    private PlanCalm.Result known() {
        PlanCalm.Result out = new PlanCalm.Result();
        out.found = true;
        out.keys = keys;
        out.yaws = yaws;
        out.cost = PlanCalm.rate(from.yaw, yaws);
        return out;
    }

    @Test
    public void dropsAWallTouchAndLandsOnTheSameTick() {
        RouteLanding landing = run(true);
        assertTrue(touched > 0);
        RouteTouches touches = new RouteTouches(landing, 1);
        touches.add(known());
        assertFalse(touches.idle());
        PlanCalm.Result free = null;
        while (free == null && !touches.idle()) {
            free = touches.next();
        }
        assertNotNull(touches.note(), free);
        assertEquals(keys.length, free.keys.length);
        FastPlayer[] played = landing.play(free.keys, free.yaws);
        assertTrue(landing.goal.reached(played[keys.length]));
        int touching = 0;
        for (FastPlayer p : played) {
            touching += p.collidedHorizontally ? 1 : 0;
        }
        assertEquals(0, touching);
    }

    @Test
    public void asksNothingOfARouteWithoutTouches() {
        RouteLanding landing = run(false);
        assertEquals(0, touched);
        RouteTouches touches = new RouteTouches(landing, 1);
        touches.add(known());
        assertTrue(touches.idle());
        assertNull(touches.next());
    }

    @Test
    public void triesTheSameTouchesOnce() {
        RouteTouches touches = new RouteTouches(run(true), 1);
        touches.add(known());
        while (!touches.idle()) {
            touches.next();
        }
        touches.add(known());
        assertTrue(touches.idle());
    }

    @Test
    public void leavesARouteThatMissesAlone() {
        RouteLanding landing = run(true);
        yaws = new float[keys.length];
        RouteTouches touches = new RouteTouches(landing, 1);
        touches.add(known());
        while (!touches.idle()) {
            assertNull(touches.next());
        }
    }
}

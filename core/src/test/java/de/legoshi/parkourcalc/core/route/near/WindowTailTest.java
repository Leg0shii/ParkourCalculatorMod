package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class WindowTailTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int RUN = FastMovement.W | FastMovement.SPRINT;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final Movement189 movement = Movement189.on(world);
    private final int[] keys = new int[12];
    private final float[] yaws = new float[12];

    private FastPlayer start(double x) {
        FastPlayer p = new FastPlayer();
        movement.setPosition(p, x, 1.0, 0.5);
        p.motionX = 0.15;
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        p.sprinting = true;
        p.yaw = -90.0F;
        return p;
    }

    private WindowTail tail(double x) {
        return new WindowTail(world, null, start(x), keys, yaws, p -> p.onGround && p.posX > 6.0,
                new double[]{6.0, 9.0, -1.0, 2.0}, 1.0, () -> true);
    }

    @Test
    public void aRefusedArrivalMakesTheBoxSmallerUntilArrivalsFit() {
        for (int z = -2; z <= 2; z++) {
            for (int x = 0; x <= 10; x++) {
                if (x <= 3 || x >= 6) {
                    world.set(x, 0, z, STONE);
                }
            }
        }
        Arrays.fill(keys, RUN);
        keys[0] |= FastMovement.JUMP;
        Arrays.fill(yaws, -90.0F);
        double x = 3.9;
        while (tail(x - 0.01).target(0) != null) {
            x -= 0.01;
        }
        int all = 0;
        for (int k = 1; k <= 40; k++) {
            all += refusals(x + 0.002 * k);
        }
        assertTrue("no arrival was refused", all > 0);
    }

    private int refusals(double x) {
        WindowTail tail = tail(x);
        WindowRows.Target target = tail.target(0);
        assertNotNull(target);
        for (int refused = 0; refused < 8; refused++) {
            FastPlayer p = start(x);
            movement.setPosition(p, target.rects.get(0)[0], p.posY, p.posZ);
            p.motionX = target.motion[0];
            double[] before = {target.rects.get(0)[0], target.motion[0]};
            if (tail.finish(p, 0)) {
                return refused;
            }
            assertTrue(target.rects.get(0)[0] > before[0] || target.motion[0] > before[1]);
            assertTrue(target.rects.get(0)[0] < x && target.rects.get(0)[1] > x);
            assertTrue(target.motion[0] < 0.15 && target.motion[1] > 0.15);
        }
        fail("still refused after 8 tries from " + x);
        return 0;
    }
}

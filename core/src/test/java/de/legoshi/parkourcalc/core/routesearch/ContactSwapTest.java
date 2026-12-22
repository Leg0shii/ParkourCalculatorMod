package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ContactSwapTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int RUN = FastMovement.W | FastMovement.SPRINT;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private int[] keys = new int[60];
    private float[] yaws = new float[60];
    private ConstraintGoal goal;

    private void climb() {
        for (int z = -1; z <= 1; z++) {
            for (int x = 0; x <= 20; x++) {
                world.set(x, 0, z, STONE);
                if (x >= 5) {
                    world.set(x, 1, z, STONE);
                }
            }
        }
        Movement189 movement = Movement189.on(world);
        movement.setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        from.yaw = -90.0F;
        FastPlayer p = from.copy();
        int n = 0;
        while (p.posX < 12.0) {
            keys[n] = RUN | (p.posX > 2.5 && p.posX < 5.5 ? FastMovement.JUMP : 0);
            yaws[n] = -90.0F;
            p.yaw = yaws[n];
            movement.tick(p, keys[n++]);
        }
        assertTrue(p.onGround);
        keys = Arrays.copyOf(keys, n);
        yaws = Arrays.copyOf(yaws, n);
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 12.0, 13.0, true, true));
        box.add(Constraint.range(Constraint.Field.Z, -1.0, 2.0, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        goal = new ConstraintGoal(box, 2.0);
    }

    private int jumps(int[] pressed) {
        int out = 0;
        for (int key : pressed) {
            out += (key & FastMovement.JUMP) != 0 ? 1 : 0;
        }
        return out;
    }

    private ContactSwap.Result unchanged(int fromBefore) {
        ContactSwap.Config config = new ContactSwap.Config();
        config.cancelled = () -> true;
        config.fromBefore = fromBefore;
        return new ContactSwap(world, null, from, goal, config).improve(keys, yaws);
    }

    @Test
    public void dropsJumpPressesThatDoNothing() {
        climb();
        assertTrue(jumps(keys) > 1);
        ContactSwap.Result kept = unchanged(Integer.MAX_VALUE);
        assertEquals(keys.length, kept.keys.length);
        assertEquals(1, jumps(kept.keys));
        FastPlayer a = from.copy();
        FastPlayer b = from.copy();
        Movement189 movement = Movement189.on(world);
        for (int i = 0; i < keys.length; i++) {
            a.yaw = yaws[i];
            b.yaw = kept.yaws[i];
            movement.tick(a, keys[i]);
            movement.tick(b, kept.keys[i]);
            assertEquals(a.posX, b.posX, 0.0);
            assertEquals(a.posY, b.posY, 0.0);
            assertEquals(a.posZ, b.posZ, 0.0);
        }
    }

    @Test
    public void leavesOlderRowsAsTheyWerePressed() {
        climb();
        int[] pressed = keys.clone();
        assertArrayEquals(pressed, unchanged(10).keys);
    }
}

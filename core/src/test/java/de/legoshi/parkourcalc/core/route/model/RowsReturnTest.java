package de.legoshi.parkourcalc.core.route.model;

import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class RowsReturnTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int TICKS = 40;
    private static final int LANDING = 12;
    private static final int CASES = 60;

    private final FastWorld world = new FastWorld(-20, -4, -20, 60, 20, 20);

    private FastPlayer[] play(FastPlayer from, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        FastPlayer p = from.copy();
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    @Test
    public void endsExactlyInTheOldRowsAfterASmallPush() {
        for (int x = -20; x < 60; x++) {
            for (int z = -20; z < 20; z++) {
                for (int y = -4; y < 20; y++) {
                    world.set(x, y, z, y == 0 ? STONE : AIR);
                }
            }
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        int[] keys = new int[TICKS + LANDING];
        float[] yaws = new float[keys.length];
        Random random = new Random(5L);
        float yaw = -90.0F;
        for (int i = 0; i < keys.length; i++) {
            yaw += (float) (4.0 * random.nextDouble() - 2.0);
            yaws[i] = yaw;
            keys[i] = FastMovement.W | FastMovement.SPRINT | (i % 12 == 0 ? FastMovement.JUMP : 0);
        }
        FastPlayer[] all = play(start, keys, yaws);
        FastPlayer[] old = Arrays.copyOfRange(all, LANDING, all.length);
        int[] oldKeys = Arrays.copyOfRange(keys, LANDING, keys.length);
        float[] oldYaws = Arrays.copyOfRange(yaws, LANDING, yaws.length);
        FastWorld[] timeline = new FastWorld[TICKS];
        Arrays.fill(timeline, world);
        int back = 0;
        for (int k = 0; k < CASES; k++) {
            FastPlayer pushed = old[0].copy();
            double far = 0.02 * random.nextDouble();
            double way = 2.0 * Math.PI * random.nextDouble();
            new Movement189(world).setPosition(pushed, pushed.posX + far * Math.cos(way), pushed.posY, pushed.posZ + far * Math.sin(way));
            RowsReturn.Result hit = RowsReturn.back(timeline, pushed, oldKeys, oldYaws, old, 1, TICKS);
            if (hit.keys == null) {
                continue;
            }
            back++;
            FastPlayer end = play(pushed, Arrays.copyOf(hit.keys, hit.ticks), Arrays.copyOf(hit.yaws, hit.ticks))[hit.ticks];
            FastPlayer want = old[hit.ticks];
            assertNotNull(hit.yaws);
            assertEquals("case " + k, want.posX, end.posX, 2.0e-6);
            assertEquals("case " + k, want.posZ, end.posZ, 2.0e-6);
            assertEquals("case " + k, want.posY, end.posY, 1.0e-9);
            assertEquals("case " + k, want.motionX, end.motionX, 2.0e-6);
            assertEquals("case " + k, want.motionZ, end.motionZ, 2.0e-6);
            assertEquals("case " + k, want.onGround, end.onGround);
        }
        assertTrue(back + " of " + CASES + " came back", back > CASES / 2);
    }
}

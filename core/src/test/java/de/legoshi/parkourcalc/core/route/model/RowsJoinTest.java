package de.legoshi.parkourcalc.core.route.model;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RowsJoinTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int TICKS = 61;
    private static final int LANDING = 12;
    private static final int CASES = 20;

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
    public void everyJoinEndsWhereTheOldRowsEnd() {
        for (int x = -20; x < 60; x++) {
            for (int z = -20; z < 20; z++) {
                world.set(x, 0, z, STONE);
            }
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        int[] keys = new int[TICKS];
        float[] yaws = new float[TICKS];
        Random random = new Random(7L);
        float yaw = -90.0F;
        for (int i = 0; i < TICKS; i++) {
            yaw += (float) (4.0 * random.nextDouble() - 2.0);
            yaws[i] = yaw;
            keys[i] = FastMovement.W | FastMovement.SPRINT | (i % 12 == 0 ? FastMovement.JUMP : 0);
        }
        FastPlayer[] old = play(start, keys, yaws);
        assertTrue(old[LANDING].onGround);
        int joined = 0;
        for (int k = 0; k < CASES; k++) {
            FastPlayer pushed = old[LANDING].copy();
            double far = 0.1 * random.nextDouble();
            double way = 2.0 * Math.PI * random.nextDouble();
            new Movement189(world).setPosition(pushed, pushed.posX + far * Math.cos(way), pushed.posY, pushed.posZ + far * Math.sin(way));
            RowsJoin.Result hit = RowsJoin.join(tick -> world, old, keys, yaws, pushed, LANDING, LANDING, Integer.MAX_VALUE);
            if (hit.keys == null) {
                continue;
            }
            joined++;
            FastPlayer end = play(pushed, hit.keys, hit.yaws)[hit.keys.length];
            assertEquals("case " + k, old[TICKS].posX, end.posX, 1.0e-3);
            assertEquals("case " + k, old[TICKS].posY, end.posY, 1.0e-3);
            assertEquals("case " + k, old[TICKS].posZ, end.posZ, 1.0e-3);
        }
        assertTrue(joined + " of " + CASES + " joined", joined > CASES / 2);
    }
}

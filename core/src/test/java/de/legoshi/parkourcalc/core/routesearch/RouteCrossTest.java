package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteCrossTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int HOP = 12;
    private static final int HOPS = 10;
    private static final int REST = 9;
    private static final int RUN = FastMovement.W | FastMovement.SPRINT;

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-20, -4, -20, 80, 20, 20);
        for (int x = -20; x < 80; x++) {
            for (int z = -20; z < 20; z++) {
                for (int y = -4; y < 20; y++) {
                    world.set(x, y, z, y == 0 ? STONE : AIR);
                }
            }
        }
        return world;
    }

    private static int[] resting(int hop) {
        int[] keys = new int[HOPS * HOP + REST];
        int n = 0;
        for (int h = 0; h < HOPS; h++) {
            for (int t = 0; h == hop && t < REST; t++) {
                keys[n++] = 0;
            }
            for (int t = 0; t < HOP; t++) {
                keys[n++] = RUN | (t == 0 ? FastMovement.JUMP : 0);
            }
        }
        return keys;
    }

    private static FastPlayer play(FastWorld world, FastPlayer start, int[] keys, float[] yaws) {
        FastPlayer p = start.copy();
        Movement189 movement = Movement189.on(world);
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.tick(p, keys[t]);
        }
        return p;
    }

    @Test
    public void takesTheFastPieceOfEachRoute() {
        FastWorld world = floor();
        FastPlayer start = new FastPlayer();
        Movement189.on(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        int[] early = resting(0);
        int[] late = resting(7);
        float[] yaws = new float[early.length];
        Arrays.fill(yaws, -90.0F);
        float[] aside = yaws.clone();
        Arrays.fill(aside, 0, 3 * HOP, -89.7F);
        FastPlayer end = play(world, start, late, aside);
        RouteCross cross = new RouteCross(t -> world, start, way -> way.end().onGround && way.end().posX > end.posX - 2.0, () -> false);
        assertTrue(cross.add(early, yaws));
        cross.add(late, aside);
        assertEquals(early.length, cross.best().ticks());
        while (cross.step()) {
            Thread.yield();
        }
        RouteCross.Way best = cross.best();
        assertTrue(cross.note(), best.ticks() == HOPS * HOP);
        FastPlayer again = play(world, start, best.keys, best.yaws);
        assertTrue(again.onGround);
        assertEquals(best.end().posX, again.posX, 0.0);
        assertEquals(best.end().posZ, again.posZ, 0.0);
    }
}

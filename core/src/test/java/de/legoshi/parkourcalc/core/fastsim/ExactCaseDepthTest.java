package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertTrue;

public class ExactCaseDepthTest {

    private static final double DRAG = 0.9800000190734863D;

    @Test
    public void noFallWithABounceOrAClimbComesBackFromFurtherDown() {
        Random random = new Random(7L);
        for (int run = 0; run < 200_000; run++) {
            int ticks = 5 + random.nextInt(75);
            double fall = random.nextInt(3) == 0 ? 0.0 : random.nextDouble() * 12.0;
            double begin = random.nextDouble() * 4.0 - 3.5;
            double y = fall;
            double v = begin;
            double lowest = 0.0;
            int turn = 1 + random.nextInt(ticks);
            boolean bounce = random.nextBoolean();
            boolean back = false;
            for (int t = 0; t < ticks; t++) {
                if (t == turn && bounce) v = Math.abs(v);
                double move = t >= turn ? Math.max(0.6, v) : v;
                y += move;
                v = (v - 0.08D) * DRAG;
                lowest = Math.min(lowest, y);
                if (t >= turn && y >= 0.0) {
                    back = true;
                    break;
                }
            }
            if (back) assertTrue(ticks + " " + fall + " " + begin + " " + lowest, -lowest <= ExactCase.depth(fall, begin, ticks, 0.6) + 1.0e-9);
        }
    }
}

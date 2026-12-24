package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class RouteFloorsTest {

    private static double[] block(int x, int z) {
        return new double[]{x - 0.3, x + 1.3, z - 0.3, z + 1.3};
    }

    private static boolean holds(List<double[]> rects, double x, double z) {
        return rects.stream().anyMatch(r -> x > r[0] && x < r[1] && z > r[2] && z < r[3]);
    }

    @Test
    public void aFlatFieldIsOneArea() {
        List<double[]> blocks = new ArrayList<double[]>();
        for (int x = 0; x < 12; x++) {
            for (int z = 0; z < 7; z++) {
                blocks.add(block(x, z));
            }
        }
        List<double[]> wide = RouteFloors.wide(blocks);
        assertEquals(1, wide.size());
        assertArrayEquals(new double[]{-0.3, 12.3, -0.3, 7.3}, wide.get(0), 0.0);
    }

    @Test
    public void aCornerKeepsBothArms() {
        List<double[]> wide = RouteFloors.wide(Arrays.asList(block(0, 0), block(1, 0), block(2, 0), block(0, 1), block(0, 2)));
        assertEquals(2, wide.size());
        assertTrue(wide.stream().anyMatch(r -> Arrays.equals(r, new double[]{-0.3, 3.3, -0.3, 1.3})));
        assertTrue(wide.stream().anyMatch(r -> Arrays.equals(r, new double[]{-0.3, 1.3, -0.3, 3.3})));
    }

    @Test
    public void oneBlockStaysAsItIs() {
        List<double[]> one = Collections.singletonList(block(4, 4));
        assertSame(one, RouteFloors.wide(one));
    }

    @Test
    public void nothingIsAddedAndNothingIsLost() {
        Random random = new Random(7);
        for (int round = 0; round < 200; round++) {
            List<double[]> blocks = new ArrayList<double[]>();
            for (int x = 0; x < 6; x++) {
                for (int z = 0; z < 6; z++) {
                    if (random.nextInt(3) > 0) {
                        blocks.add(block(x, z));
                    }
                }
            }
            List<double[]> wide = RouteFloors.wide(blocks);
            for (int probe = 0; probe < 200; probe++) {
                double x = 7.0 * random.nextDouble() - 0.5;
                double z = 7.0 * random.nextDouble() - 0.5;
                assertEquals(holds(blocks, x, z), holds(wide, x, z));
            }
            for (double[] b : blocks) {
                assertTrue(wide.stream().anyMatch(r -> r[0] <= b[0] && r[1] >= b[1] && r[2] <= b[2] && r[3] >= b[3]));
            }
        }
    }
}

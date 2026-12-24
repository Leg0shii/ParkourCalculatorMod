package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertSame;

public class RouteOrderAroundTest {

    private static final double[] BLOCK = {2.0, 3.6, 7.0, 8.6, 1.0, 2.0};
    private static final double[] ALONG_X = {BLOCK[0], BLOCK[1]};
    private static final double[] ALONG_Z = {BLOCK[2], BLOCK[3]};

    private static RouteOrderLabel.Turn at(int tick, double x, double z, double zBefore) {
        return new RouteOrderLabel.Turn(tick, new double[]{x, z, zBefore, 1.0, 1.2, Double.NaN}, RouteOrderFlight.PATH);
    }

    @Test
    public void thePlacesBesideTheBlockMoveToItsOtherSide() {
        List<RouteOrderLabel.Turn> now = RouteOrderAround.turned(Arrays.asList(at(1, 1.9, 6.5, 6.2), at(2, 2.0, 6.8, 6.5)), 1, ALONG_X);
        assertArrayEquals(new double[]{3.7, 6.5, 6.2, 1.0, 1.2, Double.NaN}, now.get(0).block, 1.0e-9);
        assertArrayEquals(new double[]{3.6, 6.8, 6.5, 1.0, 1.2, Double.NaN}, now.get(1).block, 1.0e-9);
    }

    @Test
    public void bothPlacesOfATickMoveAlongZ() {
        List<RouteOrderLabel.Turn> now = RouteOrderAround.turned(Arrays.asList(at(3, 2.4, 7.0, 6.8)), 3, ALONG_Z);
        assertArrayEquals(new double[]{2.4, 8.6, 8.8, 1.0, 1.2, Double.NaN}, now.get(0).block, 1.0e-9);
    }

    @Test
    public void placesFarFromTheBlockAndOtherNotesStay() {
        RouteOrderLabel.Turn far = at(1, 0.4, 6.5, 6.2);
        RouteOrderLabel.Turn wall = new RouteOrderLabel.Turn(2, BLOCK, 1);
        List<RouteOrderLabel.Turn> now = RouteOrderAround.turned(Arrays.asList(far, wall), 1, ALONG_X);
        assertSame(far, now.get(0));
        assertSame(wall, now.get(1));
    }
}

package de.legoshi.parkourcalc.core.route.hop;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class HopRoomsTest {

    private static final double NEAR = 1.0e-5;
    private static final double[] WEST = {0.3, 0.7, 0.3, 0.7};
    private static final double[] EAST = {2.3, 2.7, 0.3, 0.7};
    private static final double[][] TWO_HOLES = {{-9.0, 9.0, -9.0, 0.3}, {-9.0, 9.0, 0.7, 9.0}, {-9.0, 0.3, -9.0, 9.0}, {0.7, 2.3, -9.0, 9.0}, {2.7, 9.0, -9.0, 9.0}};

    @Test
    public void aPlayerInAHoleStaysInIt() {
        List<double[]> rooms = HopRects.rooms(new double[]{0.4, 0.5, 0.4, 0.5}, new double[]{-3.0, 5.0, -3.0, 5.0}, TWO_HOLES);
        assertEquals(1, rooms.size());
        assertArrayEquals(WEST, rooms.get(0), NEAR);
    }

    @Test
    public void twoHolesAreTwoRooms() {
        List<double[]> rooms = HopRects.rooms(new double[]{0.4, 2.5, 0.4, 0.5}, new double[]{-3.0, 5.0, -3.0, 5.0}, TWO_HOLES);
        assertEquals(2, rooms.size());
        assertArrayEquals(WEST, rooms.get(0), NEAR);
        assertArrayEquals(EAST, rooms.get(1), NEAR);
    }

    @Test
    public void aWayAroundAWallIsOneRoom() {
        List<double[]> rooms = HopRects.rooms(new double[]{0.0, 0.0, 0.0, 0.0}, new double[]{1.0, 4.0, -1.0, 2.0}, new double[][]{{0.5, 0.9, -0.5, 9.0}});
        assertEquals(1, rooms.size());
        assertArrayEquals(new double[]{0.0, 4.0, -1.0, 2.0}, rooms.get(0), NEAR);
    }
}

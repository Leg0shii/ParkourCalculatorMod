package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RouteSight;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Before;
import org.junit.Test;

import java.util.function.Supplier;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteViewerTest {

    private int solved;
    private RouteViewer viewer;

    @Before
    public void aGoalTenBlocksAway() {
        FastWorld world = ArrayWorldAccess.floor(30);
        FastPlayer origin = new FastPlayer();
        viewer = new RouteViewer(new AABB(new Vec3dCore(10, 0, 0), new Vec3dCore(11, 0, 1)), origin, world);
    }

    private Supplier<double[][]> way(double x) {
        return () -> {
            solved++;
            return Double.isNaN(x) ? null : new double[][]{{0, 0, 0}, {x, 0, 0}};
        };
    }

    @Test
    public void onlyTheNearestTryIsSolvedAndOnlyWhenSomeoneLooks() {
        viewer.near(8.0, way(2.0));
        viewer.near(5.0, way(5.0));
        viewer.near(6.0, way(4.0));
        assertEquals(0, solved);
        assertEquals(4.99, viewer.least(), 1.0e-9);
        RouteSight sight = viewer.looks(null);
        assertEquals(1, solved);
        assertEquals(5.0, sight.closest, 1.0e-9);
        assertArrayEquals(new double[]{0, 0, 0, 5, 0, 0}, sight.way, 0.0);
        viewer.looks(null);
        assertEquals(1, solved);
    }

    @Test
    public void aTryThatDoesNotHoldGivesWayToTheOneBeforeIt() {
        viewer.near(8.0, way(2.0));
        viewer.near(5.0, way(Double.NaN));
        RouteSight sight = viewer.looks(null);
        assertEquals(8.0, sight.closest, 1.0e-9);
        assertEquals(7.99, viewer.least(), 1.0e-9);
    }

    @Test
    public void nobodyIsAskedForTriesOnceARouteIsFound() {
        viewer.near(5.0, way(5.0));
        viewer.ends();
        assertEquals(0.0, viewer.least(), 0.0);
        viewer.near(1.0, way(9.0));
        viewer.looks(null);
        assertEquals(0, solved);
    }

    @Test
    public void theWayOverTheBlocksIsShownAndStaysAfterItsSearch() {
        viewer.blocks(sight -> {
            sight.stage = RouteSight.Stage.BLOCKS;
            sight.reached = 2;
            sight.way = new double[]{0, 0, 0, 1, 0, 0, 7, 0, 0};
        });
        assertEquals(3.0, viewer.looks(null).closest, 1.0e-9);
        viewer.blocks(null);
        RouteSight sight = RouteWire.read(RouteWire.json(viewer.looks(null)), RouteSight.class);
        assertEquals(RouteSight.Stage.BLOCKS, sight.stage);
        assertEquals(2, sight.reached);
        assertEquals(9, sight.way.length);
        assertTrue(sight.pads.isEmpty());
    }
}

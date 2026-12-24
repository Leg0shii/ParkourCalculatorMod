package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteChainLateTest {

    private final List<RouteChain.Stop> stops = new ArrayList<RouteChain.Stop>();
    private final RouteChainMap.Node start = node(0, 100.0);
    private final RouteChainMap.Node first = node(1, 80.0);
    private final RouteChainMap.Node second = node(2, 50.0);
    private final RouteChainMap.Node door = node(3, 20.0);
    private final RouteChain.Stop root = stop(null, start, 0);

    private static RouteChainMap.Node node(int id, double left) {
        RouteChainMap.Node node = new RouteChainMap.Node(id, id, -1, 60.0, null, id, 0.0);
        node.part = id;
        node.left = left;
        return node;
    }

    private RouteChain.Stop stop(RouteChain.Stop before, RouteChainMap.Node node, int ticks) {
        RouteChain.Stop stop = new RouteChain.Stop(before, new FastPlayer(), new int[ticks], new float[ticks], node);
        stops.add(stop);
        return stop;
    }

    private RouteChainLate late() {
        RouteChain.Stop end = stop(stop(stop(root, first, 20), second, 40), door, 50);
        RouteChainLate late = new RouteChainLate();
        assertTrue(late.late(end, 100.0, stops));
        return late;
    }

    @Test
    public void aSoonerArrivalFollowsTheLateWay() {
        RouteChainLate late = late();
        RouteChainLate.Step step = late.sooner(stop(root, first, 15));
        assertNotNull(step);
        assertEquals(second, step.then.node);
        assertEquals(40, step.lasts);
        assertNull(late.sooner(stop(root, first, 15)));
        assertNull(late.sooner(stop(root, second, 61)));
    }

    @Test
    public void onlySearchesThatArriveSoonerSaveTicks() {
        RouteChainLate late = late();
        assertEquals(5.0, late.saves(stop(root, first, 15), second, 10, Integer.MAX_VALUE), 0.0);
        assertTrue(late.saves(stop(root, first, 25), second, 10, Integer.MAX_VALUE) < 0.0);
        assertTrue(late.saves(stop(root, first, 15), node(9, 10.0), 10, Integer.MAX_VALUE) < 0.0);
    }

    @Test
    public void aMendedArrivalKeepsTheWayBeforeIt() {
        late();
        RouteChain.Stop mended = stop(root, second, 55);
        RouteChainLate late = new RouteChainLate();
        assertTrue(late.late(stop(mended, door, 50), 100.0, stops));
        RouteChainLate.Step step = late.sooner(stop(root, first, 15));
        assertEquals(second, step.then.node);
        assertEquals(40, step.lasts);
    }

    @Test
    public void anArrivalInTimeEndsIt() {
        RouteChainLate late = late();
        assertTrue(late.on());
        late.intime(stop(root, door, 90));
        assertFalse(late.on());
    }
}

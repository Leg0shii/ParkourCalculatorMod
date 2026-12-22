package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class WaveRouteSlowTest {

    private static final int GUIDED_CAP = 4000;

    @Test
    public void fullCalmDropsSpaceHeldInTheAirAndKeepsTheLengthInEveryChoice() throws Exception {
        FastWorld world = WaveRouteTest.step();
        Checkpoint start = WaveRouteTest.start(world, 0f);
        ConstraintGoal goal = WaveRouteTest.onStep();
        List<InputRow> held = WaveRouteTest.withSpaceHeldInTheAir(WaveRouteTest.found());
        assertTrue(WaveRouteTest.reaches(world, start, goal, held));
        WaveRoute route = new WaveRoute(world, start, goal, null, null).threads(2);
        WaveRouteTest.assertCalmed(world, start, goal, held, route.calm(held));
        assertFalse(route.calmChoices.isEmpty());
        for (List<InputRow> choice : route.calmChoices) {
            WaveRouteTest.assertCalmed(world, start, goal, held, choice);
        }
    }

    @Test
    public void theGuidedSearchCutsTheWaitBeforeAWallThatOpensLater() throws Exception {
        FastWorld shut = WaveRouteTest.shut();
        FastWorld[] worlds = WaveRouteTest.openingLater(shut);
        Checkpoint start = WaveRouteTest.start(shut, 0f);
        ConstraintGoal goal = WaveRouteTest.onStep();
        List<InputRow> timed = WaveRouteTest.route(shut, start, goal).timeline(worlds)
                .run(WaveRoute.NO_BOUND, 2, WaveRouteTest.BUDGET);
        assertNotNull(timed);
        List<InputRow> slow = new ArrayList<InputRow>();
        for (int i = 0; i < 4; i++) {
            slow.add(new InputRow());
        }
        slow.addAll(timed);
        assertTrue(WaveRouteTest.reaches(worlds, start, goal, slow));
        WaveRoute route = new WaveRoute(shut, start, goal, null, null).timeline(worlds)
                .tune(c -> c.layerCap = GUIDED_CAP);
        List<InputRow> guided = route.guided(slow, 2, WaveRouteTest.BUDGET);
        assertNotNull(guided);
        assertTrue(route.guideNote, route.guidedExhausted);
        assertTrue(guided.size() < slow.size());
        assertTrue(guided.size() <= timed.size());
        assertTrue(WaveRouteTest.reaches(worlds, start, goal, guided));
    }
}

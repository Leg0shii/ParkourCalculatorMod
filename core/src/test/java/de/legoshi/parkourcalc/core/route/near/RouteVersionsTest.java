package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.route.model.RouteCourseFile;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameter;
import org.junit.runners.Parameterized.Parameters;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(Parameterized.class)
@Category(SlowSolverTests.class)
public class RouteVersionsTest {

    @Parameters(name = "{0} on {1}")
    public static Collection<Object[]> courses() {
        List<Object[]> out = new ArrayList<Object[]>();
        for (String name : RouteCourseFile.names()) {
            for (Map.Entry<String, Integer> e : RouteCourseFile.named(name).versions.entrySet()) {
                out.add(new Object[]{name, e.getKey(), e.getValue()});
            }
        }
        return out;
    }

    @Parameter
    public String name;

    @Parameter(1)
    public String version;

    @Parameter(2)
    public int best;

    @Test
    public void searchLandsOnTheRulesOfTheVersion() {
        RouteCourseFile course = RouteCourseFile.named(name).on(version);
        PlanSearch.Result plan = course.plan();
        assertTrue("no route, " + best + " ticks are stored: " + plan.note, plan.found);
        assertTrue(plan.ticks + " ticks, " + best + " are stored: " + plan.note, plan.ticks <= best);
        assertEquals("the route does not replay", plan.ticks, course.landsAt(plan.keys, plan.yaws));
    }
}

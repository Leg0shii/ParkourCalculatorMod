package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.route.model.RouteCourseFile;
import de.legoshi.parkourcalc.core.route.smooth.PlanCalm;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameter;
import org.junit.runners.Parameterized.Parameters;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(Parameterized.class)
@Category(SlowSolverTests.class)
public class RouteCoursesTest {

    @Parameters(name = "{0}")
    public static Collection<Object[]> courses() {
        List<Object[]> out = new ArrayList<Object[]>();
        for (String name : RouteCourseFile.names()) {
            out.add(new Object[]{name});
        }
        return out;
    }

    @Parameter
    public String name;

    @Test
    public void storedRouteStillLands() {
        RouteCourseFile course = RouteCourseFile.named(name);
        assertEquals(course.keys.length, course.landsAt(course.keys, course.yaws));
        assertArrayEquals(course.end, course.endOf(course.keys, course.yaws), 0.0);
    }

    @Test
    public void searchFindsTheStoredLength() {
        RouteCourseFile course = RouteCourseFile.named(name);
        int best = course.keys.length;
        PlanSearch.Result plan = course.plan();
        assertTrue("no route, " + best + " ticks are stored: " + plan.note, plan.found);
        assertTrue(plan.ticks + " ticks, " + best + " are stored: " + plan.note, plan.ticks <= best);
        assertEquals("the route does not replay", plan.ticks, course.landsAt(plan.keys, plan.yaws));
        assertEquals(plan.ticks, plan.keys.length);
        if (plan.ticks < best) {
            System.out.println("route-course " + name + " is shorter: " + plan.ticks + " ticks, " + best + " are stored");
        }
        PlanCalm.Result calm = course.calm(plan.keys, plan.yaws);
        assertTrue("calm fails: " + calm.note, calm.found || !course.calms);
        assertEquals(plan.ticks, calm.keys.length);
        assertEquals("the calm route does not land", plan.ticks, course.landsAt(calm.keys, calm.yaws));
    }

    @Test
    public void fileIsOneLineWithoutMark() {
        String text = RouteCourseFile.text(name);
        assertTrue(text.startsWith("{") && text.endsWith("}"));
        assertFalse(text.contains("\n") || text.contains("\r"));
    }
}

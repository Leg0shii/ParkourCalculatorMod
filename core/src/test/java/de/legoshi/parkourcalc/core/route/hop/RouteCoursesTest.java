package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.route.model.RouteCourseFile;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameter;
import org.junit.runners.Parameterized.Parameters;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

@RunWith(Parameterized.class)
@Category(SlowSolverTests.class)
public class RouteCoursesTest {

    private static final int LONGER = 6;
    private static final long MOST_NANOS = 20_000_000_000L;
    private static final List<String> OPEN = Arrays.asList("ladder-to-ladder", "neo-push", "pool-fall");

    @Parameters(name = "{0}")
    public static List<String> courses() {
        return RouteCourseFile.names();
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
    public void searchLands() {
        assumeFalse(OPEN.contains(name));
        lands(RouteCourseFile.named(name), RouteCourseFile.named(name).keys.length, 1);
    }

    @Test
    public void severalThreadsLandOnTheSameSearch() {
        assumeFalse(OPEN.contains(name));
        lands(RouteCourseFile.named(name), RouteCourseFile.named(name).keys.length, 3);
    }

    @Test
    public void searchLandsOnTheRulesOfEveryVersion() {
        assumeFalse(OPEN.contains(name));
        for (Map.Entry<String, Integer> e : RouteCourseFile.named(name).versions.entrySet()) {
            lands(RouteCourseFile.named(name).on(e.getKey()), e.getValue(), 1);
        }
    }

    private void lands(RouteCourseFile course, int stored, int hands) {
        long end = System.nanoTime() + MOST_NANOS;
        int[] best = {0};
        new RouteHops(() -> hands).search(course.task(() -> best[0], () -> best[0] > 0 && (hands == 1 || best[0] <= stored + LONGER) || System.nanoTime() > end).on(hands), (keys, yaws) -> {
            assertEquals("the route does not replay", keys.length, course.landsAt(keys, yaws));
            best[0] = keys.length;
            return true;
        });
        assertTrue("no route, " + stored + " ticks are stored", best[0] > 0);
        assertTrue(best[0] + " ticks, " + stored + " are stored", best[0] <= stored + LONGER);
    }
}

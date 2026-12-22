package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class WarmCourseTest {

    @Test
    public void everyCourseLandsAndIsCalmed() {
        for (WarmCourse.Kind kind : WarmCourse.Kind.values()) {
            WarmCourse course = new WarmCourse(kind, 0);
            assertTrue(kind.name(), course.run(1_000_000L, 50_000_000L, () -> false));
            assertTrue(course.describe(), course.describe().contains("calm "));
        }
    }
}

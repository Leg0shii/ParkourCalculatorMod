package de.legoshi.parkourcalc.core.route;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class RouteFramesTest {

    private static final long MILLI = 1_000_000L;

    private final RouteFrames frames = new RouteFrames();
    private long now = MILLI;

    private void frames(int count, long millis, boolean running) {
        for (int i = 0; i < count; i++) {
            now += millis * MILLI;
            frames.frame(now, running);
        }
    }

    @Test
    public void tellsTheFramesBeforeAndDuringASearchApart() {
        frames(300, 7L, false);
        frames(200, 20L, true);
        frames(1, 90L, true);
        assertTrue(frames.note(), frames.note().startsWith("frames before: median 7.1, 99% 7, worst 7 ms, during: median 20.1, 99% 20, worst 90 ms"));
    }

    @Test
    public void aSecondSearchStartsItsOwnCount() {
        frames(300, 7L, false);
        frames(200, 40L, true);
        frames(700, 8L, false);
        frames(200, 10L, true);
        assertTrue(frames.note(), frames.note().startsWith("frames before: median 8.1"));
        assertTrue(frames.note(), frames.note().contains("during: median 10.1, 99% 10, worst 10 ms"));
    }

    @Test
    public void aSearchWithoutFramesHasANoteToo() {
        assertTrue(frames.note().startsWith("frames before: none, during: none"));
    }

    @Test
    public void aClockThatStepsBackDoesNoHarm() {
        frames.frame(5_000_000_000L, true);
        frames.frame(4_000_000_000L, true);
        assertTrue(frames.note(), frames.note().contains("during: median"));
    }

    @Test
    public void namesTheCauseOfAFullCleaning() throws InterruptedException {
        frames(1, 7L, true);
        System.gc();
        String note = frames.note();
        for (int i = 0; i < 100 && !note.contains("System.gc()"); i++) {
            Thread.sleep(50L);
            note = frames.note();
        }
        assertTrue(note, note.contains("during: 1 x System.gc() "));
    }

    @Test
    public void tellsTheLongestPollOfThisSearchOnly() {
        frames(1, 7L, true);
        frames.polled(300L * MILLI);
        frames(1, 7L, false);
        frames(1, 7L, true);
        frames.polled(40L * MILLI);
        frames.polled(3L * MILLI);
        assertTrue(frames.note(), frames.note().contains("longest poll 40 ms"));
    }

    @Test
    public void namesLongFramesWithTheirTimeAndTheShareOfTheSearch() {
        frames(100, 7L, true);
        frames.polled(120L * MILLI);
        frames(1, 150L, true);
        frames(1, 7L, true);
        assertTrue(frames.note(), frames.note().contains("long frames: 150 ms at 0.7s (route 120, cleaning "));
        for (int i = 0; i < 10; i++) frames(1, 200L + i, true);
        assertTrue(frames.longFrames(), !frames.longFrames().contains("150 ms") && frames.longFrames().contains("209 ms"));
    }
}

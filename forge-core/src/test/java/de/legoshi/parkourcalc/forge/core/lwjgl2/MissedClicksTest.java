package de.legoshi.parkourcalc.forge.core.lwjgl2;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

public class MissedClicksTest {

    private final MissedClicks clicks = new MissedClicks();

    @Test
    public void aClickBetweenTwoFramesIsShownForOneFrame() {
        assertNull(clicks.frame(0, false));
        clicks.event(0, true, 40, 50);
        clicks.event(0, false, 41, 52);
        assertArrayEquals(new int[] {1, 40, 50}, clicks.frame(0, false));
        assertArrayEquals(new int[] {0, 41, 52}, clicks.frame(0, false));
        assertNull(clicks.frame(0, false));
    }

    @Test
    public void aClickTheFramesSawIsNotRepeated() {
        assertNull(clicks.frame(0, true));
        clicks.event(0, true, 40, 50);
        assertNull(clicks.frame(0, true));
        clicks.event(0, false, 40, 50);
        assertNull(clicks.frame(0, false));
        assertNull(clicks.frame(0, false));
    }

    @Test
    public void eventsThatComeAfterTheFramesAreNotRepeated() {
        assertNull(clicks.frame(0, true));
        assertNull(clicks.frame(0, false));
        assertNull(clicks.frame(0, false));
        clicks.event(0, true, 40, 50);
        clicks.event(0, false, 40, 50);
        assertNull(clicks.frame(0, false));
    }

    @Test
    public void pressesWithoutEventsDoNotHideALaterClick() {
        for (int i = 0; i < 3; i++) {
            assertNull(clicks.frame(0, true));
            assertNull(clicks.frame(0, false));
        }
        for (int i = 0; i < 12; i++) assertNull(clicks.frame(0, false));
        clicks.event(0, true, 7, 8);
        clicks.event(0, false, 7, 8);
        assertArrayEquals(new int[] {1, 7, 8}, clicks.frame(0, false));
    }

    @Test
    public void otherButtonsAreIgnored() {
        clicks.event(-1, false, 1, 1);
        clicks.event(7, true, 1, 1);
        for (int b = 0; b < MissedClicks.BUTTONS; b++) assertNull(clicks.frame(b, false));
    }
}

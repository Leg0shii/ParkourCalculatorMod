package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class ExactAskedTest {

    private static List<FastPlayer> route(int... places) {
        List<FastPlayer> out = new ArrayList<FastPlayer>();
        for (int place : places) {
            FastPlayer p = new FastPlayer();
            p.posX = place;
            out.add(p);
        }
        return out;
    }

    private static int[] steps(int from, int to) {
        int[] out = new int[to - from + 1];
        for (int i = 0; i < out.length; i++) out[i] = from + i;
        return out;
    }

    private static int[] without(int[] from, int at) {
        int[] out = new int[from.length - 1];
        for (int i = 0; i < out.length; i++) out[i] = from[i < at ? i : i + 1];
        return out;
    }

    @Test
    public void anAnswerMovesAlongWhenTheRouteGetsShorterBeforeIt() {
        ExactAsked asked = new ExactAsked();
        asked.follow(route(steps(0, 99)), 1);
        assertEquals(ExactAsked.NEW, asked.answer(48, 18));
        asked.answered(33, 48, 66, 80, 18, true, false);
        assertEquals(ExactAsked.DONE, asked.answer(48, 18));
        assertEquals(60, asked.next(48, 18));
        asked.follow(route(without(steps(0, 99), 10)), 1);
        assertEquals(ExactAsked.DONE, asked.answer(47, 18));
        assertEquals(ExactAsked.DONE, asked.answer(48, 18));
        assertEquals(59, asked.next(48, 18));
        assertEquals(ExactAsked.NEW, asked.answer(46, 18));
    }

    @Test
    public void anAnswerIsForgottenWhereTheRouteChanged() {
        ExactAsked asked = new ExactAsked();
        asked.follow(route(steps(0, 99)), 1);
        asked.answered(33, 48, 66, 80, 18, true, false);
        asked.follow(route(without(steps(0, 99), 70)), 1);
        assertEquals(ExactAsked.NEW, asked.answer(48, 18));
        asked.follow(route(steps(0, 99)), 1);
        assertEquals(ExactAsked.DONE, asked.answer(48, 18));
    }

    @Test
    public void anAnswerCountsForItsWidthOnly() {
        ExactAsked asked = new ExactAsked();
        asked.follow(route(steps(0, 99)), 1);
        asked.answered(33, 48, 66, 80, 18, true, false);
        assertEquals(ExactAsked.NEW, asked.answer(48, 30));
        asked.answered(33, 48, 78, 99, 30, false, false);
        assertEquals(ExactAsked.CUT, asked.answer(50, 30));
        asked.answered(33, 48, 78, 99, 30, false, true);
        assertEquals(ExactAsked.DONE, asked.answer(50, 30));
    }

    @Test
    public void aWorldThatChangesKeepsAnswersOnlyAtTheSameTick() {
        ExactAsked asked = new ExactAsked();
        asked.follow(route(steps(0, 99)), 60);
        asked.answered(33, 48, 66, 80, 18, true, false);
        asked.follow(route(without(steps(0, 99), 10)), 60);
        assertEquals(ExactAsked.NEW, asked.answer(47, 18));
    }
}

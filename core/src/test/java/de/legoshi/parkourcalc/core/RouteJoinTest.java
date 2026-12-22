package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

public class RouteJoinTest {

    private final List<InputRow> rows = rows(5);
    private final RouteJoin join = new RouteJoin();

    private static List<InputRow> rows(int count) {
        List<InputRow> rows = new ArrayList<InputRow>();
        for (int i = 0; i < count; i++) rows.add(new InputRow());
        return rows;
    }

    private void route(int at, int ticks) {
        rows.addAll(at, rows(ticks));
        join.found(rows, at, ticks);
    }

    @Test
    public void oneRouteAloneHasNothingToJoin() {
        route(4, 20);
        assertNull(join.both(rows));
    }

    @Test
    public void joinsARouteThatStartsWhereTheOneBeforeEnded() {
        route(4, 20);
        route(24, 30);
        assertArrayEquals(new int[]{4, 53}, join.both(rows));
    }

    @Test
    public void joinsWhenTheSecondRouteReplacesTheEndOfTheFirst() {
        route(4, 20);
        for (int i = 23; i >= 20; i--) rows.remove(i);
        route(20, 30);
        assertArrayEquals(new int[]{4, 49}, join.both(rows));
    }

    @Test
    public void followsRowsThatMoved() {
        route(4, 20);
        route(24, 30);
        rows.add(0, new InputRow());
        assertArrayEquals(new int[]{5, 54}, join.both(rows));
    }

    @Test
    public void handBuiltRowsBetweenTwoRoutesKeepThemApart() {
        route(4, 20);
        rows.add(24, new InputRow());
        route(25, 30);
        assertNull(join.both(rows));
    }

    @Test
    public void refusesMoreTicksThanThePlanSearchLooksAt() {
        route(4, 60);
        route(64, 60);
        assertNull(join.both(rows));
    }

    @Test
    public void forgetsWhenTheRowsAreGone() {
        route(4, 20);
        route(24, 30);
        rows.remove(4);
        assertNull(join.both(rows));
    }
}

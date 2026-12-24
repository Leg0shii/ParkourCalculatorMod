package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteJointTest {

    private static InputRow row(InputRow.Key key, Float turn) {
        InputRow row = new InputRow();
        row.setKeyActive(key, true);
        row.setYaw(turn);
        return row;
    }

    private static List<InputRow> course() {
        List<InputRow> all = new ArrayList<InputRow>();
        for (int i = 0; i < 4; i++) all.add(row(InputRow.Key.S, 1f));
        for (int i = 0; i < 6; i++) all.add(row(InputRow.Key.W, 2f + i));
        all.add(new InputRow());
        return all;
    }

    private static RouteJoint.Written route(List<InputRow> all) {
        return new RouteJoint.Written(all.subList(4, 10));
    }

    @Test
    public void onlyTheRowsRouteWroteMayChange() {
        List<InputRow> all = course();
        assertEquals(6, RouteJoint.lead(route(all), all, 10));
        assertEquals(0, RouteJoint.lead(null, all, 10));
        assertEquals(0, RouteJoint.lead(route(all), all, 9));
    }

    @Test
    public void aRowChangedByHandStaysWithEverythingBeforeIt() {
        List<InputRow> all = course();
        RouteJoint.Written written = route(all);
        all.get(6).setYaw(40f);
        assertEquals(3, RouteJoint.lead(written, all, 10));
        all.get(9).setKeyActive(InputRow.Key.SNEAK, true);
        assertEquals(0, RouteJoint.lead(written, all, 10));
    }

    @Test
    public void rowsReadBackFromASaveStillCountAsRoute() {
        List<InputRow> all = course();
        RouteJoint.Written written = route(all);
        for (int i = 0; i < all.size(); i++) all.set(i, all.get(i).copy());
        assertEquals(6, RouteJoint.lead(written, all, 10));
    }

    @Test
    public void theRouteBeforeIsStillKnownAfterTheNextOneIsUndone() {
        List<InputRow> all = course();
        RouteJoint.Memory memory = new RouteJoint.Memory();
        memory.add(all.subList(4, 10));
        memory.add(Arrays.asList(row(InputRow.Key.W, 3f), row(InputRow.Key.S, 7f)));
        assertEquals(6, memory.lead(all, 10));
        memory.clear();
        assertEquals(0, memory.lead(all, 10));
    }

    @Test
    public void aClickAndTheTicksBeforeItStay() {
        List<InputRow> all = course();
        all.get(7).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
        assertEquals(2, RouteJoint.lead(route(all), all, 10));
        all.get(7).setKeyActive(InputRow.Key.RIGHT_CLICK, false);
        all.get(8).setPitch(10f);
        assertEquals(1, RouteJoint.lead(route(all), all, 10));
    }

    @Test
    public void onlyAHardTurnAtTheStartIsRough() {
        assertTrue(RouteJoint.rough(Arrays.asList(row(InputRow.Key.W, null), row(InputRow.Key.W, -46f))));
        assertFalse(RouteJoint.rough(Arrays.asList(row(InputRow.Key.W, 12f), row(InputRow.Key.W, -20f))));
        assertFalse(RouteJoint.rough(Arrays.asList(row(InputRow.Key.W, null), row(InputRow.Key.W, null), row(InputRow.Key.W, null),
                row(InputRow.Key.W, 80f))));
    }

    @Test
    public void aTinyGainLeavesTheRowsAlone() {
        assertFalse(RouteJoint.worthIt(new double[]{0, 0, 51, 13.80}, new double[]{0, 0, 51, 13.79}));
        assertTrue(RouteJoint.worthIt(new double[]{0, 0, 89, 13.0}, new double[]{0, 0, 12, 0.6}));
    }
}

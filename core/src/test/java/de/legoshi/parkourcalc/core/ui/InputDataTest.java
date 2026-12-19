package de.legoshi.parkourcalc.core.ui;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class InputDataTest {

    @Test
    public void removeRowsKeepsSurvivingRowsAttached() {
        InputData data = new InputData();
        data.addRows(0, 5);
        InputRow removed = data.get(1);
        InputRow shifted = data.get(3);

        data.removeRows(Arrays.asList(1, 2));
        assertEquals(3, data.size());

        long hashBefore = data.rowSignatureHash();
        long modBefore = data.getModCount();
        shifted.setYaw(12.5f);
        assertTrue(data.getModCount() > modBefore);
        assertNotEquals(hashBefore, data.rowSignatureHash());

        assertFalse(data.anyRowHasEffects(0));
        shifted.setEffectLevel(MovementEffect.SPEED, 1);
        assertTrue(data.anyRowHasEffects(0));

        long modAfter = data.getModCount();
        removed.setYaw(45f);
        assertEquals(modAfter, data.getModCount());
    }

    @Test
    public void listBulkMutationsKeepOwnershipConsistent() {
        InputData data = new InputData();
        data.addRows(0, 4);
        InputRow keep = data.get(3);
        InputRow drop = data.get(0);

        assertTrue(data.getRows().removeAll(Collections.singletonList(drop)));
        long modBefore = data.getModCount();
        keep.setKeyActive(InputRow.Key.W, true);
        assertTrue(data.getModCount() > modBefore);

        long modDrop = data.getModCount();
        drop.setKeyActive(InputRow.Key.S, true);
        assertEquals(modDrop, data.getModCount());

        InputRow replacement = new InputRow();
        data.getRows().replaceAll(r -> r == keep ? replacement : r);
        long modRep = data.getModCount();
        replacement.setYaw(90f);
        assertTrue(data.getModCount() > modRep);
        long modOld = data.getModCount();
        keep.setYaw(10f);
        assertEquals(modOld, data.getModCount());
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanSparesTest {

    private static PlanCells full(PlanSpares spares, int rows, int words) {
        PlanCells out = spares.cells(0, rows - 1, 0, words - 1);
        Arrays.fill(out.bits, -1L);
        return out;
    }

    private static PlanCells marked(PlanCells cells) {
        for (int i = 0; i < cells.size(); i++) {
            cells.bits[i] = 0x9E3779B97F4A7C15L * (i + 1);
        }
        return cells;
    }

    @Test
    public void everySizeFitsItsRoomAndTheRoomComesBackToTheSameShelf() {
        for (int size = 1; size < 5000; size++) {
            int room = PlanSpares.roomy(size);
            assertTrue(size + " in " + room, room >= size && room <= size + size / 8 + 1);
            assertEquals(room, PlanSpares.roomy(room));
        }
    }

    @Test
    public void aSmallerTableInAUsedOneSeesNothingOfItsOldContent() {
        for (int rows = 1; rows < 700; rows += 7) {
            for (int words = 1; words <= 4; words++) {
                PlanSpares spares = PlanSpares.take();
                int larger = Math.max(rows, PlanSpares.roomy(rows * words) / words);
                spares.back(full(spares, larger, words));
                PlanCells empty = spares.empty(0, rows - 1, 0, words - 1);
                assertEquals(0, empty.count());
                PlanCells exact = marked(new PlanCells(0, rows - 1, 0, words - 1));
                spares.back(full(spares, larger, words));
                PlanCells used = marked(spares.cells(0, rows - 1, 0, words - 1));
                assertEquals(rows * words, used.size());
                assertEquals(exact.count(), used.count());
                assertEquals(exact.hash(), used.hash());
                assertTrue(exact.same(used) && used.same(exact));
                assertTrue(used.copy().same(exact) && spares.copy(used).same(exact));
                used.bits[used.size() - 1] ^= 1L;
                assertFalse(exact.same(used));
            }
        }
    }
}

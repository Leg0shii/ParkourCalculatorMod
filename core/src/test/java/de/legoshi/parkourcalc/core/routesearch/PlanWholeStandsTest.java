package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class PlanWholeStandsTest {

    private final List<double[]> corner = Arrays.asList(new double[]{0.0, 1.0, 0.0, 3.0}, new double[]{0.0, 3.0, 2.0, 3.0});

    @Test
    public void theHullCoversEveryRectAndTheGapIsMeasured() {
        PlanWholeStands.Union union = new PlanWholeStands().of(4, corner);
        assertArrayEquals(new double[]{0.0, 3.0, 0.0, 3.0}, union.hull.get(0), 0.0);
        assertEquals(1.0, union.outside(2.0, 1.0, 0.0), 1.0e-12);
        assertTrue(union.outside(0.5, 1.0, 0.0) < 0.0);
        PlanWholeSides.Choice[] children = union.children(4);
        assertEquals(2, children.length);
        assertEquals(PlanWholeSides.STAND, children[0].side);
    }

    @Test
    public void theReachCutsTheRectsItMisses() {
        PlanWholeStands stands = new PlanWholeStands();
        stands.of(4, corner);
        stands.keep();
        double[] span = {1.5, 4.0, 0.0, 5.0};
        assertTrue(stands.within(4, span));
        assertArrayEquals(new double[]{0.0, 3.0, 2.0, 3.0}, span, 0.0);
        assertFalse(stands.within(4, new double[]{1.5, 4.0, 0.0, 1.5}));
        assertTrue(stands.within(5, new double[]{1.5, 4.0, 0.0, 1.5}));
    }

    @Test
    public void aStepOffTheEdgeIsOfferedAfterTheBlocks() {
        PlanWholeStands stands = new PlanWholeStands();
        PlanWholeStands.Union union = stands.of(4, corner, true);
        stands.keep();
        double[] span = {1.5, 4.0, 0.0, 1.5};
        assertTrue(stands.within(4, span));
        assertArrayEquals(new double[]{1.5, 4.0, 0.0, 1.5}, span, 0.0);
        PlanWholeSides.Choice[] children = union.children(4);
        assertEquals(3, children.length);
        assertSame(PlanWholeStands.ANYWHERE, children[2].rect);
    }

    @Test
    public void twoTicksInARowNeverStepOffTheEdge() {
        PlanWholeSides sides = new PlanWholeSides();
        sides.open = true;
        FastPlayer player = new FastPlayer();
        assertSame(PlanWholeStands.ANYWHERE, sides.stands(4, player, corner, 0.0, true).get(0));
        sides.made.add(new PlanWholeSides.Choice(3, PlanWholeStands.ANYWHERE, PlanWholeSides.STAND));
        assertArrayEquals(new double[]{0.0, 3.0, 0.0, 3.0}, sides.stands(4, player, corner, 0.0, true).get(0), 0.0);
    }

    @Test
    public void aRowOfBlocksIsOneRect() {
        PlanWholeStands stands = new PlanWholeStands();
        List<double[]> row = Arrays.asList(new double[]{0.0, 1.6, 0.0, 1.6}, new double[]{0.0, 1.6, 2.0, 3.6}, new double[]{0.0, 1.6, 1.0, 2.6});
        List<double[]> joined = stands.joined(4, row);
        assertEquals(1, joined.size());
        assertArrayEquals(new double[]{0.0, 1.6, 0.0, 3.6}, joined.get(0), 0.0);
        assertSame(corner, stands.joined(5, corner));
        List<double[]> touching = Arrays.asList(new double[]{0.0, 1.0, 0.0, 1.0}, new double[]{0.0, 1.0, 1.0, 2.0});
        assertSame(touching, stands.joined(6, touching));
    }

    @Test
    public void aChosenRowKeepsWhatTheWallsLeave() {
        PlanWholeSides sides = new PlanWholeSides();
        FastPlayer player = new FastPlayer();
        sides.made.add(new PlanWholeSides.Choice(4, new double[]{0.0, 1.6, 0.0, 9.0}, PlanWholeSides.STAND));
        double[] north = {0.0, 1.6, 0.0, 2.0};
        double[] south = {0.0, 1.6, 5.0, 9.0};
        List<double[]> left = sides.stands(4, player, Arrays.asList(north, south, new double[]{3.0, 4.6, 0.0, 9.0}), 0.0, false);
        assertEquals(Arrays.asList(north, south), left);
    }

    @Test
    public void aSquareOfOverlappingTilesBecomesOneTile() {
        List<double[]> joined = PlanWholeStands.joined(Arrays.asList(tile(1, 1), tile(0, 0), tile(1, 0), tile(0, 1)));
        assertEquals(1, joined.size());
        assertArrayEquals(new double[]{-0.3, 2.3, -0.3, 2.3}, joined.get(0), 0.0);
    }

    @Test
    public void tilesThatOnlyMeetAtACornerStayApart() {
        List<double[]> tiles = Arrays.asList(tile(0, 0), tile(1, 1));
        assertSame(tiles, PlanWholeStands.joined(tiles));
    }

    @Test
    public void joiningStartsOverWithoutAskingSettledPairsAgain() {
        Random random = new Random(5);
        for (int round = 0; round < 3000; round++) {
            List<double[]> tiles = new ArrayList<double[]>();
            for (int i = 0; i < 2 + round % 17; i++) {
                double[] tile = tile(random.nextInt(4), random.nextInt(4));
                tile[1] += random.nextInt(5) == 0 ? 0.5 : 0.0;
                tiles.add(tile);
            }
            List<double[]> expected = startingOver(tiles);
            List<double[]> joined = PlanWholeStands.joined(tiles);
            assertEquals(expected.size(), joined.size());
            for (int i = 0; i < expected.size(); i++) {
                assertArrayEquals(expected.get(i), joined.get(i), 0.0);
            }
        }
    }

    private static List<double[]> startingOver(List<double[]> tiles) {
        List<double[]> out = new ArrayList<double[]>(tiles);
        for (int i = 0; i < out.size(); i++) {
            for (int k = 0; k < out.size(); k++) {
                double[] both = k == i ? null : PlanWholeStands.joined(out.get(i), out.get(k));
                if (both != null) {
                    out.set(i, both);
                    out.remove(k);
                    i = -1;
                    break;
                }
            }
        }
        return out;
    }

    private static double[] tile(int x, int z) {
        return new double[]{x - 0.3, x + 1.3, z - 0.3, z + 1.3};
    }
}

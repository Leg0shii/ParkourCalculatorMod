package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.routesearch.BlockGrid.Kind;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DistanceFieldTest {

    private static final Vec3dCore START = new Vec3dCore(0.5, 0.0, 0.5);

    @Test
    public void walkingToTheLadderIsDownhillFromUnderTheGoal() {
        Grid g = floor().box(Kind.SOLID, 4, 0, -6, 4, 1, 6).box(Kind.CLIMB, 3, 0, 4, 3, 1, 4);
        DistanceField f = build(g, goalOnTop(4, 2, 0));
        double underGoal = f.cellDistance(3, 0, 0, DistanceField.GROUNDED);
        double ladder = f.cellDistance(3, 0, 4, DistanceField.GROUNDED);
        assertTrue(ladder < underGoal);
        assertTrue(f.cellDistance(3, 0, 2, DistanceField.GROUNDED) < underGoal);
        assertFalse(Double.isInfinite(underGoal));
    }

    @Test
    public void aWallTooHighToJumpWithoutALadderIsUnreachable() {
        Grid g = floor().box(Kind.SOLID, 4, 0, -6, 4, 1, 6);
        DistanceField f = build(g, goalOnTop(4, 2, 0));
        assertTrue(Double.isInfinite(f.cellDistance(3, 0, 0, DistanceField.GROUNDED)));
    }

    @Test
    public void aOneBlockStepIsJumpedDirectly() {
        Grid g = floor().box(Kind.SOLID, 4, 0, -6, 4, 0, 6);
        DistanceField f = build(g, goalOnTop(4, 1, 0));
        double d = f.cellDistance(3, 0, 0, DistanceField.GROUNDED);
        assertTrue(d < 10.0);
    }

    @Test
    public void aSlabStairWalksUpTwoBlocksThatAFullWallBlocks() {
        Grid g = floor().box(Kind.STEP, 2, 0, -6, 2, 0, 6).box(Kind.SOLID, 3, 0, -6, 3, 0, 6)
                .box(Kind.STEP, 3, 1, -6, 3, 1, 6).box(Kind.SOLID, 4, 0, -6, 4, 1, 6);
        DistanceField f = build(g, goalOnTop(4, 2, 0));
        assertFalse(Double.isInfinite(f.cellDistance(1, 0, 0, DistanceField.GROUNDED)));
        Grid wall = floor().box(Kind.SOLID, 3, 0, -6, 4, 1, 6);
        assertTrue(Double.isInfinite(build(wall, goalOnTop(4, 2, 0)).cellDistance(1, 0, 0, DistanceField.GROUNDED)));
    }

    @Test
    public void aGlassPaneIsStoodOnButDoesNotFillItsCell() {
        Grid g = floor().box(Kind.THIN, 4, 0, -6, 4, 1, 6);
        DistanceField f = build(g, goalOnTop(4, 2, 0));
        assertFalse(Double.isInfinite(f.cellDistance(1, 0, 0, DistanceField.GROUNDED)));
    }

    @Test
    public void theTopOfALadderAndTheEdgeBesideItAreStoodOn() {
        Grid g = floor().box(Kind.SOLID, 4, 0, 1, 4, 2, 1).box(Kind.CLIMB, 5, 0, 1, 5, 1, 1)
                .box(Kind.THIN, 4, 2, 0, 4, 2, 0);
        DistanceField f = build(g, goalOnTop(4, 3, 0));
        assertFalse(Double.isInfinite(f.cellDistance(6, 0, 1, DistanceField.GROUNDED)));
        Grid noLadder = floor().box(Kind.SOLID, 4, 0, 1, 4, 2, 1).box(Kind.THIN, 4, 2, 0, 4, 2, 0);
        DistanceField without = build(noLadder, goalOnTop(4, 3, 0));
        assertTrue(Double.isInfinite(without.cellDistance(6, 0, 1, DistanceField.GROUNDED)));
    }

    @Test
    public void aLadderWithMoreLadderAboveHasNoTopToStandBeside() {
        Grid g = floor().box(Kind.CLIMB, 4, 0, 0, 4, 1, 0);
        DistanceField f = build(g, goalOnTop(4, 2, 0));
        assertTrue(Double.isInfinite(f.cellDistance(4, 1, 1, DistanceField.GROUNDED)));
        assertFalse(Double.isInfinite(f.cellDistance(4, 2, 1, DistanceField.GROUNDED)));
    }

    @Test
    public void fallingFurtherCarriesFurtherSideways() {
        Grid high = new Grid().box(Kind.SOLID, -4, 3, -2, 0, 3, 2).box(Kind.SOLID, 7, 0, -2, 9, 0, 2);
        DistanceField f = build(high, goalOnTop(8, 1, 0));
        assertFalse(Double.isInfinite(f.cellDistance(0, 4, 0, DistanceField.GROUNDED)));
        Grid flat = new Grid().box(Kind.SOLID, -4, 0, -2, 0, 0, 2).box(Kind.SOLID, 7, 0, -2, 9, 0, 2);
        DistanceField g = build(flat, goalOnTop(8, 1, 0));
        assertTrue(Double.isInfinite(g.cellDistance(0, 1, 0, DistanceField.GROUNDED)));
    }

    @Test
    public void theClimbWallIsTheLadderBoxSideOrTheSolidNeighbourOfAVine() {
        AABB ladderBox = new AABB(new Vec3dCore(4, 0, 0.875), new Vec3dCore(5, 1, 1));
        Grid g = floor().box(Kind.CLIMB, 4, 0, 0, 4, 0, 0).withBoxes(4, 0, 0, ladderBox)
                .box(Kind.CLIMB, 2, 0, 3, 2, 0, 3).box(Kind.SOLID, 1, 0, 3, 1, 1, 3);
        DistanceField f = build(g, goalOnTop(6, 1, 0));
        int[] ladder = f.climbWall(new Vec3dCore(4.5, 0.2, 0.4));
        assertEquals(0, ladder[0]);
        assertEquals(1, ladder[1]);
        int[] vine = f.climbWall(new Vec3dCore(2.5, 0.2, 3.5));
        assertEquals(-1, vine[0]);
        assertEquals(0, vine[1]);
        assertEquals(null, f.climbWall(new Vec3dCore(6.5, 1.0, 0.5)));
    }

    @Test
    public void climbTargetsListOneFaceAreaPerLadderColumnInReach() {
        Grid g = floor().box(Kind.CLIMB, 4, 0, 0, 4, 1, 0)
                .withBoxes(4, 0, 0, new AABB(new Vec3dCore(4, 0, 0.875), new Vec3dCore(5, 1, 1)))
                .withBoxes(4, 1, 0, new AABB(new Vec3dCore(4, 1, 0.875), new Vec3dCore(5, 2, 1)));
        DistanceField f = build(g, goalOnTop(6, 1, 0));
        java.util.List<double[]> near = f.climbTargets(new Vec3dCore(2.5, 0.0, 0.5), 3.0);
        assertEquals(1, near.size());
        assertEquals(4.0, near.get(0)[0], 1e-9);
        assertEquals(5.0, near.get(0)[1], 1e-9);
        assertEquals(0.575, near.get(0)[3], 1e-9);
        assertTrue(f.climbTargets(new Vec3dCore(-2.5, 0.0, 0.5), 3.0).isEmpty());
    }

    @Test
    public void shapesAreClassifiedByHeightAndArea() {
        assertEquals(Kind.STEP, BlockGrid.classify(java.util.Collections.singletonList(
                new AABB(new Vec3dCore(0, 0, 0), new Vec3dCore(1, 0.5, 1))), 0, 0, 0));
        assertEquals(Kind.SOLID, BlockGrid.classify(java.util.Collections.singletonList(
                new AABB(new Vec3dCore(0, 0, 0), new Vec3dCore(1, 1, 1))), 0, 0, 0));
        assertEquals(Kind.THIN, BlockGrid.classify(java.util.Collections.singletonList(
                new AABB(new Vec3dCore(0.4375, 0, 0.5), new Vec3dCore(0.5625, 1, 1))), 0, 0, 0));
        assertEquals(Kind.STEP, BlockGrid.classify(java.util.Collections.singletonList(
                new AABB(new Vec3dCore(0, 0, 0), new Vec3dCore(1, 0.1875, 1))), 0, 0, 0));
        assertEquals(Kind.OPEN, BlockGrid.classify(java.util.Collections.<AABB>emptyList(), 0, 0, 0));
    }

    @Test
    public void swimmingUpAndSteppingOutOfWaterReachesTheBank() {
        Grid g = new Grid().box(Kind.SOLID, -8, -5, -8, 12, -5, 8)
                .box(Kind.WATER, 0, -4, -2, 3, -1, 2)
                .box(Kind.SOLID, 4, -4, -8, 12, -1, 8)
                .box(Kind.SOLID, -8, -4, -8, -1, -1, 8)
                .box(Kind.SOLID, 0, -4, -8, 3, -1, -3)
                .box(Kind.SOLID, 0, -4, 3, 3, -1, 8);
        DistanceField f = build(g, goalOnTop(5, 0, 0));
        double bottom = f.cellDistance(2, -4, 0, DistanceField.GROUNDED);
        double top = f.cellDistance(2, -1, 0, DistanceField.GROUNDED);
        assertFalse(Double.isInfinite(bottom));
        assertTrue(top < bottom);
    }

    @Test
    public void aSwimmerSunkBelowAFloatingWaterBlockIsStillInIt() {
        Grid g = new Grid().box(Kind.WATER, 0, 5, 0, 0, 5, 0).box(Kind.SOLID, 2, 4, 0, 2, 4, 0);
        DistanceField f = build(g, goalOnTop(2, 5, 0));
        assertFalse(Double.isInfinite(f.cellDistance(0, 4, 0, DistanceField.GROUNDED)));
        assertFalse(Double.isInfinite(f.cellDistance(0, 3, 0, DistanceField.GROUNDED)));
        assertTrue(Double.isInfinite(f.cellDistance(0, 2, 0, DistanceField.GROUNDED)));
    }

    @Test
    public void waterAtHeadHeightCountsAsSwimming() {
        Grid g = floor().box(Kind.SOLID, 1, 0, -6, 1, 1, 6).box(Kind.WATER, 0, 1, 0, 0, 1, 0);
        DistanceField f = build(g, goalOnTop(1, 2, 0));
        assertFalse(Double.isInfinite(f.cellDistance(0, 0, 0, DistanceField.GROUNDED)));
        assertTrue(f.cellDistance(0, 0, 0, DistanceField.GROUNDED) < f.cellDistance(0, 0, 3, DistanceField.GROUNDED));
    }

    @Test
    public void aLadderCellIsEnteredTouchingItsBox() {
        AABB ladder = new AABB(new Vec3dCore(4, 48, 8442.875), new Vec3dCore(5, 49, 8443));
        double[] free = DistanceField.freeArea(4, 8442, java.util.Collections.singletonList(ladder));
        assertEquals(4.0, free[0], 1e-9);
        assertEquals(5.0, free[1], 1e-9);
        assertEquals(8442.475, free[2], 1e-9);
        assertEquals(8442.575, free[3], 1e-9);
        assertEquals(8442.9375, free[5], 1e-9);
    }

    @Test
    public void aLadderCountsOnlyWithTheCenterInsideIt() {
        Grid g = floor().box(Kind.SOLID, 4, 0, -6, 4, 1, 6).box(Kind.CLIMB, 3, 0, 4, 3, 1, 4);
        DistanceField f = build(g, goalOnTop(4, 2, 0));
        RouteProbe beside = new RouteProbe(new Vec3dCore(2.8, 0.6, 4.5), Vec3dCore.ZERO, false, false, false, false,
                null, 0f);
        RouteProbe inside = new RouteProbe(new Vec3dCore(3.2, 0.6, 4.5), Vec3dCore.ZERO, false, false, false, false,
                null, 0f);
        assertTrue(f.distance(inside) < f.distance(beside));
    }

    @Test
    public void theWaterIsLeftOnTheSideFacingTheLadder() {
        Grid g = new Grid().box(Kind.SOLID, -8, -8, -8, 12, -8, 8)
                .box(Kind.WATER, 0, 0, 1, 0, 0, 1)
                .box(Kind.SOLID, 1, 0, 1, 1, 0, 1)
                .box(Kind.SOLID, 1, 1, 1, 1, 1, 1)
                .box(Kind.CLIMB, 1, 1, 0, 1, 1, 0);
        DistanceField f = build(g, goalOnTop(1, 2, 1));
        double edge = f.cellDistance(0, 0, 0, DistanceField.GROUNDED);
        double pool = f.cellDistance(0, 0, 1, DistanceField.GROUNDED);
        assertFalse(Double.isInfinite(edge));
        assertTrue(edge < pool);
    }

    @Test
    public void theWaypointPointsAlongTheWallToTheLadder() {
        Grid g = floor().box(Kind.SOLID, 4, 0, -6, 4, 1, 6).box(Kind.CLIMB, 3, 0, 4, 3, 1, 4);
        DistanceField f = build(g, goalOnTop(4, 2, 0));
        RouteProbe p = new RouteProbe(new Vec3dCore(3.5, 0.0, 0.5), Vec3dCore.ZERO, true, false, false, false,
                null, 0f);
        double[] w = f.waypoint(p);
        assertTrue(w[1] > 1.0);
        assertTrue(w[0] < 4.0);
    }

    @Test
    public void aShortGapIsJumpedButALongOneIsNot() {
        Grid g = new Grid().box(Kind.SOLID, -8, -1, -8, 1, -1, 8).box(Kind.SOLID, 5, -1, -8, 12, -1, 8);
        DistanceField near = build(g, goalOnTop(6, 0, 0));
        assertFalse(Double.isInfinite(near.cellDistance(0, 0, 0, DistanceField.GROUNDED)));
        Grid far = new Grid().box(Kind.SOLID, -8, -1, -8, 1, -1, 8).box(Kind.SOLID, 8, -1, -8, 12, -1, 8);
        DistanceField wide = build(far, goalOnTop(9, 0, 0));
        assertTrue(Double.isInfinite(wide.cellDistance(0, 0, 0, DistanceField.GROUNDED)));
    }

    @Test
    public void aProbeInsideTheGoalCellCostsNothing() {
        Grid g = floor();
        DistanceField f = build(g, goalOnTop(2, 0, 0));
        RouteProbe p = new RouteProbe(new Vec3dCore(2.5, 0.0, 0.5), Vec3dCore.ZERO, true, false, false, false,
                null, 0f);
        assertEquals(0.0, f.distance(p), 0.0);
        RouteProbe near = new RouteProbe(new Vec3dCore(1.2, 0.0, 0.5), Vec3dCore.ZERO, true, false, false, false,
                null, 0f);
        RouteProbe nearer = new RouteProbe(new Vec3dCore(1.6, 0.0, 0.5), Vec3dCore.ZERO, true, false, false,
                false, null, 0f);
        assertTrue(f.distance(nearer) < f.distance(near));
    }

    @Test
    public void aClimbColumnUnderTheGoalIsAStageWhenThePathSkipsIt() {
        Grid g = floor().box(Kind.CLIMB, 3, 0, 0, 3, 0, 0);
        DistanceField f = build(g, goalOnTop(3, 1, 0));
        RouteProbe p = new RouteProbe(new Vec3dCore(0.5, 0.0, 0.5), Vec3dCore.ZERO, true, false, false, false,
                null, 0f);
        java.util.List<int[]> stages = f.anchors(p);
        if (stages.isEmpty()) {
            stages = f.anchorsBeside(p);
        }
        assertEquals(1, stages.size());
        org.junit.Assert.assertArrayEquals(new int[]{DistanceField.ANCHOR_LADDER, 3, 0, 0, 1}, stages.get(0));
    }

    @Test
    public void aClimbColumnThatTouchesTheStartIsNoStage() {
        Grid g = floor().box(Kind.CLIMB, 1, 0, 0, 1, 0, 0);
        DistanceField f = build(g, goalOnTop(6, 0, 0));
        RouteProbe p = new RouteProbe(new Vec3dCore(0.5, 0.0, 0.5), Vec3dCore.ZERO, true, false, false, false,
                null, 0f);
        for (int[] stage : f.anchorsBeside(p)) {
            assertFalse(stage[1] == 1 && stage[2] == 0);
        }
    }

    private static DistanceField build(Grid g, AABB goal) {
        return DistanceField.build(g, START, goal, 8, 8, new DistanceField.Costs());
    }

    private static AABB goalOnTop(int x, int feetY, int z) {
        return new AABB(new Vec3dCore(x, feetY, z), new Vec3dCore(x + 1, feetY, z + 1));
    }

    private static Grid floor() {
        return new Grid().box(Kind.SOLID, -8, -1, -8, 12, -1, 8);
    }

    private static final class Grid implements BlockGrid {
        private final Map<Long, Kind> cells = new HashMap<Long, Kind>();
        private final Map<Long, java.util.List<AABB>> shapes = new HashMap<Long, java.util.List<AABB>>();

        Grid withBoxes(int x, int y, int z, AABB box) {
            shapes.put(key(x, y, z), java.util.Collections.singletonList(box));
            return this;
        }

        @Override
        public java.util.List<AABB> boxes(int x, int y, int z) {
            java.util.List<AABB> b = shapes.get(key(x, y, z));
            return b == null ? java.util.Collections.<AABB>emptyList() : b;
        }

        Grid box(Kind kind, int x0, int y0, int z0, int x1, int y1, int z1) {
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        cells.put(key(x, y, z), kind);
                    }
                }
            }
            return this;
        }

        @Override
        public Kind kind(int x, int y, int z) {
            Kind k = cells.get(key(x, y, z));
            return k == null ? Kind.OPEN : k;
        }

        private static long key(int x, int y, int z) {
            return ((long) (x & 0xFFFFF) << 40) | ((long) (y & 0xFFFFF) << 20) | (z & 0xFFFFF);
        }
    }
}

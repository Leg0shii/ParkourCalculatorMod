package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanSoonerTest {

    private static final int WAITS = 3;
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private PlanSearch.Result shortest;
    private List<PlanOffer> offers;

    @Before
    public void findsARouteAndWaitsBeforeIt() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        for (int y = 1; y <= 3; y++) {
            world.set(6, y, 0, STONE);
            world.set(5, y, 0, LADDER);
        }
        new Movement189(world).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        shortest = new PlanSearch(world, null, from, goal(), new PlanSearch.Config()).run();
        assertTrue(shortest.note, shortest.found);
        int[] keys = new int[shortest.ticks + WAITS];
        float[] yaws = new float[shortest.ticks + WAITS];
        System.arraycopy(shortest.keys, 0, keys, WAITS, shortest.ticks);
        System.arraycopy(shortest.yaws, 0, yaws, WAITS, shortest.ticks);
        PlanMap map = PlanSearch.mapped(world, null, from, goal(), new PlanSearch.Config()).map;
        offers = PlanOffer.shorter(map, world, t -> world, from, new PlanSearch.Given(keys, yaws), 1);
        assertEquals(WAITS, offers.size());
    }

    private static ConstraintGoal goal() {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 5.7, 7.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 4.0));
        return new ConstraintGoal(box, 4.0);
    }

    private PlanWhole.Config into(List<int[]> found) {
        PlanWhole.Config config = new PlanWhole.Config();
        config.onRoute = (keys, yaws) -> found.add(keys);
        return config;
    }

    @Test
    public void theKnownOrderIsSolvedOverTheLadderAsAWhole() {
        for (int saves = 1; saves <= WAITS; saves++) {
            List<int[]> found = new ArrayList<int[]>();
            PlanWhole search = new PlanWhole(world, null, from, goal(), into(found));
            assertTrue(search.note(), search.sooner(offers.get(saves - 1).alsoLater(), () -> false));
            assertEquals(1, found.size());
            assertEquals(shortest.ticks + WAITS - saves, found.get(0).length);
        }
    }

    @Test
    public void aCancelledSolveFindsNothing() {
        List<int[]> found = new ArrayList<int[]>();
        assertFalse(new PlanWhole(world, null, from, goal(), into(found)).sooner(offers.get(0).alsoLater(), () -> true));
        assertTrue(found.isEmpty());
    }
}

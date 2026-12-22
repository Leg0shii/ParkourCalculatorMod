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

public class PlanLooseTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private final PlanLoose.Config config = new PlanLoose.Config();
    private final List<Integer> lengths = new ArrayList<Integer>();
    private ConstraintGoal goal;

    @Before
    public void twoJumps() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        new Movement189(world).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 8.7, 10.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 0.7, 2.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        goal = new ConstraintGoal(box, 2.0);
        config.maxWork = 3_000_000L;
        config.onRoute = (keys, yaws) -> lengths.add(keys.length);
    }

    private PlanLoose loose() {
        return new PlanLoose(world, null, from, goal, config);
    }

    private int shortest() {
        return new PlanSearch(world, null, from, goal, new PlanSearch.Config()).run().ticks;
    }

    @Test
    public void comesDownToTheShortestRoute() {
        PlanLoose.Result r = loose().run();
        assertTrue(r.note, r.found());
        assertEquals(r.note, shortest(), r.keys.length);
        for (int i = 1; i < lengths.size(); i++) {
            assertTrue(lengths.get(i) < lengths.get(i - 1));
        }
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < r.keys.length; i++) {
            p.yaw = r.yaws[i];
            movement.tick(p, r.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(2.0, p.posY, 1.0e-9);
    }

    @Test
    public void severalThreadsEndOnTheSameLength() {
        config.threads = 4;
        PlanLoose.Result r = loose().run();
        assertTrue(r.note, r.found());
        assertEquals(r.note, shortest(), r.keys.length);
    }

    @Test
    public void offersNothingAsLongAsARouteFoundElsewhere() {
        PlanLoose search = loose();
        search.shorterThan(shortest());
        assertFalse(search.run().found());
        assertTrue(lengths.isEmpty());
    }

    @Test
    public void endsWhenNothingIsLeftToTry() {
        config.maxWork = Long.MAX_VALUE;
        world.set(6, 0, 0, BlockKind.of("minecraft:air", 0, 0.6F, new double[0]));
        long until = System.nanoTime() + 20_000_000_000L;
        config.cancelled = () -> System.nanoTime() > until;
        assertFalse(loose().run().found());
        assertTrue(System.nanoTime() < until);
    }
}

package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanOfferTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});

    private static final int WAITS = 2;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private PlanSearch.Result shortest;
    private PlanSearch.Result longer;

    @Before
    public void findsAShortAndALongRoute() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        new Movement189(world).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        shortest = search(new PlanSearch.Config()).run();
        longer = new PlanSearch.Result();
        longer.ticks = shortest.ticks + WAITS;
        longer.keys = new int[longer.ticks];
        longer.yaws = new float[longer.ticks];
        System.arraycopy(shortest.keys, 0, longer.keys, WAITS, shortest.ticks);
        System.arraycopy(shortest.yaws, 0, longer.yaws, WAITS, shortest.ticks);
    }

    private static ConstraintGoal goal() {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 8.7, 10.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 0.7, 2.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        return new ConstraintGoal(box, 2.0);
    }

    private PlanSearch search(PlanSearch.Config config) {
        return new PlanSearch(world, null, from, goal(), config);
    }

    private PlanSearch onlyOffers(PlanSearch.Config config) {
        config.ownOrders = false;
        config.waterBeside = false;
        return search(config);
    }

    private void assertShortens(PlanSearch.Result r) {
        assertTrue(r.note, r.found);
        assertEquals(shortest.ticks, r.ticks);
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < r.ticks; i++) {
            p.yaw = r.yaws[i];
            movement.tick(p, r.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(2.0, p.posY, 1.0e-9);
    }

    @Test
    public void findsNothingWithoutAnOffer() {
        assertFalse(onlyOffers(new PlanSearch.Config()).run().found);
    }

    @Test
    public void shortensARouteOfferedBeforeTheSearch() {
        PlanSearch search = onlyOffers(new PlanSearch.Config());
        search.offer(longer.keys, longer.yaws);
        assertShortens(search.run());
    }

    @Test
    public void shortensARouteOfferedWhileItSearches() {
        for (int threads = 1; threads <= 3; threads += 2) {
            PlanSearch.Config config = new PlanSearch.Config();
            config.threads = threads;
            PlanSearch[] search = new PlanSearch[1];
            int[] asked = new int[1];
            config.cancelled = () -> {
                if (asked[0]++ == 40) {
                    search[0].offer(longer.keys, longer.yaws);
                }
                return false;
            };
            search[0] = search(config);
            assertShortens(search[0].run());
        }
    }

    @Test
    public void takesNoRouteAsLongAsTheOneItKnows() {
        PlanSearch.Config config = new PlanSearch.Config();
        config.maxWork = 3_000_000L;
        PlanSearch search = onlyOffers(config);
        search.offer(shortest.keys, shortest.yaws);
        search.offer(longer.keys, longer.yaws);
        assertFalse(search.run().found);
    }

    @Test
    public void leavesEveryContactAtMostTheSavedTicksEarlier() {
        PlanMap map = PlanSearch.mapped(world, null, from, goal(), new PlanSearch.Config()).map;
        List<PlanOffer> offers = PlanOffer.shorter(map, world, t -> world, from, new PlanSearch.Given(longer.keys, longer.yaws), longer.ticks - 2);
        assertEquals(2, offers.size());
        for (int i = 0; i < offers.size(); i++) {
            assertEquals(longer.ticks - 1 - i, offers.get(i).ticks);
            PlanLeaves leaves = offers.get(i).leaves(0, 0);
            int contacts = offers.get(i).order.size();
            assertTrue(leaves.ends(contacts));
            assertFalse(leaves.ends(contacts - 1));
            for (int at = 0; at < contacts; at++) {
                BitSet window = leaves.from(at, 0);
                assertTrue(window.toString(), !window.isEmpty() && window.cardinality() <= i + 2);
            }
        }
    }
}

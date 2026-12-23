package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanInOrderTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private PlanSearch.Result shortest;
    private List<Integer> order;

    @Before
    public void findsARoute() {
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
        PlanMap map = PlanSearch.mapped(world, null, from, goal(), new PlanSearch.Config()).map;
        order = PlanOrders.order(PlanOrders.contacts(map, world, t -> world, from, shortest.keys, shortest.yaws));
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
    public void theKnownOrderLandsFirstAtTheShortestLength() {
        List<int[]> found = new ArrayList<int[]>();
        PlanWhole search = new PlanWhole(world, null, from, goal(), into(found));
        int ticks = 1;
        while (ticks < shortest.ticks && !search.inOrder(order, ticks, () -> false)) {
            ticks++;
        }
        assertEquals(shortest.ticks, ticks);
        assertTrue(search.note(), search.inOrder(order, ticks, () -> false));
        assertEquals(ticks, found.get(0).length);
    }

    @Test
    public void quickerRefusalsLeaveTheSameWays() {
        List<List<String>> plans = new ArrayList<List<String>>();
        for (boolean quick : new boolean[]{false, true}) {
            List<int[]> found = new ArrayList<int[]>();
            PlanWhole.Config config = into(found);
            config.rootFirst = quick;
            PlanWhole search = new PlanWhole(world, null, from, goal(), config);
            List<String> said = new ArrayList<String>();
            for (int ticks = shortest.ticks - 4; ticks <= shortest.ticks; ticks++) {
                PlanWhole.Misses misses = search.misses(ticks, () -> false);
                said.add(ticks + " " + misses.ways + " " + misses.plans + " " + misses.open);
            }
            search = new PlanWhole(world, null, from, goal(), config);
            for (int ticks = 1; ticks <= shortest.ticks; ticks++) {
                assertEquals(ticks == shortest.ticks, search.inOrder(order, ticks, () -> false));
                said.add(search.note());
            }
            said.add(Arrays.toString(found.get(0)));
            plans.add(said);
        }
        assertEquals(plans.get(0), plans.get(1));
    }

    @Test
    public void aStartThatHangsOnTheLadderIsNoContactOfItsOwn() {
        Movement189 movement = new Movement189(world);
        FastPlayer hangs = from.copy();
        int at = 0;
        while (!WindowScene.holds(hangs)) {
            hangs.yaw = shortest.yaws[at];
            movement.tick(hangs, shortest.keys[at++]);
        }
        int[] keys = Arrays.copyOfRange(shortest.keys, at, shortest.ticks);
        float[] yaws = Arrays.copyOfRange(shortest.yaws, at, shortest.ticks);
        PlanMap map = PlanSearch.mapped(world, null, hangs, goal(), new PlanSearch.Config()).map;
        List<Integer> rest = PlanOrders.order(PlanOrders.contacts(map, world, t -> world, hangs, keys, yaws));
        assertEquals(1, rest.size());
        assertTrue(rest.get(0) >= 0);
        List<int[]> found = new ArrayList<int[]>();
        PlanWhole search = new PlanWhole(world, null, hangs, goal(), into(found));
        int ticks = 1;
        while (ticks <= keys.length && !search.inOrder(rest, ticks, () -> false)) {
            ticks++;
        }
        assertTrue(search.note(), ticks <= keys.length);
    }

    @Test
    public void anOrderThatSkipsTheLadderLandsNowhere() {
        List<int[]> found = new ArrayList<int[]>();
        PlanWhole search = new PlanWhole(world, null, from, goal(), into(found));
        assertFalse(search.inOrder(order.subList(order.size() - 1, order.size()), shortest.ticks, () -> false));
        assertTrue(found.isEmpty());
    }

    @Test
    public void aLongerRouteOfTheSameOrderEndsAtTheShortestLength() {
        int[] keys = new int[shortest.ticks + 3];
        float[] yaws = new float[keys.length];
        System.arraycopy(shortest.keys, 0, keys, 3, shortest.ticks);
        System.arraycopy(shortest.yaws, 0, yaws, 3, shortest.ticks);
        PlanSearch.Config config = new PlanSearch.Config();
        config.threads = 1;
        config.maxTicks = keys.length - 1;
        config.ownOrders = false;
        config.knownShare = 0.0;
        PlanSearch search = new PlanSearch(world, null, from, goal(), config);
        search.offer(keys, yaws);
        PlanSearch.Result result = search.run();
        assertTrue(result.note, result.found);
        assertEquals(shortest.ticks, result.ticks);
    }

    @Test
    public void aCancelledSolveFindsNothing() {
        List<int[]> found = new ArrayList<int[]>();
        assertFalse(new PlanWhole(world, null, from, goal(), into(found)).inOrder(order, shortest.ticks, () -> true));
        assertTrue(found.isEmpty());
    }
}

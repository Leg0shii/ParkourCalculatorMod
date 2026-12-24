package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteTrendTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final int HOPS = 12;
    private static final double[] RECT = {8.7, 10.3, 0.7, 2.3};

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();

    private ConstraintGoal climb() {
        new Movement189(world).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        for (int y = 0; y <= 4; y++) {
            world.set(9, y, 1, STONE);
            if (y > 0) {
                world.set(8, y, 1, LADDER);
            }
        }
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, RECT[0], RECT[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, RECT[2], RECT[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 5.0));
        return new ConstraintGoal(box, 5.0);
    }

    private double[] turns(float[] yaws) {
        double[] out = new double[yaws.length];
        for (int t = 0; t < out.length; t++) {
            out[t] = PlanCalm.wrap(yaws[t] - (t == 0 ? from.yaw : yaws[t - 1]));
        }
        return out;
    }

    @Test
    public void aLadderIsSlidBeforeItIsHeld() {
        int hold = FastMovement.W | FastMovement.SNEAK;
        int[] keys = {FastMovement.W, FastMovement.W, hold, FastMovement.W, hold, hold, FastMovement.W};
        FastPlayer[] trace = new FastPlayer[keys.length + 1];
        for (int t = 0; t < trace.length; t++) {
            trace[t] = new FastPlayer();
            trace[t].medium = t > 1 ? Movement189.MEDIUM_LADDER : 0;
            trace[t].collidedHorizontally = t > 5;
        }
        assertArrayEquals(new int[]{FastMovement.W, FastMovement.W, FastMovement.W, hold, hold, hold, FastMovement.W},
                RouteTrend.slidesFirst(keys, trace, 0));
        assertArrayEquals(new int[]{FastMovement.W, hold, hold, hold, hold, hold, FastMovement.W},
                RouteTrend.slidesFirst(keys, trace, 2));
    }

    @Test
    public void aFoundRouteTurnsEvenlyAndStillLandsInTheSameTick() {
        ConstraintGoal goal = climb();
        PlanSearch.Result route = new PlanSearch(world, null, from, goal, new PlanSearch.Config()).run();
        assertTrue(route.found);
        RouteTrend trend = new RouteTrend(world, null, from, GoalReach.of(goal), RECT, () -> false);
        trend.start(route.keys, route.yaws);
        RouteTrend.Result even = trend.smooth(2_000_000_000L, 2);
        assertEquals(route.keys.length, even.keys.length);
        double before = RouteTrend.worth(world, null, from, route.keys, route.yaws);
        assertTrue(even.score < 0.5 * before);
        assertEquals(even.score, RouteTrend.worth(world, null, from, even.keys, even.yaws), 0.0);
        int n = route.keys.length;
        assertTrue(EvenTurn.cost(turns(even.yaws), n) < 0.5 * EvenTurn.cost(turns(route.yaws), n));
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int t = 0; t < even.keys.length; t++) {
            p.yaw = even.yaws[t];
            movement.tick(p, even.keys[t]);
        }
        assertTrue(GoalReach.of(goal).reached(p));
    }

    @Test
    public void ofTwoEvenTurnsTheSmallerOneWins() {
        double[][] still = new double[2][11];
        double[] wide = new double[10];
        double[] small = new double[10];
        for (int t = 0; t < 10; t++) {
            wide[t] = 9.0 * (t + 1);
            small[t] = 4.0 * (t + 1);
        }
        assertTrue(RouteTrend.score(9.0, wide, still) > RouteTrend.score(4.0, small, still));
    }

    @Test
    public void aLongRouteTurnsCalmerAndStillLandsInTheSameTick() {
        FastWorld wide = new FastWorld(-20, -10, -20, 90, 30, 40);
        FastPlayer at = new FastPlayer();
        new Movement189(wide).setPosition(at, 0.5, 1.0, 0.5);
        at.motionY = -0.0784000015258789;
        at.onGround = true;
        for (int hop = 0; hop <= HOPS; hop++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    wide.set(5 * hop + x, 0, 3 * (hop % 2) + z, STONE);
                }
            }
        }
        FastPlayer first = at.copy();
        int[] keys = new int[0];
        float[] yaws = new float[0];
        ConstraintGoal goal = null;
        double[] rect = null;
        Movement189 movement = new Movement189(wide);
        for (int hop = 1; hop <= HOPS; hop++) {
            rect = new double[]{5 * hop - 1.0, 5 * hop + 2.0, 3 * (hop % 2) - 1.0, 3 * (hop % 2) + 2.0};
            List<Constraint> box = new ArrayList<Constraint>();
            box.add(Constraint.range(Constraint.Field.X, rect[0], rect[1], true, true));
            box.add(Constraint.range(Constraint.Field.Z, rect[2], rect[3], true, true));
            box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
            goal = new ConstraintGoal(box, 1.0);
            PlanSearch.Result part = new PlanSearch(wide, null, at, goal, new PlanSearch.Config()).run();
            assertTrue(part.found);
            int had = keys.length;
            keys = Arrays.copyOf(keys, had + part.keys.length);
            yaws = Arrays.copyOf(yaws, keys.length);
            System.arraycopy(part.keys, 0, keys, had, part.keys.length);
            System.arraycopy(part.yaws, 0, yaws, had, part.yaws.length);
            for (int t = 0; t < part.keys.length; t++) {
                at.yaw = part.yaws[t];
                movement.tick(at, part.keys[t]);
            }
        }
        assertTrue("" + keys.length, keys.length > 90);
        RouteTrend trend = new RouteTrend(wide, null, first, GoalReach.of(goal), rect, () -> false);
        trend.start(keys, yaws);
        RouteTrend.Result even = trend.smooth(4_000_000_000L, 2);
        assertEquals(keys.length, even.keys.length);
        assertTrue(even.score < 0.8 * RouteTrend.worth(wide, null, first, keys, yaws));
        FastPlayer p = first.copy();
        for (int t = 0; t < even.keys.length; t++) {
            p.yaw = even.yaws[t];
            movement.tick(p, even.keys[t]);
        }
        assertTrue(GoalReach.of(goal).reached(p));
    }

    @Test
    public void aRunFromALaterTickIsTheWholeRun() {
        ConstraintGoal goal = climb();
        PlanSearch.Result route = new PlanSearch(world, null, from, goal, new PlanSearch.Config()).run();
        assertTrue(route.found);
        int n = route.keys.length;
        FastPlayer[] trace = new FastPlayer[n + 1];
        FastPlayer p = from.copy();
        trace[0] = p.copy();
        Movement189 movement = new Movement189(world);
        for (int t = 0; t < n; t++) {
            p.yaw = route.yaws[t];
            movement.tick(p, route.keys[t]);
            trace[t + 1] = p.copy();
        }
        PlanCalmModel model = new PlanCalmModel(world, null, trace, route.keys, route.yaws, RECT);
        assertTrue(model.gap, model.gap.isEmpty());
        int[] set = new int[n];
        double[] yaw = new double[n];
        for (int t = 0; t < n; t++) {
            set[t] = PlanCalmModel.setOf(route.keys[t]);
            yaw[t] = route.yaws[t];
        }
        PlanCalmModel.Path before = model.new Path();
        model.run(yaw, set, before);
        for (int open = 0; open < n; open++) {
            double[] turned = yaw.clone();
            for (int t = open; t < n; t++) {
                turned[t] += 0.7 * (t - open + 1);
            }
            PlanCalmModel.Path whole = model.new Path();
            model.run(turned, set, whole);
            PlanCalmModel.Path later = model.new Path();
            model.run(turned, set, later, before, open);
            assertEquals(whole.missed, later.missed, 0.0);
            for (int i = 0; i < 2; i++) {
                assertArrayEquals(whole.place[i], later.place[i], 0.0);
                assertArrayEquals(whole.move[i], later.move[i], 0.0);
                assertArrayEquals(whole.keeps[i], later.keeps[i]);
            }
            for (int k = 0; k < model.count; k++) {
                assertEquals(whole.miss[k], later.miss[k], 0.0);
                double[] line = new double[n];
                double[] cut = new double[n];
                model.slope(k, whole, line, new double[n]);
                model.slope(k, later, cut, new double[n], open);
                for (int t = open; t < n; t++) {
                    assertEquals(line[t], cut[t], 0.0);
                }
            }
        }
    }

    @Test
    public void aRouteThatMissesIsNoStart() {
        ConstraintGoal goal = climb();
        RouteTrend trend = new RouteTrend(world, null, from, GoalReach.of(goal), RECT, () -> false);
        trend.start(new int[5], new float[5]);
        assertNull(trend.smooth(10_000_000L, 1));
    }

    @Test
    public void driftingOnALadderIsNoDirectionToLookInto() {
        double[][] climb = {new double[13], new double[13]};
        for (int t = 1; t <= 12; t++) {
            climb[1][t] = climb[1][t - 1] + (t <= 6 ? 0.2 : -0.05);
        }
        double[] held = new double[12];
        double[] turned = new double[12];
        for (int t = 6; t < 12; t++) {
            turned[t] = 25.0 * (t - 5);
        }
        assertTrue(RouteTrend.score(0.0, held, climb) < RouteTrend.score(0.0, turned, climb));
        assertEquals(0.0, RouteTrend.score(0.0, held, climb), 1.0e-9);
    }

    @Test
    public void theFirstTurnGoesOnFromTheTurnBeforeTheStart() {
        FastPlayer start = new FastPlayer();
        double[] on = {-6.0, -11.0, -15.0, -18.0};
        double[] rests = {0.0, 0.0, 0.0, 0.0};
        double[] back = {1.0, 2.0, 3.0, 4.0};
        assertEquals(0.0, RouteTrend.seam(start, back), 0.0);
        start.turnRate = -7.0F;
        assertTrue(RouteTrend.seam(start, on) < RouteTrend.seam(start, rests));
        assertTrue(RouteTrend.seam(start, rests) + 1.5 < RouteTrend.seam(start, back));
    }

    @Test
    public void aTurnBackAfterALongRestIsNoTurnBack() {
        FastPlayer start = new FastPlayer();
        start.turnRate = -7.0F;
        double[] late = new double[12];
        Arrays.fill(late, 8, 12, 5.0);
        assertEquals(RouteTrend.seam(start, new double[12]), RouteTrend.seam(start, late), 1.0e-9);
    }
}

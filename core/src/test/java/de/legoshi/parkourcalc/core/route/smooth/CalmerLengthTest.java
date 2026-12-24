package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CalmerLengthTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final double[] RECT = {8.7, 10.3, 0.7, 2.3};
    private static final double TOP = 2.0;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private final AtomicBoolean cancelled = new AtomicBoolean();

    @Before
    public void twoJumpsWithTheBackToThem() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        new Movement189(world).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        from.yaw = 90.0F;
    }

    private static ConstraintGoal goal() {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, RECT[0], RECT[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, RECT[2], RECT[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, TOP));
        return new ConstraintGoal(box, TOP);
    }

    private PlanSearch search() {
        return new PlanSearch(world, null, from, goal(), new PlanSearch.Config());
    }

    private CalmerLength longer() {
        CalmerLength.Config config = new CalmerLength.Config();
        config.threads = 2;
        config.cancelled = cancelled::get;
        return new CalmerLength(world, null, from, goal(),
                (keys, yaws, look) -> PlanCalm.solve(world, null, from, keys, yaws, GoalReach.of(goal()), RECT, look), config);
    }

    private boolean lands(PlanCalm.Result calm) {
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < calm.keys.length; i++) {
            p.yaw = calm.yaws[i];
            movement.tick(p, calm.keys[i]);
        }
        return GoalReach.of(goal()).reached(p);
    }

    @Test
    public void aTickMoreTakesTheFlickOut() {
        PlanSearch search = search();
        PlanSearch.Result shortest = search.run();
        assertTrue(shortest.note, shortest.found);
        assertTrue(CalmerLength.largest(from.yaw, shortest.yaws) > CalmerLength.MOST_TURN);
        CalmerLength longer = longer();
        PlanCalm.Result calm = longer.seek(Collections.singletonList(new PlanSearch.Given(shortest.keys, shortest.yaws)), search.ways());
        assertNotNull(longer.note(), calm);
        assertEquals(longer.note(), shortest.ticks + 1, calm.keys.length);
        assertTrue(longer.note(), CalmerLength.largest(from.yaw, calm.yaws) <= CalmerLength.MOST_TURN);
        assertTrue(lands(calm));
    }

    @Test
    public void aCancelEndsItAtOnce() {
        PlanSearch.Result shortest = search().run();
        cancelled.set(true);
        long began = System.nanoTime();
        assertNull(longer().seek(Collections.singletonList(new PlanSearch.Given(shortest.keys, shortest.yaws)), null));
        assertTrue(System.nanoTime() - began < 1_000_000_000L);
    }

    @Test
    public void aTickMoreIsOfferedOnlyWhenItIsClearlyCalmer() {
        double[] shortest = {4.5, 140.0, 39.2, 5.85};
        assertTrue(CalmerLength.worthATick(new double[]{4.0, 118.0, 25.4, 4.95}, shortest));
        assertTrue(CalmerLength.worthATick(new double[]{4.0, 100.0, 38.0, 5.0}, shortest));
        assertTrue(CalmerLength.worthATick(new double[]{2.0, 150.0, 45.0, 3.0}, shortest));
        assertTrue(CalmerLength.worthATick(new double[]{4.0, 143.0, 32.0, 5.4}, shortest));
        assertTrue(CalmerLength.worthATick(new double[]{4.0, 150.0, 25.0, 5.4}, shortest));
        assertFalse(CalmerLength.worthATick(new double[]{4.0, 175.0, 25.0, 5.4}, shortest));
        assertFalse(CalmerLength.worthATick(new double[]{4.0, 150.0, 32.0, 5.4}, shortest));
        assertFalse(CalmerLength.worthATick(new double[]{4.0, 135.0, 36.0, 5.6}, shortest));
        assertFalse(CalmerLength.worthATick(new double[]{4.0, 90.0, 20.0, 6.0}, shortest));
        assertFalse(CalmerLength.worthATick(new double[]{1.0, 90.0, 61.0, 2.0}, shortest));
        assertTrue(CalmerLength.worthATick(new double[]{4.0, 420.0, 52.0, 17.0}, new double[]{4.0, 380.0, 85.0, 18.0}));
        assertFalse(CalmerLength.worthATick(new double[]{4.0, 420.0, 52.0, 19.0}, new double[]{4.0, 380.0, 85.0, 18.0}));
    }

    @Test
    public void theLargestTurnGoesTheShortWayAround() {
        assertEquals(20.0, CalmerLength.largest(170.0F, new float[]{-170.0F, -165.0F}), 1.0e-6);
    }
}

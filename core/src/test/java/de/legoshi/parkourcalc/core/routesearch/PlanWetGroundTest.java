package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.Movement263;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanWetGroundTest {

    private static final double[] FULL = {0, 0, 0, 1, 1, 1};
    private static final double[] STAIRS = {0, 0, 0, 1, 0.5, 1, 0.5, 0.5, 0, 1, 1, 1};
    private static final double[] SLAB = {0, 0, 0, 1, 0.5, 1};

    @Test
    public void theDryTopOfAWaterloggedBlockIsGround() {
        for (MovementRules rules : new MovementRules[] {MovementRules.V1_20_4, MovementRules.V1_21_3, MovementRules.V26_3}) {
            PlanSearch.Result dry = onto(rules, FULL, false);
            PlanSearch.Result wet = onto(rules, FULL, true);
            assertTrue(rules.version + " " + wet.note, wet.found);
            assertEquals(rules.version, dry.ticks, wet.ticks);
            assertTrue(rules.version, onto(rules, STAIRS, true).found);
        }
    }

    @Test
    public void aWaterloggedSlabStandsUnderWater() {
        assertTrue(onto(MovementRules.V26_3, SLAB, false).found);
        assertFalse(onto(MovementRules.V26_3, SLAB, true).found);
    }

    private static PlanSearch.Result onto(MovementRules rules, double[] boxes, boolean wet) {
        FastWorld world = new FastWorld(-8, -6, -8, 14, 12, 8).play(rules);
        BlockKind stone = Movement263.kind("minecraft:stone", 0, 0.6F, FULL, false);
        for (int x = -3; x <= 0; x++) world.set(x, 0, 0, stone);
        world.set(3, 0, 0, Movement263.kind("minecraft:oak_stairs", 0, 0.6F, boxes, wet));
        double top = 0.0D;
        for (int i = 4; i < boxes.length; i += 6) top = Math.max(top, boxes[i]);
        FastPlayer start = new FastPlayer();
        Movement189.on(world).setPosition(start, -0.5, 1.0, 0.5);
        start.motionY = -0.0784000015258789;
        start.yaw = -90.0F;
        start.onGround = true;
        List<Constraint> goal = new ArrayList<Constraint>();
        goal.add(Constraint.range(Constraint.Field.X, 2.7, 4.3, true, true));
        goal.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        goal.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, top));
        PlanSearch.Config config = new PlanSearch.Config();
        config.maxWork = 300_000L;
        return new PlanSearch(world, null, start, new ConstraintGoal(goal, top), config).run();
    }
}

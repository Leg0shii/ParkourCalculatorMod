package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanCornersTest {

    private static final double CHEST = 0.9375;
    private static final double RIM = 0.0625;

    private final FastWorld world = new FastWorld(-20, -10, -20, 20, 20, 20);

    private void block(int x, int y, int z, double... box) {
        world.set(x, y, z, BlockKind.of("minecraft:stone", 0, 0.6F, box));
    }

    private void chestNeo() {
        block(0, 0, -1, RIM, 0, RIM, CHEST, CHEST, 1);
        block(0, 0, 0, RIM, 0, 0, CHEST, CHEST, RIM, RIM, 0, RIM, 1, 1, CHEST);
        block(1, 0, 1, 0, 0.5, 0, 1, 1, 1);
        for (int y = 0; y < 5; y++) {
            if (y > 0) {
                block(0, y, 0, RIM, 0, RIM, 1, 1, CHEST);
            }
            block(1, y, 0, 0, 0, RIM, 1, 1, CHEST);
            block(2, y, 0, 0, 0, RIM, 1, 1, CHEST);
            block(3, y, 0, 0, 0, RIM, RIM, 1, CHEST);
            block(2, y, 1, 0, 0, 0, 1, 1, 1);
        }
    }

    @Test
    public void landsANeoAroundAWall() {
        chestNeo();
        FastPlayer from = new FastPlayer();
        Movement189 movement = new Movement189(world);
        movement.setPosition(from, 1.00054541767648, CHEST, -0.4715102729097);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 0.7, 1.7, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 0.7, 2.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        PlanSearch.Config config = new PlanSearch.Config();
        config.maxWork = 8_000_000L;
        PlanSearch.Result r = new PlanSearch(world, null, from, new ConstraintGoal(box, 1.0), config).run();
        assertTrue(r.note, r.found);
        FastPlayer p = from.copy();
        for (int i = 0; i < r.ticks; i++) {
            p.yaw = r.yaws[i];
            movement.tick(p, r.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(1.0, p.posY, 1.0e-9);
        assertTrue(p.posX >= 0.7 && p.posX <= 1.7 && p.posZ >= 0.7 && p.posZ <= 2.3);
    }
}

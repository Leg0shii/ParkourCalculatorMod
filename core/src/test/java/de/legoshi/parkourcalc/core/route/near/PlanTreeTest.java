package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanTreeTest {

    private static final int TICKS = 30;
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});

    private final PlanMap map;
    private final PlanForward ways;

    public PlanTreeTest() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int z = -1; z <= 1; z++) {
            for (int y = 1; y <= 3; y++) {
                world.set(5, y, z, LADDER);
                world.set(6, y, z, STONE);
            }
        }
        FastPlayer from = new FastPlayer();
        new Movement189(world).setPosition(from, 5.575, 2.3, 0.5);
        from.motionY = PlanReach.CLIMB;
        from.collidedHorizontally = true;
        from.medium = Movement189.MEDIUM_LADDER;
        map = new PlanMap(world, from, new AABB(new Vec3dCore(5.7, 4.0, -0.3), new Vec3dCore(7.3, 4.0, 1.3)), false);
        ways = new PlanForward(map, TICKS, () -> false);
        ways.seekGoal();
    }

    private PlanTree fromTheLadder(boolean first, BooleanSupplier stopped) {
        PlanTree tree = new PlanTree(map, ways.remaining(TICKS), ways.remainingWithoutLadders(TICKS), TICKS, ways.climbs, new PlanDeadEnds(), new HashSet<PlanKey>(), grab -> false,
                1 << 20, Long.MAX_VALUE, stopped);
        tree.first = first;
        tree.grow();
        return tree;
    }

    @Test
    public void aStopReachesTheWaysOffALadder() {
        assertTrue(fromTheLadder(false, () -> false).work() > 100L);
        PlanTree stopped = fromTheLadder(false, () -> true);
        assertTrue(stopped.cut);
        assertEquals(0L, stopped.work());
    }

    @Test
    public void theFirstWayIsEnoughToKnowThatThereIsOne() {
        PlanTree all = fromTheLadder(false, () -> false);
        PlanTree first = fromTheLadder(true, () -> false);
        assertTrue(!all.grabs.isEmpty() || !all.plans.isEmpty());
        assertTrue(!first.grabs.isEmpty() || !first.plans.isEmpty());
        assertTrue(first.cut);
        assertTrue(first.work() + " of " + all.work(), 2L * first.work() < all.work());
    }
}

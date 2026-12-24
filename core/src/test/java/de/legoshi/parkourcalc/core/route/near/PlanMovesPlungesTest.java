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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanMovesPlungesTest {

    private static final int TICKS = 50;
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);

    private final PlanMap map;
    private final PlanForward ways;

    public PlanMovesPlungesTest() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 40, 20);
        world.set(0, 20, 0, STONE);
        for (int x = 3; x <= 5; x++) {
            for (int z = -1; z <= 1; z++) {
                world.set(x, 18, z, WATER);
            }
        }
        for (int y = 9; y <= 14; y++) {
            world.set(5, y, 0, LADDER);
            world.set(6, y, 0, STONE);
        }
        world.set(3, 10, 0, STONE);
        FastPlayer from = new FastPlayer();
        new Movement189(world).setPosition(from, 0.5, 21.0, 0.5);
        from.motionY = PlanReach.RESTING;
        from.onGround = true;
        map = new PlanMap(world, from, new AABB(new Vec3dCore(2.7, 11.0, -0.3), new Vec3dCore(4.3, 11.0, 1.3)), true);
        ways = new PlanForward(map, TICKS, () -> false);
        ways.seekGoal();
    }

    private long plunges(boolean beyond) {
        PlanTree tree = new PlanTree(map, ways.remainingByWater(TICKS), ways.remainingWithoutLadders(TICKS), TICKS, ways.climbs, new PlanDeadEnds(), new HashSet<PlanKey>(), grab -> false,
                1 << 20, 20_000_000L, () -> false);
        tree.beyond = beyond ? ways.remaining(TICKS) : null;
        tree.grow();
        return tree.grabs.stream().filter(d -> PlanMovesPlunges.plunged(d.path)).count();
    }

    @Test
    public void aFallThroughWaterOntoALadderCountsAsAWayThroughWater() {
        assertTrue(plunges(true) > 0L);
        assertEquals(0L, plunges(false));
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanTreeTest {

    private static final int TICKS = 30;
    private static final int LISTED = 16;
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});

    private PlanTree fromTheLadder(BooleanSupplier stopped) {
        return fromTheLadder(TICKS, false, stopped);
    }

    private PlanTree fromTheLadder(int ticks, boolean first, BooleanSupplier stopped) {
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
        PlanMap map = new PlanMap(world, from, new AABB(new Vec3dCore(5.7, 4.0, -0.3), new Vec3dCore(7.3, 4.0, 1.3)), false);
        PlanForward ways = new PlanForward(map, TICKS, () -> false);
        ways.seekGoal();
        PlanLadder own = Arrays.stream(map.ladders).filter(l -> l.x == 5 && l.z == 0).findFirst().get();
        PlanTree tree = new PlanTree(map, ways.remaining(ticks), ways.remainingWithoutLadders(ticks), ticks, ways.climbs, new PlanDeadEnds(), new HashSet<List<Object>>(), grab -> own.sameColumn(map.ladders[grab.ladder]),
                1 << 20, Long.MAX_VALUE, stopped);
        tree.first = first;
        tree.left = first ? own : null;
        tree.grow();
        return tree;
    }

    @Test
    public void aStopReachesTheWaysOffALadder() {
        assertTrue(fromTheLadder(() -> false).work() > 100L);
        PlanTree stopped = fromTheLadder(() -> true);
        assertTrue(stopped.cut);
        assertEquals(0L, stopped.work());
    }

    @Test
    public void theFirstWayIsEnoughToKnowThatThereIsOne() {
        for (int ticks = 1; ticks <= LISTED; ticks++) {
            PlanTree all = fromTheLadder(ticks, false, () -> false);
            PlanTree first = fromTheLadder(ticks, true, () -> false);
            boolean known = !all.grabs.isEmpty() || !all.plans.isEmpty();
            assertEquals("ticks " + ticks, known, !first.plans.isEmpty() || !first.grabs.isEmpty());
            assertTrue(first.work() <= all.work());
        }
        assertTrue(2L * fromTheLadder(LISTED, true, () -> false).work() < fromTheLadder(LISTED, false, () -> false).work());
    }
}

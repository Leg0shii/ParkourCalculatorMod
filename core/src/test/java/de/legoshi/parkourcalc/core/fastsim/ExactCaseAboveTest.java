package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import java.util.Collections;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ExactCaseAboveTest {

    private static final int MOST = 120;
    private static final double LEVEL = 9 - 0.85;

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-12, -4, -12, 12, 9, 12);
        for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) world.set(x, 0, z, block("stone"));
        return world;
    }

    private static BlockKind block(String name) {
        return BlockKind.of("minecraft:" + name, 0, 0.6F, new double[] {0, 0, 0, 1, 1, 1});
    }

    private static FastPlayer start(FastWorld world) {
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        start.motionY = -0.0784000015258789;
        return start;
    }

    private static int above(FastWorld world) {
        return ExactCase.above(Collections.singletonList(world), start(world), new ProofSearch.Goal(-3.0, -2.0, -3.0, -2.0, 1.0, ExactCase.GOAL_TOLERANCE), MOST, null);
    }

    @Test
    public void nobodyLeavesUpwardsFromAFlatFloor() {
        assertEquals(ProofMap.NEVER, above(floor()));
    }

    @Test
    public void noClimbUpAStairIsSoonerThanTheBound() {
        FastWorld world = floor();
        for (int i = 1; i <= 8; i++) for (int z = -1; z <= 1; z++) world.set(i, i, z, block("stone"));
        int bound = above(world);
        int down = 0;
        for (double y = LEVEL, v = -0.0784000015258789; y > 1.0; v = (v - 0.08) * 0.98) {
            y += v;
            down++;
        }
        int best = ProofMap.NEVER;
        Random random = new Random(5L);
        for (int run = 0; run < 3000; run++) {
            FastPlayer at = start(world);
            Movement189 model = new Movement189(world);
            float yaw = -90.0F + (random.nextFloat() - 0.5F) * 10.0F;
            for (int t = 1; t <= MOST; t++) {
                int keys = FastMovement.W | (random.nextInt(8) > 0 ? FastMovement.SPRINT : 0) | (random.nextInt(4) > 0 ? FastMovement.JUMP : 0);
                at.yaw = yaw;
                model.tick(at, keys);
                if (at.posY <= LEVEL) continue;
                best = Math.min(best, t);
                break;
            }
        }
        assertTrue(best + " never", best < MOST);
        assertTrue(bound + " against " + (best + down), bound <= best + down);
        assertTrue("bound " + bound, bound > down + 10);
    }

    @Test
    public void aWebCountsOnlyFromTheTickAWayThroughItCanBeBack() {
        FastWorld near = floor();
        near.set(-1, 1, -1, BlockKind.of("minecraft:web", 0, 0.6F, new double[0]));
        FastWorld far = floor();
        far.set(11, 1, 11, BlockKind.of("minecraft:web", 0, 0.6F, new double[0]));
        assertTrue("near " + above(near), above(near) < 12);
        assertTrue("far " + above(far), above(far) > 20 && above(far) < ProofMap.NEVER);
    }

    @Test
    public void nothingIsUnknownUnderTheBottomOfTheOldWorld() {
        assertEquals(Double.NEGATIVE_INFINITY, ExactWorlds.known(floor()), 0.0);
        assertEquals(3.0, ExactWorlds.known(new FastWorld(0, 3, 0, 1, 9, 1)), 0.0);
    }
}

package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class HopBoostTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final int POOL = 6;
    private static final int SOUTH = 3;
    private static final int MOST_LOOKS = 200_000;

    @Test
    public void aBoostLeavesTheWaterAtFullSpeed() {
        FastPlayer end = boosted(true);
        assertNotNull(end);
        assertEquals(HopWater.KICK, end.motionY, 1.0e-9);
        assertTrue(end.posZ + end.motionZ > POOL + 1.0 + HopWater.AROUND);
    }

    @Test
    public void waterWithoutAWallGivesNoBoost() {
        assertNull(boosted(false));
    }

    private static FastPlayer boosted(boolean wall) {
        FastWorld world = new FastWorld(-20, -20, -20, 30, 30, 30);
        for (int z = 0; z < 4; z++) {
            world.set(0, 0, z, STONE);
        }
        world.set(0, 1, POOL, WATER);
        for (int y = 0; wall && y < 3; y++) {
            world.set(1, y, POOL, STONE);
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        start.motionY = -0.0784;
        FastPlayer[] end = {null};
        int[] looks = {0};
        HopGoal goal = HopGoal.boost(0, 1, POOL).leaving(SOUTH);
        HopSearch search = new HopSearch(new FastWorld[]{world}, start, goal, () -> end[0] != null || looks[0]++ > MOST_LOOKS, (keys, yaws, last) -> {
            end[0] = last.copy();
            return true;
        });
        search.run(() -> end[0] != null || looks[0]++ > MOST_LOOKS);
        return end[0];
    }
}

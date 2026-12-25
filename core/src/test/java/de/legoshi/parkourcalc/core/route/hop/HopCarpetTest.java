package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class HopCarpetTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLIME = BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind CARPET = BlockKind.of("minecraft:carpet", 0, 0.6F, new double[]{0, 0, 0, 1, 0.0625, 1});
    private static final long MOST_NANOS = 10_000_000_000L;

    @Test
    public void slimeUnderACarpetBounces() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        world.set(0, 0, 0, SLIME);
        world.set(0, 1, 0, CARPET);
        world.set(0, 3, 3, STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 10.0, 0.5);
        long end = System.nanoTime() + MOST_NANOS;
        boolean[] landed = {false};
        HopSearch search = new HopSearch(new FastWorld[]{world}, start, HopGoal.stand(-0.3, 1.3, 2.7, 4.3, 4.0), () -> landed[0] || System.nanoTime() > end, (keys, yaws, last) -> landed[0] = true);
        search.run(() -> landed[0] || System.nanoTime() > end);
        assertTrue(landed[0]);
    }
}

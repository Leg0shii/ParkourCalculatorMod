package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class HopPiecesTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind POST = BlockKind.of("minecraft:post", 0, 0.6F, new double[]{0.375, 0, 0.375, 0.625, 1, 0.625});
    private static final long MOST_NANOS = 10_000_000_000L;
    private static final int SHORTEST = 37;

    @Test
    public void aLandingOfTwoPiecesStaysOnOneOfThem() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        world.set(0, 0, 0, STONE);
        world.set(0, 0, 3, POST);
        world.set(2, 0, 6, STONE);
        world.set(1, 0, 5, POST);
        world.set(1, 0, 10, STONE);
        FastPlayer start = new FastPlayer();
        Movement189 movement = new Movement189(world);
        movement.setPosition(start, 0.5, 1.0, 0.5);
        movement.tick(start, 0);
        long end = System.nanoTime() + MOST_NANOS;
        int[] ticks = {0};
        HopSearch search = new HopSearch(new FastWorld[]{world}, start, HopGoal.stand(0.7, 2.3, 9.7, 11.3, 1.0), () -> ticks[0] > 0 || System.nanoTime() > end, (keys, yaws, last) -> {
            ticks[0] = ticks[0] == 0 ? keys.length : ticks[0];
            return true;
        });
        search.run(() -> ticks[0] > 0 || System.nanoTime() > end);
        assertEquals(SHORTEST, ticks[0]);
    }
}

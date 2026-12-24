package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanWebsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);

    private final FastWorld world = new FastWorld(-10, -5, -10, 20, 20, 20);

    @Test
    public void aBodyBesideAPoolIsWetOnlyWhereTheGameSaysSo() {
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                world.set(x, -1, z, STONE);
            }
        }
        world.set(1, 0, 0, WATER);
        for (double height : new double[]{0.0, 0.5, 0.59, 0.6, 0.875, 1.0}) {
            for (double x = 0.4; x < 2.6; x += 0.0371) {
                FastPlayer p = player(x, height);
                List<double[]> wet = PlanWebs.around(world, p, true);
                boolean inside = false;
                for (double[] r : wet) {
                    inside |= x > r[0] && x < r[1] && 0.5 > r[2] && 0.5 < r[3];
                }
                assertEquals("x " + x + " height " + height, isWet(p), inside);
            }
        }
        assertTrue(PlanWebs.around(world, player(0.8, 0.5), false).isEmpty());
    }

    private boolean isWet(FastPlayer p) {
        new Movement189(world).tick(p, 0);
        return p.motionY > -0.05;
    }

    private FastPlayer player(double x, double height) {
        FastPlayer p = new FastPlayer();
        new Movement189(world).setPosition(p, x, height, 0.5);
        p.onGround = true;
        return p;
    }
}

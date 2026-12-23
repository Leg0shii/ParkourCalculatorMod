package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ProofRuleStepTest {

    private static final double FLOOR = 11.0;

    @Test
    public void landingAtAWallNeverStandsAboveTheFloor() {
        landsOnTheFloor(1.5, 1.25, 0.2, 0.1);
        landsOnTheFloor(1.25, 1.5, 0.1, 0.2);
    }

    private static void landsOnTheFloor(double x, double z, double vx, double vz) {
        FastWorld world = new FastWorld(-6, 0, -6, 12, 24, 12);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int i = 0; i < 4; i++) {
            world.set(x > z ? i : 0, 10, x > z ? 0 : i, stone);
        }
        for (int y = 11; y < 14; y++) {
            world.set(x > z ? 2 : 0, y, x > z ? 0 : 2, stone);
        }
        ProofRules rules = new ProofRules(null, world, new double[]{-3, 4, -3, 8, 18, 8});
        FastPlayer p = new FastPlayer();
        new Movement189(world).setPosition(p, x, FLOOR + 0.1216, z);
        List<ProofNode> grounds = new ArrayList<ProofNode>();
        rules.step(new ProofNode(0, p.posY, -0.155, false, rules.cellX(p), rules.cellZ(p), ProofSet.point(x, z, vx, vz)), n -> {
            if (n.ground) {
                grounds.add(n);
            }
        });
        assertTrue(!grounds.isEmpty());
        for (ProofNode n : grounds) {
            assertEquals(FLOOR, n.y, 0.0);
        }
    }
}

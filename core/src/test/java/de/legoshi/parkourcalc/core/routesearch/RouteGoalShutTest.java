package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteGoalShutTest {

    private static final AABB GOAL = new AABB(new Vec3dCore(4.0, 3.0, 4.0), new Vec3dCore(4.9, 3.0, 4.9));

    @Test
    public void aGoalThatIsGoneJustBeforeTheEndIsShut() {
        FastWorld[] worlds = worlds(4, 20, 40);
        assertTrue(RouteGoalShut.justBelow(worlds, GOAL, 42));
        assertTrue(RouteGoalShut.justBelow(worlds, GOAL, 48));
        assertFalse(RouteGoalShut.justBelow(worlds, GOAL, 60));
        assertFalse(RouteGoalShut.justBelow(worlds, GOAL, 20));
    }

    @Test
    public void aGoalThatWasNeverThereBeforeIsNotShut() {
        assertFalse(RouteGoalShut.justBelow(worlds(4, 0, 40), GOAL, 42));
    }

    @Test
    public void aBlockThatChangesElsewhereDoesNotCount() {
        assertFalse(RouteGoalShut.justBelow(worlds(7, 20, 40), GOAL, 42));
        assertFalse(RouteGoalShut.justBelow(null, GOAL, 42));
    }

    private static FastWorld[] worlds(int x, int from, int to) {
        FastWorld there = new FastWorld(0, 0, 0, 9, 9, 9);
        there.set(x, 2, 4, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1}));
        FastWorld gone = new FastWorld(0, 0, 0, 9, 9, 9);
        FastWorld[] out = new FastWorld[101];
        Arrays.fill(out, there);
        Arrays.fill(out, from, to + 1, gone);
        return out;
    }
}

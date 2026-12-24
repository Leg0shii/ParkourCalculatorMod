package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanForwardTest {

    @Test
    public void ladderBelowEveryFloorIsReached() {
        FastWorld world = new FastWorld(-20, -10, -20, 20, 30, 20);
        world.set(0, 6, 0, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1}));
        for (int y = 3; y <= 6; y++) {
            world.set(1, y, 0, BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0, 0, 0, 0.125, 1, 1}));
        }
        FastPlayer from = new FastPlayer();
        new Movement189(world).setPosition(from, 1.6, 4.5, 0.5);
        from.motionX = -0.1;
        from.motionY = -0.0784;
        from.onGround = false;
        PlanMap map = new PlanMap(world, from, new AABB(new Vec3dCore(0.0, 7.0, 0.0), new Vec3dCore(1.0, 7.0, 1.0)), false);
        assertTrue(map.hasGoal());
        assertTrue(new PlanForward(map, 60, () -> false).seekGoal() > 0);
    }

    @Test
    public void windowsShareLadderFallsAtTheirRealHeights() {
        FastWorld world = new FastWorld(-20, -10, -20, 20, 40, 20);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int y = 5; y <= 16; y++) {
            world.set(3, y, 0, stone);
            world.set(2, y, 0, BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1}));
        }
        world.set(0, 12, 0, stone);
        world.set(1, 8, 3, stone);
        world.set(1, 1, 3, stone);
        FastPlayer from = new FastPlayer();
        new Movement189(world).setPosition(from, 0.5, 13.0, 0.5);
        from.motionY = -0.0784;
        from.onGround = true;
        AABB high = new AABB(new Vec3dCore(1.0, 9.0, 3.0), new Vec3dCore(2.0, 9.0, 4.0));
        AABB deep = new AABB(new Vec3dCore(1.0, 2.0, 3.0), new Vec3dCore(2.0, 2.0, 4.0));
        PlanMap map = new PlanMap(world, from, deep, false);
        PlanForward.Fallen falls = new PlanForward.Fallen(map, 60);
        boolean[] holds = new boolean[map.ladders.length];
        Arrays.fill(holds, true);
        boolean[] all = new boolean[map.surfaces.length];
        Arrays.fill(all, true);
        boolean[] upper = new boolean[map.surfaces.length];
        for (int i = 0; i < upper.length; i++) {
            upper[i] = map.surfaces[i].height > 4.0;
        }
        assertEquals(reached(map, from, deep, all, holds, null), reached(map, from, deep, all, holds, falls));
        assertEquals(reached(map, from, high, upper, holds, null), reached(map, from, high, upper, holds, falls));
        assertEquals(reached(map, from, high, all, holds, null), reached(map, from, high, all, holds, falls));
    }

    private static List<Integer> reached(PlanMap map, FastPlayer from, AABB goal, boolean[] stands, boolean[] holds, PlanForward.Fallen falls) {
        PlanForward forward = new PlanForward(map.window(from, goal, stands, holds), 40, () -> false, new PlanCrew(null), falls, stands, holds);
        List<Integer> out = new ArrayList<Integer>();
        assertTrue(forward.seekGoal() > 0);
        for (int t = 0; t <= 40; t++) {
            PlanCells[] at = forward.reached(t);
            for (int s = 0; s < at.length; s++) {
                out.add(!stands[s] || at[s] == null ? 0 : at[s].count());
            }
        }
        return out;
    }
}

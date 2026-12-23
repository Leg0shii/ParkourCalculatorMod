package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteJointPlanTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);

    @Test
    public void aStepUpHasToReachTheHigherBlock() {
        FastWorld world = new FastWorld(-6, -4, -6, 8, 8, 10);
        for (int x = -6; x < 8; x++) {
            for (int z = -6; z < 10; z++) {
                for (int y = -4; y < 8; y++) {
                    world.set(x, y, z, y != 0 ? AIR : z < 2 ? SLAB : STONE);
                }
            }
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 0.5, 0.5);
        start.onGround = true;
        int[] keys = new int[12];
        Arrays.fill(keys, FastMovement.W | FastMovement.SPRINT);
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(world);
        int ticks = 0;
        while (p.posY < 1.0 && ticks < keys.length) {
            movement.tick(p, keys[ticks++]);
        }
        assertTrue(p.onGround);
        assertEquals(1.0, p.posY, 0.0);
        RouteJointScript script = new RouteJointScript(world, null, start, Arrays.copyOf(keys, ticks), new float[ticks]);
        RouteJointPlan plan = new RouteJointPlan(script, new double[]{-5.0, 6.0, -5.0, 9.0}, ticks + 2);
        plan.begin(RouteJointPlan.ownCounts(script), null);
        plan.collect();
        assertEquals(1.7, plan.chain.low[2 * ticks + 1], 1.0e-3);
    }

    @Test
    public void noPieceOfARealRouteIsRefused() {
        for (int i = 0; i < 8; i++) {
            everyPieceHolds(0.3 + 0.12 * i);
        }
    }

    private static void everyPieceHolds(double from) {
        FastWorld full = new FastWorld(-6, -4, -6, 8, 8, 60);
        FastWorld blocks = new FastWorld(-6, -4, -6, 8, 8, 60);
        for (int x = -6; x < 8; x++) {
            for (int z = -6; z < 60; z++) {
                for (int y = -4; y < 8; y++) {
                    full.set(x, y, z, y != 0 ? AIR : STONE);
                    blocks.set(x, y, z, y != 0 || z > 1 ? AIR : STONE);
                }
            }
        }
        FastPlayer start = new FastPlayer();
        new Movement189(full).setPosition(start, 0.5, 1.0, from);
        start.onGround = true;
        int[] keys = new int[74];
        Arrays.fill(keys, FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP);
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(full);
        double end = 0.0;
        int ticks = 0;
        for (int t = 0; t < keys.length; t++) {
            boolean flew = !p.onGround;
            double z = p.posZ;
            movement.tick(p, keys[t]);
            if (flew && p.onGround) {
                blocks.set(0, 0, (int) Math.floor(z - 0.3 + 1.0e-3), STONE);
                end = p.posZ;
                ticks = t + 1;
            }
        }
        RouteJointPool pool = new RouteJointPool(blocks, null, start, new double[]{0.0, 1.0, end - 0.2, end + 0.2});
        RouteJointPool.Row row = pool.row(Arrays.copyOf(keys, ticks), new float[ticks], true);
        assertTrue(row.counts.length >= 4);
        pool.exact(true);
        for (int width = 1; width < row.counts.length; width++) {
            for (int a = 1; a + width <= row.counts.length; a++) {
                assertTrue(from + ": " + a + " to " + (a + width - 1) + " costs " + pool.lastCost, pool.holds(row, a, a + width - 1));
                RouteJointPlan plan = pool.lastPlan;
                assertTrue(plan.chain.low[2 * plan.n + 1] <= plan.script.path[plan.n][1] && plan.chain.high[2 * plan.n + 1] >= plan.script.path[plan.n][1]);
            }
        }
    }
}

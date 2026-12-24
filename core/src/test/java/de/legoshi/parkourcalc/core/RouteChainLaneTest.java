package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.routesearch.RouteGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteChainLaneTest {

    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int APART = 4;
    private static final int LAST = 3 * APART;
    private static final int POOR = 128;
    private static final int FINE = 60;
    private static final long LONGEST_NANOS = 30_000_000_000L;

    @Test
    public void aPoorFirstRouteDoesNotKeepTheLongSearchFromStarting() {
        assertTrue(shortestAfter(POOR) < POOR);
    }

    @Test
    public void aShortFirstRouteLeavesTheWayToTheOtherSearches() {
        assertEquals(FINE, shortestAfter(FINE));
    }

    private static int shortestAfter(int first) {
        FastWorld world = world();
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        sim.player().onGround = true;
        Checkpoint at = sim.saveCheckpoint();
        FastPlayer start = ((FastSimulator.State) at).player.copy();
        RouteGoal goal = new OnLast();
        WaveRoute build = new WaveRoute(world, at, goal, null, new InputRow());
        AtomicInteger known = new AtomicInteger(first);
        long began = System.nanoTime();
        new RouteChainLane(world, null, start, goal, build, 4, known::get, () -> null, () -> known.get() == first && System.nanoTime() - began < LONGEST_NANOS,
                (List<InputRow> rows) -> known.accumulateAndGet(rows.size(), Math::min)).run();
        return known.get();
    }

    private static FastWorld world() {
        FastWorld world = new FastWorld(-6, -6, -6, 8, 12, LAST + 8);
        for (int x = -6; x < 8; x++) {
            for (int z = -6; z < LAST + 8; z++) {
                for (int y = -6; y < 12; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        for (int z = 0; z <= LAST; z += APART) {
            world.set(0, 0, z, STONE);
        }
        return world;
    }

    private static final class OnLast implements RouteGoal {
        private final AABB region = new AABB(new Vec3dCore(-0.3, 1.0, LAST - 0.3), new Vec3dCore(1.3, 1.0, LAST + 1.3));

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && probe.position.y == region.min.y && probe.position.x >= region.min.x && probe.position.x <= region.max.x
                    && probe.position.z >= region.min.z && probe.position.z <= region.max.z;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }
}

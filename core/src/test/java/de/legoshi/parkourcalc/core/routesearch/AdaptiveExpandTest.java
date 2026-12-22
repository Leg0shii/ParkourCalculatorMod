package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AdaptiveExpandTest {

    private static FastWorld course() {
        FastWorld world = new FastWorld(-6, 0, -10, 18, 12, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = 0; x <= 2; x++) world.set(x, 0, 0, stone);
        for (int x = 6; x <= 7; x++) world.set(x, 0, 0, stone);
        world.set(9, 1, 0, stone);
        return world;
    }

    private static BlockGrid grid(final FastWorld world) {
        return new BlockGrid() {
            @Override
            public Kind kind(int x, int y, int z) {
                List<AABB> b = boxes(x, y, z);
                return b.isEmpty() ? Kind.OPEN : BlockGrid.classify(b, x, y, z);
            }

            @Override
            public List<AABB> boxes(int x, int y, int z) {
                BlockKind k = world.at(x, y, z);
                List<AABB> out = new ArrayList<AABB>();
                for (int i = 0; i < k.boxCount; i++) {
                    out.add(new AABB(new Vec3dCore(x + k.boxes[i * 6], y + k.boxes[i * 6 + 1], z + k.boxes[i * 6 + 2]),
                            new Vec3dCore(x + k.boxes[i * 6 + 3], y + k.boxes[i * 6 + 4], z + k.boxes[i * 6 + 5])));
                }
                return out;
            }
        };
    }

    private static FastSimulator simulator(FastWorld world) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        sim.player().onGround = true;
        return sim;
    }

    private static ConstraintGoal goal() {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 8.7, 10.3, true, true));
        rows.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        return new ConstraintGoal(rows, 2.0);
    }

    private static RouteSearch search(FastWorld world, boolean adaptive, int threads) {
        FastSimulator sim = simulator(world);
        ConstraintGoal goal = goal();
        RouteSearchConfig config = new RouteSearchConfig();
        config.beamWidth = 400;
        config.maxTicks = 80;
        config.holdTicks = new int[]{4, 8};
        config.adaptiveExpand = adaptive;
        config.field = DistanceField.build(grid(world), new Vec3dCore(0.5, 1.0, 0.5), goal.region(), 8, 4, new DistanceField.Costs());
        RouteSearch search = new RouteSearch(sim, sim.saveCheckpoint(), 0, new InputRow(), goal, config, RouteSearch.Patches.NONE);
        if (threads > 1) {
            List<Simulator> workers = new ArrayList<Simulator>();
            for (int k = 0; k < threads; k++) workers.add(simulator(world));
            search.setWorkers(workers);
        }
        return search;
    }

    private static String signature(List<InputRow> rows) {
        StringBuilder out = new StringBuilder();
        for (InputRow row : rows) {
            for (InputRow.Key k : InputRow.Key.ALL) out.append(row.isKeyActive(k) ? '1' : '0');
            out.append(row.getYaw()).append(';');
        }
        return out.toString();
    }

    @Test
    public void refiningOnlyThePickedMovesFindsARouteWithHalfTheTicks() {
        FastWorld world = course();
        RouteSearch full = search(world, false, 1);
        assertEquals(RouteSearch.Status.FOUND, full.run(60_000_000_000L));
        RouteSearch adaptive = search(world, true, 1);
        assertEquals(RouteSearch.Status.FOUND, adaptive.run(60_000_000_000L));
        assertTrue(adaptive.simTicks() + " of " + full.simTicks(), adaptive.simTicks() * 2 < full.simTicks());
        FastSimulator sim = simulator(world);
        WaveRoute wave = new WaveRoute(world, sim.saveCheckpoint(), goal(), null, new InputRow());
        assertTrue(wave.lands(adaptive.rows()));
    }

    @Test
    public void refiningGivesTheSameRouteOnAnyThreadCount() {
        FastWorld world = course();
        RouteSearch one = search(world, true, 1);
        assertEquals(RouteSearch.Status.FOUND, one.run(60_000_000_000L));
        RouteSearch three = search(world, true, 3);
        assertEquals(RouteSearch.Status.FOUND, three.run(60_000_000_000L));
        assertEquals(one.simTicks(), three.simTicks());
        assertEquals(signature(one.rows()), signature(three.rows()));
    }
}

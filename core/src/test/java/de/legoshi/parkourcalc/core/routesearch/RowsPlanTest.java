package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RowsPlanTest {

    private static final int IDLE = 3;

    private final FastWorld world = course();
    private final Checkpoint start = start(world);
    private final ConstraintGoal goal = goal();
    private final WaveRoute build = new WaveRoute(world, start, goal, null, new InputRow());
    private final List<List<InputRow>> routes = Collections.synchronizedList(new ArrayList<List<InputRow>>());

    private static FastWorld course() {
        FastWorld world = new FastWorld(-6, 0, -10, 24, 12, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = 0; x <= 2; x++) world.set(x, 0, 0, stone);
        world.set(6, 0, 0, stone);
        world.set(9, 1, 1, stone);
        return world;
    }

    private static Checkpoint start(FastWorld world) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        sim.player().onGround = true;
        return sim.saveCheckpoint();
    }

    private static ConstraintGoal goal() {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 8.7, 10.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 0.7, 2.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        return new ConstraintGoal(box, 2.0);
    }

    private FastPlayer origin() {
        return ((FastSimulator.State) start).player.copy();
    }

    private List<InputRow> shortestRoute() {
        PlanSearch.Config config = new PlanSearch.Config();
        PlanSearch.Result found = new PlanSearch(world, null, origin(), goal, config).run();
        assertTrue(found.found);
        return build.rows(found.keys, found.yaws);
    }

    private RowsPlan shorten(List<InputRow> old, boolean ownOrders) {
        RowsPlan.Config config = new RowsPlan.Config();
        config.ownOrders = ownOrders;
        config.onRoute = routes::add;
        RowsPlan plan = new RowsPlan(world, null, origin(), goal, build, config);
        plan.run(old);
        return plan;
    }

    private static List<InputRow> late(List<InputRow> rows) {
        List<InputRow> late = new ArrayList<InputRow>();
        for (int i = 0; i < IDLE; i++) late.add(new InputRow());
        late.addAll(rows);
        return late;
    }

    @Test
    public void takesTheIdleTicksOutOfTheOldRows() {
        List<InputRow> best = shortestRoute();
        List<InputRow> old = late(best);
        assertTrue(build.lands(old));
        shorten(old, true);
        assertFalse(routes.isEmpty());
        assertEquals(best.size(), routes.get(routes.size() - 1).size());
        for (List<InputRow> rows : routes) {
            assertTrue(rows.size() < old.size());
            assertTrue(build.lands(rows));
        }
    }

    @Test
    public void theBlocksOfTheOldRowsAloneAreEnough() {
        List<InputRow> best = shortestRoute();
        shorten(late(best), false);
        assertFalse(routes.isEmpty());
        assertEquals(best.size(), routes.get(routes.size() - 1).size());
    }

    @Test
    public void offersNothingWhenTheOldRowsAreTheShortest() {
        shorten(shortestRoute(), true);
        assertTrue(routes.isEmpty());
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class TailSearchTest {

    private static final class Outcome {
        final List<InputRow> rows;
        final long ticks;
        final int depth;
        final int published;
        final boolean lands;

        Outcome(List<InputRow> rows, long ticks, int depth, int published, boolean lands) {
            this.rows = rows;
            this.ticks = ticks;
            this.depth = depth;
            this.published = published;
            this.lands = lands;
        }
    }

    private static FastWorld course() {
        FastWorld world = new FastWorld(-6, 0, -10, 24, 12, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        for (int x = 0; x <= 2; x++) world.set(x, 0, 0, stone);
        world.set(6, 0, 0, stone);
        world.set(9, 1, 1, stone);
        return world;
    }

    private static Outcome search(double goalX, double goalZ, double goalY, int threads) {
        FastWorld world = course();
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        sim.player().onGround = true;
        Checkpoint start = sim.saveCheckpoint();
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, goalX - 0.3, goalX + 1.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, goalZ - 0.3, goalZ + 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, goalY));
        ConstraintGoal goal = new ConstraintGoal(box, goalY);
        RouteSearchConfig config = new RouteSearchConfig();
        config.useField = false;
        config.beamWidth = 60;
        RouteSearch beam = new RouteSearch(sim, start, 0, new InputRow(), goal, config, RouteSearch.Patches.NONE);
        beam.setWorkers(Collections.<Simulator>singletonList(new FastSimulator(new Movement189(world))));
        WaveRoute build = new WaveRoute(world, start, goal, null, new InputRow());
        final List<List<InputRow>> published = new ArrayList<List<InputRow>>();
        TailSearch.Config tails = new TailSearch.Config();
        tails.threads = threads;
        tails.onRoute = published::add;
        FastPlayer origin = ((FastSimulator.State) start).player.copy();
        TailSearch search = new TailSearch(beam, origin, world, null, goal, build, tails);
        while (beam.status() == RouteSearch.Status.RUNNING && beam.depth() < 40 && !search.aim()) beam.step(1L);
        search.close();
        List<InputRow> rows = search.best();
        return new Outcome(rows, search.ticks(), beam.depth(), published.size(), rows != null && build.lands(rows));
    }

    private static float[] yaws(List<InputRow> rows) {
        float[] out = new float[rows.size()];
        for (int i = 0; i < out.length; i++) {
            Float yaw = rows.get(i).getYaw();
            out[i] = yaw == null ? Float.NaN : yaw;
        }
        return out;
    }

    @Test
    public void aSingleJumpLandsFromTheStartStateAlone() {
        Outcome o = search(6, 0, 1.0, 1);
        assertNotNull(o.rows);
        assertTrue(o.lands);
        assertEquals(0, o.depth);
        assertTrue("published " + o.published, o.published > 0);
    }

    @Test
    public void twoJumpsLandTheSameWayOnAnyThreadCount() {
        Outcome one = search(9, 1, 2.0, 1);
        Outcome three = search(9, 1, 2.0, 3);
        assertNotNull(one.rows);
        assertTrue(one.lands);
        assertTrue(three.lands);
        assertEquals(one.ticks, three.ticks);
        assertEquals(one.rows.size(), three.rows.size());
        assertArrayEquals(yaws(one.rows), yaws(three.rows), 0.0F);
    }
}

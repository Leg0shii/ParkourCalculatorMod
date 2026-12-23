package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.Cell;
import de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.World;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteSearchTest {

    private static final long BUDGET = 20_000_000_000L;

    @Test
    public void jumpsOntoALedge() {
        World world = new World()
                .add(Cell.SOLID, -10, -1, -10, 20, 0, 10)
                .add(Cell.SOLID, 5, 0, -1, 7, 1, 1);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        ConstraintGoal goal = stand(5, 0, 0, 1.0);
        RouteSearch search = s.search(goal, new RouteSearchConfig());
        assertEquals(RouteSearch.Status.FOUND, search.run(BUDGET));
        List<InputRow> rows = search.rows();
        assertEquals(search.bestTicks(), rows.size());
        assertTrue(s.replayReaches(rows, goal));
        assertTrue(hasJump(rows));
    }

    @Test
    public void restsWhileAnotherSearchHasTheThreads() {
        World world = new World()
                .add(Cell.SOLID, -10, -1, -10, 20, 0, 10)
                .add(Cell.SOLID, 5, 0, -1, 7, 1, 1);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        RouteSearchConfig config = new RouteSearchConfig();
        boolean[] rests = {true};
        config.rests = () -> rests[0];
        RouteSearch search = s.search(stand(5, 0, 0, 1.0), config);
        for (int i = 0; i < 5; i++) {
            assertEquals(RouteSearch.Status.RUNNING, search.step(BUDGET));
        }
        assertEquals(0, search.expanded());
        rests[0] = false;
        assertEquals(RouteSearch.Status.FOUND, search.run(BUDGET));
    }

    @Test
    public void walksAroundAWall() {
        World world = new World()
                .add(Cell.SOLID, -10, -1, -10, 20, 0, 10)
                .add(Cell.SOLID, 3, 0, -5, 4, 3, 2);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        ConstraintGoal goal = stand(6, -1, 0, 0.0);
        RouteSearch search = s.search(goal, new RouteSearchConfig());
        assertEquals(RouteSearch.Status.FOUND, search.run(BUDGET));
        List<InputRow> rows = search.rows();
        assertTrue(s.replayReaches(rows, goal));
        assertTrue(s.maxZ(rows) >= 2.0);
    }

    @Test
    public void swimsUpOutOfAPool() {
        World world = new World()
                .add(Cell.SOLID, -10, -4, -10, 20, -3, 10)
                .add(Cell.WATER, 0, -3, -2, 4, 0, 2)
                .add(Cell.SOLID, 4, -3, -10, 20, 0, 10);
        Setup s = new Setup(world, new Vec3dCore(1.5, -3.0, 0.5));
        ConstraintGoal goal = stand(5, -1, 0, 0.0);
        RouteSearch search = s.search(goal, new RouteSearchConfig());
        assertEquals(RouteSearch.Status.FOUND, search.run(BUDGET));
        assertTrue(s.replayReaches(search.rows(), goal));
    }

    @Test
    public void theDistanceFieldLeadsAroundALongWallWithANarrowBeam() {
        World world = new World()
                .add(Cell.SOLID, -10, -1, -12, 20, 0, 12)
                .add(Cell.SOLID, 3, 0, -12, 4, 3, 7);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        ConstraintGoal goal = stand(6, -1, 0, 0.0);
        RouteSearchConfig config = new RouteSearchConfig();
        config.beamWidth = 12;
        config.maxTicks = 80;
        config.field = DistanceField.build(grid(world), new Vec3dCore(0.5, 0.0, 0.5), goal.region(), 8, 4,
                new DistanceField.Costs());
        RouteSearch search = s.search(goal, config);
        assertEquals(RouteSearch.Status.FOUND, search.run(BUDGET));
        assertTrue(s.replayReaches(search.rows(), goal));
        assertTrue(s.maxZ(search.rows()) >= 7.0);
    }

    @Test
    public void theLadderApproachCreepsToTheWallAndClimbsAVine() {
        RouteSearch search = vineSearch(24);
        assertEquals(RouteSearch.Status.FOUND, search.status());
        Setup s = new Setup(vineWorld(), VINE_START);
        assertTrue(s.replayReaches(search.rows(), stand(5, 3, -1, 3.0)));
        assertEquals(search.bestTicks(), search.rows().size());
        boolean sneaked = false;
        for (InputRow r : search.rows()) sneaked |= r.isKeyActive(InputRow.Key.SNEAK);
        assertTrue(sneaked);
    }

    @Test
    public void withoutTheLadderApproachTheBeamSlidesOffTheVine() {
        assertEquals(RouteSearch.Status.EXHAUSTED, vineSearch(0).status());
    }

    @Test
    public void workerThreadsFindTheSameRouteAsOneThread() {
        String one = describe(vineSearch(24, 0, 6));
        String many = describe(vineSearch(24, 4, 6));
        assertTrue(one.length() > 0);
        assertEquals(one, many);
    }

    @Test
    public void randomContinuationsReplayToTheGoal() {
        RouteSearch search = vineSearch(24, 3, 12);
        assertEquals(RouteSearch.Status.FOUND, search.status());
        Setup s = new Setup(vineWorld(), VINE_START);
        assertTrue(s.replayReaches(search.rows(), stand(5, 3, -1, 3.0)));
        assertEquals(search.bestTicks(), search.rows().size());
    }

    @Test
    public void archiveFindsTheSameRouteOnAnyThreadCount() {
        RouteSearch one = archiveSearch(0);
        RouteSearch many = archiveSearch(4);
        assertEquals(RouteSearch.Status.FOUND, one.status());
        assertEquals(describe(one), describe(many));
        Setup s = new Setup(vineWorld(), VINE_START);
        assertTrue(s.replayReaches(one.rows(), stand(5, 3, -1, 3.0)));
        assertEquals(one.bestTicks(), one.rows().size());
    }

    @Test
    public void archiveStopsAtItsEntryCap() {
        World world = new World()
                .add(Cell.SOLID, -10, -1, -12, 20, 0, 12)
                .add(Cell.SOLID, 3, 0, -12, 4, 3, 12);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        RouteSearchConfig config = new RouteSearchConfig();
        config.maxTicks = 80;
        config.archive = true;
        config.archiveMaxEntries = 2000;
        RouteSearch search = s.search(stand(6, -1, 0, 0.0), config);
        assertEquals(RouteSearch.Status.EXHAUSTED, search.run(BUDGET));
    }

    private static RouteSearch archiveSearch(int workers) {
        World world = vineWorld();
        Setup s = new Setup(world, VINE_START);
        ConstraintGoal goal = stand(5, 3, -1, 3.0);
        RouteSearchConfig config = new RouteSearchConfig();
        config.maxTicks = 80;
        config.ladderApproachTicks = 24;
        config.archive = true;
        config.archiveExtraRounds = 3;
        config.field = DistanceField.build(grid(world), VINE_START, goal.region(), 8, 8, new DistanceField.Costs());
        RouteSearch search = s.search(goal, config);
        if (workers > 0) {
            List<Simulator> sims = new ArrayList<Simulator>();
            for (int i = 0; i < workers; i++) sims.add(new MediumWorldFakeSimulator(world));
            search.setWorkers(sims);
        }
        search.run(BUDGET);
        return search;
    }

    @Test
    public void shortenerCutsAWeakRouteAndStaysOnTheGoal() {
        World world = vineWorld();
        Setup s = new Setup(world, VINE_START);
        ConstraintGoal goal = stand(5, 3, -1, 3.0);
        RouteSearchConfig weak = new RouteSearchConfig();
        weak.beamWidth = 2;
        weak.maxTicks = 80;
        weak.ladderApproachTicks = 24;
        weak.field = DistanceField.build(grid(world), VINE_START, goal.region(), 8, 8, new DistanceField.Costs());
        RouteSearch found = s.search(goal, weak);
        assertEquals(RouteSearch.Status.FOUND, found.run(BUDGET));
        List<InputRow> first = found.rows();
        List<InputRow> one = shorten(first, 0);
        List<InputRow> many = shorten(first, 4);
        assertTrue(one.size() < first.size());
        assertTrue(s.replayReaches(one, goal));
        assertEquals(describeRows(one), describeRows(many));
    }

    private static List<InputRow> shorten(List<InputRow> rows, final int workers) {
        final World world = vineWorld();
        final Setup s = new Setup(world, VINE_START);
        final ConstraintGoal goal = stand(5, 3, -1, 3.0);
        final DistanceField field = DistanceField.build(grid(world), VINE_START, goal.region(), 8, 8, new DistanceField.Costs());
        RouteShortener shortener = new RouteShortener(s.sim, s.start, 0, RouteSearch.Patches.NONE, () -> {
            RouteSearchConfig c = new RouteSearchConfig();
            c.beamWidth = 4;
            c.ladderApproachTicks = 24;
            c.field = field;
            return c;
        }, (cp, row, c) -> {
            RouteSearch rs = new RouteSearch(s.sim, cp, row, new InputRow(), goal, c, RouteSearch.Patches.NONE);
            if (workers > 0) {
                List<Simulator> sims = new ArrayList<Simulator>();
                for (int i = 0; i < workers; i++) sims.add(new MediumWorldFakeSimulator(world));
                rs.setWorkers(sims);
            }
            return rs;
        }).suffix(8, 8, 3).variant(c -> c.spreadCell = 0.25);
        return shortener.shorten(rows, BUDGET);
    }

    private static String describeRows(List<InputRow> rows) {
        StringBuilder out = new StringBuilder();
        for (InputRow r : rows) {
            for (InputRow.Key k : InputRow.Key.ALL) {
                if (r.isKeyActive(k)) out.append(k.name()).append(' ');
            }
            out.append(r.getYaw()).append('|');
        }
        return out.toString();
    }

    private static String describe(RouteSearch search) {
        StringBuilder out = new StringBuilder();
        for (InputRow r : search.rows()) {
            for (InputRow.Key k : InputRow.Key.ALL) {
                if (r.isKeyActive(k)) out.append(k.name()).append(' ');
            }
            out.append(r.getYaw()).append('|');
        }
        return out.toString();
    }

    private static final Vec3dCore VINE_START = new Vec3dCore(5.5, -0.5, 0.95);

    private static RouteSearch vineSearch(int approachTicks) {
        return vineSearch(approachTicks, 0, 0);
    }

    private static RouteSearch vineSearch(int approachTicks, int workers, int random) {
        World world = vineWorld();
        Setup s = new Setup(world, VINE_START);
        ConstraintGoal goal = stand(5, 3, -1, 3.0);
        RouteSearchConfig config = new RouteSearchConfig();
        config.beamWidth = 8;
        config.maxTicks = 80;
        config.ladderApproachTicks = approachTicks;
        config.randomContinuations = random;
        config.field = DistanceField.build(grid(world), VINE_START, goal.region(), 8, 8, new DistanceField.Costs());
        RouteSearch search = s.search(goal, config);
        if (workers > 0) {
            List<Simulator> sims = new ArrayList<Simulator>();
            for (int i = 0; i < workers; i++) sims.add(new MediumWorldFakeSimulator(world));
            search.setWorkers(sims);
        }
        search.run(BUDGET);
        return search;
    }

    private static World vineWorld() {
        return new World()
                .add(Cell.SOLID, 0, -1, 2, 3, 0, 8)
                .add(Cell.SOLID, -2, -8, -3, 10, 3, 0)
                .add(Cell.LADDER, 5, -1, 0, 6, 3, 1);
    }

    @Test
    public void withoutTheFieldTheNarrowBeamStaysAtTheWall() {
        World world = new World()
                .add(Cell.SOLID, -10, -1, -12, 20, 0, 12)
                .add(Cell.SOLID, 3, 0, -12, 4, 3, 7);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        RouteSearchConfig config = new RouteSearchConfig();
        config.beamWidth = 12;
        config.maxTicks = 80;
        RouteSearch search = s.search(stand(6, -1, 0, 0.0), config);
        assertEquals(RouteSearch.Status.EXHAUSTED, search.run(BUDGET));
    }

    @Test
    public void heldMovesReplayToTheGoal() {
        World world = new World()
                .add(Cell.SOLID, -10, -1, -10, 20, 0, 10)
                .add(Cell.SOLID, 5, 0, -1, 7, 1, 1);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        ConstraintGoal goal = stand(5, 0, 0, 1.0);
        RouteSearchConfig config = new RouteSearchConfig();
        config.holdTicks = new int[]{4, 8};
        RouteSearch search = s.search(goal, config);
        assertEquals(RouteSearch.Status.FOUND, search.run(BUDGET));
        List<InputRow> rows = search.rows();
        assertEquals(search.bestTicks(), rows.size());
        assertTrue(s.replayReaches(rows, goal));
    }

    @Test
    public void aHeldMoveAloneReachesAFarGoal() {
        World world = new World().add(Cell.SOLID, -10, -1, -10, 40, 0, 10);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        ConstraintGoal goal = stand(6, -1, 0, 0.0);
        RouteSearchConfig config = new RouteSearchConfig();
        config.holdTicks = new int[]{8};
        config.beamWidth = 1;
        RouteSearch search = s.search(goal, config);
        assertEquals(RouteSearch.Status.FOUND, search.run(BUDGET));
        assertTrue(s.replayReaches(search.rows(), goal));
        assertEquals(search.bestTicks(), search.rows().size());
    }

    @Test
    public void tickLimitEndsTheSearchWithoutARoute() {
        World world = new World()
                .add(Cell.SOLID, -10, -1, -10, 20, 0, 10)
                .add(Cell.SOLID, 5, 0, -1, 7, 1, 1);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        RouteSearchConfig config = new RouteSearchConfig();
        config.maxTicks = 4;
        RouteSearch search = s.search(stand(5, 0, 0, 1.0), config);
        assertEquals(RouteSearch.Status.EXHAUSTED, search.run(BUDGET));
        assertTrue(search.rows().isEmpty());
        assertEquals(-1, search.bestTicks());
    }

    @Test
    public void sameInputsGiveTheSameRoute() {
        World world = new World()
                .add(Cell.SOLID, -10, -1, -10, 20, 0, 10)
                .add(Cell.SOLID, 3, 0, -5, 4, 3, 2);
        Setup a = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        Setup b = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        RouteSearch first = a.search(stand(6, -1, 0, 0.0), narrow());
        RouteSearch second = b.search(stand(6, -1, 0, 0.0), narrow());
        first.run(BUDGET);
        second.step(1_000_000L);
        second.run(BUDGET);
        assertFalse(first.rows().isEmpty());
        assertEquals(describe(first.rows()), describe(second.rows()));
        assertEquals(first.expanded(), second.expanded());
    }

    @Test
    public void startOnTheGoalNeedsNoRows() {
        World world = new World().add(Cell.SOLID, -10, -1, -10, 20, 0, 10);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        RouteSearch search = s.search(stand(0, -1, 0, 0.0), new RouteSearchConfig());
        assertEquals(RouteSearch.Status.FOUND, search.status());
        assertTrue(search.rows().isEmpty());
    }

    @Test
    public void goalNeedsGroundInsideTheConstraints() {
        ConstraintGoal goal = stand(2, 0, 0, 1.0);
        assertTrue(goal.reached(probe(2.5, 1.0, 0.5, true)));
        assertTrue(goal.reached(probe(2.05, 1.0, 0.5, true)));
        assertFalse(goal.reached(probe(2.5, 1.0, 0.5, false)));
        assertFalse(goal.reached(probe(1.95, 1.0, 0.5, true)));
    }

    @Test
    public void heightRulesOutAFloorBelowTheBox() {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 2, 6, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, 0, 1, false, false));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 0.0));
        ConstraintGoal goal = new ConstraintGoal(rows);
        assertTrue(goal.reached(probe(4.5, 0.0, 0.5, true)));
        assertFalse(goal.reached(probe(3.0, -3.0, 0.5, true)));
        assertEquals(0.0, goal.region().min.y, 0.0);
        assertEquals(0.0, goal.region().max.y, 0.0);
    }

    @Test
    public void jumpsOverAPitInsideTheBoxInsteadOfFallingIn() {
        World world = new World()
                .add(Cell.SOLID, -10, -4, -10, 20, -3, 10)
                .add(Cell.SOLID, -10, -3, -10, 2, 0, 10)
                .add(Cell.SOLID, 4, -3, -10, 20, 0, 10);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, 2, 6, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, 0, 1, false, false));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 0.0));
        ConstraintGoal goal = new ConstraintGoal(rows);
        RouteSearch search = s.search(goal, new RouteSearchConfig());
        assertEquals(RouteSearch.Status.FOUND, search.run(BUDGET));
        assertTrue(s.replayReaches(search.rows(), goal));
        assertTrue(s.minY(search.rows()) > -1.0);
    }

    @Test
    public void oneSidedGoalNeedsNoBlock() {
        World world = new World().add(Cell.SOLID, -10, -1, -10, 20, 0, 10);
        Setup s = new Setup(world, new Vec3dCore(0.5, 0.0, 0.5));
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.scalar(Constraint.Field.X, Constraint.Op.GE, 4.0));
        rows.add(Constraint.scalar(Constraint.Field.Z, Constraint.Op.LT, 0.0));
        ConstraintGoal goal = new ConstraintGoal(rows);
        RouteSearch search = s.search(goal, new RouteSearchConfig());
        assertEquals(RouteSearch.Status.FOUND, search.run(BUDGET));
        assertTrue(s.replayReaches(search.rows(), goal));
    }

    @Test
    public void onlyAbsolutePositionsCount() {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.scalar(Constraint.Field.F, Constraint.Op.EQ, 0.0));
        rows.add(Constraint.scalar(Constraint.Field.DX, Constraint.Op.GT, 0.1));
        assertTrue(new ConstraintGoal(rows).isEmpty());
        Constraint off = Constraint.scalar(Constraint.Field.X, Constraint.Op.GT, 0.0);
        off.setEnabled(false);
        rows.add(off);
        assertTrue(new ConstraintGoal(rows).isEmpty());
        rows.add(Constraint.scalar(Constraint.Field.Z, Constraint.Op.GT, 0.0));
        assertEquals(1, new ConstraintGoal(rows).constraints().size());
    }

    @Test
    public void wrapsTurnsIntoHalfACircle() {
        assertEquals(-170.0, RouteSearch.wrapDegrees(190.0), 1e-9);
        assertEquals(170.0, RouteSearch.wrapDegrees(-190.0), 1e-9);
        assertEquals(-180.0, RouteSearch.wrapDegrees(180.0), 1e-9);
        assertEquals(10.0, RouteSearch.wrapDegrees(730.0), 1e-9);
    }

    private static RouteSearchConfig narrow() {
        RouteSearchConfig config = new RouteSearchConfig();
        config.beamWidth = 150;
        return config;
    }

    private static BlockGrid grid(final World world) {
        return (x, y, z) -> {
            if (world.solidAt(x + 0.5, y + 0.5, z + 0.5)) return BlockGrid.Kind.SOLID;
            if (world.ladderAt(x + 0.5, y + 0.5, z + 0.5)) return BlockGrid.Kind.CLIMB;
            if (world.statesAt(x + 0.5, y + 0.5, z + 0.5).contains(Cell.WATER)) return BlockGrid.Kind.WATER;
            return BlockGrid.Kind.OPEN;
        };
    }

    private static ConstraintGoal stand(int x, int y, int z, double top) {
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, x, x + 1, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, z, z + 1, false, false));
        return new ConstraintGoal(rows, top);
    }

    private static RouteProbe probe(double x, double y, double z, boolean ground) {
        return new RouteProbe(new Vec3dCore(x, y, z), Vec3dCore.ZERO, ground, false, false, false, null, 0f);
    }

    private static boolean hasJump(List<InputRow> rows) {
        for (InputRow r : rows) {
            if (r.isKeyActive(InputRow.Key.JUMP)) return true;
        }
        return false;
    }

    private static String describe(List<InputRow> rows) {
        StringBuilder sb = new StringBuilder();
        for (InputRow r : rows) {
            for (InputRow.Key k : InputRow.Key.ALL) {
                if (r.isKeyActive(k)) sb.append(k.name()).append(' ');
            }
            sb.append(r.getYaw()).append('|');
        }
        return sb.toString();
    }

    private static final class Setup {
        final MediumWorldFakeSimulator sim;
        final Checkpoint start;

        Setup(World world, Vec3dCore pos) {
            sim = new MediumWorldFakeSimulator(world);
            sim.setStartPosition(pos);
            sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
            sim.setStartYaw(-90f);
            sim.resetToStart();
            start = sim.saveCheckpoint();
        }

        RouteSearch search(RouteGoal goal, RouteSearchConfig config) {
            return new RouteSearch(sim, start, 0, new InputRow(), goal, config, RouteSearch.Patches.NONE);
        }

        boolean replayReaches(List<InputRow> rows, RouteGoal goal) {
            sim.restoreCheckpoint(start);
            for (InputRow r : rows) {
                sim.applyInput(r);
                sim.tick();
            }
            return goal.reached(RouteProbe.read(sim));
        }

        double minY(List<InputRow> rows) {
            sim.restoreCheckpoint(start);
            double min = Double.MAX_VALUE;
            for (InputRow r : rows) {
                sim.applyInput(r);
                sim.tick();
                min = Math.min(min, sim.getCurrentPosition().y);
            }
            return min;
        }

        double maxZ(List<InputRow> rows) {
            sim.restoreCheckpoint(start);
            double max = -Double.MAX_VALUE;
            for (InputRow r : rows) {
                sim.applyInput(r);
                sim.tick();
                max = Math.max(max, sim.getCurrentPosition().z);
            }
            return max;
        }
    }
}

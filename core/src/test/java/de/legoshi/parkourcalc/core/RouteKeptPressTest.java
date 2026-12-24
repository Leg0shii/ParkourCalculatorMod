package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.ExactVerdict;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteKeptPressTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int LEAD = 4;
    private static final long STUCK_MILLIS = 60_000L;

    @ClassRule
    public static final TemporaryFolder FOLDER = new TemporaryFolder();
    private static RouteStore known;
    private static List<InputRow> first;

    private static final class Rig {
        final InputData inputs = new InputData();
        final AngleSolverState state = new AngleSolverState();
        final FastWorld world = new FastWorld(-12, -10, -12, 30, 20, 12);
        final FastSimulator game;
        final RouteSearchController controller;

        Rig(RouteStore store, List<InputRow> before) {
            for (int x = -10; x <= 28; x++) {
                for (int z = -8; z <= 8; z++) if (x < 5 || x > 7) world.set(x, -1, z, STONE);
            }
            game = new FastSimulator(Movement189.on(world));
            game.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
            game.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
            game.setStartYaw(-90.0F);
            game.resetToStart();
            for (InputRow row : before) inputs.getRows().add(row.copy());
            controller = new RouteSearchController(inputs, state, game, new ArrayWorldAccess(world, game), this::checkpointAt, () -> { }, t -> { });
            controller.setFastThreads(2);
            controller.setKept(store);
            controller.addEnd();
            state.setFootprint(controller.endIndex(), 9.0, 10.0, 0.0, 1.0, 0.0);
        }

        Checkpoint checkpointAt(int index) {
            game.resetToStart();
            for (int i = 0; i < index; i++) {
                game.applyInput(inputs.get(i));
                game.tick();
            }
            return game.saveCheckpoint();
        }

        List<InputRow> press() {
            int from = controller.endIndex();
            controller.search();
            long until = System.currentTimeMillis() + STUCK_MILLIS;
            while (System.currentTimeMillis() < until && (controller.isRunning() || controller.keeper().busy())) {
                controller.poll();
                Thread.yield();
            }
            controller.poll();
            assertFalse(controller.isRunning());
            assertEquals(controller.failure(), RouteSearchController.Phase.FOUND, controller.phase());
            assertEquals(from, controller.insertedAt());
            List<InputRow> out = new ArrayList<InputRow>();
            for (InputRow row : inputs.getRows().subList(from, inputs.size() - 1)) out.add(row.copy());
            Vec3dCore end = at(inputs.size() - 1);
            assertTrue(end.toString(), end.x > 8.7 && end.x < 10.3 && end.y == 0.0);
            return out;
        }

        void undo(int rows) {
            while (inputs.size() > rows) inputs.getRows().remove(inputs.size() - 1);
            state.clearConstraintsInRange(0, rows + 1);
            controller.onDocumentReplaced();
            controller.addEnd();
            state.setFootprint(controller.endIndex(), 9.0, 10.0, 0.0, 1.0, 0.0);
        }

        Vec3dCore at(int row) {
            checkpointAt(row);
            return game.getCurrentPosition();
        }
    }

    private static List<InputRow> idle(int count) {
        List<InputRow> out = new ArrayList<InputRow>();
        for (int i = 0; i < count; i++) out.add(new InputRow());
        return out;
    }

    private static void same(List<InputRow> a, List<InputRow> b) {
        assertEquals(a.size(), b.size());
        assertEquals(a.size(), new RouteJoint.Written(a).untouchedBefore(b, b.size()));
    }

    private static Path folder() throws IOException {
        return FOLDER.getRoot().toPath();
    }

    @BeforeClass
    public static void oneSearch() throws Exception {
        known = new RouteStore(folder(), "a");
        known.openNow();
        Rig rig = new Rig(known, idle(LEAD));
        first = rig.press();
        assertNotEquals(RouteKeptRun.SOURCE, rig.controller.liveSource());
        for (int i = 0; i < 500 && known.size() == 0; i++) Thread.sleep(10L);
        assertEquals(1, known.size());
        Thread.sleep(200L);
    }

    @Test
    public void theSecondPressShowsTheKeptRoute() {
        Rig rig = new Rig(known, idle(LEAD));
        same(first, rig.press());
        assertEquals(RouteKeptRun.SOURCE, rig.controller.liveSource());
    }

    @Test
    public void pressingAgainAfterAKnownRouteSearchesOnFromIt() {
        Rig rig = new Rig(known, idle(LEAD));
        rig.press();
        assertEquals(RouteKeptRun.SOURCE, rig.controller.liveSource());
        rig.undo(LEAD);
        assertTrue(rig.press().size() <= first.size());
        assertNotEquals(RouteKeptRun.SOURCE, rig.controller.liveSource());
    }

    @Test
    public void aFreshGameReadsItFromTheFile() throws Exception {
        RouteStore again = new RouteStore(folder(), "a");
        again.openNow();
        Rig rig = new Rig(again, idle(LEAD));
        same(first, rig.press());
        assertEquals(RouteKeptRun.SOURCE, rig.controller.liveSource());
    }

    @Test
    public void aStartOnTheRouteGetsItsRest() {
        int along = 5;
        List<InputRow> before = idle(LEAD);
        before.addAll(first.subList(0, along));
        Rig rig = new Rig(known, before);
        same(first.subList(along, first.size()), rig.press());
        assertEquals(RouteKeptRun.SOURCE, rig.controller.liveSource());
    }

    @Test
    public void aChangedRowBeforeTheStartBendsTheKnownRoute() {
        List<InputRow> before = idle(LEAD);
        before.get(LEAD - 1).setKeyActive(InputRow.Key.A, true);
        Rig rig = new Rig(known, before);
        List<InputRow> bent = rig.press();
        assertEquals(RouteNearRun.SOURCE, rig.controller.liveSource());
        assertTrue(bent.size() <= first.size());
    }

    @Test
    public void aBlockInTheWayStartsASearch() {
        Rig rig = new Rig(known, idle(LEAD));
        for (int z = -8; z <= 8; z++) rig.world.set(4, 0, z, STONE);
        rig.press();
        assertNotEquals(RouteKeptRun.SOURCE, rig.controller.liveSource());
        assertNotEquals(RouteNearRun.SOURCE, rig.controller.liveSource());
    }

    @Test
    public void anotherBuildSearchesAgain() throws Exception {
        RouteStore other = new RouteStore(folder(), "b");
        other.openNow();
        Rig rig = new Rig(other, idle(LEAD));
        rig.press();
        assertNotEquals(RouteKeptRun.SOURCE, rig.controller.liveSource());
    }

    private static final class Told implements RouteRun {
        final List<InputRow> rows;
        final int first;
        final boolean proven;
        boolean told;

        Told(List<InputRow> rows, int first, boolean proven) {
            this.rows = rows;
            this.first = first;
            this.proven = proven;
        }

        @Override
        public RouteHelperWire.State state() {
            RouteHelperWire.State s = new RouteHelperWire.State();
            s.over = true;
            s.done = true;
            s.verdict = new ExactVerdict(ExactVerdict.State.SETTLED, rows.size(), proven ? rows.size() - 1 : 0, "", 0.0);
            return s;
        }

        @Override
        public boolean broken() {
            return false;
        }

        @Override
        public RouteHelperWire.Route take() {
            if (told) return null;
            told = true;
            RouteHelperWire.Route r = new RouteHelperWire.Route();
            r.first = first;
            r.rows = rows;
            return r;
        }

        @Override
        public void stop() {
        }

        @Override
        public void forget() {
        }
    }

    private static String pressAfterLooking(boolean proven, String name) throws Exception {
        RouteStore store = new RouteStore(null, name);
        Rig rig = new Rig(store, idle(LEAD));
        RouteKeeper.Ask ask = rig.controller.endAsk();
        RouteBefore look = new RouteBefore(new ArrayWorldAccess(rig.world, rig.game), new RouteCrew(), rig.controller.keeper(), 300);
        look.begin(ask, null, known -> new Told(first, ask.first, proven));
        look.poll();
        assertFalse(look.running());
        for (int i = 0; i < 500 && (store.size() == 0 || proven && !rig.controller.keeper().knows(ask)); i++) Thread.sleep(10L);
        assertEquals(1, store.size());
        assertEquals(proven, rig.controller.keeper().knows(ask));
        assertEquals(first.size(), rig.press().size());
        return rig.controller.liveSource();
    }

    @Test
    public void aRouteProvenBeforeThePressIsShownAtOnce() throws Exception {
        assertEquals(RouteKeptRun.SOURCE, pressAfterLooking(true, "c"));
    }

    @Test
    public void anUnprovenRouteFoundBeforeThePressStartsTheSearch() throws Exception {
        assertNotEquals(RouteKeptRun.SOURCE, pressAfterLooking(false, "d"));
    }

    @Test
    public void theSearchBeforeThePressEndsAtItsShareAndNeverStartsAgain() {
        Rig rig = new Rig(new RouteStore(null, "a"), idle(LEAD));
        RouteKeeper.Ask ask = rig.controller.endAsk();
        RouteBefore look = new RouteBefore(new ArrayWorldAccess(rig.world, rig.game), new RouteCrew(), rig.controller.keeper(), 300);
        RouteHelperWire.State state = new RouteHelperWire.State();
        boolean[] forgotten = new boolean[1];
        look.begin(ask, null, known -> new RouteRun() {
            @Override
            public RouteHelperWire.State state() {
                return state;
            }

            @Override
            public boolean broken() {
                return false;
            }

            @Override
            public RouteHelperWire.Route take() {
                return null;
            }

            @Override
            public void stop() {
            }

            @Override
            public void forget() {
                forgotten[0] = true;
            }
        });
        state.coreSeconds = RouteBefore.MOST_CORE - 1.0;
        look.poll();
        assertTrue(look.running());
        state.coreSeconds = RouteBefore.MOST_CORE + 1.0;
        look.poll();
        assertFalse(look.running());
        assertTrue(forgotten[0]);
        assertTrue(look.had(rig.controller.endAsk()));
        Rig moved = new Rig(new RouteStore(null, "a"), idle(LEAD + 1));
        moved.game.setStartPosition(new Vec3dCore(0.7, 0.0, 0.5));
        RouteKeeper.Ask other = moved.controller.endAsk();
        assertNotEquals(ask.start, other.start);
        assertEquals(ask.goal, other.goal);
        assertTrue(look.had(other));
        assertFalse(new RouteBefore(new ArrayWorldAccess(rig.world, rig.game), new RouteCrew(), rig.controller.keeper(), 300).had(other));
    }

    private static String pressWithGoal(double minX, double maxX) {
        Rig rig = new Rig(new RouteStore(null, "a"), idle(LEAD));
        for (RouteKept k : known.near(new Vec3dCore(0.5, 0.0, 0.5), RouteKept.region(rig.controller.endAsk().where.region()), rig.controller.endAsk().rules, 1.0, 4)) rig.controller.keeper().store().keep(k);
        rig.state.setFootprint(rig.controller.endIndex(), minX, maxX, 0.0, 1.0, 0.0);
        assertEquals(first.size(), rig.press().size());
        return rig.controller.liveSource();
    }

    @Test
    public void aTighterGoalBendsTheKnownRoute() {
        assertEquals(RouteNearRun.SOURCE, pressWithGoal(9.05, 9.95));
    }

    @Test
    public void aWiderGoalIsSearched() {
        assertNotEquals(RouteNearRun.SOURCE, pressWithGoal(8.95, 10.05));
    }

    @Test
    public void aRouteIsCalmedOutsideAsInTheGame() throws Exception {
        Rig rig = new Rig(new RouteStore(null, "a"), idle(LEAD));
        RouteKeeper.Ask ask = rig.controller.endAsk();
        RouteWay here = RouteWay.read(ask, new ArrayWorldAccess(rig.world, rig.game), 300);
        byte[] sent = RouteHelperWire.pack(RouteCalmJob.job(ask, here.base, first, true));
        RouteCalmJob job = RouteCalmJob.read(new DataInputStream(new ByteArrayInputStream(sent)));
        DataInputStream back = new DataInputStream(new ByteArrayInputStream(job.work(5)));
        assertEquals(5, back.readInt());
        RouteCalmJob.Answer answer = RouteCalmJob.answer(back);
        assertEquals(here.build.rank(first), answer.before, 0.0);
        assertTrue(answer.after <= answer.before);
        assertEquals(first.size(), answer.rows.size());
        assertTrue(here.build.lands(answer.rows));
        assertEquals(answer.after, here.build.rank(answer.rows), 0.0);
    }

    @Test
    public void aStoppedCalmingAnswersWithNothing() throws Exception {
        Rig rig = new Rig(new RouteStore(null, "a"), idle(LEAD));
        RouteKeeper.Ask ask = rig.controller.endAsk();
        RouteWay here = RouteWay.read(ask, new ArrayWorldAccess(rig.world, rig.game), 300);
        RouteCalmJob job = RouteCalmJob.read(new DataInputStream(new ByteArrayInputStream(RouteHelperWire.pack(RouteCalmJob.job(ask, here.base, first, false)))));
        job.stop();
        DataInputStream back = new DataInputStream(new ByteArrayInputStream(job.work(6)));
        assertEquals(6, back.readInt());
        assertNull(RouteCalmJob.answer(back));
    }
}

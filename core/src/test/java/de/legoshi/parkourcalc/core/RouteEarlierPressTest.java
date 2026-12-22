package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteEarlier;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class RouteEarlierPressTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final long STUCK_MILLIS = 20_000L;

    private final FastWorld world = new FastWorld(-20, -10, -20, 40, 30, 20);
    private final FastSimulator game = new FastSimulator(new Movement189(world.copy()));
    private final List<InputRow> rows = new ArrayList<InputRow>();
    private final List<RouteEarlier.Offer> offers = Collections.synchronizedList(new ArrayList<RouteEarlier.Offer>());
    private final Snapshots mc = new Snapshots();
    private ConstraintGoal goal;
    private RouteSearch.Patches patches = RouteSearch.Patches.NONE;
    private int firstCheckpoint;
    private RouteEarlierPress press;

    @Before
    public void aCourseOfTwoJumps() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 8.7, 10.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 0.7, 2.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        goal = new ConstraintGoal(box, 2.0);
        press = new RouteEarlierPress(mc, game, this::checkpointAt);
        press.calms = false;
    }

    @After
    public void endsItsThread() {
        press.stop();
        await();
    }

    private Checkpoint checkpointAt(int row) {
        return row < firstCheckpoint ? null : new FastSimulator.State(after(rows.subList(0, row)));
    }

    private FastPlayer after(List<InputRow> played) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        sim.resetToStart();
        for (int i = 0; i < played.size(); i++) {
            Movement189 movement = new Movement189(patched(world.copy(), patches.at(i)));
            FastSimulator step = new FastSimulator(movement);
            step.restoreCheckpoint(sim.saveCheckpoint());
            step.applyInput(played.get(i));
            step.tick();
            sim.restoreCheckpoint(step.saveCheckpoint());
        }
        return sim.player();
    }

    private static FastWorld patched(FastWorld out, List<BlockPatch> list) {
        for (BlockPatch p : list) {
            if (out.contains(p.x, p.y, p.z)) {
                out.set(p.x, p.y, p.z, p.block.equals("minecraft:stone") ? STONE : AIR);
            }
        }
        return out;
    }

    private static List<InputRow> rowsOf(int[] keys, float[] yaws) {
        List<InputRow> out = new ArrayList<InputRow>();
        for (int i = 0; i < keys.length; i++) {
            InputRow row = new InputRow();
            row.setYawLocked(true);
            row.setYaw(yaws[i]);
            row.setKeyActive(InputRow.Key.W, (keys[i] & FastMovement.W) != 0);
            row.setKeyActive(InputRow.Key.S, (keys[i] & FastMovement.S) != 0);
            row.setKeyActive(InputRow.Key.A, (keys[i] & FastMovement.A) != 0);
            row.setKeyActive(InputRow.Key.D, (keys[i] & FastMovement.D) != 0);
            row.setKeyActive(InputRow.Key.JUMP, (keys[i] & FastMovement.JUMP) != 0);
            row.setKeyActive(InputRow.Key.SNEAK, (keys[i] & FastMovement.SNEAK) != 0);
            row.setKeyActive(InputRow.Key.SPRINT, (keys[i] & FastMovement.SPRINT) != 0);
            out.add(row);
        }
        return out;
    }

    private int idleThenRoute(int idle) {
        for (int i = 0; i < idle; i++) {
            rows.add(new InputRow());
        }
        PlanSearch.Result r = new PlanSearch(world, null, after(rows), goal, new PlanSearch.Config()).run();
        assertTrue(r.note, r.found);
        rows.addAll(rowsOf(r.keys, r.yaws));
        assertTrue(goal.reached(probe(after(rows))));
        return r.ticks;
    }

    private static RouteProbe probe(FastPlayer p) {
        FastSimulator sim = new FastSimulator(new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)));
        sim.restoreCheckpoint(new FastSimulator.State(p));
        return RouteProbe.read(sim);
    }

    private void start(int routeRow, int routeTicks) {
        press.start(rows, routeRow, routeTicks, goal, patches, 2, offers::add);
    }

    private void await() {
        long until = System.currentTimeMillis() + STUCK_MILLIS;
        while (press.running() && System.currentTimeMillis() < until) {
            try {
                Thread.sleep(2L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        assertFalse(press.note(), press.running());
    }

    private void assertLands(RouteEarlier.Offer offer, int routeRow) {
        List<InputRow> joined = new ArrayList<InputRow>(rows.subList(0, routeRow - offer.rowsBack));
        joined.addAll(rowsOf(offer.keys, offer.yaws));
        assertEquals(rows.size() - offer.sooner, joined.size());
        assertTrue(offer.toString(), goal.reached(probe(after(joined))));
    }

    @Test
    public void nothingRunsWithoutOlderRows() {
        int ticks = idleThenRoute(0);
        start(0, ticks);
        assertFalse(press.running());
        assertEquals("no older rows", press.note());
        firstCheckpoint = 5;
        start(5, ticks - 5);
        assertFalse(press.running());
        assertEquals("no older rows", press.note());
        firstCheckpoint = 0;
        start(5, ticks);
        assertFalse(press.running());
        assertEquals("no route in the rows", press.note());
        assertEquals(0, mc.taken);
        press.stop();
        assertFalse(press.running());
    }

    @Test
    public void theNoteNamesTheRowTheOfferStartsAt() {
        int ticks = idleThenRoute(8);
        start(8, ticks);
        await();
        assertFalse(press.note(), offers.isEmpty());
        for (RouteEarlier.Offer o : offers) {
            assertLands(o, 8);
        }
        RouteEarlier.Offer last = offers.get(offers.size() - 1);
        assertEquals("arrives " + last.sooner + (last.sooner == 1 ? " tick" : " ticks") + " sooner when it starts at row " + (8 - last.rowsBack + 1), press.note());
    }

    @Test
    public void theRowsOfTheOfferLandInTheGoal() {
        int ticks = idleThenRoute(8);
        start(8, ticks);
        await();
        List<InputRow> joined = new ArrayList<InputRow>(rows.subList(0, press.startRow()));
        joined.addAll(press.rows());
        assertTrue(joined.size() < rows.size());
        assertTrue(goal.reached(probe(after(joined))));
    }

    @Test
    public void rowsUpToAClickStayAsTheyAre() {
        int ticks = idleThenRoute(12);
        rows.get(4).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
        start(12, ticks);
        await();
        assertFalse(press.note(), offers.isEmpty());
        for (RouteEarlier.Offer o : offers) {
            assertTrue(o.toString(), 12 - o.rowsBack >= 5);
        }
    }

    @Test
    public void aNewPressSilencesTheOldOne() {
        int ticks = idleThenRoute(8);
        List<RouteEarlier.Offer> late = Collections.synchronizedList(new ArrayList<RouteEarlier.Offer>());
        press.start(rows, 8, ticks, goal, patches, 2, late::add);
        int before = late.size();
        press.start(rows, 0, ticks, goal, patches, 2, offers::add);
        int allowed = late.size();
        try {
            Thread.sleep(300L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertTrue(before <= allowed);
        assertEquals(allowed, late.size(), 1);
        assertFalse(press.note().startsWith("arrives"));
        assertEquals(-1, press.startRow());
    }

    @Test
    public void theOfferedRowsAreNoRougherThanTheFoundOnes() {
        press.calms = true;
        press.quickCalm = true;
        int ticks = idleThenRoute(8);
        start(8, ticks);
        await();
        RouteEarlier.Offer best = offers.get(offers.size() - 1);
        assertEquals(best.keys.length, press.rows().size());
        List<InputRow> raw = new ArrayList<InputRow>(rows.subList(0, press.startRow()));
        raw.addAll(rowsOf(best.keys, best.yaws));
        List<InputRow> calm = new ArrayList<InputRow>(rows.subList(0, press.startRow()));
        calm.addAll(press.rows());
        assertTrue(goal.reached(probe(after(calm))));
        assertTrue(turned(calm) <= turned(raw) + 1.0e-3);
    }

    private double turned(List<InputRow> played) {
        double sum = 0.0;
        float before = after(played.subList(0, 0)).yaw;
        for (int i = 1; i <= played.size(); i++) {
            float yaw = after(played.subList(0, i)).yaw;
            sum += Math.abs(yaw - before);
            before = yaw;
        }
        return sum;
    }

    @Test
    public void rowsAndBlocksKeepTheirPlaceBehindTheFirstCheckpoint() {
        firstCheckpoint = 3;
        int ticks = idleThenRoute(14);
        int leaves = 0;
        for (int i = 14; i < rows.size(); i++) {
            FastPlayer p = after(rows.subList(0, i));
            leaves = p.onGround && p.posX > 5.0 && p.posY < 1.5 ? i : leaves;
        }
        assertTrue(leaves > 14);
        final int gone = leaves + 1;
        final List<BlockPatch> there = Collections.singletonList(new BlockPatch(6, 0, 0, "minecraft:stone"));
        final List<BlockPatch> away = Collections.singletonList(new BlockPatch(6, 0, 0, "minecraft:air"));
        patches = row -> row >= 5 && row < gone ? there : away;
        assertTrue(goal.reached(probe(after(rows))));
        start(14, ticks);
        await();
        assertFalse(press.note(), offers.isEmpty());
        for (RouteEarlier.Offer o : offers) {
            assertTrue(o.toString(), 14 - o.rowsBack >= 3);
            assertLands(o, 14);
        }
        RouteEarlier.Offer best = offers.get(offers.size() - 1);
        assertTrue(best.toString(), best.sooner >= 8);
        assertEquals("arrives " + best.sooner + " ticks sooner when it starts at row " + (15 - best.rowsBack), press.note());
    }

    @Test
    public void rowsThatDoNotLandAreNamedInTheNote() {
        int ticks = idleThenRoute(8);
        start(8, ticks - 1);
        await();
        assertTrue(offers.isEmpty());
        assertEquals("the older rows with the route do not land", press.note());
    }

    @Test
    public void aWorldThatCannotBeCopiedEndsTheRun() {
        int ticks = idleThenRoute(8);
        mc.empty = true;
        start(8, ticks);
        await();
        assertTrue(offers.isEmpty());
        assertEquals("no fast simulation", press.note());
    }

    @Test
    public void aStopDuringTheCopyKeepsTheSearchFromStarting() {
        int ticks = idleThenRoute(8);
        mc.during = () -> press.stop();
        start(8, ticks);
        await();
        assertEquals(1, mc.taken);
        assertTrue(offers.isEmpty());
        assertFalse(press.note(), press.note().startsWith("arrives"));
    }

    @Test
    public void aStopDuringTheSearchKeepsTheOffer() {
        int ticks = idleThenRoute(8);
        press.start(rows, 8, ticks, goal, patches, 2, o -> {
            offers.add(o);
            press.stop();
        });
        await();
        assertFalse(offers.isEmpty());
        assertTrue(press.note(), press.note().startsWith("arrives "));
    }

    @Test
    public void aFinishedPressStartsAgain() {
        int ticks = idleThenRoute(8);
        start(8, ticks);
        await();
        assertTrue(press.note(), press.note().startsWith("arrives "));
        press.stop();
        offers.clear();
        start(8, ticks - 1);
        await();
        assertTrue(offers.isEmpty());
        assertEquals("the older rows with the route do not land", press.note());
    }

    private final class Snapshots extends FakeMinecraftAccess {
        volatile int taken;
        volatile boolean empty;
        volatile Runnable during = () -> { };

        @Override
        public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> list) {
            taken++;
            during.run();
            if (empty) {
                return null;
            }
            FastWorld out = new FastWorld(x0, y0, z0, x1, y1, z1);
            for (int y = Math.max(y0, world.minY()); y <= Math.min(y1, world.maxY()); y++) {
                for (int z = Math.max(z0, world.minZ()); z <= Math.min(z1, world.maxZ()); z++) {
                    for (int x = Math.max(x0, world.minX()); x <= Math.min(x1, world.maxX()); x++) {
                        out.set(x, y, z, world.at(x, y, z));
                    }
                }
            }
            return patched(out, list);
        }
    }
}

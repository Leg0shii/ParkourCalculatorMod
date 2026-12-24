package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.goal.RoutePatches;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class RowsBackTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int SPAN = 14;
    private static final int AFTER = 60;

    private final List<InputRow> rows = new ArrayList<InputRow>();
    private FastSimulator game;
    private ArrayWorldAccess access;
    private Checkpoint start;

    @Before
    public void aZigzagOverAFloor() {
        FastWorld world = new FastWorld(-30, 0, -10, 30, 12, 60);
        for (int x = -30; x <= 30; x++) {
            for (int z = -10; z <= 60; z++) world.set(x, 1, z, STONE);
        }
        game = new FastSimulator(new Movement189(world.copy()));
        access = new ArrayWorldAccess(world, game);
        game.setStartPosition(new Vec3dCore(0.5, 2.0, 0.5));
        game.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        game.setStartYaw(0.0F);
        game.resetToStart();
        start = game.saveCheckpoint();
        for (int i = 0; i < SPAN + AFTER; i++) {
            rows.add(row(i >= SPAN && (i / 10) % 2 == 0 ? 9.0F : i >= SPAN ? -9.0F : 0.0F));
        }
    }

    private static InputRow row(float turn) {
        InputRow row = new InputRow();
        row.setKeyActive(InputRow.Key.W, true);
        row.setKeyActive(InputRow.Key.SPRINT, true);
        if (turn != 0.0F) row.setYaw(turn);
        return row;
    }

    private FastPlayer[] run(List<InputRow> run) {
        FastPlayer[] out = new FastPlayer[run.size() + 1];
        game.restoreCheckpoint(start);
        out[0] = game.player().copy();
        for (int i = 0; i < run.size(); i++) {
            game.applyInput(run.get(i));
            game.tick();
            out[i + 1] = game.player().copy();
        }
        return out;
    }

    private RowsBack back() {
        run(rows.subList(0, SPAN));
        Checkpoint end = game.saveCheckpoint();
        RowsBack back = RowsBack.of(access, game, end, rows, 0, SPAN,
                RoutePatches.NONE, RoutePatches.NONE, RoutePatches.NONE);
        AABB region = new AABB(new Vec3dCore(-4, 1, 0), new Vec3dCore(4, 3, 8));
        back.start(FastRoute.build(access, game, start, region, RoutePatches.NONE, 0, SPAN));
        return back;
    }

    private static List<InputRow> turned(float degrees) {
        List<InputRow> found = new ArrayList<InputRow>();
        for (int i = 0; i < SPAN; i++) found.add(row(i == 0 ? degrees : 0.0F));
        return found;
    }

    @Test
    public void theRowsAfterTheEndMeetTheOldRunAgain() {
        FastPlayer[] old = run(rows);
        List<InputRow> found = turned(3.0F);
        RowsBack.Fit fit = back().fit(Collections.singletonList(found), probe -> true, () -> false);
        assertNotNull(fit);
        List<InputRow> all = new ArrayList<InputRow>(found);
        for (InputRow r : rows.subList(SPAN, rows.size())) all.add(r.copy());
        fit.write(all, 0);
        FastPlayer[] now = run(all);
        int met = SPAN + fit.ticksAfter();
        for (int i = met; i <= rows.size(); i++) {
            assertEquals(old[i].posX, now[i].posX, 1.0e-5);
            assertEquals(old[i].posZ, now[i].posZ, 1.0e-5);
        }
        for (int i = met + 1; i < rows.size(); i++) assertEquals(rows.get(i).getYaw(), all.get(i).getYaw());
    }

    @Test
    public void aRouteThatEndsFarAwayHasNoWayBack() {
        rows.subList(SPAN + 8, rows.size()).clear();
        assertNull(back().fit(Collections.singletonList(turned(170.0F)), probe -> true, () -> false));
    }

    @Test
    public void restoringBringsTheOldRowsBack() {
        List<InputRow> all = new ArrayList<InputRow>(turned(3.0F));
        for (InputRow r : rows.subList(SPAN, rows.size())) all.add(r.copy());
        RowsBack back = back();
        RowsBack.Fit fit = back.fit(Collections.singletonList(turned(3.0F)), probe -> true, () -> false);
        fit.write(all, 0);
        back.restore(all, SPAN);
        for (int i = SPAN; i < rows.size(); i++) {
            assertEquals(rows.get(i).getYaw(), all.get(i).getYaw());
            assertEquals(rows.get(i).isKeyActive(InputRow.Key.A), all.get(i).isKeyActive(InputRow.Key.A));
        }
    }

    @Test
    public void theFirstRowAfterTheEndComesBackAlsoWhenNoWayBackWasFound() {
        List<InputRow> all = new ArrayList<InputRow>(turned(3.0F));
        for (InputRow r : rows.subList(SPAN, rows.size())) all.add(r.copy());
        all.get(SPAN).setYaw(41.0F);
        back().restore(all, SPAN);
        assertEquals(rows.get(SPAN).getYaw(), all.get(SPAN).getYaw());
    }
}

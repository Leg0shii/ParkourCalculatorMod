package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.RouteRows.Played;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteCalmer.Path;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.smooth.RouteCalmed;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RowsBackTest {

    private static final int SPAN = 14;

    private final FastWorld[] worlds = {ArrayWorldAccess.floor(30)};
    private final List<InputRow> rows = new ArrayList<InputRow>();
    private final FastSimulator game = new FastSimulator(Movement189.on(worlds[0]));
    private final FastPlayer start;
    private final ConstraintGoal goal = new ConstraintGoal(Collections.singletonList(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 0.0)));

    public RowsBackTest() {
        game.setStartPosition(new Vec3dCore(-8.5, 0.0, 0.5));
        game.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        game.setStartYaw(-90.0F);
        game.resetToStart();
        start = game.player().copy();
        for (int i = 0; i < SPAN + 60; i++) rows.add(row(i < SPAN ? 0.0F : (i / 10) % 2 == 0 ? 9.0F : -9.0F));
    }

    private static InputRow row(float turn) {
        InputRow row = new InputRow();
        row.setKeyActive(InputRow.Key.W, true);
        if (turn != 0.0F) row.setYaw(turn);
        return row;
    }

    private static List<InputRow> turned(float degrees) {
        List<InputRow> found = new ArrayList<InputRow>();
        for (int i = 0; i < SPAN; i++) found.add(row(i == 0 ? degrees : 0.0F));
        return found;
    }

    private RowsBack.Fit fit(List<InputRow> found) {
        return back().fit(found, RouteRows.play(found, start, worlds), worlds, worlds, false, () -> false);
    }

    private Played whole(RowsBack.Fit fit) {
        List<InputRow> all = new ArrayList<InputRow>(fit.route);
        all.addAll(fit.after);
        all.addAll(rows.subList(all.size(), rows.size()));
        return RouteRows.play(all, start, worlds);
    }

    private RowsBack back() {
        RouteAsk ask = new RouteAsk();
        ask.later = RouteRows.copies(rows.subList(SPAN, rows.size()));
        for (InputRow row : rows.subList(0, SPAN)) {
            game.applyInput(row);
            game.tick();
        }
        ask.end = RouteAsk.State.read(game, game.saveCheckpoint());
        return new RowsBack(ask, goal, start, worlds);
    }

    @Test
    public void theRowsAfterTheEndMeetTheOldRunAgain() {
        Played old = RouteRows.play(rows, start, worlds);
        RowsBack.Fit fit = fit(turned(3.0F));
        assertNotNull(fit);
        Played now = whole(fit);
        for (int i = SPAN + fit.ticks(); i <= rows.size(); i++) {
            assertEquals(old.states[i].posX, now.states[i].posX, 1.0e-5);
            assertEquals(old.states[i].posZ, now.states[i].posZ, 1.0e-5);
        }
    }

    @Test
    public void theSmootherWorksOnTheRouteAndTheRowsBehindTogether() {
        Played old = RouteRows.play(rows, start, worlds);
        RowsBack back = back();
        List<InputRow> rough = new ArrayList<InputRow>();
        for (int i = 0; i < SPAN; i++) rough.add(row(i % 2 == 0 ? 25.0F : -25.0F));
        RowsBack.Fit fit = back.fit(rough, RouteRows.play(rough, start, worlds), worlds, worlds, false, () -> false);
        assertNotNull(fit);
        RowsBack.Fit[] calm = {null};
        RouteEngine.Task task = new RouteEngine.Task(worlds[0], null, start, goal, 1, () -> 0, () -> calm[0] != null, Thread::new);
        back.calm(fit, task, 0.0F, worlds, (on, way, found) -> new RouteCalmed().calm(on, way, false, found), next -> (calm[0] = next) != null);
        assertNotNull(calm[0]);
        Played raw = whole(fit);
        Played now = whole(calm[0]);
        assertTrue(RouteCalmed.worth(task, new Path(now.keys, now.yaws, 0.0F, 0, null)) < 0.8 * RouteCalmed.worth(task, new Path(raw.keys, raw.yaws, 0.0F, 0, null)));
        for (int i = SPAN + calm[0].ticks(); i <= rows.size(); i++) assertEquals(old.states[i].posX, now.states[i].posX, 1.0e-5);
    }

    @Test
    public void aWayWithSlackLosesTicksAndTheRowsBehindStillMeetTheOldRun() {
        for (int i = 0; i < SPAN; i++) rows.set(i, row(i % 2 == 0 ? 35.0F : -35.0F));
        RowsBack back = back();
        List<InputRow> route = rows.subList(0, SPAN);
        Played old = RouteRows.play(rows, start, worlds);
        List<InputRow> shorter = new ArrayList<InputRow>();
        assertTrue(new RowsCut(route, back.behind(), start, worlds, worlds).cut(RouteRows.play(route, start, worlds), SPAN, () -> false, (keys, yaws) -> {
            shorter.clear();
            for (int i = 0; i < keys.length; i++) shorter.add(row(yaws[i] - (i == 0 ? start.yaw : yaws[i - 1])));
            return true;
        }));
        assertTrue(shorter.size() < SPAN);
        RowsBack.Fit fit = back.fit(shorter, RouteRows.play(shorter, start, worlds), worlds, worlds, false, () -> false);
        assertNotNull(fit);
        List<InputRow> all = new ArrayList<InputRow>(fit.route);
        all.addAll(fit.after);
        all.addAll(rows.subList(SPAN + fit.after.size(), rows.size()));
        assertEquals(old.end().posX, RouteRows.play(all, start, worlds).end().posX, 1.0e-5);
    }

    @Test
    public void aRouteThatEndsFarAwayHasNoWayBack() {
        rows.subList(SPAN + 8, rows.size()).clear();
        assertNull(fit(turned(170.0F)));
    }

    @Test
    public void rowsBehindARouteLandOnlyWhereThereIsGround() {
        RowsBack back = back();
        Played other = RouteRows.play(turned(20.0F), start, worlds);
        assertTrue(back.lands(other, worlds));
        FastWorld[] cut = {ArrayWorldAccess.floor(30)};
        for (int x = -2; x < 4; x++) {
            for (int z = -10; z < 10; z++) {
                cut[0].set(x, -1, z, BlockKind.EMPTY);
            }
        }
        assertFalse(back.lands(other, cut));
    }
}

package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.routesearch.RouteGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteCheckStepsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final int TICKS = 90;

    private final List<InputRow> rows = new ArrayList<InputRow>();
    private FastSimulator game;
    private FastWorld gameWorld;
    private Checkpoint start;
    private Vec3dCore end;
    private FastRoute route;

    @Before
    public void aZigzagWithJumps() {
        FastWorld world = new FastWorld(-40, 0, -10, 40, 14, 60);
        for (int x = -40; x <= 40; x++) {
            for (int z = -10; z <= 60; z++) world.set(x, 1, z, STONE);
        }
        gameWorld = world.copy();
        game = new FastSimulator(new Movement189(gameWorld));
        game.setStartPosition(new Vec3dCore(0.5, 2.0, 0.5));
        game.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        game.setStartYaw(0.0F);
        game.resetToStart();
        start = game.saveCheckpoint();
        for (int i = 0; i < TICKS; i++) rows.add(row(i));
        AABB region = new AABB(new Vec3dCore(-4, 1, 0), new Vec3dCore(4, 3, 40));
        route = FastRoute.build(new ArrayWorldAccess(world, game), game, start, region, RouteSearch.Patches.NONE, 0, TICKS);
        assertNotNull(route);
        for (InputRow row : rows) {
            game.applyInput(row);
            game.tick();
        }
        end = game.getCurrentPosition();
    }

    private static InputRow row(int tick) {
        InputRow row = new InputRow();
        row.setKeyActive(InputRow.Key.W, true);
        row.setKeyActive(InputRow.Key.SPRINT, true);
        row.setKeyActive(InputRow.Key.JUMP, tick % 14 == 5);
        row.setYaw((tick / 10) % 2 == 0 ? 7.0F : -7.0F);
        return row;
    }

    private static RouteGoal at(Vec3dCore wanted) {
        return new RouteGoal() {
            @Override
            public boolean reached(RouteProbe probe) {
                Vec3dCore p = probe.position;
                return p.x == wanted.x && p.y == wanted.y && p.z == wanted.z;
            }

            @Override
            public AABB region() {
                return new AABB(wanted, wanted);
            }
        };
    }

    private String inSteps(RouteGoal goal) {
        FastRoute.Check check = route.new Check(start, rows, RouteSearch.Patches.NONE, 0, goal);
        int steps = 1;
        while (!check.step(game, 0L)) {
            steps++;
            game.restoreCheckpoint(start);
            route.sim.restoreCheckpoint(route.start);
            game.applyInput(row(5));
            game.tick();
            route.sim.applyInput(row(5));
            route.sim.tick();
        }
        assertEquals(TICKS, steps);
        assertTrue(check.done());
        return check.failed();
    }

    @Test
    public void aRouteCheckedInStepsEndsOnTheSamePointAsInOneGo() {
        assertNull(route.verify(game, start, rows, RouteSearch.Patches.NONE, 0, at(end)));
        assertNull(inSteps(at(end)));
    }

    @Test
    public void aMissedGoalIsToldTheSameWay() {
        String whole = route.verify(game, start, rows, RouteSearch.Patches.NONE, 0, at(Vec3dCore.ZERO));
        assertNotNull(whole);
        assertEquals(whole, inSteps(at(Vec3dCore.ZERO)));
    }

    @Test
    public void theTickWhereTheGamePartsIsToldTheSameWay() {
        for (int x = -40; x <= 40; x++) gameWorld.set(x, 2, 10, STONE);
        String whole = route.verify(game, start, rows, RouteSearch.Patches.NONE, 0, at(Vec3dCore.ZERO));
        assertTrue(whole, whole.contains("parts from the game"));
        assertEquals(whole, inSteps(at(Vec3dCore.ZERO)));
    }
}

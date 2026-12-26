package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.SlowSolverTests;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@Category(SlowSolverTests.class)
public class StepWebsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind WEB = BlockKind.of("minecraft:web", 0, 0.6F, new double[0]);
    private static final String[] VERSIONS = {"1.8.9", "1.12.2", "1.20.4", "1.21.3", "26.3"};
    private static final long SECONDS = 20L;

    private final FastWorld world = new FastWorld(-20, -10, -20, 20, 20, 30);
    private final FastPlayer start = new FastPlayer();

    private void stands(double x, double y, double z, boolean ground) {
        Movement189.on(world).setPosition(start, x, y, z);
        start.onGround = ground;
    }

    private void fill(BlockKind kind, int x, int y, int z, int toX, int toY, int toZ) {
        for (int i = x; i <= toX; i++) {
            for (int j = y; j <= toY; j++) {
                for (int k = z; k <= toZ; k++) {
                    world.set(i, j, k, kind);
                }
            }
        }
    }

    private void lands(int x, int z, double top, int most) {
        for (String version : VERSIONS) {
            world.play(MovementRules.forVersion(version));
            lands(version, x, z, top, most);
        }
    }

    private void lands(String version, int x, int z, double top, int most) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, x - 0.3, x + 1.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, z - 0.3, z + 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, top));
        ConstraintGoal goal = new ConstraintGoal(box, top);
        long end = System.nanoTime() + SECONDS * 1_000_000_000L;
        int[][] keys = {new int[0]};
        float[][] yaws = {null};
        RouteEngine.Task task = new RouteEngine.Task(world, null, start, goal, 2, () -> keys[0].length,
                () -> keys[0].length > 0 && keys[0].length <= most || System.nanoTime() > end, Thread::new);
        new RouteSteps().search(task, (k, y) -> {
            keys[0] = k;
            yaws[0] = y;
            return true;
        });
        assertTrue(version + " finds no route", keys[0].length > 0);
        assertTrue(version + " takes " + keys[0].length + " ticks", keys[0].length <= most);
        FastPlayer player = start.copy();
        int turns = 0;
        for (int i = 0; i < keys[0].length; i++) {
            turns += player.inWeb && i > 0 && yaws[0][i] != yaws[0][i - 1] ? 1 : 0;
            player.yaw = yaws[0][i];
            Movement189.on(world).tick(player, keys[0][i]);
        }
        assertTrue(version + " misses", player.onGround);
        assertEquals(version, top, player.posY, 1.0e-6);
        assertTrue(version + " turns " + turns + " times inside of the cobweb", turns <= 3);
    }

    @Test
    public void aStartInsideOfACobwebLeavesItOnTheShortSide() {
        fill(WEB, 0, 3, 0, 0, 3, 0);
        fill(STONE, 0, 0, 1, 0, 0, 2);
        stands(0.5, 3.4, 0.5, false);
        lands(0, 1, 1.0, 140);
    }

    @Test
    public void aCobwebOnTheFloorIsWalkedThrough() {
        fill(STONE, 0, 0, 0, 0, 0, 9);
        fill(STONE, -1, 0, 0, -1, 4, 9);
        fill(STONE, 1, 0, 0, 1, 4, 9);
        fill(WEB, 0, 1, 3, 0, 2, 5);
        stands(0.5, 1.0, 0.5, true);
        lands(0, 8, 1.0, 140);
    }

    @Test
    public void aCobwebOverAGapIsLeftOnItsFarSide() {
        fill(STONE, 0, 0, 0, 0, 0, 2);
        fill(WEB, 0, 1, 5, 0, 4, 5);
        fill(STONE, 0, 0, 6, 0, 0, 7);
        fill(STONE, -1, 0, 5, -1, 6, 7);
        fill(STONE, 1, 0, 5, 1, 6, 7);
        stands(0.5, 1.0, 0.5, true);
        lands(0, 6, 1.0, 400);
    }
}

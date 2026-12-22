package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteFewTurnsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind SAND = BlockKind.of("minecraft:soul_sand", 0, 0.6F, new double[]{0, 0, 0, 1, 0.875, 1});
    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final long ENOUGH = 3_000_000_000L;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = start();

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        p.yaw = -90.0F;
        return p;
    }

    private static ConstraintGoal goal(double x0, double x1, double z0, double z1, double y) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, x0, x1, true, true));
        box.add(Constraint.range(Constraint.Field.Z, z0, z1, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
        return new ConstraintGoal(box, y);
    }

    private List<InputRow> rows(int[] keys, float[] yaws) {
        List<InputRow> out = new ArrayList<InputRow>();
        float facing = from.yaw;
        for (int t = 0; t < keys.length; t++) {
            InputRow row = new InputRow();
            row.setKeyActive(InputRow.Key.W, (keys[t] & FastMovement.W) != 0);
            row.setKeyActive(InputRow.Key.A, (keys[t] & FastMovement.A) != 0);
            row.setKeyActive(InputRow.Key.S, (keys[t] & FastMovement.S) != 0);
            row.setKeyActive(InputRow.Key.D, (keys[t] & FastMovement.D) != 0);
            row.setKeyActive(InputRow.Key.JUMP, (keys[t] & FastMovement.JUMP) != 0);
            row.setKeyActive(InputRow.Key.SNEAK, (keys[t] & FastMovement.SNEAK) != 0);
            row.setKeyActive(InputRow.Key.SPRINT, (keys[t] & FastMovement.SPRINT) != 0);
            float turn = FacingTurn.to(facing, yaws[t]);
            row.setYaw(turn);
            facing += turn;
            out.add(row);
        }
        return out;
    }

    private List<FastPlayer> played(List<InputRow> rows) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.restoreCheckpoint(new FastSimulator.State(from));
        List<FastPlayer> out = new ArrayList<FastPlayer>();
        for (InputRow row : rows) {
            sim.applyInput(row);
            sim.tick();
            out.add(sim.player().copy());
        }
        return out;
    }

    private static int turns(List<InputRow> rows) {
        int out = 0;
        for (InputRow row : rows) {
            out += row.getYaw() != null && row.getYaw() != 0.0F ? 1 : 0;
        }
        return out;
    }

    private static double sum(List<InputRow> rows) {
        double out = 0.0;
        for (InputRow row : rows) {
            out += row.getYaw() == null ? 0.0 : Math.abs(row.getYaw());
        }
        return out;
    }

    private static double largest(List<InputRow> rows) {
        double out = 0.0;
        for (InputRow row : rows) {
            out = Math.max(out, row.getYaw() == null ? 0.0 : Math.abs(row.getYaw()));
        }
        return out;
    }

    private List<InputRow> assertFewer(List<InputRow> rows, ConstraintGoal goal, int most) {
        List<FastPlayer> before = played(rows);
        assertTrue(WaveRoute.reach(goal).reached(before.get(rows.size() - 1)));
        List<InputRow> out = RouteFewTurns.fewer(world, null, new FastSimulator.State(from), goal, rows, ENOUGH, () -> false);
        assertNotNull(out);
        assertEquals(rows.size(), out.size());
        List<FastPlayer> after = played(out);
        assertTrue(WaveRoute.reach(goal).reached(after.get(rows.size() - 1)));
        for (int t = 0; t < rows.size(); t++) {
            assertEquals(before.get(t).onGround, after.get(t).onGround);
            assertEquals(before.get(t).medium, after.get(t).medium);
            assertEquals(before.get(t).collidedHorizontally, after.get(t).collidedHorizontally);
            assertEquals(before.get(t).posY, after.get(t).posY, 1.0e-7);
            for (InputRow.Key key : InputRow.Key.values()) {
                assertEquals(rows.get(t).isKeyActive(key), out.get(t).isKeyActive(key));
            }
        }
        assertTrue(turns(out) + " of " + turns(rows), turns(out) <= most);
        assertTrue(sum(out) <= 1.02 * sum(rows) + 0.1);
        assertTrue(largest(out) <= Math.max(20.0, largest(rows)) + 0.02);
        return out;
    }

    private void floor(BlockKind kind) {
        for (int x = -1; x <= 9; x++) {
            for (int z = -1; z <= 1; z++) {
                world.set(x, 0, z, kind);
            }
        }
    }

    private List<InputRow> shaking(int ticks) {
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        for (int t = 0; t < ticks; t++) {
            keys[t] = RUN | (t == 8 ? FastMovement.JUMP : 0);
            yaws[t] = -90.0F + (t % 3 - 1) * 1.3F + 0.2F * t;
        }
        return rows(keys, yaws);
    }

    @Test
    public void straightensAShakingRun() {
        floor(STONE);
        List<InputRow> rows = shaking(24);
        FastPlayer last = played(rows).get(rows.size() - 1);
        assertFewer(rows, goal(last.posX - 0.05, last.posX + 0.05, last.posZ - 0.02, last.posZ + 0.02, last.posY), 2);
    }

    @Test
    public void straightensWhereTheModelDoesNotReach() {
        floor(SAND);
        from.motionY = 0.0;
        new Movement189(world).setPosition(from, 0.5, 0.875, 0.5);
        int[] keys = new int[20];
        float[] yaws = new float[20];
        for (int t = 0; t < 20; t++) {
            keys[t] = RUN;
            yaws[t] = -90.0F + (t % 2 == 0 ? 2.0F : -2.0F);
        }
        List<InputRow> rows = rows(keys, yaws);
        FastPlayer last = played(rows).get(rows.size() - 1);
        assertFewer(rows, goal(last.posX - 0.2, last.posX + 0.2, last.posZ - 0.2, last.posZ + 0.2, last.posY), 4);
    }

    @Test
    public void keepsTheClimb() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        for (int y = 0; y <= 4; y++) {
            world.set(9, y, 1, STONE);
            if (y > 0) {
                world.set(8, y, 1, LADDER);
            }
        }
        ConstraintGoal goal = goal(8.7, 10.3, 0.7, 2.3, 5.0);
        PlanSearch.Result route = new PlanSearch(world, null, from, goal, new PlanSearch.Config()).run();
        assertTrue(route.note, route.found);
        List<InputRow> rows = rows(route.keys, route.yaws);
        assertFewer(rows, goal, turns(rows) - 1);
    }

    @Test
    public void leavesAStraightRunAlone() {
        floor(STONE);
        int[] keys = new int[12];
        float[] yaws = new float[12];
        for (int t = 0; t < 12; t++) {
            keys[t] = RUN;
            yaws[t] = -90.0F;
        }
        List<InputRow> rows = rows(keys, yaws);
        assertNull(RouteFewTurns.fewer(world, null, new FastSimulator.State(from), goal(2, 9, 0, 1, 1.0), rows, ENOUGH, () -> false));
    }

    @Test
    public void givesNothingWhenItIsStopped() {
        floor(STONE);
        List<InputRow> rows = shaking(24);
        FastPlayer last = played(rows).get(rows.size() - 1);
        ConstraintGoal goal = goal(last.posX - 0.05, last.posX + 0.05, last.posZ - 0.02, last.posZ + 0.02, last.posY);
        assertNull(RouteFewTurns.fewer(world, null, new FastSimulator.State(from), goal, rows, ENOUGH, () -> true));
    }
}

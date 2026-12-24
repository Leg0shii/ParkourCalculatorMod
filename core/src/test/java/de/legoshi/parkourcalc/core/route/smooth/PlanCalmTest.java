package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanCalmTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final BlockKind SOUL_SAND = BlockKind.of("minecraft:soul_sand", 0, 0.6F, new double[]{0, 0, 0, 1, 0.875, 1});
    private static final BlockKind SLIME = BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind WEB = BlockKind.of("minecraft:web", 0, 0.6F, new double[0]);
    private static final BlockKind LAVA = BlockKind.of("minecraft:lava", 0, 0.6F, new double[0]);
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final BlockKind LEDGE = BlockKind.of("minecraft:stained_glass_pane", 0, 0.6F, new double[]{0.75, 0, 0, 1, 1, 1});
    private static final double[] RECT = {8.7, 10.3, 0.7, 2.3};

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = start();
    private final PlanCalm.Config config = new PlanCalm.Config();

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        return p;
    }

    private static ConstraintGoal goal(double y) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, RECT[0], RECT[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, RECT[2], RECT[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
        return new ConstraintGoal(box, y);
    }

    private void assertCalms(double y) {
        PlanSearch.Result route = new PlanSearch(world, null, from, goal(y), new PlanSearch.Config()).run();
        assertTrue(route.note, route.found);
        config.runs = 6;
        config.nanos = 20_000_000_000L;
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, route.keys, route.yaws, GoalReach.of(goal(y)), RECT, config);
        assertTrue(calm.note, calm.found);
        assertEquals(route.keys.length, calm.keys.length);
        assertTrue(PlanCalm.rate(from.yaw, calm.yaws) < PlanCalm.rate(from.yaw, route.yaws));
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < calm.keys.length; i++) {
            p.yaw = calm.yaws[i];
            movement.tick(p, calm.keys[i]);
        }
        assertTrue(GoalReach.of(goal(y)).reached(p));
    }

    private void path() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
    }

    @Test
    public void calmsTwoJumps() {
        path();
        world.set(9, 1, 1, STONE);
        assertCalms(2.0);
    }

    @Test
    public void aStopAtAnyMomentKeepsWhatLanded() {
        path();
        world.set(9, 1, 1, STONE);
        PlanSearch.Result route = new PlanSearch(world, null, from, goal(2.0), new PlanSearch.Config()).run();
        config.runs = 2;
        config.nanos = 20_000_000_000L;
        boolean kept = false;
        for (int last = 0; last < 6000; last = last + 1 + last / 12) {
            int[] left = {last};
            config.cancelled = () -> left[0]-- <= 0;
            kept |= PlanCalm.solve(world, null, from, route.keys, route.yaws, GoalReach.of(goal(2.0)), RECT, config).found;
        }
        assertTrue(kept);
    }

    @Test
    public void calmsALadderClimb() {
        path();
        for (int y = 0; y <= 4; y++) {
            world.set(9, y, 1, STONE);
            if (y > 0) {
                world.set(8, y, 1, LADDER);
            }
        }
        assertCalms(5.0);
    }

    @Test
    public void calmsASwim() {
        for (int x = 0; x <= 8; x++) {
            for (int z = -1; z <= 1; z++) {
                boolean pool = x >= 2 && x <= 4 && z == 0;
                world.set(x, 0, z, pool ? WATER : STONE);
                world.set(x, -1, z, STONE);
            }
        }
        int[] keys = new int[80];
        float[] yaws = new float[80];
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        int n = 0;
        while ((p.posX < 6.0 || !p.onGround) && n < keys.length) {
            keys[n] = FastMovement.W | FastMovement.SPRINT | (p.posY < 1.0 ? FastMovement.JUMP : 0);
            yaws[n] = -90.0F + (n % 2 == 0 ? 12.0F : -12.0F);
            p.yaw = yaws[n];
            movement.tick(p, keys[n]);
            n++;
        }
        assertEquals("x " + p.posX, 1.0, p.posY, 0.0);
        double[] rect = {6.0, 7.0, 0.2, 0.8};
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, rect[0], rect[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, rect[2], rect[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        config.runs = 6;
        config.nanos = 20_000_000_000L;
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, Arrays.copyOf(keys, n), Arrays.copyOf(yaws, n),
                GoalReach.of(new ConstraintGoal(box, 1.0)), rect, config);
        assertTrue(calm.note, calm.found);
        assertTrue(calm.cost < 0.5 * PlanCalm.rate(from.yaw, Arrays.copyOf(yaws, n)));
    }

    private void floor(int from, int to, BlockKind kind) {
        for (int x = from; x <= to; x++) {
            for (int z = -1; z <= 1; z++) {
                world.set(x, 0, z, kind);
            }
        }
    }

    private FastPlayer assertCalmsRun(double until, int keys, Predicate<FastPlayer> jumps) {
        int[] pressed = new int[120];
        float[] yaws = new float[120];
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(world);
        FastPlayer[] seen = new FastPlayer[121];
        int n = 0;
        while ((p.posX < until || !p.onGround) && n < pressed.length) {
            pressed[n] = keys | (jumps.test(p) && p.onGround ? FastMovement.JUMP : 0);
            yaws[n] = -90.0F + (n % 2 == 0 ? 12.0F : -12.0F);
            p.yaw = yaws[n];
            movement.tick(p, pressed[n]);
            seen[++n] = p.copy();
        }
        assertTrue("x " + p.posX, p.posX >= until && p.onGround);
        double[] rect = {until, p.posX + 0.3, -0.2, 1.2};
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, rect[0], rect[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, rect[2], rect[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, p.posY));
        config.runs = 6;
        config.nanos = 20_000_000_000L;
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, Arrays.copyOf(pressed, n), Arrays.copyOf(yaws, n),
                GoalReach.of(new ConstraintGoal(box, p.posY)), rect, config);
        assertTrue(calm.note, calm.found);
        assertTrue(calm.note, calm.cost < 0.5 * PlanCalm.rate(from.yaw, Arrays.copyOf(yaws, n)));
        FastPlayer q = from.copy();
        for (int i = 0; i < n; i++) {
            q.yaw = calm.yaws[i];
            movement.tick(q, calm.keys[i]);
            assertEquals(seen[i + 1].medium, q.medium);
            assertEquals(seen[i + 1].posY, q.posY, 1.0e-9);
        }
        return q;
    }

    @Test
    public void calmsAcrossSoulSand() {
        floor(0, 9, STONE);
        floor(3, 5, SOUL_SAND);
        assertCalmsRun(8.0, RUN, p -> false);
    }

    @Test
    public void calmsOnTheRulesOfALaterVersion() {
        world.play(MovementRules.V1_12_2);
        floor(0, 9, STONE);
        floor(3, 5, SOUL_SAND);
        assertCalmsRun(8.0, RUN, p -> p.posX > 6.0 && p.posX < 6.4);
    }

    @Test
    public void calmsAcrossSlime() {
        floor(0, 9, STONE);
        floor(3, 5, SLIME);
        assertCalmsRun(8.0, RUN, p -> false);
    }

    @Test
    public void calmsThroughAWeb() {
        floor(0, 9, STONE);
        for (int z = -1; z <= 1; z++) {
            world.set(4, 1, z, WEB);
        }
        assertCalmsRun(7.0, RUN, p -> false);
    }

    @Test
    public void calmsThroughLava() {
        floor(0, 9, STONE);
        for (int z = -1; z <= 1; z++) {
            world.set(4, 1, z, LAVA);
        }
        assertCalmsRun(7.0, RUN, p -> false);
    }

    @Test
    public void calmsAJumpSwallowedByASlab() {
        floor(0, 9, STONE);
        for (int z = -1; z <= 1; z++) {
            world.set(3, 1, z, SLAB);
            world.set(4, 1, z, SLAB);
        }
        assertCalmsRun(7.0, RUN, p -> p.posX > 2.4 && p.posX < 2.7);
    }

    @Test
    public void calmsAJumpStoppedByACeilingAhead() {
        floor(0, 9, STONE);
        for (int z = -1; z <= 1; z++) {
            world.set(5, 3, z, STONE);
            world.set(6, 3, z, STONE);
        }
        Movement189 movement = new Movement189(world);
        FastPlayer p = from.copy();
        double before = p.posX;
        for (int t = 0; p.posX < 4.0; t++) {
            before = p.posX;
            p.yaw = -90.0F + (t % 2 == 0 ? 12.0F : -12.0F);
            movement.tick(p, RUN);
        }
        movement.setPosition(from, from.posX + 4.699 - (p.posX > 4.699 ? before : p.posX), 1.0, 0.5);
        assertCalmsRun(8.0, RUN, q -> q.posX > 4.6 && q.posX < 4.7);
    }

    @Test
    public void calmsAWalkWithoutTheSprintKey() {
        floor(0, 9, STONE);
        FastPlayer end = assertCalmsRun(6.0, FastMovement.W, p -> p.posX > 1.5 && p.posX < 1.8);
        assertFalse(end.sprinting);
    }

    @Test
    public void calmsAWalkThatStepsBackOverAGap() {
        for (int x = 0; x <= 7; x++) {
            world.set(x, 0, 0, x == 3 ? LEDGE : STONE);
        }
        int[] keys = new int[16];
        float[] yaws = new float[keys.length];
        Movement189 movement = new Movement189(world);
        movement.setPosition(from, 0.64, 1.0, 0.5);
        FastPlayer p = from.copy();
        int over = 0;
        for (int t = 0; t < keys.length; t++) {
            keys[t] = FastMovement.W | FastMovement.SPRINT;
            yaws[t] = -90.0F + (t % 2 == 0 ? 6.0F : -6.0F);
            p.yaw = yaws[t];
            over += p.posX > 3.3 && p.posX < 3.45 ? 1 : 0;
            movement.tick(p, keys[t]);
            assertTrue(p.onGround);
            assertEquals(1.0, p.posY, 0.0);
        }
        assertEquals(1, over);
        double[] rect = {p.posX - 0.005, p.posX + 1.0, 0.2, 0.8};
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, rect[0], rect[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, rect[2], rect[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        config.runs = 6;
        config.nanos = 20_000_000_000L;
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, keys, yaws, GoalReach.of(new ConstraintGoal(box, 1.0)), rect, config);
        assertTrue(calm.note, calm.found);
        assertTrue(calm.cost < 0.5 * PlanCalm.rate(from.yaw, yaws));
    }

    @Test
    public void leavesARouteThatMissesAlone() {
        path();
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, new int[5], new float[5], GoalReach.of(goal(2.0)), RECT, config);
        assertFalse(calm.found);
        assertEquals(5, calm.keys.length);
    }

    @Test
    public void aGoalOnTheWayIsStillStoodOn() {
        for (int x = -2; x <= 12; x++) {
            for (int z = -4; z <= 6; z++) {
                world.set(x, 0, z, STONE);
            }
        }
        int[] keys = new int[24];
        float[] yaws = new float[24];
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        double[] via = null;
        for (int t = 0; t < keys.length; t++) {
            keys[t] = RUN;
            yaws[t] = t < 12 ? -50.0F : -130.0F;
            p.yaw = yaws[t];
            movement.tick(p, keys[t]);
            if (t == 11) {
                via = new double[]{p.posX - 0.1, p.posX + 0.1, p.posZ - 0.1, p.posZ + 0.1};
            }
        }
        double[] rect = {p.posX - 0.2, p.posX + 0.2, p.posZ - 0.2, p.posZ + 0.2};
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, rect[0], rect[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, rect[2], rect[3], true, true));
        GoalReach end = GoalReach.of(new ConstraintGoal(box, 1.0));
        config.runs = 4;
        config.nanos = 20_000_000_000L;
        PlanCalm.Result free = PlanCalm.solve(world, null, from, keys, yaws, end, rect, config);
        assertTrue(free.note, free.found);
        assertFalse(standsIn(via, 12, free));
        config.viaTick = 12;
        config.via = via;
        PlanCalm.Result calm = PlanCalm.solve(world, null, from, keys, yaws, end, rect, config);
        assertTrue(calm.note, calm.found);
        assertTrue(standsIn(via, 12, calm));
        assertTrue(PlanCalm.rate(from.yaw, calm.yaws) < PlanCalm.rate(from.yaw, yaws));
    }

    private boolean standsIn(double[] rect, int ticks, PlanCalm.Result route) {
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int t = 0; t < ticks; t++) {
            p.yaw = route.yaws[t];
            movement.tick(p, route.keys[t]);
        }
        return p.posX > rect[0] && p.posX < rect[1] && p.posZ > rect[2] && p.posZ < rect[3];
    }
}

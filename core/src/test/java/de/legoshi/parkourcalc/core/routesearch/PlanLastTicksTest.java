package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanLastTicksTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final long MOST_NANOS = 10_000_000_000L;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = start();
    private final List<Integer> lengths = new ArrayList<Integer>();

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        Movement189 movement = new Movement189(new FastWorld(0, 0, 0, 1, 1, 1));
        movement.setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        return p;
    }

    private static ConstraintGoal on(double x, double z, double y) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, x - 0.3, x + 1.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, z - 0.3, z + 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
        return new ConstraintGoal(box, y);
    }

    private PlanSearch.Result alone(ConstraintGoal goal, int wanted) {
        long began = System.nanoTime();
        PlanSearch.Config c = new PlanSearch.Config();
        c.solo = true;
        c.onRoute = (keys, yaws) -> lengths.add(keys.length);
        c.cancelled = () -> !lengths.isEmpty() && lengths.get(lengths.size() - 1) <= wanted || System.nanoTime() - began > MOST_NANOS;
        return new PlanSearch(world, null, from, goal, c).run();
    }

    private void assertLands(PlanSearch.Result r, double x, double z, double y) {
        assertTrue(r.note, r.found);
        FastPlayer p = from.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < r.ticks; i++) {
            p.yaw = r.yaws[i];
            movement.tick(p, r.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(y, p.posY, 1.0e-9);
        assertTrue(Math.abs(p.posX - x - 0.5) <= 0.8 && Math.abs(p.posZ - z - 0.5) <= 0.8);
        for (int i = 1; i < lengths.size(); i++) {
            assertTrue("" + lengths, lengths.get(i) < lengths.get(i - 1));
        }
    }

    @Test
    public void theOneThreadEngineReachesTheSameLength() {
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        int several = new PlanSearch(world, null, from, on(9, 1, 2.0), new PlanSearch.Config()).run().ticks;
        PlanSearch.Result r = alone(on(9, 1, 2.0), several);
        assertLands(r, 9, 1, 2.0);
        assertEquals(several, r.ticks);
    }

    @Test
    public void theOneThreadEngineSwimsWhereItCannotJump() {
        for (int x = 1; x <= 10; x++) {
            for (int z = -1; z <= 1; z++) {
                world.set(x, -1, z, STONE);
                world.set(x, 0, z, WATER);
            }
        }
        world.set(0, 0, 0, STONE);
        world.set(11, -1, 0, STONE);
        assertLands(alone(on(11, 0, 0.0), Integer.MAX_VALUE), 11, 0, 0.0);
    }
}

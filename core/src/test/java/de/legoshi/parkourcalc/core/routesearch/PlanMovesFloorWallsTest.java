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

public class PlanMovesFloorWallsTest {

    private static final double START_X = 0.68854828;
    private static final double START_Z = 2.0768987;
    private static final BlockKind STONE = box(0, 0, 1, 1);

    private static BlockKind box(double west, double north, double east, double south) {
        return BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{west, 0, north, east, 1, south});
    }

    private static FastWorld aroundTheEdge() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        world.set(0, 0, 1, box(0.875, 0, 1, 1));
        world.set(0, 0, 2, box(0.875, 0, 1, 1));
        world.set(0, 0, 3, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0.875, 0, 0, 1, 1, 0.25, 0.5, 0, 0.25, 1, 1, 0.75}));
        world.set(1, 0, 4, box(0, 0, 0.4375, 1));
        world.set(1, 0, 5, box(0, 0, 0.4375, 0.4375));
        for (int y = 0; y <= 6; y++) {
            world.set(1, y, 2, STONE);
            world.set(1, y, 3, STONE);
        }
        for (int y = 1; y <= 6; y++) {
            world.set(0, y, 3, box(0.5, 0.25, 1, 0.75));
            world.set(1, y, 4, box(0.4375, 0, 1, 1));
            world.set(1, y, 5, box(0, 0.4375, 0.4375, 1));
        }
        return world;
    }

    private static FastPlayer start(FastWorld world) {
        FastPlayer p = new FastPlayer();
        new Movement189(world).setPosition(p, START_X, 1.0, START_Z);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        return p;
    }

    private static ConstraintGoal goal() {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 0.7, 1.1375, true, true));
        box.add(Constraint.range(Constraint.Field.Z, 4.3, 5.1375, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 1.0));
        return new ConstraintGoal(box, 1.0);
    }

    @Test
    public void touchesTheWallBesideTheRunUp() {
        FastWorld world = aroundTheEdge();
        FastPlayer from = start(world);
        PlanSearch.Config config = new PlanSearch.Config();
        config.proves = true;
        config.maxWork = 3_000_000L;
        PlanSearch.Result r = new PlanSearch(world, null, from, goal(), config).run();
        assertTrue(r.note, r.found);
        assertTrue("ticks " + r.ticks + ", " + r.note + ", " + r.bound.note(r.ticks), r.ticks <= 16);
        FastPlayer p = new FastPlayer();
        p.copyFrom(from);
        Movement189 movement = new Movement189(world);
        boolean touched = false;
        for (int i = 0; i < r.ticks; i++) {
            p.yaw = r.yaws[i];
            movement.tick(p, r.keys[i]);
            touched |= p.onGround && p.collidedHorizontally && i < r.ticks - 1;
        }
        assertTrue("wall touched while running up", touched);
        assertTrue(p.onGround);
        assertEquals(1.0, p.posY, 1.0e-9);
        assertTrue(p.posZ >= 4.3);
    }
}

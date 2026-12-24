package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteChainGrabTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});

    private static FastWorld world() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        for (int y = 1; y <= 3; y++) {
            world.set(5, y, 0, LADDER);
            world.set(6, y, 0, STONE);
        }
        return world;
    }

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        return p;
    }

    private static ConstraintGoal top() {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 5.7, 7.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 4.0));
        return new ConstraintGoal(box, 4.0);
    }

    @Test
    public void aLadderBehindABounceIsCaughtFromTheAir() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        world.set(2, 0, 0, BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1}));
        for (int y = 3; y <= 4; y++) {
            world.set(5, y, 0, LADDER);
            world.set(6, y, 0, STONE);
        }
        FastPlayer start = start();
        new Movement189(world).setPosition(start, 0.5, 8.0, 0.5);
        start.motionY = 0.0;
        start.onGround = false;
        long end = System.nanoTime() + 10_000_000_000L;
        List<FastPlayer> caught = new ArrayList<FastPlayer>();
        new RouteChainGrab(new FastWorld[]{world}, 5, 3, 0, 1.0).search(start, 28, true, () -> !caught.isEmpty() || System.nanoTime() > end, (player, keys, yaws) -> caught.add(player)).run();
        assertFalse(caught.isEmpty());
        assertEquals(3.0, Math.floor(caught.get(0).posY + caught.get(0).motionY), 0.0);
    }

    @Test
    public void thePostStandsWhereAJumpFallsIntoTheCell() {
        assertEquals(0.10, RouteChainGrab.high(-1.0), 0.01);
        assertEquals(0.5, RouteChainGrab.high(0.0), 0.0);
        assertEquals(0.5, RouteChainGrab.high(-2.0), 0.0);
        assertEquals(0.87, RouteChainGrab.high(2.0), 0.01);
        assertEquals(0.5, RouteChainGrab.high(1.0), 0.0);
    }

    @Test
    public void aLowerPostStandsOnlyInTheLowestCellOfALadder() {
        FastWorld world = world();
        int low = 0;
        while (!world.at(5, low, 0).has(BlockKind.LADDER)) {
            low++;
        }
        assertNotNull(new RouteChainGrab(new FastWorld[]{world}, 5, low, 0, low).lower());
        assertNull(new RouteChainGrab(new FastWorld[]{world}, 5, low + 1, 0, low + 1.0).lower());
    }

}

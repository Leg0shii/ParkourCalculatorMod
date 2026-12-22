package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanTrialTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = new FastPlayer();
    private final AABB goal = new AABB(new Vec3dCore(8.7, 1.0, -0.3), new Vec3dCore(10.3, 1.0, 1.3));

    private PlanTrial trial(double held) {
        for (int x = 0; x <= 9; x++) {
            world.set(x, 0, 0, STONE);
        }
        new Movement189(world).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        return new PlanTrial(world, from, goal, held, () -> false);
    }

    @Test
    public void plainRunsAndJumpsAreHeld() {
        PlanTrial trial = trial(RouteBound.CLOSE);
        assertEquals("", trial.refused(40));
        assertTrue(trial.checked >= 8);
    }

    @Test
    public void fallsFromTheAirAreHeld() {
        PlanTrial trial = trial(RouteBound.CLOSE);
        fallFrom(3.6);
        assertEquals("", trial.refused(40));
        assertTrue(trial.checked >= 4);
    }

    @Test
    public void fallsThroughALadderCellAreHeld() {
        PlanTrial trial = trial(RouteBound.CLOSE);
        world.set(1, 3, 0, BlockKind.of("minecraft:ladder", 2, 0.6F, new double[]{0, 0, 0.875, 1, 1, 1}));
        fallFrom(4.2);
        assertEquals("", trial.refused(40));
        assertTrue(trial.checked >= 8);
    }

    private void fallFrom(double height) {
        new Movement189(world).setPosition(from, 0.5, height, 0.5);
        from.motionX = 0.2;
        from.motionY = -0.3;
        from.onGround = false;
    }

    @Test
    public void nothingToTryWhenNoPathCanArriveInTime() {
        PlanTrial trial = trial(RouteBound.CLOSE);
        assertEquals("", trial.refused(5));
        assertEquals(0, trial.checked);
    }
}

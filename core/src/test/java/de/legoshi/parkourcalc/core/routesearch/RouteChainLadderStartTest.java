package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteChainLadderStartTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 3, 0.6F, new double[]{0, 0, 0, 1, 1, 0.125});
    private static final int LADDER_Z = 6;
    private static final long LONGEST_NANOS = 20_000_000_000L;

    @Test
    public void aStartThatHangsOnALadderLeavesItWithoutACrash() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 30);
        for (int y = 0; y < 4; y++) {
            world.set(0, y, 0, STONE);
            world.set(0, y, 1, LADDER);
        }
        for (int x = -1; x < 2; x++) {
            world.set(x, 0, 4, STONE);
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 2.0, 1.43);
        start.motionY = -0.0784;
        AABB goal = new AABB(new Vec3dCore(-1.3, 1.0, 3.7), new Vec3dCore(2.3, 1.0, 5.3));
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 2;
        long ends = System.nanoTime() + LONGEST_NANOS;
        boolean[] found = new boolean[1];
        config.cancelled = () -> found[0] || System.nanoTime() > ends;
        config.onRoute = (keys, yaws) -> found[0] = true;
        RouteChain.Result result = new RouteChain(world, null, start, new RouteChain.Landing(goal), config).run();
        assertTrue(result.note, found[0]);
        assertFalse(result.note, result.note.contains("CRASH"));
    }

    @Test
    public void aLadderOutOfReachIsGivenUpByProof() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 30);
        for (int x = -1; x < 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        for (int y = 0; y < 5; y++) {
            world.set(0, y, LADDER_Z + 1, STONE);
            world.set(0, y, LADDER_Z, BlockKind.of("minecraft:ladder", 2, 0.6F, new double[]{0, 0, 0.875, 1, 1, 1}));
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.4, 0.8);
        start.motionY = 0.33;
        start.motionZ = 0.2;
        AABB goal = new AABB(new Vec3dCore(-0.3, 5.0, LADDER_Z + 0.7), new Vec3dCore(1.3, 5.0, LADDER_Z + 2.3));
        RouteChain.Config config = new RouteChain.Config();
        config.threads = 2;
        long ends = System.nanoTime() + 2_000_000_000L;
        config.cancelled = () -> System.nanoTime() > ends;
        RouteChain.Result result = new RouteChain(world, null, start, new RouteChain.Landing(goal), config).run();
        assertTrue(result.note, result.note.contains("catch-"));
        assertFalse(result.note, result.note.contains("catch+"));
    }
}

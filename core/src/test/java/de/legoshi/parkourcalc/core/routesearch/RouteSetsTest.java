package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteSetsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int[][] PADS = {{0, 0}, {0, 4}, {3, 7}, {3, 11}, {0, 14}};

    private final FastWorld world = world();
    private final RouteGoal goal = new RouteChain.Landing(new AABB(new Vec3dCore(-0.3, 30.0, 13.7), new Vec3dCore(1.3, 30.0, 15.3)));

    private static FastWorld world() {
        FastWorld out = new FastWorld(-10, 0, -10, 24, 40, 34);
        for (int x = -10; x < 14; x++) {
            for (int z = -10; z < 24; z++) {
                for (int y = 0; y < 40; y++) {
                    out.set(x, y, z, AIR);
                }
            }
        }
        for (int[] pad : PADS) {
            out.set(pad[0], 29, pad[1], STONE);
        }
        return out;
    }

    private FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(world).setPosition(p, 0.5, 30.0, 0.5);
        p.onGround = true;
        return p;
    }

    private RouteEngine.Task task(BooleanSupplier stopped) {
        return new RouteEngine.Task(world, null, start(), goal, 1, () -> 0, stopped, Thread::new);
    }

    @Test(timeout = 60000)
    public void aWayOverPadsIsFoundAndLands() {
        List<int[]> keys = new ArrayList<int[]>();
        List<float[]> yaws = new ArrayList<float[]>();
        long until = System.nanoTime() + 30_000_000_000L;
        new RouteSets().search(task(() -> !keys.isEmpty() || System.nanoTime() > until), (k, y) -> keys.add(k) && yaws.add(y));
        assertFalse(keys.isEmpty());
        for (int i = 0; i < keys.size(); i++) {
            Movement189 movement = new Movement189(world);
            FastPlayer p = start();
            for (int t = 0; t < keys.get(i).length; t++) {
                p.yaw = yaws.get(i)[t];
                movement.tick(p, keys.get(i)[t]);
            }
            assertTrue(WaveRoute.reach(goal).reached(p));
        }
    }

    @Test(timeout = 10000)
    public void nothingIsHandedOverOnceStopped() {
        List<int[]> keys = new ArrayList<int[]>();
        assertFalse(new RouteSets().search(task(() -> true), (k, y) -> keys.add(k)));
        assertTrue(keys.isEmpty());
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class RouteTailWindowsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int PLATFORMS = 4;
    private static final int APART = 4;
    private static final int WAITS = 8;
    private static final long LONGEST_NANOS = 20_000_000_000L;

    private final FastWorld world = new FastWorld(-6, -4, -6, 26, 12, 8);
    private final long began = System.nanoTime();
    private int[] keys = new int[0];
    private float[] yaws = new float[0];
    private FastPlayer[] states;

    private static final class Top implements RouteGoal {
        private final AABB region;

        Top(int platform) {
            region = new AABB(new Vec3dCore(APART * platform - 0.3, 1.0, -0.3), new Vec3dCore(APART * platform + 1.3, 1.0, 1.3));
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && probe.position.y == 1.0 && probe.position.x >= region.min.x && probe.position.x <= region.max.x
                    && probe.position.z >= region.min.z && probe.position.z <= region.max.z;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }

    @Before
    public void hopWithAStopOnEveryBlock() {
        for (int x = -6; x < 26; x++) {
            for (int z = -6; z < 8; z++) {
                for (int y = -4; y < 12; y++) {
                    world.set(x, y, z, y == 0 && z == 0 && x >= 0 && x % APART == 0 && x < APART * PLATFORMS ? STONE : AIR);
                }
            }
        }
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        states = new FastPlayer[]{start};
        for (int platform = 1; platform < PLATFORMS; platform++) {
            PlanSearch.Config c = new PlanSearch.Config();
            boolean[] found = {false};
            c.onRoute = (k, y) -> found[0] = true;
            c.cancelled = () -> found[0] || late();
            PlanSearch.Result hop = new PlanSearch(world, null, last(), new Top(platform), c).run();
            assertNotNull("hop " + platform, hop.keys);
            append(hop.keys, hop.yaws);
            int[] still = new int[WAITS];
            Arrays.fill(still, FastMovement.SNEAK);
            append(still, new float[WAITS]);
            assertTrue("stands on " + platform, last().onGround);
        }
    }

    private boolean late() {
        return System.nanoTime() - began > LONGEST_NANOS;
    }

    private FastPlayer last() {
        return states[states.length - 1].copy();
    }

    private void append(int[] moreKeys, float[] moreYaws) {
        int from = keys.length;
        keys = Arrays.copyOf(keys, from + moreKeys.length);
        yaws = Arrays.copyOf(yaws, keys.length);
        System.arraycopy(moreKeys, 0, keys, from, moreKeys.length);
        System.arraycopy(moreYaws, 0, yaws, from, moreYaws.length);
        states = play(states[0], keys, yaws);
    }

    private FastPlayer[] play(FastPlayer from, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        FastPlayer p = from.copy();
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    private static int block(FastPlayer p) {
        return (int) Math.round((p.posX - 0.5) / APART);
    }

    private RouteTailWindows windows(List<PlanSearch.Given> offered, PlanSearch.Given route) {
        return new RouteTailWindows(t -> world, t -> null, new Top(PLATFORMS - 1), (played, t) -> new Top(block(played[t])), (a, b) -> a.posY == b.posY && block(a) == block(b), 2, this::late,
                (old, played, at, k, y, onto) -> null, (k, y) -> offered.add(new PlanSearch.Given(k, y)), states[0], route.keys, route.yaws);
    }

    @Test
    public void takesTheStopsOutAndStillLands() {
        List<PlanSearch.Given> offered = new ArrayList<PlanSearch.Given>();
        RouteTailWindows windows = windows(offered, new PlanSearch.Given(keys, yaws));
        while (windows.route().keys.length > keys.length - WAITS && windows.slice()) {
            Thread.yield();
        }
        assertFalse("some route is shorter", offered.isEmpty());
        int before = keys.length;
        for (PlanSearch.Given route : offered) {
            assertTrue("each one is shorter", route.keys.length < before);
            before = route.keys.length;
            FastPlayer[] played = play(states[0], route.keys, route.yaws);
            FastPlayer end = played[route.keys.length];
            assertTrue("lands", end.onGround && end.posY == 1.0 && block(end) == PLATFORMS - 1);
        }
        assertEquals(before, windows.route().keys.length);
    }

    @Test
    public void theTurnWaitsUntilTheRouteStandsStill() {
        AtomicInteger opened = new AtomicInteger();
        RouteTailTurn turn = new RouteTailTurn(2, route -> {
            opened.incrementAndGet();
            return windows(new ArrayList<PlanSearch.Given>(), route);
        });
        assertFalse(turn.slice(keys, yaws));
        assertFalse(turn.waits());
        assertEquals(0, opened.get());
    }
}

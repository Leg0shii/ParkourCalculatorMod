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
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class RouteChainBeamTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final int PLATFORMS = 5;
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

    private RouteChainBeam beam(List<PlanSearch.Given> offered) {
        return beam(offered, new HashSet<List<Integer>>());
    }

    private RouteChainBeam beam(List<PlanSearch.Given> offered, Set<List<Integer>> refused) {
        return beam(offered, refused, (at, k, y, onto, spare) -> null);
    }

    private RouteChainBeam beam(List<PlanSearch.Given> offered, Set<List<Integer>> refused, RouteChainBeam.Joins joins) {
        return new RouteChainBeam(t -> world, t -> null, new Top(PLATFORMS - 1), t -> new Top(block(states[t])), (a, b) -> a.posY == b.posY && block(a) == block(b),
                this::late, joins, (k, y) -> {
                    lands(new PlanSearch.Given(k, y));
                    if (refused.contains(stops(k))) {
                        return false;
                    }
                    return offered.add(new PlanSearch.Given(k, y));
                }, new RouteChainBeam.Asked(), states, keys, yaws);
    }

    private void lands(PlanSearch.Given way) {
        FastPlayer end = play(states[0], way.keys, way.yaws)[way.keys.length];
        assertTrue(end.onGround);
        assertEquals(1.0, end.posY, 0.0);
        assertEquals(PLATFORMS - 1, block(end));
    }

    @Test
    public void leavesOutTheStopsOfTheOldRoute() {
        List<PlanSearch.Given> offered = new ArrayList<PlanSearch.Given>();
        RouteChainBeam beam = beam(offered);
        int most = keys.length - WAITS * (PLATFORMS - 1);
        while ((offered.isEmpty() || offered.get(offered.size() - 1).keys.length > most) && beam.slice()) {
            assertTrue(beam.note(), !late());
        }
        assertTrue(beam.note(), !offered.isEmpty());
        assertTrue(beam.note(), offered.get(offered.size() - 1).keys.length <= most);
    }

    @Test
    public void putsGainsFromDifferentPlacesTogether() {
        List<PlanSearch.Given> offered = new ArrayList<PlanSearch.Given>();
        RouteChainBeam beam = beam(offered);
        List<Integer> stops = stopsAt();
        beam.arrived(without(stops.get(0)));
        beam.arrived(without(stops.get(2)));
        assertEquals(keys.length - 1, offered.get(0).keys.length);
        assertEquals(keys.length - 2, offered.get(offered.size() - 1).keys.length);
    }

    @Test
    public void leavesOutAPieceThatDoesNotFitTheOthers() {
        List<PlanSearch.Given> offered = new ArrayList<PlanSearch.Given>();
        List<Integer> stops = stopsAt();
        Set<List<Integer>> refused = new HashSet<List<Integer>>();
        refused.add(stops(without(stops.get(0), stops.get(2)).keys));
        refused.add(stops(without(stops.get(0), stops.get(1), stops.get(2)).keys));
        RouteChainBeam beam = beam(offered, refused);
        beam.arrived(without(stops.get(0)));
        beam.arrived(without(stops.get(2)));
        assertEquals(keys.length - 1, offered.get(offered.size() - 1).keys.length);
        beam.arrived(without(stops.get(1)));
        assertEquals(keys.length - 2, offered.get(offered.size() - 1).keys.length);
    }

    private static List<Integer> stops(int[] keys) {
        List<Integer> out = new ArrayList<Integer>();
        int still = 0;
        for (int key : keys) {
            if (key == FastMovement.SNEAK) {
                still++;
            } else if (still > 0) {
                out.add(still);
                still = 0;
            }
        }
        return out;
    }

    private List<Integer> stopsAt() {
        List<Integer> stops = new ArrayList<Integer>();
        for (int t = 1; t < keys.length; t++) {
            if (keys[t - 1] == FastMovement.SNEAK && keys[t] != FastMovement.SNEAK) {
                stops.add(t - 1);
            }
        }
        return stops;
    }

    private PlanSearch.Given without(int first, int... more) {
        PlanSearch.Given out = without(first);
        for (int i = 0; i < more.length; i++) {
            int[] k = new int[out.keys.length - 1];
            float[] y = new float[k.length];
            int tick = more[i] - i - 1;
            for (int t = 0; t < k.length; t++) {
                k[t] = out.keys[t < tick ? t : t + 1];
                y[t] = out.yaws[t < tick ? t : t + 1];
            }
            out = new PlanSearch.Given(k, y);
        }
        return out;
    }

    private PlanSearch.Given without(int tick) {
        int[] k = new int[keys.length - 1];
        float[] y = new float[k.length];
        for (int i = 0; i < k.length; i++) {
            k[i] = keys[i < tick ? i : i + 1];
            y[i] = yaws[i < tick ? i : i + 1];
        }
        return new PlanSearch.Given(k, y);
    }

    @Test
    public void blocksOfTheSameHeightAreDifferentPlaces() {
        RouteChainMap chart = new RouteChainMap(world, states[0], Collections.singletonList(new Top(PLATFORMS - 1).region()), 1, this::late);
        chart.aim(new Top(PLATFORMS - 1).region());
        RouteChainWalk.Places places = new RouteChainSeams.Blocks(chart.map, chart);
        double left = Double.MAX_VALUE;
        FastPlayer last = states[0];
        for (FastPlayer p : states) {
            if (p.onGround && block(p) != block(last)) {
                assertFalse(places.same(last, p));
                assertTrue(places.same(p, p.copy()));
                assertTrue(places.left(p) < left);
                left = places.left(p);
                last = p;
            }
        }
        assertEquals(PLATFORMS - 1, block(last));
    }

    private int hopOnTheSpotTwice() {
        int[] hop = new int[14];
        hop[0] = FastMovement.JUMP;
        int[] routeKeys = keys;
        float[] routeYaws = yaws;
        FastPlayer start = states[0];
        keys = new int[0];
        yaws = new float[0];
        states = new FastPlayer[]{start};
        append(hop, new float[hop.length]);
        append(hop, new float[hop.length]);
        append(routeKeys, routeYaws);
        int landed = 1;
        while (!states[landed].onGround) {
            landed++;
        }
        return landed;
    }

    @Test
    public void ownHopOnTheSameBlockIsNoSoonerArrival() {
        int landed = hopOnTheSpotTwice();
        RouteChainBeam beam = beam(new ArrayList<PlanSearch.Given>());
        assertFalse(beam.meet(states[landed].copy(), Arrays.copyOf(keys, landed), Arrays.copyOf(yaws, landed)));
        FastPlayer beside = states[landed].copy();
        beside.posX += 0.25;
        assertTrue(beam.meet(beside, Arrays.copyOf(keys, landed), Arrays.copyOf(yaws, landed)));
    }

    @Test
    public void aSectionOverTwoBlocksIsJoinedAtBoth() {
        Set<Integer> onto = new HashSet<Integer>();
        RouteChainBeam beam = beam(new ArrayList<PlanSearch.Given>(), new HashSet<List<Integer>>(), (at, k, y, to, spare) -> {
            assertEquals(block(states[to]), block(at));
            onto.add(to);
            return null;
        });
        while (onto.size() < 2 && !late()) {
            onto.clear();
            assertTrue(beam.note(), beam.slice());
        }
        assertEquals(2, onto.size());
    }
}

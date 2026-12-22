package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class RouteEarlierTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final long STUCK_NANOS = 20_000_000_000L;

    private final RouteEarlier.Config config = new RouteEarlier.Config();
    private final List<RouteEarlier.Offer> offers = new ArrayList<RouteEarlier.Offer>();
    private final FastPlayer from = new FastPlayer();
    private final long began = System.nanoTime();
    private FastWorld[] worlds = {course()};
    private ConstraintGoal goal = on(9, 1, 2.0);
    private int[] keys = new int[0];
    private float[] yaws = new float[0];

    @Before
    public void standOnTheRunway() {
        new Movement189(worlds[0]).setPosition(from, 0.5, 1.0, 0.5);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        config.onOffer = offers::add;
        config.cancelled = this::stuck;
    }

    @After
    public void leavesNoThreadBehind() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            assertFalse(t.getName(), t.isAlive() && (t.getName().equals("pkc-route-earlier-search") || t.getName().startsWith("pkc-route-swap-")));
        }
        assertFalse(stuck());
    }

    private boolean stuck() {
        return System.nanoTime() - began > STUCK_NANOS;
    }

    private static FastWorld course() {
        FastWorld world = new FastWorld(-20, -10, -20, 40, 30, 20);
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(6, 0, 0, STONE);
        world.set(9, 1, 1, STONE);
        return world;
    }

    private static ConstraintGoal on(double x, double z, double y) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, x - 0.3, x + 1.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, z - 0.3, z + 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
        return new ConstraintGoal(box, y);
    }

    private FastWorld worldAt(int row) {
        return worlds[Math.min(row, worlds.length - 1)];
    }

    private FastPlayer after(int[] k, float[] y) {
        FastPlayer p = from.copy();
        for (int i = 0; i < k.length; i++) {
            p.yaw = y[i];
            new Movement189(worldAt(i)).tick(p, k[i]);
        }
        return p;
    }

    private void idle(int rows) {
        keys = Arrays.copyOf(keys, keys.length + rows);
        yaws = Arrays.copyOf(yaws, yaws.length + rows);
    }

    private int route(ConstraintGoal to) {
        FastWorld[] later = Arrays.copyOfRange(worlds, Math.min(keys.length, worlds.length - 1), worlds.length);
        PlanSearch.Result r = new PlanSearch(later[0], later, after(keys, yaws), to, new PlanSearch.Config()).run();
        assertTrue(r.note, r.found);
        int at = keys.length;
        idle(r.ticks);
        System.arraycopy(r.keys, 0, keys, at, r.ticks);
        System.arraycopy(r.yaws, 0, yaws, at, r.ticks);
        return r.ticks;
    }

    private RouteEarlier earlier(int olderRows) {
        return new RouteEarlier(worlds, from, keys, yaws, olderRows, goal, config);
    }

    private void assertLands(RouteEarlier search, RouteEarlier.Offer offer, int olderRows) {
        int[] k = search.keys(offer);
        float[] y = search.yaws(offer);
        int first = olderRows - offer.rowsBack;
        assertTrue(offer.toString(), offer.sooner > 0 && offer.rowsBack > 0 && first >= 0);
        assertEquals(keys.length - offer.sooner, k.length);
        assertEquals(k.length, y.length);
        assertArrayEquals(Arrays.copyOf(keys, first), Arrays.copyOf(k, first));
        assertArrayEquals(Arrays.copyOf(yaws, first), Arrays.copyOf(y, first), 0.0F);
        assertArrayEquals(offer.keys, Arrays.copyOfRange(k, first, k.length));
        assertArrayEquals(offer.yaws, Arrays.copyOfRange(y, first, y.length), 0.0F);
        assertTrue(offer.toString(), WaveRoute.reach(goal).reached(after(k, y)));
    }

    private void assertGrowing(RouteEarlier.Offer last) {
        for (int i = 1; i < offers.size(); i++) {
            assertTrue(offers.get(i).sooner > offers.get(i - 1).sooner);
        }
        assertSame(last, offers.get(offers.size() - 1));
    }

    @Test
    public void anOfferNamesHowManyOldLandingsItLeavesOut() {
        idle(6);
        route(goal);
        RouteEarlier search = earlier(6);
        RouteEarlier.Offer offer = search.search();
        assertNotNull(offer);
        assertEquals(0, search.skipped(new RouteEarlier.Offer(6, 0, keys, yaws)));
        assertTrue(search.skipped(new RouteEarlier.Offer(6, 0, new int[keys.length], new float[keys.length])) > 0);
    }

    @Test
    public void aClumsyStretchGivesOffersThatLandExactly() {
        idle(6);
        route(goal);
        RouteEarlier search = earlier(9);
        RouteEarlier.Offer offer = search.search();
        assertNotNull(search.note(), offer);
        assertTrue(offer.toString(), offer.sooner >= 6);
        assertGrowing(offer);
        for (RouteEarlier.Offer o : offers) {
            assertLands(search, o, 9);
        }
        assertEquals(offer.toString(), search.brief());
        assertTrue(search.note(), search.note().startsWith(search.brief() + ", plans ["));
    }

    @Test
    public void aPlanFromTheLastContactLeavesTheRowsBeforeItAlone() {
        int lead = route(on(6, 0, 1.0));
        idle(6);
        int older = keys.length;
        route(goal);
        config.swaps = false;
        config.near = new int[0];
        config.mostContacts = 1;
        RouteEarlier search = earlier(older);
        RouteEarlier.Offer offer = search.search();
        assertNotNull(search.note(), offer);
        assertEquals(older - lead, offer.rowsBack);
        assertTrue(offer.toString(), offer.sooner >= 6);
        assertLands(search, offer, older);
    }

    @Test
    public void aSwapNamesOnlyTheRowsFromTheFirstChangedOne() {
        worlds[0].set(9, 1, 1, AIR);
        worlds[0].set(10, 0, 0, STONE);
        worlds[0].set(14, 0, 0, STONE);
        route(on(10, 0, 1.0));
        idle(5);
        goal = on(14, 0, 1.0);
        int older = keys.length;
        route(goal);
        config.plans = false;
        config.threads = 1;
        RouteEarlier search = earlier(older);
        RouteEarlier.Offer offer = search.search();
        assertNotNull(search.note(), offer);
        assertTrue(offers.toString(), offers.get(0).rowsBack < older);
        for (RouteEarlier.Offer o : offers) {
            assertLands(search, o, older);
            int at = older - o.rowsBack;
            assertTrue(o.toString(), o.keys[0] != keys[at] || o.yaws[0] != yaws[at]);
        }
        assertGrowing(offer);
    }

    @Test
    public void swapsStartOnlyBeforeTheRoute() {
        worlds[0].set(9, 1, 1, AIR);
        worlds[0].set(10, 0, 0, STONE);
        worlds[0].set(14, 0, 0, STONE);
        int first = route(on(6, 0, 1.0));
        route(on(10, 0, 1.0));
        idle(5);
        goal = on(14, 0, 1.0);
        route(goal);
        ContactSwap.Config c = new ContactSwap.Config();
        c.cancelled = this::stuck;
        c.longest = keys.length - first;
        ContactSwap.Result anywhere = new ContactSwap(worlds[0], worlds, from, goal, c).improve(keys, yaws);
        assertTrue(anywhere.note, anywhere.keys.length < keys.length);
        assertTrue(anywhere.note, anywhere.note.contains(first + "-" + keys.length + " "));
        c.fromBefore = first;
        c.longest = keys.length - 1;
        ContactSwap.Result before = new ContactSwap(worlds[0], worlds, from, goal, c).improve(keys, yaws);
        assertFalse(before.note, before.note.contains(first + "-" + keys.length + " "));
        c.fromBefore = 0;
        assertArrayEquals(keys, new ContactSwap(worlds[0], worlds, from, goal, c).improve(keys, yaws).keys);
    }

    @Test
    public void anOptimalRunGivesNoOffer() {
        int ticks = route(on(6, 0, 1.0));
        goal = on(6, 0, 1.0);
        config.near = new int[]{4, 8, 12};
        RouteEarlier search = earlier(12);
        assertTrue(ticks > 12);
        assertNull(search.note(), search.search());
        assertTrue(offers.isEmpty());
        assertEquals("nothing sooner", search.brief());
        assertTrue(search.note(), search.note().startsWith("nothing sooner, plans [4 back"));
    }

    @Test
    public void rowsThatDoNotLandGiveOnlyTheReason() {
        idle(4);
        route(goal);
        keys = Arrays.copyOf(keys, keys.length - 1);
        yaws = Arrays.copyOf(yaws, yaws.length - 1);
        RouteEarlier search = earlier(4);
        assertNull(search.search());
        assertTrue(offers.isEmpty());
        assertEquals("the older rows with the route do not land", search.brief());
    }

    @Test
    public void aCancelBeforeTheStartSearchesNothing() {
        idle(6);
        route(goal);
        config.cancelled = () -> true;
        RouteEarlier search = earlier(6);
        assertNull(search.search());
        assertTrue(offers.isEmpty());
    }

    @Test
    public void aCancelOnTheFirstOfferEndsTheSearchWithIt() {
        idle(6);
        route(goal);
        AtomicBoolean cancel = new AtomicBoolean();
        config.cancelled = () -> cancel.get() || stuck();
        config.swaps = false;
        config.threads = 1;
        config.near = new int[]{4, 6};
        config.onOffer = o -> {
            offers.add(o);
            cancel.set(true);
        };
        RouteEarlier search = earlier(6);
        RouteEarlier.Offer offer = search.search();
        assertEquals(1, offers.size());
        assertSame(offers.get(0), offer);
        assertLands(search, offer, 6);
    }

    @Test
    public void aCancelReachesASliceThatStillRuns() {
        route(goal);
        config.firstWork = Long.MAX_VALUE / 4;
        config.swaps = false;
        config.threads = 1;
        config.near = new int[]{4};
        AtomicInteger asked = new AtomicInteger();
        config.cancelled = () -> asked.incrementAndGet() < 0;
        RouteEarlier whole = earlier(4);
        assertNull(whole.search());
        assertTrue(whole.note(), whole.note().contains("dry"));
        int enough = asked.get() / 2;
        assertTrue("" + enough, enough > 4);
        asked.set(0);
        config.cancelled = () -> asked.incrementAndGet() > enough;
        RouteEarlier cut = earlier(4);
        assertNull(cut.search());
        assertTrue(asked.get() > enough);
        assertFalse(cut.note(), cut.note().contains("dry"));
    }

    @Test
    public void aFailingListenerEndsEveryThread() {
        idle(6);
        route(goal);
        config.onOffer = o -> {
            throw new IllegalArgumentException("listener");
        };
        try {
            earlier(6).search();
            fail();
        } catch (IllegalStateException e) {
            assertEquals("earlier start search failed", e.getMessage());
        }
    }

    @Test
    public void everyRowRunsInItsOwnWorld() {
        FastWorld open = course();
        FastWorld gone = course();
        gone.set(6, 0, 0, AIR);
        idle(4);
        route(goal);
        int older = 8;
        config.near = new int[]{8};
        int leaves = 0;
        FastPlayer p = from.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            new Movement189(open).tick(p, keys[i]);
            leaves = p.onGround && p.posX > 5.0 && p.posY < 1.5 ? i + 1 : leaves;
        }
        assertTrue(leaves > older && leaves < keys.length);
        worlds = new FastWorld[keys.length + 1];
        Arrays.fill(worlds, open);
        Arrays.fill(worlds, leaves + 1, worlds.length, gone);
        assertTrue(WaveRoute.reach(goal).reached(after(keys, yaws)));
        for (int mode = 0; mode < 2; mode++) {
            offers.clear();
            config.plans = mode == 0;
            config.swaps = mode == 1;
            RouteEarlier search = earlier(older);
            RouteEarlier.Offer offer = search.search();
            assertNotNull(search.note(), offer);
            assertEquals(4, offer.sooner);
            for (RouteEarlier.Offer o : offers) {
                assertLands(search, o, older);
            }
        }
    }

    @Test
    public void theLineReadsWellForOneAndForMore() {
        assertEquals("arrives 1 tick sooner when it starts 1 row earlier", new RouteEarlier.Offer(1, 1, keys, yaws).toString());
        assertEquals("arrives 2 ticks sooner when it starts 7 rows earlier", new RouteEarlier.Offer(7, 2, keys, yaws).toString());
    }
}

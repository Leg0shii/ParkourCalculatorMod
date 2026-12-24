package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteStoreTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void routesComeBackAfterARestart() throws Exception {
        RouteStore first = opened("a");
        RouteKept kept = kept(1L, 10L, 5, 3.0);
        assertTrue(first.keep(kept));
        assertTrue(first.keep(kept(2L, 20L, 7, 1.0)));
        written();
        RouteStore second = opened("a");
        assertEquals(2, second.size());
        RouteKept back = second.to(1L).get(0);
        assertArrayEquals(kept.states, back.states);
        assertArrayEquals(kept.box, back.box);
        assertArrayEquals(kept.region, back.region, 0.0);
        assertEquals(5, back.route().rows.size());
        assertEquals(4.5, back.start().position.x, 0.0);
        assertEquals(3, back.at(13L));
        assertEquals(-1, back.at(99L));
    }

    @Test
    public void aShorterRouteTakesThePlaceAndALongerOneDoesNot() throws Exception {
        RouteStore store = opened("a");
        store.keep(kept(1L, 10L, 5, 3.0));
        assertFalse(store.keep(kept(1L, 10L, 6, 1.0)));
        assertTrue(store.keep(kept(1L, 10L, 4, 9.0)));
        assertEquals(1, store.to(1L).size());
        assertEquals(4, store.to(1L).get(0).ticks());
        assertFalse(store.keep(kept(1L, 10L, 4, 11.0)));
        assertTrue(store.keep(kept(1L, 10L, 4, 2.0)));
    }

    @Test
    public void aTornFileKeepsItsWholeRoutes() throws Exception {
        RouteStore first = opened("a");
        first.keep(kept(1L, 10L, 5, 3.0));
        first.keep(kept(2L, 20L, 5, 3.0));
        written();
        byte[] all = Files.readAllBytes(file());
        Files.write(file(), Arrays.copyOf(all, all.length - 9));
        RouteStore second = opened("a");
        assertEquals(1, second.size());
        second.keep(kept(3L, 30L, 5, 3.0));
        written();
        assertEquals(2, opened("a").size());
    }

    @Test
    public void aRouteThatCouldNotBeWrittenIsWrittenWithTheNextOne() throws Exception {
        RouteStore first = opened("a");
        Path inTheWay = file().resolve("in-the-way");
        Files.createDirectories(inTheWay);
        first.keep(kept(1L, 10L, 5, 3.0));
        written();
        Files.delete(inTheWay);
        Files.delete(file());
        first.keep(kept(2L, 20L, 5, 3.0));
        written();
        assertEquals(2, opened("a").size());
        Files.write(file(), Arrays.copyOf(Files.readAllBytes(file()), 20));
        first.keep(kept(3L, 30L, 5, 3.0));
        written();
        assertEquals(3, opened("a").size());
    }

    @Test
    public void aForeignFileIsReplaced() throws Exception {
        Files.createDirectories(file().getParent());
        Files.write(file(), new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12});
        RouteStore store = opened("a");
        assertEquals(0, store.size());
        store.keep(kept(1L, 10L, 5, 3.0));
        written();
        assertEquals(1, opened("a").size());
    }

    @Test
    public void nearRoutesNeedTheSamePlaceGoalAndRules() throws Exception {
        RouteStore store = opened("a");
        store.keep(kept(1L, 10L, 5, 3.0));
        double[] goal = {0, 1, 2, 3, 4, 5};
        assertEquals(1, store.near(new Vec3dCore(4, 5, 6), goal, "r", 3.0, 6).size());
        assertEquals(1, store.near(new Vec3dCore(4, 5, 6), new double[]{1, 1, 2, 4, 4, 5}, "r", 3.0, 6).size());
        assertEquals(0, store.near(new Vec3dCore(4, 5, 6), new double[]{9, 1, 2, 12, 4, 5}, "r", 3.0, 6).size());
        assertEquals(0, store.near(new Vec3dCore(40, 5, 6), goal, "r", 3.0, 6).size());
        assertEquals(0, store.near(new Vec3dCore(4, 5, 6), goal, "other", 3.0, 6).size());
    }

    private Path file() {
        return folder.getRoot().toPath().resolve(".cache").resolve("routes.bin");
    }

    private RouteStore opened(String build) {
        RouteStore store = new RouteStore(folder.getRoot().toPath(), build);
        store.open();
        waitUntilLoaded(store);
        return store;
    }

    private static void waitUntilLoaded(RouteStore store) {
        long late = System.currentTimeMillis() + 5_000L;
        while (!store.isLoaded() && System.currentTimeMillis() < late) Thread.yield();
        assertTrue(store.isLoaded());
    }

    private void written() throws IOException, InterruptedException {
        long size = -1L;
        int still = 0;
        for (int i = 0; i < 200 && still < 10; i++) {
            long now = file().toFile().length();
            still = now == size && now > 12L ? still + 1 : 0;
            size = now;
            Thread.sleep(10L);
        }
    }

    private static RouteKept kept(long goal, long state, int ticks, double rough) {
        RouteKept k = new RouteKept();
        k.goal = goal;
        k.blocks = 7L;
        k.box = new int[]{0, 0, 0, 9, 9, 9};
        k.region = new double[]{0, 1, 2, 3, 4, 5};
        k.finished = true;
        k.build = "a";
        k.rules = "r";
        k.states = new long[ticks];
        for (int i = 0; i < ticks; i++) k.states[i] = state + i;
        k.rough = rough;
        FastRoute.Start start = new FastRoute.Start(new Vec3dCore(4.5, 5, 6), new Vec3dCore(0, 0, 0), 90f, null);
        k.start = RouteHelperWire.pack(out -> RouteHelperWire.start(out, start));
        List<InputRow> rows = new ArrayList<InputRow>();
        for (int i = 0; i < ticks; i++) rows.add(new InputRow());
        RouteHelperWire.Route route = new RouteHelperWire.Route();
        route.rows = rows;
        k.route = RouteHelperWire.pack(out -> RouteHelperWire.route(out, route));
        k.state = RouteHelperWire.pack(out -> RouteHelperWire.state(out, new RouteHelperWire.State()));
        return k;
    }
}

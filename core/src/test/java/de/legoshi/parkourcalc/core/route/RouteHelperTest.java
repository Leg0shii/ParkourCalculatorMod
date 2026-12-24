package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteHelperTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[] {0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[] {0, 0, 0, 1, 0.5, 1});

    private static DataInputStream in(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private static List<InputRow> rows() {
        InputRow plain = new InputRow();
        InputRow full = new InputRow();
        for (InputRow.Key key : InputRow.Key.ALL) full.setKeyActive(key, true);
        full.setYaw(-12.34567f);
        full.setPitch(45.5f);
        full.setYawLocked(true);
        full.setHotbarSlot(3);
        full.setSpeedAmplifier(2);
        full.setJumpBoostAmplifier(1);
        InputRow zero = new InputRow();
        zero.setYaw(0f);
        return new ArrayList<InputRow>(Arrays.asList(plain, full, zero));
    }

    private static void assertSame(List<InputRow> sent, List<InputRow> got) {
        assertEquals(sent.size(), got.size());
        assertEquals(sent.size(), new RouteJoint.Written(sent).untouchedBefore(got, got.size()));
    }

    @Test
    public void aPressArrivesAsItWasSent() throws IOException {
        RouteHelperWire.Press p = new RouteHelperWire.Press();
        p.run = 7;
        p.first = 90;
        p.start = 92;
        p.end = 93;
        p.spanRows = 1;
        p.threads = 5;
        p.lead = 2;
        p.span = true;
        p.presses = true;
        p.box = new int[] {-3, 60, -9, 20, 80, 11};
        p.rows = rows();
        p.pitches.addAll(Arrays.asList(1.5f, null, -90f));
        p.constraints.add(Arrays.asList(Constraint.scalar(Constraint.Field.X, Constraint.Op.GE, 0.1 + 0.2),
                Constraint.range(Constraint.Field.Z, -1.3, 2.3, true, false)));
        p.constraints.add(Collections.<Constraint>emptyList());
        p.overrides.add(new BlockOverride(3, 9, -1, 64, 5, "minecraft:stone", "minecraft:air", true));
        p.trims = true;
        p.keepsLater = true;
        p.goalAtEnd = true;
        p.hint = rows();
        p.after = new FastRoute.Start(new Vec3dCore(5.0, 6.0, 7.0), new Vec3dCore(0.0, 0.0, 0.0), 1f, null);
        p.starts.add(null);
        p.starts.add(new FastRoute.Start(new Vec3dCore(1.0 / 3.0, 64.0, -7.7), new Vec3dCore(0.1, -0.0784000015258789, 1e-17), -179.99f, null));
        byte[] sent = RouteHelperWire.pack(b -> RouteHelperWire.press(b, p));
        RouteHelperWire.Press got = RouteHelperWire.press(in(sent));
        assertArrayEquals(sent, RouteHelperWire.pack(b -> RouteHelperWire.press(b, got)));
        assertSame(p.rows, got.rows);
        assertEquals(p.lead, got.lead);
        assertEquals(p.pitches, got.pitches);
        assertNull(got.starts.get(0));
        assertTrue(got.goalAtEnd);
        assertSame(p.hint, got.hint);
        assertEquals(7.0, got.after.position.z, 0.0);
        assertEquals(1.0 / 3.0, got.starts.get(1).position.x, 0.0);
        assertEquals(0.1 + 0.2, got.constraints.get(0).get(0).getValue(), 0.0);
        assertTrue(got.constraints.get(1).isEmpty());
    }

    @Test
    public void aWorldArrivesBlockByBlock() throws IOException {
        FastWorld w = new FastWorld(-20, 60, -5, 15, 75, 30).play(MovementRules.forVersion("1.8.9"));
        for (int i = 0; i < 400; i++) w.set(-20 + i * 7 % 36, 60 + i * 5 % 16, -5 + i * 11 % 36, i % 3 == 0 ? SLAB : STONE);
        FastWorld got = RouteHelperWire.world(in(RouteHelperWire.pack(b -> RouteHelperWire.world(b, w))));
        assertEquals(w.rules().version, got.rules().version);
        for (int y = w.minY(); y <= w.maxY(); y++) {
            for (int z = w.minZ(); z <= w.maxZ(); z++) {
                for (int x = w.minX(); x <= w.maxX(); x++) {
                    BlockKind a = w.at(x, y, z);
                    BlockKind b = got.at(x, y, z);
                    assertEquals(a.id, b.id);
                    assertEquals(a.boxCount, b.boxCount);
                    assertArrayEquals(a.boxes, b.boxes, 0.0);
                }
            }
        }
        assertNull(RouteHelperWire.world(in(RouteHelperWire.pack(b -> RouteHelperWire.world(b, null)))));
    }

    @Test
    public void theProcessEndsWhenTheGameIsGone() throws Exception {
        Process p = new ProcessBuilder(new File(new File(System.getProperty("java.home"), "bin"), "java").getPath(), "-Xmx128m", "-cp",
                System.getProperty("java.class.path"), RouteHelperMain.class.getName()).start();
        try {
            RouteHelperWire.Message m = RouteHelperWire.receive(new DataInputStream(p.getInputStream()));
            assertEquals(RouteHelperWire.READY, m.type);
            assertEquals(RouteHelperWire.VERSION, m.in.readInt());
            RouteHelperWire.send(new DataOutputStream(p.getOutputStream()), RouteHelperWire.STOP, new byte[0]);
            assertFalse(p.waitFor(300L, TimeUnit.MILLISECONDS));
            p.getOutputStream().close();
            assertTrue(p.waitFor(20L, TimeUnit.SECONDS));
        } finally {
            p.destroy();
        }
    }

    @Test
    public void theMemoryFollowsWhatIsFree() {
        assertEquals(900L, RouteHelper.memory(32_000L, 20_000L, false, 4));
        assertEquals(900L, RouteHelper.memory(8_000L, 5_000L, false, 4));
        assertEquals(2500L, RouteHelper.memory(32_000L, 20_000L, false, 14));
        assertEquals(700L, RouteHelper.memory(8_000L, 1_400L, false, 4));
        assertEquals(900L, RouteHelper.memory(8_000L, -1L, false, 4));
        assertEquals(900L, RouteHelper.memory(32_000L, 20_000L, true, 4));
    }

    @Test
    public void aSmallProcessOnlyStartsWhenTheGameHasLessRoom() {
        assertFalse(RouteHelper.isWorthIt(RouteHelper.memory(16_000L, 1_196L, false, 16), 4_900L));
        assertTrue(RouteHelper.isWorthIt(RouteHelper.memory(16_000L, 1_800L, false, 16), 4_900L));
        assertTrue(RouteHelper.isWorthIt(700L, 500L));
        assertFalse(RouteHelper.isWorthIt(400L, 300L));
    }

    @Test
    public void manyCoresCleanWithMoreThreads() {
        assertEquals(1, RouteHelper.cleaners(2));
        assertEquals(2, RouteHelper.cleaners(4));
        assertEquals(4, RouteHelper.cleaners(12));
        assertEquals(8, RouteHelper.cleaners(16));
        assertEquals(12, RouteHelper.cleaners(32));
    }

    @Test
    public void aFolderWithForeignLettersIsNeverNamed() {
        String root = File.separator + "\u0444\u043e\u0442\u043e a" + File.separator;
        List<String> places = Arrays.asList(root + "mods" + File.separator + "pkc.jar", root + "libs" + File.separator + "gson.jar");
        RouteHelper.Home home = RouteHelper.Home.of(places, true);
        assertEquals(new File(root).getAbsoluteFile(), home.directory);
        assertEquals("mods" + File.separator + "pkc.jar" + File.pathSeparator + "libs" + File.separator + "gson.jar", home.path);
        assertEquals(String.join(File.pathSeparator, places), RouteHelper.Home.of(places, false).path);
    }
}

package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class RouteBlocksTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[] {0, 0, 0, 1, 1, 1});
    private static final BlockKind ICE = BlockKind.of("minecraft:ice", 0, 0.98F, new double[] {0, 0, 0, 1, 1, 1});
    private static final int TICKS = 20;

    private final FastWorld world = new FastWorld(-60, -40, -60, 60, 40, 60);
    private final int[] box = RouteBlocks.box(Arrays.asList(new Vec3dCore(0.5, 0.0, 0.5), new Vec3dCore(6.5, 1.0, 0.5)),
            new AABB(new Vec3dCore(6.0, 1.0, 0.0), new Vec3dCore(7.0, Double.NaN, Double.POSITIVE_INFINITY)));

    private long hash(int patchedFrom) {
        return RouteBlocks.hash(new ArrayWorldAccess(world, null), box, tick -> tick < patchedFrom ? Collections.<BlockPatch>emptyList()
                : Collections.singletonList(new BlockPatch(2, 0, 0, "minecraft:stone", "minecraft:air")), 100, TICKS, () -> false);
    }

    @Test
    public void onlyBlocksNearTheWayCount() {
        world.set(0, -1, 0, STONE);
        long before = hash(1000);
        assertEquals(before, hash(1000));
        world.set(-30, 0, 0, STONE);
        assertEquals(before, hash(1000));
        world.set(6, 5, 3, STONE);
        long one = hash(1000);
        assertNotEquals(before, one);
        world.set(6, 5, 3, ICE);
        assertNotEquals(one, hash(1000));
        world.set(6, 5, 3, BlockKind.EMPTY);
        assertEquals(before, hash(1000));
    }

    @Test
    public void aBlockPlacedDuringTheWayCountsWithItsTick() {
        world.set(0, -1, 0, STONE);
        assertNotEquals(hash(1000), hash(110));
        assertNotEquals(hash(109), hash(110));
        assertEquals(hash(1000), hash(100 + TICKS + 1));
    }

    @Test
    public void aStoppedReadIsUnknown() {
        assertEquals(RouteBlocks.UNKNOWN, RouteBlocks.hash(new ArrayWorldAccess(world, null), box, tick -> Collections.<BlockPatch>emptyList(), 0, TICKS, () -> true));
    }

    @Test
    public void aBlockChangedSinceTheReadIsSeen() {
        ArrayWorldAccess mc = new ArrayWorldAccess(world, null);
        world.set(0, -1, 0, STONE);
        RouteBlocks.Shown shown = new RouteBlocks.Shown(Collections.<BlockPatch>emptyList(),
                mc.snapshotFastWorld(box[0], box[1], box[2], box[3], box[4], box[5], Collections.<BlockPatch>emptyList()));
        assertTrue(shown.stillThere(mc, () -> false));
        world.set(6, 5, 3, STONE);
        assertFalse(shown.stillThere(mc, () -> false));
        assertTrue(shown.stillThere(mc, () -> true));
        world.set(6, 5, 3, BlockKind.EMPTY);
        assertTrue(shown.stillThere(mc, () -> false));
    }
}

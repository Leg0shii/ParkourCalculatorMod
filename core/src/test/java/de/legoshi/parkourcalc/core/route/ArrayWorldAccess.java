package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

public class ArrayWorldAccess implements MinecraftAccess {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});

    private static final long MOST_MILLIS = 60_000L;

    private final FastWorld world;
    final FastSimulator sim;

    public ArrayWorldAccess(FastWorld world, FastSimulator sim) {
        this.world = world;
        this.sim = sim;
    }

    static void untilDone(RouteSearchController search) {
        long late = System.currentTimeMillis() + MOST_MILLIS;
        while (search.isRunning() && System.currentTimeMillis() < late) {
            search.poll();
            LockSupport.parkNanos(1_000_000L);
        }
    }

    static FastWorld floor(int endX) {
        FastWorld world = new FastWorld(-12, -10, -12, 32, 20, 12);
        fill(world, -10, -1, -10, endX, 0, 10);
        return world;
    }

    static void fill(FastWorld world, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int y = y0; y < y1; y++) {
            for (int z = z0; z < z1; z++) {
                for (int x = x0; x < x1; x++) world.set(x, y, z, STONE);
            }
        }
    }

    @Override
    public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
        FastWorld out = new FastWorld(x0, y0, z0, x1, y1, z1);
        for (int y = Math.max(y0, world.minY()); y <= Math.min(y1, world.maxY()); y++) {
            for (int z = Math.max(z0, world.minZ()); z <= Math.min(z1, world.maxZ()); z++) {
                for (int x = Math.max(x0, world.minX()); x <= Math.min(x1, world.maxX()); x++) {
                    BlockKind k = world.at(x, y, z);
                    if (k != BlockKind.EMPTY) out.set(x, y, z, k);
                }
            }
        }
        return out;
    }

    @Override
    public boolean isClimbable(int x, int y, int z) {
        return world.at(x, y, z).has(BlockKind.LADDER);
    }

    @Override
    public String describeBlockState(int x, int y, int z) {
        BlockKind k = world.at(x, y, z);
        return k == BlockKind.EMPTY ? "minecraft:air" : k.has(BlockKind.WATER) ? "minecraft:water" : k.id;
    }

    @Override
    public List<AABB> getBlockCollisionBoxes(int x, int y, int z) {
        BlockKind k = world.at(x, y, z);
        List<AABB> out = new ArrayList<AABB>();
        for (int i = 0; i < k.boxCount; i++) {
            out.add(new AABB(new Vec3dCore(x + k.boxes[i * 6], y + k.boxes[i * 6 + 1], z + k.boxes[i * 6 + 2]),
                    new Vec3dCore(x + k.boxes[i * 6 + 3], y + k.boxes[i * 6 + 4], z + k.boxes[i * 6 + 5])));
        }
        return out;
    }

    @Override
    public List<AABB> getCollisionBoxes(int x0, int y0, int z0, int x1, int y1, int z1) {
        List<AABB> out = new ArrayList<AABB>();
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) out.addAll(getBlockCollisionBoxes(x, y, z));
            }
        }
        return out;
    }

    @Override
    public Vec3dCore getPlayerPosition() {
        return sim.getCurrentPosition();
    }

    @Override
    public float getPlayerYaw() {
        return 0.0F;
    }

    @Override
    public float getPlayerPitch() {
        return 0.0F;
    }

    @Override
    public Vec3dCore getEyePosition() {
        return Vec3dCore.ZERO;
    }

    @Override
    public Vec3dCore getLookDirection() {
        return Vec3dCore.ZERO;
    }

    @Override
    public double getInsideBlockInset() {
        return 0.001;
    }

    @Override
    public boolean isMousePressedLeft() {
        return false;
    }

    @Override
    public boolean isMousePressedRight() {
        return false;
    }

    @Override
    public double getCursorScreenX() {
        return 0.0;
    }

    @Override
    public double getCursorScreenY() {
        return 0.0;
    }

    @Override
    public boolean isCtrlDown() {
        return false;
    }

    @Override
    public boolean isShiftDown() {
        return false;
    }

    @Override
    public boolean isReady() {
        return true;
    }

    @Override
    public boolean isSinglePlayer() {
        return true;
    }

    @Override
    public <T> T runOnServerThread(Supplier<T> task) {
        return task.get();
    }
}

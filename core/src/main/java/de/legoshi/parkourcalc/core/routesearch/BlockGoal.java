package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class BlockGoal implements RouteGoal {

    public enum Mode { STAND, ENTER }

    private static final double TOP_TOLERANCE = 1.0e-6;

    private final int x;
    private final int y;
    private final int z;
    private final Mode mode;
    private final List<AABB> boxes;
    private final AABB region;

    public BlockGoal(int x, int y, int z, Mode mode, List<AABB> collisionBoxes) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.boxes = collisionBoxes == null ? Collections.<AABB>emptyList() : new ArrayList<AABB>(collisionBoxes);
        this.mode = mode == Mode.STAND && this.boxes.isEmpty() ? Mode.ENTER : mode;
        this.region = this.mode == Mode.STAND ? topRegion(this.boxes) : cube(x, y, z);
    }

    public static BlockGoal auto(int x, int y, int z, List<AABB> collisionBoxes, boolean passable) {
        return new BlockGoal(x, y, z, passable ? Mode.ENTER : Mode.STAND, collisionBoxes);
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public Mode mode() {
        return mode;
    }

    @Override
    public AABB region() {
        return region;
    }

    @Override
    public boolean reached(RouteProbe probe) {
        Vec3dCore p = probe.position;
        if (mode == Mode.ENTER) {
            return overlapsXz(p, region) && p.y < region.max.y && p.y + RouteProbe.HEIGHT > region.min.y;
        }
        if (!probe.onGround) return false;
        for (AABB b : boxes) {
            if (Math.abs(p.y - b.max.y) <= TOP_TOLERANCE && overlapsXz(p, b)) return true;
        }
        return false;
    }

    private static boolean overlapsXz(Vec3dCore p, AABB b) {
        return p.x + RouteProbe.HALF_WIDTH > b.min.x && p.x - RouteProbe.HALF_WIDTH < b.max.x
                && p.z + RouteProbe.HALF_WIDTH > b.min.z && p.z - RouteProbe.HALF_WIDTH < b.max.z;
    }

    private static AABB cube(int x, int y, int z) {
        return new AABB(new Vec3dCore(x, y, z), new Vec3dCore(x + 1, y + 1, z + 1));
    }

    private static AABB topRegion(List<AABB> boxes) {
        double minX = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        double top = -Double.MAX_VALUE;
        for (AABB b : boxes) {
            minX = Math.min(minX, b.min.x);
            minZ = Math.min(minZ, b.min.z);
            maxX = Math.max(maxX, b.max.x);
            maxZ = Math.max(maxZ, b.max.z);
            top = Math.max(top, b.max.y);
        }
        return new AABB(new Vec3dCore(minX, top, minZ), new Vec3dCore(maxX, top, maxZ));
    }
}

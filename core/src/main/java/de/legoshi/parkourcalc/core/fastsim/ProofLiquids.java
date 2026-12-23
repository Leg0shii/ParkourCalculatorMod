package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;

final class ProofLiquids {
    private static final int ANGLES = 16;
    private static final double HALF = 0.3 + 1.0e-6;
    private static final double BODY = 1.8 + 1.0e-6;
    private static final double WET = 0.6 + 1.0e-6;
    private static final double RISE = 0.6;
    private static final double BOUNCE = 4.0;
    private static final double FALL = 3.92;
    private static final double NEAR = 0.31;
    private static final double ROOM = 0.05;
    private static final double BASIN_SPEED = 0.6;
    private static final int BASIN_TICKS = 2;
    private final ProofReach reach;
    private final ProofMap map;
    private final List<Block> blocks = new ArrayList<Block>();
    private final double rise;

    private static final class Block {
        final int x;
        final int y;
        final int z;
        final double top;
        final boolean basin;
        int back;

        Block(int x, int y, int z, double top, boolean basin) {
            this.basin = basin;
            this.x = x;
            this.y = y;
            this.z = z;
            this.top = top;
        }
    }

    ProofLiquids(List<FastWorld> worlds, double[] region, ProofSearch.Goal goal, ProofReach reach, FastPlayer start, int horizon, boolean slime) {
        this(worlds, region, goal, reach, start, horizon, slime, null);
    }

    ProofLiquids(List<FastWorld> worlds, double[] region, ProofSearch.Goal goal, ProofReach reach, FastPlayer start, int horizon, boolean slime, ProofMap map) {
        this.map = ExactWater.ON ? map : null;
        this.reach = reach;
        this.rise = slime ? BOUNCE : Math.max(ExactBlocksEffects.of(start, worlds.get(0)).climb, start.motionY);
        double speed = Math.hypot(start.motionX, start.motionZ);
        double fastest = speed;
        for (int t = 0; t < horizon; t++) fastest = Math.max(fastest, reach.farthest(t + 1, speed) - reach.farthest(t, speed));
        ProofSet first = ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ);
        for (int x = (int) Math.floor(region[0]); x <= region[3]; x++) {
            for (int z = (int) Math.floor(region[2]); z <= region[5]; z++) {
                for (int y = (int) Math.floor(region[1]) - 2; y <= region[4] + 2; y++) {
                    double top = Double.NEGATIVE_INFINITY;
                    for (FastWorld world : worlds) {
                        BlockKind kind = world.at(x, y, z);
                        if (kind.has(BlockKind.WEB)) top = Math.max(top, y + 1.0);
                        else if (this.map == null && kind.has(BlockKind.WATER | BlockKind.LAVA)) top = Math.max(top, y + WET);
                    }
                    if (top == Double.NEGATIVE_INFINITY) continue;
                    Block block = new Block(x, y, z, top, basin(worlds, x, y, z) && !holds(x, y, z, goal));
                    block.back = back(block, goal, fastest, horizon);
                    if (possible(block, first, start.posY, start.posY, start.motionY, horizon)) blocks.add(block);
                }
            }
        }
        if (start.inWeb) {
            Block block = new Block((int) Math.floor(start.posX), (int) Math.floor(start.posY), (int) Math.floor(start.posZ), Math.floor(start.posY) + 1.0, false);
            block.back = back(block, goal, fastest, horizon);
            blocks.add(block);
        }
    }

    int size() {
        return map == null ? blocks.size() : blocks.size() + map.pools();
    }

    private int back(Block b, ProofSearch.Goal goal, double fastest, int horizon) {
        double way = 0.0;
        for (int i = 0; i < ANGLES; i++) {
            double dx = StrictMath.cos(2.0 * Math.PI * i / ANGLES);
            double dz = StrictMath.sin(2.0 * Math.PI * i / ANGLES);
            way = Math.max(way, goal.least(dx, dz) + (b.basin ? inner(b, -dx, -dz) : least(b, -dx, -dz)));
        }
        int ticks = 1;
        while (ticks <= horizon && reach.farthest(ticks, b.basin ? BASIN_SPEED : fastest) < way) ticks++;
        double up = goal.y - b.top;
        double down = b.y - BODY - goal.y;
        return Math.max(ticks, up > 0.0 ? (int) Math.ceil(up / rise - 1.0e-6) : map != null ? sunk(down, horizon) : (int) Math.ceil(down / FALL));
    }

    private static int sunk(double down, int horizon) {
        double left = down - ProofMap.WEB_FALL;
        double v = 0.0;
        int n = 1;
        while (left > 0.0 && n <= horizon) {
            v = (v - 0.08) * 0.98;
            left += v - 1.0e-6;
            n++;
        }
        return n;
    }

    private static double inner(Block b, double dx, double dz) {
        return Math.min(dx * (b.x + 1 - HALF), dx * (b.x + HALF)) + Math.min(dz * (b.z + 1 - HALF), dz * (b.z + HALF));
    }

    private static boolean holds(int x, int y, int z, ProofSearch.Goal goal) {
        return goal.y >= y - 1 && goal.y <= y + 1 && goal.minX <= x + 1 + HALF && goal.maxX >= x - HALF && goal.minZ <= z + 1 + HALF && goal.maxZ >= z - HALF;
    }

    private static boolean basin(List<FastWorld> worlds, int x, int y, int z) {
        BlockKind own = worlds.get(0).at(x, y, z);
        if (own.has(BlockKind.WEB)) return false;
        for (FastWorld world : worlds) {
            if (world.at(x, y, z) != own || world.at(x, y - 1, z).has(BlockKind.SLIME)) return false;
            if (!full(world.at(x, y - 1, z)) || !full(world.at(x - 1, y, z)) || !full(world.at(x + 1, y, z))
                    || !full(world.at(x, y, z - 1)) || !full(world.at(x, y, z + 1))) return false;
        }
        return true;
    }

    private static boolean full(BlockKind kind) {
        if (kind.boxCount != 1) return false;
        double[] b = kind.boxes;
        return b[0] <= 0 && b[1] <= 0 && b[2] <= 0 && b[3] >= 1 && b[4] >= 1 && b[5] >= 1;
    }

    boolean late(double x, double z, double low, double high, double vy, int left) {
        for (Block b : blocks) {
            boolean leaps = !b.basin || vy > 0.0 || low + vy <= b.y + ROOM && high >= b.y + 1.0 - RISE - ROOM;
            if (left < b.back + (leaps ? 0 : BASIN_TICKS) || x < b.x - NEAR || x > b.x + 1 + NEAR || z < b.z - NEAR || z > b.z + 1 + NEAR) continue;
            if (low <= b.y + 2 && high >= b.y - 1) return false;
        }
        return true;
    }

    private static double least(Block b, double dx, double dz) {
        return Math.min(dx * (b.x - HALF), dx * (b.x + 1 + HALF)) + Math.min(dz * (b.z - HALF), dz * (b.z + 1 + HALF));
    }

    boolean possible(ProofNode node, double low, double high, int left) {
        return possible(node, low, high, node.vy, node.vy, left);
    }

    boolean possible(ProofNode node, double low, double high, double slow, double fast, int left) {
        return map != null && map.wets(node.set, low, high, slow, fast, node.ground, left) || beside(node.set, low, high, slow, fast, left);
    }

    boolean beside(ProofSet set, double low, double high, double slow, double fast, int left) {
        return !blocks.isEmpty() && (possible(set, low, high, slow, left) || slow != fast && possible(set, low, high, fast, left));
    }

    boolean possible(ProofSet set, double low, double high, double vy, int left) {
        for (Block b : blocks) if (possible(b, set, low, high, vy, left)) return true;
        return false;
    }

    private boolean possible(Block b, ProofSet set, double low, double high, double vy, int left) {
        int ticks = left - b.back;
        if (ticks < 0) return false;
        if (low > b.top) {
            double y = low;
            double v = Math.min(vy, 0.0);
            for (int t = 0; t < ticks && y > b.top; t++) {
                y += v - 1.0e-6;
                v = (v - 0.08) * 0.98;
            }
            if (y > b.top) return false;
        }
        if (high + Math.max(rise, vy) * ticks < b.y - BODY) return false;
        for (int i = 0; i < ANGLES; i++) {
            double dx = StrictMath.cos(2.0 * Math.PI * i / ANGLES);
            double dz = StrictMath.sin(2.0 * Math.PI * i / ANGLES);
            double far = set.support(dx, dz, 0.0) + reach.farthest(ticks, Math.max(0.0, set.supportSpeed(dx, dz)));
            if (far + 1.0e-6 < least(b, dx, dz)) return false;
        }
        return true;
    }
}

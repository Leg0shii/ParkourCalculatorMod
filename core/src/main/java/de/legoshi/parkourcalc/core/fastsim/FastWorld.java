package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class FastWorld {

    private final int x0, y0, z0, sx, sy, sz;
    private final char[] cells;
    private final List<BlockKind> palette = new ArrayList<BlockKind>();
    private final Map<BlockKind, Integer> index = new HashMap<BlockKind, Integer>();
    private BlockKind[] lookup = new BlockKind[0];
    private final int cx, cy, cz;
    private final long[] water;
    private final long[] lava;
    private final long[] waterNear;
    private final long[] lavaNear;
    private final byte[] chunkFlags;
    private final byte[] nearFlags;
    private final int fx, fy, fz;
    private final int wy;
    private final long[] boxed;
    private final long[] tall;
    private int version;
    private boolean overhanging;
    private MovementRules rules = MovementRules.V1_8_9;

    private static final int SPECIAL = BlockKind.WATER | BlockKind.LAVA | BlockKind.WEB | BlockKind.SOUL_SAND | BlockKind.LADDER;
    public static final int NEAR_BOXED = 1 << 6;
    public static final int NEAR_HATCH = 1 << 3;

    public FastWorld(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        this.x0 = minX;
        this.y0 = minY;
        this.z0 = minZ;
        this.sx = maxX - minX + 1;
        this.sy = maxY - minY + 1;
        this.sz = maxZ - minZ + 1;
        this.cells = new char[sx * sy * sz];
        this.cx = (sx + 3) >> 2;
        this.cy = (sy + 3) >> 2;
        this.cz = (sz + 3) >> 2;
        this.water = new long[(cx * cy * cz + 63) >> 6];
        this.lava = new long[water.length];
        this.waterNear = new long[water.length];
        this.lavaNear = new long[water.length];
        this.fx = (sx + 1) >> 1;
        this.fy = (sy + 3) >> 2;
        this.fz = (sz + 1) >> 1;
        this.chunkFlags = new byte[fx * fy * fz];
        this.nearFlags = new byte[chunkFlags.length];
        this.wy = (sy + 63) >> 6;
        this.boxed = new long[sx * sz * wy];
        this.tall = new long[boxed.length];
        intern(BlockKind.EMPTY);
    }

    private FastWorld(FastWorld o) {
        this.x0 = o.x0;
        this.y0 = o.y0;
        this.z0 = o.z0;
        this.sx = o.sx;
        this.sy = o.sy;
        this.sz = o.sz;
        this.cells = o.cells.clone();
        this.cx = o.cx;
        this.cy = o.cy;
        this.cz = o.cz;
        this.water = o.water.clone();
        this.lava = o.lava.clone();
        this.waterNear = o.waterNear.clone();
        this.lavaNear = o.lavaNear.clone();
        this.chunkFlags = o.chunkFlags.clone();
        this.nearFlags = o.nearFlags.clone();
        this.fx = o.fx;
        this.fy = o.fy;
        this.fz = o.fz;
        this.wy = o.wy;
        this.boxed = o.boxed.clone();
        this.tall = o.tall.clone();
        this.palette.addAll(o.palette);
        this.index.putAll(o.index);
        this.lookup = o.lookup.clone();
        this.rules = o.rules;
        this.overhanging = o.overhanging;
    }

    public MovementRules rules() {
        return rules;
    }

    public FastWorld play(MovementRules game) {
        rules = game;
        return this;
    }

    public List<String> dump(int ax, int ay, int az, int bx, int by, int bz) {
        List<String> out = new ArrayList<String>();
        for (int y = ay; y <= by; y++) {
            for (int z = az; z <= bz; z++) {
                for (int x = ax; x <= bx; x++) {
                    if (!contains(x, y, z)) {
                        out.add(x + " " + y + " " + z + " outside");
                        continue;
                    }
                    BlockKind k = at(x, y, z);
                    out.add(x + " " + y + " " + z + " " + (k == null ? "null" : k.id + ":" + k.meta + ":" + k.flags + ":" + k.slipperiness + ":"
                            + java.util.Arrays.toString(java.util.Arrays.copyOf(k.boxes, k.boxCount * 6))));
                }
            }
        }
        return out;
    }

    public FastWorld copy() {
        return new FastWorld(this);
    }

    public int minX() { return x0; }
    public int minY() { return y0; }
    public int minZ() { return z0; }
    public int maxX() { return x0 + sx - 1; }
    public int maxY() { return y0 + sy - 1; }
    public int maxZ() { return z0 + sz - 1; }

    public BlockKind at(int x, int y, int z) {
        int dx = x - x0, dy = y - y0, dz = z - z0;
        if (dx < 0 || dy < 0 || dz < 0 || dx >= sx || dy >= sy || dz >= sz) return BlockKind.EMPTY;
        return lookup[cells[(dy * sz + dz) * sx + dx]];
    }

    public void set(int x, int y, int z, BlockKind kind) {
        int dx = x - x0, dy = y - y0, dz = z - z0;
        if (dx < 0 || dy < 0 || dz < 0 || dx >= sx || dy >= sy || dz >= sz) return;
        cells[(dy * sz + dz) * sx + dx] = (char) intern(kind);
        version++;
        int word = (dz * sx + dx) * wy + (dy >> 6);
        if (kind.boxCount > 0) {
            boxed[word] |= 1L << dy;
        } else {
            boxed[word] &= ~(1L << dy);
        }
        if (kind.overhangs()) overhanging = true;
        boolean high = false;
        for (int q = 0; q < kind.boxCount; q++) {
            if (!(kind.boxes[q * 6 + 4] <= 1.0D)) high = true;
        }
        if (high) {
            tall[word] |= 1L << dy;
        } else {
            tall[word] &= ~(1L << dy);
        }
        int marks = (kind.flags & SPECIAL) | (kind.boxCount > 0 ? NEAR_BOXED : 0)
                | (kind.has(BlockKind.HATCH) ? NEAR_HATCH : 0);
        if (marks != 0) {
            int qx = dx >> 1, qy = dy >> 2, qz = dz >> 1;
            chunkFlags[(qy * fz + qz) * fx + qx] |= (byte) marks;
            for (int ny = Math.max(0, qy - 1); ny <= qy; ny++) {
                for (int nz = Math.max(0, qz - 1); nz <= qz; nz++) {
                    for (int nx = Math.max(0, qx - 1); nx <= qx; nx++) {
                        nearFlags[(ny * fz + nz) * fx + nx] |= (byte) marks;
                    }
                }
            }
        }
        if (kind.has(BlockKind.WATER) || kind.has(BlockKind.LAVA)) {
            int bit = ((dy >> 2) * cz + (dz >> 2)) * cx + (dx >> 2);
            if (kind.has(BlockKind.WATER)) {
                water[bit >> 6] |= 1L << bit;
                near(waterNear, dx >> 2, dy >> 2, dz >> 2);
            }
            if (kind.has(BlockKind.LAVA)) {
                lava[bit >> 6] |= 1L << bit;
                near(lavaNear, dx >> 2, dy >> 2, dz >> 2);
            }
        }
    }

    private void near(long[] bits, int x, int y, int z) {
        for (int ay = Math.max(0, y - 1); ay <= y; ay++) {
            for (int az = Math.max(0, z - 1); az <= z; az++) {
                for (int ax = Math.max(0, x - 1); ax <= x; ax++) {
                    int bit = (ay * cz + az) * cx + ax;
                    bits[bit >> 6] |= 1L << bit;
                }
            }
        }
    }

    public boolean mayHoldWater(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return marked(water, waterNear, minX, minY, minZ, maxX, maxY, maxZ);
    }

    public boolean mayHoldLava(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return marked(lava, lavaNear, minX, minY, minZ, maxX, maxY, maxZ);
    }

    public boolean overhanging() {
        return overhanging;
    }

    public int version() {
        return version;
    }

    public int near(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        int ax = minX - x0, ay = minY - y0, az = minZ - z0;
        int bx = maxX - x0, by = maxY - y0, bz = maxZ - z0;
        if (ax < 0) ax = 0;
        if (ay < 0) ay = 0;
        if (az < 0) az = 0;
        if (bx >= sx) bx = sx - 1;
        if (by >= sy) by = sy - 1;
        if (bz >= sz) bz = sz - 1;
        if (bx < ax || by < ay || bz < az) {
            return 0;
        }
        ax >>= 1;
        ay >>= 2;
        az >>= 1;
        bx >>= 1;
        by >>= 2;
        bz >>= 1;
        if (bx - ax <= 1 && by - ay <= 1 && bz - az <= 1) {
            return nearFlags[(ay * fz + az) * fx + ax];
        }
        int found = 0;
        for (int y = ay; y <= by; y++) {
            for (int z = az; z <= bz; z++) {
                int row = (y * fz + z) * fx;
                for (int x = ax; x <= bx; x++) {
                    found |= chunkFlags[row + x];
                }
            }
        }
        return found;
    }

    public boolean tallAt(int x, int y, int z) {
        int dx = x - x0, dy = y - y0, dz = z - z0;
        if (dx < 0 || dy < 0 || dz < 0 || dx >= sx || dy >= sy || dz >= sz) return false;
        return (tall[(dz * sx + dx) * wy + (dy >> 6)] & 1L << dy) != 0L;
    }

    public long boxedBits(int x, int z, int minY, int maxY) {
        int dx = x - x0, dz = z - z0;
        if (dx < 0 || dz < 0 || dx >= sx || dz >= sz) return 0L;
        int lo = minY - y0;
        int a = lo < 0 ? 0 : lo;
        int b = maxY - y0;
        if (b >= sy) b = sy - 1;
        if (b < a) return 0L;
        int base = (dz * sx + dx) * wy;
        int wa = a >> 6;
        int wb = b >> 6;
        long bits;
        if (wa == wb) {
            bits = (boxed[base + wa] >>> a) & (-1L >>> (63 - (b - a)));
        } else {
            long low = boxed[base + wa] >>> a;
            long high = boxed[base + wb] & (-1L >>> (63 - (b & 63)));
            bits = low | (high << (64 - (a & 63)));
        }
        return bits << (a - lo);
    }

    private boolean marked(long[] bits, long[] nearBits, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        int ax = Math.max(0, minX - x0) >> 2;
        int ay = Math.max(0, minY - y0) >> 2;
        int az = Math.max(0, minZ - z0) >> 2;
        int bx = Math.min(sx - 1, maxX - x0) >> 2;
        int by = Math.min(sy - 1, maxY - y0) >> 2;
        int bz = Math.min(sz - 1, maxZ - z0) >> 2;
        if (bx < ax || by < ay || bz < az) {
            return false;
        }
        if (bx - ax <= 1 && by - ay <= 1 && bz - az <= 1) {
            int bit = (ay * cz + az) * cx + ax;
            return (nearBits[bit >> 6] & 1L << bit) != 0L;
        }
        for (int y = ay; y <= by; y++) {
            for (int z = az; z <= bz; z++) {
                int row = (y * cz + z) * cx;
                for (int x = ax; x <= bx; x++) {
                    int bit = row + x;
                    if ((bits[bit >> 6] & 1L << bit) != 0L) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public boolean contains(int x, int y, int z) {
        int dx = x - x0, dy = y - y0, dz = z - z0;
        return dx >= 0 && dy >= 0 && dz >= 0 && dx < sx && dy < sy && dz < sz;
    }

    public int paletteSize() {
        return palette.size();
    }

    private int intern(BlockKind kind) {
        Integer i = index.get(kind);
        if (i != null) return i;
        if (palette.size() >= Character.MAX_VALUE) throw new IllegalStateException("too many block kinds");
        int id = palette.size();
        palette.add(kind);
        index.put(kind, id);
        lookup = palette.toArray(new BlockKind[0]);
        return id;
    }
}

package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ExactMemory {

    private static final int MOST = 64;
    private static final long FIRST = 0x9E3779B97F4A7C15L;
    private static final long SECOND = 0xC2B2AE3D27D4EB4FL;

    private final Map<String, Integer> refused = new LinkedHashMap<String, Integer>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            return size() > MOST;
        }
    };

    synchronized int refused(String question) {
        Integer known = refused.get(question);
        return known == null ? 0 : known;
    }

    synchronized void refuse(String question, int ticks) {
        if (ticks > refused(question)) refused.put(question, ticks);
    }

    static String question(FastWorld world, FastWorld[] timeline, FastPlayer start, AABB goal) {
        StringBuilder out = new StringBuilder(start.describe());
        for (double side : new double[] {goal.min.x, goal.min.y, goal.min.z, goal.max.x, goal.max.y, goal.max.z}) out.append(' ').append(side);
        if (timeline == null) return out.append(' ').append(print(world)).toString();
        Map<FastWorld, String> prints = new IdentityHashMap<FastWorld, String>();
        FastWorld last = null;
        for (int i = 0; i < timeline.length; i++) {
            if (timeline[i] == last) continue;
            last = timeline[i];
            String print = prints.get(last);
            if (print == null) {
                print = print(last);
                prints.put(last, print);
            }
            out.append(' ').append(i).append(':').append(print);
        }
        return out.toString();
    }

    private static String print(FastWorld world) {
        Map<BlockKind, Long> kinds = new HashMap<BlockKind, Long>();
        BlockKind last = null;
        long code = 0L;
        long a = FIRST;
        long b = SECOND;
        for (int y = world.minY(); y <= world.maxY(); y++) {
            for (int z = world.minZ(); z <= world.maxZ(); z++) {
                for (int x = world.minX(); x <= world.maxX(); x++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind != last) {
                        last = kind;
                        Long known = kinds.get(kind);
                        if (known == null) {
                            known = code(kind);
                            kinds.put(kind, known);
                        }
                        code = known;
                    }
                    a = mix(a ^ code, FIRST);
                    b = mix(b + code, SECOND);
                }
            }
        }
        return world.minX() + "," + world.minY() + "," + world.minZ() + "," + world.maxX() + "," + world.maxY() + "," + world.maxZ()
                + "," + Long.toHexString(a) + Long.toHexString(b);
    }

    private static long code(BlockKind kind) {
        long code = mix(kind.id.hashCode(), FIRST);
        code = mix(code ^ kind.meta, SECOND);
        code = mix(code ^ kind.flags, FIRST);
        code = mix(code ^ Float.floatToIntBits(kind.slipperiness), SECOND);
        for (double side : Arrays.copyOf(kind.boxes, kind.boxCount * 6)) code = mix(code ^ Double.doubleToLongBits(side), FIRST);
        return code;
    }

    private static long mix(long value, long by) {
        long v = value * by;
        v ^= v >>> 29;
        v *= 0xBF58476D1CE4E5B9L;
        return v ^ v >>> 32;
    }
}

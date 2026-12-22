package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

public final class ExactMemory {

    private static final int MOST = 64;
    private static final long FIRST = 0x9E3779B97F4A7C15L;
    private static final long SECOND = 0xC2B2AE3D27D4EB4FL;
    private static final long OUTSIDE = 0x165667B19E3779F9L;

    private static final class Entry {
        final double[] goal;
        final List<String> states = new ArrayList<String>();
        int refused;
        int[] box;
        long[][] blocks;

        Entry(double[] goal, String start) {
            this.goal = goal;
            states.add(start);
        }

        boolean holds(double[] other) {
            return other[0] >= goal[0] && other[1] == goal[1] && other[2] >= goal[2] && other[3] <= goal[3] && other[4] == goal[4] && other[5] <= goal[5];
        }

        boolean sameBlocks(FastWorld world, FastWorld[] timeline, int from) {
            Map<FastWorld, long[]> prints = new IdentityHashMap<FastWorld, long[]>();
            for (int t = 0; from + t <= refused; t++) {
                if (!Arrays.equals(blocks[from + t], prints.computeIfAbsent(at(world, timeline, t), w -> print(w, box)))) return false;
            }
            return true;
        }
    }

    private final LinkedList<Entry> entries = new LinkedList<Entry>();

    synchronized int refused(FastWorld world, FastWorld[] timeline, FastPlayer start, AABB goal) {
        String state = state(start);
        double[] sides = sides(goal);
        int best = 0;
        Entry used = null;
        for (Entry e : entries) {
            int from = e.states.indexOf(state);
            if (from < 0 || e.refused - from <= best || !e.holds(sides) || !e.sameBlocks(world, timeline, from)) continue;
            best = e.refused - from;
            used = e;
        }
        if (used != null) {
            entries.remove(used);
            entries.addFirst(used);
        }
        return best;
    }

    synchronized void refuse(FastWorld world, FastWorld[] timeline, FastPlayer start, AABB goal, int ticks, double[] region) {
        Entry e = entry(world, timeline, start, goal);
        if (e == null) {
            e = new Entry(sides(goal), state(start));
            entries.addFirst(e);
            if (entries.size() > MOST) entries.removeLast();
        } else if (e.refused >= ticks) {
            return;
        }
        e.refused = ticks;
        int[] box = {floor(region[0]) - 1, floor(region[1]) - 2, floor(region[2]) - 1, floor(region[3]) + 1, floor(region[4]) + 2, floor(region[5]) + 1};
        e.box = box;
        Map<FastWorld, long[]> prints = new IdentityHashMap<FastWorld, long[]>();
        e.blocks = new long[ticks + 1][];
        for (int t = 0; t <= ticks; t++) e.blocks[t] = prints.computeIfAbsent(at(world, timeline, t), w -> print(w, box));
    }

    synchronized void along(FastWorld world, FastWorld[] timeline, List<FastPlayer> way, AABB goal) {
        Entry e = way.isEmpty() ? null : entry(world, timeline, way.get(0), goal);
        if (e == null) return;
        e.states.subList(1, e.states.size()).clear();
        for (FastPlayer p : way.subList(1, Math.min(way.size(), e.refused))) e.states.add(state(p));
    }

    private Entry entry(FastWorld world, FastWorld[] timeline, FastPlayer start, AABB goal) {
        String state = state(start);
        for (Entry e : entries) {
            if (!e.states.get(0).equals(state) || !Arrays.equals(e.goal, sides(goal)) || !e.sameBlocks(world, timeline, 0)) continue;
            entries.remove(e);
            entries.addFirst(e);
            return e;
        }
        return null;
    }

    private static FastWorld at(FastWorld world, FastWorld[] timeline, int tick) {
        return timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

    private static double[] sides(AABB goal) {
        return new double[] {goal.min.x, goal.min.y, goal.min.z, goal.max.x, goal.max.y, goal.max.z};
    }

    private static String state(FastPlayer p) {
        return p.posX + " " + p.posY + " " + p.posZ + " " + p.motionX + " " + p.motionY + " " + p.motionZ + " " + p.onGround + " " + p.inWater + " " + p.inWeb
                + " " + ProofNode.gait(p) + " " + p.speed + " " + p.slowness + " " + p.jumpBoost;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private static long[] print(FastWorld world, int[] box) {
        Map<BlockKind, Long> kinds = new HashMap<BlockKind, Long>();
        BlockKind last = null;
        long code = 0L;
        long a = FIRST;
        long b = SECOND;
        for (int y = box[1]; y <= box[4]; y++) {
            for (int z = box[2]; z <= box[5]; z++) {
                for (int x = box[0]; x <= box[3]; x++) {
                    BlockKind kind = world.contains(x, y, z) ? world.at(x, y, z) : null;
                    if (kind == null) {
                        code = OUTSIDE;
                    } else if (kind != last) {
                        code = kinds.computeIfAbsent(kind, ExactMemory::code);
                    }
                    last = kind;
                    a = mix(a ^ code, FIRST);
                    b = mix(b + code, SECOND);
                }
            }
        }
        return new long[] {a, b};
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

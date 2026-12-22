package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class PressedBlocks {

    public static final int STONE_TICKS = 20;
    public static final int WOODEN_TICKS = 30;
    private static final int OPEN = 4;
    private static final int TOP = 8;
    private static final int PRESSED = 8;
    private static final double THICK = 0.1875;
    private static final int[][] SIDES = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    private static final String[] FACING = {"north", "south", "west", "east"};

    public final int[] button;
    public final int ticks;
    public final List<int[]> hatches;

    private PressedBlocks(int[] button, int ticks, List<int[]> hatches) {
        this.button = button;
        this.ticks = ticks;
        this.hatches = hatches;
    }

    public static List<PressedBlocks> find(FastWorld world, int[] low, int[] high) {
        List<PressedBlocks> out = new ArrayList<PressedBlocks>();
        for (int x = Math.max(low[0], world.minX()); x <= Math.min(high[0], world.maxX()); x++) {
            for (int y = Math.max(low[1], world.minY()); y <= Math.min(high[1], world.maxY()); y++) {
                for (int z = Math.max(low[2], world.minZ()); z <= Math.min(high[2], world.maxZ()); z++) {
                    BlockKind k = world.at(x, y, z);
                    if (!isButton(k) || (k.meta & PRESSED) != 0) {
                        continue;
                    }
                    int[] at = {x, y, z};
                    List<int[]> hatches = hatches(world, at, behind(at, k.meta));
                    if (!hatches.isEmpty()) {
                        out.add(new PressedBlocks(at, k.id.endsWith("wooden_button") ? WOODEN_TICKS : STONE_TICKS, hatches));
                    }
                }
            }
        }
        return out;
    }

    public static boolean isButton(BlockKind k) {
        return k != null && k.id.endsWith("_button");
    }

    private static int[] behind(int[] at, int meta) {
        switch (meta & 7) {
            case 0:
                return new int[]{at[0], at[1] + 1, at[2]};
            case 1:
                return new int[]{at[0] - 1, at[1], at[2]};
            case 2:
                return new int[]{at[0] + 1, at[1], at[2]};
            case 3:
                return new int[]{at[0], at[1], at[2] - 1};
            case 4:
                return new int[]{at[0], at[1], at[2] + 1};
            default:
                return new int[]{at[0], at[1] - 1, at[2]};
        }
    }

    private static List<int[]> hatches(FastWorld world, int[] button, int[] wall) {
        Set<List<Integer>> seen = new LinkedHashSet<List<Integer>>();
        List<int[]> out = new ArrayList<int[]>();
        for (int[] from : new int[][]{button, wall}) {
            boolean carries = from == button || conducts(world, wall);
            for (int[] side : SIDES) {
                int[] at = {from[0] + side[0], from[1] + side[1], from[2] + side[2]};
                if (!carries || !world.contains(at[0], at[1], at[2])) {
                    continue;
                }
                List<Integer> key = new ArrayList<Integer>();
                Collections.addAll(key, at[0], at[1], at[2]);
                if (closedHatch(world.at(at[0], at[1], at[2])) && seen.add(key)) {
                    out.add(at);
                }
            }
        }
        return out;
    }

    private static boolean conducts(FastWorld world, int[] at) {
        return world.contains(at[0], at[1], at[2]) && world.at(at[0], at[1], at[2]).has(BlockKind.FULL_SIDE);
    }

    private static boolean closedHatch(BlockKind k) {
        return k != null && k.id.endsWith("trapdoor") && (k.meta & OPEN) == 0;
    }

    public FastWorld opened(FastWorld world) {
        FastWorld out = world.copy();
        for (int[] at : hatches) {
            BlockKind k = world.at(at[0], at[1], at[2]);
            if (closedHatch(k)) {
                out.set(at[0], at[1], at[2], opened(k));
            }
        }
        return out;
    }

    static BlockKind opened(BlockKind k) {
        double far = 1.0 - THICK;
        double[] box;
        switch (k.meta & 3) {
            case 0:
                box = new double[]{0.0, 0.0, far, 1.0, 1.0, 1.0};
                break;
            case 1:
                box = new double[]{0.0, 0.0, 0.0, 1.0, 1.0, THICK};
                break;
            case 2:
                box = new double[]{far, 0.0, 0.0, 1.0, 1.0, 1.0};
                break;
            default:
                box = new double[]{0.0, 0.0, 0.0, THICK, 1.0, 1.0};
                break;
        }
        return BlockKind.of(k.id, k.meta | OPEN, k.slipperiness, box);
    }

    public static String spec(BlockKind k, boolean open) {
        String id = k.id.startsWith("minecraft:") ? k.id : "minecraft:" + k.id;
        return id + "[facing=" + FACING[k.meta & 3] + ",half=" + ((k.meta & TOP) != 0 ? "top" : "bottom") + ",open=" + open + "]";
    }

    public FastWorld[] openFrom(FastWorld[] before, int tick) {
        return timeline(before, tick, before.length);
    }

    public FastWorld[] timeline(FastWorld[] before, int click) {
        return timeline(before, click, ticks);
    }

    private FastWorld[] timeline(FastWorld[] before, int click, int ticks) {
        FastWorld[] out = before.clone();
        FastWorld from = null;
        FastWorld open = null;
        for (int t = Math.max(0, click); t < out.length && t <= click + ticks; t++) {
            if (before[t] != from) {
                from = before[t];
                open = opened(from);
            }
            out[t] = open;
        }
        return out;
    }
}

package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.sim.BlockOverride;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class PistonMove {

    public static final int OUT = 5;
    static final int MOVING = 3;
    private static final int EARLY = 1;
    private static final int EXTENDED = 8;
    private static final double PLATE = 0.25;
    private static final String[] FACING = {"down", "up", "north", "south", "west", "east"};
    private static final BlockKind BUSY = new BlockKind("minecraft:piston_extension", 0, BlockKind.WEB, 0.6F, new double[0]);

    public final int[] base;
    public final int[] head;
    private final BlockKind rests;
    private final int side;
    private final boolean sticky;

    private PistonMove(int[] base, int[] head, BlockKind rests) {
        this.base = base;
        this.head = head;
        this.rests = rests;
        this.side = rests.meta & 7;
        this.sticky = rests.id.endsWith("sticky_piston");
    }

    static boolean isPiston(BlockKind k) {
        return k != null && (k.id.endsWith(":piston") || k.id.endsWith(":sticky_piston"));
    }

    static List<PistonMove> beside(FastWorld world, int[][] powered) {
        List<PistonMove> out = new ArrayList<PistonMove>();
        for (int[] from : powered) {
            for (int[] step : PressedBlocks.SIDES) {
                int[] at = PressedBlocks.plus(from, step);
                BlockKind k = PressedBlocks.kind(world, at);
                if (!isPiston(k) || (k.meta & EXTENDED) != 0 || (k.meta & 7) >= FACING.length || out.stream().anyMatch(known -> Arrays.equals(known.base, at))) {
                    continue;
                }
                int[] head = PressedBlocks.plus(at, PressedBlocks.SIDES[k.meta & 7]);
                if (Arrays.equals(head, from)) {
                    continue;
                }
                BlockKind ahead = PressedBlocks.kind(world, head);
                if (world.rules().longAxisFirst || ahead == null || !ahead.has(BlockKind.AIR)) {
                    return null;
                }
                out.add(new PistonMove(at, head, k));
            }
        }
        return out;
    }

    FastWorld out(FastWorld world) {
        return world.changed(Arrays.asList(base[0], base[1], base[2], "out"), from -> {
            FastWorld to = from.copy();
            put(to, base, BlockKind.of(rests.id, rests.meta | EXTENDED, rests.slipperiness, from.rules() == MovementRules.V1_8_9 ? rests.boxes : bodyBox()));
            put(to, head, BlockKind.of("minecraft:piston_head", side | (sticky ? EXTENDED : 0), rests.slipperiness, headBoxes(from.rules() == MovementRules.V1_8_9)));
            return to;
        });
    }

    private FastWorld moving(FastWorld world, boolean back) {
        return world.changed(Arrays.asList(base[0], base[1], base[2], back), from -> {
            FastWorld to = from.copy();
            put(to, head, BUSY);
            if (back) {
                put(to, base, BUSY);
            }
            return to;
        });
    }

    FastWorld at(FastWorld world, int since, int ticks) {
        if (since <= 0 || since >= ticks + MOVING) {
            return world;
        }
        return since < OUT ? moving(world, false) : since < ticks - EARLY ? out(world) : moving(world, true);
    }

    private static void put(FastWorld world, int[] at, BlockKind k) {
        world.set(at[0], at[1], at[2], k);
    }

    private double[] bodyBox() {
        return slice(0.0, 1.0 - PLATE);
    }

    private double[] slice(double from, double to) {
        return along(from, to, 0.0, 1.0, 0.0, 1.0);
    }

    private double[] along(double from, double to, double low, double high, double left, double right) {
        double a = (side & 1) == 0 ? 1.0 - to : from;
        double b = (side & 1) == 0 ? 1.0 - from : to;
        return side < 2 ? new double[]{left, a, left, right, b, right} : side < 4 ? new double[]{left, low, a, right, high, b} : new double[]{a, low, left, b, high, right};
    }

    private double[] headBoxes(boolean old) {
        double[] plate = slice(1.0 - PLATE, 1.0);
        double[] arm = !old ? along(-PLATE, 1.0 - PLATE, 0.375, 0.625, 0.375, 0.625) : side < 2 ? along(0.0, 1.0 - PLATE, 0.0, 1.0, 0.375, 0.625)
                : side == 4 ? new double[]{0.375, 0.25, 0.25, 0.625, 0.75, 1.0} : along(0.0, 1.0 - PLATE, 0.375, 0.625, 0.25, 0.75);
        double[] out = Arrays.copyOf(plate, 12);
        System.arraycopy(arm, 0, out, 6, 6);
        return out;
    }

    public boolean finds(FastWorld world, FastWorld seen) {
        return world.at(base[0], base[1], base[2]).meta == seen.at(base[0], base[1], base[2]).meta && world.at(head[0], head[1], head[2]).id.equals(seen.at(head[0], head[1], head[2]).id);
    }

    public static boolean touches(FastWorld world, FastPlayer from, FastPlayer to) {
        for (int x = (int) Math.floor(Math.min(from.minX, to.minX)); x < Math.max(from.maxX, to.maxX); x++) {
            for (int y = (int) Math.floor(Math.min(from.minY, to.minY)); y < Math.max(from.maxY, to.maxY); y++) {
                for (int z = (int) Math.floor(Math.min(from.minZ, to.minZ)); z < Math.max(from.maxZ, to.maxZ); z++) {
                    if (world.at(x, y, z).equals(BUSY)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public List<BlockOverride> rows(int click, int ticks) {
        int last = ticks == PressedBlocks.FOREVER ? BlockOverride.NO_END : click + ticks - EARLY;
        String name = "minecraft:" + (sticky ? "sticky_piston" : "piston") + "[facing=" + FACING[side] + ",extended=";
        return Arrays.asList(new BlockOverride(click + 1 + OUT, last, base[0], base[1], base[2], name + "true]", name + "false]"),
                new BlockOverride(click + 1 + OUT, last, head[0], head[1], head[2], "minecraft:piston_head[facing=" + FACING[side] + ",short=false,type=" + (sticky ? "sticky" : "normal") + "]", "minecraft:air"));
    }
}

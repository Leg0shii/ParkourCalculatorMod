package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.sim.BlockOverride;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class PistonMove {

    public static final int OUT = 5;
    static final int MOVING = 3;
    private static final int EARLY = 1;
    private static final int EXTENDED = 8;
    private static final double PLATE = 0.25;
    private static final String[] FACING = {"down", "up", "north", "south", "west", "east"};
    private static final BlockKind BUSY = new BlockKind("minecraft:piston_extension", 0, BlockKind.WEB, 0.6F, new double[0]);

    private static final int MOST_PUSHED = 12;
    private static final Set<String> FIXED = new HashSet<String>(Arrays.asList("obsidian", "bedrock", "barrier", "chest", "trapped_chest", "ender_chest", "furnace", "lit_furnace", "dispenser", "dropper",
            "hopper", "beacon", "enchanting_table", "brewing_stand", "jukebox", "noteblock", "mob_spawner", "command_block", "standing_sign", "wall_sign", "standing_banner", "wall_banner",
            "daylight_detector", "daylight_detector_inverted", "anvil", "end_portal_frame"));
    private static final Set<String> ODD = new HashSet<String>(Arrays.asList("slime", "sand", "gravel", "concrete_powder", "leaves", "leaves2", "melon_block", "pumpkin", "lit_pumpkin", "tnt", "redstone_block",
            "piston", "sticky_piston", "observer", "redstone_lamp", "lit_redstone_lamp"));

    public final int[] base;
    public final int[] head;
    final List<int[]> places;
    private final List<int[]> cells;
    private final BlockKind[] before;
    private final BlockKind[] out;
    private final BlockKind[] after;
    private final int side;
    private final int reach;
    private final boolean pulls;

    private PistonMove(FastWorld world, List<int[]> line, BlockKind rests) {
        this.cells = line;
        this.base = line.get(0);
        this.head = line.get(1);
        this.side = rests.meta & 7;
        boolean sticky = rests.id.endsWith("sticky_piston");
        this.pulls = sticky && line.size() > 2;
        boolean old = world.rules() == MovementRules.V1_8_9;
        this.before = line.stream().map(at -> PressedBlocks.kind(world, at)).toArray(BlockKind[]::new);
        this.reach = before[1].has(BlockKind.AIR) ? 2 : line.size();
        this.places = line.subList(1, reach);
        this.out = before.clone();
        System.arraycopy(before, 1, out, 2, reach - 2);
        this.after = out.clone();
        after[1] = pulls ? out[2] : BlockKind.EMPTY;
        if (pulls) {
            after[2] = BlockKind.EMPTY;
        }
        out[0] = BlockKind.of(rests.id, rests.meta | EXTENDED, rests.slipperiness, old ? rests.boxes : bodyBox());
        out[1] = BlockKind.of("minecraft:piston_head", side | (sticky ? EXTENDED : 0), rests.slipperiness, headBoxes(old));
        after[0] = rests;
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
                int[] way = PressedBlocks.SIDES[k.meta & 7];
                if (Arrays.equals(PressedBlocks.plus(at, way), from)) {
                    continue;
                }
                List<int[]> line = world.rules().longAxisFirst ? null : line(world, at, way);
                if (line == null) {
                    return null;
                }
                if (!line.isEmpty()) {
                    out.add(new PistonMove(world, line, k));
                }
            }
        }
        return out;
    }

    private static List<int[]> line(FastWorld world, int[] base, int[] way) {
        List<int[]> out = new ArrayList<int[]>(Arrays.asList(base, PressedBlocks.plus(base, way)));
        for (int[] last = out.get(1); !air(world, last); last = out.get(out.size() - 1)) {
            Boolean moves = moves(world, last);
            if (moves == null) {
                return null;
            }
            if (!moves || out.size() > MOST_PUSHED + 1) {
                return Collections.emptyList();
            }
            out.add(PressedBlocks.plus(last, way));
        }
        int[] beyond = PressedBlocks.plus(out.get(1), way);
        if (out.size() == 2 && PressedBlocks.kind(world, base).id.endsWith("sticky_piston") && !air(world, beyond)) {
            Boolean moves = moves(world, beyond);
            if (moves == null) {
                return null;
            }
            if (moves) {
                out.add(beyond);
            }
        }
        return out;
    }

    private static boolean air(FastWorld world, int[] at) {
        BlockKind k = PressedBlocks.kind(world, at);
        return k != null && k.has(BlockKind.AIR);
    }

    private static Boolean moves(FastWorld world, int[] at) {
        BlockKind k = PressedBlocks.kind(world, at);
        String name = k == null ? "" : PressedBlocks.name(k);
        if (FIXED.contains(name) || isPiston(k) && (k.meta & EXTENDED) != 0) {
            return false;
        }
        boolean whole = k != null && k.boxCount == 1 && k.boxes[0] == 0.0 && k.boxes[2] == 0.0 && k.boxes[3] == 1.0 && k.boxes[5] == 1.0 && (k.boxes[4] - k.boxes[1] == 1.0 || name.endsWith("_slab"));
        return whole && !ODD.contains(name) && Arrays.stream(PressedBlocks.SIDES).noneMatch(step -> PressedBlocks.hangsOn(world, PressedBlocks.plus(at, step), at)) ? true : null;
    }

    FastWorld out(FastWorld world) {
        return with(world, "out", out);
    }

    private FastWorld with(FastWorld world, String when, BlockKind[] kinds) {
        return world.changed(Arrays.asList(base[0], base[1], base[2], when), from -> {
            FastWorld to = from.copy();
            for (int i = 0; i < kinds.length; i++) {
                put(to, cells.get(i), kinds[i]);
            }
            return to;
        });
    }

    private FastWorld moving(FastWorld world, boolean back) {
        BlockKind[] kinds = (back ? after : before).clone();
        Arrays.fill(kinds, back ? 0 : 1, back ? pulls ? 3 : 2 : reach, BUSY);
        return with(world, back ? "back" : "going", kinds);
    }

    FastWorld at(FastWorld world, int since, int ticks) {
        if (since <= 0) {
            return world;
        }
        return since < OUT ? moving(world, false) : since < ticks - EARLY ? out(world) : since < ticks + MOVING ? moving(world, true) : Arrays.equals(before, after) ? world : with(world, "after", after);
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
        return cells.stream().allMatch(at -> PressedBlocks.kind(world, at).equals(PressedBlocks.kind(seen, at)));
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
        int first = click + 1 + OUT;
        int last = ticks == PressedBlocks.FOREVER ? BlockOverride.NO_END : click + ticks - EARLY;
        List<BlockOverride> rows = new ArrayList<BlockOverride>();
        for (int i = 0; i < out.length; i++) {
            boolean stays = out[i].equals(after[i]);
            rows.add(row(first, stays ? BlockOverride.NO_END : last, i, out[i]));
            if (!stays && last != BlockOverride.NO_END && !after[i].equals(before[i])) {
                rows.add(row(last + 1, BlockOverride.NO_END, i, after[i]));
            }
        }
        return rows;
    }

    private BlockOverride row(int first, int last, int i, BlockKind k) {
        int[] at = cells.get(i);
        return new BlockOverride(first, last, at[0], at[1], at[2], text(k), text(before[i]));
    }

    private static String text(BlockKind k) {
        String facing = FACING[Math.min(k.meta & 7, FACING.length - 1)];
        boolean far = (k.meta & EXTENDED) != 0;
        return k.has(BlockKind.AIR) ? BlockOverride.AIR : isPiston(k) ? k.id + "[facing=" + facing + ",extended=" + far + "]"
                : k.id.endsWith("piston_head") ? k.id + "[facing=" + facing + ",short=false,type=" + (far ? "sticky" : "normal") + "]" : k.id + "[meta=" + k.meta + "]";
    }
}

package de.legoshi.parkourcalc.core.route.model;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class BlockKind {

    public static final int LADDER = 1;
    public static final int WEB = 1 << 1;
    public static final int SOUL_SAND = 1 << 2;
    public static final int SLIME = 1 << 3;
    public static final int WATER = 1 << 4;
    public static final int LAVA = 1 << 5;
    public static final int BLOCKS_MOVEMENT = 1 << 6;
    public static final int SOLID = 1 << 7;
    public static final int FENCE_LIKE = 1 << 8;
    public static final int AIR = 1 << 9;
    public static final int ICE = 1 << 10;
    public static final int HATCH = 1 << 11;
    public static final int BED = 1 << 12;
    public static final int FULL_SIDE = 1 << 13;

    private static final int OPEN_META = 4;
    private static final double[] CUBE = {0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D};

    public static final BlockKind EMPTY = new BlockKind("minecraft:air", 0, AIR, 0.6F, new double[0]);

    private static final Set<String> NOT_SOLID = new HashSet<String>(Arrays.asList(
            "air", "water", "flowing_water", "lava", "flowing_lava", "sapling", "tallgrass", "deadbush",
            "yellow_flower", "red_flower", "brown_mushroom", "red_mushroom", "torch", "fire", "redstone_wire",
            "wheat", "ladder", "rail", "golden_rail", "detector_rail", "activator_rail", "lever",
            "redstone_torch", "unlit_redstone_torch", "stone_button", "wooden_button", "snow_layer", "reeds",
            "portal", "end_portal", "unpowered_repeater", "powered_repeater", "vine", "waterlily", "nether_wart",
            "cocoa", "tripwire_hook", "tripwire", "flower_pot", "carrots", "potatoes", "skull",
            "unpowered_comparator", "powered_comparator", "carpet", "double_plant", "melon_stem",
            "pumpkin_stem", "web", "end_rod", "chorus_plant", "chorus_flower", "beetroots", "structure_void",
            "end_gateway"));

    private static final Set<String> NO_SIDE = new HashSet<String>(Arrays.asList(
            "leaves", "leaves2", "beacon", "cauldron", "glass", "glowstone", "ice", "frosted_ice", "sea_lantern",
            "stained_glass", "piston", "sticky_piston", "piston_head", "trapdoor", "iron_trapdoor", "chorus_flower"));

    public final String id;
    public final int meta;
    public final int flags;
    public final float slipperiness;
    public final double[] boxes;
    public final int boxCount;
    public final double[] sight;
    private final boolean overhangs;

    public BlockKind(String id, int meta, int flags, float slipperiness, double[] boxes) {
        this.id = id;
        this.meta = meta;
        this.flags = flags;
        this.slipperiness = slipperiness;
        this.boxes = boxes;
        this.boxCount = boxes.length / 6;
        this.overhangs = overhangs(boxes);
        this.sight = SightBoxes.of(id, meta, boxes);
    }

    private static boolean overhangs(double[] boxes) {
        for (int i = 0; i + 5 < boxes.length; i += 6) {
            if (boxes[i] < 0.0D || boxes[i + 1] < 0.0D || boxes[i + 2] < 0.0D || boxes[i + 3] > 1.0D || boxes[i + 5] > 1.0D) return true;
        }
        return false;
    }

    public double[] grown(int box, int x, int z) {
        int o = 6 * box;
        return new double[]{x + boxes[o] - MovementRules.HALF_WIDTH, x + boxes[o + 3] + MovementRules.HALF_WIDTH,
                z + boxes[o + 2] - MovementRules.HALF_WIDTH, z + boxes[o + 5] + MovementRules.HALF_WIDTH};
    }

    public boolean overhangs() {
        return overhangs;
    }

    public static BlockKind of(String id, int meta, float slipperiness, double[] boxes) {
        String name = id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
        int flags = 0;
        if (name.equals("air")) flags |= AIR;
        if (name.equals("ladder") || name.equals("vine")) flags |= LADDER;
        if (name.equals("web")) flags |= WEB;
        if (name.equals("soul_sand")) flags |= SOUL_SAND;
        if (name.equals("slime")) flags |= SLIME;
        if (name.equals("water") || name.equals("flowing_water")) flags |= WATER;
        if (name.equals("lava") || name.equals("flowing_lava")) flags |= LAVA;
        if (name.equals("ice")) flags |= ICE;
        if (name.endsWith("fence") || name.endsWith("fence_gate") || name.equals("cobblestone_wall")) flags |= FENCE_LIKE;
        if (name.endsWith("trapdoor") && (meta & OPEN_META) != 0) flags |= HATCH;
        if (name.equals("bed")) flags |= BED;
        if ((Arrays.equals(boxes, CUBE) || name.equals("soul_sand")) && !NO_SIDE.contains(name)
                && !name.endsWith("shulker_box")) {
            flags |= FULL_SIDE;
        }
        if (!NOT_SOLID.contains(name)) {
            flags |= SOLID;
            flags |= BLOCKS_MOVEMENT;
        } else if (name.equals("web")) {
            flags |= SOLID;
        }
        return new BlockKind(id, meta, flags, slipperiness, boxes);
    }

    public boolean has(int flag) {
        return (flags & flag) != 0;
    }

    public boolean climbsFrom(BlockKind below) {
        return has(HATCH) && below.id.endsWith("ladder") && below.meta == (meta & 3) + 2;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BlockKind)) return false;
        BlockKind k = (BlockKind) o;
        return meta == k.meta && flags == k.flags && Float.compare(slipperiness, k.slipperiness) == 0
                && id.equals(k.id) && Arrays.equals(boxes, k.boxes);
    }

    @Override
    public int hashCode() {
        int h = id.hashCode();
        h = 31 * h + meta;
        h = 31 * h + flags;
        h = 31 * h + Float.floatToIntBits(slipperiness);
        h = 31 * h + Arrays.hashCode(boxes);
        return h;
    }
}

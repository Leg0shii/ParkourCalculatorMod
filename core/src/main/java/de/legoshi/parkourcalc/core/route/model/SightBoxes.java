package de.legoshi.parkourcalc.core.route.model;

import java.util.HashMap;
import java.util.Map;

final class SightBoxes {

    private static final double[] FULL = {0.0, 0.0, 0.0, 1.0, 1.0, 1.0};
    private static final double[] NONE = new double[0];
    private static final Map<String, double[]> FIXED = new HashMap<String, double[]>();

    static {
        same(NONE, "air", "water", "flowing_water", "lava", "flowing_lava", "fire");
        same(FULL, "web", "soul_sand", "cactus", "hopper", "cauldron", "brewing_stand", "double_plant", "portal", "end_portal");
        same(middle(0.4, 0.8), "tallgrass", "deadbush", "sapling");
        same(middle(0.2, 0.6), "yellow_flower", "red_flower");
        same(middle(0.2, 0.4), "brown_mushroom", "red_mushroom");
        same(middle(0.375, 1.0), "reeds");
        same(middle(0.25, 1.0), "standing_sign", "standing_banner");
        same(middle(0.5, 0.0625), "redstone_wire");
        same(middle(0.5, 0.25), "wheat", "carrots", "potatoes", "nether_wart");
        same(middle(0.5, 0.9375), "farmland");
        same(middle(0.4375, 0.0625), "stone_pressure_plate", "wooden_pressure_plate", "light_weighted_pressure_plate", "heavy_weighted_pressure_plate");
    }

    private SightBoxes() {
    }

    private static void same(double[] box, String... names) {
        for (String name : names) {
            FIXED.put(name, box);
        }
    }

    private static double[] middle(double half, double tall) {
        return new double[]{0.5 - half, 0.0, 0.5 - half, 0.5 + half, tall, 0.5 + half};
    }

    static double[] of(String id, int meta, double[] boxes) {
        String name = id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
        double[] fixed = FIXED.get(name);
        if (fixed != null) {
            return fixed;
        }
        if (name.endsWith("_button")) {
            return button(meta & 7, (meta & 8) != 0 ? 0.0625 : 0.125);
        }
        if (name.equals("lever")) {
            return lever(meta & 7);
        }
        if (name.equals("torch") || name.endsWith("redstone_torch")) {
            return (meta & 7) >= 1 && (meta & 7) <= 4 ? wall(meta & 7, 0.2, 0.8, 0.15, 0.3) : middle(0.1, 0.6);
        }
        if (name.equals("wall_sign")) {
            return meta >= 2 && meta <= 5 ? wall(6 - meta, 0.28125, 0.78125, 0.5, 0.125) : FULL;
        }
        if (name.equals("vine")) {
            return vine(meta);
        }
        if (name.endsWith("rail")) {
            int shape = name.equals("rail") ? meta : meta & 7;
            return middle(0.5, shape >= 2 && shape <= 5 ? 0.625 : 0.125);
        }
        if (name.equals("snow_layer")) {
            return middle(0.5, ((meta & 7) + 1) / 8.0);
        }
        if (name.endsWith("fence_gate")) {
            return (meta & 1) == 0 ? new double[]{0.0, 0.0, 0.375, 1.0, 1.0, 0.625} : new double[]{0.375, 0.0, 0.0, 0.625, 1.0, 1.0};
        }
        if (boxes.length == 0) {
            return FULL;
        }
        if (name.endsWith("fence")) {
            return around(boxes, 1.0, 0.375);
        }
        if (name.endsWith("pane") || name.equals("iron_bars")) {
            return around(boxes, 1.0, 0.4375);
        }
        if (name.equals("cobblestone_wall")) {
            double[] box = around(boxes, 1.0, 0.5);
            box[4] = box[3] - box[0] == 0.375 || box[5] - box[2] == 0.375 ? 0.8125 : 1.0;
            return box;
        }
        return boxes;
    }

    private static double[] around(double[] boxes, double tall, double post) {
        double[] out = {post, 0.0, post, 1.0 - post, tall, 1.0 - post};
        for (int i = 0; i + 5 < boxes.length; i += 6) {
            out[0] = Math.min(out[0], boxes[i]);
            out[2] = Math.min(out[2], boxes[i + 2]);
            out[3] = Math.max(out[3], boxes[i + 3]);
            out[5] = Math.max(out[5], boxes[i + 5]);
        }
        return out;
    }

    private static double[] wall(int side, double low, double high, double wide, double deep) {
        switch (side) {
            case 1:
                return new double[]{0.0, low, 0.5 - wide, deep, high, 0.5 + wide};
            case 2:
                return new double[]{1.0 - deep, low, 0.5 - wide, 1.0, high, 0.5 + wide};
            case 3:
                return new double[]{0.5 - wide, low, 0.0, 0.5 + wide, high, deep};
            default:
                return new double[]{0.5 - wide, low, 1.0 - deep, 0.5 + wide, high, 1.0};
        }
    }

    private static double[] button(int side, double deep) {
        if (side >= 1 && side <= 4) {
            return wall(side, 0.375, 0.625, 0.1875, deep);
        }
        return side == 0 ? new double[]{0.3125, 1.0 - deep, 0.375, 0.6875, 1.0, 0.625} : new double[]{0.3125, 0.0, 0.375, 0.6875, deep, 0.625};
    }

    private static double[] lever(int side) {
        if (side >= 1 && side <= 4) {
            return wall(side, 0.2, 0.8, 0.1875, 0.375);
        }
        return side == 0 || side == 7 ? new double[]{0.25, 0.4, 0.25, 0.75, 1.0, 0.75} : new double[]{0.25, 0.0, 0.25, 0.75, 0.6, 0.75};
    }

    private static double[] vine(int meta) {
        switch (meta & 15) {
            case 1:
                return new double[]{0.0, 0.0, 0.9375, 1.0, 1.0, 1.0};
            case 2:
                return new double[]{0.0, 0.0, 0.0, 0.0625, 1.0, 1.0};
            case 4:
                return new double[]{0.0, 0.0, 0.0, 1.0, 1.0, 0.0625};
            case 8:
                return new double[]{0.9375, 0.0, 0.0, 1.0, 1.0, 1.0};
            default:
                return FULL;
        }
    }
}

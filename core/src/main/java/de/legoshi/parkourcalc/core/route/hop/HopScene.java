package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

final class HopScene {

    static final double HALF = MovementRules.HALF_WIDTH;
    static final double TALL = MovementRules.HEIGHT;
    private static final double EDGE = 1.0e-7;
    private static final double SKIN = 0.001;
    private static final double UNDER = 0.2;

    private static final class Box {
        private final double low;
        private final double high;
        private final double[] rect;
        private final BlockKind kind;
        private final boolean slime;
        private final float slip;

        private Box(FastWorld world, int x, int z, double low, double high, double[] rect, BlockKind kind) {
            this.low = low;
            this.high = high;
            this.rect = rect;
            this.kind = kind;
            this.slime = world.at(x, (int) Math.floor(high - UNDER), z).has(BlockKind.SLIME);
            this.slip = world.at(x, (int) Math.floor(high) - 1, z).slipperiness;
        }

        private boolean slows() {
            return kind.has(BlockKind.SOUL_SAND);
        }

        private boolean plain() {
            return slip == BlockKind.EMPTY.slipperiness && !slime && !slows();
        }

        private boolean alike(Box other) {
            return slip == other.slip && slime == other.slime && slows() == other.slows();
        }

        private boolean same(Box other) {
            return low == other.low && high == other.high && Arrays.equals(rect, other.rect);
        }

        private boolean around(FastPlayer p) {
            return low < p.posY + TALL - EDGE && high > p.posY + EDGE && p.posX > rect[0] + EDGE && p.posX < rect[1] - EDGE && p.posZ > rect[2] + EDGE && p.posZ < rect[3] - EDGE;
        }
    }

    final FastWorld world;
    final int id;
    final boolean opened;
    private final int[] low;
    private final int[] high;
    final List<HopPad> pads = new ArrayList<HopPad>();
    final List<HopRung> rungs = new ArrayList<HopRung>();
    final HopWater water;
    private final List<Box> boxes = new ArrayList<Box>();
    private final Map<Set<Box>, HopScene> without = new ConcurrentHashMap<Set<Box>, HopScene>();
    private final List<int[]> webs = new ArrayList<int[]>();
    private final Map<Double, double[][]> caught = new ConcurrentHashMap<Double, double[][]>();
    private final Map<Double, double[][]> bodies = new ConcurrentHashMap<Double, double[][]>();
    private final Map<List<Double>, double[][]> sweeps = new ConcurrentHashMap<List<Double>, double[][]>();
    final TreeMap<Double, double[][]> roofs = new TreeMap<Double, double[][]>();
    private final TreeMap<Double, List<HopPad>> floors = new TreeMap<Double, List<HopPad>>();

    HopScene(HopScenes known, int id, FastWorld world, int[] low, int[] high, FastPlayer inside) {
        this.world = world;
        this.low = low;
        this.high = high;
        this.id = id;
        List<int[]> waters = new ArrayList<int[]>();
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int y = low[1] - 1; y <= high[1] + 2; y++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind.has(BlockKind.WATER)) {
                        waters.add(new int[]{x, y, z});
                    }
                    if (kind.has(BlockKind.LADDER)) {
                        rung(x, y, z);
                    }
                    if (kind.has(BlockKind.WEB)) {
                        webs.add(new int[]{x, y, z});
                    }
                    for (int i = 0; i < kind.boxCount; i++) {
                        double[] b = kind.boxes;
                        int o = i * 6;
                        boxes.add(new Box(world, x, z, y + b[o + 1], y + b[o + 4], new double[]{x + b[o] - HALF, x + b[o + 3] + HALF, z + b[o + 2] - HALF, z + b[o + 5] + HALF}, kind));
                    }
                }
            }
        }
        water = new HopWater(this, waters);
        tops(low[1], inside);
        opened = boxes.removeIf(box -> box.around(inside));
        bottoms();
        for (HopPad pad : pads) {
            pad.id = known.id(Arrays.<Object>asList(pad.height, Arrays.deepToString(pad.rects()), pad.slime));
            floors.computeIfAbsent(pad.height, k -> new ArrayList<HopPad>()).add(pad);
        }
        for (HopRung rung : rungs) {
            rung.id = known.id(Arrays.asList(rung.x, rung.z, rung.low, rung.top));
        }
    }

    private HopScene(HopScene from, Set<Box> gone) {
        world = from.world;
        id = from.id;
        opened = from.opened;
        low = from.low;
        high = from.high;
        water = from.water;
        pads.addAll(from.pads);
        rungs.addAll(from.rungs);
        floors.putAll(from.floors);
        webs.addAll(from.webs);
        boxes.addAll(from.boxes);
        boxes.removeAll(gone);
        bottoms();
    }

    private Set<Box> fresh(HopScene was, double feet) {
        Set<Box> out = new HashSet<Box>();
        for (Box box : boxes) {
            if (box.low < feet + TALL - EDGE && box.high > feet + EDGE && was.boxes.stream().noneMatch(box::same)) {
                out.add(box);
            }
        }
        return out;
    }

    List<double[]> closed(HopScene was, double feet) {
        return fresh(was, feet).stream().map(box -> box.rect).collect(Collectors.toList());
    }

    HopScene without(HopScene was, double feet) {
        return without.computeIfAbsent(fresh(was, feet), gone -> new HopScene(this, gone));
    }

    boolean shows(FastWorld other) {
        for (int x = low[0]; x <= high[0] && other != world; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int y = low[1] - 1; y <= high[1] + 2; y++) {
                    if (world.at(x, y, z) != other.at(x, y, z)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    boolean around(FastPlayer inside) {
        return boxes.stream().anyMatch(box -> box.around(inside));
    }

    boolean bounces() {
        return pads.stream().anyMatch(pad -> pad.slime);
    }

    private void rung(int x, int y, int z) {
        for (HopRung rung : rungs) {
            if (rung.x == x && rung.z == z && rung.top == y) {
                rung.top = y + 1;
                return;
            }
        }
        rungs.add(new HopRung(x, z, y));
    }

    private void tops(double lowest, FastPlayer inside) {
        Map<Double, List<Box>> levels = new TreeMap<Double, List<Box>>();
        for (Box box : boxes) {
            if (box.high >= lowest) {
                levels.computeIfAbsent(box.high, k -> new ArrayList<Box>()).add(box);
            }
        }
        for (Map.Entry<Double, List<Box>> level : levels.entrySet()) {
            double height = level.getKey();
            List<double[]> covers = new ArrayList<double[]>();
            for (Box box : boxes) {
                if (box.low < height + TALL && box.high > height + EDGE && !box.kind.id.contains("door") && !box.around(inside)) {
                    covers.add(box.rect);
                }
            }
            List<Box> open = new ArrayList<Box>();
            for (Box box : level.getValue()) {
                if (!HopRects.covered(box.rect, covers)) {
                    open.add(box);
                }
            }
            while (!open.isEmpty()) {
                List<Box> part = new ArrayList<Box>(Collections.singletonList(open.remove(0)));
                List<double[]> rects = new ArrayList<double[]>();
                for (int i = 0; i < part.size(); i++) {
                    for (int j = open.size() - 1; j >= 0; j--) {
                        if (HopRects.touch(part.get(i).rect, open.get(j).rect)) {
                            part.add(open.remove(j));
                        }
                    }
                    rects.add(part.get(i).rect);
                }
                pads(height, part, HopRects.joined(rects));
            }
        }
    }

    private void pads(double height, List<Box> part, double[][] tops) {
        boolean plain = false;
        while (!part.isEmpty()) {
            Box first = part.get(0);
            List<double[]> core = new ArrayList<double[]>();
            for (Box box : part) {
                if (first.alike(box)) {
                    core.add(first.slows() ? box.rect : middle(box));
                }
            }
            part.removeIf(first::alike);
            if (!first.plain()) {
                pads.add(new HopPad(height, tops, HopRects.joined(core), first.slip, first.slime, first.slows()));
                plain |= !first.slows();
            } else {
                plain = true;
            }
        }
        if (plain) {
            pads.add(new HopPad(height, tops, null, BlockKind.EMPTY.slipperiness, false, false));
        }
    }

    private static double[] middle(Box box) {
        return new double[]{box.rect[0] + HALF, box.rect[1] - HALF, box.rect[2] + HALF, box.rect[3] - HALF};
    }

    private void bottoms() {
        Map<Double, List<double[]>> levels = new HashMap<Double, List<double[]>>();
        for (Box box : boxes) {
            levels.computeIfAbsent(box.low, k -> new ArrayList<double[]>()).add(box.rect);
        }
        for (Map.Entry<Double, List<double[]>> level : levels.entrySet()) {
            roofs.put(level.getKey(), HopRects.joined(level.getValue()));
        }
    }

    double[][] body(double feet) {
        double[][] out = bodies.get(feet);
        if (out == null) {
            out = between(feet, feet + TALL);
            bodies.put(feet, out);
        }
        return out;
    }

    double[][] cells(double y) {
        List<double[]> out = new ArrayList<double[]>();
        for (HopRung rung : rungs) {
            if (rung.spans(y)) {
                out.add(rung.cell());
            }
        }
        return out.toArray(new double[0][]);
    }

    double[][] webs(double y) {
        double[][] out = caught.get(y);
        if (out == null) {
            List<double[]> found = new ArrayList<double[]>();
            for (int[] web : webs) {
                if (web[1] >= Math.floor(y + SKIN) && web[1] <= Math.floor(y + TALL - SKIN)) {
                    found.add(new double[]{web[0] - HALF + SKIN, web[0] + 1.0 + HALF - SKIN, web[2] - HALF + SKIN, web[2] + 1.0 + HALF - SKIN});
                }
            }
            out = HopRects.joined(found);
            caught.put(y, out);
        }
        return out;
    }

    double[][] sweep(double from, double to) {
        if (from == to) {
            return body(from);
        }
        List<Double> key = Arrays.asList(Math.min(from, to), Math.max(from, to));
        double[][] out = sweeps.get(key);
        if (out == null) {
            out = between(key.get(0), key.get(1) + TALL);
            sweeps.put(key, out);
        }
        return out;
    }

    private double[][] between(double low, double high) {
        List<double[]> out = new ArrayList<double[]>();
        for (Box box : boxes) {
            if (box.low < high - EDGE && box.high > low + EDGE) {
                out.add(box.rect);
            }
        }
        return HopRects.joined(out);
    }

    Iterable<List<HopPad>> floors(double low, double high) {
        if (low > high) {
            return Collections.emptyList();
        }
        return floors.subMap(low - EDGE, true, high + EDGE, true).descendingMap().values();
    }

    Collection<double[][]> roofs(double from, double to) {
        return roofs.subMap(from + TALL + EDGE, true, to + TALL, false).values();
    }

    Map.Entry<Double, double[][]> roof(double from, double to, double[] box) {
        for (Map.Entry<Double, double[][]> level : roofs.subMap(from + TALL - EDGE, true, to + TALL, false).entrySet()) {
            for (double[] rect : level.getValue()) {
                if (HopRects.across(rect, box)) {
                    return level;
                }
            }
        }
        return null;
    }

    double wall(HopRung rung, int side, double feet) {
        int axis = side / 2;
        double sign = side % 2 == 0 ? -1.0 : 1.0;
        double face = Double.NaN;
        double middle = (axis == 0 ? rung.x : rung.z) + 0.5;
        double[] cell = rung.cell();
        for (double[] rect : body(feet)) {
            double[] across = axis == 0 ? new double[]{rect[2], rect[3], cell[2], cell[3]} : new double[]{rect[0], rect[1], cell[0], cell[1]};
            if (across[0] > across[2] || across[1] < across[3]) {
                continue;
            }
            double near = sign < 0.0 ? rect[axis * 2 + 1] : rect[axis * 2];
            if (sign * (near - middle) > -0.5 && sign * (near - middle) < 0.5 && !(sign * (near - face) > 0.0)) {
                face = near;
            }
        }
        return face;
    }

    List<double[]> walls(HopRung rung, int side, double feet) {
        int axis = side / 2;
        int beside = 2 - axis * 2;
        double sign = side % 2 == 0 ? -1.0 : 1.0;
        double face = wall(rung, side, feet);
        double[] cell = rung.cell();
        List<double[]> out = new ArrayList<double[]>();
        if (face == face) {
            out.add(new double[]{face, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY});
        }
        for (double[] rect : body(feet)) {
            double near = sign < 0.0 ? rect[axis * 2 + 1] : rect[axis * 2];
            double low = Math.max(rect[beside], cell[beside]);
            double high = Math.min(rect[beside + 1], cell[beside + 1]);
            if (low < high && (low > cell[beside] || high < cell[beside + 1]) && near > cell[axis * 2] && near < cell[axis * 2 + 1] && !(sign * (near - face) >= 0.0)) {
                out.add(new double[]{near, low, high});
            }
        }
        return out;
    }
}

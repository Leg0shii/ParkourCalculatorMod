package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

final class ProofHeights {

    static final double SAME = 2.0e-9;
    private static final double INSIDE = 5.0e-9;
    private static final double HEIGHT = 1.8F;
    private static final double LOW = 1.65F;
    private static final double STEP = 0.6F;
    private static final double BELOW = 0.20000000298023224D;
    private static final double SKIN = 0.001D;
    private static final double INSET = 0.4000000059604645D;
    private static final double[] THIN = {SKIN};
    private static final double[] LIQUID = {INSET, INSET + SKIN};
    private static final double[] BOTH = {SKIN, INSET, INSET + SKIN};
    private static final int ROWS = 3;
    private static final double AIR = 0.1D;
    private static final double WIDE = 1.2D;
    private static final double SINK = 0.2D;
    private static final double BESIDE = ProofRuleLines.HALF + 0.05;

    static final int STAY = 0;
    static final int SWIM = 1;
    static final int HOP = 2;
    static final int RAISE = 3;

    private final TreeSet<Double> tops = new TreeSet<Double>();
    private final TreeSet<Double> bottoms = new TreeSet<Double>();
    private final TreeSet<Double> hopTops;
    private final TreeSet<Double> hopBottoms;
    private final TreeSet<Double> stops = new TreeSet<Double>();
    private final TreeSet<Double> roofs = new TreeSet<Double>();
    private final List<double[]> boxes = new ArrayList<double[]>();
    private final boolean ground;
    private final double slow;
    private final double leap;
    private final boolean[] change;
    private final int[] rows;
    private final boolean whole;
    private final int base;
    private boolean ladder;
    private boolean liquid;
    private boolean water;
    private boolean lava;
    private boolean walled;
    private boolean slime;
    private boolean web;
    private boolean soul;
    private final ExactBlocksGame game;
    private final double[] bodies;

    ProofHeights(FastWorld world, ProofSet set, double low, double high, double slow, double fast, boolean ground, ExactBlocksEffects effects) {
        this.ground = ground;
        this.leap = effects.leap;
        this.game = effects.game;
        bodies = game.lowSneak ? new double[] {HEIGHT, LOW} : new double[] {HEIGHT};
        this.slow = Math.min(slow, 0.0);
        int y0 = floor(low + this.slow - 1.0) - 2;
        int y1 = floor(high + HEIGHT + Math.max(Math.max(fast, STEP), leap)) + 2;
        double west = -Math.max(set.support(-1, 0, 0), set.support(-1, 0, 1)) - ProofRuleLines.HALF;
        double east = Math.max(set.support(1, 0, 0), set.support(1, 0, 1)) + ProofRuleLines.HALF;
        double north = -Math.max(set.support(0, -1, 0), set.support(0, -1, 1)) - ProofRuleLines.HALF;
        double south = Math.max(set.support(0, 1, 0), set.support(0, 1, 1)) + ProofRuleLines.HALF;
        boolean wet = (world.near(floor(west - WIDE), y0, floor(north - WIDE), floor(east + WIDE), y1, floor(south + WIDE)) & (BlockKind.WATER | BlockKind.LAVA)) != 0;
        double reach = ground || wet ? WIDE : AIR;
        int x0 = floor(west - reach);
        int x1 = floor(east + reach);
        int z0 = floor(north - reach);
        int z1 = floor(south + reach);
        double touch = ground ? reach : AIR;
        List<double[]> all = new ArrayList<double[]>();
        rows = new int[y1 - y0 + 1];
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean close = x >= floor(west - touch) && x <= floor(east + touch) && z >= floor(north - touch) && z <= floor(south + touch);
                for (int y = y0; y <= y1; y++) {
                    BlockKind kind = world.at(x, y, z);
                    rows[y - y0] |= kind.flags & (BlockKind.WATER | BlockKind.LAVA) | (game.grips(kind) ? BlockKind.LADDER : 0);
                    ladder |= game.grips(kind);
                    liquid |= kind.has(BlockKind.WATER | BlockKind.LAVA);
                    water |= kind.has(BlockKind.WATER);
                    lava |= kind.has(BlockKind.LAVA);
                    slime |= game.bounces(kind);
                    web |= kind.has(BlockKind.WEB);
                    soul |= kind.has(BlockKind.SOUL_SAND);
                    for (int i = 0; i < kind.boxCount; i++) {
                        double[] box = ProofRuleLines.box(kind, i, x, y, z);
                        all.add(box);
                        if (close) boxes.add(box);
                    }
                }
            }
        }
        for (double[] b : boxes) {
            stops.add(b[4]);
            roofs.add(b[1]);
        }
        ends(boxes, tops, bottoms);
        boolean same = all.size() == boxes.size();
        hopTops = same ? tops : new TreeSet<Double>();
        hopBottoms = same ? bottoms : new TreeSet<Double>();
        if (!same) ends(all, hopTops, hopBottoms);
        double quick = Math.max(Math.abs(slow), Math.abs(fast));
        walled = beside(set, low - quick - 0.1, high + quick + 0.1);
        base = y0 - ROWS;
        whole = ground || web || soul;
        change = ground || web || soul || !ladder && !liquid && !slime ? null : changes(world, x0, x1, z0, z1, y1 + ROWS);
    }

    private static void ends(List<double[]> boxes, TreeSet<Double> tops, TreeSet<Double> bottoms) {
        for (double[] b : boxes) {
            if (!goesOn(boxes, b, 4, 1)) tops.add(b[4]);
            if (!goesOn(boxes, b, 1, 4)) bottoms.add(b[1]);
        }
    }

    private static boolean goesOn(List<double[]> boxes, double[] box, int side, int other) {
        for (double[] b : boxes) {
            if (b[other] == box[side] && b[0] == box[0] && b[2] == box[2] && b[3] == box[3] && b[5] == box[5]) return true;
        }
        return false;
    }

    private boolean[] changes(FastWorld world, int x0, int x1, int z0, int z1, int last) {
        int more = liquid ? 1 : 0;
        boolean[] out = new boolean[last - base + 1];
        for (int x = x0 - more; x <= x1 + more; x++) {
            for (int z = z0 - more; z <= z1 + more; z++) {
                BlockKind before = world.at(x, base - 1, z);
                for (int i = 0; i < out.length; i++) {
                    BlockKind kind = world.at(x, base + i, z);
                    out[i] |= liquid || game.hatchLadders ? kind != before : ((kind.flags ^ before.flags) & (BlockKind.LADDER | BlockKind.SLIME)) != 0;
                    before = kind;
                }
            }
        }
        if (!liquid) return out;
        boolean[] wide = new boolean[out.length];
        for (int i = 0; i < out.length; i++) {
            for (int k = Math.max(0, i - ROWS + 1); k < Math.min(out.length, i + ROWS); k++) wide[i] |= out[k];
        }
        return wide;
    }

    private boolean changes(double row) {
        if (change == null) return true;
        int i = (int) row - base;
        return i < 0 || i >= change.length || change[i];
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    boolean fixed(double y, double byV) {
        if (byV != 0.0) return false;
        if (near(stops, y)) return true;
        for (double body : bodies) if (near(roofs, y + body)) return true;
        return false;
    }

    boolean grazes(ProofTiles.Tile t, double y) {
        double half = ProofRuleLines.HALF;
        for (double[] b : boxes) {
            if (t.x0 + half < b[0] - SAME || t.x1 - half > b[3] + SAME || t.z0 + half < b[2] - SAME || t.z1 - half > b[5] + SAME) continue;
            if (t.x1 - t.x0 < SAME && (Math.abs(t.x0 + half - b[0]) < SAME || Math.abs(t.x1 - half - b[3]) < SAME)) continue;
            if (t.z1 - t.z0 < SAME && (Math.abs(t.z0 + half - b[2]) < SAME || Math.abs(t.z1 - half - b[5]) < SAME)) continue;
            if (b[4] > y && b[4] < y + 2.0 * INSIDE) return true;
            for (double body : bodies) if (b[1] < y + body && b[1] > y + body - 2.0 * INSIDE) return true;
        }
        return false;
    }

    private static boolean near(TreeSet<Double> levels, double y) {
        Double level = levels.ceiling(y - SAME);
        return level != null && level <= y + SAME;
    }

    private static void add(TreeSet<Double> out, TreeSet<Double> levels, double offset, double low, double high) {
        for (double level : levels.subSet(low + offset - SAME, true, high + offset + SAME, true)) out.add(level - offset);
    }

    private void whole(TreeSet<Double> out, double offset, double low, double high) {
        for (double y = Math.ceil(low + offset - SAME); y <= high + offset + SAME; y++) if (changes(y)) out.add(y - offset);
    }

    private boolean holds(double row, int flags) {
        int i = (int) row - base - ROWS;
        return i < 0 || i >= rows.length || (rows[i] & flags) != 0;
    }

    private void feet(TreeSet<Double> out, double offset, double low, double high, int flags, boolean both) {
        for (double y = Math.ceil(low + offset - SAME); y <= high + offset + SAME; y++) {
            if (changes(y) && (holds(y - 1.0, flags) || both && holds(y, flags))) out.add(y - offset);
        }
    }

    private void head(TreeSet<Double> out, double offset, double low, double high, int flags) {
        for (double y = Math.ceil(low + offset - SAME); y <= high + offset + SAME; y++) {
            if (changes(y) && holds(y, flags)) out.add(y - offset);
        }
    }

    private static double[] joined(double[] a, double[] b) {
        double[] all = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }

    double still() {
        return game.speedCut;
    }

    private boolean steps(double low, double high) {
        if (ground) return true;
        Double top = tops.ceiling(low + slow - SINK);
        return slow < 0.0 && top != null && top <= high + SAME || liquid;
    }

    List<double[]> parts(double low, double high, double vy, ExactHeights.Pulls pulls) {
        double speed = game.cut(vy);
        double[] moves = {0.0, speed};
        if (ladder && speed < -0.15D) moves = joined(moves, new double[] {-0.15D});
        boolean raised = steps(low, high);
        if (whole && raised) moves = joined(moves, new double[] {STEP});
        if (ground) moves = joined(moves, new double[] {leap});
        if (web) moves = ExactBlocks.withWeb(moves);
        TreeSet<Double> found = new TreeSet<Double>();
        for (double move : moves) levels(found, move, low, high, STAY);
        if (!whole && raised) levels(found, STEP, low, high, RAISE);
        if (ground) {
            edges(found, low, high);
        }
        if (liquid && pulls != null) {
            TreeSet<Double> more = new TreeSet<Double>();
            for (double[] part : parts(found, low, high)) {
                for (double pull : pulls.at(part[2])) {
                    double[] swims = ExactWater.moves(vy + pull);
                    if (web) swims = ExactBlocks.withWeb(swims);
                    for (int i = 0; i < swims.length; i++) levels(more, swims[i], part[0], part[1], i % 3 == 0 && i < 6 ? SWIM : HOP);
                }
            }
            found.addAll(more);
        }
        return parts(found, low, high);
    }

    private void edges(TreeSet<Double> found, double low, double high) {
        add(found, tops, -game.sneakProbe, low, high);
        for (double body : bodies) add(found, bottoms, body - game.sneakProbe, low, high);
    }

    private static List<double[]> parts(TreeSet<Double> found, double low, double high) {
        List<double[]> out = new ArrayList<double[]>();
        double from = low;
        double least = Double.NEGATIVE_INFINITY;
        for (double cut : found) {
            out.add(part(from, Math.min(high, Math.max(low, cut)), least, cut));
            from = Math.min(high, Math.max(low, cut));
            least = cut;
        }
        out.add(part(from, high, least, Double.POSITIVE_INFINITY));
        return out;
    }

    boolean ladder() {
        return ladder;
    }

    boolean water() {
        return water;
    }

    boolean lava() {
        return lava;
    }

    boolean walled() {
        return walled;
    }

    private boolean beside(ProofSet set, double least, double most) {
        double[] low = {-Math.max(set.support(-1, 0, 0), set.support(-1, 0, 1)), -Math.max(set.support(0, -1, 0), set.support(0, -1, 1))};
        double[] high = {Math.max(set.support(1, 0, 0), set.support(1, 0, 1)), Math.max(set.support(0, 1, 0), set.support(0, 1, 1))};
        for (double[] b : boxes) {
            if (b[4] <= least || b[1] >= most + HEIGHT) continue;
            if (b[0] < high[0] + BESIDE && b[3] > low[0] - BESIDE && b[2] < high[1] + BESIDE && b[5] > low[1] - BESIDE) return true;
        }
        return false;
    }

    boolean web() {
        return web;
    }

    boolean liquid() {
        return liquid;
    }

    double[] bends() {
        TreeSet<Double> found = new TreeSet<Double>();
        found.add(-game.speedCut);
        found.add(game.speedCut);
        if (ladder) found.add(-0.15D);
        if (slime) found.add(-0.1D);
        return sorted(found);
    }

    boolean slime() {
        return slime;
    }

    double[] cuts(double low, double high, double speed) {
        TreeSet<Double> found = new TreeSet<Double>();
        levels(found, 0.0, low, high, STAY);
        if (steps(low, high)) levels(found, STEP, low, high, RAISE);
        if (ground) {
            levels(found, leap, low, high, STAY);
            edges(found, low, high);
        }
        if (ladder && speed < -0.15D) levels(found, -0.15D, low, high, STAY);
        if (web) {
            levels(found, STEP * ExactBlocks.WEB_FALL, low, high, STAY);
            levels(found, leap * ExactBlocks.WEB_FALL, low, high, STAY);
            levels(found, -0.15D * ExactBlocks.WEB_FALL, low, high, STAY);
        }
        return sorted(found);
    }

    double[] cuts(double low, double high, int reads) {
        TreeSet<Double> found = new TreeSet<Double>();
        levels(found, 0.0, low, high, reads);
        return sorted(found);
    }

    private void levels(TreeSet<Double> found, double move, double low, double high, int reads) {
        if (whole) {
            every(found, move, low, high);
            return;
        }
        if (reads >= HOP && !walled) return;
        add(found, reads == HOP ? hopTops : tops, move, low, high);
        for (double body : bodies) add(found, reads == HOP ? hopBottoms : bottoms, move + body, low, high);
        if (slime) whole(found, move - BELOW, low, high);
        if (reads == HOP) {
            feet(found, move, low, high, BlockKind.WATER | BlockKind.LAVA, false);
            for (double body : bodies) head(found, move + body, low, high, BlockKind.WATER | BlockKind.LAVA);
        }
        if (reads == STAY && ladder) feet(found, move, low, high, BlockKind.LADDER, true);
        if (reads == STAY && water || reads == SWIM && water && lava) {
            feet(found, move + INSET + SKIN, low, high, BlockKind.WATER, false);
            for (double body : bodies) head(found, move + body - INSET - SKIN, low, high, BlockKind.WATER);
        }
        if (lava && reads != RAISE && reads != HOP) {
            feet(found, move + INSET, low, high, BlockKind.LAVA, false);
            for (double body : bodies) head(found, move + body - INSET, low, high, BlockKind.LAVA);
        }
    }

    private void every(TreeSet<Double> found, double move, double low, double high) {
        add(found, tops, move, low, high);
        for (double body : bodies) add(found, bottoms, move + body, low, high);
        boolean medium = liquid || web || soul;
        if (ladder || medium || ground) whole(found, move, low, high);
        if (slime) whole(found, move - BELOW, low, high);
        if (liquid) whole(found, move + HEIGHT, low, high);
        if (!medium) return;
        for (double inset : !liquid ? THIN : web || soul ? BOTH : LIQUID) {
            whole(found, move + inset, low, high);
            for (double body : bodies) whole(found, move + body - inset, low, high);
        }
    }

    private static double[] sorted(TreeSet<Double> found) {
        double[] out = new double[found.size()];
        int n = 0;
        for (double v : found) out[n++] = v;
        return out;
    }

    static double[] moved(double[] part, double y, boolean fixed, boolean ground, double pad) {
        if (fixed && (ground || part[1] - part[0] >= 2.0 * INSIDE)) return new double[] {y, y};
        double low = part[0] + (y - part[2]) - pad;
        double high = part[1] + (y - part[2]) + pad;
        return fixed ? new double[] {Math.min(low, y), Math.max(high, y)} : new double[] {low, high};
    }

    private static double[] part(double from, double to, double least, double most) {
        double middle = (from + to) / 2.0;
        double room = Math.min(INSIDE, (most - least) / 2.0);
        return new double[] {from, to, Math.min(most - room, Math.max(least + room, middle))};
    }
}

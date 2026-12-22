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
    private static final double BESIDE = ProofRuleLines.HALF + 0.05;
    private static final double[] FEET = {0.001D, 0.4000000059604645D, 0.4000000059604645D + 0.001D};
    private static final int MEDIUM = BlockKind.WATER | BlockKind.LAVA | BlockKind.WEB | BlockKind.SOUL_SAND;

    private final TreeSet<Double> tops = new TreeSet<Double>();
    private final TreeSet<Double> bottoms = new TreeSet<Double>();
    private final List<double[]> boxes = new ArrayList<double[]>();
    private boolean medium;
    private boolean ladder;
    private boolean liquid;
    private boolean water;
    private boolean lava;
    private boolean walled;
    private boolean slime;
    private boolean web;
    private final double leap;
    private final ExactBlocksGame game;
    private final double[] bodies;

    ProofHeights(FastWorld world, ProofSet set, double low, double high, double vy) {
        this(world, set, low, high, vy, ExactBlocksEffects.NONE);
    }

    ProofHeights(FastWorld world, ProofSet set, double low, double high, double vy, ExactBlocksEffects effects) {
        this.leap = effects.leap;
        this.game = effects.game;
        bodies = game.lowSneak ? new double[] {HEIGHT, LOW} : new double[] {HEIGHT};
        int x0 = floor(-set.support(-1, 0, 0) - 1.5);
        int x1 = floor(set.support(1, 0, 0) + 1.5);
        int z0 = floor(-set.support(0, -1, 0) - 1.5);
        int z1 = floor(set.support(0, 1, 0) + 1.5);
        int y0 = floor(low + Math.min(vy, 0.0) - 1.0) - 2;
        int y1 = floor(high + HEIGHT + Math.max(Math.max(vy, STEP), leap)) + 2;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind.has(MEDIUM)) medium = true;
                    if (game.grips(kind)) ladder = true;
                    if (kind.has(BlockKind.WATER | BlockKind.LAVA)) liquid = true;
                    if (kind.has(BlockKind.WATER)) water = true;
                    if (kind.has(BlockKind.LAVA)) lava = true;
                    if (kind.has(BlockKind.SLIME)) slime = true;
                    if (kind.has(BlockKind.WEB)) web = true;
                    for (int i = 0; i < kind.boxCount; i++) {
                        boxes.add(ProofRuleLines.box(kind, i, x, y, z));
                        tops.add(y + kind.boxes[i * 6 + 4]);
                        bottoms.add(y + kind.boxes[i * 6 + 1]);
                    }
                }
            }
        }
        walled = beside(set, low - Math.abs(vy) - 0.1, high + Math.abs(vy) + 0.1);
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    boolean fixed(double y) {
        if (near(tops, y)) return true;
        for (double body : bodies) if (near(bottoms, y + body)) return true;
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

    private static void whole(TreeSet<Double> out, double offset, double low, double high) {
        for (double y = Math.ceil(low + offset - SAME); y <= high + offset + SAME; y++) out.add(y - offset);
    }

    private static double[] joined(double[] a, double[] b) {
        double[] all = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }

    double still() {
        return game.speedCut;
    }

    List<double[]> parts(double low, double high, double vy) {
        double speed = game.cut(vy);
        TreeSet<Double> found = new TreeSet<Double>();
        double[] moves = ladder && speed < -0.15D ? new double[] {0.0, speed, STEP, leap, -0.15D} : new double[] {0.0, speed, STEP, leap};
        if (liquid) moves = joined(moves, ExactWater.moves(speed));
        if (web) moves = ExactBlocks.withWeb(moves);
        for (double move : moves) {
            add(found, tops, move, low, high);
            for (double body : bodies) add(found, bottoms, move + body, low, high);
            whole(found, move, low, high);
            whole(found, move - BELOW, low, high);
            if (liquid) whole(found, move + HEIGHT, low, high);
            if (!medium) continue;
            for (double inset : FEET) {
                whole(found, move + inset, low, high);
                for (double body : bodies) whole(found, move + body - inset, low, high);
            }
        }
        add(found, tops, -game.sneakProbe, low, high);
        for (double body : bodies) add(found, bottoms, body - game.sneakProbe, low, high);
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

    double[] cuts(double low, double high, boolean ground, double speed) {
        TreeSet<Double> found = new TreeSet<Double>();
        levels(found, 0.0, low, high, ground);
        levels(found, STEP, low, high, ground);
        if (ground) {
            levels(found, leap, low, high, true);
            add(found, tops, -1.0, low, high);
            add(found, bottoms, HEIGHT - 1.0, low, high);
        }
        if (ladder && speed < -0.15D) levels(found, -0.15D, low, high, ground);
        if (web) {
            levels(found, STEP * ExactBlocks.WEB_FALL, low, high, ground);
            levels(found, leap * ExactBlocks.WEB_FALL, low, high, ground);
            levels(found, -0.15D * ExactBlocks.WEB_FALL, low, high, ground);
        }
        return sorted(found);
    }

    double[] cuts(double low, double high) {
        TreeSet<Double> found = new TreeSet<Double>();
        levels(found, 0.0, low, high, false);
        return sorted(found);
    }

    private void levels(TreeSet<Double> found, double move, double low, double high, boolean ground) {
        add(found, tops, move, low, high);
        add(found, bottoms, move + HEIGHT, low, high);
        if (!ladder && !slime && !medium && !ground) return;
        whole(found, move, low, high);
        whole(found, move - BELOW, low, high);
        if (liquid) whole(found, move + HEIGHT, low, high);
        if (!medium) return;
        for (double inset : FEET) {
            whole(found, move + inset, low, high);
            whole(found, move + HEIGHT - inset, low, high);
        }
    }

    private static double[] sorted(TreeSet<Double> found) {
        double[] out = new double[found.size()];
        int n = 0;
        for (double v : found) out[n++] = v;
        return out;
    }

    private static double[] part(double from, double to, double least, double most) {
        double middle = (from + to) / 2.0;
        double room = Math.min(INSIDE, (most - least) / 2.0);
        return new double[] {from, to, Math.min(most - room, Math.max(least + room, middle))};
    }
}
